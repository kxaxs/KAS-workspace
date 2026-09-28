package com.kas.pulse.data.prefs

import android.content.Context
import com.kas.pulse.data.model.HeartRateSample
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.model.WorkoutTypes
import org.json.JSONArray
import org.json.JSONObject

/**
 * Хранилище истории тренировок (SharedPreferences + JSON).
 * Новые тренировки добавляются в начало списка.
 */
class WorkoutStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(workout: SavedWorkout) {
        val existing = JSONArray(prefs.getString(KEY_WORKOUTS, "[]") ?: "[]")
        val out = JSONArray()
        out.put(toJson(workout))
        for (i in 0 until existing.length()) {
            out.put(existing.get(i))
        }
        prefs.edit().putString(KEY_WORKOUTS, out.toString()).apply()
    }

    fun getAll(): List<SavedWorkout> {
        val arr = JSONArray(prefs.getString(KEY_WORKOUTS, "[]") ?: "[]")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val samplesArr = o.optJSONArray(KEY_SAMPLES)
            val samples = if (samplesArr != null) {
                (0 until samplesArr.length()).mapNotNull { j ->
                    val s = samplesArr.optJSONObject(j) ?: return@mapNotNull null
                    HeartRateSample(timestampMs = s.optLong("t"), bpm = s.optInt("hr"))
                }
            } else {
                emptyList()
            }
            SavedWorkout(
                name = o.optString(KEY_NAME, "Тренировка"),
                startMs = o.optLong(KEY_START),
                endMs = o.optLong(KEY_END),
                durationMs = o.optLong(KEY_DUR),
                minHr = o.optInt(KEY_MIN),
                maxHr = o.optInt(KEY_MAX),
                avgHr = o.optInt(KEY_AVG),
                calories = o.optDouble(KEY_CAL),
                type = WorkoutTypes.Kind.of(o.optString(KEY_TYPE)),
                autoType = WorkoutTypes.Kind.of(o.optString(KEY_AUTO_TYPE)),
                samples = samples,
                // спец-аналитика движения (2.14.0); старые записи — 0/null
                steps = o.optInt(KEY_STEPS),
                cadAvg = if (o.has(KEY_CAD_AVG)) o.optInt(KEY_CAD_AVG) else null
            )
        }
    }

    /** Обновляет запись (по времени начала) — смена типа с пересчётом калорий. */
    fun update(workout: SavedWorkout) {
        val existing = JSONArray(prefs.getString(KEY_WORKOUTS, "[]") ?: "[]")
        val out = JSONArray()
        for (i in 0 until existing.length()) {
            val o = existing.optJSONObject(i) ?: continue
            if (o.optLong(KEY_START) == workout.startMs) out.put(toJson(workout))
            else out.put(o)
        }
        prefs.edit().putString(KEY_WORKOUTS, out.toString()).apply()
    }

    /** Удаляет тренировку по индексу списка (0 — самая свежая). */
    fun removeAt(index: Int) {
        val existing = JSONArray(prefs.getString(KEY_WORKOUTS, "[]") ?: "[]")
        if (index < 0 || index >= existing.length()) return
        val out = JSONArray()
        for (i in 0 until existing.length()) {
            if (i != index) out.put(existing.get(i))
        }
        prefs.edit().putString(KEY_WORKOUTS, out.toString()).apply()
    }

    /** Полная очистка истории. */
    fun clearAll() {
        prefs.edit().remove(KEY_WORKOUTS).apply()
    }

    /** Тренировки для экспорта данных (формат тот же, что и на диске). */
    fun exportWorkouts(): JSONArray {
        val out = JSONArray()
        getAll().forEach { out.put(toJson(it)) }
        return out
    }

    /**
     * Импорт тренировок: добавляются только отсутствующие (совпадение
     * по времени начала). Возвращает число добавленных.
     */
    fun importWorkouts(arr: JSONArray): Int {
        val existing = getAll()
        val known = existing.map { it.startMs }.toHashSet()
        val out = JSONArray()
        var added = 0
        val incoming = mutableListOf<SavedWorkout>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val startMs = o.optLong(KEY_START)
            if (startMs <= 0L || startMs in known) continue
            incoming.add(fromJson(o))
            added++
        }
        (incoming.sortedByDescending { it.startMs } + existing).forEach { out.put(toJson(it)) }
        prefs.edit().putString(KEY_WORKOUTS, out.toString()).apply()
        return added
    }

    private fun fromJson(o: JSONObject): SavedWorkout {
        val samplesArr = o.optJSONArray(KEY_SAMPLES)
        val samples = if (samplesArr != null) {
            (0 until samplesArr.length()).mapNotNull { j ->
                val s = samplesArr.optJSONObject(j) ?: return@mapNotNull null
                HeartRateSample(timestampMs = s.optLong("t"), bpm = s.optInt("hr"))
            }
        } else {
            emptyList()
        }
        return SavedWorkout(
            name = o.optString(KEY_NAME, "Тренировка"),
            startMs = o.optLong(KEY_START),
            endMs = o.optLong(KEY_END),
            durationMs = o.optLong(KEY_DUR),
            minHr = o.optInt(KEY_MIN),
            maxHr = o.optInt(KEY_MAX),
            avgHr = o.optInt(KEY_AVG),
            calories = o.optDouble(KEY_CAL),
            type = WorkoutTypes.Kind.of(o.optString(KEY_TYPE)),
            autoType = WorkoutTypes.Kind.of(o.optString(KEY_AUTO_TYPE)),
            samples = samples,
            steps = o.optInt(KEY_STEPS),
            cadAvg = if (o.has(KEY_CAD_AVG)) o.optInt(KEY_CAD_AVG) else null
        )
    }

    private fun toJson(w: SavedWorkout): JSONObject = JSONObject().apply {
        put(KEY_NAME, w.name)
        put(KEY_START, w.startMs)
        put(KEY_END, w.endMs)
        put(KEY_DUR, w.durationMs)
        put(KEY_MIN, w.minHr)
        put(KEY_MAX, w.maxHr)
        put(KEY_AVG, w.avgHr)
        put(KEY_CAL, w.calories)
        w.type?.let { put(KEY_TYPE, it.key) }
        w.autoType?.let { put(KEY_AUTO_TYPE, it.key) }
        // спец-аналитика движения: шаги/каденс (2.14.0)
        put(KEY_STEPS, w.steps)
        w.cadAvg?.let { put(KEY_CAD_AVG, it) }
        // Диаграмма пульса: компактно — только время и уд/мин
        put(KEY_SAMPLES, JSONArray().apply {
            w.samples.forEach { s ->
                put(JSONObject().put("t", s.timestampMs).put("hr", s.bpm))
            }
        })
    }

    companion object {
        private const val PREFS_NAME = "kas_pulse_workouts"
        private const val KEY_WORKOUTS = "workouts"
        private const val KEY_NAME = "name"
        private const val KEY_START = "start"
        private const val KEY_END = "end"
        private const val KEY_DUR = "dur"
        private const val KEY_MIN = "min"
        private const val KEY_MAX = "max"
        private const val KEY_AVG = "avg"
        private const val KEY_CAL = "cal"
        private const val KEY_TYPE = "type"
        private const val KEY_AUTO_TYPE = "autoType"
        private const val KEY_SAMPLES = "samples"
        private const val KEY_STEPS = "steps"
        private const val KEY_CAD_AVG = "cadAvg"
    }
}
