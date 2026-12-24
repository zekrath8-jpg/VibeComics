package com.vibecomics.app.data

import android.graphics.Bitmap
import com.vibecomics.app.core.QualityResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure pixel math for the "image quality" feature. No Android types, so it is unit-testable
 * on the JVM. All operations keep the alpha channel, work on luminance only (so colors never
 * fringe) and cap every change so art is never damaged.
 *
 * Pipeline v4 (fast):
 *  1. autoLevels - gentle histogram stretch for faded / dark scans
 *  2. tone       - contrast + natural saturation around mid-gray
 *  3. clarity    - fast O(n) local contrast (separable box blur) with dark/white protection
 *  4. unsharp    - fine-radius sharpening with noise gate (flat areas stay byte-identical)
 * The heavy medium-radius pass was folded into clarity so a page needs fewer full-image
 * passes; on a phone this cuts the wait by several times with the same visible result.
 */
object EnhanceLogic {
    fun clamp(v: Int): Int = if (v < 0) 0 else if (v > 255) 255 else v

    private fun luma(c: Int): Float =
        0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)

    /**
     * Separable box blur of luminance. O(w*h) no matter the radius, which keeps the
     * enhancement fast even on large pages.
     */
    fun boxBlurLuma(pixels: IntArray, w: Int, h: Int, radius: Int): FloatArray {
        val r = radius.coerceAtLeast(1)
        val src = FloatArray(w * h) { i ->
            val c = pixels[i]
            if ((c ushr 24) == 0) 0f else luma(c)
        }
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        val div = (2 * r + 1).toFloat()
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -r..r) sum += src[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / div
                val add = src[row + (x + r + 1).coerceIn(0, w - 1)]
                val sub = src[row + (x - r).coerceIn(0, w - 1)]
                sum += add - sub
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (k in -r..r) sum += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / div
                val add = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                val sub = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                sum += add - sub
            }
        }
        return out
    }

    /**
     * Unsharp mask on luminance. [sharpen] is 0..1. The change per pixel is capped and tiny
     * details (noise) are ignored, so flat areas stay exactly the same.
     */
    fun unsharp(pixels: IntArray, w: Int, h: Int, sharpen: Float): IntArray {
        if (w < 3 || h < 3 || sharpen <= 0f) return pixels
        val amount = sharpen.coerceIn(0f, 1f)
        val out = IntArray(pixels.size)
        val maxDelta = 44f * amount
        for (y in 0 until h) {
            val up = (y - 1).coerceAtLeast(0) * w
            val mid = y * w
            val dn = (y + 1).coerceAtMost(h - 1) * w
            for (x in 0 until w) {
                val c = pixels[mid + x]
                if ((c ushr 24) == 0) {
                    out[mid + x] = c
                    continue
                }
                val xl = (x - 1).coerceAtLeast(0)
                val xr = (x + 1).coerceAtMost(w - 1)
                val lc = luma(c)
                val lu = luma(pixels[up + x])
                val ld = luma(pixels[dn + x])
                val ll = luma(pixels[mid + xl])
                val lr = luma(pixels[mid + xr])
                // Laplacian: zero on flat areas, so flat art stays exactly the same.
                val detail = 4f * lc - (lu + ld + ll + lr)
                val mag = abs(detail)
                // Soft threshold keeps quiet areas untouched and damps noise.
                val gain = if (mag < 5f) 0f else (mag - 5f) / mag
                var delta = (detail / 4f) * amount * gain
                delta = delta.coerceIn(-maxDelta, maxDelta)
                if (delta == 0f) {
                    out[mid + x] = c
                    continue
                }
                val d = delta.roundToInt()
                val a = c and 0xFF000000.toInt()
                val r = clamp(((c shr 16) and 0xFF) + d)
                val g = clamp(((c shr 8) and 0xFF) + d)
                val b = clamp((c and 0xFF) + d)
                out[mid + x] = a or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    /** Contrast and saturation boost around mid-gray, plus an optional brightness lift (-30..30). */
    fun tone(
        pixels: IntArray,
        contrast: Float,
        saturation: Float,
        brightness: Int = 0,
    ): IntArray {
        if (pixels.isEmpty()) return pixels
        val out = IntArray(pixels.size)
        val c = contrast.coerceIn(0.5f, 1.6f)
        val s = saturation.coerceIn(0f, 1.8f)
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            if (a == 0) {
                out[i] = p
                continue
            }
            val r = ((p shr 16) and 0xFF).toFloat()
            val g = ((p shr 8) and 0xFF).toFloat()
            val b = (p and 0xFF).toFloat()
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            // Natural saturation: reuse the distance from gray, so gray art stays gray.
            val satR = lum + (r - lum) * s
            val satG = lum + (g - lum) * s
            val satB = lum + (b - lum) * s
            val nr = clamp(((satR - 128f) * c + 128f + brightness).roundToInt())
            val ng = clamp(((satG - 128f) * c + 128f + brightness).roundToInt())
            val nb = clamp(((satB - 128f) * c + 128f + brightness).roundToInt())
            out[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        return out
    }

    /**
     * Auto levels: stretches faded / washed-out scans to the full range, softly and only
     * when the histogram really is narrow. Flat images are never changed.
     */
    fun autoLevels(pixels: IntArray, w: Int, h: Int): IntArray {
        if (w <= 0 || h <= 0 || pixels.size < w * h) return pixels
        val hist = IntArray(256)
        var total = 0
        for (p in pixels) {
            if ((p ushr 24) == 0) continue
            hist[luma(p).roundToInt().coerceIn(0, 255)]++
            total++
        }
        if (total < 32) return pixels
        val loTarget = (total * 0.004f).toInt().coerceAtLeast(1)
        val hiTarget = (total * 0.996f).toInt().coerceAtLeast(1)
        var acc = 0
        var lo = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= loTarget) {
                lo = i
                break
            }
        }
        acc = 0
        var hi = 255
        for (i in 255 downTo 0) {
            acc += hist[i]
            if (acc >= total - hiTarget + 1) {
                hi = i
                break
            }
        }
        val range = hi - lo
        if (range < 24 || (lo <= 4 && hi >= 251)) return pixels
        val gain = 255f / range
        // Blend strength: strong for really faded scans, light for already good pages.
        val strength = when {
            range < 120 -> 0.85f
            range < 180 -> 0.65f
            else -> 0.40f
        }
        // Precompute the luminance shift for all 256 levels once (no per-pixel float math).
        val lut = IntArray(256)
        for (i in 0..255) {
            val l = i.toFloat()
            val stretched = ((l - lo) * gain).coerceIn(0f, 255f)
            lut[i] = ((stretched - l) * strength).roundToInt()
        }
        val out = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            if ((p ushr 24) == 0) {
                out[i] = p
                continue
            }
            val l = luma(p).roundToInt().coerceIn(0, 255)
            val d = lut[l]
            if (d == 0) {
                out[i] = p
                continue
            }
            val a = p and 0xFF000000.toInt()
            val r = clamp(((p shr 16) and 0xFF) + d)
            val g = clamp(((p shr 8) and 0xFF) + d)
            val b = clamp((p and 0xFF) + d)
            out[i] = a or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    /**
     * Gentle local-contrast ("clarity") pass. Boosts mid-scale detail without clipping
     * highlights or crushing shadows because the change fades near black and white.
     */
    fun clarity(pixels: IntArray, w: Int, h: Int, strength: Float): IntArray {
        if (w < 5 || h < 5 || strength <= 0f) return pixels
        val amount = strength.coerceIn(0f, 0.5f)
        val blur = boxBlurLuma(pixels, w, h, 2)
        val out = IntArray(pixels.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val c = pixels[idx]
                if ((c ushr 24) == 0) {
                    out[idx] = c
                    continue
                }
                val lc = luma(c)
                val detail = lc - blur[idx]
                // Fade the effect near the extremes to protect pure blacks and whites.
                val envelope = (lc / 48f).coerceAtMost(1f) * ((255f - lc) / 48f).coerceAtMost(1f)
                val delta = (detail * amount * envelope).coerceIn(-18f, 18f)
                if (abs(delta) < 0.5f) {
                    out[idx] = c
                    continue
                }
                val d = delta.roundToInt()
                val a = c and 0xFF000000.toInt()
                val r = clamp(((c shr 16) and 0xFF) + d)
                val g = clamp(((c shr 8) and 0xFF) + d)
                val b = clamp((c and 0xFF) + d)
                out[idx] = a or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    /**
     * Medium-radius micro-contrast. Restores the "punch" of compressed / soft scans without
     * halos: the change is capped at 26 and fades out at pure black / white.
     */
    fun detailBoost(pixels: IntArray, w: Int, h: Int, amount: Float): IntArray {
        if (w < 5 || h < 5 || amount <= 0f) return pixels
        val a = amount.coerceIn(0f, 1f) * 0.55f
        val blur = boxBlurLuma(pixels, w, h, 3)
        val out = IntArray(pixels.size)
        val cap = 26f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val c = pixels[idx]
                if ((c ushr 24) == 0) {
                    out[idx] = c
                    continue
                }
                val lc = luma(c)
                val detail = lc - blur[idx]
                val mag = abs(detail)
                val gate = if (mag < 6f) 0f else (mag - 6f) / mag
                val envelope = (lc / 32f).coerceAtMost(1f) * ((255f - lc) / 32f).coerceAtMost(1f)
                val delta = (detail * a * gate * envelope).coerceIn(-cap, cap)
                if (abs(delta) < 0.5f) {
                    out[idx] = c
                    continue
                }
                val d = delta.roundToInt()
                val al = c and 0xFF000000.toInt()
                val r = clamp(((c shr 16) and 0xFF) + d)
                val g = clamp(((c shr 8) and 0xFF) + d)
                val b = clamp((c and 0xFF) + d)
                out[idx] = al or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    /**
     * Edge-preserving denoise on luminance. Only near-flat pixels (compression noise, grain,
     * scanner dust) are smoothed; edges stay sharp because far neighbours are ignored.
     */
    fun denoise(pixels: IntArray, w: Int, h: Int, strength: Float): IntArray {
        if (w < 3 || h < 3 || strength <= 0f) return pixels
        val amount = strength.coerceIn(0f, 1f)
        val out = IntArray(pixels.size)
        val range = 26f
        for (y in 0 until h) {
            val up = (y - 1).coerceAtLeast(0) * w
            val mid = y * w
            val dn = (y + 1).coerceAtMost(h - 1) * w
            for (x in 0 until w) {
                val idx = mid + x
                val c = pixels[idx]
                if ((c ushr 24) == 0) {
                    out[idx] = c
                    continue
                }
                val lc = luma(c)
                val xl = (x - 1).coerceAtLeast(0)
                val xr = (x + 1).coerceAtMost(w - 1)
                var sum = lc * 2f
                var weight = 2f
                val n0 = luma(pixels[up + x])
                val n1 = luma(pixels[dn + x])
                val n2 = luma(pixels[mid + xl])
                val n3 = luma(pixels[mid + xr])
                for (ln in intArrayOf(0, 1, 2, 3)) {
                    val v = when (ln) {
                        0 -> n0
                        1 -> n1
                        2 -> n2
                        else -> n3
                    }
                    val d = abs(v - lc)
                    if (d < range) {
                        val wgt = 1f - d / range
                        sum += v * wgt
                        weight += wgt
                    }
                }
                val delta = ((sum / weight - lc) * amount).coerceIn(-22f, 22f)
                if (abs(delta) < 0.5f) {
                    out[idx] = c
                    continue
                }
                val d = delta.roundToInt()
                val al = c and 0xFF000000.toInt()
                val r = clamp(((c shr 16) and 0xFF) + d)
                val g = clamp(((c shr 8) and 0xFF) + d)
                val b = clamp((c and 0xFF) + d)
                out[idx] = al or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    /**
     * Fast pipeline: levels -> tone -> clarity -> sharpen. Level 1 skips clarity so it is
     * nearly pure O(n). No extra blur radius pass is run, which keeps huge webtoon pages fast.
     */
    fun enhancePixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        contrast: Float,
        saturation: Float,
        sharpen: Float,
    ): IntArray {
        if (w <= 0 || h <= 0 || pixels.size < w * h) return pixels
        val leveled = autoLevels(pixels, w, h)
        val toned = tone(leveled, contrast, saturation)
        val sharp = unsharp(toned, w, h, sharpen)
        if (sharpen < 0.5f) return sharp
        return clarity(sharp, w, h, sharpen * 0.30f)
    }

    /** Settings for each enhancement level. 1 = standard, 2 = high, 3 = ultra. */
    fun contrastFor(level: Int): Float = when {
        level >= 3 -> 1.22f
        level == 2 -> 1.16f
        else -> 1.10f
    }
    fun saturationFor(level: Int): Float = when {
        level >= 3 -> 1.30f
        level == 2 -> 1.20f
        else -> 1.10f
    }
    fun sharpenFor(level: Int): Float = when {
        level >= 3 -> 0.95f
        level == 2 -> 0.68f
        else -> 0.45f
    }
}

/** Applies the quality enhancement to a decoded page bitmap. Never throws and never recycles the input. */
object ImageEnhancer {
    /** Resource profile used by the background pipeline (kept in sync with Preferences). */
    @Volatile
    var resourceMode: QualityResource = QualityResource.BALANCED

    /**
     * Runs on [Dispatchers.Default] (CPU, not IO). [resource] controls how much work is done:
     *  - LOW: auto levels + tone + light sharpen (fast, low memory)
     *  - BALANCED: adds local clarity
     *  - HIGH: adds edge-preserving denoise, detail reconstruction and upscales tiny pages
     */
    suspend fun enhance(
        src: Bitmap,
        level: Int,
        resource: QualityResource = resourceMode,
    ): Bitmap {
        if (level <= 0 || src.isRecycled) return src
        if (src.width < 3 || src.height < 3) return src
        return withContext(Dispatchers.Default) {
            runCatching {
                // Very small scans look soft on high-DPI screens: upscale 1.5x only on full mode.
                val work = if (resource == QualityResource.HIGH && level >= 3 && maxOf(src.width, src.height) < 1300) {
                    runCatching {
                        Bitmap.createScaledBitmap(src, (src.width * 1.5f).toInt(), (src.height * 1.5f).toInt(), true)
                    }.getOrElse { src }
                } else src
                val w = work.width
                val h = work.height
                val target = work.copy(Bitmap.Config.ARGB_8888, true) ?: return@runCatching src
                val pixels = IntArray(w * h)
                target.getPixels(pixels, 0, w, 0, 0, w, h)
                var out = pixels
                val contrast = EnhanceLogic.contrastFor(level)
                val saturation = EnhanceLogic.saturationFor(level)
                val sharpen = EnhanceLogic.sharpenFor(level)
                if (resource == QualityResource.HIGH) {
                    out = EnhanceLogic.denoise(out, w, h, 0.32f + level * 0.05f)
                }
                out = EnhanceLogic.autoLevels(out, w, h)
                out = EnhanceLogic.tone(out, contrast, saturation)
                out = EnhanceLogic.unsharp(out, w, h, if (resource == QualityResource.LOW) sharpen * 0.8f else sharpen)
                if (resource != QualityResource.LOW) {
                    out = EnhanceLogic.clarity(out, w, h, sharpen * 0.30f)
                }
                if (resource == QualityResource.HIGH) {
                    out = EnhanceLogic.detailBoost(out, w, h, 0.35f + level * 0.08f)
                }
                target.setPixels(out, 0, w, 0, 0, w, h)
                target
            }.getOrElse { src }
        }
    }
}
