package com.kas.pulse.ui.main

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.databinding.FragmentMainBinding
import com.kas.pulse.ui.history.HistoryActivity
import com.kas.pulse.ui.history.WorkoutDetailsDialog
import com.kas.pulse.ui.common.deepBlack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Страница 1: пульс, калории, тренировка, кнопка старт/стоп.
 */
class MainFragment : Fragment() {

    private var _binding: FragmentMainBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MainViewModel by activityViewModels()

    private var durationRunnable: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMainBinding.inflate(inflater, container, false)
        return binding.root
    }

    /** История могла измениться в окне «История тренировок» — перерисовываем.
     *  Сводка дня переехала в окно «Мониторинг» (кнопка в строке заголовка). */
    override fun onResume() {
        super.onResume()
        renderHistory()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observeViewModel()

        binding.btnStartStop.setOnClickListener {
            if (viewModel.isWorkoutActive.value == true) {
                val session = viewModel.stopWorkout()
                session?.let {
                    SaveWorkoutDialog.show(requireContext(), it) { viewModel.onHistoryChanged() }
                }
            } else {
                if (viewModel.connectionState.value != ConnectionState.CONNECTED) {
                    toast("Сначала подключите датчик пульса (⚙ Настройки)")
                    return@setOnClickListener
                }
                viewModel.startWorkout()
            }
        }

        // Надпись «История тренировок» → окно со всеми сохранёнными тренировками
        binding.tvHistoryTitle.setOnClickListener {
            startActivity(Intent(requireContext(), HistoryActivity::class.java))
        }
    }

    private fun observeViewModel() {
        viewModel.connectionState.observe(viewLifecycleOwner) { cs ->
            // Датчик не подключен — живые данные пульса/калорий не показываем
            // (данные придут с первым же замером после подключения)
            if (cs != ConnectionState.CONNECTED) {
                binding.tvHeartRate.text = "--"
                binding.tvHeartRate.setTextColor(0xFF78909C.toInt())
                binding.tvHrZone.text = "нет подключения"
                binding.tvHrZone.setTextColor(0xFF78909C.toInt())
                binding.progressHrZone.progress = 0
                binding.tvCalPerMin.text = "--"
                // Итог идущей тренировки — данные тренировки, остаётся
                if (viewModel.isWorkoutActive.value != true) {
                    binding.tvTotalCalories.text = "--"
                }
            }
        }

        viewModel.currentHeartRate.observe(viewLifecycleOwner) { bpm ->
            binding.tvHeartRate.text = if (bpm > 0) bpm.toString() else "--"
            updateHeartRateZone(bpm)
            animatePulse()
        }

        viewModel.currentCaloriesPerMin.observe(viewLifecycleOwner) { calPerMin ->
            binding.tvCalPerMin.text = String.format(Locale.ROOT, "%.1f", calPerMin)
            // Без активной тренировки правая ячейка — прогноз расхода:
            // ккал в час при текущем ккал/мин.
            if (viewModel.isWorkoutActive.value != true) {
                binding.tvTotalCalories.text =
                    String.format(Locale.ROOT, "%.0f", calPerMin * 60)
            }
        }

        viewModel.totalCalories.observe(viewLifecycleOwner) { total ->
            if (viewModel.isWorkoutActive.value == true) {
                binding.tvTotalCalories.text = String.format(Locale.ROOT, "%.1f", total)
            }
        }

        viewModel.isWorkoutActive.observe(viewLifecycleOwner) { active ->
            binding.btnStartStop.text = if (active) "⏹ Стоп" else "▶ Старт"
            binding.cardWorkout.visibility = if (active) View.VISIBLE else View.GONE
            if (active) startDurationTimer() else stopDurationTimer()
            // Тренировка идёт → «ккал всего»; выключена → «ккал/ч» по текущему ккал/мин
            binding.tvTotalCaloriesLabel.text = if (active) "ккал всего" else "ккал/ч"
            binding.tvTotalCalories.text = if (active) {
                String.format(Locale.ROOT, "%.1f", viewModel.totalCalories.value ?: 0.0)
            } else {
                String.format(
                    Locale.ROOT, "%.0f",
                    (viewModel.currentCaloriesPerMin.value ?: 0.0) * 60
                )
            }
        }

        viewModel.profile.observe(viewLifecycleOwner) { profile ->
            binding.tvProfileInfo.text = profileInfoText(profile)
        }

        // Заряд датчика — значок справа в строке профиля (как в превью)
        viewModel.batteryLevel.observe(viewLifecycleOwner) { level ->
            if (level == null) {
                binding.tvBattery.visibility = View.GONE
            } else {
                binding.tvBattery.visibility = View.VISIBLE
                binding.tvBattery.text = "🔋 $level%"
                val color = when {
                    level >= 50 -> 0xFF43D17C.toInt()   // зелёный
                    level >= 20 -> 0xFFFFB300.toInt()   // жёлтый
                    else -> 0xFFE53935.toInt()          // красный
                }
                binding.tvBattery.setTextColor(color)
            }
        }

        // История тренировок (перенесена из настроек): обновляется при каждом сохранении
        viewModel.historyVersion.observe(viewLifecycleOwner) { renderHistory() }
    }

    private fun profileInfoText(profile: UserProfile): String {
        val gender = if (profile.gender == UserProfile.Gender.MALE) "М" else "Ж"
        return "👤 ${profile.age} лет · ${profile.weightKg.toInt()} кг · $gender · " +
            "VO₂max ${profile.vo2max.toInt()}"
    }

    // ── Heart rate zone ────────────────────────────────────────────────────────
    private fun updateHeartRateZone(bpm: Int) {
        val profile = viewModel.profile.value ?: return
        val maxHr = 220 - profile.age
        val pct = if (bpm > 0) bpm.toFloat() / maxHr else 0f
        val (zone, color) = when {
            pct < 0.5f -> Pair("Покой", 0xFF78909C.toInt())
            pct < 0.6f -> Pair("Разминка", 0xFF42A5F5.toInt())
            pct < 0.7f -> Pair("Жиросжигание", 0xFF66BB6A.toInt())
            pct < 0.8f -> Pair("Аэробный", 0xFFFFCA28.toInt())
            pct < 0.9f -> Pair("Анаэробный", 0xFFFF7043.toInt())
            else        -> Pair("Максимум", 0xFFE53935.toInt())
        }
        binding.tvHrZone.text = zone
        binding.tvHrZone.setTextColor(color)
        // Цифры пульса и полоса индикации окрашиваются по текущей зоне
        binding.tvHeartRate.setTextColor(color)
        binding.progressHrZone.progress = (pct * 100).toInt()
        binding.progressHrZone.progressTintList = ColorStateList.valueOf(color)
    }

    private fun animatePulse() {
        binding.ivHeartIcon.animate()
            .scaleX(1.3f).scaleY(1.3f)
            .setDuration(150)
            .withEndAction {
                binding.ivHeartIcon.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(150)
                    .start()
            }.start()
    }

    // ── История тренировок (перенесена из настроек) ───────────────────────────
    // На главном экране видны только две последние тренировки;
    // надпись открывает окно (HistoryActivity) со всей историей.
    private fun renderHistory() {
        val container = binding.layoutHistoryItems
        container.removeAllViews()
        val workouts = WorkoutStore(requireContext()).getAll()
        if (workouts.isEmpty()) {
            container.addView(historyTextView("Пока нет сохранённых тренировок", 13f, 0xFF78909C.toInt()))
            return
        }
        workouts.take(2).forEachIndexed { index, w ->
            if (index > 0) container.addView(historyDivider())
            container.addView(historyRow(w))
        }
    }

    private fun historyRow(w: SavedWorkout): View {
        val dateFmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        val type = w.type ?: WorkoutTypes.detect(w.samples, viewModel.profile.value)
        val row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
            isLongClickable = true
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { showHistoryDetails(w) }
            // Долгое нажатие → удаление конкретной тренировки (без подтверждения)
            setOnLongClickListener { askDeleteWorkout(w); true }
        }
        row.addView(historyTextView(type.ico + " " + w.name, 15f, Color.WHITE, bold = true))
        row.addView(
            historyTextView(
                histMetaSpannable(w, type, dateFmt), 12f, 0xFF78909C.toInt(), marginTopDp = 4
            )
        )
        // Мини-диаграмма пульса (статичная: касания не перехватывает)
        if (w.samples.isNotEmpty()) {
            val chart = HeartRateChartView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(90)
                ).apply { topMargin = dp(6) }
                setStaticChart(true)
                // Фиксированная ось: от начала до конца сохранённой тренировки
                update(viewModel.profile.value, w.startMs, w.samples, w.endMs)
            }
            row.addView(chart)
        }
        // Итоги: диапазон пульса · средний пульс (выделен) · калории
        row.addView(
            historyTextView(
                histStatsSpannable(w), 12f, 0xFFB0B0CC.toInt(), marginTopDp = 6
            )
        )
        return row
    }

    /** Строка итогов карточки: «❤ 80–140 · сред 112 · 🔥 250.0 ккал», среднее — белым. */
    private fun histStatsSpannable(w: SavedWorkout): SpannableString {
        val text = "❤ ${w.minHr}–${w.maxHr} · сред ${w.avgHr} · 🔥 " +
            String.format(Locale.ROOT, "%.1f", w.calories) + " ккал"
        val span = SpannableString(text)
        val start = text.indexOf("сред ")
        if (start >= 0) {
            span.setSpan(
                ForegroundColorSpan(Color.WHITE), start,
                text.indexOf(" · 🔥"), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            span.setSpan(
                StyleSpan(Typeface.BOLD), start,
                text.indexOf(" · 🔥"), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return span
    }

    /** Мета-строка карточки: дата · время · тип (тип — фиолетовым). */
    private fun histMetaSpannable(
        w: SavedWorkout,
        type: WorkoutTypes.Kind,
        dateFmt: SimpleDateFormat
    ): SpannableString {
        val text = "📅 ${dateFmt.format(Date(w.startMs))} · " +
            "⏱ ${formatDuration(w.durationMs)} · ${type.label.lowercase()}"
        val span = SpannableString(text)
        val at = text.lastIndexOf("· ") + 2
        if (at in 1..text.length) {
            span.setSpan(
                ForegroundColorSpan(0xFF9575FF.toInt()), at, text.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return span
    }

    /** Детали сохранённой тренировки: общий фулскрин-диалог с яркой
     *  диаграммой, тремя цифрами и строками итогов. */
    private fun showHistoryDetails(w: SavedWorkout) {
        WorkoutDetailsDialog.show(requireContext(), w, viewModel.profile.value) { renderHistory() }
    }

    /** Меню удаления конкретной тренировки (долгое нажатие в списке). */
    private fun askDeleteWorkout(w: SavedWorkout) {
        AlertDialog.Builder(requireContext())
            .setTitle("Удалить тренировку?")
            .setMessage(w.name)
            .setPositiveButton("Удалить") { _, _ ->
                val store = WorkoutStore(requireContext())
                val idx = store.getAll().indexOfFirst { it.startMs == w.startMs }
                if (idx >= 0) {
                    store.removeAt(idx)
                    renderHistory()
                }
            }
            .setNegativeButton("Отмена", null)
            .show().deepBlack()
    }

    private fun historyTextView(
        text: CharSequence,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        marginTopDp: Int = 0
    ): TextView {
        val tv = TextView(requireContext()).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) paint.isFakeBoldText = true
        }
        if (marginTopDp > 0) {
            tv.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(marginTopDp) }
        }
        return tv
    }

    private fun historyDivider(): View =
        View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
            )
            setBackgroundColor(0x1FFFFFFF)
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ── Duration timer ─────────────────────────────────────────────────────────
    private fun startDurationTimer() {
        durationRunnable = object : Runnable {
            override fun run() {
                // Чистое время тренировки (паузы не считаются)
                binding.tvDuration.text = formatDuration(viewModel.elapsedActiveMs())
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(durationRunnable!!)
    }

    private fun stopDurationTimer() {
        durationRunnable?.let { handler.removeCallbacks(it) }
        durationRunnable = null
    }

    private fun formatDuration(ms: Long): String {
        val h = java.util.concurrent.TimeUnit.MILLISECONDS.toHours(ms)
        val m = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(ms) % 60
        val s = java.util.concurrent.TimeUnit.MILLISECONDS.toSeconds(ms) % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    }

    private fun toast(msg: String) =
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()

    override fun onDestroyView() {
        super.onDestroyView()
        stopDurationTimer()
        _binding = null
    }
}
