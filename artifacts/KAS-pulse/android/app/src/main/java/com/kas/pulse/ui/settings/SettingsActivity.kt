package com.kas.pulse.ui.settings

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kas.pulse.databinding.ActivitySettingsBinding
import com.kas.pulse.ble.HeartRateHub
import com.kas.pulse.data.ai.AiClient
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.monitor.PersonalModel
import com.kas.pulse.data.prefs.ReadinessTestStore
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.data.prefs.DataWipe
import com.kas.pulse.service.MonitorService
import kotlin.system.exitProcess
import com.kas.pulse.ui.common.deepBlack
import com.kas.pulse.ui.main.MainActivity
import com.kas.pulse.ui.main.ConnectionState
import com.kas.pulse.ui.profile.ProfileActivity
import com.kas.pulse.ui.scan.ScanActivity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Экран настроек: подключение датчика, профиль, история тренировок, о приложении.
 *
 * Подключением управляет MainActivity (единый BLE-менеджер), поэтому экран
 * возвращает ей команды через результат активности:
 *   RESULT_CONNECT    — выбран новый датчик (BluetoothDevice в EXTRA_DEVICE)
 *   RESULT_DISCONNECT — отключить текущий датчик
 */
class SettingsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_STATE = "extra_connection_state"
        const val EXTRA_DEVICE_NAME = "extra_device_name"
        const val RESULT_CONNECT = 101
        const val RESULT_DISCONNECT = 102
        const val EXTRA_DEVICE = "extra_device"
    }

    private lateinit var binding: ActivitySettingsBinding
    private var state: ConnectionState = ConnectionState.DISCONNECTED

    // ── Permission launcher ───────────────────────────────────────────────────
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.values.all { it }) {
            openScanActivity()
        } else {
            Toast.makeText(this, "Требуются разрешения Bluetooth", Toast.LENGTH_SHORT).show()
        }
    }

    // ── Scan activity result → forward chosen device to MainActivity ─────────
    private val scanLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(ScanActivity.EXTRA_DEVICE,
                    BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(ScanActivity.EXTRA_DEVICE)
            }
            if (device != null) {
                val intent = Intent().apply { putExtra(EXTRA_DEVICE, device) }
                setResult(RESULT_CONNECT, intent)
                finish()
            }
        }
    }

    // ── Profile activity result (profile saved to prefs) ──────────────────────
    private val profileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { }

    // ── Экспорт данных: SAF «Создать документ» → JSON ────────────────────────
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) exportData(uri)
    }

    // ── Импорт данных: SAF «Открыть документ» → JSON ─────────────────────────
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importData(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Настройки"

        val stateName = intent.getStringExtra(EXTRA_STATE)
        state = stateName
            ?.let { name -> runCatching { ConnectionState.valueOf(name) }.getOrNull() }
            ?: ConnectionState.DISCONNECTED
        updateConnectionUI(intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty())

        HeartRateHub.addListener(hubBatteryListener)

        setupUI()
    }

    override fun onDestroy() {
        HeartRateHub.removeListener(hubBatteryListener)
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        // поля ИИ сохраняются при выходе из окна, как в превью
        if (::binding.isInitialized) saveAiForm(UserPreferences(this))
    }

    private fun setupUI() {
        // Connect / disconnect the sensor
        binding.btnSensorAction.setOnClickListener {
            if (state == ConnectionState.CONNECTED) {
                setResult(RESULT_DISCONNECT)
                finish()
            } else {
                checkPermissionsAndScan()
            }
        }

        // Sensor search / change
        binding.rowScan.setOnClickListener { checkPermissionsAndScan() }

        // Profile
        binding.rowProfile.setOnClickListener {
            profileLauncher.launch(Intent(this, ProfileActivity::class.java))
        }

        // Постоянный мониторинг пульса
        val prefs = UserPreferences(this)
        binding.switchMonitoring.isChecked = prefs.isMonitoringEnabled()
        binding.rowMonitoring.setOnClickListener {
            binding.switchMonitoring.toggle()
        }
        binding.switchMonitoring.setOnCheckedChangeListener { _, checked ->
            prefs.setMonitoringEnabled(checked)
            if (checked) {
                // Запустится только если датчик уже подключён
                MonitorService.ensureStarted(this)
            } else {
                MonitorService.stop(this)
            }
        }

        // Канал движения (акселерометр телефона как источник)
        binding.switchMotion.isChecked = prefs.isMotionEnabled()
        binding.rowMotion.setOnClickListener { binding.switchMotion.toggle() }
        binding.switchMotion.setOnCheckedChangeListener { _, checked ->
            prefs.setMotionEnabled(checked)
            Toast.makeText(
                this,
                if (checked) "Каскад движения включён — шагомер в фоне, акселерометр в тренировке"
                else "Канал движения выключен — классификация по пульсу",
                Toast.LENGTH_SHORT
            ).show()
            // сервис перезапускается, чтобы включить/выключить слушатель сенсора
            if (prefs.isMonitoringEnabled() &&
                com.kas.pulse.ble.HeartRateHub.state == com.kas.pulse.ble.HeartRateHub.State.CONNECTED
            ) {
                MonitorService.stop(this)
                MonitorService.ensureStarted(this)
            }
        }

        // Панель персональной калибровки
        renderCalibPanel()
        binding.btnCalibReset.setOnClickListener {
            // подтверждение — защита от случайного сброса
            AlertDialog.Builder(this)
                .setTitle("Сбросить калибровку?")
                .setMessage("Личные пороги и нормы будут накоплены заново — учитывается " +
                    "только история после сброса.\nЗаписи мониторинга не удаляются.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сбросить") { _, _ ->
                    prefs.setCalibResetMs(System.currentTimeMillis())
                    Toast.makeText(
                        this, "Калибровка сброшена — копим данные заново", Toast.LENGTH_SHORT
                    ).show()
                    renderCalibPanel()
                }
                .show().deepBlack()
        }

        // About
        binding.rowAbout.setOnClickListener { showAboutDialog() }

        // Секция ИИ-коуча: провайдер, ключ, модель, адрес API + проверка связи
        setupAiSection(prefs)

        // Экспорт / импорт данных (JSON: профиль, дни мониторинга, тренировки)
        binding.rowExport.setOnClickListener {
            val d = java.util.Calendar.getInstance().time
            val name = "kas-pulse-" +
                java.text.SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(d) + ".json"
            exportLauncher.launch(name)
        }
        binding.rowImport.setOnClickListener {
            importLauncher.launch(arrayOf("application/json"))
        }

        // «Очистить данные»: выбор категорий галочками
        binding.rowWipeData.setOnClickListener { showWipeDialog() }
    }

    // ── Выборочная очистка данных ─────────────────────────────────────────────

    /**
     * Диалог очистки: категории с чекбоксами (зеркально wipeBack превью).
     * Кнопка «Очистить» активна только при хотя бы одной отметке.
     */
    private fun showWipeDialog() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
        }
        val boxes = mutableMapOf<DataWipe.Item, CheckBox>()
        for (item in DataWipe.Item.values()) {
            val box = CheckBox(this).apply {
                text = item.title
                textSize = 15f
                setTextColor(0xFFFFFFFF.toInt())
                buttonTintList = android.content.res.ColorStateList.valueOf(0xFFFF6B81.toInt())
                setPadding(0, dp(6), 0, dp(2))
            }
            val hint = TextView(this).apply {
                text = item.hint
                textSize = 12f
                setTextColor(0xFFB0B0CC.toInt())
                setPadding(dp(32), 0, 0, dp(4))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(com.kas.pulse.R.drawable.bg_wipe_row)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                addView(box)
                addView(hint)
            }
            list.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            )
            boxes[item] = box
        }

        val scroll = android.widget.ScrollView(this).apply { addView(list) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Очистить данные")
            .setMessage("Отметьте, что удалить безвозвратно. Приложение перезапустится.")
            .setView(scroll)
            .setCancelable(false)
            .setNegativeButton("Отмена", null)
            // слушатель задаётся после show(): кнопка включается только при
            // хотя бы одной отметке и не закрывает диалог сама
            .setPositiveButton("Очистить", null)
            .create()
        dialog.setOnShowListener {
            val okBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return@setOnShowListener
            fun selected(): Set<DataWipe.Item> = boxes.filterValues { it.isChecked }.keys
            fun refresh() { okBtn.isEnabled = selected().isNotEmpty() }
            boxes.values.forEach { it.setOnCheckedChangeListener { _, _ -> refresh() } }
            refresh()
            okBtn.setOnClickListener {
                val sel = selected()
                if (sel.isEmpty()) return@setOnClickListener
                dialog.dismiss()
                performWipe(sel)
            }
        }
        dialog.show()
        dialog.deepBlack()
    }

    /** Удалить выбранные категории и перезапустить приложение. */
    private fun performWipe(selected: Collection<DataWipe.Item>) {
        stopService(Intent(this, MonitorService::class.java))
        DataWipe.wipe(this, selected)
        Toast.makeText(
            this,
            "Удалено категорий: ${selected.size} из ${DataWipe.Item.values().size}",
            Toast.LENGTH_SHORT
        ).show()
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
        finish()
        // Перезапуск активностей не убивает процесс: синглтон MonitorStore
        // держит дни мониторинга в памяти и записывает их обратно при первом
        // же save() — статистика «воскресает». Уходим из процесса целиком —
        // зеркально location.reload() в превью: память гарантированно чиста.
        exitProcess(0)
    }

    // ── ИИ-коуч ───────────────────────────────────────────────────────────────

    /** Секция ИИ в настройках: провайдер, ключ, модель, адрес — заполняется из prefs. */
    private fun setupAiSection(prefs: UserPreferences) {
        val providers = listOf(
            "OpenAI-совместимый · DashScope/Qwen" to "openai",
            "Google Gemini" to "gemini"
        )
        binding.aiProvider.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            providers.map { it.first }
        )
        val savedProvider = prefs.aiProvider()
        binding.aiProvider.setSelection(providers.indexOfFirst { it.second == savedProvider }
            .coerceAtLeast(0))
        binding.aiKey.setText(prefs.aiKey())
        // модель и адрес сразу вписаны в поля — видно, что реально уйдёт в запрос
        binding.aiModel.setText(prefs.aiModel().ifBlank { AiClient.DEFAULT_MODEL })
        binding.aiBase.setText(prefs.aiBaseUrl())
        updateAiBaseVisibility(prefs.aiProvider())

        // при смене провайдера: поля уходят в слот прежнего, новый подставляет
        // свои данные (введённые ранее или дефолты) — ничего не теряется
        // и не смешивается между провайдерами
        binding.aiProvider.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val newProvider = providers[pos].second
                val oldProvider = prefs.aiProvider()
                if (newProvider == oldProvider) return   // инициализация спиннера
                // 1) текущие поля — в слот прежнего провайдера
                prefs.saveAiSlot(
                    oldProvider,
                    UserPreferences.AiSlot(
                        binding.aiKey.text.toString().trim(),
                        binding.aiModel.text.toString().trim(),
                        binding.aiBase.text.toString().trim()
                    )
                )
                // 2) поля — из слота нового
                val slot = prefs.aiSlot(newProvider)
                binding.aiKey.setText(slot.key)
                binding.aiModel.setText(slot.model)
                binding.aiBase.setText(slot.base)
                updateAiBaseVisibility(newProvider)
                // 3) активируем новый провайдер с его данными
                prefs.setAiProvider(newProvider)
                saveAiForm(prefs)
                Toast.makeText(
                    this@SettingsActivity,
                    if (newProvider == "gemini")
                        "Google Gemini · вставьте свой ключ с aistudio.google.com"
                    else
                        "OpenAI-совместимый · данные подставлены автоматически",
                    Toast.LENGTH_SHORT
                ).show()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        // «Проверить связь»: короткий запрос к выбранному провайдеру
        binding.btnAiTest.setOnClickListener {
            saveAiForm(prefs)
            if (prefs.aiKey().isBlank()) {
                Toast.makeText(this, "Сначала введите API-ключ", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            binding.btnAiTest.text = "🔌 Проверяю…"
            binding.btnAiTest.isEnabled = false
            Thread {
                val ok = try {
                    AiClient.chat(
                        prefs,
                        listOf(AiClient.Msg("user", "Проверка связи. Ответь одним словом: ок.")),
                        64
                    )
                    true
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            "Ошибка: " + AiClient.diagnose(e).take(140),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    false
                }
                runOnUiThread {
                    binding.btnAiTest.text = "🔌 Проверить связь"
                    binding.btnAiTest.isEnabled = true
                    if (ok) {
                        Toast.makeText(this, "Связь установлена ✓", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }
    }

    /** Сохранить поля формы ИИ (вызывается на выходе и перед проверкой связи).
     *  Поля активного провайдера — заодно в его слот. */
    private fun saveAiForm(prefs: UserPreferences) {
        prefs.setAiKey(binding.aiKey.text.toString().trim())
        prefs.setAiModel(binding.aiModel.text.toString().trim())
        prefs.setAiBaseUrl(binding.aiBase.text.toString().trim())
        prefs.saveAiSlot(
            prefs.aiProvider(),
            UserPreferences.AiSlot(prefs.aiKey(), prefs.aiModel(), prefs.aiBaseUrl())
        )
    }

    /** Адрес API нужен только OpenAI-совместимому провайдеру
     *  (у Gemini адрес зашит в коде). */
    private fun updateAiBaseVisibility(provider: String) {
        binding.aiBase.visibility =
            if (provider == "gemini") View.GONE else View.VISIBLE
    }

    // ── Connection UI ─────────────────────────────────────────────────────────
    /** Имя датчика + живой заряд в блоке подключения («Magene H64 · 🔋 78%»). */
    private fun connDeviceText(deviceName: String): String {
        val name = deviceName.ifEmpty { "Датчик пульса" }
        return HeartRateHub.batteryLevel?.let { "$name · 🔋 $it%" } ?: name
    }

    /** Заряд датчика обновился (Battery Service 0x180F) — обновить строку. */
    private val hubBatteryListener = object : HeartRateHub.Listener {
        override fun onHubBattery(level: Int) = runOnUiThread {
            if (state == ConnectionState.CONNECTED) {
                binding.tvConnDevice.text = connDeviceText(HeartRateHub.deviceName)
            }
        }
    }

    private fun updateConnectionUI(deviceName: String) {
        when (state) {
            ConnectionState.DISCONNECTED -> {
                binding.indicatorDot.setBackgroundResource(com.kas.pulse.R.drawable.dot_disconnected)
                binding.tvConnStatus.text = "Нет подключения"
                binding.tvConnStatus.setTextColor(getColor(android.R.color.holo_red_light))
                binding.tvConnDevice.visibility = View.GONE
                binding.btnSensorAction.text = "🔵 Подключить датчик"
                binding.btnSensorAction.isEnabled = true
            }
            ConnectionState.CONNECTING -> {
                binding.indicatorDot.setBackgroundResource(com.kas.pulse.R.drawable.dot_connecting)
                binding.tvConnStatus.text = "Подключение..."
                binding.tvConnStatus.setTextColor(getColor(android.R.color.holo_orange_light))
                binding.tvConnDevice.visibility = View.GONE
                binding.btnSensorAction.text = "⏳ Подключение..."
                binding.btnSensorAction.isEnabled = false
            }
            ConnectionState.CONNECTED -> {
                binding.indicatorDot.setBackgroundResource(com.kas.pulse.R.drawable.dot_connected)
                binding.tvConnStatus.text = "Подключено"
                binding.tvConnStatus.setTextColor(getColor(android.R.color.holo_green_light))
                binding.tvConnDevice.visibility = View.VISIBLE
                binding.tvConnDevice.text = connDeviceText(deviceName)
                binding.btnSensorAction.text = "✕ Отключить датчик"
                binding.btnSensorAction.isEnabled = true
            }
        }
    }

    // ── Scan flow ─────────────────────────────────────────────────────────────
    private fun checkPermissionsAndScan() {
        val permsNeeded = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!hasPermission(Manifest.permission.BLUETOOTH_SCAN))
                permsNeeded.add(Manifest.permission.BLUETOOTH_SCAN)
            if (!hasPermission(Manifest.permission.BLUETOOTH_CONNECT))
                permsNeeded.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION))
                permsNeeded.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (permsNeeded.isEmpty()) {
            openScanActivity()
        } else {
            permissionLauncher.launch(permsNeeded.toTypedArray())
        }
    }

    private fun openScanActivity() {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            Toast.makeText(this, "Включите Bluetooth", Toast.LENGTH_SHORT).show()
            return
        }
        scanLauncher.launch(Intent(this, ScanActivity::class.java))
    }

    // ── Персональная калибровка ───────────────────────────────────────────────

    /** Панель: статус и текущие личные пороги (зеркально renderCalibPanel превью). */
    private fun renderCalibPanel() {
        val up = UserPreferences(this)
        val p = up.loadProfile()
        val cal = PersonalModel.compute(
            MonitorStore.get(this).snapshot(),
            ReadinessTestStore(this).getAll(),
            up.loadCalibResetMs(),
            p.sleepFromHour,
            p.sleepToHour
        )
        val status = (if (cal.restHrBpm != null) "Активна" else "Копим данные") +
            " · дней ${cal.daysUsed}/7 · ночей ${cal.nightsUsed}/3"
        binding.tvCalibStatus.text = status
        val container = binding.calibContainer
        container.removeAllViews()
        val rows = listOf(
            "🫀 Пульс покоя" to
                (cal.restHrBpm?.let { "$it уд/мин (личный)" } ?: "нужно ≥2 дня"),
            "😴 Отступ порога сна" to
                ("+${cal.sleepMarginBpm} уд/мин" + (if (cal.sleepMarginBpm != 8) " (личный)" else "")),
            "🔥 Порог «покой↔нагрузка»" to
                ("${cal.restActThrBpm} уд/мин" + (if (cal.restHrBpm != null) " (личный)" else " · по умолчанию")),
            "⬆ Ортостаза ΔHR" to
                (cal.orthoLo?.let { "$it–${cal.orthoHi} (личная)" } ?: "12–22 · тестов ${cal.orthoCount}/5")
        )
        rows.forEach { (label, value) ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            line.addView(TextView(this).apply {
                text = label
                setTextColor(0xFF9E9EB8.toInt())
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            line.addView(TextView(this).apply {
                text = value
                setTextColor(android.graphics.Color.WHITE)
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            container.addView(line)
            container.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
                )
                setBackgroundColor(0xFF22223A.toInt())
            })
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle("KAS Pulse")
            .setMessage("Приложение для работы с пульсом через BLE-датчик.\n\n" +
                "Экраны листаются свайпом: Главный → Тренировка.\n\n" +
                "Нажмите на строку зоны на экране тренировки, чтобы задать порог звукового предупреждения.\n\n" +
                "Диаграмма: щипок — масштаб (до 30 секунд), пан — перетаскивание,\n" +
                "двойное нажатие — сброс.\n\n" +
                "История тренировок — внизу главного экрана и в окне всей истории:\n" +
                "карточки с мини-диаграммой пульса.\n\n" +
                "Выход из приложения — двойное «Назад» (окно 2 секунды).\n\n" +
                "Идущая тренировка автосохраняется каждые 15 секунд — после сбоя,\n" +
                "перезагрузки или зависания телефона её можно восстановить,\n" +
                "сохранить в историю или удалить.\n\n" +
                "После завершения тренировки её данные на экране тренировки сбрасываются —\n" +
                "остаётся только текущий пульс.\n\n" +
                "Во время тренировки в строке состояния идёт уведомление:\n" +
                "время, пульс, калории и текущий расход ккал/мин.\n\n" +
                "Калории считаются с учётом динамики пульса: устойчивый пульс —\n" +
                "полная оценка, «рваный» (силовая) — со скидкой.\n\n" +
                "Постоянный мониторинг (тумблер в настройках): при подключённом\n" +
                "датчике пульс пишется весь день. Кнопка «Мониторинг» в строке\n" +
                "заголовка открывает окно: сон, пульс покоя, HRV, готовность,\n" +
                "виды активности дня (покой, минимальная, умеренная, ходьба,\n" +
                "бег, высокая, силовая — определяются по пульсу и движению,\n" +
                "калории считаются по виду) и заключение\n" +
                "по состоянию организма с рекомендациями по улучшению. Под шапкой\n" +
                "окна — навигация по дням: ‹ «Сегодня, 26 сентября» › (дни с\n" +
                "записью; за сегодняшний день пульс живой). Дневной сон тоже\n" +
                "ловится — отрезки ≥ 20 минут днём ниже порога сна. Строки «Сон»\n" +
                "и «Пульс покоя» кликабельны: диаграмма ночи с фазами (глубокая,\n" +
                "лёгкая, быстрая REM) и пробуждениями, суточная диаграмма пульса;\n" +
                "в обеих диаграммах дни тоже листаются. Касание и протяжка по\n" +
                "диаграмме — лупа: 10-минутное увеличение под пальцем (фаза сна\n" +
                "или вид активности, пульс, точное время); полоса активности в\n" +
                "карточке «Активности» тоже носит лупу — палец на полосе.\n" +
                "Датчики с RR-интервалами (например, Polar H10) дают точный HRV.\n\n" +
                "Канал движения (тумблер в настройках): телефон слушает\n" +
                "акселерометр и пишет уровень движения рядом с пульсом — сон,\n" +
                "фазы и активности определяются точнее (движение рвёт «сонную»\n" +
                "точку, покой с активным движением — минимальная активность).\n" +
                "Когда появится датчик с акселерометром, его данные пойдут\n" +
                "в тот же канал автоматически — с приоритетом.\n\n" +
                "Персональная калибровка (панель в настройках): личные пороги\n" +
                "из твоей истории — пульс покоя, отступ порога сна, порог\n" +
                "«покой↔нагрузка» для калорий, норма ортостазы. Данных мало —\n" +
                "используются обычные значения, кнопка сброса начинает копить\n" +
                "заново.\n\n" +
                "Качество сна 1–100: в окне сна рядом со статистикой фаз —\n" +
                "оценка с разбором «почему»: длительность, эффективность,\n" +
                "пробуждения, HRV, ночной пульс и спокойствие.\n\n" +
                "Настройки → «ДАННЫЕ»: экспорт всего (профиль, дни мониторинга,\n" +
                "тренировки) в один JSON-файл — для облачной копии или переноса\n" +
                "на другое устройство; импорт объединяет данные по дате.\n\n" +
                "Типы тренировок: аэробная / смешанная / силовая — определяются\n" +
                "автоматически по форме кривой пульса (ровный пульс — аэробная,\n" +
                "чередование блоков — смешанная, рваные «подход–отдых» —\n" +
                "силовая) и влияют на расчёт калорий: силовая считается с 55%\n" +
                "пульсовой надбавки (пульс при железе завышен относительно\n" +
                "расхода). Тип можно выбрать при сохранении и изменить в\n" +
                "деталях — калории пересчитаются; в деталях — метрики типа:\n" +
                "зоны, интервалы, подходы.\n\n" +
                "Интенсивность тренировки — оценка по 10-балльной шкале (2.14.7):\n" +
                "средневзвешенная зона пульса (время в ЗОНЕ 1–5 весит 1–5, всё\n" +
                "ниже — минимум); показывается в диалоге сохранения и в деталях\n" +
                "тренировки вместе со словесной оценкой (лёгкая, умеренная,\n" +
                "высокая, максимальная).\n\n" +
                "Предупреждение о пороге пульса — голосовое (канал уведомлений);\n" +
                "установленные пороги действуют до завершения текущей тренировки.\n\n" +
                "Заряд датчика читается по стандарту BLE (Battery Service 0x180F):\n" +
                "значок 🔋 показывается справа в строке профиля на главном экране,\n" +
                "а также в настройках и в окне мониторинга. При заряде ≤15%\n" +
                "приложение предупредит.\n\n" +
                "Кардиоскрининг (окно мониторинга): 5 проверок красных флагов —\n" +
                "пульс покоя, ночной спад (non-dipping), HRR после тренировки,\n" +
                "дыхательный тест E:I и регулярность RR. Это повод для\n" +
                "обследования, не диагноз.\n\n" +
                "Третий тест готовности — «Дыхание 6/мин» с пейсером-кругом:\n" +
                "вдох 5 с, выдох 5 с. E:I ≥ 1,15 — хороший вагальный тонус.\n\n" +
                "ИИ-коуч (необязательно, настройки): два провайдера на выбор —\n" +
                "OpenAI-совместимый API (по умолчанию DashScope/Qwen, модель\n" +
                "qwen-flash, ключ на dashscope.console.aliyun.com) и Google\n" +
                "Gemini (gemini-3.8-flash, ключ с aistudio.google.com;\n" +
                "в РФ — через VPN).\n" +
                "Модель пишет тексты по\n" +
                "метрикам, уже рассчитанным офлайн; без ключа разбор дня\n" +
                "строится локально по правилам.\n\n" +
                "Настройки → ДАННЫЕ → «Очистить данные»: выборочная очистка —\n" +
                "профиль и настройки, дни мониторинга, история тренировок,\n" +
                "тесты готовности, незавершённая тренировка. Отметили —\n" +
                "удалили, приложение перезапускается полностью (процесс целиком,\n" +
                "чтобы дни мониторинга не остались в памяти).\n\n" +
                "Диаграммы тренировок — вся тренировка целиком, зума нет:\n" +
                "касание и протяжка — лупа (10 минут под пальцем, зона и\n" +
                "пульс в шапке); в деталях время в зонах — подписями прямо\n" +
                "на полосах диаграммы.\n\n" +
                "При смене провайдера ИИ поля подставляются автоматически: " +
                "введённые ключи запоминаются по каждому провайдеру.\n\n" +
                "«Проверить связь» при сбое называет причину: DNS/блокировка,\n" +
                "таймаут, TLS или ошибка ключа — по тексту сразу видно,\n" +
                "что чинить (сеть, VPN или ключ).\n\n" +
                "Определение сна — автомат состояний (Active → Resting →\n" +
                "Candidate → Asleep) по трём уликам: HRV-приоритет (RMSSD/SDNN\n" +
                "из RR-интервалов; «экранный» уровень вариабельности — жёсткое\n" +
                "вето), плато пульса (микро-всплески бодрствования против\n" +
                "монотонности сна) и тренд снижения. Засыпание требует выдержки\n" +
                "25 мин (днём — 35 и HRV-доказательство), старт сна смещается\n" +
                "ретроспективно; окно сна (циркадный контекст) — в профиле,\n" +
                "по умолчанию 22:00–11:00.\n\n" +
                "Движение — каскад источников с приоритетами: 1) нагрудник\n" +
                "с сервисом RSCS (каденс и скорость с корпуса, телефон спит);\n" +
                "2) телефон — в фоне системный шагомер пакетными событиями\n" +
                "(энергосбережение 24/7), в тренировке — сырой акселерометр\n" +
                "игровой частоты, шаги тренировки считаются по каденсу;\n" +
                "3) данных нет — классификация по кардиопрофилю.\n\n" +
                "Классификация активности: покой, минимальная, умеренная и\n" +
                "высокая определяются по пульсу без каденса; ходьба и бег —\n" +
                "только с каденсом шагов (80–140 — ходьба, выше — бег);\n" +
                "силовая — без каденса по скачкам пульса ≥ 25 уд/мин (2.14.7,\n" +
                "обязательное условие: подход всегда разгоняет пульс) плюс\n" +
                "пила dHR/dt ≥ 1.2 уд/с при тишине либо рваный ритм от 55%\n" +
                "ЧССmax; ровный пульс без скачков силовой не считается;\n" +
                 "окна отдыха ≤ 3 мин после скачка — тоже силовая (блок\n" +
                 "непрерывный, 2.15.0).\n\n" +
                 "Калории (2.15.0): единая формула вживую и при сохранении —\n" +
                 "покой + (Keytel − покой) × фактор типа (силовая 0.55, прочие\n" +
                 "1.0); итог тренировки интегрируется мгновенной ставкой каждого\n" +
                 "замера, отображаемый ккал/мин сглажен (τ≈10 с). Умеренная:\n" +
                 "с движением — по пульсу; тихая при датчике на теле — 2.0 МЕТ;\n" +
                 "тихая по телефону (может лежать отдельно) — по пульсу с капом\n" +
                 "~5 ккал/мин.\n\nВерсия 2.15.0")
            .setPositiveButton("OK", null)
            .show().deepBlack()
    }

    // ── Экспорт / импорт данных ───────────────────────────────────────────────

    /** Один JSON: профиль, дни мониторинга, тренировки. */
    private fun buildExportJson(): JSONObject {
        val profile = UserPreferences(this).loadProfile()
        return JSONObject()
            .put("app", "KAS Pulse")
            .put("format", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("profile", JSONObject()
                .put("age", profile.age)
                .put("weight", profile.weightKg.toDouble())
                .put("height", profile.heightCm)
                .put("gender", profile.gender.name)
                .put("vo2max", profile.vo2max.toDouble())
                .put("sleepFrom", profile.sleepFromHour)
                .put("sleepTo", profile.sleepToHour))
            .put("days", MonitorStore.get(this).exportDays())
            .put("workouts", WorkoutStore(this).exportWorkouts())
    }

    private fun exportData(uri: Uri) {
        try {
            val json = buildExportJson().toString()
            contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            } ?: run {
                Toast.makeText(this, "Не удалось открыть файл", Toast.LENGTH_SHORT).show()
                return
            }
            val days = MonitorStore.get(this).snapshot().size
            val workouts = WorkoutStore(this).getAll().size
            Toast.makeText(this, "Экспорт: $days дн., $workouts тренировок", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось создать файл", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Объединение с текущими данными: профиль целиком, дни — по дате
     * (файл заменяет день), тренировки — добавляются отсутствующие.
     */
    private fun importData(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            if (text == null) {
                Toast.makeText(this, "Не удалось открыть файл", Toast.LENGTH_SHORT).show()
                return
            }
            val j = JSONObject(text)
            if (j.optString("app") != "KAS Pulse") throw IllegalArgumentException("bad format")

            var withProfile = false
            val profile = j.optJSONObject("profile")
            if (profile != null && profile.has("age")) {
                val gender = runCatching {
                    UserProfile.Gender.valueOf(profile.optString("gender", "MALE"))
                }.getOrDefault(UserProfile.Gender.MALE)
                // окно сна — c санити (старые файлы без полей → дефолты 22/11)
                val sf = profile.optInt("sleepFrom", UserProfile.DEFAULT_SLEEP_FROM)
                val st = profile.optInt("sleepTo", UserProfile.DEFAULT_SLEEP_TO)
                val sleepFrom = if (sf in 0..23 && sf != st) sf else UserProfile.DEFAULT_SLEEP_FROM
                val sleepTo = if (st in 0..23 && sf != st) st else UserProfile.DEFAULT_SLEEP_TO
                UserPreferences(this).saveProfile(
                    UserProfile(
                        age = profile.optInt("age", 30),
                        weightKg = profile.optDouble("weight", 70.0).toFloat(),
                        heightCm = profile.optInt("height", 170),
                        gender = gender,
                        vo2max = profile.optDouble("vo2max", 40.0).toFloat(),
                        sleepFromHour = sleepFrom,
                        sleepToHour = sleepTo
                    )
                )
                withProfile = true
            }
            val days = MonitorStore.get(this).importDays(j.optJSONArray("days") ?: JSONArray())
            val wos = WorkoutStore(this).importWorkouts(j.optJSONArray("workouts") ?: JSONArray())
            Toast.makeText(
                this,
                "Импортировано: $days дн., $wos тренировок" + (if (withProfile) ", профиль" else ""),
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось прочитать файл данных", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hasPermission(perm: String) =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
