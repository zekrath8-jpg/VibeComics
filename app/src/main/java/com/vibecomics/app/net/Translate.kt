package com.vibecomics.app.net

import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.logd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URLEncoder

/**
 * Translation with multiple alternative routes (anti-filter failover):
 * each provider is tried in the configured order until one answers;
 * results are cached in the local DB.
 */
object Translate {

    interface Provider {
        val id: String
        val name: String
        suspend fun translate(text: String, from: String, to: String): String
    }

    /** Google public gtx endpoint (fast, reliable). */
    object Gtx : Provider {
        override val id = "gtx"
        override val name = "Google (gtx)"
        override suspend fun translate(text: String, from: String, to: String): String {
            val sl = if (from.isBlank()) "auto" else from
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$to&dt=t&q=" +
                URLEncoder.encode(text, "UTF-8")
            val body = Net.getString(url, noCache = true)
            val arr = JSONArray(body)
            val sb = StringBuilder()
            val segs = arr.getJSONArray(0)
            for (i in 0 until segs.length()) {
                val s = segs.getJSONArray(i)
                if (s.length() > 0 && !s.isNull(0)) sb.append(s.getString(0))
            }
            if (sb.isBlank()) error("empty gtx result")
            return sb.toString()
        }
    }

    /** Google translate web endpoint (different host, same idea). */
    object GoogleWeb : Provider {
        override val id = "google"
        override val name = "Google Web"
        override suspend fun translate(text: String, from: String, to: String): String {
            val sl = if (from.isBlank()) "auto" else from
            val url = "https://translate.google.com/translate_a/single?client=gtx&sl=$sl&tl=$to&dt=t&q=" +
                URLEncoder.encode(text, "UTF-8")
            val body = Net.getString(url, noCache = true)
            val arr = JSONArray(body)
            val segs = arr.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until segs.length()) {
                val s = segs.getJSONArray(i)
                if (s.length() > 0 && !s.isNull(0)) sb.append(s.getString(0))
            }
            if (sb.isBlank()) error("empty google result")
            return sb.toString()
        }
    }

    /** MyMemory — free public API (fallback route). */
    object MyMemory : Provider {
        override val id = "mymemory"
        override val name = "MyMemory"
        override suspend fun translate(text: String, from: String, to: String): String {
            val src = if (from.isBlank()) "auto" else from
            val url = "https://api.mymemory.translated.net/get?q=" +
                URLEncoder.encode(text.take(480), "UTF-8") +
                "&langpair=$src|$to"
            val obj = Net.getJson(url, noCache = true)
            val res = obj.optJSONObject("responseData")?.optString("translatedText")
                ?: obj.optString("responseData")
            if (res.isNullOrBlank() || res == "INVALID") error("mymemory empty")
            return res
        }
    }

    /** Lingva instances — open-source Google frontend, several mirrors. */
    object Lingva : Provider {
        override val id = "lingva"
        override val name = "Lingva ( mirrors )"
        private val instances = listOf(
            "https://lingva.ml",
            "https://lingva.pussthecat.org",
            "https://lingva.esmailelbob.xyz",
            "https://translate.plausibility.nl"
        )
        override suspend fun translate(text: String, from: String, to: String): String {
            val sl = if (from.isBlank()) "auto" else from
            val q = URLEncoder.encode(text.take(1000), "UTF-8")
            val paths = instances.map { "$it/api/v1/$sl/$to/$q" }
            val (url, body) = Net.getStringMirrors(paths)
            val obj = org.json.JSONObject(body)
            val translation = obj.optString("translation")
            if (translation.isBlank()) error("empty lingva from $url")
            return translation
        }
    }

    val all: List<Provider> = listOf(Gtx, GoogleWeb, Lingva, MyMemory)

    fun byId(id: String): Provider? = all.firstOrNull { it.id == id }

    fun routeOrder(): List<Provider> {
        val configured = Prefs.translateRoutes.split(',').mapNotNull { byId(it.trim()) }
        return (configured + all).distinctBy { it.id }
    }

    /** Target languages with Persian labels. */
    val languages: List<Pair<String, String>> = listOf(
        "fa" to "فارسی",
        "en" to "English",
        "ja" to "日本語",
        "ar" to "العربية",
        "ko" to "한국어",
        "zh-CN" to "中文",
        "fr" to "Français",
        "es" to "Español",
        "de" to "Deutsch",
        "ru" to "Русский",
        "tr" to "Türkçe",
        "it" to "Italiano",
        "pt" to "Português",
        "hi" to "हिन्दी",
        "id" to "Bahasa Indonesia"
    )

    fun langLabel(code: String): String =
        languages.firstOrNull { it.first == code }?.second ?: code

    /**
     * Translate [text] with cache + provider failover.
     * [from] may be "" (auto-detect by provider).
     */
    suspend fun translate(text: String, from: String = "", to: String = Prefs.translateTarget): String =
        withContext(Dispatchers.IO) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return@withContext text
            val db = Db.get(VibeApp.instance)
            db.cachedTranslation(trimmed, from, to)?.let { return@withContext it }

            var lastErr: Throwable? = null
            for (p in routeOrder()) {
                try {
                    val out = p.translate(trimmed, from, to)
                    if (out.isNotBlank()) {
                        db.cacheTranslation(trimmed, from, to, out)
                        return@withContext out
                    }
                } catch (t: Throwable) {
                    lastErr = t
                    logd("translate route ${p.id} failed: $t")
                }
            }
            // network totally failed — return original text rather than crashing the UI
            if (lastErr != null) logd("all translate routes failed: $lastErr")
            trimmed
        }
}
