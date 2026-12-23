package com.vibecomics.app.sources

import com.vibecomics.app.core.Chapter
import com.vibecomics.app.core.MangaDetail
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.SearchResult
import com.vibecomics.app.net.Net
import org.json.JSONObject
import java.net.URLEncoder

/**
 * NHentai — 18+ galleries via its JSON API, with mirror failover.
 * Only reachable after the age gate; disabled by default in settings.
 */
class NhentaiSource : OnlineSource {
    override val id = "nhentai"
    override val name = "NHentai"
    override val adultOnly = true

    private val primary = "https://nhentai.net"

    private fun mirrors(): List<String> =
        if (Prefs.antiFilter) listOf(primary, "https://nhentai.to", "https://nhentai.wtf")
        else listOf(primary)

    private fun headers() = mapOf(
        "Accept" to "application/json,text/html",
        "Referer" to "$primary/"
    )

    private fun extOf(t: String): String = when (t) {
        "p" -> "png"; "g" -> "gif"; else -> "jpg"
    }

    override suspend fun search(query: String, page: Int, adult: Boolean): List<SearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        val paths = mirrors().map { "$it/api/galleries/search?query=$q&page=$page" }
        val (_, body) = Net.getStringMirrors(paths, headers())
        val json = JSONObject(body)
        val arr = json.optJSONArray("result") ?: return emptyList()
        val out = ArrayList<SearchResult>()
        for (i in 0 until arr.length()) {
            val g = arr.optJSONObject(i) ?: continue
            val gid = g.optString("id")
            val mediaId = g.optString("media_id")
            val title = g.optJSONObject("title")?.let {
                it.optString("english").ifBlank { it.optString("pretty") }.ifBlank { it.optString("japanese") }
            } ?: ""
            val numPages = g.optInt("num_pages", 0)
            val coverExt = "jpg"
            out.add(
                SearchResult(
                    id = gid,
                    source = id,
                    title = title.ifBlank { "Gallery $gid" },
                    cover = if (mediaId.isNotBlank()) "https://i.nhentai.net/galleries/$mediaId/cover.$coverExt" else "",
                    subtitle = "$numPages صفحه",
                    adult = true
                )
            )
        }
        return out
    }

    override suspend fun detail(galleryId: String): MangaDetail {
        val paths = mirrors().map { "$it/api/gallery/$galleryId" }
        val (_, body) = Net.getStringMirrors(paths, headers())
        val g = JSONObject(body)
        val mediaId = g.optString("media_id")
        val title = g.optJSONObject("title")?.let {
            it.optString("english").ifBlank { it.optString("pretty") }.ifBlank { it.optString("japanese") }
        } ?: "Gallery $galleryId"
        val numPages = g.optInt("num_pages", 1)
        val coverExt = g.optJSONObject("images")?.optJSONObject("cover")?.optString("t")?.let { extOf(it) } ?: "jpg"

        val tags = ArrayList<String>()
        val tagArr = g.optJSONArray("tags")
        if (tagArr != null) {
            for (i in 0 until tagArr.length()) {
                val name = tagArr.optJSONObject(i)?.optString("name")
                if (!name.isNullOrBlank()) tags.add(name)
            }
        }

        val chapter = Chapter(
            id = galleryId,
            mangaId = galleryId,
            title = "کل گالری",
            number = "1",
            lang = g.optJSONObject("language")?.optString("name") ?: "",
            adult = true
        )
        return MangaDetail(
            id = galleryId,
            source = id,
            title = title,
            cover = if (mediaId.isNotBlank()) "https://i.nhentai.net/galleries/$mediaId/cover.$coverExt" else "",
            description = tags.take(12).joinToString(" • "),
            authors = "",
            status = "$numPages صفحه",
            tags = tags,
            adult = true,
            chapters = listOf(chapter)
        )
    }

    override suspend fun pages(galleryId: String): List<String> {
        val paths = mirrors().map { "$it/api/gallery/$galleryId" }
        val (_, body) = Net.getStringMirrors(paths, headers())
        val g = JSONObject(body)
        val mediaId = g.optString("media_id")
        val pages = g.optJSONObject("images")?.optJSONArray("pages") ?: error("no pages")
        val out = ArrayList<String>(pages.length())
        for (i in 0 until pages.length()) {
            val p = pages.optJSONObject(i) ?: continue
            val ext = extOf(p.optString("t"))
            out.add("https://i.nhentai.net/galleries/$mediaId/${i + 1}.$ext")
        }
        if (out.isEmpty()) error("no images in gallery $galleryId")
        return out
    }
}
