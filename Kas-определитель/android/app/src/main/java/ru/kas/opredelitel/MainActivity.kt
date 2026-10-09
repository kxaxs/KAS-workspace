package ru.kas.opredelitel

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    private lateinit var permContainer: LinearLayout
    private lateinit var dbStats: TextView
    private lateinit var btnUpdate: MaterialButton
    private lateinit var updateStatus: TextView
    private lateinit var diagText: TextView
    private lateinit var diagCard: com.google.android.material.card.MaterialCardView

    /** Счётчик нажатий на заголовок — скрытое включение диагностики. */
    private var titleTaps = 0
    private var lastTitleTap = 0L

    private val statusViews = mutableMapOf<String, TextView>()

    /** Последний проверенный номер в национальном формате (10 цифр). */
    private var lastNational: String? = null

    private val runtimePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshStatus()
        }

    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshStatus()
        }

    private val contactsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            refreshStatus()
            if (ok) startScan()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        permContainer = findViewById(R.id.perm_container)
        dbStats = findViewById(R.id.db_stats)
        btnUpdate = findViewById(R.id.btn_update)
        updateStatus = findViewById(R.id.update_status)
        diagText = findViewById(R.id.diag_text)
        diagCard = findViewById(R.id.diag_card)
        diagCard.visibility =
            if (diagVisible()) android.view.View.VISIBLE else android.view.View.GONE

        findViewById<TextView>(R.id.app_version).text = "Версия ${AppInfo.version(this)}"

        findViewById<TextView>(R.id.app_title).setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - lastTitleTap > 2000) titleTaps = 0
            lastTitleTap = now
            titleTaps++
            if (titleTaps >= 5) {
                titleTaps = 0
                val v = !diagVisible()
                setDiagVisible(v)
                diagCard.visibility =
                    if (v) android.view.View.VISIBLE else android.view.View.GONE
                Toast.makeText(
                    this,
                    if (v) "Диагностика включена" else "Диагностика выключена",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val checkInput = findViewById<TextInputEditText>(R.id.check_input)
        val checkBtn = findViewById<MaterialButton>(R.id.check_btn)
        val checkResult = findViewById<LinearLayout>(R.id.check_result)
        val checkTitle = findViewById<TextView>(R.id.check_result_title)
        val checkDetail = findViewById<TextView>(R.id.check_result_detail)
        val checkNote = findViewById<TextView>(R.id.check_note)
        val overrideRow = findViewById<LinearLayout>(R.id.override_row)
        val overrideInput = findViewById<TextInputEditText>(R.id.override_input)
        val overrideSave = findViewById<MaterialButton>(R.id.override_save)

        buildPermRows()

        fun showResult(res: LookupResult?) {
            checkResult.visibility = LinearLayout.VISIBLE
            if (res != null) {
                checkTitle.text = res.title
                checkDetail.text = "${NumberDb.pretty(lastNational)} · ${res.kindLabel}"
                when {
                    res.overridden -> {
                        checkNote.text = "Оператор исправлен вами вручную (учёт переноса номера)"
                        checkNote.visibility = TextView.VISIBLE
                    }
                    res.fromCache -> {
                        checkNote.text = "Оператор уточнён онлайн-проверкой и сохранён в кэш. " +
                            "По диапазону реестра: ${res.rangeOperator}."
                        checkNote.visibility = TextView.VISIBLE
                    }
                    res.kind == "mobile" -> {
                        checkNote.text = "Оператор указан по диапазону реестра. При наличии сети " +
                            "онлайн-сверка выполняется автоматически. Если номер перенесён " +
                            "к другому оператору (MNP), сохраните поправку ниже."
                        checkNote.visibility = TextView.VISIBLE
                    }
                    else -> checkNote.visibility = TextView.GONE
                }
                if (lastNational != null && res.kind != "service") {
                    overrideInput.setText(NumberDb.getOverride(lastNational).orEmpty())
                    overrideRow.visibility = LinearLayout.VISIBLE
                } else {
                    overrideRow.visibility = LinearLayout.GONE
                }
            } else if (lastNational == null) {
                checkTitle.text = "Не российский номер"
                checkDetail.text = "Поддерживаются номера +7 / 8 и 10 цифр"
                checkNote.visibility = TextView.GONE
                overrideRow.visibility = LinearLayout.GONE
            } else {
                checkTitle.text = "Нет данных в реестре"
                checkDetail.text = NumberDb.pretty(lastNational)
                checkNote.visibility = TextView.GONE
                overrideRow.visibility = LinearLayout.GONE
            }
        }

        checkBtn.setOnClickListener {
            val raw = checkInput.text?.toString().orEmpty()
            lastNational = NumberDb.normalize(raw)
            showResult(NumberDb.lookup(raw))
            val national = lastNational
            if (national != null && OnlineChecker.netAvailable(this)) {
                Thread {
                    val on = OnlineChecker.check(national) ?: return@Thread
                    NumberDb.setCache(national, on.operator, on.region)
                    runOnUiThread { showResult(NumberDb.lookup(raw)) }
                }.start()
            }
        }

        overrideSave.setOnClickListener {
            val national = lastNational ?: return@setOnClickListener
            val op = overrideInput.text?.toString()?.trim().orEmpty()
            NumberDb.setOverride(national, op)
            Toast.makeText(
                this,
                if (op.isEmpty()) "Поправка удалена" else "Поправка сохранена: $op",
                Toast.LENGTH_SHORT
            ).show()
            showResult(NumberDb.lookup(national))
        }

        findViewById<MaterialButton>(R.id.btn_test_display).setOnClickListener {
            val fake = LookupResult("МТС", "Москва и Московская область", "mobile")
            // тест = тот же канал, что и звонок: оверлей-окно размером с карточку,
            // живёт 6 секунд и не трогает ввод остального экрана
            CallOverlay.show(
                this, fake.title, "+7 (916) 000-00-00", fake.kindLabel,
                force = true, forCall = true, timeoutMs = 6_000
            )
        }

        findViewById<MaterialButton>(R.id.btn_realme_perm).setOnClickListener { openRealmePerms() }
        findViewById<MaterialButton>(R.id.btn_notif_lock).setOnClickListener {
            try {
                startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                )
            } catch (e: Exception) {
                try {
                    startActivity(
                        Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:$packageName")
                        )
                    )
                } catch (e2: Exception) {
                    EventLog.log(this, "настройки уведомлений не открылись: ${e2.message}")
                }
            }
        }

        findViewById<MaterialButton>(R.id.btn_card_pos).setOnClickListener {
            val modes = arrayOf(CardPos.TOP, CardPos.CENTER, CardPos.BOTTOM, CardPos.CUSTOM)
            val names = arrayOf("Сверху", "По центру", "Снизу", "Задать вручную (перетащить)")
            val checked = modes.indexOf(CardPos.mode(this)).coerceAtLeast(0)
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Позиция карточки на экране")
                .setSingleChoiceItems(names, checked) { dlg, which ->
                    dlg.dismiss()
                    val m = modes[which]
                    if (m == CardPos.CUSTOM) {
                        CallOverlay.showSetup(this)
                    } else {
                        CardPos.set(this, m, 0f)
                        val fake = LookupResult("МТС", "Москва и Московская область", "mobile")
                        CallOverlay.show(
                            this, fake.title, "+7 (916) 000-00-00", fake.kindLabel, force = true
                        )
                    }
                }
                .show()
        }

        // Прозрачность убрана совсем: стопка из 6 слоёв даёт ≈98–99% плотности
        // даже при умножении альфы композитором ColorOS, настройка не нужна.

        findViewById<MaterialButton>(R.id.btn_scan_contacts).setOnClickListener {
            if (granted(Manifest.permission.READ_CONTACTS)) startScan()
            else contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
        }

        findViewById<MaterialButton>(R.id.btn_diag_clear).setOnClickListener {
            EventLog.clear(this)
            refreshDiag()
        }

        findViewById<MaterialButton>(R.id.btn_journal).setOnClickListener {
            startActivity(Intent(this, CallLogActivity::class.java))
        }

        btnUpdate.setOnClickListener {
            btnUpdate.isEnabled = false
            updateStatus.visibility = TextView.VISIBLE
            updateStatus.text = "Подготовка…"
            DbUpdater.run(this, object : DbUpdater.Callback {
                override fun onProgress(message: String) =
                    runOnUiThread { updateStatus.text = message }

                override fun onSuccess(ranges: Int, codes: Int) = runOnUiThread {
                    updateStatus.text = "Готово: $ranges диапазонов, $codes кодов обновлено"
                    btnUpdate.isEnabled = true
                    refreshDbStats()
                    Toast.makeText(this@MainActivity, "База обновлена", Toast.LENGTH_SHORT).show()
                }

                override fun onError(message: String) = runOnUiThread {
                    updateStatus.text = "Ошибка: $message"
                    btnUpdate.isEnabled = true
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshDbStats()
        refreshDiag()
    }

    private fun refreshDiag() {
        val lines = EventLog.get(this)
        diagText.text = if (lines.isEmpty()) {
            "Событий пока нет. Нажмите «Проверить показ» или примите тестовый звонок — " +
                "здесь появится цепочка событий."
        } else {
            lines.joinToString("\n")
        }
    }

    private fun diagVisible(): Boolean =
        getSharedPreferences("diag", MODE_PRIVATE).getBoolean("visible", false)

    private fun setDiagVisible(v: Boolean) {
        getSharedPreferences("diag", MODE_PRIVATE).edit().putBoolean("visible", v).apply()
    }

    /** Сканирование контактов на актуальность оператора. */
    private fun startScan() {
        val btn = findViewById<MaterialButton>(R.id.btn_scan_contacts)
        val status = findViewById<TextView>(R.id.scan_status)
        btn.isEnabled = false
        status.visibility = TextView.VISIBLE
        status.text = "Запуск…"
        ContactScanner.scan(
            this,
            onProgress = { m -> runOnUiThread { status.text = m } },
            onDone = { s ->
                runOnUiThread {
                    btn.isEnabled = true
                    status.text = "Сканирование завершено"
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Сканирование контактов")
                        .setMessage(s)
                        .setPositiveButton("ОК", null)
                        .show()
                }
            }
        )
    }

    /** Страница особых разрешений ColorOS/realme UI (автозапуск, окна в фоне). */
    private fun openRealmePerms() {
        val candidates = listOf(
            android.content.ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            ),
            android.content.ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.PermissionTopActivity"
            )
        )
        for (c in candidates) {
            try {
                settingsLauncher.launch(Intent().setComponent(c))
                return
            } catch (e: Exception) {
                // пробуем следующий вариант
            }
        }
        openAppSettings()
    }

    private fun buildPermRows() {
        addRow("phone", "Телефон и журнал звонков") {
            runtimePermLauncher.launch(
                arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG)
            )
        }
        addRow("notif", "Уведомления") {
            if (Build.VERSION.SDK_INT >= 33)
                runtimePermLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            else
                openAppSettings()
        }
        addRow("overlay", "Карточка поверх экрана звонка") {
            settingsLauncher.launch(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
        addRow("notifset", "Баннеры уведомлений") {
            try {
                settingsLauncher.launch(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            } catch (e: Exception) {
                openAppSettings()
            }
        }
        addRow("contacts", "Контакты (сканирование)") {
            runtimePermLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
        }
        addRow("battery", "Без оптимизации батареи") {
            try {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (e: Exception) {
                openAppSettings()
            }
        }
    }

    private fun addRow(key: String, label: String, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val labelTv = TextView(this).apply {
            text = label
            setTextColor(ContextCompat.getColor(context, R.color.text_main))
            textSize = 14f
        }
        val statusTv = TextView(this).apply {
            textSize = 12f
        }
        textCol.addView(labelTv)
        textCol.addView(statusTv)

        val btn = MaterialButton(this).apply {
            text = "Включить"
            textSize = 12f
            setOnClickListener { onClick() }
        }
        val blp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        blp.marginStart = dp(8)
        row.addView(textCol)
        row.addView(btn, blp)
        permContainer.addView(row)

        statusViews[key] = statusTv
    }

    private fun refreshStatus() {
        setStatus("phone", granted(Manifest.permission.READ_PHONE_STATE) &&
            granted(Manifest.permission.READ_CALL_LOG))
        setStatus("notif", Notifier.canPost(this))
        setStatus("overlay", Settings.canDrawOverlays(this))
        setStatus("contacts", granted(Manifest.permission.READ_CONTACTS))
        statusViews["notifset"]?.apply {
            text = "включите «Баннеры» / «Плавающие уведомления»"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
        }
        setStatus("battery", ignoringBattery())
    }

    private fun setStatus(key: String, ok: Boolean) {
        val tv = statusViews[key] ?: return
        tv.text = if (ok) "✓ включено" else "✗ не включено"
        tv.setTextColor(
            ContextCompat.getColor(this, if (ok) R.color.ok else R.color.warn)
        )
    }

    private fun granted(perm: String): Boolean =
        ContextCompat.checkSelfPermission(this, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun ignoringBattery(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openAppSettings() {
        settingsLauncher.launch(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }

    private fun refreshDbStats() {
        val s = NumberDb.stats()
        dbStats.text = s.entries.joinToString("\n") { "${it.key}: ${it.value}" }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
