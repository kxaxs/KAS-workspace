# -*- coding: utf-8 -*-
"""Отчёт по операторам и регионам для составления карты брендов.
Результат пишет в data/operators_report.txt (UTF-8)."""
import csv
from collections import defaultdict
from pathlib import Path

DATA = Path(__file__).resolve().parent.parent / "data"

def read_csv(name):
    with open(DATA / name, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.reader(f, delimiter=";")
        next(reader)  # header
        for row in reader:
            if len(row) >= 8:
                yield row

out = []

# --- DEF: операторы по ёмкости и по числу диапазонов ---
ops_cap = defaultdict(int)
ops_rows = defaultdict(int)
ops_inn = {}
for r in read_csv("DEF-9xx.csv"):
    ops_cap[r[4]] += int(r[3])
    ops_rows[r[4]] += 1
    ops_inn[r[4]] = r[7]

out.append("=== DEF-9xx: операторы (по ёмкости, топ-80) ===")
for name, cap in sorted(ops_cap.items(), key=lambda x: -x[1])[:80]:
    out.append(f"{cap:>10,}  {ops_rows[name]:>5} диап.  ИНН {ops_inn[name]}  {name}")
out.append(f"\nВсего уникальных операторов DEF: {len(ops_cap)}")

# --- DEF: уникальные регионы ГАР ---
regs = set()
for r in read_csv("DEF-9xx.csv"):
    regs.add(r[6])
out.append(f"\n=== DEF-9xx: уникальные территории ГАР: {len(regs)} ===")
for x in sorted(regs):
    out.append("  " + x)

# --- ABC: код -> доминирующий субъект РФ и город (по ёмкости) ---
def subject(gar):
    parts = [p for p in gar.split("|") if p]
    return parts[-1] if parts else gar

def city(gar):
    for p in gar.split("|"):
        p = p.strip()
        if p.startswith("г. "):
            return p[3:]
    return ""

for fn in ("ABC-3xx.csv", "ABC-4xx.csv", "ABC-8xx.csv"):
    subj = defaultdict(lambda: defaultdict(int))
    cit = defaultdict(lambda: defaultdict(int))
    oper = defaultdict(lambda: defaultdict(int))
    for r in read_csv(fn):
        cap = int(r[3])
        subj[r[0]][subject(r[6])] += cap
        c = city(r[6])
        if c:
            cit[r[0]][c] += cap
        oper[r[0]][r[4]] += cap
    out.append(f"\n=== {fn}: код -> субъект / город / топ-оператор ===")
    for code in sorted(subj):
        s = max(subj[code].items(), key=lambda x: x[1])
        c = max(cit[code].items(), key=lambda x: x[1])[0] if cit[code] else "-"
        o = max(oper[code].items(), key=lambda x: x[1])
        total = sum(subj[code].values())
        share = s[1] / total * 100 if total else 0
        out.append(f"  {code}: {s[0]} ({share:.0f}%), город: {c}, оператор: {o[0]} ({o[1]/total*100:.0f}%)")

(DATA / "operators_report.txt").write_text("\n".join(out), encoding="utf-8")
print("OK, report written:", DATA / "operators_report.txt")
