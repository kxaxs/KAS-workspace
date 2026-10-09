package ru.kas.opredelitel

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Баннер-уведомление с оператором и регионом — только для заблокированного экрана:
 * наше окно поверх keyguard отключает кнопки ответа/сброса, поэтому там информацию
 * несёт баннер. На активном экране уведомление не показывается вовсе — там окно.
 */
object Notifier {
    private const val CH_CALL = "incoming_calls"
    private const val ID_CALL = 1001

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CH_CALL,
            "Входящие звонки",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Определение оператора и региона при входящем звонке"
            enableVibration(false)
            enableLights(false)
        }
        nm.createNotificationChannel(ch)
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun showCall(context: Context, number: String, result: LookupResult?) {        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (!km.isKeyguardLocked) {
            EventLog.log(context, "уведомление: экран активен — не показываем (достаточно окна)")
            return
        }
        if (!canPost(context)) {
            EventLog.log(context, "уведомление: нет разрешения POST_NOTIFICATIONS")
            return
        }
        val title = result?.title ?: "Неизвестный номер"
        val kind = result?.kindLabel ?: ""
        val text = if (kind.isNotEmpty()) "$number · $kind" else number

        val notif = NotificationCompat.Builder(context, CH_CALL)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setTimeoutAfter(20_000)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_CALL, notif)
            EventLog.log(context, "уведомление: отправлено (экран заблокирован)")
        } catch (e: SecurityException) {
            EventLog.log(context, "уведомление: нет разрешения")
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_CALL)
    }
}
