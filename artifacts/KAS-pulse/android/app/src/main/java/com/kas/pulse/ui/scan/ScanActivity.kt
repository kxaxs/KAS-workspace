package com.kas.pulse.ui.scan

import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanResult
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.kas.pulse.ble.BleScanner
import com.kas.pulse.databinding.ActivityScanBinding

/**
 * Поиск BLE-датчиков пульса. Открывается ТОЛЬКО из настроек (⚙).
 * Выбранное устройство возвращает назад для подключения.
 */
class ScanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DEVICE = "extra_ble_device"
        private const val SCAN_TIMEOUT_MS = 15_000L
    }

    private lateinit var binding: ActivityScanBinding
    private lateinit var adapter: DeviceListAdapter
    private var scanner: BleScanner? = null
    private val stopHandler = Handler(Looper.getMainLooper())

    private val stopScanRunnable = Runnable { stopScan() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerView()
        setupUI()
        startScan()
    }

    private fun setupRecyclerView() {
        adapter = DeviceListAdapter { result ->
            stopScan()
            val intent = Intent().apply {
                putExtra(EXTRA_DEVICE, result.device)
            }
            setResult(RESULT_OK, intent)
            finish()
        }
        binding.rvDevices.layoutManager = LinearLayoutManager(this)
        binding.rvDevices.adapter = adapter
    }

    private fun setupUI() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Поиск датчиков"

        binding.btnRescan.setOnClickListener {
            adapter.clear()
            startScan()
        }
    }

    @Suppress("MissingPermission")
    private fun startScan() {
        // Stop any scan that is still running (e.g. "Повторный поиск" pressed
        // before the 15s timeout) — otherwise the old scan client leaks.
        scanner?.stopScan()
        stopHandler.removeCallbacks(stopScanRunnable)

        val btAdapter = (getSystemService(BluetoothManager::class.java))?.adapter ?: run {
            Toast.makeText(this, "Bluetooth недоступен", Toast.LENGTH_SHORT).show()
            return
        }

        binding.progressScan.visibility = View.VISIBLE
        binding.tvScanStatus.text = "Поиск датчиков пульса..."
        binding.btnRescan.isEnabled = false

        val newScanner = BleScanner(
            bluetoothAdapter = btAdapter,
            onDeviceFound = { result ->
                runOnUiThread { adapter.addOrUpdate(result) }
            },
            onScanFailed = { code ->
                runOnUiThread {
                    Toast.makeText(this, "Ошибка сканирования: $code", Toast.LENGTH_SHORT).show()
                    // Retry without filter on fail
                    if (scanner?.startScanAll() != true) stopScan()
                }
            }
        )
        scanner = newScanner
        if (newScanner.startScan()) {
            stopHandler.postDelayed(stopScanRunnable, SCAN_TIMEOUT_MS)
        } else {
            binding.progressScan.visibility = View.GONE
            binding.tvScanStatus.text = "Bluetooth выключен — включите и повторите поиск"
            binding.btnRescan.isEnabled = true
        }
    }

    private fun stopScan() {
        scanner?.stopScan()
        stopHandler.removeCallbacks(stopScanRunnable)
        binding.progressScan.visibility = View.GONE
        binding.tvScanStatus.text = if (adapter.itemCount == 0)
            "Устройства не найдены. Попробуйте ещё раз."
        else
            "Найдено ${adapter.itemCount} устройств"
        binding.btnRescan.isEnabled = true
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        stopScan()
    }
}
