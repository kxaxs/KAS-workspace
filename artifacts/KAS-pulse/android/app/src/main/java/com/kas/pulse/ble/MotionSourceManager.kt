package com.kas.pulse.ble

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.kas.pulse.data.monitor.MonitorStore

/**
 * Менеджер источников движения (каскад с fallback) и режимов трекера
 * — State Machine всей архитектуры движения (зеркально preview.html).
 *
 * ── Каскад источников ──
 * Приоритет 1 — нагрудник с RSCS (0x1814): каденс и уровень берутся
 *   с корпуса, телефон при этом спит (экономия батареи). Наличие
 *   сервиса определяется при подключении по GATT-таблице; провал
 *   подписки — не ошибка: каскад молча падает на телефон.
 * Приоритет 2 — телефон (DeviceSensorMotionProvider): в фоне —
 *   системный шагомер пакетными событиями, в тренировке — сырой
 *   акселерометр игровой частоты.
 * Приоритет 3 — данных движения нет: классификатор переходит на
 *   эвристику кардио-профиля (пила силовой / плато кардио —
 *   см. WellnessAnalyzer.classifyActivity).
 *
 * ── Режимы работы (State Machine) ──
 * BACKGROUND «круглосуточный мониторинг 24/7» — экономия батареи:
 *   опрос шагомера пакетами, запись уровня и каденса в день раз в
 *   10 с ([sampleIntoStore] — тикер MonitorService). Автосессии
 *   фона подтверждаются гистерезисом ~6 мин (WellnessAnalyzer).
 * WORKOUT «целевая тренировка» (ручной «Старт»): максимум точности —
 *   акселерометр GAME-частоты, каденс каждую секунду; шаги тренировки
 *   (2.14.3) — слияние: точная дельта hardware-счётчика телефона, пока
 *   он «тикает» (телефон на теле), иначе интеграл каденса нагрудника по
 *   приходу RSC-пакетов (WorkoutSession); энергосберегающие фильтры
 *   сняты ([setWorkoutMode]; wakelock и foreground-уведомление держит
 *   MainActivity). При активном нагруднике телефон держит один шагомер
 *   (stepsOnly) — именно для слияния. Ручная тренировка — абсолютный
 *   приоритет: автосессии на её интервале не создаются.
 *
 * Потоки: attach/detach нагрудника — Binder (GATT); колбеки RSC —
 * Binder; старт/стоп телефона и тикер записи — главный поток.
 * Регистрация сенсоров всегда выполняется через [mainHandler].
 */
object MotionSourceManager {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var appContext: Context? = null
    @Volatile private var chestActive = false
    @Volatile private var deviceWanted = false
    @Volatile private var workoutActive = false

    /** Начало ручной тренировки (0 — тренировки нет): приоритет над фоном. */
    @Volatile var workoutStartMs: Long = 0L
        private set

    private val chest = BleChestStrapMotionProvider()
    private var device: DeviceSensorMotionProvider? = null

    /**
     * B: колбек RSC-пакета для тренировки (Binder-поток): MainViewModel
     * интегрирует шаги сессии в момент прихода пакета. null — тренировки нет.
     */
    @Volatile var workoutRscSink: ((cadenceSpm: Int) -> Unit)? = null

    /** Активный источник каскада: "chest" | "device" | null. */
    val activeSource: String?
        get() = when {
            chestActive -> "chest"
            device?.isRunning == true -> "device"
            else -> null
        }

    /** Человекочитаемый источник для статуса мониторинга. */
    fun activeSourceLabel(): String? = when (activeSource) {
        "chest" -> "нагрудник"
        "device" -> "телефон"
        else -> null
    }

    // ── Приоритет 1: нагрудник (поток Binder) ────────────────────────────────

    /**
     * GATT-таблица просканирована: есть сервис движения (RSCS) —
     * нагрудник становится источником №1, телефон останавливается.
     * [found] = false снимает нагрудник (сервиса нет или подписка
     * не удалась) — каскад падает на телефон, если он был нужен.
     */
    fun attachChestStrap(context: Context, found: Boolean) {
        appContext = context.applicationContext
        if (found) {
            chest.start()
            chestActive = true
            // телефон спит — экономия батареи; исключение — идущая тренировка:
            // шагомер остаётся зарегистрированным для слияния шагов (C)
            if (workoutActive) applyDeviceMode() else stopDeviceProvider()
            Log.d(TAG, "каскад: нагрудник с движением — приоритет 1")
        } else {
            chestActive = false
            if (deviceWanted || workoutActive) startDeviceProvider()
            applyDeviceMode()
        }
    }

    /** Нагрудник отключён: фолбэк на телефон, канал движения чистится. */
    fun detachChestStrap() {
        chestActive = false
        chest.stop()
        MotionChannel.clear()
        // тренировка идёт — источник движения поднимает сама тренировка,
        // даже при выключенном мониторинге (и в полном режиме WORKOUT)
        if (deviceWanted || workoutActive) startDeviceProvider()
        applyDeviceMode()
        Log.d(TAG, "каскад: нагрудник отключён — фолбэк на телефон")
    }

    /** RSC Measurement (поток Binder): скорость (м/с) и каденс (шаги/мин). */
    fun onChestRsc(speedMps: Double, cadenceSpm: Int) {
        if (!chestActive) return
        chest.onRscMeasurement(speedMps, cadenceSpm)
        MotionChannel.update(chest.motionIntensity, 'c')   // датчик на теле (2.15.0)
        // B: шаги тренировки интегрируются в момент прихода пакета
        workoutRscSink?.invoke(cadenceSpm)
    }

    // ── Приоритет 2: телефон (главный поток) ─────────────────────────────────

    /** Мониторинг включён (MonitorService стартовал) — телефон нужен. */
    fun startDeviceMotion(context: Context) {
        appContext = context.applicationContext
        deviceWanted = true
        if (!chestActive) startDeviceProvider()
    }

    /** Мониторинг остановился — телефон не нужен, канал чистится. */
    fun stopDeviceMotion() {
        deviceWanted = false
        // идёт тренировка — источник ей нужен и без мониторинга:
        // снимаем только «хотелку» фона, тренировка держит свой режим
        if (!workoutActive) {
            stopDeviceProvider()
            MotionChannel.clear()
        }
    }

    private fun startDeviceProvider() {
        if (device?.isRunning == true) return
        mainHandler.post {
            val ctx = appContext ?: return@post
            val p = device ?: DeviceSensorMotionProvider(ctx).also { device = it }
            // режим применяется до старта: WORKOUT — GAME-частота (или один
            // шагомер при активном нагруднике), BACKGROUND — экономия
            p.setStepsOnly(workoutActive && chestActive)
            p.setHighRate(workoutActive && !chestActive)
            p.start()
        }
    }

    /** Смена режима уже работающего источника: WORKOUT ⇄ BACKGROUND,
     *  полный ⇄ stepsOnly (нагрудник активен — телефону один шагомер). */
    private fun applyDeviceMode() {
        val p = device ?: return
        mainHandler.post {
            if (!p.isRunning) return@post
            p.setStepsOnly(workoutActive && chestActive)
            p.setHighRate(workoutActive && !chestActive)
        }
    }

    private fun stopDeviceProvider() {
        val p = device ?: return
        mainHandler.post { p.stop() }
    }

    // ── Режим тренировки: максимум точности ──────────────────────────────────

    /**
     * WORKOUT ⇄ BACKGROUND. Вызывается MainViewModel при старте/стопе
     * ручной тренировки: акселерометр переключается на игровую частоту,
     * автосессии фона с этого момента не создаются (конфликт решается
     * в пользу ручной записи). Тренировке источник нужен всегда — даже
     * при выключенном мониторинге (фоновый трекер не запущен): сенсоры
     * поднимает сама тренировка и сама же их гасит при остановке.
     */
    fun setWorkoutMode(context: Context, active: Boolean, startMs: Long = 0L) {
        appContext = context.applicationContext
        workoutActive = active
        workoutStartMs = if (active) startMs else 0L
        if (active) {
            // Тренировке источник нужен всегда — даже при выключенном
            // мониторинге. При активном нагруднике телефон поднимает один
            // шагомер (stepsOnly): слияние шагов (C) — телефон на теле даёт
            // точную дельту счётчика, нагрудник — каденс и уровень.
            startDeviceProvider()
            applyDeviceMode()
        } else {
            applyDeviceMode()
            // мониторинг выключен ИЛИ нагрудник — источник фона: телефон гасим
            if (!deviceWanted || chestActive) stopDeviceProvider()
        }
        Log.d(TAG, if (active) "режим WORKOUT: опрос на максимум" else "режим BACKGROUND: экономия")
    }

    val isWorkoutMode: Boolean get() = workoutActive

    // ── Чтение для экрана тренировки (каденс 1 Гц) ───────────────────────────

    /** Каденс активного источника (шаги/мин); null — данных нет. */
    fun currentCadence(): Int? = activeProvider()?.cadence

    /** A: показание hardware-счётчика телефона для слияния шагов;
     *  null — шагомер не зарегистрирован или ещё не дал событий. */
    fun counterTotal(): Int? = device?.counterTotal()

    private fun activeProvider(): IMotionDataProvider? = when {
        chestActive -> chest
        device?.isRunning == true -> device
        else -> null
    }

    // ── Запись дня (тикер MonitorService, каждые 10 с) ───────────────────────

    /**
     * BACKGROUND-тикер: уровень и каденс активного источника — в день
     * записи (рядом с пульсом, сглаженный фон 5–15 с) и в MotionChannel
     * (гейт качества RR). Источник недоступен — канал чистится:
     * классификатор переходит на эвристику кардио-профиля.
     */
    fun sampleIntoStore(context: Context) {
        val provider = activeProvider()
        val lvl = provider?.motionIntensity ?: -1
        if (lvl >= 0) {
            val src = if (chestActive) 'c' else 'd'   // источник для калорий умеренной (2.15.0)
            MotionChannel.update(lvl, src)
            MonitorStore.get(context).addMotion(lvl, src)
        } else {
            MotionChannel.clear()
        }
        provider?.cadence?.let { MonitorStore.get(context).addCadence(it) }
    }

    private const val TAG = "MotionSourceManager"
}
