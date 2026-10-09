# -*- coding: utf-8 -*-
"""Генератор HTML-превью интерфейса приложения «Определитель номера».
Использует реальные данные реестра через lookup.py."""
import json
import sys
from datetime import datetime, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from lookup import lookup  # noqa: E402

OUT = Path(__file__).resolve().parent.parent / "preview.html"

# --- Реальные примеры для экранов ---
incoming = lookup("89161234567")        # входящий звонок (экран 1 и 2)
manual = lookup("89501234567")          # ручная проверка (экран 4)

log_numbers = [
    ("89210000000", "missed", 5),
    ("88005553535", "in", 40),
    ("84957778899", "in", 120),
    ("89781234567", "missed", 300),
    ("83431234567", "out", 1500),
    ("89271234567", "in", 2600),
]
log = []
now = datetime.now()
for num, kind, mins in log_numbers:
    r = lookup(num)
    t = now - timedelta(minutes=mins)
    log.append({
        "number": r["number"], "kind": kind,
        "time": t.strftime("%H:%M") if mins < 1440 else t.strftime("%d.%m"),
        "label": f'{r["brand"]} · {r["region"]}', "type": r["type"],
    })

stats = {"mobile_codes": 83, "landline_codes": 106, "ranges": 17086,
         "date": datetime.now().strftime("%d.%m.%Y")}

def esc(s):
    return str(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

html = """<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Определитель номера — превью</title>
<style>
  :root {
    --bg: #0f1115; --phone-bg: #14161c; --card: #1d2027; --card2: #23262f;
    --accent: #4f8cff; --green: #2ecc71; --red: #ff5252; --amber: #ffb74d;
    --text: #e8eaf0; --muted: #9aa0ad; --radius: 22px;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    background: var(--bg); color: var(--text);
    font-family: "Segoe UI", Roboto, Arial, sans-serif;
    padding: 28px 20px 60px;
  }
  h1 { text-align: center; font-size: 26px; margin-bottom: 6px; }
  .sub { text-align: center; color: var(--muted); margin-bottom: 34px; font-size: 14px; }
  .sub b { color: var(--accent); }
  .stage {
    display: flex; flex-wrap: wrap; gap: 34px; justify-content: center; align-items: flex-start;
    max-width: 1700px; margin: 0 auto;
  }
  .slot { width: 340px; }
  .caption { text-align: center; margin-top: 14px; font-size: 13.5px; color: var(--muted); line-height: 1.5; }
  .caption b { color: var(--text); font-size: 14.5px; display: block; margin-bottom: 2px; }
  .phone {
    width: 340px; height: 700px; background: var(--phone-bg); border-radius: 34px;
    border: 2px solid #2c2f38; box-shadow: 0 18px 50px rgba(0,0,0,.5);
    overflow: hidden; display: flex; flex-direction: column; position: relative;
  }
  .statusbar {
    height: 30px; display: flex; align-items: center; justify-content: space-between;
    padding: 0 18px; font-size: 12px; color: var(--muted); flex-shrink: 0;
  }
  .screen { flex: 1; overflow-y: auto; padding: 14px 16px 20px; }
  .screen::-webkit-scrollbar { width: 0; }

  /* --- Экран входящего звонка --- */
  .call-screen { display: flex; flex-direction: column; align-items: center; padding-top: 60px; }
  .call-avatar {
    width: 96px; height: 96px; border-radius: 50%;
    background: linear-gradient(135deg, #4f8cff, #7c4fff);
    display: flex; align-items: center; justify-content: center;
    font-size: 34px; font-weight: 600; margin-bottom: 22px;
    box-shadow: 0 0 0 12px rgba(79,140,255,.12), 0 0 0 26px rgba(79,140,255,.06);
  }
  .call-label {
    font-size: 24px; font-weight: 700; text-align: center; line-height: 1.3; margin-bottom: 8px;
    padding: 0 10px;
  }
  .call-number { color: var(--muted); font-size: 15px; margin-bottom: 6px; }
  .call-badge {
    display: inline-flex; align-items: center; gap: 6px; margin-top: 10px;
    background: var(--card2); border-radius: 999px; padding: 7px 14px;
    font-size: 13px; color: var(--text);
  }
  .call-badge .dot { width: 8px; height: 8px; border-radius: 50%; background: var(--accent); }
  .call-src { margin-top: 8px; font-size: 11.5px; color: var(--muted); }
  .call-actions {
    position: absolute; bottom: 46px; left: 0; right: 0;
    display: flex; justify-content: space-around; padding: 0 44px;
  }
  .call-btn { width: 66px; height: 66px; border-radius: 50%; display: flex; flex-direction: column;
    align-items: center; justify-content: center; gap: 2px; font-size: 10.5px; color: #fff; }
  .call-btn.decline { background: var(--red); }
  .call-btn.answer { background: var(--green); }
  .call-btn svg { width: 26px; height: 26px; fill: #fff; }

  /* --- Уведомление --- */
  .notif-screen { background: linear-gradient(160deg, #1a1e2a, #10131c); }
  .lock-time { text-align: center; font-size: 56px; font-weight: 200; margin-top: 40px; }
  .lock-date { text-align: center; color: var(--muted); font-size: 14px; margin-bottom: 30px; }
  .notif {
    background: rgba(35,38,47,.92); border-radius: 20px; padding: 14px 16px; margin: 0 10px 12px;
    border: 1px solid rgba(255,255,255,.06); box-shadow: 0 8px 24px rgba(0,0,0,.35);
  }
  .notif-head { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; }
  .notif-icon {
    width: 20px; height: 20px; border-radius: 5px; background: var(--accent);
    display: flex; align-items: center; justify-content: center; font-size: 11px; color: #fff;
  }
  .notif-app { font-size: 12px; color: var(--muted); }
  .notif-time { margin-left: auto; font-size: 11px; color: var(--muted); }
  .notif-title { font-size: 14.5px; font-weight: 600; margin-bottom: 3px; }
  .notif-body { font-size: 13.5px; color: var(--muted); line-height: 1.45; }
  .notif-body b { color: var(--text); font-weight: 600; }

  /* --- Главный экран приложения --- */
  .app-header { display: flex; align-items: center; gap: 12px; padding: 8px 4px 16px; }
  .app-logo {
    width: 42px; height: 42px; border-radius: 12px; background: linear-gradient(135deg,#4f8cff,#7c4fff);
    display: flex; align-items: center; justify-content: center; font-size: 20px;
  }
  .app-title { font-size: 18px; font-weight: 700; }
  .app-ver { font-size: 11.5px; color: var(--muted); }
  .status-card {
    background: var(--card); border-radius: 16px; padding: 14px 16px; margin-bottom: 10px;
    display: flex; align-items: center; gap: 12px;
  }
  .status-ico { width: 34px; height: 34px; border-radius: 10px; display: flex; align-items: center;
    justify-content: center; font-size: 16px; flex-shrink: 0; }
  .status-ico.ok { background: rgba(46,204,113,.15); }
  .status-ico.warn { background: rgba(255,183,77,.15); }
  .status-name { font-size: 14px; font-weight: 600; }
  .status-val { font-size: 12px; color: var(--muted); margin-top: 2px; }
  .status-pill { margin-left: auto; font-size: 11px; padding: 4px 10px; border-radius: 999px; font-weight: 600; }
  .pill-ok { background: rgba(46,204,113,.15); color: var(--green); }
  .pill-warn { background: rgba(255,183,77,.15); color: var(--amber); }
  .db-card { background: linear-gradient(135deg,#223052,#1d2027); border-radius: 16px; padding: 16px; margin: 14px 0 10px; }
  .db-title { font-size: 14px; font-weight: 700; margin-bottom: 10px; }
  .db-grid { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 8px; text-align: center; }
  .db-num { font-size: 19px; font-weight: 700; color: var(--accent); }
  .db-lbl { font-size: 10.5px; color: var(--muted); margin-top: 2px; }
  .btn {
    display: block; width: 100%; text-align: center; padding: 13px; border-radius: 14px;
    font-size: 14.5px; font-weight: 600; margin-bottom: 10px;
  }
  .btn-primary { background: var(--accent); color: #fff; }
  .btn-ghost { background: var(--card); color: var(--text); }

  /* --- Проверка номера --- */
  .input-row { display: flex; gap: 8px; margin: 12px 0 16px; }
  .input {
    flex: 1; background: var(--card); border: 1px solid #2c2f38; border-radius: 14px;
    padding: 13px 14px; font-size: 15px; color: var(--text);
  }
  .input .ph { color: var(--muted); }
  .btn-go { background: var(--accent); border-radius: 14px; width: 52px; display: flex;
    align-items: center; justify-content: center; font-size: 18px; color: #fff; }
  .result-card { background: var(--card); border-radius: 18px; padding: 20px 18px; text-align: center; }
  .res-type { font-size: 11.5px; color: var(--muted); text-transform: uppercase; letter-spacing: .8px; margin-bottom: 6px; }
  .res-number { font-size: 21px; font-weight: 700; margin-bottom: 16px; }
  .res-row { display: flex; align-items: center; gap: 12px; background: var(--card2); border-radius: 14px;
    padding: 12px 14px; margin-bottom: 8px; text-align: left; }
  .res-ico { width: 38px; height: 38px; border-radius: 50%; display: flex; align-items: center;
    justify-content: center; font-size: 18px; flex-shrink: 0; }
  .res-lbl { font-size: 11px; color: var(--muted); }
  .res-val { font-size: 15px; font-weight: 600; margin-top: 1px; }
  .hint { font-size: 12px; color: var(--muted); margin-top: 14px; line-height: 1.5; text-align: center; }

  /* --- Журнал --- */
  .tabs { display: flex; background: var(--card); border-radius: 14px; padding: 4px; margin-bottom: 14px; }
  .tab { flex: 1; text-align: center; padding: 9px; font-size: 13px; border-radius: 11px; color: var(--muted); }
  .tab.active { background: var(--accent); color: #fff; font-weight: 600; }
  .log-item { display: flex; align-items: center; gap: 12px; padding: 11px 6px; border-bottom: 1px solid rgba(255,255,255,.05); }
  .log-ico { width: 36px; height: 36px; border-radius: 50%; background: var(--card2); display: flex;
    align-items: center; justify-content: center; font-size: 15px; flex-shrink: 0; }
  .log-main { flex: 1; min-width: 0; }
  .log-num { font-size: 14.5px; font-weight: 600; }
  .log-num.missed { color: var(--red); }
  .log-lbl { font-size: 12px; color: var(--accent); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .log-time { font-size: 11.5px; color: var(--muted); }
</style>
</head>
<body>
<h1>📱 Определитель номера — превью интерфейса</h1>
<div class="sub">Все данные — настоящие, из официального реестра Минцифры: <b>__RANGES__ диапазонов</b> · __MC__ мобильных кодов · __LC__ городских кодов · база от __DATE__</div>
<div class="stage">

  <!-- ЭКРАН 1: системная маркировка -->
  <div class="slot">
    <div class="phone">
      <div class="statusbar"><span>15:42</span><span>📶 🔋 87%</span></div>
      <div class="screen call-screen">
        <div class="call-avatar">📞</div>
        <div class="call-label">__IN_BRAND__ · __IN_REGION__</div>
        <div class="call-number">__IN_NUMBER__</div>
        <div class="call-badge"><span class="dot"></span>__IN_TYPE__ номер · реестр Минцифры</div>
        <div class="call-src">подпись звонящего через CallScreeningService (Android 14+)</div>
      </div>
      <div class="call-actions">
        <div class="call-btn decline"><svg viewBox="0 0 24 24"><path d="M12 9c-1.6 0-3.15.25-4.6.72v3.02c0 .5-.31.95-.78 1.13a11.4 11.4 0 0 1-3.2.63c-.2 0-.4-.02-.6-.07A1.55 1.55 0 0 1 1.5 12.9C1.5 7.7 6.28 3.5 12 3.5s10.5 4.2 10.5 9.4c0 .73-.51 1.36-1.22 1.51-.2.05-.4.07-.6.07-1.1 0-2.17-.21-3.15-.62a1.25 1.25 0 0 1-.78-1.14v-3.02A14.6 14.6 0 0 0 12 9z" transform="rotate(135 12 12)"/></svg>Сброс</div>
        <div class="call-btn answer"><svg viewBox="0 0 24 24"><path d="M6.62 10.79a15.05 15.05 0 0 0 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1C10.61 21 3 13.39 3 4c0-.55.45-1 1-1h3.5c.55 0 1 .45 1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z"/></svg>Ответ</div>
      </div>
    </div>
    <div class="caption"><b>1 · Входящий звонок</b>Оператор и регион подставляются прямо в системный экран вызова (Android 14+)</div>
  </div>

  <!-- ЭКРАН 2: уведомление -->
  <div class="slot">
    <div class="phone">
      <div class="statusbar"><span>15:42</span><span>📶 🔋 87%</span></div>
      <div class="screen notif-screen">
        <div class="lock-time">15:42</div>
        <div class="lock-date">вторник, 7 октября</div>
        <div class="notif">
          <div class="notif-head">
            <div class="notif-icon">📞</div>
            <div class="notif-app">Определитель номера</div>
            <div class="notif-time">сейчас</div>
          </div>
          <div class="notif-title">Входящий: __NOTIF_NUMBER__</div>
          <div class="notif-body"><b>__NOTIF_BRAND__</b> · __NOTIF_REGION__<br>__NOTIF_TYPE__ номер по реестру Минцифры</div>
        </div>
        <div class="notif" style="opacity:.55">
          <div class="notif-head">
            <div class="notif-icon" style="background:#2ecc71">📱</div>
            <div class="notif-app">Телефон</div>
            <div class="notif-time">сейчас</div>
          </div>
          <div class="notif-body">Входящий вызов…</div>
        </div>
      </div>
    </div>
    <div class="caption"><b>2 · Всплывающее уведомление</b>Работает на любой версии Android 8+ — гарантированный канал, даже если системная маркировка недоступна</div>
  </div>

  <!-- ЭКРАН 3: главный -->
  <div class="slot">
    <div class="phone">
      <div class="statusbar"><span>15:42</span><span>📶 🔋 87%</span></div>
      <div class="screen">
        <div class="app-header">
          <div class="app-logo">📞</div>
          <div><div class="app-title">Определитель номера</div><div class="app-ver">v1.0 · офлайн, без интернета</div></div>
        </div>
        <div class="status-card">
          <div class="status-ico ok">🛡️</div>
          <div><div class="status-name">Экран вызовов</div><div class="status-val">подпись в системном экране звонка</div></div>
          <div class="status-pill pill-ok">✓ включено</div>
        </div>
        <div class="status-card">
          <div class="status-ico ok">🔔</div>
          <div><div class="status-name">Уведомления</div><div class="status-val">всплывающие при входящем</div></div>
          <div class="status-pill pill-ok">✓ включено</div>
        </div>
        <div class="status-card">
          <div class="status-ico warn">📵</div>
          <div><div class="status-name">Автозапуск (realme UI)</div><div class="status-val">разрешить, чтобы приложение не закрывалось</div></div>
          <div class="status-pill pill-warn">проверить</div>
        </div>
        <div class="db-card">
          <div class="db-title">🗄️ База реестра Минцифры · __DATE__</div>
          <div class="db-grid">
            <div><div class="db-num">__RANGES__</div><div class="db-lbl">диапазонов</div></div>
            <div><div class="db-num">__MC__</div><div class="db-lbl">моб. кодов</div></div>
            <div><div class="db-num">__LC__</div><div class="db-lbl">гор. кодов</div></div>
          </div>
        </div>
        <div class="btn btn-primary">⟳ Обновить базу</div>
        <div class="btn btn-ghost">🔍 Проверить номер</div>
        <div class="btn btn-ghost">📋 Журнал звонков</div>
      </div>
    </div>
    <div class="caption"><b>3 · Главный экран</b>Статусы разрешений, свежесть базы и кнопка обновления</div>
  </div>

  <!-- ЭКРАН 4: проверка номера -->
  <div class="slot">
    <div class="phone">
      <div class="statusbar"><span>15:42</span><span>📶 🔋 87%</span></div>
      <div class="screen">
        <div class="app-header">
          <div class="app-logo">🔍</div>
          <div><div class="app-title">Проверка номера</div><div class="app-ver">введите номер в любом формате</div></div>
        </div>
        <div class="input-row">
          <div class="input">__MAN_NUMBER__</div>
          <div class="btn-go">→</div>
        </div>
        <div class="result-card">
          <div class="res-type">__MAN_TYPE__ номер</div>
          <div class="res-number">__MAN_NUMBER__</div>
          <div class="res-row">
            <div class="res-ico" style="background:rgba(79,140,255,.15)">📡</div>
            <div><div class="res-lbl">Оператор</div><div class="res-val">__MAN_BRAND__</div></div>
          </div>
          <div class="res-row">
            <div class="res-ico" style="background:rgba(46,204,113,.15)">📍</div>
            <div><div class="res-lbl">Регион</div><div class="res-val">__MAN_REGION__</div></div>
          </div>
        </div>
        <div class="hint">8, +7 или без кода страны —<br>определяется автоматически, без интернета</div>
      </div>
    </div>
    <div class="caption"><b>4 · Ручная проверка</b>Мгновенный ответ по локальной базе</div>
  </div>

  <!-- ЭКРАН 5: журнал -->
  <div class="slot">
    <div class="phone">
      <div class="statusbar"><span>15:42</span><span>📶 🔋 87%</span></div>
      <div class="screen">
        <div class="app-header">
          <div class="app-logo">📋</div>
          <div><div class="app-title">Журнал звонков</div><div class="app-ver">последние вызовы с подписями</div></div>
        </div>
        <div class="tabs">
          <div class="tab active">Все</div><div class="tab">Пропущенные</div><div class="tab">Входящие</div>
        </div>
__LOG_ITEMS__
      </div>
    </div>
    <div class="caption"><b>5 · Журнал</b>Каждый звонок подписан оператором и регионом</div>
  </div>

</div>
</body>
</html>"""

log_html = ""
icons = {"missed": "📵", "in": "📲", "out": "📱"}
for e in log:
    cls = " missed" if e["kind"] == "missed" else ""
    log_html += f"""        <div class="log-item">
          <div class="log-ico">{icons[e["kind"]]}</div>
          <div class="log-main">
            <div class="log-num{cls}">{esc(e["number"])}</div>
            <div class="log-lbl">{esc(e["label"])}</div>
          </div>
          <div class="log-time">{e["time"]}</div>
        </div>\n"""

# уведомление — про второй тестовый номер
notif = lookup("89210000000")

html = (html
    .replace("__RANGES__", f'{stats["ranges"]:,}'.replace(",", " "))
    .replace("__MC__", str(stats["mobile_codes"]))
    .replace("__LC__", str(stats["landline_codes"]))
    .replace("__DATE__", stats["date"])
    .replace("__IN_BRAND__", esc(incoming["brand"]))
    .replace("__IN_REGION__", esc(incoming["region"]))
    .replace("__IN_NUMBER__", esc(incoming["number"]))
    .replace("__IN_TYPE__", esc(incoming["type"]))
    .replace("__NOTIF_NUMBER__", esc(notif["number"]))
    .replace("__NOTIF_BRAND__", esc(notif["brand"]))
    .replace("__NOTIF_REGION__", esc(notif["region"]))
    .replace("__NOTIF_TYPE__", esc(notif["type"]))
    .replace("__MAN_NUMBER__", esc(manual["number"]))
    .replace("__MAN_TYPE__", esc(manual["type"]))
    .replace("__MAN_BRAND__", esc(manual["brand"]))
    .replace("__MAN_REGION__", esc(manual["region"]))
    .replace("__LOG_ITEMS__", log_html))

OUT.write_text(html, encoding="utf-8")
print("OK:", OUT)
