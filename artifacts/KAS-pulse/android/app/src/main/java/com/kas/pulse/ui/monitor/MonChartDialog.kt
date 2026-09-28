package com.kas.pulse.ui.monitor

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kas.pulse.data.monitor.WellnessAnalyzer
import com.kas.pulse.data.prefs.UserPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Фулскрин-диалоги окна мониторинга: диаграмма сна с фазами и статистикой
 * (глубокая/лёгкая/быстрая, пробуждения, дневной сон) и суточная диаграмма
 * пульса с зонами, видами активности и итогами дня.
 *
 * Под заголовком — навигация по дням: ‹ «Сегодня, 26 сентября» ›.
 * Диалог получает список доступных дней и лямбду анализа; при смене дня
 * содержимое (диаграмма, легенда, строки) перерисовывается.
 */
object MonChartDialog {

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    // ── Диаграмма сна ─────────────────────────────────────────────────────────

    /** Ночная диаграмма: кривая пульса, порог сна, полоса фаз, маркеры
     *  пробуждений + подробная статистика фаз. */
    fun showNight(
        context: Context,
        initial: WellnessAnalyzer.Result,
        days: List<Long>,
        analyze: (Long) -> WellnessAnalyzer.Result?
    ) {
        val sl0 = initial.sleep ?: return
        if (initial.nightPoints.size < 2) return
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0D0D1A.toInt())
        }

        var currentDay = initial.dayMs
        val title = TextView(context).apply {
            text = "Сон · ${fmtDayDur(sl0.durationMs)}"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        root.addView(buildHeaderBar(context, dp, dialog, title))

        val body = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isFillViewport = true
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }

        // Перерисовка содержимого под выбранный день
        fun rebuild(res: WellnessAnalyzer.Result) {
            val sl = res.sleep ?: return
            content.removeAllViews()

            val chart = MonChartView(context).apply {
                // сжата по высоте в 2 раза; во всю ширину — отрицательные
                // поля компенсируют горизонтальный padding контента (20dp)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(165)
                ).apply { setMargins(-dp(20), 0, -dp(20), 0) }
                setNight(sl, res.threshold, res.nightPoints)
            }
            content.addView(chart)

            // Легенда фаз сна
            content.addView(buildLegend(context, dp, WellnessAnalyzer.SleepPhase.values().map {
                LegendItem(it.label, it.color)
            }))

            // Подробная статистика сна (+ дневной сон)
            val sleepMs = sl.deepMs + sl.lightMs + sl.remMs
            fun pct(ms: Long) = if (sleepMs > 0) "${ms * 100 / sleepMs}%" else "—"
            val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            // Качество сна 1–100 + краткий разбор «почему такая оценка»
            res.sleepQuality?.let { q ->
                val headColor = when {
                    q.score >= 70 -> 0xFF4CE685.toInt()
                    q.score >= 55 -> 0xFFFFB300.toInt()
                    else -> 0xFFFF6E6E.toInt()
                }
                row(context, rows, dp, "⭐ Качество сна", "${q.score}/100 · ${q.verdict}", headColor)
                q.parts.forEach { p ->
                    val mark = if (p.score >= 85) " ✅" else if (p.score < 70) " ⚠" else ""
                    val partColor = when {
                        p.score >= 85 -> 0xFF4CE685.toInt()
                        p.score < 70 -> 0xFFFFB300.toInt()
                        else -> Color.WHITE
                    }
                    row(
                        context, rows, dp,
                        "${p.label} · ${p.weight}%", "${p.score}$mark",
                        partColor, p.note, small = true
                    )
                }
            }
            row(context, rows, dp, "🕘 Начало · конец",
                timeFmt.format(Date(sl.startMs)) + " · " + timeFmt.format(Date(sl.endMs)))
            row(context, rows, dp, "⏱ Длительность", fmtDayDur(sl.durationMs))
            row(context, rows, dp, "🌊 Глубокий сон", "${fmtDayDur(sl.deepMs)} · ${pct(sl.deepMs)}")
            row(context, rows, dp, "🌙 Лёгкий сон", "${fmtDayDur(sl.lightMs)} · ${pct(sl.lightMs)}")
            row(context, rows, dp, "💭 Быстрый (REM)",
                "${fmtDayDur(sl.remMs)} · ${pct(sl.remMs)}", 0xFFFF64A8.toInt())
            row(context, rows, dp, "⚠ Пробуждения",
                "${sl.wakeCount} · ${fmtDayDur(sl.wakeMs)}", 0xFFFFB300.toInt())
            res.naps.forEach { nap ->
                row(context, rows, dp, "😴 Дневной сон",
                    "${fmtDayDur(nap.durationMs)} · " +
                        "${timeFmt.format(Date(nap.startMs))}–${timeFmt.format(Date(nap.endMs))}",
                    0xFF9575FF.toInt())
            }
            row(context, rows, dp, "❤ Средний пульс", "${sl.avgBpm} · порог ${res.threshold}")
            row(context, rows, dp, "📊 HRV за сон",
                res.hrvMs?.let { "$it мс" } ?: "—", 0xFF29D9FF.toInt())
            content.addView(rows)
        }

        fun updateNav(nav: DayNav) {
            val i = days.indexOf(currentDay)
            nav.label.text = dayLabelOf(currentDay)
            setNavEnabled(nav.prev, i > 0)
            setNavEnabled(nav.next, i in 0 until days.size - 1)
        }

        fun trySwitch(nav: DayNav, target: Long) {
            val res = analyze(target)
            val sl = res?.sleep
            if (res == null || sl == null || res.nightPoints.size < 2) {
                Toast.makeText(
                    context, "Сон за ${dayShortOf(target)} не найден", Toast.LENGTH_SHORT
                ).show()
                return
            }
            currentDay = target
            title.text = "Сон · ${fmtDayDur(sl.durationMs)}"
            rebuild(res)
            updateNav(nav)
        }

        val nav = buildDayNav(context, dp)
        nav.prev.setOnClickListener {
            val i = days.indexOf(currentDay)
            if (i > 0) trySwitch(nav, days[i - 1])
        }
        nav.next.setOnClickListener {
            val i = days.indexOf(currentDay)
            if (i in 0 until days.size - 1) trySwitch(nav, days[i + 1])
        }
        root.addView(nav.row)
        rebuild(initial)
        updateNav(nav)

        body.addView(content)
        root.addView(body)
        root.addView(buildFooter(context, dp, dialog))
        showDialog(dialog, root)
    }

    // ── Суточная диаграмма ────────────────────────────────────────────────────

    /** Диаграмма пульса за день: яркие зоны, кривая, полоса видов
     *  активности, итоги дня. */
    fun showDay(
        context: Context,
        initial: WellnessAnalyzer.Result,
        days: List<Long>,
        analyze: (Long) -> WellnessAnalyzer.Result?
    ) {
        if (initial.dayPoints.size < 2) return
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val maxHr = 220 - UserPreferences(context).loadProfile().age

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0D0D1A.toInt())
        }

        var currentDay = initial.dayMs
        val title = TextView(context).apply {
            text = "Пульс за день"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        root.addView(buildHeaderBar(context, dp, dialog, title))

        val body = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isFillViewport = true
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }

        fun rebuild(res: WellnessAnalyzer.Result) {
            content.removeAllViews()

            val chart = MonChartView(context).apply {
                // во всю ширину — отрицательные поля компенсируют
                // горизонтальный padding контента (20dp)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(330)
                ).apply { setMargins(-dp(20), 0, -dp(20), 0) }
                setDay(res.dayPoints, res.timeline, maxHr, res.segKcalPerMin)
            }
            content.addView(chart)

            // Легенда видов активности
            if (res.activities.isNotEmpty()) {
                content.addView(buildLegend(context, dp, res.activities.map {
                    LegendItem(it.type.label, it.type.color)
                }))
            }

            // Статистика дня
            var dMin = Int.MAX_VALUE
            var dMax = 0
            var sum = 0L
            var n = 0
            for (p in res.dayPoints) {
                if (p.second in 30..250) {
                    dMin = minOf(dMin, p.second)
                    dMax = maxOf(dMax, p.second)
                    sum += p.second
                    n++
                }
            }
            val avg = if (n > 0) (sum / n).toInt() else 0
            val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            row(context, rows, dp, "🕘 Время записи",
                timeFmt.format(Date(res.dayPoints.first().first)) + " · " +
                    timeFmt.format(Date(res.dayPoints.last().first)))
            row(context, rows, dp, "❤ Мин · сред · макс",
                "${if (dMin == Int.MAX_VALUE) "—" else dMin} · $avg · ${if (dMax > 0) dMax else "—"}",
                0xFF29D9FF.toInt())
            row(context, rows, dp, "⏱ Записано",
                res.recordedMin?.let { fmtDayDur(it * 60_000L) } ?: "—")
            row(context, rows, dp, "🔥 Калории за день",
                res.dayKcal?.let { "≈ $it ккал" } ?: "—", 0xFFFFEE58.toInt())
            res.naps.forEach { nap ->
                row(context, rows, dp, "😴 Дневной сон",
                    "${fmtDayDur(nap.durationMs)} · " +
                        "${timeFmt.format(Date(nap.startMs))}–${timeFmt.format(Date(nap.endMs))}",
                    0xFF9575FF.toInt())
            }
            res.currentActivity?.let {
                row(context, rows, dp,
                    if (res.isToday) "⚡ Сейчас" else "⚡ В конце дня",
                    "${it.type.icon} ${it.type.label.lowercase(Locale.ROOT)} · ${it.avgBpm.toInt()}")
            }
            content.addView(rows)
        }

        fun updateNav(nav: DayNav) {
            val i = days.indexOf(currentDay)
            nav.label.text = dayLabelOf(currentDay)
            setNavEnabled(nav.prev, i > 0)
            setNavEnabled(nav.next, i in 0 until days.size - 1)
        }

        fun trySwitch(nav: DayNav, target: Long) {
            val res = analyze(target)
            if (res == null || res.dayPoints.size < 2) {
                Toast.makeText(
                    context, "Записи пульса за ${dayShortOf(target)} нет", Toast.LENGTH_SHORT
                ).show()
                return
            }
            currentDay = target
            rebuild(res)
            updateNav(nav)
        }

        val nav = buildDayNav(context, dp)
        nav.prev.setOnClickListener {
            val i = days.indexOf(currentDay)
            if (i > 0) trySwitch(nav, days[i - 1])
        }
        nav.next.setOnClickListener {
            val i = days.indexOf(currentDay)
            if (i in 0 until days.size - 1) trySwitch(nav, days[i + 1])
        }
        root.addView(nav.row)
        rebuild(initial)
        updateNav(nav)

        body.addView(content)
        root.addView(body)
        root.addView(buildFooter(context, dp, dialog))
        showDialog(dialog, root)
    }

    // ── Общие элементы ────────────────────────────────────────────────────────

    private data class LegendItem(val label: String, val color: Int)

    /** Строка навигации по дням: ‹ подпись ›. */
    private class DayNav(
        val row: LinearLayout,
        val label: TextView,
        val prev: TextView,
        val next: TextView
    )

    private fun buildHeaderBar(
        context: Context,
        dp: (Int) -> Int,
        dialog: Dialog,
        title: TextView
    ): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(16), dp(6))
        }
        val back = TextView(context).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { dialog.dismiss() }
        }
        bar.addView(back)
        bar.addView(title)
        return bar
    }

    private fun buildDayNav(context: Context, dp: (Int) -> Int): DayNav {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(2), dp(12), dp(2))
        }
        val prev = navButton(context, "‹", dp)
        val label = TextView(context).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        val next = navButton(context, "›", dp)
        row.addView(prev)
        row.addView(label)
        row.addView(next)
        return DayNav(row, label, prev, next)
    }

    private fun navButton(context: Context, txt: String, dp: (Int) -> Int): TextView =
        TextView(context).apply {
            text = txt
            setTextColor(0xFFB0B0CC.toInt())
            textSize = 18f
            gravity = Gravity.CENTER
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(32))
        }

    private fun setNavEnabled(button: TextView, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.3f
    }

    /** «Сегодня, 26 сентября» / «Вчера, 25 сентября» / «25 сентября». */
    private fun dayLabelOf(dayMs: Long): String {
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
    private fun dayShortOf(dayMs: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = dayMs }
        val month = cal.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale("ru")) ?: ""
        return "${cal.get(Calendar.DAY_OF_MONTH)} $month"
    }

    private fun buildLegend(context: Context, dp: (Int) -> Int, items: List<LegendItem>): View {
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        items.forEach { item ->
            val entry = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(12) }
            }
            entry.addView(View(context).apply {
                setBackgroundColor(item.color)
                layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
            })
            entry.addView(TextView(context).apply {
                text = item.label
                setTextColor(0xFFB0B0CC.toInt())
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
            })
            wrap.addView(entry)
        }
        return wrap
    }

    private fun row(
        context: Context,
        container: LinearLayout,
        dp: (Int) -> Int,
        label: String,
        value: String,
        color: Int = Color.WHITE,
        note: String? = null,
        small: Boolean = false
    ) {
        val topPad = dp(if (small) 7 else 9)
        val botPad = dp(if (small) 3 else 9)
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, topPad, 0, botPad)
        }
        line.addView(TextView(context).apply {
            text = label
            setTextColor(0xFF9E9EB8.toInt())
            textSize = if (small) 12f else 13.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        line.addView(TextView(context).apply {
            text = value
            setTextColor(color)
            textSize = if (small) 12f else 13.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        if (note != null) {
            // строка + пояснение «почему» под ней, внутри одного блока
            container.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(line)
                addView(TextView(context).apply {
                    text = note
                    setTextColor(0xFF78909C.toInt())
                    textSize = 11.5f
                    setPadding(dp(2), 0, 0, dp(7))
                })
            })
        } else {
            container.addView(line)
        }
        container.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
            )
            setBackgroundColor(0xFF22223A.toInt())
        })
    }

    private fun buildFooter(context: Context, dp: (Int) -> Int, dialog: Dialog): TextView =
        TextView(context).apply {
            text = "Закрыть"
            setTextColor(0xFFB0B0CC.toInt())
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { dialog.dismiss() }
        }

    private fun showDialog(dialog: Dialog, root: LinearLayout) {
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(0xFF0D0D1A.toInt()))
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        dialog.show()
    }

    /** «7ч 45м»-стиль длительностей (как в окне мониторинга). */
    private fun fmtDayDur(ms: Long): String {
        val h = TimeUnit.MILLISECONDS.toHours(ms)
        val m = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
        return String.format(Locale.ROOT, "%dч %02dм", h, m)
    }
}
