package com.example.nothingearwidget

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.min

/**
 * Draws the whole widget into a bitmap: frosted translucent card,
 * dot-matrix numbers, monochrome + Nothing red accent.
 */
object WidgetRenderer {
    private const val RED = 0xFFD71921.toInt()

    private class Pal(dark: Boolean) {
        val fg = if (dark) 0xFFF5F5F5.toInt() else 0xFF0E0E0E.toInt()
        val dim = (fg and 0x00FFFFFF) or (0x80 shl 24)
        val faint = (fg and 0x00FFFFFF) or (0x1F shl 24)
        val unlit = (fg and 0x00FFFFFF) or (0x12 shl 24)
        val tile = (fg and 0x00FFFFFF) or (if (dark) 0x12 shl 24 else 0x0D shl 24)
        val bgTop = if (dark) 0xA6303030.toInt() else 0xBFFFFFFF.toInt()
        val bgBottom = if (dark) 0xB3121212.toInt() else 0xB3E9E9EB.toInt()
        val edge = if (dark) 0x33FFFFFF else 0x99FFFFFF.toInt()
    }

    fun render(ctx: Context, s: EarState, wDp: Int, hDp: Int): Bitmap {
        val density = ctx.resources.displayMetrics.density
        val scale = min(density, 1100f / wDp.coerceAtLeast(1))
        val w = (wDp * scale).toInt().coerceAtLeast(10)
        val h = (hDp * scale).toInt().coerceAtLeast(10)
        val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), s, w.toFloat(), h.toFloat(), scale, Pal(dark))
        return bmp
    }

    private fun draw(c: Canvas, s: EarState, w: Float, h: Float, dp: Float, p: Pal) {
        val aa = Paint.ANTI_ALIAS_FLAG
        // ---- glass card ----
        val radius = 26 * dp
        val card = RectF(0.5f * dp, 0.5f * dp, w - 0.5f * dp, h - 0.5f * dp)
        val bg = Paint(aa).apply { shader = LinearGradient(0f, 0f, 0f, h, p.bgTop, p.bgBottom, Shader.TileMode.CLAMP) }
        c.drawRoundRect(card, radius, radius, bg)
        // subtle sheen in the top-left, like iOS glass
        val sheen = Paint(aa).apply {
            shader = RadialGradient(w * 0.15f, 0f, w * 0.7f, 0x1AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(card, radius, radius, sheen)
        c.drawRoundRect(card, radius, radius, Paint(aa).apply {
            style = Paint.Style.STROKE; strokeWidth = 1 * dp; color = p.edge
        })

        val on = Paint(aa).apply { color = p.fg }
        val off = Paint(aa).apply { color = p.unlit }
        val dimText = Paint(aa).apply {
            color = p.dim; textSize = 9.5f * dp; letterSpacing = 0.14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val pad = 14 * dp

        // ---- header ----
        val hCell = 1.55f * dp
        val title = DotFont.sanitize(s.deviceName).ifBlank { "NOTHING EAR" }
        var titleCell = hCell
        val maxTitleW = w * 0.55f
        if (DotFont.width(title, titleCell) > maxTitleW) titleCell = maxTitleW / DotFont.width(title, 1f)
        DotFont.draw(c, title, pad + 2 * dp, pad, titleCell, on)
        val headerH = 7 * hCell

        val status = when {
            s.refreshing -> "SYNC…"
            !s.connected -> "OFFLINE"
            else -> AncMode.label(s.anc)
        }
        val dotR = 3.2f * dp
        val dotCx = w - pad - dotR
        val dotCy = pad + headerH / 2
        c.drawCircle(dotCx, dotCy, dotR, Paint(aa).apply { color = if (s.connected) RED else p.faint })
        val stW = dimText.measureText(status)
        c.drawText(status, dotCx - dotR - 6 * dp - stW, dotCy + dimText.textSize * 0.36f, dimText)

        // ---- footer ----
        val footer = when {
            s.refreshing -> "UPDATING"
            !s.connected -> "TAP TO SYNC"
            s.updatedAt > 0 -> "UPDATED " + SimpleDateFormat("HH:mm", Locale.US).format(Date(s.updatedAt))
            else -> "TAP TO SYNC"
        }
        val footPaint = Paint(dimText).apply { textSize = 8.5f * dp }
        val footY = h - pad + 2 * dp
        c.drawText(footer, pad + 2 * dp, footY, footPaint)
        if (s.source == "system" && s.connected) {
            val t = "BASIC MODE"
            c.drawText(t, w - pad - footPaint.measureText(t), footY, footPaint)
        }

        // ---- tiles ----
        val top = pad + headerH + 10 * dp
        val bottom = footY - footPaint.textSize - 6 * dp
        val gap = 8 * dp
        val tiles = listOf(
            Triple("LEFT", if (s.connected) s.left else -1, s.leftCharging),
            Triple("RIGHT", if (s.connected) s.right else -1, s.rightCharging),
            Triple("CASE", if (s.connected) s.case else -1, s.caseCharging),
        )
        val wide = (w - 2 * pad) / (bottom - top) > 2.2f
        if (wide) {
            val tw = (w - 2 * pad - 2 * gap) / 3
            tiles.forEachIndexed { i, t ->
                val l = pad + i * (tw + gap)
                tileColumn(c, RectF(l, top, l + tw, bottom), t.first, t.second, t.third, dp, p, on, off, dimText)
            }
        } else {
            val th = (bottom - top - 2 * gap) / 3
            tiles.forEachIndexed { i, t ->
                val tt = top + i * (th + gap)
                tileRow(c, RectF(pad, tt, w - pad, tt + th), t.first, t.second, t.third, dp, p, on, off, dimText)
            }
        }
    }

    private fun tileBg(c: Canvas, r: RectF, dp: Float, p: Pal) {
        val rad = min(16 * dp, r.height() / 2)
        c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.tile })
    }

    /** Vertical tile: label, big dot number, dot bar. */
    private fun tileColumn(
        c: Canvas, r: RectF, label: String, v: Int, charging: Boolean,
        dp: Float, p: Pal, on: Paint, off: Paint, lbl: Paint,
    ) {
        tileBg(c, r, dp, p)
        val ip = 10 * dp
        c.drawText(label, r.left + ip, r.top + ip + lbl.textSize * 0.8f, lbl)
        if (charging) bolt(c, r.right - ip - 7 * dp, r.top + ip - 1 * dp, 7 * dp, 11 * dp)

        val barH = 5 * dp
        val numTop = r.top + ip + lbl.textSize + 6 * dp
        val numBottom = r.bottom - ip - barH - 6 * dp
        val text = if (v < 0) "--" else v.toString()
        val avail = r.width() - 2 * ip
        val cell = min((numBottom - numTop) / 7f, avail / DotFont.width("100", 1f)).coerceAtLeast(1f)
        val numY = numTop + ((numBottom - numTop) - 7 * cell) / 2
        val numPaint = if (v in 0..20) Paint(on).apply { color = RED } else on
        val nw = DotFont.draw(c, text, r.left + ip, numY, cell, numPaint, off)
        if (v >= 0) {
            val pct = Paint(lbl).apply { textSize = 9 * dp }
            c.drawText("%", r.left + ip + nw + 3 * dp, numY + 7 * cell, pct)
        }
        dotBar(c, r.left + ip, r.bottom - ip - barH / 2, avail, barH, v, dp, p)
    }

    /** Horizontal tile for tall/narrow widgets. */
    private fun tileRow(
        c: Canvas, r: RectF, label: String, v: Int, charging: Boolean,
        dp: Float, p: Pal, on: Paint, off: Paint, lbl: Paint,
    ) {
        tileBg(c, r, dp, p)
        val ip = 12 * dp
        val text = if (v < 0) "--" else v.toString()
        val cell = min(r.height() * 0.5f / 7f, r.width() * 0.4f / DotFont.width("100", 1f))
        val nw = DotFont.width(text, cell)
        val numY = r.centerY() - 3.5f * cell
        val numPaint = if (v in 0..20) Paint(on).apply { color = RED } else on
        DotFont.draw(c, text, r.right - ip - nw, numY, cell, numPaint, off)

        val leftW = r.width() - 2 * ip - DotFont.width("100", cell) - 10 * dp
        c.drawText(label, r.left + ip, r.centerY() - 2 * dp, lbl)
        if (charging) bolt(c, r.left + ip + lbl.measureText(label) + 5 * dp, r.centerY() - 2 * dp - 9 * dp, 6 * dp, 9 * dp)
        dotBar(c, r.left + ip, r.centerY() + 7 * dp, leftW, 4 * dp, v, dp, p)
    }

    private fun dotBar(c: Canvas, x: Float, cy: Float, width: Float, size: Float, v: Int, dp: Float, p: Pal) {
        val n = 10
        val step = width / n
        val rr = min(size / 2, step * 0.32f)
        val filled = if (v < 0) 0 else ceil(v / 10.0).toInt()
        val onC = if (v in 0..20) RED else p.fg
        val pa = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until n) {
            pa.color = if (i < filled) onC else p.faint
            c.drawCircle(x + step * i + step / 2, cy, rr, pa)
        }
    }

    private fun bolt(c: Canvas, x: Float, y: Float, bw: Float, bh: Float) {
        val path = Path().apply {
            moveTo(x + 0.62f * bw, y)
            lineTo(x + 0.05f * bw, y + 0.58f * bh)
            lineTo(x + 0.45f * bw, y + 0.58f * bh)
            lineTo(x + 0.35f * bw, y + bh)
            lineTo(x + 0.95f * bw, y + 0.40f * bh)
            lineTo(x + 0.55f * bw, y + 0.40f * bh)
            lineTo(x + 0.70f * bw, y)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED })
    }

    // ======================= MINI 1×2 =======================

    fun renderMini(ctx: Context, s: EarState, wDp: Int, hDp: Int): Bitmap {
        val density = ctx.resources.displayMetrics.density
        val scale = min(density, 700f / maxOf(wDp, hDp).coerceAtLeast(1))
        val w = (wDp * scale).toInt().coerceAtLeast(10)
        val h = (hDp * scale).toInt().coerceAtLeast(10)
        val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawMini(Canvas(bmp), s, w.toFloat(), h.toFloat(), scale, Pal(dark))
        return bmp
    }

    private fun drawMini(c: Canvas, s: EarState, w: Float, h: Float, dp: Float, p: Pal) {
        val aa = Paint.ANTI_ALIAS_FLAG
        val radius = min(24 * dp, min(w, h) / 2)
        val card = RectF(0.5f * dp, 0.5f * dp, w - 0.5f * dp, h - 0.5f * dp)
        c.drawRoundRect(card, radius, radius, Paint(aa).apply {
            shader = LinearGradient(0f, 0f, 0f, h, p.bgTop, p.bgBottom, Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(card, radius, radius, Paint(aa).apply {
            style = Paint.Style.STROKE; strokeWidth = 1 * dp; color = p.edge
        })

        val on = Paint(aa).apply { color = p.fg }
        val off = Paint(aa).apply { color = p.unlit }
        val lbl = Paint(aa).apply {
            color = p.dim; textSize = 9f * dp; letterSpacing = 0.14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val conn = s.connected
        val items = listOf(
            Triple("L", if (conn) s.left else -1, s.leftCharging),
            Triple("R", if (conn) s.right else -1, s.rightCharging),
        )
        val caseV = if (conn) s.case else -1
        val pad = 12 * dp
        val dotR = 2.6f * dp

        if (h > w * 1.2f) {
            // ---- vertical 1×2: L / R stacked, case at the bottom ----
            c.drawCircle(w / 2, pad + dotR, dotR, Paint(aa).apply { color = if (conn) RED else p.faint })
            val footH = lbl.textSize + 4 * dp
            val top = pad + 2 * dotR + 8 * dp
            val bottom = h - pad - footH
            val blockH = (bottom - top) / 2
            val cell = min(
                (blockH - lbl.textSize - 6 * dp) / 7f,
                (w - 2 * pad) / DotFont.width("100", 1f),
            ).coerceAtLeast(1f)
            items.forEachIndexed { i, (name, v, chg) ->
                val bt = top + i * blockH
                val numH = 7 * cell
                val groupTop = bt + (blockH - (lbl.textSize + 5 * dp + numH)) / 2
                val lw = lbl.measureText(name)
                c.drawText(name, w / 2 - lw / 2, groupTop + lbl.textSize * 0.85f, lbl)
                if (chg) bolt(c, w / 2 + lw / 2 + 3 * dp, groupTop, 5 * dp, 8 * dp)
                val txt = if (v < 0) "--" else v.toString()
                val tw = DotFont.width(txt, cell)
                DotFont.draw(c, txt, w / 2 - tw / 2, groupTop + lbl.textSize + 5 * dp, cell,
                    if (v in 0..20) Paint(on).apply { color = RED } else on, off)
            }
            val caseTxt = "CASE " + (if (caseV < 0) "--" else "$caseV%")
            val cw = lbl.measureText(caseTxt)
            c.drawText(caseTxt, w / 2 - cw / 2, h - pad, lbl)
            if (s.caseCharging && caseV >= 0) bolt(c, w / 2 + cw / 2 + 3 * dp, h - pad - 8 * dp, 5 * dp, 8 * dp)
        } else {
            // ---- horizontal 2×1: L | R | C ----
            val all = items + Triple("C", caseV, s.caseCharging)
            val colW = (w - 2 * pad) / 3
            val cell = min(
                (h - 2 * pad - lbl.textSize - 5 * dp) / 7f,
                (colW - 4 * dp) / DotFont.width("100", 1f),
            ).coerceAtLeast(1f)
            val groupTop = (h - (lbl.textSize + 5 * dp + 7 * cell)) / 2
            all.forEachIndexed { i, (name, v, chg) ->
                val cx = pad + colW * i + colW / 2
                val lw = lbl.measureText(name)
                c.drawText(name, cx - lw / 2, groupTop + lbl.textSize * 0.85f, lbl)
                if (chg && v >= 0) bolt(c, cx + lw / 2 + 3 * dp, groupTop, 5 * dp, 8 * dp)
                val txt = if (v < 0) "--" else v.toString()
                val tw = DotFont.width(txt, cell)
                DotFont.draw(c, txt, cx - tw / 2, groupTop + lbl.textSize + 5 * dp, cell,
                    if (v in 0..20) Paint(on).apply { color = RED } else on, off)
            }
            c.drawCircle(w - pad * 0.7f, pad * 0.7f, dotR * 0.8f, Paint(aa).apply { color = if (conn) RED else p.faint })
        }
    }
}
