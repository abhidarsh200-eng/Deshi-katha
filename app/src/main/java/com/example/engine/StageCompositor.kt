package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.data.VillagePackRepository
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.CinemaCameraAngle
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomStageAsset
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.FacingMode
import com.example.model.IntroConfig
import com.example.model.MouthShape
import com.example.model.StageRenderMode
import com.example.model.TimelineSegment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object StageCompositor {

    private class CompositorPaintState {
        val subtitleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 10, 10, 16)
        }
        val subtitleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFDF8")
            textSize = 38f
            textAlign = Paint.Align.CENTER
            setShadowLayer(4f, 0f, 2f, Color.argb(210, 0, 0, 0))
        }
        val grayscaleLayerPaint = Paint().apply {
            val cm = android.graphics.ColorMatrix().apply { setSaturation(0f) }
            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
        }
        val transitionDipPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.rgb(6, 6, 10)
        }
        val subtitleBgRect = RectF()
        val disclaimerBgPaint = Paint().apply { color = Color.BLACK }
        val disclaimerHeadingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        val disclaimerDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.5f
        }
        val disclaimerBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 38f
            textAlign = Paint.Align.CENTER
        }
        val titleCardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        var cachedTitleTheme: com.example.model.TitleCardAccentTheme? = null
        var cachedTitleIsPortrait: Boolean? = null
        var cachedTitleShader: LinearGradient? = null
        val titleCardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val titleCardBorderRect = RectF(84f, 64f, 1920f - 84f, 1080f - 64f)
        val titleCardPresentsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.16f
        }
        val titleCardTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val titleCardSubtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFakeBoldText = false
            textAlign = Paint.Align.CENTER
        }
        val titleCardRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
        }
        val titleCardGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val titleCardLogoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val titleCardRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val titleCardDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val titleCardClipPath = Path()
        val titleCardLogoDstRect = RectF()
        val watermarkShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 4, 6, 14)
            style = Paint.Style.FILL
        }
        val watermarkBmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val watermarkRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 255, 198, 66)
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        val watermarkClipPath = Path()
        val watermarkDstRect = RectF()
        val watermarkTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 253, 245)
            textSize = 20f
            isFakeBoldText = true
            textAlign = Paint.Align.LEFT
        }
        val watermarkBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(95, 10, 10, 16) }
        val watermarkBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        val watermarkEmblemPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val watermarkMonogramPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1200")
            textSize = 12.5f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val cinemaGradePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val cinemaVignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        var cachedVignetteW: Float = -1f
        var cachedVignetteH: Float = -1f
        var cachedVignetteShader: RadialGradient? = null
    }

    private val paintState = ThreadLocal.withInitial { CompositorPaintState() }
    private val subtitleBgPaint: Paint get() = paintState.get()!!.subtitleBgPaint
    private val subtitleTextPaint: Paint get() = paintState.get()!!.subtitleTextPaint
    private val grayscaleLayerPaint: Paint get() = paintState.get()!!.grayscaleLayerPaint
    private val transitionDipPaint: Paint get() = paintState.get()!!.transitionDipPaint
    private val subtitleBgRect: RectF get() = paintState.get()!!.subtitleBgRect
    private val disclaimerBgPaint: Paint get() = paintState.get()!!.disclaimerBgPaint
    private val disclaimerHeadingPaint: Paint get() = paintState.get()!!.disclaimerHeadingPaint
    private val disclaimerDividerPaint: Paint get() = paintState.get()!!.disclaimerDividerPaint
    private val disclaimerBodyPaint: Paint get() = paintState.get()!!.disclaimerBodyPaint
    private val titleCardBgPaint: Paint get() = paintState.get()!!.titleCardBgPaint
    private var cachedTitleTheme: com.example.model.TitleCardAccentTheme?
        get() = paintState.get()!!.cachedTitleTheme
        set(value) { paintState.get()!!.cachedTitleTheme = value }
    private var cachedTitleIsPortrait: Boolean?
        get() = paintState.get()!!.cachedTitleIsPortrait
        set(value) { paintState.get()!!.cachedTitleIsPortrait = value }
    private var cachedTitleShader: LinearGradient?
        get() = paintState.get()!!.cachedTitleShader
        set(value) { paintState.get()!!.cachedTitleShader = value }
    private val titleCardBorderPaint: Paint get() = paintState.get()!!.titleCardBorderPaint
    private val titleCardBorderRect: RectF get() = paintState.get()!!.titleCardBorderRect
    private val titleCardPresentsPaint: Paint get() = paintState.get()!!.titleCardPresentsPaint
    private val titleCardTitlePaint: Paint get() = paintState.get()!!.titleCardTitlePaint
    private val titleCardSubtitlePaint: Paint get() = paintState.get()!!.titleCardSubtitlePaint
    private val titleCardRulePaint: Paint get() = paintState.get()!!.titleCardRulePaint
    private val titleCardGlowPaint: Paint get() = paintState.get()!!.titleCardGlowPaint
    private val titleCardLogoPaint: Paint get() = paintState.get()!!.titleCardLogoPaint
    private val titleCardRingPaint: Paint get() = paintState.get()!!.titleCardRingPaint
    private val titleCardDotPaint: Paint get() = paintState.get()!!.titleCardDotPaint
    private val titleCardClipPath: Path get() = paintState.get()!!.titleCardClipPath
    private val titleCardLogoDstRect: RectF get() = paintState.get()!!.titleCardLogoDstRect
    private val watermarkShadowPaint: Paint get() = paintState.get()!!.watermarkShadowPaint
    private val watermarkBmpPaint: Paint get() = paintState.get()!!.watermarkBmpPaint
    private val watermarkRimPaint: Paint get() = paintState.get()!!.watermarkRimPaint
    private val watermarkClipPath: Path get() = paintState.get()!!.watermarkClipPath
    private val watermarkDstRect: RectF get() = paintState.get()!!.watermarkDstRect
    private val watermarkTextPaint: Paint get() = paintState.get()!!.watermarkTextPaint
    private val watermarkBgPaint: Paint get() = paintState.get()!!.watermarkBgPaint
    private val watermarkBorderPaint: Paint get() = paintState.get()!!.watermarkBorderPaint
    private val watermarkEmblemPaint: Paint get() = paintState.get()!!.watermarkEmblemPaint
    private val watermarkMonogramPaint: Paint get() = paintState.get()!!.watermarkMonogramPaint

    /**
     * Auto-disposes unused character smoothing states and transient 3D frame buffers whenever
     * `scene_id` switches during live playback or 24fps offline export so Android RAM stays minimal.
     *
     * @return Number of off-scene character pose states evicted.
     */
    fun onSceneSwitched(
        newSceneId: String,
        activeCharacterIds: Set<String>
    ): Int {
        val evictedPoses = CharacterRigRenderer.disposeUnusedPoseStates(activeCharacterIds)
        runCatching { Village3DEngine.disposeTransientSceneBuffers() }
        return evictedPoses
    }

    data class CinemaGradeSpec(
        val toneMappingExposure: Float,
        val keyTintArgb: Int,
        val exposureBoostArgb: Int,
        val vignetteEdgeArgb: Int,
        val vignetteEdgeAlpha: Int
    )

    /**
     * Pure-JVM deterministic Cinema OTT color grading & outer-corner vignette specification.
     * - `toneMappingExposure = 1.05f` warm Panchayat web-series film lift
     * - Warm golden-amber key tint in `DAY` / `EVENING`, cool moonlight slate in `NIGHT`, soft mist slate in `RAIN`
     * - Lightweight radial outer-corner vignette (`rgba(10, 8, 6, 0.22)` -> alpha 56)
     */
    fun resolveCinemaGradeSpec(lighting: com.example.model.LightingMode): CinemaGradeSpec {
        val vignetteAlpha = 56 // 0.22 * 255 ≈ 56 -> rgba(10, 8, 6, 0.22)
        val vignetteEdge = (vignetteAlpha shl 24) or (10 shl 16) or (8 shl 8) or 6
        return when (lighting) {
            com.example.model.LightingMode.DAY -> CinemaGradeSpec(
                toneMappingExposure = 1.05f,
                keyTintArgb = 0x10F5B864, // Subtle warm golden-amber earthy film grade
                exposureBoostArgb = 0x09FFF6E4, // Subtle 1.05x exposure warmth lift
                vignetteEdgeArgb = vignetteEdge,
                vignetteEdgeAlpha = vignetteAlpha
            )
            com.example.model.LightingMode.EVENING -> CinemaGradeSpec(
                toneMappingExposure = 1.05f,
                keyTintArgb = 0x18F2994A, // Rich golden-hour amber film grade
                exposureBoostArgb = 0x08FFEAD0,
                vignetteEdgeArgb = vignetteEdge,
                vignetteEdgeAlpha = vignetteAlpha
            )
            com.example.model.LightingMode.NIGHT -> CinemaGradeSpec(
                toneMappingExposure = 1.05f,
                keyTintArgb = 0x183A527A, // Cool moonlight slate film grade
                exposureBoostArgb = 0x06D4E4FF,
                vignetteEdgeArgb = vignetteEdge,
                vignetteEdgeAlpha = vignetteAlpha
            )
            com.example.model.LightingMode.RAIN -> CinemaGradeSpec(
                toneMappingExposure = 1.05f,
                keyTintArgb = 0x145E748A, // Muted monsoon slate-ochre grade
                exposureBoostArgb = 0x06E8F0F8,
                vignetteEdgeArgb = vignetteEdge,
                vignetteEdgeAlpha = vignetteAlpha
            )
        }
    }

    /**
     * Applies Panchayat-style Cinema OTT color grade and soft outer-corner radial vignette
     * with ZERO per-frame allocations (caches `RadialGradient` by frame dimensions).
     */
    private fun drawCinemaColorGradeAndVignette(
        canvas: Canvas,
        width: Float,
        height: Float,
        lighting: com.example.model.LightingMode
    ) {
        val state = paintState.get()!!
        val spec = resolveCinemaGradeSpec(lighting)

        // 1. Subtle 1.05x exposure warmth / film tone-mapping lift + golden-amber or moonlight key tint
        state.cinemaGradePaint.color = spec.exposureBoostArgb
        canvas.drawRect(0f, 0f, width, height, state.cinemaGradePaint)
        state.cinemaGradePaint.color = spec.keyTintArgb
        canvas.drawRect(0f, 0f, width, height, state.cinemaGradePaint)

        // 2. Cached outer-corner radial vignette (0% center, rgba(10, 8, 6, 0.22) at outer corners only)
        if (state.cachedVignetteShader == null ||
            state.cachedVignetteW != width ||
            state.cachedVignetteH != height
        ) {
            val radius = (kotlin.math.hypot(width.toDouble(), height.toDouble()).toFloat() * 0.62f).coerceAtLeast(100f)
            state.cachedVignetteShader = RadialGradient(
                width * 0.5f,
                height * 0.48f,
                radius,
                intArrayOf(0x000A0806, 0x000A0806, spec.vignetteEdgeArgb),
                floatArrayOf(0f, 0.62f, 1.0f),
                Shader.TileMode.CLAMP
            )
            state.cachedVignetteW = width
            state.cachedVignetteH = height
        }
        state.cinemaVignettePaint.shader = state.cachedVignetteShader
        canvas.drawRect(0f, 0f, width, height, state.cinemaVignettePaint)
    }

    data class SceneTransitionState(
        val intensity01: Float = 0f,
        val signedProgress: Float = 0f, // -1f (entering cut) .. 0f (peak cut) .. +1f (exiting cut)
        val cutIndex: Int = 0
    )

    data class StageActorHitBox(
        val actorIndex: Int,
        val characterId: String,
        val displayName: String,
        val footXLogical: Float,
        val footYLogical: Float,
        val headTopYLogical: Float,
        val hitRadiusLogical: Float,
        val worldX: Float,
        val worldZ: Float
    )

    data class StagePropHitBox(
        val propId: String,
        val propType: String,
        val label: String,
        val screenXLogical: Float,
        val screenYLogical: Float,
        val hitRadiusLogical: Float,
        val worldX: Float,
        val worldZ: Float,
        val scale: Float
    )

    data class StageFrameHitMap(
        val logicalW: Float,
        val logicalH: Float,
        val targetW: Float,
        val targetH: Float,
        val uniformScale: Float,
        val offsetX: Float,
        val offsetY: Float,
        val used3DEngine: Boolean,
        val projected3DCam: Village3DEngine.ProjectedCameraHandle?,
        val actors: List<StageActorHitBox>,
        val props: List<StagePropHitBox> = emptyList(),
        val resolvedState: CentralDirectorEngine.ResolvedSceneState
    ) {
        fun screenToLogical(canvasX: Float, canvasY: Float, canvasW: Float, canvasH: Float): Pair<Float, Float> {
            if (canvasW <= 1f || canvasH <= 1f) return logicalW * 0.5f to logicalH * 0.5f
            val bx = (canvasX / canvasW) * targetW
            val by = (canvasY / canvasH) * targetH
            val lx = ((bx - offsetX) / uniformScale.coerceAtLeast(0.01f)).coerceIn(0f, logicalW)
            val ly = ((by - offsetY) / uniformScale.coerceAtLeast(0.01f)).coerceIn(0f, logicalH)
            return lx to ly
        }

        fun logicalToNorm(logicalX: Float, logicalY: Float): Pair<Float, Float> =
            (logicalX / logicalW.coerceAtLeast(1f)).coerceIn(0f, 1f) to
                (logicalY / logicalH.coerceAtLeast(1f)).coerceIn(0f, 1f)

        fun hitTestActorIndex(logicalX: Float, logicalY: Float): Int? {
            var bestIdx: Int? = null
            var bestDist = Float.MAX_VALUE
            for (box in actors) {
                val midY = (box.footYLogical + box.headTopYLogical) * 0.5f
                val halfH = ((box.footYLogical - box.headTopYLogical) * 0.58f).coerceAtLeast(100f)
                val halfW = box.hitRadiusLogical.coerceAtLeast(90f)
                val nx = (logicalX - box.footXLogical) / halfW
                val ny = (logicalY - midY) / halfH
                val d = nx * nx + ny * ny
                if (d <= 1.35f && d < bestDist) {
                    bestDist = d
                    bestIdx = box.actorIndex
                }
            }
            return bestIdx
        }

        fun hitTestPropId(logicalX: Float, logicalY: Float): String? {
            var bestId: String? = null
            var bestDist = Float.MAX_VALUE
            for (p in props) {
                val r = p.hitRadiusLogical.coerceAtLeast(62f)
                val dx = (logicalX - p.screenXLogical) / r
                val dy = (logicalY - p.screenYLogical) / r
                val d = dx * dx + dy * dy
                if (d <= 1.35f && d < bestDist) {
                    bestDist = d
                    bestId = p.propId
                }
            }
            return bestId
        }

        fun logicalToWorldXZ(logicalX: Float, logicalY: Float): Pair<Float, Float> {
            if (used3DEngine && projected3DCam != null) {
                projected3DCam.unprojectGroundXZ(logicalX, logicalY)?.let { return it }
            }
            val normX = (logicalX / logicalW.coerceAtLeast(1f)).coerceIn(0.06f, 0.94f)
            val worldX = (normX - 0.5f) * 10.8f
            val normY = (logicalY / logicalH.coerceAtLeast(1f)).coerceIn(0.45f, 0.94f)
            val worldZ = (5.6f - ((normY - 0.52f) / 0.40f) * 6.4f)
            return CentralDirectorEngine.clampWorldXZ(worldX, worldZ)
        }
    }

    /**
     * Computes a deterministic 0.35s (±175ms) horizontal whip-pan motion-blur / iris wipe state
     * centered on every cut between Disclaimer -> Title Card -> Scene 1 and between Story Scene IDs.
     * Identical across Live Preview and exported 1080p/4K MP4 videos!
     */
    fun computeSceneTransitionWhipState(
        playheadMs: Long,
        introConfig: IntroConfig,
        segments: List<TimelineSegment>,
        syncOffsetMs: Long = 0L
    ): SceneTransitionState {
        if (playheadMs < 0L) return SceneTransitionState()
        val halfWindowMs = 175L // Exact 0.35s total whip-pan / iris wipe window
        var bestDist = Long.MAX_VALUE
        var bestDelta = 0L
        var bestCutIdx = 0
        var cutCounter = 0

        fun considerCut(cutMs: Long) {
            val delta = playheadMs - cutMs
            val dist = abs(delta)
            if (dist < bestDist) {
                bestDist = dist
                bestDelta = delta
                bestCutIdx = cutCounter
            }
            cutCounter++
        }

        val disclaimerMs = introConfig.disclaimerDurationMs
        val introOffsetMs = introConfig.totalIntroOffsetMs

        // Cut 1: Opening Disclaimer -> Episode Title Card
        if (introConfig.includeOpeningDisclaimer && introConfig.includeTitleCard && disclaimerMs > 0L) {
            considerCut(disclaimerMs)
        }

        // Cut 2: Intro (Disclaimer/Title Card) -> Story Scene 1
        if (introOffsetMs > 0L && segments.isNotEmpty()) {
            considerCut(introOffsetMs)
        }

        // Cuts 3..N: Story Scene transitions whenever sceneId changes
        for (i in 1 until segments.size) {
            val prevSceneId = segments[i - 1].scene.sceneId
            val currSceneId = segments[i].scene.sceneId
            if (currSceneId != prevSceneId) {
                val cutMs = introOffsetMs + (segments[i].startMs - syncOffsetMs).coerceAtLeast(0L)
                considerCut(cutMs)
            }
        }

        if (bestDist >= halfWindowMs) return SceneTransitionState()
        val u = (1f - (bestDist.toFloat() / halfWindowMs.toFloat())).coerceIn(0f, 1f)
        val smoothstep = u * u * (3f - 2f * u)
        val signed = (bestDelta.toFloat() / halfWindowMs.toFloat()).coerceIn(-1f, 1f)
        return SceneTransitionState(
            intensity01 = smoothstep.coerceIn(0f, 1f),
            signedProgress = signed,
            cutIndex = bestCutIdx
        )
    }

    /**
     * Backwards-compatible opacity helper backed by the 0.35s transition window.
     */
    fun computeSceneTransitionDipAlpha(
        playheadMs: Long,
        introConfig: IntroConfig,
        segments: List<TimelineSegment>,
        syncOffsetMs: Long = 0L
    ): Float {
        val state = computeSceneTransitionWhipState(playheadMs, introConfig, segments, syncOffsetMs)
        return (state.intensity01 * 0.88f).coerceIn(0f, 0.88f)
    }

    /**
     * Draws a crisp, thread-safe 0.35s horizontal whip-pan motion-blur & iris wipe transition
     * across the full stage canvas during scene cuts (zero harsh jump cuts).
     */
    fun drawCinematicWhipPanTransitionOverlay(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        state: SceneTransitionState
    ) {
        val intensity = state.intensity01.coerceIn(0f, 1f)
        // Completely disable semi-transparent whip-pan trail/curtain overlay in 9:16 Shorts/Portrait mode
        if (intensity <= 0.005f || targetWidth <= 0f || targetHeight <= 0f || targetHeight > targetWidth) return

        val dir = if (state.cutIndex % 2 == 0) 1f else -1f
        val progress = state.signedProgress.coerceIn(-1f, 1f) // -1 -> 0 -> +1

        // 1. Directional horizontal whip-pan motion-blur curtain
        val curtainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sweepOffset = -dir * progress * targetWidth * 0.55f
        val leadAlpha = (intensity * 215f).toInt().coerceIn(0, 235)
        val midAlpha = (intensity * 165f).toInt().coerceIn(0, 200)
        val trailAlpha = (intensity * 70f).toInt().coerceIn(0, 120)
        curtainPaint.shader = LinearGradient(
            sweepOffset,
            0f,
            sweepOffset + targetWidth,
            0f,
            intArrayOf(
                Color.argb(trailAlpha, 12, 16, 26),
                Color.argb(leadAlpha, 10, 14, 24),
                Color.argb(midAlpha, 28, 36, 52),
                Color.argb(trailAlpha, 12, 16, 26)
            ),
            floatArrayOf(0f, 0.38f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, targetWidth, targetHeight, curtainPaint)

        // 2. Crisp horizontal whip-pan speed-blur streaks sweeping across the frame
        val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val streakCount = 26
        val travelPx = -dir * progress * targetWidth * 1.45f
        for (i in 0 until streakCount) {
            val y = ((i + 0.5f) / streakCount) * targetHeight
            val seedX = ((i * 317f) % targetWidth)
            val streakLen = targetWidth * (0.24f + (i % 4) * 0.10f) * (0.55f + 0.45f * intensity)
            val x1 = ((seedX + travelPx) % (targetWidth + streakLen * 2f)) - streakLen
            val x2 = x1 + streakLen * dir
            streakPaint.strokeWidth = targetHeight * (if (i % 3 == 0) 0.022f else 0.011f)
            val warmGold = i % 5 == 0
            streakPaint.color = if (warmGold) {
                Color.argb((intensity * 135f).toInt().coerceIn(0, 165), 255, 224, 152)
            } else {
                Color.argb((intensity * 115f).toInt().coerceIn(0, 145), 236, 244, 255)
            }
            canvas.drawLine(x1, y, x2, y, streakPaint)
        }

        // 3. Soft radial iris-wipe edge squeeze peaking right across the cut seam
        val irisPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = targetWidth * (0.5f - dir * progress * 0.14f)
        val cy = targetHeight * 0.5f
        val maxR = maxOf(targetWidth, targetHeight) * 0.85f
        val innerR = (maxR * (1f - intensity * 0.72f)).coerceAtLeast(18f)
        val outerR = (innerR + maxR * 0.36f).coerceAtLeast(innerR + 24f)
        irisPaint.shader = RadialGradient(
            cx,
            cy,
            outerR,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((intensity * 140f).toInt().coerceIn(0, 175), 8, 10, 18),
                Color.argb((intensity * 238f).toInt().coerceIn(0, 245), 4, 6, 12)
            ),
            floatArrayOf(0f, (innerR / outerR).coerceIn(0.15f, 0.82f), 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, targetWidth, targetHeight, irisPaint)
    }

    /**
     * Draws a smooth cinema Dip-to-Black / Whip-Pan overlay across the full stage canvas during scene cuts.
     */
    fun drawCinematicTransitionDipOverlay(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        alpha01: Float
    ) {
        if (alpha01 <= 0.005f || targetWidth <= 0f || targetHeight <= 0f) return
        val localPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            alpha = (alpha01.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        }
        canvas.drawRect(0f, 0f, targetWidth, targetHeight, localPaint)
    }

    /**
     * Renders a complete 1920x1080 logical 16:9 broadcast frame scaled to target Canvas dimensions.
     * Zero debug overlays, zero developer badges, zero speaker name plates on Canvas!
     * Reused identically by the live Compose Stage AND the MP4 MediaCodec exporter.
     */
    fun renderFrame(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        isSpeaking: Boolean,
        mouthShape: MouthShape,
        customRigs: List<CharacterRig>,
        cameraFx: CameraFxEngine,
        showSubtitle: Boolean = true,
        introConfig: IntroConfig = IntroConfig(),
        customAssets: List<CustomStageAsset> = emptyList(),
        renderMode: StageRenderMode = StageRenderMode.HYBRID_3D,
        viralFxConfig: com.example.model.ViralFxConfig = com.example.model.ViralFxConfig(),
        episodeShoutouts: List<String> = emptyList(),
        episodeEasterEggs: List<String> = emptyList(),
        isShortVerticalMode: Boolean = false,
        isSceneEditMode: Boolean = false,
        selectedActorIndex: Int? = null,
        selectedPropId: String? = null,
        onHitMapReady: ((StageFrameHitMap) -> Unit)? = null
    ) {
        if (targetWidth <= 0f || targetHeight <= 0f) return

        val isPortrait = targetHeight > targetWidth
        val logicalW = if (isPortrait) 1080f else 1920f
        val logicalH = if (isPortrait) 1920f else 1080f
        val uniformScale = minOf(targetWidth / logicalW, targetHeight / logicalH)
        val offsetX = (targetWidth - logicalW * uniformScale) * 0.5f
        val offsetY = (targetHeight - logicalH * uniformScale) * 0.5f

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.drawColor(Color.BLACK, android.graphics.PorterDuff.Mode.SRC)
        canvas.translate(offsetX, offsetY)
        canvas.scale(uniformScale, uniformScale)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        val stageCoordW = 1920f

        // 0. SINGLE CENTRAL DIRECTOR NERVOUS SYSTEM: resolveSceneState(t, cue)
        //    Deterministically resolves Sky/Lighting, Solo Unmounting, Guaranteed Non-Overlap Spacing,
        //    Custom Edited Multi-Character Cast, Smart Auto-Framing, True 3/4 Facing + Eye-Line & Ambient Villagers.
        val sceneState = CentralDirectorEngine.resolveSceneState(
            scene = scene,
            activeLine = activeLine,
            timeSec = timeSec,
            customRigs = customRigs,
            isShortVerticalMode = isShortVerticalMode,
            isPortrait = isPortrait,
            isSceneEditMode = isSceneEditMode
        )
        val activeLighting = sceneState.lighting
        val choreographyPlan = sceneState.choreographyPlan
        val shotPlan = sceneState.shotPlan
        val bgCharacterIds = sceneState.bgCharacterIds

        val normBgId = CustomAssetRepository.normalizeAssetId(scene.backgroundId)
        val bgOverrideAsset = CustomAssetRepository.getRegisteredAsset(normBgId)
        val hasUserBgOverride = bgOverrideAsset != null && !bgOverrideAsset.isLearnedAsset &&
            CustomAssetRepository.getCachedBitmap(bgOverrideAsset.assetId)?.let { !it.isRecycled } == true
        val hasPackBg = VillagePackRepository.getBackground(normBgId) != null
        val isBuiltIn3DZone = com.example.data.AssetRegistry.backgrounds.any { it.id.equals(normBgId, ignoreCase = true) }
        val hasAiBpBg = !isBuiltIn3DZone && CustomAssetRepository.getCachedBlueprint(normBgId) != null
        val shouldAttempt3DEngine = renderMode == StageRenderMode.HYBRID_3D && !hasUserBgOverride && !hasPackBg && !hasAiBpBg

        // In 2D Classic Portrait mode, portraitFocusX2D pans directly onto the active speaker;
        // keep CameraFx zoom centered around logicalW * 0.5f so zooming never drifts the centered speaker off-screen.
        val shotPlanForCamFx = if (isPortrait && !shouldAttempt3DEngine) {
            shotPlan.copy(targetXNorm = 0.50f)
        } else {
            shotPlan
        }
        val camTransform = cameraFx.beginParallaxCameraScene(
            canvas = canvas,
            width = logicalW,
            height = logicalH,
            activeSpeakerX = shotPlanForCamFx.targetXNorm * logicalW,
            activeSpeakerY = (if (isPortrait) 0.56f else shotPlanForCamFx.targetYNorm) * logicalH,
            timeSec = timeSec,
            shotPlan = shotPlanForCamFx
        )

        val projected3DCam: Village3DEngine.ProjectedCameraHandle? =
            if (shouldAttempt3DEngine) {
                runCatching {
                    Village3DEngine.render3DVillageScene(
                        canvas = canvas,
                        width = logicalW,
                        height = logicalH,
                        scene = scene,
                        activeLine = activeLine,
                        timeSec = timeSec,
                        shotPlan = shotPlan,
                        cameraFx = cameraFx,
                        camTransform = camTransform,
                        propChoreography = choreographyPlan.propChoreography,
                        blockingMode = sceneState.blockingMode,
                        interaction = sceneState.interaction,
                        viralFxConfig = viralFxConfig,
                        episodeShoutouts = episodeShoutouts,
                        episodeEasterEggs = episodeEasterEggs,
                        resolvedSceneState = sceneState,
                        isSceneEditMode = isSceneEditMode,
                        isShortVerticalMode = isShortVerticalMode || isPortrait,
                        customProps = activeLine?.customProps,
                        selectedPropId = selectedPropId,
                        cameraOverride = activeLine?.cameraOverride ?: scene.cameraOverride
                    )
                }.getOrNull()
            } else {
                null
            }
        val used3DEngine = projected3DCam != null

        val portraitStageScale = if (isShortVerticalMode) 1080f / 1180f else 1080f / 1380f
        val portraitFocusX2D = if ((isShortVerticalMode || isPortrait) && !isSceneEditMode) {
            (sceneState.easedSpeakerXNorm * stageCoordW).coerceIn(310f, 1610f)
        } else {
            960f
        }
        if (!used3DEngine) {
            if (isPortrait) {
                drawPortraitBackdropExtension(canvas, logicalW, logicalH, activeLighting)
            }
            val plane1Save = cameraFx.applyPlaneTransform(canvas, camTransform, parallaxFactor = 0.30f)
            if (isPortrait) {
                val plane1CenterX = 960f + (portraitFocusX2D - 960f) * 0.30f
                canvas.translate(logicalW * 0.5f, 840f)
                canvas.scale(portraitStageScale, portraitStageScale)
                canvas.translate(-plane1CenterX, -540f)
            }
            BackgroundRenderer.drawDistantSkyAndTrees(canvas, scene.backgroundId, activeLighting, timeSec)
            canvas.restoreToCount(plane1Save)

            val plane2Save = cameraFx.applyPlaneTransform(canvas, camTransform, parallaxFactor = 0.70f)
            if (isPortrait) {
                val plane2CenterX = 960f + (portraitFocusX2D - 960f) * 0.70f
                canvas.translate(logicalW * 0.5f, 840f)
                canvas.scale(portraitStageScale, portraitStageScale)
                canvas.translate(-plane2CenterX, -540f)
            }
            BackgroundRenderer.drawMidgroundSet(
                canvas = canvas,
                backgroundId = scene.backgroundId,
                lighting = activeLighting,
                timeSec = timeSec,
                viralFxConfig = viralFxConfig,
                episodeShoutouts = episodeShoutouts,
                episodeEasterEggs = episodeEasterEggs
            )
            canvas.restoreToCount(plane2Save)
        }

        // 3. Foreground Stage Plane:
        //    - In 3D Hybrid mode: characters are cylindrically billboarded & depth-sorted directly on the 3D floor!
        //    - In 2D Classic mode: 1.0x parallax camera plane panned cleanly onto active speaker in 9:16 portrait.
        val fgPlaneSave = if (projected3DCam != null) {
            val sc = canvas.save()
            if (abs(projected3DCam.rollDeg) > 0.02f) {
                canvas.rotate(projected3DCam.rollDeg, projected3DCam.centerX, projected3DCam.centerY)
            }
            sc
        } else {
            val sc = cameraFx.applyPlaneTransform(canvas, camTransform, parallaxFactor = 1.0f)
            if (isPortrait) {
                canvas.translate(logicalW * 0.5f, 1020f)
                canvas.scale(portraitStageScale, portraitStageScale)
                canvas.translate(-portraitFocusX2D, -680f)
            }
            sc
        }

        val hasBiometricError = choreographyPlan.propChoreography.biometricScanFailActive ||
            activeLine?.propId?.trim()?.equals("biometric_error", ignoreCase = true) == true ||
            activeLine?.stageObjects?.any { it.equals("biometric_error", ignoreCase = true) } == true ||
            scene.stageObjects.any { it.equals("biometric_error", ignoreCase = true) }

        // In 3D Hybrid mode, ONLY ONE active renderer layer is used (Village3DEngine renders all 3D sets & props).
        // Never stack a 2D story-prop layer over the 3D Hybrid canvas!
        val stageStoryElements = if (used3DEngine) {
            emptyList()
        } else {
            StoryPropEngine.resolveActiveStageElements(
                scene = scene,
                activeLine = activeLine,
                timeSec = timeSec,
                skipHandledBy3DEngine = false
            )
        }
        val blueprintElements = if (used3DEngine) {
            emptyList()
        } else {
            StoryPropEngine.resolveBlueprintStageElements(
                scene = scene,
                activeLine = activeLine,
                timeSec = timeSec,
                skipHandledBy3DEngine = false
            )
        }
        val customStageElements = StoryPropEngine.resolveCustomStageElements(scene, activeLine, customAssets, timeSec)
        val unmatchedTokens = if (used3DEngine) {
            emptyList()
        } else {
            StoryPropEngine.resolveUnmatchedStageTokens(scene, activeLine, customAssets, timeSec)
        }

        if (stageStoryElements.isNotEmpty() || blueprintElements.isNotEmpty() || customStageElements.isNotEmpty() || unmatchedTokens.isNotEmpty()) {
            val propSave = if (projected3DCam != null && isPortrait) {
                val ps = canvas.save()
                canvas.translate(logicalW * 0.5f, 1020f)
                canvas.scale(portraitStageScale, portraitStageScale)
                canvas.translate(-960f, -680f)
                ps
            } else -1
            if (stageStoryElements.isNotEmpty()) {
                StoryPropEngine.drawBackgroundStoryProps(
                    canvas = canvas,
                    elements = stageStoryElements,
                    timeSec = timeSec,
                    speakerXNorm = choreographyPlan.propChoreography.speakerXNorm,
                    hasBiometricError = hasBiometricError
                )
            }
            if (blueprintElements.isNotEmpty()) {
                StoryPropEngine.drawBlueprintStageElements(
                    canvas = canvas,
                    elements = blueprintElements,
                    timeSec = timeSec,
                    speakerXNorm = choreographyPlan.propChoreography.speakerXNorm
                )
            }
            if (customStageElements.isNotEmpty()) {
                StoryPropEngine.drawCustomStageAssets(canvas, customStageElements, timeSec)
            }
            if (unmatchedTokens.isNotEmpty()) {
                StoryPropEngine.drawUnmatchedStageTokens(canvas, unmatchedTokens, timeSec)
            }
            if (propSave >= 0) canvas.restoreToCount(propSave)
        }

        // Subtle Living Frame Micro-Motion (dust motes, ambient foliage breeze — NO outdoor ceiling fan!)
        AutoCameraDirector.drawLivingFrameAtmosphere(canvas, scene.backgroundId, activeLighting, timeSec)

        // Resolve speaker/listener & animation time directly from CentralDirectorEngine.ResolvedSceneState
        val footY = 892f
        val isBwFreezeNow = shotPlan.isExplicitBwWindowActive
        val frozenAnimTime = if (isBwFreezeNow) {
            shotPlan.bwFreezeTimestampSec ?: activeLine?.startSec ?: timeSec
        } else {
            timeSec
        }
        val speakerStageX = (sceneState.speakerActor?.xNorm ?: 0.5f) * stageCoordW
        val listenerStageX = (sceneState.listenerActor?.xNorm ?: 0.73f) * stageCoordW
        val actorHitBoxes = ArrayList<StageActorHitBox>(sceneState.activeActors.size)

        val lineElapsedSec = activeLine?.let { (timeSec - it.startSec).coerceAtLeast(0f) }
        val sfxLower = activeLine?.sfxId.orEmpty().trim().lowercase()
        val isDramaticThudSfx = sfxLower == "dramatic_thud"
        val isRecordScratchSfx = sfxLower == "record_scratch"
        val isComicPulseCue = isDramaticThudSfx ||
            isRecordScratchSfx ||
            sfxLower == "slap_comic" ||
            sfxLower == "boing_spring" ||
            activeLine?.cameraCue == CameraCue.COMIC_SHAKE ||
            activeLine?.cameraCue == CameraCue.SHAKE
        val lineSeed = activeLine?.id?.hashCode() ?: 0

        val bgSlots = floatArrayOf(0.14f, 0.86f, 0.48f, 0.62f)
        if (projected3DCam != null) {
            // 3D-Anchored Cylindrical Y-Axis Billboarding + Back-to-Front Depth Sorting
            val drawQueue = ArrayList<Pair<Float, () -> Unit>>(bgCharacterIds.size + sceneState.activeActors.size)

            val speakerProj = projected3DCam.projectCharacterBillboard(
                worldX = sceneState.speakerActor?.worldX ?: 0f,
                worldZ = sceneState.speakerActor?.worldZ ?: 2.20f,
                worldHeightUnits = CentralDirectorEngine.CHARACTER_BASE_WORLD_HEIGHT,
                baseCharacterHeightPx = 246f
            )
            val speakerProjX = speakerProj.footX
            val referenceFgScale = speakerProj.scale.coerceIn(0.55f, 1.65f)

            // In 9:16 Shorts / Portrait mode, skip background crowd villagers so a smaller 0.78x
            // character standing behind the centered speaker never appears as a ghost double-face!
            val effectiveBgCharIds = if (isShortVerticalMode || isPortrait) emptyList() else bgCharacterIds
            effectiveBgCharIds.forEachIndexed { idx, bgCharId ->
                val bgRig = CharacterCatalog.findById(bgCharId, customRigs)
                val bgXNorm = choreographyPlan.bgCharacterXNorms[bgCharId] ?: bgSlots[idx % bgSlots.size]
                val bgWorldX = (bgXNorm - 0.5f) * 10.4f
                // Keep background_characters cleanly 3.8 world units behind foreground stage (worldZ = 2.20 + 3.80 = 6.00)
                val bgWorldZ = 6.00f
                val proj = projected3DCam.projectCharacterBillboard(
                    worldX = bgWorldX,
                    worldZ = bgWorldZ,
                    worldHeightUnits = CentralDirectorEngine.CHARACTER_BASE_WORLD_HEIGHT,
                    baseCharacterHeightPx = 246f
                )
                if (proj.visible) {
                    val bgScale = (referenceFgScale * 0.78f).coerceIn(0.45f, 1.45f)
                    val bgWalking = choreographyPlan.bgCharacterWalking[bgCharId] == true
                    drawQueue.add(
                        proj.depth to {
                            canvas.save()
                            try {
                                CharacterRigRenderer.drawRiggedCharacter(
                                    canvas = canvas,
                                    rig = bgRig,
                                    footX = proj.footX,
                                    footY = proj.footY,
                                    scale = bgScale,
                                    facingRight = proj.footX < speakerProjX,
                                    action = if (bgWalking) CharacterAction.WALK else CharacterAction.IDLE,
                                    emotion = Emotion.DEADPAN,
                                    mouthShape = MouthShape.REST,
                                    propId = null,
                                    timeSec = frozenAnimTime + idx * 0.7f,
                                    isSpeaking = false,
                                    isReacting = false,
                                    lookAtTargetX = speakerProjX,
                                    facingMode = FacingMode.PARTNER,
                                    entranceAlpha = 1.0f,
                                    lighting = activeLighting
                                )
                            } finally {
                                canvas.restore()
                            }
                        }
                    )
                }
            }

            sceneState.activeActors.forEachIndexed { idx, actor ->
                val speakerActiveNow = actor.isSpeaker && isSpeaking && !isBwFreezeNow && !isSceneEditMode
                val charMouth = CharacterRigRenderer.resolveDynamicMouthShape(
                    baseShape = mouthShape,
                    isSpeaking = speakerActiveNow,
                    timeSec = frozenAnimTime,
                    lineSeed = lineSeed + actor.characterId.hashCode()
                )
                val shouldSquashBounce = !isBwFreezeNow && !isSceneEditMode && lineElapsedSec != null && lineElapsedSec in 0f..0.25f && (
                    actor.isSpeaker ||
                        actor.emotion == Emotion.ANGRY ||
                        actor.emotion == Emotion.SHOCKED ||
                        actor.emotion == Emotion.LAUGH ||
                        isComicPulseCue
                    )
                val squashPulseElapsed = if (shouldSquashBounce) lineElapsedSec else null

                // Lock left_character and right_character on their exact shared worldZ plane (2.20f)
                // so neither character inflates to giant size mid-scene on OTS or angle cuts!
                val worldX = actor.worldX
                val worldZ = actor.worldZ

                val proj = projected3DCam.projectCharacterBillboard(
                    worldX = worldX,
                    worldZ = worldZ,
                    worldHeightUnits = CentralDirectorEngine.CHARACTER_BASE_WORLD_HEIGHT * actor.scaleMultiplier.coerceIn(0.6f, 1.4f),
                    baseCharacterHeightPx = 246f,
                    worldY = actor.worldY
                )
                // In 9:16 Shorts/Portrait mode, never render a non-speaking character whose body sits near/beyond
                // the left/right screen border (prevents half-sliced arms or faces at the 9:16 edge).
                val isClippedShortsListener = (isShortVerticalMode || isPortrait) &&
                    !isSceneEditMode &&
                    sceneState.activeActors.size > 1 &&
                    !actor.isSpeaker &&
                    (proj.footX < 140f || proj.footX > logicalW - 140f)
                if (proj.visible && !isClippedShortsListener) {
                    val footYOffsetScaled = actor.footYOffsetPx * (proj.scale / 1.24f)
                    val drawnFootY = proj.footY + footYOffsetScaled
                    val charHeightPx = 330f * proj.scale
                    actorHitBoxes.add(
                        StageActorHitBox(
                            actorIndex = idx,
                            characterId = actor.characterId,
                            displayName = actor.rig.name,
                            footXLogical = proj.footX,
                            footYLogical = drawnFootY,
                            headTopYLogical = drawnFootY - charHeightPx,
                            hitRadiusLogical = (105f * proj.scale).coerceIn(58f, 185f),
                            worldX = worldX,
                            worldZ = worldZ
                        )
                    )

                    val partnerActor = if (actor.isSpeaker) sceneState.listenerActor else sceneState.speakerActor
                    val gazeProjX = if (actor.facingMode == FacingMode.CAMERA || abs(actor.yawRad) < 0.05f || partnerActor == null) {
                        null
                    } else {
                        projected3DCam.projectCharacterBillboard(partnerActor.worldX, partnerActor.worldZ, worldY = partnerActor.worldY).footX
                    }
                    val finalAlpha = 1.0f
                    val showSelectionGizmo = isSceneEditMode
                    val isSelectedInEditor = showSelectionGizmo && selectedActorIndex == idx

                    drawQueue.add(
                        proj.depth to {
                            if (showSelectionGizmo && (isSelectedInEditor || isSceneEditMode)) {
                                drawEditorSelectionRing(
                                    canvas = canvas,
                                    footX = proj.footX,
                                    footY = drawnFootY,
                                    scale = proj.scale,
                                    isSelected = isSelectedInEditor,
                                    label = actor.rig.name,
                                    timeSec = timeSec
                                )
                            }
                            canvas.save()
                            try {
                                CharacterRigRenderer.drawRiggedCharacter(
                                    canvas = canvas,
                                    rig = actor.rig,
                                    footX = proj.footX,
                                    footY = drawnFootY,
                                    scale = proj.scale,
                                    facingRight = actor.facingRight,
                                    action = actor.action,
                                    emotion = actor.emotion,
                                    mouthShape = charMouth,
                                    propId = actor.handPropId,
                                    timeSec = frozenAnimTime,
                                    isSpeaking = speakerActiveNow,
                                    isReacting = (actor.isReactionTarget || actor.listenerReaction != null) && !actor.isSpeaker && !isBwFreezeNow,
                                    lookAtTargetX = gazeProjX,
                                    facingMode = actor.facingMode,
                                    interaction = actor.interaction,
                                    interactionProgress = actor.interactionProgress,
                                    listenerReaction = actor.listenerReaction,
                                    isDeadpanCameraStare = actor.isDeadpanCameraStare,
                                    voiceEnergy = if (speakerActiveNow) 0.85f else 0f,
                                    bodyTiltOverrideDeg = actor.tiltOverrideDeg,
                                    entranceAlpha = finalAlpha,
                                    soundwaveActive = choreographyPlan.propChoreography.soundwaveActive,
                                    squashPulseElapsedSec = squashPulseElapsed,
                                    lighting = activeLighting,
                                    isDramaticThudActive = isDramaticThudSfx && (actor.isSpeaker || actor.isReactionTarget),
                                    isRecordScratchActive = isRecordScratchSfx && (actor.isSpeaker || actor.isReactionTarget),
                                    yawRad = actor.yawRad,
                                    eyeGazeOverrideX = actor.eyeGazeLocalX,
                                    attire = actor.attire,
                                    manualHandGesture = actor.manualHandGesture
                                )
                            } finally {
                                canvas.restore()
                            }
                        }
                    )
                }
            }

            // Back-to-front true 3D depth order
            drawQueue.sortByDescending { it.first }
            for (entry in drawQueue) {
                entry.second.invoke()
            }
        } else {
            // 2D Classic Mode: Realistic character height (~0.72x veranda proportion) + 0.78x relative background crowd
            val fg2DBaseScale = 0.96f
            val bg2DScale = fg2DBaseScale * 0.78f
            val effectiveBgCharIds2D = if (isShortVerticalMode || isPortrait) emptyList() else bgCharacterIds
            effectiveBgCharIds2D.forEachIndexed { idx, bgCharId ->
                val bgRig = CharacterCatalog.findById(bgCharId, customRigs)
                val bgXNorm = choreographyPlan.bgCharacterXNorms[bgCharId] ?: bgSlots[idx % bgSlots.size]
                val bgFootX = bgXNorm * stageCoordW
                val bgWalking = choreographyPlan.bgCharacterWalking[bgCharId] == true
                canvas.save()
                try {
                    CharacterRigRenderer.drawRiggedCharacter(
                        canvas = canvas,
                        rig = bgRig,
                        footX = bgFootX,
                        footY = 805f,
                        scale = bg2DScale,
                        facingRight = bgFootX < speakerStageX,
                        action = if (bgWalking) CharacterAction.WALK else CharacterAction.IDLE,
                        emotion = Emotion.DEADPAN,
                        mouthShape = MouthShape.REST,
                        propId = null,
                        timeSec = frozenAnimTime + idx * 0.7f,
                        isSpeaking = false,
                        isReacting = false,
                        lookAtTargetX = speakerStageX,
                        facingMode = FacingMode.PARTNER,
                        entranceAlpha = 1.0f,
                        lighting = activeLighting
                    )
                } finally {
                    canvas.restore()
                }
            }

            // Sort back-to-front by worldZ so dragged depth (forward/back) layers cleanly in 2D Classic too!
            val sorted2DActors = sceneState.activeActors.withIndex().sortedByDescending { it.value.worldZ }
            for ((idx, actor) in sorted2DActors) {
                val speakerActiveNow = actor.isSpeaker && isSpeaking && !isBwFreezeNow && !isSceneEditMode
                val charMouth = CharacterRigRenderer.resolveDynamicMouthShape(
                    baseShape = mouthShape,
                    isSpeaking = speakerActiveNow,
                    timeSec = frozenAnimTime,
                    lineSeed = lineSeed + actor.characterId.hashCode()
                )
                val shouldSquashBounce = !isBwFreezeNow && !isSceneEditMode && lineElapsedSec != null && lineElapsedSec in 0f..0.25f && (
                    actor.isSpeaker ||
                        actor.emotion == Emotion.ANGRY ||
                        actor.emotion == Emotion.SHOCKED ||
                        actor.emotion == Emotion.LAUGH ||
                        isComicPulseCue
                    )
                val squashPulseElapsed = if (shouldSquashBounce) lineElapsedSec else null

                val depthScale = (fg2DBaseScale * actor.scaleMultiplier.coerceIn(0.5f, 1.4f) * (1f - (actor.worldZ - 2.2f) * 0.065f)).coerceIn(0.45f, 1.65f)
                val depthFootY = footY + actor.footYOffsetPx - (actor.worldZ - 2.2f) * 32f
                val isShorts2DOffset = (isShortVerticalMode || isPortrait) && !isSceneEditMode
                val footX2D = if (isShorts2DOffset) {
                    (actor.xNorm * stageCoordW).coerceIn(-360f, 2280f)
                } else {
                    (actor.xNorm * stageCoordW).coerceIn(130f, 1790f)
                }

                val mappedLogicalX = if (isPortrait) {
                    logicalW * 0.5f + (footX2D - portraitFocusX2D) * portraitStageScale
                } else {
                    (footX2D - camTransform.focusX) * camTransform.zoom + camTransform.focusX + camTransform.tx
                }
                val mappedLogicalY = if (isPortrait) {
                    1020f + (depthFootY - 680f) * portraitStageScale
                } else {
                    (depthFootY - camTransform.focusY) * camTransform.zoom + camTransform.focusY + camTransform.ty
                }
                val isClippedShortsListener2D = isShorts2DOffset &&
                    sceneState.activeActors.size > 1 &&
                    !actor.isSpeaker &&
                    (mappedLogicalX < 140f || mappedLogicalX > logicalW - 140f)
                if (isClippedShortsListener2D) continue
                actorHitBoxes.add(
                    StageActorHitBox(
                        actorIndex = idx,
                        characterId = actor.characterId,
                        displayName = actor.rig.name,
                        footXLogical = mappedLogicalX,
                        footYLogical = mappedLogicalY,
                        headTopYLogical = mappedLogicalY - 330f * depthScale * camTransform.zoom,
                        hitRadiusLogical = (112f * depthScale * camTransform.zoom).coerceIn(78f, 195f),
                        worldX = actor.worldX,
                        worldZ = actor.worldZ
                    )
                )

                if (isSceneEditMode) {
                    drawEditorSelectionRing(
                        canvas = canvas,
                        footX = footX2D,
                        footY = depthFootY,
                        scale = depthScale,
                        isSelected = selectedActorIndex == idx,
                        label = actor.rig.name,
                        timeSec = timeSec
                    )
                }

                val gazeTargetX = when {
                    actor.facingMode == FacingMode.CAMERA || abs(actor.yawRad) < 0.05f -> null
                    actor.isSpeaker && sceneState.listenerActor != null -> listenerStageX
                    !actor.isSpeaker && sceneState.speakerActor != null -> speakerStageX
                    else -> null
                }

                canvas.save()
                try {
                    CharacterRigRenderer.drawRiggedCharacter(
                        canvas = canvas,
                        rig = actor.rig,
                        footX = footX2D,
                        footY = depthFootY,
                        scale = depthScale,
                        facingRight = actor.facingRight,
                        action = actor.action,
                        emotion = actor.emotion,
                        mouthShape = charMouth,
                        propId = actor.handPropId,
                        timeSec = frozenAnimTime,
                        isSpeaking = speakerActiveNow,
                        isReacting = (actor.isReactionTarget || actor.listenerReaction != null) && !actor.isSpeaker && !isBwFreezeNow,
                        lookAtTargetX = gazeTargetX,
                        facingMode = actor.facingMode,
                        interaction = actor.interaction,
                        interactionProgress = actor.interactionProgress,
                        listenerReaction = actor.listenerReaction,
                        isDeadpanCameraStare = actor.isDeadpanCameraStare,
                        voiceEnergy = if (speakerActiveNow) 0.85f else 0f,
                        bodyTiltOverrideDeg = actor.tiltOverrideDeg,
                        entranceAlpha = 1.0f,
                        soundwaveActive = choreographyPlan.propChoreography.soundwaveActive,
                        squashPulseElapsedSec = squashPulseElapsed,
                        lighting = activeLighting,
                        isDramaticThudActive = isDramaticThudSfx && (actor.isSpeaker || actor.isReactionTarget),
                        isRecordScratchActive = isRecordScratchSfx && (actor.isSpeaker || actor.isReactionTarget),
                        yawRad = actor.yawRad,
                        eyeGazeOverrideX = actor.eyeGazeLocalX,
                        attire = actor.attire,
                        manualHandGesture = actor.manualHandGesture
                    )
                } finally {
                    canvas.restore()
                }
            }
        }

        // Notify Interactive Scene Editor of exact hit-boxes (characters + props) & 3D raycast camera handle
        val propHitBoxes = projected3DCam?.propHitBoxes?.map { p ->
            StagePropHitBox(
                propId = p.propId,
                propType = p.propType,
                label = p.label,
                screenXLogical = p.screenX,
                screenYLogical = p.screenY,
                hitRadiusLogical = p.hitRadius,
                worldX = p.worldX,
                worldZ = p.worldZ,
                scale = p.scale
            )
        }.orEmpty()
        onHitMapReady?.invoke(
            StageFrameHitMap(
                logicalW = logicalW,
                logicalH = logicalH,
                targetW = targetWidth,
                targetH = targetHeight,
                uniformScale = uniformScale,
                offsetX = offsetX,
                offsetY = offsetY,
                used3DEngine = used3DEngine,
                projected3DCam = projected3DCam,
                actors = actorHitBoxes,
                props = propHitBoxes,
                resolvedState = sceneState
            )
        )

        // 3c. Explicit Upper/Foreground Stage Objects (Flying Drone, Falling Petals, Wedding Lights, Monkey, etc.)
        if (stageStoryElements.isNotEmpty()) {
            StoryPropEngine.drawForegroundStoryProps(canvas, stageStoryElements, timeSec)
        }

        // 4. Scene Weather / Atmospheric Particle FX (unless CameraFX overlay is already drawing rain/fireflies)
        val effectiveCameraCue = activeLine?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
        if (effectiveCameraCue != CameraCue.RAIN_STORM_OVERLAY && effectiveCameraCue != CameraCue.NIGHT_FIREFLIES_FX) {
            BackgroundRenderer.drawWeatherOverlay(canvas, scene.weatherEffect, activeLighting, timeSec)
        }

        canvas.restoreToCount(fgPlaneSave)

        // 5. Restore camera / B&W freeze & render CameraFX post-character overlay FX cleanly BEFORE PiP, subtitles & watermark
        cameraFx.endParallaxCameraScene(
            canvas = canvas,
            width = logicalW,
            height = logicalH,
            timeSec = timeSec,
            shotPlan = shotPlan
        )

        // 5a. Cinema OTT Polish Pack: Warm earthy Panchayat color grade (day/evening) / cool moonlight slate (night)
        //     + soft outer-corner radial vignette rgba(10, 8, 6, 0.22), zero per-frame allocations!
        if (!isBwFreezeNow) {
            drawCinemaColorGradeAndVignette(
                canvas = canvas,
                width = logicalW,
                height = logicalH,
                lighting = activeLighting
            )
        }

        // 5b. Picture-in-Picture (PiP) Animated Corner Cutaway Mini-Screen
        val activeBubble = activeLine?.cutawayBubble
        if (activeBubble != null && !isBwFreezeNow) {
            val bubbleStartSec = activeLine.startSec
            val bubbleEndSec = if (activeLine.endSec > activeLine.startSec) {
                activeLine.endSec
            } else {
                activeLine.startSec + (activeLine.durationMs / 1000f)
            }
            val speakerScreenX = (choreographyPlan.propChoreography.speakerXNorm.coerceIn(0.15f, 0.85f)) * logicalW
            StoryPropEngine.drawCutawayThoughtBubble(
                canvas = canvas,
                cutaway = activeBubble,
                speakerStageX = speakerScreenX,
                lineStartSec = bubbleStartSec,
                lineEndSec = bubbleEndSec,
                timeSec = timeSec,
                customAssets = customAssets,
                stageWidth = logicalW,
                stageHeight = logicalH,
                cueText = activeLine.text
            )
        }

        // 5c. Resolve Optional Phulera Breaking News Parody Ticker (ONLY when toggle is ON)
        val breakingNewsState = ViralSignatureFxEngine.resolveBreakingNewsTrigger(
            activeLine = activeLine,
            timeSec = timeSec,
            viralFxConfig = viralFxConfig
        )
        val tickerBottomLift = if (breakingNewsState != null) {
            if (isPortrait) 82f else 66f
        } else {
            0f
        }

        // 6. Clean Broadcast-Ready Toggleable Bottom Subtitles
        val subtitleText = activeLine?.text.orEmpty().trim()
        if (showSubtitle && subtitleText.isNotBlank()) {
            val maxSubW = when {
                isShortVerticalMode && isPortrait -> 920f
                isPortrait -> 880f
                else -> 1360f
            }
            subtitleTextPaint.textSize = when {
                isShortVerticalMode && isPortrait -> 46f
                isPortrait -> 34f
                else -> 38f
            }
            subtitleTextPaint.isFakeBoldText = isShortVerticalMode && isPortrait
            subtitleTextPaint.color = if (isShortVerticalMode && isPortrait) {
                Color.parseColor("#FFF475")
            } else {
                Color.parseColor("#FFFDF8")
            }
            val lines = wrapTextByPixelWidth(subtitleText, subtitleTextPaint, maxWidthPx = maxSubW).take(2)
            if (lines.isNotEmpty()) {
                val maxLineWidth = lines.maxOf { subtitleTextPaint.measureText(it) }
                val padX = if (isPortrait) 34f else 42f
                val boxHalfW = (maxLineWidth * 0.5f + padX).coerceIn(
                    if (isPortrait) 240f else 280f,
                    if (isPortrait) 504f else 740f
                )
                val centerX = logicalW * 0.5f
                val baseBoxBottom = when {
                    isShortVerticalMode && isPortrait -> logicalH - 270f
                    isPortrait -> logicalH - 110f
                    else -> 1044f
                }
                val boxBottom = baseBoxBottom - tickerBottomLift
                val lineHeight = if (isShortVerticalMode && isPortrait) 58f else 48f
                val boxTop = if (lines.size == 1) boxBottom - (lineHeight + 36f) else boxBottom - (lineHeight * 2f + 34f)

                subtitleBgPaint.color = Color.argb(if (isShortVerticalMode) 204 else 182, 10, 10, 16)
                subtitleBgRect.set(centerX - boxHalfW, boxTop, centerX + boxHalfW, boxBottom)
                canvas.drawRoundRect(
                    subtitleBgRect,
                    if (isShortVerticalMode) 20f else 16f,
                    if (isShortVerticalMode) 20f else 16f,
                    subtitleBgPaint
                )

                if (lines.size == 1) {
                    val textY = boxTop + (boxBottom - boxTop) * 0.64f
                    canvas.drawText(lines[0], centerX, textY, subtitleTextPaint)
                } else {
                    val y1 = boxTop + lineHeight + 4f
                    val y2 = y1 + lineHeight
                    canvas.drawText(lines[0], centerX, y1, subtitleTextPaint)
                    canvas.drawText(lines[1], centerX, y2, subtitleTextPaint)
                }
            }
            subtitleTextPaint.isFakeBoldText = false
            subtitleTextPaint.color = Color.parseColor("#FFFDF8")
        }

        // 6b. Render Optional 4-Second Phulera Breaking News Parody Ticker cleanly at the bottom strip
        if (breakingNewsState != null) {
            ViralSignatureFxEngine.drawBreakingNewsParodyTicker(
                canvas = canvas,
                width = logicalW,
                height = logicalH,
                state = breakingNewsState,
                timeSec = timeSec,
                typeface = subtitleTextPaint.typeface
            )
        }

        // 7. Tiny Subtle Corner Channel Watermark
        drawChannelWatermark(canvas, introConfig, logicalW, logicalH)

        canvas.restore()
    }

    private fun drawPortraitBackdropExtension(
        canvas: Canvas,
        logicalW: Float,
        logicalH: Float,
        lighting: com.example.model.LightingMode
    ) {
        val skyColor = when (lighting) {
            com.example.model.LightingMode.DAY -> Color.parseColor("#62B6FF")
            com.example.model.LightingMode.EVENING -> Color.parseColor("#351E54")
            com.example.model.LightingMode.NIGHT -> Color.parseColor("#0A0F28")
            com.example.model.LightingMode.RAIN -> Color.parseColor("#354351")
        }
        val groundColor = when (lighting) {
            com.example.model.LightingMode.DAY -> Color.parseColor("#A47949")
            com.example.model.LightingMode.EVENING -> Color.parseColor("#6E482D")
            com.example.model.LightingMode.NIGHT -> Color.parseColor("#2A241E")
            com.example.model.LightingMode.RAIN -> Color.parseColor("#544A3D")
        }
        disclaimerBgPaint.color = skyColor
        canvas.drawRect(0f, 0f, logicalW, logicalH * 0.56f, disclaimerBgPaint)
        disclaimerBgPaint.color = groundColor
        canvas.drawRect(0f, logicalH * 0.56f, logicalW, logicalH, disclaimerBgPaint)
        disclaimerBgPaint.color = Color.BLACK
    }

    /**
     * Renders the 5-Second Opening Disclaimer Card (00:00 to 00:05):
     * Pure #000000 black background, crisp centered bold white "Disclaimer" heading,
     * cleanly wrapped white body typography with gentle fade-in/fade-out, and optional Channel Watermark.
     */
    fun renderOpeningDisclaimerFrame(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        introConfig: IntroConfig,
        elapsedSec: Float
    ) {
        if (targetWidth <= 0f || targetHeight <= 0f) return
        val isPortrait = targetHeight > targetWidth
        val logicalW = if (isPortrait) 1080f else 1920f
        val logicalH = if (isPortrait) 1920f else 1080f
        val uniformScale = minOf(targetWidth / logicalW, targetHeight / logicalH)
        val offsetX = (targetWidth - logicalW * uniformScale) * 0.5f
        val offsetY = (targetHeight - logicalH * uniformScale) * 0.5f

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.translate(offsetX, offsetY)
        canvas.scale(uniformScale, uniformScale)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        // Pure crisp #000000 black screen
        canvas.drawRect(0f, 0f, logicalW, logicalH, disclaimerBgPaint)

        // Smooth broadcast fade-in (0.0..0.4s) & fade-out (4.6..5.0s)
        val totalSec = (introConfig.disclaimerDurationMs / 1000f).coerceAtLeast(1f)
        val fadeIn = (elapsedSec / 0.45f).coerceIn(0f, 1f)
        val fadeOut = ((totalSec - elapsedSec) / 0.45f).coerceIn(0f, 1f)
        val textAlpha = (minOf(fadeIn, fadeOut) * 255f).toInt().coerceIn(0, 255)

        val headingPaint = disclaimerHeadingPaint.apply {
            color = Color.argb(textAlpha, 255, 255, 255)
            textSize = 68f
        }
        val dividerPaint = disclaimerDividerPaint.apply {
            color = Color.argb((textAlpha * 0.55f).toInt(), 255, 255, 255)
        }
        val bodyPaint = disclaimerBodyPaint.apply {
            color = Color.argb((textAlpha * 0.94f).toInt(), 245, 245, 248)
        }

        val bodyText = introConfig.disclaimerText.trim().ifBlank {
            com.example.model.DEFAULT_DISCLAIMER_TEXT
        }
        val safeMaxBodyW = if (isPortrait) 880f else 1480f
        val wrappedLines = wrapTextByPixelWidth(bodyText, bodyPaint, maxWidthPx = safeMaxBodyW)
        val lineHeight = 58f
        val blockHeight = 96f + 36f + (wrappedLines.size * lineHeight)
        val startY = ((logicalH - blockHeight) / 2f).coerceAtLeast(140f)

        // Bold "Disclaimer" heading
        canvas.drawText("Disclaimer", logicalW * 0.5f, startY + 56f, headingPaint)

        // Crisp centered rule under heading
        canvas.drawLine(
            logicalW * 0.5f - 140f,
            startY + 84f,
            logicalW * 0.5f + 140f,
            startY + 84f,
            dividerPaint
        )

        // Centered white body paragraphs
        var cursorY = startY + 148f
        wrappedLines.forEach { line ->
            canvas.drawText(line, logicalW * 0.5f, cursorY, bodyPaint)
            cursorY += lineHeight
        }

        // Bottom-right Channel Logo / Watermark badge
        drawChannelWatermark(canvas, introConfig, logicalW, logicalH)

        canvas.restore()
    }

    /**
     * Renders the editable Episode Title Card (2s–6s configurable) right before Scene 1 begins.
     * Supports editable Presents Line, auto-cleaned Main Title (zero clipping inside 16:9 canvas),
     * editable Bottom Subtitle / Tagline, Accent Color Theme (Gold/Saffron/Emerald/Crimson),
     * and optional PNG Channel Logo corner watermark.
     */
    fun renderEpisodeTitleCardFrame(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        episode: ComedyEpisode,
        introConfig: IntroConfig,
        elapsedSec: Float
    ) {
        if (targetWidth <= 0f || targetHeight <= 0f) return
        val isPortrait = targetHeight > targetWidth
        val logicalW = if (isPortrait) 1080f else 1920f
        val logicalH = if (isPortrait) 1920f else 1080f
        val uniformScale = minOf(targetWidth / logicalW, targetHeight / logicalH)
        val offsetX = (targetWidth - logicalW * uniformScale) * 0.5f
        val offsetY = (targetHeight - logicalH * uniformScale) * 0.5f

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.translate(offsetX, offsetY)
        canvas.scale(uniformScale, uniformScale)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        val theme = introConfig.titleCardAccentTheme
        val accentRgb = Color.parseColor(theme.accentHex)
        val secondaryRgb = Color.parseColor(theme.secondaryHex)

        // Thread-safe studio cinematic gradient backdrop matching selected Accent Theme
        val localBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, logicalW, logicalH,
                Color.parseColor(theme.bgStartHex),
                Color.parseColor(theme.bgEndHex),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, logicalW, logicalH, localBgPaint)

        // Subtle broadcast letterbox accent frame inside safe margins
        val totalSec = (introConfig.titleCardDurationMs / 1000f).coerceAtLeast(1f)
        val fadeIn = (elapsedSec / 0.4f).coerceIn(0f, 1f)
        val fadeOut = ((totalSec - elapsedSec) / 0.4f).coerceIn(0f, 1f)
        val alpha = (minOf(fadeIn, fadeOut) * 255f).toInt().coerceIn(0, 255)

        titleCardBorderPaint.color = Color.argb((alpha * 0.24f).toInt(), Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
        titleCardBorderRect.set(
            if (isPortrait) 54f else 84f,
            if (isPortrait) 72f else 64f,
            logicalW - (if (isPortrait) 54f else 84f),
            logicalH - (if (isPortrait) 72f else 64f)
        )
        canvas.drawRoundRect(titleCardBorderRect, 28f, 28f, titleCardBorderPaint)

        // Safe horizontal content area so text NEVER clips
        val safeMaxWidth = if (isPortrait) 880f else 1480f

        val presentsText = introConfig.resolvedPresentsLine()
        val mainTitleText = introConfig.resolvedMainTitle(episode.title)
        val subtitleText = introConfig.resolvedSubtitle(episode.subtitle)

        val presentsPaint = titleCardPresentsPaint.apply {
            color = Color.argb(alpha, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
            textSize = 34f
        }
        // Shrink presents line slightly if very long so it stays cleanly on 1–2 lines
        if (presentsPaint.measureText(presentsText) > safeMaxWidth) {
            presentsPaint.textSize = 28f
        }
        val presentsLines = wrapTextByPixelWidth(presentsText, presentsPaint, safeMaxWidth).take(2)

        // Auto-fit Main Episode Title font size so long titles wrap crisply with zero clipping
        val titlePaint = titleCardTitlePaint.apply {
            color = Color.argb(alpha, 255, 253, 245)
            textSize = 84f
            setShadowLayer(12f, 0f, 4f, Color.argb((alpha * 0.45f).toInt(), 0, 0, 0))
        }
        var titleLines = wrapTextByPixelWidth(mainTitleText, titlePaint, safeMaxWidth)
        if (titleLines.size > 2 || titleLines.any { titlePaint.measureText(it) > safeMaxWidth }) {
            titlePaint.textSize = 68f
            titleLines = wrapTextByPixelWidth(mainTitleText, titlePaint, safeMaxWidth)
        }
        if (titleLines.size > 3 || titleLines.any { titlePaint.measureText(it) > safeMaxWidth }) {
            titlePaint.textSize = 54f
            titleLines = wrapTextByPixelWidth(mainTitleText, titlePaint, safeMaxWidth).take(3)
        }

        val subtitlePaint = titleCardSubtitlePaint.apply {
            color = Color.argb((alpha * 0.92f).toInt(), Color.red(secondaryRgb), Color.green(secondaryRgb), Color.blue(secondaryRgb))
            textSize = 38f
        }
        var subtitleLines = wrapTextByPixelWidth(subtitleText, subtitlePaint, safeMaxWidth)
        if (subtitleLines.size > 2) {
            subtitlePaint.textSize = 32f
            subtitleLines = wrapTextByPixelWidth(subtitleText, subtitlePaint, safeMaxWidth).take(2)
        }

        val rulePaint = titleCardRulePaint.apply {
            color = Color.argb(alpha, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
        }

        // Compute total vertical stack height to center the entire Title Card composition perfectly
        val titleCardLogo = introConfig.effectiveLogoBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val logoDiameter = if (titleCardLogo != null) 156f else 0f
        val logoBottomGap = if (titleCardLogo != null) 28f else 0f
        val presentsLineH = presentsPaint.textSize * 1.35f
        val titleLineH = titlePaint.textSize * 1.22f
        val subtitleLineH = subtitlePaint.textSize * 1.35f

        val totalBlockH = logoDiameter +
            logoBottomGap +
            (presentsLines.size * presentsLineH) +
            32f +
            (titleLines.size * titleLineH) +
            40f + // rule gap
            34f +
            (subtitleLines.size * subtitleLineH)

        var cursorY = ((logicalH - totalBlockH) * 0.5f).coerceAtLeast(112f)

        // 0. Centered Circular Official Deshi Katha Logo Emblem above Presents Line
        if (titleCardLogo != null) {
            val cx = logicalW * 0.5f
            val cy = cursorY + (logoDiameter * 0.5f)
            val radius = logoDiameter * 0.5f

            titleCardGlowPaint.color = Color.argb((alpha * 0.24f).toInt(), Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
            canvas.drawCircle(cx, cy, radius + 10f, titleCardGlowPaint)

            titleCardClipPath.reset()
            titleCardClipPath.addCircle(cx, cy, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(titleCardClipPath)
            titleCardLogoPaint.alpha = alpha
            titleCardLogoDstRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawBitmap(titleCardLogo, null, titleCardLogoDstRect, titleCardLogoPaint)
            canvas.restore()

            titleCardRingPaint.color = Color.argb((alpha * 0.72f).toInt(), Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
            canvas.drawCircle(cx, cy, radius, titleCardRingPaint)

            cursorY += logoDiameter + logoBottomGap
        }

        cursorY += presentsPaint.textSize

        // 1. Top Presents Line
        presentsLines.forEach { line ->
            canvas.drawText(line, logicalW * 0.5f, cursorY, presentsPaint)
            cursorY += presentsLineH
        }
        cursorY += 28f

        // 2. Main Episode Title
        titleLines.forEach { line ->
            canvas.drawText(line, logicalW * 0.5f, cursorY, titlePaint)
            cursorY += titleLineH
        }

        // 3. Ornamental Accent Divider Rule
        val ruleY = cursorY - (titleLineH * 0.25f) + 20f
        canvas.drawLine(logicalW * 0.5f - 200f, ruleY, logicalW * 0.5f + 200f, ruleY, rulePaint)
        titleCardDotPaint.color = Color.argb(alpha, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
        canvas.drawCircle(logicalW * 0.5f, ruleY, 7f, titleCardDotPaint)

        // 4. Clean Editable Bottom Subtitle / Tagline
        cursorY = ruleY + 52f
        subtitleLines.forEach { line ->
            canvas.drawText(line, logicalW * 0.5f, cursorY, subtitlePaint)
            cursorY += subtitleLineH
        }

        canvas.restore()
    }

    /**
     * Renders the 5.5-second Branded "Subscribe to DESHI KATHA" Outro End-Screen.
     * Supports both 16:9 Landscape (1920x1080 logical) and 9:16 Portrait (1080x1920 logical) layouts
     * cleanly with zero emoji-tofu artifacts (bell icon & crest are procedurally drawn).
     */
    fun renderBrandedOutroFrame(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        introConfig: IntroConfig,
        outroElapsedSec: Float,
        context: Context? = null
    ) {
        if (targetWidth <= 0f || targetHeight <= 0f) return

        val isPortrait = targetHeight > targetWidth
        val logicalW = if (isPortrait) 1080f else 1920f
        val logicalH = if (isPortrait) 1920f else 1080f

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.scale(targetWidth / logicalW, targetHeight / logicalH)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        val totalSec = (introConfig.outroDurationMs / 1000f).coerceAtLeast(2.0f)
        val t = outroElapsedSec.coerceIn(0f, totalSec)

        // 1. Twilight-Indigo to Warm Twilight-Gold Backdrop Gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, logicalW * 0.65f, logicalH,
                intArrayOf(
                    Color.parseColor("#0D0F26"),
                    Color.parseColor("#1D1942"),
                    Color.parseColor("#472638"),
                    Color.parseColor("#73421E")
                ),
                floatArrayOf(0f, 0.42f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, logicalW, logicalH, bgPaint)

        // Warm radial spotlight behind the centered emblem & title
        val spotCenterY = if (isPortrait) logicalH * 0.43f else logicalH * 0.42f
        val spotRadius = if (isPortrait) 720f else 860f
        val spotlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                logicalW * 0.5f,
                spotCenterY,
                spotRadius,
                intArrayOf(
                    Color.argb(95, 255, 198, 66),
                    Color.argb(38, 255, 152, 48),
                    Color.argb(0, 13, 15, 38)
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, logicalW, logicalH, spotlightPaint)

        // Subtle golden bokeh & animated sparkles
        val bokehPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        for (i in 0 until 18) {
            val fx = ((i * 193 + 71) % 100) / 100f
            val fy = ((i * 257 + 37) % 100) / 100f
            val driftX = sin(t * (0.55f + (i % 4) * 0.14f) + i) * 18f
            val driftY = cos(t * (0.45f + (i % 3) * 0.18f) + i * 1.7f) * 14f
            val px = fx * logicalW + driftX
            val py = fy * logicalH + driftY
            val pulse = 0.45f + 0.55f * (0.5f + 0.5f * sin(t * 2.2f + i * 0.9f))
            val r = (10f + (i % 5) * 9f) * (if (isPortrait) 0.92f else 1.0f)
            bokehPaint.color = Color.argb((pulse * 46f).toInt().coerceIn(8, 52), 255, 212, 92)
            canvas.drawCircle(px, py, r, bokehPaint)
            if (i % 3 == 0) {
                bokehPaint.color = Color.argb((pulse * 120f).toInt().coerceIn(15, 130), 255, 240, 175)
                canvas.drawCircle(px, py, 3.2f, bokehPaint)
            }
        }

        // Subtle ornamental studio frame border
        val marginX = if (isPortrait) 48f else 72f
        val marginY = if (isPortrait) 72f else 54f
        val frameBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
            color = Color.argb(64, 255, 208, 86)
        }
        canvas.drawRoundRect(
            RectF(marginX, marginY, logicalW - marginX, logicalH - marginY),
            32f,
            32f,
            frameBorderPaint
        )

        // Smooth staggered entrance animations
        val emblemScale = (0.76f + 0.24f * (t / 0.55f).coerceIn(0f, 1f))
        val textTitleface = resolveThumbnailTitleTypeface(context)
        val needFakeBold = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) textTitleface.weight < 700 else false
        val safeTextW = logicalW * 0.84f

        // 2. Centered Golden DESHI KATHA Emblem Badge
        val cx = logicalW * 0.5f
        val emblemRadius = (if (isPortrait) 128f else 112f) * emblemScale
        val emblemCenterY = if (isPortrait) 455f else 245f

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 255, 204, 64)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, emblemCenterY, emblemRadius + 18f, haloPaint)

        val customLogo = introConfig.effectiveLogoBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        if (customLogo != null) {
            val clipPath = Path().apply { addCircle(cx, emblemCenterY, emblemRadius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)
            val dst = RectF(
                cx - emblemRadius,
                emblemCenterY - emblemRadius,
                cx + emblemRadius,
                emblemCenterY + emblemRadius
            )
            canvas.drawBitmap(customLogo, null, dst, titleCardLogoPaint)
            canvas.restore()
        } else {
            val crestFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx, emblemCenterY - emblemRadius * 0.2f, emblemRadius * 1.15f,
                    intArrayOf(Color.parseColor("#FFD95A"), Color.parseColor("#D97706"), Color.parseColor("#5C2D0C")),
                    floatArrayOf(0f, 0.65f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, emblemCenterY, emblemRadius, crestFillPaint)
            val dkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1A1006")
                textSize = emblemRadius * 0.72f
                typeface = textTitleface
                isFakeBoldText = needFakeBold
                textAlign = Paint.Align.CENTER
            }
            val dkFm = dkPaint.fontMetrics
            canvas.drawText("DK", cx, emblemCenterY - (dkFm.ascent + dkFm.descent) * 0.5f, dkPaint)
        }

        val goldRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.parseColor("#FFD43B")
        }
        canvas.drawCircle(cx, emblemCenterY, emblemRadius, goldRingPaint)

        // 3. Auto-Fitted Bold English Heading: "SUBSCRIBE TO DESHI KATHA"
        val headingStr = "SUBSCRIBE TO DESHI KATHA"
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD43B")
            style = Paint.Style.FILL
            typeface = textTitleface
            isFakeBoldText = needFakeBold
            textAlign = Paint.Align.CENTER
            setShadowLayer(12f, 0f, 5f, Color.argb(210, 0, 0, 0))
        }
        val headingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 12, 8, 22)
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            typeface = textTitleface
            isFakeBoldText = needFakeBold
            textAlign = Paint.Align.CENTER
        }
        var headingSize = if (isPortrait) 68f else 74f
        headingPaint.textSize = headingSize
        while (headingSize > 34f && headingPaint.measureText(headingStr) > safeTextW) {
            headingSize -= 3f
            headingPaint.textSize = headingSize
        }
        headingStrokePaint.textSize = headingSize
        headingStrokePaint.strokeWidth = (headingSize * 0.14f).coerceIn(5f, 9f)

        val headingY = if (isPortrait) 720f else 468f
        canvas.drawText(headingStr, cx, headingY, headingStrokePaint)
        canvas.drawText(headingStr, cx, headingY, headingPaint)

        // 4. Bold Hindi Subheadline: "देशी कथा को अभी सब्सक्राइब करें!"
        val hindiSubStr = "देशी कथा को अभी सब्सक्राइब करें!"
        val hindiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFF8E6")
            typeface = textTitleface
            isFakeBoldText = needFakeBold
            textAlign = Paint.Align.CENTER
            setShadowLayer(8f, 0f, 3f, Color.argb(190, 0, 0, 0))
        }
        var hindiSize = if (isPortrait) 46f else 48f
        hindiPaint.textSize = hindiSize
        while (hindiSize > 26f && hindiPaint.measureText(hindiSubStr) > safeTextW) {
            hindiSize -= 2f
            hindiPaint.textSize = hindiSize
        }
        val hindiY = headingY + (if (isPortrait) 78f else 72f)
        canvas.drawText(hindiSubStr, cx, hindiY, hindiPaint)

        // 5. Animated YouTube-Red "SUBSCRIBE" Pill + Ringing Golden Bell
        val pillEntrance = ((t - 0.35f) / 0.45f).coerceIn(0f, 1f)
        val pillPulse = 1f + 0.045f * sin(t * 4.4f)
        val pillScale = (0.72f + 0.28f * pillEntrance) * pillPulse
        val pillCenterY = if (isPortrait) 1040f else 690f
        val pillW = if (isPortrait) 540f else 470f
        val pillH = if (isPortrait) 128f else 112f

        canvas.save()
        canvas.translate(cx, pillCenterY)
        canvas.scale(pillScale, pillScale)

        val pillShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(-pillW * 0.5f, -pillH * 0.5f + 8f, pillW * 0.5f, pillH * 0.5f + 8f),
            pillH * 0.5f,
            pillH * 0.5f,
            pillShadowPaint
        )

        val pillGradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, -pillH * 0.5f, 0f, pillH * 0.5f,
                Color.parseColor("#FF1F1F"),
                Color.parseColor("#B91C1C"),
                Shader.TileMode.CLAMP
            )
        }
        val pillRect = RectF(-pillW * 0.5f, -pillH * 0.5f, pillW * 0.5f, pillH * 0.5f)
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, pillGradPaint)

        val pillRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(190, 255, 224, 130)
        }
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, pillRimPaint)

        // Play Triangle on left of pill
        val playTriX = -pillW * 0.34f
        val playTriPath = Path().apply {
            moveTo(playTriX - 11f, -15f)
            lineTo(playTriX + 16f, 0f)
            lineTo(playTriX - 11f, 15f)
            close()
        }
        val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawPath(playTriPath, whiteFill)

        // Bold SUBSCRIBE label centered cleanly
        val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (isPortrait) 44f else 40f
            typeface = textTitleface
            isFakeBoldText = true
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        val subFm = subLabelPaint.fontMetrics
        canvas.drawText("SUBSCRIBE", -6f, -(subFm.ascent + subFm.descent) * 0.5f, subLabelPaint)

        // Procedurally Drawn Animated Golden Bell on Right of Pill (zero emoji dependency!)
        val bellX = pillW * 0.34f
        val bellSwingDeg = sin(t * 14f) * 14f * (0.4f + 0.6f * abs(sin(t * 2.2f)))
        canvas.save()
        canvas.translate(bellX, -14f)
        canvas.rotate(bellSwingDeg)

        val goldBellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD43B")
            style = Paint.Style.FILL
        }
        val bellBody = Path().apply {
            moveTo(0f, -6f)
            cubicTo(15f, -6f, 16f, 12f, 20f, 22f)
            lineTo(-20f, 22f)
            cubicTo(-16f, 12f, -15f, -6f, 0f, -6f)
            close()
        }
        canvas.drawCircle(0f, -8f, 4f, goldBellPaint)
        canvas.drawPath(bellBody, goldBellPaint)
        canvas.drawRoundRect(RectF(-22f, 20f, 22f, 25f), 2.5f, 2.5f, goldBellPaint)
        canvas.drawCircle(0f, 29f, 5f, goldBellPaint)
        canvas.restore()

        // Bell ring waves when swinging
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
            strokeCap = Paint.Cap.ROUND
            color = Color.argb(200, 255, 224, 120)
        }
        canvas.drawArc(RectF(bellX + 16f, -16f, bellX + 34f, 12f), -45f, 90f, false, wavePaint)
        canvas.drawArc(RectF(bellX - 34f, -16f, bellX - 16f, 12f), 135f, 90f, false, wavePaint)

        canvas.restore()

        // 6. Action Strip Below Pill: "LIKE  •  COMMENT  •  SHARE"
        val stripY = if (isPortrait) 1220f else 840f
        val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(225, 255, 232, 178)
            textSize = if (isPortrait) 32f else 30f
            typeface = textTitleface
            isFakeBoldText = needFakeBold
            letterSpacing = 0.14f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("LIKE   •   COMMENT   •   SHARE", cx, stripY, stripPaint)

        // Subtle tagline footer
        val footerStr = "Thanks for watching! New Village Comedy Episode Every Week"
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 236, 228, 214)
            textSize = if (isPortrait) 26f else 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(footerStr, cx, if (isPortrait) logicalH - 165f else logicalH - 96f, footerPaint)

        // 7. Smooth 0.6s Black Fade-In (0.0s..0.6s) & 0.6s Black Fade-Out (last 0.6s)
        val fadeInBlackAlpha = (1f - (t / 0.6f).coerceIn(0f, 1f))
        val fadeOutBlackAlpha = (1f - ((totalSec - t) / 0.6f).coerceIn(0f, 1f))
        val blackOverlayAlpha = maxOf(fadeInBlackAlpha, fadeOutBlackAlpha).coerceIn(0f, 1f)
        if (blackOverlayAlpha > 0.005f) {
            val fadeOverlayPaint = Paint().apply {
                color = Color.argb((blackOverlayAlpha * 255f).toInt().coerceIn(0, 255), 0, 0, 0)
            }
            canvas.drawRect(0f, 0f, logicalW, logicalH, fadeOverlayPaint)
        }

        canvas.restore()
    }

    /**
     * Draws a crisp bottom-right Channel Watermark on 1920x1080 logical Canvas (scaled sharply for 4K).
     * Renders the official circular Deshi Katha logo (64x64 at 1080p, opacity 0.85) or a user-uploaded
     * replacement logo PNG, falling back to a clean text monogram badge if unavailable.
     */
    private fun drawChannelWatermark(
        canvas: Canvas,
        introConfig: IntroConfig,
        logicalW: Float = 1920f,
        logicalH: Float = 1080f
    ) {
        if (!introConfig.showChannelWatermark) return

        val customLogo = introConfig.channelLogoBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val officialLogo = introConfig.defaultBrandLogoBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val activeLogo = customLogo ?: officialLogo

        if (activeLogo != null) {
            val watermarkAlpha = (0.85f * 255f).toInt() // Exact 0.85 opacity
            val right = logicalW - 36f
            val bottom = logicalH - 34f
            val isSquareOrDefault = customLogo == null ||
                (activeLogo.width.toFloat() / activeLogo.height.toFloat() in 0.85f..1.18f)

            if (isSquareOrDefault) {
                // Exact 64x64 circular badge at 1080p (scales cleanly to 128x128 at 4K UHD)
                val badgeSize = 64f
                val radius = badgeSize * 0.5f
                val cx = right - radius
                val cy = bottom - radius

                canvas.drawCircle(cx, cy + 2f, radius + 2.5f, watermarkShadowPaint)

                watermarkClipPath.reset()
                watermarkClipPath.addCircle(cx, cy, radius, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(watermarkClipPath)
                watermarkBmpPaint.alpha = watermarkAlpha
                watermarkDstRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
                canvas.drawBitmap(activeLogo, null, watermarkDstRect, watermarkBmpPaint)
                canvas.restore()

                canvas.drawCircle(cx, cy, radius, watermarkRimPaint)
            } else {
                val maxLogoW = 164f
                val maxLogoH = 64f
                val scale = minOf(maxLogoW / activeLogo.width.toFloat(), maxLogoH / activeLogo.height.toFloat())
                val drawW = (activeLogo.width * scale).coerceAtLeast(24f)
                val drawH = (activeLogo.height * scale).coerceAtLeast(24f)
                watermarkDstRect.set(right - drawW, bottom - drawH, right, bottom)
                watermarkBmpPaint.alpha = watermarkAlpha
                canvas.drawBitmap(activeLogo, null, watermarkDstRect, watermarkBmpPaint)
            }
            return
        }

        val label = introConfig.channelWatermarkText.trim().ifBlank { "Deshi Katha" }
        val accentRgb = Color.parseColor(introConfig.titleCardAccentTheme.accentHex)

        val textW = watermarkTextPaint.measureText(label)
        val badgeH = 34f
        val iconSize = 18f
        val padH = 11f
        val gap = 7f
        val badgeW = padH + iconSize + gap + textW + padH
        val right = logicalW - 26f
        val bottom = logicalH - 22f
        val left = (right - badgeW).coerceAtLeast(logicalW - 420f)
        val top = bottom - badgeH

        watermarkDstRect.set(left, top, right, bottom)
        canvas.drawRoundRect(watermarkDstRect, 9f, 9f, watermarkBgPaint)
        canvas.drawRoundRect(watermarkDstRect, 9f, 9f, watermarkBorderPaint)

        watermarkEmblemPaint.color = Color.argb(195, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
        val cx = left + padH + iconSize * 0.5f
        val cy = top + badgeH * 0.5f
        canvas.drawCircle(cx, cy, iconSize * 0.5f, watermarkEmblemPaint)

        canvas.drawText(label.first().uppercase(), cx, cy + 4.5f, watermarkMonogramPaint)
        canvas.drawText(label, left + padH + iconSize + gap, cy + 7f, watermarkTextPaint)
    }

    private fun wrapTextByPixelWidth(text: String, paint: Paint, maxWidthPx: Float): List<String> {
        val result = mutableListOf<String>()
        text.split('\n').forEach { paragraph ->
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return@forEach
            val current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidthPx) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(word)
                } else {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.clear()
                    }
                    current.append(word)
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }
        return result
    }

    private fun wrapText(text: String, maxCharsPerLine: Int): List<String> {
        if (text.length <= maxCharsPerLine) return listOf(text)
        val words = text.split(" ")
        val first = StringBuilder()
        val second = StringBuilder()
        var fillingFirst = true
        for (word in words) {
            if (fillingFirst && first.length + word.length + 1 <= maxCharsPerLine) {
                if (first.isNotEmpty()) first.append(' ')
                first.append(word)
            } else {
                fillingFirst = false
                if (second.length + word.length + 1 <= maxCharsPerLine + 8) {
                    if (second.isNotEmpty()) second.append(' ')
                    second.append(word)
                }
            }
        }
        return listOf(first.toString(), second.toString()).filter { it.isNotBlank() }
    }

    @Volatile
    private var cachedThumbnailTypeface: Typeface? = null

    private fun resolveThumbnailTitleTypeface(context: Context?): Typeface {
        cachedThumbnailTypeface?.let { return it }
        val built = runCatching {
            if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val devanagariFont = Font.Builder(context.resources, R.font.noto_sans_devanagari).build()
                val hindFont = Font.Builder(context.resources, R.font.hind).build()
                val poppinsFont = Font.Builder(context.resources, R.font.poppins).build()
                val baseFamily = FontFamily.Builder(devanagariFont).build()
                val customTypeface = Typeface.CustomFallbackBuilder(baseFamily)
                    .addCustomFallback(FontFamily.Builder(hindFont).build())
                    .addCustomFallback(FontFamily.Builder(poppinsFont).build())
                    .setStyle(FontStyle(FontWeightCompat.BLACK, FontStyle.FONT_SLANT_UPRIGHT))
                    .build()
                Typeface.create(customTypeface, 900, false)
            } else if (context != null) {
                val base = ResourcesCompat.getFont(context, R.font.noto_sans_devanagari)
                    ?: ResourcesCompat.getFont(context, R.font.poppins)
                    ?: Typeface.SANS_SERIF
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Typeface.create(base, 900, false)
                } else {
                    Typeface.create(base, Typeface.BOLD)
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Typeface.create(Typeface.SANS_SERIF, 900, false)
                } else {
                    Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
            }
        }.getOrElse {
            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        if (context != null) {
            cachedThumbnailTypeface = built
        }
        return built
    }

    private object FontWeightCompat {
        const val BLACK = 900
    }

    /**
     * Word-wraps Hindi Devanagari + English titles cleanly by pixel width without dropping or clipping words.
     */
    private fun wrapThumbnailWordsByWidth(text: String, paint: Paint, maxWidthPx: Float): List<String> {
        val result = mutableListOf<String>()
        val strokePad = if (paint.style == Paint.Style.STROKE || paint.strokeWidth > 0f) paint.strokeWidth else 0f
        val effectiveMax = (maxWidthPx - strokePad).coerceAtLeast(100f)

        text.split('\n').forEach { paragraph ->
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return@forEach
            val current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= effectiveMax) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(word)
                } else {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.clear()
                    }
                    // If a single unbroken token itself exceeds effectiveMax, split cleanly by character
                    if (paint.measureText(word) <= effectiveMax) {
                        current.append(word)
                    } else {
                        var chunk = StringBuilder()
                        for (ch in word) {
                            val next = chunk.toString() + ch
                            if (chunk.isNotEmpty() && paint.measureText(next) > effectiveMax) {
                                result.add(chunk.toString())
                                chunk = StringBuilder().append(ch)
                            } else {
                                chunk.append(ch)
                            }
                        }
                        if (chunk.isNotEmpty()) {
                            current.append(chunk)
                        }
                    }
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }
        return result
    }

    data class ThumbnailPeakMoment(
        val sceneIndex: Int,
        val lineIndex: Int,
        val sceneId: String,
        val lineId: String?,
        val timestampSec: Float,
        val cameraCue: CameraCue,
        val emotion: Emotion?,
        val speakerId: String?,
        val score: Int,
        val reason: String
    )

    private val THUMBNAIL_DRAMA_KEYWORDS = listOf(
        "shock", "horror", "bhoot", "chudail", "daayan", "ghost", "haunted",
        "twist", "climax", "kaand", "scam", "ghotala", "tamasha", "dhamaka",
        "khatra", "pakda", "busted", "banrakas", "binod", "sachiv", "pradhan",
        "भूत", "चुड़ैल", "डायन", "घोटाला", "कांड", "धमाका", "खतरा", "बनराकस", "बिनोद", "सचीव", "तमाशा"
    )

    private val EPISODE_NUMBER_REGEX = Regex(
        "(?:episode|ep|भाग)\\s*[#:_-]*(\\d{1,4})|\\bep[_-]?(\\d{1,4})\\b",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_CONNECTOR_WORDS = setOf(
        "का", "की", "के", "को", "में", "पर", "से", "और", "या", "तो", "ने",
        "ka", "ki", "ke", "ko", "mein", "par", "se", "aur", "in", "on", "of", "the", "and", "with", "to"
    )

    /**
     * Pure-JVM Peak Drama Scanner: scans all scenes and cues in the loaded episode to pick
     * the highest-drama/emotion moment (prioritizing `FACE_ZOOM`, `DEADPAN_STARE`, `LOW_ANGLE_DRAMA`,
     * shock/horror/twist/climax/Banrakas/Binod/Sachiv moments) and returns its exact stage timestamp.
     */
    fun selectPeakDramaThumbnailCue(episode: ComedyEpisode): ThumbnailPeakMoment? {
        if (episode.scenes.isEmpty()) return null
        var best: ThumbnailPeakMoment? = null
        var cursorSec = 0f

        episode.scenes.forEachIndexed { sIdx, scene ->
            var sceneCursor = if (scene.startSec > 0f) scene.startSec else cursorSec
            if (scene.dialogueLines.isEmpty()) {
                val fallbackDuration = (scene.totalDurationMs / 1000f).coerceAtLeast(2f)
                val fallbackScore = 5 + sIdx
                val candidate = ThumbnailPeakMoment(
                    sceneIndex = sIdx,
                    lineIndex = -1,
                    sceneId = scene.sceneId,
                    lineId = null,
                    timestampSec = sceneCursor + minOf(fallbackDuration * 0.45f, 1.2f),
                    cameraCue = CameraCue.FACE_ZOOM,
                    emotion = Emotion.SHOCKED,
                    speakerId = scene.charactersPresent.firstOrNull()?.characterId,
                    score = fallbackScore,
                    reason = "Scene Highlight"
                )
                val currentBest = best
                if (currentBest == null || candidate.score > currentBest.score) {
                    best = candidate
                }
                cursorSec = maxOf(cursorSec, sceneCursor + fallbackDuration)
                return@forEachIndexed
            }

            scene.dialogueLines.forEachIndexed { lIdx, line ->
                val lineStart = if (line.endSec > line.startSec) {
                    line.startSec
                } else {
                    sceneCursor + (line.pauseBeforeMs / 1000f)
                }
                val lineDur = if (line.endSec > line.startSec) {
                    (line.endSec - line.startSec).coerceAtLeast(0.4f)
                } else {
                    (line.durationMs / 1000f).coerceAtLeast(0.8f)
                }
                val peakSec = lineStart + minOf(lineDur * 0.48f, 1.2f)

                var score = 0
                val reasons = mutableListOf<String>()

                when (line.cameraCue) {
                    CameraCue.FACE_ZOOM -> {
                        score += 40
                        reasons.add("FACE_ZOOM")
                    }
                    CameraCue.DEADPAN_STARE -> {
                        score += 38
                        reasons.add("DEADPAN_STARE")
                    }
                    CameraCue.LOW_ANGLE_DRAMA -> {
                        score += 36
                        reasons.add("LOW_ANGLE_DRAMA")
                    }
                    CameraCue.DEADPAN_ZOOM_IN -> {
                        score += 28
                        reasons.add("DEADPAN_ZOOM_IN")
                    }
                    CameraCue.COMIC_SHAKE -> {
                        score += 26
                        reasons.add("COMIC_SHAKE")
                    }
                    CameraCue.REACTION_CUT_TO -> {
                        score += 22
                        reasons.add("REACTION_CUT_TO")
                    }
                    CameraCue.AWKWARD_FREEZE_BW -> {
                        score += 20
                        reasons.add("AWKWARD_FREEZE")
                    }
                    CameraCue.WHIP_PAN_REACTION -> {
                        score += 18
                        reasons.add("WHIP_PAN")
                    }
                    CameraCue.ZOOM_SPEAKER,
                    CameraCue.ZOOM_LEFT_SPEAKER,
                    CameraCue.ZOOM_RIGHT_SPEAKER -> {
                        score += 14
                        reasons.add("ZOOM")
                    }
                    else -> Unit
                }

                when (line.emotion) {
                    Emotion.SHOCKED -> {
                        score += 18
                        reasons.add("SHOCKED")
                    }
                    Emotion.ANGRY -> {
                        score += 16
                        reasons.add("ANGRY")
                    }
                    Emotion.SARCASTIC -> {
                        score += 12
                        reasons.add("SARCASTIC")
                    }
                    Emotion.LAUGH -> score += 10
                    Emotion.CONFUSED -> score += 8
                    else -> Unit
                }

                val searchable = "${line.text} ${scene.title} ${line.cutawayBubble?.label.orEmpty()} ${line.breakingNews.orEmpty()}".lowercase()
                var kwHits = 0
                var kwBonus = 0
                for (kw in THUMBNAIL_DRAMA_KEYWORDS) {
                    if (searchable.contains(kw)) {
                        kwHits++
                        kwBonus += if (kwHits == 1) 14 else 7
                        if (kwBonus >= 28) break
                    }
                }
                if (kwBonus > 0) {
                    score += kwBonus
                    reasons.add("DRAMA")
                }

                val cleanSpeaker = line.speakerId.trim().lowercase()
                if (cleanSpeaker in setOf("banrakas", "binod", "sachiv_ji", "pradhan_ji", "kranti_devi", "mla_vidhayak", "police_constable")) {
                    score += 6
                }
                if (!line.breakingNews.isNullOrBlank()) score += 12
                if (line.cutawayBubble != null) score += 10
                if (line.explicitBwFreeze || line.explicitSfx) score += 6
                // Prefer mid-to-climax moments cleanly when scores match
                score += (sIdx * 2 + lIdx).coerceAtMost(8)

                val candidate = ThumbnailPeakMoment(
                    sceneIndex = sIdx,
                    lineIndex = lIdx,
                    sceneId = scene.sceneId,
                    lineId = line.id,
                    timestampSec = peakSec,
                    cameraCue = line.cameraCue,
                    emotion = line.emotion,
                    speakerId = line.speakerId,
                    score = score,
                    reason = reasons.distinct().take(2).joinToString(" • ").ifBlank { "PEAK_MOMENT" }
                )

                val currentBest = best
                if (currentBest == null || candidate.score > currentBest.score) {
                    best = candidate
                }

                sceneCursor = if (line.endSec > line.startSec) line.endSec else lineStart + lineDur
            }
            cursorSec = if (scene.endSec > scene.startSec) scene.endSec else sceneCursor
        }
        return best
    }

    /**
     * Pure-JVM helper to parse dynamic `EPISODE <N>` text from episodeId, title, or subtitle.
     */
    fun extractEpisodeNumberBadge(episode: ComedyEpisode, fallbackMainTitle: String = ""): String {
        val candidates = listOf(episode.title, episode.subtitle, fallbackMainTitle, episode.episodeId)
        for (raw in candidates) {
            val match = EPISODE_NUMBER_REGEX.find(raw) ?: continue
            val digits = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.toIntOrNull()
            if (digits != null && digits in 1..999) {
                return "EPISODE $digits"
            }
        }
        return "EPISODE 1"
    }

    /**
     * Pure-JVM helper extracting 2–4 punchy Hindi/Hinglish hook words for high-CTR thumbnails.
     */
    fun extractPunchyHindiHookWords(episode: ComedyEpisode, overrideText: String? = null): String {
        val rawCandidate = overrideText?.trim()?.takeIf { it.isNotBlank() }
            ?: episode.youtubeMetadata.thumbnailHookText.trim().takeIf { it.isNotBlank() }
            ?: episode.title.trim().takeIf {
                it.isNotBlank() &&
                    !it.equals("Desi Katha", ignoreCase = true) &&
                    !it.equals("Ready to Direct", ignoreCase = true)
            }
            ?: "फुलेरा में बवाल!"

        val stripped = rawCandidate
            .substringBefore('|')
            .replace(Regex("^(?:episode|ep)\\s*[#:_-]*\\d+\\s*[:\\-–—]*\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "फुलेरा में बवाल!" }

        val words = stripped.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= 4) {
            return words.joinToString(" ")
        }
        val selected = words.take(4).toMutableList()
        while (selected.size > 2 && selected.last().trim(',', '!', '?', '.', '।', ':').lowercase() in TRAILING_CONNECTOR_WORDS) {
            selected.removeAt(selected.lastIndex)
        }
        return selected.joinToString(" ")
    }

    /**
     * Generates a unique, scene-captured 1280x720 YouTube Comedy Thumbnail Bitmap by seeking the live
     * 3D/2D stage renderer to the episode's highest-drama cue (`FACE_ZOOM` / `DEADPAN_STARE` / `LOW_ANGLE_DRAMA`),
     * applying cinematic contrast + warm-vs-cool rim vignette, top-left `DESHI KATHA • EPISODE N` badge,
     * and face-safe 3D bold Hindi hook typography.
     */
    fun renderYouTubeThumbnailBitmap(
        episode: ComedyEpisode,
        customRigs: List<CharacterRig>,
        thumbnailTitleOverride: String? = null,
        context: Context? = null,
        customAssets: List<CustomStageAsset> = emptyList(),
        renderMode: StageRenderMode = StageRenderMode.HYBRID_3D,
        viralFxConfig: com.example.model.ViralFxConfig = com.example.model.ViralFxConfig(),
        introConfig: IntroConfig = IntroConfig(showChannelWatermark = false)
    ): Bitmap {
        val width = 1280
        val height = 720
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val peak = selectPeakDramaThumbnailCue(episode)
        val fallbackScene = ComedyScene(
            sceneId = "thumb_default_phulera",
            title = "Phulera Panchayat Bhavan",
            backgroundId = "panchayat_bhawan",
            lighting = com.example.model.LightingMode.DAY,
            charactersPresent = listOf(
                com.example.model.SceneCharacterPlacement(
                    characterId = episode.youtubeMetadata.leadCharacterId.ifBlank { "pradhan_ji" },
                    xNorm = 0.28f,
                    facingRight = true
                ),
                com.example.model.SceneCharacterPlacement(
                    characterId = episode.youtubeMetadata.coStarCharacterId.ifBlank { "sachiv_ji" },
                    xNorm = 0.72f,
                    facingRight = false
                )
            ),
            dialogueLines = emptyList()
        )
        val targetScene = peak?.let { episode.scenes.getOrNull(it.sceneIndex) }
            ?: episode.scenes.firstOrNull()
            ?: fallbackScene
        val peakLine = peak?.let { targetScene.dialogueLines.getOrNull(it.lineIndex) }
            ?: targetScene.dialogueLines.firstOrNull()
        val peakTimeSec = peak?.timestampSec ?: 1.5f
        val peakCameraCue = peak?.cameraCue ?: peakLine?.cameraCue ?: CameraCue.FACE_ZOOM

        // 1. Render the ACTUAL 3D/2D live stage frame at the peak drama timestamp into an offscreen buffer
        var capturedHitMap: StageFrameHitMap? = null
        val stageBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val stageCanvas = Canvas(stageBmp)
            val fx = CameraFxEngine()
            fx.trigger(
                cue = peakCameraCue,
                timeSec = peakTimeSec,
                explicitBwAllowed = false
            )
            renderFrame(
                canvas = stageCanvas,
                targetWidth = width.toFloat(),
                targetHeight = height.toFloat(),
                scene = targetScene,
                activeLine = peakLine,
                timeSec = peakTimeSec,
                isSpeaking = peakLine != null,
                mouthShape = if (peakLine != null) MouthShape.A else MouthShape.REST,
                customRigs = customRigs,
                cameraFx = fx,
                showSubtitle = false,
                introConfig = introConfig.copy(showChannelWatermark = false),
                customAssets = customAssets,
                renderMode = renderMode,
                viralFxConfig = viralFxConfig,
                episodeShoutouts = episode.viewerShoutouts,
                episodeEasterEggs = episode.easterEggs,
                isShortVerticalMode = false,
                onHitMapReady = { capturedHitMap = it }
            )

            // 2. Composite live frame with subtle YouTube CTR contrast & color vibrancy lift
            val cMatrix = android.graphics.ColorMatrix().apply { setSaturation(1.14f) }
            val contrast = 1.12f
            val translate = (-0.5f * contrast + 0.5f) * 255f
            val contrastMatrix = android.graphics.ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cMatrix.postConcat(contrastMatrix)
            val gradePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = android.graphics.ColorMatrixColorFilter(cMatrix)
            }
            canvas.drawBitmap(stageBmp, 0f, 0f, gradePaint)
        } finally {
            if (!stageBmp.isRecycled) {
                stageBmp.recycle()
            }
        }

        // 3. Subtle warm-vs-cool cinematic rim vignette (preserves clean, bright center & character faces)
        val coolLeftRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width * 0.34f, 0f,
                intArrayOf(Color.argb(72, 34, 118, 226), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width * 0.34f, height.toFloat(), coolLeftRim)

        val warmRightRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                width * 0.66f, 0f, width.toFloat(), 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(82, 255, 136, 26)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(width * 0.66f, 0f, width.toFloat(), height.toFloat(), warmRightRim)

        val cornerVignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width * 0.5f,
                height * 0.45f,
                width * 0.66f,
                intArrayOf(0x00000000, 0x00000000, Color.argb(122, 6, 8, 16)),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), cornerVignette)

        // 4. Localized bottom gradient scrim for bold title pop without darkening faces
        val scrimTopY = height * 0.52f
        val bottomScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, scrimTopY, 0f, height.toFloat(),
                intArrayOf(
                    Color.argb(0, 6, 8, 16),
                    Color.argb(150, 8, 8, 18),
                    Color.argb(232, 6, 6, 14)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, scrimTopY, width.toFloat(), height.toFloat(), bottomScrimPaint)

        // 5. Top-left sleek two-part badge: `DESHI KATHA` + dynamic `EPISODE <N>`
        val badgeTypeface = resolveThumbnailTitleTypeface(context)
        val badgeFakeBold = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) badgeTypeface.weight < 700 else true
        val epLabel = extractEpisodeNumberBadge(episode, thumbnailTitleOverride.orEmpty())
        val leftTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 27f
            typeface = badgeTypeface
            isFakeBoldText = badgeFakeBold
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.05f
        }
        val rightTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD43B")
            textSize = 27f
            typeface = badgeTypeface
            isFakeBoldText = badgeFakeBold
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.05f
        }
        val brandText = "DESHI KATHA"
        val brandW = leftTextPaint.measureText(brandText) + 40f
        val epW = rightTextPaint.measureText(epLabel) + 38f
        val badgeX = 36f
        val badgeY = 28f
        val badgeH = 54f
        val totalBadgeRect = RectF(badgeX, badgeY, badgeX + brandW + epW, badgeY + badgeH)

        val badgeShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(160, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(totalBadgeRect.left, totalBadgeRect.top + 4f, totalBadgeRect.right, totalBadgeRect.bottom + 4f),
            14f,
            14f,
            badgeShadowPaint
        )

        val badgeClip = Path().apply {
            addRoundRect(totalBadgeRect, 14f, 14f, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(badgeClip)
        val redFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DC2626") }
        val darkFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(236, 16, 18, 28) }
        canvas.drawRect(badgeX, badgeY, badgeX + brandW, badgeY + badgeH, redFill)
        canvas.drawRect(badgeX + brandW, badgeY, totalBadgeRect.right, badgeY + badgeH, darkFill)
        canvas.restore()

        val badgeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
            color = Color.parseColor("#FFD43B")
        }
        canvas.drawRoundRect(totalBadgeRect, 14f, 14f, badgeStroke)

        val bFm = leftTextPaint.fontMetrics
        val badgeBaselineY = totalBadgeRect.centerY() - (bFm.ascent + bFm.descent) * 0.5f
        canvas.drawText(brandText, badgeX + brandW * 0.5f, badgeBaselineY, leftTextPaint)
        canvas.drawText(epLabel, badgeX + brandW + epW * 0.5f, badgeBaselineY, rightTextPaint)

        // 6. Smart face-safe placement & bold 3D Hindi Hook Title (2-4 punchy words)
        val titleTypeface = badgeTypeface
        val needFakeBold = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            titleTypeface.weight < 700
        } else {
            false
        }

        val resolvedHookTitle = extractPunchyHindiHookWords(episode, thumbnailTitleOverride)
        val resolvedSubtext = episode.youtubeMetadata.thumbnailSubtext.trim()
        val hasSubtext = resolvedSubtext.isNotEmpty()

        // Measure face/head zones from the live hit-map scaled to 1280x720
        val headRects = capturedHitMap?.actors.orEmpty().map { actor ->
            val fx = actor.footXLogical * (width / 1920f)
            val headTop = actor.headTopYLogical * (height / 1080f)
            val footY = actor.footYLogical * (height / 1080f)
            val headH = ((footY - headTop) * 0.34f).coerceIn(90f, 195f)
            RectF(fx - 105f, headTop - 14f, fx + 105f, headTop + headH)
        }

        // Candidate placements: Center bottom, Left bottom, Right bottom
        data class HookPlacement(
            val align: Paint.Align,
            val anchorX: Float,
            val maxW: Float,
            val zoneRect: RectF
        )
        val bottomSafeY = if (hasSubtext) height - 64f else height - 30f
        val candidates = listOf(
            HookPlacement(Paint.Align.CENTER, width * 0.5f, width * 0.88f, RectF(width * 0.06f, 470f, width * 0.94f, bottomSafeY)),
            HookPlacement(Paint.Align.LEFT, 48f, width * 0.62f, RectF(48f, 470f, 48f + width * 0.62f, bottomSafeY)),
            HookPlacement(Paint.Align.RIGHT, width - 48f, width * 0.62f, RectF(width - 48f - width * 0.62f, 470f, width - 48f, bottomSafeY))
        )
        val chosenPlacement = candidates.minByOrNull { cand ->
            var overlapArea = 0f
            for (hr in headRects) {
                val ix = (minOf(cand.zoneRect.right, hr.right) - maxOf(cand.zoneRect.left, hr.left)).coerceAtLeast(0f)
                val iy = (minOf(cand.zoneRect.bottom, hr.bottom) - maxOf(cand.zoneRect.top, hr.top)).coerceAtLeast(0f)
                overlapArea += ix * iy
            }
            overlapArea
        } ?: candidates.first()

        val maxTextWidth = chosenPlacement.maxW
        val maxSafeHeight = (bottomSafeY - 430f).coerceAtLeast(180f)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            textAlign = chosenPlacement.align
            typeface = titleTypeface
            isFakeBoldText = needFakeBold
        }
        val extrudePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3B1000")
            style = Paint.Style.FILL_AND_STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            textAlign = chosenPlacement.align
            typeface = titleTypeface
            isFakeBoldText = needFakeBold
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            textAlign = chosenPlacement.align
            typeface = titleTypeface
            isFakeBoldText = needFakeBold
            setShadowLayer(18f, 0f, 4f, Color.argb(215, 255, 120, 0))
        }

        val sizeSteps = floatArrayOf(88f, 78f, 68f, 58f, 50f, 42f, 34f)
        var chosenSize = sizeSteps.last()
        var chosenLines = emptyList<String>()

        for (candidateSize in sizeSteps) {
            val strokeW = (candidateSize * 0.16f).coerceIn(7f, 14f)
            fillPaint.textSize = candidateSize
            strokePaint.textSize = candidateSize
            strokePaint.strokeWidth = strokeW

            val wrapped = wrapThumbnailWordsByWidth(resolvedHookTitle, strokePaint, maxTextWidth)
            val lineHeight = candidateSize * 1.15f
            val totalHeight = wrapped.size * lineHeight
            val fitsWidth = wrapped.all { strokePaint.measureText(it) + strokeW <= maxTextWidth }

            chosenSize = candidateSize
            chosenLines = wrapped

            if (wrapped.size <= 2 && fitsWidth && totalHeight <= maxSafeHeight) {
                break
            }
        }

        val finalStrokeW = (chosenSize * 0.16f).coerceIn(7f, 14f)
        fillPaint.textSize = chosenSize
        strokePaint.textSize = chosenSize
        strokePaint.strokeWidth = finalStrokeW
        extrudePaint.textSize = chosenSize
        extrudePaint.strokeWidth = finalStrokeW * 0.9f

        val lineHeight = chosenSize * 1.15f
        val blockHeight = chosenLines.size * lineHeight
        val blockTopY = (bottomSafeY - blockHeight).coerceAtLeast(430f)
        val fm = fillPaint.fontMetrics
        val firstBaselineOffset = ((lineHeight - (fm.descent - fm.ascent)) * 0.5f) - fm.ascent

        chosenLines.forEachIndexed { index, line ->
            val baselineY = blockTopY + (index * lineHeight) + firstBaselineOffset
            fillPaint.shader = LinearGradient(
                0f, baselineY + fm.ascent,
                0f, baselineY + fm.descent,
                intArrayOf(
                    Color.parseColor("#FFF47D"),
                    Color.parseColor("#FFD43B"),
                    Color.parseColor("#FF8C00")
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            // 3D stepped extrusion -> thick crisp black outline -> glowing yellow-orange gradient fill
            for (step in 5 downTo 2) {
                extrudePaint.alpha = (160 + (5 - step) * 20).coerceAtMost(240)
                canvas.drawText(line, chosenPlacement.anchorX + step * 1.2f, baselineY + step * 1.6f, extrudePaint)
            }
            canvas.drawText(line, chosenPlacement.anchorX, baselineY, strokePaint)
            canvas.drawText(line, chosenPlacement.anchorX, baselineY, fillPaint)
        }

        if (hasSubtext) {
            val subStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 6f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                textSize = 27f
                typeface = titleTypeface
                isFakeBoldText = needFakeBold
                textAlign = chosenPlacement.align
                setShadowLayer(8f, 0f, 3f, Color.argb(210, 0, 0, 0))
            }
            val subFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
                textSize = 27f
                typeface = titleTypeface
                isFakeBoldText = needFakeBold
                textAlign = chosenPlacement.align
            }
            var subSize = 27f
            while (subSize > 18f && subStrokePaint.measureText(resolvedSubtext) > maxTextWidth) {
                subSize -= 2f
                subStrokePaint.textSize = subSize
                subFillPaint.textSize = subSize
            }
            val subY = height - 24f
            canvas.drawText(resolvedSubtext, chosenPlacement.anchorX, subY, subStrokePaint)
            canvas.drawText(resolvedSubtext, chosenPlacement.anchorX, subY, subFillPaint)
        }

        return bitmap
    }

    /**
     * Draws a crisp, touch-friendly dashed ground selection ring and floating name pill
     * beneath each character when Interactive Scene Editor mode (`isSceneEditMode`) is active.
     */
    private fun drawEditorSelectionRing(
        canvas: Canvas,
        footX: Float,
        footY: Float,
        scale: Float,
        isSelected: Boolean,
        label: String,
        timeSec: Float
    ) {
        val clampedScale = scale.coerceIn(0.45f, 1.85f)
        val rx = 74f * clampedScale
        val ry = 22f * clampedScale
        val ringRect = RectF(footX - rx, footY - ry * 0.72f, footX + rx, footY + ry * 1.12f)
        val dashPhase = (timeSec * 28f) % 28f

        if (isSelected) {
            // Soft radial amber/gold halo glow under the selected actor
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.argb(68, 255, 198, 66)
            }
            canvas.drawOval(
                RectF(ringRect.left - 8f, ringRect.top - 4f, ringRect.right + 8f, ringRect.bottom + 4f),
                glowPaint
            )

            // Outer solid bright accent rim
            val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (4.2f * clampedScale).coerceIn(2.6f, 6.2f)
                color = Color.parseColor("#FFC642")
                pathEffect = DashPathEffect(floatArrayOf(18f, 10f), -dashPhase)
            }
            canvas.drawOval(ringRect, outerRingPaint)

            // Inner crisp cyan direction highlight
            val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (2.0f * clampedScale).coerceIn(1.4f, 3.2f)
                color = Color.argb(215, 56, 224, 210)
            }
            canvas.drawOval(
                RectF(ringRect.left + 9f, ringRect.top + 3.5f, ringRect.right - 9f, ringRect.bottom - 3.5f),
                innerRingPaint
            )

            // Floating compact name + drag pill just below the feet
            val cleanLabel = label.trim().ifBlank { "Actor" }.take(18)
            val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1A1200")
                textSize = (22f * clampedScale).coerceIn(17f, 28f)
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            val textW = pillTextPaint.measureText(cleanLabel)
            val pillW = textW + 26f
            val pillH = (pillTextPaint.textSize * 1.48f).coerceIn(26f, 40f)
            val pillTop = ringRect.bottom + 6f
            val pillRect = RectF(footX - pillW * 0.5f, pillTop, footX + pillW * 0.5f, pillTop + pillH)
            val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFC642")
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, pillBgPaint)
            val fm = pillTextPaint.fontMetrics
            val textY = pillRect.centerY() - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(cleanLabel, footX, textY, pillTextPaint)
        } else {
            // Subtle white dashed floor target so users immediately know every character is tappable/draggable
            val idleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (2.6f * clampedScale).coerceIn(1.8f, 3.8f)
                color = Color.argb(175, 255, 255, 255)
                pathEffect = DashPathEffect(floatArrayOf(14f, 10f), dashPhase * 0.5f)
            }
            canvas.drawOval(ringRect, idleRingPaint)
        }
    }
}
