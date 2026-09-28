import React, { useEffect, useMemo, useRef, useState } from "react";

const uid = () => (crypto?.randomUUID ? crypto.randomUUID() : `${Date.now()}_${Math.random().toString(36).slice(2, 8)}`);
const todayKey = () => new Date().toISOString().slice(0, 10);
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

function useLocalStorage(key, initialValue) {
  const [value, setValue] = useState(() => {
    try {
      const saved = localStorage.getItem(key);
      return saved ? JSON.parse(saved) : initialValue;
    } catch {
      return initialValue;
    }
  });
  const setStored = (next) => {
    setValue((prev) => {
      const value = typeof next === "function" ? next(prev) : next;
      try { localStorage.setItem(key, JSON.stringify(value)); } catch {}
      return value;
    });
  };
  return [value, setStored];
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

function ModalShell({ title, closeModal, children, full = false, right }) {
  const panelClass = full ? "w-full h-full max-w-[430px] bg-[hsl(var(--bg))]" : "card max-w-[360px] h-[85vh] sm:h-[600px] sm:rounded-xl border borderx w-full";
  return (
    <div className={`fixed inset-0 z-50 ${full ? "bg-[hsl(var(--bg))]" : "bg-black/85 backdrop-blur-sm"} flex items-end justify-center sm:items-center slide`}>
      <div className={`${panelClass} flex flex-col`} style={{ borderTopColor: "hsl(var(--primary))" }}>
        <div className="flex items-center justify-between p-4 border-b borderx shrink-0">
          <h2 className="font-bold text-lg uppercase tracking-wider primary truncate">{title}</h2>
          <div className="flex gap-2 items-center shrink-0">{right}<button onClick={closeModal} className="p-2 -mr-2 mutedtext"><Close /></button></div>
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
  const [timeLeft, setTimeLeft] = useLocalStorage("wt_timer_left", lastTimerDuration || baseDuration);
  const [running, setRunning] = useLocalStorage("wt_timer_running", false);
  const [enabled, setEnabled] = useLocalStorage("wt_timer_enabled", true);
  const [stopwatchTime, setStopwatchTime] = useLocalStorage("wt_stopwatch_time", 0);
  const [stopwatchRunning, setStopwatchRunning] = useLocalStorage("wt_stopwatch_running", false);
  const [popup, setPopup] = useState(false);
  const last = useRef(Date.now());
  const stopwatchLast = useRef(Date.now());
  const audioContextRef = useRef(null);

  const playTimerAlarm = () => {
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
      setTimeLeft((prev) => {
        const next = prev - delta;
        if (next <= 0) {
          setRunning(false);
          playTimerAlarm();
          navigator.vibrate?.([500, 120, 500, 120, 500, 120, 500, 120, 500]);
          return 0;
        }
        return next;
      });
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
  const [isBW, setIsBW] = useState(false);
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
    <ModalShell title="ОЧИСТИТЬ ЭКРАН" closeModal={closeModal}>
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
  return <ModalShell title="ДОБАВИТЬ" closeModal={closeModal}><div className="flex-1 overflow-y-auto p-2 no-scrollbar">{library.map((exercise) => { const active = activeIds.includes(exercise.id); const isSelected = selected.includes(exercise.id); return <div key={exercise.id} onClick={() => !active && setSelected((prev) => isSelected ? prev.filter((id) => id !== exercise.id) : [...prev, exercise.id])} className={`flex items-center justify-between p-4 border-b borderx rounded-lg mb-1 ${active ? "opacity-40" : isSelected ? "primary" : ""}`} style={{ background: isSelected ? "hsl(var(--primary)/.1)" : "transparent" }}><span className="font-medium text-sm truncate">{exercise.name}</span>{active && <span className="text-[10px] font-bold muted px-2 py-1 rounded shrink-0">ДОБАВЛЕНО</span>}{isSelected && <span className="font-black">✓</span>}</div>; })}</div><div className="p-4 border-t borderx"><button onClick={submit} disabled={!selected.length} className="w-full h-12 bgprimary font-bold rounded-lg disabled:opacity-50">ДОБАВИТЬ {selected.length ? `(${selected.length})` : ""}</button></div></ModalShell>;
}

function StatsModal({ history, library, openModal, closeModal }) {
  const [period, setPeriod] = useState("неделя");
  const [filterEx, setFilterEx] = useState("all");
  const [filterOpen, setFilterOpen] = useState(false);
  const [chartMetric, setChartMetric] = useState("reps");
  const swipeStartRef = useRef(null);
  const chartScrollRef = useRef(null);
  const periods = ["день", "неделя", "месяц", "год"];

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
    setPeriod((current) => {
      const index = periods.indexOf(current);
      const nextIndex = dx < 0 ? Math.min(periods.length - 1, index + 1) : Math.max(0, index - 1);
      return periods[nextIndex];
    });
  };

  const filtered = history.filter((set) => filterEx === "all" || set.templateId === filterEx);
  const days = useMemo(() => Array.from({ length: period === "месяц" ? 30 : period === "год" ? 12 : 7 }, (_, i) => i), [period]);
  const chartData = days.map((_, i) => {
    if (period === "год") {
      const d = new Date(); d.setMonth(d.getMonth() - (11 - i));
      const sets = filtered.filter((s) => { const sd = new Date(s.timestamp); return sd.getMonth() === d.getMonth() && sd.getFullYear() === d.getFullYear(); });
      return { label: ruDate(d, { month: "short" }).replace("мая", "май"), sets: sets.length, reps: sets.reduce((a, s) => a + s.reps, 0), tonnage: sets.reduce((a, s) => a + s.reps * s.weight, 0) };
    }
    const d = new Date(); d.setDate(d.getDate() - (days.length - 1 - i));
    const key = d.toDateString();
    const sets = filtered.filter((s) => new Date(s.timestamp).toDateString() === key);
    return { label: period === "месяц" ? String(d.getDate()) : dayLabel(d), sets: sets.length, reps: sets.reduce((a, s) => a + s.reps, 0), tonnage: sets.reduce((a, s) => a + s.reps * s.weight, 0) };
  });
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

  return <ModalShell full title="СТАТИСТИКА" closeModal={closeModal} right={<button onClick={() => openModal("calendar")} className="p-2 muted rounded-lg primary"><CalendarIcon /></button>}><div className="flex-1 overflow-y-auto p-4 space-y-3 no-scrollbar" onTouchStart={handleSwipeStart} onTouchEnd={handleSwipeEnd}><div className="flex muted p-1 rounded-lg">{periods.map((item) => <button key={item} onClick={() => setPeriod(item)} className={`flex-1 py-1.5 text-xs font-bold uppercase rounded-md ${period === item ? "card primary shadow" : "mutedtext"}`}>{item}</button>)}</div><div className="flex justify-center"><div className="relative w-[72%]"><button onClick={() => setFilterOpen((v) => !v)} className="w-full h-9 card border borderx px-3 rounded-lg text-xs text-center primary font-bold flex items-center justify-center gap-2"><span className="truncate">{selectedName}</span><span className="mutedtext text-[9px]">▾</span></button>{filterOpen && <div className="absolute left-0 right-0 top-full mt-2 z-50 card border borderx rounded-xl shadow-lg overflow-hidden max-h-48 overflow-y-auto no-scrollbar fade">{options.map((option) => <button key={option.id} onClick={() => { setFilterEx(option.id); setFilterOpen(false); }} className={`w-full px-3 py-2 text-xs text-center font-bold border-b borderx ${filterEx === option.id ? "primary" : ""}`}>{option.name}</button>)}</div>}</div></div><div className="text-center py-3 border borderx rounded-2xl card"><button type="button" onClick={() => setChartMetric("reps")} className={`inline-block px-8 rounded-xl py-2 ${chartMetric === "reps" ? "border border-[hsl(var(--primary))]" : "border border-transparent"}`}><div className="text-5xl font-mono font-bold text-white leading-none mb-1">{formatNumber(totalReps)}</div><div className="text-xs font-bold mutedtext uppercase tracking-widest">пвт</div></button><div className="grid grid-cols-2 gap-1.5 mt-3 px-5"><button type="button" onClick={() => setChartMetric("sets")} className={`rounded-xl py-2 ${chartMetric === "sets" ? "border border-[hsl(var(--primary))]" : "border border-transparent"}`}><div className="text-3xl font-mono font-bold leading-none mb-1">{formatNumber(totalSets)}</div><div className="text-[10px] font-bold mutedtext uppercase tracking-widest">ПОДХОДОВ</div></button><button type="button" onClick={() => setChartMetric("tonnage")} className={`rounded-xl py-2 ${chartMetric === "tonnage" ? "border border-[hsl(var(--primary))]" : "border border-transparent"}`}><div className="text-3xl font-mono font-bold leading-none mb-1">{formatNumber(tonnage)}</div><div className="text-[10px] font-bold mutedtext uppercase tracking-widest">ТОННАЖ</div></button></div></div><div className="border borderx rounded-2xl p-3 card overflow-hidden"><div ref={chartScrollRef} className={`${period === "месяц" ? "gap-[2px] h-[245px]" : "gap-1 h-48"} flex overflow-x-auto no-scrollbar items-stretch pb-1`}>{chartData.map((item, index) => <div key={`${item.label}_${index}`} className="flex flex-col items-center justify-end shrink-0 min-w-0" style={{ width: period === "месяц" ? "10px" : period === "год" ? "calc((100% - 11 * 0.25rem) / 12)" : "calc((100% - 6 * 0.25rem) / 7)" }}><div className={`${item[chartMetric] ? "text-white" : "text-transparent"} font-mono font-bold leading-none w-full shrink-0 flex items-center justify-center ${period === "месяц" ? "text-[8px] h-4" : "text-[10px] h-4"}`}>{formatNumber(item[chartMetric])}</div><div className={`${period === "месяц" ? "h-[168px]" : "h-[132px]"} w-full flex items-end shrink-0`}><div className="w-full rounded-sm relative overflow-hidden" title={chartMetricLabel} style={{ height: `${Math.max(period === "месяц" ? 6 : 10, item[chartMetric] / maxChartValue * 100)}%`, background: "hsl(var(--primary)/.2)" }}><div className="absolute bottom-0 left-0 right-0 bgprimary" style={{ height: "100%" }} /></div></div><div className={`${period === "месяц" ? "h-12 text-[8px]" : "h-5 text-[10px]"} mutedtext font-mono leading-none flex items-start justify-center w-full shrink-0 pt-1`}><span className="block whitespace-nowrap" style={period === "месяц" ? { transform: index % 2 ? "translateY(8px)" : "translateY(0)" } : undefined}>{item.label}</span></div></div>)}</div></div></div></ModalShell>;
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

  return <ModalShell full title={ruDate(selectedDate, { month: "long", year: "numeric" })} closeModal={closeModal}><div className="p-4 shrink-0 border-b borderx"><div className="grid grid-cols-7 mb-2 text-center text-[10px] font-bold mutedtext">{["ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ", "ВС"].map((d) => <div key={d}>{d}</div>)}</div><div className="grid grid-cols-7 gap-1">{monthDays.map((day) => { const has = history.some((s) => new Date(s.timestamp).toDateString() === day.toDateString()); return <button key={day.toISOString()} onClick={() => setSelectedDate(day)} className={`aspect-square flex flex-col items-center justify-center rounded-lg text-sm relative ${day.getMonth() !== selectedDate.getMonth() ? "opacity-30" : ""} ${day.toDateString() === selectedDate.toDateString() ? "border border-[hsl(var(--primary))] font-bold" : ""}`}>{day.getDate()}{has && <div className="w-1 h-1 bgprimary rounded-full absolute bottom-1" />}</button>; })}</div></div><div className="flex-1 overflow-y-auto p-4 no-scrollbar"><h3 className="text-xs font-bold mutedtext mb-4 uppercase">Тренировка за {ruDate(selectedDate, { day: "numeric", month: "long" })}</h3>{!groups.length ? <p className="text-sm mutedtext text-center py-8">Нет данных</p> : <div className="space-y-2">{groups.map((exercise) => <button key={exercise.id} onMouseDown={(event) => startDeletePress(event, exercise)} onMouseUp={cancelDeletePress} onMouseLeave={cancelDeletePress} onTouchStart={(event) => startDeletePress(event, exercise)} onTouchEnd={cancelDeletePress} onTouchCancel={cancelDeletePress} onClick={() => { if (justLongPressedRef.current) return; openExerciseHistory({ id: exercise.id, name: exercise.name, date: selectedDate }); }} className="w-full flex items-center justify-between py-2 px-4 card border borderx rounded-xl text-left"><span className="font-bold text-sm uppercase truncate">{exercise.name}</span><span className="font-mono shrink-0 whitespace-nowrap flex items-center gap-2"><span><span className="text-xs text-white">{exercise.sets.length}</span> <span className="text-[10px] mutedtext py-[1mm] inline-block">подх.</span></span><span><span className="text-xs text-white">{exercise.sets.reduce((sum, set) => sum + set.reps, 0)}</span> <span className="text-[10px] mutedtext">пвт</span></span><span><span className="text-xs text-white">{formatNumber(exercise.sets.reduce((sum, set) => sum + set.reps * set.weight, 0))}</span> <span className="text-[10px] mutedtext">кг</span></span></span></button>)}</div>}</div>{confirmDelete && <ModalShell title="УДАЛИТЬ ИЗ ИСТОРИИ" closeModal={() => setConfirmDelete(null)}><div className="p-4 space-y-4"><p className="text-sm mutedtext text-center leading-relaxed">Удалить упражнение «{confirmDelete.name}» со всеми выполненными подходами за выбранный день? Данные исчезнут из истории и статистики.</p><div className="grid grid-cols-2 gap-2"><button type="button" onClick={deleteConfirmedExercise} className="h-12 bgdanger text-white font-bold rounded-lg">УДАЛИТЬ</button><button type="button" onClick={() => setConfirmDelete(null)} className="h-12 muted mutedtext font-bold rounded-lg">ОТМЕНА</button></div></div></ModalShell>}</ModalShell>;
}

function SettingsModal({ library, activeWorkout, history, setLibrary, setActiveWorkout, setHistory, closeModal, showToast }) {
  const fileInputRef = useRef(null);
  const [confirmClearAll, setConfirmClearAll] = useState(false);
  const exportData = async () => {
    const fileName = backupFileName();
    const blob = new Blob([JSON.stringify({ app: "Workout Tracker", version: "1.0.6", exportedAt: new Date().toISOString(), library, activeWorkout, history }, null, 2)], { type: "application/json" });

    try {
      if (window.showSaveFilePicker) {
        const handle = await window.showSaveFilePicker({
          suggestedName: fileName,
          types: [{ description: "JSON", accept: { "application/json": [".json"] } }],
        });
        const writable = await handle.createWritable();
        await writable.write(blob);
        await writable.close();
      } else {
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url;
        a.download = fileName;
        a.click();
        URL.revokeObjectURL(url);
      }
      showToast("Экспорт завершен");
    } catch (error) {
      if (error?.name !== "AbortError") showToast("Ошибка экспорта");
    }
  };
  const importData = (event) => { const file = event.target.files?.[0]; if (!file) return; const reader = new FileReader(); reader.onload = () => { try { const data = JSON.parse(reader.result); if (Array.isArray(data.library)) setLibrary(data.library); if (Array.isArray(data.activeWorkout)) setActiveWorkout(data.activeWorkout); if (Array.isArray(data.history)) setHistory(data.history); showToast("Импорт завершен"); closeModal(); } catch { showToast("Ошибка файла"); } finally { if (fileInputRef.current) fileInputRef.current.value = ""; } }; reader.readAsText(file); };
  return <ModalShell title="НАСТРОЙКИ" closeModal={closeModal}><div className="p-4 space-y-6 overflow-y-auto no-scrollbar"><div className="space-y-3"><h3 className="text-xs font-bold mutedtext uppercase text-center">ДАННЫЕ</h3><button onClick={exportData} className="w-[70%] mx-auto h-12 rounded-lg font-bold primary border flex items-center justify-center gap-2" style={{ background: "hsl(var(--primary)/.1)", borderColor: "hsl(var(--primary)/.2)" }}><ExportIcon className="w-5 h-5" />ЭКСПОРТ ДАННЫХ</button><label className="w-[70%] mx-auto flex items-center justify-center gap-2 h-12 rounded-lg font-bold cursor-pointer" style={{ background: "rgba(59,130,246,.1)", color: "#3b82f6", border: "1px solid rgba(59,130,246,.2)" }}><ImportIcon className="w-5 h-5" />ИМПОРТ ДАННЫХ<input ref={fileInputRef} type="file" accept=".json,application/json" className="hidden" onChange={importData} /></label></div><div className="space-y-3"><h3 className="text-xs font-bold mutedtext uppercase text-center">ОПАСНАЯ ЗОНА</h3>{confirmClearAll ? <div className="w-[70%] mx-auto space-y-2"><p className="text-xs mutedtext text-center leading-relaxed">Удалить все упражнения, карточки, историю и статистику?</p><div className="grid grid-cols-2 gap-2"><button onClick={() => { setLibrary([]); setActiveWorkout([]); setHistory([]); showToast("Очищено"); closeModal(); }} className="h-12 bgdanger text-white rounded-lg font-bold text-xs">УДАЛИТЬ</button><button onClick={() => setConfirmClearAll(false)} className="h-12 muted mutedtext rounded-lg font-bold text-xs">ОТМЕНА</button></div></div> : <button onClick={() => setConfirmClearAll(true)} className="w-[70%] mx-auto block h-12 danger rounded-lg font-bold" style={{ background: "hsl(var(--danger)/.1)", border: "1px solid hsl(var(--danger)/.2)" }}>ОЧИСТИТЬ ВСЕ ДАННЫЕ</button>}</div><div className="text-center pt-4 border-t borderx"><p className="text-[10px] font-mono mutedtext uppercase">ВЕРСИЯ 1.0.6</p></div></div></ModalShell>;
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
  const shiftFrameRef = useRef(null);
  const lastDragTargetRef = useRef(null);
  const dropIndexRef = useRef(null);
  const dragFromIndexRef = useRef(null);
  const justDraggedRef = useRef(false);
  const activeWorkoutRef = useRef([]);
  const showToast = (msg) => { clearTimeout(toastTimeoutRef.current); setToast(msg); toastTimeoutRef.current = setTimeout(() => setToast(null), 2200); };
  useEffect(() => () => clearTimeout(toastTimeoutRef.current), []);
  useEffect(() => { activeModalRef.current = activeModal; setTimeout(armBackTrap, 0); }, [activeModal]);
  useEffect(() => { selectedExerciseHistoryRef.current = selectedExerciseHistory; setTimeout(armBackTrap, 0); }, [selectedExerciseHistory]);
  useEffect(() => { exitArmedRef.current = exitArmed; }, [exitArmed]);
  useEffect(() => { navStackRef.current = navStack; }, [navStack]);
  useEffect(() => { activeWorkoutRef.current = activeWorkout; }, [activeWorkout]);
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
    disarmExit();

    if (reorderModeRef.current) {
      exitReorderMode();
      return true;
    }

    const stack = navStackRef.current;
    if (stack.length > 1) {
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
    if (shiftFrameRef.current) cancelAnimationFrame(shiftFrameRef.current);
    draggingItemRef.current = null;
    lastDragTargetRef.current = null;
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
  const armBackTrap = () => {
    try {
      window.history.pushState({ route: "guard-a" }, "");
      window.history.pushState({ route: "guard-b" }, "");
    } catch {}
  };
  const blockSystemBack = armSystemBackTrap;
  const simulateVirtualTap = () => {
    requestAnimationFrame(() => {
      try {
        const target = document.elementFromPoint(window.innerWidth / 2, window.innerHeight / 2) || document.body;
        document.body.focus?.();
        target.dispatchEvent(new PointerEvent("pointerdown", { bubbles: true, pointerType: "touch" }));
        target.dispatchEvent(new PointerEvent("pointerup", { bubbles: true, pointerType: "touch" }));
        target.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, view: window }));
      } catch {}
    });
  };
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
    // Новая изолированная навигация:
    // - приложение само хранит стек экранов в navStackRef;
    // - системный Back всегда сначала попадает сюда через history-trap;
    // - браузер/WebView не получает Back, пока приложение не решит выйти с чистого Home.
    navStackRef.current = [{ route: "home" }];
    setNavStack([{ route: "home" }]);
    syncVisibleScreen({ route: "home" });

    try {
      window.history.replaceState({ kasRoot: true }, "");
      armSystemBackTrap();
    } catch {}

    const handleBack = () => {
      if (exitingRef.current) return;

      // Сразу восстанавливаем ловушку, чтобы следующий Back снова попал в приложение.
      armSystemBackTrap();

      if (appBack()) return;

      // До этого места доходим только на чистом главном экране.
      if (exitArmedRef.current) {
        exitingRef.current = true;
        setToast(null);
        window.removeEventListener("popstate", handleBack);
        window.history.back();
        return;
      }

      exitArmedRef.current = true;
      setExitArmed(true);
      showToast("Нажмите/сделайте свайп еще раз для выхода");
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
    const now = new Date();
    const nextMidnight = new Date(now);
    nextMidnight.setHours(24, 0, 0, 0);
    const timeoutId = window.setTimeout(() => {
      const todayNow = todayKey();
      if (screenDate !== todayNow) {
        setActiveWorkout([]);
        setScreenDate(todayNow);
      }
      const next = new Date();
      const nextM = new Date(next);
      nextM.setHours(24, 0, 0, 0);
      window.setTimeout(() => window.dispatchEvent(new Event("kasDayChange")), nextM.getTime() - next.getTime());
    }, nextMidnight.getTime() - now.getTime());

    const handleDayChange = () => {
      const todayNow = todayKey();
      if (screenDate !== todayNow) {
        setActiveWorkout([]);
        setScreenDate(todayNow);
      }
    };
    window.addEventListener("kasDayChange", handleDayChange);
    return () => {
      window.clearTimeout(timeoutId);
      window.removeEventListener("kasDayChange", handleDayChange);
    };
  }, [screenDate, activeWorkout.length]);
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
      lastDragTargetRef.current = null;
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
        lastDragTargetRef.current = null;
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
      if (shiftFrameRef.current) cancelAnimationFrame(shiftFrameRef.current);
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
          <div><h1 className="primary font-bold tracking-wider leading-none text-[17.1px] -ml-[2mm]">АКТИВНОСТЬ</h1><p className="text-xs mutedtext capitalize">{ruDate(new Date(), { day: "numeric", month: "long", year: "numeric" })}</p></div>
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
      </div>
    </>
  );
}
