package com.kas.pulse.data.prefs

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * История тестов готовности (SharedPreferences + JSON).
 * Новые записи добавляются в начало списка, хранятся последние 30.
 * Запись: время, протокол, скор/статус и ключевые метрики
 * (ЧСС покоя, RMSSD, SDNN, pNN50, ΔHR ортостазы, % артефактов).
 */
class ReadinessTestStore(context: Context) {

    /** Одна запись истории. */
    data class Record(
        val ts: Long,               // время завершения теста
        val proto: String,          // "ortho" | "rest" | "breath"
        val score: Int?,            // null — нет базы для сравнения
        val status: String,
        val hrBpm: Int,
        val rmssdMs: Int,
        val sdnnMs: Int,
        val pnn50Pct: Int,
        val deltaBpm: Int?,         // только ортостатическая проба
        /** Дыхательный тест: отношение E:I (вдох/выдох). */
        val ei: Double? = null,
        /** Дыхательный тест: размах дыхательной аритмии, уд/мин. */
        val eiDeltaBpm: Int? = null,
        /** CoV ритма = SDNN/RR (скрининг регулярности; только покой/ортостаза). */
        val cov: Double? = null,
        val artPct: Int
    )

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Добавить запись в начало; список урезается до KEEP последних. */
    fun add(rec: Record) {
        val existing = read()
        val out = JSONArray()
        out.put(toJson(rec))
        for (i in 0 until existing.length()) out.put(existing.get(i))
        while (out.length() > KEEP) out.remove(out.length() - 1)
        prefs.edit().putString(KEY_TESTS, out.toString()).apply()
    }

    fun getAll(): List<Record> {
        val arr = read()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Record(
                ts = o.optLong("ts"),
                proto = o.optString("proto", "rest"),
                score = o.optIntOrNull("score"),
                status = o.optString("status", "—"),
                hrBpm = o.optInt("hr"),
                rmssdMs = o.optInt("rmssd"),
                sdnnMs = o.optInt("sdnn"),
                pnn50Pct = o.optInt("pnn50"),
                deltaBpm = o.optIntOrNull("dHr"),
                ei = o.optDoubleOrNull("ei"),
                eiDeltaBpm = o.optIntOrNull("eiDelta"),
                cov = o.optDoubleOrNull("cov"),
                artPct = o.optInt("artPct")
            )
        }
    }

    /** Удаляет запись по индексу списка (0 — самая свежая). */
    fun removeAt(index: Int) {
        val existing = read()
        if (index < 0 || index >= existing.length()) return
        val out = JSONArray()
        for (i in 0 until existing.length()) {
            if (i != index) out.put(existing.get(i))
        }
        prefs.edit().putString(KEY_TESTS, out.toString()).apply()
    }

    private fun read(): JSONArray =
        JSONArray(prefs.getString(KEY_TESTS, "[]") ?: "[]")

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun JSONObject.optDoubleOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key) else null

    private fun toJson(r: Record): JSONObject = JSONObject().apply {
        put("ts", r.ts)
        put("proto", r.proto)
        put("score", r.score ?: JSONObject.NULL)
        put("status", r.status)
        put("hr", r.hrBpm)
        put("rmssd", r.rmssdMs)
        put("sdnn", r.sdnnMs)
        put("pnn50", r.pnn50Pct)
        put("dHr", r.deltaBpm ?: JSONObject.NULL)
        put("ei", r.ei ?: JSONObject.NULL)
        put("eiDelta", r.eiDeltaBpm ?: JSONObject.NULL)
        put("cov", r.cov ?: JSONObject.NULL)
        put("artPct", r.artPct)
    }

    companion object {
        private const val PREFS_NAME = "kas_pulse_readiness_tests"
        private const val KEY_TESTS = "tests"
        private const val KEEP = 30
    }
}
