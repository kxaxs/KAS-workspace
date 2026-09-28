// @ts-nocheck
import React, { useState, useEffect, useRef, useMemo } from 'react';
import { useAppStore } from '../store';
import * as Core from '../lib/app-core';

export const useAppUI = () => {
  const activeTab = useAppStore(s => s.activeTab);
  const setActiveTab = useAppStore(s => s.setActiveTab);
  const sales = useAppStore(s => s.sales);
  const setSales = useAppStore(s => s.setSales);
  const procedures = useAppStore(s => s.procedures);
  const setProcedures = useAppStore(s => s.setProcedures);
  const clients = useAppStore(s => s.clients);
  const setClients = useAppStore(s => s.setClients);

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
  const [statsDay, setStatsDay] = useState(Core.getToday());
  const [statsDayMonth, setStatsDayMonth] = useState(
    () => Core.parseDateKey(Core.getToday()) || new Date(),
  );
  const [calendarScreenMonth, setCalendarScreenMonth] = useState(
    () => Core.parseDateKey(Core.getToday()) || new Date(),
  );
  const [calendarScreenSelectedDate, setCalendarScreenSelectedDate] =
    useState(null);
  const [customRangeEditing, setCustomRangeEditing] = useState(null);
  const [customRange, setCustomRange] = useState({
    start: Core.getToday(),
    end: Core.getToday(),
  });
  const [editingProc, setEditingProc] = useState(null);
  const [editingClient, setEditingClient] = useState(null);
  const [procSearch, setProcSearch] = useState("");
  const [isNotifMenuOpen, setIsNotifMenuOpen] = useState(false);
  const [recentProcIds, setRecentProcIds] = useState([]);
  const [procedureListSearch, setProcedureListSearch] = useState("");
  const [clientListSearch, setClientListSearch] = useState("");
  const [clientSortMode, setClientSortMode] = useState("name");
  const [clientPinNotes, setClientPinNotes] = useState(false);
  const [salesPinNotes, setSalesPinNotes] = useState(false);
  const [notifEnabled, setNotifEnabled] = useState(() => {
    try { return localStorage.getItem("kas_notif_enabled") === "1"; } catch { return false; }
  });
  const [notifMinutes, setNotifMinutes] = useState(() => {
    try {
      const v = parseInt(localStorage.getItem("kas_notif_minutes") || "0", 10);
      return isNaN(v) ? 0 : Math.max(0, v);
    } catch { return 0; }
  });
  const [notifPendingId, setNotifPendingId] = useState(null);
  const [prevFiredSaleId, setPrevFiredSaleId] = useState(null);
  const [newClientName, setNewClientName] = useState("");
  const [newClientRegistrationDate, setNewClientRegistrationDate] =
    useState(Core.getToday());
  const [newClientNotes, setNewClientNotes] = useState("");
  const [isCalendarOpen, setIsCalendarOpen] = useState(false);
  const [newSale, setNewSale] = useState(Core.getInitialSaleState());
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

  useEffect(() => {
    if (newSale.date && newSale.time) {
      try {
        const saleDt = new Date(newSale.date + "T" + newSale.time);
        if (Number.isFinite(saleDt.getTime())) {
          const isFuture = saleDt.getTime() > Date.now();
          if (newSale.isDeferred !== isFuture) {
            setNewSale((prev) => ({ ...prev, isDeferred: isFuture }));
          }
        }
      } catch (e) {}
    }
  }, [newSale.date, newSale.time]);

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

    // Stack pop order (topmost first)
    if (saleDetailsId) {
      setSaleDetailsId(null);
      return true;
    }

    if (isModalOpen) {
      setIsModalOpen(false);
      return true;
    }

    if (isProcModalOpen) {
      setIsProcModalOpen(false);
      return true;
    }

    if (isClientModalOpen) {
      setIsClientModalOpen(false);
      return true;
    }

    if (isClientHistoryOpen) {
      setIsClientHistoryOpen(false);
      return true;
    }

    if (isCalendarScreenOpen) {
      setIsCalendarScreenOpen(false);
      return true;
    }

    if (isStatsChartOpen || isStatsBreakdownOpen) {
      setIsStatsChartOpen(false);
      setIsStatsBreakdownOpen(false);
      return true;
    }

    if (activeTab !== "dashboard") {
      setTabDirection("right");
      setActiveTab("dashboard");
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
        setCapacitorAppRef(App);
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
    try { localStorage.setItem("kas_notif_enabled", notifEnabled ? "1" : "0"); } catch {}
  }, [notifEnabled]);

  useEffect(() => {
    try { localStorage.setItem("kas_notif_minutes", String(notifMinutes)); } catch {}
  }, [notifMinutes]);

  useEffect(() => {
    if (!notifEnabled || notifMinutes <= 0) return;
    const _KN = window.Capacitor?.Plugins?.KasNotification;
    if (_KN && typeof _KN.cancelAll === "function") {
      _KN.cancelAll({}).catch(() => {});
    }
    const _now = Date.now();
    const _trigMs = notifMinutes * 60 * 1000;
    const _toSched = sales.filter((sale) => sale.date && sale.time && !sale.isCompleted).map((sale) => {
      try { return { ...sale, _dt: new Date(sale.date + "T" + sale.time) }; } catch { return null; }
    }).filter((sale) => sale && Number.isFinite(sale._dt.getTime()) && sale._dt.getTime() > _now && sale._dt.getTime() - _now >= _trigMs).sort((a, b) => a._dt.getTime() - b._dt.getTime()).slice(0, 50);
    const _isNative = window.Capacitor?.isNativePlatform?.();
    const _KasPlugin = _isNative && window.Capacitor?.Plugins?.KasNotification;
    const timers = [];
    for (const sale of _toSched) {
      const _fireAt = sale._dt.getTime() - _trigMs;
      if (_fireAt <= _now) continue;
      const _id = Math.abs(String(sale.id).split("").reduce((h, ch) => (h << 5) - h + ch.charCodeAt(0) | 0, 0)) % 999000 + 1;
      const _name = (sale.clientName || "").trim() || sale.category || "Чек";
      if (_KasPlugin && typeof _KasPlugin.schedule === "function") {
        _KasPlugin.schedule({ id: _id, title: "⏰ Напоминание", body: "Через " + notifMinutes + " мин: " + _name, fireAt: _fireAt }).catch(() => {});
      } else {
        const delay = _fireAt - _now;
        const t = setTimeout(() => {
          if (notifEnabled && notifMinutes > 0) {
            try { new Notification("⏰ Напоминание", { body: "Через " + notifMinutes + " мин: " + _name, icon: "./app-icon-192.png", tag: "kas-" + sale.id }); } catch {}
          }
        }, delay);
        timers.push(t);
      }
    }
    return () => { timers.forEach((t) => clearTimeout(t)); };
  }, [notifEnabled, notifMinutes, sales]);

  useEffect(() => {
    const _check = async () => {
      const _KN = window.Capacitor?.Plugins?.KasNotification;
      if (!_KN) return;
      try {
        const r = await _KN.getLastFired();
        if (r && r.ts > 0) {
          const _ago = Math.round((Date.now() - r.ts) / 1000);
          if (_ago < 5 && prevFiredSaleId !== r.saleId) {
            setPrevFiredSaleId(r.saleId);
            const sale = sales.find((s) => String(s.id) === String(r.saleId));
            if (sale) {
              setSaleDetailsId(sale.id);
              setActiveTab("dashboard");
            }
          }
        }
      } catch {}
    };
    _check();
    const interval = setInterval(_check, 3000);
    return () => clearInterval(interval);
  }, [sales, prevFiredSaleId]);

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

    const sorted = Core.sortSalesByDateTimeDesc(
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

    return Core.sortSalesByDateTimeDesc(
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
              turnover: acc.turnover + Core.getSaleTurnover(sale),
              income: acc.income + Core.getSaleAnalyticsIncome(sale),
              accrual: acc.accrual + Core.getSaleAccrual(sale),
              salonCleanIncome:
                acc.salonCleanIncome + Core.getSaleSalonCleanIncome(sale),
              homeIncome:
                acc.homeIncome +
                (sale.category === HOME_CATEGORY ? Core.getSaleIncome(sale) : 0),
              kalymIncome:
                acc.kalymIncome +
                (sale.category === KALYM_CATEGORY ? Core.getSaleIncome(sale) : 0),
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

      const saleDate = Core.parseDateKey(sale.date);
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

      const saleDate = Core.parseDateKey(sale.date);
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

        const start = Core.parseDateKey(customRange.start);
        const end = Core.parseDateKey(customRange.end);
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

      const saleDate = Core.parseDateKey(sale.date);
      if (!saleDate) return false;
      saleDate.setHours(0, 0, 0, 0);

      if (reportRange.start && reportRange.end) {
        const start = Core.parseDateKey(reportRange.start);
        const end = Core.parseDateKey(reportRange.end);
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

      const saleDate = Core.parseDateKey(sale.date);
      if (!saleDate) return;
      saleDate.setHours(0, 0, 0, 0);
      if (reportRange.start && reportRange.end) {
        const start = Core.parseDateKey(reportRange.start);
        const end = Core.parseDateKey(reportRange.end);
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
        Core.getSaleTurnover(sale) ||
        Core.getSaleAccrual(sale) ||
        Number(sale.tips || 0) ||
        Number(sale.manualIncome || 0)
      );
    }
    if (sale.category === SALON_PAYROLL_CATEGORY) {
      return Number(sale.tips || 0) || Number(sale.manualIncome || 0);
    }
    return Number(sale.manualIncome || 0) || Core.getSaleTurnover(sale);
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
      console.log('Generated items for category diagram:', items); return { items, total };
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
    let accrualSum = 0;
    let tipsSum = 0;
    let accrualCount = 0;
    let tipsCount = 0;
    const allowedCats =
      reportCategories === "all"
        ? Core.CATEGORIES
        : CATEGORIES.filter((c) => reportCategories.has(c));
    allowedCats.forEach((cat) => map.set(cat, { sum: 0, count: 0 }));
    reportFilteredSales.forEach((sale) => {
      if (!map.has(sale.category)) return;
      const amount = getReportSaleAmount(sale);
      const prev = map.get(sale.category);
      map.set(sale.category, { sum: prev.sum + amount, count: prev.count + 1 });
      if (sale.category === SALON_SERVICES_CATEGORY) {
        if (Core.getSaleAccrual(sale) > 0) accrualCount++;
        accrualSum += Core.getSaleAccrual(sale) || 0;
        if (Number(sale.tips || 0) > 0) tipsCount++;
        tipsSum += Number(sale.tips || 0);
      }
    });
    const items = [];
    allowedCats.forEach((cat) => {
      items.push({
        label: cat,
        value: map.get(cat)?.sum || 0,
        count: map.get(cat)?.count || 0,
        color: categoryPalette[cat] || "#6B5BAE",
      });
      if (cat === SALON_SERVICES_CATEGORY) {
        items.push({
          label: "Начисление",
          value: accrualSum,
          count: accrualCount,
          color: "#A89AE0",
        });
      }
    });
    if (tipsSum > 0) {
      items.push({
        label: "Чаевые",
        value: tipsSum,
        count: tipsCount,
        color: "#EC4899",
      });
    }
    const total = items.reduce((sum, item) => sum + item.value, 0);
    return { items, total };
  }, [reportFilteredSales, reportGroupBy, reportServices, reportCategories]);

  const reportPeriodLabel = useMemo(() => {
    if (!reportRange.start || !reportRange.end) return "Период не выбран";
    return `${Core.formatDate(reportRange.start)} - ${Core.formatDate(reportRange.end)}`;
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
    return Core.sortSalesByDateTimeDesc(matches);
  }, [reportDrillItem, reportFilteredSales, reportGroupBy, reportDrillSort]);

  const statsPeriodLabel = useMemo(
    () => Core.getPeriodRangeLabel(statsPeriod, customRange, statsDay),
    [statsPeriod, customRange, statsDay],
  );

  const statsBreakdownSales = useMemo(() => {
    const getMetricValue = (sale) =>
      statsBreakdownType === "turnover"
        ? Core.getSaleTurnover(sale)
        : Core.getSaleAnalyticsIncome(sale);

    return Core.sortSalesByDateTimeDesc(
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

    return Core.sortSalesByDateTimeDesc(data);
  }, [sales, calendarScreenSelectedDate]);

  const resetSaleForm = () => {
    setNewSale(Core.getInitialSaleState());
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
    setNewClientRegistrationDate(Core.getToday());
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
    setNewClientRegistrationDate(client.registeredAt || Core.getToday());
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
      ...Core.getInitialSaleState(),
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
      ...Core.getInitialSaleState(),
      ...sale,
      id: undefined,
      date: Core.getToday(),
      time: Core.getCurrentTime(),
      isDeferred: false,
      notes: sale.notes || "",
      items: Array.isArray(sale.items)
        ? sale.items.map((item) => ({ ...item }))
        : [],
    });
    setIsModalOpen(true);
  };

  const requestDeleteSale = (id) => {
    const _delId = Math.abs(String(id).split("").reduce((h, ch) => (h << 5) - h + ch.charCodeAt(0) | 0, 0)) % 999000 + 1;
    try {
      const _KN = window.Capacitor?.Plugins?.KasNotification;
      _KN?.cancel?.({ id: _delId }).catch(() => {});
    } catch {}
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
    setCalendarScreenMonth(Core.parseDateKey(Core.getToday()) || new Date());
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
      setIsStatsOpen(false);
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
    const registeredAt = newClientRegistrationDate || Core.getToday();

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
          registeredAt: newSale.date || Core.getToday(),
        },
      ]);
    }

    const saleData = {
      clientName,
      date: newSale.date || Core.getToday(),
      time: newSale.time || Core.getCurrentTime(),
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

    const parsedPrice = Number(String(manualService.price).replace(',', '.'));
    const parsedIncomeStr = manualService.income ? String(manualService.income).replace(',', '.') : '';
    const parsedIncome = parsedIncomeStr ? Number(parsedIncomeStr) : parsedPrice;

    if (isNaN(parsedPrice)) return;

    if (
      !procedures.some((proc) => proc.name.toLowerCase() === name.toLowerCase())
    ) {
      const today = Core.getToday();
      setProcedures((prev) => [
        ...prev,
        {
          id: Date.now(),
          name,
          price: parsedPrice,
          income: parsedIncome,
          createdAt: today,
          updatedAt: today,
        },
      ]);
    }

    const item = {
      id: `manual-${Date.now()}`,
      instanceId: Date.now() + Math.random(),
      name,
      price: parsedPrice,
      income: parsedIncome,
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
    const fileName = Core.getExportFileName();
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
            directory: Directory.Cache,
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
            message: `Резервная копия успешно создана:\n${savedPath}`,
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
          const importedSales = Core.normalizeSales(
            Array.isArray(data.sales) ? data.sales : [],
          );
          const importedProcedures = Core.normalizeProcedures(
            Array.isArray(data.procedures) ? data.procedures : [],
          );
          const importedClients = Array.isArray(data.clients)
            ? data.clients
            : [];

          setSales(importedSales);
          setProcedures(importedProcedures);
          setClients(Core.normalizeClients(importedClients, importedSales));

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

    const today = Core.getToday();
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
  const selectedPayrollType = Core.getPayrollType(newSale.payrollType);

    if (!isStoreReady) {
    return (
      <div className="flex h-screen w-full items-center justify-center bg-[#181A20] text-white">
        <div className="flex flex-col items-center gap-4">
          <div className="h-8 w-8 animate-spin rounded-full border-4 border-[#6B5BAE] border-t-transparent"></div>
          <p className="text-sm text-gray-400 font-medium">Загрузка данных...</p>
        </div>
      </div>
    );
  }

  return {
    
  };
};

export const AppUIContext = React.createContext<ReturnType<typeof useAppUI> | null>(null);
export const useUI = () => {
  const ctx = React.useContext(AppUIContext);
  if (!ctx) throw new Error("useUI out of context");
  return ctx;
};
