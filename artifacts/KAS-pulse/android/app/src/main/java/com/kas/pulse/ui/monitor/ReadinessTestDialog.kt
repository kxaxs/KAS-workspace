package com.kas.pulse.ui.monitor

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kas.pulse.ble.HeartRateHub
import com.kas.pulse.data.monitor.HrvMath
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.monitor.PersonalModel
import com.kas.pulse.data.prefs.ReadinessTestStore
import com.kas.pulse.data.prefs.UserPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Фулскрин-диалог теста готовности (кнопка «ТЕСТ» в строке готовности
 * окна мониторинга). Три стандартизированных протокола:
 *
 *  • Ортостатическая проба: 1 мин лёжа/сидя + 1,5 мин стоя. Реакция
 *    пульса на вставание (ΔHR, норма 12–22 уд/мин) — классический
 *    маркер восстановления.
 *  • ВСР в покое: 2 минуты в спокойном положении — RMSSD, SDNN, pNN50
 *    и сравнение с базой за 7 дней.
 *  • Дыхание 6/мин: 1 минута с пейсером-кругом (вдох 5 с / выдох 5 с).
 *    E:I — максимум пульса на вдохе к минимуму на выдохе: вагальный
 *    тонус (норма ≥ 1,15).
 *
 * Данные: живые RR-интервалы из HeartRateHub (onHubRr), метрики —
 * HrvMath (фильтрация артефактов → HR/RMSSD/SDNN/pNN50 → скор).
 * Базлайн: средние RMSSD и минимумы 5-мин средних ЧСС за последние
 * 7 дней записи (сегодня не считается).
 */
object ReadinessTestDialog {

    /** Фаза протокола. */
    private data class Phase(
        val icon: String,
        val name: String,
        val hint: String,
        val secs: Int,
        val stand: Boolean,
        /** Дыхательный тест: фаза с пейсером (вдох/выдох 5/5 с). */
        val breath: Boolean = false
    )

    private val PROTO_ORTHO = listOf(
        Phase("🛌", "Лягте или сядьте",
            "Полежите спокойно минуту — датчик измеряет пульс и вариабельность в покое", 60, false),
        Phase("🧍", "Встаньте",
            "Встаньте и стойте спокойно, не двигайтесь — измеряем реакцию пульса на вставание", 90, true)
    )
    private val PROTO_REST = listOf(
        Phase("🧘", "Сидите в покое",
            "Сидите спокойно, дышите ровно, не разговаривайте — 2 минуты измерения", 120, false)
    )
    private val PROTO_BREATH = listOf(
        Phase("🌬️", "Дышите с пейсером",
            "Вдох носом 5 с — круг растёт, выдох 5 с — сжимается. Дышите животом, не спешите",
            60, false, breath = true)
    )

    private val dateKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun show(context: Context) {
        if (HeartRateHub.state != HeartRateHub.State.CONNECTED) {
            Toast.makeText(context, "Сначала подключите датчик пульса", Toast.LENGTH_SHORT).show()
            return
        }
        TestSession(context).run()
    }

    /** Один сеанс теста: экраны выбора → выполнения → результата. */
    private class TestSession(private val ctx: Context) {

        private val dp = { v: Int -> (v * ctx.resources.displayMetrics.density).toInt() }
        private val handler = Handler(Looper.getMainLooper())
        private val dialog = Dialog(ctx).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }

        // ── Голос (TTS) и вибрация ──
        /** Синтез речи для подсказок фаз; инициализация асинхронная. */
        private var tts: TextToSpeech? = null
        private var ttsReady = false
        /** Фраза, пришедшая до готовности TTS (озвучим сразу после init). */
        private var pendingSpeak: String? = null
        private val vibrator: Vibrator? by lazy {
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                        ?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            } catch (_: Exception) {
                null
            }
        }

        /** Озвучить фразу; пока TTS не готов — копим последнюю. */
        private fun speak(text: String) {
            if (ttsReady) {
                try {
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kas_test")
                } catch (_: Exception) {
                }
            } else {
                pendingSpeak = text
            }
        }

        /** Вибросигнал паттерном (пауза-мс, длительность-мс, …). */
        private fun vibrate(pattern: LongArray) {
            try {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } catch (_: Exception) {
            }
        }

        private var proto: List<Phase> = PROTO_ORTHO
        /** Ключ выбранного протокола: "ortho" | "rest" | "breath". */
        private var protoKey = "ortho"
        private var phaseIdx = 0
        private var phaseStart = 0L
        private var running = false
        private val rest = mutableListOf<Pair<Long, Double>>()
        private val stand = mutableListOf<Pair<Long, Double>>()

        // ── Экраны ──
        private val pickRoot = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val runRoot = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val doneRoot = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        private lateinit var title: TextView
        private lateinit var action: TextView
        private lateinit var phaseIco: TextView
        private lateinit var phaseName: TextView
        private lateinit var phaseHint: TextView
        private lateinit var timerView: TextView
        private lateinit var liveHr: TextView
        private lateinit var liveBeats: TextView
        private lateinit var barFill: View
        private lateinit var scoreView: TextView
        private lateinit var statusView: TextView
        private lateinit var noteView: TextView
        private lateinit var rowsBox: LinearLayout
        private var cardOrtho: LinearLayout? = null
        private var cardRest: LinearLayout? = null
        private var cardBreath: LinearLayout? = null

        // ── Пейсер дыхательного теста ──
        private lateinit var breathBox: LinearLayout
        private lateinit var breathCircle: FrameLayout
        private lateinit var breathLabel: TextView
        private lateinit var breathCount: TextView
        /** Круг 10 с: вдох 5 с (растёт) → выдох 5 с (сжимается), циклы бесконечно. */
        private var pacerAnim: ValueAnimator? = null

        // ── История тестов ──
        private val historyBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private lateinit var historyEmpty: TextView
        private val histTimeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        private val histDateFmt = SimpleDateFormat("d MMM", Locale.getDefault())

        private val ticker = object : Runnable {
            override fun run() {
                if (!running) return
                onTick()
                handler.postDelayed(this, 500)
            }
        }

        /** Слушатель хаба: живые RR → в массивы фаз (на главный поток). */
        private val hubListener = object : HeartRateHub.Listener {
            override fun onHubRr(rrsMs: List<Double>) {
                handler.post {
                    if (!running) return@post
                    val now = System.currentTimeMillis()
                    for (rr in rrsMs) {
                        if (proto[phaseIdx].stand) stand.add(now to rr) else rest.add(now to rr)
                    }
                    liveBeats.text = (rest.size + stand.size).toString()
                }
            }
        }

        fun run() {
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF0D0D1A.toInt())
            }
            root.addView(buildHeader())
            val body = ScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
                isFillViewport = true
            }
            val content = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
            }
            buildPickScreen()
            buildRunScreen()
            buildDoneScreen()
            content.addView(pickRoot)
            content.addView(runRoot)
            content.addView(doneRoot)
            runRoot.visibility = View.GONE
            doneRoot.visibility = View.GONE
            body.addView(content)
            root.addView(body)
            action = buildFooter()
            root.addView(action)
            dialog.setContentView(root)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(0xFF0D0D1A.toInt()))
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            dialog.setOnDismissListener {
                running = false
                handler.removeCallbacks(ticker)
                stopPacer()
                HeartRateHub.removeListener(hubListener)
                // голос: глушим и освобождаем движок TTS
                try {
                    tts?.stop()
                    tts?.shutdown()
                } catch (_: Exception) {
                }
                tts = null
                ttsReady = false
                pendingSpeak = null
            }
            dialog.show()
            HeartRateHub.addListener(hubListener)
            // TTS: русский язык если есть, иначе — только вибрация
            tts = TextToSpeech(ctx) { status ->
                handler.post {
                    val t = tts ?: return@post
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = t.setLanguage(java.util.Locale("ru")) >= TextToSpeech.LANG_AVAILABLE
                        val pend = pendingSpeak
                        pendingSpeak = null
                        if (ttsReady && pend != null) speak(pend)
                    }
                }
            }
        }

        // ── Построение экранов ───────────────────────────────────────

        private fun buildHeader(): View {
            val bar = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(6), dp(16), dp(6))
            }
            val back = TextView(ctx).apply {
                text = "‹"
                setTextColor(Color.WHITE)
                textSize = 26f
                gravity = Gravity.CENTER
                val tv = TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener { dialog.dismiss() }
            }
            title = TextView(ctx).apply {
                text = "Тест готовности"
                setTextColor(Color.WHITE)
                textSize = 17f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            bar.addView(back)
            bar.addView(title)
            return bar
        }

        private fun buildFooter(): TextView =
            TextView(ctx).apply {
                text = "Начать тест"
                setTextColor(0xFF06131A.toInt())
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(16))
                setBackgroundColor(0xFF1DE9B6.toInt())
                val tv = TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setOnClickListener { onAction() }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }

        private fun protoCard(
            icon: String, name: String, sub: String, dur: String, onClick: () -> Unit
        ): LinearLayout {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setBackgroundColor(0xFF1A1A2E.toInt())
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            card.addView(TextView(ctx).apply {
                text = icon
                textSize = 26f
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = dp(12)
                layoutParams = lp
            })
            val txt = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            txt.addView(TextView(ctx).apply {
                text = name
                setTextColor(Color.WHITE)
                textSize = 14.5f
                typeface = Typeface.DEFAULT_BOLD
            })
            txt.addView(TextView(ctx).apply {
                text = sub
                setTextColor(0xFF78909C.toInt())
                textSize = 11.5f
                setLineSpacing(dp(2).toFloat(), 1f)
            })
            card.addView(txt)
            card.addView(TextView(ctx).apply {
                text = dur
                setTextColor(0xFF7C4DFF.toInt())
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
            })
            return card
        }

        private fun buildPickScreen() {
            cardOrtho = protoCard("🧍", "Ортостатическая проба",
                "1 мин лёжа или сидя, затем 1,5 мин стоя. Реакция пульса на вставание — классический маркер восстановления",
                "2,5 мин") { selectProto("ortho") }
            cardRest = protoCard("🧘", "ВСР в покое",
                "2 минуты в спокойном положении. RMSSD, SDNN, pNN50 и сравнение с базой за 7 дней",
                "2 мин") { selectProto("rest") }
            cardBreath = protoCard("🌬️", "Дыхание 6/мин",
                "1 минута с пейсером-кругом: вдох 5 с, выдох 5 с. Отношение E:I — вагальный тонус",
                "1 мин") { selectProto("breath") }
            pickRoot.addView(cardOrtho)
            pickRoot.addView(cardRest)
            pickRoot.addView(cardBreath)
            pickRoot.addView(TextView(ctx).apply {
                text = "Тест проходит с подключённым датчиком: сидите или лежите спокойно, не разговаривайте. Смена фаз объявляется голосом и вибрацией"
                setTextColor(0xFF78909C.toInt())
                textSize = 11.5f
                setLineSpacing(dp(2).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            // ── История тестов (свободная часть окна; свайп влево — удаление) ──
            pickRoot.addView(TextView(ctx).apply {
                text = "ИСТОРИЯ ТЕСТОВ"
                setTextColor(0xFF78909C.toInt())
                textSize = 10.5f
                letterSpacing = 0.12f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(18); bottomMargin = dp(8) }
            })
            historyBox.background = GradientDrawable().apply {
                setColor(0xFF15152A.toInt())
                cornerRadius = dp(12).toFloat()
            }
            historyBox.setPadding(dp(14), dp(2), dp(14), dp(2))
            pickRoot.addView(historyBox)
            historyEmpty = TextView(ctx).apply {
                text = "История пуста — пройдите первый тест"
                setTextColor(0xFF78909C.toInt())
                textSize = 11.5f
                setLineSpacing(dp(2).toFloat(), 1f)
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            pickRoot.addView(historyEmpty)
            selectProto("ortho")
            renderHistory()
        }

        private fun buildRunScreen() {
            phaseIco = TextView(ctx).apply {
                text = "🧘"
                textSize = 42f
                gravity = Gravity.CENTER
            }
            phaseName = TextView(ctx).apply {
                text = "—"
                setTextColor(Color.WHITE)
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            phaseHint = TextView(ctx).apply {
                text = "—"
                setTextColor(0xFF78909C.toInt())
                textSize = 12f
                gravity = Gravity.CENTER
                setLineSpacing(dp(3).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            timerView = TextView(ctx).apply {
                text = "0:00"
                setTextColor(0xFF29D9FF.toInt())
                textSize = 56f
                typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            liveHr = TextView(ctx).apply {
                text = "--"
                setTextColor(Color.WHITE)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            liveBeats = TextView(ctx).apply {
                text = "0"
                setTextColor(Color.WHITE)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            val liveL = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            liveL.addView(liveHr)
            liveL.addView(label("ПУЛЬС"))
            val liveR = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            liveR.addView(liveBeats)
            liveR.addView(label("КАРДИОИНТЕРВАЛОВ"))
            pickRootAdd(runRoot, phaseIco, phaseName, phaseHint, timerView)
            // ── Пейсер дыхательного теста: круг растёт на вдохе, сжимается на выдохе ──
            breathBox = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
            breathCircle = FrameLayout(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF2A2148.toInt())
                    setStroke(dp(3), 0xFF7C4DFF.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply {
                    topMargin = dp(14)
                    bottomMargin = dp(4)
                }
            }
            breathLabel = TextView(ctx).apply {
                text = "ВДОХ"
                setTextColor(0xFFD8D8F0.toInt())
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.12f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            breathCircle.addView(breathLabel)
            breathBox.addView(breathCircle)
            breathCount = TextView(ctx).apply {
                text = "5"
                setTextColor(0xFF78909C.toInt())
                textSize = 13f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            breathBox.addView(breathCount)
            runRoot.addView(breathBox)
            val liveRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(6), dp(10), dp(6), 0)
            }
            liveRow.addView(liveL)
            liveRow.addView(liveR)
            runRoot.addView(liveRow)
            // полоса прогресса
            val bar = LinearLayout(ctx).apply {
                setBackgroundColor(0xFF1A1A2E.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(6)
                ).apply { topMargin = dp(14) }
            }
            barFill = View(ctx).apply {
                setBackgroundColor(0xFF29D9FF.toInt())
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f)
            }
            bar.addView(barFill)
            runRoot.addView(bar)
        }

        /** Вспомогательное: подряд добавить вью в контейнер. */
        private fun pickRootAdd(box: LinearLayout, vararg views: View) {
            for (v in views) box.addView(v)
        }

        private fun label(txt: String): TextView =
            TextView(ctx).apply {
                text = txt
                setTextColor(0xFF78909C.toInt())
                textSize = 10f
                letterSpacing = 0.08f
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            }

        private fun buildDoneScreen() {
            scoreView = TextView(ctx).apply {
                text = "--"
                textSize = 54f
                typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
                setTextColor(0xFF78909C.toInt())
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            statusView = TextView(ctx).apply {
                text = "—"
                setTextColor(Color.WHITE)
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, 0)
            }
            noteView = TextView(ctx).apply {
                text = ""
                setTextColor(0xFF78909C.toInt())
                textSize = 11.5f
                gravity = Gravity.CENTER
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(0, dp(4), 0, dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            rowsBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            pickRootAdd(doneRoot, scoreView, statusView, noteView, rowsBox)
        }

        // ── Логика экранов ───────────────────────────────────────────

        // ── История тестов ────────────────────────────────────────────

        /** Перерисовать список истории (свежие сверху). */
        private fun renderHistory() {
            openRowView = null
            historyBox.removeAllViews()
            val list = ReadinessTestStore(ctx).getAll()
            if (list.isEmpty()) {
                historyEmpty.visibility = View.VISIBLE
                return
            }
            historyEmpty.visibility = View.GONE
            for ((idx, rec) in list.withIndex()) {
                historyBox.addView(histRow(rec, idx))
                if (idx < list.size - 1) historyBox.addView(View(ctx).apply {
                    setBackgroundColor(0xFF2D2D4A.toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                    )
                })
            }
        }

        /** Строка истории: красный слой удаления под контентом, свайп влево. */
        private fun histRow(rec: ReadinessTestStore.Record, idx: Int): View {
            val density = ctx.resources.displayMetrics.density
            val row = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            // слой удаления: красный фон строки + подпись справа (виден при свайпе)
            row.background = GradientDrawable().apply { setColor(0xFFC62828.toInt()) }
            row.addView(TextView(ctx).apply {
                text = "🗑 УДАЛИТЬ"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.04f
                setPadding(dp(18), 0, 0, 0)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL or Gravity.END
                )
            })
            // контент строки
            val inner = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(11), dp(2), dp(11))
                setBackgroundColor(0xFF15152A.toInt())
            }
            val main = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            main.addView(TextView(ctx).apply {
                text = "${fmtTestDate(rec.ts)} · ${protoName(rec.proto)}"
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            })
            val isBreath = rec.proto == "breath"
            main.addView(TextView(ctx).apply {
                text = if (isBreath) {
                    "🌬️ E:I " + (rec.ei?.let { String.format(Locale.US, "%.2f", it) } ?: "—") +
                        (rec.eiDeltaBpm?.let { " · размах $it уд/мин" } ?: "") +
                        " · ❤ ${rec.hrBpm} · " +
                        (if (rec.artPct > 8) "артефакты ${rec.artPct}%" else "чисто")
                } else {
                    "❤ ${rec.hrBpm} · 📊 ${rec.rmssdMs} мс" + (
                        rec.deltaBpm?.let { " · Δ${if (it >= 0) "+" else ""}$it" } ?: ""
                        ) + " · " + (
                        if (rec.artPct > 8) "артефакты ${rec.artPct}%" else "чисто"
                        )
                }
                setTextColor(0xFF78909C.toInt())
                textSize = 11f
                setPadding(0, dp(3), 0, 0)
            })
            inner.addView(main)
            // колонка скора: число + статус под ним
            val scoreCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                setPadding(dp(10), 0, 0, 0)
            }
            scoreCol.addView(TextView(ctx).apply {
                text = if (isBreath) {
                    rec.ei?.let { String.format(Locale.US, "%.2f", it) } ?: "--"
                } else {
                    rec.score?.toString() ?: "--"
                }
                setTextColor(if (isBreath) eiColor(rec.ei) else scoreColor(rec.score))
                textSize = 22f
                typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
                gravity = Gravity.END
            })
            scoreCol.addView(TextView(ctx).apply {
                text = if (isBreath) {
                    if (rec.ei != null) rec.status else "Мало данных"
                } else {
                    rec.score?.let { rec.status } ?: "Нет базы"
                }
                setTextColor(0xFF78909C.toInt())
                textSize = 10f
                gravity = Gravity.END
                setPadding(0, dp(2), 0, 0)
            })
            inner.addView(scoreCol)
            row.addView(inner)
            attachRowSwipe(inner, density)
            // тап по открытой красной области — удаление сразу, без диалога
            row.isClickable = true
            row.setOnClickListener { deleteTestRow(idx) }
            return row
        }

        /** Открытая свайпом строка истории (открыта может быть только одна). */
        private var openRowView: View? = null

        /** Закрыть ранее открытую строку. */
        private fun closeOpenRow(except: View?) {
            val prev = openRowView
            if (prev != null && prev !== except) {
                prev.animate().translationX(0f).setDuration(150).start()
            }
            openRowView = null
        }

        /** Удаление записи: тап по кнопке «УДАЛИТЬ» (без диалога подтверждения). */
        private fun deleteTestRow(idx: Int) {
            ReadinessTestStore(ctx).removeAt(idx)
            renderHistory()
            Toast.makeText(ctx, "Тест удалён", Toast.LENGTH_SHORT).show()
        }

        /** Свайп влево по строке: открывает кнопку удаления; тап по кнопке — удаляет. */
        @SuppressLint("ClickableViewAccessibility")
        private fun attachRowSwipe(inner: View, density: Float) {
            val limit = 96f * density
            val threshold = 60f * density
            var sx = 0f
            var sy = 0f
            var dx = 0f
            var startTx = 0f
            var live = false
            inner.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = ev.x
                        sy = ev.y
                        dx = 0f
                        startTx = v.translationX      // строка может быть уже открыта
                        live = true
                        v.animate().cancel()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!live) return@setOnTouchListener true
                        dx = ev.x - sx
                        val dy = ev.y - sy
                        if (Math.abs(dy) > 18f * density && Math.abs(dy) > Math.abs(dx)) {
                            // вертикальный скролл — жест не наш, отпускаем
                            live = false
                            v.animate().translationX(startTx).setDuration(150).start()
                            return@setOnTouchListener true
                        }
                        v.translationX = (startTx + dx).coerceIn(-limit, 0f)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (live) {
                            if (ev.actionMasked == MotionEvent.ACTION_UP && dx < -threshold) {
                                closeOpenRow(v)                  // открыта одна строка
                                openRowView = v
                                v.animate().translationX(-limit).setDuration(150).start()
                            } else {                             // тап по содержимому тоже закрывает
                                if (openRowView === v) openRowView = null
                                v.animate().translationX(0f).setDuration(150).start()
                            }
                            live = false
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        private fun fmtTestDate(ts: Long): String {
            fun dayStart(cal: Calendar): Long {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                return cal.timeInMillis
            }
            val day = dayStart(Calendar.getInstance().apply { timeInMillis = ts })
            val today = dayStart(Calendar.getInstance())
            val d = if (day == today) "Сегодня" else histDateFmt.format(Date(ts))
            return "$d, ${histTimeFmt.format(Date(ts))}"
        }

        private fun protoName(p: String): String = when (p) {
            "ortho" -> "Ортостатическая проба"
            "breath" -> "Дыхание 6/мин"
            else -> "ВСР в покое"
        }

        /** Название протокола для шапки на время теста. */
        private fun protoTitle(): String = when (protoKey) {
            "ortho" -> "Ортостатическая проба"
            "breath" -> "Дыхание 6/мин"
            else -> "ВСР в покое"
        }

        /** Цвет скора в истории: зелёный → жёлтый → оранжевый → красный. */
        private fun scoreColor(score: Int?): Int = when {
            score == null -> 0xFF78909C.toInt()
            score >= 65 -> 0xFF43D17C.toInt()
            score >= 50 -> 0xFFFFCA28.toInt()
            score >= 35 -> 0xFFFFB300.toInt()
            else -> 0xFFFF5252.toInt()
        }

        /** Цвет E:I в истории: зелёный (≥1,15) → жёлтый (≥1,08) → красный. */
        private fun eiColor(ei: Double?): Int = when {
            ei == null -> 0xFF78909C.toInt()
            ei >= 1.15 -> 0xFF43D17C.toInt()
            ei >= 1.08 -> 0xFFFFCA28.toInt()
            else -> 0xFFFF5252.toInt()
        }

        private fun selectProto(key: String) {
            protoKey = key
            proto = when (key) {
                "ortho" -> PROTO_ORTHO
                "breath" -> PROTO_BREATH
                else -> PROTO_REST
            }
            val sel = 0xFF2A2050.toInt()
            val unsel = 0xFF1A1A2E.toInt()
            cardOrtho?.setBackgroundColor(if (key == "ortho") sel else unsel)
            cardRest?.setBackgroundColor(if (key == "rest") sel else unsel)
            cardBreath?.setBackgroundColor(if (key == "breath") sel else unsel)
        }

        private fun showScreen(which: LinearLayout) {
            pickRoot.visibility = if (which === pickRoot) View.VISIBLE else View.GONE
            runRoot.visibility = if (which === runRoot) View.VISIBLE else View.GONE
            doneRoot.visibility = if (which === doneRoot) View.VISIBLE else View.GONE
        }

        private fun onAction() {
            when {
                pickRoot.visibility == View.VISIBLE -> startTest()
                runRoot.visibility == View.VISIBLE -> { stop(); dialog.dismiss() }
                else -> dialog.dismiss()
            }
        }

        private fun startTest() {
            phaseIdx = 0
            phaseStart = System.currentTimeMillis()
            rest.clear()
            stand.clear()
            running = true
            title.text = protoTitle()
            action.text = "Прервать"
            action.setTextColor(Color.WHITE)
            action.setBackgroundColor(0xFFFF5252.toInt())
            renderPhase()
            showScreen(runRoot)
            handler.post(ticker)
            if (protoKey == "breath") startPacer()
            vibrate(longArrayOf(0, 250))                  // старт — один длинный
        }

        /** Запустить круг пейсера: цикл 10 с бесконечно, с нуля фазы. */
        private fun startPacer() {
            stopPacer()
            breathCircle.scaleX = 0.55f
            breathCircle.scaleY = 0.55f
            pacerAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 10_000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { an ->
                    val pos = (an.animatedValue as Float) * 10f
                    val inh = pos < 5f
                    breathLabel.text = if (inh) "ВДОХ" else "ВЫДОХ"
                    breathCount.text = (
                        if (inh) Math.ceil((5f - pos).toDouble()) else Math.ceil((10f - pos).toDouble())
                        ).toInt().toString()
                    val k = if (inh) 0.55f + 0.45f * (pos / 5f)
                            else 1f - 0.45f * ((pos - 5f) / 5f)
                    breathCircle.scaleX = k
                    breathCircle.scaleY = k
                }
            }.also { it.start() }
        }

        private fun stopPacer() {
            pacerAnim?.cancel()
            pacerAnim = null
        }

        private fun renderPhase() {
            val ph = proto[phaseIdx]
            phaseIco.text = ph.icon
            phaseName.text = ph.name
            phaseHint.text = ph.hint
            breathBox.visibility = if (ph.breath) View.VISIBLE else View.GONE
            timerView.text = String.format(
                Locale.ROOT, "%d:%02d", ph.secs / 60, ph.secs % 60
            )
            setBar(0f)
            speak(ph.name)                                 // «Лягте или сядьте» / «Встаньте» / «Сидите в покое»
            vibrate(longArrayOf(0, 120, 80, 120))          // смена фазы — двойной короткий
        }

        private fun setBar(k: Float) {
            (barFill.layoutParams as LinearLayout.LayoutParams).weight = k.coerceIn(0f, 1f)
            barFill.requestLayout()
        }

        private fun onTick() {
            val now = System.currentTimeMillis()
            val ph = proto[phaseIdx]
            val el = (now - phaseStart) / 1000f
            // живой пульс — как его сообщает датчик
            val bpm = HeartRateHub.lastBpm
            if (bpm > 0) liveHr.text = bpm.toString()
            timerView.text = String.format(
                Locale.ROOT, "%d:%02d", (el / 60).toInt(), (el % 60).toInt()
            )
            setBar(el / ph.secs)
            if (el >= ph.secs) {
                if (phaseIdx + 1 < proto.size) {
                    phaseIdx++
                    phaseStart = now
                    renderPhase()
                } else {
                    finishTest()
                }
            }
        }

        private fun stop() {
            running = false
            handler.removeCallbacks(ticker)
            stopPacer()
            HeartRateHub.removeListener(hubListener)
        }

        /** Финиш: метрики, скор и экран результата. */
        private fun finishTest() {
            stop()
            speak("Тест завершён")                         // финальная подсказка
            vibrate(longArrayOf(0, 80, 60, 80, 60, 250))   // финиш — два коротких + длинный
            val isBreath = protoKey == "breath"
            // покой — последние 30 с фазы лёжа/сидя (дыхание — вся минута, RSA нужна целиком)
            val restEnd = if (rest.isNotEmpty()) rest.last().first else System.currentTimeMillis()
            val restRr = rest.filter {
                it.first >= restEnd - (if (isBreath) 60_000L else 30_000L)
            }.map { it.second }
            val q = HrvMath.cleanRr(restRr)
            val m = HrvMath.metrics(q.clean)
            val ortho = HrvMath.orthoStats(rest, stand)
            val base = baseline7()

            // E:I дыхательного теста: классика глубокой пробы — максимум пульса
            // на вдохе к минимуму на выдохе, по циклам 10 с (топ-2/низ-2 бьёв — от шума)
            var ei: Double? = null
            var eiDelta: Double? = null
            var eiCycles = 0
            if (isBreath && m != null) {
                val eis = mutableListOf<Double>()
                val deltas = mutableListOf<Double>()
                for (c in 0 until 6) {
                    val a = phaseStart + c * 10_000L
                    val b = a + 5_000L
                    val e = a + 10_000L
                    val inR = rest.filter { it.first > a + 250L && it.first <= b }   // вдох
                    val exR = rest.filter { it.first > b + 250L && it.first <= e }   // выдох
                    if (inR.size >= 3 && exR.size >= 3) {
                        val inHrs = inR.map { 60_000.0 / it.second }.sorted()
                        val exHrs = exR.map { 60_000.0 / it.second }.sorted()
                        val maxIn = inHrs.takeLast(2).average()
                        val minEx = exHrs.take(2).average()
                        eis.add(maxIn / minEx)
                        deltas.add(maxIn - minEx)
                    }
                }
                eiCycles = eis.size
                if (eis.size >= 3) {
                    // округляем до 2 знаков ДО вердикта: экран и история показывают одно и то же
                    ei = (eis.average() * 100).roundToInt() / 100.0
                    eiDelta = (deltas.average() * 10).roundToInt() / 10.0
                }
            }
            // CoV ритма — SDNN / средний RR (скрининг регулярности: фибрилляция
            // даёт хаотичные интервалы и CoV > 0,13)
            val cov = m?.let { (it.sdnnMs / (60_000.0 / it.hrBpm) * 1000).roundToInt() / 1000.0 }

            title.text = "Результат теста"
            action.text = "Закрыть"
            action.setTextColor(0xFFB0B0CC.toInt())
            action.setBackgroundColor(0xFF1A1A2E.toInt())
            showScreen(doneRoot)

            if (m == null) {
                scoreView.text = "--"
                statusView.text = "Недостаточно данных"
                noteView.text = "Датчик передал слишком мало кардиоинтервалов — повторите тест"
                return
            }

            val artPct = q.artifactPct
            val qual = when {
                artPct > 20 -> "низкое ($artPct% артефактов)"
                artPct > 8 -> "среднее"
                else -> "хорошее"
            }
            val rows = mutableListOf<Pair<String, String>>(
                "❤ Пульс покоя" to "${m.hrBpm.roundToInt()} уд/мин",
                "📊 RMSSD" to "${m.rmssdMs.roundToInt()} мс",
                "📈 SDNN" to "${m.sdnnMs.roundToInt()} мс",
                "💗 pNN50" to "${m.pnn50Pct.roundToInt()}%"
            )
            if (protoKey == "ortho" && ortho.hrPeak != null) {
                rows.add("⬆ Пик после вставания" to "${ortho.hrPeak.roundToInt()} уд/мин")
                ortho.hrStab?.let { rows.add("➡ Стабилизация" to "${it.roundToInt()} уд/мин") }
                ortho.deltaBpm?.let {
                    rows.add("Δ Реакция" to "${if (it >= 0) "+" else ""}${it.roundToInt()} уд/мин")
                }
            }

            // личная норма ортостазы — из персональной калибровки
            val up = UserPreferences(ctx)
            val prof = up.loadProfile()
            val cal = PersonalModel.compute(
                MonitorStore.get(ctx).snapshot(),
                ReadinessTestStore(ctx).getAll(),
                up.loadCalibResetMs(),
                prof.sleepFromHour,
                prof.sleepToHour
            )
            // дыхательный тест не имеет скора готовности — только вердикт E:I
            val r = if (!isBreath) HrvMath.readiness(
                HrvMath.ScoreInput(
                    ortho = protoKey == "ortho",
                    rmssd = m.rmssdMs,
                    baseRmssd = base.rmssdMs,
                    hrRest = ortho.hrRest ?: m.hrBpm,
                    baseHr = base.restHrBpm,
                    dHr = ortho.deltaBpm,
                    orthoNormLo = cal.orthoLo,
                    orthoNormHi = cal.orthoHi
                )
            ) else null
            // вердикт E:I: текст + цвет
            val bVerdict: Pair<String, Int>? = ei?.let {
                when {
                    it >= 1.15 -> "Хороший тонус блуждающего нерва" to 0xFF43D17C.toInt()
                    it >= 1.08 -> "Тонус умеренный" to 0xFFFFCA28.toInt()
                    else -> "Дыхательная аритмия снижена" to 0xFFFF5252.toInt()
                }
            }
            // история тестов: свежие сверху, храним последние 30
            ReadinessTestStore(ctx).add(
                ReadinessTestStore.Record(
                    ts = System.currentTimeMillis(),
                    proto = protoKey,
                    score = r?.score,
                    status = if (isBreath) (bVerdict?.first ?: "Мало данных")
                             else (r?.status ?: "Нет базы"),
                    hrBpm = m.hrBpm.roundToInt(),
                    rmssdMs = m.rmssdMs.roundToInt(),
                    sdnnMs = m.sdnnMs.roundToInt(),
                    pnn50Pct = m.pnn50Pct.roundToInt(),
                    deltaBpm = if (protoKey == "ortho") ortho.deltaBpm?.roundToInt() else null,
                    ei = ei,
                    eiDeltaBpm = eiDelta?.roundToInt(),
                    cov = cov,
                    artPct = q.artifactPct
                )
            )
            // ── дыхательный тест: своя шкала результата (E:I вместо готовности) ──
            if (isBreath) {
                if (ei == null) {
                    scoreView.text = "--"
                    scoreView.setTextColor(0xFF78909C.toInt())
                    statusView.text = "Не хватило циклов"
                    statusView.setTextColor(0xFF78909C.toInt())
                    noteView.text = "Качество записи: $qual · повторите тест, дыша строго по кругу"
                    renderRows(rows)
                    return
                }
                rows.add("🌬️ E:I (вдох/выдох)" to String.format(Locale.US, "%.2f", ei))
                rows.add(
                    "⚖ Размах дыхательной аритмии" to
                        String.format(Locale.US, "%.1f", eiDelta) + " уд/мин"
                )
                scoreView.text = String.format(Locale.US, "%.2f", ei)
                val bc = bVerdict?.second ?: 0xFF78909C.toInt()
                scoreView.setTextColor(bc)
                statusView.text = "🌬️ ${bVerdict?.first ?: ""}"
                statusView.setTextColor(bc)
                noteView.text = "Качество записи: $qual · циклов учтено: $eiCycles" +
                    " · норма E:I ≥ 1,15, ниже 1,08 — сниженный вагальный тонус"
                renderRows(rows)
                return
            }
            if (r == null) {
                // метрики есть, базы нет — сравнивать не с чем
                scoreView.text = "--"
                statusView.text = "Нет базы для сравнения"
                statusView.setTextColor(0xFFFFCA28.toInt())
                noteView.text = "Качество записи: $qual · интервалов: ${q.clean.size}" +
                    " · носите датчик несколько дней — появится базовая линия"
                renderRows(rows)
                return
            }
            scoreView.text = r.score.toString()
            scoreView.setTextColor(r.color)
            statusView.text = "${r.icon} ${r.status}"
            statusView.setTextColor(r.color)
            noteView.text = "Качество записи: $qual · интервалов: ${q.clean.size}" + (
                if (base.rmssdMs != null) " · база за ${base.days} дн."
                else " · базы за 7 дней нет"
                )
            for (p in r.parts) {
                rows.add(p.label to "${p.note} · ${p.score}/100")
            }
            renderRows(rows)
        }

        private fun renderRows(rows: List<Pair<String, String>>) {
            rowsBox.removeAllViews()
            for ((label, value) in rows) {
                val r = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(9), 0, dp(9))
                }
                r.addView(TextView(ctx).apply {
                    text = label
                    setTextColor(0xFF9E9EB8.toInt())
                    textSize = 13.5f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                r.addView(TextView(ctx).apply {
                    text = value
                    setTextColor(Color.WHITE)
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                })
                rowsBox.addView(r)
                rowsBox.addView(View(ctx).apply {
                    setBackgroundColor(0xFF22223A.toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                    )
                })
            }
        }

        /** База за 7 дней из записи мониторинга (сегодня не считается). */
        private fun baseline7(): HrvMath.Baseline {
            val todayKey = dateKeyFmt.format(Date())
            // Глубокий снимок (2.14.4): живые списки точек пополняются
            // GATT-потоком каждую секунду — итерация живой копии роняла
            // тест (ConcurrentModificationException)
            val days = MonitorStore.get(ctx).snapshot()
                .filter { it.date != todayKey }
                .takeLast(7)
            val stats = days.map { d ->
                HrvMath.DayStats(
                    rmssdMean = if (d.rmssds.isNotEmpty())
                        d.rmssds.sum().toDouble() / d.rmssds.size else null,
                    restHr = HrvMath.minAvg5(d.times.zip(d.bpms))
                )
            }
            return HrvMath.baseline(stats)
        }
    }
}
