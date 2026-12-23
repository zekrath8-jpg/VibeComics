package com.vibecomics.app.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/**
 * Central SQLite store: library, progress, bookmarks, favorites,
 * daily reading stats and the translation cache.
 */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "vibe.db", null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE entries(
                id TEXT PRIMARY KEY, kind TEXT, uri TEXT, title TEXT,
                added INTEGER, last_page INTEGER DEFAULT 0, page_count INTEGER DEFAULT 0,
                parent TEXT DEFAULT '', pinned INTEGER DEFAULT 0)"""
        )
        db.execSQL("CREATE TABLE collections(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, created INTEGER)")
        db.execSQL(
            """CREATE TABLE collection_items(collection_id INTEGER, entry_id TEXT,
                PRIMARY KEY(collection_id, entry_id))"""
        )
        db.execSQL(
            """CREATE TABLE progress(
                key TEXT PRIMARY KEY, title TEXT, kind TEXT, page INTEGER, pages INTEGER,
                chapter_title TEXT, extra TEXT, updated INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE bookmarks(
                id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT, page INTEGER,
                label TEXT, created INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE favorites(
                key TEXT PRIMARY KEY, kind TEXT, title TEXT, cover TEXT,
                subtitle TEXT, extra TEXT, added INTEGER)"""
        )
        db.execSQL("CREATE TABLE stats_daily(date TEXT PRIMARY KEY, pages INTEGER, seconds INTEGER)")
        db.execSQL(
            """CREATE TABLE stats_comic(
                key TEXT PRIMARY KEY, title TEXT, pages INTEGER, seconds INTEGER, updated INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE translate_cache(
                key TEXT PRIMARY KEY, src TEXT, dst TEXT, text TEXT, result TEXT, created INTEGER)"""
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS history(key TEXT PRIMARY KEY, target TEXT, title TEXT, subtitle TEXT, kind TEXT, updated INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldV: Int, newV: Int) {
        // future migrations
    }

    // ---------- library ----------

    fun upsertEntry(e: Entry) {
        val v = ContentValues().apply {
            put("id", e.id); put("kind", e.kind); put("uri", e.uri); put("title", e.title)
            put("added", e.added); put("last_page", e.lastPage); put("page_count", e.pageCount)
            put("parent", e.parent); put("pinned", if (e.pinned) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("entries", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateEntryProgress(id: String, page: Int, pageCount: Int) {
        writableDatabase.execSQL(
            "UPDATE entries SET last_page=?, page_count=? WHERE id=?",
            arrayOf(page, pageCount, id)
        )
    }

    fun deleteEntry(id: String) {
        val db = writableDatabase
        db.delete("entries", "id=?", arrayOf(id))
        db.delete("collection_items", "entry_id=?", arrayOf(id))
        db.delete("entries", "parent=?", arrayOf(id)) // children of a tree
        db.execSQL("DELETE FROM progress WHERE key=?", arrayOf("local:$id"))
    }

    fun getEntry(id: String): Entry? =
        readableDatabase.rawQuery("SELECT * FROM entries WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) readEntry(c) else null
        }

    fun listTrees(): List<Entry> =
        readableDatabase.rawQuery("SELECT * FROM entries WHERE kind='tree' ORDER BY title", null).use { c ->
            val out = ArrayList<Entry>(); while (c.moveToNext()) out.add(readEntry(c)); out
        }

    fun listComics(parent: String? = null, query: String? = null): List<Entry> {
        val sel: String
        val args: Array<String>
        if (parent != null) { sel = "kind='comic' AND parent=?"; args = arrayOf(parent) }
        else if (query != null) { sel = "kind='comic' AND title LIKE ?"; args = arrayOf("%$query%") }
        else { sel = "kind='comic'"; args = emptyArray() }
        return readableDatabase.rawQuery("SELECT * FROM entries WHERE $sel ORDER BY title", args).use { c ->
            val out = ArrayList<Entry>(); while (c.moveToNext()) out.add(readEntry(c)); out
        }
    }

    fun recentComics(limit: Int): List<Entry> =
        readableDatabase.rawQuery(
            "SELECT * FROM entries WHERE kind='comic' AND last_page>0 ORDER BY added DESC LIMIT $limit", null
        ).use { c -> val out = ArrayList<Entry>(); while (c.moveToNext()) out.add(readEntry(c)); out }

    private fun readEntry(c: android.database.Cursor) = Entry(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        kind = c.getString(c.getColumnIndexOrThrow("kind")),
        uri = c.getString(c.getColumnIndexOrThrow("uri")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        added = c.getLong(c.getColumnIndexOrThrow("added")),
        lastPage = c.getInt(c.getColumnIndexOrThrow("last_page")),
        pageCount = c.getInt(c.getColumnIndexOrThrow("page_count")),
        parent = c.getString(c.getColumnIndexOrThrow("parent")),
        pinned = c.getInt(c.getColumnIndexOrThrow("pinned")) == 1
    )

    // ---------- collections ----------

    fun createCollection(name: String): Long =
        writableDatabase.insert("collections", null, ContentValues().apply {
            put("name", name); put("created", System.currentTimeMillis())
        })

    fun listCollections(): List<Pair<Long, String>> =
        readableDatabase.rawQuery("SELECT id, name FROM collections ORDER BY created", null).use { c ->
            val out = ArrayList<Pair<Long, String>>(); while (c.moveToNext()) out.add(c.getLong(0) to c.getString(1)); out
        }

    fun addToCollection(collectionId: Long, entryId: String) {
        writableDatabase.insertWithOnConflict(
            "collection_items", null,
            ContentValues().apply { put("collection_id", collectionId); put("entry_id", entryId) },
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun collectionEntries(collectionId: Long): List<Entry> =
        readableDatabase.rawQuery(
            """SELECT e.* FROM entries e JOIN collection_items ci ON ci.entry_id=e.id
               WHERE ci.collection_id=? ORDER BY e.title""",
            arrayOf(collectionId.toString())
        ).use { c -> val out = ArrayList<Entry>(); while (c.moveToNext()) out.add(readEntry(c)); out }

    // ---------- progress ----------

    fun setProgress(key: String, title: String, kind: String, page: Int, pages: Int, chapterTitle: String = "", extra: String = "") {
        writableDatabase.insertWithOnConflict(
            "progress", null,
            ContentValues().apply {
                put("key", key); put("title", title); put("kind", kind)
                put("page", page); put("pages", pages); put("chapter_title", chapterTitle)
                put("extra", extra); put("updated", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getProgress(key: String): android.database.Cursor? =
        readableDatabase.rawQuery("SELECT * FROM progress WHERE key=?", arrayOf(key))

    fun recentProgress(limit: Int = 20): List<ProgressItem> =
        readableDatabase.rawQuery("SELECT * FROM progress ORDER BY updated DESC LIMIT $limit", null).use { c ->
            val out = ArrayList<ProgressItem>()
            while (c.moveToNext()) out.add(
                ProgressItem(
                    key = c.getString(c.getColumnIndexOrThrow("key")),
                    title = c.getString(c.getColumnIndexOrThrow("title")),
                    kind = c.getString(c.getColumnIndexOrThrow("kind")),
                    page = c.getInt(c.getColumnIndexOrThrow("page")),
                    pages = c.getInt(c.getColumnIndexOrThrow("pages")),
                    chapterTitle = c.getString(c.getColumnIndexOrThrow("chapter_title")),
                    extra = c.getString(c.getColumnIndexOrThrow("extra")),
                    updated = c.getLong(c.getColumnIndexOrThrow("updated"))
                )
            )
            out
        }

    // ---------- bookmarks ----------

    fun addBookmark(key: String, page: Int, label: String) {
        writableDatabase.execSQL(
            "INSERT OR IGNORE INTO bookmarks(key,page,label,created) VALUES(?,?,?,?)",
            arrayOf(key, page, label, System.currentTimeMillis())
        )
    }

    fun removeBookmark(key: String, page: Int) {
        writableDatabase.delete("bookmarks", "key=? AND page=?", arrayOf(key, page.toString()))
    }

    fun hasBookmark(key: String, page: Int): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM bookmarks WHERE key=? AND page=?", arrayOf(key, page.toString()))
            .use { it.moveToFirst() }

    fun bookmarks(key: String): List<Bookmark> =
        readableDatabase.rawQuery("SELECT * FROM bookmarks WHERE key=? ORDER BY page", arrayOf(key)).use { c ->
            val out = ArrayList<Bookmark>()
            while (c.moveToNext()) out.add(
                Bookmark(
                    c.getLong(c.getColumnIndexOrThrow("id")), key,
                    c.getInt(c.getColumnIndexOrThrow("page")),
                    c.getString(c.getColumnIndexOrThrow("label")),
                    c.getLong(c.getColumnIndexOrThrow("created"))
                )
            )
            out
        }

    // ---------- favorites (online saved) ----------

    fun addFavorite(key: String, kind: String, title: String, cover: String, subtitle: String, extra: String) {
        writableDatabase.insertWithOnConflict(
            "favorites", null,
            ContentValues().apply {
                put("key", key); put("kind", kind); put("title", title); put("cover", cover)
                put("subtitle", subtitle); put("extra", extra); put("added", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun removeFavorite(key: String) { writableDatabase.delete("favorites", "key=?", arrayOf(key)) }

    fun isFavorite(key: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM favorites WHERE key=?", arrayOf(key)).use { it.moveToFirst() }

    fun favorites(): List<FavItem> =
        readableDatabase.rawQuery("SELECT * FROM favorites ORDER BY added DESC", null).use { c ->
            val out = ArrayList<FavItem>()
            while (c.moveToNext()) out.add(
                FavItem(
                    key = c.getString(c.getColumnIndexOrThrow("key")),
                    kind = c.getString(c.getColumnIndexOrThrow("kind")),
                    title = c.getString(c.getColumnIndexOrThrow("title")),
                    cover = c.getString(c.getColumnIndexOrThrow("cover")),
                    subtitle = c.getString(c.getColumnIndexOrThrow("subtitle")),
                    extra = c.getString(c.getColumnIndexOrThrow("extra"))
                )
            )
            out
        }

    // ---------- history / continue reading (online) ----------

    fun setHistory(key: String, target: JSONObject, title: String, subtitle: String, kind: String) {
        writableDatabase.insertWithOnConflict(
            "history", null,
            ContentValues().apply {
                put("key", key); put("target", target.toString()); put("title", title)
                put("subtitle", subtitle); put("kind", kind); put("updated", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun history(limit: Int = 30): List<HistItem> =
        readableDatabase.rawQuery("SELECT * FROM history ORDER BY updated DESC LIMIT $limit", null).use { c ->
            val out = ArrayList<HistItem>()
            while (c.moveToNext()) out.add(
                HistItem(
                    key = c.getString(c.getColumnIndexOrThrow("key")),
                    target = c.getString(c.getColumnIndexOrThrow("target")),
                    title = c.getString(c.getColumnIndexOrThrow("title")),
                    subtitle = c.getString(c.getColumnIndexOrThrow("subtitle")),
                    kind = c.getString(c.getColumnIndexOrThrow("kind")),
                    updated = c.getLong(c.getColumnIndexOrThrow("updated"))
                )
            )
            out
        }

    // ---------- stats ----------

    fun addDailyStat(pages: Int, seconds: Long) {
        val day = todayKey()
        val db = writableDatabase
        var oldPages = 0
        var oldSeconds = 0L
        db.rawQuery("SELECT pages, seconds FROM stats_daily WHERE date=?", arrayOf(day)).use {
            if (it.moveToFirst()) {
                oldPages = it.getInt(0)
                oldSeconds = it.getLong(1)
            }
        }
        db.insertWithOnConflict(
            "stats_daily", null,
            ContentValues().apply {
                put("date", day)
                put("pages", oldPages + pages)
                put("seconds", oldSeconds + seconds)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun dailyStats(days: Int): List<StatsDay> {
        val since = todayKey()
        return readableDatabase.rawQuery(
            "SELECT * FROM stats_daily ORDER BY date DESC LIMIT $days", null
        ).use { c ->
            val out = ArrayList<StatsDay>()
            while (c.moveToNext()) out.add(
                StatsDay(
                    c.getString(c.getColumnIndexOrThrow("date")),
                    c.getInt(c.getColumnIndexOrThrow("pages")),
                    c.getInt(c.getColumnIndexOrThrow("seconds"))
                )
            )
            out.reversed()
        }.also { _ -> since }
    }

    fun totals(): Pair<Int, Long> =
        readableDatabase.rawQuery("SELECT IFNULL(SUM(pages),0), IFNULL(SUM(seconds),0) FROM stats_daily", null)
            .use { c -> if (c.moveToFirst()) (c.getInt(0) to c.getLong(1)) else (0 to 0L) }

    fun addComicStat(key: String, title: String, pages: Int, seconds: Long) {
        val db = writableDatabase
        var oldPages = 0
        var oldSeconds = 0L
        db.rawQuery("SELECT pages, seconds FROM stats_comic WHERE key=?", arrayOf(key)).use {
            if (it.moveToFirst()) {
                oldPages = it.getInt(0)
                oldSeconds = it.getLong(1)
            }
        }
        db.insertWithOnConflict(
            "stats_comic", null,
            ContentValues().apply {
                put("key", key); put("title", title)
                put("pages", oldPages + pages)
                put("seconds", oldSeconds + seconds)
                put("updated", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun topComics(limit: Int): List<Triple<String, String, Int>> =
        readableDatabase.rawQuery(
            "SELECT key,title,pages FROM stats_comic ORDER BY pages DESC LIMIT $limit", null
        ).use { c ->
            val out = ArrayList<Triple<String, String, Int>>()
            while (c.moveToNext()) out.add(Triple(c.getString(0), c.getString(1), c.getInt(2)))
            out
        }

    fun resetStats() {
        writableDatabase.delete("stats_daily", null, null)
        writableDatabase.delete("stats_comic", null, null)
    }

    // ---------- translation cache ----------

    fun cachedTranslation(text: String, src: String, dst: String): String? {
        val k = sha1("$src|$dst|$text")
        return readableDatabase.rawQuery(
            "SELECT result FROM translate_cache WHERE key=?", arrayOf(k)
        ).use { if (it.moveToFirst()) it.getString(0) else null }
    }

    fun cacheTranslation(text: String, src: String, dst: String, result: String) {
        writableDatabase.insertWithOnConflict(
            "translate_cache", null,
            ContentValues().apply {
                put("key", sha1("$src|$dst|$text")); put("src", src); put("dst", dst)
                put("text", text); put("result", result); put("created", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun translationCacheSize(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM translate_cache", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    fun clearTranslationCache() { writableDatabase.delete("translate_cache", null, null) }

    companion object {
        const val DB_VERSION = 1

        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it }
        }
    }
}

data class ProgressItem(
    val key: String, val title: String, val kind: String, val page: Int, val pages: Int,
    val chapterTitle: String, val extra: String, val updated: Long
)

data class FavItem(
    val key: String, val kind: String, val title: String,
    val cover: String, val subtitle: String, val extra: String
)

data class HistItem(
    val key: String, val target: String, val title: String,
    val subtitle: String, val kind: String, val updated: Long
)
