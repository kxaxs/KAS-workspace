package ru.kas.opredelitel

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** Результат определения номера. */
data class LookupResult(
    val operator: String,
    val region: String,
    val kind: String, // "mobile" | "landline" | "service"
    val overridden: Boolean = false, // оператор исправлен вручную (учёт переноса MNP)
    val fromCache: Boolean = false, // оператор из кэша онлайн-проверки
    val rangeOperator: String = "" // оператор по диапазону реестра (для справки)
) {
    val title: String
        get() = when {
            operator.isNotEmpty() && region.isNotEmpty() -> "$operator · $region"
            operator.isNotEmpty() -> operator
            region.isNotEmpty() -> region
            else -> "Неизвестный номер"
        }

    val kindLabel: String
        get() = when (kind) {
            "mobile" -> "Мобильный"
            "landline" -> "Городской"
            "service" -> "Служебный"
            else -> ""
        }
}

/**
 * Хранилище и движок поиска по базе номеров.
 * База (numbers.db) копируется из assets во внутреннее хранилище при первом запуске.
 * Таблица overrides хранит ручные исправления оператора (учёт переноса номера, MNP).
 */
object NumberDb {
    private var db: SQLiteDatabase? = null
    private var dbFile: File? = null

    @Synchronized
    fun init(context: Context) {
        if (db?.isOpen == true) return
        val f = File(context.filesDir, "numbers.db")
        if (!f.exists() || f.length() == 0L) {
            context.assets.open("numbers.db").use { input ->
                f.outputStream().use { out -> input.copyTo(out) }
            }
        }
        dbFile = f
        db = SQLiteDatabase.openDatabase(f.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db?.execSQL(
                "CREATE TABLE IF NOT EXISTS overrides(national TEXT PRIMARY KEY, operator TEXT)"
            )
            db?.execSQL(
                "CREATE TABLE IF NOT EXISTS online_cache(" +
                    "national TEXT PRIMARY KEY, operator TEXT, region TEXT, checked_at INTEGER)"
            )
        } catch (e: Exception) {
            // не критично
        }
    }

    @Synchronized
    fun reopen() {
        db?.close()
        db = dbFile?.let {
            SQLiteDatabase.openDatabase(it.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        }
    }

    fun file(): File? = dbFile

    /** Приводит номер к 10-значному национальному формату. null — если не российский номер. */
    fun normalize(raw: String?): String? {
        if (raw == null) return null
        var d = raw.filter { it.isDigit() }
        if (d.length == 11 && (d[0] == '7' || d[0] == '8')) d = d.substring(1)
        return if (d.length == 10) d else null
    }

    /** Красивое отображение: +7 (916) 123-45-67. */
    fun pretty(raw: String?): String {
        val n = normalize(raw) ?: return raw ?: ""
        return "+7 (${n.substring(0, 3)}) ${n.substring(3, 6)}-${n.substring(6, 8)}-${n.substring(8, 10)}"
    }

    fun getOverride(national: String?): String? {
        if (national == null) return null
        val d = db ?: return null
        return try {
            d.rawQuery("SELECT operator FROM overrides WHERE national=?", arrayOf(national))
                .use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }

    fun setOverride(national: String?, operator: String?) {
        val d = db ?: return
        if (national == null) return
        try {
            if (operator.isNullOrBlank()) {
                d.execSQL("DELETE FROM overrides WHERE national=?", arrayOf(national))
            } else {
                d.execSQL(
                    "INSERT OR REPLACE INTO overrides(national,operator) VALUES(?,?)",
                    arrayOf(national, operator.trim())
                )
            }
        } catch (e: Exception) {
            // не критично
        }
    }

    fun lookup(raw: String?): LookupResult? {
        val n = normalize(raw) ?: return null
        val code = n.substring(0, 3).toIntOrNull() ?: return null
        val rest = n.substring(3)
        val d = db ?: return null
        val base = try {
            when {
                code in 800..809 -> {
                    d.rawQuery("SELECT label FROM service WHERE code=?", arrayOf(code.toString()))
                        .use { c ->
                            if (c.moveToFirst()) LookupResult("", c.getString(0) ?: "", "service")
                            else null
                        }
                }
                code in 900..999 -> {
                    val sub = rest.toIntOrNull() ?: return null
                    d.rawQuery(
                        "SELECT operator, region FROM mobile WHERE code=? AND start<=? AND stop>=? LIMIT 1",
                        arrayOf(code.toString(), sub.toString(), sub.toString())
                    ).use { c ->
                        if (c.moveToFirst())
                            LookupResult(c.getString(0) ?: "", c.getString(1) ?: "", "mobile")
                        else null
                    }
                }
                else -> {
                    d.rawQuery(
                        "SELECT region, city, operator FROM landline WHERE code=?",
                        arrayOf(code.toString())
                    ).use { c ->
                        if (c.moveToFirst()) {
                            val region = c.getString(0) ?: ""
                            val city = c.getString(1) ?: ""
                            val op = c.getString(2) ?: ""
                            val reg = if (city.isNotEmpty() && city != region) city else region
                            LookupResult(op, reg, "landline")
                        } else null
                    }
                }
            }
        } catch (e: Exception) {
            null
        } ?: return null

        // приоритет: ручная поправка > кэш онлайн-проверки > диапазон реестра
        val ov = getOverride(n)
        if (ov != null && base.kind != "service") {
            return base.copy(operator = ov, overridden = true, rangeOperator = base.operator)
        }
        if (base.kind == "mobile") {
            val c = getCache(n)
            if (c != null && c.operator.isNotEmpty()) {
                return base.copy(
                    operator = c.operator,
                    fromCache = true,
                    rangeOperator = base.operator
                )
            }
        }
        return base.copy(rangeOperator = base.operator)
    }

    data class CacheEntry(val operator: String, val region: String, val checkedAt: Long)

    private const val CACHE_TTL_MS = 60L * 24 * 3600 * 1000 // 60 дней

    fun getCache(national: String?): CacheEntry? {
        if (national == null) return null
        val d = db ?: return null
        return try {
            d.rawQuery(
                "SELECT operator, region, checked_at FROM online_cache WHERE national=?",
                arrayOf(national)
            ).use { c ->
                if (c.moveToFirst()) {
                    val entry = CacheEntry(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2))
                    if (System.currentTimeMillis() - entry.checkedAt < CACHE_TTL_MS) entry else null
                } else null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun setCache(national: String?, operator: String?, region: String?) {
        val d = db ?: return
        if (national == null || operator.isNullOrBlank()) return
        try {
            d.execSQL(
                "INSERT OR REPLACE INTO online_cache(national,operator,region,checked_at) VALUES(?,?,?,?)",
                arrayOf(national, operator, region ?: "", System.currentTimeMillis().toString())
            )
        } catch (e: Exception) {
            // не критично
        }
    }

    /** Краткая статистика о базе для экрана. */
    fun stats(): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val d = db ?: return out
        fun one(q: String): String =
            try {
                d.rawQuery(q, null).use { c -> if (c.moveToFirst()) c.getString(0) ?: "—" else "—" }
            } catch (e: Exception) { "—" }
        out["Дата сборки"] = one("SELECT value FROM meta WHERE key='built_at'")
        out["Мобильных диапазонов"] = one("SELECT value FROM meta WHERE key='mobile_ranges'")
        out["Мобильных кодов"] = one("SELECT value FROM meta WHERE key='mobile_codes'")
        out["Городских кодов"] = one("SELECT value FROM meta WHERE key='landline_codes'")
        out["Служебных кодов"] = one("SELECT value FROM meta WHERE key='service_codes'")
        out["Источник"] = one("SELECT value FROM meta WHERE key='source'")
        return out
    }
}
