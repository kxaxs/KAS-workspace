package com.kas.pulse.data.prefs

import android.content.Context
import com.kas.pulse.data.model.HeartRateSample
import com.kas.pulse.data.model.WorkoutSession
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Автосохранение незавершённой тренировки (SharedPreferences + JSON).
 * Снимок пишется периодически, пока тренировка идёт, — страховка от
 * внезапного завершения приложения, перезагрузки или зависания телефона.
 * Один слот: текущая незавершённая тренировка. При штатной остановке
 * (сохранение в историю или отказ) слот очищается.
 */
class AutosaveStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Данные для восстановления незавершённой тренировки. */
    data class Restored(
        val startMs: Long,
        val pausedTotalMs: Long,
        val wasPaused: Boolean,
        val totalCalories: Double,
        val avgHeartRate: Double,
        val maxHeartRate: Int,
        val minHeartRate: Int,
        val sampleCount: Int,
        val samples: List<HeartRateSample>,
        val zoneTimesMs: LongArray,
        val activeDurationMs: Long,
        val lastKnownMs: Long,
        /** EMA пульса алгоритма калорий (до 2.15.0; формат сохранён, не используется). */
        val calEmaHr: Double = 0.0,
        /** EMA нестабильности пульса (до 2.15.0; формат сохранён, не используется). */
        val calEmaInstability: Double = 0.0,
        // ── Спец-аналитика движения (2.14.0): продолжается после сбоя ─────────
        val steps: Int = 0,
        val stepAcc: Double = 0.0,
        val cadSum: Int = 0,
        val cadCount: Int = 0,
        val presetType: com.kas.pulse.data.model.WorkoutTypes.Kind? = null
    )

    /**
     * Снимок живой тренировки. Образцы прореживаются до [MAX_SAMPLES]
     * (агрегаты, калории и паузы сохраняются точно), последняя точка —
     * всегда, чтобы кривая не обрывалась.
     */
    fun save(
        session: WorkoutSession,
        zoneTimesMs: LongArray,
        calEmaHr: Double = 0.0,
        calEmaInstability: Double = 0.0
    ) {
        val samples = session.samplesSnapshot()
        val stride = if (samples.size > MAX_SAMPLES) {
            ceil(samples.size / MAX_SAMPLES.toDouble()).toInt()
        } else 1
        val compact = JSONArray()
        for (i in samples.indices step stride) {
            compact.put(sampleJson(samples[i]))
        }
        if (stride > 1) {
            samples.lastOrNull()?.let { compact.put(sampleJson(it)) }
        }
        val o = JSONObject().apply {
            put(KEY_START, session.startTimeMs)
            put(KEY_PAUSE_TOTAL, session.pausedTotalMs)
            put(KEY_PAUSE_START, session.pauseStartedAtMs)
            put(KEY_CAL, session.totalCalories)
            put(KEY_AVG, session.avgHeartRate)
            put(KEY_MAX, session.maxHeartRate)
            put(KEY_MIN, session.minHeartRate)
            put(KEY_COUNT, session.sampleCount)
            put(KEY_ACTIVE, session.durationMs)
            put(KEY_SAVED_AT, System.currentTimeMillis())
            put(KEY_ZONES, JSONArray().apply { zoneTimesMs.forEach { put(it) } })
            put(KEY_SAMPLES, compact)
            put(KEY_CAL_EMA, calEmaHr)
            put(KEY_CAL_INST, calEmaInstability)
            // спец-аналитика движения (2.14.0): шаги и каденс
            put(KEY_STEPS, session.steps)
            put(KEY_STEP_ACC, session.stepAcc)
            put(KEY_CAD_SUM, session.cadSum)
            put(KEY_CAD_COUNT, session.cadCount)
            session.presetType?.let { put(KEY_PRESET, it.key) }
        }
        prefs.edit().putString(KEY_SESSION, o.toString()).apply()
    }

    /** Незавершённая тренировка или null, если слот пуст/повреждён. */
    fun load(): Restored? {
        val raw = prefs.getString(KEY_SESSION, null) ?: return null
        val o = try {
            JSONObject(raw)
        } catch (_: org.json.JSONException) {
            return null
        }
        val startMs = o.optLong(KEY_START)
        if (startMs <= 0L) return null

        val samplesArr = o.optJSONArray(KEY_SAMPLES)
        val samples = if (samplesArr != null) {
            (0 until samplesArr.length()).mapNotNull { j ->
                val s = samplesArr.optJSONObject(j) ?: return@mapNotNull null
                HeartRateSample(timestampMs = s.optLong("t"), bpm = s.optInt("hr"))
            }
        } else {
            emptyList()
        }
        val zonesArr = o.optJSONArray(KEY_ZONES)
        val zones = LongArray(5)
        if (zonesArr != null) {
            for (i in 0 until min(5, zonesArr.length())) zones[i] = zonesArr.optLong(i)
        }
        val savedAt = o.optLong(KEY_SAVED_AT)
        return Restored(
            startMs = startMs,
            pausedTotalMs = o.optLong(KEY_PAUSE_TOTAL),
            wasPaused = o.optLong(KEY_PAUSE_START) > 0L,
            totalCalories = o.optDouble(KEY_CAL),
            avgHeartRate = o.optDouble(KEY_AVG),
            maxHeartRate = o.optInt(KEY_MAX),
            minHeartRate = o.optInt(KEY_MIN),
            sampleCount = o.optInt(KEY_COUNT),
            samples = samples,
            zoneTimesMs = zones,
            activeDurationMs = o.optLong(KEY_ACTIVE),
            lastKnownMs = max(savedAt, samples.lastOrNull()?.timestampMs ?: 0L),
            calEmaHr = o.optDouble(KEY_CAL_EMA, 0.0),
            calEmaInstability = o.optDouble(KEY_CAL_INST, 0.0),
            steps = o.optInt(KEY_STEPS),
            stepAcc = o.optDouble(KEY_STEP_ACC),
            cadSum = o.optInt(KEY_CAD_SUM),
            cadCount = o.optInt(KEY_CAD_COUNT),
            presetType = com.kas.pulse.data.model.WorkoutTypes.Kind.of(o.optString(KEY_PRESET))
        )
    }

    fun clear() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    private fun sampleJson(s: HeartRateSample) =
        JSONObject().put("t", s.timestampMs).put("hr", s.bpm)

    companion object {
        private const val PREFS_NAME = "kas_pulse_autosave"
        private const val KEY_SESSION = "session"
        private const val KEY_START = "start"
        private const val KEY_PAUSE_TOTAL = "pt"
        private const val KEY_PAUSE_START = "ps"
        private const val KEY_CAL = "cal"
        private const val KEY_AVG = "avg"
        private const val KEY_MAX = "max"
        private const val KEY_MIN = "min"
        private const val KEY_COUNT = "cnt"
        private const val KEY_ACTIVE = "act"
        private const val KEY_SAVED_AT = "ts"
        private const val KEY_ZONES = "zones"
        private const val KEY_SAMPLES = "samples"
        private const val KEY_CAL_EMA = "cema"
        private const val KEY_CAL_INST = "cinst"
        private const val KEY_STEPS = "steps"
        private const val KEY_STEP_ACC = "stacc"
        private const val KEY_CAD_SUM = "cads"
        private const val KEY_CAD_COUNT = "cadn"
        private const val KEY_PRESET = "preset"
        private const val MAX_SAMPLES = 2400   // верхний граница снимка (~1 Гц × 40 мин)
    }
}
