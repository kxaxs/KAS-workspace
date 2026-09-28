// Bottom Navigation Bar Component

import React from 'react';

interface BottomNavProps {
  activeTab: string;
  onDashboard: () => void;
  onClients: () => void;
  onPrimary: () => void;
  onProcedures: () => void;
  onStats: () => void;
}

const BottomNav: React.FC<BottomNavProps> = ({ activeTab, onDashboard, onClients, onPrimary, onProcedures, onStats }) => {
  const tabs = [
    { id: 'dashboard', label: 'Главная', icon: LayoutDashboardIcon, onClick: onDashboard },
    { id: 'clients', label: 'Клиенты', icon: UsersIcon, onClick: onClients },
    { id: 'primary', label: 'Новый', icon: PlusIcon, onClick: onPrimary, primary: true },
    { id: 'procedures', label: 'Услуги', icon: ScissorsIcon, onClick: onProcedures },
    { id: 'stats', label: 'Статистика', icon: ChartIcon, onClick: onStats },
  ];

  return (
    <nav className="fixed bottom-0 left-0 right-0 z-[100] border-t border-white/5 bg-[#0F1115]/95 backdrop-blur-lg">
      <div className="mx-auto flex max-w-lg items-center justify-around px-4 py-2">
        {tabs.map(tab => {
          const isActive = activeTab === tab.id || (activeTab === 'dashboard' && tab.id === 'dashboard');
          if (tab.primary) {
            return (
              <button
                key={tab.id}
                type="button"
                onClick={tab.onClick}
                className="relative -mt-6 flex h-14 w-14 items-center justify-center rounded-full bg-[#6B5BAE] shadow-lg shadow-[#6B5BAE]/40 active:scale-90"
              >
                <PlusIcon className="h-7 w-7 text-white" />
              </button>
            );
          }
          return (
            <button
              key={tab.id}
              type="button"
              onClick={tab.onClick}
              className={`flex flex-col items-center gap-0.5 px-2 py-1 ${
                isActive ? 'text-[#C8B6FF]' : 'text-white/40'
              }`}
            >
              <tab.icon className="h-5 w-5" />
              <span className="text-[9px] font-black uppercase tracking-wider">{tab.label}</span>
            </button>
          );
        })}
      </div>
    </nav>
  );
};

// Inline icon components (lucide-style SVGs)
const LayoutDashboardIcon: React.FC<{ className?: string }> = ({ className }) => (
  <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
    <rect x="3" y="3" width="7" height="9" rx="1"/><rect x="14" y="3" width="7" height="5" rx="1"/><rect x="14" y="12" width="7" height="9" rx="1"/><rect x="3" y="16" width="7" height="5" rx="1"/>
  </svg>
);

const UsersIcon: React.FC<{ className?: string }> = ({ className }) => (
  <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
    <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M16 3.128a4 4 0 0 1 0 7.744"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/>
  </svg>
);

const PlusIcon: React.FC<{ className?: string }> = ({ className }) => (
  <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
    <path d="M5 12h14"/><path d="M12 5v14"/>
  </svg>
);

const ScissorsIcon: React.FC<{ className?: string }> = ({ className }) => (
  <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
    <circle cx="6" cy="6" r="3"/><path d="M8.12 8.12 12 12"/><path d="M20 4 8.12 15.88"/><circle cx="6" cy="18" r="3"/><path d="M14.8 14.8 20 20"/>
  </svg>
);

const ChartIcon: React.FC<{ className?: string }> = ({ className }) => (
  <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
    <path d="M3 3v16a2 2 0 0 0 2 2h16"/><path d="M18 17V9"/><path d="M13 17V5"/><path d="M8 17v-3"/>
  </svg>
);

export default BottomNav;