package com.example.nothingearwidget

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.notification.NotificationListenerService

/**
 * Needs "Notification access". Lets us see the active media session (any player app)
 * and get callbacks on track / play-state changes -> widget updates instantly.
 */
class MediaListenerService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private var msm: MediaSessionManager? = null
    private var current: MediaController? = null

    private val redraw = Runnable { EarWidgetProvider.updateAll(this) }
    private fun scheduleRedraw() { main.removeCallbacks(redraw); main.postDelayed(redraw, 250) }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { MediaHub.from(current); scheduleRedraw() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { MediaHub.from(current); scheduleRedraw() }
        override fun onSessionDestroyed() { pick(sessions()) }
    }

    // progress bar tick while music plays and screen is on
    private val ticker = object : Runnable {
        override fun run() {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (MediaHub.track?.playing == true && pm.isInteractive) EarWidgetProvider.updateAll(this@MediaListenerService)
            main.postDelayed(this, 5_000)
        }
    }

    private fun cn() = ComponentName(this, MediaListenerService::class.java)

    private fun sessions(): List<MediaController> = try {
        msm?.getActiveSessions(cn()).orEmpty()
    } catch (e: SecurityException) { emptyList() }

    override fun onListenerConnected() {
        super.onListenerConnected()
        msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        try { msm?.addOnActiveSessionsChangedListener(sessionsListener, cn()) } catch (_: SecurityException) {}
        pick(sessions())
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 5_000)
    }

    override fun onListenerDisconnected() {
        try { msm?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        current?.unregisterCallback(callback)
        current = null
        main.removeCallbacks(ticker)
        super.onListenerDisconnected()
    }

    private fun pick(list: List<MediaController>?) {
        val l = list.orEmpty()
        val best = l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull()
        if (best?.sessionToken != current?.sessionToken) {
            current?.unregisterCallback(callback)
            current = best
            best?.registerCallback(callback, main)
        }
        MediaHub.from(current)
        scheduleRedraw()
    }
}
