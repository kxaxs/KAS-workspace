package com.kas.pulse.data.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Классификация типа тренировки и калории по типу (2.15.0 — единая формула:
 * аэро/смешанная — полный Keytel по средним окон, силовая — rest +
 * (Keytel − rest) × 0.55; идентично живому счёту MainViewModel).
 *
 * Сценарии зеркалят браузерные тесты preview.html 2.15.0:
 * «пила» 95↔150 — силовая, пик ≥ 90% ЧССmax — HIIT/смешанная,
 * блоки 120/150 — смешанная, ровный — аэробная.
 */
class WorkoutTypesTest {

    private fun samples(pattern: (Int) -> Int, count: Int, stepMs: Long = 1000L, t0: Long = 0L) =
        (0 until count).map { k -> HeartRateSample(timestampMs = t0 + k * stepMs, bpm = pattern(k)) }

    /** «Пила» подход-отдых: lo → hi шагами 15, период ~ (hi-lo)/15×2 точек. */
    private fun sawSamples(
        total: Int,
        lo: Int = 95,
        hi: Int = 150,
        stepMs: Long = 10_000L
    ): List<HeartRateSample> {
        var v = lo
        var up = true
        return (0 until total).map { k ->
            val bpm = v
            v = if (up) minOf(v + 15, hi) else maxOf(v - 15, lo)
            if (v >= hi) up = false
            if (v <= lo) up = true
            HeartRateSample(timestampMs = k * stepMs, bpm = bpm)
        }
    }

    // ── 2-минутные окна ──────────────────────────────────────────────────────

    @Test
    fun windowsSplit() {
        val w = WorkoutTypes.windows(samples({ 140 }, 360))   // 6 мин @1 Гц
        assertEquals(3, w.size)
        w.forEach {
            assertEquals(140.0, it.avg, 1e-9)
            assertEquals(0.0, it.sd, 1e-9)
            assertEquals(120_000L, it.ms)
        }
    }

    @Test
    fun windowsNeedFourPoints() {
        assertTrue(WorkoutTypes.windows(samples({ 140 }, 3)).isEmpty())
    }

    @Test
    fun windowDurationCappedAtPause() {
        // 4 мин работы, пауза 6 мин, ещё 2 мин: пауза не оплачивается —
        // длительность окна упирается в WIN_MS
        val a = samples({ 140 }, 240)
        val b = samples({ 100 }, 120, t0 = 600_000L)
        val w = WorkoutTypes.windows(a + b)
        assertEquals(3, w.size)
        assertEquals(120_000L, w[0].ms)
        assertEquals(120_000L, w[1].ms)   // следующая точка через 8 мин → кап
        assertEquals(120_000L, w[2].ms)   // последнее окно: last+1000−t0
        assertEquals(100.0, w[2].avg, 1e-9)
    }

    // ── Автолёт типа ─────────────────────────────────────────────────────────

    @Test
    fun detectAeroSteady() {
        // ровный пульс 150/151: SD окон ~0.5, разброс средних ~0
        assertEquals(
            WorkoutTypes.Kind.AERO,
            WorkoutTypes.detect(samples({ k -> 150 + (k % 2) }, 480), null)
        )
    }

    @Test
    fun detectStrByRaggedWindows() {
        // пила 95↔150: SD внутри окон ~20 ≥ 10, пик 150 < 90% ЧССmax (171)
        assertEquals(
            WorkoutTypes.Kind.STR,
            WorkoutTypes.detect(sawSamples(48), null)
        )
    }

    @Test
    fun detectMixedByNearMaxPeak() {
        // пила 120↔185: пик ≥ 0.9×190 = 171 — околомаксимальные спринты
        assertEquals(
            WorkoutTypes.Kind.MIXED,
            WorkoutTypes.detect(sawSamples(48, lo = 120, hi = 185), null)
        )
    }

    @Test
    fun detectMixedByBlocks() {
        // блоки 2 мин: 120 / 150 / 120 — внутри окон ровно, между — разброс 14
        assertEquals(
            WorkoutTypes.Kind.MIXED,
            WorkoutTypes.detect(samples({ k -> if ((k / 120) % 2 == 0) 120 else 150 }, 360), null)
        )
    }

    @Test
    fun detectShortWorkoutIsAero() {
        // 2 окна < MIN_WINS=3 — уверенного автолёта нет, дефолт аэробная
        assertEquals(
            WorkoutTypes.Kind.AERO,
            WorkoutTypes.detect(sawSamples(24), null)
        )
    }

    // ── Калории по типу (единая формула 2.15.0) ─────────────────────────────

    @Test
    fun calcKcalAeroFullKeytel() {
        val s = samples({ 150 }, 360)          // 6 мин, 3 окна по 2 мин
        val p = UserProfile()
        val rate = p.caloriesPerMinute(150, UserProfile.HR_REST_THRESHOLD)
        assertEquals(rate * 6.0, WorkoutTypes.calcKcal(s, WorkoutTypes.Kind.AERO, null, 90), 1e-6)
        // смешанная — та же полная пульсовая оценка (формула линейна по ЧСС)
        assertEquals(rate * 6.0, WorkoutTypes.calcKcal(s, WorkoutTypes.Kind.MIXED, null, 90), 1e-6)
    }

    @Test
    fun calcKcalStrIs55PercentBonus() {
        val s = samples({ 150 }, 360)
        val p = UserProfile()
        val rate = p.caloriesPerMinute(150, UserProfile.HR_REST_THRESHOLD)
        val rest = p.restingCaloriesPerMinute()
        val str = WorkoutTypes.calcKcal(s, WorkoutTypes.Kind.STR, null, 90)
        assertEquals((rest + (rate - rest) * WorkoutTypes.STR_FACTOR) * 6.0, str, 1e-6)
        assertTrue(str < WorkoutTypes.calcKcal(s, WorkoutTypes.Kind.AERO, null, 90))
    }

    @Test
    fun calcKcalEmptyIsZero() {
        assertEquals(0.0, WorkoutTypes.calcKcal(emptyList(), WorkoutTypes.Kind.AERO, null, 90), 1e-9)
    }

    @Test
    fun calcKcalShortSingleEstimate() {
        // 3 точки (< 4) — окон нет: одна оценка по среднему за 2 мин
        val s = listOf(
            HeartRateSample(timestampMs = 0L, bpm = 150),
            HeartRateSample(timestampMs = 60_000L, bpm = 150),
            HeartRateSample(timestampMs = 120_000L, bpm = 150)
        )
        assertEquals(
            UserProfile().caloriesPerMinute(150) * 2.0,
            WorkoutTypes.calcKcal(s, WorkoutTypes.Kind.AERO, null, 90),
            1e-6
        )
    }

    // ── Блоки, зоны, интенсивность ──────────────────────────────────────────

    @Test
    fun blocksSquareWave() {
        // меандр 40 с / 40 с: 150 ↔ 100, порог p10+0.55×(p90−p10) = 127.5
        val s = samples({ k -> if ((k / 40) % 2 == 0) 150 else 100 }, 160)
        val b = WorkoutTypes.blocks(s, 30_000L)
        assertEquals(2, b.blocks)
        assertEquals(80_000L, b.highMs)
        assertEquals(80_000L, b.lowMs)
    }

    @Test
    fun zoneSharesAllInZone3() {
        // 140 при ЧССmax 190: границы 95/114/133/152/171 — целиком зона 3
        val sh = WorkoutTypes.zoneShares(samples({ 140 }, 360), null, 0L)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 1.0, 0.0, 0.0), sh, 1e-9)
    }

    @Test
    fun intensity10Zone3IsSix() {
        val v = WorkoutTypes.intensity10(samples({ 140 }, 360), null, 0L)!!
        assertEquals(6.0, v, 1e-9)
        assertEquals("умеренная", WorkoutTypes.intensityLabel(v))
        // меньше двух замеров — оценивать нечего
        assertNull(WorkoutTypes.intensity10(samples({ 140 }, 1), null, 0L))
    }

    @Test
    fun maxHrAndZoneRange() {
        assertEquals(190, WorkoutTypes.maxHrOf(null))
        assertEquals(170, WorkoutTypes.maxHrOf(UserProfile(age = 50)))
        assertEquals(95..114, WorkoutTypes.zoneRange(null, 0))
        assertEquals(171..190, WorkoutTypes.zoneRange(null, 4))  // зона 5 — до ЧССmax
    }

    @Test
    fun kindOfSavedKey() {
        assertEquals(WorkoutTypes.Kind.AERO, WorkoutTypes.Kind.of("aero"))
        assertEquals(WorkoutTypes.Kind.STR, WorkoutTypes.Kind.of("str"))
        assertNull(WorkoutTypes.Kind.of(null))     // старые записи
        assertNull(WorkoutTypes.Kind.of(""))
        assertNull(WorkoutTypes.Kind.of("bogus"))
    }
}
