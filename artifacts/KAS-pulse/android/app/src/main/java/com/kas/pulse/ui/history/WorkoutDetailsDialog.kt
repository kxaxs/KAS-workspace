package com.kas.pulse.ui.history

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.ui.common.deepBlack
import com.kas.pulse.ui.main.HeartRateChartView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Фулскрин-диалог «Детали тренировки»: итоги во весь экран, яркая
 * диаграмма пульса (vivid-режим), три крупные цифры (мин/сред/макс)
 * и строки итогов — включая тип тренировки (меняется прямо отсюда,
 * калории пересчитываются по правилам типа). Общий для главного
 * экрана и окна истории.
 */
object WorkoutDetailsDialog {

    fun show(
        context: android.content.Context,
        w: SavedWorkout,
        profile: UserProfile?,
        onChanged: () -> Unit = {}
    ) {
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val dateFmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        // Тип: сохранённый или автолёт по диаграмме (старые записи без типа)
        val type = w.type ?: WorkoutTypes.detect(w.samples, profile)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0D0D1A.toInt())
        }

        // ── Шапка: «‹» + название ─────────────────────────────────────────────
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
        val title = TextView(context).apply {
            text = w.name
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bar.addView(back)
        bar.addView(title)
        root.addView(bar)

        // ── Тело: прокручиваемые детали ───────────────────────────────────────
        val body = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isFillViewport = true
        }
        val bodyContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }

        // Диаграмма пульса — яркая (vivid), крупная
        if (w.samples.isNotEmpty()) {
            val chart = HeartRateChartView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(260)
                ).apply { topMargin = dp(4) }
                setVivid(true)
                // Лупа: касание и протяжка — 10-минутное увеличение под пальцем
                setLoupeEnabled(true)
                // Распределение по зонам — подписи прямо на полосах диаграммы
                setZoneShares(WorkoutTypes.zoneShares(w.samples, profile, w.durationMs), w.durationMs)
                // Фиксированная ось: от начала до конца сохранённой тренировки
                update(profile, w.startMs, w.samples, w.endMs)
            }
            bodyContent.addView(chart)
        }

        // Три цифры: мин / сред / макс пульс — яркие и контрастные
        val det3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF1A1A2E.toInt())
            setPadding(0, dp(2), 0, dp(2))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        fun bigNum(value: String, label: String, color: Int) {
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(0, dp(12), 0, dp(10))
            }
            col.addView(TextView(context).apply {
                text = value
                setTextColor(color)
                textSize = 26f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            })
            col.addView(TextView(context).apply {
                text = label
                setTextColor(0xFF78909C.toInt())
                textSize = 10f
                letterSpacing = 0.1f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            })
            det3.addView(col)
        }
        bigNum(w.minHr.toString(), "МИН. ПУЛЬС", 0xFF29D9FF.toInt())
        bigNum(w.avgHr.toString(), "СРЕДНИЙ ПУЛЬС", 0xFFFF64A8.toInt())
        bigNum(w.maxHr.toString(), "МАКС. ПУЛЬС", 0xFFFFB300.toInt())
        bodyContent.addView(det3)

        // Строки итогов
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, 0)
        }
        val dur = String.format(
            Locale.ROOT, "%02d:%02d:%02d",
            TimeUnit.MILLISECONDS.toHours(w.durationMs),
            TimeUnit.MILLISECONDS.toMinutes(w.durationMs) % 60,
            TimeUnit.MILLISECONDS.toSeconds(w.durationMs) % 60
        )
        val perMin = w.calories / (w.durationMs / 60_000.0).coerceAtLeast(1.0)
        fun row(label: String, value: String, color: Int = Color.WHITE) {
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(9), 0, dp(9))
            }
            r.addView(TextView(context).apply {
                text = label
                setTextColor(0xFF9E9EB8.toInt())
                textSize = 13.5f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            r.addView(TextView(context).apply {
                text = value
                setTextColor(color)
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            val div = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                )
                setBackgroundColor(0xFF22223A.toInt())
            }
            rows.addView(r)
            rows.addView(div)
        }
        // Тип тренировки: тап по строке → смена типа (калории пересчитаются)
        fun typeRow() {
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(9), 0, dp(9))
                isClickable = true
                val tv = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { openTypePicker(context, dialog, w, profile, onChanged) }
            }
            r.addView(TextView(context).apply {
                text = "🏷 Тип"
                setTextColor(0xFF9E9EB8.toInt())
                textSize = 13.5f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val value = type.ico + " " + type.label + "  изменить"
            val span = SpannableString(value)
            val at = value.indexOf("изменить")
            span.setSpan(
                ForegroundColorSpan(0xFF9575FF.toInt()), at, value.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            r.addView(TextView(context).apply {
                text = span
                setTextColor(0xFF9575FF.toInt())
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            val div = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                )
                setBackgroundColor(0xFF22223A.toInt())
            }
            rows.addView(r)
            rows.addView(div)
        }
        val fmtMin = { ms: Long -> TimeUnit.MILLISECONDS.toMinutes(ms).toString() + " мин" }
        fun extraRows() {
            if (w.samples.size < 4) return
            when (type) {
                WorkoutTypes.Kind.AERO -> {
                    // Распределение по зонам — подписи прямо на полосах
                    // диаграммы (setZoneShares); в строках — только итог
                    val sh = WorkoutTypes.zoneShares(w.samples, profile, w.durationMs)
                    var dom = 0
                    for (z in 1..4) if (sh[z] > sh[dom]) dom = z
                    val zr = WorkoutTypes.zoneRange(profile, dom)
                    row("⚖️ Основная зона", "ЗОНА " + (dom + 1) + " · " + zr.first + "–" + zr.last, 0xFF9575FF.toInt())
                }
                WorkoutTypes.Kind.STR -> {
                    val b = WorkoutTypes.blocks(w.samples, 30_000L)
                    row("🏋️ Подходы", "≈ " + b.blocks, 0xFF9575FF.toInt())
                    row("⏱ Работа / отдых", fmtMin(b.highMs) + " / " + fmtMin(b.lowMs))
                }
                WorkoutTypes.Kind.MIXED -> {
                    val b = WorkoutTypes.blocks(w.samples, 30_000L)
                    row("🔁 Интервалы", "≈ " + b.blocks, 0xFF9575FF.toInt())
                    row("⏱ Высокая / восстановление", fmtMin(b.highMs) + " / " + fmtMin(b.lowMs))
                }
            }
        }
        row("📅 Дата", dateFmt.format(Date(w.startMs)), 0xFF4CE685.toInt())
        row("🕘 Начало · окончание", timeFmt.format(Date(w.startMs)) +
            " · " + timeFmt.format(Date(w.endMs)))
        row("⏱ Общее время", dur)
        typeRow()
        row("🔥 Калории", String.format(Locale.ROOT, "%.1f", w.calories) + " ккал · " +
            String.format(Locale.ROOT, "%.1f", perMin) + "/мин", 0xFFFFEE58.toInt())
        // Интенсивность 0–10 (2.14.7): средневзвешенная зона (TRIMP-подход)
        val inten = WorkoutTypes.intensity10(w.samples, profile, w.durationMs)
        row("⚡ Интенсивность",
            if (inten != null) String.format(Locale.ROOT, "%.1f", inten) + " / 10 · " +
                WorkoutTypes.intensityLabel(inten) else "—",
            0xFFFFB300.toInt())
        extraRows()
        bodyContent.addView(rows, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        val note = TextView(context).apply {
            text = "Диаграмма: касание и протяжка — лупа, 10-минутное увеличение участка под пальцем; справа на полосах зон — время и доля тренировки."
            setTextColor(0xFF78909C.toInt())
            textSize = 11f
            setPadding(0, dp(10), 0, dp(2))
        }
        bodyContent.addView(note)
        body.addView(bodyContent)
        root.addView(body)

        // ── Подвал: кнопка «Закрыть» ──────────────────────────────────────────
        val close = TextView(context).apply {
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
        root.addView(close)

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

    /**
     * Смена типа сохранённой тренировки: вертикальный список вариантов
     * (Авто + три типа). При выборе калории пересчитываются по правилам
     * типа, запись обновляется в истории, детали переоткрываются.
     */
    private fun openTypePicker(
        context: android.content.Context,
        detailsDialog: Dialog,
        w: SavedWorkout,
        profile: UserProfile?,
        onChanged: () -> Unit
    ) {
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val auto = WorkoutTypes.detect(w.samples, profile)

        val picker = AlertDialog.Builder(context)
            .setTitle("Тип тренировки")
            .setMessage("Текущий: " + (w.type ?: auto).label + " · " +
                String.format(Locale.ROOT, "%.0f", w.calories) + " ккал. " +
                "При смене типа калории пересчитаются по правилам типа.")
            .setNegativeButton("Отмена", null)
            .create()

        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        fun option(pick: WorkoutTypes.Kind?, ico: String, label: String, hint: String) {
            val opt = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
                background = GradientDrawable().apply {
                    setColor(0xFF0D0D1A.toInt())
                    setStroke(dp(1), 0xFF2D2D4A.toInt())
                    cornerRadius = dp(12).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    val newType = pick ?: auto
                    val restThr = WorkoutTypes.currentRestActThrBpm(context)
                    val updated = w.copy(
                        type = newType,
                        calories = WorkoutTypes.calcKcal(w.samples, newType, profile, restThr)
                    )
                    WorkoutStore(context).update(updated)
                    Toast.makeText(
                        context,
                        "Пересчитано: " + String.format(Locale.ROOT, "%.0f", updated.calories) +
                            " ккал · " + newType.label,
                        Toast.LENGTH_SHORT
                    ).show()
                    onChanged()
                    picker.dismiss()
                    detailsDialog.dismiss()
                    show(context, updated, profile, onChanged)
                }
            }
            opt.addView(TextView(context).apply {
                text = "$ico $label"
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            })
            opt.addView(TextView(context).apply {
                text = hint
                setTextColor(0xFFB0B0CC.toInt())
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            })
            list.addView(opt)
        }
        option(null, "🤖", "Авто — " + auto.label, "по форме кривой пульса")
        option(WorkoutTypes.Kind.AERO, "🏃", "Аэробная", WorkoutTypes.Kind.AERO.hint)
        option(WorkoutTypes.Kind.MIXED, "🔁", "Смешанная", WorkoutTypes.Kind.MIXED.hint)
        option(WorkoutTypes.Kind.STR, "🏋️", "Силовая", WorkoutTypes.Kind.STR.hint)

        picker.setView(list)
        picker.show()
        picker.deepBlack()
    }
}
