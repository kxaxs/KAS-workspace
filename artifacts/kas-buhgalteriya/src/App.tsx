// @ts-nocheck
import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  ArrowDownAZ,
  ArrowRight,
  BarChart3,
  Calendar,
  CalendarClock,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  CloudDownload,
  CloudUpload,
  Copy,
  Edit2,
  Filter,
  Info,
  LayoutDashboard,
  PieChart,
  Pin,
  Plus,
  Scissors,
  Search,
  Settings,
  Share2,
  StickyNote,
  Trash2,
  UserPlus,
  Users,
  X,
} from "lucide-react";

const APP_ID = "kas_buhgalteriya_v3";
const SALON_SERVICES_CATEGORY = "Салон услуги";
const SALON_PAYROLL_CATEGORY = "Салон зп";
const LEGACY_SALON_CATEGORY = "Салон";
const HOME_CATEGORY = "Домашние";
const KALYM_CATEGORY = "Калым";
const CATEGORIES = [
  SALON_SERVICES_CATEGORY,
  SALON_PAYROLL_CATEGORY,
  HOME_CATEGORY,
  KALYM_CATEGORY,
];
const MARKED_CATEGORIES = [
  SALON_SERVICES_CATEGORY,
  HOME_CATEGORY,
  KALYM_CATEGORY,
];
const CATEGORY_DOT_COLOR = {
  [SALON_SERVICES_CATEGORY]: "#6B5BAE",
  [HOME_CATEGORY]: "#10B981",
  [KALYM_CATEGORY]: "#F59E0B",
};
const CURRENCY = "₽";
const WEEK_DAYS = ["Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"];
const PAYROLL_TYPES = [
  { id: "advance", label: "Аванс" },
  { id: "salary", label: "ЗП" },
  { id: "vacation", label: "Отпускные" },
  { id: "sickLeave", label: "Больничный" },
  { id: "payout", label: "Выплата" },
];
const BACK_EXIT_DELAY = 2000;
const BACK_LAYER_COOLDOWN = 700;
const BACK_DEBOUNCE = 220;

const STORAGE_KEYS = {
  SALES: `${APP_ID}_sales`,
  PROCEDURES: `${APP_ID}_procedures`,
  CLIENTS: `${APP_ID}_clients`,
};

let capacitorAppRef: any = null;

const exitApp = () => {
  if (capacitorAppRef?.exitApp) {
    try {
      capacitorAppRef.exitApp();
      return;
    } catch (error) {
      console.error("Capacitor exit error:", error);
    }
  }

  const navApp =
    typeof navigator !== "undefined" ? (navigator as any).app : null;
  if (navApp?.exitApp) {
    try {
      navApp.exitApp();
      return;
    } catch (error) {
      console.error("Navigator exit error:", error);
    }
  }

  if (typeof window !== "undefined") {
    try {
      window.close();
    } catch {}
    if (window.history.length > 1) {
      window.history.back();
    }
  }
};

const padNumber = (value) => String(value).padStart(2, "0");

const toDateKey = (date) => {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) return "";
  return `${date.getFullYear()}-${padNumber(date.getMonth() + 1)}-${padNumber(date.getDate())}`;
};

const parseDateKey = (dateStr) => {
  const [year, month, day] = String(dateStr || "")
    .split("-")
    .map((value) => Number(value));

  if (!year || !month || !day) return null;
  return new Date(year, month - 1, day);
};

const getToday = () => toDateKey(new Date());

const getCurrentTime = () => {
  const now = new Date();
  return `${padNumber(now.getHours())}:${padNumber(now.getMinutes())}`;
};

const getExportFileName = () => {
  const now = new Date();
  const day = padNumber(now.getDate());
  const month = padNumber(now.getMonth() + 1);
  const year = String(now.getFullYear()).slice(-2);
  const hours = padNumber(now.getHours());
  const minutes = padNumber(now.getMinutes());
  return `${day}.${month}.${year}-${hours}.${minutes}.json`;
};

const formatDate = (dateStr) => {
  if (!dateStr) return "";
  const [year, month, day] = String(dateStr).split("-");
  if (!year || !month || !day) return dateStr;
  return `${day}.${month}.${year}`;
};

const formatLongDate = (dateStr) => {
  const date = parseDateKey(dateStr);
  if (!date) return formatDate(dateStr);

  return new Intl.DateTimeFormat("ru-RU", {
    day: "numeric",
    month: "long",
    year: "numeric",
  })
    .format(date)
    .replace(" г.", "");
};

const formatMonthLabel = (monthDate) => {
  const label = new Intl.DateTimeFormat("ru-RU", {
    month: "long",
    year: "numeric",
  }).format(monthDate);

  return label.charAt(0).toUpperCase() + label.slice(1);
};

const shiftMonth = (monthDate, diff) =>
  new Date(monthDate.getFullYear(), monthDate.getMonth() + diff, 1);

const getMonthDays = (monthDate) => {
  const start = new Date(monthDate.getFullYear(), monthDate.getMonth(), 1);
  const startOffset = (start.getDay() + 6) % 7;
  const daysInMonth = new Date(
    monthDate.getFullYear(),
    monthDate.getMonth() + 1,
    0,
  ).getDate();
  const totalCells = Math.ceil((startOffset + daysInMonth) / 7) * 7;

  return Array.from({ length: totalCells }, (_, idx) => {
    const dayNumber = idx - startOffset + 1;
    if (dayNumber < 1 || dayNumber > daysInMonth) return null;
    return toDateKey(
      new Date(monthDate.getFullYear(), monthDate.getMonth(), dayNumber),
    );
  });
};

const getSaleDateTime = (sale) => {
  const date = parseDateKey(sale?.date) || new Date(0);
  const [hours, minutes] = String(sale?.time || "00:00")
    .split(":")
    .map((value) => Number(value));

  date.setHours(hours || 0, minutes || 0, 0, 0);
  return date;
};

const sortSalesByDateTimeDesc = (data) =>
  [...(data || [])].sort((a, b) => getSaleDateTime(b) - getSaleDateTime(a));

const getPeriodRangeLabel = (statsPeriod, customRange, statsDay) => {
  const now = new Date();

  if (statsPeriod === "day") {
    return statsDay ? formatDate(statsDay) : "День не выбран";
  }

  if (statsPeriod === "month") {
    const start = new Date(now.getFullYear(), now.getMonth(), 1);
    const end = new Date(now.getFullYear(), now.getMonth() + 1, 0);
    return `${formatDate(toDateKey(start))} - ${formatDate(toDateKey(end))}`;
  }

  if (statsPeriod === "year") {
    const year = now.getFullYear();
    return `01.01.${year} - 31.12.${year}`;
  }

  if (statsPeriod === "custom") {
    if (!customRange.start || !customRange.end) return "Период не выбран";
    return `${formatDate(customRange.start)} - ${formatDate(customRange.end)}`;
  }

  return "За всё время";
};

const inferRegisteredAt = (name, sales) => {
  const dates = (sales || [])
    .filter((sale) => sale.clientName === name && sale.date)
    .map((sale) => sale.date)
    .sort();

  return dates[0] || getToday();
};

const normalizeSaleCategory = (sale) => {
  if (sale?.category === LEGACY_SALON_CATEGORY) {
    return sale.salonExtraType && sale.salonExtraType !== "tips"
      ? SALON_PAYROLL_CATEGORY
      : SALON_SERVICES_CATEGORY;
  }

  return sale?.category || SALON_SERVICES_CATEGORY;
};

const getPayrollType = (type) =>
  PAYROLL_TYPES.find((item) => item.id === type) || PAYROLL_TYPES[0];

const normalizeSales = (sales) => {
  return (sales || []).map((sale, idx) => {
    const category = normalizeSaleCategory(sale);
    const legacyPayrollType =
      sale.salonExtraType && sale.salonExtraType !== "tips"
        ? sale.salonExtraType
        : "";

    return {
      ...sale,
      id: sale.id || Date.now() + idx,
      date: sale.date || getToday(),
      time: sale.time || "00:00",
      category,
      items: Array.isArray(sale.items) ? sale.items : [],
      manualIncome: sale.manualIncome ?? "",
      notes: sale.notes || "",
      isDeferred: Boolean(sale.isDeferred),
      tips: Number(sale.tips || 0),
      payrollType: sale.payrollType || legacyPayrollType || PAYROLL_TYPES[0].id,
      salonExtraType: sale.salonExtraType || "tips",
    };
  });
};

const getSaleDisplayName = (sale) => {
  const name = String(sale?.clientName || "").trim();
  if (name) return name;
  if (sale?.category === SALON_PAYROLL_CATEGORY) {
    return getPayrollType(sale.payrollType || sale.salonExtraType).label;
  }
  return "Без клиента";
};

const normalizeClients = (clients, sales) => {
  return (clients || []).map((client, idx) => ({
    ...client,
    id: client.id || Date.now() + idx,
    registeredAt: client.registeredAt || inferRegisteredAt(client.name, sales),
    notes: client.notes || "",
  }));
};

const normalizeProcedures = (procedures) => {
  const today = getToday();
  return (procedures || []).map((proc, idx) => ({
    ...proc,
    id: proc.id || Date.now() + idx,
    createdAt: proc.createdAt || today,
    updatedAt: proc.updatedAt || proc.createdAt || today,
  }));
};

const getStoredAppData = () => {
  if (typeof window === "undefined") {
    return {
      sales: [],
      procedures: [],
      clients: [],
    };
  }

  try {
    const savedSales = localStorage.getItem(STORAGE_KEYS.SALES);
    const savedProcedures = localStorage.getItem(STORAGE_KEYS.PROCEDURES);
    const savedClients = localStorage.getItem(STORAGE_KEYS.CLIENTS);

    const parsedSales = normalizeSales(
      savedSales ? JSON.parse(savedSales) : [],
    );
    const parsedProcedures = normalizeProcedures(
      savedProcedures ? JSON.parse(savedProcedures) : [],
    );
    const parsedClients = savedClients ? JSON.parse(savedClients) : [];

    return {
      sales: parsedSales,
      procedures: parsedProcedures,
      clients: normalizeClients(parsedClients, parsedSales),
    };
  } catch (error) {
    console.error("Data load error:", error);

    return {
      sales: [],
      procedures: [],
      clients: [],
    };
  }
};

const getInitialSaleState = () => ({
  clientName: "",
  date: getToday(),
  time: getCurrentTime(),
  category: SALON_SERVICES_CATEGORY,
  items: [],
  manualIncome: "",
  tips: "",
  notes: "",
  isDeferred: false,
  payrollType: PAYROLL_TYPES[0].id,
  tempProcName: "",
  tempProcPrice: "",
  tempProcIncome: "",
});

const getSaleTurnover = (sale) => {
  if (sale.category !== SALON_SERVICES_CATEGORY) return 0;
  return (sale.items || []).reduce(
    (sum, item) => sum + Number(item.actualPrice || item.price || 0),
    0,
  );
};

const getSaleAccrual = (sale) => {
  if (sale.category !== SALON_SERVICES_CATEGORY) return 0;
  return (sale.items || []).reduce(
    (sum, item) => sum + Number(item.income || 0),
    0,
  );
};

const getSaleSalonCleanIncome = (sale) => {
  if (
    ![SALON_SERVICES_CATEGORY, SALON_PAYROLL_CATEGORY].includes(sale.category)
  )
    return 0;
  return Number(sale.tips || 0);
};

const getSaleIncome = (sale) => {
  if ([SALON_SERVICES_CATEGORY, SALON_PAYROLL_CATEGORY].includes(sale.category))
    return 0;
  return Number(sale.manualIncome || 0);
};

const getSaleAnalyticsIncome = (sale) =>
  [SALON_SERVICES_CATEGORY, SALON_PAYROLL_CATEGORY].includes(sale.category)
    ? getSaleSalonCleanIncome(sale)
    : getSaleIncome(sale);

const getSaleCardAmount = (sale) => {
  if (sale.category === SALON_PAYROLL_CATEGORY)
    return getSaleSalonCleanIncome(sale);
  if (sale.category !== SALON_SERVICES_CATEGORY) return getSaleIncome(sale);
  return getSaleAccrual(sale) || getSaleSalonCleanIncome(sale);
};

const RU_MONTHS_FULL = [
  "Январь",
  "Февраль",
  "Март",
  "Апрель",
  "Май",
  "Июнь",
  "Июль",
  "Август",
  "Сентябрь",
  "Октябрь",
  "Ноябрь",
  "Декабрь",
];
const RU_MONTHS_SHORT = [
  "янв.",
  "февр.",
  "мар.",
  "апр.",
  "мая",
  "июн.",
  "июл.",
  "авг.",
  "сент.",
  "окт.",
  "нояб.",
  "дек.",
];
const RU_WEEKDAYS = ["П", "В", "С", "Ч", "П", "С", "В"];

function formatHeaderDate(iso) {
  if (!iso) return "—";
  const [y, m, d] = iso.split("-").map((n) => parseInt(n, 10));
  if (!y || !m || !d) return "—";
  return `${d} ${RU_MONTHS_SHORT[m - 1]} ${y} г.`;
}

function isoToDDMMYYYY(iso) {
  if (!iso) return "";
  const [y, m, d] = iso.split("-");
  if (!y || !m || !d) return "";
  return `${d}.${m}.${y}`;
}

function ddmmyyyyToIso(text) {
  const m = text.match(/^(\d{2})\.(\d{2})\.(\d{4})$/);
  if (!m) return null;
  const day = parseInt(m[1], 10);
  const mon = parseInt(m[2], 10);
  const yr = parseInt(m[3], 10);
  if (mon < 1 || mon > 12 || day < 1 || day > 31) return null;
  const dt = new Date(yr, mon - 1, day);
  if (
    dt.getFullYear() !== yr ||
    dt.getMonth() !== mon - 1 ||
    dt.getDate() !== day
  )
    return null;
  return `${yr}-${String(mon).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
}

function DatePickerDialog({ isOpen, value, onClose, onConfirm }) {
  const [selectedIso, setSelectedIso] = useState(value || "");
  const [viewYear, setViewYear] = useState(new Date().getFullYear());
  const [viewMonth, setViewMonth] = useState(new Date().getMonth());
  const [mode, setMode] = useState("calendar");
  const [textValue, setTextValue] = useState("");
  const [textError, setTextError] = useState(false);

  useEffect(() => {
    if (!isOpen) return;
    const iso = value || new Date().toISOString().slice(0, 10);
    setSelectedIso(iso);
    const [y, m] = iso.split("-").map((n) => parseInt(n, 10));
    setViewYear(y);
    setViewMonth(m - 1);
    setMode("calendar");
    setTextValue(isoToDDMMYYYY(iso));
    setTextError(false);
  }, [isOpen, value]);

  if (!isOpen) return null;

  const firstOfMonth = new Date(viewYear, viewMonth, 1);
  // Week starts Monday: convert getDay() (0=Sun) -> 0=Mon..6=Sun
  const startOffset = (firstOfMonth.getDay() + 6) % 7;
  const daysInMonth = new Date(viewYear, viewMonth + 1, 0).getDate();
  const cells = [];
  for (let i = 0; i < startOffset; i++) cells.push(null);
  for (let d = 1; d <= daysInMonth; d++) cells.push(d);

  const goPrev = () => {
    if (viewMonth === 0) {
      setViewMonth(11);
      setViewYear(viewYear - 1);
    } else setViewMonth(viewMonth - 1);
  };
  const goNext = () => {
    if (viewMonth === 11) {
      setViewMonth(0);
      setViewYear(viewYear + 1);
    } else setViewMonth(viewMonth + 1);
  };

  const handlePickDay = (d) => {
    const iso = `${viewYear}-${String(viewMonth + 1).padStart(2, "0")}-${String(d).padStart(2, "0")}`;
    setSelectedIso(iso);
    setTextValue(isoToDDMMYYYY(iso));
  };

  const handleEnterText = () => {
    setTextValue(isoToDDMMYYYY(selectedIso));
    setTextError(false);
    setMode("text");
  };

  const handleEnterCalendar = () => {
    const iso = ddmmyyyyToIso(textValue);
    if (iso) {
      setSelectedIso(iso);
      const [y, m] = iso.split("-").map((n) => parseInt(n, 10));
      setViewYear(y);
      setViewMonth(m - 1);
      setTextError(false);
    } else if (textValue.trim()) {
      setTextError(true);
      return;
    }
    setMode("calendar");
  };

  const handleOk = () => {
    let iso = selectedIso;
    if (mode === "text") {
      const parsed = ddmmyyyyToIso(textValue);
      if (!parsed) {
        setTextError(true);
        return;
      }
      iso = parsed;
    }
    if (iso) onConfirm(iso);
    onClose();
  };

  const selectedDay = (() => {
    if (!selectedIso) return null;
    const [y, m, d] = selectedIso.split("-").map((n) => parseInt(n, 10));
    if (y === viewYear && m - 1 === viewMonth) return d;
    return null;
  })();

  return (
    <div
      className="fixed inset-0 z-[250] flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm"
      onClick={onClose}
    >
      <div
        className="w-full max-w-sm rounded-[2rem] bg-[#22202A] p-6 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-2 text-sm font-bold text-white/80">
          Выберите дату
        </div>

        <div className="flex items-center justify-between border-b border-white/10 pb-4">
          <div className="text-3xl font-light text-white">
            {formatHeaderDate(selectedIso)}
          </div>
          <button
            type="button"
            onClick={
              mode === "calendar" ? handleEnterText : handleEnterCalendar
            }
            className="flex h-10 w-10 items-center justify-center rounded-full text-[#C8B6FF] hover:bg-white/5"
          >
            {mode === "calendar" ? (
              <svg
                width="22"
                height="22"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinecap="round"
                strokeLinejoin="round"
              >
                <path d="M12 20h9" />
                <path d="M16.5 3.5a2.121 2.121 0 1 1 3 3L7 19l-4 1 1-4 12.5-12.5z" />
              </svg>
            ) : (
              <svg
                width="22"
                height="22"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinecap="round"
                strokeLinejoin="round"
              >
                <rect x="3" y="4" width="18" height="18" rx="2" />
                <path d="M16 2v4M8 2v4M3 10h18" />
              </svg>
            )}
          </button>
        </div>

        {mode === "calendar" ? (
          <div className="mt-4">
            <div className="flex items-center justify-between">
              <div className="text-sm font-bold text-white/85">
                {RU_MONTHS_FULL[viewMonth]} {viewYear} г.
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={goPrev}
                  className="flex h-9 w-9 items-center justify-center rounded-full text-white/85 hover:bg-white/5"
                >
                  <svg
                    width="18"
                    height="18"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.4"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                  >
                    <polyline points="15 18 9 12 15 6" />
                  </svg>
                </button>
                <button
                  type="button"
                  onClick={goNext}
                  className="flex h-9 w-9 items-center justify-center rounded-full text-white/85 hover:bg-white/5"
                >
                  <svg
                    width="18"
                    height="18"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.4"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                  >
                    <polyline points="9 18 15 12 9 6" />
                  </svg>
                </button>
              </div>
            </div>

            <div className="mt-3 grid grid-cols-7 gap-y-0.5 text-center text-xs font-bold text-white/55">
              {RU_WEEKDAYS.map((w, i) => (
                <div key={i} className="py-2">
                  {w}
                </div>
              ))}
            </div>
            <div className="grid grid-cols-7 gap-y-0.5 text-center">
              {cells.map((d, i) => {
                if (d === null) return <div key={i} className="h-11" />;
                const isSelected = d === selectedDay;
                return (
                  <button
                    key={i}
                    type="button"
                    onClick={() => handlePickDay(d)}
                    className={`mx-auto flex h-11 w-11 items-center justify-center rounded-full text-base transition ${
                      isSelected
                        ? "bg-[#C8B6FF] font-bold text-[#1A1620]"
                        : "text-white hover:bg-white/5"
                    }`}
                  >
                    {d}
                  </button>
                );
              })}
            </div>
          </div>
        ) : (
          <div className="mt-6">
            <div
              className={`relative rounded-md border-2 px-4 pb-3 pt-5 ${
                textError ? "border-red-400" : "border-[#C8B6FF]"
              }`}
            >
              <span
                className={`absolute -top-2.5 left-3 bg-[#22202A] px-1 text-xs ${
                  textError ? "text-red-400" : "text-[#C8B6FF]"
                }`}
              >
                Дата
              </span>
              <input
                data-form-type="other"
                data-lpignore="true"
                data-1p-ignore="true"
                autoComplete="off"
                autoCorrect="off"
                autoCapitalize="off"
                spellCheck={false}
                type="text"
                inputMode="numeric"
                placeholder="ДД.ММ.ГГГГ"
                value={textValue}
                onChange={(e) => {
                  setTextValue(e.target.value);
                  setTextError(false);
                }}
                className="w-full bg-transparent text-2xl font-light text-white outline-none"
                autoFocus
              />
            </div>
            {textError && (
              <div className="mt-2 text-xs text-red-400">
                Неверный формат даты
              </div>
            )}
          </div>
        )}

        <div className="mt-6 flex items-center justify-end gap-6">
          <button
            type="button"
            onClick={onClose}
            className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]"
          >
            Отмена
          </button>
          <button
            type="button"
            onClick={handleOk}
            className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]"
          >
            Ок
          </button>
        </div>
      </div>
    </div>
  );
}

function TimePickerDialog({ isOpen, value, onClose, onConfirm }) {
  const [mode, setMode] = useState("hour");
  const [hour, setHour] = useState(0);
  const [minute, setMinute] = useState(0);
  const dialRef = useRef(null);

  useEffect(() => {
    if (!isOpen) return;
    const [h, m] = (value || "00:00")
      .split(":")
      .map((n) => parseInt(n, 10) || 0);
    setHour(h);
    setMinute(m);
    setMode("hour");
  }, [isOpen, value]);

  if (!isOpen) return null;

  const dialSize = 280;
  const center = dialSize / 2;
  const outerRadius = 118;
  const innerRadius = 78;

  const hourPositions = Array.from({ length: 24 }, (_, i) => {
    const isInner = i >= 12;
    const r = isInner ? innerRadius : outerRadius;
    const angle = ((i % 12) / 12) * Math.PI * 2 - Math.PI / 2;
    return {
      value: i,
      x: center + r * Math.cos(angle),
      y: center + r * Math.sin(angle),
    };
  });

  const minutePositions = Array.from({ length: 12 }, (_, i) => {
    const v = i * 5;
    const angle = (i / 12) * Math.PI * 2 - Math.PI / 2;
    return {
      value: v,
      x: center + outerRadius * Math.cos(angle),
      y: center + outerRadius * Math.sin(angle),
    };
  });

  const positions = mode === "hour" ? hourPositions : minutePositions;
  const selectedValue = mode === "hour" ? hour : minute;
  const selected =
    mode === "hour"
      ? hourPositions.find((p) => p.value === hour) || hourPositions[0]
      : (() => {
          const exact = minutePositions.find((p) => p.value === minute);
          if (exact) return exact;
          const angle = (minute / 60) * Math.PI * 2 - Math.PI / 2;
          return {
            value: minute,
            x: center + outerRadius * Math.cos(angle),
            y: center + outerRadius * Math.sin(angle),
          };
        })();

  const handleDialPointer = (clientX, clientY) => {
    const node = dialRef.current;
    if (!node) return;
    const rect = node.getBoundingClientRect();
    const x = clientX - rect.left - center;
    const y = clientY - rect.top - center;
    const angle = Math.atan2(y, x) + Math.PI / 2;
    const normalized = (angle + Math.PI * 2) % (Math.PI * 2);
    if (mode === "hour") {
      const dist = Math.hypot(x, y);
      const ringOffset = dist < (innerRadius + outerRadius) / 2 ? 12 : 0;
      const idx = Math.round((normalized / (Math.PI * 2)) * 12) % 12;
      setHour((ringOffset + idx) % 24);
    } else {
      const idx = Math.round((normalized / (Math.PI * 2)) * 60) % 60;
      setMinute(idx);
    }
  };

  const onPointerDown = (e) => {
    e.preventDefault();
    handleDialPointer(e.clientX, e.clientY);
  };
  const onPointerMove = (e) => {
    if (e.buttons !== 1) return;
    handleDialPointer(e.clientX, e.clientY);
  };
  const onPointerUp = () => {
    if (mode === "hour") setMode("minute");
  };

  const handleConfirm = () => {
    const formatted = `${padNumber(hour)}:${padNumber(minute)}`;
    onConfirm(formatted);
    onClose();
  };

  return (
    <div
      className="fixed inset-0 z-[250] flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm"
      onClick={onClose}
    >
      <div
        className="w-full max-w-sm rounded-[2rem] bg-[#22202A] p-6 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-4 text-sm font-bold text-white/80">Время</div>

        <div className="mb-6 flex items-center gap-2">
          <button
            type="button"
            onClick={() => setMode("hour")}
            className={`flex h-20 flex-1 items-center justify-center rounded-2xl text-5xl font-light tabular-nums transition ${
              mode === "hour"
                ? "bg-[#6B5BAE] text-white shadow-lg"
                : "bg-white/10 text-white/85"
            }`}
          >
            {padNumber(hour)}
          </button>
          <span className="text-4xl font-light text-white/70">:</span>
          <button
            type="button"
            onClick={() => setMode("minute")}
            className={`flex h-20 flex-1 items-center justify-center rounded-2xl text-5xl font-light tabular-nums transition ${
              mode === "minute"
                ? "bg-[#6B5BAE] text-white shadow-lg"
                : "bg-white/10 text-white/85"
            }`}
          >
            {padNumber(minute)}
          </button>
        </div>

        <div className="flex justify-center">
          <div
            ref={dialRef}
            className="relative touch-none select-none rounded-full bg-white/5"
            style={{ width: dialSize, height: dialSize }}
            onPointerDown={onPointerDown}
            onPointerMove={onPointerMove}
            onPointerUp={onPointerUp}
            onPointerCancel={onPointerUp}
          >
            <svg
              className="pointer-events-none absolute inset-0"
              width={dialSize}
              height={dialSize}
            >
              <circle cx={center} cy={center} r={3} fill="#C8B6FF" />
              <line
                x1={center}
                y1={center}
                x2={selected.x}
                y2={selected.y}
                stroke="#C8B6FF"
                strokeWidth={2}
              />
              <circle cx={selected.x} cy={selected.y} r={22} fill="#C8B6FF" />
            </svg>
            {positions.map((pos) => {
              const isSelected = pos.value === selectedValue;
              return (
                <div
                  key={`${mode}-${pos.value}`}
                  className={`pointer-events-none absolute flex items-center justify-center text-base tabular-nums ${
                    isSelected ? "font-bold text-[#1A1620]" : "text-white/85"
                  }`}
                  style={{
                    width: 36,
                    height: 36,
                    left: pos.x - 18,
                    top: pos.y - 18,
                  }}
                >
                  {mode === "hour" ? pos.value : padNumber(pos.value)}
                </div>
              );
            })}
          </div>
        </div>

        <div className="mt-6 flex items-center justify-end gap-6">
          <button
            type="button"
            onClick={onClose}
            className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]"
          >
            Отменить
          </button>
          <button
            type="button"
            onClick={handleConfirm}
            className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]"
          >
            Ок
          </button>
        </div>
      </div>
    </div>
  );
}

function BottomSheet({
  isOpen,
  onClose,
  title,
  children,
  layerClass = "z-50",
  headerActions = null,
  endActions = null,
}) {
  if (!isOpen) return null;

  return (
    <div className={`fixed inset-0 ${layerClass} flex flex-col bg-[#0F1115]`}>
      <div className="flex-shrink-0 flex items-center justify-between gap-3 px-6 pt-5 pb-2 border-b border-white/5">
        <div className="flex items-center gap-3">
          <h2 className="text-xl font-black uppercase tracking-wider text-white">
            {title}
          </h2>
          {headerActions}
        </div>
        <div className="flex items-center" style={{ gap: "5mm" }}>
          {endActions}
          <button
            type="button"
            onClick={onClose}
            className="rounded-full bg-white/5 p-2 transition hover:bg-white/10"
          >
            <X className="h-6 w-6 text-white" />
          </button>
        </div>
      </div>
      <div className="flex-1 overflow-y-auto px-6 py-4">{children}</div>
    </div>
  );
}

const MONTHS_RU = [
  "Январь",
  "Февраль",
  "Март",
  "Апрель",
  "Май",
  "Июнь",
  "Июль",
  "Август",
  "Сентябрь",
  "Октябрь",
  "Ноябрь",
  "Декабрь",
];
const DAYS_RU_SHORT = ["П", "В", "С", "Ч", "П", "С", "В"];

function CalendarPicker({ value, onChange, onClose }) {
  const todayStr = (() => {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  })();
  const parse = (s) =>
    s
      ? {
          y: parseInt(s.split("-")[0]),
          m: parseInt(s.split("-")[1]) - 1,
          d: parseInt(s.split("-")[2]),
        }
      : null;
  const initial = parse(value) || parse(todayStr);
  const [viewYear, setViewYear] = useState(initial.y);
  const [viewMonth, setViewMonth] = useState(initial.m);
  const [selected, setSelected] = useState(value || todayStr);

  const firstWeekDay = (y, m) => {
    const d = new Date(y, m, 1).getDay();
    return d === 0 ? 6 : d - 1;
  };
  const daysInMonth = (y, m) => new Date(y, m + 1, 0).getDate();
  const toStr = (y, m, d) =>
    `${y}-${String(m + 1).padStart(2, "0")}-${String(d).padStart(2, "0")}`;

  const cells = [];
  for (let i = 0; i < firstWeekDay(viewYear, viewMonth); i++) cells.push(null);
  for (let i = 1; i <= daysInMonth(viewYear, viewMonth); i++) cells.push(i);

  const prevMonth = () =>
    viewMonth === 0
      ? (setViewMonth(11), setViewYear((y) => y - 1))
      : setViewMonth((m) => m - 1);
  const nextMonth = () =>
    viewMonth === 11
      ? (setViewMonth(0), setViewYear((y) => y + 1))
      : setViewMonth((m) => m + 1);

  return (
    <div
      className="fixed inset-0 z-[200] flex items-center justify-center bg-black/60 px-5"
      onClick={onClose}
    >
      <div
        className="w-full max-w-sm rounded-2xl bg-[#1E222A] p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-5 flex items-center justify-between">
          <span className="flex items-center gap-1 text-base font-semibold text-white">
            {MONTHS_RU[viewMonth]} {viewYear} г.
            <ChevronDown size={16} className="text-white/50" />
          </span>
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={prevMonth}
              className="text-white/60 hover:text-white"
            >
              <ChevronLeft size={20} />
            </button>
            <button
              type="button"
              onClick={nextMonth}
              className="text-white/60 hover:text-white"
            >
              <ChevronRight size={20} />
            </button>
          </div>
        </div>

        <div className="mb-2 grid grid-cols-7 gap-y-0.5 text-center text-xs font-bold text-white/55">
          {DAYS_RU_SHORT.map((d, i) => (
            <div key={i} className="py-2">
              {d}
            </div>
          ))}
        </div>

        <div className="grid grid-cols-7 gap-y-0.5">
          {cells.map((day, i) => {
            if (!day) return <div key={i} className="h-11" />;
            const dateStr = toStr(viewYear, viewMonth, day);
            const isToday = dateStr === todayStr;
            const isSel = dateStr === selected;
            return (
              <button
                key={i}
                type="button"
                onClick={() => setSelected(dateStr)}
                className={`mx-auto flex h-11 w-11 items-center justify-center rounded-full text-base font-medium transition-colors
                  ${isSel ? "bg-[#9B8CD5] text-[#0F1115] font-bold" : isToday ? "bg-[#6B5BAE]/40 text-[#C4B5FD]" : "text-white hover:bg-white/10"}`}
              >
                {day}
              </button>
            );
          })}
        </div>

        <div className="mt-5 flex justify-end gap-8">
          <button
            type="button"
            onClick={onClose}
            className="text-[#A89AE0] text-sm font-semibold"
          >
            Отмена
          </button>
          <button
            type="button"
            onClick={() => {
              onChange(selected);
              onClose();
            }}
            className="text-[#A89AE0] text-sm font-semibold"
          >
            Ok
          </button>
        </div>
      </div>
    </div>
  );
}

function ConfirmDialog({
  isOpen,
  onClose,
  onConfirm,
  message,
  variant = "delete",
  title,
}) {
  if (!isOpen) return null;

  const isSave = variant === "save";
  const isInfo = variant === "info";
  const isError = variant === "error";
  const accent = isSave
    ? {
        bg: "bg-emerald-500/10",
        text: "text-emerald-400",
        solid: "bg-emerald-500",
      }
    : isInfo
      ? { bg: "bg-[#6B5BAE]/15", text: "text-[#A89BD9]", solid: "bg-[#6B5BAE]" }
      : { bg: "bg-red-500/10", text: "text-red-500", solid: "bg-red-500" };
  const heading =
    title ||
    (isSave
      ? "Сохранение"
      : isInfo
        ? "Внимание"
        : isError
          ? "Ошибка"
          : "Удаление");

  return (
    <div
      className="fixed inset-0 z-[300] flex items-center justify-center bg-black/80 p-6 backdrop-blur-md"
      onClick={onClose}
    >
      <div
        className="w-full max-w-xs rounded-[2.5rem] border border-white/10 bg-[#1E222A] p-8 text-center shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div
          className={`mx-auto mb-4 flex h-16 w-16 items-center justify-center rounded-full ${accent.bg} ${accent.text}`}
        >
          {isSave ? (
            <CheckCircle2 size={32} />
          ) : isInfo ? (
            <Info size={32} />
          ) : (
            <AlertTriangle size={32} />
          )}
        </div>
        <h3 className="mb-2 text-lg font-black uppercase text-white">
          {heading}
        </h3>
        <p className="mb-8 whitespace-pre-line text-sm leading-relaxed text-gray-400">
          {message}
        </p>
        <div className="space-y-3">
          {isInfo || isError ? (
            <button
              type="button"
              onClick={onClose}
              className={`w-full rounded-2xl py-4 font-black uppercase tracking-widest text-white transition active:scale-95 ${accent.solid}`}
            >
              ОК
            </button>
          ) : (
            <>
              <button
                type="button"
                onClick={onConfirm}
                className={`w-full rounded-2xl py-4 font-black uppercase tracking-widest text-white transition active:scale-95 ${accent.solid}`}
              >
                {isSave ? "Сохранить" : "Удалить"}
              </button>
              <button
                type="button"
                onClick={onClose}
                className="w-full rounded-2xl bg-white/5 py-4 font-black uppercase tracking-widest text-gray-400 transition active:scale-95"
              >
                Отмена
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
}

function NavBtn({ active, icon, onClick }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`rounded-2xl p-4 transition-all active:scale-90 ${
        active ? "bg-[#6B5BAE]/20 text-[#6B5BAE]" : "text-gray-500"
      }`}
    >
      {React.cloneElement(icon, { size: 22 })}
    </button>
  );
}

function AppNav({
  activeTab,
  onDashboard,
  onClients,
  onPrimary,
  onProcedures,
  onStats,
}) {
  return (
    <nav
      className="fixed bottom-0 left-0 right-0 z-40 flex h-20 items-center justify-around border-t border-white/10 bg-[#1E222A]/90 px-2 shadow-2xl backdrop-blur-xl"
      style={{ paddingBottom: "env(safe-area-inset-bottom)" }}
    >
      <NavBtn
        active={activeTab === "dashboard"}
        onClick={onDashboard}
        icon={<LayoutDashboard />}
      />
      <NavBtn
        active={activeTab === "clients"}
        onClick={onClients}
        icon={<Users />}
      />

      <button
        type="button"
        onClick={onPrimary}
        className="-mt-12 flex h-16 w-16 items-center justify-center rounded-full border-8 border-[#0F1115] bg-[#6B5BAE] shadow-xl transition-all active:scale-90"
      >
        <Plus className="h-8 w-8 text-white" />
      </button>

      <NavBtn
        active={activeTab === "procedures"}
        onClick={onProcedures}
        icon={<Scissors />}
      />
      <NavBtn
        active={activeTab === "stats"}
        onClick={onStats}
        icon={<BarChart3 />}
      />
    </nav>
  );
}

function MonthCalendar({
  monthDate,
  onMonthChange,
  selectedDate,
  onSelectDate,
  markedDates,
  allowClear = false,
  compact = false,
}) {
  const monthDays = useMemo(() => getMonthDays(monthDate), [monthDate]);
  const today = getToday();
  const monthYear = monthDate instanceof Date ? monthDate : new Date(monthDate);
  const monthLabel = `${RU_MONTHS_FULL[monthYear.getMonth()]} ${monthYear.getFullYear()} г.`;

  const cellSize = compact ? "h-8 w-8" : "h-11 w-11";
  const cellText = compact ? "text-xs" : "text-base";
  const emptySize = compact ? "h-8" : "h-11";

  return (
    <div
      className={
        compact
          ? "rounded-2xl bg-[#22202A] p-3"
          : "rounded-[2.5rem] bg-[#22202A] p-5"
      }
    >
      <div className="flex items-center justify-between px-1">
        <div
          className={`font-bold text-white/85 ${compact ? "text-xs" : "text-sm"}`}
        >
          {monthLabel}
        </div>
        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={() => onMonthChange(-1)}
            className={`flex items-center justify-center rounded-full text-white/85 transition hover:bg-white/5 active:scale-95 ${compact ? "h-7 w-7" : "h-9 w-9"}`}
          >
            <ChevronLeft size={compact ? 14 : 18} />
          </button>
          <button
            type="button"
            onClick={() => onMonthChange(1)}
            className={`flex items-center justify-center rounded-full text-white/85 transition hover:bg-white/5 active:scale-95 ${compact ? "h-7 w-7" : "h-9 w-9"}`}
          >
            <ChevronRight size={compact ? 14 : 18} />
          </button>
        </div>
      </div>

      <div
        className={`grid grid-cols-7 gap-y-0.5 text-center text-xs font-bold text-white/55 ${compact ? "mt-2" : "mt-3"}`}
      >
        {RU_WEEKDAYS.map((day, i) => (
          <div key={i} className={compact ? "py-1" : "py-2"}>
            {day}
          </div>
        ))}
      </div>

      <div className="grid grid-cols-7 gap-y-0.5 text-center">
        {monthDays.map((dateKey, idx) => {
          if (!dateKey) {
            return <div key={`empty-${idx}`} className={emptySize} />;
          }

          const isSelected = selectedDate === dateKey;
          const isToday = today === dateKey;
          const dayNum = Number(dateKey.slice(-2));
          const markedCats =
            markedDates instanceof Map
              ? MARKED_CATEGORIES.filter((c) =>
                  markedDates.get(dateKey)?.has(c),
                )
              : [];

          return (
            <button
              key={dateKey}
              type="button"
              onClick={() =>
                onSelectDate(allowClear && isSelected ? null : dateKey)
              }
              className={`relative mx-auto flex items-center justify-center rounded-full transition active:scale-95 ${cellSize} ${cellText} ${
                isSelected
                  ? "bg-[#C8B6FF] font-bold text-[#1A1620]"
                  : isToday
                    ? "border border-[#C8B6FF] text-white"
                    : "text-white hover:bg-white/5"
              }`}
            >
              {dayNum}
              {markedCats.length > 0 && (
                <div
                  className={`absolute flex gap-[2px] ${compact ? "bottom-0" : "bottom-0.5"}`}
                >
                  {markedCats.map((cat) => (
                    <span
                      key={cat}
                      className={`rounded-full ${compact ? "h-1 w-1" : "h-1.5 w-1.5"}`}
                      style={{
                        backgroundColor: isSelected
                          ? "#1A1620"
                          : CATEGORY_DOT_COLOR[cat],
                      }}
                    />
                  ))}
                </div>
              )}
            </button>
          );
        })}
      </div>
    </div>
  );
}

function SaleCard({ sale, onOpen }) {
  const amount = getSaleCardAmount(sale);
  const turnover = getSaleTurnover(sale);
  const accentClass = sale.isDeferred
    ? "border-sky-400/20 bg-sky-500/10"
    : "border-white/5 bg-[#1E222A]";

  const hasNote = !!sale.notes?.trim();
  const [showNoteTip, setShowNoteTip] = useState(false);
  const longPressTimer = useRef(null);
  const longPressTriggered = useRef(false);

  const startLongPress = (e) => {
    if (!hasNote) return;
    longPressTriggered.current = false;
    longPressTimer.current = setTimeout(() => {
      longPressTriggered.current = true;
      setShowNoteTip(true);
    }, 450);
  };
  const endLongPress = () => {
    if (longPressTimer.current) {
      clearTimeout(longPressTimer.current);
      longPressTimer.current = null;
    }
    setShowNoteTip(false);
  };
  const handleClick = (e) => {
    if (longPressTriggered.current) {
      e.preventDefault();
      e.stopPropagation();
      longPressTriggered.current = false;
      return;
    }
    onOpen(sale);
  };

  return (
    <button
      type="button"
      onClick={handleClick}
      onPointerDown={startLongPress}
      onPointerUp={endLongPress}
      onPointerLeave={endLongPress}
      onPointerCancel={endLongPress}
      onContextMenu={(e) => e.preventDefault()}
      className={`relative w-full rounded-[2rem] border px-4 py-2.5 text-left transition-all active:scale-[0.99] ${accentClass}`}
      style={{
        touchAction: "manipulation",
        WebkitUserSelect: "none",
        userSelect: "none",
      }}
    >
      {hasNote && (
        <span
          aria-label="Есть заметка"
          className="pointer-events-none absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 text-white/15"
        >
          <StickyNote size={28} strokeWidth={2.25} />
        </span>
      )}
      {hasNote && showNoteTip && (
        <div className="pointer-events-none absolute bottom-full left-1/2 z-[500] mb-2 w-[min(28rem,92vw)] -translate-x-1/2">
          <div className="rounded-2xl border border-amber-300/40 bg-[#1E222A]/95 px-5 py-4 text-left shadow-2xl backdrop-blur-md note-peek-anim">
            <div className="mb-1.5 flex items-center gap-1.5 text-[10px] font-black uppercase tracking-widest text-amber-300/90">
              <StickyNote size={12} />
              Заметка к чеку • {getSaleDisplayName(sale)}
            </div>
            <div className="whitespace-pre-wrap break-words text-[13px] font-medium leading-snug text-white/95">
              {sale.notes}
            </div>
          </div>
        </div>
      )}
      <div className="flex items-center justify-between gap-3">
        <div className="flex min-w-0 items-center gap-3">
          <div
            className={`h-10 w-1.5 rounded-full ${
              sale.category === SALON_SERVICES_CATEGORY
                ? "bg-[#6B5BAE]"
                : sale.category === SALON_PAYROLL_CATEGORY
                  ? "bg-sky-400"
                  : sale.category === HOME_CATEGORY
                    ? "bg-emerald-500"
                    : "bg-amber-500"
            }`}
          />
          <div className="min-w-0">
            <div className="truncate text-sm font-bold leading-tight text-white">
              {getSaleDisplayName(sale)}
            </div>
            <div className="mt-0.5 text-[10px] font-black uppercase tracking-tight leading-tight text-gray-400">
              {formatDate(sale.date)} • {sale.time}
            </div>
            <div className="mt-0.5 flex flex-wrap items-center gap-2">
              <span className="text-[10px] font-black uppercase tracking-wider leading-tight text-gray-500">
                {sale.category}
              </span>
              {sale.isDeferred && (
                <span className="rounded-full bg-sky-400/15 px-2 py-0.5 text-[9px] font-black uppercase tracking-[0.2em] text-sky-300">
                  Отсрочен
                </span>
              )}
            </div>
          </div>
        </div>

        <div className="text-right">
          {turnover > 0 && (
            <div className="font-mono text-[15px] font-black leading-tight text-white/90">
              {turnover.toLocaleString()} {CURRENCY}
            </div>
          )}
          <div className="font-mono text-[15px] font-black leading-tight text-[#6B5BAE]">
            {amount.toLocaleString()} {CURRENCY}
          </div>
        </div>
      </div>
    </button>
  );
}

function SaleDetailsSheet({
  sale,
  isOpen,
  onClose,
  onEdit,
  onDelete,
  onRepeat,
  onConduct,
}) {
  if (!sale) return null;

  const items = Array.isArray(sale.items) ? sale.items : [];
  const turnover = getSaleTurnover(sale);
  const accrual = getSaleAccrual(sale);
  const income = getSaleIncome(sale);
  const cleanIncome = getSaleSalonCleanIncome(sale);
  const isSalonServices = sale.category === SALON_SERVICES_CATEGORY;
  const isSalonPayroll = sale.category === SALON_PAYROLL_CATEGORY;
  const payrollType = getPayrollType(sale.payrollType || sale.salonExtraType);
  const summaryAmount = isSalonServices
    ? accrual || cleanIncome
    : isSalonPayroll
      ? cleanIncome
      : income;

  return (
    <BottomSheet
      isOpen={isOpen}
      onClose={onClose}
      title={`Чек: ${getSaleDisplayName(sale)}`}
      layerClass="z-[80]"
    >
      <div className="space-y-4 pb-8">
        <div className="rounded-[2rem] border border-white/5 bg-white/5 p-4">
          <div className="flex items-start justify-between gap-3">
            <div>
              <div className="text-lg font-black text-white">
                {getSaleDisplayName(sale)}
              </div>
              <div className="mt-1 text-[10px] font-black uppercase tracking-widest text-gray-500">
                {formatDate(sale.date)} • {sale.time}
              </div>
              <div className="mt-2 flex flex-wrap gap-2">
                <span className="rounded-full bg-white/5 px-3 py-1 text-[10px] font-black uppercase tracking-widest text-white/70">
                  {sale.category}
                </span>
                {sale.isDeferred && (
                  <span className="rounded-full bg-sky-400/15 px-3 py-1 text-[10px] font-black uppercase tracking-widest text-sky-300">
                    Отсроченный платёж
                  </span>
                )}
              </div>
            </div>

            <div className="text-right">
              {turnover > 0 && (
                <div className="font-mono text-xs font-black text-white/70">
                  {turnover.toLocaleString()} {CURRENCY}
                </div>
              )}
              <div className="font-mono text-lg font-black text-[#6B5BAE]">
                {summaryAmount.toLocaleString()} {CURRENCY}
              </div>
            </div>
          </div>
        </div>

        {sale.isDeferred && (
          <div className="rounded-[2rem] border border-sky-400/20 bg-sky-500/10 p-4 text-sm font-bold text-sky-100">
            Чек сохранён как отсроченный и не участвует в обороте и доходе, пока
            не будет проведён.
          </div>
        )}

        <div className="rounded-[2rem] border border-white/5 bg-[#15181E] p-4">
          <div className="mb-3 text-[10px] font-black uppercase tracking-widest text-gray-500">
            Состав чека
          </div>

          {!isSalonServices && !isSalonPayroll && items.length === 0 ? (
            <div className="flex items-center justify-between rounded-2xl bg-white/5 px-4 py-3 text-sm font-bold">
              <span className="text-gray-400">Доход</span>
              <span className="font-mono text-[#6B5BAE]">
                {Number(sale.manualIncome || 0).toLocaleString()} {CURRENCY}
              </span>
            </div>
          ) : isSalonPayroll ? (
            <div className="flex items-center justify-between rounded-2xl bg-sky-500/10 px-4 py-3 text-sm font-bold">
              <span className="text-sky-200">{payrollType.label}</span>
              <span className="font-mono text-sky-300">
                {cleanIncome.toLocaleString()} {CURRENCY}
              </span>
            </div>
          ) : isSalonServices && items.length === 0 ? (
            <div className="rounded-2xl bg-white/5 px-4 py-3 text-sm font-bold text-gray-400">
              Без услуг
            </div>
          ) : (
            <div className="space-y-2">
              {items.map((item, idx) => (
                <div
                  key={item.instanceId || idx}
                  className="rounded-2xl border border-white/5 bg-white/5 px-4 py-3"
                >
                  <div className="flex items-start justify-between gap-3">
                    <div className="min-w-0">
                      <div className="truncate text-sm font-bold text-white">
                        {item.name}
                      </div>
                      <div className="mt-1 text-[10px] font-black uppercase tracking-widest text-gray-500">
                        База: {Number(item.price || 0).toLocaleString()}{" "}
                        {CURRENCY}
                      </div>
                    </div>
                    <div className="text-right">
                      <div className="font-mono text-xs font-black text-white/70">
                        {Number(
                          item.actualPrice || item.price || 0,
                        ).toLocaleString()}{" "}
                        {CURRENCY}
                      </div>
                      <div className="font-mono text-xs font-black text-[#6B5BAE]">
                        {Number(item.income || 0).toLocaleString()} {CURRENCY}
                      </div>
                    </div>
                  </div>
                </div>
              ))}
            </div>
          )}

          {isSalonServices ? (
            <div className="mt-3 flex flex-nowrap items-stretch gap-2">
              <div className="inline-flex flex-col rounded-2xl border border-white/5 bg-black/20 px-3 py-2">
                <span className="text-[10px] font-black uppercase tracking-widest text-gray-500">
                  Оборот
                </span>
                <span className="mt-1 whitespace-nowrap font-mono text-base font-black text-white">
                  {turnover.toLocaleString()} {CURRENCY}
                </span>
              </div>
              <div className="inline-flex flex-col rounded-2xl border border-[#6B5BAE]/20 bg-[#6B5BAE]/10 px-3 py-2">
                <span className="text-[10px] font-black uppercase tracking-widest text-[#6B5BAE]">
                  Начисление
                </span>
                <span className="mt-1 whitespace-nowrap font-mono text-base font-black text-[#6B5BAE]">
                  {accrual.toLocaleString()} {CURRENCY}
                </span>
              </div>
              <div className="inline-flex flex-col rounded-2xl border border-emerald-500/20 bg-emerald-500/10 px-3 py-2">
                <span className="text-[10px] font-black uppercase tracking-widest text-emerald-300">
                  Чаевые
                </span>
                <span className="mt-1 whitespace-nowrap font-mono text-base font-black text-emerald-300">
                  {cleanIncome.toLocaleString()} {CURRENCY}
                </span>
              </div>
            </div>
          ) : isSalonPayroll ? (
            <div className="mt-3 rounded-2xl border border-sky-400/20 bg-sky-500/10 p-4">
              <div className="text-[10px] font-black uppercase tracking-widest text-sky-300">
                Сумма
              </div>
              <div className="mt-2 font-mono text-lg font-black text-sky-300">
                {cleanIncome.toLocaleString()} {CURRENCY}
              </div>
            </div>
          ) : (
            <div className="mt-3 rounded-2xl border border-[#6B5BAE]/20 bg-[#6B5BAE]/10 p-4">
              <div className="text-[10px] font-black uppercase tracking-widest text-[#6B5BAE]">
                Доход
              </div>
              <div className="mt-2 font-mono text-lg font-black text-[#6B5BAE]">
                {income.toLocaleString()} {CURRENCY}
              </div>
            </div>
          )}
        </div>

        {sale.notes?.trim() && (
          <div className="rounded-[2rem] border border-white/5 bg-[#15181E] p-4">
            <div className="mb-2 text-[10px] font-black uppercase tracking-widest text-gray-500">
              Заметки
            </div>
            <div className="whitespace-pre-wrap text-sm font-bold leading-relaxed text-white/80">
              {sale.notes}
            </div>
          </div>
        )}

        {sale.isDeferred ? (
          <div className="grid grid-cols-2 gap-3 pt-2">
            <button
              type="button"
              onClick={() => onConduct(sale)}
              className="rounded-[2rem] bg-emerald-500 py-3 text-sm font-black uppercase tracking-widest text-white active:scale-95"
            >
              Оплачено
            </button>
            <button
              type="button"
              onClick={() => onDelete(sale.id)}
              className="rounded-[2rem] bg-red-500 py-3 text-sm font-black uppercase tracking-widest text-white active:scale-95"
            >
              Удалить
            </button>
          </div>
        ) : (
          <div className="flex gap-2 pt-2">
            <button
              type="button"
              onClick={() => onEdit(sale)}
              className="flex-1 rounded-2xl border border-white/10 bg-white/5 py-3 text-[10px] font-black uppercase active:scale-95"
            >
              Правка
            </button>

            <button
              type="button"
              onClick={() => onRepeat(sale)}
              className="flex flex-1 items-center justify-center gap-2 rounded-2xl border border-[#6B5BAE]/20 bg-[#6B5BAE]/10 py-3 text-[10px] font-black uppercase text-[#6B5BAE] active:scale-95"
            >
              <Copy size={12} /> Копия
            </button>

            <button
              type="button"
              onClick={() => onDelete(sale.id)}
              className="rounded-2xl bg-red-500/10 p-3 text-red-500 active:scale-90"
            >
              <Trash2 size={16} />
            </button>
          </div>
        )}
      </div>
    </BottomSheet>
  );
}

function InlineDatePickerCard({ label, value, onChange, markedDates }) {
  const [mode, setMode] = useState("calendar");
  const [textValue, setTextValue] = useState(
    isoToDDMMYYYY(value || getToday()),
  );
  const [textError, setTextError] = useState(false);
  const [monthDate, setMonthDate] = useState(
    () => parseDateKey(value || getToday()) || new Date(),
  );
  useEffect(() => {
    const d = parseDateKey(value || getToday());
    if (d) setMonthDate(new Date(d.getFullYear(), d.getMonth(), 1));
  }, [value]);

  const enterText = () => {
    setTextValue(isoToDDMMYYYY(value || getToday()));
    setTextError(false);
    setMode("text");
  };

  return (
    <div>
      <div className="mb-2 flex items-center justify-between px-2">
        <div>
          {label && (
            <div className="text-sm font-bold text-white/80">{label}</div>
          )}
          <div className="mt-1 text-2xl font-light text-white">
            {value ? formatHeaderDate(value) : "—"}
          </div>
        </div>
        <button
          type="button"
          onClick={() =>
            mode === "calendar" ? enterText() : setMode("calendar")
          }
          aria-label="toggle date input"
          className="flex h-9 w-9 items-center justify-center rounded-full text-[#C8B6FF] hover:bg-white/5"
        >
          {mode === "calendar" ? (
            <svg
              width="18"
              height="18"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <path d="M12 20h9" />
              <path d="M16.5 3.5a2.121 2.121 0 1 1 3 3L7 19l-4 1 1-4 12.5-12.5z" />
            </svg>
          ) : (
            <svg
              width="18"
              height="18"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <rect x="3" y="4" width="18" height="18" rx="2" />
              <path d="M16 2v4M8 2v4M3 10h18" />
            </svg>
          )}
        </button>
      </div>

      {mode === "calendar" ? (
        <div>
          <MonthCalendar
            monthDate={monthDate}
            onMonthChange={(diff) => setMonthDate((p) => shiftMonth(p, diff))}
            selectedDate={value}
            onSelectDate={(d) => onChange(d || getToday())}
            markedDates={markedDates}
          />
          <div className="mt-2 flex justify-end">
            <button
              type="button"
              onClick={() => {
                const t = getToday();
                onChange(t);
                const d = parseDateKey(t);
                if (d) setMonthDate(new Date(d.getFullYear(), d.getMonth(), 1));
              }}
              className="rounded-full px-3 py-1.5 text-[10px] font-bold uppercase tracking-wider text-[#C8B6FF] hover:bg-white/5"
            >
              Сегодня
            </button>
          </div>
        </div>
      ) : (
        <div className="rounded-[2.5rem] bg-[#22202A] p-5">
          <div
            className={`relative rounded-md border-2 px-4 pb-3 pt-5 ${textError ? "border-red-400" : "border-[#C8B6FF]"}`}
          >
            <span
              className={`absolute -top-2.5 left-3 bg-[#22202A] px-1 text-xs ${textError ? "text-red-400" : "text-[#C8B6FF]"}`}
            >
              Дата
            </span>
            <input
              data-form-type="other"
              data-lpignore="true"
              data-1p-ignore="true"
              autoComplete="off"
              autoCorrect="off"
              autoCapitalize="off"
              spellCheck={false}
              type="text"
              inputMode="numeric"
              placeholder="ДД.ММ.ГГГГ"
              value={textValue}
              onChange={(e) => {
                const v = e.target.value;
                setTextValue(v);
                const iso = ddmmyyyyToIso(v);
                if (iso) {
                  setTextError(false);
                  onChange(iso);
                  const [y, m] = iso.split("-").map((n) => parseInt(n, 10));
                  setMonthDate(new Date(y, m - 1, 1));
                } else if (v.trim()) {
                  setTextError(true);
                } else {
                  setTextError(false);
                }
              }}
              className="w-full bg-transparent text-xl font-light text-white outline-none"
              autoFocus
            />
          </div>
          {textError && (
            <div className="mt-2 text-xs text-red-400">
              Неверный формат даты
            </div>
          )}
          <div className="mt-3 flex justify-end">
            <button
              type="button"
              disabled={!ddmmyyyyToIso(textValue)}
              onClick={() => {
                const iso = ddmmyyyyToIso(textValue);
                if (!iso) {
                  setTextError(true);
                  return;
                }
                onChange(iso);
                const [y, m] = iso.split("-").map((n) => parseInt(n, 10));
                setMonthDate(new Date(y, m - 1, 1));
                setMode("calendar");
              }}
              className="rounded-full px-5 py-2 text-sm font-bold uppercase tracking-wider text-[#C8B6FF] hover:bg-white/5 disabled:opacity-40"
            >
              Ок
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

export default function App() {
  const [activeTab, setActiveTab] = useState("dashboard");
  const initialData = useMemo(() => getStoredAppData(), []);
  const [sales, setSales] = useState(initialData.sales);
  const [procedures, setProcedures] = useState(initialData.procedures);
  const [clients, setClients] = useState(initialData.clients);

  const [isModalOpen, setIsModalOpen] = useState(false);
  const [isClientModalOpen, setIsClientModalOpen] = useState(false);
  const [isProcModalOpen, setIsProcModalOpen] = useState(false);
  const [isStatsOpen, setIsStatsOpen] = useState(false);
  const [isStatsChartOpen, setIsStatsChartOpen] = useState(false);
  const [reportRange, setReportRange] = useState(() => {
    const now = new Date();
    const start = new Date(now.getFullYear(), now.getMonth(), 1);
    const end = new Date(now.getFullYear(), now.getMonth() + 1, 0);
    const toKey = (d) =>
      `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
    return { start: toKey(start), end: toKey(end) };
  });
  const [reportRangeEditing, setReportRangeEditing] = useState(null);
  const [reportClients, setReportClients] = useState("all");
  const [reportClientSearch, setReportClientSearch] = useState("");
  const [reportCategories, setReportCategories] = useState("all");
  const [reportServices, setReportServices] = useState("all");
  const [reportServiceSearch, setReportServiceSearch] = useState("");
  const [reportShowFilters, setReportShowFilters] = useState(false);
  const [reportFilterPanel, setReportFilterPanel] = useState(null);
  const [reportChartType, setReportChartType] = useState("bar");
  const [reportGroupBy, setReportGroupBy] = useState("category");
  const [reportDrillItem, setReportDrillItem] = useState(null);
  const [reportDrillSort, setReportDrillSort] = useState("date");
  const [isStatsBreakdownOpen, setIsStatsBreakdownOpen] = useState(false);
  const [isTimePickerOpen, setIsTimePickerOpen] = useState(false);
  const [isDatePickerOpen, setIsDatePickerOpen] = useState(false);
  const [calendarScreenMode, setCalendarScreenMode] = useState("calendar");
  const [calendarScreenTextValue, setCalendarScreenTextValue] = useState("");
  const [calendarScreenTextError, setCalendarScreenTextError] = useState(false);
  const [statsBreakdownType, setStatsBreakdownType] = useState("income");
  const [isClientHistoryOpen, setIsClientHistoryOpen] = useState(false);
  const [isCalendarScreenOpen, setIsCalendarScreenOpen] = useState(false);
  const [showClientSuggestions, setShowClientSuggestions] = useState(false);
  const [showStatsClientSuggestions, setShowStatsClientSuggestions] =
    useState(false);
  const [backHint, setBackHint] = useState(false);
  const [showScrollTop, setShowScrollTop] = useState(false);

  const [selectedSale, setSelectedSale] = useState(null);
  const [saleDetailsId, setSaleDetailsId] = useState(null);
  const [selectedClient, setSelectedClient] = useState(null);
  const [selectedCategories, setSelectedCategories] = useState([...CATEGORIES]);
  const [searchQuery, setSearchQuery] = useState("");
  const [statsPeriod, setStatsPeriod] = useState("month");
  const [statsClient, setStatsClient] = useState("all");
  const [statsClientSearch, setStatsClientSearch] = useState("");
  const [statsDay, setStatsDay] = useState(getToday());
  const [statsDayMonth, setStatsDayMonth] = useState(
    () => parseDateKey(getToday()) || new Date(),
  );
  const [calendarScreenMonth, setCalendarScreenMonth] = useState(
    () => parseDateKey(getToday()) || new Date(),
  );
  const [calendarScreenSelectedDate, setCalendarScreenSelectedDate] =
    useState(null);
  const [customRangeEditing, setCustomRangeEditing] = useState(null);
  const [customRange, setCustomRange] = useState({
    start: getToday(),
    end: getToday(),
  });

  const [editingProc, setEditingProc] = useState(null);
  const [editingClient, setEditingClient] = useState(null);
  const [procSearch, setProcSearch] = useState("");
  const [recentProcIds, setRecentProcIds] = useState([]);
  const [procedureListSearch, setProcedureListSearch] = useState("");
  const [clientListSearch, setClientListSearch] = useState("");
  const [clientSortMode, setClientSortMode] = useState("name");
  const [clientPinNotes, setClientPinNotes] = useState(false);
  const [salesPinNotes, setSalesPinNotes] = useState(false);
  const [newClientName, setNewClientName] = useState("");
  const [newClientRegistrationDate, setNewClientRegistrationDate] =
    useState(getToday());
  const [newClientNotes, setNewClientNotes] = useState("");
  const [isCalendarOpen, setIsCalendarOpen] = useState(false);
  const [newSale, setNewSale] = useState(getInitialSaleState());
  const [manualService, setManualService] = useState({
    name: "",
    price: "",
    income: "",
    active: false,
  });

  const [confirmData, setConfirmData] = useState({
    isOpen: false,
    onConfirm: null,
    message: "",
  });

  const fileInputRef = useRef(null);
  const saleClientWrapRef = useRef(null);
  const statsClientWrapRef = useRef(null);
  const reportFilterWrapRef = useRef(null);
  const saleClientRef = useRef(null);
  const saleDateRef = useRef(null);
  const saleTimeRef = useRef(null);
  const manualNameRef = useRef(null);
  const manualPriceRef = useRef(null);
  const manualIncomeRef = useRef(null);
  const manualSaleIncomeRef = useRef(null);
  const clientInputRef = useRef(null);
  const clientDateRef = useRef(null);
  const procNameRef = useRef(null);
  const procPriceRef = useRef(null);
  const procIncomeRef = useRef(null);
  const backHandlerRef = useRef(null);
  const lastBackAtRef = useRef(0);
  const backHintTimerRef = useRef(null);
  const lastLayerCloseAtRef = useRef(0);
  const lastPopstateAtRef = useRef(0);

  const closeTopLayerForBack = () => {
    if (confirmData.isOpen) {
      setConfirmData((prev) => ({ ...prev, isOpen: false }));
      return true;
    }

    if (showStatsClientSuggestions) {
      setShowStatsClientSuggestions(false);
      return true;
    }

    if (showClientSuggestions) {
      setShowClientSuggestions(false);
      return true;
    }

    if (reportDrillItem) {
      setReportDrillItem(null);
      return true;
    }

    if (isStatsOpen || isStatsChartOpen || isStatsBreakdownOpen) {
      setIsStatsChartOpen(false);
      setIsStatsBreakdownOpen(false);
      setIsStatsOpen(false);
      if (activeTab !== "dashboard") {
        setTabDirection("right");
        setActiveTab("dashboard");
      }
      return true;
    }

    const hasOpenLayer =
      saleDetailsId ||
      isModalOpen ||
      isProcModalOpen ||
      isClientModalOpen ||
      isClientHistoryOpen ||
      isCalendarScreenOpen ||
      activeTab !== "dashboard";

    if (hasOpenLayer) {
      setSaleDetailsId(null);
      setIsModalOpen(false);
      setIsProcModalOpen(false);
      setIsClientModalOpen(false);
      setIsClientHistoryOpen(false);
      setIsCalendarScreenOpen(false);
      if (activeTab !== "dashboard") {
        setTabDirection("right");
        setActiveTab("dashboard");
      }
      return true;
    }

    return false;
  };

  const handleBackNavigation = () => {
    if (closeTopLayerForBack()) {
      setBackHint(false);
      lastBackAtRef.current = 0;
      lastLayerCloseAtRef.current = Date.now();
      window.clearTimeout(backHintTimerRef.current);
      return false;
    }

    const isCleanDashboard =
      activeTab === "dashboard" &&
      !isStatsOpen &&
      !isStatsChartOpen &&
      !isStatsBreakdownOpen &&
      !isModalOpen &&
      !isProcModalOpen &&
      !isClientModalOpen &&
      !isClientHistoryOpen &&
      !isCalendarScreenOpen &&
      !saleDetailsId &&
      !reportDrillItem &&
      !confirmData.isOpen;

    if (!isCleanDashboard) {
      lastBackAtRef.current = 0;
      return false;
    }

    const now = Date.now();

    if (now - lastLayerCloseAtRef.current < BACK_LAYER_COOLDOWN) {
      lastBackAtRef.current = 0;
      setBackHint(true);
      window.clearTimeout(backHintTimerRef.current);
      backHintTimerRef.current = window.setTimeout(() => {
        setBackHint(false);
      }, BACK_EXIT_DELAY);
      return false;
    }

    if (
      lastBackAtRef.current > 0 &&
      now - lastBackAtRef.current < BACK_EXIT_DELAY
    ) {
      window.clearTimeout(backHintTimerRef.current);
      setBackHint(false);
      lastBackAtRef.current = 0;
      exitApp();
      return true;
    }

    lastBackAtRef.current = now;
    setBackHint(true);
    window.clearTimeout(backHintTimerRef.current);
    backHintTimerRef.current = window.setTimeout(() => {
      setBackHint(false);
      lastBackAtRef.current = 0;
    }, BACK_EXIT_DELAY);

    return false;
  };

  useEffect(() => {
    backHandlerRef.current = handleBackNavigation;
  });

  useEffect(() => {
    if (
      !showClientSuggestions &&
      !showStatsClientSuggestions &&
      !reportFilterPanel
    ) {
      return;
    }

    const handleOutside = (event) => {
      const target = event.target;
      if (
        showClientSuggestions &&
        saleClientWrapRef.current &&
        !saleClientWrapRef.current.contains(target)
      ) {
        setShowClientSuggestions(false);
      }
      if (
        showStatsClientSuggestions &&
        statsClientWrapRef.current &&
        !statsClientWrapRef.current.contains(target)
      ) {
        setShowStatsClientSuggestions(false);
      }
      if (
        reportFilterPanel &&
        reportFilterWrapRef.current &&
        !reportFilterWrapRef.current.contains(target)
      ) {
        setReportFilterPanel(null);
      }
    };

    document.addEventListener("pointerdown", handleOutside);
    return () => document.removeEventListener("pointerdown", handleOutside);
  }, [showClientSuggestions, showStatsClientSuggestions, reportFilterPanel]);

  useEffect(() => {
    const pushBackState = () => window.history.pushState({ kasBack: true }, "");

    pushBackState();

    const handlePopState = () => {
      const now = Date.now();
      if (now - lastPopstateAtRef.current < BACK_DEBOUNCE) {
        pushBackState();
        return;
      }
      lastPopstateAtRef.current = now;
      const shouldExit = backHandlerRef.current?.() === true;
      if (!shouldExit) pushBackState();
    };

    window.addEventListener("popstate", handlePopState);

    let removeCapListener: (() => void) | null = null;
    let cancelled = false;
    const capacitorAppModule = "@capacitor/app";
    import(/* @vite-ignore */ capacitorAppModule)
      .then(({ App }) => {
        if (cancelled) return;
        capacitorAppRef = App;
        const subPromise = App.addListener("backButton", () => {
          const now = Date.now();
          if (now - lastPopstateAtRef.current < BACK_DEBOUNCE) return;
          lastPopstateAtRef.current = now;
          backHandlerRef.current?.();
        });
        removeCapListener = () => {
          subPromise.then((sub: any) => sub.remove?.()).catch(() => {});
        };
      })
      .catch(() => {});

    return () => {
      cancelled = true;
      removeCapListener?.();
      window.removeEventListener("popstate", handlePopState);
      window.clearTimeout(backHintTimerRef.current);
    };
  }, []);

  useEffect(() => {
    const handleScroll = () => {
      setShowScrollTop(window.scrollY > 320);
    };
    handleScroll();
    window.addEventListener("scroll", handleScroll, { passive: true });
    return () => window.removeEventListener("scroll", handleScroll);
  }, []);

  useEffect(() => {
    localStorage.setItem(STORAGE_KEYS.SALES, JSON.stringify(sales));
  }, [sales]);

  useEffect(() => {
    localStorage.setItem(STORAGE_KEYS.PROCEDURES, JSON.stringify(procedures));
  }, [procedures]);

  useEffect(() => {
    localStorage.setItem(STORAGE_KEYS.CLIENTS, JSON.stringify(clients));
  }, [clients]);

  useEffect(() => {
    if (isModalOpen) {
      setTimeout(() => saleClientRef.current?.focus(), 50);
    }
  }, [isModalOpen]);

  useEffect(() => {
    if (manualService.active) {
      setTimeout(() => manualNameRef.current?.focus(), 50);
    }
  }, [manualService.active]);

  useEffect(() => {
    if (isClientModalOpen) {
      setTimeout(() => clientInputRef.current?.focus(), 50);
    }
  }, [isClientModalOpen]);

  useEffect(() => {
    if (isProcModalOpen) {
      setTimeout(() => procNameRef.current?.focus(), 50);
    }
  }, [isProcModalOpen]);

  const filteredSales = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();

    const sorted = sortSalesByDateTimeDesc(
      sales.filter((sale) => {
        const matchCategory = selectedCategories.includes(sale.category);

        if (!q) return matchCategory;

        const matchClient = String(sale.clientName || "")
          .toLowerCase()
          .includes(q);
        const matchService = (sale.items || []).some((item) =>
          String(item.name || "")
            .toLowerCase()
            .includes(q),
        );

        return matchCategory && (matchClient || matchService);
      }),
    );

    if (salesPinNotes) {
      const withNotes = sorted.filter((s) => !!s.notes?.trim());
      const without = sorted.filter((s) => !s.notes?.trim());
      return [...withNotes, ...without];
    }

    return sorted;
  }, [sales, searchQuery, selectedCategories, salesPinNotes]);

  const filteredClients = useMemo(() => {
    const q = clientListSearch.trim().toLowerCase();

    const filtered = clients.filter((client) => {
      if (!q) return true;
      return client.name.toLowerCase().includes(q);
    });

    const sorted = [...filtered].sort((a, b) => {
      if (clientSortMode === "date") {
        const da = a.registeredAt || "";
        const db = b.registeredAt || "";
        if (da !== db) return db.localeCompare(da);
        return a.name.localeCompare(b.name, "ru");
      }
      return a.name.localeCompare(b.name, "ru");
    });

    if (clientPinNotes) {
      const withNotes = sorted.filter((c) => !!c.notes?.trim());
      const without = sorted.filter((c) => !c.notes?.trim());
      return [...withNotes, ...without];
    }

    return sorted;
  }, [clients, clientListSearch, clientSortMode, clientPinNotes]);

  const clientSuggestions = useMemo(() => {
    const q = newSale.clientName.trim().toLowerCase();
    const sorted = [...clients].sort((a, b) =>
      a.name.localeCompare(b.name, "ru"),
    );

    if (!q) return sorted;
    return sorted.filter((client) => client.name.toLowerCase().includes(q));
  }, [clients, newSale.clientName]);

  const filteredProcedures = useMemo(() => {
    const q = procedureListSearch.trim().toLowerCase();

    return procedures
      .filter((procedure) =>
        String(procedure.name || "")
          .toLowerCase()
          .includes(q),
      )
      .sort((a, b) => a.name.localeCompare(b.name, "ru"));
  }, [procedures, procedureListSearch]);

  const filteredStatsClients = useMemo(() => {
    const q = statsClientSearch.trim().toLowerCase();

    return [...clients]
      .sort((a, b) => a.name.localeCompare(b.name, "ru"))
      .filter((client) => client.name.toLowerCase().includes(q));
  }, [clients, statsClientSearch]);

  const selectedClientSales = useMemo(() => {
    if (!selectedClient) return [];

    return sortSalesByDateTimeDesc(
      sales.filter((sale) => sale.clientName === selectedClient.name),
    );
  }, [sales, selectedClient]);

  const calculateStats = (data) => {
    if (!Array.isArray(data)) {
      return {
        turnover: 0,
        income: 0,
        accrual: 0,
        salonCleanIncome: 0,
        homeIncome: 0,
        kalymIncome: 0,
      };
    }

    return data.reduce(
      (acc, sale) =>
        sale.isDeferred
          ? acc
          : {
              turnover: acc.turnover + getSaleTurnover(sale),
              income: acc.income + getSaleAnalyticsIncome(sale),
              accrual: acc.accrual + getSaleAccrual(sale),
              salonCleanIncome:
                acc.salonCleanIncome + getSaleSalonCleanIncome(sale),
              homeIncome:
                acc.homeIncome +
                (sale.category === HOME_CATEGORY ? getSaleIncome(sale) : 0),
              kalymIncome:
                acc.kalymIncome +
                (sale.category === KALYM_CATEGORY ? getSaleIncome(sale) : 0),
            },
      {
        turnover: 0,
        income: 0,
        accrual: 0,
        salonCleanIncome: 0,
        homeIncome: 0,
        kalymIncome: 0,
      },
    );
  };

  const dashboardMonthSales = useMemo(() => {
    const now = new Date();

    return sales.filter((sale) => {
      if (sale.isDeferred) return false;

      const saleDate = parseDateKey(sale.date);
      if (!saleDate) return false;

      return (
        saleDate.getMonth() === now.getMonth() &&
        saleDate.getFullYear() === now.getFullYear()
      );
    });
  }, [sales]);

  const dashboardStats = useMemo(
    () => calculateStats(dashboardMonthSales),
    [dashboardMonthSales],
  );

  const statsFilteredSales = useMemo(() => {
    const now = new Date();

    return sales.filter((sale) => {
      if (sale.isDeferred) return false;
      if (!selectedCategories.includes(sale.category)) return false;
      if (statsClient !== "all" && sale.clientName !== statsClient)
        return false;

      const saleDate = parseDateKey(sale.date);
      if (!saleDate) return false;
      saleDate.setHours(0, 0, 0, 0);

      if (statsPeriod === "day") {
        return sale.date === statsDay;
      }

      if (statsPeriod === "month") {
        return (
          saleDate.getMonth() === now.getMonth() &&
          saleDate.getFullYear() === now.getFullYear()
        );
      }

      if (statsPeriod === "year") {
        return saleDate.getFullYear() === now.getFullYear();
      }

      if (statsPeriod === "custom") {
        if (!customRange.start || !customRange.end) return true;

        const start = parseDateKey(customRange.start);
        const end = parseDateKey(customRange.end);
        if (!start || !end) return true;
        start.setHours(0, 0, 0, 0);
        end.setHours(0, 0, 0, 0);

        return saleDate >= start && saleDate <= end;
      }

      return true;
    });
  }, [
    sales,
    selectedCategories,
    statsClient,
    statsPeriod,
    customRange,
    statsDay,
  ]);

  const periodStats = useMemo(
    () => calculateStats(statsFilteredSales),
    [statsFilteredSales],
  );

  const reportFilteredSales = useMemo(() => {
    return sales.filter((sale) => {
      if (sale.isDeferred) return false;

      const cats = reportCategories;
      if (cats !== "all" && cats.size > 0 && !cats.has(sale.category))
        return false;
      if (cats !== "all" && cats.size === 0) return false;

      const cls = reportClients;
      if (cls !== "all") {
        if (cls.size === 0) return false;
        if (sale.category === SALON_PAYROLL_CATEGORY) return false;
        if (!cls.has(sale.clientName)) return false;
      }

      const svcs = reportServices;
      if (svcs !== "all") {
        if (svcs.size === 0) return false;
        if (sale.category !== SALON_SERVICES_CATEGORY) return false;
        const items = Array.isArray(sale.items) ? sale.items : [];
        if (!items.some((it) => svcs.has(it.name))) return false;
      }

      const saleDate = parseDateKey(sale.date);
      if (!saleDate) return false;
      saleDate.setHours(0, 0, 0, 0);

      if (reportRange.start && reportRange.end) {
        const start = parseDateKey(reportRange.start);
        const end = parseDateKey(reportRange.end);
        if (start && end) {
          start.setHours(0, 0, 0, 0);
          end.setHours(0, 0, 0, 0);
          if (saleDate < start || saleDate > end) return false;
        }
      }

      return true;
    });
  }, [sales, reportCategories, reportClients, reportServices, reportRange]);

  const reportServiceStats = useMemo(() => {
    const map = new Map();
    sales.forEach((sale) => {
      if (sale.isDeferred) return;
      if (sale.category !== SALON_SERVICES_CATEGORY) return;

      const cats = reportCategories;
      if (cats !== "all" && !cats.has(sale.category)) return;

      const cls = reportClients;
      if (cls !== "all" && !cls.has(sale.clientName)) return;

      const saleDate = parseDateKey(sale.date);
      if (!saleDate) return;
      saleDate.setHours(0, 0, 0, 0);
      if (reportRange.start && reportRange.end) {
        const start = parseDateKey(reportRange.start);
        const end = parseDateKey(reportRange.end);
        if (start && end) {
          start.setHours(0, 0, 0, 0);
          end.setHours(0, 0, 0, 0);
          if (saleDate < start || saleDate > end) return;
        }
      }

      const items = Array.isArray(sale.items) ? sale.items : [];
      items.forEach((it) => {
        const name = it.name || "Без названия";
        const cur = map.get(name) || { count: 0, sum: 0 };
        cur.count += 1;
        cur.sum += Number(it.actualPrice || it.price || 0);
        map.set(name, cur);
      });
    });
    procedures.forEach((p) => {
      if (!map.has(p.name)) map.set(p.name, { count: 0, sum: 0 });
    });
    return map;
  }, [sales, procedures, reportCategories, reportClients, reportRange]);

  const getReportSaleAmount = (sale) => {
    if (sale.category === SALON_SERVICES_CATEGORY) {
      return (
        getSaleTurnover(sale) ||
        getSaleAccrual(sale) ||
        Number(sale.tips || 0) ||
        Number(sale.manualIncome || 0)
      );
    }
    if (sale.category === SALON_PAYROLL_CATEGORY) {
      return Number(sale.tips || 0) || Number(sale.manualIncome || 0);
    }
    return Number(sale.manualIncome || 0) || getSaleTurnover(sale);
  };

  const reportChartData = useMemo(() => {
    const categoryPalette = {
      [SALON_SERVICES_CATEGORY]: "#6B5BAE",
      [SALON_PAYROLL_CATEGORY]: "#38BDF8",
      [HOME_CATEGORY]: "#10B981",
      [KALYM_CATEGORY]: "#F59E0B",
    };
    const clientPalette = [
      "#6B5BAE",
      "#38BDF8",
      "#10B981",
      "#F59E0B",
      "#EF4444",
      "#EC4899",
      "#8B5CF6",
      "#14B8A6",
      "#F97316",
      "#A3E635",
      "#22D3EE",
      "#F472B6",
    ];

    if (reportGroupBy === "service") {
      const map = new Map();
      reportFilteredSales.forEach((sale) => {
        if (sale.category !== SALON_SERVICES_CATEGORY) return;
        const items = Array.isArray(sale.items) ? sale.items : [];
        items.forEach((it) => {
          if (reportServices !== "all" && !reportServices.has(it.name)) return;
          const name = it.name || "Без названия";
          const amount = Number(it.actualPrice || it.price || 0);
          const prev = map.get(name) || { sum: 0, count: 0 };
          map.set(name, { sum: prev.sum + amount, count: prev.count + 1 });
        });
      });
      const items = Array.from(map.entries())
        .map(([label, st]) => ({ label, value: st.sum, count: st.count }))
        .filter((item) => item.value > 0)
        .sort((a, b) => b.value - a.value)
        .map((item, idx) => ({
          ...item,
          color: clientPalette[idx % clientPalette.length],
        }));
      const total = items.reduce((sum, item) => sum + item.value, 0);
      return { items, total };
    }

    if (reportGroupBy === "client") {
      const map = new Map();
      reportFilteredSales.forEach((sale) => {
        const amount = getReportSaleAmount(sale);
        const key =
          sale.category === SALON_PAYROLL_CATEGORY
            ? "Салон зп"
            : sale.clientName || "Без клиента";
        const prev = map.get(key) || { sum: 0, count: 0 };
        map.set(key, { sum: prev.sum + amount, count: prev.count + 1 });
      });
      const items = Array.from(map.entries())
        .map(([label, st]) => ({
          label,
          value: st.sum,
          count: st.count,
        }))
        .filter((item) => item.value > 0)
        .sort((a, b) => b.value - a.value)
        .map((item, idx) => ({
          ...item,
          color: clientPalette[idx % clientPalette.length],
        }));
      const total = items.reduce((sum, item) => sum + item.value, 0);
      return { items, total };
    }

    const map = new Map();
    const allowedCats =
      reportCategories === "all"
        ? CATEGORIES
        : CATEGORIES.filter((c) => reportCategories.has(c));
    allowedCats.forEach((cat) => map.set(cat, 0));
    reportFilteredSales.forEach((sale) => {
      if (!map.has(sale.category)) return;
      const amount = getReportSaleAmount(sale);
      map.set(sale.category, (map.get(sale.category) || 0) + amount);
    });
    const items = allowedCats.map((cat) => ({
      label: cat,
      value: map.get(cat) || 0,
      color: categoryPalette[cat] || "#6B5BAE",
    }));
    const total = items.reduce((sum, item) => sum + item.value, 0);
    return { items, total };
  }, [reportFilteredSales, reportGroupBy, reportServices, reportCategories]);

  const reportPeriodLabel = useMemo(() => {
    if (!reportRange.start || !reportRange.end) return "Период не выбран";
    return `${formatDate(reportRange.start)} - ${formatDate(reportRange.end)}`;
  }, [reportRange]);

  const exportReportCsv = () => {
    const groupName =
      reportGroupBy === "service"
        ? "Услуга"
        : reportGroupBy === "client"
          ? "Клиент"
          : "Категория";
    const showCount = reportGroupBy !== "category";
    const escape = (val) => {
      const str = String(val ?? "");
      if (/[;"\n\r]/.test(str)) {
        return `"${str.replace(/"/g, '""')}"`;
      }
      return str;
    };
    const lines = [];
    lines.push(`Период: ${reportPeriodLabel}`);
    lines.push(`Группировка: ${groupName}`);
    lines.push(`Итого: ${reportChartData.total} ${CURRENCY}`);
    lines.push("");
    const headers = [groupName, `Сумма (${CURRENCY})`];
    if (showCount) headers.push("Кол-во");
    lines.push(headers.map(escape).join(";"));
    reportChartData.items.forEach((item) => {
      const row = [item.label, item.value];
      if (showCount) row.push(item.count ?? "");
      lines.push(row.map(escape).join(";"));
    });
    const csv = "\uFEFF" + lines.join("\r\n");
    const safePeriod =
      reportRange.start && reportRange.end
        ? `${reportRange.start}_${reportRange.end}`
        : "all";
    const filename = `Отчёт_${groupName}_${safePeriod}.csv`;
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
    const file =
      typeof File !== "undefined"
        ? new File([blob], filename, { type: "text/csv;charset=utf-8" })
        : null;

    const triggerDownload = () => {
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = filename;
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    };

    if (
      file &&
      typeof navigator !== "undefined" &&
      typeof navigator.canShare === "function" &&
      navigator.canShare({ files: [file] }) &&
      typeof navigator.share === "function"
    ) {
      navigator
        .share({
          title: `Отчёт ${reportPeriodLabel}`,
          text: `Группировка: ${groupName}\nИтого: ${reportChartData.total} ${CURRENCY}`,
          files: [file],
        })
        .catch(triggerDownload);
      return;
    }

    triggerDownload();
  };

  const reportDrillSales = useMemo(() => {
    if (!reportDrillItem) return [];
    const label = reportDrillItem.label;
    const matches = reportFilteredSales.filter((sale) => {
      if (reportGroupBy === "service") {
        if (sale.category !== SALON_SERVICES_CATEGORY) return false;
        const items = Array.isArray(sale.items) ? sale.items : [];
        return items.some((it) => (it.name || "Без названия") === label);
      }
      if (reportGroupBy === "category") return sale.category === label;
      if (label === "Салон зп") return sale.category === SALON_PAYROLL_CATEGORY;
      if (label === "Без клиента")
        return sale.category !== SALON_PAYROLL_CATEGORY && !sale.clientName;
      return sale.clientName === label;
    });
    if (reportDrillSort === "amount") {
      return [...matches].sort(
        (a, b) => getReportSaleAmount(b) - getReportSaleAmount(a),
      );
    }
    return sortSalesByDateTimeDesc(matches);
  }, [reportDrillItem, reportFilteredSales, reportGroupBy, reportDrillSort]);

  const statsPeriodLabel = useMemo(
    () => getPeriodRangeLabel(statsPeriod, customRange, statsDay),
    [statsPeriod, customRange, statsDay],
  );

  const statsBreakdownSales = useMemo(() => {
    const getMetricValue = (sale) =>
      statsBreakdownType === "turnover"
        ? getSaleTurnover(sale)
        : getSaleAnalyticsIncome(sale);

    return sortSalesByDateTimeDesc(
      statsFilteredSales.filter((sale) => getMetricValue(sale) > 0),
    );
  }, [statsFilteredSales, statsBreakdownType]);

  const statsCalendarMarkedDates = useMemo(() => {
    const map = new Map();
    sales.forEach((sale) => {
      if (sale.isDeferred) return;
      if (!selectedCategories.includes(sale.category)) return;
      if (statsClient !== "all" && sale.clientName !== statsClient) return;
      if (!sale.date) return;
      if (!MARKED_CATEGORIES.includes(sale.category)) return;
      if (!map.has(sale.date)) map.set(sale.date, new Set());
      map.get(sale.date).add(sale.category);
    });
    return map;
  }, [sales, selectedCategories, statsClient]);

  const saleDetails = useMemo(
    () => sales.find((sale) => sale.id === saleDetailsId) || null,
    [sales, saleDetailsId],
  );

  const calendarMarkedDates = useMemo(() => {
    const map = new Map();
    sales.forEach((sale) => {
      if (!sale.date) return;
      if (!MARKED_CATEGORIES.includes(sale.category)) return;
      if (!map.has(sale.date)) map.set(sale.date, new Set());
      map.get(sale.date).add(sale.category);
    });
    return map;
  }, [sales]);

  const calendarScreenSales = useMemo(() => {
    const data = calendarScreenSelectedDate
      ? sales.filter((sale) => sale.date === calendarScreenSelectedDate)
      : sales;

    return sortSalesByDateTimeDesc(data);
  }, [sales, calendarScreenSelectedDate]);

  const resetSaleForm = () => {
    setNewSale(getInitialSaleState());
    setSelectedSale(null);
    setManualService({
      name: "",
      price: "",
      income: "",
      active: false,
    });
    setProcSearch("");
    setShowClientSuggestions(false);
  };

  const resetClientForm = () => {
    setEditingClient(null);
    setNewClientName("");
    setNewClientRegistrationDate(getToday());
    setNewClientNotes("");
  };

  const toggleCategory = (category) => {
    setSelectedCategories((prev) =>
      prev.includes(category)
        ? prev.filter((item) => item !== category)
        : [...prev, category],
    );
  };

  const handleNextFocus = (event, nextRef) => {
    if (event.key !== "Enter") return;
    event.preventDefault();
    event.stopPropagation();

    if (nextRef?.current) {
      nextRef.current.focus();
    } else {
      event.currentTarget.blur();
    }
  };

  const isSaleFormValid = () => {
    const isPayrollSale = newSale.category === SALON_PAYROLL_CATEGORY;
    return isPayrollSale || Boolean(newSale.clientName?.trim());
  };

  const requestSaveSale = () => {
    if (!isSaleFormValid()) return;
    if (selectedSale) {
      setConfirmData({
        isOpen: true,
        message: "Сохранить изменения чека?",
        variant: "save",
        onConfirm: saveSale,
      });
    } else {
      saveSale();
    }
  };

  const handleSaleEnterKey = (event) => {
    if (event.key !== "Enter") return;
    event.preventDefault();
    event.stopPropagation();
    event.currentTarget.blur();
    requestSaveSale();
  };

  const handleSelectClient = (name) => {
    setNewSale((prev) => ({ ...prev, clientName: name }));
    setShowClientSuggestions(false);

    requestAnimationFrame(() => {
      saleClientRef.current?.blur();
    });
  };

  const handleClientNameChange = (e) => {
    const value = e.target.value;
    setNewSale((prev) => ({ ...prev, clientName: value }));
    setShowClientSuggestions(true);
  };

  const openNewClientModal = () => {
    resetClientForm();
    setIsClientModalOpen(true);
  };

  const openEditClientModal = (client) => {
    setEditingClient(client);
    setNewClientName(client.name || "");
    setNewClientRegistrationDate(client.registeredAt || getToday());
    setNewClientNotes(client.notes || "");
    setIsClientModalOpen(true);
  };

  const openClientHistory = (client) => {
    setSelectedClient(client);
    setIsClientHistoryOpen(true);
  };

  const openSaleDetails = (sale) => {
    setSaleDetailsId(sale.id);
  };

  const openStatsBreakdown = (type) => {
    setStatsBreakdownType(type);
    setIsStatsBreakdownOpen(true);
  };

  const handleSelectStatsClient = (name) => {
    setStatsClient(name);
    setStatsClientSearch(name === "all" ? "" : name);
    setShowStatsClientSuggestions(false);
  };

  const handleSelectPayrollType = (type) => {
    setNewSale((prev) => ({
      ...prev,
      payrollType: type,
      clientName: "",
      items: [],
    }));
    setShowClientSuggestions(false);
    setProcSearch("");
  };

  const openEditSale = (sale) => {
    setSaleDetailsId(null);
    setSelectedSale(sale);
    setNewSale({
      ...getInitialSaleState(),
      ...sale,
      items: Array.isArray(sale.items)
        ? sale.items.map((item) => ({ ...item }))
        : [],
      notes: sale.notes || "",
      isDeferred: Boolean(sale.isDeferred),
    });
    setIsModalOpen(true);
  };

  const repeatSale = (sale) => {
    setSaleDetailsId(null);
    setSelectedSale(null);
    setNewSale({
      ...getInitialSaleState(),
      ...sale,
      id: undefined,
      date: getToday(),
      time: getCurrentTime(),
      isDeferred: false,
      notes: sale.notes || "",
      items: Array.isArray(sale.items)
        ? sale.items.map((item) => ({ ...item }))
        : [],
    });
    setIsModalOpen(true);
  };

  const requestDeleteSale = (id) => {
    setConfirmData({
      isOpen: true,
      message: "Удалить чек?",
      onConfirm: () => {
        setSales((prev) => prev.filter((sale) => sale.id !== id));
        setSaleDetailsId((current) => (current === id ? null : current));
      },
    });
  };

  const conductSale = (sale) => {
    setSales((prev) =>
      prev.map((item) =>
        item.id === sale.id
          ? {
              ...item,
              isDeferred: false,
            }
          : item,
      ),
    );
    setSaleDetailsId(null);
  };

  const openCalendarScreen = () => {
    setCalendarScreenMonth(parseDateKey(getToday()) || new Date());
    setCalendarScreenSelectedDate(null);
    setIsCalendarScreenOpen(true);
  };

  const handleDashboardNav = () => {
    goToTab("dashboard");
  };

  const SWIPE_TABS = ["dashboard", "clients", "procedures", "stats"];
  const swipeStartRef = useRef(null);
  const [tabDirection, setTabDirection] = useState(null);

  const goToTab = (next, direction = null) => {
    lastBackAtRef.current = 0;
    setBackHint(false);
    window.clearTimeout(backHintTimerRef.current);
    if (next === "stats") {
      setIsCalendarScreenOpen(false);
      setTabDirection(direction);
      setActiveTab("stats");
      setIsStatsOpen(true);
      return;
    }
    setIsCalendarScreenOpen(false);
    setIsStatsOpen(false);
    setTabDirection(direction);
    setActiveTab(next);
  };

  const handleMainTouchStart = (e) => {
    if (e.touches.length !== 1) {
      swipeStartRef.current = null;
      return;
    }
    const t = e.touches[0];
    swipeStartRef.current = { x: t.clientX, y: t.clientY, time: Date.now() };
  };

  const handleMainTouchEnd = (e) => {
    const start = swipeStartRef.current;
    swipeStartRef.current = null;
    if (!start) return;
    const t = e.changedTouches[0];
    if (!t) return;
    const dx = t.clientX - start.x;
    const dy = t.clientY - start.y;
    const dt = Date.now() - start.time;
    if (dt > 700) return;
    if (Math.abs(dx) < 60) return;
    if (Math.abs(dy) > Math.abs(dx) * 0.7) return;
    const tabKey = SWIPE_TABS.includes(activeTab) ? activeTab : "dashboard";
    const idx = SWIPE_TABS.indexOf(tabKey);
    if (idx === -1) return;
    let nextIdx = idx;
    if (dx < 0) nextIdx = Math.min(SWIPE_TABS.length - 1, idx + 1);
    else nextIdx = Math.max(0, idx - 1);
    if (nextIdx === idx) return;
    goToTab(SWIPE_TABS[nextIdx], dx < 0 ? "left" : "right");
  };

  const handleClientsNav = () => {
    goToTab("clients");
  };

  const handleProceduresNav = () => {
    goToTab("procedures");
  };

  const handleStatsNav = () => {
    goToTab("stats");
  };

  const handleStatsClose = () => {
    setIsStatsOpen(false);
    if (activeTab === "stats") {
      setActiveTab("dashboard");
    }
  };

  const handlePrimaryAction = () => {
    setIsCalendarScreenOpen(false);

    if (activeTab === "dashboard") openNewSaleModal();
    else if (activeTab === "procedures") openNewProcedureModal();
    else if (activeTab === "clients") openNewClientModal();
    else openNewSaleModal();
  };

  const handleSaveClient = () => {
    const name = newClientName.trim();
    const registeredAt = newClientRegistrationDate || getToday();

    if (!name) return;

    const duplicate = clients.some(
      (client) =>
        client.id !== editingClient?.id &&
        client.name.toLowerCase() === name.toLowerCase(),
    );

    if (duplicate) {
      alert("Клиент с таким именем уже есть.");
      return;
    }

    const notes = newClientNotes.trim();

    if (editingClient) {
      const oldName = editingClient.name;
      const updatedClient = { ...editingClient, name, registeredAt, notes };

      setClients((prev) =>
        prev.map((client) =>
          client.id === editingClient.id ? updatedClient : client,
        ),
      );

      if (oldName !== name) {
        setSales((prev) =>
          prev.map((sale) =>
            sale.clientName === oldName ? { ...sale, clientName: name } : sale,
          ),
        );
      }

      if (selectedClient?.id === editingClient.id) {
        setSelectedClient(updatedClient);
      }
    } else {
      setClients((prev) => [
        ...prev,
        { id: Date.now(), name, registeredAt, notes },
      ]);
    }

    setIsClientModalOpen(false);
    resetClientForm();
  };

  const saveSale = () => {
    const isPayrollSale = newSale.category === SALON_PAYROLL_CATEGORY;
    const isSalonServicesSale = newSale.category === SALON_SERVICES_CATEGORY;
    const clientName = isPayrollSale ? "" : newSale.clientName?.trim();

    if (!isPayrollSale && !clientName) return;

    if (
      clientName &&
      !clients.some(
        (client) => client.name.toLowerCase() === clientName.toLowerCase(),
      )
    ) {
      setClients((prev) => [
        ...prev,
        {
          id: Date.now(),
          name: clientName,
          registeredAt: newSale.date || getToday(),
        },
      ]);
    }

    const saleData = {
      clientName,
      date: newSale.date || getToday(),
      time: newSale.time || getCurrentTime(),
      category: newSale.category,
      id: selectedSale?.id || Date.now(),
      items: isSalonServicesSale
        ? (newSale.items || []).map((item) => ({ ...item }))
        : [],
      manualIncome:
        isSalonServicesSale || isPayrollSale
          ? ""
          : Number(newSale.manualIncome || 0),
      tips:
        isSalonServicesSale || isPayrollSale ? Number(newSale.tips || 0) : 0,
      notes: newSale.notes?.trim() || "",
      isDeferred: Boolean(newSale.isDeferred),
      payrollType: isPayrollSale
        ? newSale.payrollType || PAYROLL_TYPES[0].id
        : "",
      salonExtraType: "tips",
    };

    setSales((prev) =>
      selectedSale
        ? prev.map((sale) => (sale.id === selectedSale.id ? saleData : sale))
        : [saleData, ...prev],
    );

    setIsModalOpen(false);
    setSaleDetailsId(null);
    resetSaleForm();
  };

  const handleAddManualService = () => {
    const name = manualService.name.trim();
    if (!name || !manualService.price) return;

    if (
      !procedures.some((proc) => proc.name.toLowerCase() === name.toLowerCase())
    ) {
      const today = getToday();
      setProcedures((prev) => [
        ...prev,
        {
          id: Date.now(),
          name,
          price: Number(manualService.price),
          income: Number(manualService.income || manualService.price),
          createdAt: today,
          updatedAt: today,
        },
      ]);
    }

    const item = {
      id: `manual-${Date.now()}`,
      instanceId: Date.now() + Math.random(),
      name,
      price: Number(manualService.price),
      income: Number(manualService.income || manualService.price),
      actualPrice: "",
    };

    setNewSale((prev) => ({
      ...prev,
      items: [...(prev.items || []), item],
    }));

    setManualService({
      name: "",
      price: "",
      income: "",
      active: false,
    });
  };

  const updateItemActualPrice = (instanceId, value) => {
    setNewSale((prev) => ({
      ...prev,
      items: prev.items.map((item) =>
        item.instanceId === instanceId ? { ...item, actualPrice: value } : item,
      ),
    }));
  };

  const handleExport = async () => {
    const data = JSON.stringify({ sales, procedures, clients }, null, 2);
    const fileName = getExportFileName();
    const blob = new Blob([data], { type: "application/json;charset=utf-8" });

    try {
      const isCapacitorNative =
        typeof window !== "undefined" &&
        (window as any).Capacitor?.isNativePlatform?.();

      if (isCapacitorNative) {
        try {
          const fsModule = "@capacitor/filesystem";
          const shareModule = "@capacitor/share";
          const [{ Filesystem, Directory, Encoding }, shareLib] =
            await Promise.all([
              import(/* @vite-ignore */ fsModule),
              import(/* @vite-ignore */ shareModule).catch(() => null),
            ]);

          const result = await Filesystem.writeFile({
            path: fileName,
            data,
            directory: Directory.Documents,
            encoding: Encoding.UTF8,
            recursive: true,
          });

          let savedPath = result?.uri || fileName;
          if (shareLib?.Share && result?.uri) {
            try {
              await shareLib.Share.share({
                title: "KAS-Бухгалтерия — резервная копия",
                text: `Файл: ${fileName}`,
                url: result.uri,
                dialogTitle: "Сохранить резервную копию",
              });
            } catch (shareErr: any) {
              if (shareErr?.message && /cancel/i.test(shareErr.message)) {
                // user cancelled the share sheet — file is still saved
              } else {
                console.warn("Share fallback:", shareErr);
              }
            }
          }

          setConfirmData({
            isOpen: true,
            variant: "info",
            title: "Файл сохранён",
            message: `Резервная копия записана в Документы:\n${savedPath}`,
          });
          return;
        } catch (capError) {
          console.error("Capacitor export error:", capError);
          setConfirmData({
            isOpen: true,
            variant: "error",
            title: "Не удалось сохранить",
            message:
              (capError as any)?.message ||
              "Не получилось записать файл в память телефона.",
          });
          return;
        }
      }

      if (typeof window.showSaveFilePicker === "function") {
        try {
          const handle = await window.showSaveFilePicker({
            suggestedName: fileName,
            types: [
              {
                description: "Резервная копия KAS",
                accept: { "application/json": [".json"] },
              },
            ],
          });
          const writable = await handle.createWritable();
          await writable.write(blob);
          await writable.close();
          return;
        } catch (pickerError) {
          if (pickerError?.name === "AbortError") return;
          console.warn("Save picker fallback:", pickerError);
        }
      }

      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = fileName;
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);
      URL.revokeObjectURL(url);
    } catch (error) {
      console.error("Export error:", error);
      setConfirmData({
        isOpen: true,
        variant: "error",
        title: "Не удалось сохранить",
        message: error?.message || "Неизвестная ошибка при выгрузке.",
      });
    }
  };

  const handleImport = async (event) => {
    const showError = (msg) =>
      setConfirmData({
        isOpen: true,
        variant: "error",
        title: "Не удалось загрузить",
        message: msg,
      });

    try {
      const file = event?.target?.files?.[0];
      if (!file) return;

      if (file.size === 0) {
        showError("Выбранный файл пустой.");
        event.target.value = "";
        return;
      }

      const reader = new FileReader();
      reader.onerror = () => {
        showError("Не удалось прочитать файл. Попробуй ещё раз.");
      };
      reader.onload = (loadEvent) => {
        try {
          const raw = loadEvent.target?.result;
          if (!raw || typeof raw !== "string") {
            showError("Файл повреждён или пуст.");
            return;
          }
          let data;
          try {
            data = JSON.parse(raw);
          } catch {
            showError(
              "Файл не является резервной копией KAS-Бухгалтерии. Выбери JSON-файл, созданный через «Выгрузка данных».",
            );
            return;
          }
          if (
            !data ||
            typeof data !== "object" ||
            (!Array.isArray(data.sales) &&
              !Array.isArray(data.clients) &&
              !Array.isArray(data.procedures))
          ) {
            showError("Файл не похож на резервную копию приложения.");
            return;
          }
          const importedSales = normalizeSales(
            Array.isArray(data.sales) ? data.sales : [],
          );
          const importedProcedures = normalizeProcedures(
            Array.isArray(data.procedures) ? data.procedures : [],
          );
          const importedClients = Array.isArray(data.clients)
            ? data.clients
            : [];

          setSales(importedSales);
          setProcedures(importedProcedures);
          setClients(normalizeClients(importedClients, importedSales));

          setConfirmData({
            isOpen: true,
            variant: "info",
            title: "Готово",
            message: `Данные загружены.\nЧеки: ${importedSales.length}\nКлиенты: ${importedClients.length}\nУслуги: ${importedProcedures.length}`,
          });
        } catch (error) {
          console.error("Import error:", error);
          showError(error?.message || "Не удалось обработать файл.");
        }
      };

      reader.readAsText(file);
      event.target.value = "";
    } catch (error) {
      console.error("Import error:", error);
      showError(error?.message || "Неизвестная ошибка.");
    }
  };

  const handleSaveProcedure = () => {
    const name = (
      editingProc ? editingProc.name : newSale.tempProcName
    )?.trim();
    const price = editingProc ? editingProc.price : newSale.tempProcPrice;
    const income = editingProc ? editingProc.income : newSale.tempProcIncome;

    if (!name) return;

    const today = getToday();
    const isEdit = !!editingProc;

    const commit = () => {
      const procData = {
        id: editingProc?.id || Date.now(),
        name,
        price: Number(price || 0),
        income: Number(income || 0),
        createdAt: editingProc?.createdAt || today,
        updatedAt: today,
      };

      setProcedures((prev) =>
        isEdit
          ? prev.map((proc) => (proc.id === editingProc.id ? procData : proc))
          : [...prev, procData],
      );

      setEditingProc(null);
      setIsProcModalOpen(false);
      setNewSale((prev) => ({
        ...prev,
        tempProcName: "",
        tempProcPrice: "",
        tempProcIncome: "",
      }));
    };

    if (isEdit) {
      setConfirmData({
        isOpen: true,
        message: `Сохранить изменения услуги "${name}"?`,
        variant: "save",
        onConfirm: commit,
      });
    } else {
      commit();
    }
  };

  const openNewSaleModal = () => {
    setSaleDetailsId(null);
    resetSaleForm();
    setIsModalOpen(true);
  };

  const openNewProcedureModal = () => {
    setEditingProc(null);
    setNewSale((prev) => ({
      ...prev,
      tempProcName: "",
      tempProcPrice: "",
      tempProcIncome: "",
    }));
    setIsProcModalOpen(true);
  };

  const isPayrollSale = newSale.category === SALON_PAYROLL_CATEGORY;
  const isSalonServicesSale = newSale.category === SALON_SERVICES_CATEGORY;
  const selectedPayrollType = getPayrollType(newSale.payrollType);

  return (
    <div className="min-h-screen overflow-x-hidden bg-[#0F1115] pb-32 font-sans text-white">
      <header className="mx-auto flex w-full max-w-2xl items-center justify-between px-3 pt-5 pb-4">
        <div>
          <h1 className="text-2xl font-black italic tracking-tighter text-[#6B5BAE]">
            KAS-БУХГАЛТЕРИЯ
          </h1>
          <p className="text-[9px] font-bold uppercase tracking-[0.3em] opacity-40">
            Smart Beauty Finance
          </p>
        </div>

        <div className="flex gap-2">
          <button
            type="button"
            onClick={() =>
              setActiveTab((prev) =>
                prev === "settings" ? "dashboard" : "settings",
              )
            }
            className="rounded-2xl bg-white/5 p-3 text-gray-400 transition-all active:scale-95"
          >
            <Settings size={20} />
          </button>
        </div>
      </header>

      <main
        className="mx-auto max-w-2xl space-y-6 px-2"
        onTouchStart={handleMainTouchStart}
        onTouchEnd={handleMainTouchEnd}
      >
        <div
          key={activeTab}
          className={
            tabDirection === "left"
              ? "tab-slide-left"
              : tabDirection === "right"
                ? "tab-slide-right"
                : ""
          }
        >
          {activeTab === "dashboard" && (
            <div className="space-y-6">
              <div className="relative">
                <Search
                  className="absolute left-4 top-1/2 -translate-y-1/2 text-gray-500"
                  size={18}
                />
                <input
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  placeholder="Поиск клиента..."
                  className="w-full rounded-2xl border border-white/5 bg-[#1E222A] py-2.5 pl-11 pr-3 text-sm font-bold outline-none focus:border-[#6B5BAE]/50"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  onKeyDown={(e) => handleNextFocus(e, null)}
                  enterKeyHint="done"
                />
              </div>

              <button
                type="button"
                onClick={openCalendarScreen}
                className="flex w-full items-center justify-between rounded-[2rem] border border-[#6B5BAE]/20 bg-[#6B5BAE]/10 px-4 py-2.5 text-left transition active:scale-[0.99]"
              >
                <div>
                  <div className="text-[10px] font-black uppercase tracking-[0.25em] text-[#6B5BAE]">
                    Календарь чеков
                  </div>
                  <div className="mt-1 text-sm font-bold text-white">
                    {formatLongDate(getToday())}
                  </div>
                </div>
                <Calendar size={20} className="text-[#6B5BAE]" />
              </button>

              <div
                className="grid gap-2"
                style={{
                  gridTemplateColumns: `repeat(${CATEGORIES.length}, 1fr)`,
                }}
              >
                {CATEGORIES.map((category) => (
                  <button
                    key={category}
                    type="button"
                    onClick={() => toggleCategory(category)}
                    className={`rounded-2xl py-3 text-[10px] font-bold uppercase leading-tight transition-all ${
                      selectedCategories.includes(category)
                        ? "bg-[#6B5BAE] text-white"
                        : "bg-[#6B5BAE]/20 text-gray-400"
                    }`}
                  >
                    {category}
                  </button>
                ))}
              </div>

              <div className="pt-2">
                <div className="mb-4 flex items-center justify-between px-2">
                  <h3 className="text-xs font-bold uppercase tracking-widest opacity-50">
                    Результаты ({filteredSales.length})
                  </h3>
                  <div className="flex items-center" style={{ gap: "0.5cm" }}>
                    <button
                      type="button"
                      onClick={() => setSalesPinNotes((prev) => !prev)}
                      aria-label="С заметками — наверх"
                      title="С заметками — наверх"
                      className={`flex h-6 w-6 items-center justify-center rounded-lg transition-all active:scale-95 ${
                        salesPinNotes
                          ? "bg-amber-400/20 text-amber-300"
                          : "bg-white/5 text-gray-500"
                      }`}
                    >
                      <StickyNote size={13} strokeWidth={2.25} />
                    </button>
                    <button
                      type="button"
                      onClick={() =>
                        setSelectedCategories(
                          selectedCategories.length === CATEGORIES.length
                            ? []
                            : [...CATEGORIES],
                        )
                      }
                      className={`rounded-lg px-2.5 py-0.5 text-[9px] font-black uppercase tracking-wider transition-all ${
                        selectedCategories.length === CATEGORIES.length
                          ? "bg-[#6B5BAE]/30 text-[#A89AE0]"
                          : "bg-white/5 text-gray-500"
                      }`}
                    >
                      Все
                    </button>
                  </div>
                </div>

                <div className="space-y-3">
                  {filteredSales.length === 0 ? (
                    <div className="rounded-[3rem] bg-white/5 p-12 text-center text-xs italic opacity-30">
                      Ничего не найдено
                    </div>
                  ) : (
                    filteredSales.map((sale) => (
                      <SaleCard
                        key={sale.id}
                        sale={sale}
                        onOpen={openSaleDetails}
                      />
                    ))
                  )}
                </div>
              </div>
            </div>
          )}

          {activeTab === "clients" && (
            <div className="space-y-3">
              <div className="flex items-center justify-between gap-2 px-1">
                <h2 className="text-xl font-black uppercase">База клиентов</h2>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() =>
                      setClientSortMode((prev) =>
                        prev === "name" ? "date" : "name",
                      )
                    }
                    aria-label="Сортировка"
                    title={
                      clientSortMode === "name"
                        ? "По алфавиту"
                        : "По дате регистрации"
                    }
                    className={`flex h-9 w-9 items-center justify-center rounded-xl border transition-all active:scale-95 ${
                      clientSortMode === "date"
                        ? "border-[#6B5BAE]/40 bg-[#6B5BAE]/15 text-[#A89AE0]"
                        : "border-white/10 bg-white/5 text-gray-300"
                    }`}
                  >
                    {clientSortMode === "date" ? (
                      <CalendarClock size={16} />
                    ) : (
                      <ArrowDownAZ size={16} />
                    )}
                  </button>
                  <button
                    type="button"
                    onClick={() => setClientPinNotes((prev) => !prev)}
                    aria-label="Закрепить с заметками"
                    title="С заметками — наверх"
                    className={`flex h-9 w-9 items-center justify-center rounded-xl border transition-all active:scale-95 ${
                      clientPinNotes
                        ? "border-amber-400/40 bg-amber-400/15 text-amber-300"
                        : "border-white/10 bg-white/5 text-gray-300"
                    }`}
                  >
                    <Pin
                      size={15}
                      className={clientPinNotes ? "rotate-45" : ""}
                    />
                  </button>
                </div>
              </div>

              <div className="relative">
                <Search
                  className="absolute left-4 top-1/2 -translate-y-1/2 text-gray-500"
                  size={18}
                />
                <input
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  placeholder="Поиск клиента..."
                  className="w-full rounded-2xl border border-white/5 bg-[#1E222A] py-2.5 pl-11 pr-3 text-sm font-bold outline-none focus:border-[#6B5BAE]/50"
                  value={clientListSearch}
                  onChange={(e) => setClientListSearch(e.target.value)}
                  onKeyDown={(e) => handleNextFocus(e, null)}
                  enterKeyHint="done"
                />
              </div>

              {filteredClients.length === 0 ? (
                <div className="rounded-[3rem] bg-white/5 p-12 text-center text-xs italic opacity-30">
                  Клиенты не найдены
                </div>
              ) : (
                <div className="space-y-2">
                  {filteredClients.map((client) => {
                    const hasNote = !!client.notes?.trim();
                    return (
                      <div
                        key={client.id}
                        onClick={() => openClientHistory(client)}
                        className="relative flex items-center justify-between rounded-[2rem] border border-white/5 bg-[#1E222A] px-3.5 py-2 active:bg-white/5"
                      >
                        {hasNote && (
                          <span
                            aria-label="Есть заметка"
                            className="pointer-events-none absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 text-amber-300/15"
                          >
                            <StickyNote size={28} strokeWidth={2.25} />
                          </span>
                        )}
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center gap-1.5">
                            <div className="truncate text-lg font-bold leading-tight">
                              {client.name}
                            </div>
                            {hasNote && (
                              <StickyNote
                                size={12}
                                className="shrink-0 text-amber-300/70"
                              />
                            )}
                          </div>
                          <div className="text-[10px] font-black uppercase leading-tight tracking-widest text-gray-500">
                            Визитов:{" "}
                            {
                              sales.filter(
                                (sale) => sale.clientName === client.name,
                              ).length
                            }
                          </div>
                          <div className="mt-0.5 flex items-center gap-1 text-[10px] font-bold leading-tight text-gray-400">
                            <Calendar size={12} />
                            Дата регистрации: {formatDate(client.registeredAt)}
                          </div>
                        </div>

                        <div className="relative flex shrink-0 gap-1">
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              openEditClientModal(client);
                            }}
                            className="p-2 text-gray-400"
                          >
                            <Edit2 size={16} />
                          </button>

                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              setConfirmData({
                                isOpen: true,
                                message: `Удалить клиента "${client.name}"?`,
                                onConfirm: () => {
                                  setClients((prev) =>
                                    prev.filter(
                                      (item) => item.id !== client.id,
                                    ),
                                  );
                                  if (selectedClient?.id === client.id) {
                                    setIsClientHistoryOpen(false);
                                    setSelectedClient(null);
                                  }
                                },
                              });
                            }}
                            className="p-2 text-red-500/30"
                          >
                            <Trash2 size={16} />
                          </button>
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {activeTab === "procedures" && (
            <div className="space-y-4">
              <div className="flex items-center justify-between px-2">
                <h2 className="text-xl font-black uppercase">Прайс услуг</h2>
              </div>

              <div className="relative">
                <Search
                  className="absolute left-4 top-1/2 -translate-y-1/2 text-gray-500"
                  size={18}
                />
                <input
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  placeholder="Поиск услуги..."
                  className="w-full rounded-2xl border border-white/5 bg-[#1E222A] py-2.5 pl-11 pr-3 text-sm font-bold outline-none focus:border-[#6B5BAE]/50"
                  value={procedureListSearch}
                  onChange={(e) => setProcedureListSearch(e.target.value)}
                  onKeyDown={(e) => handleNextFocus(e, null)}
                  enterKeyHint="done"
                />
              </div>

              {filteredProcedures.length === 0 ? (
                <div className="rounded-[3rem] bg-white/5 p-12 text-center text-xs italic opacity-30">
                  Услуги не найдены
                </div>
              ) : (
                filteredProcedures.map((procedure) => {
                  const wasEdited =
                    procedure.updatedAt &&
                    procedure.updatedAt !== procedure.createdAt;
                  return (
                    <div
                      key={procedure.id}
                      className="flex items-center justify-between gap-2 rounded-[2rem] border border-white/5 bg-[#1E222A] px-3 py-2"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="truncate font-bold leading-tight">
                          {procedure.name}
                        </div>
                        <div className="text-[10px] font-bold uppercase leading-tight text-gray-500">
                          Цена: {procedure.price} {CURRENCY} | Начисление:{" "}
                          {procedure.income} {CURRENCY}
                        </div>
                        {(procedure.createdAt || procedure.updatedAt) && (
                          <div className="mt-0.5 flex items-center gap-1 text-[9px] font-bold uppercase leading-tight tracking-wider text-gray-600">
                            {wasEdited ? (
                              <Edit2 size={9} />
                            ) : (
                              <Plus size={10} />
                            )}
                            {wasEdited ? "Правка" : "Добавлено"}:{" "}
                            {formatDate(
                              procedure.updatedAt || procedure.createdAt,
                            )}
                          </div>
                        )}
                      </div>

                      <div className="flex gap-1">
                        <button
                          type="button"
                          onClick={() => {
                            setEditingProc({ ...procedure });
                            setIsProcModalOpen(true);
                          }}
                          className="p-2 text-gray-400"
                        >
                          <Edit2 size={16} />
                        </button>

                        <button
                          type="button"
                          onClick={() =>
                            setConfirmData({
                              isOpen: true,
                              message: `Удалить "${procedure.name}"?`,
                              onConfirm: () =>
                                setProcedures((prev) =>
                                  prev.filter(
                                    (item) => item.id !== procedure.id,
                                  ),
                                ),
                            })
                          }
                          className="p-2 text-red-500/30"
                        >
                          <Trash2 size={16} />
                        </button>
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          )}

          {activeTab === "settings" && (
            <div className="space-y-6">
              <h2 className="px-2 text-xl font-black uppercase">Инструменты</h2>

              <div className="space-y-4 rounded-[2.5rem] border border-white/5 bg-[#1E222A] p-6">
                <button
                  type="button"
                  onClick={handleExport}
                  className="flex w-full items-center justify-between rounded-2xl bg-white/5 p-3 font-bold transition-all active:scale-95"
                >
                  <span className="flex items-center gap-3">
                    <CloudUpload size={18} className="text-[#6B5BAE]" />
                    Выгрузка данных
                  </span>
                  <ArrowRight size={16} className="opacity-30" />
                </button>

                <button
                  type="button"
                  onClick={() => fileInputRef.current?.click()}
                  className="flex w-full items-center justify-between rounded-2xl bg-white/5 p-3 font-bold transition-all active:scale-95"
                >
                  <span className="flex items-center gap-3">
                    <CloudDownload size={18} className="text-emerald-500" />
                    Загрузка данных
                  </span>
                  <ArrowRight size={16} className="opacity-30" />
                </button>

                <input
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  ref={fileInputRef}
                  type="file"
                  accept=".json"
                  onChange={handleImport}
                  className="hidden"
                />

                <div className="mx-2 h-px bg-white/5" />

                <button
                  type="button"
                  onClick={() =>
                    setConfirmData({
                      isOpen: true,
                      message: "Стереть всё безвозвратно?",
                      onConfirm: () => {
                        setSales([]);
                        setClients([]);
                        setProcedures([]);
                        localStorage.clear();
                        window.location.reload();
                      },
                    })
                  }
                  className="flex w-full items-center gap-3 rounded-2xl bg-red-500/10 p-3 font-bold text-red-500 transition-all active:scale-95"
                >
                  <Trash2 size={18} /> Полная очистка
                </button>

                <div className="pt-2 text-center text-[10px] font-bold uppercase tracking-[0.3em] text-white/30">
                  Версия 1.0.21
                </div>
              </div>
            </div>
          )}
        </div>
      </main>

      {!isCalendarScreenOpen && (
        <AppNav
          activeTab={activeTab}
          onDashboard={handleDashboardNav}
          onClients={handleClientsNav}
          onPrimary={handlePrimaryAction}
          onProcedures={handleProceduresNav}
          onStats={handleStatsNav}
        />
      )}

      <BottomSheet
        isOpen={isModalOpen}
        onClose={() => setIsModalOpen(false)}
        title={selectedSale ? "Правка чека" : "Новый чек"}
        layerClass="z-[150]"
      >
        <div className="space-y-5 pb-8">
          <div className="relative z-20" ref={saleClientWrapRef}>
            <input
              data-form-type="other"
              data-lpignore="true"
              data-1p-ignore="true"
              ref={saleClientRef}
              placeholder={
                isPayrollSale ? "Клиент не требуется" : "Имя клиента"
              }
              className={`w-full rounded-2xl border py-2.5 px-3 font-bold outline-none ${
                isPayrollSale
                  ? "border-white/5 bg-white/0 text-white/35"
                  : "border-white/10 bg-white/5 focus:border-[#6B5BAE]/50"
              }`}
              value={newSale.clientName || ""}
              onChange={handleClientNameChange}
              onFocus={() => !isPayrollSale && setShowClientSuggestions(true)}
              onBlur={() => setShowClientSuggestions(false)}
              onKeyDown={(e) => handleNextFocus(e, saleDateRef)}
              enterKeyHint="next"
              autoComplete="off"
              disabled={isPayrollSale}
            />

            {!isPayrollSale &&
              showClientSuggestions &&
              newSale.clientName.trim() &&
              clientSuggestions.length > 0 && (
                <div className="absolute left-0 right-0 top-[calc(100%+8px)] max-h-44 overflow-y-auto rounded-2xl border border-white/10 bg-[#15181E] shadow-2xl">
                  {clientSuggestions.slice(0, 20).map((client) => (
                    <button
                      key={client.id}
                      type="button"
                      onMouseDown={(e) => e.preventDefault()}
                      onClick={() => handleSelectClient(client.name)}
                      className="flex w-full items-center border-b border-white/5 px-4 py-3 text-left text-sm font-bold text-white last:border-0 active:bg-white/5"
                    >
                      {client.name}
                    </button>
                  ))}
                </div>
              )}
          </div>

          <div className="grid grid-cols-2 gap-3">
            <button
              ref={saleDateRef}
              type="button"
              onClick={() => setIsDatePickerOpen(true)}
              className="rounded-2xl border border-white/10 bg-white/5 py-2.5 px-3 text-left text-sm font-bold outline-none"
            >
              {newSale.date ? formatHeaderDate(newSale.date) : "Выберите дату"}
            </button>
            <button
              ref={saleTimeRef}
              type="button"
              onClick={() => setIsTimePickerOpen(true)}
              className="rounded-2xl border border-white/10 bg-white/5 py-2.5 px-3 text-left text-sm font-bold outline-none"
            >
              {newSale.time || "--:--"}
            </button>
          </div>

          <div className="flex items-center justify-between rounded-2xl border border-white/10 bg-white/5 px-3 py-2">
            <div>
              <div className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                Отсроченный платёж
              </div>
              <div className="mt-1 text-[11px] font-bold text-white/60">
                Включить подтверждение оплаты
              </div>
            </div>

            <button
              type="button"
              onClick={() =>
                setNewSale((prev) => ({
                  ...prev,
                  isDeferred: !prev.isDeferred,
                }))
              }
              className={`relative h-5 w-9 rounded-full transition ${
                newSale.isDeferred ? "bg-sky-400" : "bg-white/10"
              }`}
            >
              <span
                className={`absolute top-0.5 h-4 w-4 rounded-full bg-white transition ${
                  newSale.isDeferred ? "left-[18px]" : "left-0.5"
                }`}
              />
            </button>
          </div>

          <div
            className="grid gap-2"
            style={{ gridTemplateColumns: `repeat(${CATEGORIES.length}, 1fr)` }}
          >
            {CATEGORIES.map((category) => (
              <button
                key={category}
                type="button"
                onClick={() => {
                  setNewSale((prev) => {
                    const nextIsServices = category === SALON_SERVICES_CATEGORY;
                    const nextIsPayroll = category === SALON_PAYROLL_CATEGORY;

                    return {
                      ...prev,
                      category,
                      clientName: nextIsPayroll ? "" : prev.clientName,
                      items: nextIsServices ? prev.items : [],
                      tips: nextIsServices || nextIsPayroll ? prev.tips : "",
                      manualIncome:
                        nextIsServices || nextIsPayroll
                          ? ""
                          : prev.manualIncome,
                      payrollType: prev.payrollType || PAYROLL_TYPES[0].id,
                    };
                  });
                  if (category === SALON_PAYROLL_CATEGORY) {
                    setShowClientSuggestions(false);
                    setProcSearch("");
                  }
                }}
                className={`rounded-2xl py-3 text-[10px] font-bold uppercase leading-tight transition-all ${
                  newSale.category === category
                    ? "bg-[#6B5BAE] text-white"
                    : "bg-[#6B5BAE]/20 text-gray-400"
                }`}
              >
                {category}
              </button>
            ))}
          </div>

          {isSalonServicesSale ? (
            <div className="space-y-4">
              <div className="rounded-2xl border border-dashed border-white/10 bg-white/5 p-4">
                <div className="mb-3 flex items-center justify-between">
                  <p className="text-[10px] font-black uppercase tracking-widest text-gray-500">
                    Выбор услуг
                  </p>

                  <button
                    type="button"
                    onClick={() =>
                      setManualService((prev) => ({
                        ...prev,
                        active: !prev.active,
                      }))
                    }
                    className="flex items-center gap-1 text-[10px] font-black uppercase text-[#6B5BAE]"
                  >
                    {manualService.active ? "Отмена" : "Своя услуга"}
                  </button>
                </div>

                {manualService.active ? (
                  <div className="space-y-3 rounded-xl border border-[#6B5BAE]/20 bg-[#6B5BAE]/5 p-3">
                    <input
                      data-form-type="other"
                      data-lpignore="true"
                      data-1p-ignore="true"
                      autoComplete="off"
                      autoCorrect="off"
                      autoCapitalize="off"
                      spellCheck={false}
                      ref={manualNameRef}
                      placeholder="Название"
                      className="w-full rounded-lg border border-white/10 bg-white/5 px-3 py-2 text-xs outline-none"
                      value={manualService.name}
                      onChange={(e) =>
                        setManualService((prev) => ({
                          ...prev,
                          name: e.target.value,
                        }))
                      }
                      onKeyDown={(e) => handleNextFocus(e, manualPriceRef)}
                      enterKeyHint="next"
                    />

                    <div className="grid grid-cols-2 gap-2">
                      <input
                        data-form-type="other"
                        data-lpignore="true"
                        data-1p-ignore="true"
                        autoComplete="off"
                        autoCorrect="off"
                        autoCapitalize="off"
                        spellCheck={false}
                        ref={manualPriceRef}
                        type="number"
                        inputMode="decimal"
                        placeholder="Цена"
                        className="w-full rounded-lg border border-white/10 bg-white/5 px-3 py-2 text-xs outline-none"
                        value={manualService.price}
                        onChange={(e) =>
                          setManualService((prev) => ({
                            ...prev,
                            price: e.target.value,
                          }))
                        }
                        onKeyDown={(e) => handleNextFocus(e, manualIncomeRef)}
                        enterKeyHint="next"
                      />

                      <input
                        data-form-type="other"
                        data-lpignore="true"
                        data-1p-ignore="true"
                        autoComplete="off"
                        autoCorrect="off"
                        autoCapitalize="off"
                        spellCheck={false}
                        ref={manualIncomeRef}
                        type="number"
                        inputMode="decimal"
                        placeholder="Начисление"
                        className="w-full rounded-lg border border-[#6B5BAE]/20 bg-white/5 px-3 py-2 text-xs outline-none"
                        value={manualService.income}
                        onChange={(e) =>
                          setManualService((prev) => ({
                            ...prev,
                            income: e.target.value,
                          }))
                        }
                        onKeyDown={(e) => {
                          if (e.key === "Enter") {
                            e.preventDefault();
                            handleAddManualService();
                            manualIncomeRef.current?.blur();
                          }
                        }}
                        enterKeyHint="done"
                      />
                    </div>

                    <button
                      type="button"
                      onClick={handleAddManualService}
                      className="w-full rounded-lg bg-[#6B5BAE] py-2 text-[10px] font-black uppercase text-white active:scale-95"
                    >
                      Добавить
                    </button>
                  </div>
                ) : (
                  <>
                    <input
                      data-form-type="other"
                      data-lpignore="true"
                      data-1p-ignore="true"
                      autoComplete="off"
                      autoCorrect="off"
                      autoCapitalize="off"
                      spellCheck={false}
                      placeholder="Поиск в прайсе..."
                      className="mb-3 w-full rounded-lg border border-white/10 bg-white/5 px-3 py-2 text-xs outline-none"
                      value={procSearch}
                      onChange={(e) => setProcSearch(e.target.value)}
                      onKeyDown={(e) => handleNextFocus(e, null)}
                      enterKeyHint="done"
                    />

                    <div
                      className="flex flex-wrap gap-2 overflow-hidden"
                      style={{ maxHeight: "76px" }}
                    >
                      {[...procedures]
                        .sort((a, b) => {
                          const ai = recentProcIds.indexOf(a.id);
                          const bi = recentProcIds.indexOf(b.id);
                          if (ai === -1 && bi === -1) return 0;
                          if (ai === -1) return 1;
                          if (bi === -1) return -1;
                          return ai - bi;
                        })
                        .filter((procedure) =>
                          procedure.name
                            .toLowerCase()
                            .includes(procSearch.toLowerCase()),
                        )
                        .map((procedure) => (
                          <button
                            key={procedure.id}
                            type="button"
                            onClick={() => {
                              setNewSale((prev) => ({
                                ...prev,
                                items: [
                                  ...prev.items,
                                  {
                                    ...procedure,
                                    instanceId: Date.now() + Math.random(),
                                    actualPrice: "",
                                  },
                                ],
                              }));
                              setProcSearch("");
                              setRecentProcIds((prev) => [
                                procedure.id,
                                ...prev.filter((id) => id !== procedure.id),
                              ]);
                            }}
                            className="rounded-xl bg-white/10 px-3 py-2 text-[10px] font-bold active:scale-95"
                          >
                            {procedure.name}
                          </button>
                        ))}
                    </div>
                  </>
                )}
              </div>

              <div className="space-y-3">
                {(newSale.items || []).map((item, idx) => (
                  <div
                    key={item.instanceId || idx}
                    className="space-y-3 rounded-2xl border border-white/10 bg-white/5 p-4"
                  >
                    <div className="flex items-center justify-between">
                      <span className="text-sm font-black uppercase tracking-tight text-[#6B5BAE]">
                        {item.name}
                      </span>

                      <button
                        type="button"
                        onClick={() =>
                          setNewSale((prev) => ({
                            ...prev,
                            items: prev.items.filter(
                              (_, itemIdx) => itemIdx !== idx,
                            ),
                          }))
                        }
                        className="p-1 text-red-500/50"
                      >
                        <Trash2 size={14} />
                      </button>
                    </div>

                    <div className="grid grid-cols-3 gap-2">
                      <div className="rounded-xl border border-white/5 bg-black/20 p-2">
                        <p className="mb-1 text-[7px] font-bold uppercase text-gray-500">
                          База
                        </p>
                        <p className="font-mono text-xs font-bold">
                          {item.price}
                        </p>
                      </div>

                      <div className="rounded-xl border border-[#6B5BAE]/20 bg-black/20 p-2">
                        <p className="mb-1 text-[7px] font-bold uppercase text-[#6B5BAE]">
                          Начисление
                        </p>
                        <p className="font-mono text-xs font-bold">
                          {item.income}
                        </p>
                      </div>

                      <div className="rounded-xl border border-[#6B5BAE]/30 bg-[#6B5BAE]/10 p-2">
                        <p className="mb-1 text-[7px] font-bold uppercase text-white">
                          Фактическая
                        </p>
                        <input
                          data-form-type="other"
                          data-lpignore="true"
                          data-1p-ignore="true"
                          autoComplete="off"
                          autoCorrect="off"
                          autoCapitalize="off"
                          spellCheck={false}
                          type="number"
                          inputMode="decimal"
                          placeholder="---"
                          className="w-full bg-transparent font-mono text-xs font-bold text-white outline-none placeholder:text-white/20"
                          value={item.actualPrice || ""}
                          onChange={(e) =>
                            updateItemActualPrice(
                              item.instanceId,
                              e.target.value,
                            )
                          }
                          onKeyDown={(e) => handleNextFocus(e, null)}
                          enterKeyHint="done"
                        />
                      </div>
                    </div>
                  </div>
                ))}
              </div>

              <div className="space-y-3">
                <div className="flex items-center justify-between gap-3 rounded-2xl border border-emerald-500/20 bg-emerald-500/10 px-4 py-1.5">
                  <p className="text-[10px] font-black uppercase tracking-widest text-emerald-500">
                    Чаевые
                  </p>
                  <input
                    data-form-type="other"
                    data-lpignore="true"
                    data-1p-ignore="true"
                    autoComplete="off"
                    autoCorrect="off"
                    autoCapitalize="off"
                    spellCheck={false}
                    type="number"
                    inputMode="decimal"
                    placeholder="0"
                    className="min-w-0 flex-1 bg-transparent text-right text-lg font-black text-emerald-400 outline-none placeholder:text-emerald-400/30"
                    style={{
                      width: `${Math.max(4, String(newSale.tips || "").length + 2)}ch`,
                    }}
                    value={newSale.tips || ""}
                    onChange={(e) =>
                      setNewSale((prev) => ({
                        ...prev,
                        tips: e.target.value,
                      }))
                    }
                    onKeyDown={handleSaleEnterKey}
                    enterKeyHint={selectedSale ? "done" : "send"}
                  />
                </div>

                <div className="relative rounded-[2rem] border border-white/10 bg-white/5 p-3">
                  <p className="-mb-0.5 text-[10px] font-black uppercase tracking-widest text-gray-500">
                    Заметки
                  </p>
                  {(newSale.notes || "").length > 0 && (
                    <button
                      type="button"
                      onClick={() =>
                        setNewSale((prev) => ({ ...prev, notes: "" }))
                      }
                      className="absolute right-2 top-2 z-10 rounded-full bg-white/10 p-0.5 text-white/50 hover:bg-white/20 hover:text-white"
                      tabIndex={-1}
                      aria-label="Очистить заметку"
                    >
                      <X size={12} />
                    </button>
                  )}
                  <textarea
                    data-form-type="other"
                    data-lpignore="true"
                    data-1p-ignore="true"
                    autoComplete="off"
                    autoCorrect="off"
                    autoCapitalize="off"
                    spellCheck={false}
                    rows={2}
                    placeholder="Комментарий к чеку"
                    className="min-h-[44px] w-full resize-none bg-transparent text-sm font-bold outline-none placeholder:text-white/20"
                    value={newSale.notes || ""}
                    onChange={(e) =>
                      setNewSale((prev) => ({
                        ...prev,
                        notes: e.target.value,
                      }))
                    }
                    tabIndex={-1}
                  />
                </div>
              </div>
            </div>
          ) : isPayrollSale ? (
            <div className="space-y-4">
              <div className="rounded-[2rem] border border-sky-400/20 bg-sky-500/10 px-4 py-2.5">
                <p className="mb-1.5 text-[10px] font-black uppercase leading-tight tracking-widest text-sky-300">
                  Подкатегория
                </p>
                <div className="grid grid-cols-2 gap-1.5">
                  {PAYROLL_TYPES.map((type) => (
                    <button
                      key={type.id}
                      type="button"
                      onClick={() => handleSelectPayrollType(type.id)}
                      className={`rounded-2xl px-3 py-2 text-[10px] font-black uppercase leading-tight tracking-widest transition active:scale-95 ${
                        newSale.payrollType === type.id
                          ? "bg-sky-400 text-[#0F1115]"
                          : "bg-white/5 text-sky-100/70"
                      }`}
                    >
                      {type.label}
                    </button>
                  ))}
                </div>
              </div>

              <div className="rounded-[2rem] border border-sky-400/20 bg-sky-500/10 px-4 py-2.5">
                <div className="flex items-center justify-between gap-3">
                  <p className="text-[10px] font-black uppercase tracking-widest text-sky-300">
                    {selectedPayrollType.label} ({CURRENCY})
                  </p>
                  <input
                    data-form-type="other"
                    data-lpignore="true"
                    data-1p-ignore="true"
                    autoComplete="off"
                    autoCorrect="off"
                    autoCapitalize="off"
                    spellCheck={false}
                    type="number"
                    inputMode="decimal"
                    className="min-w-0 flex-1 bg-transparent text-right font-black text-sky-100 outline-none placeholder:text-sky-100/20"
                    style={{
                      fontSize: `clamp(1.1rem, ${Math.max(1.5, 3.5 - String(newSale.tips || "").length * 0.22)}rem, 2.5rem)`,
                    }}
                    value={newSale.tips || ""}
                    onChange={(e) =>
                      setNewSale((prev) => ({
                        ...prev,
                        tips: e.target.value,
                      }))
                    }
                    onKeyDown={handleSaleEnterKey}
                    enterKeyHint={selectedSale ? "done" : "send"}
                  />
                </div>
              </div>

              <div className="relative rounded-[2rem] border border-white/10 bg-white/5 p-3">
                <p className="-mb-0.5 text-[10px] font-black uppercase tracking-widest text-gray-500">
                  Заметки
                </p>
                {(newSale.notes || "").length > 0 && (
                  <button
                    type="button"
                    onClick={() =>
                      setNewSale((prev) => ({ ...prev, notes: "" }))
                    }
                    className="absolute right-2 top-2 z-10 rounded-full bg-white/10 p-0.5 text-white/50 hover:bg-white/20 hover:text-white"
                    tabIndex={-1}
                    aria-label="Очистить заметку"
                  >
                    <X size={12} />
                  </button>
                )}
                <textarea
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  rows={2}
                  placeholder="Комментарий к чеку"
                  className="min-h-[44px] w-full resize-none bg-transparent text-sm font-bold outline-none placeholder:text-white/20"
                  value={newSale.notes || ""}
                  onChange={(e) =>
                    setNewSale((prev) => ({
                      ...prev,
                      notes: e.target.value,
                    }))
                  }
                  tabIndex={-1}
                />
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              <div className="rounded-[3rem] border border-emerald-500/20 bg-emerald-500/10 px-5 py-2 text-center">
                <p className="mb-0.5 text-xs font-bold uppercase leading-tight text-emerald-500">
                  Доход ({CURRENCY})
                </p>

                <input
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  ref={manualSaleIncomeRef}
                  type="number"
                  inputMode="decimal"
                  className="w-full bg-transparent text-center text-5xl font-black leading-tight outline-none"
                  value={newSale.manualIncome || ""}
                  onChange={(e) =>
                    setNewSale((prev) => ({
                      ...prev,
                      manualIncome: e.target.value,
                    }))
                  }
                  onKeyDown={handleSaleEnterKey}
                  enterKeyHint={selectedSale ? "done" : "send"}
                />
              </div>

              <div className="relative rounded-[2rem] border border-white/10 bg-white/5 p-3">
                <p className="-mb-0.5 text-[10px] font-black uppercase tracking-widest text-gray-500">
                  Заметки
                </p>
                {(newSale.notes || "").length > 0 && (
                  <button
                    type="button"
                    onClick={() =>
                      setNewSale((prev) => ({ ...prev, notes: "" }))
                    }
                    className="absolute right-2 top-2 z-10 rounded-full bg-white/10 p-0.5 text-white/50 hover:bg-white/20 hover:text-white"
                    tabIndex={-1}
                    aria-label="Очистить заметку"
                  >
                    <X size={12} />
                  </button>
                )}
                <textarea
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  rows={2}
                  placeholder="Комментарий к чеку"
                  className="min-h-[44px] w-full resize-none bg-transparent text-sm font-bold outline-none placeholder:text-white/20"
                  value={newSale.notes || ""}
                  onChange={(e) =>
                    setNewSale((prev) => ({
                      ...prev,
                      notes: e.target.value,
                    }))
                  }
                  tabIndex={-1}
                />
              </div>
            </div>
          )}

          <button
            type="button"
            onClick={requestSaveSale}
            disabled={!isPayrollSale && !newSale.clientName?.trim()}
            className="mt-4 flex w-full items-center justify-center gap-2 rounded-[2rem] bg-[#6B5BAE] py-3.5 font-black uppercase tracking-widest transition-transform disabled:opacity-50 active:scale-95"
          >
            <CheckCircle2 size={20} /> {selectedSale ? "Обновить" : "Создать"}
          </button>
        </div>
      </BottomSheet>

      <BottomSheet
        isOpen={isProcModalOpen}
        onClose={() => setIsProcModalOpen(false)}
        title={editingProc ? "Правка услуги" : "Новая услуга"}
      >
        <div className="space-y-4 pb-8">
          <input
            data-form-type="other"
            data-lpignore="true"
            data-1p-ignore="true"
            autoComplete="off"
            autoCorrect="off"
            autoCapitalize="off"
            spellCheck={false}
            ref={procNameRef}
            placeholder="Название"
            className="w-full rounded-2xl border border-white/10 bg-white/5 py-2.5 px-3 font-bold outline-none"
            value={editingProc ? editingProc.name : newSale.tempProcName}
            onChange={(e) =>
              editingProc
                ? setEditingProc((prev) => ({ ...prev, name: e.target.value }))
                : setNewSale((prev) => ({
                    ...prev,
                    tempProcName: e.target.value,
                  }))
            }
            onKeyDown={(e) => handleNextFocus(e, procPriceRef)}
            enterKeyHint="next"
          />

          <div className="grid grid-cols-2 gap-3">
            <input
              data-form-type="other"
              data-lpignore="true"
              data-1p-ignore="true"
              autoComplete="off"
              autoCorrect="off"
              autoCapitalize="off"
              spellCheck={false}
              ref={procPriceRef}
              type="number"
              inputMode="decimal"
              placeholder="Цена"
              className="w-full rounded-2xl border border-white/10 bg-white/5 py-2.5 px-3 font-bold outline-none"
              value={editingProc ? editingProc.price : newSale.tempProcPrice}
              onChange={(e) =>
                editingProc
                  ? setEditingProc((prev) => ({
                      ...prev,
                      price: e.target.value,
                    }))
                  : setNewSale((prev) => ({
                      ...prev,
                      tempProcPrice: e.target.value,
                    }))
              }
              onKeyDown={(e) => handleNextFocus(e, procIncomeRef)}
              enterKeyHint="next"
            />

            <input
              data-form-type="other"
              data-lpignore="true"
              data-1p-ignore="true"
              autoComplete="off"
              autoCorrect="off"
              autoCapitalize="off"
              spellCheck={false}
              ref={procIncomeRef}
              type="number"
              inputMode="decimal"
              placeholder="Начисление"
              className="w-full rounded-2xl border border-[#6B5BAE]/20 bg-white/5 py-2.5 px-3 font-bold outline-none"
              value={editingProc ? editingProc.income : newSale.tempProcIncome}
              onChange={(e) =>
                editingProc
                  ? setEditingProc((prev) => ({
                      ...prev,
                      income: e.target.value,
                    }))
                  : setNewSale((prev) => ({
                      ...prev,
                      tempProcIncome: e.target.value,
                    }))
              }
              onKeyDown={(e) => handleNextFocus(e, null)}
              enterKeyHint="done"
            />
          </div>

          <button
            type="button"
            onClick={handleSaveProcedure}
            className="mt-4 w-full rounded-[2rem] bg-[#6B5BAE] py-3.5 font-black uppercase tracking-widest"
          >
            Сохранить
          </button>
        </div>
      </BottomSheet>

      <BottomSheet
        isOpen={isClientModalOpen}
        onClose={() => setIsClientModalOpen(false)}
        title={editingClient ? "Правка клиента" : "Новый клиент"}
      >
        <div className="space-y-4 pb-8">
          <input
            data-form-type="other"
            data-lpignore="true"
            data-1p-ignore="true"
            autoComplete="off"
            autoCorrect="off"
            autoCapitalize="off"
            spellCheck={false}
            ref={clientInputRef}
            placeholder="ФИО"
            className="w-full rounded-2xl border border-white/10 bg-white/5 py-2.5 px-3 font-bold outline-none focus:border-[#6B5BAE]/50"
            value={newClientName}
            onChange={(e) => setNewClientName(e.target.value)}
            onKeyDown={(e) => handleNextFocus(e, clientDateRef)}
            enterKeyHint="next"
          />

          <div className="space-y-2">
            <p className="px-1 text-[10px] font-black uppercase tracking-widest text-gray-500">
              Дата регистрации
            </p>
            <button
              type="button"
              onClick={() => setIsCalendarOpen(true)}
              className="flex w-full items-center justify-between rounded-2xl border border-white/10 bg-white/5 py-2.5 px-3 font-bold text-left outline-none"
            >
              <span>
                {newClientRegistrationDate
                  ? (() => {
                      const [y, m, d] = newClientRegistrationDate.split("-");
                      return `${d}.${m}.${y}`;
                    })()
                  : "Выберите дату"}
              </span>
              <Calendar size={16} className="text-white/40" />
            </button>
          </div>

          {isCalendarOpen && (
            <CalendarPicker
              value={newClientRegistrationDate}
              onChange={(v) => setNewClientRegistrationDate(v)}
              onClose={() => setIsCalendarOpen(false)}
            />
          )}

          <div className="relative rounded-[2rem] border border-white/10 bg-white/5 p-3">
            <p className="-mb-0.5 text-[10px] font-black uppercase tracking-widest text-gray-500">
              Заметки
            </p>
            {newClientNotes.length > 0 && (
              <button
                type="button"
                onClick={() => setNewClientNotes("")}
                className="absolute right-2 top-2 z-10 rounded-full bg-white/10 p-0.5 text-white/50 hover:bg-white/20 hover:text-white"
                tabIndex={-1}
                aria-label="Очистить заметку"
              >
                <X size={12} />
              </button>
            )}
            <textarea
              data-form-type="other"
              data-lpignore="true"
              data-1p-ignore="true"
              autoComplete="off"
              autoCorrect="off"
              autoCapitalize="off"
              spellCheck={false}
              rows={2}
              placeholder="Комментарий к клиенту"
              className="min-h-[44px] w-full resize-none bg-transparent text-sm font-bold outline-none placeholder:text-white/20"
              value={newClientNotes}
              onChange={(e) => setNewClientNotes(e.target.value)}
              tabIndex={-1}
            />
          </div>

          <button
            type="button"
            onClick={() => {
              if (editingClient) {
                setConfirmData({
                  isOpen: true,
                  message: "Сохранить изменения клиента?",
                  variant: "save",
                  onConfirm: handleSaveClient,
                });
              } else {
                handleSaveClient();
              }
            }}
            disabled={!newClientName.trim()}
            className="mt-2 flex w-full items-center justify-center gap-2 rounded-[2rem] bg-[#6B5BAE] py-3.5 font-black uppercase tracking-widest disabled:opacity-50"
          >
            <UserPlus size={20} />{" "}
            {editingClient ? "Сохранить клиента" : "Добавить клиента"}
          </button>
        </div>
      </BottomSheet>

      <BottomSheet
        isOpen={isClientHistoryOpen}
        onClose={() => setIsClientHistoryOpen(false)}
        title={
          selectedClient ? `История: ${selectedClient.name}` : "История клиента"
        }
      >
        <div className="space-y-4 pb-8">
          {selectedClient && (
            <div className="rounded-[2rem] border border-white/5 bg-white/5 p-4">
              <div className="text-lg font-bold text-white">
                {selectedClient.name}
              </div>
              <div className="mt-1 flex items-center gap-1 text-[11px] font-bold text-gray-400">
                <Calendar size={13} />
                Дата регистрации: {formatDate(selectedClient.registeredAt)}
              </div>
              <div className="mt-2 text-[10px] font-black uppercase tracking-widest text-gray-500">
                Визитов: {selectedClientSales.length}
              </div>
            </div>
          )}

          {selectedClientSales.length === 0 ? (
            <div className="rounded-[2rem] bg-white/5 p-10 text-center text-sm italic text-white/40">
              У клиента пока нет чеков
            </div>
          ) : (
            <div className="space-y-3">
              {selectedClientSales.map((sale) => (
                <button
                  key={sale.id}
                  type="button"
                  onClick={() => openSaleDetails(sale)}
                  className="w-full rounded-[2rem] border border-white/5 bg-[#15181E] p-4 text-left active:scale-[0.99]"
                >
                  <div className="flex items-start justify-between gap-3">
                    <div>
                      <div className="text-sm font-black uppercase text-white">
                        {sale.category}
                      </div>
                      <div className="mt-1 text-sm font-bold text-white/80">
                        {getSaleDisplayName(sale)}
                      </div>
                      <div className="mt-1 text-[10px] font-black uppercase tracking-wider text-gray-500">
                        {formatDate(sale.date)} • {sale.time}
                      </div>
                    </div>
                    <div className="text-right">
                      <div className="font-mono text-xs font-black text-white/70">
                        {getSaleTurnover(sale) > 0
                          ? `${getSaleTurnover(sale).toLocaleString()} ${CURRENCY}`
                          : "—"}
                      </div>
                      <div className="font-mono text-sm font-black text-[#6B5BAE]">
                        {getSaleCardAmount(sale).toLocaleString()} {CURRENCY}
                      </div>
                    </div>
                  </div>

                  {((sale.items || []).length > 0 ||
                    getSaleSalonCleanIncome(sale) > 0) && (
                    <div className="mt-3 space-y-2 border-t border-white/5 pt-3">
                      {sale.items.map((item, idx) => (
                        <div
                          key={item.instanceId || idx}
                          className="flex items-center justify-between text-[11px] font-bold"
                        >
                          <span className="truncate pr-2 text-gray-400">
                            {item.name}
                          </span>
                          <div className="flex gap-3">
                            <span className="font-mono text-white/40">
                              {Number(
                                item.actualPrice || item.price || 0,
                              ).toLocaleString()}
                            </span>
                            <span className="font-mono text-[#6B5BAE]">
                              {Number(item.income || 0).toLocaleString()}
                            </span>
                          </div>
                        </div>
                      ))}
                      {getSaleSalonCleanIncome(sale) > 0 && (
                        <div className="flex items-center justify-between text-[11px] font-bold">
                          <span className="text-gray-400">
                            {sale.category === SALON_PAYROLL_CATEGORY
                              ? getPayrollType(
                                  sale.payrollType || sale.salonExtraType,
                                ).label
                              : "Чаевые"}
                          </span>
                          <span className="font-mono text-emerald-400">
                            {getSaleSalonCleanIncome(sale).toLocaleString()}{" "}
                            {CURRENCY}
                          </span>
                        </div>
                      )}
                    </div>
                  )}
                </button>
              ))}
            </div>
          )}
        </div>
      </BottomSheet>

      <BottomSheet
        isOpen={isStatsOpen}
        onClose={handleStatsClose}
        title="Статистика"
        headerActions={
          <button
            type="button"
            onClick={() => setIsStatsChartOpen(true)}
            className="rounded-full bg-[#6B5BAE]/15 p-2 text-[#C4B5FD] transition hover:bg-[#6B5BAE]/25"
            aria-label="Диаграмма"
          >
            <BarChart3 className="h-6 w-6" />
          </button>
        }
      >
        <div className="-mx-4 space-y-4 pb-10">
          <div className="space-y-1.5">
            <p className="px-1 text-[9px] font-black uppercase tracking-widest text-gray-500">
              Фильтр клиента
            </p>

            <div className="space-y-2">
              <div className="relative" ref={statsClientWrapRef}>
                <Search
                  className="absolute left-4 top-1/2 -translate-y-1/2 text-[#6B5BAE]"
                  size={16}
                />
                <input
                  data-form-type="other"
                  data-lpignore="true"
                  data-1p-ignore="true"
                  autoComplete="off"
                  autoCorrect="off"
                  autoCapitalize="off"
                  spellCheck={false}
                  className="w-full rounded-2xl border border-white/10 bg-white/5 py-2.5 pl-11 pr-3 text-xs font-bold outline-none"
                  placeholder="Все клиенты"
                  value={statsClientSearch}
                  onFocus={() => setShowStatsClientSuggestions(true)}
                  onBlur={() => setShowStatsClientSuggestions(false)}
                  onChange={(e) => {
                    const value = e.target.value;
                    setStatsClientSearch(value);
                    if (!value.trim()) {
                      setStatsClient("all");
                    }
                  }}
                />
                {showStatsClientSuggestions && (
                  <div className="absolute left-0 right-0 top-[calc(100%+8px)] z-30 max-h-72 overflow-y-auto rounded-2xl border border-white/10 bg-[#15181E] shadow-2xl">
                    <button
                      type="button"
                      onMouseDown={(e) => e.preventDefault()}
                      onClick={() => handleSelectStatsClient("all")}
                      className={`flex w-full items-center justify-between border-b border-white/5 px-4 py-3 text-left text-xs font-bold uppercase tracking-widest last:border-0 ${
                        statsClient === "all"
                          ? "bg-[#6B5BAE]/15 text-[#6B5BAE]"
                          : "text-white/70"
                      }`}
                    >
                      <span>Все клиенты</span>
                      {statsClient === "all" && <span>Выбрано</span>}
                    </button>

                    {filteredStatsClients.map((client) => (
                      <button
                        key={client.id}
                        type="button"
                        onMouseDown={(e) => e.preventDefault()}
                        onClick={() => handleSelectStatsClient(client.name)}
                        className={`flex w-full items-center justify-between border-b border-white/5 px-4 py-3 text-left text-sm font-bold last:border-0 ${
                          statsClient === client.name
                            ? "bg-[#6B5BAE]/15 text-white"
                            : "text-white/80 active:bg-white/5"
                        }`}
                      >
                        <span>{client.name}</span>
                        {statsClient === client.name && (
                          <span className="text-[10px] font-black uppercase tracking-widest text-[#6B5BAE]">
                            Выбран
                          </span>
                        )}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center justify-between px-1">
              <p className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                Категории дохода
              </p>
              <button
                type="button"
                onClick={() =>
                  setSelectedCategories(
                    selectedCategories.length === CATEGORIES.length
                      ? []
                      : [...CATEGORIES],
                  )
                }
                className={`rounded-lg px-2.5 py-0.5 text-[9px] font-black uppercase tracking-wider transition-all ${
                  selectedCategories.length === CATEGORIES.length
                    ? "bg-[#6B5BAE]/30 text-[#A89AE0]"
                    : "bg-white/5 text-gray-500"
                }`}
              >
                Все
              </button>
            </div>

            <div
              className="grid gap-2"
              style={{
                gridTemplateColumns: `repeat(${CATEGORIES.length}, 1fr)`,
              }}
            >
              {CATEGORIES.map((category) => (
                <button
                  key={category}
                  type="button"
                  onClick={() => toggleCategory(category)}
                  className={`rounded-2xl py-3 text-[10px] font-bold uppercase leading-tight transition-all ${
                    selectedCategories.includes(category)
                      ? "bg-[#6B5BAE] text-white"
                      : "bg-[#6B5BAE]/20 text-gray-400"
                  }`}
                >
                  {category}
                </button>
              ))}
            </div>
          </div>

          <div className="space-y-1.5">
            <p className="px-1 text-[9px] font-black uppercase tracking-widest text-gray-500">
              Период
            </p>

            <div className="flex gap-0.5 rounded-2xl bg-white/5 p-0.5">
              {[
                { id: "day", label: "День" },
                { id: "month", label: "Месяц" },
                { id: "year", label: "Год" },
                { id: "custom", label: "Свой" },
              ].map((period) => (
                <button
                  key={period.id}
                  type="button"
                  onClick={() => setStatsPeriod(period.id)}
                  className={`flex-1 rounded-xl py-3 text-[10px] font-bold uppercase transition-all ${
                    statsPeriod === period.id
                      ? "bg-[#6B5BAE] text-white"
                      : "text-gray-500"
                  }`}
                >
                  {period.label}
                </button>
              ))}
            </div>
          </div>

          {statsPeriod === "day" && (
            <InlineDatePickerCard
              label="День"
              value={statsDay}
              onChange={(d) => setStatsDay(d || getToday())}
              markedDates={statsCalendarMarkedDates}
            />
          )}

          {statsPeriod === "custom" && (
            <div className="grid grid-cols-2 gap-1.5">
              <button
                type="button"
                onClick={() => setCustomRangeEditing("start")}
                className="w-full rounded-xl border border-white/10 bg-white/5 p-3 text-left text-xs font-bold outline-none active:scale-[0.99]"
              >
                {isoToDDMMYYYY(customRange.start)}
              </button>
              <button
                type="button"
                onClick={() => setCustomRangeEditing("end")}
                className="w-full rounded-xl border border-white/10 bg-white/5 p-3 text-left text-xs font-bold outline-none active:scale-[0.99]"
              >
                {isoToDDMMYYYY(customRange.end)}
              </button>
            </div>
          )}

          <div className="grid grid-cols-2 gap-1.5 pt-1">
            <button
              type="button"
              onClick={() => openStatsBreakdown("turnover")}
              className="rounded-[2.5rem] border border-white/5 bg-[#1E222A] p-3 text-left active:scale-[0.99]"
            >
              <p className="mb-1 text-center text-[10px] font-black uppercase text-gray-500">
                Салон оборот
              </p>
              <div className="text-center font-mono text-2xl font-black">
                {(periodStats.turnover || 0).toLocaleString()}
              </div>
              <div className="mt-3 border-t border-white/5 pt-2 text-center">
                <div className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                  Салон начисление
                </div>
                <div className="mt-1 font-mono text-2xl font-black text-[#6B5BAE]">
                  {(periodStats.accrual || 0).toLocaleString()}
                </div>
              </div>
            </button>

            <button
              type="button"
              onClick={() => openStatsBreakdown("income")}
              className="rounded-[2.5rem] border border-[#6B5BAE]/20 bg-[#6B5BAE]/10 p-3 text-left active:scale-[0.99]"
            >
              <p className="mb-1 text-center text-[10px] font-black uppercase text-[#6B5BAE]">
                Итого Доход
              </p>
              <div className="text-center font-mono text-base font-black text-[#6B5BAE]">
                {(periodStats.income || 0).toLocaleString()}
              </div>
              <div className="mt-3 space-y-1.5 border-t border-[#6B5BAE]/20 pt-2">
                <div className="flex items-center justify-between font-bold uppercase tracking-wider">
                  <span className="text-[9px] text-emerald-400">Домашние</span>
                  <span className="font-mono text-base text-white/85">
                    {(periodStats.homeIncome || 0).toLocaleString()}
                  </span>
                </div>
                <div className="flex items-center justify-between font-bold uppercase tracking-wider">
                  <span className="text-[9px] text-sky-400">Салон зп</span>
                  <span className="font-mono text-base text-white/85">
                    {(periodStats.salonCleanIncome || 0).toLocaleString()}
                  </span>
                </div>
                <div className="flex items-center justify-between font-bold uppercase tracking-wider">
                  <span className="text-[9px] text-amber-400">Калым</span>
                  <span className="font-mono text-base text-white/85">
                    {(periodStats.kalymIncome || 0).toLocaleString()}
                  </span>
                </div>
              </div>
            </button>
          </div>
        </div>
      </BottomSheet>

      <BottomSheet
        isOpen={isStatsChartOpen}
        onClose={() => setIsStatsChartOpen(false)}
        title="Отчёт"
        layerClass="z-[55]"
        endActions={
          <button
            type="button"
            onClick={exportReportCsv}
            disabled={reportChartData.items.length === 0}
            aria-label="Поделиться отчётом"
            title="Поделиться / экспорт CSV"
            className="rounded-full bg-[#6B5BAE]/15 p-2 text-[#C4B5FD] transition hover:bg-[#6B5BAE]/25 disabled:opacity-40"
          >
            <Share2 className="h-5 w-5" />
          </button>
        }
        headerActions={
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                setReportShowFilters((prev) => !prev);
                if (!reportShowFilters) setReportFilterPanel(null);
              }}
              className={`rounded-full p-2 transition ${
                reportShowFilters
                  ? "bg-[#6B5BAE] text-white"
                  : "bg-[#6B5BAE]/15 text-[#C4B5FD] hover:bg-[#6B5BAE]/25"
              }`}
              aria-label="Фильтр"
            >
              <Filter className="h-5 w-5" />
            </button>
            <button
              type="button"
              onClick={() =>
                setReportChartType((prev) => (prev === "bar" ? "donut" : "bar"))
              }
              className="rounded-full bg-[#6B5BAE]/15 p-2 text-[#C4B5FD] transition hover:bg-[#6B5BAE]/25"
              aria-label="Диаграмма"
            >
              {reportChartType === "bar" ? (
                <PieChart className="h-5 w-5" />
              ) : (
                <BarChart3 className="h-5 w-5" />
              )}
            </button>
          </div>
        }
      >
        <div className="space-y-4 pb-10">
          <div className="space-y-2">
            <p className="px-2 text-[9px] font-black uppercase tracking-widest text-gray-500">
              Период
            </p>
            <div className="grid grid-cols-2 gap-3">
              <button
                type="button"
                onClick={() => setReportRangeEditing("start")}
                className="w-full rounded-xl border border-white/10 bg-white/5 p-3 text-left text-xs font-bold outline-none active:scale-[0.99]"
              >
                {isoToDDMMYYYY(reportRange.start)}
              </button>
              <button
                type="button"
                onClick={() => setReportRangeEditing("end")}
                className="w-full rounded-xl border border-white/10 bg-white/5 p-3 text-left text-xs font-bold outline-none active:scale-[0.99]"
              >
                {isoToDDMMYYYY(reportRange.end)}
              </button>
            </div>
          </div>

          {reportShowFilters && (
            <div
              ref={reportFilterWrapRef}
              className="space-y-2 rounded-[2rem] border border-white/5 bg-white/5 p-3"
            >
              <div className="rounded-2xl bg-black/20 p-2">
                <p className="px-2 pb-2 text-[9px] font-black uppercase tracking-widest text-gray-500">
                  Сгруппировать
                </p>
                <div className="grid grid-cols-3 gap-1">
                  <button
                    type="button"
                    onClick={() => setReportGroupBy("category")}
                    className={`rounded-xl py-2 text-[10px] font-black uppercase tracking-wider transition ${
                      reportGroupBy === "category"
                        ? "bg-[#6B5BAE] text-white"
                        : "bg-white/5 text-white/60"
                    }`}
                  >
                    Категория
                  </button>
                  <button
                    type="button"
                    onClick={() => setReportGroupBy("client")}
                    className={`rounded-xl py-2 text-[10px] font-black uppercase tracking-wider transition ${
                      reportGroupBy === "client"
                        ? "bg-[#6B5BAE] text-white"
                        : "bg-white/5 text-white/60"
                    }`}
                  >
                    Клиент
                  </button>
                  <button
                    type="button"
                    onClick={() => setReportGroupBy("service")}
                    className={`rounded-xl py-2 text-[10px] font-black uppercase tracking-wider transition ${
                      reportGroupBy === "service"
                        ? "bg-[#6B5BAE] text-white"
                        : "bg-white/5 text-white/60"
                    }`}
                  >
                    Услуга
                  </button>
                </div>
              </div>

              <button
                type="button"
                onClick={() =>
                  setReportFilterPanel((prev) =>
                    prev === "client" ? null : "client",
                  )
                }
                className="flex w-full items-center justify-between rounded-2xl bg-white/5 px-4 py-3 text-left text-xs font-black uppercase tracking-widest text-white/80 active:scale-[0.99]"
              >
                <span>
                  Клиент
                  {reportClients !== "all" && (
                    <span className="ml-2 text-[#C4B5FD]">
                      ({reportClients.size})
                    </span>
                  )}
                </span>
                <ChevronDown
                  size={16}
                  className={`text-white/40 transition-transform ${
                    reportFilterPanel === "client" ? "rotate-180" : ""
                  }`}
                />
              </button>

              {reportFilterPanel === "client" && (
                <div className="space-y-2 rounded-2xl bg-black/20 p-3">
                  <div className="relative">
                    <Search
                      className="absolute left-4 top-1/2 -translate-y-1/2 text-[#6B5BAE]"
                      size={16}
                    />
                    <input
                      data-form-type="other"
                      data-lpignore="true"
                      data-1p-ignore="true"
                      autoComplete="off"
                      autoCorrect="off"
                      autoCapitalize="off"
                      spellCheck={false}
                      className="w-full rounded-2xl border border-white/10 bg-white/5 py-2.5 pl-11 pr-3 text-xs font-bold outline-none"
                      placeholder="Поиск клиента..."
                      value={reportClientSearch}
                      onChange={(e) => setReportClientSearch(e.target.value)}
                    />
                  </div>

                  <div className="max-h-72 space-y-1 overflow-y-auto">
                    {(() => {
                      const q = reportClientSearch.trim().toLowerCase();
                      const list = [...clients]
                        .sort((a, b) => a.name.localeCompare(b.name, "ru"))
                        .filter((c) => c.name.toLowerCase().includes(q));
                      const allNames = list.map((c) => c.name);
                      const allSelected =
                        reportClients === "all" ||
                        (allNames.length > 0 &&
                          allNames.every((n) => reportClients.has(n)));

                      const toggleAll = () => {
                        if (allSelected) {
                          setReportClients(new Set());
                        } else {
                          setReportClients(new Set(allNames));
                        }
                      };

                      const toggleOne = (name) => {
                        setReportClients((prev) => {
                          const base =
                            prev === "all" ? new Set(allNames) : new Set(prev);
                          if (base.has(name)) base.delete(name);
                          else base.add(name);
                          return base;
                        });
                      };

                      const isSelected = (name) =>
                        reportClients === "all" || reportClients.has(name);

                      return (
                        <>
                          <button
                            type="button"
                            onClick={toggleAll}
                            className={`flex w-full items-center justify-between rounded-xl px-3 py-2.5 text-left text-xs font-black uppercase tracking-widest ${
                              allSelected
                                ? "bg-[#6B5BAE] text-white"
                                : "bg-white/5 text-white/70"
                            }`}
                          >
                            <span>Все</span>
                            <span className="text-[10px] opacity-70">
                              {allNames.length}
                            </span>
                          </button>
                          {list.length === 0 ? (
                            <div className="px-3 py-4 text-center text-xs italic text-white/40">
                              Клиенты не найдены
                            </div>
                          ) : (
                            list.map((client) => (
                              <button
                                key={client.id}
                                type="button"
                                onClick={() => toggleOne(client.name)}
                                className={`flex w-full items-center justify-between rounded-xl px-3 py-2 text-left text-xs font-bold ${
                                  isSelected(client.name)
                                    ? "bg-[#6B5BAE]/30 text-white"
                                    : "bg-white/5 text-white/70"
                                }`}
                              >
                                <span>{client.name}</span>
                                {isSelected(client.name) && (
                                  <CheckCircle2
                                    size={14}
                                    className="text-[#C4B5FD]"
                                  />
                                )}
                              </button>
                            ))
                          )}
                        </>
                      );
                    })()}
                  </div>
                </div>
              )}

              <button
                type="button"
                onClick={() =>
                  setReportFilterPanel((prev) =>
                    prev === "category" ? null : "category",
                  )
                }
                className="flex w-full items-center justify-between rounded-2xl bg-white/5 px-4 py-3 text-left text-xs font-black uppercase tracking-widest text-white/80 active:scale-[0.99]"
              >
                <span>
                  Категория
                  {reportCategories !== "all" && (
                    <span className="ml-2 text-[#C4B5FD]">
                      ({reportCategories.size})
                    </span>
                  )}
                </span>
                <ChevronDown
                  size={16}
                  className={`text-white/40 transition-transform ${
                    reportFilterPanel === "category" ? "rotate-180" : ""
                  }`}
                />
              </button>

              {reportFilterPanel === "category" && (
                <div className="space-y-1 rounded-2xl bg-black/20 p-3">
                  {(() => {
                    const allSelected =
                      reportCategories === "all" ||
                      CATEGORIES.every((c) => reportCategories.has(c));

                    const toggleAll = () => {
                      if (allSelected) setReportCategories(new Set());
                      else setReportCategories(new Set(CATEGORIES));
                    };
                    const toggleCat = (cat) => {
                      setReportCategories((prev) => {
                        const base =
                          prev === "all" ? new Set(CATEGORIES) : new Set(prev);
                        if (base.has(cat)) base.delete(cat);
                        else base.add(cat);
                        return base;
                      });
                    };
                    const isSelected = (cat) =>
                      reportCategories === "all" || reportCategories.has(cat);

                    return (
                      <>
                        <button
                          type="button"
                          onClick={toggleAll}
                          className={`flex w-full items-center justify-between rounded-2xl px-3 py-2.5 text-left text-xs font-black uppercase tracking-widest transition-all ${
                            allSelected
                              ? "bg-[#6B5BAE] text-white"
                              : "bg-[#6B5BAE]/20 text-gray-400"
                          }`}
                        >
                          <span>Все</span>
                          <span className="text-[10px] opacity-70">
                            {CATEGORIES.length}
                          </span>
                        </button>
                        {CATEGORIES.map((cat) => (
                          <button
                            key={cat}
                            type="button"
                            onClick={() => toggleCat(cat)}
                            className={`flex w-full items-center justify-between rounded-2xl px-3 py-2.5 text-left text-xs font-bold transition-all ${
                              isSelected(cat)
                                ? "bg-[#6B5BAE] text-white"
                                : "bg-[#6B5BAE]/20 text-gray-400"
                            }`}
                          >
                            <span>{cat}</span>
                            {isSelected(cat) && (
                              <CheckCircle2
                                size={14}
                                className="text-[#C4B5FD]"
                              />
                            )}
                          </button>
                        ))}
                      </>
                    );
                  })()}
                </div>
              )}

              <button
                type="button"
                onClick={() =>
                  setReportFilterPanel((prev) =>
                    prev === "service" ? null : "service",
                  )
                }
                className="flex w-full items-center justify-between rounded-2xl bg-white/5 px-4 py-3 text-left text-xs font-black uppercase tracking-widest text-white/80 active:scale-[0.99]"
              >
                <span>
                  Услуга
                  {reportServices !== "all" && (
                    <span className="ml-2 text-[#C4B5FD]">
                      ({reportServices.size})
                    </span>
                  )}
                </span>
                <ChevronDown
                  size={16}
                  className={`text-white/40 transition-transform ${
                    reportFilterPanel === "service" ? "rotate-180" : ""
                  }`}
                />
              </button>

              {reportFilterPanel === "service" && (
                <div className="space-y-2 rounded-2xl bg-black/20 p-3">
                  <div className="relative">
                    <Search
                      className="absolute left-4 top-1/2 -translate-y-1/2 text-[#6B5BAE]"
                      size={16}
                    />
                    <input
                      data-form-type="other"
                      data-lpignore="true"
                      data-1p-ignore="true"
                      autoComplete="off"
                      autoCorrect="off"
                      autoCapitalize="off"
                      spellCheck={false}
                      className="w-full rounded-2xl border border-white/10 bg-white/5 py-2.5 pl-11 pr-3 text-xs font-bold outline-none"
                      placeholder="Поиск услуги..."
                      value={reportServiceSearch}
                      onChange={(e) => setReportServiceSearch(e.target.value)}
                    />
                  </div>

                  <div className="max-h-72 space-y-1 overflow-y-auto">
                    {(() => {
                      const q = reportServiceSearch.trim().toLowerCase();
                      const names = Array.from(reportServiceStats.keys())
                        .filter((n) => n.toLowerCase().includes(q))
                        .sort((a, b) => {
                          const sa = reportServiceStats.get(a) || { sum: 0 };
                          const sb = reportServiceStats.get(b) || { sum: 0 };
                          if (sb.sum !== sa.sum) return sb.sum - sa.sum;
                          return a.localeCompare(b, "ru");
                        });

                      const totalCount = names.reduce(
                        (s, n) => s + (reportServiceStats.get(n)?.count || 0),
                        0,
                      );
                      const totalSum = names.reduce(
                        (s, n) => s + (reportServiceStats.get(n)?.sum || 0),
                        0,
                      );

                      const allSelected =
                        reportServices === "all" ||
                        (names.length > 0 &&
                          names.every((n) => reportServices.has(n)));

                      const toggleAll = () => {
                        if (allSelected) setReportServices(new Set());
                        else setReportServices(new Set(names));
                      };

                      const toggleOne = (name) => {
                        setReportServices((prev) => {
                          const base =
                            prev === "all" ? new Set(names) : new Set(prev);
                          if (base.has(name)) base.delete(name);
                          else base.add(name);
                          return base;
                        });
                      };

                      const isSelected = (name) =>
                        reportServices === "all" || reportServices.has(name);

                      return (
                        <>
                          <button
                            type="button"
                            onClick={toggleAll}
                            className={`flex w-full items-center justify-between gap-2 rounded-xl px-3 py-2.5 text-left text-xs font-black uppercase tracking-widest ${
                              allSelected
                                ? "bg-[#6B5BAE] text-white"
                                : "bg-white/5 text-white/70"
                            }`}
                          >
                            <span>Все</span>
                            <span className="flex items-center gap-2 text-[10px] opacity-80">
                              <span>{totalCount} шт</span>
                              <span className="font-mono">
                                {totalSum.toLocaleString()}
                              </span>
                            </span>
                          </button>
                          {names.length === 0 ? (
                            <div className="px-3 py-4 text-center text-xs italic text-white/40">
                              Услуги не найдены
                            </div>
                          ) : (
                            names.map((name) => {
                              const st = reportServiceStats.get(name) || {
                                count: 0,
                                sum: 0,
                              };
                              return (
                                <button
                                  key={name}
                                  type="button"
                                  onClick={() => toggleOne(name)}
                                  className={`flex w-full items-center justify-between gap-2 rounded-xl px-3 py-2 text-left text-xs font-bold ${
                                    isSelected(name)
                                      ? "bg-[#6B5BAE]/30 text-white"
                                      : "bg-white/5 text-white/70"
                                  }`}
                                >
                                  <span className="flex min-w-0 items-center gap-2">
                                    <span className="truncate">{name}</span>
                                    {isSelected(name) && (
                                      <CheckCircle2
                                        size={12}
                                        className="flex-shrink-0 text-[#C4B5FD]"
                                      />
                                    )}
                                  </span>
                                  <span className="flex flex-shrink-0 items-center gap-2 text-[10px] opacity-80">
                                    <span>{st.count} шт</span>
                                    <span className="font-mono">
                                      {st.sum.toLocaleString()}
                                    </span>
                                  </span>
                                </button>
                              );
                            })
                          )}
                        </>
                      );
                    })()}
                  </div>
                </div>
              )}
            </div>
          )}

          <div className="rounded-[2rem] border border-white/5 bg-[#15181E] p-5">
            <div className="mb-4 flex items-center justify-between">
              <div>
                <div className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                  Период
                </div>
                <div className="mt-1 text-xs font-bold text-white/80">
                  {reportPeriodLabel}
                </div>
              </div>
              <div className="text-right">
                <div className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                  Итого
                </div>
                <div className="mt-1 font-mono text-base font-black text-[#C4B5FD]">
                  {reportChartData.total.toLocaleString()} {CURRENCY}
                </div>
              </div>
            </div>

            {reportChartData.items.length === 0 ||
            reportChartData.total === 0 ? (
              <div className="rounded-2xl bg-white/5 p-8 text-center text-sm italic text-white/40">
                Нет данных для отчёта
              </div>
            ) : reportChartType === "bar" ? (
              <div className="space-y-3">
                {(() => {
                  const max = Math.max(
                    ...reportChartData.items.map((i) => i.value),
                    1,
                  );
                  return reportChartData.items.map((item) => {
                    const isEmpty = item.value <= 0;
                    return (
                      <button
                        key={item.label}
                        type="button"
                        onClick={() => !isEmpty && setReportDrillItem(item)}
                        disabled={isEmpty}
                        className={`block w-full space-y-1 rounded-xl p-1 text-left transition ${
                          isEmpty ? "opacity-40" : "active:scale-[0.99]"
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2 text-[11px] font-bold">
                          <span
                            className="flex min-w-0 items-baseline gap-2 uppercase tracking-wider"
                            style={{ color: item.color }}
                          >
                            <span className="truncate">{item.label}</span>
                            {(reportGroupBy === "service" ||
                              reportGroupBy === "client") &&
                              typeof item.count === "number" && (
                                <span className="flex-shrink-0 font-mono text-[10px] tracking-normal text-white/50">
                                  {item.count}{" "}
                                  {reportGroupBy === "client" ? "чек" : "шт"}
                                </span>
                              )}
                          </span>
                          <span className="flex-shrink-0 font-mono text-white/80">
                            {item.value.toLocaleString()} {CURRENCY}
                          </span>
                        </div>
                        <div className="h-3 overflow-hidden rounded-full bg-white/5">
                          <div
                            className="h-full rounded-full transition-all"
                            style={{
                              width: isEmpty
                                ? "100%"
                                : `${(item.value / max) * 100}%`,
                              backgroundColor: isEmpty
                                ? "rgba(255,255,255,0.05)"
                                : item.color,
                            }}
                          />
                        </div>
                      </button>
                    );
                  });
                })()}
              </div>
            ) : (
              <div className="flex flex-col items-center gap-4">
                <svg viewBox="0 0 200 200" className="h-56 w-56">
                  {(() => {
                    const total = reportChartData.total || 1;
                    const radius = 80;
                    const inner = 50;
                    const cx = 100;
                    const cy = 100;
                    let acc = 0;
                    return reportChartData.items.map((item, idx) => {
                      const startAngle =
                        (acc / total) * Math.PI * 2 - Math.PI / 2;
                      acc += item.value;
                      const endAngle =
                        (acc / total) * Math.PI * 2 - Math.PI / 2;
                      const large = endAngle - startAngle > Math.PI ? 1 : 0;
                      const x1 = cx + radius * Math.cos(startAngle);
                      const y1 = cy + radius * Math.sin(startAngle);
                      const x2 = cx + radius * Math.cos(endAngle);
                      const y2 = cy + radius * Math.sin(endAngle);
                      const x3 = cx + inner * Math.cos(endAngle);
                      const y3 = cy + inner * Math.sin(endAngle);
                      const x4 = cx + inner * Math.cos(startAngle);
                      const y4 = cy + inner * Math.sin(startAngle);
                      const d =
                        reportChartData.items.length === 1
                          ? `M ${cx - radius} ${cy} A ${radius} ${radius} 0 1 1 ${cx + radius} ${cy} A ${radius} ${radius} 0 1 1 ${cx - radius} ${cy} Z M ${cx - inner} ${cy} A ${inner} ${inner} 0 1 0 ${cx + inner} ${cy} A ${inner} ${inner} 0 1 0 ${cx - inner} ${cy} Z`
                          : `M ${x1} ${y1} A ${radius} ${radius} 0 ${large} 1 ${x2} ${y2} L ${x3} ${y3} A ${inner} ${inner} 0 ${large} 0 ${x4} ${y4} Z`;
                      return (
                        <path
                          key={idx}
                          d={d}
                          fill={item.color}
                          fillRule="evenodd"
                          onClick={() => setReportDrillItem(item)}
                          style={{ cursor: "pointer" }}
                        />
                      );
                    });
                  })()}
                  <text
                    x="100"
                    y="95"
                    textAnchor="middle"
                    className="fill-white/50 text-[10px] font-bold uppercase"
                    style={{ fontFamily: "inherit" }}
                  >
                    Итого
                  </text>
                  <text
                    x="100"
                    y="115"
                    textAnchor="middle"
                    className="fill-white text-base font-black"
                    style={{ fontFamily: "monospace" }}
                  >
                    {reportChartData.total.toLocaleString()}
                  </text>
                </svg>
                <div
                  className="grid w-full gap-2 self-stretch"
                  style={{ gridTemplateColumns: "repeat(2, minmax(0, 1fr))" }}
                >
                  {reportChartData.items.map((item) => {
                    const countSuffix =
                      reportGroupBy === "client" ? "чек" : "шт";
                    const showCount =
                      (reportGroupBy === "service" ||
                        reportGroupBy === "client") &&
                      typeof item.count === "number";
                    return (
                      <button
                        key={item.label}
                        type="button"
                        onClick={() => setReportDrillItem(item)}
                        className="flex w-full items-start gap-2 rounded-xl bg-white/5 px-3 py-2 text-left transition active:scale-[0.99]"
                      >
                        <span
                          className="mt-0.5 h-3 w-3 flex-shrink-0 rounded-sm"
                          style={{ backgroundColor: item.color }}
                        />
                        <div className="flex min-w-0 flex-1 flex-col leading-tight">
                          <div className="line-clamp-1 text-[10px] font-bold uppercase text-white/70">
                            {item.label}
                          </div>
                          <div className="flex items-baseline gap-1.5">
                            <span className="font-mono text-[11px] font-black text-white">
                              {item.value.toLocaleString()}
                            </span>
                            {showCount && (
                              <span className="font-mono text-[10px] font-bold text-white/55">
                                · {item.count} {countSuffix}
                              </span>
                            )}
                          </div>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>
            )}
          </div>
        </div>
      </BottomSheet>

      {reportRangeEditing && (
        <div
          className="fixed inset-0 z-[80] flex items-center justify-center bg-black/60 p-4"
          onClick={() => setReportRangeEditing(null)}
        >
          <div className="w-full max-w-sm" onClick={(e) => e.stopPropagation()}>
            <InlineDatePickerCard
              label={
                reportRangeEditing === "start"
                  ? "Начало периода"
                  : "Конец периода"
              }
              value={
                reportRangeEditing === "start"
                  ? reportRange.start
                  : reportRange.end
              }
              onChange={(d) =>
                setReportRange((prev) => {
                  if (reportRangeEditing === "start") {
                    return { start: d, end: prev.end < d ? d : prev.end };
                  }
                  return { start: prev.start > d ? d : prev.start, end: d };
                })
              }
            />
            <div className="mt-3 flex justify-end">
              <button
                type="button"
                onClick={() => setReportRangeEditing(null)}
                className="rounded-full bg-[#6B5BAE] px-6 py-2 text-sm font-bold uppercase tracking-wider text-white active:scale-95"
              >
                Готово
              </button>
            </div>
          </div>
        </div>
      )}

      <BottomSheet
        isOpen={!!reportDrillItem}
        onClose={() => setReportDrillItem(null)}
        title={reportDrillItem ? reportDrillItem.label : ""}
        layerClass="z-[60]"
      >
        <div className="space-y-3 pb-8">
          <div className="rounded-[2rem] border border-white/5 bg-white/5 p-4">
            <div className="flex items-center gap-3">
              <span
                className="h-3 w-3 rounded-sm"
                style={{ backgroundColor: reportDrillItem?.color }}
              />
              <div className="flex-1">
                <div className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                  Сумма
                </div>
                <div className="mt-1 font-mono text-xl font-black text-white">
                  {(reportDrillItem?.value || 0).toLocaleString()} {CURRENCY}
                </div>
              </div>
              <div className="text-right">
                <div className="text-[9px] font-black uppercase tracking-widest text-gray-500">
                  Чеков
                </div>
                <div className="mt-1 font-mono text-xl font-black text-[#C4B5FD]">
                  {reportDrillSales.length}
                </div>
              </div>
            </div>
            <div className="mt-2 text-[10px] font-bold uppercase tracking-widest text-white/40">
              Период: {reportPeriodLabel}
            </div>
          </div>

          <div className="rounded-2xl bg-black/20 p-2">
            <p className="px-2 pb-2 text-[9px] font-black uppercase tracking-widest text-gray-500">
              Сортировка
            </p>
            <div className="grid grid-cols-2 gap-1">
              <button
                type="button"
                onClick={() => setReportDrillSort("date")}
                className={`rounded-xl py-2 text-[11px] font-black uppercase tracking-widest transition ${
                  reportDrillSort === "date"
                    ? "bg-[#6B5BAE] text-white"
                    : "bg-white/5 text-white/60"
                }`}
              >
                По дате
              </button>
              <button
                type="button"
                onClick={() => setReportDrillSort("amount")}
                className={`rounded-xl py-2 text-[11px] font-black uppercase tracking-widest transition ${
                  reportDrillSort === "amount"
                    ? "bg-[#6B5BAE] text-white"
                    : "bg-white/5 text-white/60"
                }`}
              >
                По сумме
              </button>
            </div>
          </div>

          {reportDrillSales.length === 0 ? (
            <div className="rounded-[2rem] bg-white/5 p-12 text-center text-xs italic text-white/40">
              Чеков нет
            </div>
          ) : (
            reportDrillSales.map((sale) => (
              <SaleCard
                key={sale.id}
                sale={sale}
                onOpen={(s) => {
                  setReportDrillItem(null);
                  setIsStatsChartOpen(false);
                  openSaleDetails(s);
                }}
              />
            ))
          )}
        </div>
      </BottomSheet>

      <BottomSheet
        isOpen={isStatsBreakdownOpen}
        onClose={() => setIsStatsBreakdownOpen(false)}
        title={
          statsBreakdownType === "turnover"
            ? "Чеки по услугам"
            : "Чеки по доходу"
        }
      >
        <div className="space-y-4 pb-8">
          <div className="rounded-[2rem] border border-white/5 bg-white/5 p-4">
            <div className="text-[10px] font-black uppercase tracking-widest text-gray-500">
              Итого
            </div>
            <div className="mt-2 text-[10px] font-bold uppercase tracking-widest text-white/40">
              Период: {statsPeriodLabel}
            </div>
            <div
              className={`mt-2 font-mono text-2xl font-black ${
                statsBreakdownType === "turnover"
                  ? "text-white"
                  : "text-[#6B5BAE]"
              }`}
            >
              {(statsBreakdownType === "turnover"
                ? periodStats.turnover
                : periodStats.income
              ).toLocaleString()}{" "}
              {CURRENCY}
            </div>
          </div>

          {statsBreakdownSales.length === 0 ? (
            <div className="rounded-[2rem] bg-white/5 p-10 text-center text-sm italic text-white/40">
              Нет чеков для выбранного показателя
            </div>
          ) : (
            <div className="space-y-3">
              {statsBreakdownSales.map((sale) => {
                const metricValue =
                  statsBreakdownType === "turnover"
                    ? getSaleTurnover(sale)
                    : getSaleAnalyticsIncome(sale);
                const accrualValue = getSaleAccrual(sale);

                return (
                  <button
                    key={sale.id}
                    type="button"
                    onClick={() => openSaleDetails(sale)}
                    className="w-full rounded-[2rem] border border-white/5 bg-[#15181E] px-4 py-2.5 text-left active:scale-[0.99]"
                  >
                    <div className="flex items-start justify-between gap-3">
                      <div>
                        <div className="text-sm font-black leading-tight text-white">
                          {getSaleDisplayName(sale)}
                        </div>
                        <div className="mt-0.5 text-[10px] font-black uppercase leading-tight tracking-wider text-gray-500">
                          {formatDate(sale.date)} • {sale.time}
                        </div>
                        <div className="mt-0.5 text-[10px] font-black uppercase leading-tight tracking-widest text-gray-600">
                          {sale.category}
                        </div>
                      </div>

                      <div className="text-right">
                        <div className="flex items-baseline justify-end gap-2">
                          <span className="text-[10px] font-bold uppercase leading-tight text-white/35">
                            {statsBreakdownType === "turnover"
                              ? "Оборот чека"
                              : "Доход чека"}
                          </span>
                          <span
                            className={`font-mono text-lg font-black leading-tight ${
                              statsBreakdownType === "turnover"
                                ? "text-white"
                                : "text-[#6B5BAE]"
                            }`}
                          >
                            {metricValue.toLocaleString()} {CURRENCY}
                          </span>
                        </div>
                        {statsBreakdownType === "turnover" && (
                          <div className="mt-1 flex items-baseline justify-end gap-2 border-t border-white/5 pt-1">
                            <span className="text-[10px] font-bold uppercase leading-tight text-white/35">
                              Начисление
                            </span>
                            <span className="font-mono text-lg font-black leading-tight text-[#6B5BAE]">
                              {accrualValue.toLocaleString()} {CURRENCY}
                            </span>
                          </div>
                        )}
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </div>
      </BottomSheet>

      {customRangeEditing && (
        <div
          className="fixed inset-0 z-[80] flex items-center justify-center bg-black/60 p-4"
          onClick={() => setCustomRangeEditing(null)}
        >
          <div className="w-full max-w-sm" onClick={(e) => e.stopPropagation()}>
            <InlineDatePickerCard
              label={
                customRangeEditing === "start"
                  ? "Начало периода"
                  : "Конец периода"
              }
              value={
                customRangeEditing === "start"
                  ? customRange.start
                  : customRange.end
              }
              onChange={(d) =>
                setCustomRange((prev) => {
                  if (customRangeEditing === "start") {
                    return { start: d, end: prev.end < d ? d : prev.end };
                  }
                  return { start: prev.start > d ? d : prev.start, end: d };
                })
              }
              markedDates={statsCalendarMarkedDates}
            />
            <div className="mt-3 flex justify-end">
              <button
                type="button"
                onClick={() => setCustomRangeEditing(null)}
                className="rounded-full bg-[#6B5BAE] px-6 py-2 text-sm font-bold uppercase tracking-wider text-white active:scale-95"
              >
                Готово
              </button>
            </div>
          </div>
        </div>
      )}

      {isCalendarScreenOpen && (
        <div className="fixed inset-0 z-[60] bg-[#0F1115] text-white">
          <div className="flex h-full flex-col">
            <div className="mx-auto flex w-full max-w-2xl items-center justify-between px-3 pt-5 pb-4">
              <div className="flex-1">
                <div className="text-sm font-bold text-white/80">
                  Выберите дату
                </div>
                <div className="mt-1 text-3xl font-light text-white">
                  {calendarScreenSelectedDate
                    ? formatHeaderDate(calendarScreenSelectedDate)
                    : "Все чеки"}
                </div>
              </div>

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => {
                    if (calendarScreenMode === "calendar") {
                      setCalendarScreenTextValue(
                        isoToDDMMYYYY(calendarScreenSelectedDate || getToday()),
                      );
                      setCalendarScreenTextError(false);
                      setCalendarScreenMode("text");
                    } else {
                      setCalendarScreenMode("calendar");
                    }
                  }}
                  className="flex h-10 w-10 items-center justify-center rounded-full text-[#C8B6FF] hover:bg-white/5"
                >
                  {calendarScreenMode === "calendar" ? (
                    <svg
                      width="22"
                      height="22"
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                    >
                      <path d="M12 20h9" />
                      <path d="M16.5 3.5a2.121 2.121 0 1 1 3 3L7 19l-4 1 1-4 12.5-12.5z" />
                    </svg>
                  ) : (
                    <svg
                      width="22"
                      height="22"
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                    >
                      <rect x="3" y="4" width="18" height="18" rx="2" />
                      <path d="M16 2v4M8 2v4M3 10h18" />
                    </svg>
                  )}
                </button>
                <button
                  type="button"
                  onClick={() => setIsCalendarScreenOpen(false)}
                  className="rounded-2xl bg-white/5 p-3 text-gray-400 transition active:scale-95"
                >
                  <X size={20} />
                </button>
              </div>
            </div>

            <div className="flex-1 overflow-y-auto px-2 pb-32">
              <div className="mx-auto max-w-2xl space-y-6">
                <div className="space-y-4">
                  {calendarScreenMode === "calendar" ? (
                    <MonthCalendar
                      monthDate={calendarScreenMonth}
                      onMonthChange={(diff) =>
                        setCalendarScreenMonth((prev) => shiftMonth(prev, diff))
                      }
                      selectedDate={calendarScreenSelectedDate}
                      onSelectDate={setCalendarScreenSelectedDate}
                      markedDates={calendarMarkedDates}
                      allowClear
                    />
                  ) : (
                    <div className="rounded-[2.5rem] bg-[#22202A] p-5">
                      <div
                        className={`relative rounded-md border-2 px-4 pb-3 pt-5 ${
                          calendarScreenTextError
                            ? "border-red-400"
                            : "border-[#C8B6FF]"
                        }`}
                      >
                        <span
                          className={`absolute -top-2.5 left-3 bg-[#22202A] px-1 text-xs ${
                            calendarScreenTextError
                              ? "text-red-400"
                              : "text-[#C8B6FF]"
                          }`}
                        >
                          Дата
                        </span>
                        <input
                          data-form-type="other"
                          data-lpignore="true"
                          data-1p-ignore="true"
                          autoComplete="off"
                          autoCorrect="off"
                          autoCapitalize="off"
                          spellCheck={false}
                          type="text"
                          inputMode="numeric"
                          placeholder="ДД.ММ.ГГГГ"
                          value={calendarScreenTextValue}
                          onChange={(e) => {
                            const v = e.target.value;
                            setCalendarScreenTextValue(v);
                            const iso = ddmmyyyyToIso(v);
                            if (iso) {
                              setCalendarScreenTextError(false);
                              setCalendarScreenSelectedDate(iso);
                              const [y, m] = iso
                                .split("-")
                                .map((n) => parseInt(n, 10));
                              setCalendarScreenMonth(new Date(y, m - 1, 1));
                            } else if (v.trim()) {
                              setCalendarScreenTextError(true);
                            } else {
                              setCalendarScreenTextError(false);
                            }
                          }}
                          className="w-full bg-transparent text-2xl font-light text-white outline-none"
                          autoFocus
                        />
                      </div>
                      {calendarScreenTextError && (
                        <div className="mt-2 text-xs text-red-400">
                          Неверный формат даты
                        </div>
                      )}
                      <div className="mt-4 flex justify-end">
                        <button
                          type="button"
                          disabled={!ddmmyyyyToIso(calendarScreenTextValue)}
                          onClick={() => {
                            const iso = ddmmyyyyToIso(calendarScreenTextValue);
                            if (!iso) {
                              setCalendarScreenTextError(true);
                              return;
                            }
                            setCalendarScreenSelectedDate(iso);
                            const [y, m] = iso
                              .split("-")
                              .map((n) => parseInt(n, 10));
                            setCalendarScreenMonth(new Date(y, m - 1, 1));
                            setCalendarScreenMode("calendar");
                          }}
                          className="rounded-full px-5 py-2 text-sm font-bold uppercase tracking-wider text-[#C8B6FF] hover:bg-white/5 disabled:opacity-40"
                        >
                          Ок
                        </button>
                      </div>
                    </div>
                  )}

                  {calendarScreenSelectedDate && (
                    <button
                      type="button"
                      onClick={() => setCalendarScreenSelectedDate(null)}
                      className="w-full rounded-2xl border border-white/10 bg-white/5 py-3 text-[10px] font-black uppercase tracking-widest text-white/70 active:scale-[0.99]"
                    >
                      Показать все чеки
                    </button>
                  )}
                </div>

                <div className="space-y-3 pb-8">
                  <div className="px-1 text-[10px] font-black uppercase tracking-[0.25em] text-gray-500">
                    {calendarScreenSelectedDate
                      ? `Чеки за ${formatDate(calendarScreenSelectedDate)}`
                      : `Все чеки (${calendarScreenSales.length})`}
                  </div>

                  {calendarScreenSales.length === 0 ? (
                    <div className="rounded-[3rem] bg-white/5 p-12 text-center text-xs italic opacity-30">
                      За выбранный день чеков нет
                    </div>
                  ) : (
                    calendarScreenSales.map((sale) => (
                      <SaleCard
                        key={sale.id}
                        sale={sale}
                        onOpen={openSaleDetails}
                      />
                    ))
                  )}
                </div>
              </div>
            </div>

            <AppNav
              activeTab={activeTab}
              onDashboard={handleDashboardNav}
              onClients={handleClientsNav}
              onPrimary={handlePrimaryAction}
              onProcedures={handleProceduresNav}
              onStats={handleStatsNav}
            />
          </div>
        </div>
      )}

      {backHint && (
        <div className="fixed bottom-32 left-1/2 z-[120] -translate-x-1/2 rounded-full border border-white/10 bg-[#1E222A]/95 px-5 py-3 text-center text-[10px] font-black uppercase tracking-widest text-white shadow-2xl backdrop-blur">
          Нажмите назад ещё раз для выхода
        </div>
      )}

      {activeTab === "dashboard" && showScrollTop && (
        <button
          type="button"
          aria-label="Наверх"
          onClick={() => window.scrollTo({ top: 0, behavior: "smooth" })}
          className="fixed bottom-28 right-4 z-[110] flex h-11 w-11 items-center justify-center rounded-full border border-white/10 bg-[#1E222A]/95 text-[#A89AE0] shadow-2xl backdrop-blur-md transition active:scale-90"
        >
          <ChevronUp size={22} strokeWidth={2.5} />
        </button>
      )}

      <SaleDetailsSheet
        sale={saleDetails}
        isOpen={Boolean(saleDetails)}
        onClose={() => setSaleDetailsId(null)}
        onEdit={openEditSale}
        onDelete={requestDeleteSale}
        onRepeat={repeatSale}
        onConduct={conductSale}
      />

      <ConfirmDialog
        isOpen={confirmData.isOpen}
        onClose={() =>
          setConfirmData((prev) => ({
            ...prev,
            isOpen: false,
          }))
        }
        onConfirm={() => {
          if (typeof confirmData.onConfirm === "function") {
            confirmData.onConfirm();
          }

          setConfirmData((prev) => ({
            ...prev,
            isOpen: false,
          }));
        }}
        message={confirmData.message}
        variant={confirmData.variant}
        title={confirmData.title}
      />

      <TimePickerDialog
        isOpen={isTimePickerOpen}
        value={newSale.time}
        onClose={() => setIsTimePickerOpen(false)}
        onConfirm={(time) =>
          setNewSale((prev) => ({
            ...prev,
            time,
          }))
        }
      />

      <DatePickerDialog
        isOpen={isDatePickerOpen}
        value={newSale.date}
        onClose={() => setIsDatePickerOpen(false)}
        onConfirm={(date) =>
          setNewSale((prev) => ({
            ...prev,
            date,
          }))
        }
      />
    </div>
  );
}
