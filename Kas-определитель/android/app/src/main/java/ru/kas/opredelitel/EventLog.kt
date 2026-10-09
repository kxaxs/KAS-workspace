package ru.kas.opredelitel

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Короткий журнал событий для самодиагностики: что произошло при звонке
 * и какой канал показа сработал. Виден на главном экране в карточке «Диагностика».
 */
object EventLog {
    private const val PREF = "diag"
    private const val KEY = "event_log"
    private const val MAX = 25

    fun log(context: Context, message: String) {
        try {
            val sp = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val lines = mutableListOf("$ts  $message")
            lines.addAll(sp.getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() })
            if (lines.size > MAX) lines.subList(MAX, lines.size).clear()
            sp.edit().putString(KEY, lines.joinToString("\n")).apply()
        } catch (e: Exception) {
            // диагностика не должна ломать приложение
        }
    }

    fun get(context: Context): List<String> = try {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }
    } catch (e: Exception) {
        emptyList()
    }

    fun clear(context: Context) {
        try {
            context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().remove(KEY).apply()
        } catch (e: Exception) {
            // не критично
        }
    }
}
