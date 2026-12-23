package com.vibecomics.app.ui.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.vibecomics.app.R
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.formatDuration
import com.vibecomics.app.databinding.FragmentStatsBinding

class StatsFragment : Fragment() {
    private var _b: FragmentStatsBinding? = null
    private val b get() = _b!!
    private val db get() = Db.get(VibeApp.instance)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentStatsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val (totalPages, totalSeconds) = db.totals()
        val days = db.dailyStats(7)
        val today = days.lastOrNull { it.date == com.vibecomics.app.core.todayKey() }
        val titles = db.topComics(100).size

        b.statPages.text = com.vibecomics.app.core.formatCount(totalPages)
        b.statTime.text = formatDuration(totalSeconds)
        b.statToday.text = "${today?.pages ?: 0}"
        b.statTitles.text = "$titles"

        b.chart.data = days

        b.topList.removeAllViews()
        val top = db.topComics(8)
        if (top.isEmpty()) {
            val tv = TextView(requireContext()).apply {
                text = "با اولین مطالعه، اینجا آمارت ساخته می‌شود"
                setTextColor(resources.getColor(R.color.vibe_text_3, null))
                textSize = 13f
                setPadding(4, 8, 4, 8)
            }
            b.topList.addView(tv)
        } else {
            for ((key, title, pages) in top) {
                val row = layoutInflater.inflate(R.layout.item_continue, b.topList, false)
                row.findViewById<TextView>(R.id.title).text = title
                row.findViewById<TextView>(R.id.subtitle).text = "$pages صفحه"
                row.findViewById<ProgressBar>(R.id.progress).visibility = View.GONE
                row.findViewById<View>(R.id.resume).visibility = View.GONE
                row.findViewById<ImageView>(R.id.icon).setImageResource(
                    if (key.startsWith("online")) R.drawable.ic_globe else R.drawable.ic_book
                )
                b.topList.addView(row)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
