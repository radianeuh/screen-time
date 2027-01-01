package com.screentime.app

import android.app.Application
import com.screentime.app.worker.SyncScheduler

class ScreenTimeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncScheduler.schedule(this)
    }
}
