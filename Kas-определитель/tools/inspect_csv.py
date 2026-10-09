# -*- coding: utf-8 -*-
"""Разведка CSV-дампов реестра нумерации Минцифры (кодировка cp1251)."""
import csv
import sys
from collections import Counter
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
DATA = Path(__file__).resolve().parent.parent / "data"

def read_csv(name):
    with open(DATA / name, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.reader(f, delimiter=";")
        header = next(reader)
        return header, list(reader)

# --- DEF 9xx (мобильные) ---
header, rows = read_csv("DEF-9xx.csv")
print("DEF header:", header)
print("DEF rows:", len(rows))
ops = Counter(r[4] for r in rows)
print("\nТоп-40 операторов DEF (по числу диапазонов):")
for name, cnt in ops.most_common(40):
    print(f"  {cnt:6d}  {name}")

regions = Counter(r[6] for r in rows)
print("\nПримеры регионов ГАР (топ-10):")
for name, cnt in regions.most_common(10):
    print(f"  {cnt:6d}  {name}")

print("\nПервые 3 строки DEF:")
for r in rows[:3]:
    print(" ", r)

# --- ABC 8xx (спецкоды) ---
header8, rows8 = read_csv("ABC-8xx.csv")
codes8 = Counter(r[0] for r in rows8)
print("\nABC-8xx: строки", len(rows8), "коды:", sorted(codes8))
print("Примеры строк 800/809:")
for r in rows8:
    if r[0] in ("800", "809"):
        print(" ", r)
        if r[0] == "809":
            break

# --- ABC 3xx/4xx: сколько кодов, примеры ---
for fn in ("ABC-3xx.csv", "ABC-4xx.csv"):
    h, rr = read_csv(fn)
    codes = Counter(r[0] for r in rr)
    print(f"\n{fn}: строк {len(rr)}, уникальных кодов {len(codes)}")
    print("  пример кодов:", sorted(codes)[:10], "...", sorted(codes)[-5:])
    # регион по коду: сколько уникальных region_gar на код (проверяем, что код = один регион)
    multi = 0
    by_code = {}
    for r in rr:
        by_code.setdefault(r[0], Counter())[r[6]] += int(r[3])
    for c, regs in by_code.items():
        if len(regs) > 2:
            multi += 1
            if multi <= 5:
                print(f"  код {c} содержит {len(regs)} регионов, топ: {regs.most_common(3)}")
    print(f"  кодов с >2 регионами: {multi} из {len(by_code)}")
