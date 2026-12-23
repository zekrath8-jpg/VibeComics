package com.vibecomics.app.core

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.Toast
import com.vibecomics.app.BuildConfig
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

fun Context.toast(msg: String, long: Boolean = false) {
    Toast.makeText(this, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

fun Context.dp(v: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

fun Context.dp(v: Int): Int = dp(v.toFloat()).toInt()

/** Human readable duration: 42s, 7m, 2h 14m */
fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

/** Human readable page count: 1.2k */
fun formatCount(n: Int): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 1_000 -> String.format(Locale.US, "%.1fk", n / 1_000.0)
    else -> n.toString()
}

fun todayKey(): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

fun sha1(s: String): String {
    val md = MessageDigest.getInstance("SHA-1")
    return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Natural sort so page2 comes before page10. */
val naturalOrder = Comparator<String> { a, b ->
    var i = 0; var j = 0
    var result = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]; val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            val sa = i; val sb = j
            while (i < a.length && a[i].isDigit()) i++
            while (j < b.length && b[j].isDigit()) j++
            val na = a.substring(sa, i).trimStart('0')
            val nb = b.substring(sb, j).trimStart('0')
            result = when {
                na.length != nb.length -> na.length - nb.length
                else -> na.compareTo(nb)
            }
            if (result != 0) break
        } else {
            if (ca != cb) { result = ca - cb; break }
            i++; j++
        }
    }
    if (result == 0) a.length - b.length else result
}

fun View.visible() { visibility = View.VISIBLE }
fun View.gone() { visibility = View.GONE }

fun pxToDp(ctx: Context, px: Float): Float =
    px / ctx.resources.displayMetrics.density

fun Bitmap.safeRecycle() {
    try { if (!isRecycled) recycle() } catch (_: Throwable) {}
}

fun isHighRam(): Boolean {
    val mi = android.app.ActivityManager.MemoryInfo()
    return try { false } catch (_: Throwable) { false }
}

fun logd(msg: String) {
    if (BuildConfig.DEBUG) android.util.Log.d("VibeComics", msg)
}
