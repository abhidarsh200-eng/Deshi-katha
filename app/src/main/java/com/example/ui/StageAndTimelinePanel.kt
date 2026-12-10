package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.engine.CameraFxEngine
import com.example.engine.StageCompositor
import com.example.engine.ViralSignatureFxEngine
import com.example.model.CameraCue
import com.example.model.RenderQualityPreset
import com.example.model.StageAspectPreset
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
import kotlinx.coroutines.delay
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
 * Decoupled fixed-resolution offscreen Bitmap renderer (1280x720 Landscape / 720x1280 Portrait, DPR = 1).
 * NEVER reallocates or destroys buffers inside window resize or orientation-change listeners.
 */
internal class DecoupledPreviewStageRenderer {
    private var landscapeBuffer: Bitmap? = null
    private var landscapeCanvas: android.graphics.Canvas? = null
    private var portraitBuffer: Bitmap? = null
    private var portraitCanvas: android.graphics.Canvas? = null

    private val blitPaint = android.graphics.Paint(
        android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
    )
    private val blitDstRect = android.graphics.RectF()

    private fun obtainBuffer(preset: StageAspectPreset): Pair<Bitmap, android.graphics.Canvas> {
        return if (preset == StageAspectPreset.PORTRAIT_9_16) {
            val bmp = portraitBuffer?.takeIf { !it.isRecycled } ?: Bitmap.createBitmap(
                preset.previewWidth,
                preset.previewHeight,
                Bitmap.Config.ARGB_8888
            ).also {
                portraitBuffer = it
                portraitCanvas = android.graphics.Canvas(it)
            }
            val canvas = portraitCanvas ?: android.graphics.Canvas(bmp).also { portraitCanvas = it }
            bmp to canvas
        } else {
            val bmp = landscapeBuffer?.takeIf { !it.isRecycled } ?: Bitmap.createBitmap(
                preset.previewWidth,
                preset.previewHeight,
                Bitmap.Config.ARGB_8888
            ).also {
                landscapeBuffer = it
                landscapeCanvas = android.graphics.Canvas(it)
            }
            val canvas = landscapeCanvas ?: android.graphics.Canvas(bmp).also { landscapeCanvas = it }
            bmp to canvas
        }
    }

    fun renderFrameToFixedBuffer(
        state: StudioUiState,
        cameraFxEngine: CameraFxEngine,
        context: Context,
        aspectOverride: StageAspectPreset? = null,
        onHitMapReady: ((StageCompositor.StageFrameHitMap) -> Unit)? = null
    ): Bitmap {
        val effectivePreset = aspectOverride ?: state.stageAspectPreset
        val (bmp, nativeCanvas) = obtainBuffer(effectivePreset)
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val scene = state.activeScene
        val activeLine = state.activeLine

        nativeCanvas.drawColor(android.graphics.Color.BLACK, android.graphics.PorterDuff.Mode.SRC)
        when {
            state.shouldRenderIntroOnStage && state.isShowingDisclaimer -> {
                StageCompositor.renderOpeningDisclaimerFrame(
                    canvas = nativeCanvas,
                    targetWidth = w,
                    targetHeight = h,
                    introConfig = state.introConfig,
                    elapsedSec = state.playheadMs / 1000f
                )
            }
            state.shouldRenderIntroOnStage && state.isShowingTitleCard -> {
                StageCompositor.renderEpisodeTitleCardFrame(
                    canvas = nativeCanvas,
                    targetWidth = w,
                    targetHeight = h,
                    episode = state.episode,
                    introConfig = state.introConfig,
                    elapsedSec = (state.playheadMs - state.introConfig.disclaimerDurationMs) / 1000f
                )
            }
            state.shouldRenderOutroOnStage -> {
                StageCompositor.renderBrandedOutroFrame(
                    canvas = nativeCanvas,
                    targetWidth = w,
                    targetHeight = h,
                    introConfig = state.introConfig,
                    outroElapsedSec = ((state.playheadMs - state.outroStartMs).coerceAtLeast(0L)) / 1000f,
                    context = context
                )
            }
            scene != null -> {
                StageCompositor.renderFrame(
                    canvas = nativeCanvas,
                    targetWidth = w,
                    targetHeight = h,
                    scene = scene,
                    activeLine = activeLine,
                    timeSec = state.syncedEpisodePlayheadMs / 1000f,
                    isSpeaking = state.isSpeakingNow,
                    mouthShape = state.activeMouthShape,
                    customRigs = state.customRigs,
                    cameraFx = cameraFxEngine,
                    showSubtitle = state.showSubtitles,
                    introConfig = state.introConfig,
                    customAssets = state.customAssets,
                    renderMode = state.stageRenderMode,
                    viralFxConfig = state.viralFxConfig,
                    episodeShoutouts = state.episode.viewerShoutouts,
                    episodeEasterEggs = state.episode.easterEggs,
                    isShortVerticalMode = effectivePreset == StageAspectPreset.PORTRAIT_9_16,
                    isSceneEditMode = state.isSceneEditMode,
                    selectedActorIndex = state.selectedEditorActorIndex,
                    selectedPropId = state.selectedEditorPropId,
                    onHitMapReady = onHitMapReady
                )
            }
        }
        if (effectivePreset != StageAspectPreset.PORTRAIT_9_16) {
            val whipState = StageCompositor.computeSceneTransitionWhipState(
                playheadMs = state.playheadMs,
                introConfig = state.introConfig,
                segments = state.timelineSegments,
                syncOffsetMs = state.syncOffsetMs
            )
            if (whipState.intensity01 > 0.005f) {
                StageCompositor.drawCinematicWhipPanTransitionOverlay(
                    canvas = nativeCanvas,
                    targetWidth = w,
                    targetHeight = h,
                    state = whipState
                )
            }
        }
        return bmp
    }

    fun blitToComposeCanvas(
        bitmap: Bitmap,
        nativeCanvas: android.graphics.Canvas,
        width: Float,
        height: Float
    ) {
        if (bitmap.isRecycled || width <= 0f || height <= 0f) return
        blitDstRect.set(0f, 0f, width, height)
        blitPaint.alpha = 255
        nativeCanvas.drawBitmap(bitmap, null, blitDstRect, blitPaint)
    }

    fun release() {
        runCatching { landscapeBuffer?.recycle() }
        runCatching { portraitBuffer?.recycle() }
        landscapeBuffer = null
        landscapeCanvas = null
        portraitBuffer = null
        portraitCanvas = null
    }
}

/**
 * Sticky / Pinned Animation Preview Stage Header.
 * Decouples fixed offscreen rendering (1280x720 Landscape / 720x1280 Portrait, DPR = 1)
 * from UI layout display size inside `#stage-wrapper` aspect containment so rotating or
 * toggling Landscape/Portrait never stretches, crops, or stalls the main thread.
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
    onToggleStageAspect: () -> Unit = {},
    onToggleSceneEditMode: (Boolean) -> Unit = {},
    onSelectEditorActor: (Int?) -> Unit = {},
    onMoveEditorActor: (Int, Float, Float, com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = { _, _, _, _ -> },
    onAddEditorCharacter: (String, com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = { _, _ -> },
    onFlipEditorActorFacing: (com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = {},
    onRemoveEditorActor: (com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = {},
    onResetEditorAutoLayout: () -> Unit = {},
    phuleraCallbacks: PhuleraEditorCallbacks = PhuleraEditorCallbacks(),
    modifier: Modifier = Modifier
) {
    val outroContext = LocalContext.current
    val previewRenderer = remember { DecoupledPreviewStageRenderer() }
    val latestHitMapRef = remember { java.util.concurrent.atomic.AtomicReference<StageCompositor.StageFrameHitMap?>(null) }
    var lastHitMapState by remember { mutableStateOf<StageCompositor.StageFrameHitMap?>(null) }
    DisposableEffect(Unit) {
        onDispose { previewRenderer.release() }
    }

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
    val outroMs = if (state.introConfig.includeBrandedOutro && (hasScenes || isUploadedActive || state.isPreviewingOutroOnEmptyStage)) {
        state.introConfig.outroDurationMs
    } else 0L
    val totalMs = (state.introOffsetMs + episodeMs + outroMs).coerceAtLeast(1000L)
    val scene = state.activeScene
    val activeLine = state.activeLine
    val canRenderCanvas = !state.isExtractingAudio && (scene != null || state.shouldRenderIntroOnStage || state.shouldRenderOutroOnStage)
    val canEditCurrentScene = canRenderCanvas && scene != null && activeLine != null && !state.shouldRenderIntroOnStage && !state.shouldRenderOutroOnStage
    val canPlayOrScrub = !state.isExtractingAudio && (hasScenes || state.introOffsetMs > 0L || state.shouldRenderOutroOnStage)
    var isFullscreenPreview by rememberSaveable { mutableStateOf(false) }
    var fullscreenForceLandscape by rememberSaveable { mutableStateOf(false) }
    var inlineStageSize by remember { mutableStateOf(IntSize.Zero) }

    // Monotonic frame revision read inside Canvas DrawScope so reused offscreen Bitmaps ALWAYS trigger a live blit!
    val frameRevision = remember(
        state.playheadMs,
        state.fxTriggerTick,
        state.stageAspectPreset,
        state.stageRenderMode,
        state.showSubtitles,
        state.activeSceneIndex,
        state.activeLineIndex,
        state.isPlaying,
        state.activeMouthShape,
        state.isSpeakingNow,
        state.introConfig,
        state.episode,
        state.customAssets.size,
        state.isSceneEditMode,
        state.selectedEditorActorIndex,
        state.selectedEditorPropId,
        state.editorUndoCount,
        inlineStageSize
    ) {
        state.playheadMs * 31L + state.fxTriggerTick * 997L +
            state.activeSceneIndex * 17L + state.activeLineIndex * 13L +
            state.stageAspectPreset.ordinal * 7L + state.stageRenderMode.ordinal * 3L +
            inlineStageSize.width.toLong() + inlineStageSize.height.toLong()
    }

    val effectiveCanRenderCanvas = canRenderCanvas

    val renderedPreviewBitmap = remember(effectiveCanRenderCanvas, frameRevision) {
        if (effectiveCanRenderCanvas) {
            previewRenderer.renderFrameToFixedBuffer(
                state = state,
                cameraFxEngine = cameraFxEngine,
                context = outroContext,
                onHitMapReady = { hitMap ->
                    latestHitMapRef.set(hitMap)
                    lastHitMapState = hitMap
                }
            )
        } else {
            null
        }
    }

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
                                state.shouldRenderOutroOnStage -> "OUTRO • Subscribe to DESHI KATHA"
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
                            state.shouldRenderOutroOnStage -> "OUTRO 5.5s"
                            activeSpeakerName != null -> "$activeSpeakerName • ${state.stageAspectPreset.ratioLabel}"
                            else -> "${state.stageAspectPreset.ratioLabel} READY"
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
                    Spacer(modifier = Modifier.width(6.dp))
                    val isPortraitPreset = state.stageAspectPreset == StageAspectPreset.PORTRAIT_9_16
                    Surface(
                        onClick = {
                            if (canRenderCanvas) {
                                if (isPortraitPreset) onToggleStageAspect()
                                fullscreenForceLandscape = true
                                isFullscreenPreview = true
                            } else {
                                onToggleStageAspect()
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isPortraitPreset) PeacockTeal.copy(alpha = 0.16f) else StudioSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (isPortraitPreset) PeacockTeal.copy(alpha = 0.7f) else StudioOutline
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("stage_aspect_toggle_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (isPortraitPreset) Icons.Default.CropPortrait else Icons.Default.CropLandscape,
                                contentDescription = "Open Landscape Stage",
                                tint = if (isPortraitPreset) PeacockTeal else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Landscape",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isPortraitPreset) PeacockTeal else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    // One-Tap Interactive Scene Editor Toggle right next to Full
                    Surface(
                        onClick = { onToggleSceneEditMode(!state.isSceneEditMode) },
                        enabled = canEditCurrentScene || state.isSceneEditMode,
                        shape = RoundedCornerShape(8.dp),
                        color = if (state.isSceneEditMode) MarigoldPrimary else StudioSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            when {
                                state.isSceneEditMode -> MarigoldPrimary
                                canEditCurrentScene -> PeacockTeal.copy(alpha = 0.7f)
                                else -> StudioOutline
                            }
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_scene_toggle_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (state.isSceneEditMode) Icons.Default.Check else Icons.Default.Edit,
                                contentDescription = if (state.isSceneEditMode) "Done Editing Scene" else "Edit Scene",
                                tint = when {
                                    state.isSceneEditMode -> Color(0xFF1A1200)
                                    canEditCurrentScene -> PeacockTeal
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (state.isSceneEditMode) "Editing" else "Edit",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    state.isSceneEditMode -> Color(0xFF1A1200)
                                    canEditCurrentScene -> PeacockTeal
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Surface(
                        onClick = {
                            fullscreenForceLandscape = false
                            isFullscreenPreview = true
                        },
                        enabled = canRenderCanvas,
                        shape = RoundedCornerShape(8.dp),
                        color = if (canRenderCanvas) MarigoldPrimary.copy(alpha = 0.16f) else StudioSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (canRenderCanvas) MarigoldPrimary.copy(alpha = 0.7f) else StudioOutline
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("fullscreen_preview_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = "Open Fullscreen Player",
                                tint = if (canRenderCanvas) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Full",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (canRenderCanvas) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // `#stage-wrapper` equivalent: solid black viewport with centered aspect-ratio containment
                // Display size is strictly decoupled from fixed internal preview buffer (1280x720 / 720x1280, 1.0x DPR)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black)
                        .border(
                            width = if (state.isSceneEditMode) 2.dp else 1.dp,
                            color = if (state.isSceneEditMode) MarigoldPrimary else StudioOutline,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .onSizeChanged { newSize ->
                            if (newSize.width > 0 && newSize.height > 0 && newSize != inlineStageSize) {
                                inlineStageSize = newSize
                            }
                        }
                        .then(
                            if (!state.isSceneEditMode) {
                                Modifier.clickable(enabled = canPlayOrScrub, onClick = onPlayPause)
                            } else {
                                Modifier
                            }
                        )
                        .testTag("animation_stage_canvas"),
                    contentAlignment = Alignment.Center
                ) {
                    val targetAspect = state.stageAspectPreset.aspectRatio
                    val availableAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else targetAspect
                    val containedModifier = if (availableAspect > targetAspect) {
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(targetAspect)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(targetAspect)
                    }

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

                        effectiveCanRenderCanvas && renderedPreviewBitmap != null -> {
                            val frameBmp = renderedPreviewBitmap
                            val editorGestureModifier = if (state.isSceneEditMode) {
                                Modifier.pointerInput(state.isSceneEditMode, activeLine?.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val hitMap = latestHitMapRef.get() ?: return@awaitEachGesture
                                        val (lx, ly) = hitMap.screenToLogical(
                                            canvasX = down.position.x,
                                            canvasY = down.position.y,
                                            canvasW = size.width.toFloat(),
                                            canvasH = size.height.toFloat()
                                        )
                                        val hitActorIdx = hitMap.hitTestActorIndex(lx, ly)
                                        if (hitActorIdx != null) {
                                            down.consume()
                                            onSelectEditorActor(hitActorIdx)
                                            var recordedDragUndo = false
                                            drag(down.id) { change ->
                                                if (!recordedDragUndo) {
                                                    recordedDragUndo = true
                                                    phuleraCallbacks.onBeginEditorDrag()
                                                }
                                                val activeMap = latestHitMapRef.get() ?: hitMap
                                                val (dlx, dly) = activeMap.screenToLogical(
                                                    canvasX = change.position.x,
                                                    canvasY = change.position.y,
                                                    canvasW = size.width.toFloat(),
                                                    canvasH = size.height.toFloat()
                                                )
                                                val (wx, wz) = activeMap.logicalToWorldXZ(dlx, dly)
                                                onMoveEditorActor(hitActorIdx, wx, wz, activeMap.resolvedState)
                                                change.consume()
                                            }
                                        } else {
                                            val hitPropId = hitMap.hitTestPropId(lx, ly)
                                            if (hitPropId != null) {
                                                down.consume()
                                                phuleraCallbacks.onSelectEditorProp(hitPropId)
                                                var recordedDragUndo = false
                                                drag(down.id) { change ->
                                                    if (!recordedDragUndo) {
                                                        recordedDragUndo = true
                                                        phuleraCallbacks.onBeginEditorDrag()
                                                    }
                                                    val activeMap = latestHitMapRef.get() ?: hitMap
                                                    val (dlx, dly) = activeMap.screenToLogical(
                                                        canvasX = change.position.x,
                                                        canvasY = change.position.y,
                                                        canvasW = size.width.toFloat(),
                                                        canvasH = size.height.toFloat()
                                                    )
                                                    val (wx, wz) = activeMap.logicalToWorldXZ(dlx, dly)
                                                    phuleraCallbacks.onMoveEditorProp(hitPropId, wx, wz)
                                                    change.consume()
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }
                            Canvas(modifier = containedModifier.then(editorGestureModifier)) {
                                // Read frameRevision inside DrawScope so reused Bitmap buffers ALWAYS re-blit live!
                                if (frameRevision != Long.MIN_VALUE && size.width > 0f && size.height > 0f) {
                                    drawIntoCanvas { canvas ->
                                        previewRenderer.blitToComposeCanvas(
                                            bitmap = frameBmp,
                                            nativeCanvas = canvas.nativeCanvas,
                                            width = size.width,
                                            height = size.height
                                        )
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

                // Compact, Touch-Friendly Floating Scene Editor Dock directly below canvas
                AnimatedVisibility(
                    visible = state.isSceneEditMode && canEditCurrentScene,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    UpgradedSceneEditorDock(
                        state = state,
                        hitMap = lastHitMapState,
                        onAddCharacter = { charId ->
                            onAddEditorCharacter(charId, latestHitMapRef.get()?.resolvedState)
                        },
                        onFlipFacing = {
                            onFlipEditorActorFacing(latestHitMapRef.get()?.resolvedState)
                        },
                        onRemoveSelected = {
                            onRemoveEditorActor(latestHitMapRef.get()?.resolvedState)
                        },
                        onResetAutoLayout = onResetEditorAutoLayout,
                        onDoneEditing = { onToggleSceneEditMode(false) },
                        editorCallbacks = phuleraCallbacks
                    )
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
                        text = formatTimecode(if (hasScenes || state.shouldRenderIntroOnStage || state.shouldRenderOutroOnStage) totalMs else 0L),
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
        LandscapeStageModal(
            state = state,
            cameraFxEngine = cameraFxEngine,
            previewRenderer = previewRenderer,
            forceLandscape = fullscreenForceLandscape,
            totalMs = totalMs,
            onPlayPause = onPlayPause,
            onPrevScene = onPrevScene,
            onNextScene = onNextScene,
            onSeek = onSeek,
            onToggleSubtitles = onToggleSubtitles,
            onToggleStageAspect = {
                fullscreenForceLandscape = false
                onToggleStageAspect()
            },
            onDismiss = {
                isFullscreenPreview = false
                fullscreenForceLandscape = false
            }
        )
    }
}

private val SCENE_EDITOR_QUICK_CAST: List<Pair<String, String>> = listOf(
    "banrakas" to "Banrakas",
    "sachiv_ji" to "Sachiv Ji",
    "pradhan_ji" to "Pradhan Ji",
    "vikas" to "Vikas",
    "manju_devi" to "Manju Devi",
    "extra_villager" to "Extra Villager"
)

@Composable
private fun SceneEditorFloatingDock(
    state: StudioUiState,
    hitMap: StageCompositor.StageFrameHitMap?,
    onAddCharacter: (String) -> Unit,
    onFlipFacing: () -> Unit,
    onRemoveSelected: () -> Unit,
    onResetAutoLayout: () -> Unit,
    onDoneEditing: () -> Unit
) {
    var showAddCastPicker by remember { mutableStateOf(false) }
    val resolvedActors = hitMap?.resolvedState?.activeActors.orEmpty()
    val castCount = state.activeLine?.customCast?.size ?: resolvedActors.size.coerceAtLeast(1)
    val selectedIdx = state.selectedEditorActorIndex
    val selectedActor = selectedIdx?.let { resolvedActors.getOrNull(it) }
    val selectedName = selectedActor?.rig?.name ?: state.activeLine?.customCast?.getOrNull(selectedIdx ?: -1)?.let {
        CharacterCatalog.findById(it.name, state.customRigs).name
    } ?: "Tap a character"
    val selectedFacingLabel = selectedActor?.facingMode?.label
        ?: state.activeLine?.customCast?.getOrNull(selectedIdx ?: -1)?.facing?.label
        ?: "Camera"

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, MarigoldPrimary.copy(alpha = 0.65f)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .testTag("scene_editor_floating_dock")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Compact Selection & Smart Auto-Framing Status Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Drag on stage • $selectedName ($selectedFacingLabel)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MarigoldPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = PeacockTeal.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "$castCount Cast • Auto-Framed",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Expandable + Add Character Selector Strip
            AnimatedVisibility(
                visible = showAddCastPicker,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SCENE_EDITOR_QUICK_CAST.forEach { (charId, displayName) ->
                        Surface(
                            onClick = {
                                onAddCharacter(charId)
                                showAddCastPicker = false
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = PeacockTeal.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("editor_add_cast_$charId")
                        ) {
                            Text(
                                text = "+ $displayName",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = PeacockTeal,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            // Touch-Friendly Primary Editor Dock Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // + Add Character
                Surface(
                    onClick = { showAddCastPicker = !showAddCastPicker },
                    shape = RoundedCornerShape(8.dp),
                    color = if (showAddCastPicker) PeacockTeal else StudioSurface,
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_add_character_toggle")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = "Add Character",
                            tint = if (showAddCastPicker) Color(0xFF051A19) else PeacockTeal,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "+ Add Character",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (showAddCastPicker) Color(0xFF051A19) else PeacockTeal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Flip Facing (Left / Right / Camera)
                Surface(
                    onClick = onFlipFacing,
                    enabled = selectedIdx != null,
                    shape = RoundedCornerShape(8.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_flip_facing_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "Flip Facing",
                            tint = if (selectedIdx != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Flip Facing",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedIdx != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Remove Selected Character
                Surface(
                    onClick = onRemoveSelected,
                    enabled = selectedIdx != null && castCount > 1,
                    shape = RoundedCornerShape(8.dp),
                    color = if (selectedIdx != null && castCount > 1) TerracottaSecondary.copy(alpha = 0.16f) else StudioSurface,
                    border = BorderStroke(
                        1.dp,
                        if (selectedIdx != null && castCount > 1) TerracottaSecondary.copy(alpha = 0.65f) else StudioOutline
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_remove_actor_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove Character",
                            tint = if (selectedIdx != null && castCount > 1) TerracottaSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Remove",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedIdx != null && castCount > 1) TerracottaSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Reset Auto-Layout
                Surface(
                    onClick = onResetAutoLayout,
                    shape = RoundedCornerShape(8.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_reset_layout_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reset Auto-Layout",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Reset Auto-Layout",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Done Editing
                Surface(
                    onClick = onDoneEditing,
                    shape = RoundedCornerShape(8.dp),
                    color = MarigoldPrimary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_done_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Done Editing",
                            tint = Color(0xFF1A1200),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Done Editing",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1A1200),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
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
    onCancelUpload: () -> Unit,
    onPickVideoFileForYouTube: () -> Unit,
    onOpenYouTubeUrl: (String) -> Unit,
    onCancelExport: () -> Unit,
    onShareExportedFile: (File) -> Unit,
    onClearUploadedAudio: () -> Unit,
    onExport30sShort: () -> Unit = {},
    onUploadShortToYouTube: () -> Unit = {},
    onWatchShortPreview: (ViralSignatureFxEngine.AutoGeneratedShortClip) -> Unit = {},
    onSaveShortThumbnail: (ViralSignatureFxEngine.AutoGeneratedShortClip) -> Unit = {},
    onUploadShortWithThumbnail: (ViralSignatureFxEngine.AutoGeneratedShortClip) -> Unit = {},
    onSelectShortPublishSlot: (clipIndex: Int, slot: com.example.youtube.ShortPublishSlot) -> Unit = { _, _ -> },
    onToggleInstagramReels: (Boolean) -> Unit = {},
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

            // Quick Quality Toggle Strip (1080p YouTube Auto ~80MB default | 4K UHD | 1080p HD)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "RENDER QUALITY:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        RenderQualityPreset.YOUTUBE_AUTO_1080,
                        RenderQualityPreset.UHD_4K,
                        RenderQualityPreset.FHD_1080
                    ).forEach { preset ->
                        val selected = state.selectedRenderQuality == preset
                        val tag = when (preset) {
                            RenderQualityPreset.YOUTUBE_AUTO_1080 -> "quality_toggle_yt_auto_1080p"
                            RenderQualityPreset.UHD_4K -> "quality_toggle_4k"
                            RenderQualityPreset.FHD_1080 -> "quality_toggle_1080p"
                            RenderQualityPreset.HD_720 -> "quality_toggle_720p"
                        }
                        Surface(
                            onClick = { onSelectRenderQuality(preset) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MarigoldPrimary else StudioSurfaceElevated,
                            border = BorderStroke(
                                width = if (preset.isAutoUploadSafe && !selected) 1.2.dp else 1.dp,
                                color = when {
                                    selected -> MarigoldPrimary
                                    preset.isAutoUploadSafe -> SuccessGreen.copy(alpha = 0.7f)
                                    else -> StudioOutline
                                }
                            ),
                            modifier = Modifier.testTag(tag)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected || preset.isAutoUploadSafe) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color(0xFF1A1200) else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (preset.isAutoUploadSafe) {
                                    Text(
                                        text = "★",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) Color(0xFF1A1200) else SuccessGreen,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Same-Size Export MP4 + ⚡ Fast Render Buttons (+ Cancel if rendering)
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
                        text = "⚡ Fast ${state.selectedRenderQuality.shortBadge}",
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

            // Matching Direct 1-Click Auto-Upload Button + File Picker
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
                        text = when {
                            state.isDirectUploadingToYouTube && state.uploadPipelineStep in 1..3 ->
                                "Step ${state.uploadPipelineStep}/3 • ${(state.directYouTubeUploadProgress * 100).toInt()}%"
                            state.isDirectUploadingToYouTube ->
                                "Uploading ${(state.directYouTubeUploadProgress * 100).toInt()}%..."
                            state.isMakeWebhookConnected && state.isCloudinaryConfigured ->
                                "🚀 Render & Auto-Upload"
                            else ->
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

            Spacer(modifier = Modifier.height(6.dp))

            // Optional 1-Click 30s Short (9:16) Export + Direct Upload Short to YouTube (kept separate from main 16:9 flow)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onExport30sShort,
                    enabled = !state.exportState.isExporting && !state.isDirectUploadingToYouTube && hasScenes && !state.isExtractingAudio,
                    border = BorderStroke(1.dp, PeacockTeal),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PeacockTeal),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_30s_short_button")
                ) {
                    Text(
                        text = if (state.isExportingShort && state.exportState.isExporting) {
                            "📱 Short ${(state.exportState.progress * 100).toInt()}%"
                        } else {
                            "📱 Export 30s Short (9:16)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onUploadShortToYouTube,
                    enabled = !state.isDirectUploadingToYouTube && !state.exportState.isExporting && hasScenes && !state.isExtractingAudio,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFB91C1C),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("upload_30s_short_youtube_button")
                ) {
                    Text(
                        text = if (state.isDirectUploadingToYouTube && state.isExportingShort) {
                            "🚀 Short ${(state.directYouTubeUploadProgress * 100).toInt()}%"
                        } else {
                            "🚀 Upload Short to YT"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (state.isDirectUploadingToYouTube) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onCancelUpload,
                    border = BorderStroke(1.2.dp, YouTubeRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = YouTubeRed),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("stage_cancel_youtube_upload_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel Upload", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Cancel Upload",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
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

            // Live YouTube / 3-Step Auto-Publish Progress + Status Banner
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
                    text = state.directYouTubeUploadStatus ?: "Sending to Deshi Katha YouTube Automation...",
                    style = MaterialTheme.typography.labelSmall,
                    color = YouTubeRed,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if ((state.uploadPipelineStep == 4 || state.directYouTubeUploadStatus?.startsWith("🎉") == true || state.directYouTubeUploadStatus == "✅ Sent to YouTube Queue!") && state.lastUploadedYouTubeUrl == null) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SuccessGreen.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, SuccessGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("webhook_sent_banner")
                ) {
                    Text(
                        text = state.directYouTubeUploadStatus ?: "🎉 Published to Deshi Katha YouTube!",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SuccessGreen,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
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
                                text = "🎉 Published to Deshi Katha YouTube — Tap to Open",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = SuccessGreen,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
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

            // Export Progress / Completed Share Banner with Live MB & Ready Badge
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.exportState.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MarigoldPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    val mbLabel = if (state.selectedRenderQuality.isAutoUploadSafe) {
                        "${String.format("%.1f", state.exportState.currentFileSizeMb)} MB / <100 MB Auto-Safe"
                    } else {
                        "${String.format("%.1f", state.exportState.currentFileSizeMb)} MB"
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (state.selectedRenderQuality.isAutoUploadSafe && state.exportState.currentFileSizeMb < 100f) {
                            SuccessGreen.copy(alpha = 0.16f)
                        } else {
                            StudioSurfaceElevated
                        },
                        border = BorderStroke(
                            1.dp,
                            if (state.selectedRenderQuality.isAutoUploadSafe && state.exportState.currentFileSizeMb < 100f) {
                                SuccessGreen.copy(alpha = 0.7f)
                            } else {
                                StudioOutline
                            }
                        ),
                        modifier = Modifier.testTag("export_live_mb_badge")
                    ) {
                        Text(
                            text = mbLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.selectedRenderQuality.isAutoUploadSafe && state.exportState.currentFileSizeMb < 100f) {
                                SuccessGreen
                            } else {
                                MarigoldPrimary
                            },
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            } else if (state.exportState.lastExported != null) {
                val exported = state.exportState.lastExported
                val sizeMbStr = String.format("%.1f", exported.fileSizeMb)
                val autoUploadReady = exported.isAutoUploadSafe || exported.fileSizeMb <= 100f
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioSurfaceVariant,
                    border = if (autoUploadReady) BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)) else null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (autoUploadReady) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = SuccessGreen.copy(alpha = 0.18f),
                                border = BorderStroke(1.dp, SuccessGreen),
                                modifier = Modifier.testTag("ready_for_youtube_badge")
                            ) {
                                Text(
                                    text = "✅ Ready for 1-Click YouTube Auto-Upload ($sizeMbStr MB)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val audioTag = if (exported.hasMixedAudio) "Voice+SFX" else "Video"
                                Text(
                                    text = "${exported.width}x${exported.height} MP4 ($sizeMbStr MB • ${String.format("%.1f", exported.durationSec)}s • $audioTag)",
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
            }

            if (state.exportState.errorMessage != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = state.exportState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (state.autoGeneratedShorts.isNotEmpty() || state.isGeneratingAutoShorts) {
                Spacer(Modifier.height(10.dp))
                AutoShortsStudioCard(
                    state = state,
                    onWatchShortPreview = onWatchShortPreview,
                    onSaveShortThumbnail = onSaveShortThumbnail,
                    onUploadShortWithThumbnail = onUploadShortWithThumbnail,
                    onCancelUpload = onCancelUpload,
                    onOpenYouTubeUrl = onOpenYouTubeUrl,
                    onSelectShortPublishSlot = onSelectShortPublishSlot,
                    onToggleInstagramReels = onToggleInstagramReels
                )
            }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

internal data class LandscapeModalLayoutState(
    val isPortraitViewport: Boolean,
    val shouldApplyPortraitRotationFallback: Boolean
)

/**
 * Pure deterministic layout decision for [LandscapeStageModal]:
 * ONLY rotate 90° and swap width/height when Landscape is requested AND the actual viewport is still portrait (`height > width`).
 * When the device/window is already in landscape (`width >= height`), apply ZERO rotation and fit 16:9 cleanly.
 */
internal fun resolveLandscapeModalLayoutState(
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    isLandscapeTarget: Boolean
): LandscapeModalLayoutState {
    val isPortrait = viewportWidthPx > 0 && viewportHeightPx > 0 && viewportHeightPx > viewportWidthPx
    return LandscapeModalLayoutState(
        isPortraitViewport = isPortrait,
        shouldApplyPortraitRotationFallback = isLandscapeTarget && isPortrait
    )
}

/**
 * Dedicated Full-Screen `LandscapeStageModal` (`MATCH_PARENT`, `#000000`, `1.0x` DPR fixed buffer).
 *
 * Fixes Landscape/Fullscreen blank-canvas and double-rotation bugs permanently:
 *  1. Explicitly sizes the Dialog window to full-screen `MATCH_PARENT x MATCH_PARENT` (`inset: 0`).
 *  2. Continuously tracks true viewport dimensions (`isPortrait = viewportHeightPx > viewportWidthPx`)
 *     via layout-change listeners and `onSizeChanged`:
 *       - If `!isPortrait` (already in landscape): ZERO rotation (`0f`), `fillMaxSize()`, crisp 16:9 fit.
 *       - Only if `isPortrait` AND Landscape is requested: exact swapped `(height x width)` container + 90° center rotation.
 *  3. Attaches instant `onSizeChanged` on both outer backdrop and inner stage `Canvas` feeding `modalFrameRevision`.
 */
@Composable
private fun LandscapeStageModal(
    state: StudioUiState,
    cameraFxEngine: CameraFxEngine,
    previewRenderer: DecoupledPreviewStageRenderer,
    forceLandscape: Boolean,
    totalMs: Long,
    onPlayPause: () -> Unit,
    onPrevScene: () -> Unit,
    onNextScene: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleSubtitles: () -> Unit,
    onToggleStageAspect: () -> Unit,
    onDismiss: () -> Unit
) {
    var showOverlayControls by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var modalStageSize by remember { mutableStateOf(IntSize.Zero) }
    var innerCanvasSize by remember { mutableStateOf(IntSize.Zero) }
    var viewportSizePx by remember { mutableStateOf(IntSize.Zero) }
    val scene = state.activeScene
    if (scene == null && !state.shouldRenderIntroOnStage && !state.shouldRenderOutroOnStage) return

    val context = LocalContext.current
    val effectiveAspect = if (forceLandscape) StageAspectPreset.LANDSCAPE_16_9 else state.stageAspectPreset
    val isLandscapeTarget = effectiveAspect == StageAspectPreset.LANDSCAPE_16_9

    // Auto-hide bottom scrubber after 3.5s of inactivity (Exit Landscape pill stays reachable on any tap)
    LaunchedEffect(showOverlayControls, interactionTick) {
        if (showOverlayControls) {
            delay(3_500L)
            showOverlayControls = false
        }
    }

    // Live frame revision & immediate re-render into fixed 1.0x DPR buffer (1280x720 or 720x1280)
    val modalFrameRevision = remember(
        state.playheadMs,
        state.fxTriggerTick,
        effectiveAspect,
        state.stageRenderMode,
        state.showSubtitles,
        state.activeSceneIndex,
        state.activeLineIndex,
        state.isPlaying,
        state.activeMouthShape,
        state.isSpeakingNow,
        state.introConfig,
        state.episode,
        state.customAssets.size,
        modalStageSize,
        innerCanvasSize,
        viewportSizePx
    ) {
        state.playheadMs * 31L + state.fxTriggerTick * 997L +
            state.activeSceneIndex * 17L + state.activeLineIndex * 13L +
            effectiveAspect.ordinal * 7L + state.stageRenderMode.ordinal * 3L +
            modalStageSize.width.toLong() * 5L + modalStageSize.height.toLong() +
            innerCanvasSize.width.toLong() * 11L + innerCanvasSize.height.toLong() * 19L +
            viewportSizePx.width.toLong() * 23L + viewportSizePx.height.toLong() * 29L
    }

    val modalBitmap = remember(modalFrameRevision) {
        previewRenderer.renderFrameToFixedBuffer(
            state = state,
            cameraFxEngine = cameraFxEngine,
            context = context,
            aspectOverride = effectiveAspect
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window

        SideEffect {
            runCatching {
                dialogWindow?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            }
        }

        // Force true inset:0 full-bleed black Dialog window, Wake Lock, safe orientation lock, live viewport listener, and clean restore
        DisposableEffect(context, dialogWindow, dialogView, isLandscapeTarget) {
            val activity = context.findHostActivity()
            val decorView = activity?.window?.decorView
            val previousOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

            fun syncViewportMetrics() {
                val dvW = decorView?.width ?: 0
                val dvH = decorView?.height ?: 0
                val dlgW = dialogView.width
                val dlgH = dialogView.height
                val newW = if (dvW > 0) dvW else dlgW
                val newH = if (dvH > 0) dvH else dlgH
                if (newW > 0 && newH > 0) {
                    val updated = IntSize(newW, newH)
                    if (viewportSizePx != updated) {
                        viewportSizePx = updated
                    }
                }
            }
            syncViewportMetrics()

            val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                syncViewportMetrics()
            }
            decorView?.addOnLayoutChangeListener(layoutListener)
            dialogView.addOnLayoutChangeListener(layoutListener)

            runCatching {
                dialogWindow?.apply {
                    setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                    setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
                    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            runCatching {
                activity?.requestedOrientation = if (isLandscapeTarget) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                }
            }

            val dialogInsetsController = runCatching {
                dialogWindow?.let { win ->
                    WindowCompat.setDecorFitsSystemWindows(win, false)
                    WindowCompat.getInsetsController(win, dialogView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }.getOrNull()
            val activityInsetsController = runCatching {
                activity?.window?.let { win ->
                    WindowCompat.getInsetsController(win, win.decorView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }.getOrNull()

            onDispose {
                decorView?.removeOnLayoutChangeListener(layoutListener)
                dialogView.removeOnLayoutChangeListener(layoutListener)
                runCatching { dialogInsetsController?.show(WindowInsetsCompat.Type.systemBars()) }
                runCatching { activityInsetsController?.show(WindowInsetsCompat.Type.systemBars()) }
                runCatching {
                    activity?.requestedOrientation = if (
                        previousOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE ||
                        previousOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    ) {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    } else {
                        previousOrientation
                    }
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { newSize ->
                    if (newSize.width > 0 && newSize.height > 0 && newSize != modalStageSize) {
                        modalStageSize = newSize
                    }
                }
                .clickable {
                    showOverlayControls = !showOverlayControls
                    if (showOverlayControls) interactionTick++
                }
                .testTag("fullscreen_preview_overlay"),
            contentAlignment = Alignment.Center
        ) {
            val effectiveViewportW = if (viewportSizePx.width > 0 && viewportSizePx.height > 0) {
                viewportSizePx.width
            } else {
                constraints.maxWidth
            }
            val effectiveViewportH = if (viewportSizePx.width > 0 && viewportSizePx.height > 0) {
                viewportSizePx.height
            } else {
                constraints.maxHeight
            }
            val layoutState = resolveLandscapeModalLayoutState(
                viewportWidthPx = effectiveViewportW,
                viewportHeightPx = effectiveViewportH,
                isLandscapeTarget = isLandscapeTarget
            )

            // Apply 90° center rotation + swapped bounds ONLY when viewport is genuinely portrait!
            // If the device/browser is already in landscape (!isPortraitViewport), apply ZERO rotation.
            val containerModifier = if (layoutState.shouldApplyPortraitRotationFallback && constraints.maxWidth > 0 && constraints.maxHeight > 0) {
                Modifier
                    .layout { measurable, outerConstraints ->
                        val swappedConstraints = Constraints.fixed(
                            width = outerConstraints.maxHeight,
                            height = outerConstraints.maxWidth
                        )
                        val placeable = measurable.measure(swappedConstraints)
                        layout(outerConstraints.maxWidth, outerConstraints.maxHeight) {
                            placeable.placeWithLayer(
                                x = (outerConstraints.maxWidth - placeable.width) / 2,
                                y = (outerConstraints.maxHeight - placeable.height) / 2
                            ) {
                                transformOrigin = TransformOrigin.Center
                                rotationZ = 90f
                            }
                        }
                    }
            } else {
                Modifier.fillMaxSize()
            }

            BoxWithConstraints(
                modifier = containerModifier.background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                val targetAspect = effectiveAspect.aspectRatio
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

                // Live 1.0x DPR stage canvas — reads modalFrameRevision inside DrawScope and triggers onSizeChanged
                Canvas(
                    modifier = stageModifier
                        .background(Color.Black)
                        .onSizeChanged { canvasSize ->
                            if (canvasSize.width > 0 && canvasSize.height > 0 && canvasSize != innerCanvasSize) {
                                innerCanvasSize = canvasSize
                            }
                        }
                        .testTag("fullscreen_stage_canvas")
                ) {
                    if (modalFrameRevision != Long.MIN_VALUE && size.width > 0f && size.height > 0f) {
                        drawIntoCanvas { canvas ->
                            previewRenderer.blitToComposeCanvas(
                                bitmap = modalBitmap,
                                nativeCanvas = canvas.nativeCanvas,
                                width = size.width,
                                height = size.height
                            )
                        }
                    }
                }

                // Floating Exit Landscape / Exit Full pill in top-right corner (48.dp touch target)
                AnimatedVisibility(
                    visible = showOverlayControls,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    val exitBtnPaddingModifier = if (layoutState.shouldApplyPortraitRotationFallback) {
                        Modifier.padding(18.dp)
                    } else {
                        Modifier.safeDrawingPadding().padding(14.dp)
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xDD12101C),
                        border = BorderStroke(1.2.dp, Color(0x99FFFFFF)),
                        modifier = exitBtnPaddingModifier
                            .minimumInteractiveComponentSize()
                            .testTag("exit_fullscreen_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Exit Landscape",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isLandscapeTarget) "Exit Landscape" else "Exit Full",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Floating bottom cinema Play/Pause, Scrubber & Aspect controls
                AnimatedVisibility(
                    visible = showOverlayControls,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xCC12101C),
                        border = BorderStroke(1.dp, Color(0x55FFFFFF)),
                        modifier = Modifier
                            .safeDrawingPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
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
                                    onValueChange = { frac ->
                                        interactionTick++
                                        onSeek((frac * totalMs).toLong())
                                    },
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
                                    IconButton(
                                        onClick = {
                                            interactionTick++
                                            onPrevScene()
                                        }
                                    ) {
                                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous scene", tint = Color.White)
                                    }
                                    Surface(
                                        onClick = {
                                            interactionTick++
                                            onPlayPause()
                                        },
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
                                    IconButton(
                                        onClick = {
                                            interactionTick++
                                            onNextScene()
                                        }
                                    ) {
                                        Icon(Icons.Default.SkipNext, contentDescription = "Next scene", tint = Color.White)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            interactionTick++
                                            onToggleStageAspect()
                                        },
                                        modifier = Modifier.testTag("fullscreen_aspect_toggle_button")
                                    ) {
                                        Icon(
                                            imageVector = if (effectiveAspect == StageAspectPreset.PORTRAIT_9_16) {
                                                Icons.Default.CropPortrait
                                            } else {
                                                Icons.Default.CropLandscape
                                            },
                                            contentDescription = "Switch aspect ratio",
                                            tint = PeacockTeal
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            interactionTick++
                                            onToggleSubtitles()
                                        }
                                    ) {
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
    val outroMs = if (state.introConfig.includeBrandedOutro && (state.episode.scenes.isNotEmpty() || state.hasActiveVoiceover)) {
        state.introConfig.outroDurationMs
    } else 0L
    val totalMs = state.introOffsetMs + episodeMs + outroMs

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
                    val isSelected = !state.isShowingDisclaimer && !state.isShowingTitleCard && !state.isShowingOutro && idx == state.activeSceneIndex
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
                if (outroMs > 0L) {
                    val isOutroActive = state.isShowingOutro
                    Surface(
                        onClick = { onSeekMs(state.outroStartMs) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isOutroActive) MarigoldPrimary else Color(0xFF1E132B),
                        border = BorderStroke(1.dp, MarigoldPrimary),
                        modifier = Modifier.testTag("timeline_outro_card")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "Outro • ${formatTimecode(state.outroStartMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isOutroActive) Color(0xFF1A1200) else MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = "Subscribe to DESHI KATHA",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isOutroActive) Color(0xFF1A1200) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = "5.5s End-Screen + Music",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isOutroActive) Color(0xFF3E2B00) else MaterialTheme.colorScheme.onSurfaceVariant,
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
                    val isCurrent = !state.isShowingDisclaimer && !state.isShowingTitleCard && !state.isShowingOutro &&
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
