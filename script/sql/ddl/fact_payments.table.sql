-- Локальная таблица оплат счетов на кластере.
CREATE TABLE IF NOT EXISTS energosbyt.fact_payments ON CLUSTER energosbyt
(
    realty_id        UInt64,  -- Идентификатор объекта
    user_id          UInt64,  -- Идентификатор собственника
    price            UInt64,  -- Сумма платежа, копейки
    invoice_deadline DATE,    -- Срок оплаты счёта, за который сделан платёж
    created_at       DateTime -- Дата выставления счёта
) ENGINE = ReplicatedMergeTree('/clickhouse/tables/{shard}/fact_payments', '{replica}')
      PARTITION BY (toYYYYMM(created_at))
      ORDER BY (created_at, realty_id);