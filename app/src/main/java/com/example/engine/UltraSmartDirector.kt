package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.model.AudioLipSyncAnalysis
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomAssetMotionPreset
import com.example.model.CutawayBubble
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.MouthShape
import com.example.model.SceneCharacterPlacement
import com.example.model.YouTubeMetadata
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * GramToon Studio — Ultra-Smart Local 2D Animation Director Brain (`UltraSmartDirector`).
 * 100% local execution with ZERO external API dependency (no 404s, no rate limits,
 * instant execution) while enforcing real Panchayat-style cinematography,
 * 20ms RMS silence-gap audio sync, restrained props, smooth lerped per-frame
 * camera/character choreography, and self-growing offline SVG learned assets.
 */
data class DirectedCue(
    val scene_id: Int,
    val start_sec: Float,
    val end_sec: Float,
    val bg: String,
    val light: String, // "day" | "evening" | "night" | "rain"
    val left_character: String,
    val right_character: String,
    val active_speaker: String,
    val text: String,
    val emotion: String, // "deadpan" | "angry" | "sarcastic" | "shocked" | "happy" | "neutral"
    val action: String,  // "idle" | "explain" | "point" | "walk" | "run" | "angry"
    val prop: String,
    val cam: String,     // "wide_2shot" | "medium_closeup_speaker" | "reaction_closeup_listener" | "deadpan_zoom_in" | "comic_shake" | "awkward_freeze_bw" | "whip_pan_reaction"
    val sfx: String,
    val stage_objects: List<String> = emptyList(),
    val cutaway_bubble: CutawayBubble? = null
)

data class DirectorPlan(
    val episode_title: String,
    val total_duration: Float,
    val scenes: List<DirectedCue>,
    val missing_assets: List<String>
)

data class CharacterPoseState(
    val id: String,
    val isSpeaking: Boolean,
    val emotion: String,
    val action: String,
    val prop: String,
    val mouthShape: MouthShape,
    val headNodDeg: Float,
    val armGestureAmt: Float,
    val eyeGazeDir: Int, // +1 looking right, -1 looking left
    val blinkClosed: Boolean,
    val breathOffset: Float
)

data class FrameChoreography(
    val cue: DirectedCue,
    val cameraZoom: Float,
    val cameraFocusX: Float,
    val cameraFocusY: Float,
    val cameraShakeX: Float,
    val cameraShakeY: Float,
    val grayscaleFilter: Boolean,
    val leftState: CharacterPoseState,
    val rightState: CharacterPoseState,
    val activeBubble: CutawayBubble?,
    val triggerSfx: String?
)

private data class PunchlineVisualRule(
    val keywords: List<String>,
    val stageObject: String? = null,
    val bubble: CutawayBubble? = null,
    val emotion: String? = null,
    val cam: String? = null,
    val sfx: String? = null
)

private data class ParsedScriptCue(
    val sceneId: Int,
    val bg: String,
    val light: String,
    val speaker: String,
    val text: String,
    val prop: String,
    val cam: String?,
    val sfx: String
)

private data class SilenceGap(val mid: Float, val dur: Float)

class UltraSmartDirector(
    context: Context,
    private val customAssetRepository: CustomAssetRepository? = null
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var plan: DirectorPlan? = null
    private var lastCueIdx: Int = -1
    private var lastEvaluatedSec: Float = -10f
    private var smoothZoom: Float = 1.0f
    private var smoothFocusX: Float = 640f
    private var smoothFocusY: Float = 360f
    private var lastSfxFiredAt: Float = -99f
    private val learnedAssets = ConcurrentHashMap<String, String>()

    init {
        loadLearnedAssets()
    }

    private fun loadLearnedAssets() {
        runCatching {
            val saved = prefs.getString(PREFS_URI_MAP_KEY, null)
            if (!saved.isNullOrBlank()) {
                val obj = JSONObject(saved)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val uri = obj.optString(key)
                    if (key.isNotBlank() && uri.isNotBlank()) {
                        val norm = CustomAssetRepository.normalizeAssetId(key).ifBlank { key }
                        learnedAssets[norm] = uri
                        globalLearnedUriCache[norm] = uri
                    }
                }
            }
        }
    }

    private fun saveLearnedAsset(id: String, svgDataUri: String, categoryTag: String = "stage_object") {
        val norm = CustomAssetRepository.normalizeAssetId(id).ifBlank { id }
        learnedAssets[norm] = svgDataUri
        globalLearnedUriCache[norm] = svgDataUri

        runCatching {
            val obj = JSONObject()
            learnedAssets.forEach { (k, v) -> obj.put(k, v) }
            prefs.edit().putString(PREFS_URI_MAP_KEY, obj.toString()).apply()
        }

        // Rasterize & mirror into CustomAssetRepository so it renders seamlessly and appears in Assets tab
        val svgXml = decodeSvgDataUri(svgDataUri)
        if (!svgXml.isNullOrBlank()) {
            val displayName = norm.split('_').joinToString(" ") { part ->
                part.replaceFirstChar { it.uppercase() }
            }
            val preset = AutoAssetDesigner.inferMotionPreset(
                AutoAssetDesigner.MissingAssetSpec(norm, displayName, categoryTag)
            )
            val saved = customAssetRepository?.saveGeneratedSvgAsset(
                assetId = norm,
                displayName = displayName,
                svgXml = svgXml,
                categoryTag = categoryTag,
                sourceLabel = "Director SVG",
                motionPreset = preset
            )
            if (saved == null) {
                CustomSvgRasterizer.rasterizeSvgToBitmap(
                    svgXml,
                    targetSizePx = if (categoryTag == "bg") 768 else 512
                )?.let { bmp ->
                    globalLearnedBitmapCache[norm] = bmp
                }
            }
        }
    }

    fun getLearnedAssetUri(id: String): String? {
        val norm = CustomAssetRepository.normalizeAssetId(id).ifBlank { id }
        return learnedAssets[norm] ?: globalLearnedUriCache[norm]
    }

    fun getCurrentPlan(): DirectorPlan? = plan

    fun loadPlan(existingPlan: DirectorPlan?) {
        plan = existingPlan
        resetPlaybackState()
    }

    fun resetPlaybackState() {
        lastCueIdx = -1
        lastEvaluatedSec = -10f
        smoothZoom = 1.0f
        smoothFocusX = 640f
        smoothFocusY = 360f
        lastSfxFiredAt = -99f
    }

    fun normalizeSpeaker(raw: String?): String {
        val clean = (raw ?: "").trim().lowercase()
        for ((alias, canonical) in SPEAKER_ALIASES) {
            if (clean == alias || clean.contains(alias)) return canonical
        }
        return raw?.trim()?.takeIf { it.isNotEmpty() } ?: "Pradhan Ji"
    }

    /**
     * MASTER ENTRYPOINT: Accepts Director JSON (primary) OR Script + PCM Audio Analysis,
     * validates every rule (distinct cast, locked backgrounds, empty hands by default,
     * 20ms RMS silence-gap alignment, punchline splitting), auto-designs unknown SVG assets,
     * and returns a broadcast-ready DirectorPlan with ZERO external API calls.
     */
    fun buildPlan(
        directorJsonRaw: String? = null,
        scriptText: String? = null,
        lipSyncAnalysis: AudioLipSyncAnalysis? = null,
        totalDurationSec: Float? = null
    ): DirectorPlan {
        val parsedRoot = directorJsonRaw?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            parseJsonRoot(raw)
        }
        val jsonDuration = parsedRoot?.optDouble("total_duration", Double.NaN)
            ?.takeIf { !it.isNaN() && it > 0.0 }?.toFloat()
            ?: parsedRoot?.optDouble("total_duration_sec", Double.NaN)
                ?.takeIf { !it.isNaN() && it > 0.0 }?.toFloat()

        val duration = (totalDurationSec?.takeIf { it > 0.5f } ?: jsonDuration ?: 60f).coerceAtLeast(2f)
        val title = parsedRoot?.optString("episode_title")
            ?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsedRoot?.optString("title")?.trim()?.takeIf { it.isNotEmpty() }
            ?: "GramToon Panchayat Comedy Episode"

        val rawScenesArray = parsedRoot?.optJSONArray("scenes")
        val cues: List<DirectedCue> = when {
            rawScenesArray != null && rawScenesArray.length() > 0 ->
                sanitizeJsonCues(rawScenesArray, duration)
            !scriptText.isNullOrBlank() ->
                directFromScript(scriptText, duration, lipSyncAnalysis)
            else -> emptyList()
        }

        // Scan for any unknown assets and auto-design + save crisp cartoon SVG fallbacks locally
        val missing = linkedSetOf<String>()
        cues.forEach { c ->
            val candidates = buildList {
                add(c.bg to "bg")
                add(c.prop to "prop")
                c.stage_objects.forEach { obj -> add(obj to "stage_object") }
            }
            candidates.forEach { (rawId, categoryTag) ->
                val norm = CustomAssetRepository.normalizeAssetId(rawId)
                if (norm.isNotBlank() && norm != "none" && norm !in BUILTIN_ASSETS &&
                    !learnedAssets.containsKey(norm) && CustomAssetRepository.getRegisteredAsset(norm) == null
                ) {
                    missing.add(norm)
                    saveLearnedAsset(norm, synthesizeCartoonSvg(norm, categoryTag), categoryTag)
                }
            }
        }

        val built = DirectorPlan(
            episode_title = title,
            total_duration = round2(duration),
            scenes = cues,
            missing_assets = missing.toList()
        )
        plan = built
        resetPlaybackState()
        return built
    }

    /**
     * Synchronizes UltraSmartDirector with an already-constructed ComedyEpisode
     * (e.g. initial sample episode or after timeline edits) so evaluateFrame() stays active.
     */
    fun loadPlanFromEpisode(episode: ComedyEpisode, customRigs: List<CharacterRig> = emptyList()): DirectorPlan {
        val cues = mutableListOf<DirectedCue>()
        var cursorSec = 0f
        episode.scenes.forEachIndexed { sIdx, scene ->
            val sceneNum = Regex("(\\d+)").find(scene.sceneId)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: (sIdx + 1)
            val sortedPlacements = scene.charactersPresent.sortedBy { it.xNorm }
            val leftName = sortedPlacements.firstOrNull()?.let { CharacterCatalog.findById(it.characterId, customRigs).name } ?: "Pradhan Ji"
            var rightName = sortedPlacements.getOrNull(1)?.let { CharacterCatalog.findById(it.characterId, customRigs).name } ?: "Sachiv Ji"
            if (leftName.equals(rightName, ignoreCase = true)) {
                rightName = if (leftName == "Sachiv Ji") "Pradhan Ji" else "Sachiv Ji"
            }
            scene.dialogueLines.forEach { line ->
                val start = if (line.endSec > line.startSec) line.startSec else cursorSec
                val end = if (line.endSec > line.startSec) line.endSec else (start + (line.pauseBeforeMs + line.durationMs) / 1000f)
                cursorSec = end
                val spkName = normalizeSpeaker(CharacterCatalog.findById(line.speakerId, customRigs).name)
                val activeSpk = when {
                    spkName.equals(leftName, ignoreCase = true) -> leftName
                    spkName.equals(rightName, ignoreCase = true) -> rightName
                    else -> leftName
                }
                val mergedStageObjects = (scene.stageObjects + line.stageObjects).distinct()
                cues.add(
                    DirectedCue(
                        scene_id = sceneNum,
                        start_sec = round2(start),
                        end_sec = round2(max(end, start + 0.25f)),
                        bg = scene.backgroundId.ifBlank { "panchayat_bhawan" },
                        light = scene.lighting.name.lowercase(),
                        left_character = leftName,
                        right_character = rightName,
                        active_speaker = activeSpk,
                        text = line.text,
                        emotion = toDirectorEmotion(line.emotion),
                        action = toDirectorAction(line.action),
                        prop = line.propId?.takeIf { it.isNotBlank() } ?: "none",
                        cam = toDirectorCam(line.cameraCue),
                        sfx = line.sfxId?.takeIf { it.isNotBlank() } ?: "none",
                        stage_objects = mergedStageObjects,
                        cutaway_bubble = line.cutawayBubble
                    )
                )
            }
        }
        val totalDur = cues.lastOrNull()?.end_sec ?: (episode.totalDurationMs / 1000f).coerceAtLeast(2f)
        val built = DirectorPlan(
            episode_title = episode.title.ifBlank { "GramToon Comedy Episode" },
            total_duration = round2(totalDur),
            scenes = cues,
            missing_assets = emptyList()
        )
        plan = built
        resetPlaybackState()
        return built
    }

    /**
     * Converts a built DirectorPlan into a ComedyEpisode so the Timeline, Scene Inspector,
     * YouTube Dashboard, and VideoExporter stay 100% locked to UltraSmartDirector.
     */
    fun toComedyEpisode(
        directorPlan: DirectorPlan,
        customRigs: List<CharacterRig> = emptyList(),
        fallbackTitle: String? = null
    ): ComedyEpisode {
        val grouped = LinkedHashMap<Int, MutableList<DirectedCue>>()
        directorPlan.scenes.forEach { cue ->
            grouped.getOrPut(cue.scene_id) { mutableListOf() }.add(cue)
        }

        val scenes = grouped.entries.mapIndexed { sIdx, (sceneNum, cueList) ->
            val first = cueList.first()
            val last = cueList.last()
            val leftRig = resolveCharacterRig(first.left_character, customRigs, "pradhan_ji")
            var rightRig = resolveCharacterRig(first.right_character, customRigs, "sachiv_ji")
            if (leftRig.id == rightRig.id) {
                rightRig = CharacterCatalog.findById(
                    if (leftRig.id == "sachiv_ji") "pradhan_ji" else "sachiv_ji",
                    customRigs
                )
            }
            val lighting = LightingMode.fromString(first.light)
            val weather = when (lighting) {
                LightingMode.RAIN -> "rain"
                LightingMode.NIGHT -> "fireflies"
                else -> "none"
            }

            val dialogueLines = cueList.mapIndexed { lIdx, cue ->
                val isLeft = cue.active_speaker.equals(cue.left_character, ignoreCase = true)
                val speakerRig = if (isLeft) leftRig else rightRig
                val listenerRig = if (isLeft) rightRig else leftRig
                val durMs = ((cue.end_sec - cue.start_sec) * 1000f).toLong().coerceAtLeast(300L)
                val camCue = toCameraCue(cue.cam)
                val cleanProp = cue.prop.trim().takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                val cleanSfx = cue.sfx.trim().takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }

                DialogueLine(
                    id = "usd_s${sceneNum}_l${lIdx + 1}",
                    speakerId = speakerRig.id,
                    text = cue.text,
                    emotion = fromDirectorEmotion(cue.emotion),
                    action = fromDirectorAction(cue.action),
                    propId = cleanProp,
                    stageObjects = cue.stage_objects,
                    cutawayBubble = cue.cutaway_bubble,
                    pauseBeforeMs = 0L,
                    durationMs = durMs,
                    startSec = cue.start_sec,
                    endSec = cue.end_sec,
                    cameraCue = camCue,
                    reactionTargetId = listenerRig.id,
                    sfxId = cleanSfx,
                    explicitSfx = cleanSfx != null,
                    explicitBwFreeze = camCue == CameraCue.AWKWARD_FREEZE_BW,
                    explicitCameraCue = true
                )
            }

            ComedyScene(
                sceneId = "scene_${sceneNum.toString().padStart(2, '0')}",
                title = "Scene $sceneNum • ${formatBgLabel(first.bg)}",
                backgroundId = first.bg.ifBlank { "panchayat_bhawan" },
                lighting = lighting,
                weatherEffect = weather,
                ambientSfxId = if (lighting == LightingMode.NIGHT) "crickets_night" else "village_birds",
                startSec = first.start_sec,
                endSec = last.end_sec,
                backgroundLocked = true,
                stageObjects = emptyList(),
                charactersPresent = listOf(
                    SceneCharacterPlacement(characterId = leftRig.id, xNorm = 0.27f, facingRight = true, propId = null),
                    SceneCharacterPlacement(characterId = rightRig.id, xNorm = 0.73f, facingRight = false, propId = null)
                ),
                dialogueLines = dialogueLines
            )
        }

        val epTitle = directorPlan.episode_title.ifBlank { fallbackTitle ?: "GramToon Comedy Episode" }
        val leadId = scenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
        val coStarId = scenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"
        val totalMinutes = (directorPlan.total_duration / 60f).roundToInt().coerceIn(1, 20)

        return ComedyEpisode(
            episodeId = "usd_${System.currentTimeMillis()}",
            title = epTitle,
            subtitle = "UltraSmart Director • ${scenes.size} Scenes • ${directorPlan.scenes.size} Synced Cues",
            synopsis = "100% local UltraSmartDirector synced episode with waveform alignment & Panchayat cinematography.",
            targetDurationMinutes = totalMinutes,
            scenes = scenes,
            youtubeMetadata = YouTubeMetadata(
                title = "$epTitle | GramToon Village Comedy",
                description = "2D Indian village comedy animation directed by GramToon UltraSmartDirector.",
                tags = listOf("GramToon Studio", "Panchayat Comedy", "Indian 2D Animation"),
                thumbnailHookText = epTitle.uppercase().take(28),
                thumbnailSubtext = "${scenes.size} SCENES • VILLAGE COMEDY",
                leadCharacterId = leadId,
                coStarCharacterId = coStarId
            )
        )
    }

    fun buildScriptTextFromPlan(directorPlan: DirectorPlan): String {
        val sb = StringBuilder()
        var lastSceneId = -1
        directorPlan.scenes.forEach { cue ->
            if (cue.scene_id != lastSceneId) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append("[SCENE ${cue.scene_id} | bg: ${cue.bg} | light: ${cue.light}]\n")
                lastSceneId = cue.scene_id
            }
            sb.append("${cue.active_speaker}: ${cue.text}")
            if (cue.prop != "none" && cue.prop.isNotBlank()) sb.append(" [prop: ${cue.prop}]")
            if (cue.cam != "wide_2shot" && cue.cam.isNotBlank()) sb.append(" [cam: ${cue.cam}]")
            if (cue.sfx != "none" && cue.sfx.isNotBlank()) sb.append(" [sfx: ${cue.sfx}]")
            sb.append("\n")
        }
        return sb.toString().trim()
    }

    /**
     * PER-FRAME CHOREOGRAPHY: Call every animation frame with current media time
     * and real-time voice amplitude (`0..1`).
     */
    fun evaluateFrame(
        currentTimeSec: Float,
        voiceLevel01: Float,
        isPlaying: Boolean
    ): FrameChoreography? {
        val activePlan = plan ?: return null
        if (activePlan.scenes.isEmpty()) return null

        var idx = activePlan.scenes.indexOfFirst { c ->
            currentTimeSec >= c.start_sec && currentTimeSec < c.end_sec
        }
        if (idx == -1) {
            idx = if (currentTimeSec >= activePlan.total_duration) activePlan.scenes.lastIndex else 0
        }
        val cue = activePlan.scenes[idx]

        // Reset SFX guard on manual seek backward so replayed cues trigger their SFX cleanly
        val jumped = abs(currentTimeSec - lastEvaluatedSec) > 1.25f
        if (currentTimeSec < lastSfxFiredAt - 0.5f) {
            lastSfxFiredAt = -99f
        }
        lastEvaluatedSec = currentTimeSec

        var triggerSfx: String? = null
        if (idx != lastCueIdx) {
            lastCueIdx = idx
            if (isPlaying && cue.sfx.isNotBlank() && cue.sfx != "none" && (currentTimeSec - lastSfxFiredAt) > 1.5f) {
                triggerSfx = cue.sfx
                lastSfxFiredAt = currentTimeSec
            }
        }

        val speakerIsLeft = cue.active_speaker.equals(cue.left_character, ignoreCase = true)
        val leftSpeaking = isPlaying && speakerIsLeft
        val rightSpeaking = isPlaying && cue.active_speaker.equals(cue.right_character, ignoreCase = true)

        // Smooth cinematic camera target (lerped every frame for TV-like camera feel)
        var targetZoom = 1.0f
        var targetX = 640f
        var targetY = 380f
        when (cue.cam) {
            "medium_closeup_speaker", "deadpan_zoom_in" -> {
                targetZoom = if (cue.cam == "deadpan_zoom_in") 1.28f else 1.18f
                targetX = if (speakerIsLeft) 430f else 850f
                targetY = 365f
            }
            "reaction_closeup_listener", "whip_pan_reaction" -> {
                targetZoom = 1.24f
                targetX = if (speakerIsLeft) 850f else 430f
                targetY = 365f
            }
        }

        if (jumped) {
            smoothZoom = targetZoom
            smoothFocusX = targetX
            smoothFocusY = targetY
        } else {
            smoothZoom += (targetZoom - smoothZoom) * 0.08f
            smoothFocusX += (targetX - smoothFocusX) * 0.08f
            smoothFocusY += (targetY - smoothFocusY) * 0.08f
        }

        val elapsedInCue = (currentTimeSec - cue.start_sec).coerceAtLeast(0f)
        val shakeAmt = if (cue.cam == "comic_shake" && elapsedInCue < 0.6f) {
            (1f - elapsedInCue / 0.6f) * 11f
        } else 0f

        val mouth = when {
            !isPlaying || voiceLevel01 < 0.06f -> MouthShape.REST
            voiceLevel01 < 0.18f -> MouthShape.E
            voiceLevel01 < 0.34f -> MouthShape.O
            else -> MouthShape.A
        }

        fun makePose(charId: String, speaking: Boolean, gazeDir: Int): CharacterPoseState {
            val listenerEmotion = if (cue.emotion == "angry") "shocked" else "deadpan"
            return CharacterPoseState(
                id = charId,
                isSpeaking = speaking,
                emotion = if (speaking) cue.emotion else listenerEmotion,
                action = if (speaking) cue.action else "idle",
                prop = if (speaking) cue.prop else "none",
                mouthShape = if (speaking) mouth else MouthShape.REST,
                headNodDeg = if (speaking) {
                    sin(currentTimeSec * 7.5f) * (3f + voiceLevel01 * 8f)
                } else {
                    sin(currentTimeSec * 1.4f) * 1.2f
                },
                armGestureAmt = if (speaking) min(1f, 0.25f + voiceLevel01 * 1.4f) else 0f,
                eyeGazeDir = gazeDir,
                blinkClosed = floor(currentTimeSec * 2.2f + if (gazeDir > 0) 0f else 4f).toInt() % 13 == 0,
                breathOffset = sin(currentTimeSec * 2.4f + if (gazeDir > 0) 0f else 1.5f) * 2.2f
            )
        }

        return FrameChoreography(
            cue = cue,
            cameraZoom = smoothZoom,
            cameraFocusX = smoothFocusX,
            cameraFocusY = smoothFocusY,
            cameraShakeX = if (shakeAmt > 0f) sin(currentTimeSec * 90f) * shakeAmt else 0f,
            cameraShakeY = if (shakeAmt > 0f) cos(currentTimeSec * 110f) * shakeAmt else 0f,
            grayscaleFilter = cue.cam == "awkward_freeze_bw" && elapsedInCue < 1.2f,
            leftState = makePose(cue.left_character, leftSpeaking, +1),
            rightState = makePose(cue.right_character, rightSpeaking, -1),
            activeBubble = if (cue.cutaway_bubble != null && elapsedInCue < 3.5f) cue.cutaway_bubble else null,
            triggerSfx = triggerSfx
        )
    }

    // =========================================================================
    // INTERNAL JSON SANITIZER & SCRIPT DIRECTING ENGINE
    // =========================================================================

    private fun parseJsonRoot(rawJson: String): JSONObject? {
        val cleaned = rawJson.trim()
            .removePrefix("\uFEFF")
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return runCatching {
            if (cleaned.startsWith("[")) {
                JSONObject().apply { put("scenes", JSONArray(cleaned)) }
            } else {
                JSONObject(cleaned)
            }
        }.getOrNull()
    }

    private fun sanitizeJsonCues(rawScenes: JSONArray, totalDur: Float): List<DirectedCue> {
        var lastSfxTime = -20f
        val count = rawScenes.length().coerceAtLeast(1)
        val out = ArrayList<DirectedCue>(count)

        for (idx in 0 until rawScenes.length()) {
            val s = rawScenes.optJSONObject(idx) ?: continue
            val left = normalizeSpeaker(
                s.optString("left_character").ifBlank {
                    s.optString("active_speaker").ifBlank { s.optString("speaker").ifBlank { "Pradhan Ji" } }
                }
            )
            var right = normalizeSpeaker(s.optString("right_character").ifBlank { "Sachiv Ji" })
            if (left == right) right = if (left == "Sachiv Ji") "Pradhan Ji" else "Sachiv Ji"

            val speaker = normalizeSpeaker(
                s.optString("active_speaker").ifBlank { s.optString("speaker").ifBlank { left } }
            )
            val start = if (s.has("start_sec") && !s.isNull("start_sec")) {
                s.optDouble("start_sec", (idx.toDouble() / count) * totalDur).toFloat()
            } else {
                (idx.toFloat() / count) * totalDur
            }
            val end = if (s.has("end_sec") && !s.isNull("end_sec")) {
                s.optDouble("end_sec", ((idx + 1).toDouble() / count) * totalDur).toFloat()
            } else {
                ((idx + 1).toFloat() / count) * totalDur
            }

            // Enforce SFX restraint (no spam within 6 seconds unless explicit gap passes)
            var sfx = s.optString("sfx").trim().ifBlank { "none" }
            if (sfx != "none" && (start - lastSfxTime) < 6.0f) sfx = "none"
            if (sfx != "none") lastSfxTime = start

            val stageObjects = mutableListOf<String>()
            val stageArr = s.optJSONArray("stage_objects")
            if (stageArr != null) {
                for (k in 0 until stageArr.length()) {
                    val token = stageArr.optString(k).trim()
                    if (token.isNotEmpty() && !token.equals("none", ignoreCase = true)) {
                        stageObjects.add(token)
                    }
                }
            }

            val bubble = parseCutawayBubble(s.opt("cutaway_bubble"))
            val rawText = s.optString("text", "").replace(Regex("\\[[^\\]]+\\]"), "").trim()
            val rawBg = s.optString("bg").trim().ifBlank { "panchayat_bhawan" }
            val rawLight = normalizeLight(s.optString("light"))
            val rawEmotion = normalizeEmotion(s.optString("emotion"), CHARACTER_DEFAULT_PERSONALITY[speaker] ?: "neutral")
            val rawAction = normalizeAction(s.optString("action"), if (speaker == "Sachiv Ji") "idle" else "explain")
            val rawProp = s.optString("prop").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: "none"
            val rawCam = normalizeCam(s.optString("cam"), if (idx == 0) "wide_2shot" else "medium_closeup_speaker")

            out.add(
                DirectedCue(
                    scene_id = s.optInt("scene_id", 1).coerceAtLeast(1),
                    start_sec = round2(start.coerceAtLeast(0f)),
                    end_sec = round2(max(end, start + 0.25f)),
                    bg = rawBg,
                    light = rawLight,
                    left_character = left,
                    right_character = right,
                    active_speaker = if (speaker == left || speaker == right) speaker else left,
                    text = rawText,
                    emotion = rawEmotion,
                    action = rawAction,
                    prop = rawProp,
                    cam = rawCam,
                    sfx = sfx,
                    stage_objects = stageObjects,
                    cutaway_bubble = bubble
                )
            )
        }
        return out
    }

    private fun parseCutawayBubble(raw: Any?): CutawayBubble? {
        if (raw == null || raw == JSONObject.NULL) return null
        if (raw is JSONObject) {
            val label = raw.optString("label").trim()
            val icon = raw.optString("icon").trim()
            val assetId = raw.optString("asset_id").ifBlank { raw.optString("assetId") }.trim().takeIf { it.isNotEmpty() }
            if (label.isBlank() && icon.isBlank()) return null
            return CutawayBubble(label = label.ifBlank { icon }, icon = icon, assetId = assetId)
        }
        return null
    }

    /**
     * Directs raw/tagged script with real 20ms RMS silence-gap alignment & punchline splitting.
     */
    private fun directFromScript(
        scriptText: String,
        totalDur: Float,
        lipSyncAnalysis: AudioLipSyncAnalysis?
    ): List<DirectedCue> {
        val rawLines = scriptText.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        var sceneId = 1
        var curBg = "panchayat_bhawan"
        var curLight = "day"
        var curDefaultProp = "none"

        val parsed = mutableListOf<ParsedScriptCue>()
        val pipeHeaderRegex = Regex("^\\[SCENE\\s+(\\d+)\\s*\\|(.*)\\]$", RegexOption.IGNORE_CASE)
        val colonHeaderRegex = Regex("^\\[SCENE\\s+(\\d+)\\s*:(.*)\\]$", RegexOption.IGNORE_CASE)
        val sfxRegex = Regex("\\[sfx:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        val camRegex = Regex("\\[cam:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        val propRegex = Regex("\\[prop:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        val stripTagsRegex = Regex("\\[[^\\]]+\\]")

        for (line in rawLines) {
            val sm = pipeHeaderRegex.matchEntire(line)
            if (sm != null) {
                sceneId = sm.groupValues[1].toIntOrNull() ?: sceneId
                curDefaultProp = "none"
                for (kv in sm.groupValues[2].split('|')) {
                    val colonIdx = kv.indexOf(':')
                    if (colonIdx > 0) {
                        val k = kv.substring(0, colonIdx).trim().lowercase()
                        val v = kv.substring(colonIdx + 1).trim()
                        if (k == "bg" && v.isNotEmpty()) curBg = v
                        if (k == "light" && v.isNotEmpty()) curLight = normalizeLight(v)
                        if (k == "prop" && v.isNotEmpty()) curDefaultProp = v
                    }
                }
                continue
            }

            // Also support legacy `[SCENE 1: panchayat_bhawan | day]` format cleanly
            val cm = colonHeaderRegex.matchEntire(line)
            if (cm != null) {
                sceneId = cm.groupValues[1].toIntOrNull() ?: sceneId
                curDefaultProp = "none"
                val parts = cm.groupValues[2].split('|').map { it.trim() }.filter { it.isNotEmpty() }
                parts.forEachIndexed { pIdx, part ->
                    if (part.contains(':')) {
                        val k = part.substringBefore(':').trim().lowercase()
                        val v = part.substringAfter(':').trim()
                        if (k == "bg" && v.isNotEmpty()) curBg = v
                        if (k == "light" && v.isNotEmpty()) curLight = normalizeLight(v)
                        if (k == "prop" && v.isNotEmpty()) curDefaultProp = v
                    } else if (pIdx == 0) {
                        curBg = ScriptEntityDetector.resolveKnownBackgroundIdOrNull(part)
                            ?: CustomAssetRepository.normalizeAssetId(part).ifBlank { curBg }
                    } else if (pIdx == 1) {
                        curLight = normalizeLight(part)
                    }
                }
                continue
            }

            if (line.contains(':')) {
                val idx = line.indexOf(':')
                val speaker = normalizeSpeaker(line.substring(0, idx))
                val rest = line.substring(idx + 1)
                val sfxM = sfxRegex.find(rest)
                val camM = camRegex.find(rest)
                val propM = propRegex.find(rest)
                val cleanText = rest.replace(stripTagsRegex, "").trim()
                if (cleanText.isNotEmpty()) {
                    parsed.add(
                        ParsedScriptCue(
                            sceneId = sceneId,
                            bg = curBg,
                            light = curLight,
                            speaker = speaker,
                            text = cleanText,
                            prop = propM?.groupValues?.getOrNull(1)?.trim()?.ifBlank { curDefaultProp } ?: curDefaultProp,
                            cam = camM?.groupValues?.getOrNull(1)?.trim()?.let { normalizeCam(it, "medium_closeup_speaker") },
                            sfx = sfxM?.groupValues?.getOrNull(1)?.trim()?.ifBlank { "none" } ?: "none"
                        )
                    )
                }
            }
        }

        if (parsed.isEmpty()) return emptyList()

        // Align boundaries to real 20ms RMS audio silence gaps if analysis is available
        val boundaries = computeAlignedBoundaries(parsed.map { it.text }, totalDur, lipSyncAnalysis)

        // Group cast per scene so left != right and stays stable throughout the scene
        val sceneCast = HashMap<Int, Pair<String, String>>()
        for (p in parsed) {
            if (!sceneCast.containsKey(p.sceneId)) {
                val uniq = parsed.filter { it.sceneId == p.sceneId }.map { it.speaker }.distinct()
                val l = uniq.getOrNull(0) ?: "Pradhan Ji"
                val r = uniq.getOrNull(1)?.takeIf { it != l } ?: if (l == "Sachiv Ji") "Pradhan Ji" else "Sachiv Ji"
                sceneCast[p.sceneId] = l to r
            }
        }

        val finalCues = ArrayList<DirectedCue>(parsed.size + 4)
        var lastSfxAt = -20f

        parsed.forEachIndexed { i, p ->
            val (st, en) = boundaries[i]
            val (left, right) = sceneCast[p.sceneId] ?: ("Pradhan Ji" to "Sachiv Ji")
            val isSceneStart = i == 0 || parsed[i - 1].sceneId != p.sceneId

            // Detect punchline keyword & split long lines so bubbles never appear early!
            var hitRule: PunchlineVisualRule? = null
            var hitPos = -1
            val lowerText = p.text.lowercase()
            for (rule in PUNCHLINE_VISUAL_RULES) {
                for (kw in rule.keywords) {
                    val pos = lowerText.indexOf(kw.lowercase())
                    if (pos != -1) {
                        hitRule = rule
                        hitPos = pos
                        break
                    }
                }
                if (hitRule != null) break
            }

            val baseEmotion = CHARACTER_DEFAULT_PERSONALITY[p.speaker] ?: "neutral"
            val baseAction = when (baseEmotion) {
                "angry" -> "point"
                "deadpan" -> "idle"
                else -> "explain"
            }
            val baseCam = p.cam ?: when {
                isSceneStart -> "wide_2shot"
                i % 2 == 1 -> "medium_closeup_speaker"
                else -> "reaction_closeup_listener"
            }

            var chosenSfx = if (p.sfx != "none") p.sfx else (hitRule?.sfx ?: "none")
            if (chosenSfx != "none" && (st - lastSfxAt) < 10.0f) chosenSfx = "none"
            if (chosenSfx != "none") lastSfxAt = st

            if (hitRule != null && hitPos > p.text.length * 0.25f && (en - st) >= 4.0f) {
                val frac = min(0.76f, max(0.3f, hitPos.toFloat() / p.text.length.coerceAtLeast(1)))
                val splitT = round2(st + (en - st) * frac)
                finalCues.add(
                    DirectedCue(
                        scene_id = p.sceneId,
                        start_sec = st,
                        end_sec = splitT,
                        bg = p.bg,
                        light = p.light,
                        left_character = left,
                        right_character = right,
                        active_speaker = p.speaker,
                        text = p.text.substring(0, hitPos).trim().ifEmpty { p.text },
                        emotion = baseEmotion,
                        action = baseAction,
                        prop = p.prop,
                        cam = if (isSceneStart) "wide_2shot" else "medium_closeup_speaker",
                        sfx = "none",
                        stage_objects = emptyList(),
                        cutaway_bubble = null
                    )
                )
                finalCues.add(
                    DirectedCue(
                        scene_id = p.sceneId,
                        start_sec = splitT,
                        end_sec = en,
                        bg = p.bg,
                        light = p.light,
                        left_character = left,
                        right_character = right,
                        active_speaker = p.speaker,
                        text = p.text.substring(hitPos).trim().ifEmpty { p.text },
                        emotion = hitRule.emotion ?: baseEmotion,
                        action = baseAction,
                        prop = p.prop,
                        cam = hitRule.cam ?: baseCam,
                        sfx = chosenSfx,
                        stage_objects = hitRule.stageObject?.let { listOf(it) } ?: emptyList(),
                        cutaway_bubble = hitRule.bubble
                    )
                )
            } else {
                finalCues.add(
                    DirectedCue(
                        scene_id = p.sceneId,
                        start_sec = st,
                        end_sec = en,
                        bg = p.bg,
                        light = p.light,
                        left_character = left,
                        right_character = right,
                        active_speaker = p.speaker,
                        text = p.text,
                        emotion = hitRule?.emotion ?: baseEmotion,
                        action = baseAction,
                        prop = p.prop,
                        cam = hitRule?.cam ?: baseCam,
                        sfx = chosenSfx,
                        stage_objects = hitRule?.stageObject?.let { listOf(it) } ?: emptyList(),
                        cutaway_bubble = hitRule?.bubble
                    )
                )
            }
        }
        return finalCues
    }

    /**
     * 20ms RMS Silence-Gap Waveform Aligner (snaps dialogue transitions to real pauses).
     */
    private fun computeAlignedBoundaries(
        texts: List<String>,
        totalDur: Float,
        lipSyncAnalysis: AudioLipSyncAnalysis?
    ): List<Pair<Float, Float>> {
        val n = texts.size
        if (n == 0) return emptyList()
        val weights = texts.map { max(12, it.length).toFloat() }
        val sumW = weights.sum().coerceAtLeast(1f)

        val expected = ArrayList<Float>(max(0, n - 1))
        var acc = 0f
        for (i in 0 until n - 1) {
            acc += weights[i]
            expected.add((acc / sumW) * totalDur)
        }

        val gaps = mutableListOf<SilenceGap>()
        if (lipSyncAnalysis != null && lipSyncAnalysis.rmsLevels.isNotEmpty()) {
            val rmsArr = lipSyncAnalysis.rmsLevels
            val stepSec = lipSyncAnalysis.frameStepMs / 1000f
            val silenceThresh = lipSyncAnalysis.silenceThreshold.coerceIn(0.04f, 0.12f)
            var inGap = false
            var gStart = 0f
            for (f in rmsArr.indices) {
                val rms = rmsArr[f]
                if (rms < silenceThresh && !inGap) {
                    inGap = true
                    gStart = f * stepSec
                } else if (rms >= silenceThresh && inGap) {
                    inGap = false
                    val gEnd = f * stepSec
                    if ((gEnd - gStart) >= 0.18f) {
                        gaps.add(SilenceGap(mid = (gStart + gEnd) * 0.5f, dur = gEnd - gStart))
                    }
                }
            }
        }

        val pts = ArrayList<Float>(n + 1).apply { add(0f) }
        var prev = 0.5f
        for (expT in expected) {
            var bestMid = expT
            var bestScore = -1e9f
            for (g in gaps) {
                if (g.mid <= prev + 0.8f || g.mid >= totalDur - 0.8f) continue
                val dist = abs(g.mid - expT)
                if (dist <= 4.0f) {
                    val score = g.dur * 3.0f - dist * 0.45f
                    if (score > bestScore) {
                        bestScore = score
                        bestMid = g.mid
                    }
                }
            }
            bestMid = max(prev + 0.6f, min(totalDur - 0.6f, bestMid))
            pts.add(round2(bestMid))
            prev = bestMid
        }
        pts.add(round2(totalDur))

        return List(n) { i -> pts[i] to pts[i + 1] }
    }

    /**
     * Offline Auto-Asset Designer fallback: creates & saves a crisp cartoon SVG badge
     * (matching UltraSmartDirector._synthesizeCartoonSvg) as a data URI for any brand-new unknown asset ID.
     */
    private fun synthesizeCartoonSvg(assetId: String, categoryTag: String): String {
        val svg = if (categoryTag == "bg") {
            val bgDisplay = assetId.replace('_', ' ').split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            AutoAssetDesigner.generateProceduralFallbackSvg(
                AutoAssetDesigner.MissingAssetSpec(assetId, bgDisplay, "bg")
            )
        } else {
            val label = assetId.replace('_', ' ').split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
                .take(18)
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 220 120">
  <rect x="6" y="6" width="208" height="108" rx="22" fill="#fef3c7" stroke="#b45309" stroke-width="5"/>
  <text x="110" y="68" text-anchor="middle" font-family="sans-serif" font-size="20" font-weight="800" fill="#78350f">$label</text>
</svg>"""
        }
        return SVG_DATA_URI_PREFIX + URLEncoder.encode(svg, "UTF-8").replace("+", "%20")
    }

    private fun resolveCharacterRig(name: String, customRigs: List<CharacterRig>, fallbackId: String): CharacterRig {
        val norm = name.trim().lowercase()
        val all = customRigs + CharacterCatalog.starterPack50
        all.firstOrNull {
            it.name.equals(name, ignoreCase = true) ||
                it.id.equals(norm.replace(' ', '_'), ignoreCase = true)
        }?.let { return it }

        val mappedId = when {
            norm.contains("pradhan") -> "pradhan_ji"
            norm.contains("sachiv") -> "sachiv_ji"
            norm.contains("vikas") -> "vikas"
            norm.contains("banrakas") || norm.contains("bhushan") -> "banrakas"
            norm.contains("manju") -> "manju_devi"
            norm.contains("prahlad") -> "prahlad_chacha"
            norm.contains("rinki") -> "rinki"
            norm.contains("bdo") -> "bdo_sahab"
            norm.contains("daroga") -> "daroga_ji"
            else -> fallbackId
        }
        return CharacterCatalog.findById(mappedId, customRigs)
    }

    private fun formatBgLabel(bg: String): String {
        return bg.split('_').filter { it.isNotBlank() }.joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercase() }
        }.ifBlank { "Panchayat Bhawan" }
    }

    private fun normalizeLight(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "evening", "sunset", "dusk" -> "evening"
        "night" -> "night"
        "rain", "rainy", "monsoon" -> "rain"
        else -> "day"
    }

    private fun normalizeEmotion(raw: String?, fallback: String): String = when (raw?.trim()?.lowercase()) {
        "deadpan" -> "deadpan"
        "angry", "mad", "furious" -> "angry"
        "sarcastic", "smug", "skeptical" -> "sarcastic"
        "shocked", "surprised", "stunned" -> "shocked"
        "happy", "laugh", "joy", "excited" -> "happy"
        "neutral" -> "neutral"
        else -> fallback
    }

    private fun normalizeAction(raw: String?, fallback: String): String = when (raw?.trim()?.lowercase()) {
        "idle" -> "idle"
        "explain", "talk", "wave" -> "explain"
        "point" -> "point"
        "walk" -> "walk"
        "run" -> "run"
        "angry" -> "angry"
        else -> fallback
    }

    private fun normalizeCam(raw: String?, fallback: String): String = when (raw?.trim()?.lowercase()) {
        "wide_2shot", "wide_two_shot", "wide" -> "wide_2shot"
        "medium_closeup_speaker", "zoom_speaker", "zoom_left_speaker", "zoom_right_speaker", "zoom" -> "medium_closeup_speaker"
        "reaction_closeup_listener", "reaction_cut_to", "reaction_cut" -> "reaction_closeup_listener"
        "deadpan_zoom_in", "deadpan_zoom" -> "deadpan_zoom_in"
        "comic_shake", "shake" -> "comic_shake"
        "awkward_freeze_bw", "freeze_bw" -> "awkward_freeze_bw"
        "whip_pan_reaction", "whip_pan" -> "whip_pan_reaction"
        else -> fallback
    }

    private fun round2(value: Float): Float = (value * 100f).roundToInt() / 100f

    companion object {
        private const val PREFS_NAME = "GramToon_LearnedAssets"
        private const val PREFS_URI_MAP_KEY = "ultra_smart_learned_uris_json"
        private const val SVG_DATA_URI_PREFIX = "data:image/svg+xml;charset=utf-8,"

        private val globalLearnedUriCache = ConcurrentHashMap<String, String>()
        private val globalLearnedBitmapCache = ConcurrentHashMap<String, Bitmap>()

        val SPEAKER_ALIASES: Map<String, String> = linkedMapOf(
            "pradhan ji" to "Pradhan Ji",
            "प्रधान जी" to "Pradhan Ji",
            "pradhan" to "Pradhan Ji",
            "प्रधान" to "Pradhan Ji",
            "sachiv ji" to "Sachiv Ji",
            "सचिव जी" to "Sachiv Ji",
            "sachiv" to "Sachiv Ji",
            "सचिव" to "Sachiv Ji",
            "vikas" to "Vikas",
            "विकास" to "Vikas",
            "banrakas" to "Banrakas",
            "बनराकस" to "Banrakas",
            "bhushan" to "Banrakas",
            "भूषण" to "Banrakas",
            "manju devi" to "Manju Devi",
            "मंजू देवी" to "Manju Devi",
            "prahlad" to "Prahlad Chacha",
            "प्रह्लाद" to "Prahlad Chacha",
            "प्रहलाद" to "Prahlad Chacha",
            "rinki" to "Rinki",
            "रिंकी" to "Rinki",
            "bdo" to "BDO Sahab",
            "बीडीओ" to "BDO Sahab",
            "daroga" to "Daroga Ji",
            "दरोगा" to "Daroga Ji"
        )

        val CHARACTER_DEFAULT_PERSONALITY: Map<String, String> = mapOf(
            "Pradhan Ji" to "happy",
            "Sachiv Ji" to "deadpan",
            "Vikas" to "happy",
            "Banrakas" to "angry",
            "Manju Devi" to "sarcastic",
            "Prahlad Chacha" to "happy"
        )

        private val PUNCHLINE_VISUAL_RULES: List<PunchlineVisualRule> = listOf(
            PunchlineVisualRule(listOf("ड्रोन", "drone"), stageObject = "flying_drone", bubble = CutawayBubble("4K Drone", "🛸"), cam = "medium_closeup_speaker"),
            PunchlineVisualRule(listOf("बंदर", "monkey"), stageObject = "monkey", bubble = CutawayBubble("Bandar Alert!", "🐒"), emotion = "shocked", sfx = "boing_spring"),
            PunchlineVisualRule(listOf("गाय", "cow"), stageObject = "cow", bubble = CutawayBubble("ATM Mein Gaay!", "🐄"), emotion = "shocked", sfx = "record_scratch"),
            PunchlineVisualRule(listOf("भैंस", "buffalo"), stageObject = "buffalo", bubble = CutawayBubble("Bhains Parking!", "🐃"), emotion = "angry", sfx = "dramatic_thud"),
            PunchlineVisualRule(listOf("एटीएम", "atm"), stageObject = "atm_machine", bubble = CutawayBubble("Gaon Ka ATM", "🏧")),
            PunchlineVisualRule(listOf("गुलाब", "पंखुड़ियां", "पंखुड़ियाँ", "फूल", "petals"), stageObject = "falling_petals"),
            PunchlineVisualRule(listOf("लाउडस्पीकर", "डीजे", "dj"), stageObject = "dj_loudspeaker", cam = "comic_shake"),
            PunchlineVisualRule(listOf("जलेबी", "jalebi"), stageObject = "jalebi_stall", bubble = CutawayBubble("VIP Jalebi!", "🥨"), sfx = "rimshot_badumtss"),
            PunchlineVisualRule(listOf("अचार", "achaar"), bubble = CutawayBubble("Aam Ka Achaar", "🥭"), sfx = "boing_spring"),
            PunchlineVisualRule(listOf("पनीर", "paneer"), bubble = CutawayBubble("Drone Paneer!", "🧀"), emotion = "sarcastic", sfx = "rimshot_badumtss"),
            PunchlineVisualRule(listOf("राशन कार्ड", "ration"), bubble = CutawayBubble("Ration Card?!", "🪪"), emotion = "deadpan", cam = "awkward_freeze_bw", sfx = "record_scratch"),
            PunchlineVisualRule(listOf("रोबोट", "robot"), bubble = CutawayBubble("Robot Jhula!", "🤖"), emotion = "deadpan", cam = "deadpan_zoom_in"),
            PunchlineVisualRule(listOf("लौकी", "lauki"), bubble = CutawayBubble("Inami Lauki!", "🥒"), sfx = "pop_bubble"),
            PunchlineVisualRule(listOf("वाई-फाई", "wi-fi", "wifi"), bubble = CutawayBubble("Peepal Wi-Fi!", "📶"), cam = "deadpan_zoom_in")
        )

        val BUILTIN_ASSETS: Set<String> = setOf(
            // 12 Backgrounds
            "panchayat_bhawan", "village_chaupal", "chai_tapri", "khet_farm", "village_gali",
            "atm_cabin", "school_classroom", "primary_health_center", "police_thana",
            "village_mela", "bus_stand", "wedding_mandap",
            // 24 Stage Objects
            "flying_drone", "falling_petals", "wedding_lights", "dj_loudspeaker", "monkey",
            "cow", "buffalo", "village_dog", "goat", "crow_flock", "tractor", "bolero_jeep",
            "auto_rickshaw", "bicycle", "handpump", "water_tank", "transformer_sparks",
            "solar_panel", "generator", "atm_machine", "jalebi_stall", "charpai",
            "election_banner", "loudspeaker_pole",
            // 15 Props
            "none", "chai_cup", "govt_file", "lantern", "mic", "jhola", "lauki",
            "mobile_phone", "newspaper", "torch", "umbrella", "lathi", "cash_bundle",
            "sweets_box", "clipboard"
        )

        fun decodeSvgDataUri(uri: String?): String? {
            if (uri.isNullOrBlank()) return null
            if (!uri.startsWith(SVG_DATA_URI_PREFIX)) return null
            return runCatching {
                URLDecoder.decode(uri.removePrefix(SVG_DATA_URI_PREFIX), "UTF-8")
            }.getOrNull()
        }

        /**
         * Resolves & caches a rasterized Bitmap from any learned SVG data URI stored via
         * `director.getLearnedAssetUri(id)` so Canvas renderers never draw blanks for unknown IDs.
         */
        fun resolveLearnedAssetBitmap(assetId: String): Bitmap? {
            val norm = CustomAssetRepository.normalizeAssetId(assetId).ifBlank { assetId }
            CustomAssetRepository.getCachedBitmap(norm)?.let { return it }
            globalLearnedBitmapCache[norm]?.takeIf { !it.isRecycled }?.let { return it }
            val uri = globalLearnedUriCache[norm] ?: return null
            val svgXml = decodeSvgDataUri(uri) ?: return null
            return CustomSvgRasterizer.rasterizeSvgToBitmap(svgXml, targetSizePx = 512)?.also {
                globalLearnedBitmapCache[norm] = it
            }
        }

        fun fromDirectorEmotion(raw: String): Emotion = when (raw.lowercase()) {
            "angry" -> Emotion.ANGRY
            "sarcastic" -> Emotion.SARCASTIC
            "shocked" -> Emotion.SHOCKED
            "happy", "laugh" -> Emotion.LAUGH
            "deadpan" -> Emotion.DEADPAN
            else -> Emotion.DEADPAN
        }

        fun toDirectorEmotion(emotion: Emotion): String = when (emotion) {
            Emotion.ANGRY -> "angry"
            Emotion.SARCASTIC -> "sarcastic"
            Emotion.SHOCKED -> "shocked"
            Emotion.LAUGH -> "happy"
            Emotion.DEADPAN -> "deadpan"
            Emotion.CONFUSED -> "neutral"
        }

        fun fromDirectorAction(raw: String): CharacterAction = when (raw.lowercase()) {
            "point", "angry" -> CharacterAction.POINT
            "walk" -> CharacterAction.WALK
            "run" -> CharacterAction.RUN
            "explain" -> CharacterAction.IDLE
            else -> CharacterAction.IDLE
        }

        fun toDirectorAction(action: CharacterAction): String = when (action) {
            CharacterAction.POINT -> "point"
            CharacterAction.WALK -> "walk"
            CharacterAction.RUN -> "run"
            CharacterAction.WAVE -> "explain"
            CharacterAction.SIT, CharacterAction.IDLE -> "idle"
        }

        fun toCameraCue(cam: String): CameraCue = when (cam.lowercase()) {
            "wide_2shot" -> CameraCue.WIDE_TWO_SHOT
            "medium_closeup_speaker" -> CameraCue.ZOOM_SPEAKER
            "reaction_closeup_listener" -> CameraCue.REACTION_CUT_TO
            "deadpan_zoom_in" -> CameraCue.DEADPAN_ZOOM_IN
            "comic_shake" -> CameraCue.COMIC_SHAKE
            "awkward_freeze_bw" -> CameraCue.AWKWARD_FREEZE_BW
            "whip_pan_reaction" -> CameraCue.WHIP_PAN_REACTION
            else -> CameraCue.WIDE_TWO_SHOT
        }

        fun toDirectorCam(cue: CameraCue): String = when (cue) {
            CameraCue.WIDE, CameraCue.WIDE_TWO_SHOT, CameraCue.PAN,
            CameraCue.RAIN_STORM_OVERLAY, CameraCue.NIGHT_FIREFLIES_FX, CameraCue.SPEED_LINES_RUN -> "wide_2shot"
            CameraCue.ZOOM_SPEAKER, CameraCue.ZOOM_LEFT_SPEAKER, CameraCue.ZOOM_RIGHT_SPEAKER -> "medium_closeup_speaker"
            CameraCue.REACTION_CUT_TO -> "reaction_closeup_listener"
            CameraCue.DEADPAN_ZOOM_IN -> "deadpan_zoom_in"
            CameraCue.COMIC_SHAKE, CameraCue.SHAKE -> "comic_shake"
            CameraCue.AWKWARD_FREEZE_BW -> "awkward_freeze_bw"
            CameraCue.WHIP_PAN_REACTION -> "whip_pan_reaction"
        }
    }
}
