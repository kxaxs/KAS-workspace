package com.kas.pulse.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Формулы расхода энергии (2.15.0 — часть единой формулы калорий):
 * BMR Миффлина—Сан-Жеора, Keytel 2005 (с VO2max и без), плавный переход
 * «покой ↔ нагрузка» (порог ± 5, популяционный 90 или личный).
 *
 * Эталонные числа сверены с preview.html (браузерные тесты 2.15.0):
 * Keytel(150, муж 30 лет/70 кг/170 см, VO2 40) ≈ 12.236 ккал/мин.
 */
class UserProfileTest {

    private val male = UserProfile()   // 30 лет, 70 кг, 170 см, MALE, VO2max 40
    private val female = UserProfile(gender = UserProfile.Gender.FEMALE)

    @Test
    fun bmrMifflinMale() {
        // 10×70 + 6.25×170 − 5×30 + 5 = 1617.5 ккал/сутки
        assertEquals(1617.5, male.bmr(), 1e-9)
    }

    @Test
    fun bmrMifflinFemale() {
        // 10×70 + 6.25×170 − 5×30 − 161 = 1451.5 ккал/сутки
        assertEquals(1451.5, female.bmr(), 1e-9)
    }

    @Test
    fun restingPerMinuteIsBmrTimes125() {
        assertEquals(1617.5 / 1440.0 * 1.25, male.restingCaloriesPerMinute(), 1e-9)
    }

    @Test
    fun keytelWithVo2Male() {
        // kJ = −95.7735 + 0.271×30 + 0.394×70 + 0.404×40 + 0.634×150 → 12.236 ккал/мин
        assertEquals(12.236, male.caloriesPerMinute(150), 0.001)
    }

    @Test
    fun keytelWithoutVo2Male() {
        // kJ = −55.0969 + 0.6309×150 + 0.1988×70 + 0.2017×30 → 14.222 ккал/мин
        val noVo2 = male.copy(vo2max = 0f)
        assertEquals(14.222, noVo2.caloriesPerMinute(150), 0.001)
    }

    @Test
    fun keytelWithVo2Female() {
        // kJ = −59.3954 + 0.274×30 + 0.103×70 + 0.380×40 + 0.450×150 → 9.258 ккал/мин
        assertEquals(9.258, female.caloriesPerMinute(150), 0.001)
    }

    @Test
    fun belowThresholdIsPureRest() {
        // HR ≤ порог−5 — спортивная формула не применяется (в покое занижает)
        assertEquals(male.restingCaloriesPerMinute(), male.caloriesPerMinute(80), 1e-9)
        assertEquals(male.restingCaloriesPerMinute(), male.caloriesPerMinute(85), 1e-9)
    }

    @Test
    fun aboveThresholdIsPureSport() {
        // HR ≥ порог+5 (95) — чистый Keytel без интерполяции:
        // kJ = −43.9035 + 0.634×95 = 16.3265 → 3.902 ккал/мин
        assertEquals(3.902, male.caloriesPerMinute(95), 0.001)
    }

    @Test
    fun lerpMidpointAtThreshold() {
        // HR = порог (90) — середина перехода: rest + (Keytel(90) − rest)/2.
        // Keytel(90) = (−43.9035 + 0.634×90)/4.184 ≈ 3.145; rest ≈ 1.404 → ≈ 2.274
        assertEquals(2.274, male.caloriesPerMinute(90), 0.001)
    }

    @Test
    fun personalThresholdShiftsLerp() {
        // личный порог 100: HR 90 — уже покой (90 ≤ 100−5)
        assertEquals(male.restingCaloriesPerMinute(), male.caloriesPerMinute(90, 100), 1e-9)
        // HR 100 — середина перехода при личном пороге:
        // Keytel(100) = (−43.9035 + 0.634×100)/4.184 ≈ 4.660 → 1.404 + (4.660−1.404)/2 ≈ 3.032
        assertEquals(3.032, male.caloriesPerMinute(100, 100), 0.001)
    }
}
