-- Загрузка data/dim_gauges.dataset.csv в dim_gauges. Данные приходят через stdin.
INSERT INTO energosbyt.dim_gauges_dist (id, name, country, created_at)
SELECT id, name, country, created_at
FROM input('id UInt64, name String, country String, created_at DateTime') FORMAT CSVWithNames