package com.kitconv.pes2fts

import android.graphics.*
import kotlin.math.abs

/** Converts a PES 2021 kit texture (2048x2048) into an FTS 15 kit (512x512). */
object KitConverter {
    // PES source box (x0,y0,x1,y1 @2048px), FTS dest box (@490px template), rotation degrees
    private class Slot(val src: IntArray, val dst: IntArray, val rot: Int, val sleeve: Int = 0) // sleeve: 1/2 = long sleeve R/L, 3/4 = short sleeve R/L, 5/6 = shorts R/L
    private val slots = listOf(
        Slot(intArrayOf(704, 40, 1350, 994), intArrayOf(175, 0, 322, 187), 0),       // body upper (back + black band)
        Slot(intArrayOf(704, 994, 1350, 1869), intArrayOf(156, 186, 335, 363), 0),   // body chest (front, wider)
        Slot(intArrayOf(672, 1916, 1376, 1990), intArrayOf(322, 0, 335, 111), 90),   // collar (skips the grey shading band above it)
        Slot(intArrayOf(0, 118, 696, 666), intArrayOf(4, 4, 153, 121), 0, 1),          // long sleeve R
        Slot(intArrayOf(1352, 118, 2048, 666), intArrayOf(343, 5, 488, 119), 0, 2),     // long sleeve L
        Slot(intArrayOf(458, 678, 760, 1230), intArrayOf(72, 114, 166, 257), 0, 3),     // short sleeve R
        Slot(intArrayOf(1290, 678, 1590, 1230), intArrayOf(326, 114, 421, 257), 0, 4),  // short sleeve L
        Slot(intArrayOf(0, 630, 384, 1172), intArrayOf(9, 261, 151, 360), -90),      // socks R
        Slot(intArrayOf(1664, 630, 2048, 1172), intArrayOf(341, 261, 482, 360), 90), // socks L
        Slot(intArrayOf(40, 1175, 650, 1920), intArrayOf(2, 366, 216, 488), 90, 5),     // shorts R
        Slot(intArrayOf(1398, 1175, 2008, 1920), intArrayOf(277, 368, 488, 488), -90, 6) // shorts L
    )
    private const val BG = 0xFF1D4074.toInt() // template background blue

    fun convert(pes: Bitmap, template: Bitmap, outSize: Int = 512): Bitmap {
        val side = minOf(pes.width, pes.height)                  // texture is square; ignore a footer/header bar below it
        val sq = if (pes.width != pes.height) Bitmap.createBitmap(pes, 0, 0, side, side) else pes
        val p = if (sq.width != 2048) Bitmap.createScaledBitmap(sq, 2048, 2048, true) else sq
        val k = outSize.toFloat() / template.width          // compose directly at final size: one resample only
        val tpl = Bitmap.createScaledBitmap(template, outSize, outSize, false)
        val tw = outSize
        val canvasBmp = Bitmap.createBitmap(tw, tw, Bitmap.Config.ARGB_8888)
        val c = Canvas(canvasBmp)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (s in slots) {
            var piece = bleedFix(Bitmap.createBitmap(p, s.src[0], s.src[1], s.src[2] - s.src[0], s.src[3] - s.src[1]))
            when (s.sleeve) {
                1, 2 -> piece = completePiece(piece, s.src[0], s.src[1], SLEEVE_POLY_R, s.sleeve == 2, 0)
                3, 4 -> piece = completePiece(piece, s.src[0], s.src[1], SHORT_POLY_R, s.sleeve == 4, 18)
                5, 6 -> piece = completePiece(piece, s.src[0], s.src[1], SHORTS_POLY_R, s.sleeve == 6, 0)
            }
            if (s.rot != 0) {
                val m = Matrix().apply { postRotate(-s.rot.toFloat()) } // PIL rotate = counter-clockwise
                piece = Bitmap.createBitmap(piece, 0, 0, piece.width, piece.height, m, true)
            }
            c.drawBitmap(piece, null, Rect(Math.round(s.dst[0] * k), Math.round(s.dst[1] * k), Math.round(s.dst[2] * k), Math.round(s.dst[3] * k)), paint)
        }
        // keep only pixels inside the template slots (magenta / blue / green)
        val a = IntArray(tw * tw); canvasBmp.getPixels(a, 0, tw, 0, 0, tw, tw)
        val t = IntArray(tw * tw); tpl.getPixels(t, 0, tw, 0, 0, tw, tw)
        val keep = BooleanArray(tw * tw) { 765 - (Color.red(t[it]) + Color.green(t[it]) + Color.blue(t[it])) > 100 }
        for (i in a.indices) if (!keep[i]) a[i] = 0            // template's white background -> transparent
        // 1-2 px gaps left by rounding the slot boxes: copy the nearest opaque pixel (3 passes = max 3 px)
        repeat(3) {
            val snap = a.copyOf()
            for (y in 0 until tw) for (x in 0 until tw) {
                val i = y * tw + x
                if (!keep[i] || Color.alpha(snap[i]) != 0) continue
                loop@ for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= tw || yy >= tw) continue
                    val n = snap[yy * tw + xx]
                    if (Color.alpha(n) != 0) { a[i] = n; break@loop }
                }
            }
        }
        // slots 6 (club badge), 7 (league badge), 8 (kit logo), 9/10 (number colours): never written, left transparent
        for ((x0, y0, x1, y1) in listOf(intArrayOf(10, 135, 60, 190), intArrayOf(10, 198, 60, 250), intArrayOf(432, 138, 482, 186), intArrayOf(446, 238, 486, 258)))
            for (y in Math.round(y0 * k) until Math.round(y1 * k)) for (x in Math.round(x0 * k) until Math.round(x1 * k)) a[y * tw + x] = 0
        canvasBmp.setPixels(a, 0, tw, 0, 0, tw, tw)
        return canvasBmp
    }

    /** Replaces ONLY the exact template-background colour that touches the crop border (never kit colours). */
    private fun bleedFix(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        val cand = BooleanArray(w * h) { near(px[it]) }
        val isBg = BooleanArray(w * h)
        val stack = IntArray(w * h); var sp = 0
        fun push(i: Int) { if (cand[i] && !isBg[i]) { isBg[i] = true; stack[sp++] = i } }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (sp > 0) {
            val i = stack[--sp]; val x = i % w; val y = i / w
            if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (y > 0) push(i - w); if (y < h - 1) push(i + w)
        }
        if (isBg.none { it } ) return src
        repeat(2) { // anti-aliased edge pixels
            val prev = isBg.copyOf()
            for (y in 0 until h) for (x in 0 until w) if (!prev[y * w + x]) {
                if ((x > 0 && prev[y * w + x - 1]) || (x < w - 1 && prev[y * w + x + 1]) ||
                    (y > 0 && prev[(y - 1) * w + x]) || (y < h - 1 && prev[(y + 1) * w + x])) isBg[y * w + x] = true
            }
        }
        for (y in 0 until h) fillLine(px, isBg, y * w, 1, w)
        for (x in 0 until w) fillLine(px, isBg, x, w, h)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    // Outline of the PES long sleeve (right sleeve, 2048 px); the left sleeve is its mirror.
    private val SLEEVE_POLY_R = intArrayOf(14,222, 604,154, 640,118, 665,125, 678,136, 688,159, 696,201,
        696,527, 688,588, 678,625, 672,652, 640,666, 604,630, 14,563)

    // Real sewn area of the PES shorts (outside it: dotted margin / shading)
    private val SHORTS_POLY_R = intArrayOf(66,1254, 650,1254, 650,1886, 66,1886)
    private val SHORT_POLY_R = intArrayOf(458,737, 668,713, 703,677, 731,691, 747,717, 760,762, 760,1089,
        747,1166, 739,1206, 703,1227, 668,1190, 458,1168)

    /** Anything outside the real piece shape (or in its outer [inset] px) is PES background/shading: replace it by
     *  extending the piece's own colours outwards (vertically first, so vertical bars stay straight). */
    private fun completePiece(src: Bitmap, x0: Int, y0: Int, poly: IntArray, mirror: Boolean, inset: Int): Bitmap {
        val w = src.width; val h = src.height
        val maskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val path = Path()
        for (i in poly.indices step 2) {
            val x = ((if (mirror) 2048 - poly[i] else poly[i]) - x0).toFloat()
            val y = (poly[i + 1] - y0).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        Canvas(maskBmp).drawPath(path, Paint().apply { color = Color.WHITE; isAntiAlias = false })
        val m = IntArray(w * h); maskBmp.getPixels(m, 0, w, 0, 0, w, h)
        var inside = BooleanArray(w * h) { Color.alpha(m[it]) != 0 }
        if (inset > 0) inside = morph(inside, w, h, inset, false, false)   // erode, also from the crop border
        val outside = BooleanArray(w * h) { !inside[it] }
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        for (x in 0 until w) fillLine(px, outside, x, w, h)   // vertical first
        for (y in 0 until h) fillLine(px, outside, y * w, 1, w)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun fillLine(px: IntArray, bg: BooleanArray, start: Int, step: Int, n: Int) {
        var last = -1
        for (i in 0 until n) { val k = start + i * step; if (!bg[k]) last = i else if (last >= 0) { px[k] = px[start + last * step]; bg[k] = false } }
        last = -1
        for (i in n - 1 downTo 0) { val k = start + i * step; if (!bg[k]) last = i else if (last >= 0) { px[k] = px[start + last * step]; bg[k] = false } }
    }

    /** Morphological closing (square window, radius r): fills the holes left by the template's digits. */
    private fun close(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray = erode(dilate(m, w, h, r), w, h, r)
    private fun dilate(m: BooleanArray, w: Int, h: Int, r: Int) = morph(m, w, h, r, true)
    private fun erode(m: BooleanArray, w: Int, h: Int, r: Int) = morph(m, w, h, r, false)
    private fun morph(m: BooleanArray, w: Int, h: Int, r: Int, grow: Boolean, edge: Boolean = !grow): BooleanArray {
        val tmp = BooleanArray(w * h); val out = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var v = !grow
            for (k in -r..r) { val xx = x + k; val s = if (xx < 0 || xx >= w) edge else m[y * w + xx]; if (grow && s) { v = true; break }; if (!grow && !s) { v = false; break } }
            tmp[y * w + x] = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            var v = !grow
            for (k in -r..r) { val yy = y + k; val s = if (yy < 0 || yy >= h) edge else tmp[yy * w + x]; if (grow && s) { v = true; break }; if (!grow && !s) { v = false; break } }
            out[y * w + x] = v
        }
        return out
    }

    private fun near(c: Int) = abs(Color.red(c) - 29) + abs(Color.green(c) - 64) + abs(Color.blue(c) - 116) < 24
}
