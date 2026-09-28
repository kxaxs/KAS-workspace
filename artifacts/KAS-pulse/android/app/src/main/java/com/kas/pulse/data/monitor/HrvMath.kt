package com.kas.pulse.data.monitor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Математика теста готовности: фильтрация артефактов RR-интервалов,
 * метрики ВСР (ЧСС, RMSSD, SDNN, pNN50), ортостатическая реакция,
 * базлайн за 7 дней и скор готовности 0–100.
 *
 * Чистые функции без состояния — зеркальный порт JS-версии из
 * preview.html (там же hrvSelfTest — демо на примере входных данных:
 * 100 интервалов RR = 1000 + 20·sin(i/3) с подсаженными артефактами).
 */
object HrvMath {

    /** Результат фильтрации: очищенный ряд + статистика артефактов. */
    data class RrQuality(val clean: List<Double>, val artifacts: Int, val total: Int) {
        /** Доля артефактов, % — для оценки качества записи. */
        val artifactPct: Int get() = if (total > 0) artifacts * 100 / total else 0
    }

    /**
     * Фильтрация артефактов RR:
     *  (1) физиологическое окно 300–2000 мс (ЧСС 30–200);
     *  (2) локальный медианный фильтр окном 5: интервал, отклоняющийся
     *      от медианы соседей более чем на 20%, — артефакт (экстрасистола,
     *      срыв чтения): заменяется медианой соседей (интерполяция).
     */
    fun cleanRr(rrs: List<Double>): RrQuality {
        val p = rrs.filter { it in 300.0..2000.0 }
        val out = ArrayList<Double>(p.size)
        var art = 0
        for (i in p.indices) {
            val win = ArrayList<Double>(4)
            for (j in max(0, i - 2)..min(p.size - 1, i + 2)) {
                if (j != i) win.add(p[j])
            }
            win.sort()
            val med = if (win.isEmpty()) p[i] else win[win.size / 2]
            if (abs(p[i] - med) > 0.20 * med) {
                art++
                out.add(med)
            } else {
                out.add(p[i])
            }
        }
        return RrQuality(out, art, rrs.size)
    }

    /** Метрики по очищенному ряду (нужно ≥ 12 интервалов). */
    data class HrvMetrics(
        val n: Int,
        val meanRrMs: Double,
        val hrBpm: Double,        // 60000 / meanRR
        val sdnnMs: Double,       // sqrt(Σ(RRᵢ−meanRR)²/(n−1)) — весь разброс
        val rmssdMs: Double,      // sqrt(Σ(RRᵢ₊₁−RRᵢ)²/(n−1)) — парасимпатика
        val pnn50Pct: Double      // 100·|{|ΔRR| > 50 мс}|/(n−1)
    )

    fun metrics(rrs: List<Double>): HrvMetrics? {
        val n = rrs.size
        if (n < 12) return null
        var sum = 0.0
        for (x in rrs) sum += x
        val meanRr = sum / n
        var sq = 0.0
        var dsq = 0.0
        var d50 = 0
        for (i in 0 until n) {
            sq += (rrs[i] - meanRr) * (rrs[i] - meanRr)
            if (i > 0) {
                val d = rrs[i] - rrs[i - 1]
                dsq += d * d
                if (abs(d) > 50) d50++
            }
        }
        return HrvMetrics(
            n, meanRr, 60000.0 / meanRr,
            sqrt(sq / (n - 1)), sqrt(dsq / (n - 1)),
            d50.toDouble() / (n - 1) * 100.0
        )
    }

    /** Средний ЧСС за окно времени [a, b] по парам (t, rr): 60000/meanRR. */
    fun hrInWindow(pairs: List<Pair<Long, Double>>, a: Long, b: Long): Double? {
        var n = 0
        var sum = 0.0
        for (pr in pairs) {
            if (pr.first < a) continue
            if (pr.first > b) break
            sum += pr.second
            n++
        }
        return if (n >= 6) 60000.0 / (sum / n) else null
    }

    /**
     * Ортостатическая реакция:
     *   покой = средний ЧСС последних 30 с фазы лёжа;
     *   пик   = максимум 10-с средних первых 45 с стоя (шаг 5 с);
     *   стаб  = средний ЧСС последних 30 с фазы стоя;
     *   ΔHR   = пик − покой (нормальная реакция 12–22 уд/мин).
     */
    data class OrthoStats(
        val hrRest: Double?,
        val hrPeak: Double?,
        val hrStab: Double?,
        val deltaBpm: Double?
    )

    fun orthoStats(rest: List<Pair<Long, Double>>, stand: List<Pair<Long, Double>>): OrthoStats {
        val restEnd = if (rest.isNotEmpty()) rest.last().first else 0L
        val standStart = if (stand.isNotEmpty()) stand.first().first else 0L
        val standEnd = if (stand.isNotEmpty()) stand.last().first else 0L
        val hrRest = hrInWindow(rest, restEnd - 30_000L, restEnd)
        var hrPeak = Double.NaN
        val peakEnd = min(standStart + 45_000L, standEnd)
        var t = standStart + 10_000L
        while (t <= peakEnd) {
            val hr = hrInWindow(stand, t - 10_000L, t)
            if (hr != null && (hrPeak.isNaN() || hr > hrPeak)) hrPeak = hr
            t += 5_000L
        }
        val hrStab = hrInWindow(stand, standEnd - 30_000L, standEnd)
        val peakOut = if (hrPeak.isNaN()) null else hrPeak
        val delta = if (peakOut != null && hrRest != null) peakOut - hrRest else null
        return OrthoStats(hrRest, peakOut, hrStab, delta)
    }

    /** Минимум 5-минутных средних ЧСС за день по точкам (t, bpm) — покой дня. */
    fun minAvg5(bps: List<Pair<Long, Int>>): Double? {
        if (bps.size < 3) return null
        var best = Double.MAX_VALUE
        var i = 0
        for (j in bps.indices) {
            while (bps[j].first - bps[i].first > 300_000L) i++
            if (j > i) {
                var s = 0.0
                for (k in i..j) s += bps[k].second
                best = min(best, s / (j - i + 1))
            }
        }
        return if (best == Double.MAX_VALUE) null else best
    }

    /** Дневная статистика для базлайна. */
    data class DayStats(val rmssdMean: Double?, val restHr: Double?)

    /**
     * Базовый уровень за последние дни (сегодня не считаем — он неполный):
     *   RMSSD — среднее по дневным средним RMSSD мониторинга;
     *   покой — среднее по минимумам 5-минутных средних ЧСС дня.
     */
    data class Baseline(val days: Int, val rmssdMs: Double?, val restHrBpm: Double?)

    fun baseline(days: List<DayStats>): Baseline {
        var rmSum = 0.0
        var rmN = 0
        var hrSum = 0.0
        var hrN = 0
        for (d in days) {
            d.rmssdMean?.let {
                rmSum += it
                rmN++
            }
            d.restHr?.let {
                hrSum += it
                hrN++
            }
        }
        return Baseline(
            min(rmN, hrN),
            if (rmN > 0) rmSum / rmN else null,
            if (hrN > 0) hrSum / hrN else null
        )
    }

    /** Компонент скора: подпись, вес, вклад 0–100, примечание. */
    data class Part(
        val key: String,
        val label: String,
        val weight: Int,
        val score: Int,
        val note: String
    )

    /** Итог: скор 0–100, статус, цвет, иконка и компоненты. */
    data class Readiness(
        val score: Int,
        val status: String,
        val color: Int,
        val icon: String,
        val parts: List<Part>
    )

    data class ScoreInput(
        val ortho: Boolean,
        val rmssd: Double?,
        val baseRmssd: Double?,
        val hrRest: Double?,
        val baseHr: Double?,
        val dHr: Double?,
        /** Личная норма ортостазы из калибровки; null — популяционная 12–22. */
        val orthoNormLo: Int? = null,
        val orthoNormHi: Int? = null
    )

    /**
     * Скор готовности 0–100 — взвешенная сумма компонентов:
     *   RMSSD vs база (вес 40): r = RMSSD/базы; r≥1.15→100, r=0.85→50, r≤0.55→0;
     *   пульс покоя vs база (вес 30): +2 уд/мин над базой → 100, далее −6 за удар;
     *   ΔHR ортостазы (вес 30, только проба): в коридоре нормы → 100, −7 за удар
     *     отклонения (вялый или чрезмерный отклик — признак усталости);
     *     коридор — личный из калибровки (orthoNormLo/Hi) или 12–22.
     * Нет базы — сравнительные части пропускаются, вес распределяется
     * по остатку; пусто совсем → null (сравнивать не с чем).
     */
    fun readiness(input: ScoreInput): Readiness? {
        val parts = ArrayList<Part>()
        val rmssd = input.rmssd
        val baseRmssd = input.baseRmssd
        if (rmssd != null && baseRmssd != null && baseRmssd > 0) {
            val r = rmssd / baseRmssd
            val s = (50 + (r - 0.85) / 0.30 * 50).coerceIn(0.0, 100.0).roundToInt()
            parts.add(
                Part("hrv", "📊 RMSSD vs база", 40, s,
                    "${rmssd.roundToInt()} мс · база ${baseRmssd.roundToInt()} мс " +
                        "(${if (r >= 1) "+" else ""}${((r - 1) * 100).roundToInt()}%)")
            )
        }
        val hrRest = input.hrRest
        val baseHr = input.baseHr
        if (hrRest != null && baseHr != null && baseHr > 0) {
            val d = hrRest - baseHr
            val s = (100 - max(0.0, d + 2) * 6).coerceIn(0.0, 100.0).roundToInt()
            parts.add(
                Part("hr", "🫀 Пульс покоя vs база", 30, s,
                    "${hrRest.roundToInt()} · база ${baseHr.roundToInt()} " +
                        "(${if (d >= 0) "+" else ""}${d.roundToInt()} уд/мин)")
            )
        }
        val dHr = input.dHr
        if (input.ortho && dHr != null) {
            val lo = input.orthoNormLo ?: 12
            val hi = input.orthoNormHi ?: 22
            val out = when {
                dHr < lo -> lo - dHr
                dHr > hi -> dHr - hi
                else -> 0.0
            }
            val s = (100 - out * 7).coerceIn(0.0, 100.0).roundToInt()
            parts.add(
                Part("ortho", "⬆ Реакция на вставание", 30, s,
                    "${if (dHr >= 0) "+" else ""}${dHr.roundToInt()} уд/мин · норма $lo–$hi" +
                        (if (input.orthoNormLo != null) " (личная)" else ""))
            )
        }
        if (parts.isEmpty()) return null
        val wsum = parts.sumOf { it.weight }
        val score = (parts.sumOf { it.score * it.weight }.toDouble() / wsum).roundToInt()
        val (status, color, icon) = when {
            score >= 80 -> Triple("Готов к максимуму", 0xFF43D17C.toInt(), "🟢")
            score >= 65 -> Triple("Хорошая готовность", 0xFF43D17C.toInt(), "🟢")
            score >= 50 -> Triple("Умеренная нагрузка", 0xFFFFCA28.toInt(), "🟡")
            score >= 35 -> Triple("Снизить нагрузку", 0xFFFFB300.toInt(), "🟠")
            else -> Triple("Нужен отдых и восстановление", 0xFFFF5252.toInt(), "🔴")
        }
        return Readiness(score, status, color, icon, parts)
    }
}
