package com.kas.pulse.ble

import android.bluetooth.BluetoothDevice
import android.content.Context
import com.kas.pulse.data.monitor.HrvCalculator
import com.kas.pulse.data.monitor.MonitorStore
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * Единый владелец BLE-соединения на всё приложение. Активность подписывается
 * слушателем и получает пульс для интерфейса и тренировки; Hub сам пишет
 * суточную запись мониторинга (пульс каждые 10 с, RMSSD по RR-интервалам
 * каждые 30 с — при сильном движении канала MotionChannel RMSSD не пишется).
 * Пока запущен MonitorService, соединение переживает закрытие активности —
 * постоянный мониторинг пульса.
 *
 * Каскад источников движения: Hub прокидывает события GATT о сервисе
 * движения (RSCS 0x1814) в MotionSourceManager — нагрудник с
 * акселерометром становится источником №1, иначе движение читает
 * телефон (шагомер/акселерометр), иначе классификация идёт по пульсу.
 *
 * Колбеки GATT приходят из Binder-потока: слушатели сами заботятся
 * о переключении на главный поток (MainActivity — runOnUiThread).
 *
 * Гейты сигнала (2.14.6): снятый датчик с влажными электродами в сумке
 * продолжает слать ЭКГ-шум как пульс — невозможные скачки (>30 уд/мин за
 * 1 с) не принимаются без подтверждения нового режима, RR вне 300–2000 мс
 * отбрасываются до HRV и слушателей.
 */
object HeartRateHub {

    enum class State { DISCONNECTED, CONNECTING, CONNECTED }

    interface Listener {
        fun onHubConnecting() {}
        fun onHubConnected(deviceName: String) {}
        fun onHubDisconnected() {}
        fun onHubHeartRate(bpm: Int) {}
        /** Живые RR-интервалы (мс) из последнего пакета датчика. */
        fun onHubRr(rrsMs: List<Double>) {}
        /** Уровень заряда датчика 0–100% (Battery Service 0x180F). */
        fun onHubBattery(level: Int) {}
        fun onHubError(message: String) {}
    }
    @Volatile
    var state: State = State.DISCONNECTED
        private set

    @Volatile
    var deviceName: String = ""
        private set

    @Volatile
    var lastBpm: Int = 0
        private set

    /** Уровень заряда датчика 0–100%; null — Battery Service не отдаётся. */
    @Volatile
    var batteryLevel: Int? = null
        private set

    private val listeners = CopyOnWriteArrayList<Listener>()
    private var manager: BleHeartRateManager? = null
    private var appContext: Context? = null

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    /**
     * Подключение к датчику: предыдущее соединение закрывается.
     * [autoConnect] = true — ожидание появления датчика (загрузочный
     * сторож): без таймаута, стек Bluetooth подключится сам.
     */
    fun connect(context: Context, device: BluetoothDevice, autoConnect: Boolean = false) {
        appContext = context.applicationContext
        manager?.close()
        manager = BleHeartRateManager(appContext!!, hubCallback)
        manager?.connect(device, autoConnect)
    }

    /** Отключение (колбек onDisconnected придёт асинхронно). */
    fun disconnect() {
        manager?.disconnect()
    }

    /**
     * Полное освобождение GATT — когда соединение больше никому не нужно
     * (мониторинг выключен и активность закрывается).
     */
    fun release() {
        manager?.close()
        manager = null
        state = State.DISCONNECTED
        lastBpm = 0
        batteryLevel = null
        resetJumpGate()
        HrvCalculator.reset()
        MotionSourceManager.detachChestStrap()
        MotionSourceManager.stopDeviceMotion()
    }

    private val hubCallback = object : BleHeartRateManager.HeartRateCallback {
        override fun onConnecting() {
            state = State.CONNECTING
            listeners.forEach { it.onHubConnecting() }
        }

        override fun onConnected(deviceName: String) {
            state = State.CONNECTED
            this@HeartRateHub.deviceName = deviceName
            listeners.forEach { it.onHubConnected(deviceName) }
        }

        override fun onDisconnected() {
            state = State.DISCONNECTED
            lastBpm = 0
            batteryLevel = null
            resetJumpGate()
            HrvCalculator.reset()
            MotionSourceManager.detachChestStrap()   // каскад: фолбэк на телефон
            listeners.forEach { it.onHubDisconnected() }
        }

        override fun onBatteryLevel(level: Int) {
            batteryLevel = level
            listeners.forEach { it.onHubBattery(level) }
        }

        override fun onError(message: String) {
            listeners.forEach { it.onHubError(message) }
        }

        /** GATT-таблица просканирована: нагрудник с RSCS — источник №1. */
        override fun onMotionServiceFound(found: Boolean) {
            val ctx = appContext ?: return
            MotionSourceManager.attachChestStrap(ctx, found)
        }

        /** RSC Measurement: скорость (м/с) и каденс (шаги/мин) нагрудника. */
        override fun onRscMeasurement(speedMps: Double, cadenceSpm: Int) {
            MotionSourceManager.onChestRsc(speedMps, cadenceSpm)
        }

        override fun onHeartRateReceived(bpm: Int, rrsMs: List<Double>) {
            // Гейт скачков (2.14.6, B1): «датчик в сумке» шлёт
            // физиологически невозможные значения — они не доходят ни до
            // интерфейса, ни до суточной записи, пока новый режим не подтверждён
            if (!acceptBpm(bpm)) return
            // Гейт правдоподобия RR (2.14.6, B2): интервалы вне 300–2000 мс
            // (пульс 30–200) — шум электродов, а не сокращения
            val rrs = rrsMs.filter { it in RR_MIN_MS..RR_MAX_MS }
            lastBpm = bpm
            listeners.forEach { it.onHubHeartRate(bpm) }
            if (rrs.isNotEmpty()) listeners.forEach { it.onHubRr(rrs) }
            // Суточная запись мониторинга — только если тумблер включён
            val ctx = appContext ?: return
            if (!com.kas.pulse.data.prefs.UserPreferences(ctx).isMonitoringEnabled()) return
            val store = MonitorStore.get(ctx)
            store.addPoint(bpm)
            if (rrs.isNotEmpty()) {
                // сильное движение (акселерометр: телефон или датчик) —
                // RR-интервалы мусор, RMSSD/SDNN не пишем; нет данных — не блокируем
                val mot = MotionChannel.level
                if (mot < 0 || mot <= MotionChannel.RR_BLOCK_LEVEL) {
                    val hrv = HrvCalculator.add(rrs)
                    if (hrv != null) store.addRmssd(hrv.rmssd, hrv.sdnn)
                }
            }
        }
    }

    // ── Гейт скачков пульса (2.14.6, B1) ────────────────────────────────────
    // Поток значений одиночный (Binder-поток GATT), состояние гейта живёт
    // только здесь и сбрасывается на отвале соединения.

    /** Потолок физиологичного dHR/dt, уд/мин за секунду: даже на старте
     *  нагрузки пульс растёт медленнее; быстрее — шум электродов. */
    private const val JUMP_PER_SEC = 3.0

    /** Гарантированное окно одиночного уведомления (~1 Гц), уд/мин. */
    private const val JUMP_FLOOR = 30.0

    /** Подтверждение нового режима: столько уведомлений подряд… */
    private const val CONFIRM_N = 3

    /** …в коридоре ± столько уд/мин. */
    private const val CONFIRM_BAND = 10.0

    /** Абсолютные границы правдоподобия, уд/мин: вне — отброс сразу. */
    private const val BPM_MIN = 30
    private const val BPM_MAX = 250

    /** Гейт правдоподобия RR (B2), мс: пульс 30–200 уд/мин. */
    private const val RR_MIN_MS = 300.0
    private const val RR_MAX_MS = 2000.0

    private var acceptedBpm = 0
    private var acceptedAtMs = 0L
    private var pendingBpm = 0
    private var pendingCount = 0

    /**
     * Гейт скачков: |Δ| от последнего принятого значения допустим в пределах
     * JUMP_FLOOR + JUMP_PER_SEC·dt (dt — время с принятого значения; после
     * паузы/переподключения окно широкое — новый режим принимается сразу).
     * Невозможный скачок — кандидат в новый режим: принимается после
     * CONFIRM_N уведомлений подряд в коридоре CONFIRM_BAND (реальная смена
     * нагрузки проходит за 2–3 с, шум в сумке коридор не держит). До принятия
     * значение не уходит никому: интерфейс держит последнее правдоподобное,
     * в записи вместо шума — честный пробел.
     */
    private fun acceptBpm(bpm: Int): Boolean {
        if (bpm < BPM_MIN || bpm > BPM_MAX) return false
        val now = System.currentTimeMillis()
        if (acceptedBpm == 0) {
            acceptBpmState(bpm, now)
            return true
        }
        val dtSec = (now - acceptedAtMs).coerceAtLeast(0L) / 1000.0
        val limit = JUMP_FLOOR + JUMP_PER_SEC * dtSec
        if (abs(bpm - acceptedBpm) <= limit) {
            acceptBpmState(bpm, now)
            return true
        }
        // Невозможный скачок: кандидат в новый режим или шум
        if (pendingBpm != 0 && abs(bpm - pendingBpm) <= CONFIRM_BAND) {
            pendingCount++
        } else {
            pendingBpm = bpm
            pendingCount = 1
        }
        if (pendingCount >= CONFIRM_N) {
            acceptBpmState(bpm, now)
            return true
        }
        return false
    }

    private fun acceptBpmState(bpm: Int, now: Long) {
        acceptedBpm = bpm
        acceptedAtMs = now
        pendingBpm = 0
        pendingCount = 0
    }

    private fun resetJumpGate() {
        acceptedBpm = 0
        acceptedAtMs = 0L
        pendingBpm = 0
        pendingCount = 0
    }
}
