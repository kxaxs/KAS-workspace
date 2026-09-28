package com.kas.pulse.ui.main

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
import com.kas.pulse.data.model.HeartRateSample
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutTypes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Лупа диаграммы тренировки (живой экран и детали): касание и протяжка
 * открывают всплывающее окно (PopupWindow над пальцем) с 10-минутным
 * увеличением участка под пальцем — полосы зон, кривая пульса,
 * центр-линия и точное время ЧЧ:ММ:СС в шапке. Порт лупы тренировочных
 * диаграмм из preview.html; построение зеркально ActStripLoupe.
 */
class WorkoutChartLoupe(context: Context) {

    private val density = context.resources.displayMetrics.density
    private val scrW = context.resources.displayMetrics.widthPixels
    private val secFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private var popup: PopupWindow? = null
    private var host: HostView? = null

    // Данные последнего показа
    private var profile: UserProfile? = null
    private var samples: List<HeartRateSample> = emptyList()
    private var startMs = 0L
    private var t1 = 0L        // конец оси (время, не длительность)
    private var tC = 0L        // точка касания

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bandPaint = Paint()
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

    private val zoneColors = intArrayOf(
        0xFF29B6F6.toInt(), 0xFF4CE685.toInt(), 0xFFFFD54F.toInt(),
        0xFFFF8A3D.toInt(), 0xFFFF4538.toInt()
    )

    /** Показать/обновить лупу: anchor — диаграмма, x/y — касание. */
    fun show(
        anchor: View,
        x: Float,
        y: Float,
        profile: UserProfile?,
        startMs: Long,
        samples: List<HeartRateSample>,
        axisEndMs: Long
    ) {
        this.profile = profile
        this.samples = samples
        this.startMs = startMs
        this.t1 = axisEndMs
        if (profile == null || startMs == 0L || samples.size < 2 || t1 <= startMs) {
            hide()
            return
        }
        val fx = (x / max(anchor.width, 1)).coerceIn(0f, 1f)
        tC = startMs + (fx * (t1 - startMs)).toLong()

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
    private fun nearestPoint(t: Long): HeartRateSample? {
        var best: HeartRateSample? = null
        var bd = Long.MAX_VALUE
        for (s in samples) {
            val d = abs(s.timestampMs - t)
            if (d < bd) {
                bd = d
                best = s
            }
            if (s.timestampMs > t + 120_000L) break
        }
        return best
    }

    /** Зона в точке касания: индекс 0..4. */
    private fun zoneOf(bpm: Int): Int {
        var z = 0
        while (z < 4 && bpm >= WorkoutTypes.zoneRange(profile, z).last) z++
        return z
    }

    /** Отрисовка содержимого лупы: 10 минут вокруг точки касания. */
    private fun drawContent(canvas: Canvas, w: Float, h: Float) {
        val span = t1 - startMs
        val win = min(LOUPE_WIN_MS, span)
        var a = tC - win / 2
        var b = tC + win / 2
        if (a < startMs) {
            a = startMs
            b = a + win
        }
        if (b > t1) {
            b = t1
            a = max(startMs, b - win)
        }

        // Бокс: скруглённый фон + рамка
        val rect = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, bgPaint)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, borderPaint)

        // Шапка: зона с диапазоном + строка «пульс · точное время»
        val p = nearestPoint(tC)
        val pad = 6f * density
        val titleH = 22f * density
        val headH = 16f * density
        val zone = p?.bpm?.let { zoneOf(it) } ?: -1
        val zoneR = if (zone >= 0) WorkoutTypes.zoneRange(profile, zone) else null
        if (p != null && zoneR != null) {
            titlePaint.color = zoneColors[zone]
            canvas.drawText(
                "ЗОНА ${zone + 1} · ${zoneR.first}–${zoneR.last}",
                w / 2f, pad + titleH - 5f * density, titlePaint
            )
        } else {
            titlePaint.color = 0xFF5C6370.toInt()
            canvas.drawText("Нет данных", w / 2f, pad + titleH - 5f * density, titlePaint)
        }
        val cy = pad + titleH + headH / 2f
        dotPaint.color = if (zone >= 0) zoneColors[zone] else 0xFF5C6370.toInt()
        canvas.drawCircle(pad + 5f * density, cy, 3.5f * density, dotPaint)
        if (p != null) canvas.drawText("${p.bpm} уд/мин", pad + 11f * density, cy + 3.5f * density, headPaint)
        canvas.drawText(secFmt.format(Date(tC)), w - pad, cy + 3.5f * density, timePaint)

        // Геометрия мини-графика
        val chartTop = pad + titleH + headH
        val axisH = 12f * density
        val chartBot = h - pad - axisH
        val innerW = w - 2f * pad
        val xFor = { t: Long -> pad + (t - a).toFloat() / (b - a) * innerW }

        // Точки окна — с запасом соседей для непрерывности линии
        val pts = samples.filter { it.timestampMs >= a - 180_000L && it.timestampMs <= b + 180_000L }
        var lo = Int.MAX_VALUE
        var hi = 0
        for (s in pts) {
            if (s.bpm < lo) lo = s.bpm
            if (s.bpm > hi) hi = s.bpm
        }
        if (lo == Int.MAX_VALUE) lo = 100
        val yMin = (lo - 8).coerceAtLeast(30).toFloat()
        val yMax = maxOf(max(hi, 0).toFloat() + 8f, yMin + 24f)
        val chartH = chartBot - chartTop
        val yFor = { bpm: Int ->
            chartTop + (yMax - bpm.coerceIn(yMin.toInt(), yMax.toInt())) / (yMax - yMin) * chartH
        }

        // Полосы зон (как на основной диаграмме)
        for (i in 0..4) {
            val r = WorkoutTypes.zoneRange(profile, i)
            val zlo = max(r.first, yMin.toInt())
            val zhi = min(r.last, yMax.toInt())
            val top = yFor(zhi)
            val bottom = yFor(zlo)
            if (bottom > top) {
                bandPaint.color = (zoneColors[i] and 0x00FFFFFF) or (0x55 shl 24)
                canvas.drawRect(pad, top, w - pad, bottom, bandPaint)
            }
        }

        // Кривая пульса
        val path = Path()
        var started = false
        for (s in pts) {
            val x = xFor(s.timestampMs)
            val y = yFor(s.bpm)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
        if (started) canvas.drawPath(path, linePaint)

        // Центр-линия — точка касания
        val cx = xFor(tC.coerceIn(a, b))
        canvas.drawLine(cx, chartTop, cx, chartBot, centerPaint)

        // Ось и тики: минуты от старта (окно 10 мин — каждые 2, чтобы не слипались)
        val axisY = chartBot + 2f * density
        canvas.drawLine(pad, axisY, w - pad, axisY, gridPaint)
        val tickStep = if (win > 300_000L) 120_000L else 60_000L
        var t = ceilDiv(a, tickStep) * tickStep
        while (t <= b) {
            val x = xFor(t)
            canvas.drawLine(x, axisY, x, axisY + 3f * density, gridPaint)
            val lx = x.coerceIn(pad + 14f * density, w - pad - 14f * density)
            canvas.drawText(formatElapsed(t - startMs), lx, h - 2f * density, tickPaint)
            t += tickStep
        }
    }

    /** Минуты от старта тренировки: м:сс / ч:мм:сс. */
    private fun formatElapsed(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = totalSec % 3600 / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1) / b

    companion object {
        /** Окно лупы: 10 минут (как у луп мониторинга). */
        private const val LOUPE_WIN_MS = 600_000L
    }
}
