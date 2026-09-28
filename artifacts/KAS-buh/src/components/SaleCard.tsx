// Sale Card Component - displays a single receipt/receipt card in lists

import React from 'react';
import { formatDateForDisplay, getPayrollLabel, calcTurnover, calcAccrual, calcTips, calcEffectiveIncome } from '../utils';
import { CATEGORY_COLORS, CURRENCY, CAT_SALON, CAT_SALON_ZP } from '../constants';
import type { Sale } from '../types';

interface SaleCardProps {
  sale: Sale;
  onOpen: (sale: Sale) => void;
  clientNote?: string;
  nowTick?: number;
  showBorderAccents?: boolean;
  compact?: boolean;
}

const SaleCard: React.FC<SaleCardProps> = ({ sale, onOpen, clientNote, compact = false }) => {
  const turnover = calcTurnover(sale);
  const accrual = calcAccrual(sale);
  const tips = calcTips(sale);
  const income = calcEffectiveIncome(sale);

  const clientName = sale.clientName?.trim() ||
    (sale.category === CAT_SALON_ZP ? getPayrollLabel(sale.payrollType || sale.salonExtraType || '') : 'Без клиента');

  // Color coding for left/right borders
  const getBorderColor = (): string => {
    const colors: Record<string, string> = {
      [CAT_SALON]: '#6B5BAE',
      [CAT_SALON_ZP]: '#38BDF8',
    };
    if (sale.category === CAT_SALON && Number(sale.tips || 0) > 0) return colors[CAT_SALON];
    return colors[sale.category] || 'rgba(255,255,255,0.1)';
  };

  const leftColor = getBorderColor();
  const rightColor = sale.category === CAT_SALON && Number(sale.tips || 0) > 0 ? '#F472B6' : leftColor;

  if (compact) {
    return (
      <button
        type="button"
        onClick={() => onOpen(sale)}
        className="w-full rounded-[2rem] bg-[#15181E] px-4 py-2.5 text-left active:scale-[0.99]"
        style={{
          border: '1px solid rgba(255,255,255,0.05)',
          borderLeftColor: leftColor,
          borderRightColor: rightColor,
          borderLeftWidth: 3,
          borderRightWidth: 3,
        }}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <div className="text-sm font-black leading-tight text-white">{clientName}</div>
            <div className="mt-0.5 text-[10px] font-black uppercase leading-tight tracking-wider text-gray-500">
              {formatDateForDisplay(sale.date)} &middot; {sale.time}
            </div>
            <div className="mt-0.5 text-[10px] font-black uppercase leading-tight tracking-widest text-gray-600">
              {sale.category}
            </div>
          </div>

          <div className="text-right">
            <div className="flex items-baseline justify-end gap-2">
              <span className="text-[10px] font-bold uppercase leading-tight text-white/35">
                {sale.category === CAT_SALON ? 'Оборот' : 'Доход'}
              </span>
              <span className={`whitespace-nowrap font-mono text-lg font-black leading-tight ${
                sale.category === CAT_SALON ? 'text-white' : 'text-[#6B5BAE]'
              }`}>
                {turnover > 0 ? `${turnover.toLocaleString()} ${CURRENCY}` : `${income.toLocaleString()} ${CURRENCY}`}
              </span>
            </div>
            {sale.category === CAT_SALON && (
              <div className="mt-1 flex items-baseline justify-end gap-2 border-t border-white/5 pt-1">
                <span className="text-[10px] font-bold uppercase leading-tight text-white/35">Начисление</span>
                <span className="whitespace-nowrap font-mono text-lg font-black leading-tight text-[#6B5BAE]">
                  {accrual.toLocaleString()} {CURRENCY}
                </span>
              </div>
            )}
          </div>
        </div>
      </button>
    );
  }

  return (
    <button
      type="button"
      onClick={() => onOpen(sale)}
      className="w-full rounded-[2rem] bg-[#15181E] px-4 py-3 text-left active:scale-[0.99]"
      style={{
        border: '1px solid rgba(255,255,255,0.05)',
        borderLeftColor: leftColor,
        borderRightColor: rightColor,
        borderLeftWidth: 3,
        borderRightWidth: 3,
      }}
    >
      <div className="flex items-start justify-between gap-3">
        <div className="flex-1">
          <div className="flex items-center gap-2">
            <span className="text-sm font-black text-white">{clientName}</span>
            {sale.isDeferred && (
              <span className="rounded bg-sky-400/20 px-1.5 py-0.5 text-[9px] font-black uppercase text-sky-300">отложен</span>
            )}
          </div>
          <div className="mt-0.5 text-[10px] font-black uppercase tracking-wider text-gray-500">
            {formatDateForDisplay(sale.date)} &middot; {sale.time} &middot; {sale.category}
          </div>
          {clientNote && (
            <div className="mt-1 text-[10px] italic text-white/40 line-clamp-1">{clientNote}</div>
          )}
          {sale.notes && (
            <div className="mt-1 text-[10px] italic text-white/30 line-clamp-1">{sale.notes}</div>
          )}
        </div>

        <div className="text-right">
          <div className="whitespace-nowrap font-mono text-sm font-black text-[#6B5BAE]">
            +{income.toLocaleString()} {CURRENCY}
          </div>
          {turnover > 0 && (
            <div className="whitespace-nowrap mt-0.5 font-mono text-[10px] text-white/40">
              {turnover.toLocaleString()} {CURRENCY}
            </div>
          )}
          {tips > 0 && (
            <div className="whitespace-nowrap mt-0.5 font-mono text-[10px] text-emerald-400/70">
              +{tips.toLocaleString()} {CURRENCY} чаевые
            </div>
          )}
        </div>
      </div>
    </button>
  );
};

export default SaleCard;