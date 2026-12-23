package com.vibecomics.app.net

import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.logd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Networking core: shared OkHttp client with optional HTTP proxy (anti-filter),
 * browser-like UA, small HTTP cache and mirror failover.
 */
object Net {

    const val UA =
        "Mozilla/5.0 (Linux; Android 14; VibeComics/2.0.0) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    @Volatile
    private var clientInst: OkHttpClient? = null

    val client: OkHttpClient
        get() = clientInst ?: synchronized(this) { clientInst ?: buildClient().also { clientInst = it } }

    fun invalidate() {
        synchronized(this) { clientInst = null }
    }

    private fun buildClient(): OkHttpClient {
        val ctx = VibeApp.instance
        val b = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(Interceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", UA)
                        .header("Accept", "*/*")
                        .build()
                )
            })
            .cache(Cache(File(ctx.cacheDir, "http"), 24L * 1024 * 1024))

        if (Prefs.useProxy && Prefs.proxyHost.isNotBlank() && Prefs.proxyPort > 0) {
            try {
                b.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(Prefs.proxyHost, Prefs.proxyPort)))
                logd("proxy enabled: ${Prefs.proxyHost}:${Prefs.proxyPort}")
            } catch (t: Throwable) { logd("proxy failed: $t") }
        }
        return b.build()
    }

    private fun request(url: String, headers: Map<String, String>? = null, noCache: Boolean = false): Request {
        val rb = Request.Builder().url(url)
        headers?.forEach { (k, v) -> rb.header(k, v) }
        if (noCache) rb.cacheControl(CacheControl.Builder().noCache().build())
        return rb.build()
    }

    suspend fun getString(url: String, headers: Map<String, String>? = null, noCache: Boolean = false): String =
        withContext(Dispatchers.IO) {
            client.newCall(request(url, headers, noCache)).execute().use { r ->
                if (!r.isSuccessful) throw HttpException(r.code, url)
                r.body?.string() ?: throw HttpException(-1, url)
            }
        }

    suspend fun getBytes(url: String, headers: Map<String, String>? = null): ByteArray =
        withContext(Dispatchers.IO) {
            client.newCall(request(url, headers)).execute().use { r ->
                if (!r.isSuccessful) throw HttpException(r.code, url)
                r.body?.bytes() ?: throw HttpException(-1, url)
            }
        }

    suspend fun getJson(url: String, headers: Map<String, String>? = null, noCache: Boolean = false): JSONObject =
        JSONObject(getString(url, headers, noCache))

    suspend fun getJsonArray(url: String, headers: Map<String, String>? = null, noCache: Boolean = false): JSONArray =
        JSONArray(getString(url, headers, noCache))

    /**
     * Anti-filter failover: try each URL until one succeeds.
     * Returns Pair(finalUrl, body).
     */
    suspend fun getStringMirrors(urls: List<String>, headers: Map<String, String>? = null): Pair<String, String> {
        var lastErr: Throwable? = null
        for (u in urls) {
            try {
                return u to getString(u, headers, noCache = true)
            } catch (t: Throwable) {
                lastErr = t
                logd("mirror failed $u -> $t")
            }
        }
        throw lastErr ?: HttpException(0, urls.firstOrNull() ?: "")
    }
}

class HttpException(val code: Int, val url: String) :
    Exception("HTTP $code for $url")
