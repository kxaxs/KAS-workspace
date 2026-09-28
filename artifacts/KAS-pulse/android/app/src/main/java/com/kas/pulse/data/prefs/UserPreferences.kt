package com.kas.pulse.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.ZoneAlert
import org.json.JSONArray
import org.json.JSONObject

class UserPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        // разовая миграция ИИ-настроек (см. migrateAiIfNeeded)
        migrateAiIfNeeded(prefs)
    }

    /** Данные провайдера ИИ (слот): ключ, модель, адрес. */
    data class AiSlot(val key: String, val model: String, val base: String)

    fun saveProfile(profile: UserProfile) {
        prefs.edit().apply {
            putInt(KEY_AGE, profile.age)
            putFloat(KEY_WEIGHT, profile.weightKg)
            putInt(KEY_HEIGHT, profile.heightCm)
            putString(KEY_GENDER, profile.gender.name)
            putFloat(KEY_VO2MAX, profile.vo2max)
            putInt(KEY_SLEEP_FROM, profile.sleepFromHour)
            putInt(KEY_SLEEP_TO, profile.sleepToHour)
            apply()
        }
    }

    fun loadProfile(): UserProfile {
        return UserProfile(
            age = prefs.getInt(KEY_AGE, 30),
            weightKg = prefs.getFloat(KEY_WEIGHT, 70f),
            heightCm = prefs.getInt(KEY_HEIGHT, 170),
            gender = UserProfile.Gender.valueOf(
                prefs.getString(KEY_GENDER, UserProfile.Gender.MALE.name)
                    ?: UserProfile.Gender.MALE.name
            ),
            vo2max = prefs.getFloat(KEY_VO2MAX, 40f),
            // окно сна — с санити: равные границы не имеют смысла (все сутки
            // «ночь» или ни одной), возвращаем дефолт
            sleepFromHour = prefs.getInt(KEY_SLEEP_FROM, UserProfile.DEFAULT_SLEEP_FROM)
                .let { if (it in 0..23) it else UserProfile.DEFAULT_SLEEP_FROM },
            sleepToHour = prefs.getInt(KEY_SLEEP_TO, UserProfile.DEFAULT_SLEEP_TO)
                .let { if (it in 0..23) it else UserProfile.DEFAULT_SLEEP_TO }
        ).let { p ->
            if (p.sleepFromHour == p.sleepToHour)
                p.copy(sleepFromHour = UserProfile.DEFAULT_SLEEP_FROM, sleepToHour = UserProfile.DEFAULT_SLEEP_TO)
            else p
        }
    }

    fun saveLastDeviceAddress(address: String) {
        prefs.edit().putString(KEY_LAST_DEVICE, address).apply()
    }

    fun loadLastDeviceAddress(): String? {
        return prefs.getString(KEY_LAST_DEVICE, null)
    }

    fun clearLastDeviceAddress() {
        prefs.edit().remove(KEY_LAST_DEVICE).apply()
    }

    /** Постоянный мониторинг пульса (по умолчанию включён). */
    fun isMonitoringEnabled(): Boolean = prefs.getBoolean(KEY_MONITORING, true)

    fun setMonitoringEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONITORING, enabled).apply()
    }

    /** Канал движения: акселерометр телефона как источник (по умолчанию включён). */
    fun isMotionEnabled(): Boolean = prefs.getBoolean(KEY_MOTION_ENABLED, true)

    fun setMotionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MOTION_ENABLED, enabled).apply()
    }

    /** Пресет типа тренировки (чипы до старта; null — «Авто»). */
    fun loadWorkoutPreset(): com.kas.pulse.data.model.WorkoutTypes.Kind? =
        com.kas.pulse.data.model.WorkoutTypes.Kind.of(prefs.getString(KEY_WORKOUT_PRESET, "") ?: "")

    fun saveWorkoutPreset(type: com.kas.pulse.data.model.WorkoutTypes.Kind?) {
        prefs.edit().putString(KEY_WORKOUT_PRESET, type?.key ?: "").apply()
    }

    /** Отметка «сброс калибровки»: учитываются только данные после неё (0 — нет). */
    fun loadCalibResetMs(): Long = prefs.getLong(KEY_CALIB_RESET, 0L)

    fun setCalibResetMs(ms: Long) {
        prefs.edit().putLong(KEY_CALIB_RESET, ms).apply()
    }

    // ── ИИ-коуч: провайдер, ключ, модель, адрес ───────────────────────────────

    /**
     * Провайдер ИИ: "openai" (OpenAI-совместимый API, по умолчанию
     * DashScope/Qwen) или "gemini" (Google Gemini).
     */
    fun aiProvider(): String = prefs.getString(KEY_AI_PROVIDER, "openai") ?: "openai"

    fun setAiProvider(v: String) {
        prefs.edit().putString(KEY_AI_PROVIDER, v).apply()
    }

    /** API-ключ; по умолчанию — ключ DashScope, чтобы ИИ работал сразу. */
    fun aiKey(): String = prefs.getString(KEY_AI_KEY, AI_DEFAULT_KEY) ?: AI_DEFAULT_KEY

    fun setAiKey(v: String) {
        prefs.edit().putString(KEY_AI_KEY, v).apply()
    }

    /** Модель (по умолчанию qwen-flash; для Gemini — gemini-3.8-flash). */
    fun aiModel(): String = prefs.getString(KEY_AI_MODEL, AI_DEFAULT_MODEL) ?: AI_DEFAULT_MODEL

    fun setAiModel(v: String) {
        prefs.edit().putString(KEY_AI_MODEL, v).apply()
    }

    /** Базовый адрес OpenAI-совместимого API (по умолчанию DashScope). */
    fun aiBaseUrl(): String = prefs.getString(KEY_AI_BASE, AI_DEFAULT_BASE) ?: AI_DEFAULT_BASE

    fun setAiBaseUrl(v: String) {
        prefs.edit().putString(KEY_AI_BASE, v).apply()
    }

    /**
     * Слот провайдера ИИ: введённые ранее ключ/модель/адрес — или дефолты.
     * При переключении провайдера поля заполняются данными его слота,
     * введённое не теряется и не смешивается между провайдерами.
     */
    fun aiSlot(provider: String): AiSlot {
        val json = prefs.getString(KEY_AI_SLOT + provider, null)
        if (json != null) {
            try {
                val o = JSONObject(json)
                return AiSlot(o.optString("key"), o.optString("model"), o.optString("base"))
            } catch (_: Exception) {
            }
        }
        return if (provider == "gemini") {
            AiSlot("", GEMINI_DEFAULT_MODEL, "")
        } else {
            AiSlot(AI_DEFAULT_KEY, AI_DEFAULT_MODEL, AI_DEFAULT_BASE)
        }
    }

    /** Запомнить данные провайдера (при переключении вернутся на место). */
    fun saveAiSlot(provider: String, slot: AiSlot) {
        val json = JSONObject()
            .put("key", slot.key)
            .put("model", slot.model)
            .put("base", slot.base)
            .toString()
        prefs.edit().putString(KEY_AI_SLOT + provider, json).apply()
    }

    fun isProfileSetup(): Boolean = prefs.contains(KEY_AGE)

    // ── Пороги звуковых предупреждений по зонам (индекс 0..4 = ЗОНА 1..5) ─────
    fun saveZoneAlerts(alerts: Array<ZoneAlert?>) {
        val arr = JSONArray()
        for (alert in alerts) {
            arr.put(
                if (alert != null) JSONObject()
                    .put("bpm", alert.bpm)
                    .put("isMax", alert.isMax)
                    .put("norm", alert.norm)
                else JSONObject.NULL
            )
        }
        prefs.edit().putString(KEY_ZONE_ALERTS, arr.toString()).apply()
    }

    fun loadZoneAlerts(): Array<ZoneAlert?> {
        val raw = prefs.getString(KEY_ZONE_ALERTS, null) ?: return arrayOfNulls(5)
        return try {
            val arr = JSONArray(raw)
            Array(5) { i ->
                if (i < arr.length() && !arr.isNull(i)) {
                    val o = arr.getJSONObject(i)
                    ZoneAlert(
                        bpm = o.getInt("bpm"),
                        isMax = o.getBoolean("isMax"),
                        norm = o.optBoolean("norm", false)
                    )
                } else null
            }
        } catch (e: Exception) {
            arrayOfNulls(5)
        }
    }

    companion object {
        private const val PREFS_NAME = "kas_pulse_prefs"
        private const val KEY_AGE = "age"
        private const val KEY_WEIGHT = "weight_kg"
        private const val KEY_HEIGHT = "height_cm"
        private const val KEY_GENDER = "gender"
        private const val KEY_VO2MAX = "vo2max"
        private const val KEY_SLEEP_FROM = "sleep_from_hour"
        private const val KEY_SLEEP_TO = "sleep_to_hour"
        private const val KEY_LAST_DEVICE = "last_ble_device"
        private const val KEY_ZONE_ALERTS = "zone_alerts"
        private const val KEY_MONITORING = "monitoring_enabled"
        private const val KEY_MOTION_ENABLED = "motion_enabled"
        private const val KEY_WORKOUT_PRESET = "workout_preset"
        private const val KEY_CALIB_RESET = "calib_reset_ms"
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_AI_KEY = "ai_key"
        private const val KEY_AI_MODEL = "ai_model"
        private const val KEY_AI_BASE = "ai_base"

        /** Дефолты ИИ: Qwen через DashScope (OpenAI-совместимый API). */
        const val AI_DEFAULT_KEY = "sk-4deb7c21bc32424290dfb2dc127f4054"
        const val AI_DEFAULT_MODEL = "qwen-flash"
        const val AI_DEFAULT_BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1"

        /** Модель Gemini по умолчанию (слот/подстановка при переключении). */
        const val GEMINI_DEFAULT_MODEL = "gemini-3.8-flash"

        private const val KEY_AI_SLOT = "ai_slot_"

        /** Разовая миграция со времён «только Gemini»: если провайдер не
         *  задан, включаем дефолт DashScope/Qwen, чтобы ИИ работал сразу
         *  после обновления (старый Gemini-ключ регион не пропускал). */
        private fun migrateAiIfNeeded(prefs: SharedPreferences) {
            if (prefs.contains(KEY_AI_PROVIDER)) return
            prefs.edit().apply {
                putString(KEY_AI_PROVIDER, "openai")
                putString(KEY_AI_KEY, AI_DEFAULT_KEY)
                putString(KEY_AI_MODEL, AI_DEFAULT_MODEL)
                putString(KEY_AI_BASE, AI_DEFAULT_BASE)
            }.apply()
        }
    }
}
