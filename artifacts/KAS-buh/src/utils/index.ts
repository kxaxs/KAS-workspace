// Utility functions for KAS-buh

import { CURRENCY, CAT_SALON, CAT_SALON_ZP, PAYROLL_TYPES } from '../constants';

// Date utilities
export const pad = (n: number): string => String(n).padStart(2, '0');

export const toISODate = (d: Date): string => {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
};

export const parseISO = (str: string | undefined): Date | null => {
  if (!str) return null;
  const parts = String(str).split('-').map(Number);
  if (!parts[0] || !parts[1] || !parts[2]) return null;
  return new Date(parts[0], parts[1] - 1, parts[2]);
};

export const todayISO = (): string => toISODate(new Date());

export const nowTime = (): string => {
  const d = new Date();
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

// Format date for display: "2024-01-15" -> "15.01.2024"
export const formatDateForDisplay = (dateStr: string | undefined): string => {
  if (!dateStr) return '';
  const [y, m, d] = String(dateStr).split('-');
  if (!d || !m || !y) return dateStr;
  return `${d}.${m}.${y}`;
};

// Format date for short display: "2024-01-15" -> "15 янв."
export const formatDateShort = (dateStr: string | undefined): string => {
  if (!dateStr) return '—';
  const months = ['янв.', 'февр.', 'мар.', 'апр.', 'мая', 'июн.', 'июл.', 'авг.', 'сент.', 'окт.', 'нояб.', 'дек.'];
  const [y, m, d] = String(dateStr).split('-').map(Number);
  if (!d || !m || !y) return '—';
  return `${d} ${months[m - 1]}`;
};

// Format date as "15 янв. 2024 г."
export const formatDateLong = (dateStr: string | undefined): string => {
  if (!dateStr) return '—';
  const months = ['января', 'февраля', 'марта', 'апреля', 'мая', 'июня', 'июля', 'августа', 'сентября', 'октября', 'ноября', 'декабря'];
  const [y, m, d] = String(dateStr).split('-').map(Number);
  if (!d || !m || !y) return formatDateForDisplay(dateStr);
  return `${d} ${months[m - 1]} ${y} г.`;
};

// Parse date from "DD.MM.YYYY" string
export const parseDMY = (str: string): string | null => {
  const m = str.match(/^(\d{2})\.(\d{2})\.(\d{4})$/);
  if (!m) return null;
  const day = parseInt(m[1], 10);
  const month = parseInt(m[2], 10);
  const year = parseInt(m[3], 10);
  if (month < 1 || month > 12 || day < 1 || day > 31) return null;
  const d = new Date(year, month - 1, day);
  if (d.getFullYear() !== year || d.getMonth() !== month - 1 || d.getDate() !== day) return null;
  return `${year}-${pad(month)}-${pad(day)}`;
};

// Calendar utilities
export const getMonthDays = (year: number, month: number): (string | null)[] => {
  const firstDay = (new Date(year, month, 1).getDay() + 6) % 7; // Mon=0
  const daysInMonth = new Date(year, month + 1, 0).getDate();
  const totalCells = Math.ceil((firstDay + daysInMonth) / 7) * 7;
  const days: (string | null)[] = [];
  for (let i = 0; i < firstDay; i++) days.push(null);
  for (let d = 1; d <= daysInMonth; d++) days.push(`${year}-${pad(month + 1)}-${pad(d)}`);
  while (days.length < totalCells) days.push(null);
  return days;
};

export const getCalendarMonthDays = (date: Date): string[] => {
  const year = date.getFullYear();
  const month = date.getMonth();
  const firstDay = (new Date(year, month, 1).getDay() + 6) % 7;
  const daysInMonth = new Date(year, month + 1, 0).getDate();
  const totalCells = Math.ceil((firstDay + daysInMonth) / 7) * 7;
  return Array.from({ length: totalCells }, (_, i) => {
    const d = i - firstDay + 1;
    if (d < 1 || d > daysInMonth) return '';
    return `${year}-${pad(month + 1)}-${pad(d)}`;
  });
};

export const WEEKDAY_LABELS = ['П', 'В', 'С', 'Ч', 'П', 'С', 'В'];
export const MONTH_LABELS = ['Январь', 'Февраль', 'Март', 'Апрель', 'Май', 'Июнь', 'Июль', 'Август', 'Сентябрь', 'Октябрь', 'Ноябрь', 'Декабрь'];

// Generate a unique ID (used for receipt ID from date/time)
export const generateId = (): string => {
  const d = new Date();
  const datePart = `${pad(d.getDate())}.${pad(d.getMonth() + 1)}.${String(d.getFullYear()).slice(-2)}`;
  const timePart = `${pad(d.getHours())}.${pad(d.getMinutes())}`;
  return `${datePart}-${timePart}.json`;
};

// Android native save
export const NATIVE_SAVE_RESULT_EVENT = 'kas-native-save-result';

export interface AndroidExporter {
  saveText: (content: string, filename: string, mimeType: string, requestId: string) => void;
}

export const getAndroidExporter = (): AndroidExporter | null => {
  if (typeof window === 'undefined') return null;
  return (window as unknown as { KasAndroidExporter?: AndroidExporter }).KasAndroidExporter ?? null;
};

export const isNativePlatform = (): boolean => {
  return !!(window as unknown as { Capacitor?: { isNativePlatform?: () => boolean } }).Capacitor?.isNativePlatform?.();
};

export const nativeSaveFile = (content: string, filename: string, mimeType: string): Promise<boolean> => {
  const exporter = getAndroidExporter();
  if (!exporter) return Promise.resolve(false);

  return new Promise((resolve, reject) => {
    const requestId = `${Date.now()}-${Math.random().toString(36).slice(2)}`;
    let settled = false;

    const cleanup = () => {
      window.removeEventListener(NATIVE_SAVE_RESULT_EVENT, handler);
      clearTimeout(timer);
    };

    const handler = (e: Event) => {
      const detail = (e as CustomEvent)?.detail as { requestId: string; ok?: boolean; cancelled?: boolean; message?: string } | undefined;
      if (detail?.requestId !== requestId) return;
      cleanup();
      settled = true;
      if (detail?.ok || detail?.cancelled) resolve(detail?.ok ?? false);
      else reject(new Error(detail?.message || 'Failed to save file'));
    };

    const timer = setTimeout(() => {
      if (!settled) {
        cleanup();
        reject(new Error('Android save timeout'));
      }
    }, 60000);

    window.addEventListener(NATIVE_SAVE_RESULT_EVENT, handler);
    try {
      exporter.saveText(content, filename, mimeType, requestId);
    } catch (err) {
      cleanup();
      reject(err);
    }
  });
};

// Sale calculations
export const calcTurnover = (sale: import('../types').Sale): number => {
  if (sale.category !== CAT_SALON) return 0;
  return (sale.items || []).reduce((sum, item) => sum + Number(item.actualPrice || item.price || 0), 0);
};

export const calcAccrual = (sale: import('../types').Sale): number => {
  if (sale.category !== CAT_SALON) return 0;
  return (sale.items || []).reduce((sum, item) => sum + Number(item.income || 0), 0);
};

export const calcTips = (sale: import('../types').Sale): number => {
  if ([CAT_SALON, CAT_SALON_ZP].includes(sale.category)) return Number(sale.tips || 0);
  return 0;
};

export const calcManualIncome = (sale: import('../types').Sale): number => {
  if ([CAT_SALON, CAT_SALON_ZP].includes(sale.category)) return 0;
  return Number(sale.manualIncome || 0);
};

// income = tips (salon/salonZP) or manualIncome (home/kalym)
export const calcIncome = (sale: import('../types').Sale): number => {
  if ([CAT_SALON, CAT_SALON_ZP].includes(sale.category)) return calcTips(sale);
  return calcManualIncome(sale);
};

// For salon-zp: income = tips; for others: income = turnover (home/kalym) or accrual (salon)
export const calcEffectiveIncome = (sale: import('../types').Sale): number => {
  if (sale.category === CAT_SALON_ZP) return calcTips(sale);
  if (sale.category !== CAT_SALON) return calcManualIncome(sale);
  return calcTurnover(sale) || calcTips(sale);
};

// Get payroll label
export const getPayrollLabel = (id: string): string => {
  return PAYROLL_TYPES.find(p => p.id === id)?.label ?? PAYROLL_TYPES[0].label;
};

// Date to Date object from sale
export const saleDateToDate = (sale: import('../types').Sale | undefined): Date => {
  const d = parseISO(sale?.date) || new Date(0);
  const [h, m] = String(sale?.time || '00:00').split(':').map(Number);
  d.setHours(h || 0, m || 0, 0, 0);
  return d;
};

// Sort sales by date/time descending
export const sortSalesByDate = <T extends { date?: string; time?: string }>(arr: T[]): T[] => {
  return [...arr].sort((a, b) => saleDateToDate(a as unknown as import('../types').Sale).getTime() - saleDateToDate(b as unknown as import('../types').Sale).getTime());
};

// Get first date a client appeared (from sales)
export const getClientFirstDate = (clientName: string, sales: import('../types').Sale[]): string => {
  const dates = sales
    .filter(s => s.clientName === clientName && s.date)
    .map(s => s.date as string)
    .sort();
  return dates[0] || todayISO();
};

// Normalize sale with defaults
export const normalizeSale = (raw: unknown, index: number): import('../types').Sale => {
  const d = raw as Partial<import('../types').Sale>;
  const isSalon = (d as import('../types').Sale).category === CAT_SALON;
  return {
    id: d.id ?? Date.now() + index,
    clientName: d.clientName ?? '',
    date: d.date ?? todayISO(),
    time: d.time ?? '00:00',
    category: d.category ?? CAT_SALON,
    items: Array.isArray(d.items) ? d.items : [],
    manualIncome: d.manualIncome ?? '',
    tips: String(d.tips ?? 0),
    notes: d.notes ?? '',
    isDeferred: !!d.isDeferred,
    isCompleted: !!d.isCompleted,
    payrollType: d.payrollType ?? 'advance',
    tempProcName: d.tempProcName ?? '',
    tempProcPrice: d.tempProcPrice ?? '',
    tempProcIncome: d.tempProcIncome ?? '',
    salonExtraType: d.salonExtraType ?? 'tips',
  };
};

export const normalizeClient = (raw: import('../types').Sale | import('../types').Client, sales: import('../types').Sale[]): import('../types').Client => {
  const d = raw as Partial<import('../types').Client>;
  return {
    id: d.id ?? Date.now(),
    name: d.name ?? (d as import('../types').Sale).clientName ?? '',
    notes: d.notes ?? '',
    registeredAt: d.registeredAt ?? getClientFirstDate(String(d.name ?? (d as import('../types').Sale).clientName), sales),
  };
};

export const normalizeProcedure = (raw: unknown, index: number): import('../types').Procedure => {
  const d = raw as Partial<import('../types').Procedure>;
  return {
    id: d.id ?? Date.now() + index,
    name: d.name ?? '',
    price: d.price ?? '',
    income: d.income ?? '',
    recalcFrom: d.recalcFrom,
  };
};

// Date range label
export const formatDateRange = (mode: string, start: string | undefined, end: string | undefined): string => {
  if (mode === 'day') return start ? formatDateForDisplay(start) : 'День не выбран';
  if (mode === 'month') {
    const now = new Date();
    const start = new Date(now.getFullYear(), now.getMonth(), 1);
    const endDate = new Date(now.getFullYear(), now.getMonth() + 1, 0);
    return `${formatDateForDisplay(toISODate(start))} - ${formatDateForDisplay(toISODate(endDate))}`;
  }
  if (mode === 'year') {
    const y = new Date().getFullYear();
    return `01.01.${y} - 31.12.${y}`;
  }
  if (!start || !end) return 'Период не выбран';
  return `${formatDateForDisplay(start)} - ${formatDateForDisplay(end)}`;
};

// Notification ID hash
export const calcNotificationId = (id: string | number): number => {
  return Math.abs(String(id).split('').reduce((h, ch) => (h << 5) - h + ch.charCodeAt(0) | 0, 0)) % 999000 + 1;
};

// App exit
export const appExit = (): void => {
  const nf = (window as unknown as { CapacitorPlugins?: unknown }).CapacitorPlugins;
  const exitApp = (nf as { exitApp?: () => void })?.exitApp;
  if (exitApp) { try { exitApp(); return; } catch {} }

  const app = (navigator as { app?: { exitApp?: () => void } }).app;
  if (app?.exitApp) { try { app.exitApp(); return; } catch {} }

  try { window.close(); } catch {}
  if (window.history.length > 1) window.history.back();
};

// Deferred payment preference
export const isDeferredPayment = (): boolean => {
  try { return localStorage.getItem('kas_deferred_pref') === '1'; } catch { return false; }
};
