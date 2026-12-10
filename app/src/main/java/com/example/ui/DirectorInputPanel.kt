package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.TitleCardAccentTheme
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TerracottaSecondary
import com.example.viewmodel.AiDirectorState
import com.example.viewmodel.InputMode
import com.example.viewmodel.StudioUiState
import kotlin.math.roundToInt

@Composable
fun DirectorInputPanel(
    state: StudioUiState,
    directorJsonPreview: String,
    onSetInputMode: (InputMode) -> Unit,
    onPickAudioFile: () -> Unit,
    onToggleJsonPreview: () -> Unit,
    onClearUploadedAudio: () -> Unit,
    onToggleOpeningDisclaimer: () -> Unit,
    onToggleTitleCard: () -> Unit,
    onUpdateTitleCardPresentsLine: (String) -> Unit,
    onUpdateTitleCardMainTitle: (String) -> Unit,
    onUpdateTitleCardSubtitle: (String) -> Unit,
    onUpdateTitleCardDurationSec: (Float) -> Unit,
    onSelectTitleCardAccentTheme: (TitleCardAccentTheme) -> Unit,
    onPreviewTitleCard: () -> Unit,
    onUpdateDisclaimerText: (String) -> Unit,
    onResetDisclaimerText: () -> Unit,
    onToggleChannelWatermark: () -> Unit,
    onUpdateChannelWatermarkText: (String) -> Unit,
    onPickChannelLogoPng: () -> Unit,
    onClearChannelLogoPng: () -> Unit,
    onPickIntroMusic: () -> Unit,
    onClearIntroMusic: () -> Unit,
    onPreviewIntro: () -> Unit,
    onToggleBrandedOutro: () -> Unit,
    onPreviewBrandedOutro: () -> Unit,
    onUpdateFullBuildScript: (String) -> Unit,
    onClearBuildScript: () -> Unit,
    onPickProductionDirectorJson: () -> Unit,
    onUpdateProductionDirectorJson: (String) -> Unit,
    onClearProductionDirectorJson: () -> Unit,
    onBuildAndSyncProductionPack: () -> Unit,
    onExportFullProductionPack: () -> Unit,
    onToggleSmartDirectorMode: (Boolean) -> Unit,
    onCheckAndSuggest: () -> Unit,
    onToggleAuditExpanded: () -> Unit,
    onToggleAuditSuggestion: (String) -> Unit,
    onApplySelectedSuggestions: () -> Unit,
    onResetToOriginalJson: () -> Unit,
    onClearProjectNewEpisode: () -> Unit,
    onToggleViralFxMaster: (Boolean) -> Unit = {},
    onToggleBreakingNewsTicker: (Boolean) -> Unit = {},
    onToggleNoticeBoardShoutouts: (Boolean) -> Unit = {},
    onToggleEasterEggs: (Boolean) -> Unit = {},
    onUpdateViewerShoutouts: (String) -> Unit = {},
    onRenderAndSchedule7PmUpload: () -> Unit = {},
    onLoadLatestEpisodeFromDrive: () -> Unit = {},
    onUpdateDriveClientIdAndSync: (String) -> Unit = {},
    onPublishAllInOne: () -> Unit = {},
    onCancelAllInOneQueue: () -> Unit = {},
    onOpenYouTubeUrl: (String) -> Unit = {},
    onToggleInstagramReels: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    CardWithStudioFrame(modifier = modifier) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Director Production Studio",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Voiceover + Director JSON + Script → 16:9 Comedy Episode",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = StudioSurfaceElevated
            ) {
                Text(
                    text = if (state.isOpenRouterReady) "AUTO-SVG AI" else "ZERO WAIT",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF4ADE80),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Compact Live Daily 3 PM – 9 PM IST Window Banner + 1-Tap 7 PM Schedule Button
        DailyStudioWindowBanner(
            state = state,
            onRenderAndSchedule7PmUpload = onRenderAndSchedule7PmUpload
        )

        // Unified 1-Button All-in-One Queue (Main 16:9 + 3 Sequential 9:16 Shorts)
        AllInOnePublishSection(
            state = state,
            onPublishAllInOne = onPublishAllInOne,
            onCancelAllInOneQueue = onCancelAllInOneQueue,
            onOpenYouTubeUrl = onOpenYouTubeUrl,
            onToggleInstagramReels = onToggleInstagramReels
        )

        // ONLY 2 Clean Mode Tabs:
        // Tab 1: MP4 + JSON + Script
        // Tab 2: MP3 + JSON + Script
        val selectedTabIdx = if (state.inputMode == InputMode.MP3_JSON_SCRIPT) 1 else 0
        TabRow(
            selectedTabIndex = selectedTabIdx,
            containerColor = StudioObsidian,
            contentColor = MarigoldPrimary,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIdx]),
                    color = if (selectedTabIdx == 0) MarigoldPrimary else PeacockTeal
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .testTag("director_two_mode_tabs")
        ) {
            Tab(
                selected = selectedTabIdx == 0,
                onClick = { onSetInputMode(InputMode.MP4_JSON_SCRIPT) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("mode_mp4_json_script_tab"),
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MovieCreation,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (selectedTabIdx == 0) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "MP4 + JSON + Script",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedTabIdx == 0) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )
            Tab(
                selected = selectedTabIdx == 1,
                onClick = { onSetInputMode(InputMode.MP3_JSON_SCRIPT) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("mode_mp3_json_script_tab"),
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AudioFile,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (selectedTabIdx == 1) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "MP3 + JSON + Script",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedTabIdx == 1) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )
        }

        // Streamlined 3-Slot Production Workflow shared across both tabs
        ProductionPackPanel(
            state = state,
            onPickVoiceoverFile = onPickAudioFile,
            onClearUploadedAudio = onClearUploadedAudio,
            onPickDirectorJsonFile = onPickProductionDirectorJson,
            onUpdateDirectorJsonText = onUpdateProductionDirectorJson,
            onClearDirectorJson = onClearProductionDirectorJson,
            onUpdateDirectorScript = onUpdateFullBuildScript,
            onClearDirectorScript = onClearBuildScript,
            onBuildAndSyncVideo = onBuildAndSyncProductionPack,
            onExportFullEpisode = onExportFullProductionPack,
            onToggleSmartDirectorMode = onToggleSmartDirectorMode,
            onCheckAndSuggest = onCheckAndSuggest,
            onToggleAuditExpanded = onToggleAuditExpanded,
            onToggleAuditSuggestion = onToggleAuditSuggestion,
            onApplySelectedSuggestions = onApplySelectedSuggestions,
            onResetToOriginalJson = onResetToOriginalJson,
            onClearProjectNewEpisode = onClearProjectNewEpisode,
            onLoadLatestEpisodeFromDrive = onLoadLatestEpisodeFromDrive,
            onUpdateDriveClientIdAndSync = onUpdateDriveClientIdAndSync
        )

        // Transparent AI / Sync Status Banner
        when (val ai = state.aiState) {
            is AiDirectorState.Success -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0A3330),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = ai.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = PeacockTeal,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            is AiDirectorState.Error -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF421716),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = TerracottaSecondary)
                        Text(
                            text = ai.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFFD6D4)
                        )
                    }
                }
            }
            else -> Unit
        }

        // Scene Director JSON Inspector toggle
        OutlinedButton(
            onClick = onToggleJsonPreview,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (state.showDirectorJson) "Hide Scene Director JSON" else "Inspect Scene Director JSON",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (state.showDirectorJson) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = StudioObsidian,
                border = BorderStroke(1.dp, StudioOutline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = directorJsonPreview.take(2400) + if (directorJsonPreview.length > 2400) "\n... (truncated preview)" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = PeacockTeal,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        HorizontalDivider(color = StudioOutline)

        // Optional ✨ Viral FX Pack (Default: ALL OFF — 1-Tap Master Switch + Expandable Pills + Viewer Shoutouts)
        ViralFxPackCard(
            state = state,
            onToggleMaster = onToggleViralFxMaster,
            onToggleBreakingNews = onToggleBreakingNewsTicker,
            onToggleShoutouts = onToggleNoticeBoardShoutouts,
            onToggleEasterEggs = onToggleEasterEggs,
            onUpdateViewerShoutouts = onUpdateViewerShoutouts
        )

        HorizontalDivider(color = StudioOutline)

        // Opening Disclaimer, Channel Watermark & Intro Theme Music Settings
        val intro = state.introConfig
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = StudioObsidian,
            border = BorderStroke(1.dp, StudioOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MarigoldPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Opening Disclaimer & Intro",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        onClick = onPreviewIntro,
                        shape = RoundedCornerShape(8.dp),
                        color = PeacockTeal,
                        modifier = Modifier.testTag("preview_intro_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Preview opening intro",
                                tint = Color(0xFF00201D),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Preview",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF00201D),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Include 5s Opening Disclaimer",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "00:00–00:05 black card with crisp white text",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = intro.includeOpeningDisclaimer,
                        onCheckedChange = { onToggleOpeningDisclaimer() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF1A1200),
                            checkedTrackColor = MarigoldPrimary
                        ),
                        modifier = Modifier.testTag("toggle_opening_disclaimer")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val titleDurSecInt = intro.titleCardDurationSec.roundToInt().coerceIn(2, 6)
                    val titleWindowStr = "${formatTimecode(intro.disclaimerDurationMs)}–${formatTimecode(intro.disclaimerDurationMs + (titleDurSecInt * 1000L))}"
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Include ${titleDurSecInt}s Episode Title Card",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$titleWindowStr cinematic title before Scene 1",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = intro.includeTitleCard,
                        onCheckedChange = { onToggleTitleCard() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF00201D),
                            checkedTrackColor = PeacockTeal
                        ),
                        modifier = Modifier.testTag("toggle_title_card")
                    )
                }

                // Full Episode Title Card Editor (Live Canvas Preview + Export Sync)
                AnimatedVisibility(visible = intro.includeTitleCard) {
                    val activeAccentColor = Color(android.graphics.Color.parseColor(intro.titleCardAccentTheme.accentHex))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioSurface,
                        border = BorderStroke(1.dp, activeAccentColor.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("episode_title_card_editor")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Episode Title Card Editor",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = activeAccentColor
                                )
                                Surface(
                                    onClick = onPreviewTitleCard,
                                    shape = RoundedCornerShape(8.dp),
                                    color = activeAccentColor.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, activeAccentColor.copy(alpha = 0.7f)),
                                    modifier = Modifier.testTag("preview_title_card_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Preview Title Card on Canvas",
                                            tint = activeAccentColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Preview Card",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = activeAccentColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            // 1. Top Label / Presents Line
                            OutlinedTextField(
                                value = intro.titleCardPresentsLine,
                                onValueChange = onUpdateTitleCardPresentsLine,
                                label = { Text("Top Label / Presents Line") },
                                placeholder = { Text("DESI KATHA PRESENTS") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("title_card_presents_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = activeAccentColor,
                                    unfocusedBorderColor = StudioOutline,
                                    focusedContainerColor = StudioObsidian,
                                    unfocusedContainerColor = StudioObsidian
                                )
                            )

                            // 2. Main Episode Title
                            OutlinedTextField(
                                value = intro.titleCardMainTitle,
                                onValueChange = onUpdateTitleCardMainTitle,
                                label = { Text("Main Episode Title") },
                                placeholder = { Text(intro.resolvedMainTitle(state.episode.title)) },
                                minLines = 1,
                                maxLines = 2,
                                textStyle = MaterialTheme.typography.bodySmall,
                                supportingText = {
                                    Text(
                                        text = "Auto-cleans dev tags & wraps cleanly inside 16:9 canvas",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("title_card_main_title_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = activeAccentColor,
                                    unfocusedBorderColor = StudioOutline,
                                    focusedContainerColor = StudioObsidian,
                                    unfocusedContainerColor = StudioObsidian
                                )
                            )

                            // 3. Bottom Subtitle / Tagline
                            OutlinedTextField(
                                value = intro.titleCardSubtitle,
                                onValueChange = onUpdateTitleCardSubtitle,
                                label = { Text("Bottom Subtitle / Tagline") },
                                placeholder = { Text("Episode 1 • Desi Katha") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("title_card_subtitle_input"),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = activeAccentColor,
                                    unfocusedBorderColor = StudioOutline,
                                    focusedContainerColor = StudioObsidian,
                                    unfocusedContainerColor = StudioObsidian
                                )
                            )

                            // 4. Title Card Duration Slider (2s to 6s, default 3s)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Title Card Duration (2s – 6s)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = activeAccentColor.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = "${intro.titleCardDurationSec.roundToInt()}s",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = activeAccentColor,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Slider(
                                    value = intro.titleCardDurationSec,
                                    onValueChange = { onUpdateTitleCardDurationSec(it.roundToInt().toFloat()) },
                                    valueRange = 2f..6f,
                                    steps = 3,
                                    colors = SliderDefaults.colors(
                                        thumbColor = activeAccentColor,
                                        activeTrackColor = activeAccentColor,
                                        inactiveTrackColor = StudioOutline
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("title_card_duration_slider")
                                )
                            }

                            // 5. Accent Color / Theme Quick Swatches (Gold, Saffron, Emerald, Crimson)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Accent Color / Theme",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    TitleCardAccentTheme.entries.forEach { theme ->
                                        val swatchColor = Color(android.graphics.Color.parseColor(theme.accentHex))
                                        val isSelected = intro.titleCardAccentTheme == theme
                                        Surface(
                                            onClick = { onSelectTitleCardAccentTheme(theme) },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSelected) swatchColor.copy(alpha = 0.22f) else StudioObsidian,
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) swatchColor else StudioOutline
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("title_card_theme_${theme.name.lowercase()}")
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier.padding(horizontal = 4.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(swatchColor)
                                                )
                                                Spacer(Modifier.height(3.dp))
                                                Text(
                                                    text = theme.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) swatchColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (intro.includeOpeningDisclaimer) {
                    OutlinedTextField(
                        value = intro.disclaimerText,
                        onValueChange = onUpdateDisclaimerText,
                        label = { Text("Disclaimer Body Text (Editable)") },
                        minLines = 3,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("disclaimer_body_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MarigoldPrimary,
                            unfocusedBorderColor = StudioOutline,
                            focusedContainerColor = StudioSurface,
                            unfocusedContainerColor = StudioSurface
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onResetDisclaimerText) {
                            Text(
                                text = "Reset 13+ Standard Text",
                                style = MaterialTheme.typography.labelSmall,
                                color = MarigoldPrimary
                            )
                        }
                    }
                }

                // Auto Branded 5.5s "Subscribe to DESHI KATHA" Outro Toggle + Preview
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto Branded Outro (5.5s)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Appends \"Subscribe to DESHI KATHA\" end-screen + starting music replay",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = onPreviewBrandedOutro,
                            shape = RoundedCornerShape(8.dp),
                            color = MarigoldPrimary.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, MarigoldPrimary.copy(alpha = 0.7f)),
                            modifier = Modifier.testTag("preview_branded_outro_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Preview Outro on Canvas",
                                    tint = MarigoldPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MarigoldPrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Switch(
                            checked = intro.includeBrandedOutro,
                            onCheckedChange = { onToggleBrandedOutro() },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF1A1200),
                                checkedTrackColor = MarigoldPrimary
                            ),
                            modifier = Modifier.testTag("toggle_branded_outro")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Deshi Katha Logo Watermark",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Bottom-right 64×64 circular logo (85% opacity) on Disclaimer & all Scenes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = intro.showChannelWatermark,
                        onCheckedChange = { onToggleChannelWatermark() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF1A1200),
                            checkedTrackColor = MarigoldPrimary
                        ),
                        modifier = Modifier.testTag("toggle_channel_watermark")
                    )
                }

                if (intro.showChannelWatermark) {
                    OutlinedTextField(
                        value = intro.channelWatermarkText,
                        onValueChange = onUpdateChannelWatermarkText,
                        label = { Text("Channel Brand / Watermark Label") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watermark_text_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MarigoldPrimary,
                            unfocusedBorderColor = StudioOutline,
                            focusedContainerColor = StudioSurface,
                            unfocusedContainerColor = StudioSurface
                        )
                    )

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (intro.hasChannelLogoPng) Color(0xFF0A3330) else StudioSurface,
                        border = BorderStroke(1.dp, if (intro.hasChannelLogoPng) PeacockTeal else MarigoldPrimary.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                val previewBmp = intro.effectiveLogoBitmap
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, MarigoldPrimary.copy(alpha = 0.8f), CircleShape)
                                        .background(Color(0xFF060B24))
                                ) {
                                    if (previewBmp != null && !previewBmp.isRecycled) {
                                        Image(
                                            bitmap = previewBmp.asImageBitmap(),
                                            contentDescription = "Active channel logo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Image(
                                            painter = painterResource(id = R.drawable.img_deshi_katha_logo_1796756530176),
                                            contentDescription = "Deshi Katha circular logo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer(scaleX = 1.12f, scaleY = 1.12f)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (intro.hasChannelLogoPng) {
                                            intro.channelLogoFileName ?: "Custom Channel Logo PNG"
                                        } else {
                                            "Official Deshi Katha Circular Logo"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (intro.hasChannelLogoPng) PeacockTeal else MarigoldPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Baked into Title Card, Disclaimer & 4K/HD Exports",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (intro.hasChannelLogoPng) {
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    onClick = onClearChannelLogoPng,
                                    shape = RoundedCornerShape(6.dp),
                                    color = StudioSurfaceElevated,
                                    modifier = Modifier.testTag("clear_channel_logo_png_button")
                                ) {
                                    Text(
                                        text = "Reset Default",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MarigoldPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onPickChannelLogoPng,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("upload_channel_logo_png_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = PeacockTeal,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Upload Replacement Logo PNG",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(color = StudioOutline)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = PeacockTeal,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Intro Theme Music (Intro-Only • 1.2s Fade)",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (intro.hasIntroMusic) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF0A3330),
                        border = BorderStroke(1.dp, PeacockTeal),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = intro.introMusicFileName ?: "Intro Theme",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = PeacockTeal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (intro.musicEndMs > 0L) {
                                        "00:00 → fades 1.2s & stops at ${formatTimecode(intro.musicEndMs)} • Scene 1 starts clean"
                                    } else {
                                        "Enable Disclaimer or Title Card above to play intro music"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                onClick = onClearIntroMusic,
                                shape = RoundedCornerShape(6.dp),
                                color = StudioSurfaceElevated
                            ) {
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MarigoldPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onPickIntroMusic,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("upload_intro_music_button")
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Upload Intro Music (.mp3 / .wav / .mp4)",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ViralFxPackCard(
    state: StudioUiState,
    onToggleMaster: (Boolean) -> Unit,
    onToggleBreakingNews: (Boolean) -> Unit,
    onToggleShoutouts: (Boolean) -> Unit,
    onToggleEasterEggs: (Boolean) -> Unit,
    onUpdateViewerShoutouts: (String) -> Unit
) {
    val cfg = state.viralFxConfig
    var expanded by rememberSaveable { mutableStateOf(cfg.masterEnabled) }
    val activeCount = listOf(
        cfg.isBreakingNewsActive,
        cfg.isNoticeBoardShoutoutsActive,
        cfg.isEasterEggsActive
    ).count { it }
    val mergedShoutouts = cfg.resolvedShoutoutNames(state.episode.viewerShoutouts)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioObsidian,
        border = BorderStroke(
            width = 1.dp,
            color = if (cfg.masterEnabled && activeCount > 0) MarigoldPrimary.copy(alpha = 0.7f) else StudioOutline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("viral_fx_pack_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = if (cfg.masterEnabled) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "✨ Viral FX Pack",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (cfg.masterEnabled && activeCount > 0) {
                                "$activeCount/3 active in Live Preview & MP4 Export"
                            } else {
                                "OFF (Clean studio workflow • 1 tap to enable)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (cfg.masterEnabled && activeCount > 0) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("viral_fx_expand_button")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse Viral FX options" else "Expand Viral FX options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = cfg.masterEnabled,
                    onCheckedChange = { enabled ->
                        onToggleMaster(enabled)
                        if (enabled) expanded = true
                    },
                    modifier = Modifier.testTag("viral_fx_master_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = StudioObsidian,
                        checkedTrackColor = MarigoldPrimary
                    )
                )
            }

            AnimatedVisibility(visible = expanded || cfg.masterEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ViralTogglePill(
                            label = "📺 Breaking News Ticker",
                            checked = cfg.isBreakingNewsActive,
                            testTag = "viral_fx_breaking_news_pill",
                            onToggle = { onToggleBreakingNews(!cfg.isBreakingNewsActive) }
                        )
                        ViralTogglePill(
                            label = "📌 Notice Board Shoutouts",
                            checked = cfg.isNoticeBoardShoutoutsActive,
                            testTag = "viral_fx_shoutouts_pill",
                            onToggle = { onToggleShoutouts(!cfg.isNoticeBoardShoutoutsActive) }
                        )
                        ViralTogglePill(
                            label = "🥚 Phulera Easter Eggs",
                            checked = cfg.isEasterEggsActive,
                            testTag = "viral_fx_easter_eggs_pill",
                            onToggle = { onToggleEasterEggs(!cfg.isEasterEggsActive) }
                        )
                    }

                    // Optional Viewer Shoutouts Input (rendered onto Panchayat Bhawan wall board when Notice Board Shoutouts is ON)
                    OutlinedTextField(
                        value = cfg.viewerShoutoutsRaw,
                        onValueChange = onUpdateViewerShoutouts,
                        label = { Text("Viewer Shoutouts (Optional • comma-separated)") },
                        placeholder = { Text("Rahul, Priya, Amit") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall,
                        supportingText = {
                            val hint = if (mergedShoutouts.isNotEmpty()) {
                                "On Notice Board (आज के खास दर्शक): ${mergedShoutouts.take(5).joinToString(", ")}"
                            } else {
                                "Also reads top-level JSON viewer_shoutouts[] when toggle is ON"
                            }
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("viewer_shoutouts_input"),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PeacockTeal,
                            unfocusedBorderColor = StudioOutline,
                            focusedContainerColor = StudioSurface,
                            unfocusedContainerColor = StudioSurface
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ViralTogglePill(
    label: String,
    checked: Boolean,
    testTag: String,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(20.dp),
        color = if (checked) MarigoldPrimary.copy(alpha = 0.22f) else StudioSurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) MarigoldPrimary else StudioOutline
        ),
        modifier = Modifier
            .height(48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                color = if (checked) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = if (checked) "ON" else "OFF",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (checked) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun CardWithStudioFrame(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}
