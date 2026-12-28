-- Загрузка data/dim_users.dataset.csv в dim_users. Данные приходят через stdin.
-- person_no из CSV становится id.
INSERT INTO energosbyt.dim_users_dist (id, fio, phone, phone_prev, created_at, updated_at)
SELECT id, fio, phone, phone_prev, created_at, updated_at
FROM input('id UInt64, fio String, phone String, phone_prev String, created_at DateTime, updated_at DateTime') FORMAT CSVWithNames