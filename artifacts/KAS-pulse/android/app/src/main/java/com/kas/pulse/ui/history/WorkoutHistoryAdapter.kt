package com.kas.pulse.ui.history

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.kas.pulse.R
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.model.WorkoutTypes
import com.kas.pulse.ui.main.HeartRateChartView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Карточка сохранённой тренировки: название, дата и общее время, мини-диаграмма
 * пульса, итоги — диапазон пульса, средний пульс (выделен) и калории.
 */
class WorkoutHistoryAdapter(
    private val items: List<SavedWorkout>,
    private val profile: UserProfile?,
    private val onClick: (SavedWorkout) -> Unit,
    private val onLongClick: (SavedWorkout) -> Unit = {}
) : RecyclerView.Adapter<WorkoutHistoryAdapter.WorkoutViewHolder>() {

    private val dateFmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WorkoutViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_workout, parent, false)
        return WorkoutViewHolder(view)
    }

    override fun onBindViewHolder(holder: WorkoutViewHolder, position: Int) {
        holder.bind(items[position], profile, onClick, onLongClick, dateFmt)
    }

    override fun getItemCount() = items.size

    class WorkoutViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvName: TextView = itemView.findViewById(R.id.tvWorkoutName)
        private val tvDate: TextView = itemView.findViewById(R.id.tvWorkoutDate)
        private val chartContainer: FrameLayout =
            itemView.findViewById(R.id.workoutChartContainer)
        private val tvRange: TextView = itemView.findViewById(R.id.tvWorkoutRange)
        private val tvAvgHr: TextView = itemView.findViewById(R.id.tvWorkoutAvgHr)
        private val tvCalories: TextView = itemView.findViewById(R.id.tvWorkoutCalories)

        fun bind(
            w: SavedWorkout,
            profile: UserProfile?,
            onClick: (SavedWorkout) -> Unit,
            onLongClick: (SavedWorkout) -> Unit,
            dateFmt: SimpleDateFormat
        ) {
            // Тип: сохранённый или автолёт по диаграмме (старые записи)
            val type = w.type ?: WorkoutTypes.detect(w.samples, profile)
            tvName.text = type.ico + " " + w.name
            tvDate.text = buildString {
                append("📅 ${dateFmt.format(Date(w.startMs))} · ")
                append("⏱ ${formatDuration(w.durationMs)} · ${type.label.lowercase()}")
                // спец-аналитика движения (2.14.0): шаги/каденс
                if (w.steps > 0) append(" · 👟 ${w.steps}")
                w.cadAvg?.let { append(" · 📐 $it") }
            }
            tvRange.text = "❤ ${w.minHr}–${w.maxHr}"
            tvAvgHr.text = "сред ${w.avgHr}"
            tvCalories.text = "🔥 ${"%.1f".format(w.calories)} ккал"

            // Мини-диаграмма пульса (статичная: касания уходят карточке)
            chartContainer.removeAllViews()
            if (w.samples.isNotEmpty()) {
                chartContainer.visibility = View.VISIBLE
                val chart = HeartRateChartView(itemView.context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setStaticChart(true)
                    // Фиксированная ось: от начала до конца сохранённой тренировки
                    update(profile, w.startMs, w.samples, w.endMs)
                }
                chartContainer.addView(chart)
            } else {
                chartContainer.visibility = View.GONE
            }

            itemView.setOnClickListener { onClick(w) }
            // Долгое нажатие → меню удаления конкретной тренировки
            itemView.setOnLongClickListener { onLongClick(w); true }
        }

        private fun formatDuration(ms: Long): String {
            val h = TimeUnit.MILLISECONDS.toHours(ms)
            val m = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
            val s = TimeUnit.MILLISECONDS.toSeconds(ms) % 60
            return String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
        }
    }
}
