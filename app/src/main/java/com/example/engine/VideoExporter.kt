package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.CustomStageAsset
import com.example.model.IntroConfig
import com.example.model.RenderQualityPreset
import com.example.model.TimelineSegment
import com.example.model.ViralFxConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil

private const val EXPORT_TAG = "VideoExporter"

data class ExportedMediaResult(
    val file: File,
    val gallerySavedName: String?,
    val durationSec: Float,
    val totalFrames: Int,
    val hasMixedAudio: Boolean = false,
    val width: Int = 1280,
    val height: Int = 720,
    val qualityLabel: String = "720p HD",
    val elapsedSec: Float = 0f,
    val fileSizeMb: Float = 0f,
    val isAutoUploadSafe: Boolean = false
)

object VideoExporter {

    private const val DEFAULT_FPS = 24
    private const val MIX_SAMPLE_RATE = 48000
    private const val MIX_CHANNELS = 2
    private const val BYTES_PER_STEREO_FRAME = MIX_CHANNELS * 2
    private const val DEFAULT_AAC_BITRATE = 96_000
    const val CLOUDINARY_SAFE_MAX_TARGET_BYTES = 82L * 1024L * 1024L
    const val ADAPTIVE_AUDIO_BPS = 96_000
    const val MIN_ADAPTIVE_VIDEO_BPS = 450_000
    const val MAX_ADAPTIVE_VIDEO_BPS = 2_000_000

    /**
     * Dynamically calculates H.264 video bitrate based on [totalDurationSec] so the final MP4 stays
     * safely below Cloudinary's 100 MB free-tier limit (targeting <= 82 MB total):
     * - `maxTargetBytes = 82 * 1024 * 1024`
     * - `audioBps = 96_000`
     * - `safeVideoBps = min(2_000_000, max(450_000, floor((maxTargetBytes * 8) / max(30, totalDurationSec)) - audioBps))`
     */
    fun calculateSafeAdaptiveVideoBitrate(
        totalDurationSec: Double,
        maxTargetBytes: Long = CLOUDINARY_SAFE_MAX_TARGET_BYTES,
        audioBps: Int = ADAPTIVE_AUDIO_BPS
    ): Int {
        val clampedDurationSec = kotlin.math.max(30.0, totalDurationSec)
        val totalTargetBps = kotlin.math.floor((maxTargetBytes.toDouble() * 8.0) / clampedDurationSec).toLong()
        val rawVideoBps = totalTargetBps - audioBps.toLong()
        return rawVideoBps.coerceIn(MIN_ADAPTIVE_VIDEO_BPS.toLong(), MAX_ADAPTIVE_VIDEO_BPS.toLong()).toInt()
    }

    /**
     * Builds explicit timestamped TimelineSegments from the episode.
     * Respects explicit startSec/endSec if already stamped (e.g., exact audio-duration sync)
     * so every segment strictly covers [startMs, endMs) with zero drift.
     */
    fun buildTimelineSegments(episode: ComedyEpisode): List<TimelineSegment> {
        val segments = mutableListOf<TimelineSegment>()
        var cursorMs = 0L
        episode.scenes.forEachIndexed { sIdx, scene ->
            scene.dialogueLines.forEachIndexed { lIdx, line ->
                val hasExplicit = line.endSec > line.startSec
                val start = if (hasExplicit) (line.startSec * 1000f).toLong() else cursorMs
                val end = if (hasExplicit) (line.endSec * 1000f).toLong().coerceAtLeast(start + 250L) else (start + line.pauseBeforeMs + line.durationMs)
                val speechStart = (start + line.pauseBeforeMs).coerceAtMost(end - 120L).coerceAtLeast(start)
                segments.add(
                    TimelineSegment(
                        sceneIndex = sIdx,
                        lineIndex = lIdx,
                        startMs = start,
                        speechStartMs = speechStart,
                        endMs = end,
                        scene = scene,
                        line = line
                    )
                )
                cursorMs = end
            }
        }
        return segments
    }

    /**
     * Exports the FULL-LENGTH animated episode (supporting up to 10+ minute episodes & full uploaded audio.duration — NEVER stopping early!)
     * to a playable 16:9 HD H.264 MP4 video with:
     *  - CameraFXEngine transform + post-character overlay FX
     *  - Real-time PCM Lip-Sync visemes
     *  - Mixed Voiceover Audio + All Triggered Comedy SFX (.wav) encoded to AAC inside the MP4!
     */
    suspend fun exportEpisodeToMp4(
        context: Context,
        episode: ComedyEpisode,
        customRigs: List<CharacterRig>,
        audioEngine: AudioAndLipSyncEngine,
        sfxEnabled: Boolean = true,
        showSubtitles: Boolean = true,
        introConfig: IntroConfig = IntroConfig(),
        syncOffsetMs: Long = 0L,
        voiceoverDurationMs: Long? = null,
        voiceoverEnvelope: List<Float>? = null,
        lipSyncAnalysis: AudioLipSyncAnalysis? = null,
        audioFilePath: String? = null,
        customAssets: List<CustomStageAsset> = emptyList(),
        qualityPreset: RenderQualityPreset = RenderQualityPreset.YOUTUBE_AUTO_1080,
        stageRenderMode: com.example.model.StageRenderMode = com.example.model.StageRenderMode.HYBRID_3D,
        stageAspectPreset: com.example.model.StageAspectPreset = com.example.model.StageAspectPreset.LANDSCAPE_16_9,
        viralFxConfig: ViralFxConfig = ViralFxConfig(),
        clipWindowMs: LongRange? = null,
        isShortClipExport: Boolean = false,
        onStats: (Float) -> Unit = {},
        onProgress: (Float, String) -> Unit
    ): ExportedMediaResult = withContext(Dispatchers.IO) {
        val renderStartWallMs = System.currentTimeMillis()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DeshiKathaStudio:RenderWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(45L * 60_000L)
            }
        }.getOrNull()

        val renderChunksDir = File(context.cacheDir, "render_chunks").apply {
            mkdirs()
            listFiles()?.forEach { stale -> runCatching { stale.deleteRecursively() } }
        }
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = episode.title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "episode" }

        try {
            val (effectiveQuality, preferredCodecName) = resolveSupportedRenderPresetAndCodec(qualityPreset, stageAspectPreset)
            val isPortraitExport = stageAspectPreset == com.example.model.StageAspectPreset.PORTRAIT_9_16
            val outWidth = if (isPortraitExport) effectiveQuality.height else effectiveQuality.width
            val outHeight = if (isPortraitExport) effectiveQuality.width else effectiveQuality.height
            val targetFps = effectiveQuality.fps.coerceIn(15, 60)

            val fileSuffix = if (isShortClipExport) "short_9x16" else effectiveQuality.fileSuffix
            val stagingVideoFile = File(renderChunksDir, "${safeTitle}_${fileSuffix}_${System.currentTimeMillis()}.mp4.part")
            val outFile = File(exportsDir, "${safeTitle}_${fileSuffix}.mp4")
            val tempMixedAacFile = File(renderChunksDir, "mixed_audio_${System.currentTimeMillis()}.m4a")

            val segments = buildTimelineSegments(episode)
            val timelineEndMs = segments.lastOrNull()?.endMs ?: 4000L
            val episodeExportMs = maxOf(timelineEndMs, voiceoverDurationMs ?: 0L).coerceAtLeast(2000L)

            val isClipExport = clipWindowMs != null
            val clipStartMs = clipWindowMs?.first?.coerceAtLeast(0L) ?: 0L
            val clipEndMs = clipWindowMs?.last?.coerceAtLeast(clipStartMs + 2000L) ?: episodeExportMs
            val effectiveClipDurationMs = if (isClipExport) {
                (clipEndMs - clipStartMs).coerceAtLeast(2000L)
            } else {
                episodeExportMs
            }
            val effectiveIntroConfig = if (isClipExport) {
                introConfig.copy(
                    includeOpeningDisclaimer = false,
                    includeTitleCard = false,
                    includeBrandedOutro = false
                )
            } else {
                introConfig
            }
            val introOffsetMs = effectiveIntroConfig.totalIntroOffsetMs
            val outroStartMs = introOffsetMs + effectiveClipDurationMs
            val outroDurationMs = if (effectiveIntroConfig.includeBrandedOutro) effectiveIntroConfig.outroDurationMs else 0L
            // FULL intro + episode / clip duration + optional 5.5s branded Outro
            val exportMs = outroStartMs + outroDurationMs
            val totalFrames = ceil((exportMs / 1000.0) * targetFps).toInt().coerceAtLeast(24)

            val resolvedOutroMusicPath = if (outroDurationMs > 0L) {
                val existing = effectiveIntroConfig.outroMusicLocalPath?.takeIf { File(it).exists() && File(it).length() > 44L }
                existing ?: runCatching {
                    audioEngine.prepareOutroMusicClipWav(
                        voiceoverPath = audioFilePath,
                        lipSyncAnalysis = lipSyncAnalysis,
                        introMusicPath = effectiveIntroConfig.introMusicLocalPath
                    )
                }.getOrNull()
            } else null

        val totalDurationSec = (exportMs / 1000.0).coerceAtLeast(1.0)
        val safeVideoBps = calculateSafeAdaptiveVideoBitrate(totalDurationSec)

        // Step 1: Build Mixed Audio Track (Intro Theme Music w/ 1.2s auto-fade + Voiceover + Comedy SFX WAVs + 5.0s Outro Music) into AAC .m4a
        val renderLabel = if (isShortClipExport) "30s Short 9:16" else effectiveQuality.shortBadge
        onProgress(0.02f, "Rendering $renderLabel: 2% • Mixing Voice & SFX...")
        val mixedAudioReady = buildMixedAacAudioFile(
            outM4aFile = tempMixedAacFile,
            durationMs = exportMs,
            introConfig = effectiveIntroConfig,
            syncOffsetMs = syncOffsetMs,
            voiceoverFilePath = audioFilePath,
            segments = segments,
            audioEngine = audioEngine,
            sfxEnabled = sfxEnabled,
            aacBitrate = minOf(effectiveQuality.audioBitrate, ADAPTIVE_AUDIO_BPS),
            outroStartMs = outroStartMs,
            outroDurationMs = outroDurationMs,
            outroMusicPath = resolvedOutroMusicPath,
            clipStartMs = clipStartMs
        )

        // Choose best audio source for muxing (mixed intro+voice+SFX+outro AAC -> else raw voiceover AAC fallback if full episode without intro/outro)
        var audioExtractor: MediaExtractor? = null
        var audioSourceFormat: MediaFormat? = null
        val candidateAudioPaths = buildList {
            if (mixedAudioReady && tempMixedAacFile.exists() && tempMixedAacFile.length() > 0L) {
                add(tempMixedAacFile.absolutePath)
            }
            if (!isClipExport && introOffsetMs == 0L && outroDurationMs == 0L && !audioFilePath.isNullOrBlank()) {
                add(audioFilePath)
            }
        }
        for (path in candidateAudioPaths) {
            val f = File(path)
            if (!f.exists() || f.length() == 0L) continue
            val opened = runCatching {
                val ex = MediaExtractor()
                ex.setDataSource(f.absolutePath)
                var matchedFmt: MediaFormat? = null
                for (i in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(i)
                    val m = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (m == MediaFormat.MIMETYPE_AUDIO_AAC || m == "audio/mp4a-latm") {
                        ex.selectTrack(i)
                        matchedFmt = fmt
                        break
                    }
                }
                if (matchedFmt != null) {
                    audioExtractor = ex
                    audioSourceFormat = matchedFmt
                    true
                } else {
                    ex.release()
                    false
                }
            }.getOrDefault(false)
            if (opened) break
        }

        // Step 2: Configure 30fps H.264 Video Encoder (4K UHD 3840x2160 / 1080p HD / 720p HD) & CameraFxEngine
        var actualWidth = outWidth
        var actualHeight = outHeight
        var actualQuality = effectiveQuality
        var activeFps = targetFps
        var encodedVideoBytes = 0L

        val exportCameraFx = CameraFxEngine().apply { loadPresets(context) }
        var lastExportSegmentKey: String? = null

        var codec = if (preferredCodecName != null) {
            runCatching { MediaCodec.createByCodecName(preferredCodecName) }
                .getOrElse { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }
        } else {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        }
        val muxer = MediaMuxer(stagingVideoFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false
        var muxedAudio = false

        try {
            var configured = false
            val fallbackPresets = listOf(effectiveQuality, RenderQualityPreset.FHD_1080, RenderQualityPreset.HD_720).distinct()
            val profileAttempts = intArrayOf(
                MediaCodecInfo.CodecProfileLevel.AVCProfileMain,
                MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
                -1
            )
            for (candidatePreset in fallbackPresets) {
                val candW = if (isPortraitExport) candidatePreset.height else candidatePreset.width
                val candH = if (isPortraitExport) candidatePreset.width else candidatePreset.height
                val adaptiveBitrate = if (candidatePreset == RenderQualityPreset.UHD_4K) {
                    minOf(candidatePreset.bitrate, safeVideoBps * 2)
                } else {
                    safeVideoBps
                }
                for (profileAttempt in profileAttempts) {
                    val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, candW, candH).apply {
                        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                        setInteger(MediaFormat.KEY_BIT_RATE, adaptiveBitrate)
                        if (profileAttempt >= 0) {
                            setInteger(
                                MediaFormat.KEY_BITRATE_MODE,
                                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                            )
                        }
                        setInteger(MediaFormat.KEY_FRAME_RATE, candidatePreset.fps)
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2) // Keyframe every 48 frames at 24fps
                        if (profileAttempt > 0) {
                            setInteger(MediaFormat.KEY_PROFILE, profileAttempt)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                        }
                        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    }
                    val ok = runCatching {
                        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        actualWidth = candW
                        actualHeight = candH
                        actualQuality = candidatePreset
                        activeFps = candidatePreset.fps
                        configured = true
                        break
                    } else {
                        runCatching { codec.release() }
                        codec = if (preferredCodecName != null) {
                            runCatching { MediaCodec.createByCodecName(preferredCodecName) }
                                .getOrElse { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }
                        } else {
                            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                        }
                    }
                }
                if (configured) break
            }
            if (!configured) {
                throw IllegalStateException("No H.264 encoder configuration available on this device.")
            }
            val inputSurface = codec.createInputSurface()
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var encodedVideoFrameIndex = 0L
            val syncFrameBundle = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    codec.signalEndOfInputStream()
                }
                while (true) {
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                videoTrackIndex = muxer.addTrack(codec.outputFormat)
                                if (audioSourceFormat != null) {
                                    audioTrackIndex = runCatching { muxer.addTrack(audioSourceFormat!!) }.getOrDefault(-1)
                                }
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIndex >= 0 -> {
                            val encodedData = codec.getOutputBuffer(outIndex)
                            if (encodedData != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                // Enforce exact Constant Frame Rate (CFR) PTS (frameIndex * 1_000_000 / fps)
                                bufferInfo.presentationTimeUs = Math.round(
                                    encodedVideoFrameIndex * (1_000_000.0 / activeFps.toDouble())
                                )
                                encodedVideoFrameIndex++
                                muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                                encodedVideoBytes += bufferInfo.size.toLong()
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val actualTotalFrames = ceil((exportMs / 1000.0) * activeFps).toInt().coerceAtLeast(24)
            var lastExportSceneId: String? = null
            var useHardwareCanvas = true
            var lastProgressUiMs = 0L
            for (frameIdx in 0 until actualTotalFrames) {
                if (frameIdx % 15 == 0) {
                    currentCoroutineContext().ensureActive()
                }
                // Trigger explicit keyframe every 48 frames (2s @ 24fps) for fast YouTube seeking/processing
                if (frameIdx > 0 && frameIdx % 48 == 0) {
                    runCatching { codec.setParameters(syncFrameBundle) }
                }

                // Zero-drift deterministic offline CFR clock: exact t = frameIndex / 24.0 (zero accumulated float drift!)
                val frameTimeSecDouble = MasterClockSyncEngine.computeOfflineFrameTimeSec(frameIdx, activeFps)
                val frameMs = MasterClockSyncEngine.computeOfflineFrameMs(frameIdx, activeFps)

                val canvas = if (useHardwareCanvas) {
                    try {
                        inputSurface.lockHardwareCanvas()
                    } catch (_: Throwable) {
                        useHardwareCanvas = false
                        inputSurface.lockCanvas(null)
                    }
                } else {
                    inputSurface.lockCanvas(null)
                }
                try {
                    when {
                        frameMs < effectiveIntroConfig.disclaimerDurationMs -> {
                            StageCompositor.renderOpeningDisclaimerFrame(
                                canvas = canvas,
                                targetWidth = actualWidth.toFloat(),
                                targetHeight = actualHeight.toFloat(),
                                introConfig = effectiveIntroConfig,
                                elapsedSec = frameMs / 1000f
                            )
                        }
                        frameMs < introOffsetMs -> {
                            StageCompositor.renderEpisodeTitleCardFrame(
                                canvas = canvas,
                                targetWidth = actualWidth.toFloat(),
                                targetHeight = actualHeight.toFloat(),
                                episode = episode,
                                introConfig = effectiveIntroConfig,
                                elapsedSec = (frameMs - effectiveIntroConfig.disclaimerDurationMs) / 1000f
                            )
                        }
                        outroDurationMs > 0L && frameMs >= outroStartMs -> {
                            StageCompositor.renderBrandedOutroFrame(
                                canvas = canvas,
                                targetWidth = actualWidth.toFloat(),
                                targetHeight = actualHeight.toFloat(),
                                introConfig = effectiveIntroConfig,
                                outroElapsedSec = ((frameMs - outroStartMs).coerceAtLeast(0L)) / 1000f,
                                context = context
                            )
                        }
                        else -> {
                            val localEpisodeSecDouble = (frameTimeSecDouble - (introOffsetMs / 1000.0)).coerceAtLeast(0.0)
                            val localEpisodeMs = Math.round(localEpisodeSecDouble * 1000.0)
                            val voiceoverClipBaseMs = if (isClipExport) (clipStartMs - syncOffsetMs).coerceAtLeast(0L) else 0L
                            val episodeFrameMs = voiceoverClipBaseMs + localEpisodeMs
                            val syncedEpisodeSecDouble = if (isClipExport) {
                                (clipStartMs / 1000.0) + localEpisodeSecDouble
                            } else {
                                (localEpisodeSecDouble + (syncOffsetMs / 1000.0)).coerceAtLeast(0.0)
                            }
                            val syncedTimeSec = syncedEpisodeSecDouble.toFloat()

                            // Zero-drift strict [start_sec, end_sec) cue resolution via MasterClockSyncEngine
                            val resolvedCue = MasterClockSyncEngine.resolveCueAtTimeSec(
                                segments = segments,
                                timeSec = syncedEpisodeSecDouble
                            )
                            val activeSeg = resolvedCue.segment
                            val scene = activeSeg?.scene ?: episode.scenes.first()
                            val line = activeSeg?.line

                            // Auto-dispose unused scene/character caches on scene_id switch to keep Android RAM flat
                            if (lastExportSceneId != scene.sceneId) {
                                lastExportSceneId = scene.sceneId
                                val activeCastIds = buildSet {
                                    scene.charactersPresent.forEach { add(it.characterId) }
                                    scene.backgroundCharacters.forEach { add(it) }
                                    line?.speakerId?.let { add(it) }
                                    line?.cueLeftCharacterId?.let { add(it) }
                                    line?.cueRightCharacterId?.let { add(it) }
                                    line?.customCast?.forEach { add(it.name) }
                                }
                                StageCompositor.onSceneSwitched(
                                    newSceneId = scene.sceneId,
                                    activeCharacterIds = activeCastIds
                                )
                            }

                            // Trigger CameraFX strictly when entering a new line/scene timestamp window!
                            if (activeSeg != null && activeSeg.line.id != lastExportSegmentKey) {
                                lastExportSegmentKey = activeSeg.line.id
                                exportCameraFx.trigger(
                                    cue = activeSeg.line.cameraCue,
                                    timeSec = syncedTimeSec,
                                    explicitBwAllowed = activeSeg.line.explicitBwFreeze
                                )
                            }

                            val isSpeaking = resolvedCue.isInsideSpeechWindow
                            val lineProgress = resolvedCue.speechProgress01

                            val voiceAmp = voiceoverEnvelope?.takeIf { it.isNotEmpty() }?.let { env ->
                                val envIdx = ((episodeFrameMs.toFloat() / episodeExportMs.coerceAtLeast(1L)) * env.size).toInt().coerceIn(0, env.lastIndex)
                                env[envIdx]
                            }
                            val mouth = AudioAndLipSyncEngine.computeMouthShape(
                                text = line?.text.orEmpty(),
                                progressInLine = lineProgress,
                                isSpeaking = isSpeaking,
                                playheadMs = episodeFrameMs,
                                lipSyncAnalysis = lipSyncAnalysis,
                                voiceoverAmplitude = voiceAmp
                            )

                            StageCompositor.renderFrame(
                                canvas = canvas,
                                targetWidth = actualWidth.toFloat(),
                                targetHeight = actualHeight.toFloat(),
                                scene = scene,
                                activeLine = line,
                                timeSec = syncedTimeSec,
                                isSpeaking = isSpeaking,
                                mouthShape = mouth,
                                customRigs = customRigs,
                                cameraFx = exportCameraFx,
                                showSubtitle = showSubtitles,
                                introConfig = effectiveIntroConfig,
                                customAssets = customAssets,
                                renderMode = stageRenderMode,
                                viralFxConfig = viralFxConfig,
                                episodeShoutouts = episode.viewerShoutouts,
                                episodeEasterEggs = episode.easterEggs,
                                isShortVerticalMode = isShortClipExport || actualHeight > actualWidth
                            )
                        }
                    }
                    // Smooth 0.35s cinematic horizontal whip-pan motion-blur / iris wipe across Disclaimer -> Title Card -> Scene cuts
                    if (!isClipExport) {
                        val whipState = StageCompositor.computeSceneTransitionWhipState(
                            playheadMs = frameMs,
                            introConfig = effectiveIntroConfig,
                            segments = segments,
                            syncOffsetMs = syncOffsetMs
                        )
                        StageCompositor.drawCinematicWhipPanTransitionOverlay(
                            canvas = canvas,
                            targetWidth = actualWidth.toFloat(),
                            targetHeight = actualHeight.toFloat(),
                            state = whipState
                        )
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)

                val isSecBoundary = frameIdx % activeFps == 0 || frameIdx == actualTotalFrames - 1
                val nowUiMs = SystemClock.elapsedRealtime()
                if (isSecBoundary && (nowUiMs - lastProgressUiMs >= 200L || frameIdx == actualTotalFrames - 1)) {
                    lastProgressUiMs = nowUiMs
                    val pct = 0.08f + ((frameIdx + 1).toFloat() / actualTotalFrames) * 0.86f
                    val pctDisplay = (pct * 100f).toInt().coerceIn(8, 94)
                    val currentBytes = maxOf(stagingVideoFile.length(), encodedVideoBytes)
                    val currentMb = currentBytes / (1024f * 1024f)
                    onStats(currentMb)
                    val sizeText = if (actualQuality.isAutoUploadSafe) {
                        "${String.format("%.1f", currentMb)} MB / <100 MB Auto-Safe"
                    } else {
                        val elapsedWallSec = ((System.currentTimeMillis() - renderStartWallMs) / 1000L).coerceAtLeast(0L)
                        "${String.format("%.1f", currentMb)} MB (${formatSec(elapsedWallSec)})"
                    }
                    onProgress(
                        pct.coerceIn(0.08f, 0.94f),
                        "Rendering ${actualQuality.shortBadge}: $pctDisplay% • $sizeText"
                    )
                }
            }

            drainEncoder(endOfStream = true)
            inputSurface.release()

            // Step 3: Mux full-duration mixed Voice + Comedy SFX 48kHz Stereo AAC audio track until exact audio end!
            if (muxerStarted && audioTrackIndex >= 0 && audioExtractor != null) {
                val preMuxMb = maxOf(stagingVideoFile.length(), encodedVideoBytes) / (1024f * 1024f)
                onStats(preMuxMb)
                onProgress(0.96f, "Rendering ${actualQuality.shortBadge}: 96% • ${String.format("%.1f", preMuxMb)} MB • Muxing Audio...")
                runCatching {
                    val ex = audioExtractor!!
                    val audioBuf = ByteBuffer.allocate(256 * 1024)
                    val audioInfo = MediaCodec.BufferInfo()
                    val maxAudioUs = exportMs * 1000L + 100_000L
                    while (true) {
                        val size = ex.readSampleData(audioBuf, 0)
                        if (size < 0) break
                        val pts = ex.sampleTime
                        if (pts > maxAudioUs) break
                        audioInfo.offset = 0
                        audioInfo.size = size
                        audioInfo.presentationTimeUs = pts.coerceAtLeast(0L)
                        @Suppress("DEPRECATION")
                        audioInfo.flags = ex.sampleFlags
                        muxer.writeSampleData(audioTrackIndex, audioBuf, audioInfo)
                        muxedAudio = true
                        ex.advance()
                    }
                }.onFailure {
                    Log.w(EXPORT_TAG, "Audio mux step encountered warning", it)
                }
            }
        } finally {
            runCatching { audioExtractor?.release() }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
            runCatching { tempMixedAacFile.delete() }
        }

        if (outFile.exists()) {
            outFile.delete()
        }
        if (stagingVideoFile.exists() && stagingVideoFile.length() > 0L) {
            onProgress(0.98f, "Optimizing MP4 FastStart (moov-first for instant YouTube HD)...")
            val fastStarted = relocateMoovToFrontFastStart(stagingVideoFile, outFile)
            if (fastStarted) {
                runCatching { stagingVideoFile.delete() }
            } else if (!stagingVideoFile.renameTo(outFile)) {
                stagingVideoFile.inputStream().use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                stagingVideoFile.delete()
            }
        }

        val totalElapsedSec = ((System.currentTimeMillis() - renderStartWallMs) / 1000f).coerceAtLeast(0.1f)
        val finalSizeMb = outFile.length() / (1024f * 1024f)
        onStats(finalSizeMb)
        onProgress(0.99f, "Finalized ${String.format("%.1f", finalSizeMb)} MB ${actualQuality.shortBadge} MP4...")
        val galleryName = saveVideoToGalleryMediaStore(context, outFile)
        ExportedMediaResult(
            file = outFile,
            gallerySavedName = galleryName,
            durationSec = exportMs / 1000f,
            totalFrames = ceil((exportMs / 1000.0) * activeFps).toInt().coerceAtLeast(24),
            hasMixedAudio = muxedAudio,
            width = actualWidth,
            height = actualHeight,
            qualityLabel = actualQuality.label,
            elapsedSec = totalElapsedSec,
            fileSizeMb = finalSizeMb,
            isAutoUploadSafe = finalSizeMb < 100f
        )
        } finally {
            renderChunksDir.listFiles()?.forEach { leftover -> runCatching { leftover.deleteRecursively() } }
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    /**
     * Checks device H.264 AVC hardware/software encoder capabilities and returns the highest
     * supported preset + matching encoder name up to [requested] (4K 3840x2160 -> 1080p -> 720p).
     */
    private fun resolveSupportedRenderPresetAndCodec(
        requested: RenderQualityPreset,
        aspectPreset: com.example.model.StageAspectPreset = com.example.model.StageAspectPreset.LANDSCAPE_16_9
    ): Pair<RenderQualityPreset, String?> {
        val isPortrait = aspectPreset == com.example.model.StageAspectPreset.PORTRAIT_9_16
        val candidates = when (requested) {
            RenderQualityPreset.YOUTUBE_AUTO_1080 -> listOf(RenderQualityPreset.YOUTUBE_AUTO_1080, RenderQualityPreset.HD_720)
            RenderQualityPreset.UHD_4K -> listOf(RenderQualityPreset.UHD_4K, RenderQualityPreset.FHD_1080, RenderQualityPreset.HD_720)
            RenderQualityPreset.FHD_1080 -> listOf(RenderQualityPreset.FHD_1080, RenderQualityPreset.HD_720)
            RenderQualityPreset.HD_720 -> listOf(RenderQualityPreset.HD_720)
        }
        val infos = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        }.getOrNull() ?: return RenderQualityPreset.HD_720 to null

        val avcEncoders = infos.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
        }
        val isHardwareAccelerated: (MediaCodecInfo) -> Boolean = { info ->
            val nameLower = info.name.lowercase()
            val isSwName = nameLower.startsWith("omx.google.") ||
                nameLower.startsWith("c2.android.") ||
                nameLower.contains(".sw.") ||
                nameLower.contains("ffmpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isHardwareAccelerated && !info.isSoftwareOnly && !isSwName
            } else {
                !isSwName
            }
        }
        val prioritizedEncoders = avcEncoders.sortedByDescending { if (isHardwareAccelerated(it)) 1 else 0 }
        for (preset in candidates) {
            val targetW = if (isPortrait) preset.height else preset.width
            val targetH = if (isPortrait) preset.width else preset.height
            val match = prioritizedEncoders.firstOrNull { info ->
                runCatching {
                    val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    val videoCaps = caps.videoCapabilities ?: return@runCatching false
                    val hasSurface = caps.colorFormats.any { it == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface }
                    hasSurface && videoCaps.isSizeSupported(targetW, targetH)
                }.getOrDefault(false)
            }
            if (match != null) return preset to match.name
        }
        return RenderQualityPreset.HD_720 to null
    }

    /**
     * Memory-safe disk-backed PCM audio mixer + AAC-LC encoder (48kHz Stereo @ 128 kbps):
     *  1. Decodes optional uploaded voiceover (.m4a/.mp3/.wav) to 48000Hz stereo 16-bit PCM starting at `introOffsetMs`
     *  2. Overlays every triggered Comedy SFX (.wav/PCM, resampled 22050Hz -> 48000Hz stereo) at `introOffsetMs + seg.startMs`
     *  3. Overlays optional Intro Theme Music starting at 00:00 with a smooth 1.2s linear fade-out as Scene 1 starts
     *  4. Encodes the full mixed PCM stream into 48kHz Stereo AAC-LC `.m4a` ready for MP4 muxing!
     */
    private suspend fun buildMixedAacAudioFile(
        outM4aFile: File,
        durationMs: Long,
        introConfig: IntroConfig,
        syncOffsetMs: Long,
        voiceoverFilePath: String?,
        segments: List<TimelineSegment>,
        audioEngine: AudioAndLipSyncEngine,
        sfxEnabled: Boolean,
        aacBitrate: Int = DEFAULT_AAC_BITRATE,
        outroStartMs: Long = Long.MAX_VALUE,
        outroDurationMs: Long = 0L,
        outroMusicPath: String? = null,
        clipStartMs: Long = 0L
    ): Boolean {
        val hasVoice = !voiceoverFilePath.isNullOrBlank() && File(voiceoverFilePath).exists()
        val introOffsetMs = introConfig.totalIntroOffsetMs
        val hasIntroMusic = introConfig.hasIntroMusic && introConfig.introMusicLocalPath?.let { File(it).exists() } == true && introOffsetMs > 0L
        val hasOutroMusic = outroDurationMs > 0L && !outroMusicPath.isNullOrBlank() && File(outroMusicPath).exists()
        val voiceoverStartOffsetMs = if (clipStartMs > 0L) (clipStartMs - syncOffsetMs).coerceAtLeast(0L) else 0L
        val sfxEvents = if (sfxEnabled) {
            var lastAutoSfxMs = -18_000L
            segments.mapNotNull { seg ->
                val sfxId = seg.line.sfxId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val shiftedMs = (seg.startMs - syncOffsetMs).coerceAtLeast(0L)
                if (seg.line.explicitSfx || (shiftedMs - lastAutoSfxMs) >= 18_000L) {
                    lastAutoSfxMs = shiftedMs
                    if (clipStartMs > 0L) {
                        val relMs = shiftedMs - voiceoverStartOffsetMs
                        if (relMs in 0L until durationMs) (introOffsetMs + relMs) to sfxId else null
                    } else {
                        (introOffsetMs + shiftedMs) to sfxId
                    }
                } else {
                    null
                }
            }
        } else emptyList()

        if (!hasVoice && !hasIntroMusic && !hasOutroMusic && sfxEvents.isEmpty()) return false

        val totalFrames = ((durationMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE).toLong().coerceAtLeast(2048L)
        val introOffsetFrames = ((introOffsetMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE).toLong().coerceAtMost(totalFrames)
        val pcmFile = File(outM4aFile.parentFile, "mix_pcm_${System.currentTimeMillis()}.pcm")

        return try {
            // 1. Pre-allocate silence 48kHz Stereo PCM file on disk & decode voiceover starting at introOffsetFrames
            RandomAccessFile(pcmFile, "rw").use { raf ->
                raf.setLength(totalFrames * BYTES_PER_STEREO_FRAME)
                if (hasVoice) {
                    decodeAudioToPcm48kStereoFile(
                        srcPath = voiceoverFilePath!!,
                        destRaf = raf,
                        destStartFrame = introOffsetFrames,
                        maxDestFrames = (totalFrames - introOffsetFrames).coerceAtLeast(0L),
                        srcStartOffsetMs = voiceoverStartOffsetMs
                    )
                }

                // 2. Mix every triggered Comedy SFX PCM (resampled 22050Hz mono -> 48000Hz stereo) at exact frame offset!
                if (sfxEvents.isNotEmpty()) {
                    val sfxGain = if (hasVoice) 0.55f else 0.90f
                    val sfxRateRatio = 22050.0 / MIX_SAMPLE_RATE.toDouble()
                    val chunkFrames = 4096
                    val chunkBytesBuf = ByteArray(chunkFrames * BYTES_PER_STEREO_FRAME)

                    for ((startMs, sfxId) in sfxEvents) {
                        currentCoroutineContext().ensureActive()
                        val sfxPcm = audioEngine.loadSfxPcm22k(sfxId)
                        if (sfxPcm.isEmpty()) continue
                        val startFrame = ((startMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE).toLong()
                        if (startFrame >= totalFrames) continue
                        val upsampledFrames = (sfxPcm.size / sfxRateRatio).toLong()
                        val writeFramesTotal = minOf(upsampledFrames, totalFrames - startFrame)
                        if (writeFramesTotal <= 0L) continue

                        var written = 0L
                        while (written < writeFramesTotal) {
                            val count = minOf(chunkFrames.toLong(), writeFramesTotal - written).toInt()
                            val byteCount = count * BYTES_PER_STEREO_FRAME
                            val byteOffset = (startFrame + written) * BYTES_PER_STEREO_FRAME
                            raf.seek(byteOffset)
                            raf.readFully(chunkBytesBuf, 0, byteCount)

                            val bb = ByteBuffer.wrap(chunkBytesBuf, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until count) {
                                val srcIdx = ((written + i) * sfxRateRatio).toInt().coerceIn(0, sfxPcm.lastIndex)
                                val added = (sfxPcm[srcIdx] * sfxGain).toInt()
                                val lIdx = i * 4
                                val rIdx = lIdx + 2
                                val mixedL = (bb.getShort(lIdx).toInt() + added).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                val mixedR = (bb.getShort(rIdx).toInt() + added).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                bb.putShort(lIdx, mixedL)
                                bb.putShort(rIdx, mixedR)
                            }
                            raf.seek(byteOffset)
                            raf.write(chunkBytesBuf, 0, byteCount)
                            written += count
                        }
                    }
                }

                // 3. Overlay Intro Theme Music strictly within [00:00, introOffsetMs) with 1.2s linear fade-out!
                if (hasIntroMusic) {
                    val maxMusicFrames = ((introConfig.musicEndMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE)
                        .toLong()
                        .coerceAtMost(totalFrames)
                    mixIntroMusicWithLinearFade(
                        srcPath = introConfig.introMusicLocalPath!!,
                        destRaf = raf,
                        maxMusicFrames = maxMusicFrames,
                        introConfig = introConfig
                    )
                }

                // 3b. Overlay 5.0s Outro Starting Music cleanly at outroStartMs (already pre-faded in/out WAV)
                if (hasOutroMusic && outroStartMs < durationMs) {
                    mixOutroMusicAtOffset(
                        srcPath = outroMusicPath!!,
                        destRaf = raf,
                        outroStartMs = outroStartMs,
                        totalFrames = totalFrames
                    )
                }
            }

            // 4. Stream-encode mixed 48kHz stereo PCM file -> AAC-LC 128kbps .m4a
            encodePcm48kStereoFileToAac(pcmFile, outM4aFile, totalFrames, maxOf(aacBitrate, DEFAULT_AAC_BITRATE))
        } catch (e: Exception) {
            Log.w(EXPORT_TAG, "Mixed AAC audio generation failed; will fall back if raw voiceover exists", e)
            false
        } finally {
            runCatching { pcmFile.delete() }
        }
    }

    /**
     * Decodes Intro Theme Music to 48000Hz stereo PCM and additively mixes it into destRaf starting at 00:00,
     * applying a smooth 1.2s linear fade-out that ends strictly at introOffsetMs (zero bleed into Scene 1).
     */
    private fun mixIntroMusicWithLinearFade(
        srcPath: String,
        destRaf: RandomAccessFile,
        maxMusicFrames: Long,
        introConfig: IntroConfig
    ) {
        if (maxMusicFrames <= 0L) return
        val tempMusicPcm = File.createTempFile("intro_pcm_", ".pcm")
        try {
            var decodedFrames = 0L
            RandomAccessFile(tempMusicPcm, "rw").use { musicRaf ->
                musicRaf.setLength(maxMusicFrames * BYTES_PER_STEREO_FRAME)
                decodedFrames = decodeAudioToPcm48kStereoFile(
                    srcPath = srcPath,
                    destRaf = musicRaf,
                    destStartFrame = 0L,
                    maxDestFrames = maxMusicFrames
                )
            }
            val mixFrames = minOf(decodedFrames, maxMusicFrames)
            if (mixFrames <= 0L) return

            val baseMusicGain = 0.88f
            val chunkFrames = 4096
            val musicBytes = ByteArray(chunkFrames * BYTES_PER_STEREO_FRAME)
            val destBytes = ByteArray(chunkFrames * BYTES_PER_STEREO_FRAME)
            var cursorFrame = 0L

            RandomAccessFile(tempMusicPcm, "r").use { musicRaf ->
                while (cursorFrame < mixFrames) {
                    val count = minOf(chunkFrames.toLong(), mixFrames - cursorFrame).toInt()
                    val byteCount = count * BYTES_PER_STEREO_FRAME
                    val byteOffset = cursorFrame * BYTES_PER_STEREO_FRAME

                    musicRaf.seek(byteOffset)
                    musicRaf.readFully(musicBytes, 0, byteCount)
                    destRaf.seek(byteOffset)
                    destRaf.readFully(destBytes, 0, byteCount)

                    val mBb = ByteBuffer.wrap(musicBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)
                    val dBb = ByteBuffer.wrap(destBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)

                    for (i in 0 until count) {
                        val frameMs = ((cursorFrame + i) * 1000L) / MIX_SAMPLE_RATE
                        val envelopeGain = introConfig.introMusicGainAtMs(frameMs) * baseMusicGain
                        val lOff = i * 4
                        val rOff = lOff + 2
                        val musicL = (mBb.getShort(lOff).toInt() * envelopeGain).toInt()
                        val musicR = (mBb.getShort(rOff).toInt() * envelopeGain).toInt()
                        val mixedL = (dBb.getShort(lOff).toInt() + musicL).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        val mixedR = (dBb.getShort(rOff).toInt() + musicR).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        dBb.putShort(lOff, mixedL)
                        dBb.putShort(rOff, mixedR)
                    }

                    destRaf.seek(byteOffset)
                    destRaf.write(destBytes, 0, byteCount)
                    cursorFrame += count
                }
            }
        } catch (e: Exception) {
            Log.w(EXPORT_TAG, "Intro music PCM mix skipped due to decode error", e)
        } finally {
            runCatching { tempMusicPcm.delete() }
        }
    }

    /**
     * Mixes the prepared 5.0s Outro Music WAV/audio into destRaf starting at outroStartMs.
     * Pre-sliced WAV from AudioAndLipSyncEngine.prepareOutroMusicClipWav already contains smooth 0.4s fade-in and 0.8s fade-out.
     */
    private fun mixOutroMusicAtOffset(
        srcPath: String,
        destRaf: RandomAccessFile,
        outroStartMs: Long,
        totalFrames: Long
    ) {
        val startFrame = ((outroStartMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE)
            .toLong()
            .coerceIn(0L, totalFrames)
        val availableFrames = (totalFrames - startFrame).coerceAtLeast(0L)
        val maxOutroFrames = minOf(availableFrames, 5L * MIX_SAMPLE_RATE)
        if (maxOutroFrames <= 0L) return

        val tempOutroPcm = File.createTempFile("outro_pcm_", ".pcm")
        try {
            var decodedFrames = 0L
            RandomAccessFile(tempOutroPcm, "rw").use { outroRaf ->
                outroRaf.setLength(maxOutroFrames * BYTES_PER_STEREO_FRAME)
                decodedFrames = decodeAudioToPcm48kStereoFile(
                    srcPath = srcPath,
                    destRaf = outroRaf,
                    destStartFrame = 0L,
                    maxDestFrames = maxOutroFrames
                )
            }
            val mixFrames = minOf(decodedFrames, maxOutroFrames)
            if (mixFrames <= 0L) return

            val baseGain = 0.88f
            val chunkFrames = 4096
            val musicBytes = ByteArray(chunkFrames * BYTES_PER_STEREO_FRAME)
            val destBytes = ByteArray(chunkFrames * BYTES_PER_STEREO_FRAME)
            var cursorFrame = 0L

            RandomAccessFile(tempOutroPcm, "r").use { outroRaf ->
                while (cursorFrame < mixFrames) {
                    val count = minOf(chunkFrames.toLong(), mixFrames - cursorFrame).toInt()
                    val byteCount = count * BYTES_PER_STEREO_FRAME
                    val musicByteOffset = cursorFrame * BYTES_PER_STEREO_FRAME
                    val destByteOffset = (startFrame + cursorFrame) * BYTES_PER_STEREO_FRAME

                    outroRaf.seek(musicByteOffset)
                    outroRaf.readFully(musicBytes, 0, byteCount)
                    destRaf.seek(destByteOffset)
                    destRaf.readFully(destBytes, 0, byteCount)

                    val mBb = ByteBuffer.wrap(musicBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)
                    val dBb = ByteBuffer.wrap(destBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)

                    for (i in 0 until count) {
                        val lOff = i * 4
                        val rOff = lOff + 2
                        val musicL = (mBb.getShort(lOff).toInt() * baseGain).toInt()
                        val musicR = (mBb.getShort(rOff).toInt() * baseGain).toInt()
                        val mixedL = (dBb.getShort(lOff).toInt() + musicL).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        val mixedR = (dBb.getShort(rOff).toInt() + musicR).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        dBb.putShort(lOff, mixedL)
                        dBb.putShort(rOff, mixedR)
                    }

                    destRaf.seek(destByteOffset)
                    destRaf.write(destBytes, 0, byteCount)
                    cursorFrame += count
                }
            }
        } catch (e: Exception) {
            Log.w(EXPORT_TAG, "Outro music PCM mix skipped due to decode error", e)
        } finally {
            runCatching { tempOutroPcm.delete() }
        }
    }

    internal fun decodeAudioToPcm48kStereoFile(
        srcPath: String,
        destRaf: RandomAccessFile,
        destStartFrame: Long = 0L,
        maxDestFrames: Long,
        srcStartOffsetMs: Long = 0L
    ): Long {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(srcPath)
            var trackIdx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    trackIdx = i
                    fmt = f
                    break
                }
            }
            if (trackIdx < 0 || fmt == null) return 0L

            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            val srcChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            extractor.selectTrack(trackIdx)

            val startUs = srcStartOffsetMs.coerceAtLeast(0L) * 1000L
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(fmt, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var writtenDestFrames = 0L
            val ratio = srcRate.toDouble() / MIX_SAMPLE_RATE.toDouble()
            destRaf.seek(destStartFrame * BYTES_PER_STEREO_FRAME)
            var reusableOutBytes = ByteArray(32 * 1024)

            while (!outputDone && writtenDestFrames < maxDestFrames) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(info, 8_000L)
                if (outIdx >= 0) {
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalSrcFrames = shortBuf.remaining() / srcChannels
                        val bufDurationUs = (totalSrcFrames * 1_000_000L) / srcRate
                        val skipSrcFrames = if (startUs > 0L && info.presentationTimeUs < startUs) {
                            if (info.presentationTimeUs + bufDurationUs <= startUs) {
                                totalSrcFrames
                            } else {
                                (((startUs - info.presentationTimeUs) * srcRate) / 1_000_000L)
                                    .toInt()
                                    .coerceIn(0, totalSrcFrames)
                            }
                        } else {
                            0
                        }
                        val usableSrcFrames = (totalSrcFrames - skipSrcFrames).coerceAtLeast(0)
                        val outFrames = ((usableSrcFrames / ratio).toInt())
                            .coerceAtMost((maxDestFrames - writtenDestFrames).toInt())
                            .coerceAtLeast(0)

                        if (outFrames > 0 && usableSrcFrames > 0) {
                            val neededBytes = outFrames * BYTES_PER_STEREO_FRAME
                            if (reusableOutBytes.size < neededBytes) {
                                reusableOutBytes = ByteArray(neededBytes)
                            }
                            val outBb = ByteBuffer.wrap(reusableOutBytes, 0, neededBytes).order(ByteOrder.LITTLE_ENDIAN)
                            for (k in 0 until outFrames) {
                                val srcFrame = (skipSrcFrames + (k * ratio).toInt()).coerceIn(0, totalSrcFrames - 1)
                                val left: Short
                                val right: Short
                                if (srcChannels >= 2) {
                                    left = shortBuf.get(srcFrame * srcChannels)
                                    right = shortBuf.get(srcFrame * srcChannels + 1)
                                } else {
                                    val mono = shortBuf.get(srcFrame)
                                    left = mono
                                    right = mono
                                }
                                val off = k * 4
                                outBb.putShort(off, left)
                                outBb.putShort(off + 2, right)
                            }
                            destRaf.write(reusableOutBytes, 0, neededBytes)
                            writtenDestFrames += outFrames
                        }
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    break
                }
            }
            return writtenDestFrames
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodePcm48kStereoFileToAac(
        pcmFile: File,
        outM4aFile: File,
        totalFrames: Long,
        aacBitrate: Int = DEFAULT_AAC_BITRATE
    ): Boolean {
        val audioFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, MIX_SAMPLE_RATE, MIX_CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, aacBitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outM4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIdx = -1
        var muxerStarted = false

        return try {
            encoder.configure(audioFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val info = MediaCodec.BufferInfo()
            val chunkBytes = ByteArray(4096) // 1024 stereo frames @ 48kHz
            var framesFed = 0L
            var inputDone = false
            var outputDone = false

            pcmFile.inputStream().use { fis ->
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(8_000L)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                inBuf.clear()
                                val maxRead = minOf(chunkBytes.size, inBuf.capacity())
                                // Align read size cleanly to 4-byte stereo frame boundary
                                val alignedMax = maxRead - (maxRead % BYTES_PER_STEREO_FRAME)
                                val read = fis.read(chunkBytes, 0, alignedMax)
                                if (read <= 0 || framesFed >= totalFrames) {
                                    val eosPts = (framesFed * 1_000_000L) / MIX_SAMPLE_RATE
                                    encoder.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    inBuf.put(chunkBytes, 0, read)
                                    val ptsUs = (framesFed * 1_000_000L) / MIX_SAMPLE_RATE
                                    encoder.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                                    framesFed += (read / BYTES_PER_STEREO_FRAME)
                                }
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(info, 8_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIdx = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                muxer.writeSampleData(trackIdx, outBuf, info)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            muxerStarted
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    /**
     * Relocates the `moov` atom before `mdat` (MP4 FastStart) and patches `stco`/`co64` chunk offsets
     * so YouTube begins ingesting and transcoding to 1080p HD immediately without hanging.
     */
    private fun relocateMoovToFrontFastStart(srcFile: File, destFile: File): Boolean {
        return runCatching {
            val fileLen = srcFile.length()
            if (fileLen < 32L) return@runCatching false

            data class TopBox(val type: String, val offset: Long, val size: Long, val headerSize: Int)
            val boxes = mutableListOf<TopBox>()

            RandomAccessFile(srcFile, "r").use { raf ->
                var pos = 0L
                val hdr = ByteArray(16)
                while (pos + 8L <= fileLen) {
                    raf.seek(pos)
                    raf.readFully(hdr, 0, 8)
                    val rawSize = ByteBuffer.wrap(hdr, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val type = String(hdr, 4, 4, Charsets.US_ASCII)
                    val boxSize: Long
                    val hdrSize: Int
                    when (rawSize) {
                        0L -> {
                            boxSize = fileLen - pos
                            hdrSize = 8
                        }
                        1L -> {
                            if (pos + 16L > fileLen) return@runCatching false
                            raf.readFully(hdr, 8, 8)
                            boxSize = ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long
                            hdrSize = 16
                        }
                        else -> {
                            boxSize = rawSize
                            hdrSize = 8
                        }
                    }
                    if (boxSize < hdrSize || pos + boxSize > fileLen) return@runCatching false
                    boxes.add(TopBox(type, pos, boxSize, hdrSize))
                    pos += boxSize
                }

                val ftypBox = boxes.firstOrNull { it.type == "ftyp" } ?: return@runCatching false
                val moovBox = boxes.firstOrNull { it.type == "moov" } ?: return@runCatching false
                val mdatBoxes = boxes.filter { it.type == "mdat" }
                if (mdatBoxes.size != 1) return@runCatching false
                val mdatBox = mdatBoxes.first()

                // Already fast-started (`moov` precedes `mdat`)
                if (moovBox.offset < mdatBox.offset) {
                    return@runCatching false
                }
                if (moovBox.size > 32L * 1024L * 1024L) {
                    return@runCatching false
                }

                val ftypBytes = ByteArray(ftypBox.size.toInt())
                raf.seek(ftypBox.offset)
                raf.readFully(ftypBytes)

                val moovBytes = ByteArray(moovBox.size.toInt())
                raf.seek(moovBox.offset)
                raf.readFully(moovBytes)

                val newMdatOffset = ftypBox.size + moovBox.size
                val delta = newMdatOffset - mdatBox.offset
                patchMoovChunkOffsets(moovBytes, delta)

                FileOutputStream(destFile).use { fos ->
                    fos.write(ftypBytes)
                    fos.write(moovBytes)
                    val copyBuf = ByteArray(64 * 1024)
                    var remaining = mdatBox.size
                    raf.seek(mdatBox.offset)
                    while (remaining > 0L) {
                        val toRead = minOf(copyBuf.size.toLong(), remaining).toInt()
                        val read = raf.read(copyBuf, 0, toRead)
                        if (read <= 0) break
                        fos.write(copyBuf, 0, read)
                        remaining -= read
                    }
                }
                true
            }
        }.getOrDefault(false)
    }

    private fun patchMoovChunkOffsets(moovBytes: ByteArray, delta: Long) {
        val bb = ByteBuffer.wrap(moovBytes).order(ByteOrder.BIG_ENDIAN)
        fun walk(start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                val rawSize = bb.getInt(pos).toLong() and 0xFFFFFFFFL
                val type = String(moovBytes, pos + 4, 4, Charsets.US_ASCII)
                val headerSize = if (rawSize == 1L && pos + 16 <= end) 16 else 8
                val boxSizeLong = if (rawSize == 1L && pos + 16 <= end) bb.getLong(pos + 8) else rawSize
                if (boxSizeLong < headerSize || pos + boxSizeLong > end) break
                val boxEnd = pos + boxSizeLong.toInt()
                when (type) {
                    "moov", "trak", "mdia", "minf", "stbl", "udta", "edts" -> {
                        walk(pos + headerSize, boxEnd)
                    }
                    "stco" -> {
                        if (pos + headerSize + 8 <= boxEnd) {
                            val entryCount = bb.getInt(pos + headerSize + 4)
                            var entryPos = pos + headerSize + 8
                            for (i in 0 until entryCount) {
                                if (entryPos + 4 > boxEnd) break
                                val oldOff = bb.getInt(entryPos).toLong() and 0xFFFFFFFFL
                                bb.putInt(entryPos, (oldOff + delta).toInt())
                                entryPos += 4
                            }
                        }
                    }
                    "co64" -> {
                        if (pos + headerSize + 8 <= boxEnd) {
                            val entryCount = bb.getInt(pos + headerSize + 4)
                            var entryPos = pos + headerSize + 8
                            for (i in 0 until entryCount) {
                                if (entryPos + 8 > boxEnd) break
                                val oldOff = bb.getLong(entryPos)
                                bb.putLong(entryPos, oldOff + delta)
                                entryPos += 8
                            }
                        }
                    }
                }
                pos = boxEnd
            }
        }
        walk(0, moovBytes.size)
    }

    private fun formatSec(sec: Long): String {
        val m = sec / 60L
        val s = sec % 60L
        return String.format("%02d:%02d", m, s)
    }

    suspend fun saveVideoFileToDownloads(context: Context, videoFile: File): String? = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() == 0L) return@withContext null
        val mime = if (videoFile.name.endsWith(".webm", ignoreCase = true)) "video/webm" else "video/mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val savedToDownloads = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, videoFile.name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DeshiKathaStudio")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { out ->
                    videoFile.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Downloads/DeshiKathaStudio/${videoFile.name}"
            }.getOrNull()
            if (savedToDownloads != null) return@withContext savedToDownloads
        }
        saveVideoToGalleryMediaStore(context, videoFile)?.let { "Movies/GramToonStudio/$it" }
    }

    private fun saveVideoToGalleryMediaStore(context: Context, videoFile: File): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, videoFile.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/GramToonStudio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                videoFile.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            videoFile.name
        }.getOrNull()
    }

    /**
     * Saves the 1280x720 YouTube thumbnail as a crisp JPEG strictly under [maxBytes] (1.8 MB default)
     * so it obeys YouTube's <2 MB thumbnail limit cleanly across Make.com/Cloudinary and Direct OAuth.
     */
    suspend fun saveThumbnailJpeg(
        context: Context,
        bitmap: Bitmap,
        episodeTitle: String,
        maxBytes: Int = 1_800_000,
        saveToGallery: Boolean = true
    ): File = withContext(Dispatchers.IO) {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = episodeTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "deshi_katha_thumb" }
        val file = File(exportsDir, "thumb_${safeTitle}_${System.currentTimeMillis()}.jpg")

        var bestBytes = ByteArray(0)
        for (q in intArrayOf(92, 86, 80, 74, 66, 58, 50, 42)) {
            val baos = java.io.ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, q, baos)
            bestBytes = baos.toByteArray()
            if (bestBytes.size <= maxBytes) break
        }
        FileOutputStream(file).use { out ->
            out.write(bestBytes)
        }

        if (saveToGallery && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GramToonStudio")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bestBytes)
                    }
                }
            }
        }
        file
    }

    suspend fun saveThumbnailPng(context: Context, bitmap: Bitmap, episodeTitle: String): File = withContext(Dispatchers.IO) {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = episodeTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "deshi_katha_thumb" }
        val file = File(exportsDir, "thumb_${safeTitle}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GramToonStudio")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
            }
        }
        file
    }

    suspend fun saveShortThumbnailJpeg(
        context: Context,
        bitmap: Bitmap,
        shortIndex: Int,
        clipHook: String,
        saveToGallery: Boolean = true
    ): File = withContext(Dispatchers.IO) {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = clipHook.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(20).ifBlank { "short" }
        val file = File(exportsDir, "deshi_katha_short_${shortIndex}_${safeTitle}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
        }
        if (saveToGallery && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DeshiKathaShorts")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
                    }
                }
            }
        }
        file
    }
}
