package com.vibecomics.app.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.LruCache
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.logd
import com.vibecomics.app.core.sha1
import com.vibecomics.app.net.Net
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors

/**
 * Decode + cache + image enhancement pipeline.
 *  - memory LRU cache (keyed by source/index/enhancement level)
 *  - disk LRU cache for online pages (size limited by settings)
 *  - three enhancement levels (contrast / saturation / sharpen)
 */
object ImagePipeline {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val decodeExecutor = Executors.newFixedThreadPool(2)
    val decodeDispatcher = decodeExecutor.asCoroutineDispatcherSafe()

    private val memCache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
        object : LruCache<String, Bitmap>(maxKb.coerceAtLeast(16384)) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    private fun diskDir(): File = File(VibeApp.instance.cacheDir, "pages").apply { mkdirs() }

    // ---------------- memory cache ----------------

    fun memKey(sourceId: String, index: Int, level: Int) = "m:$sourceId:$index:$level"

    fun memGet(key: String): Bitmap? = synchronized(memCache) { memCache.get(key) }

    fun memPut(key: String, bmp: Bitmap) {
        synchronized(memCache) { try { memCache.put(key, bmp) } catch (_: Throwable) {} }
    }

    fun memRemove(prefix: String) {
        synchronized(memCache) {
            val keys = memCache.snapshot().keys.filter { it.startsWith(prefix) }
            keys.forEach { memCache.remove(it) }
        }
    }

    // ---------------- disk cache ----------------

    private fun urlFile(url: String): File = File(diskDir(), sha1(url))

    fun diskGet(url: String): File? {
        val f = urlFile(url)
        return if (f.exists()) { f.setLastModified(System.currentTimeMillis()); f } else null
    }

    fun diskPut(url: String, bytes: ByteArray) {
        try {
            val f = urlFile(url)
            f.writeBytes(bytes)
            trimDisk()
        } catch (t: Throwable) { logd("diskPut failed: $t") }
    }

    private fun trimDisk() {
        try {
            val cap = Prefs.diskCacheMb * 1024L * 1024L
            val files = diskDir().listFiles() ?: return
            var total = files.sumOf { it.length() }
            if (total <= cap) return
            val byAge = files.sortedBy { it.lastModified() }
            for (f in byAge) {
                if (total <= cap) break
                total -= f.length()
                f.delete()
            }
        } catch (_: Throwable) {}
    }

    fun diskSize(): Long = diskDir().listFiles()?.sumOf { it.length() } ?: 0L

    fun clearDisk() {
        diskDir().listFiles()?.forEach { it.delete() }
    }

    // ---------------- enhancement ----------------

    /**
     * Level 0 = off, 1 = mild, 2 = medium, 3 = strong.
     * Returns a NEW bitmap (except level 0 which returns [src] itself).
     */
    fun enhance(src: Bitmap, level: Int): Bitmap {
        if (level <= 0) return src
        val contrast = when (level) { 1 -> 1.10f; 2 -> 1.22f; else -> 1.38f }
        val sat = when (level) { 1 -> 1.05f; 2 -> 1.14f; else -> 1.20f }
        val bright = if (level >= 3) 1.04f else 1.0f

        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix()
        // saturation
        val satM = ColorMatrix().apply { setSaturation(sat) }
        cm.postConcat(satM)
        // contrast around 0.5 midpoint + slight brightness
        val c = contrast
        val b = (0.5f - 0.5f * c) + (bright - 1f)
        val conM = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, b,
                0f, c, 0f, 0f, b,
                0f, 0f, c, 0f, b,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(conM)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(src, 0f, 0f, paint)

        if (level >= 2) {
            val sharpened = sharpen(out, if (level >= 3) 0.55f else 0.32f)
            if (sharpened != out) {
                out.recycle()
                return sharpened
            }
        }
        return out
    }

    /** 3x3 unsharp-style convolution. Returns [src] unchanged on failure. */
    private fun sharpen(src: Bitmap, amount: Float): Bitmap {
        return try {
            val w = src.width; val h = src.height
            if (w < 8 || h < 8) return src
            val pixels = IntArray(w * h)
            src.getPixels(pixels, 0, w, 0, 0, w, h)
            val out = IntArray(w * h)
            val center = 1f + 8f * amount
            val edge = -amount
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val i = row + x
                    val p0 = pixels[i - w - 1]; val p1 = pixels[i - w]; val p2 = pixels[i - w + 1]
                    val p3 = pixels[i - 1]; val p4 = pixels[i]; val p5 = pixels[i + 1]
                    val p6 = pixels[i + w - 1]; val p7 = pixels[i + w]; val p8 = pixels[i + w + 1]
                    val a = (p0 ushr 24) and 0xFF
                    var r = (edge * ((p0 shr 16) and 0xFF) + edge * ((p1 shr 16) and 0xFF) + edge * ((p2 shr 16) and 0xFF) +
                        edge * ((p3 shr 16) and 0xFF) + center * ((p4 shr 16) and 0xFF) + edge * ((p5 shr 16) and 0xFF) +
                        edge * ((p6 shr 16) and 0xFF) + edge * ((p7 shr 16) and 0xFF) + edge * ((p8 shr 16) and 0xFF)).toInt()
                    var g = (edge * ((p0 shr 8) and 0xFF) + edge * ((p1 shr 8) and 0xFF) + edge * ((p2 shr 8) and 0xFF) +
                        edge * ((p3 shr 8) and 0xFF) + center * ((p4 shr 8) and 0xFF) + edge * ((p5 shr 8) and 0xFF) +
                        edge * ((p6 shr 8) and 0xFF) + edge * ((p7 shr 8) and 0xFF) + edge * ((p8 shr 8) and 0xFF)).toInt()
                    var b = (edge * (p0 and 0xFF) + edge * (p1 and 0xFF) + edge * (p2 and 0xFF) +
                        edge * (p3 and 0xFF) + center * (p4 and 0xFF) + edge * (p5 and 0xFF) +
                        edge * (p6 and 0xFF) + edge * (p7 and 0xFF) + edge * (p8 and 0xFF)).toInt()
                    if (r < 0) r = 0 else if (r > 255) r = 255
                    if (g < 0) g = 0 else if (g > 255) g = 255
                    if (b < 0) b = 0 else if (b > 255) b = 255
                    out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            // copy borders
            for (x in 0 until w) { out[x] = pixels[x]; out[(h - 1) * w + x] = pixels[(h - 1) * w + x] }
            for (y in 0 until h) { out[y * w] = pixels[y * w]; out[y * w + w - 1] = pixels[y * w + w - 1] }
            val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            res.setPixels(out, 0, w, 0, 0, w, h)
            res
        } catch (t: Throwable) { src }
    }

    // ---------------- loading ----------------

    /** Synchronous fetch: memory cache → disk → decode → enhance → cache. Caller owns returned bitmap ref (shared via cache). */
    suspend fun getBitmap(source: PageSource, index: Int, width: Int, level: Int): Bitmap? {
        val key = memKey(source.id, index, level)
        memGet(key)?.let { return it }
        val raw = try { source.decode(index, width) } catch (t: Throwable) { logd("decode fail $index: $t"); null }
            ?: return null
        val final = try { enhance(raw, level) } catch (t: Throwable) { raw }
        if (final !== raw) raw.recycle()
        memPut(key, final)
        return final
    }

    fun loadAsync(
        source: PageSource,
        index: Int,
        width: Int,
        level: Int,
        onReady: (Bitmap?) -> Unit
    ): Job = scope.launch(dispatcherFor(source)) {
        val bmp = getBitmap(source, index, width, level)
        kotlinx.coroutines.withContext(Dispatchers.Main) { onReady(bmp) }
    }

    /** Warm pages [from, to) without delivering them. */
    fun preload(source: PageSource, from: Int, to: Int, width: Int, level: Int) {
        for (i in from until to) {
            if (i < 0 || i >= source.pageCount) continue
            val key = memKey(source.id, i, level)
            if (memGet(key) != null) continue
            scope.launch(dispatcherFor(source)) {
                try { getBitmap(source, i, width, level) } catch (_: Throwable) {}
            }
        }
    }

    /** Serial-ish dispatcher per source so pages decode in order. */
    private val sourceDispatchers = HashMap<String, kotlinx.coroutines.CoroutineDispatcher>()
    private fun dispatcherFor(source: PageSource): kotlinx.coroutines.CoroutineDispatcher =
        synchronized(sourceDispatchers) {
            sourceDispatchers.getOrPut(source.id) {
                Executors.newSingleThreadExecutor { r -> Thread(r, "decode-${source.id.takeLast(8)}") }
                    .asCoroutineDispatcherSafe()
            }
        }

    fun releaseSource(source: PageSource) {
        memRemove("m:${source.id}:")
        synchronized(sourceDispatchers) { sourceDispatchers.remove(source.id) }
    }

    /** Load the first page of a local comic as its grid cover. */
    fun loadEntryCover(entry: com.vibecomics.app.core.Entry, into: android.widget.ImageView) {
        if (entry.isTree) {
            into.setImageResource(com.vibecomics.app.R.drawable.bg_cover_placeholder)
            return
        }
        val key = "cover:${entry.id}"
        into.tag = key
        memGet(key)?.let { into.setImageBitmap(it); return }
        scope.launch {
            var bmp: Bitmap? = null
            try {
                val src = PageSources.forLocal(VibeApp.instance, entry)
                src.prepare()
                if (src.pageCount > 0) {
                    bmp = src.decode(0, 420)
                    bmp?.let { memPut(key, it) }
                }
                // note: sources intentionally not closed so archive temp files are reused
            } catch (t: Throwable) { logd("cover fail: $t") }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (into.tag == key && bmp != null) into.setImageBitmap(bmp)
            }
        }
    }

    // ---------------- remote cover loader ----------------

    /**
     * Load a remote image into an ImageView with tag-based cancellation,
     * memory cache and disk fallback. [maxWidth] is the decode target width.
     */
    fun loadUrl(url: String, into: android.widget.ImageView, maxWidth: Int = 400) {
        val ctx = into.context
        if (url.isBlank()) {
            into.setImageResource(com.vibecomics.app.R.drawable.bg_cover_placeholder)
            into.tag = null
            return
        }
        into.tag = url
        val key = "u:$url:${maxWidth}"
        memGet(key)?.let {
            into.setImageBitmap(it)
            return
        }
        scope.launch {
            var bmp: Bitmap? = null
            try {
                val cached = diskGet(url)
                val headers = try {
                    val u = java.net.URI(url)
                    mapOf("Referer" to "${u.scheme}://${u.host}/")
                } catch (_: Throwable) { null }
                val bytes = if (cached != null) cached.readBytes()
                else Net.getBytes(url, headers).also { diskPut(url, it) }
                bmp = decodeSampled({ java.io.ByteArrayInputStream(bytes) }, maxWidth)
                    ?: decodeSampled({ java.io.ByteArrayInputStream(bytes) }, maxWidth)
                bmp?.let { memPut(key, it) }
            } catch (t: Throwable) { logd("loadUrl fail: $t") }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (into.tag == url && bmp != null) into.setImageBitmap(bmp)
                else if (into.tag == url) into.setImageResource(com.vibecomics.app.R.drawable.bg_cover_placeholder)
            }
        }
    }

    fun clearAllCaches() {
        clearDisk()
        synchronized(memCache) { memCache.evictAll() }
        try { VibeApp.instance.cacheDir.listFiles()?.forEach { if (it.isDirectory) it.deleteRecursively() } } catch (_: Throwable) {}
    }
}

private fun java.util.concurrent.ExecutorService.asCoroutineDispatcherSafe():
    kotlinx.coroutines.CoroutineDispatcher = asCoroutineDispatcher()
