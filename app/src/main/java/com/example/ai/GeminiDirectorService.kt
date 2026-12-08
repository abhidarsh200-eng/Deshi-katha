package com.example.ai

import android.util.Log
import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.data.SampleEpisodeRepository
import com.example.engine.AudioAndLipSyncEngine
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.SceneCharacterPlacement
import com.example.model.VoiceoverTrack
import com.example.model.YouTubeMetadata
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val TAG = "GeminiDirectorService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class GeminiDirectorService {

    private val backgroundIds = AssetRegistry.backgrounds.map { it.id }
    private val propIds = AssetRegistry.props.map { it.id }
    private val sfxIds = AssetRegistry.sfx.map { it.id }
    private val cameraCueIds = CameraCue.allIds.filterNot { it == CameraCue.AWKWARD_FREEZE_BW.id }

    private val sceneItemSchema: Schema = Schema.obj(
        properties = mapOf(
            "scene_id" to Schema.string("Unique scene id e.g. scene_01"),
            "title" to Schema.string("Short scene title"),
            "background_id" to Schema.enumeration(backgroundIds, "Village background ID"),
            "lighting" to Schema.enumeration(listOf("day", "evening", "night", "rain"), "Scene lighting"),
            "weather_effect" to Schema.enumeration(listOf("none", "rain", "fireflies", "dust"), "Weather effect"),
            "ambient_sfx_id" to Schema.enumeration(sfxIds, "Ambient audio ID"),
            "characters_present" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "character_id" to Schema.string("Character preset ID from catalog"),
                        "x_norm" to Schema.double("Horizontal stage position between 0.18 and 0.84"),
                        "facing_right" to Schema.boolean("True if facing right"),
                        "prop_id" to Schema.string("Optional prop id or empty string", nullable = true)
                    ),
                    optionalProperties = listOf("prop_id")
                )
            ),
            "dialogue_lines" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "speaker_id" to Schema.string("Character preset ID speaking this line"),
                        "text" to Schema.string("Punchy Hinglish comedy dialogue line"),
                        "emotion" to Schema.enumeration(listOf("deadpan", "angry", "sarcastic", "confused", "laugh")),
                        "action" to Schema.enumeration(listOf("idle", "walk", "sit", "point", "wave", "run")),
                        "prop_id" to Schema.string("Optional prop ID held during line", nullable = true),
                        "pause_before_ms" to Schema.integer("Comedy timing pause in ms, e.g. 250 to 800"),
                        "camera_cue" to Schema.enumeration(cameraCueIds),
                        "reaction_target_id" to Schema.string("Character ID for reaction cut", nullable = true),
                        "sfx_id" to Schema.string("Optional Comedy SFX ID", nullable = true)
                    ),
                    optionalProperties = listOf("prop_id", "reaction_target_id", "sfx_id")
                )
            )
        )
    )

    private val episodeSchema: Schema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Catchy Hinglish episode title"),
            "subtitle" to Schema.string("Short episode subtitle e.g. Phulera Comedy Ep 02"),
            "synopsis" to Schema.string("2-sentence funny Hinglish summary"),
            "act_recap" to Schema.string("1-sentence continuity recap for the next act", nullable = true),
            "scenes" to Schema.array(items = sceneItemSchema),
            "youtube_title" to Schema.string("Click-worthy Hinglish YouTube title under 95 chars"),
            "youtube_description" to Schema.string("YouTube description with hashtags"),
            "youtube_tags" to Schema.array(Schema.string()),
            "thumbnail_hook_text" to Schema.string("Short punchy ALL-CAPS hook for thumbnail under 32 chars"),
            "thumbnail_subtext" to Schema.string("Short subtitle under 38 chars")
        ),
        optionalProperties = listOf("act_recap")
    )

    private val actContinuationSchema: Schema = Schema.obj(
        properties = mapOf(
            "act_recap" to Schema.string("1-sentence continuity recap of how this act ended"),
            "scenes" to Schema.array(items = sceneItemSchema)
        )
    )

    private val youtubeMetadataSchema: Schema = Schema.obj(
        properties = mapOf(
            "youtube_title" to Schema.string("Click-worthy Hinglish YouTube title"),
            "youtube_description" to Schema.string("Engaging Hinglish description with hashtags"),
            "youtube_tags" to Schema.array(Schema.string()),
            "thumbnail_hook_text" to Schema.string("Short bold thumbnail text under 32 chars"),
            "thumbnail_subtext" to Schema.string("Short subtext under 38 chars")
        )
    )

    private val audioTurnsSchema: Schema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Catchy Hinglish episode title for this audio"),
            "synopsis" to Schema.string("Short 1-2 sentence summary of the comedy conversation"),
            "dialogue_turns" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "start_sec" to Schema.double("Start time in seconds within this audio clip"),
                        "end_sec" to Schema.double("End time in seconds within this audio clip"),
                        "speaker_role" to Schema.string("Speaker role name e.g. Pradhan Ji, Sachiv Ji, Vikas, Banrakas, Gaon Ki Chachi, Chaiwala"),
                        "emotion" to Schema.enumeration(listOf("deadpan", "angry", "sarcastic", "confused", "laugh")),
                        "dialogue_summary" to Schema.string("Accurate Hinglish dialogue line or concise summary of what is spoken"),
                        "sfx_id" to Schema.string("Optional Comedy SFX ID for punchlines", nullable = true),
                        "suggested_background_id" to Schema.string("Optional village background ID", nullable = true)
                    ),
                    optionalProperties = listOf("sfx_id", "suggested_background_id")
                )
            )
        )
    )

    private val systemPrompt = content {
        text(
            """
            You are the lead Comedy Director for GramToon Studio, creating hilarious Indian village 2D animated episodes inspired by Panchayat.
            Write crisp, witty Hinglish dialogues with authentic dry deadpan humor, awkward pauses, petty village politics, and expressive reaction cuts.
            ONLY use character IDs from this approved catalog: ${CharacterCatalog.starterPack50.joinToString(", ") { it.id }}.
            ONLY use background IDs from: ${backgroundIds.joinToString(", ")}.
            ONLY use prop IDs from: ${propIds.joinToString(", ")}.
            ONLY use SFX IDs from: ${sfxIds.joinToString(", ")}.
            ONLY use camera_cue values from: ${cameraCueIds.joinToString(", ")}.
            Actively use dynamic comedy camera cues like deadpan_zoom_in, whip_pan_reaction, comic_shake, rain_storm_overlay, night_fireflies_fx, and speed_lines_run!
            Ensure every scene's dialogue speakers are also listed in characters_present with distinct x_norm positions (0.20, 0.50, 0.78).
            """.trimIndent()
        )
    }

    private fun episodeConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = episodeSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun actConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = actContinuationSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun youtubeConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = youtubeMetadataSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryDirectorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = episodeConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackDirectorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = episodeConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val primaryActModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = actConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackActModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = actConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun audioTurnsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = audioTurnsSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryYouTubeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = youtubeConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackYouTubeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = youtubeConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryAudioTurnsModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = audioTurnsConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackAudioTurnsModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = audioTurnsConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    /**
     * Generates a full comedy episode without output truncation!
     * - 1–3 min: 1 Act call (5–8 scenes)
     * - 5 min: 3 Sequential Act calls (~25–30 scenes total)
     * - 10 min: 5 Sequential Act calls (10–12 scenes per act, ~300 words each = 50–60 scenes total, ~10 minutes) merged into one seamless timeline!
     */
    suspend fun directEpisodeFromScript(
        storyIdea: String,
        targetMinutes: Int,
        onStreamProgress: (chars: Int, stageLabel: String) -> Unit = { _, _ -> }
    ): ComedyEpisode {
        val actPlan = when {
            targetMinutes >= 8 -> listOf(
                "Act 1/5: Village Hook & Problem Setup" to 10,
                "Act 2/5: Escalation & Chai Tapri Politics" to 10,
                "Act 3/5: Chaos, Misunderstanding & Rumors" to 10,
                "Act 4/5: Panchayat Sabha Trial & Shocking Twist" to 10,
                "Act 5/5: Hilarious Climax & Deadpan Epilogue" to 10
            )
            targetMinutes >= 5 -> listOf(
                "Act 1/3: Village Setup & Spark" to 9,
                "Act 2/3: Escalation & Village Chaos" to 9,
                "Act 3/3: Panchayat Climax & Punchline" to 9
            )
            targetMinutes >= 3 -> listOf("Full Episode (3 Min)" to 8)
            else -> listOf("Short Comedy Sketch (1 Min)" to 4)
        }

        val allScenes = mutableListOf<ComedyScene>()
        var totalChars = 0
        var episodeTitle = "Desi Village Comedy Episode"
        var episodeSubtitle = "AI Directed"
        var episodeSynopsis = "A GramToon Studio AI-directed Indian village comedy."
        var ytMeta = YouTubeMetadata(
            title = "GramToon Village Comedy",
            description = "Created with GramToon Studio #IndianComedy #VillageCartoon",
            tags = listOf("Indian comedy", "2D animation", "Panchayat style", "Hinglish cartoon"),
            thumbnailHookText = "GAON MEIN FULL COMEDY!",
            thumbnailSubtext = "GRAMTOON STUDIO ORIGINAL"
        )
        var runningRecap = ""

        actPlan.forEachIndexed { actIndex, (actTitle, scenesPerAct) ->
            val actNum = actIndex + 1
            val startSceneNum = allScenes.size + 1
            val endSceneNum = startSceneNum + scenesPerAct - 1
            val stageLabel = if (actPlan.size > 1) {
                "Directing Act $actNum/${actPlan.size} (Scenes $startSceneNum–$endSceneNum)..."
            } else {
                "Directing Hinglish scenes & camera cues..."
            }
            onStreamProgress(totalChars, stageLabel)

            val linesPerScene = if (actPlan.size >= 5) 3 else 4

            if (actIndex == 0) {
                val prompt = """
                    Create ${if (actPlan.size > 1) "ACT 1 of ${actPlan.size} ($actTitle)" else "a complete episode"} of a hilarious Panchayat-style Hinglish 2D comedy episode from this idea/script:
                    "$storyIdea"

                    Generate EXACTLY $scenesPerAct distinct scenes (scene_01 to scene_${scenesPerAct.toString().padStart(2, '0')}), with $linesPerScene punchy Hinglish dialogue lines per scene (~300 words total for this act).
                    Use varied village backgrounds, lighting shifts (day/evening/night/rain), props, dynamic camera_cue values (deadpan_zoom_in, whip_pan_reaction, comic_shake, speed_lines_run), and Comedy SFX cues (dholak_sting, dramatic_thud, boing_spring, wah_wah_sad, record_scratch, rimshot_badumtss).
                    ${if (actPlan.size > 1) "End this Act on a funny hook/cliffhanger so Act 2 can escalate seamlessly, and summarize it in act_recap." else ""}
                """.trimIndent()

                val rawJson = streamJson(primaryDirectorModel, fallbackDirectorModel, content { text(prompt) }) { chunkChars ->
                    onStreamProgress(totalChars + chunkChars, stageLabel)
                }
                totalChars += rawJson.length
                val root = JSONObject(rawJson)
                episodeTitle = root.optString("title", episodeTitle)
                episodeSubtitle = root.optString("subtitle", "AI Directed • ${targetMinutes}m Episode")
                episodeSynopsis = root.optString("synopsis", episodeSynopsis)
                runningRecap = root.optString("act_recap", "")
                val parsedScenes = parseScenesArray(root.optJSONArray("scenes"), sceneOffset = 0)
                allScenes.addAll(parsedScenes)

                val tagsArr = root.optJSONArray("youtube_tags") ?: JSONArray()
                val tags = (0 until tagsArr.length()).mapNotNull { tagsArr.optString(it).takeIf(String::isNotBlank) }
                val leadId = parsedScenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
                val coStarId = parsedScenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"
                ytMeta = YouTubeMetadata(
                    title = root.optString("youtube_title", episodeTitle),
                    description = root.optString("youtube_description", ytMeta.description),
                    tags = tags.ifEmpty { ytMeta.tags },
                    thumbnailHookText = root.optString("thumbnail_hook_text", ytMeta.thumbnailHookText),
                    thumbnailSubtext = root.optString("thumbnail_subtext", ytMeta.thumbnailSubtext),
                    leadCharacterId = leadId,
                    coStarCharacterId = coStarId
                )
            } else {
                val prompt = """
                    Continue the Panchayat-style Hinglish 2D comedy episode "$episodeTitle" based on story: "$storyIdea".
                    Previous Act Recap: "$runningRecap".
                    Now direct $actTitle!
                    Generate EXACTLY $scenesPerAct new scenes (scene_${startSceneNum.toString().padStart(2, '0')} to scene_${endSceneNum.toString().padStart(2, '0')}) with $linesPerScene punchy Hinglish lines per scene (~300 words for this act).
                    Keep comedy escalating with fresh village backgrounds, varied lighting (day/evening/night/rain), props, camera_cue effects (deadpan_zoom_in, whip_pan_reaction, comic_shake, rain_storm_overlay, night_fireflies_fx, speed_lines_run), and Comedy SFX IDs.
                    ${if (actNum == actPlan.size) "Deliver a hilarious satisfying Panchayat-style climax and final deadpan punchline!" else "End on a funny escalation hook for Act ${actNum + 1}."}
                """.trimIndent()

                val rawJson = streamJson(primaryActModel, fallbackActModel, content { text(prompt) }) { chunkChars ->
                    onStreamProgress(totalChars + chunkChars, stageLabel)
                }
                totalChars += rawJson.length
                val root = JSONObject(rawJson)
                val newRecap = root.optString("act_recap", "")
                if (newRecap.isNotBlank()) runningRecap = newRecap
                val parsedScenes = parseScenesArray(root.optJSONArray("scenes"), sceneOffset = allScenes.size)
                allScenes.addAll(parsedScenes)
            }
        }

        if (allScenes.isEmpty()) {
            throw IllegalStateException("AI Director returned 0 valid scenes. Please try refining your story prompt.")
        }

        val merged = ComedyEpisode(
            episodeId = "ep_${System.currentTimeMillis()}",
            title = episodeTitle,
            subtitle = "$episodeSubtitle • ${allScenes.size} Scenes",
            synopsis = episodeSynopsis,
            targetDurationMinutes = targetMinutes,
            scenes = allScenes,
            youtubeMetadata = ytMeta
        )

        // Stamp exact start_sec & end_sec timestamps across the entire merged timeline!
        return SampleEpisodeRepository.stampExactTimestamps(merged)
    }

    /**
     * Transcribes & directs an uploaded voiceover (.mp4 extracted voice / .mp3 / .wav).
     * For long audio files (e.g., 5–10 minutes), splits into sequential Acts so 50–60 scenes cover the ENTIRE audio duration
     * with explicit start_sec & end_sec timestamps summing up to exact audio.duration!
     */
    suspend fun directEpisodeFromVoiceover(
        audioBytes: ByteArray,
        mimeType: String,
        fileName: String,
        durationMs: Long,
        onStreamProgress: (chars: Int, stageLabel: String) -> Unit = { _, _ -> }
    ): ComedyEpisode {
        val durationSec = (durationMs / 1000L).toInt().coerceAtLeast(5)
        val safeMime = when {
            mimeType.startsWith("audio/") -> mimeType
            fileName.endsWith(".wav", ignoreCase = true) -> "audio/wav"
            else -> "audio/mpeg"
        }
        val canAttachInline = audioBytes.isNotEmpty() && audioBytes.size < 18 * 1024 * 1024

        // Determine how many sequential acts are needed to cover full audio duration without truncation
        val actCount = when {
            durationSec >= 420 -> 5 // 7–10+ min -> 5 sequential acts (~50 scenes)
            durationSec >= 240 -> 3 // 4–7 min -> 3 sequential acts (~30 scenes)
            durationSec >= 120 -> 2 // 2–4 min -> 2 sequential acts (~18 scenes)
            else -> 1
        }
        val scenesPerAct = if (actCount == 1) (durationSec / 10).coerceIn(4, 12) else 10

        val allScenes = mutableListOf<ComedyScene>()
        var totalChars = 0
        var title = fileName.substringBeforeLast('.').ifBlank { "Voiceover Comedy Episode" }
        var subtitle = "Audio-Synced • ${durationSec}s"
        var synopsis = "Synced 2D village comedy directed from uploaded audio."
        var ytMeta = YouTubeMetadata(
            title = "$title | Desi 2D Comedy",
            description = "Synced 2D Panchayat-style animation created with GramToon Studio.",
            tags = listOf("Indian comedy", "2D animation", "Panchayat style", "Hinglish cartoon"),
            thumbnailHookText = "FULL DESI COMEDY!",
            thumbnailSubtext = "AUDIO-SYNCED 2D EPISODE"
        )
        var recap = ""

        for (actIdx in 0 until actCount) {
            val actNum = actIdx + 1
            val windowStartSec = (actIdx * durationSec) / actCount
            val windowEndSec = ((actIdx + 1) * durationSec) / actCount
            val stageLabel = if (actCount > 1) {
                "Transcribing & directing Act $actNum/$actCount (${formatSec(windowStartSec)}–${formatSec(windowEndSec)})..."
            } else {
                "Transcribing voice & building synced 2D scenes..."
            }
            onStreamProgress(totalChars, stageLabel)

            if (actIdx == 0) {
                val promptContent = content {
                    if (canAttachInline) {
                        inlineData(audioBytes, safeMime)
                    }
                    text(
                        """
                        Listen to this uploaded comedy voiceover audio ("$fileName", total length ${durationSec}s).
                        Focus on the time segment from ${formatSec(windowStartSec)} to ${formatSec(windowEndSec)} (Act $actNum of $actCount).
                        Transcribe the Hinglish/Hindi comedy dialogues accurately and convert them into $scenesPerAct synced 2D Panchayat-style animation scenes (3–4 lines per scene).
                        Assign fitting characters from the catalog, expressive emotions, actions, props, dynamic camera_cue values (deadpan_zoom_in, whip_pan_reaction, comic_shake, speed_lines_run), and Comedy SFX cues matching the audio's comedic timing.
                        """.trimIndent()
                    )
                }
                val rawJson = streamJson(primaryDirectorModel, fallbackDirectorModel, promptContent) { c ->
                    onStreamProgress(totalChars + c, stageLabel)
                }
                totalChars += rawJson.length
                val root = JSONObject(rawJson)
                title = root.optString("title", title)
                subtitle = root.optString("subtitle", subtitle)
                synopsis = root.optString("synopsis", synopsis)
                recap = root.optString("act_recap", "")
                val parsed = parseScenesArray(root.optJSONArray("scenes"), sceneOffset = 0)
                allScenes.addAll(parsed)

                val tagsArr = root.optJSONArray("youtube_tags") ?: JSONArray()
                val tags = (0 until tagsArr.length()).mapNotNull { tagsArr.optString(it).takeIf(String::isNotBlank) }
                val leadId = parsed.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
                val coStarId = parsed.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"
                ytMeta = YouTubeMetadata(
                    title = root.optString("youtube_title", title),
                    description = root.optString("youtube_description", ytMeta.description),
                    tags = tags.ifEmpty { ytMeta.tags },
                    thumbnailHookText = root.optString("thumbnail_hook_text", ytMeta.thumbnailHookText),
                    thumbnailSubtext = root.optString("thumbnail_subtext", ytMeta.thumbnailSubtext),
                    leadCharacterId = leadId,
                    coStarCharacterId = coStarId
                )
            } else {
                val promptContent = content {
                    if (canAttachInline) {
                        inlineData(audioBytes, safeMime)
                    }
                    text(
                        """
                        Continue transcribing and directing the SAME uploaded audio ("$fileName", total ${durationSec}s) for Act $actNum of $actCount covering ${formatSec(windowStartSec)} to ${formatSec(windowEndSec)}.
                        Previous Act ended with: "$recap".
                        Generate $scenesPerAct synced scenes (3–4 lines each) continuing seamlessly from scene_${(allScenes.size + 1).toString().padStart(2, '0')} with authentic village backgrounds, lighting shifts, camera_cue effects, and Comedy SFX.
                        """.trimIndent()
                    )
                }
                val rawJson = streamJson(primaryActModel, fallbackActModel, promptContent) { c ->
                    onStreamProgress(totalChars + c, stageLabel)
                }
                totalChars += rawJson.length
                val root = JSONObject(rawJson)
                val nextRecap = root.optString("act_recap", "")
                if (nextRecap.isNotBlank()) recap = nextRecap
                allScenes.addAll(parseScenesArray(root.optJSONArray("scenes"), sceneOffset = allScenes.size))
            }
        }

        if (allScenes.isEmpty()) {
            throw IllegalStateException("AI Director returned 0 valid scenes for this audio.")
        }

        val episode = ComedyEpisode(
            episodeId = "ep_audio_${System.currentTimeMillis()}",
            title = title,
            subtitle = "$subtitle • ${allScenes.size} Scenes",
            synopsis = synopsis,
            targetDurationMinutes = (durationSec / 60).coerceAtLeast(1),
            scenes = allScenes,
            youtubeMetadata = ytMeta
        )

        // Align every scene & line's exact start_sec and end_sec to sum up to EXACT audio durationMs!
        return alignEpisodeExactToDuration(episode, durationMs)
    }

    /**
     * Gemini Audio Understanding Pipeline:
     * Sends the uploaded audio (or 2-minute chunks when > 15MB) to Gemini via Firebase AI Logic
     * to extract accurate timestamped speaker turns (`start_sec`, `end_sec`, `speaker_role`, `emotion`, `dialogue_summary`),
     * then groups them into stable 30–60s Panchayat Story Scenes with locked backgrounds and distinct Left/Right cast!
     */
    suspend fun directEpisodeFromAudioChunks(
        chunks: List<AudioAndLipSyncEngine.Companion.AudioChunkPayload>,
        track: VoiceoverTrack,
        onStreamProgress: (chars: Int, stageLabel: String) -> Unit = { _, _ -> }
    ): ComedyEpisode {
        if (chunks.isEmpty()) {
            throw IllegalStateException("No audio data available for Gemini Audio Understanding.")
        }

        val allTurns = mutableListOf<AudioAndLipSyncEngine.Companion.DetectedDialogueTurn>()
        var episodeTitle: String? = null
        var episodeSynopsis: String? = null
        var totalChars = 0

        chunks.forEachIndexed { chunkIdx, chunk ->
            val clipDurSec = (chunk.endSec - chunk.startSec).coerceAtLeast(2f)
            val stageLabel = if (chunks.size > 1) {
                "Gemini Audio AI: Chunk ${chunkIdx + 1}/${chunks.size} (${formatSec(chunk.startSec.toInt())}–${formatSec(chunk.endSec.toInt())})..."
            } else {
                "Gemini Audio AI: Detecting speakers, emotions & dialogue turns..."
            }
            onStreamProgress(totalChars, stageLabel)

            val promptContent = content {
                inlineData(chunk.bytes, chunk.mimeType)
                text(
                    """
                    Listen carefully to this Hindi/Hinglish comedy audio clip (duration: ${String.format("%.1f", clipDurSec)} seconds, clip #${chunkIdx + 1} of ${chunks.size}).
                    Detect every distinct speaker dialogue turn with accurate timestamps from 0.0 to ${String.format("%.1f", clipDurSec)} seconds.
                    Rules:
                    - Do NOT split mid-sentence on brief breaths or pauses under 1.5 seconds; group full spoken thoughts into clean dialogue turns (roughly 4–12 seconds each).
                    - Assign consistent Panchayat-style speaker_role names to distinct voices across the clip (e.g., "Pradhan Ji" for deeper authoritative voice, "Sachiv Ji" for sharper/younger voice, "Vikas", "Banrakas", "Gaon Ki Chachi", "Chaiwala").
                    - Write the actual spoken Hinglish line or concise dialogue_summary, accurate emotion (deadpan, angry, sarcastic, confused, laugh), optional punchline sfx_id from (${sfxIds.take(10).joinToString(", ")}), and suggested_background_id from (${backgroundIds.joinToString(", ")}).
                    - Ensure start_sec and end_sec cover the full clip seamlessly in chronological order.
                    """.trimIndent()
                )
            }

            val rawJson = streamJson(primaryAudioTurnsModel, fallbackAudioTurnsModel, promptContent) { c ->
                onStreamProgress(totalChars + c, stageLabel)
            }
            totalChars += rawJson.length

            val root = JSONObject(rawJson)
            if (chunkIdx == 0) {
                episodeTitle = root.optString("title").takeIf { it.isNotBlank() }
                episodeSynopsis = root.optString("synopsis").takeIf { it.isNotBlank() }
            }

            val turnsArr = root.optJSONArray("dialogue_turns") ?: JSONArray()
            for (i in 0 until turnsArr.length()) {
                val tObj = turnsArr.optJSONObject(i) ?: continue
                val relStart = tObj.optDouble("start_sec", 0.0).toFloat().coerceIn(0f, clipDurSec)
                val relEnd = tObj.optDouble("end_sec", (relStart + 5f).toDouble()).toFloat().coerceIn(relStart + 0.5f, clipDurSec)
                val role = tObj.optString("speaker_role", if (i % 2 == 0) "Pradhan Ji" else "Sachiv Ji")
                val emotion = Emotion.fromString(tObj.optString("emotion"))
                val summary = tObj.optString("dialogue_summary", "").trim()
                val sfx = tObj.optString("sfx_id").takeIf { it.isNotBlank() && it != "null" }
                val bg = tObj.optString("suggested_background_id").takeIf { it.isNotBlank() && it != "null" }

                allTurns.add(
                    AudioAndLipSyncEngine.Companion.DetectedDialogueTurn(
                        startSec = chunk.startSec + relStart,
                        endSec = minOf(chunk.endSec, chunk.startSec + relEnd),
                        speakerRole = role,
                        emotion = emotion,
                        dialogueSummary = summary,
                        sfxId = sfx,
                        suggestedBackgroundId = bg
                    )
                )
            }
        }

        if (allTurns.isEmpty()) {
            throw IllegalStateException("Gemini Audio Understanding returned 0 dialogue turns.")
        }

        return AudioAndLipSyncEngine.assembleStableStoryScenes(
            turns = allTurns,
            track = track,
            sourceLabel = "Gemini Audio AI",
            titleOverride = episodeTitle,
            synopsisOverride = episodeSynopsis
        )
    }

    suspend fun generateYouTubeSeo(episode: ComedyEpisode): YouTubeMetadata {
        val sceneSummary = episode.scenes.take(15).joinToString("\n") { s ->
            "${s.title}: " + s.dialogueLines.take(2).joinToString(" / ") { "${it.speakerId}: ${it.text}" }
        }
        val prompt = """
            Generate viral, click-worthy Hinglish YouTube metadata and comic thumbnail copy for this Indian village 2D animated comedy episode:
            Episode Title: ${episode.title}
            Synopsis: ${episode.synopsis}
            Key Scenes:
            $sceneSummary
        """.trimIndent()

        val rawJson = streamJson(primaryYouTubeModel, fallbackYouTubeModel, content { text(prompt) }) {}
        val json = JSONObject(rawJson)
        val tagsArray = json.optJSONArray("youtube_tags") ?: JSONArray()
        val tags = (0 until tagsArray.length()).mapNotNull { tagsArray.optString(it).takeIf(String::isNotBlank) }
        val leadId = episode.scenes.firstOrNull()?.charactersPresent?.firstOrNull()?.characterId ?: "pradhan_ji"
        val coStarId = episode.scenes.firstOrNull()?.charactersPresent?.getOrNull(1)?.characterId ?: "sachiv_ji"

        return YouTubeMetadata(
            title = json.optString("youtube_title", episode.youtubeMetadata.title),
            description = json.optString("youtube_description", episode.youtubeMetadata.description),
            tags = tags.ifEmpty { episode.youtubeMetadata.tags },
            thumbnailHookText = json.optString("thumbnail_hook_text", episode.youtubeMetadata.thumbnailHookText),
            thumbnailSubtext = json.optString("thumbnail_subtext", episode.youtubeMetadata.thumbnailSubtext),
            leadCharacterId = leadId,
            coStarCharacterId = coStarId
        )
    }

    private suspend fun streamJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content,
        onStreamProgress: (Int) -> Unit
    ): String {
        val jsonString = runWithFallback(primary, fallback) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamProgress(buffer.length)
                }
            }
            buffer.toString()
        }
        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
        return jsonString
    }

    private fun parseScenesArray(scenesJson: JSONArray?, sceneOffset: Int): List<ComedyScene> {
        if (scenesJson == null) return emptyList()
        val scenes = mutableListOf<ComedyScene>()

        for (i in 0 until scenesJson.length()) {
            val sObj = scenesJson.getJSONObject(i)
            val globalIdx = sceneOffset + i + 1
            val charsJson = sObj.optJSONArray("characters_present") ?: JSONArray()
            val placements = mutableListOf<SceneCharacterPlacement>()
            for (c in 0 until charsJson.length()) {
                val cObj = charsJson.getJSONObject(c)
                placements.add(
                    SceneCharacterPlacement(
                        characterId = cObj.optString("character_id", "pradhan_ji"),
                        xNorm = cObj.optDouble("x_norm", 0.25 + c * 0.28).toFloat().coerceIn(0.16f, 0.86f),
                        facingRight = cObj.optBoolean("facing_right", c == 0),
                        propId = cObj.optString("prop_id").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }

            val linesJson = sObj.optJSONArray("dialogue_lines") ?: JSONArray()
            val lines = mutableListOf<DialogueLine>()
            for (l in 0 until linesJson.length()) {
                val lObj = linesJson.getJSONObject(l)
                val text = lObj.optString("text", "").trim()
                if (text.isBlank()) continue
                val speakerId = lObj.optString("speaker_id", placements.firstOrNull()?.characterId ?: "pradhan_ji")
                if (placements.none { it.characterId.equals(speakerId, ignoreCase = true) }) {
                    placements.add(
                        SceneCharacterPlacement(
                            characterId = speakerId,
                            xNorm = (0.22f + placements.size * 0.24f).coerceAtMost(0.84f),
                            facingRight = placements.isEmpty()
                        )
                    )
                }
                val estimatedDuration = (1900L + text.length * 48L).coerceIn(2400L, 7000L)
                val rawCue = CameraCue.fromString(lObj.optString("camera_cue"))
                val safeCue = if (rawCue == CameraCue.AWKWARD_FREEZE_BW) CameraCue.DEADPAN_ZOOM_IN else rawCue
                lines.add(
                    DialogueLine(
                        id = "s${globalIdx}_l${l + 1}_${UUID.randomUUID().toString().take(4)}",
                        speakerId = speakerId,
                        text = text,
                        emotion = Emotion.fromString(lObj.optString("emotion")),
                        action = CharacterAction.fromString(lObj.optString("action")),
                        propId = lObj.optString("prop_id").takeIf { it.isNotBlank() && it != "null" },
                        pauseBeforeMs = lObj.optLong("pause_before_ms", 360L).coerceIn(100L, 1400L),
                        durationMs = estimatedDuration,
                        cameraCue = safeCue,
                        explicitBwFreeze = false,
                        reactionTargetId = lObj.optString("reaction_target_id").takeIf { it.isNotBlank() && it != "null" },
                        sfxId = lObj.optString("sfx_id").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }

            if (lines.isNotEmpty()) {
                // Enforce strict non-duplicate character IDs in every scene (leftCharacter.id != rightCharacter.id)
                val uniquePlacements = placements
                    .distinctBy { it.characterId.lowercase() }
                    .toMutableList()
                if (uniquePlacements.isEmpty()) {
                    uniquePlacements.add(SceneCharacterPlacement("pradhan_ji", 0.27f, true))
                    uniquePlacements.add(SceneCharacterPlacement("sachiv_ji", 0.73f, false))
                } else if (uniquePlacements.size == 1) {
                    val leftId = uniquePlacements[0].characterId
                    val partnerId = if (leftId.equals("pradhan_ji", true)) "sachiv_ji" else "pradhan_ji"
                    uniquePlacements[0] = uniquePlacements[0].copy(xNorm = 0.27f, facingRight = true)
                    uniquePlacements.add(SceneCharacterPlacement(partnerId, 0.73f, false))
                }

                scenes.add(
                    ComedyScene(
                        sceneId = "scene_${globalIdx.toString().padStart(2, '0')}",
                        title = sObj.optString("title", "Scene $globalIdx"),
                        backgroundId = sObj.optString("background_id", "panchayat_bhawan"),
                        lighting = LightingMode.fromString(sObj.optString("lighting")),
                        weatherEffect = sObj.optString("weather_effect", "none"),
                        ambientSfxId = sObj.optString("ambient_sfx_id", "crickets_night"),
                        charactersPresent = uniquePlacements,
                        dialogueLines = lines
                    )
                )
            }
        }
        return scenes
    }

    fun exportEpisodeToDirectorJson(episode: ComedyEpisode): String {
        val scenesArr = JSONArray()
        episode.scenes.forEach { scene ->
            val charsArr = JSONArray()
            scene.charactersPresent.forEach { c ->
                charsArr.put(JSONObject().apply {
                    put("character_id", c.characterId)
                    put("x_norm", c.xNorm)
                    put("facing_right", c.facingRight)
                    if (c.propId != null) put("prop_id", c.propId)
                })
            }
            val linesArr = JSONArray()
            scene.dialogueLines.forEach { l ->
                linesArr.put(JSONObject().apply {
                    put("speaker_id", l.speakerId)
                    put("text", l.text)
                    put("start_sec", String.format("%.2f", l.startSec).toDouble())
                    put("end_sec", String.format("%.2f", l.endSec).toDouble())
                    put("emotion", l.emotion.name.lowercase())
                    put("action", l.action.name.lowercase())
                    if (l.propId != null) put("prop_id", l.propId)
                    put("pause_before_ms", l.pauseBeforeMs)
                    put("camera_cue", l.cameraCue.id)
                    if (l.reactionTargetId != null) put("reaction_target_id", l.reactionTargetId)
                    if (l.sfxId != null) put("sfx_id", l.sfxId)
                })
            }
            scenesArr.put(JSONObject().apply {
                put("scene_id", scene.sceneId)
                put("title", scene.title)
                put("start_sec", String.format("%.2f", scene.startSec).toDouble())
                put("end_sec", String.format("%.2f", scene.endSec).toDouble())
                put("background_id", scene.backgroundId)
                put("lighting", scene.lighting.name.lowercase())
                put("characters_present", charsArr)
                put("dialogue_lines", linesArr)
            })
        }
        return JSONObject().apply {
            put("episode_id", episode.episodeId)
            put("title", episode.title)
            put("total_duration_sec", String.format("%.2f", episode.totalDurationMs / 1000.0).toDouble())
            put("scenes", scenesArr)
        }.toString(2)
    }

    private fun formatSec(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return String.format("%02d:%02d", m, s)
    }

    companion object {
        /**
         * Aligns every scene & dialogue line so their explicit start_sec & end_sec timestamps
         * sum up to EXACTLY targetTotalMs (e.g. a full 9.5–10 min uploaded audio track) with zero drift or early cutoff!
         */
        fun alignEpisodeExactToDuration(episode: ComedyEpisode, targetTotalMs: Long): ComedyEpisode {
            val safeTargetMs = targetTotalMs.coerceAtLeast(2000L)
            val totalWeight = episode.scenes.sumOf { sc ->
                sc.dialogueLines.sumOf { (it.pauseBeforeMs + it.durationMs).coerceAtLeast(500L) }
            }.coerceAtLeast(1L)

            var cursorMs = 0L
            val totalLines = episode.scenes.sumOf { it.dialogueLines.size }.coerceAtLeast(1)
            var processedLines = 0

            val alignedScenes = episode.scenes.map { scene ->
                val sceneStartMs = cursorMs
                val alignedLines = scene.dialogueLines.map { line ->
                    processedLines++
                    val lineStartMs = cursorMs
                    val rawSpan = (line.pauseBeforeMs + line.durationMs).coerceAtLeast(500L)
                    val lineEndMs = if (processedLines == totalLines) {
                        safeTargetMs
                    } else {
                        (lineStartMs + ((rawSpan.toDouble() / totalWeight.toDouble()) * safeTargetMs).toLong())
                            .coerceAtLeast(lineStartMs + 400L)
                            .coerceAtMost(safeTargetMs)
                    }
                    val totalSpan = (lineEndMs - lineStartMs).coerceAtLeast(400L)
                    val pause = (totalSpan * 0.12).toLong().coerceIn(80L, 650L).coerceAtMost(totalSpan / 3)
                    val dur = (totalSpan - pause).coerceAtLeast(250L)
                    cursorMs = lineEndMs

                    line.copy(
                        pauseBeforeMs = pause,
                        durationMs = dur,
                        startSec = lineStartMs / 1000f,
                        endSec = lineEndMs / 1000f
                    )
                }
                val sceneEndMs = cursorMs.coerceAtLeast(sceneStartMs + 400L)
                scene.copy(
                    startSec = sceneStartMs / 1000f,
                    endSec = sceneEndMs / 1000f,
                    dialogueLines = alignedLines
                )
            }

            return episode.copy(scenes = alignedScenes)
        }
    }
}
