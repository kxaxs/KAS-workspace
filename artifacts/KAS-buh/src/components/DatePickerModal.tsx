// Date Picker Modal Component

import React, { useState, useEffect } from 'react';
import { formatDateForDisplay, parseDMY, getCalendarMonthDays, WEEKDAY_LABELS, MONTH_LABELS } from '../utils';

interface DatePickerModalProps {
  isOpen: boolean;
  value: string;
  onClose: () => void;
  onConfirm: (date: string) => void;
}

const DatePickerModal: React.FC<DatePickerModalProps> = ({ isOpen, value, onClose, onConfirm }) => {
  const [date, setDate] = useState('');
  const [year, setYear] = useState(new Date().getFullYear());
  const [month, setMonth] = useState(new Date().getMonth());
  const [mode, setMode] = useState<'calendar' | 'text'>('calendar');
  const [textValue, setTextValue] = useState('');
  const [textError, setTextError] = useState(false);

  useEffect(() => {
    if (!isOpen) return;
    const initial = value || new Date().toISOString().slice(0, 10);
    setDate(initial);
    const [y, m] = initial.split('-').map(Number);
    setYear(y);
    setMonth(m - 1);
    setMode('calendar');
    setTextValue(formatDateForDisplay(initial));
    setTextError(false);
  }, [isOpen, value]);

  if (!isOpen) return null;

  const days = getCalendarMonthDays(new Date(year, month, 1));
  const firstDayOffset = (new Date(year, month, 1).getDay() + 6) % 7;

  const selectDay = (d: number) => {
    const iso = `${year}-${String(month + 1).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
    setDate(iso);
    setTextValue(formatDateForDisplay(iso));
    setMode('text');
  };

  const prevMonth = () => {
    if (month === 0) { setMonth(11); setYear(y => y - 1); }
    else setMonth(m => m - 1);
  };

  const nextMonth = () => {
    if (month === 11) { setMonth(0); setYear(y => y + 1); }
    else setMonth(m => m + 1);
  };

  const applyText = () => {
    const iso = parseDMY(textValue);
    if (iso) {
      setDate(iso);
      const [y, m] = iso.split('-').map(Number);
      setYear(y);
      setMonth(m - 1);
      setTextError(false);
    } else {
      setTextError(true);
    }
  };

  const handleConfirm = () => {
    let result = date;
    if (mode === 'text') {
      const iso = parseDMY(textValue);
      if (!iso) { setTextError(true); return; }
      result = iso;
    }
    onConfirm(result);
    onClose();
  };

  const selectedDay = (() => {
    const [y, m, d] = date.split('-').map(Number);
    return y === year && m - 1 === month ? d : null;
  })();

  return (
    <div className="app-modal-overlay fixed inset-0 z-[250] flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm" onClick={onClose}>
      <div className="app-modal-card w-full max-w-sm rounded-[2rem] bg-[#22202A] p-6 shadow-2xl" onClick={e => e.stopPropagation()}>
        <div className="mb-2 text-sm font-bold text-white/80">Выберите дату</div>

        <div className="flex items-center justify-between border-b border-white/10 pb-4">
          <div className="text-3xl font-light text-white">
            {MONTH_LABELS[month]} {year}
          </div>
          <button type="button" onClick={() => mode === 'calendar' ? applyText() : setMode('calendar')}
            className="flex h-10 w-10 items-center justify-center rounded-full text-[#C8B6FF] hover:bg-white/5">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              {mode === 'calendar' ? <><path d="M12 20h9"/><path d="M16.5 3.5a2.121 2.121 0 1 1 3 3L7 19l-4 1 1-4 12.5-12.5z"/></> : <><rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/></>}
            </svg>
          </button>
        </div>

        {mode === 'calendar' ? (
          <div>
            <div className="mt-3 flex items-center justify-between">
              <div className="text-sm font-bold text-white/85">{MONTH_LABELS[month]} {year} г.</div>
              <div className="flex items-center gap-2">
                <button type="button" onClick={prevMonth} className="flex h-9 w-9 items-center justify-center rounded-full text-white/85 hover:bg-white/5">
                  <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round"><polyline points="15 18 9 12 15 6"/></svg>
                </button>
                <button type="button" onClick={nextMonth} className="flex h-9 w-9 items-center justify-center rounded-full text-white/85 hover:bg-white/5">
                  <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
                </button>
              </div>
            </div>

            <div className="mt-3 grid grid-cols-7 gap-y-0.5 text-center text-xs font-bold text-white/55">
              {WEEKDAY_LABELS.map((label, i) => <div key={i} className="py-2">{label}</div>)}
            </div>

            <div className="grid grid-cols-7 gap-y-0.5 text-center">
              {days.map((dayStr, i) => {
                if (!dayStr) return <div key={i} className="h-11"/>;
                const day = parseInt(dayStr.split('-')[2], 10);
                const isSelected = day === selectedDay;
                return (
                  <button key={i} type="button" onClick={() => selectDay(day)}
                    className={`mx-auto flex h-11 w-11 items-center justify-center rounded-full text-base transition ${
                      isSelected ? 'bg-[#C8B6FF] font-bold text-[#1A1620]' : 'text-white hover:bg-white/5'
                    }`}>
                    {day}
                  </button>
                );
              })}
            </div>
          </div>
        ) : (
          <div className="mt-6">
            <div className={`relative rounded-md border-2 px-4 pb-3 pt-5 ${textError ? 'border-red-400' : 'border-[#C8B6FF]'}`}>
              <span className={`absolute -top-2.5 left-3 bg-[#22202A] px-1 text-xs ${textError ? 'text-red-400' : 'text-[#C8B6FF]'}`}>Дата</span>
              <input
                data-form-type="other" data-lpignore="true" data-1p-ignore="true"
                autoComplete="off" autoCorrect="off" autoCapitalize="off" spellCheck={false}
                type="text" inputMode="numeric" placeholder="ДД.ММ.ГГГГ"
                value={textValue}
                onChange={e => { setTextValue(e.target.value); setTextError(false); }}
                className="w-full bg-transparent text-2xl font-light text-white outline-none"
                autoFocus
              />
            </div>
            {textError && <div className="mt-2 text-xs text-red-400">Неверный формат даты</div>}
          </div>
        )}

        <div className="mt-6 flex items-center justify-end gap-6">
          <button type="button" onClick={onClose} className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]">Отмена</button>
          <button type="button" onClick={handleConfirm} className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]">Ок</button>
        </div>
      </div>
    </div>
  );
};

export default DatePickerModal;