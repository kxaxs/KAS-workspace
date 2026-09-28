package com.kas.pulse.ui.main

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.kas.pulse.ble.MotionSourceManager
import com.kas.pulse.data.model.HeartRateSample
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutSession
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.data.model.ZoneAlert
import com.kas.pulse.data.monitor.MonitorStore
import com.kas.pulse.data.monitor.PersonalModel
import com.kas.pulse.data.prefs.AutosaveStore
import com.kas.pulse.data.prefs.ReadinessTestStore
import com.kas.pulse.data.prefs.UserPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    // ── Автосохранение незавершённой тренировки ───────────────────────────────
    // Снимок пишется каждые 15 секунд и на каждой смене состояния (старт,
    // пауза, продолжение). Страховка от внезапного завершения приложения,
    // перезагрузки или зависания телефона: при следующем запуске тренировку
    // можно восстановить. При штатной остановке слот очищается.
    private val autosaveStore = AutosaveStore(app)
    private val autosaveHandler = Handler(Looper.getMainLooper())
    private var autosaveRunnable: Runnable? = null

    /** Незавершённая тренировка из автосохранения (для предложения восстановления). */
    fun peekAutosave(): AutosaveStore.Restored? = autosaveStore.load()

    /** Восстановление после сбоя: время «мёртвого» промежутка не считается. */
    fun restoreAutosave(r: AutosaveStore.Restored) {
        val now = System.currentTimeMillis()
        val gap = (now - r.lastKnownMs).coerceAtLeast(0L)
        val session = WorkoutSession(startTimeMs = r.startMs)
        session.pausedTotalMs = r.pausedTotalMs + gap
        session.totalCalories = r.totalCalories
        session.avgHeartRate = r.avgHeartRate
        session.maxHeartRate = r.maxHeartRate
        session.minHeartRate = if (r.minHeartRate in 30..250) r.minHeartRate else Int.MAX_VALUE
        session.sampleCount = r.sampleCount
        // Спец-аналитика движения переживает сбой: каденс — среднее
        // восстанавливается, шаги продолжаются с места сбоя
        session.presetType = r.presetType
        session.restoreMotion(r.steps, r.stepAcc, r.cadSum, r.cadCount)
        r.samples.forEach { session.samples.add(it) }
        if (r.wasPaused) session.pauseStartedAtMs = now   // пауза продолжается

        activeSession = session
        lastSampleTime = now
        // Тренировка продолжается — режим WORKOUT восстанавливается сразу
        // (р.startMs — начало, каденс копится дальше)
        _workoutPreset.value = r.presetType
        MotionSourceManager.setWorkoutMode(getApplication<Application>(), true, session.startTimeMs)
        attachRscStepSink()
        // Состояние алгоритма калорий (EMA) — продолжается с места сбоя
        calEmaHr = if (r.calEmaHr > 0.0) r.calEmaHr else r.avgHeartRate
        calEmaInstability = r.calEmaInstability
        calPrevBpm = r.samples.lastOrNull()?.bpm ?: 0
        calPrevSampleMs = now
        _totalCalories.value = r.totalCalories
        _zoneTimesMs.value = r.zoneTimesMs.copyOf()
        _isWorkoutPaused.value = r.wasPaused
        _isWorkoutActive.value = true
        _session.value = session
        startAutosaveTicker()
    }

    /**
     * Тренировка завершена: слот автосохранения очищается, пороги
     * предупреждений по зонам (они действуют в рамках одной тренировки)
     * сбрасываются — в том числе в настройках.
     */
    fun discardAutosave() {
        stopAutosaveTicker()
        autosaveStore.clear()
        _zoneAlerts.value = arrayOfNulls(5)
        UserPreferences(getApplication<Application>()).saveZoneAlerts(arrayOfNulls(5))
    }

    private fun writeAutosave() {
        val s = activeSession ?: return
        autosaveStore.save(
            s, _zoneTimesMs.value ?: LongArray(5),
            calEmaHr, calEmaInstability
        )
    }

    private fun startAutosaveTicker() {
        stopAutosaveTicker()
        writeAutosave()   // сразу: пометить наличие живой тренировки
        val r = object : Runnable {
            override fun run() {
                if (activeSession == null) return
                writeAutosave()
                autosaveHandler.postDelayed(this, AUTOSAVE_INTERVAL_MS)
            }
        }
        autosaveRunnable = r
        autosaveHandler.postDelayed(r, AUTOSAVE_INTERVAL_MS)
    }

    private fun stopAutosaveTicker() {
        autosaveRunnable?.let { autosaveHandler.removeCallbacks(it) }
        autosaveRunnable = null
    }

    override fun onCleared() {
        stopAutosaveTicker()
        super.onCleared()
    }


    // ── User profile ──────────────────────────────────────────────────────────
    private val _profile = MutableLiveData<UserProfile>()
    val profile: LiveData<UserProfile> = _profile

    fun setProfile(profile: UserProfile) {
        _profile.value = profile
    }

    // ── BLE connection state ──────────────────────────────────────────────────
    private val _connectionState = MutableLiveData(ConnectionState.DISCONNECTED)
    val connectionState: LiveData<ConnectionState> = _connectionState

    private val _connectedDeviceName = MutableLiveData<String>()
    val connectedDeviceName: LiveData<String> = _connectedDeviceName

    fun setConnecting() { _connectionState.postValue(ConnectionState.CONNECTING) }
    fun setConnected(name: String) {
        _connectionState.postValue(ConnectionState.CONNECTED)
        _connectedDeviceName.postValue(name)
    }
    fun setDisconnected() {
        _connectionState.postValue(ConnectionState.DISCONNECTED)
        _connectedDeviceName.postValue("")
    }

    // ── Заряд датчика (Battery Service 0x180F; null = датчик не отдаёт) ──────
    private val _batteryLevel = MutableLiveData<Int?>(null)
    val batteryLevel: LiveData<Int?> = _batteryLevel

    fun setBatteryLevel(level: Int?) { _batteryLevel.postValue(level) }

    // ── Error messages ────────────────────────────────────────────────────────
    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    fun setError(msg: String) { _errorMessage.postValue(msg) }
    fun clearError() { _errorMessage.postValue(null) }

    // ── Heart rate ────────────────────────────────────────────────────────────
    private val _currentHeartRate = MutableLiveData(0)
    val currentHeartRate: LiveData<Int> = _currentHeartRate

    // ── Workout session ───────────────────────────────────────────────────────
    private val _session = MutableLiveData<WorkoutSession?>()
    val session: LiveData<WorkoutSession?> = _session

    private val _isWorkoutActive = MutableLiveData(false)
    val isWorkoutActive: LiveData<Boolean> = _isWorkoutActive

    // ── История тренировок: версия списка (растёт после каждого сохранения) ──
    private val _historyVersion = MutableLiveData(0)
    val historyVersion: LiveData<Int> = _historyVersion

    fun onHistoryChanged() {
        _historyVersion.value = (_historyVersion.value ?: 0) + 1
    }

    private val _isWorkoutPaused = MutableLiveData(false)
    val isWorkoutPaused: LiveData<Boolean> = _isWorkoutPaused

    private val _currentCaloriesPerMin = MutableLiveData(0.0)
    val currentCaloriesPerMin: LiveData<Double> = _currentCaloriesPerMin

    private val _totalCalories = MutableLiveData(0.0)
    val totalCalories: LiveData<Double> = _totalCalories

    // ── Zone times (экран тренировки): индекс 0..4 = ЗОНА 1..5 ────────────────
    private val _zoneTimesMs = MutableLiveData<LongArray>(LongArray(5))
    val zoneTimesMs: LiveData<LongArray> = _zoneTimesMs

    // ── Пороги звуковых предупреждений по зонам (индекс 0..4 = ЗОНА 1..5) ─────
    private val _zoneAlerts = MutableLiveData<Array<ZoneAlert?>>(arrayOfNulls(5))
    val zoneAlerts: LiveData<Array<ZoneAlert?>> = _zoneAlerts

    @Volatile private var activeSession: WorkoutSession? = null
    private var lastSampleTime: Long = 0L

    // ── Пресет типа тренировки (чипы до старта, зеркально preview.html) ───────
    private val _workoutPreset = MutableLiveData<WorkoutTypes.Kind?>(null)
    val workoutPreset: LiveData<WorkoutTypes.Kind?> = _workoutPreset

    /** Выбор чипа на экране тренировки: предвыбор типа в диалоге сохранения. */
    fun setWorkoutPreset(type: WorkoutTypes.Kind?) {
        _workoutPreset.value = type
        val app = getApplication<Application>()
        UserPreferences(app).saveWorkoutPreset(type)
    }

    private fun presetType(): WorkoutTypes.Kind? =
        _workoutPreset.value ?: UserPreferences(getApplication<Application>()).loadWorkoutPreset()

    // ── BLE scan results ──────────────────────────────────────────────────────
    private val _scanResults = MutableLiveData<List<ScanResult>>(emptyList())
    val scanResults: LiveData<List<ScanResult>> = _scanResults

    private val scanResultMap = mutableMapOf<String, ScanResult>()

    fun addScanResult(result: ScanResult) {
        scanResultMap[result.device.address] = result
        _scanResults.postValue(scanResultMap.values.toList())
    }

    fun clearScanResults() {
        scanResultMap.clear()
        _scanResults.postValue(emptyList())
    }

    // ── Zone helpers ──────────────────────────────────────────────────────────
    /** Индекс зоны 0..4 (ЗОНА 1..5) для пульса; -1 — ниже ЗОНЫ 1 (<50% ЧССmax). */
    fun zoneIndexFor(bpm: Int): Int {
        val profile = _profile.value ?: return -1
        val maxHr = 220 - profile.age
        val pct = bpm.toFloat() / maxHr
        return when {
            pct >= 0.9f -> 4
            pct >= 0.8f -> 3
            pct >= 0.7f -> 2
            pct >= 0.6f -> 1
            pct >= 0.5f -> 0
            else -> -1
        }
    }

    /** Чистое время активной тренировки (без пауз), мс. */
    fun elapsedActiveMs(): Long = activeSession?.durationMs ?: 0L

    // ── Zone alerts ────────────────────────────────────────────────────────────
    fun setZoneAlerts(alerts: Array<ZoneAlert?>) {
        _zoneAlerts.value = alerts.copyOf()
        normState.fill(NORM_INIT)
    }

    fun setZoneAlert(zoneIdx: Int, alert: ZoneAlert?) {
        val alerts = (_zoneAlerts.value ?: arrayOfNulls<ZoneAlert>(5)).copyOf()
        if (zoneIdx in alerts.indices) {
            alerts[zoneIdx] = alert
            _zoneAlerts.postValue(alerts)
            normState[zoneIdx] = NORM_INIT      // порог взводится заново
        }
    }

    fun zoneAlert(zoneIdx: Int): ZoneAlert? = _zoneAlerts.value?.getOrNull(zoneIdx)

    /**
     * Активно ли предупреждение для текущего пульса: сработал любой порог —
     * максимальный (пульс достиг/превысил значение) или минимальный (снизился).
     * Порог «норма» тревогой не считается — это позитивное объявление.
     */
    fun isAlarmActive(bpm: Int): Boolean {
        if (bpm <= 0) return false
        val alerts = _zoneAlerts.value ?: return false
        return alerts.any { alert ->
            alert != null && !alert.norm &&
                (if (alert.isMax) bpm >= alert.bpm else bpm <= alert.bpm)
        }
    }

    /**
     * Сработавший порог для пульса — какой именно (максимальный или
     * минимальный), чтобы выбрать фразу голосового предупреждения.
     */
    fun alarmFor(bpm: Int): ZoneAlert? {
        if (bpm <= 0) return null
        val alerts = _zoneAlerts.value ?: return null
        return alerts.firstOrNull { alert ->
            alert != null && !alert.norm &&
                (if (alert.isMax) bpm >= alert.bpm else bpm <= alert.bpm)
        }
    }

    // ── Порог «норма»: объявление при возвращении пульса к значению ───────────
    // Срабатывание по переходу (сверху вниз), а не по уровню: пока пульс ниже
    // порога — тишина. Повторное взведение только после ухода выше порога
    // + 5 уд/мин (гистерезис против дребезга на границе).
    private val normState = Array(5) { NORM_INIT }

    /**
     * Проверить пороги «норма» по новому пульсу.
     * @return true — пульс снизился к порогу: пора сказать «Пульс в норме».
     */
    fun onNormChecked(bpm: Int): Boolean {
        if (bpm <= 0) return false
        val alerts = _zoneAlerts.value ?: return false
        var fired = false
        for (i in alerts.indices) {
            val a = alerts[i] ?: continue
            if (!a.norm) continue
            when (normState[i]) {
                NORM_INIT -> normState[i] = if (bpm > a.bpm) NORM_ABOVE else NORM_BELOW
                NORM_ABOVE -> if (bpm <= a.bpm) {
                    normState[i] = NORM_BELOW
                    fired = true                    // вернулись в норму
                }
                NORM_BELOW -> if (bpm > a.bpm + NORM_HYSTERESIS) {
                    normState[i] = NORM_ABOVE       // снова выше нормы
                }
            }
        }
        return fired
    }

    // ── Heart rate processing ─────────────────────────────────────────────────
    fun onHeartRateReceived(bpm: Int) {
        _currentHeartRate.postValue(bpm)

        if (_profile.value == null) return   // без профиля калории/зоны не считаем
        val now = System.currentTimeMillis()
        // Умная оценка ккал/мин: EMA пульса + скидка за «рваный» пульс
        val calPerMin = updateCalorieEma(bpm, now)
        _currentCaloriesPerMin.postValue(calPerMin)

        val session = activeSession ?: return

        // На паузе calories/зоны/агрегаты не копим — только обновляем опору
        // времени, чтобы после возобновления не было гигантского интервала.
        if (session.isPaused) {
            lastSampleTime = now
            session.touchMotion(MotionSourceManager.counterTotal())   // пауза не попадает в шаги
            return
        }

        // Спец-аналитика тренировки (1 Гц с пакетами пульса): каденс каскада —
        // в среднюю статистику, hardware-счётчик — в слияние шагов (2.14.3);
        // шаги из каденса здесь не интегрируются — только срезы и RSC-пакеты
        session.snapshotMotion(
            MotionSourceManager.currentCadence(),
            MotionSourceManager.counterTotal()
        )

        // Calories for the interval since the previous sample (or since the
        // workout start for the very first one), so sensors that report less
        // often than 1 Hz are no longer undercounted.
        val referenceMs = if (lastSampleTime > 0) lastSampleTime else session.startTimeMs
        val elapsedMin = ((now - referenceMs) / 60_000.0).coerceAtLeast(0.0)
        val elapsedMs = (now - referenceMs).coerceAtLeast(0L)
        lastSampleTime = now

        val intervalCalories = calPerMin * elapsedMin
        val totalCal = session.totalCalories + intervalCalories

        // Время в текущей зоне (как на экране тренировки)
        val zoneIdx = zoneIndexFor(bpm)
        if (zoneIdx >= 0) {
            val zones = _zoneTimesMs.value ?: LongArray(5)
            zones[zoneIdx] += elapsedMs
            _zoneTimesMs.postValue(zones)
        }

        val sample = HeartRateSample(
            timestampMs = now,
            bpm = bpm,
            caloriesPerMinute = calPerMin,
            totalCaloriesBurned = totalCal
        )
        session.addSample(sample)
        _totalCalories.postValue(totalCal)
        _session.postValue(session)
    }

    // ── Умный расчёт калорий ──────────────────────────────────────────────────
    // Пульс сглаживается EMA (τ≈60 с), отдельно копится EMA скорости его
    // изменения (τ≈120 с, уд/мин за минуту). Устойчивый пульс (кардио) —
    // полная пульсовая оценка; «рваный» (силовая: пики в подходах, падения
    // в отдыхе) — со скидкой: формулы стационарного кардио там завышают
    // расход (линейный счёт давал ~1000 ккал/ч вместо реальных 300–500).
    private var calEmaHr = 0.0          // EMA пульса, уд/мин
    private var calEmaInstability = 0.0 // EMA |Δпульса|, уд/мин за минуту
    private var calPrevBpm = 0
    private var calPrevSampleMs = 0L

    /** Обновляет EMA-состояние по новому замеру и возвращает ккал/мин. */
    private fun updateCalorieEma(bpm: Int, now: Long): Double {
        val dtSec = if (calPrevSampleMs > 0L) (now - calPrevSampleMs) / 1000.0 else 0.0
        if (calPrevBpm <= 0) {
            calEmaHr = bpm.toDouble()
            calEmaInstability = 0.0
        } else if (dtSec > 0.0) {
            calEmaHr += (bpm - calEmaHr) * (1.0 - Math.exp(-dtSec / 60.0))
            val dhrPerMin = abs(bpm - calPrevBpm) / (dtSec / 60.0)
            calEmaInstability += (dhrPerMin - calEmaInstability) *
                (1.0 - Math.exp(-dtSec / 120.0))
        }
        calPrevBpm = bpm
        calPrevSampleMs = now
        return smartCaloriesPerMinute()
    }

    /** Текущая оценка ккал/мин с учётом динамики пульса. */
    fun smartCaloriesPerMinute(): Double {
        val profile = _profile.value ?: return 0.0
        val rest = profile.restingCaloriesPerMinute()
        val base = profile.caloriesPerMinute(calEmaHr.roundToInt(), personalRestThr())
        val excess = (calEmaInstability - 4.0).coerceAtLeast(0.0)
        val factor = 1.0 / (1.0 + 0.02 * excess)
        return rest + (base - rest) * factor
    }

    // ── Персональная калибровка калорий ───────────────────────────────────────
    // Порог «покой↔нагрузка» из PersonalModel: вычисляется не чаще раза в
    // 5 минут (проверка на каждом тике пульса была бы расточительной).
    private var calibCheckedMs = 0L
    private var calibRestThr = UserProfile.HR_REST_THRESHOLD

    private fun personalRestThr(): Int {
        val now = System.currentTimeMillis()
        if (now - calibCheckedMs > 5 * 60_000L) {
            calibCheckedMs = now
            val app = getApplication<Application>()
            val up = UserPreferences(app)
            val p = up.loadProfile()
            calibRestThr = PersonalModel.compute(
                MonitorStore.get(app).snapshot(),
                ReadinessTestStore(app).getAll(),
                up.loadCalibResetMs(),
                p.sleepFromHour,
                p.sleepToHour
            ).restActThrBpm
        }
        return calibRestThr
    }

    // ── Workout controls ──────────────────────────────────────────────────────
    fun startWorkout() {
        val session = WorkoutSession()
        // Пресет типа, выбранный на экране тренировки до старта: специальная
        // аналитика идёт всегда (каденс — 1 Гц), пресет лишь предвыбирает
        // тип в диалоге сохранения (null — «Авто», лёт по форме кривой)
        session.presetType = presetType()
        activeSession = session
        lastSampleTime = session.startTimeMs
        _totalCalories.value = 0.0
        _zoneTimesMs.value = LongArray(5)
        _isWorkoutPaused.value = false
        _isWorkoutActive.value = true
        _session.value = session
        // WORKOUT: энергосберегающие фильтры сняты — акселерометр игровой
        // частоты, каденс каждую секунду (State Machine каскада)
        MotionSourceManager.setWorkoutMode(getApplication<Application>(), true, session.startTimeMs)
        attachRscStepSink()
        startAutosaveTicker()
    }

    /**
     * B: интеграция шагов нагрудника в момент прихода RSC-пакета
     * (Binder-поток): сессия сама разруливает паузу и слияние.
     */
    private fun attachRscStepSink() {
        MotionSourceManager.workoutRscSink = { cadence ->
            activeSession?.onRscStep(cadence, MotionSourceManager.counterTotal())
        }
    }

    fun pauseWorkout() {
        activeSession?.let {
            it.pause()
            // база счётчика паузы — сразу: шаги первых мгновений паузы
            // не протекают в тренировку (зеркально превью)
            it.touchMotion(MotionSourceManager.counterTotal())
        }
        _isWorkoutPaused.postValue(true)
        writeAutosave()          // состояние паузы — в снимок сразу
    }

    fun resumeWorkout() {
        activeSession?.resume()
        lastSampleTime = System.currentTimeMillis()
        _isWorkoutPaused.postValue(false)
        writeAutosave()
    }

    fun stopWorkout(): WorkoutSession? {
        // Финальный срез спец-аналитики: слияние шагов разрешается в последний
        // раз (возвращает фоновые фильтры экономии батареи)
        MotionSourceManager.workoutRscSink = null
        activeSession?.snapshotMotion(
            MotionSourceManager.currentCadence(),
            MotionSourceManager.counterTotal()
        )
        MotionSourceManager.setWorkoutMode(getApplication<Application>(), false)
        activeSession?.finish()
        val finished = activeSession
        activeSession = null
        _isWorkoutActive.value = false
        _isWorkoutPaused.value = false
        // Экран тренировки возвращается к исходному виду: остаются только
        // зоны-ориентиры и текущий пульс. LiveData тоже очищаются — иначе
        // при повороте экрана или новом замере пульса на экран возвращались
        // бы данные завершённой тренировки (статистика, зоны, кривая).
        _session.value = null
        _zoneTimesMs.value = LongArray(5)
        _totalCalories.value = 0.0
        discardAutosave()        // штатная остановка — незавершённой тренировки больше нет
        return finished
    }

    // ── Selected device for connection ────────────────────────────────────────
    private val _selectedDevice = MutableLiveData<BluetoothDevice?>()
    val selectedDevice: LiveData<BluetoothDevice?> = _selectedDevice

    fun selectDevice(device: BluetoothDevice) {
        _selectedDevice.value = device
    }

    companion object {
        private const val AUTOSAVE_INTERVAL_MS = 15_000L   // период автосохранения

        // Состояния порога «норма» (см. onNormChecked)
        private const val NORM_INIT = "init"               // первый замер — без объявления
        private const val NORM_ABOVE = "above"             // пульс выше порога
        private const val NORM_BELOW = "below"             // пульс у/ниже порога
        private const val NORM_HYSTERESIS = 5              // уд/мин, против дребезга
    }
}
