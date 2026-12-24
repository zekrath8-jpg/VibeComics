package com.vibecomics.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** One saved online reading position ("continue reading" row in Explore). */
data class OnlineRecent(
    val sourceId: String,
    val mangaId: String,
    val title: String,
    val coverUrl: String?,
    val chapterId: String,
    val chapterLabel: String,
    val chapterNumber: String = "",
    val chapterPages: Int = 0,
    val updatedAt: Long = 0L,
) {
    fun toManga(): OnlineManga = OnlineManga(
        id = mangaId,
        title = title,
        coverUrl = coverUrl,
        sourceId = sourceId,
        sourceName = OnlineApi.sourceName(sourceId),
    )

    fun toChapter(): OnlineChapter = OnlineChapter(
        id = chapterId,
        number = chapterNumber,
        title = "",
        lang = "en",
        pages = chapterPages,
        sourceId = sourceId,
    )

    fun toJson(): JSONObject = JSONObject()
        .put("sourceId", sourceId)
        .put("mangaId", mangaId)
        .put("title", title)
        .put("coverUrl", coverUrl ?: "")
        .put("chapterId", chapterId)
        .put("chapterLabel", chapterLabel)
        .put("chapterNumber", chapterNumber)
        .put("chapterPages", chapterPages)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(o: JSONObject): OnlineRecent = OnlineRecent(
            sourceId = o.optString("sourceId", OnlineApi.SRC_MANGADEX),
            mangaId = o.optString("mangaId"),
            title = o.optString("title"),
            coverUrl = o.optString("coverUrl", "").ifBlank { null },
            chapterId = o.optString("chapterId"),
            chapterLabel = o.optString("chapterLabel"),
            chapterNumber = o.optString("chapterNumber", ""),
            chapterPages = o.optInt("chapterPages", 0),
            updatedAt = o.optLong("updatedAt", 0L),
        )
    }
}

/** Serialises a full series so favourites and history keep their details for recommendations. */
private fun mangaToJson(m: OnlineManga): JSONObject = JSONObject()
    .put("id", m.id)
    .put("title", m.title)
    .put("coverUrl", m.coverUrl ?: "")
    .put("description", m.description.take(1600))
    .put("status", m.status)
    .put("year", m.year ?: JSONObject.NULL)
    .put("rating", m.rating?.toDouble() ?: JSONObject.NULL)
    .put("follows", m.follows ?: JSONObject.NULL)
    .put("sourceId", m.sourceId)
    .put("authors", JSONArray().also { arr -> m.authors.take(8).forEach { arr.put(it) } })
    .put("tags", JSONArray().also { arr -> m.tags.take(18).forEach { arr.put(it) } })

private fun mangaFromJson(o: JSONObject): OnlineManga? {
    val id = o.optString("id")
    if (id.isBlank()) return null
    val tags = ArrayList<String>()
    o.optJSONArray("tags")?.let { arr ->
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { tags.add(it) }
    }
    val authors = ArrayList<String>()
    o.optJSONArray("authors")?.let { arr ->
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { authors.add(it) }
    }
    val sourceId = o.optString("sourceId", OnlineApi.SRC_MANGADEX)
    return OnlineManga(
        id = id,
        title = o.optString("title"),
        coverUrl = o.optString("coverUrl", "").ifBlank { null },
        description = o.optString("description", ""),
        status = o.optString("status", ""),
        year = if (o.isNull("year")) null else o.optInt("year"),
        authors = authors,
        tags = tags,
        rating = if (o.isNull("rating")) null else o.optDouble("rating").toFloat(),
        follows = if (o.isNull("follows")) null else o.optInt("follows"),
        sourceId = sourceId,
        sourceName = OnlineApi.sourceName(sourceId),
    )
}

/**
 * Persisted online state: reading history ("continue reading"), saved series, search history
 * and recently viewed series. Everything survives app restarts.
 */
class OnlineStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("vibe_online", Context.MODE_PRIVATE)

    var recents by mutableStateOf(loadRecents())
        private set
    var favorites by mutableStateOf(loadFavorites())
        private set
    var searchHistory by mutableStateOf(loadSearches())
        private set
    var viewed by mutableStateOf(loadViewed())
        private set

    private fun loadRecents(): List<OnlineRecent> {
        val raw = sp.getString("recents", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<OnlineRecent>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val r = OnlineRecent.fromJson(o)
                if (r.mangaId.isNotBlank() && r.chapterId.isNotBlank()) out.add(r)
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun loadFavorites(): List<OnlineManga> = loadMangaList("favorites")

    private fun loadViewed(): List<OnlineManga> = loadMangaList("viewed")

    private fun loadMangaList(key: String): List<OnlineManga> {
        val raw = sp.getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<OnlineManga>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                mangaFromJson(o)?.let { out.add(it) }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun loadSearches(): List<String> {
        val raw = sp.getString("searches", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val q = arr.optString(i).trim()
                if (q.isNotEmpty()) out.add(q)
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun putMangaList(obj: JSONObject, key: String, list: List<OnlineManga>) {
        obj.put(
            key,
            JSONArray().also { arr ->
                list.forEach { arr.put(mangaToJson(it)) }
            }
        )
    }

    private fun persist() {
        val r = JSONArray()
        recents.take(24).forEach { r.put(it.toJson()) }
        val s = JSONArray()
        searchHistory.take(20).forEach { s.put(it) }
        val root = JSONObject()
            .put("recents", r)
            .put("searches", s)
        putMangaList(root, "favorites", favorites.take(120))
        putMangaList(root, "viewed", viewed.take(60))
        sp.edit()
            .putString("favorites", root.getJSONArray("favorites").toString())
            .putString("viewed", root.getJSONArray("viewed").toString())
            .putString("recents", r.toString())
            .putString("searches", s.toString())
            .apply()
    }

    /** Saves the current chapter as "last read" for a series. */
    fun saveProgress(manga: OnlineManga, chapter: OnlineChapter) {
        val entry = OnlineRecent(
            sourceId = manga.sourceId,
            mangaId = manga.id,
            title = manga.title,
            coverUrl = manga.coverUrl,
            chapterId = chapter.id,
            chapterLabel = chapter.label,
            chapterNumber = chapter.number,
            chapterPages = chapter.pages,
            updatedAt = System.currentTimeMillis(),
        )
        recents = listOf(entry) + recents.filterNot { it.sourceId == manga.sourceId && it.mangaId == manga.id }
        persist()
    }

    fun recentFor(sourceId: String, mangaId: String): OnlineRecent? =
        recents.firstOrNull { it.sourceId == sourceId && it.mangaId == mangaId }

    fun isFavorite(manga: OnlineManga): Boolean =
        favorites.any { it.sourceId == manga.sourceId && it.id == manga.id }

    /** Adds or removes a series from saved. Returns true when it is saved now. */
    fun toggleFavorite(manga: OnlineManga): Boolean {
        val exists = isFavorite(manga)
        favorites = if (exists) {
            favorites.filterNot { it.sourceId == manga.sourceId && it.id == manga.id }
        } else {
            listOf(manga.copy(description = manga.description.take(1600), tags = manga.tags.take(18))) + favorites
        }
        persist()
        return !exists
    }

    fun removeFavorite(sourceId: String, mangaId: String) {
        val before = favorites.size
        favorites = favorites.filterNot { it.sourceId == sourceId && it.id == mangaId }
        if (favorites.size != before) persist()
    }

    fun removeRecent(sourceId: String, mangaId: String) {
        val before = recents.size
        recents = recents.filterNot { it.sourceId == sourceId && it.mangaId == mangaId }
        if (recents.size != before) persist()
    }

    fun clearRecents() {
        recents = emptyList()
        persist()
    }

    // ---- Search history / recently viewed ----

    fun addSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        searchHistory = listOf(q) + searchHistory.filterNot { it.equals(q, ignoreCase = true) }
        if (searchHistory.size > 20) searchHistory = searchHistory.take(20)
        persist()
    }

    fun removeSearch(query: String) {
        val before = searchHistory.size
        searchHistory = searchHistory.filterNot { it == query }
        if (searchHistory.size != before) persist()
    }

    fun clearSearchHistory() {
        searchHistory = emptyList()
        persist()
    }

    fun recordViewed(manga: OnlineManga) {
        viewed = listOf(manga) + viewed.filterNot { it.sourceId == manga.sourceId && it.id == manga.id }
        if (viewed.size > 60) viewed = viewed.take(60)
        persist()
    }

    fun removeViewed(sourceId: String, mangaId: String) {
        val before = viewed.size
        viewed = viewed.filterNot { it.sourceId == sourceId && it.id == mangaId }
        if (viewed.size != before) persist()
    }

    fun clearViewed() {
        viewed = emptyList()
        persist()
    }

    fun clearAll() {
        recents = emptyList()
        favorites = emptyList()
        viewed = emptyList()
        searchHistory = emptyList()
        persist()
    }

    /** Most frequent genres across saved series, used for smart recommendations. */
    fun favoriteGenres(): List<String> =
        favorites.flatMap { it.tags }
            .filter { it.isNotBlank() }
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(6)
}
