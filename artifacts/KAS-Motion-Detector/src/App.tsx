import { useState, useEffect, useRef, useCallback } from 'react';
import { App as CapApp } from '@capacitor/app';
import HomeScreen from './components/HomeScreen';
import SettingsScreen from './components/SettingsScreen';
import GalleryScreen from './components/GalleryScreen';

type Screen = 'home' | 'settings' | 'gallery';

export default function App() {
    const [screen, setScreen] = useState<Screen>('home');
    const [exitHint, setExitHint] = useState(false);
    const lastBackRef = useRef(0);
    const screenRef = useRef<Screen>('home');
    screenRef.current = screen;

    /** Обработка "назад": с внутреннего экрана — на главный, с главного — двойной назад = выход */
    const handleBack = useCallback(() => {
        // Открыт оверлей (просмотрщик в галерее) — back/свайп закрывает только его
        if ((window as any).__overlayOpen) {
            window.dispatchEvent(new CustomEvent('close-overlay'));
            return;
        }
        if (screenRef.current !== 'home') {
            // Возврат на главный экран (работает из журнала и настроек)
            setExitHint(false);
            setScreen('home');
            return;
        }
        // Уже на главном: двойное нажатие = выход
        const now = Date.now();
        if (now - lastBackRef.current < 2500) {
            CapApp.exitApp().catch(() => window.close());
            return;
        }
        lastBackRef.current = now;
        setExitHint(true);
    }, []);

    /* Системная кнопка/жест "назад" — Capacitor App plugin (Android) */
    useEffect(() => {
        let handle: any = null;
        const setup = async () => {
            try {
                handle = await CapApp.addListener('backButton', handleBack);
            } catch {
                // Браузер — плагина нет, работает только свайп ниже
            }
        };
        setup();
        return () => { handle?.remove?.(); };
    }, [handleBack]);

    /* Автоскрытие подсказки выхода */
    useEffect(() => {
        if (!exitHint) return;
        const t = setTimeout(() => setExitHint(false), 2500);
        return () => clearTimeout(t);
    }, [exitHint]);

    /* Свайп-навигация: свайп от левого края вправо = "назад" */
    useEffect(() => {
        let startX = 0, startY = 0, tracking = false;
        const EDGE = 40;

        const onTouchStart = (e: TouchEvent) => {
            const t = e.touches[0];
            if (t.clientX <= EDGE) { startX = t.clientX; startY = t.clientY; tracking = true; }
            else tracking = false;
        };
        const onTouchEnd = (e: TouchEvent) => {
            if (!tracking) return;
            tracking = false;
            const t = e.changedTouches[0];
            const dx = t.clientX - startX;
            const dy = Math.abs(t.clientY - startY);
            if (dx > 80 && dy < 50) handleBack();
        };
        document.addEventListener('touchstart', onTouchStart, { passive: true });
        document.addEventListener('touchend', onTouchEnd, { passive: true });
        return () => {
            document.removeEventListener('touchstart', onTouchStart);
            document.removeEventListener('touchend', onTouchEnd);
        };
    }, [handleBack]);

    return (
        <div style={{ width:'100%', height:'100%', background:'#0a0a0a', color:'#fff', fontFamily:'system-ui,-apple-system,sans-serif', overflow:'hidden' }}>
            {screen === 'home' && <HomeScreen onNavigate={setScreen} />}
            {screen === 'settings' && <SettingsScreen onBack={() => setScreen('home')} />}
            {screen === 'gallery' && <GalleryScreen onBack={() => setScreen('home')} />}

            {exitHint && (
                <div style={{
                    position:'fixed', bottom:80, left:'50%', transform:'translateX(-50%)',
                    background:'rgba(0,0,0,.85)', color:'#fff', padding:'12px 24px',
                    borderRadius:12, fontSize:14, zIndex:1000, whiteSpace:'nowrap',
                    border:'1px solid #333',
                }}>
                    Нажмите «назад» ещё раз для выхода
                </div>
            )}
        </div>
    );
}
