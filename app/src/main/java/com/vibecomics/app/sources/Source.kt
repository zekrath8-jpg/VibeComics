package com.vibecomics.app.sources

import com.vibecomics.app.core.MangaDetail
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.SearchResult

/** An online manga/comic provider. */
interface OnlineSource {
    val id: String
    val name: String
    /** Source that only serves 18+ content (e.g. NHentai). */
    val adultOnly: Boolean

    suspend fun search(query: String, page: Int, adult: Boolean): List<SearchResult>
    suspend fun detail(id: String): MangaDetail
    /** Ordered image URLs of a chapter. */
    suspend fun pages(chapterId: String): List<String>
}

object Sources {
    private val all: List<OnlineSource> by lazy {
        listOf(MangaDexSource(), ComickSource(), AsuraSource(), NhentaiSource())
    }

    fun byId(id: String): OnlineSource? = all.firstOrNull { it.id == id }

    /**
     * Sources participating in a search:
     *  - per-source switches from settings
     *  - 18+ sources only after age confirmation
     *  - "all 18+" mode ignores per-source switches
     */
    fun active(): List<OnlineSource> {
        if (!Prefs.adultEnabled) {
            return all.filter { !it.adultOnly && enabledSwitch(it) }
        }
        if (Prefs.adultAll) return all.filter { !it.adultOnly || Prefs.sourceNhentai }
        return all.filter { enabledSwitch(it) }
    }

    private fun enabledSwitch(s: OnlineSource): Boolean = when (s.id) {
        "mangadex" -> Prefs.sourceMangaDex
        "comick" -> Prefs.sourceComick
        "asura" -> Prefs.sourceAsura
        "nhentai" -> Prefs.sourceNhentai && Prefs.adultEnabled
        else -> true
    }

    /** Content ratings requested from MangaDex-like APIs. */
    fun mangaDexRatings(): List<String> =
        if (Prefs.adultEnabled) listOf("safe", "suggestive", "explicit", "pornographic")
        else listOf("safe", "suggestive")

    fun allNames(): List<Pair<String, String>> = all.map { it.id to it.name }
}
