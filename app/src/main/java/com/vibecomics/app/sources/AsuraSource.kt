package com.vibecomics.app.sources

import com.vibecomics.app.core.Chapter
import com.vibecomics.app.core.MangaDetail
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.SearchResult
import com.vibecomics.app.net.Net
import java.net.URLEncoder

/**
 * Asura Scans — HTML scraper (Madara WordPress theme) with mirror failover.
 * Sites change markup often, so every parse step has several fallbacks.
 */
class AsuraSource : OnlineSource {
    override val id = "asura"
    override val name = "Asura Scans"
    override val adultOnly = false

    private val primary = "https://asuracomic.net"

    /** Alternate routes — used when the primary is blocked/filtered. */
    private fun mirrors(): List<String> =
        if (Prefs.antiFilter) listOf(primary, "https://www.asuracomic.net", "http://asuracomic.net")
        else listOf(primary)

    private fun headers() = mapOf(
        "Accept" to "text/html,application/xhtml+xml",
        "Referer" to "$primary/"
    )

    private fun String.html(): String = this
        .replace("&amp;", "&").replace("&nbsp;", " ")
        .replace("&#8217;", "'").replace("&quot;", "\"")
        .replace("&#8230;", "…").replace("&lt;", "<").replace("&gt;", ">")

    override suspend fun search(query: String, page: Int, adult: Boolean): List<SearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        val paths = mirrors().map { "$it/?s=$q&post_type=webtoon" }
        val (base, html) = Net.getStringMirrors(paths, headers())
        val out = LinkedHashSet<SearchResult>()

        // Madara results: <a href=".../manga/xxx/">Title</a> inside result blocks
        val linkRe = Regex("<a[^>]+href=\"(https?://[^\"]+/(?:manga|comic|series)/[^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        for (m in linkRe.findAll(html)) {
            val href = m.groupValues[1]
            val title = stripTags(m.groupValues[2]).html().trim()
            if (title.length < 2 || title.equals("here", true)) continue
            out.add(SearchResult(id = href, source = id, title = title, cover = findCoverNear(html, href)))
        }
        if (out.isEmpty()) {
            // fallback: any anchor whose href contains the site's manga path segment
            val loose = Regex("href=\"([^\"]*(?:/manga/|/comic/)[^\"]+)\"")
            val seen = HashSet<String>()
            for (m in loose.findAll(html)) {
                val href = m.groupValues[1]
                if (href in seen) continue
                seen.add(href)
                if (href.contains("?s=") || href.contains("wp-")) continue
                out.add(
                    SearchResult(
                        id = absolutize(base, href),
                        source = id,
                        title = href.substringAfterLast('/').replace('-', ' ').trim(),
                        cover = ""
                    )
                )
            }
        }
        return out.filter { !it.title.contains("chapter", true) || it.title.length > 30 }.take(24)
    }

    private fun findCoverNear(html: String, href: String): String {
        val idx = html.indexOf(href)
        if (idx < 0) return ""
        val window = html.substring(idx, minOf(html.length, idx + 1200))
        val img = Regex("<img[^>]+(?:data-src|src)=\"([^\"]+)\"").find(window) ?: return imgFallback(html)
        return absolutize("", img.groupValues[1])
    }

    private fun imgFallback(html: String): String {
        val og = Regex("<meta[^>]+property=\"og:image\"[^>]+content=\"([^\"]+)\"").find(html)
            ?: Regex("<meta[^>]+content=\"([^\"]+)\"[^>]+property=\"og:image\"").find(html)
        return og?.groupValues?.get(1) ?: ""
    }

    private fun stripTags(s: String): String =
        s.replace(Regex("<[^>]+>"), "").trim()

    private fun absolutize(base: String, href: String): String = when {
        href.startsWith("http") -> href
        href.startsWith("//") -> "https:$href"
        href.startsWith("/") -> primary + href
        else -> "$base/$href"
    }

    override suspend fun detail(url: String): MangaDetail {
        val (base, html) = Net.getStringMirrors(listOf(url), headers())

        val title = meta(html, "og:title")
            ?: Regex("<h1[^>]*class=\"[^\"]*(?:entry-title|post-title|name)[^\"]*\"[^>]*>(.*?)</h1>", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1)?.let { stripTags(it).html() }
            ?: url.substringAfterLast('/').replace('-', ' ')

        val cover = meta(html, "og:image") ?: imgFallback(html)
        val desc = meta(html, "og:description")
            ?: Regex("<div class=\"summary\"[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1)?.let { stripTags(it).html() }
            ?: ""

        // chapters (Madara markup has several variants)
        val chapters = LinkedHashMap<String, Chapter>()
        val chapterRe = Regex("<li[^>]*class=\"[^\"]*(?:wp-manga-chapter|chapter-item|a3l-item)[^\"]*\"[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        for (m in chapterRe.findAll(html)) {
            val href = absolutize(base, m.groupValues[1])
            val label = stripTags(m.groupValues[2]).html().trim()
            chapters[href] = Chapter(id = href, mangaId = url, title = label, number = extractNumber(label))
        }
        if (chapters.isEmpty()) {
            val loose = Regex("<a[^>]+href=\"([^\"]*/chapter/[^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
            for (m in loose.findAll(html)) {
                val href = absolutize(base, m.groupValues[1])
                val label = stripTags(m.groupValues[2]).html().trim()
                if (label.isBlank()) continue
                chapters[href] = Chapter(id = href, mangaId = url, title = label, number = extractNumber(label))
            }
        }

        return MangaDetail(
            id = url,
            source = id,
            title = title.html(),
            cover = cover,
            description = desc,
            authors = "",
            status = "",
            tags = emptyList(),
            adult = false,
            chapters = chapters.values.toList().asReversed() // site lists newest first
        )
    }

    private fun meta(html: String, property: String): String? {
        val r1 = Regex("<meta[^>]+property=\"$property\"[^>]+content=\"([^\"]+)\"")
        val r2 = Regex("<meta[^>]+content=\"([^\"]+)\"[^>]+property=\"$property\"")
        return r1.find(html)?.groupValues?.get(1) ?: r2.find(html)?.groupValues?.get(1)
    }

    private fun extractNumber(label: String): String {
        val m = Regex("(\\d+(?:\\.\\d+)?)").find(label) ?: return label
        return m.groupValues[1]
    }

    override suspend fun pages(chapterUrl: String): List<String> {
        val (base, html) = Net.getStringMirrors(listOf(chapterUrl), headers())
        val start = html.indexOf("reading-content")
            .let { if (it >= 0) it else html.indexOf("chapter-pages") }
            .let { if (it >= 0) it else 0 }
        val window = html.substring(start, minOf(html.length, start + 120_000))
        val imgRe = Regex("<img[^>]+(?:data-src|src|data-lazy-src)=\"([^\"]+)\"")
        val out = LinkedHashSet<String>()
        for (m in imgRe.findAll(window)) {
            var u = m.groupValues[1].html().trim()
            if (u.startsWith("//")) u = "https:$u"
            if (!u.startsWith("http")) u = absolutize(base, u)
            if (u.startsWith("data:")) continue
            if (u.contains("adsbygoogle") || u.contains("banner") || u.endsWith(".gif?width=1")) continue
            // skip logos / site chrome
            if (u.contains("logo") || u.contains("avatar")) continue
            out.add(u)
        }
        if (out.isEmpty()) error("no page images found at $chapterUrl")
        return out.toList()
    }
}
