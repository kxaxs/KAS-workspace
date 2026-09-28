package com.kas.pulse.ui.main

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.kas.pulse.data.model.HeartRateSample
import com.kas.pulse.data.model.UserProfile
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Диаграмма пульса на экране тренировки: цветные полосы зон, линии границ,
 * тонкая белая кривая пульса и временная шкала внизу.
 *
 * Показывает всю тренировку целиком (сжимается со временем); зума нет —
 * детали смотрим лупой: касание и протяжка открывают всплывающее окно
 * с 10-минутным увеличением участка под пальцем.
 */
class HeartRateChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var profile: UserProfile? = null
    private var startMs: Long = 0L
    private var endMs: Long = 0L          // 0 — живая тренировка (ось до текущего момента)
    private var samples: List<HeartRateSample> = emptyList()

    // Лупа: касание и протяжка — 10-минутное увеличение под пальцем
    // (WorkoutChartLoupe, как лупы мониторинга). Включается экраном
    // тренировки и диалогом деталей; мини-диаграммы карточек — без лупы.
    private var loupeEnabled = false
    private val loupe by lazy { WorkoutChartLoupe(context) }

    /** Курсор лупы (2.14.2): доля ширины точки касания — вертикальная линия
     *  на самой диаграмме (цвет и толщина — как у центр-линии окна лупы):
     *  проще найти просматриваемый участок. null — пальца на диаграмме нет. */
    private var cursorK: Float? = null

    // Распределение по зонам: подписи «% · время» справа на полосах
    // (заполняет диалог деталей тренировки)
    private var zoneShares: DoubleArray? = null
    private var zoneTotalMs = 0L

    private val density = resources.displayMetrics.density

    /**
     * Замер высоты (2.14.5): строгий spec — занять целиком (карточка
     * растянута остатком высоты экрана); свободный spec — minHeight,
     * чтобы wrap-карточка не раздувалась на первом проходе замера и
     * остаток высоты доставался ей через layout_weight.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.EXACTLY) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } else {
            val h = View.MeasureSpec.makeMeasureSpec(
                suggestedMinimumHeight, View.MeasureSpec.EXACTLY
            )
            super.onMeasure(widthMeasureSpec, h)
        }
    }

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF29D9FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        // Кривая пульса — тонкая (в 3 раза тоньше прежней)
        strokeWidth = 2f * density / 3f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
    }
    private val bandPaint = Paint()
    /** Лёгкая подсветка под кривой — почти исходный цвет полос. */
    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26FFFFFF.toInt()   // 15% белого
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2D2D4A.toInt()
        strokeWidth = 1.5f * density
    }
    private val bpmLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF78909C.toInt()
        textSize = 10f * density
    }
    private val timeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF78909C.toInt()
        textSize = 9f * density
        textAlign = Paint.Align.CENTER
    }

    /** Подписи «% · время» на полосах зон — мелкие, поверх заливки. */
    private val zoneLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEBFFFFFF.toInt()      // 92% белый — читаемо поверх полос
        textSize = 9.5f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Статичный режим (карточки истории): без подписей и оси, касания
     *  не перехватываются — строка карточки остаётся кликабельной. */
    private var staticMode = false

    fun setStaticChart(static: Boolean) {
        staticMode = static
    }

    /** Яркий режим (фулскрин-детали тренировок): насыщенные цвета зон,
     *  плотнее полосы и подсветка, толще линия — контрастнее обычного. */
    private var vividMode = false

    fun setVivid(vivid: Boolean) {
        vividMode = vivid
        linePaint.strokeWidth = if (vivid) 2f * density else 2f * density / 3f
    }

    /** Лупа (касание + протяжка): экран тренировки и диалог деталей. */
    fun setLoupeEnabled(enabled: Boolean) {
        loupeEnabled = enabled
    }

    /** Подписи «% · время» на полосах зон: доли [shares] и полная
     *  длительность [totalMs] (диалог деталей тренировки). */
    fun setZoneShares(shares: DoubleArray?, totalMs: Long) {
        zoneShares = shares
        zoneTotalMs = totalMs
        invalidate()
    }

    private val zoneColorsNormal = intArrayOf(
        0xFF42A5F5.toInt(), 0xFF66BB6A.toInt(), 0xFFFFCA28.toInt(),
        0xFFFF7043.toInt(), 0xFFE53935.toInt()
    )
    private val zoneColorsVivid = intArrayOf(
        0xFF29B6F6.toInt(), 0xFF4CE685.toInt(), 0xFFFFD54F.toInt(),
        0xFFFF8A3D.toInt(), 0xFFFF4538.toInt()
    )

    fun update(profile: UserProfile?, startMs: Long, samples: List<HeartRateSample>, endMs: Long = 0L) {
        this.profile = profile
        this.startMs = startMs
        this.endMs = endMs
        this.samples = samples
        invalidate()
    }

    fun clear() {
        startMs = 0L
        endMs = 0L
        samples = emptyList()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!loupeEnabled) return false   // мини-диаграммы карточек не интерактивны
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Нет данных для лупы (тренировка не запущена / первые
                // секунды старта) — касание не забираем: свайп-навигация
                // страниц остаётся рабочей (2.14.7)
                if (!canLoupe()) return false
                // Лупа: касание и протяжка обрабатываются здесь
                parent.requestDisallowInterceptTouchEvent(true)
                setCursor(event.x)
                showLoupe(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                setCursor(event.x)
                showLoupe(event.x, event.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent.requestDisallowInterceptTouchEvent(false)
                loupe.hide()
                cursorK = null
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
            else -> return false
        }
        return true
    }

    /** Есть данные для лупы: профиль, старт оси и хотя бы два замера. */
    private fun canLoupe(): Boolean = profile != null && startMs != 0L && samples.size >= 2

    /** Курсор: доля ширины точки касания (в x пересчитывается при отрисовке —
     *  линия не смещается при изменении размеров диаграммы). */
    private fun setCursor(x: Float) {
        val w = width.toFloat()
        if (w <= 0f) return
        cursorK = (x / w).coerceIn(0f, 1f)
        invalidate()
    }

    /** Лупа над пальцем: 10 минут вокруг точки касания. */
    private fun showLoupe(x: Float, y: Float) {
        if (!canLoupe()) return
        loupe.show(this, x, y, profile!!, startMs, samples, startMs + elapsedMs())
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // ── Окно времени ────────────────────────────────────────────────────────────
    // endMs > 0 — сохранённая тренировка: ось от начала до конца замеров.
    // endMs = 0 — живая тренировка: ось растёт со временем.
    private fun elapsedMs(): Long = when {
        startMs == 0L -> AXIS_MIN_MS
        endMs > 0L -> max(endMs - startMs, AXIS_MIN_MS)
        else -> max(System.currentTimeMillis() - startMs, AXIS_MIN_MS)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val prof = profile ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val axisH = if (staticMode) 0f else 15f * density
        val chartH = h - axisH

        val maxHr = 220 - prof.age
        // Границы зон: 50/60/70/80/90% от ЧССmax (округление — как в zoneShares
        // и зоне-строках, чтобы подписи совпадали с классификацией)
        val bounds = IntArray(5) { (maxHr * (50 + 10 * it) + 50) / 100 }

        // Диапазон по вертикали: зоны + фактические замеры; пики выше ЧССmax
        // тоже вписываются — верх шкалы расширяется с запасом над максимумом
        var sampleMin = Int.MAX_VALUE
        var sampleMax = 0
        for (s in samples) if (s.bpm in 30..250) {
            sampleMin = min(sampleMin, s.bpm)
            sampleMax = max(sampleMax, s.bpm)
        }
        val yMax = max(maxHr, sampleMax + 6).toFloat()
        val yMin = (min(sampleMin, bounds[0]) - 8).coerceAtLeast(30).toFloat()

        // Яркие полосы зон (красная — до ЧССmax: выше только кривая пиков)
        val zoneColors = if (vividMode) zoneColorsVivid else zoneColorsNormal
        val bandAlpha = if (vividMode) 0x99 else 0x66
        for (i in 0..4) {
            val zoneLo = max(bounds[i], yMin.toInt())
            val zoneHi = if (i == 4) maxHr else bounds[i + 1]
            val top = yFor(zoneHi.toFloat(), yMin, yMax, chartH)
            val bottom = yFor(zoneLo.toFloat(), yMin, yMax, chartH)
            if (bottom > top) {
                bandPaint.color = (zoneColors[i] and 0x00FFFFFF) or (bandAlpha shl 24)
                canvas.drawRect(0f, top, w, bottom, bandPaint)
            }
        }

        // Кривая пульса всей тренировки (путь + контур под ней): зума нет,
        // детали смотрим лупой
        val vSpan = elapsedMs()
        val path = Path()
        val area = Path()
        var started = false
        var firstX = 0f
        var lastX = 0f
        var lastY = 0f
        if (startMs != 0L && samples.isNotEmpty()) {
            for (s in samples) {
                if (s.bpm !in 30..250) continue
                val x = (s.timestampMs - startMs).toFloat() / vSpan * w
                val y = yFor(s.bpm.toFloat(), yMin, yMax, chartH)
                if (!started) {
                    path.moveTo(x, y)
                    area.moveTo(x, y)
                    started = true
                    firstX = x
                } else {
                    path.lineTo(x, y)
                    area.lineTo(x, y)
                }
                lastX = x
                lastY = y
            }
        }

        // Пространство под кривой: белая пелена поверх ярких цветов полос
        // (в vivid-режиме плотнее)
        if (started) {
            areaPaint.color = if (vividMode) 0x33FFFFFF else 0x26FFFFFF
            area.lineTo(lastX, chartH)
            area.lineTo(firstX, chartH)
            area.close()
            canvas.drawPath(area, areaPaint)
        }

        // Линии границ с подписями ЧСС (после пелены — подписи остаются читаемыми;
        // в статичной мини-диаграмме карточек не рисуются)
        if (!staticMode) {
            for (i in 1..4) {
                val y = yFor(bounds[i].toFloat(), yMin, yMax, chartH)
                canvas.drawLine(0f, y, w, y, gridPaint)
                canvas.drawText(bounds[i].toString(), 6f * density, y - 4f * density, bpmLabelPaint)
            }
            // Нижняя граница голубой зоны (ЗОНА 1): значение внутри голубой полосы
            canvas.drawText(
                bounds[0].toString(),
                6f * density,
                yFor(bounds[0].toFloat(), yMin, yMax, chartH) - 4f * density,
                bpmLabelPaint
            )

            // Ось времени внизу
            canvas.drawLine(0f, chartH, w, chartH, gridPaint)
            val step = niceStep(vSpan)
            var t = 0L
            while (t <= vSpan) {
                val x = t.toFloat() / vSpan * w
                canvas.drawLine(x, chartH, x, chartH + 3f * density, gridPaint)
                canvas.drawText(formatTime(t), x, h - 2f * density, timeLabelPaint)
                t += step
            }
        }

        // Кривая пульса (в vivid-режиме толще и контрастнее) + маркер
        if (started) {
            canvas.drawPath(path, linePaint)
            canvas.drawCircle(
                lastX, lastY,
                if (vividMode) 2.5f * density else 1.5f * density, pointPaint
            )
        }

        // Справа на полосах зон — время и доля тренировки (распределение
        // нагрузки прямо на диаграмме; заполняет диалог деталей)
        val zs = zoneShares
        if (zs != null && zs.size == 5) {
            zoneLabelPaint.textAlign = Paint.Align.RIGHT
            for (i in 0..4) {
                val zoneLo = max(bounds[i], yMin.toInt())
                val zoneHi = if (i == 4) maxHr else bounds[i + 1]
                val top = yFor(zoneHi.toFloat(), yMin, yMax, chartH)
                val bottom = yFor(zoneLo.toFloat(), yMin, yMax, chartH)
                if (bottom - top < 10f * density) continue
                val txt = (zs[i] * 100).roundToInt().toString() + "% · " +
                    fmtZoneMs((zs[i] * zoneTotalMs).toLong())
                canvas.drawText(
                    txt, w - 6f * density, (top + bottom) / 2f + 3.5f * density, zoneLabelPaint
                )
            }
        }

        // Курсор лупы (2.14.2): дубль вертикальной линии на самой диаграмме —
        // видно, какой участок открыт в окне увеличения
        val ck = cursorK
        if (ck != null) {
            val x = ck * w
            canvas.drawLine(x, 0f, x, chartH, cursorPaint)
        }
    }

    private fun yFor(bpm: Float, yMin: Float, yMax: Float, h: Float): Float {
        val clamped = bpm.coerceIn(yMin, yMax)
        return (yMax - clamped) / (yMax - yMin) * h
    }

    /** Шаг шкалы времени: 4–6 подписей на окно. */
    private fun niceStep(spanMs: Long): Long {
        val approx = spanMs / 5
        val steps = longArrayOf(
            1_000, 2_000, 5_000, 10_000, 15_000, 30_000, 60_000,
            120_000, 300_000, 600_000, 900_000, 1_800_000, 3_600_000
        )
        return steps.firstOrNull { it >= approx } ?: 3_600_000
    }

    private fun formatTime(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = totalSec % 3600 / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** Время в зоне компактно: 45 с / 12 мин / 1ч 05м. */
    private fun fmtZoneMs(ms: Long): String {
        val totalSec = ms / 1000
        return when {
            totalSec < 60 -> "${totalSec} с"
            totalSec < 3600 -> "${totalSec / 60} мин"
            else -> String.format(Locale.ROOT, "%dч %02dм", totalSec / 3600, totalSec % 3600 / 60)
        }
    }

    companion object {
        private const val AXIS_MIN_MS = 60_000L     // минимальная ось в авто-режиме
    }
}
