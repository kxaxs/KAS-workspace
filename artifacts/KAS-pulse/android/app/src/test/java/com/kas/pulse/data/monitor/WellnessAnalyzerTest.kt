package com.kas.pulse.data.monitor

import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.monitor.WellnessAnalyzer.ActivityKind
import com.kas.pulse.data.monitor.WellnessAnalyzer.ActivitySeg
import com.kas.pulse.data.monitor.WellnessAnalyzer.Sleep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Классификация активности дня и калории по видам (2.14.x гейты + 2.15.0:
 * STR look-back 3 мин, источник движения 'c'/'d', motion-aware умеренная).
 *
 * Сценарии зеркалят браузерные тесты preview.html 2.15.0 — на тех же
 * синтетических данных ожидаются те же результаты (превью — эталон).
 */
class WellnessAnalyzerTest {

    private val profile = UserProfile()          // 30 лет, 70 кг, 170 см, VO2 40
    private val t0 = 1_700_000_000_000L          // фиксированная база времени

    // ── classifyActivity: каскад гейтов ─────────────────────────────────────

    @Test
    fun cadenceFirstWalkRun() {
        // каденс проверяется ПЕРВЫМ (2.14.4): шаги видны до подъёма ЧСС
        assertEquals(ActivityKind.WALK,
            WellnessAnalyzer.classifyActivity(70.0, 2.0, 60, 190, motAvg = 30.0, cadAvg = 100.0))
        assertEquals(ActivityKind.RUN,
            WellnessAnalyzer.classifyActivity(150.0, 3.0, 60, 190, motAvg = 60.0, cadAvg = 160.0))
        // границы: 80 — ходьба, 140 — ещё ходьба, 141 — бег
        assertEquals(ActivityKind.WALK,
            WellnessAnalyzer.classifyActivity(110.0, 3.0, 60, 190, motAvg = 30.0, cadAvg = 80.0))
        assertEquals(ActivityKind.WALK,
            WellnessAnalyzer.classifyActivity(110.0, 3.0, 60, 190, motAvg = 30.0, cadAvg = 140.0))
        assertEquals(ActivityKind.RUN,
            WellnessAnalyzer.classifyActivity(150.0, 3.0, 60, 190, motAvg = 30.0, cadAvg = 141.0))
    }

    @Test
    fun restVsMinimal() {
        // пульс около покоя (restBase+8): тихо — покой, движение — минимальная
        assertEquals(ActivityKind.REST,
            WellnessAnalyzer.classifyActivity(65.0, 2.0, 60, 190, motAvg = 5.0))
        assertEquals(ActivityKind.REST,
            WellnessAnalyzer.classifyActivity(68.0, 2.0, 60, 190, motAvg = null))
        assertEquals(ActivityKind.MINIMAL,
            WellnessAnalyzer.classifyActivity(65.0, 2.0, 60, 190, motAvg = 25.0))
    }

    @Test
    fun strGateSpikeRequired() {
        // скачок ≥ 25 + рваный SD ≥ 10 от 55% ЧССmax — силовая (2.14.9)
        assertEquals(ActivityKind.STR,
            WellnessAnalyzer.classifyActivity(115.0, 12.0, 60, 190, motAvg = 5.0, riseAmp = 30.0))
        // скачок 24 — гейт не пройден: даже рваный ритм без «подхода» — умеренная
        assertEquals(ActivityKind.MODERATE,
            WellnessAnalyzer.classifyActivity(115.0, 12.0, 60, 190, motAvg = 5.0, riseAmp = 24.0))
        // ровный высокий пульс без скачков — высокая (вело/эллипс)
        assertEquals(ActivityKind.HIGH,
            WellnessAnalyzer.classifyActivity(140.0, 4.0, 60, 190, motAvg = 5.0))
    }

    @Test
    fun strGateSawQuietOnly() {
        // скачок 25 + «пила» 1.5 уд/с при тишине — силовая (SD < 10)
        assertEquals(ActivityKind.STR,
            WellnessAnalyzer.classifyActivity(115.0, 5.0, 60, 190, motAvg = 5.0, riseSlope = 1.5, riseAmp = 25.0))
        // «пила» при заметном движении (телефон в руке) — не силовая
        assertEquals(ActivityKind.MODERATE,
            WellnessAnalyzer.classifyActivity(115.0, 5.0, 60, 190, motAvg = 25.0, riseSlope = 1.5, riseAmp = 25.0))
        // канала движения нет — ветка «тихо» проходит (мотAvg == null)
        assertEquals(ActivityKind.STR,
            WellnessAnalyzer.classifyActivity(115.0, 5.0, 60, 190, riseSlope = 1.5, riseAmp = 25.0))
    }

    @Test
    fun belowHalfMax() {
        assertEquals(ActivityKind.MODERATE,
            WellnessAnalyzer.classifyActivity(80.0, 5.0, 60, 190))            // нет канала
        assertEquals(ActivityKind.MINIMAL,
            WellnessAnalyzer.classifyActivity(76.0, 5.0, 60, 190, motAvg = 10.0))  // тихо, близко к покою
        assertEquals(ActivityKind.MODERATE,
            WellnessAnalyzer.classifyActivity(85.0, 5.0, 60, 190, motAvg = 10.0))  // далеко от покоя
    }

    // ── activitySegments: STR look-back и гистерезис ────────────────────────

    /** Силовой день: spike-окно (подход 100→140) + 6 окон спада/плато. */
    private fun strengthDay(): List<Pair<Long, Int>> {
        val pts = mutableListOf<Pair<Long, Int>>()
        listOf(100, 110, 120, 130, 140, 140)
            .forEachIndexed { k, v -> pts.add(t0 + k * 10_000L to v) }
        listOf(130, 125, 120, 118, 115, 112, 118, 116, 114, 113, 112, 111, 115, 114, 113, 112, 111, 110)
            .forEachIndexed { k, v -> pts.add(t0 + (6 + k) * 10_000L to v) }
        for (k in 24..41) pts.add(t0 + k * 10_000L to 110)
        return pts
    }

    @Test
    fun strLookbackKeepsBlockContinuous() {
        val (segs, raw) = WellnessAnalyzer.activitySegments(
            strengthDay(), 60, 190, null,
            motFn = { 5 }, motSrcFn = { 'd' }
        )
        // окна 1–3 в пределах 3 мин после подхода — STR (как в браузерном
        // тесте превью); окно 4 (190 с > 180 с) — уже нет; последнее окно
        // гистерезис оставляет MODERATE (подтверждение 2 окнами)
        assertEquals(
            listOf("STR", "STR", "STR", "STR", "STR", "MODERATE", "MODERATE"),
            segs.map { it.type.name }
        )
        // движение окна агрегируется: средний уровень + преобладающий источник
        assertEquals(5.0, segs[0].motAvg!!, 1e-9)
        assertEquals('d', segs[0].motSrc)
        // «Сейчас» — сырой хвост до гистерезиса (быстрая реакция)
        assertEquals(ActivityKind.MODERATE, raw?.type)
    }

    @Test
    fun lookbackDoesNotConvertCadenceWindows() {
        val pts = mutableListOf<Pair<Long, Int>>()
        listOf(100, 110, 120, 130, 140, 140)
            .forEachIndexed { k, v -> pts.add(t0 + k * 10_000L to v) }
        for (k in 6..11) pts.add(t0 + k * 10_000L to 115)
        val (segs, _) = WellnessAnalyzer.activitySegments(
            pts, 60, 190, null,
            motFn = { 5 },
            cadFn = { ts -> if (ts >= t0 + 60_000L) 100 else null }
        )
        // человек пошёл — это ходьба, а не «отдых между подходами»
        assertEquals(listOf("STR", "WALK"), segs.map { it.type.name })
    }

    @Test
    fun lookbackDoesNotConvertRest() {
        val pts = mutableListOf<Pair<Long, Int>>()
        listOf(100, 110, 120, 130, 140, 140)
            .forEachIndexed { k, v -> pts.add(t0 + k * 10_000L to v) }
        for (k in 6..11) pts.add(t0 + k * 10_000L to 65)   // около покоя
        val (segs, _) = WellnessAnalyzer.activitySegments(pts, 60, 190, null)
        assertEquals(listOf("STR", "REST"), segs.map { it.type.name })
    }

    @Test
    fun sleepOverridesLookback() {
        val sleep = Sleep(
            startMs = t0 - 60_000L, endMs = t0 + 500_000L, durationMs = 560_000L,
            avgBpm = 55, deepPct = 20, remPct = 20,
            deepMs = 100_000L, lightMs = 250_000L, remMs = 100_000L,
            wakeMs = 50_000L, wakeCount = 1
        )
        val (segs, _) = WellnessAnalyzer.activitySegments(strengthDay(), 60, 190, sleep)
        assertEquals(7, segs.size)
        assertTrue(segs.all { it.type == ActivityKind.SLEEP })
    }

    @Test
    fun hysteresisRiseImmediateFallConfirmed() {
        val pts = mutableListOf<Pair<Long, Int>>()
        for (k in 0..5) pts.add(t0 + k * 10_000L to 115)      // W0: ходьба (каденс)
        for (k in 6..11) pts.add(t0 + k * 10_000L to 140)     // W1: высокая
        for (k in 12..17) pts.add(t0 + k * 10_000L to 115)    // W2: умеренная → фильтр «высокая»
        for (k in 18..23) pts.add(t0 + k * 10_000L to 115)    // W3: умеренная → подтверждена
        val (segs, raw) = WellnessAnalyzer.activitySegments(
            pts, 60, 190, null,
            cadFn = { ts -> if (ts < t0 + 60_000L) 100 else null }
        )
        assertEquals(listOf("WALK", "HIGH", "HIGH", "MODERATE"), segs.map { it.type.name })
        assertEquals(ActivityKind.MODERATE, raw?.type)
    }

    @Test
    fun motionSourceDominantVote() {
        val pts = (0..5).map { k -> t0 + k * 10_000L to 110 }
        val (segs, _) = WellnessAnalyzer.activitySegments(
            pts, 60, 190, null,
            motFn = { 5 },
            motSrcFn = { ts -> if (ts < t0 + 40_000L) 'c' else 'd' }   // 4 × 'c', 2 × 'd'
        )
        val s = segs.single()
        assertEquals('c', s.motSrc)
        assertEquals(5.0, s.motAvg!!, 1e-9)
        assertEquals(ActivityKind.MODERATE, s.type)   // 110/190 = 0.58
    }

    // ── activityKcalPerMin (2.15.0) ─────────────────────────────────────────

    private fun seg(type: ActivityKind, avg: Double, motAvg: Double? = null, motSrc: Char? = null) =
        ActivitySeg(t0, 60_000L, avg, type, motAvg, motSrc)

    @Test
    fun moderateKcalDependsOnMotionAndSource() {
        val bmrMin = profile.bmr() / 1440.0
        val full = profile.caloriesPerMinute(110)   // ≈ 6.175 ккал/мин
        // движение > 15 — всегда полный Keytel
        assertEquals(full, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.MODERATE, 110.0, motAvg = 30.0, motSrc = 'd'), profile), 1e-9)
        // тихо + датчик на теле ('c') — 2.0 МЕТ: стресс/жара не «наедают»
        assertEquals(bmrMin * 2.0, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.MODERATE, 110.0, motAvg = 5.0, motSrc = 'c'), profile), 1e-9)
        // тихо + телефон ('d') — Keytel с капом 4.3 МЕТ
        assertEquals(bmrMin * 4.3, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.MODERATE, 110.0, motAvg = 5.0, motSrc = 'd'), profile), 1e-9)
        // канала нет — тоже кап (источник недостоверен)
        assertEquals(bmrMin * 4.3, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.MODERATE, 110.0), profile), 1e-9)
        // кап срабатывает только когда Keytel выше него
        assertEquals(profile.caloriesPerMinute(96), WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.MODERATE, 96.0, motAvg = 5.0, motSrc = 'd'), profile), 1e-9)
    }

    @Test
    fun otherKindsKcal() {
        val bmrMin = profile.bmr() / 1440.0
        val rest = profile.restingCaloriesPerMinute()
        assertEquals(bmrMin, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.SLEEP, 55.0), profile), 1e-9)
        assertEquals(rest, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.REST, 62.0), profile), 1e-9)
        assertEquals(bmrMin * 1.8, WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.MINIMAL, 70.0), profile), 1e-9)
        assertEquals(profile.caloriesPerMinute(150), WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.RUN, 150.0), profile), 1e-9)
        assertEquals(profile.caloriesPerMinute(140), WellnessAnalyzer.activityKcalPerMin(
            seg(ActivityKind.HIGH, 140.0), profile), 1e-9)
        // силовая — единая формула 2.15.0: rest + (Keytel − rest) × 0.55
        val base = profile.caloriesPerMinute(120)
        assertEquals(rest + (base - rest) * WorkoutTypes.STR_FACTOR,
            WellnessAnalyzer.activityKcalPerMin(seg(ActivityKind.STR, 120.0), profile), 1e-9)
    }

    // ── Канал движения: ближайший сэмпл ±15 с ───────────────────────────────

    @Test
    fun motionAtNearestWithin15s() {
        val f = WellnessAnalyzer.motionAt(listOf(0L, 10_000L, 20_000L), listOf(5, 50, 90))!!
        assertEquals(5, f(1_000L))
        assertEquals(50, f(9_000L))
        assertEquals(90, f(30_000L))    // граница: +10 с от последнего
        assertNull(f(40_000L))          // > +15 с — канала нет
        assertNull(f(-20_000L))
        assertNull(WellnessAnalyzer.motionAt(emptyList(), emptyList()))
    }

    @Test
    fun motionSrcAtNearest() {
        // размеры не совпадают (старые записи) — канал недостоверен
        assertNull(WellnessAnalyzer.motionSrcAt(listOf(0L, 10_000L), listOf('c')))
        val f = WellnessAnalyzer.motionSrcAt(listOf(0L, 10_000L), listOf('c', 'd'))!!
        assertEquals('c', f(0L))
        assertEquals('d', f(10_000L))
        assertNull(f(60_000L))
    }

    // ── Агрегаты ─────────────────────────────────────────────────────────────

    @Test
    fun rollingMinAvgRobust() {
        // меньше 6 точек — базы покоя нет
        assertNull(WellnessAnalyzer.rollingMinAvg(listOf(0L, 1L, 2L), listOf(60, 61, 62)))
        // 12 мин: 6 мин покоя (70) + 6 мин нагрузки (120) → минимум 70
        val times = (0 until 12).map { it * 60_000L }
        val bpms = listOf(70, 70, 70, 70, 70, 70, 120, 120, 120, 120, 120, 120)
        assertEquals(70, WellnessAnalyzer.rollingMinAvg(times, bpms))
    }
}
