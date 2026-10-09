# -*- coding: utf-8 -*-
"""Движок определения оператора и региона по номеру +7 на данных реестра
Минцифры (opendata.digital.gov.ru). Используется для превью и проверки,
позже логика переносится в Android-приложение (Kotlin + SQLite)."""
import csv
import json
import re
from bisect import bisect_right
from collections import defaultdict
from pathlib import Path

DATA = Path(__file__).resolve().parent.parent / "data"

# ИНН -> бренд (короткое узнаваемое имя). Покрытие ~99.9% ёмкости.
BRAND_BY_INN = {
    "7713076301": "Билайн",
    "7812014560": "МегаФон",
    "7743895280": "T2 (Tele2)",
    "7740000076": "МТС",
    "7743200179": "Т-Мобайл",
    "7703383783": "ГЛОНАСС",
    "7705017253": "МТТ",
    "7701725181": "Yota",
    "7707049388": "Ростелеком",
    "7736264044": "СберМобайл",
    "9725152215": "Альфа-Мобайл",
    "9308013351": "РОС (ДНР)",
    "6661079603": "Мотив",
    "9402011009": "МКС",
    "2308210371": "К-Телеком",
    "7718999159": "КТК Телеком",
    "7727443720": "НМК",
    "7723635005": "Глобал Телеком",
    "7702527584": "Миранда-Медиа",
    "9705121882": "ВТБ Мобайл",
    "1655327859": "ТМТ",
    "9705251105": "Хэдвиг",
    "7710474375": "Минцифры",
    "7707840631": "Сим Телеком",
    "2310240077": "Агат",
    "7715650666": "Антарес",
    "9102282270": "Миртелеком",
    "7709219099": "ТТК",
    "7710016640": "МГТС",
    "9710027740": "Тве-Телеком",
    "7733808377": "Интернод",
    "7723613650": "Спринт",
    "7713621010": "Интеграл",
    "7717590050": "Арктур",
    "7841482919": "Миател",
    "2005503932": "Вайнах Телеком",
    "6163225548": "Экспресс Мобайл",
    "9722028932": "Мой Оператор",
    "7740000020": "Газпром Телеком",
    "9725007063": "Безлимит",
    "7715733344": "Иридиум",
    "7709362765": "ТТК-Связь",
    "7704330696": "Центр 2М",
    "3808084952": "ЭН+ Телеком",
    "0274018377": "Башинформсвязь",
    "7816223580": "Скайнэт",
    "7727752084": "МСН Телеком",
    "9718174994": "ВТК-Мобайл",
    "7705348953": "Матрикс Телеком",
    "1681000024": "Таттелеком",
    "7816601369": "Квантек",
    "7720585980": "GTNT",
    "7717647570": "Астран",
    "9204569240": "Севтелеком",
    "7810204213": "ОБИТ",
    "7722553712": "Юниттел",
    "1835065507": "Телепорт",
    "4707044553": "Порламар",
    "7721634013": "Аларм Трейд",
    "6670019135": "Комтехцентр",
    "7707074779": "Морсвязьспутник",
    "7727842771": "Кромиикс",
    "9725159980": "Нацспектр",
    "9703019499": "Цифра Групп",
    "7451318173": "Виком",
    "7708119944": "Сибинтек",
    "6316066111": "МС-Спецтелеком",
    "7723655361": "Ситител",
    "7731251901": "Аудиотеле",
    "7702527584": "Миранда-Медиа",
    "5902202276": "ЭР-Телеком",
    "6672212600": "Высота",
    "7707244004": "Сервис-Коммюникейшн",
    "7722553712": "Юниттел",
    "7710456087": "Оранж Бизнес Сервисез",
    "0278109628": "Уфанет",
    "7703050752": "РТКОММ",
}

LEGAL = re.compile(r'^(ПАО|ОАО|АО|ООО|ЗАО|ГУП|ФГУП|ОАО|УП)\s+', re.I)

def brand(inn, raw):
    if inn in BRAND_BY_INN:
        return BRAND_BY_INN[inn]
    name = raw.strip().strip('"')
    name = LEGAL.sub("", name)
    name = name.strip('"').strip()
    if not name:
        return "Оператор"
    # Аккуратный Title Case, сохраняя аббревиатуры в верхнем регистре
    if name.isupper() or len(name) <= 5:
        return name.capitalize() if not name.isupper() else name.title()
    return name.title()

def read_csv(name):
    with open(DATA / name, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.reader(f, delimiter=";")
        next(reader)
        for row in reader:
            if len(row) >= 8:
                yield row

# --- Мобильные DEF: code -> (starts[], ends[], brands[], regions[]) ---
mobile = defaultdict(lambda: {"start": [], "end": [], "brand": [], "region": []})
for r in read_csv("DEF-9xx.csv"):
    code = r[0]
    m = mobile[code]
    m["start"].append(int(r[1]))
    m["end"].append(int(r[2]))
    m["brand"].append(brand(r[7], r[4]))
    m["region"].append(r[6].strip() or r[5].strip())

# --- Городские ABC: code -> {region, city} (доминирующие по ёмкости) ---
def subject(gar):
    parts = [p for p in gar.split("|") if p]
    return parts[-1].strip() if parts else gar.strip()

def city(gar):
    for p in gar.split("|"):
        p = p.strip()
        if p.startswith("г. "):
            return p[3:]
    return ""

land_subj = defaultdict(lambda: defaultdict(int))
land_city = defaultdict(lambda: defaultdict(int))
for fn in ("ABC-3xx.csv", "ABC-4xx.csv", "ABC-8xx.csv"):
    for r in read_csv(fn):
        cap = int(r[3])
        land_subj[r[0]][subject(r[6])] += cap
        c = city(r[6])
        if c:
            land_city[r[0]][c] += cap

landline = {}
for code in land_subj:
    subj = max(land_subj[code].items(), key=lambda x: x[1])[0]
    city_ = max(land_city[code].items(), key=lambda x: x[1])[0] if land_city[code] else ""
    landline[code] = {"region": subj, "city": city_}

# Спецкоды 800-809 — негеографические
SERVICE_CODES = {"800": "Бесплатный номер", "801": "Служебный", "802": "Служебный",
                 "803": "Служебный", "804": "Служебный", "805": "Служебный",
                 "806": "Служебный", "807": "Служебный", "808": "Служебный",
                 "809": "Услуги связи"}

def normalize(raw):
    """-> 11 цифр 7XXXXXXXXXX или None."""
    d = re.sub(r"\D", "", raw or "")
    if len(d) == 11 and d[0] in "78":
        return "7" + d[1:]
    if len(d) == 10:
        return "7" + d
    return None

def format_number(n11):
    return f"+7 ({n11[1:4]}) {n11[4:7]}-{n11[7:9]}-{n11[9:11]}"

def lookup(raw):
    n = normalize(raw)
    if not n:
        return {"ok": False, "reason": "Не удалось распознать российский номер (+7, 10–11 цифр)"}
    code = n[1:4]
    sub = int(n[4:])
    result = {"ok": True, "number": format_number(n), "national": n[1:], "code": code}
    # мобильный
    if code in mobile:
        m = mobile[code]
        i = bisect_right(m["start"], sub) - 1
        if i >= 0 and m["start"][i] <= sub <= m["end"][i]:
            result.update({"type": "Мобильный", "brand": m["brand"][i], "region": m["region"][i]})
            return result
        # внутри кода, но диапазон не найден — берём ближайший
        result.update({"type": "Мобильный", "brand": m["brand"][0], "region": m["region"][0], "approx": True})
        return result
    # служебный
    if code in SERVICE_CODES:
        result.update({"type": "Служебный", "brand": SERVICE_CODES[code], "region": "Вся Россия"})
        return result
    # городской
    if code in landline:
        l = landline[code]
        reg = l["region"]
        if l["city"] and l["city"] not in reg:
            reg = f'{l["city"]}, {reg}'
        result.update({"type": "Городской", "brand": "Ростелеком и др.", "region": reg})
        return result
    result.update({"type": "Неизвестный", "brand": "Нет в реестре", "region": "—"})
    return result

if __name__ == "__main__":
    import sys
    tests = sys.argv[1:] or [
        "89161234567", "+7 921 000-00-00", "89995554433", "89271234567",
        "+79161234567", "84957778899", "88121234567", "88005553535",
        "89031234567", "89501234567", "89781234567", "83431234567",
    ]
    print(f"Загружено: мобильные коды {len(mobile)}, городские коды {len(landline)}\n")
    for t in tests:
        r = lookup(t)
        if r.get("ok"):
            ap = " (~)" if r.get("approx") else ""
            print(f'{r["number"]:22} {r["type"]:11} {r["brand"]:18} {r["region"]}{ap}')
        else:
            print(f'{t:22} -> {r["reason"]}')
