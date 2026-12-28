"""Generate historical PetCare facts without writing to a database."""
import json
import re
from collections import Counter, defaultdict
from datetime import datetime, time, timedelta
from decimal import Decimal, ROUND_HALF_UP
from random import Random
from uuid import NAMESPACE_URL, uuid5

DAYS = 180
MONTH_ORDERS = (38, 45, 52, 60, 68, 77)
BRANCHES = ("br_q1", "br_pn", "br_td", "br_cg")
SLOTS = ("08:30", "09:30", "10:30", "13:30", "14:30", "15:30", "16:30", "18:00", "19:00")
CHANNELS = ("google_seo", "facebook", "direct", "tiktok", "affiliate", "email")
MEDIA = ("organic", "social", "none", "social", "referral", "email")
ACCEPTED = {"COMPLETED", "PAID", "PROCESSING"}
PAID = {"COMPLETED", "PAID"}
DEVICES = ("mobile", "desktop", "tablet")
AUTH_ALERTS = {"LOGIN_FAILED", "LOGIN_RATE_LIMITED", "ACCESS_DENIED"}
TABLES = (
    "users", "pets", "branch_time_slots", "orders", "order_items", "bookings",
    "payment_transactions", "care_reminders", "tracking_events", "security_audit_logs",
)


def row_id(table, key):
    return str(uuid5(NAMESPACE_URL, f"https://petcare.example.invalid/sv3/v1/{table}/{key}"))


def money(value, digits="0.01"):
    return Decimal(str(value)).quantize(Decimal(digits), rounding=ROUND_HALF_UP)


def at(day, hour=7, minute=0):
    return datetime.combine(day, time(hour, minute))


def text_id(value):
    return str(value) if value is not None else None


def generate(catalog, end, existing_slots=()):
    random = Random(430984)
    start = end - timedelta(days=DAYS - 1)
    data = {table: [] for table in TABLES}
    branches = {row["code"]: row for row in catalog["branches"]}
    branches = [branches[code] for code in BRANCHES]
    products = catalog["products"]
    services = {text_id(row["id"]): row for row in catalog["pet_services"]}
    products_by_id = {text_id(row["id"]): row for row in products}
    service_ids = defaultdict(set)
    for mapping in catalog["branch_services"]:
        service_ids[text_id(mapping["branch_id"])].add(text_id(mapping["service_id"]))
    staff = catalog["staff"][0]["id"]

    per_user_pets = defaultdict(list)
    for index in range(1, 41):
        user = {
            "id": row_id("users", index), "full_name": f"Khách mô phỏng {index:02}",
            "email": f"khach{index:02}@seed.petcare.invalid", "phone": f"000000{index:04}",
            "password_hash": "!sv3-demo-disabled", "role": "CUSTOMER", "referral_code": f"SEED_REF{index:02}",
            "created_at": at(start - timedelta(days=random.randint(1, 35))),
            "default_address": f"Địa chỉ mô phỏng {index:02}",
            "notify_vaccine_email": False, "notify_promo_email": False,
        }
        data["users"].append(user)
        for number in range(2 if index <= 20 else 1):
            species = random.choices(("DOG", "CAT"), (60, 40))[0]
            breeds = ("Poodle", "Corgi", "Pomeranian", "Golden Retriever") if species == "DOG" else (
                "Anh lông ngắn", "Ba Tư", "Ragdoll", "Mướp"
            )
            pet = {
                "id": row_id("pets", f"{index}/{number}"), "user_id": user["id"],
                "name": f"Bé {index:02}-{number + 1}", "species": species, "breed": random.choice(breeds),
                "weight_kg": money(random.randint(20, 280) / 10),
                "last_vaccine_date": end - timedelta(days=random.randint(10, 360)),
                "created_at": user["created_at"], "notes": "Hồ sơ mô phỏng SV3",
            }
            data["pets"].append(pet)
            per_user_pets[user["id"]].append(pet)

    # Keep the first three CLV groups exact and concentrate remaining accepted orders in VIP.
    customers = data["users"]
    quotas = [1] * 18 + [2, 3] * 6 + [5] * 7 + [70, 71, 72]
    accepted_users = [user for user, quota in zip(customers, quotas) for _ in range(quota)]
    random.shuffle(accepted_users)
    statuses = ["COMPLETED"] * 231 + ["PAID"] * 48 + ["CANCELLED"] * 27 + ["FAILED"] * 17
    random.shuffle(statuses)
    types = ["BOOKING_ONLY"] * 109 + ["PRODUCT_ONLY"] * 122 + ["MIXED_CROSS_SELL"] * 109
    random.shuffle(types)
    home_deliveries = set(random.sample(
        [index for index, kind in enumerate(types) if kind != "BOOKING_ONLY"], 129
    ))
    order_dates = []
    for period, count in enumerate(MONTH_ORDERS):
        dates = [start + timedelta(days=period * 30 + day) for day in range(30)]
        if period == 5:
            # Reserve enough late dates for the COD processing orders.
            sample = random.choices(dates[:-7], [1.6 if day.weekday() >= 5 else 1 for day in dates[:-7]], k=count - 20)
            sample += random.choices(dates[-7:], [1.6 if day.weekday() >= 5 else 1 for day in dates[-7:]], k=19)
            sample.append(end)
        else:
            sample = random.choices(dates, [1.6 if day.weekday() >= 5 else 1 for day in dates], k=count)
            if period == 0:
                sample[0] = start
        order_dates.extend(sorted(sample))
    processing_positions = set(random.sample(range(len(order_dates) - 20, len(order_dates)), 17))

    slots = {
        (text_id(slot["branch_id"]), slot["slot_date"], str(slot["start_time"])[:5]): dict(slot)
        for slot in existing_slots
    }
    voucher_candidates = [v for v in catalog["vouchers"] if v["active"] and v["code"] in {
        "PETCARE15", "COMBO50K", "NEWPET30K"
    }]
    status_index = 0
    cancel_count = 0
    for index, (day, kind) in enumerate(zip(order_dates, types)):
        status = "PROCESSING" if index in processing_positions else statuses[status_index]
        if status != "PROCESSING":
            status_index += 1
        user = accepted_users.pop() if status in ACCEPTED else random.choice(customers)
        created = at(day, 8, random.randrange(25))
        branch = random.choices(branches, (36, 26, 22, 16))[0]
        source = random.choices(CHANNELS, (26, 24, 18, 14, 10, 8))[0]
        affiliate = random.choice([ref for ref in customers[35:40] if ref["id"] != user["id"]]) if source == "affiliate" else None
        order_id = row_id("orders", index)
        order_code = f"PC7{index + 1:05}"
        session = f"sv3-session-{index + 1:04}"
        has_booking = kind != "PRODUCT_ONLY"
        mixed = kind == "MIXED_CROSS_SELL"
        home = index in home_deliveries
        payment = "VNPAY"
        if status == "PROCESSING" or (status in PAID and random.random() < 0.28):
            payment = "PAY_AT_STORE"
        service = None
        combo = None
        if has_booking:
            pet = random.choice(per_user_pets[user["id"]])
            available = [
                services[key] for key in sorted(service_ids[text_id(branch["id"])])
                if services[key]["pet_type"] in (pet["species"], "ALL")
            ]
            if not available:
                raise ValueError(f"No compatible services for {branch['code']} / {pet['species']}")
            eligible_combos = [
                entry for entry in catalog["combo_packages"]
                if text_id(entry["service_id"]) in {text_id(item["id"]) for item in available}
            ]
            if mixed and eligible_combos and random.random() < 0.35:
                combo = random.choice(eligible_combos)
                service = services[text_id(combo["service_id"])]
            else:
                service = random.choice(available)
            booking = create_booking(
                random, slots, data, end, created, branch, service, pet, status, order_id, order_code, staff
            )
            cycle = service["reminder_cycle_days"]
            if status == "COMPLETED" and cycle:
                due = booking["booking_date"] + timedelta(days=cycle)
                data["care_reminders"].append({
                    "id": row_id("care_reminders", index), "user_id": user["id"], "booking_id": booking["id"],
                    "pet_id": pet["id"], "recommended_service_id": service["id"], "due_date": due,
                    "reminder_type": "VACCINE" if service["category"] == "VACCINATION" else "SPA",
                    "status": "SENT" if due <= end else "PENDING", "sent_at": at(due, 8) if due <= end else None,
                })

        selected_products = []
        if kind != "BOOKING_ONLY":
            item_count = random.choices((1, 2, 3), (32, 47, 21))[0]
            combo_product = products_by_id[text_id(combo["product_id"])] if combo else None
            product_pool = [product for product in products if product != combo_product]
            selected_products = random.sample(product_pool, item_count - int(combo is not None))
            if combo_product:
                selected_products.insert(0, combo_product)
        service_total = money(service["price"]) if service else Decimal(0)
        product_total = Decimal(0)
        combo_saving = Decimal(0)
        combo_product_price = Decimal(0)
        for item_index, product in enumerate(selected_products):
            quantity = random.choices((1, 2, 3), (74, 20, 6))[0]
            price = money(product["price"])
            product_total += price * quantity
            applies_combo = combo is not None and item_index == 0
            if applies_combo:
                saving = service_total + price - money(combo["combo_price"])
                if saving > money(price / 10, "1"):
                    combo_saving = saving
                    combo_product_price = price
            data["order_items"].append({
                "id": row_id("order_items", f"{index}/{item_index}"), "order_id": order_id,
                "product_id": product["id"], "combo_id": combo["id"] if applies_combo else None,
                "product_name_snapshot": product["name"], "unit_price_snapshot": price,
                "quantity": quantity, "is_cross_sell": mixed,
            })

        subtotal = service_total + product_total
        cross_sell = combo_saving + money((product_total - combo_product_price) / 10, "1") if mixed else Decimal(0)
        voucher, voucher_discount = select_voucher(
            random, voucher_candidates, status, created, subtotal, cross_sell
        )
        # Home delivery on historical orders follows the specification's 30,000 VND tariff.
        shipping_fee = 30000 if home and not has_booking and subtotal - cross_sell - voucher_discount < 499000 else 0
        discount = cross_sell + voucher_discount
        total = subtotal - discount + shipping_fee
        reason = None
        response = None
        if status == "FAILED":
            response = random.choice(("24", "51", "11"))
            reason = f"VNPAY_FAILED_{response}"
        elif status == "CANCELLED":
            reason = "EXPIRED_5M_UNPAID" if cancel_count < 17 else random.choice(("CUSTOMER_CANCELLED", "ADMIN_CANCELLED"))
            cancel_count += 1
        order = {
            "id": order_id, "user_id": user["id"], "order_code": order_code, "order_type": kind,
            "delivery_method": "HOME_DELIVERY" if home else "PICKUP_AT_BRANCH", "payment_method": payment,
            "status": status, "customer_name": user["full_name"], "customer_email": user["email"],
            "customer_phone": user["phone"], "shipping_address": user["default_address"] if home else None,
            "pickup_branch_id": branch["id"] if not home else None, "subtotal": subtotal,
            "cross_sell_discount": cross_sell, "voucher_discount": voucher_discount,
            "discount_amount": discount, "shipping_fee": shipping_fee, "total_amount": total,
            "voucher_id": voucher["id"] if voucher else None, "voucher_code": voucher["code"] if voucher else None,
            "utm_source": source, "utm_medium": MEDIA[CHANNELS.index(source)], "utm_campaign": f"sv3_{source}",
            "ref_code": affiliate["referral_code"] if affiliate else None,
            "referrer_user_id": affiliate["id"] if affiliate else None, "session_id": session,
            "commission_amount": money(total / 20) if affiliate and status in PAID else Decimal(0),
            "cancel_reason": reason, "created_at": created, "expires_at": created + timedelta(minutes=5),
            "abandoned_email_sent_at": created + timedelta(days=1) if status in {"FAILED", "CANCELLED"} else None,
        }
        data["orders"].append(order)
        if payment == "VNPAY" or status in PAID:
            paid = status in PAID
            data["payment_transactions"].append({
                "id": row_id("payment_transactions", index), "order_id": order_id, "txn_ref": f"TXN_{order_code}",
                "amount": total, "status": "SUCCESS" if paid else "FAILED",
                "vnp_response_code": ("00" if paid else response) if payment == "VNPAY" else None,
                "vnp_transaction_no": str(70000000 + index) if paid and payment == "VNPAY" else None,
                "checksum_verified": payment == "VNPAY" and (paid or response is not None),
                "paid_at": created + timedelta(minutes=2) if paid else None, "created_at": created,
            })
        add_order_events(random, data, order, branch, service, selected_products)

    # Keep a representative mix of due and already-sent reminders.
    reminders = data["care_reminders"]
    data["care_reminders"] = Random(430984).sample(reminders, min(54, len(reminders)))
    add_background_events(random, data, start, branches, products, list(services.values()), customers[35:40])
    add_audit_logs(data, start, customers)
    return data


def create_booking(random, slots, data, end, created, branch, service, pet, status, order_id, order_code, staff):
    branch_id = text_id(branch["id"])
    closing = time.fromisoformat(re.findall(r"\d{2}:\d{2}", branch["open_hours"])[-1])
    order_day = created.date()
    nearby = min(end, order_day + timedelta(days=1))
    peak_day = min(end, order_day + timedelta(days=(13 - order_day.toordinal() % 14)))
    eligible = []
    for day in dict.fromkeys((nearby, order_day, peak_day)):
        for hour in SLOTS:
            begins = datetime.combine(day, time.fromisoformat(hour))
            if begins <= created or (begins + timedelta(minutes=service["duration_minutes"])).time() > closing:
                continue
            slot = slots.get((branch_id, day, hour))
            if slot and status in ACCEPTED and slot["booked_count"] >= slot["max_capacity"]:
                continue
            default_weight = 1 if hour in {"13:30", "18:00", "19:00"} else 3
            peak = branch["code"] in BRANCHES[:2] and hour in {"09:30", "10:30", "15:30", "16:30"}
            weight = 8 if peak else default_weight
            if peak and day == peak_day:
                weight *= 7
            if peak and slot and slot["booked_count"] > 0:
                weight *= 15
            eligible.append((day, hour, slot, weight))
    if not eligible:
        raise ValueError(f"No available historical slot for {order_code}")
    day, hour, slot, _ = random.choices(eligible, [candidate[3] for candidate in eligible])[0]
    starts = time.fromisoformat(hour)
    ends = (datetime.combine(day, starts) + timedelta(hours=1)).time()
    if slot is None:
        slot = {
            "id": row_id("branch_time_slots", f"{branch_id}/{day}/{hour}"), "branch_id": branch["id"],
            "slot_date": day, "start_time": starts, "end_time": ends, "max_capacity": 4, "booked_count": 0,
        }
        data["branch_time_slots"].append(slot)
        slots[branch_id, day, hour] = slot
    if status in ACCEPTED:
        slot["booked_count"] += 1
    booking = {
        "id": row_id("bookings", order_code), "order_id": order_id, "branch_id": branch["id"], "slot_id": slot["id"],
        "service_id": service["id"], "pet_id": pet["id"], "booking_date": day,
        "start_time": starts, "end_time": ends, "pet_name_snapshot": pet["name"],
        "service_price_snapshot": money(service["price"]), "notes": "Lịch sử mô phỏng SV3",
        "status": "COMPLETED" if status == "COMPLETED" else "CONFIRMED" if status in ACCEPTED else "CANCELLED",
        "qr_token": f"PETCARE-QR|{order_code}|{branch['code']}|{day}|{hour}|{row_id('qr', order_code)[-12:]}",
        "qr_signature": "0" * 64,
        "checked_in_at": datetime.combine(day, starts) if status == "COMPLETED" else None,
        "checked_in_by_staff_id": staff if status == "COMPLETED" else None,
    }
    data["bookings"].append(booking)
    return booking


def select_voucher(random, candidates, status, created, subtotal, cross_sell):
    eligible = [v for v in candidates if subtotal >= money(v["min_order_value"])
                and (not v["expires_at"] or created <= v["expires_at"])]
    if not eligible or status not in ACCEPTED or random.random() >= 0.30:
        return None, Decimal(0)
    voucher = random.choice(eligible)
    value = money(voucher["discount_value"])
    if voucher["discount_type"] == "PERCENT":
        value = money(subtotal * value / 100, "1")
        if voucher["max_discount"] is not None:
            value = min(value, money(voucher["max_discount"]))
    return voucher, min(value, subtotal - cross_sell)


def session_fields(random, session, source, ref_code=None, user_id=None):
    return {
        "session_id": session, "user_id": user_id, "utm_source": source,
        "utm_medium": MEDIA[CHANNELS.index(source)], "utm_campaign": f"sv3_{source}", "ref_code": ref_code,
        "device_type": random.choices(DEVICES, (48, 42, 10))[0],
        "ip_address": f"192.0.2.{random.randint(1, 254)}", "user_agent": "PetCare SV3 simulation",
    }


def add_event(data, fields, name, occurred, path="/", entity_type=None, entity_id=None,
              branch_id=None, order_id=None, value=None, suspicious=False, sequence=0):
    key = f"sv3-{fields['session_id']}-{name}-{sequence}"
    data["tracking_events"].append({
        **fields, "id": row_id("tracking_events", key), "event_id": key, "event_name": name,
        "occurred_at": occurred, "page_path": path, "entity_type": entity_type,
        "entity_id": text_id(entity_id), "order_id": text_id(order_id), "event_value": value,
        "metadata_json": json.dumps({"synthetic": True, "branchId": text_id(branch_id)}),
        "is_suspicious": suspicious,
    })


def add_order_events(random, data, order, branch, service, products):
    created = order["created_at"]
    fields = session_fields(random, order["session_id"], order["utm_source"], order["ref_code"], order["user_id"])
    branch_id = branch["id"]
    target = service if service else products[0]
    target_type = "SERVICE" if service else "PRODUCT"
    path = f"/{'dich-vu' if service else 'san-pham'}/{target['slug']}"
    add_event(data, fields, "page_view", created - timedelta(minutes=4), branch_id=branch_id)
    add_event(data, fields, f"{target_type.lower()}_view", created - timedelta(minutes=3),
              path, target_type, target["id"], branch_id)
    add_event(data, fields, "select_timeslot" if service else "add_to_cart", created - timedelta(minutes=2),
              path, target_type, target["id"], branch_id)
    if order["voucher_id"]:
        add_event(data, fields, "apply_voucher", created - timedelta(seconds=75), "/gio-hang", branch_id=branch_id)
    add_event(data, fields, "begin_checkout", created - timedelta(minutes=1), "/thanh-toan", branch_id=branch_id)
    if order["status"] in ACCEPTED:
        add_event(data, fields, "purchase", created + timedelta(minutes=2), "/payment/vnpay-return",
                  "ORDER", order["id"], branch_id, order["id"], order["total_amount"])


def add_background_events(random, data, start, branches, products, services, referrers):
    for index in range(910):
        day = start + timedelta(days=index % DAYS)
        fields = session_fields(random, f"sv3-visit-{index:04}", random.choices(CHANNELS, (26, 24, 18, 14, 10, 8))[0])
        branch_id = random.choices(branches, (36, 26, 22, 16))[0]["id"]
        add_event(data, fields, "page_view", at(day), branch_id=branch_id)
        if index < 470:
            is_service = index % 2 == 0
            entry = random.choice(services if is_service else products)
            add_event(data, fields, "service_view" if is_service else "product_view", at(day, 7, 1),
                      f"/{'dich-vu' if is_service else 'san-pham'}/{entry['slug']}",
                      "SERVICE" if is_service else "PRODUCT", entry["id"], branch_id)
            if index < 140:
                add_event(data, fields, "select_timeslot" if is_service else "add_to_cart", at(day, 7, 2), branch_id=branch_id)
            if index < 10:
                add_event(data, fields, "begin_checkout", at(day, 7, 3), "/thanh-toan", branch_id=branch_id)

    for index in range(180):
        fields = session_fields(random, f"sv3-affiliate-{index:03}", "affiliate", referrers[index % 5]["referral_code"])
        add_event(data, fields, "affiliate_click", at(start + timedelta(days=index), 12))
    for period in range(6):
        fields = session_fields(random, f"sv3-flagged-{period}", "affiliate", referrers[period % 5]["referral_code"])
        fields["ip_address"] = f"198.51.100.{period + 1}"
        fields["user_agent"] = "PetCare SV3 simulated flagged agent"
        base = at(start + timedelta(days=period * 30 + 14), 12)
        for index in range(8):
            add_event(data, fields, "affiliate_click", base + timedelta(seconds=index * 3), suspicious=True, sequence=index)


def add_audit_logs(data, start, customers):
    actions = (
        ("LOGIN_FAILED", "FAILED", 14), ("LOGIN_RATE_LIMITED", "BLOCKED", 4),
        ("ACCESS_DENIED", "DENIED", 7), ("VNPAY_IPN_CHECKSUM", "FAILED", 3),
        ("VNPAY_RETURN_CHECKSUM", "FAILED", 2), ("VNPAY_LATE_CONFLICT", "CONFLICT", 3),
        ("AFFILIATE_BURST", "FLAGGED", 6), ("QR_VERIFY", "FAILED", 3), ("QR_CHECKIN", "FAILED", 3),
    )
    for action, status, count in actions:
        for index in range(count):
            period = index % 6
            day = start + timedelta(days=period * 30 + 14)
            data["security_audit_logs"].append({
                "id": row_id("security_audit_logs", f"{action}/{index}"),
                "user_id": customers[index]["id"] if action in AUTH_ALERTS else None,
                "action": action, "status": status, "is_anomalous": action != "LOGIN_FAILED" or index >= 5,
                "details": f"Bản ghi mô phỏng SV3: {action}", "created_at": at(day, 12, index),
                "ip_address": f"198.51.100.{period + 1}", "user_agent": "PetCare SV3 simulation",
            })


def validate(data):
    orders = {text_id(row["id"]): row for row in data["orders"]}
    purchases = [row for row in data["tracking_events"] if row["event_name"] == "purchase"]
    assert len(orders) == 340
    assert Counter(row["status"] for row in orders.values()) == {
        "COMPLETED": 231, "PAID": 48, "PROCESSING": 17, "CANCELLED": 27, "FAILED": 17,
    }
    assert len(purchases) == len({row["order_id"] for row in purchases}) == 296
    for event in purchases:
        order = orders[event["order_id"]]
        assert order["status"] in ACCEPTED and order["session_id"] == event["session_id"]
        assert order["total_amount"] == event["event_value"]
    for order in orders.values():
        assert order["subtotal"] - order["discount_amount"] + order["shipping_fee"] == order["total_amount"]
        assert order["referrer_user_id"] != order["user_id"]
        assert order["expires_at"] - order["created_at"] == timedelta(minutes=5)
        assert order["discount_amount"] == order["cross_sell_discount"] + order["voucher_discount"]
    bookings = Counter(text_id(row["slot_id"]) for row in data["bookings"] if row["status"] != "CANCELLED")
    pets = {row["id"]: row for row in data["pets"]}
    for booking in data["bookings"]:
        order = orders[booking["order_id"]]
        assert pets[booking["pet_id"]]["user_id"] == order["user_id"]
        assert booking["booking_date"] >= order["created_at"].date()
        assert (booking["status"] != "CANCELLED") == (order["status"] in ACCEPTED)
    for table, rows in data.items():
        assert len(rows) == len({row["id"] for row in rows}), table
    for slot in data["branch_time_slots"]:
        assert 0 <= slot["booked_count"] == bookings[text_id(slot["id"])] <= slot["max_capacity"]
