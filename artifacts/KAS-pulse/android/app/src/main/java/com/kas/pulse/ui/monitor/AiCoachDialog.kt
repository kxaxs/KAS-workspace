package com.kas.pulse.ui.monitor

import android.animation.ObjectAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.kas.pulse.data.ai.AiClient
import com.kas.pulse.data.monitor.WellnessAnalyzer
import com.kas.pulse.data.prefs.UserPreferences
import java.util.Locale

/**
 * Фулскрин-диалог «🤖 ИИ-разбор дня» (кнопка в карточке заключения окна
 * мониторинга). Отправляет модели дайджест метрик, уже рассчитанных
 * приложением офлайн (готовность, сон, пульс покоя, HRV, активности,
 * флаги кардиоскрининга), и показывает разбор + отвечает на вопросы
 * по дню. Провайдер — Google Gemini; ключ —
 * пользовательский из настроек. Без ключа или при ошибке связи —
 * детерминированный офлайн-разбор из заключения. Зеркально диалогу
 * aiBack превью (preview.html).
 */
object AiCoachDialog {

    fun show(context: Context, result: WellnessAnalyzer.Result?) {
        Session(context, result).run()
    }

    /** Один сеанс диалога с ИИ. */
    private class Session(private val ctx: Context, private val res: WellnessAnalyzer.Result?) {

        private val dp = { v: Int -> (v * ctx.resources.displayMetrics.density).toInt() }
        private val handler = Handler(Looper.getMainLooper())
        private val dialog = Dialog(ctx).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        private val prefs = UserPreferences(ctx)

        private lateinit var modeView: TextView
        private lateinit var thinkingView: TextView
        private lateinit var answerView: TextView
        private lateinit var askBox: LinearLayout
        private lateinit var questionEdit: EditText
        private lateinit var body: ScrollView

        private var thinkingAnim: ObjectAnimator? = null

        /** Дайджест и последний ответ — контекст для вопросов. */
        private var digest = ""
        private var lastAnswer = ""

        fun run() {
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF0D0D1A.toInt())
            }
            root.addView(buildHeader())
            body = ScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
                isFillViewport = true
            }
            val content = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(16))
            }

            modeView = TextView(ctx).apply {
                text = "ИИ-коуч"
                setTextColor(0xFF78909C.toInt())
                textSize = 12f
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(0, dp(6), 0, dp(6))
            }
            thinkingView = TextView(ctx).apply {
                text = "⏳ ИИ думает…"
                setTextColor(0xFF29D9FF.toInt())
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(18), 0, dp(18))
                visibility = View.GONE
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            answerView = TextView(ctx).apply {
                setTextColor(0xFFE3E3F5.toInt())
                textSize = 13.5f
                setLineSpacing(dp(3).toFloat(), 1f)
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            content.addView(modeView)
            content.addView(thinkingView)
            content.addView(answerView)
            content.addView(buildAskBox())
            body.addView(content)
            root.addView(body)
            dialog.setContentView(root)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(0xFF0D0D1A.toInt()))
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            dialog.show()
            start()
        }

        private fun buildHeader(): View {
            val bar = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(6), dp(16), dp(6))
            }
            bar.addView(TextView(ctx).apply {
                text = "‹"
                setTextColor(Color.WHITE)
                textSize = 26f
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(6), dp(14), dp(6))
                val tv = android.util.TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { dialog.dismiss() }
            })
            bar.addView(TextView(ctx).apply {
                text = "🤖 ИИ-разбор дня"
                setTextColor(Color.WHITE)
                textSize = 17f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            return bar
        }

        /** Поле вопроса + кнопка отправки (видно, когда есть ответ). */
        private fun buildAskBox(): View {
            askBox = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(14) }
            }
            questionEdit = EditText(ctx).apply {
                hint = "Спросите о метриках дня…"
                setTextColor(Color.WHITE)
                setHintTextColor(0xFF607D8B.toInt())
                textSize = 13.5f
                setSingleLine()
                imeOptions = EditorInfo.IME_ACTION_SEND
                inputType = InputType.TYPE_CLASS_TEXT
                background = GradientDrawable().apply {
                    setColor(0xFF1A1A2E.toInt())
                    cornerRadius = dp(10).toFloat()
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_SEND) {
                        sendQuestion()
                        true
                    } else false
                }
            }
            val send = TextView(ctx).apply {
                text = "➤"
                setTextColor(0xFF06131A.toInt())
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(0xFF1DE9B6.toInt())
                    cornerRadius = dp(10).toFloat()
                }
                setOnClickListener { sendQuestion() }
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply {
                    marginStart = dp(8)
                }
            }
            askBox.addView(questionEdit)
            askBox.addView(send)
            return askBox
        }

        // ── Логика ─────────────────────────────────────────────────────────────

        private fun start() {
            if (res == null) {
                modeView.text = "Данных дня ещё нет — носите датчик."
                return
            }
            digest = buildDigest(res)
            if (prefs.aiKey().isBlank()) {
                modeView.text = "ИИ не настроен — офлайн-разбор (ключ можно задать в ⚙ Настройках)"
                showAnswer(buildOfflineInsight(res), canAsk = false)
                return
            }
            val model = prefs.aiModel().ifBlank { AiClient.DEFAULT_MODEL }
            modeView.text = "${AiClient.providerLabel(prefs)} · $model — разбор дня"
            showThinking(true)
            Thread {
                try {
                    val ans = AiClient.chat(
                        prefs,
                        listOf(
                            AiClient.Msg("system", AiClient.SYSTEM),
                            AiClient.Msg("user", digest + "\n\nДай разбор этого дня.")
                        )
                    )
                    handler.post { showAnswer(ans, canAsk = true) }
                } catch (e: Exception) {
                    handler.post {
                        modeView.text =
                            "Ошибка связи (${AiClient.diagnose(e).take(90)}) — офлайн-разбор:"
                        showAnswer(buildOfflineInsight(res), canAsk = false)
                    }
                }
            }.start()
        }

        /** Вопрос по дню: дайджест → прошлый ответ → вопрос. */
        private fun sendQuestion() {
            val q = questionEdit.text.toString().trim()
            if (q.isEmpty() || digest.isEmpty()) return
            questionEdit.setText("")
            askBox.visibility = View.GONE
            showThinking(true)
            Thread {
                try {
                    val ans = AiClient.chat(
                        prefs,
                        listOf(
                            AiClient.Msg("user", digest + "\n\nДай разбор этого дня."),
                            AiClient.Msg("assistant", lastAnswer),
                            AiClient.Msg("user", q)
                        )
                    )
                    handler.post {
                        lastAnswer = "$lastAnswer\n\n— $q\n$ans"
                        showAnswer(lastAnswer, canAsk = true)
                    }
                } catch (e: Exception) {
                    handler.post {
                        modeView.text = "Ошибка связи (${AiClient.diagnose(e).take(90)})"
                        showThinking(false)
                        askBox.visibility = View.VISIBLE
                    }
                }
            }.start()
        }

        private fun showThinking(on: Boolean) {
            thinkingView.visibility = if (on) View.VISIBLE else View.GONE
            if (on) {
                thinkingAnim = ObjectAnimator.ofFloat(thinkingView, "alpha", 0.35f, 1f).apply {
                    duration = 700
                    repeatMode = ObjectAnimator.REVERSE
                    repeatCount = ObjectAnimator.INFINITE
                    start()
                }
            } else {
                thinkingAnim?.cancel()
                thinkingAnim = null
            }
        }

        private fun showAnswer(text: String, canAsk: Boolean) {
            lastAnswer = text
            answerView.text = text
            answerView.visibility = View.VISIBLE
            askBox.visibility = if (canAsk) View.VISIBLE else View.GONE
            showThinking(false)
            body.post { body.fullScroll(View.FOCUS_DOWN) }
        }

        // ── Тексты для модели (зеркально aiDigest / buildOfflineInsight превью) ─

        /** Компактный дайджест метрик дня — только готовые расчёты. */
        private fun buildDigest(r: WellnessAnalyzer.Result): String {
            val s = mutableListOf("Метрики дня (рассчитаны приложением офлайн):")
            s.add("готовность ${r.readiness}/100 (${r.verdict})")
            r.sleep?.let { sl ->
                s.add(
                    "сон ${fmtDur(sl.durationMs)}, глубина ${sl.deepPct}%, REM ${sl.remPct}%, " +
                        "пробуждений ${sl.wakeCount}"
                )
            }
            r.restingHr?.let { s.add("пульс покоя $it уд/мин") }
            r.hrvMs?.let { h ->
                s.add(
                    "HRV (RMSSD) $h мс" + (r.stress?.let { ", стресс $it/100" } ?: "")
                )
            }
            if (r.activities.isNotEmpty()) {
                s.add(
                    "активности: " + r.activities.joinToString(", ") {
                        it.type.label.lowercase(Locale("ru")) + " " + fmtDur(it.durationMs)
                    }
                )
                s.add("расход за день ≈ ${r.dayKcal ?: 0} ккал")
            }
            val scr = r.screening.filter {
                it.state == WellnessAnalyzer.ScrState.FLAG || it.state == WellnessAnalyzer.ScrState.WARN
            }
            if (scr.isNotEmpty()) {
                s.add(
                    "флаги кардиоскрининга: " + scr.joinToString("; ") {
                        "${it.name} (${it.value}) — ${it.note}"
                    }
                )
            } else {
                s.add("флагов кардиоскрининга нет")
            }
            return s.joinToString("\n")
        }

        /** Офлайн-разбор: детерминированный текст из заключения (ИИ не нужен). */
        private fun buildOfflineInsight(r: WellnessAnalyzer.Result): String {
            val c = r.conclusion ?: return "Заключения пока нет — носите датчик."
            val lines = mutableListOf(
                "офлайн-разбор по правилам приложения (ИИ не настроен):",
                "• Итог дня — ${c.title.lowercase(Locale("ru"))}: ${c.sub}."
            )
            c.advice.take(4).forEach { lines.add("• ${it.ico} ${it.text}") }
            val flags = r.screening.filter { it.state == WellnessAnalyzer.ScrState.FLAG }
            if (flags.isNotEmpty()) {
                lines.add("• 🚩 Внимание: " + flags.joinToString("; ") { it.note } + ".")
            }
            return lines.joinToString("\n")
        }

        /** «1 ч 23 мин» / «45 мин». */
        private fun fmtDur(ms: Long): String {
            val min = (ms / 60_000L).toInt()
            val h = min / 60
            val m = min % 60
            return when {
                h > 0 -> "$h ч $m мин"
                else -> "$m мин"
            }
        }
    }
}
