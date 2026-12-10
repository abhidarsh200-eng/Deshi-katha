package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.ProductionPackParser
import com.example.engine.SmartDirectorAssistant
import com.example.engine.VoiceScriptAlignerEngine
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TerracottaSecondary
import com.example.viewmodel.InputMode
import com.example.viewmodel.StudioUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductionPackPanel(
    state: StudioUiState,
    onPickVoiceoverFile: () -> Unit,
    onClearUploadedAudio: () -> Unit,
    onPickDirectorJsonFile: () -> Unit,
    onUpdateDirectorJsonText: (String) -> Unit,
    onClearDirectorJson: () -> Unit,
    onUpdateDirectorScript: (String) -> Unit,
    onClearDirectorScript: () -> Unit,
    onBuildAndSyncVideo: () -> Unit,
    onExportFullEpisode: () -> Unit,
    onToggleSmartDirectorMode: (Boolean) -> Unit,
    onCheckAndSuggest: () -> Unit,
    onToggleAuditExpanded: () -> Unit,
    onToggleAuditSuggestion: (String) -> Unit,
    onApplySelectedSuggestions: () -> Unit,
    onResetToOriginalJson: () -> Unit,
    onClearProjectNewEpisode: () -> Unit,
    onLoadLatestEpisodeFromDrive: () -> Unit = {},
    onUpdateDriveClientIdAndSync: (String) -> Unit = {},
    onUpdateDriveSyncWebhookUrl: (String) -> Unit = onUpdateDriveClientIdAndSync,
    modifier: Modifier = Modifier
) {
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    val jsonStats = remember(state.productionDirectorJsonText) {
        ProductionPackParser.inspectDirectorJson(state.productionDirectorJsonText)
    }
    val scriptStats = remember(state.fullBuildScript) {
        VoiceScriptAlignerEngine.previewDirectedScriptStats(state.fullBuildScript)
    }
    val isMp3Mode = state.inputMode == InputMode.MP3_JSON_SCRIPT
    val hasVoiceover = state.voiceoverTrack != null
    val hasValidJson = jsonStats.isValid
    val hasRawJson = state.productionDirectorJsonText.isNotBlank()
    val hasScript = state.fullBuildScript.isNotBlank()
    val hasAnySavedProjectContent = hasVoiceover || hasRawJson || hasScript ||
        state.youtubeEpisodeMainTitle.isNotBlank() ||
        state.introConfig.titleCardMainTitle.isNotBlank() ||
        state.isProjectRestored
    val isBusy = state.isExtractingAudio || state.isBuildingVoiceScriptSync || state.isAutoDesigningAssets

    val accentBrush = remember {
        Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF1E170A),
                Color(0xFF0A2422)
            )
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioObsidian,
        border = BorderStroke(
            width = 1.25.dp,
            color = when {
                hasVoiceover && hasValidJson -> PeacockTeal
                hasVoiceover || hasValidJson -> MarigoldPrimary.copy(alpha = 0.85f)
                else -> MarigoldPrimary.copy(alpha = 0.55f)
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("production_pack_panel")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Banner with subtle studio gradient depth
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accentBrush)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MarigoldPrimary,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.MovieCreation,
                                    contentDescription = null,
                                    tint = Color(0xFF1A1200),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.inputMode.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isMp3Mode) {
                                    "MP3 / WAV + Director JSON + Script → 1-to-1 Video"
                                } else {
                                    "MP4 + Director JSON + Script → Instant 1-to-1 Video"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF0E3829),
                        border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = "ZERO WAIT",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF4ADE80),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Auto-Save / Project Restored Status & Clear Project / New Episode Controls
                if (state.isProjectRestored || hasAnySavedProjectContent) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isProjectRestored) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF0E3829),
                                border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.75f)),
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .testTag("project_restored_badge")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Project Restored",
                                        tint = Color(0xFF4ADE80),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Project Restored",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF4ADE80),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Auto-Saved to Device",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }

                        if (hasAnySavedProjectContent) {
                            OutlinedButton(
                                onClick = { showClearConfirmDialog = true },
                                enabled = !isBusy && !state.exportState.isExporting && !state.isDirectUploadingToYouTube,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, TerracottaSecondary.copy(alpha = 0.75f)),
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .heightIn(min = 48.dp)
                                    .testTag("clear_project_new_episode_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = null,
                                    tint = TerracottaSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Clear Project / New Episode",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TerracottaSecondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                // =========================================================================
                // GOOGLE DRIVE 1-TAP DAILY SYNC (`Deshi Katha Daily` Folder via Make.com Webhook)
                // =========================================================================
                DriveDailySyncCard(
                    state = state,
                    isBusy = isBusy,
                    onLoadLatestEpisodeFromDrive = onLoadLatestEpisodeFromDrive,
                    onUpdateDriveSyncWebhookUrl = onUpdateDriveSyncWebhookUrl
                )

                // =========================================================================
                // SLOT 1 (REQUIRED): Upload Voiceover MP4/MP3/WAV
                // =========================================================================
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    SlotHeaderRow(
                        slotNumber = 1,
                        title = if (isMp3Mode) "Voiceover Audio (.mp3 / .wav)" else "Voiceover Video (.mp4)",
                        badgeText = if (hasVoiceover && state.voiceoverTrack != null) {
                            formatTimecode(state.voiceoverTrack.durationMs)
                        } else {
                            "REQUIRED"
                        },
                        isReady = hasVoiceover,
                        badgeColor = if (hasVoiceover) PeacockTeal else TerracottaSecondary
                    )

                    if (state.isExtractingAudio) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StudioSurface,
                            border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = PeacockTeal
                                )
                                Text(
                                    text = state.extractionStatus ?: "Decoding media PCM for lip-sync...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PeacockTeal
                                )
                            }
                        }
                    } else if (state.voiceoverTrack != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0A3330),
                            border = BorderStroke(1.dp, PeacockTeal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("production_slot1_loaded_card")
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
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Voiceover loaded",
                                        tint = PeacockTeal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = state.voiceoverTrack.fileName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = PeacockTeal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${formatTimecode(state.voiceoverTrack.durationMs)} • Master Clock Locked • Demo TTS Off",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    onClick = onClearUploadedAudio,
                                    shape = RoundedCornerShape(6.dp),
                                    color = StudioSurfaceElevated,
                                    modifier = Modifier.testTag("production_slot1_clear_button")
                                ) {
                                    Text(
                                        text = "Clear",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MarigoldPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onPickVoiceoverFile,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (hasVoiceover) PeacockTeal.copy(alpha = 0.7f) else MarigoldPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("production_slot1_upload_media_button")
                    ) {
                        Icon(
                            imageVector = if (hasVoiceover) Icons.Default.AudioFile else Icons.Default.UploadFile,
                            contentDescription = null,
                            tint = if (hasVoiceover) PeacockTeal else MarigoldPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                isMp3Mode && hasVoiceover -> "Replace Voiceover (.mp3 / .wav)"
                                isMp3Mode -> "Upload Voiceover (.mp3 / .wav)"
                                hasVoiceover -> "Replace Voiceover (.mp4)"
                                else -> "Upload Voiceover (.mp4)"
                            },
                            color = if (hasVoiceover) PeacockTeal else MarigoldPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(color = StudioOutline)

                // =========================================================================
                // SLOT 2 (PRIMARY SYNC): Upload Director JSON (.json) OR Paste JSON Directly
                // =========================================================================
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    SlotHeaderRow(
                        slotNumber = 2,
                        title = "Director JSON (.json)",
                        badgeText = if (hasValidJson) "${jsonStats.cueCount} CUES" else "PRIMARY SYNC",
                        isReady = hasValidJson,
                        badgeColor = if (hasValidJson) Color(0xFF4ADE80) else MarigoldPrimary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onPickDirectorJsonFile,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (hasValidJson) PeacockTeal else StudioOutline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("production_slot2_upload_json_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DataObject,
                                contentDescription = null,
                                tint = if (hasValidJson) PeacockTeal else MarigoldPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = state.productionDirectorJsonFileName?.let { "Replace $it" }
                                    ?: "Upload Director .json",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (hasRawJson) {
                            Surface(
                                onClick = onClearDirectorJson,
                                shape = RoundedCornerShape(8.dp),
                                color = StudioSurfaceElevated,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("production_slot2_clear_json_button")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = "Clear",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    // Live JSON Validation Telemetry Line
                    val jsonStatusText = when {
                        hasValidJson -> {
                            val titlePart = jsonStats.episodeTitle?.let { "$it • " }.orEmpty()
                            val durPart = if (jsonStats.totalDurationSec > 0f) {
                                " • ${formatTimecode((jsonStats.totalDurationSec * 1000f).toLong())}"
                            } else ""
                            "Valid Director JSON: $titlePart${jsonStats.sceneCount} scenes, ${jsonStats.cueCount} cues$durPart"
                        }
                        hasRawJson && jsonStats.errorSummary != null -> "JSON check: ${jsonStats.errorSummary}"
                        else -> "Upload .json or paste { episode_title, total_duration, scenes: [...] } for exact 1-to-1 sync"
                    }
                    Text(
                        text = jsonStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            hasValidJson -> Color(0xFF4ADE80)
                            hasRawJson -> TerracottaSecondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    OutlinedTextField(
                        value = state.productionDirectorJsonText,
                        onValueChange = onUpdateDirectorJsonText,
                        placeholder = {
                            Text(
                                text = "{\n  \"episode_title\": \"Gaon Ka ATM\",\n  \"total_duration\": 180.0,\n  \"scenes\": [{ \"scene_id\": 1, \"start_sec\": 0.0, \"end_sec\": 4.2, \"bg\": \"panchayat_bhawan\", \"light\": \"day\", \"left_character\": \"pradhan_ji\", \"right_character\": \"sachiv_ji\", \"active_speaker\": \"pradhan_ji\", \"text\": \"...\", \"prop\": \"none\", \"cam\": \"wide_2shot\", \"sfx\": \"none\" }]\n}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                            )
                        },
                        minLines = 4,
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (hasValidJson) PeacockTeal else MarigoldPrimary,
                            unfocusedBorderColor = if (hasValidJson) PeacockTeal.copy(alpha = 0.6f) else StudioOutline,
                            focusedContainerColor = StudioSurface,
                            unfocusedContainerColor = StudioSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("production_slot2_json_input")
                    )
                }

                HorizontalDivider(color = StudioOutline)

                // =========================================================================
                // SLOT 3 (OPTIONAL): Director Script (Auto-Populated from JSON or Fallback)
                // =========================================================================
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            SlotNumberBadge(number = 3, isReady = hasScript)
                            Text(
                                text = "Director Script (Optional)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasScript) {
                                Surface(
                                    onClick = onClearDirectorScript,
                                    shape = RoundedCornerShape(6.dp),
                                    color = StudioSurfaceElevated,
                                    modifier = Modifier.testTag("production_slot3_clear_script_button")
                                ) {
                                    Text(
                                        text = "Clear",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = when {
                            hasValidJson -> "Auto-populated from Director JSON (Slot 2 takes primary 1-to-1 priority)."
                            hasScript -> "Fallback Ready: ${scriptStats.sceneCount} scenes • ${scriptStats.lineCount} lines (used if Slot 2 JSON is empty)."
                            else -> "Auto-filled when you upload Director JSON, or paste a script as offline fallback."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasValidJson || hasScript) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = state.fullBuildScript,
                        onValueChange = onUpdateDirectorScript,
                        placeholder = {
                            Text(
                                text = "[SCENE 1 | bg: panchayat_bhawan | light: day | cam: wide_2shot]\nPradhan Ji: Sachiv Ji, aaj gaon mein ATM lagne wala hai!",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        minLines = 3,
                        maxLines = 7,
                        textStyle = MaterialTheme.typography.bodySmall,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MarigoldPrimary,
                            unfocusedBorderColor = StudioOutline,
                            focusedContainerColor = StudioSurface,
                            unfocusedContainerColor = StudioSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("production_slot3_script_input")
                    )
                }

                // =========================================================================
                // 1-CLICK PRIMARY CTA: "🎬 Build & Sync Video" (Zero API Calls!)
                // =========================================================================
                Button(
                    onClick = onBuildAndSyncVideo,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarigoldPrimary,
                        contentColor = Color(0xFF1A1200)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("production_build_sync_video_button")
                ) {
                    if (state.isBuildingVoiceScriptSync || state.isAutoDesigningAssets) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.5.dp,
                            color = Color(0xFF1A1200)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.isAutoDesigningAssets) "Auto-Designing Assets..." else "Syncing 1-to-1...",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Text(
                            text = "🎬 Build & Sync Video",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (state.isAutoDesigningAssets || !state.autoAssetDesignStatus.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioSurface,
                        border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auto_asset_designer_status_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.isAutoDesigningAssets) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = PeacockTeal
                                )
                            }
                            Text(
                                text = state.autoAssetDesignStatus ?: "Auto-Designing missing assets...",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal
                            )
                        }
                    }
                }

                // =========================================================================
                // OPTIONAL SMART DIRECTOR MODE (DEFAULT = OFF) + ASSISTANT AUDIT CHECKLIST
                // =========================================================================
                SmartDirectorOptionalCard(
                    state = state,
                    onToggleSmartDirectorMode = onToggleSmartDirectorMode,
                    onCheckAndSuggest = onCheckAndSuggest,
                    onToggleAuditExpanded = onToggleAuditExpanded,
                    onToggleAuditSuggestion = onToggleAuditSuggestion,
                    onApplySelectedSuggestions = onApplySelectedSuggestions,
                    onResetToOriginalJson = onResetToOriginalJson
                )

                // =========================================================================
                // 1-CLICK FULL EPISODE EXPORT (00:00 -> uploadedMedia end, clean 16:9 HD)
                // =========================================================================
                OutlinedButton(
                    onClick = onExportFullEpisode,
                    enabled = !isBusy && !state.exportState.isExporting && hasVoiceover && (hasValidJson || hasScript),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.2.dp, PeacockTeal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("production_export_full_episode_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = PeacockTeal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (state.exportState.isExporting) {
                            "Exporting Full Episode (${(state.exportState.progress * 100).toInt()}%)..."
                        } else {
                            "Export Full Episode (00:00 → End)"
                        },
                        color = PeacockTeal,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            containerColor = StudioSurface,
            title = {
                Text(
                    text = "Clear Project / New Episode?",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = "This clears the current uploaded voiceover, Director JSON, script, and Title Card from your active project storage so you can start a fresh episode. Your saved Make.com, Cloudinary, and Deshi Katha YouTube templates will remain safely connected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirmDialog = false
                        onClearProjectNewEpisode()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TerracottaSecondary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_clear_project_button")
                ) {
                    Text("Clear & Start New")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirmDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_clear_project_button")
                ) {
                    Text("Cancel", color = PeacockTeal)
                }
            }
        )
    }
}

@Composable
private fun DriveDailySyncCard(
    state: StudioUiState,
    isBusy: Boolean,
    onLoadLatestEpisodeFromDrive: () -> Unit,
    onUpdateDriveSyncWebhookUrl: (String) -> Unit
) {
    val isWebhookReady = state.driveSyncWebhookUrl.trim().startsWith("https://", ignoreCase = true) ||
        state.driveSyncWebhookUrl.trim().startsWith("http://", ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0A2029),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                !state.driveSyncStatusChipText.isNullOrBlank() -> Color(0xFF22C55E).copy(alpha = 0.75f)
                state.isSyncingFromDrive -> PeacockTeal
                isWebhookReady -> PeacockTeal.copy(alpha = 0.72f)
                else -> PeacockTeal.copy(alpha = 0.55f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("drive_daily_sync_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Google Drive Folder: Deshi Katha Daily",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = PeacockTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isWebhookReady) Color(0xFF0E3829) else PeacockTeal.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = if (isWebhookReady) "ZERO-LOGIN READY" else "ZERO-LOGIN WEBHOOK",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isWebhookReady) Color(0xFF4ADE80) else PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            OutlinedTextField(
                value = state.driveSyncWebhookUrl,
                onValueChange = onUpdateDriveSyncWebhookUrl,
                label = { Text("Drive Sync Webhook URL") },
                placeholder = { Text("https://hook.eu1.make.com/... (Deshi Katha Fetch Episode)") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PeacockTeal,
                    unfocusedBorderColor = StudioOutline,
                    focusedContainerColor = StudioSurface,
                    unfocusedContainerColor = StudioSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drive_sync_webhook_url_input")
            )

            Button(
                onClick = onLoadLatestEpisodeFromDrive,
                enabled = !isBusy && !state.isSyncingFromDrive && !state.exportState.isExporting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PeacockTeal,
                    contentColor = Color(0xFF00201D)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("drive_sync_latest_episode_button")
            ) {
                if (state.isSyncingFromDrive) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF00201D)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.driveSyncProgressText ?: "Syncing from Drive...",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "📥 Load Latest Episode (Drive)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!state.driveSyncStatusChipText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0E3829),
                    border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.8f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("drive_sync_status_chip")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = state.driveSyncStatusChipText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF4ADE80)
                        )
                        if (!state.driveSyncedFilesSummary.isNullOrBlank()) {
                            Text(
                                text = state.driveSyncedFilesSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (!state.driveSyncError.isNullOrBlank()) {
                Text(
                    text = state.driveSyncError,
                    style = MaterialTheme.typography.labelSmall,
                    color = TerracottaSecondary,
                    modifier = Modifier.testTag("drive_sync_error_text")
                )
            }
        }
    }
}

@Composable
private fun SlotHeaderRow(
    slotNumber: Int,
    title: String,
    badgeText: String,
    isReady: Boolean,
    badgeColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.weight(1f)
        ) {
            SlotNumberBadge(number = slotNumber, isReady = isReady)
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(6.dp))
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = badgeColor.copy(alpha = 0.16f),
            border = BorderStroke(0.8.dp, badgeColor.copy(alpha = 0.65f))
        ) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun SlotNumberBadge(number: Int, isReady: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (isReady) PeacockTeal else MarigoldPrimary)
    ) {
        if (isReady) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Slot $number ready",
                tint = Color(0xFF00201D),
                modifier = Modifier.size(16.dp)
            )
        } else {
            Text(
                text = "$number",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF1A1200)
            )
        }
    }
}

@Composable
private fun SmartDirectorOptionalCard(
    state: StudioUiState,
    onToggleSmartDirectorMode: (Boolean) -> Unit,
    onCheckAndSuggest: () -> Unit,
    onToggleAuditExpanded: () -> Unit,
    onToggleAuditSuggestion: (String) -> Unit,
    onApplySelectedSuggestions: () -> Unit,
    onResetToOriginalJson: () -> Unit
) {
    val selectedCount = state.auditSuggestions.count { it.selected }
    val borderColor = if (state.smartDirectorModeEnabled) {
        PeacockTeal.copy(alpha = 0.85f)
    } else {
        StudioOutline
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("smart_director_optional_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Optional Smart Director Mode Toggle (Default = OFF)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "🧠 Smart Director Mode: ${if (state.smartDirectorModeEnabled) "ON" else "OFF"}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (state.smartDirectorModeEnabled) {
                                PeacockTeal.copy(alpha = 0.2f)
                            } else {
                                StudioSurfaceElevated
                            }
                        ) {
                            Text(
                                text = if (state.smartDirectorModeEnabled) "POLISH" else "ORIGINAL",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (state.smartDirectorModeEnabled) {
                                    PeacockTeal
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (state.smartDirectorModeEnabled) {
                            "Light polish ON: distinct cast (left ≠ right), empty hands by default & min 5s SFX gap."
                        } else {
                            "Default engine: plays your Director JSON & Script 100% as-is without edits."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.smartDirectorModeEnabled,
                    onCheckedChange = onToggleSmartDirectorMode,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF00201D),
                        checkedTrackColor = PeacockTeal,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = StudioSurfaceElevated
                    ),
                    modifier = Modifier.testTag("smart_director_mode_switch")
                )
            }

            HorizontalDivider(color = StudioOutline.copy(alpha = 0.7f))

            // 2. Separate Read-Only Assistant Audit Button ("🔍 Check & Suggest")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCheckAndSuggest,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MarigoldPrimary.copy(alpha = 0.8f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("check_and_suggest_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MarigoldPrimary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "🔍 Check & Suggest",
                        color = MarigoldPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (state.hasOriginalSnapshotToReset) {
                    OutlinedButton(
                        onClick = onResetToOriginalJson,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reset_original_json_quick_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = "Reset to Original JSON",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "↩ Reset",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // 3. Collapsible Read-Only Audit Checklist (Only shown after user taps "🔍 Check & Suggest")
            AnimatedVisibility(visible = state.hasRunAuditCheck) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioObsidian,
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audit_suggestions_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Collapsible Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(onClick = onToggleAuditExpanded)
                                .testTag("audit_checklist_collapse_header"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (state.auditSuggestions.isEmpty()) {
                                    "Assistant Check • 0 Issues Found"
                                } else {
                                    "Assistant Suggestions (${state.auditSuggestions.size})"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (state.auditSuggestions.isEmpty()) Color(0xFF4ADE80) else MarigoldPrimary
                            )
                            Icon(
                                imageVector = if (state.isAuditChecklistExpanded) {
                                    Icons.Default.ExpandLess
                                } else {
                                    Icons.Default.ExpandMore
                                },
                                contentDescription = if (state.isAuditChecklistExpanded) {
                                    "Collapse suggestions"
                                } else {
                                    "Expand suggestions"
                                },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = state.isAuditChecklistExpanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (state.auditSuggestions.isEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF0E3829),
                                        border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.5f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "All clear! No duplicate characters, unknown assets, or >15s scenes without reaction cuts.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF86EFAC),
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                } else {
                                    state.auditSuggestions.forEach { item ->
                                        val badgeColor = when (item.type) {
                                            SmartDirectorAssistant.AuditSuggestionType.DUPLICATE_CHARACTER -> TerracottaSecondary
                                            SmartDirectorAssistant.AuditSuggestionType.UNKNOWN_ASSET -> MarigoldPrimary
                                            SmartDirectorAssistant.AuditSuggestionType.LONG_SCENE_REACTION_CUT -> PeacockTeal
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = StudioSurface,
                                            border = BorderStroke(
                                                width = 1.dp,
                                                color = if (item.selected) badgeColor.copy(alpha = 0.6f) else StudioOutline
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onToggleAuditSuggestion(item.id) }
                                                .testTag("audit_suggestion_${item.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Checkbox(
                                                    checked = item.selected,
                                                    onCheckedChange = { onToggleAuditSuggestion(item.id) },
                                                    colors = CheckboxDefaults.colors(
                                                        checkedColor = PeacockTeal,
                                                        checkmarkColor = Color(0xFF00201D)
                                                    )
                                                )
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .padding(top = 6.dp, end = 6.dp, bottom = 4.dp),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = badgeColor.copy(alpha = 0.16f)
                                                    ) {
                                                        Text(
                                                            text = item.type.badgeLabel,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = badgeColor,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = item.title,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = item.detail,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Apply Selected Suggestions CTA (Changes ONLY happen on explicit user approval)
                                    Button(
                                        onClick = onApplySelectedSuggestions,
                                        enabled = selectedCount > 0,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = PeacockTeal,
                                            contentColor = Color(0xFF00201D)
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("apply_selected_suggestions_button")
                                    ) {
                                        Text(
                                            text = "✅ Apply Selected Suggestions ($selectedCount)",
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // Reset to Original JSON button (always available inside audit panel)
                                OutlinedButton(
                                    onClick = onResetToOriginalJson,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, StudioOutline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("reset_original_json_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Restore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "↩ Reset to Original JSON",
                                        fontWeight = FontWeight.SemiBold,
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
}

