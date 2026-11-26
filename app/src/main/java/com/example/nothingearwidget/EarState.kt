package com.example.nothingearwidget

import android.content.Context

/** Snapshot of everything the widget shows. -1 = unknown. */
data class EarState(
    val deviceName: String = "Nothing Ear",
    val left: Int = -1,
    val right: Int = -1,
    val case: Int = -1,
    val leftCharging: Boolean = false,
    val rightCharging: Boolean = false,
    val caseCharging: Boolean = false,
    /** Raw ANC mode byte from the buds, see [AncMode]. -1 = unknown. */
    val anc: Int = -1,
    val connected: Boolean = false,
    val refreshing: Boolean = false,
    /** "nothing" = full data over Nothing protocol, "system" = Android battery level only. */
    val source: String = "",
    val updatedAt: Long = 0L,
) {
    companion object {
        private const val PREFS = "ear_state"

        fun load(ctx: Context): EarState {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return EarState(
                deviceName = p.getString("name", "Nothing Ear") ?: "Nothing Ear",
                left = p.getInt("l", -1),
                right = p.getInt("r", -1),
                case = p.getInt("c", -1),
                leftCharging = p.getBoolean("lc", false),
                rightCharging = p.getBoolean("rc", false),
                caseCharging = p.getBoolean("cc", false),
                anc = p.getInt("anc", -1),
                connected = p.getBoolean("conn", false),
                refreshing = p.getBoolean("busy", false),
                source = p.getString("src", "") ?: "",
                updatedAt = p.getLong("t", 0L),
            )
        }

        fun save(ctx: Context, s: EarState) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("name", s.deviceName)
                .putInt("l", s.left).putInt("r", s.right).putInt("c", s.case)
                .putBoolean("lc", s.leftCharging).putBoolean("rc", s.rightCharging)
                .putBoolean("cc", s.caseCharging)
                .putInt("anc", s.anc)
                .putBoolean("conn", s.connected)
                .putBoolean("busy", s.refreshing)
                .putString("src", s.source)
                .putLong("t", s.updatedAt)
                .apply()
        }

        fun update(ctx: Context, block: (EarState) -> EarState): EarState {
            val n = block(load(ctx)); save(ctx, n); return n
        }
    }
}

object AncMode {
    fun label(mode: Int): String = when (mode) {
        1 -> "ANC HIGH"
        2 -> "ANC MID"
        3 -> "ANC LOW"
        4 -> "ANC ADAPTIVE"
        5 -> "ANC OFF"
        7 -> "TRANSPARENT"
        else -> ""
    }
}

object Settings {
    private const val PREFS = "settings"
    fun deviceAddress(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mac", null)

    fun setDeviceAddress(ctx: Context, mac: String?) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mac", mac).apply()
    }
}
