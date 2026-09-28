package com.kas.pulse.ble

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.annotation.SuppressLint
import java.util.UUID

/**
 * Manages a BLE GATT connection to a Heart Rate sensor.
 *
 * Standard Heart Rate Service:
 *   Service UUID:        0x180D
 *   Characteristic UUID: 0x2A37  (Heart Rate Measurement)
 *   Descriptor UUID:     0x2902  (Client Characteristic Configuration)
 *
 * Optional Running Speed and Cadence Service (0x1814 / 0x2A53) —
 * источник движения №1 каскада (нагрудник с акселерометром):
 * подписка встраивается в общую GATT-очередь после пульса:
 *   HR CCCD → RSC CCCD → battery CCCD → readBattery.
 *
 * Heart Rate Measurement format (Bluetooth SIG specification):
 *   Byte 0: Flags
 *     Bit 0: 0 = UINT8 HR value, 1 = UINT16 HR value
 *     Bit 3: 1 = Energy Expended field present (2 bytes, we skip it)
 *     Bit 4: 1 = one or more RR-Interval fields present
 *   Byte 1 (or 1–2): Heart Rate value
 *   Then (optional) Energy Expended, then RR-Intervals: UINT16 in 1/1024 s
 */
class BleHeartRateManager(
    private val context: Context,
    private val callback: HeartRateCallback
) {

    interface HeartRateCallback {
        fun onConnecting()
        fun onConnected(deviceName: String)
        fun onDisconnected()
        fun onHeartRateReceived(bpm: Int, rrsMs: List<Double>)
        fun onError(message: String)

        /**
         * В GATT-таблице просканирован сервис движения RSCS (0x1814):
         * нагрудник станет источником движения №1 (каскад сенсоров).
         * false — сервиса нет или подписка не удалась: фолбэк на телефон.
         */
        fun onMotionServiceFound(found: Boolean) {}

        /** RSC Measurement (0x2A53): скорость (м/с) и каденс (шаги/мин). */
        fun onRscMeasurement(speedMps: Double, cadenceSpm: Int) {}

        /** Уровень заряда датчика 0–100% (Battery Service 0x180F). */
        fun onBatteryLevel(level: Int) {}
    }

    companion object {
        private const val TAG = "BleHRManager"
        private const val CONNECT_TIMEOUT_MS = 15_000L

        val HEART_RATE_SERVICE_UUID: UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_MEASUREMENT_UUID: UUID = UUID.fromString("00002A37-0000-1000-8000-00805f9b34fb")
        val CLIENT_CHARACTERISTIC_CONFIG_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        // Standard Battery Service (Battery Level 0x2A19, 0–100%, read + notify).
        // Опционален: не все датчики его отдают — отсутствие не ошибка.
        val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180F-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL_UUID: UUID = UUID.fromString("00002A19-0000-1000-8000-00805f9b34fb")

        // Running Speed and Cadence Service (SIG): источник движения №1
        // каскада для нагрудников с акселерометром (Garmin HRM-Pro и др.).
        // RSC Measurement (0x2A53): байт 0 — флаги (bit0 длина шага,
        // bit1 дистанция, bit2 статус бега), байты 1–2 — скорость uint16
        // LE (1/256 м/с), байт 3 — каденс uint8 (шаги/мин). Опционален:
        // отсутствие — не ошибка, каскад падает на телефон.
        val RSC_SERVICE_UUID: UUID = UUID.fromString("00001814-0000-1000-8000-00805f9b34fb")
        val RSC_MEASUREMENT_UUID: UUID = UUID.fromString("00002A53-0000-1000-8000-00805f9b34fb")
    }

    private var bluetoothGatt: BluetoothGatt? = null
    var isConnected: Boolean = false
        private set

    /** Характеристика Battery Level (0x2A19), если датчик её отдаёт. */
    private var batteryChar: BluetoothGattCharacteristic? = null

    /** Характеристика RSC Measurement (0x2A53), если нагрудник отдаёт движение. */
    private var rscChar: BluetoothGattCharacteristic? = null

    /**
     * Set when [close] is called (manager replaced or released).
     * Late GATT callbacks from a stale connection are ignored, so they can not
     * corrupt the connection state reported by a newer manager instance.
     */
    @Volatile
    var released: Boolean = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var connectTimeoutRunnable: Runnable? = null

    // Права BLUETOOTH_SCAN / BLUETOOTH_CONNECT (ACCESS_FINE_LOCATION для старых
    // Android) проверяются в MainActivity ДО запуска сканирования и подключения,
    // поэтому вызовы GATT в колбеках уже установившегося соединения безопасны.
    @SuppressLint("MissingPermission")
    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (released) return
            when (newState) {
                BluetoothProfile.STATE_CONNECTING -> {
                    Log.d(TAG, "Connecting...")
                    callback.onConnecting()
                }
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.d(TAG, "Connected, discovering services...")
                    isConnected = true
                    cancelConnectTimeout()
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    Log.d(TAG, "Disconnected (status=$status)")
                    isConnected = false
                    cancelConnectTimeout()
                    bluetoothGatt?.close()
                    bluetoothGatt = null
                    callback.onDisconnected()
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        callback.onError("Соединение с датчиком потеряно (код $status)")
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (released) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                callback.onError("Не удалось обнаружить сервисы GATT (код $status)")
                return
            }

            val hrService = gatt.getService(HEART_RATE_SERVICE_UUID)
            if (hrService == null) {
                callback.onError("Сервис Heart Rate (0x180D) не найден на устройстве")
                gatt.disconnect()
                return
            }

            val hrCharacteristic = hrService.getCharacteristic(HEART_RATE_MEASUREMENT_UUID)
            if (hrCharacteristic == null) {
                callback.onError("Характеристика Heart Rate Measurement (0x2A37) не найдена")
                gatt.disconnect()
                return
            }

            // Enable notifications on the Heart Rate Measurement characteristic
            gatt.setCharacteristicNotification(hrCharacteristic, true)
            val descriptor = hrCharacteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG_UUID)
            if (descriptor == null) {
                callback.onError("Дескриптор CCCD (0x2902) не найден — подписка на пульс невозможна")
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                val queued = gatt.writeDescriptor(descriptor)
                if (queued) {
                    Log.d(TAG, "Subscribing to HR notifications...")
                } else {
                    callback.onError("Не удалось отправить запрос подписки на уведомления")
                }
            }

            // Battery Service (0x180F) — опционально. Чтение и подписка
            // запускаются ПОСЛЕ завершения подписки на пульс: операции GATT
            // выполняются строго по очереди, результат приходит в onDescriptorWrite.
            batteryChar = gatt.getService(BATTERY_SERVICE_UUID)
                ?.getCharacteristic(BATTERY_LEVEL_UUID)

            // Сервис движения (RSCS 0x1814) — опционально: нагрудник с
            // акселерометром становится источником движения №1 (каскад).
            // Подписка встраивается в общую GATT-очередь: пульс → RSC → батарея.
            rscChar = gatt.getService(RSC_SERVICE_UUID)
                ?.getCharacteristic(RSC_MEASUREMENT_UUID)
            callback.onMotionServiceFound(rscChar != null)

            val deviceName = gatt.device.name ?: gatt.device.address
            callback.onConnected(deviceName)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (released) return
            if (descriptor.uuid == CLIENT_CHARACTERISTIC_CONFIG_UUID) {
                when (descriptor.characteristic.uuid) {
                    HEART_RATE_MEASUREMENT_UUID -> {
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            Log.d(TAG, "Subscribed to HR notifications")
                            startRscs(gatt)   // следующий шаг: движение нагрудника
                        } else {
                            callback.onError("Подписка на уведомления не удалась (код $status)")
                        }
                    }
                    RSC_MEASUREMENT_UUID -> {
                        // подписка на движение не критична: провал — каскад
                        // молча падает на телефон (MotionSourceManager)
                        Log.d(TAG, "RSC CCCD status=$status")
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            callback.onMotionServiceFound(false)
                        }
                        startBattery(gatt)   // следующий шаг: батарея
                    }
                    BATTERY_LEVEL_UUID -> {
                        // неудача подписки на батарею не критична — просто читаем
                        Log.d(TAG, "Battery CCCD status=$status")
                        readBattery(gatt)
                    }
                }
            }
        }

        /**
         * Подписаться на RSC Measurement (если нагрудник поддерживает):
         * каденс и скорость идут в каскад движения. Неудача — не ошибка.
         */
        @Suppress("MissingPermission")
        private fun startRscs(gatt: BluetoothGatt) {
            val c = rscChar ?: run {
                startBattery(gatt)
                return
            }
            if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                gatt.setCharacteristicNotification(c, true)
                val d = c.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG_UUID)
                if (d != null) {
                    @Suppress("DEPRECATION")
                    d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    if (!gatt.writeDescriptor(d)) {
                        callback.onMotionServiceFound(false)
                        startBattery(gatt)
                    }
                } else {
                    callback.onMotionServiceFound(false)
                    startBattery(gatt)
                }
            } else {
                // движение доступно только нотификациями — читаем батарейную ветку
                callback.onMotionServiceFound(false)
                startBattery(gatt)
            }
        }

        /** Подписаться на уведомления батареи (если поддерживается), затем прочитать. */
        @Suppress("MissingPermission")
        private fun startBattery(gatt: BluetoothGatt) {
            val c = batteryChar ?: return
            if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                gatt.setCharacteristicNotification(c, true)
                val d = c.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG_UUID)
                if (d != null) {
                    @Suppress("DEPRECATION")
                    d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    if (!gatt.writeDescriptor(d)) readBattery(gatt)
                } else {
                    readBattery(gatt)
                }
            } else {
                readBattery(gatt)
            }
        }

        /** Прочитать уровень батареи (вызывается между операциями GATT). */
        @Suppress("MissingPermission")
        private fun readBattery(gatt: BluetoothGatt) {
            val c = batteryChar ?: return
            @Suppress("DEPRECATION")
            if (!gatt.readCharacteristic(c)) {
                Log.d(TAG, "Battery read not queued")
            }
        }

        /** Battery Level — один байт 0–100. */
        private fun parseBattery(data: ByteArray?): Int? {
            if (data == null || data.isEmpty()) return null
            val lvl = data[0].toInt() and 0xFF
            return if (lvl in 0..100) lvl else null
        }

        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (released) return
            if (characteristic.uuid == BATTERY_LEVEL_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                parseBattery(characteristic.value)?.let { callback.onBatteryLevel(it) }
            }
        }

        // API 33+
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (released) return
            if (characteristic.uuid == BATTERY_LEVEL_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                parseBattery(value)?.let { callback.onBatteryLevel(it) }
            }
        }

        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (released) return
            if (characteristic.uuid == HEART_RATE_MEASUREMENT_UUID) {
                val bpm = parseHeartRate(characteristic.value)
                if (bpm > 0) {
                    Log.d(TAG, "HR = $bpm bpm")
                    callback.onHeartRateReceived(bpm, parseRrIntervals(characteristic.value))
                }
            } else if (characteristic.uuid == RSC_MEASUREMENT_UUID) {
                parseRsc(characteristic.value)?.let {
                    callback.onRscMeasurement(it.first, it.second)
                }
            } else if (characteristic.uuid == BATTERY_LEVEL_UUID) {
                parseBattery(characteristic.value)?.let { callback.onBatteryLevel(it) }
            }
        }

        // API 33+ override
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (released) return
            if (characteristic.uuid == HEART_RATE_MEASUREMENT_UUID) {
                val bpm = parseHeartRate(value)
                if (bpm > 0) {
                    Log.d(TAG, "HR = $bpm bpm (API33)")
                    callback.onHeartRateReceived(bpm, parseRrIntervals(value))
                }
            } else if (characteristic.uuid == RSC_MEASUREMENT_UUID) {
                parseRsc(value)?.let {
                    callback.onRscMeasurement(it.first, it.second)
                }
            } else if (characteristic.uuid == BATTERY_LEVEL_UUID) {
                parseBattery(value)?.let { callback.onBatteryLevel(it) }
            }
        }
    }

    /**
     * Parses the Heart Rate Measurement characteristic byte array.
     * Flags byte bit 0 determines whether HR is UINT8 or UINT16.
     */
    private fun parseHeartRate(data: ByteArray?): Int {
        if (data == null || data.isEmpty()) return -1
        val flags = data[0].toInt()
        return if (flags and 0x01 == 0) {
            // UINT8 format
            if (data.size < 2) return -1
            data[1].toInt() and 0xFF
        } else {
            // UINT16 format
            if (data.size < 3) return -1
            (data[1].toInt() and 0xFF) or ((data[2].toInt() and 0xFF) shl 8)
        }
    }

    /**
     * RR-интервалы (мс) из того же пакета: флаги биты 3 (Energy Expended)
     * и 4 (RR present). Значения UINT16 в единицах 1/1024 секунды.
     * Пустой список — датчик RR не передаёт или флаг не выставлен.
     */
    private fun parseRrIntervals(data: ByteArray?): List<Double> {
        if (data == null || data.isEmpty()) return emptyList()
        val flags = data[0].toInt()
        if (flags and 0x10 == 0) return emptyList()   // RR-Interval не передаётся
        var offset = 1 + if (flags and 0x01 != 0) 2 else 1
        if (flags and 0x08 != 0) offset += 2          // пропускаем Energy Expended
        val rrs = mutableListOf<Double>()
        while (offset + 1 < data.size) {
            val raw = (data[offset].toInt() and 0xFF) or
                ((data[offset + 1].toInt() and 0xFF) shl 8)
            if (raw == 0 || raw == 0xFFFF) break       // зарезервированные значения
            rrs.add(raw / 1024.0 * 1000.0)             // 1/1024 с → мс
            offset += 2
        }
        return rrs
    }

    /**
     * RSC Measurement (0x2A53, SIG): байт 0 — флаги (bit0 длина шага,
     * bit1 дистанция, bit2 статус бега), байты 1–2 — мгновенная скорость
     * uint16 LE (1/256 м/с), байт 3 — каденс uint8. Каденс трактуется
     * как шаги/мин без автоудвоения; опциональные поля (длина шага,
     * дистанция) не читаются. null — пакет короткий/битый.
     */
    private fun parseRsc(data: ByteArray?): Pair<Double, Int>? {
        if (data == null || data.size < 4) return null
        val speedRaw = (data[1].toInt() and 0xFF) or ((data[2].toInt() and 0xFF) shl 8)
        val cadence = data[3].toInt() and 0xFF
        return (speedRaw / 256.0) to cadence
    }

    /**
     * Подключение к датчику. [autoConnect] = true — режим ожидания
     * (загрузочный сторож 2.14.4): GATT-регистрация остаётся в стеке
     * Bluetooth, соединение завершится само, когда датчик появится
     * в зоне; таймаут не ставится — ожидание ограничивает владелец.
     */
    @Suppress("MissingPermission")
    fun connect(device: BluetoothDevice, autoConnect: Boolean = false) {
        // Clean up any previous GATT client before opening a new one
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        isConnected = false

        callback.onConnecting()
        if (!autoConnect) scheduleConnectTimeout()
        bluetoothGatt = device.connectGatt(context, autoConnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    @Suppress("MissingPermission")
    fun disconnect() {
        bluetoothGatt?.disconnect()
    }

    /**
     * Releases the GATT client and marks this manager as stale.
     * Late callbacks from the old connection are ignored after this call.
     */
    @Suppress("MissingPermission")
    fun close() {
        released = true
        cancelConnectTimeout()
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        isConnected = false
        batteryChar = null
        rscChar = null
    }

    // ── Connect timeout ───────────────────────────────────────────────────────

    /**
     * connectGatt() may silently hang for ~30s when the device is out of range.
     * This watchdog aborts the attempt after [CONNECT_TIMEOUT_MS] and reports it.
     */
    private fun scheduleConnectTimeout() {
        cancelConnectTimeout()
        val runnable = Runnable {
            if (!isConnected) {
                Log.w(TAG, "Connection timed out after ${CONNECT_TIMEOUT_MS}ms")
                close()
                callback.onDisconnected()
                callback.onError("Таймаут подключения к датчику")
            }
        }
        connectTimeoutRunnable = runnable
        handler.postDelayed(runnable, CONNECT_TIMEOUT_MS)
    }

    private fun cancelConnectTimeout() {
        connectTimeoutRunnable?.let { handler.removeCallbacks(it) }
        connectTimeoutRunnable = null
    }
}
