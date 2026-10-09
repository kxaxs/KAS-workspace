package ru.kas.opredelitel

import android.content.Context

/** Версия приложения для журнала событий (BuildConfig в проекте не генерируется). */
object AppInfo {
    fun version(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}
