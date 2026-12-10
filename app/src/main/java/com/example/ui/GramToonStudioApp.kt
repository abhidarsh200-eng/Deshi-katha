package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.ViewTimeline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.example.R
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.CinemaCameraAngle
import com.example.model.StageRenderMode
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.viewmodel.InputMode
import com.example.viewmodel.StudioTab
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GramToonStudioApp(
    viewModel: StudioViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeCompactTab by rememberSaveable { mutableStateOf(StudioTab.DIRECTOR) }
    var rightPaneTabIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = Assets, 1 = YouTube

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val keepScreenOn = state.exportState.isExporting || state.isDirectUploadingToYouTube
    DisposableEffect(keepScreenOn, context) {
        val window = (context as? Activity)?.window
        if (keepScreenOn && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Zero-permission SAF Pickers for MP4 Video / Voiceover (.mp3/.wav) and ChromaToons (.json)
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "media_clip.mp4"
            val mime = context.contentResolver.getType(uri) ?: if (fileName.endsWith(".mp4", true)) "video/mp4" else "audio/mpeg"
            viewModel.importVoiceoverAudio(uri, fileName, mime)
        }
    }

    val rigJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                viewModel.importChromaToonsRigJson(raw)
            }
        }
    }

    val bundleZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importSfxCameraBundleZip(uri)
        }
    }

    val introMusicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "intro_theme.mp3"
            viewModel.importIntroMusic(uri, fileName)
        }
    }

    val timelineJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "episode_timeline.json"
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                viewModel.importEpisodeTimelineJson(raw, fileName)
            } else {
                viewModel.notifyToast("Could not read $fileName")
            }
        }
    }

    val productionDirectorJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "director_pack.json"
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                viewModel.importProductionDirectorJsonFile(raw, fileName)
            } else {
                viewModel.notifyToast("Could not read $fileName")
            }
        }
    }

    val customAssetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "custom_asset.png"
            viewModel.importCustomStageAsset(uri, fileName)
        }
    }

    val villagePackJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "phulera_3d_village_pack.json"
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                viewModel.importVillagePackJson(raw, fileName)
            } else {
                viewModel.notifyToast("Could not read $fileName")
            }
        }
    }

    val youtubeVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "episode_video.mp4"
            viewModel.pickExternalVideoForYouTube(uri, fileName)
        }
    }

    val channelLogoPngPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "channel_logo.png"
            viewModel.importChannelLogoPng(uri, fileName)
        }
    }

    val directorJsonPreview = remember(state.episode, state.showDirectorJson) {
        if (state.showDirectorJson) viewModel.getCurrentDirectorJson() else ""
    }

    fun openYouTubeUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }
    }

    fun shareFile(file: File, mimeType: String, chooserTitle: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioObsidian)
    ) {
        val isExpandedStudio = maxWidth >= 840.dp
        val useCompactModeLabels = maxWidth < 680.dp

        Scaffold(
            containerColor = StudioObsidian,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = StudioSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val headerLogoBitmap = state.introConfig.effectiveLogoBitmap
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .border(1.5.dp, MarigoldPrimary.copy(alpha = 0.8f), CircleShape)
                                    .background(Color(0xFF060B24))
                                    .testTag("studio_header_logo"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (headerLogoBitmap != null && !headerLogoBitmap.isRecycled) {
                                    Image(
                                        bitmap = headerLogoBitmap.asImageBitmap(),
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
                            Column {
                                Text(
                                    text = "Deshi Katha Studio",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (state.episode.scenes.isEmpty()) {
                                        "Ready • Upload MP4/MP3 + Director JSON"
                                    } else {
                                        "${state.episode.title} • ${state.episode.scenes.size} Scenes"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PeacockTeal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            if (state.stageRenderMode == StageRenderMode.HYBRID_3D) {
                                CinemaCamAnglePill(
                                    angle = state.activeCinemaCameraAngle,
                                    compact = useCompactModeLabels
                                )
                            }
                            StageRenderModePillToggle(
                                activeMode = state.stageRenderMode,
                                onSelectMode = viewModel::setStageRenderMode,
                                compactLabels = useCompactModeLabels
                            )
                            OpenRouterReadyStatusBadge(
                                isReady = state.isOpenRouterReady,
                                onClick = viewModel::openAiDirectorSettings
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!isExpandedStudio) {
                    NavigationBar(
                        containerColor = StudioSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        val tabs = listOf(
                            StudioTab.DIRECTOR to Icons.Default.AutoAwesome,
                            StudioTab.TIMELINE to Icons.Default.ViewTimeline,
                            StudioTab.ASSETS to Icons.Default.Groups,
                            StudioTab.YOUTUBE to Icons.Default.CloudUpload
                        )
                        tabs.forEach { (tab, icon) ->
                            NavigationBarItem(
                                selected = activeCompactTab == tab,
                                onClick = { activeCompactTab = tab },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color(0xFF1A1200),
                                    selectedTextColor = MarigoldPrimary,
                                    indicatorColor = MarigoldPrimary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            val phuleraEditorCallbacks = remember(viewModel) {
                PhuleraEditorCallbacks(
                    onBeginEditorDrag = viewModel::beginEditorDragSnapshot,
                    onUndoSceneEdit = viewModel::undoLastSceneEdit,
                    onResizeEditorActor = viewModel::resizeSelectedEditorActor,
                    onToggleEditorActorSitStand = viewModel::toggleSelectedEditorActorSitStand,
                    onSetEditorActorAttire = viewModel::setSelectedEditorActorAttire,
                    onSetEditorActorGesture = viewModel::setSelectedEditorActorGesture,
                    onSelectEditorProp = viewModel::selectEditorProp,
                    onMoveEditorProp = viewModel::moveEditorProp,
                    onAddEditorProp = viewModel::addEditorProp,
                    onResizeEditorProp = viewModel::resizeSelectedEditorProp,
                    onDeleteEditorProp = viewModel::deleteSelectedEditorProp
                )
            }
            if (isExpandedStudio) {
                // 3-Pane Creator Studio Layout for Tablets / Foldables / Landscape
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Left Pane: Story / Audio Input & AI Director
                    Column(
                        modifier = Modifier
                            .weight(0.29f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        DirectorInputPanel(
                            state = state,
                            directorJsonPreview = directorJsonPreview,
                            onSetInputMode = viewModel::setInputMode,
                            onPickAudioFile = {
                                val mimes = if (state.inputMode == InputMode.MP3_JSON_SCRIPT) {
                                    arrayOf("audio/mpeg", "audio/wav", "audio/x-wav", "audio/*", "video/*")
                                } else {
                                    arrayOf("video/mp4", "video/*", "audio/*")
                                }
                                audioPicker.launch(mimes)
                            },
                            onToggleJsonPreview = viewModel::toggleDirectorJson,
                            onClearUploadedAudio = viewModel::clearUploadedAudio,
                            onToggleOpeningDisclaimer = viewModel::toggleIncludeOpeningDisclaimer,
                            onToggleTitleCard = viewModel::toggleIncludeTitleCard,
                            onUpdateTitleCardPresentsLine = viewModel::updateTitleCardPresentsLine,
                            onUpdateTitleCardMainTitle = viewModel::updateTitleCardMainTitle,
                            onUpdateTitleCardSubtitle = viewModel::updateTitleCardSubtitle,
                            onUpdateTitleCardDurationSec = viewModel::updateTitleCardDurationSec,
                            onSelectTitleCardAccentTheme = viewModel::selectTitleCardAccentTheme,
                            onPreviewTitleCard = viewModel::previewTitleCardNow,
                            onUpdateDisclaimerText = viewModel::updateDisclaimerText,
                            onResetDisclaimerText = viewModel::resetDefaultDisclaimerText,
                            onToggleChannelWatermark = viewModel::toggleChannelWatermark,
                            onUpdateChannelWatermarkText = viewModel::updateChannelWatermarkText,
                            onPickChannelLogoPng = {
                                channelLogoPngPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onClearChannelLogoPng = viewModel::clearChannelLogoPng,
                            onPickIntroMusic = {
                                introMusicPicker.launch(
                                    arrayOf("audio/*", "video/mp4", "audio/mpeg", "audio/wav", "audio/mp4", "audio/ogg", "video/*")
                                )
                            },
                            onClearIntroMusic = viewModel::clearIntroMusic,
                            onPreviewIntro = viewModel::previewIntroFromStart,
                            onToggleBrandedOutro = viewModel::toggleIncludeBrandedOutro,
                            onPreviewBrandedOutro = viewModel::previewBrandedOutro,
                            onUpdateFullBuildScript = viewModel::updateFullBuildScript,
                            onClearBuildScript = viewModel::clearFullBuildScript,
                            onPickProductionDirectorJson = {
                                productionDirectorJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            onUpdateProductionDirectorJson = viewModel::updateProductionDirectorJsonText,
                            onClearProductionDirectorJson = viewModel::clearProductionDirectorJson,
                            onBuildAndSyncProductionPack = { viewModel.buildAndSyncProductionPack(autoExportAfterSync = false) },
                            onExportFullProductionPack = { viewModel.buildAndSyncProductionPack(autoExportAfterSync = true) },
                            onToggleSmartDirectorMode = viewModel::setSmartDirectorModeEnabled,
                            onCheckAndSuggest = viewModel::runCheckAndSuggestAudit,
                            onToggleAuditExpanded = viewModel::toggleAuditChecklistExpanded,
                            onToggleAuditSuggestion = viewModel::toggleAuditSuggestionSelection,
                            onApplySelectedSuggestions = viewModel::applySelectedAuditSuggestions,
                            onResetToOriginalJson = viewModel::resetToOriginalJson,
                            onClearProjectNewEpisode = viewModel::clearProjectForNewEpisode,
                            onToggleViralFxMaster = viewModel::toggleViralFxMaster,
                            onToggleBreakingNewsTicker = viewModel::toggleBreakingNewsTicker,
                            onToggleNoticeBoardShoutouts = viewModel::toggleNoticeBoardShoutouts,
                            onToggleEasterEggs = viewModel::toggleEasterEggs,
                            onUpdateViewerShoutouts = viewModel::updateViewerShoutouts,
                            onRenderAndSchedule7PmUpload = viewModel::renderAndSchedule7PmUpload,
                            onLoadLatestEpisodeFromDrive = viewModel::loadLatestEpisodeFromDrive,
                            onUpdateDriveClientIdAndSync = viewModel::updateDriveSyncWebhookUrl,
                            onPublishAllInOne = viewModel::publishFullEpisodeAndThreeShorts,
                            onCancelAllInOneQueue = viewModel::cancelAllInOnePublishQueue,
                            onOpenYouTubeUrl = ::openYouTubeUrl
                        )
                    }

                    // Center Pane: Pinned 16:9 Live Animation Stage at Top + Independently Scrollable Controls Below
                    Column(
                        modifier = Modifier
                            .weight(0.41f)
                            .fillMaxHeight()
                    ) {
                        PinnedStagePlayerHeader(
                            state = state,
                            cameraFxEngine = viewModel.cameraFxEngine,
                            onPlayPause = viewModel::togglePlayPause,
                            onPrevScene = { viewModel.selectScene((state.activeSceneIndex - 1).coerceAtLeast(0)) },
                            onNextScene = {
                                viewModel.selectScene(
                                    (state.activeSceneIndex + 1).coerceAtMost(state.episode.scenes.lastIndex.coerceAtLeast(0))
                                )
                            },
                            onSeek = viewModel::seekToMs,
                            onToggleSfx = viewModel::toggleSfx,
                            onToggleSubtitles = viewModel::toggleSubtitles,
                            onToggleStageAspect = viewModel::toggleStageAspectPreset,
                            onToggleSceneEditMode = viewModel::toggleSceneEditMode,
                            onSelectEditorActor = viewModel::selectEditorActor,
                            onMoveEditorActor = viewModel::moveEditorActor,
                            onAddEditorCharacter = viewModel::addEditorCharacter,
                            onFlipEditorActorFacing = viewModel::flipSelectedEditorActorFacing,
                            onRemoveEditorActor = viewModel::removeSelectedEditorActor,
                            onResetEditorAutoLayout = viewModel::resetEditorAutoLayout,
                            phuleraCallbacks = phuleraEditorCallbacks
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StageActionsAndFxPanel(
                                state = state,
                                onPrevScene = { viewModel.selectScene((state.activeSceneIndex - 1).coerceAtLeast(0)) },
                                onNextScene = {
                                    viewModel.selectScene(
                                        (state.activeSceneIndex + 1).coerceAtMost(state.episode.scenes.lastIndex.coerceAtLeast(0))
                                    )
                                },
                                onTriggerLiveSfx = viewModel::previewSfx,
                                onTriggerLiveFx = viewModel::triggerLiveCameraFx,
                                onExportVideo = { viewModel.exportEpisodeVideo() },
                                onSelectRenderQuality = viewModel::setRenderQuality,
                                onFastRenderVideo = viewModel::fastRenderVideo,
                                onDirectUploadToYouTube = viewModel::uploadDirectlyToYouTube,
                                onCancelUpload = viewModel::cancelYouTubeUpload,
                                onPickVideoFileForYouTube = {
                                    youtubeVideoPicker.launch(arrayOf("video/mp4", "video/webm", "video/*"))
                                },
                                onOpenYouTubeUrl = ::openYouTubeUrl,
                                onCancelExport = viewModel::cancelExportVideo,
                                onShareExportedFile = { file -> shareFile(file, "video/mp4", "Share Desi Katha MP4") },
                                onClearUploadedAudio = viewModel::clearUploadedAudio,
                                onExport30sShort = viewModel::export30sShort,
                                onUploadShortToYouTube = viewModel::renderAndUploadShortToYouTube,
                                onWatchShortPreview = viewModel::openShortPreview,
                                onSaveShortThumbnail = viewModel::saveShortThumbnailToGallery,
                                onUploadShortWithThumbnail = viewModel::uploadAutoShortWithThumbnail,
                                onSelectShortPublishSlot = viewModel::setShortPublishSlot
                            )
                            VisualTimelinePanel(
                                state = state,
                                onSelectScene = viewModel::selectScene,
                                onSeekMs = viewModel::seekToMs
                            )
                            SyncOffsetAndAnchorCard(
                                state = state,
                                onNudgeOffsetMs = viewModel::nudgeSyncOffset,
                                onResetOffset = viewModel::resetSyncOffset,
                                onAnchorSceneStartToCurrentAudio = viewModel::anchorActiveSceneStartToCurrentAudio
                            )
                            VoiceSpeakerMapperCard(
                                state = state,
                                onReassignVoiceCluster = viewModel::reassignVoiceCluster
                            )
                            CastAndSceneEditorCard(
                                state = state,
                                onSetLeftCharacter = viewModel::setSceneLeftCharacter,
                                onSetRightCharacter = viewModel::setSceneRightCharacter,
                                onSwapLeftRight = viewModel::swapSceneLeftRightCharacters,
                                onSelectBackground = viewModel::applyBackgroundToCurrentScene,
                                onToggleBackgroundLock = viewModel::toggleSceneBackgroundLock
                            )
                        }
                    }

                    // Right Pane: 50 Characters & 10k+ Assets | YouTube Auto-Upload
                    Column(
                        modifier = Modifier
                            .weight(0.30f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TabRow(
                            selectedTabIndex = rightPaneTabIndex,
                            containerColor = StudioSurface,
                            contentColor = MarigoldPrimary
                        ) {
                            Tab(
                                selected = rightPaneTabIndex == 0,
                                onClick = { rightPaneTabIndex = 0 },
                                text = { Text("50 Rigs & Assets", maxLines = 1, softWrap = false) }
                            )
                            Tab(
                                selected = rightPaneTabIndex == 1,
                                onClick = { rightPaneTabIndex = 1 },
                                text = { Text("YouTube Auto", maxLines = 1, softWrap = false) }
                            )
                        }
                        if (rightPaneTabIndex == 0) {
                            AssetBrowserPanel(
                                state = state,
                                onSelectCategory = viewModel::selectAssetCategory,
                                onSearchChange = viewModel::updateAssetSearch,
                                onAddCharacter = viewModel::addOrSwapCharacterInScene,
                                onImportChromaToonsJson = { rigJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                onImportSfxBundleZip = { bundleZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                                onSelectBackground = viewModel::applyBackgroundToCurrentScene,
                                onSelectLighting = viewModel::applyLightingToCurrentScene,
                                onSelectProp = viewModel::applyPropToActiveSpeaker,
                                onSelectEffect = viewModel::applyEffectToCurrentScene,
                                onPreviewSfx = viewModel::previewSfx,
                                onPendingCustomAssetIdChange = viewModel::updatePendingCustomAssetId,
                                onPendingCustomMotionChange = viewModel::updatePendingCustomMotionPreset,
                                onUploadCustomAsset = {
                                    customAssetPicker.launch(arrayOf("image/png", "image/svg+xml", "image/*"))
                                },
                                onUpdateCustomAssetMotion = viewModel::updateCustomAssetMotionPreset,
                                onRemoveCustomAsset = viewModel::removeCustomStageAsset,
                                onExportLearnedAssets = {
                                    scope.launch {
                                        val file = viewModel.exportLearnedAssetsLibraryFile()
                                        shareFile(file, "application/json", "Export GramToon Learned Assets")
                                    }
                                },
                                onToggleAutoBuildOnJsonLoad = viewModel::toggleAutoBuildOnJsonLoad,
                                onAutoBuildMissingAssets = viewModel::autoBuildMissingAssetsNow,
                                onRegenerateAssetWithAi = viewModel::regenerateAssetWithAi,
                                onOverrideCustomAsset = { assetId, categoryTag ->
                                    viewModel.prepareCustomOverrideUpload(assetId, categoryTag)
                                    customAssetPicker.launch(arrayOf("image/png", "image/svg+xml", "image/*"))
                                },
                                onImportVillagePackJson = {
                                    villagePackJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                onClearVillagePack = viewModel::clearVillagePack
                            )
                        } else {
                            YouTubeDashboardPanel(
                                state = state,
                                onGenerateSeo = viewModel::generateYouTubeSeoWithGemini,
                                onRegenerateThumbnail = viewModel::regenerateThumbnail,
                                onSaveShareThumbnail = {
                                    scope.launch {
                                        val file = viewModel.saveThumbnailToFile(saveToGallery = true)
                                        if (file != null) shareFile(file, "image/jpeg", "Share YouTube Thumbnail")
                                    }
                                },
                                onUpdateEpisodeMainTitle = viewModel::updateYouTubeEpisodeMainTitle,
                                onUpdateTitleSuffix = viewModel::updateYouTubeTitleSuffix,
                                onUpdateDescriptionTemplate = viewModel::updateYouTubeDescriptionTemplate,
                                onUpdateBaseTags = viewModel::updateYouTubeBaseTags,
                                onResetYouTubeTemplate = viewModel::resetYouTubeTemplateToDefaults,
                                onCopyToClipboard = { label, text ->
                                    clipboardManager.setText(AnnotatedString(text))
                                    viewModel.notifyToast("Copied $label!")
                                },
                                onUpdateThumbnailHook = viewModel::updateThumbnailTitle,
                                onUpdateThumbnailSubtext = viewModel::updateThumbnailSubtext,
                                onUpdateMakeWebhookUrl = viewModel::updateMakeWebhookUrl,
                                onLockMakeWebhook = viewModel::lockMakeWebhookConnection,
                                onEditMakeWebhook = viewModel::unlockMakeWebhookForEdit,
                                onUpdateCloudinaryCloudName = viewModel::updateCloudinaryCloudName,
                                onUpdateCloudinaryUploadPreset = viewModel::updateCloudinaryUploadPreset,
                                onLockCloudinary = viewModel::lockCloudinaryConfig,
                                onEditCloudinary = viewModel::unlockCloudinaryForEdit,
                                onUpdateMakeVideoFileUrl = viewModel::updateMakeVideoFileUrl,
                                onUpdateClientId = viewModel::updateOAuthClientId,
                                onUpdateAccessToken = viewModel::updateOAuthAccessToken,
                                onSignInWithGoogle = viewModel::signInWithGoogleForYouTube,
                                onDisconnectYouTube = viewModel::disconnectYouTubeOAuth,
                                onPickVideoForUpload = {
                                    youtubeVideoPicker.launch(arrayOf("video/mp4", "video/webm", "video/*"))
                                },
                                onOpenYouTubeUrl = ::openYouTubeUrl,
                                onSelectPrivacy = viewModel::setSelectedPrivacy,
                                onUpdateScheduleIso = viewModel::updateScheduleIso,
                                onQueueUpload = { viewModel.queueAndRunYouTubeUpload() },
                                onCancelUpload = viewModel::cancelYouTubeUpload,
                                onToggleBrandedOutro = viewModel::toggleIncludeBrandedOutro,
                                onRetryYouTubeUpload = viewModel::retryMakeYouTubeUpload,
                                onDownloadLastRenderedVideo = {
                                    scope.launch {
                                        val (file, savedPath) = viewModel.downloadLastRenderedVideo()
                                        if (savedPath == null && file != null) {
                                            shareFile(file, "video/mp4", "Save Desi Katha MP4")
                                        }
                                    }
                                },
                                onWatchShortPreview = viewModel::openShortPreview,
                                onSaveShortThumbnail = viewModel::saveShortThumbnailToGallery,
                                onUploadShortWithThumbnail = viewModel::uploadAutoShortWithThumbnail,
                                onSelectDailyPublishMode = viewModel::selectDailyPublishMode,
                                onRenderAndSchedule7PmUpload = viewModel::renderAndSchedule7PmUpload,
                                onSelectShortPublishSlot = viewModel::setShortPublishSlot,
                                onPublishAllInOne = viewModel::publishFullEpisodeAndThreeShorts,
                                onCancelAllInOneQueue = viewModel::cancelAllInOnePublishQueue,
                                onToggleInstagramReels = viewModel::setAlsoPostShortsToInstagramReels,
                                onRegenerateViralSeoTags = viewModel::regenerateViralSeoTags
                            )
                        }
                    }
                }
            } else {
                // Mobile Portrait Studio Layout:
                // Pinned / Non-Scrollable 16:9 Live Preview Stage fixed at top + Scrollable Editing Controls below!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    PinnedStagePlayerHeader(
                        state = state,
                        cameraFxEngine = viewModel.cameraFxEngine,
                        onPlayPause = viewModel::togglePlayPause,
                        onPrevScene = { viewModel.selectScene((state.activeSceneIndex - 1).coerceAtLeast(0)) },
                        onNextScene = {
                            viewModel.selectScene(
                                (state.activeSceneIndex + 1).coerceAtMost(state.episode.scenes.lastIndex.coerceAtLeast(0))
                            )
                        },
                        onSeek = viewModel::seekToMs,
                        onToggleSfx = viewModel::toggleSfx,
                        onToggleSubtitles = viewModel::toggleSubtitles,
                        onToggleStageAspect = viewModel::toggleStageAspectPreset,
                        onToggleSceneEditMode = viewModel::toggleSceneEditMode,
                        onSelectEditorActor = viewModel::selectEditorActor,
                        onMoveEditorActor = viewModel::moveEditorActor,
                        onAddEditorCharacter = viewModel::addEditorCharacter,
                        onFlipEditorActorFacing = viewModel::flipSelectedEditorActorFacing,
                        onRemoveEditorActor = viewModel::removeSelectedEditorActor,
                        onResetEditorAutoLayout = viewModel::resetEditorAutoLayout,
                        phuleraCallbacks = phuleraEditorCallbacks
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("scrollable_studio_controls"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when (activeCompactTab) {
                            StudioTab.DIRECTOR -> {
                                DirectorInputPanel(
                                    state = state,
                                    directorJsonPreview = directorJsonPreview,
                                    onSetInputMode = viewModel::setInputMode,
                                    onPickAudioFile = {
                                        val mimes = if (state.inputMode == InputMode.MP3_JSON_SCRIPT) {
                                            arrayOf("audio/mpeg", "audio/wav", "audio/x-wav", "audio/*", "video/*")
                                        } else {
                                            arrayOf("video/mp4", "video/*", "audio/*")
                                        }
                                        audioPicker.launch(mimes)
                                    },
                                    onToggleJsonPreview = viewModel::toggleDirectorJson,
                                    onClearUploadedAudio = viewModel::clearUploadedAudio,
                                    onToggleOpeningDisclaimer = viewModel::toggleIncludeOpeningDisclaimer,
                                    onToggleTitleCard = viewModel::toggleIncludeTitleCard,
                                    onUpdateTitleCardPresentsLine = viewModel::updateTitleCardPresentsLine,
                                    onUpdateTitleCardMainTitle = viewModel::updateTitleCardMainTitle,
                                    onUpdateTitleCardSubtitle = viewModel::updateTitleCardSubtitle,
                                    onUpdateTitleCardDurationSec = viewModel::updateTitleCardDurationSec,
                                    onSelectTitleCardAccentTheme = viewModel::selectTitleCardAccentTheme,
                                    onPreviewTitleCard = viewModel::previewTitleCardNow,
                                    onUpdateDisclaimerText = viewModel::updateDisclaimerText,
                                    onResetDisclaimerText = viewModel::resetDefaultDisclaimerText,
                                    onToggleChannelWatermark = viewModel::toggleChannelWatermark,
                                    onUpdateChannelWatermarkText = viewModel::updateChannelWatermarkText,
                                    onPickChannelLogoPng = {
                                        channelLogoPngPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onClearChannelLogoPng = viewModel::clearChannelLogoPng,
                                    onPickIntroMusic = {
                                        introMusicPicker.launch(
                                            arrayOf("audio/*", "video/mp4", "audio/mpeg", "audio/wav", "audio/mp4", "audio/ogg", "video/*")
                                        )
                                    },
                                    onClearIntroMusic = viewModel::clearIntroMusic,
                                    onPreviewIntro = viewModel::previewIntroFromStart,
                                    onToggleBrandedOutro = viewModel::toggleIncludeBrandedOutro,
                                    onPreviewBrandedOutro = viewModel::previewBrandedOutro,
                                    onUpdateFullBuildScript = viewModel::updateFullBuildScript,
                                    onClearBuildScript = viewModel::clearFullBuildScript,
                                    onPickProductionDirectorJson = {
                                        productionDirectorJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    },
                                    onUpdateProductionDirectorJson = viewModel::updateProductionDirectorJsonText,
                                    onClearProductionDirectorJson = viewModel::clearProductionDirectorJson,
                                    onBuildAndSyncProductionPack = { viewModel.buildAndSyncProductionPack(autoExportAfterSync = false) },
                                    onExportFullProductionPack = { viewModel.buildAndSyncProductionPack(autoExportAfterSync = true) },
                                    onToggleSmartDirectorMode = viewModel::setSmartDirectorModeEnabled,
                                    onCheckAndSuggest = viewModel::runCheckAndSuggestAudit,
                                    onToggleAuditExpanded = viewModel::toggleAuditChecklistExpanded,
                                    onToggleAuditSuggestion = viewModel::toggleAuditSuggestionSelection,
                                    onApplySelectedSuggestions = viewModel::applySelectedAuditSuggestions,
                                    onResetToOriginalJson = viewModel::resetToOriginalJson,
                                    onClearProjectNewEpisode = viewModel::clearProjectForNewEpisode,
                                    onToggleViralFxMaster = viewModel::toggleViralFxMaster,
                                    onToggleBreakingNewsTicker = viewModel::toggleBreakingNewsTicker,
                                    onToggleNoticeBoardShoutouts = viewModel::toggleNoticeBoardShoutouts,
                                    onToggleEasterEggs = viewModel::toggleEasterEggs,
                                    onUpdateViewerShoutouts = viewModel::updateViewerShoutouts,
                                    onRenderAndSchedule7PmUpload = viewModel::renderAndSchedule7PmUpload,
                                    onLoadLatestEpisodeFromDrive = viewModel::loadLatestEpisodeFromDrive,
                                    onUpdateDriveClientIdAndSync = viewModel::updateDriveSyncWebhookUrl,
                                    onPublishAllInOne = viewModel::publishFullEpisodeAndThreeShorts,
                                    onCancelAllInOneQueue = viewModel::cancelAllInOnePublishQueue,
                                    onOpenYouTubeUrl = ::openYouTubeUrl,
                                    onToggleInstagramReels = viewModel::setAlsoPostShortsToInstagramReels
                                )
                                StageActionsAndFxPanel(
                                    state = state,
                                    onPrevScene = { viewModel.selectScene((state.activeSceneIndex - 1).coerceAtLeast(0)) },
                                    onNextScene = {
                                        viewModel.selectScene(
                                            (state.activeSceneIndex + 1).coerceAtMost(state.episode.scenes.lastIndex.coerceAtLeast(0))
                                        )
                                    },
                                    onTriggerLiveSfx = viewModel::previewSfx,
                                    onTriggerLiveFx = viewModel::triggerLiveCameraFx,
                                    onExportVideo = { viewModel.exportEpisodeVideo() },
                                    onSelectRenderQuality = viewModel::setRenderQuality,
                                    onFastRenderVideo = viewModel::fastRenderVideo,
                                    onDirectUploadToYouTube = viewModel::uploadDirectlyToYouTube,
                                    onCancelUpload = viewModel::cancelYouTubeUpload,
                                    onPickVideoFileForYouTube = {
                                        youtubeVideoPicker.launch(arrayOf("video/mp4", "video/webm", "video/*"))
                                    },
                                    onOpenYouTubeUrl = ::openYouTubeUrl,
                                    onCancelExport = viewModel::cancelExportVideo,
                                    onShareExportedFile = { file -> shareFile(file, "video/mp4", "Share Desi Katha MP4") },
                                    onClearUploadedAudio = viewModel::clearUploadedAudio,
                                    onExport30sShort = viewModel::export30sShort,
                                    onUploadShortToYouTube = viewModel::renderAndUploadShortToYouTube,
                                    onWatchShortPreview = viewModel::openShortPreview,
                                    onSaveShortThumbnail = viewModel::saveShortThumbnailToGallery,
                                    onUploadShortWithThumbnail = viewModel::uploadAutoShortWithThumbnail,
                                    onSelectShortPublishSlot = viewModel::setShortPublishSlot,
                                    onToggleInstagramReels = viewModel::setAlsoPostShortsToInstagramReels
                                )
                            }
                            StudioTab.TIMELINE -> Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                StageActionsAndFxPanel(
                                    state = state,
                                    onPrevScene = { viewModel.selectScene((state.activeSceneIndex - 1).coerceAtLeast(0)) },
                                    onNextScene = {
                                        viewModel.selectScene(
                                            (state.activeSceneIndex + 1).coerceAtMost(state.episode.scenes.lastIndex.coerceAtLeast(0))
                                        )
                                    },
                                    onTriggerLiveSfx = viewModel::previewSfx,
                                    onTriggerLiveFx = viewModel::triggerLiveCameraFx,
                                    onExportVideo = { viewModel.exportEpisodeVideo() },
                                    onSelectRenderQuality = viewModel::setRenderQuality,
                                    onFastRenderVideo = viewModel::fastRenderVideo,
                                    onDirectUploadToYouTube = viewModel::uploadDirectlyToYouTube,
                                    onCancelUpload = viewModel::cancelYouTubeUpload,
                                    onPickVideoFileForYouTube = {
                                        youtubeVideoPicker.launch(arrayOf("video/mp4", "video/webm", "video/*"))
                                    },
                                    onOpenYouTubeUrl = ::openYouTubeUrl,
                                    onCancelExport = viewModel::cancelExportVideo,
                                    onShareExportedFile = { file -> shareFile(file, "video/mp4", "Share Desi Katha MP4") },
                                    onClearUploadedAudio = viewModel::clearUploadedAudio,
                                    onExport30sShort = viewModel::export30sShort,
                                    onUploadShortToYouTube = viewModel::renderAndUploadShortToYouTube,
                                    onWatchShortPreview = viewModel::openShortPreview,
                                    onSaveShortThumbnail = viewModel::saveShortThumbnailToGallery,
                                    onUploadShortWithThumbnail = viewModel::uploadAutoShortWithThumbnail,
                                    onSelectShortPublishSlot = viewModel::setShortPublishSlot,
                                    onToggleInstagramReels = viewModel::setAlsoPostShortsToInstagramReels
                                )
                                VisualTimelinePanel(
                                    state = state,
                                    onSelectScene = viewModel::selectScene,
                                    onSeekMs = viewModel::seekToMs
                                )
                                SyncOffsetAndAnchorCard(
                                    state = state,
                                    onNudgeOffsetMs = viewModel::nudgeSyncOffset,
                                    onResetOffset = viewModel::resetSyncOffset,
                                    onAnchorSceneStartToCurrentAudio = viewModel::anchorActiveSceneStartToCurrentAudio
                                )
                                VoiceSpeakerMapperCard(
                                    state = state,
                                    onReassignVoiceCluster = viewModel::reassignVoiceCluster
                                )
                                CastAndSceneEditorCard(
                                    state = state,
                                    onSetLeftCharacter = viewModel::setSceneLeftCharacter,
                                    onSetRightCharacter = viewModel::setSceneRightCharacter,
                                    onSwapLeftRight = viewModel::swapSceneLeftRightCharacters,
                                    onSelectBackground = viewModel::applyBackgroundToCurrentScene,
                                    onToggleBackgroundLock = viewModel::toggleSceneBackgroundLock
                                )
                            }
                            StudioTab.ASSETS -> AssetBrowserPanel(
                                state = state,
                                onSelectCategory = viewModel::selectAssetCategory,
                                onSearchChange = viewModel::updateAssetSearch,
                                onAddCharacter = viewModel::addOrSwapCharacterInScene,
                                onImportChromaToonsJson = { rigJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                onImportSfxBundleZip = { bundleZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                                onSelectBackground = viewModel::applyBackgroundToCurrentScene,
                                onSelectLighting = viewModel::applyLightingToCurrentScene,
                                onSelectProp = viewModel::applyPropToActiveSpeaker,
                                onSelectEffect = viewModel::applyEffectToCurrentScene,
                                onPreviewSfx = viewModel::previewSfx,
                                onPendingCustomAssetIdChange = viewModel::updatePendingCustomAssetId,
                                onPendingCustomMotionChange = viewModel::updatePendingCustomMotionPreset,
                                onUploadCustomAsset = {
                                    customAssetPicker.launch(arrayOf("image/png", "image/svg+xml", "image/*"))
                                },
                                onUpdateCustomAssetMotion = viewModel::updateCustomAssetMotionPreset,
                                onRemoveCustomAsset = viewModel::removeCustomStageAsset,
                                onExportLearnedAssets = {
                                    scope.launch {
                                        val file = viewModel.exportLearnedAssetsLibraryFile()
                                        shareFile(file, "application/json", "Export Desi Katha Learned Assets")
                                    }
                                },
                                onToggleAutoBuildOnJsonLoad = viewModel::toggleAutoBuildOnJsonLoad,
                                onAutoBuildMissingAssets = viewModel::autoBuildMissingAssetsNow,
                                onRegenerateAssetWithAi = viewModel::regenerateAssetWithAi,
                                onOverrideCustomAsset = { assetId, categoryTag ->
                                    viewModel.prepareCustomOverrideUpload(assetId, categoryTag)
                                    customAssetPicker.launch(arrayOf("image/png", "image/svg+xml", "image/*"))
                                },
                                onImportVillagePackJson = {
                                    villagePackJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                onClearVillagePack = viewModel::clearVillagePack
                            )
                            StudioTab.YOUTUBE -> YouTubeDashboardPanel(
                                state = state,
                                onGenerateSeo = viewModel::generateYouTubeSeoWithGemini,
                                onRegenerateThumbnail = viewModel::regenerateThumbnail,
                                onSaveShareThumbnail = {
                                    scope.launch {
                                        val file = viewModel.saveThumbnailToFile(saveToGallery = true)
                                        if (file != null) shareFile(file, "image/jpeg", "Share YouTube Thumbnail")
                                    }
                                },
                                onUpdateEpisodeMainTitle = viewModel::updateYouTubeEpisodeMainTitle,
                                onUpdateTitleSuffix = viewModel::updateYouTubeTitleSuffix,
                                onUpdateDescriptionTemplate = viewModel::updateYouTubeDescriptionTemplate,
                                onUpdateBaseTags = viewModel::updateYouTubeBaseTags,
                                onResetYouTubeTemplate = viewModel::resetYouTubeTemplateToDefaults,
                                onCopyToClipboard = { label, text ->
                                    clipboardManager.setText(AnnotatedString(text))
                                    viewModel.notifyToast("Copied $label!")
                                },
                                onUpdateThumbnailHook = viewModel::updateThumbnailTitle,
                                onUpdateThumbnailSubtext = viewModel::updateThumbnailSubtext,
                                onUpdateMakeWebhookUrl = viewModel::updateMakeWebhookUrl,
                                onLockMakeWebhook = viewModel::lockMakeWebhookConnection,
                                onEditMakeWebhook = viewModel::unlockMakeWebhookForEdit,
                                onUpdateCloudinaryCloudName = viewModel::updateCloudinaryCloudName,
                                onUpdateCloudinaryUploadPreset = viewModel::updateCloudinaryUploadPreset,
                                onLockCloudinary = viewModel::lockCloudinaryConfig,
                                onEditCloudinary = viewModel::unlockCloudinaryForEdit,
                                onUpdateMakeVideoFileUrl = viewModel::updateMakeVideoFileUrl,
                                onUpdateClientId = viewModel::updateOAuthClientId,
                                onUpdateAccessToken = viewModel::updateOAuthAccessToken,
                                onSignInWithGoogle = viewModel::signInWithGoogleForYouTube,
                                onDisconnectYouTube = viewModel::disconnectYouTubeOAuth,
                                onPickVideoForUpload = {
                                    youtubeVideoPicker.launch(arrayOf("video/mp4", "video/webm", "video/*"))
                                },
                                onOpenYouTubeUrl = ::openYouTubeUrl,
                                onSelectPrivacy = viewModel::setSelectedPrivacy,
                                onUpdateScheduleIso = viewModel::updateScheduleIso,
                                onQueueUpload = { viewModel.queueAndRunYouTubeUpload() },
                                onCancelUpload = viewModel::cancelYouTubeUpload,
                                onToggleBrandedOutro = viewModel::toggleIncludeBrandedOutro,
                                onRetryYouTubeUpload = viewModel::retryMakeYouTubeUpload,
                                onDownloadLastRenderedVideo = {
                                    scope.launch {
                                        val (file, savedPath) = viewModel.downloadLastRenderedVideo()
                                        if (savedPath == null && file != null) {
                                            shareFile(file, "video/mp4", "Save Desi Katha MP4")
                                        }
                                    }
                                },
                                onWatchShortPreview = viewModel::openShortPreview,
                                onSaveShortThumbnail = viewModel::saveShortThumbnailToGallery,
                                onUploadShortWithThumbnail = viewModel::uploadAutoShortWithThumbnail,
                                onSelectDailyPublishMode = viewModel::selectDailyPublishMode,
                                onRenderAndSchedule7PmUpload = viewModel::renderAndSchedule7PmUpload,
                                onSelectShortPublishSlot = viewModel::setShortPublishSlot,
                                onPublishAllInOne = viewModel::publishFullEpisodeAndThreeShorts,
                                onCancelAllInOneQueue = viewModel::cancelAllInOnePublishQueue,
                                onToggleInstagramReels = viewModel::setAlsoPostShortsToInstagramReels,
                                onRegenerateViralSeoTags = viewModel::regenerateViralSeoTags
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }

        if (state.showAiDirectorSettings) {
            AiDirectorSettingsDialog(
                savedApiKey = state.openRouterApiKey,
                onDismiss = viewModel::closeAiDirectorSettings,
                onSaveKey = viewModel::saveOpenRouterApiKey,
                onClearKey = viewModel::clearOpenRouterApiKey
            )
        }

        val previewingClip = state.previewingShortClip
        if (previewingClip != null) {
            ShortClipPreviewDialog(
                state = state,
                clip = previewingClip,
                cameraFxEngine = viewModel.cameraFxEngine,
                onPlayPause = viewModel::togglePlayPause,
                onSeekLocalMs = viewModel::seekShortPreview,
                onSaveShortThumbnail = viewModel::saveShortThumbnailToGallery,
                onUploadShortWithThumbnail = viewModel::uploadAutoShortWithThumbnail,
                onOpenYouTubeUrl = ::openYouTubeUrl,
                onDismiss = viewModel::closeShortPreview
            )
        }
    }
}

@Composable
private fun StageRenderModePillToggle(
    activeMode: StageRenderMode,
    onSelectMode: (StageRenderMode) -> Unit,
    compactLabels: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, StudioOutline),
        modifier = modifier.testTag("stage_render_mode_selector")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(2.dp)
        ) {
            StageRenderMode.entries.forEach { mode ->
                val isSelected = activeMode == mode
                val tag = if (mode == StageRenderMode.HYBRID_3D) {
                    "stage_mode_hybrid_3d"
                } else {
                    "stage_mode_classic_2d"
                }
                val accentColor = if (mode == StageRenderMode.HYBRID_3D) {
                    PeacockTeal
                } else {
                    MarigoldPrimary
                }
                Surface(
                    onClick = { onSelectMode(mode) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) accentColor.copy(alpha = 0.18f) else Color.Transparent,
                    border = if (isSelected) {
                        BorderStroke(1.dp, accentColor.copy(alpha = 0.75f))
                    } else {
                        null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = if (compactLabels) 7.dp else 10.dp)
                    ) {
                        if (mode == StageRenderMode.HYBRID_3D) {
                            Icon(
                                imageVector = Icons.Default.ViewInAr,
                                contentDescription = null,
                                tint = if (isSelected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (compactLabels) mode.shortLabel else mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CinemaCamAnglePill(
    angle: CinemaCameraAngle,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val accent = when (angle) {
        CinemaCameraAngle.DRONE_ESTABLISHING -> PeacockTeal
        CinemaCameraAngle.LOW_ANGLE_DRAMA -> MarigoldPrimary
        CinemaCameraAngle.HIGH_ANGLE_CHAOS -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }
    val icon = if (angle == CinemaCameraAngle.DRONE_ESTABLISHING) {
        Icons.Default.FlightTakeoff
    } else {
        Icons.Default.Videocam
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier.testTag("cinema_cam_angle_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "Active camera angle: ${angle.label}",
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (compact) angle.shortLabel else angle.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun resolveFileName(context: Context, uri: android.net.Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
