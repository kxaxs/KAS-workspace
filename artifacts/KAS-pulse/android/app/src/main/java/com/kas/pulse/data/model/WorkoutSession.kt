package com.kas.pulse.data.model

data class HeartRateSample(
    val timestampMs: Long = System.currentTimeMillis(),
    val bpm: Int,
    val caloriesPerMinute: Double = 0.0,
    val totalCaloriesBurned: Double = 0.0
)

data class WorkoutSession(
    val startTimeMs: Long = System.currentTimeMillis(),
    var endTimeMs: Long = 0L,
    val samples: MutableList<HeartRateSample> = mutableListOf(),
    var totalCalories: Double = 0.0,
    var avgHeartRate: Double = 0.0,
    var maxHeartRate: Int = 0,
    var minHeartRate: Int = Int.MAX_VALUE,
    var sampleCount: Int = 0,
    /** Суммарное время, проведённое на паузе, мс */
    var pausedTotalMs: Long = 0L,
    /** Момент начала текущей паузы (0 — тренировка не на паузе) */
    var pauseStartedAtMs: Long = 0L,
    // ── Спец-аналитика движения (2.14.0, каскад источников) ───────────────────
    /** Каденс: сумма замеров (шаги/мин, только > 0) для среднего на финише. */
    var cadSum: Int = 0,
    /** Число замеров каденса (каденс копится только при шагах). */
    var cadCount: Int = 0,
    /** Шаги тренировки (2.14.3, слияние): точная дельта hardware-счётчика
     *  телефона, пока он «тикает» (телефон на теле), иначе — интеграл
     *  каденса нагрудника по приходу RSC-пакетов. */
    var steps: Int = 0,
    /** Дробный аккумулятор интеграла нагрудника (каденс × dt между пакетами). */
    var stepAcc: Double = 0.0,
    /** Тип, выбранный чипом до старта: предвыбор в диалоге сохранения. */
    var presetType: WorkoutTypes.Kind? = null
) {
    val isPaused: Boolean get() = pauseStartedAtMs > 0

    /**
     * Чистое время тренировки: без учёта пауз.
     */
    val durationMs: Long
        get() {
            val end = if (endTimeMs > 0) endTimeMs else System.currentTimeMillis()
            val paused = pausedTotalMs +
                (if (isPaused) System.currentTimeMillis() - pauseStartedAtMs else 0L)
            return (end - startTimeMs - paused).coerceAtLeast(0L)
        }
    val durationMinutes: Double get() = durationMs / 60_000.0

    /**
     * Called from the BLE binder thread; read from the main thread when the
     * workout is stopped. Synchronized to avoid torn reads of the aggregates.
     */
    @Synchronized
    fun addSample(sample: HeartRateSample) {
        samples.add(sample)
        totalCalories = sample.totalCaloriesBurned
        if (sample.bpm > maxHeartRate) maxHeartRate = sample.bpm
        if (sample.bpm < minHeartRate) minHeartRate = sample.bpm
        // Incremental mean (O(1) instead of a full pass over the samples list)
        sampleCount++
        avgHeartRate += (sample.bpm - avgHeartRate) / sampleCount
    }

    @Synchronized
    fun samplesSnapshot(): List<HeartRateSample> = samples.toList()

    // ── Спец-аналитика движения ───────────────────────────────────────────────

    /** Опора времени интеграла нагрудника (B): момент последнего RSC-пакета —
     *  шаги интегрируются по фактическому интервалу между пакетами. */
    private var lastRscMs = 0L

    // ── Слияние шагов (2.14.3, A + C): hardware-счётчик телефона ⇄ нагрудник ──
    /** База счётчика: показание на старте/передаче/восстановлении — дельта
     *  шагов считается от неё. null — ещё не инициализирована (отрицательная
     *  база легальна: нагрудник мог накопить больше шагов, чем счётчик). */
    private var counterBase: Int? = null
    /** Последнее прочитанное показание счётчика. */
    private var counterLast = -1
    /** Момент последнего изменения счётчика («тикает» — телефон на теле). */
    private var counterChangeMs = 0L
    /** Шаги, накопленные на паузах: счётчик о паузе тренировки не знает. */
    private var counterPausedSteps = 0
    /** Показание счётчика на начало текущей паузы (-1 — не на паузе). */
    private var counterPauseBase = -1
    /** Живая дельта текущей паузы (фиксируется при возобновлении). */
    private var counterPauseLive = 0
    /** Состояние слияния: true — шаги из счётчика, false — из интеграла нагрудника. */
    private var counterLive = false
    /** Бесшовная передача: интеграл нагрудника продолжается со смещением. */
    private var chestOffset = 0.0

    /**
     * Срез статистики каскада (пакеты пульса 1 Гц + таймер экрана тренировки):
     * каденс каскада копится в среднее, hardware-шагомер телефона
     * семплируется, слияние разрешает шаги ([resolveSteps]). Шаги из каденса
     * здесь НЕ интегрируются: телефон даёт точную дельту счётчика (A),
     * нагрудник интегрируется по приходу RSC-пакетов (B, [onRscStep]).
     * На паузе не вызывается — счётчики заморожены ([touchMotion]).
     */
    @Synchronized
    fun snapshotMotion(cadence: Int?, counterTotal: Int?) {
        if (isPaused) { touchMotion(counterTotal); return }
        val now = System.currentTimeMillis()
        if (cadence != null && cadence > 0) {
            cadSum += cadence
            cadCount++
        }
        updateCounter(counterTotal, now)
        resolveSteps(now)
    }

    /**
     * B: RSC-пакет нагрудника (Binder-поток, ~1 Гц на ходу): каденс
     * интегрируется в момент прихода пакета — удержания последнего
     * значения между срезами нет; нагрудник замолчал ⇒ пакетов нет ⇒
     * шаги не капают («фантомный» хвост после остановки исключён).
     * Интервал между пакетами с потолком [RSC_GAP_MAX_MS]: первый пакет
     * после долгого молчания (остановка) не должен интегрировать всю паузу.
     */
    @Synchronized
    fun onRscStep(cadenceSpm: Int, counterTotal: Int?) {
        if (isPaused) { touchMotion(counterTotal); return }
        val now = System.currentTimeMillis()
        if (cadenceSpm > 0) {
            val dtMs = if (lastRscMs > 0L) (now - lastRscMs).coerceIn(0L, RSC_GAP_MAX_MS) else 1_000L
            stepAcc += cadenceSpm * dtMs / 60_000.0
        }
        lastRscMs = now
        updateCounter(counterTotal, now)
        resolveSteps(now)
    }

    /**
     * Пауза: шаги не копятся, опоры времени сдвигаются (иначе интервал
     * паузы попал бы в интеграл нагрудника после возобновления), а шаги,
     * пройденные на паузе, запоминаются: hardware-счётчик о паузе не
     * знает, его дельту нужно уменьшить на них.
     */
    @Synchronized
    fun touchMotion(counterTotal: Int?) {
        val now = System.currentTimeMillis()
        lastRscMs = now
        if (counterTotal != null && counterTotal >= 0) {
            if (counterLast >= 0 && counterTotal != counterLast) counterChangeMs = now
            counterLast = counterTotal
            if (counterBase == null) counterBase = counterTotal - steps
            if (counterPauseBase < 0) counterPauseBase = counterTotal
            counterPauseLive = (counterTotal - counterPauseBase).coerceAtLeast(0)
        }
    }

    /** A: семплирование hardware-счётчика — база слияния и детект «тиканья». */
    private fun updateCounter(total: Int?, now: Long) {
        if (total == null || total < 0) return
        if (counterLast >= 0) {
            if (total != counterLast) counterChangeMs = now
            // телефон перезагрузился: счётчик обнулился — сдвигаем базу, дельта цела
            val base = counterBase
            if (total < counterLast && base != null) counterBase = base - (counterLast - total)
        }
        counterLast = total
        // первое чтение: счётчик продолжает текущие шаги (старт / восстановление)
        if (counterBase == null) counterBase = total - steps
    }

    /**
     * C: слияние источников шагов. Счётчик «тикает» (менялся за последние
     * [COUNTER_TICK_WIN_MS] — телефон на теле) → шаги из его точной дельты;
     * молчит (телефон лежит) → из интеграла каденса нагрудника. Передача
     * бесшовная: новый источник продолжает с текущего значения, скачков нет.
     */
    private fun resolveSteps(now: Long) {
        // пауза закончилась: фиксируем шаги, пройденные на паузе
        if (counterPauseBase >= 0) {
            counterPausedSteps += counterPauseLive
            counterPauseBase = -1
            counterPauseLive = 0
        }
        val ticking = counterLast >= 0 && counterChangeMs > 0L &&
            now - counterChangeMs < COUNTER_TICK_WIN_MS
        if (ticking && !counterLive) {
            counterLive = true
            // бесшовная передача: счётчик продолжает текущее значение.
            // При steps == 0 база остаётся от первого чтения — дельта с
            // самого старта тренировки точная.
            if (steps > 0) {
                counterBase = counterLast - steps
                counterPausedSteps = 0
            }
        } else if (!ticking && counterLive) {
            chestOffset = steps - stepAcc      // нагрудник продолжает с текущего
            counterLive = false
        }
        val base = counterBase
        steps = if (counterLive && base != null) {
            (counterLast - base - counterPausedSteps).coerceAtLeast(0)
        } else {
            (stepAcc + chestOffset).toInt().coerceAtLeast(0)
        }
    }

    /** Восстановление после сбоя: счётчики продолжаются с места остановки;
     *  слияние пересобирается — интеграл нагрудника продолжает восстановленное
     *  значение (смещение), счётчик встанет с первого чтения. */
    @Synchronized
    fun restoreMotion(steps: Int, stepAcc: Double, cadSum: Int, cadCount: Int) {
        this.steps = steps
        this.stepAcc = stepAcc
        this.cadSum = cadSum
        this.cadCount = cadCount
        chestOffset = steps - stepAcc
        counterLive = false
        counterBase = null
        counterLast = -1
        counterChangeMs = 0L
        counterPausedSteps = 0
        counterPauseBase = -1
        counterPauseLive = 0
        lastRscMs = 0L
    }

    /** Средний каденс за тренировку (шаги/мин); null — шагов не было. */
    @Synchronized
    fun cadAvg(): Int? = if (cadCount > 0) cadSum / cadCount else null

    @Synchronized
    fun pause() {
        if (!isPaused && endTimeMs == 0L) {
            pauseStartedAtMs = System.currentTimeMillis()
        }
    }

    @Synchronized
    fun resume() {
        if (isPaused) {
            pausedTotalMs += System.currentTimeMillis() - pauseStartedAtMs
            pauseStartedAtMs = 0L
        }
    }

    @Synchronized
    fun finish() {
        if (endTimeMs == 0L) endTimeMs = System.currentTimeMillis()
        if (samples.isEmpty()) minHeartRate = 0
    }

    companion object {
        /** Окно «тиканья» счётчика: менялся за последние 10 с — телефон на теле. */
        private const val COUNTER_TICK_WIN_MS = 10_000L
        /** Потолок интервала между RSC-пакетами: нагрудник молчит = остановка,
         *  первый пакет после молчания не интегрирует всю паузу. */
        private const val RSC_GAP_MAX_MS = 2_500L
    }
}
