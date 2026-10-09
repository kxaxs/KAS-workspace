package ru.kas.opredelitel

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.lang.ref.WeakReference

/**
 * Прозрачная полноэкранная карточка поверх экрана входящего звонка
 * (и поверх экрана блокировки). Окно не перехватывает касания —
 * кнопки ответа/сброса звонка работают как обычно.
 *
 * Запускается двумя путями:
 *  - fullScreenIntent уведомления (система сама поднимает её, даже с блокировки);
 *  - напрямую из приёмника PHONE_STATE (разрешено при выданном «поверх других окон»).
 */
class IncomingCardActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Поверх заблокированного экрана карточка возможна только прижатой к верху:
        // полноэкранное окно отключало кнопки ответа/сброса.
        val km = getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (km.isKeyguardLocked) {
            EventLog.log(this, "карточка: экран заблокирован — карточка сверху, кнопки внизу свободны")
        }
        supportActionBar?.hide()
        @Suppress("DEPRECATION")
        window.addFlags(
            // Без NOT_FOCUSABLE и NOT_TOUCHABLE: на этом устройстве ColorOS морозит
            // ввод, пока поверх лежит «безфокусное» окно приложения. Фокусируемое
            // окно ведёт себя как обычное: касания вне его рамки уходят экрану ниже,
            // кнопка «Назад» просто закрывает карточку.
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        )
        setContentView(R.layout.overlay_call)
        // Позиция одна на звонке, тесте и блокировке: низ экрана исключён
        // (там кнопки ответа/сброса), остальное — как сохранено пользователем.
        val lockedNow = km.isKeyguardLocked
        val mode = CardPos.callMode(this)
        // Окно строго по размеру карточки: полноширокое окно (даже прозрачное)
        // заставляло систему блокировать касания ко всему экрану под ним.
        val d = resources.displayMetrics
        val card = findViewById<View>(R.id.ov_card)
        val root = card.parent as View
        root.layoutParams = root.layoutParams.apply {
            width = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        }
        val cardWidth = d.widthPixels - 2 * dp(16)
        (card.layoutParams as android.view.ViewGroup.MarginLayoutParams).apply {
            setMargins(0, 0, 0, 0)
            width = cardWidth
        }.also { card.layoutParams = it }
        val wp = window.attributes
        wp.width = cardWidth
        wp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        // горизонталь задаём явно: reliance на CENTER_HORIZONTAL давал смещение вправо
        wp.x = (d.widthPixels - cardWidth) / 2
        wp.gravity = when (mode) {
            CardPos.CENTER -> Gravity.CENTER_VERTICAL or Gravity.START
            CardPos.BOTTOM -> Gravity.BOTTOM or Gravity.START
            else -> Gravity.TOP or Gravity.START
        }
        wp.y = when (mode) {
            CardPos.CENTER -> 0
            CardPos.BOTTOM -> dp(24)
            CardPos.CUSTOM -> (CardPos.frac(this) * d.heightPixels).toInt()
            else -> dp(48)
        }
        window.attributes = wp
        CardLook.apply(this, card)
        fill()
        isVisible = true
        CallOverlay.hide(this) // карточка и оверлей одновременно не нужны
        // самопроверка размера окна: если окно не плавающее, а полноэкранное,
        // журнал покажет размеры экрана вместо размеров карточки
        card.post {
            val loc = IntArray(2)
            card.getLocationOnScreen(loc)
            EventLog.log(
                this,
                "карточка: окно ${window.decorView.width}x${window.decorView.height}, " +
                    "карточка ${card.width}x${card.height}, " +
                    "экран ${d.widthPixels}x${d.heightPixels}, " +
                    "позиция x=${loc[0]}, y=${loc[1]}"
            )
        }
        EventLog.log(
            this,
            "карточка: показана на экране v${AppInfo.version(this)} (непрозрачность " +
                "${(CardPos.alpha(this) * 100).toInt()}%)"
        )
        current = WeakReference(this)
        // тест-карточка живёт 6 с, чтобы «проверить показ» не держала окно долго;
        // карточка звонка — 20 с
        val timeout = if (intent.getBooleanExtra(EXTRA_TEST, false)) 6_000L else CARD_TIMEOUT_MS
        window.decorView.postDelayed({ finish() }, timeout)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fill()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun fill() {
        findViewById<TextView>(R.id.ov_title).text = cardTitle
        findViewById<TextView>(R.id.ov_number).text = cardNumber
        val kind = findViewById<TextView>(R.id.ov_kind)
        if (cardKind.isNotEmpty()) {
            kind.text = cardKind
            kind.visibility = View.VISIBLE
        } else {
            kind.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        if (current?.get() === this) {
            current = null
            isVisible = false
        }
        super.onDestroy()
    }

    companion object {
        private const val CARD_TIMEOUT_MS = 20_000L
        const val EXTRA_TEST = "test"
        var cardTitle: String = ""
        var cardNumber: String = ""
        var cardKind: String = ""
        var isVisible: Boolean = false
            private set
        private var current: WeakReference<IncomingCardActivity>? = null

        fun dismiss() {
            try {
                current?.get()?.finish()
            } catch (e: Exception) {
                // уже закрыта
            }
        }

        /** Живое обновление текстов (онлайн-уточнение оператора во время звонка). */
        fun update(title: String, number: String, kind: String) {
            cardTitle = title
            cardNumber = number
            cardKind = kind
            current?.get()?.let { a -> a.runOnUiThread { a.fill() } }
        }
    }
}
