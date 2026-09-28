package com.kas.pulse.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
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
import com.kas.pulse.ble.MotionChannel
import com.kas.pulse.ble.MotionSourceManager
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.ui.main.MainActivity

/**
 * Постоянный мониторинг пульса: foreground-сервис держит процесс живым, пока
 * датчик подключён и мониторинг включён в настройках. Данные пишет HeartRateHub
 * в MonitorStore (пульс, RMSSD); сервис показывает тихое уведомление с текущим
 * пульсом (обновление не чаще раза в 10 с) и раз в 5 минут сбрасывает запись
 * на диск. Запускается/останавливается автоматически: старт при подключении
 * датчика, стоп при отключении.
 *
 * Канал движения — каскад источников (MotionSourceManager): нагрудник
 * с RSCS (0x1814) — приоритет, телефон — фолбэк. Режим 24/7 — экономия
 * батареи: телефон читает движение пакетными событиями шагомера, уровень
 * и каденс пишутся в день записи тикером каждые 10 с (сглаженный фон,
 * ряд допускает 5–15 с). Сервис сам сенсоры не слушает — только тикер.
 */
class MonitorService : Service(), HeartRateHub.Listener {

    private val handler = Handler(Looper.getMainLooper())
    private var lastNotifMs = 0L
    private var flushRunnable: Runnable? = null
    private var motionRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        HeartRateHub.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // После перезапуска процесса (START_STICKY) соединения уже нет —
        // сервис не может сам переподключиться, не остаёмся висеть
        if (HeartRateHub.state != HeartRateHub.State.CONNECTED) {
            stopSelf()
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
            // Android 12+: старт foreground-сервиса из фона запрещён (датчик
            // мог подключиться, пока приложение свёрнуто) — не падаем;
            // повторит MainActivity.onResume (2.14.4)
            stopSelf()
            return START_NOT_STICKY
        }
        startFlushTicker()
        // Фон 24/7: каскад включает источник движения телефона (нагрудник
        // уже мог занять приоритет 1 при подключении). Тикер пишет уровень
        // и каденс в день записи раз в 10 с.
        if (UserPreferences(this).isMotionEnabled()) {
            MotionSourceManager.startDeviceMotion(this)
            startMotionTicker()
        } else {
            MotionChannel.clear()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        HeartRateHub.removeListener(this)
        stopFlushTicker()
        stopMotionTicker()
        MotionSourceManager.stopDeviceMotion()
        MonitorStore.get(this).flush()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ── HeartRateHub.Listener ─────────────────────────────────────────────────

    override fun onHubHeartRate(bpm: Int) {
        val now = System.currentTimeMillis()
        if (now - lastNotifMs < NOTIF_UPDATE_MS) return
        lastNotifMs = now
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification())
    }

    override fun onHubDisconnected() {
        stopSelf()
    }

    // ── Тикер канала движения (10 с, главный поток) ───────────────────────────

    /**
     * BACKGROUND-тикер: уровень и каденс активного источника каскада —
     * в день записи и MotionChannel (гейт качества RR). Источник
     * недоступен — канал чистится, классификатор переходит на пульс.
     */
    private fun startMotionTicker() {
        if (motionRunnable != null) return
        motionRunnable = object : Runnable {
            override fun run() {
                MotionSourceManager.sampleIntoStore(this@MonitorService)
                handler.postDelayed(this, MOTION_STORE_MS)
            }
        }
        handler.post(motionRunnable!!)
    }

    private fun stopMotionTicker() {
        motionRunnable?.let { handler.removeCallbacks(it) }
        motionRunnable = null
    }

    // ── Уведомление ───────────────────────────────────────────────────────────

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val bpm = HeartRateHub.lastBpm
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle("KAS Pulse · мониторинг")
            .setContentText(
                if (bpm > 0) "❤ $bpm уд/мин · запись пульса идёт"
                else "ожидание данных датчика"
            )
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

    // ── Периодический сброс записи на диск ────────────────────────────────────

    private fun startFlushTicker() {
        if (flushRunnable != null) return
        flushRunnable = object : Runnable {
            override fun run() {
                MonitorStore.get(this@MonitorService).flush()
                handler.postDelayed(this, FLUSH_INTERVAL_MS)
            }
        }
        handler.postDelayed(flushRunnable!!, FLUSH_INTERVAL_MS)
    }

    private fun stopFlushTicker() {
        flushRunnable?.let { handler.removeCallbacks(it) }
        flushRunnable = null
    }

    companion object {
        private const val CHANNEL_ID = "kas_monitor"
        private const val NOTIF_ID = 201          // не конфликтует с тренировкой (1)
        private const val NOTIF_UPDATE_MS = 10_000L
        private const val FLUSH_INTERVAL_MS = 5 * 60_000L
        private const val MOTION_STORE_MS = 10_000L   // запись движения/каденса — 10 с

        /** Запуск, если мониторинг включён и датчик подключён. */
        fun ensureStarted(context: Context) {
            val prefs = UserPreferences(context)
            if (!prefs.isMonitoringEnabled()) return
            if (HeartRateHub.state != HeartRateHub.State.CONNECTED) return
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, MonitorService::class.java)
                )
            } catch (_: Exception) {
                // фоновый старт заблокирован системой (Android 12+) —
                // повтор при открытии приложения (MainActivity.onResume)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }
    }
}
