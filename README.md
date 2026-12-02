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

* **[Локальный Swagger UI](http://localhost:8080/swagger-ui/index.html):** доступен после запуска приложения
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