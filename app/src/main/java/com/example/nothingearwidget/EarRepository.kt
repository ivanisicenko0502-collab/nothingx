package com.example.nothingearwidget

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log

/**
 * Fetches state from the buds.
 * 1) Nothing private protocol over RFCOMM -> L / R / case / charging / ANC.
 * 2) If the socket is busy (e.g. Nothing X app is holding it) -> Android's own
 *    battery level for the headset (single number, shown for both buds).
 */
@SuppressLint("MissingPermission")
object EarRepository {
    private const val TAG = "EarRepo"

    fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun bondedDevices(ctx: Context): List<BluetoothDevice> = try {
        adapter(ctx)?.bondedDevices?.toList().orEmpty()
    } catch (e: SecurityException) { emptyList() }

    fun safeName(d: BluetoothDevice): String = try { d.name ?: d.address } catch (e: SecurityException) { d.address }

    /** Saved device, otherwise first bonded device that looks like Nothing Ear. */
    fun targetDevice(ctx: Context): BluetoothDevice? {
        val all = bondedDevices(ctx)
        Settings.deviceAddress(ctx)?.let { mac -> all.firstOrNull { it.address == mac }?.let { return it } }
        return all.firstOrNull { safeName(it).contains("Nothing Ear", true) }
            ?: all.firstOrNull { safeName(it).startsWith("Ear", true) }
    }

    fun isConnected(d: BluetoothDevice): Boolean = try {
        d.javaClass.getMethod("isConnected").invoke(d) as Boolean
    } catch (e: Exception) { false }

    fun systemBattery(d: BluetoothDevice): Int = try {
        d.javaClass.getMethod("getBatteryLevel").invoke(d) as Int
    } catch (e: Exception) { -1 }

    /** Blocking. Call from a worker thread. */
    fun refresh(ctx: Context): EarState {
        if (EarLiveService.running) return EarState.load(ctx)
        val device = targetDevice(ctx)
        if (device == null || adapter(ctx)?.isEnabled != true) {
            return EarState.update(ctx) { it.copy(connected = false, refreshing = false) }
        }
        val name = safeName(device)
        if (!isConnected(device)) {
            return EarState.update(ctx) { it.copy(deviceName = name, connected = false, refreshing = false) }
        }

        val full = try { queryNothing(device) } catch (e: Exception) {
            Log.w(TAG, "RFCOMM failed: ${e.message}"); null
        }
        val now = System.currentTimeMillis()
        if (full != null && (full.first != null || full.second != null)) {
            val b = full.first
            return EarState.update(ctx) {
                it.copy(
                    deviceName = name,
                    left = b?.left ?: it.left, right = b?.right ?: it.right, case = b?.case ?: -1,
                    leftCharging = b?.leftCharging ?: false,
                    rightCharging = b?.rightCharging ?: false,
                    caseCharging = b?.caseCharging ?: false,
                    anc = full.second ?: it.anc,
                    connected = true, refreshing = false, source = "nothing", updatedAt = now,
                )
            }
        }

        val sys = systemBattery(device)
        return EarState.update(ctx) {
            it.copy(
                deviceName = name, left = sys, right = sys, case = -1,
                leftCharging = false, rightCharging = false, caseCharging = false,
                connected = true, refreshing = false, source = "system", updatedAt = now,
            )
        }
    }

    fun openSocket(device: BluetoothDevice): BluetoothSocket {
        try {
            val s = device.createRfcommSocketToServiceRecord(NothingProtocol.SPP_UUID)
            s.connect(); return s
        } catch (e: Exception) {
            Log.w(TAG, "UUID connect failed, trying channel ${NothingProtocol.FALLBACK_CHANNEL}")
        }
        val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
        val s = m.invoke(device, NothingProtocol.FALLBACK_CHANNEL) as BluetoothSocket
        s.connect(); return s
    }

    private fun queryNothing(device: BluetoothDevice): Pair<NothingProtocol.Battery?, Int?> {
        val socket = openSocket(device)
        try {
            val out = socket.outputStream
            val input = socket.inputStream
            out.write(NothingProtocol.build(NothingProtocol.CMD_HANDSHAKE)); out.flush()
            Thread.sleep(120)
            out.write(NothingProtocol.build(NothingProtocol.CMD_GET_BATTERY)); out.flush()
            out.write(NothingProtocol.build(NothingProtocol.CMD_GET_ANC, byteArrayOf(0x03))); out.flush()

            var battery: NothingProtocol.Battery? = null
            var anc: Int? = null
            val buf = ByteArray(2048)
            var size = 0
            val deadline = System.currentTimeMillis() + 3500
            while (System.currentTimeMillis() < deadline && (battery == null || anc == null)) {
                if (input.available() <= 0) { Thread.sleep(40); continue }
                val n = input.read(buf, size, buf.size - size)
                if (n <= 0) break
                size += n
                val (frames, used) = NothingProtocol.parse(buf, size)
                if (used > 0) { buf.copyInto(buf, 0, used, size); size -= used }
                if (size == buf.size) size = 0
                for (f in frames) when (f.cmd) {
                    NothingProtocol.RSP_BATTERY, NothingProtocol.PUSH_BATTERY ->
                        NothingProtocol.parseBattery(f.payload)?.let { battery = it }
                    NothingProtocol.RSP_ANC, NothingProtocol.PUSH_ANC ->
                        NothingProtocol.parseAnc(f.payload)?.let { anc = it }
                }
            }
            return battery to anc
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    /** Applies a battery/ANC update coming from the buds. */
    fun applyNothing(ctx: Context, name: String, b: NothingProtocol.Battery?, anc: Int?): EarState =
        EarState.update(ctx) {
            it.copy(
                deviceName = name,
                left = b?.left ?: it.left, right = b?.right ?: it.right, case = b?.case ?: it.case,
                leftCharging = b?.leftCharging ?: it.leftCharging,
                rightCharging = b?.rightCharging ?: it.rightCharging,
                caseCharging = b?.caseCharging ?: it.caseCharging,
                anc = anc ?: it.anc,
                connected = true, refreshing = false, source = "nothing",
                updatedAt = System.currentTimeMillis(),
            )
        }

    fun applySystem(ctx: Context, device: BluetoothDevice): EarState {
        val sys = systemBattery(device)
        return EarState.update(ctx) {
            it.copy(
                deviceName = safeName(device), left = sys, right = sys, case = -1,
                leftCharging = false, rightCharging = false, caseCharging = false,
                connected = true, refreshing = false, source = "system",
                updatedAt = System.currentTimeMillis(),
            )
        }
    }
}
