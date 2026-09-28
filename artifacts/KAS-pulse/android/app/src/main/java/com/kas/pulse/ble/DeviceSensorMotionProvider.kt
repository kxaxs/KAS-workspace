package com.kas.pulse.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.ArrayDeque
import kotlin.math.sqrt

/**
 * Приоритет 2 каскада: телефон.
 *
 * BACKGROUND 24/7 (экономия батареи): движение — пакетными событиями
 * системного шагомера TYPE_STEP_COUNTER (hardware-сенсор, микротоки,
 * FIFO-батчинг ~10 с). Каденс — дельта накопительного счётчика за
 * окно ~60 с; уровень 0–100 выводится из темпа шагов: покой 0–3,
 * ходьба 40–55 (выше порога мусора RR), бег 55–70. Акселерометр в
 * фоне НЕ регистрируется — «постоянный опрос сырых данных на высокой
 * частоте» запрещён архитектурой. Фолбэк, если шагомер недоступен
 * (нет датчика или разрешения ACTIVITY_RECOGNITION): пакетный
 * акселерометр низкой частоты (SENSOR_DELAY_NORMAL + батчинг) — сон
 * и гейт RR продолжают видеть шевеления.
 *
 * WORKOUT ([setHighRate] — ручной старт тренировки): максимум
 * точности — сырой акселерометр на игровой частоте (GAME) без
 * батчинга: RMS-уровень 1-с окнами (как фоновый канал раньше) и
 * каденс по событиям шагомера в коротком окне ~10 с (отклик на
 * смену темпа в секунды, остановка — темп 0 через 3 с, без
 * «фантомного» хвоста). Шаги тренировки (2.14.3) — точная дельта
 * накопительного счётчика ([counterTotal]), а не пересчёт через
 * окно каденса: окно остаётся только для отображения темпа.
 * WORKOUT при активном нагруднике ([setStepsOnly]): телефон спит
 * по-максимуму — зарегистрирован один шагомер (слияние шагов:
 * телефон на теле даёт точную дельту, нагрудник — каденс). Экран
 * тренировки читает значения каждую секунду.
 *
 * Потоки: регистрация слушателей — только на главном потоке
 * ([mainHandler]); колбеки сенсоров приходят на главный поток;
 * чтение состояния (каденс/уровень) — любые потоки.
 */
class DeviceSensorMotionProvider(private val context: Context) :
    IMotionDataProvider, SensorEventListener {

    override val name = "device"

    private val sm = context.getSystemService(SensorManager::class.java)
    private val stepCounter: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val accelerometer: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var isRunning = false
        private set

    /** Режим тренировки: сырой акселерометр + мгновенная аналитика. */
    @Volatile private var highRate = false

    /** WORKOUT при активном нагруднике: один шагомер для слияния шагов —
     *  акселерометр не поднимается (движение и каденс даёт нагрудник). */
    @Volatile private var stepsOnly = false

    // шагомер доступен (датчик есть + разрешение) — фон на нём
    @Volatile private var useSteps = false
    // акселерометр зарегистрирован (тренировка или фолбэк фона)
    @Volatile private var useAccel = false

    // ── Шагомер: накопительный счётчик (ts, шаги с загрузки) ─────────────────
    private val stepLog = ArrayDeque<Pair<Long, Int>>()
    @Volatile private var lastStepEventMs = 0L
    /** Последнее показание накопительного счётчика (шаги с загрузки). */
    @Volatile private var lastStepTotal = -1

    /**
     * A: показание hardware-счётчика для слияния шагов тренировки.
     * null — счётчик не зарегистрирован или ещё не дал ни одного события
     * после (пере)регистрации: база дельты не может быть старой.
     */
    fun counterTotal(): Int? =
        if (isRunning && useSteps && lastStepEventMs > 0L) lastStepTotal else null

    // ── Акселерометр: 1-с окна RMS (уровень 0–100) ───────────────────────────
    private var magSum = 0.0
    private var magSqSum = 0.0
    private var winSamples = 0
    private var winEndMs = 0L
    private val secLevels = ArrayDeque<Int>()      // последние 1-с уровни

    // ── IMotionDataProvider ──────────────────────────────────────────────────

    override val cadence: Int?
        get() = if (useSteps) cadenceInternal() else null

    override val motionIntensity: Int
        get() {
            if (!isRunning) return -1
            if (!useAccel) return levelFromCadence(cadenceInternal())
            synchronized(secLevels) {
                if (secLevels.isEmpty()) return -1
                return secLevels.average().toInt().coerceIn(0, 100)
            }
        }

    override val isStepDetected: Boolean
        get() = System.currentTimeMillis() - lastStepEventMs < STEP_FRESH_MS

    override fun start() {
        mainHandler.post { startInternal() }
    }

    override fun stop() {
        mainHandler.post { stopInternal() }
    }

    /** WORKOUT ⇄ BACKGROUND: смена частоты опроса и сброс счётчиков. */
    fun setHighRate(on: Boolean) {
        if (highRate == on) return
        highRate = on
        mainHandler.post {
            if (isRunning) {
                unregisterAll()
                resetStats()
                registerSensors()
            }
        }
    }

    /** WORKOUT ⇄ stepsOnly: нагрудник активен — телефону нужен один шагомер
     *  (слияние шагов); акселерометр и канал движения остаются за нагрудником. */
    fun setStepsOnly(on: Boolean) {
        if (stepsOnly == on) return
        stepsOnly = on
        mainHandler.post {
            if (isRunning) {
                unregisterAll()
                resetStats()
                registerSensors()
            }
        }
    }

    // ── Жизненный цикл (главный поток) ───────────────────────────────────────

    private fun startInternal() {
        if (isRunning) return
        isRunning = true
        resetStats()
        registerSensors()
        Log.d(TAG, "started: steps=$useSteps accel=$useAccel highRate=$highRate")
    }

    private fun stopInternal() {
        if (!isRunning) return
        unregisterAll()
        isRunning = false
        resetStats()
        Log.d(TAG, "stopped")
    }

    private fun registerSensors() {
        val sm = this.sm ?: return
        val sc = stepCounter
        useSteps = sc != null && hasActivityRecognition()
        if (sc != null && useSteps) {
            // stepsOnly (тренировка с нагрудником): шагомер без батчинга —
            // события сразу, слияние шагов живёт в реальном времени
            sm.registerListener(
                this, sc, SensorManager.SENSOR_DELAY_NORMAL,
                if (highRate || stepsOnly) 0 else BATCH_US
            )
        }
        // Акселерометр: в тренировке — всегда (сырой поток уровня движения);
        // в фоне — только фолбэк, когда шагомер недоступен; stepsOnly — никогда
        val ac = accelerometer
        useAccel = ac != null && !stepsOnly && (highRate || !useSteps)
        if (ac != null && useAccel) {
            magSum = 0.0; magSqSum = 0.0; winSamples = 0; winEndMs = 0L
            sm.registerListener(
                this, ac,
                if (highRate) SensorManager.SENSOR_DELAY_GAME else SensorManager.SENSOR_DELAY_NORMAL,
                if (highRate) 0 else BATCH_US
            )
        }
    }

    private fun unregisterAll() {
        sm?.unregisterListener(this)
        useSteps = false
        useAccel = false
    }

    private fun resetStats() {
        synchronized(stepLog) { stepLog.clear() }
        synchronized(secLevels) { secLevels.clear() }
        lastStepEventMs = 0L
        lastStepTotal = -1      // база слияния не может пережить (пере)регистрацию
        magSum = 0.0; magSqSum = 0.0; winSamples = 0; winEndMs = 0L
    }

    private fun hasActivityRecognition(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED

    // ── Колбеки сенсоров (главный поток) ─────────────────────────────────────

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !isRunning) return
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> onStepCounter(event)
            Sensor.TYPE_ACCELEROMETER -> onAccelerometer(event)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** Накопительный шагомер: темп за окно ~60 с → уровень и каденс.
     *  В тренировке окно короче (~10 с) — отклик на смену темпа в секунды. */
    private fun onStepCounter(event: SensorEvent) {
        val now = System.currentTimeMillis()
        val total = event.values[0].toInt()
        lastStepEventMs = now
        lastStepTotal = total          // A: показание для слияния шагов тренировки
        synchronized(stepLog) {
            stepLog.addLast(now to total)
            val keepMs = if (highRate) CAD_WIN_WORKOUT_MS else CAD_WIN_MS + 15_000L
            while (stepLog.isNotEmpty() && now - stepLog.first().first > keepMs) {
                stepLog.removeFirst()
            }
        }
        // текущий уровень из темпа шагов — в канал (гейт качества RR);
        // фолбэк фона без шагомера сюда не попадает; stepsOnly — канал
        // движения принадлежит нагруднику, телефон его не трогает
        if (!useAccel && !stepsOnly) MotionChannel.update(levelFromCadence(cadenceInternal()))
    }

    /**
     * Сырой акселерометр: 1-с окно RMS → уровень 0–100 (милли-g).
     * Шаги тренировки (2.14.3) — дельта счётчика шагомера; акселерометр
     * даёт только уровень движения (классификатор, гейт RR).
     */
    private fun onAccelerometer(event: SensorEvent) {
        val now = System.currentTimeMillis()
        val g = SensorManager.GRAVITY_EARTH
        val x = event.values[0] / g
        val y = event.values[1] / g
        val z = event.values[2] / g
        val mag = sqrt(x * x + y * y + z * z)      // ≈ 1g в покое

        magSum += mag
        magSqSum += mag * mag
        winSamples++
        if (winEndMs == 0L) winEndMs = now + WIN_MS
        if (now < winEndMs) return
        // конец 1-с окна: RMS-отклонение ускорения (милли-g) → уровень
        val n = winSamples.coerceAtLeast(1)
        val mean = magSum / n
        val variance = (magSqSum / n - mean * mean).coerceAtLeast(0.0)
        val level = (sqrt(variance) * 1000.0).toInt().coerceIn(0, 100)
        MotionChannel.update(level)
        synchronized(secLevels) {
            secLevels.addLast(level)
            if (secLevels.size > LEVEL_RING) secLevels.removeFirst()
        }
        magSum = 0.0; magSqSum = 0.0; winSamples = 0
        winEndMs = now + WIN_MS
    }

    // ── Каденс и уровень из темпа шагов ──────────────────────────────────────

    /** Темп шагов (шаги/мин) по дельтам накопительного счётчика.
     *  В тренировке свежесть короткая: 3 с без событий шагомера = остановка,
     *  темп 0 сразу (прежние 30 с досчитывали «фантомные» шаги хвостом). */
    private fun cadenceInternal(): Int {
        val staleMs = if (highRate) STALE_STEPS_WORKOUT_MS else STALE_STEPS_MS
        val last = synchronized(stepLog) { stepLog.lastOrNull() } ?: return 0
        if (System.currentTimeMillis() - last.first > staleMs) return 0
        val first = synchronized(stepLog) { stepLog.firstOrNull() } ?: return 0
        val winMs = last.first - first.first
        if (winMs <= 0L) return 0
        return ((last.second - first.second) * 60_000L / winMs).toInt()
    }

    /**
     * Уровень 0–100 из темпа шагов (фон 24/7 без акселерометра):
     * ходьба 40–55 — намеренно выше RR_BLOCK_LEVEL (40): RR-интервалы
     * при ходьбе — мусор, гейт должен их блокировать, как это делал
     * RMS-уровень акселерометра.
     */
    private fun levelFromCadence(spm: Int): Int = when {
        spm <= 0 -> 2
        spm < 80 -> 12 + spm / 6
        spm < 140 -> 40 + (spm - 80) / 4
        else -> 55 + ((spm - 140) / 3).coerceAtMost(15)
    }

    companion object {
        private const val TAG = "DeviceMotion"
        private const val BATCH_US = 10_000_000       // FIFO-батчинг ~10 с (мкс)
        private const val WIN_MS = 1_000L             // 1-с окно RMS
        private const val LEVEL_RING = 10             // кольцо 1-с уровней
        private const val CAD_WIN_MS = 60_000L        // окно каденса (фон)
        private const val STALE_STEPS_MS = 30_000L    // нет событий — темп 0 (фон)
        private const val CAD_WIN_WORKOUT_MS = 10_000L     // тренировка: короткое окно
        private const val STALE_STEPS_WORKOUT_MS = 3_000L  // тренировка: остановка — темп 0
        private const val STEP_FRESH_MS = 10_000L     // «шаг только что был»
    }
}
