package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.model.CameraCue
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.CustomStageAsset
import com.example.model.DialogueLine
import com.example.model.Emotion
import com.example.model.IntroConfig
import com.example.model.LightingMode
import com.example.model.MouthShape
import com.example.model.StageRenderMode
import com.example.model.TimelineSegment
import com.example.model.ViralFxConfig
import com.example.model.YouTubeMetadata
import com.example.model.cleanEpisodeTitleForDisplay
import kotlin.math.abs
import kotlin.math.sin

/**
 * Deshi Katha Signature Viral FX & 30s Shorts Auto-Clipper Engine.
 *
 * 100% deterministic from timeline clock `t` and 100% thread-safe (local Paint/Path/RectF per call),
 * so Live Preview and exported 1080p/9:16 MP4 videos match frame-for-frame.
 * All visual overlays strictly respect [ViralFxConfig] (default OFF).
 */
object ViralSignatureFxEngine {

    const val BREAKING_NEWS_DURATION_SEC = 4.0f

    data class BreakingNewsState(
        val headline: String,
        val elapsedSec: Float,
        val durationSec: Float = BREAKING_NEWS_DURATION_SEC
    ) {
        val progress01: Float get() = (elapsedSec / durationSec).coerceIn(0f, 1f)
    }

    data class ViralShortClipWindow(
        val startMs: Long,
        val endMs: Long,
        val peakLine: DialogueLine?,
        val hookHeadline: String
    ) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(1000L)
    }

    /**
     * Evaluates whether the 4-second Phulera Breaking News Parody Ticker should render on this frame.
     * Strictly returns null when [viralFxConfig.isBreakingNewsActive] is false!
     */
    fun resolveBreakingNewsTrigger(
        activeLine: DialogueLine?,
        timeSec: Float,
        viralFxConfig: ViralFxConfig
    ): BreakingNewsState? {
        if (!viralFxConfig.isBreakingNewsActive || activeLine == null) return null
        val elapsed = timeSec - activeLine.startSec
        if (elapsed < 0f || elapsed > BREAKING_NEWS_DURATION_SEC) return null

        val explicitHeadline = activeLine.breakingNews?.trim()?.takeIf { it.isNotBlank() }
        val sfxIsDramaticThud = activeLine.sfxId.orEmpty().trim().equals("dramatic_thud", ignoreCase = true)
        val bubbleLabel = activeLine.cutawayBubble?.label?.trim().orEmpty()
        val combinedSignalText = "$bubbleLabel ${activeLine.text}"
        val hasViralKeyword = combinedSignalText.contains("कांड") ||
            combinedSignalText.contains("जुर्माना") ||
            combinedSignalText.contains("cctv", ignoreCase = true) ||
            combinedSignalText.contains("kand", ignoreCase = true) ||
            combinedSignalText.contains("jurmana", ignoreCase = true)

        if (explicitHeadline == null && !sfxIsDramaticThud && !hasViralKeyword) {
            return null
        }

        val resolvedHeadline = when {
            explicitHeadline != null -> explicitHeadline
            bubbleLabel.isNotBlank() -> "फुलेरा बड़ा खुलासा: $bubbleLabel"
            else -> buildAutoBreakingHeadline(activeLine.text)
        }
        return BreakingNewsState(
            headline = resolvedHeadline,
            elapsedSec = elapsed
        )
    }

    private fun buildAutoBreakingHeadline(cueText: String): String {
        val cleaned = cueText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isBlank()) return "फुलेरा पंचायत में मची भारी हलचल, गांव वाले हैरान!"
        val short = if (cleaned.length <= 68) cleaned else cleaned.take(65).substringBeforeLast(' ', cleaned.take(65)) + "..."
        return "बड़ी खबर: $short"
    }

    /**
     * Renders a crisp 4-second TV news-style overlay at the very bottom strip of the canvas:
     *  - Pulsing red `LIVE • फुलेरा ताज़ा खबर` badge on the left
     *  - Smoothly scrolling yellow/white headline ticker on the right
     * Subtitles shift above this bar so nothing ever overlaps!
     */
    fun drawBreakingNewsParodyTicker(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: BreakingNewsState,
        timeSec: Float,
        typeface: Typeface? = null
    ) {
        val elapsed = state.elapsedSec
        val dur = state.durationSec
        val slideIn = (elapsed / 0.24f).coerceIn(0f, 1f)
        val slideOut = ((dur - elapsed) / 0.24f).coerceIn(0f, 1f)
        val easeIn = 1f - (1f - slideIn) * (1f - slideIn)
        val easeOut = slideOut * slideOut
        val visibility = minOf(easeIn, easeOut).coerceIn(0f, 1f)
        if (visibility <= 0.01f) return

        val isPortrait = height > width
        val barH = if (isPortrait) 64f else 56f
        val marginX = if (isPortrait) 18f else 28f
        val bottomMargin = if (isPortrait) 22f else 10f
        val slideOffsetY = (1f - visibility) * (barH + bottomMargin + 16f)
        val top = height - bottomMargin - barH + slideOffsetY
        val bottom = top + barH
        val left = marginX
        val right = width - marginX
        val alphaInt = (visibility * 255f).toInt().coerceIn(0, 255)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        // Main broadcast ticker bar backdrop (deep TV news navy)
        fillPaint.shader = LinearGradient(
            left, top, right, top,
            intArrayOf(
                Color.argb((alphaInt * 0.96f).toInt(), 14, 18, 36),
                Color.argb((alphaInt * 0.94f).toInt(), 20, 26, 52),
                Color.argb((alphaInt * 0.96f).toInt(), 12, 16, 30)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        val barRect = RectF(left, top, right, bottom)
        canvas.drawRoundRect(barRect, 10f, 10f, fillPaint)
        fillPaint.shader = null

        // Crisp golden broadcast top trim line
        strokePaint.color = Color.argb((alphaInt * 0.9f).toInt(), 255, 204, 51)
        strokePaint.strokeWidth = 2.6f
        canvas.drawRoundRect(barRect, 10f, 10f, strokePaint)

        // Left Badge: Pulsing red `LIVE • फुलेरा ताज़ा खबर`
        val badgeText = if (isPortrait) "LIVE • फुलेरा खबर" else "LIVE • फुलेरा ताज़ा खबर"
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, 255, 255, 255)
            textSize = if (isPortrait) 23f else 24f
            isFakeBoldText = true
            textAlign = Paint.Align.LEFT
            if (typeface != null) this.typeface = typeface
        }
        val measuredBadgeTextW = badgeTextPaint.measureText(badgeText)
        val badgeW = (measuredBadgeTextW + 52f).coerceAtMost((right - left) * 0.44f)
        val pulse01 = 0.5f + 0.5f * sin(timeSec * 7.8f)
        val redBoost = (198 + (pulse01 * 48f).toInt()).coerceIn(180, 250)

        fillPaint.shader = LinearGradient(
            left, top, left + badgeW, bottom,
            intArrayOf(
                Color.argb(alphaInt, redBoost, 18, 28),
                Color.argb(alphaInt, 162, 12, 22)
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        val badgePath = Path().apply {
            moveTo(left + 10f, top)
            lineTo(left + badgeW + 14f, top)
            lineTo(left + badgeW, bottom)
            lineTo(left + 10f, bottom)
            quadTo(left, bottom, left, bottom - 10f)
            lineTo(left, top + 10f)
            quadTo(left, top, left + 10f, top)
            close()
        }
        canvas.drawPath(badgePath, fillPaint)
        fillPaint.shader = null

        // Pulsing white/yellow LIVE indicator dot
        val dotR = 6.2f + pulse01 * 2.2f
        fillPaint.color = Color.argb((alphaInt * (0.45f + 0.55f * pulse01)).toInt(), 255, 240, 120)
        canvas.drawCircle(left + 20f, (top + bottom) * 0.5f, dotR + 3.5f, fillPaint)
        fillPaint.color = Color.argb(alphaInt, 255, 255, 255)
        canvas.drawCircle(left + 20f, (top + bottom) * 0.5f, 5.2f, fillPaint)

        val badgeFm = badgeTextPaint.fontMetrics
        val badgeTextY = (top + bottom) * 0.5f - (badgeFm.ascent + badgeFm.descent) * 0.5f
        canvas.drawText(badgeText, left + 34f, badgeTextY, badgeTextPaint)

        // Right scrolling yellow/white headline ticker (strictly clipped inside ticker area)
        val tickerLeft = left + badgeW + 18f
        val tickerRight = right - 14f
        if (tickerRight <= tickerLeft + 40f) return

        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, 255, 234, 88)
            textSize = if (isPortrait) 25f else 27f
            isFakeBoldText = true
            textAlign = Paint.Align.LEFT
            if (typeface != null) this.typeface = typeface
        }
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, 255, 255, 255)
            textSize = if (isPortrait) 24f else 26f
            isFakeBoldText = true
            textAlign = Paint.Align.LEFT
            if (typeface != null) this.typeface = typeface
        }

        val unitA = "⚡ ${state.headline}   "
        val unitB = "•   फुलेरा न्यूज़ LIVE   •   "
        val wA = headlinePaint.measureText(unitA)
        val wB = tagPaint.measureText(unitB)
        val unitTotalW = (wA + wB).coerceAtLeast(220f)

        val scrollSpeedPxPerSec = if (isPortrait) 195f else 265f
        val scrollOffset = ((elapsed * scrollSpeedPxPerSec) % unitTotalW)

        val tickerFm = headlinePaint.fontMetrics
        val tickerTextY = (top + bottom) * 0.5f - (tickerFm.ascent + tickerFm.descent) * 0.5f

        canvas.save()
        canvas.clipRect(tickerLeft, top + 2f, tickerRight, bottom - 2f)
        var drawX = tickerLeft + 24f - scrollOffset
        while (drawX < tickerRight + unitTotalW) {
            canvas.drawText(unitA, drawX, tickerTextY, headlinePaint)
            canvas.drawText(unitB, drawX + wA, tickerTextY, tagPaint)
            drawX += unitTotalW
        }
        canvas.restore()
    }

    /**
     * Renders the Panchayat Bhawan wall Notice Board with viewer shoutout names (`आज के खास दर्शक`)
     * for 2D Classic mode when the Notice Board Shoutouts toggle is ON.
     */
    fun drawPanchayatNoticeBoard2D(
        canvas: Canvas,
        names: List<String>,
        lighting: LightingMode
    ) {
        if (names.isEmpty()) return
        val boardRect = RectF(1468f, 412f, 1696f, 616f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        // Soft drop shadow
        fillPaint.color = Color.argb(72, 0, 0, 0)
        canvas.drawRoundRect(
            RectF(boardRect.left + 6f, boardRect.top + 8f, boardRect.right + 6f, boardRect.bottom + 8f),
            8f, 8f, fillPaint
        )

        // Wooden teak frame + deep chalkboard green interior
        fillPaint.color = Color.parseColor("#6E3F1D")
        canvas.drawRoundRect(boardRect, 8f, 8f, fillPaint)
        val inner = RectF(boardRect.left + 9f, boardRect.top + 9f, boardRect.right - 9f, boardRect.bottom - 9f)
        fillPaint.color = if (lighting == LightingMode.NIGHT) Color.parseColor("#14261E") else Color.parseColor("#1D3C2E")
        canvas.drawRoundRect(inner, 4f, 4f, fillPaint)

        // Saffron-gold header bar: आज के खास दर्शक
        val headerRect = RectF(inner.left + 6f, inner.top + 6f, inner.right - 6f, inner.top + 38f)
        fillPaint.color = Color.parseColor("#D97706")
        canvas.drawRoundRect(headerRect, 4f, 4f, fillPaint)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFDF5")
            textSize = 18.5f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("आज के खास दर्शक", headerRect.centerX(), headerRect.top + 24f, headerPaint)

        // Chalk-white viewer names neatly fitted
        val visibleNames = names.take(5)
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FEF9C3")
            textSize = if (visibleNames.size <= 3) 20f else 17f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val startY = headerRect.bottom + 26f
        val lineStep = ((inner.bottom - 10f - headerRect.bottom) / visibleNames.size.coerceAtLeast(1)).coerceIn(22f, 34f)
        visibleNames.forEachIndexed { idx, rawName ->
            val clean = rawName.take(18)
            canvas.drawText("★ $clean", inner.centerX(), startY + idx * lineStep, namePaint)
        }

        // Brass corner tacks
        strokePaint.color = Color.parseColor("#F59E0B")
        strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(inner, 4f, 4f, strokePaint)
    }

    /**
     * Renders subtle Phulera Universe Easter Eggs (`taped_vip_chair`, `drone_poster`) in 2D Classic mode.
     * Strictly invoked ONLY when `viralFxConfig.isEasterEggsActive` is true!
     */
    fun drawEasterEggs2D(
        canvas: Canvas,
        backgroundId: String,
        easterEggs: List<String>,
        lighting: LightingMode
    ) {
        if (easterEggs.isEmpty()) return
        val bg = backgroundId.trim().lowercase()
        val hasTapedChair = easterEggs.any { it.contains("taped_vip_chair") || it.contains("vip_chair") || it.contains("chair") }
        val hasDronePoster = easterEggs.any { it.contains("drone_poster") || it.contains("drone") }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // 1. Subtle Taped VIP Chair tucked beside Panchayat Bhawan right veranda pillar
        if (hasTapedChair && (bg == "panchayat_bhawan" || bg == "old_courtyard" || bg == "village_chaupal")) {
            val cx = 1178f
            val footY = 746f
            canvas.save()
            // Ground shadow
            fillPaint.color = Color.argb(65, 16, 12, 8)
            canvas.drawOval(RectF(cx - 48f, footY - 8f, cx + 48f, footY + 14f), fillPaint)
            // Backrest & cushion (classic maroon/saffron Panchayat VIP chair)
            fillPaint.color = Color.parseColor("#7C2D12")
            canvas.drawRoundRect(RectF(cx - 34f, footY - 122f, cx + 34f, footY - 56f), 8f, 8f, fillPaint)
            fillPaint.color = Color.parseColor("#B91C1C")
            canvas.drawRoundRect(RectF(cx - 28f, footY - 116f, cx + 28f, footY - 62f), 6f, 6f, fillPaint)
            // Seat base
            fillPaint.color = Color.parseColor("#991B1B")
            canvas.drawRoundRect(RectF(cx - 38f, footY - 62f, cx + 38f, footY - 46f), 5f, 5f, fillPaint)
            // Four wooden legs (front-right slightly crooked from past comedy collapse!)
            strokePaint.color = Color.parseColor("#5C2D12")
            strokePaint.strokeWidth = 7f
            canvas.drawLine(cx - 30f, footY - 48f, cx - 32f, footY, strokePaint)
            canvas.drawLine(cx + 30f, footY - 48f, cx + 36f, footY, strokePaint)
            canvas.drawLine(cx - 18f, footY - 48f, cx - 20f, footY - 6f, strokePaint)
            canvas.drawLine(cx + 18f, footY - 48f, cx + 20f, footY - 6f, strokePaint)
            // Armrests
            strokePaint.strokeWidth = 6f
            canvas.drawLine(cx - 36f, footY - 78f, cx - 36f, footY - 52f, strokePaint)
            canvas.drawLine(cx + 36f, footY - 78f, cx + 36f, footY - 52f, strokePaint)
            // Iconic bright silver-white duct tape patches wrapped across mended leg & right armrest!
            strokePaint.color = Color.parseColor("#E2E8F0")
            strokePaint.strokeWidth = 9f
            canvas.drawLine(cx + 22f, footY - 34f, cx + 42f, footY - 22f, strokePaint)
            canvas.drawLine(cx + 24f, footY - 20f, cx + 41f, footY - 34f, strokePaint)
            canvas.drawLine(cx + 28f, footY - 82f, cx + 42f, footY - 68f, strokePaint)
            canvas.restore()
        }

        // 2. Retro "फुलेरा ड्रोन सावधान!" poster pasted on Panchayat wall or Chai Stall
        if (hasDronePoster && (bg == "panchayat_bhawan" || bg == "chai_tapri" || bg == "village_chaupal" || bg == "village_gali")) {
            val px = if (bg == "chai_tapri") 420f else 332f
            val py = if (bg == "chai_tapri") 450f else 448f
            canvas.save()
            canvas.rotate(-3.2f, px + 54f, py + 72f)
            fillPaint.color = Color.argb(62, 0, 0, 0)
            canvas.drawRect(px + 5f, py + 6f, px + 113f, py + 146f, fillPaint)
            fillPaint.color = if (lighting == LightingMode.NIGHT) Color.parseColor("#D4B95E") else Color.parseColor("#FEF08A")
            canvas.drawRect(px, py, px + 108f, py + 140f, fillPaint)
            strokePaint.color = Color.parseColor("#B91C1C")
            strokePaint.strokeWidth = 3.2f
            canvas.drawRect(px + 4f, py + 4f, px + 104f, py + 136f, strokePaint)
            // Red top tape strip
            fillPaint.color = Color.parseColor("#DC2626")
            canvas.drawRect(px + 34f, py - 6f, px + 74f, py + 8f, fillPaint)
            // Little quadcopter drone silhouette in center
            strokePaint.color = Color.parseColor("#1E293B")
            strokePaint.strokeWidth = 3f
            val dcx = px + 54f
            val dcy = py + 58f
            canvas.drawLine(dcx - 24f, dcy - 10f, dcx + 24f, dcy + 10f, strokePaint)
            canvas.drawLine(dcx - 24f, dcy + 10f, dcx + 24f, dcy - 10f, strokePaint)
            fillPaint.color = Color.parseColor("#0F172A")
            canvas.drawRoundRect(RectF(dcx - 10f, dcy - 6f, dcx + 10f, dcy + 6f), 3f, 3f, fillPaint)
            for ((rx, ry) in listOf(dcx - 24f to dcy - 10f, dcx + 24f to dcy - 10f, dcx - 24f to dcy + 10f, dcx + 24f to dcy + 10f)) {
                canvas.drawCircle(rx, ry, 5.5f, strokePaint)
            }
            // Bold mini Hindi caption
            val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#991B1B")
                textSize = 15.5f
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("फुलेरा ड्रोन", dcx, py + 102f, pText)
            pText.color = Color.parseColor("#1E293B")
            pText.textSize = 14f
            canvas.drawText("सावधान!", dcx, py + 122f, pText)
            canvas.restore()
        }
    }

    /**
     * Automatically picks the highest-comedy 25–35s clip window (target 30s) in the loaded episode,
     * centering around the first `rimshot_badumtss`, `comic_shake`, or `record_scratch` cue.
     */
    fun selectViralShortClipWindow(
        episode: ComedyEpisode,
        segments: List<TimelineSegment>,
        totalDurationMs: Long
    ): ViralShortClipWindow {
        val safeTotalMs = maxOf(
            totalDurationMs,
            segments.lastOrNull()?.endMs ?: 0L,
            episode.totalDurationMs
        ).coerceAtLeast(3_000L)

        // Priority 1: First explicit rimshot_badumtss / comic_shake / record_scratch punchline cue
        val primaryPeakSeg = segments.firstOrNull { seg ->
            val sfx = seg.line.sfxId.orEmpty().trim().lowercase()
            sfx == "rimshot_badumtss" ||
                sfx == "record_scratch" ||
                seg.line.cameraCue == CameraCue.COMIC_SHAKE ||
                seg.line.cameraCue == CameraCue.SHAKE
        }
        // Priority 2: Highest comedy energy cue (dramatic_thud / shocked / angry / laugh / breaking_news / cutaway)
        val fallbackPeakSeg = primaryPeakSeg ?: segments.maxByOrNull { seg ->
            var score = 0
            val sfx = seg.line.sfxId.orEmpty().trim().lowercase()
            if (sfx == "dramatic_thud" || sfx == "slap_comic" || sfx == "boing_spring") score += 4
            if (!seg.line.breakingNews.isNullOrBlank()) score += 4
            if (seg.line.cutawayBubble != null) score += 3
            if (seg.line.emotion in setOf(Emotion.SHOCKED, Emotion.ANGRY, Emotion.LAUGH, Emotion.SARCASTIC)) score += 2
            if (seg.line.cameraCue in setOf(CameraCue.DEADPAN_ZOOM_IN, CameraCue.AWKWARD_FREEZE_BW)) score += 3
            score
        } ?: segments.firstOrNull()

        val targetClipMs = 30_000L.coerceIn(25_000L, 35_000L)
        if (safeTotalMs <= targetClipMs) {
            val hook = deriveShortHookHeadline(episode, fallbackPeakSeg?.line)
            return ViralShortClipWindow(
                startMs = 0L,
                endMs = safeTotalMs,
                peakLine = fallbackPeakSeg?.line,
                hookHeadline = hook
            )
        }

        val peakCenterMs = if (fallbackPeakSeg != null) {
            (fallbackPeakSeg.startMs + fallbackPeakSeg.endMs) / 2L
        } else {
            15_000L
        }

        // Place peak slightly past the middle (~58% in) so setup builds up into the comedy punchline
        var clipStart = (peakCenterMs - (targetClipMs * 0.56).toLong()).coerceIn(0L, safeTotalMs - targetClipMs)
        var clipEnd = (clipStart + targetClipMs).coerceAtMost(safeTotalMs)

        // Snap start/end cleanly to nearest dialogue segment boundaries within ±2.5s so sentences aren't chopped mid-word
        val snapStartSeg = segments.minByOrNull { abs(it.startMs - clipStart) }
        if (snapStartSeg != null && abs(snapStartSeg.startMs - clipStart) <= 2_500L) {
            clipStart = snapStartSeg.startMs
            clipEnd = (clipStart + targetClipMs).coerceAtMost(safeTotalMs)
        }
        val snapEndSeg = segments.minByOrNull { abs(it.endMs - clipEnd) }
        if (snapEndSeg != null && abs(snapEndSeg.endMs - clipEnd) <= 3_500L) {
            val candidateDur = snapEndSeg.endMs - clipStart
            if (candidateDur in 25_000L..35_000L) {
                clipEnd = snapEndSeg.endMs
            }
        }
        if (clipEnd - clipStart < 25_000L && safeTotalMs >= 25_000L) {
            clipStart = (clipEnd - 25_000L).coerceAtLeast(0L)
        }

        val hook = deriveShortHookHeadline(episode, fallbackPeakSeg?.line)
        return ViralShortClipWindow(
            startMs = clipStart,
            endMs = clipEnd.coerceAtLeast(clipStart + 2_000L),
            peakLine = fallbackPeakSeg?.line,
            hookHeadline = hook
        )
    }

    private fun deriveShortHookHeadline(episode: ComedyEpisode, peakLine: DialogueLine?): String {
        val fromBreaking = peakLine?.breakingNews?.trim()?.takeIf { it.isNotBlank() }
        val fromBubble = peakLine?.cutawayBubble?.label?.trim()?.takeIf { it.isNotBlank() }
        val fromText = peakLine?.text?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }
        val fromTitle = cleanEpisodeTitleForDisplay(episode.title).trim().takeIf { it.isNotBlank() }

        val rawHook = fromBreaking ?: fromText ?: fromBubble ?: fromTitle ?: "फुलेरा पंचायत में मज़ाकिया कांड!"
        return if (rawHook.length <= 68) {
            rawHook
        } else {
            rawHook.take(66).substringBeforeLast(' ', rawHook.take(66)).trimEnd(',', '.', '।', ' ') + "!"
        }
    }

    /**
     * Formats YouTube Short upload metadata strictly under 100 chars with `#Shorts #DeshiKatha`
     * and Hindi teaser description with `#Shorts #PanchayatComedy #HindiComedy #DeshiKatha`.
     */
    fun buildYouTubeShortMetadata(
        episode: ComedyEpisode,
        clipWindow: ViralShortClipWindow
    ): YouTubeMetadata {
        val suffix = " #Shorts #DeshiKatha"
        val maxHookLen = (100 - suffix.length).coerceAtLeast(24)
        val cleanHook = clipWindow.hookHeadline
            .replace("#Shorts", "", ignoreCase = true)
            .replace("#DeshiKatha", "", ignoreCase = true)
            .trim()
            .take(maxHookLen)
            .trimEnd()
            .ifBlank { cleanEpisodeTitleForDisplay(episode.title).take(maxHookLen) }
        val shortTitle = "$cleanHook$suffix".take(100)

        val epTitle = cleanEpisodeTitleForDisplay(episode.title)
        val teaserLine = clipWindow.peakLine?.text?.trim()?.take(140)
            ?.takeIf { it.isNotBlank() }
            ?: "फुलेरा गांव की सबसे मज़ेदार कॉमेडी झलक!"
        val shortDesc = buildString {
            append("😂 ")
            append(teaserLine)
            append("\n\n🎬 Episode: ")
            append(epTitle)
            append("\nFull Episode on Deshi Katha! #Shorts #DeshiKatha #PanchayatComedy #HindiComedy")
        }

        val tags = listOf(
            "Shorts",
            "DeshiKatha",
            "PanchayatComedy",
            "HindiComedy",
            "Phulera",
            "HindiCartoon",
            "VillageComedy"
        )

        return episode.youtubeMetadata.copy(
            title = shortTitle,
            description = shortDesc,
            tags = tags,
            thumbnailHookText = cleanHook
        )
    }

    const val INSTAGRAM_REELS_CTA_AND_HASHTAGS =
        "💬 कमेंट में अपनी राय बताओ!\n" +
            "🎬 पूरा एपिसोड YouTube पर (Link in Bio) — @deshikatha को फॉलो करें!\n\n" +
            "#DeshiKatha #PanchayatComedy #Banrakas #SachivJi #Phulera #HindiComedy #DesiAnimation #ReelsIndia #ViralReels"

    /**
     * Auto-generates a punchy Hindi Instagram Reels caption from the Short's peak dialogue / hook
     * followed by the required Hindi CTA and Reels hashtags.
     */
    fun buildInstagramReelsCaption(
        episode: ComedyEpisode,
        peakLine: DialogueLine?,
        hookHeadline: String = ""
    ): String {
        val dialogueHook = peakLine?.text
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: hookHeadline.trim().takeIf { it.isNotBlank() }
            ?: deriveShortHookHeadline(episode, peakLine)
        val cleanHook = dialogueHook
            .replace("#Shorts", "", ignoreCase = true)
            .replace("#DeshiKatha", "", ignoreCase = true)
            .trim()
        val leadLine = if (cleanHook.startsWith("😂") || cleanHook.startsWith("🔥")) {
            cleanHook
        } else {
            "😂 $cleanHook"
        }
        return "$leadLine\n\n$INSTAGRAM_REELS_CTA_AND_HASHTAGS"
    }

    /**
     * Auto-generated 25–35s viral Short highlight clip with its 9:16 thumbnail, YouTube metadata & Instagram Reels caption.
     */
    data class AutoGeneratedShortClip(
        val id: String,
        val index: Int, // 1, 2, 3
        val sceneId: String,
        val sceneTitle: String,
        val startMs: Long,
        val endMs: Long,
        val peakTimeSec: Float,
        val peakLine: DialogueLine?,
        val hookHeadline: String,
        val comedyReasonTag: String,
        val youtubeMetadata: YouTubeMetadata,
        val instagramCaption: String = "",
        val thumbnailBitmap: Bitmap? = null,
        val uploadedShortsUrl: String? = null
    ) {
        val durationSec: Int get() = ((endMs - startMs) / 1000L).toInt().coerceAtLeast(1)
    }

    /**
     * Smart Highlight Picker:
     * Scans all cues in a loaded long-form episode and automatically selects **2 to 3 distinct,
     * non-overlapping 25–35 second comedy highlights** from different `scene_id`s whenever possible,
     * prioritizing `rimshot_badumtss`, `comic_shake`, `record_scratch`, `dramatic_thud`, and `cutaway_bubble`.
     */
    fun selectAutoShortsClips(
        episode: ComedyEpisode,
        segments: List<TimelineSegment>,
        totalDurationMs: Long,
        maxClips: Int = 3
    ): List<AutoGeneratedShortClip> {
        if (segments.isEmpty()) return emptyList()
        val safeTotalMs = maxOf(
            totalDurationMs,
            segments.lastOrNull()?.endMs ?: 0L,
            episode.totalDurationMs
        ).coerceAtLeast(3_000L)

        // Determine ideal clip count based on episode length (2–3 clips for long videos; 1 if episode < 45s)
        val desiredCount = when {
            safeTotalMs >= 75_000L -> maxClips.coerceIn(2, 3)
            safeTotalMs >= 46_000L -> minOf(2, maxClips)
            else -> 1
        }

        // Score every segment by comedy punchline strength
        data class ScoredSegment(val seg: TimelineSegment, val score: Int, val reason: String)

        val scored = segments.map { seg ->
            var score = 1
            var topReason = "Comedy Moment"
            val sfx = seg.line.sfxId.orEmpty().trim().lowercase()
            when {
                sfx == "rimshot_badumtss" -> { score += 12; topReason = "Rimshot Punchline" }
                seg.line.cameraCue == CameraCue.COMIC_SHAKE || seg.line.cameraCue == CameraCue.SHAKE -> {
                    score += 11; topReason = "Comic Shake"
                }
                sfx == "record_scratch" -> { score += 10; topReason = "Record Scratch" }
                sfx == "dramatic_thud" -> { score += 9; topReason = "Dramatic Thud" }
                seg.line.cutawayBubble != null -> { score += 8; topReason = "Cutaway Gag" }
            }
            if (seg.line.cutawayBubble != null && topReason != "Cutaway Gag") score += 4
            if (!seg.line.breakingNews.isNullOrBlank()) {
                score += 6
                if (topReason == "Comedy Moment") topReason = "Breaking News"
            }
            if (seg.line.cameraCue == CameraCue.DEADPAN_ZOOM_IN || seg.line.cameraCue == CameraCue.AWKWARD_FREEZE_BW) {
                score += 5
                if (topReason == "Comedy Moment") topReason = "Deadpan Zoom"
            }
            if (seg.line.emotion in setOf(Emotion.SHOCKED, Emotion.ANGRY, Emotion.LAUGH, Emotion.SARCASTIC)) {
                score += 3
            }
            ScoredSegment(seg, score, topReason)
        }.sortedWith(compareByDescending<ScoredSegment> { it.score }.thenBy { it.seg.startMs })

        val chosenWindows = mutableListOf<Triple<LongRange, ScoredSegment, String>>()
        val usedSceneIds = mutableSetOf<String>()

        fun buildSnappedWindow(centerMs: Long): LongRange {
            val targetDur = if (safeTotalMs < 60_000L && desiredCount >= 2) {
                (safeTotalMs / desiredCount).coerceIn(22_000L, 30_000L)
            } else {
                30_000L
            }
            if (safeTotalMs <= targetDur) return 0L..safeTotalMs
            var start = (centerMs - (targetDur * 0.54).toLong()).coerceIn(0L, safeTotalMs - targetDur)
            var end = (start + targetDur).coerceAtMost(safeTotalMs)

            val snapStart = segments.minByOrNull { abs(it.startMs - start) }
            if (snapStart != null && abs(snapStart.startMs - start) <= 2_500L) {
                start = snapStart.startMs
                end = (start + targetDur).coerceAtMost(safeTotalMs)
            }
            val snapEnd = segments.minByOrNull { abs(it.endMs - end) }
            if (snapEnd != null && abs(snapEnd.endMs - end) <= 3_500L) {
                val candDur = snapEnd.endMs - start
                if (candDur in 25_000L..35_000L) {
                    end = snapEnd.endMs
                }
            }
            if (end - start < 25_000L && safeTotalMs >= 25_000L && desiredCount == 1) {
                start = (end - 25_000L).coerceAtLeast(0L)
            }
            return start..end.coerceAtLeast(start + 2_000L)
        }

        fun overlapsAny(cand: LongRange): Boolean {
            return chosenWindows.any { (existing, _, _) ->
                cand.first < existing.last - 500L && cand.last > existing.first + 500L
            }
        }

        // Pass 1: Strictly prefer distinct `scene_id`s and zero overlap
        for (item in scored) {
            if (chosenWindows.size >= desiredCount) break
            val sceneId = item.seg.scene.sceneId
            if (sceneId in usedSceneIds) continue
            val centerMs = (item.seg.startMs + item.seg.endMs) / 2L
            val window = buildSnappedWindow(centerMs)
            if (!overlapsAny(window)) {
                usedSceneIds.add(sceneId)
                chosenWindows.add(Triple(window, item, sceneId))
            }
        }

        // Pass 2: If fewer than desiredCount (e.g. long single-scene episode), pick non-overlapping windows from remaining cues
        if (chosenWindows.size < desiredCount) {
            for (item in scored) {
                if (chosenWindows.size >= desiredCount) break
                val centerMs = (item.seg.startMs + item.seg.endMs) / 2L
                val window = buildSnappedWindow(centerMs)
                if (!overlapsAny(window)) {
                    chosenWindows.add(Triple(window, item, item.seg.scene.sceneId))
                }
            }
        }

        // Pass 3: Guaranteed evenly distributed non-overlapping fallback slices for long videos
        if (chosenWindows.size < desiredCount && safeTotalMs >= 50_000L) {
            val sliceLen = (safeTotalMs / desiredCount).coerceIn(25_000L, 32_000L)
            for (slot in 0 until desiredCount) {
                if (chosenWindows.size >= desiredCount) break
                val start = (slot * sliceLen).coerceAtMost((safeTotalMs - sliceLen).coerceAtLeast(0L))
                val end = (start + sliceLen).coerceAtMost(safeTotalMs)
                val window = start..end
                if (!overlapsAny(window)) {
                    val mid = (start + end) / 2L
                    val repSeg = segments.minByOrNull { abs((it.startMs + it.endMs) / 2L - mid) } ?: segments.first()
                    chosenWindows.add(Triple(window, ScoredSegment(repSeg, 1, "Highlight Cut"), repSeg.scene.sceneId))
                }
            }
        }

        // Sort chronologically so Short #1, #2, #3 progress naturally through the episode
        val ordered = chosenWindows.sortedBy { it.first.first }
        return ordered.mapIndexed { idx, (range, item, sceneId) ->
            val clipWindow = ViralShortClipWindow(
                startMs = range.first,
                endMs = range.last,
                peakLine = item.seg.line,
                hookHeadline = deriveShortHookHeadline(episode, item.seg.line)
            )
            val meta = buildYouTubeShortMetadata(episode, clipWindow)
            val igCaption = buildInstagramReelsCaption(
                episode = episode,
                peakLine = item.seg.line,
                hookHeadline = clipWindow.hookHeadline
            )
            val peakCenterSec = ((item.seg.startMs + item.seg.endMs) * 0.5f / 1000f)
                .coerceIn(range.first / 1000f, range.last / 1000f)
            AutoGeneratedShortClip(
                id = "auto_short_${idx + 1}_${range.first}",
                index = idx + 1,
                sceneId = sceneId,
                sceneTitle = item.seg.scene.title,
                startMs = range.first,
                endMs = range.last,
                peakTimeSec = peakCenterSec,
                peakLine = item.seg.line,
                hookHeadline = clipWindow.hookHeadline,
                comedyReasonTag = item.reason,
                youtubeMetadata = meta,
                instagramCaption = igCaption
            )
        }
    }

    /**
     * Renders a crisp `9:16` high-CTR YouTube Shorts Thumbnail (`1080x1920` default, or scaled preview)
     * capturing the peak comedy frame of the clip + red `DESHI KATHA • SHORTS` top badge +
     * bold yellow/white Hindi hook text in the lower third.
     */
    fun renderShortThumbnailBitmap(
        episode: ComedyEpisode,
        clip: AutoGeneratedShortClip,
        customRigs: List<CharacterRig> = emptyList(),
        customAssets: List<CustomStageAsset> = emptyList(),
        renderMode: StageRenderMode = StageRenderMode.HYBRID_3D,
        viralFxConfig: ViralFxConfig = ViralFxConfig(),
        introConfig: IntroConfig = IntroConfig(),
        targetWidth: Int = 1080,
        targetHeight: Int = 1920
    ): Bitmap {
        val w = targetWidth.coerceAtLeast(360)
        val h = targetHeight.coerceAtLeast(640)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val targetScene = episode.scenes.firstOrNull { it.sceneId == clip.sceneId }
            ?: episode.scenes.firstOrNull()
        val peakLine = clip.peakLine ?: targetScene?.dialogueLines?.firstOrNull()

        if (targetScene != null) {
            val fx = CameraFxEngine()
            fx.trigger(
                cue = peakLine?.cameraCue ?: CameraCue.DEADPAN_ZOOM_IN,
                timeSec = clip.peakTimeSec,
                explicitBwAllowed = false
            )
            StageCompositor.renderFrame(
                canvas = canvas,
                targetWidth = w.toFloat(),
                targetHeight = h.toFloat(),
                scene = targetScene,
                activeLine = peakLine,
                timeSec = clip.peakTimeSec,
                isSpeaking = true,
                mouthShape = MouthShape.A,
                customRigs = customRigs,
                cameraFx = fx,
                showSubtitle = false,
                introConfig = introConfig.copy(showChannelWatermark = false),
                customAssets = customAssets,
                renderMode = renderMode,
                viralFxConfig = viralFxConfig,
                episodeShoutouts = episode.viewerShoutouts,
                episodeEasterEggs = episode.easterEggs,
                isShortVerticalMode = true
            )
        } else {
            canvas.drawColor(Color.parseColor("#111422"))
        }

        val s = w / 1080f

        // 1. Top dark readability gradient for the Shorts badge
        val topScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.22f,
                intArrayOf(Color.argb(215, 8, 8, 16), Color.argb(0, 8, 8, 16)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.22f, topScrim)

        // 2. Crisp Red `DESHI KATHA • SHORTS` Top Badge
        val badgeW = 640f * s
        val badgeH = 88f * s
        val badgeLeft = (w - badgeW) * 0.5f
        val badgeTop = 78f * s
        val badgeRect = RectF(badgeLeft, badgeTop, badgeLeft + badgeW, badgeTop + badgeH)
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DC2626")
            style = Paint.Style.FILL
            setShadowLayer(16f * s, 0f, 6f * s, Color.argb(190, 0, 0, 0))
        }
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD43B")
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * s
        }
        canvas.drawRoundRect(badgeRect, 44f * s, 44f * s, badgeBg)
        canvas.drawRoundRect(badgeRect, 44f * s, 44f * s, badgeBorder)

        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 40f * s
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isFakeBoldText = true
            letterSpacing = 0.06f
            textAlign = Paint.Align.CENTER
        }
        val bFm = badgeTextPaint.fontMetrics
        canvas.drawText(
            "DESHI KATHA • SHORTS",
            badgeRect.centerX(),
            badgeRect.centerY() - (bFm.ascent + bFm.descent) * 0.5f,
            badgeTextPaint
        )

        // 3. Dramatic Lower-Third Gradient Scrim
        val bottomScrimTop = h * 0.58f
        val bottomScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, bottomScrimTop, 0f, h.toFloat(),
                intArrayOf(
                    Color.argb(0, 8, 8, 16),
                    Color.argb(185, 8, 8, 16),
                    Color.argb(242, 6, 6, 14)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, bottomScrimTop, w.toFloat(), h.toFloat(), bottomScrim)

        // 4. Bold Yellow/White Hindi Hook Text with Thick Black Outline
        val hookText = clip.hookHeadline.trim().ifBlank { cleanEpisodeTitleForDisplay(episode.title) }
        val maxTextW = w * 0.86f
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            setShadowLayer(14f * s, 0f, 6f * s, Color.argb(220, 0, 0, 0))
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }

        var chosenSize = 86f * s
        var wrappedLines = listOf(hookText)
        for (candPx in listOf(92f, 82f, 72f, 64f, 56f)) {
            val sz = candPx * s
            strokePaint.textSize = sz
            strokePaint.strokeWidth = (sz * 0.16f).coerceIn(8f * s, 16f * s)
            val lines = wrapThumbnailWords(hookText, strokePaint, maxTextW)
            chosenSize = sz
            wrappedLines = lines
            if (lines.size <= 3) break
        }
        if (wrappedLines.size > 3) {
            wrappedLines = wrappedLines.take(3)
        }

        strokePaint.textSize = chosenSize
        strokePaint.strokeWidth = (chosenSize * 0.16f).coerceIn(8f * s, 16f * s)
        fillPaint.textSize = chosenSize

        val lineH = chosenSize * 1.20f
        val totalBlockH = wrappedLines.size * lineH
        val blockStartY = h * 0.82f - totalBlockH * 0.5f

        wrappedLines.forEachIndexed { idx, lineStr ->
            val y = blockStartY + idx * lineH + chosenSize * 0.85f
            fillPaint.color = if (idx == 0) Color.parseColor("#FFE047") else Color.WHITE
            canvas.drawText(lineStr, w * 0.5f, y, strokePaint)
            canvas.drawText(lineStr, w * 0.5f, y, fillPaint)
        }

        // 5. Crisp Bottom Pill Tag (`SHORT #1 • 30s • #Shorts`)
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 32f * s
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "SHORT #${clip.index}  •  ${clip.durationSec}s  •  #Shorts #PanchayatComedy",
            w * 0.5f,
            h - 68f * s,
            tagPaint
        )

        return bmp
    }

    private fun wrapThumbnailWords(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return listOf(text)
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(word)
            } else {
                lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }
}
