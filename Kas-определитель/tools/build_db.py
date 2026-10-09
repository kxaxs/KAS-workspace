# -*- coding: utf-8 -*-
"""Сборка компактной SQLite-базы numbers.db из CSV-реестра Минцифры.
Результат: android/app/src/main/assets/numbers.db — кладётся в APK как asset."""
import csv
import sqlite3
from collections import defaultdict
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data"
ASSETS = ROOT / "android" / "app" / "src" / "main" / "assets"
ASSETS.mkdir(parents=True, exist_ok=True)
DB_PATH = ASSETS / "numbers.db"

# ИНН -> бренд
BRAND_BY_INN = {
    "7713076301": "Билайн", "7812014560": "МегаФон", "7743895280": "T2 (Tele2)",
    "7740000076": "МТС", "7743200179": "Т-Мобайл", "7703383783": "ГЛОНАСС",
    "7705017253": "МТТ", "7701725181": "Yota", "7707049388": "Ростелеком",
    "7736264044": "СберМобайл", "9725152215": "Альфа-Мобайл", "9308013351": "РОС (ДНР)",
    "6661079603": "Мотив", "9402011009": "МКС", "2308210371": "К-Телеком",
    "7718999159": "КТК Телеком", "7727443720": "НМК", "7723635005": "Глобал Телеком",
    "7702527584": "Миранда-Медиа", "9705121882": "ВТБ Мобайл", "1655327859": "ТМТ",
    "9705251105": "Хэдвиг", "7710474375": "Минцифры", "7707840631": "Сим Телеком",
    "2310240077": "Агат", "7715650666": "Антарес", "9102282270": "Миртелеком",
    "7709219099": "ТТК", "7710016640": "МГТС", "9710027740": "Тве-Телеком",
    "7733808377": "Интернод", "7723613650": "Спринт", "7713621010": "Интеграл",
    "7717590050": "Арктур", "7841482919": "Миател", "2005503932": "Вайнах Телеком",
    "6163225548": "Экспресс Мобайл", "9722028932": "Мой Оператор", "7740000020": "Газпром Телеком",
    "9725007063": "Безлимит", "7715733344": "Иридиум", "7709362765": "ТТК-Связь",
    "7704330696": "Центр 2М", "3808084952": "ЭН+ Телеком", "0274018377": "Башинформсвязь",
    "7816223580": "Скайнэт", "7727752084": "МСН Телеком", "9718174994": "ВТК-Мобайл",
    "7705348953": "Матрикс Телеком", "1681000024": "Таттелеком", "7816601369": "Квантек",
    "7720585980": "GTNT", "7717647570": "Астран", "9204569240": "Севтелеком",
    "7810204213": "ОБИТ", "7722553712": "Юниттел", "1835065507": "Телепорт",
    "4707044553": "Порламар", "7721634013": "Аларм Трейд", "6670019135": "Комтехцентр",
    "7707074779": "Морсвязьспутник", "7727842771": "Кромиикс", "9725159980": "Нацспектр",
    "9703019499": "Цифра Групп", "7451318173": "Виком", "7708119944": "Сибинтек",
    "6316066111": "МС-Спецтелеком", "7723655361": "Ситител", "7731251901": "Аудиотеле",
    "5902202276": "ЭР-Телеком", "6672212600": "Высота", "7707244004": "Сервис-Коммюникейшн",
    "7710456087": "Оранж Бизнес", "0278109628": "Уфанет", "7703050752": "РТКОММ",
}
import re
LEGAL = re.compile(r'^(ПАО|ОАО|АО|ООО|ЗАО|ГУП|ФГУП|УП|МИНЦИФРЫ)\s+', re.I)

def brand(inn, raw):
    if inn in BRAND_BY_INN:
        return BRAND_BY_INN[inn]
    name = raw.strip().strip('"')
    name = LEGAL.sub("", name).strip().strip('"').strip()
    if not name:
        return "Оператор"
    if name.isupper():
        return name.title()
    return name

def read_csv(name):
    with open(DATA / name, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.reader(f, delimiter=";")
        next(reader)
        for row in reader:
            if len(row) >= 8:
                yield row

def clean_region(gar, fallback=""):
    parts = [p.strip() for p in gar.split("|") if p.strip()]
    subj = parts[-1] if parts else (gar.strip() or fallback.strip())
    if subj == "-":
        subj = fallback.strip() or "Россия"
    return subj

def city_of(gar):
    for p in gar.split("|"):
        p = p.strip()
        if p.startswith("г. "):
            return p[3:]
    return ""

# ---------- сборка БД ----------
if DB_PATH.exists():
    DB_PATH.unlink()
con = sqlite3.connect(DB_PATH)
cur = con.cursor()
cur.executescript("""
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE mobile(code INTEGER, start INTEGER, stop INTEGER, operator TEXT, region TEXT);
CREATE INDEX idx_mobile ON mobile(code, start);
CREATE TABLE landline(code INTEGER PRIMARY KEY, region TEXT, city TEXT, operator TEXT);
CREATE TABLE service(code INTEGER PRIMARY KEY, label TEXT);
""")

# мобильные DEF
n_mob = 0
mob = []
for r in read_csv("DEF-9xx.csv"):
    code = int(r[0]); start = int(r[1]); stop = int(r[2])
    op = brand(r[7], r[4])
    reg = clean_region(r[6], r[5])
    mob.append((code, start, stop, op, reg))
    n_mob += 1
mob.sort()
cur.executemany("INSERT INTO mobile(code,start,stop,operator,region) VALUES(?,?,?,?,?)", mob)

# городские ABC — агрегация по коду
subj_cap = defaultdict(lambda: defaultdict(int))
city_cap = defaultdict(lambda: defaultdict(int))
op_cap = defaultdict(lambda: defaultdict(int))
op_inn = defaultdict(dict)
for fn in ("ABC-3xx.csv", "ABC-4xx.csv", "ABC-8xx.csv"):
    for r in read_csv(fn):
        code = r[0]; cap = int(r[3])
        subj_cap[code][clean_region(r[6], r[5])] += cap
        c = city_of(r[6])
        if c:
            city_cap[code][c] += cap
        b = brand(r[7], r[4])
        op_cap[code][b] += cap
        op_inn[code][b] = r[7]

SERVICE = {"800", "801", "802", "803", "804", "805", "806", "807", "808", "809"}
SERVICE_LABEL = {"800": "Бесплатный номер", "809": "Услуги связи"}
land = []
svc = []
for code in sorted(subj_cap):
    subj = max(subj_cap[code].items(), key=lambda x: x[1])[0]
    city = max(city_cap[code].items(), key=lambda x: x[1])[0] if city_cap[code] else ""
    op = max(op_cap[code].items(), key=lambda x: x[1])[0]
    if code in SERVICE:
        svc.append((int(code), SERVICE_LABEL.get(code, "Служебный номер")))
    else:
        land.append((int(code), subj, city, op))
cur.executemany("INSERT INTO landline(code,region,city,operator) VALUES(?,?,?,?)", land)
cur.executemany("INSERT INTO service(code,label) VALUES(?,?)", svc)
# 810 — тоже служебный/запредел, добавим метку если есть
# meta
cur.executemany("INSERT INTO meta(key,value) VALUES(?,?)", [
    ("built_at", datetime.now().strftime("%d.%m.%Y %H:%M")),
    ("source", "opendata.digital.gov.ru — реестр Минцифры"),
    ("mobile_ranges", str(n_mob)),
    ("mobile_codes", str(len(set(r[0] for r in mob)))),
    ("landline_codes", str(len(land))),
    ("service_codes", str(len(svc))),
])
con.commit()
con.execute("VACUUM")
con.close()

size = DB_PATH.stat().st_size
print(f"OK -> {DB_PATH}")
print(f"   размер: {size/1024:.0f} КБ")
print(f"   мобильных диапазонов: {n_mob}, кодов: {len(set(r[0] for r in mob))}")
print(f"   городских кодов: {len(land)}, служебных: {len(svc)}")
