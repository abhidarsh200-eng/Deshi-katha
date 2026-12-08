package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.Emotion
import com.example.model.HairStyle
import com.example.model.Headgear
import com.example.model.MouthShape
import com.example.model.MustacheStyle
import com.example.model.OutfitStyle
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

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

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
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

    private val poseStates = HashMap<String, SmoothPoseState>(16)

    fun resetPoseSmoothing() {
        poseStates.clear()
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
        poseOverride: CharacterPoseState? = null
    ) {
        canvas.save()
        canvas.translate(footX, footY)
        val dir = if (facingRight) 1f else -1f
        val sx = scale * rig.widthScale * dir
        val sy = scale * rig.heightScale
        canvas.scale(sx, sy)

        // Procedural organic rhythms (or exact UltraSmartDirector per-frame pose choreography)
        val phaseOffset = (rig.id.hashCode() and 15) * 0.37f
        val breath = poseOverride?.breathOffset ?: (sin(timeSec * 2.3f + phaseOffset) * 2.8f)
        val laughBounce = if (emotion == Emotion.LAUGH) abs(sin(timeSec * 7.8f)) * -6.5f else 0f
        val walkFreq = if (action == CharacterAction.RUN) 12f else 6.8f
        val walkAmp = when (action) {
            CharacterAction.WALK -> 24f
            CharacterAction.RUN -> 42f
            else -> 0f
        }
        val bobY = when (action) {
            CharacterAction.WALK -> -abs(sin(timeSec * walkFreq)) * 12f
            CharacterAction.RUN -> -abs(sin(timeSec * walkFreq)) * 22f
            CharacterAction.SIT -> 58f
            else -> 0f
        }
        val speakNodY = if (isSpeaking && emotion != Emotion.DEADPAN) sin(timeSec * 5.2f) * 2.6f else 0f
        val speakNodTilt = when {
            poseOverride != null -> poseOverride.headNodDeg * 0.65f
            emotion == Emotion.DEADPAN -> 0f // Still, composed Sachiv Ji head!
            isSpeaking -> sin(timeSec * 3.4f) * 3.2f
            else -> 0f
        }

        // Compute target articulated pose angles based on emotion, action & speaking state
        val gestureBoost = poseOverride?.armGestureAmt ?: if (isSpeaking) 0.65f else 0f
        val targetTorsoLean = when {
            emotion == Emotion.ANGRY -> 6.5f
            emotion == Emotion.SHOCKED -> -5.0f
            emotion == Emotion.LAUGH -> -2.0f + sin(timeSec * 7.8f) * 2.2f
            action == CharacterAction.RUN -> 9.0f
            else -> 0f
        }

        val targetLeftArm = when (action) {
            CharacterAction.WALK, CharacterAction.RUN -> -sin(timeSec * walkFreq) * (walkAmp * 1.15f)
            CharacterAction.WAVE -> -132f + sin(timeSec * 9.5f) * 18f
            CharacterAction.POINT -> 14f
            else -> when {
                emotion == Emotion.SHOCKED -> -38f
                emotion == Emotion.ANGRY && isSpeaking -> -24f + sin(timeSec * 6.2f) * (12f + gestureBoost * 10f)
                isSpeaking -> 16f + sin(timeSec * 4.0f + 0.9f) * (8f + gestureBoost * 14f)
                else -> 10f + sin(timeSec * 1.9f + phaseOffset) * 2.8f
            }
        }
        val targetLeftElbow = when {
            emotion == Emotion.SHOCKED -> -54f
            emotion == Emotion.ANGRY -> -42f
            isSpeaking -> -26f + sin(timeSec * 4.6f) * (8f + gestureBoost * 10f)
            else -> -16f
        }

        val targetRightArm = when (action) {
            CharacterAction.WALK, CharacterAction.RUN -> sin(timeSec * walkFreq) * (walkAmp * 1.15f)
            CharacterAction.POINT -> -68f + sin(timeSec * 5.6f) * (7f + gestureBoost * 8f)
            CharacterAction.WAVE -> -124f + sin(timeSec * 9.5f) * 20f
            CharacterAction.SIT -> -34f
            CharacterAction.IDLE -> when {
                emotion == Emotion.SHOCKED -> -52f
                emotion == Emotion.ANGRY && isSpeaking -> -64f + sin(timeSec * 6.8f) * (12f + gestureBoost * 14f)
                emotion == Emotion.DEADPAN && !isSpeaking -> -10f
                isSpeaking -> -36f - gestureBoost * 22f + sin(timeSec * 4.8f) * (10f + gestureBoost * 12f)
                else -> -12f + sin(timeSec * 1.9f + phaseOffset) * 3.0f
            }
        }
        val targetRightElbow = when (action) {
            CharacterAction.POINT -> -14f
            CharacterAction.WAVE -> -36f + sin(timeSec * 9.5f) * 14f
            else -> when {
                emotion == Emotion.SHOCKED -> -62f
                emotion == Emotion.ANGRY && isSpeaking -> -44f + sin(timeSec * 6.8f) * 14f
                isSpeaking -> -34f - gestureBoost * 16f + sin(timeSec * 5.0f) * 12f
                else -> -20f
            }
        }

        val reactionTilt = if (isReacting) sin(timeSec * 2.2f) * 2.2f else 0f
        val targetHeadTilt = speakNodTilt + reactionTilt + when (emotion) {
            Emotion.CONFUSED -> 8.5f
            Emotion.SARCASTIC -> -5.5f
            Emotion.LAUGH -> sin(timeSec * 8.5f) * 4.5f
            Emotion.ANGRY -> 4.0f
            Emotion.SHOCKED -> -4.5f
            Emotion.DEADPAN -> 0f
        }

        // Compute natural partner eye-contact gaze in local space (+X is forward along facing direction)
        val rawGazeX = when {
            poseOverride != null -> (poseOverride.eyeGazeDir * dir) * 2.8f
            lookAtTargetX != null -> {
                val deltaStageX = (lookAtTargetX - footX) * dir
                (deltaStageX / 360f).coerceIn(-2.2f, 3.6f)
            }
            else -> 2.4f
        }
        val targetPupilGazeX = when {
            isReacting -> rawGazeX + sin(timeSec * 2.4f) * 1.2f
            emotion == Emotion.SARCASTIC -> (rawGazeX + 0.8f).coerceIn(-2.0f, 3.8f)
            else -> rawGazeX
        }

        // Smooth damped spring/lerp interpolation per character (snaps cleanly on seeks/jumps)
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
            pose.leftArmAngle = dampLerp(pose.leftArmAngle, targetLeftArm, dt, 10.5f)
            pose.leftElbowAngle = dampLerp(pose.leftElbowAngle, targetLeftElbow, dt, 11.5f)
            pose.rightArmAngle = dampLerp(pose.rightArmAngle, targetRightArm, dt, 10.5f)
            pose.rightElbowAngle = dampLerp(pose.rightElbowAngle, targetRightElbow, dt, 11.5f)
            pose.headTilt = dampLerp(pose.headTilt, targetHeadTilt, dt, 9.5f)
            pose.torsoLean = dampLerp(pose.torsoLean, targetTorsoLean, dt, 8.5f)
            pose.pupilGazeX = dampLerp(pose.pupilGazeX, targetPupilGazeX, dt, 12.0f)
        }
        pose.lastTimeSec = timeSec

        // Ground contact shadow
        fillPaint.color = Color.argb(62, 0, 0, 0)
        canvas.drawOval(RectF(-68f, -14f, 68f, 16f), fillPaint)

        // Optional explicit ground props (charpai / cycle / tractor / handpump)
        val normalizedProp = propId?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "none" }
        if (normalizedProp in setOf("charpai", "cycle", "tractor", "handpump")) {
            drawGroundProp(canvas, normalizedProp!!, timeSec)
        }

        val hipY = -148f + bobY
        val shoulderY = -268f + bobY + breath * 0.52f + laughBounce

        val leftLegAngle = when (action) {
            CharacterAction.WALK, CharacterAction.RUN -> sin(timeSec * walkFreq) * walkAmp
            CharacterAction.SIT -> -72f
            else -> 0f
        }
        val rightLegAngle = when (action) {
            CharacterAction.WALK, CharacterAction.RUN -> -sin(timeSec * walkFreq) * walkAmp
            CharacterAction.SIT -> -62f
            else -> 0f
        }

        // 1. Modular Legs (anchored at hip)
        drawLeg(canvas, -22f, hipY, leftLegAngle, rig.secondaryClothColor, rig.skinTone, action == CharacterAction.SIT)
        drawLeg(canvas, 22f, hipY, rightLegAngle, rig.secondaryClothColor, rig.skinTone, action == CharacterAction.SIT)

        // Upper body pivots smoothly around hip for natural emotional lean (angry forward lean / shocked recoil)
        canvas.save()
        canvas.translate(0f, hipY)
        canvas.rotate(pose.torsoLean)
        canvas.translate(0f, -hipY)

        // 2. Back Articulated Arm (leftArm)
        drawArticulatedArm(
            canvas = canvas,
            shoulderX = -42f,
            shoulderY = shoulderY + 14f,
            upperAngleDeg = pose.leftArmAngle,
            elbowAngleDeg = pose.leftElbowAngle,
            sleeveColor = shadeColor(rig.primaryClothColor, 0.90f),
            skinColor = shadeColor(rig.skinTone, 0.94f),
            handPropId = null,
            timeSec = timeSec
        )

        // 3. Modular Torso with clean vector shading
        drawTorso(canvas, rig, shoulderY, hipY)

        // 4. Modular Head, Eye-Contact Gaze, Dynamic Eyebrows, 6-Shape Lip-Sync Mouth & Headgear
        val headY = shoulderY - 62f + speakNodY
        canvas.save()
        canvas.translate(0f, headY)
        canvas.rotate(pose.headTilt)
        drawHead(
            canvas = canvas,
            rig = rig,
            emotion = emotion,
            mouthShape = mouthShape,
            timeSec = timeSec,
            isReacting = isReacting,
            pupilGazeX = pose.pupilGazeX,
            blinkClosedOverride = poseOverride?.blinkClosed
        )
        canvas.restore()

        // 5. Front Articulated Arm (rightArm) + Explicit Hand Prop ONLY (empty hands by default!)
        val activeHandProp = normalizedProp?.takeIf {
            it !in setOf("charpai", "cycle", "tractor", "handpump") &&
                !ScriptEntityDetector.isStageAssetId(it)
        }
        drawArticulatedArm(
            canvas = canvas,
            shoulderX = 40f,
            shoulderY = shoulderY + 15f,
            upperAngleDeg = pose.rightArmAngle,
            elbowAngleDeg = pose.rightElbowAngle,
            sleeveColor = rig.primaryClothColor,
            skinColor = rig.skinTone,
            handPropId = activeHandProp,
            timeSec = timeSec
        )

        canvas.restore()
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
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        fillPaint.color = rig.primaryClothColor
        canvas.drawRoundRect(RectF(-56f, 44f, 56f, 118f), 28f, 28f, fillPaint)
        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 5f
        canvas.drawRoundRect(RectF(-56f, 44f, 56f, 118f), 28f, 28f, strokePaint)
        drawHead(canvas, rig, emotion, mouthShape, timeSec, isReacting = false, pupilGazeX = 2.0f)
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
        canvas.rotate(angleDeg)

        val legLen = if (isSitting) 96f else 132f
        fillPaint.color = clothColor
        canvas.drawRoundRect(RectF(-17f, 0f, 17f, legLen), 12f, 12f, fillPaint)
        // Subtle leg inner shading
        fillPaint.color = shadeColor(clothColor, 0.88f)
        canvas.drawRoundRect(RectF(-17f, 4f, -4f, legLen - 4f), 8f, 8f, fillPaint)
        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 4.5f
        canvas.drawRoundRect(RectF(-17f, 0f, 17f, legLen), 12f, 12f, strokePaint)

        // Foot / chappal
        fillPaint.color = skinColor
        canvas.drawOval(RectF(-12f, legLen - 8f, 24f, legLen + 14f), fillPaint)
        fillPaint.color = Color.parseColor("#4A3525")
        canvas.drawRoundRect(RectF(-15f, legLen + 4f, 28f, legLen + 18f), 6f, 6f, fillPaint)
        canvas.restore()
    }

    private fun drawTorso(canvas: Canvas, rig: CharacterRig, shoulderY: Float, hipY: Float) {
        val torsoRect = RectF(-48f, shoulderY, 48f, hipY + 34f)
        fillPaint.color = rig.primaryClothColor
        canvas.drawRoundRect(torsoRect, 26f, 26f, fillPaint)

        // Clean vector side-shadow for 2.5D depth
        fillPaint.color = shadeColor(rig.primaryClothColor, 0.88f)
        canvas.drawRoundRect(RectF(-48f, shoulderY + 4f, -18f, hipY + 30f), 20f, 20f, fillPaint)
        // Soft shoulder highlight
        fillPaint.color = Color.argb(38, 255, 255, 255)
        canvas.drawOval(RectF(-16f, shoulderY + 6f, 38f, shoulderY + 26f), fillPaint)

        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 5f
        canvas.drawRoundRect(torsoRect, 26f, 26f, strokePaint)

        when (rig.outfitStyle) {
            OutfitStyle.NEHRU_JACKET -> {
                fillPaint.color = rig.accentColor
                canvas.drawRoundRect(RectF(-44f, shoulderY + 6f, 44f, hipY + 12f), 18f, 18f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawRect(14f, shoulderY + 34f, 32f, shoulderY + 42f, fillPaint)
                fillPaint.color = Color.parseColor("#2A2522")
                for (i in 0..2) {
                    canvas.drawCircle(0f, shoulderY + 36f + i * 26f, 4.5f, fillPaint)
                }
            }
            OutfitStyle.SAREE -> {
                val pallu = Path().apply {
                    moveTo(-44f, shoulderY + 6f)
                    lineTo(14f, shoulderY + 6f)
                    lineTo(48f, hipY + 26f)
                    lineTo(-10f, hipY + 26f)
                    close()
                }
                fillPaint.color = rig.accentColor
                canvas.drawPath(pallu, fillPaint)
                strokePaint.color = rig.secondaryClothColor
                strokePaint.strokeWidth = 6f
                canvas.drawLine(-40f, shoulderY + 10f, 44f, hipY + 22f, strokePaint)
            }
            OutfitStyle.VEST_GAMCHA -> {
                fillPaint.color = rig.accentColor
                canvas.drawRoundRect(RectF(-38f, shoulderY - 2f, -10f, hipY + 18f), 8f, 8f, fillPaint)
            }
            OutfitStyle.KHAKI_UNIFORM -> {
                fillPaint.color = Color.parseColor("#3B2818")
                canvas.drawRect(-47f, hipY - 12f, 47f, hipY + 4f, fillPaint)
                fillPaint.color = Color.parseColor("#F59E0B")
                canvas.drawRect(-12f, hipY - 12f, 12f, hipY + 4f, fillPaint)
                canvas.drawCircle(22f, shoulderY + 38f, 8f, fillPaint)
            }
            else -> {
                strokePaint.color = rig.accentColor
                strokePaint.strokeWidth = 5f
                canvas.drawLine(0f, shoulderY + 4f, 0f, shoulderY + 62f, strokePaint)
            }
        }
    }

    /**
     * Articulated 2-segment arm (upper arm + elbow pivot + forearm + hand + explicit handProp).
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
        timeSec: Float
    ) {
        canvas.save()
        canvas.translate(shoulderX, shoulderY)
        canvas.rotate(upperAngleDeg)

        // Upper arm sleeve
        fillPaint.color = sleeveColor
        canvas.drawRoundRect(RectF(-13f, -8f, 13f, 62f), 11f, 11f, fillPaint)
        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 4.2f
        canvas.drawRoundRect(RectF(-13f, -8f, 13f, 62f), 11f, 11f, strokePaint)

        // Elbow pivot -> articulated forearm + hand
        canvas.translate(0f, 56f)
        canvas.rotate(elbowAngleDeg)

        fillPaint.color = skinColor
        canvas.drawRoundRect(RectF(-10.5f, -4f, 10.5f, 54f), 9f, 9f, fillPaint)
        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 3.8f
        canvas.drawRoundRect(RectF(-10.5f, -4f, 10.5f, 54f), 9f, 9f, strokePaint)

        // Expressive palm + subtle thumb
        fillPaint.color = skinColor
        canvas.drawCircle(0f, 58f, 13.5f, fillPaint)
        canvas.drawCircle(0f, 58f, 13.5f, strokePaint)

        // Explicit hand prop ONLY (never auto-spawned!)
        if (handPropId != null) {
            canvas.save()
            canvas.translate(8f, 58f)
            drawHandProp(canvas, handPropId, timeSec)
            canvas.restore()
        }

        canvas.restore()
    }

    private fun drawHead(
        canvas: Canvas,
        rig: CharacterRig,
        emotion: Emotion,
        mouthShape: MouthShape,
        timeSec: Float,
        isReacting: Boolean,
        pupilGazeX: Float,
        blinkClosedOverride: Boolean? = null
    ) {
        // Neck + subtle chin cast shadow
        fillPaint.color = rig.skinTone
        canvas.drawRect(-16f, 38f, 16f, 66f, fillPaint)
        fillPaint.color = shadeColor(rig.skinTone, 0.84f)
        canvas.drawOval(RectF(-17f, 40f, 17f, 56f), fillPaint)

        // Ears
        fillPaint.color = rig.skinTone
        canvas.drawCircle(-52f, 0f, 12f, fillPaint)
        canvas.drawCircle(52f, 0f, 12f, fillPaint)

        // Head base oval with subtle vector shading & forehead highlight
        val headRect = RectF(-52f, -60f, 52f, 52f)
        fillPaint.color = rig.skinTone
        canvas.drawOval(headRect, fillPaint)
        // Soft shadow crescent on back edge of face
        fillPaint.color = Color.argb(30, 60, 28, 12)
        canvas.drawArc(RectF(-50f, -58f, 50f, 50f), 115f, 135f, false, fillPaint)
        // Warm forehead highlight
        fillPaint.color = Color.argb(36, 255, 250, 240)
        canvas.drawOval(RectF(-12f, -48f, 28f, -30f), fillPaint)

        // Rosy smiling cheeks on LAUGH / happy
        if (emotion == Emotion.LAUGH) {
            fillPaint.color = Color.argb(85, 239, 108, 108)
            canvas.drawOval(RectF(-38f, 4f, -16f, 18f), fillPaint)
            canvas.drawOval(RectF(20f, 4f, 42f, 18f), fillPaint)
        }

        strokePaint.color = Color.parseColor("#1D1A26")
        strokePaint.strokeWidth = 5f
        canvas.drawOval(headRect, strokePaint)

        drawHair(canvas, rig)
        drawHeadgear(canvas, rig)

        // Natural randomized per-character blink cadence (or exact UltraSmartDirector blinkClosed)
        val blinkPeriod = 3.1f + (abs(rig.id.hashCode()) % 5) * 0.37f
        val phase = (timeSec + (abs(rig.id.hashCode()) % 7) * 0.51f) % blinkPeriod
        val reactionBlink = isReacting && (((timeSec * 2.1f) % 1.0f) in 0.44f..0.52f)
        val isBlinking = emotion != Emotion.SHOCKED && (blinkClosedOverride ?: (phase > (blinkPeriod - 0.14f) || reactionBlink))
        drawEyesAndBrows(canvas, rig, emotion, isBlinking, isReacting, timeSec, pupilGazeX)

        // Glasses if present
        if (rig.hasGlasses) {
            strokePaint.color = Color.parseColor("#222228")
            strokePaint.strokeWidth = 4f
            canvas.drawCircle(-19f, -10f, 15f, strokePaint)
            canvas.drawCircle(21f, -10f, 15f, strokePaint)
            canvas.drawLine(-4f, -10f, 6f, -10f, strokePaint)
        }

        // Bindi for female village characters
        if (rig.isFemale) {
            fillPaint.color = Color.parseColor("#D62828")
            canvas.drawCircle(2f, -26f, 5f, fillPaint)
        }

        // Nose
        strokePaint.color = Color.parseColor("#7D4E32")
        strokePaint.strokeWidth = 3.5f
        canvas.drawLine(3f, -4f, 8f, 10f, strokePaint)

        // 6-Shape Lip-Sync Mouth (expressive per emotion)
        drawLipSyncMouth(canvas, mouthShape, emotion)

        drawMustache(canvas, rig)
    }

    private fun drawHair(canvas: Canvas, rig: CharacterRig) {
        fillPaint.color = rig.hairColor
        when (rig.hairStyle) {
            HairStyle.BALDING_SIDE -> {
                canvas.drawArc(RectF(-55f, -35f, -35f, 8f), 90f, 180f, true, fillPaint)
                canvas.drawArc(RectF(35f, -35f, 55f, 8f), 270f, 180f, true, fillPaint)
            }
            HairStyle.BUN_SAREE -> {
                canvas.drawArc(RectF(-53f, -64f, 53f, -6f), 180f, 180f, true, fillPaint)
                canvas.drawCircle(-48f, -22f, 20f, fillPaint)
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
            else -> {
                canvas.drawArc(RectF(-54f, -65f, 54f, -12f), 180f, 180f, true, fillPaint)
            }
        }
    }

    private fun drawHeadgear(canvas: Canvas, rig: CharacterRig) {
        when (rig.headgear) {
            Headgear.PAGDI_TURBAN -> {
                fillPaint.color = rig.accentColor
                canvas.drawOval(RectF(-60f, -86f, 60f, -32f), fillPaint)
                strokePaint.color = Color.parseColor("#1D1A26")
                strokePaint.strokeWidth = 4.5f
                canvas.drawOval(RectF(-60f, -86f, 60f, -32f), strokePaint)
                strokePaint.color = Color.parseColor("#FDE68A")
                strokePaint.strokeWidth = 4f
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
                fillPaint.color = Color.parseColor("#F7F5EE")
                canvas.drawPath(topi, fillPaint)
                strokePaint.color = Color.parseColor("#1D1A26")
                strokePaint.strokeWidth = 4f
                canvas.drawPath(topi, strokePaint)
            }
            Headgear.POLICE_CAP -> {
                fillPaint.color = Color.parseColor("#8D7B52")
                canvas.drawRoundRect(RectF(-54f, -78f, 54f, -42f), 12f, 12f, fillPaint)
                fillPaint.color = Color.parseColor("#2B2118")
                canvas.drawRect(-52f, -48f, 68f, -38f, fillPaint)
                fillPaint.color = Color.parseColor("#F59E0B")
                canvas.drawCircle(6f, -60f, 7f, fillPaint)
            }
            Headgear.SAREE_PALLU -> {
                strokePaint.color = rig.primaryClothColor
                strokePaint.strokeWidth = 14f
                canvas.drawArc(RectF(-56f, -66f, 56f, 54f), 145f, 250f, false, strokePaint)
            }
            Headgear.GAMCHA_HEAD -> {
                fillPaint.color = rig.accentColor
                canvas.drawRoundRect(RectF(-54f, -64f, 54f, -38f), 14f, 14f, fillPaint)
            }
            Headgear.MUFFLER -> {
                fillPaint.color = rig.accentColor
                canvas.drawRoundRect(RectF(-44f, 34f, 44f, 56f), 10f, 10f, fillPaint)
            }
            Headgear.NONE -> Unit
        }
    }

    private fun drawEyesAndBrows(
        canvas: Canvas,
        rig: CharacterRig,
        emotion: Emotion,
        isBlinking: Boolean,
        isReacting: Boolean,
        timeSec: Float,
        pupilGazeX: Float
    ) {
        val leftX = -18f
        val rightX = 20f
        val eyeY = -10f

        when {
            emotion == Emotion.LAUGH -> {
                // Happy squinting curved eyes (^ ^)
                strokePaint.color = Color.parseColor("#1D1A26")
                strokePaint.strokeWidth = 4.8f
                canvas.drawArc(RectF(leftX - 11f, eyeY - 7f, leftX + 11f, eyeY + 11f), 195f, 150f, false, strokePaint)
                canvas.drawArc(RectF(rightX - 11f, eyeY - 7f, rightX + 11f, eyeY + 11f), 195f, 150f, false, strokePaint)
            }
            isBlinking -> {
                strokePaint.color = Color.parseColor("#1D1A26")
                strokePaint.strokeWidth = 4.5f
                canvas.drawLine(leftX - 10f, eyeY, leftX + 10f, eyeY, strokePaint)
                canvas.drawLine(rightX - 10f, eyeY, rightX + 10f, eyeY, strokePaint)
            }
            else -> {
                // Eye radius expands on SHOCKED
                val eyeR = if (emotion == Emotion.SHOCKED) 13.0f else 10.5f
                val pupilR = if (emotion == Emotion.SHOCKED) 3.8f else 4.8f

                // Sclera + subtle outline
                fillPaint.color = Color.WHITE
                canvas.drawCircle(leftX, eyeY, eyeR, fillPaint)
                canvas.drawCircle(rightX, eyeY, eyeR, fillPaint)
                strokePaint.color = Color.argb(140, 29, 26, 38)
                strokePaint.strokeWidth = 2.2f
                canvas.drawCircle(leftX, eyeY, eyeR, strokePaint)
                canvas.drawCircle(rightX, eyeY, eyeR, strokePaint)

                // Pupils tracking conversation partner (`pupilGazeX`) + crisp catchlight specular dot
                val clampedGaze = pupilGazeX.coerceIn(-3.5f, 4.2f)
                fillPaint.color = Color.parseColor("#1A171E")
                canvas.drawCircle(leftX + clampedGaze, eyeY, pupilR, fillPaint)
                canvas.drawCircle(rightX + clampedGaze, eyeY, pupilR, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(leftX + clampedGaze - 1.4f, eyeY - 1.6f, 1.5f, fillPaint)
                canvas.drawCircle(rightX + clampedGaze - 1.4f, eyeY - 1.6f, 1.5f, fillPaint)

                // Deadpan half-lidded eyes (Sachiv Ji vibe)
                if (emotion == Emotion.DEADPAN && !isReacting) {
                    fillPaint.color = rig.skinTone
                    canvas.drawRect(leftX - 12f, eyeY - 13f, leftX + 12f, eyeY - 2f, fillPaint)
                    canvas.drawRect(rightX - 12f, eyeY - 13f, rightX + 12f, eyeY - 2f, fillPaint)
                    strokePaint.color = Color.parseColor("#1D1A26")
                    strokePaint.strokeWidth = 3.2f
                    canvas.drawLine(leftX - 10f, eyeY - 2f, leftX + 10f, eyeY - 2f, strokePaint)
                    canvas.drawLine(rightX - 10f, eyeY - 2f, rightX + 10f, eyeY - 2f, strokePaint)
                }

                // Skeptical / Sarcastic lower-eyelid squint + slight upper lid on one eye
                if (emotion == Emotion.SARCASTIC && !isReacting) {
                    fillPaint.color = rig.skinTone
                    canvas.drawRect(leftX - 12f, eyeY - 12f, leftX + 12f, eyeY - 3.5f, fillPaint)
                    canvas.drawRect(leftX - 12f, eyeY + 5f, leftX + 12f, eyeY + 12f, fillPaint)
                    canvas.drawRect(rightX - 12f, eyeY + 5.5f, rightX + 12f, eyeY + 12f, fillPaint)
                    strokePaint.color = Color.parseColor("#1D1A26")
                    strokePaint.strokeWidth = 2.8f
                    canvas.drawLine(leftX - 10f, eyeY - 3.5f, leftX + 10f, eyeY - 3.5f, strokePaint)
                }
            }
        }

        // Expressive Dynamic Eyebrows
        val browLift = if (isReacting) -6.0f - abs(sin(timeSec * 4.0f)) * 2.0f else 0f
        strokePaint.color = rig.hairColor
        strokePaint.strokeWidth = 5.2f
        when {
            isReacting -> {
                canvas.drawLine(leftX - 12f, eyeY - 19f + browLift, leftX + 10f, eyeY - 23f + browLift, strokePaint)
                canvas.drawLine(rightX - 10f, eyeY - 23f + browLift, rightX + 12f, eyeY - 18f + browLift, strokePaint)
            }
            emotion == Emotion.ANGRY -> {
                // Sharply angled V-brows + furrow line
                canvas.drawLine(leftX - 13f, eyeY - 24f, leftX + 11f, eyeY - 12f, strokePaint)
                canvas.drawLine(rightX - 11f, eyeY - 12f, rightX + 13f, eyeY - 24f, strokePaint)
                strokePaint.color = shadeColor(rig.skinTone, 0.72f)
                strokePaint.strokeWidth = 3f
                canvas.drawLine(1f, eyeY - 18f, 1f, eyeY - 10f, strokePaint)
            }
            emotion == Emotion.SHOCKED -> {
                // High wide arched brows
                canvas.drawArc(RectF(leftX - 12f, eyeY - 34f, leftX + 12f, eyeY - 16f), 195f, 150f, false, strokePaint)
                canvas.drawArc(RectF(rightX - 12f, eyeY - 34f, rightX + 12f, eyeY - 16f), 195f, 150f, false, strokePaint)
            }
            emotion == Emotion.SARCASTIC -> {
                // Signature one-flat, one-raised skeptical brow
                canvas.drawLine(leftX - 11f, eyeY - 15f, leftX + 10f, eyeY - 15f, strokePaint)
                canvas.drawArc(RectF(rightX - 12f, eyeY - 30f, rightX + 12f, eyeY - 14f), 195f, 150f, false, strokePaint)
            }
            emotion == Emotion.CONFUSED -> {
                canvas.drawLine(leftX - 11f, eyeY - 25f, leftX + 10f, eyeY - 20f, strokePaint)
                canvas.drawLine(rightX - 10f, eyeY - 14f, rightX + 11f, eyeY - 17f, strokePaint)
            }
            emotion == Emotion.LAUGH -> {
                canvas.drawArc(RectF(leftX - 12f, eyeY - 28f, leftX + 12f, eyeY - 14f), 190f, 160f, false, strokePaint)
                canvas.drawArc(RectF(rightX - 12f, eyeY - 28f, rightX + 12f, eyeY - 14f), 190f, 160f, false, strokePaint)
            }
            else -> {
                // Flat deadpan brows
                canvas.drawLine(leftX - 12f, eyeY - 17f, leftX + 11f, eyeY - 17f, strokePaint)
                canvas.drawLine(rightX - 11f, eyeY - 17f, rightX + 12f, eyeY - 17f, strokePaint)
            }
        }
    }

    private fun drawLipSyncMouth(canvas: Canvas, shape: MouthShape, emotion: Emotion) {
        val mx = 2f
        val my = 26f
        fillPaint.color = Color.parseColor("#6E1D2A")
        strokePaint.color = Color.parseColor("#2A181B")
        strokePaint.strokeWidth = 4f

        // On SHOCKED at REST, hold a clean wide open surprised O-mouth!
        val effectiveShape = if (emotion == Emotion.SHOCKED && shape == MouthShape.REST) MouthShape.O else shape

        when (effectiveShape) {
            MouthShape.REST -> {
                when (emotion) {
                    Emotion.LAUGH -> {
                        canvas.drawArc(RectF(mx - 19f, my - 11f, mx + 19f, my + 14f), 0f, 180f, true, fillPaint)
                        fillPaint.color = Color.WHITE
                        canvas.drawRect(mx - 14f, my - 1f, mx + 14f, my + 4f, fillPaint)
                        canvas.drawArc(RectF(mx - 19f, my - 11f, mx + 19f, my + 14f), 0f, 180f, false, strokePaint)
                    }
                    Emotion.ANGRY -> canvas.drawArc(RectF(mx - 15f, my, mx + 15f, my + 14f), 185f, 170f, false, strokePaint)
                    Emotion.SARCASTIC -> {
                        val smirk = Path().apply {
                            moveTo(mx - 14f, my + 3f)
                            quadTo(mx + 2f, my + 4f, mx + 17f, my - 5f)
                        }
                        canvas.drawPath(smirk, strokePaint)
                    }
                    else -> canvas.drawLine(mx - 14f, my, mx + 14f, my, strokePaint)
                }
            }
            MouthShape.A -> {
                canvas.drawOval(RectF(mx - 15f, my - 10f, mx + 15f, my + 13f), fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawRect(mx - 10f, my - 8f, mx + 10f, my - 3f, fillPaint)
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
                val r = if (emotion == Emotion.SHOCKED) 13.5f else 11f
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
        fillPaint.color = rig.hairColor
        strokePaint.color = rig.hairColor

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
                canvas.drawRoundRect(RectF(-20f, 12f, 24f, 22f), 8f, 8f, fillPaint)
            }
            MustacheStyle.PENCIL -> {
                strokePaint.strokeWidth = 3.5f
                canvas.drawLine(-16f, 16f, 20f, 16f, strokePaint)
            }
            MustacheStyle.FULL_BEARD -> {
                canvas.drawArc(RectF(-46f, 4f, 46f, 54f), 0f, 180f, true, fillPaint)
                canvas.drawRoundRect(RectF(-20f, 12f, 22f, 21f), 7f, 7f, fillPaint)
            }
            MustacheStyle.STUBBLE -> {
                fillPaint.color = Color.argb(65, Color.red(rig.hairColor), Color.green(rig.hairColor), Color.blue(rig.hairColor))
                canvas.drawArc(RectF(-44f, 10f, 44f, 50f), 15f, 150f, false, fillPaint)
            }
            MustacheStyle.NONE -> Unit
        }
    }

    private fun drawHandProp(canvas: Canvas, propId: String, timeSec: Float) {
        when (propId.lowercase()) {
            "none", "" -> Unit
            "tea_cup", "chai_cup" -> {
                val cup = Path().apply {
                    moveTo(-12f, -14f)
                    lineTo(14f, -14f)
                    lineTo(10f, 12f)
                    lineTo(-8f, 12f)
                    close()
                }
                fillPaint.color = Color.parseColor("#C86432")
                canvas.drawPath(cup, fillPaint)
                strokePaint.color = Color.argb(170, 255, 255, 255)
                strokePaint.strokeWidth = 3f
                val sway = sin(timeSec * 5f) * 4f
                canvas.drawLine(0f, -18f, sway, -34f, strokePaint)
            }
            "govt_file", "sarkari_file" -> {
                fillPaint.color = Color.parseColor("#E3C598")
                canvas.drawRoundRect(RectF(-18f, -26f, 24f, 26f), 4f, 4f, fillPaint)
                strokePaint.color = Color.parseColor("#C1121F")
                strokePaint.strokeWidth = 5f
                canvas.drawLine(-18f, 0f, 24f, 0f, strokePaint)
                canvas.drawLine(3f, -26f, 3f, 26f, strokePaint)
            }
            "lalten", "lantern" -> {
                fillPaint.color = Color.argb(90, 255, 214, 70)
                canvas.drawCircle(4f, 28f, 46f, fillPaint)
                fillPaint.color = Color.parseColor("#B91C1C")
                canvas.drawRect(-12f, 4f, 20f, 14f, fillPaint)
                canvas.drawRect(-14f, 40f, 22f, 54f, fillPaint)
                fillPaint.color = Color.parseColor("#FFE066")
                canvas.drawOval(RectF(-10f, 12f, 18f, 42f), fillPaint)
            }
            "mic_loudspeaker", "mic" -> {
                val horn = Path().apply {
                    moveTo(-4f, -6f)
                    lineTo(36f, -24f)
                    lineTo(36f, 18f)
                    lineTo(-4f, 6f)
                    close()
                }
                fillPaint.color = Color.parseColor("#F59E0B")
                canvas.drawPath(horn, fillPaint)
                fillPaint.color = Color.parseColor("#1F2937")
                canvas.drawRect(-8f, 2f, 4f, 20f, fillPaint)
            }
            "jhola" -> {
                fillPaint.color = Color.parseColor("#D4A373")
                canvas.drawRoundRect(RectF(-20f, 4f, 24f, 52f), 8f, 8f, fillPaint)
                strokePaint.color = Color.parseColor("#8D5B4C")
                strokePaint.strokeWidth = 4f
                canvas.drawArc(RectF(-14f, -16f, 18f, 16f), 180f, 180f, false, strokePaint)
            }
            "lauki", "lauki_gourd" -> {
                // Iconic lush green bottle gourd held proudly
                fillPaint.color = Color.parseColor("#65A30D")
                canvas.drawOval(RectF(-12f, -38f, 16f, 26f), fillPaint)
                fillPaint.color = Color.parseColor("#84CC16")
                canvas.drawOval(RectF(-6f, -24f, 6f, 16f), fillPaint)
                strokePaint.color = Color.parseColor("#365314")
                strokePaint.strokeWidth = 3.5f
                canvas.drawLine(2f, -38f, 5f, -48f, strokePaint)
            }
            "smartphone", "mobile_phone" -> {
                val pulse = (0.75f + 0.25f * sin(timeSec * 6f))
                fillPaint.color = Color.argb((pulse * 85).toInt(), 56, 189, 248)
                canvas.drawCircle(2f, -4f, 34f, fillPaint)
                fillPaint.color = Color.parseColor("#0F172A")
                canvas.drawRoundRect(RectF(-13f, -26f, 17f, 20f), 6f, 6f, fillPaint)
                fillPaint.color = Color.parseColor("#38BDF8")
                canvas.drawRoundRect(RectF(-10f, -21f, 14f, 13f), 3f, 3f, fillPaint)
                fillPaint.color = Color.parseColor("#22C55E")
                canvas.drawRoundRect(RectF(-7f, -16f, 11f, -9f), 2f, 2f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(2f, 16f, 2.2f, fillPaint)
            }
            "newspaper" -> {
                fillPaint.color = Color.parseColor("#F1F5F9")
                canvas.drawRoundRect(RectF(-22f, -26f, 28f, 22f), 3f, 3f, fillPaint)
                fillPaint.color = Color.parseColor("#1E293B")
                canvas.drawRect(-18f, -20f, 24f, -12f, fillPaint)
                strokePaint.color = Color.parseColor("#64748B")
                strokePaint.strokeWidth = 2.5f
                canvas.drawLine(-18f, -4f, 24f, -4f, strokePaint)
                canvas.drawLine(-18f, 4f, 20f, 4f, strokePaint)
                canvas.drawLine(-18f, 12f, 14f, 12f, strokePaint)
            }
            "torch" -> {
                // Warm flashlight beam cone + metallic torch body
                fillPaint.color = Color.argb(85, 254, 240, 138)
                val beam = Path().apply {
                    moveTo(22f, -10f)
                    lineTo(95f, -38f)
                    lineTo(95f, 24f)
                    lineTo(22f, 4f)
                    close()
                }
                canvas.drawPath(beam, fillPaint)
                fillPaint.color = Color.parseColor("#B91C1C")
                canvas.drawRoundRect(RectF(-14f, -10f, 18f, 6f), 4f, 4f, fillPaint)
                fillPaint.color = Color.parseColor("#CBD5E1")
                canvas.drawRect(14f, -12f, 24f, 8f, fillPaint)
            }
            "umbrella" -> {
                // Curved handle + black monsoon umbrella canopy overhead
                strokePaint.color = Color.parseColor("#5C4033")
                strokePaint.strokeWidth = 4.5f
                canvas.drawLine(2f, -72f, 2f, 14f, strokePaint)
                canvas.drawArc(RectF(2f, 6f, 16f, 22f), 0f, 180f, false, strokePaint)
                fillPaint.color = Color.parseColor("#1E293B")
                canvas.drawArc(RectF(-44f, -104f, 48f, -42f), 180f, 180f, true, fillPaint)
            }
            "lathi", "lathi_stick" -> {
                strokePaint.color = Color.parseColor("#92400E")
                strokePaint.strokeWidth = 8f
                canvas.drawLine(-8f, 52f, 14f, -54f, strokePaint)
                strokePaint.color = Color.parseColor("#451A03")
                strokePaint.strokeWidth = 3f
                canvas.drawLine(-4f, 22f, 2f, 20f, strokePaint)
                canvas.drawLine(3f, -12f, 9f, -14f, strokePaint)
            }
            "cash_bundle" -> {
                fillPaint.color = Color.parseColor("#86EFAC")
                canvas.drawRoundRect(RectF(-20f, -12f, 24f, 16f), 4f, 4f, fillPaint)
                fillPaint.color = Color.parseColor("#16A34A")
                canvas.drawRect(-18f, -8f, 22f, 12f, fillPaint)
                fillPaint.color = Color.parseColor("#FEF3C7")
                canvas.drawRect(-4f, -12f, 8f, 16f, fillPaint)
            }
            "sweets_box" -> {
                fillPaint.color = Color.parseColor("#DC2626")
                canvas.drawRoundRect(RectF(-22f, -14f, 26f, 18f), 5f, 5f, fillPaint)
                fillPaint.color = Color.parseColor("#FACC15")
                canvas.drawRect(-22f, -2f, 26f, 6f, fillPaint)
                canvas.drawRect(-2f, -14f, 6f, 18f, fillPaint)
            }
            "clipboard" -> {
                fillPaint.color = Color.parseColor("#92400E")
                canvas.drawRoundRect(RectF(-18f, -28f, 22f, 24f), 5f, 5f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawRect(-13f, -20f, 17f, 19f, fillPaint)
                fillPaint.color = Color.parseColor("#94A3B8")
                canvas.drawRoundRect(RectF(-6f, -31f, 10f, -22f), 3f, 3f, fillPaint)
            }
            else -> {
                val customBmp = com.example.data.CustomAssetRepository.getCachedBitmap(propId)
                    ?: UltraSmartDirector.resolveLearnedAssetBitmap(propId)
                if (customBmp != null && !customBmp.isRecycled) {
                    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(customBmp, null, RectF(-36f, -44f, 44f, 36f), bmpPaint)
                }
            }
        }
    }

    private fun drawGroundProp(canvas: Canvas, propId: String, timeSec: Float) {
        when (propId.lowercase()) {
            "charpai" -> {
                fillPaint.color = Color.parseColor("#8D5B4C")
                canvas.drawRect(-115f, -95f, 115f, -78f, fillPaint)
                canvas.drawRect(-105f, -78f, -90f, 0f, fillPaint)
                canvas.drawRect(90f, -78f, 105f, 0f, fillPaint)
                strokePaint.color = Color.parseColor("#D4A373")
                strokePaint.strokeWidth = 4f
                for (x in -95..95 step 18) {
                    canvas.drawLine(x.toFloat(), -95f, x.toFloat() + 8f, -78f, strokePaint)
                }
            }
            "cycle" -> {
                strokePaint.color = Color.parseColor("#1E293B")
                strokePaint.strokeWidth = 7f
                canvas.drawCircle(-115f, -44f, 42f, strokePaint)
                canvas.drawCircle(25f, -44f, 42f, strokePaint)
                canvas.drawLine(-115f, -44f, -52f, -92f, strokePaint)
                canvas.drawLine(-52f, -92f, 15f, -98f, strokePaint)
                canvas.drawLine(25f, -44f, 15f, -118f, strokePaint)
            }
            "handpump" -> {
                fillPaint.color = Color.parseColor("#475569")
                canvas.drawRect(-135f, -165f, -105f, 0f, fillPaint)
                canvas.drawRect(-165f, -145f, -105f, -128f, fillPaint)
                strokePaint.color = Color.parseColor("#1E293B")
                strokePaint.strokeWidth = 8f
                val pumpAngle = sin(timeSec * 4f) * 14f
                canvas.drawLine(-108f, -152f, -56f, -182f + pumpAngle, strokePaint)
            }
            "tractor" -> {
                fillPaint.color = Color.parseColor("#C0392B")
                canvas.drawRoundRect(RectF(-255f, -170f, -85f, -75f), 14f, 14f, fillPaint)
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
