# Лабораторный проект

[![Энергосбыт](https://github.com/nikiforovaE/abds/actions/workflows/energosbyt.lab.yml/badge.svg)](https://github.com/nikiforovaE/abds/actions/workflows/energosbyt.lab.yml)

Backend-сервис вымышленной ЖКХ-компании для практики по курсу «Архитектура систем обработки больших данных».

«ЭнергоСбыт» поставляет электричество в жилые дома и ведёт учёт показаний счётчиков.
Объектом учёта может быть квартира или нежилое помещение. К объекту привязан счётчик,
за объект платит собственник, тариф определяет стоимость киловатт-часа.

1. **[Лабораторные работы](https://github.com/sitnikovik/abds/tree/master/lab)** — технические задания
2. **[CONTRIBUTING.md](CONTRIBUTING.md)** — требования к структуре проекта, процесс разработки и проверки
3. **[Документация курса](https://github.com/sitnikovik/abds)** — методические материалы и дополнительные ресурсы

## 🛠 Технологический стек

- **Язык программирования:** Java 21
- **Фреймворк:** Spring Boot 4.0.3
- **Система сборки:** Maven
- **Базы данных:**
    - ClickHouse Server 26.7: Колоночная СУБД для аналитики, учета показаний ЖКХ, счетов и реализации SCD
- **Ключевые библиотеки и их назначение**
    - Spring Boot Starter Web: Построение REST API на базе Spring MVC.
    - ClickHouse JDBC (all): Драйвер для подключения к ClickHouse.
    - Spring Boot Starter JDBC: Взаимодействие с ClickHouse через JdbcTemplate.
    - Lombok: Автогенерация геттеров, сеттеров и конструкторов.
    - Springdoc OpenAPI WebMVC UI (Swagger UI): Автоматическая генерация интерактивной спецификации API и визуальный
      веб-интерфейс для отправки запросов.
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
        Repository -->|JDBC / HTTP API| ClickHouse[(ClickHouse 26.7)]
    end

    subgraph Генерация и загрузка
        PythonGen[Python Dataset Generator] -->|CSV в data/| LocalFiles[(Локальная папка data/)]
        LocalFiles -->|INSERT . . . FORMAT CSV| ClickHouse
    end
```

---

### Физическое распределение данных по движкам ClickHouse:

| Таблица               | Назначение                   | Движок                                        |
|-----------------------|------------------------------|-----------------------------------------------|
| `dim_realty`          | Объекты недвижимости         | `MergeTree`                                   |
| `dim_gauges`          | Счётчики                     | `MergeTree`                                   |
| `dim_tariffs`         | Тарифы (SCD 2)               | `ReplacingMergeTree(updated_at)`              |
| `dim_users`           | Собственники (SCD 1 и SCD 3) | `ReplacingMergeTree(updated_at)`              |
| `fact_gauge_bindings` | Установка счётчика на объект | `VersionedCollapsingMergeTree(sign, version)` |
| `fact_meter_readings` | Показания счётчиков по дням  | `ReplacingMergeTree(created_at)`              |
| `fact_invoice`        | Счета                        | `MergeTree`                                   |

---

### Схема данных (Звезда)

```mermaid
erDiagram
    dim_realty ||--o{ fact_meter_readings: "имеет показания"
    dim_realty ||--o{ fact_invoice: "получает счета"
    dim_realty ||--o{ fact_gauge_bindings: "привязан счетчик"
    dim_users ||--o{ fact_meter_readings: "передает"
    dim_users ||--o{ fact_invoice: "оплачивает"
    dim_tariffs ||--o{ fact_meter_readings: "тарифицирует"
    dim_tariffs ||--o{ fact_invoice: "применяется в счете"
    dim_gauges ||--o{ fact_gauge_bindings: "устанавливается"
    dim_gauges ||--o{ fact_meter_readings: "фиксирует"
```

---

## 📋 API Эндпоинты

Вся интерактивная документация API генерируется автоматически на основе OpenAPI-спецификации.

* **[Локальный Swagger UI](http://localhost:8081/swagger-ui/index.html):** доступен после запуска приложения
* **[Файл спецификации](api/swagger-api-docs.json):** актуальный JSON-файл спецификации со всеми эндпоинтами

### Основные эндпоинты:

- `GET /ping` — проверка доступности сервиса.
- `GET /users/{ id }` — карточка собственника.
- `PATCH /users/{ id }` — обновление ФИО (SCD 1) и/или телефона (SCD 3).
- `GET /realty/{ id }` — информация об объекте недвижимости.
- `POST /realty/{ id }/readings` — передача показаний счетчика.
- `GET /realty/{ id }/readings?date_from=...&date_to=...` — просмотр показаний за период (с дедупликацией).
- `GET /realty/{ id }/invoices?limit=...&offset=...` — пагинация счетов объекта.
- `GET /tariffs?date=...` — получение тарифа на дату.
- `POST /realty/{ id }/gauges` — установка/замена счетчика.

---

## ⚙️ Конфигурация

Управление конфигурацией приложения и Docker-контейнеров осуществляется через
единый [файл переменных окружения](.env.local).

### Таблица переменных окружения (.env.local)

| Переменная             | Описание                                      | Значение по умолчанию |
|:-----------------------|:----------------------------------------------|:----------------------|
| `APP_PORT`             | Порт встроенного веб-сервера                  | `8080`                |
| `CLICKHOUSE_HOST`      | Хост СУБД ClickHouse                          | `localhost`           |
| `CLICKHOUSE_PORT`      | Сетевой порт ClickHouse                       | `9000`                |
| `CLICKHOUSE_HTTP_PORT` | HTTP-порт ClickHouse                          | `8123`                |
| `CLICKHOUSE_USER`      | Имя пользователя для подключения к ClickHouse | `default`             |
| `CLICKHOUSE_PASSWORD`  | Пароль для подключения к ClickHouse           |                       |
| `CLICKHOUSE_DATABASE`  | Название базы данных                          | `energosbyt`          |

---

## 🚀 Инструкция по запуску

### Предварительные требования

Для успешного запуска проекта локально потребуются:

1. Установленный [Docker](https: //docs.docker.com/get-docker/) и Docker Compose daemon.
2. Утилита `make` (для выполнения команд автоматизации запуска).

Проект запускается и останавливается командами `make`. Цели обязательны и называются ровно так.

| Команда         | Что делает                                                                                |
|-----------------|-------------------------------------------------------------------------------------------|
| `make run`      | Поднимает ClickHouse и приложение через `docker compose`                                  |
| `make stop`     | Останавливает контейнеры                                                                  |
| `make gen`      | Генерирует датасеты в `data/`                                                             |
| `make load`     | Загружает датасеты из `data/` в ClickHouse                                                |
| `make setup`    | Создаёт схему, генерирует и загружает данные. Требует запущенного ClickHouse (`make run`) |
| `make teardown` | Удаляет таблицы и данные, база возвращается в исходное состояние                          |

Типичный порядок работы:

1. **Запуск всех сервисов и загрузка данных: **

```bash
make run
make setup
```

2. **Проверка доступности:**
   После завершения инициализации баз данных проверить статус приложения:

```bash
curl http://localhost:8080/ping
```

3. **Остановка проекта:**

```bash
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

| Сценарий | Как проверить |
| --- | --- |
| Показание легло на свой шард | Отправьте сообщение с `realty_id = 1` в `gauges_shard1` через `kafka-console-producer` (по правилу (1-1)%3+1 = 1). Строка появилась на `ch1` и `ch2`, на остальных узлах её нет |
| Репликация внутри шарда | `clusterAllReplicas`: счётчики первой и второй реплики каждого шарда совпадают |
| Корректировка из потока | Отправьте то же показание за ту же дату с более поздним `created_at`: одна строка с `FINAL` |
| Сервис лабы 1 работает на кластере | `GET /realty/{id}/readings` отвечает контрактом лабы 1 — одна строка за дату, корректировки из потока учтены |
| Отказ второй реплики | `docker compose stop` второй реплики шарда: поток продолжает писаться на первой реплике; `docker compose start`: реплика догнала данные |
| Платежи и собираемость | Сумма платежей меньше суммы счетов и больше нуля; на дашборде собираемость меньше 100% |
| Потребление читается со всех шардов | Панель потребления показывает все 36 месяцев после полного прогона продюсера |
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
Количество строк внутри каждой пары реплик строго совпадает, подтверждая корректную работу механизма репликации через Keeper.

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
WHERE realty_id = 1 AND reading_date = '2026-10-01'
ORDER BY created_at DESC LIMIT 1;"
```

**Результат:**
```text
1300	350	2026-10-01 21:00:00
```
Механизм `ReplacingMergeTree` с модификатором `FINAL` успешно отдал актуальное скорректированное показание с более поздним `created_at`.

---

### 4. Сервис лабы 1 работает на кластере

**Команда проверки:**
```bash
curl -s "http://localhost:8081/realty/1/readings?date_from=2026-10-01&date_to=2026-10-01"
```

**Результат:**
```json
{"count":1,"readings":[{"reading_date":"2026-10-01","user_id":1,"tariff_id":1,"gauge_id":1,"day_kw":1300,"night_kw":350}]}
```
API-сервис прозрачно считывает данные через Distributed-таблицу, возвращая актуальную строку без дубликатов по исходному контракту.

---

### 5. Отказ второй реплики

**Команда остановки реплики и отправки:**
```bash
docker compose --env-file .env.local stop energosbyt_ch2

docker compose --env-file .env.local exec -T energosbyt_kafka kafka-console-producer \
  --bootstrap-server localhost:9092 --topic gauges_shard1 <<EOF
{"realty_id": 1, "user_id": 1, "tariff_id": 1, "gauge_id": 1, "reading_date": "2026-10-02", "day_kw": 1400, "night_kw": 400, "created_at": "2026-10-02 20:00:00"}
EOF
```

**Команда запуска и проверки восстановления:**
```bash
docker compose --env-file .env.local start energosbyt_ch2
sleep 6

docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --query "
SELECT hostName(), count() 
FROM clusterAllReplicas('energosbyt', energosbyt.fact_meter_readings)
WHERE realty_id = 1 AND reading_date = '2026-10-02'
GROUP BY hostName() ORDER BY hostName();"
```

**Результат:**
```text
energosbyt_ch1	3
energosbyt_ch2	3
```
При отключении `ch2` приём потока на `ch1` не прерывался, а после старта вторая реплика оперативно синхронизировала отставание по логу репликации.

---

### 6. Платежи и собираемость

**Команда проверки:**
```bash
docker compose --env-file .env.local exec -T energosbyt_ch1 clickhouse-client --query "
SELECT
    (SELECT sum(price) FROM energosbyt.fact_payments_dist) AS paid,
    (SELECT sum(price) FROM energosbyt.fact_invoice_dist) AS invoiced,
    round(paid / invoiced * 100, 2) AS collection_rate;"
```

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
Распределённая таблица корректно агрегирует потребление со всех трёх шардов за весь требуемый период в 36 месяцев без потерь данных.