package com.vibecomics.app.ui.online

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibecomics.app.LocalApp
import com.vibecomics.app.core.FitMode
import com.vibecomics.app.core.Lang
import com.vibecomics.app.core.LocalLang
import com.vibecomics.app.core.Str
import com.vibecomics.app.core.t
import com.vibecomics.app.data.CropDetector
import com.vibecomics.app.data.DownloadStatus
import com.vibecomics.app.data.OnlineApi
import com.vibecomics.app.data.OnlineChapter
import com.vibecomics.app.data.OnlineImageCache
import com.vibecomics.app.data.OnlineManga
import com.vibecomics.app.data.OnlineRecent
import com.vibecomics.app.data.Translator
import com.vibecomics.app.data.TranslationPipeline
import com.vibecomics.app.ui.reader.ReaderRequest
import com.vibecomics.app.ui.components.GhostButton
import com.vibecomics.app.ui.components.GlassPanel
import com.vibecomics.app.ui.components.GradientButton
import com.vibecomics.app.ui.components.GradientText
import com.vibecomics.app.ui.components.IconTile
import com.vibecomics.app.ui.components.ScreenHeader
import com.vibecomics.app.ui.components.SelectChip
import com.vibecomics.app.ui.components.VibeSearchField
import com.vibecomics.app.ui.components.pressable
import com.vibecomics.app.ui.reader.TranslationOverlay
import com.vibecomics.app.ui.theme.Accent
import com.vibecomics.app.ui.theme.AccentDeep
import com.vibecomics.app.ui.theme.AccentSoft
import com.vibecomics.app.ui.theme.Amber
import com.vibecomics.app.ui.theme.Ice
import com.vibecomics.app.ui.theme.ThemeGlow
import com.vibecomics.app.ui.theme.Ink
import com.vibecomics.app.ui.theme.Line
import com.vibecomics.app.ui.theme.LineStrong
import com.vibecomics.app.ui.theme.Muted
import com.vibecomics.app.ui.theme.Surface1
import com.vibecomics.app.ui.theme.Surface2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Remote image with memory + disk cache and a soft loading placeholder. */
@Composable
fun RemoteImage(
    url: String?,
    sourceId: String = OnlineApi.SRC_MANGADEX,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    reqW: Int = 720,
) {
    val headers = remember(sourceId) { OnlineApi.imageHeaders(sourceId) }
    val bitmap by produceState<Bitmap?>(initialValue = url?.let { OnlineImageCache.peek(it) }, url) {
        value = if (url == null) null else OnlineImageCache.load(url, reqW, headers)
    }
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color(0xFF1A1D33), Color(0xFF090911)))
        ),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (url != null) {
            CircularProgressIndicator(color = AccentSoft, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun OnlineScreen(onOpenReader: (ReaderRequest) -> Unit = {}) {
    val store = LocalApp.current.online
    var manga by remember { mutableStateOf<OnlineManga?>(null) }
    var chapter by remember { mutableStateOf<OnlineChapter?>(null) }
    var chapters by remember { mutableStateOf<List<OnlineChapter>>(emptyList()) }

    val m = manga
    val ch = chapter
    when {
        m != null && ch != null -> OnlineReader(
            manga = m,
            chapter = ch,
            chapters = chapters,
            onBack = { chapter = null },
            onChapter = { next -> chapter = next },
            onChapters = { chapters = it },
        )
        m != null -> OnlineDetail(
            initial = m,
            onBack = { manga = null },
            onRead = { first, list ->
                chapters = list
                chapter = first
            },
        )
        else -> OnlineHome(
            onOpen = {
                store.recordViewed(it)
                chapters = emptyList()
                chapter = null
                manga = it
            },
            onContinue = { mangaItem, chItem ->
                chapters = emptyList()
                manga = mangaItem
                chapter = chItem
                store.saveProgress(mangaItem, chItem)
            },
            onOpenReader = onOpenReader,
        )
    }
}

// ---------------- Home / search / discovery ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineHome(
    onOpen: (OnlineManga) -> Unit,
    onContinue: (OnlineManga, OnlineChapter) -> Unit,
    onOpenReader: (ReaderRequest) -> Unit = {},
) {
    val app = LocalApp.current
    val store = app.online
    val prefs = app.prefs
    var input by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("popular") }
    var source by remember { mutableStateOf(OnlineApi.SRC_ALL) }
    // 18+ section: gated by an age check on the first visit, then remembered.
    var adult by remember { mutableStateOf(prefs.adultMode) }
    var adultSource by remember { mutableStateOf(OnlineApi.SRC_ADULT_ALL) }
    var askAge by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<OnlineManga>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var offset by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    var randomBusy by remember { mutableStateOf(false) }
    // v2.1 discovery extras
    var searchInSynopsis by remember { mutableStateOf(false) }
    var savedOnly by remember { mutableStateOf(false) }
    var genreFilter by remember { mutableStateOf<String?>(null) }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var minRating by remember { mutableStateOf<Float?>(null) }
    var yearFilter by remember { mutableStateOf<Int?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var downloadsOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val recents = store.recents
    val favorites = store.favorites
    val adultAllLabel = t(Str.adultAllSources)

    if (downloadsOpen) {
        DownloadsTab(onBack = { downloadsOpen = false }, onOpenReader = onOpenReader)
        return
    }

    LaunchedEffect(submitted, sort, source, reload, adult, adultSource, searchInSynopsis) {
        loading = true
        failed = false
        items = emptyList()
        offset = 0
        val mode = when {
            submitted.isNotBlank() && !searchInSynopsis -> "search"
            submitted.isBlank() && sort == "latest" -> "latest"
            else -> "popular"
        }
        val query = if (searchInSynopsis) "" else submitted
        val target = if (adult) adultSource else source
        val result = runCatching { OnlineApi.listManga(query, mode, 0, 24, target, adult) }
        if (result.isSuccess) {
            items = result.getOrDefault(emptyList())
            offset = items.size
            if (submitted.isNotBlank() && !searchInSynopsis) store.addSearch(submitted)
        } else {
            failed = true
        }
        loading = false
    }

    val favGenres = remember(favorites) {
        favorites.flatMap { it.tags }.filter { it.isNotBlank() }
            .groupingBy { it.lowercase() }.eachCount().entries
            .sortedByDescending { it.value }.map { it.key }.take(6)
    }
    val allGenres = remember(items, favorites) {
        (items.flatMap { it.tags } + favorites.flatMap { it.tags })
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .sorted()
            .take(36)
    }
    val allYears = remember(items) {
        items.mapNotNull { it.year }.distinct().sortedDescending()
    }
    val activeFilterCount = listOfNotNull(genreFilter, statusFilter, minRating, yearFilter).size
    val displayed = remember(items, favorites, savedOnly, sort, submitted, searchInSynopsis, genreFilter, statusFilter, minRating, yearFilter, favGenres) {
        var list = if (savedOnly) favorites else items
        if (searchInSynopsis && submitted.isNotBlank()) {
            val q = submitted.trim().lowercase()
            list = list.filter {
                it.title.lowercase().contains(q) ||
                    it.description.lowercase().contains(q) ||
                    it.tags.any { tag -> tag.lowercase().contains(q) }
            }
        }
        if (sort == "ongoing") list = list.filter { it.status.lowercase() == "ongoing" }
        if (sort == "completed") list = list.filter { it.status.lowercase() == "completed" }
        genreFilter?.let { g -> list = list.filter { m -> m.tags.any { it.equals(g, ignoreCase = true) } } }
        statusFilter?.let { s -> list = list.filter { it.status.equals(s, ignoreCase = true) } }
        minRating?.let { r -> list = list.filter { (it.rating ?: 0f) >= r } }
        yearFilter?.let { y -> list = list.filter { it.year == y } }
        when (sort) {
            "toprated" -> list.sortedByDescending { it.rating ?: 0f }
            "recommended" -> if (favGenres.isNotEmpty()) list.sortedByDescending { m -> m.tags.count { t -> favGenres.contains(t.lowercase()) } } else list
            else -> list
        }
    }
    val smartRecs = remember(items, favGenres) {
        if (favGenres.isEmpty()) emptyList()
        else items.filter { m -> m.tags.any { t -> favGenres.contains(t.lowercase()) } }.take(12)
    }

    fun loadMore() {
        if (loadingMore || loading) return
        loadingMore = true
        scope.launch {
            val mode = when {
                submitted.isNotBlank() && !searchInSynopsis -> "search"
                submitted.isBlank() && sort == "latest" -> "latest"
                else -> "popular"
            }
            val query = if (searchInSynopsis) "" else submitted
            val target = if (adult) adultSource else source
            val result = runCatching { OnlineApi.listManga(query, mode, offset, 24, target, adult) }
            result.getOrNull()?.let { more ->
                val known = items.map { "${it.sourceId}:${it.id}" }.toSet()
                val fresh = more.filter { "${it.sourceId}:${it.id}" !in known }
                items = items + fresh
                offset += 24
            }
            loadingMore = false
        }
    }

    fun surprise() {
        if (randomBusy) return
        randomBusy = true
        scope.launch {
            val pick = runCatching {
                val sourceId = if (adult) OnlineApi.adultSourceIds.random() else OnlineApi.sourceIds.random()
                val page = if (adult) 0 else Random.nextInt(0, 3) * 24
                val list = OnlineApi.listManga("", "popular", page, 24, sourceId, adult)
                list.randomOrNull()
            }.getOrNull()
            randomBusy = false
            if (pick != null) onOpen(pick)
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 116.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 114.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ScreenHeader(
                eyebrow = t(Str.appName),
                title = t(Str.explore),
                subtitle = t(Str.onlineSourcesHint),
                modifier = Modifier.padding(vertical = 2.dp),
            ) {
                AdultChip(
                    active = adult,
                    onClick = {
                        when {
                            adult -> {
                                prefs.setAdultMode(false)
                                adult = false
                            }
                            prefs.adultConfirmed -> {
                                prefs.setAdultMode(true)
                                adult = true
                            }
                            else -> askAge = true
                        }
                    },
                )
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            GlassPanel(
                shape = RoundedCornerShape(26.dp),
                padding = PaddingValues(14.dp),
                accentBorder = adult,
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VibeSearchField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = t(Str.searchOnline),
                            onIme = {
                                val q = input.trim()
                                submitted = q
                                if (q.length >= 2) store.addSearch(q)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(listOf(AccentDeep, Accent, AccentSoft)))
                                .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(16.dp))
                                .pressable(onClick = {
                                    val q = input.trim()
                                    submitted = q
                                    if (q.length >= 2) store.addSearch(q)
                                }, scaleDown = 0.93f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Explore, null, tint = Color.White, modifier = Modifier.size(21.dp))
                        }
                    }
                    if (submitted.isBlank() && store.searchHistory.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.History, null, tint = Muted, modifier = Modifier.size(14.dp))
                            store.searchHistory.take(8).forEach { q ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.05f))
                                        .border(1.dp, Line, RoundedCornerShape(50))
                                        .clickable {
                                            input = q
                                            submitted = q
                                        }
                                        .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(q, style = MaterialTheme.typography.labelSmall, color = Ink, maxLines = 1)
                                    Spacer(Modifier.width(3.dp))
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = t(Str.delete),
                                        tint = Muted,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { store.removeSearch(q) },
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SelectChip(t(Str.onlineLatest), submitted.isBlank() && sort == "latest" && !savedOnly, {
                            submitted = ""; input = ""; sort = "latest"; savedOnly = false
                        })
                        SelectChip(t(Str.onlinePopular), submitted.isBlank() && sort == "popular" && !savedOnly, {
                            submitted = ""; input = ""; sort = "popular"; savedOnly = false
                        })
                        SelectChip(t(Str.topRated), submitted.isBlank() && sort == "toprated" && !savedOnly, {
                            submitted = ""; input = ""; sort = "toprated"; savedOnly = false
                        })
                        SelectChip(t(Str.ongoing), submitted.isBlank() && sort == "ongoing" && !savedOnly, {
                            submitted = ""; input = ""; sort = "ongoing"; savedOnly = false
                        })
                        SelectChip(t(Str.completedTitle), submitted.isBlank() && sort == "completed" && !savedOnly, {
                            submitted = ""; input = ""; sort = "completed"; savedOnly = false
                        })
                        SelectChip(t(Str.recommended), submitted.isBlank() && sort == "recommended" && !savedOnly, {
                            submitted = ""; input = ""; sort = "recommended"; savedOnly = false
                        })
                        if (submitted.isNotBlank()) {
                            SelectChip(t(Str.onlineResults), true, {})
                        }
                        SelectChip(
                            text = if (randomBusy) t(Str.randomLoading) else t(Str.surpriseMe),
                            selected = false,
                            onClick = { surprise() },
                            icon = Icons.Rounded.Shuffle,
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SelectChip(
                            text = if (activeFilterCount > 0) "${t(Str.filters)} ($activeFilterCount)" else t(Str.filters),
                            selected = activeFilterCount > 0,
                            onClick = { showFilters = true },
                            icon = Icons.Rounded.FilterList,
                        )
                        SelectChip(t(Str.savedOnly), savedOnly, { savedOnly = !savedOnly })
                        SelectChip(t(Str.searchInSynopsis), searchInSynopsis, { searchInSynopsis = !searchInSynopsis })
                        SelectChip(t(Str.downloads), false, { downloadsOpen = true }, icon = Icons.Rounded.CloudDownload)
                        SelectChip(
                            text = t(Str.historyTitle),
                            selected = false,
                            onClick = { showHistory = true },
                            icon = Icons.Rounded.History,
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (adult) {
                            SelectChip(
                                text = adultAllLabel,
                                selected = adultSource == OnlineApi.SRC_ADULT_ALL,
                                onClick = { adultSource = OnlineApi.SRC_ADULT_ALL },
                            )
                            OnlineApi.adultSourceIds.forEach { id ->
                                SelectChip(OnlineApi.sourceName(id), adultSource == id, { adultSource = id })
                            }
                        } else {
                            SelectChip(t(Str.allSources), source == OnlineApi.SRC_ALL, { source = OnlineApi.SRC_ALL })
                            OnlineApi.sourceIds.forEach { id ->
                                SelectChip(OnlineApi.sourceName(id), source == id, { source = id })
                            }
                        }
                    }
                }
            }
        }

        if (adult) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Brush.linearGradient(listOf(Color(0x30FF4D6D), Color(0x0CFF4D6D))))
                        .border(1.dp, Color(0x55FF4D6D), RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "18+",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFFFF8FA3),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x33FF4D6D))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = t(Str.adultModeHint),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink.copy(alpha = 0.90f),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (recents.isNotEmpty() && submitted.isBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SectionTitle(t(Str.onlineContinue))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        recents.take(10).forEach { recent ->
                            ContinueCard(recent = recent, onClick = { onContinue(recent.toManga(), recent.toChapter()) })
                        }
                    }
                }
            }
        }

        if (favorites.isNotEmpty() && submitted.isBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SectionTitle(t(Str.onlineSaved))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        favorites.take(10).forEach { fav ->
                            SavedCard(
                                manga = fav,
                                onClick = { onOpen(fav) },
                                onRemove = { store.removeFavorite(fav.sourceId, fav.id) },
                            )
                        }
                    }
                }
            }
        }

        if (smartRecs.isNotEmpty() && submitted.isBlank() && !savedOnly && sort != "recommended") {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SectionTitle(t(Str.smartRecs))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        smartRecs.forEach { rec ->
                            SavedCard(manga = rec, onClick = { onOpen(rec) })
                        }
                    }
                }
            }
        }

        if (loading && !savedOnly) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = AccentSoft, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                        Text(t(Str.loading), style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Spacer(Modifier.height(14.dp))
                    // Static skeleton cards keep the layout calm while the catalog loads.
                    repeat(2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            repeat(3) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.70f)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Brush.verticalGradient(listOf(Color(0xFF171A2B), Color(0xFF0B0B14))))
                                            .border(1.dp, Line, RoundedCornerShape(18.dp))
                                    )
                                    Spacer(Modifier.height(7.dp))
                                    Box(Modifier.fillMaxWidth(0.8f).height(10.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.07f)))
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
        } else if (failed && !savedOnly) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                GlassPanel(padding = PaddingValues(6.dp)) {
                    OnlineError(onRetry = { reload++ }, adult = adult)
                }
            }
        } else if (displayed.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                GlassPanel(padding = PaddingValues(4.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp, horizontal = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IconTile(Icons.Rounded.Explore, AccentSoft, 54.dp)
                        Spacer(Modifier.height(12.dp))
                        val emptyTitle = if (activeFilterCount > 0) t(Str.noMatchingFilters) else t(Str.onlineEmpty)
                        val emptyBody = if (savedOnly) t(Str.favoritesEmpty) else t(Str.onlineEmptyBody)
                        Text(emptyTitle, style = MaterialTheme.typography.titleMedium, color = Ink, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                        Text(emptyBody, style = MaterialTheme.typography.bodySmall, color = Muted, textAlign = TextAlign.Center)
                    }
                }
            }
        } else {
            gridItems(displayed, key = { "${it.sourceId}:${it.id}" }) { manga ->
                OnlineCard(
                    manga = manga,
                    onClick = { onOpen(manga) },
                    recent = store.recents.firstOrNull { it.sourceId == manga.sourceId && it.mangaId == manga.id },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    if (loadingMore) {
                        CircularProgressIndicator(color = AccentSoft, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        GhostButton(text = t(Str.onlineLoadingMore), onClick = { loadMore() }, icon = Icons.Rounded.Refresh)
                    }
                }
            }
        }
    }

    if (askAge) {
        AlertDialog(
            onDismissRequest = { askAge = false },
            containerColor = Surface1,
            title = { Text(t(Str.adultGateTitle), color = Ink) },
            text = { Text(t(Str.adultGateBody), color = Ink.copy(alpha = 0.85f)) },
            confirmButton = {
                TextButton(onClick = {
                    prefs.setAdultConfirmed(true)
                    prefs.setAdultMode(true)
                    adult = true
                    askAge = false
                }) {
                    Text(t(Str.adultYes), color = AccentSoft)
                }
            },
            dismissButton = {
                TextButton(onClick = { askAge = false }) {
                    Text(t(Str.adultNo), color = Muted)
                }
            },
        )
    }

    if (showFilters) {
        AlertDialog(
            onDismissRequest = { showFilters = false },
            containerColor = Surface1,
            title = { Text(t(Str.filters), color = Ink) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(t(Str.filterGenre), style = MaterialTheme.typography.labelMedium, color = AccentSoft)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectChip(t(Str.allGenres), genreFilter == null, { genreFilter = null })
                        allGenres.forEach { g ->
                            SelectChip(g, genreFilter.equals(g, true), { genreFilter = g })
                        }
                    }
                    Text(t(Str.filterStatus), style = MaterialTheme.typography.labelMedium, color = AccentSoft)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectChip(t(Str.anyStatus), statusFilter == null, { statusFilter = null })
                        SelectChip(t(Str.statusOngoing), statusFilter == "ongoing", { statusFilter = "ongoing" })
                        SelectChip(t(Str.statusCompleted), statusFilter == "completed", { statusFilter = "completed" })
                        SelectChip(t(Str.statusHiatus), statusFilter == "hiatus", { statusFilter = "hiatus" })
                        SelectChip(t(Str.statusCancelled), statusFilter == "cancelled", { statusFilter = "cancelled" })
                    }
                    Text(t(Str.filterMinRating), style = MaterialTheme.typography.labelMedium, color = AccentSoft)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectChip(t(Str.minRatingAny), minRating == null, { minRating = null })
                        listOf(7f, 8f, 9f).forEach { r ->
                            SelectChip("${r.toInt()}+", minRating == r, { minRating = r })
                        }
                    }
                    if (allYears.isNotEmpty()) {
                        Text(t(Str.filterYear), style = MaterialTheme.typography.labelMedium, color = AccentSoft)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SelectChip(t(Str.allYears), yearFilter == null, { yearFilter = null })
                            allYears.take(14).forEach { y ->
                                SelectChip("$y", yearFilter == y, { yearFilter = y })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilters = false }) { Text(t(Str.applyFilters), color = AccentSoft) }
            },
            dismissButton = {
                TextButton(onClick = {
                    genreFilter = null
                    statusFilter = null
                    minRating = null
                    yearFilter = null
                }) { Text(t(Str.clearFilters), color = Muted) }
            },
        )
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            containerColor = Surface1,
            title = { Text(t(Str.historyTitle), color = Ink) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t(Str.searchHistory), style = MaterialTheme.typography.labelMedium, color = AccentSoft, modifier = Modifier.weight(1f))
                        if (store.searchHistory.isNotEmpty()) {
                            TextButton(onClick = { store.clearSearchHistory() }) { Text(t(Str.clearSearchHistory), color = Muted) }
                        }
                    }
                    store.searchHistory.forEach { q ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(q, color = Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { store.removeSearch(q) }) {
                                Icon(Icons.Rounded.Close, contentDescription = t(Str.delete), tint = Muted)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t(Str.viewHistory), style = MaterialTheme.typography.labelMedium, color = AccentSoft, modifier = Modifier.weight(1f))
                        if (store.viewed.isNotEmpty()) {
                            TextButton(onClick = { store.clearViewed() }) { Text(t(Str.clearViewHistory), color = Muted) }
                        }
                    }
                    store.viewed.take(30).forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.title, color = Ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { store.removeViewed(item.sourceId, item.id) }) {
                                Icon(Icons.Rounded.Close, contentDescription = t(Str.removeFromHistory), tint = Muted)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistory = false }) { Text(t(Str.ok), color = AccentSoft) }
            },
        )
    }
}

/** Small red "+18" chip that opens the age check and toggles the adult section. */
@Composable
private fun AdultChip(active: Boolean, onClick: () -> Unit) {
    val tint = Color(0xFFFF6B85)
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) tint.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (active) tint.copy(alpha = 0.80f) else LineStrong, RoundedCornerShape(14.dp))
            .pressable(onClick = onClick, scaleDown = 0.94f)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = t(Str.adultLabel),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = if (active) tint else Ink.copy(alpha = 0.86f),
        )
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 3.dp, height = 17.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(AccentSoft, AccentDeep)))
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SourceBadge(manga: OnlineManga) {
    val color = when (manga.sourceId) {
        OnlineApi.SRC_MANGADEX, OnlineApi.SRC_MANGADEX_18 -> AccentSoft
        OnlineApi.SRC_COMICK -> Amber
        OnlineApi.SRC_ASURA -> Ice
        OnlineApi.SRC_NHENTAI -> Color(0xFFFF7E92)
        else -> Ink
    }
    Text(
        text = manga.sourceName,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
        color = color,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.74f))
            .border(1.dp, color.copy(alpha = 0.48f), RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
private fun ContinueCard(recent: OnlineRecent, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(122.dp)
            .pressable(onClick = onClick, scaleDown = 0.96f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Accent.copy(alpha = 0.38f), RoundedCornerShape(18.dp)),
        ) {
            RemoteImage(url = recent.coverUrl, sourceId = recent.sourceId, modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = recent.chapterLabel,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = recent.title,
            style = MaterialTheme.typography.labelMedium,
            color = Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SavedCard(manga: OnlineManga, onClick: () -> Unit, onRemove: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .width(108.dp)
            .pressable(onClick = onClick, scaleDown = 0.96f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Line, RoundedCornerShape(18.dp)),
        ) {
            RemoteImage(url = manga.coverUrl, sourceId = manga.sourceId, modifier = Modifier.fillMaxSize())
            if (onRemove != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, LineStrong, CircleShape)
                        .clickable { onRemove() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = t(Str.removeFavoriteShort), tint = Ink, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = manga.title,
            style = MaterialTheme.typography.labelSmall,
            color = Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OnlineError(onRetry: () -> Unit, adult: Boolean = false) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 26.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconTile(Icons.Rounded.CloudOff, AccentSoft, 54.dp)
        Spacer(Modifier.height(12.dp))
        Text(t(Str.onlineOffline), style = MaterialTheme.typography.titleMedium, color = Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            text = t(Str.onlineOfflineBody),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            textAlign = TextAlign.Center,
        )
        if (adult) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = t(Str.adultOfflineHint),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(16.dp))
        GradientButton(text = t(Str.retry), onClick = onRetry, icon = Icons.Rounded.Refresh)
    }
}

@Composable
private fun OnlineCard(manga: OnlineManga, onClick: () -> Unit, recent: OnlineRecent? = null) {
    Column(modifier = Modifier.pressable(onClick = onClick, scaleDown = 0.96f)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, LineStrong, RoundedCornerShape(18.dp)),
        ) {
            RemoteImage(url = manga.coverUrl, sourceId = manga.sourceId, modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
            )
            Box(Modifier.align(Alignment.TopStart).padding(6.dp)) {
                SourceBadge(manga)
            }
            manga.rating?.let { rating ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.70f))
                        .border(1.dp, Amber.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = String.format(java.util.Locale.US, "★ %.1f", rating),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = Amber,
                        maxLines = 1,
                    )
                }
            }
            if (recent != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, AccentSoft.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = recent.chapterLabel.take(18),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = AccentSoft,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = manga.title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(manga.year?.toString(), manga.status.takeIf { it.isNotBlank() }?.let { statusText(it) })
            .joinToString(" · ")
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(1.dp))
            Text(text = meta, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------- Detail ----------------

@Composable
private fun OnlineDetail(
    initial: OnlineManga,
    onBack: () -> Unit,
    onRead: (OnlineChapter, List<OnlineChapter>) -> Unit,
) {
    val app = LocalApp.current
    val store = app.online
    val downloads = app.downloads
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val addedMsg = t(Str.favoriteAdded)
    val removedMsg = t(Str.favoriteRemoved)
    val queuedMsg = t(Str.downloadQueued)
    val allQueuedMsg = t(Str.downloadAllQueued)
    val downloadExistsMsg = t(Str.downloadExists)
    var manga by remember { mutableStateOf(initial) }
    var chapters by remember { mutableStateOf<List<OnlineChapter>>(emptyList()) }
    var descTranslated by remember { mutableStateOf<String?>(null) }
    var descBusy by remember { mutableStateOf(false) }
    var showTranslatedDesc by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val favorites = store.favorites
    val recents = store.recents
    val isFav = favorites.any { it.sourceId == manga.sourceId && it.id == manga.id }
    val recent = recents.firstOrNull { it.sourceId == initial.sourceId && it.mangaId == initial.id }
    BackHandler(onBack = onBack)

    LaunchedEffect(initial.sourceId, initial.id, reload) {
        loading = true
        failed = false
        val result = runCatching {
            val detail = OnlineApi.mangaDetail(initial)
            val list = OnlineApi.listChapters(initial.id, sourceId = initial.sourceId)
            detail to list
        }
        result.onSuccess { (detail, list) ->
            manga = detail
            chapters = list
        }.onFailure { failed = true }
        loading = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 110.dp),
    ) {
        item {
            Box(Modifier.fillMaxWidth().height(270.dp)) {
                RemoteImage(
                    url = manga.coverUrl,
                    sourceId = manga.sourceId,
                    modifier = Modifier.fillMaxSize().alpha(0.90f),
                    contentScale = ContentScale.Crop,
                    reqW = 512,
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.55f), Color(0x66030309), Color(0xFF030309)),
                            )
                        ),
                )
                Row(
                    modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = t(Str.goBack), tint = Ink)
                    }
                    Spacer(Modifier.weight(1f))
                    GlassIconButton(onClick = {
                        val added = store.toggleFavorite(manga)
                        android.widget.Toast.makeText(
                            context,
                            if (added) addedMsg else removedMsg,
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }) {
                        Icon(
                            imageVector = if (isFav) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = t(if (isFav) Str.removeFavorite else Str.addFavorite),
                            tint = if (isFav) AccentSoft else Ink,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        modifier = Modifier
                            .width(112.dp)
                            .height(160.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .border(1.dp, LineStrong, RoundedCornerShape(20.dp)),
                    ) {
                        RemoteImage(url = manga.coverUrl, sourceId = manga.sourceId, modifier = Modifier.fillMaxSize(), reqW = 512)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                        SourceBadge(manga)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = manga.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Ink,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (manga.authors.isNotEmpty()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = manga.authors.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(12.dp))
                FlowChips(
                    listOfNotNull(
                        manga.status.takeIf { it.isNotBlank() }?.let { statusText(it) },
                        manga.year?.let { "${t(Str.yearLabel)} $it" },
                        manga.rating?.let { String.format(java.util.Locale.US, "★ %.1f", it) },
                        manga.follows?.let { "${it} ${t(Str.followsLabel)}" },
                    )
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val startLabel = if (recent != null) "${t(Str.continueFrom)} ${recent.chapterLabel}" else t(Str.readNow)
                    GradientButton(
                        text = startLabel,
                        onClick = {
                            val target = recent?.toChapter() ?: chapters.firstOrNull() ?: return@GradientButton
                            store.saveProgress(manga, target)
                            onRead(target, chapters)
                        },
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.PlayArrow,
                        enabled = !loading && chapters.isNotEmpty(),
                    )
                    GlassIconButton(
                        onClick = {
                            val added = store.toggleFavorite(manga)
                            android.widget.Toast.makeText(
                                context,
                                if (added) addedMsg else removedMsg,
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                        size = 50.dp,
                    ) {
                        Icon(
                            imageVector = if (isFav) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = t(if (isFav) Str.removeFavorite else Str.addFavorite),
                            tint = if (isFav) AccentSoft else Ink,
                        )
                    }
                }
            }
        }
        if (manga.tags.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
                    SectionTitle(t(Str.tagsLabel))
                    Spacer(Modifier.height(8.dp))
                    FlowChips(manga.tags.take(12))
                }
            }
        }
        if (manga.description.isNotBlank()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
                    GlassPanel(padding = PaddingValues(14.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = t(Str.descriptionLabel),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentSoft,
                                    modifier = Modifier.weight(1f),
                                )
                                if (descTranslated != null) {
                                    SelectChip(
                                        text = t(if (showTranslatedDesc) Str.showOriginal else Str.showPersian),
                                        selected = showTranslatedDesc,
                                        onClick = { showTranslatedDesc = !showTranslatedDesc },
                                    )
                                } else {
                                    SelectChip(
                                        text = if (descBusy) t(Str.translatingDesc) else t(Str.translateDesc),
                                        selected = false,
                                        onClick = {
                                            if (!descBusy) {
                                                descBusy = true
                                                scope.launch {
                                                    val tr = runCatching { Translator.translate(manga.description, "fa", "auto") }.getOrNull()
                                                    descTranslated = tr
                                                    descBusy = false
                                                    showTranslatedDesc = true
                                                }
                                            }
                                        },
                                        icon = Icons.Rounded.Translate,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            val shown = if (descTranslated != null && showTranslatedDesc) descTranslated!! else manga.description
                            Text(shown.take(1600), style = MaterialTheme.typography.bodyMedium, color = Ink.copy(alpha = 0.88f))
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 18.dp)) {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = AccentSoft, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Text(t(Str.loading), style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                } else if (failed) {
                    OnlineError(onRetry = { reload++ }, adult = initial.sourceId == OnlineApi.SRC_NHENTAI || initial.sourceId == OnlineApi.SRC_MANGADEX_18)
                } else if (chapters.isEmpty()) {
                    Text(t(Str.noTranslations), style = MaterialTheme.typography.bodySmall, color = Muted)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(t(Str.chapterList), modifier = Modifier.weight(1f))
                        GhostButton(
                            text = t(Str.downloadAll),
                            onClick = {
                                downloads.enqueueAll(manga, chapters)
                                android.widget.Toast.makeText(context, allQueuedMsg, android.widget.Toast.LENGTH_SHORT).show()
                            },
                            icon = Icons.Rounded.CloudDownload,
                        )
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Accent.copy(alpha = 0.14f))
                                .border(1.dp, Accent.copy(alpha = 0.28f), RoundedCornerShape(50))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text("${chapters.size}", style = MaterialTheme.typography.labelSmall, color = AccentSoft)
                        }
                    }
                }
            }
        }
        if (!loading && chapters.isNotEmpty()) {
            itemsIndexed(chapters, key = { index, c -> "${c.id}:$index" }) { _, chapter ->
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    val did = downloads.idFor(manga.sourceId, manga.id, chapter.id)
                    val dTask = downloads.task(did)
                    ChapterRow(
                        chapter = chapter,
                        reading = recent?.chapterId == chapter.id,
                        downloaded = dTask?.status == DownloadStatus.DONE,
                        onDownload = {
                            if (dTask == null) {
                                downloads.enqueue(manga, chapter)
                                android.widget.Toast.makeText(context, queuedMsg, android.widget.Toast.LENGTH_SHORT).show()
                            } else if (dTask.status == DownloadStatus.FAILED) {
                                downloads.retry(did)
                            } else {
                                android.widget.Toast.makeText(context, downloadExistsMsg, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClick = {
                            store.saveProgress(manga, chapter)
                            onRead(chapter, chapters)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassIconButton(
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 42.dp,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .pressable(onClick = onClick, scaleDown = 0.92f)
            .clip(RoundedCornerShape(15.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .border(1.dp, LineStrong, RoundedCornerShape(15.dp)),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowChips(items: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Line, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun statusText(status: String): String = when (status.lowercase()) {
    "ongoing" -> "● ${t(Str.statusOngoing)}"
    "completed" -> "✓ ${t(Str.statusCompleted)}"
    "hiatus" -> "❚❚ ${t(Str.statusHiatus)}"
    "cancelled" -> "✕ ${t(Str.statusCancelled)}"
    else -> status
}

@Composable
private fun ChapterRow(
    chapter: OnlineChapter,
    reading: Boolean,
    onClick: () -> Unit,
    downloaded: Boolean = false,
    onDownload: (() -> Unit)? = null,
) {
    val isNhentai = chapter.sourceId == OnlineApi.SRC_NHENTAI
    val title = if (isNhentai) chapter.title else if (chapter.title.isNotBlank()) "Ch. ${chapter.number} · ${chapter.title}" else "Ch. ${chapter.number}"
    val sub = if (isNhentai) {
        listOfNotNull(
            if (chapter.pages > 0) "${chapter.pages} ${t(Str.weeklyPages)}" else null,
            chapter.group.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    } else {
        listOf(
            chapter.lang.uppercase(),
            if (chapter.pages > 0) "${chapter.pages} ${t(Str.weeklyPages)}" else "",
            chapter.group,
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, scaleDown = 0.98f)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (reading) Brush.linearGradient(listOf(Accent.copy(alpha = 0.22f), Accent.copy(alpha = 0.08f)))
                else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.025f)))
            )
            .border(1.dp, if (reading) Accent.copy(alpha = 0.45f) else Line, RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(if (reading) Brush.linearGradient(listOf(AccentDeep, Accent)) else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f)))),
            contentAlignment = Alignment.Center,
        ) {
            if (isNhentai) {
                Icon(Icons.Rounded.Star, null, tint = if (reading) Color.White else AccentSoft, modifier = Modifier.size(18.dp))
            } else {
                Text(
                    text = chapter.number.ifBlank { "?" },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (reading) Color.White else Ink,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(sub, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onDownload != null) {
            IconButton(onClick = onDownload) {
                Icon(
                    imageVector = if (downloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                    contentDescription = t(Str.downloadChapter),
                    tint = if (downloaded) AccentSoft else Ink.copy(alpha = 0.85f),
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = AccentSoft.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
    }
}

// ---------------- Online reader ----------------

@Composable
private fun OnlineReader(
    manga: OnlineManga,
    chapter: OnlineChapter,
    chapters: List<OnlineChapter>,
    onBack: () -> Unit,
    onChapter: (OnlineChapter) -> Unit,
    onChapters: (List<OnlineChapter>) -> Unit,
) {
    val app = LocalApp.current
    val store = app.online
    val prefs = app.prefs
    var pages by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var chrome by remember { mutableStateOf(true) }
    var currentIndex by remember { mutableIntStateOf(0) }
    // Same translate toggle as the local reader, so online chapters can be translated too.
    var translate by remember { mutableStateOf(prefs.translateEnabled) }
    val listState: LazyListState = remember(chapter.id) { LazyListState() }
    val scope = rememberCoroutineScope()
    val headers = remember(manga.sourceId) { OnlineApi.imageHeaders(manga.sourceId) }
    BackHandler(onBack = onBack)

    // Load chapter list in the background when we jumped straight into a chapter (continue reading).
    LaunchedEffect(manga.sourceId, manga.id) {
        if (chapters.isEmpty()) {
            runCatching { OnlineApi.listChapters(manga.id, sourceId = manga.sourceId) }
                .getOrNull()?.takeIf { it.isNotEmpty() }?.let(onChapters)
        }
    }

    LaunchedEffect(chapter.id, reload) {
        loading = true
        failed = false
        pages = emptyList()
        val result = runCatching { OnlineApi.chapterPageUrls(chapter.id, chapter.sourceId) }
        result.onSuccess { pages = it }.onFailure { failed = true }
        loading = false
        if (result.isSuccess) store.saveProgress(manga, chapter)
    }

    // Auto-hide the controls after a few seconds of reading.
    LaunchedEffect(chrome, chapter.id) {
        if (chrome) {
            delay(4000)
            chrome = false
        }
    }

    // Track current page and preload the next pages in the background for buttery scrolling.
    LaunchedEffect(listState, pages) {
        if (pages.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }.collect { first ->
            currentIndex = first.coerceIn(0, pages.size - 1)
            for (i in first..(first + 3)) {
                if (i in pages.indices) {
                    scope.launch(Dispatchers.IO) { OnlineImageCache.load(pages[i], 1080, headers) }
                }
            }
        }
    }

    val index = chapters.indexOfFirst { it.id == chapter.id }
    val prev = if (index > 0) chapters[index - 1] else null
    val next = if (index >= 0 && index < chapters.lastIndex) chapters[index + 1] else null

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (loading) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = AccentSoft, strokeWidth = 3.dp)
                Spacer(Modifier.height(12.dp))
                Text(t(Str.onlinePages), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        } else if (failed) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    OnlineError(onRetry = { reload++ }, adult = manga.sourceId == OnlineApi.SRC_NHENTAI || manga.sourceId == OnlineApi.SRC_MANGADEX_18)
                    GhostButton(text = t(Str.goBack), onClick = onBack)
                }
            }
        } else if (pages.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(t(Str.onlineNoPages), style = MaterialTheme.typography.titleMedium, color = Ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    GhostButton(text = t(Str.goBack), onClick = onBack)
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 62.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(pages, key = { i, url -> "$i:$url" }) { _, url ->
                    RemotePage(
                        url = url,
                        sourceId = manga.sourceId,
                        translate = translate,
                        onTap = { chrome = !chrome },
                    )
                }
            }
        }

        if (!loading && pages.isNotEmpty()) {
            val progress by remember(pages) {
                derivedStateOf {
                    ((currentIndex + 1).toFloat() / pages.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.dp)
                        .background(Brush.horizontalGradient(listOf(AccentDeep, Accent, AccentSoft))),
                )
            }
        }

        // Top bar
        AnimatedVisibility(
            visible = chrome,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.94f), Color.Black.copy(alpha = 0.55f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(onClick = onBack, size = 40.dp) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = t(Str.goBack), tint = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = manga.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (chapter.sourceId == OnlineApi.SRC_NHENTAI) chapter.label else chapter.label,
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    onClick = {
                        translate = !translate
                        prefs.setTranslateEnabled(translate)
                    },
                    size = 40.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = t(Str.onlineTranslate),
                        tint = if (translate) AccentSoft else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (pages.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${currentIndex + 1}/${pages.size}",
                        color = AccentSoft,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.5f))
                            .border(1.dp, LineStrong, RoundedCornerShape(50))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
        }

        // Bottom chapter navigation
        AnimatedVisibility(
            visible = chrome,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.95f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OnlineNavButton(
                    icon = Icons.Rounded.ChevronLeft,
                    label = t(Str.prevChapter),
                    enabled = prev != null,
                    modifier = Modifier.weight(1f),
                    onClick = { if (prev != null) onChapter(prev) },
                )
                OnlineNavButton(
                    icon = Icons.Rounded.ChevronRight,
                    label = t(Str.nextChapter),
                    enabled = next != null,
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = { if (next != null) onChapter(next) },
                )
            }
        }
    }
}

@Composable
private fun RemotePage(url: String, sourceId: String, translate: Boolean, onTap: () -> Unit) {
    val headers = remember(sourceId) { OnlineApi.imageHeaders(sourceId) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    val bitmap by produceState<Bitmap?>(initialValue = OnlineImageCache.peek(url), url, attempt) {
        if (attempt > 0) OnlineImageCache.clearFailed(url)
        value = OnlineImageCache.load(url, 1080, headers)
    }
    val bmp = bitmap
    val interaction = remember { MutableInteractionSource() }
    val failed = bmp == null && OnlineImageCache.recentlyFailed(url)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (bmp != null && !bmp.isRecycled && bmp.height > 0) {
                    Modifier.aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                } else {
                    Modifier.aspectRatio(0.7f)
                }
            )
            .background(Color.Black)
            .clickable(interactionSource = interaction, indication = null, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize(),
            )
            if (translate) {
                RemoteTranslation(url = url, bmp = bmp)
            }
        } else if (failed) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IconTile(Icons.Rounded.Refresh, AccentSoft, 46.dp)
                Spacer(Modifier.height(8.dp))
                Text(t(Str.onlineImageRetry), color = Ink, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                GhostButton(text = t(Str.retry), onClick = { attempt++ })
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = AccentSoft, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** OCR + in-place translation for one online page, drawn exactly over the original text. */
@Composable
private fun RemoteTranslation(url: String, bmp: Bitmap) {
    val prefs = LocalApp.current.prefs
    val script = prefs.translateScript
    val target = prefs.translateTarget
    val key = remember(url, bmp.width, bmp.height, script, target) {
        TranslationPipeline.cacheKey(url, 0, bmp.width, bmp.height, script, target)
    }
    val cached = remember(key) { TranslationPipeline.cached(key) }
    var bubbles by remember(key) { mutableStateOf(cached.orEmpty()) }
    var busy by remember(key) { mutableStateOf(cached == null) }
    LaunchedEffect(key) {
        if (cached != null) {
            bubbles = cached
            busy = false
            return@LaunchedEffect
        }
        busy = true
        bubbles = runCatching { TranslationPipeline.translatePage(bmp, key, script, target) }.getOrDefault(emptyList())
        busy = false
    }
    Box(Modifier.fillMaxSize()) {
        TranslationOverlay(
            bubbles = bubbles,
            bmpW = bmp.width,
            bmpH = bmp.height,
            crop = CropDetector.FULL,
            fit = FitMode.WIDTH,
            modifier = Modifier.matchParentSize(),
        )
        if (busy) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, LineStrong, RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 1.5.dp, modifier = Modifier.size(11.dp))
                Spacer(Modifier.width(6.dp))
                Text(t(Str.translating), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun OnlineNavButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .then(
                if (primary && enabled) Modifier.background(Brush.linearGradient(listOf(AccentDeep, Accent, AccentSoft)))
                else Modifier.background(Color.White.copy(alpha = 0.08f))
            )
            .border(1.dp, if (enabled) Color.White.copy(alpha = 0.18f) else Line, shape)
            .pressable(onClick = onClick, enabled = enabled, scaleDown = 0.96f)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.3f),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
