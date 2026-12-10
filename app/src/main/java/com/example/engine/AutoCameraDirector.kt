package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.model.CameraCue
import com.example.model.CharacterRig
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.SceneCharacterPlacement
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Smart Broadcast Cinematography Engine (`AutoCameraDirector`).
 *
 * Replaces static wide shots with clean, *Panchayat*-style automated cinematography:
 *  - Scene Start (first 4.0s): Clean `Wide 2-Shot` (`1.00x -> 1.04x`) establishing location & both characters.
 *  - Normal Dialogue: Smooth medium close-up (`1.20x -> 1.24x`, centered at `1.22x`) focused squarely on the
 *    real active speaker (Left or Right), never stuck wide for minutes.
 *  - Punchline / Sarcastic Reply Reaction Cut: Cuts briefly (`1.30x` tight close-up for ~1.25s–1.4s) to the
 *    listening character's deadpan reaction right before they deliver a sarcastic/deadpan comeback (or mid-line
 *    on long speeches > 5.0s).
 *  - Strictly caps `awkward_freeze_bw` to the final `1.5s` ONLY when `line.explicitBwFreeze == true`.
 */
object AutoCameraDirector {

    data class ResolvedCastFocus(
        val speakerPlacement: SceneCharacterPlacement?,
        val listenerPlacement: SceneCharacterPlacement?,
        val resolvedSpeakerId: String?
    )

    const val PUNCHLINE_REACTION_CUT_SEC = 0.90f

    val PUNCHLINE_REACTION_SFX: Set<String> = setOf(
        "rimshot_badumtss",
        "record_scratch",
        "dramatic_thud",
        "wah_wah_sad"
    )

    data class ShotPlan(
        val targetXNorm: Float,
        val targetYNorm: Float,
        val targetZoom: Float,
        val targetTiltDeg: Float,
        val easeDurationSec: Float,
        val isMidLineReactionCut: Boolean = false,
        val isPunchlineReactionCut: Boolean = false,
        val reactionTargetId: String? = null,
        val isExplicitBwWindowActive: Boolean = false,
        val bwFreezeElapsedSec: Float = 0f,
        val bwFreezeTimestampSec: Float? = null,
        val isShockedSpeedLinesActive: Boolean = false,
        val shockedSpeedLinesElapsedSec: Float = 0f,
        val shotType: ShotType = ShotType.ACTIVE_SPEAKER
    )

    enum class ShotType {
        ESTABLISHING_WIDE,
        ACTIVE_SPEAKER,
        MID_LINE_REACTION_CUT,
        FAST_BANTER_TWO_SHOT,
        FAST_BANTER_WHIP,
        EXPLICIT_DIRECTOR_CUE,
        EXPLICIT_BW_FREEZE
    }

    private class LivingPaintState {
        val livingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val livingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    }

    private val livingState = ThreadLocal.withInitial { LivingPaintState() }
    private val livingPaint: Paint get() = livingState.get()!!.livingPaint
    private val livingStrokePaint: Paint get() = livingState.get()!!.livingStrokePaint

    /**
     * Single source of truth for speaker & listener matching on screen.
     * Shared by BOTH `StageCompositor` (lip-sync + gestures) and `AutoCameraDirector` (camera focus)
     * so subtitles, lip-sync, and camera zoom ALWAYS lock onto the exact same character!
     */
    fun resolveSpeakerAndListener(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        customRigs: List<CharacterRig> = emptyList()
    ): ResolvedCastFocus {
        if (scene.charactersPresent.isEmpty()) {
            return ResolvedCastFocus(null, null, activeLine?.speakerId)
        }
        val leftPlacement = scene.charactersPresent.minByOrNull { it.xNorm }
        val rightPlacement = scene.charactersPresent.maxByOrNull { it.xNorm }
            ?.takeIf { it.characterId != leftPlacement?.characterId }
            ?: scene.charactersPresent.getOrNull(1)

        if (activeLine == null) {
            return ResolvedCastFocus(leftPlacement, rightPlacement, leftPlacement?.characterId)
        }

        val rawSpeakerId = activeLine.speakerId.trim()

        // 1. Exact ID match against charactersPresent (fast path)
        val matchedSpeaker = scene.charactersPresent.firstOrNull {
            it.characterId.equals(rawSpeakerId, ignoreCase = true)
        } ?: run {
            val canonicalSpeakerId = EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(rawSpeakerId, customRigs)
            scene.charactersPresent.firstOrNull {
                // 2. Canonical alias match (e.g., "Pradhan Ji" -> "pradhan_ji", "Manju Devi" -> "manju_devi")
                it.characterId.equals(canonicalSpeakerId, ignoreCase = true) ||
                    EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(it.characterId, customRigs)
                        .equals(canonicalSpeakerId, ignoreCase = true)
            }
        } ?: leftPlacement

        // Listener is ALWAYS a distinct character from the matched speaker
        val explicitListener = activeLine.reactionTargetId?.trim()?.takeIf { it.isNotBlank() }?.let { targetId ->
            scene.charactersPresent.firstOrNull {
                !it.characterId.equals(matchedSpeaker?.characterId, ignoreCase = true) &&
                    it.characterId.equals(targetId, ignoreCase = true)
            } ?: run {
                val canonicalTarget = EdgeTtsTimelineBridge.resolveCharacterIdFromSpeakerName(targetId, customRigs)
                scene.charactersPresent.firstOrNull {
                    !it.characterId.equals(matchedSpeaker?.characterId, ignoreCase = true) &&
                        it.characterId.equals(canonicalTarget, ignoreCase = true)
                }
            }
        }
        val matchedListener = explicitListener
            ?: scene.charactersPresent.firstOrNull {
                !it.characterId.equals(matchedSpeaker?.characterId, ignoreCase = true)
            }
            ?: rightPlacement
            ?: leftPlacement

        return ResolvedCastFocus(
            speakerPlacement = matchedSpeaker,
            listenerPlacement = matchedListener,
            resolvedSpeakerId = matchedSpeaker?.characterId ?: rawSpeakerId
        )
    }

    /**
     * Evaluates the automated cinematography shot plan for the current frame timestamp (`timeSec`).
     */
    fun evaluateShotPlan(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        customRigs: List<CharacterRig> = emptyList()
    ): ShotPlan {
        if (activeLine == null) {
            return ShotPlan(
                targetXNorm = 0.50f,
                targetYNorm = 0.52f,
                targetZoom = 1.02f,
                targetTiltDeg = 0f,
                easeDurationSec = 0.55f,
                shotType = ShotType.ESTABLISHING_WIDE
            )
        }

        val resolvedCast = resolveSpeakerAndListener(scene, activeLine, customRigs)
        val speakerPlacement = resolvedCast.speakerPlacement
        val listenerPlacement = resolvedCast.listenerPlacement

        val speakerX = (speakerPlacement?.xNorm ?: 0.27f).coerceIn(0.20f, 0.80f)
        val listenerX = (listenerPlacement?.xNorm ?: (if (speakerX < 0.5f) 0.73f else 0.27f)).coerceIn(0.20f, 0.80f)
        val hasDistinctListener = listenerPlacement != null &&
            !listenerPlacement.characterId.equals(speakerPlacement?.characterId, ignoreCase = true)

        val lineStart = activeLine.startSec
        val lineDur = if (activeLine.endSec > activeLine.startSec) {
            (activeLine.endSec - activeLine.startSec).coerceAtLeast(0.4f)
        } else {
            (activeLine.durationMs / 1000f).coerceAtLeast(0.4f)
        }
        val lineEnd = lineStart + lineDur
        val elapsedInLine = (timeSec - lineStart).coerceIn(0f, lineDur)
        val lineProgress = (elapsedInLine / lineDur).coerceIn(0f, 1f)

        val sceneStart = scene.dialogueLines.firstOrNull()?.startSec ?: scene.startSec
        val elapsedInScene = (timeSec - sceneStart).coerceAtLeast(0f)

        val lineIndexInScene = scene.dialogueLines.indexOfFirst { it.id == activeLine.id }.coerceAtLeast(0)
        val nextLine = scene.dialogueLines.getOrNull(lineIndexInScene + 1)

        // Subtle organic breathing motion so frame feels cinematic, never robotic
        val microTilt = sin(timeSec * 0.68f) * 0.22f

        val sfxLower = activeLine.sfxId.orEmpty().trim().lowercase()
        val isShockedSpeedLines = (activeLine.emotion == Emotion.SHOCKED || sfxLower == "record_scratch") &&
            elapsedInLine in 0f..0.8f
        fun ShotPlan.withReactionOverlay(): ShotPlan = if (isShockedSpeedLines) {
            copy(
                isShockedSpeedLinesActive = true,
                shockedSpeedLinesElapsedSec = elapsedInLine
            )
        } else {
            this
        }

        // 1. CRISP 0.8s B&W FREEZE PUNCHLINE:
        //    Activates strictly on `awkward_freeze_bw` for a crisp 0.8s dramatic freeze + slow zoom,
        //    then automatically restores full color.
        if (activeLine.cameraCue == CameraCue.AWKWARD_FREEZE_BW) {
            val bwWindowDur = minOf(0.8f, lineDur)
            val bwStart = (lineEnd - bwWindowDur).coerceAtLeast(lineStart)
            if (timeSec >= bwStart && timeSec <= lineEnd && (timeSec - bwStart) <= 0.82f) {
                val bwElapsed = (timeSec - bwStart).coerceIn(0f, 0.8f)
                val bwT = easeInOutCubic((bwElapsed / 0.8f).coerceIn(0f, 1f))
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.46f,
                    targetZoom = lerp(1.24f, 1.38f, bwT),
                    targetTiltDeg = -1.6f * bwT,
                    easeDurationSec = 0.24f,
                    isExplicitBwWindowActive = true,
                    bwFreezeElapsedSec = bwElapsed,
                    bwFreezeTimestampSec = bwStart,
                    shotType = ShotType.EXPLICIT_BW_FREEZE
                ).withReactionOverlay()
            }
        }

        // 1b. PRO COMEDY 0.9s PUNCHLINE REACTION CUT (The Office / Panchayat Style):
        //     On punchline SFX cues (`rimshot_badumtss`, `record_scratch`, `dramatic_thud`, `wah_wah_sad`),
        //     deterministically cut during the final 0.90s to a crisp tight reaction close-up on the
        //     silent listener's face before transitioning to the next cue.
        if (hasDistinctListener && sfxLower in PUNCHLINE_REACTION_SFX && lineDur >= 1.15f) {
            val punchCutDur = minOf(PUNCHLINE_REACTION_CUT_SEC, lineDur * 0.45f)
            val punchCutStart = (lineEnd - punchCutDur).coerceAtLeast(lineStart + 0.25f)
            if (timeSec >= punchCutStart && timeSec <= lineEnd) {
                val cutT = ((timeSec - punchCutStart) / punchCutDur.coerceAtLeast(0.2f)).coerceIn(0f, 1f)
                return ShotPlan(
                    targetXNorm = listenerX,
                    targetYNorm = 0.45f,
                    targetZoom = lerp(1.33f, 1.37f, easeInOutCubic(cutT)),
                    targetTiltDeg = 0f,
                    easeDurationSec = 0.14f,
                    isMidLineReactionCut = true,
                    isPunchlineReactionCut = true,
                    reactionTargetId = listenerPlacement?.characterId,
                    shotType = ShotType.MID_LINE_REACTION_CUT
                ).withReactionOverlay()
            }
        }

        // 2. Explicit Dramatic Director Cues (when explicitly directed on the line)
        when (activeLine.cameraCue) {
            CameraCue.COMIC_SHAKE, CameraCue.SHAKE -> {
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.48f,
                    targetZoom = 1.24f,
                    targetTiltDeg = microTilt,
                    easeDurationSec = 0.24f,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.WHIP_PAN_REACTION -> {
                return ShotPlan(
                    targetXNorm = if (hasDistinctListener) listenerX else speakerX,
                    targetYNorm = 0.47f,
                    targetZoom = 1.30f,
                    targetTiltDeg = microTilt * 0.5f,
                    easeDurationSec = 0.22f,
                    isMidLineReactionCut = hasDistinctListener,
                    reactionTargetId = if (hasDistinctListener) listenerPlacement?.characterId else null,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.DEADPAN_ZOOM_IN -> {
                val pushZoom = lerp(1.20f, 1.38f, easeInOutCubic(lineProgress))
                val deadpanBwActive = elapsedInLine in 0f..0.8f
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.46f,
                    targetZoom = pushZoom,
                    targetTiltDeg = microTilt * 0.35f,
                    easeDurationSec = 0.48f,
                    isExplicitBwWindowActive = deadpanBwActive,
                    bwFreezeElapsedSec = if (deadpanBwActive) elapsedInLine else 0f,
                    bwFreezeTimestampSec = null, // Keep deadpan blinking & slow-zoom live during punchline
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.REACTION_CUT_TO -> {
                return ShotPlan(
                    targetXNorm = if (hasDistinctListener) listenerX else speakerX,
                    targetYNorm = 0.47f,
                    targetZoom = 1.30f,
                    targetTiltDeg = microTilt * 0.4f,
                    easeDurationSec = 0.26f,
                    isMidLineReactionCut = hasDistinctListener,
                    reactionTargetId = if (hasDistinctListener) listenerPlacement?.characterId else null,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.SPEED_LINES_RUN -> {
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.49f,
                    targetZoom = 1.24f,
                    targetTiltDeg = -0.7f,
                    easeDurationSec = 0.28f,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.RAIN_STORM_OVERLAY, CameraCue.NIGHT_FIREFLIES_FX -> {
                if (elapsedInScene <= 4.0f) {
                    return ShotPlan(
                        targetXNorm = 0.50f,
                        targetYNorm = 0.51f,
                        targetZoom = lerp(1.00f, 1.04f, (elapsedInScene / 4.0f).coerceIn(0f, 1f)),
                        targetTiltDeg = microTilt * 0.5f,
                        easeDurationSec = 0.65f,
                        shotType = ShotType.ESTABLISHING_WIDE
                    ).withReactionOverlay()
                }
            }
            CameraCue.DRONE_ESTABLISHING -> {
                if (activeLine.explicitCameraCue) {
                    return ShotPlan(
                        targetXNorm = 0.50f,
                        targetYNorm = 0.50f,
                        targetZoom = lerp(1.00f, 1.04f, easeInOutCubic(lineProgress)),
                        targetTiltDeg = microTilt * 0.35f,
                        easeDurationSec = 0.55f,
                        shotType = ShotType.ESTABLISHING_WIDE
                    ).withReactionOverlay()
                }
            }
            CameraCue.STEADICAM_ORBIT -> {
                if (activeLine.explicitCameraCue) {
                    return ShotPlan(
                        targetXNorm = 0.50f,
                        targetYNorm = 0.50f,
                        targetZoom = lerp(1.04f, 1.08f, easeInOutCubic(lineProgress)),
                        targetTiltDeg = microTilt * 0.45f,
                        easeDurationSec = 0.48f,
                        shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                    ).withReactionOverlay()
                }
            }
            CameraCue.OTS_LEFT, CameraCue.OTS_RIGHT -> {
                if (activeLine.explicitCameraCue) {
                    return ShotPlan(
                        targetXNorm = speakerX,
                        targetYNorm = 0.48f,
                        targetZoom = lerp(1.20f, 1.25f, easeInOutCubic(lineProgress)),
                        targetTiltDeg = microTilt * 0.5f,
                        easeDurationSec = 0.32f,
                        shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                    ).withReactionOverlay()
                }
            }
            CameraCue.FACE_ZOOM -> {
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.45f,
                    targetZoom = lerp(1.30f, 1.38f, easeInOutCubic(lineProgress)),
                    targetTiltDeg = microTilt * 0.25f,
                    easeDurationSec = 0.28f,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.DEADPAN_STARE -> {
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.46f,
                    targetZoom = lerp(1.24f, 1.32f, easeInOutCubic(lineProgress)),
                    targetTiltDeg = 0f,
                    easeDurationSec = 0.32f,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.LOW_ANGLE_DRAMA -> {
                return ShotPlan(
                    targetXNorm = speakerX,
                    targetYNorm = 0.47f,
                    targetZoom = lerp(1.22f, 1.30f, easeInOutCubic(lineProgress)),
                    targetTiltDeg = -0.6f + microTilt * 0.4f,
                    easeDurationSec = 0.34f,
                    shotType = ShotType.EXPLICIT_DIRECTOR_CUE
                ).withReactionOverlay()
            }
            CameraCue.WIDE_TWO_SHOT, CameraCue.WIDE -> {
                if (activeLine.explicitCameraCue) {
                    return ShotPlan(
                        targetXNorm = 0.50f,
                        targetYNorm = 0.51f,
                        targetZoom = lerp(1.00f, 1.04f, easeInOutCubic(lineProgress)),
                        targetTiltDeg = microTilt * 0.35f,
                        easeDurationSec = 0.45f,
                        shotType = ShotType.ESTABLISHING_WIDE
                    ).withReactionOverlay()
                }
            }
            CameraCue.ZOOM_SPEAKER, CameraCue.ZOOM_LEFT_SPEAKER, CameraCue.ZOOM_RIGHT_SPEAKER -> {
                if (activeLine.explicitCameraCue) {
                    return ShotPlan(
                        targetXNorm = speakerX,
                        targetYNorm = 0.48f,
                        targetZoom = lerp(1.18f, 1.24f, easeInOutCubic(lineProgress)),
                        targetTiltDeg = microTilt,
                        easeDurationSec = 0.38f,
                        shotType = ShotType.ACTIVE_SPEAKER
                    ).withReactionOverlay()
                }
            }
            else -> Unit
        }

        // 3. SCENE START (first 4.0s): Clean Wide 2-Shot establishing the location and both characters!
        if (elapsedInScene <= 4.0f) {
            val beat0T = (elapsedInScene / 4.0f).coerceIn(0f, 1f)
            val establishZoom = lerp(1.00f, 1.04f, easeInOutCubic(beat0T))
            return ShotPlan(
                targetXNorm = 0.50f,
                targetYNorm = 0.51f,
                targetZoom = establishZoom,
                targetTiltDeg = microTilt * 0.4f,
                easeDurationSec = 0.65f,
                shotType = ShotType.ESTABLISHING_WIDE
            ).withReactionOverlay()
        }

        // 4. PUNCHLINE / SARCASTIC REPLY REACTION CUT (1.30x tight close-up on listener's deadpan reaction):
        //    (a) Right before the listener delivers a sarcastic or deadpan comeback (final ~1.25s of setup line)
        //    (b) Mid-line reaction beat (~1.4s around 65% mark) on longer lines (> 5.0s)
        if (hasDistinctListener && lineDur >= 2.6f) {
            val nextIsSarcasticOrDeadpanReply = nextLine != null &&
                !nextLine.speakerId.equals(activeLine.speakerId, ignoreCase = true) &&
                (nextLine.emotion == Emotion.SARCASTIC || nextLine.emotion == Emotion.DEADPAN)
            val currentIsPunchlineSetup = activeLine.emotion == Emotion.SARCASTIC ||
                activeLine.emotion == Emotion.ANGRY ||
                activeLine.text.contains("!") ||
                activeLine.text.contains("?")

            if ((nextIsSarcasticOrDeadpanReply || currentIsPunchlineSetup) && lineDur >= 2.8f) {
                val reactDur = minOf(1.25f, lineDur * 0.34f)
                val reactStart = (lineEnd - reactDur).coerceAtLeast(lineStart + 1.4f)
                if (timeSec >= reactStart && timeSec <= lineEnd) {
                    val reactT = ((timeSec - reactStart) / reactDur.coerceAtLeast(0.3f)).coerceIn(0f, 1f)
                    return ShotPlan(
                        targetXNorm = listenerX,
                        targetYNorm = 0.46f,
                        targetZoom = lerp(1.28f, 1.32f, easeInOutCubic(reactT)),
                        targetTiltDeg = -microTilt * 0.5f,
                        easeDurationSec = 0.24f,
                        isMidLineReactionCut = true,
                        reactionTargetId = listenerPlacement?.characterId,
                        shotType = ShotType.MID_LINE_REACTION_CUT
                    ).withReactionOverlay()
                }
            } else if (lineDur > 5.0f) {
                val reactionCenter = lineStart + lineDur * 0.65f
                val reactionStart = (reactionCenter - 0.70f).coerceAtLeast(lineStart + 1.6f)
                val reactionEnd = (reactionStart + 1.40f).coerceAtMost(lineEnd - 0.5f)
                if (timeSec in reactionStart..reactionEnd) {
                    val reactProgress = ((timeSec - reactionStart) / 1.40f).coerceIn(0f, 1f)
                    return ShotPlan(
                        targetXNorm = listenerX,
                        targetYNorm = 0.46f,
                        targetZoom = lerp(1.28f, 1.31f, easeInOutCubic(reactProgress)),
                        targetTiltDeg = -microTilt * 0.5f,
                        easeDurationSec = 0.26f,
                        isMidLineReactionCut = true,
                        reactionTargetId = listenerPlacement?.characterId,
                        shotType = ShotType.MID_LINE_REACTION_CUT
                    ).withReactionOverlay()
                }
            }
        }

        // 5. Periodic Wide 2-Shot Breather (briefly re-establishes space every ~7th line so pacing breathes naturally,
        //    never staying static wide for the entire scene!)
        if (lineIndexInScene > 0 && lineIndexInScene % 7 == 0 && activeLine.emotion != Emotion.ANGRY) {
            return ShotPlan(
                targetXNorm = 0.50f,
                targetYNorm = 0.51f,
                targetZoom = lerp(1.02f, 1.06f, lineProgress),
                targetTiltDeg = microTilt * 0.4f,
                easeDurationSec = 0.55f,
                shotType = ShotType.FAST_BANTER_TWO_SHOT
            ).withReactionOverlay()
        }

        // 6. NORMAL DIALOGUE (Default Cinematic Framing):
        //    Smoothly zoom/pan to a clean 1.22x medium close-up (1.20x -> 1.24x gentle push-in)
        //    locked onto the REAL active speaker (Left or Right)!
        val mediumCloseUpZoom = lerp(1.20f, 1.24f, easeInOutCubic(lineProgress))
        return ShotPlan(
            targetXNorm = speakerX,
            targetYNorm = 0.48f,
            targetZoom = mediumCloseUpZoom,
            targetTiltDeg = microTilt,
            easeDurationSec = 0.42f,
            shotType = ShotType.ACTIVE_SPEAKER
        ).withReactionOverlay()
    }

    /**
     * Renders subtle "Living Frame" ambient micro-motion so every frame feels alive:
     *  - Outdoor village sets (including Gram Panchayat Bhawan): gentle swaying peepal/neem leaves at frame edges.
     *  - All scenes: subtle sunlit floating dust motes drifting softly through the air.
     *  - Strictly ZERO floating ceiling fans outdoors!
     */
    fun drawLivingFrameAtmosphere(
        canvas: Canvas,
        backgroundId: String,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val isIndoor = CinemaDroneDirector.isIndoorZone(backgroundId)
        if (!isIndoor) {
            drawSwayingForegroundLeaves(canvas, lighting, timeSec)
        }

        val moteRgb = when (lighting) {
            LightingMode.DAY -> Triple(255, 245, 200)
            LightingMode.EVENING -> Triple(255, 198, 120)
            LightingMode.NIGHT -> Triple(190, 215, 255)
            LightingMode.RAIN -> Triple(210, 232, 248)
        }
        livingPaint.style = Paint.Style.FILL
        for (i in 0 until 18) {
            val baseX = (i * 197f + 91f) % 1840f + 40f
            val baseY = (i * 127f + 120f) % 700f + 80f
            val dx = sin(timeSec * (0.45f + (i % 4) * 0.12f) + i * 1.7f) * 30f
            val dy = cos(timeSec * (0.38f + (i % 3) * 0.14f) + i * 1.1f) * 18f
            val alpha = (24 + 26 * sin(timeSec * 1.6f + i)).toInt().coerceIn(10, 56)
            val radius = 2.4f + (i % 3) * 1.2f
            livingPaint.color = Color.argb(alpha, moteRgb.first, moteRgb.second, moteRgb.third)
            canvas.drawCircle(baseX + dx, baseY + dy, radius, livingPaint)
        }
    }

    private fun drawSwayingForegroundLeaves(canvas: Canvas, lighting: LightingMode, timeSec: Float) {
        val leafDark = when (lighting) {
            LightingMode.NIGHT -> Color.argb(190, 16, 44, 34)
            LightingMode.EVENING -> Color.argb(185, 44, 72, 34)
            else -> Color.argb(175, 42, 112, 46)
        }
        val leafLight = when (lighting) {
            LightingMode.NIGHT -> Color.argb(170, 26, 66, 48)
            LightingMode.EVENING -> Color.argb(170, 92, 118, 44)
            else -> Color.argb(165, 78, 158, 62)
        }

        val swayL = sin(timeSec * 1.45f) * 9f
        canvas.save()
        canvas.translate(-10f, -6f)
        canvas.rotate(swayL * 0.35f, 0f, 0f)
        livingStrokePaint.color = Color.argb(190, 74, 48, 28)
        livingStrokePaint.strokeWidth = 7f
        canvas.drawLine(0f, 36f, 220f, 82f + swayL * 0.4f, livingStrokePaint)
        livingPaint.style = Paint.Style.FILL
        for (i in 0 until 6) {
            val lx = 44f + i * 34f
            val ly = 44f + i * 8f + sin(timeSec * 2.1f + i) * 4f
            livingPaint.color = if (i % 2 == 0) leafDark else leafLight
            canvas.save()
            canvas.translate(lx, ly)
            canvas.rotate(-22f + i * 9f + swayL * 0.6f)
            canvas.drawOval(RectF(-24f, -10f, 24f, 10f), livingPaint)
            canvas.restore()
        }
        canvas.restore()

        val swayR = cos(timeSec * 1.3f) * 8f
        canvas.save()
        canvas.translate(1930f, -6f)
        canvas.rotate(-swayR * 0.35f, 0f, 0f)
        livingStrokePaint.color = Color.argb(190, 74, 48, 28)
        livingStrokePaint.strokeWidth = 7f
        canvas.drawLine(0f, 32f, -210f, 78f + swayR * 0.4f, livingStrokePaint)
        for (i in 0 until 6) {
            val lx = -44f - i * 32f
            val ly = 42f + i * 8f + cos(timeSec * 1.9f + i) * 4f
            livingPaint.color = if (i % 2 == 0) leafLight else leafDark
            canvas.save()
            canvas.translate(lx, ly)
            canvas.rotate(24f - i * 8f - swayR * 0.6f)
            canvas.drawOval(RectF(-24f, -10f, 24f, 10f), livingPaint)
            canvas.restore()
        }
        canvas.restore()
    }

    fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) {
            4f * x * x * x
        } else {
            val f = -2f * x + 2f
            1f - (f * f * f) / 2f
        }
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
