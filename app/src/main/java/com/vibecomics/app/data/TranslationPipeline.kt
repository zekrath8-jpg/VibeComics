package com.vibecomics.app.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.vibecomics.app.core.OcrScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.math.max

/** One translated text area, ready to be drawn in place of the original text. */
data class BilingualBlock(
    val rect: Rect,
    val original: String,
    val translated: String,
    val background: Int,
    val foreground: Int,
)

/**
 * OCR + translate one page. The script is auto-detected, each bubble's text is cleaned and
 * translated with its own language hint, the bubble's background color is sampled so the
 * original text is covered cleanly, and the result is cached per page / script / target.
 */
object TranslationPipeline {
    private val cache = object : LinkedHashMap<String, List<BilingualBlock>>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<BilingualBlock>>?): Boolean = size > 24
    }

    fun cacheKey(path: String, index: Int, w: Int, h: Int, script: OcrScript, target: String): String =
        "$path#$index#${w}x$h#${script.name}#$target#v4"

    /** Rolling dialogue context per comic (last few lines) so the AI translator keeps continuity. */
    private val contexts = object : LinkedHashMap<String, ArrayDeque<String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArrayDeque<String>>?): Boolean = size > 32
    }

    private fun contextFor(seriesKey: String): String = synchronized(contexts) {
        contexts[seriesKey]?.joinToString("\n").orEmpty()
    }

    private fun rememberContext(seriesKey: String, lines: List<String>) {
        if (lines.isEmpty()) return
        synchronized(contexts) {
            val deque = contexts.getOrPut(seriesKey) { ArrayDeque() }
            lines.forEach { line ->
                if (line.isNotBlank()) {
                    deque.addLast(line.take(240))
                    while (deque.size > 8) deque.removeFirst()
                }
            }
        }
    }

    /** Applies the user glossary ("term=translation" per line) to any translation result. */
    fun applyGlossary(text: String): String {
        val raw = Translator.glossary
        if (raw.isBlank() || text.isBlank()) return text
        var out = text
        raw.split('\n').forEach { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) return@forEach
            val term = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            if (term.isNotEmpty() && value.isNotEmpty() && term != value) {
                out = out.replace(term, value, ignoreCase = true)
            }
        }
        return out
    }

    @Volatile
    private var diskDir: File? = null

    fun init(filesDir: File) {
        diskDir = File(filesDir, "translation_pages_v4").apply { runCatching { mkdirs() } }
    }

    private fun hash(key: String): String = try {
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
    } catch (e: Exception) {
        key.hashCode().toString()
    }

    private fun diskRead(key: String): List<BilingualBlock>? {
        val dir = diskDir ?: return null
        val file = File(dir, hash(key))
        if (!file.exists() || file.length() <= 0) return null
        return runCatching {
            val arr = JSONArray(file.readText())
            val out = ArrayList<BilingualBlock>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val r = o.optJSONArray("r") ?: continue
                out.add(
                    BilingualBlock(
                        rect = Rect(r.optInt(0), r.optInt(1), r.optInt(2), r.optInt(3)),
                        original = o.optString("o", ""),
                        translated = o.optString("t", ""),
                        background = o.optInt("bg", Color.WHITE),
                        foreground = o.optInt("fg", Color.BLACK),
                    )
                )
            }
            out.ifEmpty { null }
        }.getOrNull()
    }

    private fun diskWrite(key: String, blocks: List<BilingualBlock>) {
        val dir = diskDir ?: return
        runCatching {
            val arr = JSONArray()
            for (b in blocks) {
                arr.put(
                    JSONObject()
                        .put("r", JSONArray(listOf(b.rect.left, b.rect.top, b.rect.right, b.rect.bottom)))
                        .put("o", b.original)
                        .put("t", b.translated)
                        .put("bg", b.background)
                        .put("fg", b.foreground)
                )
            }
            val file = File(dir, hash(key))
            file.writeText(arr.toString())
            val files = dir.listFiles() ?: return
            if (files.size > 320) {
                files.sortedBy { it.lastModified() }.take(files.size - 260).forEach { it.delete() }
            }
        }
    }

    fun cached(key: String): List<BilingualBlock>? = synchronized(cache) { cache[key] }

    fun clearCache() {
        synchronized(cache) { cache.clear() }
        runCatching { diskDir?.listFiles()?.forEach { it.delete() } }
    }

    suspend fun translatePage(
        bitmap: Bitmap,
        key: String,
        script: OcrScript,
        target: String,
    ): List<BilingualBlock> {
        synchronized(cache) { cache[key] }?.let { return it }
        if (bitmap.isRecycled) return emptyList()
        val fromDisk = withContext(Dispatchers.IO) { diskRead(key) }
        if (fromDisk != null) {
            synchronized(cache) { cache[key] = fromDisk }
            return fromDisk
        }
        val w = bitmap.width
        val h = bitmap.height
        val ocr = withContext(Dispatchers.Default) { OcrEngine.recognizeSmart(bitmap, script) }
        val blocks = ocr.blocks
        if (blocks.isEmpty()) return emptyList()
        val pageLang = ocr.lang
        val seriesKey = key.substringBefore('#')
        val context = contextFor(seriesKey)
        // Prepare every bubble first, then translate all bubbles of the same language together so
        // the result has the context of the whole page and the previous pages.
        val prepared = blocks.mapNotNull { block ->
            val blockLang = Translator.detectLanguage(block.text).let { if (it == "auto") pageLang else it }
            val cleaned = Translator.cleanText(block.text, blockLang)
            if (cleaned.isEmpty()) null else Triple(block, blockLang, cleaned)
        }
        val results = arrayOfNulls<String>(prepared.size)
        coroutineScope {
            prepared.withIndex().groupBy { (_, item) ->
                when (item.second) {
                    "ja", "ko", "zh-CN" -> item.second
                    else -> "auto"
                }
            }.forEach { (lang, group) ->
                launch(Dispatchers.IO) {
                    val texts = Translator.translateBlocks(
                        group.map { it.value.third },
                        target,
                        lang,
                        context = context,
                        glossaryText = Translator.glossary,
                    )
                    group.forEachIndexed { i, (index, _) ->
                        val text = texts.getOrNull(i)
                        if (!text.isNullOrBlank()) results[index] = applyGlossary(text)
                    }
                }
            }
        }
        val translated = prepared.mapIndexedNotNull { index, item ->
            val text = results[index] ?: return@mapIndexedNotNull null
            val block = item.first
            val bg = sampleBackground(bitmap, block.rect)
            val fg = if (luminance(bg) < 120) Color.rgb(246, 246, 250) else Color.rgb(16, 16, 22)
            val fill = Color.argb(246, Color.red(bg), Color.green(bg), Color.blue(bg))
            BilingualBlock(Rect(block.rect), item.third, text, fill, fg)
        }
        rememberContext(seriesKey, prepared.map { it.third })
        val padded = translated.map { b ->
            // Pad around the detected text so no letter of the original stays visible.
            val pad = max(4, (minOf(b.rect.width(), b.rect.height()) * 0.07f).toInt())
            val r = Rect(
                (b.rect.left - pad).coerceAtLeast(0),
                (b.rect.top - pad).coerceAtLeast(0),
                (b.rect.right + pad).coerceAtMost(w),
                (b.rect.bottom + pad).coerceAtMost(h),
            )
            b.copy(rect = r)
        }
        if (padded.isNotEmpty()) {
            synchronized(cache) {
                cache[key] = padded
                val it = cache.entries.iterator()
                while (cache.size > 24 && it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            withContext(Dispatchers.IO) { diskWrite(key, padded) }
        }
        return padded
    }

    /** Average color of the block border = the bubble / panel color behind the text. */
    fun sampleBackground(bitmap: Bitmap, box: Rect): Int {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return Color.WHITE
        val l = box.left.coerceIn(0, bw - 1)
        val t = box.top.coerceIn(0, bh - 1)
        val r = box.right.coerceIn(l + 1, bw)
        val b = box.bottom.coerceIn(t + 1, bh)
        val band = max(1, minOf(r - l, b - t) / 8)
        var sr = 0
        var sg = 0
        var sb = 0
        var n = 0
        fun add(x: Int, y: Int) {
            val c = bitmap.getPixel(x.coerceIn(0, bw - 1), y.coerceIn(0, bh - 1))
            sr += Color.red(c)
            sg += Color.green(c)
            sb += Color.blue(c)
            n++
        }
        val stepX = max(1, (r - l) / 24)
        var x = l
        while (x < r) {
            for (d in 0 until band) {
                add(x, t + d)
                add(x, b - 1 - d)
            }
            x += stepX
        }
        val stepY = max(1, (b - t) / 24)
        var y = t
        while (y < b) {
            for (d in 0 until band) {
                add(l + d, y)
                add(r - 1 - d, y)
            }
            y += stepY
        }
        if (n == 0) return Color.WHITE
        return Color.rgb(sr / n, sg / n, sb / n)
    }

    fun luminance(color: Int): Int =
        (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000
}
