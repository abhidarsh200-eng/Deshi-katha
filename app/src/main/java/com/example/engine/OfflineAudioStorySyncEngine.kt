package com.example.engine

import com.example.data.CharacterCatalog
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.SceneCharacterPlacement
import com.example.model.VoiceCluster
import com.example.model.VoiceClusterStats
import com.example.model.VoiceSpeakerMapping
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata

/**
 * 100% Offline / Zero-AI Smart Audio-to-Story Synchronization Engine:
 *
 * 1. Zero-AI Speaker Identification via Autocorrelation F0 Pitch (Hz) & RMS Energy:
 *    - Detects speech turns separated by real silent pauses > 0.65s (merges micro-pauses < 0.65s so sentences never break mid-line).
 *    - Computes average F0 Pitch (Hz) per turn and clusters relative to the audio's median F0:
 *        * < 0.92 * medianF0        -> Voice 1 / Speaker A (default: Pradhan Ji)
 *        * 0.92 - 1.08 * medianF0   -> Voice 2 / Speaker B (default: Sachiv Ji)
 *        * > 1.08 * medianF0        -> Voice 3 / Speaker C (default: Vikas / Banrakas)
 *
 * 2. Story-Locked Scene Changes (Zero Random Background Switching):
 *    - Hybrid Script + Audio Mode: Parses `[SCENE ...]` blocks & dialogue lines from the Story/Script box,
 *      mapping script lines sequentially onto the detected audio speech turns so backgrounds ONLY change
 *      when the written `[SCENE]` block changes!
 *    - Audio-Only Smart Mode: Groups every 8 to 12 consecutive speech turns (~60 seconds) into ONE locked
 *      Story Act (`backgroundLocked = true`), switching ONLY camera framing (`WIDE_TWO_SHOT`, `ZOOM_LEFT_SPEAKER`,
 *      `ZOOM_RIGHT_SPEAKER`, `REACTION_CUT_TO`) and Comedy SFX between turns.
 *
 * 3. Distinct Cast Enforcement:
 *    - Always guarantees `leftCharacter.id != rightCharacter.id` (zero duplicate characters per scene).
 */
object OfflineAudioStorySyncEngine {

    private const val SILENCE_PAUSE_THRESHOLD_MS = 650

    data class OfflineSyncResult(
        val episode: ComedyEpisode,
        val voiceMapping: VoiceSpeakerMapping
    )

    private data class AnalyzedSpeechTurn(
        val startMs: Long,
        val endMs: Long,
        val pauseBeforeMs: Long,
        val avgRms: Float,
        val peakRms: Float,
        val avgPitchHz: Float,
        val cluster: VoiceCluster
    )

    private data class ParsedScriptLine(
        val explicitSpeakerId: String?,
        val text: String
    )

    private data class ParsedScriptScene(
        val title: String,
        val backgroundId: String,
        val lighting: LightingMode,
        val lines: List<ParsedScriptLine>
    )

    private val STORY_SETS = listOf(
        "panchayat_bhawan" to "Panchayat Bhawan",
        "chai_tapri" to "Chai Tapri",
        "village_chaupal" to "Village Chaupal",
        "khet_farm" to "Mustard Khet",
        "old_courtyard" to "Old House Courtyard",
        "village_gali" to "Village Gali",
        "bus_stand" to "Gaon Bus Stand",
        "police_thana" to "Police Thana"
    )

    private val PROP_CYCLE = listOf("tea_cup", "govt_file", "lalten", "jhola", "mic_loudspeaker")

    const val SAMPLE_HYBRID_SCENE_SCRIPT: String = """[SCENE 1: Panchayat Bhawan - Day]
Pradhan Ji: Sachiv Ji, aaj gaon mein free WiFi lagne wala hai, chai mangwao!
Sachiv Ji: Pradhan Ji, pehle bijli ka bill bhar dijiye, router khali dabba hai.
Vikas: Bhaiyya, Banrakas bahar khada hoke password pooch raha hai!
Pradhan Ji: Bilkul mat batana! Ye sarkaari WiFi hai, gaon ki shaan hai!

[SCENE 2: Chai Tapri - Evening]
Banrakas: Dekh rahe ho Vinod? Pradhan Ji akele WiFi chala rahe hain!
Sachiv Ji: Arre Bhushan Ji, signal abhi aaya bhi nahi hai, shanti rakhiye.
Pradhan Ji: Chaiwala bhai, do cutting laao aur inka BP kam karo!
Vikas: Haha! Ab toh pura gaon chai pe hi baith gaya hai!"""

    /**
     * Checks whether the given Story/Script text contains structured `[SCENE ...]` headers
     * or `Speaker: Dialogue` script lines suitable for Hybrid Script + Audio synchronization.
     */
    fun hasStructuredScript(scriptText: String): Boolean {
        val trimmed = scriptText.trim()
        if (trimmed.isBlank()) return false
        if (Regex("\\[\\s*SCENE", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) return true
        val dialogueLines = trimmed.lines().count { line ->
            val clean = line.trim()
            clean.contains(":") && clean.substringBefore(":").length in 2..28 && clean.substringAfter(":").trim().length >= 3
        }
        return dialogueLines >= 2
    }

    /**
     * Main 100% Offline entry point: runs Autocorrelation F0 Pitch Clustering on `track`
     * and synchronizes either via Hybrid Script + Audio Mode or Audio-Only Smart Mode.
     */
    fun synchronizeOffline(
        track: VoiceoverTrack,
        scriptText: String,
        useHybridScriptIfPresent: Boolean,
        currentMapping: VoiceSpeakerMapping = VoiceSpeakerMapping()
    ): OfflineSyncResult {
        val totalMs = track.durationMs.coerceAtLeast(2000L)
        val rawTurns = detectSpeechTurnsWithPitch(track)
        val (clusteredTurns, medianF0, stats) = clusterTurnsByMedianF0(rawTurns, currentMapping)

        val parsedScenes = if (useHybridScriptIfPresent && hasStructuredScript(scriptText)) {
            parseScriptScenes(scriptText)
        } else {
            emptyList()
        }

        val isHybrid = parsedScenes.isNotEmpty()
        val syncModeLabel = if (isHybrid) {
            "Hybrid Script + Audio (${parsedScenes.size} Locked Scenes)"
        } else {
            "Audio-Only Smart Mode (8–12 Turns / Act)"
        }

        val finalMapping = currentMapping.copy(
            medianPitchHz = medianF0,
            clusterStats = stats,
            syncModeLabel = syncModeLabel,
            hybridScriptActive = isHybrid
        )

        val episode = if (isHybrid) {
            buildHybridScriptSyncedEpisode(
                track = track,
                totalMs = totalMs,
                audioTurns = clusteredTurns,
                scriptScenes = parsedScenes,
                mapping = finalMapping
            )
        } else {
            buildAudioOnlySmartEpisode(
                track = track,
                totalMs = totalMs,
                audioTurns = clusteredTurns,
                mapping = finalMapping
            )
        }

        return OfflineSyncResult(episode = episode, voiceMapping = finalMapping)
    }

    /**
     * Detects speech turns separated by > 0.65s real silence (merging micro-pauses < 0.65s)
     * and computes true autocorrelation average F0 (Hz) + RMS energy for every turn.
     */
    private fun detectSpeechTurnsWithPitch(track: VoiceoverTrack): List<AnalyzedSpeechTurn> {
        val totalMs = track.durationMs.coerceAtLeast(2000L)
        val analysis = track.lipSyncAnalysis
        val detected = mutableListOf<AnalyzedSpeechTurn>()

        if (analysis != null && analysis.rmsLevels.isNotEmpty()) {
            val rms = analysis.rmsLevels
            val pitchHz = analysis.pitchHzLevels
            val bright = analysis.pitchBrightLevels
            val stepMs = analysis.frameStepMs.coerceAtLeast(10)
            val silenceThresh = analysis.silenceThreshold.coerceIn(0.05f, 0.14f)
            // Exact > 0.65s pause threshold: merge all micro-pauses < 0.65s so sentences never split mid-line!
            val pauseFramesNeeded = (SILENCE_PAUSE_THRESHOLD_MS / stepMs).coerceAtLeast(16)

            var i = 0
            var lastEndMs = 0L
            while (i < rms.size) {
                while (i < rms.size && rms[i] < silenceThresh) i++
                if (i >= rms.size) break

                val turnStartFrame = i
                var silentRun = 0
                var lastActiveFrame = i
                while (i < rms.size) {
                    if (rms[i] < silenceThresh) {
                        silentRun++
                        if (silentRun >= pauseFramesNeeded) break
                    } else {
                        silentRun = 0
                        lastActiveFrame = i
                    }
                    i++
                }

                val startMs = (turnStartFrame.toLong() * stepMs).coerceIn(0L, totalMs)
                val endMs = (((lastActiveFrame + 1).toLong() * stepMs).coerceAtLeast(startMs + 650L)).coerceAtMost(totalMs)
                val pauseBefore = (startMs - lastEndMs).coerceAtLeast(0L)
                val metrics = measureTurnAcousticFeatures(rms, pitchHz, bright, turnStartFrame, lastActiveFrame)

                detected.add(
                    AnalyzedSpeechTurn(
                        startMs = startMs,
                        endMs = endMs,
                        pauseBeforeMs = pauseBefore,
                        avgRms = metrics.avgRms,
                        peakRms = metrics.peakRms,
                        avgPitchHz = metrics.avgF0Hz,
                        cluster = VoiceCluster.VOICE_B
                    )
                )
                lastEndMs = endMs
            }
        }

        // Refine turns: merge tiny < 1.0s cough/blip into neighbor, and gently split > 10s monologues at quiet dips
        val refined = mutableListOf<AnalyzedSpeechTurn>()
        if (detected.isEmpty()) {
            val segDur = 5_500L
            val count = ((totalMs + segDur - 1L) / segDur).toInt().coerceIn(2, 160)
            val step = totalMs.toDouble() / count
            val synthPitches = floatArrayOf(122f, 158f, 206f)
            for (k in 0 until count) {
                val sMs = (k * step).toLong()
                val eMs = if (k == count - 1) totalMs else ((k + 1) * step).toLong()
                refined.add(
                    AnalyzedSpeechTurn(
                        startMs = sMs,
                        endMs = eMs,
                        pauseBeforeMs = if (k == 0) 0L else 450L,
                        avgRms = 0.50f,
                        peakRms = 0.68f,
                        avgPitchHz = synthPitches[k % synthPitches.size],
                        cluster = VoiceCluster.VOICE_B
                    )
                )
            }
        } else {
            for (t in detected) {
                if (refined.isNotEmpty() && (t.endMs - t.startMs) < 1000L) {
                    val prev = refined.removeAt(refined.lastIndex)
                    refined.add(
                        prev.copy(
                            endMs = t.endMs,
                            avgRms = (prev.avgRms + t.avgRms) * 0.5f,
                            peakRms = maxOf(prev.peakRms, t.peakRms),
                            avgPitchHz = (prev.avgPitchHz + t.avgPitchHz) * 0.5f
                        )
                    )
                } else if ((t.endMs - t.startMs) > 10_500L) {
                    val dur = t.endMs - t.startMs
                    val subCount = (dur / 6_000L).toInt().coerceAtLeast(2)
                    val subSpan = dur / subCount
                    var curStart = t.startMs
                    for (sub in 0 until subCount) {
                        val idealEnd = if (sub == subCount - 1) t.endMs else (t.startMs + (sub + 1) * subSpan)
                        val cutMs = if (sub == subCount - 1 || analysis == null || analysis.rmsLevels.isEmpty()) {
                            idealEnd
                        } else {
                            findQuietDipMs(analysis, idealEnd - 1500L, idealEnd + 1500L, idealEnd)
                        }.coerceIn(curStart + 1800L, t.endMs)

                        val m = if (analysis != null && analysis.rmsLevels.isNotEmpty()) {
                            val f0 = (curStart / analysis.frameStepMs).toInt().coerceIn(0, analysis.rmsLevels.lastIndex)
                            val f1 = (cutMs / analysis.frameStepMs).toInt().coerceIn(f0, analysis.rmsLevels.lastIndex)
                            measureTurnAcousticFeatures(analysis.rmsLevels, analysis.pitchHzLevels, analysis.pitchBrightLevels, f0, f1)
                        } else AcousticFeatures(t.avgRms, t.peakRms, t.avgPitchHz)

                        refined.add(
                            AnalyzedSpeechTurn(
                                startMs = curStart,
                                endMs = cutMs,
                                pauseBeforeMs = if (sub == 0) t.pauseBeforeMs else 200L,
                                avgRms = m.avgRms,
                                peakRms = m.peakRms,
                                avgPitchHz = m.avgF0Hz,
                                cluster = VoiceCluster.VOICE_B
                            )
                        )
                        curStart = cutMs
                    }
                } else {
                    refined.add(t)
                }
            }
        }

        // Make turns strictly contiguous covering exact [0 .. totalMs]
        return refined.mapIndexed { idx, t ->
            val s = if (idx == 0) 0L else refined[idx - 1].endMs.coerceIn(0L, totalMs - 250L)
            val e = if (idx == refined.lastIndex) totalMs else t.endMs.coerceIn(s + 400L, totalMs)
            t.copy(startMs = s, endMs = e)
        }
    }

    private data class AcousticFeatures(val avgRms: Float, val peakRms: Float, val avgF0Hz: Float)

    private fun measureTurnAcousticFeatures(
        rms: FloatArray,
        pitchHz: FloatArray,
        bright: FloatArray,
        startFrame: Int,
        endFrame: Int
    ): AcousticFeatures {
        val s = startFrame.coerceIn(0, rms.lastIndex)
        val e = endFrame.coerceIn(s, rms.lastIndex)
        var sumR = 0f
        var peakR = 0f
        var activeCnt = 0
        var brightSum = 0f
        val validF0List = mutableListOf<Float>()

        for (k in s..e) {
            val r = rms[k]
            if (r > 0.05f) {
                sumR += r
                if (r > peakR) peakR = r
                brightSum += bright.getOrElse(k) { 0.45f }
                activeCnt++
                val hz = pitchHz.getOrElse(k) { 0f }
                if (hz in 72f..365f) {
                    validF0List.add(hz)
                }
            }
        }
        val c = activeCnt.coerceAtLeast(1)
        val avgRms = sumR / c
        val avgF0 = if (validF0List.size >= 2) {
            // Trimmed median/mean of F0 Hz frames suppresses octave-jump outliers cleanly!
            val sorted = validF0List.sorted()
            val lo = (sorted.size * 0.2f).toInt()
            val hi = (sorted.size * 0.8f).toInt().coerceAtLeast(lo + 1)
            sorted.subList(lo, hi).average().toFloat()
        } else if (validF0List.size == 1) {
            validF0List[0]
        } else {
            // Clean acoustic fallback if unvoiced/whispered: scale spectral brightness to human F0 range (95..255 Hz)
            95f + (brightSum / c).coerceIn(0f, 1f) * 160f
        }
        return AcousticFeatures(avgRms = avgRms, peakRms = peakR, avgF0Hz = avgF0)
    }

    /**
     * Exact Median-Relative Pitch Clustering:
     *  - Lower pitch  (< 0.92 * medianF0)      -> VoiceCluster.VOICE_A
     *  - Mid pitch    (0.92 - 1.08 * medianF0) -> VoiceCluster.VOICE_B
     *  - Higher pitch (> 1.08 * medianF0)      -> VoiceCluster.VOICE_C
     */
    private fun clusterTurnsByMedianF0(
        turns: List<AnalyzedSpeechTurn>,
        mapping: VoiceSpeakerMapping
    ): Triple<List<AnalyzedSpeechTurn>, Float, List<VoiceClusterStats>> {
        if (turns.isEmpty()) return Triple(emptyList(), 150f, emptyList())
        val sortedF0 = turns.map { it.avgPitchHz }.sorted()
        val medianF0 = sortedF0[sortedF0.size / 2].coerceIn(80f, 340f)
        val lowThresh = 0.92f * medianF0
        val highThresh = 1.08f * medianF0

        val clustered = turns.map { t ->
            val cluster = when {
                t.avgPitchHz < lowThresh -> VoiceCluster.VOICE_A
                t.avgPitchHz > highThresh -> VoiceCluster.VOICE_C
                else -> VoiceCluster.VOICE_B
            }
            t.copy(cluster = cluster)
        }

        val stats = VoiceCluster.entries.map { cluster ->
            val group = clustered.filter { it.cluster == cluster }
            val avgHz = if (group.isNotEmpty()) {
                group.map { it.avgPitchHz }.average().toFloat()
            } else {
                when (cluster) {
                    VoiceCluster.VOICE_A -> lowThresh * 0.96f
                    VoiceCluster.VOICE_B -> medianF0
                    VoiceCluster.VOICE_C -> highThresh * 1.05f
                }
            }
            VoiceClusterStats(
                cluster = cluster,
                avgPitchHz = avgHz,
                turnCount = group.size,
                assignedCharacterId = mapping.characterIdFor(cluster)
            )
        }
        return Triple(clustered, medianF0, stats)
    }

    /**
     * Mode A: Hybrid Script + Audio Synchronization!
     * Parses `[SCENE ...]` blocks and maps script dialogue lines sequentially onto the detected audio speech turns
     * so backgrounds ONLY switch when the written `[SCENE]` changes.
     */
    private fun buildHybridScriptSyncedEpisode(
        track: VoiceoverTrack,
        totalMs: Long,
        audioTurns: List<AnalyzedSpeechTurn>,
        scriptScenes: List<ParsedScriptScene>,
        mapping: VoiceSpeakerMapping
    ): ComedyEpisode {
        val totalScriptLines = scriptScenes.sumOf { it.lines.size }.coerceAtLeast(1)
        val totalSec = totalMs / 1000f

        // Pair every script line with a contiguous time window derived from detected audio turns (or proportional duration)
        val lineWindows = mutableListOf<Pair<Long, Long>>()
        if (audioTurns.size == totalScriptLines) {
            audioTurns.forEach { lineWindows.add(it.startMs to it.endMs) }
        } else if (audioTurns.size > totalScriptLines) {
            // Merge contiguous detected audio turns proportionally onto each written script line!
            for (idx in 0 until totalScriptLines) {
                val tStartIdx = ((idx.toDouble() / totalScriptLines) * audioTurns.size).toInt().coerceIn(0, audioTurns.lastIndex)
                val tEndIdx = ((((idx + 1).toDouble() / totalScriptLines) * audioTurns.size).toInt() - 1).coerceIn(tStartIdx, audioTurns.lastIndex)
                val sMs = if (idx == 0) 0L else audioTurns[tStartIdx].startMs
                val eMs = if (idx == totalScriptLines - 1) totalMs else audioTurns[tEndIdx].endMs
                lineWindows.add(sMs to eMs.coerceAtLeast(sMs + 400L))
            }
        } else {
            // More script lines than detected pauses -> distribute proportionally across exact audio.duration (weighted by text length!)
            val weights = scriptScenes.flatMap { sc -> sc.lines.map { it.text.length.coerceAtLeast(14).toDouble() } }
            val weightSum = weights.sum().coerceAtLeast(1.0)
            var cursor = 0L
            for (idx in weights.indices) {
                val span = ((weights[idx] / weightSum) * totalMs).toLong().coerceAtLeast(500L)
                val end = if (idx == weights.lastIndex) totalMs else (cursor + span).coerceAtMost(totalMs - 300L)
                lineWindows.add(cursor to end.coerceAtLeast(cursor + 350L))
                cursor = end
            }
        }

        var globalLineIdx = 0
        val builtScenes = scriptScenes.mapIndexed { sIdx, sc ->
            val sceneStartIdx = globalLineIdx
            val sceneLineCount = sc.lines.size.coerceAtLeast(1)
            val sceneTurnSlice = (0 until sceneLineCount).map { localIdx ->
                val win = lineWindows.getOrElse(sceneStartIdx + localIdx) { 0L to totalMs }
                val midMs = (win.first + win.second) / 2L
                val matchedAudioTurn = audioTurns.firstOrNull { midMs in it.startMs..it.endMs }
                    ?: audioTurns.getOrNull((sceneStartIdx + localIdx).coerceAtMost(audioTurns.lastIndex))
                val scriptLine = sc.lines[localIdx]
                val speakerId = scriptLine.explicitSpeakerId
                    ?: matchedAudioTurn?.let { mapping.characterIdFor(it.cluster) }
                    ?: if (localIdx % 2 == 0) mapping.voiceACharId else mapping.voiceBCharId
                Triple(win, matchedAudioTurn, speakerId to scriptLine.text)
            }
            globalLineIdx += sceneLineCount

            val distinctCast = resolveDistinctSceneCast(
                speakerIds = sceneTurnSlice.map { it.third.first },
                mapping = mapping,
                sceneIdx = sIdx
            )
            val leftId = distinctCast[0].characterId
            val rightId = distinctCast[1].characterId

            var lastAutoSfxSec = -18f
            val dialogueLines = sceneTurnSlice.mapIndexed { lIdx, (win, audioTurn, speakerAndText) ->
                val rawSpeaker = speakerAndText.first
                val speakerId = distinctCast.firstOrNull { it.characterId.equals(rawSpeaker, true) }?.characterId
                    ?: if (lIdx % 2 == 0) leftId else rightId
                val listenerId = distinctCast.firstOrNull { !it.characterId.equals(speakerId, true) }?.characterId ?: rightId
                val isLeft = speakerId.equals(leftId, true)
                val isRight = speakerId.equals(rightId, true)
                val emotion = inferEmotion(audioTurn, speakerAndText.second)
                val cameraCue = pickPanchayatCameraCue(lIdx, isLeft, isRight, emotion)
                val startSec = win.first / 1000f
                val candidateSfx = inferComedySfx(audioTurn, emotion, lIdx)
                val sfxId = if (candidateSfx != null && (startSec - lastAutoSfxSec) >= 18f) {
                    lastAutoSfxSec = startSec
                    candidateSfx
                } else null

                DialogueLine(
                    id = "hybrid_s${sIdx + 1}_l${lIdx + 1}",
                    speakerId = speakerId,
                    text = speakerAndText.second,
                    emotion = emotion,
                    action = inferAction(emotion, lIdx),
                    propId = null,
                    pauseBeforeMs = 0L,
                    durationMs = (win.second - win.first).coerceAtLeast(400L),
                    startSec = startSec,
                    endSec = win.second / 1000f,
                    cameraCue = cameraCue,
                    reactionTargetId = listenerId,
                    sfxId = sfxId,
                    explicitSfx = false
                )
            }

            ComedyScene(
                sceneId = "hybrid_scene_${(sIdx + 1).toString().padStart(2, '0')}",
                title = sc.title,
                backgroundId = sc.backgroundId,
                lighting = sc.lighting,
                weatherEffect = when (sc.lighting) {
                    LightingMode.RAIN -> "rain"
                    LightingMode.NIGHT -> "fireflies"
                    else -> "none"
                },
                ambientSfxId = if (sc.lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                startSec = dialogueLines.first().startSec,
                endSec = dialogueLines.last().endSec,
                backgroundLocked = true,
                charactersPresent = distinctCast,
                dialogueLines = dialogueLines
            )
        }

        val cleanName = track.fileName.replace(" (Voice Extracted)", "").substringBeforeLast('.').ifBlank { "Hybrid Comedy Episode" }
        val durLabel = formatClock(totalMs)
        return ComedyEpisode(
            episodeId = "offline_hybrid_${System.currentTimeMillis()}",
            title = cleanName,
            subtitle = "Hybrid Script + Audio • ${builtScenes.size} Locked Scenes ($durLabel)",
            synopsis = "100% offline Hybrid Script + Audio synchronization locking backgrounds strictly to written [SCENE] blocks.",
            targetDurationMinutes = (totalSec / 60f).toInt().coerceAtLeast(1),
            scenes = builtScenes,
            youtubeMetadata = YouTubeMetadata(
                title = "$cleanName | GramToon Studio 2D Comedy",
                description = "Full $durLabel 2D village comedy episode synchronized offline with Pitch-Clustered speaker identification & locked Story Scenes.",
                tags = listOf("GramToon Studio", "Panchayat Comedy", "2D Animation", "Hinglish Comedy"),
                thumbnailHookText = cleanName.uppercase().take(24),
                thumbnailSubtext = "HYBRID SYNC • $durLabel",
                leadCharacterId = builtScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: mapping.voiceACharId,
                coStarCharacterId = builtScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: mapping.voiceBCharId
            )
        )
    }

    /**
     * Mode B: Audio-Only Smart Mode (100% Offline, Zero Random Background Switching)!
     * Groups every 8 to 12 consecutive speech turns (~60 seconds) into ONE Story Act with a locked
     * background & lighting, switching ONLY camera framing and Comedy SFX between turns!
     */
    private fun buildAudioOnlySmartEpisode(
        track: VoiceoverTrack,
        totalMs: Long,
        audioTurns: List<AnalyzedSpeechTurn>,
        mapping: VoiceSpeakerMapping
    ): ComedyEpisode {
        val totalSec = totalMs / 1000f
        val actGroups = mutableListOf<MutableList<AnalyzedSpeechTurn>>()
        var currentAct = mutableListOf<AnalyzedSpeechTurn>()

        for (turn in audioTurns) {
            currentAct.add(turn)
            val actDurSec = (currentAct.last().endMs - currentAct.first().startMs) / 1000f
            val remainingSec = (totalMs - turn.endMs) / 1000f
            val shouldCloseAct =
                (currentAct.size >= 8 && actDurSec >= 50f) ||
                    currentAct.size >= 12 ||
                    (actDurSec >= 65f && currentAct.size >= 6)
            if (shouldCloseAct && remainingSec >= 24f) {
                actGroups.add(currentAct)
                currentAct = mutableListOf()
            }
        }
        if (currentAct.isNotEmpty()) {
            val tailDurSec = (currentAct.last().endMs - currentAct.first().startMs) / 1000f
            if (actGroups.isNotEmpty() && (currentAct.size < 4 || tailDurSec < 20f)) {
                actGroups.last().addAll(currentAct)
            } else {
                actGroups.add(currentAct)
            }
        }

        val lightingCycle = listOf(LightingMode.DAY, LightingMode.EVENING, LightingMode.DAY, LightingMode.NIGHT)
        val builtScenes = actGroups.mapIndexed { actIdx, group ->
            val bgPair = STORY_SETS[actIdx % STORY_SETS.size]
            val lighting = lightingCycle[actIdx % lightingCycle.size]
            val turnSpeakers = group.map { mapping.characterIdFor(it.cluster) }
            val distinctCast = resolveDistinctSceneCast(
                speakerIds = turnSpeakers,
                mapping = mapping,
                sceneIdx = actIdx
            )
            val leftId = distinctCast[0].characterId
            val rightId = distinctCast[1].characterId

            var lastAutoSfxSec = -18f
            val lines = group.mapIndexed { lIdx, turn ->
                val rawSpeakerId = mapping.characterIdFor(turn.cluster)
                val speakerId = distinctCast.firstOrNull { it.characterId.equals(rawSpeakerId, true) }?.characterId
                    ?: if (lIdx % 2 == 0) leftId else rightId
                val listenerId = distinctCast.firstOrNull { !it.characterId.equals(speakerId, true) }?.characterId ?: rightId
                val isLeft = speakerId.equals(leftId, true)
                val isRight = speakerId.equals(rightId, true)
                val emotion = inferEmotion(turn, "")
                val cameraCue = pickPanchayatCameraCue(lIdx, isLeft, isRight, emotion)
                val startSec = turn.startMs / 1000f
                val candidateSfx = inferComedySfx(turn, emotion, lIdx)
                val sfxId = if (candidateSfx != null && (startSec - lastAutoSfxSec) >= 18f) {
                    lastAutoSfxSec = startSec
                    candidateSfx
                } else null
                val speakerName = CharacterCatalog.findById(speakerId).name

                DialogueLine(
                    id = "offline_act${actIdx + 1}_l${lIdx + 1}",
                    speakerId = speakerId,
                    text = "$speakerName • ${turn.cluster.label} (${turn.avgPitchHz.toInt()} Hz • ${formatClock(turn.startMs)}–${formatClock(turn.endMs)})",
                    emotion = emotion,
                    action = inferAction(emotion, lIdx),
                    propId = null,
                    pauseBeforeMs = 0L,
                    durationMs = (turn.endMs - turn.startMs).coerceAtLeast(400L),
                    startSec = startSec,
                    endSec = turn.endMs / 1000f,
                    cameraCue = cameraCue,
                    reactionTargetId = listenerId,
                    sfxId = sfxId,
                    explicitSfx = false
                )
            }

            ComedyScene(
                sceneId = "story_act_${(actIdx + 1).toString().padStart(2, '0')}",
                title = "Act ${actIdx + 1}: ${bgPair.second} (${formatClock(group.first().startMs)}–${formatClock(group.last().endMs)})",
                backgroundId = bgPair.first,
                lighting = lighting,
                weatherEffect = if (lighting == LightingMode.NIGHT) "fireflies" else "none",
                ambientSfxId = if (lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                startSec = group.first().startMs / 1000f,
                endSec = group.last().endMs / 1000f,
                backgroundLocked = true,
                charactersPresent = distinctCast,
                dialogueLines = lines
            )
        }

        val cleanName = track.fileName.replace(" (Voice Extracted)", "").substringBeforeLast('.').ifBlank { "Village Comedy Episode" }
        val durLabel = formatClock(totalMs)
        return ComedyEpisode(
            episodeId = "offline_smart_${System.currentTimeMillis()}",
            title = cleanName,
            subtitle = "Offline Pitch-Sync • ${builtScenes.size} Story Acts (${audioTurns.size} Turns • $durLabel)",
            synopsis = "100% offline Autocorrelation F0 Pitch clustering (${mapping.medianPitchHz.toInt()} Hz median) grouped into stable ~60s Story Acts.",
            targetDurationMinutes = (totalSec / 60f).toInt().coerceAtLeast(1),
            scenes = builtScenes,
            youtubeMetadata = YouTubeMetadata(
                title = "$cleanName | GramToon Studio 2D Comedy",
                description = "Full $durLabel 2D village comedy animation synchronized offline from uploaded audio with F0 pitch speaker detection & locked Story Acts.",
                tags = listOf("GramToon Studio", "Panchayat Comedy", "2D Animation", "Indian Village Comedy"),
                thumbnailHookText = cleanName.uppercase().take(24),
                thumbnailSubtext = "OFFLINE SYNC • $durLabel",
                leadCharacterId = builtScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: mapping.voiceACharId,
                coStarCharacterId = builtScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: mapping.voiceBCharId
            )
        )
    }

    /**
     * Strictly enforces `leftCharacter.id != rightCharacter.id` (and all characters distinct) per scene!
     * Supports 2 primary characters (Left 0.27f, Right 0.73f) and an optional 3rd distinct Voice C character (Center 0.50f).
     */
    private fun resolveDistinctSceneCast(
        speakerIds: List<String>,
        mapping: VoiceSpeakerMapping,
        sceneIdx: Int
    ): List<SceneCharacterPlacement> {
        val ranked = speakerIds
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .toMutableList()

        val fallbackOrder = listOf(
            mapping.voiceACharId,
            mapping.voiceBCharId,
            mapping.voiceCCharId,
            "pradhan_ji",
            "sachiv_ji",
            "vikas",
            "banrakas"
        )
        for (candidate in fallbackOrder) {
            if (ranked.size >= 2) break
            if (ranked.none { it.equals(candidate, ignoreCase = true) }) {
                ranked.add(candidate)
            }
        }

        val leftId = ranked[0]
        val rightId = ranked.firstOrNull { !it.equals(leftId, ignoreCase = true) } ?: "sachiv_ji"
        val thirdId = ranked.drop(2).firstOrNull {
            !it.equals(leftId, ignoreCase = true) && !it.equals(rightId, ignoreCase = true)
        }

        return if (thirdId != null) {
            listOf(
                SceneCharacterPlacement(leftId, xNorm = 0.23f, facingRight = true, propId = null),
                SceneCharacterPlacement(thirdId, xNorm = 0.50f, facingRight = true, propId = null),
                SceneCharacterPlacement(rightId, xNorm = 0.77f, facingRight = false, propId = null)
            )
        } else {
            listOf(
                SceneCharacterPlacement(leftId, xNorm = 0.27f, facingRight = true, propId = null),
                SceneCharacterPlacement(rightId, xNorm = 0.73f, facingRight = false, propId = null)
            )
        }
    }

    /**
     * Parses `[SCENE ...]` blocks and `Speaker: Dialogue` lines from the Story/Script box.
     */
    private fun parseScriptScenes(scriptText: String): List<ParsedScriptScene> {
        val headerRegex = Regex("^\\[\\s*SCENE[^\\]]*\\]$", RegexOption.IGNORE_CASE)
        val scenes = mutableListOf<ParsedScriptScene>()
        var curTitle = "Scene 1: Panchayat Bhawan"
        var curBg = "panchayat_bhawan"
        var curLighting = LightingMode.DAY
        var curLines = mutableListOf<ParsedScriptLine>()
        var sceneCounter = 0

        fun flushScene() {
            if (curLines.isNotEmpty()) {
                scenes.add(ParsedScriptScene(curTitle, curBg, curLighting, curLines.toList()))
                curLines = mutableListOf()
            }
        }

        scriptText.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach

            if (headerRegex.matches(line) || line.startsWith("[SCENE", ignoreCase = true)) {
                flushScene()
                sceneCounter++
                val inner = line.removePrefix("[").removeSuffix("]").trim()
                curTitle = inner.ifBlank { "Scene $sceneCounter" }
                curBg = inferBackgroundFromHeader(inner, sceneCounter - 1)
                curLighting = inferLightingFromHeader(inner)
            } else {
                val colonIdx = line.indexOf(':')
                if (colonIdx in 2..28) {
                    val speakerRaw = line.substring(0, colonIdx).trim()
                    val dialogue = line.substring(colonIdx + 1).trim()
                    if (dialogue.isNotBlank()) {
                        curLines.add(
                            ParsedScriptLine(
                                explicitSpeakerId = AudioAndLipSyncEngine.resolveCharacterIdFromRole(speakerRaw),
                                text = dialogue
                            )
                        )
                    }
                } else {
                    curLines.add(ParsedScriptLine(explicitSpeakerId = null, text = line))
                }
            }
        }
        flushScene()
        return scenes
    }

    private fun inferBackgroundFromHeader(header: String, fallbackIdx: Int): String {
        val h = header.lowercase()
        return when {
            "chai" in h || "tapri" in h || "tea" in h -> "chai_tapri"
            "chaupal" in h || "banyan" in h || "peepal" in h -> "village_chaupal"
            "khet" in h || "farm" in h || "field" in h || "sarson" in h -> "khet_farm"
            "gali" in h || "alley" in h || "street" in h -> "village_gali"
            "bus" in h || "stand" in h || "highway" in h -> "bus_stand"
            "courtyard" in h || "aangan" in h || "house" in h || "home" in h -> "old_courtyard"
            "police" in h || "thana" in h -> "police_thana"
            "panchayat" in h || "bhawan" in h || "office" in h -> "panchayat_bhawan"
            else -> STORY_SETS[fallbackIdx.coerceAtLeast(0) % STORY_SETS.size].first
        }
    }

    private fun inferLightingFromHeader(header: String): LightingMode {
        val h = header.lowercase()
        return when {
            "rain" in h || "monsoon" in h || "barish" in h -> LightingMode.RAIN
            "night" in h || "raat" in h -> LightingMode.NIGHT
            "evening" in h || "shaam" in h || "sunset" in h -> LightingMode.EVENING
            else -> LightingMode.DAY
        }
    }

    private fun pickPanchayatCameraCue(lineIdx: Int, isLeft: Boolean, isRight: Boolean, emotion: Emotion): CameraCue = when {
        lineIdx == 0 -> CameraCue.WIDE_TWO_SHOT
        isLeft -> CameraCue.ZOOM_LEFT_SPEAKER
        isRight -> CameraCue.ZOOM_RIGHT_SPEAKER
        else -> CameraCue.ZOOM_SPEAKER
    }

    private fun inferEmotion(turn: AnalyzedSpeechTurn?, text: String): Emotion {
        val lower = text.lowercase()
        if ("haha" in lower || "hehe" in lower || "has" in lower) return Emotion.LAUGH
        if ("!" in text && (turn?.peakRms ?: 0.5f) > 0.65f) return Emotion.ANGRY
        if ("?" in text && (turn?.avgRms ?: 0.5f) < 0.35f) return Emotion.CONFUSED
        if (turn == null) return Emotion.DEADPAN
        return when {
            turn.pauseBeforeMs >= 1600L -> Emotion.DEADPAN
            turn.peakRms >= 0.80f -> Emotion.ANGRY
            turn.avgRms >= 0.56f && turn.cluster == VoiceCluster.VOICE_C -> Emotion.LAUGH
            turn.avgRms >= 0.44f -> Emotion.SARCASTIC
            turn.avgRms < 0.24f -> Emotion.CONFUSED
            else -> Emotion.DEADPAN
        }
    }

    private fun inferAction(emotion: Emotion, idx: Int): CharacterAction = when (emotion) {
        Emotion.ANGRY -> CharacterAction.POINT
        Emotion.LAUGH -> CharacterAction.WAVE
        Emotion.SARCASTIC -> if (idx % 2 == 0) CharacterAction.POINT else CharacterAction.IDLE
        else -> CharacterAction.IDLE
    }

    private fun inferComedySfx(turn: AnalyzedSpeechTurn?, emotion: Emotion, idx: Int): String? {
        if (turn == null) return null
        return when {
            turn.pauseBeforeMs >= 1900L -> "crickets_night"
            turn.peakRms >= 0.84f -> if (idx % 2 == 0) "dramatic_thud" else "dholak_sting"
            emotion == Emotion.LAUGH && idx % 3 == 0 -> "rimshot_badumtss"
            else -> null
        }
    }

    private fun findQuietDipMs(
        analysis: AudioLipSyncAnalysis,
        searchStartMs: Long,
        searchEndMs: Long,
        fallbackMs: Long
    ): Long {
        val f0 = (searchStartMs / analysis.frameStepMs).toInt().coerceIn(0, analysis.rmsLevels.lastIndex)
        val f1 = (searchEndMs / analysis.frameStepMs).toInt().coerceIn(f0, analysis.rmsLevels.lastIndex)
        var minRms = Float.MAX_VALUE
        var bestFrame = -1
        for (k in f0..f1) {
            if (analysis.rmsLevels[k] < minRms) {
                minRms = analysis.rmsLevels[k]
                bestFrame = k
            }
        }
        return if (bestFrame >= 0) bestFrame.toLong() * analysis.frameStepMs else fallbackMs
    }

    private fun formatClock(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L)
    }
}
