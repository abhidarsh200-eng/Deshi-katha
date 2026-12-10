package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiDirectorService
import com.example.ai.OpenRouterApiKeyStore
import com.example.ai.OpenRouterDirectorService
import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.data.DeshiKathaProjectDB
import com.example.data.SampleEpisodeRepository
import com.example.data.VillagePackAsset
import com.example.data.VillagePackBackground
import com.example.data.VillagePackRepository
import com.example.engine.AudioAndLipSyncEngine
import com.example.engine.AutoAssetDesigner
import com.example.engine.CameraFxEngine
import com.example.engine.CentralDirectorEngine
import com.example.engine.CinemaDroneDirector
import com.example.engine.EdgeTtsTimelineBridge
import com.example.engine.ExportedMediaResult
import com.example.engine.MasterClockSyncEngine
import com.example.engine.OfflineAudioStorySyncEngine
import com.example.engine.ProductionPackParser
import com.example.engine.SmartDirectorAssistant
import com.example.engine.StageCompositor
import com.example.engine.StoryPropEngine
import com.example.engine.VideoExporter
import com.example.engine.ViralSignatureFxEngine
import com.example.engine.VoiceScriptAlignerEngine
import com.example.model.AssetCategory
import com.example.model.CameraCue
import com.example.model.CharacterAttire
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomAssetMotionPreset
import com.example.model.CustomCastMember
import com.example.model.CustomStageAsset
import com.example.model.DEFAULT_DISCLAIMER_TEXT
import com.example.model.DialogueLine
import com.example.model.EditableStageProp
import com.example.model.FacingMode
import com.example.model.IntroConfig
import com.example.model.LightingMode
import com.example.model.ManualHandGesture
import com.example.model.MouthShape
import com.example.model.RenderQualityPreset
import com.example.model.SceneCameraOverride
import com.example.model.SceneCharacterPlacement
import com.example.model.StageAspectPreset
import com.example.model.StageRenderMode
import com.example.model.TimelineSegment
import com.example.model.TitleCardAccentTheme
import com.example.model.UploadQueueStatus
import com.example.model.ViralFxConfig
import com.example.model.VoiceCluster
import com.example.model.VoiceSpeakerMapping
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata
import com.example.model.YouTubeUploadJob
import com.example.model.cleanEpisodeTitleForDisplay
import com.example.youtube.AllInOnePublishItemResult
import com.example.youtube.AllInOnePublishQueueState
import com.example.youtube.AllInOneStepStatus
import com.example.youtube.DailyPublishMode
import com.example.youtube.DailyPublishScheduler
import com.example.youtube.DailyScheduleSnapshot
import com.example.youtube.DriveAuthException
import com.example.youtube.GoogleDriveSyncClient
import com.example.youtube.MakeWebhookClient
import com.example.youtube.PermanentAutomationConnections
import com.example.youtube.ShortPublishSlot
import com.example.youtube.ViralSeoTagEngine
import com.example.youtube.YouTubeOAuthHelper
import com.example.youtube.YouTubeTemplateStore
import com.example.youtube.YouTubeUploadClient
import com.example.youtube.YouTubeUploadTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "StudioViewModel"

enum class InputMode(val label: String) {
    MP4_JSON_SCRIPT("MP4 + JSON + Script"),
    MP3_JSON_SCRIPT("MP3 + JSON + Script")
}
enum class StudioTab(val label: String) { DIRECTOR("Director"), TIMELINE("Timeline"), ASSETS("Assets"), YOUTUBE("YouTube") }

sealed interface AiDirectorState {
    data object Idle : AiDirectorState
    data class Generating(val charsReceived: Int, val stageLabel: String) : AiDirectorState
    data class Success(val summary: String) : AiDirectorState
    data class Error(val message: String) : AiDirectorState
}

data class ExportUiState(
    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val currentFileSizeMb: Float = 0f,
    val statusText: String = "",
    val lastExported: ExportedMediaResult? = null,
    val errorMessage: String? = null
)

data class StudioUiState(
    val episode: ComedyEpisode = SampleEpisodeRepository.createEmptyEpisode(),
    val timelineSegments: List<TimelineSegment> = emptyList(),
    val isPlaying: Boolean = false,
    val playheadMs: Long = 0L,
    val isPreviewingIntroOnEmptyStage: Boolean = false,
    val isPreviewingOutroOnEmptyStage: Boolean = false,
    val activeSceneIndex: Int = 0,
    val activeLineIndex: Int = 0,
    val isSpeakingNow: Boolean = false,
    val activeMouthShape: MouthShape = MouthShape.REST,
    val activeCameraCue: CameraCue = CameraCue.WIDE,
    val fxTriggerTick: Int = 0,
    val ttsEnabled: Boolean = false,
    val sfxEnabled: Boolean = true,
    val showSubtitles: Boolean = true,
    val introConfig: IntroConfig = IntroConfig(),

    // Unified 2-Mode Production Workflow (MP4 + JSON + Script | MP3 + JSON + Script)
    val inputMode: InputMode = InputMode.MP4_JSON_SCRIPT,
    val productionDirectorJsonText: String = "",
    val productionDirectorJsonFileName: String? = null,
    val productionPackActive: Boolean = false,
    val productionPackSceneCount: Int = 0,
    val productionPackCueCount: Int = 0,
    val isUsingUploadedAudio: Boolean = false,
    val isUsingTimelineJson: Boolean = false,
    val timelineJsonFileName: String? = null,
    val timelineJsonRaw: String? = null,
    val timelineJsonSceneCount: Int = 0,
    val timelineJsonLineCount: Int = 0,
    val fullBuildScript: String = "",
    val detectedBuildPauseCount: Int = 0,
    val lastBuildSnappedCount: Int = 0,
    val syncOffsetMs: Long = 0L,
    val isBuildingVoiceScriptSync: Boolean = false,
    val storyPrompt: String = "",
    val targetDurationMinutes: Int = 3,
    val voiceoverTrack: VoiceoverTrack? = null,
    val voiceSpeakerMapping: VoiceSpeakerMapping = VoiceSpeakerMapping(),
    val hybridScriptSyncEnabled: Boolean = true,
    val isExtractingAudio: Boolean = false,
    val extractionStatus: String? = null,
    val aiState: AiDirectorState = AiDirectorState.Idle,
    val showDirectorJson: Boolean = false,

    // OpenRouter Free AI Director Settings (openrouter/free + live :free discovery)
    val openRouterApiKey: String = "",
    val showAiDirectorSettings: Boolean = false,
    val isDirectingWithOpenRouter: Boolean = false,

    // Optional Smart Director Mode (Default = OFF) & Read-Only Assistant Audit
    val smartDirectorModeEnabled: Boolean = false,
    val hasOriginalSnapshotToReset: Boolean = false,
    val auditSuggestions: List<SmartDirectorAssistant.DirectorAuditSuggestion> = emptyList(),
    val hasRunAuditCheck: Boolean = false,
    val isAuditChecklistExpanded: Boolean = true,

    // Optional Signature Viral FX Pack (Default = ALL OFF, persisted in SharedPreferences)
    val viralFxConfig: ViralFxConfig = ViralFxConfig(),
    val isExportingShort: Boolean = false,
    val autoGeneratedShorts: List<ViralSignatureFxEngine.AutoGeneratedShortClip> = emptyList(),
    val isGeneratingAutoShorts: Boolean = false,
    val previewingShortClip: ViralSignatureFxEngine.AutoGeneratedShortClip? = null,
    val uploadingShortId: String? = null,

    // Interactive Scene Editor (Drag-to-Move, Resize, Sit/Stand, Attire, Gesture, Props, Undo)
    val isSceneEditMode: Boolean = false,
    val selectedEditorActorIndex: Int? = null,
    val selectedEditorPropId: String? = null,
    val editorUndoCount: Int = 0,

    // Asset Browser & 50 Characters + Custom PNG/SVG + AI Asset Forge + 3D Village Pack
    val stageRenderMode: StageRenderMode = StageRenderMode.HYBRID_3D,
    val stageAspectPreset: StageAspectPreset = StageAspectPreset.LANDSCAPE_16_9,
    val customRigs: List<CharacterRig> = emptyList(),
    val customAssets: List<CustomStageAsset> = emptyList(),
    val missingAssetSpecs: List<AutoAssetDesigner.MissingAssetSpec> = emptyList(),
    val autoBuildOnJsonLoad: Boolean = true,
    val regeneratingAssetId: String? = null,
    val villagePackAssets: List<VillagePackAsset> = emptyList(),
    val villagePackBackgrounds: List<VillagePackBackground> = emptyList(),
    val villagePackImportStatus: String? = null,
    val pendingCustomAssetId: String = "",
    val pendingCustomMotionPreset: CustomAssetMotionPreset = CustomAssetMotionPreset.HOVER_SKY,
    val pendingCustomCategoryTag: String = "stage_object",
    val customAssetImportStatus: String? = null,
    val isAutoDesigningAssets: Boolean = false,
    val autoAssetDesignStatus: String? = null,
    val selectedAssetCategory: AssetCategory = AssetCategory.CHARACTERS,
    val assetSearchQuery: String = "",
    val totalIndexedArtifacts: Int = AssetRegistry.TOTAL_ARTIFACT_COUNT,
    val rigImportStatus: String? = null,
    val bundleImportStatus: String? = null,

    // Exporter & Smart 1080p YouTube Auto (~80MB) / 4K / 1080p Render Preset
    val selectedRenderQuality: RenderQualityPreset = RenderQualityPreset.YOUTUBE_AUTO_1080,
    val exportState: ExportUiState = ExportUiState(),

    // YouTube Automation, Make.com Webhook & OAuth 2.0 Resumable Upload
    val youtubeEpisodeMainTitle: String = "",
    val thumbnailTitle: String = "",
    val youtubeTemplate: YouTubeUploadTemplate = YouTubeUploadTemplate(),
    val makeWebhookUrl: String = "",
    val isMakeWebhookLocked: Boolean = false,
    val cloudinaryCloudName: String = "",
    val cloudinaryUploadPreset: String = "",
    val isCloudinaryLocked: Boolean = false,
    val makeVideoFileUrl: String = "",
    val alsoPostShortsToInstagramReels: Boolean = true,
    val thumbnailBitmap: Bitmap? = null,
    val thumbnailPeakSummary: String? = null,
    val thumbnailFileSizeBytes: Long? = null,
    val youtubeLocationName: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_LOCATION,
    val youtubeCountryCode: String = ViralSeoTagEngine.DEFAULT_YOUTUBE_COUNTRY,
    val isGeneratingSeo: Boolean = false,
    val seoError: String? = null,
    val oauthClientId: String = "",
    val oauthAccessToken: String = "",
    val youtubeAuthInProgress: Boolean = false,
    val youtubeAuthStatus: String? = null,
    val isDirectUploadingToYouTube: Boolean = false,
    val uploadPipelineStep: Int = 0, // 0=Idle, 1=Render, 2=Cloudinary, 3=Make.com->YT, 4=Published
    val directYouTubeUploadProgress: Float = 0f,
    val directYouTubeUploadStatus: String? = null,
    val lastCloudinarySecureUrl: String? = null,
    val lastUploadedYouTubeUrl: String? = null,
    val pickedUploadVideoFile: File? = null,
    val pickedUploadVideoName: String? = null,
    val dailyScheduleSnapshot: DailyScheduleSnapshot = DailyPublishScheduler.evaluate(),
    val dailyPublishMode: DailyPublishMode = dailyScheduleSnapshot.recommendedDefaultMode,
    val shortPublishSlots: Map<Int, ShortPublishSlot> = emptyMap(),
    val selectedPrivacy: String = if (dailyScheduleSnapshot.recommendedDefaultMode == DailyPublishMode.SCHEDULE_7PM_IST) "private" else "public",
    val scheduleDateTimeIso: String = if (dailyScheduleSnapshot.recommendedDefaultMode == DailyPublishMode.SCHEDULE_7PM_IST) dailyScheduleSnapshot.targetPublishAtIso else "",
    val uploadQueue: List<YouTubeUploadJob> = emptyList(),
    val allInOnePublishQueue: AllInOnePublishQueueState = AllInOnePublishQueueState(),
    // Google Drive 1-Tap Daily Sync via Zero-Login Make.com Drive Sync Webhook (`Deshi Katha Daily` folder)
    val driveSyncWebhookUrl: String = "",
    val isSyncingFromDrive: Boolean = false,
    val driveSyncProgressText: String? = null,
    val driveSyncStatusChipText: String? = null,
    val driveSyncError: String? = null,
    val driveSyncNeedsClientIdPrompt: Boolean = false,
    val driveSyncedFilesSummary: String? = null,
    val driveThumbnailBitmap: Bitmap? = null,
    val driveThumbnailFileName: String? = null,
    val isProjectRestored: Boolean = false,
    val restoredProjectTimestampMs: Long? = null,
    val toastMessage: String? = null
) {
    val allCharacters: List<CharacterRig>
        get() = customRigs + CharacterCatalog.starterPack50

    val activeScene: ComedyScene?
        get() = episode.scenes.getOrNull(activeSceneIndex) ?: episode.scenes.firstOrNull()

    val activeLine: DialogueLine?
        get() = activeScene?.dialogueLines?.getOrNull(activeLineIndex)

    val activeCinemaCameraAngle: com.example.model.CinemaCameraAngle
        get() {
            val scene = activeScene ?: return com.example.model.CinemaCameraAngle.STEADICAM_ORBIT
            val line = activeLine
            val resolved = com.example.engine.AutoCameraDirector.resolveSpeakerAndListener(scene, line, customRigs)
            val speakerX = resolved.speakerPlacement?.xNorm ?: 0.27f
            val listenerX = resolved.listenerPlacement?.xNorm
            return com.example.engine.CinemaDroneDirector.resolveActiveAngle(
                scene = scene,
                activeLine = line,
                timeSec = syncedEpisodePlayheadMs / 1000f,
                speakerXNorm = speakerX,
                blockingMode = line?.blocking,
                interaction = line?.interaction,
                isMidLineReactionCut = false,
                reactionTargetXNorm = listenerX
            )
        }

    val introOffsetMs: Long
        get() = introConfig.totalIntroOffsetMs

    val isShowingDisclaimer: Boolean
        get() = introConfig.includeOpeningDisclaimer && playheadMs < introConfig.disclaimerDurationMs

    val isShowingTitleCard: Boolean
        get() = introConfig.includeTitleCard && !isShowingDisclaimer && playheadMs < introOffsetMs

    val shouldRenderIntroOnStage: Boolean
        get() = (isShowingDisclaimer || isShowingTitleCard) &&
            (episode.scenes.isNotEmpty() || isPlaying || isPreviewingIntroOnEmptyStage)

    val resolvedEpisodeDurationMs: Long
        get() {
            if (episode.scenes.isEmpty() && !hasActiveVoiceover) return 0L
            val segEnd = timelineSegments.lastOrNull()?.endMs ?: episode.totalDurationMs
            val audioEnd = if (hasActiveVoiceover) voiceoverTrack?.durationMs ?: 0L else 0L
            return maxOf(segEnd, audioEnd).coerceAtLeast(2000L)
        }

    val outroStartMs: Long
        get() = introOffsetMs + resolvedEpisodeDurationMs

    val isShowingOutro: Boolean
        get() = introConfig.includeBrandedOutro &&
            resolvedEpisodeDurationMs > 0L &&
            playheadMs >= outroStartMs

    val shouldRenderOutroOnStage: Boolean
        get() = (isShowingOutro && (episode.scenes.isNotEmpty() || isPlaying)) ||
            (introConfig.includeBrandedOutro && isPreviewingOutroOnEmptyStage && !isShowingDisclaimer && !isShowingTitleCard)

    val episodePlayheadMs: Long
        get() = (playheadMs - introOffsetMs).coerceAtLeast(0L)

    val syncedEpisodePlayheadMs: Long
        get() = (episodePlayheadMs + syncOffsetMs).coerceAtLeast(0L)

    val isOpenRouterReady: Boolean
        get() = openRouterApiKey.isNotBlank()

    val isYouTubeConnected: Boolean
        get() = oauthAccessToken.isNotBlank()

    val isMakeWebhookConnected: Boolean
        get() {
            val trimmed = makeWebhookUrl.trim()
            return trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true)
        }

    val isCloudinaryConfigured: Boolean
        get() = cloudinaryCloudName.trim().isNotBlank() && cloudinaryUploadPreset.trim().isNotBlank()

    val convertedMakeVideoUrl: String
        get() = MakeWebhookClient.convertToDirectDownloadUrl(makeVideoFileUrl)

    val isMakeVideoUrlValid: Boolean
        get() {
            val converted = convertedMakeVideoUrl
            return converted.startsWith("https://", ignoreCase = true) ||
                converted.startsWith("http://", ignoreCase = true)
        }

    val resolvedYouTubeFinalTitle: String
        get() = youtubeTemplate.buildFinalTitle(youtubeEpisodeMainTitle)

    val resolvedThumbnailTitle: String
        get() {
            val custom = thumbnailTitle.trim()
            if (custom.isNotEmpty()) return custom
            val main = youtubeEpisodeMainTitle.trim()
            if (main.isNotEmpty()) return main
            val epTitle = episode.title.trim()
            if (epTitle.isNotEmpty() &&
                !epTitle.equals("Desi Katha", ignoreCase = true) &&
                !epTitle.equals("Ready to Direct", ignoreCase = true)
            ) {
                return epTitle
            }
            return episode.youtubeMetadata.thumbnailHookText.trim().ifBlank { "Deshi Katha" }
        }

    val resolvedYouTubeDescription: String
        get() = youtubeTemplate.buildPopulatedDescription(youtubeEpisodeMainTitle)

    val resolvedYouTubeTags: List<String>
        get() = youtubeTemplate.buildFinalTagsList(
            episodeMainTitle = youtubeEpisodeMainTitle,
            episode = episode,
            customRigs = customRigs
        )

    val resolvedYouTubeTagsCsv: String
        get() = youtubeTemplate.buildFinalTagsCsv(
            episodeMainTitle = youtubeEpisodeMainTitle,
            episode = episode,
            customRigs = customRigs
        )

    val resolvedYouTubeTagCharCount: Int
        get() = ViralSeoTagEngine.computeYouTubeTagCharacterCount(resolvedYouTubeTags)

    val hasActiveVoiceover: Boolean
        get() = (
            isUsingUploadedAudio ||
                inputMode == InputMode.MP4_JSON_SCRIPT ||
                inputMode == InputMode.MP3_JSON_SCRIPT
            ) && voiceoverTrack != null
}

private data class SceneEditUndoSnapshot(
    val sceneIndex: Int,
    val lineIndex: Int,
    val backgroundId: String,
    val sceneCameraOverride: SceneCameraOverride?,
    val customCast: List<CustomCastMember>?,
    val customProps: List<EditableStageProp>?,
    val lineCameraOverride: SceneCameraOverride?
)

private data class ThumbnailRenderTrigger(
    val resolvedTitle: String,
    val subtext: String,
    val episodeId: String,
    val scenesHash: Int,
    val leadCharId: String,
    val coStarCharId: String,
    val customRigsKey: Int,
    val customAssetsKey: Int,
    val renderMode: StageRenderMode,
    val viralFxConfig: ViralFxConfig
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val directorService = GeminiDirectorService()
    private val openRouterApiKeyStore = OpenRouterApiKeyStore(application)
    private val openRouterDirectorService = OpenRouterDirectorService()
    private val audioEngine = AudioAndLipSyncEngine(application)
    private val customAssetRepository = CustomAssetRepository(application)
    private val villagePackRepository = VillagePackRepository(application)
    private val youtubeOAuthHelper = YouTubeOAuthHelper(application)
    private val youtubeTemplateStore = YouTubeTemplateStore(application)
    private val projectDb = DeshiKathaProjectDB(application)
    private val makeWebhookClient = MakeWebhookClient()
    private val youtubeClient = YouTubeUploadClient()
    private val googleDriveSyncClient = GoogleDriveSyncClient()
    val cameraFxEngine = CameraFxEngine().apply { loadPresets(application) }

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var playbackJob: Job? = null
    private var exportJob: Job? = null
    private var uploadJob: Job? = null
    private var autoBuildJob: Job? = null
    private var outroPrepJob: Job? = null
    private var autoSaveJob: Job? = null
    private var lastAutoBuiltSignature: String? = null
    private val activeUploadCall = AtomicReference<Call?>(null)
    private val uploadCancelledFlag = AtomicBoolean(false)
    private var isCustomIntroMusic: Boolean = false
    @Volatile
    private var isRestoringProject: Boolean = false
    private var userManuallyPickedPublishMode: Boolean = false
    private var lastTriggeredSpeechLineId: String? = null
    private var lastTriggeredSegmentLineId: String? = null
    private var lastActiveSceneIdForCleanup: String? = null
    private var lastAutoSfxPlayedEpisodeMs: Long = -18_000L
    private var playbackWallStartMs: Long = 0L
    private var playbackBaseOffsetMs: Long = 0L
    private var voiceoverStartedInPlayback: Boolean = false
    private var outroStartedInPlayback: Boolean = false

    // Untouched original snapshots for lossless Smart Director OFF/ON toggling & Reset to Original JSON
    private var originalUntouchedEpisode: ComedyEpisode? = null
    private var originalUntouchedJsonText: String? = null
    private var originalUntouchedJsonFileName: String? = null

    // Multi-step Undo Stack for Interactive Scene & Map Editor (max 30 snapshots)
    private val sceneEditUndoStack = ArrayDeque<SceneEditUndoSnapshot>()
    private val maxEditorUndoSteps = 30

    init {
        val manifestTotal = AssetRegistry.readManifestTotal(application)
        val initialEpisode = SampleEpisodeRepository.createEmptyEpisode()
        val initialCue = CameraCue.WIDE
        val savedOpenRouterKey = openRouterApiKeyStore.loadApiKey()
        val savedCustomAssets = customAssetRepository.loadAllPersistedAssets()
        val persistedVillagePack = villagePackRepository.loadPersistedPack()
        val savedYtClientId = youtubeOAuthHelper.loadClientId()
        val savedYtToken = youtubeOAuthHelper.loadAccessToken()
        val savedYtTemplate = youtubeTemplateStore.loadTemplate()
        val savedConnections = youtubeTemplateStore.loadPermanentConnections()
        val savedViralFx = loadPersistedViralFxConfig()
        cameraFxEngine.trigger(initialCue, 0f)
        originalUntouchedEpisode = null
        _uiState.update {
            it.copy(
                viralFxConfig = savedViralFx,
                episode = initialEpisode.copy(
                    youtubeMetadata = savedYtTemplate.applyToMetadata(initialEpisode.youtubeMetadata, "")
                ),
                timelineSegments = emptyList(),
                activeCameraCue = initialCue,
                ttsEnabled = false,
                isPreviewingIntroOnEmptyStage = false,
                introConfig = it.introConfig.copy(
                    titleCardMainTitle = ""
                ),
                youtubeEpisodeMainTitle = "",
                thumbnailTitle = "",
                youtubeTemplate = savedYtTemplate,
                makeWebhookUrl = savedConnections.makeWebhookUrl,
                isMakeWebhookLocked = savedConnections.isMakeWebhookLocked,
                cloudinaryCloudName = savedConnections.cloudinaryCloudName,
                cloudinaryUploadPreset = savedConnections.cloudinaryUploadPreset,
                isCloudinaryLocked = savedConnections.isCloudinaryLocked,
                makeVideoFileUrl = savedConnections.makeVideoFileUrl,
                alsoPostShortsToInstagramReels = savedConnections.alsoInstagramReels,
                driveSyncWebhookUrl = savedConnections.driveSyncWebhookUrl,
                totalIndexedArtifacts = manifestTotal,
                openRouterApiKey = savedOpenRouterKey,
                customAssets = savedCustomAssets,
                villagePackAssets = persistedVillagePack.assets,
                villagePackBackgrounds = persistedVillagePack.backgrounds,
                villagePackImportStatus = if (persistedVillagePack.assets.isNotEmpty() || persistedVillagePack.backgrounds.isNotEmpty()) {
                    "Loaded ${persistedVillagePack.assets.size} 3D assets • ${persistedVillagePack.backgrounds.size} village zones offline"
                } else null,
                oauthClientId = savedYtClientId,
                oauthAccessToken = savedYtToken,
                youtubeAuthStatus = if (savedYtToken.isNotBlank()) "YouTube OAuth Connected" else null
            )
        }
        // Live Missing-Asset Scanner + Optional Auto-Asset Forge on JSON Load
        viewModelScope.launch {
            _uiState
                .map { Triple(it.episode.scenes, it.customAssets, it.customRigs to it.villagePackAssets.size) }
                .distinctUntilChanged()
                .collectLatest { (scenes, customAssets, rigsAndPack) ->
                    if (scenes.isEmpty()) {
                        _uiState.update { it.copy(missingAssetSpecs = emptyList()) }
                    } else {
                        val s = _uiState.value
                        val missing = withContext(Dispatchers.Default) {
                            AutoAssetDesigner.findMissingAssetSpecs(s.episode, customAssets, rigsAndPack.first)
                        }
                        _uiState.update { it.copy(missingAssetSpecs = missing) }
                        if (missing.isNotEmpty() && s.autoBuildOnJsonLoad && autoBuildJob?.isActive != true) {
                            val sig = "${s.episode.episodeId}:${missing.joinToString(",") { "${it.categoryTag}:${it.id}" }}"
                            if (lastAutoBuiltSignature != sig) {
                                lastAutoBuiltSignature = sig
                                val episodeSnapshot = s.episode
                                autoBuildJob = viewModelScope.launch {
                                    autoDesignMissingAssetsForEpisode(episodeSnapshot)
                                }
                            }
                        }
                    }
                }
        }
        // Live IST 3 PM – 9 PM Studio Window ticker (updates every 30s without user interaction)
        viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                refreshDailyScheduleWindow()
            }
        }
        // Live reactive observer: immediately captures peak-drama 1280x720 scene thumbnail whenever
        // episode scenes, thumbnailTitle, renderMode, customAssets, or custom rigs change.
        viewModelScope.launch {
            _uiState
                .map { s ->
                    ThumbnailRenderTrigger(
                        resolvedTitle = s.resolvedThumbnailTitle,
                        subtext = s.episode.youtubeMetadata.thumbnailSubtext,
                        episodeId = s.episode.episodeId,
                        scenesHash = s.episode.scenes.hashCode(),
                        leadCharId = s.episode.youtubeMetadata.leadCharacterId,
                        coStarCharId = s.episode.youtubeMetadata.coStarCharacterId,
                        customRigsKey = s.customRigs.hashCode(),
                        customAssetsKey = s.customAssets.hashCode(),
                        renderMode = s.stageRenderMode,
                        viralFxConfig = s.viralFxConfig
                    )
                }
                .distinctUntilChanged()
                .collectLatest {
                    val s = _uiState.value
                    val driveThumb = s.driveThumbnailBitmap
                    if (driveThumb != null && !driveThumb.isRecycled) {
                        _uiState.update { cur ->
                            cur.copy(
                                thumbnailBitmap = driveThumb,
                                thumbnailPeakSummary = "Google Drive Custom Thumbnail"
                            )
                        }
                        return@collectLatest
                    }
                    val (bmp, peakSummary, estBytes) = withContext(Dispatchers.Default) {
                        val peak = StageCompositor.selectPeakDramaThumbnailCue(s.episode)
                        val peakLabel = if (peak != null) {
                            val sec = peak.timestampSec.toInt().coerceAtLeast(0)
                            "${peak.reason} @ %02d:%02d".format(sec / 60, sec % 60)
                        } else {
                            "Phulera Stage Capture"
                        }
                        val rendered = StageCompositor.renderYouTubeThumbnailBitmap(
                            episode = s.episode,
                            customRigs = s.customRigs,
                            thumbnailTitleOverride = s.resolvedThumbnailTitle,
                            context = getApplication(),
                            customAssets = s.customAssets,
                            renderMode = s.stageRenderMode,
                            viralFxConfig = s.viralFxConfig,
                            introConfig = s.introConfig.copy(showChannelWatermark = false)
                        )
                        val jpgBytes = estimateCompressedJpegSize(rendered)
                        Triple(rendered, peakLabel, jpgBytes)
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            thumbnailBitmap = bmp,
                            thumbnailPeakSummary = peakSummary,
                            thumbnailFileSizeBytes = estBytes
                        )
                    }
                }
        }
        // Auto-Shorts Studio reactive generator: automatically detects 2–3 distinct 25–35s comedy
        // highlights & renders 9:16 vertical thumbnails whenever a long-form episode is loaded/updated.
        viewModelScope.launch {
            _uiState
                .map { s ->
                    listOf(
                        s.episode.episodeId,
                        s.episode.scenes.hashCode(),
                        s.timelineSegments.size,
                        s.stageRenderMode,
                        s.customRigs.size,
                        s.customAssets.size,
                        s.viralFxConfig
                    )
                }
                .distinctUntilChanged()
                .collectLatest {
                    val s = _uiState.value
                    if (s.episode.scenes.isEmpty()) {
                        _uiState.update { cur ->
                            cur.copy(
                                autoGeneratedShorts = emptyList(),
                                isGeneratingAutoShorts = false,
                                previewingShortClip = null
                            )
                        }
                        return@collectLatest
                    }
                    _uiState.update { cur -> cur.copy(isGeneratingAutoShorts = true) }
                    val existingUrls = s.autoGeneratedShorts
                        .mapNotNull { c -> c.uploadedShortsUrl?.let { url -> c.id to url } }
                        .toMap()
                    val generated = withContext(Dispatchers.Default) {
                        val segments = s.timelineSegments.ifEmpty { VideoExporter.buildTimelineSegments(s.episode) }
                        val totalEpMs = maxOf(
                            segments.lastOrNull()?.endMs ?: 0L,
                            if (s.hasActiveVoiceover) s.voiceoverTrack?.durationMs ?: 0L else 0L,
                            s.episode.totalDurationMs
                        ).coerceAtLeast(3_000L)
                        val baseClips = ViralSignatureFxEngine.selectAutoShortsClips(
                            episode = s.episode,
                            segments = segments,
                            totalDurationMs = totalEpMs,
                            maxClips = 3
                        )
                        baseClips.map { clip ->
                            val previewThumb = runCatching {
                                ViralSignatureFxEngine.renderShortThumbnailBitmap(
                                    episode = s.episode,
                                    clip = clip,
                                    customRigs = s.customRigs,
                                    customAssets = s.customAssets,
                                    renderMode = s.stageRenderMode,
                                    viralFxConfig = s.viralFxConfig,
                                    introConfig = s.introConfig,
                                    targetWidth = 450,
                                    targetHeight = 800
                                )
                            }.getOrNull()
                            clip.copy(
                                thumbnailBitmap = previewThumb,
                                uploadedShortsUrl = existingUrls[clip.id]
                            )
                        }
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            autoGeneratedShorts = generated,
                            isGeneratingAutoShorts = false
                        )
                    }
                }
        }
        regenerateThumbnail()
        // Load official circular Deshi Katha brand logo, restore saved active_project (if any), & default intro theme
        viewModelScope.launch(Dispatchers.IO) {
            val brandLogo = runCatching { loadOfficialDeshiKathaLogoBitmap(getApplication()) }.getOrNull()
            if (brandLogo != null) {
                _uiState.update { s ->
                    s.copy(
                        introConfig = s.introConfig.copy(defaultBrandLogoBitmap = brandLogo),
                        fxTriggerTick = s.fxTriggerTick + 1
                    )
                }
            }

            val snapshot = runCatching {
                projectDb.loadActiveProject { filePath, durationMs ->
                    audioEngine.analyzeAudioFileToLipSync(filePath, durationMs)
                }
            }.getOrNull()

            if (snapshot != null) {
                val curCheck = _uiState.value
                val userAlreadyStartedInput = curCheck.voiceoverTrack != null ||
                    curCheck.productionDirectorJsonText.isNotBlank() ||
                    curCheck.fullBuildScript.isNotBlank()
                if (!userAlreadyStartedInput) {
                    isRestoringProject = true
                    try {
                        restoreProjectFromSnapshot(snapshot, brandLogo)
                    } finally {
                        isRestoringProject = false
                    }
                }
            }

            if (_uiState.value.introConfig.introMusicLocalPath == null) {
                runCatching {
                    val (name, path, durMs) = audioEngine.ensureDefaultIntroThemeFile()
                    _uiState.update { s ->
                        if (s.introConfig.introMusicLocalPath == null) {
                            s.copy(
                                introConfig = s.introConfig.copy(
                                    introMusicFileName = name,
                                    introMusicLocalPath = path,
                                    introMusicDurationMs = durMs
                                )
                            )
                        } else s
                    }
                }
            }

            refreshOutroMusicClipAsync()
        }
    }

    private fun refreshOutroMusicClipAsync() {
        outroPrepJob?.cancel()
        outroPrepJob = viewModelScope.launch(Dispatchers.IO) {
            val cur = _uiState.value
            val clipPath = runCatching {
                audioEngine.prepareOutroMusicClipWav(
                    voiceoverPath = cur.voiceoverTrack?.localAudioFilePath,
                    lipSyncAnalysis = cur.voiceoverTrack?.lipSyncAnalysis,
                    introMusicPath = cur.introConfig.introMusicLocalPath
                )
            }.getOrNull()
            if (clipPath != null) {
                _uiState.update { s ->
                    s.copy(introConfig = s.introConfig.copy(outroMusicLocalPath = clipPath))
                }
            }
        }
    }

    private suspend fun restoreProjectFromSnapshot(
        snapshot: com.example.data.RestoredProjectSnapshot,
        brandLogo: Bitmap?
    ) {
        val currentState = _uiState.value
        val track = snapshot.voiceoverTrack
        var usedJson = false
        var parsedSceneCount = 0
        var parsedCueCount = 0
        var untouchedEpisode: ComedyEpisode? = null
        var generatedScriptFromJson: String? = null
        var mergedRestoredCustomRigs: List<CharacterRig> = currentState.customRigs

        val trimmedJson = snapshot.productionDirectorJsonText.trim()
        val trimmedScript = snapshot.fullBuildScript.trim()

        if (trimmedJson.isNotBlank()) {
            val parsed = runCatching {
                withContext(Dispatchers.Default) {
                    ProductionPackParser.parseDirectorJson(
                        rawJson = trimmedJson,
                        fileName = snapshot.productionDirectorJsonFileName ?: "director_pack.json",
                        customRigs = currentState.customRigs,
                        voiceoverTrack = track
                    )
                }
            }.getOrNull()
            if (parsed != null && parsed.cueCount > 0) {
                usedJson = true
                parsedSceneCount = parsed.sceneCount
                parsedCueCount = parsed.cueCount
                generatedScriptFromJson = parsed.generatedScriptText
                mergedRestoredCustomRigs = mergeProceduralRigs(currentState.customRigs, parsed.generatedProceduralRigs)
                untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(parsed.episode)
                originalUntouchedEpisode = untouchedEpisode
                originalUntouchedJsonText = trimmedJson
                originalUntouchedJsonFileName = snapshot.productionDirectorJsonFileName
            }
        } else if (trimmedScript.isNotBlank() && track != null) {
            val aligned = runCatching {
                withContext(Dispatchers.Default) {
                    VoiceScriptAlignerEngine.alignVoiceoverWithScript(
                        track = track,
                        rawScript = trimmedScript,
                        customRigs = currentState.customRigs
                    )
                }
            }.getOrNull()
            if (aligned != null) {
                parsedSceneCount = aligned.sceneCount
                parsedCueCount = aligned.lineCount
                untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(aligned.episode)
                originalUntouchedEpisode = untouchedEpisode
            }
        }

        val baseEpisode = untouchedEpisode ?: SampleEpisodeRepository.createEmptyEpisode().let { empty ->
            if (snapshot.episodeTitle.isNotBlank()) {
                empty.copy(
                    title = snapshot.episodeTitle,
                    subtitle = snapshot.episodeSubtitle.ifBlank { empty.subtitle }
                )
            } else empty
        }

        val baseEpisodeWithDbEdits = if (
            baseEpisode.scenes.isNotEmpty() &&
            (snapshot.persistedSceneEdits.isNotEmpty() || snapshot.persistedCueEdits.isNotEmpty())
        ) {
            baseEpisode.copy(
                scenes = baseEpisode.scenes.mapIndexed { sIdx, scene ->
                    val sceneEdit = snapshot.persistedSceneEdits[sIdx]
                    val updatedLines = scene.dialogueLines.map { line ->
                        val cueEdit = snapshot.persistedCueEdits[line.id]
                        if (cueEdit != null) {
                            line.copy(
                                customCast = cueEdit.customCast ?: line.customCast,
                                customProps = cueEdit.customProps ?: line.customProps,
                                cameraOverride = cueEdit.cameraOverride ?: line.cameraOverride
                            )
                        } else {
                            line
                        }
                    }
                    scene.copy(
                        backgroundId = sceneEdit?.backgroundId?.takeIf { it.isNotBlank() } ?: scene.backgroundId,
                        cameraOverride = sceneEdit?.cameraOverride ?: scene.cameraOverride,
                        dialogueLines = updatedLines
                    )
                }
            )
        } else {
            baseEpisode
        }

        val effectiveEpisode = if (snapshot.smartDirectorModeEnabled && baseEpisodeWithDbEdits.scenes.isNotEmpty()) {
            SmartDirectorAssistant.applyLightSmartPolish(baseEpisodeWithDbEdits, currentState.customRigs)
        } else {
            baseEpisodeWithDbEdits
        }
        val segments = if (effectiveEpisode.scenes.isNotEmpty()) {
            VideoExporter.buildTimelineSegments(effectiveEpisode)
        } else emptyList()

        val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
        cameraFxEngine.trigger(
            firstCue,
            0f,
            explicitBwAllowed = segments.firstOrNull()?.line?.explicitBwFreeze == true
        )

        isCustomIntroMusic = snapshot.hasCustomIntroMusic
        val restoredIntro = if (snapshot.hasCustomIntroMusic) {
            snapshot.introConfig.copy(defaultBrandLogoBitmap = brandLogo)
        } else {
            val defaultAudio = runCatching { audioEngine.ensureDefaultIntroThemeFile() }.getOrNull()
            snapshot.introConfig.copy(
                defaultBrandLogoBitmap = brandLogo,
                introMusicFileName = defaultAudio?.first ?: snapshot.introConfig.introMusicFileName,
                introMusicLocalPath = defaultAudio?.second ?: snapshot.introConfig.introMusicLocalPath,
                introMusicDurationMs = defaultAudio?.third ?: snapshot.introConfig.introMusicDurationMs
            )
        }

        val cleanMainTitle = snapshot.youtubeEpisodeMainTitle.ifBlank {
            if (baseEpisode.title.isNotBlank() && !baseEpisode.title.equals("Ready to Direct", true)) {
                cleanEpisodeTitleForDisplay(baseEpisode.title)
            } else ""
        }

        val restoredScript = snapshot.fullBuildScript.ifBlank { generatedScriptFromJson.orEmpty() }
        val activeModeLabel = when {
            usedJson && track != null -> "${snapshot.inputMode.label} ($parsedSceneCount Scenes • $parsedCueCount Cues)"
            usedJson -> "Director JSON Ready ($parsedSceneCount Scenes • $parsedCueCount Cues)"
            track != null && trimmedScript.isNotBlank() -> "Offline Script Sync ($parsedSceneCount Scenes • $parsedCueCount Lines)"
            track != null -> "Voiceover Loaded (${track.fileName})"
            else -> currentState.voiceSpeakerMapping.syncModeLabel
        }

        _uiState.update { s ->
            val ytMeta = s.youtubeTemplate.applyToMetadata(
                effectiveEpisode.youtubeMetadata.copy(
                    thumbnailHookText = snapshot.thumbnailHookText.ifBlank { effectiveEpisode.youtubeMetadata.thumbnailHookText },
                    thumbnailSubtext = snapshot.thumbnailSubtext.ifBlank { effectiveEpisode.youtubeMetadata.thumbnailSubtext }
                ),
                cleanMainTitle
            )
            s.copy(
                inputMode = snapshot.inputMode,
                voiceoverTrack = track,
                isUsingUploadedAudio = track != null,
                productionDirectorJsonText = snapshot.productionDirectorJsonText,
                productionDirectorJsonFileName = snapshot.productionDirectorJsonFileName,
                productionPackActive = usedJson && parsedCueCount > 0,
                productionPackSceneCount = parsedSceneCount,
                productionPackCueCount = parsedCueCount,
                fullBuildScript = restoredScript,
                customRigs = mergedRestoredCustomRigs,
                episode = effectiveEpisode.copy(youtubeMetadata = ytMeta),
                timelineSegments = segments,
                introConfig = restoredIntro,
                youtubeEpisodeMainTitle = cleanMainTitle,
                thumbnailTitle = snapshot.thumbnailTitle,
                selectedRenderQuality = snapshot.selectedRenderQuality,
                stageRenderMode = snapshot.stageRenderMode,
                stageAspectPreset = snapshot.stageAspectPreset,
                syncOffsetMs = snapshot.syncOffsetMs,
                showSubtitles = snapshot.showSubtitles,
                sfxEnabled = snapshot.sfxEnabled,
                smartDirectorModeEnabled = snapshot.smartDirectorModeEnabled,
                ttsEnabled = false,
                playheadMs = 0L,
                activeSceneIndex = 0,
                activeLineIndex = 0,
                activeCameraCue = firstCue,
                fxTriggerTick = s.fxTriggerTick + 1,
                voiceSpeakerMapping = s.voiceSpeakerMapping.copy(
                    syncModeLabel = activeModeLabel,
                    hybridScriptActive = segments.isNotEmpty()
                ),
                aiState = if (segments.isNotEmpty()) {
                    AiDirectorState.Success("Project Restored: ${cleanMainTitle.ifBlank { effectiveEpisode.title }} (${effectiveEpisode.scenes.size} Scenes • ${segments.size} Cues)")
                } else s.aiState,
                driveThumbnailBitmap = snapshot.driveThumbnailBitmap,
                driveThumbnailFileName = snapshot.driveThumbnailFileName,
                driveSyncStatusChipText = snapshot.driveSyncStatusChipText,
                thumbnailBitmap = snapshot.driveThumbnailBitmap ?: s.thumbnailBitmap,
                isProjectRestored = true,
                restoredProjectTimestampMs = snapshot.savedAtEpochMs,
                toastMessage = "Project Restored"
            )
        }
        if (snapshot.driveThumbnailBitmap == null) {
            regenerateThumbnail()
        }
        refreshOutroMusicClipAsync()
    }

    private fun scheduleAutoSave(immediate: Boolean = false) {
        if (isRestoringProject) return
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            if (!immediate) {
                delay(400L)
            }
            projectDb.saveActiveProject(_uiState.value, isCustomIntroMusic)
        }
    }

    fun clearProjectForNewEpisode() {
        pausePlayback()
        cancelExportVideo()
        autoSaveJob?.cancel()
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()
        audioEngine.stopIntroMusic()
        isCustomIntroMusic = false
        originalUntouchedEpisode = null
        originalUntouchedJsonText = null
        originalUntouchedJsonFileName = null

        val emptyEp = SampleEpisodeRepository.createEmptyEpisode()
        cameraFxEngine.trigger(CameraCue.WIDE, 0f)

        _uiState.update { s ->
            val defaultIntro = IntroConfig(
                defaultBrandLogoBitmap = s.introConfig.defaultBrandLogoBitmap
            )
            s.copy(
                episode = emptyEp.copy(
                    youtubeMetadata = s.youtubeTemplate.applyToMetadata(emptyEp.youtubeMetadata, "")
                ),
                timelineSegments = emptyList(),
                isPlaying = false,
                playheadMs = 0L,
                isPreviewingIntroOnEmptyStage = false,
                isPreviewingOutroOnEmptyStage = false,
                activeSceneIndex = 0,
                activeLineIndex = 0,
                isSpeakingNow = false,
                activeMouthShape = MouthShape.REST,
                activeCameraCue = CameraCue.WIDE,
                fxTriggerTick = s.fxTriggerTick + 1,
                ttsEnabled = false,
                introConfig = defaultIntro,
                productionDirectorJsonText = "",
                productionDirectorJsonFileName = null,
                productionPackActive = false,
                productionPackSceneCount = 0,
                productionPackCueCount = 0,
                isUsingUploadedAudio = false,
                isUsingTimelineJson = false,
                timelineJsonFileName = null,
                timelineJsonRaw = null,
                timelineJsonSceneCount = 0,
                timelineJsonLineCount = 0,
                fullBuildScript = "",
                detectedBuildPauseCount = 0,
                lastBuildSnappedCount = 0,
                syncOffsetMs = 0L,
                voiceoverTrack = null,
                voiceSpeakerMapping = VoiceSpeakerMapping(),
                hasOriginalSnapshotToReset = false,
                auditSuggestions = emptyList(),
                hasRunAuditCheck = false,
                exportState = ExportUiState(),
                youtubeEpisodeMainTitle = "",
                thumbnailTitle = "",
                pickedUploadVideoFile = null,
                pickedUploadVideoName = null,
                lastCloudinarySecureUrl = null,
                lastUploadedYouTubeUrl = null,
                uploadPipelineStep = 0,
                directYouTubeUploadProgress = 0f,
                directYouTubeUploadStatus = null,
                allInOnePublishQueue = AllInOnePublishQueueState(),
                driveSyncProgressText = null,
                driveSyncStatusChipText = null,
                driveSyncError = null,
                driveSyncNeedsClientIdPrompt = false,
                driveSyncedFilesSummary = null,
                driveThumbnailBitmap = null,
                driveThumbnailFileName = null,
                aiState = AiDirectorState.Idle,
                isProjectRestored = false,
                restoredProjectTimestampMs = null,
                toastMessage = "Cleared project — ready for a new episode!"
            )
        }
        regenerateThumbnail()

        viewModelScope.launch(Dispatchers.IO) {
            projectDb.clearActiveProject()
            runCatching {
                val (name, path, durMs) = audioEngine.ensureDefaultIntroThemeFile()
                _uiState.update { s ->
                    if (!isCustomIntroMusic && s.introConfig.introMusicLocalPath == null) {
                        s.copy(
                            introConfig = s.introConfig.copy(
                                introMusicFileName = name,
                                introMusicLocalPath = path,
                                introMusicDurationMs = durMs
                            )
                        )
                    } else s
                }
            }
            refreshOutroMusicClipAsync()
        }
    }

    private fun loadOfficialDeshiKathaLogoBitmap(app: Application): Bitmap? {
        return runCatching {
            val src = BitmapFactory.decodeResource(app.resources, com.example.R.drawable.img_deshi_katha_logo_1796756530176)
                ?: return null
            val outSize = 512
            val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            val clipPath = android.graphics.Path().apply {
                addCircle(outSize * 0.5f, outSize * 0.5f, outSize * 0.5f, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            // Inset 5.2% on each side so the golden circular medallion fills 100% of the circle with zero navy corners
            val insetX = (src.width * 0.052f).toInt()
            val insetY = (src.height * 0.052f).toInt()
            val srcRect = android.graphics.Rect(insetX, insetY, src.width - insetX, src.height - insetY)
            val dstRect = android.graphics.Rect(0, 0, outSize, outSize)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, srcRect, dstRect, paint)
            canvas.restore()
            if (src != out) src.recycle()
            out
        }.getOrNull()
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun setInputMode(mode: InputMode) {
        _uiState.update { it.copy(inputMode = mode) }
        scheduleAutoSave(immediate = true)
    }

    fun updateStoryPrompt(text: String) {
        _uiState.update { it.copy(storyPrompt = text) }
    }

    fun setTargetDurationMinutes(minutes: Int) {
        _uiState.update { it.copy(targetDurationMinutes = minutes) }
    }

    fun toggleDirectorJson() {
        _uiState.update { it.copy(showDirectorJson = !it.showDirectorJson) }
    }

    fun toggleSfx() {
        _uiState.update { it.copy(sfxEnabled = !it.sfxEnabled) }
        scheduleAutoSave()
    }

    fun toggleSubtitles() {
        _uiState.update { it.copy(showSubtitles = !it.showSubtitles) }
        scheduleAutoSave()
    }

    // --- Opening Disclaimer, Channel Watermark & Intro Theme Music Controls ---

    fun toggleIncludeOpeningDisclaimer() {
        pausePlayback()
        _uiState.update { s ->
            val next = !s.introConfig.includeOpeningDisclaimer
            val updatedIntro = s.introConfig.copy(includeOpeningDisclaimer = next)
            s.copy(
                introConfig = updatedIntro,
                playheadMs = if (next) 1_500L else 0L,
                isPreviewingIntroOnEmptyStage = next || updatedIntro.includeTitleCard,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    fun toggleIncludeTitleCard() {
        pausePlayback()
        _uiState.update { s ->
            val next = !s.introConfig.includeTitleCard
            val prefilledTitle = s.introConfig.titleCardMainTitle.ifBlank {
                cleanEpisodeTitleForDisplay(s.episode.title)
            }
            val updatedIntro = s.introConfig.copy(
                includeTitleCard = next,
                titleCardMainTitle = prefilledTitle
            )
            // Jump playhead cleanly onto the Title Card frame when toggled ON so live Canvas updates immediately
            val previewPlayhead = if (next) {
                updatedIntro.disclaimerDurationMs + (updatedIntro.titleCardDurationMs / 2L)
            } else {
                0L
            }
            s.copy(
                introConfig = updatedIntro,
                playheadMs = previewPlayhead,
                isPreviewingIntroOnEmptyStage = next,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    private fun updateTitleCardFieldWithLivePreview(transform: (IntroConfig) -> IntroConfig) {
        _uiState.update { s ->
            val updatedIntro = transform(s.introConfig)
            val nextPlayhead = if (!s.isPlaying && updatedIntro.includeTitleCard) {
                updatedIntro.disclaimerDurationMs + (updatedIntro.titleCardDurationMs / 2L)
            } else {
                s.playheadMs
            }
            s.copy(
                introConfig = updatedIntro,
                playheadMs = nextPlayhead,
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    fun updateTitleCardPresentsLine(text: String) {
        updateTitleCardFieldWithLivePreview { it.copy(titleCardPresentsLine = text) }
    }

    fun updateTitleCardMainTitle(text: String) {
        val cleaned = if (text.contains("Exact Sync", ignoreCase = true) ||
            text.contains("Production Pack", ignoreCase = true)
        ) {
            cleanEpisodeTitleForDisplay(text)
        } else {
            text
        }
        updateTitleCardFieldWithLivePreview { it.copy(titleCardMainTitle = cleaned) }
    }

    fun updateTitleCardSubtitle(text: String) {
        updateTitleCardFieldWithLivePreview { it.copy(titleCardSubtitle = text) }
    }

    fun updateTitleCardDurationSec(seconds: Float) {
        val clamped = seconds.coerceIn(2f, 6f)
        updateTitleCardFieldWithLivePreview { it.copy(titleCardDurationSec = clamped) }
    }

    fun selectTitleCardAccentTheme(theme: TitleCardAccentTheme) {
        updateTitleCardFieldWithLivePreview { it.copy(titleCardAccentTheme = theme) }
    }

    fun previewTitleCardNow() {
        pausePlayback()
        _uiState.update { s ->
            val prefilledTitle = s.introConfig.titleCardMainTitle.ifBlank {
                cleanEpisodeTitleForDisplay(s.episode.title)
            }
            val updatedIntro = s.introConfig.copy(
                includeTitleCard = true,
                titleCardMainTitle = prefilledTitle
            )
            s.copy(
                introConfig = updatedIntro,
                playheadMs = updatedIntro.disclaimerDurationMs + (updatedIntro.titleCardDurationMs / 2L),
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
    }

    fun updateDisclaimerText(text: String) {
        _uiState.update { s ->
            val nextPlayhead = if (!s.isPlaying && s.introConfig.includeOpeningDisclaimer) 1_500L else s.playheadMs
            s.copy(
                introConfig = s.introConfig.copy(disclaimerText = text),
                playheadMs = nextPlayhead,
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    fun resetDefaultDisclaimerText() {
        _uiState.update { s ->
            val nextPlayhead = if (!s.isPlaying && s.introConfig.includeOpeningDisclaimer) 1_500L else s.playheadMs
            s.copy(
                introConfig = s.introConfig.copy(disclaimerText = DEFAULT_DISCLAIMER_TEXT),
                playheadMs = nextPlayhead,
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1,
                toastMessage = "Restored standard 13+ Opening Disclaimer text"
            )
        }
        scheduleAutoSave()
    }

    fun toggleChannelWatermark() {
        _uiState.update { s ->
            val nextPlayhead = if (s.episode.scenes.isEmpty() && !s.isPlaying && s.introConfig.totalIntroOffsetMs > 0L) {
                if (s.introConfig.includeTitleCard) s.introConfig.disclaimerDurationMs + (s.introConfig.titleCardDurationMs / 2L) else 1_500L
            } else s.playheadMs
            s.copy(
                introConfig = s.introConfig.copy(showChannelWatermark = !s.introConfig.showChannelWatermark),
                playheadMs = nextPlayhead,
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    fun updateChannelWatermarkText(text: String) {
        _uiState.update { s ->
            val nextPlayhead = if (s.episode.scenes.isEmpty() && !s.isPlaying && s.introConfig.totalIntroOffsetMs > 0L) {
                if (s.introConfig.includeTitleCard) s.introConfig.disclaimerDurationMs + (s.introConfig.titleCardDurationMs / 2L) else 1_500L
            } else s.playheadMs
            s.copy(
                introConfig = s.introConfig.copy(channelWatermarkText = text),
                playheadMs = nextPlayhead,
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    fun importChannelLogoPng(uri: Uri, fileName: String) {
        viewModelScope.launch {
            try {
                val decoded = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val rawBytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read selected image file")
                    val rawBmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                        ?: error("Unsupported image format — please pick a valid PNG/image")
                    val maxDim = 512
                    if (rawBmp.width > maxDim || rawBmp.height > maxDim) {
                        val scale = minOf(maxDim.toFloat() / rawBmp.width, maxDim.toFloat() / rawBmp.height)
                        val scaled = Bitmap.createScaledBitmap(
                            rawBmp,
                            (rawBmp.width * scale).toInt().coerceAtLeast(1),
                            (rawBmp.height * scale).toInt().coerceAtLeast(1),
                            true
                        )
                        if (scaled != rawBmp) rawBmp.recycle()
                        scaled
                    } else {
                        rawBmp
                    }
                }
                _uiState.update { s ->
                    val nextPlayhead = if (s.episode.scenes.isEmpty() && !s.isPlaying && s.introConfig.totalIntroOffsetMs > 0L) {
                        if (s.introConfig.includeTitleCard) s.introConfig.disclaimerDurationMs + (s.introConfig.titleCardDurationMs / 2L) else 1_500L
                    } else s.playheadMs
                    s.copy(
                        introConfig = s.introConfig.copy(
                            showChannelWatermark = true,
                            channelLogoBitmap = decoded,
                            channelLogoFileName = fileName
                        ),
                        playheadMs = nextPlayhead,
                        isPreviewingIntroOnEmptyStage = true,
                        fxTriggerTick = s.fxTriggerTick + 1,
                        toastMessage = "Channel Logo PNG loaded: $fileName"
                    )
                }
                scheduleAutoSave(immediate = true)
            } catch (e: Exception) {
                Log.e(TAG, "Channel logo PNG import failed", e)
                _uiState.update {
                    it.copy(toastMessage = "Could not load channel logo: ${e.localizedMessage}")
                }
            }
        }
    }

    fun clearChannelLogoPng() {
        _uiState.update { s ->
            s.copy(
                introConfig = s.introConfig.copy(
                    channelLogoBitmap = null,
                    channelLogoFileName = null
                ),
                isPreviewingIntroOnEmptyStage = true,
                fxTriggerTick = s.fxTriggerTick + 1,
                toastMessage = "Restored official Deshi Katha circular logo"
            )
        }
        scheduleAutoSave(immediate = true)
    }

    fun importIntroMusic(uri: Uri, fileName: String) {
        viewModelScope.launch {
            try {
                val (localPath, durMs) = withContext(Dispatchers.IO) {
                    audioEngine.importIntroMusicFile(uri, fileName)
                }
                isCustomIntroMusic = true
                _uiState.update { s ->
                    s.copy(
                        introConfig = s.introConfig.copy(
                            introMusicFileName = fileName,
                            introMusicLocalPath = localPath,
                            introMusicDurationMs = durMs
                        ),
                        toastMessage = "Intro Theme Music loaded: $fileName (auto-fades into Scene 1)"
                    )
                }
                scheduleAutoSave(immediate = true)
                refreshOutroMusicClipAsync()
            } catch (e: Exception) {
                Log.e(TAG, "Intro music import failed", e)
                _uiState.update { it.copy(toastMessage = "Could not load intro music: ${e.localizedMessage}") }
            }
        }
    }

    fun clearIntroMusic() {
        audioEngine.stopIntroMusic()
        isCustomIntroMusic = false
        _uiState.update { s ->
            s.copy(
                introConfig = s.introConfig.copy(
                    introMusicFileName = null,
                    introMusicLocalPath = null,
                    introMusicDurationMs = 0L
                ),
                toastMessage = "Intro Theme Music cleared"
            )
        }
        scheduleAutoSave(immediate = true)
        refreshOutroMusicClipAsync()
    }

    fun previewIntroFromStart() {
        pausePlayback()
        _uiState.update {
            it.copy(
                playheadMs = 0L,
                isPreviewingIntroOnEmptyStage = true,
                isPreviewingOutroOnEmptyStage = false,
                activeSceneIndex = 0,
                activeLineIndex = 0
            )
        }
        startPlayback()
    }

    fun toggleIncludeBrandedOutro() {
        pausePlayback()
        _uiState.update { s ->
            val next = !s.introConfig.includeBrandedOutro
            val updatedIntro = s.introConfig.copy(includeBrandedOutro = next)
            val nextOutroStart = updatedIntro.totalIntroOffsetMs + resolveEpisodeDurationMs(s)
            val nextPlayhead = if (next) nextOutroStart else 0L
            s.copy(
                introConfig = updatedIntro,
                playheadMs = nextPlayhead,
                isPreviewingOutroOnEmptyStage = next && s.episode.scenes.isEmpty(),
                isPreviewingIntroOnEmptyStage = false,
                fxTriggerTick = s.fxTriggerTick + 1
            )
        }
        scheduleAutoSave()
    }

    fun previewBrandedOutro() {
        pausePlayback()
        val cur = _uiState.value
        val updatedIntro = if (!cur.introConfig.includeBrandedOutro) {
            cur.introConfig.copy(includeBrandedOutro = true)
        } else cur.introConfig
        val episodeMs = resolveEpisodeDurationMs(cur)
        val targetOutroStart = updatedIntro.totalIntroOffsetMs + episodeMs
        _uiState.update {
            it.copy(
                introConfig = updatedIntro,
                playheadMs = targetOutroStart,
                isPreviewingOutroOnEmptyStage = cur.episode.scenes.isEmpty(),
                isPreviewingIntroOnEmptyStage = false,
                fxTriggerTick = it.fxTriggerTick + 1
            )
        }
        startPlayback()
    }

    fun togglePlayPause() {
        if (_uiState.value.isPlaying) {
            pausePlayback()
        } else {
            if (_uiState.value.isSceneEditMode) {
                toggleSceneEditMode(false)
            }
            startPlayback()
        }
    }

    /**
     * Master-Clock Animation Loop:
     *  - Timeline starts at 00:00 with Opening Disclaimer (00:00–00:05) & optional Episode Title Card.
     *  - Intro Theme Music starts at 00:00 and smoothly linearly fades out over 1.5s as Scene 1 begins.
     *  - Once playheadMs >= introOffsetMs:
     *      * Uploaded audio/MP4 mode: `introOffsetMs + MediaPlayer.currentPosition` is the SINGLE master clock (zero drift).
     *      * Director JSON / Script mode: monotonic `SystemClock.elapsedRealtime()` is the master clock (no demo TTS).
     */
    private fun startPlayback() {
        val state = _uiState.value
        if (state.isExtractingAudio) return
        val hasPlayableIntro = state.introConfig.totalIntroOffsetMs > 0L
        val hasPlayableOutro = state.introConfig.includeBrandedOutro && state.isPreviewingOutroOnEmptyStage
        if (state.episode.scenes.isEmpty() && !hasPlayableIntro && !hasPlayableOutro) {
            _uiState.update { it.copy(toastMessage = "Upload MP4/MP3 + Director JSON to begin") }
            return
        }

        val maxMs = resolveTotalDurationMs(state)
        val previewShort = state.previewingShortClip
        val intro = state.introConfig
        val introOffsetMs = intro.totalIntroOffsetMs
        val startMs = if (previewShort != null) {
            val clipStartGlobal = (introOffsetMs + previewShort.startMs).coerceIn(0L, maxMs)
            val clipEndGlobal = (introOffsetMs + previewShort.endMs).coerceIn(clipStartGlobal + 500L, maxMs)
            if (state.playheadMs in clipStartGlobal until (clipEndGlobal - 120L)) {
                state.playheadMs
            } else {
                clipStartGlobal
            }
        } else {
            if (state.playheadMs >= maxMs - 100L) 0L else state.playheadMs
        }
        val episodeDurMs = resolveEpisodeDurationMs(state)
        val outroStartMs = introOffsetMs + episodeDurMs
        val hasOutroSegment = intro.includeBrandedOutro && (episodeDurMs > 0L || state.isPreviewingOutroOnEmptyStage)

        lastTriggeredSpeechLineId = null
        lastTriggeredSegmentLineId = null
        lastActiveSceneIdForCleanup = null
        lastAutoSfxPlayedEpisodeMs = -18_000L
        voiceoverStartedInPlayback = false
        outroStartedInPlayback = false

        val useVoiceoverMasterClock = state.hasActiveVoiceover
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()
        audioEngine.stopIntroMusic()
        audioEngine.stopOutroMusic()
        _uiState.update { it.copy(isPlaying = true, playheadMs = startMs) }

        // Start Intro Theme Music strictly within [0, musicEndMs) while Disclaimer / Title Card plays
        if (intro.hasIntroMusic && intro.musicEndMs > 0L && startMs < intro.musicEndMs) {
            val initGain = intro.introMusicGainAtMs(startMs)
            if (initGain > 0.001f) {
                audioEngine.playIntroMusic(
                    localFilePath = intro.introMusicLocalPath!!,
                    seekMs = startMs.toInt(),
                    initialVolume = initGain
                )
            }
        }

        // Start Uploaded Voiceover when seeking inside main episode [introOffsetMs, outroStartMs)
        if (useVoiceoverMasterClock && startMs >= introOffsetMs && (!hasOutroSegment || startMs < outroStartMs)) {
            val track = state.voiceoverTrack!!
            voiceoverStartedInPlayback = true
            audioEngine.playVoiceover(
                uri = Uri.parse(track.uriString),
                localFilePath = track.localAudioFilePath,
                seekMs = (startMs - introOffsetMs).toInt()
            )
        }

        // Start Outro Music immediately if playback starts inside the Branded Outro
        if (hasOutroSegment && startMs >= outroStartMs) {
            outroStartedInPlayback = true
            val outroPath = intro.outroMusicLocalPath ?: intro.introMusicLocalPath
            if (!outroPath.isNullOrBlank()) {
                audioEngine.playOutroMusic(
                    localFilePath = outroPath,
                    seekMs = (startMs - outroStartMs).toInt().coerceAtLeast(0),
                    initialVolume = 0.9f
                )
            }
        }

        playbackWallStartMs = SystemClock.elapsedRealtime()
        playbackBaseOffsetMs = startMs

        // Trigger initial frame state immediately at startMs
        updatePlayheadInternal(startMs, triggerAudio = true)

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            while (isActive && _uiState.value.isPlaying) {
                // VSync-locked frame callback (Android equivalent of requestAnimationFrame — zero independent timers!)
                awaitNextVsyncFrame()
                val current = _uiState.value
                val totalMs = resolveTotalDurationMs(current)
                val curIntro = current.introConfig
                val curIntroOffset = curIntro.totalIntroOffsetMs
                val curEpisodeMs = resolveEpisodeDurationMs(current)
                val curOutroStartMs = curIntroOffset + curEpisodeMs
                val curHasOutro = curIntro.includeBrandedOutro && (curEpisodeMs > 0L || current.isPreviewingOutroOnEmptyStage)

                val useVoClockNow = useVoiceoverMasterClock || current.hasActiveVoiceover
                val masterPosMs: Long = if (useVoClockNow && voiceoverStartedInPlayback) {
                    if (audioEngine.isVoiceoverCompleted()) {
                        voiceoverStartedInPlayback = false
                        audioEngine.stopVoiceover()
                        if (curHasOutro) {
                            playbackBaseOffsetMs = curOutroStartMs
                            playbackWallStartMs = SystemClock.elapsedRealtime()
                            curOutroStartMs
                        } else {
                            totalMs
                        }
                    } else {
                        val voPos = audioEngine.getVoiceoverPositionMs()
                        if (voPos != null) curIntroOffset + voPos
                        else playbackBaseOffsetMs + (SystemClock.elapsedRealtime() - playbackWallStartMs)
                    }
                } else {
                    val wallPos = playbackBaseOffsetMs + (SystemClock.elapsedRealtime() - playbackWallStartMs)
                    if (wallPos >= curIntroOffset) {
                        // Strictly stop Intro Music the exact instant intro ends so it NEVER bleeds into Scene 1!
                        if (audioEngine.isIntroMusicPlaying()) {
                            audioEngine.stopIntroMusic()
                        }
                        if (useVoClockNow && !voiceoverStartedInPlayback && (!curHasOutro || wallPos < curOutroStartMs)) {
                            val track = current.voiceoverTrack
                            if (track != null) {
                                voiceoverStartedInPlayback = true
                                playbackBaseOffsetMs = curIntroOffset
                                playbackWallStartMs = SystemClock.elapsedRealtime()
                                audioEngine.playVoiceover(
                                    uri = Uri.parse(track.uriString),
                                    localFilePath = track.localAudioFilePath,
                                    seekMs = 0
                                )
                            }
                        }
                    }
                    wallPos
                }

                // Real-time linear 1.2s fade-out ending strictly at introEndMs (zero bleed into Scene 1!)
                if (curIntro.hasIntroMusic) {
                    val musicGain = curIntro.introMusicGainAtMs(masterPosMs)
                    if (masterPosMs >= curIntro.musicEndMs || musicGain <= 0.001f) {
                        if (audioEngine.isIntroMusicPlaying()) {
                            audioEngine.stopIntroMusic()
                        }
                    } else if (audioEngine.isIntroMusicPlaying()) {
                        audioEngine.setIntroMusicVolume(musicGain)
                    }
                }

                // Trigger Outro 5.0s starting music automatically as soon as Outro begins
                if (curHasOutro && masterPosMs >= curOutroStartMs && !outroStartedInPlayback) {
                    outroStartedInPlayback = true
                    if (voiceoverStartedInPlayback) {
                        voiceoverStartedInPlayback = false
                        audioEngine.stopVoiceover()
                    }
                    if (audioEngine.isIntroMusicPlaying()) {
                        audioEngine.stopIntroMusic()
                    }
                    val outroPath = curIntro.outroMusicLocalPath ?: curIntro.introMusicLocalPath
                    if (!outroPath.isNullOrBlank()) {
                        audioEngine.playOutroMusic(
                            localFilePath = outroPath,
                            seekMs = (masterPosMs - curOutroStartMs).toInt().coerceAtLeast(0),
                            initialVolume = 0.9f
                        )
                    }
                }

                // When watching a 9:16 Auto-Short Preview modal, cleanly loop inside [clipStartGlobal, clipEndGlobal]
                val activePreviewShort = current.previewingShortClip
                if (activePreviewShort != null) {
                    val clipStartGlobal = (curIntroOffset + activePreviewShort.startMs).coerceIn(0L, totalMs)
                    val clipEndGlobal = (curIntroOffset + activePreviewShort.endMs).coerceIn(clipStartGlobal + 500L, totalMs)
                    if (masterPosMs >= clipEndGlobal) {
                        playbackBaseOffsetMs = clipStartGlobal
                        playbackWallStartMs = SystemClock.elapsedRealtime()
                        lastTriggeredSegmentLineId = null
                        if (useVoiceoverMasterClock) {
                            val track = current.voiceoverTrack
                            if (track != null) {
                                voiceoverStartedInPlayback = true
                                audioEngine.playVoiceover(
                                    uri = Uri.parse(track.uriString),
                                    localFilePath = track.localAudioFilePath,
                                    seekMs = activePreviewShort.startMs.toInt().coerceAtLeast(0)
                                )
                            }
                        }
                        updatePlayheadInternal(clipStartGlobal, triggerAudio = true)
                        continue
                    }
                }

                val completedWithoutOutro = !curHasOutro && useVoiceoverMasterClock && voiceoverStartedInPlayback && audioEngine.isVoiceoverCompleted()
                if (masterPosMs >= totalMs || completedWithoutOutro) {
                    pausePlayback()
                    cameraFxEngine.trigger(current.timelineSegments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE, 0f)
                    _uiState.update {
                        it.copy(
                            playheadMs = 0L,
                            activeSceneIndex = 0,
                            activeLineIndex = 0,
                            isSpeakingNow = false,
                            activeMouthShape = MouthShape.REST,
                            isPreviewingOutroOnEmptyStage = false
                        )
                    }
                    break
                }

                updatePlayheadInternal(masterPosMs, triggerAudio = true)
            }
        }
    }

    private fun resolveEpisodeDurationMs(state: StudioUiState): Long {
        if (state.episode.scenes.isEmpty() && !state.hasActiveVoiceover) return 0L
        val segEnd = state.timelineSegments.lastOrNull()?.endMs ?: state.episode.totalDurationMs
        val audioEnd = if (state.hasActiveVoiceover) {
            state.voiceoverTrack?.durationMs ?: 0L
        } else 0L
        return maxOf(segEnd, audioEnd).coerceAtLeast(2000L)
    }

    private fun resolveTotalDurationMs(state: StudioUiState): Long {
        val epMs = resolveEpisodeDurationMs(state)
        val introMs = state.introConfig.totalIntroOffsetMs
        val outroMs = if (state.introConfig.includeBrandedOutro && (epMs > 0L || state.isPreviewingOutroOnEmptyStage)) {
            state.introConfig.outroDurationMs
        } else 0L
        return (introMs + epMs + outroMs).coerceAtLeast(1000L)
    }

    fun pausePlayback() {
        playbackJob?.cancel()
        playbackJob = null
        voiceoverStartedInPlayback = false
        outroStartedInPlayback = false
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()
        audioEngine.stopIntroMusic()
        audioEngine.stopOutroMusic()
        _uiState.update {
            it.copy(
                isPlaying = false,
                isSpeakingNow = false,
                activeMouthShape = MouthShape.REST
            )
        }
    }

    fun seekToMs(targetMs: Long) {
        val state = _uiState.value
        val hasPlayableOutro = state.introConfig.includeBrandedOutro && state.isPreviewingOutroOnEmptyStage
        if (state.episode.scenes.isEmpty() && state.introConfig.totalIntroOffsetMs <= 0L && !hasPlayableOutro) return
        val maxMs = resolveTotalDurationMs(state)
        val clamped = targetMs.coerceIn(0L, maxMs)
        val intro = state.introConfig
        val introOffsetMs = intro.totalIntroOffsetMs
        val episodeMs = resolveEpisodeDurationMs(state)
        val outroStartMs = introOffsetMs + episodeMs
        val hasOutroSegment = intro.includeBrandedOutro && (episodeMs > 0L || state.isPreviewingOutroOnEmptyStage)

        if (state.episode.scenes.isEmpty() && clamped < introOffsetMs) {
            _uiState.update { it.copy(isPreviewingIntroOnEmptyStage = true, isPreviewingOutroOnEmptyStage = false) }
        }
        lastTriggeredSpeechLineId = null
        lastTriggeredSegmentLineId = null
        lastAutoSfxPlayedEpisodeMs = -18_000L
        playbackWallStartMs = SystemClock.elapsedRealtime()
        playbackBaseOffsetMs = clamped

        val useVoiceover = state.hasActiveVoiceover
        if (state.isPlaying) {
            // Sync Intro Theme Music strictly within [0, musicEndMs)
            if (intro.hasIntroMusic && intro.musicEndMs > 0L && clamped < intro.musicEndMs) {
                audioEngine.playIntroMusic(
                    localFilePath = intro.introMusicLocalPath!!,
                    seekMs = clamped.toInt(),
                    initialVolume = intro.introMusicGainAtMs(clamped)
                )
            } else {
                audioEngine.stopIntroMusic()
            }

            // Sync Uploaded Voiceover within [introOffsetMs, outroStartMs)
            if (useVoiceover) {
                if (clamped >= introOffsetMs && (!hasOutroSegment || clamped < outroStartMs)) {
                    val voTarget = (clamped - introOffsetMs).toInt()
                    if (voiceoverStartedInPlayback) {
                        audioEngine.seekVoiceover(voTarget)
                    } else {
                        val track = state.voiceoverTrack!!
                        voiceoverStartedInPlayback = true
                        audioEngine.playVoiceover(
                            uri = Uri.parse(track.uriString),
                            localFilePath = track.localAudioFilePath,
                            seekMs = voTarget
                        )
                    }
                } else {
                    voiceoverStartedInPlayback = false
                    audioEngine.stopVoiceover()
                }
            }

            // Sync Outro Music within [outroStartMs, maxMs]
            if (hasOutroSegment && clamped >= outroStartMs) {
                outroStartedInPlayback = true
                val outroPath = intro.outroMusicLocalPath ?: intro.introMusicLocalPath
                if (!outroPath.isNullOrBlank()) {
                    audioEngine.playOutroMusic(
                        localFilePath = outroPath,
                        seekMs = (clamped - outroStartMs).toInt().coerceAtLeast(0),
                        initialVolume = 0.9f
                    )
                }
            } else {
                outroStartedInPlayback = false
                audioEngine.stopOutroMusic()
            }
        }
        updatePlayheadInternal(clamped, triggerAudio = state.isPlaying)
    }

    fun selectScene(sceneIndex: Int) {
        val state = _uiState.value
        val seg = state.timelineSegments.firstOrNull { it.sceneIndex == sceneIndex }
        if (seg != null) {
            seekToMs(state.introConfig.totalIntroOffsetMs + seg.startMs)
        } else {
            _uiState.update {
                if (it.episode.scenes.isEmpty()) it
                else it.copy(activeSceneIndex = sceneIndex.coerceIn(0, it.episode.scenes.lastIndex), activeLineIndex = 0)
            }
        }
    }

    private fun updatePlayheadInternal(posMs: Long, triggerAudio: Boolean) {
        val current = _uiState.value
        val introOffsetMs = current.introConfig.totalIntroOffsetMs

        // During Opening Disclaimer (00:00–00:05) or Optional Episode Title Card (00:05–00:08)
        if (posMs < introOffsetMs) {
            _uiState.update {
                it.copy(
                    playheadMs = posMs,
                    activeSceneIndex = 0,
                    activeLineIndex = 0,
                    isSpeakingNow = false,
                    activeMouthShape = MouthShape.REST
                )
            }
            return
        }

        val episodeMs = resolveEpisodeDurationMs(current)
        val outroStartMs = introOffsetMs + episodeMs
        if (current.introConfig.includeBrandedOutro &&
            (episodeMs > 0L || current.isPreviewingOutroOnEmptyStage) &&
            posMs >= outroStartMs
        ) {
            _uiState.update {
                it.copy(
                    playheadMs = posMs,
                    isSpeakingNow = false,
                    activeMouthShape = MouthShape.REST
                )
            }
            return
        }

        val episodePosMs = (posMs - introOffsetMs).coerceAtLeast(0L)
        val syncedEpisodePosMs = (episodePosMs + current.syncOffsetMs).coerceAtLeast(0L)

        // Zero-Drift O(log N) Master Clock resolution strictly matching t >= start_sec && t < end_sec
        val resolvedCue = MasterClockSyncEngine.resolveCueAtTimeMs(
            segments = current.timelineSegments,
            timeMs = syncedEpisodePosMs
        )
        val seg = resolvedCue.segment ?: return

        val syncedEpisodePosSec = resolvedCue.timeSec.toFloat()
        val useVoiceover = current.hasActiveVoiceover
        val speaking = if (useVoiceover) resolvedCue.exactMatch else resolvedCue.isInsideSpeechWindow
        val progressInLine = resolvedCue.speechProgress01

        // Auto-dispose unused off-scene character pose states & 3D buffers whenever scene_id switches
        if (lastActiveSceneIdForCleanup != seg.scene.sceneId) {
            lastActiveSceneIdForCleanup = seg.scene.sceneId
            val activeCastIds = buildSet {
                seg.scene.charactersPresent.forEach { add(it.characterId) }
                seg.scene.backgroundCharacters.forEach { add(it) }
                add(seg.line.speakerId)
                seg.line.cueLeftCharacterId?.let { add(it) }
                seg.line.cueRightCharacterId?.let { add(it) }
                seg.line.customCast?.forEach { add(it.name) }
            }
            StageCompositor.onSceneSwitched(
                newSceneId = seg.scene.sceneId,
                activeCharacterIds = activeCastIds
            )
        }

        val voiceAmp = if (useVoiceover) {
            val env = current.voiceoverTrack!!.amplitudeEnvelope
            if (env.isNotEmpty()) {
                val epTotalMs = resolveEpisodeDurationMs(current).coerceAtLeast(1L)
                val idx = ((episodePosMs.toFloat() / epTotalMs) * env.size).toInt().coerceIn(0, env.lastIndex)
                env[idx]
            } else null
        } else null

        val mouth = AudioAndLipSyncEngine.computeMouthShape(
            text = seg.line.text,
            progressInLine = progressInLine,
            isSpeaking = speaking,
            playheadMs = episodePosMs,
            lipSyncAnalysis = if (useVoiceover) current.voiceoverTrack?.lipSyncAnalysis else null,
            voiceoverAmplitude = voiceAmp
        )

        // Strictly trigger CameraFX & Comedy SFX when crossing into a new line's window
        if (lastTriggeredSegmentLineId != seg.line.id) {
            lastTriggeredSegmentLineId = seg.line.id
            cameraFxEngine.trigger(
                cue = seg.line.cameraCue,
                timeSec = syncedEpisodePosSec,
                explicitBwAllowed = seg.line.explicitBwFreeze
            )

            if (triggerAudio && current.sfxEnabled) {
                val sfxToPlay = seg.line.sfxId?.takeIf { it.isNotBlank() }
                if (sfxToPlay != null) {
                    val cooldownMs = if (current.smartDirectorModeEnabled) 5_000L else 18_000L
                    val cooldownPassed = (syncedEpisodePosMs - lastAutoSfxPlayedEpisodeMs) >= cooldownMs
                    if (seg.line.explicitSfx || cooldownPassed) {
                        lastAutoSfxPlayedEpisodeMs = syncedEpisodePosMs
                        audioEngine.playComedySfx(sfxToPlay)
                    }
                }
            }
        }

        // Demo TTS fallback permanently removed — voice playback comes strictly from uploaded MP4/MP3/WAV media.
        val actuallySpeakingNow = if (useVoiceover) mouth != MouthShape.REST else speaking

        _uiState.update {
            it.copy(
                playheadMs = posMs,
                activeSceneIndex = seg.sceneIndex,
                activeLineIndex = seg.lineIndex,
                isSpeakingNow = actuallySpeakingNow,
                activeMouthShape = mouth,
                activeCameraCue = seg.line.cameraCue
            )
        }
    }

    /**
     * Suspends until the next display VSync frame via Android [Choreographer] (the native equivalent
     * of `requestAnimationFrame`), ensuring zero independent timer drift while binding playback
     * directly to `MediaPlayer.currentPosition`.
     */
    private suspend fun awaitNextVsyncFrame() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            delay(16L)
            return
        }
        suspendCancellableCoroutine<Unit> { cont ->
            val choreographer = Choreographer.getInstance()
            val callback = Choreographer.FrameCallback {
                if (cont.isActive) cont.resumeWith(Result.success(Unit))
            }
            choreographer.postFrameCallback(callback)
            cont.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
        }
    }

    private fun mergeProceduralRigs(
        existing: List<CharacterRig>,
        generated: List<CharacterRig>
    ): List<CharacterRig> {
        if (generated.isEmpty()) return existing
        val merged = LinkedHashMap<String, CharacterRig>()
        existing.forEach { merged[it.id.lowercase()] = it }
        generated.forEach { merged[it.id.lowercase()] = it }
        return merged.values.toList()
    }

    // --- Drift-Free Sync Offset (-0.5s / +0.5s) & Scene Start Anchor ---

    fun nudgeSyncOffset(deltaMs: Long) {
        val nextOffset = (_uiState.value.syncOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)
        _uiState.update {
            val sign = if (nextOffset > 0L) "+" else ""
            it.copy(
                syncOffsetMs = nextOffset,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = "Sync Offset: $sign${String.format("%.1f", nextOffset / 1000f)}s"
            )
        }
        updatePlayheadInternal(_uiState.value.playheadMs, triggerAudio = false)
        scheduleAutoSave()
    }

    fun resetSyncOffset() {
        if (_uiState.value.syncOffsetMs == 0L) return
        _uiState.update {
            it.copy(
                syncOffsetMs = 0L,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = "Sync Offset reset to 0.0s"
            )
        }
        updatePlayheadInternal(_uiState.value.playheadMs, triggerAudio = false)
        scheduleAutoSave()
    }

    /**
     * Anchors the currently active scene's start to the current audio playhead timestamp (`episodePlayheadMs`)
     * and instantly re-aligns all remaining scenes/lines across the rest of the audio via VAD!
     */
    fun anchorActiveSceneStartToCurrentAudio() {
        val state = _uiState.value
        if (state.episode.scenes.isEmpty()) return
        val sceneIdx = state.activeSceneIndex.coerceIn(0, state.episode.scenes.lastIndex)
        val anchorMs = state.episodePlayheadMs
        val totalEpMs = resolveEpisodeDurationMs(state)

        val reanchored = VoiceScriptAlignerEngine.reanchorEpisodeFromScene(
            episode = state.episode,
            fromSceneIndex = sceneIdx,
            newAnchorEpisodeMs = anchorMs,
            totalDurationMs = totalEpMs,
            analysis = state.voiceoverTrack?.lipSyncAnalysis
        )
        val segments = VideoExporter.buildTimelineSegments(reanchored)
        lastTriggeredSegmentLineId = null
        val clock = String.format("%02d:%02d", (anchorMs / 1000L) / 60L, (anchorMs / 1000L) % 60L)
        _uiState.update {
            it.copy(
                episode = reanchored,
                timelineSegments = segments,
                syncOffsetMs = 0L,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = "Scene ${sceneIdx + 1} locked to $clock — re-synced remaining scenes!"
            )
        }
        updatePlayheadInternal(state.playheadMs, triggerAudio = false)
        scheduleAutoSave(immediate = true)
    }

    // --- Live Comedy SFX & Camera FX Board Triggers ---

    fun triggerLiveCameraFx(cue: CameraCue) {
        val state = _uiState.value
        val currentSec = state.syncedEpisodePlayheadMs / 1000f
        val isExplicitBw = cue == CameraCue.AWKWARD_FREEZE_BW
        cameraFxEngine.trigger(cue, currentSec, explicitBwAllowed = isExplicitBw)
        updateActiveLine { it.copy(cameraCue = cue, explicitBwFreeze = isExplicitBw) }
        if (state.sfxEnabled) {
            CameraFxEngine.pairedSfxForCue(cue)?.let { audioEngine.playComedySfx(it) }
        }
        _uiState.update {
            it.copy(
                activeCameraCue = cue,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = if (isExplicitBw) {
                    "Explicit B&W Freeze armed (capped to 1.5s, auto-resets color)"
                } else {
                    "Camera FX triggered: ${cue.label}"
                }
            )
        }
    }

    // --- Gemini AI Story-to-Scene Director (with 5-Act 10-Min Support) ---

    fun generateEpisodeWithGemini(autoPlayWhenReady: Boolean = false) {
        val state = _uiState.value
        pausePlayback()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    aiState = AiDirectorState.Generating(
                        charsReceived = 0,
                        stageLabel = if (state.hasActiveVoiceover) {
                            "Transcribing voice & auto-directing 2D animation..."
                        } else if (state.targetDurationMinutes >= 8) {
                            "Starting 5-Act 10-Minute Episode Director..."
                        } else {
                            "Directing Hinglish scenes, dialogue & camera cuts..."
                        }
                    )
                )
            }

            try {
                val isAudioMode = state.hasActiveVoiceover
                val syncedEpisode = if (isAudioMode) {
                    val track = state.voiceoverTrack!!
                    val chunks = withContext(Dispatchers.IO) {
                        AudioAndLipSyncEngine.extractAudioChunksForGemini(
                            context = getApplication(),
                            filePath = track.localAudioFilePath,
                            mimeType = track.mimeType,
                            durationMs = track.durationMs
                        )
                    }
                    directorService.directEpisodeFromAudioChunks(
                        chunks = chunks,
                        track = track
                    ) { chars, stageLabel ->
                        _uiState.update {
                            it.copy(aiState = AiDirectorState.Generating(chars, stageLabel))
                        }
                    }
                } else {
                    val idea = state.storyPrompt.trim()
                    if (idea.isBlank()) {
                        _uiState.update { it.copy(aiState = AiDirectorState.Error("Please enter a comedy story idea or Hinglish script first.")) }
                        return@launch
                    }
                    directorService.directEpisodeFromScript(
                        storyIdea = idea,
                        targetMinutes = state.targetDurationMinutes
                    ) { chars, stageLabel ->
                        _uiState.update {
                            it.copy(aiState = AiDirectorState.Generating(chars, stageLabel))
                        }
                    }
                }

                val segments = VideoExporter.buildTimelineSegments(syncedEpisode)
                val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE
                cameraFxEngine.trigger(firstCue, 0f)
                originalUntouchedEpisode = syncedEpisode
                val totalSec = (segments.lastOrNull()?.endMs ?: syncedEpisode.totalDurationMs) / 1000L

                _uiState.update {
                    it.copy(
                        episode = syncedEpisode,
                        timelineSegments = segments,
                        isUsingUploadedAudio = isAudioMode,
                        voiceoverTrack = if (isAudioMode) it.voiceoverTrack else null,
                        ttsEnabled = false,
                        playheadMs = 0L,
                        activeSceneIndex = 0,
                        activeLineIndex = 0,
                        activeCameraCue = firstCue,
                        fxTriggerTick = it.fxTriggerTick + 1,
                        aiState = AiDirectorState.Success("Directed ${syncedEpisode.scenes.size} scenes (${segments.size} cues • ${totalSec / 60}m ${totalSec % 60}s) with synced timestamps!"),
                        toastMessage = "Animation ready: ${syncedEpisode.title} (${syncedEpisode.scenes.size} scenes)"
                    )
                }
                regenerateThumbnail()

                if (autoPlayWhenReady) {
                    startPlayback()
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI Director timed out after fallback", e)
                _uiState.update { it.copy(aiState = AiDirectorState.Error("AI Director timed out. Your current timeline is preserved.")) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Director failed", e)
                _uiState.update {
                    it.copy(aiState = AiDirectorState.Error(e.localizedMessage ?: "Failed to direct episode with Gemini."))
                }
            }
        }
    }

    /**
     * Instantly expands the current episode into a full 10-minute (50 scenes, 600s) multi-act timeline
     * with varied lighting, Camera FX cues, and Comedy SFX — or aligns to an uploaded 10-min audio track!
     */
    fun expandEpisodeToTenMinutes() {
        pausePlayback()
        val state = _uiState.value
        val baseScenes = state.episode.scenes
        if (baseScenes.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "Upload MP4/MP3 + Director JSON first to build scenes") }
            return
        }
        val lightCycle = listOf(LightingMode.DAY, LightingMode.EVENING, LightingMode.NIGHT, LightingMode.RAIN)
        val fxCycle = listOf(
            CameraCue.DEADPAN_ZOOM_IN,
            CameraCue.WHIP_PAN_REACTION,
            CameraCue.COMIC_SHAKE,
            CameraCue.REACTION_CUT_TO,
            CameraCue.SPEED_LINES_RUN,
            CameraCue.ZOOM_SPEAKER
        )
        val sfxCycle = listOf(
            "dholak_sting", "dramatic_thud", "boing_spring",
            "rimshot_badumtss", "record_scratch", "wah_wah_sad", "whoosh_pan", "cycle_bell"
        )

        val targetScenes = 50
        val expandedScenes = (0 until targetScenes).map { idx ->
            val src = baseScenes[idx % baseScenes.size]
            val actNum = (idx / 10) + 1
            val lighting = lightCycle[(idx / 3) % lightCycle.size]
            val weather = when (lighting) {
                LightingMode.RAIN -> "rain"
                LightingMode.NIGHT -> "fireflies"
                else -> "none"
            }
            src.copy(
                sceneId = "scene_${(idx + 1).toString().padStart(2, '0')}",
                title = "Act $actNum • ${src.title}",
                lighting = lighting,
                weatherEffect = weather,
                dialogueLines = src.dialogueLines.mapIndexed { lIdx, line ->
                    line.copy(
                        id = "exp_s${idx + 1}_l${lIdx + 1}",
                        cameraCue = if (lIdx == 0) fxCycle[idx % fxCycle.size] else line.cameraCue,
                        sfxId = if (lIdx == 0) sfxCycle[idx % sfxCycle.size] else line.sfxId
                    )
                }
            )
        }

        val targetDurationMs = if (state.hasActiveVoiceover) {
            state.voiceoverTrack!!.durationMs
        } else {
            600_000L // Exact 10:00 minutes
        }

        val expandedEpisode = GeminiDirectorService.alignEpisodeExactToDuration(
            state.episode.copy(
                subtitle = "Full 10-Min 5-Act Episode • 50 Scenes",
                targetDurationMinutes = 10,
                scenes = expandedScenes
            ),
            targetTotalMs = targetDurationMs
        )
        val segments = VideoExporter.buildTimelineSegments(expandedEpisode)
        originalUntouchedEpisode = expandedEpisode
        _uiState.update {
            it.copy(
                episode = expandedEpisode,
                timelineSegments = segments,
                targetDurationMinutes = 10,
                playheadMs = 0L,
                activeSceneIndex = 0,
                activeLineIndex = 0,
                toastMessage = "Expanded to 50 scenes (${targetDurationMs / 1000}s full timeline)!"
            )
        }
    }

    fun getCurrentDirectorJson(): String = directorService.exportEpisodeToDirectorJson(_uiState.value.episode)

    // --- Voiceover Audio & MP4 Video Voice Extraction (Wipes Demo Immediately & Builds Strictly From Uploaded Audio!) ---

    fun importVoiceoverAudio(uri: Uri, fileName: String, mimeType: String) {
        // 1. Stop any playing demo audio or TTS IMMEDIATELY
        pausePlayback()
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()

        val isVideo = mimeType.startsWith("video/", ignoreCase = true) ||
            fileName.endsWith(".mp4", ignoreCase = true) ||
            fileName.endsWith(".mov", ignoreCase = true) ||
            fileName.endsWith(".mkv", ignoreCase = true) ||
            fileName.endsWith(".webm", ignoreCase = true)

        val prevState = _uiState.value
        val activeMode = when {
            isVideo -> InputMode.MP4_JSON_SCRIPT
            fileName.endsWith(".mp3", true) || fileName.endsWith(".wav", true) ||
                fileName.endsWith(".m4a", true) || fileName.endsWith(".ogg", true) -> InputMode.MP3_JSON_SCRIPT
            else -> prevState.inputMode
        }

        // Wipe out hardcoded demo scenes immediately so Production Pack never mixes demo content
        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Uploaded Voiceover" }
        val loadingEpisode = ComedyEpisode(
            episodeId = "loading_audio_${System.currentTimeMillis()}",
            title = cleanName,
            subtitle = "Decoding ${activeMode.label} Media...",
            synopsis = "Building scenes strictly from uploaded voiceover & Director JSON.",
            targetDurationMinutes = 1,
            scenes = emptyList(),
            youtubeMetadata = YouTubeMetadata(
                title = "$cleanName | Desi Katha",
                description = "2D comedy animation synced directly with uploaded media.",
                tags = listOf("Desi Katha", "Village Comedy"),
                thumbnailHookText = cleanName,
                thumbnailSubtext = "DESI KATHA"
            )
        )

        _uiState.update {
            it.copy(
                inputMode = activeMode,
                isUsingUploadedAudio = true,
                ttsEnabled = false, // NEVER trigger demo TTS when an uploaded file is loaded
                voiceoverTrack = null,
                detectedBuildPauseCount = 0,
                episode = loadingEpisode,
                timelineSegments = emptyList(),
                playheadMs = 0L,
                activeSceneIndex = 0,
                activeLineIndex = 0,
                isSpeakingNow = false,
                activeMouthShape = MouthShape.REST,
                exportState = ExportUiState(),
                isExtractingAudio = true,
                extractionStatus = "Decoding $fileName PCM for lip-sync & 1-to-1 Director sync...",
                aiState = AiDirectorState.Idle
            )
        }

        viewModelScope.launch {
            try {
                val snapshot = _uiState.value
                val (extractedTrack, pauseCount) = withContext(Dispatchers.IO) {
                    val (t, _) = audioEngine.extractAudioFromVideoOrAnalyze(uri, fileName, mimeType)
                    val pauses = VoiceScriptAlignerEngine.detectSpeechPauses(t.lipSyncAnalysis, t.durationMs)
                    val primaryCount = pauses.count { it.isPrimaryPause }.takeIf { it > 0 } ?: pauses.size
                    t to primaryCount
                }
                val durStr = String.format("%02d:%02d", (extractedTrack.durationMs / 1000L) / 60L, (extractedTrack.durationMs / 1000L) % 60L)
                val directorJson = snapshot.productionDirectorJsonText.trim()

                if (directorJson.isNotBlank()) {
                    val parsedPack = runCatching {
                        withContext(Dispatchers.Default) {
                            ProductionPackParser.parseDirectorJson(
                                rawJson = directorJson,
                                fileName = snapshot.productionDirectorJsonFileName ?: "$cleanName.json",
                                customRigs = snapshot.customRigs,
                                voiceoverTrack = extractedTrack
                            )
                        }
                    }.getOrNull()

                    if (parsedPack != null && parsedPack.cueCount > 0) {
                        val untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(parsedPack.episode)
                        originalUntouchedEpisode = untouchedEpisode
                        originalUntouchedJsonText = directorJson
                        originalUntouchedJsonFileName = snapshot.productionDirectorJsonFileName ?: "$cleanName.json"

                        val mergedRigs = mergeProceduralRigs(snapshot.customRigs, parsedPack.generatedProceduralRigs)
                        val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                            SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, mergedRigs)
                        } else {
                            untouchedEpisode
                        }
                        val segments = VideoExporter.buildTimelineSegments(effectiveEpisode)
                        val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                        cameraFxEngine.trigger(firstCue, 0f, explicitBwAllowed = segments.firstOrNull()?.line?.explicitBwFreeze == true)
                        val polishTag = if (snapshot.smartDirectorModeEnabled) " • Smart Polish ON" else ""

                        _uiState.update {
                                val cleanTitle = cleanEpisodeTitleForDisplay(parsedPack.episodeTitle)
                                it.copy(
                                    inputMode = activeMode,
                                    isUsingUploadedAudio = true,
                                    productionPackActive = true,
                                    productionPackSceneCount = parsedPack.sceneCount,
                                    productionPackCueCount = parsedPack.cueCount,
                                    fullBuildScript = parsedPack.generatedScriptText,
                                    customRigs = mergeProceduralRigs(it.customRigs, parsedPack.generatedProceduralRigs),
                                    ttsEnabled = false,
                                    sfxEnabled = true,
                                    voiceoverTrack = extractedTrack,
                                    detectedBuildPauseCount = pauseCount,
                                    episode = effectiveEpisode.copy(
                                        youtubeMetadata = it.youtubeTemplate.applyToMetadata(effectiveEpisode.youtubeMetadata, cleanTitle)
                                    ),
                                    timelineSegments = segments,
                                    introConfig = it.introConfig.copy(
                                        titleCardMainTitle = cleanTitle
                                    ),
                                    youtubeEpisodeMainTitle = cleanTitle,
                                    thumbnailTitle = "",
                                hasOriginalSnapshotToReset = false,
                                auditSuggestions = emptyList(),
                                hasRunAuditCheck = false,
                                syncOffsetMs = 0L,
                                playheadMs = 0L,
                                activeSceneIndex = 0,
                                activeLineIndex = 0,
                                activeCameraCue = firstCue,
                                fxTriggerTick = it.fxTriggerTick + 1,
                                isExtractingAudio = false,
                                extractionStatus = null,
                                voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                                    syncModeLabel = "${activeMode.label} (${parsedPack.sceneCount} Scenes • ${parsedPack.cueCount} Cues)$polishTag",
                                    hybridScriptActive = true
                                ),
                                aiState = AiDirectorState.Success(
                                    "1-to-1 Synced: ${parsedPack.episodeTitle} ($durStr • ${parsedPack.sceneCount} Scenes • ${parsedPack.cueCount} Cues)$polishTag!"
                                ),
                                toastMessage = "Synced 1-to-1 with $fileName ($durStr)$polishTag!"
                            )
                        }
                        regenerateThumbnail()
                        refreshOutroMusicClipAsync()
                        scheduleAutoSave(immediate = true)
                        startPlayback()
                        return@launch
                    }
                }

                _uiState.update {
                    it.copy(
                        inputMode = activeMode,
                        isUsingUploadedAudio = true,
                        ttsEnabled = false,
                        voiceoverTrack = extractedTrack,
                        detectedBuildPauseCount = pauseCount,
                        isExtractingAudio = false,
                        extractionStatus = null,
                        isProjectRestored = false,
                        aiState = AiDirectorState.Success(
                            "Slot 1 Ready: ${extractedTrack.fileName} ($durStr • PCM Lip-Sync Ready). Upload/paste Director JSON in Slot 2 and tap Build & Sync Video!"
                        ),
                        toastMessage = "Media loaded ($durStr) — add Director JSON or tap Build & Sync Video!"
                    )
                }
                refreshOutroMusicClipAsync()
                scheduleAutoSave(immediate = true)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to extract/analyze uploaded audio", e)
                _uiState.update {
                    it.copy(
                        isExtractingAudio = false,
                        extractionStatus = null,
                        aiState = AiDirectorState.Error(e.localizedMessage ?: "Could not decode voice from selected file."),
                        toastMessage = "Upload failed: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    // --- Primary Zero-Wait "Production Pack Mode (MP4 + Director JSON + Script -> Video Ready)" ---

    fun importProductionDirectorJsonFile(rawJson: String, fileName: String) {
        pausePlayback()
        audioEngine.stopSpeech()
        val snapshot = _uiState.value
        val track = snapshot.voiceoverTrack

        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.Default) {
                    ProductionPackParser.parseDirectorJson(
                        rawJson = rawJson,
                        fileName = fileName,
                        customRigs = snapshot.customRigs,
                        voiceoverTrack = track
                    )
                }
                val untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(parsed.episode)
                originalUntouchedEpisode = untouchedEpisode
                originalUntouchedJsonText = rawJson
                originalUntouchedJsonFileName = fileName

                val mergedRigs = mergeProceduralRigs(snapshot.customRigs, parsed.generatedProceduralRigs)
                val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                    SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, mergedRigs)
                } else {
                    untouchedEpisode
                }
                val segments = VideoExporter.buildTimelineSegments(effectiveEpisode)
                val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                cameraFxEngine.trigger(firstCue, 0f, explicitBwAllowed = segments.firstOrNull()?.line?.explicitBwFreeze == true)
                val durStr = String.format("%02d:%02d", parsed.totalDurationSec.toLong() / 60L, parsed.totalDurationSec.toLong() % 60L)
                val hasAudio = track != null
                val polishTag = if (snapshot.smartDirectorModeEnabled) " • Smart Polish ON" else ""

                _uiState.update {
                    val cleanTitle = cleanEpisodeTitleForDisplay(parsed.episodeTitle)
                    it.copy(
                        inputMode = snapshot.inputMode,
                        productionDirectorJsonText = rawJson,
                        productionDirectorJsonFileName = fileName,
                        productionPackActive = true,
                        productionPackSceneCount = parsed.sceneCount,
                        productionPackCueCount = parsed.cueCount,
                        fullBuildScript = parsed.generatedScriptText,
                        customRigs = mergeProceduralRigs(it.customRigs, parsed.generatedProceduralRigs),
                        isUsingUploadedAudio = hasAudio,
                        isUsingTimelineJson = false,
                        ttsEnabled = false,
                        sfxEnabled = true,
                        episode = effectiveEpisode.copy(
                            youtubeMetadata = it.youtubeTemplate.applyToMetadata(effectiveEpisode.youtubeMetadata, cleanTitle)
                        ),
                        timelineSegments = segments,
                        introConfig = it.introConfig.copy(
                            titleCardMainTitle = cleanTitle
                        ),
                        youtubeEpisodeMainTitle = cleanTitle,
                        thumbnailTitle = "",
                        hasOriginalSnapshotToReset = false,
                        auditSuggestions = emptyList(),
                        hasRunAuditCheck = false,
                        syncOffsetMs = 0L,
                        playheadMs = 0L,
                        activeSceneIndex = 0,
                        activeLineIndex = 0,
                        activeCameraCue = firstCue,
                        fxTriggerTick = it.fxTriggerTick + 1,
                        exportState = ExportUiState(),
                        voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                            syncModeLabel = if (hasAudio) {
                                "${snapshot.inputMode.label} (${parsed.sceneCount} Scenes • ${parsed.cueCount} Cues)$polishTag"
                            } else {
                                "Director JSON Ready (${parsed.sceneCount} Scenes • ${parsed.cueCount} Cues)$polishTag"
                            },
                            hybridScriptActive = true
                        ),
                        aiState = AiDirectorState.Success(
                            if (hasAudio) {
                                "1-to-1 Synced: ${parsed.episodeTitle} ($durStr • ${parsed.sceneCount} Scenes • ${parsed.cueCount} Cues)$polishTag!"
                            } else {
                                "Director JSON Loaded: ${parsed.episodeTitle} ($durStr • ${parsed.cueCount} Cues)$polishTag — Slot 3 script auto-populated. Upload Voiceover in Slot 1!"
                            }
                        ),
                        toastMessage = if (hasAudio) {
                            "Synced 1-to-1 with ${track.fileName}$polishTag!"
                        } else {
                            "Loaded $fileName (${parsed.cueCount} cues)$polishTag — script auto-populated!"
                        }
                    )
                }
                regenerateThumbnail()
                scheduleAutoSave(immediate = true)
                if (hasAudio) {
                    startPlayback()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse Director JSON file", e)
                _uiState.update {
                    it.copy(
                        productionDirectorJsonText = rawJson,
                        productionDirectorJsonFileName = fileName,
                        aiState = AiDirectorState.Error("Invalid Director JSON ($fileName): ${e.localizedMessage ?: "Check JSON format"}"),
                        toastMessage = "Could not parse $fileName"
                    )
                }
                scheduleAutoSave(immediate = true)
            }
        }
    }

    fun updateProductionDirectorJsonText(rawJson: String) {
        _uiState.update { s ->
            val trimmed = rawJson.trim()
            val stats = if (trimmed.isNotEmpty()) ProductionPackParser.inspectDirectorJson(trimmed) else null
            s.copy(
                productionDirectorJsonText = rawJson,
                productionDirectorJsonFileName = if (trimmed.isEmpty()) null else s.productionDirectorJsonFileName,
                productionPackSceneCount = stats?.takeIf { it.isValid }?.sceneCount ?: 0,
                productionPackCueCount = stats?.takeIf { it.isValid }?.cueCount ?: 0
            )
        }
        scheduleAutoSave()
    }

    fun clearProductionDirectorJson() {
        originalUntouchedJsonText = null
        originalUntouchedJsonFileName = null
        _uiState.update {
            it.copy(
                productionDirectorJsonText = "",
                productionDirectorJsonFileName = null,
                productionPackActive = false,
                productionPackSceneCount = 0,
                productionPackCueCount = 0,
                hasOriginalSnapshotToReset = false,
                auditSuggestions = emptyList(),
                hasRunAuditCheck = false,
                toastMessage = "Cleared Director JSON slot"
            )
        }
        scheduleAutoSave(immediate = true)
    }

    // --- Optional Smart Director Mode (Default = OFF) & Read-Only Assistant Audit (`🔍 Check & Suggest`) ---

    /**
     * Toggles optional Smart Director Mode OFF / ON (default = OFF).
     * - OFF: Plays the untouched original Director JSON / Script 100% as-is.
     * - ON: Applies ONLY 3 safe episode-data polish rules (distinct left/right cast, empty hands
     *   unless explicitly set, min 5s SFX spacing) without ever altering canvas coordinates or rigs.
     */
    fun setSmartDirectorModeEnabled(enabled: Boolean) {
        val state = _uiState.value
        if (state.smartDirectorModeEnabled == enabled) return

        val baseEpisode = originalUntouchedEpisode ?: state.episode.also { originalUntouchedEpisode = it }
        val effectiveEpisode = if (enabled) {
            SmartDirectorAssistant.applyLightSmartPolish(baseEpisode, state.customRigs)
        } else {
            baseEpisode
        }
        val segments = VideoExporter.buildTimelineSegments(effectiveEpisode)
        lastTriggeredSegmentLineId = null

        _uiState.update {
            it.copy(
                smartDirectorModeEnabled = enabled,
                episode = effectiveEpisode,
                timelineSegments = segments,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = if (enabled) {
                    "Smart Director ON: distinct cast, empty hands by default & 5s SFX spacing"
                } else {
                    "Smart Director OFF: playing original JSON / Script 100% as-is"
                }
            )
        }
        scheduleAutoSave()
    }

    /**
     * Read-only Assistant Audit (`🔍 Check & Suggest`):
     * Scans loaded Director JSON + active timeline for duplicate cast, unknown asset IDs,
     * and very long scenes (> 15s) without ever modifying anything until the user approves.
     */
    fun runCheckAndSuggestAudit() {
        val state = _uiState.value
        val suggestions = SmartDirectorAssistant.auditEpisodeAndJson(
            episode = state.episode,
            rawDirectorJson = state.productionDirectorJsonText,
            customAssets = state.customAssets,
            customRigs = state.customRigs
        )
        _uiState.update {
            it.copy(
                auditSuggestions = suggestions,
                hasRunAuditCheck = true,
                isAuditChecklistExpanded = true,
                toastMessage = if (suggestions.isEmpty()) {
                    "All clear! No issues found in your JSON or timeline."
                } else {
                    "Found ${suggestions.size} suggestion(s) — review and check the ones you want to apply."
                }
            )
        }
    }

    fun toggleAuditChecklistExpanded() {
        _uiState.update { it.copy(isAuditChecklistExpanded = !it.isAuditChecklistExpanded) }
    }

    fun toggleAuditSuggestionSelection(suggestionId: String) {
        _uiState.update { state ->
            state.copy(
                auditSuggestions = state.auditSuggestions.map { item ->
                    if (item.id == suggestionId) item.copy(selected = !item.selected) else item
                }
            )
        }
    }

    /**
     * Applies ONLY the user-checked suggestions from `🔍 Check & Suggest` and preserves
     * the untouched original JSON + episode snapshot so the user can always click `↩ Reset to Original JSON`.
     */
    fun applySelectedAuditSuggestions() {
        val state = _uiState.value
        val selected = state.auditSuggestions.filter { it.selected }
        if (selected.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "Select at least one suggestion first.") }
            return
        }

        // Preserve original untouched snapshot before first mutation
        if (originalUntouchedEpisode == null) {
            originalUntouchedEpisode = state.episode
        }
        if (originalUntouchedJsonText == null && state.productionDirectorJsonText.isNotBlank()) {
            originalUntouchedJsonText = state.productionDirectorJsonText
            originalUntouchedJsonFileName = state.productionDirectorJsonFileName
        }

        val result = SmartDirectorAssistant.applySelectedSuggestions(
            episode = state.episode,
            rawDirectorJson = state.productionDirectorJsonText.takeIf { it.isNotBlank() },
            selectedSuggestions = selected,
            customRigs = state.customRigs
        )

        val finalEpisode = if (state.smartDirectorModeEnabled) {
            SmartDirectorAssistant.applyLightSmartPolish(result.updatedEpisode, state.customRigs)
        } else {
            result.updatedEpisode
        }
        val segments = VideoExporter.buildTimelineSegments(finalEpisode)
        val remainingSuggestions = SmartDirectorAssistant.auditEpisodeAndJson(
            episode = finalEpisode,
            rawDirectorJson = result.updatedDirectorJsonText,
            customAssets = state.customAssets,
            customRigs = state.customRigs
        )
        lastTriggeredSegmentLineId = null

        _uiState.update {
            it.copy(
                episode = finalEpisode,
                timelineSegments = segments,
                productionDirectorJsonText = result.updatedDirectorJsonText ?: it.productionDirectorJsonText,
                hasOriginalSnapshotToReset = true,
                auditSuggestions = remainingSuggestions,
                hasRunAuditCheck = true,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = "Applied ${result.appliedCount} selected suggestion(s)!"
            )
        }
        regenerateThumbnail()
        scheduleAutoSave(immediate = true)
    }

    /**
     * Restores the untouched original Director JSON and original episode timeline anytime.
     */
    fun resetToOriginalJson() {
        val state = _uiState.value
        val savedJson = originalUntouchedJsonText
        val savedEp = originalUntouchedEpisode

        if (savedJson == null && savedEp == null) {
            _uiState.update { it.copy(toastMessage = "Already at original untouched JSON & timeline.") }
            return
        }

        val restoredBaseEpisode = savedEp ?: if (!savedJson.isNullOrBlank()) {
            runCatching {
                AutoAssetDesigner.linkCutawayAssetIds(
                    ProductionPackParser.parseDirectorJson(
                        rawJson = savedJson,
                        fileName = originalUntouchedJsonFileName ?: "original.json",
                        customRigs = state.customRigs,
                        voiceoverTrack = state.voiceoverTrack
                    ).episode
                )
            }.getOrNull() ?: state.episode
        } else {
            state.episode
        }

        val effectiveEpisode = if (state.smartDirectorModeEnabled) {
            SmartDirectorAssistant.applyLightSmartPolish(restoredBaseEpisode, state.customRigs)
        } else {
            restoredBaseEpisode
        }
        val segments = VideoExporter.buildTimelineSegments(effectiveEpisode)
        val refreshedAudit = if (state.hasRunAuditCheck) {
            SmartDirectorAssistant.auditEpisodeAndJson(
                episode = effectiveEpisode,
                rawDirectorJson = savedJson ?: state.productionDirectorJsonText,
                customAssets = state.customAssets,
                customRigs = state.customRigs
            )
        } else {
            emptyList()
        }
        lastTriggeredSegmentLineId = null

        _uiState.update {
            it.copy(
                episode = effectiveEpisode,
                timelineSegments = segments,
                productionDirectorJsonText = savedJson ?: it.productionDirectorJsonText,
                productionDirectorJsonFileName = originalUntouchedJsonFileName ?: it.productionDirectorJsonFileName,
                hasOriginalSnapshotToReset = false,
                auditSuggestions = refreshedAudit,
                fxTriggerTick = it.fxTriggerTick + 1,
                toastMessage = "Restored original untouched JSON & timeline!"
            )
        }
        regenerateThumbnail()
        scheduleAutoSave(immediate = true)
    }

    /**
     * 1-Click `"🎬 Build & Sync Video"` for Production Pack Mode:
     * - Zero external API calls!
     * - When Director JSON (Slot 2) is provided: clears all demo scenes, disables TTS,
     *   locks every cue's `start_sec..end_sec`, `bg`, `light`, `left_character`, `right_character`,
     *   `active_speaker`, `prop`, `cam`, `sfx` 1-to-1 with Slot 1 `uploadedMedia`, auto-populates Slot 3 Script,
     *   and immediately starts playback (or exports full episode when `autoExportAfterSync = true`).
     * - Fallback when Slot 2 JSON is empty: aligns Slot 3 Director Script offline with Slot 1 audio via VAD pause snapping.
     */
    fun buildAndSyncProductionPack(autoExportAfterSync: Boolean = false) {
        val snapshot = _uiState.value
        val track = snapshot.voiceoverTrack
        if (track == null) {
            _uiState.update {
                it.copy(
                    aiState = AiDirectorState.Error("Slot 1 required: Upload your Voiceover (.mp4, .mp3, or .wav) first."),
                    toastMessage = "Upload Voiceover MP4/MP3/WAV in Slot 1 first"
                )
            }
            return
        }

        val jsonText = snapshot.productionDirectorJsonText.trim()
        val scriptText = snapshot.fullBuildScript.trim()
        if (jsonText.isBlank() && scriptText.isBlank()) {
            _uiState.update {
                it.copy(
                    aiState = AiDirectorState.Error("Upload or paste Director JSON in Slot 2 (recommended), or paste a Director Script in Slot 3."),
                    toastMessage = "Add Director JSON (Slot 2) or Script (Slot 3)"
                )
            }
            return
        }

        pausePlayback()
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()

        _uiState.update {
            it.copy(
                isBuildingVoiceScriptSync = true,
                aiState = AiDirectorState.Generating(
                    charsReceived = (jsonText.ifBlank { scriptText }).length,
                    stageLabel = if (jsonText.isNotBlank()) {
                        "Locking Director JSON 1-to-1 with ${track.fileName} (Zero API wait)..."
                    } else {
                        "Offline-syncing Director Script to ${track.fileName}..."
                    }
                )
            )
        }

        viewModelScope.launch {
            try {
                val usedJson = jsonText.isNotBlank()
                val durStr = String.format("%02d:%02d", (track.durationMs / 1000L) / 60L, (track.durationMs / 1000L) % 60L)
                val polishTag = if (snapshot.smartDirectorModeEnabled) " • Smart Polish ON" else ""

                if (usedJson) {
                    val parsed = withContext(Dispatchers.Default) {
                        ProductionPackParser.parseDirectorJson(
                            rawJson = jsonText,
                            fileName = snapshot.productionDirectorJsonFileName ?: "${track.fileName.substringBeforeLast('.')}.json",
                            customRigs = snapshot.customRigs,
                            voiceoverTrack = track
                        )
                    }
                    val untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(parsed.episode)
                    originalUntouchedEpisode = untouchedEpisode
                    originalUntouchedJsonText = jsonText
                    originalUntouchedJsonFileName = snapshot.productionDirectorJsonFileName ?: "${track.fileName.substringBeforeLast('.')}.json"

                    val mergedRigs = mergeProceduralRigs(snapshot.customRigs, parsed.generatedProceduralRigs)
                    val effectiveEpisode = applyPersistedCustomCastsToEpisode(
                        if (snapshot.smartDirectorModeEnabled) {
                            SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, mergedRigs)
                        } else {
                            untouchedEpisode
                        }
                    )
                    val segments = VideoExporter.buildTimelineSegments(effectiveEpisode)
                    val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                    cameraFxEngine.trigger(firstCue, 0f, explicitBwAllowed = segments.firstOrNull()?.line?.explicitBwFreeze == true)

                    _uiState.update {
                        val cleanTitle = cleanEpisodeTitleForDisplay(parsed.episodeTitle)
                        it.copy(
                            inputMode = snapshot.inputMode,
                            productionPackActive = true,
                            productionPackSceneCount = parsed.sceneCount,
                            productionPackCueCount = parsed.cueCount,
                            fullBuildScript = parsed.generatedScriptText,
                            customRigs = mergeProceduralRigs(it.customRigs, parsed.generatedProceduralRigs),
                            isUsingUploadedAudio = true,
                            isUsingTimelineJson = false,
                            ttsEnabled = false,
                            sfxEnabled = true,
                            episode = effectiveEpisode.copy(
                                youtubeMetadata = it.youtubeTemplate.applyToMetadata(effectiveEpisode.youtubeMetadata, cleanTitle)
                            ),
                            timelineSegments = segments,
                            introConfig = it.introConfig.copy(
                                titleCardMainTitle = cleanTitle
                            ),
                            youtubeEpisodeMainTitle = cleanTitle,
                            thumbnailTitle = "",
                            hasOriginalSnapshotToReset = false,
                            auditSuggestions = emptyList(),
                            hasRunAuditCheck = false,
                            syncOffsetMs = 0L,
                            isBuildingVoiceScriptSync = false,
                            playheadMs = 0L,
                            activeSceneIndex = 0,
                            activeLineIndex = 0,
                            activeCameraCue = firstCue,
                            fxTriggerTick = it.fxTriggerTick + 1,
                            exportState = ExportUiState(),
                            voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                                syncModeLabel = "${snapshot.inputMode.label} (${parsed.sceneCount} Scenes • ${parsed.cueCount} Cues)$polishTag",
                                hybridScriptActive = true
                            ),
                            aiState = AiDirectorState.Success(
                                "Production Pack Ready: ${parsed.episodeTitle} ($durStr • ${parsed.sceneCount} Scenes • ${parsed.cueCount} Exact Cues)$polishTag!"
                            ),
                            toastMessage = if (autoExportAfterSync) {
                                "Synced 1-to-1 ($durStr) — exporting full episode!"
                            } else {
                                "Built & synced 1-to-1 ($durStr • ${parsed.cueCount} cues)$polishTag!"
                            }
                        )
                    }
                } else {
                    val aligned = withContext(Dispatchers.Default) {
                        VoiceScriptAlignerEngine.alignVoiceoverWithScript(
                            track = track,
                            rawScript = scriptText,
                            customRigs = snapshot.customRigs
                        )
                    }
                    val untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(aligned.episode)
                    originalUntouchedEpisode = untouchedEpisode
                    val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                        SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, snapshot.customRigs)
                    } else {
                        untouchedEpisode
                    }
                    val segments = VideoExporter.buildTimelineSegments(effectiveEpisode)
                    val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                    cameraFxEngine.trigger(firstCue, 0f)

                    _uiState.update {
                        it.copy(
                            inputMode = snapshot.inputMode,
                            productionPackActive = false,
                            productionPackSceneCount = aligned.sceneCount,
                            productionPackCueCount = aligned.lineCount,
                            isUsingUploadedAudio = true,
                            isUsingTimelineJson = false,
                            ttsEnabled = false,
                            sfxEnabled = true,
                            episode = effectiveEpisode,
                            timelineSegments = segments,
                            hasOriginalSnapshotToReset = false,
                            auditSuggestions = emptyList(),
                            hasRunAuditCheck = false,
                            detectedBuildPauseCount = aligned.detectedPauseCount,
                            lastBuildSnappedCount = aligned.snappedBoundaryCount,
                            syncOffsetMs = 0L,
                            isBuildingVoiceScriptSync = false,
                            playheadMs = 0L,
                            activeSceneIndex = 0,
                            activeLineIndex = 0,
                            activeCameraCue = firstCue,
                            fxTriggerTick = it.fxTriggerTick + 1,
                            exportState = ExportUiState(),
                            voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                                syncModeLabel = "Offline Script Sync (${aligned.sceneCount} Scenes • ${aligned.lineCount} Lines)$polishTag",
                                hybridScriptActive = true
                            ),
                            aiState = AiDirectorState.Success(
                                "Synced ${aligned.sceneCount} Locked Scenes (${aligned.lineCount} lines • $durStr)$polishTag!"
                            ),
                            toastMessage = if (autoExportAfterSync) {
                                "Synced $durStr (${aligned.sceneCount} scenes) — exporting full video!"
                            } else {
                                "Built & synced ($durStr • ${aligned.lineCount} lines)$polishTag!"
                            }
                        )
                    }
                }

                regenerateThumbnail()
                scheduleAutoSave(immediate = true)
                if (autoExportAfterSync) {
                    exportEpisodeVideo()
                } else {
                    startPlayback()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Production Pack build & sync failed", e)
                _uiState.update {
                    it.copy(
                        isBuildingVoiceScriptSync = false,
                        aiState = AiDirectorState.Error(e.localizedMessage ?: "Could not parse Director JSON."),
                        toastMessage = "Sync failed: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    // --- Dedicated 1-Click "MP4 Voiceover + Script -> Build Video" Workflow ---

    fun updateFullBuildScript(script: String) {
        _uiState.update { it.copy(fullBuildScript = script) }
        scheduleAutoSave()
    }

    fun clearFullBuildScript() {
        _uiState.update {
            it.copy(
                fullBuildScript = "",
                toastMessage = "Cleared script box"
            )
        }
        scheduleAutoSave(immediate = true)
    }

    /**
     * 1-Click "Sync Voice + Script & Build Video":
     * 1. Uses the decoded PCM waveform & exact totalDuration from the uploaded MP4/audio file.
     * 2. Parses `[SCENE <id>: <bg> | <light>]` + `Speaker: Dialogue` lines.
     * 3. Distributes `start_sec`..`end_sec` weighted by character/word length and snapped to detected speech pauses.
     * 4. Maps every speaker to its pre-loaded rigged character (distinct Left/Right), locks bg/light,
     *    attaches props, Camera FX cues & Comedy SFX, loads directly onto the 16:9 Canvas Stage,
     *    and immediately plays (or starts full-length MP4 export if `autoExportAfterSync = true`)!
     */
    fun syncVoiceAndScriptAndBuildVideo(autoExportAfterSync: Boolean = false) {
        val snapshot = _uiState.value
        val track = snapshot.voiceoverTrack
        if (track == null) {
            _uiState.update {
                it.copy(
                    aiState = AiDirectorState.Error("Step 1 missing: Please upload your voiceover (.mp4, .mp3, or .wav) first."),
                    toastMessage = "Upload a voiceover file first"
                )
            }
            return
        }
        val scriptText = snapshot.fullBuildScript.trim()
        if (scriptText.isBlank()) {
            _uiState.update {
                it.copy(
                    aiState = AiDirectorState.Error("Step 2 missing: Please paste your full script with [SCENE] headers and Speaker: Dialogue lines."),
                    toastMessage = "Paste your script first"
                )
            }
            return
        }

        pausePlayback()
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()

        _uiState.update {
            it.copy(
                isBuildingVoiceScriptSync = true,
                aiState = AiDirectorState.Generating(
                    charsReceived = scriptText.length,
                    stageLabel = "Aligning script lines to speech pauses across ${String.format("%02d:%02d", (track.durationMs / 1000L) / 60L, (track.durationMs / 1000L) % 60L)}..."
                )
            )
        }

        viewModelScope.launch {
            try {
                val aligned = withContext(Dispatchers.Default) {
                    VoiceScriptAlignerEngine.alignVoiceoverWithScript(
                        track = track,
                        rawScript = scriptText,
                        customRigs = snapshot.customRigs
                    )
                }
                val untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(aligned.episode)
                originalUntouchedEpisode = untouchedEpisode
                val episode = if (snapshot.smartDirectorModeEnabled) {
                    SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, snapshot.customRigs)
                } else {
                    untouchedEpisode
                }
                val segments = VideoExporter.buildTimelineSegments(episode)
                val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                cameraFxEngine.trigger(firstCue, 0f)
                val durStr = String.format(
                    "%02d:%02d",
                    (track.durationMs / 1000L) / 60L,
                    (track.durationMs / 1000L) % 60L
                )

                _uiState.update {
                    val cleanTitle = cleanEpisodeTitleForDisplay(episode.title)
                    it.copy(
                        inputMode = snapshot.inputMode,
                        isUsingUploadedAudio = true,
                        isUsingTimelineJson = false,
                        ttsEnabled = false,
                        sfxEnabled = true,
                        episode = episode.copy(
                            youtubeMetadata = it.youtubeTemplate.applyToMetadata(episode.youtubeMetadata, cleanTitle)
                        ),
                        timelineSegments = segments,
                        youtubeEpisodeMainTitle = cleanTitle,
                        thumbnailTitle = "",
                        hasOriginalSnapshotToReset = false,
                        auditSuggestions = emptyList(),
                        hasRunAuditCheck = false,
                        detectedBuildPauseCount = aligned.detectedPauseCount,
                        lastBuildSnappedCount = aligned.snappedBoundaryCount,
                        syncOffsetMs = 0L,
                        isBuildingVoiceScriptSync = false,
                        voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                            syncModeLabel = "Voice + Script Sync (${aligned.sceneCount} Scenes • ${aligned.lineCount} Lines)",
                            hybridScriptActive = true
                        ),
                        playheadMs = 0L,
                        activeSceneIndex = 0,
                        activeLineIndex = 0,
                        activeCameraCue = firstCue,
                        fxTriggerTick = it.fxTriggerTick + 1,
                        exportState = ExportUiState(),
                        aiState = AiDirectorState.Success(
                            "Synced ${aligned.sceneCount} Locked Scenes (${aligned.lineCount} lines • $durStr)!"
                        ),
                        toastMessage = if (autoExportAfterSync) {
                            "Synced $durStr (${aligned.sceneCount} scenes) — exporting full video!"
                        } else {
                            "Synced ($durStr • ${aligned.lineCount} lines)!"
                        }
                    )
                }
                regenerateThumbnail()
                scheduleAutoSave(immediate = true)

                if (autoExportAfterSync) {
                    exportEpisodeVideo()
                } else {
                    startPlayback()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Voice + Script alignment failed", e)
                _uiState.update {
                    it.copy(
                        isBuildingVoiceScriptSync = false,
                        aiState = AiDirectorState.Error(e.localizedMessage ?: "Could not align script with voiceover."),
                        toastMessage = "Sync failed: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    // --- OpenRouter Free API Smart AI Director (openrouter/free + live :free auto-discovery) ---

    fun openAiDirectorSettings() {
        _uiState.update { it.copy(showAiDirectorSettings = true) }
    }

    fun closeAiDirectorSettings() {
        _uiState.update { it.copy(showAiDirectorSettings = false) }
    }

    fun saveOpenRouterApiKey(rawKey: String) {
        val saved = openRouterApiKeyStore.saveApiKey(rawKey)
        _uiState.update {
            it.copy(
                openRouterApiKey = saved,
                showAiDirectorSettings = false,
                toastMessage = if (saved.isNotBlank()) {
                    "OpenRouter Ready! (openrouter/free)"
                } else {
                    "OpenRouter API key cleared"
                }
            )
        }
    }

    fun clearOpenRouterApiKey() {
        openRouterApiKeyStore.clearApiKey()
        _uiState.update {
            it.copy(
                openRouterApiKey = "",
                toastMessage = "Cleared saved OpenRouter API key"
            )
        }
    }

    /**
     * Calls OpenRouter Free API (`openrouter/free`, dynamically discovering live `:free` models
     * from `/api/v1/models` on 404/429), and automatically falls back to the built-in Offline Sync
     * parser (`[SCENE]`, `[sfx]`, `[cam]`, `[prop]`) with a brief toast if all free models are
     * rate-limited — never blocking the creator with a red error screen!
     */
    fun directEpisodeWithOpenRouter(
        autoExportAfterSync: Boolean = false,
        useStoryPrompt: Boolean = false
    ) {
        val snapshot = _uiState.value
        val apiKey = snapshot.openRouterApiKey.trim()
        if (apiKey.isBlank()) {
            _uiState.update {
                it.copy(
                    showAiDirectorSettings = true,
                    toastMessage = "Enter your OpenRouter API key (sk-or-v1-...) to activate AI Director"
                )
            }
            return
        }

        val scriptText = if (useStoryPrompt) {
            snapshot.storyPrompt.trim().ifBlank { snapshot.fullBuildScript.trim() }
        } else {
            snapshot.fullBuildScript.trim().ifBlank { snapshot.storyPrompt.trim() }
        }
        if (scriptText.isBlank()) {
            _uiState.update {
                it.copy(
                    aiState = AiDirectorState.Error("Please paste your Hinglish/Hindi script or story first."),
                    toastMessage = "Paste a script or story first"
                )
            }
            return
        }

        val track = snapshot.voiceoverTrack
        val totalAudioSec = (track?.durationMs ?: 0L) / 1000f

        pausePlayback()
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()

        _uiState.update {
            it.copy(
                isDirectingWithOpenRouter = true,
                isBuildingVoiceScriptSync = true,
                aiState = AiDirectorState.Generating(
                    charsReceived = scriptText.length,
                    stageLabel = "OpenRouter AI Director: directing scenes & cinematography..."
                )
            )
        }

        viewModelScope.launch {
            try {
                val direction = openRouterDirectorService.directEpisodeWithOpenRouter(
                    apiKey = apiKey,
                    scriptText = scriptText,
                    totalAudioDurationSec = totalAudioSec,
                    customRigs = snapshot.customRigs,
                    onProgress = { label ->
                        _uiState.update { s ->
                            s.copy(
                                aiState = AiDirectorState.Generating(
                                    charsReceived = scriptText.length,
                                    stageLabel = label
                                )
                            )
                        }
                    }
                )

                val aligned = withContext(Dispatchers.Default) {
                    VoiceScriptAlignerEngine.alignOpenRouterDirectedBeats(
                        beats = direction.beats,
                        track = track,
                        modelUsed = direction.modelUsed
                    )
                }

                val segments = VideoExporter.buildTimelineSegments(aligned.episode)
                val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                cameraFxEngine.trigger(firstCue, 0f)
                originalUntouchedEpisode = aligned.episode
                val durStr = String.format(
                    "%02d:%02d",
                    (aligned.totalDurationMs / 1000L) / 60L,
                    (aligned.totalDurationMs / 1000L) % 60L
                )
                val hasAudio = track != null

                _uiState.update {
                    it.copy(
                        isUsingUploadedAudio = hasAudio,
                        isUsingTimelineJson = false,
                        ttsEnabled = false,
                        sfxEnabled = true,
                        episode = aligned.episode,
                        timelineSegments = segments,
                        detectedBuildPauseCount = aligned.detectedPauseCount,
                        lastBuildSnappedCount = aligned.snappedBoundaryCount,
                        syncOffsetMs = 0L,
                        isDirectingWithOpenRouter = false,
                        isBuildingVoiceScriptSync = false,
                        voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                            syncModeLabel = "OpenRouter AI Director (${aligned.sceneCount} Locked Scenes)",
                            hybridScriptActive = true
                        ),
                        playheadMs = 0L,
                        activeSceneIndex = 0,
                        activeLineIndex = 0,
                        activeCameraCue = firstCue,
                        fxTriggerTick = it.fxTriggerTick + 1,
                        exportState = ExportUiState(),
                        aiState = AiDirectorState.Success(
                            if (hasAudio) {
                                "OpenRouter Directed ${aligned.sceneCount} Locked Scenes (${aligned.lineCount} lines • $durStr) — snapped ${aligned.snappedBoundaryCount} cuts to audio pauses!"
                            } else {
                                "OpenRouter Directed ${aligned.sceneCount} Locked Scenes (${aligned.lineCount} lines • $durStr) via ${direction.modelUsed}!"
                            }
                        ),
                        toastMessage = if (autoExportAfterSync) {
                            "OpenRouter Directed $durStr (${aligned.sceneCount} scenes) — exporting clean 16:9 video!"
                        } else {
                            "OpenRouter Directed ${aligned.sceneCount} locked scenes ($durStr)!"
                        }
                    )
                }
                regenerateThumbnail()

                if (autoExportAfterSync) {
                    exportEpisodeVideo()
                } else {
                    startPlayback()
                }
            } catch (authErr: OpenRouterDirectorService.OpenRouterAuthException) {
                Log.w(TAG, "OpenRouter authentication failed: ${authErr.message}")
                val msg = authErr.localizedMessage ?: "Invalid OpenRouter API key. Please check AI Director Settings."
                _uiState.update {
                    it.copy(
                        isDirectingWithOpenRouter = false,
                        isBuildingVoiceScriptSync = false,
                        showAiDirectorSettings = true,
                        aiState = AiDirectorState.Error(msg),
                        toastMessage = msg
                    )
                }
            } catch (e: Exception) {
                // Free models rate-limited or unavailable -> seamlessly fall back to built-in Offline Sync parser
                Log.w(TAG, "OpenRouter free models unavailable (${e.message}); falling back to built-in Offline Sync")
                runCatching {
                    val offlineAligned = withContext(Dispatchers.Default) {
                        VoiceScriptAlignerEngine.alignVoiceoverWithScript(
                            track = track,
                            rawScript = scriptText,
                            customRigs = snapshot.customRigs
                        )
                    }
                    val segments = VideoExporter.buildTimelineSegments(offlineAligned.episode)
                    val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                    cameraFxEngine.trigger(firstCue, 0f)
                    originalUntouchedEpisode = offlineAligned.episode
                    val durStr = String.format(
                        "%02d:%02d",
                        (offlineAligned.totalDurationMs / 1000L) / 60L,
                        (offlineAligned.totalDurationMs / 1000L) % 60L
                    )
                    val hasAudio = track != null

                    _uiState.update {
                        it.copy(
                            isUsingUploadedAudio = hasAudio,
                            isUsingTimelineJson = false,
                            ttsEnabled = false,
                            sfxEnabled = true,
                            episode = offlineAligned.episode,
                            timelineSegments = segments,
                            detectedBuildPauseCount = offlineAligned.detectedPauseCount,
                            lastBuildSnappedCount = offlineAligned.snappedBoundaryCount,
                            syncOffsetMs = 0L,
                            isDirectingWithOpenRouter = false,
                            isBuildingVoiceScriptSync = false,
                            voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                                syncModeLabel = "Offline Sync Fallback (${offlineAligned.sceneCount} Locked Scenes • ${offlineAligned.inlineTagCount} Tags)",
                                hybridScriptActive = true
                            ),
                            playheadMs = 0L,
                            activeSceneIndex = 0,
                            activeLineIndex = 0,
                            activeCameraCue = firstCue,
                            fxTriggerTick = it.fxTriggerTick + 1,
                            exportState = ExportUiState(),
                            aiState = AiDirectorState.Success(
                                "Free models busy — auto-synced offline (${offlineAligned.sceneCount} locked scenes • ${offlineAligned.lineCount} lines • ${offlineAligned.inlineTagCount} tags • $durStr)!"
                            ),
                            toastMessage = "Free models busy — auto-synced offline with your script tags!"
                        )
                    }
                    regenerateThumbnail()
                    if (autoExportAfterSync) {
                        exportEpisodeVideo()
                    } else {
                        startPlayback()
                    }
                }.onFailure { fallbackErr ->
                    Log.e(TAG, "Offline Sync fallback also failed", fallbackErr)
                    val msg = fallbackErr.localizedMessage ?: "Could not parse script for Offline Sync."
                    _uiState.update {
                        it.copy(
                            isDirectingWithOpenRouter = false,
                            isBuildingVoiceScriptSync = false,
                            aiState = AiDirectorState.Error(msg),
                            toastMessage = msg
                        )
                    }
                }
            }
        }
    }

    /**
     * Imports `episode_timeline.json` (generated by `panchayat_voice_gen.py` via edge-tts),
     * wiping demo scenes immediately and locking exact `start_sec`, `end_sec`, `speaker`, `bg`, `light`, and `text`
     * 1-to-1 with the audio Master Clock.
     */
    fun importEpisodeTimelineJson(rawJson: String, fileName: String) {
        pausePlayback()
        audioEngine.stopSpeech()
        viewModelScope.launch {
            try {
                val snapshot = _uiState.value
                val parsed = withContext(Dispatchers.Default) {
                    EdgeTtsTimelineBridge.parseEpisodeTimelineJson(
                        rawJson = rawJson,
                        fileName = fileName,
                        customRigs = snapshot.customRigs,
                        voiceoverTrack = snapshot.voiceoverTrack
                    )
                }
                val segments = VideoExporter.buildTimelineSegments(parsed.episode)
                val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                cameraFxEngine.trigger(firstCue, 0f)
                originalUntouchedEpisode = parsed.episode
                val hasAudio = snapshot.voiceoverTrack != null
                val durStr = String.format("%02d:%02d", parsed.totalDurationSec.toLong() / 60L, parsed.totalDurationSec.toLong() % 60L)

                _uiState.update {
                    val cleanTitle = cleanEpisodeTitleForDisplay(parsed.episode.title)
                    it.copy(
                        inputMode = snapshot.inputMode,
                        isUsingTimelineJson = true,
                        timelineJsonFileName = fileName,
                        timelineJsonRaw = rawJson,
                        timelineJsonSceneCount = parsed.sceneCount,
                        timelineJsonLineCount = parsed.lineCount,
                        isUsingUploadedAudio = hasAudio,
                        ttsEnabled = false,
                        episode = parsed.episode.copy(
                            youtubeMetadata = it.youtubeTemplate.applyToMetadata(parsed.episode.youtubeMetadata, cleanTitle)
                        ),
                        timelineSegments = segments,
                        youtubeEpisodeMainTitle = cleanTitle,
                        thumbnailTitle = "",
                        voiceSpeakerMapping = it.voiceSpeakerMapping.copy(
                            syncModeLabel = if (hasAudio) {
                                "edge-tts Timeline JSON + Voice MP3 (1-to-1)"
                            } else {
                                "edge-tts Timeline JSON (${parsed.sceneCount} Locked Scenes)"
                            }
                        ),
                        playheadMs = 0L,
                        activeSceneIndex = 0,
                        activeLineIndex = 0,
                        activeCameraCue = firstCue,
                        fxTriggerTick = it.fxTriggerTick + 1,
                        exportState = ExportUiState(),
                        aiState = AiDirectorState.Success(
                            if (hasAudio) {
                                "1-to-1 Synced: $fileName + ${snapshot.voiceoverTrack?.fileName} ($durStr) • ${parsed.sceneCount} Locked Scenes (${parsed.lineCount} lines)"
                            } else {
                                "Loaded $fileName ($durStr • ${parsed.sceneCount} Locked Scenes, ${parsed.lineCount} lines) — upload episode_voice.mp3 to sync voice!"
                            }
                        ),
                        toastMessage = if (hasAudio) {
                            "Timeline JSON synced 1-to-1 with ${snapshot.voiceoverTrack?.fileName}!"
                        } else {
                            "Loaded ${parsed.lineCount} exact lines from $fileName — now upload episode_voice.mp3!"
                        }
                    )
                }
                regenerateThumbnail()
                if (hasAudio) {
                    startPlayback()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse episode_timeline.json", e)
                _uiState.update {
                    it.copy(
                        aiState = AiDirectorState.Error("Invalid episode_timeline.json: ${e.localizedMessage ?: "Check JSON format"}"),
                        toastMessage = "Could not parse $fileName"
                    )
                }
            }
        }
    }

    fun clearTimelineJson() {
        pausePlayback()
        val hasAudio = _uiState.value.voiceoverTrack != null
        _uiState.update {
            it.copy(
                isUsingTimelineJson = false,
                timelineJsonFileName = null,
                timelineJsonRaw = null,
                timelineJsonSceneCount = 0,
                timelineJsonLineCount = 0
            )
        }
        if (hasAudio) {
            resyncUploadedAudioOffline(toast = "Cleared Timeline JSON — switched to Offline F0 Pitch Sync")
        } else {
            val emptyEp = SampleEpisodeRepository.createEmptyEpisode()
            cameraFxEngine.trigger(CameraCue.WIDE_TWO_SHOT, 0f)
            originalUntouchedEpisode = null
            _uiState.update {
                it.copy(
                    episode = emptyEp,
                    timelineSegments = emptyList(),
                    playheadMs = 0L,
                    isPreviewingIntroOnEmptyStage = false,
                    activeSceneIndex = 0,
                    activeLineIndex = 0,
                    activeCameraCue = CameraCue.WIDE_TWO_SHOT,
                    ttsEnabled = false,
                    aiState = AiDirectorState.Idle,
                    toastMessage = "Cleared Timeline JSON"
                )
            }
            regenerateThumbnail()
        }
    }

    fun getEdgeTtsFormattedScript(): String {
        val state = _uiState.value
        return EdgeTtsTimelineBridge.formatEpisodeForEdgeTts(
            episode = state.episode,
            customRigs = state.customRigs,
            storyPrompt = state.storyPrompt
        )
    }

    suspend fun exportEdgeTtsScriptFile(): File = withContext(Dispatchers.IO) {
        val state = _uiState.value
        val script = getEdgeTtsFormattedScript()
        EdgeTtsTimelineBridge.saveEdgeTtsScriptFile(
            context = getApplication(),
            scriptText = script,
            episodeTitle = state.episode.title
        )
    }

    fun notifyToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    /**
     * Voice Speaker Mapper action: reassigns Voice 1 / Voice 2 / Voice 3 to any of the 50 characters
     * and immediately rebuilds the offline pitch-synced timeline in < 20ms (zero AI calls)!
     */
    fun reassignVoiceCluster(cluster: VoiceCluster, characterId: String) {
        val current = _uiState.value
        val updatedMapping = when (cluster) {
            VoiceCluster.VOICE_A -> current.voiceSpeakerMapping.copy(voiceACharId = characterId)
            VoiceCluster.VOICE_B -> current.voiceSpeakerMapping.copy(voiceBCharId = characterId)
            VoiceCluster.VOICE_C -> current.voiceSpeakerMapping.copy(voiceCCharId = characterId)
        }
        val charName = CharacterCatalog.findById(characterId, current.customRigs).name
        _uiState.update { it.copy(voiceSpeakerMapping = updatedMapping) }

        val track = current.voiceoverTrack
        if (track != null) {
            resyncUploadedAudioOffline(customMapping = updatedMapping, toast = "${cluster.label} mapped to $charName")
        } else {
            _uiState.update { it.copy(toastMessage = "${cluster.label} preset set to $charName") }
        }
    }

    fun toggleHybridScriptSync() {
        val next = !_uiState.value.hybridScriptSyncEnabled
        _uiState.update { it.copy(hybridScriptSyncEnabled = next) }
        if (_uiState.value.voiceoverTrack != null) {
            resyncUploadedAudioOffline(
                toast = if (next) "Hybrid Script + Audio Sync enabled" else "Switched to Audio-Only Smart Mode (8–12 turns/Act)"
            )
        }
    }

    fun resyncUploadedAudioOffline(
        customMapping: VoiceSpeakerMapping? = null,
        toast: String? = null
    ) {
        val state = _uiState.value
        val track = state.voiceoverTrack ?: return
        pausePlayback()
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                OfflineAudioStorySyncEngine.synchronizeOffline(
                    track = track,
                    scriptText = state.storyPrompt,
                    useHybridScriptIfPresent = state.hybridScriptSyncEnabled,
                    currentMapping = customMapping ?: state.voiceSpeakerMapping
                )
            }
            val segments = VideoExporter.buildTimelineSegments(result.episode)
            val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
            cameraFxEngine.trigger(firstCue, 0f)
            val durStr = String.format("%02d:%02d", (track.durationMs / 1000L) / 60L, (track.durationMs / 1000L) % 60L)

            _uiState.update {
                it.copy(
                    episode = result.episode,
                    timelineSegments = segments,
                    voiceSpeakerMapping = result.voiceMapping,
                    playheadMs = 0L,
                    activeSceneIndex = 0,
                    activeLineIndex = 0,
                    activeCameraCue = firstCue,
                    fxTriggerTick = it.fxTriggerTick + 1,
                    aiState = AiDirectorState.Success(
                        "100% Offline Sync ($durStr) • ${result.voiceMapping.syncModeLabel} • Median F0: ${result.voiceMapping.medianPitchHz.toInt()} Hz"
                    ),
                    toastMessage = toast ?: "Re-synced offline: ${result.episode.scenes.size} locked scenes"
                )
            }
            regenerateThumbnail()
        }
    }

    fun clearUploadedAudio() {
        pausePlayback()
        val preservedMode = _uiState.value.inputMode
        val emptyEp = SampleEpisodeRepository.createEmptyEpisode()
        cameraFxEngine.trigger(CameraCue.WIDE_TWO_SHOT, 0f)
        originalUntouchedEpisode = null
        _uiState.update {
            it.copy(
                inputMode = preservedMode,
                productionPackActive = false,
                isUsingUploadedAudio = false,
                isUsingTimelineJson = false,
                timelineJsonFileName = null,
                timelineJsonRaw = null,
                timelineJsonSceneCount = 0,
                timelineJsonLineCount = 0,
                ttsEnabled = false,
                isPreviewingIntroOnEmptyStage = false,
                isPreviewingOutroOnEmptyStage = false,
                voiceoverTrack = null,
                voiceSpeakerMapping = VoiceSpeakerMapping(),
                episode = emptyEp,
                timelineSegments = emptyList(),
                hasOriginalSnapshotToReset = false,
                auditSuggestions = emptyList(),
                hasRunAuditCheck = false,
                playheadMs = 0L,
                syncOffsetMs = 0L,
                activeSceneIndex = 0,
                activeLineIndex = 0,
                activeCameraCue = CameraCue.WIDE_TWO_SHOT,
                fxTriggerTick = it.fxTriggerTick + 1,
                aiState = AiDirectorState.Idle,
                exportState = ExportUiState(),
                isProjectRestored = false,
                toastMessage = "Cleared uploaded voiceover — ready for new media"
            )
        }
        regenerateThumbnail()
        refreshOutroMusicClipAsync()
        scheduleAutoSave(immediate = true)
    }

    private data class PreparedAudioResult(
        val track: VoiceoverTrack,
        val bytes: ByteArray,
        val syncResult: OfflineAudioStorySyncEngine.OfflineSyncResult
    )

    // --- Comedy SFX & Camera FX Bundle ZIP Importer ---

    fun importSfxCameraBundleZip(uri: Uri) {
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    audioEngine.importSfxCameraBundleZip(uri)
                }
                cameraFxEngine.loadPresets(getApplication())
                _uiState.update {
                    it.copy(
                        bundleImportStatus = "Imported $count SFX/CameraFX bundle files (.wav & presets)",
                        toastMessage = "SFX & CameraFX Bundle loaded ($count files)!"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Bundle ZIP import failed", e)
                _uiState.update {
                    it.copy(
                        bundleImportStatus = "Bundle import failed: ${e.localizedMessage}",
                        toastMessage = "Could not import bundle ZIP"
                    )
                }
            }
        }
    }

    // --- Asset Browser & Scene Live Editing ---

    fun selectAssetCategory(category: AssetCategory) {
        _uiState.update { it.copy(selectedAssetCategory = category) }
    }

    fun updateAssetSearch(query: String) {
        _uiState.update { it.copy(assetSearchQuery = query) }
    }

    fun applyBackgroundToCurrentScene(backgroundId: String) {
        val bgName = AssetRegistry.backgrounds.firstOrNull { it.id == backgroundId }?.name ?: backgroundId
        updateActiveScene { scene ->
            scene.copy(
                backgroundId = backgroundId,
                backgroundLocked = true
            )
        }
        regenerateThumbnail()
        _uiState.update { it.copy(toastMessage = "Locked scene background: $bgName") }
        scheduleAutoSave()
    }

    fun toggleSceneBackgroundLock() {
        updateActiveScene { scene ->
            scene.copy(backgroundLocked = !scene.backgroundLocked)
        }
        scheduleAutoSave()
    }

    /**
     * Cast & Scene Editor: assigns Left character on stage while strictly enforcing leftCharacter.id != rightCharacter.id!
     * If user selects the current Right character, cleanly swaps Left and Right so duplicates can never occur.
     */
    fun setSceneLeftCharacter(newLeftId: String) {
        updateActiveScene { scene ->
            val currentLeft = scene.charactersPresent.minByOrNull { it.xNorm }
            val currentRight = scene.charactersPresent.maxByOrNull { it.xNorm }
                ?.takeIf { it != currentLeft }
            val oldLeftId = currentLeft?.characterId ?: "pradhan_ji"
            val oldRightId = currentRight?.characterId
                ?: if (oldLeftId.equals("pradhan_ji", true)) "sachiv_ji" else "pradhan_ji"

            if (newLeftId.equals(oldRightId, ignoreCase = true)) {
                return@updateActiveScene swapCastInsideScene(scene, oldLeftId, oldRightId)
            }

            val updatedPlacements = listOf(
                SceneCharacterPlacement(
                    characterId = newLeftId,
                    xNorm = 0.27f,
                    facingRight = true,
                    propId = currentLeft?.propId
                ),
                SceneCharacterPlacement(
                    characterId = oldRightId,
                    xNorm = 0.73f,
                    facingRight = false,
                    propId = currentRight?.propId
                )
            )
            val updatedLines = scene.dialogueLines.map { line ->
                line.copy(
                    speakerId = if (line.speakerId.equals(oldLeftId, true)) newLeftId else line.speakerId,
                    reactionTargetId = if (line.reactionTargetId.equals(oldLeftId, true)) newLeftId else line.reactionTargetId
                )
            }
            scene.copy(charactersPresent = updatedPlacements, dialogueLines = updatedLines)
        }
        regenerateThumbnail()
        scheduleAutoSave()
    }

    /**
     * Cast & Scene Editor: assigns Right character on stage while strictly enforcing leftCharacter.id != rightCharacter.id!
     */
    fun setSceneRightCharacter(newRightId: String) {
        updateActiveScene { scene ->
            val currentLeft = scene.charactersPresent.minByOrNull { it.xNorm }
            val currentRight = scene.charactersPresent.maxByOrNull { it.xNorm }
                ?.takeIf { it != currentLeft }
            val oldLeftId = currentLeft?.characterId ?: "pradhan_ji"
            val oldRightId = currentRight?.characterId
                ?: if (oldLeftId.equals("pradhan_ji", true)) "sachiv_ji" else "pradhan_ji"

            if (newRightId.equals(oldLeftId, ignoreCase = true)) {
                return@updateActiveScene swapCastInsideScene(scene, oldLeftId, oldRightId)
            }

            val updatedPlacements = listOf(
                SceneCharacterPlacement(
                    characterId = oldLeftId,
                    xNorm = 0.27f,
                    facingRight = true,
                    propId = currentLeft?.propId
                ),
                SceneCharacterPlacement(
                    characterId = newRightId,
                    xNorm = 0.73f,
                    facingRight = false,
                    propId = currentRight?.propId
                )
            )
            val updatedLines = scene.dialogueLines.map { line ->
                line.copy(
                    speakerId = if (line.speakerId.equals(oldRightId, true)) newRightId else line.speakerId,
                    reactionTargetId = if (line.reactionTargetId.equals(oldRightId, true)) newRightId else line.reactionTargetId
                )
            }
            scene.copy(charactersPresent = updatedPlacements, dialogueLines = updatedLines)
        }
        regenerateThumbnail()
        scheduleAutoSave()
    }

    fun swapSceneLeftRightCharacters() {
        updateActiveScene { scene ->
            val currentLeft = scene.charactersPresent.minByOrNull { it.xNorm } ?: return@updateActiveScene scene
            val currentRight = scene.charactersPresent.maxByOrNull { it.xNorm }
                ?.takeIf { it != currentLeft } ?: return@updateActiveScene scene
            swapCastInsideScene(scene, currentLeft.characterId, currentRight.characterId)
        }
        regenerateThumbnail()
        _uiState.update { it.copy(toastMessage = "Swapped Left & Right cast positions") }
        scheduleAutoSave()
    }

    private fun swapCastInsideScene(scene: ComedyScene, oldLeftId: String, oldRightId: String): ComedyScene {
        val leftProp = scene.charactersPresent.firstOrNull { it.characterId.equals(oldLeftId, true) }?.propId
        val rightProp = scene.charactersPresent.firstOrNull { it.characterId.equals(oldRightId, true) }?.propId
        val swappedPlacements = listOf(
            SceneCharacterPlacement(characterId = oldRightId, xNorm = 0.27f, facingRight = true, propId = rightProp),
            SceneCharacterPlacement(characterId = oldLeftId, xNorm = 0.73f, facingRight = false, propId = leftProp)
        )
        val swappedLines = scene.dialogueLines.map { line ->
            val nextCue = when (line.cameraCue) {
                CameraCue.ZOOM_LEFT_SPEAKER -> CameraCue.ZOOM_RIGHT_SPEAKER
                CameraCue.ZOOM_RIGHT_SPEAKER -> CameraCue.ZOOM_LEFT_SPEAKER
                else -> line.cameraCue
            }
            line.copy(cameraCue = nextCue)
        }
        return scene.copy(charactersPresent = swappedPlacements, dialogueLines = swappedLines)
    }

    fun applyLightingToCurrentScene(lighting: LightingMode) {
        updateActiveScene {
            val autoWeather = when (lighting) {
                LightingMode.RAIN -> "rain"
                LightingMode.NIGHT -> "fireflies"
                else -> if (it.weatherEffect == "rain") "none" else it.weatherEffect
            }
            it.copy(lighting = lighting, weatherEffect = autoWeather)
        }
        regenerateThumbnail()
        scheduleAutoSave()
    }

    fun applyEffectToCurrentScene(effectId: String) {
        when (effectId) {
            "rain", "fireflies", "dust" -> {
                updateActiveScene { it.copy(weatherEffect = if (it.weatherEffect == effectId) "none" else effectId) }
                _uiState.update { it.copy(toastMessage = "Weather FX updated: $effectId") }
            }
            else -> {
                triggerLiveCameraFx(CameraCue.fromString(effectId))
            }
        }
    }

    fun applyPropToActiveSpeaker(propId: String) {
        val cleanId = CustomAssetRepository.normalizeAssetId(propId).ifBlank { propId }
        val customReg = _uiState.value.customAssets.firstOrNull { it.assetId.equals(cleanId, ignoreCase = true) }
        if (customReg?.assetCategoryTag == "bg") {
            applyBackgroundToCurrentScene(customReg.assetId)
            return
        }
        val isStageElement = StoryPropEngine.StageStoryElement.entries.any { it.matches(cleanId) } ||
            (customReg != null && customReg.assetCategoryTag != "prop")

        if (isStageElement) {
            toggleStageObjectOnActiveLine(cleanId)
        } else {
            val currentlyAttached = _uiState.value.activeLine?.propId.equals(propId, ignoreCase = true)
            updateActiveLine { line ->
                line.copy(propId = if (currentlyAttached) null else propId)
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (currentlyAttached) {
                        "Removed hand prop '$propId'"
                    } else {
                        "Attached hand prop '$propId' to active speaker"
                    }
                )
            }
        }
    }

    fun toggleStageObjectOnActiveLine(assetId: String) {
        val normalized = CustomAssetRepository.normalizeAssetId(assetId).ifBlank { assetId }
        val line = _uiState.value.activeLine
        val alreadyOnLine = line?.stageObjects?.any { it.equals(normalized, ignoreCase = true) } == true
        updateActiveLine { current ->
            val updatedList = if (alreadyOnLine) {
                current.stageObjects.filterNot { it.equals(normalized, ignoreCase = true) }
            } else {
                (current.stageObjects + normalized).distinct()
            }
            current.copy(stageObjects = updatedList)
        }
        _uiState.update {
            it.copy(
                toastMessage = if (alreadyOnLine) {
                    "Removed '$normalized' from current cue"
                } else {
                    "Added stage object '$normalized' to current cue"
                }
            )
        }
    }

    // --- Custom PNG / SVG Stage Asset Importer ---

    fun updatePendingCustomAssetId(assetId: String) {
        _uiState.update { it.copy(pendingCustomAssetId = assetId, pendingCustomCategoryTag = "stage_object") }
    }

    fun updatePendingCustomMotionPreset(preset: CustomAssetMotionPreset) {
        _uiState.update { it.copy(pendingCustomMotionPreset = preset) }
    }

    fun prepareCustomOverrideUpload(assetId: String, categoryTag: String) {
        val cleanId = CustomAssetRepository.normalizeAssetId(assetId).ifBlank { assetId.trim() }
        val defaultMotion = when {
            categoryTag == "bg" || categoryTag == "prop" || categoryTag == "bg_character" -> CustomAssetMotionPreset.STATIC
            cleanId in setOf("flying_drone", "crow_flock", "flying_birds", "falling_petals", "wedding_lights") ->
                CustomAssetMotionPreset.HOVER_SKY
            else -> CustomAssetMotionPreset.STATIC
        }
        _uiState.update {
            it.copy(
                pendingCustomAssetId = cleanId,
                pendingCustomCategoryTag = categoryTag,
                pendingCustomMotionPreset = defaultMotion
            )
        }
    }

    fun importCustomStageAsset(uri: Uri, fileName: String) {
        val state = _uiState.value
        val requestedId = state.pendingCustomAssetId
        val preset = state.pendingCustomMotionPreset
        val categoryTag = state.pendingCustomCategoryTag
        viewModelScope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    customAssetRepository.importCustomAsset(
                        uri = uri,
                        fileName = fileName,
                        requestedAssetId = requestedId,
                        motionPreset = preset,
                        requestedCategoryTag = categoryTag
                    )
                }
                _uiState.update { s ->
                    val updatedList = listOf(imported) + s.customAssets.filterNot { it.assetId == imported.assetId }
                    s.copy(
                        customAssets = updatedList,
                        pendingCustomAssetId = "",
                        pendingCustomCategoryTag = "stage_object",
                        customAssetImportStatus = "Saved '${imported.assetId}' (${if (imported.isSvg) "SVG" else "PNG"} • ${imported.motionPreset.label})",
                        fxTriggerTick = s.fxTriggerTick + 1,
                        toastMessage = "Custom override '${imported.assetId}' applied live on stage!"
                    )
                }
                regenerateThumbnail()
            } catch (e: Exception) {
                Log.e(TAG, "Custom PNG/SVG import failed", e)
                _uiState.update {
                    it.copy(
                        customAssetImportStatus = "Import failed: ${e.localizedMessage ?: "Unsupported file"}",
                        toastMessage = "Could not import asset: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun updateCustomAssetMotionPreset(assetId: String, preset: CustomAssetMotionPreset) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                customAssetRepository.updateMotionPreset(assetId, preset)
            } ?: return@launch
            _uiState.update { s ->
                s.copy(
                    customAssets = s.customAssets.map { if (it.assetId == updated.assetId) updated else it },
                    fxTriggerTick = s.fxTriggerTick + 1,
                    toastMessage = "'${updated.assetId}' motion set to ${preset.label}"
                )
            }
        }
    }

    fun removeCustomStageAsset(assetId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                customAssetRepository.removeCustomAsset(assetId)
            }
            _uiState.update { s ->
                s.copy(
                    customAssets = s.customAssets.filterNot { it.assetId == assetId },
                    fxTriggerTick = s.fxTriggerTick + 1,
                    toastMessage = "Restored built-in asset / removed custom '$assetId'"
                )
            }
            regenerateThumbnail()
        }
    }

    suspend fun exportLearnedAssetsLibraryFile(): File = withContext(Dispatchers.IO) {
        customAssetRepository.exportLearnedAssetsJsonFile()
    }

    fun setStageRenderMode(mode: StageRenderMode) {
        _uiState.update { s ->
            s.copy(
                stageRenderMode = mode,
                fxTriggerTick = s.fxTriggerTick + 1,
                toastMessage = "Stage Engine: ${mode.label}"
            )
        }
        scheduleAutoSave()
    }

    fun setStageAspectPreset(preset: StageAspectPreset) {
        _uiState.update { s ->
            if (s.stageAspectPreset == preset) return
            s.copy(
                stageAspectPreset = preset,
                fxTriggerTick = s.fxTriggerTick + 1,
                toastMessage = "Stage Aspect: ${preset.label}"
            )
        }
        scheduleAutoSave()
    }

    fun toggleStageAspectPreset() {
        val next = _uiState.value.stageAspectPreset.toggled()
        setStageAspectPreset(next)
    }

    fun toggleAutoBuildOnJsonLoad(enabled: Boolean) {
        _uiState.update {
            it.copy(
                autoBuildOnJsonLoad = enabled,
                toastMessage = if (enabled) "Auto-Build on JSON Load enabled" else "Auto-Build on JSON Load paused"
            )
        }
        if (enabled && _uiState.value.missingAssetSpecs.isNotEmpty()) {
            autoBuildMissingAssetsNow()
        }
    }

    fun autoBuildMissingAssetsNow() {
        val ep = _uiState.value.episode
        if (ep.scenes.isEmpty() || autoBuildJob?.isActive == true) return
        autoBuildJob = viewModelScope.launch {
            autoDesignMissingAssetsForEpisode(ep)
        }
    }

    fun regenerateAssetWithAi(assetId: String, displayName: String, categoryTag: String) {
        val state = _uiState.value
        val norm = CustomAssetRepository.normalizeAssetId(assetId).ifBlank { return }
        if (state.regeneratingAssetId != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    regeneratingAssetId = norm,
                    autoAssetDesignStatus = "Regenerating 2.5D blueprint for $displayName..."
                )
            }
            val resolvedDisplayName = displayName.ifBlank { norm.replace('_', ' ') }
            val result = AutoAssetDesigner.regenerateSingleAssetWithAi(
                assetId = norm,
                displayName = resolvedDisplayName,
                categoryTag = categoryTag,
                openRouterApiKey = state.openRouterApiKey,
                repository = customAssetRepository,
                openRouterService = openRouterDirectorService
            )
            val updatedAsset = result?.first
            if (updatedAsset != null) {
                val sourceTag = if (result.second) "OpenRouter 2.5D AI" else "Procedural 2.5D"
                _uiState.update { s ->
                    val merged = listOf(updatedAsset) + s.customAssets.filterNot { it.assetId == updatedAsset.assetId }
                    s.copy(
                        customAssets = merged,
                        regeneratingAssetId = null,
                        autoAssetDesignStatus = "Regenerated '${updatedAsset.assetId}' ($sourceTag)",
                        fxTriggerTick = s.fxTriggerTick + 1,
                        toastMessage = "Regenerated '${updatedAsset.assetId}'!"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        regeneratingAssetId = null,
                        autoAssetDesignStatus = "Could not regenerate '$norm'"
                    )
                }
            }
        }
    }

    fun importVillagePackJson(rawJson: String, fileName: String) {
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    villagePackRepository.importAndPersistPackJson(rawJson)
                }
                val s = _uiState.value
                val missing = withContext(Dispatchers.Default) {
                    AutoAssetDesigner.findMissingAssetSpecs(s.episode, s.customAssets, s.customRigs)
                }
                _uiState.update { cur ->
                    cur.copy(
                        villagePackAssets = result.assets,
                        villagePackBackgrounds = result.backgrounds,
                        missingAssetSpecs = missing,
                        villagePackImportStatus = "Imported ${result.assets.size} 3D assets & ${result.backgrounds.size} village zones from $fileName",
                        fxTriggerTick = cur.fxTriggerTick + 1,
                        toastMessage = "3D Village Pack loaded (${result.assets.size} assets offline)!"
                    )
                }
                regenerateThumbnail()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        villagePackImportStatus = "Import failed: ${e.localizedMessage ?: "Invalid JSON"}",
                        toastMessage = "Village Pack import failed: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun clearVillagePack() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { villagePackRepository.clearPack() }
            val s = _uiState.value
            val missing = withContext(Dispatchers.Default) {
                AutoAssetDesigner.findMissingAssetSpecs(s.episode, s.customAssets, s.customRigs)
            }
            _uiState.update { cur ->
                cur.copy(
                    villagePackAssets = emptyList(),
                    villagePackBackgrounds = emptyList(),
                    missingAssetSpecs = missing,
                    villagePackImportStatus = "Cleared saved 3D Village Pack",
                    fxTriggerTick = cur.fxTriggerTick + 1,
                    toastMessage = "Cleared 3D Village Pack"
                )
            }
            regenerateThumbnail()
        }
    }

    private suspend fun autoDesignMissingAssetsForEpisode(episode: ComedyEpisode) {
        val snapshot = _uiState.value
        val missing = AutoAssetDesigner.findMissingAssetSpecs(episode, snapshot.customAssets, snapshot.customRigs)
        if (missing.isEmpty()) {
            _uiState.update { it.copy(missingAssetSpecs = emptyList(), isAutoDesigningAssets = false) }
            return
        }

        _uiState.update {
            it.copy(
                isAutoDesigningAssets = true,
                autoAssetDesignStatus = "Auto-Building ${missing.size} story asset(s)..."
            )
        }

        val summary = AutoAssetDesigner.designAndSaveMissingAssets(
            specs = missing,
            openRouterApiKey = snapshot.openRouterApiKey,
            repository = customAssetRepository,
            openRouterService = openRouterDirectorService,
            onProgress = { progressLabel ->
                _uiState.update { it.copy(autoAssetDesignStatus = progressLabel) }
            }
        )

        if (summary.newlyDesigned.isNotEmpty()) {
            val newlyById = summary.newlyDesigned.associateBy { it.assetId }
            val sourceNote = when {
                summary.aiCount > 0 && summary.offlineCount > 0 ->
                    "${summary.aiCount} OpenRouter 2.5D + ${summary.offlineCount} Procedural 2.5D"
                summary.aiCount > 0 -> "${summary.aiCount} OpenRouter 2.5D"
                else -> "${summary.offlineCount} Procedural 2.5D"
            }
            _uiState.update { s ->
                val merged = summary.newlyDesigned + s.customAssets.filterNot { newlyById.containsKey(it.assetId) }
                val remaining = AutoAssetDesigner.findMissingAssetSpecs(s.episode, merged, s.customRigs)
                s.copy(
                    customAssets = merged,
                    missingAssetSpecs = remaining,
                    isAutoDesigningAssets = false,
                    autoAssetDesignStatus = "Built ${summary.newlyDesigned.size} 2.5D/3D asset(s) ($sourceNote)",
                    fxTriggerTick = s.fxTriggerTick + 1,
                    toastMessage = "Built ${summary.newlyDesigned.size} story asset(s)!"
                )
            }
        } else {
            _uiState.update {
                it.copy(isAutoDesigningAssets = false, autoAssetDesignStatus = null)
            }
        }
    }

    fun previewSfx(sfxId: String) {
        audioEngine.playComedySfx(sfxId)
        updateActiveLine { it.copy(sfxId = sfxId) }
        _uiState.update { it.copy(toastMessage = "Playing & attached SFX: $sfxId") }
    }

    fun addOrSwapCharacterInScene(rig: CharacterRig) {
        updateActiveScene { scene ->
            val exists = scene.charactersPresent.any { it.characterId == rig.id }
            val updatedChars = if (exists) {
                scene.charactersPresent
            } else if (scene.charactersPresent.size < 4) {
                val nextX = listOf(0.22f, 0.48f, 0.72f, 0.85f)[scene.charactersPresent.size]
                scene.charactersPresent + SceneCharacterPlacement(
                    characterId = rig.id,
                    xNorm = nextX,
                    facingRight = nextX < 0.5f,
                    propId = null
                )
            } else {
                scene.charactersPresent.dropLast(1) + SceneCharacterPlacement(
                    characterId = rig.id,
                    xNorm = 0.80f,
                    facingRight = false,
                    propId = null
                )
            }
            scene.copy(charactersPresent = updatedChars)
        }
        _uiState.update { it.copy(toastMessage = "${rig.name} added to current scene") }
    }

    fun importChromaToonsRigJson(rawJson: String) {
        try {
            val rig = CharacterCatalog.parseChromaToonsRigJson(rawJson)
            _uiState.update {
                it.copy(
                    customRigs = listOf(rig) + it.customRigs.filterNot { existing -> existing.id == rig.id },
                    rigImportStatus = "Imported '${rig.name}' (modular 9-part rig)",
                    toastMessage = "Imported custom rig: ${rig.name}"
                )
            }
            addOrSwapCharacterInScene(rig)
        } catch (e: Exception) {
            _uiState.update {
                it.copy(rigImportStatus = "Invalid ChromaToons JSON: ${e.localizedMessage}")
            }
        }
    }

    private fun updateActiveScene(transform: (com.example.model.ComedyScene) -> com.example.model.ComedyScene) {
        _uiState.update { state ->
            val updatedScenes = state.episode.scenes.mapIndexed { idx, scene ->
                if (idx == state.activeSceneIndex) transform(scene) else scene
            }
            val updatedEpisode = state.episode.copy(scenes = updatedScenes)
            state.copy(
                episode = updatedEpisode,
                timelineSegments = VideoExporter.buildTimelineSegments(updatedEpisode),
                fxTriggerTick = state.fxTriggerTick + 1
            )
        }
    }

    private fun updateActiveLine(transform: (DialogueLine) -> DialogueLine) {
        updateActiveScene { scene ->
            val targetIdx = _uiState.value.activeLineIndex
            val updatedLines = scene.dialogueLines.mapIndexed { idx, line ->
                if (idx == targetIdx) transform(line) else line
            }
            scene.copy(dialogueLines = updatedLines)
        }
    }

    // --- Full-Length 1-Click MP4 Video Export & Fast 4K / 1080p Renderer ---

    fun setRenderQuality(preset: RenderQualityPreset) {
        _uiState.update { it.copy(selectedRenderQuality = preset) }
        scheduleAutoSave()
    }

    fun fastRenderVideo() {
        exportEpisodeVideo(qualityPreset = _uiState.value.selectedRenderQuality)
    }

    fun exportEpisodeVideo(qualityPreset: RenderQualityPreset = RenderQualityPreset.HD_720) {
        val initialState = _uiState.value
        if (initialState.exportState.isExporting) return
        if (initialState.episode.scenes.isEmpty() || initialState.isExtractingAudio) {
            _uiState.update { it.copy(toastMessage = "Please wait for audio analysis to finish before rendering.") }
            return
        }
        pausePlayback()

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportState = ExportUiState(
                        isExporting = true,
                        progress = 0.01f,
                        statusText = "Rendering ${qualityPreset.shortBadge}: 1% (00:00 elapsed)"
                    )
                )
            }
            try {
                val state = _uiState.value
                val useVoiceover = state.hasActiveVoiceover
                val result = VideoExporter.exportEpisodeToMp4(
                    context = getApplication(),
                    episode = state.episode,
                    customRigs = state.customRigs,
                    audioEngine = audioEngine,
                    sfxEnabled = state.sfxEnabled,
                    showSubtitles = state.showSubtitles,
                    introConfig = state.introConfig,
                    syncOffsetMs = state.syncOffsetMs,
                    voiceoverDurationMs = if (useVoiceover) state.voiceoverTrack?.durationMs else null,
                    voiceoverEnvelope = if (useVoiceover) state.voiceoverTrack?.amplitudeEnvelope else null,
                    lipSyncAnalysis = if (useVoiceover) state.voiceoverTrack?.lipSyncAnalysis else null,
                    audioFilePath = if (useVoiceover) state.voiceoverTrack?.localAudioFilePath else null,
                    customAssets = state.customAssets,
                    qualityPreset = qualityPreset,
                    stageRenderMode = state.stageRenderMode,
                    stageAspectPreset = state.stageAspectPreset,
                    viralFxConfig = state.viralFxConfig,
                    onStats = { sizeMb ->
                        _uiState.update {
                            it.copy(exportState = it.exportState.copy(currentFileSizeMb = sizeMb))
                        }
                    }
                ) { pct, label ->
                    _uiState.update {
                        it.copy(exportState = it.exportState.copy(progress = pct, statusText = label))
                    }
                }
                val sizeStr = String.format("%.1f", result.fileSizeMb)
                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            progress = 1f,
                            currentFileSizeMb = result.fileSizeMb,
                            statusText = "✅ Ready for 1-Click YouTube Auto-Upload ($sizeStr MB)",
                            lastExported = result
                        ),
                        pickedUploadVideoFile = null,
                        pickedUploadVideoName = null,
                        lastCloudinarySecureUrl = null,
                        toastMessage = "✅ Ready for 1-Click YouTube Auto-Upload ($sizeStr MB)"
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        exportState = it.exportState.copy(
                            isExporting = false,
                            progress = 0f,
                            statusText = "Render cancelled"
                        ),
                        toastMessage = "Video render cancelled"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "MP4 export failed", e)
                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            errorMessage = "Video render failed: ${e.localizedMessage ?: "Encoder unavailable"}"
                        )
                    )
                }
            }
        }
    }

    fun cancelExportVideo() {
        exportJob?.cancel()
        exportJob = null
    }

    fun dismissExportError() {
        _uiState.update { it.copy(exportState = it.exportState.copy(errorMessage = null)) }
    }

    // --- YouTube Automation Dashboard & Direct OAuth 2.0 Resumable Upload ---

    private fun estimateCompressedJpegSize(bitmap: Bitmap, maxBytes: Int = 1_800_000): Long {
        return runCatching {
            var size = 0L
            for (q in intArrayOf(92, 86, 80, 74, 66, 58, 50, 42)) {
                val baos = java.io.ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, q, baos)
                size = baos.size().toLong()
                if (size <= maxBytes) break
            }
            size
        }.getOrDefault(0L)
    }

    fun regenerateThumbnail() {
        _uiState.update { it.copy(driveThumbnailBitmap = null, driveThumbnailFileName = null) }
        viewModelScope.launch(Dispatchers.Default) {
            val state = _uiState.value
            val peak = StageCompositor.selectPeakDramaThumbnailCue(state.episode)
            val peakLabel = if (peak != null) {
                val sec = peak.timestampSec.toInt().coerceAtLeast(0)
                "${peak.reason} @ %02d:%02d".format(sec / 60, sec % 60)
            } else {
                "Phulera Stage Capture"
            }
            val bmp = StageCompositor.renderYouTubeThumbnailBitmap(
                episode = state.episode,
                customRigs = state.customRigs,
                thumbnailTitleOverride = state.resolvedThumbnailTitle,
                context = getApplication(),
                customAssets = state.customAssets,
                renderMode = state.stageRenderMode,
                viralFxConfig = state.viralFxConfig,
                introConfig = state.introConfig.copy(showChannelWatermark = false)
            )
            val jpgBytes = estimateCompressedJpegSize(bmp)
            _uiState.update {
                it.copy(
                    thumbnailBitmap = bmp,
                    thumbnailPeakSummary = peakLabel,
                    thumbnailFileSizeBytes = jpgBytes
                )
            }
        }
        scheduleAutoSave()
    }

    suspend fun saveThumbnailToFile(saveToGallery: Boolean = true): File? {
        val state = _uiState.value
        val resolvedTitle = state.resolvedThumbnailTitle
        val driveThumb = state.driveThumbnailBitmap?.takeIf { !it.isRecycled }
        val bmp = driveThumb ?: withContext(Dispatchers.Default) {
            StageCompositor.renderYouTubeThumbnailBitmap(
                episode = state.episode,
                customRigs = state.customRigs,
                thumbnailTitleOverride = resolvedTitle,
                context = getApplication(),
                customAssets = state.customAssets,
                renderMode = state.stageRenderMode,
                viralFxConfig = state.viralFxConfig,
                introConfig = state.introConfig.copy(showChannelWatermark = false)
            )
        }
        val saved = VideoExporter.saveThumbnailJpeg(
            context = getApplication(),
            bitmap = bmp,
            episodeTitle = resolvedTitle,
            maxBytes = 1_800_000,
            saveToGallery = saveToGallery
        )
        _uiState.update {
            it.copy(
                thumbnailBitmap = bmp,
                thumbnailFileSizeBytes = saved.length()
            )
        }
        return saved
    }

    fun regenerateViralSeoTags() {
        _uiState.update { s ->
            val cleanMain = s.youtubeEpisodeMainTitle.ifBlank { cleanEpisodeTitleForDisplay(s.episode.title) }
            val generated = ViralSeoTagEngine.buildViralSeoTags(
                episode = s.episode,
                episodeMainTitle = cleanMain,
                userBaseTagsText = "",
                customRigs = s.customRigs
            )
            val csv = generated.joinToString(", ")
            youtubeTemplateStore.saveBaseTags(csv)
            val updatedTemplate = s.youtubeTemplate.copy(baseTagsText = csv)
            val syncedMeta = updatedTemplate.applyToMetadata(
                baseMetadata = s.episode.youtubeMetadata,
                episodeMainTitle = cleanMain,
                episode = s.episode,
                customRigs = s.customRigs
            )
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta),
                toastMessage = "Generated ${generated.size} Viral Panchayat SEO tags (${ViralSeoTagEngine.computeYouTubeTagCharacterCount(generated)}/500 chars)!"
            )
        }
        scheduleAutoSave()
    }

    fun generateYouTubeSeoWithGemini() {
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingSeo = true, seoError = null) }
            try {
                val meta = directorService.generateYouTubeSeo(_uiState.value.episode)
                val cleanMain = cleanEpisodeTitleForDisplay(meta.title)
                _uiState.update { s ->
                    val mergedMeta = s.youtubeTemplate.applyToMetadata(
                        baseMetadata = meta,
                        episodeMainTitle = cleanMain,
                        episode = s.episode,
                        customRigs = s.customRigs
                    )
                    s.copy(
                        youtubeEpisodeMainTitle = cleanMain,
                        thumbnailTitle = meta.thumbnailHookText,
                        episode = s.episode.copy(youtubeMetadata = mergedMeta),
                        isGeneratingSeo = false,
                        toastMessage = "YouTube Episode Title, Viral Tags & Thumbnail Hook generated!"
                    )
                }
                regenerateThumbnail()
                scheduleAutoSave()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "YouTube SEO generation failed", e)
                _uiState.update {
                    it.copy(isGeneratingSeo = false, seoError = e.localizedMessage ?: "Failed to generate YouTube metadata.")
                }
            }
        }
    }

    fun updateYouTubeEpisodeMainTitle(mainTitle: String) {
        _uiState.update { s ->
            val syncedMeta = s.youtubeTemplate.applyToMetadata(
                baseMetadata = s.episode.youtubeMetadata,
                episodeMainTitle = mainTitle,
                episode = s.episode,
                customRigs = s.customRigs
            )
            s.copy(
                youtubeEpisodeMainTitle = mainTitle,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
        scheduleAutoSave()
    }

    fun updateYouTubeTitleSuffix(suffix: String) {
        youtubeTemplateStore.saveTitleSuffix(suffix)
        _uiState.update { s ->
            val updatedTemplate = s.youtubeTemplate.copy(titleSuffix = suffix)
            val syncedMeta = updatedTemplate.applyToMetadata(
                baseMetadata = s.episode.youtubeMetadata,
                episodeMainTitle = s.youtubeEpisodeMainTitle,
                episode = s.episode,
                customRigs = s.customRigs
            )
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
        scheduleAutoSave()
    }

    fun updateYouTubeDescriptionTemplate(template: String) {
        youtubeTemplateStore.saveDescriptionTemplate(template)
        _uiState.update { s ->
            val updatedTemplate = s.youtubeTemplate.copy(descriptionTemplate = template)
            val syncedMeta = updatedTemplate.applyToMetadata(
                baseMetadata = s.episode.youtubeMetadata,
                episodeMainTitle = s.youtubeEpisodeMainTitle,
                episode = s.episode,
                customRigs = s.customRigs
            )
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
        scheduleAutoSave()
    }

    fun updateYouTubeBaseTags(tagsCsv: String) {
        youtubeTemplateStore.saveBaseTags(tagsCsv)
        _uiState.update { s ->
            val updatedTemplate = s.youtubeTemplate.copy(baseTagsText = tagsCsv)
            val syncedMeta = updatedTemplate.applyToMetadata(
                baseMetadata = s.episode.youtubeMetadata,
                episodeMainTitle = s.youtubeEpisodeMainTitle,
                episode = s.episode,
                customRigs = s.customRigs
            )
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
        scheduleAutoSave()
    }

    fun resetYouTubeTemplateToDefaults() {
        val defaults = youtubeTemplateStore.resetToDefaults()
        _uiState.update { s ->
            val syncedMeta = defaults.applyToMetadata(
                baseMetadata = s.episode.youtubeMetadata,
                episodeMainTitle = s.youtubeEpisodeMainTitle,
                episode = s.episode,
                customRigs = s.customRigs
            )
            s.copy(
                youtubeTemplate = defaults,
                episode = s.episode.copy(youtubeMetadata = syncedMeta),
                toastMessage = "Restored Deshi Katha YouTube Upload Template defaults"
            )
        }
        scheduleAutoSave()
    }

    fun updateYouTubeTitle(title: String) {
        updateYouTubeEpisodeMainTitle(title)
    }

    fun updateYouTubeDescription(desc: String) {
        updateYouTubeDescriptionTemplate(desc)
    }

    fun updateThumbnailTitle(title: String) {
        _uiState.update { s ->
            val temp = s.copy(thumbnailTitle = title)
            val resolved = temp.resolvedThumbnailTitle
            temp.copy(
                episode = temp.episode.copy(
                    youtubeMetadata = temp.episode.youtubeMetadata.copy(thumbnailHookText = resolved)
                )
            )
        }
        scheduleAutoSave()
    }

    fun updateThumbnailSubtext(subtext: String) {
        _uiState.update { s ->
            s.copy(
                episode = s.episode.copy(
                    youtubeMetadata = s.episode.youtubeMetadata.copy(thumbnailSubtext = subtext)
                )
            )
        }
        scheduleAutoSave()
    }

    fun updateThumbnailHook(hook: String) {
        updateThumbnailTitle(hook)
    }

    private fun persistCurrentConnections(state: StudioUiState) {
        youtubeTemplateStore.savePermanentConnections(
            PermanentAutomationConnections(
                makeWebhookUrl = state.makeWebhookUrl,
                isMakeWebhookLocked = state.isMakeWebhookLocked,
                cloudinaryCloudName = state.cloudinaryCloudName,
                cloudinaryUploadPreset = state.cloudinaryUploadPreset,
                isCloudinaryLocked = state.isCloudinaryLocked,
                makeVideoFileUrl = state.makeVideoFileUrl,
                alsoInstagramReels = state.alsoPostShortsToInstagramReels,
                driveSyncWebhookUrl = state.driveSyncWebhookUrl
            )
        )
    }

    fun updateDriveSyncWebhookUrl(url: String) {
        _uiState.update { s ->
            val updated = s.copy(
                driveSyncWebhookUrl = url.trim(),
                driveSyncError = null,
                driveSyncNeedsClientIdPrompt = false
            )
            persistCurrentConnections(updated)
            updated
        }
    }

    fun setAlsoPostShortsToInstagramReels(enabled: Boolean) {
        _uiState.update { s ->
            val updated = s.copy(
                alsoPostShortsToInstagramReels = enabled,
                allInOnePublishQueue = s.allInOnePublishQueue.copy(
                    results = s.allInOnePublishQueue.results.map { item ->
                        if (item.isShort) item.copy(alsoInstagram = enabled) else item
                    }
                )
            )
            persistCurrentConnections(updated)
            updated
        }
    }

    fun toggleAlsoPostShortsToInstagramReels() {
        setAlsoPostShortsToInstagramReels(!_uiState.value.alsoPostShortsToInstagramReels)
    }

    fun updateMakeWebhookUrl(url: String) {
        _uiState.update { s ->
            val updated = s.copy(makeWebhookUrl = url.trim())
            persistCurrentConnections(updated)
            updated
        }
    }

    fun lockMakeWebhookConnection() {
        val current = _uiState.value
        if (!current.isMakeWebhookConnected) {
            _uiState.update { it.copy(toastMessage = "Enter a valid Make.com Webhook URL (https://...) first") }
            return
        }
        val lockCloudToo = current.isCloudinaryConfigured
        _uiState.update { s ->
            val updated = s.copy(
                makeWebhookUrl = s.makeWebhookUrl.trim(),
                isMakeWebhookLocked = true,
                cloudinaryCloudName = s.cloudinaryCloudName.trim(),
                cloudinaryUploadPreset = s.cloudinaryUploadPreset.trim(),
                isCloudinaryLocked = lockCloudToo,
                toastMessage = if (lockCloudToo) {
                    "✅ Deshi Katha Auto-Publish Connected"
                } else {
                    "✅ Make.com Connected (Permanent)"
                }
            )
            persistCurrentConnections(updated)
            updated
        }
    }

    fun unlockMakeWebhookForEdit() {
        _uiState.update { s ->
            val updated = s.copy(
                isMakeWebhookLocked = false,
                isCloudinaryLocked = false
            )
            persistCurrentConnections(updated)
            updated
        }
    }

    fun updateCloudinaryCloudName(cloudName: String) {
        _uiState.update { s ->
            val updated = s.copy(cloudinaryCloudName = cloudName.trim())
            persistCurrentConnections(updated)
            updated
        }
    }

    fun updateCloudinaryUploadPreset(preset: String) {
        _uiState.update { s ->
            val updated = s.copy(cloudinaryUploadPreset = preset.trim())
            persistCurrentConnections(updated)
            updated
        }
    }

    fun lockCloudinaryConfig() {
        val current = _uiState.value
        if (!current.isCloudinaryConfigured) {
            _uiState.update { it.copy(toastMessage = "Enter both Cloud Name and Unsigned Upload Preset first") }
            return
        }
        _uiState.update { s ->
            val updated = s.copy(
                cloudinaryCloudName = s.cloudinaryCloudName.trim(),
                cloudinaryUploadPreset = s.cloudinaryUploadPreset.trim(),
                isCloudinaryLocked = true,
                toastMessage = "✅ Auto Cloud Host (Cloudinary) saved permanently!"
            )
            persistCurrentConnections(updated)
            updated
        }
    }

    fun unlockCloudinaryForEdit() {
        _uiState.update { s ->
            val updated = s.copy(isCloudinaryLocked = false)
            persistCurrentConnections(updated)
            updated
        }
    }

    fun updateMakeVideoFileUrl(url: String) {
        _uiState.update { s ->
            val updated = s.copy(makeVideoFileUrl = url.trim())
            persistCurrentConnections(updated)
            updated
        }
    }

    fun updateOAuthClientId(clientId: String) {
        val saved = youtubeOAuthHelper.saveClientId(clientId)
        _uiState.update { it.copy(oauthClientId = saved) }
    }

    fun updateOAuthAccessToken(token: String) {
        val saved = youtubeOAuthHelper.saveAccessToken(token)
        _uiState.update {
            it.copy(
                oauthAccessToken = saved,
                youtubeAuthStatus = if (saved.isNotBlank()) "YouTube OAuth Connected" else null
            )
        }
    }

    fun disconnectYouTubeOAuth() {
        youtubeOAuthHelper.clearAccessToken()
        _uiState.update {
            it.copy(
                oauthAccessToken = "",
                youtubeAuthStatus = "Disconnected from YouTube",
                toastMessage = "Cleared saved YouTube OAuth token"
            )
        }
    }

    fun signInWithGoogleForYouTube() {
        val clientId = _uiState.value.oauthClientId.trim()
        if (clientId.isBlank()) {
            _uiState.update {
                it.copy(
                    youtubeAuthStatus = "Enter your Google OAuth 2.0 Client ID first",
                    toastMessage = "Enter your Google OAuth Client ID in YouTube settings first"
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    youtubeAuthInProgress = true,
                    youtubeAuthStatus = "Launching Google Sign-In..."
                )
            }
            val res = youtubeOAuthHelper.signInWithGoogleLoopbackPkce(
                context = getApplication(),
                clientId = clientId,
                onStatus = { msg ->
                    _uiState.update { s -> s.copy(youtubeAuthStatus = msg) }
                }
            )
            res.onSuccess { token ->
                _uiState.update {
                    it.copy(
                        oauthAccessToken = token,
                        youtubeAuthInProgress = false,
                        youtubeAuthStatus = "Google YouTube Upload Connected!",
                        toastMessage = "Signed in to Google — YouTube Upload ready!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        youtubeAuthInProgress = false,
                        youtubeAuthStatus = err.localizedMessage ?: "Google Sign-In failed",
                        toastMessage = err.localizedMessage ?: "Google Sign-In failed"
                    )
                }
            }
        }
    }

    fun updateDriveClientIdAndSync(webhookUrl: String) {
        updateDriveSyncWebhookUrl(webhookUrl)
        if (webhookUrl.trim().isNotBlank()) {
            loadLatestEpisodeFromDrive()
        }
    }

    /**
     * Zero-Login 1-Tap Google Drive Sync (`Deshi Katha Daily` folder) via Make.com Drive Sync Webhook:
     * - Calls `driveSyncWebhookUrl` (saved in local storage) with zero OAuth login required.
     * - Parses `{ files: [...] }` and downloads newest `.mp4`, `.json`, and `.jpg`/`.png` thumbnail
     *   using `webContentLink` or `https://drive.google.com/uc?export=download&id=${file.id}`.
     * - Streams media directly into local storage + Director state and pre-fills Title, Subtitle & Thumbnail.
     */
    fun loadLatestEpisodeFromDrive() {
        if (_uiState.value.isSyncingFromDrive) return
        val webhookUrl = _uiState.value.driveSyncWebhookUrl.trim()
            .ifBlank { youtubeTemplateStore.loadPermanentConnections().driveSyncWebhookUrl.trim() }

        if (!webhookUrl.startsWith("https://", ignoreCase = true) &&
            !webhookUrl.startsWith("http://", ignoreCase = true)
        ) {
            _uiState.update {
                it.copy(
                    isSyncingFromDrive = false,
                    driveSyncProgressText = null,
                    driveSyncNeedsClientIdPrompt = false,
                    driveSyncError = "Paste your Make.com 'Drive Sync Webhook URL' (https://hook...make.com/...) above to load today's episode with zero login.",
                    toastMessage = "Paste your Make.com Drive Sync Webhook URL first"
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    driveSyncWebhookUrl = webhookUrl,
                    isSyncingFromDrive = true,
                    driveSyncProgressText = "Fetching latest episode from Make.com Drive Sync Webhook...",
                    driveSyncError = null,
                    driveSyncNeedsClientIdPrompt = false
                )
            }

            try {
                val downloadResult = googleDriveSyncClient.fetchLatestEpisodeFromWebhook(
                    context = getApplication(),
                    webhookUrl = webhookUrl,
                    onStatus = { msg ->
                        _uiState.update { s -> s.copy(driveSyncProgressText = msg) }
                    }
                )

                // Stop any demo playback before hydrating Drive episode into Director state
                pausePlayback()
                audioEngine.stopSpeech()
                audioEngine.stopVoiceover()

                val mediaEntry = downloadResult.selection.mediaFile
                val mediaFile = downloadResult.downloadedMediaFile
                val jsonEntry = downloadResult.selection.directorJsonFile
                val jsonText = downloadResult.downloadedJsonText
                val thumbEntry = downloadResult.selection.thumbnailFile
                val thumbFile = downloadResult.downloadedThumbnailFile
                val warningSummary = downloadResult.downloadWarnings
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(" • ")

                val isVideoMedia = mediaEntry != null && (
                    mediaEntry.resolvedExtension == "mp4" ||
                        mediaEntry.mimeType.startsWith("video/", ignoreCase = true)
                    )
                val targetInputMode = when {
                    mediaFile == null || mediaEntry == null -> _uiState.value.inputMode
                    isVideoMedia -> InputMode.MP4_JSON_SCRIPT
                    else -> InputMode.MP3_JSON_SCRIPT
                }

                var extractedTrack: VoiceoverTrack? = null
                var pauseCount = 0
                if (mediaFile != null && mediaEntry != null) {
                    _uiState.update { it.copy(driveSyncProgressText = "Syncing voiceover PCM (${mediaEntry.name})...") }
                    val mime = mediaEntry.mimeType.takeIf { it.isNotBlank() }
                        ?: if (isVideoMedia) "video/mp4" else "audio/mpeg"
                    val (t, _) = withContext(Dispatchers.IO) {
                        audioEngine.extractAudioFromVideoOrAnalyze(Uri.fromFile(mediaFile), mediaEntry.name, mime)
                    }
                    val pauses = withContext(Dispatchers.Default) {
                        VoiceScriptAlignerEngine.detectSpeechPauses(t.lipSyncAnalysis, t.durationMs)
                    }
                    extractedTrack = t
                    pauseCount = pauses.count { it.isPrimaryPause }.takeIf { it > 0 } ?: pauses.size
                }

                val snapshot = _uiState.value
                val parsedPack = if (!jsonText.isNullOrBlank()) {
                    _uiState.update { it.copy(driveSyncProgressText = "Parsing Director JSON (${jsonEntry?.name ?: "director.json"})...") }
                    withContext(Dispatchers.Default) {
                        ProductionPackParser.parseDirectorJson(
                            rawJson = jsonText,
                            fileName = jsonEntry?.name ?: "director_pack.json",
                            customRigs = snapshot.customRigs,
                            voiceoverTrack = extractedTrack ?: snapshot.voiceoverTrack
                        )
                    }
                } else null

                val driveThumbBmp = if (thumbFile != null && thumbFile.exists() && thumbFile.length() > 0L) {
                    withContext(Dispatchers.IO) { decodeBoundedDriveThumbnail(thumbFile) }
                } else null

                val rootMetaOverrides = if (!jsonText.isNullOrBlank()) {
                    extractDriveJsonMetaOverrides(jsonText)
                } else DriveJsonMetaOverrides()

                if (parsedPack != null && parsedPack.cueCount > 0) {
                    val untouchedEpisode = AutoAssetDesigner.linkCutawayAssetIds(parsedPack.episode)
                    originalUntouchedEpisode = untouchedEpisode
                    originalUntouchedJsonText = jsonText
                    originalUntouchedJsonFileName = jsonEntry?.name ?: "director_pack.json"

                    val mergedRigs = mergeProceduralRigs(snapshot.customRigs, parsedPack.generatedProceduralRigs)
                    val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                        SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, mergedRigs)
                    } else {
                        untouchedEpisode
                    }
                    val resolvedSubtitle = rootMetaOverrides.subtitle
                        ?.takeIf { it.isNotBlank() }
                        ?: effectiveEpisode.subtitle
                    val episodeWithSubtitle = effectiveEpisode.copy(subtitle = resolvedSubtitle)
                    val segments = VideoExporter.buildTimelineSegments(episodeWithSubtitle)
                    val firstCue = segments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
                    cameraFxEngine.trigger(
                        firstCue,
                        0f,
                        explicitBwAllowed = segments.firstOrNull()?.line?.explicitBwFreeze == true
                    )

                    val cleanTitle = cleanEpisodeTitleForDisplay(
                        rootMetaOverrides.title?.takeIf { it.isNotBlank() } ?: parsedPack.episodeTitle
                    )
                    val titleCardSub = rootMetaOverrides.subtitle
                        ?.takeIf { it.isNotBlank() }
                        ?: snapshot.introConfig.titleCardSubtitle
                    val filesSummary = listOfNotNull(
                        mediaEntry?.name?.takeIf { mediaFile != null },
                        jsonEntry?.name?.takeIf { !jsonText.isNullOrBlank() },
                        thumbEntry?.name?.takeIf { driveThumbBmp != null }
                    ).joinToString(" • ")

                    _uiState.update { s ->
                        val baseMeta = episodeWithSubtitle.youtubeMetadata.copy(
                            thumbnailHookText = rootMetaOverrides.thumbnailHook?.takeIf { it.isNotBlank() }
                                ?: cleanTitle,
                            thumbnailSubtext = rootMetaOverrides.thumbnailSubtext?.takeIf { it.isNotBlank() }
                                ?: episodeWithSubtitle.youtubeMetadata.thumbnailSubtext
                        )
                        val syncedMeta = s.youtubeTemplate.applyToMetadata(
                            baseMetadata = baseMeta,
                            episodeMainTitle = cleanTitle,
                            episode = episodeWithSubtitle,
                            customRigs = mergeProceduralRigs(s.customRigs, parsedPack.generatedProceduralRigs)
                        )
                        val finalTrack = extractedTrack ?: s.voiceoverTrack
                        val hasMedia = finalTrack != null
                        s.copy(
                            inputMode = targetInputMode,
                            isUsingUploadedAudio = hasMedia,
                            voiceoverTrack = finalTrack,
                            detectedBuildPauseCount = if (extractedTrack != null) pauseCount else s.detectedBuildPauseCount,
                            productionDirectorJsonText = jsonText.orEmpty(),
                            productionDirectorJsonFileName = jsonEntry?.name ?: s.productionDirectorJsonFileName,
                            productionPackActive = true,
                            productionPackSceneCount = parsedPack.sceneCount,
                            productionPackCueCount = parsedPack.cueCount,
                            fullBuildScript = parsedPack.generatedScriptText,
                            customRigs = mergeProceduralRigs(s.customRigs, parsedPack.generatedProceduralRigs),
                            isUsingTimelineJson = false,
                            ttsEnabled = false,
                            sfxEnabled = true,
                            episode = episodeWithSubtitle.copy(youtubeMetadata = syncedMeta),
                            timelineSegments = segments,
                            introConfig = s.introConfig.copy(
                                titleCardMainTitle = cleanTitle,
                                titleCardSubtitle = titleCardSub
                            ),
                            youtubeEpisodeMainTitle = cleanTitle,
                            thumbnailTitle = rootMetaOverrides.thumbnailHook.orEmpty(),
                            driveThumbnailBitmap = driveThumbBmp,
                            driveThumbnailFileName = if (driveThumbBmp != null) thumbEntry?.name else null,
                            thumbnailBitmap = driveThumbBmp ?: s.thumbnailBitmap,
                            hasOriginalSnapshotToReset = false,
                            auditSuggestions = emptyList(),
                            hasRunAuditCheck = false,
                            syncOffsetMs = 0L,
                            playheadMs = 0L,
                            activeSceneIndex = 0,
                            activeLineIndex = 0,
                            activeCameraCue = firstCue,
                            fxTriggerTick = s.fxTriggerTick + 1,
                            exportState = ExportUiState(),
                            isSyncingFromDrive = false,
                            driveSyncProgressText = null,
                            driveSyncError = warningSummary,
                            driveSyncNeedsClientIdPrompt = false,
                            driveSyncedFilesSummary = filesSummary,
                            driveSyncStatusChipText = "✅ Loaded Today's Episode from Drive (Ready for 7 PM Upload!)",
                            voiceSpeakerMapping = s.voiceSpeakerMapping.copy(
                                syncModeLabel = if (hasMedia) {
                                    "Drive Sync (${parsedPack.sceneCount} Scenes • ${parsedPack.cueCount} Cues)"
                                } else {
                                    "Drive JSON Ready (${parsedPack.sceneCount} Scenes • ${parsedPack.cueCount} Cues)"
                                },
                                hybridScriptActive = true
                            ),
                            aiState = AiDirectorState.Success(
                                "Drive Sync Complete: $cleanTitle (${parsedPack.sceneCount} Scenes • ${parsedPack.cueCount} Cues)"
                            ),
                            toastMessage = "✅ Loaded Today's Episode from Drive (Ready for 7 PM Upload!)"
                        )
                    }
                    if (driveThumbBmp == null) {
                        regenerateThumbnail()
                    }
                    refreshOutroMusicClipAsync()
                    scheduleAutoSave(immediate = true)
                    if (extractedTrack != null || _uiState.value.voiceoverTrack != null) {
                        startPlayback()
                    }
                } else {
                    // Only MP4 / thumbnail found without JSON (or non-JSON media load)
                    val cleanFallbackTitle = cleanEpisodeTitleForDisplay(
                        mediaEntry?.name?.substringBeforeLast('.') ?: "Today's Episode"
                    )
                    val filesSummary = listOfNotNull(
                        mediaEntry?.name?.takeIf { mediaFile != null },
                        jsonEntry?.name?.takeIf { !jsonText.isNullOrBlank() },
                        thumbEntry?.name?.takeIf { driveThumbBmp != null }
                    ).joinToString(" • ")

                    _uiState.update { s ->
                        val updatedEp = s.episode.copy(
                            title = cleanFallbackTitle,
                            youtubeMetadata = s.youtubeTemplate.applyToMetadata(
                                s.episode.youtubeMetadata.copy(
                                    thumbnailHookText = cleanFallbackTitle
                                ),
                                cleanFallbackTitle
                            )
                        )
                        s.copy(
                            inputMode = targetInputMode,
                            isUsingUploadedAudio = extractedTrack != null || s.isUsingUploadedAudio,
                            voiceoverTrack = extractedTrack ?: s.voiceoverTrack,
                            detectedBuildPauseCount = if (extractedTrack != null) pauseCount else s.detectedBuildPauseCount,
                            productionDirectorJsonText = jsonText ?: s.productionDirectorJsonText,
                            productionDirectorJsonFileName = jsonEntry?.name ?: s.productionDirectorJsonFileName,
                            episode = updatedEp,
                            introConfig = s.introConfig.copy(titleCardMainTitle = cleanFallbackTitle),
                            youtubeEpisodeMainTitle = cleanFallbackTitle,
                            driveThumbnailBitmap = driveThumbBmp ?: s.driveThumbnailBitmap,
                            driveThumbnailFileName = if (driveThumbBmp != null) thumbEntry?.name else s.driveThumbnailFileName,
                            thumbnailBitmap = driveThumbBmp ?: s.thumbnailBitmap,
                            isSyncingFromDrive = false,
                            driveSyncProgressText = null,
                            driveSyncError = warningSummary,
                            driveSyncNeedsClientIdPrompt = false,
                            driveSyncedFilesSummary = filesSummary,
                            driveSyncStatusChipText = "✅ Loaded Today's Episode from Drive (Ready for 7 PM Upload!)",
                            aiState = AiDirectorState.Success("Synced from Drive: $filesSummary"),
                            toastMessage = "✅ Loaded Today's Episode from Drive (Ready for 7 PM Upload!)"
                        )
                    }
                    if (driveThumbBmp == null) {
                        regenerateThumbnail()
                    }
                    refreshOutroMusicClipAsync()
                    scheduleAutoSave(immediate = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Google Drive webhook sync failed", e)
                _uiState.update {
                    it.copy(
                        isSyncingFromDrive = false,
                        driveSyncProgressText = null,
                        driveSyncNeedsClientIdPrompt = false,
                        driveSyncError = e.localizedMessage ?: "Could not load episode from Make.com Drive Sync Webhook.",
                        toastMessage = "Drive sync failed: ${e.localizedMessage ?: "Check webhook URL & folder sharing"}"
                    )
                }
            }
        }
    }

    private data class DriveJsonMetaOverrides(
        val title: String? = null,
        val subtitle: String? = null,
        val thumbnailHook: String? = null,
        val thumbnailSubtext: String? = null
    )

    private fun extractDriveJsonMetaOverrides(rawJson: String): DriveJsonMetaOverrides {
        return runCatching {
            val trimmed = rawJson.trim()
            val startIdx = trimmed.indexOf('{')
            if (startIdx < 0) return DriveJsonMetaOverrides()
            val obj = JSONObject(trimmed.substring(startIdx))
            fun firstNonBlank(vararg keys: String): String? =
                keys.firstNotNullOfOrNull { k ->
                    obj.optString(k, "").trim().takeIf { it.isNotBlank() && !obj.isNull(k) }
                }
            DriveJsonMetaOverrides(
                title = firstNonBlank("episode_title", "episodeTitle", "title"),
                subtitle = firstNonBlank("episode_subtitle", "episodeSubtitle", "subtitle", "tagline"),
                thumbnailHook = firstNonBlank("thumbnail_hook", "thumbnailHook", "thumbnail_title", "thumbnailTitle"),
                thumbnailSubtext = firstNonBlank("thumbnail_subtext", "thumbnailSubtext")
            )
        }.getOrDefault(DriveJsonMetaOverrides())
    }

    private fun decodeBoundedDriveThumbnail(file: File): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while ((srcW / sampleSize) > 1920 || (srcH / sampleSize) > 1080) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    fun pickExternalVideoForYouTube(uri: Uri, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val uploadDir = File(app.cacheDir, "yt_pick").apply { mkdirs() }
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "upload_video.mp4" }
                val destFile = File(uploadDir, safeName)
                app.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Cannot open selected video file")
                destFile
            }.onSuccess { file ->
                _uiState.update {
                    it.copy(
                        pickedUploadVideoFile = file,
                        pickedUploadVideoName = fileName,
                        lastCloudinarySecureUrl = null,
                        toastMessage = "Selected '$fileName' for YouTube upload"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(toastMessage = "Failed to load video file: ${err.localizedMessage}")
                }
            }
        }
    }

    fun refreshDailyScheduleWindow() {
        val snap = DailyPublishScheduler.evaluate()
        _uiState.update { cur ->
            val nextMode = if (!userManuallyPickedPublishMode) snap.recommendedDefaultMode else cur.dailyPublishMode
            val nextPrivacy = if (!userManuallyPickedPublishMode) {
                if (nextMode == DailyPublishMode.SCHEDULE_7PM_IST) "private" else "public"
            } else {
                cur.selectedPrivacy
            }
            val nextIso = if (!userManuallyPickedPublishMode) {
                if (nextMode == DailyPublishMode.SCHEDULE_7PM_IST) snap.targetPublishAtIso else ""
            } else if (nextMode == DailyPublishMode.SCHEDULE_7PM_IST && cur.scheduleDateTimeIso.endsWith("T19:00:00+05:30")) {
                snap.targetPublishAtIso
            } else {
                cur.scheduleDateTimeIso
            }
            cur.copy(
                dailyScheduleSnapshot = snap,
                dailyPublishMode = nextMode,
                selectedPrivacy = nextPrivacy,
                scheduleDateTimeIso = nextIso
            )
        }
    }

    fun selectDailyPublishMode(mode: DailyPublishMode) {
        userManuallyPickedPublishMode = true
        val snap = DailyPublishScheduler.evaluate()
        val privacy = if (mode == DailyPublishMode.SCHEDULE_7PM_IST) "private" else "public"
        val iso = if (mode == DailyPublishMode.SCHEDULE_7PM_IST) snap.targetPublishAtIso else ""
        _uiState.update {
            it.copy(
                dailyScheduleSnapshot = snap,
                dailyPublishMode = mode,
                selectedPrivacy = privacy,
                scheduleDateTimeIso = iso
            )
        }
    }

    fun setShortPublishSlot(clipIndex: Int, slot: ShortPublishSlot) {
        _uiState.update { cur ->
            cur.copy(shortPublishSlots = cur.shortPublishSlots + (clipIndex to slot))
        }
    }

    fun renderAndSchedule7PmUpload() {
        selectDailyPublishMode(DailyPublishMode.SCHEDULE_7PM_IST)
        queueAndRunYouTubeUpload(qualityPreset = _uiState.value.selectedRenderQuality)
    }

    fun setSelectedPrivacy(privacy: String) {
        userManuallyPickedPublishMode = true
        _uiState.update { it.copy(selectedPrivacy = privacy) }
    }

    fun updateScheduleIso(iso: String) {
        userManuallyPickedPublishMode = true
        _uiState.update { cur ->
            val trimmed = iso.trim()
            val effectivePrivacy = if (trimmed.isNotEmpty()) "private" else cur.selectedPrivacy
            cur.copy(
                scheduleDateTimeIso = iso,
                selectedPrivacy = effectivePrivacy
            )
        }
    }

    /**
     * Direct 1-click "▶ Upload to YouTube" workflow from StagePreviewCard or YouTube Dashboard:
     * Uses the latest rendered 4K/1080p/720p MP4 (or user-picked `.mp4`/`.webm` file),
     * or auto-renders at `selectedRenderQuality` if no rendered file exists yet, then executes
     * YouTube Data API v3 Resumable Upload with live `%` progress and clickable `youtu.be` link!
     */
    /**
     * Immediately aborts any active YouTube/Cloudinary/Make.com upload or Step-1 export without
     * deleting the rendered MP4 or Cloudinary URL so the user can retry without re-rendering.
     */
    fun cancelAllInOnePublishQueue() {
        cancelYouTubeUpload()
    }

    fun cancelYouTubeUpload() {
        uploadCancelledFlag.set(true)
        runCatching { activeUploadCall.getAndSet(null)?.cancel() }
        uploadJob?.cancel()
        uploadJob = null
        _uiState.update { s ->
            val updatedQueue = s.uploadQueue.mapIndexed { idx, job ->
                if (idx == 0 && (job.status == UploadQueueStatus.QUEUED || job.status == UploadQueueStatus.RENDERING)) {
                    job.copy(
                        status = UploadQueueStatus.FAILED,
                        progress = 0f,
                        statusDetail = "Upload cancelled"
                    )
                } else {
                    job
                }
            }
            val updatedAllInOne = if (s.allInOnePublishQueue.isRunning) {
                val cancelledResults = s.allInOnePublishQueue.results.map { item ->
                    if (item.status == AllInOneStepStatus.PENDING || item.status == AllInOneStepStatus.RUNNING) {
                        item.copy(status = AllInOneStepStatus.CANCELLED, errorMessage = "Cancelled by user")
                    } else {
                        item
                    }
                }
                val doneCount = cancelledResults.count { it.status == AllInOneStepStatus.COMPLETED }
                s.allInOnePublishQueue.copy(
                    isRunning = false,
                    isCancelled = true,
                    isFinished = true,
                    currentStepPercent = 0,
                    currentStageHeadline = "⛔ Queue Cancelled",
                    results = cancelledResults,
                    summaryMessage = "Queue cancelled ($doneCount/${s.allInOnePublishQueue.totalSteps} completed)"
                )
            } else {
                s.allInOnePublishQueue
            }
            s.copy(
                uploadQueue = updatedQueue,
                allInOnePublishQueue = updatedAllInOne,
                isDirectUploadingToYouTube = false,
                isExportingShort = false,
                uploadingShortId = null,
                uploadPipelineStep = 0,
                directYouTubeUploadProgress = 0f,
                directYouTubeUploadStatus = "Upload cancelled",
                toastMessage = "Upload cancelled"
            )
        }
    }

    /**
     * Resends the saved Cloudinary `secure_url` (or uploads an already-rendered local video without re-rendering)
     * plus current Title, Description, Tags, Privacy & Schedule straight to Make.com.
     */
    fun retryMakeYouTubeUpload() {
        val state = _uiState.value
        if (state.isDirectUploadingToYouTube) return
        if (!state.isMakeWebhookConnected) {
            _uiState.update { it.copy(toastMessage = "Enter and save your Make.com Webhook URL first") }
            return
        }

        val savedCloudUrl = state.lastCloudinarySecureUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        val readyExternal = state.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
        val readyRendered = state.exportState.lastExported?.file?.takeIf { it.exists() && it.length() > 0L }
        val existingVideoFile = readyExternal ?: readyRendered

        if (savedCloudUrl == null && existingVideoFile == null && !state.isMakeVideoUrlValid) {
            _uiState.update { it.copy(toastMessage = "No rendered video or Cloudinary link saved yet") }
            return
        }
        if (savedCloudUrl == null && existingVideoFile != null && !state.isCloudinaryConfigured && !state.isMakeVideoUrlValid) {
            _uiState.update { it.copy(toastMessage = "Configure Cloudinary Auto-Host or paste a Video File URL first") }
            return
        }

        val jobId = "yt_retry_${UUID.randomUUID().toString().take(6)}"
        val scheduledIso = state.scheduleDateTimeIso.trim().takeIf(String::isNotBlank)
        val startStep = if (savedCloudUrl != null || existingVideoFile == null) 3 else 2
        val startMsg = if (savedCloudUrl != null) {
            "Step 3/3 • Retrying Make.com -> YouTube (saved Cloudinary URL)..."
        } else {
            "Step 2/3 • Uploading rendered video to Cloudinary..."
        }

        val initialJob = YouTubeUploadJob(
            jobId = jobId,
            episodeTitle = state.resolvedYouTubeFinalTitle.ifBlank { state.episode.title },
            scheduledTimeIso = scheduledIso,
            privacyStatus = state.selectedPrivacy,
            status = UploadQueueStatus.RENDERING,
            progress = if (startStep == 3) 0.88f else 0.45f,
            statusDetail = startMsg
        )
        uploadCancelledFlag.set(false)
        _uiState.update {
            it.copy(
                uploadQueue = listOf(initialJob) + it.uploadQueue,
                isDirectUploadingToYouTube = true,
                uploadPipelineStep = startStep,
                directYouTubeUploadProgress = initialJob.progress,
                directYouTubeUploadStatus = startMsg,
                lastUploadedYouTubeUrl = null
            )
        }

        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            fun updateJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                _uiState.update { s ->
                    s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == jobId) transform(it) else it })
                }
            }

            try {
                val urlToSend: String = when {
                    savedCloudUrl != null -> savedCloudUrl
                    existingVideoFile != null && state.isCloudinaryConfigured -> {
                        val fileMbStr = String.format("%.1f", existingVideoFile.length() / (1024f * 1024f))
                        val cloudResult = makeWebhookClient.uploadVideoToCloudinaryUnsigned(
                            cloudName = state.cloudinaryCloudName,
                            uploadPreset = state.cloudinaryUploadPreset,
                            videoFile = existingVideoFile,
                            onProgress = { uploadFrac ->
                                if (uploadCancelledFlag.get()) return@uploadVideoToCloudinaryUnsigned
                                val pctInt = (uploadFrac * 100f).toInt().coerceIn(0, 100)
                                val combined = (0.42f + uploadFrac * 0.44f).coerceIn(0.42f, 0.86f)
                                val statusMsg = "Step 2/3 • Cloud Upload: $pctInt% ($fileMbStr MB)"
                                updateJob { it.copy(progress = combined, statusDetail = statusMsg) }
                                _uiState.update { s ->
                                    s.copy(
                                        uploadPipelineStep = 2,
                                        directYouTubeUploadProgress = combined,
                                        directYouTubeUploadStatus = statusMsg
                                    )
                                }
                            },
                            onRegisterCall = { call -> activeUploadCall.set(call) },
                            isCancelled = { uploadCancelledFlag.get() }
                        )
                        if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")
                        if (!cloudResult.success || cloudResult.secureUrl.isNullOrBlank()) {
                            updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = cloudResult.message) }
                            _uiState.update {
                                it.copy(
                                    isDirectUploadingToYouTube = false,
                                    uploadPipelineStep = 0,
                                    directYouTubeUploadProgress = 0f,
                                    directYouTubeUploadStatus = cloudResult.message,
                                    toastMessage = cloudResult.message
                                )
                            }
                            return@launch
                        }
                        _uiState.update { it.copy(lastCloudinarySecureUrl = cloudResult.secureUrl) }
                        cloudResult.secureUrl
                    }
                    else -> state.makeVideoFileUrl
                }

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                var latestState = _uiState.value
                if (latestState.youtubeTemplate.baseTagsText.isBlank()) {
                    val defaultTags = MakeWebhookClient.DEFAULT_HINDI_COMEDY_TAGS
                    youtubeTemplateStore.saveBaseTags(defaultTags)
                    _uiState.update { s ->
                        val updatedTemplate = s.youtubeTemplate.copy(baseTagsText = defaultTags)
                        s.copy(
                            youtubeTemplate = updatedTemplate,
                            episode = s.episode.copy(
                                youtubeMetadata = updatedTemplate.applyToMetadata(
                                    s.episode.youtubeMetadata,
                                    s.youtubeEpisodeMainTitle
                                )
                            )
                        )
                    }
                    latestState = _uiState.value
                }
                val cleanMainTitle = latestState.youtubeEpisodeMainTitle.ifBlank {
                    cleanEpisodeTitleForDisplay(latestState.episode.title)
                }
                val uploadMetadata = latestState.youtubeTemplate.applyToMetadata(
                    baseMetadata = latestState.episode.youtubeMetadata,
                    episodeMainTitle = cleanMainTitle,
                    episode = latestState.episode,
                    customRigs = latestState.customRigs
                )

                if (urlToSend.isBlank() ||
                    (!urlToSend.startsWith("https://", ignoreCase = true) &&
                        !urlToSend.startsWith("http://", ignoreCase = true))
                ) {
                    val missingMsg = "Cloudinary MP4 URL is missing or empty — stopped before calling Make.com webhook."
                    updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = missingMsg) }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            uploadPipelineStep = 0,
                            directYouTubeUploadProgress = 0f,
                            directYouTubeUploadStatus = missingMsg,
                            toastMessage = missingMsg
                        )
                    }
                    return@launch
                }

                var retryThumbCloudUrl: String? = null
                if (latestState.isCloudinaryConfigured) {
                    val mainThumbFile = runCatching { saveThumbnailToFile(saveToGallery = false) }.getOrNull()
                    if (mainThumbFile != null && mainThumbFile.exists() && mainThumbFile.length() > 0L) {
                        val thumbRes = makeWebhookClient.uploadImageToCloudinaryUnsigned(
                            cloudName = latestState.cloudinaryCloudName,
                            uploadPreset = latestState.cloudinaryUploadPreset,
                            imageFile = mainThumbFile,
                            onRegisterCall = { call -> activeUploadCall.set(call) },
                            isCancelled = { uploadCancelledFlag.get() }
                        )
                        if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")
                        retryThumbCloudUrl = thumbRes.secureUrl
                    }
                }

                val sendingMsg = "Step 3/3 • Retrying Make.com -> YouTube..."
                updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.88f, statusDetail = sendingMsg) }
                _uiState.update {
                    it.copy(
                        uploadPipelineStep = 3,
                        directYouTubeUploadProgress = 0.88f,
                        directYouTubeUploadStatus = sendingMsg
                    )
                }

                val webhookResult = makeWebhookClient.sendUrlToAutomation(
                    webhookUrl = latestState.makeWebhookUrl,
                    rawVideoFileUrl = urlToSend,
                    title = uploadMetadata.title,
                    description = uploadMetadata.description,
                    tags = uploadMetadata.tags,
                    privacy = latestState.selectedPrivacy,
                    scheduleTime = scheduledIso.orEmpty(),
                    isShort = false,
                    alsoInstagram = false,
                    thumbnailUrl = retryThumbCloudUrl,
                    onProgress = { pct ->
                        if (uploadCancelledFlag.get()) return@sendUrlToAutomation
                        val combined = (0.88f + pct * 0.12f).coerceIn(0.88f, 1f)
                        updateJob { it.copy(progress = combined, statusDetail = sendingMsg) }
                        _uiState.update { s ->
                            s.copy(
                                uploadPipelineStep = 3,
                                directYouTubeUploadProgress = combined,
                                directYouTubeUploadStatus = sendingMsg
                            )
                        }
                    },
                    onRegisterCall = { call -> activeUploadCall.set(call) },
                    isCancelled = { uploadCancelledFlag.get() }
                )

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                if (webhookResult.success) {
                    val publishedMsg = if (scheduledIso != null) {
                        "✅ Scheduled on Deshi Katha YouTube ($scheduledIso)!"
                    } else {
                        "🎉 Published to Deshi Katha YouTube!"
                    }
                    val finalStatus = if (scheduledIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED
                    val successDetail = webhookResult.youtubeUrl?.let { "$publishedMsg ($it)" } ?: publishedMsg
                    updateJob {
                        it.copy(
                            status = finalStatus,
                            progress = 1f,
                            statusDetail = successDetail,
                            youtubeVideoId = webhookResult.youtubeVideoId
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            uploadPipelineStep = 4,
                            directYouTubeUploadProgress = 1f,
                            directYouTubeUploadStatus = publishedMsg,
                            lastUploadedYouTubeUrl = webhookResult.youtubeUrl,
                            toastMessage = publishedMsg
                        )
                    }
                } else {
                    updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = webhookResult.message) }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            uploadPipelineStep = 0,
                            directYouTubeUploadProgress = 0f,
                            directYouTubeUploadStatus = webhookResult.message,
                            toastMessage = webhookResult.message
                        )
                    }
                }
            } catch (_: CancellationException) {
                updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 0f, statusDetail = "Upload cancelled") }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = "Upload cancelled",
                        toastMessage = "Upload cancelled"
                    )
                }
            } catch (e: Exception) {
                if (uploadCancelledFlag.get()) return@launch
                Log.e(TAG, "Retry Make.com YouTube upload failed", e)
                val errMsg = "Retry upload failed: ${e.localizedMessage ?: "Unknown error"}"
                updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = errMsg) }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = errMsg,
                        toastMessage = errMsg
                    )
                }
            } finally {
                activeUploadCall.set(null)
            }
        }
    }

    suspend fun downloadLastRenderedVideo(): Pair<File?, String?> {
        val state = _uiState.value
        val file = state.exportState.lastExported?.file?.takeIf { it.exists() && it.length() > 0L }
            ?: state.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
        if (file == null) {
            _uiState.update { it.copy(toastMessage = "No rendered video available to download yet") }
            return Pair(null, null)
        }
        val savedPath = VideoExporter.saveVideoFileToDownloads(getApplication(), file)
        if (savedPath != null) {
            _uiState.update { it.copy(toastMessage = "✅ Saved video to $savedPath") }
        }
        return Pair(file, savedPath)
    }

    fun uploadDirectlyToYouTube() {
        queueAndRunYouTubeUpload(qualityPreset = _uiState.value.selectedRenderQuality)
    }

    fun queueAndRunYouTubeUpload(qualityPreset: RenderQualityPreset = _uiState.value.selectedRenderQuality) {
        val state = _uiState.value
        if (state.isDirectUploadingToYouTube) return
        val jobId = "yt_${UUID.randomUUID().toString().take(6)}"
        val scheduledIso = state.scheduleDateTimeIso.trim().takeIf(String::isNotBlank)

        val resolvedMetaAtStart = state.youtubeTemplate.applyToMetadata(
            baseMetadata = state.episode.youtubeMetadata,
            episodeMainTitle = state.youtubeEpisodeMainTitle.ifBlank { cleanEpisodeTitleForDisplay(state.episode.title) },
            episode = state.episode,
            customRigs = state.customRigs
        )

        val useWebhook = state.isMakeWebhookConnected
        val initialStatusText = if (useWebhook) {
            "Step 1/3 • Preparing 1080p Auto Render..."
        } else {
            "Preparing video for YouTube Resumable Upload..."
        }

        val initialJob = YouTubeUploadJob(
            jobId = jobId,
            episodeTitle = resolvedMetaAtStart.title,
            scheduledTimeIso = scheduledIso,
            privacyStatus = state.selectedPrivacy,
            status = UploadQueueStatus.QUEUED,
            progress = 0.04f,
            statusDetail = initialStatusText
        )
        uploadCancelledFlag.set(false)
        _uiState.update {
            it.copy(
                uploadQueue = listOf(initialJob) + it.uploadQueue,
                isDirectUploadingToYouTube = true,
                uploadPipelineStep = if (useWebhook) 1 else 0,
                directYouTubeUploadProgress = 0.04f,
                directYouTubeUploadStatus = initialStatusText,
                lastUploadedYouTubeUrl = null
            )
        }

        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            fun updateJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                _uiState.update { s ->
                    s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == jobId) transform(it) else it })
                }
            }

            try {
                // Path A: Complete 3-Step Auto-Publish Pipeline (Render -> Cloudinary -> Make.com -> YouTube)
                if (state.isMakeWebhookConnected) {
                    val readyExternal = state.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
                    val readyRendered = state.exportState.lastExported?.file?.takeIf { it.exists() && it.length() > 0L }
                    val canAutoHostViaCloudinary = state.isCloudinaryConfigured &&
                        (readyExternal != null || readyRendered != null || state.episode.scenes.isNotEmpty())

                    val videoUrlToSend: String = if (canAutoHostViaCloudinary) {
                        // STEP 1: Render at 1080p YouTube Auto (~80MB) if not already rendered
                        val videoFile = readyExternal ?: readyRendered ?: run {
                            val renderStartMsg = "Step 1/3 • Rendering ${qualityPreset.shortBadge}..."
                            updateJob {
                                it.copy(
                                    status = UploadQueueStatus.RENDERING,
                                    progress = 0.06f,
                                    statusDetail = renderStartMsg
                                )
                            }
                            _uiState.update {
                                it.copy(
                                    uploadPipelineStep = 1,
                                    directYouTubeUploadProgress = 0.06f,
                                    directYouTubeUploadStatus = renderStartMsg
                                )
                            }
                            val useVoiceover = state.hasActiveVoiceover
                            val exported = VideoExporter.exportEpisodeToMp4(
                                context = getApplication(),
                                episode = state.episode,
                                customRigs = state.customRigs,
                                audioEngine = audioEngine,
                                sfxEnabled = state.sfxEnabled,
                                showSubtitles = state.showSubtitles,
                                introConfig = state.introConfig,
                                syncOffsetMs = state.syncOffsetMs,
                                voiceoverDurationMs = if (useVoiceover) state.voiceoverTrack?.durationMs else null,
                                voiceoverEnvelope = if (useVoiceover) state.voiceoverTrack?.amplitudeEnvelope else null,
                                lipSyncAnalysis = if (useVoiceover) state.voiceoverTrack?.lipSyncAnalysis else null,
                                audioFilePath = if (useVoiceover) state.voiceoverTrack?.localAudioFilePath else null,
                                customAssets = state.customAssets,
                                qualityPreset = qualityPreset,
                                stageRenderMode = state.stageRenderMode,
                                stageAspectPreset = state.stageAspectPreset,
                                viralFxConfig = state.viralFxConfig,
                                onStats = { sizeMb ->
                                    _uiState.update { s ->
                                        s.copy(exportState = s.exportState.copy(currentFileSizeMb = sizeMb))
                                    }
                                }
                            ) { pct, label ->
                                val overall = (0.06f + pct * 0.34f).coerceIn(0.06f, 0.40f)
                                val step1Label = "Step 1/3 • $label"
                                updateJob { it.copy(progress = overall, statusDetail = step1Label) }
                                _uiState.update { s ->
                                    s.copy(
                                        uploadPipelineStep = 1,
                                        directYouTubeUploadProgress = overall,
                                        directYouTubeUploadStatus = step1Label
                                    )
                                }
                            }
                            val sizeStr = String.format("%.1f", exported.fileSizeMb)
                            _uiState.update {
                                it.copy(
                                    exportState = ExportUiState(
                                        isExporting = false,
                                        progress = 1f,
                                        currentFileSizeMb = exported.fileSizeMb,
                                        statusText = "✅ Ready for 1-Click YouTube Auto-Upload ($sizeStr MB)",
                                        lastExported = exported
                                    )
                                )
                            }
                            exported.file
                        }

                        if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                        // STEP 2: Auto Cloud Upload to Cloudinary Unsigned
                        val fileMbStr = String.format("%.1f", videoFile.length() / (1024f * 1024f))
                        val cloudMsg = "Step 2/3 • Cloud Upload ($fileMbStr MB) to Cloudinary..."
                        updateJob {
                            it.copy(
                                status = UploadQueueStatus.RENDERING,
                                progress = 0.42f,
                                statusDetail = cloudMsg
                            )
                        }
                        _uiState.update {
                            it.copy(
                                uploadPipelineStep = 2,
                                directYouTubeUploadProgress = 0.42f,
                                directYouTubeUploadStatus = cloudMsg
                            )
                        }

                        val cloudResult = makeWebhookClient.uploadVideoToCloudinaryUnsigned(
                            cloudName = state.cloudinaryCloudName,
                            uploadPreset = state.cloudinaryUploadPreset,
                            videoFile = videoFile,
                            onProgress = { uploadFrac ->
                                if (uploadCancelledFlag.get()) return@uploadVideoToCloudinaryUnsigned
                                val pctInt = (uploadFrac * 100f).toInt().coerceIn(0, 100)
                                val combined = (0.42f + uploadFrac * 0.44f).coerceIn(0.42f, 0.86f)
                                val statusMsg = "Step 2/3 • Cloud Upload: $pctInt% ($fileMbStr MB)"
                                updateJob { it.copy(progress = combined, statusDetail = statusMsg) }
                                _uiState.update { s ->
                                    s.copy(
                                        uploadPipelineStep = 2,
                                        directYouTubeUploadProgress = combined,
                                        directYouTubeUploadStatus = statusMsg
                                    )
                                }
                            },
                            onRegisterCall = { call -> activeUploadCall.set(call) },
                            isCancelled = { uploadCancelledFlag.get() }
                        )

                        if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                        if (!cloudResult.success || cloudResult.secureUrl.isNullOrBlank()) {
                            updateJob {
                                it.copy(
                                    status = UploadQueueStatus.FAILED,
                                    progress = 1f,
                                    statusDetail = cloudResult.message
                                )
                            }
                            _uiState.update {
                                it.copy(
                                    isDirectUploadingToYouTube = false,
                                    uploadPipelineStep = 0,
                                    directYouTubeUploadProgress = 0f,
                                    directYouTubeUploadStatus = cloudResult.message,
                                    toastMessage = cloudResult.message
                                )
                            }
                            return@launch
                        }
                        _uiState.update { it.copy(lastCloudinarySecureUrl = cloudResult.secureUrl) }
                        cloudResult.secureUrl
                    } else {
                        if (!state.isMakeVideoUrlValid) {
                            val missingUrlMsg = if (state.isCloudinaryConfigured) {
                                "Load scenes/video for Cloudinary, or paste a fallback Video File URL."
                            } else {
                                "Enter Cloudinary Auto-Host credentials or paste a Video File URL first."
                            }
                            updateJob {
                                it.copy(
                                    status = UploadQueueStatus.FAILED,
                                    progress = 1f,
                                    statusDetail = missingUrlMsg
                                )
                            }
                            _uiState.update {
                                it.copy(
                                    isDirectUploadingToYouTube = false,
                                    uploadPipelineStep = 0,
                                    directYouTubeUploadProgress = 0f,
                                    directYouTubeUploadStatus = missingUrlMsg,
                                    toastMessage = missingUrlMsg
                                )
                            }
                            return@launch
                        }
                        state.makeVideoFileUrl
                    }

                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    // STEP 3: Trigger Make.com -> YouTube with JSON body (including scheduleTime)
                    var latestState = _uiState.value
                    if (latestState.youtubeTemplate.baseTagsText.isBlank()) {
                        val defaultTags = MakeWebhookClient.DEFAULT_HINDI_COMEDY_TAGS
                        youtubeTemplateStore.saveBaseTags(defaultTags)
                        _uiState.update { s ->
                            val updatedTemplate = s.youtubeTemplate.copy(baseTagsText = defaultTags)
                            s.copy(
                                youtubeTemplate = updatedTemplate,
                                episode = s.episode.copy(
                                    youtubeMetadata = updatedTemplate.applyToMetadata(
                                        s.episode.youtubeMetadata,
                                        s.youtubeEpisodeMainTitle
                                    )
                                )
                            )
                        }
                        latestState = _uiState.value
                    }
                    val cleanMainTitle = latestState.youtubeEpisodeMainTitle.ifBlank {
                        cleanEpisodeTitleForDisplay(latestState.episode.title)
                    }
                    val uploadMetadata = latestState.youtubeTemplate.applyToMetadata(
                        baseMetadata = latestState.episode.youtubeMetadata,
                        episodeMainTitle = cleanMainTitle,
                        episode = latestState.episode,
                        customRigs = latestState.customRigs
                    )

                    if (videoUrlToSend.isBlank() ||
                        (!videoUrlToSend.startsWith("https://", ignoreCase = true) &&
                            !videoUrlToSend.startsWith("http://", ignoreCase = true))
                    ) {
                        val missingMsg = "Cloudinary MP4 URL is missing or empty — stopped before calling Make.com webhook."
                        updateJob {
                            it.copy(
                                status = UploadQueueStatus.FAILED,
                                progress = 1f,
                                statusDetail = missingMsg
                            )
                        }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                uploadPipelineStep = 0,
                                directYouTubeUploadProgress = 0f,
                                directYouTubeUploadStatus = missingMsg,
                                toastMessage = missingMsg
                            )
                        }
                        return@launch
                    }

                    var mainThumbCloudUrl: String? = null
                    if (latestState.isCloudinaryConfigured) {
                        val mainThumbFile = runCatching { saveThumbnailToFile(saveToGallery = false) }.getOrNull()
                        if (mainThumbFile != null && mainThumbFile.exists() && mainThumbFile.length() > 0L) {
                            val thumbRes = makeWebhookClient.uploadImageToCloudinaryUnsigned(
                                cloudName = latestState.cloudinaryCloudName,
                                uploadPreset = latestState.cloudinaryUploadPreset,
                                imageFile = mainThumbFile,
                                onRegisterCall = { call -> activeUploadCall.set(call) },
                                isCancelled = { uploadCancelledFlag.get() }
                            )
                            if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")
                            mainThumbCloudUrl = thumbRes.secureUrl
                        }
                    }

                    val sendingMsg = "Step 3/3 • Triggering Make.com -> YouTube..."
                    updateJob {
                        it.copy(
                            status = UploadQueueStatus.RENDERING,
                            progress = 0.88f,
                            statusDetail = sendingMsg
                        )
                    }
                    _uiState.update {
                        it.copy(
                            uploadPipelineStep = 3,
                            directYouTubeUploadProgress = 0.88f,
                            directYouTubeUploadStatus = sendingMsg
                        )
                    }

                    val webhookResult = makeWebhookClient.sendUrlToAutomation(
                        webhookUrl = latestState.makeWebhookUrl,
                        rawVideoFileUrl = videoUrlToSend,
                        title = uploadMetadata.title,
                        description = uploadMetadata.description,
                        tags = uploadMetadata.tags,
                        privacy = latestState.selectedPrivacy,
                        scheduleTime = scheduledIso.orEmpty(),
                        isShort = false,
                        alsoInstagram = false,
                        thumbnailUrl = mainThumbCloudUrl,
                        onProgress = { pct ->
                            if (uploadCancelledFlag.get()) return@sendUrlToAutomation
                            val combined = (0.88f + pct * 0.12f).coerceIn(0.88f, 1f)
                            updateJob { it.copy(progress = combined, statusDetail = sendingMsg) }
                            _uiState.update { s ->
                                s.copy(
                                    uploadPipelineStep = 3,
                                    directYouTubeUploadProgress = combined,
                                    directYouTubeUploadStatus = sendingMsg
                                )
                            }
                        },
                        onRegisterCall = { call -> activeUploadCall.set(call) },
                        isCancelled = { uploadCancelledFlag.get() }
                    )

                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    if (webhookResult.success) {
                        val publishedMsg = if (scheduledIso != null) {
                            "✅ Scheduled on Deshi Katha YouTube ($scheduledIso)!"
                        } else {
                            "🎉 Published to Deshi Katha YouTube!"
                        }
                        val finalStatus = if (scheduledIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED
                        val successDetail = webhookResult.youtubeUrl?.let { "$publishedMsg ($it)" } ?: publishedMsg
                        updateJob {
                            it.copy(
                                status = finalStatus,
                                progress = 1f,
                                statusDetail = successDetail,
                                youtubeVideoId = webhookResult.youtubeVideoId
                            )
                        }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                uploadPipelineStep = 4,
                                directYouTubeUploadProgress = 1f,
                                directYouTubeUploadStatus = publishedMsg,
                                lastUploadedYouTubeUrl = webhookResult.youtubeUrl,
                                toastMessage = publishedMsg
                            )
                        }
                    } else {
                        updateJob {
                            it.copy(
                                status = UploadQueueStatus.FAILED,
                                progress = 1f,
                                statusDetail = webhookResult.message
                            )
                        }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                uploadPipelineStep = 0,
                                directYouTubeUploadProgress = 0f,
                                directYouTubeUploadStatus = webhookResult.message,
                                toastMessage = webhookResult.message
                            )
                        }
                    }
                    return@launch
                }

                // Path B: Optional Direct YouTube Data API v3 OAuth Fallback
                val readyExternal = state.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
                val readyRendered = state.exportState.lastExported?.file?.takeIf { it.exists() && it.length() > 0L }
                val videoFile = readyExternal ?: readyRendered ?: run {
                    if (state.episode.scenes.isEmpty()) {
                        error("Paste your Make.com Webhook URL + Video File URL in the YouTube tab, or load scenes.")
                    }
                    updateJob {
                        it.copy(
                            status = UploadQueueStatus.RENDERING,
                            progress = 0.08f,
                            statusDetail = "Rendering ${qualityPreset.shortBadge} MP4 before upload..."
                        )
                    }
                    _uiState.update {
                        it.copy(
                            directYouTubeUploadProgress = 0.08f,
                            directYouTubeUploadStatus = "Rendering ${qualityPreset.shortBadge} MP4 before upload..."
                        )
                    }
                    val useVoiceover = state.hasActiveVoiceover
                    val exported = VideoExporter.exportEpisodeToMp4(
                        context = getApplication(),
                        episode = state.episode,
                        customRigs = state.customRigs,
                        audioEngine = audioEngine,
                        sfxEnabled = state.sfxEnabled,
                        showSubtitles = state.showSubtitles,
                        introConfig = state.introConfig,
                        syncOffsetMs = state.syncOffsetMs,
                        voiceoverDurationMs = if (useVoiceover) state.voiceoverTrack?.durationMs else null,
                        voiceoverEnvelope = if (useVoiceover) state.voiceoverTrack?.amplitudeEnvelope else null,
                        lipSyncAnalysis = if (useVoiceover) state.voiceoverTrack?.lipSyncAnalysis else null,
                        audioFilePath = if (useVoiceover) state.voiceoverTrack?.localAudioFilePath else null,
                        customAssets = state.customAssets,
                        qualityPreset = qualityPreset,
                        stageRenderMode = state.stageRenderMode,
                        stageAspectPreset = state.stageAspectPreset,
                        viralFxConfig = state.viralFxConfig
                    ) { pct, label ->
                        val overall = (0.08f + pct * 0.42f).coerceIn(0.08f, 0.50f)
                        updateJob { it.copy(progress = overall, statusDetail = label) }
                        _uiState.update { s ->
                            s.copy(directYouTubeUploadProgress = overall, directYouTubeUploadStatus = label)
                        }
                    }
                    _uiState.update { it.copy(exportState = it.exportState.copy(lastExported = exported)) }
                    exported.file
                }

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                val latestState = _uiState.value
                val cleanMainTitle = latestState.youtubeEpisodeMainTitle.ifBlank {
                    cleanEpisodeTitleForDisplay(latestState.episode.title)
                }
                val uploadMetadata = latestState.youtubeTemplate.applyToMetadata(
                    baseMetadata = latestState.episode.youtubeMetadata,
                    episodeMainTitle = cleanMainTitle,
                    episode = latestState.episode,
                    customRigs = latestState.customRigs
                )

                // Fallback: Direct YouTube Data API v3 OAuth if Make.com Webhook URL is blank
                if (latestState.oauthAccessToken.isBlank()) {
                    val missingMsg = "Paste your Make.com Webhook URL in the YouTube tab first."
                    updateJob {
                        it.copy(
                            status = UploadQueueStatus.FAILED,
                            progress = 1f,
                            statusDetail = missingMsg
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            directYouTubeUploadProgress = 0f,
                            directYouTubeUploadStatus = missingMsg,
                            toastMessage = missingMsg
                        )
                    }
                    return@launch
                }

                updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.52f, statusDetail = "Uploading ${videoFile.name} to YouTube (Resumable API)...") }
                _uiState.update {
                    it.copy(
                        directYouTubeUploadProgress = 0.52f,
                        directYouTubeUploadStatus = "Uploading to YouTube: 0%"
                    )
                }

                val result = youtubeClient.uploadVideo(
                    accessToken = latestState.oauthAccessToken,
                    videoFile = videoFile,
                    metadata = uploadMetadata,
                    privacyStatus = latestState.selectedPrivacy,
                    scheduledPublishIso = scheduledIso,
                    onProgress = { uploadFrac ->
                        if (uploadCancelledFlag.get()) return@uploadVideo
                        val pctInt = (uploadFrac * 100f).toInt().coerceIn(0, 100)
                        val queueFrac = (0.52f + uploadFrac * 0.48f).coerceIn(0.52f, 0.99f)
                        updateJob {
                            it.copy(
                                progress = queueFrac,
                                statusDetail = "Uploading to YouTube: $pctInt%"
                            )
                        }
                        _uiState.update { s ->
                            s.copy(
                                directYouTubeUploadProgress = uploadFrac,
                                directYouTubeUploadStatus = "Uploading to YouTube: $pctInt%"
                            )
                        }
                    },
                    onRegisterCall = { call -> activeUploadCall.set(call) },
                    isCancelled = { uploadCancelledFlag.get() }
                )

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                if (result.success) {
                    val finalStatus = if (scheduledIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED
                    val ytUrl = result.videoUrl ?: result.videoId?.let { "https://youtu.be/$it" }
                    updateJob {
                        it.copy(
                            status = finalStatus,
                            progress = 1f,
                            statusDetail = result.message,
                            youtubeVideoId = result.videoId
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            directYouTubeUploadProgress = 1f,
                            directYouTubeUploadStatus = result.message,
                            lastUploadedYouTubeUrl = ytUrl,
                            toastMessage = result.message
                        )
                    }
                } else {
                    updateJob {
                        it.copy(
                            status = UploadQueueStatus.FAILED,
                            progress = 1f,
                            statusDetail = result.message
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            directYouTubeUploadProgress = 0f,
                            directYouTubeUploadStatus = result.message,
                            toastMessage = result.message
                        )
                    }
                }
            } catch (_: CancellationException) {
                updateJob {
                    it.copy(
                        status = UploadQueueStatus.FAILED,
                        progress = 0f,
                        statusDetail = "Upload cancelled"
                    )
                }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = "Upload cancelled",
                        toastMessage = "Upload cancelled"
                    )
                }
            } catch (e: Exception) {
                if (uploadCancelledFlag.get()) return@launch
                Log.e(TAG, "YouTube upload job failed", e)
                val msg = e.localizedMessage ?: "Upload pipeline failed."
                updateJob {
                    it.copy(
                        status = UploadQueueStatus.FAILED,
                        progress = 1f,
                        statusDetail = msg
                    )
                }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = msg,
                        toastMessage = msg
                    )
                }
            } finally {
                activeUploadCall.set(null)
            }
        }
    }

    // =========================================================================
    // OPTIONAL VIRAL FX PACK (100% Toggle-Controlled, Persisted, Default = OFF)
    // =========================================================================

    private fun viralFxPrefs() = getApplication<Application>()
        .getSharedPreferences("deshi_katha_viral_fx_prefs", Context.MODE_PRIVATE)

    private fun loadPersistedViralFxConfig(): ViralFxConfig {
        val prefs = viralFxPrefs()
        return ViralFxConfig(
            masterEnabled = prefs.getBoolean("master_enabled", false),
            breakingNewsTickerEnabled = prefs.getBoolean("breaking_news_enabled", false),
            noticeBoardShoutoutsEnabled = prefs.getBoolean("notice_board_shoutouts_enabled", false),
            easterEggsEnabled = prefs.getBoolean("easter_eggs_enabled", false),
            viewerShoutoutsRaw = prefs.getString("viewer_shoutouts_raw", "") ?: ""
        )
    }

    private fun persistViralFxConfig(config: ViralFxConfig) {
        viralFxPrefs().edit()
            .putBoolean("master_enabled", config.masterEnabled)
            .putBoolean("breaking_news_enabled", config.breakingNewsTickerEnabled)
            .putBoolean("notice_board_shoutouts_enabled", config.noticeBoardShoutoutsEnabled)
            .putBoolean("easter_eggs_enabled", config.easterEggsEnabled)
            .putString("viewer_shoutouts_raw", config.viewerShoutoutsRaw)
            .apply()
    }

    fun toggleViralFxMaster(enabled: Boolean) {
        _uiState.update { state ->
            val current = state.viralFxConfig
            val updated = if (enabled) {
                // Single tap ON activates all 3 viral overlays cleanly at once
                current.copy(
                    masterEnabled = true,
                    breakingNewsTickerEnabled = true,
                    noticeBoardShoutoutsEnabled = true,
                    easterEggsEnabled = true
                )
            } else {
                current.copy(masterEnabled = false)
            }
            persistViralFxConfig(updated)
            state.copy(
                viralFxConfig = updated,
                toastMessage = if (enabled) "✨ Viral FX Pack ON (Ticker • Shoutouts • Easter Eggs)" else "Viral FX Pack OFF (Clean mode)"
            )
        }
    }

    fun toggleBreakingNewsTicker(enabled: Boolean) {
        _uiState.update { state ->
            val next = state.viralFxConfig.copy(
                breakingNewsTickerEnabled = enabled
            ).let { cfg ->
                val anyOn = cfg.breakingNewsTickerEnabled || cfg.noticeBoardShoutoutsEnabled || cfg.easterEggsEnabled
                cfg.copy(masterEnabled = if (enabled) true else (cfg.masterEnabled && anyOn))
            }
            persistViralFxConfig(next)
            state.copy(viralFxConfig = next)
        }
    }

    fun toggleNoticeBoardShoutouts(enabled: Boolean) {
        _uiState.update { state ->
            val next = state.viralFxConfig.copy(
                noticeBoardShoutoutsEnabled = enabled
            ).let { cfg ->
                val anyOn = cfg.breakingNewsTickerEnabled || cfg.noticeBoardShoutoutsEnabled || cfg.easterEggsEnabled
                cfg.copy(masterEnabled = if (enabled) true else (cfg.masterEnabled && anyOn))
            }
            persistViralFxConfig(next)
            state.copy(viralFxConfig = next)
        }
    }

    fun toggleEasterEggs(enabled: Boolean) {
        _uiState.update { state ->
            val next = state.viralFxConfig.copy(
                easterEggsEnabled = enabled
            ).let { cfg ->
                val anyOn = cfg.breakingNewsTickerEnabled || cfg.noticeBoardShoutoutsEnabled || cfg.easterEggsEnabled
                cfg.copy(masterEnabled = if (enabled) true else (cfg.masterEnabled && anyOn))
            }
            persistViralFxConfig(next)
            state.copy(viralFxConfig = next)
        }
    }

    fun updateViewerShoutouts(raw: String) {
        _uiState.update { state ->
            val updated = state.viralFxConfig.copy(viewerShoutoutsRaw = raw)
            persistViralFxConfig(updated)
            state.copy(viralFxConfig = updated)
        }
    }

    // =========================================================================
    // OPTIONAL 1-CLICK 30s SHORT (9:16) EXPORT & DIRECT YOUTUBE SHORTS UPLOAD
    // =========================================================================

    fun export30sShort() {
        val initialState = _uiState.value
        if (initialState.exportState.isExporting || initialState.isDirectUploadingToYouTube) return
        if (initialState.episode.scenes.isEmpty() || initialState.isExtractingAudio) {
            _uiState.update { it.copy(toastMessage = "Load an episode first before exporting a 30s Short.") }
            return
        }
        pausePlayback()

        val segments = initialState.timelineSegments.ifEmpty { VideoExporter.buildTimelineSegments(initialState.episode) }
        val totalEpisodeMs = maxOf(
            segments.lastOrNull()?.endMs ?: 0L,
            if (initialState.hasActiveVoiceover) initialState.voiceoverTrack?.durationMs ?: 0L else 0L
        ).coerceAtLeast(3_000L)
        val clipWindow = ViralSignatureFxEngine.selectViralShortClipWindow(
            episode = initialState.episode,
            segments = segments,
            totalDurationMs = totalEpisodeMs
        )
        val clipSec = ((clipWindow.endMs - clipWindow.startMs) / 1000L).coerceAtLeast(1L)

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExportingShort = true,
                    exportState = ExportUiState(
                        isExporting = true,
                        progress = 0.02f,
                        statusText = "📱 Auto-clipped ${clipSec}s punchline • Rendering 9:16 Short (1080×1920)..."
                    )
                )
            }
            try {
                val state = _uiState.value
                val useVoiceover = state.hasActiveVoiceover
                val result = VideoExporter.exportEpisodeToMp4(
                    context = getApplication(),
                    episode = state.episode,
                    customRigs = state.customRigs,
                    audioEngine = audioEngine,
                    sfxEnabled = state.sfxEnabled,
                    showSubtitles = true,
                    introConfig = state.introConfig,
                    syncOffsetMs = state.syncOffsetMs,
                    voiceoverDurationMs = if (useVoiceover) state.voiceoverTrack?.durationMs else null,
                    voiceoverEnvelope = if (useVoiceover) state.voiceoverTrack?.amplitudeEnvelope else null,
                    lipSyncAnalysis = if (useVoiceover) state.voiceoverTrack?.lipSyncAnalysis else null,
                    audioFilePath = if (useVoiceover) state.voiceoverTrack?.localAudioFilePath else null,
                    customAssets = state.customAssets,
                    qualityPreset = RenderQualityPreset.YOUTUBE_AUTO_1080,
                    stageRenderMode = state.stageRenderMode,
                    stageAspectPreset = StageAspectPreset.PORTRAIT_9_16,
                    viralFxConfig = state.viralFxConfig,
                    clipWindowMs = clipWindow.startMs..clipWindow.endMs,
                    isShortClipExport = true,
                    onStats = { sizeMb ->
                        _uiState.update {
                            it.copy(exportState = it.exportState.copy(currentFileSizeMb = sizeMb))
                        }
                    }
                ) { pct, label ->
                    _uiState.update {
                        it.copy(exportState = it.exportState.copy(progress = pct, statusText = "📱 9:16 Short • $label"))
                    }
                }
                val sizeStr = String.format("%.1f", result.fileSizeMb)
                val savedMsg = "✅ 30s Short (9:16) saved to Gallery ($sizeStr MB, ${result.width}×${result.height})"
                _uiState.update {
                    it.copy(
                        isExportingShort = false,
                        exportState = ExportUiState(
                            isExporting = false,
                            progress = 1f,
                            currentFileSizeMb = result.fileSizeMb,
                            statusText = savedMsg,
                            lastExported = result
                        ),
                        toastMessage = savedMsg
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExportingShort = false,
                        exportState = it.exportState.copy(
                            isExporting = false,
                            progress = 0f,
                            statusText = "Short render cancelled"
                        ),
                        toastMessage = "Short render cancelled"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "30s Short export failed", e)
                val err = e.localizedMessage ?: "Failed to export 30s Short."
                _uiState.update {
                    it.copy(
                        isExportingShort = false,
                        exportState = it.exportState.copy(
                            isExporting = false,
                            errorMessage = err,
                            statusText = err
                        ),
                        toastMessage = err
                    )
                }
            }
        }
    }

    fun renderAndUploadShortToYouTube() {
        val state = _uiState.value
        if (state.isDirectUploadingToYouTube || state.exportState.isExporting) return
        if (state.episode.scenes.isEmpty() || state.isExtractingAudio) {
            _uiState.update { it.copy(toastMessage = "Load an episode first before uploading a YouTube Short.") }
            return
        }
        pausePlayback()

        val useWebhook = state.isMakeWebhookConnected
        if (useWebhook && !state.isCloudinaryConfigured) {
            _uiState.update {
                it.copy(toastMessage = "Configure Cloudinary Auto-Host in the YouTube tab to upload Shorts via Make.com.")
            }
            return
        }
        if (!useWebhook && state.oauthAccessToken.isBlank()) {
            _uiState.update {
                it.copy(toastMessage = "Connect Make.com + Cloudinary or YouTube OAuth in the YouTube tab first.")
            }
            return
        }

        val segments = state.timelineSegments.ifEmpty { VideoExporter.buildTimelineSegments(state.episode) }
        val totalEpisodeMs = maxOf(
            segments.lastOrNull()?.endMs ?: 0L,
            if (state.hasActiveVoiceover) state.voiceoverTrack?.durationMs ?: 0L else 0L
        ).coerceAtLeast(3_000L)
        val clipWindow = ViralSignatureFxEngine.selectViralShortClipWindow(
            episode = state.episode,
            segments = segments,
            totalDurationMs = totalEpisodeMs
        )
        val shortMetadata = ViralSignatureFxEngine.buildYouTubeShortMetadata(state.episode, clipWindow)
        val snap = DailyPublishScheduler.evaluate()
        val shortSlot = state.shortPublishSlots[1] ?: snap.defaultShortSlotForClip(1, state.dailyPublishMode)
        val shortScheduleIso = snap.resolveShortPublishAtIso(shortSlot)
        val shortPrivacy = snap.resolveShortPrivacy(shortSlot, state.selectedPrivacy)
        val jobId = "yt_short_${UUID.randomUUID().toString().take(8)}"
        val initialStatus = "Step 1/3 • Auto-clipping & rendering 9:16 YouTube Short..."

        val initialJob = YouTubeUploadJob(
            jobId = jobId,
            episodeTitle = shortMetadata.title,
            scheduledTimeIso = shortScheduleIso,
            privacyStatus = shortPrivacy,
            status = UploadQueueStatus.QUEUED,
            progress = 0.04f,
            statusDetail = initialStatus
        )
        uploadCancelledFlag.set(false)
        _uiState.update {
            it.copy(
                uploadQueue = listOf(initialJob) + it.uploadQueue,
                isDirectUploadingToYouTube = true,
                isExportingShort = true,
                uploadPipelineStep = 1,
                directYouTubeUploadProgress = 0.04f,
                directYouTubeUploadStatus = initialStatus,
                lastUploadedYouTubeUrl = null
            )
        }

        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            fun updateJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                _uiState.update { s ->
                    s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == jobId) transform(it) else it })
                }
            }

            try {
                // STEP 1: Render 9:16 30s Short MP4 (1080x1920, 24fps CFR H.264 + sliced 48kHz AAC)
                val useVoiceover = state.hasActiveVoiceover
                val exportedShort = VideoExporter.exportEpisodeToMp4(
                    context = getApplication(),
                    episode = state.episode,
                    customRigs = state.customRigs,
                    audioEngine = audioEngine,
                    sfxEnabled = state.sfxEnabled,
                    showSubtitles = true,
                    introConfig = state.introConfig,
                    syncOffsetMs = state.syncOffsetMs,
                    voiceoverDurationMs = if (useVoiceover) state.voiceoverTrack?.durationMs else null,
                    voiceoverEnvelope = if (useVoiceover) state.voiceoverTrack?.amplitudeEnvelope else null,
                    lipSyncAnalysis = if (useVoiceover) state.voiceoverTrack?.lipSyncAnalysis else null,
                    audioFilePath = if (useVoiceover) state.voiceoverTrack?.localAudioFilePath else null,
                    customAssets = state.customAssets,
                    qualityPreset = RenderQualityPreset.YOUTUBE_AUTO_1080,
                    stageRenderMode = state.stageRenderMode,
                    stageAspectPreset = StageAspectPreset.PORTRAIT_9_16,
                    viralFxConfig = state.viralFxConfig,
                    clipWindowMs = clipWindow.startMs..clipWindow.endMs,
                    isShortClipExport = true,
                    onStats = { sizeMb ->
                        _uiState.update { s -> s.copy(exportState = s.exportState.copy(currentFileSizeMb = sizeMb)) }
                    }
                ) { pct, label ->
                    val overall = (0.04f + pct * 0.36f).coerceIn(0.04f, 0.40f)
                    val stepMsg = "Step 1/3 • Short 9:16 • $label"
                    updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = overall, statusDetail = stepMsg) }
                    _uiState.update { s ->
                        s.copy(
                            uploadPipelineStep = 1,
                            directYouTubeUploadProgress = overall,
                            directYouTubeUploadStatus = stepMsg
                        )
                    }
                }

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                val shortFile = exportedShort.file
                val fileMbStr = String.format("%.1f", exportedShort.fileSizeMb)
                _uiState.update {
                    it.copy(
                        isExportingShort = false,
                        exportState = ExportUiState(
                            isExporting = false,
                            progress = 1f,
                            currentFileSizeMb = exportedShort.fileSizeMb,
                            statusText = "✅ 9:16 Short Ready ($fileMbStr MB)",
                            lastExported = exportedShort
                        )
                    )
                }

                // PATH A: Cloudinary -> Make.com -> YouTube Shorts
                if (useWebhook) {
                    val cloudMsg = "Step 2/3 • Uploading 9:16 Short ($fileMbStr MB) to Cloud..."
                    updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.42f, statusDetail = cloudMsg) }
                    _uiState.update {
                        it.copy(
                            uploadPipelineStep = 2,
                            directYouTubeUploadProgress = 0.42f,
                            directYouTubeUploadStatus = cloudMsg
                        )
                    }

                    val cloudResult = makeWebhookClient.uploadVideoToCloudinaryUnsigned(
                        cloudName = state.cloudinaryCloudName,
                        uploadPreset = state.cloudinaryUploadPreset,
                        videoFile = shortFile,
                        onProgress = { uploadFrac ->
                            if (uploadCancelledFlag.get()) return@uploadVideoToCloudinaryUnsigned
                            val pctInt = (uploadFrac * 100f).toInt().coerceIn(0, 100)
                            val combined = (0.42f + uploadFrac * 0.42f).coerceIn(0.42f, 0.84f)
                            val msg = "Step 2/3 • Short Cloud Upload: $pctInt% ($fileMbStr MB)"
                            updateJob { it.copy(progress = combined, statusDetail = msg) }
                            _uiState.update { s ->
                                s.copy(
                                    uploadPipelineStep = 2,
                                    directYouTubeUploadProgress = combined,
                                    directYouTubeUploadStatus = msg
                                )
                            }
                        },
                        onRegisterCall = { call -> activeUploadCall.set(call) },
                        isCancelled = { uploadCancelledFlag.get() }
                    )

                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    if (!cloudResult.success || cloudResult.secureUrl.isNullOrBlank()) {
                        updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = cloudResult.message) }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                isExportingShort = false,
                                uploadPipelineStep = 0,
                                directYouTubeUploadProgress = 0f,
                                directYouTubeUploadStatus = cloudResult.message,
                                toastMessage = cloudResult.message
                            )
                        }
                        return@launch
                    }

                    var shortThumbCloudUrl: String? = null
                    val firstAutoShort = state.autoGeneratedShorts.firstOrNull()
                    if (firstAutoShort != null && state.isCloudinaryConfigured) {
                        val shortThumbFile = runCatching {
                            withContext(Dispatchers.Default) {
                                val fullBmp = ViralSignatureFxEngine.renderShortThumbnailBitmap(
                                    episode = state.episode,
                                    clip = firstAutoShort,
                                    customRigs = state.customRigs,
                                    customAssets = state.customAssets,
                                    renderMode = state.stageRenderMode,
                                    viralFxConfig = state.viralFxConfig,
                                    introConfig = state.introConfig,
                                    targetWidth = 1080,
                                    targetHeight = 1920
                                )
                                try {
                                    VideoExporter.saveShortThumbnailJpeg(
                                        context = getApplication(),
                                        bitmap = fullBmp,
                                        shortIndex = firstAutoShort.index,
                                        clipHook = firstAutoShort.hookHeadline,
                                        saveToGallery = false
                                    )
                                } finally {
                                    fullBmp.recycle()
                                }
                            }
                        }.getOrNull()
                        if (shortThumbFile != null && shortThumbFile.exists() && shortThumbFile.length() > 0L) {
                            val thumbRes = makeWebhookClient.uploadImageToCloudinaryUnsigned(
                                cloudName = state.cloudinaryCloudName,
                                uploadPreset = state.cloudinaryUploadPreset,
                                imageFile = shortThumbFile,
                                onRegisterCall = { call -> activeUploadCall.set(call) },
                                isCancelled = { uploadCancelledFlag.get() }
                            )
                            if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")
                            shortThumbCloudUrl = thumbRes.secureUrl
                        }
                    }

                    val sendingMsg = if (shortScheduleIso != null) {
                        "Step 3/3 • Scheduling #Shorts (${shortSlot.label})..."
                    } else {
                        "Step 3/3 • Publishing #Shorts to YouTube ($shortPrivacy)..."
                    }
                    updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.86f, statusDetail = sendingMsg) }
                    _uiState.update {
                        it.copy(
                            lastCloudinarySecureUrl = cloudResult.secureUrl,
                            uploadPipelineStep = 3,
                            directYouTubeUploadProgress = 0.86f,
                            directYouTubeUploadStatus = sendingMsg
                        )
                    }

                    val webhookResult = makeWebhookClient.sendUrlToAutomation(
                        webhookUrl = state.makeWebhookUrl,
                        rawVideoFileUrl = cloudResult.secureUrl,
                        title = shortMetadata.title,
                        description = shortMetadata.description,
                        tags = shortMetadata.tags,
                        privacy = shortPrivacy,
                        scheduleTime = shortScheduleIso.orEmpty(),
                        madeForKids = false,
                        isShort = true,
                        thumbnailUrl = shortThumbCloudUrl,
                        alsoInstagram = state.alsoPostShortsToInstagramReels,
                        instagramCaption = ViralSignatureFxEngine.buildInstagramReelsCaption(
                            episode = state.episode,
                            peakLine = clipWindow.peakLine,
                            hookHeadline = clipWindow.hookHeadline
                        ),
                        onProgress = { pct ->
                            if (uploadCancelledFlag.get()) return@sendUrlToAutomation
                            val combined = (0.86f + pct * 0.14f).coerceIn(0.86f, 1f)
                            updateJob { it.copy(progress = combined, statusDetail = sendingMsg) }
                            _uiState.update { s ->
                                s.copy(
                                    uploadPipelineStep = 3,
                                    directYouTubeUploadProgress = combined,
                                    directYouTubeUploadStatus = sendingMsg
                                )
                            }
                        },
                        onRegisterCall = { call -> activeUploadCall.set(call) },
                        isCancelled = { uploadCancelledFlag.get() }
                    )

                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    if (webhookResult.success) {
                        val shortsUrl = webhookResult.youtubeVideoId
                            ?.takeIf { it.isNotBlank() }
                            ?.let { "https://youtube.com/shorts/$it" }
                            ?: webhookResult.youtubeUrl
                        val publishedMsg = if (shortScheduleIso != null) {
                            "⏰ YouTube Short Scheduled for ${shortSlot.label}!"
                        } else {
                            "🚀 YouTube Short Published! ($shortPrivacy)"
                        }
                        updateJob {
                            it.copy(
                                status = if (shortScheduleIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                                progress = 1f,
                                statusDetail = shortsUrl?.let { "$publishedMsg • $it" } ?: publishedMsg,
                                youtubeVideoId = webhookResult.youtubeVideoId
                            )
                        }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                isExportingShort = false,
                                uploadPipelineStep = 4,
                                directYouTubeUploadProgress = 1f,
                                directYouTubeUploadStatus = publishedMsg,
                                lastUploadedYouTubeUrl = shortsUrl,
                                toastMessage = publishedMsg
                            )
                        }
                    } else {
                        updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = webhookResult.message) }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                isExportingShort = false,
                                uploadPipelineStep = 0,
                                directYouTubeUploadProgress = 0f,
                                directYouTubeUploadStatus = webhookResult.message,
                                toastMessage = webhookResult.message
                            )
                        }
                    }
                    return@launch
                }

                // PATH B: Direct YouTube Data API v3 Resumable Upload for 9:16 Short
                val directMsg = "Uploading 9:16 Short to YouTube (0%)..."
                updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.45f, statusDetail = directMsg) }
                _uiState.update {
                    it.copy(
                        uploadPipelineStep = 2,
                        directYouTubeUploadProgress = 0.45f,
                        directYouTubeUploadStatus = directMsg
                    )
                }

                val uploadResult = youtubeClient.uploadVideo(
                    accessToken = state.oauthAccessToken,
                    videoFile = shortFile,
                    metadata = shortMetadata,
                    privacyStatus = shortPrivacy,
                    scheduledPublishIso = shortScheduleIso,
                    onProgress = { frac ->
                        if (uploadCancelledFlag.get()) return@uploadVideo
                        val pctInt = (frac * 100f).toInt().coerceIn(0, 100)
                        val combined = (0.45f + frac * 0.55f).coerceIn(0.45f, 0.99f)
                        val msg = "Uploading Short to YouTube: $pctInt%"
                        updateJob { it.copy(progress = combined, statusDetail = msg) }
                        _uiState.update { s ->
                            s.copy(
                                directYouTubeUploadProgress = combined,
                                directYouTubeUploadStatus = msg
                            )
                        }
                    },
                    onRegisterCall = { call -> activeUploadCall.set(call) },
                    isCancelled = { uploadCancelledFlag.get() }
                )

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                if (uploadResult.success) {
                    val shortsUrl = uploadResult.videoId
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "https://youtube.com/shorts/$it" }
                        ?: uploadResult.videoUrl
                    val publishedMsg = if (shortScheduleIso != null) {
                        "⏰ YouTube Short Scheduled for ${shortSlot.label}!"
                    } else {
                        "🚀 YouTube Short Published!"
                    }
                    updateJob {
                        it.copy(
                            status = if (shortScheduleIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                            progress = 1f,
                            statusDetail = shortsUrl ?: publishedMsg,
                            youtubeVideoId = uploadResult.videoId
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            isExportingShort = false,
                            uploadPipelineStep = 4,
                            directYouTubeUploadProgress = 1f,
                            directYouTubeUploadStatus = publishedMsg,
                            lastUploadedYouTubeUrl = shortsUrl,
                            toastMessage = publishedMsg
                        )
                    }
                } else {
                    updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = uploadResult.message) }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            isExportingShort = false,
                            uploadPipelineStep = 0,
                            directYouTubeUploadProgress = 0f,
                            directYouTubeUploadStatus = uploadResult.message,
                            toastMessage = uploadResult.message
                        )
                    }
                }
            } catch (_: CancellationException) {
                updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 0f, statusDetail = "Short upload cancelled") }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        isExportingShort = false,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = "Upload cancelled",
                        toastMessage = "Short upload cancelled"
                    )
                }
            } catch (e: Exception) {
                if (uploadCancelledFlag.get()) return@launch
                Log.e(TAG, "YouTube Short upload failed", e)
                val msg = e.localizedMessage ?: "YouTube Short upload failed."
                updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = msg) }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        isExportingShort = false,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = msg,
                        toastMessage = msg
                    )
                }
            } finally {
                activeUploadCall.set(null)
            }
        }
    }

    // =========================================================================
    // AUTO-SHORTS STUDIO (2–3 CLIPS + 1080x1920 THUMBNAILS + 9:16 PREVIEW + UPLOAD)
    // =========================================================================

    fun openShortPreview(clip: ViralSignatureFxEngine.AutoGeneratedShortClip) {
        pausePlayback()
        val state = _uiState.value
        val startGlobalMs = (state.introConfig.totalIntroOffsetMs + clip.startMs)
            .coerceIn(0L, resolveTotalDurationMs(state))
        _uiState.update {
            it.copy(
                previewingShortClip = clip,
                playheadMs = startGlobalMs
            )
        }
        updatePlayheadInternal(startGlobalMs, triggerAudio = false)
        startPlayback()
    }

    fun closeShortPreview() {
        pausePlayback()
        _uiState.update { it.copy(previewingShortClip = null) }
    }

    fun seekShortPreview(localClipMs: Long) {
        val state = _uiState.value
        val clip = state.previewingShortClip ?: return
        val clipDur = (clip.endMs - clip.startMs).coerceAtLeast(1_000L)
        val clampedLocal = localClipMs.coerceIn(0L, clipDur)
        val targetGlobal = state.introConfig.totalIntroOffsetMs + clip.startMs + clampedLocal
        seekToMs(targetGlobal)
    }

    fun saveShortThumbnailToGallery(clip: ViralSignatureFxEngine.AutoGeneratedShortClip) {
        viewModelScope.launch {
            val state = _uiState.value
            _uiState.update { it.copy(toastMessage = "Rendering 1080×1920 Shorts Thumbnail #${clip.index}...") }
            val result = runCatching {
                val fullBmp = withContext(Dispatchers.Default) {
                    ViralSignatureFxEngine.renderShortThumbnailBitmap(
                        episode = state.episode,
                        clip = clip,
                        customRigs = state.customRigs,
                        customAssets = state.customAssets,
                        renderMode = state.stageRenderMode,
                        viralFxConfig = state.viralFxConfig,
                        introConfig = state.introConfig,
                        targetWidth = 1080,
                        targetHeight = 1920
                    )
                }
                try {
                    VideoExporter.saveShortThumbnailJpeg(
                        context = getApplication(),
                        bitmap = fullBmp,
                        shortIndex = clip.index,
                        clipHook = clip.hookHeadline,
                        saveToGallery = true
                    )
                } finally {
                    fullBmp.recycle()
                }
            }
            result.onSuccess { savedFile ->
                _uiState.update {
                    it.copy(toastMessage = "💾 Saved Short #${clip.index} Thumbnail (1080×1920) to Pictures/DeshiKathaShorts (${savedFile.name})")
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed to save Short thumbnail", err)
                _uiState.update {
                    it.copy(toastMessage = "Failed to save Short thumbnail: ${err.localizedMessage}")
                }
            }
        }
    }

    fun uploadAutoShortWithThumbnail(clip: ViralSignatureFxEngine.AutoGeneratedShortClip) {
        val state = _uiState.value
        if (state.isDirectUploadingToYouTube || state.exportState.isExporting) return
        if (state.episode.scenes.isEmpty() || state.isExtractingAudio) {
            _uiState.update { it.copy(toastMessage = "Load an episode first before uploading a YouTube Short.") }
            return
        }
        pausePlayback()

        val useWebhook = state.isMakeWebhookConnected
        if (useWebhook && !state.isCloudinaryConfigured) {
            _uiState.update {
                it.copy(toastMessage = "Configure Cloudinary Auto-Host in the YouTube tab to upload Shorts + Thumbnails via Make.com.")
            }
            return
        }
        if (!useWebhook && state.oauthAccessToken.isBlank()) {
            _uiState.update {
                it.copy(toastMessage = "Connect Make.com + Cloudinary or YouTube OAuth in the YouTube tab first.")
            }
            return
        }

        val shortMetadata = clip.youtubeMetadata
        val snap = DailyPublishScheduler.evaluate()
        val shortSlot = state.shortPublishSlots[clip.index] ?: snap.defaultShortSlotForClip(clip.index, state.dailyPublishMode)
        val shortScheduleIso = snap.resolveShortPublishAtIso(shortSlot)
        val shortPrivacy = snap.resolveShortPrivacy(shortSlot, state.selectedPrivacy)
        val jobId = "yt_auto_short_${clip.index}_${UUID.randomUUID().toString().take(6)}"
        val initialStatus = "Short #${clip.index} • Step 1/4: Rendering 9:16 Video + 1080×1920 Thumbnail..."

        val initialJob = YouTubeUploadJob(
            jobId = jobId,
            episodeTitle = shortMetadata.title,
            scheduledTimeIso = shortScheduleIso,
            privacyStatus = shortPrivacy,
            status = UploadQueueStatus.QUEUED,
            progress = 0.04f,
            statusDetail = initialStatus
        )
        uploadCancelledFlag.set(false)
        _uiState.update {
            it.copy(
                uploadQueue = listOf(initialJob) + it.uploadQueue,
                isDirectUploadingToYouTube = true,
                isExportingShort = true,
                uploadingShortId = clip.id,
                uploadPipelineStep = 1,
                directYouTubeUploadProgress = 0.04f,
                directYouTubeUploadStatus = initialStatus,
                lastUploadedYouTubeUrl = null
            )
        }

        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            fun updateJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                _uiState.update { s ->
                    s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == jobId) transform(it) else it })
                }
            }

            fun markClipUploaded(url: String?) {
                if (url.isNullOrBlank()) return
                _uiState.update { s ->
                    s.copy(
                        autoGeneratedShorts = s.autoGeneratedShorts.map { item ->
                            if (item.id == clip.id) item.copy(uploadedShortsUrl = url) else item
                        },
                        previewingShortClip = s.previewingShortClip?.let { prev ->
                            if (prev.id == clip.id) prev.copy(uploadedShortsUrl = url) else prev
                        }
                    )
                }
            }

            try {
                // STEP 1: Render exact slice 9:16 Short MP4 (1080x1920, 24fps CFR H.264 + sliced 48kHz AAC)
                val useVoiceover = state.hasActiveVoiceover
                val exportedShort = VideoExporter.exportEpisodeToMp4(
                    context = getApplication(),
                    episode = state.episode,
                    customRigs = state.customRigs,
                    audioEngine = audioEngine,
                    sfxEnabled = state.sfxEnabled,
                    showSubtitles = true,
                    introConfig = state.introConfig,
                    syncOffsetMs = state.syncOffsetMs,
                    voiceoverDurationMs = if (useVoiceover) state.voiceoverTrack?.durationMs else null,
                    voiceoverEnvelope = if (useVoiceover) state.voiceoverTrack?.amplitudeEnvelope else null,
                    lipSyncAnalysis = if (useVoiceover) state.voiceoverTrack?.lipSyncAnalysis else null,
                    audioFilePath = if (useVoiceover) state.voiceoverTrack?.localAudioFilePath else null,
                    customAssets = state.customAssets,
                    qualityPreset = RenderQualityPreset.YOUTUBE_AUTO_1080,
                    stageRenderMode = state.stageRenderMode,
                    stageAspectPreset = StageAspectPreset.PORTRAIT_9_16,
                    viralFxConfig = state.viralFxConfig,
                    clipWindowMs = clip.startMs..clip.endMs,
                    isShortClipExport = true,
                    onStats = { sizeMb ->
                        _uiState.update { s -> s.copy(exportState = s.exportState.copy(currentFileSizeMb = sizeMb)) }
                    }
                ) { pct, label ->
                    val overall = (0.04f + pct * 0.32f).coerceIn(0.04f, 0.36f)
                    val stepMsg = "Short #${clip.index} • Step 1/4: $label"
                    updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = overall, statusDetail = stepMsg) }
                    _uiState.update { s ->
                        s.copy(
                            uploadPipelineStep = 1,
                            directYouTubeUploadProgress = overall,
                            directYouTubeUploadStatus = stepMsg
                        )
                    }
                }

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                // STEP 2: Render crisp 1080x1920 Shorts Thumbnail JPEG
                val thumbStatus = "Short #${clip.index} • Step 2/4: Rendering 1080×1920 Thumbnail..."
                updateJob { it.copy(progress = 0.38f, statusDetail = thumbStatus) }
                _uiState.update {
                    it.copy(
                        directYouTubeUploadProgress = 0.38f,
                        directYouTubeUploadStatus = thumbStatus
                    )
                }
                val thumbFile = withContext(Dispatchers.Default) {
                    val fullBmp = ViralSignatureFxEngine.renderShortThumbnailBitmap(
                        episode = state.episode,
                        clip = clip,
                        customRigs = state.customRigs,
                        customAssets = state.customAssets,
                        renderMode = state.stageRenderMode,
                        viralFxConfig = state.viralFxConfig,
                        introConfig = state.introConfig,
                        targetWidth = 1080,
                        targetHeight = 1920
                    )
                    try {
                        VideoExporter.saveShortThumbnailJpeg(
                            context = getApplication(),
                            bitmap = fullBmp,
                            shortIndex = clip.index,
                            clipHook = clip.hookHeadline,
                            saveToGallery = true
                        )
                    } finally {
                        fullBmp.recycle()
                    }
                }

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                val shortFile = exportedShort.file
                val fileMbStr = String.format("%.1f", exportedShort.fileSizeMb)
                _uiState.update {
                    it.copy(
                        isExportingShort = false,
                        exportState = ExportUiState(
                            isExporting = false,
                            progress = 1f,
                            currentFileSizeMb = exportedShort.fileSizeMb,
                            statusText = "✅ Short #${clip.index} Ready ($fileMbStr MB) + Thumbnail",
                            lastExported = exportedShort
                        )
                    )
                }

                // PATH A: Cloudinary (Video + Thumbnail Image) -> Make.com -> YouTube Shorts
                if (useWebhook) {
                    val cloudMsg = "Short #${clip.index} • Step 3/4: Uploading Video ($fileMbStr MB) & Thumbnail..."
                    updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.42f, statusDetail = cloudMsg) }
                    _uiState.update {
                        it.copy(
                            uploadPipelineStep = 2,
                            directYouTubeUploadProgress = 0.42f,
                            directYouTubeUploadStatus = cloudMsg
                        )
                    }

                    val videoCloudResult = makeWebhookClient.uploadVideoToCloudinaryUnsigned(
                        cloudName = state.cloudinaryCloudName,
                        uploadPreset = state.cloudinaryUploadPreset,
                        videoFile = shortFile,
                        onProgress = { uploadFrac ->
                            if (uploadCancelledFlag.get()) return@uploadVideoToCloudinaryUnsigned
                            val pctInt = (uploadFrac * 100f).toInt().coerceIn(0, 100)
                            val combined = (0.42f + uploadFrac * 0.34f).coerceIn(0.42f, 0.76f)
                            val msg = "Short #${clip.index} • Cloud Video Upload: $pctInt%"
                            updateJob { it.copy(progress = combined, statusDetail = msg) }
                            _uiState.update { s ->
                                s.copy(
                                    uploadPipelineStep = 2,
                                    directYouTubeUploadProgress = combined,
                                    directYouTubeUploadStatus = msg
                                )
                            }
                        },
                        onRegisterCall = { call -> activeUploadCall.set(call) },
                        isCancelled = { uploadCancelledFlag.get() }
                    )

                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    if (!videoCloudResult.success || videoCloudResult.secureUrl.isNullOrBlank()) {
                        updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = videoCloudResult.message) }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                isExportingShort = false,
                                uploadingShortId = null,
                                uploadPipelineStep = 0,
                                directYouTubeUploadProgress = 0f,
                                directYouTubeUploadStatus = videoCloudResult.message,
                                toastMessage = videoCloudResult.message
                            )
                        }
                        return@launch
                    }

                    val thumbCloudMsg = "Short #${clip.index} • Step 3/4: Uploading 1080×1920 Thumbnail..."
                    updateJob { it.copy(progress = 0.78f, statusDetail = thumbCloudMsg) }
                    _uiState.update {
                        it.copy(
                            uploadPipelineStep = 2,
                            directYouTubeUploadProgress = 0.78f,
                            directYouTubeUploadStatus = thumbCloudMsg
                        )
                    }
                    val thumbCloudResult = makeWebhookClient.uploadImageToCloudinaryUnsigned(
                        cloudName = state.cloudinaryCloudName,
                        uploadPreset = state.cloudinaryUploadPreset,
                        imageFile = thumbFile,
                        onRegisterCall = { call -> activeUploadCall.set(call) },
                        isCancelled = { uploadCancelledFlag.get() }
                    )
                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    val sendingMsg = if (shortScheduleIso != null) {
                        "Short #${clip.index} • Step 4/4: Scheduling (${shortSlot.label}) + Thumbnail..."
                    } else {
                        "Short #${clip.index} • Step 4/4: Publishing Short + Thumbnail to YouTube..."
                    }
                    updateJob { it.copy(progress = 0.88f, statusDetail = sendingMsg) }
                    _uiState.update {
                        it.copy(
                            lastCloudinarySecureUrl = videoCloudResult.secureUrl,
                            uploadPipelineStep = 3,
                            directYouTubeUploadProgress = 0.88f,
                            directYouTubeUploadStatus = sendingMsg
                        )
                    }

                    val webhookResult = makeWebhookClient.sendUrlToAutomation(
                        webhookUrl = state.makeWebhookUrl,
                        rawVideoFileUrl = videoCloudResult.secureUrl,
                        title = shortMetadata.title,
                        description = shortMetadata.description,
                        tags = shortMetadata.tags,
                        privacy = shortPrivacy,
                        scheduleTime = shortScheduleIso.orEmpty(),
                        madeForKids = false,
                        isShort = true,
                        thumbnailUrl = thumbCloudResult.secureUrl,
                        alsoInstagram = state.alsoPostShortsToInstagramReels,
                        instagramCaption = clip.instagramCaption.ifBlank {
                            ViralSignatureFxEngine.buildInstagramReelsCaption(
                                episode = state.episode,
                                peakLine = clip.peakLine,
                                hookHeadline = clip.hookHeadline
                            )
                        },
                        onProgress = { pct ->
                            if (uploadCancelledFlag.get()) return@sendUrlToAutomation
                            val combined = (0.88f + pct * 0.12f).coerceIn(0.88f, 1f)
                            updateJob { it.copy(progress = combined, statusDetail = sendingMsg) }
                            _uiState.update { s ->
                                s.copy(
                                    uploadPipelineStep = 3,
                                    directYouTubeUploadProgress = combined,
                                    directYouTubeUploadStatus = sendingMsg
                                )
                            }
                        },
                        onRegisterCall = { call -> activeUploadCall.set(call) },
                        isCancelled = { uploadCancelledFlag.get() }
                    )

                    if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                    if (webhookResult.success) {
                        val shortsUrl = webhookResult.youtubeVideoId
                            ?.takeIf { it.isNotBlank() }
                            ?.let { "https://youtube.com/shorts/$it" }
                            ?: webhookResult.youtubeUrl
                        val publishedMsg = if (shortScheduleIso != null) {
                            "⏰ Short #${clip.index} Scheduled for ${shortSlot.label}!"
                        } else {
                            "🚀 Short #${clip.index} + Thumbnail Published!"
                        }
                        markClipUploaded(shortsUrl)
                        updateJob {
                            it.copy(
                                status = if (shortScheduleIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                                progress = 1f,
                                statusDetail = shortsUrl?.let { "$publishedMsg • $it" } ?: publishedMsg,
                                youtubeVideoId = webhookResult.youtubeVideoId
                            )
                        }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                isExportingShort = false,
                                uploadingShortId = null,
                                uploadPipelineStep = 4,
                                directYouTubeUploadProgress = 1f,
                                directYouTubeUploadStatus = publishedMsg,
                                lastUploadedYouTubeUrl = shortsUrl,
                                toastMessage = publishedMsg
                            )
                        }
                    } else {
                        updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = webhookResult.message) }
                        _uiState.update {
                            it.copy(
                                isDirectUploadingToYouTube = false,
                                isExportingShort = false,
                                uploadingShortId = null,
                                uploadPipelineStep = 0,
                                directYouTubeUploadProgress = 0f,
                                directYouTubeUploadStatus = webhookResult.message,
                                toastMessage = webhookResult.message
                            )
                        }
                    }
                    return@launch
                }

                // PATH B: Direct YouTube Data API v3 Resumable Upload + thumbnails.set
                val directMsg = "Short #${clip.index} • Step 3/4: Uploading Video to YouTube..."
                updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.44f, statusDetail = directMsg) }
                _uiState.update {
                    it.copy(
                        uploadPipelineStep = 2,
                        directYouTubeUploadProgress = 0.44f,
                        directYouTubeUploadStatus = directMsg
                    )
                }

                val uploadResult = youtubeClient.uploadVideo(
                    accessToken = state.oauthAccessToken,
                    videoFile = shortFile,
                    metadata = shortMetadata,
                    privacyStatus = shortPrivacy,
                    scheduledPublishIso = shortScheduleIso,
                    onProgress = { frac ->
                        if (uploadCancelledFlag.get()) return@uploadVideo
                        val pctInt = (frac * 100f).toInt().coerceIn(0, 100)
                        val combined = (0.44f + frac * 0.44f).coerceIn(0.44f, 0.88f)
                        val msg = "Short #${clip.index} • Uploading Short: $pctInt%"
                        updateJob { it.copy(progress = combined, statusDetail = msg) }
                        _uiState.update { s ->
                            s.copy(
                                directYouTubeUploadProgress = combined,
                                directYouTubeUploadStatus = msg
                            )
                        }
                    },
                    onRegisterCall = { call -> activeUploadCall.set(call) },
                    isCancelled = { uploadCancelledFlag.get() }
                )

                if (uploadCancelledFlag.get()) throw CancellationException("Upload cancelled")

                if (uploadResult.success) {
                    val videoId = uploadResult.videoId.orEmpty()
                    var thumbNote = ""
                    if (videoId.isNotBlank()) {
                        val setThumbMsg = "Short #${clip.index} • Step 4/4: Applying 1080×1920 Thumbnail..."
                        updateJob { it.copy(progress = 0.92f, statusDetail = setThumbMsg) }
                        _uiState.update {
                            it.copy(
                                uploadPipelineStep = 3,
                                directYouTubeUploadProgress = 0.92f,
                                directYouTubeUploadStatus = setThumbMsg
                            )
                        }
                        val thumbRes = youtubeClient.uploadThumbnail(
                            accessToken = state.oauthAccessToken,
                            videoId = videoId,
                            imageFile = thumbFile,
                            onRegisterCall = { call -> activeUploadCall.set(call) },
                            isCancelled = { uploadCancelledFlag.get() }
                        )
                        thumbNote = if (thumbRes.success) " + Thumbnail Applied" else " (Thumbnail saved locally)"
                    }
                    val shortsUrl = videoId
                        .takeIf { it.isNotBlank() }
                        ?.let { "https://youtube.com/shorts/$it" }
                        ?: uploadResult.videoUrl
                    val publishedMsg = if (shortScheduleIso != null) {
                        "⏰ Short #${clip.index} Scheduled (${shortSlot.label})$thumbNote!"
                    } else {
                        "🚀 Short #${clip.index} Published$thumbNote!"
                    }
                    markClipUploaded(shortsUrl)
                    updateJob {
                        it.copy(
                            status = if (shortScheduleIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                            progress = 1f,
                            statusDetail = shortsUrl ?: publishedMsg,
                            youtubeVideoId = uploadResult.videoId
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            isExportingShort = false,
                            uploadingShortId = null,
                            uploadPipelineStep = 4,
                            directYouTubeUploadProgress = 1f,
                            directYouTubeUploadStatus = publishedMsg,
                            lastUploadedYouTubeUrl = shortsUrl,
                            toastMessage = publishedMsg
                        )
                    }
                } else {
                    updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = uploadResult.message) }
                    _uiState.update {
                        it.copy(
                            isDirectUploadingToYouTube = false,
                            isExportingShort = false,
                            uploadingShortId = null,
                            uploadPipelineStep = 0,
                            directYouTubeUploadProgress = 0f,
                            directYouTubeUploadStatus = uploadResult.message,
                            toastMessage = uploadResult.message
                        )
                    }
                }
            } catch (_: CancellationException) {
                updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 0f, statusDetail = "Short upload cancelled") }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        isExportingShort = false,
                        uploadingShortId = null,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = "Upload cancelled",
                        toastMessage = "Short upload cancelled"
                    )
                }
            } catch (e: Exception) {
                if (uploadCancelledFlag.get()) return@launch
                Log.e(TAG, "Auto-Short upload failed", e)
                val msg = e.localizedMessage ?: "Auto-Short upload failed."
                updateJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = msg) }
                _uiState.update {
                    it.copy(
                        isDirectUploadingToYouTube = false,
                        isExportingShort = false,
                        uploadingShortId = null,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = msg,
                        toastMessage = msg
                    )
                }
            } finally {
                activeUploadCall.set(null)
            }
        }
    }

    /**
     * Unified 1-Button "🚀 Publish Full Video + 3 Shorts" All-in-One Sequential Pipeline:
     * Keeps Wake Lock active and executes strictly sequentially (zero parallel renders, with GC + buffer cleanup
     * between steps) so Android RAM stays safe:
     *  - Step 1/4: Main Long Episode (16:9) + 16:9 Thumbnail -> 7:00 PM IST (or immediate)
     *  - Step 2/4: Viral Short #1 (9:16) + Thumbnail -> 7:30 PM IST (or +30 min staggered)
     *  - Step 3/4: Viral Short #2 (9:16) + Thumbnail -> 8:00 PM IST (or +60 min staggered)
     *  - Step 4/4: Viral Short #3 (9:16) + Thumbnail -> 8:30 PM IST (or +90 min staggered)
     */
    fun publishFullEpisodeAndThreeShorts() {
        val state = _uiState.value
        if (state.isDirectUploadingToYouTube || state.exportState.isExporting || state.allInOnePublishQueue.isRunning || state.isExtractingAudio) {
            return
        }
        if (state.episode.scenes.isEmpty()) {
            _uiState.update {
                it.copy(toastMessage = "Load an episode first before publishing Full Video + 3 Shorts.")
            }
            return
        }
        val useWebhook = state.isMakeWebhookConnected
        if (useWebhook && !state.isCloudinaryConfigured) {
            _uiState.update {
                it.copy(toastMessage = "Configure Cloudinary Auto-Host in the YouTube tab to run All-in-One Publish.")
            }
            return
        }
        if (!useWebhook && state.oauthAccessToken.isBlank()) {
            _uiState.update {
                it.copy(toastMessage = "Connect Make.com + Cloudinary or YouTube OAuth in the YouTube tab first.")
            }
            return
        }

        pausePlayback()
        uploadCancelledFlag.set(false)
        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            val appContext = getApplication<Application>()
            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val queueWakeLock = runCatching {
                powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "DeshiKathaStudio:AllInOnePublishWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                    acquire(45L * 60_000L)
                }
            }.getOrNull()

            try {
                var latestState = _uiState.value
                // Ensure default Deshi Katha tags are populated for Main Episode SEO
                if (latestState.youtubeTemplate.baseTagsText.isBlank()) {
                    val defaultTags = MakeWebhookClient.DEFAULT_HINDI_COMEDY_TAGS
                    youtubeTemplateStore.saveBaseTags(defaultTags)
                    _uiState.update { s ->
                        val updatedTemplate = s.youtubeTemplate.copy(baseTagsText = defaultTags)
                        s.copy(
                            youtubeTemplate = updatedTemplate,
                            episode = s.episode.copy(
                                youtubeMetadata = updatedTemplate.applyToMetadata(
                                    s.episode.youtubeMetadata,
                                    s.youtubeEpisodeMainTitle
                                )
                            )
                        )
                    }
                    latestState = _uiState.value
                }

                // Resolve up to 3 Shorts clips sequentially without blocking UI thread
                val segments = latestState.timelineSegments.ifEmpty {
                    VideoExporter.buildTimelineSegments(latestState.episode)
                }
                val totalEpMs = maxOf(
                    segments.lastOrNull()?.endMs ?: 0L,
                    if (latestState.hasActiveVoiceover) latestState.voiceoverTrack?.durationMs ?: 0L else 0L,
                    latestState.episode.totalDurationMs
                ).coerceAtLeast(3_000L)

                val resolvedClips: List<ViralSignatureFxEngine.AutoGeneratedShortClip> =
                    if (latestState.autoGeneratedShorts.isNotEmpty()) {
                        latestState.autoGeneratedShorts.take(3)
                    } else {
                        withContext(Dispatchers.Default) {
                            ViralSignatureFxEngine.selectAutoShortsClips(
                                episode = latestState.episode,
                                segments = segments,
                                totalDurationMs = totalEpMs,
                                maxClips = 3
                            )
                        }.also { generated ->
                            if (generated.isNotEmpty()) {
                                _uiState.update { it.copy(autoGeneratedShorts = generated) }
                            }
                        }
                    }

                val shortsToPublish = if (resolvedClips.isNotEmpty()) {
                    resolvedClips
                } else {
                    val clipWin = ViralSignatureFxEngine.ViralShortClipWindow(
                        startMs = 0L,
                        endMs = minOf(30_000L, totalEpMs).coerceAtLeast(2_000L),
                        peakLine = segments.firstOrNull()?.line,
                        hookHeadline = cleanEpisodeTitleForDisplay(latestState.episode.title)
                    )
                    listOf(
                        ViralSignatureFxEngine.AutoGeneratedShortClip(
                            id = "auto_short_1_fallback",
                            index = 1,
                            sceneId = latestState.episode.scenes.first().sceneId,
                            sceneTitle = latestState.episode.scenes.first().title,
                            startMs = clipWin.startMs,
                            endMs = clipWin.endMs,
                            peakTimeSec = clipWin.startMs / 1000f,
                            peakLine = clipWin.peakLine,
                            hookHeadline = clipWin.hookHeadline,
                            comedyReasonTag = "Highlight Cut",
                            youtubeMetadata = ViralSignatureFxEngine.buildYouTubeShortMetadata(
                                episode = latestState.episode,
                                clipWindow = clipWin
                            )
                        )
                    )
                }

                val scheduleSnap = DailyPublishScheduler.evaluate()
                val schedulePlan = DailyPublishScheduler.buildAllInOneSchedulePlan(
                    snapshot = scheduleSnap,
                    activeMode = latestState.dailyPublishMode,
                    shortOverrides = latestState.shortPublishSlots,
                    shortCount = shortsToPublish.size
                )

                val cleanMainTitle = latestState.youtubeEpisodeMainTitle.ifBlank {
                    cleanEpisodeTitleForDisplay(latestState.episode.title)
                }
                val mainMetadata = latestState.youtubeTemplate.applyToMetadata(
                    baseMetadata = latestState.episode.youtubeMetadata,
                    episodeMainTitle = cleanMainTitle,
                    episode = latestState.episode,
                    customRigs = latestState.customRigs
                )
                val totalSteps = 1 + shortsToPublish.size

                val initialItems = buildList {
                    add(
                        AllInOnePublishItemResult(
                            stepNumber = 1,
                            itemTitle = mainMetadata.title,
                            formatLabel = "16:9 Full Episode",
                            scheduleLabel = schedulePlan.mainEpisode.displayLabel,
                            status = AllInOneStepStatus.PENDING,
                            isShort = false,
                            alsoInstagram = false
                        )
                    )
                    shortsToPublish.forEach { clip ->
                        val shortTarget = schedulePlan.shortTargetForIndex(clip.index)
                        add(
                            AllInOnePublishItemResult(
                                stepNumber = clip.index + 1,
                                itemTitle = "Short #${clip.index}: ${clip.hookHeadline}",
                                formatLabel = "9:16 Short",
                                scheduleLabel = shortTarget.displayLabel,
                                status = AllInOneStepStatus.PENDING,
                                isShort = true,
                                alsoInstagram = latestState.alsoPostShortsToInstagramReels
                            )
                        )
                    }
                }

                fun updateStepItem(stepNum: Int, transform: (AllInOnePublishItemResult) -> AllInOnePublishItemResult) {
                    _uiState.update { s ->
                        val updatedList = s.allInOnePublishQueue.results.map { item ->
                            if (item.stepNumber == stepNum) transform(item) else item
                        }
                        s.copy(allInOnePublishQueue = s.allInOnePublishQueue.copy(results = updatedList))
                    }
                }

                fun updateQueueProgress(stepNum: Int, stepPct: Int, headline: String, pipelineStep: Int = 1) {
                    val clampedPct = stepPct.coerceIn(0, 100)
                    val totalFrac = (((stepNum - 1) + (clampedPct / 100f)) / totalSteps.toFloat()).coerceIn(0f, 0.99f)
                    _uiState.update { s ->
                        s.copy(
                            uploadPipelineStep = pipelineStep,
                            directYouTubeUploadProgress = totalFrac,
                            directYouTubeUploadStatus = headline,
                            allInOnePublishQueue = s.allInOnePublishQueue.copy(
                                isRunning = true,
                                currentStepIndex = stepNum,
                                totalSteps = totalSteps,
                                currentStepPercent = clampedPct,
                                currentStageHeadline = headline
                            )
                        )
                    }
                }

                _uiState.update { s ->
                    s.copy(
                        dailyScheduleSnapshot = scheduleSnap,
                        isDirectUploadingToYouTube = true,
                        isExportingShort = false,
                        uploadingShortId = null,
                        uploadPipelineStep = 1,
                        directYouTubeUploadProgress = 0.01f,
                        directYouTubeUploadStatus = "Step 1/$totalSteps • Rendering & Uploading Main Episode (0%)",
                        lastUploadedYouTubeUrl = null,
                        allInOnePublishQueue = AllInOnePublishQueueState(
                            isRunning = true,
                            isCancelled = false,
                            isFinished = false,
                            currentStepIndex = 1,
                            totalSteps = totalSteps,
                            currentStepPercent = 0,
                            currentStageHeadline = "Step 1/$totalSteps • Rendering & Uploading Main Episode (0%)",
                            results = initialItems
                        )
                    )
                }

                // =============================================================
                // STEP 1 / N — MAIN LONG EPISODE (16:9) + 16:9 THUMBNAIL
                // =============================================================
                updateStepItem(1) { it.copy(status = AllInOneStepStatus.RUNNING) }
                updateQueueProgress(1, 2, "Step 1/$totalSteps • Rendering & Uploading Main Episode (2%)", pipelineStep = 1)

                val mainJobId = "yt_all_main_${UUID.randomUUID().toString().take(6)}"
                val mainJob = YouTubeUploadJob(
                    jobId = mainJobId,
                    episodeTitle = mainMetadata.title,
                    scheduledTimeIso = schedulePlan.mainEpisode.publishAtIso,
                    privacyStatus = schedulePlan.mainEpisode.privacyStatus,
                    status = UploadQueueStatus.RENDERING,
                    progress = 0.02f,
                    statusDetail = "All-in-One Step 1/$totalSteps"
                )
                _uiState.update { it.copy(uploadQueue = listOf(mainJob) + it.uploadQueue) }

                fun updateMainJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                    _uiState.update { s ->
                        s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == mainJobId) transform(it) else it })
                    }
                }

                try {
                    val readyExternal = latestState.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
                    val readyRendered = latestState.exportState.lastExported?.file?.takeIf {
                        it.exists() && it.length() > 0L && !it.name.contains("short_9x16", ignoreCase = true)
                    }
                    val mainVideoFile: File = readyExternal ?: readyRendered ?: run {
                        val useVoiceover = latestState.hasActiveVoiceover
                        val exported = VideoExporter.exportEpisodeToMp4(
                            context = appContext,
                            episode = latestState.episode,
                            customRigs = latestState.customRigs,
                            audioEngine = audioEngine,
                            sfxEnabled = latestState.sfxEnabled,
                            showSubtitles = latestState.showSubtitles,
                            introConfig = latestState.introConfig,
                            syncOffsetMs = latestState.syncOffsetMs,
                            voiceoverDurationMs = if (useVoiceover) latestState.voiceoverTrack?.durationMs else null,
                            voiceoverEnvelope = if (useVoiceover) latestState.voiceoverTrack?.amplitudeEnvelope else null,
                            lipSyncAnalysis = if (useVoiceover) latestState.voiceoverTrack?.lipSyncAnalysis else null,
                            audioFilePath = if (useVoiceover) latestState.voiceoverTrack?.localAudioFilePath else null,
                            customAssets = latestState.customAssets,
                            qualityPreset = latestState.selectedRenderQuality,
                            stageRenderMode = latestState.stageRenderMode,
                            stageAspectPreset = StageAspectPreset.LANDSCAPE_16_9,
                            viralFxConfig = latestState.viralFxConfig,
                            onStats = { sizeMb ->
                                _uiState.update { s -> s.copy(exportState = s.exportState.copy(currentFileSizeMb = sizeMb)) }
                            }
                        ) { pct, _ ->
                            val stepPct = (2 + (pct * 42f).toInt()).coerceIn(2, 44)
                            updateMainJob { it.copy(progress = stepPct / 100f, statusDetail = "Rendering Main 16:9 ($stepPct%)") }
                            updateQueueProgress(
                                stepNum = 1,
                                stepPct = stepPct,
                                headline = "Step 1/$totalSteps • Rendering & Uploading Main Episode ($stepPct%)",
                                pipelineStep = 1
                            )
                        }
                        _uiState.update { s ->
                            s.copy(
                                exportState = ExportUiState(
                                    isExporting = false,
                                    progress = 1f,
                                    currentFileSizeMb = exported.fileSizeMb,
                                    statusText = "✅ Main Episode Ready (${String.format("%.1f", exported.fileSizeMb)} MB)",
                                    lastExported = exported
                                )
                            )
                        }
                        exported.file
                    }

                    if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                    updateQueueProgress(
                        stepNum = 1,
                        stepPct = 46,
                        headline = "Step 1/$totalSteps • Preparing Main 16:9 Thumbnail (46%)",
                        pipelineStep = 2
                    )
                    val mainThumbFile = runCatching { saveThumbnailToFile(saveToGallery = false) }.getOrNull()

                    if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                    var mainYouTubeUrl: String? = null
                    var mainFailure: String? = null

                    if (useWebhook) {
                        val videoCloudResult = makeWebhookClient.uploadVideoToCloudinaryUnsigned(
                            cloudName = latestState.cloudinaryCloudName,
                            uploadPreset = latestState.cloudinaryUploadPreset,
                            videoFile = mainVideoFile,
                            onProgress = { uploadFrac ->
                                if (uploadCancelledFlag.get()) return@uploadVideoToCloudinaryUnsigned
                                val stepPct = (46 + (uploadFrac * 34f).toInt()).coerceIn(46, 80)
                                updateMainJob { it.copy(progress = stepPct / 100f, statusDetail = "Cloudinary Video ($stepPct%)") }
                                updateQueueProgress(
                                    stepNum = 1,
                                    stepPct = stepPct,
                                    headline = "Step 1/$totalSteps • Rendering & Uploading Main Episode ($stepPct%)",
                                    pipelineStep = 2
                                )
                            },
                            onRegisterCall = { call -> activeUploadCall.set(call) },
                            isCancelled = { uploadCancelledFlag.get() }
                        )
                        if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                        if (!videoCloudResult.success || videoCloudResult.secureUrl.isNullOrBlank()) {
                            mainFailure = videoCloudResult.message
                        } else {
                            _uiState.update { it.copy(lastCloudinarySecureUrl = videoCloudResult.secureUrl) }
                            var mainThumbCloudUrl: String? = null
                            if (mainThumbFile != null && mainThumbFile.exists() && mainThumbFile.length() > 0L) {
                                updateQueueProgress(
                                    stepNum = 1,
                                    stepPct = 82,
                                    headline = "Step 1/$totalSteps • Uploading Main 16:9 Thumbnail (82%)",
                                    pipelineStep = 2
                                )
                                val thumbCloudRes = makeWebhookClient.uploadImageToCloudinaryUnsigned(
                                    cloudName = latestState.cloudinaryCloudName,
                                    uploadPreset = latestState.cloudinaryUploadPreset,
                                    imageFile = mainThumbFile,
                                    onRegisterCall = { call -> activeUploadCall.set(call) },
                                    isCancelled = { uploadCancelledFlag.get() }
                                )
                                if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")
                                mainThumbCloudUrl = thumbCloudRes.secureUrl
                            }

                            updateQueueProgress(
                                stepNum = 1,
                                stepPct = 88,
                                headline = "Step 1/$totalSteps • Scheduling Main Episode (${schedulePlan.mainEpisode.displayLabel}) (88%)",
                                pipelineStep = 3
                            )
                            val webhookRes = makeWebhookClient.sendUrlToAutomation(
                                webhookUrl = latestState.makeWebhookUrl,
                                rawVideoFileUrl = videoCloudResult.secureUrl,
                                title = mainMetadata.title,
                                description = mainMetadata.description,
                                tags = mainMetadata.tags,
                                privacy = schedulePlan.mainEpisode.privacyStatus,
                                scheduleTime = schedulePlan.mainEpisode.publishAtIso.orEmpty(),
                                madeForKids = false,
                                isShort = false,
                                thumbnailUrl = mainThumbCloudUrl,
                                alsoInstagram = false,
                                onProgress = { pct ->
                                    if (uploadCancelledFlag.get()) return@sendUrlToAutomation
                                    val stepPct = (88 + (pct * 12f).toInt()).coerceIn(88, 99)
                                    updateQueueProgress(
                                        stepNum = 1,
                                        stepPct = stepPct,
                                        headline = "Step 1/$totalSteps • Rendering & Uploading Main Episode ($stepPct%)",
                                        pipelineStep = 3
                                    )
                                },
                                onRegisterCall = { call -> activeUploadCall.set(call) },
                                isCancelled = { uploadCancelledFlag.get() }
                            )
                            if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                            if (webhookRes.success) {
                                mainYouTubeUrl = webhookRes.youtubeUrl
                                    ?: webhookRes.youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "https://youtu.be/$it" }
                                updateMainJob {
                                    it.copy(
                                        status = if (schedulePlan.mainEpisode.publishAtIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                                        progress = 1f,
                                        statusDetail = mainYouTubeUrl ?: schedulePlan.mainEpisode.displayLabel,
                                        youtubeVideoId = webhookRes.youtubeVideoId
                                    )
                                }
                            } else {
                                mainFailure = webhookRes.message
                            }
                        }
                    } else {
                        val uploadRes = youtubeClient.uploadVideo(
                            accessToken = latestState.oauthAccessToken,
                            videoFile = mainVideoFile,
                            metadata = mainMetadata,
                            privacyStatus = schedulePlan.mainEpisode.privacyStatus,
                            scheduledPublishIso = schedulePlan.mainEpisode.publishAtIso,
                            onProgress = { frac ->
                                if (uploadCancelledFlag.get()) return@uploadVideo
                                val stepPct = (46 + (frac * 44f).toInt()).coerceIn(46, 90)
                                updateMainJob { it.copy(progress = stepPct / 100f, statusDetail = "YouTube API ($stepPct%)") }
                                updateQueueProgress(
                                    stepNum = 1,
                                    stepPct = stepPct,
                                    headline = "Step 1/$totalSteps • Rendering & Uploading Main Episode ($stepPct%)",
                                    pipelineStep = 2
                                )
                            },
                            onRegisterCall = { call -> activeUploadCall.set(call) },
                            isCancelled = { uploadCancelledFlag.get() }
                        )
                        if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                        if (uploadRes.success) {
                            val videoId = uploadRes.videoId.orEmpty()
                            if (videoId.isNotBlank() && mainThumbFile != null && mainThumbFile.exists()) {
                                updateQueueProgress(
                                    stepNum = 1,
                                    stepPct = 94,
                                    headline = "Step 1/$totalSteps • Applying Main 16:9 Thumbnail (94%)",
                                    pipelineStep = 3
                                )
                                youtubeClient.uploadThumbnail(
                                    accessToken = latestState.oauthAccessToken,
                                    videoId = videoId,
                                    imageFile = mainThumbFile,
                                    onRegisterCall = { call -> activeUploadCall.set(call) },
                                    isCancelled = { uploadCancelledFlag.get() }
                                )
                            }
                            mainYouTubeUrl = uploadRes.videoUrl ?: videoId.takeIf { it.isNotBlank() }?.let { "https://youtu.be/$it" }
                            updateMainJob {
                                it.copy(
                                    status = if (schedulePlan.mainEpisode.publishAtIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                                    progress = 1f,
                                    statusDetail = mainYouTubeUrl ?: schedulePlan.mainEpisode.displayLabel,
                                    youtubeVideoId = uploadRes.videoId
                                )
                            }
                        } else {
                            mainFailure = uploadRes.message
                        }
                    }

                    if (mainFailure == null) {
                        updateStepItem(1) {
                            it.copy(
                                status = AllInOneStepStatus.COMPLETED,
                                youtubeUrl = mainYouTubeUrl
                            )
                        }
                        if (!mainYouTubeUrl.isNullOrBlank()) {
                            _uiState.update { it.copy(lastUploadedYouTubeUrl = mainYouTubeUrl) }
                        }
                    } else {
                        updateMainJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = mainFailure) }
                        updateStepItem(1) {
                            it.copy(
                                status = AllInOneStepStatus.FAILED,
                                errorMessage = mainFailure
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")
                    val err = e.localizedMessage ?: "Main Episode publish failed"
                    Log.e(TAG, "All-in-One Step 1 failed", e)
                    updateMainJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = err) }
                    updateStepItem(1) { it.copy(status = AllInOneStepStatus.FAILED, errorMessage = err) }
                } finally {
                    activeUploadCall.set(null)
                }

                // Release Step 1 buffers cleanly before rendering Shorts
                withContext(Dispatchers.Default) { System.gc() }
                delay(250L)

                // =============================================================
                // STEPS 2..N — VIRAL SHORTS #1..#3 (9:16 + THUMBNAIL) SEQUENTIALLY
                // =============================================================
                shortsToPublish.forEachIndexed { idx, clip ->
                    if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")
                    val stepNum = idx + 2
                    val shortTarget = schedulePlan.shortTargetForIndex(clip.index)
                    val shortMetadata = clip.youtubeMetadata
                    val shortJobId = "yt_all_short_${clip.index}_${UUID.randomUUID().toString().take(6)}"

                    updateStepItem(stepNum) { it.copy(status = AllInOneStepStatus.RUNNING) }
                    updateQueueProgress(
                        stepNum = stepNum,
                        stepPct = 2,
                        headline = "Step $stepNum/$totalSteps • Rendering & Uploading Short #${clip.index} (2%)",
                        pipelineStep = 1
                    )
                    _uiState.update {
                        it.copy(
                            isExportingShort = true,
                            uploadingShortId = clip.id,
                            uploadQueue = listOf(
                                YouTubeUploadJob(
                                    jobId = shortJobId,
                                    episodeTitle = shortMetadata.title,
                                    scheduledTimeIso = shortTarget.publishAtIso,
                                    privacyStatus = shortTarget.privacyStatus,
                                    status = UploadQueueStatus.RENDERING,
                                    progress = 0.02f,
                                    statusDetail = "All-in-One Step $stepNum/$totalSteps"
                                )
                            ) + it.uploadQueue
                        )
                    }

                    fun updateShortJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                        _uiState.update { s ->
                            s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == shortJobId) transform(it) else it })
                        }
                    }

                    try {
                        latestState = _uiState.value
                        val useVoiceover = latestState.hasActiveVoiceover
                        val exportedShort = VideoExporter.exportEpisodeToMp4(
                            context = appContext,
                            episode = latestState.episode,
                            customRigs = latestState.customRigs,
                            audioEngine = audioEngine,
                            sfxEnabled = latestState.sfxEnabled,
                            showSubtitles = true,
                            introConfig = latestState.introConfig,
                            syncOffsetMs = latestState.syncOffsetMs,
                            voiceoverDurationMs = if (useVoiceover) latestState.voiceoverTrack?.durationMs else null,
                            voiceoverEnvelope = if (useVoiceover) latestState.voiceoverTrack?.amplitudeEnvelope else null,
                            lipSyncAnalysis = if (useVoiceover) latestState.voiceoverTrack?.lipSyncAnalysis else null,
                            audioFilePath = if (useVoiceover) latestState.voiceoverTrack?.localAudioFilePath else null,
                            customAssets = latestState.customAssets,
                            qualityPreset = RenderQualityPreset.YOUTUBE_AUTO_1080,
                            stageRenderMode = latestState.stageRenderMode,
                            stageAspectPreset = StageAspectPreset.PORTRAIT_9_16,
                            viralFxConfig = latestState.viralFxConfig,
                            clipWindowMs = clip.startMs..clip.endMs,
                            isShortClipExport = true,
                            onStats = { sizeMb ->
                                _uiState.update { s -> s.copy(exportState = s.exportState.copy(currentFileSizeMb = sizeMb)) }
                            }
                        ) { pct, _ ->
                            val stepPct = (2 + (pct * 40f).toInt()).coerceIn(2, 42)
                            updateShortJob { it.copy(progress = stepPct / 100f, statusDetail = "Rendering Short #${clip.index} ($stepPct%)") }
                            updateQueueProgress(
                                stepNum = stepNum,
                                stepPct = stepPct,
                                headline = "Step $stepNum/$totalSteps • Rendering & Uploading Short #${clip.index} ($stepPct%)",
                                pipelineStep = 1
                            )
                        }

                        if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                        updateQueueProgress(
                            stepNum = stepNum,
                            stepPct = 45,
                            headline = "Step $stepNum/$totalSteps • Rendering Short #${clip.index} Thumbnail (45%)",
                            pipelineStep = 2
                        )
                        val shortThumbFile = withContext(Dispatchers.Default) {
                            val fullBmp = ViralSignatureFxEngine.renderShortThumbnailBitmap(
                                episode = latestState.episode,
                                clip = clip,
                                customRigs = latestState.customRigs,
                                customAssets = latestState.customAssets,
                                renderMode = latestState.stageRenderMode,
                                viralFxConfig = latestState.viralFxConfig,
                                introConfig = latestState.introConfig,
                                targetWidth = 1080,
                                targetHeight = 1920
                            )
                            try {
                                VideoExporter.saveShortThumbnailJpeg(
                                    context = appContext,
                                    bitmap = fullBmp,
                                    shortIndex = clip.index,
                                    clipHook = clip.hookHeadline,
                                    saveToGallery = true
                                )
                            } finally {
                                fullBmp.recycle()
                            }
                        }

                        if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                        _uiState.update { it.copy(isExportingShort = false) }
                        var shortYouTubeUrl: String? = null
                        var shortFailure: String? = null

                        if (useWebhook) {
                            val videoCloudRes = makeWebhookClient.uploadVideoToCloudinaryUnsigned(
                                cloudName = latestState.cloudinaryCloudName,
                                uploadPreset = latestState.cloudinaryUploadPreset,
                                videoFile = exportedShort.file,
                                onProgress = { uploadFrac ->
                                    if (uploadCancelledFlag.get()) return@uploadVideoToCloudinaryUnsigned
                                    val stepPct = (46 + (uploadFrac * 32f).toInt()).coerceIn(46, 78)
                                    updateShortJob { it.copy(progress = stepPct / 100f, statusDetail = "Uploading Short #${clip.index} ($stepPct%)") }
                                    updateQueueProgress(
                                        stepNum = stepNum,
                                        stepPct = stepPct,
                                        headline = "Step $stepNum/$totalSteps • Rendering & Uploading Short #${clip.index} ($stepPct%)",
                                        pipelineStep = 2
                                    )
                                },
                                onRegisterCall = { call -> activeUploadCall.set(call) },
                                isCancelled = { uploadCancelledFlag.get() }
                            )
                            if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                            if (!videoCloudRes.success || videoCloudRes.secureUrl.isNullOrBlank()) {
                                shortFailure = videoCloudRes.message
                            } else {
                                updateQueueProgress(
                                    stepNum = stepNum,
                                    stepPct = 82,
                                    headline = "Step $stepNum/$totalSteps • Uploading Short #${clip.index} Thumbnail (82%)",
                                    pipelineStep = 2
                                )
                                val thumbCloudRes = makeWebhookClient.uploadImageToCloudinaryUnsigned(
                                    cloudName = latestState.cloudinaryCloudName,
                                    uploadPreset = latestState.cloudinaryUploadPreset,
                                    imageFile = shortThumbFile,
                                    onRegisterCall = { call -> activeUploadCall.set(call) },
                                    isCancelled = { uploadCancelledFlag.get() }
                                )
                                if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                                updateQueueProgress(
                                    stepNum = stepNum,
                                    stepPct = 88,
                                    headline = "Step $stepNum/$totalSteps • Scheduling Short #${clip.index} (${shortTarget.displayLabel}) (88%)",
                                    pipelineStep = 3
                                )
                                val webhookRes = makeWebhookClient.sendUrlToAutomation(
                                    webhookUrl = latestState.makeWebhookUrl,
                                    rawVideoFileUrl = videoCloudRes.secureUrl,
                                    title = shortMetadata.title,
                                    description = shortMetadata.description,
                                    tags = shortMetadata.tags,
                                    privacy = shortTarget.privacyStatus,
                                    scheduleTime = shortTarget.publishAtIso.orEmpty(),
                                    madeForKids = false,
                                    isShort = true,
                                    thumbnailUrl = thumbCloudRes.secureUrl,
                                    alsoInstagram = latestState.alsoPostShortsToInstagramReels,
                                    instagramCaption = clip.instagramCaption.ifBlank {
                                        ViralSignatureFxEngine.buildInstagramReelsCaption(
                                            episode = latestState.episode,
                                            peakLine = clip.peakLine,
                                            hookHeadline = clip.hookHeadline
                                        )
                                    },
                                    onProgress = { pct ->
                                        if (uploadCancelledFlag.get()) return@sendUrlToAutomation
                                        val stepPct = (88 + (pct * 12f).toInt()).coerceIn(88, 99)
                                        updateQueueProgress(
                                            stepNum = stepNum,
                                            stepPct = stepPct,
                                            headline = "Step $stepNum/$totalSteps • Rendering & Uploading Short #${clip.index} ($stepPct%)",
                                            pipelineStep = 3
                                        )
                                    },
                                    onRegisterCall = { call -> activeUploadCall.set(call) },
                                    isCancelled = { uploadCancelledFlag.get() }
                                )
                                if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                                if (webhookRes.success) {
                                    shortYouTubeUrl = webhookRes.youtubeVideoId
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { "https://youtube.com/shorts/$it" }
                                        ?: webhookRes.youtubeUrl
                                    updateShortJob {
                                        it.copy(
                                            status = if (shortTarget.publishAtIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                                            progress = 1f,
                                            statusDetail = shortYouTubeUrl ?: shortTarget.displayLabel,
                                            youtubeVideoId = webhookRes.youtubeVideoId
                                        )
                                    }
                                } else {
                                    shortFailure = webhookRes.message
                                }
                            }
                        } else {
                            val uploadRes = youtubeClient.uploadVideo(
                                accessToken = latestState.oauthAccessToken,
                                videoFile = exportedShort.file,
                                metadata = shortMetadata,
                                privacyStatus = shortTarget.privacyStatus,
                                scheduledPublishIso = shortTarget.publishAtIso,
                                onProgress = { frac ->
                                    if (uploadCancelledFlag.get()) return@uploadVideo
                                    val stepPct = (46 + (frac * 44f).toInt()).coerceIn(46, 90)
                                    updateShortJob { it.copy(progress = stepPct / 100f, statusDetail = "Uploading Short #${clip.index} ($stepPct%)") }
                                    updateQueueProgress(
                                        stepNum = stepNum,
                                        stepPct = stepPct,
                                        headline = "Step $stepNum/$totalSteps • Rendering & Uploading Short #${clip.index} ($stepPct%)",
                                        pipelineStep = 2
                                    )
                                },
                                onRegisterCall = { call -> activeUploadCall.set(call) },
                                isCancelled = { uploadCancelledFlag.get() }
                            )
                            if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")

                            if (uploadRes.success) {
                                val videoId = uploadRes.videoId.orEmpty()
                                if (videoId.isNotBlank()) {
                                    updateQueueProgress(
                                        stepNum = stepNum,
                                        stepPct = 94,
                                        headline = "Step $stepNum/$totalSteps • Applying Short #${clip.index} Thumbnail (94%)",
                                        pipelineStep = 3
                                    )
                                    youtubeClient.uploadThumbnail(
                                        accessToken = latestState.oauthAccessToken,
                                        videoId = videoId,
                                        imageFile = shortThumbFile,
                                        onRegisterCall = { call -> activeUploadCall.set(call) },
                                        isCancelled = { uploadCancelledFlag.get() }
                                    )
                                }
                                shortYouTubeUrl = videoId
                                    .takeIf { it.isNotBlank() }
                                    ?.let { "https://youtube.com/shorts/$it" }
                                    ?: uploadRes.videoUrl
                                updateShortJob {
                                    it.copy(
                                        status = if (shortTarget.publishAtIso != null) UploadQueueStatus.SCHEDULED else UploadQueueStatus.UPLOADED,
                                        progress = 1f,
                                        statusDetail = shortYouTubeUrl ?: shortTarget.displayLabel,
                                        youtubeVideoId = uploadRes.videoId
                                    )
                                }
                            } else {
                                shortFailure = uploadRes.message
                            }
                        }

                        if (shortFailure == null) {
                            if (!shortYouTubeUrl.isNullOrBlank()) {
                                _uiState.update { s ->
                                    s.copy(
                                        autoGeneratedShorts = s.autoGeneratedShorts.map { item ->
                                            if (item.id == clip.id) item.copy(uploadedShortsUrl = shortYouTubeUrl) else item
                                        },
                                        previewingShortClip = s.previewingShortClip?.let { prev ->
                                            if (prev.id == clip.id) prev.copy(uploadedShortsUrl = shortYouTubeUrl) else prev
                                        }
                                    )
                                }
                            }
                            updateStepItem(stepNum) {
                                it.copy(
                                    status = AllInOneStepStatus.COMPLETED,
                                    youtubeUrl = shortYouTubeUrl
                                )
                            }
                        } else {
                            updateShortJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = shortFailure) }
                            updateStepItem(stepNum) {
                                it.copy(
                                    status = AllInOneStepStatus.FAILED,
                                    errorMessage = shortFailure
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (uploadCancelledFlag.get()) throw CancellationException("Queue cancelled")
                        val err = e.localizedMessage ?: "Short #${clip.index} failed"
                        Log.e(TAG, "All-in-One Step $stepNum (Short #${clip.index}) failed", e)
                        updateShortJob { it.copy(status = UploadQueueStatus.FAILED, progress = 1f, statusDetail = err) }
                        updateStepItem(stepNum) { it.copy(status = AllInOneStepStatus.FAILED, errorMessage = err) }
                    } finally {
                        activeUploadCall.set(null)
                    }

                    // Release Short render buffers strictly between iterations
                    withContext(Dispatchers.Default) { System.gc() }
                    delay(250L)
                }

                // Finalize All-in-One Summary Card
                val finalQueue = _uiState.value.allInOnePublishQueue
                val completedCount = finalQueue.results.count { it.status == AllInOneStepStatus.COMPLETED }
                val finalHeadline = if (completedCount == totalSteps) {
                    "✅ All $totalSteps Videos Published / Scheduled!"
                } else {
                    "⚠️ Queue Finished ($completedCount/$totalSteps succeeded)"
                }
                val shortsPlatformNote = if (latestState.alsoPostShortsToInstagramReels) {
                    "YouTube + Instagram Reels"
                } else {
                    "YouTube"
                }
                val summaryNote = if (completedCount == totalSteps) {
                    "Main Episode (YouTube) + ${shortsToPublish.size} Shorts ($shortsPlatformNote) queued cleanly."
                } else {
                    "$completedCount of $totalSteps items succeeded ($shortsPlatformNote) — check failed item details below."
                }
                _uiState.update { s ->
                    s.copy(
                        isDirectUploadingToYouTube = false,
                        isExportingShort = false,
                        uploadingShortId = null,
                        uploadPipelineStep = if (completedCount > 0) 4 else 0,
                        directYouTubeUploadProgress = 1f,
                        directYouTubeUploadStatus = finalHeadline,
                        allInOnePublishQueue = s.allInOnePublishQueue.copy(
                            isRunning = false,
                            isCancelled = false,
                            isFinished = true,
                            currentStepIndex = totalSteps,
                            currentStepPercent = 100,
                            currentStageHeadline = finalHeadline,
                            summaryMessage = summaryNote
                        ),
                        toastMessage = finalHeadline
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { s ->
                    val cancelledResults = s.allInOnePublishQueue.results.map { item ->
                        if (item.status == AllInOneStepStatus.PENDING || item.status == AllInOneStepStatus.RUNNING) {
                            item.copy(status = AllInOneStepStatus.CANCELLED, errorMessage = "Cancelled by user")
                        } else {
                            item
                        }
                    }
                    val doneCount = cancelledResults.count { it.status == AllInOneStepStatus.COMPLETED }
                    s.copy(
                        isDirectUploadingToYouTube = false,
                        isExportingShort = false,
                        uploadingShortId = null,
                        uploadPipelineStep = 0,
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = "⛔ Queue Cancelled",
                        allInOnePublishQueue = s.allInOnePublishQueue.copy(
                            isRunning = false,
                            isCancelled = true,
                            isFinished = true,
                            currentStepPercent = 0,
                            currentStageHeadline = "⛔ Queue Cancelled",
                            results = cancelledResults,
                            summaryMessage = "Queue cancelled ($doneCount/${s.allInOnePublishQueue.totalSteps} completed)"
                        ),
                        toastMessage = "⛔ All-in-One Queue Cancelled"
                    )
                }
            } finally {
                activeUploadCall.set(null)
                if (queueWakeLock?.isHeld == true) {
                    runCatching { queueWakeLock.release() }
                }
            }
        }
    }

    // =========================================================================
    // INTERACTIVE SCENE EDITOR & SMART AUTO-FRAMING PERSISTENCE
    // =========================================================================

    private fun sceneEditorPrefs() = getApplication<Application>()
        .getSharedPreferences("deshi_katha_scene_editor_prefs", Context.MODE_PRIVATE)

    private fun makeCuePersistKey(episodeTitle: String, sceneIndex: Int, lineId: String): String {
        val epSlug = episodeTitle.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").take(36)
        return "${epSlug}|s${sceneIndex}|${lineId}"
    }

    private fun loadPersistedCustomCastMap(): MutableMap<String, List<CustomCastMember>> {
        val raw = sceneEditorPrefs().getString("cue_custom_cast_map", null) ?: return mutableMapOf()
        val result = mutableMapOf<String, List<CustomCastMember>>()
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val arr = root.optJSONArray(key) ?: continue
                val list = mutableListOf<CustomCastMember>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    if (name.isBlank()) continue
                    val x = obj.optDouble("x", 0.0).toFloat().let { if (it.isFinite()) it else 0f }
                    val z = obj.optDouble("z", 2.2).toFloat().let { if (it.isFinite()) it else 2.2f }
                    val (cx, cz) = CentralDirectorEngine.clampWorldXZ(x, z)
                    val facing = FacingMode.fromStringOrNull(obj.optString("facing", "camera")) ?: FacingMode.CAMERA
                    val scale = obj.optDouble("scale", 1.0).toFloat().let { if (it.isFinite()) it.coerceIn(0.5f, 1.4f) else 1.0f }
                    val isSitting = obj.optBoolean("isSitting", false)
                    val attire = CharacterAttire.fromId(obj.optString("attire", "default"))
                    val gesture = ManualHandGesture.fromId(obj.optString("handGesture", "idle_still"))
                    list.add(
                        CustomCastMember(
                            name = name,
                            x = cx,
                            z = cz,
                            facing = facing,
                            scale = scale,
                            isSitting = isSitting,
                            attire = attire,
                            handGesture = gesture
                        )
                    )
                }
                if (list.isNotEmpty()) result[key] = list
            }
        }
        return result
    }

    private fun savePersistedCustomCastForCue(
        episodeTitle: String,
        sceneIndex: Int,
        lineId: String,
        customCast: List<CustomCastMember>?
    ) {
        val map = loadPersistedCustomCastMap()
        val fullKey = makeCuePersistKey(episodeTitle, sceneIndex, lineId)
        if (customCast.isNullOrEmpty()) {
            map.remove(fullKey)
            map.remove(lineId)
        } else {
            map[fullKey] = customCast
        }
        val root = JSONObject()
        map.forEach { (k, members) ->
            val arr = JSONArray()
            members.forEach { m ->
                arr.put(
                    JSONObject().apply {
                        put("name", m.name)
                        put("x", m.x.toDouble())
                        put("z", m.z.toDouble())
                        put("facing", m.facing.id)
                        put("scale", m.scale.toDouble())
                        put("isSitting", m.isSitting)
                        put("attire", m.attire.id)
                        put("handGesture", m.handGesture.id)
                    }
                )
            }
            root.put(k, arr)
        }
        sceneEditorPrefs().edit().putString("cue_custom_cast_map", root.toString()).apply()
    }

    private fun applyPersistedCustomCastsToEpisode(episode: ComedyEpisode): ComedyEpisode {
        val map = loadPersistedCustomCastMap()
        if (map.isEmpty()) return episode
        var changed = false
        val updatedScenes = episode.scenes.mapIndexed { sIdx, scene ->
            val updatedLines = scene.dialogueLines.map { line ->
                val saved = map[makeCuePersistKey(episode.title, sIdx, line.id)] ?: map[line.id]
                if (saved != null && saved.isNotEmpty() && line.customCast == null) {
                    changed = true
                    line.copy(customCast = saved)
                } else {
                    line
                }
            }
            scene.copy(dialogueLines = updatedLines)
        }
        return if (changed) episode.copy(scenes = updatedScenes) else episode
    }

    private fun resolveActiveCueEditableCast(
        state: StudioUiState,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ): List<CustomCastMember> {
        val scene = state.activeScene ?: return emptyList()
        val line = state.activeLine ?: return emptyList()
        val existing = line.customCast
        if (!existing.isNullOrEmpty()) return existing
        val resolved = resolvedFallback ?: CentralDirectorEngine.resolveSceneState(
            scene = scene,
            activeLine = line,
            timeSec = state.syncedEpisodePlayheadMs / 1000f,
            customRigs = state.customRigs,
            isSceneEditMode = true
        )
        return CentralDirectorEngine.buildEditableCastFromResolved(resolved)
    }

    private fun pushSceneEditUndoSnapshot(state: StudioUiState = _uiState.value) {
        val sceneIdx = state.activeSceneIndex
        val lineIdx = state.activeLineIndex
        val scene = state.episode.scenes.getOrNull(sceneIdx) ?: return
        val line = scene.dialogueLines.getOrNull(lineIdx)
        val snap = SceneEditUndoSnapshot(
            sceneIndex = sceneIdx,
            lineIndex = lineIdx,
            backgroundId = scene.backgroundId,
            sceneCameraOverride = scene.cameraOverride,
            customCast = line?.customCast?.toList(),
            customProps = line?.customProps?.toList(),
            lineCameraOverride = line?.cameraOverride
        )
        if (sceneEditUndoStack.size >= maxEditorUndoSteps) {
            sceneEditUndoStack.removeFirst()
        }
        sceneEditUndoStack.addLast(snap)
        _uiState.update { it.copy(editorUndoCount = sceneEditUndoStack.size) }
    }

    fun beginEditorDragSnapshot() {
        if (!_uiState.value.isSceneEditMode) return
        pushSceneEditUndoSnapshot(_uiState.value)
    }

    fun undoLastSceneEdit() {
        val snap = sceneEditUndoStack.removeLastOrNull()
        if (snap == null) {
            _uiState.update { it.copy(editorUndoCount = 0, toastMessage = "Nothing left to undo.") }
            return
        }
        _uiState.update { state ->
            val scene = state.episode.scenes.getOrNull(snap.sceneIndex) ?: return@update state.copy(
                editorUndoCount = sceneEditUndoStack.size
            )
            val updatedLines = scene.dialogueLines.toMutableList()
            val targetLine = updatedLines.getOrNull(snap.lineIndex)
            val restoredLine = targetLine?.copy(
                customCast = snap.customCast,
                customProps = snap.customProps,
                cameraOverride = snap.lineCameraOverride
            )
            if (restoredLine != null) {
                updatedLines[snap.lineIndex] = restoredLine
                savePersistedCustomCastForCue(
                    episodeTitle = state.episode.title,
                    sceneIndex = snap.sceneIndex,
                    lineId = restoredLine.id,
                    customCast = snap.customCast
                )
            }
            val updatedScene = scene.copy(
                backgroundId = snap.backgroundId,
                cameraOverride = snap.sceneCameraOverride,
                dialogueLines = updatedLines
            )
            val updatedScenes = state.episode.scenes.toMutableList().apply { set(snap.sceneIndex, updatedScene) }
            val updatedEpisode = state.episode.copy(scenes = updatedScenes)
            val updatedSegments = state.timelineSegments.map { seg ->
                if (seg.sceneIndex == snap.sceneIndex && seg.lineIndex == snap.lineIndex && restoredLine != null) {
                    seg.copy(line = restoredLine)
                } else seg
            }
            val safeActorIdx = state.selectedEditorActorIndex?.takeIf { idx ->
                val list = snap.customCast
                list == null || idx in list.indices
            }
            val safePropId = state.selectedEditorPropId?.takeIf { id ->
                snap.customProps?.any { it.id == id } == true
            }
            state.copy(
                episode = updatedEpisode,
                timelineSegments = updatedSegments,
                selectedEditorActorIndex = safeActorIdx,
                selectedEditorPropId = safePropId,
                editorUndoCount = sceneEditUndoStack.size,
                fxTriggerTick = state.fxTriggerTick + 1,
                toastMessage = "Undid last edit (${sceneEditUndoStack.size} left)"
            )
        }
        scheduleAutoSave(immediate = true)
    }

    private fun updateActiveCueCustomCast(
        newCast: List<CustomCastMember>?,
        newSelectedIndex: Int?,
        toast: String? = null,
        saveImmediate: Boolean = true
    ) {
        _uiState.update { state ->
            val sceneIdx = state.activeSceneIndex
            val lineIdx = state.activeLineIndex
            val scene = state.episode.scenes.getOrNull(sceneIdx) ?: return@update state
            val line = scene.dialogueLines.getOrNull(lineIdx) ?: return@update state
            val updatedLine = line.copy(customCast = newCast)
            val updatedLines = scene.dialogueLines.toMutableList().apply { set(lineIdx, updatedLine) }
            val updatedScenes = state.episode.scenes.toMutableList().apply {
                set(sceneIdx, scene.copy(dialogueLines = updatedLines))
            }
            val updatedEpisode = state.episode.copy(scenes = updatedScenes)
            val updatedSegments = state.timelineSegments.map { seg ->
                if (seg.sceneIndex == sceneIdx && seg.lineIndex == lineIdx) {
                    seg.copy(line = updatedLine)
                } else {
                    seg
                }
            }
            savePersistedCustomCastForCue(
                episodeTitle = state.episode.title,
                sceneIndex = sceneIdx,
                lineId = line.id,
                customCast = newCast
            )
            state.copy(
                episode = updatedEpisode,
                timelineSegments = updatedSegments,
                selectedEditorActorIndex = newSelectedIndex,
                selectedEditorPropId = if (newSelectedIndex != null) null else state.selectedEditorPropId,
                editorUndoCount = sceneEditUndoStack.size,
                fxTriggerTick = state.fxTriggerTick + 1,
                toastMessage = toast ?: state.toastMessage
            )
        }
        scheduleAutoSave(immediate = saveImmediate)
    }

    private fun updateActiveCueCustomProps(
        newProps: List<EditableStageProp>?,
        newSelectedPropId: String?,
        toast: String? = null,
        saveImmediate: Boolean = true
    ) {
        _uiState.update { state ->
            val sceneIdx = state.activeSceneIndex
            val lineIdx = state.activeLineIndex
            val scene = state.episode.scenes.getOrNull(sceneIdx) ?: return@update state
            val line = scene.dialogueLines.getOrNull(lineIdx) ?: return@update state
            val updatedLine = line.copy(customProps = newProps?.takeIf { it.isNotEmpty() })
            val updatedLines = scene.dialogueLines.toMutableList().apply { set(lineIdx, updatedLine) }
            val updatedScenes = state.episode.scenes.toMutableList().apply {
                set(sceneIdx, scene.copy(dialogueLines = updatedLines))
            }
            val updatedEpisode = state.episode.copy(scenes = updatedScenes)
            val updatedSegments = state.timelineSegments.map { seg ->
                if (seg.sceneIndex == sceneIdx && seg.lineIndex == lineIdx) {
                    seg.copy(line = updatedLine)
                } else seg
            }
            state.copy(
                episode = updatedEpisode,
                timelineSegments = updatedSegments,
                selectedEditorActorIndex = if (newSelectedPropId != null) null else state.selectedEditorActorIndex,
                selectedEditorPropId = newSelectedPropId,
                editorUndoCount = sceneEditUndoStack.size,
                fxTriggerTick = state.fxTriggerTick + 1,
                toastMessage = toast ?: state.toastMessage
            )
        }
        scheduleAutoSave(immediate = saveImmediate)
    }

    fun toggleSceneEditMode(enabled: Boolean) {
        val current = _uiState.value
        if (enabled) {
            if (current.activeScene == null || current.activeLine == null) {
                _uiState.update { it.copy(toastMessage = "Load an episode cue first to edit the scene.") }
                return
            }
            pausePlayback()
            val editableCast = resolveActiveCueEditableCast(current)
            val defaultSelected = if (editableCast.isNotEmpty()) 0 else null
            _uiState.update {
                it.copy(
                    isSceneEditMode = true,
                    selectedEditorActorIndex = it.selectedEditorActorIndex?.takeIf { idx -> idx in editableCast.indices } ?: defaultSelected,
                    selectedEditorPropId = null,
                    editorUndoCount = sceneEditUndoStack.size,
                    fxTriggerTick = it.fxTriggerTick + 1
                )
            }
        } else {
            val scene = current.activeScene
            val line = current.activeLine
            if (scene != null && line != null && !line.customCast.isNullOrEmpty()) {
                savePersistedCustomCastForCue(
                    episodeTitle = current.episode.title,
                    sceneIndex = current.activeSceneIndex,
                    lineId = line.id,
                    customCast = line.customCast
                )
            }
            _uiState.update {
                it.copy(
                    isSceneEditMode = false,
                    selectedEditorActorIndex = null,
                    selectedEditorPropId = null,
                    fxTriggerTick = it.fxTriggerTick + 1,
                    toastMessage = if (line?.customCast != null || line?.customProps != null) "Scene edits auto-saved to cue & export!" else it.toastMessage
                )
            }
            scheduleAutoSave(immediate = true)
        }
    }

    fun selectEditorActor(index: Int?) {
        _uiState.update { state ->
            if (!state.isSceneEditMode) return@update state
            state.copy(
                selectedEditorActorIndex = index,
                selectedEditorPropId = if (index != null) null else state.selectedEditorPropId,
                fxTriggerTick = state.fxTriggerTick + 1
            )
        }
    }

    fun selectEditorProp(propId: String?) {
        _uiState.update { state ->
            if (!state.isSceneEditMode) return@update state
            state.copy(
                selectedEditorActorIndex = if (propId != null) null else state.selectedEditorActorIndex,
                selectedEditorPropId = propId,
                fxTriggerTick = state.fxTriggerTick + 1
            )
        }
    }

    fun moveEditorActor(
        actorIndex: Int,
        worldX: Float,
        worldZ: Float,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        if (actorIndex !in baseCast.indices) return
        val (clampedX, clampedZ) = CentralDirectorEngine.clampWorldXZ(worldX, worldZ)
        val updatedCast = baseCast.toMutableList()
        updatedCast[actorIndex] = updatedCast[actorIndex].copy(x = clampedX, z = clampedZ)
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = actorIndex,
            saveImmediate = false
        )
    }

    fun nudgeSelectedEditorActorElevation(
        deltaY: Float,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: 0
        if (idx !in baseCast.indices) return
        pushSceneEditUndoSnapshot(state)
        val currentMember = baseCast[idx]
        val nextY = (currentMember.yOffset + deltaY).coerceIn(-0.30f, 4.20f)
        val updatedCast = baseCast.toMutableList()
        updatedCast[idx] = currentMember.copy(yOffset = nextY)
        val charName = CharacterCatalog.findById(currentMember.name, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = idx,
            toast = "$charName height Y=${"%.1f".format(nextY)}m"
        )
    }

    fun resizeSelectedEditorActor(
        deltaScale: Float,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: 0
        if (idx !in baseCast.indices) return
        pushSceneEditUndoSnapshot(state)
        val currentMember = baseCast[idx]
        val nextScale = (currentMember.scale + deltaScale).coerceIn(0.60f, 1.40f)
        val updatedCast = baseCast.toMutableList()
        updatedCast[idx] = currentMember.copy(scale = nextScale)
        val charName = CharacterCatalog.findById(currentMember.name, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = idx,
            toast = "$charName scale ${"%.2f".format(nextScale)}x"
        )
    }

    fun toggleSelectedEditorActorSitStand(
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: 0
        if (idx !in baseCast.indices) return
        pushSceneEditUndoSnapshot(state)
        val currentMember = baseCast[idx]
        val nextSitting = !currentMember.isSitting
        var targetX = currentMember.x
        var targetZ = currentMember.z
        var targetY = if (nextSitting) currentMember.yOffset else 0f

        // Snap cleanly onto the nearest seatable prop or built-in Mahodiya zone seat (chair/charpai/chabutra/tanki edge)
        if (nextSitting) {
            val seatableProps = state.activeLine?.customProps.orEmpty().filter { it.isSeatable }
            val nearestProp = seatableProps.minByOrNull { p ->
                val dx = p.x - currentMember.x
                val dz = p.z - currentMember.z
                dx * dx + dz * dz
            }
            if (nearestProp != null) {
                targetX = nearestProp.x
                targetZ = (nearestProp.z - 0.08f).coerceIn(0.6f, 4.4f)
                targetY = if (nearestProp.propType.contains("charpai", ignoreCase = true)) 0.22f else 0.14f
            } else {
                val bg = state.activeScene?.backgroundId.orEmpty().lowercase()
                val defaultSeats: List<Triple<Float, Float, Float>> = when {
                    bg.contains("office_interior") || bg.contains("office_inside") -> listOf(
                        Triple(-0.65f, 2.25f, 0.12f),
                        Triple(0.65f, 2.25f, 0.12f),
                        Triple(0.0f, 1.65f, 0.12f)
                    )
                    bg.contains("pradhan") -> listOf(
                        Triple(-1.60f, 2.15f, 0.24f),
                        Triple(1.55f, 2.05f, 0.15f),
                        Triple(0.0f, 2.20f, 0.18f)
                    )
                    bg.contains("water_tanki") -> listOf(
                        Triple(-1.10f, 2.40f, 0.35f),
                        Triple(1.10f, 2.40f, 0.35f)
                    )
                    bg.contains("chai_tapri") || bg.contains("chaupal") -> listOf(
                        Triple(-1.25f, 2.25f, 0.25f),
                        Triple(1.25f, 2.25f, 0.25f)
                    )
                    else -> listOf(
                        Triple(-1.15f, 2.25f, 0.16f),
                        Triple(1.15f, 2.25f, 0.16f)
                    )
                }
                val nearestSeat = defaultSeats.minByOrNull { (sx, sz, _) ->
                    val dx = sx - currentMember.x
                    val dz = sz - currentMember.z
                    dx * dx + dz * dz
                }
                if (nearestSeat != null) {
                    targetX = nearestSeat.first
                    targetZ = nearestSeat.second
                    targetY = nearestSeat.third
                }
            }
        }
        val (clampedX, clampedZ) = CentralDirectorEngine.clampWorldXZ(targetX, targetZ)
        val updatedCast = baseCast.toMutableList()
        updatedCast[idx] = currentMember.copy(
            x = clampedX,
            z = clampedZ,
            yOffset = targetY,
            isSitting = nextSitting
        )
        val charName = CharacterCatalog.findById(currentMember.name, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = idx,
            toast = if (nextSitting) "$charName seated on nearest chair/charpai/chabutra" else "$charName standing up"
        )
    }

    fun setSelectedEditorActorAttire(
        attire: CharacterAttire,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: 0
        if (idx !in baseCast.indices) return
        pushSceneEditUndoSnapshot(state)
        val currentMember = baseCast[idx]
        val updatedCast = baseCast.toMutableList()
        updatedCast[idx] = currentMember.copy(attire = attire)
        val charName = CharacterCatalog.findById(currentMember.name, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = idx,
            toast = "$charName attire: ${attire.label}"
        )
    }

    fun setSelectedEditorActorGesture(
        gesture: ManualHandGesture,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: 0
        if (idx !in baseCast.indices) return
        pushSceneEditUndoSnapshot(state)
        val currentMember = baseCast[idx]
        val updatedCast = baseCast.toMutableList()
        updatedCast[idx] = currentMember.copy(handGesture = gesture)
        val charName = CharacterCatalog.findById(currentMember.name, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = idx,
            toast = "$charName hand gesture: ${gesture.label}"
        )
    }

    fun addEditorCharacter(
        characterId: String,
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        pushSceneEditUndoSnapshot(state)
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val (spotX, spotZ) = CentralDirectorEngine.findNearestOpenSpot(baseCast)
        val newMember = CustomCastMember(
            name = characterId,
            x = spotX,
            z = spotZ,
            facing = FacingMode.CAMERA
        )
        val updatedCast = baseCast + newMember
        val charName = CharacterCatalog.findById(characterId, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = updatedCast.lastIndex,
            toast = "Added $charName (${updatedCast.size} in frame • Auto-Framed)"
        )
    }

    fun flipSelectedEditorActorFacing(
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: 0
        if (idx !in baseCast.indices) return
        pushSceneEditUndoSnapshot(state)
        val currentMember = baseCast[idx]
        val nextFacing = currentMember.facing.nextEditorFacing()
        val updatedCast = baseCast.toMutableList()
        updatedCast[idx] = currentMember.copy(facing = nextFacing)
        val charName = CharacterCatalog.findById(currentMember.name, state.customRigs).name
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = idx,
            toast = "$charName facing ${nextFacing.label}"
        )
    }

    fun removeSelectedEditorActor(
        resolvedFallback: CentralDirectorEngine.ResolvedSceneState? = null
    ) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val baseCast = resolveActiveCueEditableCast(state, resolvedFallback)
        val idx = state.selectedEditorActorIndex ?: return
        if (idx !in baseCast.indices) return
        if (baseCast.size <= 1) {
            _uiState.update { it.copy(toastMessage = "At least 1 character must stay on stage.") }
            return
        }
        pushSceneEditUndoSnapshot(state)
        val removedName = CharacterCatalog.findById(baseCast[idx].name, state.customRigs).name
        val updatedCast = baseCast.toMutableList().apply { removeAt(idx) }
        val nextSel = idx.coerceAtMost(updatedCast.lastIndex)
        updateActiveCueCustomCast(
            newCast = updatedCast,
            newSelectedIndex = nextSel,
            toast = "Removed $removedName (${updatedCast.size} in frame)"
        )
    }

    fun addEditorProp(propType: String) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val existing = state.activeLine?.customProps.orEmpty()
        pushSceneEditUndoSnapshot(state)
        val offsetX = ((existing.size % 5) - 2) * 0.75f
        val offsetZ = if (existing.size % 2 == 0) 2.25f else 1.85f
        val newProp = EditableStageProp(
            id = "prop_${System.currentTimeMillis()}_${existing.size}",
            propType = propType,
            x = offsetX.coerceIn(-3.6f, 3.6f),
            z = offsetZ.coerceIn(0.6f, 4.4f),
            scale = 1.0f
        )
        val updated = existing + newProp
        updateActiveCueCustomProps(
            newProps = updated,
            newSelectedPropId = newProp.id,
            toast = "Added ${EditableStageProp.displayNameFor(propType)} — drag anywhere!"
        )
    }

    fun moveEditorProp(propId: String, worldX: Float, worldZ: Float) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val existing = state.activeLine?.customProps.orEmpty()
        if (existing.none { it.id == propId }) return
        val (clampedX, clampedZ) = CentralDirectorEngine.clampWorldXZ(worldX, worldZ)
        val updated = existing.map { p ->
            if (p.id == propId) p.copy(x = clampedX, z = clampedZ) else p
        }
        updateActiveCueCustomProps(
            newProps = updated,
            newSelectedPropId = propId,
            saveImmediate = false
        )
    }

    fun resizeSelectedEditorProp(deltaScale: Float) {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val propId = state.selectedEditorPropId ?: return
        val existing = state.activeLine?.customProps.orEmpty()
        val target = existing.firstOrNull { it.id == propId } ?: return
        pushSceneEditUndoSnapshot(state)
        val nextScale = (target.scale + deltaScale).coerceIn(0.50f, 1.80f)
        val updated = existing.map { p ->
            if (p.id == propId) p.copy(scale = nextScale) else p
        }
        updateActiveCueCustomProps(
            newProps = updated,
            newSelectedPropId = propId,
            toast = "${EditableStageProp.displayNameFor(target.propType)} size ${(nextScale * 100).toInt()}%"
        )
    }

    fun deleteSelectedEditorProp() {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        val propId = state.selectedEditorPropId ?: return
        val existing = state.activeLine?.customProps.orEmpty()
        val target = existing.firstOrNull { it.id == propId } ?: return
        pushSceneEditUndoSnapshot(state)
        val updated = existing.filterNot { it.id == propId }
        updateActiveCueCustomProps(
            newProps = updated,
            newSelectedPropId = null,
            toast = "Removed ${EditableStageProp.displayNameFor(target.propType)}"
        )
    }

    fun resetEditorAutoLayout() {
        val state = _uiState.value
        if (!state.isSceneEditMode) return
        pushSceneEditUndoSnapshot(state)
        updateActiveCueCustomCast(
            newCast = null,
            newSelectedIndex = 0,
            toast = "Reset cue to automatic director spacing"
        )
    }

    override fun onCleared() {
        super.onCleared()
        playbackJob?.cancel()
        exportJob?.cancel()
        outroPrepJob?.cancel()
        runCatching { activeUploadCall.getAndSet(null)?.cancel() }
        uploadJob?.cancel()
        audioEngine.release()
    }
}
