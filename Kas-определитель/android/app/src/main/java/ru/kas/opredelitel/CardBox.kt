package ru.kas.opredelitel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.LinearLayout

/**
 * Контейнер карточки звонка. Непрозрачный фон рисуется вручную в onDraw
 * сплошной заливкой (тот же проход отрисовки, что и у текста детей),
 * а не через background-drawable: на части OEM (realme) фон-drawable
 * в оверлей-окне рисуется полупрозрачным даже при непрозрачном цвете,
 * тогда как содержимое view — нормально.
 */
class CardBox @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF252B36.toInt()
    }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF39404E.toInt()
        strokeWidth = context.resources.displayMetrics.density
    }
    private val rect = RectF()
    private var radius = 0f

    init {
        setWillNotDraw(false)
        radius = 18f * context.resources.displayMetrics.density
    }

    override fun onDraw(canvas: Canvas) {
        val half = border.strokeWidth / 2f
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, fill)
        rect.set(half, half, width - half, height - half)
        canvas.drawRoundRect(rect, radius, radius, border)
    }
}
