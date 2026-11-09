import { useState, useEffect, useCallback, useRef } from 'react';
import { App as CapApp } from '@capacitor/app';
import { MotionDetector, isNative } from '../plugins/motionDetector';
import type { MediaItem } from '../plugins/motionDetector';

type Filter = 'all' | 'photo' | 'video';
type SortDir = 'new' | 'old';

function fmtSize(b: number): string {
    if (!b) return '';
    if (b < 1024 * 1024) return (b / 1024).toFixed(0) + ' КБ';
    return (b / (1024 * 1024)).toFixed(1) + ' МБ';
}

function fmtDur(ms: number): string {
    if (!ms) return '';
    const s = Math.round(ms / 1000);
    return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

function fmtDate(sec: number): string {
    if (!sec) return '';
    const d = new Date(sec * 1000);
    return `${String(d.getDate()).padStart(2,'0')}.${String(d.getMonth()+1).padStart(2,'0')} ${String(d.getHours()).padStart(2,'0')}:${String(d.getMinutes()).padStart(2,'0')}`;
}

/** Ячейка с ленивой миниатюрой + поддержка выделения */
function Thumb({ item, selected, selectionMode, onClick, onLongPress }: {
    item: MediaItem;
    selected: boolean;
    selectionMode: boolean;
    onClick: () => void;
    onLongPress: () => void;
}) {
    const [src, setSrc] = useState<string | null>(null);
    const [err, setErr] = useState<string | null>(null);
    const pressTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

    useEffect(() => {
        let alive = true;
        if (!isNative()) return;
        MotionDetector.getThumbnail({ id: item.id, type: item.type }).then((r: any) => {
            if (!alive) return;
            if (r?.b64) setSrc('data:image/jpeg;base64,' + r.b64);
            else if (r?.error) setErr(r.error);
        }).catch(() => {});
        return () => { alive = false; };
    }, [item.id, item.type]);

    const pressStart = () => {
        pressTimerRef.current = setTimeout(() => {
            pressTimerRef.current = null;
            onLongPress();
        }, 500);
    };
    const pressEnd = () => {
        if (pressTimerRef.current) {
            clearTimeout(pressTimerRef.current);
            pressTimerRef.current = null;
            onClick();
        }
        // если таймер уже сработал (long press) — клик не считаем
    };

    return (
        <div
            onPointerDown={pressStart}
            onPointerUp={pressEnd}
            onPointerLeave={() => { if (pressTimerRef.current) { clearTimeout(pressTimerRef.current); pressTimerRef.current = null; } }}
            style={{
                position:'relative', aspectRatio:'1', background:'#141414', borderRadius:10,
                overflow:'hidden', cursor:'pointer',
                border: selected ? '2px solid #1976D2' : '1px solid #222',
                display:'flex', alignItems:'center', justifyContent:'center',
                boxSizing:'border-box',
                WebkitTouchCallout:'none', userSelect:'none' as any,
            }}>
            {src ? (
                <img src={src} alt="" style={{ width:'100%', height:'100%', objectFit:'cover', pointerEvents:'none' }} />
            ) : (
                <span style={{ fontSize:30, opacity:.4, pointerEvents:'none' }}>
                    {err ? '⚠️' : item.type === 'video' ? '🎥' : '📷'}
                </span>
            )}
            {/* Галочка выделения */}
            {(selected || selectionMode) && (
                <div style={{
                    position:'absolute', top:6, left:6, width:24, height:24, borderRadius:12,
                    background: selected ? '#1976D2' : 'rgba(0,0,0,.55)',
                    border: selected ? 'none' : '1.5px solid rgba(255,255,255,.6)',
                    display:'flex', alignItems:'center', justifyContent:'center', fontSize:14, color:'#fff', pointerEvents:'none',
                }}>
                    {selected ? '✓' : ''}
                </div>
            )}
            {item.type === 'video' && (
                <div style={{ position:'absolute', bottom:6, right:6, background:'rgba(0,0,0,.75)', borderRadius:6, padding:'2px 7px', fontSize:11, color:'#fff', pointerEvents:'none' }}>
                    ▶ {fmtDur(item.duration || 0)}
                </div>
            )}
        </div>
    );
}

/** Полноэкранный контент: фото — оригинал + pinch-зум и панорамирование, видео — кадр + проигрывание */
function ViewerContent({ item, onPrev, onNext }: { item: MediaItem; onPrev: () => void; onNext: () => void }) {
    const [src, setSrc] = useState<string | null>(null);
    const [err, setErr] = useState<string | null>(null);

    // Зум: scale + pan
    const [scale, setScale] = useState(1);
    const [pan, setPan] = useState({ x: 0, y: 0 });
    const pinchRef = useRef<{
        baseScale: number;
        baseDist: number;
        basePan: { x: number; y: number };
        mid: { x: number; y: number };
        dragging: boolean;
        last: { x: number; y: number };
    } | null>(null);
    // Свайп между файлами (одним пальцем, только когда нет зума)
    const swipeRef = useRef<{ x: number; y: number; active: boolean } | null>(null);

    useEffect(() => {
        let alive = true;
        setSrc(null); setErr(null); setScale(1); setPan({ x: 0, y: 0 });
        if (!isNative()) return;
        MotionDetector.getFullImage({ id: item.id, type: item.type }).then((r: any) => {
            if (!alive) return;
            if (r?.b64) setSrc('data:image/jpeg;base64,' + r.b64);
            else setErr(r?.error || 'Не удалось загрузить');
        }).catch((e: any) => { if (alive) setErr(e?.message || 'Ошибка'); });
        return () => { alive = false; };
    }, [item.id, item.type]);

    function dist(t1: React.Touch, t2: React.Touch) {
        return Math.hypot(t1.clientX - t2.clientX, t1.clientY - t2.clientY);
    }

    function onTouchStart(e: React.TouchEvent) {
        if (e.touches.length === 2) {
            swipeRef.current = null;
            pinchRef.current = {
                baseScale: scale,
                baseDist: dist(e.touches[0], e.touches[1]) || 1,
                basePan: { ...pan },
                mid: {
                    x: (e.touches[0].clientX + e.touches[1].clientX) / 2,
                    y: (e.touches[0].clientY + e.touches[1].clientY) / 2,
                },
                dragging: false,
                last: { x: 0, y: 0 },
            };
        } else if (e.touches.length === 1 && scale > 1) {
            // панорамирование одним пальцем при увеличении
            swipeRef.current = null;
            pinchRef.current = {
                baseScale: scale, baseDist: 0, basePan: { ...pan },
                mid: { x: 0, y: 0 },
                dragging: true,
                last: { x: e.touches[0].clientX, y: e.touches[0].clientY },
            };
        } else if (e.touches.length === 1) {
            // начало возможного свайпа между файлами
            swipeRef.current = { x: e.touches[0].clientX, y: e.touches[0].clientY, active: true };
        }
    }

    function onTouchMove(e: React.TouchEvent) {
        const p = pinchRef.current;
        // Свайп: гасим, если жест стал вертикальным или перерос в мультитач
        const s = swipeRef.current;
        if (s && s.active && e.touches.length === 1) {
            const dx = e.touches[0].clientX - s.x;
            const dy = e.touches[0].clientY - s.y;
            if (Math.abs(dy) > Math.abs(dx)) s.active = false;
        }
        if (!p) return;
        if (p.dragging && e.touches.length === 1) {
            const dx = e.touches[0].clientX - p.last.x;
            const dy = e.touches[0].clientY - p.last.y;
            p.last = { x: e.touches[0].clientX, y: e.touches[0].clientY };
            setPan(prev => ({ x: prev.x + dx, y: prev.y + dy }));
            return;
        }
        if (e.touches.length === 2) {
            p.dragging = false;
            const d = dist(e.touches[0], e.touches[1]) || 1;
            const k = (p.baseScale * d) / p.baseDist;
            const ns = Math.max(1, Math.min(8, k));
            if (ns <= 1) setPan({ x: 0, y: 0 });
            setScale(ns);
        }
    }

    function onTouchEnd(e: React.TouchEvent) {
        // Свайп между файлами: гориз. смещение >60px, вертикаль заметно меньше, зума нет
        const s = swipeRef.current;
        if (s && s.active && scale <= 1 && e.changedTouches.length === 1) {
            const dx = e.changedTouches[0].clientX - s.x;
            const dy = e.changedTouches[0].clientY - s.y;
            if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5) {
                swipeRef.current = null;
                pinchRef.current = null;
                if (dx < 0) onNext();
                else onPrev();
                return;
            }
        }
        swipeRef.current = null;
        if (scale <= 1.02) { setScale(1); setPan({ x: 0, y: 0 }); }
        pinchRef.current = null;
    }

    /** Двойной тап — переключить зум 1x/2.5x */
    function onDoubleClick() {
        if (scale > 1) { setScale(1); setPan({ x: 0, y: 0 }); }
        else setScale(2.5);
    }

    return (
        <div style={{ flex:1, display:'flex', alignItems:'center', justifyContent:'center', overflow:'hidden', padding:16, position:'relative', touchAction:'none' }}
             onTouchStart={onTouchStart}
             onTouchMove={onTouchMove}
             onTouchEnd={onTouchEnd}
             onDoubleClick={onDoubleClick}>
            {src ? (
                <img src={src} alt=""
                     onDoubleClick={onDoubleClick}
                     style={{
                         maxWidth:'100%', maxHeight:'100%', objectFit:'contain', borderRadius:8,
                         transform: `translate(${pan.x}px, ${pan.y}px) scale(${scale})`,
                         transformOrigin: 'center center',
                         transition: pinchRef.current ? 'none' : 'transform .15s ease-out',
                         willChange: 'transform',
                     }} />
            ) : (
                <div style={{ textAlign:'center', color:'#555' }}>
                    <div style={{ fontSize:56, marginBottom:12 }}>{err ? '⚠️' : item.type === 'video' ? '🎥' : '📷'}</div>
                    <div style={{ fontSize:13, color: err ? '#e57373' : '#555' }}>{err || 'Загрузка…'}</div>
                </div>
            )}
            {/* Индикатор зума */}
            {src && scale > 1.02 && (
                <button onClick={() => { setScale(1); setPan({ x: 0, y: 0 }); }}
                        style={{ position:'absolute', top:10, right:10, background:'rgba(0,0,0,.65)', border:'1px solid rgba(255,255,255,.25)', borderRadius:10, padding:'6px 12px', color:'#fff', fontSize:12, cursor:'pointer' }}>
                    {scale.toFixed(1)}× ↺
                </button>
            )}
            {item.type === 'video' && (
                <button onClick={() => MotionDetector.openMedia({ id: item.id, type: item.type }).catch(() => {})}
                        style={{ position:'absolute', bottom:24, left:'50%', transform:'translateX(-50%)',
                                 background:'#1976D2', border:'none', borderRadius:10, padding:'12px 24px', color:'#fff',
                                 fontSize:14, cursor:'pointer', boxShadow:'0 4px 14px rgba(0,0,0,.5)' }}>
                    ▶ Воспроизвести видео
                </button>
            )}
        </div>
    );
}

export default function GalleryScreen({ onBack }: { onBack: () => void }) {
    const [items, setItems] = useState<MediaItem[]>([]);
    const [filter, setFilter] = useState<Filter>('all');
    const [sortDir, setSortDir] = useState<SortDir>('new');
    const [loading, setLoading] = useState(true);
    const [diag, setDiag] = useState<string | null>(null);
    const [viewer, setViewer] = useState<MediaItem | null>(null);
    const [selectedIds, setSelectedIds] = useState<Set<number>>(new Set());
    const [confirmDeleteAll, setConfirmDeleteAll] = useState(false);
    const [confirmDeleteSel, setConfirmDeleteSel] = useState(false);
    const [confirmDeleteViewer, setConfirmDeleteViewer] = useState(false);
    const [deletingViewer, setDeletingViewer] = useState(false);
    const viewerRef = useRef<MediaItem | null>(null);
    viewerRef.current = viewer;
    const selectionMode = selectedIds.size > 0;

    /* Кнопка/жест "назад" — закрываем просмотрщик */
    useEffect(() => {
        if (!isNative()) return;
        let handle: any = null;
        const setup = async () => {
            try {
                handle = await CapApp.addListener('backButton', () => {
                    if (confirmDeleteAll || confirmDeleteSel || confirmDeleteViewer) {
                        setConfirmDeleteAll(false); setConfirmDeleteSel(false); setConfirmDeleteViewer(false);
                        return;
                    }
                    if (selectedIds.size > 0) { setSelectedIds(new Set()); return; }
                    if (viewerRef.current) setViewer(null);
                });
            } catch {}
        };
        setup();
        return () => { handle?.remove?.(); };
    }, [selectedIds, confirmDeleteAll, confirmDeleteSel, confirmDeleteViewer]);

    /* Глобальный обработчик App.tsx шлёт сюда "close-overlay" (кнопка назад и свайп) */
    useEffect(() => {
        const close = () => {
            if (confirmDeleteAll || confirmDeleteSel || confirmDeleteViewer) {
                setConfirmDeleteAll(false); setConfirmDeleteSel(false); setConfirmDeleteViewer(false);
                return;
            }
            if (selectedIds.size > 0) { setSelectedIds(new Set()); return; }
            if (viewerRef.current) setViewer(null);
        };
        window.addEventListener('close-overlay', close);
        return () => window.removeEventListener('close-overlay', close);
    }, [selectedIds, confirmDeleteAll, confirmDeleteSel, confirmDeleteViewer]);

    /* Пока открыт оверлей — глобальный back не обрабатывается */
    useEffect(() => {
        (window as any).__overlayOpen = !!(viewer || selectionMode || confirmDeleteAll || confirmDeleteSel || confirmDeleteViewer);
        return () => { (window as any).__overlayOpen = false; };
    }, [viewer, selectionMode, confirmDeleteAll, confirmDeleteSel, confirmDeleteViewer]);

    const reload = useCallback(async () => {
        setLoading(true);
        if (isNative()) {
            try {
                const r: any = await MotionDetector.listMedia();
                const list = (r?.items || []) as MediaItem[];
                setItems(list);
                if (list.length === 0 && r?.error === 'no_permission') {
                    setDiag('no_permission');
                    MotionDetector.requestMediaPermission().catch(() => {});
                } else if (list.length === 0) {
                    setDiag('empty');
                } else {
                    setDiag(null);
                }
                setLoading(false);
                return;
            } catch (e: any) {
                setDiag('error: ' + (e?.message || e));
                setLoading(false);
                return;
            }
        }
        setDiag('web');
        setItems([]);
        setLoading(false);
    }, []);

    useEffect(() => { reload(); }, [reload]);

    useEffect(() => {
        const onVis = () => { if (!document.hidden) reload(); };
        document.addEventListener('visibilitychange', onVis);
        return () => document.removeEventListener('visibilitychange', onVis);
    }, [reload]);

    /* Сортировка + фильтр */
    const visible = items
        .filter(i => filter === 'all' || i.type === filter)
        .sort((a, b) => sortDir === 'new' ? b.date - a.date : a.date - b.date);

    /* Свайп-навигация в просмотрщике по текущему списку visible */
    const visibleRef = useRef(visible);
    visibleRef.current = visible;
    function viewerStep(delta: number) {
        setViewer(prev => {
            if (!prev) return prev;
            const list = visibleRef.current;
            const idx = list.findIndex(i => i.id === prev.id);
            if (idx < 0) return prev;
            const ni = (idx + delta + list.length) % list.length;
            return list[ni] ?? prev;
        });
    }
    const viewerGoPrev = useCallback(() => viewerStep(-1), []);
    const viewerGoNext = useCallback(() => viewerStep(1), []);

    /* Мультиселект */
    function toggleSelect(id: number) {
        setSelectedIds(prev => {
            const n = new Set(prev);
            if (n.has(id)) n.delete(id); else n.add(id);
            return n;
        });
    }
    function exitSelection() { setSelectedIds(new Set()); }

    async function removeSelected() {
        const sel = items.filter(i => selectedIds.has(i.id));
        if (sel.length === 0) { setConfirmDeleteSel(false); return; }
        try {
            await MotionDetector.deleteMediaMany({ items: sel.map(i => ({ id: i.id, type: i.type })) });
        } catch {}
        setItems(prev => prev.filter(i => !selectedIds.has(i.id)));
        setSelectedIds(new Set());
        setConfirmDeleteSel(false);
        reload();
    }

    async function deleteViewed() {
        if (!viewer) return;
        setDeletingViewer(true);
        try {
            await MotionDetector.deleteMedia({ id: viewer.id, type: viewer.type });
            setItems(prev => prev.filter(i => i.id !== viewer.id));
            setConfirmDeleteViewer(false);
            setViewer(null);
        } catch {}
        setDeletingViewer(false);
    }

    async function deleteAll() {
        try {
            await MotionDetector.deleteAllMedia();
        } catch {}
        setItems([]);
        setSelectedIds(new Set());
        setConfirmDeleteAll(false);
        setDiag('empty');
        reload();
    }

    async function requestPerm() {
        try {
            const r: any = await MotionDetector.requestMediaPermission();
            if (r?.granted) reload();
        } catch {}
    }

    const counts = {
        all: items.length,
        photo: items.filter(i => i.type === 'photo').length,
        video: items.filter(i => i.type === 'video').length,
    };

    return (
        <div style={{ width:'100%', height:'100%', background:'#0f0f0f', color:'#fff', overflow:'auto', display:'flex', flexDirection:'column', position:'relative' }}>
            {/* Шапка */}
            <div style={{ padding:'12px 16px', display:'flex', alignItems:'center', gap:12, borderBottom:'1px solid #333', background:'#1a1a1a', flexShrink:0 }}>
                {selectionMode ? (
                    <>
                        <button onClick={exitSelection} style={{ background:'none', border:'none', color:'#fff', fontSize:24, cursor:'pointer', padding:0, lineHeight:1 }}>✕</button>
                        <h2 style={{ margin:0, fontSize:18, flex:1 }}>Выбрано: {selectedIds.size}</h2>
                        <button onClick={() => { const all = new Set(visible.map(i => i.id)); setSelectedIds(all.size === selectedIds.size ? new Set() : all); }}
                                style={{ background:'none', border:'1px solid #444', borderRadius:10, padding:'6px 12px', color:'#ccc', fontSize:13, cursor:'pointer' }}>
                            {visible.length > 0 && visible.every(i => selectedIds.has(i.id)) ? 'Снять все' : 'Выбрать все'}
                        </button>
                    </>
                ) : (
                    <>
                        <button onClick={onBack} style={{ background:'none', border:'none', color:'#fff', fontSize:24, cursor:'pointer', padding:0, lineHeight:1 }}>←</button>
                        <h2 style={{ margin:0, fontSize:20, flex:1 }}>Галерея</h2>
                        {loading && <span style={{ fontSize:12, color:'#555' }}>загрузка…</span>}
                        {items.length > 0 && !confirmDeleteAll && (
                            <button onClick={() => setConfirmDeleteAll(true)}
                                    title={`Удалить все записи (${counts.all})`}
                                    style={{ background:'rgba(229,57,53,.12)', border:'1px solid rgba(229,57,53,.35)', borderRadius:10, padding:'6px 12px', fontSize:17, cursor:'pointer', lineHeight:1 }}>
                                🗑
                            </button>
                        )}
                    </>
                )}
            </div>

            {/* Фильтры и сортировка */}
            {!selectionMode && (
                <div style={{ display:'flex', gap:8, padding:'10px 16px', borderBottom:'1px solid #222', flexShrink:0, alignItems:'center' }}>
                    {([['all','🗂'],['photo','📷'],['video','🎥']] as [Filter, string][]).map(([f, icon]) => (
                        <button key={f} onClick={() => setFilter(f)}
                                title={{ all: 'Все файлы', photo: 'Только фото', video: 'Только видео' }[f]}
                                style={{
                                    flex:1, padding:'8px 0', borderRadius:10, fontSize:15, cursor:'pointer',
                                    border: filter === f ? '1px solid #1976D2' : '1px solid #333',
                                    background: filter === f ? 'rgba(25,118,210,.2)' : '#1a1a1a',
                                    color: filter === f ? '#64b5f6' : '#aaa',
                                    fontWeight: filter === f ? 600 : 400,
                                }}>
                            {icon} <span style={{ fontSize:11, opacity:.7 }}>({counts[f]})</span>
                        </button>
                    ))}
                    <button onClick={() => setSortDir(d => d === 'new' ? 'old' : 'new')}
                            title={sortDir === 'new' ? 'Сначала новые' : 'Сначала старые'}
                            style={{ padding:'8px 10px', borderRadius:10, fontSize:13, cursor:'pointer',
                                     border:'1px solid #333', background:'#1a1a1a', color:'#aaa', whiteSpace:'nowrap' }}>
                        {sortDir === 'new' ? '⬇' : '⬆'}
                    </button>
                </div>
            )}

            {/* Сетка превью */}
            {!loading && visible.length === 0 && !selectionMode ? (
                <div style={{ padding:40, textAlign:'center', color:'#555' }}>
                    <div style={{ fontSize:40, marginBottom:10 }}>
                        {diag === 'no_permission' ? '🔒' : diag && (diag.startsWith('error') || diag === 'error') ? '⚠️' : '🗂'}
                    </div>
                    {diag === 'no_permission' ? (
                        <>
                            <div style={{ fontSize:14, color:'#e57373', marginBottom:8 }}>Нет доступа к фото и видео</div>
                            <div style={{ fontSize:12, marginBottom:16, lineHeight:1.6 }}>
                                Нажми кнопку — появится системный диалог,<br/>выбери «Разрешить» (или «Все файлы»).
                            </div>
                            <button onClick={requestPerm}
                                    style={{ background:'#1976D2', border:'none', borderRadius:10, padding:'10px 24px', color:'#fff', fontSize:14, cursor:'pointer' }}>
                                🔓 Разрешить доступ
                            </button>
                            <div style={{ marginTop:16, fontSize:11, color:'#555' }}>
                                Если диалог не появился: Настройки телефона → Приложения → KAS-detector → Разрешения → Фото и видео → «Разрешить»
                            </div>
                        </>
                    ) : diag && (diag.startsWith('error') || diag === 'error') ? (
                        <div style={{ fontSize:13, color:'#e57373' }}>
                            Ошибка чтения медиатеки:<br/>
                            <span style={{ fontSize:11, fontFamily:'monospace' }}>{diag}</span>
                            <br/><br/>
                            <button onClick={reload}
                                    style={{ background:'#333', border:'1px solid #555', borderRadius:10, padding:'8px 20px', color:'#fff', fontSize:13, cursor:'pointer' }}>
                                ↻ Повторить
                            </button>
                        </div>
                    ) : (
                        <div style={{ fontSize:14 }}>
                            {filter === 'photo' ? 'Фото пока нет' : filter === 'video' ? 'Видео пока нет' : 'Записей пока нет'}
                            <br/>Запустите детекцию — файлы появятся здесь.
                        </div>
                    )}
                </div>
            ) : (
                <div style={{ flex:1, padding:'12px 16px 24px', display:'grid', gridTemplateColumns:'repeat(3, 1fr)', gap:8, alignContent:'start' }}>
                    {visible.map(it => (
                        <Thumb key={it.id} item={it}
                               selected={selectedIds.has(it.id)}
                               selectionMode={selectionMode}
                               onClick={() => selectionMode ? toggleSelect(it.id) : setViewer(it)}
                               onLongPress={() => toggleSelect(it.id)} />
                    ))}
                </div>
            )}

            {/* Панель действий выделения */}
            {selectionMode && (
                <div style={{ padding:'12px 16px', display:'flex', gap:10, borderTop:'1px solid #333', background:'#1a1a1a', flexShrink:0 }}>
                    <button onClick={() => setConfirmDeleteSel(true)}
                            disabled={selectedIds.size === 0}
                            style={{ flex:1, background:'rgba(229,57,53,.15)', border:'1px solid rgba(229,57,53,.4)', color:'#e53935', borderRadius:10, padding:'12px 0', fontSize:14, cursor:'pointer', fontWeight:600 }}>
                        🗑 Удалить выбранные ({selectedIds.size})
                    </button>
                </div>
            )}

            {/* Полноэкранный просмотр */}
            {viewer && (
                <div style={{ position:'fixed', inset:0, background:'rgba(0,0,0,.97)', zIndex:1000, display:'flex', flexDirection:'column',
                              top:'env(safe-area-inset-top)', bottom:'env(safe-area-inset-bottom)', left:0, right:0 }}>
                    <div style={{ padding:'12px 16px', display:'flex', alignItems:'center', gap:10, background:'rgba(0,0,0,.6)', flexShrink:0 }}>
                        <button onClick={() => setViewer(null)} style={{ background:'none', border:'none', color:'#fff', fontSize:24, cursor:'pointer', padding:0, lineHeight:1 }}>✕</button>
                        <div style={{ flex:1, minWidth:0 }}>
                            <div style={{ fontSize:14, fontWeight:600, overflow:'hidden', textOverflow:'ellipsis', whiteSpace:'nowrap' }}>{viewer.name}</div>
                            <div style={{ fontSize:12, color:'#888' }}>
                                {fmtDate(viewer.date)}{viewer.size ? ` · ${fmtSize(viewer.size)}` : ''}
                                {viewer.width ? ` · ${viewer.width}×${viewer.height}` : ''}
                            </div>
                        </div>
                        <button onClick={() => MotionDetector.openMedia({ id: viewer.id, type: viewer.type }).catch(() => {})}
                                style={{ background:'rgba(255,255,255,.15)', border:'none', borderRadius:10, padding:'8px 14px', color:'#fff', fontSize:13, cursor:'pointer', whiteSpace:'nowrap' }}>
                            ↗ Открыть
                        </button>
                    </div>
                    <ViewerContent item={viewer} onPrev={viewerGoPrev} onNext={viewerGoNext} />
                    <div style={{ padding:'12px 16px', display:'flex', justifyContent:'center', background:'rgba(0,0,0,.6)', flexShrink:0 }}>
                        <button onClick={() => setConfirmDeleteViewer(true)}
                                disabled={deletingViewer}
                                style={{ background:'rgba(229,57,53,.15)', border:'1px solid rgba(229,57,53,.4)', color:'#e53935', borderRadius:10, padding:'10px 24px', fontSize:14, cursor: deletingViewer ? 'wait' : 'pointer', opacity: deletingViewer ? .6 : 1 }}>
                            {deletingViewer ? 'Удаление…' : '🗑 Удалить'}
                        </button>
                    </div>
                </div>
            )}

            {/* Подтверждение удаления выбранных */}
            {confirmDeleteSel && (
                <div style={{ position:'fixed', inset:0, background:'rgba(0,0,0,.8)', zIndex:1100, display:'flex', alignItems:'center', justifyContent:'center', padding:24 }}>
                    <div style={{ background:'#1e1e1e', borderRadius:14, padding:24, maxWidth:320, width:'100%', border:'1px solid #333' }}>
                        <div style={{ fontSize:16, fontWeight:600, marginBottom:10 }}>🗑 Удалить выбранные?</div>
                        <div style={{ fontSize:13, color:'#aaa', marginBottom:20, lineHeight:1.5 }}>
                            Будет удалено файлов: <b style={{ color:'#fff' }}>{selectedIds.size}</b>.<br/>Действие необратимо.
                        </div>
                        <div style={{ display:'flex', gap:10 }}>
                            <button onClick={() => setConfirmDeleteSel(false)}
                                    style={{ flex:1, background:'#2a2a2a', border:'1px solid #444', color:'#ccc', borderRadius:10, padding:'10px 0', fontSize:14, cursor:'pointer' }}>
                                Отмена
                            </button>
                            <button onClick={removeSelected}
                                    style={{ flex:1, background:'#e53935', border:'none', color:'#fff', borderRadius:10, padding:'10px 0', fontSize:14, cursor:'pointer', fontWeight:600 }}>
                                Удалить
                            </button>
                        </div>
                    </div>
                </div>
            )}

            {/* Подтверждение удаления ВСЕГО */}
            {confirmDeleteAll && (
                <div style={{ position:'fixed', inset:0, background:'rgba(0,0,0,.8)', zIndex:1100, display:'flex', alignItems:'center', justifyContent:'center', padding:24 }}>
                    <div style={{ background:'#1e1e1e', borderRadius:14, padding:24, maxWidth:320, width:'100%', border:'1px solid #333' }}>
                        <div style={{ fontSize:16, fontWeight:600, marginBottom:10 }}>🗑 Удалить ВСЕ записи?</div>
                        <div style={{ fontSize:13, color:'#aaa', marginBottom:20, lineHeight:1.5 }}>
                            Будут удалены все файлы KAS-detector ({counts.all}):<br/>
                            📷 {counts.photo} фото · 🎥 {counts.video} видео<br/>
                            <span style={{ color:'#e57373' }}>Действие необратимо.</span>
                        </div>
                        <div style={{ display:'flex', gap:10 }}>
                            <button onClick={() => setConfirmDeleteAll(false)}
                                    style={{ flex:1, background:'#2a2a2a', border:'1px solid #444', color:'#ccc', borderRadius:10, padding:'10px 0', fontSize:14, cursor:'pointer' }}>
                                Отмена
                            </button>
                            <button onClick={deleteAll}
                                    style={{ flex:1, background:'#e53935', border:'none', color:'#fff', borderRadius:10, padding:'10px 0', fontSize:14, cursor:'pointer', fontWeight:600 }}>
                                Удалить всё
                            </button>
                        </div>
                    </div>
                </div>
            )}

            {/* Подтверждение удаления файла из просмотрщика */}
            {confirmDeleteViewer && viewer && (
                <div style={{ position:'fixed', inset:0, background:'rgba(0,0,0,.8)', zIndex:1100, display:'flex', alignItems:'center', justifyContent:'center', padding:24 }}>
                    <div style={{ background:'#1e1e1e', borderRadius:14, padding:24, maxWidth:320, width:'100%', border:'1px solid #333' }}>
                        <div style={{ fontSize:16, fontWeight:600, marginBottom:10 }}>🗑 Удалить файл?</div>
                        <div style={{ fontSize:13, color:'#aaa', marginBottom:20, lineHeight:1.5, wordBreak:'break-all' }}>
                            {viewer.name}<br/>
                            <span style={{ color:'#e57373' }}>Действие необратимо.</span>
                        </div>
                        <div style={{ display:'flex', gap:10 }}>
                            <button onClick={() => setConfirmDeleteViewer(false)}
                                    style={{ flex:1, background:'#2a2a2a', border:'1px solid #444', color:'#ccc', borderRadius:10, padding:'10px 0', fontSize:14, cursor:'pointer' }}>
                                Отмена
                            </button>
                            <button onClick={deleteViewed}
                                    disabled={deletingViewer}
                                    style={{ flex:1, background:'#e53935', border:'none', color:'#fff', borderRadius:10, padding:'10px 0', fontSize:14, cursor: deletingViewer ? 'wait' : 'pointer', fontWeight:600, opacity: deletingViewer ? .6 : 1 }}>
                                {deletingViewer ? 'Удаление…' : 'Удалить'}
                            </button>
                        </div>
                    </div>
                </div>
            )}
        </div>
    );
}
