package com.kas.pulse.ui.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import com.kas.pulse.data.monitor.WellnessAnalyzer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Лупа шкалы активности (полоса видов активности в окне мониторинга):
 * касание и протяжка по полосе открывают всплывающее окно (PopupWindow
 * над пальцем) с 10-минутным увеличением участка под пальцем — кривая
 * пульса дня, полоса видов активности, центр-линия и точное время
 * ЧЧ:ММ:СС в шапке. Рисование зеркально лупе суточной диаграммы
 * (MonChartView, режим «день»); порт лупы actBar из preview.html.
 */
class ActStripLoupe(context: Context) {

    private val density = context.resources.displayMetrics.density
    private val scrW = context.resources.displayMetrics.widthPixels
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val secFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private var popup: PopupWindow? = null
    private var host: HostView? = null

    // Данные последнего показа: точки дня, таймлайн, диапазон полосы
    private var points: List<Pair<Long, Int>> = emptyList()
    private var timeline: List<WellnessAnalyzer.ActivitySeg> = emptyList()
    private var segKcalPerMin: List<Double> = emptyList()
    private var t0 = 0L
    private var t1 = 0L
    private var tC = 0L

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val stripPaint = Paint()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2D2D4A.toInt()
        strokeWidth = 1f * density
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF12121F.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2D2D4A.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF29D9FF.toInt()      // центр-линия — точка касания
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0B0CC.toInt()      // строка «пульс» под заголовком
        textSize = 10.5f * density
    }
    private val kcalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB74D.toInt()      // строка «ккал/мин · ккал за период»
        textSize = 10.5f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF29D9FF.toInt()
        textSize = 11f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.RIGHT
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0BEC5.toInt()
        textSize = 8.5f * density
        textAlign = Paint.Align.CENTER
    }

    /** Показать/обновить лупу: anchor — полоса активностей, x/y — касание. */
    fun show(anchor: View, x: Float, y: Float, result: WellnessAnalyzer.Result) {
        val from = result.actFromMs
        val to = result.actToMs
        if (from == null || to == null || to <= from || result.dayPoints.size < 2) {
            hide()
            return
        }
        points = result.dayPoints
        timeline = result.timeline
        segKcalPerMin = result.segKcalPerMin
        t0 = from
        t1 = to
        val fx = (x / max(anchor.width, 1)).coerceIn(0f, 1f)
        tC = t0 + (fx * (t1 - t0)).toLong()

        // Позиция бокса: по центру над пальцем (~1 см запаса);
        // не влезает сверху — под пальцем, тоже с запасом от пальца.
        val boxW = loupeW()
        val boxH = loupeH()
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val scrH = anchor.resources.displayMetrics.heightPixels
        var px = loc[0] + x - boxW / 2f
        px = px.coerceIn(8f, (scrW - boxW - 8).toFloat())
        var py = loc[1] + y - boxH - 89f * density
        if (py < 16f) py = loc[1] + y + 72f * density
        py = py.coerceAtMost((scrH - boxH - 8).toFloat())

        val lp = popup
        if (lp == null) {
            val h = HostView(anchor.context)
            host = h
            val p = PopupWindow(h, boxW, boxH, false).apply {
                isTouchable = false
                isFocusable = false
                isOutsideTouchable = false
            }
            popup = p
            p.showAtLocation(anchor, Gravity.NO_GRAVITY, px.toInt(), py.toInt())
        } else {
            if (lp.isShowing) lp.update(px.toInt(), py.toInt(), -1, -1)
            else lp.showAtLocation(anchor, Gravity.NO_GRAVITY, px.toInt(), py.toInt())
            host?.invalidate()
        }
    }

    fun hide() {
        popup?.dismiss()
    }

    private fun loupeW(): Int = min(300f * density, scrW - 24f * density).toInt()

    private fun loupeH(): Int = (175f * density).toInt()

    /** Хост-вью лупы: рисуется в [drawContent]. */
    private inner class HostView(ctx: Context) : View(ctx) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawContent(canvas, width.toFloat(), height.toFloat())
        }
    }

    /** Ближайшая к t точка ряда — для подписи пульса в шапке лупы. */
    private fun nearestPoint(pts: List<Pair<Long, Int>>, t: Long): Pair<Long, Int>? {
        var best: Pair<Long, Int>? = null
        var bd = Long.MAX_VALUE
        for (p in pts) {
            val d = abs(p.first - t)
            if (d < bd) {
                bd = d
                best = p
            }
            if (p.first > t + 120_000L) break
        }
        return best
    }

    /** Точка касания в моменте: цвет, вид активности и подпись пульса. */
    private fun loupeMeta(tC: Long): Triple<Int, String, String> {
        val p = nearestPoint(points, tC)
            ?: return Triple(0xFF5C6370.toInt(), "Нет данных", "")
        val seg = timeline.firstOrNull { tC >= it.startMs && tC < it.startMs + it.durationMs }
        return if (seg != null) {
            Triple(seg.type.color, "${seg.type.icon} ${seg.type.label}", "${p.second} уд/мин")
        } else {
            Triple(0xFF5C6370.toInt(), "Нет активности", "${p.second} уд/мин")
        }
    }

    /** Калории непрерывного периода активности вокруг точки касания. */
    private fun loupeKcal(tC: Long): String {
        if (segKcalPerMin.isEmpty()) return ""
        val idx = timeline.indexOfFirst { tC >= it.startMs && tC < it.startMs + it.durationMs }
        if (idx < 0) return ""
        val (ms, kcal) = WellnessAnalyzer.activityPeriod(timeline, idx, segKcalPerMin)
        return WellnessAnalyzer.loupeKcalText(ms, kcal)
    }

    /** Отрисовка содержимого лупы: 10 минут вокруг точки касания. */
    private fun drawContent(canvas: Canvas, w: Float, h: Float) {
        val span = t1 - t0
        val win = min(LOUPE_WIN_MS, span)
        var a = tC - win / 2
        var b = tC + win / 2
        if (a < t0) {
            a = t0
            b = a + win
        }
        if (b > t1) {
            b = t1
            a = max(t0, b - win)
        }

        // Бокс: скруглённый фон + рамка
        val rect = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, bgPaint)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, borderPaint)

        // Шапка: вид активности + строка калорий непрерывного периода
        // + строка «пульс · точное время»
        val pad = 6f * density
        val titleH = 22f * density
        val kcalTxt = loupeKcal(tC)
        val kcalH = if (kcalTxt.isNotEmpty()) 14f * density else 0f
        val headH = 16f * density
        val meta = loupeMeta(tC)
        titlePaint.color = meta.first
        canvas.drawText(meta.second, w / 2f, pad + titleH - 5f * density, titlePaint)
        if (kcalTxt.isNotEmpty()) {
            canvas.drawText(kcalTxt, w / 2f, pad + titleH + kcalH - 4f * density, kcalPaint)
        }
        val cy = pad + titleH + kcalH + headH / 2f
        dotPaint.color = meta.first
        canvas.drawCircle(pad + 5f * density, cy, 3.5f * density, dotPaint)
        canvas.drawText(meta.third, pad + 11f * density, cy + 3.5f * density, headPaint)
        canvas.drawText(secFmt.format(Date(tC)), w - pad, cy + 3.5f * density, timePaint)

        // Геометрия мини-графика
        val chartTop = pad + titleH + kcalH + headH
        val axisH = 12f * density
        val stripH = 9f * density
        val chartBot = h - pad - axisH
        val stripY = chartBot - stripH - 2f * density
        val chartH = stripY - chartTop
        val innerW = w - 2f * pad
        val xFor = { t: Long -> pad + (t - a).toFloat() / (b - a) * innerW }

        // Точки окна — сырые (без прореживания), с запасом соседей
        val pts = points.filter { it.first >= a - 180_000L && it.first <= b + 180_000L }
        var lo = Int.MAX_VALUE
        var hi = 0
        for (p in pts) {
            if (p.second < lo) lo = p.second
            if (p.second > hi) hi = p.second
        }
        if (lo == Int.MAX_VALUE) lo = 60
        val yMin = (lo - 8).coerceAtLeast(30).toFloat()
        val yMax = maxOf(max(hi, 0).toFloat() + 8f, yMin + 24f)
        val yFor = { bpm: Int ->
            chartTop + (yMax - bpm.coerceIn(yMin.toInt(), yMax.toInt())) / (yMax - yMin) * chartH
        }

        // Кривая пульса
        val path = Path()
        var started = false
        for (p in pts) {
            val x = xFor(p.first)
            val y = yFor(p.second)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
        if (started) canvas.drawPath(path, linePaint)

        // Полоса видов активности — как в основной диаграмме
        for (s in timeline) {
            if (s.startMs + s.durationMs < a || s.startMs > b) continue
            val x1 = max(xFor(s.startMs), pad)
            val x2 = min(max(xFor(s.startMs + s.durationMs), x1 + 1f), w - pad)
            stripPaint.color = s.type.color
            canvas.drawRect(x1, stripY, x2, stripY + stripH, stripPaint)
        }

        // Центр-линия — точка касания
        val cx = xFor(tC.coerceIn(a, b))
        canvas.drawLine(cx, chartTop, cx, stripY + stripH, centerPaint)

        // Ось и тики: каждую минуту (окно 10 мин — каждые 2, чтобы не слипались)
        val axisY = stripY + stripH + 2f * density
        canvas.drawLine(pad, axisY, w - pad, axisY, gridPaint)
        val tickStep = if (win > 300_000L) 120_000L else 60_000L
        var t = ceilDiv(a, tickStep) * tickStep
        while (t <= b) {
            val x = xFor(t)
            canvas.drawLine(x, axisY, x, axisY + 3f * density, gridPaint)
            val lx = x.coerceIn(pad + 14f * density, w - pad - 14f * density)
            canvas.drawText(timeFmt.format(Date(t)), lx, h - 2f * density, tickPaint)
            t += tickStep
        }
    }

    private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1) / b

    companion object {
        /** Окно лупы: 10 минут (как у луп диаграмм). */
        private const val LOUPE_WIN_MS = 600_000L
    }
}
