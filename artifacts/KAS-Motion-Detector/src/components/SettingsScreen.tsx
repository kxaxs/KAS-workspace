import { useState } from 'react';
import { MotionDetector, isNative } from '../plugins/motionDetector';

/** Данные настроек приложения */
interface AppSettings {
    detectionMethod: number; // 0=pixel, 1=ML, 2=both
    cameraSource: number;    // 0=back, 1=front
    recordMode: number;      // 0=none, 1=video, 2=photo, 3=both
    notifications: number;   // 0=none, 1=push, 2=telegram, 3=all
    videoDuration: string;
    photoInterval: string;
    maxPhotos: string;
    cooldown: string;
    sensitivity: string;
    startDelay: string;
    telegramToken: string;
    telegramChatId: string;
}

const STORAGE_KEY = 'app_settings_v2';

function loadSettings(): AppSettings {
    try {
        const raw = localStorage.getItem(STORAGE_KEY);
        if (raw) return JSON.parse(raw);
    } catch {}
    // Дефолтные значения
    return {
        detectionMethod: 0,
        cameraSource: 0,
        recordMode: 1,
        notifications: 3,
        videoDuration: '10',
        photoInterval: '2',
        maxPhotos: '10',
        cooldown: '5',
        sensitivity: '50',
        startDelay: '5',
        telegramToken: '',
        telegramChatId: '',
    };
}

/** Карточка выбора одного из вариантов */
function SelectGroup({ title, items, selected, onChange }: {
    title: string;
    items: { label: string; desc?: string }[];
    selected: number;
    onChange: (index: number) => void;
}) {
    return (
        <div style={{ background:'#1a1a1a', borderRadius:12, padding:'16px', marginBottom:12 }}>
            <div style={{ fontSize:14, fontWeight:600, marginBottom:8, color:'#1976D2' }}>{title}</div>
            {items.map((item, i) => (
                <div key={i} onClick={() => onChange(i)}
                     style={{
                         padding:'10px 8px',
                         borderBottom: i < items.length - 1 ? '1px solid #333' : 'none',
                         cursor: 'pointer',
                         background: i === selected ? 'rgba(25,118,210,.1)' : 'transparent',
                         borderRadius: 6,
                         transition: 'background .15s',
                         borderLeft: i === selected ? '3px solid #1976D2' : '3px solid transparent',
                         paddingLeft: i === selected ? '5px' : '5px',
                     }}
                >
                    <div style={{ fontSize:15, color: i === selected ? '#4caf50' : '#ddd', fontWeight: i === selected ? 600 : 400 }}>
                        {i === selected && '✓ '}
                        {item.label}
                    </div>
                    {item.desc && <div style={{ fontSize:12, color:'#888', marginTop:2 }}>{item.desc}</div>}
                </div>
            ))}
        </div>
    );
}

/** Числовое поле ввода */
function NumberField({ label, value, onChange, min, max }: {
    label: string;
    value: string;
    onChange: (val: string) => void;
    min?: number;
    max?: number;
}) {
    return (
        <div style={{ marginBottom:12 }}>
            <div style={{ fontSize:13, color:'#aaa', marginBottom:4 }}>{label}</div>
            <input type="number" defaultValue={value} step="1" min={min} max={max}
                   onBlur={(e) => onChange(e.target.value)}
                   onKeyDown={(e) => { if (e.key === 'Enter') e.currentTarget.blur(); }}
                   style={{ width:'100%', padding:'8px 12px', background:'#222', border:'1px solid #333', borderRadius:8, color:'#fff', fontSize:15, boxSizing:'border-box', outline:'none' }} />
        </div>
    );
}

export default function SettingsScreen({ onBack }: { onBack: () => void }) {
    const [settings, setSettings] = useState<AppSettings>(loadSettings);
    const [tgTesting, setTgTesting] = useState(false);
    const [tgResult, setTgResult] = useState<{ ok: boolean; code: number; description: string } | null>(null);

    /** Тест Telegram: шлём сообщение и показываем реальный ответ API */
    async function testTelegram() {
        setTgTesting(true);
        setTgResult(null);
        try {
            const r = await MotionDetector.testTelegram({ token: settings.telegramToken, chatId: settings.telegramChatId });
            setTgResult(r);
        } catch {
            setTgResult({ ok: false, code: 0, description: 'Ошибка вызова' });
        }
        setTgTesting(false);
    }

    function update<T extends keyof AppSettings>(key: T, val: AppSettings[T]) {
        setSettings(s => ({ ...s, [key]: val }));
    }

    /** Обновить параметры работающего нативного сервиса (без включения детекции!) */
    function sendToNative(params: Record<string, any>) {
        if (!isNative()) return;
        try {
            // Обновляем параметры ТОЛЬКО если сервис уже работает.
            // Выключенный сервис НЕ запускаем — «Сохранить» не должно включать детекцию.
            MotionDetector.isRunning().then(r => {
                if (r?.running) {
                    MotionDetector.startDetection(params).catch(() => {});
                }
            }).catch(() => {});
        } catch { /* В браузере плагина нет — безопасно игнорируем */ }
    }

    function handleSave() {
        // Сохраняем в localStorage
        localStorage.setItem(STORAGE_KEY, JSON.stringify(settings));

        // Парсим числа для передачи в сервис — ключи совпадают с тем, что ожидает MotionDetectionService.readParams()
        const n = settings.notifications;
        const tg = n === 2 || n === 3;
        sendToNative({
            cameraSource: settings.cameraSource === 1 ? 'front' : 'back',
            sensitivity: parseInt(settings.sensitivity) || 50,
            videoDurationSeconds: parseInt(settings.videoDuration) || 10,
            photoIntervalSeconds: parseInt(settings.photoInterval) || 2,
            maxPhotosPerEvent: parseInt(settings.maxPhotos) || 10,
            usePixel: settings.detectionMethod !== 1,
            useMl: settings.detectionMethod === 1,
            recordVideo: settings.recordMode === 1 || settings.recordMode === 3,
            recordPhoto: settings.recordMode === 2 || settings.recordMode === 3,
            cooldownSeconds: parseInt(settings.cooldown) || 5,
            enableAlerts: n === 1 || n === 3,
            enableSaveNotifs: n === 3,
            telegramEnabled: tg,
            telegramToken: settings.telegramToken || '',
            telegramChatId: settings.telegramChatId || '',
        });

        // Закрываем настройки и возвращаемся на главный экран
        onBack();
    }

    return (
        <div style={{ width:'100%', height:'100%', background:'#0f0f0f', color:'#fff', overflow:'auto', padding:'16px', boxSizing:'border-box' }}>
            {/* Шапка */}
            <div style={{ display:'flex', alignItems:'center', marginBottom:24, gap:12, flexShrink:0 }}>
                <button onClick={onBack} style={{ background:'none', border:'none', color:'#fff', fontSize:24, cursor:'pointer', padding:4, lineHeight:1 }}>←</button>
                <h2 style={{ margin:0, fontSize:20 }}>Настройки</h2>
            </div>

            {/* Карточки с выбором */}
            <SelectGroup
                title='Метод детекции'
                items={[
                    { label:'Классический (пиксели)', desc:'Быстрый, легкая нагрузка на CPU' },
                    { label:'ML (TensorFlow Lite)', desc:'Точнее, определяет объекты' },
                    { label:'Оба метода одновременно', desc:'Максимальная надёжность' },
                ]}
                selected={settings.detectionMethod}
                onChange={(v) => update('detectionMethod', v)}
            />

            <SelectGroup
                title='Камера'
                items={[
                    { label:'Задняя камера' },
                    { label:'Фронтальная камера' },
                ]}
                selected={settings.cameraSource}
                onChange={(v) => update('cameraSource', v)}
            />

            <SelectGroup
                title='Режим записи при обнаружении'
                items={[
                    { label:'Не записывать' },
                    { label:'Видео (.mp4)' },
                    { label:'Фотографии (.jpg)' },
                    { label:'Видео + фото' },
                ]}
                selected={settings.recordMode}
                onChange={(v) => update('recordMode', v)}
            />

            <SelectGroup
                title='Уведомления о событии'
                items={[
                    { label:'Нет уведомлений' },
                    { label:'Системные push' },
                    { label:'Telegram бот' },
                    { label:'Все варианты' },
                ]}
                selected={settings.notifications}
                onChange={(v) => update('notifications', v)}
            />

            {/* Telegram — показывается при выборе Telegram/Все */}
            {(settings.notifications === 2 || settings.notifications === 3) && (
                <div style={{ background:'#1a1a1a', borderRadius:12, padding:'16px', marginBottom:12, border:'1px solid rgba(25,118,210,.4)' }}>
                    <div style={{ fontSize:14, fontWeight:600, marginBottom:6, color:'#1976D2' }}>✈️ Telegram бот</div>
                    <div style={{ fontSize:12, color:'#888', marginBottom:12, lineHeight:1.5 }}>
                        Создай бота у @BotFather, получи токен. Chat ID: напиши боту @userinfobot или любым сообщением боту и посмотри в логах. При движении бот пришлёт сообщение, а при записи фото — и снимок.
                    </div>
                    <div style={{ marginBottom:10 }}>
                        <div style={{ fontSize:13, color:'#aaa', marginBottom:4 }}>Токен бота</div>
                        <input type="text" defaultValue={settings.telegramToken} placeholder="123456:ABC-DEF..."
                               onBlur={(e) => update('telegramToken', e.target.value.trim())}
                               style={{ width:'100%', padding:'8px 12px', background:'#222', border:'1px solid #333', borderRadius:8, color:'#fff', fontSize:13, boxSizing:'border-box', outline:'none', fontFamily:'monospace' }} />
                    </div>
                    <div>
                        <div style={{ fontSize:13, color:'#aaa', marginBottom:4 }}>Chat ID</div>
                        <input type="text" defaultValue={settings.telegramChatId} placeholder="напр. 123456789"
                               onBlur={(e) => update('telegramChatId', e.target.value.trim())}
                               style={{ width:'100%', padding:'8px 12px', background:'#222', border:'1px solid #333', borderRadius:8, color:'#fff', fontSize:13, boxSizing:'border-box', outline:'none', fontFamily:'monospace' }} />
                    </div>
                    {/* Тест связи */}
                    <button onClick={testTelegram}
                            disabled={tgTesting}
                            style={{ marginTop:14, width:'100%', padding:'10px 0', borderRadius:10, fontSize:14, cursor: tgTesting ? 'wait' : 'pointer',
                                     background: tgTesting ? '#333' : '#1976D2', border:'none', color:'#fff', fontWeight:600 }}>
                        {tgTesting ? 'Отправка…' : '📡 Проверить связь'}
                    </button>
                    {tgResult && (
                        <div style={{ marginTop:10, padding:'10px 12px', borderRadius:8, fontSize:12, lineHeight:1.5,
                                     background: tgResult.ok ? 'rgba(76,175,80,.15)' : 'rgba(229,57,53,.15)',
                                     border: `1px solid ${tgResult.ok ? 'rgba(76,175,80,.4)' : 'rgba(229,57,53,.4)'}`,
                                     color: tgResult.ok ? '#81c784' : '#e57373' }}>
                            {tgResult.ok ? '✅ Сообщение отправлено — проверь Telegram!' : `❌ Ошибка ${tgResult.code ? '(' + tgResult.code + ')' : ''}: ${tgResult.description || 'нет ответа'}`}
                        </div>
                    )}
                </div>
            )}

            {/* Параметры */}
            <div style={{ background:'#1a1a1a', borderRadius:12, padding:'16px', marginBottom:12 }}>
                <div style={{ fontSize:14, fontWeight:600, marginBottom:12, color:'#1976D2' }}>Параметры записи</div>
                <NumberField label='Длительность видео (сек)' value={settings.videoDuration} min={1} max={120} onChange={(v) => update('videoDuration', v)} />
                <NumberField label='Интервал снимков (сек)' value={settings.photoInterval} min={1} max={60} onChange={(v) => update('photoInterval', v)} />
                <NumberField label='Макс. фото за событие' value={settings.maxPhotos} min={1} max={200} onChange={(v) => update('maxPhotos', v)} />
                <NumberField label='Пауза после события (сек)' value={settings.cooldown} min={1} max={120} onChange={(v) => update('cooldown', v)} />
                <NumberField label='Чувствительность (%)' value={settings.sensitivity} min={1} max={100} onChange={(v) => update('sensitivity', v)} />
                <NumberField label='Задержка запуска детекции (сек)' value={settings.startDelay} min={0} max={60} onChange={(v) => update('startDelay', v)} />
            </div>

            <button onClick={handleSave}
                    style={{ width:'100%', padding:'14px', background:'#1976D2', border:'none', borderRadius:12, color:'#fff', fontSize:16, fontWeight:600, cursor:'pointer', marginBottom:12 }}>
                💾 Сохранить настройки
            </button>

            {/* Версия приложения */}
            <div style={{ textAlign:'center', fontSize:11, color:'#555', paddingBottom:24 }}>KAS-detector Pro v1.12.0</div>
        </div>
    );
}
