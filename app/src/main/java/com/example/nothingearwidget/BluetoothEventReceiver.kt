package com.example.nothingearwidget

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Refreshes the widget when the buds connect / disconnect / report a new battery level. */
class BluetoothEventReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)

        val target = EarRepository.targetDevice(ctx) ?: return
        if (device?.address != target.address) return

        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                EarState.update(ctx) { it.copy(connected = true) }
                EarWidgetProvider.updateAll(ctx)
                EarLiveService.start(ctx) // real-time mode while connected
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                EarState.update(ctx) { it.copy(connected = false, refreshing = false) }
                EarLiveService.stop(ctx)
                EarWidgetProvider.updateAll(ctx)
            }
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" ->
                if (EarLiveService.running) Unit else EarWidgetProvider.ensureLive(ctx)
        }
    }
}
