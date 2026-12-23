package com.vibecomics.app.sources

import com.vibecomics.app.core.Chapter
import com.vibecomics.app.core.MangaDetail
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.SearchResult
import com.vibecomics.app.net.Net
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * MangaDex official API (api.mangadex.org) — primary online source.
 * Anti-filter: at-home server + CDN with automatic retry.
 */
class MangaDexSource : OnlineSource {
    override val id = "mangadex"
    override val name = "MangaDex"
    override val adultOnly = false

    private val api = "https://api.mangadex.org"
    private val uaHeaders = mapOf("Accept" to "application/json")

    private fun ratingsQuery(): String =
        Sources.mangaDexRatings().joinToString("&") { "contentRating%5B%5D=$it" }

    override suspend fun search(query: String, page: Int, adult: Boolean): List<SearchResult> {
        val offset = (page - 1) * 20
        val url = "$api/manga?title=${URLEncoder.encode(query, "UTF-8")}" +
            "&limit=20&offset=$offset&includes%5B%5D=cover_art&order%5Brelevance%5D=desc" +
            "&${ratingsQuery()}"
        val json = Net.getJson(url, uaHeaders)
        val data = json.optJSONArray("data") ?: return emptyList()
        val covers = indexCovers(json)
        val out = ArrayList<SearchResult>()
        for (i in 0 until data.length()) {
            val m = data.optJSONObject(i) ?: continue
            val attrs = m.optJSONObject("attributes") ?: continue
            val mid = m.optString("id")
            val title = pickTitle(attrs.optJSONObject("title"))
            val rating = attrs.optString("contentRating", "safe")
            out.add(
                SearchResult(
                    id = mid,
                    source = id,
                    title = title.ifBlank { "Untitled" },
                    cover = covers[mid] ?: "",
                    subtitle = attrs.optString("status"),
                    adult = rating == "explicit" || rating == "pornographic"
                )
            )
        }
        return out
    }

    private fun indexCovers(json: JSONObject): Map<String, String> {
        val map = HashMap<String, String>()
        val included = json.optJSONArray("included") ?: return map
        for (i in 0 until included.length()) {
            val inc = included.optJSONObject(i) ?: continue
            if (inc.optString("type") != "cover_art") continue
            val rel = inc.optJSONArray("relationships")
            val mangaId = rel?.let { r ->
                for (j in 0 until r.length()) {
                    val relObj = r.optJSONObject(j)
                    if (relObj?.optString("type") == "manga") return@let relObj.optString("id")
                }
                null
            }
            val file = inc.optJSONObject("attributes")?.optString("fileName") ?: continue
            if (mangaId != null) {
                map[mangaId] = "https://mangadex.org/covers/$mangaId/$file.256.jpg"
            }
        }
        return map
    }

    private fun pickTitle(titleObj: JSONObject?): String {
        if (titleObj == null) return ""
        for (k in listOf("en", "ja-ro", "ja", "fa", "zh", "ko")) {
            val v = titleObj.optString(k)
            if (!v.isNullOrBlank()) return v
        }
        val keys = titleObj.keys()
        return if (keys.hasNext()) titleObj.optString(keys.next()) else ""
    }

    override suspend fun detail(mid: String): MangaDetail {
        val url = "$api/manga/$mid?includes%5B%5D=cover_art&includes%5B%5D=author&includes%5B%5D=artist"
        val json = Net.getJson(url, uaHeaders)
        val m = json.optJSONObject("data") ?: error("no manga data")
        val attrs = m.optJSONObject("attributes") ?: JSONObject()

        var cover = ""
        val included = json.optJSONArray("included")
        val relationships = m.optJSONArray("relationships")
        // cover from relationships → find included cover_art
        var coverFile: String? = null
        if (relationships != null) {
            for (i in 0 until relationships.length()) {
                val r = relationships.optJSONObject(i)
                if (r?.optString("type") == "cover_art") {
                    coverFile = r.optJSONObject("attributes")?.optString("fileName")
                }
            }
        }
        if (included != null) {
            for (i in 0 until included.length()) {
                val inc = included.optJSONObject(i)
                if (inc?.optString("type") == "cover_art") {
                    coverFile = inc.optJSONObject("attributes")?.optString("fileName") ?: coverFile
                }
            }
        }
        coverFile?.let { cover = "https://mangadex.org/covers/$mid/$it.512.jpg" }

        val authors = ArrayList<String>()
        if (included != null) {
            for (i in 0 until included.length()) {
                val inc = included.optJSONObject(i)
                val t = inc?.optString("type")
                if (t == "author" || t == "artist") {
                    val n = inc.optJSONObject("attributes")?.optString("name")
                    if (!n.isNullOrBlank()) authors.add(n)
                }
            }
        }

        val desc = attrs.optJSONObject("description")?.let { pickTitle(it) } ?: ""
        val tags = ArrayList<String>()
        val tagArr = attrs.optJSONArray("tags")
        if (tagArr != null) {
            for (i in 0 until tagArr.length()) {
                val name = tagArr.optJSONObject(i)?.optJSONObject("attributes")?.optJSONObject("name")
                val n = name?.let { pickTitle(it) }
                if (!n.isNullOrBlank()) tags.add(n)
            }
        }
        val rating = attrs.optString("contentRating", "safe")
        val adult = rating == "explicit" || rating == "pornographic"

        val chapters = fetchChapters(mid, adult)
        return MangaDetail(
            id = mid,
            source = id,
            title = pickTitle(attrs.optJSONObject("title")).ifBlank { "Untitled" },
            cover = cover,
            description = desc,
            authors = authors.joinToString("، "),
            status = attrs.optString("status"),
            tags = tags,
            adult = adult,
            chapters = chapters
        )
    }

    private suspend fun fetchChapters(mid: String, adult: Boolean): List<Chapter> {
        val langs = listOf("en", "fa", "ja", "es", "ru")
        val langQ = langs.joinToString("&") { "translatedLanguage%5B%5D=$it" }
        val out = ArrayList<Chapter>()
        var offset = 0
        repeat(4) {
            val url = "$api/manga/$mid/feed?limit=500&offset=$offset&$langQ&order%5Bchapter%5D=asc&${ratingsQuery()}"
            val json = try { Net.getJson(url, uaHeaders) } catch (t: Throwable) { return@repeat }
            val data = json.optJSONArray("data") ?: return@repeat
            for (i in 0 until data.length()) {
                val c = data.optJSONObject(i) ?: continue
                val a = c.optJSONObject("attributes") ?: continue
                val title = a.optJSONObject("title")?.let { pickTitle(it) } ?: ""
                out.add(
                    Chapter(
                        id = c.optString("id"),
                        mangaId = mid,
                        title = title,
                        number = a.optString("chapter"),
                        volume = a.optString("volume"),
                        lang = a.optString("translatedLanguage"),
                        published = a.optJSONObject("publishAt")?.optString("date") ?: "",
                        adult = adult
                    )
                )
            }
            val total = json.optInt("total", 0)
            offset += 500
            if (offset >= total || data.length() == 0) return@repeat
        }
        // drop duplicates (same chapter number across languages — keep first lang priority)
        return out.distinctBy { it.number + "|" + it.lang }
    }

    override suspend fun pages(chapterId: String): List<String> {
        var lastErr: Throwable? = null
        repeat(2) {
            try {
                val json = Net.getJson("$api/at-home/server/$chapterId", uaHeaders, noCache = true)
                val base = json.optString("baseUrl")
                val ch = json.optJSONObject("chapter") ?: return emptyList()
                val hash = ch.optString("hash")
                val files = ch.optJSONArray("data") ?: JSONArray()
                if (base.isNotBlank() && hash.isNotBlank() && files.length() > 0) {
                    val urls = ArrayList<String>(files.length())
                    for (i in 0 until files.length()) {
                        urls.add("$base/data/$hash/${files.getString(i)}")
                    }
                    return urls
                }
            } catch (t: Throwable) { lastErr = t }
        }
        throw lastErr ?: IllegalStateException("at-home failed for $chapterId")
    }
}
