package com.example.engine

import com.example.model.BlockingMode
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CinemaCameraAngle
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.SceneCameraOverride
import com.example.model.StoryInteraction
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Cinematic Multi-Angle Drone & Film Shoot Camera Controller (`CinemaDroneDirector`).
 *
 * Automatically orchestrates film-style 3D camera angles for Deshi Katha Studio's 3D Hybrid engine:
 *  - `DRONE_ESTABLISHING`: 2.5s sweeping high-altitude aerial flyover over the Phulera Water Tanki,
 *    village houses, and crop fields, smoothly banking and descending into the active scene courtyard
 *    at the start of every new Scene (`scene_id` change).
 *  - `STEADICAM_ORBIT`: Gentle horizontal gimbal arc (5°–10° parallax drift) during conversations,
 *    explanations, and stall hangouts so the 3D village background glides behind the cast.
 *  - `OVER_THE_SHOULDER_LEFT` / `OVER_THE_SHOULDER_RIGHT`: Natural TV-series shot/reverse-shot
 *    framing looking across the listener's shoulder toward the active speaker.
 *  - `LOW_ANGLE_DRAMA`: Low-slung tight push-in on angry confrontations, dramatic thuds, and deadpan punchlines.
 *  - `HIGH_ANGLE_CHAOS`: Tilted elevated crane shot with spring shake on comic falls & crowd chaos.
 *
 * Uses per-instance [CameraRigState] so Live Preview and 24fps CFR 1080p/4K MP4 Export render
 * 100% identically with smooth frame-rate-independent damping.
 */
object CinemaDroneDirector {

    data class Vec3f(val x: Float, val y: Float, val z: Float)

    data class CinemaCameraPose(
        val angle: CinemaCameraAngle,
        val pos: Vec3f,
        val lookAt: Vec3f,
        val fovDeg: Float,
        val rollDeg: Float,
        val droneProgress01: Float
    )

    class CameraRigState {
        var initialized: Boolean = false
        var lastSceneId: String = ""
        var lastTimeSec: Float = -100f
        var curPosX: Float = 0f
        var curPosY: Float = 2.75f
        var curPosZ: Float = -11.5f
        var curLookX: Float = 0f
        var curLookY: Float = 1.95f
        var curLookZ: Float = 3.2f
        var curFovDeg: Float = 47f
        var curRollDeg: Float = 0f
        var lastAngle: CinemaCameraAngle = CinemaCameraAngle.STEADICAM_ORBIT
        var lastWasPunchlineReactionCut: Boolean = false
        var lastCutKey: String = ""

        fun reset() {
            initialized = false
            lastSceneId = ""
            lastTimeSec = -100f
            curPosX = 0f
            curPosY = 2.75f
            curPosZ = -11.5f
            curLookX = 0f
            curLookY = 1.95f
            curLookZ = 3.2f
            curFovDeg = 47f
            curRollDeg = 0f
            lastAngle = CinemaCameraAngle.STEADICAM_ORBIT
            lastWasPunchlineReactionCut = false
            lastCutKey = ""
        }
    }

    private const val DRONE_DURATION_SEC = 2.5f

    private val INDOOR_ZONES = setOf("panchayat_office_interior", "atm_cabin", "school_classroom", "primary_health_center")

    fun isIndoorZone(backgroundId: String): Boolean =
        backgroundId.trim().lowercase() in INDOOR_ZONES

    /**
     * Pure deterministic selection of the active [CinemaCameraAngle] for a given scene, cue, and timestamp.
     * Shared identically by the 3D camera rig, MP4 exporter, and Top Bar `Cam Angle` pill.
     */
    fun resolveActiveAngle(
        scene: ComedyScene?,
        activeLine: DialogueLine?,
        timeSec: Float,
        speakerXNorm: Float = 0.27f,
        blockingMode: BlockingMode? = null,
        interaction: StoryInteraction? = null,
        isMidLineReactionCut: Boolean = false,
        reactionTargetXNorm: Float? = null,
        isSoloMode: Boolean = false,
        activeActorCount: Int = if (isSoloMode) 1 else 2,
        isSceneEditMode: Boolean = false
    ): CinemaCameraAngle {
        if (scene == null) return CinemaCameraAngle.STEADICAM_ORBIT
        // In Interactive Scene Edit Mode, hold a clean centered group framing angle so drag-and-drop feels rock-steady
        if (isSceneEditMode) return CinemaCameraAngle.STEADICAM_ORBIT

        val cue = activeLine?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
        val emotion = activeLine?.emotion ?: Emotion.DEADPAN
        val action = activeLine?.action ?: CharacterAction.IDLE
        val sfx = activeLine?.sfxId.orEmpty().trim().lowercase()
        val effBlocking = blockingMode ?: activeLine?.blocking
        val effInteraction = interaction ?: activeLine?.interaction ?: StoryInteraction.NONE

        val sceneStart = scene.startSec.coerceAtLeast(0f)
        val sceneElapsed = (timeSec - sceneStart).coerceAtLeast(0f)
        val isOutdoor = !isIndoorZone(scene.backgroundId)

        // 0. Explicit Master Pro JSON Director Camera Cues (`explicitCameraCue == true`):
        //    Honor the JSON's exact `cam` framing directly so authored movie cues never get overridden!
        if (activeLine?.explicitCameraCue == true) {
            when (cue) {
                CameraCue.DRONE_ESTABLISHING -> return CinemaCameraAngle.DRONE_ESTABLISHING
                CameraCue.OTS_LEFT -> return CinemaCameraAngle.OVER_THE_SHOULDER_LEFT
                CameraCue.OTS_RIGHT -> return CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT
                CameraCue.FACE_ZOOM -> return CinemaCameraAngle.FACE_ZOOM
                CameraCue.DEADPAN_STARE -> return CinemaCameraAngle.DEADPAN_STARE
                CameraCue.LOW_ANGLE_DRAMA -> return CinemaCameraAngle.LOW_ANGLE_DRAMA
                CameraCue.STEADICAM_ORBIT -> return CinemaCameraAngle.STEADICAM_ORBIT
                CameraCue.COMIC_SHAKE, CameraCue.SHAKE -> return CinemaCameraAngle.HIGH_ANGLE_CHAOS
                CameraCue.DEADPAN_ZOOM_IN, CameraCue.AWKWARD_FREEZE_BW -> return CinemaCameraAngle.LOW_ANGLE_DRAMA
                CameraCue.WIDE_TWO_SHOT, CameraCue.WIDE, CameraCue.PAN -> return CinemaCameraAngle.STEADICAM_ORBIT
                CameraCue.ZOOM_LEFT_SPEAKER -> return if (isSoloMode) CinemaCameraAngle.FACE_ZOOM else CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT
                CameraCue.ZOOM_RIGHT_SPEAKER -> return if (isSoloMode) CinemaCameraAngle.FACE_ZOOM else CinemaCameraAngle.OVER_THE_SHOULDER_LEFT
                CameraCue.ZOOM_SPEAKER -> {
                    return if (isSoloMode || activeActorCount >= 3) {
                        CinemaCameraAngle.FACE_ZOOM
                    } else if (speakerXNorm >= 0.5f) {
                        CinemaCameraAngle.OVER_THE_SHOULDER_LEFT
                    } else {
                        CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT
                    }
                }
                CameraCue.REACTION_CUT_TO, CameraCue.WHIP_PAN_REACTION -> {
                    val focusX = reactionTargetXNorm ?: speakerXNorm
                    return if (isSoloMode || activeActorCount >= 3) {
                        CinemaCameraAngle.FACE_ZOOM
                    } else if (focusX >= 0.5f) {
                        CinemaCameraAngle.OVER_THE_SHOULDER_LEFT
                    } else {
                        CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT
                    }
                }
                else -> Unit
            }
        }

        // 1. High-angle crane chaos takes immediate priority on physical slapstick / comic shake
        if (cue == CameraCue.COMIC_SHAKE ||
            cue == CameraCue.SHAKE ||
            effInteraction == StoryInteraction.SLIP_AND_FALL ||
            (effInteraction == StoryInteraction.SIT_AND_COLLAPSE && sceneElapsed > 0.35f) ||
            effBlocking == BlockingMode.CROWD_CHAOS
        ) {
            return CinemaCameraAngle.HIGH_ANGLE_CHAOS
        }

        // 2. First 2.5s of every new outdoor Scene -> sweeping high aerial Drone Establishing Flyover!
        val isOpeningDroneWindow = isOutdoor &&
            sceneElapsed in 0f..DRONE_DURATION_SEC &&
            cue != CameraCue.DEADPAN_ZOOM_IN &&
            cue != CameraCue.AWKWARD_FREEZE_BW &&
            cue != CameraCue.FACE_ZOOM &&
            cue != CameraCue.DEADPAN_STARE &&
            activeLine?.customCast.isNullOrEmpty()
        if (isOpeningDroneWindow) {
            return CinemaCameraAngle.DRONE_ESTABLISHING
        }

        // 3. Tight face zoom / deadpan stare if set directly
        if (cue == CameraCue.FACE_ZOOM) return CinemaCameraAngle.FACE_ZOOM
        if (cue == CameraCue.DEADPAN_STARE) return CinemaCameraAngle.DEADPAN_STARE

        // 4. Low-Angle Drama on punchlines, deadpan stares, angry confrontations, or dramatic thud SFX
        if (cue == CameraCue.DEADPAN_ZOOM_IN ||
            cue == CameraCue.AWKWARD_FREEZE_BW ||
            cue == CameraCue.LOW_ANGLE_DRAMA ||
            emotion == Emotion.ANGRY ||
            sfx == "dramatic_thud" ||
            sfx == "slap_comic" ||
            effBlocking == BlockingMode.CONFRONTATION
        ) {
            return CinemaCameraAngle.LOW_ANGLE_DRAMA
        }

        // 5. For 3+ characters on stage (custom group cast), prefer Smart Auto-Framing wide group shot so nobody clips!
        if (activeActorCount >= 3 && cue != CameraCue.DEADPAN_ZOOM_IN) {
            return CinemaCameraAngle.STEADICAM_ORBIT
        }

        // 6. Over-The-Shoulder shot/reverse-shot (35°-42° diagonal) ONLY when 2 characters are on stage!
        if (!isSoloMode && activeActorCount == 2 && (
                cue == CameraCue.OTS_LEFT ||
                cue == CameraCue.OTS_RIGHT ||
                cue == CameraCue.ZOOM_SPEAKER ||
                cue == CameraCue.ZOOM_LEFT_SPEAKER ||
                cue == CameraCue.ZOOM_RIGHT_SPEAKER ||
                cue == CameraCue.REACTION_CUT_TO ||
                cue == CameraCue.WHIP_PAN_REACTION ||
                isMidLineReactionCut
            )
        ) {
            if (cue == CameraCue.OTS_LEFT) return CinemaCameraAngle.OVER_THE_SHOULDER_LEFT
            if (cue == CameraCue.OTS_RIGHT) return CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT
            val focusX = when {
                cue == CameraCue.ZOOM_LEFT_SPEAKER -> 0.28f
                cue == CameraCue.ZOOM_RIGHT_SPEAKER -> 0.72f
                isMidLineReactionCut && reactionTargetXNorm != null -> reactionTargetXNorm
                else -> speakerXNorm
            }
            // Alternate automatically: looking past LEFT listener at RIGHT speaker -> OVER_THE_SHOULDER_LEFT
            return if (focusX >= 0.5f) {
                CinemaCameraAngle.OVER_THE_SHOULDER_LEFT
            } else {
                CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT
            }
        }

        // 7. Steadicam Orbit / Wide 2-Shot / Solo Center Framing
        if (action == CharacterAction.EXPLAIN ||
            effBlocking == BlockingMode.CONVERSATION ||
            effBlocking == BlockingMode.STALL_HANGOUT ||
            effBlocking == BlockingMode.GOSSIP_CLOSE ||
            effBlocking == BlockingMode.SEATED_OFFICE ||
            effBlocking == BlockingMode.SOLO_OUTRO ||
            cue == CameraCue.WIDE_TWO_SHOT ||
            cue == CameraCue.WIDE ||
            cue == CameraCue.PAN ||
            cue == CameraCue.STEADICAM_ORBIT
        ) {
            return CinemaCameraAngle.STEADICAM_ORBIT
        }

        return CinemaCameraAngle.STEADICAM_ORBIT
    }

    /**
     * Evaluates the damped 3D camera pose (position, lookAt target, FOV, roll) for the current frame.
     * Integrates genuine multi-angle cinema shots AND Smart Auto-Framing (`computeGroupFraming`)
     * for 1, 2, 3, 4, 5+ characters!
     */
    fun evaluateCameraPose(
        rigState: CameraRigState,
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        shotPlan: AutoCameraDirector.ShotPlan,
        camTransform: CameraFxEngine.ComputedCameraTransform,
        width: Float,
        height: Float,
        propChoreography: StoryChoreographyDirector.ActivePropChoreography? = null,
        blockingMode: BlockingMode? = null,
        interaction: StoryInteraction? = null,
        isSoloMode: Boolean = false,
        speakerWorldXOverride: Float? = null,
        reactionWorldXOverride: Float? = null,
        groupFraming: CentralDirectorEngine.GroupFramingSolution? = null,
        isSceneEditMode: Boolean = false,
        isShortVerticalMode: Boolean = false,
        cameraOverride: SceneCameraOverride? = null
    ): CinemaCameraPose {
        val speakerXNorm = propChoreography?.speakerXNorm ?: shotPlan.targetXNorm
        val reactionXNorm = if (shotPlan.isMidLineReactionCut) shotPlan.targetXNorm else null
        val actorCount = groupFraming?.actorCount ?: if (isSoloMode) 1 else 2
        val effectiveSolo = isSoloMode || actorCount <= 1

        val angle = resolveActiveAngle(
            scene = scene,
            activeLine = activeLine,
            timeSec = timeSec,
            speakerXNorm = speakerXNorm,
            blockingMode = blockingMode,
            interaction = interaction,
            isMidLineReactionCut = shotPlan.isMidLineReactionCut,
            reactionTargetXNorm = reactionXNorm,
            isSoloMode = effectiveSolo,
            activeActorCount = actorCount,
            isSceneEditMode = isSceneEditMode
        )

        val sceneElapsed = (timeSec - scene.startSec.coerceAtLeast(0f)).coerceAtLeast(0f)
        val droneProgress = (sceneElapsed / DRONE_DURATION_SEC).coerceIn(0f, 1f)

        val stagePivotZ = groupFraming?.centerZ ?: 2.2f
        val groupCenterX = groupFraming?.centerX ?: 0f
        val stageElevationY = (groupFraming?.centerY ?: 0f).coerceIn(0f, 8.5f)
        val autoDistZ = groupFraming?.recommendedDistanceZ ?: if (effectiveSolo) 5.5f else 7.8f
        val autoCamY = groupFraming?.recommendedCamY ?: if (effectiveSolo) 2.15f else 2.40f

        val rawFocusNormX = (camTransform.focusX / width.coerceAtLeast(1f)).coerceIn(0.18f, 0.82f)
        val blendedFocusNormX = if (propChoreography?.focusPropXNorm != null && camTransform.zoom > 1.10f) {
            (rawFocusNormX * 0.75f + propChoreography.focusPropXNorm * 0.25f).coerceIn(0.20f, 0.80f)
        } else {
            rawFocusNormX
        }
        val targetWorldX = if (effectiveSolo) {
            groupCenterX
        } else {
            groupCenterX + (blendedFocusNormX - 0.5f) * CentralDirectorEngine.STAGE_WORLD_SPAN_X
        }
        val isVerticalShorts = (isShortVerticalMode || height > width) && !isSceneEditMode
        val speakerWorldX = speakerWorldXOverride
            ?: if (effectiveSolo) groupCenterX else groupCenterX + (speakerXNorm - 0.5f) * CentralDirectorEngine.STAGE_WORLD_SPAN_X
        val zoomRatio = ((camTransform.zoom - 1.0f) / 0.56f).coerceIn(0f, 1f)

        val shakeWorldX = if (isSceneEditMode) 0f else -(camTransform.tx / width.coerceAtLeast(1f)) * 4.4f
        val shakeWorldY = if (isSceneEditMode) 0f else (camTransform.ty / height.coerceAtLeast(1f)) * 2.8f

        val targetPos: Vec3f
        val targetLook: Vec3f
        val targetFov: Float
        val targetRoll: Float

        val effectiveCamOverride = cameraOverride ?: activeLine?.cameraOverride ?: scene.cameraOverride
        val resolvedCamOverride = effectiveCamOverride?.resolveAtSceneElapsed(sceneElapsed)
        val activeCutKey = if (effectiveCamOverride != null && effectiveCamOverride.angleCuts.isNotEmpty()) {
            effectiveCamOverride.angleCuts
                .filter { sceneElapsed >= it.timestampSec }
                .maxByOrNull { it.timestampSec }
                ?.id
                ?: "base"
        } else {
            ""
        }

        val isPunchlineCut = shotPlan.isPunchlineReactionCut && !effectiveSolo && !isSceneEditMode && resolvedCamOverride == null
        val reactionWorldX = reactionWorldXOverride
            ?: (groupCenterX + (shotPlan.targetXNorm - 0.5f) * CentralDirectorEngine.STAGE_WORLD_SPAN_X)

        if (isSceneEditMode) {
            // Interactive Scene Editor Smart Auto-Framing: clean, level, smoothly centered on ALL characters
            val editDistZ = maxOf(autoDistZ, 6.2f)
            val ovYaw = resolvedCamOverride?.orbitYawDeg?.coerceIn(-48f, 48f) ?: 0f
            val ovPitch = resolvedCamOverride?.orbitPitchDeg?.coerceIn(2f, 24f) ?: 8f
            val yawRad = Math.toRadians(ovYaw.toDouble()).toFloat()
            val pitchRad = Math.toRadians(ovPitch.toDouble()).toFloat()
            val horiz = cos(pitchRad) * editDistZ
            targetPos = Vec3f(
                groupCenterX + sin(yawRad) * horiz,
                (autoCamY + stageElevationY + 0.15f + (ovPitch - 8f) * 0.08f).coerceIn(1.5f, 14.8f),
                stagePivotZ - cos(yawRad) * horiz
            )
            targetLook = Vec3f(groupCenterX, 1.98f + stageElevationY, stagePivotZ)
            targetFov = 48.0f
            targetRoll = 0f
        } else if (isPunchlineCut) {
            // Pro Comedy 0.9s Reaction Cut: crisp tight close-up directly onto the silent listener's face!
            val reactionDistZ = if (isVerticalShorts) 5.45f else 3.65f
            targetPos = Vec3f(reactionWorldX, 2.04f + stageElevationY, stagePivotZ - reactionDistZ)
            targetLook = Vec3f(reactionWorldX, 2.02f + stageElevationY, stagePivotZ)
            targetFov = if (isVerticalShorts) 44.0f else 37.5f
            targetRoll = 0f
        } else if (resolvedCamOverride != null && !isVerticalShorts) {
            // User-locked 3D World Director Camera Angle (or active Multi-Angle Cut!) — honored identically in Player & MP4 Export!
            if (resolvedCamOverride.hasExplicitPose) {
                val subtleDriftX = sin(timeSec * 0.35f) * 0.08f
                targetPos = Vec3f(
                    resolvedCamOverride.posX!! + subtleDriftX + shakeWorldX * 0.55f,
                    resolvedCamOverride.posY!! + shakeWorldY * 0.55f,
                    resolvedCamOverride.posZ!!
                )
                targetLook = Vec3f(
                    resolvedCamOverride.targetX!!,
                    resolvedCamOverride.targetY!!,
                    resolvedCamOverride.targetZ!!
                )
                targetFov = resolvedCamOverride.fovDeg.coerceIn(30f, 64f)
                targetRoll = camTransform.tiltDeg * 0.45f
            } else {
                val yawRad = Math.toRadians(resolvedCamOverride.orbitYawDeg.coerceIn(-145f, 145f).toDouble()).toFloat()
                val pitchRad = Math.toRadians(resolvedCamOverride.orbitPitchDeg.coerceIn(-8f, 48f).toDouble()).toFloat()
                val dist = maxOf(resolvedCamOverride.distanceZ.coerceIn(3.2f, 26.0f), if (actorCount >= 3) autoDistZ else 3.2f)
                val driftRad = sin(timeSec * 0.38f) * Math.toRadians(2.0).toFloat()
                val effYaw = yawRad + driftRad
                val horiz = cos(pitchRad) * dist
                targetPos = Vec3f(
                    groupCenterX + sin(effYaw) * horiz + shakeWorldX,
                    (2.05f + stageElevationY + sin(pitchRad) * dist).coerceIn(0.85f, 24.0f) + shakeWorldY,
                    stagePivotZ - cos(effYaw) * horiz
                )
                targetLook = Vec3f(groupCenterX, 2.02f + stageElevationY, stagePivotZ + 0.8f)
                targetFov = resolvedCamOverride.fovDeg.coerceIn(30f, 64f)
                targetRoll = camTransform.tiltDeg * 0.50f
            }
        } else if (isVerticalShorts) {
            // 9:16 Shorts 3D Hybrid Camera: uses the exact same resolveSceneState(t, cue) pipeline
            // as the main 16:9 video, changing ONLY camera aspect (9:16), fov = 50.0f,
            // camera.position.z distance = 7.0f (stagePivotZ - 7.0f), and smoothly centering
            // lookAt.x & pos.x on active_speaker (via 0.25s eased speakerWorldX).
            val shortDistZ = 7.0f
            val breatheY = 2.18f + stageElevationY + sin(timeSec * 0.85f) * 0.04f
            targetPos = Vec3f(speakerWorldX + shakeWorldX * 0.35f, breatheY + shakeWorldY * 0.35f, stagePivotZ - shortDistZ)
            targetLook = Vec3f(speakerWorldX, 2.02f + stageElevationY, stagePivotZ)
            targetFov = 50.0f
            targetRoll = camTransform.tiltDeg * 0.35f
        } else {
            when (angle) {
                CinemaCameraAngle.DRONE_ESTABLISHING -> {
                    // Genuine high sweeping aerial shot: [-5, 7.5, dist 13] -> [center/speaker, 3.2, dist 8.5+]
                    val e = easeInOutCubic(droneProgress)
                    val arc = sin(droneProgress * Math.PI.toFloat())
                    val startSide = if (scene.backgroundId.equals("chai_tapri", ignoreCase = true)) 1f else -1f

                    val startDistZ = maxOf(13.0f, autoDistZ + 4.5f)
                    val endDistZ = maxOf(8.5f, autoDistZ)
                    val endCenterX = groupCenterX

                    val startPos = Vec3f(startSide * 5.0f + groupCenterX, 7.5f + stageElevationY, stagePivotZ - startDistZ)
                    val endPos = Vec3f(endCenterX, maxOf(3.2f, autoCamY) + stageElevationY, stagePivotZ - endDistZ)

                    val px = lerp(startPos.x, endPos.x, e) + startSide * arc * 1.15f
                    val py = lerp(startPos.y, endPos.y, e) + arc * 0.65f
                    val pz = lerp(startPos.z, endPos.z, e) - arc * 0.55f

                    val startLook = Vec3f(endCenterX - startSide * 1.2f, 2.25f + stageElevationY, stagePivotZ + 5.8f)
                    val endLook = Vec3f(endCenterX, 2.08f + stageElevationY, stagePivotZ)

                    targetPos = Vec3f(px + shakeWorldX * 0.35f, py + shakeWorldY * 0.35f, pz)
                    targetLook = Vec3f(
                        lerp(startLook.x, endLook.x, e),
                        lerp(startLook.y, endLook.y, e),
                        lerp(startLook.z, endLook.z, e)
                    )
                    targetFov = lerp(54.0f, 47.0f, e)
                    targetRoll = -startSide * arc * 2.8f + camTransform.tiltDeg * 0.25f
                }

                CinemaCameraAngle.STEADICAM_ORBIT -> {
                    // Smart Auto-Framing Wide / Group / Solo Shot centered on ALL active characters
                    val isExplicitWide = activeLine?.cameraCue == CameraCue.WIDE_TWO_SHOT ||
                        activeLine?.cameraCue == CameraCue.WIDE
                    val baseDistZ = when {
                        actorCount >= 3 -> autoDistZ // max(8.5, 5.2 + spread * 1.15)
                        effectiveSolo -> autoDistZ   // tight 5.5 for solo
                        isExplicitWide -> maxOf(9.2f, autoDistZ) // centered wide_2shot showing full 1.45x Panchayat Bhawan
                        else -> maxOf(autoDistZ, 7.8f)
                    }
                    val orbitAmpDeg = if (actorCount >= 3 || effectiveSolo) 3.8 else 5.8
                    val orbitRad = sin(timeSec * 0.42f) * Math.toRadians(orbitAmpDeg).toFloat()
                    val dist = (baseDistZ - zoomRatio * (if (actorCount >= 3) 0.45f else 0.95f)).coerceAtLeast(5.2f)
                    val orbitX = groupCenterX + sin(orbitRad) * (dist * 0.42f)
                    val orbitZ = stagePivotZ - cos(orbitRad) * dist
                    val breatheY = autoCamY + stageElevationY + sin(timeSec * 0.85f) * 0.06f

                    targetPos = Vec3f(orbitX + shakeWorldX, breatheY + shakeWorldY, orbitZ)
                    targetLook = Vec3f(groupCenterX, 2.06f + stageElevationY, stagePivotZ)
                    targetFov = if (actorCount >= 3) 49.5f else 47.0f
                    targetRoll = sin(timeSec * 0.42f) * 0.45f + camTransform.tiltDeg * 0.60f
                }

                CinemaCameraAngle.OVER_THE_SHOULDER_LEFT -> {
                    // Balanced diagonal OTS swing keeping both characters at uniform scale (never 2x giant foreground!)
                    val drift = sin(timeSec * 0.65f) * 0.14f
                    val relSpeakerX = (speakerWorldX - groupCenterX).coerceIn(0.45f, 2.4f)
                    targetPos = Vec3f(groupCenterX - 2.15f + drift + shakeWorldX, 2.12f + stageElevationY + shakeWorldY, stagePivotZ - 6.2f)
                    targetLook = Vec3f(groupCenterX + relSpeakerX * 0.65f, 2.02f + stageElevationY, stagePivotZ)
                    targetFov = 45.0f
                    targetRoll = -0.35f + camTransform.tiltDeg * 0.60f
                }

                CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT -> {
                    // Balanced diagonal OTS swing keeping both characters at uniform scale (never 2x giant foreground!)
                    val drift = sin(timeSec * 0.65f) * 0.14f
                    val relSpeakerX = (speakerWorldX - groupCenterX).coerceIn(-2.4f, -0.45f)
                    targetPos = Vec3f(groupCenterX + 2.15f + drift + shakeWorldX, 2.12f + stageElevationY + shakeWorldY, stagePivotZ - 6.2f)
                    targetLook = Vec3f(groupCenterX + relSpeakerX * 0.65f, 2.02f + stageElevationY, stagePivotZ)
                    targetFov = 45.0f
                    targetRoll = 0.35f + camTransform.tiltDeg * 0.60f
                }

                CinemaCameraAngle.FACE_ZOOM -> {
                    // Tight expressive face close-up locked onto the active speaker
                    val breatheY = 2.02f + stageElevationY + sin(timeSec * 0.85f) * 0.03f
                    targetPos = Vec3f(speakerWorldX + shakeWorldX * 0.35f, breatheY + shakeWorldY * 0.35f, stagePivotZ - 3.55f)
                    targetLook = Vec3f(speakerWorldX, 2.06f + stageElevationY, stagePivotZ)
                    targetFov = 37.5f
                    targetRoll = camTransform.tiltDeg * 0.35f
                }

                CinemaCameraAngle.DEADPAN_STARE -> {
                    // Iconic straight-on office/interview deadpan stare directly into lens
                    targetPos = Vec3f(speakerWorldX + shakeWorldX * 0.25f, 2.04f + stageElevationY + shakeWorldY * 0.25f, stagePivotZ - 4.05f)
                    targetLook = Vec3f(speakerWorldX, 2.04f + stageElevationY, stagePivotZ)
                    targetFov = 39.0f
                    targetRoll = 0f
                }

                CinemaCameraAngle.LOW_ANGLE_DRAMA -> {
                    // Dramatic low-angle camera tilted upward at active speaker
                    val isDeadpan = activeLine?.cameraCue == CameraCue.DEADPAN_ZOOM_IN
                    val camDistZ = if (isDeadpan) 4.4f else 4.8f
                    val camOffset = if (effectiveSolo) 0f else if (speakerWorldX - groupCenterX >= 0f) -0.30f else 0.30f
                    val camX = groupCenterX + (speakerWorldX - groupCenterX) * 0.88f + camOffset
                    targetPos = Vec3f(camX + shakeWorldX, 0.85f + stageElevationY + shakeWorldY * 0.4f, stagePivotZ - camDistZ)
                    targetLook = Vec3f(speakerWorldX, 2.38f + stageElevationY, stagePivotZ)
                    targetFov = if (isDeadpan) 39.5f else 41.5f
                    targetRoll = (if (isDeadpan) 0f else -0.95f) + camTransform.tiltDeg * 0.80f
                }

                CinemaCameraAngle.HIGH_ANGLE_CHAOS -> {
                    // Elevated crane angle with spring shake & energetic Dutch tilt for falls / chaos
                    val springShakeX = sin(timeSec * 36f) * 0.24f
                    val springShakeY = cos(timeSec * 42f) * 0.16f
                    val craneX = groupCenterX + (targetWorldX - groupCenterX) * 0.35f + sin(timeSec * 0.8f) * 0.7f
                    val craneDistZ = maxOf(8.2f, autoDistZ + 0.8f)
                    targetPos = Vec3f(craneX + shakeWorldX + springShakeX, 5.85f + stageElevationY + shakeWorldY + springShakeY, stagePivotZ - craneDistZ)
                    targetLook = Vec3f(groupCenterX + (targetWorldX - groupCenterX) * 0.4f, 1.55f + stageElevationY, stagePivotZ)
                    targetFov = 49.5f
                    targetRoll = 3.6f + sin(timeSec * 24f) * 0.9f + camTransform.tiltDeg * 0.6f
                }
            }
        }

        // Smooth frame-rate-independent damping:
        // - In Scene Edit Mode, ALWAYS smoothly glide the camera whenever the user adds or drags characters!
        // - In 9:16 vertical Shorts, speakerWorldX already carries the deterministic 0.25s smoothstep slide;
        //   lock directly onto targetPos/targetLook/targetFov so there is zero camera lag or ghosting.
        // - During Drone Flyover or scene change, snap immediately so Story Mode stays crisp!
        val sceneChanged = rigState.lastSceneId != scene.sceneId
        val jumped = !rigState.initialized ||
            sceneChanged ||
            (!isSceneEditMode && (abs(timeSec - rigState.lastTimeSec) > 0.65f || timeSec < rigState.lastTimeSec - 0.05f))

        val punchlineCutToggle = isPunchlineCut != rigState.lastWasPunchlineReactionCut
        val multiAngleCutSwitched = activeCutKey != rigState.lastCutKey && activeCutKey.isNotEmpty()
        if (jumped || isVerticalShorts || isPunchlineCut || punchlineCutToggle || multiAngleCutSwitched || (!isSceneEditMode && angle == CinemaCameraAngle.DRONE_ESTABLISHING && resolvedCamOverride == null)) {
            rigState.curPosX = targetPos.x
            rigState.curPosY = targetPos.y
            rigState.curPosZ = targetPos.z
            rigState.curLookX = targetLook.x
            rigState.curLookY = targetLook.y
            rigState.curLookZ = targetLook.z
            rigState.curFovDeg = targetFov
            rigState.curRollDeg = targetRoll
            rigState.initialized = true
        } else {
            val dt = if (isSceneEditMode) 0.045f else (timeSec - rigState.lastTimeSec).coerceIn(0.008f, 0.12f)
            val speed = when {
                isSceneEditMode -> 8.5f
                angle == CinemaCameraAngle.HIGH_ANGLE_CHAOS -> 9.5f
                angle == CinemaCameraAngle.OVER_THE_SHOULDER_LEFT ||
                    angle == CinemaCameraAngle.OVER_THE_SHOULDER_RIGHT -> 7.2f
                angle == CinemaCameraAngle.FACE_ZOOM ||
                    angle == CinemaCameraAngle.DEADPAN_STARE -> 7.8f
                angle == CinemaCameraAngle.LOW_ANGLE_DRAMA -> 6.8f
                else -> 5.6f
            }
            val alpha = (1f - exp((-speed * dt).toDouble()).toFloat()).coerceIn(0.10f, 1f)
            rigState.curPosX = lerp(rigState.curPosX, targetPos.x, alpha)
            rigState.curPosY = lerp(rigState.curPosY, targetPos.y, alpha)
            rigState.curPosZ = lerp(rigState.curPosZ, targetPos.z, alpha)
            rigState.curLookX = lerp(rigState.curLookX, targetLook.x, alpha)
            rigState.curLookY = lerp(rigState.curLookY, targetLook.y, alpha)
            rigState.curLookZ = lerp(rigState.curLookZ, targetLook.z, alpha)
            rigState.curFovDeg = lerp(rigState.curFovDeg, targetFov, alpha)
            rigState.curRollDeg = lerp(rigState.curRollDeg, targetRoll, alpha)
        }

        rigState.lastSceneId = scene.sceneId
        rigState.lastTimeSec = timeSec
        rigState.lastAngle = angle
        rigState.lastWasPunchlineReactionCut = isPunchlineCut
        rigState.lastCutKey = activeCutKey

        return CinemaCameraPose(
            angle = angle,
            pos = Vec3f(rigState.curPosX, rigState.curPosY, rigState.curPosZ),
            lookAt = Vec3f(rigState.curLookX, rigState.curLookY, rigState.curLookZ),
            fovDeg = rigState.curFovDeg.coerceIn(30f, 64f),
            rollDeg = rigState.curRollDeg.coerceIn(-7.5f, 7.5f),
            droneProgress01 = if (angle == CinemaCameraAngle.DRONE_ESTABLISHING) droneProgress else 1f
        )
    }

    private fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) {
            4f * x * x * x
        } else {
            val f = -2f * x + 2f
            1f - (f * f * f) / 2f
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
