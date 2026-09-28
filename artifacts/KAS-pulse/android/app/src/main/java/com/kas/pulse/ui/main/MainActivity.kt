package com.kas.pulse.ui.main

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.kas.pulse.R
import com.kas.pulse.ble.HeartRateHub
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.prefs.AutosaveStore
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.databinding.ActivityMainBinding
import com.kas.pulse.ui.common.deepBlack
import com.kas.pulse.service.BootWatchdogService
import com.kas.pulse.service.MonitorService
import com.kas.pulse.ui.monitor.MonitoringActivity
import com.kas.pulse.ui.profile.ProfileActivity
import com.kas.pulse.ui.settings.SettingsActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), HeartRateHub.Listener {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private lateinit var prefs: UserPreferences

    // ── Звуковое/голосовое предупреждение о выходе за порог пульса ────────────
    private var toneGenerator: ToneGenerator? = null
    private var lastAlarmBeepMs: Long = 0L
    private val beepHandler = Handler(Looper.getMainLooper())

    // Синтез речи (TTS): голос «пульс выше 150» / «пульс ниже 110» по порогам.
    // Работает оффлайн через системный движок; при недоступности — откат на сигнал.
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    // ── Уведомление о тренировке в строке состояния ───────────────────────────
    private var notifRunnable: Runnable? = null

    // ── Wakelock режима тренировки (CPU не спит, пока идёт запись) ────────────
    private var wakeLock: PowerManager.WakeLock? = null

    // ── Выход только по двойному «Назад» ──────────────────────────────────────
    // Первый «Назад» со страницы «Тренировка» — возврат на главный экран.
    // С главного: одиночный свайп/нажатие показывает подсказку, повторный
    // в течение 2 секунд закрывает приложение. Диалоги закрываются обычным
    // «Назад» и до этой логики не доходят.
    private var backPressedAt = 0L

    private val doubleBackCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (binding.pager.currentItem != SCREEN_MAIN) {
                binding.pager.currentItem = SCREEN_MAIN
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (now - backPressedAt < EXIT_CONFIRM_MS) {
                finishAffinity()
            } else {
                backPressedAt = now
                val active = viewModel.isWorkoutActive.value == true
                Toast.makeText(
                    this@MainActivity,
                    if (active) "Тренировка ещё идёт — нажмите «Назад» ещё раз для выхода"
                    else "Нажмите «Назад» ещё раз для выхода",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // ── Settings activity result ──────────────────────────────────────────────
    // Подключением управляет HeartRateHub (единый BLE-канал приложения; см.
    // MonitorService для постоянного мониторинга). Экран настроек (и
    // запускаемые им профиль/поиск) возвращают команды через результат:
    //   RESULT_CONNECT    — выбран датчик (BluetoothDevice в EXTRA_DEVICE)
    //   RESULT_DISCONNECT — отключить текущий датчик
    // После возврата профиль перечитывается из SharedPreferences.
    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        when (result.resultCode) {
            SettingsActivity.RESULT_CONNECT -> {
                val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    result.data?.getParcelableExtra(SettingsActivity.EXTRA_DEVICE,
                        BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    result.data?.getParcelableExtra(SettingsActivity.EXTRA_DEVICE)
                }
                device?.let {
                    prefs.saveLastDeviceAddress(it.address)
                    // selectDevice() запускает наблюдателя selectedDevice,
                    // который вызывает connectToDevice() — одно подключение.
                    viewModel.selectDevice(it)
                }
            }
            SettingsActivity.RESULT_DISCONNECT -> {
                HeartRateHub.disconnect()
            }
        }
        loadProfile()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Инициализация TTS для голосовых предупреждений
        initTts()

        // Уведомление в строке состояния во время тренировки + wakelock:
        // режим тренировки снимает энергосберегающие фильтры (акселерометр
        // игровой частоты, аналитика 1 Гц) — CPU не должен спать, пока
        // тренировка идёт; foreground-уведомление держит процесс живым
        createWorkoutNotificationChannel()
        viewModel.isWorkoutActive.observe(this) { active ->
            if (active) {
                ensureNotificationPermission()
                acquireWorkoutWakeLock()
                startNotificationTicker()
                updateWorkoutNotification()
            } else {
                releaseWorkoutWakeLock()
                stopNotificationTicker()
                cancelWorkoutNotification()
            }
        }

        prefs = UserPreferences(this)

        // BLE: активность — слушатель общего соединения приложения
        HeartRateHub.addListener(this)

        // Пороги предупреждений по зонам (сохраняются между запусками)
        viewModel.setZoneAlerts(prefs.loadZoneAlerts())

        // Две страницы: Главный → Тренировка (переключение свайпом влево/вправо)
        binding.pager.adapter = ScreenPagerAdapter(this)
        binding.pager.offscreenPageLimit = 1

        // Выход из приложения — только двойное «Назад»
        onBackPressedDispatcher.addCallback(this, doubleBackCallback)

        binding.ivSettings.setOnClickListener { openSettings() }

        // Кнопка «Мониторинг» в заголовке → окно со сводкой дня и активностями
        binding.btnMonitoring.setOnClickListener {
            startActivity(Intent(this, MonitoringActivity::class.java))
        }

        viewModel.errorMessage.observe(this) { err ->
            err?.let {
                Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
                viewModel.clearError()
            }
        }

        viewModel.selectedDevice.observe(this) { device ->
            device?.let { connectToDevice() }
        }

        if (!prefs.isProfileSetup()) {
            // Первый запуск: сразу анкета профиля
            settingsLauncher.launch(Intent(this, ProfileActivity::class.java))
        } else {
            loadProfile()
            // Загрузочный сторож (2.14.4) мог подключить датчик до открытия
            // окна — синхронизируем состояние вместо переподключения
            if (HeartRateHub.state == HeartRateHub.State.CONNECTED) {
                viewModel.setConnected(HeartRateHub.deviceName)
                viewModel.setBatteryLevel(HeartRateHub.batteryLevel)
                MonitorService.ensureStarted(this)
            } else {
                // Автоподключение к последнему датчику
                maybeAutoConnect()
            }
            // Незавершённая тренировка (сбой/перезагрузка) — предложить восстановить
            maybeOfferRestoreWorkout()
        }
    }

    private fun loadProfile() {
        viewModel.setProfile(prefs.loadProfile())
    }

    override fun onResume() {
        super.onResume()
        // Тумблер мониторинга могли переключить в настройках
        updateMonDot()
        // Повтор после запрещённого фонового старта (Android 12+): соединение
        // могло завершиться, пока приложение было в фоне — сервис не поднялся,
        // поднимаем сейчас (ensureStarted сама проверяет условия, 2.14.4)
        MonitorService.ensureStarted(this)
    }

    /** Точка-индикатор кнопки «Мониторинг»: зелёная, пока запись идёт. */
    private fun updateMonDot() {
        val active = prefs.isMonitoringEnabled() &&
            HeartRateHub.state == HeartRateHub.State.CONNECTED
        binding.viewMonDot.backgroundTintList = ColorStateList.valueOf(
            if (active) 0xFF1DE9B6.toInt() else 0xFF5C6370.toInt()
        )
    }

    override fun onStop() {
        super.onStop()
        // Запись мониторинга на диск при уходе из приложения
        MonitorStore.get(this).flush()
    }

    // ── Восстановление незавершённой тренировки ───────────────────────────────
    /** Предложение восстановить тренировку, прерванную сбоем или перезагрузкой. */
    private fun maybeOfferRestoreWorkout() {
        val restored = viewModel.peekAutosave() ?: return
        val started = SimpleDateFormat("d MMMM, HH:mm", Locale("ru", "RU"))
            .format(Date(restored.startMs))
        val avg = if (restored.sampleCount > 0) {
            Math.round(restored.avgHeartRate).toInt()
        } else 0
        AlertDialog.Builder(this)
            .setTitle("Незавершённая тренировка")
            .setMessage(
                "Найдена тренировка от $started.\n\n" +
                    "⏱ Чистое время: ${formatNotifDuration(restored.activeDurationMs)}\n" +
                    "❤ Средний пульс: ${if (avg > 0) "$avg уд/мин" else "нет данных"}\n" +
                    "🔥 Калории: ${String.format(Locale.ROOT, "%.1f", restored.totalCalories)} ккал" +
                    (if (restored.wasPaused) "\n⏸ Была на паузе" else "") +
                    "\n\nВосстановить и продолжить, сохранить в историю или удалить?"
            )
            .setCancelable(false)
            .setPositiveButton("Восстановить") { _, _ ->
                viewModel.restoreAutosave(restored)
                Toast.makeText(this, "Тренировка восстановлена", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Сохранить") { _, _ ->
                saveUnfinishedToHistory(restored)
            }
            .setNegativeButton("Удалить") { _, _ ->
                viewModel.discardAutosave()
            }
            .show().deepBlack()
    }

    /**
     * Сохранение незавершённой тренировки в историю — как завершённую
     * в момент сбоя (последняя известная точка).
     */
    private fun saveUnfinishedToHistory(restored: AutosaveStore.Restored) {
        val store = WorkoutStore(this)
        val hasSamples = restored.samples.isNotEmpty()
        val name = "Тренировка " + SimpleDateFormat("dd.MM", Locale("ru", "RU"))
            .format(Date(restored.startMs))
        store.save(
            SavedWorkout(
                name = name,
                startMs = restored.startMs,
                endMs = restored.lastKnownMs,
                durationMs = restored.activeDurationMs,
                minHr = if (hasSamples && restored.minHeartRate in 30..250) {
                    restored.minHeartRate
                } else 0,
                maxHr = if (hasSamples) restored.maxHeartRate else 0,
                avgHr = if (restored.sampleCount > 0) restored.avgHeartRate.roundToInt() else 0,
                calories = restored.totalCalories,
                samples = SaveWorkoutDialog.downsample(
                    restored.samples, SaveWorkoutDialog.MAX_CHART_POINTS
                )
            )
        )
        viewModel.discardAutosave()
        viewModel.onHistoryChanged()
        Toast.makeText(this, "Тренировка сохранена в историю", Toast.LENGTH_SHORT).show()
    }

    // ── Settings ──────────────────────────────────────────────────────────────
    private fun openSettings() {
        val state = viewModel.connectionState.value ?: ConnectionState.DISCONNECTED
        val intent = Intent(this, SettingsActivity::class.java).apply {
            putExtra(SettingsActivity.EXTRA_STATE, state.name)
            putExtra(SettingsActivity.EXTRA_DEVICE_NAME,
                viewModel.connectedDeviceName.value ?: "")
        }
        settingsLauncher.launch(intent)
    }

    // ── BLE connection ────────────────────────────────────────────────────────
    private fun connectToDevice() {
        val device = viewModel.selectedDevice.value ?: return
        // Приложение перехватывает соединение: загрузочный сторож (если ещё
        // ждёт датчик после перезагрузки) отступает, не трогая хаб (2.14.4)
        BootWatchdogService.stop(this)
        // HeartRateHub закрывает предыдущее соединение сам
        HeartRateHub.connect(this, device)
    }

    /**
     * Автоподключение к датчику из прошлой сессии (адрес в SharedPreferences).
     * Тихо пропускается, если нет разрешений или Bluetooth выключен —
     * подключиться можно вручную через ⚙ Настройки.
     */
    private fun maybeAutoConnect() {
        val address = prefs.loadLastDeviceAddress() ?: return
        if (viewModel.connectionState.value != ConnectionState.DISCONNECTED) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        ) return

        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return

        try {
            val device = adapter.getRemoteDevice(address)
            viewModel.selectDevice(device) // наблюдатель вызовет connectToDevice()
        } catch (e: IllegalArgumentException) {
            // Некорректный сохранённый MAC — забываем и подключаемся вручную
            prefs.clearLastDeviceAddress()
        }
    }

    // ── HeartRateHub.Listener (колбеки BLE, поток Binder) ──────────────────────

    /** Предупреждение о низком заряде датчика — один раз на подключение. */
    private var lowBatteryWarned = false

    override fun onHubConnecting() = runOnUiThread {
        viewModel.setConnecting()
    }

    override fun onHubConnected(deviceName: String) = runOnUiThread {
        viewModel.setConnected(deviceName)
        viewModel.setBatteryLevel(null)   // придёт после чтения Battery Service
        lowBatteryWarned = false
        updateMonDot()
        // Каскад движения: разрешение на шагомер запрашиваем заранее —
        // провайдер телефона включится сразу с нужным источником
        ensureActivityRecognitionPermission()
        // Постоянный мониторинг: сервис держит соединение живым
        // даже после закрытия приложения
        MonitorService.ensureStarted(this)
    }

    override fun onHubDisconnected() = runOnUiThread {
        viewModel.setDisconnected()
        viewModel.setBatteryLevel(null)
        updateMonDot()
        MonitorService.stop(this)
        if (viewModel.isWorkoutActive.value == true) {
            Toast.makeText(this, "Датчик отключился", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onHubBattery(level: Int) = runOnUiThread {
        viewModel.setBatteryLevel(level)
        if (level in 1..15 && !lowBatteryWarned) {
            lowBatteryWarned = true
            Toast.makeText(this, "Батарея датчика на исходе: $level%", Toast.LENGTH_LONG).show()
        }
    }

    override fun onHubHeartRate(bpm: Int) {
        viewModel.onHeartRateReceived(bpm)
        // Звуковое предупреждение при достижении порога зоны
        if (viewModel.isAlarmActive(bpm)) {
            runOnUiThread { maybeAlarmAnnounce(bpm) }
        }
        // Порог «норма»: пульс снизился к значению — «Пульс в норме»
        if (viewModel.onNormChecked(bpm)) {
            runOnUiThread { speakAlarmPhrase("Пульс в норме") }
        }
    }

    override fun onHubError(message: String) = runOnUiThread {
        viewModel.setError(message)
    }

    /**
     * Предупреждение при выходе пульса за порог, не чаще раза в 10 секунд.
     * Голосовое сообщение по сработавшему порогу — «пульс выше 150» /
     * «пульс ниже 110» (проговаривается значение установленного порога)
     * через системный TTS; если движок недоступен — тройной длинный сигнал.
     * Поток — уведомлений на максимуме громкости.
     */
    private fun maybeAlarmAnnounce(bpm: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAlarmBeepMs < ALARM_BEEP_INTERVAL_MS) return
        lastAlarmBeepMs = now

        // Фраза по сработавшему порогу с его значением
        val alert = viewModel.alarmFor(bpm)
        val phrase = when {
            alert == null -> null
            alert.isMax -> "пульс выше ${alert.bpm}"
            else -> "пульс ниже ${alert.bpm}"
        }
        if (phrase != null) speakAlarmPhrase(phrase)
    }

    /**
     * Произнести фразу голосом через системный TTS (поток уведомлений,
     * максимальная громкость); если движок недоступен — тройной сигнал.
     */
    private fun speakAlarmPhrase(phrase: String) {
        setNotifStreamMaxVolume()
        if (ttsReady) {
            try {
                tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "kas_alarm")
                return
            } catch (_: RuntimeException) {
                // TTS сломался — ниже откат на звуковой сигнал
            }
        }
        alarmBeep()
    }

    /** Громкость потока уведомлений — на максимум. */
    private fun setNotifStreamMaxVolume() {
        try {
            val audio = getSystemService(AUDIO_SERVICE) as AudioManager
            audio.setStreamVolume(
                AudioManager.STREAM_NOTIFICATION,
                audio.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION),
                0
            )
        } catch (_: RuntimeException) {
            // Громкость не регулируется — не критично
        }
    }

    /** Резервный звуковой сигнал: тройной длинный тон (поток уведомлений). */
    private fun alarmBeep() {
        try {
            if (toneGenerator == null) {
                // volume = 100 — максимум ToneGenerator
                toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
            }
            // Тройной длинный сигнал (~2,3 с)
            for (i in 0 until 3) {
                beepHandler.postDelayed({
                    try {
                        toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 700)
                    } catch (_: IllegalStateException) {
                        // ToneGenerator уже освобождён — игнорируем
                    }
                }, i * 800L)
            }
        } catch (e: RuntimeException) {
            // Аудиосистема недоступна (нет аудиовыхода и т.п.) — тихо пропускаем
            toneGenerator = null
        }
    }

    /** Синтезатор речи: русский язык + вывод на поток уведомлений. */
    private fun initTts() {
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                try {
                    val result = tts?.setLanguage(Locale("ru", "RU"))
                    ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                        result != TextToSpeech.LANG_NOT_SUPPORTED
                    // Речь на потоке уведомлений — максимальная громкость
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                } catch (_: RuntimeException) {
                    ttsReady = false
                }
            } else {
                ttsReady = false
            }
        }
    }

    private fun hasPermission(perm: String) =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        super.onDestroy()
        beepHandler.removeCallbacksAndMessages(null)
        notifRunnable = null
        cancelWorkoutNotification()
        toneGenerator?.release()
        toneGenerator = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: RuntimeException) {
            // TTS уже освобождён
        }
        tts = null
        // BLE: пока включён постоянный мониторинг, соединение живёт в сервисе;
        // иначе — освобождаем вместе с активностью
        HeartRateHub.removeListener(this)
        MonitorStore.get(this).flush()
        releaseWorkoutWakeLock()   // страховка: активность умирает — держатель отпускаем
        if (!prefs.isMonitoringEnabled()) {
            HeartRateHub.release()
        }
    }

    // ── Уведомление о тренировке (строка состояния) ───────────────────────────

    private fun createWorkoutNotificationChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID, "Тренировка", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Ход тренировки: время, пульс и калории"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    /** Android 13+: разрешение на уведомления запрашивается при старте тренировки. */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQ_POST_NOTIFICATIONS
            )
        }
    }

    /**
     * Android 10+: разрешение на физическую активность (шагомер) —
     * запрашивается при подключении датчика, чтобы каскад движения
     * мог читать системный TYPE_STEP_COUNTER. Отказ не критичен:
     * фон падает на пакетный акселерометр, тренировка — работает.
     */
    private fun ensureActivityRecognitionPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.ACTIVITY_RECOGNITION),
                REQ_ACTIVITY_RECOGNITION
            )
        }
    }

    /** Wakelock на время тренировки: аналитика 1 Гц не должна усыхать. */
    private fun acquireWorkoutWakeLock() {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kasPulse:workout").apply {
                setReferenceCounted(false)
                acquire(WAKELOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            // страховка: тренировка важнее блокировки CPU — даже без wakelock
            // foreground-уведомление продолжает держать процесс живым
            wakeLock = null
        }
    }

    private fun releaseWorkoutWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    /** Обновление уведомления раз в секунду, пока идёт тренировка. */
    private fun startNotificationTicker() {
        if (notifRunnable != null) return
        notifRunnable = object : Runnable {
            override fun run() {
                updateWorkoutNotification()
                beepHandler.postDelayed(this, 1000L)
            }
        }
        beepHandler.post(notifRunnable!!)
    }

    private fun stopNotificationTicker() {
        notifRunnable?.let { beepHandler.removeCallbacks(it) }
        notifRunnable = null
    }

    private fun cancelWorkoutNotification() {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_ID)
    }

    /**
     * Постоянное уведомление с ходом тренировки: чистое время, текущий пульс,
     * сожжённые калории и текущий расход ккал/мин. Пауза отмечается в заголовке.
     */
    private fun updateWorkoutNotification() {
        if (viewModel.isWorkoutActive.value != true) return
        // Android 13+ без разрешения уведомления не показываем
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val duration = viewModel.elapsedActiveMs()
        val bpm = viewModel.currentHeartRate.value ?: 0
        val kcal = viewModel.totalCalories.value ?: 0.0
        val kcalPerMin = viewModel.currentCaloriesPerMin.value ?: 0.0
        val paused = viewModel.isWorkoutPaused.value == true

        val text = "⏱ ${formatNotifDuration(duration)} · " +
            "❤ ${if (bpm > 0) "$bpm уд/мин" else "--"} · " +
            "🔥 ${String.format(Locale.ROOT, "%.1f", kcal)} ккал · " +
            "⚡ ${if (bpm > 0) String.format(Locale.ROOT, "%.1f", kcalPerMin) else "--"} ккал/мин"

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle("KAS Pulse — тренировка" + if (paused) " (пауза)" else "")
            .setContentText(text)
            .setOngoing(true)          // нельзя смахнуть, пока идёт тренировка
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, notif)
    }

    private fun formatNotifDuration(ms: Long): String {
        val h = java.util.concurrent.TimeUnit.MILLISECONDS.toHours(ms)
        val m = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(ms) % 60
        val s = java.util.concurrent.TimeUnit.MILLISECONDS.toSeconds(ms) % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    }

    companion object {
        const val SCREEN_MAIN = 0
        const val SCREEN_WORKOUT = 1
        private const val ALARM_BEEP_INTERVAL_MS = 10_000L
        private const val EXIT_CONFIRM_MS = 2_000L   // окно двойного «Назад»
        private const val NOTIF_ID = 1
        private const val CHANNEL_ID = "workout"
        private const val REQ_POST_NOTIFICATIONS = 11
        private const val REQ_ACTIVITY_RECOGNITION = 12
        /** Wakelock берётся с запасом и снимается при остановке тренировки. */
        private const val WAKELOCK_TIMEOUT_MS = 6 * 3600_000L
    }
}

/**
 * Страницы главного экрана (листаются свайпом):
 * 0 — Главный, 1 — Тренировка (зоны, пауза, остановка).
 */
class ScreenPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {
    override fun getItemCount() = 2
    override fun createFragment(position: Int): Fragment = when (position) {
        MainActivity.SCREEN_MAIN -> MainFragment()
        else -> WorkoutFragment()
    }
}
