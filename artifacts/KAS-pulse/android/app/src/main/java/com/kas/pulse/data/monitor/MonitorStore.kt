package com.kas.pulse.data.monitor

import android.content.Context
import android.content.SharedPreferences
import com.kas.pulse.data.prefs.UserPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Суточные записи постоянного мониторинга: пульс каждые 10 с и RMSSD (HRV,
 * по RR-интервалам) каждые 30 с, пока датчик подключён. Точки пишет HeartRateHub
 * из колбека GATT. Хранится 14 дней: последние 4 — с точками (навигация по
 * дням и ночные диаграммы), старше — сжатые summary, базы для сравнения.
 * Пишется в SharedPreferences JSON, из памяти — по flush(); сброс идёт
 * в фоновом потоке (2.14.4) — JSON суток крупный (до 4 дней точек),
 * главный поток не блокируется (ANR-риск).
 */
class MonitorStore private constructor(context: Context) {

    /** Для окна сна из профиля при сжатии дней (см. compact). */
    private val appContext: Context = context.applicationContext

    companion object {
        private const val PREFS_NAME = "kas_monitor"
        private const val KEY_DAYS = "days"
        private const val POINT_STEP_MS = 10_000L    // шаг записи пульса
        private const val RR_STEP_MS = 30_000L       // шаг записи RMSSD
        private const val KEEP_DAYS = 14             // сколько дней хранить
        private const val KEEP_POINT_DAYS = 4        // последних дней с точками (навигация)

        @Volatile
        private var instance: MonitorStore? = null

        fun get(context: Context): MonitorStore =
            instance ?: synchronized(this) {
                instance ?: MonitorStore(context.applicationContext).also { instance = it }
            }
    }

    /**
     * Сжатая сводка дня: минимум 5-мин средних, средний ночной HRV и
     * «улика» ночи (средний пульс сна slpAvg и ночной минимум rhrN) для
     * персонального отступа порога сна.
     */
    data class Summary(val min5: Int?, val hrv: Int?, val slpAvg: Int? = null, val rhrN: Int? = null)

    class DayRecord(val date: String) {
        val times = mutableListOf<Long>()
        val bpms = mutableListOf<Int>()
        val rrTimes = mutableListOf<Long>()
        val rmssds = mutableListOf<Int>()
        /** SDNN параллельно rmssds (-1 = данных нет, старые записи). */
        val sdnns = mutableListOf<Int>()
        val motTimes = mutableListOf<Long>()
        val motLevels = mutableListOf<Int>()
        /** Источник сэмплов движения: 'c' — датчик на теле, 'd' — телефон (2.15.0). */
        val motSources = mutableListOf<Char>()
        /** Каденс (шаги/мин) с активного источника каскада движения. */
        val cadTimes = mutableListOf<Long>()
        val cadLevels = mutableListOf<Int>()
        var summary: Summary? = null
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val days = mutableListOf<DayRecord>()

    /** Фоновый поток записи на диск: сериализация суток крупная, на главном
     *  потоке — подтормаживания вплоть до ANR (2.14.4). */
    private val flushExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kas-monitor-flush").apply { priority = Thread.MIN_PRIORITY }
    }

    init {
        load()
    }

    private fun dayKey(ts: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        return String.format(
            Locale.US, "%04d-%02d-%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun today(): DayRecord {
        val key = dayKey(System.currentTimeMillis())
        var rec = days.lastOrNull { it.date == key }
        if (rec == null) {
            rec = DayRecord(key)
            days.add(rec)
            days.sortBy { it.date }
        }
        return rec
    }

    /** Точка пульса — не чаще, чем раз в 10 с. Поток: колбек GATT. */
    @Synchronized
    fun addPoint(bpm: Int, now: Long = System.currentTimeMillis()): Boolean {
        val rec = today()
        val last = rec.times.lastOrNull() ?: 0L
        if (now - last < POINT_STEP_MS) return false
        rec.times.add(now)
        rec.bpms.add(bpm)
        return true
    }

    /**
     * RMSSD + SDNN (мс) — не чаще, чем раз в 30 с. Поток: колбек GATT.
     * sdnn < 0 (нет данных) — записывается как -1 (совместимость формата).
     */
    @Synchronized
    fun addRmssd(rmssd: Int, sdnn: Int = -1, now: Long = System.currentTimeMillis()): Boolean {
        val rec = today()
        val last = rec.rrTimes.lastOrNull() ?: 0L
        if (now - last < RR_STEP_MS) return false
        rec.rrTimes.add(now)
        rec.rmssds.add(rmssd)
        rec.sdnns.add(sdnn)
        return true
    }

    /**
     * Уровень движения (0–100) — не чаще, чем раз в 10 с. Поток: сенсор.
     * src — источник сэмпла (2.15.0): 'c' — датчик на теле (нагрудник
     * RSCS/IMU), 'd' — телефон (может лежать отдельно).
     */
    @Synchronized
    fun addMotion(level: Int, src: Char = 'd', now: Long = System.currentTimeMillis()): Boolean {
        val rec = today()
        val last = rec.motTimes.lastOrNull() ?: 0L
        if (now - last < POINT_STEP_MS) return false
        rec.motTimes.add(now)
        rec.motLevels.add(level)
        rec.motSources.add(src)
        return true
    }

    /**
     * Каденс (шаги/мин) с активного источника каскада — не чаще, чем раз
     * в 10 с, рядом с mot. Поток: тикер MonitorService (главный).
     */
    @Synchronized
    fun addCadence(spm: Int, now: Long = System.currentTimeMillis()): Boolean {
        val rec = today()
        val last = rec.cadTimes.lastOrNull() ?: 0L
        if (now - last < POINT_STEP_MS) return false
        rec.cadTimes.add(now)
        rec.cadLevels.add(spm)
        return true
    }

    /** Снимок дней для анализа (глубокая копия — анализ вне блокировки). */
    @Synchronized
    fun snapshot(): List<DayRecord> = days.map { rec ->
        DayRecord(rec.date).apply {
            times.addAll(rec.times)
            bpms.addAll(rec.bpms)
            rrTimes.addAll(rec.rrTimes)
            rmssds.addAll(rec.rmssds)
            sdnns.addAll(rec.sdnns)
            motTimes.addAll(rec.motTimes)
            motLevels.addAll(rec.motLevels)
            motSources.addAll(rec.motSources)
            cadTimes.addAll(rec.cadTimes)
            cadLevels.addAll(rec.cadLevels)
            summary = rec.summary
        }
    }

    /**
     * Запись на диск (+ сжатие дней старше последних 4 в summary).
     * Тяжёлая часть — в фоновом потоке (2.14.4): под блокировкой только
     * сжатие и глубокий снимок дней, сборка JSON и запись — вне блокировки,
     * GATT-поток не простаивает. Несколько вызовов подряд безопасны:
     * каждый снимок свежее предыдущего, последняя запись побеждает.
     */
    fun flush() {
        flushExecutor.execute {
            val copy = synchronized(this) {
                compact()
                snapshot()
            }
            val arr = JSONArray()
            copy.forEach { arr.put(dayToJson(it)) }
            prefs.edit().putString(KEY_DAYS, arr.toString()).apply()
        }
    }

    /** Дни для экспорта данных (формат тот же, что и на диске). */
    @Synchronized
    fun exportDays(): JSONArray {
        val arr = JSONArray()
        days.forEach { arr.put(dayToJson(it)) }
        return arr
    }

    /**
     * Импорт дней из JSON: объединение по дате (файл заменяет запись дня).
     * Без сжатия — восстановленная история остаётся с точками, пока
     * мониторинг не начнёт копить новые дни.
     * Возвращает число импортированных дней.
     */
    @Synchronized
    fun importDays(arr: JSONArray): Int {
        var count = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("date")
            if (key.length != 10) continue
            val rec = DayRecord(key)
            if (o.has("min5") || o.has("hrv") || o.has("slpAvg") || o.has("rhrN")) {
                rec.summary = Summary(
                    if (o.isNull("min5")) null else o.optInt("min5"),
                    if (o.isNull("hrv")) null else o.optInt("hrv"),
                    if (o.isNull("slpAvg")) null else o.optInt("slpAvg"),
                    if (o.isNull("rhrN")) null else o.optInt("rhrN")
                )
            }
            val pts = o.optJSONArray("points")
            if (pts != null) for (j in 0 until pts.length()) {
                val p = pts.optJSONArray(j) ?: continue
                if (p.length() >= 2) {
                    rec.times.add(p.optLong(0))
                    rec.bpms.add(p.optInt(1))
                }
            }
            val rr = o.optJSONArray("rr")
            if (rr != null) for (j in 0 until rr.length()) {
                val p = rr.optJSONArray(j) ?: continue
                if (p.length() >= 2) {
                    rec.rrTimes.add(p.optLong(0))
                    rec.rmssds.add(p.optInt(1))
                    // SDNN (3-й элемент) появился в 2.12.0; старые записи — -1
                    rec.sdnns.add(if (p.length() >= 3) p.optInt(2) else -1)
                }
            }
            val mot = o.optJSONArray("mot")
            if (mot != null) for (j in 0 until mot.length()) {
                val p = mot.optJSONArray(j) ?: continue
                if (p.length() >= 2) {
                    rec.motTimes.add(p.optLong(0))
                    rec.motLevels.add(p.optInt(1))
                    // источник (3-й элемент) появился в 2.15.0; старые записи — 'd'
                    rec.motSources.add(if (p.length() >= 3) 'c' else 'd')
                }
            }
            val cad = o.optJSONArray("cad")
            if (cad != null) for (j in 0 until cad.length()) {
                val p = cad.optJSONArray(j) ?: continue
                if (p.length() >= 2) {
                    rec.cadTimes.add(p.optLong(0))
                    rec.cadLevels.add(p.optInt(1))
                }
            }
            val idx = days.indexOfFirst { it.date == key }
            if (idx >= 0) days[idx] = rec else days.add(rec)
            count++
        }
        days.sortBy { it.date }
        while (days.size > KEEP_DAYS) days.removeAt(0)
        prefs.edit().putString(KEY_DAYS, serializeDays()).apply()
        return count
    }

    private fun serializeDays(): String {
        val arr = JSONArray()
        days.forEach { rec -> arr.put(dayToJson(rec)) }
        return arr.toString()
    }

    private fun dayToJson(rec: DayRecord): JSONObject {
        val o = JSONObject().put("date", rec.date)
        val sum = rec.summary
        if (sum != null) {
            o.put("min5", sum.min5 ?: JSONObject.NULL)
            o.put("hrv", sum.hrv ?: JSONObject.NULL)
            o.put("slpAvg", sum.slpAvg ?: JSONObject.NULL)
            o.put("rhrN", sum.rhrN ?: JSONObject.NULL)
        } else {
            val pts = JSONArray()
            for (i in rec.times.indices) {
                pts.put(JSONArray().put(rec.times[i]).put(rec.bpms[i]))
            }
            o.put("points", pts)
            val rr = JSONArray()
            for (i in rec.rrTimes.indices) {
                // [ts, RMSSD, SDNN?]: SDNN появился в 2.12.0 — старые записи
                // без него читаются как rmssd-only
                val row = JSONArray().put(rec.rrTimes[i]).put(rec.rmssds[i])
                val sd = if (i < rec.sdnns.size) rec.sdnns[i] else -1
                if (sd >= 0) row.put(sd)
                rr.put(row)
            }
            o.put("rr", rr)
            val mot = JSONArray()
            for (i in rec.motTimes.indices) {
                val row = JSONArray().put(rec.motTimes[i]).put(rec.motLevels[i])
                // 3-й элемент "c" — источник «датчик на теле» (2.15.0); без
                // метки — телефон (старые записи читаются как 'd')
                if (i < rec.motSources.size && rec.motSources[i] == 'c') row.put("c")
                mot.put(row)
            }
            if (mot.length() > 0) o.put("mot", mot)
            // каденс (шаги/мин) с источника каскада — появился в 2.13.0;
            // старые записи без него читаются как «источник не давал каденса»
            val cad = JSONArray()
            for (i in rec.cadTimes.indices) {
                cad.put(JSONArray().put(rec.cadTimes[i]).put(rec.cadLevels[i]))
            }
            if (cad.length() > 0) o.put("cad", cad)
        }
        return o
    }

    private fun compact() {
        while (days.size > KEEP_DAYS) days.removeAt(0)
        days.forEachIndexed { i, rec ->
            if (i < days.size - KEEP_POINT_DAYS && rec.summary == null) {
                // «улика» ночи — до удаления точек; база покоя — собственный
                // минимум дня, окно сна (циркадный контекст) — из профиля
                // (зеркально compactDays/sleepEvidenceForDay превью)
                val sw = UserPreferences(appContext).loadProfile()
                val ev = WellnessAnalyzer.sleepEvidence(
                    rec.times, rec.bpms, rec.motTimes, rec.motLevels,
                    rec.rrTimes, rec.rmssds,
                    nightFrom = sw.sleepFromHour, nightTo = sw.sleepToHour,
                    sdnns = rec.sdnns
                )
                rec.summary = Summary(
                    WellnessAnalyzer.rollingMinAvg(rec.times, rec.bpms),
                    WellnessAnalyzer.meanRmssd(rec.rmssds),
                    ev?.first,
                    ev?.second
                )
                rec.times.clear()
                rec.bpms.clear()
                rec.rrTimes.clear()
                rec.rmssds.clear()
                rec.sdnns.clear()
                rec.motTimes.clear()
                rec.motLevels.clear()
                rec.motSources.clear()
                rec.cadTimes.clear()
                rec.cadLevels.clear()
            }
        }
    }

    private fun load() {
        val raw = prefs.getString(KEY_DAYS, null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rec = DayRecord(o.getString("date"))
                if (o.has("min5") || o.has("hrv") || o.has("slpAvg") || o.has("rhrN")) {
                    rec.summary = Summary(
                        if (o.isNull("min5")) null else o.getInt("min5"),
                        if (o.isNull("hrv")) null else o.getInt("hrv"),
                        if (o.isNull("slpAvg")) null else o.optInt("slpAvg"),
                        if (o.isNull("rhrN")) null else o.optInt("rhrN")
                    )
                }
                if (o.has("points")) {
                    val pts = o.getJSONArray("points")
                    for (j in 0 until pts.length()) {
                        val p = pts.getJSONArray(j)
                        rec.times.add(p.getLong(0))
                        rec.bpms.add(p.getInt(1))
                    }
                }
                if (o.has("rr")) {
                    val rr = o.getJSONArray("rr")
                    for (j in 0 until rr.length()) {
                        val p = rr.getJSONArray(j)
                        rec.rrTimes.add(p.getLong(0))
                        rec.rmssds.add(p.getInt(1))
                        // SDNN (3-й элемент) появился в 2.12.0; старые записи — -1
                        rec.sdnns.add(if (p.length() >= 3) p.getInt(2) else -1)
                    }
                }
                if (o.has("mot")) {
                    val mot = o.getJSONArray("mot")
                    for (j in 0 until mot.length()) {
                        val p = mot.getJSONArray(j)
                        rec.motTimes.add(p.getLong(0))
                        rec.motLevels.add(p.getInt(1))
                        // источник (3-й элемент) появился в 2.15.0; старые записи — 'd'
                        rec.motSources.add(if (p.length() >= 3) 'c' else 'd')
                    }
                }
                if (o.has("cad")) {
                    val cad = o.getJSONArray("cad")
                    for (j in 0 until cad.length()) {
                        val p = cad.getJSONArray(j)
                        rec.cadTimes.add(p.getLong(0))
                        rec.cadLevels.add(p.getInt(1))
                    }
                }
                days.add(rec)
            }
            days.sortBy { it.date }
        } catch (_: Exception) {
            days.clear()   // битые данные — копим заново
        }
    }
}
