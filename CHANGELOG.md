# Changelog

Все значимые изменения в этом проекте будут документированы в этом файле.

Формат основан на [Keep a Changelog](https://keepachangelog.com/ru/1.0.0/),
и этот проект придерживается [Semantic Versioning](https://semver.org/lang/ru/).

## [v1.2.0] - 2026-12-7

### Добавлено

- Реализация Лабораторной работы №2: кластер ClickHouse (репликация, шардирование и поток данных из Kafka).
- Кластерная инфраструктура в `docker-compose.yml`: 6 узлов ClickHouse (`energosbyt_ch1`…`ch6`), 3 узла Keeper, Kafka, Kafka UI, Kafka Exporter, Prometheus и Grafana.
- Конфигурации кластера: `remote-servers.xml`, макросы `{shard}`/`{replica}` и экспортер метрик Prometheus.
- Таблица `fact_payments` и Distributed-обёртки `*_dist` поверх всех таблиц схемы.
- Потоковый приём данных из Kafka: топики `gauges_shard1..3` и `payments_shard1..3`, Kafka-таблицы и материализованные представления на первых репликах шардов (`ch1`, `ch3`, `ch5`).
- Фоновый продюсер (`script/py/streamer.py`) для батчевой отправки показаний и платежей.
- Эндпоинт `GET /realty/{id}/payments` в HTTP-сервисе и обновление `api/api-docs.json`.
- Провижининг Grafana (Prometheus + ClickHouse) и дашборд `energosbyt.json`.

### Изменено

- Локальные таблицы переведены на реплицируемые движки (`Replicated*`) с `ON CLUSTER energosbyt`; для fact-таблиц задан ключ шардирования `(realty_id - 1) % 3`.
- HTTP-сервис мигрирован на чтение через `*_dist`.


## [v1.1.0] - 2026-11-15

### Добавлено

- Реализация Лабораторной работы №1: SCD в ClickHouse для ЖКХ-компании «ЭнергоСбыт».
- Схема данных «звезда» в ClickHouse:
    - Таблицы `dim_realty`, `dim_gauges` (MergeTree)
    - Таблицы `dim_tariffs` (SCD 2), `dim_users` (SCD 1 и SCD 3) на движке `ReplacingMergeTree`
    - Таблица `fact_gauge_bindings` на движке `VersionedCollapsingMergeTree(sign, version)`
    - Таблицы `fact_meter_readings` (`ReplacingMergeTree`) и `fact_invoice` (`MergeTree`)
- Генератор датасетов на Python (`script/py/gen_datasets.py`)
- Модульные SQL-скрипты DDL и загрузки данных через `script/sh/run_sql.sh`.
- HTTP-сервис на Java 21 / Spring Boot для управления пользователями, объектами, показаниями, счетами и тарифами.
- Доработка `Makefile` под обязательные цели Лабы 1: `run`, `stop`, `gen`, `load`, `setup`, `teardown`.

## [v1.0.0] - 2026-10-30

### Добавлено

- CI-воркфлоу `Energosbyt Labs` для автоматической проверки
  лабораторных работ (`.github/workflows/energosbyt.lab.yml`)
  и скрипт определения номера лабораторной работы из
  `.labrc` [.github/scripts/lab_number.sh](.github/scripts/lab_number.sh)
- Файл `.gitignore`
- Файл `.labrc` с номером проверяемой лабораторной работы
- Файл `.env.local` с переменными окружения для Docker Compose
- Файл `CODEOWNERS` с назначением владельца кода
- `Makefile` с командами управления сервисами: `run`, `rund`, `services`, `stop`, `clean`
- `CONTRIBUTING.md` с требованиями к структуре проекта, процессу разработки и проверки
- Инструкция по настройке репозитория в `README.md`: защита мастер-ветки, добавление коллабораторов
