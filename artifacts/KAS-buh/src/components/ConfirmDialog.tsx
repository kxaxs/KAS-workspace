// Confirm Dialog Component

import React from 'react';

interface ConfirmDialogProps {
  isOpen: boolean;
  title?: string;
  message: string;
  variant?: 'default' | 'delete' | 'save';
  onClose: () => void;
  onConfirm: () => void;
}

const ConfirmDialog: React.FC<ConfirmDialogProps> = ({ isOpen, title, message, variant = 'default', onClose, onConfirm }) => {
  if (!isOpen) return null;

  const isDelete = variant === 'delete';

  return (
    <div className="fixed inset-0 z-[200] flex items-center justify-center bg-black/60 p-4">
      <div className="w-full max-w-sm rounded-[2rem] bg-[#1E222A] p-6 shadow-2xl">
        <div className="mb-1 text-sm font-black uppercase tracking-widest text-white/60">{title || 'Подтверждение'}</div>
        <div className="mb-6 text-base font-bold text-white">{message}</div>
        <div className="flex justify-end gap-3">
          <button
            type="button"
            onClick={onClose}
            className="rounded-full bg-white/5 px-5 py-2.5 text-sm font-bold uppercase tracking-wider text-white/70"
          >
            Отмена
          </button>
          <button
            type="button"
            onClick={() => { onConfirm(); onClose(); }}
            className={`rounded-full px-5 py-2.5 text-sm font-bold uppercase tracking-wider active:scale-95 ${
              isDelete
                ? 'bg-red-500/80 text-white'
                : 'bg-[#6B5BAE] text-white'
            }`}
          >
            {isDelete ? 'Удалить' : 'Подтвердить'}
          </button>
        </div>
      </div>
    </div>
  );
};

export default ConfirmDialog;