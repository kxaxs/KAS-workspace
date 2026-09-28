package com.kas.pulse.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.kas.pulse.data.prefs.UserPreferences

/**
 * Автозапуск мониторинга после перезагрузки телефона (2.14.4, D2):
 * поднимает BootWatchdogService, который ждёт прошлый датчик до 30 минут
 * и передаёт соединение MonitorService — запись возобновляется без
 * открытия приложения. Тихо пропускает, если мониторинг выключен,
 * адрес датчика не сохранён или нет Bluetooth-разрешения.
 *
 * BOOT_COMPLETED — легальное исключение для запуска foreground-сервиса
 * из фона (Android 12+).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = UserPreferences(context)
        if (!prefs.isMonitoringEnabled()) return
        val address = prefs.loadLastDeviceAddress() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        BootWatchdogService.start(context, address)
    }
}
