package com.example.engine

import android.graphics.Color
import com.example.data.CharacterCatalog
import com.example.model.BlockingMode
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterAttire
import com.example.model.CharacterRig
import com.example.model.CinemaCameraAngle
import com.example.model.ComedyScene
import com.example.model.CustomCastMember
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.FacingMode
import com.example.model.LightingMode
import com.example.model.ListenerReaction
import com.example.model.ManualHandGesture
import com.example.model.SceneCharacterPlacement
import com.example.model.StoryInteraction
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Central Director Nervous System (`CentralDirectorEngine.resolveSceneState(t, cue)`).
 *
 * Single deterministic pipeline routing:
 *  1. Strict Sky & Lighting State (`day` #62B6FF no stars / `evening` #F48C42 no stars / `night` #0B1026 stars + moon + lanterns)
 *  2. Solo Character Unmounting (`right_character == ""` or `solo_outro` -> right hidden, left centered at x = 0 facing camera)
 *  3. Guaranteed Non-Overlapping World Spacing (>= 3.2 units default: -1.6 / +1.6; 3.8 units in wide_2shot: -1.9 / +1.9)
 *  4. Custom Multi-Character Cast Overrides (`cue.custom_cast` supporting 1, 2, 3, 4, 5+ dragged characters with safe bounds)
 *  5. Smart Auto-Framing Camera Solver (`computeGroupFraming` dynamically adjusting lookAt.x, distance z, height y)
 *  6. True Character Facing (`yawRad = ±0.48` rad / ~28° toward partner; `0` on camera facing / `solo_outro` / `deadpan_zoom_in`) + Eye-Line pupils
 *  7. Genuine Multi-Angle Cinema Camera (`DRONE_ESTABLISHING`, `OTS_LEFT`/`OTS_RIGHT`, `LOW_ANGLE_DRAMA`, `WIDE_2SHOT`, `HIGH_ANGLE_CHAOS`)
 *  8. Prop Attachments & 3–4 Ambient Background Villagers
 *
 * Used 1-to-1 by Live Preview, Interactive Scene Editor, and 24fps CFR 1080p MP4 Export.
 */
object CentralDirectorEngine {

    const val MIN_DUO_WORLD_SEPARATION = 3.2f
    const val WIDE_2SHOT_WORLD_SEPARATION = 3.8f
    const val MIN_ADDED_CHARACTER_SPACING = 2.4f
    const val PARTNER_FACING_YAW_RAD = 0.48f // ~27.5 deg turned toward conversation partner
    const val STAGE_WORLD_SPAN_X = 7.6f

    // Realistic character height (~0.72 relative to the 3.6-unit Panchayat Bhawan veranda)
    const val PANCHAYAT_VERANDA_HEIGHT_UNITS = 3.60f
    const val CHARACTER_BASE_WORLD_HEIGHT = 2.60f

    // Safe courtyard stage bounds so dragged characters NEVER clip into Panchayat Bhawan walls (z >= 7.2) or fall off-screen
    const val STAGE_MIN_WORLD_X = -5.4f
    const val STAGE_MAX_WORLD_X = 5.4f
    const val STAGE_MIN_WORLD_Z = -1.2f
    const val STAGE_MAX_WORLD_Z = 5.6f

    data class GroupFramingSolution(
        val actorCount: Int,
        val minX: Float,
        val maxX: Float,
        val centerX: Float,
        val centerZ: Float,
        val spread: Float,
        val recommendedDistanceZ: Float,
        val recommendedCamY: Float,
        val centerY: Float = 0f
    )

    data class StageAnchorPose(
        val centerX: Float = 0f,
        val worldZ: Float = 2.20f,
        val worldY: Float = 0f,
        val hasCustomAnchor: Boolean = false
    )

    /**
     * Resolves authentic Phulera landmark stage anchors (`anchor` + `location` + `bg`)
     * so characters stand/sit at Flag Chabutra, Water Tanki Top, Peepal Chabutra,
     * Panchayat Courtyard, Office Interior, Mandir, Khet, or Pradhan Aangan without clumping.
     */
    fun resolveStageAnchorForCue(
        sceneBgId: String,
        locationId: String?,
        anchorId: String?
    ): StageAnchorPose {
        val normAnchor = anchorId.orEmpty().trim().lowercase().replace('-', '_').replace(' ', '_')
        val normLoc = locationId.orEmpty().trim().lowercase().replace('-', '_').replace(' ', '_')
        val normBg = sceneBgId.trim().lowercase()

        return when {
            normAnchor in setOf("water_tanki_top", "tanki_top", "water_tank_top", "tanki_rooftop") ||
                normLoc in setOf("water_tanki_top", "tanki_top") ->
                StageAnchorPose(centerX = -3.8f, worldZ = 9.8f, worldY = 6.88f, hasCustomAnchor = true)
            normAnchor in setOf("flag_chabutra", "chabutra_flag", "tiranga_chabutra") ||
                normLoc in setOf("flag_chabutra") ->
                StageAnchorPose(centerX = -3.6f, worldZ = 4.6f, worldY = 0f, hasCustomAnchor = true)
            normAnchor in setOf("peepal_chabutra_sit", "chabutra_sit") ->
                StageAnchorPose(centerX = 0.2f, worldZ = 6.2f, worldY = 0.55f, hasCustomAnchor = true)
            normAnchor in setOf("peepal_chabutra", "peepal_chowk") ->
                StageAnchorPose(centerX = 0.0f, worldZ = 4.8f, worldY = 0f, hasCustomAnchor = true)
            normAnchor in setOf("sachiv_desk", "office_desk") || normBg == "panchayat_office_interior" ->
                StageAnchorPose(centerX = 0f, worldZ = 2.20f, worldY = 0f, hasCustomAnchor = false)
            else -> StageAnchorPose(centerX = 0f, worldZ = 2.20f, worldY = 0f, hasCustomAnchor = false)
        }
    }

    data class SkyLightingSpec(
        val lighting: LightingMode,
        val skyTopColor: Int,
        val skyMidColor: Int,
        val skyHorizonColor: Int,
        val fogColor: Int,
        val fogDensity: Float,
        val starsVisible: Boolean,
        val moonVisible: Boolean,
        val sunVisible: Boolean,
        val sunColor: Int,
        val lanternGlowVisible: Boolean,
        val directionalIntensity: Float
    )

    data class ResolvedActorState(
        val slot: ActorSlot,
        val characterId: String,
        val rig: CharacterRig,
        val worldX: Float,
        val worldZ: Float,
        val xNorm: Float,
        val footYOffsetPx: Float,
        val facingRight: Boolean,
        val yawRad: Float,          // +0.48 left->right, -0.48 right->left, 0.0 straight at camera
        val eyeGazeLocalX: Float,   // +3.8 toward partner (in local facing coords), 0.0 straight at camera
        val facingMode: FacingMode,
        val isSpeaker: Boolean,
        val isReactionTarget: Boolean,
        val emotion: Emotion,
        val action: CharacterAction,
        val interaction: StoryInteraction,
        val interactionProgress: Float,
        val listenerReaction: ListenerReaction?,
        val tiltOverrideDeg: Float,
        val entranceAlpha: Float,
        val isDeadpanCameraStare: Boolean,
        val handPropId: String?,
        val scaleMultiplier: Float = 1.0f,
        val isSitting: Boolean = action == CharacterAction.SIT,
        val attire: CharacterAttire = CharacterAttire.DEFAULT,
        val manualHandGesture: ManualHandGesture = ManualHandGesture.IDLE_STILL,
        val worldY: Float = 0f
    )

    enum class ActorSlot { SOLO_CENTER, LEFT, RIGHT, CUSTOM }

    enum class VillagerActivity { WALK_ROAD, SIT_STALL_CHAT, STAND_TANKI }

    data class AmbientVillagerState(
        val id: String,
        val worldX: Float,
        val worldZ: Float,
        val facingRight: Boolean,
        val activity: VillagerActivity,
        val shirtColor: Int,
        val lowerColor: Int,
        val hasTurbanOrDupatta: Boolean,
        val animPhase: Float
    )

    data class ResolvedSceneState(
        val timeSec: Float,
        val lighting: LightingMode,
        val skySpec: SkyLightingSpec,
        val isSoloMode: Boolean,
        val hasCustomCast: Boolean,
        val leftActor: ResolvedActorState?,
        val rightActor: ResolvedActorState?,
        val activeActors: List<ResolvedActorState>,
        val speakerActor: ResolvedActorState?,
        val listenerActor: ResolvedActorState?,
        val actorWorldSeparation: Float,
        val groupFraming: GroupFramingSolution,
        val blockingMode: BlockingMode,
        val interaction: StoryInteraction,
        val choreographyPlan: StoryChoreographyDirector.ChoreographyFramePlan,
        val shotPlan: AutoCameraDirector.ShotPlan,
        val cameraAngle: CinemaCameraAngle,
        val ambientVillagers: List<AmbientVillagerState>,
        val bgCharacterIds: List<String>,
        val easedSpeakerWorldX: Float = speakerActor?.worldX ?: 0f,
        val easedSpeakerXNorm: Float = speakerActor?.xNorm ?: 0.5f
    )

    /**
     * Strictly maps [LightingMode] (defaulting to DAY) to exact Sky, Fog, Sun/Moon, Starfield, and Lantern state.
     * Guarantees stars & moon are NEVER visible in `day` or `evening`!
     */
    fun resolveSkyLightingSpec(rawLighting: LightingMode?): SkyLightingSpec {
        val lighting = rawLighting ?: LightingMode.DAY
        return when (lighting) {
            LightingMode.DAY -> SkyLightingSpec(
                lighting = LightingMode.DAY,
                skyTopColor = 0xFF62B6FF.toInt(),     // Bright clear sky blue
                skyMidColor = 0xFF8BCBFF.toInt(),
                skyHorizonColor = 0xFFDCEFFF.toInt(),
                fogColor = 0xFFB5DCFA.toInt(),
                fogDensity = 0.017f,
                starsVisible = false,
                moonVisible = false,
                sunVisible = true,
                sunColor = 0xFFFFF9D6.toInt(),
                lanternGlowVisible = false,
                directionalIntensity = 1.0f
            )
            LightingMode.EVENING -> SkyLightingSpec(
                lighting = LightingMode.EVENING,
                skyTopColor = 0xFFC95C2B.toInt(),     // Warm sunset orange (zero night-navy tint!)
                skyMidColor = 0xFFF48C42.toInt(),     // Requested warm golden-orange sunset sky
                skyHorizonColor = 0xFFFFD28A.toInt(),
                fogColor = 0xFFF48C42.toInt(),
                fogDensity = 0.021f,
                starsVisible = false,
                moonVisible = false,
                sunVisible = true,
                sunColor = 0xFFFF9E3D.toInt(),
                lanternGlowVisible = true,
                directionalIntensity = 0.85f
            )
            LightingMode.NIGHT -> SkyLightingSpec(
                lighting = LightingMode.NIGHT,
                skyTopColor = 0xFF0B1026.toInt(),     // Deep navy night sky
                skyMidColor = 0xFF131D42.toInt(),
                skyHorizonColor = 0xFF223262.toInt(),
                fogColor = 0xFF0B1026.toInt(),
                fogDensity = 0.025f,
                starsVisible = true,
                moonVisible = true,
                sunVisible = false,
                sunColor = 0xFFFAF4CF.toInt(),
                lanternGlowVisible = true,
                directionalIntensity = 0.55f
            )
            LightingMode.RAIN -> SkyLightingSpec(
                lighting = LightingMode.RAIN,
                skyTopColor = 0xFF3B4D5E.toInt(),
                skyMidColor = 0xFF5A6E80.toInt(),
                skyHorizonColor = 0xFF8A9CAA.toInt(),
                fogColor = 0xFF6D7F8E.toInt(),
                fogDensity = 0.028f,
                starsVisible = false,
                moonVisible = false,
                sunVisible = false,
                sunColor = 0xFFCBD5E1.toInt(),
                lanternGlowVisible = false,
                directionalIntensity = 0.72f
            )
        }
    }

    /**
     * Smart Auto-Framing Camera bounding-box solver (`computeGroupFraming`).
     * Automatically adapts camera center (`lookAt.x`), pullback distance (`z`), and height (`y`)
     * for 1, 2, 3, 4, 5+ characters so everyone fits inside the 16:9 frame with balanced margins.
     */
    fun computeGroupFraming(activeActors: List<ResolvedActorState>): GroupFramingSolution {
        if (activeActors.isEmpty()) {
            return GroupFramingSolution(
                actorCount = 0,
                minX = 0f,
                maxX = 0f,
                centerX = 0f,
                centerZ = 2.2f,
                spread = 0f,
                recommendedDistanceZ = 7.8f,
                recommendedCamY = 2.40f,
                centerY = 0f
            )
        }
        val minX = activeActors.minOf { it.worldX }
        val maxX = activeActors.maxOf { it.worldX }
        val centerX = (minX + maxX) * 0.5f
        val centerZ = activeActors.map { it.worldZ }.average().toFloat()
        val centerY = activeActors.map { it.worldY }.average().toFloat()
        val spread = (maxX - minX).coerceAtLeast(0f)
        val count = activeActors.size

        val distanceZ = when {
            count <= 1 -> 5.5f
            count == 2 -> maxOf(7.8f, 5.2f + spread * 1.15f)
            else -> maxOf(8.5f, 5.2f + spread * 1.15f)
        }
        val camY = when {
            count <= 1 -> 2.15f
            count == 2 -> (2.40f + (distanceZ - 7.8f).coerceAtLeast(0f) * 0.10f).coerceIn(2.40f, 3.6f)
            else -> (2.45f + (distanceZ - 8.5f).coerceAtLeast(0f) * 0.14f).coerceIn(2.45f, 4.6f)
        }
        return GroupFramingSolution(
            actorCount = count,
            minX = minX,
            maxX = maxX,
            centerX = centerX,
            centerZ = centerZ,
            spread = spread,
            recommendedDistanceZ = distanceZ,
            recommendedCamY = camY,
            centerY = centerY
        )
    }

    /**
     * Finds the nearest open stage spot at least `2.4` world units away from all existing characters
     * when the user taps `+ Add Character` in the Interactive Scene Editor.
     */
    fun findNearestOpenSpot(existingCast: List<CustomCastMember>): Pair<Float, Float> {
        val candidates = listOf(
            0.0f to 2.2f,
            2.6f to 2.2f,
            -2.6f to 2.2f,
            4.6f to 2.2f,
            -4.6f to 2.2f,
            1.3f to 3.8f,
            -1.3f to 3.8f,
            3.7f to 3.8f,
            -3.7f to 3.8f,
            0.0f to 4.4f,
            2.5f to 0.8f,
            -2.5f to 0.8f
        )
        for ((cx, cz) in candidates) {
            val clear = existingCast.all { existing ->
                val dist = hypot((cx - existing.x).toDouble(), (cz - existing.z).toDouble()).toFloat()
                val sameRow = abs(cz - existing.z) < 0.85f
                dist >= MIN_ADDED_CHARACTER_SPACING && (!sameRow || abs(cx - existing.x) >= MIN_ADDED_CHARACTER_SPACING)
            }
            if (clear) {
                return cx.coerceIn(STAGE_MIN_WORLD_X, STAGE_MAX_WORLD_X) to
                    cz.coerceIn(STAGE_MIN_WORLD_Z, STAGE_MAX_WORLD_Z)
            }
        }
        // Fallback: pick candidate maximizing minimum distance to any existing character
        val best = candidates.maxByOrNull { (cx, cz) ->
            existingCast.minOfOrNull { existing ->
                hypot((cx - existing.x).toDouble(), (cz - existing.z).toDouble()).toFloat()
            } ?: 99f
        } ?: (0f to 2.2f)
        return best.first.coerceIn(STAGE_MIN_WORLD_X, STAGE_MAX_WORLD_X) to
            best.second.coerceIn(STAGE_MIN_WORLD_Z, STAGE_MAX_WORLD_Z)
    }

    /**
     * Converts the active auto-resolved actors into an editable `List<CustomCastMember>` snapshot
     * when the user enters Edit Mode or drags/edits a character for the first time on a cue.
     */
    fun buildEditableCastFromResolved(state: ResolvedSceneState): List<CustomCastMember> {
        return state.activeActors.map { actor ->
            val editorFacing = when {
                actor.facingMode == FacingMode.CAMERA || abs(actor.yawRad) < 0.05f -> FacingMode.CAMERA
                actor.facingRight -> FacingMode.RIGHT
                else -> FacingMode.LEFT
            }
            CustomCastMember(
                name = actor.characterId,
                x = actor.worldX.coerceIn(STAGE_MIN_WORLD_X, STAGE_MAX_WORLD_X),
                z = actor.worldZ.coerceIn(STAGE_MIN_WORLD_Z, STAGE_MAX_WORLD_Z),
                facing = editorFacing,
                scale = actor.scaleMultiplier.coerceIn(0.5f, 1.4f),
                isSitting = actor.isSitting || actor.action == CharacterAction.SIT,
                attire = actor.attire,
                handGesture = actor.manualHandGesture
            )
        }
    }

    /**
     * Clamps a world `(x, z)` position strictly within safe stage boundaries.
     */
    fun clampWorldXZ(x: Float, z: Float): Pair<Float, Float> =
        x.coerceIn(STAGE_MIN_WORLD_X, STAGE_MAX_WORLD_X) to z.coerceIn(STAGE_MIN_WORLD_Z, STAGE_MAX_WORLD_Z)

    const val SPEAKER_PAN_EASE_SEC = 0.25f

    private fun smoothstep01(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Deterministically computes a smooth 0.25s eased horizontal focus (`worldX to xNorm`)
     * from the previous dialogue line's speaker to the current [speakerActor].
     * Used in 9:16 vertical Shorts preview & export so the speaking character is ALWAYS centered
     * smoothly without abrupt cuts or being pushed off to the far-left edge.
     */
    internal fun computeEasedSpeakerPosition(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        activeActors: List<ResolvedActorState>,
        speakerActor: ResolvedActorState?,
        timeSec: Float,
        defaultLeftWorldX: Float = -MIN_DUO_WORLD_SEPARATION * 0.5f,
        defaultRightWorldX: Float = MIN_DUO_WORLD_SEPARATION * 0.5f
    ): Pair<Float, Float> {
        val currWorldX = speakerActor?.worldX ?: 0f
        val currXNorm = speakerActor?.xNorm ?: 0.5f
        if (activeLine == null || activeActors.size <= 1) {
            return currWorldX to currXNorm
        }

        val lines = scene.dialogueLines
        val lineIdx = lines.indexOfFirst { it.id == activeLine.id }.let { idx ->
            if (idx >= 0) idx else lines.indexOfFirst { abs(it.startSec - activeLine.startSec) < 0.05f }
        }
        if (lineIdx <= 0) {
            return currWorldX to currXNorm
        }

        val prevLine = lines[lineIdx - 1]
        val currSpeakerId = speakerActor?.characterId ?: activeLine.speakerId
        if (prevLine.speakerId.equals(currSpeakerId, ignoreCase = true)) {
            return currWorldX to currXNorm
        }

        val prevActor = activeActors.firstOrNull { it.characterId.equals(prevLine.speakerId, ignoreCase = true) }
        val (prevWorldX, prevXNorm) = if (prevActor != null) {
            val anchoredPrevX = when (prevActor.slot) {
                ActorSlot.LEFT -> if (prevActor.worldX < -2.8f) defaultLeftWorldX else prevActor.worldX
                ActorSlot.RIGHT -> if (prevActor.worldX > 2.8f) defaultRightWorldX else prevActor.worldX
                else -> prevActor.worldX
            }
            anchoredPrevX to (0.5f + anchoredPrevX / STAGE_WORLD_SPAN_X).coerceIn(0.16f, 0.84f)
        } else if (!prevLine.cueRightCharacterId.isNullOrBlank() &&
            prevLine.speakerId.equals(prevLine.cueRightCharacterId, ignoreCase = true)
        ) {
            defaultRightWorldX to (0.5f + defaultRightWorldX / STAGE_WORLD_SPAN_X).coerceIn(0.56f, 0.84f)
        } else if (activeActors.size >= 2 &&
            activeActors[1].characterId.equals(prevLine.speakerId, ignoreCase = true)
        ) {
            defaultRightWorldX to (0.5f + defaultRightWorldX / STAGE_WORLD_SPAN_X).coerceIn(0.56f, 0.84f)
        } else {
            defaultLeftWorldX to (0.5f + defaultLeftWorldX / STAGE_WORLD_SPAN_X).coerceIn(0.16f, 0.44f)
        }

        val elapsed = (timeSec - activeLine.startSec).coerceAtLeast(0f)
        val t = smoothstep01(elapsed / SPEAKER_PAN_EASE_SEC)
        val easedWorldX = prevWorldX + (currWorldX - prevWorldX) * t
        val easedXNorm = prevXNorm + (currXNorm - prevXNorm) * t
        return easedWorldX to easedXNorm
    }

    /**
     * Single deterministic entry point: `resolveSceneState(t, cue)` unifying lighting, solo character
     * visibility, custom multi-character cast edits, Smart Auto-Framing, guaranteed non-overlapping
     * world positions, 3/4 character facing + eye-line, camera framing, prop attachments, and ambient villagers.
     */
    fun resolveSceneState(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        customRigs: List<CharacterRig> = emptyList(),
        isShortVerticalMode: Boolean = false,
        isPortrait: Boolean = false,
        isSceneEditMode: Boolean = false
    ): ResolvedSceneState {
        // 1. Strict Lighting Binding directly from cue.light -> scene.lighting -> DAY
        val resolvedLighting = activeLine?.cueLighting ?: scene.lighting
        val skySpec = resolveSkyLightingSpec(resolvedLighting)
        val explicitHandProp = resolveExplicitHandProp(activeLine?.propId)
        val camCue = activeLine?.cameraCue ?: CameraCue.WIDE_TWO_SHOT

        val customCast = activeLine?.customCast?.takeIf { it.isNotEmpty() }
        if (customCast != null) {
            return resolveCustomCastSceneState(
                scene = scene,
                activeLine = activeLine,
                customCast = customCast,
                timeSec = timeSec,
                customRigs = customRigs,
                resolvedLighting = resolvedLighting,
                skySpec = skySpec,
                explicitHandProp = explicitHandProp,
                camCue = camCue,
                isShortVerticalMode = isShortVerticalMode,
                isPortrait = isPortrait,
                isSceneEditMode = isSceneEditMode
            )
        }

        // 2. Resolve Solo vs Duo Cast cleanly (IMMEDIATELY unmount right_character when empty/solo_outro)
        val rawSoloFlag = (activeLine?.isSoloCue == true) ||
            (activeLine?.blocking == BlockingMode.SOLO_OUTRO) ||
            (activeLine?.cueRightCharacterId != null && activeLine.cueRightCharacterId.isBlank()) ||
            (scene.charactersPresent.size <= 1)

        val sortedPlacements = scene.charactersPresent.sortedBy { it.xNorm }
        val baseLeftId = activeLine?.cueLeftCharacterId?.takeIf { it.isNotBlank() }
            ?: sortedPlacements.firstOrNull()?.characterId
            ?: activeLine?.speakerId?.takeIf { it.isNotBlank() }
            ?: "pradhan_ji"

        val baseRightId: String? = if (rawSoloFlag) {
            null
        } else {
            val candidate = activeLine?.cueRightCharacterId?.takeIf { it.isNotBlank() }
                ?: sortedPlacements.getOrNull(1)?.characterId
            candidate?.takeUnless { it.equals(baseLeftId, ignoreCase = true) }
        }
        val isSoloMode = baseRightId.isNullOrBlank()

        // 2b. Phulera Universe Brain: Relationship & Faction Blocking + Sachiv/Rinki Golden-Evening Mood
        val castIdsForLore = listOfNotNull(baseLeftId, baseRightId)
        val speakerCharIdPrelim = when {
            isSoloMode -> baseLeftId
            activeLine != null && activeLine.speakerId.equals(baseRightId, ignoreCase = true) -> baseRightId!!
            else -> baseLeftId
        }
        val loreBlocking = PhuleraLoreEngine.resolveRelationshipBlocking(castIdsForLore, speakerCharIdPrelim)
        val effectiveLighting = if (
            loreBlocking.preferredLightingOverride != null &&
            activeLine?.cueLighting == null &&
            scene.lighting == LightingMode.DAY &&
            !scene.backgroundLocked
        ) {
            loreBlocking.preferredLightingOverride
        } else {
            resolvedLighting
        }
        val effectiveSkySpec = if (effectiveLighting != resolvedLighting) {
            resolveSkyLightingSpec(effectiveLighting)
        } else {
            skySpec
        }

        val effectivePlacements: List<SceneCharacterPlacement> = if (isSoloMode) {
            listOf(
                SceneCharacterPlacement(
                    characterId = baseLeftId,
                    xNorm = 0.50f,
                    facingRight = true,
                    propId = null
                )
            )
        } else {
            listOf(
                SceneCharacterPlacement(
                    characterId = baseLeftId,
                    xNorm = 0.27f,
                    facingRight = true,
                    propId = null
                ),
                SceneCharacterPlacement(
                    characterId = baseRightId!!,
                    xNorm = 0.73f,
                    facingRight = false,
                    propId = null
                )
            )
        }
        val normalizedScene = scene.copy(
            lighting = effectiveLighting,
            charactersPresent = effectivePlacements
        )

        val stageAnchor = resolveStageAnchorForCue(
            sceneBgId = scene.backgroundId,
            locationId = activeLine?.locationId,
            anchorId = activeLine?.anchorId
        )
        val poseLower = activeLine?.pose.orEmpty().trim().lowercase().replace('-', '_').replace(' ', '_')
        val isPoseDeadpanStare = poseLower in setOf("deadpan_stare", "stare", "camera_stare", "office_stare") ||
            camCue == CameraCue.DEADPAN_STARE ||
            camCue == CameraCue.DEADPAN_ZOOM_IN
        val isPoseSit = poseLower in setOf("sit", "seated", "chabutra_sit")
        val isPosePeekOrHide = poseLower in setOf("peek", "hide", "sneak", "crouch")
        val isPoseLean = poseLower in setOf("lean", "casual_lean")

        val resolvedSpeakerCanonical = activeLine?.speakerId?.let {
            ScriptEntityDetector.resolveCharacterId(it, customRigs)
        }.orEmpty()
        val speakerCharId = when {
            isSoloMode -> baseLeftId
            activeLine != null && (
                activeLine.speakerId.equals(baseRightId, ignoreCase = true) ||
                    resolvedSpeakerCanonical.equals(baseRightId, ignoreCase = true) ||
                    ScriptEntityDetector.resolveCharacterId(baseRightId.orEmpty(), customRigs).equals(resolvedSpeakerCanonical, ignoreCase = true)
                ) -> baseRightId!!
            else -> baseLeftId
        }
        val listenerCharId: String? = when {
            isSoloMode -> null
            speakerCharId.equals(baseLeftId, ignoreCase = true) -> baseRightId
            else -> baseLeftId
        }

        val foregroundIds = effectivePlacements.map { it.characterId.lowercase() }.toSet()
        val bgCharacterIds = (scene.backgroundCharacters + activeLine?.backgroundCharacters.orEmpty())
            .map { it.trim() }
            .filter { it.isNotBlank() && it.lowercase() !in foregroundIds }
            .distinct()
            .take(4)

        // 3. Evaluate Story Choreography & Blocking Director
        val choreographyPlan = StoryChoreographyDirector.evaluateFrame(
            scene = normalizedScene,
            activeLine = activeLine,
            speakerCharId = speakerCharId,
            listenerCharId = listenerCharId,
            timeSec = timeSec,
            bgCharacterIds = bgCharacterIds
        )

        val effectiveBlocking = when {
            isSoloMode -> BlockingMode.SOLO_OUTRO
            activeLine?.blocking != null -> choreographyPlan.blockingMode
            loreBlocking.dynamic != PhuleraLoreEngine.RelationshipDynamic.STANDARD_VILLAGE -> loreBlocking.blockingMode
            else -> choreographyPlan.blockingMode
        }
        val isWide2Shot = !isSoloMode && (camCue == CameraCue.WIDE_TWO_SHOT || camCue == CameraCue.WIDE)
        val requiredSeparation = when {
            isWide2Shot -> WIDE_2SHOT_WORLD_SEPARATION
            loreBlocking.dynamic != PhuleraLoreEngine.RelationshipDynamic.STANDARD_VILLAGE -> loreBlocking.worldSeparationUnits
            else -> MIN_DUO_WORLD_SEPARATION
        }

        // 4. Compute Guaranteed Non-Overlapping World Positions & True Character Facing / Eye-Line
        val baseShotPlan = AutoCameraDirector.evaluateShotPlan(
            scene = normalizedScene,
            activeLine = activeLine,
            timeSec = timeSec,
            customRigs = customRigs
        )

        val resolvedLeftActor: ResolvedActorState
        val resolvedRightActor: ResolvedActorState?

        if (isSoloMode) {
            val acting = choreographyPlan.characterStates[baseLeftId]
            val rig = CharacterCatalog.findById(baseLeftId, customRigs)
            val soloEmotion = acting?.effectiveEmotion ?: activeLine?.emotion ?: Emotion.LAUGH
            val rawSoloAction = acting?.effectiveAction ?: activeLine?.action ?: CharacterAction.WAVE
            val soloAction = if (isPoseSit) CharacterAction.SIT else rawSoloAction
            val soloPeekOffset = if (isPosePeekOrHide) 16f else 0f
            resolvedLeftActor = ResolvedActorState(
                slot = ActorSlot.SOLO_CENTER,
                characterId = baseLeftId,
                rig = rig,
                worldX = stageAnchor.centerX,
                worldZ = stageAnchor.worldZ,
                xNorm = 0.50f,
                footYOffsetPx = (acting?.animatedFootYOffsetPx ?: 0f) + soloPeekOffset,
                facingRight = true,
                yawRad = 0f,       // Straight at camera for solo_outro!
                eyeGazeLocalX = 0f,
                facingMode = FacingMode.CAMERA,
                isSpeaker = activeLine != null,
                isReactionTarget = false,
                emotion = soloEmotion,
                action = soloAction,
                interaction = acting?.interaction ?: StoryInteraction.NONE,
                interactionProgress = acting?.interactionProgress ?: 0f,
                listenerReaction = null,
                tiltOverrideDeg = (acting?.tiltOverrideDeg ?: 0f) + if (isPoseLean) 6f else if (isPosePeekOrHide) -8f else 0f,
                entranceAlpha = 1f,
                isDeadpanCameraStare = isPoseDeadpanStare,
                handPropId = explicitHandProp,
                isSitting = soloAction == CharacterAction.SIT,
                worldY = stageAnchor.worldY
            )
            resolvedRightActor = null
        } else {
            val leftActing = choreographyPlan.characterStates[baseLeftId]
            val rightActing = choreographyPlan.characterStates[baseRightId!!]

            val defaultHalfSep = requiredSeparation * 0.5f
            val leftRawWorldX = leftActing?.animatedXNorm?.let { (it - 0.5f) * STAGE_WORLD_SPAN_X } ?: -defaultHalfSep
            val rightRawWorldX = rightActing?.animatedXNorm?.let { (it - 0.5f) * STAGE_WORLD_SPAN_X } ?: defaultHalfSep

            // Enforce faction-aware separation (2.4 gossip / 2.8 camp / 3.2 authority / 3.6 rival clash / 3.8 wide_2shot)
            var leftWorldX = leftRawWorldX.coerceIn(-2.55f, -defaultHalfSep)
            var rightWorldX = rightRawWorldX.coerceIn(defaultHalfSep, 2.55f)
            if (isWide2Shot) {
                leftWorldX = -WIDE_2SHOT_WORLD_SEPARATION * 0.5f  // -1.9
                rightWorldX = WIDE_2SHOT_WORLD_SEPARATION * 0.5f  // +1.9
            } else if (loreBlocking.dynamic != PhuleraLoreEngine.RelationshipDynamic.STANDARD_VILLAGE) {
                leftWorldX = -defaultHalfSep
                rightWorldX = defaultHalfSep
            } else if (rightWorldX - leftWorldX < requiredSeparation) {
                val mid = ((leftWorldX + rightWorldX) * 0.5f).coerceIn(-0.45f, 0.45f)
                leftWorldX = (mid - requiredSeparation * 0.5f).coerceAtLeast(-2.65f)
                rightWorldX = leftWorldX + requiredSeparation
            }

            // Offset by authentic Phulera landmark anchor (`flag_chabutra`, `water_tanki_top`, etc.) while keeping local xNorm balanced
            val localLeftX = leftWorldX
            val localRightX = rightWorldX
            leftWorldX += stageAnchor.centerX
            rightWorldX += stageAnchor.centerX

            val leftIsSpeaker = activeLine != null && speakerCharId.equals(baseLeftId, ignoreCase = true)
            val rightIsSpeaker = activeLine != null && speakerCharId.equals(baseRightId, ignoreCase = true)
            val leftIsReaction = baseShotPlan.isMidLineReactionCut && baseShotPlan.reactionTargetId.equals(baseLeftId, ignoreCase = true)
            val rightIsReaction = baseShotPlan.isMidLineReactionCut && baseShotPlan.reactionTargetId.equals(baseRightId, ignoreCase = true)

            val isShortsFraming = (isShortVerticalMode || isPortrait) && !isSceneEditMode
            val isPunchlineCut = baseShotPlan.isPunchlineReactionCut
            if (isShortsFraming) {
                // In 9:16 Shorts mode, keep the active focus character centered and offset the other outside the 9:16 crop (±4.2 units)
                // so a disembodied arm or half-face never pokes in from the left/right screen edge!
                val focusLeft = if (isPunchlineCut) leftIsReaction else leftIsSpeaker
                val focusRight = if (isPunchlineCut) rightIsReaction else rightIsSpeaker
                if (focusLeft && !focusRight) {
                    rightWorldX = stageAnchor.centerX + 4.2f
                } else if (focusRight && !focusLeft) {
                    leftWorldX = stageAnchor.centerX - 4.2f
                }
            }

            // True Character Facing & Eye-Line:
            // Turn toward each other (±0.48 rad / ~28°) on conversations/confrontations/hangouts;
            // Face straight at camera (0.0 rad) on deadpan_zoom_in, deadpan_stare, face_zoom, or explicit facing=camera!
            val speakerCameraFacingCue = camCue == CameraCue.DEADPAN_ZOOM_IN ||
                camCue == CameraCue.DEADPAN_STARE ||
                isPoseDeadpanStare
            val leftFacesCamera = (speakerCameraFacingCue && leftIsSpeaker) ||
                (leftActing?.facingMode == FacingMode.CAMERA && activeLine?.facing == FacingMode.CAMERA)
            val rightFacesCamera = (speakerCameraFacingCue && rightIsSpeaker) ||
                (rightActing?.facingMode == FacingMode.CAMERA && activeLine?.facing == FacingMode.CAMERA)

            val leftYaw = if (leftFacesCamera) 0f else +PARTNER_FACING_YAW_RAD
            val rightYaw = if (rightFacesCamera) 0f else -PARTNER_FACING_YAW_RAD
            val leftGaze = if (leftFacesCamera) 0f else 3.8f
            val rightGaze = if (rightFacesCamera) 0f else 3.8f

            val sfxLower = activeLine?.sfxId.orEmpty().trim().lowercase()
            val punchlineListenerEmotion = if (sfxLower == "record_scratch" || sfxLower == "dramatic_thud") {
                Emotion.SHOCKED
            } else {
                Emotion.DEADPAN
            }
            val isOfficeInterior = scene.backgroundId.equals("panchayat_office_interior", ignoreCase = true)
            val leftCanonical = PhuleraLoreEngine.resolveCanonicalCharacterId(baseLeftId) ?: baseLeftId.lowercase()
            val rightCanonical = PhuleraLoreEngine.resolveCanonicalCharacterId(baseRightId) ?: baseRightId.lowercase()

            val leftEmotion = when {
                isPunchlineCut && leftIsReaction && !leftIsSpeaker -> punchlineListenerEmotion
                leftIsSpeaker -> leftActing?.effectiveEmotion ?: activeLine!!.emotion
                loreBlocking.listenerEmotionHint != null && leftActing?.effectiveEmotion == null -> loreBlocking.listenerEmotionHint
                else -> leftActing?.effectiveEmotion ?: PhuleraLoreEngine.getDefaultEmotion(leftCanonical)
            }
            val rightEmotion = when {
                isPunchlineCut && rightIsReaction && !rightIsSpeaker -> punchlineListenerEmotion
                rightIsSpeaker -> rightActing?.effectiveEmotion ?: activeLine!!.emotion
                loreBlocking.listenerEmotionHint != null && rightActing?.effectiveEmotion == null -> loreBlocking.listenerEmotionHint
                else -> rightActing?.effectiveEmotion ?: PhuleraLoreEngine.getDefaultEmotion(rightCanonical)
            }
            val leftAction = when {
                isPunchlineCut && !leftIsSpeaker -> CharacterAction.IDLE // Zero arm movement during 0.9s reaction cut!
                leftIsSpeaker && isPoseSit -> CharacterAction.SIT
                isOfficeInterior && leftCanonical == "sachiv_ji" && activeLine?.action != CharacterAction.WALK -> CharacterAction.SIT
                leftIsSpeaker -> leftActing?.effectiveAction ?: activeLine!!.action
                else -> leftActing?.effectiveAction ?: CharacterAction.IDLE
            }
            val rightAction = when {
                isPunchlineCut && !rightIsSpeaker -> CharacterAction.IDLE // Zero arm movement during 0.9s reaction cut!
                rightIsSpeaker && isPoseSit -> CharacterAction.SIT
                isOfficeInterior && rightCanonical == "sachiv_ji" && activeLine?.action != CharacterAction.WALK -> CharacterAction.SIT
                rightIsSpeaker -> rightActing?.effectiveAction ?: activeLine!!.action
                else -> rightActing?.effectiveAction ?: CharacterAction.IDLE
            }
            val leftListenerReaction = when {
                leftIsSpeaker -> null
                isPunchlineCut && leftIsReaction -> ListenerReaction.DEADPAN_BLINK
                else -> leftActing?.listenerReaction ?: loreBlocking.preferredListenerReaction
            }
            val rightListenerReaction = when {
                rightIsSpeaker -> null
                isPunchlineCut && rightIsReaction -> ListenerReaction.DEADPAN_BLINK
                else -> rightActing?.listenerReaction ?: loreBlocking.preferredListenerReaction
            }

            val leftXNormMin = if (isShortsFraming) -0.10f else 0.16f
            val rightXNormMax = if (isShortsFraming) 1.10f else 0.84f
            val speakerPeekOffset = if (isPosePeekOrHide) 14f else 0f
            val speakerPoseTilt = if (isPoseLean) 6f else if (isPosePeekOrHide) -8f else 0f

            // Anchor BOTH actors on stageAnchor.worldZ / stageAnchor.worldY for uniform scale & grounded landmark placement
            resolvedLeftActor = ResolvedActorState(
                slot = ActorSlot.LEFT,
                characterId = baseLeftId,
                rig = CharacterCatalog.findById(baseLeftId, customRigs),
                worldX = leftWorldX,
                worldZ = stageAnchor.worldZ,
                xNorm = (0.5f + localLeftX / STAGE_WORLD_SPAN_X).coerceIn(leftXNormMin, 0.44f),
                footYOffsetPx = (leftActing?.animatedFootYOffsetPx ?: 0f) + if (leftIsSpeaker) speakerPeekOffset else 0f,
                facingRight = true,
                yawRad = leftYaw,
                eyeGazeLocalX = leftGaze,
                facingMode = if (leftFacesCamera) FacingMode.CAMERA else FacingMode.PARTNER,
                isSpeaker = leftIsSpeaker,
                isReactionTarget = leftIsReaction,
                emotion = leftEmotion,
                action = leftAction,
                interaction = leftActing?.interaction ?: StoryInteraction.NONE,
                interactionProgress = leftActing?.interactionProgress ?: 0f,
                listenerReaction = leftListenerReaction,
                tiltOverrideDeg = (leftActing?.tiltOverrideDeg ?: 0f) + if (leftIsSpeaker) speakerPoseTilt else 0f,
                entranceAlpha = 1f,
                isDeadpanCameraStare = (isPoseDeadpanStare && leftIsSpeaker) || (isPunchlineCut && leftIsReaction && punchlineListenerEmotion == Emotion.DEADPAN),
                handPropId = if (leftIsSpeaker) explicitHandProp else null,
                isSitting = leftAction == CharacterAction.SIT,
                worldY = stageAnchor.worldY
            )

            resolvedRightActor = ResolvedActorState(
                slot = ActorSlot.RIGHT,
                characterId = baseRightId,
                rig = CharacterCatalog.findById(baseRightId, customRigs),
                worldX = rightWorldX,
                worldZ = stageAnchor.worldZ,
                xNorm = (0.5f + localRightX / STAGE_WORLD_SPAN_X).coerceIn(0.56f, rightXNormMax),
                footYOffsetPx = (rightActing?.animatedFootYOffsetPx ?: 0f) + if (rightIsSpeaker) speakerPeekOffset else 0f,
                facingRight = false,
                yawRad = rightYaw,
                eyeGazeLocalX = rightGaze,
                facingMode = if (rightFacesCamera) FacingMode.CAMERA else FacingMode.PARTNER,
                isSpeaker = rightIsSpeaker,
                isReactionTarget = rightIsReaction,
                emotion = rightEmotion,
                action = rightAction,
                interaction = rightActing?.interaction ?: StoryInteraction.NONE,
                interactionProgress = rightActing?.interactionProgress ?: 0f,
                listenerReaction = rightListenerReaction,
                tiltOverrideDeg = (rightActing?.tiltOverrideDeg ?: 0f) + if (rightIsSpeaker) speakerPoseTilt else 0f,
                entranceAlpha = 1f,
                isDeadpanCameraStare = (isPoseDeadpanStare && rightIsSpeaker) || (isPunchlineCut && rightIsReaction && punchlineListenerEmotion == Emotion.DEADPAN),
                handPropId = if (rightIsSpeaker) explicitHandProp else null,
                isSitting = rightAction == CharacterAction.SIT,
                worldY = stageAnchor.worldY
            )
        }

        val activeActors = listOfNotNull(resolvedLeftActor, resolvedRightActor)
        val speakerActor = activeActors.firstOrNull { it.isSpeaker } ?: resolvedLeftActor
        val listenerActor = if (isSoloMode) null else activeActors.firstOrNull { !it.isSpeaker }
        val actualSeparation = if (resolvedRightActor != null) {
            abs(resolvedRightActor.worldX - resolvedLeftActor.worldX)
        } else 0f
        val groupFraming = computeGroupFraming(activeActors)

        val speakerLeftAnchorX = stageAnchor.centerX + if (isWide2Shot) -WIDE_2SHOT_WORLD_SEPARATION * 0.5f else -MIN_DUO_WORLD_SEPARATION * 0.5f
        val speakerRightAnchorX = stageAnchor.centerX + if (isWide2Shot) WIDE_2SHOT_WORLD_SEPARATION * 0.5f else MIN_DUO_WORLD_SEPARATION * 0.5f
        val (easedSpeakerWorldX, easedSpeakerXNorm) = computeEasedSpeakerPosition(
            scene = normalizedScene,
            activeLine = activeLine,
            activeActors = activeActors,
            speakerActor = speakerActor,
            timeSec = timeSec,
            defaultLeftWorldX = speakerLeftAnchorX,
            defaultRightWorldX = speakerRightAnchorX
        )

        // 5. Refine ShotPlan with exact resolved speaker/listener X + 9:16 Short framing
        val trackedFocusActor = if (baseShotPlan.isMidLineReactionCut && listenerActor != null) listenerActor else speakerActor
        val trackedShotPlan = when {
            isSceneEditMode -> baseShotPlan.copy(
                targetXNorm = (0.5f + groupFraming.centerX / 11.2f).coerceIn(0.25f, 0.75f),
                targetYNorm = 0.50f,
                targetZoom = (1.0f - (groupFraming.spread - 3.6f).coerceAtLeast(0f) * 0.045f).coerceIn(0.78f, 1.0f)
            )
            isSoloMode -> baseShotPlan.copy(
                targetXNorm = 0.50f,
                targetYNorm = 0.49f,
                targetZoom = if (isShortVerticalMode && isPortrait) 1.24f else 1.12f
            )
            isShortVerticalMode || isPortrait -> baseShotPlan.copy(
                targetXNorm = easedSpeakerXNorm.coerceIn(0.18f, 0.82f),
                targetYNorm = 0.50f,
                targetZoom = (baseShotPlan.targetZoom * 1.15f).coerceIn(1.18f, 1.48f),
                easeDurationSec = SPEAKER_PAN_EASE_SEC
            )
            baseShotPlan.targetZoom > 1.06f -> baseShotPlan.copy(
                targetXNorm = trackedFocusActor.xNorm.coerceIn(0.20f, 0.80f)
            )
            else -> baseShotPlan
        }

        val cameraAngle = CinemaDroneDirector.resolveActiveAngle(
            scene = normalizedScene,
            activeLine = activeLine,
            timeSec = timeSec,
            speakerXNorm = speakerActor.xNorm,
            blockingMode = effectiveBlocking,
            interaction = choreographyPlan.interaction,
            isMidLineReactionCut = trackedShotPlan.isMidLineReactionCut,
            reactionTargetXNorm = listenerActor?.xNorm,
            isSoloMode = isSoloMode,
            activeActorCount = activeActors.size,
            isSceneEditMode = isSceneEditMode
        )

        // 6. Deterministic Ambient Background Villagers (3–4 living village figures at background depth)
        val ambientVillagers = resolveAmbientBackgroundVillagers(
            backgroundId = scene.backgroundId,
            timeSec = timeSec
        )

        return ResolvedSceneState(
            timeSec = timeSec,
            lighting = effectiveLighting,
            skySpec = effectiveSkySpec,
            isSoloMode = isSoloMode,
            hasCustomCast = false,
            leftActor = resolvedLeftActor,
            rightActor = resolvedRightActor,
            activeActors = activeActors,
            speakerActor = speakerActor,
            listenerActor = listenerActor,
            actorWorldSeparation = actualSeparation,
            groupFraming = groupFraming,
            blockingMode = effectiveBlocking,
            interaction = choreographyPlan.interaction,
            choreographyPlan = choreographyPlan,
            shotPlan = trackedShotPlan,
            cameraAngle = cameraAngle,
            ambientVillagers = ambientVillagers,
            bgCharacterIds = bgCharacterIds,
            easedSpeakerWorldX = if (trackedShotPlan.isPunchlineReactionCut && listenerActor != null) listenerActor.worldX else easedSpeakerWorldX,
            easedSpeakerXNorm = if (trackedShotPlan.isPunchlineReactionCut && listenerActor != null) listenerActor.xNorm else easedSpeakerXNorm
        )
    }

    /**
     * Resolves a user-edited multi-character cast (`cue.custom_cast` with 1, 2, 3, 4, 5+ characters)
     * with exact dragged `(x, z)` coordinates, flipped facing (`LEFT` / `RIGHT` / `CAMERA`),
     * and automatic Smart Auto-Framing (`computeGroupFraming`).
     */
    private fun resolveCustomCastSceneState(
        scene: ComedyScene,
        activeLine: DialogueLine,
        customCast: List<CustomCastMember>,
        timeSec: Float,
        customRigs: List<CharacterRig>,
        resolvedLighting: LightingMode,
        skySpec: SkyLightingSpec,
        explicitHandProp: String?,
        camCue: CameraCue,
        isShortVerticalMode: Boolean,
        isPortrait: Boolean,
        isSceneEditMode: Boolean
    ): ResolvedSceneState {
        val placements = customCast.map { member ->
            val clampedX = member.x.coerceIn(STAGE_MIN_WORLD_X, STAGE_MAX_WORLD_X)
            SceneCharacterPlacement(
                characterId = member.name,
                xNorm = (0.5f + clampedX / 11.4f).coerceIn(0.08f, 0.92f),
                facingRight = member.facing != FacingMode.LEFT,
                propId = null
            )
        }
        val normalizedScene = scene.copy(
            lighting = resolvedLighting,
            charactersPresent = placements
        )
        val isSoloMode = customCast.size == 1
        val speakerMember = customCast.firstOrNull { it.name.equals(activeLine.speakerId, ignoreCase = true) }
            ?: customCast.first()
        val listenerMember = customCast.firstOrNull { it !== speakerMember }

        val foregroundIds = customCast.map { it.name.lowercase() }.toSet()
        val bgCharacterIds = (scene.backgroundCharacters + activeLine.backgroundCharacters)
            .map { it.trim() }
            .filter { it.isNotBlank() && it.lowercase() !in foregroundIds }
            .distinct()
            .take(4)

        val choreographyPlan = StoryChoreographyDirector.evaluateFrame(
            scene = normalizedScene,
            activeLine = activeLine,
            speakerCharId = speakerMember.name,
            listenerCharId = listenerMember?.name,
            timeSec = timeSec,
            bgCharacterIds = bgCharacterIds
        )
        val baseShotPlan = AutoCameraDirector.evaluateShotPlan(
            scene = normalizedScene,
            activeLine = activeLine,
            timeSec = timeSec,
            customRigs = customRigs
        )

        val activeActors = customCast.mapIndexed { idx, member ->
            val (cx, cz) = clampWorldXZ(member.x, member.z)
            val rig = CharacterCatalog.findById(member.name, customRigs)
            val isSpeaker = member === speakerMember
            val acting = choreographyPlan.characterStates[member.name]

            val facingRight = when (member.facing) {
                FacingMode.LEFT -> false
                FacingMode.RIGHT -> true
                FacingMode.CAMERA -> true
                FacingMode.PARTNER, FacingMode.PROP -> cx <= 0f
            }
            val yawRad = when (member.facing) {
                FacingMode.CAMERA -> 0f
                FacingMode.RIGHT -> +PARTNER_FACING_YAW_RAD
                FacingMode.LEFT -> -PARTNER_FACING_YAW_RAD
                FacingMode.PARTNER, FacingMode.PROP -> if (facingRight) +PARTNER_FACING_YAW_RAD else -PARTNER_FACING_YAW_RAD
            }
            val eyeGazeLocalX = if (member.facing == FacingMode.CAMERA) 0f else 3.8f
            val xNorm = (0.5f + cx / 11.4f).coerceIn(0.08f, 0.92f)
            val footYDepthOffset = ((cz - 2.2f) * -28f).coerceIn(-110f, 90f)

            val resolvedAction = if (member.isSitting) {
                CharacterAction.SIT
            } else if (isSpeaker) {
                activeLine.action
            } else {
                acting?.effectiveAction ?: CharacterAction.IDLE
            }
            val resolvedHandProp = when {
                member.handGesture == ManualHandGesture.HOLD_PROP && explicitHandProp == null -> "chai_cup"
                isSpeaker -> explicitHandProp
                else -> null
            }
            ResolvedActorState(
                slot = if (isSoloMode) ActorSlot.SOLO_CENTER else ActorSlot.CUSTOM,
                characterId = member.name,
                rig = rig,
                worldX = cx,
                worldZ = cz,
                xNorm = xNorm,
                footYOffsetPx = (acting?.animatedFootYOffsetPx ?: 0f) + footYDepthOffset * 0.0f,
                facingRight = facingRight,
                yawRad = yawRad,
                eyeGazeLocalX = eyeGazeLocalX,
                facingMode = member.facing,
                isSpeaker = isSpeaker,
                isReactionTarget = !isSpeaker && baseShotPlan.isMidLineReactionCut &&
                    baseShotPlan.reactionTargetId.equals(member.name, ignoreCase = true),
                emotion = if (isSpeaker) activeLine.emotion else (acting?.effectiveEmotion ?: Emotion.DEADPAN),
                action = resolvedAction,
                interaction = acting?.interaction ?: StoryInteraction.NONE,
                interactionProgress = acting?.interactionProgress ?: 0f,
                listenerReaction = if (!isSpeaker) acting?.listenerReaction else null,
                tiltOverrideDeg = acting?.tiltOverrideDeg ?: 0f,
                entranceAlpha = 1f,
                isDeadpanCameraStare = camCue == CameraCue.DEADPAN_ZOOM_IN && isSpeaker && member.facing == FacingMode.CAMERA,
                handPropId = resolvedHandProp,
                scaleMultiplier = member.scale.coerceIn(0.6f, 1.4f),
                isSitting = member.isSitting || resolvedAction == CharacterAction.SIT,
                attire = member.attire,
                manualHandGesture = member.handGesture,
                worldY = member.yOffset.coerceIn(-0.3f, 4.5f)
            )
        }

        val groupFraming = computeGroupFraming(activeActors)
        val speakerActor = activeActors.firstOrNull { it.isSpeaker } ?: activeActors.first()
        val listenerActor = activeActors.firstOrNull { !it.isSpeaker }

        val minSeparation = if (activeActors.size >= 2) {
            val sortedX = activeActors.map { it.worldX }.sorted()
            sortedX.zipWithNext { a, b -> abs(b - a) }.minOrNull() ?: 0f
        } else 0f

        val autoZoom2D = when {
            activeActors.size <= 1 -> if (isShortVerticalMode && isPortrait) 1.22f else 1.10f
            activeActors.size == 2 -> (1.0f - (groupFraming.spread - 3.8f).coerceAtLeast(0f) * 0.04f).coerceIn(0.84f, 1.04f)
            else -> (1.0f - (groupFraming.spread - 3.2f).coerceAtLeast(0f) * 0.045f).coerceIn(0.72f, 0.96f)
        }
        val (easedSpeakerWorldX, easedSpeakerXNorm) = computeEasedSpeakerPosition(
            scene = normalizedScene,
            activeLine = activeLine,
            activeActors = activeActors,
            speakerActor = speakerActor,
            timeSec = timeSec
        )
        val groupCenterNorm = (0.5f + groupFraming.centerX / 11.4f).coerceIn(0.22f, 0.78f)
        val isVerticalFraming = (isShortVerticalMode || isPortrait) && !isSceneEditMode
        val trackedShotPlan = baseShotPlan.copy(
            targetXNorm = if (isVerticalFraming) easedSpeakerXNorm.coerceIn(0.18f, 0.82f) else groupCenterNorm,
            targetYNorm = 0.50f,
            targetZoom = if (isSceneEditMode) autoZoom2D.coerceAtMost(1.0f) else autoZoom2D,
            easeDurationSec = if (isVerticalFraming) SPEAKER_PAN_EASE_SEC else baseShotPlan.easeDurationSec
        )

        val effectiveBlocking = if (isSoloMode) BlockingMode.SOLO_OUTRO else choreographyPlan.blockingMode
        val cameraAngle = CinemaDroneDirector.resolveActiveAngle(
            scene = normalizedScene,
            activeLine = activeLine,
            timeSec = timeSec,
            speakerXNorm = speakerActor.xNorm,
            blockingMode = effectiveBlocking,
            interaction = choreographyPlan.interaction,
            isMidLineReactionCut = trackedShotPlan.isMidLineReactionCut,
            reactionTargetXNorm = listenerActor?.xNorm,
            isSoloMode = isSoloMode,
            activeActorCount = activeActors.size,
            isSceneEditMode = isSceneEditMode
        )

        return ResolvedSceneState(
            timeSec = timeSec,
            lighting = resolvedLighting,
            skySpec = skySpec,
            isSoloMode = isSoloMode,
            hasCustomCast = true,
            leftActor = activeActors.firstOrNull(),
            rightActor = activeActors.getOrNull(1),
            activeActors = activeActors,
            speakerActor = speakerActor,
            listenerActor = listenerActor,
            actorWorldSeparation = minSeparation,
            groupFraming = groupFraming,
            blockingMode = effectiveBlocking,
            interaction = choreographyPlan.interaction,
            choreographyPlan = choreographyPlan,
            shotPlan = trackedShotPlan,
            cameraAngle = cameraAngle,
            ambientVillagers = resolveAmbientBackgroundVillagers(scene.backgroundId, timeSec),
            bgCharacterIds = bgCharacterIds,
            easedSpeakerWorldX = easedSpeakerWorldX,
            easedSpeakerXNorm = easedSpeakerXNorm
        )
    }

    /**
     * Generates 4 lightweight deterministic background villagers in outdoor Phulera village zones
     * (analogous to z = -5..-10 behind stage in right-handed camera view -> world z = 6.4..16.2 in engine +Z depth):
     *  1. Road walker strolling gently along the village road
     *  2. Two villagers sitting & chatting on the East Jalebi/Chai Stall benches
     *  3. Distant villager standing near the West Phulera Water Tanki
     */
    fun resolveAmbientBackgroundVillagers(
        backgroundId: String,
        timeSec: Float
    ): List<AmbientVillagerState> {
        if (CinemaDroneDirector.isIndoorZone(backgroundId)) return emptyList()

        // Smooth ping-pong stroll along the Phulera village road behind the courtyard
        val walkCycle = sin(timeSec * 0.24f)
        val roadWalkerX = walkCycle * 8.4f
        val roadFacingRight = cos(timeSec * 0.24f) >= 0f

        return listOf(
            AmbientVillagerState(
                id = "bg_villager_walker",
                worldX = roadWalkerX,
                worldZ = 6.45f,
                facingRight = roadFacingRight,
                activity = VillagerActivity.WALK_ROAD,
                shirtColor = 0xFFE2E8F0.toInt(),
                lowerColor = 0xFF475569.toInt(),
                hasTurbanOrDupatta = true,
                animPhase = timeSec * 5.2f
            ),
            AmbientVillagerState(
                id = "bg_villager_stall_1",
                worldX = 8.45f,
                worldZ = 9.35f,
                facingRight = true,
                activity = VillagerActivity.SIT_STALL_CHAT,
                shirtColor = 0xFFF59E0B.toInt(),
                lowerColor = 0xFF78350F.toInt(),
                hasTurbanOrDupatta = false,
                animPhase = timeSec * 2.4f + 0.8f
            ),
            AmbientVillagerState(
                id = "bg_villager_stall_2",
                worldX = 9.55f,
                worldZ = 9.45f,
                facingRight = false,
                activity = VillagerActivity.SIT_STALL_CHAT,
                shirtColor = 0xFF38BDF8.toInt(),
                lowerColor = 0xFF1E3A8A.toInt(),
                hasTurbanOrDupatta = true,
                animPhase = timeSec * 2.1f + 2.3f
            ),
            AmbientVillagerState(
                id = "bg_villager_tanki_watcher",
                worldX = -11.4f,
                worldZ = 15.6f,
                facingRight = true,
                activity = VillagerActivity.STAND_TANKI,
                shirtColor = 0xFFFB7185.toInt(),
                lowerColor = 0xFF881337.toInt(),
                hasTurbanOrDupatta = true,
                animPhase = timeSec * 1.4f + 1.5f
            )
        )
    }

    private fun resolveExplicitHandProp(rawProp: String?): String? {
        val tok = rawProp?.trim().orEmpty()
        if (tok.isBlank() || tok.equals("none", ignoreCase = true)) return null
        val packAsset = com.example.data.VillagePackRepository.getAsset(tok)
        return if (packAsset != null) {
            if (packAsset.slot.equals("hand", ignoreCase = true)) tok else null
        } else {
            if (!ScriptEntityDetector.isStageAssetId(tok)) tok else null
        }
    }
}
