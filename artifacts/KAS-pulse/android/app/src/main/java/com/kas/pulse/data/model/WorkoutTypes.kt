package com.kas.pulse.data.model

import android.content.Context
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.monitor.PersonalModel
import com.kas.pulse.data.prefs.ReadinessTestStore
import com.kas.pulse.data.prefs.UserPreferences
import kotlin.math.sqrt

/**
 * Типы тренировок: аэробная / смешанная / силовая.
 *
 * Автолёт по форме кривой пульса. Два независимых сигнала на 2-минутных окнах
 * (как в классификации активности дня):
 *  1) «рваность» внутри окна — SD >= 10: пилообразные подход–отдых — силовая;
 *     если при этом пик >= 90% ЧССmax — это короткие спринты-интервалы (HIIT) ->
 *     смешанная;
 *  2) разброс средних окон ПОСЛЕ снятия линейного тренда (прогрев и подъём в
 *     гору — плавный дрейф, а не интервалы) — чередование блоков высокой и
 *     низкой интенсивности -> смешанная;
 *  3) ровный пульс и внутри окон, и между ними -> аэробная.
 *
 * Калории по типу: аэробная и смешанная — пульсовая формула (Keytel) по
 * среднему пульса окон: формула линейна по пульсу, поэтому усреднение
 * «пик + отдых» внутри окна и есть честный интеграл (интервалы не
 * штрафуются). Силовая — 55% пульсовой надбавки: при работе с весами пульс
 * завышен относительно потребления кислорода (pressor-ответ); по литературе
 * силовая работа даёт 3-6 ккал/мин, а не 10+.
 */
object WorkoutTypes {

    /** Окно анализа — 2 минуты. */
    const val WIN_MS = 120_000L

    /** SD внутри окна >= 10 — «рваное» (подход-отдых). */
    const val RAGGED_SD = 10.0

    /** Разброс средних окон >= 9 — блоки (интервалы). */
    const val BLOCK_SD = 9.0

    /** Короче ~6 минут — уверенного автолёта нет. */
    const val MIN_WINS = 3

    /** Доля пульсовой надбавки для силовой. */
    const val STR_FACTOR = 0.55

    enum class Kind(
        val key: String,
        val label: String,
        val ico: String,
        val hint: String
    ) {
        AERO("aero", "Аэробная", "🏃", "ровный пульс: бег, вело, ходьба, эллипс"),
        MIXED("mixed", "Смешанная", "🔁", "чередование блоков: интервалы, HIIT, игровые"),
        STR("str", "Силовая", "🏋️", "подходы и отдых: железо, кроссфит");

        companion object {
            /** Из сохранённого ключа; null/пусто (старые записи) -> null. */
            fun of(key: String?): Kind? = entries.firstOrNull { it.key == key }
        }
    }

    /** Одно 2-минутное окно: средний пульс, SD, длительность. */
    data class Win(val avg: Double, val sd: Double, val ms: Long)

    /** ЧССmax (танаксиальная формула 220 - возраст). */
    fun maxHrOf(profile: UserProfile?): Int = 220 - (profile?.age ?: 30)

    /**
     * Диапазон зоны (lo..hi, уд/мин) по индексу 0..4 — как границы полос
     * на диаграммах: 50–60–70–80–90% ЧССmax, зона 5 — до самого ЧССmax.
     * Округление то же, что в zoneShares (полосы и классификация совпадают).
     */
    fun zoneRange(profile: UserProfile?, idx: Int): IntRange {
        val m = maxHrOf(profile)
        val lo = (m * (50 + 10 * idx) + 50) / 100
        val hi = if (idx == 4) m else (m * (60 + 10 * idx) + 50) / 100
        return lo..hi
    }

    /**
     * 2-минутные окна без перекрытия; длительность окна — до первой точки
     * следующего (паузы не оплачиваются калориями), минимум 4 точки.
     */
    fun windows(samples: List<HeartRateSample>): List<Win> {
        val wins = ArrayList<Win>()
        if (samples.size < 4) return wins
        var i = 0
        while (i < samples.size) {
            val t0 = samples[i].timestampMs
            val from = i
            while (i < samples.size && samples[i].timestampMs - t0 < WIN_MS) i++
            val n = i - from
            if (n >= 4) {
                val next = if (i < samples.size) samples[i].timestampMs
                else samples[i - 1].timestampMs + 1000
                var sum = 0.0
                for (k in from until i) sum += samples[k].bpm
                val avg = sum / n
                var sq = 0.0
                for (k in from until i) {
                    val d = samples[k].bpm - avg
                    sq += d * d
                }
                wins.add(Win(avg, sqrt(sq / n), (next - t0).coerceAtMost(WIN_MS)))
            }
        }
        return wins
    }

    /** Автолёт типа по замерам пульса: [Kind.AERO], [Kind.MIXED] или [Kind.STR]. */
    fun detect(samples: List<HeartRateSample>, profile: UserProfile?): Kind {
        val wins = windows(samples)
        if (wins.size < MIN_WINS) return Kind.AERO
        // линейный тренд средних: плавный дрейф (прогрев, подъём) — не интервалы
        val n = wins.size
        val mx = (n - 1) / 2.0
        val my = wins.sumOf { it.avg } / n
        var num = 0.0
        var den = 0.0
        wins.forEachIndexed { i, w ->
            num += (i - mx) * (w.avg - my)
            den += (i - mx) * (i - mx)
        }
        val beta = if (den > 0) num / den else 0.0
        var sqResid = 0.0
        wins.forEachIndexed { i, w ->
            val r = w.avg - (my + beta * (i - mx))
            sqResid += r * r
        }
        val betweenSd = sqrt(sqResid / n)
        val withinSd = wins.sumOf { it.sd } / n
        // устойчивый пик: p99 — одиночный артефакт не переворачивает тип
        val sorted = samples.map { it.bpm }.sorted()
        val peakIdx = kotlin.math.ceil(sorted.size * 0.99).toInt()
            .coerceIn(0, sorted.size - 1)
        val peak = sorted[peakIdx]
        if (withinSd >= RAGGED_SD) {
            // рваные окна: спринты с пиком >= 90% ЧССmax (HIIT-усилия по
            // определению околомаксимальны) — интервалы; тяжёлые подходы
            // ниже 90% — силовая
            return if (peak >= 0.90 * maxHrOf(profile)) Kind.MIXED else Kind.STR
        }
        if (betweenSd >= BLOCK_SD) return Kind.MIXED
        return Kind.AERO
    }

    /**
     * Калории по типу из замеров (те же формулы, что и в живом счёте).
     * [restThrBpm] — личный порог «покой-нагрузка» (PersonalModel.calib).
     */
    fun calcKcal(
        samples: List<HeartRateSample>,
        type: Kind,
        profile: UserProfile?,
        restThrBpm: Int
    ): Double {
        val p = profile ?: UserProfile()
        val wins = windows(samples)
        if (wins.isEmpty()) {
            // нет окон (короче пары минут) — одна оценка по среднему пульсу
            if (samples.isEmpty()) return 0.0
            val avg = samples.map { it.bpm }.average()
            val totalMin = ((samples.last().timestampMs -
                    samples.first().timestampMs) / 60_000.0).coerceAtLeast(0.0)
            return p.caloriesPerMinute(avg.toInt(), restThrBpm) * totalMin
        }
        val rest = p.restingCaloriesPerMinute()
        var kcal = 0.0
        for (w in wins) {
            val rate = p.caloriesPerMinute(w.avg.toInt(), restThrBpm)
            val mins = w.ms / 60_000.0
            // аэробная и смешанная — полная пульсовая оценка (формула линейна
            // по пульсу: усреднение «пик + отдых» и есть честный интеграл);
            // силовая — 55% надбавки (pressor-ответ)
            kcal += if (type == Kind.STR) {
                (rest + (rate - rest) * STR_FACTOR) * mins
            } else {
                rate * mins
            }
        }
        return kcal
    }

    /** Блоки высокой интенсивности: количество и время выше/ниже порога. */
    data class Blocks(val blocks: Int, val highMs: Long, val lowMs: Long)

    /**
     * Блоки высокой интенсивности: порог между кластерами «работа/отдых» —
     * p10 + 0.55 x (p90 - p10) (перцентили устойчивы к выбросам и работают
     * при любой скважности: и 4/3 минуты, и 30 с/90 с, и 5/1). Блок считается
     * «подходом» (>= 30 с) или «интервалом» (>= 60 с) — параметр [minMs].
     */
    fun blocks(samples: List<HeartRateSample>, minMs: Long): Blocks {
        if (samples.size < 4) return Blocks(0, 0L, 0L)
        val sorted = samples.map { it.bpm }.sorted()
        val p10 = sorted[(sorted.size * 0.10).toInt().coerceIn(0, sorted.size - 1)]
        val p90 = sorted[(sorted.size * 0.90).toInt().coerceIn(0, sorted.size - 1)]
        val thr = p10 + 0.55 * (p90 - p10)
        var blocks = 0
        var highMs = 0L
        var lowMs = 0L
        var i = 0
        while (i < samples.size) {
            val hi = samples[i].bpm > thr
            val t0 = samples[i].timestampMs
            var j = i + 1
            while (j < samples.size && (samples[j].bpm > thr) == hi) j++
            val end = if (j < samples.size) samples[j].timestampMs
            else samples[j - 1].timestampMs + 1000
            val ms = (end - t0).coerceAtLeast(0L)
            if (hi) {
                if (ms >= minMs) {
                    blocks++
                    highMs += ms
                } else lowMs += ms
            } else {
                lowMs += ms
            }
            i = j
        }
        return Blocks(blocks, highMs, lowMs)
    }

    /**
     * Доли времени по зонам пульса (5 зон от 50% ЧССmax, как у диаграммы).
     * [totalMs] — норма (длительность тренировки); 0 — сумма по замерам.
     */
    fun zoneShares(
        samples: List<HeartRateSample>,
        profile: UserProfile?,
        totalMs: Long
    ): DoubleArray {
        val shares = DoubleArray(5)
        if (samples.size < 2) return shares
        val maxHr = maxHrOf(profile)
        val b = intArrayOf(50, 60, 70, 80, 90).map { (maxHr * it + 50) / 100 }
        for (k in 1 until samples.size) {
            val dt = (samples[k].timestampMs - samples[k - 1].timestampMs)
                .coerceAtMost(WIN_MS)
            if (dt <= 0L) continue
            var z = 0
            while (z < 4 && samples[k].bpm >= b[z + 1]) z++
            shares[z] += dt.toDouble()
        }
        val total = if (totalMs > 0) totalMs.toDouble()
        else shares.sum().coerceAtLeast(1.0)
        for (z in 0..4) shares[z] /= total
        return shares
    }

    /**
     * Оценка интенсивности тренировки по 10-балльной шкале (2.14.7):
     * средневзвешенная зона (TRIMP-подход) — время в ЗОНЕ i+1 весит i+1
     * (всё ниже ЗОНЫ 2 попадает в первый бакет, вес 1); шкала = 2 × средний
     * вес → 2..10: целиком ЗОНА 1 — «2 лёгкая», ЗОНА 3 — «6 умеренная»,
     * ЗОНА 5 — «10 максимальная». null — замеров меньше двух (оценивать
     * нечего). Зеркально workoutIntensity10 превью.
     */
    fun intensity10(
        samples: List<HeartRateSample>,
        profile: UserProfile?,
        totalMs: Long
    ): Double? {
        if (samples.size < 2) return null
        val sh = zoneShares(samples, profile, totalMs)
        var w = 0.0
        for (i in 0..4) w += sh[i] * (i + 1)
        return (w * 2).coerceIn(0.0, 10.0)
    }

    /** Словесная оценка интенсивности (0..10): пороги 3/5/7/9 — целиком
     *  ЗОНА 1 (2 балла) — очень лёгкая, ЗОНА 2 (4) — лёгкая, ЗОНА 3 (6) —
     *  умеренная, ЗОНА 4 (8) — высокая, ЗОНА 5 (10) — максимальная.
     *  Зеркально intensityLabel превью. */
    fun intensityLabel(v: Double): String = when {
        v >= 9.0 -> "максимальная"
        v >= 7.0 -> "высокая"
        v >= 5.0 -> "умеренная"
        v >= 3.0 -> "лёгкая"
        else -> "очень лёгкая"
    }

    /**
     * Личный порог «покой-нагрузка» (как в живом мониторинге):
     * PersonalModel.calib().restActThrBpm по текущим данным дней и тестов.
     */
    fun currentRestActThrBpm(context: Context): Int {
        val up = UserPreferences(context)
        val p = up.loadProfile()
        return PersonalModel.compute(
            MonitorStore.get(context).snapshot(),
            ReadinessTestStore(context).getAll(),
            up.loadCalibResetMs(),
            p.sleepFromHour,
            p.sleepToHour
        ).restActThrBpm
    }
}
