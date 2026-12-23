package com.vibecomics.app.sources

import com.vibecomics.app.core.Chapter
import com.vibecomics.app.core.MangaDetail
import com.vibecomics.app.core.SearchResult
import com.vibecomics.app.net.Net
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Comick (api.comick.fun) — public REST API.
 * Chapter ids are "hid"s; pages come from /chapter/{hid}/images.
 */
class ComickSource : OnlineSource {
    override val id = "comick"
    override val name = "Comick"
    override val adultOnly = false

    private val api = "https://api.comick.fun"

    private fun firstArray(root: JSONObject, vararg keys: String): JSONArray? {
        for (k in keys) {
            root.optJSONArray(k)?.let { return it }
        }
        return null
    }

    override suspend fun search(query: String, page: Int, adult: Boolean): List<SearchResult> {
        val url = "$api/search?q=${URLEncoder.encode(query, "UTF-8")}&limit=20&page=$page"
        val body = Net.getString(url, noCache = true)
        val items = try {
            JSONArray(body) // bare array response
        } catch (_: Throwable) {
            val json = JSONObject(body)
            firstArray(json, "data", "result") ?: parseTopLevelArray(json)
        }

        val out = ArrayList<SearchResult>()
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val slug = o.optString("slug").ifBlank { o.optString("id") }
            if (slug.isBlank()) continue
            val title = o.optString("title").ifBlank { o.optString("comic_name") }
            val cover = o.optString("cover_url").ifBlank { o.optString("cover") }
            out.add(
                SearchResult(
                    id = slug,
                    source = id,
                    title = title.ifBlank { slug },
                    cover = cover,
                    subtitle = o.optString("status"),
                    adult = o.optBoolean("adult", false)
                )
            )
        }
        return out
    }

    private fun parseTopLevelArray(json: JSONObject): JSONArray {
        // last resort: look for any array of objects with a slug field
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = json.opt(k)
            if (v is JSONArray && v.length() > 0 && v.optJSONObject(0)?.has("slug") == true) return v
        }
        return JSONArray()
    }

    override suspend fun detail(idOrSlug: String): MangaDetail {
        val comicJson = Net.getJson("$api/comic/$idOrSlug")
        val comic = comicJson.optJSONObject("comic") ?: comicJson
        val slug = comic.optString("slug").ifBlank { idOrSlug }
        val title = comic.optString("title").ifBlank { comic.optString("comic_name") }
        val cover = comic.optString("cover_url").ifBlank { comic.optString("cover") }
        val desc = comic.optString("desc").ifBlank { comic.optString("description") }
        val status = comic.optString("status")
        val authors = listOfNotNull(
            comic.optString("author").takeIf { it.isNotBlank() },
            comic.optString("artists").takeIf { it.isNotBlank() }
        ).joinToString("، ")

        val tags = ArrayList<String>()
        val tagArr = firstArray(comicJson, "tags") ?: firstArray(comic, "tags")
        if (tagArr != null) {
            for (i in 0 until tagArr.length()) {
                val t = tagArr.optJSONObject(i)
                val name = t?.optString("name") ?: t?.optJSONObject("tag")?.optString("name")
                if (!name.isNullOrBlank()) tags.add(name)
            }
        }
        val adult = comic.optBoolean("adult", false) ||
            tags.any { it.equals("adult", true) || it.equals("hentai", true) }

        val chapters = fetchChapters(slug)
        return MangaDetail(
            id = slug,
            source = id,
            title = title.ifBlank { slug },
            cover = cover,
            description = desc,
            authors = authors,
            status = status,
            tags = tags,
            adult = adult,
            chapters = chapters
        )
    }

    private suspend fun fetchChapters(slug: String): List<Chapter> {
        val out = ArrayList<Chapter>()
        try {
            var page = 1
            repeat(4) {
                val json = Net.getJson("$api/comic/$slug/chapters?limit=500&page=$page")
                val arr = firstArray(json, "chapters", "data") ?: return@repeat
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val hid = c.optString("hid").ifBlank { c.optString("id") }
                    if (hid.isBlank()) continue
                    out.add(
                        Chapter(
                            id = hid,
                            mangaId = slug,
                            title = c.optString("title"),
                            number = c.optString("chap").ifBlank { c.optString("chapter") },
                            volume = c.optString("vol"),
                            lang = c.optString("lang_name").ifBlank { c.optString("language") },
                            published = c.optString("created_at"),
                            adult = false
                        )
                    )
                }
                if (arr.length() < 500) return@repeat
                page++
            }
        } catch (_: Throwable) {}
        return out.sortedBy { it.number.toFloatOrNull() ?: Float.MAX_VALUE }
    }

    override suspend fun pages(hid: String): List<String> {
        val json = Net.getJson("$api/chapter/$hid/images", noCache = true)
        val arr = firstArray(json, "images", "data", "result")
            ?: json.optJSONObject("chapter")?.let { firstArray(it, "images", "data") }
            ?: JSONArray()

        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").ifBlank {
                val b2 = o.optString("b2key")
                if (b2.isNotBlank()) "https://cdn.comick.fun/$b2" else ""
            }
            if (url.isNotBlank()) out.add(url)
        }
        if (out.isEmpty()) {
            // response might be a flat list of url strings
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                if (v is String && v.startsWith("http")) out.add(v)
            }
        }
        if (out.isEmpty()) error("no images for chapter $hid")
        return out
    }
}
