package com.kas.pulse.ui.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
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
 * Диаграммы окна мониторинга — ночная (пульс во сне с фазами и
 * пробуждениями) и суточная (зоны пульса и полоса видов активности).
 * Порт JS-версии из preview.html.
 *
 * Ночная: фон области сна, пунктир порога сна с подписью, белая кривая
 * пульса, полоса фаз внизу (глубокая/лёгкая/быстрая/пробуждение) и
 * янтарные вертикальные маркеры пробуждений.
 *
 * Суточная: яркие полосы зон пульса, кривая и полоса видов активности
 * за день внизу.
 *
 * Ось времени тянется на всю ширину вью; шаг подписей подбирается
 * пропорционально ширине (~56dp на подпись, не меньше трёх).
 *
 * Лупа: касание и протяжка по диаграмме открывают всплывающее окно
 * (PopupWindow над пальцем) с 10-минутным увеличением участка под
 * пальцем — сырые точки без прореживания, полоса фаз/активности,
 * центр-линия и точное время ЧЧ:ММ:СС в шапке. Окно следует за
 * пальцем: смещение касания параллельно сдвигает увеличение.
 */
class MonChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Kind { NIGHT, DAY }

    private var kind = Kind.NIGHT
    private var nightPoints: List<Pair<Long, Int>> = emptyList()
    private var sleep: WellnessAnalyzer.Sleep? = null
    private var threshold = 0
    private var dayPoints: List<Pair<Long, Int>> = emptyList()
    private var timeline: List<WellnessAnalyzer.ActivitySeg> = emptyList()
    private var segKcalPerMin: List<Double> = emptyList()
    private var maxHr = 190

    // Окно просмотра (для лупы) и положение пальца
    private var viewT0 = 0L
    private var viewT1 = 0L
    private var loupeX = -1f        // x касания внутри вью; < 0 — лупа скрыта
    private var loupeY = 0f

    private val density = resources.displayMetrics.density

    init { isClickable = true }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bandPaint = Paint()
    private val stripPaint = Paint()
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xA6FFB300.toInt()      // янтарный маркер пробуждения, 65%
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val thresholdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xBFFFCA28.toInt()      // пунктир порога сна, 75%
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2D2D4A.toInt()
        strokeWidth = 1f * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0BEC5.toInt()
        textSize = 9f * density
    }
    private val thrLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFCA28.toInt()
        textSize = 11f * density
        textAlign = Paint.Align.RIGHT
    }
    private val timeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0BEC5.toInt()
        textSize = 10.5f * density
        textAlign = Paint.Align.CENTER
    }
    private val markerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    // ── Краски лупы ──────────────────────────────────────────────────────
    private val loupeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF12121F.toInt()
    }
    private val loupeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2D2D4A.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val loupeCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF29D9FF.toInt()      // центр-линия — точка касания
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val loupeTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val loupeHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0B0CC.toInt()      // строка «пульс · время» под заголовком
        textSize = 10.5f * density
    }
    private val loupeKcalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB74D.toInt()      // строка «ккал/мин · ккал за период»
        textSize = 10.5f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val loupeTimePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF29D9FF.toInt()
        textSize = 11f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.RIGHT
    }
    private val loupeDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loupeTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0BEC5.toInt()
        textSize = 8.5f * density
        textAlign = Paint.Align.CENTER
    }

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val secFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val zoneColorsVivid = intArrayOf(
        0xFF29B6F6.toInt(), 0xFF4CE685.toInt(), 0xFFFFD54F.toInt(),
        0xFFFF8A3D.toInt(), 0xFFFF4538.toInt()
    )

    // ── Лупа: PopupWindow с собственным отрисовщиком ────────────────────
    private var loupePopup: PopupWindow? = null
    private var loupeHost: LoupeHostView? = null

    /** Хост-вью лупы: рисуется колбэком вью диаграммы. */
    private inner class LoupeHostView(ctx: Context) : View(ctx) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            this@MonChartView.drawLoupeContent(canvas, width.toFloat(), height.toFloat())
        }
    }

    /** Ночная диаграмма: точки сна, порог и итог сна. */
    fun setNight(sleep: WellnessAnalyzer.Sleep, threshold: Int, points: List<Pair<Long, Int>>) {
        kind = Kind.NIGHT
        this.sleep = sleep
        this.threshold = threshold
        this.nightPoints = points
        viewT0 = 0L
        viewT1 = 0L
        hideLoupe()
        invalidate()
    }

    /** Суточная диаграмма: точки дня, таймлайн активностей, ЧССmax и
     *  ккал/мин по отрезкам (для строки калорий в лупе). */
    fun setDay(
        points: List<Pair<Long, Int>>,
        timeline: List<WellnessAnalyzer.ActivitySeg>,
        maxHr: Int,
        segKcalPerMin: List<Double> = emptyList()
    ) {
        kind = Kind.DAY
        this.dayPoints = points
        this.timeline = timeline
        this.maxHr = maxHr
        this.segKcalPerMin = segKcalPerMin
        viewT0 = 0L
        viewT1 = 0L
        hideLoupe()
        invalidate()
    }

    // ── Прореживание длинных рядов (сохраняем последнюю точку) ────────────
    private fun thinOut(points: List<Pair<Long, Int>>): List<Pair<Long, Int>> {
        if (points.size <= 1500) return points
        val st = ceil(points.size / 1500.0).toInt()
        val out = points.filterIndexed { i, _ -> i % st == 0 }.toMutableList()
        if (out.isNotEmpty() && out.last() != points.last()) out.add(points.last())
        return out
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        if (kind == Kind.NIGHT) drawNight(canvas) else drawDay(canvas)
    }

    // ── Ночная диаграмма ──────────────────────────────────────────────────
    private fun drawNight(canvas: Canvas) {
        val sl = sleep ?: return
        val pts = thinOut(nightPoints)
        if (pts.size < 2) return

        val w = width.toFloat()
        val h = height.toFloat()
        // шкала сна: просторнее — выше полоса фаз и ось, крупнее подписи
        val axisH = 16f * density
        val stripH = 14f * density
        val stripY = h - axisH - stripH - 6f * density
        val chartH = stripY - 3f * density

        val t0 = sl.startMs - 45 * 60_000L
        val t1 = sl.endMs + 45 * 60_000L
        viewT0 = t0
        viewT1 = t1
        val span = (t1 - t0).coerceAtLeast(1L)
        val xFor = { t: Long -> (t - t0).toFloat() / span * w }

        var dMin = Int.MAX_VALUE
        var dMax = 0
        for (p in pts) {
            if (p.second < dMin) dMin = p.second
            if (p.second > dMax) dMax = p.second
        }
        if (dMin == Int.MAX_VALUE) dMin = threshold
        val yMin = (min(dMin, threshold - 10) - 4).coerceAtLeast(30).toFloat()
        val yMax = (max(dMax, threshold + 4) + 4).coerceAtMost(220).toFloat()
        val yFor = { bpm: Int ->
            (yMax - bpm.coerceIn(yMin.toInt(), yMax.toInt())) / (yMax - yMin) * chartH
        }

        // Фон области сна
        bandPaint.color = 0x1A3F51B5.toInt()
        canvas.drawRect(xFor(sl.startMs), 0f, xFor(sl.endMs), chartH, bandPaint)

        // Порог сна — пунктир с подписью
        val thrY = yFor(threshold)
        canvas.drawLine(0f, thrY, w, thrY, thresholdPaint)
        canvas.drawText("порог сна $threshold", w - 4f * density, thrY - 4f * density, thrLabelPaint)

        // Кривая пульса
        val path = Path()
        var started = false
        var lastX = 0f
        var lastY = 0f
        for (p in pts) {
            val x = xFor(p.first)
            val y = yFor(p.second)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }
        if (started) {
            canvas.drawPath(path, linePaint)
            canvas.drawCircle(lastX, lastY, 2.5f * density, markerDotPaint)
        }

        // Полоса фаз внизу + маркеры пробуждений (отрезок выше порога ≥ 1 мин
        // или разрыв записи ≥ 2 мин — янтарная вертикальная линия)
        val markers = mutableListOf<Long>()
        var runStart = -1L
        var runEnd = 0L
        fun flushRun() {
            if (runStart >= 0 && runEnd - runStart >= 60_000L) markers.add(runStart)
            runStart = -1
        }
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            val raw = b.first - a.first
            val phase = if (raw >= 120_000L) WellnessAnalyzer.SleepPhase.WAKE
            else WellnessAnalyzer.phaseOf(a.second, threshold)
            if (phase == WellnessAnalyzer.SleepPhase.WAKE) {
                if (runStart < 0L) runStart = a.first
                runEnd = b.first
            } else flushRun()
            val x1 = xFor(a.first)
            val x2 = max(xFor(b.first), x1 + 1f)
            stripPaint.color = phase.color
            canvas.drawRect(x1, stripY, x2, stripY + stripH, stripPaint)
        }
        flushRun()
        for (t in markers) {
            val x = xFor(t)
            canvas.drawLine(x, 0f, x, stripY, markerPaint)
        }

        // Ось времени внизу — на всю ширину, шаг подбирается под ширину
        drawTimeAxis(canvas, w, h, stripY + stripH + 4f * density, t0, t1)

        // Курсор лупы (2.14.2): дубль вертикальной линии на самой диаграмме —
        // поверх кривой и полосы фаз (loupeX — x пальца внутри вью)
        if (loupeX >= 0f) {
            canvas.drawLine(loupeX, 0f, loupeX, stripY + stripH, loupeCenterPaint)
        }
    }

    // ── Суточная диаграмма ────────────────────────────────────────────────
    private fun drawDay(canvas: Canvas) {
        val pts = thinOut(dayPoints)
        if (pts.size < 2) return

        val w = width.toFloat()
        val h = height.toFloat()
        val axisH = 16f * density
        val stripH = 12f * density
        val stripY = h - axisH - stripH - 6f * density
        val chartH = stripY - 3f * density

        val t0 = pts.first().first
        val t1 = max(pts.last().first, t0 + 60_000L)
        viewT0 = t0
        viewT1 = t1
        val span = (t1 - t0).coerceAtLeast(1L)
        val xFor = { t: Long -> (t - t0).toFloat() / span * w }

        // Границы зон: 50/60/70/80/90% от ЧССmax
        val bounds = IntArray(5) { (maxHr * (0.5f + 0.1f * it)).toInt() }

        var sMin = Int.MAX_VALUE
        var sMax = 0
        for (p in pts) if (p.second in 30..250) {
            sMin = min(sMin, p.second)
            sMax = max(sMax, p.second)
        }
        if (sMin == Int.MAX_VALUE) sMin = bounds[0]
        val yMin = (min(sMin, bounds[0]) - 8).coerceAtLeast(30).toFloat()
        // пики выше ЧССmax тоже вписываются: верх шкалы — с запасом над максимумом
        val yMax = max(maxHr, sMax + 6).toFloat()
        val yFor = { bpm: Int ->
            (yMax - bpm.coerceIn(yMin.toInt(), yMax.toInt())) / (yMax - yMin) * chartH
        }

        // Яркие полосы зон (красная — до ЧССmax: выше только кривая пиков)
        for (i in 0..4) {
            val zoneLo = max(bounds[i], yMin.toInt())
            val zoneHi = if (i == 4) maxHr else bounds[i + 1]
            val top = yFor(zoneHi)
            val bottom = yFor(zoneLo)
            if (bottom > top) {
                bandPaint.color = (zoneColorsVivid[i] and 0x00FFFFFF) or 0x55000000
                canvas.drawRect(0f, top, w, bottom, bandPaint)
            }
        }

        // Подписи границ зон
        labelPaint.textAlign = Paint.Align.LEFT
        for (i in 0..4) {
            canvas.drawText(
                bounds[i].toString(), 3f * density, yFor(bounds[i]) - 3f * density, labelPaint
            )
        }

        // Кривая пульса
        val path = Path()
        var started = false
        var lastX = 0f
        var lastY = 0f
        for (p in pts) {
            if (p.second !in 30..250) continue
            val x = xFor(p.first)
            val y = yFor(p.second)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }
        if (started) {
            canvas.drawPath(path, linePaint)
            canvas.drawCircle(lastX, lastY, 2.5f * density, markerDotPaint)
        }

        // Полоса видов активности внизу
        for (s in timeline) {
            val x1 = xFor(s.startMs)
            val x2 = max(xFor(s.startMs + s.durationMs), x1 + 1f)
            stripPaint.color = s.type.color
            canvas.drawRect(x1, stripY, x2, stripY + stripH, stripPaint)
        }

        // Ось времени внизу — на всю ширину, шаг подбирается под ширину
        drawTimeAxis(canvas, w, h, stripY + stripH + 4f * density, t0, t1)

        // Курсор лупы (2.14.2): дубль вертикальной линии на самой диаграмме —
        // поверх кривой и полосы видов (loupeX — x пальца внутри вью)
        if (loupeX >= 0f) {
            canvas.drawLine(loupeX, 0f, loupeX, stripY + stripH, loupeCenterPaint)
        }
    }

    // ── Ось времени: подписи ЧЧ:ММ по всей ширине ─────────────────────────
    private fun drawTimeAxis(canvas: Canvas, w: Float, h: Float, axisY: Float, t0: Long, t1: Long) {
        val span = (t1 - t0).coerceAtLeast(1L)
        canvas.drawLine(0f, axisY, w, axisY, gridPaint)
        val step = axisStep(span, w)
        var t = ceilDiv(t0, step) * step
        while (t <= t1) {
            val x = (t - t0).toFloat() / span * w
            canvas.drawLine(x, axisY, x, axisY + 4f * density, gridPaint)
            // крайние подписи прижимаем внутрь, чтобы не обрезались
            val lx = x.coerceIn(18f * density, w - 18f * density)
            canvas.drawText(timeFmt.format(Date(t)), lx, h - 2f * density, timeLabelPaint)
            t += step
        }
    }

    private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1) / b

    /**
     * Адаптивный шаг оси: минимальный шаг из ряда, при котором подписи
     * (~56dp на штуку) помещаются на всю ширину; минимум три подписи.
     */
    private fun axisStep(spanMs: Long, wPx: Float): Long {
        val maxLabels = max(3, (wPx / (56f * density)).toInt())
        val steps = longArrayOf(
            60_000, 120_000, 300_000, 600_000, 900_000, 1_800_000,
            3_600_000, 7_200_000, 10_800_000, 21_600_000, 43_200_000
        )
        for (s in steps) if (spanMs / s <= maxLabels) return s
        return 86_400_000
    }

    // ── Лупа: касание → 10-минутное увеличенное окно под пальцем ─────────

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (viewT1 <= viewT0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                loupeX = event.x.coerceIn(0f, width.toFloat())
                loupeY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
                showOrUpdateLoupe()
                invalidate()      // курсор лупы на самой диаграмме (2.14.2)
                return true
            }
            MotionEvent.ACTION_UP -> {
                hideLoupe()
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                hideLoupe()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        loupePopup?.dismiss()
        super.onDetachedFromWindow()
    }

    private fun loupeW(): Int {
        val scrW = resources.displayMetrics.widthPixels
        return min(300f * density, scrW - 24f * density).toInt()
    }

    private fun loupeH(): Int = (175f * density).toInt()

    /** Экранная позиция бокса: по центру над пальцем (~1 см запаса);
     *  не влезает сверху — под пальцем, тоже с запасом от пальца. */
    private fun loupeScreenPos(): IntArray {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val boxW = loupeW()
        val boxH = loupeH()
        val scrW = resources.displayMetrics.widthPixels
        val scrH = resources.displayMetrics.heightPixels
        var x = loc[0] + loupeX - boxW / 2f
        x = x.coerceIn(8f, (scrW - boxW - 8).toFloat())
        var y = loc[1] + loupeY - boxH - 89f * density
        if (y < 16f) y = loc[1] + loupeY + 72f * density
        y = y.coerceAtMost((scrH - boxH - 8).toFloat())
        return intArrayOf(x.toInt(), y.toInt())
    }

    private fun showOrUpdateLoupe() {
        val pos = loupeScreenPos()
        val lp = loupePopup
        if (lp == null) {
            val host = LoupeHostView(context)
            loupeHost = host
            val p = PopupWindow(host, loupeW(), loupeH(), false).apply {
                isTouchable = false
                isFocusable = false
                isOutsideTouchable = false
            }
            loupePopup = p
            p.showAtLocation(this, Gravity.NO_GRAVITY, pos[0], pos[1])
        } else {
            if (lp.isShowing) lp.update(pos[0], pos[1], -1, -1)
            else lp.showAtLocation(this, Gravity.NO_GRAVITY, pos[0], pos[1])
            loupeHost?.invalidate()
        }
    }

    private fun hideLoupe() {
        loupePopup?.dismiss()
        loupeX = -1f
        invalidate()              // курсор лупы убирается с диаграммы (2.14.2)
    }

    /** Ближайшая к t точка ряда — для подписи фазы/пульса в шапке лупы. */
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

    /** Точка касания в моменте: цвет, заголовок (фаза сна / вид активности) и подпись пульса. */
    private fun loupeMeta(tC: Long): Triple<Int, String, String> {
        val raw = if (kind == Kind.NIGHT) nightPoints else dayPoints
        val p = nearestPoint(raw, tC)
            ?: return Triple(0xFF5C6370.toInt(), "Нет данных", "")
        if (kind == Kind.NIGHT) {
            val ph = WellnessAnalyzer.phaseOf(p.second, threshold)
            return Triple(ph.color, ph.label, "${p.second} уд/мин")
        }
        // день: вид активности в точке касания (по полосе активностей)
        val seg = timeline.firstOrNull { tC >= it.startMs && tC < it.startMs + it.durationMs }
        return if (seg != null) {
            Triple(seg.type.color, "${seg.type.icon} ${seg.type.label}", "${p.second} уд/мин")
        } else {
            Triple(0xFF5C6370.toInt(), "Нет активности", "${p.second} уд/мин")
        }
    }

    /** Калории непрерывного периода активности вокруг точки касания (день). */
    private fun loupeKcal(tC: Long): String {
        if (kind != Kind.DAY || segKcalPerMin.isEmpty()) return ""
        val idx = timeline.indexOfFirst { tC >= it.startMs && tC < it.startMs + it.durationMs }
        if (idx < 0) return ""
        val (ms, kcal) = WellnessAnalyzer.activityPeriod(timeline, idx, segKcalPerMin)
        return WellnessAnalyzer.loupeKcalText(ms, kcal)
    }

    /** Отрисовка содержимого лупы: 10 минут вокруг точки касания. */
    private fun drawLoupeContent(canvas: Canvas, w: Float, h: Float) {
        val span = viewT1 - viewT0
        val win = min(LOUPE_WIN_MS, span)
        val tC = viewT0 + (loupeX / width * (viewT1 - viewT0)).toLong()
        var a = tC - win / 2
        var b = tC + win / 2
        if (a < viewT0) {
            a = viewT0
            b = a + win
        }
        if (b > viewT1) {
            b = viewT1
            a = max(viewT0, b - win)
        }

        // Бокс: скруглённый фон + рамка
        val rect = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, loupeBgPaint)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, loupeBorderPaint)

        // Шапка: заголовок (фаза сна / вид активности) + строка калорий
        // непрерывного периода (только день) + строка «пульс · точное время»
        val pad = 6f * density
        val titleH = 22f * density
        val kcalTxt = loupeKcal(tC)
        val kcalH = if (kcalTxt.isNotEmpty()) 14f * density else 0f
        val headH = 16f * density
        val meta = loupeMeta(tC)
        loupeTitlePaint.color = meta.first
        canvas.drawText(meta.second, w / 2f, pad + titleH - 5f * density, loupeTitlePaint)
        if (kcalTxt.isNotEmpty()) {
            canvas.drawText(kcalTxt, w / 2f, pad + titleH + kcalH - 4f * density, loupeKcalPaint)
        }
        val cy = pad + titleH + kcalH + headH / 2f
        loupeDotPaint.color = meta.first
        canvas.drawCircle(pad + 5f * density, cy, 3.5f * density, loupeDotPaint)
        canvas.drawText(meta.third, pad + 11f * density, cy + 3.5f * density, loupeHeadPaint)
        canvas.drawText(secFmt.format(Date(tC)), w - pad, cy + 3.5f * density, loupeTimePaint)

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
        val raw = if (kind == Kind.NIGHT) nightPoints else dayPoints
        val pts = raw.filter { it.first >= a - 180_000L && it.first <= b + 180_000L }

        var lo = Int.MAX_VALUE
        var hi = 0
        for (p in pts) {
            if (p.second < lo) lo = p.second
            if (p.second > hi) hi = p.second
        }
        val yMin: Float
        val yMax: Float
        if (kind == Kind.NIGHT) {
            if (lo == Int.MAX_VALUE) lo = threshold
            yMin = (min(lo, threshold - 6) - 5).coerceAtLeast(30).toFloat()
            yMax = (max(hi, threshold + 6) + 5).coerceAtMost(220).toFloat()
        } else {
            if (lo == Int.MAX_VALUE) lo = 60
            yMin = (lo - 8).coerceAtLeast(30).toFloat()
            yMax = maxOf(max(hi, 0).toFloat() + 8f, yMin + 24f)
        }
        val yFor = { bpm: Int ->
            chartTop + (yMax - bpm.coerceIn(yMin.toInt(), yMax.toInt())) / (yMax - yMin) * chartH
        }

        // Ночь: фон области сна + порог
        if (kind == Kind.NIGHT) {
            val sl = sleep
            if (sl != null) {
                val s1 = xFor(max(a, sl.startMs))
                val s2 = xFor(min(b, sl.endMs))
                if (s2 > s1) {
                    bandPaint.color = 0x1A3F51B5.toInt()
                    canvas.drawRect(s1, chartTop, s2, chartTop + chartH, bandPaint)
                }
            }
            val thrY = yFor(threshold)
            canvas.drawLine(pad, thrY, w - pad, thrY, thresholdPaint)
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

        // Полоса фаз (ночь) / видов активности (день) — как в основной диаграмме
        if (kind == Kind.NIGHT) {
            for (i in 1 until pts.size) {
                val p = pts[i - 1]
                val q = pts[i]
                val phase = if (q.first - p.first >= 120_000L) WellnessAnalyzer.SleepPhase.WAKE
                else WellnessAnalyzer.phaseOf(p.second, threshold)
                val x1 = xFor(p.first)
                val x2 = max(xFor(q.first), x1 + 1f)
                if (x2 < pad || x1 > w - pad) continue
                stripPaint.color = phase.color
                canvas.drawRect(x1, stripY, x2, stripY + stripH, stripPaint)
            }
        } else {
            for (s in timeline) {
                if (s.startMs + s.durationMs < a || s.startMs > b) continue
                val x1 = max(xFor(s.startMs), pad)
                val x2 = min(max(xFor(s.startMs + s.durationMs), x1 + 1f), w - pad)
                stripPaint.color = s.type.color
                canvas.drawRect(x1, stripY, x2, stripY + stripH, stripPaint)
            }
        }

        // Центр-линия — точка касания
        val cx = xFor(tC.coerceIn(a, b))
        canvas.drawLine(cx, chartTop, cx, stripY + stripH, loupeCenterPaint)

        // Ось и тики: каждую минуту (окно 10 мин — каждые 2, чтобы не слипались)
        val axisY = stripY + stripH + 2f * density
        canvas.drawLine(pad, axisY, w - pad, axisY, gridPaint)
        val tickStep = if (win > 300_000L) 120_000L else 60_000L
        var t = ceilDiv(a, tickStep) * tickStep
        while (t <= b) {
            val x = xFor(t)
            canvas.drawLine(x, axisY, x, axisY + 3f * density, gridPaint)
            val lx = x.coerceIn(pad + 14f * density, w - pad - 14f * density)
            canvas.drawText(timeFmt.format(Date(t)), lx, h - 2f * density, loupeTickPaint)
            t += tickStep
        }
    }

    companion object {
        /** Окно лупы: 10 минут. */
        private const val LOUPE_WIN_MS = 600_000L
    }
}
