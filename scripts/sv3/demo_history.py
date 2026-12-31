"""PetCare classroom history. Generate rows in memory, never call payment/mail providers."""
from collections import Counter, defaultdict
from datetime import datetime, time, timedelta
from random import Random
from uuid import NAMESPACE_URL, uuid5

from dataset import (CHANNELS, SLOTS, PAID, add_event, at, money, session_fields, select_voucher)

DOMAIN = "@demo.petcare.invalid"
PREFIX = "pcdemo2-"
TABLES = ("users", "pets", "branch_time_slots", "orders", "order_items", "bookings",
          "payment_transactions", "care_reminders", "reviews", "notifications",
          "tracking_events", "security_audit_logs")


def uid(kind, key):
    return str(uuid5(NAMESPACE_URL, f"https://demo.petcare.invalid/history/v2/{kind}/{key}"))


def customers(rng, branches, start, data):
    surnames = "Nguyễn Trần Phạm Lê Đỗ Võ Vũ Bùi Hoàng Huỳnh Phan Đặng Trương Đinh Lý Cao".split()
    given = ("Minh Anh|Bảo Châu|Gia Hân|Thanh Thảo|Hà My|Ngọc Trâm|Minh Khang|Nhật Minh|Quốc Huy|"
             "Tú Anh|Hải Đăng|Anh Thư|Đức Anh|Khánh Vy|Thu Hà|Mai Phương|Trọng Nghĩa|Hồng Nhung|"
             "Ngọc Linh|Phương Nam|Anh Khoa|Như Quỳnh|Khánh An|Gia Bảo|Bảo Ngọc|Hoài An|"
             "Minh Quân|Quang Hưng|Thu Trang|Phúc Lâm|Khánh Duy|Hải Yến|Kim Ngân|Tuấn Kiệt").split("|")
    names = rng.sample([s+" "+g for s in surnames for g in given], 144)
    pet_names = "Mít Đậu Bông Kem Bắp Miu Bơ Xám Mochi Mỡ Gấu Sữa Cốm Tôm Nâu Gạo Mây Bim Bún Milo Cam Tí Mun Sóc".split()
    breeds = {"DOG": [("Poodle", 3, 8), ("Corgi", 8, 14), ("Phốc sóc", 2, 5), ("Golden Retriever", 23, 34)],
              "CAT": [("Anh lông ngắn", 3, 7), ("Ba Tư", 3, 6), ("Mướp", 3, 5), ("Ragdoll", 4, 8)]}
    profiles = []
    for i, name in enumerate(names, 1):
        branch = rng.choices(branches, [34, 26, 19, 21])[0]
        created = at(start - timedelta(days=rng.randint(3, 45)), rng.randint(8, 21))
        user = dict(id=uid("customers", i), full_name=name, email=f"pc{i:03}{DOMAIN}",
                    phone=f"00091{i:05}", role="CUSTOMER", password_hash="!preview-only",
                    referral_code=f"PCD2{i:04}", created_at=created,
                    default_address=f"Căn {i+100}, Khu nhà mẫu, {branch['district']}, {branch['city']}",
                    notify_vaccine_email=False, notify_promo_email=False, active=True)
        data["users"].append(user)
        pets = []
        for n, pet_name in enumerate(rng.sample(pet_names, 2 if i % 5 == 0 else 1)):
            species = rng.choices(["DOG", "CAT"], [55, 45])[0]
            breed, low, high = rng.choice(breeds[species])
            pet = dict(id=uid("pets", f"{i}/{n}"), user_id=user["id"], name=pet_name,
                       species=species, breed=breed, weight_kg=money(rng.uniform(low, high)),
                       last_vaccine_date=created.date()-timedelta(days=rng.randint(10, 290)),
                       created_at=created, notes="Hồ sơ thực hành PetCare")
            data["pets"].append(pet)
            pets.append(pet)
        profiles.append((user, pets, branch))
    return profiles


def schedule(rng, start, now):
    # Independent customer frequencies, spread visits over separate weeks for return buyers.
    quotas = [1]*56 + [2]*34 + [3]*20 + [5]*15 + [8]*13 + [10]*6
    rng.shuffle(quotas)
    dates = [start+timedelta(days=i) for i in range(180)]
    def weight(day):
        return (1 + (day-start).days/145) * (1.6 if day.weekday() >= 5 else 1) * (1.5 if day.day in (1, 15, 25) else 1)
    rows = []
    for i, visits in enumerate(quotas):
        available = dates[:]
        for _ in range(visits):
            day = rng.choices(available, list(map(weight, available)))[0]
            available = [d for d in available if abs((d-day).days) >= 6]
            rows.append((day, i, None))
    for index in range(37):
        rows.append((rng.choice(dates), rng.randrange(len(quotas)), "FAILED" if index < 14 else "CANCELLED"))
    # A few recent checkouts for the default day view, without fabricating future activity.
    if now.hour >= 11:
        today_users = {i for day, i, _ in rows if (now.date()-day).days < 6}
        for pos, (_, i, status) in enumerate(rows):
            if sum(day == now.date() and not s for day, _, s in rows) >= 7:
                break
            if not status and quotas[i] == 1 and i not in today_users:
                rows[pos] = now.date(), i, None
    result = []
    for day, i, failed in rows:
        upper = min(22*60+45, now.hour*60+now.minute-10) if day == now.date() else 22*60+45
        if upper < 420:
            day, upper = day - timedelta(days=1), 22*60+45
        minute = rng.choice([rng.randint(420, upper), min(upper, rng.randint(480, 730)),
                             rng.randint(max(420, upper-260), upper)])
        result.append((at(day, 0)+timedelta(minutes=minute, seconds=rng.randrange(60)), i, failed))
    return sorted(result)


def create_slot_booking(rng, slots, data, branch, service, pet, order_id, created, failed, occupied):
    choices = []
    duration = service["duration_minutes"]
    closing = time(20, 30) if branch["code"] == "br_cg" else time(21)
    for delay in range(5):
        day = created.date()+timedelta(days=delay)
        for hr in SLOTS:
            starts = datetime.combine(day, time.fromisoformat(hr))
            if starts < created+timedelta(minutes=35) or (pet["id"], day) in occupied:
                continue
            if duration < 1440 and starts+timedelta(minutes=duration) > datetime.combine(day, closing):
                continue
            key = branch["id"], day, hr
            slot = slots.get(key)
            if slot and slot["booked_count"] >= slot["max_capacity"]:
                continue
            weight = [4, 7, 4, 2, 1][delay] * (4 if hr in ("09:30", "15:30", "16:30") else 1)
            choices.append((key, starts, weight))
    key, starts, _ = rng.choices(choices, [c[-1] for c in choices])[0]
    branch_id, day, hr = key
    # A generated opening day has the same nine intake slots as SlotGeneratorService.
    for h in SLOTS:
        k = branch_id, day, h
        if k not in slots:
            t = datetime.combine(day, time.fromisoformat(h))
            slots[k] = dict(id=uid("slot", k), branch_id=branch_id, slot_date=day, start_time=t.time(),
                            end_time=(t+timedelta(hours=1)).time(), max_capacity=4, booked_count=0)
            data["branch_time_slots"].append(slots[k])
    if not failed:
        slots[key]["booked_count"] += 1
        occupied.add((pet["id"], day))
    booking = dict(id=uid("booking", order_id), order_id=order_id, branch_id=branch_id,
                   slot_id=slots[key]["id"], service_id=service["id"], pet_id=pet["id"],
                   booking_date=day, start_time=starts.time(), end_time=slots[key]["end_time"],
                   pet_name_snapshot=pet["name"], service_price_snapshot=service["price"],
                   status="CANCELLED" if failed else "CONFIRMED", qr_token="DEMO-"+order_id,
                   qr_signature="DEMO-NOT-VALID", checked_in_at=None, checked_in_by_staff_id=None)
    data["bookings"].append(booking)
    return booking, starts, starts+timedelta(minutes=duration)


def traffic(rng, data, session, created, source, branch, items, service, ref=None, user=None,
            order=None, paid_at=None, depth=4):
    fields = session_fields(rng, session, source, ref, user)
    campaigns = dict(google_seo="local_petcare", facebook="combo_cuoi_tuan", tiktok="petcare_video",
                     direct=None, affiliate="gioi_thieu_ban_be", email="cham_soc_dinh_ky")
    fields.update(utm_campaign=campaigns[source], user_agent="PetCare classroom v2")
    def emit(name, seconds, path="/", kind=None, target=None, seq=0, value=None):
        add_event(data, fields, name, created+timedelta(seconds=seconds), path, kind, target, branch,
                  target if kind == "ORDER" else None, value, sequence=seq)
    if ref:
        emit("affiliate_click", -940)
    emit("page_view", -900)
    if depth >= 2:
        if service:
            path = "/dich-vu/"+service["slug"]
            emit("service_view", -815, path, "SERVICE", service["id"])
            if depth >= 3:
                emit("select_timeslot", -740, "/dat-lich", "SERVICE", service["id"])
        for i, item in enumerate(items):
            path = "/san-pham/"+item["slug"]
            if service and i == 0:
                emit("click_cross_sell", -680, path, "PRODUCT", item["id"])
            emit("product_view", -640+120*i, path, "PRODUCT", item["id"], i)
            if depth >= 3:
                emit("add_to_cart", -570+120*i, path, "PRODUCT", item["id"], i)
    if order and order["voucher_id"]:
        emit("apply_voucher", -210, "/gio-hang")
    if depth >= 4:
        emit("begin_checkout", -100, "/thanh-toan")
    if order:
        order.update({k: fields[k] for k in ("utm_source", "utm_medium", "utm_campaign")})
        if paid_at:
            path = "/payment/vnpay-return" if order["payment_method"] == "VNPAY" else "/tai-khoan/don-hang"
            emit("purchase", (paid_at-created).total_seconds(), path, "ORDER", order["id"], value=order["total_amount"])


def review_text(rng, item, rating, pet):
    positive = {
        "ACCESSORY": ["Cầm chắc tay, phần hoàn thiện khá gọn.", "Đúng mẫu trên ảnh, dùng hằng ngày khá tiện."],
        "FOOD": ["Bé ăn hết phần nhỏ ngay lần đầu thử.", "Mùi vừa phải, bé nhà mình ăn khá hợp."],
        "HYGIENE": ["Dùng lúc vệ sinh cho bé khá tiện.", "Dễ dùng ở nhà, đóng gói sạch sẽ."],
        "HEALTH": ["Hộp nguyên vẹn và có ghi hạn sử dụng rõ.", "Nhân viên giải thích cách dùng rất kỹ."],
        "TOY": ["Bé chịu chơi lâu hơn mình nghĩ.", "Bé thích ngay khi mở gói, có lúc còn tha đi giấu."],
        "SPA": ["Bé được sấy khô kỹ, lúc đón về vẫn vui.", "Nhân viên hỏi kỹ tình trạng da trước khi tắm."],
        "GROOMING": ["Lông tỉa gọn đúng ý mình.", "Nhân viên rất kiên nhẫn dù bé hơi nhát."],
        "HOTEL": ["Khu lưu trú gọn gàng, nhân viên nhớ thói quen ăn của bé.", "Lúc đón bé, mình được báo lại giờ ăn và nghỉ."],
        "VACCINATION": ["Bác sĩ dặn kỹ cách theo dõi sau tiêm.", "Được nhắc lịch mũi tiếp theo trước khi về."],
        "VET_CHECKUP": ["Bác sĩ giải thích dễ hiểu và trả lời đủ câu hỏi.", "Bé hơi sợ nhưng được khám rất nhẹ nhàng."],
    }
    title = item["name"].split(" (")[0]
    if rating <= 3:
        msg = rng.choice(["Mình phải đợi khá lâu mới được hỗ trợ.", "Mình mong được tư vấn kỹ hơn trước khi chọn.",
                          "Thông tin lúc đặt còn ít, phải hỏi thêm khá nhiều."])
    else:
        msg = rng.choice(positive[item["category"]])
    name = pet["name"]
    extra = {
        5: ["Lần sau mình sẽ chọn lại.", "Chắc mình sẽ giới thiệu cho bạn cùng nuôi bé.",
            "Cảm ơn các bạn đã tư vấn nhiệt tình.", "Đúng như mô tả, mình hài lòng."],
        4: ["Mong có thêm ưu đãi cho khách quen.", "Giá hơi cao một chút.", "Ưng nhất là khâu tư vấn.",
            "Nếu có thêm hình thực tế trên web thì dễ chọn hơn."],
        3: ["Trải nghiệm ở mức tạm ổn.", "Mình sẽ cân nhắc thêm lần tới."],
        2: ["Chưa đúng kỳ vọng của mình.", "Mong cửa hàng cải thiện khâu hỗ trợ."],
        1: ["Mình khá thất vọng.", "Chưa muốn đặt lại lần nữa."],
    }
    style = Random(f"{name}/{title}/{rating}")
    intro = style.choice([f"Mình đặt {title} cho {name}.", f"{title} – bé {name}.",
                          f"Lần này mình chọn {title}.", f"Nhà mình đặt cho bé {name}."])
    return f"[Mô phỏng] {intro} {msg} {style.choice(extra[rating])}"


def generate(catalog, now):
    rng = Random(43098402)
    start = now.date()-timedelta(days=179)
    data = {name: [] for name in TABLES}
    branches = catalog["branches"]
    profiles = customers(rng, branches, start, data)
    slots = {(s["branch_id"], s["slot_date"], str(s["start_time"])[:5]): s.copy()
             for s in catalog["slots"]}
    available = defaultdict(list)
    for service in catalog["services"]:
        available[service["branch_id"]].append(service)
    occupied = set()
    products = catalog["products"]
    sold = Counter()
    reviewed = set()
    redeemed = Counter()
    reviews = []
    first_seen = {}
    for i, (created, index, failure) in enumerate(schedule(rng, start, now), 1):
        user, pets, branch = profiles[index]
        pet = rng.choice(pets)
        buyer = user["id"]
        order_id, code = uid("orders", i), f"PCD2{created:%y%m%d}{i:04}"
        first_seen.setdefault(buyer, created)
        source = rng.choices(CHANNELS, [29, 22, 19, 13, 10, 7])[0]
        ref = rng.choice([u for u, _, _ in profiles[:12] if u != user]) if source == "affiliate" else None
        kind = rng.choices(["PRODUCT_ONLY", "BOOKING_ONLY", "MIXED_CROSS_SELL"], [43, 31, 26])[0]
        mixed = kind == "MIXED_CROSS_SELL"
        home = kind == "PRODUCT_ONLY" and rng.random() < .67
        store = not home and failure != "FAILED" and rng.random() < .43
        def compatible(item):
            return item["pet_type"] in ("ALL", pet["species"])
        pool = [p for p in products if compatible(p) and p["stock_qty"] > 0
                and ("poodle" not in p["name"].lower() or pet["breed"] == "Poodle")]
        services = [s for s in available[branch["id"]] if compatible(s)]
        service = booking = combo = None
        items = []
        complete_at = created+timedelta(hours=rng.randint(28, 74) if home else rng.randint(3, 20))
        if kind != "PRODUCT_ONLY":
            pairs = [(c, p, s) for c in catalog["combos"] for p in pool if c["product_id"] == p["id"]
                     for s in services if c["service_id"] == s["id"]]
            if mixed and pairs and rng.random() < .26:
                combo, product, service = rng.choice(pairs)
                items.append(product)
            else:
                service = rng.choices(services, [1/(1+sold[s["id"]])**.5 for s in services])[0]
            booking, starts, complete_at = create_slot_booking(
                rng, slots, data, branch, service, pet, order_id, created, failure, occupied)
        status = failure or ("COMPLETED" if complete_at <= now else ("PROCESSING" if store else "PAID"))
        if booking and status == "COMPLETED":
            booking.update(status="COMPLETED", checked_in_at=starts-timedelta(minutes=rng.randint(0, 12)))
            if service["reminder_cycle_days"]:
                due = starts.date()+timedelta(days=service["reminder_cycle_days"])
                if due > now.date():
                    data["care_reminders"].append(dict(id=uid("reminder", i), user_id=buyer, booking_id=booking["id"],
                        pet_id=pet["id"], recommended_service_id=service["id"], due_date=due, status="PENDING",
                        reminder_type="Tiêm phòng định kỳ" if service["category"] == "VACCINATION" else "Chăm sóc Spa định kỳ"))
        if kind != "BOOKING_ONLY":
            count = rng.choices([1, 2, 3], [53, 34, 13])[0]
            while len(items) < count:
                choices = [p for p in pool if p not in items]
                weights = [(9 if not sold[p["id"]] else 1) * (2.3 if p["category"] in
                           ("FOOD", "ACCESSORY" if mixed else "HYGIENE") else 1) for p in choices]
                items.append(rng.choices(choices, weights)[0])
        gross = 0
        for j, product in enumerate(items):
            pair = combo if j == 0 else None
            qty = 1 if pair else rng.choices([1, 2, 3], [79, 17, 4])[0]
            gross += product["price"]*qty
            data["order_items"].append(dict(id=uid("items", f"{i}/{j}"), order_id=order_id,
                product_id=product["id"], combo_id=pair["id"] if pair else None, quantity=qty,
                product_name_snapshot=product["name"], unit_price_snapshot=product["price"], is_cross_sell=mixed))
        service_price = service["price"] if service else 0
        subtotal = gross+service_price
        cross = money(gross/10, "1") if mixed else 0
        if combo:
            cross = max(cross, service_price+items[0]["price"]-combo["combo_price"]+money((gross-items[0]["price"])/10, "1"))
        options = [v for v in catalog["vouchers"] if v["active"] and
                   (v["usage_limit"] is None or v["used_count"]+redeemed[v["id"]] < v["usage_limit"])
                   and (v["code"] != "COMBO50K" or combo)
                   and (v["code"] != "NEWPET30K" or created == first_seen[buyer])]
        voucher, discount = select_voucher(rng, options, status, created, subtotal, cross)
        if voucher:
            redeemed[voucher["id"]] += 1
        shipping = 25000 if home and gross < 499000 else 0
        total = subtotal+shipping-cross-discount
        response = rng.choice(["51", "11", "24"]) if failure == "FAILED" else None
        reason = ("VNPAY_FAILED_"+response if response else "CUSTOMER_CANCELLED") if failure else None
        order = dict(id=order_id, order_code=code, user_id=buyer, order_type=kind,
            delivery_method="HOME_DELIVERY" if home else "PICKUP_AT_BRANCH", payment_method="PAY_AT_STORE" if store else "VNPAY",
            status=status, customer_name=user["full_name"], customer_email=user["email"], customer_phone=user["phone"],
            shipping_address=user["default_address"] if home else None, pickup_branch_id=None if home else branch["id"],
            subtotal=subtotal, cross_sell_discount=cross, voucher_discount=discount, discount_amount=cross+discount,
            shipping_fee=shipping, total_amount=total, voucher_id=voucher["id"] if voucher else None,
            voucher_code=voucher["code"] if voucher else None, ref_code=ref["referral_code"] if ref else None,
            referrer_user_id=ref["id"] if ref else None, session_id=f"{PREFIX}order-{i:04}",
            commission_amount=money(total/20, "1") if ref and status in PAID else 0,
            cancel_reason=reason, created_at=created, expires_at=created+timedelta(minutes=5))
        data["orders"].append(order)
        paid_at = (complete_at if store else created+timedelta(seconds=rng.randint(36, 220))) if status in PAID else None
        data["payment_transactions"].append(dict(id=uid("payment", i), order_id=order_id, txn_ref=code,
            amount=total, status="SUCCESS" if paid_at else failure or "PENDING", paid_at=paid_at, created_at=created,
            vnp_response_code="00" if paid_at and not store else response, checksum_verified=False,
            vnp_transaction_no="DEMO-"+code if paid_at and not store else None))
        traffic(rng, data, order["session_id"], created, source, order["pickup_branch_id"], items,
                service, order["ref_code"], buyer, order, paid_at)
        if status == "COMPLETED":
            data["notifications"].append(dict(id=uid("notice", i), user_id=buyer, category="ORDER", tone="success",
                title="Đơn hàng đã hoàn tất", message=f"[Mô phỏng] Đơn {code} đã hoàn tất. Bạn có thể để lại đánh giá.",
                order_code=code, action_path="/tai-khoan/don-hang", is_read=(now-complete_at).days > 5, created_at=complete_at))
            for item in items+([service] if service else []):
                sold[item["id"]] += 1
                posted = complete_at+timedelta(hours=rng.randint(5, 144))
                if posted < now:
                    reviews.append((item, buyer, order_id, posted, pet, item == service))
    # Stagger signups. Referrers must exist before any referred session.
    for user, pets, _ in profiles[12:]:
        user["created_at"] = first_seen[user["id"]]-timedelta(hours=rng.randint(1, 160))
        for pet in pets:
            pet["created_at"] = user["created_at"]
    rng.shuffle(reviews)
    seen_pairs = set()
    for item, buyer, order_id, posted, pet, is_service in reviews:
        key = item["id"]
        if (buyer, key) in seen_pairs or (key in reviewed and rng.random() > .32):
            continue
        seen_pairs.add((buyer, key))
        reviewed.add(key)
        rating = rng.choices([1, 2, 3, 4, 5], [1, 3, 10, 33, 53])[0]
        data["reviews"].append(dict(id=uid("review", f"{order_id}/{key}"), user_id=buyer, order_id=order_id,
            target_type="SERVICE" if is_service else "PRODUCT", product_id=None if is_service else key,
            service_id=key if is_service else None, rating=rating, verified_purchase=False,
            comment=review_text(rng, item, rating, pet), created_at=posted))

    for i in range(3600):
        day = start+timedelta(days=rng.choices(range(180), range(180, 360))[0])
        when = min(at(day, rng.randrange(7, 23), rng.randrange(60)), now-timedelta(seconds=rng.randint(1, 1200)))
        source = rng.choices(CHANNELS, [25, 24, 15, 21, 9, 6])[0]
        ref = rng.choice(profiles[:12])[0]["referral_code"] if source == "affiliate" else None
        branch = rng.choice(branches)["id"]
        service = rng.choice(available[branch]) if rng.random() < .45 else None
        traffic(rng, data, f"{PREFIX}visit-{i}", when, source, branch, [] if service else [rng.choice(products)],
                service, ref, depth=rng.choices([1, 2, 3, 4], [36, 42, 16, 6])[0])
    for i in range(8):
        when = at(start+timedelta(days=10+i*23), 14, rng.randrange(55))
        fields = session_fields(rng, f"{PREFIX}burst-{i}", "affiliate", profiles[i][0]["referral_code"])
        fields.update(ip_address=f"198.51.100.{i+1}", user_agent="PetCare classroom v2", utm_campaign="gioi_thieu_ban_be")
        for j in range(8):
            add_event(data, fields, "affiliate_click", when+timedelta(seconds=j*3), suspicious=True, sequence=j)
        data["security_audit_logs"].append(dict(id=uid("audit", i), user_id=None, action="LOGIN_RATE_LIMITED",
            status="BLOCKED", is_anomalous=True, ip_address=f"203.0.113.{i+1}", user_agent="PetCare classroom v2",
            details="[Mô phỏng] Đăng nhập bất thường", created_at=when+timedelta(hours=3)))
    return data
