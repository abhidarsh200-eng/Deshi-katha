package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiDirectorService
import com.example.ai.OpenRouterApiKeyStore
import com.example.ai.OpenRouterDirectorService
import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.data.SampleEpisodeRepository
import com.example.engine.AudioAndLipSyncEngine
import com.example.engine.AutoAssetDesigner
import com.example.engine.CameraFxEngine
import com.example.engine.EdgeTtsTimelineBridge
import com.example.engine.ExportedMediaResult
import com.example.engine.OfflineAudioStorySyncEngine
import com.example.engine.ProductionPackParser
import com.example.engine.SmartDirectorAssistant
import com.example.engine.StageCompositor
import com.example.engine.StoryPropEngine
import com.example.engine.VideoExporter
import com.example.engine.VoiceScriptAlignerEngine
import com.example.model.AssetCategory
import com.example.model.CameraCue
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomAssetMotionPreset
import com.example.model.CustomStageAsset
import com.example.model.DEFAULT_DISCLAIMER_TEXT
import com.example.model.DialogueLine
import com.example.model.IntroConfig
import com.example.model.LightingMode
import com.example.model.MouthShape
import com.example.model.RenderQualityPreset
import com.example.model.SceneCharacterPlacement
import com.example.model.TimelineSegment
import com.example.model.TitleCardAccentTheme
import com.example.model.UploadQueueStatus
import com.example.model.VoiceCluster
import com.example.model.VoiceSpeakerMapping
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata
import com.example.model.YouTubeUploadJob
import com.example.model.cleanEpisodeTitleForDisplay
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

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

    // Asset Browser & 50 Characters + Custom PNG/SVG Stage Assets
    val customRigs: List<CharacterRig> = emptyList(),
    val customAssets: List<CustomStageAsset> = emptyList(),
    val pendingCustomAssetId: String = "",
    val pendingCustomMotionPreset: CustomAssetMotionPreset = CustomAssetMotionPreset.HOVER_SKY,
    val customAssetImportStatus: String? = null,
    val isAutoDesigningAssets: Boolean = false,
    val autoAssetDesignStatus: String? = null,
    val selectedAssetCategory: AssetCategory = AssetCategory.CHARACTERS,
    val assetSearchQuery: String = "",
    val totalIndexedArtifacts: Int = AssetRegistry.TOTAL_ARTIFACT_COUNT,
    val rigImportStatus: String? = null,
    val bundleImportStatus: String? = null,

    // Exporter & Fast 4K/1080p Render Preset
    val selectedRenderQuality: RenderQualityPreset = RenderQualityPreset.UHD_4K,
    val exportState: ExportUiState = ExportUiState(),

    // YouTube Automation & OAuth 2.0 Resumable Upload
    val youtubeEpisodeMainTitle: String = "",
    val youtubeTemplate: YouTubeUploadTemplate = YouTubeUploadTemplate(),
    val thumbnailBitmap: Bitmap? = null,
    val isGeneratingSeo: Boolean = false,
    val seoError: String? = null,
    val oauthClientId: String = "",
    val oauthAccessToken: String = "",
    val youtubeAuthInProgress: Boolean = false,
    val youtubeAuthStatus: String? = null,
    val isDirectUploadingToYouTube: Boolean = false,
    val directYouTubeUploadProgress: Float = 0f,
    val directYouTubeUploadStatus: String? = null,
    val lastUploadedYouTubeUrl: String? = null,
    val pickedUploadVideoFile: File? = null,
    val pickedUploadVideoName: String? = null,
    val selectedPrivacy: String = "unlisted",
    val scheduleDateTimeIso: String = "",
    val uploadQueue: List<YouTubeUploadJob> = emptyList(),
    val toastMessage: String? = null
) {
    val allCharacters: List<CharacterRig>
        get() = customRigs + CharacterCatalog.starterPack50

    val activeScene: ComedyScene?
        get() = episode.scenes.getOrNull(activeSceneIndex) ?: episode.scenes.firstOrNull()

    val activeLine: DialogueLine?
        get() = activeScene?.dialogueLines?.getOrNull(activeLineIndex)

    val introOffsetMs: Long
        get() = introConfig.totalIntroOffsetMs

    val isShowingDisclaimer: Boolean
        get() = introConfig.includeOpeningDisclaimer && playheadMs < introConfig.disclaimerDurationMs

    val isShowingTitleCard: Boolean
        get() = introConfig.includeTitleCard && !isShowingDisclaimer && playheadMs < introOffsetMs

    val shouldRenderIntroOnStage: Boolean
        get() = (isShowingDisclaimer || isShowingTitleCard) &&
            (episode.scenes.isNotEmpty() || isPlaying || isPreviewingIntroOnEmptyStage)

    val episodePlayheadMs: Long
        get() = (playheadMs - introOffsetMs).coerceAtLeast(0L)

    val syncedEpisodePlayheadMs: Long
        get() = (episodePlayheadMs + syncOffsetMs).coerceAtLeast(0L)

    val isOpenRouterReady: Boolean
        get() = openRouterApiKey.isNotBlank()

    val isYouTubeConnected: Boolean
        get() = oauthAccessToken.isNotBlank()

    val resolvedYouTubeFinalTitle: String
        get() = youtubeTemplate.buildFinalTitle(youtubeEpisodeMainTitle)

    val resolvedYouTubeDescription: String
        get() = youtubeTemplate.buildPopulatedDescription(youtubeEpisodeMainTitle)

    val resolvedYouTubeTags: List<String>
        get() = youtubeTemplate.buildFinalTagsList(youtubeEpisodeMainTitle)

    val resolvedYouTubeTagsCsv: String
        get() = youtubeTemplate.buildFinalTagsCsv(youtubeEpisodeMainTitle)

    val hasActiveVoiceover: Boolean
        get() = (
            isUsingUploadedAudio ||
                inputMode == InputMode.MP4_JSON_SCRIPT ||
                inputMode == InputMode.MP3_JSON_SCRIPT
            ) && voiceoverTrack != null
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val directorService = GeminiDirectorService()
    private val openRouterApiKeyStore = OpenRouterApiKeyStore(application)
    private val openRouterDirectorService = OpenRouterDirectorService()
    private val audioEngine = AudioAndLipSyncEngine(application)
    private val customAssetRepository = CustomAssetRepository(application)
    private val youtubeOAuthHelper = YouTubeOAuthHelper(application)
    private val youtubeTemplateStore = YouTubeTemplateStore(application)
    private val youtubeClient = YouTubeUploadClient()
    val cameraFxEngine = CameraFxEngine().apply { loadPresets(application) }

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var playbackJob: Job? = null
    private var exportJob: Job? = null
    private var voiceoverBytes: ByteArray = ByteArray(0)
    private var lastTriggeredSpeechLineId: String? = null
    private var lastTriggeredSegmentLineId: String? = null
    private var lastAutoSfxPlayedEpisodeMs: Long = -18_000L
    private var playbackWallStartMs: Long = 0L
    private var playbackBaseOffsetMs: Long = 0L
    private var voiceoverStartedInPlayback: Boolean = false

    // Untouched original snapshots for lossless Smart Director OFF/ON toggling & Reset to Original JSON
    private var originalUntouchedEpisode: ComedyEpisode? = null
    private var originalUntouchedJsonText: String? = null
    private var originalUntouchedJsonFileName: String? = null

    init {
        val manifestTotal = AssetRegistry.readManifestTotal(application)
        val initialEpisode = SampleEpisodeRepository.createEmptyEpisode()
        val initialCue = CameraCue.WIDE
        val savedOpenRouterKey = openRouterApiKeyStore.loadApiKey()
        val savedCustomAssets = customAssetRepository.loadAllPersistedAssets()
        val savedYtClientId = youtubeOAuthHelper.loadClientId()
        val savedYtToken = youtubeOAuthHelper.loadAccessToken()
        val savedYtTemplate = youtubeTemplateStore.loadTemplate()
        cameraFxEngine.trigger(initialCue, 0f)
        originalUntouchedEpisode = null
        _uiState.update {
            it.copy(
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
                youtubeTemplate = savedYtTemplate,
                totalIndexedArtifacts = manifestTotal,
                openRouterApiKey = savedOpenRouterKey,
                customAssets = savedCustomAssets,
                oauthClientId = savedYtClientId,
                oauthAccessToken = savedYtToken,
                youtubeAuthStatus = if (savedYtToken.isNotBlank()) "YouTube OAuth Connected" else null
            )
        }
        regenerateThumbnail()
        // Load official circular Deshi Katha brand logo & default intro theme in background
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val brandLogo = loadOfficialDeshiKathaLogoBitmap(getApplication())
                if (brandLogo != null) {
                    _uiState.update { s ->
                        s.copy(
                            introConfig = s.introConfig.copy(defaultBrandLogoBitmap = brandLogo),
                            fxTriggerTick = s.fxTriggerTick + 1
                        )
                    }
                }
            }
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
    }

    fun toggleSubtitles() {
        _uiState.update { it.copy(showSubtitles = !it.showSubtitles) }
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
    }

    fun importIntroMusic(uri: Uri, fileName: String) {
        viewModelScope.launch {
            try {
                val (localPath, durMs) = withContext(Dispatchers.IO) {
                    audioEngine.importIntroMusicFile(uri, fileName)
                }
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
            } catch (e: Exception) {
                Log.e(TAG, "Intro music import failed", e)
                _uiState.update { it.copy(toastMessage = "Could not load intro music: ${e.localizedMessage}") }
            }
        }
    }

    fun clearIntroMusic() {
        audioEngine.stopIntroMusic()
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
    }

    fun previewIntroFromStart() {
        pausePlayback()
        _uiState.update {
            it.copy(
                playheadMs = 0L,
                isPreviewingIntroOnEmptyStage = true,
                activeSceneIndex = 0,
                activeLineIndex = 0
            )
        }
        startPlayback()
    }

    fun togglePlayPause() {
        if (_uiState.value.isPlaying) {
            pausePlayback()
        } else {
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
        if (state.episode.scenes.isEmpty() && !hasPlayableIntro) {
            _uiState.update { it.copy(toastMessage = "Upload MP4/MP3 + Director JSON to begin") }
            return
        }

        val maxMs = resolveTotalDurationMs(state)
        val startMs = if (state.playheadMs >= maxMs - 100L) 0L else state.playheadMs
        val intro = state.introConfig
        val introOffsetMs = intro.totalIntroOffsetMs
        lastTriggeredSpeechLineId = null
        lastTriggeredSegmentLineId = null
        lastAutoSfxPlayedEpisodeMs = -18_000L
        voiceoverStartedInPlayback = false

        val useVoiceoverMasterClock = state.hasActiveVoiceover
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()
        audioEngine.stopIntroMusic()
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

        // Start Uploaded Voiceover immediately only if seeking directly into Scene 1+
        if (useVoiceoverMasterClock && startMs >= introOffsetMs) {
            val track = state.voiceoverTrack!!
            voiceoverStartedInPlayback = true
            audioEngine.playVoiceover(
                uri = Uri.parse(track.uriString),
                localFilePath = track.localAudioFilePath,
                seekMs = (startMs - introOffsetMs).toInt()
            )
        }

        playbackWallStartMs = SystemClock.elapsedRealtime()
        playbackBaseOffsetMs = startMs

        // Trigger initial frame state immediately at startMs
        updatePlayheadInternal(startMs, triggerAudio = true)

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            while (isActive && _uiState.value.isPlaying) {
                delay(16L) // Smooth ~60Hz poll synced strictly to Master Clock!
                val current = _uiState.value
                val totalMs = resolveTotalDurationMs(current)
                val curIntro = current.introConfig
                val curIntroOffset = curIntro.totalIntroOffsetMs

                val masterPosMs: Long = if (useVoiceoverMasterClock && voiceoverStartedInPlayback) {
                    if (audioEngine.isVoiceoverCompleted()) {
                        totalMs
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
                        if (useVoiceoverMasterClock && !voiceoverStartedInPlayback) {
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

                if (masterPosMs >= totalMs || (useVoiceoverMasterClock && voiceoverStartedInPlayback && audioEngine.isVoiceoverCompleted())) {
                    pausePlayback()
                    cameraFxEngine.trigger(current.timelineSegments.firstOrNull()?.line?.cameraCue ?: CameraCue.WIDE, 0f)
                    _uiState.update {
                        it.copy(
                            playheadMs = 0L,
                            activeSceneIndex = 0,
                            activeLineIndex = 0,
                            isSpeakingNow = false,
                            activeMouthShape = MouthShape.REST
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
        return (state.introConfig.totalIntroOffsetMs + resolveEpisodeDurationMs(state)).coerceAtLeast(1000L)
    }

    fun pausePlayback() {
        playbackJob?.cancel()
        playbackJob = null
        voiceoverStartedInPlayback = false
        audioEngine.stopSpeech()
        audioEngine.stopVoiceover()
        audioEngine.stopIntroMusic()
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
        if (state.episode.scenes.isEmpty() && state.introConfig.totalIntroOffsetMs <= 0L) return
        val maxMs = resolveTotalDurationMs(state)
        val clamped = targetMs.coerceIn(0L, maxMs)
        val intro = state.introConfig
        val introOffsetMs = intro.totalIntroOffsetMs
        if (state.episode.scenes.isEmpty() && clamped < introOffsetMs) {
            _uiState.update { it.copy(isPreviewingIntroOnEmptyStage = true) }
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

            // Sync Uploaded Voiceover to seek position (shifted by introOffsetMs)
            if (useVoiceover) {
                if (clamped >= introOffsetMs) {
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

        val episodePosMs = (posMs - introOffsetMs).coerceAtLeast(0L)
        val syncedEpisodePosMs = (episodePosMs + current.syncOffsetMs).coerceAtLeast(0L)
        // Strictly match synced time >= start_sec && < end_sec; hold most recent scene during inter-cue micro-gaps
        val exactSeg = current.timelineSegments.firstOrNull { syncedEpisodePosMs >= it.startMs && syncedEpisodePosMs < it.endMs }
        val seg = exactSeg
            ?: current.timelineSegments.lastOrNull { it.startMs <= syncedEpisodePosMs }
            ?: current.timelineSegments.firstOrNull()
            ?: return

        val syncedEpisodePosSec = syncedEpisodePosMs / 1000f
        val useVoiceover = current.hasActiveVoiceover
        val insideCueWindow = exactSeg != null
        val speaking = if (useVoiceover) insideCueWindow else (insideCueWindow && syncedEpisodePosMs >= seg.speechStartMs)
        val progressInLine = if (insideCueWindow && syncedEpisodePosMs >= seg.speechStartMs) {
            ((syncedEpisodePosMs - seg.speechStartMs).toFloat() / seg.line.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        } else 0f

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
        voiceoverBytes = ByteArray(0)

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
                thumbnailHookText = cleanName.uppercase().take(24),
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
                val (extractedTrack, rawBytes, pauseCount) = withContext(Dispatchers.IO) {
                    val (t, b) = audioEngine.extractAudioFromVideoOrAnalyze(uri, fileName, mimeType)
                    val pauses = VoiceScriptAlignerEngine.detectSpeechPauses(t.lipSyncAnalysis, t.durationMs)
                    val primaryCount = pauses.count { it.isPrimaryPause }.takeIf { it > 0 } ?: pauses.size
                    Triple(t, b, primaryCount)
                }
                voiceoverBytes = rawBytes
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

                        val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                            SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, snapshot.customRigs)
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
                        aiState = AiDirectorState.Success(
                            "Slot 1 Ready: ${extractedTrack.fileName} ($durStr • PCM Lip-Sync Ready). Upload/paste Director JSON in Slot 2 and tap Build & Sync Video!"
                        ),
                        toastMessage = "Media loaded ($durStr) — add Director JSON or tap Build & Sync Video!"
                    )
                }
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

                val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                    SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, snapshot.customRigs)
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

                    val effectiveEpisode = if (snapshot.smartDirectorModeEnabled) {
                        SmartDirectorAssistant.applyLightSmartPolish(untouchedEpisode, snapshot.customRigs)
                    } else {
                        untouchedEpisode
                    }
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
    }

    fun clearFullBuildScript() {
        _uiState.update {
            it.copy(
                fullBuildScript = "",
                toastMessage = "Cleared script box"
            )
        }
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
        voiceoverBytes = ByteArray(0)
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
                toastMessage = "Cleared uploaded voiceover — ready for new media"
            )
        }
        regenerateThumbnail()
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
    }

    fun toggleSceneBackgroundLock() {
        updateActiveScene { scene ->
            scene.copy(backgroundLocked = !scene.backgroundLocked)
        }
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
        _uiState.update { it.copy(pendingCustomAssetId = assetId) }
    }

    fun updatePendingCustomMotionPreset(preset: CustomAssetMotionPreset) {
        _uiState.update { it.copy(pendingCustomMotionPreset = preset) }
    }

    fun importCustomStageAsset(uri: Uri, fileName: String) {
        val state = _uiState.value
        val requestedId = state.pendingCustomAssetId
        val preset = state.pendingCustomMotionPreset
        viewModelScope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    customAssetRepository.importCustomAsset(
                        uri = uri,
                        fileName = fileName,
                        requestedAssetId = requestedId,
                        motionPreset = preset
                    )
                }
                _uiState.update { s ->
                    val updatedList = listOf(imported) + s.customAssets.filterNot { it.assetId == imported.assetId }
                    s.copy(
                        customAssets = updatedList,
                        pendingCustomAssetId = "",
                        customAssetImportStatus = "Saved '${imported.assetId}' (${if (imported.isSvg) "SVG" else "PNG"} • ${imported.motionPreset.label})",
                        fxTriggerTick = s.fxTriggerTick + 1,
                        toastMessage = "Custom asset '${imported.assetId}' ready for stage_objects!"
                    )
                }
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
                    toastMessage = "Removed custom asset '$assetId'"
                )
            }
        }
    }

    suspend fun exportLearnedAssetsLibraryFile(): File = withContext(Dispatchers.IO) {
        customAssetRepository.exportLearnedAssetsJsonFile()
    }

    private suspend fun autoDesignMissingAssetsForEpisode(episode: ComedyEpisode) {
        val snapshot = _uiState.value
        val missing = AutoAssetDesigner.findMissingAssetSpecs(episode, snapshot.customAssets)
        if (missing.isEmpty()) return

        _uiState.update {
            it.copy(
                isAutoDesigningAssets = true,
                autoAssetDesignStatus = "Auto-Designing ${missing.size} missing asset(s)..."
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
                    "${summary.aiCount} OpenRouter SVG + ${summary.offlineCount} Offline SVG"
                summary.aiCount > 0 -> "${summary.aiCount} OpenRouter SVG"
                else -> "${summary.offlineCount} Offline SVG"
            }
            _uiState.update { s ->
                val merged = summary.newlyDesigned + s.customAssets.filterNot { newlyById.containsKey(it.assetId) }
                s.copy(
                    customAssets = merged,
                    isAutoDesigningAssets = false,
                    autoAssetDesignStatus = "Auto-Designed ${summary.newlyDesigned.size} asset(s) ($sourceNote) • Saved to GramToon_LearnedAssets",
                    fxTriggerTick = s.fxTriggerTick + 1,
                    toastMessage = "✨ Auto-Designed ${summary.newlyDesigned.size} missing SVG asset(s)!"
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
                    qualityPreset = qualityPreset
                ) { pct, label ->
                    _uiState.update {
                        it.copy(exportState = it.exportState.copy(progress = pct, statusText = label))
                    }
                }
                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            progress = 1f,
                            statusText = "Rendered ${result.qualityLabel} in ${String.format("%.1f", result.elapsedSec)}s (${result.file.name})",
                            lastExported = result
                        ),
                        pickedUploadVideoFile = null,
                        pickedUploadVideoName = null,
                        toastMessage = if (result.gallerySavedName != null) {
                            "Saved ${result.width}x${result.height} MP4 (${result.gallerySavedName}) — Ready for YouTube Upload!"
                        } else {
                            "${result.width}x${result.height} MP4 ready for YouTube Upload!"
                        }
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

    fun regenerateThumbnail() {
        viewModelScope.launch(Dispatchers.Default) {
            val state = _uiState.value
            val bmp = StageCompositor.renderYouTubeThumbnailBitmap(state.episode, state.customRigs)
            _uiState.update { it.copy(thumbnailBitmap = bmp) }
        }
    }

    suspend fun saveThumbnailToFile(): File? {
        val bmp = _uiState.value.thumbnailBitmap ?: return null
        return VideoExporter.saveThumbnailPng(getApplication(), bmp, _uiState.value.episode.title)
    }

    fun generateYouTubeSeoWithGemini() {
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingSeo = true, seoError = null) }
            try {
                val meta = directorService.generateYouTubeSeo(_uiState.value.episode)
                val cleanMain = cleanEpisodeTitleForDisplay(meta.title)
                _uiState.update { s ->
                    val mergedMeta = s.youtubeTemplate.applyToMetadata(meta, cleanMain)
                    s.copy(
                        youtubeEpisodeMainTitle = cleanMain,
                        episode = s.episode.copy(youtubeMetadata = mergedMeta),
                        isGeneratingSeo = false,
                        toastMessage = "YouTube Episode Title & Thumbnail Hook generated!"
                    )
                }
                regenerateThumbnail()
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
            val syncedMeta = s.youtubeTemplate.applyToMetadata(s.episode.youtubeMetadata, mainTitle)
            s.copy(
                youtubeEpisodeMainTitle = mainTitle,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
    }

    fun updateYouTubeTitleSuffix(suffix: String) {
        youtubeTemplateStore.saveTitleSuffix(suffix)
        _uiState.update { s ->
            val updatedTemplate = s.youtubeTemplate.copy(titleSuffix = suffix)
            val syncedMeta = updatedTemplate.applyToMetadata(s.episode.youtubeMetadata, s.youtubeEpisodeMainTitle)
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
    }

    fun updateYouTubeDescriptionTemplate(template: String) {
        youtubeTemplateStore.saveDescriptionTemplate(template)
        _uiState.update { s ->
            val updatedTemplate = s.youtubeTemplate.copy(descriptionTemplate = template)
            val syncedMeta = updatedTemplate.applyToMetadata(s.episode.youtubeMetadata, s.youtubeEpisodeMainTitle)
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
    }

    fun updateYouTubeBaseTags(tagsCsv: String) {
        youtubeTemplateStore.saveBaseTags(tagsCsv)
        _uiState.update { s ->
            val updatedTemplate = s.youtubeTemplate.copy(baseTagsText = tagsCsv)
            val syncedMeta = updatedTemplate.applyToMetadata(s.episode.youtubeMetadata, s.youtubeEpisodeMainTitle)
            s.copy(
                youtubeTemplate = updatedTemplate,
                episode = s.episode.copy(youtubeMetadata = syncedMeta)
            )
        }
    }

    fun resetYouTubeTemplateToDefaults() {
        val defaults = youtubeTemplateStore.resetToDefaults()
        _uiState.update { s ->
            val syncedMeta = defaults.applyToMetadata(s.episode.youtubeMetadata, s.youtubeEpisodeMainTitle)
            s.copy(
                youtubeTemplate = defaults,
                episode = s.episode.copy(youtubeMetadata = syncedMeta),
                toastMessage = "Restored Deshi Katha YouTube Upload Template defaults"
            )
        }
    }

    fun updateYouTubeTitle(title: String) {
        updateYouTubeEpisodeMainTitle(title)
    }

    fun updateYouTubeDescription(desc: String) {
        updateYouTubeDescriptionTemplate(desc)
    }

    fun updateThumbnailHook(hook: String) {
        _uiState.update { it.copy(episode = it.episode.copy(youtubeMetadata = it.episode.youtubeMetadata.copy(thumbnailHookText = hook))) }
        regenerateThumbnail()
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

    fun setSelectedPrivacy(privacy: String) {
        _uiState.update { it.copy(selectedPrivacy = privacy) }
    }

    fun updateScheduleIso(iso: String) {
        _uiState.update { it.copy(scheduleDateTimeIso = iso) }
    }

    /**
     * Direct 1-click "▶ Upload to YouTube" workflow from StagePreviewCard or YouTube Dashboard:
     * Uses the latest rendered 4K/1080p/720p MP4 (or user-picked `.mp4`/`.webm` file),
     * or auto-renders at `selectedRenderQuality` if no rendered file exists yet, then executes
     * YouTube Data API v3 Resumable Upload with live `%` progress and clickable `youtu.be` link!
     */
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
            episodeMainTitle = state.youtubeEpisodeMainTitle.ifBlank { cleanEpisodeTitleForDisplay(state.episode.title) }
        )

        val initialJob = YouTubeUploadJob(
            jobId = jobId,
            episodeTitle = resolvedMetaAtStart.title,
            scheduledTimeIso = scheduledIso,
            privacyStatus = state.selectedPrivacy,
            status = UploadQueueStatus.QUEUED,
            progress = 0.05f,
            statusDetail = "Preparing video for YouTube Resumable Upload..."
        )
        _uiState.update {
            it.copy(
                uploadQueue = listOf(initialJob) + it.uploadQueue,
                isDirectUploadingToYouTube = true,
                directYouTubeUploadProgress = 0.04f,
                directYouTubeUploadStatus = "Preparing YouTube upload...",
                lastUploadedYouTubeUrl = null
            )
        }

        viewModelScope.launch {
            fun updateJob(transform: (YouTubeUploadJob) -> YouTubeUploadJob) {
                _uiState.update { s ->
                    s.copy(uploadQueue = s.uploadQueue.map { if (it.jobId == jobId) transform(it) else it })
                }
            }

            try {
                val readyExternal = state.pickedUploadVideoFile?.takeIf { it.exists() && it.length() > 0L }
                val readyRendered = state.exportState.lastExported?.file?.takeIf { it.exists() && it.length() > 0L }
                val videoFile = readyExternal ?: readyRendered ?: run {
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
                        qualityPreset = qualityPreset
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

                updateJob { it.copy(status = UploadQueueStatus.RENDERING, progress = 0.52f, statusDetail = "Uploading ${videoFile.name} to YouTube (Resumable API)...") }
                _uiState.update {
                    it.copy(
                        directYouTubeUploadProgress = 0.52f,
                        directYouTubeUploadStatus = "Uploading to YouTube: 0%"
                    )
                }

                val latestState = _uiState.value
                val uploadMetadata = latestState.youtubeTemplate.applyToMetadata(
                    baseMetadata = latestState.episode.youtubeMetadata,
                    episodeMainTitle = latestState.youtubeEpisodeMainTitle.ifBlank {
                        cleanEpisodeTitleForDisplay(latestState.episode.title)
                    }
                )

                val result = youtubeClient.uploadVideo(
                    accessToken = latestState.oauthAccessToken,
                    videoFile = videoFile,
                    metadata = uploadMetadata,
                    privacyStatus = latestState.selectedPrivacy,
                    scheduledPublishIso = scheduledIso,
                    onProgress = { uploadFrac ->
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
                    }
                )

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
            } catch (e: Exception) {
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
                        directYouTubeUploadProgress = 0f,
                        directYouTubeUploadStatus = msg,
                        toastMessage = msg
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        playbackJob?.cancel()
        exportJob?.cancel()
        audioEngine.release()
    }
}
