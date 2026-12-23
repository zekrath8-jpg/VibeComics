package com.vibecomics.app.io

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.vibecomics.app.core.Entry
import com.vibecomics.app.core.naturalOrder
import com.vibecomics.app.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Abstraction over anything the reader can page through: a folder of images,
 * a CBZ/CBR archive, a PDF, or an online chapter.
 */
interface PageSource {
    val id: String
    val title: String
    val pageCount: Int
    /** Preload entry list if needed (already done in factory). */
    suspend fun prepare()
    /** Decodes page [index] at ~[maxWidth] px wide. Caller recycles. */
    suspend fun decode(index: Int, maxWidth: Int): Bitmap?
    fun close() {}
}

// ---------------------------------------------------------------- helpers

object PageFormats {
    val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")
    val COMIC_EXT = setOf("cbz", "zip", "cbr", "rar", "pdf")

    fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXT
    fun isComic(name: String) = name.substringAfterLast('.', "").lowercase() in COMIC_EXT
    fun isPage(name: String) = isImage(name) || isComic(name)
}

private fun decodeOpts(maxWidth: Int): BitmapFactory.Options =
    BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inSampleSize = 1
        // caller sets inJustDecodeBounds first for measure pass
    }

/** Two-pass decode: scale so width ≈ maxWidth. */
fun decodeSampled(stream: () -> InputStream, maxWidth: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return stream().use { BitmapFactory.decodeStream(it, null, opts) }
}

fun decodeSampledFile(file: File, maxWidth: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
}

// ---------------------------------------------------------------- folder

class FolderPageSource(
    private val ctx: Context,
    override val id: String,
    override val title: String,
    private val dir: File
) : PageSource {

    @Volatile private var files: List<File> = emptyList()

    override val pageCount: Int get() = files.size

    override suspend fun prepare() = withContext(Dispatchers.IO) {
        if (files.isEmpty()) {
            files = dir.listFiles { f -> f.isFile && PageFormats.isImage(f.name) }
                ?.sortedWith { a, b -> naturalOrder.compare(a.name, b.name) }
                ?: emptyList()
        }
    }

    override suspend fun decode(index: Int, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val f = files.getOrNull(index) ?: return@withContext null
        try { decodeSampledFile(f, maxWidth) } catch (t: Throwable) { null }
    }
}

// ---------------------------------------------------------------- archive (cbz/cbr)

class ArchivePageSource(
    private val ctx: Context,
    override val id: String,
    override val title: String,
    private val uri: Uri,
    private val ext: String
) : PageSource {

    @Volatile private var entries: List<String> = emptyList()
    @Volatile private var tempFile: File? = null

    override val pageCount: Int get() = entries.size

    private fun resolverStream(): InputStream =
        ctx.contentResolver.openInputStream(uri) ?: error("cannot open $uri")

    override suspend fun prepare() = withContext(Dispatchers.IO) {
        if (entries.isNotEmpty()) return@withContext
        entries = if (ext == "zip" || ext == "cbz") {
            val names = ArrayList<String>()
            ZipInputStream(resolverStream()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (!e.isDirectory && PageFormats.isImage(e.name)) names.add(e.name)
                    z.closeEntry()
                }
            }
            names.sortedWith(naturalOrder)
        } else {
            // rar: junrar needs a seekable file — copy into cache once
            val tmp = File(ctx.cacheDir, "rar_${shaTmp()}.rar")
            if (!tmp.exists()) {
                resolverStream().use { input ->
                    FileOutputStream(tmp).use { out -> input.copyTo(out) }
                }
            }
            tempFile = tmp
            val names = ArrayList<String>()
            com.github.junrar.Archive(tmp).use { rar ->
                val files = rar.fileHeaders
                for (fh in files) {
                    if (!fh.isDirectory && PageFormats.isImage(fh.fileName)) names.add(fh.fileName)
                }
            }
            names.sortedWith(naturalOrder)
        }
    }

    private fun shaTmp(): String = com.vibecomics.app.core.sha1(uri.toString()).take(16)

    override suspend fun decode(index: Int, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val name = entries.getOrNull(index) ?: return@withContext null
        try {
            if (ext == "zip" || ext == "cbz") {
                resolverStream().use { input ->
                    ZipInputStream(input).use { z ->
                        while (true) {
                            val e = z.nextEntry ?: break
                            if (e.name == name) {
                                val bytes = z.readBytes()
                                return@withContext decodeSampled({ java.io.ByteArrayInputStream(bytes) }, maxWidth)
                            }
                            z.closeEntry()
                        }
                    }
                }
                null
            } else {
                val tmp = tempFile ?: return@withContext null
                com.github.junrar.Archive(tmp).use { rar ->
                    val fh = rar.fileHeaders.firstOrNull { it.fileName == name } ?: return@withContext null
                    rar.getInputStream(fh).use { input ->
                        val bytes = input.readBytes()
                        decodeSampled({ java.io.ByteArrayInputStream(bytes) }, maxWidth)
                    }
                }
            }
        } catch (t: Throwable) { null }
    }

    override fun close() {
        tempFile?.delete()
        tempFile = null
    }
}

// ---------------------------------------------------------------- pdf

class PdfPageSource(
    private val ctx: Context,
    override val id: String,
    override val title: String,
    private val uri: Uri
) : PageSource {

    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    @Volatile private var count = 0

    override val pageCount: Int get() = count

    override suspend fun prepare() = withContext(Dispatchers.IO) {
        if (renderer != null) return@withContext
        val fd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: error("cannot open pdf")
        pfd = fd
        val r = PdfRenderer(fd)
        renderer = r
        count = r.pageCount
    }

    override suspend fun decode(index: Int, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val r = renderer ?: return@withContext null
        if (index < 0 || index >= r.pageCount) return@withContext null
        synchronized(r) {
            var bmp: Bitmap? = null
            val page = r.openPage(index)
            try {
                // choose scale so rendered width ≈ maxWidth
                val ratio = page.width.toFloat() / page.height
                var w = maxWidth
                var h = (maxWidth / ratio).toInt()
                if (h > maxWidth * 3) { h = maxWidth * 3; w = (h * ratio).toInt() }
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                out.eraseColor(android.graphics.Color.WHITE)
                page.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp = out
            } finally {
                try { page.close() } catch (_: Throwable) {}
            }
            bmp
        }
    }

    override fun close() {
        try { renderer?.close() } catch (_: Throwable) {}
        try { pfd?.close() } catch (_: Throwable) {}
        renderer = null; pfd = null
    }
}

// ---------------------------------------------------------------- single image

class SingleImagePageSource(
    private val ctx: Context,
    override val id: String,
    override val title: String,
    private val uri: Uri
) : PageSource {
    override val pageCount = 1
    override suspend fun prepare() {}
    override suspend fun decode(index: Int, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        try { decodeSampled({ ctx.contentResolver.openInputStream(uri)!! }, maxWidth) } catch (t: Throwable) { null }
    }
}

// ---------------------------------------------------------------- SAF folder (content:// tree)

class SafFolderPageSource(
    private val ctx: Context,
    override val id: String,
    override val title: String,
    private val dirUri: Uri
) : PageSource {

    @Volatile private var pages: List<Uri> = emptyList()

    override val pageCount: Int get() = pages.size

    override suspend fun prepare() = withContext(Dispatchers.IO) {
        if (pages.isNotEmpty()) return@withContext
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(ctx, dirUri)
            ?: return@withContext
        val out = ArrayList<Uri>()
        walk(root, out, 0)
        pages = out.sortedWith { a, b ->
            naturalOrder.compare(a.lastPathSegment ?: "", b.lastPathSegment ?: "")
        }
    }

    private fun walk(dir: androidx.documentfile.provider.DocumentFile, out: ArrayList<Uri>, depth: Int) {
        if (depth > 6 || out.size > 4000) return
        val children = dir.listFiles()
        val imageCount = children.count { it.isFile && PageFormats.isImage(it.name ?: "") }
        for (c in children) {
            val name = c.name ?: continue
            if (c.isDirectory) {
                walk(c, out, depth + 1)
            } else if (PageFormats.isImage(name)) {
                // images inside a multi-image folder belong to the folder-comic;
                // only collect them when this directory itself is the comic root
                if (depth == 0 || imageCount >= 2) out.add(c.uri)
            }
        }
        // if the root itself has few images, treat each as its own page set anyway
        if (depth == 0 && out.isEmpty()) {
            for (c in children) {
                if (c.isFile && PageFormats.isImage(c.name ?: "")) out.add(c.uri)
            }
        }
    }

    override suspend fun decode(index: Int, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val u = pages.getOrNull(index) ?: return@withContext null
        try {
            decodeSampled({ ctx.contentResolver.openInputStream(u)!! }, maxWidth)
        } catch (t: Throwable) { null }
    }
}

// ---------------------------------------------------------------- online

class OnlinePageSource(
    override val id: String,
    override val title: String,
    private val urls: List<String>
) : PageSource {

    override val pageCount: Int get() = urls.size

    override suspend fun prepare() {}

    override suspend fun decode(index: Int, maxWidth: Int): Bitmap? {
        val url = urls.getOrNull(index) ?: return null
        val cached = ImagePipeline.diskGet(url)
        if (cached != null) {
            val bmp = decodeSampledFile(cached, maxWidth)
            if (bmp != null) return bmp
        }
        val bytes = Net.getBytes(url, headersFor(url))
        ImagePipeline.diskPut(url, bytes)
        return decodeSampled({ java.io.ByteArrayInputStream(bytes) }, maxWidth)
    }

    /** Many comic CDNs (Asura etc.) reject requests without a Referer. */
    private fun headersFor(url: String): Map<String, String> = try {
        val u = java.net.URI(url)
        val origin = "${u.scheme}://${u.host}/"
        mapOf("Referer" to origin, "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
    } catch (_: Throwable) {
        mapOf("Accept" to "image/*,*/*;q=0.8")
    }
}

// ---------------------------------------------------------------- factory

object PageSources {

    fun forLocal(ctx: Context, entry: Entry): PageSource {
        val uri = Uri.parse(entry.uri)
        val name = entry.title.lowercase()
        return when {
            name.endsWith(".cbz") || name.endsWith(".zip") ->
                ArchivePageSource(ctx, entry.id, entry.title, uri, "zip")
            name.endsWith(".cbr") || name.endsWith(".rar") ->
                ArchivePageSource(ctx, entry.id, entry.title, uri, "rar")
            name.endsWith(".pdf") ->
                PdfPageSource(ctx, entry.id, entry.title, uri)
            PageFormats.isImage(entry.title) ->
                SingleImagePageSource(ctx, entry.id, entry.title, uri)
            uri.scheme == "content" || uri.scheme == "document" ->
                SafFolderPageSource(ctx, entry.id, entry.title, uri)
            else -> FolderPageSource(ctx, entry.id, entry.title, File(uri.path ?: entry.id))
        }
    }
}
