#!/usr/bin/env python3
# -*- coding: utf-8 -*-

import csv
import json
import os
import random
import sys
from datetime import datetime, timedelta
from pathlib import Path
from confluent_kafka import Producer

DATA_DIR = Path(__file__).resolve().parents[2] / "data"
KAFKA_BOOTSTRAP = os.getenv("KAFKA_BOOTSTRAP", "localhost:9092")


def get_producer():
    return Producer({
        'bootstrap.servers': KAFKA_BOOTSTRAP,
        'queue.buffering.max.messages': 500000,
        'linger.ms': 5,
        'batch.num.messages': 1000
    })


def load_invoices():
    path = DATA_DIR / "fact_invoice.dataset.csv"
    if not path.exists():
        print(f"Error: {path} not found.", file=sys.stderr)
        sys.exit(1)

    invoices_by_date = {}
    with open(path, "r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            created_dt = datetime.strptime(row["created_at"], "%Y-%m-%d %H:%M:%S")
            pay_date = (created_dt + timedelta(days=random.randint(1, 12))).strftime("%Y-%m-%d")
            invoices_by_date.setdefault(pay_date, []).append(row)
    return invoices_by_date


def main():
    producer = get_producer()
    invoices_by_date = load_invoices()

    readings_path = DATA_DIR / "fact_meter_readings.dataset.csv"
    if not readings_path.exists():
        print(f"Error: {readings_path} not found.", file=sys.stderr)
        sys.exit(1)

    processed_payment_dates = set()
    count_readings = 0
    count_payments = 0

    with open(readings_path, "r", encoding="utf-8") as f:
        reader = csv.DictReader(f)

        for row in reader:
            r_date = row["reading_date"]
            rid = int(row["realty_id"])
            shard = (rid - 1) % 3 + 1

            # Отправка показания счетчика в топик шарда
            msg_reading = {
                "realty_id": rid,
                "user_id": int(row["user_id"]),
                "tariff_id": int(row["tariff_id"]),
                "gauge_id": int(row["gauge_id"]),
                "reading_date": r_date,
                "day_kw": int(row["day_kw"]),
                "night_kw": int(row["night_kw"]),
                "created_at": row["created_at"]
            }
            producer.produce(f"gauges_shard{shard}", json.dumps(msg_reading).encode('utf-8'))
            count_readings += 1

            # Отправка платежей за день (выполняется один раз на каждую уникальную дату)
            if r_date not in processed_payment_dates:
                processed_payment_dates.add(r_date)

                if r_date in invoices_by_date:
                    for inv in invoices_by_date[r_date]:
                        inv_rid = int(inv["realty_id"])
                        inv_shard = (inv_rid - 1) % 3 + 1
                        price = int(inv["price"])
                        user_id = int(inv["user_id"])
                        deadline = inv["deadline"]

                        rnd = random.random()
                        if rnd < 0.10:
                            continue  # 10% неоплаченных счетов
                        elif rnd < 0.25:
                            # 15% частичная оплата (два платежа)
                            p1 = price // 2
                            p2 = price - p1
                            for p_val, d_val in [(p1, f"{r_date} 10:00:00"), (p2, f"{r_date} 15:30:00")]:
                                msg_pay = {
                                    "realty_id": inv_rid,
                                    "user_id": user_id,
                                    "price": p_val,
                                    "invoice_deadline": deadline,
                                    "created_at": d_val
                                }
                                producer.produce(f"payments_shard{inv_shard}", json.dumps(msg_pay).encode('utf-8'))
                                count_payments += 1
                        else:
                            # Полная оплата (возможна небольшая переплата)
                            final_price = price + (1000 if rnd > 0.95 else 0)
                            msg_pay = {
                                "realty_id": inv_rid,
                                "user_id": user_id,
                                "price": final_price,
                                "invoice_deadline": deadline,
                                "created_at": f"{r_date} 12:00:00"
                            }
                            producer.produce(f"payments_shard{inv_shard}", json.dumps(msg_pay).encode('utf-8'))
                            count_payments += 1

            # Периодический сброс буфера локальной очереди продюсера
            if count_readings % 5000 == 0:
                producer.poll(0)

    producer.flush()
    print(f"Done. Sent readings: {count_readings}, payments: {count_payments}")


if __name__ == "__main__":
    main()
