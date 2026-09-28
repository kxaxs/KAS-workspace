import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";

declare const __IS_PWA__: boolean;

const uid = () => (crypto?.randomUUID ? crypto.randomUUID() : `${Date.now()}_${Math.random().toString(36).slice(2, 8)}`);
const APP_VERSION = "1.0.9";
const AUTO_BACKUP_KEY = "wt_auto_backups";
const AUTO_BACKUP_LAST_DATE_KEY = "wt_auto_backup_last_date";
const AUTO_BACKUP_LIMIT = 7;
const todayKey = () => {
  const d = new Date();
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
};
const backupFileName = () => {
  const d = new Date();
  const pad = (n) => String(n).padStart(2, "0");
  return `${pad(d.getDate())}.${pad(d.getMonth() + 1)}.${String(d.getFullYear()).slice(-2)}-${pad(d.getHours())}.${pad(d.getMinutes())}.json`;
};
const ruDate = (date = new Date(), options = {}) => new Intl.DateTimeFormat("ru-RU", options).format(date);
const timeLabel = (ts) => new Intl.DateTimeFormat("ru-RU", { hour: "2-digit", minute: "2-digit" }).format(new Date(ts));
const dayLabel = (ts) => new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "short" }).format(new Date(ts));
const toNumber = (v) => Number(String(v).trim().replace(",", "."));
const formatNumber = (value) => Number.isInteger(value) ? String(value) : String(Number(value.toFixed(1)));
const readFieldValue = (ref, fallback = "") => String(ref.current?.value ?? fallback ?? "").trim();
const isValidReps = (value) => Number.isInteger(Number(value)) && Number(value) > 0;
const isValidWeight = (value) => String(value).trim() !== "" && Number.isFinite(toNumber(value)) && toNumber(value) >= 0;
const scrollFocusedInputIntoSafeArea = (element) => {
  setTimeout(() => {
    const target = element?.closest?.("[data-exercise-card]") || element;
    target?.scrollIntoView?.({ block: "center", behavior: "smooth" });
  }, 120);
};
const createBackupPayload = (library, activeWorkout, history, exportedAt = new Date().toISOString()) => ({
  app: "Workout Tracker",
  version: APP_VERSION,
  exportedAt,
  library,
  activeWorkout,
  history,
});

const isPlainObject = (value: any) => typeof value === "object" && value !== null && !Array.isArray(value);
const sanitizeSet = (raw: any) => {
  if (!isPlainObject(raw)) return null;
  const reps = Number(raw.reps);
  const weight = Number(raw.weight);
  const timestamp = Number(raw.timestamp);
  if (!Number.isFinite(reps) || !Number.isFinite(weight) || !Number.isFinite(timestamp)) return null;
  return {
    id: typeof raw.id === "string" && raw.id ? raw.id : uid(),
    reps: Math.max(0, Math.round(reps)),
    weight: Math.max(0, weight),
    isBW: typeof raw.isBW === "boolean" ? raw.isBW : weight === 0,
    timestamp,
    templateId: typeof raw.templateId === "string" ? raw.templateId : "",
    exerciseName: typeof raw.exerciseName === "string" && raw.exerciseName ? raw.exerciseName : "Упражнение",
  };
};
const sanitizeTemplate = (raw: any) => {
  if (!isPlainObject(raw) || typeof raw.name !== "string" || !raw.name.trim()) return null;
  return { id: typeof raw.id === "string" && raw.id ? raw.id : uid(), name: raw.name.trim() };
};
const sanitizeActiveExercise = (raw: any) => {
  if (!isPlainObject(raw)) return null;
  return {
    id: typeof raw.id === "string" && raw.id ? raw.id : uid(),
    templateId: typeof raw.templateId === "string" ? raw.templateId : "",
    name: typeof raw.name === "string" && raw.name.trim() ? raw.name.trim() : "Упражнение",
    sets: Array.isArray(raw.sets) ? raw.sets.map(sanitizeSet).filter(Boolean) : [],
    order: Number.isFinite(Number(raw.order)) ? Number(raw.order) : 0,
  };
};
const sanitizeBackupData = (data: any) => {
  if (!isPlainObject(data)) return null;
  const library = Array.isArray(data.library) ? data.library.map(sanitizeTemplate).filter(Boolean) : null;
  const activeWorkout = Array.isArray(data.activeWorkout) ? data.activeWorkout.map(sanitizeActiveExercise).filter(Boolean) : null;
  const history = Array.isArray(data.history) ? data.history.map(sanitizeSet).filter(Boolean) : null;
  if (!library && !activeWorkout && !history) return null;
  return { library, activeWorkout, history };
};
const readPersistedNumber = (key: string, fallback: number) => {
  if (!isStorageAvailable) return fallback;
  try {
    const saved = localStorage.getItem(key);
    if (saved == null) return fallback;
    const parsed = JSON.parse(saved);
    return Number.isFinite(parsed) ? parsed : fallback;
  } catch {
    return fallback;
  }
};

const readAutoBackups = () => {
  if (!isStorageAvailable) return [];
  try {
    const saved = JSON.parse(localStorage.getItem(AUTO_BACKUP_KEY) || "[]");
    return Array.isArray(saved) ? saved : [];
  } catch {
    return [];
  }
};

const saveDailyAutoBackup = (library, activeWorkout, history) => {
  if (!isStorageAvailable) return false;
  const date = todayKey();
  if (localStorage.getItem(AUTO_BACKUP_LAST_DATE_KEY) === date) return false;

  const createdAt = new Date().toISOString();
  const snapshot = {
    id: uid(),
    date,
    createdAt,
    fileName: `kas-active-auto-${date}.json`,
    data: createBackupPayload(library, activeWorkout, history, createdAt),
  };
  const next = [snapshot, ...readAutoBackups().filter((item) => item?.date !== date)].slice(0, AUTO_BACKUP_LIMIT);
  try {
    localStorage.setItem(AUTO_BACKUP_KEY, JSON.stringify(next));
    localStorage.setItem(AUTO_BACKUP_LAST_DATE_KEY, date);
    return true;
  } catch {
    return false;
  }
};

const isStorageAvailable = (() => {
  try {
    const test = "__storage_test__";
    localStorage.setItem(test, test);
    localStorage.removeItem(test);
    return true;
  } catch {
    return false;
  }
})();

function useLocalStorage(key: string, initialValue: any) {
  const [value, setValue] = useState(() => {
    if (!isStorageAvailable) return initialValue;
    try {
      const saved = localStorage.getItem(key);
      return saved ? JSON.parse(saved) : initialValue;
    } catch {
      return initialValue;
    }
  });
  const setStored = useCallback((next: any) => {
    setValue((prev) => {
      const value = typeof next === "function" ? next(prev) : next;
      if (isStorageAvailable) {
        try { localStorage.setItem(key, JSON.stringify(value)); } catch {}
      }
      return value;
    });
  }, [key]);
  return [value, setStored];
}

const DB_NAME = "kas_aktive_db";
const STORE_NAME = "audio_files";

function openAudioDB() {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, 1);
    request.onupgradeneeded = (e) => { e.target.result.createObjectStore(STORE_NAME); };
    request.onsuccess = (e) => resolve(e.target.result);
    request.onerror = (e) => reject(e.target.error);
  });
}

async function saveAudioFile(file) {
  const db = await openAudioDB();
  const arrayBuffer = await file.arrayBuffer();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, "readwrite");
    tx.objectStore(STORE_NAME).put({ data: arrayBuffer, name: file.name, type: file.type }, "custom_alarm");
    tx.oncomplete = () => resolve();
    tx.onerror = (e) => reject(e.target.error);
  });
}

async function loadAudioFile() {
  try {
    const db = await openAudioDB();
    return new Promise((resolve) => {
      const tx = db.transaction(STORE_NAME, "readonly");
      const request = tx.objectStore(STORE_NAME).get("custom_alarm");
      request.onsuccess = () => resolve(request.result || null);
      request.onerror = () => resolve(null);
    });
  } catch { return null; }
}

async function deleteAudioFile() {
  try {
    const db = await openAudioDB();
    return new Promise((resolve) => {
      const tx = db.transaction(STORE_NAME, "readwrite");
      tx.objectStore(STORE_NAME).delete("custom_alarm");
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch {}
}

function Styles() {
  return (
    <style>{`
      :root{
        --bg:222 47% 6%; --fg:210 40% 98%; --card:222 36% 10%; --side:222 40% 8%;
        --border:217 24% 20%; --muted:217 24% 17%; --muted-fg:215 15% 62%;
        --primary:158 64% 52%; --primary-fg:222 47% 6%; --input:222 32% 13%; --danger:0 73% 52%;
      }
      *{box-sizing:border-box}
      html,body,#root{width:100%;height:100%;overflow:hidden;background:hsl(var(--bg));}
      body{margin:0;background:hsl(var(--bg));overscroll-behavior:none}
      .app{height:100dvh;width:100vw;max-width:430px;margin:0 auto;background:hsl(var(--bg));color:hsl(var(--fg));display:flex;flex-direction:column;overflow:hidden;user-select:none}
      .sidebar{background:hsl(var(--side))}.card{background:hsl(var(--card))}.muted{background:hsl(var(--muted))}.input{background:hsl(var(--input))}
      .borderx{border-color:hsl(var(--border))}.primary{color:hsl(var(--primary))}.bgprimary{background:hsl(var(--primary));color:hsl(var(--primary-fg))}
      .mutedtext{color:hsl(var(--muted-fg))}.danger{color:hsl(var(--danger))}.bgdanger{background:hsl(var(--danger))}
      .no-scrollbar::-webkit-scrollbar{display:none}.no-scrollbar{-ms-overflow-style:none;scrollbar-width:none}
      @keyframes fade{from{opacity:0;transform:translateY(-4px)}to{opacity:1;transform:translateY(0)}}
      @keyframes slide{from{opacity:0;transform:translateY(24px)}to{opacity:1;transform:translateY(0)}}
      .fade{animation:fade .18s ease-out}.slide{animation:slide .2s ease-out}
      input,select,button{-webkit-tap-highlight-color:transparent}button:active{transform:scale(.98)}
      .reorder-card{position:relative;transition:transform .28s cubic-bezier(.22,1,.36,1),opacity .18s ease,filter .18s ease;will-change:transform;transform:translate3d(0,var(--shift-y,0px),0)}
      .reorder-card.reorder-active .card{background:hsl(var(--muted));opacity:.72;filter:saturate(.75)}
      .reorder-card.is-dragging{z-index:80;transform:translate3d(0,var(--drag-y,0px),0);transition:none}
      .reorder-card.is-dragging .card{opacity:.98;filter:saturate(1);box-shadow:0 0 0 1px hsl(var(--primary)/.7),0 16px 36px rgba(0,0,0,.42)}
      .move-badge{position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);z-index:5;background:hsl(var(--muted));color:hsl(var(--fg));border:1px solid hsl(var(--border));border-radius:999px;padding:6px 14px;font-size:14px;font-weight:900;text-transform:uppercase;letter-spacing:.05em;pointer-events:none;white-space:nowrap;box-shadow:0 8px 18px rgba(0,0,0,.25);width:66%;text-align:center}
      body.reorder-mode,body.reorder-mode *{touch-action:none!important}
    `}</style>
  );
}

function Svg({ children, className = "w-6 h-6" }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">{children}</svg>;
}
const Plus = (p) => <Svg {...p}><line x1="12" y1="5" x2="12" y2="19" /><line x1="5" y1="12" x2="19" y2="12" /></Svg>;
const Trash = (p) => <Svg {...p}><path d="M3 6h18" /><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6" /><path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" /></Svg>;
const Chart = (p) => <Svg {...p}><line x1="18" y1="20" x2="18" y2="10" /><line x1="12" y1="20" x2="12" y2="4" /><line x1="6" y1="20" x2="6" y2="14" /></Svg>;
const CalendarIcon = (p) => <Svg {...p}><rect x="3" y="4" width="18" height="18" rx="2" /><line x1="16" y1="2" x2="16" y2="6" /><line x1="8" y1="2" x2="8" y2="6" /><line x1="3" y1="10" x2="21" y2="10" /></Svg>;
const Close = (p) => <Svg {...p}><line x1="18" y1="6" x2="6" y2="18" /><line x1="6" y1="6" x2="18" y2="18" /></Svg>;
const Power = (p) => <Svg {...p}><path d="M18.36 6.64a9 9 0 1 1-12.73 0" /><line x1="12" y1="2" x2="12" y2="12" /></Svg>;
const Stopwatch = (p) => <Svg {...p}><circle cx="12" cy="13" r="8" /><polyline points="12 9 12 13 14 15" /><line x1="12" y1="2" x2="12" y2="4" /><line x1="10" y1="2" x2="14" y2="2" /></Svg>;
const Gear = (p) => <Svg {...p}><circle cx="12" cy="12" r="3" /><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06A1.65 1.65 0 0 0 15 19.4a1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.6 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.6a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09A1.65 1.65 0 0 0 15 4.6a1.65 1.65 0 0 0 1.82-.33l.06-.06A2 2 0 1 1 19.79 7.12l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09A1.65 1.65 0 0 0 19.4 15z" /></Svg>;
const ExportIcon = (p) => <Svg {...p}><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" /><polyline points="17 8 12 3 7 8" /><line x1="12" y1="3" x2="12" y2="15" /></Svg>;
const ImportIcon = (p) => <Svg {...p}><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" /><polyline points="7 10 12 15 17 10" /><line x1="12" y1="15" x2="12" y2="3" /></Svg>;
const ChevronLeft = (p) => <Svg {...p}><polyline points="15 18 9 12 15 6" /></Svg>;
const ChevronRight = (p) => <Svg {...p}><polyline points="9 18 15 12 9 6" /></Svg>;

function ModalShell({ title, closeModal, children, full = false, compact = false, right, titleStyle }) {
  const panelClass = full ? "w-full h-full max-w-[430px] bg-[hsl(var(--bg))]" : compact ? "card max-w-[340px] rounded-xl border borderx w-full" : "card max-w-[360px] h-[85vh] sm:h-[600px] rounded-xl border borderx w-full";
  return (
    <div className={`fixed inset-0 z-50 ${full ? "bg-[hsl(var(--bg))]" : "bg-black/85 backdrop-blur-sm"} flex ${compact ? "items-center" : "items-end"} justify-center sm:items-center slide`}>
      <div className={`${panelClass} flex flex-col overflow-hidden`}>
        <div className="relative flex items-center justify-center p-4 border-b borderx shrink-0">
          <h2 className="font-bold text-lg uppercase tracking-wider primary truncate text-center" style={titleStyle}>{title}</h2>
          <div className="absolute right-4 flex gap-2 items-center shrink-0">{right}<button onClick={closeModal} className="p-2 -mr-2 mutedtext"><Close /></button></div>
        </div>
        {children}
      </div>
    </div>
  );
}

function TimerWidget() {
  const [timerMode, setTimerMode] = useLocalStorage("wt_timer_mode", "timer");
  const [baseDuration, setBaseDuration] = useLocalStorage("wt_timer_duration", 60000);
  const [lastTimerDuration, setLastTimerDuration] = useLocalStorage("wt_timer_last_duration", baseDuration);
  const [timeLeft, setTimeLeftState] = useState(() => readPersistedNumber("wt_timer_left", lastTimerDuration || baseDuration));
  const [running, setRunning] = useLocalStorage("wt_timer_running", false);
  const [enabled, setEnabled] = useLocalStorage("wt_timer_enabled", true);
  const [stopwatchTime, setStopwatchTime] = useState(() => readPersistedNumber("wt_stopwatch_time", 0));
  const [stopwatchRunning, setStopwatchRunning] = useLocalStorage("wt_stopwatch_running", false);
  const [popup, setPopup] = useState(false);
  const last = useRef(Date.now());
  const stopwatchLast = useRef(Date.now());
  const audioContextRef = useRef(null);
  const timeLeftRef = useRef(timeLeft);
  const timeLeftPersistRef = useRef(0);
  const stopwatchPersistRef = useRef(0);

  const setTimeLeft = useCallback((value: number) => {
    timeLeftRef.current = value;
    setTimeLeftState(value);
  }, []);

  // Персистим значения таймера/секундомера не чаще раза в секунду (раньше было 20 записей/сек)
  useEffect(() => {
    if (!isStorageAvailable) return;
    const write = () => {
      timeLeftPersistRef.current = Date.now();
      try { localStorage.setItem("wt_timer_left", JSON.stringify(timeLeft)); } catch {}
    };
    const elapsed = Date.now() - timeLeftPersistRef.current;
    if (elapsed >= 1000) { write(); return; }
    const id = window.setTimeout(write, 1000 - elapsed);
    return () => window.clearTimeout(id);
  }, [timeLeft]);

  useEffect(() => {
    if (!isStorageAvailable) return;
    const write = () => {
      stopwatchPersistRef.current = Date.now();
      try { localStorage.setItem("wt_stopwatch_time", JSON.stringify(stopwatchTime)); } catch {}
    };
    const elapsed = Date.now() - stopwatchPersistRef.current;
    if (elapsed >= 1000) { write(); return; }
    const id = window.setTimeout(write, 1000 - elapsed);
    return () => window.clearTimeout(id);
  }, [stopwatchTime]);

  const playTimerAlarm = async () => {
    const source = isStorageAvailable ? (localStorage.getItem("wt_alarm_source") || "builtin") : "builtin";
    
    if (source === "custom") {
      try {
        const audioData = await loadAudioFile();
        if (audioData?.data) {
          const blob = new Blob([audioData.data], { type: audioData.type || "audio/mpeg" });
          const url = URL.createObjectURL(blob);
          const audio = new Audio(url);
          audio.play().catch(() => {});
          audio.onended = () => URL.revokeObjectURL(url);
          return;
        }
      } catch {}
    }
    
    // Fallback: built-in oscillator alarm
    try {
      const AudioContextClass = window.AudioContext || window.webkitAudioContext;
      if (!AudioContextClass) return;
      const context = audioContextRef.current || new AudioContextClass();
      audioContextRef.current = context;
      context.resume?.();
      const start = context.currentTime;

      for (let i = 0; i < 12; i += 1) {
        const offset = i * 0.25;
        const oscillator = context.createOscillator();
        const gain = context.createGain();
        oscillator.type = "square";
        oscillator.frequency.setValueAtTime(i % 2 ? 1040 : 820, start + offset);
        gain.gain.setValueAtTime(0.0001, start + offset);
        gain.gain.exponentialRampToValueAtTime(0.65, start + offset + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, start + offset + 0.2);
        oscillator.connect(gain);
        gain.connect(context.destination);
        oscillator.start(start + offset);
        oscillator.stop(start + offset + 0.22);
      }
    } catch {}
  };

  useEffect(() => {
    const autoStart = () => {
      if (!enabled) return;
      if (timerMode === "stopwatch") {
        setStopwatchTime(0);
        setStopwatchRunning(true);
        return;
      }
      const duration = lastTimerDuration || baseDuration;
      if (duration > 0) {
        setTimeLeft(duration);
        setRunning(true);
      }
    };
    window.addEventListener("autoStartTimer", autoStart);
    return () => window.removeEventListener("autoStartTimer", autoStart);
  }, [enabled, timerMode, baseDuration, lastTimerDuration, setTimeLeft, setRunning, setStopwatchTime, setStopwatchRunning]);

  useEffect(() => {
    if (!running || !enabled) return;
    last.current = Date.now();
    const id = setInterval(() => {
      const now = Date.now();
      const delta = now - last.current;
      last.current = now;
      const next = timeLeftRef.current - delta;
      if (next > 0) {
        setTimeLeft(next);
        return;
      }
      // Сигналы срабатывают один раз вне state-updater'а (раньше StrictMode мог вызвать их дважды)
      setTimeLeft(0);
      setRunning(false);
      playTimerAlarm();
      navigator.vibrate?.([800, 200, 800, 200, 800, 200, 800, 200, 800, 200, 800, 200, 800]);
      if (!__IS_PWA__) {
        import("@capacitor/haptics").then(({ Haptics }) => {
          const vibrateLoop = (count: number) => { if (count <= 0) return; Haptics.vibrate({ duration: 800 }).then(() => setTimeout(() => vibrateLoop(count - 1), 300)); };
          vibrateLoop(7);
        }).catch(() => {});
      }
    }, 50);
    return () => clearInterval(id);
  }, [running, enabled, setTimeLeft, setRunning]);

  useEffect(() => {
    if (!stopwatchRunning || !enabled) return;
    stopwatchLast.current = Date.now();
    const id = setInterval(() => {
      const now = Date.now();
      const delta = now - stopwatchLast.current;
      stopwatchLast.current = now;
      setStopwatchTime((prev) => prev + delta);
    }, 50);
    return () => clearInterval(id);
  }, [stopwatchRunning, enabled, setStopwatchTime]);

  const timerMins = Math.floor(timeLeft / 60000);
  const timerSecs = Math.floor((timeLeft % 60000) / 1000);
  const timerMs = Math.floor((timeLeft % 1000) / 10);
  const timerText = timeLeft <= 0 ? "00.00.00" : `${String(timerMins).padStart(2, "0")}.${String(timerSecs).padStart(2, "0")}.${String(timerMs).padStart(2, "0")}`;

  const stopwatchMins = Math.floor(stopwatchTime / 60000);
  const stopwatchSecs = Math.floor((stopwatchTime % 60000) / 1000);
  const stopwatchMs = Math.floor((stopwatchTime % 1000) / 10);
  const stopwatchText = `${String(stopwatchMins).padStart(2, "0")}.${String(stopwatchSecs).padStart(2, "0")}.${String(stopwatchMs).padStart(2, "0")}`;

  const displayText = timerMode === "stopwatch" ? stopwatchText : timerText;
  const add = (value) => {
    const next = Math.max(0, baseDuration + value);
    setBaseDuration(next);
    setLastTimerDuration(next);
    setTimeLeft(next);
    setRunning(false);
  };

  const handleDisplayClick = () => {
    if (timerMode === "timer") {
      setRunning(false);
      setTimerMode("stopwatch");
      setStopwatchTime(0);
      setStopwatchRunning(false);
      return;
    }

    if (stopwatchRunning) {
      setStopwatchRunning(false);
      return;
    }

    setTimerMode("timer");
  };

  return (
    <div className="flex-1 relative flex justify-center items-center">
      {popup && <><div onClick={() => setPopup(false)} className="fixed inset-0 z-[90]" /><div className="absolute top-full left-0 z-[100] mt-2 card border borderx rounded-xl p-[4.8px] flex gap-1 shadow-xl fade" style={{ width: "calc(100% + 13px)" }}>{[5000, 10000, 30000, 60000].map((v) => <button key={v} onClick={() => add(v)} className="flex-1 py-[9.6px] muted rounded-lg text-[14.4px] font-black whitespace-nowrap">+{v < 60000 ? `${v / 1000} сек` : "1 мин"}</button>)}<button onClick={() => { setBaseDuration(0); setTimeLeft(0); setRunning(false); setPopup(false); }} className="flex-1 py-[9.6px] rounded-lg text-[14.4px] font-black whitespace-nowrap danger" style={{ background: "hsl(var(--danger)/.15)" }}>Сброс</button></div></>}
      <div className="h-[35px] rounded-xl card border borderx inline-flex items-center" style={{ opacity: enabled ? 1 : 0.45, gap: "0.4cm" }}>
        <button onClick={() => { if (enabled) { setRunning(false); setStopwatchRunning(false); setTimeLeft(lastTimerDuration || baseDuration); } setEnabled((v) => !v); }} className="w-[29px] h-[29px] rounded-lg flex items-center justify-center shrink-0" style={{ background: enabled ? "hsl(var(--primary)/.18)" : "hsl(var(--muted))", color: enabled ? "hsl(var(--primary))" : "hsl(var(--muted-fg))" }}><Power className="w-[13px] h-[13px]" /></button>
        <button type="button" onClick={handleDisplayClick} className="w-[90px] text-center font-mono px-0 leading-none flex flex-col items-center justify-center" style={{ color: timerMode === "stopwatch" ? "#93c5fd" : timeLeft === 0 ? "hsl(var(--danger))" : "white" }}><span className="text-[8px] font-bold uppercase tracking-wider leading-none mb-[1px]" style={{ color: timerMode === "stopwatch" ? "#93c5fd" : "hsl(var(--muted-fg))" }}>{timerMode === "stopwatch" ? "СЕК" : "ТАЙМЕР"}</span><span className="text-[18px] font-light tracking-wide leading-none">{displayText}</span></button>
        <button onClick={() => setPopup((v) => !v)} className="w-[29px] h-[29px] rounded-lg muted flex items-center justify-center primary shrink-0"><Stopwatch className="w-[13px] h-[13px]" /></button>
      </div>
    </div>
  );
}

function ExerciseCard({ exercise, setHistory, setActiveWorkout, showToast }) {
  const [reps, setReps] = useState("");
  const [weight, setWeight] = useState("");
  const [isBW, setIsBW] = useState(true);
  const [confirm, setConfirm] = useState(null);
  const [collapsed, setCollapsed] = useState(false);
  const repsRef = useRef(null);
  const weightRef = useRef(null);
  const submitLockRef = useRef(false);

  const focusRepsInput = () => {
    requestAnimationFrame(() => repsRef.current?.focus?.({ preventScroll: true }));
  };

  const addSet = () => {
    const currentReps = readFieldValue(repsRef, reps);
    const currentWeight = readFieldValue(weightRef, weight);

    if (!isValidReps(currentReps) || (!isBW && !isValidWeight(currentWeight))) return;
    if (submitLockRef.current) return;

    submitLockRef.current = true;
    setTimeout(() => { submitLockRef.current = false; }, 180);

    const newSet = {
      id: uid(),
      reps: Number(currentReps),
      weight: isBW ? 0 : toNumber(currentWeight),
      isBW,
      timestamp: Date.now(),
      templateId: exercise.templateId,
      exerciseName: exercise.name,
    };

    setHistory((prev) => [...prev, newSet]);
    setActiveWorkout((prev) => prev.map((item) => item.id === exercise.id ? { ...item, sets: [...item.sets, newSet] } : item));
    setReps("");
    if (!isBW) setWeight("");
    window.dispatchEvent(new Event("autoStartTimer"));
    focusRepsInput();
  };

  const handleSubmit = (event) => {
    event.preventDefault();
    event.stopPropagation();
    addSet();
  };

  const handleKeyboardConfirm = (event) => {
    const isKeyboardConfirm = event.key === "Enter" || event.keyCode === 13 || event.which === 13 || event.inputType === "insertLineBreak";
    if (!isKeyboardConfirm) return;

    event.preventDefault();
    event.stopPropagation();

    const currentReps = readFieldValue(repsRef, reps);
    const currentWeight = readFieldValue(weightRef, weight);

    if (isValidReps(currentReps) && (isBW || isValidWeight(currentWeight))) {
      addSet();
      return;
    }

    if (event.target === repsRef.current && isValidReps(currentReps) && !isBW && !currentWeight) {
      weightRef.current?.focus?.({ preventScroll: true });
    }
  };

  const removeSet = (setId) => {
    setHistory((prev) => prev.filter((item) => item.id !== setId));
    setActiveWorkout((prev) => prev.map((item) => item.id === exercise.id ? { ...item, sets: item.sets.filter((s) => s.id !== setId) } : item));
    setConfirm(null);
  };
  const totalReps = exercise.sets.reduce((sum, item) => sum + item.reps, 0);
  const totalVolume = exercise.sets.reduce((sum, item) => sum + item.reps * item.weight, 0);

  return (
    <div data-exercise-card className="card border borderx rounded-xl overflow-hidden shadow-sm flex flex-col" style={{ borderLeft: "4px solid hsl(var(--primary))" }}>
      <div onClick={() => setCollapsed((v) => !v)} className={`p-3 ${collapsed ? "" : "border-b borderx"} flex items-center justify-between gap-2 cursor-pointer`}>
        <h3 className="font-bold text-sm uppercase truncate leading-tight">{exercise.name}</h3>
        <div className="flex items-center gap-3 shrink-0">
          <span className="font-mono leading-none whitespace-nowrap"><span className="text-[11px] mutedtext">Σ</span> <span className="text-[15px] text-white">{totalReps}</span><span className="text-[10px] mutedtext ml-[1ch]">пвт</span> <span className="text-[11px] mutedtext">/</span> <span className="text-[15px] text-white">{totalVolume}</span><span className="text-[10px] mutedtext ml-[1ch]">кг</span></span>
          {confirm === "ALL" ? <div className="flex gap-2" onClick={(e) => e.stopPropagation()}><button onClick={() => setActiveWorkout((prev) => prev.filter((item) => item.id !== exercise.id))} className="text-[10px] font-bold danger px-2 py-1 rounded" style={{ background: "hsl(var(--danger)/.12)" }}>УДАЛИТЬ</button><button onClick={() => setConfirm(null)} className="text-[10px] font-bold mutedtext muted px-2 py-1 rounded">НЕТ</button></div> : <button onClick={(e) => { e.stopPropagation(); setConfirm("ALL"); }} className="mutedtext"><Trash className="w-4 h-4" /></button>}
        </div>
      </div>
      {!collapsed && exercise.sets.length > 0 && <div>{exercise.sets.map((set, index) => <div key={set.id} className="flex items-center py-[0.5mm] pl-3 pr-2 gap-2 text-sm leading-none border-b borderx last:border-b-0" onClick={(e) => { if (e.target.closest("button")) return; setReps(String(set.reps)); setWeight(set.isBW ? "" : String(set.weight)); setIsBW(set.isBW); showToast("Заполнено"); }}><span className="w-6 mutedtext font-mono text-xs">#{index + 1}</span><span className="w-12 font-mono font-bold whitespace-nowrap" style={{ marginRight: "0.5cm" }}><span className="text-[17px] text-white">{set.reps}</span> <span className="text-[10px] mutedtext">пвт</span></span><span className="w-16 font-mono font-bold whitespace-nowrap">{set.isBW ? <span className="text-[10px] mutedtext">СВ</span> : <><span className="text-[17px] text-white">{set.weight}</span> <span className="text-[10px] mutedtext">кг</span></>}</span><span className="flex-1 text-right text-[10px] mutedtext font-mono">{timeLabel(set.timestamp)}</span>{confirm === set.id ? <div className="flex gap-1 shrink-0 ml-2"><button onClick={() => removeSet(set.id)} className="text-[10px] font-bold danger px-2 py-0.5 rounded" style={{ background: "hsl(var(--danger)/.12)" }}>УДАЛИТЬ</button><button onClick={() => setConfirm(null)} className="text-[10px] font-bold mutedtext muted px-2 py-0.5 rounded">НЕТ</button></div> : <button onClick={(e) => { e.stopPropagation(); setConfirm(set.id); }} className="w-6 h-6 flex items-center justify-center mutedtext shrink-0 ml-1"><Close className="w-4 h-4" /></button>}</div>)}</div>}
      {!collapsed && <form onSubmit={handleSubmit} className="p-1.5 flex gap-1.5" style={{ background: "hsl(var(--muted)/.2)" }}><input ref={repsRef} type="number" inputMode="numeric" enterKeyHint={isBW || weight ? "done" : "next"} placeholder="пвт" value={reps} onFocus={(e) => scrollFocusedInputIntoSafeArea(e.currentTarget)} onClick={(e) => scrollFocusedInputIntoSafeArea(e.currentTarget)} onChange={(e) => setReps(e.target.value)} onBeforeInput={handleKeyboardConfirm} onKeyDown={handleKeyboardConfirm} onKeyUp={handleKeyboardConfirm} className="min-w-0 h-8 input border borderx rounded-lg px-2.5 font-mono text-center focus:outline-none" style={{ width: "calc((100% - 42.4px - 32px - 0.75rem) / 2)" }} /><div className="flex min-w-0" style={{ width: "calc((100% - 32px - 0.75rem) / 2 + 21.2px)" }}><input ref={weightRef} type="text" inputMode="decimal" enterKeyHint="done" placeholder="кг" value={isBW ? "" : weight} disabled={isBW} onFocus={(e) => scrollFocusedInputIntoSafeArea(e.currentTarget)} onClick={(e) => scrollFocusedInputIntoSafeArea(e.currentTarget)} onChange={(e) => setWeight(e.target.value.replace(/[^0-9.,]/g, ""))} onBeforeInput={handleKeyboardConfirm} onKeyDown={handleKeyboardConfirm} onKeyUp={handleKeyboardConfirm} className="min-w-0 h-8 input border borderx rounded-l-lg px-2.5 font-mono text-center focus:outline-none disabled:opacity-50" style={{ width: "calc(100% - 42.4px)" }} /><button type="button" onClick={() => setIsBW((v) => { const next = !v; if (next) { weightRef.current?.blur?.(); focusRepsInput(); } return next; })} className={`w-[42.4px] h-8 border borderx border-l-0 rounded-r-lg font-bold text-[10px] ${isBW ? "bgprimary" : "input mutedtext"}`}>СВ</button></div><button type="submit" className={`w-8 h-8 bgprimary rounded-lg flex items-center justify-center shrink-0 ${reps && (isBW || weight) ? "" : "opacity-40"}`}><Plus className="w-5 h-5" /></button></form>}
    </div>
  );
}

function EmptyState() {
  return <div className="flex-1 flex flex-col items-center justify-center mutedtext space-y-4 py-12"><Plus className="w-12 h-12 opacity-20" /><p className="text-sm">Нажмите + чтобы добавить упражнение</p></div>;
}

function ClearMainScreenModal({ closeModal, clearMainScreen }) {
  return (
    <ModalShell title="ОЧИСТИТЬ ЭКРАН" closeModal={closeModal} compact>
      <div className="p-4 space-y-4">
        <p className="text-sm mutedtext text-center leading-relaxed">
          Очистить карточки с главного экрана? Подходы останутся в истории и статистике.
        </p>
        <div className="grid grid-cols-2 gap-2">
          <button type="button" onClick={clearMainScreen} className="h-12 bgdanger text-white font-bold rounded-lg">ОЧИСТИТЬ</button>
          <button type="button" onClick={closeModal} className="h-12 muted mutedtext font-bold rounded-lg">ОТМЕНА</button>
        </div>
      </div>
    </ModalShell>
  );
}

function LibraryModal({ library, setLibrary, closeModal, showToast }) {
  const [name, setName] = useState("");
  const [confirm, setConfirm] = useState(null);
  const addExercise = () => {
    const next = name.trim(); if (!next) return;
    if (library.some((item) => item.name.toLowerCase() === next.toLowerCase())) { showToast("Уже в базе"); return; }
    setLibrary([{ id: uid(), name: next }, ...library]); setName("");
  };
  return <ModalShell title="УПРАЖНЕНИЯ" closeModal={closeModal}><div className="p-4 border-b borderx flex gap-2 shrink-0"><input value={name} onChange={(e) => setName(e.target.value)} onKeyDown={(e) => e.key === "Enter" && addExercise()} placeholder="Новое упражнение..." className="flex-1 h-8 input rounded-lg px-2.5 focus:outline-none" /><button onClick={addExercise} className="h-8 w-8 bgprimary rounded-lg flex items-center justify-center"><Plus className="w-5 h-5" /></button></div><div className="flex-1 overflow-y-auto p-2 no-scrollbar">{library.map((exercise) => <div key={exercise.id} className="flex items-center justify-between py-[8.4px] px-3 border-b borderx"><span className="font-medium text-[18.9px] truncate">{exercise.name}</span>{confirm === exercise.id ? <div className="flex gap-2 shrink-0"><button onClick={() => setLibrary(library.filter((item) => item.id !== exercise.id))} className="text-[10px] font-bold danger px-2 py-1 rounded" style={{ background: "hsl(var(--danger)/.12)" }}>УДАЛИТЬ</button><button onClick={() => setConfirm(null)} className="text-[10px] font-bold mutedtext muted px-2 py-1 rounded">НЕТ</button></div> : <button onClick={() => setConfirm(exercise.id)} className="p-2 -mr-2 mutedtext"><Trash className="w-4 h-4" /></button>}</div>)}</div></ModalShell>;
}

function SelectExerciseModal({ library, activeWorkout, setActiveWorkout, closeModal }) {
  const [selected, setSelected] = useState([]);
  const activeIds = activeWorkout.map((item) => item.templateId);
  const submit = () => {
    const newExercises = selected.map((id, index) => { const t = library.find((item) => item.id === id); return { id: uid(), templateId: id, name: t?.name || "Упражнение", sets: [], order: activeWorkout.length + index }; });
    setActiveWorkout([...activeWorkout, ...newExercises]); closeModal();
  };
  return <ModalShell title="ДОБАВИТЬ" closeModal={closeModal}><div className="flex-1 overflow-y-auto p-2 no-scrollbar">{library.map((exercise) => { const active = activeIds.includes(exercise.id); const isSelected = selected.includes(exercise.id); const selIndex = selected.indexOf(exercise.id); return <div key={exercise.id} onClick={() => !active && setSelected((prev) => isSelected ? prev.filter((id) => id !== exercise.id) : [...prev, exercise.id])} className={`flex items-center justify-between py-3 px-4 border-b borderx rounded-lg mb-1 ${active ? "opacity-40" : isSelected ? "primary" : ""}`} style={{ background: isSelected ? "hsl(var(--primary)/.1)" : "transparent" }}><span className="font-medium text-sm truncate">{exercise.name}</span>{active && <span className="text-[10px] font-bold muted px-2 py-1 rounded shrink-0">ДОБАВЛЕНО</span>}{isSelected && <span className="w-6 h-6 rounded-full bgprimary flex items-center justify-center text-xs font-black shrink-0">{selIndex + 1}</span>}</div>; })}</div><div className="p-4 border-t borderx"><button onClick={submit} disabled={!selected.length} className="w-full h-12 bgprimary font-bold rounded-lg disabled:opacity-50">ДОБАВИТЬ {selected.length ? `(${selected.length})` : ""}</button></div></ModalShell>;
}

function StatsModal({ history, library, openModal, closeModal }) {
  const [period, setPeriod] = useState("неделя");
  const [chartOffset, setChartOffset] = useState(0);
  const [filterEx, setFilterEx] = useState("all");
  const [filterOpen, setFilterOpen] = useState(false);
  const [chartMetric, setChartMetric] = useState("reps");
  const [dayPopup, setDayPopup] = useState(null);
  const swipeStartRef = useRef(null);
  const chartScrollRef = useRef(null);
  const periods = ["сегодня", "неделя", "месяц", "год"];

  // Сброс offset при смене периода
  const handleSetPeriod = (p) => { setPeriod(p); setChartOffset(0); };

  const handleSwipeStart = (event) => {
    const touch = event.touches?.[0];
    if (!touch) return;
    swipeStartRef.current = { x: touch.clientX, y: touch.clientY };
  };

  const handleSwipeEnd = (event) => {
    if (!swipeStartRef.current) return;
    const touch = event.changedTouches?.[0];
    if (!touch) return;
    const dx = touch.clientX - swipeStartRef.current.x;
    const dy = touch.clientY - swipeStartRef.current.y;
    swipeStartRef.current = null;
    if (Math.abs(dx) < 50 || Math.abs(dx) < Math.abs(dy)) return;
    handleSetPeriod(periods[Math.max(0, Math.min(periods.length - 1, periods.indexOf(period) + (dx < 0 ? 1 : -1)))]);
  };

  // Опорная дата с учётом offset
  const anchorDate = useMemo(() => {
    const now = new Date();
    if (period === "неделя") {
      const day = now.getDay();
      const diffToMon = day === 0 ? -6 : 1 - day;
      const mon = new Date(now.getFullYear(), now.getMonth(), now.getDate() + diffToMon + chartOffset * 7);
      return mon;
    }
    if (period === "месяц") return new Date(now.getFullYear(), now.getMonth() + chartOffset, 1);
    if (period === "год") return new Date(now.getFullYear() + chartOffset, 0, 1);
    return now;
  }, [period, chartOffset]);

  // Подпись диаграммы
  const chartLabel = useMemo(() => {
    if (period === "неделя") {
      // Номер недели в году
      const jan1 = new Date(anchorDate.getFullYear(), 0, 1);
      const weekNum = Math.ceil(((anchorDate.getTime() - jan1.getTime()) / 86400000 + jan1.getDay() + 1) / 7);
      return `Неделя №${weekNum}`;
    }
    if (period === "месяц") return ruDate(anchorDate, { month: "long" }).replace(/^./, (c) => c.toUpperCase());
    if (period === "год") return String(anchorDate.getFullYear());
    return "";
  }, [period, anchorDate]);

  // Вычисляем границы текущего периода
  const periodBounds = useMemo(() => {
    const now = new Date();
    if (period === "сегодня") {
      const start = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0);
      const end = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 23, 59, 59, 999);
      return { start, end };
    }
    if (period === "неделя") {
      const sun = new Date(anchorDate.getFullYear(), anchorDate.getMonth(), anchorDate.getDate() + 6, 23, 59, 59, 999);
      return { start: anchorDate, end: sun };
    }
    if (period === "месяц") {
      const start = new Date(anchorDate.getFullYear(), anchorDate.getMonth(), 1, 0, 0, 0, 0);
      const end = new Date(anchorDate.getFullYear(), anchorDate.getMonth() + 1, 0, 23, 59, 59, 999);
      return { start, end };
    }
    if (period === "год") {
      const start = new Date(anchorDate.getFullYear(), 0, 1, 0, 0, 0, 0);
      const end = new Date(anchorDate.getFullYear(), 11, 31, 23, 59, 59, 999);
      return { start, end };
    }
    return { start: new Date(0), end: new Date() };
  }, [period, anchorDate]);

  const filtered = useMemo(() => {
    const base = history.filter((set) => filterEx === "all" || set.templateId === filterEx);
    return base.filter((set) => {
      const ts = set.timestamp;
      return ts >= periodBounds.start.getTime() && ts <= periodBounds.end.getTime();
    });
  }, [history, filterEx, periodBounds]);

  // Данные для диаграммы
  const chartData = useMemo(() => {
    const allFiltered = history.filter((set) => filterEx === "all" || set.templateId === filterEx);
    if (period === "сегодня") {
      const now = new Date();
      return Array.from({ length: 24 }, (_, i) => {
        const sets = allFiltered.filter((s) => {
          const d = new Date(s.timestamp);
          return d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth() && d.getDate() === now.getDate() && d.getHours() === i;
        });
        return { label: `${i}`, sets: sets.length, reps: sets.reduce((a, s) => a + s.reps, 0), tonnage: sets.reduce((a, s) => a + s.reps * s.weight, 0) };
      });
    }
    if (period === "год") {
      const year = anchorDate.getFullYear();
      const nowMonth = new Date().getMonth();
      const nowYear = new Date().getFullYear();
      return Array.from({ length: 12 }, (_, i) => {
        const d = new Date(year, i, 1);
        const sets = allFiltered.filter((s) => { const sd = new Date(s.timestamp); return sd.getMonth() === i && sd.getFullYear() === year; });
        return { label: ruDate(d, { month: "short" }).replace("мая", "май"), sets: sets.length, reps: sets.reduce((a, s) => a + s.reps, 0), tonnage: sets.reduce((a, s) => a + s.reps * s.weight, 0), isToday: year === nowYear && i === nowMonth, date: d, dateType: "month" as const };
      });
    }
    if (period === "месяц") {
      const daysInMonth = new Date(anchorDate.getFullYear(), anchorDate.getMonth() + 1, 0).getDate();
      const today = new Date();
      return Array.from({ length: daysInMonth }, (_, i) => {
        const d = new Date(anchorDate.getFullYear(), anchorDate.getMonth(), i + 1);
        const key = d.toDateString();
        const sets = allFiltered.filter((s) => new Date(s.timestamp).toDateString() === key);
        return { label: String(i + 1), sets: sets.length, reps: sets.reduce((a, s) => a + s.reps, 0), tonnage: sets.reduce((a, s) => a + s.reps * s.weight, 0), isToday: d.toDateString() === today.toDateString(), date: d, dateType: "day" as const };
      });
    }
    // неделя
    const today = new Date();
    return Array.from({ length: 7 }, (_, i) => {
      const d = new Date(anchorDate.getFullYear(), anchorDate.getMonth(), anchorDate.getDate() + i);
      const key = d.toDateString();
      const sets = allFiltered.filter((s) => new Date(s.timestamp).toDateString() === key);
      return { label: dayLabel(d), sets: sets.length, reps: sets.reduce((a, s) => a + s.reps, 0), tonnage: sets.reduce((a, s) => a + s.reps * s.weight, 0), isToday: d.toDateString() === today.toDateString(), date: d, dateType: "day" as const };
    });
  }, [history, filterEx, period, anchorDate]);

  const chartMetricLabel = chartMetric === "sets" ? "подходов" : chartMetric === "tonnage" ? "кг" : "пвт";
  const maxChartValue = Math.max(1, ...chartData.map((item) => item[chartMetric]));

  useEffect(() => {
    if (period !== "месяц") return;
    const frame = requestAnimationFrame(() => {
      const el = chartScrollRef.current;
      if (el) el.scrollLeft = el.scrollWidth;
    });
    return () => cancelAnimationFrame(frame);
  }, [period, filterEx, chartData.length]);

  const totalSets = filtered.length;
  const totalReps = filtered.reduce((a, s) => a + s.reps, 0);
  const tonnage = filtered.reduce((a, s) => a + s.reps * s.weight, 0);
  const options = [{ id: "all", name: "Все упражнения" }, ...library];
  const selectedName = options.find((x) => x.id === filterEx)?.name || "Все упражнения";

  const isScrollable = period === "месяц";
  const showNav = period !== "сегодня";

  // Данные для popup
  const popupSets = useMemo(() => {
    if (!dayPopup) return [];
    const allFiltered = history.filter((set) => filterEx === "all" || set.templateId === filterEx);
    if (dayPopup.dateType === "month") {
      return allFiltered.filter((s) => { const sd = new Date(s.timestamp); return sd.getMonth() === dayPopup.date.getMonth() && sd.getFullYear() === dayPopup.date.getFullYear(); });
    }
    return allFiltered.filter((s) => new Date(s.timestamp).toDateString() === dayPopup.date.toDateString());
  }, [dayPopup, history, filterEx]);

  const popupGroups = useMemo(() => {
    return Object.values(popupSets.reduce((acc, set) => {
      if (!acc[set.templateId]) acc[set.templateId] = { name: set.exerciseName, sets: [] };
      acc[set.templateId].sets.push(set);
      return acc;
    }, {} as Record<string, { name: string; sets: typeof popupSets }>));
  }, [popupSets]);

  const popupTitle = dayPopup ? (dayPopup.dateType === "month"
    ? ruDate(dayPopup.date, { month: "long", year: "numeric" })
    : ruDate(dayPopup.date, { day: "numeric", month: "long" })) : "";

  return <ModalShell full title="СТАТИСТИКА" closeModal={closeModal} titleStyle={{ marginLeft: "-1cm" }} right={<button onClick={() => openModal("calendar")} className="p-2 muted rounded-lg primary"><CalendarIcon /></button>}><div className="flex-1 overflow-y-auto p-4 space-y-3 no-scrollbar" onTouchStart={handleSwipeStart} onTouchEnd={handleSwipeEnd}><div className="flex muted p-1 rounded-lg">{periods.map((item) => <button key={item} onClick={() => handleSetPeriod(item)} className={`flex-1 py-1.5 text-xs font-bold uppercase rounded-md ${period === item ? "card primary shadow" : "mutedtext"}`}>{item}</button>)}</div><div className="flex justify-center"><div className="relative w-[72%]"><button onClick={() => setFilterOpen((v) => !v)} className="w-full h-9 card border borderx px-3 rounded-lg text-xs text-center primary font-bold flex items-center justify-center gap-2"><span className="truncate">{selectedName}</span><span className="mutedtext text-[9px]">▾</span></button>{filterOpen && <div className="absolute left-0 right-0 top-full mt-2 z-50 card border borderx rounded-xl shadow-lg overflow-hidden max-h-48 overflow-y-auto no-scrollbar fade">{options.map((option) => <button key={option.id} onClick={() => { setFilterEx(option.id); setFilterOpen(false); }} className={`w-full px-3 py-2 text-xs text-center font-bold border-b borderx ${filterEx === option.id ? "primary" : ""}`}>{option.name}</button>)}</div>}</div></div><div className="text-center py-3 border borderx rounded-2xl card"><button type="button" onClick={() => setChartMetric("reps")} className={`inline-block px-8 rounded-xl py-2 ${chartMetric === "reps" ? "border border-[hsl(var(--primary))]" : "border border-transparent"}`}><div className="text-5xl font-mono font-bold text-white leading-none mb-1">{formatNumber(totalReps)}</div><div className="text-xs font-bold mutedtext uppercase tracking-widest">пвт</div></button><div className="grid grid-cols-2 gap-1.5 mt-3 px-5"><button type="button" onClick={() => setChartMetric("sets")} className={`rounded-xl py-2 ${chartMetric === "sets" ? "border border-[hsl(var(--primary))]" : "border border-transparent"}`}><div className="text-3xl font-mono font-bold leading-none mb-1">{formatNumber(totalSets)}</div><div className="text-[10px] font-bold mutedtext uppercase tracking-widest">ПОДХОДОВ</div></button><button type="button" onClick={() => setChartMetric("tonnage")} className={`rounded-xl py-2 ${chartMetric === "tonnage" ? "border border-[hsl(var(--primary))]" : "border border-transparent"}`}><div className="text-3xl font-mono font-bold leading-none mb-1">{formatNumber(tonnage)}</div><div className="text-[10px] font-bold mutedtext uppercase tracking-widest">ТОННАЖ</div></button></div></div>{period !== "сегодня" && <div className="border borderx rounded-2xl p-3 card overflow-hidden relative"><div className="flex items-center justify-between mb-2"><button onClick={() => setChartOffset((v) => v - 1)} className="w-7 h-7 flex items-center justify-center mutedtext hover:primary rounded-lg muted text-base leading-none">‹</button><span className="text-xs font-bold primary">{chartLabel}</span><button onClick={() => setChartOffset((v) => v + 1)} className="w-7 h-7 flex items-center justify-center mutedtext hover:primary rounded-lg muted text-base leading-none">›</button></div><div ref={chartScrollRef} className={`${isScrollable ? "gap-[1px] h-[245px]" : "gap-1 h-48"} flex overflow-x-auto no-scrollbar items-stretch pb-1`}>{chartData.map((item, index) => <div key={`${item.label}_${index}`} onClick={() => item.date && setDayPopup(dayPopup?.date?.toDateString() === item.date.toDateString() && dayPopup?.dateType === item.dateType ? null : item)} className="flex flex-col items-center justify-end shrink-0 min-w-0 cursor-pointer" style={{ width: isScrollable ? `calc((100% - ${chartData.length - 1}px) / ${chartData.length})` : period === "год" ? "calc((100% - 11 * 0.25rem) / 12)" : "calc((100% - 6 * 0.25rem) / 7)" }}><div className={`${isScrollable ? "h-[180px]" : "h-[148px]"} w-full flex items-end shrink-0`}><div className="w-full rounded-sm relative" title={chartMetricLabel} style={{ height: `${Math.max(isScrollable ? 6 : 10, item[chartMetric] / maxChartValue * 100)}%`, background: item.isToday ? "rgba(59,130,246,0.3)" : "hsl(var(--primary)/.2)" }}>{item[chartMetric] > 0 && <span className="absolute top-[-14px] left-1/2 font-mono font-bold whitespace-nowrap" style={{ fontSize: "7px", lineHeight: 1, transform: "translateX(-50%)", color: "white" }}>{formatNumber(item[chartMetric])}</span>}<div className="absolute bottom-0 left-0 right-0" style={{ height: "100%", background: item.isToday ? "#3b82f6" : "hsl(var(--primary)/.7)" }} /></div></div><div className={`${isScrollable ? "h-12 text-[7px]" : "h-5 text-[10px]"} mutedtext font-mono leading-none flex items-center justify-center w-full shrink-0 pt-1`}><span className="block whitespace-nowrap" style={isScrollable ? { transform: index % 2 ? "translateY(8px)" : "translateY(0)" } : undefined}>{item.label}</span></div></div>)}</div>{dayPopup && <div className="absolute left-3 right-3 bottom-3 card border borderx rounded-xl shadow-xl z-20 fade overflow-hidden" style={{ maxHeight: "260px" }}><div className="flex items-center justify-between px-3 py-2 border-b borderx"><span className="text-xs font-bold primary uppercase">{popupTitle}</span><button onClick={() => setDayPopup(null)} className="mutedtext text-base leading-none w-6 h-6 flex items-center justify-center">×</button></div>{popupGroups.length === 0 ? <p className="text-xs mutedtext text-center py-4">Нет данных</p> : <div className="overflow-y-auto no-scrollbar" style={{ maxHeight: "200px" }}>{popupGroups.map((g) => <div key={g.name} className="px-3 py-2 border-b borderx last:border-b-0"><div className="flex items-center justify-between"><span className="text-xs font-bold uppercase truncate">{g.name}</span><span className="font-mono text-xs shrink-0 flex gap-2 ml-2"><span><span className="text-white">{g.sets.length}</span> <span className="mutedtext">подх.</span></span><span><span className="text-white">{g.sets.reduce((s, x) => s + x.reps, 0)}</span> <span className="mutedtext">пвт</span></span><span><span className="text-white">{formatNumber(g.sets.reduce((s, x) => s + x.reps * x.weight, 0))}</span> <span className="mutedtext">кг</span></span></span></div></div>)}</div>}</div>}</div>}</div></ModalShell>;
}

function ExerciseHistoryModal({ exercise, history, closeModal }) {
  const sets = history.filter((set) => set.templateId === exercise.id && new Date(set.timestamp).toDateString() === exercise.date.toDateString());
  const reps = sets.reduce((sum, set) => sum + set.reps, 0);
  const tonnage = sets.reduce((sum, set) => sum + set.reps * set.weight, 0);

  return (
    <ModalShell full title={exercise.name} closeModal={closeModal}>
      <div className="p-4 shrink-0 card border-b borderx flex justify-around text-center">
        <div><div className="text-xl font-mono font-bold">{sets.length}</div><div className="text-[10px] font-bold mutedtext uppercase">ПОДХОДОВ</div></div>
        <div><div className="text-xl font-mono font-bold">{reps}</div><div className="text-[10px] font-bold mutedtext uppercase">пвт</div></div>
        <div><div className="text-xl font-mono font-bold">{tonnage}</div><div className="text-[10px] font-bold mutedtext uppercase">ТОННАЖ</div></div>
      </div>
      <div className="flex-1 overflow-y-auto p-4 no-scrollbar">
        <div className="divide-y border borderx rounded-xl card overflow-hidden">
          {sets.map((set, index) => (
            <div key={set.id} className="flex items-center py-2 px-3 gap-4 text-sm leading-none">
              <span className="w-8 mutedtext font-mono text-xs">#{index + 1}</span>
              <span className="w-16 font-mono font-bold whitespace-nowrap" style={{ marginRight: "0.5cm" }}><span className="text-[17px] text-white">{set.reps}</span> <span className="text-[10px] mutedtext">пвт</span></span>
              <span className="w-16 font-mono font-bold whitespace-nowrap">{set.isBW ? <span className="text-[10px] mutedtext">СВ</span> : <><span className="text-[17px] text-white">{set.weight}</span> <span className="text-[10px] mutedtext">кг</span></>}</span>
              <span className="flex-1 text-right text-[10px] mutedtext font-mono">{timeLabel(set.timestamp)}</span>
            </div>
          ))}
        </div>
      </div>
    </ModalShell>
  );
}

function CalendarModal({ history, setHistory, closeModal, openExerciseHistory }) {
  const [selectedDate, setSelectedDate] = useState(new Date());
  const [confirmDelete, setConfirmDelete] = useState(null);
  const deletePressTimerRef = useRef(null);
  const justLongPressedRef = useRef(false);
  const monthDays = Array.from({ length: 42 }, (_, i) => { const d = new Date(selectedDate); d.setDate(1); d.setDate(d.getDate() - ((d.getDay() + 6) % 7) + i); return d; });
  const selectedSets = history.filter((s) => new Date(s.timestamp).toDateString() === selectedDate.toDateString());
  const groups = Object.values(selectedSets.reduce((acc, set) => { if (!acc[set.templateId]) acc[set.templateId] = { id: set.templateId, name: set.exerciseName, sets: [] }; acc[set.templateId].sets.push(set); return acc; }, {}));

  const startDeletePress = (event, exercise) => {
    event.preventDefault();
    event.stopPropagation();
    clearTimeout(deletePressTimerRef.current);
    deletePressTimerRef.current = setTimeout(() => {
      justLongPressedRef.current = true;
      setConfirmDelete(exercise);
      navigator.vibrate?.(35);
      setTimeout(() => { justLongPressedRef.current = false; }, 300);
    }, 520);
  };

  const cancelDeletePress = () => {
    clearTimeout(deletePressTimerRef.current);
    deletePressTimerRef.current = null;
  };

  const deleteConfirmedExercise = () => {
    if (!confirmDelete) return;
    setHistory((prev) => prev.filter((set) => !(set.templateId === confirmDelete.id && new Date(set.timestamp).toDateString() === selectedDate.toDateString())));
    setConfirmDelete(null);
  };

  useEffect(() => () => clearTimeout(deletePressTimerRef.current), []);

  const shiftMonth = (delta) => {
    setSelectedDate((prev) => {
      const next = new Date(prev);
      const targetMonth = next.getMonth() + delta;
      next.setMonth(targetMonth);
      if (next.getMonth() !== ((targetMonth % 12) + 12) % 12) {
        next.setDate(0);
      }
      return next;
    });
  };

  const titleNode = (
    <div className="flex items-center justify-center gap-2">
      <button onClick={() => shiftMonth(-1)} className="p-1 mutedtext hover:text-white active:scale-95"><ChevronLeft className="w-5 h-5" /></button>
      <span className="min-w-[130px] text-center inline-block">{ruDate(selectedDate, { month: "long", year: "numeric" })}</span>
      <button onClick={() => shiftMonth(1)} className="p-1 mutedtext hover:text-white active:scale-95"><ChevronRight className="w-5 h-5" /></button>
    </div>
  );

  return <ModalShell full title={titleNode} closeModal={closeModal}><div className="p-4 shrink-0 border-b borderx"><div className="grid grid-cols-7 mb-2 text-center text-[10px] font-bold mutedtext">{["ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ", "ВС"].map((d) => <div key={d}>{d}</div>)}</div><div className="grid grid-cols-7 gap-1">{monthDays.map((day) => { const has = history.some((s) => new Date(s.timestamp).toDateString() === day.toDateString()); return <button key={day.toISOString()} onClick={() => setSelectedDate(day)} className={`aspect-square flex flex-col items-center justify-center rounded-lg text-sm relative ${day.getMonth() !== selectedDate.getMonth() ? "opacity-30" : ""} ${day.toDateString() === selectedDate.toDateString() ? "border border-[hsl(var(--primary))] font-bold" : ""}`}>{day.getDate()}{has && <div className="w-1 h-1 bgprimary rounded-full absolute bottom-1" />}</button>; })}</div></div><div className="flex-1 overflow-y-auto p-4 no-scrollbar"><div className="flex items-center justify-between mb-4"><h3 className="text-xs font-bold mutedtext uppercase">Тренировка за {ruDate(selectedDate, { day: "numeric", month: "long" })}</h3>{groups.length > 0 && <div className="flex items-center gap-3 shrink-0"><span className="font-mono text-xs whitespace-nowrap"><span className="text-white font-bold">{selectedSets.length}</span> <span className="mutedtext">подх.</span></span><span className="font-mono text-xs whitespace-nowrap"><span className="text-white font-bold">{selectedSets.reduce((sum, s) => sum + s.reps, 0)}</span> <span className="mutedtext">пвт</span></span><span className="font-mono text-xs whitespace-nowrap"><span className="text-white font-bold">{formatNumber(selectedSets.reduce((sum, s) => sum + s.reps * s.weight, 0))}</span> <span className="mutedtext">кг</span></span></div>}</div>{!groups.length ? <p className="text-sm mutedtext text-center py-8">Нет данных</p> : <div className="space-y-2">{groups.map((exercise) => { const isDeleting = confirmDelete?.id === exercise.id; return <div key={exercise.id} className="w-full card border borderx rounded-xl overflow-hidden">{isDeleting ? <div className="flex items-center justify-between py-3 px-4"><span className="font-bold text-sm uppercase truncate danger">{exercise.name}</span><div className="flex gap-2 shrink-0"><button onClick={deleteConfirmedExercise} className="text-[10px] font-bold danger px-3 py-1.5 rounded" style={{ background: "hsl(var(--danger)/.12)" }}>УДАЛИТЬ</button><button onClick={() => setConfirmDelete(null)} className="text-[10px] font-bold mutedtext muted px-3 py-1.5 rounded">НЕТ</button></div></div> : <button onMouseDown={(event) => startDeletePress(event, exercise)} onMouseUp={cancelDeletePress} onMouseLeave={cancelDeletePress} onTouchStart={(event) => startDeletePress(event, exercise)} onTouchEnd={cancelDeletePress} onTouchCancel={cancelDeletePress} onClick={() => { if (justLongPressedRef.current) return; openExerciseHistory({ id: exercise.id, name: exercise.name, date: selectedDate }); }} className="w-full flex items-center justify-between py-2 px-4 text-left"><span className="font-bold text-sm uppercase truncate">{exercise.name}</span><span className="font-mono shrink-0 whitespace-nowrap flex items-center gap-2"><span><span className="text-xs text-white">{exercise.sets.length}</span> <span className="text-[10px] mutedtext py-[1mm] inline-block">подх.</span></span><span><span className="text-xs text-white">{exercise.sets.reduce((sum, set) => sum + set.reps, 0)}</span> <span className="text-[10px] mutedtext">пвт</span></span><span><span className="text-xs text-white">{formatNumber(exercise.sets.reduce((sum, set) => sum + set.reps * set.weight, 0))}</span> <span className="text-[10px] mutedtext">кг</span></span></span></button>}</div>; })}</div>}</div></ModalShell>;
}

function SettingsModal({ library, activeWorkout, history, setLibrary, setActiveWorkout, setHistory, closeModal, showToast }) {
  const fileInputRef = useRef(null);
  const [confirmClearAll, setConfirmClearAll] = useState(false);
  const [confirmDeleteAudio, setConfirmDeleteAudio] = useState(false);
  const [alarmSource, setAlarmSource] = useState(() => {
    if (!isStorageAvailable) return "builtin";
    return localStorage.getItem("wt_alarm_source") || "builtin";
  });
  const [customFileName, setCustomFileName] = useState("");
  const audioInputRef = useRef(null);
  const testAudioRef = useRef(null);
  const [autoBackups] = useState<any[]>(() => readAutoBackups());
  const [confirmRestoreId, setConfirmRestoreId] = useState<any>(null);

  useEffect(() => {
    loadAudioFile().then((data) => {
      if (data?.name) setCustomFileName(data.name);
    });
  }, []);

  const handleAlarmSourceChange = (source) => {
    setAlarmSource(source);
    if (isStorageAvailable) localStorage.setItem("wt_alarm_source", source);
  };

  const handleAudioFileSelect = async (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    try {
      await saveAudioFile(file);
      setCustomFileName(file.name);
      handleAlarmSourceChange("custom");
      showToast("Мелодия сохранена");
    } catch {
      showToast("Ошибка сохранения");
    }
    if (audioInputRef.current) audioInputRef.current.value = "";
  };

  const handleDeleteAudio = async () => {
    await deleteAudioFile();
    setCustomFileName("");
    setConfirmDeleteAudio(false);
    handleAlarmSourceChange("builtin");
    showToast("Мелодия удалена");
  };

  const restoreAutoBackup = (snapshot: any) => {
    const parsed = sanitizeBackupData(snapshot?.data);
    if (!parsed) { showToast("Бэкап поврежден"); return; }
    if (parsed.library) setLibrary(parsed.library);
    if (parsed.activeWorkout) setActiveWorkout(parsed.activeWorkout);
    if (parsed.history) setHistory(parsed.history);
    setConfirmRestoreId(null);
    showToast("Данные восстановлены");
    closeModal();
  };

  const testAlarm = async () => {
    if (testAudioRef.current) { testAudioRef.current.pause(); testAudioRef.current = null; }
    const source = alarmSource;
    if (source === "custom") {
      try {
        const audioData = await loadAudioFile();
        if (audioData?.data) {
          const blob = new Blob([audioData.data], { type: audioData.type || "audio/mpeg" });
          const url = URL.createObjectURL(blob);
          const audio = new Audio(url);
          testAudioRef.current = audio;
          audio.play().catch(() => {});
          audio.onended = () => { URL.revokeObjectURL(url); testAudioRef.current = null; };
          return;
        }
      } catch {}
    }
    // Built-in test
    try {
      const AudioContextClass = window.AudioContext || window.webkitAudioContext;
      if (!AudioContextClass) return;
      const context = new AudioContextClass();
      context.resume?.();
      const start = context.currentTime;
      for (let i = 0; i < 6; i += 1) {
        const offset = i * 0.25;
        const oscillator = context.createOscillator();
        const gain = context.createGain();
        oscillator.type = "square";
        oscillator.frequency.setValueAtTime(i % 2 ? 1040 : 820, start + offset);
        gain.gain.setValueAtTime(0.0001, start + offset);
        gain.gain.exponentialRampToValueAtTime(0.5, start + offset + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, start + offset + 0.2);
        oscillator.connect(gain);
        gain.connect(context.destination);
        oscillator.start(start + offset);
        oscillator.stop(start + offset + 0.22);
      }
    } catch {}
  };

  const exportData = async () => {
    const fileName = backupFileName();
    const jsonStr = JSON.stringify(createBackupPayload(library, activeWorkout, history), null, 2);

    // Try Capacitor native: write to cache, then share
    if (!__IS_PWA__) {
      try {
        const { Filesystem, Directory } = await import("@capacitor/filesystem");
        const { Share } = await import("@capacitor/share");
        const result = await Filesystem.writeFile({
          path: fileName,
          data: btoa(unescape(encodeURIComponent(jsonStr))),
          directory: Directory.Cache,
        });
        await Share.share({
          title: "KAS-active backup",
          url: result.uri,
        });
        showToast("Экспорт завершен");
        return;
      } catch {}
    }

    // Web fallback
    const blob = new Blob([jsonStr], { type: "application/json" });
    try {
      if (typeof window.showSaveFilePicker === "function") {
        const handle = await window.showSaveFilePicker({
          suggestedName: fileName,
          types: [{ description: "JSON", accept: { "application/json": [".json"] } }],
        });
        const writable = await handle.createWritable();
        await writable.write(blob);
        await writable.close();
        showToast("Экспорт завершен");
        return;
      }
    } catch (e) {
      if (e?.name === "AbortError") return;
    }

    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = fileName;
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    setTimeout(() => { document.body.removeChild(a); URL.revokeObjectURL(url); }, 200);
    showToast("Экспорт завершен");
  };
  const importData = (event) => { const file = event.target.files?.[0]; if (!file) return; const reader = new FileReader(); reader.onload = () => { try { const parsed = sanitizeBackupData(JSON.parse(String(reader.result))); if (!parsed) { showToast("Ошибка файла"); return; } if (parsed.library) setLibrary(parsed.library); if (parsed.activeWorkout) setActiveWorkout(parsed.activeWorkout); if (parsed.history) setHistory(parsed.history); showToast("Импорт завершен"); closeModal(); } catch { showToast("Ошибка файла"); } finally { if (fileInputRef.current) fileInputRef.current.value = ""; } }; reader.readAsText(file); };
  return <ModalShell title="НАСТРОЙКИ" closeModal={closeModal}><div className="p-4 space-y-6 overflow-y-auto no-scrollbar"><div className="space-y-3"><h3 className="text-xs font-bold mutedtext uppercase text-center">МЕЛОДИЯ ТАЙМЕРА</h3><div className="w-[70%] mx-auto space-y-2"><button onClick={() => handleAlarmSourceChange("builtin")} className={`w-full h-10 rounded-lg font-bold text-xs flex items-center justify-center ${alarmSource === "builtin" ? "primary border" : "muted mutedtext"}`} style={alarmSource === "builtin" ? { background: "hsl(var(--primary)/.1)", borderColor: "hsl(var(--primary)/.3)" } : {}}>ВСТРОЕННЫЙ СИГНАЛ</button><button onClick={() => customFileName ? handleAlarmSourceChange("custom") : audioInputRef.current?.click()} className={`w-full h-10 rounded-lg font-bold text-xs flex items-center justify-center ${alarmSource === "custom" ? "primary border" : "muted mutedtext"}`} style={alarmSource === "custom" ? { background: "hsl(var(--primary)/.1)", borderColor: "hsl(var(--primary)/.3)" } : {}}>СВОЙ ФАЙЛ{customFileName ? ` ✓` : ""}</button>{customFileName && <p className="text-[10px] mutedtext text-center truncate">♪ {customFileName}</p>}<div className="flex gap-2"><label className="flex-1 h-9 rounded-lg font-bold text-[10px] flex items-center justify-center cursor-pointer muted mutedtext">ВЫБРАТЬ<input ref={audioInputRef} type="file" accept="audio/*" className="hidden" onChange={handleAudioFileSelect} /></label><button onClick={testAlarm} className="flex-1 h-9 rounded-lg font-bold text-[10px] flex items-center justify-center muted primary">▶ ТЕСТ</button>{customFileName && !confirmDeleteAudio && <button onClick={() => setConfirmDeleteAudio(true)} className="flex-1 h-9 rounded-lg font-bold text-[10px] flex items-center justify-center danger" style={{ background: "hsl(var(--danger)/.1)" }}>УДАЛИТЬ</button>}</div>{confirmDeleteAudio && <div className="flex gap-2"><button onClick={handleDeleteAudio} className="flex-1 h-9 rounded-lg font-bold text-[10px] flex items-center justify-center text-white bgdanger">ДА, УДАЛИТЬ</button><button onClick={() => setConfirmDeleteAudio(false)} className="flex-1 h-9 rounded-lg font-bold text-[10px] flex items-center justify-center muted mutedtext">ОТМЕНА</button></div>}</div></div><div className="space-y-3"><h3 className="text-xs font-bold mutedtext uppercase text-center">ДАННЫЕ</h3><button onClick={exportData} className="w-[70%] mx-auto h-12 rounded-lg font-bold primary border flex items-center justify-center gap-2" style={{ background: "hsl(var(--primary)/.1)", borderColor: "hsl(var(--primary)/.2)" }}><ExportIcon className="w-5 h-5" />ЭКСПОРТ ДАННЫХ</button><label className="w-[70%] mx-auto flex items-center justify-center gap-2 h-12 rounded-lg font-bold cursor-pointer" style={{ background: "rgba(59,130,246,.1)", color: "#3b82f6", border: "1px solid rgba(59,130,246,.2)" }}><ImportIcon className="w-5 h-5" />ИМПОРТ ДАННЫХ<input ref={fileInputRef} type="file" accept=".json,application/json" className="hidden" onChange={importData} /></label></div><div className="space-y-3"><h3 className="text-xs font-bold mutedtext uppercase text-center">АВТОБЭКАПЫ</h3>{autoBackups.length === 0 ? <p className="text-[10px] mutedtext text-center px-6 leading-relaxed">Пока нет ни одного автобэкапа. Они создаются автоматически раз в день, хранится 7 последних.</p> : <><div className="w-[85%] mx-auto space-y-2">{autoBackups.map((snapshot) => <div key={snapshot.id || snapshot.date} className="card border borderx rounded-lg p-2.5 flex items-center justify-between gap-2"><div className="min-w-0"><p className="text-xs font-bold truncate">{snapshot.date}</p><p className="text-[10px] mutedtext font-mono">{snapshot.data?.history?.length ?? 0} подх. · {snapshot.data?.library?.length ?? 0} упр.{snapshot.createdAt ? ` · ${timeLabel(snapshot.createdAt)}` : ""}</p></div>{confirmRestoreId === (snapshot.id || snapshot.date) ? <div className="flex gap-1 shrink-0"><button onClick={() => restoreAutoBackup(snapshot)} className="text-[10px] font-bold primary px-2 py-1 rounded" style={{ background: "hsl(var(--primary)/.12)" }}>ТОЧНО?</button><button onClick={() => setConfirmRestoreId(null)} className="text-[10px] font-bold mutedtext muted px-2 py-1 rounded">НЕТ</button></div> : <button onClick={() => setConfirmRestoreId(snapshot.id || snapshot.date)} className="text-[10px] font-bold primary border borderx px-2 py-1 rounded shrink-0">ВОССТАНОВИТЬ</button>}</div>)}</div><p className="text-[10px] mutedtext text-center px-6 leading-relaxed">Восстановление заменит текущие данные данными из выбранного автобэкапа.</p></>}</div><div className="space-y-3"><h3 className="text-xs font-bold mutedtext uppercase text-center">ОПАСНАЯ ЗОНА</h3>{confirmClearAll ? <div className="w-[70%] mx-auto space-y-2"><p className="text-xs mutedtext text-center leading-relaxed">Удалить все упражнения, карточки, историю и статистику?</p><div className="grid grid-cols-2 gap-2"><button onClick={() => { setLibrary([]); setActiveWorkout([]); setHistory([]); showToast("Очищено"); closeModal(); }} className="h-12 bgdanger text-white rounded-lg font-bold text-xs">УДАЛИТЬ</button><button onClick={() => setConfirmClearAll(false)} className="h-12 muted mutedtext rounded-lg font-bold text-xs">ОТМЕНА</button></div></div> : <button onClick={() => setConfirmClearAll(true)} className="w-[70%] mx-auto block h-12 danger rounded-lg font-bold" style={{ background: "hsl(var(--danger)/.1)", border: "1px solid hsl(var(--danger)/.2)" }}>ОЧИСТИТЬ ВСЕ ДАННЫЕ</button>}</div><div className="text-center pt-4 border-t borderx"><p className="text-[10px] font-mono mutedtext uppercase">ВЕРСИЯ {APP_VERSION}</p></div></div></ModalShell>;
}

interface RaspiModalProps {
  library: Array<{ id: string; name: string }>;
  history: Array<{
    id: string;
    reps: number;
    weight: number;
    isBW: boolean;
    timestamp: number;
    templateId: string;
    exerciseName: string;
  }>;
  setHistory: React.Dispatch<React.SetStateAction<any[]>>;
  closeModal: () => void;
  showToast: (msg: string) => void;
}

function RaspiModal({ library, history, setHistory, closeModal, showToast }: RaspiModalProps) {
  const [selectedDate, setSelectedDate] = useState(todayKey());
  const [selectedExId, setSelectedExId] = useState("");
  const [reps, setReps] = useState("");
  const [weight, setWeight] = useState("");
  const [isBW, setIsBW] = useState(true);

  const dateSets = useMemo(() => {
    return history.filter((set) => {
      const d = new Date(set.timestamp);
      const pad = (n) => String(n).padStart(2, "0");
      const localDateStr = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
      return localDateStr === selectedDate;
    });
  }, [history, selectedDate]);

  const handleAddSet = () => {
    if (!selectedExId) {
      showToast("Выберите упражнение");
      return;
    }
    if (!isValidReps(reps)) {
      showToast("Неверные повторения");
      return;
    }
    if (!isBW && !isValidWeight(weight)) {
      showToast("Неверный вес");
      return;
    }

    const exercise = library.find((e) => e.id === selectedExId);
    if (!exercise) return;

    const now = new Date();
    const [year, month, day] = selectedDate.split("-").map(Number);
    const targetDate = new Date(year, month - 1, day, now.getHours(), now.getMinutes(), now.getSeconds(), now.getMilliseconds());

    const newSet = {
      id: uid(),
      reps: Number(reps),
      weight: isBW ? 0 : toNumber(weight),
      isBW,
      timestamp: targetDate.getTime(),
      templateId: selectedExId,
      exerciseName: exercise.name,
    };

    setHistory((prev) => [...prev, newSet]);
    setReps("");
    if (!isBW) setWeight("");
    showToast("Подход добавлен");
  };

  const removeSet = (setId: string) => {
    setHistory((prev) => prev.filter((item) => item.id !== setId));
    showToast("Подход удален");
  };

  return (
    <ModalShell title="режим распиздяя" closeModal={closeModal} full right={undefined} titleStyle={undefined}>
      <div className="flex-1 flex flex-col overflow-hidden">
        {/* Date Selector & Inputs Form */}
        <div className="p-4 space-y-4 border-b borderx shrink-0 card">
          <div className="space-y-1">
            <label className="text-[10px] font-bold mutedtext uppercase tracking-wider block">Дата добавления подходов</label>
            <input
              type="date"
              value={selectedDate}
              onChange={(e) => setSelectedDate(e.target.value)}
              className="w-full h-11 input border borderx rounded-xl px-4 font-mono text-center focus:outline-none text-white text-base"
            />
          </div>

          <div className="space-y-1">
            <label className="text-[10px] font-bold mutedtext uppercase tracking-wider block">Упражнение</label>
            <select
              value={selectedExId}
              onChange={(e) => setSelectedExId(e.target.value)}
              className="w-full h-11 input border borderx rounded-xl px-4 focus:outline-none text-white text-sm"
            >
              <option value="" disabled>Выберите упражнение...</option>
              {library.map((ex) => (
                <option key={ex.id} value={ex.id}>{ex.name}</option>
              ))}
            </select>
          </div>

          <div className="flex gap-2">
            <div className="flex-1 space-y-1">
              <label className="text-[10px] font-bold mutedtext uppercase tracking-wider block">Повторения</label>
              <input
                type="number"
                inputMode="numeric"
                placeholder="пвт"
                value={reps}
                onChange={(e) => setReps(e.target.value)}
                className="w-full h-11 input border borderx rounded-xl px-2 font-mono text-center focus:outline-none text-white"
              />
            </div>
            <div className="flex-1 space-y-1">
              <label className="text-[10px] font-bold mutedtext uppercase tracking-wider block">Вес</label>
              <div className="flex w-full">
                <input
                  type="text"
                  inputMode="decimal"
                  placeholder="кг"
                  value={isBW ? "" : weight}
                  disabled={isBW}
                  onChange={(e) => setWeight(e.target.value.replace(/[^0-9.,]/g, ""))}
                  className="flex-1 h-11 min-w-0 input border borderx rounded-l-xl px-2 font-mono text-center focus:outline-none text-white disabled:opacity-50"
                />
                <button
                  type="button"
                  onClick={() => setIsBW(!isBW)}
                  className={`w-[45px] h-11 border borderx border-l-0 rounded-r-xl font-bold text-xs shrink-0 ${isBW ? "bgprimary" : "input mutedtext"}`}
                >
                  СВ
                </button>
              </div>
            </div>
          </div>

          <button
            type="button"
            onClick={handleAddSet}
            className="w-full h-12 bgprimary font-bold rounded-xl shadow-lg transition-transform active:scale-[0.98]"
          >
            ДОБАВИТЬ ПОДХОД
          </button>
        </div>

        {/* List of sets logged for the selected date */}
        <div className="flex-1 overflow-y-auto p-4 no-scrollbar">
          <div className="flex items-center justify-between mb-3 shrink-0">
            <h3 className="text-xs font-bold mutedtext uppercase">Подходы за выбранную дату</h3>
            <span className="font-mono text-xs text-white font-bold">{dateSets.length} подх.</span>
          </div>

          {dateSets.length === 0 ? (
            <div className="flex flex-col items-center justify-center py-12 mutedtext space-y-2">
              <p className="text-sm">Нет подходов за эту дату</p>
              <p className="text-xs opacity-60">Заполните поля выше, чтобы добавить</p>
            </div>
          ) : (
            <div className="space-y-2 pb-6">
              {dateSets.map((set) => (
                <div key={set.id} className="flex items-center py-2 px-3 justify-between card border borderx rounded-xl gap-2 text-sm">
                  <div className="flex-1 min-w-0">
                    <p className="font-bold text-sm uppercase truncate leading-tight">{set.exerciseName}</p>
                    <p className="text-[10px] mutedtext font-mono mt-0.5">{timeLabel(set.timestamp)}</p>
                  </div>
                  <div className="flex items-center gap-3 shrink-0">
                    <span className="font-mono font-bold whitespace-nowrap">
                      <span className="text-[17px] text-white">{set.reps}</span> <span className="text-[10px] mutedtext">пвт</span>
                    </span>
                    <span className="font-mono font-bold whitespace-nowrap min-w-[50px] text-right">
                      {set.isBW ? <span className="text-[10px] mutedtext">СВ</span> : <><span className="text-[17px] text-white">{set.weight}</span> <span className="text-[10px] mutedtext">кг</span></>}
                    </span>
                    <button
                      onClick={() => removeSet(set.id)}
                      className="w-8 h-8 flex items-center justify-center rounded-lg danger hover:bg-red-500/10 transition-colors"
                      style={{ background: "hsl(var(--danger)/.08)" }}
                    >
                      <Close className="w-4 h-4" />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </ModalShell>
  );
}

export default function App() {
  const [library, setLibrary] = useLocalStorage("wt_library", [
    { id: "bench", name: "Жим лежа" },
    { id: "squat", name: "Присед" },
    { id: "pullups", name: "Подтягивания" },
  ]);
  const [activeWorkout, setActiveWorkout] = useLocalStorage("wt_active", []);
  const [workoutHistory, setWorkoutHistory] = useLocalStorage("wt_history", []);
  const [screenDate, setScreenDate] = useLocalStorage("wt_active_screen_date", todayKey());
  const [activeModal, setActiveModal] = useState(null);
  const [selectedExerciseHistory, setSelectedExerciseHistory] = useState(null);
  const [exitArmed, setExitArmed] = useState(false);
  const [navStack, setNavStack] = useState([{ route: "home" }]);
  const [reorderMode, setReorderMode] = useState(false);
  const [draggingId, setDraggingId] = useState(null);
  const [dragOffsetY, setDragOffsetY] = useState(0);
  const [shiftMap, setShiftMap] = useState({});
  const [toast, setToast] = useState(null);
  const toastTimeoutRef = useRef(null);
  const activeModalRef = useRef(null);
  const headerLongPressTimerRef = useRef<any>(null);
  useEffect(() => {
    return () => {
      if (headerLongPressTimerRef.current) {
        clearTimeout(headerLongPressTimerRef.current);
      }
    };
  }, []);
  const handleHeaderPointerDown = (e: any) => {
    if (e.button !== 0 && e.pointerType === "mouse") return;
    if (headerLongPressTimerRef.current) {
      clearTimeout(headerLongPressTimerRef.current);
    }
    headerLongPressTimerRef.current = window.setTimeout(() => {
      navigator.vibrate?.(100);
      if (!__IS_PWA__) {
        import("@capacitor/haptics").then(({ Haptics }) => {
          Haptics.vibrate({ duration: 100 }).catch(() => {});
        }).catch(() => {});
      }
      openModal("raspi");
      headerLongPressTimerRef.current = null;
    }, 600);
  };
  const handleHeaderPointerUp = () => {
    if (headerLongPressTimerRef.current) {
      clearTimeout(headerLongPressTimerRef.current);
      headerLongPressTimerRef.current = null;
    }
  };
  const selectedExerciseHistoryRef = useRef(null);
  const navStackRef = useRef([{ route: "home" }]);
  const exitArmedRef = useRef(false);
  const exitingRef = useRef(false);
  const listRef = useRef(null);
  const reorderModeRef = useRef(false);
  const draggingItemRef = useRef(null);
  const longPressTimerRef = useRef(null);
  const initialYRef = useRef(0);
  const latestYRef = useRef(0);
  const dragStartYRef = useRef(0);
  const pendingDragYRef = useRef(0);
  const dragFrameRef = useRef(null);
  const autoScrollFrameRef = useRef(null);
  const autoScrollSpeedRef = useRef(0);
  const dropIndexRef = useRef(null);
  const dragFromIndexRef = useRef(null);
  const justDraggedRef = useRef(false);
  const activeWorkoutRef = useRef([]);
  const showToast = (msg) => { clearTimeout(toastTimeoutRef.current); setToast(msg); toastTimeoutRef.current = setTimeout(() => setToast(null), 2200); };
  useEffect(() => () => clearTimeout(toastTimeoutRef.current), []);
  useEffect(() => { activeModalRef.current = activeModal; }, [activeModal]);
  useEffect(() => { selectedExerciseHistoryRef.current = selectedExerciseHistory; }, [selectedExerciseHistory]);
  useEffect(() => { exitArmedRef.current = exitArmed; }, [exitArmed]);
  useEffect(() => { navStackRef.current = navStack; }, [navStack]);
  useEffect(() => { activeWorkoutRef.current = activeWorkout; }, [activeWorkout]);
  useEffect(() => {
    const runAutoBackup = () => saveDailyAutoBackup(library, activeWorkout, workoutHistory);
    const timeoutId = window.setTimeout(runAutoBackup, 500);
    const intervalId = window.setInterval(runAutoBackup, 60 * 60 * 1000);
    const handleVisibility = () => {
      if (document.visibilityState === "visible") runAutoBackup();
    };

    document.addEventListener("visibilitychange", handleVisibility);
    return () => {
      window.clearTimeout(timeoutId);
      window.clearInterval(intervalId);
      document.removeEventListener("visibilitychange", handleVisibility);
    };
  }, [library, activeWorkout, workoutHistory]);
  useEffect(() => {
    reorderModeRef.current = reorderMode;
    document.body.classList.toggle("reorder-mode", reorderMode || Boolean(draggingId));
    return () => document.body.classList.remove("reorder-mode");
  }, [reorderMode, draggingId]);
  const disarmExit = () => {
    exitArmedRef.current = false;
    setExitArmed(false);
  };

  const armSystemBackTrap = () => {
    try {
      window.history.pushState({ kasBackTrap: Date.now() }, "");
    } catch {}
  };
  const syncVisibleScreen = (state) => {
    const route = state?.route || "home";

    if (route === "home") {
      activeModalRef.current = null;
      selectedExerciseHistoryRef.current = null;
      setActiveModal(null);
      setSelectedExerciseHistory(null);
      return;
    }

    if (route === "exercise-history") {
      activeModalRef.current = "calendar";
      selectedExerciseHistoryRef.current = state.payload || null;
      setActiveModal("calendar");
      setSelectedExerciseHistory(state.payload || null);
      return;
    }

    selectedExerciseHistoryRef.current = null;
    activeModalRef.current = route;
    setSelectedExerciseHistory(null);
    setActiveModal(route);
  };

  const pushRoute = (route) => {
    disarmExit();
    const state = typeof route === "string" ? { route } : route;
    const next = [...navStackRef.current, state];
    navStackRef.current = next;
    setNavStack(next);
    syncVisibleScreen(state);
    armSystemBackTrap();
  };

  const appBack = () => {
    if (reorderModeRef.current) {
      disarmExit();
      exitReorderMode();
      return true;
    }

    const stack = navStackRef.current;
    if (stack.length > 1) {
      disarmExit();
      const next = stack.slice(0, -1);
      navStackRef.current = next;
      setNavStack(next);
      syncVisibleScreen(next[next.length - 1] || { route: "home" });
      return true;
    }

    syncVisibleScreen({ route: "home" });
    return false;
  };

  const exitReorderMode = () => {
    clearTimeout(longPressTimerRef.current);
    if (autoScrollFrameRef.current) cancelAnimationFrame(autoScrollFrameRef.current);
    autoScrollFrameRef.current = null;
    autoScrollSpeedRef.current = 0;
    longPressTimerRef.current = null;
    draggingItemRef.current = null;
    reorderModeRef.current = false;
    setReorderMode(false);
    setDraggingId(null);
    setDragOffsetY(0);
    setShiftMap({});
    document.body.classList.remove("reorder-mode");
  };
  const enterReorderMode = () => {
    if (reorderModeRef.current) return;
    disarmExit();
    reorderModeRef.current = true;
    setReorderMode(true);
    navigator.vibrate?.(50);
  };
  useEffect(() => {
    if (!exitArmed) return;
    const timeoutId = setTimeout(() => {
      exitArmedRef.current = false;
      setExitArmed(false);
    }, 2000);
    return () => clearTimeout(timeoutId);
  }, [exitArmed]);
  const applyRoute = (state) => {
    // Восстанавливаем экран по состоянию из Triple Stack.
    const route = state?.route || "home";
    if (route === "home") {
      selectedExerciseHistoryRef.current = null;
      activeModalRef.current = null;
      setSelectedExerciseHistory(null);
      setActiveModal(null);
      return;
    }
    if (route === "exercise-history") {
      activeModalRef.current = "calendar";
      selectedExerciseHistoryRef.current = state.payload || null;
      setActiveModal("calendar");
      setSelectedExerciseHistory(state.payload || null);
      return;
    }
    selectedExerciseHistoryRef.current = null;
    activeModalRef.current = route;
    setSelectedExerciseHistory(null);
    setActiveModal(route);
  };
  const popInternalRoute = () => {
    if (reorderModeRef.current) {
      exitReorderMode();
      return true;
    }

    const stack = navStackRef.current;
    if (stack.length <= 1) return false;

    disarmExit();
    const nextStack = stack.slice(0, -1); // Назад: удаляем текущий экран, не трогая системный выход.
    const previousState = nextStack[nextStack.length - 1] || { route: "home" };
    navStackRef.current = nextStack;
    setNavStack(nextStack);
    applyRoute(previousState);
    return true;
  };

  useEffect(() => {
    // Навигация: используем Capacitor App.backButton если доступен, иначе popstate
    navStackRef.current = [{ route: "home" }];
    setNavStack([{ route: "home" }]);
    syncVisibleScreen({ route: "home" });

    let useNativeBack = false;

    // Try Capacitor native back button (Android only)
    if (!__IS_PWA__) {
      import("@capacitor/app").then(({ App }) => {
        useNativeBack = true;
        App.addListener("backButton", () => {
          if (exitingRef.current) return;

          if (appBack()) return;

          if (exitArmedRef.current) {
            exitingRef.current = true;
            setToast(null);
            App.exitApp();
            return;
          }

          exitArmedRef.current = true;
          setExitArmed(true);
          showToast("Нажмите ещё раз для выхода");
          navigator.vibrate?.(35);
        });
      }).catch(() => {});
    }

    // Fallback: popstate for web/browser
    try {
      window.history.replaceState({ kasRoot: true }, "");
      window.history.pushState({ kasBackTrap: 1 }, "");
      window.history.pushState({ kasBackTrap: 2 }, "");
    } catch {}

    const handleBack = () => {
      if (useNativeBack || exitingRef.current) return;

      // Восстанавливаем ловушку
      try {
        window.history.pushState({ kasBackTrap: Date.now() }, "");
      } catch {}

      if (appBack()) return;

      if (exitArmedRef.current) {
        exitingRef.current = true;
        setToast(null);
        window.removeEventListener("popstate", handleBack);
        window.history.back();
        window.history.back();
        window.history.back();
        return;
      }

      exitArmedRef.current = true;
      setExitArmed(true);
      showToast("Нажмите ещё раз для выхода");
      navigator.vibrate?.(35);
    };

    window.addEventListener("popstate", handleBack);
    return () => window.removeEventListener("popstate", handleBack);
  }, []);
  useEffect(() => {
    let edgeBackGesture = false;

    const onTouchStart = (event) => {
      const touch = event.touches?.[0];
      edgeBackGesture = Boolean(touch && touch.clientX < 28);
    };

    const onTouchMove = (event) => {
      if (!edgeBackGesture) return;
      event.preventDefault();
      event.stopPropagation();
    };

    const onTouchEnd = () => {
      edgeBackGesture = false;
    };

    window.addEventListener("touchstart", onTouchStart, { capture: true, passive: false });
    window.addEventListener("touchmove", onTouchMove, { capture: true, passive: false });
    window.addEventListener("touchend", onTouchEnd, { capture: true });
    window.addEventListener("touchcancel", onTouchEnd, { capture: true });

    return () => {
      window.removeEventListener("touchstart", onTouchStart, { capture: true });
      window.removeEventListener("touchmove", onTouchMove, { capture: true });
      window.removeEventListener("touchend", onTouchEnd, { capture: true });
      window.removeEventListener("touchcancel", onTouchEnd, { capture: true });
    };
  }, []);

  useEffect(() => {
    const cleanup = (clearDate = false) => {
      setActiveWorkout([]);
      if (clearDate) setScreenDate(todayKey());
    };

    const checkDate = () => {
      const currentToday = todayKey();
      let storedDate = currentToday;
      try {
        const raw = localStorage.getItem("wt_active_screen_date");
        if (raw) storedDate = JSON.parse(raw);
      } catch {}
      
      if (storedDate < currentToday) {
        cleanup(true);
      }
    };

    // Check immediately on mount
    checkDate();

    const scheduleMidnight = () => {
      const now = new Date();
      const nextMidnight = new Date(now);
      nextMidnight.setHours(24, 0, 0, 0);
      return window.setTimeout(() => {
        checkDate();
        scheduleMidnight();
      }, nextMidnight.getTime() - now.getTime());
    };

    let timeoutId = scheduleMidnight();

    const handleVisibility = () => {
      if (document.visibilityState === "visible") {
        checkDate();
        window.clearTimeout(timeoutId);
        timeoutId = scheduleMidnight();
      }
    };
    
    document.addEventListener("visibilitychange", handleVisibility);

    return () => {
      window.clearTimeout(timeoutId);
      document.removeEventListener("visibilitychange", handleVisibility);
    };
  }, []);
  useEffect(() => {
    const list = listRef.current;
    if (!list) return;

    const getPoint = (event) => {
      const touch = event.touches?.[0] || event.changedTouches?.[0];
      return touch ? { x: touch.clientX, y: touch.clientY } : { x: event.clientX, y: event.clientY };
    };
    const measureCards = () => {
      const positions = {};
      list.querySelectorAll("[data-reorder-card]").forEach((el) => { positions[el.dataset.reorderCard] = el.getBoundingClientRect().top; });
      return positions;
    };
    const updateDragOffset = (offset) => {
      pendingDragYRef.current = offset;
      if (dragFrameRef.current) return;
      dragFrameRef.current = requestAnimationFrame(() => {
        dragFrameRef.current = null;
        setDragOffsetY(pendingDragYRef.current);
      });
    };
    const stopAutoScroll = () => {
      autoScrollSpeedRef.current = 0;
      if (autoScrollFrameRef.current) cancelAnimationFrame(autoScrollFrameRef.current);
      autoScrollFrameRef.current = null;
    };
    const startAutoScroll = (speed) => {
      autoScrollSpeedRef.current = speed;
      if (autoScrollFrameRef.current) return;
      const tick = () => {
        const el = listRef.current;
        if (!el || !draggingItemRef.current || autoScrollSpeedRef.current === 0) {
          autoScrollFrameRef.current = null;
          return;
        }
        const beforeScrollTop = el.scrollTop;
        el.scrollTop += autoScrollSpeedRef.current;
        const actualScrollDelta = el.scrollTop - beforeScrollTop;
        if (actualScrollDelta !== 0) dragStartYRef.current -= actualScrollDelta;
        autoScrollFrameRef.current = requestAnimationFrame(tick);
      };
      autoScrollFrameRef.current = requestAnimationFrame(tick);
    };
    const updateAutoScroll = (y) => {
      const el = listRef.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      const zone = 86;
      const maxSpeed = 14;
      if (y > rect.bottom - zone) {
        const ratio = Math.min(1, (y - (rect.bottom - zone)) / zone);
        startAutoScroll(Math.max(3, ratio * maxSpeed));
        return;
      }
      if (y < rect.top + zone) {
        const ratio = Math.min(1, ((rect.top + zone) - y) / zone);
        startAutoScroll(-Math.max(3, ratio * maxSpeed));
        return;
      }
      stopAutoScroll();
    };
    const startDragging = (id, y) => {
      draggingItemRef.current = id;
      dropIndexRef.current = [...activeWorkoutRef.current].sort((a, b) => (a.order ?? 0) - (b.order ?? 0)).findIndex((item) => item.id === id);
      dragFromIndexRef.current = dropIndexRef.current;
      dragStartYRef.current = y;
      pendingDragYRef.current = 0;
      setDragOffsetY(0);
      setDraggingId(id);
      setShiftMap({});
      document.body.classList.add("reorder-mode");
    };
    const updateDropPreview = (draggedId, direction) => {
      const ordered = [...activeWorkoutRef.current].sort((a, b) => (a.order ?? 0) - (b.order ?? 0));
      const from = dragFromIndexRef.current;
      const currentPreviewIndex = dropIndexRef.current;
      const to = currentPreviewIndex + direction;
      if (from == null || currentPreviewIndex == null || to < 0 || to >= ordered.length) return;

      dropIndexRef.current = to;
      const nextShifts = {};

      ordered.forEach((item, index) => {
        if (item.id === draggedId) return;
        const el = list.querySelector(`[data-reorder-card="${item.id}"]`);
        if (!el) return;

        if (to > from && index > from && index <= to) {
          const prevItem = ordered[index - 1];
          const prevEl = prevItem ? list.querySelector(`[data-reorder-card="${prevItem.id}"]`) : null;
          if (prevEl) nextShifts[item.id] = prevEl.offsetTop - el.offsetTop;
        }

        if (to < from && index >= to && index < from) {
          const nextItem = ordered[index + 1];
          const nextEl = nextItem ? list.querySelector(`[data-reorder-card="${nextItem.id}"]`) : null;
          if (nextEl) nextShifts[item.id] = nextEl.offsetTop - el.offsetTop;
        }
      });

      requestAnimationFrame(() => setShiftMap(nextShifts));
    };

    const commitDrop = () => {
      const draggedId = draggingItemRef.current;
      const from = dragFromIndexRef.current;
      const to = dropIndexRef.current;
      if (!draggedId || from == null || to == null || from === to) return;

      setActiveWorkout((prev) => {
        const arr = [...prev].sort((a, b) => (a.order ?? 0) - (b.order ?? 0));
        const realFrom = arr.findIndex((item) => item.id === draggedId);
        if (realFrom < 0) return prev;
        const [item] = arr.splice(realFrom, 1);
        arr.splice(Math.max(0, Math.min(to, arr.length)), 0, item);
        const next = arr.map((exercise, order) => ({ ...exercise, order }));
        activeWorkoutRef.current = next;
        return next;
      });
    };
    const start = (event) => {
      const target = event.target;
      const card = target.closest?.("[data-reorder-card]");
      if (!card) return;
      const point = getPoint(event);
      initialYRef.current = point.y;
      latestYRef.current = point.y;
      if (reorderModeRef.current) {
        if (target.closest?.("input,textarea,select")) return;
        event.preventDefault();
        startDragging(card.dataset.reorderCard, point.y);
        return;
      }
      if (target.closest?.("button,input,textarea,select")) return;
      clearTimeout(longPressTimerRef.current);
      longPressTimerRef.current = setTimeout(() => {
        enterReorderMode();
        startDragging(card.dataset.reorderCard, latestYRef.current);
      }, 420);
    };
    const move = (event) => {
      const point = getPoint(event);
      latestYRef.current = point.y;
      if (!draggingItemRef.current) {
        if (longPressTimerRef.current && Math.abs(point.y - initialYRef.current) > 10) {
          clearTimeout(longPressTimerRef.current);
          longPressTimerRef.current = null;
        }
        return;
      }
      event.preventDefault();
      updateDragOffset(point.y - dragStartYRef.current);
      updateAutoScroll(point.y);
      const draggedId = draggingItemRef.current;
      const ordered = [...activeWorkoutRef.current].sort((a, b) => (a.order ?? 0) - (b.order ?? 0));
      const currentIndex = dropIndexRef.current ?? ordered.findIndex((item) => item.id === draggedId);
      if (currentIndex < 0) return;

      const draggedEl = list.querySelector(`[data-reorder-card="${draggedId}"]`);
      const draggedRect = draggedEl?.getBoundingClientRect();
      if (!draggedRect) return;

      const offset = point.y - dragStartYRef.current;
      const direction = offset > 0 ? 1 : offset < 0 ? -1 : 0;
      const targetIndex = currentIndex + direction;
      const adjacent = ordered[targetIndex];
      if (!direction || !adjacent) return;

      const adjacentEl = list.querySelector(`[data-reorder-card="${adjacent.id}"]`);
      const adjacentRect = adjacentEl?.getBoundingClientRect();
      if (!adjacentRect) return;

      const draggedCenter = draggedRect.top + draggedRect.height / 2;
      const adjacentCenter = adjacentRect.top + adjacentRect.height / 2;
      const crossedAdjacentCenter = direction > 0 ? draggedCenter >= adjacentCenter : draggedCenter <= adjacentCenter;

      if (crossedAdjacentCenter) updateDropPreview(draggedId, direction);
    };
    const end = () => {
      clearTimeout(longPressTimerRef.current);
      longPressTimerRef.current = null;
      if (dragFrameRef.current) cancelAnimationFrame(dragFrameRef.current);
      if (autoScrollFrameRef.current) cancelAnimationFrame(autoScrollFrameRef.current);
      dragFrameRef.current = null;
      autoScrollFrameRef.current = null;
      autoScrollSpeedRef.current = 0;
      if (draggingItemRef.current) {
        stopAutoScroll();
        commitDrop();
        draggingItemRef.current = null;
        dropIndexRef.current = null;
        dragFromIndexRef.current = null;
        setDraggingId(null);
        setDragOffsetY(0);
        setShiftMap({});
        justDraggedRef.current = true;
        setTimeout(() => { justDraggedRef.current = false; }, 220);
      }
    };

    list.addEventListener("touchstart", start, { passive: false });
    list.addEventListener("mousedown", start);
    document.addEventListener("touchmove", move, { passive: false });
    document.addEventListener("mousemove", move, { passive: false });
    document.addEventListener("touchend", end);
    document.addEventListener("touchcancel", end);
    document.addEventListener("mouseup", end);
    return () => {
      list.removeEventListener("touchstart", start);
      list.removeEventListener("mousedown", start);
      document.removeEventListener("touchmove", move);
      document.removeEventListener("mousemove", move);
      document.removeEventListener("touchend", end);
      document.removeEventListener("touchcancel", end);
      document.removeEventListener("mouseup", end);
      clearTimeout(longPressTimerRef.current);
      if (dragFrameRef.current) cancelAnimationFrame(dragFrameRef.current);
      if (autoScrollFrameRef.current) cancelAnimationFrame(autoScrollFrameRef.current);
    };
  }, [setActiveWorkout]);
  const orderedWorkout = useMemo(() => [...activeWorkout].sort((a, b) => (a.order ?? 0) - (b.order ?? 0)), [activeWorkout]);
  const closeModal = () => {
    appBack();
  };
  const openModal = (name) => {
    selectedExerciseHistoryRef.current = null;
    activeModalRef.current = name;
    pushRoute(name);
    setSelectedExerciseHistory(null);
    setActiveModal(name);
  };
  const openExerciseHistory = (exercise) => {
    activeModalRef.current = "calendar";
    selectedExerciseHistoryRef.current = exercise;
    pushRoute({ route: "exercise-history", payload: exercise });
    setSelectedExerciseHistory(exercise);
  };

  return (
    <>
      <Styles />
      <div className="app">
        <header className="sticky top-0 z-10 h-14 sidebar border-b borderx flex items-center justify-between px-4 shrink-0">
          <div>
            <h1
              onPointerDown={handleHeaderPointerDown}
              onPointerUp={handleHeaderPointerUp}
              onPointerCancel={handleHeaderPointerUp}
              onPointerLeave={handleHeaderPointerUp}
              className="primary font-bold tracking-wider leading-none text-[17.1px] -ml-[2mm] cursor-pointer select-none active:scale-95 transition-transform"
            >
              АКТИВНОСТЬ
            </h1>
            <p className="text-xs mutedtext capitalize">{ruDate(new Date(), { day: "numeric", month: "long", year: "numeric" })}</p>
          </div>
          <div className="flex items-center gap-3 mutedtext"><button onClick={() => openModal("stats")} className="p-1 primary border borderx rounded-lg translate-x-[2mm]"><Chart /></button><button onClick={() => openModal("library")} className="h-[34px] flex items-center text-[14.4px] leading-none font-bold uppercase tracking-wider primary border borderx rounded-lg px-[9.45px] translate-x-[2mm]">УПРАЖНЕНИЯ</button><button onClick={() => openModal("settings")} className="p-1"><Gear /></button></div>
        </header>
        <main onClickCapture={(event) => { if (!reorderModeRef.current) return; if (event.target.closest?.("[data-reorder-card]")) return; event.preventDefault(); event.stopPropagation(); exitReorderMode(); }} className="flex-1 overflow-y-auto px-4 pb-4 pt-[0.5mm] space-y-4 no-scrollbar flex flex-col scroll-pb-[40dvh]">
          <div className="sticky top-0 z-20 -mx-4 px-4 pt-0 pb-0 bg-transparent relative flex justify-center">{!activeModal && !selectedExerciseHistory && activeWorkout.length > 0 && <button type="button" onClick={() => openModal("clear-main")} aria-label="Очистить экран" className="absolute left-0 top-0 z-[80] w-[35px] h-[35px] shrink-0 rounded-xl bgdanger text-white flex items-center justify-center shadow-sm"><Trash className="w-5 h-5" /></button>}<TimerWidget /><button onClick={() => openModal("select")} className="absolute right-0 w-[35px] h-[35px] shrink-0 rounded-xl bgprimary flex items-center justify-center shadow-sm"><Plus className="w-5 h-5" /></button></div>
          {orderedWorkout.length === 0 ? <EmptyState /> : <div className="space-y-3 pb-[40dvh]" ref={listRef}>{orderedWorkout.map((exercise) => <div key={exercise.id} data-reorder-card={exercise.id} onClickCapture={(event) => { if (reorderModeRef.current || justDraggedRef.current) { event.preventDefault(); event.stopPropagation(); } }} className={`reorder-card ${reorderMode ? "reorder-active" : ""} ${draggingId === exercise.id ? "is-dragging" : ""}`} style={draggingId === exercise.id ? { "--drag-y": `${dragOffsetY}px` } : { "--shift-y": `${shiftMap[exercise.id] || 0}px` }}>{reorderMode && <div className="move-badge">Переместить</div>}<ExerciseCard exercise={exercise} setHistory={setWorkoutHistory} setActiveWorkout={setActiveWorkout} showToast={showToast} /></div>)}</div>}
        </main>
        {toast && <div className="fixed top-16 left-1/2 -translate-x-1/2 z-[120] fade pointer-events-none"><div className="bgprimary px-4 py-2 rounded-full text-sm font-medium shadow-lg">{toast}</div></div>}
        {activeModal === "library" && <LibraryModal library={library} setLibrary={setLibrary} closeModal={closeModal} showToast={showToast} />}
        {activeModal === "select" && <SelectExerciseModal library={library} activeWorkout={activeWorkout} setActiveWorkout={setActiveWorkout} closeModal={closeModal} />}
        {activeModal === "stats" && <StatsModal history={workoutHistory} library={library} openModal={openModal} closeModal={closeModal} />}
        {activeModal === "calendar" && <CalendarModal history={workoutHistory} setHistory={setWorkoutHistory} closeModal={closeModal} openExerciseHistory={openExerciseHistory} />}
        {selectedExerciseHistory && <ExerciseHistoryModal exercise={selectedExerciseHistory} history={workoutHistory} closeModal={closeModal} />}
        {activeModal === "settings" && <SettingsModal library={library} activeWorkout={activeWorkout} history={workoutHistory} setLibrary={setLibrary} setActiveWorkout={setActiveWorkout} setHistory={setWorkoutHistory} closeModal={closeModal} showToast={showToast} />}
        {activeModal === "clear-main" && <ClearMainScreenModal closeModal={closeModal} clearMainScreen={() => { setActiveWorkout([]); setScreenDate(todayKey()); closeModal(); showToast("Главный экран очищен"); }} />}
        {activeModal === "raspi" && (
          <RaspiModal
            library={library}
            history={workoutHistory}
            setHistory={setWorkoutHistory}
            closeModal={closeModal}
            showToast={showToast}
          />
        )}
      </div>
    </>
  );
}
