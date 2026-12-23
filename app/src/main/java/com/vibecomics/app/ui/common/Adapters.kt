package com.vibecomics.app.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.vibecomics.app.R
import com.vibecomics.app.core.Entry
import com.vibecomics.app.core.FavItem
import com.vibecomics.app.core.SearchResult
import com.vibecomics.app.io.ImagePipeline

/** Grid cell for local comics and pinned folders. */
class ComicAdapter(
    private val onClick: (Entry) -> Unit,
    private val onLongClick: (Entry) -> Unit
) : RecyclerView.Adapter<ComicAdapter.VH>() {

    var items: List<Entry> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cover: ImageView = v.findViewById(R.id.cover)
        val title: TextView = v.findViewById(R.id.title)
        val progress: ProgressBar = v.findViewById(R.id.progress)
        val pageInfo: TextView = v.findViewById(R.id.pageInfo)
        val treeIcon: ImageView = v.findViewById(R.id.treeIcon)
        val treeBadge: View = v.findViewById(R.id.treeBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comic, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val e = items[position]
        holder.title.text = e.title
        holder.treeIcon.visibility = if (e.isTree) View.VISIBLE else View.GONE
        holder.treeBadge.visibility = if (e.isTree) View.VISIBLE else View.GONE

        if (e.isTree) {
            holder.cover.setImageResource(R.drawable.bg_cover_placeholder)
            holder.progress.visibility = View.GONE
            holder.pageInfo.visibility = View.GONE
        } else {
            // cover: first page thumbnail
            holder.cover.tag = "cover:${e.id}"
            ImagePipeline.loadEntryCover(e, holder.cover)
            if (e.pageCount > 0 && e.lastPage > 0) {
                holder.progress.visibility = View.VISIBLE
                holder.progress.progress = (e.progress * 100).toInt()
                holder.pageInfo.visibility = View.VISIBLE
                holder.pageInfo.text = "${e.lastPage + 1} / ${e.pageCount}"
            } else {
                holder.progress.visibility = View.GONE
                holder.pageInfo.visibility = View.GONE
            }
        }

        holder.itemView.setOnClickListener { onClick(e) }
        holder.itemView.setOnLongClickListener { onLongClick(e); true }
    }
}

/** "Continue reading" row. */
class ContinueAdapter(
    private val onResume: (com.vibecomics.app.core.ProgressItem) -> Unit
) : RecyclerView.Adapter<ContinueAdapter.VH>() {

    var items: List<com.vibecomics.app.core.ProgressItem> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.icon)
        val title: TextView = v.findViewById(R.id.title)
        val subtitle: TextView = v.findViewById(R.id.subtitle)
        val progress: ProgressBar = v.findViewById(R.id.progress)
        val resume: ImageView = v.findViewById(R.id.resume)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_continue, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        holder.title.text = p.title
        holder.subtitle.text = when {
            p.chapterTitle.isNotBlank() -> p.chapterTitle
            p.pages > 0 -> "صفحه ${p.page + 1} از ${p.pages}"
            else -> "صفحه ${p.page + 1}"
        }
        if (p.pages > 0) {
            holder.progress.visibility = View.VISIBLE
            holder.progress.progress = ((p.page.toFloat() / p.pages) * 100).toInt().coerceIn(0, 100)
        } else holder.progress.visibility = View.GONE

        holder.icon.setImageResource(
            if (p.kind == "online") R.drawable.ic_globe else R.drawable.ic_book
        )
        holder.itemView.setOnClickListener { onResume(p) }
        holder.resume.setOnClickListener { onResume(p) }
    }
}

/** Online search result cell. */
class ResultAdapter(
    private val onClick: (SearchResult) -> Unit
) : RecyclerView.Adapter<ResultAdapter.VH>() {

    var items: List<SearchResult> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cover: ImageView = v.findViewById(R.id.cover)
        val title: TextView = v.findViewById(R.id.title)
        val pageInfo: TextView = v.findViewById(R.id.pageInfo)
        val progress: ProgressBar = v.findViewById(R.id.progress)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comic, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val r = items[position]
        holder.title.text = r.title
        holder.progress.visibility = View.GONE
        holder.pageInfo.visibility = View.VISIBLE
        holder.pageInfo.text = r.subtitle.ifBlank {
            com.vibecomics.app.sources.Sources.byId(r.source)?.name ?: r.source
        }
        ImagePipeline.loadUrl(r.cover, holder.cover, 400)
        holder.itemView.setOnClickListener { onClick(r) }
    }
}

/** Simple collection card. */
class CollectionAdapter(
    private val onClick: (Pair<Long, String>) -> Unit,
    private val onLongClick: (Pair<Long, String>) -> Unit
) : RecyclerView.Adapter<CollectionAdapter.VH>() {

    var items: List<Pair<Long, String>> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val name: TextView = v.findViewById(R.id.name)
        val count: TextView = v.findViewById(R.id.count)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_collection, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val (id, name) = items[position]
        holder.name.text = name
        val n = com.vibecomics.app.VibeApp.instance.let {
            com.vibecomics.app.core.Db.get(it).collectionEntries(id).size
        }
        holder.count.text = "$n عنوان"
        holder.itemView.setOnClickListener { onClick(id to name) }
        holder.itemView.setOnLongClickListener { onLongClick(id to name); true }
    }
}

/** Favorites / saved online titles. */
class FavAdapter(
    private val onClick: (FavItem) -> Unit,
    private val onRemove: (FavItem) -> Unit
) : RecyclerView.Adapter<FavAdapter.VH>() {

    var items: List<FavItem> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cover: ImageView = v.findViewById(R.id.cover)
        val title: TextView = v.findViewById(R.id.title)
        val pageInfo: TextView = v.findViewById(R.id.pageInfo)
        val progress: ProgressBar = v.findViewById(R.id.progress)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comic, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val f = items[position]
        holder.title.text = f.title
        holder.progress.visibility = View.GONE
        holder.pageInfo.visibility = View.VISIBLE
        holder.pageInfo.text = f.subtitle
        ImagePipeline.loadUrl(f.cover, holder.cover, 400)
        holder.itemView.setOnClickListener { onClick(f) }
        holder.itemView.setOnLongClickListener { onRemove(f); true }
    }
}
