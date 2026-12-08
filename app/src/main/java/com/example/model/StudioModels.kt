package com.example.model

import android.graphics.Bitmap

enum class RenderQualityPreset(
    val id: String,
    val label: String,
    val shortBadge: String,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val fileSuffix: String
) {
    UHD_4K(
        id = "4k",
        label = "4K UHD 3840x2160",
        shortBadge = "4K",
        width = 3840,
        height = 2160,
        bitrate = 18_000_000,
        fileSuffix = "4K"
    ),
    FHD_1080(
        id = "1080p",
        label = "1080p HD 1920x1080",
        shortBadge = "1080p",
        width = 1920,
        height = 1080,
        bitrate = 8_000_000,
        fileSuffix = "1080p"
    ),
    HD_720(
        id = "720p",
        label = "720p HD 1280x720",
        shortBadge = "720p",
        width = 1280,
        height = 720,
        bitrate = 3_200_000,
        fileSuffix = "720p"
    )
}

enum class MouthShape {
    REST, A, E, I, O, U
}

enum class Emotion(val label: String) {
    DEADPAN("Deadpan"),
    ANGRY("Angry"),
    SHOCKED("Shocked"),
    SARCASTIC("Sarcastic"),
    CONFUSED("Confused"),
    LAUGH("Laugh");

    companion object {
        fun fromString(raw: String?): Emotion = when (raw?.trim()?.lowercase()) {
            "angry", "mad", "furious" -> ANGRY
            "shocked", "surprised", "stunned" -> SHOCKED
            "sarcastic", "smug", "skeptical" -> SARCASTIC
            "confused", "puzzled" -> CONFUSED
            "laugh", "happy", "joy", "excited" -> LAUGH
            else -> DEADPAN
        }
    }
}

enum class CharacterAction(val label: String) {
    IDLE("Idle"),
    WALK("Walk"),
    SIT("Sit"),
    POINT("Point"),
    WAVE("Wave"),
    RUN("Run");

    companion object {
        fun fromString(raw: String?): CharacterAction = when (raw?.trim()?.lowercase()) {
            "walk" -> WALK
            "sit" -> SIT
            "point" -> POINT
            "wave" -> WAVE
            "run" -> RUN
            else -> IDLE
        }
    }
}

enum class LightingMode(val label: String) {
    DAY("Day"),
    EVENING("Evening"),
    NIGHT("Night"),
    RAIN("Rain");

    companion object {
        fun fromString(raw: String?): LightingMode = when (raw?.trim()?.lowercase()) {
            "evening", "sunset", "dusk" -> EVENING
            "night" -> NIGHT
            "rain", "rainy", "monsoon" -> RAIN
            else -> DAY
        }
    }
}

enum class CameraCue(val id: String, val label: String) {
    WIDE("wide", "Wide"),
    WIDE_TWO_SHOT("wide_two_shot", "Wide Two-Shot"),
    ZOOM_LEFT_SPEAKER("zoom_left_speaker", "Zoom Left"),
    ZOOM_RIGHT_SPEAKER("zoom_right_speaker", "Zoom Right"),
    ZOOM_SPEAKER("zoom_speaker", "Zoom Speaker"),
    REACTION_CUT_TO("reaction_cut_to", "Reaction Cut"),
    PAN("pan", "Scenic Pan"),
    SHAKE("shake", "Shake"),
    DEADPAN_ZOOM_IN("deadpan_zoom_in", "Deadpan Zoom"),
    WHIP_PAN_REACTION("whip_pan_reaction", "Whip-Pan Cut"),
    COMIC_SHAKE("comic_shake", "Comic Shake"),
    AWKWARD_FREEZE_BW("awkward_freeze_bw", "Awkward B&W"),
    RAIN_STORM_OVERLAY("rain_storm_overlay", "Rain Storm FX"),
    NIGHT_FIREFLIES_FX("night_fireflies_fx", "Fireflies FX"),
    SPEED_LINES_RUN("speed_lines_run", "Speed Lines");

    companion object {
        val allIds: List<String> = entries.map { it.id }

        fun fromString(raw: String?): CameraCue = when (raw?.trim()?.lowercase()) {
            "wide_two_shot", "wide_2shot", "wide_2_shot", "two_shot", "wide" -> WIDE_TWO_SHOT
            "zoom_left_speaker", "zoom_left" -> ZOOM_LEFT_SPEAKER
            "zoom_right_speaker", "zoom_right" -> ZOOM_RIGHT_SPEAKER
            "medium_closeup_speaker", "medium_closeup", "closeup_speaker", "zoom_speaker", "zoom", "zoom_in" -> ZOOM_SPEAKER
            "reaction_closeup_listener", "reaction_closeup", "closeup_listener", "reaction_cut_to", "reaction_cut", "deadpan_cut" -> REACTION_CUT_TO
            "deadpan_zoom_in", "deadpan_zoom" -> DEADPAN_ZOOM_IN
            "whip_pan_reaction", "whip_pan" -> WHIP_PAN_REACTION
            "comic_shake", "impact_shake" -> COMIC_SHAKE
            "awkward_freeze_bw", "freeze_bw", "awkward_freeze" -> AWKWARD_FREEZE_BW
            "rain_storm_overlay", "rain_storm" -> RAIN_STORM_OVERLAY
            "night_fireflies_fx", "fireflies_fx" -> NIGHT_FIREFLIES_FX
            "speed_lines_run", "speed_lines" -> SPEED_LINES_RUN
            "pan" -> PAN
            "shake" -> SHAKE
            else -> WIDE_TWO_SHOT
        }
    }
}

enum class HairStyle {
    SHORT_PARTED, BALDING_SIDE, FULL_CURLY, BUN_SAREE, SPIKY_YOUTH, SLICK_BACK, GREY_ELDER
}

enum class Headgear {
    NONE, PAGDI_TURBAN, GANDHI_TOPI, POLICE_CAP, SAREE_PALLU, GAMCHA_HEAD, MUFFLER
}

enum class MustacheStyle {
    NONE, HANDLEBAR, BUSHY, PENCIL, FULL_BEARD, STUBBLE
}

enum class OutfitStyle {
    KURTA_DHOTI, KURTA_PYJAMA, SHIRT_PANTS, SAREE, KHAKI_UNIFORM, NEHRU_JACKET, VEST_GAMCHA
}

data class RigPartSlots(
    val head: String = "head_default",
    val eyes: String = "eyes_auto_blink",
    val mouth: String = "mouth_6shape_lipsync",
    val torso: String = "torso_kurta",
    val leftArm: String = "arm_l_rig",
    val rightArm: String = "arm_r_rig",
    val leftLeg: String = "leg_l_rig",
    val rightLeg: String = "leg_r_rig",
    val handProp: String? = null
)

data class CharacterRig(
    val id: String,
    val name: String,
    val role: String,
    val archetype: String,
    val skinTone: Int,
    val primaryClothColor: Int,
    val secondaryClothColor: Int,
    val accentColor: Int,
    val hairColor: Int,
    val hairStyle: HairStyle,
    val headgear: Headgear,
    val mustacheStyle: MustacheStyle,
    val outfitStyle: OutfitStyle,
    val hasGlasses: Boolean = false,
    val isFemale: Boolean = false,
    val heightScale: Float = 1.0f,
    val widthScale: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    val voiceRate: Float = 1.0f,
    val defaultPropId: String? = null,
    val parts: RigPartSlots = RigPartSlots(handProp = defaultPropId),
    val isCustomImported: Boolean = false
)

data class SceneCharacterPlacement(
    val characterId: String,
    val xNorm: Float, // 0.15f .. 0.85f across 16:9 stage
    val facingRight: Boolean = true,
    val propId: String? = null
)

data class CutawayBubble(
    val label: String,
    val icon: String = "",
    val assetId: String? = null
)

enum class CustomAssetMotionPreset(val id: String, val label: String) {
    STATIC("static", "Static"),
    FLY_ACROSS("fly_across", "Fly Across"),
    HOVER_SKY("hover_sky", "Hover Sky"),
    BOUNCE("bounce", "Bounce");

    companion object {
        fun fromString(raw: String?): CustomAssetMotionPreset = when (raw?.trim()?.lowercase()) {
            "fly_across", "fly" -> FLY_ACROSS
            "hover_sky", "hover" -> HOVER_SKY
            "bounce" -> BOUNCE
            else -> STATIC
        }
    }
}

data class CustomStageAsset(
    val assetId: String,
    val displayName: String,
    val fileName: String,
    val localFilePath: String,
    val isSvg: Boolean,
    val motionPreset: CustomAssetMotionPreset = CustomAssetMotionPreset.STATIC,
    val widthPx: Int = 256,
    val heightPx: Int = 256,
    val isLearnedAsset: Boolean = false,
    val assetCategoryTag: String = "stage_object",
    val sourceLabel: String = "Uploaded"
)

data class DialogueLine(
    val id: String,
    val speakerId: String,
    val text: String,
    val emotion: Emotion = Emotion.DEADPAN,
    val action: CharacterAction = CharacterAction.IDLE,
    val propId: String? = null,
    val stageObjects: List<String> = emptyList(),
    val cutawayBubble: CutawayBubble? = null,
    val pauseBeforeMs: Long = 350L,
    val durationMs: Long = 3200L,
    val startSec: Float = 0f,
    val endSec: Float = 0f,
    val cameraCue: CameraCue = CameraCue.WIDE,
    val reactionTargetId: String? = null,
    val sfxId: String? = null,
    val explicitSfx: Boolean = false,
    val explicitBwFreeze: Boolean = false,
    val explicitCameraCue: Boolean = false
)

data class ComedyScene(
    val sceneId: String,
    val title: String,
    val backgroundId: String,
    val lighting: LightingMode = LightingMode.DAY,
    val weatherEffect: String = "none", // none, rain, fireflies, dust
    val ambientSfxId: String = "village_birds",
    val startSec: Float = 0f,
    val endSec: Float = 0f,
    val backgroundLocked: Boolean = false,
    val stageObjects: List<String> = emptyList(),
    val charactersPresent: List<SceneCharacterPlacement>,
    val dialogueLines: List<DialogueLine>
) {
    val totalDurationMs: Long
        get() = if (endSec > startSec) {
            ((endSec - startSec) * 1000f).toLong().coerceAtLeast(1000L)
        } else {
            dialogueLines.sumOf { it.pauseBeforeMs + it.durationMs }.coerceAtLeast(2000L)
        }
}

data class YouTubeMetadata(
    val title: String,
    val description: String,
    val tags: List<String>,
    val thumbnailHookText: String,
    val thumbnailSubtext: String,
    val leadCharacterId: String = "pradhan_ji",
    val coStarCharacterId: String = "sachiv_ji"
)

data class ComedyEpisode(
    val episodeId: String,
    val title: String,
    val subtitle: String,
    val synopsis: String,
    val targetDurationMinutes: Int = 2,
    val scenes: List<ComedyScene>,
    val youtubeMetadata: YouTubeMetadata
) {
    val totalDurationMs: Long
        get() {
            val lastEnd = scenes.lastOrNull()?.endSec ?: 0f
            return if (lastEnd > 0f) {
                (lastEnd * 1000f).toLong().coerceAtLeast(1000L)
            } else {
                scenes.sumOf { it.totalDurationMs }
            }
        }
}

enum class AssetCategory(val label: String) {
    CHARACTERS("50 Characters"),
    BACKGROUNDS("Backgrounds"),
    PROPS("Props"),
    EFFECTS("Camera & FX"),
    SFX("Comedy SFX")
}

data class ArtifactAsset(
    val id: String,
    val name: String,
    val category: AssetCategory,
    val subtitle: String,
    val tags: List<String>,
    val variantCount: Int = 1,
    val previewColorHex: Int
)

/**
 * High-resolution 256-sample PCM spectral + amplitude lip-sync analysis track
 * synced directly to master audio clock (currentTime).
 */
data class AudioLipSyncAnalysis(
    val frameStepMs: Int = 30, // ~33.3 samples per second
    val rmsLevels: FloatArray = FloatArray(0), // normalized 0f..1f RMS amplitude
    val pitchBrightLevels: FloatArray = FloatArray(0), // normalized 0f..1f spectral brightness / zero-crossing rate
    val pitchHzLevels: FloatArray = FloatArray(0), // true autocorrelation F0 fundamental frequency in Hz (0f if unvoiced)
    val silenceThreshold: Float = 0.08f
) {
    fun sampleMouthShape(timeMs: Long): MouthShape {
        if (rmsLevels.isEmpty()) return MouthShape.REST
        val idx = (timeMs / frameStepMs).toInt().coerceIn(0, rmsLevels.lastIndex)
        val rms = rmsLevels[idx]
        if (rms < silenceThreshold) return MouthShape.REST

        val bright = pitchBrightLevels.getOrElse(idx) { 0.5f }
        // Real-time amplitude + spectral pitch mapping to 6 visemes (Rest, A, E, I, O, U)
        return when {
            rms >= 0.68f && bright >= 0.42f -> MouthShape.A
            rms >= 0.58f && bright < 0.42f -> MouthShape.O
            rms >= 0.38f && bright >= 0.58f -> MouthShape.E
            rms >= 0.32f && bright < 0.35f -> MouthShape.U
            rms >= 0.20f && bright >= 0.45f -> MouthShape.I
            rms >= 0.20f -> MouthShape.O
            else -> MouthShape.I
        }
    }

    fun sampleRms(timeMs: Long): Float {
        if (rmsLevels.isEmpty()) return 0f
        val idx = (timeMs / frameStepMs).toInt().coerceIn(0, rmsLevels.lastIndex)
        return rmsLevels[idx]
    }
}

data class VoiceoverTrack(
    val uriString: String,
    val fileName: String,
    val mimeType: String,
    val durationMs: Long,
    val amplitudeEnvelope: List<Float>,
    val byteSize: Long,
    val extractedFromVideo: Boolean = false,
    val localAudioFilePath: String? = null,
    val lipSyncAnalysis: AudioLipSyncAnalysis? = null
)

enum class UploadQueueStatus(val label: String) {
    QUEUED("Queued"),
    RENDERING("Rendering"),
    UPLOADED("Uploaded"),
    SCHEDULED("Scheduled"),
    FAILED("Failed")
}

data class YouTubeUploadJob(
    val jobId: String,
    val episodeTitle: String,
    val scheduledTimeIso: String?,
    val privacyStatus: String,
    val status: UploadQueueStatus,
    val progress: Float = 0f,
    val statusDetail: String = "",
    val youtubeVideoId: String? = null
)

data class TimelineSegment(
    val sceneIndex: Int,
    val lineIndex: Int,
    val startMs: Long,
    val speechStartMs: Long,
    val endMs: Long,
    val scene: ComedyScene,
    val line: DialogueLine
) {
    val startSec: Float get() = startMs / 1000f
    val endSec: Float get() = endMs / 1000f
}

const val DEFAULT_DISCLAIMER_TEXT =
    "All names, characters, and incidents portrayed in this production are fictitious. " +
        "No identification with actual persons (living or deceased), places, buildings, and products is intended or should be inferred. " +
        "No animals or living creatures were harmed during the making of this video. " +
        "Please note that this video is created for an audience aged 13 and above only and is not meant for kids."

enum class TitleCardAccentTheme(
    val label: String,
    val accentHex: String,
    val secondaryHex: String,
    val bgStartHex: String,
    val bgEndHex: String
) {
    GOLD(
        label = "Gold",
        accentHex = "#FFB020",
        secondaryHex = "#2DD4BF",
        bgStartHex = "#0B0914",
        bgEndHex = "#1E162B"
    ),
    SAFFRON(
        label = "Saffron",
        accentHex = "#FF7A18",
        secondaryHex = "#FDE047",
        bgStartHex = "#160C08",
        bgEndHex = "#2D160B"
    ),
    EMERALD(
        label = "Emerald",
        accentHex = "#10B981",
        secondaryHex = "#A7F3D0",
        bgStartHex = "#071613",
        bgEndHex = "#0E2D25"
    ),
    CRIMSON(
        label = "Crimson",
        accentHex = "#EF4444",
        secondaryHex = "#FCA5A5",
        bgStartHex = "#17080B",
        bgEndHex = "#301017"
    )
}

const val DEFAULT_TITLE_CARD_PRESENTS = "DESI KATHA PRESENTS"
const val DEFAULT_TITLE_CARD_SUBTITLE = "Episode 1 • Deshi Katha"

/**
 * Removes technical/dev sync suffixes (e.g. "— Exact Sync", "- Production Pack", "_director")
 * so episode titles always look clean and broadcast-ready on Title Cards.
 */
fun cleanEpisodeTitleForDisplay(rawTitle: String): String {
    var cleaned = rawTitle.trim()
    val technicalSuffixPatterns = listOf(
        Regex("\\s*[—–\\-|:]\\s*Exact\\s*Sync.*$", RegexOption.IGNORE_CASE),
        Regex("\\s*\\(Exact\\s*Sync\\).*$", RegexOption.IGNORE_CASE),
        Regex("\\s*[—–\\-|:]\\s*Production\\s*Pack.*$", RegexOption.IGNORE_CASE),
        Regex("\\s*[—–\\-|:]\\s*1[- ]to[- ]1\\s*Sync.*$", RegexOption.IGNORE_CASE),
        Regex("\\s*[—–\\-|:]\\s*Offline\\s*Sync.*$", RegexOption.IGNORE_CASE),
        Regex("\\s*[—–\\-|:]\\s*UltraSmart.*$", RegexOption.IGNORE_CASE),
        Regex("\\s*[—–\\-|:]\\s*Voice\\s*\\+\\s*Script.*$", RegexOption.IGNORE_CASE),
        Regex("_director$", RegexOption.IGNORE_CASE),
        Regex("_timeline$", RegexOption.IGNORE_CASE),
        Regex("_pack$", RegexOption.IGNORE_CASE)
    )
    for (pattern in technicalSuffixPatterns) {
        cleaned = cleaned.replace(pattern, "")
    }
    return cleaned.replace(Regex("\\s{2,}"), " ").trim().ifBlank { "Deshi Katha" }
}

private fun isTechnicalSubtitleText(raw: String): Boolean {
    val lower = raw.trim().lowercase()
    return lower.isBlank() ||
        lower.contains("production pack") ||
        lower.contains("exact sync") ||
        lower.contains("cues") ||
        lower.contains("1-to-1") ||
        lower.contains("offline sync") ||
        lower.contains("decoding ") ||
        lower.contains("synced ")
}

data class IntroConfig(
    val includeOpeningDisclaimer: Boolean = true,
    val includeTitleCard: Boolean = false,
    val disclaimerText: String = DEFAULT_DISCLAIMER_TEXT,
    val titleCardPresentsLine: String = DEFAULT_TITLE_CARD_PRESENTS,
    val titleCardMainTitle: String = "",
    val titleCardSubtitle: String = DEFAULT_TITLE_CARD_SUBTITLE,
    val titleCardDurationSec: Float = 3f,
    val titleCardAccentTheme: TitleCardAccentTheme = TitleCardAccentTheme.GOLD,
    val showChannelWatermark: Boolean = true,
    val channelWatermarkText: String = "Deshi Katha",
    val defaultBrandLogoBitmap: Bitmap? = null,
    val channelLogoBitmap: Bitmap? = null,
    val channelLogoFileName: String? = null,
    val introMusicFileName: String? = null,
    val introMusicLocalPath: String? = null,
    val introMusicDurationMs: Long = 0L
) {
    val disclaimerDurationMs: Long get() = if (includeOpeningDisclaimer) 5_000L else 0L
    val titleCardDurationMs: Long
        get() = if (includeTitleCard) (titleCardDurationSec.coerceIn(2f, 6f) * 1000f).toLong() else 0L
    val totalIntroOffsetMs: Long get() = disclaimerDurationMs + titleCardDurationMs
    val musicFadeOutDurationMs: Long get() = 1_200L
    val musicEndMs: Long get() = totalIntroOffsetMs
    val musicFadeOutStartMs: Long get() = (musicEndMs - musicFadeOutDurationMs).coerceAtLeast(0L)
    val hasIntroMusic: Boolean get() = !introMusicLocalPath.isNullOrBlank()
    val hasChannelLogoPng: Boolean get() = channelLogoBitmap != null
    val effectiveLogoBitmap: Bitmap? get() = channelLogoBitmap ?: defaultBrandLogoBitmap

    fun resolvedPresentsLine(): String {
        return titleCardPresentsLine.trim().ifBlank { DEFAULT_TITLE_CARD_PRESENTS }.uppercase()
    }

    fun resolvedMainTitle(episodeTitle: String): String {
        val candidate = titleCardMainTitle.trim().ifBlank { episodeTitle }
        return cleanEpisodeTitleForDisplay(candidate)
    }

    fun resolvedSubtitle(episodeSubtitle: String): String {
        val custom = titleCardSubtitle.trim()
        if (custom.isNotEmpty()) return custom
        return if (isTechnicalSubtitleText(episodeSubtitle)) {
            DEFAULT_TITLE_CARD_SUBTITLE
        } else {
            episodeSubtitle.trim()
        }
    }

    fun introMusicGainAtMs(playheadMs: Long): Float {
        if (!hasIntroMusic || musicEndMs <= 0L || playheadMs < 0L || playheadMs >= musicEndMs) return 0f
        if (playheadMs < musicFadeOutStartMs) return 1f
        val fadeSpan = (musicEndMs - musicFadeOutStartMs).coerceAtLeast(1L).toFloat()
        val elapsedFade = (playheadMs - musicFadeOutStartMs).toFloat()
        return (1f - (elapsedFade / fadeSpan)).coerceIn(0f, 1f)
    }
}

enum class VoiceCluster(val label: String, val pitchRule: String) {
    VOICE_A("Voice 1 (Deep)", "< 0.92x median F0"),
    VOICE_B("Voice 2 (Mid)", "0.92-1.08x median F0"),
    VOICE_C("Voice 3 (High)", "> 1.08x median F0")
}

data class VoiceClusterStats(
    val cluster: VoiceCluster,
    val avgPitchHz: Float,
    val turnCount: Int,
    val assignedCharacterId: String
)

data class VoiceSpeakerMapping(
    val voiceACharId: String = "pradhan_ji",
    val voiceBCharId: String = "sachiv_ji",
    val voiceCCharId: String = "vikas",
    val medianPitchHz: Float = 0f,
    val clusterStats: List<VoiceClusterStats> = emptyList(),
    val syncModeLabel: String = "Audio-Only Smart Mode (Offline)",
    val hybridScriptActive: Boolean = false
) {
    fun characterIdFor(cluster: VoiceCluster): String = when (cluster) {
        VoiceCluster.VOICE_A -> voiceACharId
        VoiceCluster.VOICE_B -> voiceBCharId
        VoiceCluster.VOICE_C -> voiceCCharId
    }
}
