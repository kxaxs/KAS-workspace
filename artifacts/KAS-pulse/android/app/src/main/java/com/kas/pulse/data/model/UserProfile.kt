package com.kas.pulse.data.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class UserProfile(
    val age: Int = 30,
    val weightKg: Float = 70f,
    val heightCm: Int = 170,
    val gender: Gender = Gender.MALE,
    val vo2max: Float = 40f,  // VO2max ml/(kg·min), default average
    /** Окно сна (циркадный контекст детекции): час «с», по умолчанию 22:00. */
    val sleepFromHour: Int = DEFAULT_SLEEP_FROM,
    /** Окно сна: час «до», по умолчанию 11:00. */
    val sleepToHour: Int = DEFAULT_SLEEP_TO
) : Parcelable {

    enum class Gender { MALE, FEMALE }

    companion object {
        /** Дефолтное окно сна: 22:00–11:00. */
        const val DEFAULT_SLEEP_FROM = 22
        const val DEFAULT_SLEEP_TO = 11
        /**
         * Порог переключения «покой ↔ нагрузка», уд/мин.
         * 90 ≈ 50% от ЧССmax (220 − возраст) для типичного возраста (~40 лет)
         * — граница зоны 1; ниже неё пульс покоя не является тренировкой.
         * Персональная калибровка (PersonalModel) подставляет вместо него
         * личный порог = пульс покоя + 35 (80–100).
         */
        const val HR_REST_THRESHOLD = 90

        /** Коэффициент расхода в покое при бодрствовании (лёгкая активность). */
        const val REST_ACTIVITY_FACTOR = 1.25
    }

    /**
     * Моментальный расход калорий, ккал/мин — два режима с плавным переходом.
     *
     * 1) Покой / низкая активность (HR <= 85):
     *    базовый метаболизм по Миффлину—Сан-Жеору
     *      муж:  BMR = 10*W + 6.25*H − 5*A + 5    (ккал/сутки)
     *      жен:  BMR = 10*W + 6.25*H − 5*A − 161
     *    расход в покое = BMR / 1440 * 1.25.
     *    Спортивная пульсовая формула в покое не применима (завышает).
     *
     * 2) Тренировочная нагрузка (HR >= 95): Keytel et al. (2005) с VO2max
     *      муж:  kJ/min = −95.7735 + 0.271*A + 0.394*W + 0.404*VO2max + 0.634*HR
     *      жен:  kJ/min = −59.3954 + 0.274*A + 0.103*W + 0.380*VO2max + 0.450*HR
     *    ккал/мин = kJ/min / 4.184. Если VO2max не задан — варианты формулы
     *    без VO2max (Keytel 2005):
     *      муж:  −55.0969 + 0.6309*HR + 0.1988*W + 0.2017*A
     *      жен:  −20.4022 + 0.4472*HR − 0.1263*W + 0.074*A
     *
     * 3) Вокруг порога (±5 уд/мин) — линейная интерполяция между покоем
     *    и нагрузкой, чтобы на границе не было скачка значения. Порог —
     *    популяционный (90) или личный из PersonalModel.calib().restActThrBpm.
     *
     * Накопление общего счётчика ведётся в MainViewModel.onHeartRateReceived():
     * за каждый интервал между измерениями добавляется cal_per_min * Δt
     * (для 1 Гц это ровно cal_per_min / 60 за тик).
     */
    fun caloriesPerMinute(heartRate: Int, restThrBpm: Int = HR_REST_THRESHOLD): Double {
        val rest = restingCaloriesPerMinute()
        val sport = keytelCaloriesPerMinute(heartRate)
        val lerpLow = restThrBpm - 5
        val lerpHigh = restThrBpm + 5
        return when {
            heartRate <= lerpLow -> rest
            heartRate >= lerpHigh -> sport
            else -> {
                val t = (heartRate - lerpLow).toDouble() / (lerpHigh - lerpLow)
                rest + (sport - rest) * t
            }
        }
    }

    /** Расход в покое при бодрствовании, ккал/мин: BMR (Миффлин—Сан-Жеор) × 1.25. */
    fun restingCaloriesPerMinute(): Double =
        bmr() / 1440.0 * REST_ACTIVITY_FACTOR

    /**
     * Расход при тренировочной нагрузке (Keytel 2005), ккал/мин (>= 0).
     * Применяется при HR >= HR_REST_THRESHOLD; при низком HR может быть
     * заниженным/отрицательным — поэтому в покое используется BMR.
     */
    private fun keytelCaloriesPerMinute(heartRate: Int): Double {
        val hr = heartRate.toDouble()
        val w = weightKg.toDouble()
        val a = age.toDouble()
        val v = vo2max.toDouble()
        val kJPerMin = when (gender) {
            Gender.MALE ->
                if (v > 0.0)
                    -95.7735 + 0.271 * a + 0.394 * w + 0.404 * v + 0.634 * hr
                else
                    -55.0969 + 0.6309 * hr + 0.1988 * w + 0.2017 * a
            Gender.FEMALE ->
                if (v > 0.0)
                    -59.3954 + 0.274 * a + 0.103 * w + 0.380 * v + 0.450 * hr
                else
                    -20.4022 + 0.4472 * hr - 0.1263 * w + 0.074 * a
        }
        return (kJPerMin / 4.184).coerceAtLeast(0.0)
    }

    /** BMR по формуле Миффлина–Сан-Жеора (ккал/сутки) */
    fun bmr(): Double {
        val base = 10.0 * weightKg + 6.25 * heightCm - 5.0 * age
        return if (gender == Gender.MALE) base + 5 else base - 161
    }
}
