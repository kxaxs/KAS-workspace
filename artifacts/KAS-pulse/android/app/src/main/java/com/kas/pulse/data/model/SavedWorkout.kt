package com.kas.pulse.data.model

/**
 * Итоги завершённой тренировки, сохранённые в историю.
 */
data class SavedWorkout(
    val name: String,
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long,
    val minHr: Int,
    val maxHr: Int,
    val avgHr: Int,
    val calories: Double,
    /** Тип тренировки; null — старая запись, тип определяется на лету. */
    val type: WorkoutTypes.Kind? = null,
    /** Тип, определённый автопомощью при сохранении. */
    val autoType: WorkoutTypes.Kind? = null,
    /** Диаграмма пульса: замеры (прореженные до ~600 точек) для просмотра в истории. */
    val samples: List<HeartRateSample> = emptyList(),
    // ── Спец-аналитика движения (2.14.0) ───────────────────────────────────────
    /** Шаги тренировки (интеграл каденса); 0 — аналитики не было (старые записи). */
    val steps: Int = 0,
    /** Средний каденс (шаги/мин); null — шагов не было. */
    val cadAvg: Int? = null
)
