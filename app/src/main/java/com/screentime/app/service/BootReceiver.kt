package com.screentime.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.screentime.app.data.repository.UsageRepository
import com.screentime.app.worker.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            SyncScheduler.schedule(context.applicationContext)
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    UsageRepository(context.applicationContext).sync()
                    TrackingService.start(context.applicationContext)
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
