package com.kas.listening

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.View
import android.widget.*
import android.graphics.Typeface
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.kas.listening.audio.ListeningService
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private var active = false
    private var recording = false
    private var player: MediaPlayer? = null
    private var currentFile: File? = null
    private var selectedEq = 1
    private var selectedFormat = 0
    private lateinit var prefs: SharedPreferences
    private val selectedFiles = linkedSetOf<File>()
    private val bands = FloatArray(5)
    private val eqNames = arrayOf("мягкий", "голос", "детали", "свой")
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var state: TextView
    private lateinit var listenButton: MaterialButton
    private lateinit var recordButton: MaterialButton
    private lateinit var recordStatus: TextView
    private lateinit var progress: ProgressBar
    private lateinit var filesBox: LinearLayout
    private lateinit var filesScroll: ScrollView
    private lateinit var formatHelp: TextView
    private lateinit var playbackBox: LinearLayout
    private lateinit var playbackSlider: Slider
    private lateinit var playbackState: TextView
    private lateinit var playbackDuration: TextView
    private val dp get() = { n: Int -> (n * resources.displayMetrics.density).roundToInt() }
    private val playerGap get() = mm(1f)
    private fun mm(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, v, resources.displayMetrics).roundToInt()
    private val formats = arrayOf("WAV — PCM 16 бит", "M4A — AAC")
    private val formatDescriptions = arrayOf(
        "WAV: без сжатия, максимальная точность. Большие файлы — для монтажа и анализа.",
        "M4A/AAC: компактнее WAV при хорошем качестве речи. Для заметок и длительных записей."
    )
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startListening()
    }
    private val updatePlayback = object : Runnable {
        override fun run() {
            player?.let { if (it.isPlaying) {
                playbackSlider.value = it.currentPosition.toFloat().coerceIn(0f, playbackSlider.valueTo)
                playbackState.text = time(it.currentPosition.toLong())
                playbackDuration.text = time(it.duration.toLong())
            } }
            handler.postDelayed(this, 250)
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == ListeningService.ACTION_SERVICE_STATE) {
                val running = i.getBooleanExtra(ListeningService.EXTRA_RUNNING, false)
                val error = i.getStringExtra(ListeningService.EXTRA_ERROR).orEmpty()
                active = running
                listenButton.text = if (running) "ОСТАНОВИТЬ ПРОСЛУШИВАНИЕ" else "НАЧАТЬ ПРОСЛУШИВАНИЕ"
                state.text = if (running) "●  микрофон активен" else if (error.isNotEmpty()) error else "готово к запуску"
                state.setTextColor(if (running) Color.rgb(74,222,128) else if (error.isNotEmpty()) Color.rgb(248,113,113) else Color.rgb(157,163,180))
                return
            }
            if (i?.action != ListeningService.ACTION_RECORD_STATE) return
            val on = i.getBooleanExtra(ListeningService.EXTRA_RECORDING, false)
            val elapsed = i.getLongExtra(ListeningService.EXTRA_ELAPSED, 0)
            val file = i.getStringExtra(ListeningService.EXTRA_FILE).orEmpty()
            recording = on
            recordButton.text = if (on) "■  ОСТАНОВИТЬ ЗАПИСЬ  ${time(elapsed)}" else "●  НАЧАТЬ ЗАПИСЬ"
            progress.visibility = if (on) View.VISIBLE else View.GONE
            refreshFiles()
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.rgb(9, 10, 16)
        prefs = getSharedPreferences("kas_settings", MODE_PRIVATE)
        selectedFormat = prefs.getInt("record_format", 0)
        selectedEq = prefs.getInt("eq_mode", 1).coerceIn(0, 3)
        prefs.getString("eq_custom_bands", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }?.take(5)?.forEachIndexed { i, v -> bands[i] = v }
        val filter = IntentFilter().apply { addAction(ListeningService.ACTION_RECORD_STATE); addAction(ListeningService.ACTION_SERVICE_STATE) }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        setContentView(buildUi())
        refreshFiles()
        handler.post(updatePlayback)
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); stopPlayback(); unregisterReceiver(receiver); super.onDestroy() }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(9, 10, 16)); setPadding(dp(24), dp(12), dp(24), dp(12)) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, x -> val b = x.getInsets(WindowInsetsCompat.Type.systemBars()); v.setPadding(dp(24), b.top + dp(12), dp(24), b.bottom + dp(12)); x }
        val titleRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(TextView(this).apply { text = "KAS-прослушка"; textSize = 27f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD); includeFontPadding = false }, LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(TextView(this).apply { text = "v1.0.9"; textSize = 10f; setTextColor(Color.rgb(157, 163, 180)); gravity = Gravity.CENTER_VERTICAL; includeFontPadding = false }, LinearLayout.LayoutParams(-2, -2))
        root.addView(titleRow, wrap())
        root.addView(label("микрофон телефона → наушники").apply { textSize = 14f; setPadding(0, dp(3), 0, 0) }, wrap())
        state = label("готово к запуску").apply { textSize = 14f; gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(1)) }
        root.addView(state, wrap())
        listenButton = button("НАЧАТЬ ПРОСЛУШИВАНИЕ").apply { setOnClickListener { toggleListening() } }
        root.addView(listenButton, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(1) })
        section(root, "УСИЛЕНИЕ")
        root.addView(Slider(this).apply { valueFrom = .5f; valueTo = 5f; value = 1.7f; stepSize = .1f; addOnChangeListener { _, v, _ -> send(ListeningService.ACTION_GAIN, v) } }, LinearLayout.LayoutParams(-1, dp(40)))
        root.addView(label("1.7× — комфортное усиление"), wrap())
        section(root, "ЭКВАЛАЙЗЕР")
        val eq = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("мягкий" to 0, "голос" to 1, "детали" to 2, "свой" to 3).forEach { (name, value) ->
            val b = button(name).apply {
                textSize = 12f; isSingleLine = true; ellipsize = null; gravity = Gravity.CENTER; setPadding(0, 0, 0, 0); backgroundColor(value == selectedEq)
                setOnClickListener { selectedEq = value; prefs.edit().putInt("eq_mode", value).apply(); updateEqButtons(eq); sendEq(value); if (value == 3) showCustomEqualizer() }
                setOnLongClickListener { if (value == 3) { showCustomEqualizer(); true } else false }
            }
                eq.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        root.addView(eq, wrap())
        root.addView(Switch(this).apply { text = "Шумоподавление"; textSize = 16f; setTextColor(Color.WHITE); isChecked = false; setOnCheckedChangeListener { _, v -> sendBool(ListeningService.ACTION_NOISE, v) } }, LinearLayout.LayoutParams(-1, dp(48)))
        val formatTitle = TextView(this).apply { text = "ФОРМАТ ЗАПИСИ"; textSize = 12f; setTextColor(Color.rgb(139, 92, 246)); setTypeface(null, Typeface.BOLD); setPadding(0, dp(8), 0, dp(1)); setOnClickListener { showFormatHelp() } }
        root.addView(formatTitle, wrap())
        formatHelp = label(formatDescriptions[0]).apply { visibility = View.GONE; setPadding(0, dp(2), 0, dp(2)) }
        root.addView(formatHelp, wrap())
        val formatAdapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, formats) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View = (super.getView(position, convertView, parent) as TextView).apply { textSize = 12.8f }
            override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View = (super.getDropDownView(position, convertView, parent) as TextView).apply { textSize = 12.8f }
        }
        val spinner = Spinner(this).apply { adapter = formatAdapter; setSelection(selectedFormat); onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onNothingSelected(p: AdapterView<*>?) {} ; override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { selectedFormat = pos; formatHelp.text = formatDescriptions[pos]; prefs.edit().putInt("record_format", pos).apply(); sendFormat(pos) } } }
        spinner.setPopupBackgroundDrawable(GradientDrawable().apply { setColor(Color.rgb(28, 25, 40)); cornerRadius = dp(14).toFloat() })
        root.addView(spinner, LinearLayout.LayoutParams(-1, dp(40)))
        recordButton = button("●  НАЧАТЬ ЗАПИСЬ").apply { backgroundColor(false); setOnClickListener { if (recording) sendRecording(false) else { if (!active) startListening(); sendRecording(true) } } }
        root.addView(recordButton, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(2) })
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; visibility = View.GONE }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(4) })
        val filesHeader = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
         filesHeader.addView(TextView(this).apply { text = "СОХРАНЁННЫЕ ФАЙЛЫ"; textSize = 12f; setTextColor(Color.rgb(139, 92, 246)); setTypeface(null, Typeface.BOLD); gravity = Gravity.BOTTOM; setPadding(0, dp(8), 0, dp(1)) }, LinearLayout.LayoutParams(0, dp(36), 1f))
         filesHeader.addView(button("🗑").apply { setTextColor(Color.RED); contentDescription = "удалить записи"; setOnClickListener { confirmDelete() } }, LinearLayout.LayoutParams(dp(52), dp(36)).apply { marginStart = dp(6) })
         root.addView(filesHeader, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(4) })
        filesScroll = ScrollView(this).apply { isFillViewport = false }
        filesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, 0) }
        filesScroll.addView(filesBox, LinearLayout.LayoutParams(-1, -2))
        root.addView(filesScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(1) })
        playbackBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(0, 0, 0, 0); clipChildren = false; clipToPadding = false }
        playbackState = label("00:00").apply { textSize = 10f; setPadding(0, 0, 0, 0); includeFontPadding = false; minHeight = 0; gravity = Gravity.CENTER_VERTICAL }
        playbackDuration = label("00:00").apply { textSize = 10f; setPadding(0, 0, 0, 0); includeFontPadding = false; minHeight = 0; gravity = Gravity.CENTER_VERTICAL; textAlignment = View.TEXT_ALIGNMENT_VIEW_END }
        playbackSlider = Slider(this).apply { valueFrom = 0f; valueTo = 1f; minimumHeight = 0; setPadding(0, 0, 0, 0); setLabelFormatter { v -> time(v.toLong()) }; addOnChangeListener { _, v, fromUser -> if (fromUser) player?.seekTo(v.toInt()) } }
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) }
        controls.addView(button("▶").apply { insetTop = 0; insetBottom = 0; setBackgroundColor(Color.rgb(28, 25, 40)); setOnClickListener { player?.start() } }, LinearLayout.LayoutParams(0, dp(34), 1f))
        controls.addView(button("Ⅱ").apply { insetTop = 0; insetBottom = 0; setBackgroundColor(Color.rgb(28, 25, 40)); setOnClickListener { player?.pause() } }, LinearLayout.LayoutParams(0, dp(34), 1f))
        controls.addView(button("■").apply { insetTop = 0; insetBottom = 0; setBackgroundColor(Color.rgb(28, 25, 40)); setOnClickListener { player?.pause(); player?.seekTo(0); if(::playbackSlider.isInitialized) playbackSlider.value = 0f } }, LinearLayout.LayoutParams(0, dp(34), 1f))
        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, 0) }
        timeRow.addView(playbackState, LinearLayout.LayoutParams(-2, dp(14)))
        // -6dp компенсирует внутренний отступ трека Material Slider (16dp), иначе шкала начинается далеко от времени
        timeRow.addView(playbackSlider, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = -dp(6); marginEnd = -dp(6) })
        timeRow.addView(playbackDuration, LinearLayout.LayoutParams(-2, dp(14)))
        playbackBox.addView(timeRow, LinearLayout.LayoutParams(-1, dp(48)))
        playbackBox.addView(controls, LinearLayout.LayoutParams(-1, dp(34)))
        return root
    }

    private fun showFormatHelp() { formatHelp.visibility = View.VISIBLE; handler.postDelayed({ if (!isFinishing) formatHelp.visibility = View.GONE }, 5000) }
    private fun confirmDelete() {
        val targets = if (selectedFiles.isNotEmpty()) selectedFiles.toList() else (getExternalFilesDir("recordings") ?: filesDir).listFiles()?.toList().orEmpty()
        if (targets.isEmpty()) return
        val text = if (selectedFiles.isNotEmpty()) "Удалить выбранные записи (${targets.size})?" else "Удалить все сохранённые записи?"
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Удаление файлов")
            .setMessage(text)
            .setNegativeButton("отмена", null)
            .setPositiveButton("удалить") { _, _ ->
                if (currentFile != null && targets.any { it.absolutePath == currentFile?.absolutePath }) stopPlayback()
                targets.forEach { it.delete() }
                selectedFiles.clear()
                refreshFiles()
            }
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.rgb(28, 28, 32))
                cornerRadius = dp(12).toFloat()
            })
            val buttonColor = Color.rgb(196, 140, 255)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(buttonColor)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(buttonColor)
            dialog.window?.setLayout(dp(300), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
    private fun refreshFiles() {
        if (!::filesBox.isInitialized) return
        val dir = getExternalFilesDir("recordings") ?: filesDir
        val existing = dir.listFiles()?.toSet().orEmpty()
        selectedFiles.retainAll(existing)
        if (currentFile != null && !currentFile!!.exists()) stopPlayback()
        filesBox.removeAllViews()
        existing.sortedByDescending { it.lastModified() }.forEach { file ->
            val isCurrent = currentFile?.absolutePath == file.absolutePath
            val b = button("▶  ${file.name}  (${file.length() / 1024} KB)").apply {
                tag = file.absolutePath
                isSelected = selectedFiles.contains(file)
                backgroundColor(if (isCurrent) true else isSelected)
                setOnClickListener { playFile(file) }
                setOnLongClickListener { if (!selectedFiles.add(file)) selectedFiles.remove(file); refreshFiles(); true }
                // адаптивный шрифт: длинные имена сжимаются, размер файла всегда виден
                setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            val rowGap = if (filesBox.childCount == 0) 0 else dp(1)
            filesBox.addView(b, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = rowGap })
            if (isCurrent) filesBox.addView(playbackBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = playerGap })
        }
    }

    private fun playFile(file: File) {
        if (!file.exists()) { refreshFiles(); return }
        if (currentFile?.absolutePath == file.absolutePath) {
            stopPlayback()
            refreshFiles()
            return
        }
        stopPlayback()
        currentFile = file
        playbackState.text = "00:00"
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setOnPreparedListener { p ->
                    playbackBox.visibility = View.VISIBLE
                    playbackSlider.valueTo = p.duration.toFloat().coerceAtLeast(1f)
                    playbackSlider.value = 0f
                    playbackState.text = "00:00"
                    playbackDuration.text = time(p.duration.toLong())
                    p.start()
                    refreshFiles()
                    filesScroll.post {
                        val target = filesBox.findViewWithTag<View>(file.absolutePath)
                        if (target != null) {
                            val requiredBottom = target.bottom + playerGap + playbackBox.height
                            val top = target.top
                            val bottom = requiredBottom
                            val visibleTop = filesScroll.scrollY
                            val visibleBottom = visibleTop + filesScroll.height
                            filesScroll.scrollTo(0, when {
                                top < visibleTop -> top
                                bottom > visibleBottom -> bottom - filesScroll.height
                                else -> visibleTop
                            }.coerceAtLeast(0))
                        }
                    }
                }
                setOnCompletionListener { playbackState.text = "00:00"; playbackSlider.value = 0f }
                setOnErrorListener { mp, _, _ ->
                    try { mp.reset() } catch (_: Exception) { }
                    try { mp.release() } catch (_: Exception) { }
                    if (player === mp) player = null
                    currentFile = null
                    playbackBox.visibility = View.GONE
                    refreshFiles()
                    true
                }
                setDataSource(file.absolutePath)
                prepareAsync()
            }
        } catch (_: Exception) {
            stopPlayback()
            refreshFiles()
        }
    }

    private fun stopPlayback() {
        player?.stopSafely()
        player?.release()
        player = null
        currentFile = null
        if (::playbackState.isInitialized) playbackState.text = "00:00"
        if (::playbackDuration.isInitialized) playbackDuration.text = "00:00"
        if (::playbackBox.isInitialized) playbackBox.visibility = View.GONE
        if (::playbackSlider.isInitialized) playbackSlider.value = 0f
    }
    private fun MediaPlayer.stopSafely() { try { if (isPlaying) stop() } catch (_: IllegalStateException) { } }
    private fun updateEqButtons(row: LinearLayout) { for (i in 0 until row.childCount) (row.getChildAt(i) as MaterialButton).backgroundColor(i == selectedEq) }
    private fun showCustomEqualizer() { val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), 0) }; listOf("низкие", "низкая середина", "середина", "высокая середина", "высокие").forEachIndexed { i, n -> val t = label("$n: ${bands[i].roundToInt()} dB").apply { setTextColor(Color.WHITE) }; val s = Slider(this).apply { valueFrom = -12f; valueTo = 12f; value = bands[i]; stepSize = 1f; addOnChangeListener { _, v, fromUser -> if (fromUser) { bands[i] = v; t.text = "$n: ${v.roundToInt()} dB" } } }; box.addView(t); box.addView(s) }; AlertDialog.Builder(this).setTitle("Полосный эквалайзер").setView(box).setNegativeButton("отмена", null).setPositiveButton("сохранить") { _, _ -> prefs.edit().putString("eq_custom_bands", bands.joinToString(",")).putInt("eq_mode", 3).apply(); sendEq(3); selectedEq = 3 }.show() }
    private fun button(text: String) = MaterialButton(this).apply { this.text = text; setTextColor(Color.WHITE); setBackgroundColor(Color.rgb(28, 25, 40)); cornerRadius = dp(12); minHeight = 0; isSingleLine = true }
    private fun MaterialButton.backgroundColor(on: Boolean) { setBackgroundColor(if (on) Color.rgb(109, 76, 195) else Color.rgb(28, 25, 40)) }
    private fun section(r: LinearLayout, t: String) { r.addView(TextView(this).apply { text = t; textSize = 12f; setTextColor(Color.rgb(139, 92, 246)); setTypeface(null, Typeface.BOLD); setPadding(0, dp(8), 0, dp(1)) }, wrap()) }
    private fun label(t: String) = TextView(this).apply { text = t; textSize = 12f; setTextColor(Color.rgb(157, 163, 180)); setPadding(0, 0, 0, dp(2)) }
    private fun wrap() = LinearLayout.LayoutParams(-1, -2)
    private fun time(ms: Long) = String.format(Locale.US, "%02d:%02d", (ms / 60000) % 60, (ms / 1000) % 60)
    private fun toggleListening() {
        if (active) {
            startService(Intent(this, ListeningService::class.java).setAction(ListeningService.ACTION_STOP))
            return
        }
        val missing = buildList {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isNotEmpty()) {
            permission.launch(missing.toTypedArray())
            return
        }
        startListening()
    }
    private fun startListening() { ContextCompat.startForegroundService(this, Intent(this, ListeningService::class.java).setAction(ListeningService.ACTION_START)) }
    private fun send(a: String, v: Float) = startService(Intent(this, ListeningService::class.java).setAction(a).putExtra(ListeningService.EXTRA_VALUE, v))
    private fun sendEq(v: Int) = startService(Intent(this, ListeningService::class.java).setAction(ListeningService.ACTION_EQ).putExtra(ListeningService.EXTRA_VALUE, v))
    private fun sendBool(a: String, v: Boolean) = startService(Intent(this, ListeningService::class.java).setAction(a).putExtra(ListeningService.EXTRA_VALUE, v))
    private fun sendRecording(enabled: Boolean) = startService(Intent(this, ListeningService::class.java).setAction(ListeningService.ACTION_RECORD).putExtra(ListeningService.EXTRA_VALUE, enabled).putExtra(ListeningService.EXTRA_FORMAT, selectedFormat))
    private fun sendFormat(v: Int) = startService(Intent(this, ListeningService::class.java).setAction(ListeningService.ACTION_FORMAT).putExtra(ListeningService.EXTRA_VALUE, v))
}
