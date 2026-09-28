// Time Picker Modal Component

import React, { useState, useEffect, useRef } from 'react';
import { pad } from '../utils';

interface TimePickerModalProps {
  isOpen: boolean;
  value: string;
  onClose: () => void;
  onConfirm: (time: string) => void;
}

const TimePickerModal: React.FC<TimePickerModalProps> = ({ isOpen, value, onClose, onConfirm }) => {
  const [mode, setMode] = useState<'hour' | 'minute'>('hour');
  const [hour, setHour] = useState(0);
  const [minute, setMinute] = useState(0);
  const circleRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!isOpen) return;
    const [h, m] = (value || '00:00').split(':').map(Number);
    setHour(isNaN(h) ? 0 : h);
    setMinute(isNaN(m) ? 0 : m);
    setMode('hour');
  }, [isOpen, value]);

  if (!isOpen) return null;

  const SIZE = 280;
  const CENTER = SIZE / 2;
  const R_OUTER = 118;
  const R_INNER = 78;

  // Hour markers
  const hourMarkers = Array.from({ length: 24 }, (_, i) => {
    const isPM = i >= 12;
    const r = isPM ? R_OUTER : R_INNER;
    const angle = (i % 12) / 12 * Math.PI * 2 - Math.PI / 2;
    return {
      value: i,
      x: CENTER + r * Math.cos(angle),
      y: CENTER + r * Math.sin(angle),
    };
  });

  // Minute markers
  const minuteMarkers = Array.from({ length: 12 }, (_, i) => {
    const angle = i / 12 * Math.PI * 2 - Math.PI / 2;
    return {
      value: i * 5,
      x: CENTER + R_INNER * Math.cos(angle),
      y: CENTER + R_INNER * Math.sin(angle),
    };
  });

  const markers = mode === 'hour' ? hourMarkers : minuteMarkers;
  const selectedValue = mode === 'hour' ? hour : minute;

  const selectedMarker = mode === 'hour'
    ? hourMarkers.find(m => m.value === hour)
    : minuteMarkers.find(m => m.value === minute);

  const handlePointerMove = (e: React.PointerEvent) => {
    if (!circleRef.current) return;
    const rect = circleRef.current.getBoundingClientRect();
    const ex = e.clientX - rect.left - CENTER;
    const ey = e.clientY - rect.top - CENTER;
    const angle = (Math.atan2(ey, ex) + Math.PI / 2 + Math.PI * 2) % (Math.PI * 2);

    if (mode === 'hour') {
      const dist = Math.hypot(ex, ey);
      const isPM = dist < (R_OUTER + R_INNER) / 2;
      const raw = Math.round(angle / (Math.PI * 2) * 12) % 12;
      setHour((isPM ? 12 : 0) + raw);
    } else {
      const mins = Math.round(angle / (Math.PI * 2) * 60) % 60;
      setMinute(mins);
    }
  };

  const handleConfirm = () => {
    const time = `${pad(hour)}:${pad(minute)}`;
    onConfirm(time);
    onClose();
  };

  return (
    <div className="app-modal-overlay fixed inset-0 z-[250] flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm" onClick={onClose}>
      <div className="app-modal-card w-full max-w-sm rounded-[2rem] bg-[#22202A] p-6 shadow-2xl" onClick={e => e.stopPropagation()}>
        <div className="mb-4 text-sm font-bold text-white/80">Время</div>

        <div className="mb-6 flex items-center gap-2">
          <button type="button" onClick={() => setMode('hour')}
            className={`flex h-20 flex-1 items-center justify-center rounded-2xl text-5xl font-light tabular-nums transition ${
              mode === 'hour' ? 'bg-[#6B5BAE] text-white shadow-lg' : 'bg-white/10 text-white/85'
            }`}>
            {pad(hour)}
          </button>
          <span className="text-4xl font-light text-white/70">:</span>
          <button type="button" onClick={() => setMode('minute')}
            className={`flex h-20 flex-1 items-center justify-center rounded-2xl text-5xl font-light tabular-nums transition ${
              mode === 'minute' ? 'bg-[#6B5BAE] text-white shadow-lg' : 'bg-white/10 text-white/85'
            }`}>
            {pad(minute)}
          </button>
        </div>

        <div className="flex justify-center">
          <div
            ref={circleRef}
            className="relative touch-none select-none rounded-full bg-white/5"
            style={{ width: SIZE, height: SIZE }}
            onPointerDown={handlePointerMove}
            onPointerMove={e => e.buttons === 1 && handlePointerMove(e)}
            onPointerUp={() => mode === 'hour' && setMode('minute')}
            onPointerCancel={() => mode === 'hour' && setMode('minute')}
          >
            <svg className="pointer-events-none absolute inset-0" width={SIZE} height={SIZE}>
              <circle cx={CENTER} cy={CENTER} r={3} fill="#C8B6FF"/>
              {selectedMarker && (
                <>
                  <line x1={CENTER} y1={CENTER} x2={selectedMarker.x} y2={selectedMarker.y} stroke="#C8B6FF" strokeWidth={2}/>
                  <circle cx={selectedMarker.x} cy={selectedMarker.y} r={22} fill="#C8B6FF"/>
                </>
              )}
            </svg>

            {markers.map(marker => (
              <div
                key={`${mode}-${marker.value}`}
                className={`pointer-events-none absolute flex items-center justify-center ${
                  marker.value === selectedValue ? 'font-bold text-[#1A1620]' : 'text-white/85'
                }`}
                style={{ width: 36, height: 36, left: marker.x - 18, top: marker.y - 18 }}
              >
                {mode === 'hour' ? marker.value : pad(marker.value)}
              </div>
            ))}
          </div>
        </div>

        <div className="mt-6 flex items-center justify-end gap-6">
          <button type="button" onClick={onClose} className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]">Отменить</button>
          <button type="button" onClick={handleConfirm} className="text-sm font-bold uppercase tracking-wider text-[#C8B6FF]">Ок</button>
        </div>
      </div>
    </div>
  );
};

export default TimePickerModal;