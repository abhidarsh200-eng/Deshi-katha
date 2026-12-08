package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.CharacterCatalog
import com.example.model.CameraCue
import com.example.model.CharacterAction
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.ComedyScene
import com.example.model.CustomStageAsset
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.IntroConfig
import com.example.model.MouthShape
import com.example.model.TimelineSegment
import kotlin.math.abs
import kotlin.math.sin

object StageCompositor {

    private val subtitleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(185, 10, 10, 16)
    }
    private val subtitleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFDF8")
        textSize = 38f
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f, 0f, 2f, Color.argb(210, 0, 0, 0))
    }

    private val grayscaleLayerPaint = Paint().apply {
        val cm = android.graphics.ColorMatrix().apply { setSaturation(0f) }
        colorFilter = android.graphics.ColorMatrixColorFilter(cm)
    }

    private val transitionDipPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Color.rgb(6, 6, 10)
    }

    /**
     * Computes a smooth 0.45s (±225ms) cinematic Dip-to-Black overlay opacity (0f..0.88f)
     * centered on every cut between Disclaimer -> Title Card -> Scene 1 and between Story Scene IDs.
     */
    fun computeSceneTransitionDipAlpha(
        playheadMs: Long,
        introConfig: IntroConfig,
        segments: List<TimelineSegment>,
        syncOffsetMs: Long = 0L
    ): Float {
        if (playheadMs < 0L) return 0f
        val halfWindowMs = 225L
        var minDist = Long.MAX_VALUE

        val disclaimerMs = introConfig.disclaimerDurationMs
        val introOffsetMs = introConfig.totalIntroOffsetMs

        // Cut 1: Opening Disclaimer -> Episode Title Card
        if (introConfig.includeOpeningDisclaimer && introConfig.includeTitleCard && disclaimerMs > 0L) {
            minDist = minOf(minDist, abs(playheadMs - disclaimerMs))
        }

        // Cut 2: Intro (Disclaimer/Title Card) -> Story Scene 1
        if (introOffsetMs > 0L && segments.isNotEmpty()) {
            minDist = minOf(minDist, abs(playheadMs - introOffsetMs))
        }

        // Cuts 3..N: Story Scene transitions whenever sceneId changes
        for (i in 1 until segments.size) {
            val prevSceneId = segments[i - 1].scene.sceneId
            val currSceneId = segments[i].scene.sceneId
            if (currSceneId != prevSceneId) {
                val cutMs = introOffsetMs + (segments[i].startMs - syncOffsetMs).coerceAtLeast(0L)
                val dist = abs(playheadMs - cutMs)
                if (dist < minDist) minDist = dist
            }
        }

        if (minDist >= halfWindowMs) return 0f
        val u = (1f - (minDist.toFloat() / halfWindowMs.toFloat())).coerceIn(0f, 1f)
        val smoothstep = u * u * (3f - 2f * u)
        return (smoothstep * 0.88f).coerceIn(0f, 0.88f)
    }

    /**
     * Draws a smooth cinema Dip-to-Black overlay across the full stage canvas during scene cuts.
     */
    fun drawCinematicTransitionDipOverlay(
        canvas: Canvas,
        targetWidth: Float,
        targetHeight: Float,
        alpha01: Float
    ) {
        if (alpha01 <= 0.005f || targetWidth <= 0f || targetHeight <= 0f) return
        transitionDipPaint.alpha = (alpha01.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, targetWidth, targetHeight, transitionDipPaint)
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
        customAssets: List<CustomStageAsset> = emptyList()
    ) {
        if (targetWidth <= 0f || targetHeight <= 0f) return

        val logicalW = 1920f
        val logicalH = 1080f
        val scaleX = targetWidth / logicalW
        val scaleY = targetHeight / logicalH

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.scale(scaleX, scaleY)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        // 1. Original Working Camera System (AutoCameraDirector + CameraFxEngine)
        val shotPlan = AutoCameraDirector.evaluateShotPlan(
            scene = scene,
            activeLine = activeLine,
            timeSec = timeSec,
            customRigs = customRigs
        )
        cameraFx.applyCameraTransform(
            canvas = canvas,
            width = logicalW,
            height = logicalH,
            activeSpeakerX = shotPlan.targetXNorm * logicalW,
            activeSpeakerY = shotPlan.targetYNorm * logicalH,
            timeSec = timeSec,
            shotPlan = shotPlan
        )

        // 2. Clean Unobstructed Background + Lighting Layer
        BackgroundRenderer.drawBackground(canvas, scene.backgroundId, scene.lighting, timeSec)

        // 2b. Explicit Stage Objects ONLY (flying_drone, atm_machine, cow_in_cabin, custom PNG/SVG, etc.)
        val stageStoryElements = StoryPropEngine.resolveActiveStageElements(scene, activeLine, timeSec)
        val customStageElements = StoryPropEngine.resolveCustomStageElements(scene, activeLine, customAssets, timeSec)
        if (stageStoryElements.isNotEmpty()) {
            StoryPropEngine.drawBackgroundStoryProps(canvas, stageStoryElements, timeSec)
        }
        if (customStageElements.isNotEmpty()) {
            StoryPropEngine.drawCustomStageAssets(canvas, customStageElements, timeSec)
        }

        // 2c. Subtle Living Frame Micro-Motion (rotating ceiling fan indoors, swaying leaves outdoors, dust motes)
        AutoCameraDirector.drawLivingFrameAtmosphere(canvas, scene.backgroundId, scene.lighting, timeSec)

        // 3. Original Working Modular 2D Rigged Characters (Untouched coordinates & rigs)
        val footY = 892f
        val isBwFreezeNow = shotPlan.isExplicitBwWindowActive
        val frozenAnimTime = if (isBwFreezeNow) {
            shotPlan.bwFreezeTimestampSec ?: activeLine?.startSec ?: timeSec
        } else {
            timeSec
        }

        val resolvedCast = AutoCameraDirector.resolveSpeakerAndListener(scene, activeLine, customRigs)
        val speakerCharId = resolvedCast.speakerPlacement?.characterId
        val listenerCharId = resolvedCast.listenerPlacement?.characterId
        val speakerStageX = (resolvedCast.speakerPlacement?.xNorm ?: 0.27f) * logicalW
        val listenerStageX = (resolvedCast.listenerPlacement?.xNorm ?: 0.73f) * logicalW

        val explicitLineHandProp = activeLine?.propId
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) && !ScriptEntityDetector.isStageAssetId(it) }

        scene.charactersPresent.forEach { placement ->
            val rig = CharacterCatalog.findById(placement.characterId, customRigs)
            val isSpeaker = activeLine != null &&
                speakerCharId != null &&
                placement.characterId.equals(speakerCharId, ignoreCase = true)
            val isReactionTarget = shotPlan.isMidLineReactionCut &&
                shotPlan.reactionTargetId.equals(placement.characterId, ignoreCase = true)

            val charEmotion = when {
                isSpeaker -> activeLine!!.emotion
                isReactionTarget -> Emotion.DEADPAN
                else -> Emotion.DEADPAN
            }
            val charAction = if (isSpeaker) activeLine!!.action else CharacterAction.IDLE
            val charMouth = if (isSpeaker && isSpeaking && !isBwFreezeNow) mouthShape else MouthShape.REST
            val charProp = if (isSpeaker && explicitLineHandProp != null) explicitLineHandProp else null
            val gazeTargetX = when {
                isSpeaker && listenerCharId != null -> listenerStageX
                !isSpeaker && speakerCharId != null -> speakerStageX
                else -> null
            }
            val walkOffset = if (isSpeaker && (charAction == CharacterAction.WALK || charAction == CharacterAction.RUN)) {
                sin(frozenAnimTime * 2.2f) * (if (charAction == CharacterAction.RUN) 90f else 48f)
            } else 0f

            CharacterRigRenderer.drawRiggedCharacter(
                canvas = canvas,
                rig = rig,
                footX = (placement.xNorm * logicalW + walkOffset).coerceIn(180f, 1740f),
                footY = footY,
                scale = 1.24f,
                facingRight = placement.facingRight,
                action = charAction,
                emotion = charEmotion,
                mouthShape = charMouth,
                propId = charProp,
                timeSec = frozenAnimTime,
                isSpeaking = isSpeaker && isSpeaking && !isBwFreezeNow,
                isReacting = isReactionTarget && !isSpeaker && !isBwFreezeNow,
                lookAtTargetX = gazeTargetX
            )
        }

        // 3b. Explicit Upper/Foreground Stage Objects (Flying Drone, Falling Petals, Wedding Lights, Monkey, etc.)
        if (stageStoryElements.isNotEmpty()) {
            StoryPropEngine.drawForegroundStoryProps(canvas, stageStoryElements, timeSec)
        }

        // 3c. Optional Comic Cutaway Thought-Bubble
        val activeBubble = activeLine?.cutawayBubble
        if (activeBubble != null && !isBwFreezeNow) {
            val bubbleStartSec = activeLine.startSec
            val bubbleEndSec = if (activeLine.endSec > activeLine.startSec) {
                activeLine.endSec
            } else {
                activeLine.startSec + (activeLine.durationMs / 1000f)
            }
            StoryPropEngine.drawCutawayThoughtBubble(
                canvas = canvas,
                cutaway = activeBubble,
                speakerStageX = speakerStageX,
                lineStartSec = bubbleStartSec,
                lineEndSec = bubbleEndSec,
                timeSec = timeSec,
                customAssets = customAssets
            )
        }

        // 4. Scene Weather / Atmospheric Particle FX (unless CameraFX overlay is already drawing rain/fireflies)
        val effectiveCameraCue = activeLine?.cameraCue ?: CameraCue.WIDE_TWO_SHOT
        if (effectiveCameraCue != CameraCue.RAIN_STORM_OVERLAY && effectiveCameraCue != CameraCue.NIGHT_FIREFLIES_FX) {
            BackgroundRenderer.drawWeatherOverlay(canvas, scene.weatherEffect, scene.lighting, timeSec)
        }

        // 5. Restore camera transform & render CameraFX post-character overlay FX cleanly BEFORE subtitles & watermark
        cameraFx.renderOverlayFX(
            canvas = canvas,
            width = logicalW,
            height = logicalH,
            timeSec = timeSec,
            shotPlan = shotPlan
        )

        // 6. Clean Broadcast-Ready Toggleable Bottom Subtitles (NO speaker badge pill, generously padded clear of characters & corner watermark)
        val subtitleText = activeLine?.text.orEmpty().trim()
        if (showSubtitle && subtitleText.isNotBlank()) {
            val lines = wrapTextByPixelWidth(subtitleText, subtitleTextPaint, maxWidthPx = 1360f).take(2)
            if (lines.isNotEmpty()) {
                val maxLineWidth = lines.maxOf { subtitleTextPaint.measureText(it) }
                val padX = 42f
                val boxHalfW = (maxLineWidth * 0.5f + padX).coerceIn(280f, 740f)
                val centerX = 960f
                val boxBottom = 1044f
                val boxTop = if (lines.size == 1) 964f else 920f

                subtitleBgPaint.color = Color.argb(182, 10, 10, 16)
                canvas.drawRoundRect(
                    RectF(centerX - boxHalfW, boxTop, centerX + boxHalfW, boxBottom),
                    16f,
                    16f,
                    subtitleBgPaint
                )

                if (lines.size == 1) {
                    canvas.drawText(lines[0], centerX, boxTop + 53f, subtitleTextPaint)
                } else {
                    canvas.drawText(lines[0], centerX, boxTop + 50f, subtitleTextPaint)
                    canvas.drawText(lines[1], centerX, boxTop + 98f, subtitleTextPaint)
                }
            }
        }

        // 7. Tiny Subtle Corner Channel Watermark
        drawChannelWatermark(canvas, introConfig)

        canvas.restore()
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
        val logicalW = 1920f
        val logicalH = 1080f

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.scale(targetWidth / logicalW, targetHeight / logicalH)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        // Pure crisp #000000 black screen
        val bgPaint = Paint().apply { color = Color.BLACK }
        canvas.drawRect(0f, 0f, logicalW, logicalH, bgPaint)

        // Smooth broadcast fade-in (0.0..0.4s) & fade-out (4.6..5.0s)
        val totalSec = (introConfig.disclaimerDurationMs / 1000f).coerceAtLeast(1f)
        val fadeIn = (elapsedSec / 0.45f).coerceIn(0f, 1f)
        val fadeOut = ((totalSec - elapsedSec) / 0.45f).coerceIn(0f, 1f)
        val textAlpha = (minOf(fadeIn, fadeOut) * 255f).toInt().coerceIn(0, 255)

        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(textAlpha, 255, 255, 255)
            textSize = 68f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((textAlpha * 0.55f).toInt(), 255, 255, 255)
            strokeWidth = 2.5f
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((textAlpha * 0.94f).toInt(), 245, 245, 248)
            textSize = 38f
            textAlign = Paint.Align.CENTER
        }

        val bodyText = introConfig.disclaimerText.trim().ifBlank {
            com.example.model.DEFAULT_DISCLAIMER_TEXT
        }
        val wrappedLines = wrapTextByPixelWidth(bodyText, bodyPaint, maxWidthPx = 1480f)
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
        drawChannelWatermark(canvas, introConfig)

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
        val logicalW = 1920f
        val logicalH = 1080f

        canvas.save()
        canvas.clipRect(0f, 0f, targetWidth, targetHeight)
        canvas.scale(targetWidth / logicalW, targetHeight / logicalH)
        canvas.clipRect(0f, 0f, logicalW, logicalH)

        val theme = introConfig.titleCardAccentTheme
        val bgStart = Color.parseColor(theme.bgStartHex)
        val bgEnd = Color.parseColor(theme.bgEndHex)
        val accentRgb = Color.parseColor(theme.accentHex)
        val secondaryRgb = Color.parseColor(theme.secondaryHex)

        // Deep studio cinematic gradient backdrop matching selected Accent Theme
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, logicalW, logicalH,
                bgStart,
                bgEnd,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, logicalW, logicalH, bgPaint)

        // Subtle broadcast letterbox accent frame inside safe margins
        val totalSec = (introConfig.titleCardDurationMs / 1000f).coerceAtLeast(1f)
        val fadeIn = (elapsedSec / 0.4f).coerceIn(0f, 1f)
        val fadeOut = ((totalSec - elapsedSec) / 0.4f).coerceIn(0f, 1f)
        val alpha = (minOf(fadeIn, fadeOut) * 255f).toInt().coerceIn(0, 255)

        val frameBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alpha * 0.24f).toInt(), Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(84f, 64f, logicalW - 84f, logicalH - 64f), 28f, 28f, frameBorderPaint)

        // Safe horizontal content area (220px left & right padding so text NEVER clips)
        val safeMaxWidth = 1480f

        val presentsText = introConfig.resolvedPresentsLine()
        val mainTitleText = introConfig.resolvedMainTitle(episode.title)
        val subtitleText = introConfig.resolvedSubtitle(episode.subtitle)

        val presentsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
            textSize = 34f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.16f
        }
        // Shrink presents line slightly if very long so it stays cleanly on 1–2 lines
        if (presentsPaint.measureText(presentsText) > safeMaxWidth) {
            presentsPaint.textSize = 28f
        }
        val presentsLines = wrapTextByPixelWidth(presentsText, presentsPaint, safeMaxWidth).take(2)

        // Auto-fit Main Episode Title font size so long titles wrap crisply with zero clipping
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, 255, 253, 245)
            textSize = 84f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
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

        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alpha * 0.92f).toInt(), Color.red(secondaryRgb), Color.green(secondaryRgb), Color.blue(secondaryRgb))
            textSize = 38f
            isFakeBoldText = false
            textAlign = Paint.Align.CENTER
        }
        var subtitleLines = wrapTextByPixelWidth(subtitleText, subtitlePaint, safeMaxWidth)
        if (subtitleLines.size > 2) {
            subtitlePaint.textSize = 32f
            subtitleLines = wrapTextByPixelWidth(subtitleText, subtitlePaint, safeMaxWidth).take(2)
        }

        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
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

            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((alpha * 0.24f).toInt(), Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, cy, radius + 10f, glowPaint)

            val clipPath = Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)
            val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.alpha = alpha
            }
            val dst = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawBitmap(titleCardLogo, null, dst, logoPaint)
            canvas.restore()

            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((alpha * 0.72f).toInt(), Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            canvas.drawCircle(cx, cy, radius, ringPaint)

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
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
        }
        canvas.drawCircle(logicalW * 0.5f, ruleY, 7f, dotPaint)

        // 4. Clean Editable Bottom Subtitle / Tagline
        cursorY = ruleY + 52f
        subtitleLines.forEach { line ->
            canvas.drawText(line, logicalW * 0.5f, cursorY, subtitlePaint)
            cursorY += subtitleLineH
        }

        canvas.restore()
    }

    /**
     * Draws a crisp bottom-right Channel Watermark on 1920x1080 logical Canvas (scaled sharply for 4K).
     * Renders the official circular Deshi Katha logo (64x64 at 1080p, opacity 0.85) or a user-uploaded
     * replacement logo PNG, falling back to a clean text monogram badge if unavailable.
     */
    private fun drawChannelWatermark(canvas: Canvas, introConfig: IntroConfig) {
        if (!introConfig.showChannelWatermark) return

        val customLogo = introConfig.channelLogoBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val officialLogo = introConfig.defaultBrandLogoBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        val activeLogo = customLogo ?: officialLogo

        if (activeLogo != null) {
            val watermarkAlpha = (0.85f * 255f).toInt() // Exact 0.85 opacity
            val right = 1884f
            val bottom = 1046f
            val isSquareOrDefault = customLogo == null ||
                (activeLogo.width.toFloat() / activeLogo.height.toFloat() in 0.85f..1.18f)

            if (isSquareOrDefault) {
                // Exact 64x64 circular badge at 1080p (scales cleanly to 128x128 at 4K UHD)
                val badgeSize = 64f
                val radius = badgeSize * 0.5f
                val cx = right - radius
                val cy = bottom - radius

                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(95, 4, 6, 14)
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(cx, cy + 2f, radius + 2.5f, shadowPaint)

                val clipPath = Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }
                canvas.save()
                canvas.clipPath(clipPath)
                val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = watermarkAlpha
                }
                val dstRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
                canvas.drawBitmap(activeLogo, null, dstRect, bmpPaint)
                canvas.restore()

                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(170, 255, 198, 66)
                    style = Paint.Style.STROKE
                    strokeWidth = 1.6f
                }
                canvas.drawCircle(cx, cy, radius, rimPaint)
            } else {
                val maxLogoW = 164f
                val maxLogoH = 64f
                val scale = minOf(maxLogoW / activeLogo.width.toFloat(), maxLogoH / activeLogo.height.toFloat())
                val drawW = (activeLogo.width * scale).coerceAtLeast(24f)
                val drawH = (activeLogo.height * scale).coerceAtLeast(24f)
                val dstRect = RectF(right - drawW, bottom - drawH, right, bottom)
                val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = watermarkAlpha
                }
                canvas.drawBitmap(activeLogo, null, dstRect, bmpPaint)
            }
            return
        }

        val label = introConfig.channelWatermarkText.trim().ifBlank { "Deshi Katha" }
        val accentRgb = Color.parseColor(introConfig.titleCardAccentTheme.accentHex)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 253, 245)
            textSize = 20f
            isFakeBoldText = true
            textAlign = Paint.Align.LEFT
        }
        val textW = textPaint.measureText(label)
        val badgeH = 34f
        val iconSize = 18f
        val padH = 11f
        val gap = 7f
        val badgeW = padH + iconSize + gap + textW + padH
        val right = 1894f
        val bottom = 1058f
        val left = (right - badgeW).coerceAtLeast(1500f)
        val top = bottom - badgeH

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 10, 10, 16)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        val rect = RectF(left, top, right, bottom)
        canvas.drawRoundRect(rect, 9f, 9f, bgPaint)
        canvas.drawRoundRect(rect, 9f, 9f, borderPaint)

        val emblemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, Color.red(accentRgb), Color.green(accentRgb), Color.blue(accentRgb))
        }
        val cx = left + padH + iconSize * 0.5f
        val cy = top + badgeH * 0.5f
        canvas.drawCircle(cx, cy, iconSize * 0.5f, emblemPaint)

        val monogramPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1200")
            textSize = 12.5f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label.first().uppercase(), cx, cy + 4.5f, monogramPaint)
        canvas.drawText(label, left + padH + iconSize + gap, cy + 7f, textPaint)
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

    /**
     * Generates a high-CTR 1280x720 YouTube Comedy Thumbnail Bitmap using the episode's lead characters.
     */
    fun renderYouTubeThumbnailBitmap(
        episode: ComedyEpisode,
        customRigs: List<CharacterRig>
    ): Bitmap {
        val width = 1280
        val height = 720
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val firstScene = episode.scenes.firstOrNull()
        val bgId = firstScene?.backgroundId ?: "panchayat_bhawan"
        val lighting = firstScene?.lighting ?: com.example.model.LightingMode.DAY

        // Background scaled
        canvas.save()
        canvas.scale(width / 1920f, height / 1080f)
        BackgroundRenderer.drawBackground(canvas, bgId, lighting, 1.5f)
        canvas.restore()

        // Vibrant comic gradient scrim for text pop
        val overlay = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                Color.argb(185, 22, 14, 42),
                Color.argb(115, 217, 90, 20),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlay)

        // Comic sunburst stripes behind characters
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 255, 198, 40)
            style = Paint.Style.FILL
        }
        for (i in 0 until 12) {
            val angle = i * 30f
            canvas.save()
            canvas.rotate(angle, width * 0.5f, height * 0.52f)
            canvas.drawRect(width * 0.5f - 28f, -300f, width * 0.5f + 28f, height * 0.52f, rayPaint)
            canvas.restore()
        }

        // Draw Lead & Co-Star Characters large and expressive!
        val leadRig = CharacterCatalog.findById(episode.youtubeMetadata.leadCharacterId, customRigs)
        val coStarRig = CharacterCatalog.findById(episode.youtubeMetadata.coStarCharacterId, customRigs)

        CharacterRigRenderer.drawRiggedCharacter(
            canvas = canvas,
            rig = leadRig,
            footX = 250f,
            footY = 820f,
            scale = 1.65f,
            facingRight = true,
            action = CharacterAction.POINT,
            emotion = Emotion.ANGRY,
            mouthShape = MouthShape.A,
            propId = null,
            timeSec = 1.2f,
            isSpeaking = true,
            lookAtTargetX = 1030f
        )

        CharacterRigRenderer.drawRiggedCharacter(
            canvas = canvas,
            rig = coStarRig,
            footX = 1030f,
            footY = 820f,
            scale = 1.65f,
            facingRight = false,
            action = CharacterAction.WAVE,
            emotion = Emotion.SHOCKED,
            mouthShape = MouthShape.O,
            propId = null,
            timeSec = 2.0f,
            isSpeaking = false,
            lookAtTargetX = 250f
        )

        // Top-left Episode Pill
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") }
        canvas.drawRoundRect(RectF(42f, 36f, 355f, 102f), 16f, 16f, pillPaint)
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("DESHI KATHA", 198f, 81f, badgeText)

        // Bold Center-Bottom Hook Banner
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFB020") }
        canvas.drawRoundRect(RectF(72f, 515f, 1208f, 676f), 26f, 26f, bannerPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#181224")
            style = Paint.Style.STROKE
            strokeWidth = 10f
        }
        canvas.drawRoundRect(RectF(72f, 515f, 1208f, 676f), 26f, 26f, borderPaint)

        val hookPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#181224")
            textSize = 54f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val hookText = episode.youtubeMetadata.thumbnailHookText.take(36)
        canvas.drawText(hookText, width * 0.5f, 590f, hookPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7C2D12")
            textSize = 32f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(episode.youtubeMetadata.thumbnailSubtext.take(46), width * 0.5f, 646f, subPaint)

        return bitmap
    }
}
