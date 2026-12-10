package com.example.engine

import android.content.Context
import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToLong

/**
 * Bridge between `panchayat_voice_gen.py` (free edge-tts Hindi voice generator)
 * and GramToon Studio:
 *  1. Imports `episode_timeline.json` with exact 1-to-1 `start_sec`, `end_sec`, `scene_id`,
 *     `bg`, `light`, `speaker`, and `text` locked to `episode_voice.mp3`.
 *  2. Strictly locks `bg` and `light` per `scene_id` (zero random mid-scene switching)
 *     and enforces `leftCharacter.id != rightCharacter.id`.
 *  3. Exports any GramToon episode or script into the exact `[SCENE N: bg | light]` +
 *     `Speaker: Dialogue` format ready to paste straight into `panchayat_voice_gen.py`.
 */
object EdgeTtsTimelineBridge {

    data class RawTimelineEntry(
        val index: Int,
        val sceneId: String,
        val bg: String,
        val light: String,
        val speaker: String,
        val text: String,
        val startSec: Float,
        val endSec: Float
    )

    data class ParsedTimelineResult(
        val episode: ComedyEpisode,
        val totalDurationSec: Float,
        val sceneCount: Int,
        val lineCount: Int,
        val distinctSpeakers: List<String>
    )

    private val PROP_CYCLE = listOf("tea_cup", "govt_file", "lalten", "jhola", "mic_loudspeaker")

    /**
     * Parses `episode_timeline.json` produced by `panchayat_voice_gen.py` into a locked
     * [ComedyEpisode] whose timestamps match the JSON 1-to-1.
     */
    fun parseEpisodeTimelineJson(
        rawJson: String,
        fileName: String,
        customRigs: List<CharacterRig> = emptyList(),
        voiceoverTrack: VoiceoverTrack? = null
    ): ParsedTimelineResult {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "Timeline JSON file is empty." }

        var declaredTotalSec = 0f
        val timelineArray: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> {
                val root = JSONObject(trimmed)
                declaredTotalSec = root.optDouble("total_duration", root.optDouble("totalDuration", 0.0)).toFloat()
                root.optJSONArray("timeline")
                    ?: root.optJSONArray("lines")
                    ?: root.optJSONArray("dialogue")
                    ?: throw IllegalArgumentException("Missing 'timeline' array in episode_timeline.json")
            }
        }

        val entries = mutableListOf<RawTimelineEntry>()
        var fallbackCursorSec = 0f
        for (i in 0 until timelineArray.length()) {
            val obj = timelineArray.optJSONObject(i) ?: continue
            val text = obj.optString("text", obj.optString("dialogue", "")).trim()
            val speaker = obj.optString("speaker", obj.optString("speaker_role", "Pradhan Ji")).trim()
                .ifBlank { "Pradhan Ji" }
            val sceneId = when {
                obj.has("scene_id") -> obj.opt("scene_id")?.toString()?.trim().orEmpty()
                obj.has("sceneId") -> obj.opt("sceneId")?.toString()?.trim().orEmpty()
                else -> "1"
            }.ifBlank { "1" }
            val bg = obj.optString("bg", obj.optString("background", obj.optString("background_id", "panchayat_bhawan")))
                .trim().ifBlank { "panchayat_bhawan" }
            val light = obj.optString("light", obj.optString("lighting", "day"))
                .trim().ifBlank { "day" }

            val rawStart = obj.optDouble("start_sec", obj.optDouble("startSec", fallbackCursorSec.toDouble())).toFloat()
            val rawEnd = obj.optDouble("end_sec", obj.optDouble("endSec", (rawStart + 3.0f).toDouble())).toFloat()
            val safeStart = rawStart.coerceAtLeast(0f)
            val safeEnd = if (rawEnd > safeStart + 0.05f) rawEnd else (safeStart + 2.5f)
            fallbackCursorSec = safeEnd

            entries.add(
                RawTimelineEntry(
                    index = obj.optInt("index", i + 1),
                    sceneId = sceneId,
                    bg = bg,
                    light = light,
                    speaker = speaker,
                    text = text.ifBlank { "$speaker..." },
                    startSec = safeStart,
                    endSec = safeEnd
                )
            )
        }

        require(entries.isNotEmpty()) { "No dialogue entries found in episode_timeline.json." }

        // Group consecutive entries with the SAME scene_id so bg & light NEVER change mid-scene!
        val groupedScenes = mutableListOf<MutableList<RawTimelineEntry>>()
        entries.forEach { entry ->
            val currentGroup = groupedScenes.lastOrNull()
            if (currentGroup != null && currentGroup.first().sceneId == entry.sceneId) {
                currentGroup.add(entry)
            } else {
                groupedScenes.add(mutableListOf(entry))
            }
        }

        val allSpeakersSeen = linkedSetOf<String>()
        val comedyScenes = groupedScenes.mapIndexed { sIdx, group ->
            val head = group.first()
            // Resolve every speaker in this scene to a canonical Phulera character ID first
            val resolvedSpeakers = group.map { entry ->
                val charId = resolveCharacterIdFromSpeakerName(entry.speaker, customRigs)
                allSpeakersSeen.add(CharacterCatalog.findById(charId, customRigs).name)
                charId
            }
            val uniqueInScene = resolvedSpeakers.distinct()

            val explicitRawBg = head.bg.trim().lowercase()
            val autoRoute = if (explicitRawBg.isBlank() || explicitRawBg == "panchayat_bhawan") {
                PhuleraLoreEngine.routeStoryLocationAndProps(
                    sceneTitle = head.sceneId,
                    rawBackgroundHint = head.bg,
                    dialogueTexts = group.map { it.text },
                    actorIds = uniqueInScene
                )
            } else null

            val bgId = autoRoute?.backgroundId ?: resolveBackgroundId(head.bg)
            val bgLabel = AssetRegistry.backgrounds.firstOrNull { it.id == bgId }?.name ?: bgId
            val baseLighting = resolveLightingMode(head.light)
            val lighting = if (baseLighting == LightingMode.DAY && autoRoute?.lightingOverride != null) {
                autoRoute.lightingOverride
            } else {
                baseLighting
            }
            val weather = when (lighting) {
                LightingMode.RAIN -> "rain"
                LightingMode.NIGHT -> "fireflies"
                else -> "none"
            }

            // Build distinct Left / Right (+ optional Center) cast — STRICTLY enforcing leftCharacter.id != rightCharacter.id!
            val leftCharId = uniqueInScene.firstOrNull() ?: "pradhan_ji"
            val rightCharId = uniqueInScene.firstOrNull { it != leftCharId }
                ?: pickDistinctCoStar(leftCharId)
            val extraSpeakers = uniqueInScene.filter { it != leftCharId && it != rightCharId }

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

            var lastAutoSfxSec = -18f
            val dialogueLines = group.mapIndexed { lIdx, entry ->
                val speakerId = resolvedSpeakers[lIdx]
                val isLeftSpeaker = speakerId == leftCharId
                val isRightSpeaker = speakerId == rightCharId
                val listenerId = if (isLeftSpeaker) rightCharId else leftCharId
                val emotion = inferEmotionFromDialogue(entry.text, lIdx)
                val action = when (emotion) {
                    Emotion.ANGRY -> CharacterAction.POINT
                    Emotion.LAUGH -> CharacterAction.WAVE
                    Emotion.SARCASTIC -> if (lIdx % 2 == 0) CharacterAction.POINT else CharacterAction.IDLE
                    else -> CharacterAction.IDLE
                }

                // Smooth cinematic framing: establishing wide on beat 0, then speaker focus & reaction cuts
                val cameraCue = when {
                    lIdx == 0 -> CameraCue.WIDE_TWO_SHOT
                    isLeftSpeaker -> CameraCue.ZOOM_LEFT_SPEAKER
                    isRightSpeaker -> CameraCue.ZOOM_RIGHT_SPEAKER
                    else -> CameraCue.ZOOM_SPEAKER
                }
                // Sparing Panchayat-style SFX: max 1 auto-SFX every 18 seconds on true punchlines
                val candidateSfx = when {
                    entry.text.contains("!") && emotion == Emotion.ANGRY -> "dholak_sting"
                    emotion == Emotion.LAUGH -> "rimshot_badumtss"
                    else -> null
                }
                val sfxId = if (candidateSfx != null && (entry.startSec - lastAutoSfxSec) >= 18f) {
                    lastAutoSfxSec = entry.startSec
                    candidateSfx
                } else null

                val durMs = ((entry.endSec - entry.startSec) * 1000f).roundToLong().coerceAtLeast(250L)
                DialogueLine(
                    id = "etts_s${sIdx + 1}_l${lIdx + 1}",
                    speakerId = speakerId,
                    text = entry.text,
                    emotion = emotion,
                    action = action,
                    propId = null,
                    pauseBeforeMs = 0L,
                    durationMs = durMs,
                    startSec = entry.startSec,
                    endSec = entry.endSec,
                    cameraCue = cameraCue,
                    reactionTargetId = listenerId,
                    sfxId = sfxId,
                    explicitSfx = false
                )
            }

            val sceneStart = group.first().startSec
            val sceneEnd = group.last().endSec
            ComedyScene(
                sceneId = "etts_scene_${head.sceneId}_${sIdx + 1}",
                title = "Scene ${sIdx + 1}: $bgLabel (${formatClock(sceneStart)}–${formatClock(sceneEnd)})",
                backgroundId = bgId,
                lighting = lighting,
                weatherEffect = weather,
                ambientSfxId = if (lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                startSec = sceneStart,
                endSec = sceneEnd,
                backgroundLocked = true,
                charactersPresent = placements,
                dialogueLines = dialogueLines
            )
        }

        val maxLineEndSec = entries.maxOfOrNull { it.endSec } ?: 0f
        val voiceSec = (voiceoverTrack?.durationMs ?: 0L) / 1000f
        val totalSec = maxOf(declaredTotalSec, maxLineEndSec, voiceSec).coerceAtLeast(2f)
        val cleanTitle = fileName
            .substringBeforeLast('.')
            .replace("_timeline", "", ignoreCase = true)
            .replace('_', ' ')
            .trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { "Edge-TTS Comedy Episode" }

        val firstLead = comedyScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
        val firstCoStar = comedyScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"

        val episode = ComedyEpisode(
            episodeId = "edge_tts_${System.currentTimeMillis()}",
            title = cleanTitle,
            subtitle = "edge-tts Timeline JSON • ${comedyScenes.size} Locked Scenes • ${entries.size} Lines (${formatClock(totalSec)})",
            synopsis = "Exact 1-to-1 timestamped animation imported from $fileName (${entries.size} dialogue lines across ${comedyScenes.size} locked scenes).",
            targetDurationMinutes = ((totalSec / 60f).toInt()).coerceAtLeast(1),
            scenes = comedyScenes,
            youtubeMetadata = YouTubeMetadata(
                title = "$cleanTitle | Panchayat-Style 2D Comedy | GramToon Studio",
                description = "Full 2D Indian village comedy episode synced 1-to-1 with edge-tts Hindi voiceover & exact timeline JSON.",
                tags = listOf("GramToon Studio", "Panchayat Comedy", "Hindi Cartoon", "2D Animation", "Village Comedy"),
                thumbnailHookText = cleanTitle.uppercase().take(24),
                thumbnailSubtext = "FULL ${formatClock(totalSec)} EPISODE",
                leadCharacterId = firstLead,
                coStarCharacterId = firstCoStar
            )
        )

        return ParsedTimelineResult(
            episode = episode,
            totalDurationSec = totalSec,
            sceneCount = comedyScenes.size,
            lineCount = entries.size,
            distinctSpeakers = allSpeakersSeen.toList()
        )
    }

    /**
     * Formats the current episode (or structured `[SCENE]` prompt) into the exact syntax
     * parsed by `panchayat_voice_gen.py`:
     *   [SCENE 1: panchayat_bhawan | day]
     *   Pradhan Ji: ...
     *   Sachiv Ji: ...
     */
    fun formatEpisodeForEdgeTts(
        episode: ComedyEpisode,
        customRigs: List<CharacterRig> = emptyList(),
        storyPrompt: String = ""
    ): String {
        val trimmedPrompt = storyPrompt.trim()
        // If user has written custom [SCENE ...] blocks directly in the script box and episode is still small/default,
        // normalize those blocks into exact `[SCENE N: bg | light]` syntax for panchayat_voice_gen.py!
        if (Regex("\\[\\s*SCENE\\s+\\d+", RegexOption.IGNORE_CASE).containsMatchIn(trimmedPrompt) &&
            trimmedPrompt.lines().count { it.contains(":") && !it.trim().startsWith("[") } >= 2 &&
            episode.scenes.size <= 3
        ) {
            return normalizeRawScriptForEdgeTts(trimmedPrompt)
        }

        if (episode.scenes.isEmpty()) {
            return normalizeRawScriptForEdgeTts(
                trimmedPrompt.ifBlank { OfflineAudioStorySyncEngine.SAMPLE_HYBRID_SCENE_SCRIPT }
            )
        }

        val sb = StringBuilder()
        episode.scenes.forEachIndexed { idx, scene ->
            val bgId = resolveBackgroundId(scene.backgroundId)
            val light = scene.lighting.name.lowercase()
            if (idx > 0) sb.append("\n")
            sb.append("[SCENE ${idx + 1}: $bgId | $light]\n")
            scene.dialogueLines.forEach { line ->
                val speakerName = CharacterCatalog.findById(line.speakerId, customRigs).name
                val cleanText = line.text.replace('\n', ' ').trim()
                if (cleanText.isNotEmpty()) {
                    sb.append("$speakerName: $cleanText\n")
                }
            }
        }
        return sb.toString().trim()
    }

    private fun normalizeRawScriptForEdgeTts(raw: String): String {
        val sb = StringBuilder()
        var sceneCounter = 0
        val sceneHeaderRegex = Regex("^\\[\\s*SCENE\\s*\\d*\\s*:?\\s*([^\\]]+)\\]$", RegexOption.IGNORE_CASE)

        raw.lines().forEach { original ->
            val line = original.trim()
            if (line.isEmpty()) return@forEach
            val match = sceneHeaderRegex.find(line)
            if (match != null) {
                sceneCounter++
                val body = match.groupValues[1].trim()
                val bgId = resolveBackgroundId(body)
                val light = resolveLightingMode(body).name.lowercase()
                if (sceneCounter > 1) sb.append("\n")
                sb.append("[SCENE $sceneCounter: $bgId | $light]\n")
            } else if (line.contains(":")) {
                if (sceneCounter == 0) {
                    sceneCounter = 1
                    sb.append("[SCENE 1: panchayat_bhawan | day]\n")
                }
                val speaker = line.substringBefore(":").trim()
                val text = line.substringAfter(":").trim()
                if (speaker.isNotEmpty() && text.isNotEmpty()) {
                    sb.append("$speaker: $text\n")
                }
            }
        }
        return sb.toString().trim()
    }

    /**
     * Saves the formatted edge-tts script as a `.txt` file ready to share or open on desktop/Termux.
     */
    fun saveEdgeTtsScriptFile(context: Context, scriptText: String, episodeTitle: String): File {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeTitle = episodeTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(28).ifBlank { "episode" }
        val outFile = File(exportsDir, "edge_tts_script_${safeTitle}.txt")
        outFile.writeText(scriptText, Charsets.UTF_8)
        return outFile
    }

    fun resolveBackgroundId(raw: String): String =
        ScriptEntityDetector.resolveBackgroundId(raw)

    fun resolveLightingMode(raw: String): LightingMode =
        ScriptEntityDetector.resolveLightingMode(raw)

    fun resolveCharacterIdFromSpeakerName(speaker: String, customRigs: List<CharacterRig>): String =
        ScriptEntityDetector.resolveCharacterId(speaker, customRigs)

    private fun pickDistinctCoStar(leftCharId: String): String {
        val candidates = listOf("sachiv_ji", "pradhan_ji", "vikas", "banrakas", "manju_devi", "rinki_ji")
        return candidates.firstOrNull { it != leftCharId } ?: "sachiv_ji"
    }

    private fun inferEmotionFromDialogue(text: String, lineIdx: Int): Emotion {
        val lower = text.lowercase()
        return when {
            lower.contains("kya?!") || lower.contains("arre baap re") || lower.contains("shock") ||
                text.contains("क्या?!") || text.contains("अरे बाप रे") || text.contains("हैरान") -> Emotion.SHOCKED
            text.contains("!") && (lower.contains("dharna") || lower.contains("धरना") || lower.contains("हटो") || lower.contains("नहीं") || lower.contains("जासूसी") || lower.contains("अरे")) -> Emotion.ANGRY
            lower.contains("haha") || lower.contains("hehe") || lower.contains("ओलंपिक") || lower.contains("डिजिटल") -> Emotion.LAUGH
            text.contains("?") -> Emotion.CONFUSED
            lower.contains("लौकी") || lower.contains("भूत") || lower.contains("शौचालय") -> Emotion.SARCASTIC
            lineIdx % 3 == 2 -> Emotion.SARCASTIC
            else -> Emotion.DEADPAN
        }
    }

    private fun formatClock(sec: Float): String {
        val total = sec.toLong().coerceAtLeast(0L)
        return String.format("%02d:%02d", total / 60L, total % 60L)
    }
}
