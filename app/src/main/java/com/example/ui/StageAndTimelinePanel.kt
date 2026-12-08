package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.engine.CameraFxEngine
import com.example.engine.StageCompositor
import com.example.model.CameraCue
import com.example.model.RenderQualityPreset
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TerracottaSecondary
import com.example.ui.theme.YouTubeRed
import com.example.viewmodel.InputMode
import com.example.viewmodel.StudioUiState
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

private val QUICK_LIVE_SFX = listOf(
    "boing_spring" to "Boing",
    "wah_wah_sad" to "Wah-Wah",
    "record_scratch" to "Scratch",
    "rimshot_badumtss" to "Ba-Dum-Tss",
    "slap_comic" to "Slap",
    "dramatic_thud" to "Thud",
    "dholak_sting" to "Dholak",
    "cycle_bell" to "Cycle Bell",
    "crickets_night" to "Crickets",
    "pop_bubble" to "Pop",
    "whoosh_pan" to "Whoosh",
    "thunder_rumble" to "Thunder"
)

private val QUICK_LIVE_FX = listOf(
    CameraCue.WIDE_TWO_SHOT to "Wide 2-Shot",
    CameraCue.ZOOM_LEFT_SPEAKER to "Zoom Left",
    CameraCue.ZOOM_RIGHT_SPEAKER to "Zoom Right",
    CameraCue.DEADPAN_ZOOM_IN to "Deadpan Zoom",
    CameraCue.WHIP_PAN_REACTION to "Whip Pan",
    CameraCue.COMIC_SHAKE to "Comic Shake",
    CameraCue.AWKWARD_FREEZE_BW to "Freeze B&W",
    CameraCue.RAIN_STORM_OVERLAY to "Rain Storm",
    CameraCue.NIGHT_FIREFLIES_FX to "Fireflies",
    CameraCue.SPEED_LINES_RUN to "Speed Lines"
)

/**
 * Sticky / Pinned 16:9 Animation Preview Stage Header.
 * Always stays fixed at the top of the viewport with a solid dark header background,
 * subtle bottom border, exact 16:9 live Canvas, and a compact Play/Pause + timeline scrubber bar
 * so live edits to Title Card, Disclaimer, Script, JSON, or Assets are visible immediately.
 */
@Composable
fun PinnedStagePlayerHeader(
    state: StudioUiState,
    cameraFxEngine: CameraFxEngine,
    onPlayPause: () -> Unit,
    onPrevScene: () -> Unit,
    onNextScene: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleSfx: () -> Unit,
    onToggleSubtitles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUploadedActive = state.hasActiveVoiceover
    val hasScenes = state.episode.scenes.isNotEmpty()
    val episodeMs = if (!hasScenes && !isUploadedActive) {
        0L
    } else {
        maxOf(
            state.timelineSegments.lastOrNull()?.endMs ?: state.episode.totalDurationMs,
            if (isUploadedActive) state.voiceoverTrack?.durationMs ?: 0L else 0L
        ).coerceAtLeast(1000L)
    }
    val totalMs = (state.introOffsetMs + episodeMs).coerceAtLeast(1000L)
    val scene = state.activeScene
    val activeLine = state.activeLine
    val canRenderCanvas = !state.isExtractingAudio && (scene != null || state.shouldRenderIntroOnStage)
    val canPlayOrScrub = !state.isExtractingAudio && (hasScenes || state.introOffsetMs > 0L)
    var isFullscreenPreview by remember { mutableStateOf(false) }

    Surface(
        color = StudioSurface,
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("pinned_stage_header")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                // Compact 1-Line Stage HUD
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
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        state.isPlaying -> TerracottaSecondary
                                        canRenderCanvas -> PeacockTeal
                                        else -> MarigoldPrimary
                                    }
                                )
                        )
                        Text(
                            text = when {
                                state.isExtractingAudio -> "Decoding Uploaded Media..."
                                state.shouldRenderIntroOnStage && state.isShowingDisclaimer -> "INTRO • Opening Disclaimer (00:00–00:05)"
                                state.shouldRenderIntroOnStage && state.isShowingTitleCard -> "TITLE CARD • ${state.introConfig.resolvedMainTitle(state.episode.title)}"
                                scene != null -> "S${state.activeSceneIndex + 1}/${state.episode.scenes.size} • ${scene.title}"
                                else -> "Deshi Katha • 16:9 Live Stage"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    val activeSpeakerName = activeLine?.let {
                        CharacterCatalog.findById(it.speakerId, state.customRigs).name
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = StudioSurfaceElevated
                    ) {
                        val titleStartStr = formatTimecode(state.introConfig.disclaimerDurationMs)
                        val titleEndStr = formatTimecode(state.introConfig.totalIntroOffsetMs)
                        val headerTelemetry = when {
                            state.shouldRenderIntroOnStage && state.isShowingDisclaimer -> "00:00–00:05"
                            state.shouldRenderIntroOnStage && state.isShowingTitleCard -> "TITLE $titleStartStr–$titleEndStr"
                            activeSpeakerName != null -> "$activeSpeakerName • ${scene?.lighting?.label?.uppercase() ?: "DAY"}"
                            else -> "16:9 READY"
                        }
                        Text(
                            text = headerTelemetry,
                            style = MaterialTheme.typography.labelSmall,
                            color = MarigoldPrimary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    IconButton(
                        onClick = { isFullscreenPreview = true },
                        enabled = canRenderCanvas,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("fullscreen_preview_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = "Fullscreen preview",
                            tint = if (canRenderCanvas) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Exact 16:9 Live Animation Canvas Stage (or Clean Dark Empty State)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0A0A0F))
                        .border(1.dp, StudioOutline, RoundedCornerShape(10.dp))
                        .clickable(enabled = canPlayOrScrub, onClick = onPlayPause)
                        .testTag("animation_stage_canvas")
                ) {
                    when {
                        state.isExtractingAudio -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(color = PeacockTeal, strokeWidth = 3.dp)
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = state.extractionStatus ?: "Decoding uploaded audio & building scenes...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PeacockTeal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        canRenderCanvas -> {
                            // Read fxTriggerTick so editing Title Card, Disclaimer, or FX immediately redraws
                            val redrawKey = state.fxTriggerTick
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                if (redrawKey >= 0) {
                                    drawIntoCanvas { canvas ->
                                        when {
                                            state.shouldRenderIntroOnStage && state.isShowingDisclaimer -> {
                                                StageCompositor.renderOpeningDisclaimerFrame(
                                                    canvas = canvas.nativeCanvas,
                                                    targetWidth = size.width,
                                                    targetHeight = size.height,
                                                    introConfig = state.introConfig,
                                                    elapsedSec = state.playheadMs / 1000f
                                                )
                                            }
                                            state.shouldRenderIntroOnStage && state.isShowingTitleCard -> {
                                                StageCompositor.renderEpisodeTitleCardFrame(
                                                    canvas = canvas.nativeCanvas,
                                                    targetWidth = size.width,
                                                    targetHeight = size.height,
                                                    episode = state.episode,
                                                    introConfig = state.introConfig,
                                                    elapsedSec = (state.playheadMs - state.introConfig.disclaimerDurationMs) / 1000f
                                                )
                                            }
                                            scene != null -> {
                                                StageCompositor.renderFrame(
                                                    canvas = canvas.nativeCanvas,
                                                    targetWidth = size.width,
                                                    targetHeight = size.height,
                                                    scene = scene,
                                                    activeLine = activeLine,
                                                    timeSec = state.syncedEpisodePlayheadMs / 1000f,
                                                    isSpeaking = state.isSpeakingNow,
                                                    mouthShape = state.activeMouthShape,
                                                    customRigs = state.customRigs,
                                                    cameraFx = cameraFxEngine,
                                                    showSubtitle = state.showSubtitles,
                                                    introConfig = state.introConfig,
                                                    customAssets = state.customAssets
                                                )
                                            }
                                        }
                                        if (state.isPlaying) {
                                            val dipAlpha = StageCompositor.computeSceneTransitionDipAlpha(
                                                playheadMs = state.playheadMs,
                                                introConfig = state.introConfig,
                                                segments = state.timelineSegments,
                                                syncOffsetMs = state.syncOffsetMs
                                            )
                                            StageCompositor.drawCinematicTransitionDipOverlay(
                                                canvas = canvas.nativeCanvas,
                                                targetWidth = size.width,
                                                targetHeight = size.height,
                                                alpha01 = dipAlpha
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            // Clean Dark Empty Stage State (zero leftover demo scenes!)
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val stageLogoBmp = state.introConfig.effectiveLogoBitmap
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .border(1.5.dp, MarigoldPrimary.copy(alpha = 0.8f), CircleShape)
                                        .background(Color(0xFF060B24)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (stageLogoBmp != null && !stageLogoBmp.isRecycled) {
                                        Image(
                                            bitmap = stageLogoBmp.asImageBitmap(),
                                            contentDescription = "Deshi Katha circular logo",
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
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Upload MP4/MP3 + Director JSON to begin",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFF3F4F6),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("empty_stage_prompt")
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Edit Title Card or Disclaimer below for instant live preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Compact Play/Pause + Timeline Scrubber Bar pinned directly below 16:9 canvas
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        onClick = onPlayPause,
                        enabled = canPlayOrScrub,
                        shape = CircleShape,
                        color = if (canPlayOrScrub) MarigoldPrimary else StudioSurfaceElevated,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = if (canPlayOrScrub) Color(0xFF1A1200) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Text(
                        text = formatTimecode(state.playheadMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )

                    Slider(
                        value = if (canPlayOrScrub) (state.playheadMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { frac -> if (canPlayOrScrub) onSeek((frac * totalMs).toLong()) },
                        enabled = canPlayOrScrub,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("timeline_scrubber"),
                        colors = SliderDefaults.colors(
                            thumbColor = MarigoldPrimary,
                            activeTrackColor = MarigoldPrimary,
                            inactiveTrackColor = StudioSurfaceElevated
                        )
                    )

                    Text(
                        text = formatTimecode(if (hasScenes || state.shouldRenderIntroOnStage) totalMs else 0L),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )

                    IconButton(
                        onClick = onToggleSfx,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("toggle_sfx_button")
                    ) {
                        Icon(
                            if (state.sfxEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            contentDescription = "Toggle Comedy SFX",
                            tint = if (state.sfxEnabled) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onToggleSubtitles,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("toggle_subtitles_button")
                    ) {
                        Icon(
                            Icons.Default.ClosedCaption,
                            contentDescription = "Toggle subtitles",
                            tint = if (state.showSubtitles) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            HorizontalDivider(color = StudioOutline, thickness = 1.dp)
        }
    }

    if (isFullscreenPreview && canRenderCanvas) {
        FullscreenStagePreviewDialog(
            state = state,
            cameraFxEngine = cameraFxEngine,
            totalMs = totalMs,
            onPlayPause = onPlayPause,
            onPrevScene = onPrevScene,
            onNextScene = onNextScene,
            onSeek = onSeek,
            onToggleSubtitles = onToggleSubtitles,
            onDismiss = { isFullscreenPreview = false }
        )
    }
}

/**
 * Scrollable Stage Controls below the pinned 16:9 player:
 * Active Source indicator, Scene Skip, Live SFX/Camera FX Board, Fast 4K/1080p Render, Export MP4 & Direct YouTube Upload.
 */
@Composable
fun StageActionsAndFxPanel(
    state: StudioUiState,
    onPrevScene: () -> Unit,
    onNextScene: () -> Unit,
    onTriggerLiveSfx: (String) -> Unit,
    onTriggerLiveFx: (CameraCue) -> Unit,
    onExportVideo: () -> Unit,
    onSelectRenderQuality: (RenderQualityPreset) -> Unit,
    onFastRenderVideo: () -> Unit,
    onDirectUploadToYouTube: () -> Unit,
    onPickVideoFileForYouTube: () -> Unit,
    onOpenYouTubeUrl: (String) -> Unit,
    onCancelExport: () -> Unit,
    onShareExportedFile: (File) -> Unit,
    onClearUploadedAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUploadedActive = state.hasActiveVoiceover
    val activeLine = state.activeLine
    val hasScenes = state.episode.scenes.isNotEmpty()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("stage_actions_and_fx_panel"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Active Source Badge when user uploaded audio/MP4, Production Pack Director JSON, or Timeline JSON
            if ((isUploadedActive && state.voiceoverTrack != null) || state.isUsingTimelineJson || state.productionPackActive) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0A3330),
                    border = BorderStroke(1.dp, PeacockTeal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("active_source_audio_badge")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val sourceBadgeText = when {
                            state.productionPackActive && state.voiceoverTrack != null ->
                                "Active Source: Production Pack 1-to-1 (${state.productionPackSceneCount} Scenes • ${formatTimecode(state.voiceoverTrack.durationMs)})"
                            state.productionPackActive ->
                                "Active Source: Director JSON (${state.productionPackSceneCount} Scenes • ${state.productionPackCueCount} Cues)"
                            state.isUsingTimelineJson && state.voiceoverTrack != null ->
                                "Active Source: Timeline JSON + Voice MP3 (${formatTimecode(state.voiceoverTrack.durationMs)})"
                            state.isUsingTimelineJson ->
                                "Active Source: Timeline JSON (${state.timelineJsonSceneCount} Scenes • ${state.timelineJsonLineCount} Lines)"
                            else ->
                                "Active Source: Uploaded Audio (${formatTimecode(state.voiceoverTrack!!.durationMs)})"
                        }
                        Text(
                            text = sourceBadgeText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = PeacockTeal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            onClick = onClearUploadedAudio,
                            shape = RoundedCornerShape(6.dp),
                            color = StudioSurfaceElevated,
                            modifier = Modifier.testTag("clear_uploaded_audio_button")
                        ) {
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelSmall,
                                color = MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Scene Navigation + Live Comedy SFX & Camera FX Board Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIVE SFX & CAMERA FX BOARD",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                if (hasScenes) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onPrevScene,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("prev_scene_button")
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous scene", modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = "S${state.activeSceneIndex + 1}/${state.episode.scenes.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MarigoldPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = onNextScene,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("next_scene_button")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next scene", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QUICK_LIVE_FX.forEach { (cue, label) ->
                    val active = state.activeCameraCue == cue
                    Surface(
                        onClick = { onTriggerLiveFx(cue) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (active) PeacockTeal else StudioSurfaceElevated,
                        border = BorderStroke(1.dp, if (active) PeacockTeal else StudioOutline)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) Color(0xFF00201D) else PeacockTeal,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(5.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QUICK_LIVE_SFX.forEach { (sfxId, label) ->
                    val active = activeLine?.sfxId == sfxId
                    Surface(
                        onClick = { onTriggerLiveSfx(sfxId) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (active) MarigoldPrimary else StudioSurfaceVariant,
                        border = BorderStroke(1.dp, if (active) MarigoldPrimary else StudioOutline)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) Color(0xFF1A1200) else MarigoldPrimary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick Quality Toggle Strip for Fast Render (4K UHD 3840x2160 default / 1080p HD 1920x1080)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RENDER QUALITY:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                listOf(RenderQualityPreset.UHD_4K, RenderQualityPreset.FHD_1080).forEach { preset ->
                    val selected = state.selectedRenderQuality == preset
                    Surface(
                        onClick = { onSelectRenderQuality(preset) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) MarigoldPrimary else StudioSurfaceElevated,
                        border = BorderStroke(1.dp, if (selected) MarigoldPrimary else StudioOutline),
                        modifier = Modifier.testTag(
                            if (preset == RenderQualityPreset.UHD_4K) "quality_toggle_4k" else "quality_toggle_1080p"
                        )
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color(0xFF1A1200) else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Same-Size Export MP4 + ⚡ Fast 4K Render Buttons (+ Cancel if rendering)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onExportVideo,
                    enabled = !state.exportState.isExporting && hasScenes && !state.isExtractingAudio,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TerracottaSecondary,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_video_button")
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Export MP4",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onFastRenderVideo,
                    enabled = !state.exportState.isExporting && hasScenes && !state.isExtractingAudio,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarigoldPrimary,
                        contentColor = Color(0xFF1A1200)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("fast_4k_render_button")
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "⚡ Fast ${state.selectedRenderQuality.shortBadge} Render",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (state.exportState.isExporting) {
                    OutlinedButton(
                        onClick = onCancelExport,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel render", modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Matching Direct "▶ Upload to YouTube" Button + File Picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onDirectUploadToYouTube,
                    enabled = !state.isDirectUploadingToYouTube && !state.exportState.isExporting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = YouTubeRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("direct_youtube_upload_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.isDirectUploadingToYouTube) {
                            "Uploading ${(state.directYouTubeUploadProgress * 100).toInt()}%..."
                        } else {
                            "▶ Upload to YouTube"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onPickVideoFileForYouTube,
                    enabled = !state.isDirectUploadingToYouTube,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("pick_youtube_video_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Pick MP4 or WebM file for YouTube upload", modifier = Modifier.size(18.dp))
                }
            }

            if (state.pickedUploadVideoName != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Upload Source: ${state.pickedUploadVideoName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = PeacockTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Live YouTube Resumable Upload Progress + Clickable Link
            if (state.isDirectUploadingToYouTube) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { state.directYouTubeUploadProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = YouTubeRed,
                    trackColor = StudioSurfaceElevated
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = state.directYouTubeUploadStatus ?: "Uploading to YouTube...",
                    style = MaterialTheme.typography.labelSmall,
                    color = YouTubeRed,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (state.lastUploadedYouTubeUrl != null) {
                val ytUrl = state.lastUploadedYouTubeUrl
                Spacer(Modifier.height(6.dp))
                Surface(
                    onClick = { onOpenYouTubeUrl(ytUrl) },
                    shape = RoundedCornerShape(10.dp),
                    color = SuccessGreen.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, SuccessGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("uploaded_youtube_link_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live on YouTube — Tap to Open",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = SuccessGreen,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = ytUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Open YouTube video",
                            tint = SuccessGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Export Progress / Completed Share Banner
            if (state.exportState.isExporting) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { state.exportState.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MarigoldPrimary,
                    trackColor = StudioSurfaceElevated
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = state.exportState.statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MarigoldPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (state.exportState.lastExported != null) {
                val exported = state.exportState.lastExported
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val audioTag = if (exported.hasMixedAudio) "Voice+SFX" else "30fps"
                            Text(
                                text = "${exported.width}x${exported.height} MP4 Ready (${String.format("%.1f", exported.durationSec)}s • $audioTag)",
                                style = MaterialTheme.typography.labelLarge,
                                color = PeacockTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = exported.gallerySavedName?.let { "Saved: Movies/GramToonStudio/$it" } ?: exported.file.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { onShareExportedFile(exported.file) },
                            modifier = Modifier.testTag("share_mp4_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            if (state.exportState.errorMessage != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = state.exportState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun FullscreenStagePreviewDialog(
    state: StudioUiState,
    cameraFxEngine: CameraFxEngine,
    totalMs: Long,
    onPlayPause: () -> Unit,
    onPrevScene: () -> Unit,
    onNextScene: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleSubtitles: () -> Unit,
    onDismiss: () -> Unit
) {
    var showOverlayControls by remember { mutableStateOf(true) }
    val scene = state.activeScene
    val activeLine = state.activeLine
    if (scene == null && !state.shouldRenderIntroOnStage) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("fullscreen_preview_overlay")
        ) {
            // Centered exact 16:9 broadcast-clean stage canvas (zero HUD/debug pills!)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showOverlayControls = !showOverlayControls },
                contentAlignment = Alignment.Center
            ) {
                val targetAspect = 16f / 9f
                val availableAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else targetAspect
                val stageModifier = if (availableAspect > targetAspect) {
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(targetAspect)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(targetAspect)
                }

                val redrawKey = state.fxTriggerTick
                Canvas(
                    modifier = stageModifier
                        .background(Color.Black)
                        .testTag("fullscreen_stage_canvas")
                ) {
                    if (redrawKey >= 0) {
                        drawIntoCanvas { canvas ->
                            when {
                                state.shouldRenderIntroOnStage && state.isShowingDisclaimer -> {
                                    StageCompositor.renderOpeningDisclaimerFrame(
                                        canvas = canvas.nativeCanvas,
                                        targetWidth = size.width,
                                        targetHeight = size.height,
                                        introConfig = state.introConfig,
                                        elapsedSec = state.playheadMs / 1000f
                                    )
                                }
                                state.shouldRenderIntroOnStage && state.isShowingTitleCard -> {
                                    StageCompositor.renderEpisodeTitleCardFrame(
                                        canvas = canvas.nativeCanvas,
                                        targetWidth = size.width,
                                        targetHeight = size.height,
                                        episode = state.episode,
                                        introConfig = state.introConfig,
                                        elapsedSec = (state.playheadMs - state.introConfig.disclaimerDurationMs) / 1000f
                                    )
                                }
                                scene != null -> {
                                    StageCompositor.renderFrame(
                                        canvas = canvas.nativeCanvas,
                                        targetWidth = size.width,
                                        targetHeight = size.height,
                                        scene = scene,
                                        activeLine = activeLine,
                                        timeSec = state.syncedEpisodePlayheadMs / 1000f,
                                        isSpeaking = state.isSpeakingNow,
                                        mouthShape = state.activeMouthShape,
                                        customRigs = state.customRigs,
                                        cameraFx = cameraFxEngine,
                                        showSubtitle = state.showSubtitles,
                                        introConfig = state.introConfig,
                                        customAssets = state.customAssets
                                    )
                                }
                            }
                            if (state.isPlaying) {
                                val dipAlpha = StageCompositor.computeSceneTransitionDipAlpha(
                                    playheadMs = state.playheadMs,
                                    introConfig = state.introConfig,
                                    segments = state.timelineSegments,
                                    syncOffsetMs = state.syncOffsetMs
                                )
                                StageCompositor.drawCinematicTransitionDipOverlay(
                                    canvas = canvas.nativeCanvas,
                                    targetWidth = size.width,
                                    targetHeight = size.height,
                                    alpha01 = dipAlpha
                                )
                            }
                        }
                    }
                }
            }

            // Floating Exit Fullscreen (✕) button top-right
            if (showOverlayControls) {
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = Color(0xCC12101C),
                    border = BorderStroke(1.dp, Color(0x88FFFFFF)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .safeDrawingPadding()
                        .padding(14.dp)
                        .size(48.dp)
                        .testTag("exit_fullscreen_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Exit fullscreen",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Floating clean bottom cinema transport controls
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xCC12101C),
                    border = BorderStroke(1.dp, Color(0x55FFFFFF)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatTimecode(state.playheadMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                            Slider(
                                value = (state.playheadMs.toFloat() / totalMs).coerceIn(0f, 1f),
                                onValueChange = { frac -> onSeek((frac * totalMs).toLong()) },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp),
                                colors = SliderDefaults.colors(
                                    thumbColor = MarigoldPrimary,
                                    activeTrackColor = MarigoldPrimary,
                                    inactiveTrackColor = Color(0x55FFFFFF)
                                )
                            )
                            Text(
                                text = formatTimecode(totalMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(onClick = onPrevScene) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous scene", tint = Color.White)
                                }
                                Surface(
                                    onClick = onPlayPause,
                                    shape = CircleShape,
                                    color = MarigoldPrimary,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("fullscreen_play_pause_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                                            tint = Color(0xFF1A1200)
                                        )
                                    }
                                }
                                IconButton(onClick = onNextScene) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "Next scene", tint = Color.White)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onToggleSubtitles) {
                                    Icon(
                                        Icons.Default.ClosedCaption,
                                        contentDescription = "Toggle subtitles",
                                        tint = if (state.showSubtitles) MarigoldPrimary else Color(0x99FFFFFF)
                                    )
                                }
                                IconButton(onClick = onDismiss) {
                                    Icon(
                                        Icons.Default.FullscreenExit,
                                        contentDescription = "Exit fullscreen",
                                        tint = Color.White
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

@Composable
fun VisualTimelinePanel(
    state: StudioUiState,
    onSelectScene: (Int) -> Unit,
    onSeekMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val episodeMs = maxOf(
        state.timelineSegments.lastOrNull()?.endMs ?: 1L,
        if (state.hasActiveVoiceover) state.voiceoverTrack?.durationMs ?: 0L else 0L
    ).coerceAtLeast(1L)
    val totalMs = state.introOffsetMs + episodeMs

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-Timeline & Tracks",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${state.episode.scenes.size} Scenes • ${formatTimecode(totalMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MarigoldPrimary,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Track 1: Intro + Scene Blocks
            Text("INTRO & SCENES TRACK", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.introOffsetMs > 0L) {
                    val isIntroActive = state.isShowingDisclaimer || state.isShowingTitleCard
                    Surface(
                        onClick = { onSeekMs(0L) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isIntroActive) PeacockTeal else Color(0xFF0A2A28),
                        border = BorderStroke(1.dp, PeacockTeal),
                        modifier = Modifier.testTag("timeline_intro_card")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "Intro • 00:00",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isIntroActive) Color(0xFF00201D) else PeacockTeal,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = if (state.introConfig.includeTitleCard) "Disclaimer + Title" else "5s Disclaimer",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isIntroActive) Color(0xFF00201D) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = if (state.introConfig.hasIntroMusic) "${state.introOffsetMs / 1000}s • Theme Fade" else "${state.introOffsetMs / 1000}s Card",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isIntroActive) Color(0xFF003630) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                state.episode.scenes.forEachIndexed { idx, scene ->
                    val isSelected = !state.isShowingDisclaimer && !state.isShowingTitleCard && idx == state.activeSceneIndex
                    Surface(
                        onClick = { onSelectScene(idx) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MarigoldPrimary else StudioSurfaceVariant,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) MarigoldPrimary else StudioOutline
                        ),
                        modifier = Modifier.testTag("timeline_scene_$idx")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "Scene ${idx + 1} • ${formatTimecode(state.introOffsetMs + (scene.startSec * 1000).toLong())}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) Color(0xFF1A1200) else MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = scene.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) Color(0xFF1A1200) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = "${scene.backgroundId} • ${scene.lighting.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) Color(0xFF3E2B00) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Track 2: Character & Dialogue Lip-Sync Blocks
            Text("CHARACTER DIALOGUE & CAMERA TRACK", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.timelineSegments.forEach { seg ->
                    val isCurrent = !state.isShowingDisclaimer && !state.isShowingTitleCard &&
                        seg.sceneIndex == state.activeSceneIndex && seg.lineIndex == state.activeLineIndex
                    val speaker = CharacterCatalog.findById(seg.line.speakerId, state.customRigs)
                    Surface(
                        onClick = { onSeekMs(state.introOffsetMs + seg.startMs) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isCurrent) Color(0xFF14423E) else StudioSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (isCurrent) PeacockTeal else StudioOutline
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .width(164.dp)
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = speaker.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCurrent) PeacockTeal else MarigoldPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatTimecode(state.introOffsetMs + seg.startMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TerracottaSecondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Text(
                                text = seg.line.text,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${seg.line.cameraCue.label}${seg.line.sfxId?.let { " • $it" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Track 3: Audio / Lip-Sync Waveform Visualizer
            val waveLabel = state.voiceoverTrack?.let { "PCM MASTER-CLOCK WAVEFORM • ${it.fileName}" } ?: "AI VOICE & LIP-SYNC WAVEFORM"
            Text(
                text = waveLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioObsidian)
                    .border(1.dp, StudioOutline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                val playheadFrac = (state.playheadMs.toFloat() / totalMs).coerceIn(0f, 1f)
                val bars = state.voiceoverTrack?.amplitudeEnvelope ?: List(64) { i ->
                    (0.2f + 0.7f * abs(sin(i * 0.55f + 0.4f))).coerceIn(0.15f, 0.95f)
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = size.width / bars.size
                    val midY = size.height / 2f
                    bars.forEachIndexed { idx, amp ->
                        val x = idx * step + step * 0.5f
                        val barH = amp * size.height * 0.85f
                        val passed = (idx.toFloat() / bars.size) <= playheadFrac
                        drawLine(
                            color = if (passed) PeacockTeal else Color(0xFF3E3858),
                            start = Offset(x, midY - barH / 2f),
                            end = Offset(x, midY + barH / 2f),
                            strokeWidth = (step * 0.55f).coerceAtLeast(2.5f)
                        )
                    }
                    val px = playheadFrac * size.width
                    drawLine(
                        color = MarigoldPrimary,
                        start = Offset(px, 0f),
                        end = Offset(px, size.height),
                        strokeWidth = 3f
                    )
                }
            }
        }
    }
}

@Composable
fun SyncOffsetAndAnchorCard(
    state: StudioUiState,
    onNudgeOffsetMs: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onAnchorSceneStartToCurrentAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val offsetSec = state.syncOffsetMs / 1000f
    val offsetLabel = when {
        state.syncOffsetMs > 0L -> "+${String.format("%.1f", offsetSec)}s"
        state.syncOffsetMs < 0L -> "${String.format("%.1f", offsetSec)}s"
        else -> "0.0s"
    }
    val sceneNum = state.activeSceneIndex + 1
    val audioClock = formatTimecode(state.episodePlayheadMs)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sync_offset_anchor_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SYNC OFFSET & SCENE ANCHOR",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = PeacockTeal,
                    maxLines = 1,
                    softWrap = false
                )
                if (state.introOffsetMs > 0L) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioSurfaceElevated
                    ) {
                        Text(
                            text = "Intro +${state.introOffsetMs / 1000L}s Auto",
                            style = MaterialTheme.typography.labelSmall,
                            color = MarigoldPrimary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onNudgeOffsetMs(-500L) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sync_offset_minus")
                ) {
                    Text(
                        text = "-0.5s",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MarigoldPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Surface(
                    onClick = onResetOffset,
                    shape = RoundedCornerShape(10.dp),
                    color = if (state.syncOffsetMs != 0L) Color(0xFF14423E) else StudioSurfaceElevated,
                    border = BorderStroke(1.dp, if (state.syncOffsetMs != 0L) PeacockTeal else StudioOutline),
                    modifier = Modifier
                        .weight(1.1f)
                        .height(48.dp)
                        .testTag("sync_offset_reset")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Offset: $offsetLabel",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (state.syncOffsetMs != 0L) PeacockTeal else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                OutlinedButton(
                    onClick = { onNudgeOffsetMs(500L) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sync_offset_plus")
                ) {
                    Text(
                        text = "+0.5s",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MarigoldPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Button(
                onClick = onAnchorSceneStartToCurrentAudio,
                enabled = state.episode.scenes.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF0F3D39),
                    contentColor = PeacockTeal
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("anchor_scene_start_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Set Scene $sceneNum Start to Current Audio Time ($audioClock)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CastAndSceneEditorCard(
    state: StudioUiState,
    onSetLeftCharacter: (String) -> Unit,
    onSetRightCharacter: (String) -> Unit,
    onSwapLeftRight: () -> Unit,
    onSelectBackground: (String) -> Unit,
    onToggleBackgroundLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scene = state.activeScene ?: return
    val sortedCast = scene.charactersPresent.sortedBy { it.xNorm }
    val leftPlacement = sortedCast.firstOrNull()
    val rightPlacement = sortedCast.lastOrNull()?.takeIf { it.characterId != leftPlacement?.characterId }
    val leftRig = leftPlacement?.let { CharacterCatalog.findById(it.characterId, state.customRigs) }
    val rightRig = rightPlacement?.let { CharacterCatalog.findById(it.characterId, state.customRigs) }

    // 0 = closed, 1 = editing Left character, 2 = editing Right character
    var pickingSlot by remember(state.activeSceneIndex) { mutableStateOf(0) }
    val sceneDurationSec = (scene.endSec - scene.startSec).coerceAtLeast(1f).toInt()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cast_and_scene_editor_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: Title + Active Scene duration + Background Lock toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cast & Scene Editor",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Scene ${state.activeSceneIndex + 1} (${sceneDurationSec}s) • Consistent Left/Right Cast",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    onClick = onToggleBackgroundLock,
                    shape = RoundedCornerShape(10.dp),
                    color = if (scene.backgroundLocked) Color(0xFF0A3330) else StudioSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (scene.backgroundLocked) PeacockTeal else StudioOutline
                    ),
                    modifier = Modifier.testTag("lock_bg_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (scene.backgroundLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = if (scene.backgroundLocked) "Background locked" else "Background unlocked",
                            tint = if (scene.backgroundLocked) PeacockTeal else MarigoldPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (scene.backgroundLocked) "BG Locked" else "Lock BG",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (scene.backgroundLocked) PeacockTeal else MarigoldPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Left Character <-> Swap <-> Right Character Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Left Stage Character Button
                val leftSelected = pickingSlot == 1
                Surface(
                    onClick = { pickingSlot = if (pickingSlot == 1) 0 else 1 },
                    shape = RoundedCornerShape(12.dp),
                    color = if (leftSelected) Color(0xFF2B2108) else StudioSurfaceVariant,
                    border = BorderStroke(
                        width = if (leftSelected) 1.5.dp else 1.dp,
                        color = if (leftSelected) MarigoldPrimary else StudioOutline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_left_character_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(leftRig?.primaryClothColor ?: 0xFFF5A623.toInt()))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LEFT STAGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = leftRig?.name ?: "Select Cast",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Swap Left & Right Characters Button (48dp touch target)
                Surface(
                    onClick = onSwapLeftRight,
                    shape = CircleShape,
                    color = StudioSurfaceElevated,
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("swap_cast_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "Swap Left and Right characters",
                            tint = PeacockTeal,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Right Stage Character Button
                val rightSelected = pickingSlot == 2
                Surface(
                    onClick = { pickingSlot = if (pickingSlot == 2) 0 else 2 },
                    shape = RoundedCornerShape(12.dp),
                    color = if (rightSelected) Color(0xFF0A3330) else StudioSurfaceVariant,
                    border = BorderStroke(
                        width = if (rightSelected) 1.5.dp else 1.dp,
                        color = if (rightSelected) PeacockTeal else StudioOutline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_right_character_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(rightRig?.primaryClothColor ?: 0xFF14B8A6.toInt()))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "RIGHT STAGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = rightRig?.name ?: "Select Cast",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Expandable Inline Character Picker when Left or Right slot is tapped
            if (pickingSlot == 1 || pickingSlot == 2) {
                val isEditingLeft = pickingSlot == 1
                val currentSlotId = if (isEditingLeft) leftRig?.id else rightRig?.id
                val oppositeSlotId = if (isEditingLeft) rightRig?.id else leftRig?.id
                Text(
                    text = if (isEditingLeft) "TAP CHARACTER FOR LEFT STAGE (NO DUPLICATES)" else "TAP CHARACTER FOR RIGHT STAGE (NO DUPLICATES)",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isEditingLeft) MarigoldPrimary else PeacockTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.allCharacters.take(24).forEach { rig ->
                        val isCurrent = rig.id == currentSlotId
                        val isOpposite = rig.id == oppositeSlotId
                        Surface(
                            onClick = {
                                if (isEditingLeft) onSetLeftCharacter(rig.id) else onSetRightCharacter(rig.id)
                                pickingSlot = 0
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                isCurrent -> if (isEditingLeft) MarigoldPrimary else PeacockTeal
                                isOpposite -> StudioSurfaceElevated
                                else -> StudioSurfaceVariant
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isCurrent -> if (isEditingLeft) MarigoldPrimary else PeacockTeal
                                    isOpposite -> TerracottaSecondary
                                    else -> StudioOutline
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(rig.primaryClothColor))
                                )
                                Text(
                                    text = if (isOpposite) "${rig.name} (Swap)" else rig.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isCurrent) Color(0xFF121018) else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            // Locked Background Set Strip for the Active Story Scene
            Text(
                text = "LOCKED SCENE BACKGROUND (${scene.lighting.label.uppercase()})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssetRegistry.backgrounds.forEach { bg ->
                    val isSelectedBg = bg.id == scene.backgroundId
                    Surface(
                        onClick = { onSelectBackground(bg.id) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelectedBg) MarigoldPrimary else StudioSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (isSelectedBg) MarigoldPrimary else StudioOutline
                        ),
                        modifier = Modifier.testTag("scene_bg_chip_${bg.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isSelectedBg && scene.backgroundLocked) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = Color(0xFF1A1200),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = bg.name,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelectedBg) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelectedBg) Color(0xFF1A1200) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

fun formatTimecode(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%02d:%02d", mins, secs)
}
