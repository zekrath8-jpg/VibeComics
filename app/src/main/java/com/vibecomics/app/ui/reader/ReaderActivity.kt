package com.vibecomics.app.ui.reader

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.vibecomics.app.R
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.Entry
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.ReaderTarget
import com.vibecomics.app.core.logd
import com.vibecomics.app.core.sha1
import com.vibecomics.app.core.toast
import com.vibecomics.app.databinding.ActivityReaderBinding
import com.vibecomics.app.io.ImagePipeline
import com.vibecomics.app.io.OnlinePageSource
import com.vibecomics.app.io.PageSource
import com.vibecomics.app.io.PageSources
import com.vibecomics.app.io.ZoomableImageView
import com.vibecomics.app.net.Ocr
import com.vibecomics.app.sources.Sources
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class ReaderActivity : AppCompatActivity(), ReaderHost {

    private lateinit var b: ActivityReaderBinding
    private val db get() = Db.get(VibeApp.instance)

    override lateinit var pageSource: PageSource
    private var entry: Entry? = null
    private var target: ReaderTarget? = null

    private var pageCount = 0
    private var startPage = 0
    private var mode = Prefs.readerMode // 0 single, 1 double, 2 webtoon
    private var translateOn = false
    private var chromeVisible = true

    private lateinit var pagerAdapter: PagerAdapter
    private lateinit var webtoonAdapter: WebtoonAdapter
    private lateinit var webtoonManager: LinearLayoutManager

    private val visiblePages = HashMap<Int, ZoomableImageView>()
    private val bubblesByPage = HashMap<Int, List<com.vibecomics.app.core.Bubble>>()

    private val handler = Handler(Looper.getMainLooper())
    private var saveRunnable: Runnable? = null
    private val pagesVisited = HashSet<Int>()
    private var sessionStart = 0L
    private var destroyed = false

    override val enhanceLevel: Int get() = Prefs.enhancement
    override val readingRtl: Boolean get() = Prefs.readingRtl

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (Prefs.theme == "ios") R.style.Theme_VibeIOS else R.style.Theme_VibeGlass)
        super.onCreate(savedInstanceState)
        b = ActivityReaderBinding.inflate(layoutInflater)
        setContentView(b.root)

        immersive()
        sessionStart = System.currentTimeMillis()

        b.btnBack.setOnClickListener { finish() }
        b.btnPrev.setOnClickListener { goToPage(currentPage() - stepSize()) }
        b.btnNext.setOnClickListener { goToPage(currentPage() + stepSize()) }
        b.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) b.seekLabel.text = pageLabelText(p)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                sb?.let { goToPage(it.progress) }
            }
        })

        if (savedInstanceState == null) {
            val entryId = intent.getStringExtra("entry")
            val targetJson = intent.getStringExtra("target")
            val page = intent.getIntExtra("page", -1)
            when {
                targetJson != null -> {
                    target = ReaderTarget.fromJson(JSONObject(targetJson))
                    startPage = if (page >= 0) page else (target as ReaderTarget.Online).startPage
                    loadOnline(target as ReaderTarget.Online)
                }
                entryId != null -> {
                    startPage = page
                    loadLocal(entryId, page)
                }
                else -> { toast("محتوایی برای نمایش نیست"); finish(); return }
            }
        } else {
            // configuration changes are handled via manifest; state restore not needed
            finish()
        }
    }

    private fun immersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val ctrl = WindowInsetsControllerCompat(window, b.root)
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
        ctrl.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            .let { if (!Prefs.keepScreenOn) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // ---------------- loading ----------------

    private fun loadLocal(entryId: String, page: Int) {
        b.loading.visibility = View.VISIBLE
        b.loadingText.text = "در حال باز کردن…"
        lifecycleScope.launch {
            try {
                val e = withContext(Dispatchers.IO) { db.getEntry(entryId) }
                if (e == null) { toast("این مورد پیدا نشد"); finish(); return@launch }
                entry = e
                val src = withContext(Dispatchers.IO) {
                    PageSources.forLocal(applicationContext, e).also { it.prepare() }
                }
                pageSource = src
                if (src.pageCount == 0) { toast("صفحه‌ای پیدا نشد"); finish(); return@launch }
                var start = page
                if (start < 0) start = withContext(Dispatchers.IO) {
                    db.getProgress("local:$entryId")?.use {
                        if (it.moveToFirst()) it.getInt(it.getColumnIndexOrThrow("page")) else 0
                    } ?: 0
                }
                ready(start, e.title, "")
            } catch (t: Throwable) {
                logd("load local failed: $t")
                toast("خطا در باز کردن: ${t.message}")
                finish()
            }
        }
    }

    private fun loadOnline(t: ReaderTarget.Online) {
        b.loading.visibility = View.VISIBLE
        b.loadingText.text = "در حال دریافت صفحات آنلاین…"
        lifecycleScope.launch {
            try {
                val source = Sources.byId(t.source) ?: error("منبع ناموجود")
                val urls = withContext(Dispatchers.IO) { source.pages(t.chapterId) }
                if (urls.isEmpty()) { toast("صفحه‌ای دریافت نشد"); finish(); return@launch }
                pageSource = OnlinePageSource(t.chapterId, t.mangaTitle, urls)
                ready(t.startPage, t.mangaTitle, t.chapterTitle)
            } catch (t2: Throwable) {
                logd("load online failed: $t2")
                b.loading.visibility = View.GONE
                MaterialAlertDialogBuilder(this@ReaderActivity)
                    .setTitle("خطا در بارگذاری")
                    .setMessage("صفحات آنلاین دریافت نشدند.\n\n${t2.message ?: "اتصال خود را بررسی کنید (ضدفیلتر و پروکسی در تنظیمات)."}")
                    .setPositiveButton("تلاش مجدد") { _, _ -> loadOnline(t) }
                    .setNegativeButton("بازگشت") { _, _ -> finish() }
                    .setCancelable(false)
                    .show()
            }
        }
    }

    private fun ready(start: Int, title: String, subtitle: String) {
        pageCount = pageSource.pageCount
        b.loading.visibility = View.GONE
        b.title.text = title
        b.subtitle.text = subtitle.ifBlank {
            when (val t = target) {
                is ReaderTarget.Online -> t.chapterTitle
                else -> entry?.title ?: ""
            }
        }
        b.seek.max = (pageCount - 1).coerceAtLeast(0)

        setupMode()
        goToPage(start.coerceIn(0, pageCount - 1))
        updateChrome()
        scheduleSave()
    }

    private fun setupMode() {
        visiblePages.clear()
        bubblesByPage.clear()
        b.overlay.clear()

        when (mode) {
            2 -> {
                b.pager.visibility = View.GONE
                b.webtoon.visibility = View.VISIBLE
                webtoonAdapter = WebtoonAdapter(this)
                webtoonAdapter.pageCount = pageCount
                webtoonManager = LinearLayoutManager(this)
                b.webtoon.layoutManager = webtoonManager
                b.webtoon.adapter = webtoonAdapter
            }
            else -> {
                b.webtoon.visibility = View.GONE
                b.pager.visibility = View.VISIBLE
                pagerAdapter = PagerAdapter(this, pairMode = mode == 1)
                pagerAdapter.pageCount = pageCount
                b.pager.adapter = pagerAdapter
                b.pager.offscreenPageLimit = 1
                b.pager.layoutDirection =
                    if (readingRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                b.pager.registerOnPageChangeCallback(pageCallback)
            }
        }
    }

    private val pageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            updateChrome()
            scheduleSave()
            maybeAutoTranslateVisible()
        }
    }

    private fun stepSize() = if (mode == 1) 2 else 1

    private fun currentPage(): Int = when (mode) {
        2 -> webtoonManager.findFirstVisibleItemPosition().coerceAtLeast(0)
        else -> {
            val pos = b.pager.currentItem
            if (mode == 1) pos * 2 else pos
        }
    }

    private fun goToPage(page: Int) {
        if (pageCount == 0) return
        val p = page.coerceIn(0, pageCount - 1)
        when (mode) {
            2 -> b.webtoon.scrollToPosition(p)
            else -> b.pager.setCurrentItem(if (mode == 1) p / 2 else p, Prefs.pageAnimation)
        }
        pagesVisited.add(p)
        updateChrome()
        scheduleSave()
    }

    private fun pageLabelText(page: Int): String {
        val end = if (mode == 1 && page + 1 < pageCount) "–${page + 2}" else ""
        return "${page + 1}$end / $pageCount"
    }

    private fun updateChrome() {
        val page = currentPage()
        b.pageLabel.text = pageLabelText(page)
        b.seekLabel.text = "صفحه ${page + 1} از $pageCount"
        if (b.seek.progress != page) b.seek.progress = page
        // bookmark icon state
        val key = progressKey()
        val has = db.hasBookmark(key, page)
        invalidateMenu()
        updateOverlay()
    }

    private fun progressKey(): String = target?.progressKey() ?: "local:${entry?.id ?: ""}"

    // ---------------- chrome ----------------

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        val targetAlpha = if (chromeVisible) 1f else 0f
        b.topChrome.animate().alpha(targetAlpha).setDuration(180).start()
        b.bottomChrome.animate().alpha(targetAlpha).setDuration(180).start()
        b.topChrome.visibility = if (chromeVisible) View.VISIBLE else View.GONE
        b.bottomChrome.visibility = if (chromeVisible) View.VISIBLE else View.GONE
    }

    // ---------------- ReaderHost ----------------

    override fun onPageBound(index: Int, view: ZoomableImageView) {
        visiblePages[index] = view
        pagesVisited.add(index)
        if (translateOn && !bubblesByPage.containsKey(index)) computeBubbles(index)
        updateOverlay()
        updateChrome()
    }

    override fun onPageRecycled(index: Int) {
        visiblePages.remove(index)
        updateOverlay()
    }

    override fun onTap() = toggleChrome()

    override fun onOverScroll(delta: Float) {
        val forward = if (readingRtl) delta > 0 else delta < 0
        goToPage(currentPage() + if (forward) stepSize() else -stepSize())
    }

    override fun onScaleChanged() {
        b.overlay.invalidate()
    }

    override fun screenWidth(): Int = resources.displayMetrics.widthPixels

    // ---------------- translation ----------------

    private fun computeBubbles(index: Int) {
        b.translateSpinner.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) {
                    ImagePipeline.getBitmap(pageSource, index, screenWidth(), enhanceLevel)
                }
                if (bmp != null) {
                    val blocks = Ocr.recognize(bmp)
                    val bubbles = Ocr.toBubbles(blocks)
                    bubblesByPage[index] = bubbles
                    updateOverlay()
                }
            } catch (t: Throwable) {
                logd("translate page failed: $t")
            } finally {
                if (bubblesByPage.size >= visiblePages.size) b.translateSpinner.visibility = View.GONE
            }
        }
    }

    private fun maybeAutoTranslateVisible() {
        if (!translateOn) return
        for (i in visiblePages.keys) {
            if (!bubblesByPage.containsKey(i)) computeBubbles(i)
        }
    }

    private fun updateOverlay() {
        b.overlay.entries.clear()
        for ((idx, iv) in visiblePages) {
            bubblesByPage[idx]?.let { bubbles ->
                if (bubbles.isNotEmpty()) {
                    b.overlay.entries.add(com.vibecomics.app.io.TranslationOverlayView.Entry(iv, bubbles))
                }
            }
        }
        b.overlay.keyProvider = { blk ->
            sha1("${blk.block.left},${blk.block.top},${blk.block.text}")
        }
        b.overlay.invalidate()
    }

    private fun toggleTranslate() {
        translateOn = !translateOn
        if (translateOn) {
            toast("ترجمه روشن شد — در حال تحلیل صفحات…")
            for (i in visiblePages.keys) {
                if (!bubblesByPage.containsKey(i)) computeBubbles(i)
            }
        } else {
            b.overlay.clear()
            b.translateSpinner.visibility = View.GONE
        }
        invalidateMenu()
    }

    // ---------------- menu ----------------

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menuInflater.inflate(R.menu.menu_reader, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: android.view.Menu): Boolean {
        menu.findItem(R.id.action_bookmark)?.setIcon(
            if (db.hasBookmark(progressKey(), currentPage())) R.drawable.ic_bookmark_on
            else R.drawable.ic_bookmark
        )
        menu.findItem(R.id.action_translate)?.setIcon(
            if (translateOn) R.drawable.ic_bookmark_on else R.drawable.ic_translate
        )
        menu.findItem(R.id.action_enhance)?.isEnabled = true
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.action_bookmark -> toggleBookmark()
            R.id.action_bookmarks -> showBookmarks()
            R.id.action_translate -> toggleTranslate()
            R.id.action_enhance -> showEnhanceDialog()
            R.id.action_mode -> showModeDialog()
            R.id.action_more -> showMoreDialog()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun toggleBookmark() {
        val key = progressKey()
        val page = currentPage()
        if (db.hasBookmark(key, page)) {
            db.removeBookmark(key, page)
            toast("نشانک حذف شد")
        } else {
            db.addBookmark(key, page, b.title.text.toString())
            toast("نشانک ذخیره شد")
        }
        invalidateMenu()
    }

    private fun showBookmarks() {
        val marks = db.bookmarks(progressKey())
        if (marks.isEmpty()) { toast("نشانکی نداری"); return }
        val labels = marks.map { "صفحه ${it.page + 1}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("نشانک‌ها")
            .setItems(labels) { _, which -> goToPage(marks[which].page) }
            .setPositiveButton("بستن", null)
            .show()
    }

    private fun showEnhanceDialog() {
        val opts = arrayOf("خاموش", "ملایم", "متوسط", "قوی")
        MaterialAlertDialogBuilder(this)
            .setTitle("ترمیم کیفیت تصویر")
            .setSingleChoiceItems(opts, Prefs.enhancement) { d, which ->
                Prefs.enhancement = which
                ImagePipeline.releaseSource(pageSource)
                d.dismiss()
                setupMode()
                goToPage(currentPage())
                toast("سطح ${opts[which]}")
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun showModeDialog() {
        val opts = arrayOf("تک‌صفحه", "دو صفحه", "وب‌تون (عمودی)")
        MaterialAlertDialogBuilder(this)
            .setTitle("حالت نمایش")
            .setSingleChoiceItems(opts, mode) { d, which ->
                mode = which
                Prefs.readerMode = which
                d.dismiss()
                val page = currentPage()
                b.pager.unregisterOnPageChangeCallback(pageCallback)
                setupMode()
                goToPage(page)
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun showMoreDialog() {
        val items = arrayOf(
            "جهت خواندن: ${if (readingRtl) "راست‌به‌چپ (مانگا)" else "چپ‌به‌راست"}",
            "روشن ماندن صفحه: ${if (Prefs.keepScreenOn) "روشن" else "خاموش"}",
            "پیش‌بارگذاری صفحات بعد",
            "پاک‌کردن کش تصاویر",
            "اطلاعات صفحه"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("بیشتر")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        Prefs.readingRtl = !Prefs.readingRtl
                        setupMode(); goToPage(currentPage())
                        toast(if (Prefs.readingRtl) "راست‌به‌چپ" else "چپ‌به‌راست")
                    }
                    1 -> {
                        Prefs.keepScreenOn = !Prefs.keepScreenOn
                        if (Prefs.keepScreenOn) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    2 -> ImagePipeline.preload(pageSource, currentPage() + 1, currentPage() + 4, screenWidth(), enhanceLevel)
                    3 -> { ImagePipeline.clearDisk(); toast("کش پاک شد") }
                    4 -> MaterialAlertDialogBuilder(this)
                        .setTitle("اطلاعات")
                        .setMessage(
                            "منبع: ${target?.let { "آنلاین" } ?: "کتابخانه"}\n" +
                                "تعداد صفحات: $pageCount\n" +
                                "صفحه فعلی: ${currentPage() + 1}\n" +
                                "حالت: ${arrayOf("تک‌صفحه", "دو صفحه", "وب‌تون")[mode]}\n" +
                                "ترمیم: ${Prefs.enhancement}\n" +
                                "کش دیسک: ${ImagePipeline.diskSize() / (1024 * 1024)} مگابایت"
                        )
                        .setPositiveButton("باشه", null)
                        .show()
                }
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    // ---------------- progress & stats ----------------

    private fun scheduleSave() {
        saveRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { saveProgress() }
        saveRunnable = r
        handler.postDelayed(r, 900)
    }

    private fun saveProgress() {
        if (destroyed || pageCount == 0) return
        val page = currentPage()
        val key = progressKey()
        val title = b.title.text?.toString() ?: ""
        val subtitle = b.subtitle.text?.toString() ?: ""
        val targetJson = (target ?: entry?.let {
            ReaderTarget.Local(it.id, page)
        })?.toJson()?.toString() ?: "{}"
        try {
            db.setProgress(
                key, title,
                if (target != null) "online" else "local",
                page, pageCount, subtitle, targetJson
            )
            entry?.let { db.updateEntryProgress(it.id, page, pageCount) }
            if (target is ReaderTarget.Online) {
                val t = target as ReaderTarget.Online
                db.setHistory(
                    "online:${t.source}:${t.mangaId}",
                    ReaderTarget.Online(t.source, t.mangaId, t.chapterId, t.mangaTitle, t.chapterTitle, t.adult, page).toJson(),
                    t.mangaTitle, t.chapterTitle, "online"
                )
            }
        } catch (t: Throwable) { logd("save failed: $t") }
    }

    override fun onPause() {
        super.onPause()
        saveProgress()
    }

    override fun onDestroy() {
        destroyed = true
        saveRunnable?.let { handler.removeCallbacks(it) }
        saveProgress()
        try {
            val seconds = (System.currentTimeMillis() - sessionStart) / 1000
            val pages = pagesVisited.size
            if (seconds > 2 || pages > 1) {
                db.addDailyStat(pages, seconds)
                db.addComicStat(progressKey(), b.title.text?.toString() ?: "نامشخص", pages, seconds)
            }
        } catch (_: Throwable) {}
        try { ImagePipeline.releaseSource(pageSource) } catch (_: Throwable) {}
        super.onDestroy()
    }
}
