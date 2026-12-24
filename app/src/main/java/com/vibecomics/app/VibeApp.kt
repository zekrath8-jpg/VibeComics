package com.vibecomics.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.vibecomics.app.core.Str
import com.vibecomics.app.core.t
import com.vibecomics.app.ui.OnboardingScreen
import com.vibecomics.app.ui.browser.BrowserScreen
import com.vibecomics.app.ui.components.AuroraBackground
import com.vibecomics.app.ui.components.pressable
import com.vibecomics.app.ui.home.HomeScreen
import com.vibecomics.app.ui.lock.LockScreen
import com.vibecomics.app.ui.notes.NotebooksScreen
import com.vibecomics.app.ui.online.OnlineScreen
import com.vibecomics.app.ui.reader.ReaderRequest
import com.vibecomics.app.ui.reader.ReaderScreen
import com.vibecomics.app.ui.settings.SettingsScreen
import com.vibecomics.app.ui.stats.StatsScreen
import com.vibecomics.app.ui.theme.Accent
import com.vibecomics.app.ui.theme.AccentDeep
import com.vibecomics.app.ui.theme.AccentSoft
import com.vibecomics.app.ui.theme.Ink
import com.vibecomics.app.ui.theme.Line
import com.vibecomics.app.ui.theme.LineStrong
import com.vibecomics.app.ui.theme.Muted
import com.vibecomics.app.ui.theme.Surface1

@Composable
fun VibeApp() {
    val app = LocalApp.current
    val prefs = app.prefs
    var request by remember { mutableStateOf<ReaderRequest?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var pendingFolder by remember { mutableStateOf<String?>(null) }
    var pendingCollection by remember { mutableStateOf<String?>(null) }

    // App lock: starts locked on cold start and locks again when the app leaves the foreground.
    var unlocked by remember { mutableStateOf(!prefs.lockEnabled) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, prefs.lockEnabled, prefs.lockOnBackground) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && prefs.lockEnabled && prefs.lockOnBackground) {
                unlocked = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (prefs.lockEnabled && !unlocked) {
        LockScreen(onUnlocked = { unlocked = true })
        return
    }

    val openReader: (String, com.vibecomics.app.core.ComicKind, Int?, String?) -> Unit = { path, kind, startPage, startName ->
        request = ReaderRequest(path, kind, startPage, startName)
    }

    val active = request
    if (active != null) {
        ReaderScreen(
            request = active,
            onBack = { request = null },
            onOpenReader = { request = it },
        )
        return
    }

    if (!prefs.onboarded) {
        OnboardingScreen(onDone = { prefs.completeOnboarding() })
        return
    }

    BackHandler(enabled = tab != 0) { tab = 0 }

    AuroraBackground {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = { VibeBottomBar(tab = tab, onSelect = { tab = it }) },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val forward = targetState > initialState
                        (fadeIn(tween(240)) + slideInHorizontally(tween(300)) { if (forward) it / 16 else -it / 16 }) togetherWith
                            (fadeOut(tween(140)) + slideOutHorizontally(tween(200)) { if (forward) -it / 16 else it / 16 })
                    },
                    label = "tabContent",
                ) { currentTab ->
                    when (currentTab) {
                        0 -> HomeScreen(
                            onOpenReader = openReader,
                            onGoFiles = { tab = 1 },
                            onOpenSettings = { tab = 2 },
                            onOpenStats = { tab = 3 },
                            onOpenFolder = { path ->
                                pendingFolder = path
                                pendingCollection = null
                                tab = 1
                            },
                            onOpenCollection = { id ->
                                pendingCollection = id
                                pendingFolder = null
                                tab = 1
                            },
                        )
                        1 -> BrowserScreen(
                            onOpenReader = openReader,
                            onGoSettings = { tab = 2 },
                            openFolderRequest = pendingFolder,
                            onFolderRequestConsumed = { pendingFolder = null },
                            openCollectionRequest = pendingCollection,
                            onCollectionRequestConsumed = { pendingCollection = null },
                        )
                        2 -> SettingsScreen()
                        3 -> StatsScreen(onOpenReader = openReader)
                        5 -> NotebooksScreen()
                        else -> OnlineScreen(onOpenReader = { request = it })
                    }
                }
            }
        }
    }
}

@Composable
private fun VibeBottomBar(tab: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        Triple(Str.library, Icons.Rounded.AutoStories, 0),
        Triple(Str.files, Icons.Rounded.Folder, 1),
        Triple(Str.explore, Icons.Rounded.Explore, 4),
        Triple(Str.notebooks, Icons.Rounded.MenuBook, 5),
        Triple(Str.stats, Icons.Rounded.Insights, 3),
        Triple(Str.settings, Icons.Rounded.Tune, 2),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(34.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFA161624), Color(0xFA08080F))))
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(AccentSoft.copy(alpha = 0.45f), LineStrong, Line, Color.Transparent)),
                    RoundedCornerShape(34.dp),
                )
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items.forEach { (label, icon, index) ->
                val selected = tab == index
                val alpha by animateFloatAsState(if (selected) 1f else 0f, tween(240), label = "tabBg")
                val glow by animateFloatAsState(if (selected) 1f else 0f, tween(320), label = "tabGlow")
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .pressable(onClick = { onSelect(index) }, scaleDown = 0.92f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Accent.copy(alpha = 0.34f * alpha),
                                    AccentDeep.copy(alpha = 0.16f * alpha),
                                    Color.Transparent,
                                )
                            )
                        )
                        .border(
                            1.dp,
                            AccentSoft.copy(alpha = 0.40f * alpha),
                            RoundedCornerShape(28.dp),
                        )
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val iconScale by animateFloatAsState(if (selected) 1.14f else 1f, tween(240), label = "tabIcon")
                    Icon(
                        imageVector = icon,
                        contentDescription = t(label),
                        tint = if (selected) AccentSoft else Muted,
                        modifier = Modifier.size(21.dp).graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    )
                    Spacer(Modifier.size(3.dp))
                    Text(
                        text = t(label),
                        color = if (selected) Ink else Muted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                    Spacer(Modifier.size(3.dp))
                    Box(
                        Modifier
                            .size(width = 14.dp, height = 2.dp)
                            .clip(CircleShape)
                            .background(Accent.copy(alpha = glow)),
                    )
                }
            }
        }
    }
}
