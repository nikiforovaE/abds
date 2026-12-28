-- Загрузка data/fact_invoice.dataset.csv в fact_invoice. Данные приходят через stdin.
INSERT INTO energosbyt.fact_invoice_dist (realty_id, user_id, tariff_id, gauge_id, day_kw, night_kw, price, deadline,
                                     created_at)
SELECT realty_id,
       user_id,
       tariff_id,
       gauge_id,
       day_kw,
       night_kw,
       price,
       deadline,
       created_at
FROM input('realty_id UInt64, user_id UInt64, tariff_id UInt64, gauge_id UInt64, day_kw UInt32, night_kw UInt32, price UInt64, deadline Date, created_at DateTime') FORMAT CSVWithNames