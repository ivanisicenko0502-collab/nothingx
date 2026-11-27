package com.example.nothingearwidget

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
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
        val bgSolid = if (dark) 0xFF161616.toInt() else 0xFFF2F2F2.toInt()
    }

    // ---- geometry shared with res/layout/widget_ear_big.xml (touch zones) ----
    const val TOP_FRAC = 0.64f      // header + tiles
    const val ROW_FRAC = 0.30f      // player row
    const val COL_PAD = 0.04f
    const val COL_TRACK = 0.66f
    const val COL_PREV = 0.08f
    const val COL_PLAY = 0.10f
    const val COL_NEXT = 0.08f

    private var imgL: Bitmap? = null
    private var imgR: Bitmap? = null
    private var imgC: Bitmap? = null

    private fun images(ctx: Context) {
        if (imgL == null) imgL = BitmapFactory.decodeResource(ctx.resources, R.drawable.ear_left)
        if (imgR == null) imgR = BitmapFactory.decodeResource(ctx.resources, R.drawable.ear_right)
        if (imgC == null) imgC = BitmapFactory.decodeResource(ctx.resources, R.drawable.ear_case)
    }

    fun render(ctx: Context, s: EarState, wDp: Int, hDp: Int): Bitmap {
        images(ctx)
        val density = ctx.resources.displayMetrics.density
        val scale = min(density, 1100f / wDp.coerceAtLeast(1))
        val w = (wDp * scale).toInt().coerceAtLeast(10)
        val h = (hDp * scale).toInt().coerceAtLeast(10)
        val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), s, MediaHub.track, w.toFloat(), h.toFloat(), scale, Pal(dark))
        return bmp
    }

    private fun draw(c: Canvas, s: EarState, t: MediaHub.Track?, w: Float, h: Float, dp: Float, p: Pal) {
        val aa = Paint.ANTI_ALIAS_FLAG
        // ---- glass card ----
        val radius = 26 * dp
        val card = RectF(0.5f * dp, 0.5f * dp, w - 0.5f * dp, h - 0.5f * dp)
        c.drawRoundRect(card, radius, radius, Paint(aa).apply {
            shader = LinearGradient(0f, 0f, 0f, h, p.bgTop, p.bgBottom, Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(card, radius, radius, Paint(aa).apply {
            shader = RadialGradient(w * 0.15f, 0f, w * 0.7f, 0x1AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(card, radius, radius, Paint(aa).apply {
            style = Paint.Style.STROKE; strokeWidth = 1 * dp; color = p.edge
        })

        val on = Paint(aa).apply { color = p.fg }
        val off = Paint(aa).apply { color = p.unlit }
        val lbl = Paint(aa).apply {
            color = p.dim; textSize = 9.5f * dp; letterSpacing = 0.14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val pad = 14 * dp

        // ---- header ----
        val hCell = 1.4f * dp
        var title = DotFont.sanitize(s.deviceName).ifBlank { "NOTHING EAR" }
        if (DotFont.width(title, hCell) > w * 0.5f) title = "NOTHING EAR"
        DotFont.draw(c, title, pad + 2 * dp, pad, hCell, on)
        val headerH = 7 * hCell
        val status = when {
            !s.connected -> "OFFLINE"
            EarLiveService.running -> AncMode.label(s.anc).ifEmpty { "LIVE" }
            else -> AncMode.label(s.anc)
        }
        val dotR = 3.2f * dp
        val dotCx = w - pad - dotR
        val dotCy = pad + headerH / 2
        c.drawCircle(dotCx, dotCy, dotR, Paint(aa).apply { color = if (s.connected) RED else p.faint })
        c.drawText(status, dotCx - dotR - 6 * dp - lbl.measureText(status), dotCy + lbl.textSize * 0.36f, lbl)

        // ---- tiles ----
        val top = pad + headerH + 9 * dp
        val bottom = h * TOP_FRAC - 2 * dp
        val gap = 8 * dp
        val tw = (w - 2 * pad - 2 * gap) / 3
        val conn = s.connected
        val tiles = listOf(
            arrayOf<Any?>("LEFT", if (conn) s.left else -1, s.leftCharging, imgL, 0.40f),
            arrayOf<Any?>("RIGHT", if (conn) s.right else -1, s.rightCharging, imgR, 0.40f),
            arrayOf<Any?>("CASE", if (conn) s.case else -1, s.caseCharging, imgC, 0.50f),
        )
        tiles.forEachIndexed { i, a ->
            val l = pad + i * (tw + gap)
            photoTile(
                c, RectF(l, top, l + tw, bottom), a[0] as String, a[1] as Int, a[2] as Boolean,
                a[3] as Bitmap?, a[4] as Float, conn, dp, p, on, off, lbl,
            )
        }

        // ---- player ----
        player(c, t, w, h, dp, p, lbl)
    }

    private fun photoTile(
        c: Canvas, r: RectF, label: String, v: Int, charging: Boolean, img: Bitmap?, imgFrac: Float,
        conn: Boolean, dp: Float, p: Pal, on: Paint, off: Paint, lbl: Paint,
    ) {
        tileBg(c, r, dp, p)
        val ip = 10 * dp
        // photo on the right side of the tile
        if (img != null) {
            val boxW = r.width() * imgFrac
            val boxH = r.height() - 8 * dp
            val sc = min(boxW / img.width, boxH / img.height)
            val iw = img.width * sc
            val ih = img.height * sc
            val dst = RectF(r.right - 6 * dp - iw, r.centerY() - ih / 2, r.right - 6 * dp, r.centerY() + ih / 2)
            val ip2 = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = if (conn) 255 else 90 }
            c.save()
            val rad = min(16 * dp, r.height() / 2)
            c.clipPath(Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) })
            c.drawBitmap(img, null, dst, ip2)
            c.restore()
        }
        c.drawText(label, r.left + ip, r.top + ip + lbl.textSize * 0.8f, lbl)
        if (charging && v >= 0) bolt(c, r.left + ip + lbl.measureText(label) + 4 * dp, r.top + ip - 1 * dp, 6 * dp, 10 * dp)

        val leftW = r.width() * (1 - imgFrac) - ip
        val barH = 4.5f * dp
        val numTop = r.top + ip + lbl.textSize + 5 * dp
        val numBottom = r.bottom - ip - barH - 5 * dp
        val text = if (v < 0) "--" else v.toString()
        val cell = min((numBottom - numTop) / 7f, leftW / DotFont.width("100", 1f)).coerceAtLeast(1f)
        val numY = numTop + ((numBottom - numTop) - 7 * cell) / 2
        DotFont.draw(c, text, r.left + ip, numY, cell, if (v in 0..20) Paint(on).apply { color = RED } else on, off)
        dotBar(c, r.left + ip, r.bottom - ip - barH / 2, leftW, barH, v, dp, p)
    }

    private fun player(c: Canvas, t: MediaHub.Track?, w: Float, h: Float, dp: Float, p: Pal, lbl: Paint) {
        val aa = Paint.ANTI_ALIAS_FLAG
        val y0 = h * TOP_FRAC
        val rowH = h * ROW_FRAC
        val cy = y0 + rowH / 2
        val x0 = w * COL_PAD
        val trackEnd = w * (COL_PAD + COL_TRACK)

        // cover
        val art = rowH * 0.78f
        val artR = RectF(x0 + 2 * dp, cy - art / 2, x0 + 2 * dp + art, cy + art / 2)
        val rad = 10 * dp
        if (t?.art != null) {
            c.save()
            c.clipPath(Path().apply { addRoundRect(artR, rad, rad, Path.Direction.CW) })
            c.drawBitmap(t.art, null, artR, Paint(aa or Paint.FILTER_BITMAP_FLAG))
            c.restore()
        } else {
            c.drawRoundRect(artR, rad, rad, Paint(aa).apply { color = p.tile })
            c.drawCircle(artR.centerX(), artR.centerY(), art * 0.09f, Paint(aa).apply { color = RED })
        }

        // title / artist / progress
        val tx = artR.right + 10 * dp
        val maxW = (trackEnd - tx).coerceAtLeast(10f)
        val titleP = TextPaint(aa).apply {
            color = p.fg; textSize = 12.5f * dp
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val artistP = TextPaint(aa).apply { color = p.dim; textSize = 10.5f * dp }
        val playing = t != null && t.title.isNotEmpty()
        val titleS = if (playing) t!!.title else "NOTHING PLAYING"
        val tP = if (playing) titleP else TextPaint(lbl)
        val ty = cy - 4 * dp
        c.drawText(TextUtils.ellipsize(titleS, tP, maxW, TextUtils.TruncateAt.END).toString(), tx, ty, tP)
        if (playing && t!!.artist.isNotEmpty()) {
            c.drawText(TextUtils.ellipsize(t.artist, artistP, maxW, TextUtils.TruncateAt.END).toString(), tx, ty + 13 * dp, artistP)
        }
        if (playing && t!!.duration > 0) {
            val py = ty + 21 * dp
            val bar = Paint(aa).apply { strokeWidth = 3 * dp; strokeCap = Paint.Cap.ROUND }
            bar.color = p.faint
            c.drawLine(tx, py, trackEnd - 6 * dp, py, bar)
            val frac = (t.positionNow().toFloat() / t.duration).coerceIn(0f, 1f)
            bar.color = p.fg
            c.drawLine(tx, py, tx + (trackEnd - 6 * dp - tx) * frac, py, bar)
        }

        // buttons
        val prevCx = w * (COL_PAD + COL_TRACK + COL_PREV / 2)
        val playCx = w * (COL_PAD + COL_TRACK + COL_PREV + COL_PLAY / 2)
        val nextCx = w * (COL_PAD + COL_TRACK + COL_PREV + COL_PLAY + COL_NEXT / 2)
        val icon = Paint(aa).apply { color = p.fg }
        val sz = min(10 * dp, rowH * 0.22f)
        skip(c, prevCx, cy, sz, false, icon)
        skip(c, nextCx, cy, sz, true, icon)
        val pr = min(w * COL_PLAY, rowH) * 0.42f
        c.drawCircle(playCx, cy, pr, Paint(aa).apply { color = p.fg })
        val inner = Paint(aa).apply { color = p.bgSolid }
        if (t?.playing == true) {
            val bw = pr * 0.20f; val bh = pr * 0.80f
            c.drawRoundRect(RectF(playCx - bw * 1.6f, cy - bh / 2, playCx - bw * 0.6f, cy + bh / 2), 2 * dp, 2 * dp, inner)
            c.drawRoundRect(RectF(playCx + bw * 0.6f, cy - bh / 2, playCx + bw * 1.6f, cy + bh / 2), 2 * dp, 2 * dp, inner)
        } else {
            val a = pr * 0.45f
            c.drawPath(Path().apply {
                moveTo(playCx - a * 0.7f, cy - a); lineTo(playCx + a, cy); lineTo(playCx - a * 0.7f, cy + a); close()
            }, inner)
        }
    }

    private fun skip(c: Canvas, cx: Float, cy: Float, sz: Float, forward: Boolean, paint: Paint) {
        val d = if (forward) 1f else -1f
        c.drawPath(Path().apply {
            moveTo(cx - d * sz * 0.6f, cy - sz * 0.6f)
            lineTo(cx + d * sz * 0.35f, cy)
            lineTo(cx - d * sz * 0.6f, cy + sz * 0.6f)
            close()
        }, paint)
        val bx = cx + d * sz * 0.45f
        c.drawRect(minOf(bx, bx + d * sz * 0.18f), cy - sz * 0.6f, maxOf(bx, bx + d * sz * 0.18f), cy + sz * 0.6f, paint)
    }

    private fun tileBg(c: Canvas, r: RectF, dp: Float, p: Pal) {
        val rad = min(16 * dp, r.height() / 2)
        c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.tile })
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
