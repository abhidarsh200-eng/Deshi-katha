package com.example.engine

import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.model.BlockingMode
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomCastMember
import com.example.model.CutawayBubble
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.FacingMode
import com.example.model.LightingMode
import com.example.model.ListenerReaction
import com.example.model.SceneCharacterPlacement
import com.example.model.StoryInteraction
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

/**
 * Exact 1-to-1 Production Pack Director JSON Parser.
 *
 * Parses the primary zero-wait Director JSON schema:
 * ```json
 * {
 *   "episode_title": "...",
 *   "total_duration": 180.0,
 *   "scenes": [
 *     {
 *       "scene_id": 1,
 *       "start_sec": 0.0,
 *       "end_sec": 4.2,
 *       "bg": "panchayat_bhawan",
 *       "light": "day",
 *       "left_character": "pradhan_ji",
 *       "right_character": "sachiv_ji",
 *       "active_speaker": "pradhan_ji",
 *       "text": "...",
 *       "emotion": "deadpan",
 *       "action": "point",
 *       "prop": "none",
 *       "cam": "wide_2shot",
 *       "sfx": "none"
 *     }
 *   ]
 * }
 * ```
 * Also accepts legacy `timeline` arrays and top-level cue arrays seamlessly.
 *
 * Guarantees:
 * - Strictly locks `bg` and `light` to each cue's exact values.
 * - Strictly enforces `left_character != right_character` and ensures `active_speaker` is on stage.
 * - Strictly honors `prop` (`"none"` / blank -> `null`, zero random/auto-spawned props!).
 * - Maps all 6 Director camera cues (`wide_2shot`, `medium_closeup_speaker`,
 *   `reaction_closeup_listener`, `deadpan_zoom_in`, `comic_shake`, `awkward_freeze_bw`)
 *   with `explicitCameraCue = true` so playback honors them 1-to-1.
 * - Auto-formats a clean human-readable Director Script for Slot 3.
 */
object ProductionPackParser {

    private const val MAX_JSON_CHARS = 2_000_000
    private const val MAX_CUES = 1_500

    data class ParsedDirectorCue(
        val sceneId: String,
        val startSec: Float,
        val endSec: Float,
        val bgId: String,
        val lighting: LightingMode,
        val leftCharacterId: String,
        val rightCharacterId: String,
        val activeSpeakerId: String,
        val text: String,
        val emotion: Emotion,
        val action: CharacterAction,
        val propId: String?,
        val stageObjects: List<String>,
        val backgroundCharacters: List<String>,
        val cutawayBubble: CutawayBubble?,
        val cameraCue: CameraCue,
        val rawCamToken: String,
        val sfxId: String?,
        val explicitBwFreeze: Boolean,
        val blocking: BlockingMode? = null,
        val interaction: StoryInteraction? = null,
        val facing: FacingMode? = null,
        val listenerReaction: ListenerReaction? = null,
        val breakingNews: String? = null,
        val isSoloCue: Boolean = false,
        val customCast: List<CustomCastMember>? = null,
        val locationId: String? = null,
        val anchorId: String? = null,
        val pose: String? = null,
        val hasExplicitCam: Boolean = true
    )

    data class ProductionPackParseResult(
        val episode: ComedyEpisode,
        val episodeTitle: String,
        val totalDurationSec: Float,
        val sceneCount: Int,
        val cueCount: Int,
        val generatedScriptText: String,
        val distinctSpeakers: List<String>,
        val generatedProceduralRigs: List<CharacterRig> = emptyList()
    )

    data class JsonPreviewStats(
        val isValid: Boolean,
        val episodeTitle: String?,
        val sceneCount: Int,
        val cueCount: Int,
        val totalDurationSec: Float,
        val errorSummary: String? = null
    )

    val SAMPLE_DIRECTOR_JSON: String = """
{
  "episode_title": "Gaon Mein ATM Ka Udghatan",
  "total_duration": 18.0,
  "scenes": [
    {
      "scene_id": 1,
      "start_sec": 0.0,
      "end_sec": 4.5,
      "bg": "panchayat_bhawan",
      "light": "day",
      "left_character": "pradhan_ji",
      "right_character": "sachiv_ji",
      "active_speaker": "pradhan_ji",
      "text": "Sachiv Ji, aaj gaon mein pehla ATM lagne wala hai, poora jila dekhega!",
      "emotion": "laugh",
      "action": "point",
      "prop": "none",
      "cam": "wide_2shot",
      "sfx": "dholak_sting"
    },
    {
      "scene_id": 1,
      "start_sec": 4.5,
      "end_sec": 9.0,
      "bg": "panchayat_bhawan",
      "light": "day",
      "left_character": "pradhan_ji",
      "right_character": "sachiv_ji",
      "active_speaker": "sachiv_ji",
      "text": "Pradhan Ji, bijli toh subah se gayi hui hai, ATM kaise chalega?",
      "emotion": "deadpan",
      "action": "idle",
      "prop": "govt_file",
      "cam": "medium_closeup_speaker",
      "sfx": "none"
    },
    {
      "scene_id": 2,
      "start_sec": 9.0,
      "end_sec": 13.5,
      "bg": "atm_cabin",
      "light": "evening",
      "left_character": "banrakas",
      "right_character": "pradhan_ji",
      "active_speaker": "banrakas",
      "text": "Dekh rahe ho Vikas? Bina bijli ka ATM! Ismein se note nahi, lauki niklegi!",
      "emotion": "sarcastic",
      "action": "point",
      "prop": "none",
      "stage_objects": ["flying_drone", "atm_machine"],
      "cutaway_bubble": { "label": "Ration Card", "icon": "🪪" },
      "cam": "deadpan_zoom_in",
      "sfx": "rimshot_badumtss"
    },
    {
      "scene_id": 2,
      "start_sec": 13.5,
      "end_sec": 18.0,
      "bg": "atm_cabin",
      "light": "evening",
      "left_character": "banrakas",
      "right_character": "pradhan_ji",
      "active_speaker": "pradhan_ji",
      "text": "Arre Banrakas! Generator mangwaya hai... bas diesel laana bhool gaye!",
      "emotion": "shocked",
      "action": "wave",
      "prop": "none",
      "stage_objects": ["generator", "cow_in_cabin"],
      "cam": "reaction_closeup_listener",
      "sfx": "dramatic_thud"
    }
  ]
}
    """.trimIndent()

    /**
     * Lightweight stats validator for live UI badge feedback while editing or uploading JSON.
     */
    fun inspectDirectorJson(rawJson: String): JsonPreviewStats {
        val cleaned = extractJsonPayload(rawJson)
        if (cleaned.isBlank()) {
            return JsonPreviewStats(false, null, 0, 0, 0f, null)
        }
        if (cleaned.length > MAX_JSON_CHARS) {
            return JsonPreviewStats(false, null, 0, 0, 0f, "JSON exceeds 2 MB safety limit")
        }
        return runCatching {
            val (title, declaredDur, arr) = extractRootAndCueArray(cleaned)
            val sceneKeys = linkedSetOf<String>()
            var maxEnd = 0f
            val count = arr.length().coerceAtMost(MAX_CUES)
            for (i in 0 until count) {
                val obj = arr.optJSONObject(i) ?: continue
                val sid = readStringField(obj, "scene_id", "sceneId").ifBlank { "${i + 1}" }
                sceneKeys.add(sid)
                val end = obj.optDouble("end_sec", obj.optDouble("endSec", 0.0)).toFloat()
                if (end.isFinite() && end > maxEnd) maxEnd = end
            }
            val dur = maxOf(declaredDur, maxEnd).coerceAtLeast(0f)
            JsonPreviewStats(
                isValid = count > 0,
                episodeTitle = title?.takeIf { it.isNotBlank() },
                sceneCount = sceneKeys.size,
                cueCount = count,
                totalDurationSec = dur,
                errorSummary = if (count == 0) "No cues found in 'scenes' array" else null
            )
        }.getOrElse { err ->
            JsonPreviewStats(
                isValid = false,
                episodeTitle = null,
                sceneCount = 0,
                cueCount = 0,
                totalDurationSec = 0f,
                errorSummary = err.localizedMessage?.take(90) ?: "Invalid JSON syntax"
            )
        }
    }

    /**
     * Parses Director JSON into a fully locked 1-to-1 [ComedyEpisode] and auto-populates
     * a formatted Director Script for Slot 3.
     */
    fun parseDirectorJson(
        rawJson: String,
        fileName: String = "director_pack.json",
        customRigs: List<CharacterRig> = emptyList(),
        voiceoverTrack: VoiceoverTrack? = null
    ): ProductionPackParseResult {
        val cleaned = extractJsonPayload(rawJson)
        require(cleaned.isNotBlank()) { "Director JSON is empty." }
        require(cleaned.length <= MAX_JSON_CHARS) { "Director JSON exceeds 2 MB size limit." }

        val (declaredTitle, declaredTotalSec, rawArray) = extractRootAndCueArray(cleaned)
        val rootObj = if (cleaned.startsWith("{")) runCatching { JSONObject(cleaned) }.getOrNull() else null
        val (rootShoutouts, rootEasterEggs) = extractRootViralMeta(cleaned)

        // Minimal-Asset JSON-Driven Character Spawner: dynamically synthesize lightweight procedural
        // rigs from JSON `characters` specs and any novel speaker/character IDs without external files!
        val generatedProceduralRigs = ProceduralJsonAssetSpawner.spawnProceduralRigsFromJson(
            rootObj = rootObj,
            cueArray = rawArray,
            existingCustomRigs = customRigs
        )
        val effectiveCustomRigs = mergeCharacterRigs(customRigs, generatedProceduralRigs)

        val parsedCues = mutableListOf<ParsedDirectorCue>()
        var cursorSec = 0f
        val limit = rawArray.length().coerceAtMost(MAX_CUES)

        for (i in 0 until limit) {
            val obj = rawArray.optJSONObject(i) ?: continue

            // Support nested `dialogue_lines` / `lines` if someone pastes an exported nested Director JSON
            val nestedLines = obj.optJSONArray("dialogue_lines") ?: obj.optJSONArray("lines")
            if (nestedLines != null && nestedLines.length() > 0 && !obj.has("text") && !obj.has("dialogue")) {
                val parentSceneId = readStringField(obj, "scene_id", "sceneId").ifBlank { "${i + 1}" }
                val parentBg = readStringField(obj, "bg", "location", "background_id", "background").ifBlank { "panchayat_bhawan" }
                val parentLight = readStringField(obj, "light", "lighting").ifBlank { "day" }
                val parentSceneChars = ProceduralJsonAssetSpawner.extractSceneCharacterTokens(obj)
                val parentLeft = readStringField(obj, "left_character", "leftCharacter")
                    .ifBlank { parentSceneChars.getOrNull(0).orEmpty() }
                val parentRight = readStringField(obj, "right_character", "rightCharacter")
                    .ifBlank { parentSceneChars.getOrNull(1).orEmpty() }
                val (_, parentAssets) = ProceduralJsonAssetSpawner.extractPropsAndAssetsFromCue(obj)
                val parentStageObjects = (readStageObjectsField(obj) + parentAssets).distinct()
                val parentBgChars = (
                    readBackgroundCharactersField(obj, effectiveCustomRigs) +
                        parentSceneChars.drop(2).map { ScriptEntityDetector.resolveCharacterId(it, effectiveCustomRigs) }
                    ).distinct()
                for (j in 0 until nestedLines.length()) {
                    val lineObj = nestedLines.optJSONObject(j) ?: continue
                    val cue = parseSingleCueObject(
                        obj = lineObj,
                        fallbackSceneId = parentSceneId,
                        fallbackBg = parentBg,
                        fallbackLight = parentLight,
                        fallbackLeft = parentLeft,
                        fallbackRight = parentRight,
                        fallbackStageObjects = parentStageObjects,
                        fallbackBackgroundCharacters = parentBgChars,
                        fallbackCursorSec = cursorSec,
                        customRigs = effectiveCustomRigs
                    )
                    cursorSec = cue.endSec
                    parsedCues.add(cue)
                }
            } else {
                val cue = parseSingleCueObject(
                    obj = obj,
                    fallbackSceneId = "${i + 1}",
                    fallbackBg = "panchayat_bhawan",
                    fallbackLight = "day",
                    fallbackLeft = "",
                    fallbackRight = "",
                    fallbackStageObjects = emptyList(),
                    fallbackBackgroundCharacters = emptyList(),
                    fallbackCursorSec = cursorSec,
                    customRigs = effectiveCustomRigs
                )
                cursorSec = cue.endSec
                parsedCues.add(cue)
            }
        }

        require(parsedCues.isNotEmpty()) {
            "No dialogue scenes found in Director JSON. Expected { \"scenes\": [ { \"start_sec\", \"end_sec\", \"bg\", \"active_speaker\", \"text\" ... } ] }."
        }

        // Ensure cues are ordered chronologically by start_sec while preserving original order on ties
        val orderedCues = parsedCues.sortedWith(compareBy<ParsedDirectorCue> { it.startSec })

        // Group consecutive cues that share identical scene_id + bg + location + light + left_character + right_character
        // so EVERY single cue renders its exact locked bg, light, left_character, and right_character 1-to-1!
        val sceneGroups = mutableListOf<MutableList<ParsedDirectorCue>>()
        orderedCues.forEach { cue ->
            val currentGroup = sceneGroups.lastOrNull()
            val head = currentGroup?.firstOrNull()
            if (currentGroup != null && head != null &&
                head.sceneId == cue.sceneId &&
                head.bgId == cue.bgId &&
                (head.locationId ?: head.bgId) == (cue.locationId ?: cue.bgId) &&
                head.lighting == cue.lighting &&
                head.leftCharacterId == cue.leftCharacterId &&
                head.rightCharacterId == cue.rightCharacterId
            ) {
                currentGroup.add(cue)
            } else {
                sceneGroups.add(mutableListOf(cue))
            }
        }

        val allSpeakersSeen = linkedSetOf<String>()
        val comedyScenes = sceneGroups.mapIndexed { sIdx, group ->
            val head = group.first()
            val bgLabel = AssetRegistry.backgrounds.firstOrNull { it.id == head.bgId }?.name ?: head.bgId
            val weather = when (head.lighting) {
                LightingMode.RAIN -> "rain"
                LightingMode.NIGHT -> "fireflies"
                else -> "none"
            }

            // Solo cue (right_character: "" / null / solo_outro) -> 1 centered character; otherwise 2 well-spaced characters
            val placements = if (head.isSoloCue || head.rightCharacterId.isBlank()) {
                listOf(
                    SceneCharacterPlacement(
                        characterId = head.leftCharacterId,
                        xNorm = 0.50f,
                        facingRight = true,
                        propId = null
                    )
                )
            } else {
                listOf(
                    SceneCharacterPlacement(
                        characterId = head.leftCharacterId,
                        xNorm = 0.27f,
                        facingRight = true,
                        propId = null
                    ),
                    SceneCharacterPlacement(
                        characterId = head.rightCharacterId,
                        xNorm = 0.73f,
                        facingRight = false,
                        propId = null
                    )
                )
            }

            allSpeakersSeen.add(CharacterCatalog.findById(head.leftCharacterId, effectiveCustomRigs).name)
            if (head.rightCharacterId.isNotBlank()) {
                allSpeakersSeen.add(CharacterCatalog.findById(head.rightCharacterId, effectiveCustomRigs).name)
            }

            val dialogueLines = group.mapIndexed { lIdx, cue ->
                val listenerId = when {
                    cue.isSoloCue || head.rightCharacterId.isBlank() -> null
                    cue.activeSpeakerId.equals(head.leftCharacterId, ignoreCase = true) -> head.rightCharacterId
                    else -> head.leftCharacterId
                }
                val durMs = ((cue.endSec - cue.startSec) * 1000f).roundToLong().coerceAtLeast(250L)

                DialogueLine(
                    id = "pack_s${sIdx + 1}_c${lIdx + 1}",
                    speakerId = cue.activeSpeakerId,
                    text = cue.text,
                    emotion = cue.emotion,
                    action = cue.action,
                    propId = cue.propId, // Strictly null when "none" -> completely empty hands!
                    stageObjects = cue.stageObjects,
                    backgroundCharacters = cue.backgroundCharacters,
                    cutawayBubble = cue.cutawayBubble,
                    pauseBeforeMs = 0L,
                    durationMs = durMs,
                    startSec = cue.startSec,
                    endSec = cue.endSec,
                    cameraCue = cue.cameraCue,
                    reactionTargetId = listenerId,
                    sfxId = cue.sfxId,
                    explicitSfx = cue.sfxId != null,
                    explicitBwFreeze = cue.explicitBwFreeze,
                    explicitCameraCue = cue.hasExplicitCam,
                    blocking = cue.blocking,
                    interaction = cue.interaction,
                    facing = cue.facing,
                    listenerReaction = cue.listenerReaction,
                    breakingNews = cue.breakingNews,
                    cueLighting = cue.lighting,
                    cueLeftCharacterId = cue.leftCharacterId,
                    cueRightCharacterId = cue.rightCharacterId.ifBlank { null },
                    isSoloCue = cue.isSoloCue || cue.rightCharacterId.isBlank(),
                    customCast = cue.customCast,
                    locationId = cue.locationId,
                    anchorId = cue.anchorId,
                    pose = cue.pose
                )
            }

            val sceneStart = group.first().startSec
            val sceneEnd = group.last().endSec
            val sceneBgChars = group.flatMap { it.backgroundCharacters }.distinct()

            ComedyScene(
                sceneId = "pack_scene_${head.sceneId}_${sIdx + 1}",
                title = "Scene ${sIdx + 1}: $bgLabel (${formatClock(sceneStart)}–${formatClock(sceneEnd)})",
                backgroundId = head.bgId,
                lighting = head.lighting,
                weatherEffect = weather,
                ambientSfxId = if (head.lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                startSec = sceneStart,
                endSec = sceneEnd,
                backgroundLocked = true,
                backgroundCharacters = sceneBgChars,
                charactersPresent = placements,
                dialogueLines = dialogueLines
            )
        }

        val maxEndSec = orderedCues.maxOfOrNull { it.endSec } ?: 0f
        val voiceSec = (voiceoverTrack?.durationMs ?: 0L) / 1000f
        val totalSec = maxOf(declaredTotalSec, maxEndSec, voiceSec).coerceAtLeast(2f)

        val rawTitle = declaredTitle
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: fileName.substringBeforeLast('.')
                .replace("_director", "", ignoreCase = true)
                .replace("_timeline", "", ignoreCase = true)
                .replace('_', ' ')
                .trim()
                .replaceFirstChar { it.uppercase() }
                .ifBlank { "Production Pack Episode" }
        val cleanTitle = com.example.model.cleanEpisodeTitleForDisplay(rawTitle)

        val firstLead = comedyScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
        val firstCoStar = comedyScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"
        val uniqueSceneIds = orderedCues.map { it.sceneId }.distinct().size.coerceAtLeast(comedyScenes.size)

        val episode = ComedyEpisode(
            episodeId = "prod_pack_${System.currentTimeMillis()}",
            title = cleanTitle.take(64),
            subtitle = "Production Pack • $uniqueSceneIds Scenes • ${orderedCues.size} Cues (${formatClock(totalSec)})",
            synopsis = "1-to-1 Production Pack synced from Director JSON (${orderedCues.size} exact timestamped cues).",
            targetDurationMinutes = (totalSec / 60f).toInt().coerceAtLeast(1),
            scenes = comedyScenes,
            youtubeMetadata = YouTubeMetadata(
                title = "${cleanTitle.take(50)} | GramToon Studio",
                description = "Broadcast-ready 2D village comedy episode synced 1-to-1 from Production Pack Director JSON.",
                tags = listOf("GramToon Studio", "Panchayat Comedy", "Hindi Cartoon", "2D Animation"),
                thumbnailHookText = cleanTitle,
                thumbnailSubtext = "FULL ${formatClock(totalSec)} EPISODE",
                leadCharacterId = firstLead,
                coStarCharacterId = firstCoStar
            ),
            viewerShoutouts = rootShoutouts,
            easterEggs = rootEasterEggs
        )

        val generatedScript = buildDirectorScriptFromCues(orderedCues, effectiveCustomRigs)

        return ProductionPackParseResult(
            episode = episode,
            episodeTitle = cleanTitle,
            totalDurationSec = totalSec,
            sceneCount = comedyScenes.size,
            cueCount = orderedCues.size,
            generatedScriptText = generatedScript,
            distinctSpeakers = allSpeakersSeen.toList(),
            generatedProceduralRigs = generatedProceduralRigs
        )
    }

    private fun mergeCharacterRigs(
        existing: List<CharacterRig>,
        generated: List<CharacterRig>
    ): List<CharacterRig> {
        if (generated.isEmpty()) return existing
        val merged = LinkedHashMap<String, CharacterRig>()
        existing.forEach { merged[it.id.lowercase()] = it }
        generated.forEach { merged[it.id.lowercase()] = it }
        return merged.values.toList()
    }

    /**
     * Auto-populates Slot 3 (Director Script text box) from the parsed Director JSON cues,
     * preserving `[SCENE ...]` headers and inline `[cam:]`, `[prop:]`, `[sfx:]` tags.
     */
    fun buildDirectorScriptFromCues(
        cues: List<ParsedDirectorCue>,
        customRigs: List<CharacterRig> = emptyList()
    ): String {
        val sb = StringBuilder()
        var lastHeaderKey: String? = null
        var sceneNum = 0

        cues.forEach { cue ->
            val headerKey = "${cue.sceneId}|${cue.bgId}|${cue.lighting.name}"
            if (headerKey != lastHeaderKey) {
                lastHeaderKey = headerKey
                sceneNum++
                if (sceneNum > 1) sb.append("\n")
                sb.append("[SCENE $sceneNum | bg: ${cue.bgId} | light: ${cue.lighting.name.lowercase()} | cam: ${cue.rawCamToken}]\n")
            }
            val speakerName = CharacterCatalog.findById(cue.activeSpeakerId, customRigs).name
            val tags = buildList {
                if (cue.rawCamToken.isNotBlank()) add("[cam: ${cue.rawCamToken}]")
                if (!cue.propId.isNullOrBlank()) add("[prop: ${cue.propId}]")
                if (!cue.sfxId.isNullOrBlank()) add("[sfx: ${cue.sfxId}]")
            }.joinToString(" ")
            val suffix = if (tags.isNotBlank()) " $tags" else ""
            sb.append("$speakerName: ${cue.text}$suffix\n")
        }
        return sb.toString().trim()
    }

    private fun parseSingleCueObject(
        obj: JSONObject,
        fallbackSceneId: String,
        fallbackBg: String,
        fallbackLight: String,
        fallbackLeft: String,
        fallbackRight: String,
        fallbackStageObjects: List<String>,
        fallbackBackgroundCharacters: List<String>,
        fallbackCursorSec: Float,
        customRigs: List<CharacterRig>
    ): ParsedDirectorCue {
        val sceneId = readStringField(obj, "scene_id", "sceneId").ifBlank { fallbackSceneId }
        val directLocationRaw = readStringField(obj, "location", "bg", "background", "background_id")
            .trim()
            .takeIf { it.isNotBlank() }
        val directBg = directLocationRaw.orEmpty()
        val directLight = readStringField(obj, "light", "lighting")
        val cueCharacters = ProceduralJsonAssetSpawner.extractSceneCharacterTokens(obj)
        val previewTextForRoute = readStringField(obj, "text", "dialogue", "line")
        val loreRoute = if (directBg.isBlank()) {
            PhuleraLoreEngine.routeStoryLocationAndProps(
                sceneTitle = sceneId,
                rawBackgroundHint = fallbackBg.takeUnless { it == "panchayat_bhawan" },
                dialogueTexts = listOf(previewTextForRoute),
                actorIds = (listOfNotNull(
                    readStringField(obj, "active_speaker", "speaker", "speaker_id").ifBlank { null },
                    readStringField(obj, "left_character", "leftCharacter").ifBlank { null },
                    readStringField(obj, "right_character", "rightCharacter", "listener").ifBlank { null }
                ) + cueCharacters).distinct()
            )
        } else null
        val rawBg = directBg.ifBlank { loreRoute?.backgroundId ?: fallbackBg }
        val bgId = ScriptEntityDetector.resolveKnownBackgroundIdOrNull(rawBg)
            ?: CustomAssetRepository.normalizeAssetId(rawBg).ifBlank { "panchayat_bhawan" }
        val normalizedLocationToken = rawBg.trim().lowercase().replace(Regex("[\\s-]+"), "_")
        val anchorRaw = readStringField(obj, "anchor", "anchor_id", "anchorId", "spot")
            .trim()
            .takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }
        val derivedAnchorId = anchorRaw ?: when (normalizedLocationToken) {
            "flag_chabutra" -> "flag_chabutra"
            "water_tanki_top", "tanki_top" -> "water_tanki_top"
            "peepal_chowk", "peepal_chabutra" -> "peepal_chabutra"
            else -> null
        }

        val rawLight = directLight.ifBlank { loreRoute?.lightingOverride?.name?.lowercase() ?: fallbackLight }
        val lighting = ScriptEntityDetector.resolveLightingMode(rawLight)

        val rawStart = obj.optDouble("start_sec", obj.optDouble("startSec", fallbackCursorSec.toDouble())).toFloat()
        val safeStart = if (rawStart.isFinite() && rawStart >= 0f) rawStart else fallbackCursorSec
        val rawEnd = obj.optDouble("end_sec", obj.optDouble("endSec", (safeStart + 3.0f).toDouble())).toFloat()
        val safeEnd = if (rawEnd.isFinite() && rawEnd > safeStart + 0.05f) rawEnd else (safeStart + 2.5f)

        val rawSpeaker = readStringField(obj, "active_speaker", "speaker", "speaker_id", "speakerId", "speaker_role")
        val rawLeft = readStringField(obj, "left_character", "leftCharacter", "left")
            .ifBlank { cueCharacters.getOrNull(0).orEmpty() }
            .ifBlank { fallbackLeft }
        val hasExplicitRightKey = obj.has("right_character") || obj.has("rightCharacter") || obj.has("right") ||
            obj.has("listener") || obj.has("listener_character") || obj.has("listenerCharacter")
        val rawRightDirect = readStringField(
            obj,
            "right_character", "rightCharacter", "right",
            "listener", "listener_character", "listenerCharacter", "co_star"
        )
        val isRightExplicitlyEmpty = hasExplicitRightKey && (
            rawRightDirect.isBlank() ||
                rawRightDirect.equals("none", ignoreCase = true) ||
                rawRightDirect.equals("null", ignoreCase = true)
            )
        val blocking = BlockingMode.fromStringOrNull(readStringField(obj, "blocking", "blocking_mode", "blockingMode"))
        val isSoloCue = isRightExplicitlyEmpty || blocking == BlockingMode.SOLO_OUTRO
        val rawRight = if (isSoloCue) {
            ""
        } else {
            rawRightDirect
                .ifBlank { cueCharacters.getOrNull(1).orEmpty() }
                .ifBlank { fallbackRight }
        }

        val speakerCandidate = if (rawSpeaker.isNotBlank()) {
            ScriptEntityDetector.resolveCharacterId(rawSpeaker, customRigs)
        } else if (rawLeft.isNotBlank()) {
            ScriptEntityDetector.resolveCharacterId(rawLeft, customRigs)
        } else {
            "pradhan_ji"
        }

        var leftId = if (rawLeft.isNotBlank()) {
            ScriptEntityDetector.resolveCharacterId(rawLeft, customRigs)
        } else {
            speakerCandidate
        }

        var rightId = when {
            isSoloCue -> ""
            rawRight.isNotBlank() -> ScriptEntityDetector.resolveCharacterId(rawRight, customRigs)
            else -> pickDistinctCoStar(leftId)
        }

        // Strictly enforce left !== right when 2 characters are present
        if (!isSoloCue && leftId.equals(rightId, ignoreCase = true)) {
            rightId = pickDistinctCoStar(leftId)
        }

        // Guarantee active_speaker is visibly present on stage without breaking solo unmounting
        val activeSpeakerId = when {
            isSoloCue -> {
                leftId = if (rawSpeaker.isNotBlank()) speakerCandidate else leftId
                leftId
            }
            speakerCandidate.equals(leftId, ignoreCase = true) -> leftId
            speakerCandidate.equals(rightId, ignoreCase = true) -> rightId
            else -> {
                leftId = speakerCandidate
                if (leftId.equals(rightId, ignoreCase = true)) {
                    rightId = pickDistinctCoStar(leftId)
                }
                leftId
            }
        }

        val text = readStringField(obj, "text", "dialogue", "line")
            .replace(Regex("\\s+"), " ")
            .trim()

        val emotion = Emotion.fromString(readStringField(obj, "emotion"))
        val rawPose = readStringField(obj, "pose", "speaker_pose", "stance")
            .trim()
            .takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }
        val rawActionStr = readStringField(obj, "action")
        val action = CharacterAction.fromString(rawActionStr.ifBlank { rawPose.orEmpty() })

        // Strict prop discipline + minimal-asset JSON `assets`/`props` support (zero external downloads!)
        val (spawnedHandProp, spawnedAssets) = ProceduralJsonAssetSpawner.extractPropsAndAssetsFromCue(obj)
        val rawProp = readStringField(obj, "prop", "prop_id", "propId")
        val propId = sanitizeOptionalProp(rawProp) ?: spawnedHandProp

        // Optional stage_objects / assets / props array (e.g., ["flying_drone", "biometric_machine"])
        val hasDirectAssets = obj.has("stage_objects") || obj.has("stageObjects") || obj.has("assets") || obj.has("props")
        val cueStageObjects = if (hasDirectAssets) {
            (readStageObjectsField(obj) + spawnedAssets).distinct()
        } else {
            fallbackStageObjects
        }

        // Optional background_characters array + overflow characters beyond left/right from `characters`
        val extraSceneBgChars = cueCharacters.drop(2).map { ScriptEntityDetector.resolveCharacterId(it, customRigs) }
        val rawBgChars = if (obj.has("background_characters") || obj.has("backgroundCharacters") || extraSceneBgChars.isNotEmpty()) {
            (readBackgroundCharactersField(obj, customRigs) + extraSceneBgChars).distinct()
        } else {
            fallbackBackgroundCharacters
        }
        val cueBgCharacters = rawBgChars.filter { id ->
            !id.equals(leftId, ignoreCase = true) && (rightId.isBlank() || !id.equals(rightId, ignoreCase = true))
        }

        // Optional cutaway_bubble: { "label": "Ration Card", "icon": "🪪" } (or custom asset_id)
        val cutawayBubble = parseCutawayBubble(obj.optJSONObject("cutaway_bubble") ?: obj.optJSONObject("cutawayBubble"))

        // Exact 1-to-1 camera cue mapping
        val rawCamInput = readStringField(obj, "cam", "camera", "cam_angle", "camera_angle", "camera_cue", "cameraCue")
        val hasExplicitCam = rawCamInput.isNotBlank()
        val rawCam = rawCamInput
            .lowercase()
            .ifBlank { "medium_closeup_speaker" }
        val cameraCue = CameraCue.fromString(rawCam)
        val explicitBwFreeze = cameraCue == CameraCue.AWKWARD_FREEZE_BW

        // Strict SFX handling: "none" or empty = null
        val rawSfx = readStringField(obj, "sfx", "sfx_id", "sfxId")
        val sfxId = sanitizeOptionalSfx(rawSfx)

        // Optional Story Choreography & Blocking Director fields
        val interaction = StoryInteraction.fromStringOrNull(readStringField(obj, "interaction", "story_interaction", "storyInteraction"))
        val facing = FacingMode.fromStringOrNull(readStringField(obj, "facing", "facing_mode", "facingMode"))
        val listenerReaction = ListenerReaction.fromStringOrNull(readStringField(obj, "listener_reaction", "listenerReaction", "reaction"))
        val breakingNews = readStringField(obj, "breaking_news", "breakingNews")
            .takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }
        val customCast = readCustomCastField(obj, customRigs)

        return ParsedDirectorCue(
            sceneId = sceneId,
            startSec = safeStart,
            endSec = safeEnd,
            bgId = bgId,
            lighting = lighting,
            leftCharacterId = leftId,
            rightCharacterId = rightId,
            activeSpeakerId = activeSpeakerId,
            text = text,
            emotion = emotion,
            action = action,
            propId = propId,
            stageObjects = cueStageObjects,
            backgroundCharacters = cueBgCharacters,
            cutawayBubble = cutawayBubble,
            cameraCue = cameraCue,
            rawCamToken = rawCam,
            sfxId = sfxId,
            explicitBwFreeze = explicitBwFreeze,
            blocking = blocking,
            interaction = interaction,
            facing = facing,
            listenerReaction = listenerReaction,
            breakingNews = breakingNews,
            isSoloCue = isSoloCue,
            customCast = customCast,
            locationId = normalizedLocationToken.takeIf { it.isNotBlank() },
            anchorId = derivedAnchorId,
            pose = rawPose,
            hasExplicitCam = hasExplicitCam
        )
    }

    private fun readCustomCastField(
        obj: JSONObject,
        customRigs: List<CharacterRig>
    ): List<CustomCastMember>? {
        val arr = obj.optJSONArray("custom_cast") ?: obj.optJSONArray("customCast") ?: return null
        val members = mutableListOf<CustomCastMember>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val rawName = readStringField(item, "name", "character_id", "characterId", "id")
            if (rawName.isBlank()) continue
            val resolvedId = ScriptEntityDetector.resolveCharacterId(rawName, customRigs)
            val rawX = item.optDouble("x", 0.0).toFloat().let { if (it.isFinite()) it else 0f }
            val rawZ = item.optDouble("z", 2.2).toFloat().let { if (it.isFinite()) it else 2.2f }
            val (clampedX, clampedZ) = CentralDirectorEngine.clampWorldXZ(rawX, rawZ)
            val facing = FacingMode.fromStringOrNull(readStringField(item, "facing", "facing_mode")) ?: FacingMode.CAMERA
            members.add(
                CustomCastMember(
                    name = resolvedId,
                    x = clampedX,
                    z = clampedZ,
                    facing = facing
                )
            )
        }
        return members.takeIf { it.isNotEmpty() }
    }

    private fun readStageObjectsField(obj: JSONObject): List<String> {
        val arr = obj.optJSONArray("stage_objects") ?: obj.optJSONArray("stageObjects") ?: return emptyList()
        val items = linkedSetOf<String>()
        for (i in 0 until arr.length()) {
            val raw = arr.optString(i).trim()
            if (raw.isNotEmpty() && !raw.equals("none", ignoreCase = true) && !raw.equals("null", ignoreCase = true)) {
                val canonical = ScriptEntityDetector.resolveExplicitPropOrAssetId(raw)
                    ?: CustomAssetRepository.normalizeAssetId(raw)
                if (canonical.isNotBlank()) items.add(canonical)
            }
        }
        return items.toList()
    }

    private fun readBackgroundCharactersField(
        obj: JSONObject,
        customRigs: List<CharacterRig>
    ): List<String> {
        val arr = obj.optJSONArray("background_characters") ?: obj.optJSONArray("backgroundCharacters") ?: return emptyList()
        val items = linkedSetOf<String>()
        for (i in 0 until arr.length()) {
            val rawToken = when (val entry = arr.opt(i)) {
                is JSONObject -> readStringField(entry, "character_id", "characterId", "id", "name", "speaker")
                else -> entry?.toString()?.trim().orEmpty()
            }
            if (rawToken.isNotEmpty() && !rawToken.equals("none", ignoreCase = true) && !rawToken.equals("null", ignoreCase = true)) {
                items.add(ScriptEntityDetector.resolveCharacterId(rawToken, customRigs))
            }
        }
        return items.toList()
    }

    private fun parseCutawayBubble(bubbleObj: JSONObject?): CutawayBubble? {
        if (bubbleObj == null) return null
        val label = readStringField(bubbleObj, "label", "text", "title")
        if (label.isBlank()) return null
        val icon = readStringField(bubbleObj, "icon", "emoji")
        val assetId = readStringField(bubbleObj, "asset_id", "assetId", "asset")
            .ifBlank { icon.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{2,40}$")) }.orEmpty() }
            .ifBlank {
                if (icon.isBlank() && label.isNotBlank()) CustomAssetRepository.normalizeAssetId(label) else ""
            }
            .takeIf { it.isNotBlank() }
        return CutawayBubble(
            label = label,
            icon = icon,
            assetId = assetId
        )
    }

    private fun extractRootAndCueArray(cleanedJson: String): Triple<String?, Float, JSONArray> {
        if (cleanedJson.startsWith("[")) {
            return Triple(null, 0f, JSONArray(cleanedJson))
        }
        val root = JSONObject(cleanedJson)
        val title = readStringField(root, "episode_title", "episodeTitle", "title").takeIf { it.isNotBlank() }
        val totalDur = root.optDouble("total_duration", root.optDouble("totalDuration", 0.0)).toFloat()
            .let { if (it.isFinite() && it > 0f) it else 0f }
        val arr = root.optJSONArray("scenes")
            ?: root.optJSONArray("timeline")
            ?: root.optJSONArray("cues")
            ?: root.optJSONArray("lines")
            ?: root.optJSONArray("dialogue")
            ?: throw IllegalArgumentException("Missing 'scenes' array in Director JSON.")
        return Triple(title, totalDur, arr)
    }

    private fun extractRootViralMeta(cleanedJson: String): Pair<List<String>, List<String>> {
        if (!cleanedJson.startsWith("{")) return emptyList<String>() to emptyList()
        return runCatching {
            val root = JSONObject(cleanedJson)
            val shoutouts = readStringListField(root, "viewer_shoutouts", "viewerShoutouts")
            val easterEggs = readStringListField(root, "easter_eggs", "easterEggs")
            shoutouts to easterEggs
        }.getOrDefault(emptyList<String>() to emptyList())
    }

    private fun readStringListField(obj: JSONObject, vararg keys: String): List<String> {
        for (key in keys) {
            val arr = obj.optJSONArray(key)
            if (arr != null) {
                val out = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i, "").trim()
                    if (value.isNotBlank() && !value.equals("none", ignoreCase = true)) {
                        out.add(value)
                    }
                }
                if (out.isNotEmpty()) return out.toList()
            } else {
                val str = obj.optString(key, "").trim()
                if (str.isNotBlank() && !str.equals("null", ignoreCase = true)) {
                    val split = str.split(',', ';').map { it.trim() }.filter { it.isNotBlank() }
                    if (split.isNotEmpty()) return split.distinct()
                }
            }
        }
        return emptyList()
    }

    private fun extractJsonPayload(raw: String): String {
        val trimmed = raw.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return ""
        val withoutFence = if (trimmed.startsWith("```")) {
            trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        } else {
            trimmed
        }
        val objIdx = withoutFence.indexOf('{')
        val arrIdx = withoutFence.indexOf('[')
        val start = when {
            objIdx >= 0 && arrIdx >= 0 -> minOf(objIdx, arrIdx)
            objIdx >= 0 -> objIdx
            arrIdx >= 0 -> arrIdx
            else -> return withoutFence
        }
        val endChar = if (withoutFence[start] == '[') ']' else '}'
        val end = withoutFence.lastIndexOf(endChar)
        return if (end > start) withoutFence.substring(start, end + 1) else withoutFence.substring(start)
    }

    private fun readStringField(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                val value = obj.opt(key)?.toString()?.trim().orEmpty()
                if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                    return value
                }
            }
        }
        return ""
    }

    private fun sanitizeOptionalProp(raw: String): String? {
        val token = raw.trim().lowercase()
        if (token.isEmpty() || token == "none" || token == "null" || token == "empty" || token == "no") {
            return null
        }
        // Validate against known hand props, built-in stage assets, OR user-uploaded custom PNG/SVG asset IDs
        val normalized = token.replace('-', '_').replace(' ', '_')
        if (AssetRegistry.props.any { it.id.equals(normalized, ignoreCase = true) }) {
            return AssetRegistry.props.first { it.id.equals(normalized, ignoreCase = true) }.id
        }
        ScriptEntityDetector.resolveExplicitPropOrAssetId(raw)?.let { return it }
        val customNorm = CustomAssetRepository.normalizeAssetId(raw)
        if (CustomAssetRepository.getRegisteredAsset(customNorm) != null) {
            return customNorm
        }
        val tokens = normalized.split('_').filter { it.isNotBlank() }.toSet()
        return when {
            "govt" in tokens && "file" in tokens || normalized == "file" || normalized == "register" -> "govt_file"
            "chai" in tokens || "tea" in tokens || "kulhad" in tokens || normalized == "cup" -> "chai_cup"
            "lalten" in tokens || "lantern" in tokens -> "lantern"
            "jhola" in tokens -> "jhola"
            "mic" in tokens || "megaphone" in tokens -> "mic"
            "phone" in tokens || "mobile" in tokens || "smartphone" in tokens -> "mobile_phone"
            "lathi" in tokens || "danda" in tokens -> "lathi"
            "lauki" in tokens || "gourd" in tokens -> "lauki"
            "newspaper" in tokens || "akhbar" in tokens -> "newspaper"
            "torch" in tokens || "flashlight" in tokens -> "torch"
            "umbrella" in tokens || "chhata" in tokens -> "umbrella"
            "cash_bundle" == normalized || "cash" in tokens -> "cash_bundle"
            "sweets_box" == normalized || "mithai" in tokens -> "sweets_box"
            "clipboard" in tokens -> "clipboard"
            else -> if (customNorm.length in 2..40) customNorm else null
        }
    }

    private fun sanitizeOptionalSfx(raw: String): String? {
        val token = raw.trim().lowercase()
        if (token.isEmpty() || token == "none" || token == "null" || token == "no" || token == "silent") {
            return null
        }
        val normalized = token.replace('-', '_').replace(' ', '_')
        return AssetRegistry.sfx.firstOrNull { it.id.equals(normalized, ignoreCase = true) }?.id
            ?: when {
                normalized.contains("dholak") -> "dholak_sting"
                normalized.contains("thud") || normalized.contains("boom") -> "dramatic_thud"
                normalized.contains("boing") || normalized.contains("spring") -> "boing_spring"
                normalized.contains("rimshot") || normalized.contains("drum") -> "rimshot_badumtss"
                normalized.contains("scratch") -> "record_scratch"
                normalized.contains("wah") || normalized.contains("sad") -> "wah_wah_sad"
                normalized.contains("whoosh") || normalized.contains("pan") -> "whoosh_pan"
                normalized.contains("bell") || normalized.contains("cycle") -> "cycle_bell"
                normalized.contains("cricket") -> "crickets_night"
                normalized.contains("slap") -> "slap_comic"
                normalized.contains("pop") -> "pop_bubble"
                normalized.contains("thunder") -> "thunder_rumble"
                else -> null
            }
    }

    private fun pickDistinctCoStar(leftId: String): String {
        val candidates = listOf("sachiv_ji", "pradhan_ji", "vikas", "banrakas", "manju_devi", "rinki_ji")
        return candidates.firstOrNull { !it.equals(leftId, ignoreCase = true) } ?: "sachiv_ji"
    }

    private fun formatClock(sec: Float): String {
        val total = sec.toLong().coerceAtLeast(0L)
        return String.format("%02d:%02d", total / 60L, total % 60L)
    }
}
