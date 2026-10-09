package ru.kas.opredelitel

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Позиция карточки звонка на экране: пресеты «верх / центр / низ»
 * или произвольная (доля высоты экрана, задаётся перетаскиванием).
 */
object CardPos {
    const val TOP = "top"
    const val CENTER = "center"
    const val BOTTOM = "bottom"
    const val CUSTOM = "custom"

    private const val PREF = "card_pos"
    private const val KEY_MODE = "mode"
    private const val KEY_FRAC = "frac"
    private const val KEY_ALPHA = "alpha_v2" // v2: сброс сохранённой прозрачности на 100%

    fun mode(context: Context): String =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_MODE, TOP) ?: TOP

    fun frac(context: Context): Float =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getFloat(KEY_FRAC, 0.06f)

    fun set(context: Context, mode: String, frac: Float) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, mode).putFloat(KEY_FRAC, frac).apply()
    }

    /** Непрозрачность карточки: 0.4..1.0 */
    fun alpha(context: Context): Float =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getFloat(KEY_ALPHA, 1.0f)

    fun setAlpha(context: Context, value: Float) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_ALPHA, value.coerceIn(0.4f, 1.0f)).apply()
    }

    fun applyAlpha(context: Context, card: View) {
        card.alpha = alpha(context)
    }

    private fun dp(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density).toInt()

    /** Позиция во время звонка и на блокировке: исключаем только низ экрана —
     *  там кнопки ответа/сброса; система отбрасывает касания под прямоугольником
     *  окна, поэтому карточка не должна его накрывать. Верх и центр безопасны. */
    fun callMode(context: Context): String = when (mode(context)) {
        BOTTOM -> CENTER
        CUSTOM -> if (frac(context) > 0.8f) CENTER else CUSTOM
        else -> mode(context)
    }

    /** Позиционирование оверлей-окна через параметры WindowManager.
     *  Окно имеет ширину карточки, поэтому горизонталь всегда центруется. */
    fun applyToOverlayParams(context: Context, p: WindowManager.LayoutParams, forCall: Boolean = false) {
        val d = context.resources.displayMetrics
        p.x = 0
        val m = if (forCall) callMode(context) else mode(context)
        when (m) {
            CENTER -> {
                p.gravity = Gravity.CENTER
                p.y = 0
            }
            BOTTOM -> {
                p.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                p.y = dp(context, 24)
            }
            CUSTOM -> {
                p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                p.y = (frac(context) * d.heightPixels).toInt()
            }
            else -> {
                p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                p.y = dp(context, 48)
            }
        }
    }

    /** Позиционирование корневого view карточки в прозрачной Activity. */
    fun applyToRootView(context: Context, root: View) {
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val d = context.resources.displayMetrics
        when (mode(context)) {
            CENTER -> {
                lp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                lp.topMargin = 0
                lp.bottomMargin = 0
            }
            BOTTOM -> {
                lp.gravity = Gravity.BOTTOM or Gravity.START
                lp.topMargin = 0
                lp.bottomMargin = dp(context, 24)
            }
            CUSTOM -> {
                lp.gravity = Gravity.TOP or Gravity.START
                lp.topMargin = (frac(context) * d.heightPixels).toInt()
                lp.bottomMargin = 0
            }
            else -> {
                lp.gravity = Gravity.TOP or Gravity.START
                lp.topMargin = dp(context, 48)
                lp.bottomMargin = 0
            }
        }
        root.layoutParams = lp
    }
}
