package com.kas.pulse.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kas.pulse.R
import com.kas.pulse.ble.HeartRateHub
import com.kas.pulse.ui.main.MainActivity

/**
 * Загрузочный сторож (2.14.4, D2): после перезагрузки телефона держит
 * процесс и ждёт появления прошлого датчика — GATT-регистрация с
 * autoConnect=true завершит соединение сама, как только нагрудник оживёт
 * (надели / включили / вернулся в зону). Успех — стартует MonitorService
 * (запись дня продолжается), сторож умирает. Датчик не появился за
 * [WATCHDOG_WINDOW_MS] — тихий уход: autoConnect-регистрация снимается,
 * мониторинг ждёт открытия приложения. Ожидание стоит ~1–2 % батареи
 * (пассивное сканирование силами стека Bluetooth, без wakelock).
 *
 * Поднимается только из BootReceiver (BOOT_COMPLETED — легальная причина
 * foreground-сервиса). Если соединение перехватывает приложение (открыли,
 * подключили вручную), сторож получает ACTION_TAKEOVER или видит чужой
 * onHubConnecting и отступает, не трогая хаб.
 */
class BootWatchdogService : Service(), HeartRateHub.Listener {

    private val handler = Handler(Looper.getMainLooper())
    private var device: BluetoothDevice? = null
    private var deadlineRunnable: Runnable? = null
    private var awaitRunnable: Runnable? = null
    /** Соединение принадлежит не сторожу (успех / перехват приложением) —
     *  хаб при уходе не трогаем. */
    private var keepConnection = false
    /** Ждём собственную autoConnect-регистрацию (детект перехвата: чужой
     *  onHubConnecting снимает флаг). */
    private var armedByWatchdog = false
    /** true только на время собственного вызова Hub.connect — его синхронный
     *  onHubConnecting не считается перехватом. */
    private var connectingSelf = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        HeartRateHub.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TAKEOVER) {
            keepConnection = true   // хаб теперь у приложения
            stopSelf()
            return START_NOT_STICKY
        }
        if (HeartRateHub.state == HeartRateHub.State.CONNECTED) {
            // Датчик уже подключён — просто передаём эстафету мониторингу
            finishSuccess()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else 0
            )
        } catch (_: Exception) {
            // старт из фона заблокирован — мониторинг подождёт открытия приложения
            stopSelf()
            return START_NOT_STICKY
        }
        val address = intent?.getStringExtra(EXTRA_ADDRESS)
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (address == null || adapter == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        device = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            null    // битый сохранённый MAC — ждать нечего
        }
        if (device == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (deadlineRunnable == null) {
            val r = Runnable {
                deadlineRunnable = null
                stopSelf()   // окно вышло → onDestroy снимет ожидание
            }
            deadlineRunnable = r
            handler.postDelayed(r, WATCHDOG_WINDOW_MS)
        }
        scheduleAwait(0L)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        deadlineRunnable = null
        awaitRunnable = null
        HeartRateHub.removeListener(this)
        // Окно вышло, подключения нет: снимаем собственную autoConnect-
        // регистрацию, чтобы не оставлять висящую GATT-заявку
        if (!keepConnection && armedByWatchdog &&
            HeartRateHub.state != HeartRateHub.State.CONNECTED
        ) {
            HeartRateHub.release()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ── Ожидание датчика ───────────────────────────────────────────────────────

    private fun scheduleAwait(delayMs: Long) {
        if (awaitRunnable != null) return
        val r = Runnable {
            awaitRunnable = null
            awaitConnect()
        }
        awaitRunnable = r
        handler.postDelayed(r, delayMs)
    }

    @Suppress("MissingPermission")
    private fun awaitConnect() {
        val dev = device ?: return
        if (deadlineRunnable == null) return    // окно закрыто
        when (HeartRateHub.state) {
            HeartRateHub.State.CONNECTED -> { finishSuccess(); return }
            // уже идёт подключение (перехватили приложением) — ждём исход
            HeartRateHub.State.CONNECTING -> return
            else -> Unit
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            // Bluetooth ещё поднимается после перезагрузки — повтор
            scheduleAwait(RETRY_MS)
            return
        }
        connectingSelf = true
        HeartRateHub.connect(this, dev, autoConnect = true)
        connectingSelf = false
        armedByWatchdog = true
    }

    // ── HeartRateHub.Listener ─────────────────────────────────────────────────
    // Свой connect зовёт onHubConnecting синхронно на главном потоке;
    // чужие колбеки приходят с Binder-потока.

    override fun onHubConnecting() {
        if (connectingSelf) return
        // Соединение перевыставило приложение — отступаем, хаб не трогаем
        armedByWatchdog = false
        keepConnection = true
    }

    override fun onHubConnected(deviceName: String) {
        handler.post { finishSuccess() }
    }

    override fun onHubDisconnected() {
        // autoConnect-соединение отвалилось (сбой GATT): окно ещё живо — повтор
        handler.post {
            if (deadlineRunnable != null) {
                armedByWatchdog = false
                scheduleAwait(RETRY_MS)
            }
        }
    }

    private fun finishSuccess() {
        keepConnection = true
        MonitorService.ensureStarted(this)
        stopSelf()
    }

    // ── Уведомление ───────────────────────────────────────────────────────────

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle("KAS Pulse · ожидание датчика")
            .setContentText("Восстановление мониторинга после перезагрузки")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID, "Мониторинг", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Постоянная запись пульса: сон, пульс покоя, HRV, готовность"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "kas_monitor"   // общий канал с MonitorService
        private const val NOTIF_ID = 202               // 201 — MonitorService, 1 — тренировка
        private const val ACTION_TAKEOVER = "com.kas.pulse.action.WATCHDOG_TAKEOVER"
        private const val EXTRA_ADDRESS = "address"
        private const val WATCHDOG_WINDOW_MS = 30 * 60_000L   // окно ожидания датчика
        private const val RETRY_MS = 15_000L                  // повтор при недоступном Bluetooth

        /** Старт из BootReceiver: ждать датчик по MAC-адресу. */
        fun start(context: Context, address: String) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, BootWatchdogService::class.java)
                        .putExtra(EXTRA_ADDRESS, address)
                )
            } catch (_: Exception) {
                // старт из фона заблокирован — мониторинг подождёт открытия приложения
            }
        }

        /** Приложение перехватывает соединение: сторож отступает, не трогая хаб. */
        fun stop(context: Context) {
            try {
                context.startService(
                    Intent(context, BootWatchdogService::class.java)
                        .setAction(ACTION_TAKEOVER)
                )
            } catch (_: Exception) {
                // сторож не запущен или старт из фона запрещён — перехватывать нечего
            }
        }
    }
}
