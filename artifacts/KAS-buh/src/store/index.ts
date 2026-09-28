// @ts-nocheck
import { create } from 'zustand';
import { get, set } from 'idb-keyval';
import { STORAGE_KEYS, normalizeSales, normalizeProcedures, normalizeClients } from '../lib/app-core';

export const useAppStore = create((setStore, getStore) => ({
  isStoreReady: false,
  sales: [],
  procedures: [],
  clients: [],
  activeTab: "dashboard",

  initStore: async () => {
    try {
      await Promise.race([
        new Promise((_, reject) => setTimeout(() => reject(new Error("IndexedDB timeout")), 2000)),
        (async () => {
      // 1. Попытка загрузить из LocalStorage (Миграция)
      const lsSales = localStorage.getItem(STORAGE_KEYS.SALES);
      const lsProcedures = localStorage.getItem(STORAGE_KEYS.PROCEDURES);
      const lsClients = localStorage.getItem(STORAGE_KEYS.CLIENTS);

      let initialSales = [];
      let initialProcedures = [];
      let initialClients = [];

      if (lsSales || lsProcedures || lsClients) {
        // Выполняем миграцию
        console.log("Migrating data from localStorage to IndexedDB...");
        
        const parsedSales = normalizeSales(lsSales ? JSON.parse(lsSales) : []);
        const parsedProcedures = normalizeProcedures(lsProcedures ? JSON.parse(lsProcedures) : []);
        const parsedClients = lsClients ? JSON.parse(lsClients) : [];
        const finalClients = normalizeClients(parsedClients, parsedSales);

        // Сохраняем в IDB
        await set(STORAGE_KEYS.SALES, parsedSales);
        await set(STORAGE_KEYS.PROCEDURES, parsedProcedures);
        await set(STORAGE_KEYS.CLIENTS, finalClients);

        // Удаляем из LocalStorage
        localStorage.removeItem(STORAGE_KEYS.SALES);
        localStorage.removeItem(STORAGE_KEYS.PROCEDURES);
        localStorage.removeItem(STORAGE_KEYS.CLIENTS);

        initialSales = parsedSales;
        initialProcedures = parsedProcedures;
        initialClients = finalClients;
      } else {
        // Обычная загрузка из IDB
        const idbSales = await Promise.race([get(STORAGE_KEYS.SALES), new Promise(r => setTimeout(() => r(null), 2000))]);
        const idbProcedures = await Promise.race([get(STORAGE_KEYS.PROCEDURES), new Promise(r => setTimeout(() => r(null), 2000))]);
        const idbClients = await Promise.race([get(STORAGE_KEYS.CLIENTS), new Promise(r => setTimeout(() => r(null), 2000))]);

        initialSales = idbSales || [];
        initialProcedures = idbProcedures || [];
        initialClients = idbClients || [];
      }

      setStore({
        sales: initialSales,
        procedures: initialProcedures,
        clients: initialClients,
        isStoreReady: true
      });
      })()
      ]);
    } catch (error) {
      console.error("Data load error:", error);
      setStore({ isStoreReady: true });
    }
  },

  setActiveTab: (tab: string) => setStore({ activeTab: tab }),

  setSales: (newSalesOrUpdater: any) => {
    setStore((state) => {
      const updatedSales = typeof newSalesOrUpdater === 'function' 
        ? newSalesOrUpdater(state.sales) 
        : newSalesOrUpdater;
      
      set(STORAGE_KEYS.SALES, updatedSales).catch(console.error);
      return { sales: updatedSales };
    });
  },

  setProcedures: (newProceduresOrUpdater: any) => {
    setStore((state) => {
      const updatedProcedures = typeof newProceduresOrUpdater === 'function' 
        ? newProceduresOrUpdater(state.procedures) 
        : newProceduresOrUpdater;
      
      set(STORAGE_KEYS.PROCEDURES, updatedProcedures).catch(console.error);
      return { procedures: updatedProcedures };
    });
  },

  setClients: (newClientsOrUpdater: any) => {
    setStore((state) => {
      const updatedClients = typeof newClientsOrUpdater === 'function' 
        ? newClientsOrUpdater(state.clients) 
        : newClientsOrUpdater;
      
      set(STORAGE_KEYS.CLIENTS, updatedClients).catch(console.error);
      return { clients: updatedClients };
    });
  }
}));
