package com.example.nothingearwidget

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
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

        root.addView(button("ОБНОВИТЬ", fg) { refresh() })
        root.addView(button("ДОБАВИТЬ ВИДЖЕТ НА ЭКРАН", fg) { pinWidget() })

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
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        } else onReady()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) onReady()
        else status.text = "Нужно разрешение «Устройства поблизости», иначе заряд не прочитать."
    }

    private fun onReady() {
        fillDevices()
        refresh()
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
                    fillDevices(); refresh()
                }
            }
            devices.addView(row)
        }
    }

    private fun refresh() {
        status.text = "Синхронизация…"
        EarState.update(this) { it.copy(refreshing = true) }
        renderPreview()
        Thread {
            val s = try { EarRepository.refresh(this) } catch (e: Exception) {
                EarState.update(this) { it.copy(refreshing = false) }
            }
            runOnUiThread {
                status.text = when {
                    !s.connected -> "Наушники не подключены."
                    s.source == "nothing" -> "Подключено · полные данные (L / R / кейс / ANC)."
                    else -> "Подключено · базовый режим: канал занят (закройте Nothing X) — показан общий заряд от Android."
                }
                renderPreview()
                EarWidgetProvider.updateAll(this)
            }
        }.start()
    }

    private fun renderPreview() {
        preview.setImageBitmap(WidgetRenderer.render(this, EarState.load(this), 320, 150))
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
