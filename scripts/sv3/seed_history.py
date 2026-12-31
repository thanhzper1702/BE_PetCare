#!/usr/bin/env python3
"""Preview the historical fixture or load it in one transaction into a demo PostgreSQL database."""
import argparse
import os
import re
import sqlite3
from collections import Counter
from datetime import date, datetime, timedelta
from pathlib import Path

from dataset import ACCEPTED, DAYS, generate, validate, row_id

CATALOG_SQL = {
    "branches": "SELECT id, code, open_hours FROM branches ORDER BY code",
    "products": "SELECT id, slug, name, price FROM products ORDER BY code",
    "pet_services": """SELECT id, slug, category, pet_type, price, duration_minutes, reminder_cycle_days
                        FROM pet_services ORDER BY code""",
    "branch_services": "SELECT branch_id, service_id FROM branch_services ORDER BY branch_id, service_id",
    "combo_packages": "SELECT id, service_id, product_id, combo_price FROM combo_packages ORDER BY code",
    "vouchers": """SELECT id, code, discount_type, discount_value, max_discount, min_order_value, active, expires_at
                   FROM vouchers ORDER BY code""",
    "staff": "SELECT id FROM users WHERE email = 'staff@petcare.vn' AND role = 'STAFF'",
}


def fetch(cursor, sql, params=()):
    result = cursor.execute(sql, params)
    return [dict(row) for row in result.fetchall()]


def preview_catalog():
    """Use the actual versioned catalog in an in-memory SQLite database."""
    migrations = Path(__file__).resolve().parents[2] / "src/main/resources/db/migration"
    with sqlite3.connect(":memory:") as db:
        db.row_factory = sqlite3.Row
        db.execute("PRAGMA foreign_keys = ON")
        for migration in sorted(migrations.glob("V[1-6]__*.sql")):
            sql = re.sub(r"\bTIMESTAMP\s+('(?:[^']|'')*')", r"\1", migration.read_text(encoding="utf-8"))
            db.executescript(sql)
        catalog = {name: fetch(db, sql) for name, sql in CATALOG_SQL.items()}
        for voucher in catalog["vouchers"]:
            if voucher["expires_at"]:
                voucher["expires_at"] = datetime.fromisoformat(voucher["expires_at"])
        return catalog


def connect():
    dsn = os.environ.get("PETCARE_SV3_DATABASE_URL")
    if not dsn:
        raise SystemExit("Set PETCARE_SV3_DATABASE_URL to the demo PostgreSQL connection string.")
    try:
        import psycopg
        from psycopg.rows import dict_row
    except ImportError:
        raise SystemExit("Install the dependencies in scripts/sv3/requirements.txt.") from None
    return psycopg.connect(dsn, row_factory=dict_row)


def insert_rows(cursor, table, rows):
    if not rows:
        return
    columns = tuple(rows[0])
    placeholders = ", ".join(["%s"] * len(columns))
    cursor.executemany(
        f"INSERT INTO {table} ({', '.join(columns)}) VALUES ({placeholders})",
        [tuple(row[column] for column in columns) for row in rows],
    )


def seed(cursor, end):
    cursor.execute("SELECT pg_advisory_xact_lock(%s)", (430984003,))
    if fetch(cursor, "SELECT 1 FROM orders WHERE session_id LIKE 'pcdemo2-%' LIMIT 1"):
        raise ValueError("PetCare demo v2 already installed. Do not mix it with SV3 v1.")
    order_ids = [row_id("orders", index) for index in range(340)]
    existing = fetch(cursor, "SELECT id, created_at FROM orders WHERE id = ANY(%s::uuid[])", (order_ids,))
    if existing:
        if len(existing) != 340:
            raise ValueError("The fixture is partially present. Use a fresh demo database to avoid mixing datasets.")
        print(f"SV3 dataset already loaded through {max(row['created_at'] for row in existing).date()}.")
        return None

    catalog = {name: fetch(cursor, sql) for name, sql in CATALOG_SQL.items()}
    slots = fetch(cursor, """
        SELECT id, branch_id, slot_date, start_time, end_time, max_capacity, booked_count
        FROM branch_time_slots WHERE slot_date BETWEEN %s AND %s
        ORDER BY id FOR UPDATE
    """, (end - timedelta(days=DAYS - 1), end))
    data = generate(catalog, end, slots)
    validate(data)
    for table, rows in data.items():
        insert_rows(cursor, table, rows)

    seeded_slots = {str(slot["id"]) for slot in data["branch_time_slots"]}
    accepted_ids = {order["id"] for order in data["orders"] if order["status"] in ACCEPTED}
    additional_bookings = Counter(
        str(booking["slot_id"]) for booking in data["bookings"]
        if str(booking["slot_id"]) not in seeded_slots and booking["order_id"] in accepted_ids
    )
    for slot_id, count in additional_bookings.items():
        cursor.execute("""
            UPDATE branch_time_slots
            SET booked_count = booked_count + %s, version = version + 1
            WHERE id = %s AND booked_count + %s <= max_capacity
        """, (count, slot_id, count))
        if cursor.rowcount != 1:
            raise ValueError(f"Capacity changed for slot {slot_id}. Retry the seed.")
    return data


def print_counts(data):
    for table, rows in data.items():
        print(f"{table:23} {len(rows):5}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write the fixture to the configured demo PostgreSQL.")
    parser.add_argument("--end", type=date.fromisoformat, default=date.today() - timedelta(days=1))
    args = parser.parse_args()
    if args.end >= date.today():
        parser.error("--end must be before today")
    if not args.apply:
        data = generate(preview_catalog(), args.end)
        validate(data)
        print_counts(data)
        return

    with connect() as db, db.cursor() as cursor:
        data = seed(cursor, args.end)
    if data:
        print_counts(data)


if __name__ == "__main__":
    main()
