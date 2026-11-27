package com.example.nothingearwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews

/** Big 4×2 widget: earbuds photos + battery tiles + mini player. Updates live. */
class EarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { draw(ctx, mgr, it) }
        RefreshWorker.schedulePeriodic(ctx)
        ensureLive(ctx)
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, o: Bundle) {
        draw(ctx, mgr, id)
    }

    override fun onEnabled(ctx: Context) = RefreshWorker.schedulePeriodic(ctx)

    override fun onDisabled(ctx: Context) = RefreshWorker.cancelAll(ctx)

    companion object {
        private val lock = Any()

        /** Start real-time service if the buds are connected. */
        fun ensureLive(ctx: Context) {
            if (EarLiveService.running) return
            val d = EarRepository.targetDevice(ctx) ?: return
            if (EarRepository.isConnected(d)) EarLiveService.start(ctx) else RefreshWorker.runNow(ctx)
        }

        fun updateAll(ctx: Context) = synchronized(lock) {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.getAppWidgetIds(ComponentName(ctx, EarWidgetProvider::class.java))
                .forEach { draw(ctx, mgr, it) }
            EarMiniWidgetProvider.updateAll(ctx)
        }

        private fun draw(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val o = mgr.getAppWidgetOptions(id)
            val portrait = ctx.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            var w = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
            var h = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            if (w <= 0) w = 320
            if (h <= 0) h = 170

            val views = RemoteViews(ctx.packageName, R.layout.widget_ear_big)
            views.setImageViewBitmap(R.id.widget_image, WidgetRenderer.render(ctx, EarState.load(ctx), w, h))

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            views.setOnClickPendingIntent(
                R.id.hit_top,
                PendingIntent.getActivity(ctx, 10, Intent(ctx, MainActivity::class.java), flags),
            )
            fun media(code: Int, action: String) = PendingIntent.getBroadcast(
                ctx, code,
                Intent(ctx, MediaActionReceiver::class.java).putExtra(MediaActionReceiver.EXTRA, action),
                flags,
            )
            views.setOnClickPendingIntent(R.id.hit_prev, media(11, MediaHub.PREV))
            views.setOnClickPendingIntent(R.id.hit_play, media(12, MediaHub.PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.hit_next, media(13, MediaHub.NEXT))

            val pkg = MediaHub.track?.pkg
            val open = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
                ?: Intent(ctx, MainActivity::class.java)
            views.setOnClickPendingIntent(R.id.hit_track, PendingIntent.getActivity(ctx, 14, open, flags))

            mgr.updateAppWidget(id, views)
        }
    }
}
