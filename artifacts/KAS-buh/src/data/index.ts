// Data management hooks - useSales, useProcedures, useClients

import { useState, useEffect, useCallback } from 'react';
import { STORAGE_KEYS } from '../constants';
import {
  normalizeSale,
  normalizeClient,
  normalizeProcedure,
  isDeferredPayment,
} from '../utils';
import type { Sale, Client, Procedure } from '../types';

// Global app state singleton for Capacitor back button handling
let _globalExitCounter = 0;
let _globalScrollTop = 0;
let _globalShowScrollTop = false;

export const getGlobalExitCounter = () => _globalExitCounter;
export const setGlobalExitCounter = (v: number) => { _globalExitCounter = v; };
export const getGlobalScrollTop = () => _globalScrollTop;
export const setGlobalScrollTop = (v: number) => { _globalScrollTop = v; };
export const getGlobalShowScrollTop = () => _globalShowScrollTop;
export const setGlobalShowScrollTop = (v: boolean) => { _globalShowScrollTop = v; };

// Load data from localStorage
export const loadData = () => {
  if (typeof window === 'undefined') return { sales: [], procedures: [], clients: [] };
  try {
    const salesRaw = localStorage.getItem(STORAGE_KEYS.SALES);
    const procRaw = localStorage.getItem(STORAGE_KEYS.PROCEDURES);
    const clientsRaw = localStorage.getItem(STORAGE_KEYS.CLIENTS);

    const sales = salesRaw ? JSON.parse(salesRaw) : [];
    const procedures = procRaw ? JSON.parse(procRaw) : [];
    const clients = clientsRaw ? JSON.parse(clientsRaw) : [];

    return {
      sales: sales.map((s: unknown, i: number) => normalizeSale(s, i)),
      procedures: procedures.map((p: unknown, i: number) => normalizeProcedure(p, i)),
      clients: clients.map((c: unknown, i: number) => normalizeClient(c as Client, sales)),
    };
  } catch (err) {
    console.error('[KAS] Data load error:', err);
    return { sales: [], procedures: [], clients: [] };
  }
};

// Save helpers
export const saveSales = (sales: Sale[]) => {
  try {
    localStorage.setItem(STORAGE_KEYS.SALES, JSON.stringify(sales));
  } catch (err) { console.error('[KAS] Save sales error:', err); }
};

export const saveProcedures = (procedures: Procedure[]) => {
  try {
    localStorage.setItem(STORAGE_KEYS.PROCEDURES, JSON.stringify(procedures));
  } catch (err) { console.error('[KAS] Save procedures error:', err); }
};

export const saveClients = (clients: Client[]) => {
  try {
    localStorage.setItem(STORAGE_KEYS.CLIENTS, JSON.stringify(clients));
  } catch (err) { console.error('[KAS] Save clients error:', err); }
};

// useSales hook
export function useSales(initialSales: Sale[], onSalesChange: (sales: Sale[]) => void) {
  const [sales, setSales] = useState<Sale[]>(initialSales);

  const addSale = useCallback((sale: Sale) => {
    setSales(prev => {
      const updated = [sale, ...prev];
      onSalesChange(updated);
      return updated;
    });
  }, [onSalesChange]);

  const updateSale = useCallback((id: string | number, updates: Partial<Sale>) => {
    setSales(prev => {
      const updated = prev.map(s => s.id === id ? { ...s, ...updates } : s);
      onSalesChange(updated);
      return updated;
    });
  }, [onSalesChange]);

  const deleteSale = useCallback((id: string | number) => {
    setSales(prev => {
      const updated = prev.filter(s => s.id !== id);
      onSalesChange(updated);
      return updated;
    });
  }, [onSalesChange]);

  return { sales, setSales, addSale, updateSale, deleteSale };
}

// useProcedures hook
export function useProcedures(initialProcedures: Procedure[], onProceduresChange: (procs: Procedure[]) => void) {
  const [procedures, setProcedures] = useState<Procedure[]>(initialProcedures);

  const addProcedure = useCallback((proc: Procedure) => {
    setProcedures(prev => {
      const updated = [proc, ...prev];
      onProceduresChange(updated);
      return updated;
    });
  }, [onProceduresChange]);

  const updateProcedure = useCallback((id: string | number, updates: Partial<Procedure>) => {
    setProcedures(prev => {
      const updated = prev.map(p => p.id === id ? { ...p, ...updates } : p);
      onProceduresChange(updated);
      return updated;
    });
  }, [onProceduresChange]);

  const deleteProcedure = useCallback((id: string | number) => {
    setProcedures(prev => {
      const updated = prev.filter(p => p.id !== id);
      onProceduresChange(updated);
      return updated;
    });
  }, [onProceduresChange]);

  return { procedures, setProcedures, addProcedure, updateProcedure, deleteProcedure };
}

// useClients hook
export function useClients(initialClients: Client[], onClientsChange: (clients: Client[]) => void) {
  const [clients, setClients] = useState<Client[]>(initialClients);

  const addClient = useCallback((client: Client) => {
    setClients(prev => {
      const updated = [client, ...prev];
      onClientsChange(updated);
      return updated;
    });
  }, [onClientsChange]);

  const updateClient = useCallback((id: string | number, updates: Partial<Client>) => {
    setClients(prev => {
      const updated = prev.map(c => c.id === id ? { ...c, ...updates } : c);
      onClientsChange(updated);
      return updated;
    });
  }, [onClientsChange]);

  const deleteClient = useCallback((id: string | number) => {
    setClients(prev => {
      const updated = prev.filter(c => c.id !== id);
      onClientsChange(updated);
      return updated;
    });
  }, [onClientsChange]);

  return { clients, setClients, addClient, updateClient, deleteClient };
}

// Modal state manager
export interface ModalState {
  newReceiptModal: boolean;
  clientModal: boolean;
  procedureModal: boolean;
  statsModal: boolean;
  statsChart: boolean;
  statsBreakdown: boolean;
  reportRangeEditor: string | null;
  reportDrill: ReportDrillTarget | null;
  customRangeEditor: string | null;
  calendarScreen: boolean;
  calendarPicker: boolean;
  saleDetails: Sale | null;
  timePicker: boolean;
  datePicker: boolean;
  clientHistory: boolean;
}

export interface ReportDrillTarget {
  label: string;
  value: number;
  color: string;
  count?: number;
}

export const DEFAULT_MODAL_STATE: ModalState = {
  newReceiptModal: false,
  clientModal: false,
  procedureModal: false,
  statsModal: false,
  statsChart: false,
  statsBreakdown: false,
  reportRangeEditor: null,
  reportDrill: null,
  customRangeEditor: null,
  calendarScreen: false,
  calendarPicker: false,
  saleDetails: null,
  timePicker: false,
  datePicker: false,
  clientHistory: false,
};