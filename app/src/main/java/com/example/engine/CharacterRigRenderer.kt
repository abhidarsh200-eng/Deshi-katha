package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.CustomAssetRepository
import com.example.model.CharacterAction
import com.example.model.CharacterAttire
import com.example.model.CharacterRig
import com.example.model.Emotion
import com.example.model.FacingMode
import com.example.model.HairStyle
import com.example.model.Headgear
import com.example.model.LightingMode
import com.example.model.ListenerReaction
import com.example.model.ManualHandGesture
import com.example.model.MouthShape
import com.example.model.MustacheStyle
import com.example.model.OutfitStyle
import com.example.model.StoryInteraction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Expressive 2D Broadcast Character Rig Renderer.
 *
 * Features:
 * - Clean vector shading (face/torso depth highlights & shadows) & articulated elbow limbs
 * - Eye contact & gaze tracking toward the conversation partner + natural randomized blinking & squints
 * - Distinct facial acting & posture for DEADPAN, ANGRY, SHOCKED, LAUGH/HAPPY, SARCASTIC & CONFUSED
 * - Smooth damped exponential spring/lerp interpolation for arm, elbow, head-nod & lean transitions
 * - Strictly empty hands by default (renders a hand prop ONLY when explicitly non-null & != "none")
 */
object CharacterRigRenderer {

    private class RenderThreadState {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val tmpRect = RectF()
        val tmpPathA = Path()
        val tmpPathB = Path()
    }

    private val renderThreadState = ThreadLocal.withInitial { RenderThreadState() }
    private val poseStatesLocal = ThreadLocal.withInitial { HashMap<String, SmoothPoseState>(16) }

    private val fillPaint: Paint get() = renderThreadState.get()!!.fillPaint
    private val strokePaint: Paint get() = renderThreadState.get()!!.strokePaint
    private val tmpRect: RectF get() = renderThreadState.get()!!.tmpRect
    private val tmpPathA: Path get() = renderThreadState.get()!!.tmpPathA
    private val tmpPathB: Path get() = renderThreadState.get()!!.tmpPathB
    private val poseStates: HashMap<String, SmoothPoseState> get() = poseStatesLocal.get()!!

    enum class MicroBrowStyle {
        FLAT_LEVEL,
        STEEP_INWARD_FURROW,
        HIGH_ARCHED,
        ASYMMETRIC_SMIRK,
        CURVED_UPWARD,
        CONFUSED_TILT
    }

    /**
     * Pure-JVM deterministic micro-expression specification driven by `emotion` + `timeSec`
     * so BOTH speaker and listener display crisp OTT micro-expressions identically in Preview & MP4 Export.
     */
    data class MicroExpressionSpec(
        val emotion: Emotion,
        val upperEyelidDroopRatio: Float,   // 0.35f on deadpan, 0.28f angry, 0f shocked/happy
        val browStyle: MicroBrowStyle,
        val eyeRadiusScale: Float,          // 1.24f wide-open shocked, 1.0f normal
        val pupilScale: Float,              // 1.18f slightly dilated on shocked, 1.0f normal
        val sideGlanceOffsetPx: Float,      // +2.4f side glance on sarcastic
        val happyCheekLift: Float,          // 1.0f raised cheerful cheeks on happy/laugh
        val blinkPeriodSec: Float           // Slower ~5.4s tiny slow blink on deadpan
    )

    fun resolveMicroExpressionSpec(emotion: Emotion): MicroExpressionSpec = when (emotion) {
        Emotion.DEADPAN -> MicroExpressionSpec(
            emotion = Emotion.DEADPAN,
            upperEyelidDroopRatio = 0.35f,  // Exact 35% relaxed upper eyelid droop
            browStyle = MicroBrowStyle.FLAT_LEVEL,
            eyeRadiusScale = 1.0f,
            pupilScale = 1.0f,
            sideGlanceOffsetPx = 0f,
            happyCheekLift = 0f,
            blinkPeriodSec = 5.4f           // Tiny slow deadpan blink
        )
        Emotion.ANGRY -> MicroExpressionSpec(
            emotion = Emotion.ANGRY,
            upperEyelidDroopRatio = 0.28f,  // Narrowed intense angry eyes
            browStyle = MicroBrowStyle.STEEP_INWARD_FURROW,
            eyeRadiusScale = 0.96f,
            pupilScale = 0.92f,
            sideGlanceOffsetPx = 0f,
            happyCheekLift = 0f,
            blinkPeriodSec = 4.2f
        )
        Emotion.SHOCKED -> MicroExpressionSpec(
            emotion = Emotion.SHOCKED,
            upperEyelidDroopRatio = 0.0f,   // Wide-open eyes
            browStyle = MicroBrowStyle.HIGH_ARCHED,
            eyeRadiusScale = 1.24f,
            pupilScale = 1.18f,             // Slightly dilated shocked pupils
            sideGlanceOffsetPx = 0f,
            happyCheekLift = 0f,
            blinkPeriodSec = 9.0f
        )
        Emotion.SARCASTIC -> MicroExpressionSpec(
            emotion = Emotion.SARCASTIC,
            upperEyelidDroopRatio = 0.22f,
            browStyle = MicroBrowStyle.ASYMMETRIC_SMIRK,
            eyeRadiusScale = 1.0f,
            pupilScale = 1.0f,
            sideGlanceOffsetPx = 2.4f,      // Slight side-glance pupils
            happyCheekLift = 0f,
            blinkPeriodSec = 4.4f
        )
        Emotion.LAUGH -> MicroExpressionSpec(
            emotion = Emotion.LAUGH,
            upperEyelidDroopRatio = 0.0f,
            browStyle = MicroBrowStyle.CURVED_UPWARD,
            eyeRadiusScale = 1.0f,
            pupilScale = 1.0f,
            sideGlanceOffsetPx = 0f,
            happyCheekLift = 1.0f,          // Raised cheerful cheeks
            blinkPeriodSec = 4.0f
        )
        Emotion.CONFUSED -> MicroExpressionSpec(
            emotion = Emotion.CONFUSED,
            upperEyelidDroopRatio = 0.10f,
            browStyle = MicroBrowStyle.CONFUSED_TILT,
            eyeRadiusScale = 1.05f,
            pupilScale = 1.0f,
            sideGlanceOffsetPx = 1.2f,
            happyCheekLift = 0f,
            blinkPeriodSec = 3.8f
        )
    }

    private enum class HandPose {
        OPEN_PALM,
        POINTING_FINGER,
        FIST,
        PROP_HOLD,
        RELAXED_WAIST,
        EAR_COVER,
        FACEPALM
    }

    private data class SmoothPoseState(
        var lastTimeSec: Float = -100f,
        var leftArmAngle: Float = 10f,
        var leftElbowAngle: Float = 16f,
        var rightArmAngle: Float = -12f,
        var rightElbowAngle: Float = -24f,
        var headTilt: Float = 0f,
        var torsoLean: Float = 0f,
        var pupilGazeX: Float = 2.4f
    )

    fun resetPoseSmoothing() {
        poseStates.clear()
    }

    /**
     * Auto-disposes cached smoothing states for characters NOT present in the new scene
     * so Android memory stays flat across long multi-scene episodes.
     *
     * @return Number of stale character pose states evicted.
     */
    fun disposeUnusedPoseStates(activeCharacterIds: Set<String>): Int {
        if (poseStates.isEmpty()) return 0
        if (activeCharacterIds.isEmpty()) {
            val evicted = poseStates.size
            poseStates.clear()
            return evicted
        }
        val activeLower = activeCharacterIds.map { it.lowercase() }.toSet()
        var evicted = 0
        val it = poseStates.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            val baseCharId = entry.key
                .removeSuffix("_R")
                .removeSuffix("_L")
                .lowercase()
            if (baseCharId !in activeLower) {
                it.remove()
                evicted++
            }
        }
        return evicted
    }

    fun activePoseStateCount(): Int = poseStates.size

    internal fun touchPoseStateForTest(characterId: String, facingRight: Boolean = true) {
        val stateKey = "${characterId}_${if (facingRight) 'R' else 'L'}"
        poseStates.getOrPut(stateKey) { SmoothPoseState() }
    }

    data class ArmGestureTargets(
        val leftArmAngle: Float,
        val leftElbowAngle: Float,
        val rightArmAngle: Float,
        val rightElbowAngle: Float,
        val headTiltDeg: Float,
        val isGesturing: Boolean
    )

    private fun resetOpaqueFillPaint(color: Int = Color.WHITE) {
        fillPaint.shader = null
        fillPaint.colorFilter = null
        fillPaint.xfermode = null
        fillPaint.color = color
        fillPaint.alpha = 255
    }

    private fun resetOpaqueFillShader(shader: Shader) {
        fillPaint.colorFilter = null
        fillPaint.xfermode = null
        fillPaint.color = Color.WHITE
        fillPaint.alpha = 255
        fillPaint.shader = shader
    }

    private fun resetOpaqueStrokePaint(color: Int, width: Float) {
        strokePaint.shader = null
        strokePaint.colorFilter = null
        strokePaint.xfermode = null
        strokePaint.color = color
        strokePaint.alpha = 255
        strokePaint.strokeWidth = width
    }

    /**
     * Pure-JVM arm & head gesture solver.
     *
     * **Calm Natural Hands (No Automatic Flapping):**
     * Both left and right arms stay relaxed and stationary at the character's sides by default!
     * A clean single-arm gesture animates ONLY when:
     *  1. The user explicitly selects a gesture in the editor (`manualHandGesture != IDLE_STILL`), OR
     *  2. The cue explicitly specifies `action == CharacterAction.POINT` on `active_speaker` (`isSpeaking == true`).
     * The non-speaking listener's arms ALWAYS stay 100% still (unless walking/running or explicitly given a manual gesture in Edit Mode).
     */
    fun resolveArmGestureTargets(
        isSpeaking: Boolean,
        action: CharacterAction,
        emotion: Emotion,
        interaction: StoryInteraction,
        interactionProgress: Float,
        listenerReaction: ListenerReaction?,
        hasActiveHandProp: Boolean,
        isDeadpanCameraStare: Boolean,
        isReacting: Boolean,
        timeSec: Float,
        phaseOffset: Float,
        voiceEnergy: Float,
        poseOverride: CharacterPoseState? = null,
        manualHandGesture: ManualHandGesture = ManualHandGesture.IDLE_STILL
    ): ArmGestureTargets {
        val clampedVoice = voiceEnergy.coerceIn(0f, 1.2f)
        val effectiveWalkAction = action
        val walkFreq = if (effectiveWalkAction == CharacterAction.RUN) 12.2f else 7.2f
        val walkAmp = when (effectiveWalkAction) {
            CharacterAction.WALK -> 20f
            CharacterAction.RUN -> 36f
            else -> 0f
        }
        val isLocomotion = effectiveWalkAction == CharacterAction.WALK || effectiveWalkAction == CharacterAction.RUN
        val isSitting = action == CharacterAction.SIT

        // Calm relaxed resting angles (both arms still at sides or resting gently in lap when seated)
        val restLeftArm = if (isSitting) 18f else 12f
        val restLeftElbow = if (isSitting) -38f else -14f
        val restRightArm = if (isSitting) -18f else -12f
        val restRightElbow = if (isSitting) -38f else -14f

        val targetLeftArm: Float
        val targetLeftElbow: Float
        val targetRightArm: Float
        val targetRightElbow: Float
        val activeGesturing: Boolean

        when {
            manualHandGesture == ManualHandGesture.POINT -> {
                // Clean single-arm pointing gesture; left arm remains relaxed at side
                targetLeftArm = restLeftArm
                targetLeftElbow = restLeftElbow
                targetRightArm = -82f + sin(timeSec * 3.8f) * 4.5f
                targetRightElbow = -8f
                activeGesturing = true
            }
            manualHandGesture == ManualHandGesture.EXPLAIN -> {
                // Clean single-arm conversational explain gesture; left arm remains relaxed at side
                targetLeftArm = restLeftArm
                targetLeftElbow = restLeftElbow
                targetRightArm = -56f + sin(timeSec * 3.6f) * 12f
                targetRightElbow = -44f + cos(timeSec * 3.6f) * 10f
                activeGesturing = true
            }
            manualHandGesture == ManualHandGesture.HOLD_PROP -> {
                // Calm single-arm prop presentation pose; left arm relaxed at side
                targetLeftArm = restLeftArm
                targetLeftElbow = restLeftElbow
                targetRightArm = -46f
                targetRightElbow = -38f
                activeGesturing = true
            }
            isLocomotion -> {
                targetLeftArm = -sin(timeSec * walkFreq) * walkAmp
                targetLeftElbow = -16f
                targetRightArm = sin(timeSec * walkFreq) * walkAmp
                targetRightElbow = -16f
                activeGesturing = true
            }
            isSpeaking && action == CharacterAction.POINT -> {
                // Explicit cue `action: "point"` on active_speaker ONLY -> clean single-arm point
                targetLeftArm = restLeftArm
                targetLeftElbow = restLeftElbow
                targetRightArm = -82f + sin(timeSec * 4.2f) * 5.0f
                targetRightElbow = -8f
                activeGesturing = true
            }
            isSpeaking && action == CharacterAction.EXPLAIN -> {
                // Explicit cue `action: "explain"` on active_speaker ONLY -> subtle single-arm conversational gesture (left arm stays still)
                targetLeftArm = restLeftArm
                targetLeftElbow = restLeftElbow
                targetRightArm = -44f + sin(timeSec * 3.4f) * 8.0f
                targetRightElbow = -38f + cos(timeSec * 3.4f) * 6.5f
                activeGesturing = true
            }
            else -> {
                // Default calm natural hands: BOTH arms relaxed & stationary at sides (ZERO automatic flapping!)
                targetLeftArm = restLeftArm
                targetLeftElbow = restLeftElbow
                targetRightArm = if (hasActiveHandProp) -24f else restRightArm
                targetRightElbow = if (hasActiveHandProp) -34f else restRightElbow
                activeGesturing = false
            }
        }

        val targetHeadTilt = if (!isSpeaking) {
            if (isDeadpanCameraStare) {
                0f
            } else {
                val baseListenNod = sin(timeSec * 2.1f + phaseOffset) * 2.0f
                val reactionBias = when {
                    listenerReaction == ListenerReaction.NOD_AGREE -> sin(timeSec * 4.2f) * 2.6f
                    isReacting && emotion == Emotion.DEADPAN -> 0f // Crisp unmoving deadpan reaction hold
                    isReacting || emotion == Emotion.SHOCKED || emotion == Emotion.CONFUSED -> 1.8f
                    emotion == Emotion.SARCASTIC -> -2.2f
                    else -> 0f
                }
                (baseListenNod * 0.45f + reactionBias).coerceIn(-3.0f, 3.0f)
            }
        } else {
            // Subtle ±2° natural speech-cadence head tilt/nod on active speaker (while hands remain calm!)
            val cadenceAmp = (1.15f + clampedVoice * 0.85f).coerceIn(0f, 2.0f)
            val speechCadenceNod = when {
                poseOverride != null -> poseOverride.headNodDeg.coerceIn(-2.0f, 2.0f)
                isDeadpanCameraStare -> 0f
                else -> (sin(timeSec * 5.2f + phaseOffset) * cadenceAmp).coerceIn(-2.0f, 2.0f)
            }
            val emotionBias = when (emotion) {
                Emotion.CONFUSED -> 2.4f
                Emotion.SARCASTIC -> -1.8f
                Emotion.LAUGH -> sin(timeSec * 6.4f) * 1.2f
                Emotion.ANGRY -> 1.6f
                Emotion.SHOCKED -> -1.5f
                Emotion.DEADPAN -> 0f
            }
            (speechCadenceNod + emotionBias).coerceIn(-4.2f, 4.2f)
        }

        return ArmGestureTargets(
            leftArmAngle = targetLeftArm,
            leftElbowAngle = targetLeftElbow,
            rightArmAngle = targetRightArm,
            rightElbowAngle = targetRightElbow,
            headTiltDeg = targetHeadTilt,
            isGesturing = activeGesturing
        )
    }

    private fun dampLerp(current: Float, target: Float, dt: Float, speed: Float): Float {
        val factor = (1f - exp(-speed * dt)).coerceIn(0f, 1f)
        return current + (target - current) * factor
    }

    private fun shadeColor(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    private fun liftColor(color: Int, mixWhite: Float = 0.22f): Int {
        val t = mixWhite.coerceIn(0f, 1f)
        val r = (Color.red(color) + (255 - Color.red(color)) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(color) + (250 - Color.green(color)) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) + (235 - Color.blue(color)) * t).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    private fun resolveRimHighlightColor(lighting: LightingMode, alpha: Int): Int {
        return when (lighting) {
            LightingMode.DAY -> Color.argb(alpha, 255, 245, 214)
            LightingMode.EVENING -> Color.argb(alpha, 255, 202, 122)
            LightingMode.NIGHT -> Color.argb(alpha, 147, 197, 253)
            LightingMode.RAIN -> Color.argb(alpha, 203, 213, 225)
        }
    }

    private fun drawGroundContactShadow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        lighting: LightingMode = LightingMode.DAY,
        facingDir: Float = 1f,
        leftFootX: Float = -22f,
        rightFootX: Float = 22f,
        leftStrideLift01: Float = 0f,
        rightStrideLift01: Float = 0f
    ) {
        canvas.save()
        // Directional body cast shadow shifted by time-of-day sun/moon angle
        val dirShiftX = when (lighting) {
            LightingMode.DAY -> 10f * facingDir
            LightingMode.EVENING -> -34f * facingDir
            LightingMode.NIGHT -> -14f * facingDir
            LightingMode.RAIN -> 0f
        }
        val effRx = if (lighting == LightingMode.EVENING) rx * 1.48f else rx
        val effRy = if (lighting == LightingMode.EVENING) ry * 1.15f else ry
        val peakAlpha = when (lighting) {
            LightingMode.DAY -> 80
            LightingMode.EVENING -> 94
            LightingMode.NIGHT -> 60
            LightingMode.RAIN -> 54
        }
        canvas.save()
        canvas.translate(cx + dirShiftX, cy + 1f)
        canvas.scale(1f, (effRy / effRx).coerceAtLeast(0.15f))
        fillPaint.shader = RadialGradient(
            0f, 0f, effRx,
            intArrayOf(Color.argb(peakAlpha, 12, 8, 6), Color.argb((peakAlpha * 0.5f).toInt(), 12, 8, 6), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, effRx, fillPaint)
        fillPaint.shader = null
        canvas.restore()

        // Crisp elliptical foot-contact AO pools directly beneath BOTH feet for solid 2.5D grounding
        val footPairs = listOf(leftFootX to leftStrideLift01, rightFootX to rightStrideLift01)
        for ((fx, lift) in footPairs) {
            val scaleFactor = (1f - lift * 0.28f).coerceIn(0.65f, 1f)
            val footRx = 26f * scaleFactor
            val footAlpha = ((peakAlpha + 46) * scaleFactor).toInt().coerceIn(40, 145)
            canvas.save()
            canvas.translate(fx, cy + 2f)
            canvas.scale(1f, 0.34f)
            fillPaint.shader = RadialGradient(
                0f, 0f, footRx,
                intArrayOf(Color.argb(footAlpha, 10, 7, 5), Color.argb((footAlpha * 0.45f).toInt(), 10, 7, 5), Color.TRANSPARENT),
                floatArrayOf(0f, 0.60f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(0f, 0f, footRx, fillPaint)
            fillPaint.shader = null
            canvas.restore()
        }
        resetOpaqueFillPaint()
        canvas.restore()
    }

    /**
     * Deterministic 0.25s spring squash-and-stretch curve (`scaleY: 1.0 -> 0.94 -> 1.04 -> 1.0`,
     * volume-preserving `scaleX = 1 / sqrt(scaleY)`).
     */
    fun computeSquashStretchFactors(elapsedSec: Float?): Pair<Float, Float> {
        if (elapsedSec == null || elapsedSec < 0f || elapsedSec >= 0.25f) return 1f to 1f
        val u = (elapsedSec / 0.25f).coerceIn(0f, 1f)
        val scaleY = when {
            u < 0.36f -> {
                val p = u / 0.36f
                1.0f - 0.06f * sin(p * (PI * 0.5)).toFloat()
            }
            u < 0.74f -> {
                val p = (u - 0.36f) / 0.38f
                val s = p * p * (3f - 2f * p)
                0.94f + (1.04f - 0.94f) * s
            }
            else -> {
                val p = (u - 0.74f) / 0.26f
                val s = p * p * (3f - 2f * p)
                1.04f + (1.00f - 1.04f) * s
            }
        }
        val scaleX = (1f / sqrt(scaleY)).coerceIn(0.95f, 1.06f)
        return scaleX to scaleY
    }

    /**
     * Deterministic 120ms smooth eyelid close/open factor (`0f` = open, `1f` = closed) on a
     * per-character 3.0s–4.5s cadence offset so characters never blink in sync.
     */
    fun computeBlinkCloseAmount(characterId: String, timeSec: Float): Float {
        val h = abs(characterId.hashCode())
        val blinkPeriod = 3.0f + (h % 16) * 0.10f // 3.0s .. 4.5s
        val phaseOffset = (abs(characterId.hashCode() * 31 + 17) % 41) * 0.19f
        val phase = ((timeSec + phaseOffset) % blinkPeriod + blinkPeriod) % blinkPeriod
        val blinkDur = 0.12f // 120ms smooth eyelid close/open
        val windowStart = blinkPeriod - blinkDur
        if (phase < windowStart) return 0f
        val u = ((phase - windowStart) / blinkDur).coerceIn(0f, 1f)
        // Smooth bell curve: 0 -> 1 (60ms close) -> 0 (60ms open)
        return sin(u * PI).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Enriches lip-sync with deterministic 4-shape cadence variation (`REST`, small `E`/`I`, wide `A`,
     * round `O`) when speaking so characters never flap statically between just open/closed.
     */
    fun resolveDynamicMouthShape(
        baseShape: MouthShape,
        isSpeaking: Boolean,
        timeSec: Float,
        lineSeed: Int = 0
    ): MouthShape {
        if (!isSpeaking) return MouthShape.REST
        val syllableIndex = ((timeSec * 8.2f).toInt() + abs(lineSeed))
        val subBeat = (timeSec * 8.2f) % 1f
        // Brief natural micro-closures between syllables
        if (subBeat > 0.86f && syllableIndex % 3 == 0) return MouthShape.REST
        // Respect audio-reactive distinct vowel shapes while cycling cadence deterministically across all 4 shapes
        return when (baseShape) {
            MouthShape.O, MouthShape.U -> when (syllableIndex % 4) {
                0, 2 -> MouthShape.O
                1 -> MouthShape.E
                else -> MouthShape.A
            }
            MouthShape.E, MouthShape.I -> when (syllableIndex % 5) {
                0, 2 -> MouthShape.E
                1 -> MouthShape.A
                3 -> MouthShape.O
                else -> MouthShape.I
            }
            MouthShape.A -> when (syllableIndex % 5) {
                0, 2 -> MouthShape.A
                1 -> MouthShape.E
                3 -> MouthShape.O
                else -> MouthShape.I
            }
            MouthShape.REST -> when (syllableIndex % 4) {
                0 -> MouthShape.A
                1 -> MouthShape.E
                2 -> MouthShape.O
                else -> MouthShape.REST
            }
        }
    }

    /**
     * Draws a complete expressive 2D rigged character anchored at feet (footX, footY).
     * `lookAtTargetX` points toward the conversation partner's X on stage for natural eye contact.
     */
    fun drawRiggedCharacter(
        canvas: Canvas,
        rig: CharacterRig,
        footX: Float,
        footY: Float,
        scale: Float,
        facingRight: Boolean,
        action: CharacterAction,
        emotion: Emotion,
        mouthShape: MouthShape,
        propId: String?,
        timeSec: Float,
        isSpeaking: Boolean,
        isReacting: Boolean = false,
        lookAtTargetX: Float? = null,
        poseOverride: CharacterPoseState? = null,
        facingMode: FacingMode = FacingMode.PARTNER,
        interaction: StoryInteraction = StoryInteraction.NONE,
        interactionProgress: Float = 0f,
        listenerReaction: ListenerReaction? = null,
        isDeadpanCameraStare: Boolean = false,
        voiceEnergy: Float = if (isSpeaking) 0.72f else 0f,
        bodyTiltOverrideDeg: Float = 0f,
        entranceAlpha: Float = 1f,
        soundwaveActive: Boolean = false,
        squashPulseElapsedSec: Float? = null,
        lighting: LightingMode = LightingMode.DAY,
        isDramaticThudActive: Boolean = false,
        isRecordScratchActive: Boolean = false,
        yawRad: Float = 0f,
        eyeGazeOverrideX: Float? = null,
        attire: CharacterAttire = CharacterAttire.DEFAULT,
        manualHandGesture: ManualHandGesture = ManualHandGesture.IDLE_STILL
    ) {
        // Always render characters 100% crisp, solid, and opaque (never semi-transparent from offscreen layer alpha or leaked paints)
        @Suppress("UNUSED_VARIABLE")
        val forcedOpaqueAlpha = entranceAlpha.coerceIn(1f, 1f)
        fillPaint.alpha = 255
        fillPaint.shader = null
        fillPaint.colorFilter = null
        fillPaint.xfermode = null
        strokePaint.alpha = 255
        strokePaint.shader = null
        strokePaint.colorFilter = null
        strokePaint.xfermode = null
        canvas.save()
        canvas.translate(footX, footY)
        val dir = if (facingRight) 1f else -1f
        val (squashX, squashY) = computeSquashStretchFactors(squashPulseElapsedSec)
        val sx = scale * rig.widthScale * dir * squashX
        val sy = scale * rig.heightScale * squashY
        canvas.scale(sx, sy)

        // Procedural continuous life rhythms (breathing, gentle sway, voice-energy emphasis)
        val phaseOffset = (rig.id.hashCode() and 15) * 0.37f
        val breath = poseOverride?.breathOffset ?: (sin(timeSec * 2.2f + phaseOffset) * 3.1f)
        val chestBreathScaleX = 1f + sin(timeSec * 2.2f + phaseOffset) * 0.016f
        val idleSway = sin(timeSec * 1.25f + phaseOffset) * 1.45f
        val laughBounce = when {
            emotion == Emotion.LAUGH || listenerReaction == ListenerReaction.LAUGH_LEAN -> abs(sin(timeSec * 7.4f)) * -6.2f
            else -> 0f
        }

        val effectiveLocomotionAction = action
        val walkFreq = if (effectiveLocomotionAction == CharacterAction.RUN) 12.2f else 7.2f
        val walkAmp = when (effectiveLocomotionAction) {
            CharacterAction.WALK -> 24f
            CharacterAction.RUN -> 42f
            else -> 0f
        }
        val isPoseSitting = action == CharacterAction.SIT
        val bobY = when {
            isPoseSitting -> 56f
            effectiveLocomotionAction == CharacterAction.WALK -> -abs(sin(timeSec * walkFreq)) * 11f
            effectiveLocomotionAction == CharacterAction.RUN -> -abs(sin(timeSec * walkFreq)) * 22f
            else -> 0f
        }

        val clampedVoice = voiceEnergy.coerceIn(0f, 1.2f)
        val speakNodY = if (isSpeaking && emotion != Emotion.DEADPAN) {
            sin(timeSec * 5.6f) * (2.2f + clampedVoice * 2.4f)
        } else 0f

        // Story-driven torso lean & body language
        val partnerLeanBias = when (facingMode) {
            FacingMode.PARTNER, FacingMode.LEFT, FacingMode.RIGHT -> 2.2f
            FacingMode.PROP -> 4.0f
            FacingMode.CAMERA -> 0f
        }
        val targetTorsoLean = bodyTiltOverrideDeg * dir + idleSway + if (!isSpeaking) {
            when {
                effectiveLocomotionAction == CharacterAction.RUN -> 9.5f
                emotion == Emotion.SHOCKED -> -2.5f
                else -> partnerLeanBias * 0.35f
            }
        } else {
            when {
                interaction == StoryInteraction.BIOMETRIC_SCAN_FAIL -> 10.5f - if (interactionProgress > 0.42f) 4.5f else 0f
                interaction == StoryInteraction.HANDOVER_FILE -> 7.5f
                interaction == StoryInteraction.EAT_JALEBI -> 3.5f
                interaction == StoryInteraction.MEGAPHONE_BLAST -> 6.5f
                emotion == Emotion.ANGRY -> 7.2f + sin(timeSec * 7.2f) * 1.4f
                emotion == Emotion.SHOCKED -> -5.5f
                emotion == Emotion.LAUGH -> -2.0f + sin(timeSec * 7.4f) * 2.4f
                action == CharacterAction.EXPLAIN -> 4.2f + sin(timeSec * 3.2f) * 1.6f
                action == CharacterAction.POINT -> 5.8f
                effectiveLocomotionAction == CharacterAction.RUN -> 9.5f
                else -> partnerLeanBias * 0.5f
            }
        }

        // Resolve expressive hand props (strictly explicit, plus SI Sanjay Yadav's signature lathi unless explicitly "none")
        val rawPropTrimmed = propId?.trim()?.lowercase()
        val activeHandProp = rawPropTrimmed?.takeIf { id ->
            if (id.isBlank() || id == "none") return@takeIf false
            val packAsset = com.example.data.VillagePackRepository.getAsset(id)
            val isPackHandProp = packAsset != null && (packAsset.slot == "hand" || packAsset.category == "prop" || packAsset.category == "hand")
            val reg = CustomAssetRepository.getRegisteredAsset(id)
            val isCustomHandProp = reg?.assetCategoryTag == "prop"
            id !in setOf(
                "charpai", "cycle", "tractor", "handpump",
                "vip_chair", "broken_chair", "office_desk", "biometric_machine", "tea_kettle", "samosa_plate"
            ) && (isPackHandProp || isCustomHandProp || id == "biometric_error" ||
                id in setOf("dhaniya_mirchi", "chappal", "english_notice") ||
                !ScriptEntityDetector.isStageAssetId(id))
        } ?: if (rawPropTrimmed != "none" &&
            (rig.id.equals("police_constable", ignoreCase = true) || rig.defaultPropId.equals("lathi", ignoreCase = true))
        ) {
            "lathi"
        } else null

        // Calm Natural Hands: keep both arms relaxed & still by default unless explicit gesture, pose, or speaker POINT!
        val armTargets = resolveArmGestureTargets(
            isSpeaking = isSpeaking,
            action = action,
            emotion = emotion,
            interaction = interaction,
            interactionProgress = interactionProgress,
            listenerReaction = listenerReaction,
            hasActiveHandProp = activeHandProp != null || manualHandGesture == ManualHandGesture.HOLD_PROP,
            isDeadpanCameraStare = isDeadpanCameraStare,
            isReacting = isReacting,
            timeSec = timeSec,
            phaseOffset = phaseOffset,
            voiceEnergy = voiceEnergy,
            poseOverride = poseOverride,
            manualHandGesture = manualHandGesture
        )
        val targetLeftArm = armTargets.leftArmAngle
        val targetLeftElbow = armTargets.leftElbowAngle
        val targetRightArm = armTargets.rightArmAngle
        val targetRightElbow = armTargets.rightElbowAngle
        val targetHeadTilt = armTargets.headTiltDeg

        val leftHandPose = HandPose.RELAXED_WAIST
        val rightHandPose = when {
            manualHandGesture == ManualHandGesture.POINT -> HandPose.POINTING_FINGER
            manualHandGesture == ManualHandGesture.EXPLAIN -> HandPose.OPEN_PALM
            manualHandGesture == ManualHandGesture.HOLD_PROP || activeHandProp != null -> HandPose.PROP_HOLD
            isSpeaking && action == CharacterAction.POINT -> HandPose.POINTING_FINGER
            else -> HandPose.RELAXED_WAIST
        }

        // True eye-line & facing: look decisively at partner when turned (±0.48 rad)
        val rawGazeX = when {
            isDeadpanCameraStare || facingMode == FacingMode.CAMERA -> 0f
            eyeGazeOverrideX != null -> eyeGazeOverrideX
            poseOverride != null -> (poseOverride.eyeGazeDir * dir) * 2.8f
            lookAtTargetX != null -> {
                val deltaStageX = (lookAtTargetX - footX) * dir
                (deltaStageX / 280f).coerceIn(-2.4f, 4.0f)
            }
            else -> 2.8f
        }
        val targetPupilGazeX = when {
            isDeadpanCameraStare || facingMode == FacingMode.CAMERA -> 0f
            isReacting -> (rawGazeX + sin(timeSec * 2.2f) * 0.9f).coerceIn(-2.2f, 4.4f)
            emotion == Emotion.SARCASTIC -> (rawGazeX + 1.0f).coerceIn(-2.0f, 4.4f)
            else -> rawGazeX
        }

        // Smooth damped exponential spring/lerp interpolation per character (snaps cleanly on seeks/jumps)
        val stateKey = "${rig.id}_${if (facingRight) 'R' else 'L'}"
        val pose = poseStates.getOrPut(stateKey) {
            SmoothPoseState(
                lastTimeSec = timeSec,
                leftArmAngle = targetLeftArm,
                leftElbowAngle = targetLeftElbow,
                rightArmAngle = targetRightArm,
                rightElbowAngle = targetRightElbow,
                headTilt = targetHeadTilt,
                torsoLean = targetTorsoLean,
                pupilGazeX = targetPupilGazeX
            )
        }
        val dt = timeSec - pose.lastTimeSec
        if (dt <= 0f || dt > 0.35f) {
            pose.leftArmAngle = targetLeftArm
            pose.leftElbowAngle = targetLeftElbow
            pose.rightArmAngle = targetRightArm
            pose.rightElbowAngle = targetRightElbow
            pose.headTilt = targetHeadTilt
            pose.torsoLean = targetTorsoLean
            pose.pupilGazeX = targetPupilGazeX
        } else {
            pose.leftArmAngle = dampLerp(pose.leftArmAngle, targetLeftArm, dt, 11.0f)
            pose.leftElbowAngle = dampLerp(pose.leftElbowAngle, targetLeftElbow, dt, 12.0f)
            pose.rightArmAngle = dampLerp(pose.rightArmAngle, targetRightArm, dt, 11.0f)
            pose.rightElbowAngle = dampLerp(pose.rightElbowAngle, targetRightElbow, dt, 12.0f)
            pose.headTilt = dampLerp(pose.headTilt, targetHeadTilt, dt, 9.8f)
            pose.torsoLean = dampLerp(pose.torsoLean, targetTorsoLean, dt, 9.0f)
            pose.pupilGazeX = dampLerp(pose.pupilGazeX, targetPupilGazeX, dt, 13.0f)
        }
        pose.lastTimeSec = timeSec

        val hipY = -148f + bobY
        val shoulderY = -268f + bobY + breath * 0.56f + laughBounce
        val isSitting = isPoseSitting
        val legLen = if (isSitting) 96f else 132f

        val leftLegAngle = when {
            isSitting -> -72f
            effectiveLocomotionAction == CharacterAction.WALK || effectiveLocomotionAction == CharacterAction.RUN -> sin(timeSec * walkFreq) * walkAmp
            else -> 0f
        }
        val rightLegAngle = when {
            isSitting -> -62f
            effectiveLocomotionAction == CharacterAction.WALK || effectiveLocomotionAction == CharacterAction.RUN -> -sin(timeSec * walkFreq) * walkAmp
            else -> 0f
        }

        // Soft directional cast shadow + dedicated dual-foot contact AO ovals tracked beneath each foot
        val shadowShiftX = pose.torsoLean * 0.8f
        val leftFootShadowX = -22f - sin(leftLegAngle * (PI.toFloat() / 180f)) * legLen * 0.82f
        val rightFootShadowX = 22f - sin(rightLegAngle * (PI.toFloat() / 180f)) * legLen * 0.82f
        val leftLift = (abs(leftLegAngle) / 45f).coerceIn(0f, 1f) * if (isSitting) 0f else 0.75f
        val rightLift = (abs(rightLegAngle) / 45f).coerceIn(0f, 1f) * if (isSitting) 0f else 0.75f
        drawGroundContactShadow(
            canvas = canvas,
            cx = shadowShiftX,
            cy = 3f,
            rx = 78f,
            ry = 18f,
            lighting = lighting,
            facingDir = dir,
            leftFootX = leftFootShadowX,
            rightFootX = rightFootShadowX,
            leftStrideLift01 = leftLift,
            rightStrideLift01 = rightLift
        )

        // Optional explicit ground props (charpai / cycle / tractor / handpump)
        val normalizedProp = propId?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "none" }
        if (normalizedProp in setOf("charpai", "cycle", "tractor", "handpump")) {
            drawGroundProp(canvas, normalizedProp!!, timeSec)
        }

        // Apply Attire color/style overrides (preserving character identity on DEFAULT)
        val effectivePrimaryCloth = when (attire) {
            CharacterAttire.DEFAULT -> rig.primaryClothColor
            CharacterAttire.NEHRU_JACKET -> Color.parseColor("#FAF3E0")
            CharacterAttire.KURTA_PAJAMA -> Color.parseColor("#F5B041")
            CharacterAttire.FORMAL_SHIRT -> Color.parseColor("#BAE6FD")
            CharacterAttire.WINTER_SWEATER_MUFFLER -> Color.parseColor("#991B1B")
            CharacterAttire.SAREE -> Color.parseColor("#DB2777")
            CharacterAttire.GHOST_SHEET -> Color.parseColor("#F8FAFC")
        }
        val effectiveSecondaryCloth = when (attire) {
            CharacterAttire.DEFAULT -> rig.secondaryClothColor
            CharacterAttire.NEHRU_JACKET -> Color.parseColor("#F1F5F9")
            CharacterAttire.KURTA_PAJAMA -> Color.parseColor("#F8FAFC")
            CharacterAttire.FORMAL_SHIRT -> Color.parseColor("#1E293B")
            CharacterAttire.WINTER_SWEATER_MUFFLER -> Color.parseColor("#334155")
            CharacterAttire.SAREE -> Color.parseColor("#BE185D")
            CharacterAttire.GHOST_SHEET -> Color.parseColor("#E2E8F0")
        }
        val effectiveAccentCloth = when (attire) {
            CharacterAttire.DEFAULT -> rig.accentColor
            CharacterAttire.NEHRU_JACKET -> Color.parseColor("#1E3A5F")
            CharacterAttire.KURTA_PAJAMA -> Color.parseColor("#B45309")
            CharacterAttire.FORMAL_SHIRT -> Color.parseColor("#1D4ED8")
            CharacterAttire.WINTER_SWEATER_MUFFLER -> Color.parseColor("#F59E0B")
            CharacterAttire.SAREE -> Color.parseColor("#F59E0B")
            CharacterAttire.GHOST_SHEET -> Color.parseColor("#CBD5E1")
        }

        // 1. Modular Legs (anchored at hip; knee-bent seated silhouette when isSitting)
        drawLeg(canvas, -22f, hipY, leftLegAngle, effectiveSecondaryCloth, rig.skinTone, isSitting)
        drawLeg(canvas, 22f, hipY, rightLegAngle, effectiveSecondaryCloth, rig.skinTone, isSitting)

        // Upper body pivots smoothly around hip for natural emotional lean & chest breathing
        canvas.save()
        canvas.translate(0f, hipY)
        canvas.rotate(pose.torsoLean)
        canvas.scale(chestBreathScaleX, 1f)
        canvas.translate(0f, -hipY)

        // 2. Back Articulated Arm (leftArm)
        val sleeveCheckColor = if (attire == CharacterAttire.DEFAULT && rig.hasCheckeredPattern) effectiveAccentCloth else null
        val showWristBangles = (attire == CharacterAttire.DEFAULT && rig.hasBangles) || attire == CharacterAttire.SAREE
        drawArticulatedArm(
            canvas = canvas,
            shoulderX = -42f,
            shoulderY = shoulderY + 14f,
            upperAngleDeg = pose.leftArmAngle,
            elbowAngleDeg = pose.leftElbowAngle,
            sleeveColor = shadeColor(effectivePrimaryCloth, 0.90f),
            skinColor = shadeColor(rig.skinTone, 0.94f),
            handPropId = null,
            handPose = leftHandPose,
            timeSec = timeSec,
            soundwaveActive = false,
            isFrontArm = false,
            lighting = lighting,
            sleeveCheckColor = sleeveCheckColor,
            hasBangles = showWristBangles
        )

        // 3. Modular Torso with clean vector shading + subtle 3/4 yaw perspective turn + rim light
        val yawMag = abs(yawRad).coerceIn(0f, 0.72f)
        val yawForeshortenX = cos(yawMag * 0.42f).coerceIn(0.88f, 1.0f)
        canvas.save()
        canvas.scale(yawForeshortenX, 1f)
        drawTorso(
            canvas = canvas,
            rig = rig,
            shoulderY = shoulderY,
            hipY = hipY,
            lighting = lighting,
            attire = attire,
            primaryClothColor = effectivePrimaryCloth,
            secondaryClothColor = effectiveSecondaryCloth,
            accentClothColor = effectiveAccentCloth
        )
        canvas.restore()

        // 4. Modular Head, 3/4 Turn Perspective, Eye-Contact Gaze, Dynamic Eyebrows & 4-Shape Lip-Sync
        val headY = shoulderY - 62f + speakNodY
        canvas.save()
        canvas.translate(sin(yawMag) * 5.5f, headY)
        canvas.rotate(pose.headTilt)
        if (attire == CharacterAttire.GHOST_SHEET) {
            drawGhostSheetDrape(canvas, shoulderY - headY, hipY - headY, timeSec)
        } else {
            drawHead(
                canvas = canvas,
                rig = rig,
                emotion = emotion,
                mouthShape = mouthShape,
                timeSec = timeSec,
                isReacting = isReacting,
                pupilGazeX = pose.pupilGazeX,
                blinkClosedOverride = poseOverride?.blinkClosed,
                isDeadpanCameraStare = isDeadpanCameraStare,
                isSpeaking = isSpeaking,
                isDramaticThudActive = isDramaticThudActive,
                isRecordScratchActive = isRecordScratchActive,
                yawMagRad = yawMag,
                lighting = lighting
            )
            // Add cozy muffler wrap right around neck/chin for WINTER_SWEATER_MUFFLER attire
            if (attire == CharacterAttire.WINTER_SWEATER_MUFFLER) {
                resetOpaqueFillPaint(Color.parseColor("#F59E0B"))
                canvas.drawRoundRect(RectF(-44f, 32f, 44f, 58f), 12f, 12f, fillPaint)
                resetOpaqueFillPaint(Color.parseColor("#B45309"))
                canvas.drawRect(-30f, 34f, -18f, 56f, fillPaint)
                canvas.drawRect(8f, 34f, 20f, 56f, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.6f)
                canvas.drawRoundRect(RectF(-44f, 32f, 44f, 58f), 12f, 12f, strokePaint)
            }
        }
        canvas.restore()

        // 5. Front Articulated Arm (rightArm) + Drop-Depth Layer Separation + Explicit Hand Prop ONLY
        drawArticulatedArm(
            canvas = canvas,
            shoulderX = 40f,
            shoulderY = shoulderY + 15f,
            upperAngleDeg = pose.rightArmAngle,
            elbowAngleDeg = pose.rightElbowAngle,
            sleeveColor = effectivePrimaryCloth,
            skinColor = rig.skinTone,
            handPropId = activeHandProp,
            handPose = rightHandPose,
            timeSec = timeSec,
            soundwaveActive = soundwaveActive,
            isFrontArm = true,
            lighting = lighting,
            sleeveCheckColor = sleeveCheckColor,
            hasBangles = showWristBangles
        )

        canvas.restore()
        fillPaint.alpha = 255
        fillPaint.shader = null
        fillPaint.colorFilter = null
        fillPaint.xfermode = null
        strokePaint.alpha = 255
        strokePaint.shader = null
        strokePaint.colorFilter = null
        strokePaint.xfermode = null
        canvas.restore()
    }

    /**
     * Draws a crisp bust portrait of a rigged character for asset cards & thumbnails.
     */
    fun drawCharacterPortrait(
        canvas: Canvas,
        rig: CharacterRig,
        cx: Float,
        cy: Float,
        scale: Float,
        emotion: Emotion = Emotion.DEADPAN,
        mouthShape: MouthShape = MouthShape.REST,
        timeSec: Float = 0f
    ) {
        fillPaint.alpha = 255
        fillPaint.shader = null
        fillPaint.colorFilter = null
        fillPaint.xfermode = null
        strokePaint.alpha = 255
        strokePaint.shader = null
        strokePaint.colorFilter = null
        strokePaint.xfermode = null
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        drawTorso(
            canvas = canvas,
            rig = rig,
            shoulderY = 44f,
            hipY = 104f,
            lighting = LightingMode.DAY,
            attire = CharacterAttire.DEFAULT,
            primaryClothColor = rig.primaryClothColor,
            secondaryClothColor = rig.secondaryClothColor,
            accentClothColor = rig.accentColor
        )
        drawHead(canvas, rig, emotion, mouthShape, timeSec, isReacting = false, pupilGazeX = 2.0f)
        fillPaint.alpha = 255
        fillPaint.shader = null
        strokePaint.alpha = 255
        strokePaint.shader = null
        canvas.restore()
    }

    private fun drawLeg(
        canvas: Canvas,
        x: Float,
        hipY: Float,
        angleDeg: Float,
        clothColor: Int,
        skinColor: Int,
        isSitting: Boolean
    ) {
        canvas.save()
        canvas.translate(x, hipY)

        if (isSitting) {
            // Articulated bent seated leg: thigh extends forward (+X) onto chair/charpai, shin drops straight down to ground!
            val thighLen = 58f
            val shinLen = 78f
            // Thigh
            resetOpaqueFillShader(
                LinearGradient(0f, -15f, thighLen, 16f, liftColor(clothColor, 0.16f), shadeColor(clothColor, 0.78f), Shader.TileMode.CLAMP)
            )
            canvas.drawRoundRect(RectF(-14f, -12f, thighLen + 10f, 18f), 12f, 12f, fillPaint)
            fillPaint.shader = null
            resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4.2f)
            canvas.drawRoundRect(RectF(-14f, -12f, thighLen + 10f, 18f), 12f, 12f, strokePaint)

            // Shin vertical down from knee
            resetOpaqueFillShader(
                LinearGradient(thighLen - 16f, 0f, thighLen + 16f, shinLen, liftColor(clothColor, 0.14f), shadeColor(clothColor, 0.76f), Shader.TileMode.CLAMP)
            )
            canvas.drawRoundRect(RectF(thighLen - 16f, -6f, thighLen + 16f, shinLen), 11f, 11f, fillPaint)
            fillPaint.shader = null
            resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4.2f)
            canvas.drawRoundRect(RectF(thighLen - 16f, -6f, thighLen + 16f, shinLen), 11f, 11f, strokePaint)

            // Seated foot / chappal
            resetOpaqueFillShader(
                LinearGradient(thighLen - 12f, shinLen - 8f, thighLen + 24f, shinLen + 14f, liftColor(skinColor, 0.14f), shadeColor(skinColor, 0.80f), Shader.TileMode.CLAMP)
            )
            canvas.drawOval(RectF(thighLen - 12f, shinLen - 8f, thighLen + 24f, shinLen + 14f), fillPaint)
            resetOpaqueFillPaint(Color.parseColor("#4A3525"))
            canvas.drawRoundRect(RectF(thighLen - 15f, shinLen + 4f, thighLen + 28f, shinLen + 18f), 6f, 6f, fillPaint)
            canvas.restore()
            return
        }

        canvas.rotate(angleDeg)

        val legLen = 132f
        resetOpaqueFillShader(
            LinearGradient(
                -17f, 0f, 17f, legLen,
                liftColor(clothColor, 0.14f),
                shadeColor(clothColor, 0.78f),
                Shader.TileMode.CLAMP
            )
        )
        canvas.drawRoundRect(RectF(-17f, 0f, 17f, legLen), 12f, 12f, fillPaint)
        fillPaint.shader = null
        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4.5f)
        canvas.drawRoundRect(RectF(-17f, 0f, 17f, legLen), 12f, 12f, strokePaint)

        // Foot / chappal with contact shade
        resetOpaqueFillShader(
            LinearGradient(-12f, legLen - 8f, 24f, legLen + 14f, liftColor(skinColor, 0.14f), shadeColor(skinColor, 0.80f), Shader.TileMode.CLAMP)
        )
        canvas.drawOval(RectF(-12f, legLen - 8f, 24f, legLen + 14f), fillPaint)
        resetOpaqueFillPaint(Color.parseColor("#4A3525"))
        canvas.drawRoundRect(RectF(-15f, legLen + 4f, 28f, legLen + 18f), 6f, 6f, fillPaint)
        canvas.restore()
    }

    private fun drawGhostSheetDrape(canvas: Canvas, relShoulderY: Float, relHipY: Float, timeSec: Float) {
        val wave = sin(timeSec * 3.8f) * 4f
        val sheetPath = Path().apply {
            moveTo(-58f, 20f)
            quadTo(-58f, -68f, 0f, -68f)
            quadTo(58f, -68f, 58f, 20f)
            lineTo(66f, relHipY + 62f)
            quadTo(44f, relHipY + 46f + wave, 22f, relHipY + 66f)
            quadTo(0f, relHipY + 48f - wave, -22f, relHipY + 66f)
            quadTo(-44f, relHipY + 46f + wave, -66f, relHipY + 62f)
            close()
        }
        resetOpaqueFillShader(
            LinearGradient(-56f, -64f, 58f, relHipY + 62f, Color.parseColor("#FFFFFF"), Color.parseColor("#DCE4F0"), Shader.TileMode.CLAMP)
        )
        canvas.drawPath(sheetPath, fillPaint)
        fillPaint.shader = null
        resetOpaqueStrokePaint(Color.parseColor("#334155"), 4.2f)
        canvas.drawPath(sheetPath, strokePaint)
        // Classic comedy oval eyeholes
        resetOpaqueFillPaint(Color.parseColor("#0F172A"))
        canvas.drawOval(RectF(-26f, -20f, -8f, 4f), fillPaint)
        canvas.drawOval(RectF(8f, -20f, 26f, 4f), fillPaint)
        // Subtle surprised ghost mouth hole
        canvas.drawOval(RectF(-8f, 16f, 8f, 34f), fillPaint)
    }

    private fun drawTorso(
        canvas: Canvas,
        rig: CharacterRig,
        shoulderY: Float,
        hipY: Float,
        lighting: LightingMode = LightingMode.DAY,
        attire: CharacterAttire = CharacterAttire.DEFAULT,
        primaryClothColor: Int = rig.primaryClothColor,
        secondaryClothColor: Int = rig.secondaryClothColor,
        accentClothColor: Int = rig.accentColor
    ) {
        val torsoRect = tmpRect.apply { set(-48f, shoulderY, 48f, hipY + 34f) }
        resetOpaqueFillShader(
            LinearGradient(
                -44f, shoulderY, 48f, hipY + 34f,
                intArrayOf(
                    liftColor(primaryClothColor, 0.24f),
                    primaryClothColor,
                    shadeColor(primaryClothColor, 0.76f)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        )
        canvas.drawRoundRect(torsoRect, 26f, 26f, fillPaint)
        fillPaint.shader = null

        // Subtle warm/cool lighting rim highlight along top-left shoulder & flank
        fillPaint.color = resolveRimHighlightColor(lighting, if (lighting == LightingMode.EVENING) 76 else 56)
        canvas.drawOval(RectF(-34f, shoulderY + 5f, 26f, shoulderY + 25f), fillPaint)
        strokePaint.color = resolveRimHighlightColor(lighting, if (lighting == LightingMode.NIGHT) 82 else 68)
        strokePaint.strokeWidth = 3.2f
        canvas.drawLine(-43f, shoulderY + 20f, -43f, hipY + 12f, strokePaint)

        // Subtle neck-collar AO depth under head/chin so head lifts off torso cleanly
        fillPaint.color = Color.argb(48, 18, 12, 10)
        canvas.drawOval(RectF(-25f, shoulderY - 1f, 25f, shoulderY + 18f), fillPaint)
        resetOpaqueFillPaint()

        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 5f)
        canvas.drawRoundRect(torsoRect, 26f, 26f, strokePaint)

        // Custom attire overrides take precedence when user picked one in Scene Editor!
        when (attire) {
            CharacterAttire.NEHRU_JACKET -> {
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawRoundRect(RectF(-44f, shoulderY + 6f, 44f, hipY + 12f), 18f, 18f, fillPaint)
                resetOpaqueFillPaint(Color.WHITE)
                canvas.drawRect(14f, shoulderY + 34f, 32f, shoulderY + 42f, fillPaint)
                fillPaint.color = Color.parseColor("#E2E8F0")
                for (i in 0..2) {
                    canvas.drawCircle(0f, shoulderY + 36f + i * 26f, 4.5f, fillPaint)
                }
                return
            }
            CharacterAttire.KURTA_PAJAMA -> {
                resetOpaqueStrokePaint(accentClothColor, 5f)
                canvas.drawLine(0f, shoulderY + 4f, 0f, shoulderY + 70f, strokePaint)
                resetOpaqueFillPaint(Color.parseColor("#FEF3C7"))
                for (i in 0..2) {
                    canvas.drawCircle(0f, shoulderY + 22f + i * 18f, 3.6f, fillPaint)
                }
                return
            }
            CharacterAttire.FORMAL_SHIRT -> {
                // Crisp collared formal shirt + front pocket + neat tie
                resetOpaqueFillPaint(Color.WHITE)
                val lCollar = Path().apply {
                    moveTo(-24f, shoulderY + 2f); lineTo(-4f, shoulderY + 26f); lineTo(-28f, shoulderY + 22f); close()
                }
                val rCollar = Path().apply {
                    moveTo(24f, shoulderY + 2f); lineTo(4f, shoulderY + 26f); lineTo(28f, shoulderY + 22f); close()
                }
                canvas.drawPath(lCollar, fillPaint)
                canvas.drawPath(rCollar, fillPaint)
                resetOpaqueFillPaint(accentClothColor)
                val tie = Path().apply {
                    moveTo(-6f, shoulderY + 16f); lineTo(6f, shoulderY + 16f)
                    lineTo(9f, hipY - 2f); lineTo(0f, hipY + 12f); lineTo(-9f, hipY - 2f); close()
                }
                canvas.drawPath(tie, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.8f)
                canvas.drawRect(14f, shoulderY + 38f, 34f, shoulderY + 58f, strokePaint)
                return
            }
            CharacterAttire.WINTER_SWEATER_MUFFLER -> {
                // Ribbed knit stripes + hanging muffler tail on chest
                resetOpaqueStrokePaint(Color.parseColor("#FCA5A5"), 4.5f)
                canvas.drawLine(-42f, shoulderY + 42f, 42f, shoulderY + 42f, strokePaint)
                canvas.drawLine(-42f, shoulderY + 62f, 42f, shoulderY + 62f, strokePaint)
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawRoundRect(RectF(14f, shoulderY + 2f, 34f, hipY + 18f), 6f, 6f, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.0f)
                canvas.drawRoundRect(RectF(14f, shoulderY + 2f, 34f, hipY + 18f), 6f, 6f, strokePaint)
                return
            }
            CharacterAttire.SAREE -> {
                val pallu = Path().apply {
                    moveTo(-44f, shoulderY + 6f)
                    lineTo(14f, shoulderY + 6f)
                    lineTo(48f, hipY + 26f)
                    lineTo(-10f, hipY + 26f)
                    close()
                }
                resetOpaqueFillPaint(secondaryClothColor)
                canvas.drawPath(pallu, fillPaint)
                resetOpaqueStrokePaint(accentClothColor, 6f)
                canvas.drawLine(-40f, shoulderY + 10f, 44f, hipY + 22f, strokePaint)
                return
            }
            CharacterAttire.GHOST_SHEET -> return
            CharacterAttire.DEFAULT -> Unit
        }

        when (rig.outfitStyle) {
            OutfitStyle.NEHRU_JACKET -> {
                // Crisp white kurta base collar under structured olive/black Nehru jacket
                resetOpaqueFillPaint(liftColor(primaryClothColor, 0.25f))
                canvas.drawRoundRect(RectF(-20f, shoulderY + 1f, 20f, shoulderY + 26f), 6f, 6f, fillPaint)
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawRoundRect(RectF(-44f, shoulderY + 10f, 44f, hipY + 18f), 18f, 18f, fillPaint)
                // Mandarin Nehru collar stand
                canvas.drawRoundRect(RectF(-22f, shoulderY + 1f, 22f, shoulderY + 15f), 5f, 5f, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.2f)
                canvas.drawRoundRect(RectF(-44f, shoulderY + 10f, 44f, hipY + 18f), 18f, 18f, strokePaint)
                // Crisp pocket square + jacket buttons
                resetOpaqueFillPaint(Color.WHITE)
                canvas.drawRect(14f, shoulderY + 34f, 32f, shoulderY + 42f, fillPaint)
                fillPaint.color = Color.parseColor("#CBD5E1")
                for (i in 0..2) {
                    canvas.drawCircle(0f, shoulderY + 36f + i * 26f, 4.2f, fillPaint)
                }
            }
            OutfitStyle.SAREE -> {
                if (rig.hasFloralPrint) {
                    // Bright pink/saffron printed saree motif dots & subtle saffron floral clusters
                    resetOpaqueFillPaint(Color.argb(175, Color.red(secondaryClothColor), Color.green(secondaryClothColor), Color.blue(secondaryClothColor)))
                    for (py in listOf(shoulderY + 36f, shoulderY + 72f, shoulderY + 108f)) {
                        for (px in listOf(-28f, -6f, 18f, 34f)) {
                            canvas.drawCircle(px, py, 3.8f, fillPaint)
                        }
                    }
                    resetOpaqueFillPaint(Color.argb(150, 255, 251, 235))
                    canvas.drawCircle(-16f, shoulderY + 54f, 3.0f, fillPaint)
                    canvas.drawCircle(24f, shoulderY + 90f, 3.0f, fillPaint)
                }
                val pallu = Path().apply {
                    moveTo(-44f, shoulderY + 6f)
                    lineTo(14f, shoulderY + 6f)
                    lineTo(48f, hipY + 26f)
                    lineTo(-10f, hipY + 26f)
                    close()
                }
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawPath(pallu, fillPaint)
                resetOpaqueStrokePaint(secondaryClothColor, 6.5f)
                canvas.drawLine(-40f, shoulderY + 10f, 44f, hipY + 22f, strokePaint)
                resetOpaqueStrokePaint(Color.argb(150, 255, 248, 220), 2.2f)
                canvas.drawLine(-34f, shoulderY + 13f, 40f, hipY + 24f, strokePaint)
            }
            OutfitStyle.KURTI_SALWAR -> {
                // Graceful maroon/red kurti with delicate white neckline border & floral print (Rinki Dubey)
                resetOpaqueStrokePaint(accentClothColor, 4.2f)
                val neckTrim = Path().apply {
                    moveTo(-16f, shoulderY + 4f)
                    lineTo(0f, shoulderY + 26f)
                    lineTo(16f, shoulderY + 4f)
                }
                canvas.drawPath(neckTrim, strokePaint)
                canvas.drawLine(0f, shoulderY + 26f, 0f, shoulderY + 54f, strokePaint)
                if (rig.hasFloralPrint) {
                    resetOpaqueFillPaint(Color.argb(215, 255, 250, 245))
                    val motifs = listOf(
                        -28f to shoulderY + 34f,
                        24f to shoulderY + 32f,
                        -18f to shoulderY + 66f,
                        22f to shoulderY + 70f,
                        -30f to shoulderY + 100f,
                        12f to shoulderY + 104f,
                        32f to shoulderY + 98f
                    )
                    for ((mx, my) in motifs) {
                        canvas.drawCircle(mx, my, 2.5f, fillPaint)
                        canvas.drawCircle(mx - 4f, my + 2.5f, 1.4f, fillPaint)
                        canvas.drawCircle(mx + 4f, my + 2.5f, 1.4f, fillPaint)
                    }
                }
                // Delicate white hem trim
                resetOpaqueStrokePaint(accentClothColor, 3.6f)
                canvas.drawLine(-40f, hipY + 24f, 40f, hipY + 24f, strokePaint)
            }
            OutfitStyle.SHIRT_PANTS -> {
                // Crisp checkered pattern (Sachiv Ji blue checks, Madhav brown checks)
                if (rig.hasCheckeredPattern) {
                    canvas.save()
                    val clipPath = Path().apply {
                        addRoundRect(RectF(-46f, shoulderY + 2f, 46f, hipY + 30f), 24f, 24f, Path.Direction.CW)
                    }
                    canvas.clipPath(clipPath)
                    resetOpaqueStrokePaint(Color.argb(120, Color.red(accentClothColor), Color.green(accentClothColor), Color.blue(accentClothColor)), 2.4f)
                    var gx = -38f
                    while (gx <= 38f) {
                        canvas.drawLine(gx, shoulderY + 2f, gx, hipY + 30f, strokePaint)
                        gx += 15f
                    }
                    var gy = shoulderY + 14f
                    while (gy <= hipY + 26f) {
                        canvas.drawLine(-46f, gy, 46f, gy, strokePaint)
                        gy += 15f
                    }
                    resetOpaqueStrokePaint(Color.argb(72, 255, 255, 255), 1.4f)
                    gx = -30.5f
                    while (gx <= 38f) {
                        canvas.drawLine(gx, shoulderY + 2f, gx, hipY + 30f, strokePaint)
                        gx += 15f
                    }
                    canvas.restore()
                }
                // Collared shirt V-collar flaps + placket + chest pocket
                val collarFill = liftColor(primaryClothColor, 0.24f)
                resetOpaqueFillPaint(collarFill)
                val lCollar = Path().apply {
                    moveTo(-22f, shoulderY + 1f); lineTo(-3f, shoulderY + 23f); lineTo(-27f, shoulderY + 18f); close()
                }
                val rCollar = Path().apply {
                    moveTo(22f, shoulderY + 1f); lineTo(3f, shoulderY + 23f); lineTo(27f, shoulderY + 18f); close()
                }
                canvas.drawPath(lCollar, fillPaint)
                canvas.drawPath(rCollar, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.4f)
                canvas.drawPath(lCollar, strokePaint)
                canvas.drawPath(rCollar, strokePaint)
                // Center button placket & buttons
                resetOpaqueStrokePaint(shadeColor(primaryClothColor, 0.65f), 3.0f)
                canvas.drawLine(0f, shoulderY + 20f, 0f, hipY + 12f, strokePaint)
                resetOpaqueFillPaint(Color.parseColor("#F8FAFC"))
                for (i in 0..2) {
                    canvas.drawCircle(0f, shoulderY + 34f + i * 24f, 3.0f, fillPaint)
                }
                // Shirt pocket
                resetOpaqueStrokePaint(shadeColor(primaryClothColor, 0.58f), 2.4f)
                canvas.drawRoundRect(RectF(14f, shoulderY + 34f, 34f, shoulderY + 54f), 3f, 3f, strokePaint)
            }
            OutfitStyle.VEST_GAMCHA -> {
                fillPaint.color = accentClothColor
                canvas.drawRoundRect(RectF(-38f, shoulderY - 2f, -10f, hipY + 18f), 8f, 8f, fillPaint)
            }
            OutfitStyle.KHAKI_UNIFORM -> {
                // Pointed khaki police collar + two chest pockets + red/gold SI shoulder epaulettes + leather Sam Browne belt
                val collarFill = liftColor(primaryClothColor, 0.16f)
                resetOpaqueFillPaint(collarFill)
                val lCollar = Path().apply {
                    moveTo(-22f, shoulderY + 1f); lineTo(-3f, shoulderY + 22f); lineTo(-27f, shoulderY + 17f); close()
                }
                val rCollar = Path().apply {
                    moveTo(22f, shoulderY + 1f); lineTo(3f, shoulderY + 22f); lineTo(27f, shoulderY + 17f); close()
                }
                canvas.drawPath(lCollar, fillPaint)
                canvas.drawPath(rCollar, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.4f)
                canvas.drawPath(lCollar, strokePaint)
                canvas.drawPath(rCollar, strokePaint)
                // Shoulder rank straps (SI stars + red/blue ribbon)
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawRoundRect(RectF(-40f, shoulderY + 2f, -20f, shoulderY + 11f), 3f, 3f, fillPaint)
                canvas.drawRoundRect(RectF(20f, shoulderY + 2f, 40f, shoulderY + 11f), 3f, 3f, fillPaint)
                resetOpaqueFillPaint(Color.parseColor("#F59E0B"))
                canvas.drawCircle(-30f, shoulderY + 6.5f, 3.2f, fillPaint)
                canvas.drawCircle(30f, shoulderY + 6.5f, 3.2f, fillPaint)
                // Chest pockets & brass badge
                resetOpaqueStrokePaint(Color.parseColor("#5C4D2E"), 2.5f)
                canvas.drawRoundRect(RectF(-34f, shoulderY + 32f, -12f, shoulderY + 54f), 3f, 3f, strokePaint)
                canvas.drawRoundRect(RectF(12f, shoulderY + 32f, 34f, shoulderY + 54f), 3f, 3f, strokePaint)
                resetOpaqueFillPaint(Color.parseColor("#F59E0B"))
                canvas.drawCircle(23f, shoulderY + 38f, 6.5f, fillPaint)
                // Police leather waist belt + brass buckle
                resetOpaqueFillPaint(Color.parseColor("#3B2818"))
                canvas.drawRect(-47f, hipY - 12f, 47f, hipY + 4f, fillPaint)
                resetOpaqueFillPaint(Color.parseColor("#F59E0B"))
                canvas.drawRect(-12f, hipY - 12f, 12f, hipY + 4f, fillPaint)
            }
            OutfitStyle.KURTA_PYJAMA, OutfitStyle.KURTA_DHOTI -> {
                // Collared kurta-shirt for Pradhan Ji vs classic kurta placket
                if (rig.hasShoulderGamchha) {
                    resetOpaqueFillPaint(liftColor(primaryClothColor, 0.20f))
                    val lCollar = Path().apply {
                        moveTo(-20f, shoulderY + 1f); lineTo(-2f, shoulderY + 20f); lineTo(-24f, shoulderY + 16f); close()
                    }
                    val rCollar = Path().apply {
                        moveTo(20f, shoulderY + 1f); lineTo(2f, shoulderY + 20f); lineTo(24f, shoulderY + 16f); close()
                    }
                    canvas.drawPath(lCollar, fillPaint)
                    canvas.drawPath(rCollar, fillPaint)
                    resetOpaqueStrokePaint(Color.parseColor("#5C5042"), 2.2f)
                    canvas.drawPath(lCollar, strokePaint)
                    canvas.drawPath(rCollar, strokePaint)
                }
                resetOpaqueStrokePaint(shadeColor(primaryClothColor, 0.68f), 4.5f)
                canvas.drawLine(0f, shoulderY + 4f, 0f, shoulderY + 64f, strokePaint)
                resetOpaqueFillPaint(Color.parseColor("#FAF6EE"))
                for (i in 0..2) {
                    canvas.drawCircle(0f, shoulderY + 22f + i * 16f, 3.0f, fillPaint)
                }
                if (rig.outfitStyle == OutfitStyle.KURTA_DHOTI) {
                    // Subtle dhoti waist border fold
                    resetOpaqueStrokePaint(shadeColor(secondaryClothColor, 0.72f), 3.4f)
                    canvas.drawLine(-44f, hipY + 12f, 44f, hipY + 12f, strokePaint)
                }
            }
        }

        // Striped Shoulder Gamchha (Pradhan Ji)
        if (rig.hasShoulderGamchha) {
            val gamchhaRect = RectF(-42f, shoulderY - 2f, -15f, hipY + 24f)
            resetOpaqueFillPaint(accentClothColor)
            canvas.drawRoundRect(gamchhaRect, 8f, 8f, fillPaint)
            // Classic striped gamchha bands (cream & marigold)
            resetOpaqueFillPaint(Color.parseColor("#FFF7ED"))
            canvas.drawRect(-35f, shoulderY + 2f, -29f, hipY + 22f, fillPaint)
            resetOpaqueFillPaint(Color.parseColor("#FACC15"))
            canvas.drawRect(-23f, shoulderY + 2f, -19f, hipY + 22f, fillPaint)
            resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.8f)
            canvas.drawRoundRect(gamchhaRect, 8f, 8f, strokePaint)
        }

        // Checkered Neck Gamchha (Banrakas) or Cozy Woven Neck Shawl (Prahlad Cha)
        if (rig.hasNeckGamchha) {
            if (rig.id.equals("prahlad_cha", ignoreCase = true) || rig.headgear == Headgear.MUFFLER) {
                // Warm woven neck shawl draped around collar and shoulders
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawRoundRect(RectF(-44f, shoulderY - 4f, 44f, shoulderY + 24f), 14f, 14f, fillPaint)
                canvas.drawRoundRect(RectF(-34f, shoulderY + 14f, -14f, shoulderY + 70f), 8f, 8f, fillPaint)
                canvas.drawRoundRect(RectF(14f, shoulderY + 14f, 34f, shoulderY + 62f), 8f, 8f, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#D6CFC0"), 3.0f)
                canvas.drawLine(-32f, shoulderY + 56f, -16f, shoulderY + 56f, strokePaint)
                canvas.drawLine(16f, shoulderY + 50f, 32f, shoulderY + 50f, strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.8f)
                canvas.drawRoundRect(RectF(-44f, shoulderY - 4f, 44f, shoulderY + 24f), 14f, 14f, strokePaint)
            } else {
                // Banrakas checkered red-white neck gamchha
                resetOpaqueFillPaint(accentClothColor)
                canvas.drawRoundRect(RectF(-36f, shoulderY - 3f, 36f, shoulderY + 22f), 12f, 12f, fillPaint)
                canvas.drawRoundRect(RectF(-26f, shoulderY + 12f, -8f, shoulderY + 68f), 6f, 6f, fillPaint)
                canvas.drawRoundRect(RectF(8f, shoulderY + 12f, 26f, shoulderY + 58f), 6f, 6f, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#FEF2F2"), 2.4f)
                for (sy in listOf(shoulderY + 4f, shoulderY + 14f, shoulderY + 28f, shoulderY + 42f, shoulderY + 54f)) {
                    if (sy <= shoulderY + 20f) canvas.drawLine(-32f, sy, 32f, sy, strokePaint)
                    else {
                        canvas.drawLine(-24f, sy, -10f, sy, strokePaint)
                        if (sy <= shoulderY + 52f) canvas.drawLine(10f, sy, 24f, sy, strokePaint)
                    }
                }
                canvas.drawLine(-17f, shoulderY + 12f, -17f, shoulderY + 66f, strokePaint)
                canvas.drawLine(17f, shoulderY + 12f, 17f, shoulderY + 56f, strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.6f)
                canvas.drawRoundRect(RectF(-36f, shoulderY - 3f, 36f, shoulderY + 22f), 12f, 12f, strokePaint)
            }
        }
    }

    /**
     * Articulated 2-segment arm (shoulder -> upper arm -> elbow pivot -> forearm -> expressive articulated hand + explicit handProp).
     */
    private fun drawArticulatedArm(
        canvas: Canvas,
        shoulderX: Float,
        shoulderY: Float,
        upperAngleDeg: Float,
        elbowAngleDeg: Float,
        sleeveColor: Int,
        skinColor: Int,
        handPropId: String?,
        handPose: HandPose,
        timeSec: Float,
        soundwaveActive: Boolean,
        isFrontArm: Boolean = false,
        lighting: LightingMode = LightingMode.DAY,
        sleeveCheckColor: Int? = null,
        hasBangles: Boolean = false
    ) {
        // Subtle 2.5D drop-depth shadow under the front gesturing arm so it separates cleanly from torso during OTS/Drone orbits
        if (isFrontArm) {
            canvas.save()
            canvas.translate(shoulderX - 5f, shoulderY + 6f)
            canvas.rotate(upperAngleDeg)
            fillPaint.shader = null
            fillPaint.color = Color.argb(42, 14, 10, 18)
            tmpRect.set(-13f, -6f, 13f, 62f)
            canvas.drawRoundRect(tmpRect, 11f, 11f, fillPaint)
            canvas.translate(0f, 56f)
            canvas.rotate(elbowAngleDeg)
            tmpRect.set(-10.5f, -4f, 10.5f, 54f)
            canvas.drawRoundRect(tmpRect, 9f, 9f, fillPaint)
            canvas.drawCircle(0f, 58f, 12.5f, fillPaint)
            canvas.restore()
        }

        canvas.save()
        canvas.translate(shoulderX, shoulderY)
        canvas.rotate(upperAngleDeg)

        // Upper arm sleeve — FORCE 100% solid opaque alpha=255 fill BEFORE stroke!
        resetOpaqueFillShader(
            LinearGradient(-13f, -8f, 13f, 62f, liftColor(sleeveColor, 0.20f), shadeColor(sleeveColor, 0.78f), Shader.TileMode.CLAMP)
        )
        tmpRect.set(-13f, -8f, 13f, 62f)
        canvas.drawRoundRect(tmpRect, 11f, 11f, fillPaint)
        fillPaint.shader = null
        if (sleeveCheckColor != null) {
            resetOpaqueStrokePaint(Color.argb(115, Color.red(sleeveCheckColor), Color.green(sleeveCheckColor), Color.blue(sleeveCheckColor)), 2.0f)
            canvas.drawLine(-4f, -4f, -4f, 58f, strokePaint)
            canvas.drawLine(4f, -4f, 4f, 58f, strokePaint)
            for (cy in listOf(8f, 24f, 40f)) {
                canvas.drawLine(-11f, cy, 11f, cy, strokePaint)
            }
        }
        if (isFrontArm) {
            strokePaint.shader = null
            strokePaint.color = resolveRimHighlightColor(lighting, if (lighting == LightingMode.NIGHT) 84 else 68)
            strokePaint.strokeWidth = 2.4f
            canvas.drawLine(-9.5f, 0f, -9.5f, 50f, strokePaint)
        }
        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4.2f)
        canvas.drawRoundRect(tmpRect, 11f, 11f, strokePaint)

        // Elbow pivot -> articulated forearm + expressive hand (100% solid opaque fill BEFORE stroke!)
        canvas.translate(0f, 56f)
        canvas.rotate(elbowAngleDeg)

        resetOpaqueFillShader(
            LinearGradient(-10.5f, -4f, 10.5f, 54f, liftColor(skinColor, 0.16f), shadeColor(skinColor, 0.82f), Shader.TileMode.CLAMP)
        )
        tmpRect.set(-10.5f, -4f, 10.5f, 54f)
        canvas.drawRoundRect(tmpRect, 9f, 9f, fillPaint)
        fillPaint.shader = null
        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.8f)
        canvas.drawRoundRect(tmpRect, 9f, 9f, strokePaint)

        // Gold wrist bangles (Manju Devi / Kranti Devi)
        if (hasBangles) {
            resetOpaqueFillPaint(Color.parseColor("#F59E0B"))
            canvas.drawRoundRect(RectF(-12.5f, 34f, 12.5f, 40f), 3f, 3f, fillPaint)
            resetOpaqueFillPaint(Color.parseColor("#FDE047"))
            canvas.drawRoundRect(RectF(-12.5f, 41f, 12.5f, 46f), 3f, 3f, fillPaint)
            resetOpaqueStrokePaint(Color.parseColor("#92400E"), 1.6f)
            canvas.drawLine(-12f, 39.5f, 12f, 39.5f, strokePaint)
            canvas.drawLine(-12f, 45.5f, 12f, 45.5f, strokePaint)
        }

        // Expressive articulated hand (distinct open palm, pointing index finger, angry fist, or relaxed/prop grip!)
        drawExpressiveHand(canvas, skinColor, handPose)

        // Explicit hand prop ONLY (never auto-spawned!)
        if (handPropId != null) {
            canvas.save()
            canvas.translate(8f, 58f)
            drawHandProp(canvas, handPropId, timeSec, soundwaveActive)
            canvas.restore()
        }

        canvas.restore()
    }

    private fun drawExpressiveHand(canvas: Canvas, skinColor: Int, pose: HandPose) {
        val litSkin = liftColor(skinColor, 0.18f)
        val shadedSkin = shadeColor(skinColor, 0.82f)
        val outlineCol = Color.parseColor("#1D1A26")

        when (pose) {
            HandPose.POINTING_FINGER -> {
                // Palm + extended index finger pointing forward/down along forearm axis — FILL BEFORE STROKE, alpha=255!
                resetOpaqueFillShader(RadialGradient(-3f, 54f, 15f, litSkin, shadedSkin, Shader.TileMode.CLAMP))
                canvas.drawRoundRect(RectF(-11f, 47f, 11f, 66f), 8f, 8f, fillPaint)
                canvas.drawRoundRect(RectF(-4f, 60f, 5f, 81f), 4.2f, 4.2f, fillPaint)
                canvas.drawRoundRect(RectF(6f, 50f, 16f, 61f), 4f, 4f, fillPaint)
                fillPaint.shader = null
                resetOpaqueStrokePaint(outlineCol, 3.2f)
                canvas.drawRoundRect(RectF(-11f, 47f, 11f, 66f), 8f, 8f, strokePaint)
                canvas.drawRoundRect(RectF(-4f, 60f, 5f, 81f), 4.2f, 4.2f, strokePaint)
            }
            HandPose.FIST -> {
                // Clenched angry fist with distinct knuckle ridges — FILL BEFORE STROKE, alpha=255!
                resetOpaqueFillShader(RadialGradient(-3f, 54f, 16f, litSkin, shadedSkin, Shader.TileMode.CLAMP))
                canvas.drawRoundRect(RectF(-14f, 48f, 14f, 70f), 9f, 9f, fillPaint)
                fillPaint.shader = null
                resetOpaqueStrokePaint(outlineCol, 3.6f)
                canvas.drawRoundRect(RectF(-14f, 48f, 14f, 70f), 9f, 9f, strokePaint)
                strokePaint.strokeWidth = 2.4f
                canvas.drawLine(-7f, 56f, -7f, 67f, strokePaint)
                canvas.drawLine(0f, 56f, 0f, 68f, strokePaint)
                canvas.drawLine(7f, 56f, 7f, 67f, strokePaint)
            }
            HandPose.OPEN_PALM, HandPose.EAR_COVER, HandPose.FACEPALM -> {
                // Expressive open conversational palm with spread thumb & fingers — FILL BEFORE STROKE, alpha=255!
                resetOpaqueFillShader(RadialGradient(-3f, 54f, 17f, litSkin, shadedSkin, Shader.TileMode.CLAMP))
                canvas.drawOval(RectF(-12f, 47f, 12f, 67f), fillPaint)
                canvas.drawRoundRect(RectF(-11f, 60f, -5f, 74f), 3f, 3f, fillPaint)
                canvas.drawRoundRect(RectF(-4f, 62f, 2f, 77f), 3f, 3f, fillPaint)
                canvas.drawRoundRect(RectF(3f, 61f, 9f, 75f), 3f, 3f, fillPaint)
                canvas.drawRoundRect(RectF(8f, 50f, 18f, 60f), 3.8f, 3.8f, fillPaint)
                fillPaint.shader = null
                resetOpaqueStrokePaint(outlineCol, 2.8f)
                canvas.drawOval(RectF(-12f, 47f, 12f, 67f), strokePaint)
                strokePaint.strokeWidth = 2.2f
                canvas.drawRoundRect(RectF(-11f, 60f, -5f, 74f), 3f, 3f, strokePaint)
                canvas.drawRoundRect(RectF(-4f, 62f, 2f, 77f), 3f, 3f, strokePaint)
                canvas.drawRoundRect(RectF(3f, 61f, 9f, 75f), 3f, 3f, strokePaint)
                canvas.drawRoundRect(RectF(8f, 50f, 18f, 60f), 3.8f, 3.8f, strokePaint)
            }
            HandPose.PROP_HOLD, HandPose.RELAXED_WAIST -> {
                resetOpaqueFillShader(RadialGradient(-4f, 54f, 16f, litSkin, shadedSkin, Shader.TileMode.CLAMP))
                canvas.drawCircle(0f, 58f, 13.5f, fillPaint)
                fillPaint.shader = null
                resetOpaqueStrokePaint(outlineCol, 3.5f)
                canvas.drawCircle(0f, 58f, 13.5f, strokePaint)
            }
        }
    }

    private fun drawHead(
        canvas: Canvas,
        rig: CharacterRig,
        emotion: Emotion,
        mouthShape: MouthShape,
        timeSec: Float,
        isReacting: Boolean,
        pupilGazeX: Float,
        blinkClosedOverride: Boolean? = null,
        isDeadpanCameraStare: Boolean = false,
        isSpeaking: Boolean = false,
        isDramaticThudActive: Boolean = false,
        isRecordScratchActive: Boolean = false,
        yawMagRad: Float = 0f,
        lighting: LightingMode = LightingMode.DAY
    ) {
        val featureTurnShiftX = sin(yawMagRad.coerceIn(0f, 0.72f)) * 9.5f

        // Long dark open back hair behind neck & shoulders (Rinki Dubey)
        if (rig.hairStyle == HairStyle.LONG_OPEN) {
            resetOpaqueFillShader(
                LinearGradient(
                    -58f, -52f, 58f, 118f,
                    liftColor(rig.hairColor, 0.14f),
                    shadeColor(rig.hairColor, 0.72f),
                    Shader.TileMode.CLAMP
                )
            )
            val backHair = Path().apply {
                moveTo(-58f, -12f)
                quadTo(-66f, 44f, -60f, 114f)
                quadTo(-32f, 124f, 0f, 116f)
                quadTo(32f, 124f, 60f, 114f)
                quadTo(66f, 44f, 58f, -12f)
                quadTo(0f, -66f, -58f, -12f)
                close()
            }
            canvas.drawPath(backHair, fillPaint)
            fillPaint.shader = null
            resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.6f)
            canvas.drawPath(backHair, strokePaint)
            // Soft hair gloss highlights
            resetOpaqueStrokePaint(liftColor(rig.hairColor, 0.34f), 2.4f)
            canvas.drawLine(-42f, 20f, -45f, 92f, strokePaint)
            canvas.drawLine(42f, 20f, 45f, 92f, strokePaint)
        }

        // Neck + volumetric chin cast shadow
        resetOpaqueFillShader(
            LinearGradient(0f, 38f, 0f, 66f, shadeColor(rig.skinTone, 0.68f), rig.skinTone, Shader.TileMode.CLAMP)
        )
        canvas.drawRect(-16f, 38f, 16f, 66f, fillPaint)
        fillPaint.shader = null

        // Ears with inner depth tint (far ear recedes slightly on 3/4 partner turn!)
        resetOpaqueFillPaint(shadeColor(rig.skinTone, 0.90f))
        val leftEarX = -52f + featureTurnShiftX * 0.2f
        canvas.drawCircle(leftEarX, 0f, 12f, fillPaint)
        val rightEarX = if (yawMagRad < 0.32f) 52f - featureTurnShiftX * 0.45f else 50f - featureTurnShiftX * 0.5f
        val rightEarR = if (yawMagRad < 0.32f) (12f - yawMagRad * 8f).coerceAtLeast(7f) else 8.5f
        canvas.drawCircle(rightEarX, 0f, rightEarR, fillPaint)

        // Small stud + pearl/gold drop earrings (Rinki Dubey)
        if (rig.hasEarrings) {
            resetOpaqueFillPaint(Color.parseColor("#FACC15"))
            canvas.drawCircle(leftEarX - 1f, 11f, 3.8f, fillPaint)
            canvas.drawCircle(rightEarX + 1f, 11f, (rightEarR / 12f) * 3.8f, fillPaint)
            resetOpaqueFillPaint(Color.parseColor("#FFFBEB"))
            canvas.drawCircle(leftEarX - 1f, 16.5f, 3.0f, fillPaint)
            canvas.drawCircle(rightEarX + 1f, 16.5f, (rightEarR / 12f) * 3.0f, fillPaint)
            resetOpaqueStrokePaint(Color.parseColor("#92400E"), 1.3f)
            canvas.drawCircle(leftEarX - 1f, 11f, 3.8f, strokePaint)
            canvas.drawCircle(leftEarX - 1f, 16.5f, 3.0f, strokePaint)
        }

        // Head base oval with 2.5D radial top-left key light & warm/cool lighting rim highlight
        val headRect = RectF(-52f, -60f, 52f, 52f)
        resetOpaqueFillShader(
            RadialGradient(
                -16f, -26f, 78f,
                intArrayOf(
                    liftColor(rig.skinTone, 0.24f),
                    rig.skinTone,
                    shadeColor(rig.skinTone, 0.80f)
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        )
        canvas.drawOval(headRect, fillPaint)
        fillPaint.shader = null
        // Warm/cool top-left key-rim highlight synced to scene lighting
        fillPaint.color = resolveRimHighlightColor(lighting, if (lighting == LightingMode.EVENING) 64 else 48)
        canvas.drawOval(RectF(-34f, -52f, 18f, -32f), fillPaint)

        // Expressive cheek flush & raised cheerful cheeks on HAPPY/LAUGH, intense flush on ANGRY
        if (emotion == Emotion.LAUGH) {
            fillPaint.color = Color.argb(105, 242, 114, 114)
            tmpRect.set(-40f + featureTurnShiftX * 0.6f, 1f, -14f + featureTurnShiftX * 0.6f, 18f)
            canvas.drawOval(tmpRect, fillPaint)
            tmpRect.set(19f + featureTurnShiftX * 0.4f, 1f, 45f + featureTurnShiftX * 0.4f, 18f)
            canvas.drawOval(tmpRect, fillPaint)
            // Raised cheerful cheek-lift highlight curves under eyes
            strokePaint.color = shadeColor(rig.skinTone, 0.72f)
            strokePaint.strokeWidth = 2.6f
            tmpRect.set(-34f + featureTurnShiftX * 0.6f, 0f, -14f + featureTurnShiftX * 0.6f, 12f)
            canvas.drawArc(tmpRect, 200f, 140f, false, strokePaint)
            tmpRect.set(18f + featureTurnShiftX * 0.4f, 0f, 38f + featureTurnShiftX * 0.4f, 12f)
            canvas.drawArc(tmpRect, 200f, 140f, false, strokePaint)
        } else if (emotion == Emotion.ANGRY) {
            fillPaint.color = Color.argb(105, 220, 38, 38)
            tmpRect.set(-41f + featureTurnShiftX * 0.6f, 1f, -15f + featureTurnShiftX * 0.6f, 17f)
            canvas.drawOval(tmpRect, fillPaint)
            tmpRect.set(19f + featureTurnShiftX * 0.4f, 1f, 45f + featureTurnShiftX * 0.4f, 17f)
            canvas.drawOval(tmpRect, fillPaint)
            // Subtle angry forehead heat tint
            fillPaint.color = Color.argb(52, 220, 38, 38)
            tmpRect.set(-34f, -52f, 36f, -26f)
            canvas.drawOval(tmpRect, fillPaint)
        }
        resetOpaqueFillPaint()

        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 5f)
        canvas.drawOval(headRect, strokePaint)

        drawHair(canvas, rig)
        drawHeadgear(canvas, rig)

        // Smooth deterministic per-character blink cadence:
        // - DEADPAN: tiny slow blink every ~5.4s (even on punchline reaction cuts for authentic Sachiv Ji timing!)
        // - SHOCKED: wide-open unblinking stare
        val microSpec = resolveMicroExpressionSpec(emotion)
        val autoBlinkClose = if (emotion == Emotion.DEADPAN) {
            val seedOffset = (abs(rig.id.hashCode()) % 100) * 0.047f
            val cyclePos = ((timeSec + seedOffset) % microSpec.blinkPeriodSec)
            if (cyclePos < 0.18f) sin((cyclePos / 0.18f) * PI.toFloat()).coerceIn(0f, 0.85f) else 0f
        } else {
            computeBlinkCloseAmount(rig.id, timeSec)
        }
        val blinkCloseAmount = if (isDeadpanCameraStare || emotion == Emotion.SHOCKED) {
            0f
        } else {
            when (blinkClosedOverride) {
                true -> 1f
                false -> 0f
                null -> autoBlinkClose
            }
        }
        // Shift eyes, brows, nose, mustache & mouth subtly toward local +X for crisp 3/4 turn toward partner!
        canvas.save()
        canvas.translate(featureTurnShiftX, 0f)
        drawEyesAndBrows(canvas, rig, emotion, blinkCloseAmount, isReacting, timeSec, pupilGazeX)

        // Anime Reaction Overlay 1: Red anger-cross vein mark + animated steam puffs on ANGRY or dramatic_thud
        if (emotion == Emotion.ANGRY || isDramaticThudActive) {
            drawAngerReactionOverlay(canvas, timeSec)
        }

        // Anime Reaction Overlay 2: Animated glossy blue forehead sweat-drop on SHOCKED or record_scratch
        if (emotion == Emotion.SHOCKED || isRecordScratchActive) {
            val dropCycle = (timeSec * 2.4f) % 1.0f
            val dropY = -39f + dropCycle * 30f
            val dropAlpha = ((1f - dropCycle * 0.58f) * 238f).toInt().coerceIn(75, 240)
            fillPaint.color = Color.argb(dropAlpha, 56, 189, 248)
            val dropPath = Path().apply {
                moveTo(-40f, dropY - 10f)
                quadTo(-32f, dropY + 2f, -40f, dropY + 8f)
                quadTo(-48f, dropY + 2f, -40f, dropY - 10f)
                close()
            }
            canvas.drawPath(dropPath, fillPaint)
            strokePaint.color = Color.argb(dropAlpha, 3, 105, 161)
            strokePaint.strokeWidth = 2.0f
            canvas.drawPath(dropPath, strokePaint)
            // Specular glossy highlight dot on the sweat drop
            fillPaint.color = Color.argb(dropAlpha, 240, 249, 255)
            canvas.drawCircle(-42f, dropY - 1f, 2.3f, fillPaint)
        }

        // Signature Dark Aviator Sunglasses (MLA Chandrakishore) vs Round Glasses (Sachiv Ji)
        if (rig.hasSunglasses) {
            val leftLens = Path().apply {
                moveTo(-36f, -19f)
                quadTo(-19f, -22f, -3f, -16f)
                quadTo(-2f, 2f, -17f, 4f)
                quadTo(-34f, 4f, -36f, -19f)
                close()
            }
            val rightLens = Path().apply {
                moveTo(3f, -16f)
                quadTo(19f, -22f, 37f, -19f)
                quadTo(36f, 4f, 19f, 4f)
                quadTo(4f, 2f, 3f, -16f)
                close()
            }
            resetOpaqueFillShader(
                LinearGradient(-34f, -20f, 34f, 4f, Color.parseColor("#0F172A"), Color.parseColor("#1E293B"), Shader.TileMode.CLAMP)
            )
            canvas.drawPath(leftLens, fillPaint)
            canvas.drawPath(rightLens, fillPaint)
            fillPaint.shader = null
            // Crisp diagonal aviator glass reflection glint
            resetOpaqueStrokePaint(Color.argb(115, 226, 232, 240), 2.4f)
            canvas.drawLine(-28f, -14f, -16f, -3f, strokePaint)
            canvas.drawLine(11f, -14f, 23f, -3f, strokePaint)
            // Sleek metallic gold-gunmetal double aviator bridge & rim
            resetOpaqueStrokePaint(Color.parseColor("#D4AF37"), 3.0f)
            canvas.drawPath(leftLens, strokePaint)
            canvas.drawPath(rightLens, strokePaint)
            canvas.drawLine(-4f, -18f, 4f, -18f, strokePaint)
            canvas.drawLine(-3f, -14f, 3f, -14f, strokePaint)
            resetOpaqueFillPaint()
        } else if (rig.hasGlasses) {
            resetOpaqueStrokePaint(Color.parseColor("#1E293B"), 3.6f)
            canvas.drawCircle(-19f, -10f, 15.5f, strokePaint)
            canvas.drawCircle(21f, -10f, 15.5f, strokePaint)
            canvas.drawLine(-3.5f, -11f, 5.5f, -11f, strokePaint)
            canvas.drawLine(-36f, -11f, -34.5f, -11f, strokePaint)
            canvas.drawLine(36.5f, -11f, 39f, -11f, strokePaint)
            // Subtle lens highlight
            resetOpaqueStrokePaint(Color.argb(120, 255, 255, 255), 1.8f)
            canvas.drawArc(RectF(-29f, -20f, -9f, 0f), 205f, 65f, false, strokePaint)
            canvas.drawArc(RectF(11f, -20f, 31f, 0f), 205f, 65f, false, strokePaint)
        }

        // Bindi for married female village characters (Manju Devi prominent red; Kranti Devi sharp crimson; skip on Rinki)
        val showBindi = (rig.isFemale && rig.outfitStyle != OutfitStyle.KURTI_SALWAR && !rig.id.equals("rinki_ji", ignoreCase = true)) || rig.hasSharpBindi
        if (showBindi) {
            if (rig.hasSharpBindi) {
                resetOpaqueFillPaint(Color.parseColor("#B91C1C"))
                val sharpBindi = Path().apply {
                    moveTo(2f, -36f)
                    lineTo(5.8f, -26f)
                    lineTo(2f, -20f)
                    lineTo(-1.8f, -26f)
                    close()
                }
                canvas.drawPath(sharpBindi, fillPaint)
            } else {
                resetOpaqueFillPaint(Color.parseColor("#DC2626"))
                canvas.drawCircle(2f, -27f, 6.2f, fillPaint)
                resetOpaqueFillPaint(Color.argb(145, 254, 202, 202))
                canvas.drawCircle(0.6f, -28.6f, 1.5f, fillPaint)
            }
            resetOpaqueFillPaint()
        }

        // Nose
        resetOpaqueStrokePaint(Color.parseColor("#7D4E32"), 3.5f)
        canvas.drawLine(3f, -4f, 8f, 10f, strokePaint)

        // 6-Shape Lip-Sync Mouth (expressive per emotion + subtle character signature resting look)
        drawLipSyncMouth(canvas, mouthShape, emotion, isSpeaking, rig)

        drawMustache(canvas, rig)
        canvas.restore()
    }

    private fun drawHair(canvas: Canvas, rig: CharacterRig) {
        resetOpaqueFillPaint(rig.hairColor)
        when (rig.hairStyle) {
            HairStyle.BALDING_SIDE -> {
                canvas.drawArc(RectF(-55f, -35f, -35f, 8f), 90f, 180f, true, fillPaint)
                canvas.drawArc(RectF(35f, -35f, 55f, 8f), 270f, 180f, true, fillPaint)
            }
            HairStyle.RECEDING -> {
                // Slightly receded hairline at both temples (Banrakas) with distinct M-widow's peak crown
                val recedingCrown = Path().apply {
                    moveTo(-53f, -14f)
                    quadTo(-54f, -46f, -36f, -55f)
                    quadTo(-20f, -42f, 0f, -46f)
                    quadTo(22f, -40f, 38f, -54f)
                    quadTo(54f, -44f, 53f, -14f)
                    quadTo(50f, -66f, 0f, -68f)
                    quadTo(-50f, -66f, -53f, -14f)
                    close()
                }
                canvas.drawPath(recedingCrown, fillPaint)
                canvas.drawArc(RectF(-55f, -30f, -39f, 4f), 90f, 180f, true, fillPaint)
                canvas.drawArc(RectF(39f, -30f, 55f, 4f), 270f, 180f, true, fillPaint)
            }
            HairStyle.BUN_SAREE -> {
                canvas.drawArc(RectF(-53f, -64f, 53f, -6f), 180f, 180f, true, fillPaint)
                canvas.drawCircle(-48f, -22f, 20f, fillPaint)
            }
            HairStyle.LONG_OPEN -> {
                // Neat center/slightly-side parted crown hair + temple locks framing face (Rinki Dubey)
                val topCrown = Path().apply {
                    moveTo(-54f, -8f)
                    quadTo(-56f, -64f, 0f, -66f)
                    quadTo(56f, -64f, 54f, -8f)
                    quadTo(44f, -28f, 30f, -38f)
                    quadTo(10f, -42f, -2f, -50f)
                    quadTo(-16f, -40f, -34f, -36f)
                    quadTo(-46f, -26f, -54f, -8f)
                    close()
                }
                canvas.drawPath(topCrown, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#E5B082"), 2.2f)
                canvas.drawLine(-2f, -62f, -2f, -48f, strokePaint)
            }
            HairStyle.SPIKY_YOUTH -> {
                val spikes = Path().apply {
                    moveTo(-48f, -30f)
                    lineTo(-34f, -72f)
                    lineTo(-14f, -52f)
                    lineTo(4f, -76f)
                    lineTo(22f, -52f)
                    lineTo(42f, -68f)
                    lineTo(48f, -28f)
                    close()
                }
                canvas.drawPath(spikes, fillPaint)
            }
            HairStyle.FULL_CURLY -> {
                for (dx in listOf(-36f, -18f, 0f, 18f, 36f)) {
                    canvas.drawCircle(dx, -52f, 20f, fillPaint)
                }
            }
            HairStyle.SHORT_PARTED -> {
                // Neat side-parted crown with realistic contour & optional salt-and-pepper grey streaks (Pradhan Ji)
                val parted = Path().apply {
                    moveTo(-53f, -14f)
                    quadTo(-54f, -66f, 2f, -67f)
                    quadTo(54f, -65f, 53f, -14f)
                    quadTo(46f, -36f, 28f, -40f)
                    lineTo(14f, -47f)
                    lineTo(10f, -38f)
                    quadTo(-26f, -36f, -53f, -14f)
                    close()
                }
                canvas.drawPath(parted, fillPaint)
                if (rig.hasGreyStreaks) {
                    resetOpaqueStrokePaint(Color.parseColor("#CBD5E1"), 3.6f)
                    canvas.drawLine(-48f, -26f, -36f, -44f, strokePaint)
                    canvas.drawLine(-42f, -16f, -34f, -34f, strokePaint)
                    canvas.drawLine(48f, -26f, 36f, -44f, strokePaint)
                    canvas.drawLine(-14f, -58f, 4f, -55f, strokePaint)
                }
            }
            HairStyle.GREY_ELDER, HairStyle.SLICK_BACK -> {
                canvas.drawArc(RectF(-54f, -65f, 54f, -12f), 180f, 180f, true, fillPaint)
                if (rig.hairStyle == HairStyle.GREY_ELDER || rig.hasGreyStreaks) {
                    resetOpaqueStrokePaint(Color.parseColor("#E2E8F0"), 3.4f)
                    canvas.drawLine(-44f, -28f, -30f, -48f, strokePaint)
                    canvas.drawLine(44f, -28f, 30f, -48f, strokePaint)
                    canvas.drawLine(-10f, -56f, 12f, -56f, strokePaint)
                }
            }
        }
        resetOpaqueFillPaint()
    }

    private fun drawHeadgear(canvas: Canvas, rig: CharacterRig) {
        when (rig.headgear) {
            Headgear.PAGDI_TURBAN -> {
                resetOpaqueFillPaint(rig.accentColor)
                canvas.drawOval(RectF(-60f, -86f, 60f, -32f), fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4.5f)
                canvas.drawOval(RectF(-60f, -86f, 60f, -32f), strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#FDE68A"), 4f)
                canvas.drawLine(-42f, -44f, 44f, -74f, strokePaint)
                canvas.drawLine(-44f, -66f, 42f, -42f, strokePaint)
            }
            Headgear.GANDHI_TOPI -> {
                val topi = Path().apply {
                    moveTo(-48f, -40f)
                    lineTo(-30f, -82f)
                    lineTo(36f, -78f)
                    lineTo(50f, -40f)
                    close()
                }
                resetOpaqueFillPaint(Color.parseColor("#F7F5EE"))
                canvas.drawPath(topi, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4f)
                canvas.drawPath(topi, strokePaint)
            }
            Headgear.POLICE_CAP -> {
                // Crisp khaki peaked police cap with dark navy band, glossy black visor, and gold SI emblem
                val crown = Path().apply {
                    moveTo(-54f, -52f)
                    lineTo(-62f, -78f)
                    quadTo(0f, -88f, 62f, -78f)
                    lineTo(54f, -52f)
                    close()
                }
                resetOpaqueFillShader(
                    LinearGradient(-56f, -84f, 56f, -52f, Color.parseColor("#BFA56E"), Color.parseColor("#8D784B"), Shader.TileMode.CLAMP)
                )
                canvas.drawPath(crown, fillPaint)
                fillPaint.shader = null
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.4f)
                canvas.drawPath(crown, strokePaint)
                // Dark band
                resetOpaqueFillPaint(Color.parseColor("#1E293B"))
                canvas.drawRoundRect(RectF(-55f, -56f, 55f, -43f), 5f, 5f, fillPaint)
                // Glossy black peaked visor
                val visor = Path().apply {
                    moveTo(-46f, -44f)
                    lineTo(66f, -44f)
                    quadTo(62f, -30f, 18f, -34f)
                    quadTo(-30f, -36f, -46f, -44f)
                    close()
                }
                resetOpaqueFillPaint(Color.parseColor("#0F172A"))
                canvas.drawPath(visor, fillPaint)
                resetOpaqueStrokePaint(Color.argb(120, 226, 232, 240), 1.8f)
                canvas.drawLine(14f, -41f, 52f, -39f, strokePaint)
                // Gold police crest badge
                resetOpaqueFillPaint(Color.parseColor("#FACC15"))
                canvas.drawCircle(4f, -64f, 7.5f, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#92400E"), 1.8f)
                canvas.drawCircle(4f, -64f, 7.5f, strokePaint)
            }
            Headgear.SAREE_PALLU -> {
                // Graceful saree pallu draped over head + framing sides & forehead border trim (Manju Devi / Kranti Devi)
                resetOpaqueStrokePaint(shadeColor(rig.primaryClothColor, 0.90f), 17f)
                canvas.drawArc(RectF(-57f, -66f, 57f, 54f), 146f, 248f, false, strokePaint)
                resetOpaqueStrokePaint(rig.secondaryClothColor, 5.2f)
                canvas.drawArc(RectF(-52f, -60f, 52f, 44f), 160f, 220f, false, strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.8f)
                canvas.drawArc(RectF(-65f, -74f, 65f, 58f), 152f, 236f, false, strokePaint)
            }
            Headgear.GAMCHA_HEAD -> {
                // Signature wrapped turquoise/teal head-gamchha (साफा) with layered folds & knotted tail (Binod)
                val baseColor = rig.accentColor
                // Hanging knotted safa tail on side
                val tail = Path().apply {
                    moveTo(-54f, -44f)
                    lineTo(-68f, -12f)
                    lineTo(-50f, -6f)
                    lineTo(-44f, -38f)
                    close()
                }
                resetOpaqueFillPaint(shadeColor(baseColor, 0.84f))
                canvas.drawPath(tail, fillPaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 2.6f)
                canvas.drawPath(tail, strokePaint)

                // Layered wrapped turban cloth band across forehead & crown
                resetOpaqueFillShader(
                    LinearGradient(-56f, -72f, 56f, -34f, liftColor(baseColor, 0.22f), shadeColor(baseColor, 0.78f), Shader.TileMode.CLAMP)
                )
                canvas.drawRoundRect(RectF(-56f, -69f, 56f, -34f), 16f, 16f, fillPaint)
                fillPaint.shader = null
                // Cross-wrap safa folds + traditional white stripe border
                resetOpaqueStrokePaint(Color.argb(175, 240, 253, 250), 2.6f)
                canvas.drawLine(-42f, -42f, 44f, -64f, strokePaint)
                canvas.drawLine(-44f, -62f, 42f, -40f, strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3.6f)
                canvas.drawRoundRect(RectF(-56f, -69f, 56f, -34f), 16f, 16f, strokePaint)
            }
            Headgear.MUFFLER -> {
                // If neck shawl is rendered cleanly on torso (Prahlad Cha), skip drawing rectangle over chin/beard
                if (!rig.hasNeckGamchha) {
                    resetOpaqueFillPaint(rig.accentColor)
                    canvas.drawRoundRect(RectF(-44f, 34f, 44f, 56f), 10f, 10f, fillPaint)
                }
            }
            Headgear.NONE -> Unit
        }
        resetOpaqueFillPaint()
    }

    private fun drawAngerReactionOverlay(canvas: Canvas, timeSec: Float) {
        // 1. Pulsing crisp red anime anger-cross vein mark near upper-right temple
        val pulse = 0.88f + 0.18f * abs(sin(timeSec * 9.5f))
        canvas.save()
        canvas.translate(36f, -48f)
        canvas.scale(pulse, pulse)
        strokePaint.color = Color.parseColor("#DC2626")
        strokePaint.strokeWidth = 3.8f
        val r = 9.5f
        val g = 2.6f
        // Four crisp curved corner arcs forming the classic comedy anger vein cross
        canvas.drawArc(RectF(-r - g, -r - g, -g, -g), 0f, 90f, false, strokePaint)
        canvas.drawArc(RectF(g, -r - g, r + g, -g), 90f, 90f, false, strokePaint)
        canvas.drawArc(RectF(-r - g, g, -g, r + g), 270f, 90f, false, strokePaint)
        canvas.drawArc(RectF(g, g, r + g, r + g), 180f, 90f, false, strokePaint)
        canvas.restore()

        // 2. Two rhythmic rising cartoon steam puffs popping from beside the head
        for (idx in 0..1) {
            val cycle = (timeSec * 2.1f + idx * 0.48f) % 1.0f
            val side = if (idx == 0) -1f else 1f
            val px = side * (56f + cycle * 28f)
            val py = -22f - cycle * 38f
            val radius = (7.5f + cycle * 9.5f)
            val alpha = ((1f - cycle) * 215f).toInt().coerceIn(0, 220)
            if (alpha > 12) {
                fillPaint.color = Color.argb(alpha, 255, 245, 242)
                canvas.drawCircle(px, py, radius, fillPaint)
                canvas.drawCircle(px + side * 6f, py - 4f, radius * 0.72f, fillPaint)
                strokePaint.color = Color.argb((alpha * 0.65f).toInt(), 220, 38, 38)
                strokePaint.strokeWidth = 2.0f
                canvas.drawCircle(px, py, radius, strokePaint)
            }
        }
        resetOpaqueFillPaint()
        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 4f)
    }

    private fun drawEyesAndBrows(
        canvas: Canvas,
        rig: CharacterRig,
        emotion: Emotion,
        blinkCloseAmount: Float,
        isReacting: Boolean,
        timeSec: Float,
        pupilGazeX: Float
    ) {
        val leftX = -18f
        val rightX = 20f
        val eyeY = -10f
        val spec = resolveMicroExpressionSpec(emotion)

        when {
            emotion == Emotion.LAUGH -> {
                // Happy cheerful squinting curved eyes (^ ^)
                strokePaint.color = Color.parseColor("#1D1A26")
                strokePaint.strokeWidth = 4.8f
                tmpRect.set(leftX - 11f, eyeY - 7f, leftX + 11f, eyeY + 11f)
                canvas.drawArc(tmpRect, 195f, 150f, false, strokePaint)
                tmpRect.set(rightX - 11f, eyeY - 7f, rightX + 11f, eyeY + 11f)
                canvas.drawArc(tmpRect, 195f, 150f, false, strokePaint)
            }
            blinkCloseAmount >= 0.86f -> {
                strokePaint.color = Color.parseColor("#1D1A26")
                strokePaint.strokeWidth = 4.5f
                tmpRect.set(leftX - 10.5f, eyeY - 4f, leftX + 10.5f, eyeY + 6f)
                canvas.drawArc(tmpRect, 10f, 160f, false, strokePaint)
                tmpRect.set(rightX - 10.5f, eyeY - 4f, rightX + 10.5f, eyeY + 6f)
                canvas.drawArc(tmpRect, 10f, 160f, false, strokePaint)
            }
            else -> {
                // Eye radius expands wide-open on SHOCKED (and wide-eyed innocent Binod!)
                val charEyeBoost = when (rig.id.lowercase()) {
                    "binod" -> if (emotion == Emotion.ANGRY) 1.0f else 1.15f
                    "rinki_ji", "vikas" -> if (emotion == Emotion.DEADPAN) 1.05f else 1.0f
                    else -> 1.0f
                }
                val eyeR = 10.5f * spec.eyeRadiusScale * charEyeBoost
                val pupilR = 4.8f * spec.pupilScale

                // Sclera + crisp outline
                fillPaint.color = Color.WHITE
                canvas.drawCircle(leftX, eyeY, eyeR, fillPaint)
                canvas.drawCircle(rightX, eyeY, eyeR, fillPaint)
                strokePaint.color = Color.argb(140, 29, 26, 38)
                strokePaint.strokeWidth = 2.2f
                canvas.drawCircle(leftX, eyeY, eyeR, strokePaint)
                canvas.drawCircle(rightX, eyeY, eyeR, strokePaint)

                // Pupils tracking partner + subtle character side-glance (Madhav sneaky side-eye) + specular catchlight
                val charSideEye = if (rig.id.equals("madhav", ignoreCase = true) && emotion != Emotion.SHOCKED) 2.2f else 0f
                val clampedGaze = (pupilGazeX + spec.sideGlanceOffsetPx + charSideEye).coerceIn(-4.5f, 5.2f)
                fillPaint.color = Color.parseColor("#1A171E")
                canvas.drawCircle(leftX + clampedGaze, eyeY, pupilR, fillPaint)
                canvas.drawCircle(rightX + clampedGaze, eyeY, pupilR, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(leftX + clampedGaze - 1.5f, eyeY - 1.7f, if (emotion == Emotion.SHOCKED || rig.id.equals("binod", ignoreCase = true) || rig.id.equals("rinki_ji", ignoreCase = true)) 1.9f else 1.5f, fillPaint)
                canvas.drawCircle(rightX + clampedGaze - 1.5f, eyeY - 1.7f, if (emotion == Emotion.SHOCKED || rig.id.equals("binod", ignoreCase = true) || rig.id.equals("rinki_ji", ignoreCase = true)) 1.9f else 1.5f, fillPaint)

                // Subtle graceful eyelash wing for Rinki Dubey
                if (rig.id.equals("rinki_ji", ignoreCase = true) || (rig.isFemale && rig.outfitStyle == OutfitStyle.KURTI_SALWAR)) {
                    strokePaint.color = Color.parseColor("#1D1A26")
                    strokePaint.strokeWidth = 2.4f
                    canvas.drawArc(RectF(leftX - eyeR, eyeY - eyeR, leftX + eyeR, eyeY + eyeR), 195f, 150f, false, strokePaint)
                    canvas.drawArc(RectF(rightX - eyeR, eyeY - eyeR, rightX + eyeR, eyeY + eyeR), 195f, 150f, false, strokePaint)
                }

                // Emotion-driven upper/lower eyelids (works identically on BOTH speaker and silent listener!)
                when (emotion) {
                    Emotion.ANGRY -> {
                        // Narrowed intense angry eyes with steep inward-slanted lids (cached Paths: zero allocation!)
                        fillPaint.color = rig.skinTone
                        tmpPathA.reset()
                        tmpPathA.moveTo(leftX - 13f, eyeY - 13f)
                        tmpPathA.lineTo(leftX + 13f, eyeY - 13f)
                        tmpPathA.lineTo(leftX + 13f, eyeY - 0.5f)
                        tmpPathA.lineTo(leftX - 13f, eyeY - 7.5f)
                        tmpPathA.close()
                        tmpPathB.reset()
                        tmpPathB.moveTo(rightX - 13f, eyeY - 13f)
                        tmpPathB.lineTo(rightX + 13f, eyeY - 13f)
                        tmpPathB.lineTo(rightX + 13f, eyeY - 7.5f)
                        tmpPathB.lineTo(rightX - 13f, eyeY - 0.5f)
                        tmpPathB.close()
                        canvas.drawPath(tmpPathA, fillPaint)
                        canvas.drawPath(tmpPathB, fillPaint)
                        strokePaint.color = Color.parseColor("#1D1A26")
                        strokePaint.strokeWidth = 3.2f
                        canvas.drawLine(leftX - 10.5f, eyeY - 7.2f, leftX + 10.5f, eyeY - 0.5f, strokePaint)
                        canvas.drawLine(rightX - 10.5f, eyeY - 0.5f, rightX + 10.5f, eyeY - 7.2f, strokePaint)
                    }
                    Emotion.DEADPAN -> {
                        // Exact 35% half-closed relaxed upper eyelids for Sachiv/deadpan; warmer alert eyes for Binod/Vikas/Rinki/Prahlad
                        val effectiveDroop = when (rig.id.lowercase()) {
                            "binod", "vikas", "rinki_ji", "prahlad_cha" -> 0.14f
                            "madhav" -> 0.30f
                            else -> spec.upperEyelidDroopRatio
                        }
                        val lidY = (eyeY - eyeR) + (eyeR * 2f) * effectiveDroop
                        fillPaint.color = rig.skinTone
                        canvas.drawRect(leftX - eyeR - 1.5f, eyeY - eyeR - 2f, leftX + eyeR + 1.5f, lidY, fillPaint)
                        canvas.drawRect(rightX - eyeR - 1.5f, eyeY - eyeR - 2f, rightX + eyeR + 1.5f, lidY, fillPaint)
                        strokePaint.color = Color.parseColor("#1D1A26")
                        strokePaint.strokeWidth = 3.0f
                        canvas.drawLine(leftX - eyeR * 0.96f, lidY, leftX + eyeR * 0.96f, lidY, strokePaint)
                        canvas.drawLine(rightX - eyeR * 0.96f, lidY, rightX + eyeR * 0.96f, lidY, strokePaint)
                    }
                    Emotion.SARCASTIC -> {
                        // Asymmetric skeptical squint (lowered left lid + slight lower-lid smirk)
                        val leftLidY = (eyeY - eyeR) + (eyeR * 2f) * 0.30f
                        fillPaint.color = rig.skinTone
                        canvas.drawRect(leftX - 12f, eyeY - 12f, leftX + 12f, leftLidY, fillPaint)
                        canvas.drawRect(leftX - 12f, eyeY + 5.2f, leftX + 12f, eyeY + 12f, fillPaint)
                        canvas.drawRect(rightX - 12f, eyeY + 5.8f, rightX + 12f, eyeY + 12f, fillPaint)
                        strokePaint.color = Color.parseColor("#1D1A26")
                        strokePaint.strokeWidth = 2.8f
                        canvas.drawLine(leftX - 10f, leftLidY, leftX + 10f, leftLidY, strokePaint)
                    }
                    else -> Unit
                }

                // Smooth eyelid blink curtain (slow tiny blink on deadpan, crisp 120ms on others)
                val effectiveBlink = blinkCloseAmount.coerceIn(0f, 1f)
                if (effectiveBlink > 0.04f) {
                    val baseDroop = if (emotion == Emotion.DEADPAN) spec.upperEyelidDroopRatio else 0f
                    val blendedClose = (baseDroop + (1f - baseDroop) * effectiveBlink).coerceIn(0f, 1f)
                    val lidBottomY = (eyeY - eyeR) + (eyeR * 2f) * blendedClose
                    fillPaint.color = rig.skinTone
                    canvas.drawRect(leftX - eyeR - 1.5f, eyeY - eyeR - 1.5f, leftX + eyeR + 1.5f, lidBottomY, fillPaint)
                    canvas.drawRect(rightX - eyeR - 1.5f, eyeY - eyeR - 1.5f, rightX + eyeR + 1.5f, lidBottomY, fillPaint)
                    strokePaint.color = Color.parseColor("#1D1A26")
                    strokePaint.strokeWidth = 3.2f
                    canvas.drawLine(leftX - eyeR * 0.9f, lidBottomY, leftX + eyeR * 0.9f, lidBottomY, strokePaint)
                    canvas.drawLine(rightX - eyeR * 0.9f, lidBottomY, rightX + eyeR * 0.9f, lidBottomY, strokePaint)
                }
            }
        }

        // Expressive Dynamic Eyebrows by `spec.browStyle` + subtle character default signature brows
        val subtlePulse = if (isReacting && emotion != Emotion.DEADPAN) -2.2f - abs(sin(timeSec * 3.8f)) * 1.4f else 0f
        strokePaint.color = rig.hairColor
        strokePaint.strokeWidth = 5.2f
        val effectiveBrowStyle = if (emotion == Emotion.DEADPAN) {
            when (rig.id.lowercase()) {
                "kranti_devi" -> MicroBrowStyle.STEEP_INWARD_FURROW
                "binod" -> MicroBrowStyle.HIGH_ARCHED
                "banrakas", "madhav" -> MicroBrowStyle.ASYMMETRIC_SMIRK
                "vikas" -> MicroBrowStyle.CURVED_UPWARD
                else -> spec.browStyle
            }
        } else {
            spec.browStyle
        }
        when (effectiveBrowStyle) {
            MicroBrowStyle.STEEP_INWARD_FURROW -> {
                // Steep inward-angled furrowed brows (Kranti Devi fierce raised inner-arch or ANGRY furrow)
                if (rig.id.equals("kranti_devi", ignoreCase = true) && emotion == Emotion.DEADPAN) {
                    canvas.drawLine(leftX - 13f, eyeY - 26f, leftX + 11f, eyeY - 17f, strokePaint)
                    canvas.drawLine(rightX - 11f, eyeY - 17f, rightX + 13f, eyeY - 26f, strokePaint)
                } else {
                    canvas.drawLine(leftX - 13f, eyeY - 25f, leftX + 11f, eyeY - 11f, strokePaint)
                    canvas.drawLine(rightX - 11f, eyeY - 11f, rightX + 13f, eyeY - 25f, strokePaint)
                    strokePaint.color = shadeColor(rig.skinTone, 0.70f)
                    strokePaint.strokeWidth = 3f
                    canvas.drawLine(1f, eyeY - 19f, 1f, eyeY - 9f, strokePaint)
                }
            }
            MicroBrowStyle.HIGH_ARCHED -> {
                // High raised arched brows on SHOCKED / innocent Binod
                val archBoost = if (rig.id.equals("binod", ignoreCase = true) && emotion == Emotion.DEADPAN) 4f else 0f
                tmpRect.set(leftX - 12f, eyeY - 36f + archBoost + subtlePulse, leftX + 12f, eyeY - 17f + archBoost + subtlePulse)
                canvas.drawArc(tmpRect, 195f, 150f, false, strokePaint)
                tmpRect.set(rightX - 12f, eyeY - 36f + archBoost + subtlePulse, rightX + 12f, eyeY - 17f + archBoost + subtlePulse)
                canvas.drawArc(tmpRect, 195f, 150f, false, strokePaint)
            }
            MicroBrowStyle.ASYMMETRIC_SMIRK -> {
                // Signature sarcastic/sly asymmetric smirk brow: left brow flat, right brow raised!
                canvas.drawLine(leftX - 11f, eyeY - 15f, leftX + 10f, eyeY - 15f, strokePaint)
                tmpRect.set(rightX - 12f, eyeY - 32f, rightX + 12f, eyeY - 15f)
                canvas.drawArc(tmpRect, 195f, 150f, false, strokePaint)
            }
            MicroBrowStyle.CONFUSED_TILT -> {
                canvas.drawLine(leftX - 11f, eyeY - 25f + subtlePulse, leftX + 10f, eyeY - 20f + subtlePulse, strokePaint)
                canvas.drawLine(rightX - 10f, eyeY - 14f, rightX + 11f, eyeY - 17f, strokePaint)
            }
            MicroBrowStyle.CURVED_UPWARD -> {
                // Cheerful curved upward brows on HAPPY / LAUGH / eager Vikas
                tmpRect.set(leftX - 12f, eyeY - 29f, leftX + 12f, eyeY - 14f)
                canvas.drawArc(tmpRect, 190f, 160f, false, strokePaint)
                tmpRect.set(rightX - 12f, eyeY - 29f, rightX + 12f, eyeY - 14f)
                canvas.drawArc(tmpRect, 190f, 160f, false, strokePaint)
            }
            MicroBrowStyle.FLAT_LEVEL -> {
                // Flat level deadpan brows (stern thicker slant for SI Sanjay Yadav)
                if (rig.id.equals("police_constable", ignoreCase = true)) {
                    strokePaint.strokeWidth = 6.0f
                    canvas.drawLine(leftX - 12f, eyeY - 19f, leftX + 11f, eyeY - 14f, strokePaint)
                    canvas.drawLine(rightX - 11f, eyeY - 14f, rightX + 12f, eyeY - 19f, strokePaint)
                } else {
                    canvas.drawLine(leftX - 12f, eyeY - 16.5f, leftX + 11f, eyeY - 16.5f, strokePaint)
                    canvas.drawLine(rightX - 11f, eyeY - 16.5f, rightX + 12f, eyeY - 16.5f, strokePaint)
                }
            }
        }
    }

    private fun drawLipSyncMouth(
        canvas: Canvas,
        shape: MouthShape,
        emotion: Emotion,
        isSpeaking: Boolean = false,
        rig: CharacterRig? = null
    ) {
        val mx = 2f
        val my = 26f
        fillPaint.color = Color.parseColor("#6E1D2A")
        strokePaint.color = Color.parseColor("#2A181B")
        strokePaint.strokeWidth = 4f

        // On SHOCKED at REST, hold a crisp dropped O-mouth; on ANGRY speaking, widen mouth for shouting!
        val effectiveShape = when {
            emotion == Emotion.SHOCKED && shape == MouthShape.REST -> MouthShape.O
            emotion == Emotion.ANGRY && isSpeaking && shape == MouthShape.I -> MouthShape.A
            else -> shape
        }

        when (effectiveShape) {
            MouthShape.REST -> {
                val charId = rig?.id?.lowercase()
                when {
                    emotion == Emotion.LAUGH -> {
                        canvas.drawArc(RectF(mx - 19f, my - 11f, mx + 19f, my + 14f), 0f, 180f, true, fillPaint)
                        fillPaint.color = Color.WHITE
                        canvas.drawRect(mx - 14f, my - 1f, mx + 14f, my + 4f, fillPaint)
                        canvas.drawArc(RectF(mx - 19f, my - 11f, mx + 19f, my + 14f), 0f, 180f, false, strokePaint)
                    }
                    emotion == Emotion.ANGRY -> {
                        // Clenched angry grimace
                        fillPaint.color = Color.WHITE
                        canvas.drawRoundRect(RectF(mx - 15f, my - 3f, mx + 15f, my + 6f), 4f, 4f, fillPaint)
                        canvas.drawRoundRect(RectF(mx - 15f, my - 3f, mx + 15f, my + 6f), 4f, 4f, strokePaint)
                        canvas.drawLine(mx - 13f, my + 1.5f, mx + 13f, my + 1.5f, strokePaint)
                    }
                    emotion == Emotion.SARCASTIC || (emotion == Emotion.DEADPAN && (charId == "banrakas" || charId == "madhav")) -> {
                        val smirk = Path().apply {
                            moveTo(mx - 14f, my + 3f)
                            quadTo(mx + 2f, my + 4f, mx + 17f, my - 5f)
                        }
                        canvas.drawPath(smirk, strokePaint)
                    }
                    emotion == Emotion.DEADPAN && (charId == "vikas" || charId == "rinki_ji") -> {
                        // Eager friendly / warm slight resting smile
                        canvas.drawArc(RectF(mx - 13f, my - 8f, mx + 13f, my + 6f), 15f, 150f, false, strokePaint)
                    }
                    else -> canvas.drawLine(mx - 14f, my, mx + 14f, my, strokePaint)
                }
            }
            MouthShape.A -> {
                val w = if (emotion == Emotion.ANGRY) 19f else 15f
                val h = if (emotion == Emotion.ANGRY) 15f else 12f
                canvas.drawOval(RectF(mx - w, my - h + 2f, mx + w, my + h + 2f), fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawRect(mx - (w - 4f), my - h + 4f, mx + (w - 4f), my - h + 9f, fillPaint)
                canvas.drawOval(RectF(mx - w, my - h + 2f, mx + w, my + h + 2f), strokePaint)
            }
            MouthShape.E -> {
                canvas.drawRoundRect(RectF(mx - 18f, my - 6f, mx + 18f, my + 7f), 6f, 6f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawRect(mx - 14f, my - 4f, mx + 14f, my + 1f, fillPaint)
            }
            MouthShape.I -> {
                canvas.drawRoundRect(RectF(mx - 14f, my - 4f, mx + 14f, my + 5f), 4f, 4f, fillPaint)
                canvas.drawLine(mx - 11f, my, mx + 11f, my, strokePaint)
            }
            MouthShape.O -> {
                val r = if (emotion == Emotion.SHOCKED) 14.5f else 11f
                canvas.drawCircle(mx, my + 1f, r, fillPaint)
                canvas.drawCircle(mx, my + 1f, r, strokePaint)
            }
            MouthShape.U -> {
                canvas.drawOval(RectF(mx - 7f, my - 7f, mx + 7f, my + 8f), fillPaint)
                canvas.drawOval(RectF(mx - 7f, my - 7f, mx + 7f, my + 8f), strokePaint)
            }
        }
    }

    private fun drawMustache(canvas: Canvas, rig: CharacterRig) {
        if (rig.mustacheStyle == MustacheStyle.NONE) return
        resetOpaqueFillPaint(rig.hairColor)
        resetOpaqueStrokePaint(rig.hairColor, 4f)

        when (rig.mustacheStyle) {
            MustacheStyle.HANDLEBAR -> {
                strokePaint.strokeWidth = 7f
                val path = Path().apply {
                    moveTo(-26f, 10f)
                    quadTo(-16f, 22f, 2f, 14f)
                    quadTo(20f, 22f, 30f, 10f)
                }
                canvas.drawPath(path, strokePaint)
            }
            MustacheStyle.BUSHY -> {
                if (rig.hasGreyStreaks) {
                    // Pradhan Ji thick iconic grey-black mustache
                    resetOpaqueFillPaint(Color.parseColor("#1F1D1C"))
                    canvas.drawRoundRect(RectF(-24f, 11f, 28f, 23f), 9f, 9f, fillPaint)
                    resetOpaqueStrokePaint(Color.parseColor("#CBD5E1"), 2.6f)
                    canvas.drawLine(-16f, 14f, -10f, 20f, strokePaint)
                    canvas.drawLine(-4f, 13f, 2f, 21f, strokePaint)
                    canvas.drawLine(10f, 14f, 16f, 20f, strokePaint)
                } else {
                    canvas.drawRoundRect(RectF(-20f, 12f, 24f, 22f), 8f, 8f, fillPaint)
                }
            }
            MustacheStyle.PENCIL -> {
                strokePaint.strokeWidth = 3.5f
                canvas.drawLine(-16f, 16f, 20f, 16f, strokePaint)
            }
            MustacheStyle.FULL_BEARD -> {
                // Thick beard framing jaw & chin cleanly without obscuring mouth lip-sync
                val beardArc = Path().apply {
                    moveTo(-47f, 2f)
                    quadTo(-46f, 54f, 0f, 58f)
                    quadTo(46f, 54f, 47f, 2f)
                    lineTo(36f, 6f)
                    quadTo(30f, 38f, 0f, 40f)
                    quadTo(-30f, 38f, -36f, 6f)
                    close()
                }
                canvas.drawPath(beardArc, fillPaint)
                // Chin beard beneath lower lip
                canvas.drawOval(RectF(-24f, 34f, 26f, 54f), fillPaint)
                // Upper mustache
                canvas.drawRoundRect(RectF(-21f, 11f, 23f, 21f), 7f, 7f, fillPaint)
                if (rig.hasGreyStreaks) {
                    resetOpaqueStrokePaint(Color.parseColor("#E2E8F0"), 2.4f)
                    canvas.drawLine(-28f, 24f, -18f, 44f, strokePaint)
                    canvas.drawLine(28f, 24f, 18f, 44f, strokePaint)
                    canvas.drawLine(-8f, 14f, 10f, 16f, strokePaint)
                }
            }
            MustacheStyle.STUBBLE -> {
                // Clean-shaven / light jaw stubble texture (Sachiv Ji & Banrakas)
                fillPaint.color = Color.argb(46, Color.red(rig.hairColor), Color.green(rig.hairColor), Color.blue(rig.hairColor))
                canvas.drawArc(RectF(-44f, 10f, 44f, 50f), 18f, 144f, false, fillPaint)
                fillPaint.color = Color.argb(95, Color.red(rig.hairColor), Color.green(rig.hairColor), Color.blue(rig.hairColor))
                for (dx in listOf(-26f, -18f, -10f, 10f, 18f, 26f)) {
                    canvas.drawCircle(dx, 37f, 1.1f, fillPaint)
                }
                canvas.drawCircle(-12f, 16f, 1.0f, fillPaint)
                canvas.drawCircle(14f, 16f, 1.0f, fillPaint)
            }
            MustacheStyle.NONE -> Unit
        }
        resetOpaqueFillPaint()
    }

    private fun drawHandProp(
        canvas: Canvas,
        propId: String,
        timeSec: Float,
        soundwaveActive: Boolean = false
    ) {
        resetOpaqueFillPaint()
        resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 3f)
        val normId = CustomAssetRepository.normalizeAssetId(propId)
        val userOverrideAsset = CustomAssetRepository.getRegisteredAsset(normId)?.takeIf { !it.isLearnedAsset }
        val userOverrideBmp = userOverrideAsset?.let { CustomAssetRepository.getCachedBitmap(it.assetId) }
        if (userOverrideBmp != null && !userOverrideBmp.isRecycled) {
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(userOverrideBmp, null, RectF(-38f, -46f, 46f, 38f), bmpPaint)
            return
        }

        // Imported 3D Village Pack hand prop takes priority over built-in procedural fallback
        val packProp = com.example.data.VillagePackRepository.getAsset(normId)
        if (packProp != null) {
            val half = 42f * packProp.scale
            VectorBlueprintEngine.drawBlueprint(canvas, packProp.blueprint, RectF(-half, -half - 4f, half, half - 4f), 1f)
            return
        }

        when (normId) {
            "none", "" -> Unit
            "tea_cup", "chai_cup" -> {
                val cup = Path().apply {
                    moveTo(-12f, -14f)
                    lineTo(14f, -14f)
                    lineTo(10f, 12f)
                    lineTo(-8f, 12f)
                    close()
                }
                fillPaint.shader = LinearGradient(-12f, -14f, 14f, 12f, Color.parseColor("#E07A48"), Color.parseColor("#8E3E1B"), Shader.TileMode.CLAMP)
                canvas.drawPath(cup, fillPaint)
                fillPaint.shader = null
                strokePaint.color = Color.parseColor("#5C250F")
                strokePaint.strokeWidth = 2.2f
                canvas.drawPath(cup, strokePaint)
                strokePaint.color = Color.argb(180, 255, 255, 255)
                strokePaint.strokeWidth = 3f
                val sway = sin(timeSec * 5f) * 4f
                canvas.drawLine(0f, -18f, sway, -34f, strokePaint)
            }
            "govt_file", "sarkari_file" -> {
                fillPaint.shader = LinearGradient(-18f, -26f, 24f, 26f, Color.parseColor("#F5DFB5"), Color.parseColor("#C29E6B"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-18f, -26f, 24f, 26f), 4f, 4f, fillPaint)
                fillPaint.shader = null
                strokePaint.color = Color.parseColor("#78350F")
                strokePaint.strokeWidth = 2f
                canvas.drawRoundRect(RectF(-18f, -26f, 24f, 26f), 4f, 4f, strokePaint)
                strokePaint.color = Color.parseColor("#C1121F")
                strokePaint.strokeWidth = 5f
                canvas.drawLine(-18f, 0f, 24f, 0f, strokePaint)
                canvas.drawLine(3f, -26f, 3f, 26f, strokePaint)
            }
            "lalten", "lantern" -> {
                fillPaint.color = Color.argb(95, 255, 214, 70)
                canvas.drawCircle(4f, 28f, 46f, fillPaint)
                fillPaint.shader = LinearGradient(-14f, 4f, 22f, 54f, Color.parseColor("#DC2626"), Color.parseColor("#7F1D1D"), Shader.TileMode.CLAMP)
                canvas.drawRect(-12f, 4f, 20f, 14f, fillPaint)
                canvas.drawRect(-14f, 40f, 22f, 54f, fillPaint)
                fillPaint.shader = RadialGradient(2f, 24f, 18f, Color.parseColor("#FFFBEB"), Color.parseColor("#F59E0B"), Shader.TileMode.CLAMP)
                canvas.drawOval(RectF(-10f, 12f, 18f, 42f), fillPaint)
                fillPaint.shader = null
            }
            "mic_loudspeaker", "mic" -> {
                val horn = Path().apply {
                    moveTo(-4f, -6f)
                    lineTo(36f, -24f)
                    lineTo(36f, 18f)
                    lineTo(-4f, 6f)
                    close()
                }
                fillPaint.shader = LinearGradient(-4f, -24f, 36f, 18f, Color.parseColor("#FCD34D"), Color.parseColor("#B45309"), Shader.TileMode.CLAMP)
                canvas.drawPath(horn, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#1F2937")
                canvas.drawRect(-8f, 2f, 4f, 20f, fillPaint)
                // Animated concentric soundwaves radiating from megaphone during MEGAPHONE_BLAST!
                if (soundwaveActive) {
                    for (wIdx in 0..2) {
                        val p = ((timeSec * 3.0f + wIdx * 0.33f) % 1.0f)
                        val r = 18f + p * 54f
                        val alpha = ((1f - p) * 215f).toInt().coerceIn(20, 220)
                        strokePaint.color = Color.argb(alpha, 250, 204, 21)
                        strokePaint.strokeWidth = 4.0f * (1f - p * 0.4f)
                        canvas.drawArc(RectF(36f - r, -3f - r, 36f + r, -3f + r), -42f, 84f, false, strokePaint)
                    }
                }
            }
            "jhola" -> {
                fillPaint.shader = LinearGradient(-20f, 4f, 24f, 52f, Color.parseColor("#E6B88A"), Color.parseColor("#9C6644"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-20f, 4f, 24f, 52f), 8f, 8f, fillPaint)
                fillPaint.shader = null
                strokePaint.color = Color.parseColor("#6B4226")
                strokePaint.strokeWidth = 4f
                canvas.drawArc(RectF(-14f, -16f, 18f, 16f), 180f, 180f, false, strokePaint)
            }
            "lauki", "lauki_gourd" -> {
                fillPaint.shader = LinearGradient(-12f, -38f, 16f, 26f, Color.parseColor("#A3E635"), Color.parseColor("#3F6212"), Shader.TileMode.CLAMP)
                canvas.drawOval(RectF(-12f, -38f, 16f, 26f), fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.argb(95, 255, 255, 220)
                canvas.drawOval(RectF(-6f, -24f, 2f, 8f), fillPaint)
                strokePaint.color = Color.parseColor("#365314")
                strokePaint.strokeWidth = 3.5f
                canvas.drawLine(2f, -38f, 5f, -48f, strokePaint)
            }
            "smartphone", "mobile_phone" -> {
                val pulse = (0.75f + 0.25f * sin(timeSec * 6f))
                fillPaint.color = Color.argb((pulse * 85).toInt(), 56, 189, 248)
                canvas.drawCircle(2f, -4f, 34f, fillPaint)
                fillPaint.shader = LinearGradient(-13f, -26f, 17f, 20f, Color.parseColor("#334155"), Color.parseColor("#0F172A"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-13f, -26f, 17f, 20f), 6f, 6f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#38BDF8")
                canvas.drawRoundRect(RectF(-10f, -21f, 14f, 13f), 3f, 3f, fillPaint)
                fillPaint.color = Color.parseColor("#22C55E")
                canvas.drawRoundRect(RectF(-7f, -16f, 11f, -9f), 2f, 2f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(2f, 16f, 2.2f, fillPaint)
            }
            "newspaper" -> {
                fillPaint.shader = LinearGradient(-22f, -26f, 28f, 22f, Color.parseColor("#FFFFFF"), Color.parseColor("#CBD5E1"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-22f, -26f, 28f, 22f), 3f, 3f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#1E293B")
                canvas.drawRect(-18f, -20f, 24f, -12f, fillPaint)
                strokePaint.color = Color.parseColor("#64748B")
                strokePaint.strokeWidth = 2.5f
                canvas.drawLine(-18f, -4f, 24f, -4f, strokePaint)
                canvas.drawLine(-18f, 4f, 20f, 4f, strokePaint)
                canvas.drawLine(-18f, 12f, 14f, 12f, strokePaint)
            }
            "torch" -> {
                fillPaint.color = Color.argb(85, 254, 240, 138)
                val beam = Path().apply {
                    moveTo(22f, -10f)
                    lineTo(95f, -38f)
                    lineTo(95f, 24f)
                    lineTo(22f, 4f)
                    close()
                }
                canvas.drawPath(beam, fillPaint)
                fillPaint.shader = LinearGradient(-14f, -10f, 18f, 6f, Color.parseColor("#EF4444"), Color.parseColor("#7F1D1D"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-14f, -10f, 18f, 6f), 4f, 4f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#CBD5E1")
                canvas.drawRect(14f, -12f, 24f, 8f, fillPaint)
            }
            "umbrella" -> {
                strokePaint.color = Color.parseColor("#5C4033")
                strokePaint.strokeWidth = 4.5f
                canvas.drawLine(2f, -72f, 2f, 14f, strokePaint)
                canvas.drawArc(RectF(2f, 6f, 16f, 22f), 0f, 180f, false, strokePaint)
                fillPaint.shader = LinearGradient(-44f, -104f, 48f, -42f, Color.parseColor("#475569"), Color.parseColor("#0F172A"), Shader.TileMode.CLAMP)
                canvas.drawArc(RectF(-44f, -104f, 48f, -42f), 180f, 180f, true, fillPaint)
                fillPaint.shader = null
            }
            "lathi", "lathi_stick" -> {
                // Polished wooden police lathi with dark outline, bamboo ring joints, leather grip wrap & brass end cap
                resetOpaqueStrokePaint(Color.parseColor("#1D1A26"), 12.0f)
                canvas.drawLine(-10f, 54f, 15f, -58f, strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#854D0E"), 8.5f)
                canvas.drawLine(-10f, 54f, 15f, -58f, strokePaint)
                resetOpaqueStrokePaint(Color.argb(115, 253, 230, 138), 2.5f)
                canvas.drawLine(-11f, 51f, 13f, -56f, strokePaint)
                // Dark grip wrap & bamboo joints
                resetOpaqueStrokePaint(Color.parseColor("#1E1B18"), 9.2f)
                canvas.drawLine(-3f, 22f, 2f, 0f, strokePaint)
                resetOpaqueStrokePaint(Color.parseColor("#451A03"), 3.0f)
                canvas.drawLine(-7f, 34f, 0f, 32f, strokePaint)
                canvas.drawLine(4f, -18f, 11f, -20f, strokePaint)
                // Brass tip cap
                resetOpaqueFillPaint(Color.parseColor("#F59E0B"))
                canvas.drawCircle(15f, -58f, 4.8f, fillPaint)
                resetOpaqueFillPaint()
            }
            "cash_bundle" -> {
                fillPaint.shader = LinearGradient(-20f, -12f, 24f, 16f, Color.parseColor("#86EFAC"), Color.parseColor("#15803D"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-20f, -12f, 24f, 16f), 4f, 4f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#16A34A")
                canvas.drawRect(-18f, -8f, 22f, 12f, fillPaint)
                fillPaint.color = Color.parseColor("#FEF3C7")
                canvas.drawRect(-4f, -12f, 8f, 16f, fillPaint)
            }
            "sweets_box" -> {
                fillPaint.shader = LinearGradient(-22f, -14f, 26f, 18f, Color.parseColor("#EF4444"), Color.parseColor("#991B1B"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-22f, -14f, 26f, 18f), 5f, 5f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#FACC15")
                canvas.drawRect(-22f, -2f, 26f, 6f, fillPaint)
                canvas.drawRect(-2f, -14f, 6f, 18f, fillPaint)
            }
            "clipboard" -> {
                fillPaint.shader = LinearGradient(-18f, -28f, 22f, 24f, Color.parseColor("#B45309"), Color.parseColor("#78350F"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-18f, -28f, 22f, 24f), 5f, 5f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.WHITE
                canvas.drawRect(-13f, -20f, 17f, 19f, fillPaint)
                fillPaint.color = Color.parseColor("#94A3B8")
                canvas.drawRoundRect(RectF(-6f, -31f, 10f, -22f), 3f, 3f, fillPaint)
            }
            "dhaniya_mirchi" -> {
                // Fresh tied green dhaniya leaves + spicy red/green chillies
                fillPaint.shader = RadialGradient(-2f, -18f, 24f, Color.parseColor("#4ADE80"), Color.parseColor("#15803D"), Shader.TileMode.CLAMP)
                canvas.drawCircle(-10f, -18f, 14f, fillPaint)
                canvas.drawCircle(10f, -16f, 13f, fillPaint)
                canvas.drawCircle(0f, -26f, 13f, fillPaint)
                fillPaint.shader = null
                strokePaint.color = Color.parseColor("#166534")
                strokePaint.strokeWidth = 3f
                canvas.drawLine(-4f, -8f, -2f, 22f, strokePaint)
                canvas.drawLine(4f, -8f, 3f, 22f, strokePaint)
                // Red & green chillies hanging from the bundle
                fillPaint.color = Color.parseColor("#EF4444")
                canvas.drawOval(RectF(-14f, -4f, -4f, 18f), fillPaint)
                fillPaint.color = Color.parseColor("#22C55E")
                canvas.drawOval(RectF(6f, -2f, 15f, 18f), fillPaint)
                // Jute tie string
                strokePaint.color = Color.parseColor("#D97706")
                strokePaint.strokeWidth = 4f
                canvas.drawLine(-8f, 4f, 9f, 4f, strokePaint)
            }
            "chappal" -> {
                canvas.save()
                canvas.rotate(-22f)
                fillPaint.shader = LinearGradient(-16f, -34f, 16f, 28f, Color.parseColor("#FFFFFF"), Color.parseColor("#BAE6FD"), Shader.TileMode.CLAMP)
                canvas.drawOval(RectF(-16f, -34f, 16f, 28f), fillPaint)
                fillPaint.shader = null
                strokePaint.color = Color.parseColor("#0284C7")
                strokePaint.strokeWidth = 3.5f
                canvas.drawOval(RectF(-16f, -34f, 16f, 28f), strokePaint)
                // Classic blue V-strap
                strokePaint.strokeWidth = 5f
                canvas.drawLine(0f, -20f, -12f, 2f, strokePaint)
                canvas.drawLine(0f, -20f, 12f, 2f, strokePaint)
                canvas.restore()
            }
            "english_notice" -> {
                fillPaint.shader = LinearGradient(-22f, -30f, 24f, 22f, Color.parseColor("#FFFFFF"), Color.parseColor("#E2E8F0"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-22f, -30f, 24f, 22f), 4f, 4f, fillPaint)
                fillPaint.shader = null
                strokePaint.color = Color.parseColor("#1E3A8A")
                strokePaint.strokeWidth = 2.5f
                canvas.drawRoundRect(RectF(-22f, -30f, 24f, 22f), 4f, 4f, strokePaint)
                // Top official header stripe + lines + red seal
                fillPaint.color = Color.parseColor("#1D4ED8")
                canvas.drawRect(-20f, -28f, 22f, -18f, fillPaint)
                strokePaint.color = Color.parseColor("#475569")
                strokePaint.strokeWidth = 2f
                canvas.drawLine(-16f, -10f, 18f, -10f, strokePaint)
                canvas.drawLine(-16f, -2f, 16f, -2f, strokePaint)
                canvas.drawLine(-16f, 6f, 8f, 6f, strokePaint)
                fillPaint.color = Color.parseColor("#DC2626")
                canvas.drawCircle(14f, 13f, 6f, fillPaint)
            }
            "biometric_error" -> {
                val pulse = sin(timeSec * 14f) > 0f
                fillPaint.color = Color.argb(95, 239, 68, 68)
                canvas.drawCircle(2f, -6f, 34f, fillPaint)
                fillPaint.color = if (pulse) Color.parseColor("#DC2626") else Color.parseColor("#991B1B")
                canvas.drawRoundRect(RectF(-28f, -26f, 32f, 16f), 8f, 8f, fillPaint)
                strokePaint.color = Color.parseColor("#FEE2E2")
                strokePaint.strokeWidth = 2.5f
                canvas.drawRoundRect(RectF(-28f, -26f, 32f, 16f), 8f, 8f, strokePaint)
                val errPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 13f
                    isFakeBoldText = true
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("ERR!", 2f, -1f, errPaint)
            }
            else -> {
                val bp = CustomAssetRepository.getCachedBlueprint(normId)
                if (bp != null) {
                    VectorBlueprintEngine.drawBlueprint(canvas, bp, RectF(-36f, -44f, 44f, 36f), 1f)
                } else {
                    val customBmp = CustomAssetRepository.getCachedBitmap(propId)
                        ?: UltraSmartDirector.resolveLearnedAssetBitmap(propId)
                    if (customBmp != null && !customBmp.isRecycled) {
                        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        canvas.drawBitmap(customBmp, null, RectF(-36f, -44f, 44f, 36f), bmpPaint)
                    } else {
                        drawUniversalHandheldPropBadge(canvas, normId)
                    }
                }
            }
        }
    }

    private fun drawUniversalHandheldPropBadge(canvas: Canvas, propId: String) {
        fillPaint.shader = LinearGradient(-22f, -22f, 24f, 24f, Color.parseColor("#FDE68A"), Color.parseColor("#D97706"), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(-22f, -22f, 24f, 24f), 9f, 9f, fillPaint)
        fillPaint.shader = null
        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(-22f, -22f, 24f, 24f), 9f, 9f, strokePaint)
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E1B2E")
            textSize = 12f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val tag = propId.replace('_', ' ').uppercase().take(6)
        canvas.drawText(tag, 1f, 5f, badgeText)
    }

    private fun drawGroundProp(canvas: Canvas, propId: String, timeSec: Float) {
        when (propId.lowercase()) {
            "charpai" -> {
                drawGroundContactShadow(canvas, 0f, 2f, 120f, 18f)
                fillPaint.color = Color.parseColor("#6D4337")
                canvas.drawRect(-115f, -95f, 115f, -73f, fillPaint)
                fillPaint.color = Color.parseColor("#8D5B4C")
                canvas.drawRect(-115f, -95f, 115f, -80f, fillPaint)
                canvas.drawRect(-105f, -78f, -90f, 0f, fillPaint)
                canvas.drawRect(90f, -78f, 105f, 0f, fillPaint)
                strokePaint.color = Color.parseColor("#D4A373")
                strokePaint.strokeWidth = 4f
                for (x in -95..95 step 18) {
                    canvas.drawLine(x.toFloat(), -95f, x.toFloat() + 8f, -78f, strokePaint)
                }
            }
            "cycle" -> {
                drawGroundContactShadow(canvas, -45f, 4f, 115f, 16f)
                strokePaint.color = Color.parseColor("#1E293B")
                strokePaint.strokeWidth = 7f
                canvas.drawCircle(-115f, -44f, 42f, strokePaint)
                canvas.drawCircle(25f, -44f, 42f, strokePaint)
                canvas.drawLine(-115f, -44f, -52f, -92f, strokePaint)
                canvas.drawLine(-52f, -92f, 15f, -98f, strokePaint)
                canvas.drawLine(25f, -44f, 15f, -118f, strokePaint)
            }
            "handpump" -> {
                drawGroundContactShadow(canvas, -125f, 4f, 65f, 14f)
                fillPaint.shader = LinearGradient(-135f, -165f, -105f, 0f, Color.parseColor("#64748B"), Color.parseColor("#334155"), Shader.TileMode.CLAMP)
                canvas.drawRect(-135f, -165f, -105f, 0f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#475569")
                canvas.drawRect(-165f, -145f, -105f, -128f, fillPaint)
                strokePaint.color = Color.parseColor("#1E293B")
                strokePaint.strokeWidth = 8f
                val pumpAngle = sin(timeSec * 4f) * 14f
                canvas.drawLine(-108f, -152f, -56f, -182f + pumpAngle, strokePaint)
            }
            "tractor" -> {
                drawGroundContactShadow(canvas, -170f, 4f, 125f, 20f)
                fillPaint.shader = LinearGradient(-255f, -170f, -85f, -75f, Color.parseColor("#EF4444"), Color.parseColor("#991B1B"), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(-255f, -170f, -85f, -75f), 14f, 14f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#1E293B")
                canvas.drawCircle(-215f, -55f, 55f, fillPaint)
                canvas.drawCircle(-105f, -35f, 34f, fillPaint)
                fillPaint.color = Color.parseColor("#F59E0B")
                canvas.drawCircle(-215f, -55f, 22f, fillPaint)
                canvas.drawCircle(-105f, -35f, 12f, fillPaint)
            }
        }
    }
}
