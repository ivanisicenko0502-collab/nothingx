package com.example.nothingearwidget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class MediaActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.getStringExtra(EXTRA) ?: return
        MediaHub.send(ctx, action)
    }

    companion object { const val EXTRA = "media_action" }
}
