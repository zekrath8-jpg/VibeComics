package com.vibecomics.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class OnlineUnavailable : Exception("online unavailable")

/** One series from the online catalog. */
data class OnlineManga(
    val id: String,
    val title: String,
    val coverUrl: String?,
    val description: String = "",
    val status: String = "",
    val year: Int? = null,
    val authors: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val rating: Float? = null,
    val follows: Int? = null,
    val sourceId: String = OnlineApi.SRC_MANGADEX,
    val sourceName: String = OnlineApi.sourceName(OnlineApi.SRC_MANGADEX),
)

/** One readable online chapter. */
data class OnlineChapter(
    val id: String,
    val number: String,
    val title: String,
    val lang: String,
    val pages: Int,
    val group: String = "",
    val sourceId: String = OnlineApi.SRC_MANGADEX,
) {
    val label: String
        get() = if (sourceId == OnlineApi.SRC_NHENTAI) {
            if (pages > 0) "$title · $pages pages" else title
        } else buildString {
            append("Ch. ")
            append(number.ifBlank { "?" })
            if (title.isNotBlank()) {
                append(" · ")
                append(title)
            }
        }

    /** Numeric sort key. Chapters without a number go to the end. */
    val order: Double get() = number.toDoubleOrNull() ?: Double.MAX_VALUE
}

/**
 * Multi-source online catalog:
 *  - MangaDex (manga, manhwa, manhua, comics, many languages)
 *  - Comick (huge manga / manhwa / manhua / comics catalog)
 *  - Asura Scans (original manhwa, fast releases)
 *
 * Every request goes through [Net], which falls back to relays when the direct host is blocked.
 */
object OnlineApi {
    const val SRC_MANGADEX = "mangadex"
    const val SRC_COMICK = "comick"
    const val SRC_ASURA = "asura"
    const val SRC_ALL = "all"

    /** MangaDex filtered to adult titles only. Shown only after the 18+ age check. */
    const val SRC_MANGADEX_18 = "mangadex18"

    /** NHentai: adult manga, manhwa and doujinshi through its public v2 API. */
    const val SRC_NHENTAI = "nhentai"

    /** Adult section: query NHentai and MangaDex 18+ together (works if one of them is blocked). */
    const val SRC_ADULT_ALL = "adultall"

    val sourceIds = listOf(SRC_MANGADEX, SRC_COMICK, SRC_ASURA)

    /** Physical sources available inside the 18+ section (after the age check). */
    val adultSourceIds = listOf(SRC_NHENTAI, SRC_MANGADEX_18)

    fun sourceName(id: String): String = when (id) {
        SRC_MANGADEX -> "MangaDex"
        SRC_MANGADEX_18 -> "MangaDex 18+"
        SRC_NHENTAI -> "NHentai"
        SRC_ADULT_ALL -> "18+"
        SRC_COMICK -> "Comick"
        SRC_ASURA -> "Asura Scans"
        else -> "Vibe"
    }

    private const val MD_BASE = "https://api.mangadex.org"
    private const val MD_COVERS = "https://uploads.mangadex.org/covers"
    private const val COMICK_BASE = "https://api.comick.dev"
    private const val COMICK_IMG = "https://meo.comick.pictures"
    private const val ASURA_BASE = "https://api.asurascans.com/api"
    private const val NH_BASE = "https://nhentai.net"
    private const val NH_IMG = "https://i.nhentai.net"
    private const val NH_THUMB = "https://t.nhentai.net"

    private const val MAX_CACHE = 96
    private val responseCache = ConcurrentHashMap<String, String>()

    fun clearCache() = responseCache.clear()

    private fun cachePut(key: String, value: String) {
        if (responseCache.size >= MAX_CACHE) responseCache.clear()
        responseCache[key] = value
    }

    private fun headersFor(sourceId: String, image: Boolean = false): Map<String, String> = when (sourceId) {
        SRC_MANGADEX, SRC_MANGADEX_18 -> mapOf(
            "User-Agent" to "VibeComics/2.0 (Android)",
            "Accept" to if (image) "image/*" else "application/json",
        )
        SRC_COMICK -> mapOf(
            "User-Agent" to "VibeComics/2.0 (Android)",
            "Accept" to if (image) "image/*" else "application/json",
            "Referer" to "https://comick.io/",
        )
        SRC_ASURA -> mapOf(
            "User-Agent" to "VibeComics/2.0 (Android)",
            "Accept" to if (image) "image/*" else "application/json",
            "Referer" to "https://asurascans.com/",
        )
        SRC_NHENTAI -> mapOf(
            "User-Agent" to Net.BROWSER_UA,
            "Accept" to if (image) "image/*" else "application/json",
            "Referer" to "https://nhentai.net/",
        )
        else -> mapOf("User-Agent" to Net.DEFAULT_UA)
    }

    fun imageHeaders(sourceId: String): Map<String, String> = headersFor(sourceId, image = true)

    private suspend fun getText(sourceId: String, url: String, useCache: Boolean = true, timeoutMs: Int = 12_000): String? {
        val key = "$sourceId|$url"
        if (useCache) responseCache[key]?.let { return it }
        // Race the direct host against proxies/relays and accept only real JSON answers.
        val body = Net.fetchReliable(url, headersFor(sourceId), timeoutMs) { text ->
            val head = text.trimStart()
            head.startsWith("{") || head.startsWith("[")
        }
        if (body != null && useCache) cachePut(key, body)
        return body
    }

    private fun q(value: String): String = Net.encode(value)

    // ---------------------------------------------------------------- facades

    /** Backwards-compatible search/browse on one source. */
    suspend fun listManga(
        query: String,
        sort: String,
        offset: Int = 0,
        limit: Int = 24,
        sourceId: String = SRC_MANGADEX,
        adult: Boolean = false,
    ): List<OnlineManga> = when (sourceId) {
        SRC_ALL -> if (query.isNotBlank()) searchAll(query, limit) else browseAll(sort, offset, limit)
        SRC_ADULT_ALL -> listAdultAll(query, sort, offset, limit)
        else -> {
            val adultFlag = adult || sourceId == SRC_MANGADEX_18 || sourceId == SRC_NHENTAI
            if (adultFlag) adultListWithFallback(sourceId, query, sort, offset, limit)
            else sourceById(sourceId).list(query, sort, offset, limit, false)
        }
    }

    /**
     * Adult catalog: asks NHentai and MangaDex 18+ at the same time and merges the results.
     * If one host is blocked by the network or a VPN IP, the other one still fills the page.
     */
    private suspend fun listAdultAll(query: String, sort: String, offset: Int, limit: Int): List<OnlineManga> = coroutineScope {
        val results = adultSourceIds.map { id ->
            async(Dispatchers.IO) {
                runCatching { sourceById(id).list(query, sort, offset, limit.coerceAtLeast(12), true) }
            }
        }.awaitAll()
        val parts = results.mapNotNull { it.getOrNull() }.filter { it.isNotEmpty() }
        if (results.all { it.isFailure }) throw OnlineUnavailable()
        if (parts.isEmpty()) emptyList() else interleave(parts, limit)
    }

    /** Uses the chosen adult source first, then transparently falls back to the other one. */
    private suspend fun adultListWithFallback(
        sourceId: String,
        query: String,
        sort: String,
        offset: Int,
        limit: Int,
    ): List<OnlineManga> {
        val first = runCatching { sourceById(sourceId).list(query, sort, offset, limit, true) }
        first.getOrNull()?.let { return it }
        var lastError: Throwable? = first.exceptionOrNull()
        for (other in adultSourceIds) {
            if (other == sourceId) continue
            val res = runCatching { sourceById(other).list(query, sort, offset, limit, true) }
            res.getOrNull()?.let { return it }
            if (lastError == null) lastError = res.exceptionOrNull()
        }
        throw OnlineUnavailable()
    }

    suspend fun searchAll(query: String, limit: Int = 24): List<OnlineManga> = coroutineScope {
        val parts = sourceIds.map { id ->
            async(Dispatchers.IO) {
                runCatching { sourceById(id).list(query, "search", 0, limit) }.getOrDefault(emptyList())
            }
        }.awaitAll()
        interleave(parts, limit)
    }

    suspend fun browseAll(sort: String, offset: Int, limit: Int): List<OnlineManga> = coroutineScope {
        val parts = sourceIds.map { id ->
            async(Dispatchers.IO) {
                runCatching { sourceById(id).list("", sort, offset, limit) }.getOrDefault(emptyList())
            }
        }.awaitAll()
        if (parts.all { it.isEmpty() }) throw OnlineUnavailable()
        interleave(parts, limit)
    }

    /** Round-robin merge so the first screen shows every source. */
    fun interleave(parts: List<List<OnlineManga>>, limit: Int): List<OnlineManga> {
        val out = ArrayList<OnlineManga>()
        val seen = HashSet<String>()
        val max = parts.maxOfOrNull { it.size } ?: 0
        var i = 0
        while (i < max && out.size < limit) {
            for (p in parts) {
                val m = p.getOrNull(i) ?: continue
                if (seen.add("${m.sourceId}:${m.id}")) out.add(m)
                if (out.size >= limit) break
            }
            i++
        }
        return out
    }

    /** Full series info (rating, follows, tags) for the detail screen. Never throws. */
    suspend fun mangaDetail(manga: OnlineManga): OnlineManga = withContext(Dispatchers.IO) {
        runCatching { sourceById(manga.sourceId).detail(manga) }.getOrDefault(manga)
    }

    /** Chapters for a series, sorted by chapter number. */
    suspend fun listChapters(
        mangaId: String,
        offset: Int = 0,
        limit: Int = 100,
        sourceId: String = SRC_MANGADEX,
    ): List<OnlineChapter> = withContext(Dispatchers.IO) {
        sourceById(sourceId).chapters(mangaId, offset, limit)
    }

    /** Direct image URLs for one chapter. */
    suspend fun chapterPageUrls(
        chapterId: String,
        sourceId: String = SRC_MANGADEX,
    ): List<String> = withContext(Dispatchers.IO) {
        sourceById(sourceId).pages(chapterId)
    }

    private fun sourceById(id: String): OnlineSource = when (id) {
        SRC_COMICK -> ComickSource
        SRC_ASURA -> AsuraSource
        SRC_NHENTAI -> NHentaiSource
        else -> MangaDexSource
    }

    // ---------------------------------------------------------------- sources

    private interface OnlineSource {
        suspend fun list(query: String, sort: String, offset: Int, limit: Int, adult: Boolean = false): List<OnlineManga>
        suspend fun detail(manga: OnlineManga): OnlineManga
        suspend fun chapters(mangaId: String, offset: Int, limit: Int): List<OnlineChapter>
        suspend fun pages(chapterId: String): List<String>
    }

    private object MangaDexSource : OnlineSource {
        override suspend fun list(query: String, sort: String, offset: Int, limit: Int, adult: Boolean): List<OnlineManga> {
            val order = when (sort) {
                "latest" -> "order[latestUploadedChapter]=desc"
                "search" -> "order[relevance]=desc"
                else -> "order[followedCount]=desc"
            }
            val title = if (query.isNotBlank()) "title=${q(query)}&" else ""
            val ratings = if (adult) {
                "&contentRating[]=pornographic"
            } else {
                "&contentRating[]=safe&contentRating[]=suggestive&contentRating[]=erotica"
            }
            val url = "$MD_BASE/manga?${title}limit=$limit&offset=$offset&$order" +
                "&includes[]=cover_art&includes[]=author" +
                ratings +
                "&hasAvailableChapters=true"
            val body = getText(SRC_MANGADEX, url) ?: throw OnlineUnavailable()
            return parseMangaList(body)
        }

        override suspend fun detail(manga: OnlineManga): OnlineManga {
            val body = getText(SRC_MANGADEX, "$MD_BASE/statistics/manga/${manga.id}") ?: return manga
            val stats = runCatching { parseStats(body, manga.id) }.getOrNull() ?: return manga
            return manga.copy(rating = stats.first ?: manga.rating, follows = stats.second ?: manga.follows)
        }

        override suspend fun chapters(mangaId: String, offset: Int, limit: Int): List<OnlineChapter> {
            val url = "$MD_BASE/manga/$mangaId/feed?limit=$limit&offset=$offset" +
                "&translatedLanguage[]=en&translatedLanguage[]=fa&translatedLanguage[]=ja" +
                "&order[chapter]=asc&includes[]=scanlation_group" +
                "&contentRating[]=safe&contentRating[]=suggestive&contentRating[]=erotica&contentRating[]=pornographic"
            val body = getText(SRC_MANGADEX, url) ?: throw OnlineUnavailable()
            return parseChapters(body)
        }

        override suspend fun pages(chapterId: String): List<String> {
            val body = getText(SRC_MANGADEX, "$MD_BASE/at-home/server/$chapterId", useCache = false)
                ?: throw OnlineUnavailable()
            return parsePages(body)
        }
    }

    private object ComickSource : OnlineSource {
        override suspend fun list(query: String, sort: String, offset: Int, limit: Int, adult: Boolean): List<OnlineManga> {
            val page = (offset / limit.coerceAtLeast(1)) + 1
            val sortParam = when (sort) {
                "latest" -> "&sort=uploaded"
                "search" -> ""
                else -> "&sort=user_follow_count"
            }
            val qParam = if (query.isNotBlank()) "q=${q(query)}&" else ""
            val url = "$COMICK_BASE/v1.0/search/?${qParam}limit=$limit&page=$page$sortParam&tachiyomi=true"
            val body = getText(SRC_COMICK, url) ?: throw OnlineUnavailable()
            return parseComickList(body)
        }

        override suspend fun detail(manga: OnlineManga): OnlineManga {
            val body = getText(SRC_COMICK, "$COMICK_BASE/v1.0/comic/${q(manga.id)}/?tachiyomi=true") ?: return manga
            return runCatching { parseComickDetail(body, manga) }.getOrDefault(manga)
        }

        override suspend fun chapters(mangaId: String, offset: Int, limit: Int): List<OnlineChapter> {
            val page = (offset / limit.coerceAtLeast(1)) + 1
            val url = "$COMICK_BASE/v1.0/comic/${q(mangaId)}/chapters/?limit=$limit&page=$page&lang=en&tachiyomi=true"
            val body = getText(SRC_COMICK, url) ?: throw OnlineUnavailable()
            return parseComickChapters(body)
        }

        override suspend fun pages(chapterId: String): List<String> {
            val body = getText(SRC_COMICK, "$COMICK_BASE/chapter/${q(chapterId)}/get_images", useCache = true)
                ?: throw OnlineUnavailable()
            return parseComickPages(body)
        }
    }

    /** Adult manga / manhwa via the public NHentai v2 API. No key is needed. */
    private object NHentaiSource : OnlineSource {
        private const val PER_PAGE = 25

        override suspend fun list(query: String, sort: String, offset: Int, limit: Int, adult: Boolean): List<OnlineManga> {
            val start = offset.coerceAtLeast(0)
            val sortParam = if (sort == "latest") "date" else "popular"
            val searchQuery = query.trim().ifBlank { "language:english" }
            val firstPage = start / PER_PAGE + 1
            val lastPage = ((start + limit - 1) / PER_PAGE) + 1
            val all = ArrayList<OnlineManga>()
            var page = firstPage
            while (page <= lastPage && page <= firstPage + 2) {
                val url = "$NH_BASE/api/v2/search?query=${q(searchQuery)}&sort=$sortParam&page=$page&per_page=$PER_PAGE"
                val body = getText(SRC_NHENTAI, url) ?: throw OnlineUnavailable()
                all.addAll(parseNhentaiList(body))
                page++
            }
            return all.drop(start - (firstPage - 1) * PER_PAGE).take(limit)
        }

        override suspend fun detail(manga: OnlineManga): OnlineManga {
            val body = getText(SRC_NHENTAI, "$NH_BASE/api/v2/galleries/${q(manga.id)}") ?: return manga
            return runCatching { parseNhentaiDetail(body, manga) }.getOrDefault(manga)
        }

        override suspend fun chapters(mangaId: String, offset: Int, limit: Int): List<OnlineChapter> {
            val body = getText(SRC_NHENTAI, "$NH_BASE/api/v2/galleries/${q(mangaId)}") ?: throw OnlineUnavailable()
            val pages = runCatching { JSONObject(body).optInt("num_pages", 0) }.getOrDefault(0)
            return listOf(
                OnlineChapter(
                    id = mangaId,
                    number = "1",
                    title = "Full gallery",
                    lang = "en",
                    pages = pages,
                    group = "NHentai",
                    sourceId = SRC_NHENTAI,
                )
            )
        }

        override suspend fun pages(chapterId: String): List<String> {
            val body = getText(SRC_NHENTAI, "$NH_BASE/api/v2/galleries/${q(chapterId)}", useCache = false)
                ?: throw OnlineUnavailable()
            return parseNhentaiPages(body)
        }
    }

    private object AsuraSource : OnlineSource {
        override suspend fun list(query: String, sort: String, offset: Int, limit: Int, adult: Boolean): List<OnlineManga> {
            val order = if (sort == "latest") "latest" else "popular"
            val search = if (query.isNotBlank()) "&search=${q(query)}" else ""
            val url = "$ASURA_BASE/series?offset=$offset&limit=$limit&order=$order$search"
            val body = getText(SRC_ASURA, url) ?: throw OnlineUnavailable()
            return parseAsuraList(body)
        }

        override suspend fun detail(manga: OnlineManga): OnlineManga {
            val body = getText(SRC_ASURA, "$ASURA_BASE/series/${q(manga.id)}") ?: return manga
            return runCatching { parseAsuraDetail(body) ?: manga }.getOrDefault(manga)
        }

        override suspend fun chapters(mangaId: String, offset: Int, limit: Int): List<OnlineChapter> {
            val body = getText(SRC_ASURA, "$ASURA_BASE/series/${q(mangaId)}/chapters") ?: throw OnlineUnavailable()
            return parseAsuraChapters(body, mangaId).drop(offset).take(limit)
        }

        override suspend fun pages(chapterId: String): List<String> {
            val slug = chapterId.substringBefore('|')
            val number = chapterId.substringAfter('|', "")
            if (slug.isBlank() || number.isBlank()) throw OnlineUnavailable()
            val body = getText(SRC_ASURA, "$ASURA_BASE/series/${q(slug)}/chapters/${q(number)}", useCache = false)
                ?: throw OnlineUnavailable()
            return parseAsuraPages(body)
        }
    }

    // ---------------------------------------------------------------- MangaDex parsers

    private fun pickText(obj: JSONObject?): String {
        if (obj == null) return ""
        for (key in listOf("en", "fa", "ja", "ko", "zh")) {
            val v = obj.optString(key, "")
            if (v.isNotBlank()) return v
        }
        val keys = obj.keys()
        while (keys.hasNext()) {
            val v = obj.optString(keys.next(), "")
            if (v.isNotBlank()) return v
        }
        return ""
    }

    fun parseMangaList(json: String): List<OnlineManga> {
        val root = JSONObject(json)
        val data = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<OnlineManga>(data.length())
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            val attrs = item.optJSONObject("attributes") ?: JSONObject()
            val title = pickText(attrs.optJSONObject("title")).ifBlank { "Untitled" }
            val description = pickText(attrs.optJSONObject("description"))
            val status = attrs.optString("status", "")
            val year = if (attrs.isNull("year")) null else attrs.optInt("year").takeIf { it > 0 }
            val tags = ArrayList<String>()
            attrs.optJSONArray("tags")?.let { arr ->
                for (t in 0 until arr.length()) {
                    val tObj = arr.optJSONObject(t) ?: continue
                    val name = pickText(tObj.optJSONObject("attributes")?.optJSONObject("name"))
                    if (name.isNotBlank() && tObj.optJSONObject("attributes")?.optString("group") == "genre") tags.add(name)
                }
            }
            if (tags.isEmpty()) {
                attrs.optJSONArray("tags")?.let { arr ->
                    for (t in 0 until arr.length()) {
                        val tObj = arr.optJSONObject(t) ?: continue
                        val name = pickText(tObj.optJSONObject("attributes")?.optJSONObject("name"))
                        if (name.isNotBlank()) tags.add(name)
                    }
                }
            }
            val authors = ArrayList<String>()
            var coverFile: String? = null
            item.optJSONArray("relationships")?.let { rel ->
                for (r in 0 until rel.length()) {
                    val rObj = rel.optJSONObject(r) ?: continue
                    when (rObj.optString("type")) {
                        "author", "artist" -> {
                            val name = rObj.optJSONObject("attributes")?.optString("name", "").orEmpty()
                            if (name.isNotBlank() && !authors.contains(name)) authors.add(name)
                        }
                        "cover_art" -> {
                            val f = rObj.optJSONObject("attributes")?.optString("fileName", "").orEmpty()
                            if (f.isNotBlank()) coverFile = f
                        }
                    }
                }
            }
            val coverUrl = coverFile?.let { "$MD_COVERS/$id/$it.512.jpg" }
            out.add(
                OnlineManga(
                    id = id,
                    title = title,
                    coverUrl = coverUrl,
                    description = description,
                    status = status,
                    year = year,
                    authors = authors,
                    tags = tags,
                    rating = null,
                    follows = null,
                    sourceId = SRC_MANGADEX,
                    sourceName = sourceName(SRC_MANGADEX),
                )
            )
        }
        return out
    }

    fun parseChapters(json: String): List<OnlineChapter> {
        val root = JSONObject(json)
        val data = root.optJSONArray("data") ?: return emptyList()
        val byNumber = LinkedHashMap<String, OnlineChapter>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            val attrs = item.optJSONObject("attributes") ?: continue
            if (!attrs.isNull("externalUrl")) continue
            val number = attrs.optString("chapter", "").ifBlank { attrs.optString("volume", "") }
            val title = attrs.optString("title", "")
            val lang = attrs.optString("translatedLanguage", "")
            val pages = attrs.optInt("pages", 0)
            if (pages <= 0) continue
            var group = ""
            item.optJSONArray("relationships")?.let { rel ->
                for (r in 0 until rel.length()) {
                    val rObj = rel.optJSONObject(r) ?: continue
                    if (rObj.optString("type") == "scanlation_group") {
                        val name = rObj.optJSONObject("attributes")?.optString("name", "").orEmpty()
                        if (name.isNotBlank()) group = name
                    }
                }
            }
            val chapter = OnlineChapter(id, number, title, lang, pages, group, SRC_MANGADEX)
            val key = number.ifBlank { id }
            val existing = byNumber[key]
            // Keep one version per chapter, preferring English, then Persian, then the first one.
            if (existing == null || (existing.lang != "en" && lang == "en") || (existing.lang == "en" && lang == "fa")) {
                byNumber[key] = chapter
            }
        }
        return byNumber.values.sortedWith(compareBy({ it.order }, { it.number }))
    }

    fun parseStats(json: String, mangaId: String): Pair<Float?, Int?>? {
        val root = JSONObject(json)
        val stats = root.optJSONObject("statistics")?.optJSONObject(mangaId) ?: return null
        val rating = stats.optJSONObject("rating")?.let { r ->
            if (r.isNull("average")) null else r.optDouble("average").toFloat()
        }
        val follows = if (stats.isNull("follows")) null else stats.optInt("follows")
        return rating to follows
    }

    fun parsePages(json: String): List<String> {
        val root = JSONObject(json)
        val base = root.optString("baseUrl", "").trimEnd('/')
        val chapter = root.optJSONObject("chapter") ?: return emptyList()
        val hash = chapter.optString("hash", "")
        if (base.isBlank() || hash.isBlank()) return emptyList()
        val data: JSONArray = chapter.optJSONArray("data") ?: chapter.optJSONArray("dataSaver") ?: return emptyList()
        val folder = if (chapter.optJSONArray("data") != null) "data" else "data-saver"
        val out = ArrayList<String>(data.length())
        for (i in 0 until data.length()) {
            val name = data.optString(i, "")
            if (name.isNotBlank()) out.add("$base/$folder/$hash/$name")
        }
        return out
    }

    /** Human readable status from the API value. */
    fun statusKey(status: String): String = status.lowercase(Locale.US)

    // ---------------------------------------------------------------- Comick parsers

    private fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun comickStatus(code: Int): String = when (code) {
        1 -> "ongoing"
        2 -> "completed"
        3 -> "cancelled"
        4 -> "hiatus"
        else -> ""
    }

    fun parseComickList(json: String): List<OnlineManga> {
        val root = runCatching { JSONTokener(json).nextValue() }.getOrNull() ?: return emptyList()
        val arr = when (root) {
            is JSONArray -> root
            is JSONObject -> root.optJSONArray("data") ?: root.optJSONArray("result") ?: return emptyList()
            else -> return emptyList()
        }
        val out = ArrayList<OnlineManga>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val slug = o.optString("slug").ifBlank { o.optString("hid") }
            if (slug.isBlank()) continue
            val title = o.optString("title").ifBlank { o.optString("name") }.ifBlank { "Untitled" }
            val cover = o.optJSONArray("md_covers")?.optJSONObject(0)?.optString("b2key", "")?.takeIf { it.isNotBlank() }
                ?: o.optString("cover_url", "").takeIf { it.isNotBlank() }
                ?: o.optString("cover", "").takeIf { it.isNotBlank() }
            val coverUrl = when {
                cover == null -> null
                cover.startsWith("http") -> cover
                else -> "$COMICK_IMG/$cover"
            }
            val rating = o.optString("rating", "").toFloatOrNull()?.takeIf { it > 0f }
                ?: if (o.isNull("rating")) null else o.optDouble("rating", 0.0).toFloat().takeIf { it > 0f && !it.isNaN() }
            val tags = ArrayList<String>()
            val genres = o.optJSONArray("genres") ?: o.optJSONArray("md_comic_md_genres")
            if (genres != null) {
                for (g in 0 until genres.length()) {
                    val gObj = genres.optJSONObject(g) ?: continue
                    val name = gObj.optString("name", "").ifBlank {
                        gObj.optJSONObject("md_genres")?.optString("name", "").orEmpty()
                    }
                    if (name.isNotBlank()) tags.add(name)
                }
            }
            val country = o.optString("country", "")
            if (country == "kr" && !tags.contains("Manhwa")) tags.add(0, "Manhwa")
            if (country == "cn" && !tags.contains("Manhua")) tags.add(0, "Manhua")
            if (country == "jp" && !tags.contains("Manga")) tags.add(0, "Manga")
            val authors = ArrayList<String>()
            o.optJSONArray("authors")?.let { a ->
                for (x in 0 until a.length()) {
                    val aObj = a.optJSONObject(x) ?: continue
                    val n = aObj.optString("name", aObj.optString("title", ""))
                    if (n.isNotBlank()) authors.add(n)
                }
            }
            val year = if (o.isNull("year")) null else o.optInt("year").takeIf { it > 0 }
            out.add(
                OnlineManga(
                    id = slug,
                    title = title,
                    coverUrl = coverUrl,
                    description = o.optString("desc", o.optString("description", "")),
                    status = comickStatus(o.optInt("status", 0)),
                    year = year,
                    authors = authors,
                    tags = tags,
                    rating = rating,
                    follows = if (o.isNull("user_follow_count")) null else o.optInt("user_follow_count"),
                    sourceId = SRC_COMICK,
                    sourceName = sourceName(SRC_COMICK),
                )
            )
        }
        return out
    }

    fun parseComickDetail(json: String, base: OnlineManga): OnlineManga {
        val root = JSONObject(json)
        val o = root.optJSONObject("comic") ?: root
        val rating = o.optString("rating", "").toFloatOrNull()?.takeIf { it > 0f } ?: base.rating
        val follows = if (o.isNull("user_follow_count")) base.follows else o.optInt("user_follow_count")
        val desc = o.optString("desc", "").ifBlank { base.description }
        val tags = ArrayList<String>()
        o.optJSONArray("md_comic_md_genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val name = g.optJSONObject("md_genres")?.optString("name", "").orEmpty()
                if (name.isNotBlank()) tags.add(name)
            }
        }
        return base.copy(
            description = desc.ifBlank { base.description },
            rating = rating,
            follows = follows,
            tags = if (tags.isNotEmpty()) tags else base.tags,
            status = comickStatus(o.optInt("status", 0)).ifBlank { base.status },
        )
    }

    fun parseComickChapters(json: String): List<OnlineChapter> {
        val root = runCatching { JSONTokener(json).nextValue() }.getOrNull() ?: return emptyList()
        val arr: JSONArray? = when (root) {
            is JSONArray -> root
            is JSONObject -> root.optJSONArray("chapters") ?: root.optJSONArray("data") ?: root.optJSONArray("result")
            else -> null
        }
        if (arr == null) {
            // Some responses wrap the list under a numeric key.
            if (root is JSONObject) {
                val alt = ArrayList<OnlineChapter>()
                for (k in root.keys()) {
                    val inner = root.optJSONArray(k) ?: continue
                    alt.addAll(parseComickChaptersArray(inner))
                }
                return alt.sortedWith(compareBy({ it.order }, { it.number }))
            }
            return emptyList()
        }
        return parseComickChaptersArray(arr).sortedWith(compareBy({ it.order }, { it.number }))
    }

    private fun parseComickChaptersArray(arr: JSONArray): List<OnlineChapter> {
        val out = ArrayList<OnlineChapter>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("hid").ifBlank { o.optString("id") }
            if (id.isBlank()) continue
            val number = o.optString("chap", "").ifBlank {
                if (o.isNull("chapter")) "" else o.optDouble("chapter", Double.NaN).let { if (it.isNaN()) "" else formatNumber(it) }
            }
            val title = o.optString("title", "").trim()
            val lang = o.optString("lang", "").ifBlank { o.optString("translatedLanguage", "en") }
            val pages = if (o.isNull("pages")) 0 else o.optInt("pages", 0)
            val group = o.optString("group_name", "").ifBlank { o.optString("group", "") }
            out.add(OnlineChapter(id, number, title, lang, pages, group, SRC_COMICK))
        }
        return out
    }

    private fun formatNumber(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString().trimEnd('0').trimEnd('.')

    fun parseComickPages(json: String): List<String> {
        val root = runCatching { JSONTokener(json).nextValue() }.getOrNull() ?: return emptyList()
        val keys = ArrayList<String>()
        fun addKey(raw: String?) {
            val k = raw?.trim().orEmpty()
            if (k.isEmpty()) return
            if (k.startsWith("http")) keys.add(k)
            else {
                val cleaned = k.trimStart('/')
                keys.add("$COMICK_IMG/$cleaned")
            }
        }
        fun collectImages(node: Any?) {
            when (node) {
                is JSONArray -> for (i in 0 until node.length()) {
                    val it = node.opt(i)
                    when (it) {
                        is String -> addKey(it)
                        is JSONObject -> {
                            val key = it.optString("b2key", "").ifBlank { it.optString("url", "").ifBlank { it.optString("img", "") } }
                            if (key.isNotBlank()) addKey(key)
                        }
                        else -> {}
                    }
                }
                is JSONObject -> {
                    val key = node.optString("b2key", "").ifBlank { node.optString("url", "") }
                    if (key.isNotBlank()) addKey(key)
                }
                else -> {}
            }
        }
        when (root) {
            is JSONArray -> collectImages(root)
            is JSONObject -> {
                val chapter = root.optJSONObject("chapter")
                if (chapter != null) {
                    val imgs = chapter.optJSONArray("md_images") ?: chapter.optJSONArray("images")
                    collectImages(imgs)
                }
                if (keys.isEmpty()) {
                    val imgs = root.optJSONArray("md_images") ?: root.optJSONArray("images")
                        ?: root.optJSONArray("pages") ?: root.optJSONArray("data") ?: root.optJSONArray("result")
                    collectImages(imgs)
                }
            }
        }
        return keys
    }

    // ---------------------------------------------------------------- NHentai parsers

    fun parseNhentaiList(json: String): List<OnlineManga> {
        val root = runCatching { JSONTokener(json).nextValue() }.getOrNull() ?: return emptyList()
        val arr: JSONArray = when (root) {
            is JSONArray -> root
            is JSONObject -> root.optJSONArray("result") ?: root.optJSONArray("data") ?: return emptyList()
            else -> return emptyList()
        }
        val out = ArrayList<OnlineManga>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("media_id") }
            if (id.isBlank()) continue
            val title = o.optString("english_title").ifBlank {
                o.optString("japanese_title").ifBlank { o.optString("title") }
            }.ifBlank { "Untitled" }
            val thumb = o.optString("thumbnail", "")
            val coverUrl = when {
                thumb.isBlank() -> null
                thumb.startsWith("http") -> thumb
                else -> "$NH_THUMB/${thumb.trimStart('/')}"
            }
            val tagIds = ArrayList<String>()
            o.optJSONArray("tag_ids")?.let { ids ->
                for (k in 0 until ids.length()) tagIds.add(ids.optString(k))
            }
            val follows = if (o.isNull("num_favorites")) null else o.optInt("num_favorites")
            out.add(
                OnlineManga(
                    id = id,
                    title = title,
                    coverUrl = coverUrl,
                    status = "",
                    year = null,
                    tags = tagIds,
                    follows = follows,
                    sourceId = SRC_NHENTAI,
                    sourceName = sourceName(SRC_NHENTAI),
                )
            )
        }
        return out
    }

    fun parseNhentaiDetail(json: String, base: OnlineManga): OnlineManga {
        val root = JSONObject(json)
        val titleObj = root.optJSONObject("title")
        val title = titleObj?.let { t ->
            t.optString("english").ifBlank { t.optString("pretty") }
        }.orEmpty().ifBlank { base.title }
        val tags = ArrayList<String>()
        val authors = ArrayList<String>()
        root.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val name = t.optString("name", "").trim()
                if (name.isBlank()) continue
                when (t.optString("type", "")) {
                    "language", "category" -> {}
                    "artist", "group" -> if (!authors.contains(name)) authors.add(name)
                    else -> if (!tags.contains(name)) tags.add(name)
                }
            }
        }
        val follows = if (root.isNull("num_favorites")) base.follows else root.optInt("num_favorites")
        return base.copy(
            title = title,
            description = tags.take(18).joinToString(", "),
            tags = if (tags.isNotEmpty()) tags else base.tags,
            authors = if (authors.isNotEmpty()) authors else base.authors,
            follows = follows,
        )
    }

    fun parseNhentaiPages(json: String): List<String> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("pages") ?: return emptyList()
        val mediaId = root.optString("media_id", "")
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            var path = o.optString("path", "")
            if (path.isBlank() && mediaId.isNotBlank()) {
                val number = o.optInt("number", i + 1)
                path = "galleries/$mediaId/$number.jpg"
            }
            if (path.isBlank()) continue
            out.add(if (path.startsWith("http")) path else "$NH_IMG/${path.trimStart('/')}")
        }
        return out
    }

    // ---------------------------------------------------------------- Asura parsers

    private fun parseAsuraItem(o: JSONObject): OnlineManga? {
        val slug = o.optString("slug", "").ifBlank { o.optString("series_slug", "") }
        if (slug.isBlank()) return null
        val tags = ArrayList<String>()
        o.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val n = g.optString("name", "").ifBlank { g.optString("slug", "") }
                if (n.isNotBlank() && !tags.contains(n)) tags.add(n)
            }
        }
        val rating = if (o.isNull("rating")) null else o.optDouble("rating", 0.0).toFloat().takeIf { it > 0f && it.isFinite() }
        val year = if (o.isNull("release_year")) null else o.optInt("release_year", 0).takeIf { it > 0 }
        val author = o.optString("author", "").trim()
        return OnlineManga(
            id = slug,
            title = o.optString("title", "").ifBlank { "Untitled" },
            coverUrl = o.optString("cover", "").ifBlank { o.optString("cover_url", "") }.ifBlank { null },
            description = stripHtml(o.optString("description", "")),
            status = o.optString("status", "").lowercase(Locale.US),
            year = year,
            authors = if (author.isNotBlank()) listOf(author) else emptyList(),
            tags = tags,
            rating = rating,
            follows = if (o.isNull("bookmark_count")) null else o.optInt("bookmark_count"),
            sourceId = SRC_ASURA,
            sourceName = sourceName(SRC_ASURA),
        )
    }

    fun parseAsuraList(json: String): List<OnlineManga> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<OnlineManga>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            parseAsuraItem(o)?.let { out.add(it) }
        }
        return out
    }

    fun parseAsuraDetail(json: String): OnlineManga? {
        val root = JSONObject(json)
        val series = root.optJSONObject("series") ?: return null
        return parseAsuraItem(series)
    }

    fun parseAsuraChapters(json: String, slug: String): List<OnlineChapter> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<OnlineChapter>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("is_premium", false) || o.optBoolean("is_locked", false)) continue
            val number = o.optString("number", "").ifBlank {
                if (o.isNull("number")) "" else formatNumber(o.optDouble("number", Double.NaN))
            }
            if (number.isBlank()) continue
            val title = o.optString("title", "")
            val pages = o.optInt("page_count", 0)
            val chapter = OnlineChapter(
                id = "$slug|$number",
                number = number,
                title = title,
                lang = "en",
                pages = pages,
                group = "Asura Scans",
                sourceId = SRC_ASURA,
            )
            if (out.none { it.number == chapter.number }) out.add(chapter)
        }
        return out.sortedWith(compareBy({ it.order }, { it.number }))
    }

    fun parseAsuraPages(json: String): List<String> {
        val root = JSONObject(json)
        val data = root.optJSONObject("data") ?: return emptyList()
        val chapter = data.optJSONObject("chapter") ?: return emptyList()
        val arr = chapter.optJSONArray("pages") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "").ifBlank { o.optString("img", "") }
            if (url.isNotBlank()) out.add(url)
        }
        return out
    }
}
