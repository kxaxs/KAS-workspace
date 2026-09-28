package com.kas.pulse.data.ai

import com.kas.pulse.data.prefs.UserPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Сетевой слой ИИ-коуча: OpenAI-совместимый API (по умолчанию Qwen через
 * DashScope) или Google Gemini.
 *
 * ИИ получает только тексты по метрикам, уже рассчитанным приложением
 * офлайн (дайджест дня): ничего не считает сам и не ставит диагнозов.
 * Ключ — пользовательский, хранится локально (UserPreferences). Зеркально
 * aiChat превью (preview.html).
 */
object AiClient {

    /** Сообщение диалога: роль + текст. */
    data class Msg(val role: String, val content: String)

    /** Системная инструкция ИИ-коуча (идентична AI_SYSTEM превью). */
    const val SYSTEM = "Ты — ИИ-коуч приложения KAS Pulse для любительского спорта и здоровья. " +
        "Тебе дают метрики, уже рассчитанные приложением офлайн: ничего пересчитывать не нужно. " +
        "Задача: понятным языком объяснить, что означают цифры, и дать 3–5 конкретных практических " +
        "рекомендаций на день (нагрузка, восстановление, сон, дыхание). Не ставь диагнозов и не " +
        "назначай лекарств: при флагах кардиоскрининга советуй обратиться к врачу. Отвечай по-русски, " +
        "кратко, маркированными пунктами, без медицинского жаргона."

    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 45_000

    /** Модели по умолчанию (для подписей в UI и фолбэков). */
    const val DEFAULT_MODEL = UserPreferences.AI_DEFAULT_MODEL     // qwen-flash
    const val GEMINI_MODEL = "gemini-3.8-flash"

    /** Человекочитаемое имя провайдера ИИ для подписей. */
    fun providerLabel(prefs: UserPreferences): String {
        if (prefs.aiProvider() == "gemini") return "Gemini"
        return if (prefs.aiBaseUrl().contains("dashscope")) "Qwen (DashScope)"
        else "OpenAI-совместимый"
    }

    /** Вызвать модель. Бросает исключение с понятным текстом при ошибке. */
    fun chat(prefs: UserPreferences, messages: List<Msg>, maxTokens: Int = 700): String {
        val key = prefs.aiKey()
        if (key.isBlank()) throw IllegalStateException("API-ключ не задан")
        return if (prefs.aiProvider() == "gemini") {
            chatGemini(key, prefs.aiModel().ifBlank { GEMINI_MODEL }, messages, maxTokens)
        } else {
            chatOpenai(
                key,
                prefs.aiModel().ifBlank { DEFAULT_MODEL },
                prefs.aiBaseUrl().ifBlank { UserPreferences.AI_DEFAULT_BASE }.trimEnd('/'),
                messages,
                maxTokens
            )
        }
    }

    // ── Gemini (generativelanguage.googleapis.com) ────────────────────────────

    private fun chatGemini(
        key: String, model: String, messages: List<Msg>, maxTokens: Int
    ): String {
        val contents = JSONArray()
        for (m in messages.filter { it.role != "system" }) {
            contents.put(JSONObject().apply {
                put("role", if (m.role == "assistant") "model" else "user")
                put("parts", JSONArray().put(JSONObject().put("text", m.content)))
            })
        }
        val body = JSONObject().apply {
            put("contents", contents)
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts", JSONArray().put(JSONObject().put("text", SYSTEM))
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.4)
                    .put("maxOutputTokens", maxTokens)
                    // «думающие» модели 3.x тратят лимит на размышления и могут
                    // вернуть пустой текст — коучу размышления не нужны
                    .put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            )
        }
        val url = GEMINI_BASE + "/models/" + model + ":generateContent?key=" +
            URLEncoder.encode(key, "UTF-8")
        val txt = postJson(url, emptyMap(), body)
        val j = JSONObject(txt)
        val cand = j.optJSONArray("candidates")?.optJSONObject(0) ?: throw err("пустой ответ модели")
        val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val out = (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optString("text", "") ?: "" }.joinToString("")
        if (out.isBlank()) {
            // причина пустого ответа — в finishReason / blockReason
            val fr = cand.optString("finishReason", "")
            val bl = j.optJSONObject("promptFeedback")?.optString("blockReason", "") ?: ""
            val why = buildString {
                if (fr.isNotBlank()) append(" ($fr)")
                if (bl.isNotBlank()) append(" · блокировка: $bl")
            }
            throw err("пустой ответ модели$why")
        }
        return out
    }

    // ── OpenAI-совместимый API (DashScope/Qwen и любые другие) ────────────────

    private fun chatOpenai(
        key: String, model: String, base: String, messages: List<Msg>, maxTokens: Int
    ): String {
        val arr = JSONArray()
        for (m in messages) {
            arr.put(
                JSONObject().apply {
                    put("role", m.role)
                    put("content", m.content)
                }
            )
        }
        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.4)
            put("max_tokens", maxTokens)
            // system-роль идёт прямо в messages (как в OpenAI API)
            put("messages", arr)
            // qwen3-модели «думают» по умолчанию и могут вернуть пустой
            // content — для DashScope отключаем размышления
            if (base.contains("dashscope")) put("enable_thinking", false)
        }
        val txt = postJson("$base/chat/completions", mapOf("Authorization" to "Bearer $key"), body)
        val j = JSONObject(txt)
        val ch = j.optJSONArray("choices")?.optJSONObject(0)
            ?: throw err("пустой ответ модели")
        val out = ch.optJSONObject("message")?.optString("content") ?: ""
        if (out.isBlank()) {
            val fr = ch.optString("finish_reason", "")
            throw err("пустой ответ модели" + if (fr.isNotBlank()) " ($fr)" else "")
        }
        return out
    }

    // ── HTTP ──────────────────────────────────────────────────────────────────

    private fun postJson(
        url: String, headers: Map<String, String>, body: JSONObject
    ): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = try {
                    conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                } catch (_: Exception) {
                    ""
                }
                throw err(readableError(code, errText))
            }
            val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) sb.append(line)
            return sb.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun err(text: String): Exception = IllegalStateException(text)

    /**
     * Понятный диагноз сбоя связи для тоста: тип сетевой ошибки → причина
     * и что делать. Отличает DNS/блокировку, таймаут, TLS и ошибки API
     * (их текст приходит в message как есть).
     */
    fun diagnose(e: Exception): String = when (e) {
        is UnknownHostException ->
            "DNS не находит сервер: нет интернета или сеть/оператор блокирует адрес — попробуйте Wi-Fi или VPN"
        is SocketTimeoutException ->
            "таймаут: сервер не ответил — сеть медленная или блокирует адрес, попробуйте Wi-Fi или VPN"
        is SSLException ->
            "TLS: защищённое соединение не установлено — проверьте дату/время на телефоне"
        is ConnectException ->
            "сеть не пускает к серверу — попробуйте Wi-Fi или VPN"
        else -> e.message ?: e.javaClass.simpleName
    }

    /** Понятный текст ошибки: сообщение API из JSON, а не «HTTP 404 {"error"...». */
    private fun readableError(code: Int, body: String): String {
        val msg = try {
            JSONObject(body).optJSONObject("error")?.optString("message", "")
        } catch (_: Exception) {
            ""
        }
        return if (!msg.isNullOrBlank()) msg.take(160) else "HTTP $code ${body.take(80)}"
    }
}
