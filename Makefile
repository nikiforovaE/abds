.PHONY: run rund stop rerun setup schema kafka-schema load gen teardown streamer-start streamer-stop

include .env.local
export

# Запускает проект в фоновом режиме.
run:
	@echo "Запускаю проект в фоновом режиме..."
	docker compose --env-file .env.local up -d --build

# Запускает проект в режиме отладки с просмотром всех логов.
rund:
	@echo "Запускаю проект..."
	docker compose --env-file .env.local up --build

# Останавливает контейнеры.
stop:
	@echo "Останавливаю проект..."
	docker compose --env-file .env.local down

# Перезапускает проект
rerun: stop run

# Настройка и прогрев системы.
# Создаст схему БД, сгенерирует и загрузит все датасеты в таблицы.
setup: schema kafka-schema gen load

# Очистка системы
# Удаляет все таблицы на кластере и снимки в Keeper.
teardown: .drop-ch .drop-wait .drop-kafka .drop-keeper

# Удаляет таблицы на кластере.
.drop-ch:
	@echo "Удаляем таблицы на кластере..."
	@./script/sh/run_sql.sh \
		script/sql/dml/drop_all.sql

# Чистит дерево таблиц в Keeper: без этого повторный schema ловит REPLICA_ALREADY_EXISTS.
.drop-keeper:
	@echo "Чистим дерево таблиц в Keeper..."
	@./script/sh/drop-keeper.sh

# Сбрасывает очередь Kafka: удаляет топик gauges и consumer group.
# Топик пересоздастся автоматически при первом сообщении стримера,
# поэтому чтение всегда начинается с чистой очереди без накопленного lag.
.drop-kafka:
	@echo "Сбрасываем очереди и группы Kafka..."
	@for s in 1 2 3; do \
		docker compose --env-file .env.local exec -T energosbyt_kafka kafka-topics --bootstrap-server localhost:9092 --delete --topic gauges_shard$$s >/dev/null 2>&1 || true; \
		docker compose --env-file .env.local exec -T energosbyt_kafka kafka-topics --bootstrap-server localhost:9092 --delete --topic payments_shard$$s >/dev/null 2>&1 || true; \
		docker compose --env-file .env.local exec -T energosbyt_kafka kafka-consumer-groups --bootstrap-server localhost:9092 --delete --group clickhouse_gauges_shard$$s >/dev/null 2>&1 || true; \
		docker compose --env-file .env.local exec -T energosbyt_kafka kafka-consumer-groups --bootstrap-server localhost:9092 --delete --group clickhouse_payments_shard$$s >/dev/null 2>&1 || true; \
	done

# Ждёт, пока DDL-очередь опустеет на всех узлах.
.drop-wait:
	@echo "Ждём опустошения DDL-очереди..."
	@./script/sh/wait-ddl-queue.sh

# Загружает датасеты во все таблицы
load:
	@echo "Загружаем датасеты в ClickHouse..."
	@for t in dim_users dim_realty dim_gauges dim_tariffs fact_gauge_bindings fact_invoice; do \
		echo "Загружаем $$t..."; \
		docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client \
			--insert_distributed_sync 1 \
			--database "$(CLICKHOUSE_DATABASE)" \
			--query "$$(cat script/sql/dml/load/$$t.sql)" < data/$$t.dataset.csv || exit 1; \
	done

# Генерирует большие датасеты в data/.
gen:
	@echo "Генерируем датасеты в data/..."
	mkdir -p data
	python3 script/py/gen_datasets.py

# Создаёт схему базы данных.
schema:
	@echo "Ожидаем готовности Keeper и кластера..."
	@for i in $$(seq 1 30); do \
		if docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client \
			--receive_timeout=5 \
			--query "SELECT count() FROM system.zookeeper WHERE path = '/'" >/dev/null 2>&1; then \
			echo "Keeper готов!"; \
			break; \
		fi; \
		sleep 2; \
	done
	@echo "Создаём таблицы в ClickHouse..."
	@for f in script/sql/ddl/*.table.sql; do \
		case "$$f" in *.dist.table.sql) continue ;; esac; \
		echo "Выполняю локальную таблицу $$f..."; \
		./script/sh/run_sql.sh "$$f" || exit 1; \
	done
	@for f in script/sql/ddl/*.dist.table.sql; do \
		echo "Выполняю distributed-обертку $$f..."; \
		./script/sh/run_sql.sh "$$f" || exit 1; \
	done

kafka-schema:
	@echo "Создаём топики в Kafka..."
	@for s in 1 2 3; do \
		docker compose --env-file .env.local exec -T energosbyt_kafka kafka-topics --bootstrap-server localhost:9092 --create --if-not-exists --topic gauges_shard$$s --partitions 1 --replication-factor 1 >/dev/null 2>&1 || true; \
		docker compose --env-file .env.local exec -T energosbyt_kafka kafka-topics --bootstrap-server localhost:9092 --create --if-not-exists --topic payments_shard$$s --partitions 1 --replication-factor 1 >/dev/null 2>&1 || true; \
	done
	@echo "Создаём Kafka-интеграцию на первой реплике каждого шарда..."
	docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --database energosbyt --multiquery < script/sql/ddl/kafka_shard1.sql
	docker compose --env-file .env.local exec -T energosbyt_ch3 clickhouse-client --database energosbyt --multiquery < script/sql/ddl/kafka_shard2.sql
	docker compose --env-file .env.local exec -T energosbyt_ch5 clickhouse-client --database energosbyt --multiquery < script/sql/ddl/kafka_shard3.sql

streamer-start:
	@echo "Запускаем стример в фоне..."
	@pip3 install confluent-kafka --quiet 2>/dev/null || pip3 install --break-system-packages confluent-kafka --quiet 2>/dev/null || true
	@KAFKA_BOOTSTRAP="$(KAFKA_HOST):$(KAFKA_PORT)" python3 script/py/streamer.py > /tmp/streamer.log 2>&1 & echo $$! > .streamer.pid
	@echo "Стример запущен в фоне (PID: $$(cat .streamer.pid))"

streamer-stop:
	@echo "Останавливаем стример..."
	@if [ -f .streamer.pid ]; then \
		kill -TERM $$(cat .streamer.pid) 2>/dev/null || true; \
		rm -f .streamer.pid; \
		echo "Стример остановлен"; \
	else \
		echo "Стример не был запущен"; \
	fi