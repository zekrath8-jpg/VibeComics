package com.vibecomics.app.ui.main

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.vibecomics.app.R
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.HistItem
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.SearchResult
import com.vibecomics.app.core.toast
import com.vibecomics.app.databinding.FragmentOnlineBinding
import com.vibecomics.app.io.ImagePipeline
import com.vibecomics.app.sources.Sources
import com.vibecomics.app.ui.common.ContinueAdapter
import com.vibecomics.app.ui.common.ResultAdapter
import com.vibecomics.app.ui.details.DetailsActivity
import com.vibecomics.app.ui.reader.ReaderActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class OnlineFragment : Fragment() {

    private var _b: FragmentOnlineBinding? = null
    private val b get() = _b!!
    private val db get() = Db.get(VibeApp.instance)

    private lateinit var resultAdapter: ResultAdapter
    private lateinit var continueAdapter: ContinueAdapter
    private lateinit var savedAdapter: com.vibecomics.app.ui.common.FavAdapter

    private enum class Section { SEARCH, SAVED, CONTINUE }
    private var section = Section.SEARCH
    private var selectedSource: String? = null // null = all
    private var searchJob: kotlinx.coroutines.Job? = null
    private var lastResults: List<SearchResult> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentOnlineBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        resultAdapter = ResultAdapter(::openDetails)
        continueAdapter = ContinueAdapter(::resumeItem)
        savedAdapter = com.vibecomics.app.ui.common.FavAdapter(
            { f -> openFavDetails(f) },
            { f -> confirmRemoveFav(f) }
        )

        b.recycler.layoutManager = GridLayoutManager(requireContext(), 3)
        b.recycler.adapter = resultAdapter

        buildSectionChips()
        buildSourceChips()

        b.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (section != Section.SEARCH) {
                    section = Section.SEARCH
                    buildSectionChips()
                }
                doSearch(s?.toString()?.trim() ?: "")
            }
        })

        updateEmpty()
    }

    override fun onResume() {
        super.onResume()
        buildSourceChips()
        if (section == Section.SAVED) showSaved()
        if (section == Section.CONTINUE) showContinue()
    }

    // ---------------- chips ----------------

    private fun chip(text: String, active: Boolean, onClick: () -> Unit): TextView {
        return TextView(requireContext()).apply {
            this.text = text
            textSize = 13f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
            setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (active) R.color.vibe_text else R.color.vibe_text_2
                )
            )
            setOnClickListener { onClick() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = dp(8)
            layoutParams = lp
            gravity = Gravity.CENTER
        }
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        val c = context ?: return
        c.toast(msg)
    }

    private fun buildSectionChips() {
        b.sectionChips.removeAllViews()
        b.sectionChips.addView(chip("جستجو", section == Section.SEARCH) {
            section = Section.SEARCH; buildSectionChips(); showResults()
        })
        b.sectionChips.addView(chip("ذخیره‌شده‌ها", section == Section.SAVED) {
            section = Section.SAVED; buildSectionChips(); showSaved()
        })
        b.sectionChips.addView(chip("ادامه مطالعه", section == Section.CONTINUE) {
            section = Section.CONTINUE; buildSectionChips(); showContinue()
        })
    }

    private fun buildSourceChips() {
        b.sourceChips.removeAllViews()
        b.sourceChips.addView(chip("همه منابع", selectedSource == null) {
            selectedSource = null; buildSourceChips(); restartSearch()
        })
        val names = mutableListOf("mangadex" to "MangaDex", "comick" to "Comick", "asura" to "Asura")
        if (Prefs.adultEnabled) names.add("nhentai" to "NHentai 18+")
        for ((id, name) in names) {
            b.sourceChips.addView(chip(name, selectedSource == id) {
                selectedSource = id; buildSourceChips(); restartSearch()
            })
        }
        if (!Prefs.adultEnabled) {
            b.sourceChips.addView(chip("18+", false) { askAgeGate() })
        }
    }

    private fun askAgeGate() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("تأیید سن")
            .setMessage("این بخش محتوای بزرگسال دارد. تأیید می‌کنم که ۱۸ سال یا بیشتر دارم.")
            .setPositiveButton("تأیید می‌کنم") { _, _ ->
                Prefs.ageConfirmed = true
                Prefs.adultEnabled = true
                buildSourceChips()
                toast("بخش ۱۸+ فعال شد")
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    // ---------------- search ----------------

    private fun restartSearch() {
        doSearch(b.searchInput.text?.toString()?.trim() ?: "")
    }

    private fun doSearch(query: String) {
        searchJob?.cancel()
        if (query.length < 2) {
            lastResults = emptyList()
            showResults()
            return
        }
        b.loading.visibility = View.VISIBLE
        b.empty.visibility = View.GONE
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val sources = Sources.active()
                    .filter { selectedSource == null || it.id == selectedSource }
                val results = coroutineScope {
                    sources.map { src ->
                        async(Dispatchers.IO) {
                            try { src.search(query, 1, Prefs.adultEnabled) }
                            catch (t: Throwable) { emptyList<SearchResult>() }
                        }
                    }.awaitAll().flatten()
                }
                // dedupe by source+id, adult titles last
                lastResults = results
                    .distinctBy { it.source + ":" + it.id }
                    .sortedBy { it.adult }
                showResults()
            } catch (t: Throwable) {
                // cancelled or failed silently
            } finally {
                b.loading.visibility = View.GONE
            }
        }
    }

    private fun showResults() {
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 3)
        b.recycler.adapter = resultAdapter
        resultAdapter.items = lastResults
        updateEmpty()
    }

    private fun showSaved() {
        val favs = db.favorites()
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 3)
        b.recycler.adapter = savedAdapter
        savedAdapter.items = favs
        updateEmpty(if (favs.isEmpty()) "هنوز چیزی ذخیره نکرده‌ای" else null)
    }

    private fun openFavDetails(f: com.vibecomics.app.core.FavItem) {
        val extra = try { JSONObject(f.extra) } catch (_: Throwable) { JSONObject() }
        val source = extra.optString("source", f.key.substringBefore(':', "mangadex"))
        val id = extra.optString("id", f.key.substringAfter(':', ""))
        if (id.isBlank()) { requireContext().toast("شناسه پیدا نشد"); return }
        startActivity(
            Intent(requireContext(), DetailsActivity::class.java)
                .putExtra("source", source)
                .putExtra("id", id)
        )
    }

    private fun confirmRemoveFav(f: com.vibecomics.app.core.FavItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("حذف از ذخیره‌ها؟")
            .setMessage(f.title)
            .setPositiveButton("حذف") { _, _ ->
                db.removeFavorite(f.key)
                showSaved()
                requireContext().toast("حذف شد")
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun showContinue() {
        val items = db.history(40).filter { it.kind == "online" }
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 1)
        b.recycler.adapter = continueAdapter
        continueAdapter.items = items.map { h ->
            com.vibecomics.app.core.ProgressItem(
                key = h.key, title = h.title, kind = "online",
                page = 0, pages = 0, chapterTitle = h.subtitle,
                extra = h.target, updated = h.updated
            )
        }
        updateEmpty(if (items.isEmpty()) "چیزی برای ادامه نیست" else null)
    }

    private fun updateEmpty(force: String? = null) {
        val msg = force ?: when {
            section == Section.SEARCH && lastResults.isEmpty() && (b.searchInput.text?.length ?: 0) >= 2 -> "نتیجه‌ای پیدا نشد"
            section == Section.SEARCH && (b.searchInput.text?.length ?: 0) < 2 -> "برای شروع، نام مانگا را بنویس"
            else -> null
        }
        b.empty.text = msg
        b.empty.visibility = if (msg != null) View.VISIBLE else View.GONE
    }

    // ---------------- navigation ----------------

    private fun openDetails(r: SearchResult) {
        val intent = Intent(requireContext(), DetailsActivity::class.java)
            .putExtra("source", r.source)
            .putExtra("id", r.id)
        startActivity(intent)
    }

    private fun resumeItem(p: com.vibecomics.app.core.ProgressItem) {
        try {
            val target = JSONObject(p.extra)
            val intent = Intent(requireContext(), ReaderActivity::class.java)
                .putExtra("target", target.toString())
            startActivity(intent)
        } catch (t: Throwable) {
            requireContext().toast("خطا در بازیابی ادامه مطالعه")
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
