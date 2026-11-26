package com.example.nothingearwidget

/**
 * Nothing earbuds private protocol (SPP / RFCOMM).
 *
 * Frame:  55 | 60 01 | cmd (LE16) | len (LE16) | fsn | payload[len] | crc16-modbus (LE)
 * CRC covers everything from the 0x55 byte up to the end of the payload.
 *
 * Checked against captured Ear (2) packets, e.g. ANC query
 *   55 60 01 1e c0 01 00 0c 03 98 19  -> crc 0x1998 ✓
 */
object NothingProtocol {
    val SPP_UUID: java.util.UUID = java.util.UUID.fromString("aeac4a03-dff5-498f-843a-34487cf133eb")
    const val FALLBACK_CHANNEL = 15

    const val CMD_HANDSHAKE = 0xC001
    const val CMD_GET_BATTERY = 0xC007
    const val CMD_GET_ANC = 0xC01E

    const val RSP_BATTERY = 0x4007
    const val PUSH_BATTERY = 0xE001
    const val RSP_ANC = 0x401E
    const val PUSH_ANC = 0xE003

    // battery TLV keys
    private const val KEY_LEFT = 2
    private const val KEY_RIGHT = 3
    private const val KEY_CASE = 4

    private var fsn = 0x01

    data class Frame(val cmd: Int, val payload: ByteArray)

    fun build(cmd: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(8 + payload.size + 2)
        out[0] = 0x55
        out[1] = 0x60
        out[2] = 0x01
        out[3] = (cmd and 0xFF).toByte()
        out[4] = ((cmd shr 8) and 0xFF).toByte()
        out[5] = (payload.size and 0xFF).toByte()
        out[6] = ((payload.size shr 8) and 0xFF).toByte()
        fsn = (fsn + 1) and 0xFF
        out[7] = fsn.toByte()
        payload.copyInto(out, 8)
        val crc = crc16Modbus(out, 0, 8 + payload.size)
        out[out.size - 2] = (crc and 0xFF).toByte()
        out[out.size - 1] = ((crc shr 8) and 0xFF).toByte()
        return out
    }

    fun crc16Modbus(data: ByteArray, from: Int, to: Int): Int {
        var crc = 0xFFFF
        for (i in from until to) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    /**
     * Extracts every complete frame from [buf] (first [size] bytes).
     * Returns frames and the number of bytes consumed.
     */
    fun parse(buf: ByteArray, size: Int): Pair<List<Frame>, Int> {
        val frames = mutableListOf<Frame>()
        var i = 0
        while (i < size) {
            if (buf[i] != 0x55.toByte()) { i++; continue }
            if (size - i < 10) break
            val len = (buf[i + 5].toInt() and 0xFF) or ((buf[i + 6].toInt() and 0xFF) shl 8)
            val total = 8 + len + 2
            if (len > 512) { i++; continue }
            if (size - i < total) break
            val crc = crc16Modbus(buf, i, i + 8 + len)
            val got = (buf[i + total - 2].toInt() and 0xFF) or ((buf[i + total - 1].toInt() and 0xFF) shl 8)
            if (crc != got) { i++; continue }
            val cmd = (buf[i + 3].toInt() and 0xFF) or ((buf[i + 4].toInt() and 0xFF) shl 8)
            frames += Frame(cmd, buf.copyOfRange(i + 8, i + 8 + len))
            i += total
        }
        return frames to i
    }

    data class Battery(
        val left: Int?, val right: Int?, val case: Int?,
        val leftCharging: Boolean, val rightCharging: Boolean, val caseCharging: Boolean,
    )

    /** Payload: count, then [key, value] pairs. value: bit7 = charging, bits0..6 = percent. */
    fun parseBattery(p: ByteArray): Battery? {
        if (p.isEmpty()) return null
        val count = p[0].toInt() and 0xFF
        val start = if (p.size == 1 + count * 2) 1 else if (p.size % 2 == 0) 0 else 1
        var l: Int? = null; var r: Int? = null; var c: Int? = null
        var lc = false; var rc = false; var cc = false
        var j = start
        while (j + 1 < p.size) {
            val key = p[j].toInt() and 0xFF
            val v = p[j + 1].toInt() and 0xFF
            val pct = (v and 0x7F).coerceIn(0, 100)
            val chg = v and 0x80 != 0
            when (key) {
                KEY_LEFT -> { l = pct; lc = chg }
                KEY_RIGHT -> { r = pct; rc = chg }
                KEY_CASE -> { c = pct; cc = chg }
            }
            j += 2
        }
        if (l == null && r == null && c == null) return null
        return Battery(l, r, c, lc, rc, cc)
    }

    /** ANC response payload e.g. 01 07 00 -> mode at index 1. */
    fun parseAnc(p: ByteArray): Int? = if (p.size >= 2) p[1].toInt() and 0xFF else null
}
