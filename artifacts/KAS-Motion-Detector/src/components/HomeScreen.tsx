import { useState, useRef, useEffect, useCallback } from 'react';
import { MotionDetector, isNative } from '../plugins/motionDetector';
import type { PluginListenerHandle } from '@capacitor/core';

/** Загрузить задержку запуска из настроек */
function getDelaySeconds(): number {
    try {
        const raw = localStorage.getItem('app_settings_v2');
        if (raw) {
            const s = JSON.parse(raw);
            const n = parseInt(s.startDelay);
            if (!isNaN(n) && n >= 0 && n <= 60) return n;
        }
    } catch {}
    return 5;
}

/** Параметры из настроек для нативного сервиса */
function getNativeParams(): Record<string, any> {
    const params: Record<string, any> = {
        cameraSource: 'back', sensitivity: 50, cooldownSeconds: 5,
        videoDurationSeconds: 10, photoIntervalSeconds: 2,
        maxPhotosPerEvent: 10, recordVideo: true, recordPhoto: false,
        enableAlerts: true, enableSaveNotifs: false,
    };
    try {
        const raw = localStorage.getItem('app_settings_v2');
        if (raw) {
            const s = JSON.parse(raw);
            params.cameraSource = s.cameraSource === 1 ? 'front' : 'back';
            params.sensitivity = parseInt(s.sensitivity) || 50;
            params.cooldownSeconds = parseInt(s.cooldown) || 5;
            params.videoDurationSeconds = parseInt(s.videoDuration) || 10;
            params.photoIntervalSeconds = parseInt(s.photoInterval) || 2;
            params.maxPhotosPerEvent = parseInt(s.maxPhotos) || 10;
            params.recordVideo = s.recordMode === undefined || s.recordMode === 1 || s.recordMode === 3;
            params.recordPhoto = s.recordMode === 2 || s.recordMode === 3;
            // notifications: 0=нет, 1=push, 2=telegram, 3=все
            const n = s.notifications ?? 3;
            params.enableAlerts = n === 1 || n === 3;
            params.enableSaveNotifs = n === 3;
            params.telegramEnabled = n === 2 || n === 3;
            params.telegramToken = s.telegramToken || '';
            params.telegramChatId = s.telegramChatId || '';
            params.startDelaySeconds = parseInt(s.startDelay) || 0;
        }
    } catch {}
    return params;
}

export default function HomeScreen({ onNavigate }: { onNavigate: (s: 'settings' | 'gallery') => void }) {
    const [isDetecting, setIsDetecting] = useState(false);
    const [cameraOn, setCameraOn] = useState(false);
    const [countdown, setCountdown] = useState<number | null>(null);
    const [statusText, setStatusText] = useState('Готов к работе');
    const [eventCount, setEventCount] = useState(0);
    const [motionFlash, setMotionFlash] = useState(false);
    const [lastEventTime, setLastEventTime] = useState('');
    const [previewSrc, setPreviewSrc] = useState<string | null>(null);
    const [svcRunning, setSvcRunning] = useState<boolean | null>(null); // реальное состояние сервиса

    /** Текущие настройки — для значков на главном экране */
    const [cfg, setCfg] = useState(() => {
        try {
            const raw = localStorage.getItem('app_settings_v2');
            if (raw) return JSON.parse(raw);
        } catch {}
        return { cameraSource: 0, recordMode: 1, sensitivity: '50', notifications: 3, startDelay: '5' };
    });

    // Веб-режим (браузер): своя камера + JS-детекция
    const videoRef = useRef<HTMLVideoElement>(null);
    const canvasRef = useRef<HTMLCanvasElement>(null);
    const streamRef = useRef<MediaStream | null>(null);
    const bufA = useRef<Uint8Array | null>(null);
    const bufB = useRef<Uint8Array | null>(null);
    const havePrev = useRef(false);
    const rafRef = useRef<number | null>(null);
    const loopActive = useRef(false);
    const lastAnalysisRef = useRef(0);
    const countdownTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
    const cooldownRef = useRef(0);
    const flashTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
    const detectRef = useRef(false); // детекция идёт (для колбэков событий)

    /* ====== Нативные события (Android) ====== */

    // Обновление значков настроек при возврате с экрана настроек
    useEffect(() => {
        try {
            const raw = localStorage.getItem('app_settings_v2');
            if (raw) setCfg(JSON.parse(raw));
        } catch {}
    });

    // Реальное состояние сервиса: при монтировании + периодически (защита от рассинхрона UI)
    useEffect(() => {
        if (!isNative()) return;
        // Восстановление состояния после возврата с настроек/галереи (детекция могла работать)
        MotionDetector.isRunning().then(r => {
            if (r?.running) {
                detectRef.current = true;
                setIsDetecting(true);
                setCameraOn(true);
                setStatusText('Детекция активна');
            }
        }).catch(() => {});
        const check = () => {
            MotionDetector.isRunning().then(r => {
                setSvcRunning(!!r?.running);
                // UI отстал от реальности (напр., сервис убит системой) — синхронизируем
                if (!r?.running && detectRef.current) {
                    detectRef.current = false;
                    setIsDetecting(false);
                    setCameraOn(false);
                    setPreviewSrc(null);
                    setStatusText('Детекция остановлена');
                }
            }).catch(() => {});
        };
        check();
        const t = setInterval(check, 3000);
        return () => clearInterval(t);
    }, []);

    useEffect(() => {
        if (!isNative()) return;
        let h1: PluginListenerHandle | null = null;
        let h2: PluginListenerHandle | null = null;
        let h3: PluginListenerHandle | null = null;
        let h4: PluginListenerHandle | null = null;

        (async () => {
            try {
                h1 = await MotionDetector.addListener('previewFrame', (d: any) => {
                    if (!detectRef.current) return;
                    const b64 = d?.data || d;
                    if (typeof b64 === 'string' && b64.length > 100) {
                        setPreviewSrc('data:image/jpeg;base64,' + b64);
                    }
                });
            } catch {}
            try {
                h2 = await MotionDetector.addListener('motionEvent', (d: any) => {
                    let ev = d;
                    if (d && typeof d.data === 'string') {
                        try { ev = JSON.parse(d.data); } catch { ev = d; }
                    }
                    if (!detectRef.current) return;
                    setEventCount(c => c + 1);
                    setLastEventTime(ev?.time || '');
                    setMotionFlash(true);
                    if (flashTimerRef.current) clearTimeout(flashTimerRef.current);
                    flashTimerRef.current = setTimeout(() => setMotionFlash(false), 2500);
                    setStatusText('🎯 Движение!');
                });
            } catch {}
            try {
                h3 = await MotionDetector.addListener('stateEvent', (d: any) => {
                    // Сервис сообщает состояние (в т.ч. остановку кнопкой в уведомлении)
                    let ev = d;
                    if (d && typeof d.data === 'string') {
                        try { ev = JSON.parse(d.data); } catch { ev = d; }
                    }
                    if (ev?.running === true && detectRef.current) {
                        setCameraOn(true);
                    } else if (ev?.running === false) {
                        // Остановлено извне (кнопка "Стоп" в уведомлении) — синхронизируем UI
                        detectRef.current = false;
                        setIsDetecting(false);
                        setCountdown(null);
                        setCameraOn(false);
                        setPreviewSrc(null);
                        setStatusText('Остановлено (из уведомления)');
                    }
                });
            } catch {}
            try {
                h4 = await MotionDetector.addListener('countdown', (d: any) => {
                    // Нативный отсчёт задержки (работает при заблокированном экране)
                    if (!detectRef.current) return;
                    const n = parseInt(d?.data || d);
                    if (!isNaN(n)) {
                        if (n > 0) {
                            setCountdown(n);
                            setStatusText(`Запуск через ${n} сек…`);
                        } else {
                            setCountdown(null);
                            setStatusText('Запуск камеры…');
                        }
                    }
                });
            } catch {}
        })();

        return () => {
            h1?.remove?.(); h2?.remove?.(); h3?.remove?.(); h4?.remove?.();
        };
    }, []);

    /* ====== Веб-детекция (только браузер) ====== */

    const detectFrame = useCallback(() => {
        if (!loopActive.current) return;
        const video = videoRef.current;
        const canvas = canvasRef.current;
        const now = performance.now();
        if (video && canvas && video.readyState >= 2 && now - lastAnalysisRef.current >= 200) {
            lastAnalysisRef.current = now;
            try {
                const ctx = canvas.getContext('2d', { willReadFrequently: true });
                if (ctx) {
                    const w = 160;
                    const h = Math.max(1, Math.round(160 * (video.videoHeight / (video.videoWidth || 1))));
                    if (canvas.width !== w || canvas.height !== h) {
                        canvas.width = w; canvas.height = h;
                        bufA.current = null; bufB.current = null; havePrev.current = false;
                    }
                    ctx.drawImage(video, 0, 0, w, h);
                    const data = ctx.getImageData(0, 0, w, h).data;
                    const len = data.length;
                    if (!bufA.current || bufA.current.length !== len) {
                        bufA.current = new Uint8Array(len);
                        bufB.current = new Uint8Array(len);
                        havePrev.current = false;
                    }
                    const prev = bufA.current!;
                    const cur = bufB.current!;
                    cur.set(data);
                    if (havePrev.current && prev.length === cur.length) {
                        let changed = 0, compared = 0;
                        for (let y = 0; y < h; y += 2) {
                            for (let x = 0; x < w; x += 2) {
                                const i = (y * w + x) * 4;
                                const lum = (cur[i] + cur[i+1] + cur[i+2]) * 0.3333;
                                const lumPrev = (prev[i] + prev[i+1] + prev[i+2]) * 0.3333;
                                compared++;
                                if (Math.abs(lum - lumPrev) > 25) changed++;
                            }
                        }
                        const fraction = compared ? changed / compared : 0;
                        const nowMs = Date.now();
                        if (fraction > 0.08 && nowMs > cooldownRef.current) {
                            cooldownRef.current = nowMs + 5000;
                            const t = new Date();
                            const time = `${String(t.getDate()).padStart(2,'0')}.${String(t.getMonth()+1).padStart(2,'0')} ${String(t.getHours()).padStart(2,'0')}:${String(t.getMinutes()).padStart(2,'0')}:${String(t.getSeconds()).padStart(2,'0')}`;
                            try {
                                const raw = localStorage.getItem('motion_events');
                                const log = raw ? JSON.parse(raw) : [];
                                log.push({ type: 'event', time, intensity: Math.round(fraction * 100) });
                                localStorage.setItem('motion_events', JSON.stringify(log.slice(-200)));
                            } catch {}
                            setEventCount(c => c + 1);
                            setLastEventTime(time);
                            setMotionFlash(true);
                            if (flashTimerRef.current) clearTimeout(flashTimerRef.current);
                            flashTimerRef.current = setTimeout(() => setMotionFlash(false), 2500);
                            setStatusText('🎯 Движение!');
                        }
                    }
                    bufA.current = cur;
                    bufB.current = prev;
                    havePrev.current = true;
                }
            } catch {}
        }
        rafRef.current = requestAnimationFrame(detectFrame);
    }, []);

    /* ====== ЗАПУСК ====== */

    async function startCamera() {
        if (isNative()) {
            // Android: нативный сервис — единственный владелец камеры.
            // Превью придёт через событие previewFrame.
            detectRef.current = true;
            try {
                const params = getNativeParams();
                const delayed = (params.startDelaySeconds || 0) > 0;
                const r = await MotionDetector.startDetection(params);
                if (r?.success) {
                    if (delayed) {
                        // Нативный отсчёт начался; текст обновит слушатель countdown
                        setCameraOn(false);
                    } else {
                        setCameraOn(true);
                        setStatusText('Детекция активна');
                    }
                }
            } catch (err: any) {
                const msg = String(err?.message || err || '');
                if (msg.includes('NO_CAMERA_PERMISSION')) {
                    setStatusText('❌ Нет разрешения на камеру — переустановите и разрешите');
                } else {
                    setStatusText('❌ Ошибка сервиса: ' + msg.slice(0, 60));
                }
                detectRef.current = false;
                setIsDetecting(false);
                return;
            }
            // Возможно, сервис уже работает (рестарт WebView): состояние придёт в stateEvent
            MotionDetector.isRunning().then(r => {
                if (r?.running) { setCameraOn(true); setStatusText('Детекция активна'); }
            }).catch(() => {});
            return;
        }

        // Браузер: своя камера + JS-детекция
        detectRef.current = true;
        try {
            let stream: MediaStream;
            try {
                stream = await navigator.mediaDevices.getUserMedia({
                    video: { facingMode: 'environment', width: { ideal: 1280 }, height: { ideal: 720 } },
                    audio: false,
                });
            } catch {
                stream = await navigator.mediaDevices.getUserMedia({ video: true, audio: false });
            }
            if (!detectRef.current) {
                stream.getTracks().forEach(t => t.stop());
                return;
            }
            streamRef.current = stream;
            const v = videoRef.current;
            if (v) {
                v.srcObject = stream;
                await v.play();
            }
            setCameraOn(true);
            setStatusText('Детекция активна');
            loopActive.current = true;
            lastAnalysisRef.current = 0;
            rafRef.current = requestAnimationFrame(detectFrame);
        } catch {
            setCameraOn(false);
            setStatusText('❌ Нет доступа к камере');
        }
    }

    function stopEverything() {
        if (countdownTimerRef.current) {
            clearTimeout(countdownTimerRef.current);
            countdownTimerRef.current = null;
        }
        setCountdown(null);
        detectRef.current = false;
        try { MotionDetector.stopDetection().catch(() => {}); } catch {}
        loopActive.current = false;
        if (rafRef.current) { cancelAnimationFrame(rafRef.current); rafRef.current = null; }
        if (streamRef.current) {
            streamRef.current.getTracks().forEach(t => t.stop());
            streamRef.current = null;
        }
        const v = videoRef.current;
        if (v) v.srcObject = null;
        bufA.current = null; bufB.current = null; havePrev.current = false;
        cooldownRef.current = 0;
        lastAnalysisRef.current = 0;
        if (flashTimerRef.current) { clearTimeout(flashTimerRef.current); flashTimerRef.current = null; }
        setMotionFlash(false);
        setCameraOn(false);
        setPreviewSrc(null);
    }

    /* ====== КНОПКА СТАРТ/СТОП ====== */

    async function handleToggle() {
        if (isDetecting || countdown !== null) {
            // Полный STOP с подтверждением от нативного сервиса
            stopEverything();
            setIsDetecting(false);
            setStatusText('Остановлено');
            if (isNative()) {
                try {
                    // Дождёмся подтверждения, что сервис реально остановился
                    for (let i = 0; i < 10; i++) {
                        const r = await MotionDetector.isRunning();
                        if (!r?.running) break;
                        await new Promise(res => setTimeout(res, 300));
                        MotionDetector.stopDetection().catch(() => {});
                    }
                } catch {}
            }
            return;
        }

        const delay = getDelaySeconds();
        setIsDetecting(true);

        if (isNative()) {
            // Android: сервис стартует СРАЗУ (foreground), задержку отсчитывает нативно —
            // детекция включится вовремя даже если заблокировать телефон сразу после нажатия ▶
            setStatusText(delay > 0 ? `Запуск через ${delay} сек…` : 'Запуск камеры…');
            if (delay > 0) setCountdown(delay);
            startCamera(); // передаёт startDelaySeconds в сервис
            return;
        }

        // Браузер: JS-отсчёт (фон не нужен)
        if (delay === 0) {
            setStatusText('Запуск камеры…');
            startCamera();
            return;
        }

        let left = delay;
        setCountdown(left);
        setStatusText(`Запуск через ${left} сек…`);

        const tick = () => {
            if (countdownTimerRef.current === null) return;
            left--;
            if (left <= 0) {
                countdownTimerRef.current = null;
                setCountdown(null);
                setStatusText('Запуск камеры…');
                startCamera();
            } else {
                setCountdown(left);
                setStatusText(`Запуск через ${left} сек…`);
                countdownTimerRef.current = setTimeout(tick, 1000);
            }
        };
        countdownTimerRef.current = setTimeout(tick, 1000);
    }

    useEffect(() => {
        return () => {
            // Важно: при уходе на другой экран (настройки/галерея) детекцию НЕ глушим —
            // она должна работать до явного ⏹. Останавливаем только веб-камеру (браузер).
            if (isNative()) {
                detectRef.current = false; // колбэки UI больше не нужны, но сервис живёт
                return;
            }
            stopEverything();
        };
    }, []);

    return (
        <div style={{ width:'100%', height:'100%', background:'#000', position:'relative', overflow:'hidden' }}>
            {/* Превью: Android — JPEG-кадры из нативного сервиса, браузер — <video> */}
            <video ref={videoRef} playsInline muted autoPlay
                   style={{ width:'100%', height:'100%', objectFit:'cover', display: cameraOn && !isNative() ? 'block' : 'none' }} />
            {isNative() && previewSrc && cameraOn && (
                <img src={previewSrc} alt=""
                     style={{ width:'100%', height:'100%', objectFit:'cover', display:'block' }} />
            )}
            <canvas ref={canvasRef} style={{ display:'none' }} />

            {/* Сообщение если камера ещё не включена */}
            {!cameraOn && countdown === null && !isDetecting && (
                <div style={{ position:'absolute', top:'50%', left:0, right:0, textAlign:'center', color:'#555' }}>
                    <div style={{ fontSize:48, marginBottom:12 }}>📷</div>
                    <div style={{ fontSize:14 }}>Камера выключена.<br/>Нажмите ▶ для запуска детекции</div>
                </div>
            )}

            {/* Отсчёт до запуска */}
            {countdown !== null && (
                <div style={{ position:'absolute', top:0, left:0, right:0, bottom:0, display:'flex', flexDirection:'column', alignItems:'center', justifyContent:'center', background:'rgba(0,0,0,.6)', zIndex:30 }}>
                    <div style={{ fontSize:72, fontWeight:700, color:'#fff', lineHeight:1 }}>{countdown}</div>
                    <div style={{ fontSize:15, color:'#aaa', marginTop:12 }}>запуск детекции…</div>
                    <button onClick={handleToggle} style={{ marginTop:24, padding:'10px 24px', background:'rgba(229,57,53,.9)', border:'none', borderRadius:10, color:'#fff', fontSize:15, cursor:'pointer' }}>Отменить</button>
                </div>
            )}

            {/* Шапка */}
            <div style={{ position:'absolute', top:0, left:0, right:0, zIndex:20, padding:'12px 16px', background:'linear-gradient(to bottom,rgba(0,0,0,.7),transparent)', display:'flex', justifyContent:'space-between', alignItems:'center' }}>
                <div>
                    <h1 style={{ margin:0, fontSize:20, fontWeight:700 }}>KAS-detector Pro</h1>
                    <span style={{ fontSize:13, color: (isDetecting && cameraOn) || svcRunning === true ? '#4caf50' : '#888' }}>{statusText}</span>
                </div>
                <div style={{ display:'flex', gap:8 }}>
                    <button onClick={() => onNavigate('settings')} style={{ background:'rgba(255,255,255,.15)', border:'none', borderRadius:12, padding:'8px 12px', cursor:'pointer', fontSize:20 }}>⚙️</button>
                    <button onClick={() => onNavigate('gallery')} style={{ background:'rgba(255,255,255,.15)', border:'none', borderRadius:12, padding:'8px 12px', cursor:'pointer', fontSize:20 }}>🗂</button>
                </div>
            </div>

            {/* Значки активных настроек */}
            <div style={{ position:'absolute', top:56, left:16, zIndex:20, display:'flex', gap:8, flexWrap:'wrap' }}>
                <div title={cfg.cameraSource === 1 ? 'Фронтальная камера' : 'Задняя камера'}
                     style={{ background:'rgba(0,0,0,.55)', borderRadius:10, padding:'5px 10px', fontSize:13, color:'#fff', border:'1px solid rgba(255,255,255,.15)', display:'flex', alignItems:'center', gap:5 }}>
                    <span>{cfg.cameraSource === 1 ? '🤳' : '📷'}</span>
                    <span style={{ fontSize:11, color:'#ccc' }}>{cfg.cameraSource === 1 ? 'фронт' : 'тыл'}</span>
                </div>
                <div title={['Без записи', 'Видео .mp4', 'Серия фото .jpg', 'Видео + фото'][cfg.recordMode] || 'Видео'}
                     style={{ background:'rgba(0,0,0,.55)', borderRadius:10, padding:'5px 10px', fontSize:13, color:'#fff', border:'1px solid rgba(255,255,255,.15)', display:'flex', alignItems:'center', gap:5 }}>
                    <span>{['🚫', '🎥', '📷', '🎥+📷'][cfg.recordMode] ?? '🎥'}</span>
                    <span style={{ fontSize:11, color:'#ccc' }}>
                        {['не записывать', 'видео', 'фото', 'видео+фото'][cfg.recordMode] ?? 'видео'}
                    </span>
                </div>
                <div title={`Чувствительность: ${cfg.sensitivity}%`}
                     style={{ background:'rgba(0,0,0,.55)', borderRadius:10, padding:'5px 10px', fontSize:13, color:'#fff', border:'1px solid rgba(255,255,255,.15)', display:'flex', alignItems:'center', gap:5 }}>
                    <span>🎚</span>
                    <span style={{ fontSize:11, color:'#ccc' }}>{cfg.sensitivity || 50}%</span>
                </div>
                <div title={['Без уведомлений', 'Push-уведомления', 'Telegram бот', 'Push + Telegram'][cfg.notifications] ?? 'Уведомления'}
                     style={{ background:'rgba(0,0,0,.55)', borderRadius:10, padding:'5px 10px', fontSize:13, color:'#fff', border:'1px solid rgba(255,255,255,.15)', display:'flex', alignItems:'center', gap:5 }}>
                    <span>{['🔕', '🔔', '✈️', '🔔+✈️'][cfg.notifications] ?? '🔔'}</span>
                </div>
            </div>

            {/* Индикатор движения */}
            <div style={{ position:'absolute', top:56, right:16, zIndex:10, width:12, height:12, borderRadius:'50%', background: motionFlash ? '#e53935' : (isDetecting && cameraOn) || svcRunning === true ? '#4caf50' : '#555', boxShadow: motionFlash ? '0 0 12px #e53935' : '0 0 8px rgba(76,175,80,.6)', transition:'all .3s' }} />

            {/* Статистика */}
            <div style={{ position:'absolute', bottom:90, left:0, right:0, textAlign:'center', fontSize:13, color:'#aaa' }}>
                Событий: {eventCount}
            </div>

            {/* Версия приложения */}
            <div style={{ position:'absolute', bottom:28, left:24, fontSize:11, color:'#555' }}>v1.11.0</div>

            {/* FAB */}
            <button onClick={handleToggle} style={{ position:'absolute', bottom:24, right:24, width:56, height:56, borderRadius:28, border:'none', background: isDetecting || countdown !== null ? '#e53935' : '#4caf50', color:'#fff', fontSize:24, cursor:'pointer', boxShadow:'0 4px 14px rgba(0,0,0,.5)' }}>
                {isDetecting || countdown !== null ? '⏹' : '▶'}
            </button>

            {/* Оверлей "Движение!" */}
            {motionFlash && (
                <div style={{ position:'absolute', top:'35%', left:0, right:0, textAlign:'center', opacity:.9, pointerEvents:'none', zIndex:25 }}>
                    <div style={{ background:'rgba(0,0,0,.7)', padding:'16px 24px', borderRadius:16, display:'inline-block' }}>
                        <div style={{ fontSize:32 }}>🎯</div>
                        <div style={{ fontSize:18, fontWeight:600 }}>Движение обнаружено!</div>
                        <div style={{ fontSize:12, color:'#aaa', marginTop:4 }}>{lastEventTime || ''}</div>
                    </div>
                </div>
            )}
        </div>
    );
}
