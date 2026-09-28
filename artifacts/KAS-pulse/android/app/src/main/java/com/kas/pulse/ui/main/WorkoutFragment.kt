package com.kas.pulse.ui.main

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.CompoundButtonCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.kas.pulse.ble.MotionSourceManager
import com.kas.pulse.data.model.WorkoutSession
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.model.ZoneAlert
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.databinding.FragmentWorkoutBinding
import com.kas.pulse.ui.common.deepBlack
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Страница 2: экран тренировки (по образцу референс-приложения):
 * таймер, 5 зон пульса с временем в каждой, СРЕДН/МИН/МАКС ЧСС, ИТОГО ккал,
 * кнопки ПАУЗА / СТОП.
 *
 * Строки зон кликабельны: открывают диалог установки порога звукового
 * предупреждения (минимальный или максимальный пульс). Установленный порог
 * отображается в строке числом с колокольчиком; сигнал подаёт MainActivity.
 */
class WorkoutFragment : Fragment() {

    private var _binding: FragmentWorkoutBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MainViewModel by activityViewModels()
    private lateinit var prefs: UserPreferences

    private var timerRunnable: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())

    private val zoneRows by lazy {
        arrayOf(binding.rowZone1, binding.rowZone2, binding.rowZone3, binding.rowZone4, binding.rowZone5)
    }
    private val zoneTimes by lazy {
        arrayOf(binding.tvZoneTime1, binding.tvZoneTime2, binding.tvZoneTime3,
            binding.tvZoneTime4, binding.tvZoneTime5)
    }
    private val zoneRanges by lazy {
        arrayOf(binding.tvZoneRange1, binding.tvZoneRange2, binding.tvZoneRange3,
            binding.tvZoneRange4, binding.tvZoneRange5)
    }
    private val zoneAlertViews by lazy {
        arrayOf(binding.tvAlert1, binding.tvAlert2, binding.tvAlert3,
            binding.tvAlert4, binding.tvAlert5)
    }
    private val zonePctViews by lazy {
        arrayOf(binding.tvZonePct1, binding.tvZonePct2, binding.tvZonePct3,
            binding.tvZonePct4, binding.tvZonePct5)
    }
    /** Фоновая заливка строк зон (цвет + уровень = % времени в зоне). */
    private val zoneFillDrawables = arrayOfNulls<GradientDrawable>(5)
    private val zoneClipDrawables = arrayOfNulls<ClipDrawable>(5)
    private val zoneColors = intArrayOf(0xFF42A5F5.toInt(), 0xFF66BB6A.toInt(),
        0xFFFFCA28.toInt(), 0xFFFF7043.toInt(), 0xFFE53935.toInt())

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentWorkoutBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = UserPreferences(requireContext())
        // Лупа живой диаграммы (касание и протяжка — 10 минут под пальцем) —
        // только в запущенной тренировке (2.14.7): в незапущенной касание
        // диаграммы не перехватывается и уходит свайп-навигации страниц
        binding.hrChart.setLoupeEnabled(viewModel.isWorkoutActive.value == true)
        setupZoneFillDrawables()
        observeViewModel()
        setupControls()
        renderPresetChips()
    }

    // ── Пресет типа тренировки (чипы до старта, зеркально preview.html) ────────

    /**
     * Чипы типа: предвыбор типа в диалоге сохранения («Авто» — лёт по
     * форме кривой пульса). Спец-аналитика движения (каденс/шаги)
     * идёт всегда независимо от пресета. Выбор сохраняется между
     * запусками и переносится в восстановленную автосохранением тренировку.
     */
    private fun renderPresetChips() {
        val row = binding.presetChips
        row.removeAllViews()
        val sel = viewModel.workoutPreset.value
        val items: List<Pair<WorkoutTypes.Kind?, String>> = listOf(
            null to "Авто",
            WorkoutTypes.Kind.AERO to "🏃 Аэро",
            WorkoutTypes.Kind.MIXED to "🔁 Смешанная",
            WorkoutTypes.Kind.STR to "🏋️ Силовая"
        )
        items.forEach { (type, label) ->
            val selected = sel == type
            val chip = TextView(requireContext()).apply {
                text = label
                setTextColor(if (selected) Color.WHITE else 0xFFB0B0CC.toInt())
                textSize = 12f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(if (selected) 0xFF241F4A.toInt() else 0xFF0D0D1A.toInt())
                    setStroke(dp(1), if (selected) 0xFF9575FF.toInt() else 0xFF2D2D4A.toInt())
                    cornerRadius = dp(10).toFloat()
                }
                setPadding(dp(10), dp(5), dp(10), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(6) }
                setOnClickListener { viewModel.setWorkoutPreset(type) }
            }
            row.addView(chip)
        }
    }

    /**
     * Фон строк зон — заливка цветом зоны пропорционально доле времени
     * нахождения пульса в зоне (ClipDrawable: level 0..10000 = 0..100%).
     */
    private fun setupZoneFillDrawables() {
        val radius = dp(10f)
        for (i in 0..4) {
            val fill = GradientDrawable().apply {
                cornerRadius = radius
                setColor((zoneColors[i] and 0x00FFFFFF) or 0x4D000000)
            }
            val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
            zoneRows[i].background = clip
            zoneFillDrawables[i] = fill
            zoneClipDrawables[i] = clip
        }
    }

    private fun setupControls() {
        // Старт тренировки прямо с экрана тренировки (как на главном экране)
        binding.btnStartWorkout.setOnClickListener {
            if (viewModel.connectionState.value != ConnectionState.CONNECTED) {
                Toast.makeText(
                    requireContext(),
                    "Сначала подключите датчик пульса (⚙ Настройки)",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            viewModel.startWorkout()
        }

        binding.btnPause.setOnClickListener {
            if (viewModel.isWorkoutPaused.value == true) {
                viewModel.resumeWorkout()
            } else {
                viewModel.pauseWorkout()
            }
        }

        binding.btnStop.setOnClickListener {
            val session = viewModel.stopWorkout()
            session?.let {
                SaveWorkoutDialog.show(requireContext(), it) { viewModel.onHistoryChanged() }
            }
        }

        // Клик по строке зоны → диалог порога предупреждения
        for (i in 0..4) {
            zoneRows[i].setOnClickListener { showZoneAlertDialog(i) }
        }
    }

    // ── Zone alert dialog ──────────────────────────────────────────────────────
    private fun showZoneAlertDialog(zoneIdx: Int) {
        val profile = viewModel.profile.value ?: return
        val maxHr = 220 - profile.age
        val bounds = intArrayOf(
            (maxHr * 0.5f).toInt(), (maxHr * 0.6f).toInt(), (maxHr * 0.7f).toInt(),
            (maxHr * 0.8f).toInt(), (maxHr * 0.9f).toInt()
        )
        val lo = bounds[zoneIdx]
        val hi = if (zoneIdx == 4) maxHr else bounds[zoneIdx + 1]
        val existing = viewModel.zoneAlert(zoneIdx)

        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "$lo–$hi"
            setText((existing?.bpm ?: (lo + hi) / 2).toString())
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF78909C.toInt())
            setPadding(48, 32, 48, 16)
        }

        fun styledRadio(text: String) = RadioButton(requireContext()).apply {
            this.text = text
            setTextColor(Color.WHITE)
            CompoundButtonCompat.setButtonTintList(this, ColorStateList.valueOf(0xFFE040FB.toInt()))
            setPadding(0, 16, 0, 16)
            textSize = 14f
        }

        val radioMax = styledRadio("Максимальный пульс — сигнал при превышении")
        val radioMin = styledRadio("Минимальный пульс — сигнал при снижении")
        val radioNorm = styledRadio("Норма — голос «пульс в норме» при снижении к порогу")
        // ID — до добавления в группу, а галочка — ТОЛЬКО через check()
        // после добавления: isChecked до attach группой не виден (mCheckedId
        // не взводится), и при выборе другого режима значок «максимального»
        // не гас, а сохранение читало старый режим (исправлено в 2.14.0)
        radioMax.id = View.generateViewId()
        radioMin.id = View.generateViewId()
        radioNorm.id = View.generateViewId()
        val radioGroup = RadioGroup(requireContext()).apply {
            orientation = RadioGroup.VERTICAL
            setPadding(24, 8, 24, 8)
            addView(radioMax)
            addView(radioMin)
            addView(radioNorm)
            check(when {
                existing?.norm == true -> radioNorm.id
                existing != null && !existing.isMax -> radioMin.id
                else -> radioMax.id
            })
        }

        val layout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            addView(input)
            addView(radioGroup)
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("ЗОНА ${zoneIdx + 1} · $lo–$hi")
            .setMessage("Значение пульса для звукового предупреждения")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val value = input.text.toString().toIntOrNull()
                if (value == null || value !in lo..hi) {
                    Toast.makeText(requireContext(),
                        "Значение должно быть в диапазоне $lo–$hi",
                        Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val norm = radioNorm.isChecked
                val alert = ZoneAlert(bpm = value, isMax = !norm && radioMax.isChecked, norm = norm)
                viewModel.setZoneAlert(zoneIdx, alert)
                prefs.saveZoneAlerts(viewModel.zoneAlerts.value ?: arrayOfNulls(5))
                Toast.makeText(requireContext(),
                    if (norm) "Голос «пульс в норме» при пульсе ≤ $value"
                    else if (alert.isMax) "Сигнал при пульсе ≥ $value"
                    else "Сигнал при пульсе ≤ $value",
                    Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)

        if (existing != null) {
            dialog.setNeutralButton("Убрать сигнал") { _, _ ->
                viewModel.setZoneAlert(zoneIdx, null)
                prefs.saveZoneAlerts(viewModel.zoneAlerts.value ?: arrayOfNulls(5))
                Toast.makeText(requireContext(), "Предупреждение убрано", Toast.LENGTH_SHORT).show()
            }
        }

        dialog.show().deepBlack()
    }

    private fun observeViewModel() {
        viewModel.profile.observe(viewLifecycleOwner) {
            updateZoneRanges()
            refreshChart()
        }

        // выбор чипа типа — перерисовка ряда (сохраняется в настройках)
        viewModel.workoutPreset.observe(viewLifecycleOwner) { renderPresetChips() }

        viewModel.isWorkoutActive.observe(viewLifecycleOwner) { active ->
            binding.layoutWorkoutControls.visibility = if (active) View.VISIBLE else View.GONE
            // Кнопка «Старт» — только при незапущенной тренировке
            binding.btnStartWorkout.visibility = if (active) View.GONE else View.VISIBLE
            binding.tvWorkoutHint.text = if (active) "" else "тренировка не начата"
            // Лупа диаграммы — только в запущенной тренировке (2.14.7):
            // в незапущенной касание уходит свайп-навигации, а не лупе
            binding.hrChart.setLoupeEnabled(active)
            // Спец-аналитика движения — только в режиме тренировки;
            // чипы пресета — только до старта (как в preview.html)
            binding.cardMotionLive.visibility = if (active) View.VISIBLE else View.GONE
            binding.cardPreset.visibility = if (active) View.GONE else View.VISIBLE
            if (active) startTimer() else {
                stopTimer()
                binding.tvWorkoutTimer.text = "00:00"
                binding.tvMotionCad.text = "--"
                binding.tvMotionSteps.text = "--"
                resetZoneHighlights()
            }
        }

        viewModel.isWorkoutPaused.observe(viewLifecycleOwner) { paused ->
            binding.btnPause.text = if (paused) "▶ ПРОДОЛЖИТЬ" else "⏸ ПАУЗА"
            binding.tvWorkoutHint.text = if (paused) "пауза" else ""
        }

        viewModel.currentHeartRate.observe(viewLifecycleOwner) { bpm ->
            highlightActiveZone(bpm)
            updateAlertColors(bpm)
            updateCurrentHr(bpm)
        }

        viewModel.connectionState.observe(viewLifecycleOwner) { cs ->
            // Датчик не подключен — текущий пульс не показываем
            if (cs != ConnectionState.CONNECTED) {
                binding.tvCurrentHr.text = "--"
                binding.tvCurrentHr.setTextColor(0xFF78909C.toInt())
            }
        }

        viewModel.zoneTimesMs.observe(viewLifecycleOwner) { times ->
            times?.let {
                for (i in 0..4) zoneTimes[i].text = formatZoneTime(it[i])
                updateZoneFills(it)
            }
        }

        viewModel.zoneAlerts.observe(viewLifecycleOwner) { alerts ->
            alerts?.let { updateAlertViews(it) }
        }

        viewModel.session.observe(viewLifecycleOwner) { session ->
            if (session != null) {
                binding.tvMinHr.text =
                    if (session.sampleCount > 0) session.minHeartRate.toString() else "--"
                binding.tvAvgHr.text =
                    if (session.sampleCount > 0) session.avgHeartRate.roundToInt().toString() else "--"
                binding.tvMaxHr.text =
                    if (session.maxHeartRate > 0) session.maxHeartRate.toString() else "--"
                binding.tvTotalKcal.text = String.format(Locale.ROOT, "%.0f", session.totalCalories)
            }
            refreshChart()
        }
    }

    /** Диаграмма пульса: полосы зон + кривая замеров. */
    private fun refreshChart() {
        val session = viewModel.session.value
        binding.hrChart.update(
            viewModel.profile.value,
            session?.startTimeMs ?: 0L,
            session?.samplesSnapshot() ?: emptyList()
        )
    }

    // ── Zones ──────────────────────────────────────────────────────────────────
    private fun updateZoneRanges() {
        val profile = viewModel.profile.value ?: return
        val maxHr = 220 - profile.age
        val bounds = intArrayOf(
            (maxHr * 0.5f).toInt(), (maxHr * 0.6f).toInt(), (maxHr * 0.7f).toInt(),
            (maxHr * 0.8f).toInt(), (maxHr * 0.9f).toInt()
        )
        // ЗОНА 1: 50–60%, ЗОНА 2: 60–70%, ЗОНА 3: 70–80%, ЗОНА 4: 80–90%, ЗОНА 5: 90–100%
        zoneRanges[0].text = "${bounds[0]}–${bounds[1]}"
        zoneRanges[1].text = "${bounds[1]}–${bounds[2]}"
        zoneRanges[2].text = "${bounds[2]}–${bounds[3]}"
        zoneRanges[3].text = "${bounds[3]}–${bounds[4]}"
        zoneRanges[4].text = "${bounds[4]}–$maxHr"
    }

    private fun highlightActiveZone(bpm: Int) {
        // Активная зона подсвечивается ярче — заливку пересчитываем целиком
        val times = viewModel.zoneTimesMs.value ?: LongArray(5)
        updateZoneFills(times)
    }

    /**
     * Заливка строк зон: длина заливки = % времени нахождения пульса в зоне
     * (от суммарного времени во всех зонах), рядом выводится «NN%».
     */
    private fun updateZoneFills(times: LongArray) {
        val total = times.sum()
        for (i in 0..4) {
            val pct = if (total > 0) (times[i].toDouble() / total * 100).roundToInt() else 0
            applyZoneFill(i, pct, isActiveZone(i))
        }
    }

    private fun isActiveZone(i: Int): Boolean {
        if (viewModel.isWorkoutActive.value != true) return false
        return i == viewModel.zoneIndexFor(viewModel.currentHeartRate.value ?: 0)
    }

    private fun applyZoneFill(i: Int, pct: Int, active: Boolean) {
        zonePctViews[i].text = "$pct%"
        val fill = zoneFillDrawables[i] ?: return
        val clip = zoneClipDrawables[i] ?: return
        when {
            pct > 0 -> {
                // Активная зона — заметнее (альфа 45% против 30%)
                fill.setColor((zoneColors[i] and 0x00FFFFFF) or if (active) 0x73000000 else 0x4D000000)
                clip.level = pct * 100
            }
            active -> {
                // Пока время в зоне не накоплено — лёгкая подсветка всей строки
                fill.setColor((zoneColors[i] and 0x00FFFFFF) or 0x33000000)
                clip.level = 10000
            }
            else -> clip.level = 0
        }
    }

    /** Колокольчики: показ порога (норма — ✅), красный цвет при активном предупреждении. */
    private fun updateAlertViews(alerts: Array<ZoneAlert?>) {
        for (i in 0..4) {
            val alert = alerts.getOrNull(i)
            if (alert != null) {
                zoneAlertViews[i].text = "${if (alert.norm) "✅" else "🔔"} ${alert.bpm}"
                zoneAlertViews[i].visibility = View.VISIBLE
            } else {
                zoneAlertViews[i].visibility = View.GONE
            }
        }
        updateAlertColors(viewModel.currentHeartRate.value ?: 0)
    }

    private fun updateAlertColors(bpm: Int) {
        val alarm = viewModel.isAlarmActive(bpm)
        for (i in 0..4) {
            zoneAlertViews[i].setTextColor(if (alarm) 0xFFFF5252.toInt() else 0xFFFFAB40.toInt())
        }
    }

    /** Текущий пульс между статистикой и диаграммой: цвет по зоне. */
    private fun updateCurrentHr(bpm: Int) {
        binding.tvCurrentHr.text = if (bpm > 0) bpm.toString() else "--"
        binding.tvCurrentHr.setTextColor(
            when (viewModel.zoneIndexFor(bpm)) {
                0 -> 0xFF42A5F5.toInt()
                1 -> 0xFF66BB6A.toInt()
                2 -> 0xFFFFCA28.toInt()
                3 -> 0xFFFF7043.toInt()
                4 -> 0xFFE53935.toInt()
                else -> 0xFF78909C.toInt()
            }
        )
    }

    private fun resetZoneHighlights() {
        for (i in 0..4) applyZoneFill(i, 0, false)
        for (i in 0..4) zoneTimes[i].text = "00:00"
        // После завершения тренировки на экране остаётся только текущий пульс
        updateCurrentHr(viewModel.currentHeartRate.value ?: 0)
        binding.tvMinHr.text = "--"
        binding.tvAvgHr.text = "--"
        binding.tvMaxHr.text = "--"
        binding.tvTotalKcal.text = "0"
        binding.hrChart.clear()
    }

    // ── Timer ──────────────────────────────────────────────────────────────────
    private fun startTimer() {
        timerRunnable = object : Runnable {
            override fun run() {
                binding.tvWorkoutTimer.text = formatZoneTime(viewModel.elapsedActiveMs())
                binding.hrChart.invalidate()   // ось времени растёт вместе с таймером
                updateMotionLiveUI()
                handler.postDelayed(this, 500)
            }
        }
        handler.post(timerRunnable!!)
    }

    private fun stopTimer() {
        timerRunnable?.let { handler.removeCallbacks(it) }
        timerRunnable = null
    }

    /**
     * Живые ячейки спец-аналитики (таймер 500 мс): срез статистики каскада
     * и слияние шагов (2.14.3) — зеркально эталону, не зависит от частоты
     * пакетов пульса (каденс > 0 — статистика копится; на паузе — только
     * сдвиг опор времени и учёт шагов на паузе). Шаги: hardware-счётчик
     * телефона, пока он «тикает», иначе интеграл нагрудника (RSC-пакеты).
     * null-каденс — источник не даёт данных (нагрудник молчит в покое) —
     * «--»; шагов нет — «--».
     */
    private fun updateMotionLiveUI() {
        val cad = MotionSourceManager.currentCadence()
        val counter = MotionSourceManager.counterTotal()
        viewModel.session.value?.let { s ->
            if (s.isPaused) s.touchMotion(counter) else s.snapshotMotion(cad, counter)
        }
        binding.tvMotionCad.text = when {
            cad == null -> "--"
            cad > 0 -> cad.toString()
            else -> "0"
        }
        val steps = viewModel.session.value?.steps ?: 0
        binding.tvMotionSteps.text = if (steps > 0) steps.toString() else "--"
    }

    private fun formatZoneTime(ms: Long): String {
        val h = TimeUnit.MILLISECONDS.toHours(ms)
        val m = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
        val s = TimeUnit.MILLISECONDS.toSeconds(ms) % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%02d:%02d", m, s)
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        stopTimer()
        _binding = null
    }
}
