package com.hotaro.brik.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.hotaro.brik.data.repository.TimeBlockRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TimeBlockAlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TIME_BLOCK_TRIGGER = "com.hotaro.brik.ACTION_TIME_BLOCK_TRIGGER"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        val powerManager = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "brik:alarm_receiver")
        try {
            wakeLock?.acquire(10_000L)
        } catch (_: Throwable) {}

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repository = TimeBlockRepository.getInstance(appCtx)
                repository.syncActiveBlocksInternal(appCtx, isSuspendExecution = true)
            } catch (e: Throwable) {
                e.printStackTrace()
            } finally {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                } catch (_: Throwable) {}
                try {
                    pendingResult.finish()
                } catch (_: Throwable) {}
            }
        }
    }
}
