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
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.CustomStageAsset
import com.example.model.IntroConfig
import com.example.model.RenderQualityPreset
import com.example.model.TimelineSegment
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
    val elapsedSec: Float = 0f
)

object VideoExporter {

    private const val FPS = 30
    private const val MIX_SAMPLE_RATE = 22050
    private const val MIX_CHANNELS = 1
    private const val AAC_BITRATE = 128_000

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
        qualityPreset: RenderQualityPreset = RenderQualityPreset.HD_720,
        onProgress: (Float, String) -> Unit
    ): ExportedMediaResult = withContext(Dispatchers.IO) {
        val renderStartWallMs = System.currentTimeMillis()
        val (effectiveQuality, preferredCodecName) = resolveSupportedRenderPresetAndCodec(qualityPreset)
        val outWidth = effectiveQuality.width
        val outHeight = effectiveQuality.height
        val outBitrate = effectiveQuality.bitrate

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = episode.title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "episode" }
        val outFile = File(exportsDir, "${safeTitle}_${effectiveQuality.fileSuffix}.mp4")
        val tempMixedAacFile = File(exportsDir, "mixed_audio_${System.currentTimeMillis()}.m4a")

        val segments = buildTimelineSegments(episode)
        val timelineEndMs = segments.lastOrNull()?.endMs ?: 4000L
        val episodeExportMs = maxOf(timelineEndMs, voiceoverDurationMs ?: 0L).coerceAtLeast(2000L)
        val introOffsetMs = introConfig.totalIntroOffsetMs
        // FULL intro + episode / audio duration export — no artificial 45s cap!
        val exportMs = introOffsetMs + episodeExportMs
        val totalFrames = ceil((exportMs / 1000.0) * FPS).toInt().coerceAtLeast(30)

        // Step 1: Build Mixed Audio Track (Intro Theme Music w/ 1.5s auto-fade + Voiceover + Comedy SFX WAVs) into AAC .m4a
        onProgress(0.02f, "Rendering ${effectiveQuality.shortBadge}: 2% • Mixing Voice & SFX...")
        val mixedAudioReady = buildMixedAacAudioFile(
            outM4aFile = tempMixedAacFile,
            durationMs = exportMs,
            introConfig = introConfig,
            syncOffsetMs = syncOffsetMs,
            voiceoverFilePath = audioFilePath,
            segments = segments,
            audioEngine = audioEngine,
            sfxEnabled = sfxEnabled
        )

        // Choose best audio source for muxing (mixed intro+voice+SFX AAC -> else raw voiceover AAC fallback if no intro offset)
        var audioExtractor: MediaExtractor? = null
        var audioSourceFormat: MediaFormat? = null
        val candidateAudioPaths = buildList {
            if (mixedAudioReady && tempMixedAacFile.exists() && tempMixedAacFile.length() > 0L) {
                add(tempMixedAacFile.absolutePath)
            }
            if (introOffsetMs == 0L && !audioFilePath.isNullOrBlank()) {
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

        val exportCameraFx = CameraFxEngine().apply { loadPresets(context) }
        var lastExportSegmentKey: String? = null

        var codec = if (preferredCodecName != null) {
            runCatching { MediaCodec.createByCodecName(preferredCodecName) }
                .getOrElse { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }
        } else {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        }
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false
        var muxedAudio = false

        try {
            var configured = false
            val fallbackPresets = listOf(effectiveQuality, RenderQualityPreset.FHD_1080, RenderQualityPreset.HD_720).distinct()
            for (candidatePreset in fallbackPresets) {
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, candidatePreset.width, candidatePreset.height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, candidatePreset.bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                }
                val ok = runCatching {
                    codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    true
                }.getOrDefault(false)
                if (ok) {
                    actualWidth = candidatePreset.width
                    actualHeight = candidatePreset.height
                    actualQuality = candidatePreset
                    configured = true
                    break
                } else {
                    runCatching { codec.release() }
                    codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                }
            }
            if (!configured) {
                throw IllegalStateException("No H.264 encoder configuration available on this device.")
            }
            val inputSurface = codec.createInputSurface()
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()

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
                                muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            // Use explicit segment index pointer for O(1) lookup across 18,000+ frames (10-min @ 30fps)
            var segCursor = 0
            var useHardwareCanvas = true
            for (frameIdx in 0 until totalFrames) {
                if (frameIdx % 15 == 0) {
                    currentCoroutineContext().ensureActive()
                }

                val frameMs = (frameIdx.toLong() * 1000L) / FPS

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
                        frameMs < introConfig.disclaimerDurationMs -> {
                            StageCompositor.renderOpeningDisclaimerFrame(
                                canvas = canvas,
                                targetWidth = actualWidth.toFloat(),
                                targetHeight = actualHeight.toFloat(),
                                introConfig = introConfig,
                                elapsedSec = frameMs / 1000f
                            )
                        }
                        frameMs < introOffsetMs -> {
                            StageCompositor.renderEpisodeTitleCardFrame(
                                canvas = canvas,
                                targetWidth = actualWidth.toFloat(),
                                targetHeight = actualHeight.toFloat(),
                                episode = episode,
                                introConfig = introConfig,
                                elapsedSec = (frameMs - introConfig.disclaimerDurationMs) / 1000f
                            )
                        }
                        else -> {
                            val episodeFrameMs = (frameMs - introOffsetMs).coerceAtLeast(0L)
                            val syncedEpisodeFrameMs = (episodeFrameMs + syncOffsetMs).coerceAtLeast(0L)
                            val syncedTimeSec = syncedEpisodeFrameMs / 1000f

                            while (segCursor < segments.lastIndex && syncedEpisodeFrameMs >= segments[segCursor].endMs) {
                                segCursor++
                            }
                            while (segCursor > 0 && syncedEpisodeFrameMs < segments[segCursor].startMs) {
                                segCursor--
                            }
                            val activeSeg = segments.getOrNull(segCursor)
                            val scene = activeSeg?.scene ?: episode.scenes.first()
                            val line = activeSeg?.line

                            // Trigger CameraFX strictly when entering a new line/scene timestamp window!
                            if (activeSeg != null && activeSeg.line.id != lastExportSegmentKey) {
                                lastExportSegmentKey = activeSeg.line.id
                                exportCameraFx.trigger(
                                    cue = activeSeg.line.cameraCue,
                                    timeSec = syncedTimeSec,
                                    explicitBwAllowed = activeSeg.line.explicitBwFreeze
                                )
                            }

                            val insideCueWindow = activeSeg != null &&
                                syncedEpisodeFrameMs >= activeSeg.startMs &&
                                syncedEpisodeFrameMs < activeSeg.endMs
                            val isSpeaking = activeSeg != null && insideCueWindow && syncedEpisodeFrameMs >= activeSeg.speechStartMs
                            val lineProgress = if (activeSeg != null && isSpeaking) {
                                ((syncedEpisodeFrameMs - activeSeg.speechStartMs).toFloat() / activeSeg.line.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                            } else 0f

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
                                introConfig = introConfig,
                                customAssets = customAssets
                            )
                        }
                    }
                    // Smooth 0.45s cinematic Dip-to-Black transition across Disclaimer -> Title Card -> Scene 1 & Scene cuts
                    val dipAlpha = StageCompositor.computeSceneTransitionDipAlpha(
                        playheadMs = frameMs,
                        introConfig = introConfig,
                        segments = segments,
                        syncOffsetMs = syncOffsetMs
                    )
                    StageCompositor.drawCinematicTransitionDipOverlay(
                        canvas = canvas,
                        targetWidth = actualWidth.toFloat(),
                        targetHeight = actualHeight.toFloat(),
                        alpha01 = dipAlpha
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)

                if (frameIdx % 10 == 0 || frameIdx == totalFrames - 1) {
                    val pct = 0.08f + ((frameIdx + 1).toFloat() / totalFrames) * 0.86f
                    val pctDisplay = (pct * 100f).toInt().coerceIn(8, 94)
                    val elapsedWallSec = ((System.currentTimeMillis() - renderStartWallMs) / 1000L).coerceAtLeast(0L)
                    onProgress(
                        pct.coerceIn(0.08f, 0.94f),
                        "Rendering ${actualQuality.shortBadge}: $pctDisplay% (${formatSec(elapsedWallSec)} elapsed)"
                    )
                }
            }

            drainEncoder(endOfStream = true)
            inputSurface.release()

            // Step 3: Mux full-duration mixed Voice + Comedy SFX AAC audio track until exact audio end!
            if (muxerStarted && audioTrackIndex >= 0 && audioExtractor != null) {
                onProgress(0.96f, "Rendering ${actualQuality.shortBadge}: 96% • Muxing Voice & SFX...")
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

        val totalElapsedSec = ((System.currentTimeMillis() - renderStartWallMs) / 1000f).coerceAtLeast(0.1f)
        onProgress(0.99f, "Saving ${actualQuality.shortBadge} MP4 to Gallery...")
        val galleryName = saveVideoToGalleryMediaStore(context, outFile)
        ExportedMediaResult(
            file = outFile,
            gallerySavedName = galleryName,
            durationSec = exportMs / 1000f,
            totalFrames = totalFrames,
            hasMixedAudio = muxedAudio,
            width = actualWidth,
            height = actualHeight,
            qualityLabel = actualQuality.label,
            elapsedSec = totalElapsedSec
        )
    }

    /**
     * Checks device H.264 AVC hardware/software encoder capabilities and returns the highest
     * supported preset + matching encoder name up to [requested] (4K 3840x2160 -> 1080p -> 720p).
     */
    private fun resolveSupportedRenderPresetAndCodec(requested: RenderQualityPreset): Pair<RenderQualityPreset, String?> {
        val candidates = when (requested) {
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
        for (preset in candidates) {
            val match = avcEncoders.firstOrNull { info ->
                runCatching {
                    val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    val videoCaps = caps.videoCapabilities ?: return@runCatching false
                    val hasSurface = caps.colorFormats.any { it == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface }
                    hasSurface && videoCaps.isSizeSupported(preset.width, preset.height)
                }.getOrDefault(false)
            }
            if (match != null) return preset to match.name
        }
        return RenderQualityPreset.HD_720 to null
    }

    /**
     * Memory-safe disk-backed PCM audio mixer + AAC encoder:
     *  1. Decodes optional uploaded voiceover (.m4a/.mp3/.wav) to 22050Hz mono 16-bit PCM starting at `introOffsetMs`
     *  2. Overlays every triggered Comedy SFX (.wav/PCM) at `introOffsetMs + seg.startMs`
     *  3. Overlays optional Intro Theme Music starting at 00:00 with a smooth 1.5s linear fade-out as Scene 1 starts
     *  4. Encodes the full mixed PCM stream into AAC-LC `.m4a` ready for MP4 muxing!
     */
    private suspend fun buildMixedAacAudioFile(
        outM4aFile: File,
        durationMs: Long,
        introConfig: IntroConfig,
        syncOffsetMs: Long,
        voiceoverFilePath: String?,
        segments: List<TimelineSegment>,
        audioEngine: AudioAndLipSyncEngine,
        sfxEnabled: Boolean
    ): Boolean {
        val hasVoice = !voiceoverFilePath.isNullOrBlank() && File(voiceoverFilePath).exists()
        val introOffsetMs = introConfig.totalIntroOffsetMs
        val hasIntroMusic = introConfig.hasIntroMusic && introOffsetMs > 0L && File(introConfig.introMusicLocalPath!!).exists()
        val sfxEvents = if (sfxEnabled) {
            var lastAutoSfxMs = -18_000L
            segments.mapNotNull { seg ->
                val sfxId = seg.line.sfxId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val shiftedMs = (seg.startMs - syncOffsetMs).coerceAtLeast(0L)
                if (seg.line.explicitSfx || (shiftedMs - lastAutoSfxMs) >= 18_000L) {
                    lastAutoSfxMs = shiftedMs
                    (introOffsetMs + shiftedMs) to sfxId
                } else {
                    null
                }
            }
        } else emptyList()

        if (!hasVoice && !hasIntroMusic && sfxEvents.isEmpty()) return false

        val totalSamples = ((durationMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE).toLong().coerceAtLeast(2048L)
        val introOffsetSamples = ((introOffsetMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE).toLong().coerceAtMost(totalSamples)
        val pcmFile = File(outM4aFile.parentFile, "mix_pcm_${System.currentTimeMillis()}.pcm")

        return try {
            // 1. Pre-allocate silence PCM file on disk & decode voiceover starting at introOffsetSamples
            RandomAccessFile(pcmFile, "rw").use { raf ->
                raf.setLength(totalSamples * 2L)
                if (hasVoice) {
                    decodeAudioToPcm22kFile(
                        srcPath = voiceoverFilePath!!,
                        destRaf = raf,
                        destStartSample = introOffsetSamples,
                        maxDestSamples = (totalSamples - introOffsetSamples).coerceAtLeast(0L)
                    )
                }

                // 2. Mix every triggered Comedy SFX PCM at exact sample offset!
                if (sfxEvents.isNotEmpty()) {
                    val sfxGain = if (hasVoice) 0.55f else 0.90f

                    for ((startMs, sfxId) in sfxEvents) {
                        currentCoroutineContext().ensureActive()
                        val sfxPcm = audioEngine.loadSfxPcm22k(sfxId)
                        if (sfxPcm.isEmpty()) continue
                        val startSample = ((startMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE).toLong()
                        if (startSample >= totalSamples) continue
                        val writeSamples = minOf(sfxPcm.size.toLong(), totalSamples - startSample).toInt()
                        if (writeSamples <= 0) continue

                        val byteOffset = startSample * 2L
                        val chunkBytes = writeSamples * 2
                        val rawBytes = ByteArray(chunkBytes)
                        raf.seek(byteOffset)
                        raf.readFully(rawBytes)

                        val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until writeSamples) {
                            val existing = bb.getShort(i * 2).toInt()
                            val added = (sfxPcm[i] * sfxGain).toInt()
                            val mixed = (existing + added).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                            bb.putShort(i * 2, mixed)
                        }
                        raf.seek(byteOffset)
                        raf.write(rawBytes)
                    }
                }

                // 3. Overlay Intro Theme Music strictly within [00:00, introOffsetMs) with 1.2s linear fade-out!
                if (hasIntroMusic) {
                    val maxMusicSamples = ((introConfig.musicEndMs.toDouble() / 1000.0) * MIX_SAMPLE_RATE)
                        .toLong()
                        .coerceAtMost(totalSamples)
                    mixIntroMusicWithLinearFade(
                        srcPath = introConfig.introMusicLocalPath!!,
                        destRaf = raf,
                        maxMusicSamples = maxMusicSamples,
                        introConfig = introConfig
                    )
                }
            }

            // 4. Stream-encode mixed PCM file -> AAC-LC .m4a
            encodePcm22kFileToAac(pcmFile, outM4aFile, totalSamples)
        } catch (e: Exception) {
            Log.w(EXPORT_TAG, "Mixed AAC audio generation failed; will fall back if raw voiceover exists", e)
            false
        } finally {
            runCatching { pcmFile.delete() }
        }
    }

    /**
     * Decodes Intro Theme Music to 22050Hz mono PCM and additively mixes it into destRaf starting at 00:00,
     * applying a smooth 1.2s linear fade-out that ends strictly at introOffsetMs (zero bleed into Scene 1).
     */
    private fun mixIntroMusicWithLinearFade(
        srcPath: String,
        destRaf: RandomAccessFile,
        maxMusicSamples: Long,
        introConfig: IntroConfig
    ) {
        if (maxMusicSamples <= 0L) return
        val tempMusicPcm = File.createTempFile("intro_pcm_", ".pcm")
        try {
            var decodedSamples = 0L
            RandomAccessFile(tempMusicPcm, "rw").use { musicRaf ->
                musicRaf.setLength(maxMusicSamples * 2L)
                decodedSamples = decodeAudioToPcm22kFile(
                    srcPath = srcPath,
                    destRaf = musicRaf,
                    destStartSample = 0L,
                    maxDestSamples = maxMusicSamples
                )
            }
            val mixSamples = minOf(decodedSamples, maxMusicSamples)
            if (mixSamples <= 0L) return

            val baseMusicGain = 0.88f
            val chunkSamples = 4096
            val musicBytes = ByteArray(chunkSamples * 2)
            val destBytes = ByteArray(chunkSamples * 2)
            var cursorSample = 0L

            RandomAccessFile(tempMusicPcm, "r").use { musicRaf ->
                while (cursorSample < mixSamples) {
                    val count = minOf(chunkSamples.toLong(), mixSamples - cursorSample).toInt()
                    val byteCount = count * 2
                    val byteOffset = cursorSample * 2L

                    musicRaf.seek(byteOffset)
                    musicRaf.readFully(musicBytes, 0, byteCount)
                    destRaf.seek(byteOffset)
                    destRaf.readFully(destBytes, 0, byteCount)

                    val mBb = ByteBuffer.wrap(musicBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)
                    val dBb = ByteBuffer.wrap(destBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)

                    for (i in 0 until count) {
                        val sampleMs = ((cursorSample + i) * 1000L) / MIX_SAMPLE_RATE
                        val envelopeGain = introConfig.introMusicGainAtMs(sampleMs) * baseMusicGain
                        val musicVal = (mBb.getShort(i * 2).toInt() * envelopeGain).toInt()
                        val existing = dBb.getShort(i * 2).toInt()
                        val mixed = (existing + musicVal).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        dBb.putShort(i * 2, mixed)
                    }

                    destRaf.seek(byteOffset)
                    destRaf.write(destBytes, 0, byteCount)
                    cursorSample += count
                }
            }
        } catch (e: Exception) {
            Log.w(EXPORT_TAG, "Intro music PCM mix skipped due to decode error", e)
        } finally {
            runCatching { tempMusicPcm.delete() }
        }
    }

    private fun decodeAudioToPcm22kFile(
        srcPath: String,
        destRaf: RandomAccessFile,
        destStartSample: Long = 0L,
        maxDestSamples: Long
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

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(fmt, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var writtenDestSamples = 0L
            val ratio = srcRate.toDouble() / MIX_SAMPLE_RATE.toDouble()
            destRaf.seek(destStartSample * 2L)

            while (!outputDone && writtenDestSamples < maxDestSamples) {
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
                        val srcFrames = shortBuf.remaining() / srcChannels
                        val outFrames = ((srcFrames / ratio).toInt())
                            .coerceAtMost((maxDestSamples - writtenDestSamples).toInt())
                            .coerceAtLeast(0)

                        if (outFrames > 0) {
                            val outBytes = ByteArray(outFrames * 2)
                            val outBb = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
                            for (k in 0 until outFrames) {
                                val srcFrame = (k * ratio).toInt().coerceIn(0, (srcFrames - 1).coerceAtLeast(0))
                                val sample = if (srcChannels == 2) {
                                    ((shortBuf.get(srcFrame * 2).toInt() + shortBuf.get(srcFrame * 2 + 1).toInt()) / 2).toShort()
                                } else {
                                    shortBuf.get(srcFrame)
                                }
                                outBb.putShort(k * 2, sample)
                            }
                            destRaf.write(outBytes)
                            writtenDestSamples += outFrames
                        }
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    break
                }
            }
            return writtenDestSamples
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodePcm22kFileToAac(
        pcmFile: File,
        outM4aFile: File,
        totalSamples: Long
    ): Boolean {
        val audioFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, MIX_SAMPLE_RATE, MIX_CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outM4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIdx = -1
        var muxerStarted = false

        return try {
            encoder.configure(audioFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val info = MediaCodec.BufferInfo()
            val chunkBytes = ByteArray(4096) // 2048 samples per chunk
            var samplesFed = 0L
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
                                val read = fis.read(chunkBytes, 0, minOf(chunkBytes.size, inBuf.capacity()))
                                if (read <= 0 || samplesFed >= totalSamples) {
                                    val eosPts = (samplesFed * 1_000_000L) / MIX_SAMPLE_RATE
                                    encoder.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    inBuf.put(chunkBytes, 0, read)
                                    val ptsUs = (samplesFed * 1_000_000L) / MIX_SAMPLE_RATE
                                    encoder.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                                    samplesFed += (read / 2)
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

    private fun formatSec(sec: Long): String {
        val m = sec / 60L
        val s = sec % 60L
        return String.format("%02d:%02d", m, s)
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
                videoFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            videoFile.name
        }.getOrNull()
    }

    suspend fun saveThumbnailPng(context: Context, bitmap: Bitmap, episodeTitle: String): File = withContext(Dispatchers.IO) {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = episodeTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(24).ifBlank { "thumb" }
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
}
