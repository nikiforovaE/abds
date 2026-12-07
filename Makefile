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
teardown: .drop-ch

# Создаёт схему базы данных.
schema:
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

.drop-ch:
	@echo "Удаляем таблицы в ClickHouse..."
	@./script/sh/run_sql.sh script/sql/dml/drop_all.sql || true

# Загружает датасеты во все таблицы
load:
	@echo "Загружаем датасеты в ClickHouse..."
	@for t in dim_users dim_realty dim_gauges dim_tariffs fact_gauge_bindings fact_invoice; do \
		echo "Загружаем $$t..."; \
		docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client \
			--database "$(CLICKHOUSE_DATABASE)" \
			--query "$$(cat script/sql/dml/load/$$t.sql)" < data/$$t.dataset.csv || exit 1; \
	done

# Генерирует большие датасеты в data/.
gen:
	@echo "Генерируем датасеты в data/..."
	mkdir -p data
	python3 script/py/gen_datasets.py

kafka-schema:
	@echo "Kafka schema..."

streamer-start:
	@echo "Starting streamer..."

streamer-stop:
	@echo "Stopping streamer..."