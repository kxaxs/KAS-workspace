package ru.kas.opredelitel

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Обновление мобильных диапазонов из официального реестра Минцифры.
 * Скачивается только DEF-9xx.csv (~3 МБ) — самые актуальные данные (оператор/регион мобильных).
 * Городские и служебные коды меняются редко и остаются из встроенной базы.
 */
object DbUpdater {

    private const val URL_DEF = "https://opendata.digital.gov.ru/downloads/DEF-9xx.csv"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"

    interface Callback {
        fun onProgress(message: String)
        fun onSuccess(ranges: Int, codes: Int)
        fun onError(message: String)
    }

    fun run(context: Context, cb: Callback) {
        val app = context.applicationContext
        Thread {
            try {
                cb.onProgress("Скачивание реестра…")
                val rows = downloadAndParse()
                if (rows.isEmpty()) {
                    cb.onError("Реестр пуст или не распознан")
                    return@Thread
                }
                cb.onProgress("Обновление базы (${rows.size} диапазонов)…")
                val file = NumberDb.file()
                if (file == null || !file.exists()) {
                    cb.onError("База не найдена")
                    return@Thread
                }
                val codes = rebuildMobile(file, rows)
                NumberDb.reopen()
                cb.onSuccess(rows.size, codes)
            } catch (e: Exception) {
                cb.onError(e.message ?: "Ошибка обновления")
            }
        }.start()
    }

    private fun downloadAndParse(): ArrayList<List<String>> {
        val url = URL(URL_DEF)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "*/*")
        conn.connectTimeout = 30000
        conn.readTimeout = 90000
        conn.instanceFollowRedirects = true
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw java.io.IOException("Сервер ответил HTTP $code")
            val out = ArrayList<List<String>>()
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
                var first = true
                var line = br.readLine()
                while (line != null) {
                    var l = line
                    if (first) {
                        l = l.removePrefix("\uFEFF")
                        first = false
                        line = br.readLine()
                        continue // пропускаем заголовок
                    }
                    if (l.isNotBlank()) {
                        val f = splitCsv(l)
                        if (f.size >= 8) out.add(f)
                    }
                    line = br.readLine()
                }
            }
            return out
        } finally {
            conn.disconnect()
        }
    }

    /** Разбор строки CSV с учётом кавычек и экранирования "". */
    private fun splitCsv(line: String): List<String> {
        val res = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                inQuotes && ch == '"' -> {
                    if (i + 1 < line.length && line[i + 1] == '"') { sb.append('"'); i++ }
                    else inQuotes = false
                }
                ch == '"' -> inQuotes = true
                ch == ';' && !inQuotes -> { res.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(ch)
            }
            i++
        }
        res.add(sb.toString())
        return res
    }

    private fun rebuildMobile(file: java.io.File, rows: List<List<String>>): Int {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        val codes = HashSet<Int>()
        db.use { d ->
            d.beginTransaction()
            try {
                d.execSQL("DELETE FROM mobile")
                val ins = d.compileStatement(
                    "INSERT INTO mobile(code,start,stop,operator,region) VALUES(?,?,?,?,?)"
                )
                for (r in rows) {
                    val code = r[0].trim().toIntOrNull() ?: continue
                    val start = r[1].trim().toIntOrNull() ?: continue
                    val stop = r[2].trim().toIntOrNull() ?: continue
                    val op = BrandMap.brand(r[7], r[4])
                    val reg = BrandMap.cleanRegion(r[6], r[5])
                    ins.clearBindings()
                    ins.bindLong(1, code.toLong())
                    ins.bindLong(2, start.toLong())
                    ins.bindLong(3, stop.toLong())
                    ins.bindString(4, op)
                    ins.bindString(5, reg)
                    ins.executeInsert()
                    codes.add(code)
                }
                val now = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
                d.execSQL("INSERT OR REPLACE INTO meta(key,value) VALUES('built_at',?)", arrayOf(now))
                d.execSQL("INSERT OR REPLACE INTO meta(key,value) VALUES('mobile_ranges',?)",
                    arrayOf(rows.size.toString()))
                d.execSQL("INSERT OR REPLACE INTO meta(key,value) VALUES('mobile_codes',?)",
                    arrayOf(codes.size.toString()))
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
        return codes.size
    }
}
