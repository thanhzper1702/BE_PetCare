#!/usr/bin/env python3
"""Extract, transform and export PetCare analytics to CSV for BI and the SV3 report."""
import argparse
import csv
import json
from collections import Counter, defaultdict
from datetime import date, timedelta
from decimal import Decimal
from pathlib import Path

from dataset import ACCEPTED, AUTH_ALERTS, DAYS, PAID, generate, money, text_id, validate
from seed_history import connect, fetch, preview_catalog

EVENT_STAGES = {
    "page_view": 0, "product_view": 1, "service_view": 1, "select_timeslot": 2,
    "add_to_cart": 2, "click_cross_sell": 2, "begin_checkout": 3, "purchase": 4,
}
STAGES = ("visit", "view", "intent", "checkout", "purchase")
DATETIME_FIELDS = {
    "users": "created_at", "pets": "created_at", "branch_time_slots": "slot_date",
    "orders": "created_at", "order_items": None, "bookings": "booking_date",
    "payment_transactions": "created_at", "care_reminders": "due_date",
    "tracking_events": "occurred_at", "security_audit_logs": "created_at",
}

EXTRACT = {
    "orders": """SELECT id, user_id, order_code, order_type, pickup_branch_id, status, payment_method,
                        session_id, utm_source, total_amount, created_at
                 FROM orders WHERE created_at >= %s AND created_at < %s""",
    "bookings": """SELECT b.id, b.order_id, b.branch_id, b.booking_date, b.start_time, b.status
                   FROM bookings b
                   WHERE b.booking_date >= %s AND b.booking_date < %s""",
    "branch_time_slots": """SELECT id, branch_id, slot_date, start_time, max_capacity
                           FROM branch_time_slots WHERE slot_date >= %s AND slot_date < %s""",
    "tracking_events": """SELECT id, event_name, session_id, occurred_at, entity_type, entity_id, order_id,
                                 utm_source, device_type, metadata_json, is_suspicious
                          FROM tracking_events WHERE occurred_at >= %s AND occurred_at < %s""",
    "security_audit_logs": """SELECT id, action, is_anomalous, created_at FROM security_audit_logs
                              WHERE created_at >= %s AND created_at < %s""",
}


def month(value):
    return value.strftime("%Y-%m")


def channel(raw):
    return (raw or "").strip().lower() or "direct"


def percent(numerator, denominator):
    return money(Decimal(numerator) * 100 / denominator, "0.1") if denominator else Decimal(0)


def describe(rows):
    summaries = []
    for table, values in rows.items():
        field = DATETIME_FIELDS[table]
        dates = [value[field] for value in values if field and value.get(field) is not None]
        summaries.append({
            "table": table, "rows": len(values),
            "first": min(dates) if dates else "", "last": max(dates) if dates else "",
        })
    return summaries


def branch_keys(event):
    refs = set()
    if event["entity_type"] == "BRANCH" and event["entity_id"]:
        refs.add(text_id(event["entity_id"]))
    try:
        metadata = json.loads(event["metadata_json"] or "{}")
    except (ValueError, TypeError):
        return refs
    if isinstance(metadata, dict) and metadata.get("branchId"):
        refs.add(str(metadata["branchId"]))
    return refs


def staged_sessions(events, accepted_orders):
    progress = defaultdict(int)
    counts = [0] * len(STAGES)
    ordered = sorted(events, key=lambda event: (event["occurred_at"], EVENT_STAGES[event["event_name"]]))
    for event in ordered:
        stage = EVENT_STAGES[event["event_name"]]
        session = event["session_id"]
        if not session or progress[session] != stage:
            continue
        if stage == len(STAGES) - 1 and accepted_orders.get(event["order_id"]) != session:
            continue
        counts[stage] += 1
        progress[session] += 1
    return counts


def summarize_funnel(orders, events, branches_by_order, branch_codes):
    base_events = [event for event in events if event["event_name"] in EVENT_STAGES and not event["is_suspicious"]]
    groups = defaultdict(list)
    # Assign branch membership from intent/booking/order, then keep every earlier event in that session.
    session_branches = defaultdict(set)
    for event in base_events:
        for key in branch_keys(event):
            session_branches[event["session_id"]].add(branch_codes.get(key, key))
    for order in orders:
        session_branches[order["session_id"]].update(branches_by_order[text_id(order["id"])])

    for event in base_events:
        for branch in {"ALL", *session_branches[event["session_id"]]}:
            for period in {"ALL", month(event["occurred_at"])}:
                for source in {"ALL", channel(event["utm_source"])}:
                    groups[period, branch, source].append(event)

    rows = []
    for (period, branch, source), group in sorted(groups.items()):
        accepted = {}
        for order in orders:
            if order["status"] not in ACCEPTED or (branch != "ALL" and branch not in branches_by_order[text_id(order["id"])]):
                continue
            if period != "ALL" and month(order["created_at"]) != period:
                continue
            if source != "ALL" and channel(order["utm_source"]) != source:
                continue
            accepted[text_id(order["id"])] = order["session_id"]
            accepted[order["order_code"]] = order["session_id"]
        counts = staged_sessions(group, accepted)
        for index, (stage, count) in enumerate(zip(STAGES, counts)):
            previous = counts[max(0, index - 1)]
            rows.append({
                "month": period, "branch": branch, "utm_source": source, "stage": stage, "sessions": count,
                "conversion_pct": percent(count, previous), "drop_off_pct": percent(previous - count, previous),
                "overall_conversion_pct": percent(counts[-1], counts[0]),
            })
    if not rows:
        return [{"month": "ALL", "branch": "ALL", "utm_source": "ALL", "stage": stage,
                 "sessions": 0, "conversion_pct": 0, "drop_off_pct": 0, "overall_conversion_pct": 0}
                for stage in STAGES]
    return rows


def aggregate(data, branches, end):
    branch_codes = {text_id(row["id"]): row["code"] for row in branches}
    # Tracking may identify the branch of a home-delivery session, but only bookings and pickup
    # branches attribute an order itself to a physical location on the admin dashboard.
    order_branches = defaultdict(set)
    for booking in data["bookings"]:
        order_branches[text_id(booking["order_id"])].add(branch_codes.get(text_id(booking["branch_id"]), "unknown"))
    for order in data["orders"]:
        branch = order["pickup_branch_id"]
        if branch is not None:
            order_branches[text_id(order["id"])].add(branch_codes.get(text_id(branch), "unknown"))

    monthly = defaultdict(list)
    sales = defaultdict(list)
    by_customer = defaultdict(list)
    distribution = Counter()
    for order in data["orders"]:
        key = month(order["created_at"])
        monthly[key].append(order)
        distribution["order_status", order["status"]] += 1
        distribution["order_type", order["order_type"]] += 1
        distribution["order_utm", channel(order["utm_source"])] += 1
        distribution["payment_method", order["payment_method"]] += 1
        for branch in order_branches[text_id(order["id"])] or {"unattributed"}:
            distribution["order_branch", branch] += 1
        if order["status"] in ACCEPTED:
            sales[order["order_type"]].append(order)
            by_customer[text_id(order["user_id"])].append(order)

    event_devices = {}
    spam = Counter()
    for event in sorted(data["tracking_events"], key=lambda event: event["occurred_at"]):
        if event["is_suspicious"]:
            if event["event_name"] == "affiliate_click":
                spam[month(event["occurred_at"])] += 1
            continue
        if event["event_name"] == "page_view":
            event_devices.setdefault(event["session_id"], event["device_type"])
    for device in event_devices.values():
        distribution["session_device", device] += 1

    auth = Counter(month(log["created_at"]) for log in data["security_audit_logs"]
                   if log["is_anomalous"] and log["action"] in AUTH_ALERTS)
    trend = []
    for key in sorted(set(monthly) | set(spam) | set(auth)):
        orders = monthly[key]
        trend.append({
            "month": key, "orders": len(orders),
            "accepted_orders": sum(order["status"] in ACCEPTED for order in orders),
            "accepted_order_value": sum(money(order["total_amount"]) for order in orders if order["status"] in ACCEPTED),
            "paid_order_value": sum(money(order["total_amount"]) for order in orders if order["status"] in PAID),
            "failed_orders": sum(order["status"] == "FAILED" for order in orders),
            "cancelled_orders": sum(order["status"] == "CANCELLED" for order in orders),
            "suspicious_affiliate_clicks": spam[key], "auth_anomalies": auth[key],
        })

    heatmap_booked = Counter()
    capacity = Counter()
    for booking in data["bookings"]:
        if booking["status"] in {"CONFIRMED", "CHECKED_IN", "COMPLETED"}:
            branch = branch_codes.get(text_id(booking["branch_id"]), "unknown")
            slot = str(booking["start_time"])[:5]
            for period in ("ALL", month(booking["booking_date"])):
                heatmap_booked[period, branch, slot] += 1
    for row in data["branch_time_slots"]:
        branch = branch_codes.get(text_id(row["branch_id"]), "unknown")
        slot = str(row["start_time"])[:5]
        for period in ("ALL", month(row["slot_date"])):
            capacity[period, branch, slot] += row["max_capacity"]
    heatmap = [
        {"month": key[0], "branch": key[1], "start_time": key[2], "booked": heatmap_booked[key],
         "capacity": capacity[key], "utilization_pct": percent(heatmap_booked[key], capacity[key])}
        for key in sorted(capacity.keys() | heatmap_booked.keys())
    ]

    segments = {"new": [], "returning": [], "loyal": [], "vip": []}
    for orders in by_customer.values():
        frequency = len(orders)
        segment = "new" if frequency == 1 else "returning" if frequency <= 3 else "loyal" if frequency <= 6 else "vip"
        recency = (end - max(order["created_at"] for order in orders).date()).days
        monetary = sum(money(order["total_amount"]) for order in orders)
        paid_value = sum(money(order["total_amount"]) for order in orders if order["status"] in PAID)
        segments[segment].append((recency, frequency, monetary, paid_value))
    clv = []
    for segment, customers in segments.items():
        count = len(customers)
        cumulative = sum(entry[2] for entry in customers)
        clv.append({
            "segment": segment, "customers": count, "observed_order_value": cumulative,
            "paid_order_value": sum(entry[3] for entry in customers),
            "avg_observed_clv": money(Decimal(cumulative) / count) if count else 0,
            "avg_recency_days": money(Decimal(sum(entry[0] for entry in customers)) / count) if count else 0,
            "avg_frequency": money(Decimal(sum(entry[1] for entry in customers)) / count) if count else 0,
        })

    cross_sell = []
    for kind in ("BOOKING_ONLY", "PRODUCT_ONLY", "MIXED_CROSS_SELL"):
        orders = sales[kind]
        amount = sum(money(order["total_amount"]) for order in orders)
        cross_sell.append({"order_type": kind, "orders": len(orders), "accepted_order_value": amount,
                           "avg_order_value": money(Decimal(amount) / len(orders)) if orders else 0})

    return {
        "table_summary": describe(data), "distribution": [
            {"dimension": dim, "value": value, "count": count}
            for (dim, value), count in sorted(distribution.items())
        ],
        "monthly": trend, "heatmap": heatmap, "cross_sell": cross_sell, "clv": clv,
        "funnel": summarize_funnel(data["orders"], data["tracking_events"], order_branches, branch_codes),
    }


def extract_table_summary(cursor, start, end):
    tables = {
        "users": "users WHERE id IN (SELECT user_id FROM orders WHERE created_at >= %s AND created_at < %s)",
        "pets": "pets WHERE user_id IN (SELECT user_id FROM orders WHERE created_at >= %s AND created_at < %s)",
        "order_items": "order_items WHERE order_id IN (SELECT id FROM orders WHERE created_at >= %s AND created_at < %s)",
        "payment_transactions": "payment_transactions WHERE order_id IN (SELECT id FROM orders WHERE created_at >= %s AND created_at < %s)",
        "care_reminders": """care_reminders WHERE booking_id IN
                            (SELECT id FROM bookings WHERE booking_date >= %s AND booking_date < %s)""",
    }
    summaries = []
    for table, clause in tables.items():
        field = DATETIME_FIELDS[table]
        dates = f"MIN({field}) AS first, MAX({field}) AS last" if field else "NULL AS first, NULL AS last"
        result = fetch(cursor, f"SELECT COUNT(*) AS rows, {dates} FROM {clause}", (start, end))[0]
        summaries.append({"table": table, **result})
    return summaries


def extract(end):
    start = end - timedelta(days=DAYS - 1)
    with connect() as db, db.cursor() as cursor:
        cursor.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY")
        branches = fetch(cursor, "SELECT id, code FROM branches ORDER BY code")
        exclusive_end = end + timedelta(days=1)
        data = {table: fetch(cursor, query, (start, exclusive_end)) for table, query in EXTRACT.items()}
        extra_summary = extract_table_summary(cursor, start, exclusive_end)
    return data, branches, extra_summary


def export(directory, tables):
    directory.mkdir(parents=True, exist_ok=True)
    schemas = {
        "distribution": ("dimension", "value", "count"),
        "monthly": ("month", "orders", "accepted_orders", "accepted_order_value", "paid_order_value",
                    "failed_orders", "cancelled_orders", "suspicious_affiliate_clicks", "auth_anomalies"),
        "heatmap": ("month", "branch", "start_time", "booked", "capacity", "utilization_pct"),
    }
    for name, rows in tables.items():
        fields = list(rows[0]) if rows else schemas[name]
        path = directory / f"{name}.csv"
        with path.open("w", encoding="utf-8-sig", newline="") as output:
            writer = csv.DictWriter(output, fieldnames=fields)
            writer.writeheader()
            writer.writerows(rows)
        print(f"{path}: {len(rows)} rows")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true", help="Extract from the offline historical fixture.")
    parser.add_argument("--end", type=date.fromisoformat, default=date.today() - timedelta(days=1))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.end > date.today() or (args.preview and args.end == date.today()):
        parser.error("Use a date up to today, or a past date for --preview")
    extra_summary = []
    if args.preview:
        catalog = preview_catalog()
        data = generate(catalog, args.end)
        validate(data)
        branches = catalog["branches"]
    else:
        data, branches, extra_summary = extract(args.end)
    tables = aggregate(data, branches, args.end)
    tables["table_summary"].extend(extra_summary)
    export(args.output, tables)


if __name__ == "__main__":
    main()
