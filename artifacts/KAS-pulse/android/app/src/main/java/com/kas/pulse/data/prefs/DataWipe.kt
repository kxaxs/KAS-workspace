package com.kas.pulse.data.prefs

import android.content.Context

/**
 * Очистка данных приложения (кнопка «Очистить данные» в настройках) —
 * по категориям, с выбором галочками. Ничего не возвращается — перед
 * вызовом обязательно подтверждение в диалоге с чекбоксами.
 */
object DataWipe {

    /** Категории данных для выборочной очистки (зеркально WIPE_ITEMS превью). */
    enum class Item(val title: String, val hint: String, val store: String) {
        PROFILE(
            "Профиль и настройки",
            "анкета, зоны, пороги, настройки ИИ",
            "kas_pulse_prefs"
        ),
        MONITOR(
            "Дни мониторинга",
            "пульс покоя, сон, вариабельность",
            "kas_monitor"
        ),
        WORKOUTS(
            "История тренировок",
            "все завершённые тренировки",
            "kas_pulse_workouts"
        ),
        TESTS(
            "Тесты готовности",
            "результаты утренних тестов",
            "kas_pulse_readiness_tests"
        ),
        AUTOSAVE(
            "Незавершённая тренировка",
            "автосохранение",
            "kas_pulse_autosave"
        )
    }

    /** Удалить хранилища выбранных категорий. */
    fun wipe(context: Context, items: Collection<Item>) {
        for (item in items) context.deleteSharedPreferences(item.store)
    }
}
