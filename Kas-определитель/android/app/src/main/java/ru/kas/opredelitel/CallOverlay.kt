package ru.kas.opredelitel

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Окно TYPE_APPLICATION_OVERLAY поверх экрана звонка — запасной канал показа,
 * используется когда полноэкранную карточку не удалось поднять из фона.
 * Не перехватывает касания.
 */
object CallOverlay {
    private const val TIMEOUT_MS = 20_000L

    /** ColorOS композитит каждую оверлей-поверхность с альфой около 0.5, поэтому
     *  один слой выглядит полупрозрачным. Стопка из LAYERS одинаковых поверхностей
     *  даёт эффективную непрозрачность 1-(1-0.5*a)^LAYERS — при a=1 это ≈98,4%. */
    private const val LAYERS = 6
    private val handler = Handler(Looper.getMainLooper())
    private val views = mutableListOf<View>()
    private var wm: WindowManager? = null
    private var dotView: View? = null
    private var wmDot: WindowManager? = null

    /** Альфа слоя больше не нужна: прозрачности нет. */

    /**
     * Невидимое окно-точка 1×1: даёт приложению «видимое окно», из-за отсутствия
     * которого OEM (realme) не пускает Activity из фона, но ничего не отрисовывает.
     */
    fun showDot(context: Context) {
        val app = context.applicationContext
        if (!allowed(app)) return
        handler.post {
            if (dotView != null) return@post
            try {
                val w = app.getSystemService(WindowManager::class.java) ?: return@post
                val v = View(app)
                val p = WindowManager.LayoutParams(
                    1, 1,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                )
                p.gravity = Gravity.TOP or Gravity.START
                w.addView(v, p)
                dotView = v
                wmDot = w
                EventLog.log(app, "оверлей: окно-точка добавлено")
            } catch (e: Exception) {
                EventLog.log(app, "оверлей: окно-точка не добавилось ${e.message}")
            }
        }
    }

    private fun hideDot() {
        try {
            dotView?.let { wmDot?.removeView(it) }
        } catch (e: Exception) {
            // уже снято
        }
        dotView = null
        wmDot = null
    }

    fun allowed(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun show(
        context: Context,
        title: String,
        number: String,
        kind: String,
        force: Boolean = false,
        forCall: Boolean = false,
        locked: Boolean = false,
        timeoutMs: Long = TIMEOUT_MS
    ) {
        val app = context.applicationContext
        if (!allowed(app)) {
            EventLog.log(app, "оверлей: разрешение не выдано")
            return
        }
        if (!force && IncomingCardActivity.isVisible) return // карточка уже на экране
        handler.removeCallbacksAndMessages(null)
        handler.post {
            try {
                hideNow()
                val w = app.getSystemService(WindowManager::class.java) ?: return@post
                // Material-виджеты требуют Material-тему: у контекста приложения её может
                // не быть, поэтому инфлейтим через ContextThemeWrapper с темой приложения
                val themed = android.view.ContextThemeWrapper(app, R.style.Theme_Opredelitel)
                // Окно строго по размеру карточки: система отбрасывает касания к экрану
                // под прямоугольником окна, поэтому рамка не должна быть шире карточки.
                val d = app.resources.displayMetrics
                val cardWidth = d.widthPixels - 2 * cardMarginPx(app)
                // Lock-флаги: без них на блокировке окно прячется под keyguard.
                // Вводу они не мешают: окно NOT_TOUCHABLE.
                @Suppress("DEPRECATION")
                val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                val perLayer = 1.0f // прозрачности нет: каждый слой плотный
                for (i in 0 until LAYERS) {
                    val v = LayoutInflater.from(themed).inflate(R.layout.overlay_call, null)
                    v.findViewById<TextView>(R.id.ov_title).text = title
                    v.findViewById<TextView>(R.id.ov_number).text = number
                    val kindView = v.findViewById<TextView>(R.id.ov_kind)
                    if (kind.isNotEmpty()) {
                        kindView.text = kind
                        kindView.visibility = View.VISIBLE
                    } else {
                        kindView.visibility = View.GONE
                    }
                    v.findViewById<View>(R.id.ov_card).alpha = perLayer
                    // каждому слою — свой экземпляр параметров окна
                    val p = WindowManager.LayoutParams(
                        cardWidth,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        flags,
                        PixelFormat.TRANSLUCENT
                    )
                    p.alpha = 1.0f
                    p.windowAnimations = 0
                    CardPos.applyToOverlayParams(app, p, forCall)
                    w.addView(v, p)
                    views += v
                }
                wm = w
                hideDot() // карточка заменила точку
                EventLog.log(
                    app,
                    "оверлей: показан v${AppInfo.version(app)} " +
                        "(непрозрачность 100%, " +
                        "слоёв $LAYERS, " +
                        (if (locked) "экран заблокирован" else "экран активен") + ", " +
                        "окно ${cardWidth}x)"
                )
                handler.postDelayed({ hideNow() }, timeoutMs)
            } catch (e: Exception) {
                EventLog.log(app, "оверлей: ошибка ${e.message}")
            }
        }
    }

    private fun cardMarginPx(context: Context): Int = dpPx(context, 16)

    private fun dpPx(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density).toInt()

    fun hide(context: Context) {
        handler.post { hideNow() }
    }

    /** Обновить заголовок уже показанного оверлея (онлайн-уточнение оператора). */
    fun updateTitle(context: Context, title: String) {
        handler.post {
            views.forEach { it.findViewById<TextView>(R.id.ov_title)?.text = title }
        }
    }

    /** Живое изменение прозрачности убрано: карточка всегда плотная. */

    /**
     * Режим настройки позиции: карточка показывается и перетаскивается пальцем,
     * при отпускании позиция сохраняется (доля высоты экрана).
     */
    fun showSetup(context: Context) {
        val app = context.applicationContext
        if (!allowed(app)) {
            EventLog.log(app, "оверлей: разрешение не выдано")
            return
        }
        handler.removeCallbacksAndMessages(null)
        handler.post {
            try {
                hideNow()
                val w = app.getSystemService(WindowManager::class.java) ?: return@post
                val themed = android.view.ContextThemeWrapper(app, R.style.Theme_Opredelitel)
                val v = LayoutInflater.from(themed).inflate(R.layout.overlay_call, null)
                v.findViewById<TextView>(R.id.ov_title).text = "Перетащите карточку"
                v.findViewById<TextView>(R.id.ov_number).text =
                    "Позиция сохранится автоматически"
                v.findViewById<TextView>(R.id.ov_kind).visibility = View.GONE
                // карточка всегда плотная: альфу слоя не трогаем
                val d = app.resources.displayMetrics
                val cardWidth = d.widthPixels - 2 * cardMarginPx(app)
                val params = WindowManager.LayoutParams(
                    cardWidth,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                )
                CardPos.applyToOverlayParams(app, params)

                val card = v.findViewById<View>(R.id.ov_card)
                card.setOnTouchListener(object : View.OnTouchListener {
                    private var startRawY = 0f
                    private var startY = 0
                    private var dragging = false

                    override fun onTouch(vv: View, e: android.view.MotionEvent): Boolean {
                        when (e.action) {
                            android.view.MotionEvent.ACTION_DOWN -> {
                                val loc = IntArray(2)
                                card.getLocationOnScreen(loc)
                                startRawY = e.rawY
                                startY = loc[1]
                                dragging = true
                                params.gravity = Gravity.TOP or Gravity.START
                                params.y = startY
                                w.updateViewLayout(v, params)
                                return true
                            }
                            android.view.MotionEvent.ACTION_MOVE -> {
                                if (!dragging) return false
                                params.y = startY + (e.rawY - startRawY).toInt()
                                w.updateViewLayout(v, params)
                                return true
                            }
                            android.view.MotionEvent.ACTION_UP -> {
                                if (!dragging) return false
                                dragging = false
                                val h = app.resources.displayMetrics.heightPixels
                                val f = (params.y.toFloat() / h).coerceIn(0f, 0.85f)
                                CardPos.set(app, CardPos.CUSTOM, f)
                                EventLog.log(app, "позиция сохранена: ${(f * 100).toInt()}% высоты экрана")
                                return true
                            }
                        }
                        return false
                    }
                })

                w.addView(v, params)
                wm = w
                views += v
                EventLog.log(app, "оверлей: режим настройки позиции")
                handler.postDelayed({ hideNow() }, 30_000)
            } catch (e: Exception) {
                EventLog.log(app, "оверлей: ошибка настройки ${e.message}")
            }
        }
    }

    private fun reassert(w: WindowManager, v: View, p: WindowManager.LayoutParams) {
        try {
            p.alpha = 1.0f
            w.updateViewLayout(v, p)
        } catch (e: Exception) {
            // окно уже снято
        }
    }

    private fun hideNow() {
        views.forEach { v ->
            try {
                wm?.removeView(v)
            } catch (e: Exception) {
                // уже снят
            }
        }
        views.clear()
        wm = null
        hideDot()
    }
}
