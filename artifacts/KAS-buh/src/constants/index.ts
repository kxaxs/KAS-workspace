// App constants for KAS-buh

export const APP_STORAGE_PREFIX = 'kas_buhgalteriya_v3';

// Category names
export const CAT_SALON = 'Салон услуги';
export const CAT_SALON_ZP = 'Салон зп';
export const CAT_SALON_SHORT = 'Салон';
export const CAT_HOME = 'Домашние';
export const CAT_KALYM = 'Калым';

export const CATEGORIES = [CAT_SALON, CAT_SALON_ZP, CAT_HOME, CAT_KALYM] as const;
export const MANUAL_INCOME_CATEGORIES = [CAT_SALON, CAT_HOME, CAT_KALYM] as const;

export const CATEGORY_COLORS: Record<string, string> = {
  [CAT_SALON]: '#6B5BAE',
  [CAT_HOME]: '#10B981',
  [CAT_KALYM]: '#F59E0B',
};

export const CURRENCY = '₽';

// Payroll types
export interface PayrollTypeOption {
  id: string;
  label: string;
}

export const PAYROLL_TYPES: PayrollTypeOption[] = [
  { id: 'advance', label: 'Аванс' },
  { id: 'salary', label: 'ЗП' },
  { id: 'vacation', label: 'Отпускные' },
  { id: 'sickLeave', label: 'Больничный' },
  { id: 'payout', label: 'Выплата' },
];

// Tab configuration
export const TABS = ['dashboard', 'clients', 'procedures', 'stats'] as const;
export const TABS_WITH_SETTINGS = [...TABS, 'settings'] as const;

// Storage keys
export const STORAGE_KEYS = {
  SALES: `${APP_STORAGE_PREFIX}_sales`,
  PROCEDURES: `${APP_STORAGE_PREFIX}_procedures`,
  CLIENTS: `${APP_STORAGE_PREFIX}_clients`,
  NOTIF_ENABLED: 'kas_notif_enabled',
  NOTIF_MINUTES: 'kas_notif_minutes',
  DEFERRED_PREF: 'kas_deferred_pref',
  RECENT_PROCS: 'kas_recent_procs',
  SC_MODE: 'kas_sc_mode',
} as const;

// Layout constants
export const HEADER_HEIGHT_PX = 70;
export const BOTTOM_NAV_HEIGHT_PX = 80;
export const BOTTOM_SHEET_MAX_HEIGHT_PX = 500;