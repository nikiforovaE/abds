-- Локальная таблица справочника пользователей на кластере.
-- ReplicatedMergeTree: каждая пара реплик одного шарда синхронизируется через Keeper.
-- Ключ таблицы в ZooKeeper: {shard} даёт свой путь каждому шарду, {replica} различает реплики внутри шарда.
CREATE TABLE IF NOT EXISTS energosbyt.dim_users ON CLUSTER energosbyt
(
    id         UInt64,   -- Snowflake ID
    fio        String,   -- ФИО (SCD 1: перезаписывается)
    phone      String,   -- Текущий телефон (SCD 3)
    phone_prev String,   -- Предыдущий телефон, пусто если его не было (SCD 3)
    created_at DateTime, -- Дата создания записи
    updated_at DateTime  -- Версия строки для ReplacingMergeTree
) ENGINE = ReplicatedReplacingMergeTree('/clickhouse/tables/{shard}/dim_users', '{replica}', updated_at)
      ORDER BY id;
