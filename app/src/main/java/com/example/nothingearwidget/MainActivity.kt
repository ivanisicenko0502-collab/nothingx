package com.example.nothingearwidget

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*

class MainActivity : Activity() {
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var devices: LinearLayout

    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val fg = if (night) Color.WHITE else Color.BLACK

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (28 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt())
        }
        root.addView(text("EAR WIDGET", 22f, fg, Typeface.MONOSPACE, bold = true))
        root.addView(text("Предпросмотр на «обоях» — фон полупрозрачный", 13f, Color.GRAY))

        // fake wallpaper to show off the translucency
        val wall = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFFF7A59.toInt(), 0xFF7B4DFF.toInt(), 0xFF1EC8C8.toInt()),
            ).apply { cornerRadius = 24 * dp }
            setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
        }
        preview = ImageView(this).apply { adjustViewBounds = true }
        wall.addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(wall, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (14 * dp).toInt() })

        status = text("", 13f, Color.GRAY, Typeface.MONOSPACE)
        root.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (12 * dp).toInt() })

        root.addView(button("ДОБАВИТЬ ВИДЖЕТ НА ЭКРАН", fg) { pinWidget() })
        root.addView(button("ПЛЕЕР: ДОСТУП К УВЕДОМЛЕНИЯМ", fg) {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(button("РАЗРЕШИТЬ РАБОТУ В ФОНЕ", fg) { askBatteryExemption() })
        root.addView(button("ОБНОВИТЬ СЕЙЧАС", fg) { refresh() })

        root.addView(text("НАУШНИКИ", 12f, Color.GRAY, Typeface.MONOSPACE).apply { setPadding(0, (22 * dp).toInt(), 0, (6 * dp).toInt()) })
        devices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(devices)

        setContentView(ScrollView(this).apply { addView(root) })
        renderPreview()
        ensurePermission()
    }

    private fun text(s: String, size: Float, color: Int, tf: Typeface? = null, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            typeface = if (bold) Typeface.create(tf ?: Typeface.DEFAULT, Typeface.BOLD) else (tf ?: Typeface.DEFAULT)
            letterSpacing = 0.05f
        }

    private fun button(label: String, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label; textSize = 13f; setTextColor(fg); typeface = Typeface.MONOSPACE
        letterSpacing = 0.12f; gravity = Gravity.CENTER
        setPadding(0, (14 * dp).toInt(), 0, (14 * dp).toInt())
        background = GradientDrawable().apply {
            cornerRadius = 100 * dp; setStroke((1 * dp).toInt(), fg)
        }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (10 * dp).toInt() }
        setOnClickListener { onClick() }
    }

    private fun ensurePermission() {
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.BLUETOOTH_CONNECT
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1) else onReady()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        val btOk = Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (btOk) onReady()
        else status.text = "Нужно разрешение «Устройства поблизости», иначе заряд не прочитать."
    }

    override fun onResume() {
        super.onResume()
        if (::preview.isInitialized) renderPreview()
    }

    private fun askBatteryExemption() {
        val pm = getSystemService(android.os.PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Уже разрешено", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(
                Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(android.net.Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun onReady() {
        fillDevices()
        refresh()
    }

    private fun liveStatus(s: EarState): String = when {
        !s.connected -> "Наушники не подключены. Подключи их — виджет оживёт сам."
        EarLiveService.running && s.source == "nothing" -> "● LIVE · обновляется в реальном времени."
        EarLiveService.running -> "● LIVE · канал занят (закрой Nothing X), пока показан общий заряд."
        else -> "Подключено."
    }

    private fun fillDevices() {
        devices.removeAllViews()
        val selected = EarRepository.targetDevice(this)?.address
        val list = EarRepository.bondedDevices(this)
        if (list.isEmpty()) {
            devices.addView(text("Нет сопряжённых устройств. Подключите наушники в настройках Bluetooth.", 13f, Color.GRAY))
            return
        }
        for (d in list) {
            val name = EarRepository.safeName(d)
            val row = TextView(this).apply {
                text = (if (d.address == selected) "●  " else "○  ") + name
                textSize = 15f; typeface = Typeface.MONOSPACE
                setTextColor(if (d.address == selected) 0xFFD71921.toInt() else Color.GRAY)
                setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
                setOnClickListener {
                    Settings.setDeviceAddress(this@MainActivity, d.address)
                    EarState.update(this@MainActivity) { EarState(deviceName = name) }
                    EarLiveService.stop(this@MainActivity)
                    fillDevices()
                    preview.postDelayed({ refresh() }, 600)
                }
            }
            devices.addView(row)
        }
    }

    private fun refresh() {
        status.text = "Синхронизация…"
        val d = EarRepository.targetDevice(this)
        if (d != null && EarRepository.isConnected(d)) EarLiveService.start(this)
        // give the live service a few seconds to fetch, then show the result
        preview.postDelayed({
            renderPreview()
            EarWidgetProvider.updateAll(this)
            status.text = liveStatus(EarState.load(this))
        }, 3500)
        if (d == null || !EarRepository.isConnected(d)) {
            EarState.update(this) { it.copy(connected = false, refreshing = false) }
            renderPreview()
            status.text = liveStatus(EarState.load(this))
        }
    }

    private fun renderPreview() {
        preview.setImageBitmap(WidgetRenderer.render(this, EarState.load(this), 330, 175))
    }

    private fun pinWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, EarWidgetProvider::class.java), null, null)
        } else {
            Toast.makeText(this, "Добавьте виджет вручную: долгий тап по рабочему столу → Виджеты", Toast.LENGTH_LONG).show()
        }
    }
}
