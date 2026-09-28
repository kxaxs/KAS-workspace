package com.kas.pulse.ble

/**
 * Приоритет 1 каскада: нагрудник с сервисом движения — Running Speed
 * and Cadence (0x1814, RSC Measurement 0x2A53). Данные приходят
 * колбеками GATT (Binder-поток) в [onRscMeasurement]; парсер — в
 * BleHeartRateManager. Пакет раскладывается по SIG: байт 0 — флаги,
 * байты 1–2 — скорость uint16 LE (1/256 м/с), байт 3 — каденс uint8
 * (шаги/мин, без автоудвоения).
 *
 * В покое датчик обычно молчит: пакет старше [FRESH_MS] считается
 * отсутствующим — каденс null, интенсивность 0 (телефон при этом
 * спит, данных движения нет — классификатор переходит на пульс).
 * Свежесть данных — [FRESH_MS] ~ 4 с: RSC на ходу ~1 Гц, пара секунд
 * без пакетов уже означает остановку. Шаги тренировки (2.14.3)
 * интегрируются в момент прихода каждого пакета (WorkoutSession.
 * onRscStep), поэтому «фантомного» хвоста после остановки нет вовсе:
 * молчание = нет пакетов = нет шагов; [FRESH_MS] влияет только на
 * отображение каденса и классификатор.
 *
 * Нормировка уровня: скорость 1.4 м/с (ходьба) → ~18, 3 м/с (бег) →
 * ~39 — сопоставимо с RMS-уровнем акселерометра телефона.
 */
class BleChestStrapMotionProvider : IMotionDataProvider {

    override val name = "chest"

    @Volatile private var speedMps = 0.0
    @Volatile private var cadenceSpm = 0
    @Volatile private var lastRscMs = 0L

    /** Поток Binder: свежий пакет RSC (длина уже проверена парсером). */
    fun onRscMeasurement(speedMps: Double, cadenceSpm: Int) {
        this.speedMps = speedMps
        this.cadenceSpm = cadenceSpm
        lastRscMs = System.currentTimeMillis()
    }

    private fun fresh(): Boolean =
        System.currentTimeMillis() - lastRscMs < FRESH_MS

    override val cadence: Int?
        get() = if (fresh()) cadenceSpm else null

    override val motionIntensity: Int
        get() = if (fresh()) (speedMps * 13.0).toInt().coerceIn(0, 100) else 0

    override val isStepDetected: Boolean
        get() = fresh() && cadenceSpm > 0

    override fun start() = reset()
    override fun stop() = reset()

    private fun reset() {
        speedMps = 0.0
        cadenceSpm = 0
        lastRscMs = 0L
    }

    companion object {
        /** Порог молчания RSC: на ходу пакеты ~1 Гц, поэтому 4 с без пакета =
         *  остановка (нагрудник в покое молчит) — каденс null для отображения
         *  и классификатора. Шаги (2.14.3) интегрируются по приходу пакетов:
         *  молчание не даёт шагов само по себе, хвоста после остановки нет. */
        private const val FRESH_MS = 4_000L
    }
}
