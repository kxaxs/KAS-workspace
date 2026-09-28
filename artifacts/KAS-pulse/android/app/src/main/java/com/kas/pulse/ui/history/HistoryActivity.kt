package com.kas.pulse.ui.history

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.kas.pulse.R
import com.kas.pulse.data.model.SavedWorkout
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.data.prefs.WorkoutStore
import com.kas.pulse.databinding.ActivityHistoryBinding
import com.kas.pulse.ui.common.deepBlack

/**
 * Окно «История тренировок»: список сохранённых тренировок, просмотр итогов
 * (фулскрин-диалог с диаграммой пульса), удаление тренировки долгим
 * нажатием и полная очистка истории кнопкой-корзиной в заголовке.
 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var store: WorkoutStore
    private var adapter: WorkoutHistoryAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "История тренировок"

        store = WorkoutStore(this)
        binding.rvWorkouts.layoutManager = LinearLayoutManager(this)
        reloadList()
    }

    private fun reloadList() {
        val workouts = store.getAll()
        if (workouts.isEmpty()) {
            adapter = null
            binding.rvWorkouts.visibility = View.GONE
            binding.tvEmpty.visibility = View.VISIBLE
            return
        }
        binding.rvWorkouts.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE
        adapter = WorkoutHistoryAdapter(
            workouts,
            UserPreferences(this).loadProfile(),
            onClick = { showDetails(it) },
            onLongClick = { askDelete(it) }
        )
        binding.rvWorkouts.adapter = adapter
    }

    // ── Корзина в заголовке: очистка всей истории ─────────────────────────────
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_history, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_clear_history -> {
                askClearAll()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun askClearAll() {
        AlertDialog.Builder(this)
            .setTitle("Очистить историю?")
            .setMessage("Будут удалены все сохранённые тренировки.\nДействие необратимо.")
            .setPositiveButton("Очистить") { _, _ ->
                store.clearAll()
                reloadList()
            }
            .setNegativeButton("Отмена", null)
            .show().deepBlack()
    }

    // ── Удаление конкретной тренировки (долгое нажатие) ───────────────────────
    private fun askDelete(w: SavedWorkout) {
        AlertDialog.Builder(this)
            .setTitle("Удалить тренировку?")
            .setMessage(w.name)
            .setPositiveButton("Удалить") { _, _ ->
                val idx = store.getAll().indexOfFirst { it.startMs == w.startMs }
                if (idx >= 0) {
                    store.removeAt(idx)
                    reloadList()
                }
            }
            .setNegativeButton("Отмена", null)
            .show().deepBlack()
    }

    // ── Детали: фулскрин-диалог с яркой диаграммой и итогами ──────────────────
    private fun showDetails(w: SavedWorkout) {
        WorkoutDetailsDialog.show(this, w, UserPreferences(this).loadProfile()) { reloadList() }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
