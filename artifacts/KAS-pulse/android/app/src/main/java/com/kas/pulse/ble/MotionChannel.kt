package com.kas.pulse.ble

/**
 * Канал движения: текущий уровень 0–100 (RMS-отклонение ускорения
 * или темп шагов, нормировано). Источник — каскад сенсоров
 * (MotionSourceManager): приоритет 1 — нагрудник с RSCS, приоритет 2 —
 * телефон (шагомер пакетами в фоне, акселерометр в тренировке),
 * приоритет 3 — данных нет, классификация по пульсу.
 * Уровень −1 — данных нет (источник выключен): алгоритмы деградируют
 * к логике только по пульсу, гейт RR не блокирует запись.
 */
object MotionChannel {

    /** Сильное движение: RMSSD при таком уровне — мусор, не пишем. */
    const val RR_BLOCK_LEVEL = 40

    @Volatile
    var level: Int = -1
        private set

    /** Источник уровня (2.15.0): 'c' — датчик на теле (нагрудник RSCS/IMU), 'd' — телефон. */
    @Volatile
    var source: Char = 'd'
        private set

    fun update(lvl: Int, src: Char = 'd') {
        level = lvl.coerceIn(0, 100)
        source = src
    }

    fun clear() {
        level = -1
    }
}
