# Лабораторный проект

[![Энергосбыт](https://github.com/nikiforovaE/abds/actions/workflows/energosbyt.lab.yml/badge.svg)](https://github.com/nikiforovaE/abds/actions/workflows/energosbyt.lab.yml)

Backend-сервис вымышленной ЖКХ-компании для практики по курсу «Архитектура систем обработки больших данных».

«ЭнергоСбыт» поставляет электричество в жилые дома и ведёт учёт показаний счётчиков и платежей.
Объектом учёта может быть квартира или нежилое помещение. К объекту привязан счётчик,
за объект платит собственник, тариф определяет стоимость киловатт-часа.

1. **[Лабораторные работы](https://github.com/sitnikovik/abds/tree/master/lab)** — технические задания
2. **[CONTRIBUTING.md](CONTRIBUTING.md)** — требования к структуре проекта, процесс разработки и проверки
3. **[Документация курса](https://github.com/sitnikovik/abds)** — методические материалы и дополнительные ресурсы

## 🛠 Технологический стек

- **Язык программирования:** Java 21
- **Фреймворк:** Spring Boot 4.0.3
- **Система сборки:** Maven
- **Базы данных и хранение:**
    - ClickHouse Server 26.7 (кластер из 3 шардов по 2 реплики): колоночная СУБД для аналитики, учёта показаний ЖКХ,
      счетов, платежей и реализации SCD
    - ClickHouse Keeper 26.7 (кворум из 3 узлов): координация репликации (Raft)
- **Потоковая обработка и мониторинг:**
    - Apache Kafka 7.6.1 (KRaft) — шина данных для потоковой загрузки показаний и платежей
    - Kafka UI — веб-интерфейс для просмотра топиков и сообщений
    - Kafka Exporter — экспорт метрик в Prometheus
    - Prometheus — сбор метрик с узлов ClickHouse (`:9363`) и Kafka Exporter (`:9308`)
    - Grafana — дашборды с метриками кластера и бизнес-метриками из ClickHouse
- **Ключевые библиотеки и их назначение:**
    - Spring Boot Starter Web: построение REST API на базе Spring MVC.
    - ClickHouse JDBC (all): драйвер для подключения к ClickHouse.
    - Spring Boot Starter JDBC: взаимодействие с ClickHouse через JdbcTemplate.
    - Lombok: автогенерация геттеров, сеттеров и конструкторов.
    - Springdoc OpenAPI WebMVC UI (Swagger UI): автоматическая генерация интерактивной спецификации API.
- **Инструментарий:** Docker, Docker Compose, Python 3, Make, Swagger (OpenAPI)

---

## 🏗 Архитектура проекта

### 1. Структура пакетов (высокоуровневая)

Приложение организовано по классической многослойной структуре:

* `config/` — конфигурационные бины и настройки.
* `controller/` — REST-контроллеры для обработки HTTP-запросов (`UserController`, `RealtyController`,
  `ReadingController`, `InvoiceController`, `TariffController`, `PingController`).
* `repository/` — слой работы с базой данных ClickHouse (`ClickHouseRepository`).
* `exception/` — глобальный обработчик ошибок (`GlobalExceptionHandler`) для маппинга статус-кодов (404, 500).

---

### 2. Схема взаимодействия компонентов

```mermaid
graph TD
    Client[REST-Клиент / Автогрейдер] -->|HTTP REST Requests| Controllers[REST Controllers]

    subgraph Слой бизнес-логики и доступа к данным
        Controllers --> Repository[ClickHouseRepository]
        Repository -->|JDBC / HTTP API| CHDist[(ClickHouse Cluster: *_dist)]
    end

    subgraph Генерация и поток данных
        PythonGen[Python Dataset Generator] -->|CSV в data/| LocalFiles[(data/)]
        LocalFiles -->|INSERT . . . FORMAT CSV| CHDist
        Streamer[Python Streamer] -->|JSONEachRow батчами| Kafka[(Kafka KRaft)]
        Kafka -->|gauges/payments_shard1 . . 3| CHLocal[(ClickHouse ch1, ch3, ch5 -> реплики)]
    end

    subgraph Мониторинг
        CHLocal -->|:9363| Prometheus
        Kafka --> KafkaExporter -->|:9308| Prometheus
        Prometheus --> Grafana
        CHDist --> Grafana
    end
```

---

### Физическое распределение данных по движкам ClickHouse:

Все локальные таблицы создаются через `ON CLUSTER energosbyt` с путём в Keeper`/clickhouse/tables/{shard}/<имя_таблицы>`
и репликой `{replica}`. Поверх каждой создана Distributed-обёртка`<имя_таблицы>_dist`.

| Таблица               | Назначение                   | Движок                                                  | Обёртка                    |
|-----------------------|------------------------------|---------------------------------------------------------|----------------------------|
| `dim_realty`          | Объекты недвижимости         | `ReplicatedMergeTree`                                   | `dim_realty_dist`          |
| `dim_gauges`          | Счётчики                     | `ReplicatedMergeTree`                                   | `dim_gauges_dist`          |
| `dim_tariffs`         | Тарифы (SCD 2)               | `ReplicatedReplacingMergeTree(updated_at)`              | `dim_tariffs_dist`         |
| `dim_users`           | Собственники (SCD 1 и SCD 3) | `ReplicatedReplacingMergeTree(updated_at)`              | `dim_users_dist`           |
| `fact_gauge_bindings` | Установка счётчика на объект | `ReplicatedVersionedCollapsingMergeTree(sign, version)` | `fact_gauge_bindings_dist` |
| `fact_meter_readings` | Показания счётчиков по дням  | `ReplicatedReplacingMergeTree(created_at)`              | `fact_meter_readings_dist` |
| `fact_invoice`        | Счета                        | `ReplicatedMergeTree`                                   | `fact_invoice_dist`        |
| `fact_payments`       | Платежи                      | `ReplicatedMergeTree`                                   | `fact_payments_dist`       |

#### Шардирование, сортировка и партиционирование

- **Ключ шардирования fact-таблиц:** `(realty_id - 1) % 3` — гарантирует, что все данные одного объекта недвижимости (и
  все версии его показаний/привязок) попадают на один шард, что необходимо для корректного схлопывания в
  `ReplicatedReplacingMergeTree` и `ReplicatedVersionedCollapsingMergeTree`. Тот же принцип `(realty_id - 1) % 3 + 1`
  используется продюсером при выборе Kafka-топика.
- **Ключ шардирования `dim_*` таблиц:** справочники имеют небольшой объём (1 000 строк для `dim_realty`, `dim_gauges`,
  `dim_users` и 2+ строки для `dim_tariffs`), поэтому шардирование по идентификатору (или `rand()`) равномерно
  распределяет их по шардам без заметного влияния на производительность чтения через `*_dist`.
- **Ключи сортировки и партиционирование `fact_payments`:** сортировка по `(realty_id, invoice_deadline, created_at)` и
  партиционирование по месяцам (`toYYYYMM(invoice_deadline)`) ускоряют как постраничный вывод платежей объекта в API (
  `/realty/{id}/payments`), так и расчёт помесячной собираемости в Grafana.

---

### Схема данных (Звезда)

```mermaid
erDiagram
    dim_realty ||--o{ fact_meter_readings: "имеет показания"
    dim_realty ||--o{ fact_invoice: "получает счета"
    dim_realty ||--o{ fact_payments: "оплачивается"
    dim_realty ||--o{ fact_gauge_bindings: "привязан счетчик"
    dim_users ||--o{ fact_meter_readings: "передает"
    dim_users ||--o{ fact_invoice: "оплачивает"
    dim_users ||--o{ fact_payments: "совершает"
    dim_tariffs ||--o{ fact_meter_readings: "тарифицирует"
    dim_tariffs ||--o{ fact_invoice: "применяется в счете"
    dim_gauges ||--o{ fact_gauge_bindings: "устанавливается"
    dim_gauges ||--o{ fact_meter_readings: "фиксирует"
```

---

## 📋 API Эндпоинты

Вся интерактивная документация API генерируется автоматически на основе OpenAPI-спецификации.

* **[Локальный Swagger UI](http://localhost:8081/swagger-ui/index.html):** доступен после запуска приложения
* **[Файл спецификации](api/api-docs.json):** актуальный JSON-файл спецификации со всеми эндпоинтами

### Основные эндпоинты:

- `GET /ping` — проверка доступности сервиса.
- `GET /users/{id}` — карточка собственника.
- `PATCH /users/{id}` — обновление ФИО (SCD 1) и/или телефона (SCD 3).
- `GET /realty/{id}` — информация об объекте недвижимости.
- `POST /realty/{id}/readings` — передача показаний счетчика.
- `GET /realty/{id}/readings?date_from=...&date_to=...` — просмотр показаний за период (через
  `fact_meter_readings_dist FINAL`).
- `GET /realty/{id}/invoices?limit=...&offset=...` — пагинация счетов объекта.
- `GET /realty/{id}/payments?limit=...&offset=...` — пагинация платежей объекта (через `fact_payments_dist`, сортировка
  по `created_at DESC`).
- `GET /tariffs?date=...` — получение тарифа на дату.
- `POST /realty/{id}/gauges` — установка/замена счетчика.

---

## ⚙️ Конфигурация

Управление конфигурацией приложения и Docker-контейнеров осуществляется через
единый [файл переменных окружения](.env.local).

### Таблица переменных окружения (.env.local)

| Переменная             | Описание                                | Значение по умолчанию |
|:-----------------------|:----------------------------------------|:----------------------|
| `APP_PORT`             | Порт HTTP-сервера приложения            | `8080`                |
| `CLICKHOUSE_HOST`      | Хост СУБД ClickHouse (`energosbyt_ch1`) | `localhost`           |
| `CLICKHOUSE_PORT`      | Нативный порт ClickHouse                | `9000`                |
| `CLICKHOUSE_HTTP_PORT` | HTTP-порт ClickHouse                    | `8123`                |
| `CLICKHOUSE_USER`      | Имя пользователя ClickHouse             | `default`             |
| `CLICKHOUSE_PASSWORD`  | Пароль пользователя ClickHouse          |                       |
| `CLICKHOUSE_DATABASE`  | Название базы данных                    | `energosbyt`          |
| `KAFKA_HOST`           | Хост Kafka                              | `localhost`           |
| `KAFKA_PORT`           | Порт Kafka                              | `9092`                |
| `GRAFANA_HOST`         | Хост Grafana                            | `localhost`           |
| `GRAFANA_PORT`         | Порт Grafana                            | `3000`                |
| `GRAFANA_USER`         | Пользователь Grafana                    | `admin`               |
| `GRAFANA_PASSWORD`     | Пароль Grafana                          | `admin`               |

---

## 🚀 Инструкция по запуску

### Предварительные требования

Для успешного запуска проекта локально потребуются:

1. Установленный [Docker](https://docs.docker.com/get-docker/) и Docker Compose daemon.
2. Утилита `make`.

| Команда               | Что делает                                                                            |
|:----------------------|:--------------------------------------------------------------------------------------|
| `make run`            | Поднимает кластер ClickHouse, Keeper, Kafka, Prometheus, Grafana и приложение         |
| `make stop`           | Останавливает контейнеры                                                              |
| `make gen`            | Генерирует датасеты справочников и счетов в `data/`                                   |
| `make load`           | Загружает датасеты из `data/` в ClickHouse через `*_dist`                             |
| `make schema`         | Создаёт локальные и Distributed-таблицы на кластере                                   |
| `make kafka-schema`   | Создаёт Kafka-таблицы и MV на первых репликах шардов (`ch1`, `ch3`, `ch5`)            |
| `make setup`          | `schema` + `kafka-schema` + `gen` + `load`. Требует запущенного кластера (`make run`) |
| `make teardown`       | Удаляет таблицы, пути в Keeper, топики Kafka и consumer groups                        |
| `make streamer-start` | Запускает продюсер `script/py/streamer.py` в фоне                                     |
| `make streamer-stop`  | Останавливает продюсер                                                                |

Типичный порядок работы:

```bash
make run
make setup
curl http://localhost:8080/ping
make streamer-start
# дашборд доступен по адресу http://localhost:3000
make streamer-stop
make teardown
make stop
```

---

## 🧪 Тестирование

Проект полностью покрыт автоматическими тестами, проверяющими соответствие бизнес-требованиям.

* **Автоматические тесты:** Запуск интеграционных проверок и тестирование API-эндпоинтов выполняются автоматически в
  облачном окружении **GitHub Actions** при создании Pull Request или пуше в ветку решения.
* **Конфигурация проверок:** Пайплайн считывает текущий номер лабораторной работы из файла `.labrc` и запускает
  соответствующий набор проверок.
* Узнать подробности о структуре и логике тестов можно в
  [репозитории курса abds](https://github.com/sitnikovik/abds).

***

Дополнительные сценарии проверки:
Все сценарии проверяются вручную через SQL и `kafka-console-producer`

| Сценарий                            | Как проверить                                                                                                                                                                   |
|-------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Показание легло на свой шард        | Отправьте сообщение с `realty_id = 1` в `gauges_shard1` через `kafka-console-producer` (по правилу (1-1)%3+1 = 1). Строка появилась на `ch1` и `ch2`, на остальных узлах её нет |
| Репликация внутри шарда             | `clusterAllReplicas`: счётчики первой и второй реплики каждого шарда совпадают                                                                                                  |
| Корректировка из потока             | Отправьте то же показание за ту же дату с более поздним `created_at`: одна строка с `FINAL`                                                                                     |
| Сервис лабы 1 работает на кластере  | `GET /realty/{id}/readings` отвечает контрактом лабы 1 — одна строка за дату, корректировки из потока учтены                                                                    |
| Отказ второй реплики                | `docker compose stop` второй реплики шарда: поток продолжает писаться на первой реплике; `docker compose start`: реплика догнала данные                                         |
| Платежи и собираемость              | Сумма платежей меньше суммы счетов и больше нуля; на дашборде собираемость меньше 100%                                                                                          |
| Потребление читается со всех шардов | Панель потребления показывает все 36 месяцев после полного прогона продюсера                                                                                                    |

### 1. Показание легло на свой шард

**Команда отправки:**

```bash
docker compose --env-file .env.local exec -T energosbyt_kafka kafka-console-producer \
  --bootstrap-server localhost:9092 --topic gauges_shard1 <<EOF
{"realty_id": 1, "user_id": 1, "tariff_id": 1, "gauge_id": 1, "reading_date": "2026-10-01", "day_kw": 1250, "night_kw": 300, "created_at": "2026-10-01 20:00:00"}
EOF
```

**Команда проверки:**

```bash
docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --query "
SELECT hostName(), count()
FROM clusterAllReplicas('energosbyt', energosbyt.fact_meter_readings)
WHERE realty_id = 1 AND reading_date = '2026-10-01'
GROUP BY hostName() ORDER BY hostName();"
```

**Результат:**

```text
energosbyt_ch1	1
energosbyt_ch2	1
```

Сообщение по правилу маршрутизации попало строго на шард 1 (`ch1` и `ch2`), не затронув остальные узлы кластера.

---

### 2. Репликация внутри шарда

**Команда проверки:**

```bash
docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --query "
SELECT hostName(), count() AS rows
FROM clusterAllReplicas('energosbyt', energosbyt.fact_meter_readings)
GROUP BY hostName() ORDER BY hostName();"
```

**Результат:**

```text
energosbyt_ch1	366065
energosbyt_ch2	366065
energosbyt_ch3	364968
energosbyt_ch4	364968
energosbyt_ch5	364968
energosbyt_ch6	364968
```

Количество строк внутри каждой пары реплик строго совпадает, подтверждая корректную работу механизма репликации через
Keeper.

---

### 3. Корректировка из потока

**Команда отправки:**

```bash
docker compose --env-file .env.local exec -T energosbyt_kafka kafka-console-producer \
  --bootstrap-server localhost:9092 --topic gauges_shard1 <<EOF
{"realty_id": 1, "user_id": 1, "tariff_id": 1, "gauge_id": 1, "reading_date": "2026-10-01", "day_kw": 1300, "night_kw": 350, "created_at": "2026-10-01 21:00:00"}
EOF
```

**Команда проверки:**

```bash
sleep 10
docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --query "
SELECT day_kw, night_kw, created_at
FROM energosbyt.fact_meter_readings_dist FINAL
WHERE realty_id = 1 AND reading_date = '2026-10-01';"
```

**Результат:**

```text
1300	350	2026-10-01 21:00:00
```

Механизм `ReplacingMergeTree` с модификатором `FINAL` вернул одну актуальную строку с более поздним `created_at`.

---

### 4. Сервис лабы 1 работает на кластере

**Команда проверки:**

```bash
curl -s "http://localhost:8081/realty/1/readings?date_from=2026-10-01&date_to=2026-10-01"
```

**Результат:**

```json
{
  "count": 1,
  "readings": [
    {
      "reading_date": "2026-10-01",
      "user_id": 1,
      "tariff_id": 1,
      "gauge_id": 1,
      "day_kw": 1300,
      "night_kw": 350
    }
  ]
}
```

API-сервис прозрачно считывает данные через Distributed-таблицу, возвращая актуальную строку без дубликатов по исходному
контракту.

---

### 5. Отказ второй реплики

**Команда остановки реплики и отправки:**

```bash
docker compose --env-file .env.local stop energosbyt_ch2

docker compose --env-file .env.local exec -T energosbyt_kafka kafka-console-producer \
  --bootstrap-server localhost:9092 --topic gauges_shard1 <<EOF " "2026-10-02 "2026-10-02", "created_at": "day_kw": "gauge_id": "night_kw": "reading_date": "tariff_id": "user_id": ### (SELECT (значение (например, * **Команда **Результат:** --- --env-file --query -T .env.local / 1, 100, 1400, 2) 20:00:00"} 3 3323712260 36 3758065380 400, 6 6. 7. 88.44 88.44%, AND AS BY EOF FROM GROUP ORDER SELECT WHERE `3` `ClickHouseRepository.java`), `Makefile`, ``` ```bash ```text `ch1` `ch2` `docker-compose.yml` `lab2` clickhouse-client clusterAllReplicas('energosbyt', collection_rate;" compose count() count(DISTINCT docker energosbyt.fact_invoice_dist) energosbyt.fact_meter_readings) energosbyt.fact_meter_readings_dist;" energosbyt.fact_payments_dist) energosbyt_ch1 energosbyt_ch2 exec hostName() hostName(), hostName();" invoiced invoiced, paid, reading_date="2026-10-02" realty_id="1" round(paid sleep start sum(price) toYYYYMM(reading_date)) {"realty_id": Если Платежи Потребление При Распределённая Собираемость ТЗ. а агрегирует без бизнес-логике в весь восстановления:** всех данные данных. дату; догнала ещё за задолженностей запуска и или какой-то кидай коммитом корректно месяцев на наличие не нужно обеих оплат отключении отправок перед период подтверждает после потерь потока потребление предыдущих прерывался, приём проверить проверки проверки:** реплик реплика с со собираемость совпадают). согласно составляет старта счётчики сюда. таблица тестовых требуемый трёх учётом файл частичных читается что шардов эту —>

**Результат:**
```text
3323712260	3758065380	88.44
```

Собираемость составляет 88.44%, что подтверждает наличие частичных оплат и задолженностей согласно бизнес-логике ТЗ.

---

### 7. Потребление читается со всех шардов

**Команда проверки:**

```bash
docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --query "
SELECT count(DISTINCT toYYYYMM(reading_date)) 
FROM energosbyt.fact_meter_readings_dist;"
```

**Результат:**

```text
36
```

Распределённая таблица корректно агрегирует потребление со всех трёх шардов за весь требуемый период в 36 месяцев без
потерь данных.