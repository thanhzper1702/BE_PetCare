"""One-time, transactional upgrade of the known SV3 classroom fixture only."""
import argparse
from collections import Counter
from datetime import datetime
from pathlib import Path
import secrets
import os
import subprocess
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo

import bcrypt
import psycopg
from psycopg.rows import dict_row

from dataset import row_id
from demo_history import TABLES, generate

BACKUP = "petcare_sv3_before_demo2"
BASE = Path(__file__).resolve().parents[2]
LEGACY = "select id from users where role='CUSTOMER' and email like '%@seed.petcare.invalid' and password_hash='!sv3-demo-disabled'"
OLD_ORDERS = f"select id from orders where user_id in ({LEGACY}) and session_id like 'sv3-%'"
NEW = "select id from users where role='CUSTOMER' and email like '%@demo.petcare.invalid'"
NEW_ORDERS = f"select id from orders where user_id in ({NEW}) and session_id like 'pcdemo2-%'"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def connect(write=False):
    cfg = dict(line.split("=", 1) for line in (BASE/".env").read_text(encoding="utf-8-sig").splitlines()
               if "=" in line and not line.startswith("#"))
    u = urlsplit(cfg["SPRING_DATASOURCE_URL"].removeprefix("jdbc:"))
    require(u.scheme == "postgresql" and u.hostname and u.path, "Expected project PostgreSQL")
    return psycopg.connect(host=u.hostname, port=u.port or 5432, dbname=u.path[1:],
        user=cfg["SPRING_DATASOURCE_USERNAME"], password=cfg["SPRING_DATASOURCE_PASSWORD"],
        sslmode="require", connect_timeout=10, row_factory=dict_row,
        options="-c search_path=public -c lock_timeout=5000 -c statement_timeout=60000"
                + ("" if write else " -c default_transaction_read_only=on"))


def read_catalog(db):
    queries = {
        "branches": "select id, code, district, city from branches order by code",
        "products": "select id, name, category, pet_type, slug, stock_qty, price from products order by code",
        "services": """select s.id, s.name, s.slug, s.pet_type, s.category, s.price, s.duration_minutes,
            s.reminder_cycle_days, bs.branch_id from branch_services bs join pet_services s
            on s.id=bs.service_id order by bs.branch_id, s.code""",
        "combos": "select id, service_id, product_id, combo_price from combo_packages order by code",
        "vouchers": "select * from vouchers order by code",
        "slots": f"""select s.id, branch_id, slot_date, start_time, end_time, max_capacity,
            booked_count-coalesce(x.n,0) booked_count from branch_time_slots s left join
            (select slot_id,count(*) n from bookings where status<>'CANCELLED' and order_id in ({OLD_ORDERS})
             group by slot_id) x on x.slot_id=s.id order by s.id"""
    }
    return {key: db.execute(sql).fetchall() for key, sql in queries.items()}


def prepare():
    now = datetime.now(ZoneInfo("Asia/Ho_Chi_Minh")).replace(tzinfo=None, microsecond=0)
    with connect() as db:
        catalog = read_catalog(db)
    data = generate(catalog, now)
    for name, rows in data.items():
        print(name, len(rows))
    print("statuses", Counter(o["status"] for o in data["orders"]))
    print("months", sorted(Counter(o["created_at"].strftime("%Y-%m") for o in data["orders"]).items()))
    print("reviews", Counter(o["target_type"] for o in data["reviews"]))
    print("rated products", len({r["product_id"] for r in data["reviews"] if r["product_id"]}))
    print("rated services", len({r["service_id"] for r in data["reviews"] if r["service_id"]}))
    return data, catalog

def setup_passwords(users):
    # DPAPI: only the current Windows account can unseal this local demo credential file.
    path = BASE/".petcare-demo"/"accounts.xml"
    path.parent.mkdir(exist_ok=True)
    # A failed database transaction can leave the encrypted vault behind.
    if path.exists():
        path = path.with_name("accounts-"+datetime.now().strftime("%Y%m%d-%H%M%S")+".xml")
    entries = []
    for u in users:
        password = secrets.token_urlsafe(18)
        u["password_hash"] = bcrypt.hashpw(password.encode(), bcrypt.gensalt(10, prefix=b"2a")).decode()
        entries.append(u["email"]+","+password)
    script = """
    $ErrorActionPreference='Stop'
    $entries = [Console]::In.ReadToEnd() | ConvertFrom-Csv -Header Email,Password
    $vault = foreach ($e in $entries) {
        [pscredential]::new($e.Email,(ConvertTo-SecureString $e.Password -AsPlainText -Force))
    }
    if ($vault.Count -ne 144) {throw 'Incomplete account vault'}
    $vault | Export-Clixml -LiteralPath $env:PETCARE_VAULT -NoClobber
    $check = Import-Clixml -LiteralPath $env:PETCARE_VAULT
    if ($check.Count -ne 144 -or $check[0].GetNetworkCredential().Password -ne $entries[0].Password) {
        throw 'Credential vault validation failed'
    }
    """
    require(os.name == "nt", "This credential vault requires Windows")
    subprocess.run(["pwsh.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                   input="\n".join(entries), text=True, cwd=BASE, check=True,
                   env=dict(os.environ, PETCARE_VAULT=str(path)))
    require(path.is_file(), "Account vault was not created")
    print("Encrypted Windows vault", path.name)


def scalar(db, query):
    return next(iter(db.execute(query).fetchone().values()))


def check_scope(db):
    # Match the UUIDs from BOTH old scripts. A similar-looking email/session is not enough.
    users = {row_id("users", i) for i in range(1, 41)}
    orders = {row_id("orders", i) for i in range(340)}
    orders.update(str(x["id"]) for x in db.execute(
        "select md5('petcare-sv3-append-order-'||n)::uuid id from generate_series(1,24) n"))
    require({str(r["id"]) for r in db.execute(LEGACY)} == users, "Unexpected SV3 customers")
    require({str(r["id"]) for r in db.execute(OLD_ORDERS)} == orders, "Unexpected SV3 order list")
    require(not scalar(db, f"select count(*) from ({NEW}) u"), "Demo already installed")
    require(not scalar(db, f"select count(*) from reviews where order_id in ({OLD_ORDERS}) or user_id in ({LEGACY})"),
            "Existing customer reviews linked to old fixture")
    require(not scalar(db, f"select count(*) from notifications where user_id in ({LEGACY}) or order_code in "
                      f"(select order_code from orders where id in ({OLD_ORDERS}))"), "Existing notifications")
    require(not scalar(db, f"select count(*) from orders where id not in ({OLD_ORDERS}) and "
                      f"(user_id in ({LEGACY}) or referrer_user_id in ({LEGACY}))"), "External references")
    require(not scalar(db, f"select count(*) from tracking_events where session_id like 'sv3-%' and "
                      f"user_id is not null and user_id not in ({LEGACY})"), "External event actor")
    require(not scalar(db, f"select count(*) from payment_transactions where order_id in ({OLD_ORDERS}) "
                      "and raw_callback_query is not null"), "Found gateway callback on historical fixture")


def archive_and_remove(db):
    # No cascade outside the known fixture. The archive is created in this same transaction.
    db.execute(f"create schema {BACKUP}")
    db.execute(f"revoke all on schema {BACKUP} from public")
    predicates = {
        "users": (f"id in ({LEGACY})", 40),
        "pets": (f"user_id in ({LEGACY})", 60),
        "orders": (f"id in ({OLD_ORDERS})", 364),
        "order_items": (f"order_id in ({OLD_ORDERS})", None),
        "bookings": (f"order_id in ({OLD_ORDERS})", None),
        "payment_transactions": (f"order_id in ({OLD_ORDERS})", 347),
        "care_reminders": (f"user_id in ({LEGACY}) and booking_id in (select id from bookings where order_id in ({OLD_ORDERS}))", 61),
        "security_audit_logs": ("user_agent='PetCare SV3 simulation' and details like '%SV3:%'", 45),
        "tracking_events": ("""session_id like 'sv3-%' and event_id like 'sv3-%'
            and user_agent in ('PetCare SV3 simulation','PetCare SV3 simulated flagged agent')
            and metadata_json::jsonb->>'synthetic'='true'""", 3612),
    }
    for table, (condition, expected) in predicates.items():
        db.execute(f"create table {BACKUP}.{table} as select * from {table} where {condition}")
        count = scalar(db, f"select count(*) from {BACKUP}.{table}")
        require(count == expected if expected is not None else count > 0, f"Archive mismatch: {table}/{count}")
    db.execute(f"create table {BACKUP}.branch_time_slots as select * from branch_time_slots")
    db.execute(f"create table {BACKUP}.vouchers as select id, used_count from vouchers")
    for table in ["products", "pet_services"]:
        db.execute(f"create table {BACKUP}.{table} as select id, review_count, rating_avg from {table}")
    db.execute(f"revoke all on all tables in schema {BACKUP} from public")
    require(not scalar(db, f"select count(*) from care_reminders where booking_id in "
                      f"(select id from {BACKUP}.bookings) and id not in (select id from {BACKUP}.care_reminders)"),
            "Foreign reminder in SV3 history")
    for table in reversed(predicates):
        db.execute(f"delete from {table} where id in (select id from {BACKUP}.{table})")


def insert_data(db, data):
    for name in TABLES:
        rows = data[name]
        if not rows:
            continue
        keys = list(rows[0])
        with db.cursor() as c, c.copy(f"copy {name} ({','.join(keys)}) from stdin") as stream:
            for row in rows:
                stream.write_row(tuple(row[k] for k in keys))
    # The former SV3 scripts never consumed voucher counters. Preserve non-fixture use.
    db.execute(f"""update vouchers v set used_count=used_count+x.n from (
        select voucher_id, count(*) n from orders where id in ({NEW_ORDERS}) and voucher_id is not null
        group by voucher_id) x where v.id=x.voucher_id""")
    # Keep today's stock snapshot, as the history predates that snapshot.
    db.execute(f"""update branch_time_slots s set booked_count=x.n,version=s.version+1 from (
        select a.id, count(b.id) n from branch_time_slots a left join bookings b on b.slot_id=a.id
        and b.status<>'CANCELLED' where a.id in (select slot_id from {BACKUP}.bookings
        union select slot_id from bookings where order_id in ({NEW_ORDERS})) group by a.id
        ) x where s.id=x.id and s.booked_count<>x.n""")
    for table, column in [("products", "product_id"), ("pet_services", "service_id")]:
        db.execute(f"""update {table} t set rating_avg=x.rating,review_count=x.n from
            (select {column} id,round(avg(rating),1) rating,count(*) n from reviews
             where {column} is not null group by {column}) x where x.id=t.id""")


def validate(db):
    queries = {
        "wrong purchase": """select count(*) from reviews r left join orders o on r.order_id=o.id
            where r.user_id in (select id from cohort) and (o.id is null or o.user_id<>r.user_id
            or o.status<>'COMPLETED' or r.created_at<=o.created_at or r.rating not between 1 and 5
            or r.comment not like '[Mô phỏng]%' or r.verified_purchase
            or not ((r.target_type='PRODUCT' and r.service_id is null and exists(select 1 from order_items i
            where i.order_id=o.id and i.product_id=r.product_id)) or (r.target_type='SERVICE' and r.product_id is null
            and exists(select 1 from bookings b where b.order_id=o.id and b.service_id=r.service_id
            and b.status='COMPLETED' and b.checked_in_at<r.created_at))))""",
        "invalid booking": """select count(*) from sample o join bookings b on b.order_id=o.id
            join pets p on p.id=b.pet_id join pet_services s on s.id=b.service_id join branch_time_slots t on t.id=b.slot_id
            where p.user_id<>o.user_id or s.pet_type not in ('ALL',p.species) or o.created_at>=b.booking_date+b.start_time
            or b.branch_id<>t.branch_id or b.booking_date<>t.slot_date or b.start_time<>t.start_time
            or not exists(select 1 from branch_services bs where bs.service_id=s.id and bs.branch_id=b.branch_id)
            or (b.status='CANCELLED')<>(o.status in ('FAILED','CANCELLED'))""",
        "wrong product": """select count(*) from sample o join order_items i on i.order_id=o.id
            join products p on i.product_id=p.id where i.unit_price_snapshot<>p.price or i.product_name_snapshot<>p.name
            or i.quantity<1 or not exists(select 1 from pets t where t.user_id=o.user_id and p.pet_type in ('ALL',t.species))""",
        "wrong order amount": """select count(*) from sample o where o.total_amount<>o.subtotal-o.discount_amount+o.shipping_fee
            or o.discount_amount<>o.cross_sell_discount+o.voucher_discount or o.subtotal<>
            coalesce((select sum(quantity*unit_price_snapshot) from order_items where order_id=o.id),0)
            +coalesce((select sum(service_price_snapshot) from bookings where order_id=o.id),0)
            or o.created_at<(select created_at from users where id=o.user_id) or o.referrer_user_id=o.user_id""",
        "payment mismatch": """select count(*) from sample o where
            1<>(select count(*) from payment_transactions p where p.order_id=o.id and p.amount=o.total_amount and
            (p.status='SUCCESS')=(o.status in ('COMPLETED','PAID')) and (p.paid_at is not null)=(p.status='SUCCESS')
            and not p.checksum_verified and p.raw_callback_query is null)""",
        "purchase event mismatch": """select count(*) from sample o where
            (o.status in ('COMPLETED','PAID'))::int<>(select count(*) from tracking_events e
             where e.event_name='purchase' and e.order_id=o.id::text and e.session_id=o.session_id and e.user_id=o.user_id
             and e.event_value=o.total_amount and e.occurred_at>o.created_at and e.utm_source=o.utm_source)""",
        "invalid capacity": """select count(*) from branch_time_slots t where booked_count not between 0 and max_capacity
            or booked_count<>(select count(*) from bookings b where b.slot_id=t.id and b.status<>'CANCELLED')""",
        "voucher limit": "select count(*) from vouchers where used_count>usage_limit",
        "future event": """select count(*) from tracking_events where session_id like 'pcdemo2-%'
            and occurred_at>now() at time zone 'Asia/Ho_Chi_Minh'""",
        "accounts": """select count(*) from users where id in (select id from cohort) and
            (password_hash not like '$2a$10$%' or not active or notify_promo_email or notify_vaccine_email)""",
    }
    prefix = f"with cohort as ({NEW}), sample as (select * from orders where id in ({NEW_ORDERS})) "
    for title, q in queries.items():
        require(scalar(db, prefix+q) == 0, title)
    for table, column in [("products", "product_id"), ("pet_services", "service_id")]:
        require(scalar(db, f"""select count(*) from {table} t where review_count<>
            (select count(*) from reviews where {column}=t.id) or rating_avg<>
            (select round(avg(rating),1) from reviews where {column}=t.id)""")==0, "Ratings mismatch")
    print("Checks passed:",len(queries)+2)


def counts(db):
    return {table: scalar(db, f"select count(*) from {table}") for table in TABLES}


def replace(data, catalog):
    with connect(True) as db:
        db.execute("select pg_advisory_xact_lock(430984003)")
        db.execute("lock table "+",".join(TABLES+("products","pet_services","vouchers","branch_services","branches","combo_packages"))+
                   " in share row exclusive mode")
        check_scope(db)
        require(read_catalog(db) == catalog, "Catalog or booking count changed while preparing")
        before = counts(db)
        archive_and_remove(db)
        insert_data(db, data)
        validate(db)
        after = counts(db)
        for table in TABLES:
            removed = 0 if table in ("branch_time_slots","reviews","notifications") else scalar(
                db, f"select count(*) from {BACKUP}.{table}")
            require(after[table] == before[table]+len(data[table])-removed, f"Unexpected count: {table}")
        print("Before", before, "After", after)
    print("Committed", BACKUP)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--replace-sv3", action="store_true")
    opts = parser.parse_args()
    with connect() as conn:
        if scalar(conn, f"select count(*) from ({NEW}) t"):
            print("Already loaded. No data changed.")
            print(counts(conn))
            validate(conn)
            raise SystemExit(0)
        check_scope(conn)
    rows, source = prepare()
    if opts.replace_sv3:
        setup_passwords(rows["users"])
        replace(rows, source)
