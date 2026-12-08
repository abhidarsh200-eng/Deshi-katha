package com.example.engine

import com.example.ai.OpenRouterDirectorService
import com.example.data.AssetRegistry
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.SceneCharacterPlacement
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Dedicated 1-Click "MP4 Voiceover + Directed Script -> Build Video" Alignment Engine.
 *
 * 1. Directed Script Parser (`parseDirectedScript`):
 *    - Scene header blocks:
 *      `[SCENE <num> | bg: <bg_id> | light: <day|evening|night|rain> | prop: <prop_id> | cam: <cam_id>]`
 *      (also supports shorthand `[SCENE <num>: <bg> | <light>]`).
 *      Locks `bg`, `light`, default `prop`, and default `cam` for every dialogue line inside that scene
 *      until the next `[SCENE ...]` header appears.
 *    - Dialogue lines:
 *      `Speaker Name: Dialogue text [sfx: <sfx_id>] [cam: <cam_id>] [prop: <prop_id>]`
 *      Strips all `[sfx: ...]`, `[cam: ...]`, `[prop: ...]` tags cleanly from subtitles while preserving
 *      them as exact triggers (`line.sfxId`, `line.cameraCue`, `line.propId`).
 *    - Distinct cast: Determines Left & Right on-screen characters from the unique speakers in each
 *      `[SCENE]` block, strictly enforcing `leftCharacter.id != rightCharacter.id`.
 *
 * 2. Smart Voice + Directed Script Aligner:
 *    - Detects natural speech pauses (`> 0.45s`) from the decoded MP4/audio PCM waveform.
 *    - Distributes exact `start_sec` and `end_sec` weighted proportionally by cleaned dialogue text length
 *      across `0 .. totalDuration`, snapping boundaries to the nearest detected `> 0.45s` speech pause.
 */
object VoiceScriptAlignerEngine {

    private const val PRIMARY_PAUSE_MIN_MS = 350
    private const val SECONDARY_PAUSE_MIN_MS = 180

    private val INLINE_TAG_REGEX = Regex("\\[\\s*(sfx|cam|camera|prop|asset|animal)\\s*:\\s*([^\\]]+?)\\s*\\]", RegexOption.IGNORE_CASE)
    private val SCENE_HEADER_REGEX = Regex("^\\[\\s*SCENE\\b([^\\]]*)\\]$", RegexOption.IGNORE_CASE)

    data class SpeechSegment(
        val startMs: Long,
        val endMs: Long
    ) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    }

    data class DetectedPause(
        val startMs: Long,
        val endMs: Long,
        val midMs: Long,
        val durationMs: Long,
        val avgRms: Float,
        val isPrimaryPause: Boolean
    )

    data class DirectedDialogueEntry(
        val speakerRaw: String,
        val speakerId: String,
        val cleanText: String,
        val speakingWeight: Double,
        val explicitSfxId: String? = null,
        val sfxSuppressed: Boolean = false,
        val explicitCamCue: CameraCue? = null,
        val explicitPropId: String? = null,
        val propSuppressed: Boolean = false,
        val tagCount: Int = 0
    )

    data class DirectedSceneBlock(
        val sceneNumber: Int,
        val rawHeader: String,
        val backgroundId: String,
        val backgroundLabel: String,
        val lighting: LightingMode,
        val defaultPropId: String?,
        val defaultCamCue: CameraCue?,
        val lines: List<DirectedDialogueEntry>
    )

    data class DirectedScriptPreviewStats(
        val sceneCount: Int,
        val lineCount: Int,
        val inlineTagCount: Int
    )

    data class AlignedBuildResult(
        val episode: ComedyEpisode,
        val sceneCount: Int,
        val lineCount: Int,
        val inlineTagCount: Int,
        val detectedPauseCount: Int,
        val snappedBoundaryCount: Int,
        val totalDurationMs: Long
    )

    const val DEFAULT_DUAL_INPUT_SCRIPT: String =
        """[SCENE 1 | bg: panchayat_bhawan | light: day | cam: wide_two_shot]
Pradhan Ji: Sachiv Ji, aaj gaon mein naya ATM cabin aur free WiFi dono lagne wale hain! [sfx: dholak_sting]
Sachiv Ji: Pradhan Ji, pehle pichhle mahine ka bijli bill bhar dijiye, warna AC aur router dono band padenge! [cam: deadpan_zoom_in] [prop: govt_file]
Vikas: Bhaiyya, bahar Banrakas khada hoke sabse ATM ka PIN pooch raha hai! [cam: whip_pan_reaction] [sfx: whoosh_pan]
Pradhan Ji: Hato! Bilkul password mat batana, ye gaon ki izzat ka sawaal hai! [cam: comic_shake] [sfx: dramatic_thud]

[SCENE 2 | bg: atm_cabin | light: evening | cam: wide_two_shot]
Banrakas: Dekh rahe ho Binod? Gaon mein AC wala ATM aaya hai aur Pradhan Ji khud thandi hawa kha rahe hain! [cam: deadpan_zoom_in] [sfx: record_scratch]
Sachiv Ji: Arre Bhushan Ji, abhi machine mein cash bhi nahi aaya hai, shanti rakhiye. [cam: awkward_freeze_bw] [sfx: awkward_cricket]
Pradhan Ji: Vikas, bahar dekho koi gaay ya bandar darwaze par toh nahi baitha!
Vikas: Haha! Ab toh pura Phulera ATM cabin ki thandi hawa mein baith gaya hai! [sfx: rimshot_badumtss] [cam: wide_two_shot]"""

    /**
     * Fast preview counter for live UI badge ("X Locked Scenes • Y Lines • Z Directed Tags").
     */
    fun previewDirectedScriptStats(rawScript: String): DirectedScriptPreviewStats {
        val blocks = parseDirectedScript(rawScript, emptyList())
        return DirectedScriptPreviewStats(
            sceneCount = blocks.size,
            lineCount = blocks.sumOf { it.lines.size },
            inlineTagCount = blocks.sumOf { sc ->
                val headerTags = (if (sc.defaultPropId != null) 1 else 0) + (if (sc.defaultCamCue != null) 1 else 0)
                headerTags + sc.lines.sumOf { it.tagCount }
            }
        )
    }

    /**
     * Runs RMS-based Voice Activity Detection (VAD) on decoded PCM audio within `[rangeStartMs .. rangeEndMs]`
     * to extract all actual spoken regions (`speechSegments`), merging micro-pauses `< minPauseMs` (`350ms`)
     * while skipping long silences and dead-air intros.
     */
    fun detectSpeechSegmentsVad(
        analysis: AudioLipSyncAnalysis?,
        rangeStartMs: Long,
        rangeEndMs: Long,
        minPauseMs: Long = PRIMARY_PAUSE_MIN_MS.toLong()
    ): List<SpeechSegment> {
        val safeStart = rangeStartMs.coerceAtLeast(0L)
        val safeEnd = rangeEndMs.coerceAtLeast(safeStart + 500L)
        if (analysis == null || analysis.rmsLevels.isEmpty()) {
            return listOf(SpeechSegment(safeStart, safeEnd))
        }

        val rms = analysis.rmsLevels
        val stepMs = analysis.frameStepMs.coerceAtLeast(10).toLong()
        val fStart = (safeStart / stepMs).toInt().coerceIn(0, rms.lastIndex)
        val fEnd = (safeEnd / stepMs).toInt().coerceIn(fStart, rms.lastIndex)
        if (fEnd <= fStart) return listOf(SpeechSegment(safeStart, safeEnd))

        // Adaptive RMS VAD threshold slightly above noise floor
        val vadThreshold = (analysis.silenceThreshold * 1.12f).coerceIn(0.055f, 0.16f)
        val rawSegments = mutableListOf<SpeechSegment>()
        var i = fStart
        while (i <= fEnd) {
            if (rms[i] >= vadThreshold) {
                val segStartFrame = i
                while (i <= fEnd && rms[i] >= vadThreshold) {
                    i++
                }
                val sMs = (segStartFrame * stepMs).coerceIn(safeStart, safeEnd)
                val eMs = (i * stepMs).coerceIn(sMs + stepMs, safeEnd)
                rawSegments.add(SpeechSegment(sMs, eMs))
            } else {
                i++
            }
        }

        if (rawSegments.isEmpty()) return listOf(SpeechSegment(safeStart, safeEnd))

        // Merge micro-pauses shorter than minPauseMs (350ms) so sentences never split mid-breath
        val merged = mutableListOf<SpeechSegment>()
        for (seg in rawSegments) {
            val prev = merged.lastOrNull()
            if (prev != null && (seg.startMs - prev.endMs) < minPauseMs) {
                merged[merged.lastIndex] = SpeechSegment(prev.startMs, maxOf(prev.endMs, seg.endMs))
            } else {
                merged.add(seg)
            }
        }

        // Filter out tiny < 120ms noise clicks
        val speechOnly = merged.filter { it.durationMs >= 120L }
        return if (speechOnly.isNotEmpty()) speechOnly else listOf(SpeechSegment(safeStart, safeEnd))
    }

    /**
     * Detects natural speech pauses from decoded PCM RMS buckets.
     * Primary pauses are strictly `>= 0.35s` (`350ms`); shorter `>= 180ms` gaps are marked secondary
     * so `> 0.35s` real speech pauses always take priority when snapping line boundaries.
     */
    fun detectSpeechPauses(
        analysis: AudioLipSyncAnalysis?,
        totalDurationMs: Long
    ): List<DetectedPause> {
        if (analysis == null || analysis.rmsLevels.isEmpty()) return emptyList()
        val rms = analysis.rmsLevels
        val stepMs = analysis.frameStepMs.coerceAtLeast(10)
        val silenceThresh = (analysis.silenceThreshold * 1.15f).coerceIn(0.055f, 0.16f)
        val minSecondaryFrames = (SECONDARY_PAUSE_MIN_MS / stepMs).coerceAtLeast(3)

        val pauses = mutableListOf<DetectedPause>()
        var i = 0
        while (i < rms.size) {
            if (rms[i] < silenceThresh) {
                val startFrame = i
                var sumRms = 0f
                while (i < rms.size && rms[i] < silenceThresh) {
                    sumRms += rms[i]
                    i++
                }
                val count = i - startFrame
                if (count >= minSecondaryFrames) {
                    val startMs = (startFrame.toLong() * stepMs).coerceIn(0L, totalDurationMs)
                    val endMs = (i.toLong() * stepMs).coerceIn(startMs, totalDurationMs)
                    val durMs = (endMs - startMs).coerceAtLeast(stepMs.toLong())
                    if (startMs > 200L && endMs < totalDurationMs - 200L) {
                        pauses.add(
                            DetectedPause(
                                startMs = startMs,
                                endMs = endMs,
                                midMs = (startMs + endMs) / 2L,
                                durationMs = durMs,
                                avgRms = sumRms / count,
                                isPrimaryPause = durMs >= PRIMARY_PAUSE_MIN_MS
                            )
                        )
                    }
                }
            } else {
                i++
            }
        }
        return pauses
    }

    /**
     * Drift-Free VAD Spoken-Time Boundary Solver:
     * Maps cumulative dialogue weights onto cumulative *spoken* duration across real `speechSegments`
     * (skipping long silences & silent intros), then snaps internal line cuts to the nearest real
     * `> 0.35s` pause between speech regions!
     */
    private fun computeVadAlignedBoundaries(
        weights: List<Double>,
        analysis: AudioLipSyncAnalysis?,
        rangeStartMs: Long,
        rangeEndMs: Long
    ): Pair<LongArray, Int> {
        val count = weights.size
        val safeStart = rangeStartMs.coerceAtLeast(0L)
        val safeEnd = rangeEndMs.coerceAtLeast(safeStart + 500L)
        if (count == 0) return longArrayOf(safeStart, safeEnd) to 0

        val speechSegments = detectSpeechSegmentsVad(analysis, safeStart, safeEnd, PRIMARY_PAUSE_MIN_MS.toLong())
        val allPauses = detectSpeechPauses(analysis, safeEnd).filter { it.midMs in (safeStart + 200L)..(safeEnd - 200L) }
        val primaryPauses = allPauses.filter { it.isPrimaryPause }

        val totalSpokenMs = speechSegments.sumOf { it.durationMs }.coerceAtLeast(500L)
        val totalWeight = weights.sum().coerceAtLeast(1.0)

        // Helper: map a target spoken offset [0..totalSpokenMs] to its exact wall timestamp inside speechSegments
        fun spokenMsToAudioMs(targetSpokenMs: Double): Long {
            var acc = 0.0
            for (seg in speechSegments) {
                val segDur = seg.durationMs.toDouble()
                if (acc + segDur >= targetSpokenMs) {
                    val intoSeg = (targetSpokenMs - acc).coerceIn(0.0, segDur)
                    return (seg.startMs + intoSeg.roundToLong()).coerceIn(safeStart, safeEnd)
                }
                acc += segDur
            }
            return speechSegments.last().endMs.coerceIn(safeStart, safeEnd)
        }

        // Compute ideal boundaries weighted strictly across actual spoken duration
        val ideal = LongArray(count + 1)
        ideal[0] = safeStart
        var cumWeight = 0.0
        for (i in 0 until count) {
            cumWeight += weights[i]
            ideal[i + 1] = if (i == count - 1) {
                safeEnd
            } else {
                val targetSpoken = (cumWeight / totalWeight) * totalSpokenMs
                spokenMsToAudioMs(targetSpoken)
            }
        }

        // Snap every internal cut to the nearest real >0.35s pause (preferring gaps between speechSegments)
        val segmentGapPauses = buildList {
            for (k in 0 until speechSegments.lastIndex) {
                val gapStart = speechSegments[k].endMs
                val gapEnd = speechSegments[k + 1].startMs
                val gapDur = (gapEnd - gapStart).coerceAtLeast(0L)
                if (gapDur >= PRIMARY_PAUSE_MIN_MS) {
                    add(
                        DetectedPause(
                            startMs = gapStart,
                            endMs = gapEnd,
                            midMs = (gapStart + gapEnd) / 2L,
                            durationMs = gapDur,
                            avgRms = 0.02f,
                            isPrimaryPause = true
                        )
                    )
                }
            }
        }
        val preferredPauses = if (segmentGapPauses.isNotEmpty()) segmentGapPauses else primaryPauses

        val snapped = ideal.copyOf()
        val spanMs = (safeEnd - safeStart).coerceAtLeast(500L)
        val minLineMs = (spanMs / (count * 3L).coerceAtLeast(1L)).coerceIn(320L, 850L)
        var snappedCount = 0

        for (bIdx in 1 until count) {
            val targetMs = ideal[bIdx]
            val prevSpan = (ideal[bIdx] - ideal[bIdx - 1]).coerceAtLeast(600L)
            val nextSpan = (ideal[bIdx + 1] - ideal[bIdx]).coerceAtLeast(600L)
            val searchRadius = minOf(2_600L, (minOf(prevSpan, nextSpan) * 0.48f).toLong().coerceAtLeast(450L))

            val minAllowed = (snapped[bIdx - 1] + minLineMs).coerceAtMost(safeEnd - minLineMs)
            val remainingLines = count - bIdx
            val maxAllowed = (safeEnd - remainingLines * minLineMs).coerceAtLeast(minAllowed)

            val winStart = (targetMs - searchRadius).coerceAtLeast(minAllowed)
            val winEnd = (targetMs + searchRadius).coerceAtMost(maxAllowed)

            var chosenMs: Long? = null
            if (winEnd > winStart) {
                chosenMs = pickBestPauseInWindow(preferredPauses, targetMs, winStart, winEnd, searchRadius)
                    ?: pickBestPauseInWindow(primaryPauses, targetMs, winStart, winEnd, searchRadius)
                    ?: pickBestPauseInWindow(allPauses, targetMs, winStart, winEnd, searchRadius)
            }

            if (chosenMs == null && winEnd > winStart && analysis != null && analysis.rmsLevels.isNotEmpty()) {
                chosenMs = findQuietestValleyMs(analysis, winStart, winEnd)
            }

            if (chosenMs != null) {
                snapped[bIdx] = chosenMs.coerceIn(minAllowed, maxAllowed)
                snappedCount++
            } else {
                snapped[bIdx] = targetMs.coerceIn(minAllowed, maxAllowed)
            }
        }
        snapped[0] = safeStart
        snapped[count] = safeEnd
        return snapped to snappedCount
    }

    /**
     * Instant Scene-Start Anchor Re-Sync:
     * Keeps scenes `0 until fromSceneIndex` intact, locks `fromSceneIndex` to start at `newAnchorEpisodeMs`,
     * and immediately re-distributes ALL remaining lines across `[newAnchorEpisodeMs .. totalDurationMs]`
     * using the VAD spoken-time aligner so drift disappears in one tap!
     */
    fun reanchorEpisodeFromScene(
        episode: ComedyEpisode,
        fromSceneIndex: Int,
        newAnchorEpisodeMs: Long,
        totalDurationMs: Long,
        analysis: AudioLipSyncAnalysis?
    ): ComedyEpisode {
        if (episode.scenes.isEmpty()) return episode
        val targetSceneIdx = fromSceneIndex.coerceIn(0, episode.scenes.lastIndex)
        val safeTotalMs = maxOf(totalDurationMs, episode.totalDurationMs, newAnchorEpisodeMs + 1_000L)
        val anchorMs = newAnchorEpisodeMs.coerceIn(0L, safeTotalMs - 800L)

        // Collect all remaining dialogue lines from targetSceneIdx..last
        val remainingWeights = mutableListOf<Double>()
        for (sIdx in targetSceneIdx..episode.scenes.lastIndex) {
            episode.scenes[sIdx].dialogueLines.forEach { line ->
                remainingWeights.add(computeSpeakingWeight(line.text))
            }
        }
        if (remainingWeights.isEmpty()) return episode

        val (boundaries, _) = computeVadAlignedBoundaries(
            weights = remainingWeights,
            analysis = analysis,
            rangeStartMs = anchorMs,
            rangeEndMs = safeTotalMs
        )

        var cursor = 0
        val updatedScenes = episode.scenes.mapIndexed { sIdx, scene ->
            when {
                sIdx < targetSceneIdx - 1 -> scene
                sIdx == targetSceneIdx - 1 -> {
                    // Gently clamp previous scene's final line endSec so it meets newAnchorEpisodeMs cleanly
                    val adjustedLines = scene.dialogueLines.mapIndexed { lIdx, line ->
                        if (lIdx == scene.dialogueLines.lastIndex) {
                            val clampedEndMs = anchorMs.coerceAtLeast((line.startSec * 1000f).toLong() + 250L)
                            line.copy(
                                endSec = clampedEndMs / 1000f,
                                durationMs = (clampedEndMs - (line.startSec * 1000f).toLong()).coerceAtLeast(250L)
                            )
                        } else line
                    }
                    val scEnd = adjustedLines.lastOrNull()?.endSec ?: scene.endSec
                    scene.copy(endSec = scEnd, dialogueLines = adjustedLines)
                }
                else -> {
                    val updatedLines = scene.dialogueLines.map { line ->
                        val startMs = boundaries[cursor]
                        val endMs = boundaries[cursor + 1].coerceAtLeast(startMs + 250L)
                        cursor++
                        line.copy(
                            pauseBeforeMs = 0L,
                            durationMs = (endMs - startMs).coerceAtLeast(250L),
                            startSec = startMs / 1000f,
                            endSec = endMs / 1000f
                        )
                    }
                    val scStart = updatedLines.firstOrNull()?.startSec ?: scene.startSec
                    val scEnd = updatedLines.lastOrNull()?.endSec ?: scene.endSec
                    val baseTitle = scene.title.substringBefore(" (").trim()
                    scene.copy(
                        title = "$baseTitle (${formatClock(scStart)}–${formatClock(scEnd)})",
                        startSec = scStart,
                        endSec = scEnd,
                        dialogueLines = updatedLines
                    )
                }
            }
        }

        return episode.copy(scenes = updatedScenes)
    }

    /**
     * Directed Script Parser:
     *  - Parses `[SCENE <num> | bg: <bg_id> | light: <day|evening|night|rain> | prop: <prop_id> | cam: <cam_id>]`
     *    (as well as `[SCENE <num>: <bg> | <light>]`).
     *  - Locks `bg`, `light`, default `prop`, and default `cam` across all dialogue lines until the next `[SCENE ...]`.
     *  - Parses `Speaker Name: Dialogue text [sfx: <sfx_id>] [cam: <cam_id>] [prop: <prop_id>]`,
     *    cleanly stripping inline tags from subtitles while keeping them as exact line triggers.
     */
    fun parseDirectedScript(
        rawScript: String,
        customRigs: List<CharacterRig> = emptyList()
    ): List<DirectedSceneBlock> {
        val trimmed = rawScript.trim()
        if (trimmed.isBlank()) return emptyList()

        val blocks = mutableListOf<DirectedSceneBlock>()
        var sceneCounter = 0
        var curSceneNum = 1
        var curHeader = "SCENE 1 | bg: panchayat_bhawan | light: day"
        var curBgId = "panchayat_bhawan"
        var curLighting = LightingMode.DAY
        var curDefaultProp: String? = null
        var curDefaultCam: CameraCue? = null
        var curLines = mutableListOf<DirectedDialogueEntry>()

        fun flushBlock() {
            if (curLines.isNotEmpty()) {
                val bgLabel = AssetRegistry.backgrounds.firstOrNull { it.id == curBgId }?.name ?: curBgId
                blocks.add(
                    DirectedSceneBlock(
                        sceneNumber = curSceneNum,
                        rawHeader = curHeader,
                        backgroundId = curBgId,
                        backgroundLabel = bgLabel,
                        lighting = curLighting,
                        defaultPropId = curDefaultProp,
                        defaultCamCue = curDefaultCam,
                        lines = curLines.toList()
                    )
                )
                curLines = mutableListOf()
            }
        }

        val fallbackSpeakers = listOf("Pradhan Ji", "Sachiv Ji", "Vikas", "Banrakas")
        var lineOrdinal = 0

        trimmed.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach

            if (SCENE_HEADER_REGEX.matches(line) || line.startsWith("[SCENE", ignoreCase = true)) {
                flushBlock()
                sceneCounter++
                val inner = line.removePrefix("[").removeSuffix("]").trim()
                curHeader = inner.ifBlank { "SCENE $sceneCounter" }
                val parsedHeader = parseSceneHeaderMetadata(inner, fallbackSceneNum = sceneCounter)
                curSceneNum = parsedHeader.sceneNumber
                curBgId = parsedHeader.backgroundId
                curLighting = parsedHeader.lighting
                curDefaultProp = parsedHeader.defaultPropId
                curDefaultCam = parsedHeader.defaultCamCue
            } else {
                val parsedLine = parseDirectedDialogueLine(
                    line = line,
                    fallbackSpeaker = fallbackSpeakers[lineOrdinal % fallbackSpeakers.size],
                    customRigs = customRigs
                )
                if (parsedLine != null) {
                    curLines.add(parsedLine)
                    lineOrdinal++
                }
            }
        }
        flushBlock()
        return blocks
    }

    private data class ParsedHeaderMeta(
        val sceneNumber: Int,
        val backgroundId: String,
        val lighting: LightingMode,
        val defaultPropId: String?,
        val defaultCamCue: CameraCue?
    )

    private fun parseSceneHeaderMetadata(innerHeader: String, fallbackSceneNum: Int): ParsedHeaderMeta {
        val sceneNumMatch = Regex("SCENE\\s+(\\d+)", RegexOption.IGNORE_CASE).find(innerHeader)
        val sceneNum = sceneNumMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: fallbackSceneNum

        val segments = innerHeader.split("|").map { it.trim() }.filter { it.isNotEmpty() }
        var bgRaw: String? = null
        var lightRaw: String? = null
        var propRaw: String? = null
        var camRaw: String? = null

        segments.forEachIndexed { idx, part ->
            val kvColon = part.indexOf(':')
            if (idx == 0 && part.startsWith("SCENE", ignoreCase = true)) {
                // Handle shorthand "[SCENE 1: panchayat_bhawan | day]" where bg follows first colon
                if (kvColon > 0) {
                    val after = part.substring(kvColon + 1).trim()
                    if (after.isNotBlank() && bgRaw == null) {
                        bgRaw = after
                    }
                }
            } else if (kvColon > 0) {
                val key = part.substring(0, kvColon).trim().lowercase()
                val value = part.substring(kvColon + 1).trim()
                when (key) {
                    "bg", "background", "background_id", "set", "location" -> bgRaw = value
                    "light", "lighting", "time", "mood" -> lightRaw = value
                    "prop", "props", "item", "asset", "animal" -> propRaw = value
                    "cam", "camera", "camera_cue", "fx" -> camRaw = value
                }
            } else {
                // Shorthand positional segment (e.g. "| evening")
                val lower = part.lowercase()
                if (lightRaw == null && (lower in listOf("day", "evening", "night", "rain", "sunset", "monsoon"))) {
                    lightRaw = part
                } else if (bgRaw == null) {
                    bgRaw = part
                }
            }
        }

        val resolvedBg = EdgeTtsTimelineBridge.resolveBackgroundId(bgRaw ?: innerHeader)
        val resolvedLight = EdgeTtsTimelineBridge.resolveLightingMode(lightRaw ?: innerHeader)
        val resolvedProp = propRaw?.let { resolvePropId(it) }
        val resolvedCam = camRaw?.let { resolveCameraCue(it) }

        return ParsedHeaderMeta(
            sceneNumber = sceneNum,
            backgroundId = resolvedBg,
            lighting = resolvedLight,
            defaultPropId = resolvedProp,
            defaultCamCue = resolvedCam
        )
    }

    private fun parseDirectedDialogueLine(
        line: String,
        fallbackSpeaker: String,
        customRigs: List<CharacterRig>
    ): DirectedDialogueEntry? {
        // Split Speaker: Dialogue (supports ASCII ':' and fullwidth '：'; ignores ':' inside '[...]' tags)
        val firstBracketIdx = line.indexOf('[')
        val asciiColon = line.indexOf(':')
        val wideColon = line.indexOf('：')
        val colonIdx = when {
            asciiColon > 0 && wideColon > 0 -> minOf(asciiColon, wideColon)
            asciiColon > 0 -> asciiColon
            else -> wideColon
        }
        val hasSpeakerPrefix = colonIdx in 1..36 && (firstBracketIdx < 0 || colonIdx < firstBracketIdx)
        val speakerRaw = if (hasSpeakerPrefix) line.substring(0, colonIdx).trim() else fallbackSpeaker
        val rawBody = if (hasSpeakerPrefix) line.substring(colonIdx + 1).trim() else line

        var explicitSfx: String? = null
        var sfxSuppressed = false
        var explicitCam: CameraCue? = null
        var explicitProp: String? = null
        var propSuppressed = false
        var tagCount = 0

        INLINE_TAG_REGEX.findAll(rawBody).forEach { match ->
            val tagKey = match.groupValues[1].trim().lowercase()
            val tagVal = match.groupValues[2].trim()
            tagCount++
            when (tagKey) {
                "sfx" -> {
                    if (tagVal.equals("none", ignoreCase = true) || tagVal.equals("off", ignoreCase = true)) {
                        sfxSuppressed = true
                        explicitSfx = null
                    } else {
                        explicitSfx = resolveSfxId(tagVal)
                    }
                }
                "cam", "camera" -> {
                    explicitCam = resolveCameraCue(tagVal)
                }
                "prop", "asset", "animal" -> {
                    if (tagVal.equals("none", ignoreCase = true) || tagVal.equals("off", ignoreCase = true)) {
                        propSuppressed = true
                        explicitProp = null
                    } else {
                        explicitProp = resolvePropId(tagVal)
                    }
                }
            }
        }

        // Cleanly strip [sfx: ...], [cam: ...], and [prop: ...] from displayed subtitles
        val cleanSubtitle = INLINE_TAG_REGEX.replace(rawBody, " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        if (cleanSubtitle.isBlank()) return null

        val speakerId = EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(speakerRaw, customRigs)
        val weight = computeSpeakingWeight(cleanSubtitle)

        return DirectedDialogueEntry(
            speakerRaw = speakerRaw,
            speakerId = speakerId,
            cleanText = cleanSubtitle,
            speakingWeight = weight,
            explicitSfxId = explicitSfx,
            sfxSuppressed = sfxSuppressed,
            explicitCamCue = explicitCam,
            explicitPropId = explicitProp,
            propSuppressed = propSuppressed,
            tagCount = tagCount
        )
    }

    /**
     * Main 1-Click Builder:
     * Aligns every Directed Script line across `0 .. track.durationMs` weighted proportionally by
     * cleaned subtitle text length, snapping boundaries to the nearest detected `> 0.45s` speech pause,
     * locking `bg`, `light`, default `prop`, and default `cam` per scene, enforcing distinct Left/Right
     * characters, and firing exact inline `[sfx:]`, `[cam:]`, and `[prop:]` triggers.
     */
    fun alignVoiceoverWithScript(
        track: VoiceoverTrack?,
        rawScript: String,
        customRigs: List<CharacterRig> = emptyList()
    ): AlignedBuildResult {
        val parsedBlocks = parseDirectedScript(rawScript, customRigs)
        require(parsedBlocks.isNotEmpty()) {
            "Paste a Directed Script with at least one dialogue line (e.g. Pradhan Ji: Namaste! [sfx: dholak_sting])."
        }

        val allEntries = parsedBlocks.flatMap { it.lines }
        val totalLines = allEntries.size
        val totalMs: Long
        val allPauses: List<DetectedPause>
        val primaryPauses: List<DetectedPause>
        val snappedBoundaries: LongArray
        val snappedCount: Int

        if (track != null) {
            totalMs = track.durationMs.coerceAtLeast(2_000L)
            allPauses = detectSpeechPauses(track.lipSyncAnalysis, totalMs)
            primaryPauses = allPauses.filter { it.isPrimaryPause }
            // Drift-free RMS VAD Spoken-Region Alignment:
            // Snaps dialogue boundaries cleanly to real detected audio pauses across decoded PCM
            val (vadBounds, vadSnapped) = computeVadAlignedBoundaries(
                weights = allEntries.map { it.speakingWeight },
                analysis = track.lipSyncAnalysis,
                rangeStartMs = 0L,
                rangeEndMs = totalMs
            )
            snappedBoundaries = vadBounds
            snappedCount = vadSnapped
        } else {
            allPauses = emptyList()
            primaryPauses = emptyList()
            snappedCount = 0
            snappedBoundaries = LongArray(totalLines + 1)
            var cursor = 0L
            snappedBoundaries[0] = 0L
            allEntries.forEachIndexed { idx, entry ->
                val words = entry.cleanText.split(Regex("\\s+")).count { it.isNotBlank() }
                val durMs = (1_800L + words * 280L).coerceIn(2_200L, 5_600L)
                cursor += durMs
                snappedBoundaries[idx + 1] = cursor
            }
            totalMs = cursor.coerceAtLeast(2_000L)
        }

        // 3. Build locked ComedyScenes with distinct Left/Right cast, empty hands by default & sparing SFX
        var globalCursor = 0
        var totalInlineTags = 0
        var lastAutoSfxSec = -18f
        val comedyScenes = parsedBlocks.mapIndexed { sIdx, block ->
            if (block.defaultPropId != null) totalInlineTags++
            if (block.defaultCamCue != null) totalInlineTags++

            val uniqueSpeakerIds = block.lines.map { it.speakerId }.distinct()
            val leftCharId = uniqueSpeakerIds.firstOrNull() ?: "pradhan_ji"
            val rightCharId = uniqueSpeakerIds.firstOrNull { !it.equals(leftCharId, true) }
                ?: pickDistinctCoStar(leftCharId)
            val extraSpeakers = uniqueSpeakerIds.filter {
                !it.equals(leftCharId, true) && !it.equals(rightCharId, true)
            }

            // Empty hands by default: placements NEVER hold persistent props; explicit props live on lines only
            val placements = buildList {
                add(
                    SceneCharacterPlacement(
                        characterId = leftCharId,
                        xNorm = if (extraSpeakers.isNotEmpty()) 0.23f else 0.27f,
                        facingRight = true,
                        propId = null
                    )
                )
                add(
                    SceneCharacterPlacement(
                        characterId = rightCharId,
                        xNorm = if (extraSpeakers.isNotEmpty()) 0.77f else 0.73f,
                        facingRight = false,
                        propId = null
                    )
                )
                extraSpeakers.take(2).forEachIndexed { extraIdx, extraId ->
                    add(
                        SceneCharacterPlacement(
                            characterId = extraId,
                            xNorm = if (extraIdx == 0) 0.50f else 0.39f,
                            facingRight = extraIdx % 2 == 0,
                            propId = null
                        )
                    )
                }
            }

            val dialogueLines = block.lines.mapIndexed { lIdx, entry ->
                val startMs = snappedBoundaries[globalCursor]
                val endMs = snappedBoundaries[globalCursor + 1].coerceAtLeast(startMs + 250L)
                globalCursor++
                totalInlineTags += entry.tagCount

                val isLeft = entry.speakerId.equals(leftCharId, true)
                val isRight = entry.speakerId.equals(rightCharId, true)
                val listenerId = if (isLeft) rightCharId else leftCharId
                val emotion = inferEmotion(entry.cleanText, lIdx)
                val action = inferAction(entry.cleanText, emotion, lIdx)

                // Smart Prop Discipline: ZERO keyword prop guessing!
                // Props ONLY appear when explicitly requested via `[prop: ...]` on the line or scene header.
                val finalPropId = when {
                    entry.propSuppressed -> null
                    entry.explicitPropId != null -> entry.explicitPropId
                    block.defaultPropId != null -> block.defaultPropId
                    else -> null
                }

                // Exact inline [cam:] > scene header non-wide cam > clean Panchayat alternating framing
                // NEVER allow awkward_freeze_bw unless explicitly written inline as `[cam: awkward_freeze_bw]`!
                val rawHeaderCam = block.defaultCamCue?.takeIf { it != CameraCue.AWKWARD_FREEZE_BW }
                val finalCamCue = when {
                    entry.explicitCamCue != null -> entry.explicitCamCue
                    rawHeaderCam != null && (lIdx == 0 || rawHeaderCam != CameraCue.WIDE_TWO_SHOT) -> rawHeaderCam
                    else -> inferCameraCue(
                        text = entry.cleanText,
                        emotion = emotion,
                        lighting = block.lighting,
                        lineIdx = lIdx,
                        isLeft = isLeft,
                        isRight = isRight
                    )
                }
                val isExplicitBw = finalCamCue == CameraCue.AWKWARD_FREEZE_BW &&
                    entry.explicitCamCue == CameraCue.AWKWARD_FREEZE_BW

                // Sparing Comedy SFX: explicit `[sfx:]` always plays; auto punchline SFX strictly max 1 every 18s!
                val lineStartSec = startMs / 1000f
                val isExplicitSfx = entry.explicitSfxId != null && !entry.sfxSuppressed
                val finalSfxId = when {
                    entry.sfxSuppressed -> null
                    isExplicitSfx -> {
                        lastAutoSfxSec = lineStartSec
                        entry.explicitSfxId
                    }
                    (lineStartSec - lastAutoSfxSec) >= 18f -> {
                        val candidate = inferComedySfx(
                            text = entry.cleanText,
                            emotion = emotion,
                            cameraCue = finalCamCue,
                            sceneIdx = sIdx,
                            lineIdx = lIdx
                        )
                        if (candidate != null) {
                            lastAutoSfxSec = lineStartSec
                        }
                        candidate
                    }
                    else -> null
                }

                DialogueLine(
                    id = "vsb_s${sIdx + 1}_l${lIdx + 1}",
                    speakerId = entry.speakerId,
                    text = entry.cleanText, // Cleaned subtitle with all [sfx:]/[cam:]/[prop:] tags stripped!
                    emotion = emotion,
                    action = action,
                    propId = finalPropId,
                    pauseBeforeMs = 0L,
                    durationMs = (endMs - startMs).coerceAtLeast(250L),
                    startSec = lineStartSec,
                    endSec = endMs / 1000f,
                    cameraCue = finalCamCue,
                    explicitSfx = isExplicitSfx,
                    explicitBwFreeze = isExplicitBw,
                    reactionTargetId = listenerId,
                    sfxId = finalSfxId
                )
            }

            val sceneStartSec = dialogueLines.first().startSec
            val sceneEndSec = dialogueLines.last().endSec
            val weather = when {
                block.lighting == LightingMode.RAIN || block.defaultCamCue == CameraCue.RAIN_STORM_OVERLAY -> "rain"
                block.lighting == LightingMode.NIGHT || block.defaultCamCue == CameraCue.NIGHT_FIREFLIES_FX -> "fireflies"
                else -> "none"
            }

            ComedyScene(
                sceneId = "vsb_scene_${(sIdx + 1).toString().padStart(2, '0')}",
                title = "Scene ${block.sceneNumber}: ${block.backgroundLabel} (${formatClock(sceneStartSec)}–${formatClock(sceneEndSec)})",
                backgroundId = block.backgroundId,
                lighting = block.lighting,
                weatherEffect = weather,
                ambientSfxId = if (block.lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                startSec = sceneStartSec,
                endSec = sceneEndSec,
                backgroundLocked = true,
                charactersPresent = placements,
                dialogueLines = dialogueLines
            )
        }

        val cleanName = (track?.fileName ?: "")
            .replace(" (Voice Extracted)", "")
            .substringBeforeLast('.')
            .replace('_', ' ')
            .trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { "GramToon Comedy Episode" }
        val durClock = formatClock(totalMs / 1000f)
        val leadId = comedyScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
        val coStarId = comedyScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"

        val episode = ComedyEpisode(
            episodeId = "directed_voice_build_${System.currentTimeMillis()}",
            title = cleanName,
            subtitle = "Directed Script Synced • ${comedyScenes.size} Locked Scenes • $totalLines Lines ($durClock)",
            synopsis = "Directed Script aligned 1-to-1 across $durClock with $totalInlineTags tags & $snappedCount pause-snapped cues.",
            targetDurationMinutes = ((totalMs / 60_000L).toInt()).coerceAtLeast(1),
            scenes = comedyScenes,
            youtubeMetadata = YouTubeMetadata(
                title = "$cleanName | Panchayat-Style 2D Comedy | GramToon Studio",
                description = "Full $durClock 2D village comedy animation directed with locked scenes, inline camera/SFX/prop cues, and real-time lip-sync.",
                tags = listOf("GramToon Studio", "Panchayat Comedy", "2D Animation", "Hinglish Comedy", "Village Cartoon"),
                thumbnailHookText = cleanName.uppercase().take(24),
                thumbnailSubtext = "FULL $durClock EPISODE",
                leadCharacterId = leadId,
                coStarCharacterId = coStarId
            )
        )

        return AlignedBuildResult(
            episode = episode,
            sceneCount = comedyScenes.size,
            lineCount = totalLines,
            inlineTagCount = totalInlineTags,
            detectedPauseCount = primaryPauses.size.takeIf { it > 0 } ?: allPauses.size,
            snappedBoundaryCount = snappedCount,
            totalDurationMs = totalMs
        )
    }

    private fun pickBestPauseInWindow(
        pauses: List<DetectedPause>,
        targetMs: Long,
        winStart: Long,
        winEnd: Long,
        searchRadius: Long
    ): Long? {
        if (pauses.isEmpty()) return null
        var bestScore = Double.NEGATIVE_INFINITY
        var chosen: Long? = null
        for (pause in pauses) {
            if (pause.midMs in winStart..winEnd) {
                val distNorm = abs(pause.midMs - targetMs).toDouble() / searchRadius.coerceAtLeast(1L)
                val durBonus = (pause.durationMs.coerceAtMost(1_000L) / 1_000.0) * 0.45
                val quietBonus = (1.0 - pause.avgRms.coerceIn(0f, 1f)) * 0.15
                val score = (1.0 - distNorm) + durBonus + quietBonus
                if (score > bestScore) {
                    bestScore = score
                    chosen = pause.midMs
                }
            }
        }
        return chosen
    }

    fun resolveCameraCue(raw: String): CameraCue? {
        val key = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
        if (key.isBlank() || key == "none") return null
        return when {
            key == "deadpan_zoom_in" || key == "deadpan_zoom" || key == "deadpan" -> CameraCue.DEADPAN_ZOOM_IN
            key == "whip_pan_reaction" || key == "whip_pan" || key == "whip" -> CameraCue.WHIP_PAN_REACTION
            key == "comic_shake" || key == "impact_shake" || key == "shake" -> CameraCue.COMIC_SHAKE
            key == "awkward_freeze_bw" || key == "freeze_bw" || key == "awkward_freeze" || key == "freeze" -> CameraCue.AWKWARD_FREEZE_BW
            key == "rain_storm_overlay" || key == "rain_storm" || key == "rain" -> CameraCue.RAIN_STORM_OVERLAY
            key == "night_fireflies_fx" || key == "fireflies" || key == "night_fireflies" -> CameraCue.NIGHT_FIREFLIES_FX
            key == "speed_lines_run" || key == "speed_lines" || key == "run" -> CameraCue.SPEED_LINES_RUN
            key == "wide_two_shot" || key == "two_shot" || key == "wide_shot" || key == "wide" -> CameraCue.WIDE_TWO_SHOT
            key == "zoom_left_speaker" || key == "zoom_left" || key == "left" -> CameraCue.ZOOM_LEFT_SPEAKER
            key == "zoom_right_speaker" || key == "zoom_right" || key == "right" -> CameraCue.ZOOM_RIGHT_SPEAKER
            key == "reaction_cut_to" || key == "reaction_cut" || key == "reaction" -> CameraCue.REACTION_CUT_TO
            key == "zoom_speaker" || key == "closeup" || key == "zoom" -> CameraCue.ZOOM_SPEAKER
            else -> CameraCue.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
        }
    }

    fun resolveSfxId(raw: String): String? {
        val key = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
        if (key.isBlank() || key == "none" || key == "off") return null
        return when {
            "thud" in key || "boom" in key -> "dramatic_thud"
            "dholak" in key || "tabla" in key -> "dholak_sting"
            "cycle" in key || "bell" in key -> "cycle_bell"
            "cricket" in key -> "crickets_night"
            "scratch" in key -> "record_scratch"
            "boing" in key || "spring" in key -> "boing_spring"
            "wah" in key || "sad" in key || "trombone" in key -> "wah_wah_sad"
            "rimshot" in key || "badum" in key -> "rimshot_badumtss"
            "pop" in key || "bubble" in key -> "pop_bubble"
            "slap" in key -> "slap_comic"
            "whoosh" in key || "whip" in key || "pan" in key -> "whoosh_pan"
            "gasp" in key || "crowd" in key -> "crowd_gasp"
            "slurp" in key || "tea" in key || "chai" in key -> "tea_slurp"
            "thunder" in key || "lightning" in key -> "thunder_rumble"
            else -> key
        }
    }

    fun resolvePropId(raw: String): String? =
        ScriptEntityDetector.resolveExplicitPropOrAssetId(raw)

    private fun computeSpeakingWeight(cleanText: String): Double {
        val clean = cleanText.trim()
        val charWeight = clean.count { !it.isWhitespace() }.coerceAtLeast(8).toDouble()
        val wordCount = clean.split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(2)
        val punctuationBonus = clean.count { it == '.' || it == '!' || it == '?' || it == '।' } * 4.5 +
            clean.count { it == ',' || it == ';' || it == '—' } * 2.0
        return charWeight + (wordCount * 2.2) + punctuationBonus
    }

    private fun findQuietestValleyMs(
        analysis: AudioLipSyncAnalysis,
        startMs: Long,
        endMs: Long
    ): Long? {
        val step = analysis.frameStepMs.coerceAtLeast(10)
        val f0 = (startMs / step).toInt().coerceIn(0, analysis.rmsLevels.lastIndex)
        val f1 = (endMs / step).toInt().coerceIn(f0, analysis.rmsLevels.lastIndex)
        if (f1 <= f0) return null
        var bestFrame = -1
        var minRms = Float.MAX_VALUE
        for (k in f0..f1) {
            val r = analysis.rmsLevels[k]
            if (r < minRms) {
                minRms = r
                bestFrame = k
            }
        }
        return if (bestFrame >= 0 && minRms < 0.24f) bestFrame.toLong() * step else null
    }

    private fun pickDistinctCoStar(leftCharId: String): String {
        val pool = listOf("sachiv_ji", "pradhan_ji", "vikas", "banrakas", "manju_devi", "rinki_ji")
        return pool.firstOrNull { !it.equals(leftCharId, true) } ?: "sachiv_ji"
    }

    private fun inferEmotion(text: String, lineIdx: Int): Emotion {
        val lower = text.lowercase()
        return when {
            "kya?!" in lower || "arre baap re" in lower || "shock" in lower || "he bhagwan" in lower ||
                "क्या?!" in text || "अरे बाप रे" in text || "हैरान" in text -> Emotion.SHOCKED
            "haha" in lower || "hehe" in lower || "has" in lower || "मजाक" in text || "हंस" in text -> Emotion.LAUGH
            text.contains("!") && ("hato" in lower || "mat" in lower || "gussa" in lower || "band" in lower || "dharna" in lower || "अरे" in text || "चुप" in text || "नहीं" in text) -> Emotion.ANGRY
            text.contains("?") -> Emotion.CONFUSED
            "dekho" in lower || "dekh rahe" in lower || "waah" in lower || "shaan" in lower || "लौकी" in text -> Emotion.SARCASTIC
            text.contains("!") -> Emotion.ANGRY
            lineIdx % 4 == 2 -> Emotion.SARCASTIC
            else -> Emotion.DEADPAN
        }
    }

    private fun inferAction(text: String, emotion: Emotion, lineIdx: Int): CharacterAction {
        val lower = text.lowercase()
        return when {
            "bhaag" in lower || "daud" in lower || "run" in lower || "भाग" in text -> CharacterAction.WALK
            emotion == Emotion.ANGRY -> CharacterAction.POINT
            emotion == Emotion.LAUGH -> CharacterAction.WAVE
            emotion == Emotion.SARCASTIC && lineIdx % 2 == 0 -> CharacterAction.POINT
            else -> CharacterAction.IDLE
        }
    }

    private fun inferCameraCue(
        text: String,
        emotion: Emotion,
        lighting: LightingMode,
        lineIdx: Int,
        isLeft: Boolean,
        isRight: Boolean
    ): CameraCue {
        return when {
            lineIdx == 0 && lighting == LightingMode.RAIN -> CameraCue.RAIN_STORM_OVERLAY
            lineIdx == 0 && lighting == LightingMode.NIGHT -> CameraCue.NIGHT_FIREFLIES_FX
            lineIdx == 0 -> CameraCue.WIDE_TWO_SHOT
            isLeft -> CameraCue.ZOOM_LEFT_SPEAKER
            isRight -> CameraCue.ZOOM_RIGHT_SPEAKER
            else -> CameraCue.ZOOM_SPEAKER
        }
    }

    private fun inferComedySfx(
        text: String,
        emotion: Emotion,
        cameraCue: CameraCue,
        sceneIdx: Int,
        lineIdx: Int
    ): String? {
        return when {
            cameraCue == CameraCue.COMIC_SHAKE -> "dramatic_thud"
            emotion == Emotion.LAUGH -> "rimshot_badumtss"
            emotion == Emotion.ANGRY && text.contains("!") -> "dholak_sting"
            else -> null
        }
    }

    /**
     * Aligns OpenRouter AI Director's structured `DirectedBeat` list onto the uploaded audio track
     * (proportionally weighted by dialogue text length and snapped to real detected PCM audio pauses)
     * — or builds clean natural-paced timestamps if no audio file is attached yet.
     */
    fun alignOpenRouterDirectedBeats(
        beats: List<OpenRouterDirectorService.DirectedBeat>,
        track: VoiceoverTrack?,
        modelUsed: String = OpenRouterDirectorService.PRIMARY_MODEL
    ): AlignedBuildResult {
        require(beats.isNotEmpty()) { "OpenRouter AI Director returned no dialogue beats." }

        val weights = beats.map { computeSpeakingWeight(it.text) }
        val totalMs: Long
        val boundaries: LongArray
        val snappedCount: Int
        val detectedPauseCount: Int

        if (track != null) {
            totalMs = track.durationMs.coerceAtLeast(2_000L)
            val allPauses = detectSpeechPauses(track.lipSyncAnalysis, totalMs)
            detectedPauseCount = allPauses.count { it.isPrimaryPause }.takeIf { it > 0 } ?: allPauses.size
            val (vadBounds, vadSnapped) = computeVadAlignedBoundaries(
                weights = weights,
                analysis = track.lipSyncAnalysis,
                rangeStartMs = 0L,
                rangeEndMs = totalMs
            )
            boundaries = vadBounds
            snappedCount = vadSnapped
        } else {
            detectedPauseCount = 0
            snappedCount = 0
            boundaries = LongArray(beats.size + 1)
            var cursor = 0L
            boundaries[0] = 0L
            beats.forEachIndexed { idx, beat ->
                val wordCount = beat.text.split(Regex("\\s+")).count { it.isNotBlank() }
                val durMs = (1_800L + wordCount * 280L).coerceIn(2_200L, 5_600L)
                cursor += durMs
                boundaries[idx + 1] = cursor
            }
            totalMs = cursor.coerceAtLeast(2_000L)
        }

        // Group contiguous beats sharing the same scene_id so backgrounds stay strictly locked per scene
        data class IndexedBeat(val globalIdx: Int, val beat: OpenRouterDirectorService.DirectedBeat)
        val groupedScenes = mutableListOf<MutableList<IndexedBeat>>()
        beats.forEachIndexed { idx, beat ->
            val currentGroup = groupedScenes.lastOrNull()
            if (currentGroup != null && currentGroup.first().beat.sceneId == beat.sceneId) {
                currentGroup.add(IndexedBeat(idx, beat))
            } else {
                groupedScenes.add(mutableListOf(IndexedBeat(idx, beat)))
            }
        }

        val comedyScenes = groupedScenes.mapIndexed { sIdx, group ->
            val anchor = group.first().beat
            val leftCharId = anchor.leftCharacterId
            val rightCharId = if (!anchor.rightCharacterId.equals(leftCharId, ignoreCase = true)) {
                anchor.rightCharacterId
            } else {
                pickDistinctCoStar(leftCharId)
            }
            val extraSpeakers = group.map { it.beat.activeSpeakerId }
                .distinct()
                .filter { !it.equals(leftCharId, true) && !it.equals(rightCharId, true) }

            val placements = buildList {
                add(
                    SceneCharacterPlacement(
                        characterId = leftCharId,
                        xNorm = if (extraSpeakers.isNotEmpty()) 0.23f else 0.27f,
                        facingRight = true,
                        propId = null
                    )
                )
                add(
                    SceneCharacterPlacement(
                        characterId = rightCharId,
                        xNorm = if (extraSpeakers.isNotEmpty()) 0.77f else 0.73f,
                        facingRight = false,
                        propId = null
                    )
                )
                extraSpeakers.take(2).forEachIndexed { extraIdx, extraId ->
                    add(
                        SceneCharacterPlacement(
                            characterId = extraId,
                            xNorm = if (extraIdx == 0) 0.50f else 0.39f,
                            facingRight = extraIdx % 2 == 0,
                            propId = null
                        )
                    )
                }
            }

            val dialogueLines = group.mapIndexed { lIdx, (gIdx, beat) ->
                val startMs = boundaries[gIdx]
                val endMs = boundaries[gIdx + 1].coerceAtLeast(startMs + 250L)
                val isLeft = beat.activeSpeakerId.equals(leftCharId, ignoreCase = true)
                val listenerId = if (isLeft) rightCharId else leftCharId

                DialogueLine(
                    id = "or_s${sIdx + 1}_l${lIdx + 1}",
                    speakerId = beat.activeSpeakerId,
                    text = beat.text,
                    emotion = beat.emotion,
                    action = beat.action,
                    propId = beat.propId,
                    pauseBeforeMs = 0L,
                    durationMs = (endMs - startMs).coerceAtLeast(250L),
                    startSec = startMs / 1000f,
                    endSec = endMs / 1000f,
                    cameraCue = beat.cameraCue,
                    explicitSfx = beat.explicitSfx,
                    explicitBwFreeze = false,
                    reactionTargetId = listenerId,
                    sfxId = beat.sfxId
                )
            }

            val sceneStartSec = dialogueLines.first().startSec
            val sceneEndSec = dialogueLines.last().endSec
            val bgLabel = AssetRegistry.backgrounds.firstOrNull { it.id == anchor.backgroundId }?.name
                ?: anchor.backgroundId
            val weather = when (anchor.lighting) {
                LightingMode.RAIN -> "rain"
                LightingMode.NIGHT -> "fireflies"
                else -> "none"
            }

            ComedyScene(
                sceneId = "or_scene_${sIdx + 1}",
                title = "Scene ${sIdx + 1}: $bgLabel (${formatClock(sceneStartSec)}–${formatClock(sceneEndSec)})",
                backgroundId = anchor.backgroundId,
                lighting = anchor.lighting,
                weatherEffect = weather,
                ambientSfxId = if (anchor.lighting == LightingMode.NIGHT) "crickets" else "village_birds",
                startSec = sceneStartSec,
                endSec = sceneEndSec,
                backgroundLocked = true,
                charactersPresent = placements,
                dialogueLines = dialogueLines
            )
        }

        val leadId = comedyScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
        val coStarId = comedyScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"
        val baseTitle = track?.fileName?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.ifBlank { null }
            ?: "OpenRouter Directed Episode"
        val durMinutes = (totalMs / 60_000L).toInt().coerceAtLeast(1)
        val totalTagCount = beats.count { it.propId != null } + beats.count { it.sfxId != null }

        val episode = ComedyEpisode(
            episodeId = "ep_openrouter_${System.currentTimeMillis()}",
            title = baseTitle,
            subtitle = "OpenRouter AI ($modelUsed) • ${comedyScenes.size} Locked Scenes",
            synopsis = "Directed via OpenRouter ($modelUsed) with ${comedyScenes.size} locked scenes and ${beats.size} Panchayat-style comedy dialogues.",
            targetDurationMinutes = durMinutes,
            scenes = comedyScenes,
            youtubeMetadata = YouTubeMetadata(
                title = "$baseTitle 😂 | Panchayat Style 2D Village Comedy",
                description = "Directed with OpenRouter AI in GramToon Studio!\n\n#IndianComedy #PanchayatStyle #VillageCartoon #GramToonStudio",
                tags = listOf(
                    "Indian village comedy",
                    "Panchayat style animation",
                    "2D cartoon Hindi",
                    "GramToon Studio",
                    "OpenRouter AI Director"
                ),
                thumbnailHookText = baseTitle.uppercase().take(28),
                thumbnailSubtext = "OPENROUTER DIRECTED • ${comedyScenes.size} SCENES",
                leadCharacterId = leadId,
                coStarCharacterId = coStarId
            )
        )

        return AlignedBuildResult(
            episode = episode,
            sceneCount = comedyScenes.size,
            lineCount = beats.size,
            inlineTagCount = totalTagCount,
            detectedPauseCount = detectedPauseCount,
            snappedBoundaryCount = snappedCount,
            totalDurationMs = totalMs
        )
    }

    private fun formatClock(sec: Float): String {
        val total = sec.toLong().coerceAtLeast(0L)
        return String.format("%02d:%02d", total / 60L, total % 60L)
    }
}
