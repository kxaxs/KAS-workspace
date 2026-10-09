package ru.kas.opredelitel

import android.content.Context
import android.net.ConnectivityManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Онлайн-проверка номера «на лету» по публичному зеркалу реестра нумерации
 * (rosreestr.subnets.ru, формат JSON). Используется для сверки оператора
 * и региона с актуальными данными, когда есть сеть; результат кэшируется
 * локально (таблица online_cache) и работает дальше офлайн.
 *
 * Переносы номеров (MNP) зеркало не обновляет с 15.01.2024, поэтому для
 * перенесённых номеров остаётся ручная поправка оператора.
 */
object OnlineChecker {
    private const val URL_NUM = "https://rosreestr.subnets.ru/?get=num&num=%s&format=json"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    data class Result(val operator: String, val region: String, val mnp: Boolean)

    fun netAvailable(context: Context): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork != null
    } catch (e: Exception) {
        false
    }

    fun check(national: String): Result? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(URL_NUM.format("7$national")).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "*/*")
            conn.connectTimeout = 2500
            conn.readTimeout = 4000
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parse(text)
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parse(text: String): Result? {
        val root = JSONObject(text)
        var obj: JSONObject? = null
        val top = root.keys()
        while (top.hasNext()) {
            val v = root.opt(top.next())
            if (v is JSONObject) {
                obj = v
                break
            }
        }
        val o = obj ?: return null
        var operator = o.optString("operator", "").trim()
        val region = o.optString("region", "").trim()
        var mnp = false
        // если зеркало отдаёт сведения о переносе — берём оператора переноса
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next().lowercase()
            if (k.contains("mnp")) {
                val v = o.optString(k, "").trim()
                if (v.isNotEmpty() && v != "0" && v != "-") {
                    operator = v
                    mnp = true
                }
            }
        }
        if (operator.isEmpty()) return null
        return Result(operator, region, mnp)
    }
}
