package com.example.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.CameraCue
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

data class CameraFxPreset(
    val id: String,
    val zoom: Float = 1.0f,
    val durationSec: Float = 0.45f,
    val shakeAmp: Float = 0f,
    val panAmp: Float = 0f,
    val overlay: String = "none",
    val grayscale: Boolean = false,
    val badge: String? = null
)

/**
 * GramToon Camera & Overlay FX Engine.
 * Mirrors the CameraFXEngine contract:
 *  - trigger(cue, triggerTimeSec)
 *  - applyCameraTransform(canvas, width, height, activeSpeakerX, activeSpeakerY, timeSec)
 *  - renderOverlayFX(canvas, width, height, timeSec)
 */
class CameraFxEngine {

    private var presets: Map<String, CameraFxPreset> = defaultPresets()
    val cinemaRigState: CinemaDroneDirector.CameraRigState = CinemaDroneDirector.CameraRigState()
    var activeCue: CameraCue = CameraCue.WIDE_TWO_SHOT
        private set
    private var triggerTimeSec: Float = 0f
    private var isManualBwArmed: Boolean = false
    private var grayscaleLayerSaveCount: Int = -1
    private var transformSaveCount: Int = -1
    private var lastFrameBwActive: Boolean = false

    // Smooth cubic ease-in-out camera state (camX, camY, camZoom, camTilt)
    private var currentCamXNorm: Float = 0.5f
    private var currentCamYNorm: Float = 0.52f
    private var currentCamZoom: Float = 1.0f
    private var currentCamTiltDeg: Float = 0f
    private var lastFrameTimeSec: Float = -1f

    // True time-based cubic ease-in-out shot transition anchors
    private var shotFromXNorm: Float = 0.5f
    private var shotFromYNorm: Float = 0.52f
    private var shotFromZoom: Float = 1.0f
    private var shotFromTiltDeg: Float = 0f
    private var shotTargetXNorm: Float = 0.5f
    private var shotTargetYNorm: Float = 0.52f
    private var shotTargetZoom: Float = 1.0f
    private var shotTargetTiltDeg: Float = 0f
    private var shotTransitionStartSec: Float = -10f
    private var shotTransitionDurSec: Float = 0.45f

    // Legacy fallback transition anchors
    private var fromZoom: Float = 1.0f
    private var fromFocusXNorm: Float = 0.5f
    private var fromFocusYNorm: Float = 0.52f
    private var lastAppliedZoom: Float = 1.0f
    private var lastAppliedFocusXNorm: Float = 0.5f
    private var lastAppliedFocusYNorm: Float = 0.52f

    private val grayscalePaint = Paint().apply {
        val satMatrix = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.28f
        val translate = (-0.5f * contrast + 0.5f) * 255f - 8f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        satMatrix.postConcat(contrastMatrix)
        colorFilter = ColorMatrixColorFilter(satMatrix)
    }
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }

    fun loadPresets(context: Context) {
        val overrideFile = File(File(context.filesDir, "sfx_bundle/camera_fx"), "camera_fx_presets.json")
        val rawJson = when {
            overrideFile.exists() -> runCatching { overrideFile.readText() }.getOrNull()
            else -> runCatching {
                context.assets.open("camera_fx/camera_fx_presets.json").bufferedReader().use { it.readText() }
            }.getOrNull()
        } ?: return

        runCatching {
            val root = JSONObject(rawJson)
            val presetsObj = root.optJSONObject("presets") ?: return
            val map = defaultPresets().toMutableMap()
            val keys = presetsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val p = presetsObj.optJSONObject(key) ?: continue
                map[key.lowercase()] = CameraFxPreset(
                    id = key.lowercase(),
                    zoom = p.optDouble("zoom", 1.0).toFloat(),
                    durationSec = p.optDouble("duration_sec", 0.5).toFloat().coerceAtLeast(0.05f),
                    shakeAmp = p.optDouble("shake_amp", 0.0).toFloat(),
                    panAmp = p.optDouble("pan_amp", 0.0).toFloat(),
                    overlay = p.optString("overlay", "none"),
                    grayscale = p.optBoolean("grayscale", false),
                    badge = p.optString("badge", "").takeIf { it.isNotBlank() }
                )
            }
            presets = map
        }
    }

    fun trigger(cueName: String, timeSec: Float) {
        trigger(CameraCue.fromString(cueName), timeSec, explicitBwAllowed = false)
    }

    fun trigger(cue: CameraCue, timeSec: Float, explicitBwAllowed: Boolean = false) {
        if (cue != activeCue || abs(timeSec - triggerTimeSec) > 0.12f) {
            fromZoom = lastAppliedZoom
            fromFocusXNorm = lastAppliedFocusXNorm
            fromFocusYNorm = lastAppliedFocusYNorm
        }
        activeCue = cue
        triggerTimeSec = timeSec
        isManualBwArmed = (cue == CameraCue.AWKWARD_FREEZE_BW && explicitBwAllowed)
    }

    fun resetCameraState() {
        currentCamXNorm = 0.5f
        currentCamYNorm = 0.52f
        currentCamZoom = 1.0f
        currentCamTiltDeg = 0f
        shotFromXNorm = 0.5f
        shotFromYNorm = 0.52f
        shotFromZoom = 1.0f
        shotFromTiltDeg = 0f
        shotTargetXNorm = 0.5f
        shotTargetYNorm = 0.52f
        shotTargetZoom = 1.0f
        shotTargetTiltDeg = 0f
        shotTransitionStartSec = -10f
        shotTransitionDurSec = 0.45f
        lastFrameTimeSec = -1f
        isManualBwArmed = false
        lastFrameBwActive = false
        cinemaRigState.reset()
    }

    fun getPreset(cue: CameraCue): CameraFxPreset =
        presets[cue.id] ?: presets["wide_two_shot"] ?: presets["wide"] ?: CameraFxPreset("wide")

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

    data class ComputedCameraTransform(
        val focusX: Float,
        val focusY: Float,
        val zoom: Float,
        val tiltDeg: Float,
        val tx: Float,
        val ty: Float,
        val isBwActive: Boolean
    )

    /**
     * Evaluates smooth camera transform for a frame and opens the <=1.5s B&W freeze layer if armed.
     * Pair with [applyPlaneTransform] (0.3f sky, 0.7f midground, 1.0f foreground) and [endParallaxCameraScene].
     */
    fun beginParallaxCameraScene(
        canvas: Canvas,
        width: Float,
        height: Float,
        activeSpeakerX: Float,
        activeSpeakerY: Float,
        timeSec: Float,
        shotPlan: AutoCameraDirector.ShotPlan? = null
    ): ComputedCameraTransform {
        val preset = getPreset(activeCue)
        val elapsed = (timeSec - triggerTimeSec).coerceAtLeast(0f)

        val manualBwWindow = isManualBwArmed &&
            activeCue == CameraCue.AWKWARD_FREEZE_BW &&
            elapsed in 0f..1.5f
        if (isManualBwArmed && elapsed > 1.5f) {
            isManualBwArmed = false
        }
        val explicitPlanBwWindow = shotPlan != null &&
            shotPlan.isExplicitBwWindowActive &&
            shotPlan.bwFreezeElapsedSec in 0f..1.5f
        val isBwActive = explicitPlanBwWindow || (shotPlan == null && manualBwWindow)
        lastFrameBwActive = isBwActive

        grayscaleLayerSaveCount = if (isBwActive) {
            canvas.saveLayer(0f, 0f, width, height, grayscalePaint)
        } else {
            -1
        }
        transformSaveCount = -1

        if (shotPlan != null) {
            val jumped = lastFrameTimeSec < 0f || abs(timeSec - lastFrameTimeSec) > 0.75f || timeSec < lastFrameTimeSec - 0.05f
            lastFrameTimeSec = timeSec

            val desiredX = shotPlan.targetXNorm.coerceIn(0.18f, 0.82f)
            val desiredY = shotPlan.targetYNorm.coerceIn(0.28f, 0.72f)
            val desiredZoom = shotPlan.targetZoom.coerceIn(1.00f, 1.56f)
            val desiredTilt = shotPlan.targetTiltDeg.coerceIn(-2.4f, 2.4f)
            val easeDur = shotPlan.easeDurationSec.coerceIn(0.22f, 0.88f)

            if (jumped) {
                currentCamXNorm = desiredX
                currentCamYNorm = desiredY
                currentCamZoom = desiredZoom
                currentCamTiltDeg = desiredTilt
                shotFromXNorm = desiredX
                shotFromYNorm = desiredY
                shotFromZoom = desiredZoom
                shotFromTiltDeg = desiredTilt
                shotTargetXNorm = desiredX
                shotTargetYNorm = desiredY
                shotTargetZoom = desiredZoom
                shotTargetTiltDeg = desiredTilt
                shotTransitionStartSec = timeSec - easeDur
                shotTransitionDurSec = easeDur
            } else {
                val targetChanged = abs(desiredX - shotTargetXNorm) > 0.015f ||
                    abs(desiredY - shotTargetYNorm) > 0.015f ||
                    abs(desiredZoom - shotTargetZoom) > 0.015f ||
                    abs(desiredTilt - shotTargetTiltDeg) > 0.12f
                if (targetChanged) {
                    shotFromXNorm = currentCamXNorm
                    shotFromYNorm = currentCamYNorm
                    shotFromZoom = currentCamZoom
                    shotFromTiltDeg = currentCamTiltDeg
                    shotTargetXNorm = desiredX
                    shotTargetYNorm = desiredY
                    shotTargetZoom = desiredZoom
                    shotTargetTiltDeg = desiredTilt
                    shotTransitionStartSec = timeSec
                    shotTransitionDurSec = easeDur
                }
                val transProgress = ((timeSec - shotTransitionStartSec) / shotTransitionDurSec.coerceAtLeast(0.18f)).coerceIn(0f, 1f)
                val cubicT = easeInOutCubic(transProgress)
                currentCamXNorm = lerp(shotFromXNorm, shotTargetXNorm, cubicT).coerceIn(0.18f, 0.82f)
                currentCamYNorm = lerp(shotFromYNorm, shotTargetYNorm, cubicT).coerceIn(0.28f, 0.72f)
                currentCamZoom = lerp(shotFromZoom, shotTargetZoom, cubicT).coerceIn(1.00f, 1.56f)
                currentCamTiltDeg = lerp(shotFromTiltDeg, shotTargetTiltDeg, cubicT).coerceIn(-2.4f, 2.4f)
            }

            val focusX = currentCamXNorm * width
            val focusY = currentCamYNorm * height

            // Subtle cinema handheld camera micro-drift (breathing life into every frame without motion sickness)
            val driftScale = if (isBwActive) 0f else 1f
            var extraTx = sin(timeSec * 0.85f) * 3.4f * driftScale
            var extraTy = cos(timeSec * 1.15f) * 2.2f * driftScale
            var extraRot = sin(timeSec * 0.55f) * 0.14f * driftScale

            val progress = (elapsed / preset.durationSec.coerceAtLeast(0.18f)).coerceIn(0f, 1f)
            val easeOutCubic = 1f - (1f - progress) * (1f - progress) * (1f - progress)

            when (activeCue) {
                CameraCue.WHIP_PAN_REACTION -> {
                    val whipDecay = (1f - easeOutCubic)
                    val direction = if (shotPlan.targetXNorm >= 0.5f) 1f else -1f
                    extraTx += direction * preset.panAmp * 0.50f * whipDecay
                }
                CameraCue.COMIC_SHAKE, CameraCue.SHAKE -> {
                    val decay = exp(-elapsed * 3.8).toFloat().coerceIn(0.08f, 1f)
                    extraTx += sin(timeSec * 58f) * preset.shakeAmp * decay
                    extraTy += cos(timeSec * 73f) * (preset.shakeAmp * 0.72f) * decay
                    extraRot += sin(timeSec * 44f) * 1.4f * decay
                }
                CameraCue.RAIN_STORM_OVERLAY -> {
                    extraTx += sin(timeSec * 19f) * preset.shakeAmp
                }
                CameraCue.NIGHT_FIREFLIES_FX -> {
                    extraTx += sin(timeSec * 0.5f) * (preset.panAmp * 0.6f)
                }
                CameraCue.SPEED_LINES_RUN -> {
                    extraTx += sin(timeSec * 52f) * preset.shakeAmp
                    extraTy += cos(timeSec * 64f) * (preset.shakeAmp * 0.65f)
                }
                else -> Unit
            }

            val maxSafeTx = width * 0.10f
            val maxSafeTy = height * 0.08f
            val safeTx = extraTx.coerceIn(-maxSafeTx, maxSafeTx)
            val safeTy = extraTy.coerceIn(-maxSafeTy, maxSafeTy)
            val totalTilt = (currentCamTiltDeg + extraRot).coerceIn(-2.8f, 2.8f)

            lastAppliedZoom = currentCamZoom
            lastAppliedFocusXNorm = currentCamXNorm
            lastAppliedFocusYNorm = currentCamYNorm

            return ComputedCameraTransform(
                focusX = focusX,
                focusY = focusY,
                zoom = currentCamZoom,
                tiltDeg = totalTilt,
                tx = safeTx,
                ty = safeTy,
                isBwActive = isBwActive
            )
        }

        val fallbackFocusX = activeSpeakerX.coerceIn(0.18f * width, 0.82f * width)
        val fallbackFocusY = activeSpeakerY.coerceIn(0.28f * height, 0.72f * height)
        return ComputedCameraTransform(
            focusX = fallbackFocusX,
            focusY = fallbackFocusY,
            zoom = preset.zoom.coerceIn(1.0f, 1.56f),
            tiltDeg = 0f,
            tx = 0f,
            ty = 0f,
            isBwActive = isBwActive
        )
    }

    /**
     * Applies depth-scaled camera transform for a 2.5D parallax plane:
     * `0.30f` (distant sky/clouds/hills), `0.70f` (midground buildings), `1.0f` (foreground cast + props).
     */
    fun applyPlaneTransform(
        canvas: Canvas,
        transform: ComputedCameraTransform,
        parallaxFactor: Float
    ): Int {
        val saveCount = canvas.save()
        val f = parallaxFactor.coerceIn(0f, 1.25f)
        val planeZoom = 1f + (transform.zoom - 1f) * f
        if (abs(planeZoom - 1.0f) > 0.001f) {
            canvas.scale(planeZoom, planeZoom, transform.focusX, transform.focusY)
        }
        val planeTilt = transform.tiltDeg * f
        if (abs(planeTilt) > 0.02f) {
            canvas.rotate(planeTilt, transform.focusX, transform.focusY)
        }
        val planeTx = transform.tx * f
        val planeTy = transform.ty * f
        if (abs(planeTx) > 0.1f || abs(planeTy) > 0.1f) {
            canvas.translate(planeTx, planeTy)
        }
        return saveCount
    }

    fun endParallaxCameraScene(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeSec: Float,
        shotPlan: AutoCameraDirector.ShotPlan? = null
    ) {
        renderOverlayFX(canvas, width, height, timeSec, shotPlan)
    }

    /**
     * Called BEFORE drawing background & characters.
     * Integrates AutoCameraDirector.ShotPlan for smooth eased cinematography (`camX`, `camY`, `camZoom`, `camTilt`),
     * plus dramatic overlays (comic shake, whip pan, rain tremor) and a strictly 1.5s-capped explicit B&W freeze layer.
     */
    fun applyCameraTransform(
        canvas: Canvas,
        width: Float,
        height: Float,
        activeSpeakerX: Float,
        activeSpeakerY: Float,
        timeSec: Float,
        shotPlan: AutoCameraDirector.ShotPlan? = null
    ) {
        if (shotPlan != null) {
            val computed = beginParallaxCameraScene(
                canvas = canvas,
                width = width,
                height = height,
                activeSpeakerX = activeSpeakerX,
                activeSpeakerY = activeSpeakerY,
                timeSec = timeSec,
                shotPlan = shotPlan
            )
            transformSaveCount = applyPlaneTransform(canvas, computed, parallaxFactor = 1.0f)
            return
        }

        val preset = getPreset(activeCue)
        val elapsed = (timeSec - triggerTimeSec).coerceAtLeast(0f)

        // STRICT B&W FREEZE GUARD:
        // NEVER triggers automatically! Only activates when explicitly requested via `[cam: awkward_freeze_bw]`
        // (or explicit live button) and strictly capped to <= 1.5 seconds, then auto-resets immediately!
        val manualBwWindow = isManualBwArmed &&
            activeCue == CameraCue.AWKWARD_FREEZE_BW &&
            elapsed in 0f..1.5f
        if (isManualBwArmed && elapsed > 1.5f) {
            isManualBwArmed = false
        }
        val explicitPlanBwWindow = shotPlan != null &&
            shotPlan.isExplicitBwWindowActive &&
            shotPlan.bwFreezeElapsedSec in 0f..1.5f
        val isBwActive = explicitPlanBwWindow || (shotPlan == null && manualBwWindow)
        lastFrameBwActive = isBwActive

        // Only open grayscale saveLayer when inside the strict <= 1.5s explicit B&W window!
        grayscaleLayerSaveCount = if (isBwActive) {
            canvas.saveLayer(0f, 0f, width, height, grayscalePaint)
        } else {
            -1
        }

        transformSaveCount = canvas.save()

        // Legacy fallback when shotPlan is omitted
        val transitionDur = preset.durationSec.coerceAtLeast(0.18f)
        val progress = (elapsed / transitionDur).coerceIn(0f, 1f)
        val smoothT = easeInOutCubic(progress)
        val easeOutCubic = 1f - (1f - progress) * (1f - progress) * (1f - progress)

        val targetFocusXNorm = when (activeCue) {
            CameraCue.WIDE, CameraCue.WIDE_TWO_SHOT, CameraCue.PAN, CameraCue.RAIN_STORM_OVERLAY, CameraCue.NIGHT_FIREFLIES_FX -> 0.5f
            CameraCue.ZOOM_LEFT_SPEAKER -> (activeSpeakerX / width).coerceIn(0.18f, 0.45f)
            CameraCue.ZOOM_RIGHT_SPEAKER -> (activeSpeakerX / width).coerceIn(0.55f, 0.82f)
            else -> (activeSpeakerX / width).coerceIn(0.16f, 0.84f)
        }
        val targetFocusYNorm = (activeSpeakerY / height).coerceIn(0.28f, 0.72f)

        val focusXNorm = lerp(fromFocusXNorm, targetFocusXNorm, smoothT)
        val focusYNorm = lerp(fromFocusYNorm, targetFocusYNorm, smoothT)
        val focusX = focusXNorm * width
        val focusY = focusYNorm * height

        var appliedZoom = 1.0f

        when (activeCue) {
            CameraCue.WIDE, CameraCue.WIDE_TWO_SHOT, CameraCue.DRONE_ESTABLISHING, CameraCue.STEADICAM_ORBIT -> {
                appliedZoom = lerp(fromZoom, preset.zoom, smoothT)
                if (abs(appliedZoom - 1.0f) > 0.002f) {
                    canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
                }
            }
            CameraCue.ZOOM_LEFT_SPEAKER, CameraCue.ZOOM_RIGHT_SPEAKER, CameraCue.ZOOM_SPEAKER,
            CameraCue.OTS_LEFT, CameraCue.OTS_RIGHT, CameraCue.FACE_ZOOM, CameraCue.LOW_ANGLE_DRAMA -> {
                appliedZoom = lerp(fromZoom, preset.zoom, smoothT)
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
            }
            CameraCue.DEADPAN_ZOOM_IN, CameraCue.DEADPAN_STARE -> {
                appliedZoom = lerp(fromZoom.coerceAtLeast(1.04f), preset.zoom, smoothT)
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
            }
            CameraCue.REACTION_CUT_TO -> {
                appliedZoom = lerp(fromZoom, preset.zoom, easeOutCubic)
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
            }
            CameraCue.WHIP_PAN_REACTION -> {
                val whipDecay = (1f - easeOutCubic)
                val direction = if (targetFocusXNorm >= 0.5f) 1f else -1f
                val slideX = direction * preset.panAmp * whipDecay
                appliedZoom = lerp(fromZoom.coerceAtLeast(1.10f), preset.zoom, easeOutCubic)
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
                canvas.translate(slideX, 0f)
            }
            CameraCue.COMIC_SHAKE, CameraCue.SHAKE -> {
                val decay = exp(-elapsed * 3.8).toFloat().coerceIn(0.12f, 1f)
                val sx = sin(timeSec * 58f) * preset.shakeAmp * decay
                val sy = cos(timeSec * 73f) * (preset.shakeAmp * 0.72f) * decay
                val rot = sin(timeSec * 44f) * 1.4f * decay
                appliedZoom = lerp(fromZoom, preset.zoom, easeOutCubic)
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
                canvas.rotate(rot, width * 0.5f, height * 0.5f)
                canvas.translate(sx, sy)
            }
            CameraCue.AWKWARD_FREEZE_BW -> {
                appliedZoom = lerp(fromZoom.coerceAtLeast(1.18f), if (isBwActive) preset.zoom else 1.20f, smoothT)
                val tilt = if (isBwActive) -2.0f * smoothT else 0f
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
                if (abs(tilt) > 0.02f) canvas.rotate(tilt, focusX, focusY)
            }
            CameraCue.RAIN_STORM_OVERLAY -> {
                val tremorX = sin(timeSec * 19f) * preset.shakeAmp
                appliedZoom = lerp(fromZoom, preset.zoom, smoothT)
                canvas.scale(appliedZoom, appliedZoom, width * 0.5f, height * 0.5f)
                canvas.translate(tremorX, 0f)
            }
            CameraCue.NIGHT_FIREFLIES_FX -> {
                val driftX = sin(timeSec * 0.5f) * preset.panAmp
                appliedZoom = lerp(fromZoom, preset.zoom, smoothT)
                canvas.scale(appliedZoom, appliedZoom, width * 0.5f, height * 0.5f)
                canvas.translate(driftX, 0f)
            }
            CameraCue.SPEED_LINES_RUN -> {
                val rumbleX = sin(timeSec * 52f) * preset.shakeAmp
                val rumbleY = cos(timeSec * 64f) * (preset.shakeAmp * 0.65f)
                appliedZoom = lerp(fromZoom, preset.zoom, smoothT)
                canvas.scale(appliedZoom, appliedZoom, focusX, focusY)
                canvas.translate(rumbleX, rumbleY)
            }
            CameraCue.PAN -> {
                val panX = sin(timeSec * 0.65f) * preset.panAmp
                appliedZoom = lerp(fromZoom, preset.zoom, smoothT)
                canvas.scale(appliedZoom, appliedZoom, width * 0.5f, height * 0.5f)
                canvas.translate(panX, 0f)
            }
        }

        lastAppliedZoom = appliedZoom
        lastAppliedFocusXNorm = focusXNorm
        lastAppliedFocusYNorm = focusYNorm
    }

    /**
     * Ends the camera transform (and ALWAYS restores any grayscale layer so color mode NEVER gets stuck!)
     * then renders post-character screen-space Overlay FX!
     */
    fun renderOverlayFX(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeSec: Float,
        shotPlan: AutoCameraDirector.ShotPlan? = null
    ) {
        if (transformSaveCount >= 0) {
            canvas.restoreToCount(transformSaveCount)
            transformSaveCount = -1
        }
        // ALWAYS auto-reset grayscale layer immediately after drawing scene so video NEVER stays B&W!
        if (grayscaleLayerSaveCount >= 0) {
            canvas.restoreToCount(grayscaleLayerSaveCount)
            grayscaleLayerSaveCount = -1
        }

        val preset = getPreset(activeCue)
        val elapsed = (timeSec - triggerTimeSec).coerceAtLeast(0f)
        val bwActive = lastFrameBwActive
        lastFrameBwActive = false
        val isVerticalPortrait = height > width

        val effectiveOverlay = when {
            preset.overlay == "awkward_bw_frame" && !bwActive -> "soft_vignette"
            isVerticalPortrait && (preset.overlay == "whip_blur_streaks" || preset.overlay == "impact_flash") -> "soft_vignette"
            else -> preset.overlay
        }

        when (effectiveOverlay) {
            "deadpan_vignette", "soft_vignette" -> {
                val alpha = when {
                    bwActive -> 192
                    effectiveOverlay == "deadpan_vignette" -> 165
                    else -> 92
                }
                drawVignette(canvas, width, height, alpha)
                if (bwActive) {
                    val bwElapsed = shotPlan?.bwFreezeElapsedSec ?: elapsed
                    val flash = (exp(-bwElapsed * 11.0) * 115).toInt().coerceIn(0, 120)
                    if (flash > 4) {
                        overlayPaint.shader = null
                        overlayPaint.color = Color.argb(flash, 255, 255, 255)
                        canvas.drawRect(0f, 0f, width, height, overlayPaint)
                    }
                }
            }
            "whip_blur_streaks" -> {
                val streakStrength = exp(-elapsed * 5.2).toFloat().coerceIn(0f, 1f)
                if (streakStrength > 0.04f) {
                    linePaint.color = Color.argb((streakStrength * 165).toInt(), 255, 248, 225)
                    linePaint.strokeWidth = 7f
                    for (i in 0 until 22) {
                        val y = (i / 22f) * height + sin(i * 1.7f) * 18f
                        val xStart = ((i * 211f + timeSec * 3600f) % (width + 400f)) - 200f
                        canvas.drawLine(xStart, y, xStart + 280f * streakStrength, y, linePaint)
                    }
                }
                drawVignette(canvas, width, height, 115)
            }
            "impact_flash" -> {
                val flashAlpha = (exp(-elapsed * 7.5) * 145).toInt().coerceIn(0, 150)
                if (flashAlpha > 4) {
                    overlayPaint.shader = null
                    overlayPaint.color = Color.argb(flashAlpha, 255, 224, 130)
                    canvas.drawRect(0f, 0f, width, height, overlayPaint)
                }
                drawSpeedLines(canvas, width, height, timeSec, intensity = exp(-elapsed * 3.0).toFloat().coerceIn(0.18f, 0.9f), warmColor = true)
            }
            "awkward_bw_frame" -> {
                // Strictly inside <= 1.5s explicit B&W freeze window
                val bwElapsed = shotPlan?.bwFreezeElapsedSec ?: elapsed
                drawVignette(canvas, width, height, 200)
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(220, 245, 245, 245)
                    style = Paint.Style.STROKE
                    strokeWidth = 14f
                }
                canvas.drawRect(22f, 22f, width - 22f, height - 22f, borderPaint)
                val flash = (exp(-bwElapsed * 9.0) * 160).toInt().coerceIn(0, 160)
                if (flash > 5) {
                    overlayPaint.shader = null
                    overlayPaint.color = Color.argb(flash, 255, 255, 255)
                    canvas.drawRect(0f, 0f, width, height, overlayPaint)
                }
            }
            "rain_storm" -> {
                overlayPaint.shader = null
                overlayPaint.color = Color.argb(72, 16, 28, 48)
                canvas.drawRect(0f, 0f, width, height, overlayPaint)

                linePaint.color = Color.argb(175, 195, 232, 255)
                linePaint.strokeWidth = 3.2f
                for (i in 0 until 130) {
                    val rx = ((i * 89f + timeSec * 720f) % (width + 240f)) - 120f
                    val ry = ((i * 131f + timeSec * 1680f) % (height + 160f)) - 80f
                    canvas.drawLine(rx, ry, rx - 30f, ry + 78f, linePaint)
                }

                val lightningPhase = (timeSec * 0.7f) % 1f
                if (lightningPhase < 0.045f || (lightningPhase in 0.07f..0.095f)) {
                    overlayPaint.color = Color.argb(115, 235, 245, 255)
                    canvas.drawRect(0f, 0f, width, height, overlayPaint)
                }
            }
            "night_fireflies" -> {
                overlayPaint.shader = null
                for (i in 0 until 42) {
                    val fx = (width * 0.05f) + ((i * 173f + sin(timeSec * 0.9f + i) * 70f) % (width * 0.9f))
                    val fy = (height * 0.14f) + ((i * 109f + cos(timeSec * 1.15f + i * 1.4f) * 52f) % (height * 0.68f))
                    val pulse = (0.35f + 0.65f * abs(sin(timeSec * 2.4f + i * 0.8f)))
                    overlayPaint.color = Color.argb((pulse * 72).toInt(), 255, 230, 95)
                    canvas.drawCircle(fx, fy, 22f * pulse, overlayPaint)
                    overlayPaint.color = Color.argb((pulse * 245).toInt(), 255, 252, 180)
                    canvas.drawCircle(fx, fy, 5.5f, overlayPaint)
                }
            }
            "speed_lines" -> {
                drawSpeedLines(canvas, width, height, timeSec, intensity = 0.92f, warmColor = false)
                drawVignette(canvas, width, height, 68)
            }
            else -> {
                // Soft cinematic edge vignette on every frame (gently deepens on close-ups without obstructing subtitles)
                val zoomBoost = ((currentCamZoom - 1.0f) * 75f).toInt().coerceIn(0, 42)
                drawVignette(canvas, width, height, 54 + zoomBoost)
            }
        }

        // Shocked / record_scratch subtle radial comic speed-lines around outer frame edges for 0.8s
        if (shotPlan?.isShockedSpeedLinesActive == true &&
            effectiveOverlay != "speed_lines" &&
            effectiveOverlay != "impact_flash"
        ) {
            val sElapsed = shotPlan.shockedSpeedLinesElapsedSec.coerceIn(0f, 0.8f)
            val fadeIn = (sElapsed / 0.08f).coerceIn(0f, 1f)
            val fadeOut = (1f - ((sElapsed - 0.16f) / 0.64f).coerceIn(0f, 1f))
            val edgeIntensity = (fadeIn * fadeOut * 0.72f).coerceIn(0f, 0.75f)
            if (edgeIntensity > 0.04f) {
                drawEdgeShockSpeedLines(canvas, width, height, timeSec, edgeIntensity)
            }
        }
        // Broadcast-clean export: NEVER draw debug/HUD FX badges onto the Canvas!
        // Status pills live strictly in the editor Compose UI outside the video render pipeline.
    }

    private var cachedVignetteW = -1f
    private var cachedVignetteH = -1f
    private var cachedVignetteAlpha = -1
    private var cachedVignetteShader: RadialGradient? = null

    private fun drawVignette(canvas: Canvas, width: Float, height: Float, edgeAlpha: Int) {
        if (cachedVignetteShader == null ||
            cachedVignetteW != width ||
            cachedVignetteH != height ||
            cachedVignetteAlpha != edgeAlpha
        ) {
            val cx = width * 0.5f
            val cy = height * 0.5f
            val radius = maxOf(width, height) * 0.68f
            cachedVignetteShader = RadialGradient(
                cx, cy, radius,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(edgeAlpha, 8, 6, 16)),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
            cachedVignetteW = width
            cachedVignetteH = height
            cachedVignetteAlpha = edgeAlpha
        }
        overlayPaint.shader = cachedVignetteShader
        canvas.drawRect(0f, 0f, width, height, overlayPaint)
        overlayPaint.shader = null
    }

    private fun drawSpeedLines(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeSec: Float,
        intensity: Float,
        warmColor: Boolean
    ) {
        val cx = width * 0.5f
        val cy = height * 0.48f
        val outerR = width * 0.72f
        val count = 44
        val phaseShift = timeSec * 14f

        for (i in 0 until count) {
            val angle = (i.toDouble() / count) * 2.0 * PI + sin(i * 3.1 + phaseShift) * 0.03
            val innerFactor = 0.34f + 0.14f * abs(sin(i * 1.9f + phaseShift))
            val innerR = width * innerFactor
            val x1 = cx + cos(angle).toFloat() * innerR
            val y1 = cy + sin(angle).toFloat() * innerR * 0.72f
            val x2 = cx + cos(angle).toFloat() * outerR
            val y2 = cy + sin(angle).toFloat() * outerR * 0.72f

            linePaint.strokeWidth = if (i % 3 == 0) 9f else 4.5f
            linePaint.color = if (warmColor && i % 2 == 0) {
                Color.argb((intensity * 195).toInt(), 255, 200, 56)
            } else {
                Color.argb((intensity * 180).toInt(), 255, 255, 255)
            }
            canvas.drawLine(x1, y1, x2, y2, linePaint)
        }
    }

    /**
     * Subtle radial comic speed-lines strictly along the outer frame border (leaving character faces clear)
     * triggered for 0.8s on `SHOCKED` reactions or `record_scratch` SFX.
     */
    private fun drawEdgeShockSpeedLines(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeSec: Float,
        intensity: Float
    ) {
        val cx = width * 0.5f
        val cy = height * 0.46f
        val outerR = maxOf(width, height) * 0.74f
        val count = 36
        val phaseShift = timeSec * 16f

        for (i in 0 until count) {
            val angle = (i.toDouble() / count) * 2.0 * PI + sin(i * 2.7 + phaseShift) * 0.025
            val innerFactor = 0.43f + 0.09f * abs(sin(i * 1.7f + phaseShift))
            val innerR = maxOf(width, height) * innerFactor
            val x1 = cx + cos(angle).toFloat() * innerR
            val y1 = cy + sin(angle).toFloat() * innerR * 0.66f
            val x2 = cx + cos(angle).toFloat() * outerR
            val y2 = cy + sin(angle).toFloat() * outerR * 0.66f

            linePaint.strokeWidth = if (i % 3 == 0) 6.5f else 3.2f
            linePaint.color = if (i % 4 == 0) {
                Color.argb((intensity * 155).toInt(), 180, 232, 255)
            } else {
                Color.argb((intensity * 145).toInt(), 255, 255, 255)
            }
            canvas.drawLine(x1, y1, x2, y2, linePaint)
        }
    }

    companion object {
        fun pairedSfxForCue(cue: CameraCue): String? = when (cue) {
            CameraCue.DEADPAN_ZOOM_IN, CameraCue.REACTION_CUT_TO -> "dramatic_thud"
            CameraCue.WHIP_PAN_REACTION -> "whoosh_pan"
            CameraCue.COMIC_SHAKE, CameraCue.SHAKE -> "slap_comic"
            CameraCue.AWKWARD_FREEZE_BW -> "record_scratch"
            CameraCue.RAIN_STORM_OVERLAY -> "thunder_rumble"
            CameraCue.NIGHT_FIREFLIES_FX -> "crickets_night"
            CameraCue.SPEED_LINES_RUN -> "boing_spring"
            else -> null
        }

        private fun defaultPresets(): Map<String, CameraFxPreset> = mapOf(
            "wide" to CameraFxPreset("wide", 1.0f, 0.55f, 0f, 0f, "none"),
            "wide_two_shot" to CameraFxPreset("wide_two_shot", 1.0f, 0.55f, 0f, 0f, "none"),
            "zoom_left_speaker" to CameraFxPreset("zoom_left_speaker", 1.34f, 0.58f, 0f, 0f, "soft_vignette"),
            "zoom_right_speaker" to CameraFxPreset("zoom_right_speaker", 1.34f, 0.58f, 0f, 0f, "soft_vignette"),
            "zoom_speaker" to CameraFxPreset("zoom_speaker", 1.34f, 0.55f, 0f, 0f, "soft_vignette"),
            "deadpan_zoom_in" to CameraFxPreset("deadpan_zoom_in", 1.56f, 1.15f, 0f, 0f, "deadpan_vignette", false, "DEADPAN ZOOM"),
            "reaction_cut_to" to CameraFxPreset("reaction_cut_to", 1.48f, 0.42f, 0f, 0f, "deadpan_vignette", false, "REACTION CUT"),
            "whip_pan_reaction" to CameraFxPreset("whip_pan_reaction", 1.44f, 0.36f, 4f, 240f, "whip_blur_streaks", false, "WHIP-PAN REACTION"),
            "comic_shake" to CameraFxPreset("comic_shake", 1.20f, 0.55f, 24f, 0f, "impact_flash", false, "COMIC SHOCK!"),
            "shake" to CameraFxPreset("shake", 1.16f, 0.5f, 18f, 0f, "impact_flash"),
            "awkward_freeze_bw" to CameraFxPreset("awkward_freeze_bw", 1.44f, 1.35f, 0f, 0f, "awkward_bw_frame", true, "AWKWARD FREEZE"),
            "rain_storm_overlay" to CameraFxPreset("rain_storm_overlay", 1.06f, 1.8f, 3f, 0f, "rain_storm", false, "MONSOON STORM"),
            "night_fireflies_fx" to CameraFxPreset("night_fireflies_fx", 1.08f, 1.8f, 0f, 24f, "night_fireflies"),
            "speed_lines_run" to CameraFxPreset("speed_lines_run", 1.24f, 0.8f, 9f, 60f, "speed_lines", false, "BHAAG RE!"),
            "pan" to CameraFxPreset("pan", 1.10f, 1.8f, 0f, 85f, "none")
        )
    }
}
