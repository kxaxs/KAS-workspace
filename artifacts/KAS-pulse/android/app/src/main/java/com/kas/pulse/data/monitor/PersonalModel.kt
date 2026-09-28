package com.kas.pulse.data.monitor

import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.prefs.ReadinessTestStore
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Персональная калибровка: личные пороги из истории вместо популяционных,
 * когда данных хватает. Чистая функция над записями мониторинга и историей
 * тестов готовности — зеркальна computeCalib превью (preview.html):
 *
 *   пульс покоя — медиана минимумов 5-мин средних (≥2 дней из ≤7 последних,
 *     сегодня не считается — он неполный); из него порог «покой↔нагрузка»
 *     = покой + 35 (80–100), иначе популяционный 90;
 *
 *   отступ порога сна — медиана (средний пульс сна − ночной минимум) + 4,
 *     кламп 6–13, при ≥3 ночах; «улики»: сжатые дни хранят их в summary,
 *     свежие (с точками) считаются на лету через WellnessAnalyzer.sleepEvidence;
 *
 *   норма ортостазы ΔHR — μ ± σ (ширина ≥6, клампы 8..30) по ≥5 пробам
 *     с артефактами ≤ 20%.
 *
 * «Сброс» (resetMs): учитываются только данные после отметки — калибровка
 * копится заново. Деградация: не хватает данных — популяционные значения,
 * поведение неотличимо от версии без калибровки.
 */
object PersonalModel {

    data class Calib(
        /** Дней с оценкой пульса покоя (после сброса, учитываются ≤7). */
        val daysUsed: Int,
        /** Ночей с «уликами» для отступа порога сна (после сброса, ≤7). */
        val nightsUsed: Int,
        /** Личный пульс покоя, уд/мин; null — данных меньше 2 дней. */
        val restHrBpm: Int?,
        /** Отступ порога сна: личный (6–13) или популяционный 8. */
        val sleepMarginBpm: Int,
        /** Порог «покой↔нагрузка» для калорий: личный (80–100) или 90. */
        val restActThrBpm: Int,
        /** Личная нижняя граница нормы ортостазы ΔHR; null — проб меньше 5. */
        val orthoLo: Int?,
        /** Личная верхняя граница нормы ортостазы ΔHR. */
        val orthoHi: Int?,
        /** Число пригодных ортопроб (после сброса). */
        val orthoCount: Int
    )

    fun compute(
        records: List<MonitorStore.DayRecord>,
        tests: List<ReadinessTestStore.Record>,
        resetMs: Long,
        nightFrom: Int = UserProfile.DEFAULT_SLEEP_FROM,
        nightTo: Int = UserProfile.DEFAULT_SLEEP_TO
    ): Calib {
        val today = dayStart(System.currentTimeMillis())
        val resetDay = if (resetMs > 0L) dayStart(resetMs) else Long.MIN_VALUE

        val min5s = mutableListOf<Int>()
        val margins = mutableListOf<Int>()
        records.forEach { d ->
            val dm = dayStartOfKey(d.date)
            if (dm < resetDay || dm == today) return@forEach
            val m5 = d.summary?.min5 ?: WellnessAnalyzer.rollingMinAvg(d.times, d.bpms)
            if (m5 != null) min5s.add(m5)
            val ev: Pair<Int, Int>? = d.summary?.let {
                if (it.slpAvg != null && it.rhrN != null) it.slpAvg to it.rhrN else null
            } ?: WellnessAnalyzer.sleepEvidence(
                d.times, d.bpms, d.motTimes, d.motLevels, d.rrTimes, d.rmssds,
                nightFrom = nightFrom, nightTo = nightTo,
                sdnns = d.sdnns
            )
            if (ev != null) margins.add(ev.first - ev.second)
        }

        val recent = min5s.takeLast(7)
        var restHr: Int? = null
        var restActThr = UserProfile.HR_REST_THRESHOLD
        if (recent.size >= 2) {
            restHr = medianOf(recent)
            restActThr = (restHr + 35).coerceIn(80, 100)
        }

        val m7 = margins.takeLast(7)
        var sleepMargin = 8
        if (m7.size >= 3) {
            sleepMargin = (medianOf(m7) + 4).coerceIn(6, 13)
        }

        // личная норма ортостазы: ΔHR пригодных проб после сброса
        val vals = tests.mapNotNull { t ->
            if (t.proto == "ortho" && t.deltaBpm != null &&
                t.artPct <= 20 && (resetMs <= 0L || t.ts > resetMs)
            ) t.deltaBpm else null
        }
        var orthoLo: Int? = null
        var orthoHi: Int? = null
        if (vals.size >= 5) {
            val mean = vals.average()
            val sd = Math.sqrt(vals.map { (it - mean) * (it - mean) }.average())
            val lo = (mean - sd).roundToInt().coerceIn(8, 24)
            val hi = (mean + sd).roundToInt().coerceIn(lo + 6, 30)
            orthoLo = lo
            orthoHi = hi
        }

        return Calib(
            daysUsed = recent.size,
            nightsUsed = m7.size,
            restHrBpm = restHr,
            sleepMarginBpm = sleepMargin,
            restActThrBpm = restActThr,
            orthoLo = orthoLo,
            orthoHi = orthoHi,
            orthoCount = vals.size
        )
    }

    /** Медиана целых (для чётного числа — среднее двух средних, округлённое). */
    private fun medianOf(v: List<Int>): Int {
        val s = v.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2] + 1) / 2
    }

    private fun dayStart(ts: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dayStartOfKey(key: String): Long {
        val p = key.split("-")
        if (p.size != 3) return 0L
        val cal = Calendar.getInstance().apply {
            set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }
}
