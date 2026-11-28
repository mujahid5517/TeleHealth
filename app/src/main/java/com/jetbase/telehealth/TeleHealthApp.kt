package com.jetbase.telehealth

import android.app.Application
import com.jetbase.telehealth.data.FirebaseRepository
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.reminders.ReminderScheduler
import com.jetbase.telehealth.services.Notifications
import com.jetbase.telehealth.ui.ThemeController

class TeleHealthApp : Application() {
    lateinit var repository: TeleHealthRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        repository = FirebaseRepository(this)
        Notifications.createChannels(this)
        ThemeController.init(this)
        ReminderScheduler.enqueueSync(this)
    }

    companion object {
        lateinit var instance: TeleHealthApp
            private set
    }
}
