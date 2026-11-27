package com.example.nothingearwidget

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class RefreshWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try {
            val d = EarRepository.targetDevice(applicationContext)
            if (!EarLiveService.running && d != null && EarRepository.isConnected(d)) {
                EarLiveService.start(applicationContext)
            } else {
                EarRepository.refresh(applicationContext)
            }
        } catch (e: Exception) {
            EarState.update(applicationContext) { it.copy(refreshing = false) }
        }
        EarWidgetProvider.updateAll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NOW = "ear_refresh_now"
        private const val PERIODIC = "ear_refresh_periodic"

        fun runNow(ctx: Context, delaySec: Long = 0) {
            val req = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInitialDelay(delaySec, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req)
        }

        /** Also keeps WorkManager's receivers enabled, avoiding the widget update loop. */
        fun schedulePeriodic(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancelAll(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(ctx).cancelUniqueWork(NOW)
        }
    }
}
