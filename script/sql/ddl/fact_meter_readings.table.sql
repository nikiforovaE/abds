-- Локальная таблица показаний счётчиков на кластере.
CREATE TABLE IF NOT EXISTS energosbyt.fact_meter_readings ON CLUSTER energosbyt
(
    realty_id    UInt64,  -- Идентификатор объекта
    user_id      UInt64,  -- Идентификатор собственника
    tariff_id    UInt64,  -- Идентификатор тарифа
    gauge_id     UInt64,  -- Идентификатор счётчика
    reading_date Date,    -- Дата показания
    day_kw       UInt32,  -- Показание дневного счётчика, кВт·ч
    night_kw     UInt32,  -- Показание ночного счётчика, кВт·ч
    created_at   DateTime -- Время передачи показания, побеждает последняя запись
) ENGINE = ReplicatedReplacingMergeTree('/clickhouse/tables/{shard}/fact_meter_readings', '{replica}', created_at)
      PARTITION BY (toYYYYMM(reading_date))
      ORDER BY (realty_id, gauge_id, reading_date);
