package com.example.nothingearwidget

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Real-time mode: while the buds are connected, keeps the Nothing RFCOMM channel open,
 * listens for battery/ANC push events and re-polls every 60 s.
 * Runs as a foreground service (Android requires the small notification).
 */
@SuppressLint("MissingPermission")
class EarLiveService : Service() {

    companion object {
        private const val TAG = "EarLive"
        private const val CHANNEL = "ear_live"
        private const val NOTIF_ID = 42
        private const val POLL_MS = 60_000L

        @Volatile var running = false
            private set

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, EarLiveService::class.java))
            } catch (e: Exception) {
                // Android may refuse a background start (battery optimisation on) -> fallback
                Log.w(TAG, "can't start live service: ${e.message}")
                RefreshWorker.runNow(ctx)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, EarLiveService::class.java))
        }
    }

    @Volatile private var stopFlag = false
    @Volatile private var socket: BluetoothSocket? = null
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Заряд наушников", NotificationManager.IMPORTANCE_MIN)
                    .apply { setShowBadge(false) }
            )
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(EarState.load(this)), type)
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed: ${e.message}")
            stopSelf()
            return
        }
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running && worker == null) {
            stopFlag = false
            worker = Thread({ loop() }, "ear-live").also { it.start() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopFlag = true
        running = false
        try { socket?.close() } catch (_: Exception) {}
        worker?.interrupt()
        EarWidgetProvider.updateAll(this)
        super.onDestroy()
    }

    private fun loop() {
        var failures = 0
        while (!stopFlag) {
            val device = EarRepository.targetDevice(this)
            if (device == null || !EarRepository.isConnected(device)) {
                EarState.update(this) { it.copy(connected = false, refreshing = false) }
                EarWidgetProvider.updateAll(this)
                break
            }
            val name = EarRepository.safeName(device)
            try {
                val s = EarRepository.openSocket(device)
                socket = s
                failures = 0
                session(s, name, device)
            } catch (e: Exception) {
                Log.w(TAG, "session ended: ${e.message}")
                failures++
                // Channel busy (e.g. Nothing X open) -> at least show Android's level
                if (failures >= 2) publish(EarRepository.applySystem(this, device))
            } finally {
                try { socket?.close() } catch (_: Exception) {}
                socket = null
            }
            if (!stopFlag) sleepQuietly(if (failures > 5) 30_000 else 8_000)
        }
        stopSelf()
    }

    private fun session(s: BluetoothSocket, name: String, device: android.bluetooth.BluetoothDevice) {
        val out = s.outputStream
        val input = s.inputStream
        fun poll() {
            out.write(NothingProtocol.build(NothingProtocol.CMD_GET_BATTERY))
            out.write(NothingProtocol.build(NothingProtocol.CMD_GET_ANC, byteArrayOf(0x03)))
            out.flush()
        }
        out.write(NothingProtocol.build(NothingProtocol.CMD_HANDSHAKE)); out.flush()
        sleepQuietly(120)
        poll()
        var lastPoll = System.currentTimeMillis()
        var lastCheck = lastPoll
        val buf = ByteArray(4096)
        var size = 0
        while (!stopFlag) {
            val now = System.currentTimeMillis()
            if (now - lastPoll > POLL_MS) { poll(); lastPoll = now }
            if (now - lastCheck > 5_000) {
                lastCheck = now
                if (!EarRepository.isConnected(device)) return
            }
            if (input.available() <= 0) { sleepQuietly(100); continue }
            val n = input.read(buf, size, buf.size - size)
            if (n < 0) return
            size += n
            val (frames, used) = NothingProtocol.parse(buf, size)
            if (used > 0) { buf.copyInto(buf, 0, used, size); size -= used }
            if (size == buf.size) size = 0
            var battery: NothingProtocol.Battery? = null
            var anc: Int? = null
            for (f in frames) when (f.cmd) {
                NothingProtocol.RSP_BATTERY, NothingProtocol.PUSH_BATTERY ->
                    NothingProtocol.parseBattery(f.payload)?.let { battery = it }
                NothingProtocol.RSP_ANC, NothingProtocol.PUSH_ANC ->
                    NothingProtocol.parseAnc(f.payload)?.let { anc = it }
            }
            if (battery != null || anc != null) publish(EarRepository.applyNothing(this, name, battery, anc))
        }
    }

    private fun publish(s: EarState) {
        EarWidgetProvider.updateAll(this)
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(s))
        } catch (_: SecurityException) {}
    }

    private fun buildNotification(s: EarState): Notification {
        fun v(x: Int) = if (x < 0) "--" else "$x%"
        val text = if (s.connected) "L ${v(s.left)} · R ${v(s.right)} · CASE ${v(s.case)}" else "Ожидание наушников…"
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_stat_ear)
            .setContentTitle(s.deviceName)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    private fun sleepQuietly(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }
}
