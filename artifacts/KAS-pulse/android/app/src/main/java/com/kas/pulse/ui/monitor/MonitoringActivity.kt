package com.kas.pulse.ui.monitor

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.kas.pulse.ble.HeartRateHub
import com.kas.pulse.ble.MotionSourceManager
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.monitor.PersonalModel
import com.kas.pulse.data.monitor.WellnessAnalyzer
import com.kas.pulse.data.prefs.ReadinessTestStore
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.databinding.ActivityMonitoringBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Окно «Мониторинг» (кнопка в строке заголовка главного экрана):
 * сводка дня (готовность, сон, пульс покоя, HRV), виды активности
 * дня с калориями по виду и полоса-таймлайн. Строка навигации под
 * шапкой листает дни: ‹ «Сегодня, 26 сентября» ›. Строки «Сон» и
 * «Пульс покоя» кликабельны — открывают фулскрин-диаграммы ночи
 * (фазы, пробуждения, дневной сон) и суток (зоны пульса, активности),
 * тоже с навигацией по дням. Внизу — заключение по текущему
 * состоянию организма, рекомендации и кнопка «ИИ-разбор дня»,
 * ниже — кардиоскрининг: 5 проверок красных флагов (покой,
 * non-dipping, HRR, E:I, регулярность RR — повод обследоваться,
 * не диагноз).
 *
 * Данные обновляются каждые 30 секунд, пока окно открыто.
 */
class MonitoringActivity : AppCompatActivity(), HeartRateHub.Listener {

    private lateinit var binding: ActivityMonitoringBinding
    private lateinit var prefs: UserPreferences

    /** Выбранный день (полночь); 0 — сегодня. */
    private var selectedDayMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private var refreshRunnable: Runnable? = null

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** Лупа шкалы активности (полоса видов активности).
     *  lazy: активность при создании поля ещё не привязана к контексту —
     *  ActStripLoupe читает ресурсы, поэтому создаём при первом обращении. */
    private val actLoupe by lazy { ActStripLoupe(this) }
    /** Результат последнего рендера — данные для лупы полосы. */
    private var lastResult: WellnessAnalyzer.Result? = null
    /** Курсор полосы активности (2.14.2): тонкая вертикальная линия над
     *  пальцем — дубль центр-линии лупы. Полоса собрана из View-срезов
     *  (не canvas), поэтому курсор — отдельный View в зоне-FrameLayout. */
    private var actCursor: View? = null

    // ── Жизненный цикл ────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMonitoringBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = UserPreferences(this)

        // Подложка полосы: пустые участки (нет данных, хвост дня) видны
        // тёмной базой, как в эталоне (2.14.1)
        binding.actBar.background = GradientDrawable().apply {
            setColor(0xFF0D0D1A.toInt())
            cornerRadius = dp(8).toFloat()
        }

        binding.tvMonBack.setOnClickListener { finish() }

        // Строка «Сон» → ночная диаграмма с фазами и пробуждениями
        binding.rowSleep.setOnClickListener { showChart(true) }
        // Строка «Пульс покоя» → суточная диаграмма пульса
        binding.rowBody.setOnClickListener { showChart(false) }

        // Лупа шкалы активности: касание и протяжка по полосе (зона шире
        // самой полосы) — 10-минутное увеличение под пальцем: кривая
        // пульса + полоса видов, вид активности и точное время в шапке
        binding.actBarZone.setOnTouchListener { v, ev ->
            val res = lastResult
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (res != null) {
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        actLoupe.show(v, ev.x, ev.y, res)
                        showActCursor(ev.x)     // курсор на самой полосе (2.14.2)
                    }
                    res != null
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    actLoupe.hide()
                    hideActCursor()
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    if (ev.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                    true
                }
                else -> false
            }
        }

        // Кнопка «ТЕСТ» в строке готовности → тест готовности
        binding.btnReadinessTest.setOnClickListener { ReadinessTestDialog.show(this) }

        // «🤖 ИИ-разбор дня» в карточке заключения → диалог ИИ-коуча
        binding.btnAiCoach.setOnClickListener { AiCoachDialog.show(this, lastResult) }

        // Навигация по дням
        binding.tvMonPrev.setOnClickListener { shiftDay(-1) }
        binding.tvMonNext.setOnClickListener { shiftDay(1) }
    }

    override fun onResume() {
        super.onResume()
        render()
        // Живые данные: пульс и состояние датчика
        HeartRateHub.addListener(this)
        updateLiveHr(HeartRateHub.lastBpm)
        startRefreshTicker()
    }

    override fun onPause() {
        super.onPause()
        HeartRateHub.removeListener(this)
        stopRefreshTicker()
        actLoupe.hide()
        hideActCursor()
    }

    /** Курсор полосы: линия 2×32 dp (высота полосы) по центру пальца;
     *  создаётся один раз и переиспользуется между касаниями. */
    private fun showActCursor(x: Float) {
        val zone = binding.actBarZone
        val cur = actCursor ?: View(this).apply {
            setBackgroundColor(0xFF29D9FF.toInt())
            layoutParams = FrameLayout.LayoutParams(dp(2), dp(32), Gravity.CENTER_VERTICAL)
            zone.addView(this)
        }.also { actCursor = it }
        cur.translationX = x - dp(1)
        cur.visibility = View.VISIBLE
    }

    private fun hideActCursor() {
        actCursor?.visibility = View.GONE
    }

    // ── Обновление раз в 30 секунд ────────────────────────────────────────────

    private fun startRefreshTicker() {
        stopRefreshTicker()
        refreshRunnable = object : Runnable {
            override fun run() {
                render()
                handler.postDelayed(this, REFRESH_MS)
            }
        }
        handler.postDelayed(refreshRunnable!!, REFRESH_MS)
    }

    private fun stopRefreshTicker() {
        refreshRunnable?.let { handler.removeCallbacks(it) }
        refreshRunnable = null
    }

    // ── Отрисовка ─────────────────────────────────────────────────────────────

    /** Анализ выбранного дня (0 — сегодня). Личный отступ порога фаз сна и
     *  личный пульс покоя — из персональной калибровки (PersonalModel). */
    private fun analyze(dayMs: Long = selectedDayMs): WellnessAnalyzer.Result? {
        val profile = prefs.loadProfile()
        val days = MonitorStore.get(this).snapshot()
        val tests = ReadinessTestStore(this).getAll()
        val cal = PersonalModel.compute(
            days,
            tests,
            prefs.loadCalibResetMs(),
            profile.sleepFromHour,
            profile.sleepToHour
        )
        return WellnessAnalyzer.analyze(
            days,
            profile,
            recentWorkouts(dayMs),
            dayTs = dayMs,
            sleepMarginBpm = cal.sleepMarginBpm,
            personalRestHr = cal.restHrBpm,
            savedWorkouts = WorkoutStore(this).getAll(),
            testRecords = tests,
            // идущая ручная тренировка — приоритет над автосессиями фона
            activeWorkoutWindow = MotionSourceManager.workoutStartMs.takeIf { it > 0L }
                ?.let { it to System.currentTimeMillis() }
        )
    }

    private fun render() {
        val result = analyze()
        lastResult = result
        renderDayNav()
        renderResult(result)
        renderStatus(result)
        renderConclusion(result)
        renderScreening(result)
    }

    // ── Навигация по дням ─────────────────────────────────────────────────────

    /** Дни с точками записи + сегодняшний. */
    private fun availableDays(): List<Long> {
        val set = HashSet<Long>()
        MonitorStore.get(this).snapshot().forEach { rec ->
            if (rec.times.isNotEmpty()) set.add(dayStartOfKey(rec.date))
        }
        set.add(dayStart(System.currentTimeMillis()))
        return set.sorted()
    }

    private fun dayStartOfKey(key: String): Long {
        val p = key.split("-")
        if (p.size < 3) return 0L
        val cal = Calendar.getInstance().apply {
            set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun dayStart(ts: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = ts
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /** «Сегодня, 26 сентября» / «Вчера, 25 сентября» / «25 сентября». */
    private fun dayLabel(dayMs: Long): String {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = dayMs }
        val month = cal.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale("ru")) ?: ""
        val base = "${cal.get(Calendar.DAY_OF_MONTH)} $month"
        return when (dateKeyFmt.format(Date(dayMs))) {
            dateKeyFmt.format(Date(now)) -> "Сегодня, $base"
            dateKeyFmt.format(Date(now - 86_400_000L)) -> "Вчера, $base"
            else -> base
        }
    }

    /** «26 сент.» для тостов. */
    private fun dayShort(dayMs: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = dayMs }
        val month = cal.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale("ru")) ?: ""
        return "${cal.get(Calendar.DAY_OF_MONTH)} $month"
    }

    private fun renderDayNav() {
        val dayMs = if (selectedDayMs == 0L) dayStart(System.currentTimeMillis()) else selectedDayMs
        val days = availableDays()
        val i = days.indexOf(dayMs)
        binding.tvMonDay.text = dayLabel(dayMs)
        binding.tvMonPrev.isEnabled = i > 0
        binding.tvMonPrev.alpha = if (i > 0) 1f else 0.3f
        binding.tvMonNext.isEnabled = i in 0 until days.size - 1
        binding.tvMonNext.alpha = if (i in 0 until days.size - 1) 1f else 0.3f
    }

    private fun shiftDay(dir: Int) {
        val today = dayStart(System.currentTimeMillis())
        val dayMs = if (selectedDayMs == 0L) today else selectedDayMs
        val days = availableDays()
        val i = days.indexOf(dayMs)
        if (i < 0) return
        val ni = i + dir
        if (ni < 0 || ni >= days.size || days[ni] > today) return
        selectedDayMs = days[ni]
        render()
        updateLiveHr(HeartRateHub.lastBpm)
    }

    private fun renderResult(result: WellnessAnalyzer.Result?) {
        if (result == null || (result.sleep == null && result.recordedMin == null)) {
            binding.cardToday.visibility = View.GONE
        } else {
            binding.cardToday.visibility = View.VISIBLE
            val color = when {
                result.readiness >= 75 -> 0xFF43D17C.toInt()
                result.readiness >= 50 -> 0xFFFFCA28.toInt()
                else -> 0xFFFF5252.toInt()
            }
            binding.tvTodayScore.text = result.readiness.toString()
            binding.tvTodayScore.setTextColor(color)
            binding.tvTodayVerdict.text = result.verdict
            binding.tvTodayVerdict.setTextColor(color)

            binding.tvTodaySleep.text = result.sleep?.let {
                buildString {
                    append("Сон ${fmtDayDur(it.durationMs)} · во сне ${it.avgBpm}")
                    append(" · глубина ${it.deepPct}%")
                    append(" · REM ${it.remPct}%")
                    if (it.wakeCount > 0) append(" · пробуждений ${it.wakeCount}")
                    val napMs = result.naps.sumOf { n -> n.durationMs }
                    if (napMs > 0) append(" · дневной ${fmtDayDur(napMs)}")
                }
            } ?: "Сон: данных за прошедшую ночь нет"

            binding.tvTodayBody.text =
                (result.restingHr?.let { "Пульс покоя $it" } ?: "Пульс покоя —") +
                    (result.dayKcal?.let {
                        " · ${if (result.isToday) "сегодня" else "за день"} ≈ $it ккал"
                    } ?: "")

            binding.tvTodayStress.text =
                (result.hrvMs?.let { "HRV $it мс" } ?: "HRV: нет RR-данных") +
                    (result.stress?.let { " · стресс $it/100" } ?: "") +
                    (result.recordedMin?.let { " · записано ${fmtDayDur(it * 60_000L)}" } ?: "")
        }

        // Активности дня
        if (result == null || result.activities.isEmpty()) {
            binding.cardActivity.visibility = View.GONE
            binding.actEmpty.visibility = View.VISIBLE
        } else {
            binding.cardActivity.visibility = View.VISIBLE
            binding.actEmpty.visibility = View.GONE

            // «Сейчас» — последнее классифицированное окно (для прошлых дней — «в конце дня»)
            result.currentActivity?.let { cur ->
                binding.tvActIco.text = cur.type.icon
                binding.tvActName.text = cur.type.label
                binding.tvActName.setTextColor(cur.type.color)
                binding.tvActSub.text =
                    (if (result.isToday) "сейчас" else "в конце дня") +
                        " · пульс окна ~${cur.avgBpm.toInt()} уд/мин"
            }

            // Полоса дня: отрезки по видам активности на АБСОЛЮТНОЙ шкале
            // времени — промежутки без данных (датчик отключён/нет сигнала)
            // и хвост после последней точки остаются пустыми, ничего не
            // растягивается (2.14.1)
            val actBar = binding.actBar
            actBar.removeAllViews()
            val from = result.actFromMs ?: 0L
            val to = result.actToMs ?: 0L
            val span = (to - from).coerceAtLeast(1L)
            fun addSlice(ms: Long, color: Int?) {
                if (ms <= 0L) return
                actBar.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT,
                        maxOf(ms.toFloat() / span, 0.001f)
                    )
                    if (color != null) setBackgroundColor(color)
                })
            }
            var cursor = from
            result.timeline.forEach { seg ->
                addSlice(seg.startMs - cursor, null)      // промежуток без данных
                addSlice(seg.durationMs, seg.type.color)
                cursor = seg.startMs + seg.durationMs
            }
            addSlice(to - cursor, null)                   // хвост после последней точки
            binding.tvActFrom.text = result.actFromMs?.let { timeFmt.format(Date(it)) } ?: ""
            binding.tvActTo.text = result.actToMs?.let { timeFmt.format(Date(it)) } ?: ""

            // Строки по видам: дольше — выше
            val rows = binding.actRows
            rows.removeAllViews()
            result.activities.forEach { a ->
                rows.addView(actRow(a))
            }
            // Автосессии фона с 2.14.0 в окне мониторинга не показываются:
            // расчёт сохранён в Result.autoSessions для будущего журнала
            binding.tvActTotal.text = "СОЖЖЕНО ЗА ДЕНЬ ≈ ${result.dayKcal ?: 0} ккал"
        }
    }

    /** Карточка «Заключение» (низ окна): уровень состояния, факты, рекомендации. */
    private fun renderConclusion(result: WellnessAnalyzer.Result?) {
        val con = result?.conclusion
        if (con == null) {
            binding.cardConclusion.visibility = View.GONE
            binding.conEmpty.visibility = View.VISIBLE
            return
        }
        binding.conEmpty.visibility = View.GONE
        binding.cardConclusion.visibility = View.VISIBLE

        val color = when (con.level) {
            WellnessAnalyzer.ConLevel.BAD -> 0xFFFF5252.toInt()
            WellnessAnalyzer.ConLevel.WARN -> 0xFFFFCA28.toInt()
            WellnessAnalyzer.ConLevel.GOOD -> 0xFF43D17C.toInt()
        }
        binding.conIco.text = when (con.level) {
            WellnessAnalyzer.ConLevel.BAD -> "🔴"
            WellnessAnalyzer.ConLevel.WARN -> "🟡"
            WellnessAnalyzer.ConLevel.GOOD -> "🟢"
        }
        binding.conTitle.text = con.title
        binding.conTitle.setTextColor(color)
        binding.conSub.text = con.sub

        binding.conFacts.removeAllViews()
        con.facts.forEach { binding.conFacts.addView(conRow(it, fact = true)) }
        binding.conAdvice.removeAllViews()
        con.advice.forEach { binding.conAdvice.addView(conRow(it, fact = false)) }
    }

    /** Строка заключения: иконка + текст (факт — приглушённый, совет — светлый). */
    private fun conRow(item: WellnessAnalyzer.ConItem, fact: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(7), 0, dp(6))
        }
        row.addView(TextView(this).apply {
            text = item.ico
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        row.addView(TextView(this).apply {
            text = item.text
            setTextColor(if (fact) 0xFFB0B0CC.toInt() else 0xFFE8E8F5.toInt())
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(10) }
        })
        return row
    }

    // ── Кардиоскрининг ─────────────────────────────────────────────────────────

    /** Карточка «Кардиоскрининг»: 5 проверок красных флагов (не диагноз). */
    private fun renderScreening(result: WellnessAnalyzer.Result?) {
        val items = result?.screening ?: emptyList()
        if (items.isEmpty()) {
            binding.cardScreening.visibility = View.GONE
            binding.scrEmpty.visibility = View.VISIBLE
            return
        }
        binding.scrEmpty.visibility = View.GONE
        binding.cardScreening.visibility = View.VISIBLE
        binding.scrRows.removeAllViews()
        items.forEach { binding.scrRows.addView(scrRow(it)) }
    }

    /** Строка проверки: иконка · название + пояснение · значение справа. */
    private fun scrRow(it: WellnessAnalyzer.ScreenItem): View {
        val color = when (it.state) {
            WellnessAnalyzer.ScrState.OK -> 0xFF43D17C.toInt()
            WellnessAnalyzer.ScrState.WARN -> 0xFFFFCA28.toInt()
            WellnessAnalyzer.ScrState.FLAG -> 0xFFFF5252.toInt()
            WellnessAnalyzer.ScrState.NODATA -> 0xFF78909C.toInt()
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
        }
        row.addView(TextView(this).apply {
            text = it.ico
            textSize = 16f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        val txt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        txt.addView(TextView(this).apply {
            text = it.name
            setTextColor(0xFFE3E3F5.toInt())
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
        })
        txt.addView(TextView(this).apply {
            text = it.note
            setTextColor(0xFF78909C.toInt())
            textSize = 11f
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(txt)
        row.addView(TextView(this).apply {
            text = it.value
            setTextColor(color)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, 0, 0)
        })
        return row
    }

    /** Строка состояния мониторинга под шапкой. */
    private fun renderStatus(result: WellnessAnalyzer.Result? = null) {
        val connected = HeartRateHub.state == HeartRateHub.State.CONNECTED
        binding.monStatus.text = when {
            !prefs.isMonitoringEnabled() ->
                "Мониторинг выключен — тумблер в ⚙ Настройках"
            connected -> {
                val rec = result?.recordedMin
                // источник движения каскада: 📐 нагрудник с RSCS — приоритет,
                // 📐 телефон — шагомер/акселерометр; нет — кардио-эвристика
                val src = MotionSourceManager.activeSourceLabel()
                "Мониторинг идёт — пульс записывается каждые 10 с" +
                    (rec?.let { " · записано ${fmtDayDur(it * 60_000L)}" } ?: "") +
                    (src?.let { " · 📐 $it" } ?: "") +
                    (HeartRateHub.batteryLevel?.let { " · 🔋 $it%" } ?: "")
            }
            else -> "Мониторинг включён — ожидает подключения датчика"
        }
    }

    /** Строка вида: иконка · название (цвет вида) · время · калории. */
    private fun actRow(a: WellnessAnalyzer.ActivityAgg): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
        }
        row.addView(TextView(this).apply {
            text = a.type.icon
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        row.addView(TextView(this).apply {
            text = a.type.label
            setTextColor(a.type.color)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(10) }
        })
        row.addView(TextView(this).apply {
            text = fmtDayDur(a.durationMs)
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        row.addView(TextView(this).apply {
            // средний расход: калории / минуты вида
            val min = a.durationMs / 60000.0
            text = "%.1f ккал/мин".format(if (min > 0) a.kcal / min else 0.0)
            setTextColor(0xFFB0B0CC.toInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(14) }
        })
        row.addView(TextView(this).apply {
            text = "${a.kcal.toInt()} ккал"
            setTextColor(0xFFFFEE58.toInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(14) }
        })
        return row
    }

    // ── Диаграммы ─────────────────────────────────────────────────────────────

    /** Диаграмма сна (фазы, пробуждения) или суточная — по клику в строках.
     *  Диалог листает дни сам: получает список дней и лямбду анализа. */
    private fun showChart(night: Boolean) {
        val dayMs = if (selectedDayMs == 0L) dayStart(System.currentTimeMillis()) else selectedDayMs
        val result = analyze(dayMs) ?: run {
            Toast.makeText(this, "Данных мониторинга пока нет", Toast.LENGTH_SHORT).show()
            return
        }
        val analyzeDay = { target: Long -> analyze(target) }
        if (night) {
            val sl = result.sleep
            if (sl == null || result.nightPoints.size < 2) {
                Toast.makeText(this, "Сон за ${dayShort(dayMs)} не найден", Toast.LENGTH_SHORT).show()
                return
            }
            MonChartDialog.showNight(this, result, availableDays(), analyzeDay)
        } else {
            if (result.dayPoints.size < 2) {
                Toast.makeText(this, "Записи пульса за ${dayShort(dayMs)} нет", Toast.LENGTH_SHORT).show()
                return
            }
            MonChartDialog.showDay(this, result, availableDays(), analyzeDay)
        }
    }

    // ── HeartRateHub.Listener (колбеки BLE, поток Binder) ─────────────────────

    override fun onHubConnecting() = runOnUiThread { renderStatus() }

    override fun onHubConnected(deviceName: String) = runOnUiThread {
        renderStatus()
        updateLiveHr(HeartRateHub.lastBpm)
    }

    override fun onHubDisconnected() = runOnUiThread {
        renderStatus()
        updateLiveHr(0)
    }

    override fun onHubHeartRate(bpm: Int) = runOnUiThread { updateLiveHr(bpm) }

    override fun onHubBattery(level: Int) = runOnUiThread { renderStatus() }

    override fun onHubError(message: String) = Unit

    private fun updateLiveHr(bpm: Int) {
        val today = selectedDayMs == 0L || selectedDayMs == dayStart(System.currentTimeMillis())
        binding.tvActBpm.text = if (bpm > 0 && today) bpm.toString() else "--"
    }

    // ── Хелперы ───────────────────────────────────────────────────────────────

    /** Суммарные калории тренировок с вечера дня D — «вчерашняя нагрузка». */
    private fun recentWorkouts(dayMs: Long): List<Pair<Long, Double>> {
        val since = if (dayMs == 0L) {
            dayStart(System.currentTimeMillis()) - 6 * 3600_000L
        } else {
            dayMs - 6 * 3600_000L
        }
        return WorkoutStore(this).getAll()
            .filter { it.endMs > since }
            .map { it.endMs to it.calories }
    }

    /** «7ч 45м»-стиль длительностей. */
    private fun fmtDayDur(ms: Long): String {
        val h = TimeUnit.MILLISECONDS.toHours(ms)
        val m = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
        return String.format(Locale.ROOT, "%dч %02dм", h, m)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REFRESH_MS = 30_000L
    }
}
