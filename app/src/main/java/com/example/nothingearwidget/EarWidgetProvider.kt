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

class EarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { draw(ctx, mgr, it) }
        RefreshWorker.schedulePeriodic(ctx)
        RefreshWorker.runNow(ctx)
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, o: Bundle) {
        draw(ctx, mgr, id)
    }

    override fun onEnabled(ctx: Context) = RefreshWorker.schedulePeriodic(ctx)

    override fun onDisabled(ctx: Context) = RefreshWorker.cancelAll(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_REFRESH) {
            EarState.update(ctx) { it.copy(refreshing = true) }
            updateAll(ctx)
            RefreshWorker.runNow(ctx)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.example.nothingearwidget.REFRESH"

        fun updateAll(ctx: Context) {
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
            if (w <= 0) w = 250
            if (h <= 0) h = 120

            val views = RemoteViews(ctx.packageName, R.layout.widget_ear)
            views.setImageViewBitmap(R.id.widget_image, WidgetRenderer.render(ctx, EarState.load(ctx), w, h))
            val pi = PendingIntent.getBroadcast(
                ctx, 0,
                Intent(ctx, EarWidgetProvider::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }
}
