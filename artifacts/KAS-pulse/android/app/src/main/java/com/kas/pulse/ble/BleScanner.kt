package com.kas.pulse.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.ParcelUuid
import android.util.Log

/**
 * Scans for BLE devices advertising the Heart Rate Service (0x180D).
 */
class BleScanner(
    private val bluetoothAdapter: BluetoothAdapter,
    private val onDeviceFound: (ScanResult) -> Unit,
    private val onScanFailed: (Int) -> Unit
) {
    companion object {
        private const val TAG = "BleScanner"
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            Log.d(TAG, "Found: ${result.device.address} RSSI=${result.rssi}")
            onDeviceFound(result)
        }

        override fun onBatchScanResults(results: List<ScanResult>) {
            results.forEach { onDeviceFound(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "Scan failed: $errorCode")
            onScanFailed(errorCode)
        }
    }

    // Filter by Heart Rate Service UUID to get only compatible devices
    private val scanFilters = listOf(
        ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(BleHeartRateManager.HEART_RATE_SERVICE_UUID))
            .build()
    )

    private val scanSettings = ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .build()

    /**
     * Starts a filtered scan for Heart Rate devices.
     * @return false when Bluetooth is off and the scan could not be started.
     */
    @Suppress("MissingPermission")
    fun startScan(): Boolean = startScanInternal(scanFilters)

    /**
     * Scans without filter — shows all BLE devices (fallback when the filtered
     * scan fails, e.g. on devices that do not advertise the service UUID).
     */
    @Suppress("MissingPermission")
    fun startScanAll(): Boolean = startScanInternal(emptyList())

    @Suppress("MissingPermission")
    private fun startScanInternal(filters: List<ScanFilter>): Boolean {
        // Fetched at call time: the scanner instance becomes stale if the
        // adapter state changed since this object was created.
        val scanner = bluetoothAdapter.bluetoothLeScanner ?: run {
            Log.w(TAG, "BluetoothLeScanner unavailable (Bluetooth disabled?)")
            return false
        }
        Log.d(TAG, "Starting BLE scan (filters: ${filters.size})")
        scanner.startScan(filters, scanSettings, scanCallback)
        return true
    }

    @Suppress("MissingPermission")
    fun stopScan() {
        Log.d(TAG, "Stopping BLE scan")
        bluetoothAdapter.bluetoothLeScanner?.stopScan(scanCallback)
    }
}
