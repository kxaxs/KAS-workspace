package com.kas.pulse.ui.main

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.model.HeartRateSample
import com.kas.pulse.data.model.WorkoutSession
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.ui.common.deepBlack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Диалог «Сохранить тренировку?» с вводом названия и выбором типа
 * (аэробная / смешанная / силовая; по умолчанию — автолёт по форме
 * кривой пульса). При смене типа калории пересчитываются по правилам типа.
 * Используется и главным экраном, и экраном тренировки.
 */
object SaveWorkoutDialog {

    /** Максимум точек диаграммы, сохраняемых в историю. */
    const val MAX_CHART_POINTS = 600

    fun show(context: Context, session: WorkoutSession, onSaved: () -> Unit = {}) {
        val store = WorkoutStore(context)
        val dateFmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val defaultName = "Тренировка " + SimpleDateFormat("dd.MM", Locale.getDefault())
            .format(Date(session.startTimeMs))

        val profile = UserPreferences(context).loadProfile()
        val restThr = WorkoutTypes.currentRestActThrBpm(context)
        val samples = session.samplesSnapshot()
        val auto = WorkoutTypes.detect(samples, profile)
        // Пресет с экрана тренировки предвыбирает чип типа (null — «Авто»)
        var sel: WorkoutTypes.Kind? = session.presetType   // null = «Авто»
        val cadAvg = session.cadAvg()

        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }

        val statsView = TextView(context).apply {
            setTextColor(0xFFE6E6F0.toInt())
            textSize = 13.5f
            setLineSpacing(dp(2).toFloat(), 1f)
        }

        fun renderStats() {
            val type = sel ?: auto
            val kcal = WorkoutTypes.calcKcal(samples, type, profile, restThr)
            // Интенсивность 0–10 (2.14.7) — по времени в зонах, от типа не зависит
            val inten = WorkoutTypes.intensity10(samples, profile, session.durationMs)
            statsView.text = buildString {
                append("📅 ").append(dateFmt.format(Date(session.startTimeMs)))
                append(" · ").append(timeFmt.format(Date(session.startTimeMs)))
                append(" – ").append(timeFmt.format(Date(session.endTimeMs))).append('\n')
                append("⏱ Общее время: ").append(formatDuration(session.durationMs)).append('\n')
                append("❤️ Пульс: мин ").append(session.minHeartRate)
                append(" · сред ").append(session.avgHeartRate.roundToInt())
                append(" · макс ").append(session.maxHeartRate).append('\n')
                append("🏷 Тип: ").append(type.label)
                if (sel != null) append(" · пересчитано")
                append('\n')
                // Спец-аналитика движения (2.14.0): шаги, каденс
                if (session.steps > 0) {
                    append("👟 Шаги: ").append(session.steps).append('\n')
                }
                if (cadAvg != null) {
                    append("📐 Каденс: ср ").append(cadAvg).append(" шаг/мин").append('\n')
                }
                if (inten != null) {
                    append("⚡ Интенсивность: ")
                    append(String.format(Locale.ROOT, "%.1f", inten))
                    append("/10 · ").append(WorkoutTypes.intensityLabel(inten)).append('\n')
                }
                append("🔥 Калории: ")
                append(String.format(Locale.ROOT, "%.1f", kcal))
                append(" ккал")
            }
        }

        val input = EditText(context).apply {
            hint = "Название тренировки"
            setText(defaultName)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF78909C.toInt())
            setPadding(48, 32, 48, 16)
            // Курсор в поле названия → подсказка очищается, чтобы сразу
            // вводить своё название (введённое вручную не трогаем).
            // Первый тап по нефокусированному EditText только ставит курсор
            // (focusableInTouchMode), клика не порождает — поэтому чистим
            // и при получении фокуса, и при клике по уже сфокусированному.
            val clearDefault = {
                if (text.toString() == defaultName) setText("")
            }
            setOnFocusChangeListener { _, hasFocus -> if (hasFocus) clearDefault() }
            setOnClickListener { clearDefault() }
        }

        // ── Чипы типа: Авто (детектированный) / Аэробная / Смешанная / Силовая ──
        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val note = TextView(context).apply {
            text = "Тип определяется автоматически по форме кривой пульса; " +
                "при смене типа калории пересчитаются"
            setTextColor(0xFF78909C.toInt())
            textSize = 11.5f
            setPadding(48, dp(6), 48, 0)
        }
        val chipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(48, dp(6), 48, dp(4))
        }
        fun chipBg(selected: Boolean) = GradientDrawable().apply {
            setColor(if (selected) 0xFF241F4A.toInt() else 0xFF0D0D1A.toInt())
            setStroke(dp(1), if (selected) 0xFF9575FF.toInt() else 0xFF2D2D4A.toInt())
            cornerRadius = dp(10).toFloat()
        }
        fun renderChips() {
            chipsRow.removeAllViews()
            val items: List<Pair<String, String>> = listOf(
                "auto" to ("Авто · " + auto.label),
                "aero" to "🏃 Аэробная",
                "mixed" to "🔁 Смешанная",
                "str" to "🏋️ Силовая"
            )
            items.forEach { (key, label) ->
                val selected = if (key == "auto") sel == null else sel?.key == key
                val chip = TextView(context).apply {
                    text = label
                    setTextColor(if (selected) Color.WHITE else 0xFFB0B0CC.toInt())
                    textSize = 13f
                    gravity = Gravity.CENTER
                    background = chipBg(selected)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(6) }
                    setOnClickListener {
                        sel = if (key == "auto") null else WorkoutTypes.Kind.of(key)
                        renderChips()
                        renderStats()
                    }
                }
                chipsRow.addView(chip)
            }
        }
        renderChips()
        renderStats()
        chipsScroll.addView(chipsRow)

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(statsView)
            addView(input)
            addView(note)
            addView(chipsScroll)
        }

        AlertDialog.Builder(context)
            .setTitle("Сохранить тренировку?")
            .setView(content)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { defaultName }
                val type = sel ?: auto
                store.save(
                    SavedWorkout(
                        name = name,
                        startMs = session.startTimeMs,
                        endMs = session.endTimeMs,
                        durationMs = session.durationMs,
                        minHr = session.minHeartRate,
                        maxHr = session.maxHeartRate,
                        avgHr = session.avgHeartRate.roundToInt(),
                        // Калории — по правилам выбранного типа
                        calories = WorkoutTypes.calcKcal(samples, type, profile, restThr),
                        type = type,
                        autoType = auto,
                        // Диаграмма пульса — в историю (прореженная)
                        samples = downsample(samples, MAX_CHART_POINTS),
                        // Спец-аналитика движения (2.14.0)
                        steps = session.steps,
                        cadAvg = cadAvg
                    )
                )
                Toast.makeText(
                    context, "Тренировка сохранена · " + type.label, Toast.LENGTH_SHORT
                ).show()
                onSaved()
            }
            .setNegativeButton("Не сохранять", null)
            .show().deepBlack()
    }

    /**
     * Прореживание замеров для хранения диаграммы: не более [max] точек,
     * равномерно по времени; последняя точка сохраняется всегда.
     */
    fun downsample(samples: List<HeartRateSample>, max: Int): List<HeartRateSample> {
        if (samples.size <= max) return samples
        val stride = Math.ceil(samples.size.toDouble() / max).toInt()
        val out = samples.filterIndexed { i, _ -> i % stride == 0 }.toMutableList()
        if (out.last() != samples.last()) out.add(samples.last())
        return out
    }

    private fun formatDuration(ms: Long): String {
        val h = TimeUnit.MILLISECONDS.toHours(ms)
        val m = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
        val s = TimeUnit.MILLISECONDS.toSeconds(ms) % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    }
}
