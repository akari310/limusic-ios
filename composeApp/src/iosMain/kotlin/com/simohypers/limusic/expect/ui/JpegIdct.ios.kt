package com.simohypers.limusic.expect.ui

/**
 * Pure-Kotlin baseline (SOF0) JPEG decoder implementing libjpeg-turbo's exact integer
 * scaled IDCT paths (`jpeg_idct_4x4` for 1/2 scale, `jpeg_idct_2x2` for 1/4 scale) and
 * `jdcolor.c` YCbCr-to-RGB conversion (plus `h2v2_fancy_upsample` for 4:2:0).
 *
 * Used on iOS for exact parity with:
 * - Windows (`limusic` PC / Chromium `libjpeg-turbo`): `4:4:4` `120x120` covers decode via
 *   `jpeg_idct_4x4` straight to `60x60` before Skia CPU bilinear to `32x32`.
 * - Android (`limusic-android` / Coil 3 `BitmapFactoryDecoder`): `inSampleSize = 2` (`400x225 -> 200x112`)
 *   and `inSampleSize = 4` (`544x544 -> 136x136`) decode via `jpeg_idct_4x4` / `jpeg_idct_2x2`.
 *
 * Returns null for progressive (SOF2), CMYK/4-component, or malformed JPEGs so callers fall back
 * to Skia's decoded bitmap cleanly.
 */
internal class DecodedRgb(
    val width: Int,
    val height: Int,
    val pixels: IntArray, // packed 0xFFRRGGBB
    val is444: Boolean,
)

/** Quick header peek: true if [bytes] is a baseline SOF0 3-component 4:4:4 JPEG. */
internal fun peekJpegHeader(bytes: ByteArray): Triple<Int, Int, Boolean>? {
    if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
    var i = 2
    while (i + 3 < bytes.size) {
        if (bytes[i] != 0xFF.toByte()) {
            i++
            continue
        }
        while (i < bytes.size && bytes[i] == 0xFF.toByte()) i++
        if (i >= bytes.size) return null
        val m = bytes[i].toInt() and 0xFF
        i++
        if (m == 0xD9 || m == 0xDA) return null
        if (m == 0x01 || m in 0xD0..0xD7) continue
        if (i + 1 >= bytes.size) return null
        val len = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
        if (len < 2 || i + len > bytes.size) return null
        if (m == 0xC0) {
            if (len < 17) return null
            val prec = bytes[i + 2].toInt() and 0xFF
            val h = ((bytes[i + 3].toInt() and 0xFF) shl 8) or (bytes[i + 4].toInt() and 0xFF)
            val w = ((bytes[i + 5].toInt() and 0xFF) shl 8) or (bytes[i + 6].toInt() and 0xFF)
            val nf = bytes[i + 7].toInt() and 0xFF
            if (prec != 8 || w <= 0 || h <= 0 || nf != 3) return null
            val hv0 = bytes[i + 9].toInt() and 0xFF
            val hv1 = bytes[i + 12].toInt() and 0xFF
            val hv2 = bytes[i + 15].toInt() and 0xFF
            val is444 = hv0 == 0x11 && hv1 == 0x11 && hv2 == 0x11
            return Triple(w, h, is444)
        }
        if (m in 0xC1..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return null
        i += len
    }
    return null
}

/**
 * Decodes a baseline SOF0 JPEG at [scaleDenom] = 2 (`jpeg_idct_4x4`, 1/2 size) or 4 (`jpeg_idct_2x2`, 1/4 size).
 * Supports 4:4:4 (1x1), 4:2:0 (2x2), 4:2:2 (2x1), and grayscale (1 component).
 */
internal fun decodeJpegScaled(
    bytes: ByteArray,
    scaleDenom: Int,
): DecodedRgb? {
    if (scaleDenom != 2 && scaleDenom != 4) return null
    if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
    val blockOut = if (scaleDenom == 2) 4 else 2

    val qtables = Array<IntArray?>(4) { null }
    val dcHuff = Array<HuffTable?>(4) { null }
    val acHuff = Array<HuffTable?>(4) { null }
    var restartInterval = 0
    var width = 0
    var height = 0
    var nf = 0
    val compId = IntArray(3)
    val compH = IntArray(3)
    val compV = IntArray(3)
    val compQ = IntArray(3)
    var maxH = 1
    var maxV = 1
    var sawSof0 = false
    var sosPos = -1
    val scanDc = IntArray(3)
    val scanAc = IntArray(3)

    var pos = 2
    while (pos < bytes.size) {
        if (bytes[pos] != 0xFF.toByte()) {
            pos++
            continue
        }
        while (pos < bytes.size && bytes[pos] == 0xFF.toByte()) pos++
        if (pos >= bytes.size) return null
        val m = bytes[pos].toInt() and 0xFF
        pos++
        if (m == 0xD9) return null
        if (m == 0x01 || m in 0xD0..0xD7) continue
        if (pos + 1 >= bytes.size) return null
        val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
        val segEnd = pos + segLen
        if (segLen < 2 || segEnd > bytes.size) return null
        var p = pos + 2

        when (m) {
            0xDB -> { // DQT
                while (p < segEnd) {
                    val info = bytes[p++].toInt() and 0xFF
                    val pq = info ushr 4
                    val tq = info and 0x0F
                    if (tq > 3 || pq > 1) return null
                    val qt = IntArray(64)
                    if (pq == 0) {
                        if (p + 64 > segEnd) return null
                        for (k in 0 until 64) qt[ZIGZAG[k]] = bytes[p++].toInt() and 0xFF
                    } else {
                        if (p + 128 > segEnd) return null
                        for (k in 0 until 64) {
                            val hi = bytes[p++].toInt() and 0xFF
                            val lo = bytes[p++].toInt() and 0xFF
                            qt[ZIGZAG[k]] = (hi shl 8) or lo
                        }
                    }
                    qtables[tq] = qt
                }
            }
            0xC4 -> { // DHT
                while (p < segEnd) {
                    if (p + 17 > segEnd) return null
                    val info = bytes[p++].toInt() and 0xFF
                    val tc = info ushr 4
                    val th = info and 0x0F
                    if (tc > 1 || th > 3) return null
                    val counts = IntArray(16)
                    var total = 0
                    for (b in 0 until 16) {
                        val c = bytes[p++].toInt() and 0xFF
                        counts[b] = c
                        total += c
                    }
                    if (p + total > segEnd) return null
                    val vals = IntArray(total)
                    for (k in 0 until total) vals[k] = bytes[p++].toInt() and 0xFF
                    val ht = buildHuffTable(counts, vals)
                    if (tc == 0) dcHuff[th] = ht else acHuff[th] = ht
                }
            }
            0xDD -> { // DRI
                if (segLen != 4) return null
                restartInterval = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
            }
            0xC0 -> { // SOF0
                val prec = bytes[p++].toInt() and 0xFF
                height = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
                p += 2
                width = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
                p += 2
                nf = bytes[p++].toInt() and 0xFF
                if (prec != 8 || width <= 0 || height <= 0 || (nf != 1 && nf != 3)) return null
                maxH = 1
                maxV = 1
                for (c in 0 until nf) {
                    compId[c] = bytes[p++].toInt() and 0xFF
                    val hv = bytes[p++].toInt() and 0xFF
                    val ch = hv ushr 4
                    val cv = hv and 0x0F
                    if ((ch != 1 && ch != 2) || (cv != 1 && cv != 2)) return null
                    compH[c] = ch
                    compV[c] = cv
                    compQ[c] = bytes[p++].toInt() and 0xFF
                    if (ch > maxH) maxH = ch
                    if (cv > maxV) maxV = cv
                }
                sawSof0 = true
            }
            0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF -> return null
            0xDA -> { // SOS
                if (!sawSof0) return null
                val ns = bytes[p++].toInt() and 0xFF
                if (ns != nf) return null
                for (s in 0 until ns) {
                    val id = bytes[p++].toInt() and 0xFF
                    val tdta = bytes[p++].toInt() and 0xFF
                    var idx = -1
                    for (c in 0 until nf) if (compId[c] == id) idx = c
                    if (idx < 0) return null
                    scanDc[idx] = tdta ushr 4
                    scanAc[idx] = tdta and 0x0F
                }
                sosPos = segEnd
                break
            }
        }
        pos = segEnd
    }
    if (!sawSof0 || sosPos < 0) return null

    // Validate tables.
    val qts = Array(nf) { c -> qtables[compQ[c]] ?: return null }
    val dcs = Array(nf) { c -> dcHuff[scanDc[c]] ?: return null }
    val acs = Array(nf) { c -> acHuff[scanAc[c]] ?: return null }

    // Scaled output dimensions match libjpeg-turbo's jdiv_round_up(dim * scaleDenom, 8) -> wait:
    // libjpeg-turbo uses ceil(dim * num / denom) = (dim + scaleDenom - 1) / scaleDenom.
    val outW = (width + scaleDenom - 1) / scaleDenom
    val outH = (height + scaleDenom - 1) / scaleDenom
    val mcuW = maxH * 8
    val mcuH = maxV * 8
    val mcusX = (width + mcuW - 1) / mcuW
    val mcusY = (height + mcuH - 1) / mcuH

    val planes =
        Array(nf) { c ->
            val pw = mcusX * compH[c] * blockOut
            val ph = mcusY * compV[c] * blockOut
            IntArray(pw * ph)
        }
    val planeW = IntArray(nf) { c -> mcusX * compH[c] * blockOut }

    val reader = JpegBitReader(bytes, sosPos)
    val dcPred = IntArray(nf)
    val block = IntArray(64)
    val outBlk = IntArray(blockOut * blockOut)
    var mcusSinceRestart = 0

    for (my in 0 until mcusY) {
        for (mx in 0 until mcusX) {
            if (restartInterval > 0 && mcusSinceRestart == restartInterval) {
                if (!reader.consumeRestart()) return null
                for (c in 0 until nf) dcPred[c] = 0
                mcusSinceRestart = 0
            }
            for (c in 0 until nf) {
                val qt = qts[c]
                val dcHt = dcs[c]
                val acHt = acs[c]
                val ch = compH[c]
                val cv = compV[c]
                val plane = planes[c]
                val pw = planeW[c]
                for (bv in 0 until cv) {
                    for (bh in 0 until ch) {
                        for (k in 0 until 64) block[k] = 0
                        val s = reader.decodeHuff(dcHt)
                        if (s < 0) return null
                        val diff = reader.receiveExtend(s)
                        val dc = dcPred[c] + diff
                        dcPred[c] = dc
                        block[0] = dc * qt[0]
                        var k = 1
                        while (k < 64) {
                            val rs = reader.decodeHuff(acHt)
                            if (rs < 0) return null
                            if (rs == 0) break
                            val r = rs ushr 4
                            val acsLen = rs and 0x0F
                            if (acsLen == 0) {
                                if (r == 15) {
                                    k += 16
                                    continue
                                }
                                break
                            }
                            k += r
                            if (k >= 64) return null
                            block[ZIGZAG[k]] = reader.receiveExtend(acsLen) * qt[ZIGZAG[k]]
                            k++
                        }
                        if (blockOut == 4) idct4x4Turbo(block, outBlk) else idct2x2Turbo(block, outBlk)
                        val dstX = (mx * ch + bh) * blockOut
                        val dstY = (my * cv + bv) * blockOut
                        for (ry in 0 until blockOut) {
                            val rowOff = (dstY + ry) * pw + dstX
                            val srcOff = ry * blockOut
                            for (rx in 0 until blockOut) {
                                plane[rowOff + rx] = outBlk[srcOff + rx]
                            }
                        }
                    }
                }
            }
            mcusSinceRestart++
        }
    }

    val is444 = nf == 3 && compH[0] == 1 && compV[0] == 1 && compH[1] == 1 && compV[1] == 1 && compH[2] == 1 && compV[2] == 1
    val pixels = IntArray(outW * outH)
    if (nf == 1) {
        val yPlane = planes[0]
        val yStride = planeW[0]
        for (y in 0 until outH) {
            val yOff = y * yStride
            val oOff = y * outW
            for (x in 0 until outW) {
                val g = yPlane[yOff + x]
                pixels[oOff + x] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
            }
        }
        return DecodedRgb(outW, outH, pixels, is444 = false)
    }

    val yPlane = planes[0]
    val yStride = planeW[0]
    val cbPlane =
        if (compH[1] == maxH && compV[1] == maxV) {
            planes[1]
        } else {
            upsampleFancy(planes[1], planeW[1], compH[1], compV[1], maxH, maxV, outW, outH)
        }
    val crPlane =
        if (compH[2] == maxH && compV[2] == maxV) {
            planes[2]
        } else {
            upsampleFancy(planes[2], planeW[2], compH[2], compV[2], maxH, maxV, outW, outH)
        }
    val cStride = if (compH[1] == maxH && compV[1] == maxV) planeW[1] else outW

    for (y in 0 until outH) {
        val yOff = y * yStride
        val cOff = y * cStride
        val oOff = y * outW
        for (x in 0 until outW) {
            val yy = yPlane[yOff + x]
            val cb = cbPlane[cOff + x] - 128
            val cr = crPlane[cOff + x] - 128
            // Exact libjpeg-turbo jdcolor.c SCALEBITS = 16, ONE_HALF = 32768.
            val r = (yy + ((91881 * cr + 32768) shr 16)).coerceIn(0, 255)
            val g = (yy + ((-22554 * cb - 46802 * cr + 32768) shr 16)).coerceIn(0, 255)
            val b = (yy + ((116130 * cb + 32768) shr 16)).coerceIn(0, 255)
            pixels[oOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return DecodedRgb(outW, outH, pixels, is444 = is444)
}

/** libjpeg-turbo `h2v2_fancy_upsample` / `h2v1_fancy_upsample` / `h1v2_fancy_upsample`. */
private fun upsampleFancy(
    src: IntArray,
    srcStride: Int,
    ch: Int,
    cv: Int,
    maxH: Int,
    maxV: Int,
    outW: Int,
    outH: Int,
): IntArray {
    val scaleX = maxH / ch
    val scaleY = maxV / cv
    val cw = (outW + scaleX - 1) / scaleX
    val cRows = (outH + scaleY - 1) / scaleY
    if (scaleX == 2 && scaleY == 2) {
        val oh = IntArray(cRows * outW)
        for (y in 0 until cRows) {
            val sRow = y * srcStride
            val dRow = y * outW
            for (x in 0 until cw) {
                val cc = src[sRow + x]
                val cl = src[sRow + if (x > 0) x - 1 else 0]
                val cr = src[sRow + if (x + 1 < cw) x + 1 else cw - 1]
                val dx = x * 2
                if (dx < outW) oh[dRow + dx] = cc * 3 + cl
                if (dx + 1 < outW) oh[dRow + dx + 1] = cc * 3 + cr
            }
        }
        val out = IntArray(outH * outW)
        for (y in 0 until cRows) {
            val uRow = (if (y > 0) y - 1 else 0) * outW
            val mRow = y * outW
            val dRow = (if (y + 1 < cRows) y + 1 else cRows - 1) * outW
            val dy0 = y * 2
            val dy1 = dy0 + 1
            if (dy0 < outH) {
                val oOff = dy0 * outW
                for (x in 0 until outW) out[oOff + x] = ((oh[mRow + x] * 3 + oh[uRow + x] + 8) shr 4).coerceIn(0, 255)
            }
            if (dy1 < outH) {
                val oOff = dy1 * outW
                for (x in 0 until outW) out[oOff + x] = ((oh[mRow + x] * 3 + oh[dRow + x] + 7) shr 4).coerceIn(0, 255)
            }
        }
        return out
    }
    if (scaleX == 2 && scaleY == 1) {
        val out = IntArray(outH * outW)
        for (y in 0 until outH) {
            val sRow = y * srcStride
            val dRow = y * outW
            for (x in 0 until cw) {
                val cc = src[sRow + x]
                val cl = src[sRow + if (x > 0) x - 1 else 0]
                val cr = src[sRow + if (x + 1 < cw) x + 1 else cw - 1]
                val dx = x * 2
                if (dx < outW) out[dRow + dx] = ((cc * 3 + cl + 1) shr 2).coerceIn(0, 255)
                if (dx + 1 < outW) out[dRow + dx + 1] = ((cc * 3 + cr + 2) shr 2).coerceIn(0, 255)
            }
        }
        return out
    }
    if (scaleX == 1 && scaleY == 2) {
        val out = IntArray(outH * outW)
        for (y in 0 until cRows) {
            val uRow = (if (y > 0) y - 1 else 0) * srcStride
            val mRow = y * srcStride
            val dRow = (if (y + 1 < cRows) y + 1 else cRows - 1) * srcStride
            val dy0 = y * 2
            val dy1 = dy0 + 1
            if (dy0 < outH) {
                val oOff = dy0 * outW
                for (x in 0 until outW) out[oOff + x] = ((src[mRow + x] * 3 + src[uRow + x] + 1) shr 2).coerceIn(0, 255)
            }
            if (dy1 < outH) {
                val oOff = dy1 * outW
                for (x in 0 until outW) out[oOff + x] = ((src[mRow + x] * 3 + src[dRow + x] + 2) shr 2).coerceIn(0, 255)
            }
        }
        return out
    }
    val out = IntArray(outH * outW)
    for (y in 0 until outH) {
        val sy = (y / scaleY) * srcStride
        val oy = y * outW
        for (x in 0 until outW) out[oy + x] = src[sy + x / scaleX]
    }
    return out
}

/** Exact libjpeg-turbo `jidctred.c` `jpeg_idct_4x4` (1/2 DCT scaling). */
private fun idct4x4Turbo(
    b: IntArray,
    out: IntArray,
) {
    val ws = IntArray(32)
    for (c in 0 until 8) {
        if (c == 4) continue
        if ((b[c + 8] or b[c + 16] or b[c + 24] or b[c + 40] or b[c + 48] or b[c + 56]) == 0) {
            val dc = b[c] shl PASS1_BITS
            ws[c] = dc
            ws[c + 8] = dc
            ws[c + 16] = dc
            ws[c + 24] = dc
            continue
        }
        val tmp0 = b[c].toLong() shl (CONST_BITS + 1)
        val tmp2 = b[c + 16].toLong() * FIX_1_847759065 + b[c + 48].toLong() * -FIX_0_765366865
        val tmp10 = tmp0 + tmp2
        val tmp12 = tmp0 - tmp2
        val z1 = b[c + 56].toLong()
        val z2 = b[c + 40].toLong()
        val z3 = b[c + 24].toLong()
        val z4 = b[c + 8].toLong()
        val t0 = z1 * -FIX_0_211164243 + z2 * FIX_1_451774981 + z3 * -FIX_2_172734803 + z4 * FIX_1_061594337
        val t2 = z1 * -FIX_0_509795579 + z2 * -FIX_0_601344887 + z3 * FIX_0_899976223 + z4 * FIX_2_562915447
        val sh = CONST_BITS - PASS1_BITS + 1
        ws[c] = descale(tmp10 + t2, sh)
        ws[c + 24] = descale(tmp10 - t2, sh)
        ws[c + 8] = descale(tmp12 + t0, sh)
        ws[c + 16] = descale(tmp12 - t0, sh)
    }
    for (r in 0 until 4) {
        val w = r * 8
        val o = r * 4
        if ((ws[w + 1] or ws[w + 2] or ws[w + 3] or ws[w + 5] or ws[w + 6] or ws[w + 7]) == 0) {
            val dc = (descale(ws[w].toLong(), PASS1_BITS + 3) + 128).coerceIn(0, 255)
            out[o] = dc
            out[o + 1] = dc
            out[o + 2] = dc
            out[o + 3] = dc
            continue
        }
        val tmp0 = ws[w].toLong() shl (CONST_BITS + 1)
        val tmp2 = ws[w + 2].toLong() * FIX_1_847759065 + ws[w + 6].toLong() * -FIX_0_765366865
        val tmp10 = tmp0 + tmp2
        val tmp12 = tmp0 - tmp2
        val z1 = ws[w + 7].toLong()
        val z2 = ws[w + 5].toLong()
        val z3 = ws[w + 3].toLong()
        val z4 = ws[w + 1].toLong()
        val t0 = z1 * -FIX_0_211164243 + z2 * FIX_1_451774981 + z3 * -FIX_2_172734803 + z4 * FIX_1_061594337
        val t2 = z1 * -FIX_0_509795579 + z2 * -FIX_0_601344887 + z3 * FIX_0_899976223 + z4 * FIX_2_562915447
        val sh = CONST_BITS + PASS1_BITS + 4
        out[o] = (descale(tmp10 + t2, sh) + 128).coerceIn(0, 255)
        out[o + 3] = (descale(tmp10 - t2, sh) + 128).coerceIn(0, 255)
        out[o + 1] = (descale(tmp12 + t0, sh) + 128).coerceIn(0, 255)
        out[o + 2] = (descale(tmp12 - t0, sh) + 128).coerceIn(0, 255)
    }
}

/** Exact libjpeg-turbo `jidctred.c` `jpeg_idct_2x2` (1/4 DCT scaling). */
private fun idct2x2Turbo(
    b: IntArray,
    out: IntArray,
) {
    val ws = IntArray(16)
    for (c in 0 until 8) {
        if (c == 2 || c == 4 || c == 6) continue
        if ((b[c + 8] or b[c + 24] or b[c + 40] or b[c + 56]) == 0) {
            val dc = b[c] shl PASS1_BITS
            ws[c] = dc
            ws[c + 8] = dc
            continue
        }
        val tmp10 = b[c].toLong() shl (CONST_BITS + 2)
        val tmp0 =
            b[c + 56].toLong() * -FIX_0_720959822 +
                b[c + 40].toLong() * FIX_0_850430095 +
                b[c + 24].toLong() * -FIX_1_272758580 +
                b[c + 8].toLong() * FIX_3_624509785
        val sh = CONST_BITS - PASS1_BITS + 2
        ws[c] = descale(tmp10 + tmp0, sh)
        ws[c + 8] = descale(tmp10 - tmp0, sh)
    }
    for (r in 0 until 2) {
        val w = r * 8
        val o = r * 2
        if ((ws[w + 1] or ws[w + 3] or ws[w + 5] or ws[w + 7]) == 0) {
            val dc = (descale(ws[w].toLong(), PASS1_BITS + 3) + 128).coerceIn(0, 255)
            out[o] = dc
            out[o + 1] = dc
            continue
        }
        val tmp10 = ws[w].toLong() shl (CONST_BITS + 2)
        val tmp0 =
            ws[w + 7].toLong() * -FIX_0_720959822 +
                ws[w + 5].toLong() * FIX_0_850430095 +
                ws[w + 3].toLong() * -FIX_1_272758580 +
                ws[w + 1].toLong() * FIX_3_624509785
        val sh = CONST_BITS + PASS1_BITS + 5
        out[o] = (descale(tmp10 + tmp0, sh) + 128).coerceIn(0, 255)
        out[o + 1] = (descale(tmp10 - tmp0, sh) + 128).coerceIn(0, 255)
    }
}

private fun descale(
    x: Long,
    n: Int,
): Int = ((x + (1L shl (n - 1))) shr n).toInt()

private class HuffTable(
    val minCode: IntArray,
    val maxCode: IntArray,
    val valOffset: IntArray,
    val vals: IntArray,
    val fastLen: IntArray,
    val fastVal: IntArray,
)

private fun buildHuffTable(
    counts: IntArray,
    vals: IntArray,
): HuffTable {
    val minCode = IntArray(17)
    val maxCode = IntArray(17) { -1 }
    val valOffset = IntArray(17)
    val fastLen = IntArray(256)
    val fastVal = IntArray(256)
    var code = 0
    var si = 0
    for (bits in 1..16) {
        val cnt = counts[bits - 1]
        if (cnt > 0) {
            valOffset[bits] = si - code
            minCode[bits] = code
            if (bits <= 8) {
                val shift = 8 - bits
                for (k in 0 until cnt) {
                    val v = vals[si + k]
                    val start = (code + k) shl shift
                    val end = start + (1 shl shift)
                    for (idx in start until end) {
                        fastLen[idx] = bits
                        fastVal[idx] = v
                    }
                }
            }
            si += cnt
            code += cnt
            maxCode[bits] = code - 1
        }
        code = code shl 1
    }
    return HuffTable(minCode, maxCode, valOffset, vals, fastLen, fastVal)
}

private class JpegBitReader(
    private val data: ByteArray,
    private var pos: Int,
) {
    private var bitBuf = 0
    private var bitCnt = 0
    private var hitMarker = false

    private fun ensure(n: Int) {
        while (bitCnt < n) {
            if (hitMarker || pos >= data.size) {
                bitBuf = bitBuf shl 8
                bitCnt += 8
                continue
            }
            val b = data[pos++].toInt() and 0xFF
            if (b == 0xFF) {
                if (pos >= data.size) {
                    hitMarker = true
                    continue
                }
                val b2 = data[pos].toInt() and 0xFF
                if (b2 == 0x00) {
                    pos++
                    bitBuf = (bitBuf shl 8) or 0xFF
                    bitCnt += 8
                } else {
                    pos-- // leave marker for consumeRestart
                    hitMarker = true
                    continue
                }
            } else {
                bitBuf = (bitBuf shl 8) or b
                bitCnt += 8
            }
        }
    }

    fun decodeHuff(ht: HuffTable): Int {
        if (bitCnt < 8) ensure(8)
        val look = (bitBuf ushr (bitCnt - 8)) and 0xFF
        val fl = ht.fastLen[look]
        if (fl > 0) {
            bitCnt -= fl
            return ht.fastVal[look]
        }
        var code = 0
        for (bits in 1..16) {
            if (bitCnt < 1) ensure(1)
            bitCnt--
            code = (code shl 1) or ((bitBuf ushr bitCnt) and 1)
            if (code <= ht.maxCode[bits]) {
                val idx = ht.valOffset[bits] + code
                return if (idx in ht.vals.indices) ht.vals[idx] else -1
            }
        }
        return -1
    }

    fun receiveExtend(len: Int): Int {
        if (len == 0) return 0
        if (bitCnt < len) ensure(len)
        bitCnt -= len
        val v = (bitBuf ushr bitCnt) and ((1 shl len) - 1)
        return if (v < (1 shl (len - 1))) v - ((1 shl len) - 1) else v
    }

    fun consumeRestart(): Boolean {
        bitBuf = 0
        bitCnt = 0
        hitMarker = false
        while (pos + 1 < data.size && data[pos] == 0xFF.toByte() && data[pos + 1] == 0xFF.toByte()) pos++
        if (pos + 1 >= data.size || data[pos] != 0xFF.toByte()) return false
        val m = data[pos + 1].toInt() and 0xFF
        if (m !in 0xD0..0xD7) return false
        pos += 2
        return true
    }
}

private const val CONST_BITS = 13
private const val PASS1_BITS = 2
private const val FIX_0_211164243 = 1730L
private const val FIX_0_509795579 = 4176L
private const val FIX_0_601344887 = 4926L
private const val FIX_0_720959822 = 5906L
private const val FIX_0_765366865 = 6270L
private const val FIX_0_850430095 = 6967L
private const val FIX_0_899976223 = 7373L
private const val FIX_1_061594337 = 8697L
private const val FIX_1_272758580 = 10426L
private const val FIX_1_451774981 = 11893L
private const val FIX_1_847759065 = 15137L
private const val FIX_2_172734803 = 17799L
private const val FIX_2_562915447 = 20995L
private const val FIX_3_624509785 = 29692L

private val ZIGZAG =
    intArrayOf(
        0, 1, 8, 16, 9, 2, 3, 10,
        17, 24, 32, 25, 18, 11, 4, 5,
        12, 19, 26, 33, 40, 48, 41, 34,
        27, 20, 13, 6, 7, 14, 21, 28,
        35, 42, 49, 56, 57, 50, 43, 36,
        29, 22, 15, 23, 30, 37, 44, 51,
        58, 59, 52, 45, 38, 31, 39, 46,
        53, 60, 61, 54, 47, 55, 62, 63,
    )
