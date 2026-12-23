package com.vibecomics.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest

/** Central settings store for VibeComics. */
object Prefs {
    private const val FILE = "vibe_settings"
    private const val SECURE_FILE = "vibe_secure"
    private lateinit var sp: SharedPreferences
    private var secure: SharedPreferences? = null

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        try {
            val mk = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            secure = EncryptedSharedPreferences.create(
                ctx, SECURE_FILE, mk,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (t: Throwable) {
            secure = ctx.getSharedPreferences(SECURE_FILE, Context.MODE_PRIVATE)
        }
    }

    private fun g(key: String, def: String) = sp.getString(key, def) ?: def
    private fun g(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun g(key: String, def: Int) = sp.getInt(key, def)
    private fun g(key: String, def: Long) = sp.getLong(key, def)
    private fun s(key: String, v: Any) {
        when (v) {
            is String -> sp.edit().putString(key, v).apply()
            is Boolean -> sp.edit().putBoolean(key, v).apply()
            is Int -> sp.edit().putInt(key, v).apply()
            is Long -> sp.edit().putLong(key, v).apply()
        }
    }

    // --- onboarding / first run ---
    var onboarded: Boolean
        get() = g("onboarded", false)
        set(v) = s("onboarded", v)
    var ageConfirmed: Boolean
        get() = g("age_confirmed", false)
        set(v) = s("age_confirmed", v)

    // --- appearance ---
    /** "glass" (dark glass) or "ios" (new iOS-like light theme) */
    var theme: String
        get() = g("theme", "glass")
        set(v) = s("theme", v)

    // --- reader ---
    /** 0 = single, 1 = double, 2 = webtoon */
    var readerMode: Int
        get() = g("reader_mode", 0)
        set(v) = s("reader_mode", v)
    /** true = right-to-left (manga) reading direction */
    var readingRtl: Boolean
        get() = g("reading_rtl", true)
        set(v) = s("reading_rtl", v)
    var keepScreenOn: Boolean
        get() = g("keep_screen_on", true)
        set(v) = s("keep_screen_on", v)
    var pageAnimation: Boolean
        get() = g("page_animation", true)
        set(v) = s("page_animation", v)

    // --- image enhancement: 0 off, 1 mild, 2 medium, 3 strong ---
    var enhancement: Int
        get() = g("enhancement", 1)
        set(v) = s("enhancement", v)
    var enhancementLocal: Int
        get() = g("enhancement_local", -1)
        set(v) = s("enhancement_local", v)

    // --- translation ---
    var translateEnabled: Boolean
        get() = g("translate_enabled", false)
        set(v) = s("translate_enabled", v)
    var translateTarget: String
        get() = g("translate_target", "fa")
        set(v) = s("translate_target", v)
    /** provider route order preference; comma separated ids */
    var translateRoutes: String
        get() = g("translate_routes", "gtx,lingva,mymemory")
        set(v) = s("translate_routes", v)
    var translateOverlayStyle: Int
        get() = g("translate_style", 0)
        set(v) = s("translate_style", v)
    /** OCR engine: "auto" | "latin" | "japanese" */
    var ocrMode: String
        get() = g("ocr_mode", "auto")
        set(v) { s("ocr_mode", v) }

    // --- online sources ---
    var sourceMangaDex: Boolean
        get() = g("src_mangadex", true)
        set(v) { s("src_mangadex", v) }
    var sourceComick: Boolean
        get() = g("src_comick", true)
        set(v) { s("src_comick", v) }
    var sourceAsura: Boolean
        get() = g("src_asura", true)
        set(v) { s("src_asura", v) }
    var sourceNhentai: Boolean
        get() = g("src_nhentai", false)
        set(v) { s("src_nhentai", v) }

    // --- 18+ ---
    var adultEnabled: Boolean
        get() = g("adult_enabled", false)
        set(v) = s("adult_enabled", v)
    /** show explicit titles everywhere (all-18+ mode) */
    var adultAll: Boolean
        get() = g("adult_all", false)
        set(v) = s("adult_all", v)

    // --- anti filter / proxy ---
    var antiFilter: Boolean
        get() = g("anti_filter", true)
        set(v) = s("anti_filter", v)
    var useProxy: Boolean
        get() = g("use_proxy", false)
        set(v) = s("use_proxy", v)
    var proxyHost: String
        get() = g("proxy_host", "")
        set(v) = s("proxy_host", v)
    var proxyPort: Int
        get() = g("proxy_port", 0)
        set(v) = s("proxy_port", v)

    // --- app lock ---
    var lockEnabled: Boolean
        get() = g("lock_enabled", false)
        set(v) = s("lock_enabled", v)
    var pinHash: String
        get() = g("pin_hash", "")
        set(v) = s("pin_hash", v)
    var lockTimeoutSec: Int
        get() = g("lock_timeout", 30)
        set(v) = s("lock_timeout", v)

    // --- cache ---
    var diskCacheMb: Int
        get() = g("disk_cache_mb", 512)
        set(v) = s("disk_cache_mb", v)

    fun hashPin(pin: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val salted = "vibe$pin!vc"
        return md.digest(salted.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(pin: String) = pinHash == hashPin(pin)
}
