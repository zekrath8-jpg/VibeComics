package com.vibecomics.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.vibecomics.app.core.AppPrefs
import com.vibecomics.app.core.BgMode
import com.vibecomics.app.core.FilterMode
import com.vibecomics.app.core.FitMode
import com.vibecomics.app.core.L
import com.vibecomics.app.core.OcrScript
import com.vibecomics.app.core.QualityResource
import com.vibecomics.app.core.ReadLayout
import com.vibecomics.app.core.Str
import com.vibecomics.app.core.t
import com.vibecomics.app.data.Translator
import com.vibecomics.app.LocalApp
import com.vibecomics.app.ui.components.ChipFlow
import com.vibecomics.app.ui.components.SelectChip
import com.vibecomics.app.ui.theme.Accent
import com.vibecomics.app.ui.theme.AccentSoft
import com.vibecomics.app.ui.theme.BrandGradient
import com.vibecomics.app.ui.theme.Ink
import com.vibecomics.app.ui.theme.Line
import com.vibecomics.app.ui.theme.Muted
import kotlin.math.roundToInt

fun filterLabel(mode: FilterMode): L = when (mode) {
    FilterMode.NONE -> Str.filterNone
    FilterMode.SEPIA -> Str.filterSepia
    FilterMode.GRAY -> Str.filterGray
    FilterMode.INVERT -> Str.filterInvert
    FilterMode.WARM -> Str.filterWarm
    FilterMode.COOL -> Str.filterCool
    FilterMode.CONTRAST -> Str.filterContrast
}

fun bgLabel(mode: BgMode): L = when (mode) {
    BgMode.BLACK -> Str.bgBlack
    BgMode.CHARCOAL -> Str.bgCharcoal
    BgMode.WHITE -> Str.bgWhite
}

fun scriptLabel(script: OcrScript): L = when (script) {
    OcrScript.AUTO -> Str.scriptAuto
    OcrScript.LATIN -> Str.scriptLatin
    OcrScript.JAPANESE -> Str.scriptJapanese
    OcrScript.KOREAN -> Str.scriptKorean
    OcrScript.CHINESE -> Str.scriptChinese
}

fun targetLabel(code: String): L = when (code) {
    "fa" -> Str.langPersian
    "en" -> Str.langEnglish
    "ar" -> Str.langArabic
    "tr" -> Str.langTurkish
    "ja" -> Str.langJapanese
    "ko" -> Str.langKorean
    "zh-CN" -> Str.langChinese
    "ru" -> Str.langRussian
    "fr" -> Str.langFrench
    "de" -> Str.langGerman
    "es" -> Str.langSpanish
    "id" -> Str.langIndonesian
    else -> L(code, code)
}

@Composable
private fun GroupTitle(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 2.dp),
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 13.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(BrandGradient))
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = AccentSoft.copy(alpha = 0.92f),
        )
    }
}

@Composable
private fun GroupDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .height(1.dp)
            .background(Line)
    )
}

/** All reader tweaks. Shared by the in-reader bottom sheet and the Settings tab. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderSettingsPanel(prefs: AppPrefs, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val layout = prefs.layout
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupTitle(t(Str.readingMode))
        ChipFlow {
            SelectChip(t(Str.modeSingle), layout == ReadLayout.SINGLE, { prefs.setLayout(ReadLayout.SINGLE) })
            SelectChip(t(Str.modeDouble), layout == ReadLayout.DOUBLE, { prefs.setLayout(ReadLayout.DOUBLE) })
            SelectChip(t(Str.modeVertical), layout == ReadLayout.VERTICAL, { prefs.setLayout(ReadLayout.VERTICAL) })
        }

        if (layout != ReadLayout.VERTICAL) {
            GroupTitle(t(Str.direction))
            ChipFlow {
                SelectChip(t(Str.ltr), !prefs.rtl, { prefs.setRtl(false) })
                SelectChip(t(Str.rtl), prefs.rtl, { prefs.setRtl(true) })
            }

            GroupTitle(t(Str.fitMode))
            ChipFlow {
                SelectChip(t(Str.fitHeight), prefs.fit == FitMode.HEIGHT, { prefs.setFit(FitMode.HEIGHT) })
                SelectChip(t(Str.fitWidth), prefs.fit == FitMode.WIDTH, { prefs.setFit(FitMode.WIDTH) })
                SelectChip(t(Str.fitScreen), prefs.fit == FitMode.SCREEN, { prefs.setFit(FitMode.SCREEN) })
            }

            GroupTitle(t(Str.slideshow))
            SelectChip(t(Str.slideshow), prefs.autoNext, { prefs.setAutoNext(!prefs.autoNext) })
            Text(t(Str.slideshowHint), style = MaterialTheme.typography.labelSmall, color = Muted)
        }

        if (layout == ReadLayout.VERTICAL) {
            GroupTitle(t(Str.autoScroll))
            ChipFlow {
                SelectChip(t(Str.autoScroll), prefs.autoScroll, { prefs.setAutoScroll(!prefs.autoScroll) })
            }
            if (prefs.autoScroll) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Speed, null, tint = Muted, modifier = Modifier.size(18.dp))
                    Slider(
                        value = (prefs.autoScrollSpeed - 1) / 9f,
                        onValueChange = { prefs.setAutoScrollSpeed((it * 9f).roundToInt() + 1) },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        colors = vibeSliderColors(),
                    )
                    Text(
                        text = "${prefs.autoScrollSpeed}x",
                        style = MaterialTheme.typography.labelSmall,
                        color = Muted,
                        modifier = Modifier.width(30.dp),
                    )
                }
            }
        }

        GroupDivider()

        GroupTitle(t(Str.engineExtras))
        ChipFlow {
            SelectChip(t(Str.cropMargins), prefs.crop, { prefs.setCrop(!prefs.crop) })
            if (layout == ReadLayout.DOUBLE) {
                SelectChip(t(Str.coverAlone), prefs.coverAlone, { prefs.setCoverAlone(!prefs.coverAlone) })
            }
            SelectChip(t(Str.pageGaps), prefs.gaps, { prefs.setGaps(!prefs.gaps) })
            SelectChip(t(Str.autoHideUi), prefs.autoHide, { prefs.setAutoHide(!prefs.autoHide) })
            SelectChip(t(Str.prefetchLabel), prefs.prefetch, { prefs.setPrefetch(!prefs.prefetch) })
            SelectChip(t(Str.keepOn), prefs.keepOn, { prefs.setKeepOn(!prefs.keepOn) })
            SelectChip(t(Str.volumeKeys), prefs.volumeKeys, { prefs.setVolumeKeys(!prefs.volumeKeys) })
            SelectChip(t(Str.fullscreenLabel), prefs.fullscreen, { prefs.setFullscreen(!prefs.fullscreen) })
        }

        if (layout == ReadLayout.VERTICAL) {
            Text(t(Str.webtoonScrollHint), style = MaterialTheme.typography.labelSmall, color = Muted)
        }

        if (prefs.gaps && layout == ReadLayout.VERTICAL) {
            GroupTitle(t(Str.pageGap))
            ChipFlow {
                SelectChip(t(Str.gapNone), prefs.gapSize == 0, { prefs.setGapSize(0) })
                SelectChip(t(Str.gapSmall), prefs.gapSize == 1, { prefs.setGapSize(1) })
                SelectChip(t(Str.gapMedium), prefs.gapSize == 2, { prefs.setGapSize(2) })
                SelectChip(t(Str.gapLarge), prefs.gapSize == 3, { prefs.setGapSize(3) })
            }
        }

        GroupDivider()

        GroupTitle(t(Str.colorFilter))
        ChipFlow {
            FilterMode.values().forEach { mode ->
                SelectChip(t(filterLabel(mode)), prefs.filter == mode, { prefs.setFilter(mode) })
            }
        }

        GroupTitle(t(Str.brightness))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Brightness6, null, tint = Muted, modifier = Modifier.size(18.dp))
            Slider(
                value = prefs.brightness / 100f,
                onValueChange = { prefs.setBrightness((it * 100).roundToInt()) },
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = vibeSliderColors(),
            )
            Text(
                text = "${prefs.brightness}%",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
                modifier = Modifier.width(44.dp),
            )
        }

        GroupTitle(t(Str.contrast))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Contrast, null, tint = Muted, modifier = Modifier.size(18.dp))
            Slider(
                value = prefs.contrast / 100f,
                onValueChange = { prefs.setContrast((it * 100).roundToInt()) },
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = vibeSliderColors(),
            )
            Text(
                text = if (prefs.contrast == 50) "0" else "${prefs.contrast - 50}",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
                modifier = Modifier.width(44.dp),
            )
        }

        GroupTitle(t(Str.background))
        ChipFlow {
            BgMode.values().forEach { mode ->
                SelectChip(t(bgLabel(mode)), prefs.bg == mode, { prefs.setBg(mode) })
            }
        }

        GroupDivider()

        GroupTitle(t(Str.smartFeatures))
        ChipFlow {
            SelectChip(t(Str.imageQuality), prefs.qualityEnhance, { prefs.setQualityEnhance(!prefs.qualityEnhance) })
            SelectChip(t(Str.translateOcr), prefs.translateEnabled, { prefs.setTranslateEnabled(!prefs.translateEnabled) })
        }
        if (prefs.qualityEnhance) {
            ChipFlow {
                SelectChip(t(Str.qualityStd), prefs.qualityLevel == 1, { prefs.setQualityLevel(1) })
                SelectChip(t(Str.qualityHigh), prefs.qualityLevel == 2, { prefs.setQualityLevel(2) })
                SelectChip(t(Str.qualityUltra), prefs.qualityLevel == 3, { prefs.setQualityLevel(3) })
            }
            Text(t(Str.qualityResourceLabel), style = MaterialTheme.typography.labelMedium, color = Ink)
            ChipFlow {
                SelectChip(t(Str.resourceLow), prefs.qualityResource == QualityResource.LOW, {
                    prefs.setQualityResource(QualityResource.LOW)
                    app.syncEngineConfig()
                })
                SelectChip(t(Str.resourceBalanced), prefs.qualityResource == QualityResource.BALANCED, {
                    prefs.setQualityResource(QualityResource.BALANCED)
                    app.syncEngineConfig()
                })
                SelectChip(t(Str.resourceHigh), prefs.qualityResource == QualityResource.HIGH, {
                    prefs.setQualityResource(QualityResource.HIGH)
                    app.syncEngineConfig()
                })
            }
            Text(t(Str.resourceHint), style = MaterialTheme.typography.labelSmall, color = Muted)
            Text(t(Str.imageQualityHint2), style = MaterialTheme.typography.labelSmall, color = Muted)
        }
        if (prefs.translateEnabled) {
            Text(t(Str.translateInto), style = MaterialTheme.typography.labelMedium, color = Ink)
            ChipFlow {
                Translator.TARGETS.forEach { (code, _) ->
                    SelectChip(t(targetLabel(code)), prefs.translateTarget == code, { prefs.setTranslateTarget(code) })
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(t(Str.translateScript), style = MaterialTheme.typography.labelMedium, color = Ink)
            ChipFlow {
                OcrScript.entries.forEach { script ->
                    SelectChip(t(scriptLabel(script)), prefs.translateScript == script, { prefs.setTranslateScript(script) })
                }
            }
            Text(t(Str.translateAutoDetect), style = MaterialTheme.typography.labelSmall, color = Muted)
            Text(t(Str.translateSmartHint), style = MaterialTheme.typography.labelSmall, color = Muted)
            Text(t(Str.translateContextHint), style = MaterialTheme.typography.labelSmall, color = Muted)
        }
    }
}

@Composable
private fun vibeSliderColors() = SliderDefaults.colors(
    thumbColor = AccentSoft,
    activeTrackColor = Accent,
    inactiveTrackColor = Color.White.copy(alpha = 0.14f),
)

/** Convenience wrapper for settings screens outside the reader. */
@Composable
fun ReaderDefaultsBlock(prefs: AppPrefs, modifier: Modifier = Modifier) {
    ReaderSettingsPanel(prefs, modifier.fillMaxWidth())
}
