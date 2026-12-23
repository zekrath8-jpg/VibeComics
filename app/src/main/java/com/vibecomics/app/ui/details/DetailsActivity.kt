package com.vibecomics.app.ui.details

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.vibecomics.app.R
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Chapter
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.MangaDetail
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.ReaderTarget
import com.vibecomics.app.core.logd
import com.vibecomics.app.core.toast
import com.vibecomics.app.databinding.ActivityDetailsBinding
import com.vibecomics.app.io.ImagePipeline
import com.vibecomics.app.sources.Sources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class DetailsActivity : AppCompatActivity() {

    private lateinit var b: ActivityDetailsBinding
    private val db get() = Db.get(VibeApp.instance)

    private var sourceId = ""
    private var mangaId = ""
    private var detail: MangaDetail? = null
    private var favKey = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (Prefs.theme == "ios") R.style.Theme_VibeIOS else R.style.Theme_VibeGlass)
        super.onCreate(savedInstanceState)
        b = ActivityDetailsBinding.inflate(layoutInflater)
        setContentView(b.root)

        sourceId = intent.getStringExtra("source") ?: ""
        mangaId = intent.getStringExtra("id") ?: ""
        if (sourceId.isBlank() || mangaId.isBlank()) { finish(); return }
        favKey = "$sourceId:$mangaId"

        b.btnBack.setOnClickListener { finish() }
        b.btnRead.setOnClickListener { startReading(0) }
        b.btnFav.setOnClickListener { toggleFavorite() }

        load()
    }

    private fun load() {
        b.loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val source = Sources.byId(sourceId) ?: error("منبع ناموجود")
                val d = withContext(Dispatchers.IO) { source.detail(mangaId) }
                detail = d
                bind(d)
            } catch (t: Throwable) {
                logd("detail failed: $t")
                toast("خطا در دریافت اطلاعات: ${t.message}")
                finish()
            } finally {
                b.loading.visibility = View.GONE
            }
        }
    }

    private fun bind(d: MangaDetail) {
        b.title.text = d.title
        b.sourceBadge.text = Sources.byId(d.source)?.name ?: d.source
        b.adultBadge.visibility = if (d.adult) View.VISIBLE else View.GONE

        val metaBits = buildList {
            if (d.status.isNotBlank()) add(d.status)
            if (d.authors.isNotBlank()) add(d.authors)
            if (d.chapters.isNotEmpty()) add("${d.chapters.size} فصل")
        }.joinToString("  •  ")
        b.meta.text = metaBits
        b.desc.text = d.description.ifBlank { "توضیحی ثبت نشده است." }

        ImagePipeline.loadUrl(d.cover, b.cover, 500)
        ImagePipeline.loadUrl(d.cover, b.backdrop, 900)

        b.tags.removeAllViews()
        for (tag in d.tags.take(14)) {
            val chip = Chip(this).apply {
                text = tag
                isClickable = false
                setTextColor(getColor(R.color.vibe_text_2))
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(getColor(R.color.vibe_surface_2))
            }
            b.tags.addView(chip)
        }

        updateFavButton()

        b.chapters.layoutManager = LinearLayoutManager(this)
        b.chapters.adapter = ChapterAdapter(d) { chapter -> openChapter(chapter) }

        // continue reading?
        val hist = db.history(60).firstOrNull { it.key == "online:$sourceId:$mangaId" }
        if (hist != null) {
            b.btnRead.text = "ادامه مطالعه"
        }
    }

    private fun updateFavButton() {
        val isFav = db.isFavorite(favKey)
        b.btnFav.text = if (isFav) "ذخیره شد" else "ذخیره"
        b.btnFav.setIconResource(if (isFav) R.drawable.ic_heart_on else R.drawable.ic_heart)
    }

    private fun toggleFavorite() {
        val d = detail ?: return
        if (db.isFavorite(favKey)) {
            db.removeFavorite(favKey)
            toast("از ذخیره‌ها حذف شد")
        } else {
            val extra = JSONObject().put("source", d.source).put("id", d.id).toString()
            db.addFavorite(favKey, "manga", d.title, d.cover, Sources.byId(d.source)?.name ?: "", extra)
            toast("ذخیره شد")
        }
        updateFavButton()
    }

    /** pageHint: 0 = first chapter, -1 = continue, >0 unused */
    private fun startReading(which: Int) {
        val d = detail ?: return
        if (d.chapters.isEmpty()) { toast("فصلی موجود نیست"); return }

        // resume from history?
        val hist = db.history(60).firstOrNull { it.key == "online:$sourceId:$mangaId" }
        if (which == 0 && hist != null) {
            try {
                val target = JSONObject(hist.target)
                openTarget(target)
                return
            } catch (_: Throwable) {}
        }
        openChapter(d.chapters.first())
    }

    private fun openChapter(chapter: Chapter) {
        val d = detail ?: return
        val startPage = withReaderStartPage(d, chapter)
        val target = ReaderTarget.Online(
            source = d.source,
            mangaId = d.id,
            chapterId = chapter.id,
            mangaTitle = d.title,
            chapterTitle = chapterLabel(chapter),
            adult = d.adult || chapter.adult,
            startPage = startPage
        )
        openTarget(target.toJson())
    }

    private fun withReaderStartPage(d: MangaDetail, chapter: Chapter): Int {
        val key = "online:${d.source}:${d.id}:${chapter.id}"
        return try {
            db.getProgress(key)?.use {
                if (it.moveToFirst()) it.getInt(it.getColumnIndexOrThrow("page")) else 0
            } ?: 0
        } catch (_: Throwable) { 0 }
    }

    private fun chapterLabel(c: Chapter): String {
        val num = c.number.ifBlank { "?" }
        return if (c.title.isNotBlank()) "فصل $num — ${c.title}" else "فصل $num"
    }

    private fun openTarget(json: JSONObject) {
        val intent = Intent(this, com.vibecomics.app.ui.reader.ReaderActivity::class.java)
            .putExtra("target", json.toString())
        startActivity(intent)
    }

    private class ChapterAdapter(
        private val d: MangaDetail,
        private val onClick: (Chapter) -> Unit
    ) : RecyclerView.Adapter<ChapterAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.chapterTitle)
            val meta: TextView = v.findViewById(R.id.chapterMeta)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_chapter, parent, false))

        override fun getItemCount() = d.chapters.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val c = d.chapters[position]
            val num = c.number.ifBlank { "${position + 1}" }
            holder.title.text = if (c.title.isNotBlank()) "فصل $num — ${c.title}" else "فصل $num"
            val bits = buildList {
                if (c.lang.isNotBlank()) add(c.lang)
                if (c.volume.isNotBlank()) add("جلد ${c.volume}")
                if (c.published.isNotBlank()) add(c.published.take(10))
            }.joinToString(" • ")
            holder.meta.text = bits
            holder.itemView.setOnClickListener { onClick(c) }
        }
    }
}
