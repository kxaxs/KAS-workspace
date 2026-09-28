package com.kas.pulse.data.monitor

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * RMSSD и SDNN по RR-интервалам (HRV): скользящее окно до 40 последних
 * значений, артефакты вне 300–2000 мс отбрасываются. RMSSD — корень из
 * среднего квадрата последовательных разностей RR (быстрая дыхательная
 * вариабельность); SDNN — полное СКО RR (дыхательная + медленные ритмы).
 * Оба снижаются при стрессе и концентрации за экраном, восстанавливаются
 * в покое и во сне. Датчики, передающие RR (например, Polar H10), шлют их
 * в тех же пакетах 0x2A37.
 */
object HrvCalculator {

    private const val MIN_RR_MS = 300.0
    private const val MAX_RR_MS = 2000.0
    private const val WINDOW = 40
    private const val MIN_VALUES = 8

    private val window = ArrayDeque<Double>()

    /** RMSSD (мс) и SDNN (мс) — снимок вариабельности текущего окна. */
    data class Hrv(val rmssd: Int, val sdnn: Int)

    /**
     * Добавляет новые RR-интервалы и возвращает текущие RMSSD/SDNN
     * или null, если данных ещё мало.
     */
    @Synchronized
    fun add(rrsMs: List<Double>): Hrv? {
        rrsMs.forEach { rr ->
            if (rr in MIN_RR_MS..MAX_RR_MS) {
                window.addLast(rr)
                if (window.size > WINDOW) window.removeFirst()
            }
        }
        if (window.size < MIN_VALUES) return null
        var sumSq = 0.0
        var prev: Double? = null
        window.forEach { rr ->
            prev?.let { sumSq += (rr - it) * (rr - it) }
            prev = rr
        }
        val rmssd = sqrt(sumSq / (window.size - 1)).roundToInt()
        // SDNN: разброс всех интервалов окна (RMSSD ≈ его дыхательная часть)
        val mean = window.average()
        var sumDev = 0.0
        window.forEach { rr -> sumDev += (rr - mean) * (rr - mean) }
        val sdnn = sqrt(sumDev / window.size).roundToInt()
        return Hrv(rmssd, sdnn)
    }

    @Synchronized
    fun reset() {
        window.clear()
    }
}
