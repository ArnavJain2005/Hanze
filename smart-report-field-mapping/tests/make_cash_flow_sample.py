"""Writes try-it/cash-flow-results.zip and try-it/cash-flow-ledger.json.

The business is invented. The files follow the reporting 1.1 layout, so they stand in for real
Ecosphere results in demos and tests. The app never calculates these figures; this script plays
the part of the calculation engine. Run: python3 tests/make_cash_flow_sample.py
"""

import json
import zipfile
from datetime import date
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "try-it"
START = date(2027, 1, 1)
RATES = [0, 0.04, 0.05, 0.06, 0.08]
HEAD = {
    "reportVersion": "1.1",
    "currency": "EUR",
    "rateUnit": "effective annual decimal",
    "dayCount": "ACT_365_FIXED",
    "mock": True,
}
WORKSHOP, RIDERS, COURIER = "act-workshop", "seg-riders", "act-courier"


def money(x):
    return round(x, 8) + 0.0


def npv(flows, rate):
    return sum(a / (1 + rate) ** ((d - START).days / 365) for d, a, _, _ in flows)


def irr(flows):
    signs = {a > 0 for _, a, _, _ in flows if a}
    if len(signs) < 2:
        return None
    low, high = 0.0, 1.0
    if npv(flows, low) * npv(flows, high) > 0:
        return None
    for _ in range(200):
        mid = (low + high) / 2
        low, high = (mid, high) if npv(flows, low) * npv(flows, mid) > 0 else (low, mid)
    return low


def payback(balances, key, invested):
    if not invested:
        return {"status": "NO_INVESTMENT", "date": None, "days": None}
    for i, b in enumerate(balances):
        if all(x[key] >= 0 for x in balances[i:]):
            return {"status": "AVAILABLE", "date": b["date"], "days": b["elapsedDays"]}
    return {"status": "NOT_RECOVERED", "date": None, "days": None}


def view(flows, rate):
    events, balances, nominal, discounted = [], [], 0, 0
    for day, amount, kind, period in flows:
        days = (day - START).days
        factor = 1 / (1 + rate) ** (days / 365)
        nominal += amount
        discounted += amount * factor
        closing = {
            "date": day.isoformat(),
            "elapsedDays": days,
            "cumulativeNominal": money(nominal),
            "cumulativePV": money(discounted),
            "gap": money(nominal - discounted),
        }
        events.append(
            {"kind": kind, "amount": amount, "period": period, "discountFactor": factor,
             "presentValue": money(amount * factor), **closing}
        )
        if balances and balances[-1]["date"] == closing["date"]:
            balances.pop()
        balances.append(closing)
    bought = [f for f in flows if f[2].endswith("Investment")]
    invested, root = -sum(f[1] for f in bought), irr(flows)
    value = npv(flows, rate)
    grid = {i / 50 for i in range(51)} | ({root} if root else set())
    return {
        "rate": rate,
        "events": events,
        "balances": balances,
        "indicators": {
            "totalInvestment": invested,
            "netCashFlow": money(nominal),
            "npv": money(value),
            "irr": root,
            "irrStatus": "UNIQUE" if root else "ONE_SIGN",
            "roi": nominal / invested if invested else None,
            "profitabilityIndex": 1 + value / -npv(bought, rate) if invested else None,
            "capitalRatioStatus": "AVAILABLE" if invested else "NO_INVESTMENT",
            "maximumFunding": max(0, -min(b["cumulativeNominal"] for b in balances)),
            "payback": payback(balances, "cumulativeNominal", invested),
            "discountedPayback": payback(balances, "cumulativePV", invested),
        },
        "npvProfile": [{"rate": r, "npv": money(npv(flows, r))} for r in sorted(grid)],
    }


def history(actor, name, role, rate, flows, active, totals=None):
    out = {
        "actorId": actor, "name": name, "role": role, "activePeriods": active,
        "valuationDate": START.isoformat(), "rateSource": "INTEREST", "appliedAnnualRate": rate,
        "base": view(flows, rate),
        "alternatives": [view(flows, r) for r in RATES if r != rate],
    }
    return out | ({"totals": totals} if totals else {})


def statement(actor, name, role, rate, revenue, expenses, capital=0, invested=0, size=None):
    operating = revenue - expenses
    return {
        "actorId": actor, "name": name, "role": role, "appliedAnnualRate": rate,
        "rateSource": "INTEREST", "size": size,
        "netPerMember": (operating - invested) / size if size else None,
        "revenue": revenue, "operatingExpenses": expenses, "operatingCashFlow": operating,
        "investment": invested, "netValue": operating - invested,
        "capitalCashFlow": capital, "netCashFlow": operating + capital,
    }


PERIODS = [
    ("Jan–Jun 2027", date(2027, 1, 1), date(2027, 7, 1), 6),
    ("Jul 2027–Dec 2028", date(2027, 7, 1), date(2029, 1, 1), 18),
]


def evaluation(label, path, markets, rate, rows):
    """rows: per period (variant, revenue, own costs, courier fee, bought, sold)."""
    periods, flows, sums = [], {WORKSHOP: [], RIDERS: [], COURIER: []}, {}
    for n, ((name, start, end, months), row) in enumerate(zip(PERIODS, rows), 1):
        variant, revenue, costs, fee, bought, sold = row
        actors = [
            statement(WORKSHOP, "Repair workshop", "actor", rate, revenue, costs + fee,
                      sold - bought, bought),
            statement(RIDERS, "Bike riders", "segment", 0, 0, revenue, size=400),
        ]
        if fee:
            actors.append(statement(COURIER, "Courier partner", "actor", 0.08, fee, 0))
        if bought:
            kind = "initialInvestment" if n == 1 else "subsequentInvestment"
            flows[WORKSHOP].append((start, -bought, kind, n))
        if sold:
            flows[WORKSHOP].append((date(2028, 12, 31), sold, "residualValue", n))
        for a in actors:
            flows[a["actorId"]].append((end, a["operatingCashFlow"], "operating", n))
            total = sums.setdefault(a["actorId"], dict.fromkeys(
                ["revenue", "operatingExpenses", "operatingCashFlow", "investment",
                 "capitalCashFlow", "netCashFlow"], 0))
            for key in total:
                total[key] += a[key]
        periods.append(HEAD | {
            "actors": actors, "duration": {"amount": months, "unit": "month"},
            "modelName": "Bike repair", "variant": variant,
            "variantId": variant.lower().replace(" ", "-"), "markets": markets,
            "period": {"number": n, "name": name, "amount": months, "unit": "month",
                       "startDate": start.isoformat(), "endDateExclusive": end.isoformat()},
        })
    people = [(WORKSHOP, "Repair workshop", "actor", rate), (RIDERS, "Bike riders", "segment", 0),
              (COURIER, "Courier partner", "actor", 0.08)]
    actors = [
        history(a, name, role, r, sorted(flows[a], key=lambda f: f[0]),
                [p["period"]["number"] for p in periods
                 if any(x["actorId"] == a for x in p["actors"])], sums[a])
        for a, name, role, r in people if flows[a]
    ]
    return {"name": label, "reporting": HEAD | {
        "evaluation": label, "path": path, "markets": markets, "periods": periods,
        "actors": actors, "operatingTiming": "endDateExclusive"}}


def single(variant, markets, actors):
    return {"kind": "single", "reporting": HEAD | {
        "modelName": "Bike repair", "variant": variant, "markets": markets,
        "duration": {"amount": 3, "unit": "month"}, "actors": actors}}


def ledger():
    flows = [(START, -5000, "initialInvestment", 0)] + [
        (date(2027 + y, 1, 1), 1000, "operating", y) for y in range(1, 8)]
    return {"reporting": HEAD | {
        "evaluation": "Cargo bike purchase", "path": None, "markets": [], "periods": [],
        "actors": [history(WORKSHOP, "Repair workshop", "actor", 0.05, flows,
                           list(range(1, 8)))]}}


def main():
    files = {
        "evaluations/01-steady.json": ("Steady workshop", "evaluation", evaluation(
            "Steady workshop", "Workshop only", [], 0.04,
            [("Workshop only", 9000, 6000, 0, 0, 0), ("Workshop only", 27000, 18000, 0, 0, 0)])),
        "evaluations/02-pickup.json": ("Pickup service", "evaluation", evaluation(
            "Pickup service", "Add pickup", ["More riders", "Higher price"], 0.06,
            [("Workshop only", 10000, 11000, 0, 20000, 0),
             ("Pickup by courier", 60000, 18000, 4500, 0, 3000)])),
        "ledger.json": ("Cargo bike purchase", "ledger", ledger()),
        "singles/01-workshop-only.json": ("Bike repair / Workshop only", "single", single(
            "Workshop only", [], [
                statement(WORKSHOP, "Repair workshop", "actor", 0.04, 4500, 3000),
                statement(RIDERS, "Bike riders", "segment", 0, 0, 4500, size=300)])),
        "singles/02-pickup.json": ("Bike repair / Pickup by courier", "single", single(
            "Pickup by courier", ["More riders"], [
                statement(WORKSHOP, "Repair workshop", "actor", 0.04, 8000, 4200),
                statement(COURIER, "Courier partner", "actor", 0.08, 1200, 0),
                statement(RIDERS, "Bike riders", "segment", 0, 0, 8000, size=400)])),
    }
    index = HEAD | {"reports": [
        {"file": f, "label": label, "kind": kind} for f, (label, kind, _) in files.items()]}
    with zipfile.ZipFile(OUT / "cash-flow-results.zip", "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in [("index.json", index)] + [(f, v[2]) for f, v in files.items()]:
            entry = zipfile.ZipInfo(name, (2026, 12, 23, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(entry, json.dumps(data, ensure_ascii=False, indent=1))
    (OUT / "cash-flow-ledger.json").write_text(
        json.dumps(files["ledger.json"][2], ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


main()
