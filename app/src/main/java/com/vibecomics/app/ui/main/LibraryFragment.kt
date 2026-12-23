package com.vibecomics.app.ui.main

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.vibecomics.app.R
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.Entry
import com.vibecomics.app.core.ProgressItem
import com.vibecomics.app.core.formatCount
import com.vibecomics.app.core.sha1
import com.vibecomics.app.core.toast
import com.vibecomics.app.databinding.FragmentLibraryBinding
import com.vibecomics.app.ui.common.CollectionAdapter
import com.vibecomics.app.ui.common.ContinueAdapter
import com.vibecomics.app.ui.common.ComicAdapter
import com.vibecomics.app.ui.reader.ReaderActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryFragment : Fragment() {

    private var _b: FragmentLibraryBinding? = null
    private val b get() = _b!!
    private val db get() = Db.get(VibeApp.instance)

    private lateinit var comicAdapter: ComicAdapter
    private lateinit var continueAdapter: ContinueAdapter
    private lateinit var collectionAdapter: CollectionAdapter

    private enum class Mode { ALL, READING, CONTINUE, COLLECTIONS, COLLECTION_DETAIL, TREE }

    private var mode = Mode.ALL
    private var currentTree: Entry? = null
    private var currentCollection: Pair<Long, String>? = null
    private var query: String? = null
    private var searchOpen = false

    private val treePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) addTree(uri)
        }

    private val filesPicker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (!uris.isNullOrEmpty()) addFiles(uris)
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentLibraryBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        comicAdapter = ComicAdapter(::openComic, ::comicMenu)
        continueAdapter = ContinueAdapter(::resumeProgress)
        collectionAdapter = CollectionAdapter(::openCollection, ::collectionMenu)

        b.recycler.layoutManager = GridLayoutManager(requireContext(), 3)
        buildChips()

        b.btnAddFolder.setOnClickListener { pickFolder() }
        b.btnAddFiles.setOnClickListener { pickFiles() }
        b.btnEmptyFolder.setOnClickListener { pickFolder() }
        b.btnEmptyFiles.setOnClickListener { pickFiles() }

        val headerIcon = view.findViewById<android.widget.ImageButton>(R.id.btnAddFolder)
        // search toggle: long-press title area → show search box
        b.searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                mode = if (mode == Mode.TREE || mode == Mode.COLLECTION_DETAIL) mode else Mode.ALL
                reload()
            }
        })

        mode = Mode.ALL
        reload()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun toast(msg: String) {
        val c = context ?: return
        c.toast(msg)
    }

    private fun pickFolder() {
        try { treePicker.launch(null) } catch (t: Throwable) { toast("انتخاب پوشه در دسترس نیست") }
    }

    private fun pickFiles() {
        try {
            filesPicker.launch(
                arrayOf(
                    "application/vnd.comicbook+zip", "application/x-cbz",
                    "application/vnd.comicbook-rar", "application/x-cbr",
                    "application/pdf", "application/zip", "application/x-rar-compressed",
                    "image/*"
                )
            )
        } catch (t: Throwable) { toast("انتخاب فایل در دسترس نیست") }
    }

    // ---------------- chips ----------------

    private fun buildChips() {
        b.chips.removeAllViews()
        val labels = listOf(
            Mode.ALL to "همه",
            Mode.READING to "در حال مطالعه",
            Mode.CONTINUE to "ادامه مطالعه",
            Mode.COLLECTIONS to "مجموعه‌ها"
        )
        for ((m, label) in labels) {
            val tv = TextView(requireContext()).apply {
                text = label
                textSize = 13f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                val isActive = mode == m ||
                    (m == Mode.ALL && (mode == Mode.TREE || mode == Mode.COLLECTION_DETAIL))
                setBackgroundResource(if (isActive) R.drawable.bg_chip_active else R.drawable.bg_chip)
                setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (isActive) R.color.vibe_text else R.color.vibe_text_2
                    )
                )
                setOnClickListener {
                    when (m) {
                        Mode.ALL -> { mode = Mode.ALL; currentTree = null; currentCollection = null }
                        else -> { mode = m; currentTree = null; currentCollection = null }
                    }
                    if (m == Mode.ALL && searchOpen) query = null
                    reload()
                }
            }
            val lp = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(8)
            tv.layoutParams = lp
            b.chips.addView(tv)
        }
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density + 0.5f).toInt()

    // ---------------- loading ----------------

    private fun reload() {
        buildChips()
        val today = db.dailyStats(1).lastOrNull()
        b.headerStats.text = "امروز ${today?.pages ?: 0} صفحه • کل ${formatCount(db.totals().first)} صفحه"

        when (mode) {
            Mode.ALL -> {
                val comics = if (query != null) db.listComics(query = query)
                else {
                    val trees = db.listTrees()
                    val comics = db.listComics()
                    trees + comics
                }
                showGrid(comics)
            }
            Mode.READING -> {
                showGrid(db.listComics().filter { it.lastPage > 0 && it.pageCount > 0 && it.lastPage < it.pageCount - 1 })
            }
            Mode.CONTINUE -> {
                val items = db.recentProgress(30).filter { it.kind == "local" }
                showContinue(items)
            }
            Mode.COLLECTIONS -> showCollections()
            Mode.COLLECTION_DETAIL -> {
                val c = currentCollection ?: return showCollections()
                showGrid(db.collectionEntries(c.first))
            }
            Mode.TREE -> {
                val t = currentTree ?: return run { mode = Mode.ALL; reload() }
                showGrid(db.listComics(parent = t.id))
            }
        }
    }

    private fun showGrid(items: List<Entry>) {
        b.recycler.visibility = View.VISIBLE
        b.empty.visibility = if (items.isEmpty() && mode == Mode.ALL && query == null) View.VISIBLE else View.GONE
        b.recycler.adapter = comicAdapter
        (b.recycler.layoutManager as GridLayoutManager).spanCount = 3
        comicAdapter.items = items
        if (items.isEmpty() && mode != Mode.ALL) toast("خالی است")
    }

    private fun showContinue(items: List<ProgressItem>) {
        b.recycler.visibility = View.VISIBLE
        b.empty.visibility = View.GONE
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 1)
        b.recycler.adapter = continueAdapter
        continueAdapter.items = items
    }

    private fun showCollections() {
        b.recycler.visibility = View.VISIBLE
        b.empty.visibility = View.GONE
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 3)
        b.recycler.adapter = collectionAdapter
        collectionAdapter.items = db.listCollections()
        if (collectionAdapter.items.isEmpty()) {
            // offer creating one
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("مجموعه‌ای نداری")
                .setMessage("مجموعه بساز و کمیک‌هات را دسته‌بندی کن.")
                .setPositiveButton("ساخت مجموعه") { _, _ -> createCollection() }
                .setNegativeButton("بعداً", null)
                .show()
        }
    }

    // ---------------- interactions ----------------

    private fun openComic(e: Entry) {
        if (e.isTree) {
            currentTree = e
            mode = Mode.TREE
            reload()
            return
        }
        val intent = Intent(requireContext(), ReaderActivity::class.java)
            .putExtra("entry", e.id)
        startActivity(intent)
    }

    private fun resumeProgress(p: ProgressItem) {
        val entryId = p.key.removePrefix("local:")
        val intent = Intent(requireContext(), ReaderActivity::class.java)
            .putExtra("entry", entryId)
            .putExtra("page", p.page)
        startActivity(intent)
    }

    private fun comicMenu(e: Entry) {
        val options = if (e.isTree) {
            arrayOf("باز کردن", "حذف از کتابخانه")
        } else {
            arrayOf("ادامه مطالعه", "افزودن به مجموعه", "حذف از کتابخانه")
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(e.title)
            .setItems(options) { _, which ->
                when (options[which]) {
                    "باز کردن", "ادامه مطالعه" -> openComic(e)
                    "افزودن به مجموعه" -> addToCollection(e)
                    "حذف از کتابخانه" -> confirmDelete(e)
                }
            }
            .show()
    }

    private fun confirmDelete(e: Entry) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("حذف شود؟")
            .setMessage("«${e.title}» از کتابخانه حذف می‌شود. فایل‌های اصلی دست‌نخورده می‌مانند.")
            .setPositiveButton("حذف") { _, _ ->
                db.deleteEntry(e.id)
                toast("حذف شد")
                reload()
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun addToCollection(e: Entry) {
        val cols = db.listCollections()
        val names = cols.map { it.second }.toTypedArray() + "مجموعه جدید…"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("به کدام مجموعه؟")
            .setItems(names) { _, which ->
                if (which == cols.size) createCollection(e)
                else {
                    db.addToCollection(cols[which].first, e.id)
                    toast("اضافه شد")
                    reload()
                }
            }
            .show()
    }

    private fun createCollection(vararg withEntry: Entry) {
        val input = android.widget.EditText(requireContext()).apply {
            hint = "نام مجموعه"
            setTextColor(ContextCompat.getColor(context, R.color.vibe_text))
            setHintTextColor(ContextCompat.getColor(context, R.color.vibe_text_3))
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("مجموعه جدید")
            .setView(input)
            .setPositiveButton("ساخت") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "مجموعه بدون نام" }
                val id = db.createCollection(name)
                withEntry.forEach { db.addToCollection(id, it.id) }
                reload()
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun openCollection(c: Pair<Long, String>) {
        currentCollection = c
        mode = Mode.COLLECTION_DETAIL
        reload()
    }

    private fun collectionMenu(c: Pair<Long, String>) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(c.second)
            .setItems(arrayOf("باز کردن", "حذف مجموعه")) { _, which ->
                when (which) {
                    0 -> openCollection(c)
                    1 -> {
                        val path = requireContext().getDatabasePath("vibe.db")
                        android.database.sqlite.SQLiteDatabase.openDatabase(
                            path.absolutePath, null, 0
                        ).use { it.delete("collections", "id=?", arrayOf(c.first.toString())) }
                        reload()
                    }
                }
            }
            .show()
    }

    // ---------------- SAF import ----------------

    private fun addTree(uri: Uri) {
        try {
            contentResolverTake(uri)
        } catch (_: Throwable) {}
        val doc = DocumentFile.fromTreeUri(requireContext(), uri)
        val title = doc?.name ?: "پوشه سنجاق‌شده"
        val id = "tree:" + sha1(uri.toString())
        val entry = Entry(
            id = id, kind = "tree", uri = uri.toString(), title = title,
            added = System.currentTimeMillis(), lastPage = 0, pageCount = 0,
            parent = "", pinned = true
        )
        db.upsertEntry(entry)
        toast("در حال اسکن «$title» …")
        reload()
        viewLifecycleOwner.lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) { scanTree(entry) }
            toast("$added عنوان اضافه شد")
            reload()
        }
    }

    private fun contentResolverTake(uri: Uri) {
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        requireContext().contentResolver.takePersistableUriPermission(uri, flags)
    }

    private fun scanTree(root: Entry): Int {
        val ctx = requireContext().applicationContext
        val doc = DocumentFile.fromTreeUri(ctx, Uri.parse(root.uri)) ?: return 0
        var count = 0
        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 5 || count > 1500) return
            val children = try { dir.listFiles() } catch (t: Throwable) { return }
            val imageKids = children.count {
                it.isFile && (it.type ?: "").startsWith("image")
            }
            for (c in children) {
                if (count > 1500) return
                val name = c.name ?: continue
                val lower = name.lowercase()
                when {
                    c.isDirectory -> walk(c, depth + 1)
                    lower.endsWith(".cbz") || lower.endsWith(".zip") ||
                        lower.endsWith(".cbr") || lower.endsWith(".rar") ||
                        lower.endsWith(".pdf") -> {
                        db.upsertEntry(
                            Entry(
                                id = "file:" + sha1(c.uri.toString()),
                                kind = "comic", uri = c.uri.toString(), title = name,
                                added = System.currentTimeMillis(), lastPage = 0,
                                pageCount = 0, parent = root.id, pinned = false
                            )
                        )
                        count++
                    }
                    (c.type ?: "").startsWith("image") -> {
                        // multi-image folders are registered once after the loop;
                        // loose images at the root become their own comic entries
                        if (imageKids < 2 && depth == 0) {
                            db.upsertEntry(
                                Entry(
                                    id = "file:" + sha1(c.uri.toString()),
                                    kind = "comic", uri = c.uri.toString(), title = name,
                                    added = System.currentTimeMillis(), lastPage = 0,
                                    pageCount = 0, parent = root.id, pinned = false
                                )
                            )
                            count++
                        }
                    }
                }
            }
            // multi-image dir itself registered as one comic
            if (imageKids >= 2) {
                db.upsertEntry(
                    Entry(
                        id = "dir:" + sha1(dir.uri.toString()),
                        kind = "comic", uri = dir.uri.toString(),
                        title = dir.name ?: root.title,
                        added = System.currentTimeMillis(), lastPage = 0,
                        pageCount = 0, parent = root.id, pinned = false
                    )
                )
            }
        }
        walk(doc, 0)
        // count final
        return db.listComics(parent = root.id).size
    }

    private fun addFiles(uris: List<Uri>) {
        var n = 0
        for (uri in uris) {
            val name = queryDisplayName(uri) ?: uri.lastPathSegment ?: "فایل"
            db.upsertEntry(
                Entry(
                    id = "file:" + sha1(uri.toString()),
                    kind = "comic", uri = uri.toString(), title = name,
                    added = System.currentTimeMillis(), lastPage = 0,
                    pageCount = 0, parent = "", pinned = false
                )
            )
            n++
        }
        toast("$n فایل اضافه شد")
        reload()
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        requireContext().contentResolver.query(
            uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (_: Throwable) { null }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
