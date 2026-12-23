package com.vibecomics.app.ui.reader

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.io.ImagePipeline
import com.vibecomics.app.io.PageSource
import com.vibecomics.app.io.ZoomableImageView

/** Callbacks the adapters use to talk to the activity. */
interface ReaderHost {
    val pageSource: PageSource
    val enhanceLevel: Int
    val readingRtl: Boolean
    fun onPageBound(index: Int, view: ZoomableImageView)
    fun onPageRecycled(index: Int)
    fun onTap()
    fun onOverScroll(delta: Float)
    fun onScaleChanged()
    fun screenWidth(): Int
}

/**
 * ViewPager2 adapter: single page or RTL-aware double page pairs.
 */
class PagerAdapter(private val host: ReaderHost, private val pairMode: Boolean) :
    RecyclerView.Adapter<PagerAdapter.VH>() {

    var pageCount = 0

    class VH(val frame: FrameLayout) : RecyclerView.ViewHolder(frame) {
        var primary: ZoomableImageView? = null
        var secondary: ZoomableImageView? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val frame = FrameLayout(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        return VH(frame)
    }

    override fun getItemCount() =
        if (pageCount == 0) 0 else if (pairMode) (pageCount + 1) / 2 else pageCount

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.frame.removeAllViews()
        holder.secondary = null

        val pairStart = if (pairMode) position * 2 else position
        val indices = if (pairMode) {
            val list = ArrayList<Int>(2)
            list.add(pairStart)
            if (pairStart + 1 < pageCount) list.add(pairStart + 1)
            list
        } else listOf(position)

        // container that orders the two pages for RTL/LTR
        val container: ViewGroup = if (indices.size == 2) {
            android.widget.LinearLayout(holder.frame.context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                layoutDirection =
                    if (host.readingRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            }.also { holder.frame.addView(it) }
        } else holder.frame

        val views = ArrayList<ZoomableImageView>(2)
        for ((slot, idx) in indices.withIndex()) {
            val iv = ZoomableImageView(holder.frame.context)
            val lp = if (indices.size == 2) {
                android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            } else {
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val loading = ProgressBar(holder.frame.context).apply {
                val llp = if (indices.size == 2) {
                    android.widget.FrameLayout.LayoutParams(44, 44, Gravity.CENTER)
                } else {
                    FrameLayout.LayoutParams(44, 44, Gravity.CENTER)
                }
                layoutParams = llp
            }

            iv.onTap = { host.onTap() }
            iv.onOverScroll = { d -> host.onOverScroll(d) }
            iv.onScaleChanged = { host.onScaleChanged() }

            // attach image views
            if (indices.size == 2) {
                val cell = FrameLayout(holder.frame.context).apply {
                    layoutParams = lp
                }
                cell.addView(iv, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                cell.addView(loading)
                (container as android.widget.LinearLayout).addView(cell)
            } else {
                holder.frame.addView(iv, lp)
                holder.frame.addView(loading)
            }

            bindPage(iv, loading, idx)
            views.add(iv)
        }

        // register bound views (primary = first index of the pair)
        val primaryIv = views.first()
        holder.primary = primaryIv
        host.onPageBound(indices.first(), primaryIv)
        if (indices.size > 1) host.onPageBound(indices[1], views[1])
        holder.itemView.setTag(com.vibecomics.app.R.id.page_indices, indices.toIntArray())
    }

    private fun bindPage(iv: ZoomableImageView, loading: View, index: Int) {
        iv.setTag(com.vibecomics.app.R.id.page_index, index)
        val key = ImagePipeline.memKey(host.pageSource.id, index, host.enhanceLevel)
        val cached = ImagePipeline.memGet(key)
        if (cached != null) {
            loading.visibility = View.GONE
            iv.setImageBitmap(cached)
            iv.resetTransform()
            return
        }
        iv.setImageResource(com.vibecomics.app.R.drawable.bg_cover_placeholder)
        loading.visibility = View.VISIBLE
        val w = host.screenWidth()
        ImagePipeline.loadAsync(host.pageSource, index, w, host.enhanceLevel) { bmp ->
            if (iv.getTag(com.vibecomics.app.R.id.page_index) == index) {
                applyBitmap(iv, loading, index, bmp)
            }
        }
        // preload neighbours
        ImagePipeline.preload(
            host.pageSource, index + 1, index + 3, w, host.enhanceLevel
        )
        ImagePipeline.preload(
            host.pageSource, (if (pairMode) index - 2 else index - 1).coerceAtLeast(0),
            index, w, host.enhanceLevel
        )
    }

    private fun applyBitmap(iv: ZoomableImageView, loading: View, index: Int, bmp: Bitmap?) {
        if (bmp != null) {
            iv.setImageBitmap(bmp)
            iv.resetTransform()
            loading.visibility = View.GONE
            host.onScaleChanged()
        } else {
            loading.visibility = View.GONE
        }
    }

    override fun onViewRecycled(holder: VH) {
        val indices = holder.itemView.getTag(com.vibecomics.app.R.id.page_indices) as? IntArray
        indices?.forEach { host.onPageRecycled(it) }
        super.onViewRecycled(holder)
    }
}

/**
 * Vertical webtoon adapter (continuous scroll).
 */
class WebtoonAdapter(private val host: ReaderHost) :
    RecyclerView.Adapter<WebtoonAdapter.VH>() {

    var pageCount = 0

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val image: ZoomableImageView = v.findViewById(com.vibecomics.app.R.id.image)
        val loading: ProgressBar = v.findViewById(com.vibecomics.app.R.id.loading)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = android.view.LayoutInflater.from(parent.context)
            .inflate(com.vibecomics.app.R.layout.item_webtoon_page, parent, false)
        return VH(v)
    }

    override fun getItemCount() = pageCount

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.itemView.setTag(com.vibecomics.app.R.id.page_index, position)
        holder.image.onTap = { host.onTap() }
        holder.image.onScaleChanged = { host.onScaleChanged() }

        val w = host.screenWidth()
        val key = ImagePipeline.memKey(host.pageSource.id, position, host.enhanceLevel)
        val cached = ImagePipeline.memGet(key)
        if (cached != null) {
            holder.loading.visibility = View.GONE
            holder.image.setImageBitmap(cached)
            applyRatio(holder, cached)
        } else {
            holder.loading.visibility = View.VISIBLE
            // provisional height so scrolling stays smooth
            if (holder.image.height < 100) {
                holder.image.minimumHeight = (w * 1.5f).toInt()
            }
            ImagePipeline.loadAsync(host.pageSource, position, w, host.enhanceLevel) { bmp ->
                if (holder.itemView.getTag(com.vibecomics.app.R.id.page_index) == position) {
                    if (bmp != null) {
                        holder.image.setImageBitmap(bmp)
                        applyRatio(holder, bmp)
                        host.onScaleChanged()
                    }
                    holder.loading.visibility = View.GONE
                }
            }
        }
        host.onPageBound(position, holder.image)

        // preload ahead
        ImagePipeline.preload(host.pageSource, position + 1, position + 4, w, host.enhanceLevel)
    }

    private fun applyRatio(holder: VH, bmp: Bitmap) {
        val w = host.screenWidth()
        holder.image.layoutParams = holder.image.layoutParams.apply {
            height = (w.toFloat() * bmp.height / bmp.width).toInt()
        }
        holder.image.minimumHeight = 0
    }

    override fun onViewRecycled(holder: VH) {
        val idx = holder.itemView.getTag(com.vibecomics.app.R.id.page_index) as? Int
        idx?.let { host.onPageRecycled(it) }
        super.onViewRecycled(holder)
    }
}
