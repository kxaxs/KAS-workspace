package ru.kas.opredelitel

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        NumberDb.init(this)
        Notifier.ensureChannels(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
