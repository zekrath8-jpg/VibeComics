package com.vibecomics.app.core

import org.json.JSONObject

/** A library entry: a pinned SAF tree root, or a comic (folder/file) item. */
data class Entry(
    val id: String,
    val kind: String,          // "tree" | "comic"
    val uri: String,
    val title: String,
    val added: Long,
    val lastPage: Int,
    val pageCount: Int,
    val parent: String,        // tree id for comics, "" for trees
    val pinned: Boolean
) {
    val isTree get() = kind == "tree"
    val isComic get() = kind == "comic"
    val progress get() = if (pageCount > 0) lastPage.toFloat() / pageCount else 0f
}

/** A chapter of an online title. */
data class Chapter(
    val id: String,
    val mangaId: String,
    val title: String,
    val number: String,
    val volume: String = "",
    val lang: String = "",
    val published: String = "",
    val adult: Boolean = false
)

/** Online title metadata. */
data class MangaDetail(
    val id: String,
    val source: String,
    val title: String,
    val cover: String,
    val description: String = "",
    val authors: String = "",
    val status: String = "",
    val tags: List<String> = emptyList(),
    val adult: Boolean = false,
    val chapters: List<Chapter> = emptyList()
)

/** Search hit from an online source. */
data class SearchResult(
    val id: String,
    val source: String,
    val title: String,
    val cover: String,
    val subtitle: String = "",
    val adult: Boolean = false
)

/** A detected text block from OCR, coordinates in bitmap space. */
data class OcrBlock(
    val text: String,
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val lang: String = ""
) {
    val width get() = right - left
    val height get() = bottom - top
}

/** A translated bubble shown over the page. */
data class Bubble(
    val block: OcrBlock,
    val translated: String
)

data class Bookmark(
    val id: Long, val key: String, val page: Int, val label: String, val created: Long
)

data class StatsDay(val date: String, val pages: Int, val seconds: Int)

/** Reference that tells the reader what to open. */
sealed class ReaderTarget {
    data class Local(val entryId: String, val startPage: Int) : ReaderTarget()
    data class Online(
        val source: String,
        val mangaId: String,
        val chapterId: String,
        val mangaTitle: String,
        val chapterTitle: String,
        val adult: Boolean,
        val startPage: Int
    ) : ReaderTarget()

    fun progressKey(): String = when (this) {
        is Local -> "local:$entryId"
        is Online -> "online:$source:$mangaId:$chapterId"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        when (this@ReaderTarget) {
            is Local -> {
                put("t", "local"); put("entry", entryId); put("page", startPage)
            }
            is Online -> {
                put("t", "online"); put("source", source); put("manga", mangaId)
                put("chapter", chapterId); put("mangaTitle", mangaTitle)
                put("chapterTitle", chapterTitle); put("adult", adult); put("page", startPage)
            }
        }
    }

    companion object {
        fun fromJson(o: JSONObject): ReaderTarget = when (o.optString("t")) {
            "online" -> Online(
                o.getString("source"), o.getString("manga"), o.getString("chapter"),
                o.optString("mangaTitle"), o.optString("chapterTitle"),
                o.optBoolean("adult"), o.optInt("page")
            )
            else -> Local(o.getString("entry"), o.optInt("page"))
        }
    }
}
