package com.vibecomics.app

import com.vibecomics.app.data.EnhanceLogic
import com.vibecomics.app.data.Net
import com.vibecomics.app.data.OnlineApi
import com.vibecomics.app.data.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V15LogicTest {

    @Test
    fun parsesComickSearchList() {
        val json = """
            [{"id":27095,"hid":"71gMd0vF","slug":"00-solo-leveling","title":"Solo Leveling","rating":"9.2",
              "desc":"A weak hunter rises.","status":2,"year":2018,"country":"kr","media_type":"manga",
              "user_follow_count":195750,"genres":[5,7],
              "md_covers":[{"w":800,"h":1080,"b2key":"0GRgd.jpg"}]}]
        """.trimIndent()
        val list = OnlineApi.parseComickList(json)
        assertEquals(1, list.size)
        val m = list[0]
        assertEquals("00-solo-leveling", m.id)
        assertEquals("Solo Leveling", m.title)
        assertEquals("https://meo.comick.pictures/0GRgd.jpg", m.coverUrl)
        assertEquals("completed", m.status)
        assertEquals(2018, m.year)
        assertEquals(9.2f, m.rating ?: 0f, 0.01f)
        assertEquals(195750, m.follows)
        assertEquals(OnlineApi.SRC_COMICK, m.sourceId)
        assertTrue(m.tags.contains("Manhwa"))
    }

    @Test
    fun parsesComickChaptersAndPages() {
        val chaptersJson = """
            {"chapters":[
              {"hid":"c2","chap":"2","title":"Two","lang":"en","group_name":"Team","pages":0},
              {"hid":"c1","chap":"1.5","title":"","lang":"en","group_name":"Team"}
            ],"total":2}
        """.trimIndent()
        val chapters = OnlineApi.parseComickChapters(chaptersJson)
        assertEquals(2, chapters.size)
        assertEquals("1.5", chapters[0].number)
        assertEquals("2", chapters[1].number)
        assertEquals("Team", chapters[0].group)
        assertEquals(OnlineApi.SRC_COMICK, chapters[0].sourceId)

        val pagesJson = """{"chapter":{"md_images":[{"b2key":"aa.jpg"},{"b2key":"bb.jpg"}]}}"""
        assertEquals(
            listOf("https://meo.comick.pictures/aa.jpg", "https://meo.comick.pictures/bb.jpg"),
            OnlineApi.parseComickPages(pagesJson),
        )
        val arrayJson = """[{"b2key":"cc.jpg"},{"url":"https://cdn.example/dd.jpg"}]"""
        assertEquals(
            listOf("https://meo.comick.pictures/cc.jpg", "https://cdn.example/dd.jpg"),
            OnlineApi.parseComickPages(arrayJson),
        )
    }

    @Test
    fun parsesAsuraListChaptersAndPages() {
        val listJson = """
            {"data":[{"id":6182,"slug":"omniscient-first-person-s-viewpoint","title":"Omniscient",
              "description":"<p>Hello <strong>world</strong></p>","cover":"https://cdn.asurascans.com/x.webp",
              "status":"ongoing","type":"manhwa","author":"Gosok Doru","release_year":2026,
              "bookmark_count":5148,"rating":7,
              "genres":[{"id":1,"name":"Action","slug":"action"}]}],"meta":{"total":434,"has_more":true}}
        """.trimIndent()
        val list = OnlineApi.parseAsuraList(listJson)
        assertEquals(1, list.size)
        val m = list[0]
        assertEquals("omniscient-first-person-s-viewpoint", m.id)
        assertEquals("Hello world", m.description)
        assertEquals("https://cdn.asurascans.com/x.webp", m.coverUrl)
        assertEquals("ongoing", m.status)
        assertEquals(2026, m.year)
        assertEquals(listOf("Gosok Doru"), m.authors)
        assertEquals(listOf("Action"), m.tags)
        assertEquals(OnlineApi.SRC_ASURA, m.sourceId)

        val chaptersJson = """
            {"data":[
              {"id":1,"number":20,"page_count":20,"is_premium":false},
              {"id":2,"number":19,"page_count":17,"is_premium":false},
              {"id":3,"number":21,"page_count":12,"is_premium":true},
              {"id":4,"number":1.5,"page_count":9,"is_locked":false}
            ]}
        """.trimIndent()
        val chapters = OnlineApi.parseAsuraChapters(chaptersJson, "omniscient-first-person-s-viewpoint")
        assertEquals(3, chapters.size)
        assertEquals("1.5", chapters[0].number)
        assertEquals("19", chapters[1].number)
        assertEquals("20", chapters[2].number)
        assertEquals("omniscient-first-person-s-viewpoint|19", chapters[1].id)
        assertEquals(17, chapters[1].pages)

        val pagesJson = """
            {"data":{"is_locked":false,"chapter":{"pages":[
              {"url":"https://cdn.asurascans.com/a.webp","width":900,"height":13000},
              {"url":"https://cdn.asurascans.com/b.webp","width":900,"height":1200}
            ]}}}
        """.trimIndent()
        assertEquals(
            listOf("https://cdn.asurascans.com/a.webp", "https://cdn.asurascans.com/b.webp"),
            OnlineApi.parseAsuraPages(pagesJson),
        )
    }

    @Test
    fun interleavesSourcesRoundRobin() {
        fun m(src: String, id: String) = com.vibecomics.app.data.OnlineManga(
            id = id, title = id, coverUrl = null, sourceId = src,
        )
        val a = listOf(m("mangadex", "a1"), m("mangadex", "a2"))
        val b = listOf(m("comick", "b1"), m("comick", "b2"))
        val c = listOf(m("asura", "c1"))
        val merged = OnlineApi.interleave(listOf(a, b, c), 24)
        assertEquals(listOf("a1", "b1", "c1", "a2", "b2"), merged.map { it.id })
    }

    @Test
    fun detectsLanguagesAndChecksScripts() {
        assertEquals("ja", Translator.detectLanguage("こんにちは世界"))
        assertEquals("ko", Translator.detectLanguage("안녕하세요"))
        assertEquals("zh-CN", Translator.detectLanguage("你好世界"))
        assertEquals("en", Translator.detectLanguage("Hello world"))
        assertTrue(Translator.scriptOk("سلام دنیا", "fa"))
        assertFalse(Translator.scriptOk("Hello world", "fa"))
        assertTrue(Translator.scriptOk("Hello", "en"))
    }

    @Test
    fun cleansOcrTextForRealSentences() {
        // Japanese wrapped lines join without spaces.
        assertEquals("今日はとてもいい天気ですね", Translator.cleanText("今日はとても\nいい天気ですね", "ja"))
        // English wrapped lines keep one space and fix hyphenation.
        assertEquals("This is an example sentence.", Translator.cleanText("This is an exam-\nple   sentence.", "en"))
        // Korean keeps spaces between lines.
        assertEquals("안녕 하세요", Translator.cleanText("안녕\n하세요", "ko"))
        // Duplicate consecutive lines are removed.
        assertEquals("Hello there", Translator.cleanText("Hello there\nHello there", "en"))
        assertEquals("", Translator.cleanText("   \n  ", "en"))
    }

    @Test
    fun parsesTranslationProviders() {
        val google = """[[["سلام دنیا","hello world",null,null,3]],null,"en"]"""
        assertEquals("سلام دنیا", Translator.parseResponse(google))
        val mm = """{"responseData":{"translatedText":"سلام"}}"""
        assertEquals("سلام", Translator.parseMyMemory(mm))
        val warn = """{"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS"}}"""
        assertEquals(null, Translator.parseMyMemory(warn))
        val lingva = """{"translation":"درود"}"""
        assertEquals("درود", Translator.parseLingva(lingva))
    }

    @Test
    fun chunksLongTextOnBoundaries() {
        val text = "First sentence. Second sentence! Third sentence? Fourth sentence."
        val parts = Translator.chunk(text, 40)
        assertTrue(parts.size >= 2)
        assertTrue(parts.all { it.length <= 40 })
        assertEquals(text, parts.joinToString(" "))
    }

    @Test
    fun autoLevelsStretchesFadedImageAndKeepsFlat() {
        val w = 16
        val h = 8
        val flat = IntArray(w * h) { (0xFF shl 24) or (120 shl 16) or (120 shl 8) or 120 }
        assertTrue(EnhanceLogic.autoLevels(flat, w, h).contentEquals(flat))

        // Faded gradient living between 90 and 170 becomes wider and stays in range.
        val faded = IntArray(w * h) { i ->
            val v = 90 + (i % w) * 5
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val out = EnhanceLogic.autoLevels(faded, w, h)
        val beforeRange = (0 until w).map { (faded[it] and 0xFF) }.let { it.max() - it.min() }
        val afterRange = (0 until w).map { (out[it] and 0xFF) }.let { it.max() - it.min() }
        assertTrue("range should widen", afterRange > beforeRange)
        assertTrue(out.all { ((it shr 16) and 0xFF) in 0..255 })
    }

    @Test
    fun fastBoxBlurAndDetailBoostAreSafe() {
        val w = 12
        val h = 12
        val flat = IntArray(w * h) { (0xFF shl 24) or (100 shl 16) or (100 shl 8) or 100 }
        val blur = EnhanceLogic.boxBlurLuma(flat, w, h, 2)
        assertTrue(blur.all { kotlin.math.abs(it - 100f) < 0.01f })
        assertTrue(EnhanceLogic.detailBoost(flat, w, h, 0.8f).contentEquals(flat))

        val noisy = IntArray(w * h) { i ->
            val x = i % w
            val v = if (x % 2 == 0) 40 else 220
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val boosted = EnhanceLogic.detailBoost(noisy, w, h, 1f)
        assertTrue(boosted.all { ((it shr 16) and 0xFF) in 0..255 })
    }

    @Test
    fun parsesNhentaiListDetailAndPages() {
        val listJson = """
            {"result":[{"id":707878,"media_id":"4421911","english_title":"Sample Manhwa",
              "japanese_title":null,"thumbnail":"galleries/4421911/thumb.webp","num_pages":33,
              "num_favorites":12,"tag_ids":[171254]}],"num_pages":1,"per_page":25,"total":1}
        """.trimIndent()
        val list = OnlineApi.parseNhentaiList(listJson)
        assertEquals(1, list.size)
        val m = list[0]
        assertEquals("707878", m.id)
        assertEquals("Sample Manhwa", m.title)
        assertEquals("https://t.nhentai.net/galleries/4421911/thumb.webp", m.coverUrl)
        assertEquals(OnlineApi.SRC_NHENTAI, m.sourceId)
        assertEquals(12, m.follows)

        val detailJson = """
            {"id":707878,"media_id":"4421911","title":{"english":"Sample Manhwa","pretty":"S"},
             "num_pages":2,"num_favorites":20,"tags":[
               {"type":"tag","name":"big breasts"},{"type":"language","name":"english"},
               {"type":"artist","name":"Some Artist"}],
             "pages":[{"number":1,"path":"galleries/4421911/1.webp"},
                       {"number":2,"path":"galleries/4421911/2.png"}]}
        """.trimIndent()
        val detail = OnlineApi.parseNhentaiDetail(detailJson, m)
        assertEquals(20, detail.follows)
        assertTrue(detail.tags.contains("big breasts"))
        assertFalse(detail.tags.contains("english"))
        assertEquals(listOf("Some Artist"), detail.authors)
        assertEquals(
            listOf(
                "https://i.nhentai.net/galleries/4421911/1.webp",
                "https://i.nhentai.net/galleries/4421911/2.png",
            ),
            OnlineApi.parseNhentaiPages(detailJson),
        )
    }

    @Test
    fun parsesClients5GoogleReply() {
        assertEquals("سلام", Translator.parseClients5("[\"سلام\"]"))
        assertEquals("سلام", Translator.parseClients5("[[\"سلام\",\"hello\"]]"))
        assertEquals(null, Translator.parseClients5("not json"))
    }

    @Test
    fun detectsCloudflareChallengePages() {
        val html = "<!DOCTYPE html><html><head><title>Just a moment...</title></head></html>".toByteArray()
        assertTrue(Net.looksLikeBlockPage(html))
        val json = "{\"result\":\"ok\"}".toByteArray()
        assertFalse(Net.looksLikeBlockPage(json))
        assertNotNull(Net.encode("a b"))
    }
}
