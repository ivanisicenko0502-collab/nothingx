package com.example.nothingearwidget

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.KeyEvent

/** Current track + transport controls, fed by [MediaListenerService]. */
object MediaHub {
    data class Track(
        val title: String,
        val artist: String,
        val art: Bitmap?,
        val playing: Boolean,
        val position: Long,
        val duration: Long,
        val updateTime: Long,
        val speed: Float,
        val pkg: String?,
    ) {
        fun positionNow(): Long {
            if (!playing || updateTime <= 0) return position
            val p = position + ((SystemClock.elapsedRealtime() - updateTime) * speed).toLong()
            return if (duration > 0) p.coerceIn(0, duration) else p
        }
    }

    @Volatile var track: Track? = null
    @Volatile var controller: MediaController? = null

    fun from(c: MediaController?) {
        controller = c
        if (c == null) { track = null; return }
        val md = c.metadata
        val st = c.playbackState
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        track = Track(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
            art = art?.let { shrink(it) },
            playing = st?.state == PlaybackState.STATE_PLAYING || st?.state == PlaybackState.STATE_BUFFERING,
            position = st?.position ?: 0L,
            duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            updateTime = st?.lastPositionUpdateTime ?: 0L,
            speed = st?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            pkg = c.packageName,
        )
    }

    private fun shrink(b: Bitmap): Bitmap {
        val max = 192
        if (b.width <= max && b.height <= max) return b
        val s = max.toFloat() / maxOf(b.width, b.height)
        return Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }

    const val PREV = "prev"
    const val PLAY_PAUSE = "playpause"
    const val NEXT = "next"

    fun send(ctx: Context, action: String) {
        val tc = controller?.transportControls
        if (tc != null) {
            when (action) {
                PLAY_PAUSE -> if (track?.playing == true) tc.pause() else tc.play()
                NEXT -> tc.skipToNext()
                PREV -> tc.skipToPrevious()
            }
            return
        }
        // No session known (no notification access yet) -> plain media keys
        val code = when (action) {
            NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
