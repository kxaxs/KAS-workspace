package com.kas.pulse.data.monitor

import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.prefs.ReadinessTestStore
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Анализ суточных записей мониторинга: сон с фазами, пульс покоя, HRV за сон,
 * стресс, готовность к следующей тренировке, виды активности дня с калориями.
 * Алгоритмы идентичны превью (preview.html) — «эталонной» реализации.
 *
 * Сон определяет автомат состояний sleepMachine (Active → Resting →
 * Candidate → Asleep) по трём уликам: HRV-приоритет (RMSSD/SDNN из
 * RR-интервалов, «экранный» уровень — жёсткое вето), плато пульса
 * (микро-всплески бодрствования против монотонности сна) и тренд
 * снижения за 15–75 мин. Засыпание требует выдержки 25 мин ночью /
 * 35 днём (циркадный контекст, окно сна — из профиля, по умолчанию
 * 22:00–11:00), старт сна ретроспективно смещается к входу в Candidate.
 * Пробуждение ≥ 3 мин или «экранный» HRV ≥ 5 мин; микро-всплески ≤ 2 мин
 * прощаются. Главный сон — эпизод с лучшей оценкой «длительность × доля
 * ночи», напы — прочие эпизоды в бодрствующей части дня (20–90 мин).
 *
 * Фазы сна по пульсу (граница — порог = база + отступ, личный или +8):
 * глубокий ≤ порог−5; быстрый (REM) — у порога
 * (≥ порог−2, включая пограничные значения до порога+2); лёгкий — между.
 * Пробуждение — отрезок выше порога с запасом (> порог+2, ≥ 1 мин),
 * затяжной пограничный подъём (≥ 1,5 мин) или разрыв записи ≥ 2 мин.
 *
 * Виды активности: скользящие 1-минутные окна без перекрытия (разрыв
 * > 10 мин — новое окно, ≥ 4 точек). Метрика окна — средний пульс,
 * стандартное отклонение (SD устойчив к шагу записи и джиттеру),
 * уровень движения и каденс каскада (нагрудник RSCS → шагомер
 * телефона → кардио-эвристика): покой ≤ база+8 без движения;
 * минимальная — пульс около покоя при лёгком движении; умеренная —
 * выше покоя, неритмично или без движения; ходьба — каденс 80–140
 * (или ровный пульс 45–65% с движением); бег — каденс > 140 при
 * ровном ритме; высокая — ровное высокое кардио без шагового
 * движения (вело/эллипс); силовая — скачки пульса ≥ 25 уд/мин (гейт
 * 2.14.7: подход–отдых) плюс рваный ритм (SD ≥ 10) от 55% либо «пила»
 * dHR/dt ≥ 1.2 уд/с при тишине (телефон лежит). Окна отдыха между
 * подходами (≤ 3 мин после окна со скачком, без каденса, пульс выше
 * покоя) — тоже силовая (look-back 2.15.0): блок непрерывный.
 * Автосессии фона: непрерывный блок одного вида ≥ 6 мин (перерывы
 * ≤ 2 мин склеиваются) ретроспективно попадает в дневной журнал;
 * поверх ручных тренировок не создаётся.
 * Калории: покой/сон — BMR, минимальная ~1.8 МЕТ; умеренная (2.15.0) —
 * по достоверности «тишины»: с движением — по пульсу (Keytel), тихая
 * при датчике на теле ~2.0 МЕТ, тихая по телефону (может лежать
 * отдельно) — Keytel с капом ~4.3 МЕТ; ходьба/бег/высокая — пульсовая
 * формула, силовая — 55% надбавки.
 *
 * Готовность 0–100: сон 40%, пульс покоя 25%, HRV 25%, вчерашняя
 * тренировочная нагрузка 10%. Стресс 0–100 — по отклонению HRV от базы.
 *
 * Заключение по состоянию (buildConclusion): уровень зелёный/жёлтый/
 * красный по тревожным признакам — сон < 5,5/7 ч, мало глубокой фазы,
 * ≥ 3 пробуждений, пульс покоя выше базы на 4/7, стресс ≥ 60/75,
 * активности < 20 мин; факты из данных + рекомендации по улучшению.
 */
object WellnessAnalyzer {

    // ── Виды активности ──────────────────────────────────────────────────────

    enum class ActivityKind(val label: String, val icon: String, val color: Int) {
        REST("Покой", "🛋️", 0xFF90A4AE.toInt()),
        MINIMAL("Минимальная", "🐢", 0xFF4CAF50.toInt()),
        MODERATE("Умеренная", "🐇", 0xFFFFEB3B.toInt()),
        WALK("Ходьба", "🚶", 0xFF4FC3F7.toInt()),
        RUN("Бег", "🏃", 0xFF9C27B0.toInt()),
        HIGH("Высокая", "🐎", 0xFFF44336.toInt()),
        STR("Силовая", "🏋️", 0xFFFF7043.toInt()),
        SLEEP("Сон", "😴", 0xFF1A237E.toInt()),
        /** Кандидат сна по автомату состояний: засыпание ещё не подтверждено. */
        DROWSE("Дремота", "😪", 0xFF2196F3.toInt())
    }

    /** Отрезок активности (окно классификации). */
    data class ActivitySeg(
        val startMs: Long,
        val durationMs: Long,
        val avgBpm: Double,
        val type: ActivityKind,
        /** Средний уровень движения окна (null — данных канала нет). */
        val motAvg: Double? = null,
        /** Преобладающий источник движения: 'c' — датчик на теле, 'd' — телефон. */
        val motSrc: Char? = null
    )

    /** Итог по виду за день: суммарное время и калории. */
    data class ActivityAgg(
        val type: ActivityKind,
        val durationMs: Long,
        val kcal: Double
    )

    /**
     * Автосессия фона: подтверждённая непрерывная активность одного вида
     * (гистерезис ~6 мин), начало записано ретроспективно — от фактического
     * старта блока, а не от момента подтверждения. Поверх ручной тренировки
     * не создаётся (её тип и данные — абсолютный приоритет).
     */
    data class AutoSession(
        val type: ActivityKind,
        val startMs: Long,
        val endMs: Long,
        val durationMs: Long,
        val avgBpm: Int
    )

    // ── Заключение и рекомендации ────────────────────────────────────────────

    /** Уровень состояния организма: зелёный / жёлтый / красный. */
    enum class ConLevel { GOOD, WARN, BAD }

    /** Строка заключения: иконка + текст. */
    data class ConItem(val ico: String, val text: String)

    /**
     * Заключение по текущему состоянию: уровень, заголовок, факты из
     * данных и рекомендации по улучшению. Правила идентичны
     * buildConclusion превью (preview.html).
     */
    data class Conclusion(
        val level: ConLevel,
        val title: String,
        val sub: String,
        val facts: List<ConItem>,
        val advice: List<ConItem>
    )

    // ── Кардиоскрининг ───────────────────────────────────────────────────────

    /** Состояние проверки скрининга: норма / внимание / флаг / нет данных. */
    enum class ScrState { OK, WARN, FLAG, NODATA }

    /** Одна проверка кардиоскрининга (красные флаги покоя и восстановления). */
    data class ScreenItem(
        val ico: String,
        val name: String,
        val value: String,
        val state: ScrState,
        val note: String
    )

    // ── Фазы сна ─────────────────────────────────────────────────────────────

    enum class SleepPhase(val label: String, val color: Int) {
        DEEP("Глубокий", 0xFF3F51B5.toInt()),
        LIGHT("Лёгкий", 0xFF7986CB.toInt()),
        REM("Быстрый (REM)", 0xFFAB47BC.toInt()),
        WAKE("Пробуждение", 0xFFFFB300.toInt())
    }

    data class Sleep(
        val startMs: Long,
        val endMs: Long,
        val durationMs: Long,
        val avgBpm: Int,
        /** Доля глубокого сна по времени, %. */
        val deepPct: Int,
        /** Доля быстрой фазы (REM) по времени, %. */
        val remPct: Int,
        val deepMs: Long,
        val lightMs: Long,
        val remMs: Long,
        val wakeMs: Long,
        val wakeCount: Int,
        /** Латентность засыпания: от входа в Candidate до подтверждения Asleep, мс. */
        val latencyMs: Long = 0
    )

    /** Дневной сон: отрезок низкого пульса днём (≥ 20 мин, вне ночного сна). */
    data class Nap(
        val startMs: Long,
        val endMs: Long,
        val durationMs: Long,
        val avgBpm: Int
    )

    /** Компонент оценки качества сна: под-оценка 0–100 и пояснение «почему». */
    data class QPart(
        val key: String,
        val label: String,
        val weight: Int,
        val score: Int,
        val note: String
    )

    /** Оценка качества сна 1–100: вердикт и разбор по компонентам. */
    data class SleepQuality(
        val score: Int,
        val verdict: String,
        val parts: List<QPart>
    )

    data class Result(
        /** Полночь анализируемого дня (для навигации по дням). */
        val dayMs: Long,
        /** Анализируемый день — сегодня (живые данные) или прошедший. */
        val isToday: Boolean,
        val threshold: Int,
        val sleep: Sleep?,
        /** Качество сна 1–100 с разбором «почему такая оценка». */
        val sleepQuality: SleepQuality?,
        /** Дневной сон — отрезки ≥ 20 мин вне ночного сна. */
        val naps: List<Nap>,
        val restingHr: Int?,
        val hrvMs: Int?,
        val readiness: Int,
        val verdict: String,
        val stress: Int?,
        val recordedMin: Int?,
        val dayKcal: Int?,
        /** Виды активности сегодня (сортировка по убыванию времени). */
        val activities: List<ActivityAgg>,
        /** Таймлайн отрезков активности за день (для полосы и диаграммы). */
        val timeline: List<ActivitySeg>,
        /** Автосессии фона: подтверждённый гистерезисом блок; с 2.14.0 в
         *  окне мониторинга не показываются (расчёт сохранён). */
        val autoSessions: List<AutoSession> = emptyList(),
        /** Ккал/мин по отрезкам таймлайна (индексы совпадают) — для луп. */
        val segKcalPerMin: List<Double> = emptyList(),
        val actFromMs: Long?,
        val actToMs: Long?,
        /** Последнее классифицированное окно — «сейчас». */
        val currentActivity: ActivitySeg?,
        /** Точки ночи в границах сна — для ночной диаграммы. */
        val nightPoints: List<Pair<Long, Int>>,
        /** Точки пульса за сегодня — для суточной диаграммы. */
        val dayPoints: List<Pair<Long, Int>>,
        /** Заключение по состоянию + рекомендации (низ окна мониторинга). */
        val conclusion: Conclusion?,
        /** Кардиоскрининг: 5 проверок красных флагов (покой, non-dipping,
         *  HRR, дыхательный тест, регулярность ритма). */
        val screening: List<ScreenItem> = emptyList()
    )

    private val WIN_5MIN_MS = 5 * 60_000L
    private val NAP_MIN_MS = 20 * 60_000L       // эпизод сна/напы ≥ 20 мин
    private val SLEEP_MARGIN_BPM = 8
    private val DEEP_MARGIN_BPM = 5
    private val REM_MARGIN_BPM = 2      // REM: пульс в пределах порог−2 .. порог+2
    private val WAKE_MARGIN_BPM = 2     // пробуждение: выше порога с запасом

    // Окна классификации активности (2.14.4: 60 с вместо 120 — реакция
    // на смену типа активности вдвое быстрее)
    private val ACT_WIN_MS = 60_000L        // окно 1 минута
    private val ACT_GAP_MS = 600_000L       // разрыв > 10 мин — новое окно
    private val ACT_MIN_POINTS = 4
    // Кап вклада промежутка между точками в фазы сна — не связан с окном
    // классификации активности (сохраняет прежнюю 2-мин семантику, 2.14.4)
    private val SLEEP_DT_CAP_MS = 120_000L

    private val WAKE_MIN_MS = 60_000L       // пробуждение ≥ 1 мин
    private val WAKE_BORDERLINE_MS = 90_000L  // затяжной пограничный подъём
    private val GAP_WAKE_MS = 120_000L      // разрыв записи ≥ 2 мин — пробуждение

    // ── Канал движения (акселерометр) ─────────────────────────────────────────
    // Уровень 0–100 (RMS ускорения, нормировано): <10 — тишина, 10–25 —
    // шевеления, >25 — активное движение. Данные есть — алгоритмы их
    // используют, нет — работают по пульсу, как раньше. Зеркально preview.html.
    private val MOT_SLEEP_MAX = 25     // выше — точка не «сонная» (сон = тихо + низкий пульс)
    private val MOT_QUIET_MAX = 15     // выше при низком пульсе — не «покой», а минимальная

    // ── Каденс каскада и автосессии фона (2.13.0) ─────────────────────────────
    // Каденс (шаги/мин) с источника движения: ходьба 80–140, бег > 140
    // (ходьба и бег определяются ТОЛЬКО каденсом, 2.14.0).
    // «Пила» силовой: подъём dHR/dt ≥ 1.2 уд/с при тихом движении.
    private val CAD_WALK_MIN = 80
    private val CAD_RUN_MIN = 140
    private val HR_RISE_SAW = 1.2
    // Силовая (2.14.7) — только при скачках пульса ≥ 25 уд/мин: подход
    // всегда разгоняет ЧСС на десятки ударов; ровное высокое кардио без
    // скачков — не силовая, даже «рваное» по SD
    private val HR_SPIKE_AMP = 25.0
    // STR look-back (2.15.0): окна отдыха между подходами — тоже силовая
    // (непрерывный блок): окно MODERATE/HIGH в пределах 3 мин после окна со
    // скачком конвертируется в STR; «часы» двигает только настоящее STR-окно
    private val STR_LOOKBACK_MS = 180_000L
    // Умеренная (2.15.0): тихое окно при датчике на теле — 2.0 МЕТ; тихое по
    // телефону (может лежать отдельно) / без источника — Keytel с капом
    // 4.3 МЕТ (~5 ккал/мин при 70 кг)
    private val MODERATE_QUIET_MET = 2.0
    private val MODERATE_QUIET_CAP_MET = 4.3
    // Автосессии: гистерезис подтверждения 5–10 мин, склейка коротких
    // перерывов (светофор); поверх ручной тренировки не создаются
    private val AUTO_SESSION_MIN = 6             // минут непрерывности до подтверждения
    private val AUTO_SESSION_GAP_MS = 120_000L   // перерыв внутри блока (светофор/привал)
    private val AUTO_SESSION_TYPES = setOf(
        ActivityKind.WALK, ActivityKind.RUN, ActivityKind.HIGH, ActivityKind.STR
    )

    /** Час суток (локальный) по абсолютному времени. */
    private fun hourOfDay(t: Long): Int {
        val off = TimeZone.getDefault().getOffset(t).toLong()
        return (((t + off) / 3_600_000L) % 24L).toInt()
    }

    /** Уровень движения в момент ts: ближайший сэмпл канала ±15 с, иначе null. */
    fun motionAt(motTimes: List<Long>, motLevels: List<Int>): ((Long) -> Int?)? {
        if (motTimes.isEmpty()) return null
        return { ts: Long ->
            if (ts < motTimes.first() - 15_000L || ts > motTimes.last() + 15_000L) {
                null
            } else {
                var lo = 0
                var hi = motTimes.size - 1
                while (lo < hi) {
                    val mid = (lo + hi) / 2
                    if (motTimes[mid] < ts) lo = mid + 1 else hi = mid
                }
                val dc = Math.abs(motTimes[lo] - ts)
                val prevTs = if (lo > 0) motTimes[lo - 1] else null
                val dp = prevTs?.let { Math.abs(it - ts) } ?: Long.MAX_VALUE
                if (prevTs != null && dp < dc) motLevels[lo - 1] else motLevels[lo]
            }
        }
    }

    /**
     * Источник сэмплов движения в момент ts ('c' — датчик на теле, 'd' —
     * телефон): ближайший сэмпл ±15 с, иначе null (2.15.0). Пустой список
     * источников (старые записи) — null: калории считают источник недостоверным.
     */
    fun motionSrcAt(motTimes: List<Long>, motSources: List<Char>): ((Long) -> Char?)? {
        if (motTimes.isEmpty() || motSources.size != motTimes.size) return null
        return { ts: Long ->
            if (ts < motTimes.first() - 15_000L || ts > motTimes.last() + 15_000L) {
                null
            } else {
                var lo = 0
                var hi = motTimes.size - 1
                while (lo < hi) {
                    val mid = (lo + hi) / 2
                    if (motTimes[mid] < ts) lo = mid + 1 else hi = mid
                }
                val dc = Math.abs(motTimes[lo] - ts)
                val prevTs = if (lo > 0) motTimes[lo - 1] else null
                val dp = prevTs?.let { Math.abs(it - ts) } ?: Long.MAX_VALUE
                if (prevTs != null && dp < dc) motSources[lo - 1] else motSources[lo]
            }
        }
    }

    // ── Агрегаты (используются и компактором MonitorStore) ────────────────────

    /** Минимум из 5-минутных средних — робастная оценка пульса покоя. */
    fun rollingMinAvg(times: List<Long>, bpms: List<Int>, winMs: Long = WIN_5MIN_MS): Int? {
        if (times.size < 6) return null
        var min = Double.MAX_VALUE
        var i = 0
        while (i < times.size) {
            val t0 = times[i]
            var sum = 0.0
            var n = 0
            while (i < times.size && times[i] - t0 < winMs) {
                sum += bpms[i]
                n++
                i++
            }
            if (n >= 3) min = minOf(min, sum / n)
        }
        if (min == Double.MAX_VALUE) return null
        return min.toInt()
    }

    fun meanRmssd(rmssds: List<Int>): Int? {
        if (rmssds.isEmpty()) return null
        return (rmssds.sum() / rmssds.size.toDouble()).toInt()
    }

    /**
     * «Улика» ночи для персональной калибровки (PersonalModel): средний
     * пульс сна и ночной минимум 5-мин средних по собственным точкам дня
     * (полночная часть сна) — «насколько сон выше дна». Ночной эпизод
     * ищет автомат состояний (улики — как в analyze, база покоя —
     * собственный минимум дня, базы HRV нет; окно сна — из профиля).
     * Используется компактором MonitorStore до удаления точек и
     * PersonalModel на лету. null — сна в дне не нашлось.
     * Зеркально sleepEvidenceForDay превью.
     */
    fun sleepEvidence(
        times: List<Long>,
        bpms: List<Int>,
        motTimes: List<Long> = emptyList(),
        motLevels: List<Int> = emptyList(),
        rrTimes: List<Long> = emptyList(),
        rmssds: List<Int> = emptyList(),
        nightFrom: Int = UserProfile.DEFAULT_SLEEP_FROM,
        nightTo: Int = UserProfile.DEFAULT_SLEEP_TO,
        sdnns: List<Int> = emptyList()
    ): Pair<Int, Int>? {
        if (times.size < 20) return null
        val own = rollingMinAvg(times, bpms) ?: return null
        val pts = times.indices.map { times[it] to bpms[it] }
        val rrTl = rrTimes.indices.map {
            Triple(rrTimes[it], rmssds.getOrElse(it) { 0 }, sdnns.getOrElse(it) { -1 })
        }
        val m = sleepMachine(
            pts, rrTl, motionAt(motTimes, motLevels),
            own, null, nightFrom, nightTo
        )
        fun inNight(t: Long): Boolean {
            val h = hourOfDay(t)
            return if (nightFrom <= nightTo) h in nightFrom until nightTo
            else h >= nightFrom || h < nightTo
        }

        val seg = m.episodes
            .filter { epi ->
                var ms = 0L
                var t = epi.startMs
                while (t < epi.endMs) {
                    if (inNight(t)) ms += 60_000L
                    t += 60_000L
                }
                ms.toDouble() / kotlin.math.max(epi.endMs - epi.startMs, 1L) >= 0.5
            }
            .maxByOrNull { it.endMs - it.startMs } ?: return null
        val inS = pts.filter { it.first >= seg.startMs && it.first <= seg.endMs }
        val rhrN = rollingMinAvg(inS.map { it.first }, inS.map { it.second }) ?: return null
        return seg.avgBpm to rhrN
    }

    /**
     * Качество сна 1–100 с кратким разбором «почему такая оценка».
     * Взвешенные компоненты; каких-то данных нет (база HRV, движение) —
     * часть пропускается, её вес распределяется по остатку. Зеркальна
     * sleepQuality превью (preview.html):
     *   длительность 30: 7–9 ч → 100; меньше −15/ч, больше −10/ч;
     *   эффективность 20: сон / время в кровати, ≥93% → 100, ≤80% → 0;
     *   пробуждения 15: ≤1 → 100, −12 за каждое сверх + за долю времени >2%;
     *   HRV ночи 15: к базе, ≥100% → 100, 60% → 0 (недовосстановление);
     *   ночной пульс 10: на дне/глубже личного покоя → 100, +12 за удар выше;
     *   спокойствие 10: средний уровень движения за сон, ≤8 → 100, ≥25 → 40.
     */
    fun sleepQuality(
        sleepMs: Long,
        bedMs: Long,
        wakeCount: Int,
        wakeMs: Long,
        nightFloor: Int?,
        restBase: Int?,
        hrvMs: Int?,
        hrvBase: Double?,
        motAvg: Double?,
        latencyMs: Long = 0
    ): SleepQuality {
        val parts = mutableListOf<QPart>()
        val dH = sleepMs / 3_600_000.0
        val durS = when {
            dH in 7.0..9.0 -> 100.0
            dH < 7.0 -> (100.0 - (7.0 - dH) * 15).coerceAtLeast(0.0)
            else -> (100.0 - (dH - 9.0) * 10).coerceAtLeast(0.0)
        }
        parts.add(
            QPart("dur", "⏱ Длительность", 30, durS.toInt(),
                fmtDur(sleepMs) + when {
                    durS >= 100.0 -> " · в норме"
                    dH < 7.0 -> " · меньше нормы"
                    else -> " · больше нормы"
                })
        )
        val eff = if (bedMs > 0) sleepMs.toDouble() / bedMs else 1.0
        val effS = when {
            eff >= 0.93 -> 100.0
            eff <= 0.80 -> 0.0
            else -> (eff - 0.80) / 0.13 * 100
        }
        parts.add(
            QPart("eff", "🛏 Эффективность", 20, effS.toInt(),
                Math.round(eff * 100).toString() + "% сна из " + fmtDur(bedMs) + " в кровати")
        )
        val wShare = if (bedMs > 0) wakeMs.toDouble() / bedMs else 0.0
        val wS = (100.0 - (wakeCount - 1).coerceAtLeast(0) * 12 -
            (wShare * 100 - 2).coerceAtLeast(0.0) * 8).coerceAtLeast(0.0)
        parts.add(
            QPart("wake", "🌙 Пробуждения", 15, wS.toInt(),
                "$wakeCount × · " + Math.round(wShare * 100) + "% времени")
        )
        // Латентность засыпания: норма 10–20 мин, >30 — трудности
        if (latencyMs > 0) {
            val latMin = latencyMs / 60_000.0
            val latS = when {
                latMin <= 20.0 -> 100.0
                latMin <= 30.0 -> 70.0
                latMin <= 45.0 -> 40.0
                else -> 10.0
            }
            parts.add(
                QPart("lat", "⏳ Засыпание", 5, latS.toInt(),
                    "${latMin.roundToInt()} мин · " + when {
                        latMin <= 15.0 -> "быстрое"
                        latMin <= 30.0 -> "нормальное"
                        else -> "долго — трудности с засыпанием"
                    })
            )
        }
        if (hrvBase != null && hrvMs != null) {
            val r = hrvMs / hrvBase
            val hS = when {
                r >= 1.0 -> 100.0
                r <= 0.60 -> 0.0
                else -> (r - 0.60) / 0.40 * 100
            }
            parts.add(
                QPart("hrv", "💜 HRV ночи", 15, hS.toInt(),
                    "$hrvMs мс · " + if (r >= 1.0) "выше базы — восстановление идёт"
                    else Math.round((1 - r) * 100).toString() + "% ниже базы")
            )
        }
        if (restBase != null && nightFloor != null) {
            val diff = nightFloor - restBase
            val pS = if (diff <= 0) 100.0 else (100.0 - diff * 12).coerceAtLeast(0.0)
            parts.add(
                QPart("rhr", "🫀 Ночной пульс", 10, pS.toInt(),
                    "$nightFloor уд/мин · " + if (diff <= 0) "глубже покоя — глубокий сон"
                    else "выше покоя на " + diff)
            )
        }
        if (motAvg != null) {
            val mS = if (motAvg <= 8.0) 100.0
            else (100.0 - (motAvg - 8.0) * 3.5).coerceAtLeast(20.0)
            parts.add(
                QPart("mot", "🌀 Спокойствие", 10, mS.toInt(),
                    "движение " + Math.round(motAvg) + " · " + when {
                        motAvg <= 10.0 -> "спокойная ночь"
                        motAvg <= 25.0 -> "ворочался"
                        else -> "беспокойная ночь"
                    })
            )
        }
        var wSum = 0.0
        var sSum = 0.0
        parts.forEach {
            wSum += it.weight
            sSum += it.score * it.weight
        }
        val score = (sSum / wSum.coerceAtLeast(1.0)).let {
            Math.round(it).toInt().coerceIn(1, 100)
        }
        val verdict = when {
            score >= 85 -> "отличный"
            score >= 70 -> "хороший"
            score >= 55 -> "средний"
            else -> "плохой"
        }
        return SleepQuality(score, verdict, parts)
    }

    // ── Классификация активности ─────────────────────────────────────────────

    /**
     * Вид активности по окну: средний пульс, SD, движение и каденс.
     * База покоя — лучший из известных пульсов покоя (rhrBase → пульс
     * покоя ночи → минимум дня). motAvg — средний уровень движения окна
     * (null — данных движения нет). cadAvg — средний каденс окна
     * (null — источник не даёт каденса; 0 — шагов точно нет: телефон
     * неподвижен или лежит отдельно). riseSlope — максимальная скорость
     * подъёма пульса в окне, уд/с (null — подъёмов не было). riseAmp —
     * максимальная амплитуда скачка пульса в окне, уд/мин (2.14.7):
     * подъём от минимума предыдущих ≤ 90 с до точки (null — подъёмов
     * не было).
     *
     * Правила 2.14.0: покой / минимальная / умеренная / высокая — общий
     * уровень по пульсу и движению БЕЗ каденса; ходьба и бег — ТОЛЬКО
     * с каденсом шагов (80–140 — ходьба, > 140 — бег); силовая — без
     * каденса по большим скачкам пульса: обязательный гейт (2.14.7) —
     * амплитуда скачка ≥ 25 уд/мин, плюс рваный ритм (SD ≥ 10) от 55%
     * ЧССmax либо «пила» — резкий подъём dHR/dt ≥ 1.2 уд/с при тихом
     * движении (телефон лежит — приоритет 3 каскада). Зеркально
     * preview.html (классификатор 2.14.0). Порядок 2.14.4: каденс
     * проверяется ПЕРВЫМ — начало ходьбы видно до подъёма ЧСС.
     */
    fun classifyActivity(
        avgBpm: Double,
        sd: Double,
        restBase: Int,
        maxHr: Int,
        motAvg: Double? = null,
        cadAvg: Double? = null,
        riseSlope: Double? = null,
        riseAmp: Double? = null
    ): ActivityKind {
        val pct = avgBpm / maxHr
        // ходьба и бег — только шаг: каденс 80–140 — ходьба, > 140 — бег.
        // Каденс ПЕРЕД «пульс около покоя» (2.14.4): человек уже шагает, но
        // ЧСС за первые минуты может не подняться — реакция мгновенная
        if (cadAvg != null && cadAvg >= CAD_WALK_MIN) {
            return if (cadAvg > CAD_RUN_MIN) ActivityKind.RUN else ActivityKind.WALK
        }
        // пульс около покоя: тишина — покой, лёгкое движение — минимальная
        if (avgBpm <= restBase + SLEEP_MARGIN_BPM) {
            return if (motAvg != null && motAvg > MOT_QUIET_MAX) ActivityKind.MINIMAL else ActivityKind.REST
        }
        // без каденса — силовая: обязательный гейт (2.14.7) — скачки пульса
        // ≥ 25 уд/мин (подход всегда разгоняет ЧСС; ровное высокое кардио
        // без скачков силовой не считается), плюс «пила» dHR/dt ≥ 1.2 уд/с
        // при тишине (телефон лежит — приоритет 3 каскада, кардио-эвристика)
        // либо рваный ритм SD ≥ 10 от 55% ЧССmax
        if (pct >= 0.55 && riseAmp != null && riseAmp >= HR_SPIKE_AMP &&
            (sd >= 10.0 ||
                (riseSlope != null && riseSlope >= HR_RISE_SAW &&
                    (motAvg == null || motAvg <= MOT_QUIET_MAX)))
        ) return ActivityKind.STR
        // высокий пульс без шагов — высокая активность (вело/эллипс/лыжи)
        if (pct >= 0.65) return ActivityKind.HIGH
        // средний пульс — умеренная активность
        if (pct >= 0.50) return ActivityKind.MODERATE
        // между покоем и 50%: тихо и близко к покою — минимальная, иначе умеренная
        if (motAvg == null) return ActivityKind.MODERATE
        return if (sd < 10.0 && motAvg <= MOT_QUIET_MAX && avgBpm <= restBase + 20) {
            ActivityKind.MINIMAL
        } else ActivityKind.MODERATE
    }

    /** Интенсивность для асимметричного гистерезиса (2.14.4): рост —
     *  переключение сразу, спад — подтверждение 2 окна. Сон/дремота не
     *  участвуют (проход без фильтра). Зеркально ACT_RANK превью. */
    private fun actRank(kind: ActivityKind): Int = when (kind) {
        ActivityKind.REST -> 0
        ActivityKind.MINIMAL -> 1
        ActivityKind.MODERATE -> 2
        ActivityKind.WALK -> 3
        ActivityKind.STR -> 4
        ActivityKind.HIGH -> 4
        ActivityKind.RUN -> 5
        ActivityKind.SLEEP -> -1
        ActivityKind.DROWSE -> -1
    }

    /**
     * Разбивает день на отрезки-окна по 1 минуте без перекрытия (2.14.4:
     * 60 с вместо 120 — быстрее реакция на смену активности) и классифицирует
     * каждый. Точки окна, попавшие в отрезок сна, помечаются видом SLEEP.
     * cadFn — каденс источника каскада в момент точки (null — нет канала);
     * motSrcFn — источник сэмплов движения ('c'/'d', 2.15.0); по окну
     * считаются средний каденс, максимальная скорость подъёма пульса («пила»
     * силовой), максимальная амплитуда скачка («подход», гейт силовой 2.14.7)
     * и преобладающий источник движения. Окна отдыха в пределах 3 мин после
     * «настоящего» STR-окна конвертируются в STR (look-back 2.15.0) — силовой
     * блок непрерывный. Возвращает пару: отрезки после асимметричного
     * гистерезиса (таймлайн) и сырой хвостовой отрезок для «Сейчас»
     * (до фильтра — самая быстрая реакция).
     */
    fun activitySegments(
        points: List<Pair<Long, Int>>,
        restBase: Int,
        maxHr: Int,
        sleep: Sleep?,
        naps: List<Nap> = emptyList(),
        motFn: ((Long) -> Int?)? = null,
        cadFn: ((Long) -> Int?)? = null,
        motSrcFn: ((Long) -> Char?)? = null
    ): Pair<List<ActivitySeg>, ActivitySeg?> {
        val segs = mutableListOf<ActivitySeg>()
        var i = 0
        var lastSpikeEndMs = 0L   // конец последнего «настоящего» STR-окна (look-back)
        while (i < points.size) {
            val t0 = points[i].first
            val win = mutableListOf<Pair<Long, Int>>()
            while (i < points.size && points[i].first - t0 < ACT_WIN_MS) {
                if (win.isNotEmpty() && points[i].first - win.last().first > ACT_GAP_MS) break
                win.add(points[i])
                i++
            }
            if (win.size >= ACT_MIN_POINTS) {
                val avg = win.map { it.second }.average()
                val sd = Math.sqrt(win.map { (it.second - avg) * (it.second - avg) }.average())
                var motAvg: Double? = null
                if (motFn != null) {
                    var mSum = 0.0
                    var mN = 0
                    for (p in win) {
                        val m = motFn(p.first)
                        if (m != null) {
                            mSum += m
                            mN++
                        }
                    }
                    if (mN > 0) motAvg = mSum / mN
                }
                // преобладающий источник движения окна (2.15.0): 'c' — датчик
                // на теле (нагрудник RSCS/IMU), 'd' — телефон (может лежать)
                var motSrc: Char? = null
                if (motSrcFn != null) {
                    var srcC = 0
                    var srcD = 0
                    for (p in win) {
                        when (motSrcFn(p.first)) {
                            'c' -> srcC++
                            'd' -> srcD++
                        }
                    }
                    motSrc = if (srcC > srcD) 'c' else if (srcD > 0) 'd' else null
                }
                var cadAvg: Double? = null
                if (cadFn != null) {
                    var cSum = 0.0
                    var cN = 0
                    for (p in win) {
                        val c = cadFn(p.first)
                        if (c != null) {
                            cSum += c
                            cN++
                        }
                    }
                    if (cN > 0) cadAvg = cSum / cN
                }
                // «пила» силовой: максимальная скорость подъёма пульса
                // (уд/с) между соседними точками окна; разрыв > 30 с
                // и спады не считаются
                var riseSlope: Double? = null
                for (j in 1 until win.size) {
                    val dt = (win[j].first - win[j - 1].first) / 1000.0
                    if (dt > 0.0 && dt <= 30.0 && win[j].second > win[j - 1].second) {
                        val s = (win[j].second - win[j - 1].second) / dt
                        if (riseSlope == null || s > riseSlope) riseSlope = s
                    }
                }
                // «скачок» силовой (2.14.7): максимальная амплитуда подъёма
                // пульса от минимума предыдущих ≤ 90 с (подход разгоняет ЧСС
                // на десятки ударов); спады и разрывы > 90 с не считаются
                var riseAmp: Double? = null
                for (j in 1 until win.size) {
                    for (k in 0 until j) {
                        if (win[j].first - win[k].first > 90_000L) continue
                        val amp = win[j].second - win[k].second
                        if (amp > 0 && (riseAmp == null || amp > riseAmp)) riseAmp = amp.toDouble()
                    }
                }
                var type = classifyActivity(avg, sd, restBase, maxHr, motAvg, cadAvg, riseSlope, riseAmp)
                val t0Win = win.first().first
                // STR look-back (2.15.0): окна отдыха между подходами — тоже
                // силовая, блок непрерывный (таймлайн не «полосит» STR/MODERATE).
                // Часы двигает только «настоящее» окно со скачком — конвертированное
                // окно блок не продлевает, иначе цепочка не рвётся. Каденс-окна
                // (WALK/RUN) и окна с пульсом около покоя (REST/MINIMAL) не
                // конвертируются — они классифицированы до ветки MODERATE/HIGH.
                if (type == ActivityKind.STR) {
                    lastSpikeEndMs = win.last().first
                } else if ((type == ActivityKind.MODERATE || type == ActivityKind.HIGH) &&
                    lastSpikeEndMs > 0L && t0Win - lastSpikeEndMs <= STR_LOOKBACK_MS
                ) {
                    type = ActivityKind.STR
                }
                if (sleep != null && t0Win >= sleep.startMs && t0Win <= sleep.endMs) {
                    type = ActivityKind.SLEEP
                } else if (naps.any { t0Win >= it.startMs && t0Win <= it.endMs }) {
                    type = ActivityKind.SLEEP
                }
                // Длительность окна: до первой точки следующего (окна без
                // перекрытия покрывают день целиком, а не «первая → последняя
                // точка» с потерей шага записи на каждом окне)
                val ms = if (i < points.size) {
                    (points[i].first - t0).coerceAtMost(ACT_WIN_MS)
                } else {
                    win.last().first - t0
                }
                segs.add(ActivitySeg(t0, ms.coerceAtLeast(0L), avg, type, motAvg, motSrc))
            }
        }
        // «Сейчас» = сырой тип хвостового окна (до гистерезиса) — самая
        // быстрая реакция на смену активности (2.14.4)
        val rawTail = segs.lastOrNull()
        // Асимметричный гистерезис типа (2.14.4): РОСТ интенсивности
        // переключает сразу (начало движения — мгновенная улика: каденс),
        // СПАД/боковая смена — подтверждение ≥2 окнами подряд (анти-дребезг
        // «светофора»: короткая остановка не рвёт ходьбу); переходы
        // в/из SLEEP не фильтруются. Зеркально activitySegments превью.
        if (segs.size >= 3) {
            var stable = segs[0].type
            var diffRun = 0
            var diffType: ActivityKind? = null
            for (j in 1 until segs.size) {
                val cur = segs[j].type
                if (cur == ActivityKind.SLEEP || stable == ActivityKind.SLEEP) {
                    stable = cur; diffRun = 0; diffType = null; continue
                }
                if (cur == stable) {
                    diffRun = 0; diffType = null
                } else if (actRank(cur) > actRank(stable)) {
                    stable = cur; diffRun = 0; diffType = null    // рост — сразу
                } else if (cur == diffType) {
                    diffRun++
                    if (diffRun >= 2) {
                        stable = cur; diffRun = 0; diffType = null
                    }
                } else {
                    diffType = cur; diffRun = 1
                    segs[j] = segs[j].copy(type = stable)
                }
            }
        }
        return Pair(segs, rawTail)
    }

    // ── Автосессии фона (гистерезис подтверждения 5–10 мин) ───────────────────

    /** Накапливаемый блок автосессии (внутри autoSessions). */
    private class SessionRun(
        val type: ActivityKind,
        var startMs: Long,
        var endMs: Long,
        var sumW: Double
    )

    /**
     * Автосессии из таймлайна дня: непрерывная активность одного вида
     * (перерывы ≤ 2 мин склеиваются — светофор) длительностью от
     * [AUTO_SESSION_MIN] минут становится «сессией» и ретроспективно
     * (от фактического старта блока) попадает в дневной журнал.
     * Короткие вспышки остаются мелкими окнами таймлайна. Окна, попавшие
     * в ручную тренировку (workouts — интервалы [start, end)), автопризнанием
     * НЕ становятся: её тип и данные — абсолютный приоритет пользователя,
     * фон лишь дополняет дневной срез. С 2.14.0 в окне мониторинга не
     * отображаются — расчёт сохранён для будущего дневного журнала.
     * Зеркально preview.html.
     */
    fun autoSessions(
        segs: List<ActivitySeg>,
        workouts: List<Pair<Long, Long>>
    ): List<AutoSession> {
        val out = mutableListOf<AutoSession>()
        var run: SessionRun? = null
        val inWorkout = { t: Long -> workouts.any { t >= it.first && t < it.second } }
        fun flush() {
            val r = run ?: return
            if (r.endMs - r.startMs >= AUTO_SESSION_MIN * 60_000L) {
                out.add(
                    AutoSession(
                        r.type, r.startMs, r.endMs, r.endMs - r.startMs,
                        (r.sumW / (r.endMs - r.startMs).coerceAtLeast(1L)).roundToInt()
                    )
                )
            }
            run = null
        }
        for (s in segs) {
            val sessType = if (s.type in AUTO_SESSION_TYPES) s.type else null
            if (sessType == null || inWorkout(s.startMs)) {
                flush()
                continue
            }
            val r = run
            if (r != null && r.type == sessType &&
                s.startMs - r.endMs <= AUTO_SESSION_GAP_MS
            ) {
                r.endMs = s.startMs + s.durationMs      // продолжение блока
                r.sumW += s.avgBpm * s.durationMs
            } else {
                flush()
                run = SessionRun(s.type, s.startMs, s.startMs + s.durationMs, s.avgBpm * s.durationMs)
            }
        }
        flush()
        return out
    }

    /** Калории/мин по виду активности (restThr — личный порог «покой↔нагрузка»). */
    fun activityKcalPerMin(seg: ActivitySeg, profile: UserProfile, restThr: Int = UserProfile.HR_REST_THRESHOLD): Double {
        val rest = profile.restingCaloriesPerMinute()
        return when (seg.type) {
            ActivityKind.SLEEP -> profile.bmr() / 1440.0          // сон ≈ BMR
            ActivityKind.REST -> rest
            ActivityKind.MINIMAL -> profile.bmr() / 1440.0 * 1.8  // ~1.8 МЕТ — мелкие дела
            ActivityKind.MODERATE -> {
                // Умеренная (2.15.0) — по достоверности «тишины»: с движением —
                // всегда по пульсу; тихо при датчике на теле (нагрудник с
                // акселерометром) — 2.0 МЕТ (стресс/жара не «наедают» калории);
                // тихо по телефону (может лежать отдельно) / без источника —
                // Keytel с капом 4.3 МЕТ (~5 ккал/мин при 70 кг)
                val base = profile.caloriesPerMinute(seg.avgBpm.toInt(), restThr)
                val bmrMin = profile.bmr() / 1440.0
                when {
                    seg.motAvg != null && seg.motAvg > MOT_QUIET_MAX -> base
                    seg.motSrc == 'c' -> bmrMin * MODERATE_QUIET_MET
                    else -> base.coerceAtMost(bmrMin * MODERATE_QUIET_CAP_MET)
                }
            }
            ActivityKind.STR -> {
                // силовая: 55% пульсовой надбавки (между отдыхом и бегом)
                val base = profile.caloriesPerMinute(seg.avgBpm.toInt(), restThr)
                rest + (base - rest) * WorkoutTypes.STR_FACTOR
            }
            else -> profile.caloriesPerMinute(seg.avgBpm.toInt(), restThr) // ходьба/бег/высокая
        }
    }

    // ── Фазы сна ─────────────────────────────────────────────────────────────

    /**
     * Непрерывный период того же вида вокруг отрезка [idx] таймлайна:
     * длительность и сумма калорий (rates — ккал/мин по отрезкам таймлайна).
     * Для луп: «5.1 ккал/мин · 143 ккал за 28 мин».
     */
    fun activityPeriod(
        timeline: List<ActivitySeg>,
        idx: Int,
        rates: List<Double>
    ): Pair<Long, Double> {
        val seg = timeline[idx]
        var i0 = idx
        var i1 = idx
        while (i0 > 0 && timeline[i0 - 1].type == seg.type &&
            timeline[i0].startMs - (timeline[i0 - 1].startMs + timeline[i0 - 1].durationMs) < 60_000L
        ) i0--
        while (i1 < timeline.size - 1 && timeline[i1 + 1].type == seg.type &&
            timeline[i1 + 1].startMs - (timeline[i1].startMs + timeline[i1].durationMs) < 60_000L
        ) i1++
        var ms = 0L
        var kcal = 0.0
        for (i in i0..i1) {
            ms += timeline[i].durationMs
            kcal += (rates.getOrNull(i) ?: 0.0) * timeline[i].durationMs / 60_000.0
        }
        return ms to kcal
    }

    /** Строка калорий лупы: «5.1 ккал/мин · 143 ккал за 28 мин». */
    fun loupeKcalText(ms: Long, kcal: Double): String {
        if (ms <= 0) return ""
        val rate = kcal / (ms / 60_000.0)
        val per = if (ms >= 3_600_000L)
            "${ms / 3_600_000L}ч ${ms % 3_600_000L / 60_000L}м"
        else "${(ms + 30_000L) / 60_000L} мин"
        return "%.1f ккал/мин · %.0f ккал за %s".format(rate, kcal, per)
    }

    /** Фаза одной точки по пульсу относительно порога сна. */
    fun phaseOf(bpm: Int, threshold: Int): SleepPhase = when {
        bpm > threshold + WAKE_MARGIN_BPM -> SleepPhase.WAKE
        bpm <= threshold - DEEP_MARGIN_BPM -> SleepPhase.DEEP
        bpm >= threshold - REM_MARGIN_BPM -> SleepPhase.REM
        else -> SleepPhase.LIGHT
    }

    /**
     * Фазы сна по точкам внутри отрезка сна: длительности фаз и количество
     * пробуждений. Короткие всплески выше порога «прощаются» — быстрый сон.
     * motFn — уровень движения в момент точки (null — нет данных): активное
     * движение (>MOT_SLEEP_MAX) — пробуждение, даже если пульс ещё низкий.
     */
    fun sleepPhases(points: List<Pair<Long, Int>>, threshold: Int, motFn: ((Long) -> Int?)? = null): Phases {
        val res = Phases()
        var runMs = 0.0          // текущий отрезок выше порога
        var runMax = 0
        fun flushRun() {
            if (runMs > 0.0) {
                val wake = (runMax > threshold + WAKE_MARGIN_BPM && runMs >= WAKE_MIN_MS) ||
                    runMs >= WAKE_BORDERLINE_MS
                if (wake) {
                    res.wakeMs += runMs.toLong(); res.wakeCount++
                } else res.remMs += runMs.toLong()
            }
            runMs = 0.0; runMax = 0
        }
        for (i in 1 until points.size) {
            val raw = points[i].first - points[i - 1].first
            if (raw <= 0L) continue
            val dt = raw.coerceAtMost(SLEEP_DT_CAP_MS).toDouble()
            val bpm = points[i - 1].second
            val m = motFn?.invoke(points[i - 1].first)
            if (bpm > threshold || (m != null && m > MOT_SLEEP_MAX)) {
                runMs += dt
                if (bpm > runMax) runMax = bpm
                if (m != null && m > MOT_SLEEP_MAX) runMax = maxOf(runMax, threshold + WAKE_MARGIN_BPM + 1)
                continue
            }
            flushRun()
            if (raw >= GAP_WAKE_MS) {
                // разрыв записи ≥ 2 мин — пробуждение (кап 10 мин)
                res.wakeMs += raw.coerceAtMost(600_000L)
                res.wakeCount++
                continue
            }
            when (phaseOf(bpm, threshold)) {
                SleepPhase.DEEP -> res.deepMs += dt.toLong()
                SleepPhase.REM -> res.remMs += dt.toLong()
                SleepPhase.LIGHT -> res.lightMs += dt.toLong()
                SleepPhase.WAKE -> Unit
            }
        }
        flushRun()
        return res
    }

    data class Phases(
        var deepMs: Long = 0L,
        var lightMs: Long = 0L,
        var remMs: Long = 0L,
        var wakeMs: Long = 0L,
        var wakeCount: Int = 0
    )

    // ── Анализ ────────────────────────────────────────────────────────────────

    fun analyze(
        records: List<MonitorStore.DayRecord>,
        profile: UserProfile,
        recentWorkouts: List<Pair<Long, Double>>,
        now: Long = System.currentTimeMillis(),
        dayTs: Long = 0L,
        sleepMarginBpm: Int = SLEEP_MARGIN_BPM,
        personalRestHr: Int? = null,
        /** Сохранённые тренировки — для HRR (восстановление пульса после конца). */
        savedWorkouts: List<SavedWorkout> = emptyList(),
        /** История тестов готовности — E:I дыхания и CoV ритма. */
        testRecords: List<ReadinessTestStore.Record> = emptyList(),
        /** Окно идущей ручной тренировки [start, end): автосессии поверх не создаются. */
        activeWorkoutWindow: Pair<Long, Long>? = null
    ): Result? {
        val withPoints = records.filter { it.times.isNotEmpty() }
        if (withPoints.isEmpty()) return null

        // Анализируемый день: сегодня (dayTs = 0) или выбранный в навигации.
        val dayMid = if (dayTs == 0L) dayStart(now) else dayStart(dayTs)
        val isToday = dayMid == dayStart(now)

        // Окно анализа ночи: D-1 18:00 → сейчас (сегодня) или конец дня D
        val since = dayMid - 6 * 3600_000L
        val winEnd = if (isToday) now else dayMid + 86_400_000L

        // Базы сравнения — дни до окна анализа
        val prev = records.filter { it.date < dayKey(since) }.map {
            it.summary ?: MonitorStore.Summary(
                rollingMinAvg(it.times, it.bpms),
                meanRmssd(it.rmssds)
            )
        }
        val rhrBase = prev.mapNotNull { it.min5 }.minOrNull()
        val hrvBase = prev.mapNotNull { it.hrv }.takeIf { it.isNotEmpty() }?.average()

        // Таймлайн ночи: записи за D-1 и D, только окно анализа (+ движение)
        val keySince = dayKey(since)
        val keyDay = dayKey(dayMid)
        val nightRecs = withPoints.filter { it.date == keySince || it.date == keyDay }
        val tl = mutableListOf<Pair<Long, Int>>()
        nightRecs.forEach { rec ->
            for (i in rec.times.indices) tl.add(rec.times[i] to rec.bpms[i])
        }
        tl.sortBy { it.first }
        val motTl = mutableListOf<Pair<Long, Int>>()
        nightRecs.forEach { rec ->
            for (i in rec.motTimes.indices) motTl.add(rec.motTimes[i] to rec.motLevels[i])
        }
        motTl.sortBy { it.first }
        val motAt = motionAt(motTl.map { it.first }, motTl.map { it.second })
        // RR-канал (RMSSD/SDNN) — приоритетная улика сна: вариабельность
        // отличает сон от пассивного бодрствования за экраном
        val rrTl = mutableListOf<Triple<Long, Int, Int>>()
        nightRecs.forEach { rec ->
            for (i in rec.rrTimes.indices) {
                rrTl.add(Triple(rec.rrTimes[i], rec.rmssds[i], rec.sdnns.getOrElse(i) { -1 }))
            }
        }
        rrTl.sortBy { it.first }
        val win = tl.filter { it.first >= since && it.first <= winEnd }
        if (win.size < 6) return null

        val ownMin = rollingMinAvg(win.map { it.first }, win.map { it.second })
        // порог фаз сна (глубокий/лёгкий/REM): база (или собственный минимум)
        // + отступ — популяционный или личный (sleepMarginBpm из PersonalModel,
        // вызывает MonitoringActivity); вход в сам сон решает sleepMachine
        val threshold = (rhrBase ?: ownMin ?: return null) + sleepMarginBpm
        // автомат состояний сна; окно сна (циркадный контекст) — из профиля
        val machine = sleepMachine(
            win, rrTl, motAt,
            rhrBase ?: ownMin ?: 60, hrvBase,
            profile.sleepFromHour, profile.sleepToHour,
            sleepMarginBpm
        )
        // Главный сон: эпизод автомата с лучшей оценкой «длительность × доля
        // ночи» (окно сна из профиля); корона достаётся ночи, а не вечернему
        // покою. Фазы — по точкам внутри эпизода, порог — граница фаз.
        fun inNight(t: Long): Boolean {
            val h = hourOfDay(t)
            return if (profile.sleepFromHour <= profile.sleepToHour) {
                h in profile.sleepFromHour until profile.sleepToHour
            } else h >= profile.sleepFromHour || h < profile.sleepToHour
        }

        fun nightShare(epi: SleepEpisode): Double {
            var ms = 0L
            var t = epi.startMs
            while (t < epi.endMs) {
                if (inNight(t)) ms += 60_000L
                t += 60_000L
            }
            return ms.toDouble() / kotlin.math.max(epi.endMs - epi.startMs, 1L)
        }

        val mainEp = machine.episodes
            .filter { nightShare(it) >= 0.5 }
            .maxByOrNull { (it.endMs - it.startMs) * (0.3 + 0.7 * nightShare(it)) }
        val sleep = mainEp?.let { buildSleep(it, win, threshold, motAt) }

        var restingHr: Int? = null
        var hrvMs: Int? = null
        var nightPoints: List<Pair<Long, Int>> = emptyList()
        var sleepQ: SleepQuality? = null
        if (sleep != null) {
            val inSleep = win.filter { it.first >= sleep.startMs && it.first <= sleep.endMs }
            nightPoints = inSleep
            restingHr = rollingMinAvg(inSleep.map { it.first }, inSleep.map { it.second }) ?: ownMin
            val rrAll = mutableListOf<Pair<Long, Int>>()
            nightRecs.forEach { rec ->
                for (i in rec.rrTimes.indices) rrAll.add(rec.rrTimes[i] to rec.rmssds[i])
            }
            hrvMs = meanRmssd(
                rrAll.filter { it.first >= sleep.startMs && it.first <= sleep.endMs }
                    .map { it.second }
            )
            // качество сна: движение за окно сна (беспокойство) + базы
            var mSum = 0.0
            var mN = 0
            inSleep.forEach { p ->
                motAt?.invoke(p.first)?.let {
                    mSum += it
                    mN++
                }
            }
            sleepQ = sleepQuality(
                sleepMs = sleep.deepMs + sleep.lightMs + sleep.remMs,
                bedMs = sleep.endMs - sleep.startMs,
                wakeCount = sleep.wakeCount,
                wakeMs = sleep.wakeMs,
                nightFloor = restingHr,
                restBase = personalRestHr ?: rhrBase,
                hrvMs = hrvMs,
                hrvBase = hrvBase,
                motAvg = if (mN > 0) mSum / mN else null,
                latencyMs = sleep.latencyMs
            )
        }

        // Дневной сон (напы): прочие эпизоды автомата в бодрствующей части
        // дня D — после ночи + 30 мин (или после конца окна сна) и до 18:00
        // (вечер относится к следующей ночи); вход в дневной сон заметно
        // строже ночного — фактически требует HRV-доказательства
        val dayRec = withPoints.firstOrNull { it.date == keyDay }
        val dayMotAt = if (dayRec != null) motionAt(dayRec.motTimes, dayRec.motLevels) else null
        val dayMotSrcAt = if (dayRec != null) motionSrcAt(dayRec.motTimes, dayRec.motSources) else null
        val napFrom = sleep?.let { it.endMs + 30 * 60_000L }
            ?: dayMid + profile.sleepToHour * 3_600_000L
        val naps = machine.episodes
            .filter {
                it !== mainEp && it.startMs >= napFrom &&
                    it.startMs < dayMid + 18 * 3_600_000L &&
                    it.endMs - it.startMs >= NAP_MIN_MS &&
                    it.endMs - it.startMs <= 90 * 60_000L
            }
            .map { Nap(it.startMs, it.endMs, it.endMs - it.startMs, it.avgBpm) }

        // Готовность 0–100
        val sleepScore = sleep?.let { clamp01(it.durationMs / (8.0 * 3600_000.0)) * 100 } ?: 50.0
        val rhrScore = if (rhrBase != null && restingHr != null) {
            clamp01(1.0 - (restingHr - rhrBase) / 8.0) * 100
        } else 50.0
        val hrvScore = if (hrvBase != null && hrvBase > 0 && hrvMs != null) {
            clamp01(0.5 + (hrvMs / hrvBase - 1.0) * 1.5) * 100
        } else 50.0
        // «Вчерашняя» нагрузка — тренировки от вечера до начала сна
        val cutoff = sleep?.startMs ?: since
        val yKcal = recentWorkouts
            .filter { it.first > since && it.first < cutoff }
            .sumOf { it.second }
        val loadScore = clamp01(1.0 - yKcal / 800.0) * 100
        val readiness = (0.4 * sleepScore + 0.25 * rhrScore + 0.25 * hrvScore + 0.1 * loadScore)
            .toInt()
        val verdict = when {
            readiness >= 75 -> "готов к интенсивной"
            readiness >= 50 -> "лёгкая нагрузка"
            else -> "нужен отдых"
        }
        val stress = if (hrvBase != null && hrvBase > 0 && hrvMs != null) {
            (clamp01(0.5 - (hrvMs / hrvBase - 1.0) * 1.25) * 100).toInt()
        } else null

        // День D: активности по видам, калории по виду активности
        var recordedMin: Int? = null
        var dayKcal: Int? = null
        var activities: List<ActivityAgg> = emptyList()
        var timeline: List<ActivitySeg> = emptyList()
        var autoSessionsList: List<AutoSession> = emptyList()
        var segKcalPerMin: List<Double> = emptyList()
        var actFromMs: Long? = null
        var actToMs: Long? = null
        var currentActivity: ActivitySeg? = null
        var dayPoints: List<Pair<Long, Int>> = emptyList()

        if (dayRec != null && dayRec.times.size > 1) {
            dayPoints = dayRec.times.indices.map { dayRec.times[it] to dayRec.bpms[it] }
            val maxHr = 220 - profile.age
            val restBase = rhrBase ?: (restingHr ?: ownMin ?: 60)
            // Каденс каскада за день — тем же поиском, что движение
            val dayCadAt = motionAt(dayRec.cadTimes, dayRec.cadLevels)
            val (segs, rawTail) = activitySegments(dayPoints, restBase, maxHr, sleep, naps, dayMotAt, dayCadAt, dayMotSrcAt)
            if (segs.isNotEmpty()) {
                val byType = linkedMapOf<ActivityKind, ActivityAgg>()
                var coveredMin = 0.0
                var kcal = 0.0
                val rates = mutableListOf<Double>()
                segs.forEach { seg ->
                    val rate = activityKcalPerMin(
                        seg, profile, personalRestHr ?: UserProfile.HR_REST_THRESHOLD
                    )
                    rates.add(rate)
                    val segKcal = rate * seg.durationMs / 60_000.0
                    val agg = byType.getOrPut(seg.type) {
                        ActivityAgg(seg.type, 0L, 0.0)
                    }
                    byType[seg.type] = agg.copy(
                        durationMs = agg.durationMs + seg.durationMs,
                        kcal = agg.kcal + segKcal
                    )
                    coveredMin += seg.durationMs / 60_000.0
                    kcal += segKcal
                }
                recordedMin = coveredMin.toInt()
                val spanMin = (winEnd - dayRec.times.first()) / 60_000.0
                val restRate = profile.restingCaloriesPerMinute()
                dayKcal = (kcal + restRate * (spanMin - coveredMin).coerceAtLeast(0.0)).toInt()
                activities = byType.values.sortedByDescending { it.durationMs }
                timeline = segs
                // Автосессии фона: гистерезис ~6 мин, начало ретроспективно;
                // поверх ручных тренировок (включая идущую) автопризнание
                // отключено — тип и данные пользователя абсолютны
                val conflictWindows = savedWorkouts.map { it.startMs to it.endMs }.toMutableList()
                activeWorkoutWindow?.let { conflictWindows.add(it) }
                autoSessionsList = autoSessions(segs, conflictWindows)
                segKcalPerMin = rates
                actFromMs = dayRec.times.first()
                actToMs = winEnd
                // «Сейчас» — сырое хвостовое окно до гистерезиса: реакция на
                // смену типа десятки секунд; таймлайн остаётся стабильным (2.14.4)
                currentActivity = rawTail ?: segs.last()
            }
        }

        // «Сейчас» — состояние автомата сна точнее последнего окна
        // классификации: подтверждённый сон и дрёма (кандидат) важнее того,
        // что сказал пульс окна
        val lastMachineAvg = machine.lastAvg
        if (lastMachineAvg != null) {
            val kind = when (machine.finalState) {
                STATE_ASLEEP -> ActivityKind.SLEEP
                STATE_CANDIDATE -> ActivityKind.DROWSE
                else -> null
            }
            if (kind != null && win.isNotEmpty()) {
                currentActivity = ActivitySeg(
                    startMs = win.last().first,
                    durationMs = 60_000L,
                    avgBpm = lastMachineAvg,
                    type = kind
                )
            }
        }

        val conclusion = buildConclusion(
            sleep, restingHr, hrvMs, stress, readiness,
            dayKcal, recordedMin, activities, rhrBase, hrvBase, naps
        )

        val screening = buildScreening(
            records, savedWorkouts, testRecords,
            restingHr, sleep, timeline, now
        )

        return Result(
            dayMs = dayMid,
            isToday = isToday,
            threshold = threshold,
            sleep = sleep,
            sleepQuality = sleepQ,
            naps = naps,
            restingHr = restingHr,
            hrvMs = hrvMs,
            readiness = readiness,
            verdict = verdict,
            stress = stress,
            recordedMin = recordedMin,
            dayKcal = dayKcal,
            activities = activities,
            timeline = timeline,
            autoSessions = autoSessionsList,
            segKcalPerMin = segKcalPerMin,
            actFromMs = actFromMs,
            actToMs = actToMs,
            currentActivity = currentActivity,
            nightPoints = nightPoints,
            dayPoints = dayPoints,
            conclusion = conclusion,
            screening = screening
        )
    }

    // ── Кардиоскрининг: красные флаги покоя и восстановления ─────────────────

    /**
     * Пять проверок по готовым офлайн-метрикам (правила идентичны
     * buildScreening превью): 1) пульс покоя за ночь; 2) ночной спад к
     * дневному покою (non-dipping); 3) HRR — падение пульса за 90 с после
     * конца последней тренировки; 4) E:I дыхательного теста; 5) CoV
     * RR-интервалов (скрининг фибрилляции). Формулировки — «повод для
     * обследования», не диагноз.
     */
    private fun buildScreening(
        records: List<MonitorStore.DayRecord>,
        workouts: List<SavedWorkout>,
        tests: List<ReadinessTestStore.Record>,
        restingHr: Int?,
        sleep: Sleep?,
        timeline: List<ActivitySeg>,
        now: Long
    ): List<ScreenItem> {
        val items = mutableListOf<ScreenItem>()

        // 1. Пульс покоя по ночи: тахикардия > 100, брадикардия < 45
        if (restingHr != null) {
            var st = ScrState.OK
            var note = "в пределах нормы (45–100)"
            if (restingHr > 100) {
                st = ScrState.FLAG; note = "устойчивая тахикардия покоя — повод для обследования"
            } else if (restingHr < 45) {
                st = ScrState.FLAG; note = "выраженная брадикардия — повод для обследования"
            } else if (restingHr < 50) {
                st = ScrState.WARN; note = "низкий пульс покоя — норма для тренированных; наблюдайте самочувствие"
            }
            items.add(ScreenItem(
                if (st == ScrState.FLAG) "🚩" else "🫀", "Пульс покоя (ночь)",
                "$restingHr уд/мин", st, note
            ))
        }

        // 2. Non-dipping: ночной пульс должен снижаться на ≥ 10% к дневному покою
        if (sleep != null) {
            val restSegs = timeline.filter {
                it.type == ActivityKind.REST || it.type == ActivityKind.MINIMAL
            }
            if (restSegs.isNotEmpty()) {
                val wSum = restSegs.sumOf { it.durationMs }
                val dayRest = restSegs.sumOf { it.avgBpm * it.durationMs } / wSum
                val dip = (dayRest - sleep.avgBpm) / dayRest * 100
                var st = ScrState.OK
                var note = "ночной спад ${dip.roundToInt()}% — норма"
                if (dip < 6) {
                    st = ScrState.FLAG; note = "non-dipping: ночной пульс почти не снижается — повод для обследования"
                } else if (dip < 10) {
                    st = ScrState.WARN; note = "ночной спад мал (${dip.roundToInt()}%) — пограничный non-dipping"
                }
                items.add(ScreenItem(
                    if (st == ScrState.FLAG) "🚩" else "🌙", "Ночной спад пульса",
                    "−${dip.roundToInt()}%", st, note
                ))
            }
        }

        // 3. HRR: падение пульса за 90 с после конца последней тренировки (норма ≥ 12)
        val w = workouts.firstOrNull { it.endMs in 1..now }
        if (w != null) {
            val rec = records.firstOrNull { it.date == dayKey(w.endMs) && it.times.isNotEmpty() }
            val tail = w.samples.takeLast(3)
            val hrEnd = if (tail.isNotEmpty()) tail.map { it.bpm }.average() else 0.0
            val after = if (rec != null) {
                rec.times.indices
                    .filter { rec.times[it] > w.endMs && rec.times[it] <= w.endMs + 90_000L }
                    .map { rec.bpms[it] }
            } else emptyList()
            if (hrEnd > 0 && after.size >= 2) {
                val minAfter = after.minOrNull() ?: 0
                val hrr = (hrEnd - minAfter).roundToInt()
                var st = ScrState.OK
                var note = "восстановление хорошее (норма ≥ 12)"
                if (hrr < 12) {
                    st = ScrState.FLAG; note = "восстановление пульса замедлено — повод для обследования"
                } else if (hrr < 20) {
                    st = ScrState.WARN; note = "восстановление ниже среднего — следите за усталостью"
                }
                items.add(ScreenItem(
                    if (st == ScrState.FLAG) "🚩" else "❤️‍🩹", "HRR после тренировки",
                    "−$hrr уд/мин", st, note
                ))
            } else {
                items.add(ScreenItem(
                    "❤️‍🩹", "HRR после тренировки", "—", ScrState.NODATA,
                    "нет записи сразу после конца: после тренировки останьтесь в датчике ещё 1–2 минуты"
                ))
            }
        }

        // 4. Дыхательный тест: E:I (последний)
        val bt = tests.firstOrNull { it.proto == "breath" && it.ei != null }?.ei
        if (bt != null) {
            var st = ScrState.OK
            var note = "хороший вагальный тонус (E:I ≥ 1,15)"
            if (bt < 1.08) {
                st = ScrState.FLAG; note = "дыхательная аритмия снижена — тонус блуждающего нерва низкий"
            } else if (bt < 1.15) {
                st = ScrState.WARN; note = "тонус умеренный — практикуйте медленное дыхание"
            }
            items.add(ScreenItem(
                if (st == ScrState.FLAG) "🚩" else "🌬️", "Дыхательный тест E:I",
                String.format(Locale.US, "%.2f", bt), st, note
            ))
        } else {
            items.add(ScreenItem(
                "🌬️", "Дыхательный тест E:I", "—", ScrState.NODATA,
                "пройдите «Дыхание 6/мин» в тестах готовности — 1 минута"
            ))
        }

        // 5. Регулярность RR-интервалов (скрининг фибрилляции): CoV = SDNN/RR
        val rt = tests.firstOrNull { it.proto != "breath" && it.cov != null }?.cov
        if (rt != null) {
            val cov = rt * 100
            var st = ScrState.OK
            var note = "ритм регулярный (CoV < 9%)"
            if (cov > 13) {
                st = ScrState.FLAG; note = "выраженная нерегулярность интервалов — скрининг фибрилляции, повод для обследования"
            } else if (cov > 9) {
                st = ScrState.WARN; note = "повышенная вариабельность интервалов — повторите тест в покое"
            }
            items.add(ScreenItem(
                if (st == ScrState.FLAG) "🚩" else "🫀", "Регулярность ритма (RR)",
                String.format(Locale.US, "%.1f", cov) + "% CoV", st, note
            ))
        } else {
            items.add(ScreenItem(
                "🫀", "Регулярность ритма (RR)", "—", ScrState.NODATA,
                "пройдите «ВСР в покое» — 2 минуты в тишине"
            ))
        }

        return items
    }

    // ── Заключение по состоянию организма ─────────────────────────────────────

    /**
     * Уровень (зелёный/жёлтый/красный), заголовок, факты из данных и
     * рекомендации по улучшению. Тревожные признаки: сон < 5,5 ч (сильно) /
     * < 7 ч (умеренно), мало глубокой фазы (< 15%), ≥ 3 пробуждений,
     * пульс покоя выше базы на 4 (сильно — на 7), стресс ≥ 60 (сильно — 75),
     * почти нет активности (< 20 мин). Тексты идентичны превью.
     */
    private fun buildConclusion(
        sleep: Sleep?,
        rhr: Int?,
        hrvMs: Int?,
        stress: Int?,
        readiness: Int,
        dayKcal: Int?,
        recordedMin: Int?,
        activities: List<ActivityAgg>,
        rhrBase: Int?,
        hrvBase: Double?,
        naps: List<Nap> = emptyList()
    ): Conclusion {
        val facts = mutableListOf<ConItem>()
        val advice = mutableListOf<ConItem>()

        val sleepSev = sleep != null && sleep.durationMs < 5.5 * 3600_000L
        val sleepMod = sleep != null && sleep.durationMs < 7 * 3600_000L
        val deepLow = sleep != null && sleep.deepPct < 15
        val wakesMany = sleep != null && sleep.wakeCount >= 3
        val longLatency = sleep != null && sleep.latencyMs > 30 * 60_000L
        val rhrDelta = if (rhrBase != null && rhr != null) rhr - rhrBase else null
        val rhrUp = rhrDelta != null && rhrDelta >= 4
        val rhrSev = rhrDelta != null && rhrDelta >= 7
        val stressHigh = stress != null && stress >= 60
        val stressSev = stress != null && stress >= 75
        val activeMs = activities.filter {
            it.type == ActivityKind.WALK || it.type == ActivityKind.RUN ||
                it.type == ActivityKind.STR || it.type == ActivityKind.HIGH
        }.sumOf { it.durationMs }
        val inactive = activeMs < 20 * 60_000L
        val anyMod = sleepMod || wakesMany || longLatency || rhrUp || stressHigh || deepLow

        val level: ConLevel
        val title: String
        val sub: String
        if (sleep == null) {
            level = ConLevel.WARN
            title = "Оценка неполная — нет данных сна"
            sub = "ночная часть не записана"
        } else if (rhrSev || stressSev || sleepSev || readiness < 40) {
            level = ConLevel.BAD
            title = "Нужен отдых и восстановление"
            sub = "готовность $readiness/100"
        } else if (anyMod || readiness < 50) {
            level = ConLevel.WARN
            title = "Признаки усталости"
            sub = "готовность $readiness/100"
        } else {
            level = ConLevel.GOOD
            title = if (readiness >= 75) "Отличное восстановление" else "Хорошее восстановление"
            sub = "готовность $readiness/100 · без тревожных признаков"
        }

        // Факты — что видно в данных
        if (sleep != null) {
            val napMs = naps.sumOf { it.durationMs }
            facts.add(ConItem("😴", "Сон ${fmtDur(sleep.durationMs)} · глубина ${sleep.deepPct}%" +
                " · REM ${sleep.remPct}%" +
                (if (sleep.wakeCount > 0) " · пробуждений ${sleep.wakeCount}" else "") +
                (if (sleep.latencyMs > 0) " · засыпание ${sleep.latencyMs / 60_000L} мин" else "") +
                (if (napMs > 0) " · дневной ${fmtDur(napMs)}" else "")))
        } else {
            facts.add(ConItem("😴", "Сон за прошедшую ночь не записан"))
        }
        if (rhr != null) {
            val rel = when {
                rhrDelta == null -> ""
                rhrDelta >= 4 -> " — выше базы на $rhrDelta"
                rhrDelta <= -3 -> " — ниже базы на ${-rhrDelta} (восстановление идёт)"
                else -> " — на уровне базы ($rhrBase)"
            }
            facts.add(ConItem("🫀", "Пульс покоя $rhr$rel"))
        }
        if (hrvMs != null) {
            val rel = when {
                hrvBase == null || hrvBase <= 0 -> ""
                hrvMs / hrvBase < 0.85 -> " — ниже базы"
                else -> " — в пределах базы"
            }
            facts.add(ConItem("📊", "HRV $hrvMs мс$rel" + (stress?.let { " · стресс $it/100" } ?: "")))
        }
        if (activities.isNotEmpty()) {
            facts.add(ConItem("🔥", "Активность дня ≈ ${dayKcal ?: 0} ккал" +
                (if (activeMs > 0) " · активных ${fmtDur(activeMs)}" else "")))
        } else if (recordedMin != null) {
            facts.add(ConItem("🚶", "Записано ${fmtDur(recordedMin * 60_000L)} · активность не зафиксирована"))
        }

        // Рекомендации — по убыванию приоритета
        if (sleep == null) advice.add(ConItem("😴", "Носите датчик ночью — без сна оценка восстановления неполная."))
        if (sleepSev) advice.add(ConItem("💤", "Сна катастрофически мало: сегодня только лёгкая активность, вечером — спать на 1–1,5 часа раньше."))
        if (rhrSev) advice.add(ConItem("🫀", "Пульс покоя заметно выше базы — вероятны усталость или обезвоживание: пейте воду и отложите интенсивное."))
        if (stressSev) advice.add(ConItem("🧘", "Стресс высокий: 5–10 минут дыхания (вдох 4 с — выдох 8 с) и прогулка на воздухе."))
        if (rhrUp && !rhrSev) advice.add(ConItem("💧", "Пульс покоя выше базы: разгрузочный день — вода и лёгкая прогулка вместо интенсивного."))
        if (stressHigh && !stressSev) advice.add(ConItem("🧘", "Признаки стресса: короткая дыхательная практика и прогулка на воздухе."))
        if (sleepMod && !sleepSev) advice.add(ConItem("🌙", "Сна чуть меньше нормы — сегодня ложитесь на 30–40 минут раньше."))
        if (wakesMany) advice.add(ConItem("🌙", "Частые пробуждения: без кофеина после 14:00 и экранов за час до сна."))
        if (longLatency) advice.add(ConItem("⏳", "Долгое засыпание: ложитесь на 20–30 мин позже и без экранов за час до сна."))
        if (deepLow) advice.add(ConItem("🛏️", "Мало глубокой фазы: проветрите спальню и ложитесь до 23:00."))
        if (inactive) advice.add(ConItem("🚶", "Активности почти нет — добавьте 20–30 минут быстрой прогулки до вечера."))
        if (advice.isEmpty()) advice.add(ConItem("✅", "Сохраняйте ритм: сон 7–8 часов, вода и ежедневная прогулка."))

        return Conclusion(level, title, sub, facts.take(4), advice.take(4))
    }

    /** «7ч 05м»-стиль длительностей (как в превью). */
    private fun fmtDur(ms: Long): String {
        val m = kotlin.math.round(ms / 60_000.0).toInt()
        return String.format(java.util.Locale.US, "%dч %02dм", m / 60, m % 60)
    }

    // ── Детекция сна: автомат состояний ──────────────────────────────────────

    /** Эпизод сна на выходе автомата состояний. */
    data class SleepEpisode(
        val startMs: Long,
        var endMs: Long,
        var avgBpm: Int,
        /** Латентность засыпания: от входа в Candidate до подтверждения Asleep, мс. */
        val latencyMs: Long = 0
    )

    /** Результат автомата состояний сна. */
    data class MachineResult(
        val episodes: List<SleepEpisode>,
        /** Финал таймлайна: active / resting / candidate / asleep. */
        val finalState: String,
        val lastAvg: Double?
    )

    private const val STATE_ACTIVE = "active"
    private const val STATE_RESTING = "resting"
    private const val STATE_CANDIDATE = "candidate"
    private const val STATE_ASLEEP = "asleep"

    /**
     * Автомат состояний сна: Active → Resting → Candidate → Asleep.
     * Пассивное бодрствование (низкий пульс + неподвижность, например за
     * компьютером) по одному порогу неотличимо от сна — решают три улики:
     *   • HRV (приоритет): RMSSD/SDNN из RR-интервалов во сне в разы выше,
     *     чем при концентрации за экраном; «экранный» уровень медианы
     *     (< половины порога) — жёсткое вето на сон, что бы ни говорил пульс;
     *   • плато: бодрствование даёт микро-всплески (клики, эмоции, смена
     *     позы) — SD и размах пульса в 5-мин окне; сон — монотонное плато;
     *   • тренд: засыпание — плавное снижение пульса за 15–75 мин.
     * Очки улик E: HRV на уровне сна +3, SDNN +1.5, плато +1.5, тренд +1,
     * глубже базы +1. Вход в Candidate ночью — E ≥ 2.5 (хватает HRV или
     * плато+тренд), днём — E ≥ 4.5 («существенно большая доказательная
     * стабильность»: фактически требует HRV). Гистерезис: удержание E−1 и
     * пульс ≤ базы+8 — засыпание не «передумывает», когда тренд выдыхается,
     * а REM (пульс до базы+8) не считается пробуждением. Выдержка 25 мин
     * ночью / 35 днём → Asleep; старт сна ретроспективно смещается к входу
     * в Candidate. Пробуждение: пульс выше базы+8 ≥ 3 мин, «экранный» HRV
     * ≥ 5 мин, движение ≥ 3 мин или разрыв записи ≥ 10 мин; микро-всплески
     * ≤ 2 мин прощаются. Окно сна (циркадный контекст) — из профиля, по
     * умолчанию 22:00–11:00. Зеркально sleepMachine превью (preview.html).
     */
    fun sleepMachine(
        tl: List<Pair<Long, Int>>,
        rrTl: List<Triple<Long, Int, Int>>,
        motFn: ((Long) -> Int?)?,
        restBase: Int,
        hrvBase: Double?,
        nightFrom: Int,
        nightTo: Int,
        /** Адаптивный отступ порога сна от PersonalModel (6–13, по умолчанию 8). */
        sleepMargin: Int = 8
    ): MachineResult {
        val empty = MachineResult(emptyList(), STATE_ACTIVE, null)
        if (tl.size < 20) return empty
        val t0 = tl.first().first
        val tEnd = tl.last().first
        if (tEnd - t0 < 10 * 60_000L) return empty
        val base = if (restBase > 0) restBase else 60
        // Адаптивные пороги: PersonalModel калибрует sleepMargin по истории
        // (медиана «средний пульс сна − ночной минимум» + 4, кламп 6–13).
        // Ночью — полный отступ (REM поднимает пульс, но это не пробуждение),
        // днём строже — ленивый покой на диване не должен быть «сном».
        val nightCeil = sleepMargin
        val dayCeil = maxOf(5, sleepMargin - 3)

        fun isNight(t: Long): Boolean {
            val h = hourOfDay(t)
            return if (nightFrom <= nightTo) h in nightFrom until nightTo else h >= nightFrom || h < nightTo
        }

        // 1-минутные корзины: пульс (n/сумма/сумма квадратов/min/max),
        // RMSSD, SDNN, максимум движения (сэмплы раз в 15 с)
        val nb = ((tEnd - t0) / 60_000L).toInt() + 1
        val binN = IntArray(nb)
        val binS = DoubleArray(nb)
        val binSs = DoubleArray(nb)
        val binMn = IntArray(nb) { Int.MAX_VALUE }
        val binMx = IntArray(nb) { Int.MIN_VALUE }
        val binRr = Array(nb) { mutableListOf<Int>() }
        val binSn = Array(nb) { mutableListOf<Int>() }
        val binMot = arrayOfNulls<Int>(nb)
        for ((ts, bpm) in tl) {
            val k = ((ts - t0) / 60_000L).toInt()
            if (k < 0 || k >= nb) continue
            binN[k]++
            binS[k] = binS[k] + bpm
            binSs[k] += bpm.toDouble() * bpm
            if (bpm < binMn[k]) binMn[k] = bpm
            if (bpm > binMx[k]) binMx[k] = bpm
        }
        for (p in rrTl) {
            val k = ((p.first - t0) / 60_000L).toInt()
            if (k < 0 || k >= nb) continue
            binRr[k].add(p.second)
            if (p.third >= 0) binSn[k].add(p.third)   // старые записи без SDNN
        }
        if (motFn != null) {
            for (k in 0 until nb) {
                for (s in 0 until 4) {
                    val m = motFn.invoke(t0 + k * 60_000L + s * 15_000L)
                    if (m != null && (binMot[k] == null || m > binMot[k]!!)) binMot[k] = m
                }
            }
        }
        // кумулятивные суммы — оконные средние за O(1)
        val cs = DoubleArray(nb)
        val cc = IntArray(nb)
        var sSum = 0.0
        var cSum = 0
        for (k in 0 until nb) {
            sSum += binS[k]
            cSum += binN[k]
            cs[k] = sSum
            cc[k] = cSum
        }

        fun avgOf(a: Int, b: Int): Double? {
            if (b < 0 || a > b || a < 0) return null
            val n = cc[b] - (if (a > 0) cc[a - 1] else 0)
            if (n == 0) return null
            return (cs[b] - (if (a > 0) cs[a - 1] else 0.0)) / n
        }

        fun binTime(k: Int): Long = t0 + k * 60_000L

        // ── проход автомата по корзинам ──
        val restMin = 5                      // покой: низкий пульс + тишина ≥ 5 мин
        var state = STATE_ACTIVE
        var restRun = 0
        var candRun = 0
        var candStart = -1
        var violRun = 0
        var wakeRun = 0
        var vetoRun = 0
        var motRun = 0
        var gapRun = 0
        var ep: SleepEpisode? = null
        var lastAvg: Double? = null
        val episodes = mutableListOf<SleepEpisode>()

        for (k in 0 until nb) {
            if (binN[k] == 0) {              // разрыв записи (одиночные пустые
                gapRun++                     // корзины от разреженного сэмпла — не разрыв)
                if (state == STATE_CANDIDATE && gapRun >= 2) {
                    state = STATE_RESTING
                    candRun = 0
                    violRun = 0
                }
                if (ep != null && gapRun >= 10) {
                    ep.endMs = binTime(k - gapRun + 1)
                    episodes.add(ep)
                    ep = null
                    // не оставляем состояние «спит» без эпизода: при
                    // возобновлении записи ветка пробуждения разыменовала
                    // бы null-ep (краш). Вход заново — через
                    // resting/candidate с чистыми счётчиками
                    state = STATE_RESTING
                    wakeRun = 0; vetoRun = 0; motRun = 0
                    candRun = 0; violRun = 0
                }
                continue
            }
            gapRun = 0
            val t = binTime(k)
            val night = isNight(t + 30_000L)
            // среднее самой корзины — для проверки пробуждения (резкий взгляд:
            // 5-мин сглаживание размазало бы короткое пробуждение на 6 корзин)
            val binAvg = binS[k] / binN[k]
            // статистика пульса, окно 5 мин
            val a5 = maxOf(0, k - 4)
            var ss = 0.0
            var s = 0.0
            var n = 0
            var mn = Int.MAX_VALUE
            var mx = Int.MIN_VALUE
            for (i in a5..k) {
                ss += binSs[i]
                s += binS[i]
                n += binN[i]
                if (binN[i] > 0) {
                    mn = minOf(mn, binMn[i])
                    mx = maxOf(mx, binMx[i])
                }
            }
            if (n == 0) continue
            val avg5 = s / n
            val sd5 = Math.sqrt(maxOf(0.0, ss / n - avg5 * avg5))
            val range5 = if (mn == Int.MAX_VALUE) 0 else mx - mn
            // медианы RMSSD/SDNN, окно 15 мин
            val rr15 = mutableListOf<Int>()
            val sn15 = mutableListOf<Int>()
            for (i in maxOf(0, k - 14)..k) {
                rr15.addAll(binRr[i])
                sn15.addAll(binSn[i])
            }
            val rrMed = medianOf(rr15)
            val snMed = medianOf(sn15)
            // порог «сонного» HRV: доля личной базы (средняя RMSSD прошлых
            // дней), не ниже абсолютного пола; днём строже
            val hrvThr = if (night) maxOf(12.0, minOf(45.0, 0.75 * (hrvBase ?: 0.0)))
            else maxOf(18.0, minOf(54.0, 0.9 * (hrvBase ?: 0.0)))
            val hrvKnown = rr15.size >= 4
            val hrvHigh = hrvKnown && (rrMed ?: 0) >= hrvThr
            val hrvVeto = hrvKnown && (rrMed ?: 999) < hrvThr * 0.5
            val sdnnHigh = sn15.size >= 4 && (snMed ?: 0) >= hrvThr * 1.5
            val plateau = sd5 <= 3.0 && range5 <= 8
            val avg15 = avgOf(maxOf(0, k - 14), k)
            val prev60 = avgOf(maxOf(0, k - 75), maxOf(0, k - 15))
            val falling = avg15 != null && prev60 != null && avg15 - prev60 <= -1.5
            val deep = avg5 <= base             // у самого дна (фаза сна)
            // поле низкого пульса: REM-сон поднимает пульс до базы+8 — это не
            // пробуждение; строгость входа несут улики E (HRV-вето и плато)
            val lowHr = avg5 <= base + (if (night) nightCeil else dayCeil)
            // тишина — по самой корзине (не 5-мин окно: ворочание ≤ 2 мин
            // не должно выглядеть пятью минутами беспокойства)
            val binM = binMot[k]
            val quiet = binM == null || binM <= MOT_SLEEP_MAX
            var e = 0.0
            if (!hrvVeto) {
                if (hrvHigh) e += 3.0
                if (sdnnHigh) e += 1.5
                if (plateau) e += 1.5
                if (falling) e += 1.0
                if (deep) e += 1.0
            }
            val eEntry = if (night) 2.5 else 4.5
            lastAvg = avg5

            if (state == STATE_ASLEEP) {
                // пробуждение: пульс выше базы+8, «экранный» HRV, вставание,
                // разрыв. Пробуждение ≥ 3 мин: короткие (≤ 2–2,5 мин)
                // всплески — фазы ворочания/REM — прощаются
                if (binAvg > base + nightCeil) wakeRun++ else wakeRun = 0
                if (hrvVeto) vetoRun++ else vetoRun = 0
                if (binM != null && binM > 40) motRun++ else motRun = 0
                if (wakeRun >= 3 || motRun >= 3 || vetoRun >= 5) {
                    ep!!.endMs = t
                    episodes.add(ep)
                    ep = null
                    state = STATE_RESTING
                    wakeRun = 0
                    vetoRun = 0
                    motRun = 0
                    candRun = 0
                }
                continue
            }
            if (state == STATE_ACTIVE) {
                if (lowHr && quiet) restRun++ else restRun = 0
                if (restRun >= restMin) {
                    state = STATE_RESTING
                    restRun = 0
                }
            } else if (state == STATE_RESTING) {
                if (!lowHr || !quiet) {
                    state = STATE_ACTIVE
                    restRun = 0
                    candRun = 0
                    continue
                }
                // вход в Candidate: улики сна накоплены (гистерезис: дальше хватит E−1)
                if (e >= eEntry) {
                    candRun++
                    if (candRun >= 5) {
                        state = STATE_CANDIDATE
                        candStart = k - 4
                    }
                } else candRun = 0
            } else if (state == STATE_CANDIDATE) {
                // удержание (гистерезис): улики ослабли на один балл — не повод
                // «передумать»; REM (пульс до базы+8) не считается пробуждением
                val hold = avg5 <= base + nightCeil && quiet && e >= eEntry - 1
                if (hold) {
                    violRun = 0
                    candRun++
                    if (candRun >= (if (night) 25 else 35)) {
                        state = STATE_ASLEEP
                        val latency = (k - candStart).toLong() * 60_000L
                        ep = SleepEpisode(binTime(candStart), tEnd, 0, latencyMs = latency)
                    }
                } else {
                    violRun++
                    if (violRun >= 2) {
                        state = STATE_RESTING
                        candRun = 0
                        violRun = 0
                    }
                }
            }
        }
        if (ep != null) {
            ep.endMs = tEnd
            episodes.add(ep)
        }

        // эпизоды ≥ 20 мин + средний пульс по точкам
        val eps = episodes.filter { it.endMs - it.startMs >= NAP_MIN_MS }
        for (epi in eps) {
            val inE = tl.filter { it.first >= epi.startMs && it.first <= epi.endMs }
            epi.avgBpm = if (inE.isNotEmpty()) inE.map { it.second }.average().roundToInt() else 0
        }
        return MachineResult(eps, state, lastAvg)
    }

    /** Итог сна из эпизода автомата: фазы по точкам внутри (порог — граница фаз). */
    private fun buildSleep(
        ep: SleepEpisode,
        tl: List<Pair<Long, Int>>,
        threshold: Int,
        motFn: ((Long) -> Int?)?
    ): Sleep {
        val inSleep = tl.filter { it.first >= ep.startMs && it.first <= ep.endMs }
        val ph = sleepPhases(inSleep, threshold, motFn)
        val sleepMs = ph.deepMs + ph.lightMs + ph.remMs
        return Sleep(
            startMs = ep.startMs,
            endMs = ep.endMs,
            durationMs = ep.endMs - ep.startMs,
            avgBpm = ep.avgBpm,
            deepPct = if (sleepMs > 0) (ph.deepMs * 100.0 / sleepMs).roundToInt() else 0,
            remPct = if (sleepMs > 0) (ph.remMs * 100.0 / sleepMs).roundToInt() else 0,
            deepMs = ph.deepMs,
            lightMs = ph.lightMs,
            remMs = ph.remMs,
            wakeMs = ph.wakeMs,
            wakeCount = ph.wakeCount,
            latencyMs = ep.latencyMs
        )
    }

    private fun clamp01(v: Double): Double = v.coerceIn(0.0, 1.0)

    // Дневной сон (напы) и главный ночной сон — оба продукта sleepMachine:
    // отбор эпизодов в analyze (главный — доля ночи, напы — бодрствующая
    // часть дня 20–90 мин, днём вход в сон заметно строже ночного).

    /** Медиана списка (пустой → null). */
    private fun medianOf(v: List<Int>): Int? {
        if (v.isEmpty()) return null
        val s = v.sorted()
        return s[s.size / 2]
    }

    /** Полночь дня по метке времени. */
    private fun dayStart(ts: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dayKey(ts: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        return String.format(
            java.util.Locale.US, "%04d-%02d-%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
    }
}
