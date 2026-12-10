package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.LightingMode
import kotlin.math.cos
import kotlin.math.sin

object BackgroundRenderer {

    private class RenderScratch {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cloudOvalRect = RectF()
        val customBgRect = RectF()
        val hillPath = Path()
        val extrudePath = Path()
        val skyShaderCache = HashMap<LightingMode, LinearGradient>(4)
        val groundShaderCache = HashMap<LightingMode, LinearGradient>(4)
    }

    private val scratchLocal = ThreadLocal.withInitial { RenderScratch() }

    private val paint: Paint get() = scratchLocal.get()!!.paint
    private val strokePaint: Paint get() = scratchLocal.get()!!.strokePaint
    private val textPaint: Paint get() = scratchLocal.get()!!.textPaint
    private val bmpPaint: Paint get() = scratchLocal.get()!!.bmpPaint
    private val cloudOvalRect: RectF get() = scratchLocal.get()!!.cloudOvalRect
    private val customBgRect: RectF get() = scratchLocal.get()!!.customBgRect
    private val hillPath: Path get() = scratchLocal.get()!!.hillPath
    private val extrudePath: Path get() = scratchLocal.get()!!.extrudePath
    private val skyShaderCache: HashMap<LightingMode, LinearGradient> get() = scratchLocal.get()!!.skyShaderCache
    private val groundShaderCache: HashMap<LightingMode, LinearGradient> get() = scratchLocal.get()!!.groundShaderCache

    private fun resolveUserBgOverride(backgroundId: String): android.graphics.Bitmap? {
        val norm = com.example.data.CustomAssetRepository.normalizeAssetId(backgroundId)
        if (norm.isBlank()) return null
        val reg = com.example.data.CustomAssetRepository.getRegisteredAsset(norm)
        if (reg != null && !reg.isLearnedAsset) {
            return com.example.data.CustomAssetRepository.getCachedBitmap(reg.assetId)
                ?.takeIf { !it.isRecycled }
        }
        return null
    }

    /**
     * Draws a full 1920x1080 Indian village backdrop with lighting layer.
     */
    fun drawBackground(
        canvas: Canvas,
        backgroundId: String,
        lighting: LightingMode,
        timeSec: Float
    ) {
        drawDistantSkyAndTrees(canvas, backgroundId, lighting, timeSec)
        drawMidgroundSet(canvas, backgroundId, lighting, timeSec)
    }

    /**
     * 2.5D Plane 1 (0.3x parallax): Sky gradient, sun/moon glow, puffy shaded clouds,
     * distant rolling hills, and tree silhouettes across 15% overscan.
     */
    fun drawDistantSkyAndTrees(
        canvas: Canvas,
        backgroundId: String,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val w = 1920f
        val h = 1080f
        val padX = w * 0.15f
        val padY = h * 0.15f

        drawSkyAndHorizon(canvas, w, h, padX, padY, lighting, timeSec)
        drawDistantVillageSilhouettes(canvas, w, h, lighting)
    }

    /**
     * 2.5D Plane 2 (0.7x parallax): Ground plane, 3D extruded buildings/sets (or custom PNG/SVG override),
     * and atmospheric lighting tint across 15% overscan.
     */
    fun drawMidgroundSet(
        canvas: Canvas,
        backgroundId: String,
        lighting: LightingMode,
        timeSec: Float,
        viralFxConfig: com.example.model.ViralFxConfig = com.example.model.ViralFxConfig(),
        episodeShoutouts: List<String> = emptyList(),
        episodeEasterEggs: List<String> = emptyList()
    ) {
        val w = 1920f
        val h = 1080f
        val padX = w * 0.15f
        val padY = h * 0.15f

        drawGroundPlane(canvas, w, h, padX, padY, lighting)

        val userOverride = resolveUserBgOverride(backgroundId)
        val packBg = com.example.data.VillagePackRepository.getBackground(backgroundId)
        if (userOverride != null) {
            customBgRect.set(-padX, -padY, w + padX, h + padY)
            canvas.drawBitmap(userOverride, null, customBgRect, bmpPaint)
        } else if (packBg?.blueprint != null) {
            customBgRect.set(-padX, -padY, w + padX, h + padY)
            VectorBlueprintEngine.drawBlueprint(canvas, packBg.blueprint, customBgRect, 1f)
        } else {
            when (backgroundId.lowercase()) {
                "panchayat_bhawan" -> drawPanchayatBhawan(canvas, w, h, lighting, timeSec)
                "atm_cabin" -> drawAtmCabin(canvas, w, h, padX, padY, lighting, timeSec)
                "village_chaupal" -> drawVillageChaupal(canvas, w, h, lighting, timeSec)
                "chai_tapri" -> drawChaiTapri(canvas, w, h, lighting, timeSec)
                "khet_farm" -> drawKhetFarm(canvas, w, h, padX, lighting, timeSec)
                "village_gali" -> drawVillageGali(canvas, w, h, padX, lighting)
                "school_classroom" -> drawSchoolClassroom(canvas, w, h, padX, padY, lighting, timeSec)
                "primary_health_center" -> drawPrimaryHealthCenter(canvas, w, h, padX, padY, lighting, timeSec)
                "bus_stand" -> drawBusStand(canvas, w, h, padX, padY, lighting)
                "village_mela" -> drawVillageMela(canvas, w, h, padX, lighting, timeSec)
                "wedding_mandap" -> drawWeddingMandap(canvas, w, h, padX, lighting, timeSec)
                "old_courtyard" -> drawOldCourtyard(canvas, w, h, lighting)
                "police_thana" -> drawPoliceThana(canvas, w, h, lighting)
                else -> {
                    val bp = com.example.data.CustomAssetRepository.getCachedBlueprint(backgroundId)
                    if (bp != null) {
                        customBgRect.set(-padX, -padY, w + padX, h + padY)
                        VectorBlueprintEngine.drawBlueprint(canvas, bp, customBgRect, 1f)
                    } else {
                        val customBg = com.example.data.CustomAssetRepository.getCachedBitmap(backgroundId)
                            ?: UltraSmartDirector.resolveLearnedAssetBitmap(backgroundId)
                        if (customBg != null && !customBg.isRecycled) {
                            customBgRect.set(-padX, -padY, w + padX, h + padY)
                            canvas.drawBitmap(customBg, null, customBgRect, bmpPaint)
                        } else {
                            drawPanchayatBhawan(canvas, w, h, lighting, timeSec)
                        }
                    }
                }
            }
        }

        // Optional Viral FX Pack: Panchayat Bhawan Notice Board Viewer Shoutouts & Phulera Easter Eggs (Default OFF)
        val normBg = backgroundId.trim().lowercase()
        if (viralFxConfig.isNoticeBoardShoutoutsActive && normBg == "panchayat_bhawan") {
            val shoutouts = viralFxConfig.resolvedShoutoutNames(episodeShoutouts)
            if (shoutouts.isNotEmpty()) {
                ViralSignatureFxEngine.drawPanchayatNoticeBoard2D(canvas, shoutouts, lighting)
            }
        }
        if (viralFxConfig.isEasterEggsActive) {
            val eggs = viralFxConfig.resolvedEasterEggs(episodeEasterEggs)
            if (eggs.isNotEmpty()) {
                ViralSignatureFxEngine.drawEasterEggs2D(canvas, normBg, eggs, lighting)
            }
        }

        // Lighting atmospheric tint overlay covering full 15% overscan region
        val tintColor = when (lighting) {
            LightingMode.DAY -> Color.TRANSPARENT
            LightingMode.EVENING -> Color.argb(58, 255, 118, 45)
            LightingMode.NIGHT -> Color.argb(135, 10, 16, 48)
            LightingMode.RAIN -> Color.argb(85, 32, 48, 66)
        }
        if (tintColor != Color.TRANSPARENT) {
            paint.shader = null
            paint.color = tintColor
            canvas.drawRect(-padX, -padY, w + padX, h + padY, paint)
        }
    }

    private fun drawSkyAndHorizon(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        padY: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val skySpec = CentralDirectorEngine.resolveSkyLightingSpec(lighting)
        paint.shader = skyShaderCache.getOrPut(lighting) {
            LinearGradient(
                0f, -padY, 0f, h * 0.68f,
                intArrayOf(skySpec.skyTopColor, skySpec.skyMidColor, skySpec.skyHorizonColor),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(-padX, -padY, w + padX, h * 0.72f, paint)
        paint.shader = null

        // Stars strictly visible ONLY when skySpec.starsVisible == true (NIGHT only)
        if (skySpec.starsVisible) {
            paint.color = Color.argb(215, 255, 252, 224)
            for (i in 0 until 28) {
                val sx = ((i * 197 + 83) % 1840) + 40f
                val sy = ((i * 89 + 41) % 340) + 30f
                val twinkle = 2.5f + 2f * sin(timeSec * 3f + i)
                canvas.drawCircle(sx, sy, twinkle, paint)
            }
        }

        // Moon strictly visible ONLY when skySpec.moonVisible == true (NIGHT only)
        if (skySpec.moonVisible) {
            paint.color = Color.argb(46, 247, 243, 208)
            canvas.drawCircle(1570f, 175f, 96f, paint)
            paint.color = Color.parseColor("#F7F3D0")
            canvas.drawCircle(1570f, 175f, 64f, paint)
            paint.color = skySpec.skyTopColor
            canvas.drawCircle(1596f, 160f, 54f, paint)
        }

        // Sun strictly visible ONLY when skySpec.sunVisible == true (DAY / EVENING)
        if (skySpec.sunVisible) {
            if (lighting == LightingMode.DAY) {
                paint.color = Color.argb(82, 255, 250, 205)
                canvas.drawCircle(1560f, 180f, 132f, paint)
                paint.color = skySpec.sunColor
                canvas.drawCircle(1560f, 180f, 70f, paint)
            } else {
                paint.color = Color.argb(90, 255, 162, 74)
                canvas.drawCircle(1500f, 440f, 155f, paint)
                paint.color = skySpec.sunColor
                canvas.drawCircle(1500f, 440f, 92f, paint)
            }
        }

        if (lighting == LightingMode.RAIN) {
            paint.color = Color.parseColor("#4C5A69")
            for (i in 0..6) {
                val cx = ((i * 340f + timeSec * 16f) % 2100f) - 90f
                canvas.drawCircle(cx, 125f + (i % 2) * 35f, 120f, paint)
                canvas.drawCircle(cx + 95f, 140f, 95f, paint)
            }
        }

        // Drifting shaded 2.5D puffy clouds for Day/Evening
        if (lighting == LightingMode.DAY || lighting == LightingMode.EVENING) {
            val cloudShade = if (lighting == LightingMode.DAY) Color.argb(150, 214, 228, 245) else Color.argb(115, 212, 130, 110)
            val cloudLit = if (lighting == LightingMode.DAY) Color.argb(225, 255, 255, 255) else Color.argb(165, 255, 212, 176)
            for (i in 0..3) {
                val cx = ((i * 510f + timeSec * 12f) % 2150f) - 120f
                val cy = 120f + (i % 2) * 75f
                paint.color = cloudShade
                cloudOvalRect.set(cx + 8f, cy + 12f, cx + 216f, cy + 78f)
                canvas.drawOval(cloudOvalRect, paint)
                paint.color = cloudLit
                cloudOvalRect.set(cx, cy, cx + 210f, cy + 70f)
                canvas.drawOval(cloudOvalRect, paint)
                canvas.drawCircle(cx + 75f, cy + 16f, 44f, paint)
                canvas.drawCircle(cx + 135f, cy + 20f, 38f, paint)
            }

            // Tiny flock of 4 distant village birds gliding occasionally across the sky
            val birdCycle = ((timeSec % 14.0f) + 14.0f) % 14.0f
            if (birdCycle in 0.4f..9.6f) {
                val u = (birdCycle - 0.4f) / 9.2f
                val leadX = -100f + u * (w + 220f)
                val leadY = 152f + sin(u * 4.0f) * 26f
                val birdAlpha = (sin(u * kotlin.math.PI).toFloat() * 185f).toInt().coerceIn(0, 190)
                strokePaint.color = if (lighting == LightingMode.DAY) {
                    Color.argb(birdAlpha, 34, 52, 74)
                } else {
                    Color.argb(birdAlpha, 60, 24, 38)
                }
                strokePaint.strokeWidth = 3.0f
                val birdPath = Path()
                for (b in 0..3) {
                    val bx = leadX - b * 36f - (b % 2) * 10f
                    val by = leadY + (if (b % 2 == 0) -1 else 1) * (b * 13f) + sin(timeSec * 3.0f + b) * 5f
                    val flap = sin(timeSec * 7.6f + b * 1.15f) * 6.5f
                    val span = 12f - b * 0.8f
                    birdPath.reset()
                    birdPath.moveTo(bx - span, by - flap)
                    birdPath.quadTo(bx - span * 0.45f, by - 5f - flap * 0.3f, bx, by)
                    birdPath.quadTo(bx + span * 0.45f, by - 5f - flap * 0.3f, bx + span, by - flap)
                    canvas.drawPath(birdPath, strokePaint)
                }
            }
        }

        // Soft atmospheric horizon depth fog (sky-blue Day / warm amber Evening / cool indigo Night)
        val fogBase = when (lighting) {
            LightingMode.DAY -> Color.rgb(185, 220, 248)
            LightingMode.EVENING -> Color.rgb(244, 152, 82)
            LightingMode.NIGHT -> Color.rgb(22, 34, 78)
            LightingMode.RAIN -> Color.rgb(112, 130, 146)
        }
        paint.shader = LinearGradient(
            0f, h * 0.46f, 0f, h * 0.72f,
            intArrayOf(
                Color.argb(0, Color.red(fogBase), Color.green(fogBase), Color.blue(fogBase)),
                Color.argb(96, Color.red(fogBase), Color.green(fogBase), Color.blue(fogBase)),
                Color.argb(0, Color.red(fogBase), Color.green(fogBase), Color.blue(fogBase))
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(-padX, h * 0.46f, w + padX, h * 0.72f, paint)
        paint.shader = null
    }

    private fun drawGroundPlane(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        padY: Float,
        lighting: LightingMode
    ) {
        paint.shader = groundShaderCache.getOrPut(lighting) {
            val groundTop = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#CFA670")
                LightingMode.EVENING -> Color.parseColor("#9C7046")
                LightingMode.NIGHT -> Color.parseColor("#3E362E")
                LightingMode.RAIN -> Color.parseColor("#75634C")
            }
            val groundBot = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#9E7340")
                LightingMode.EVENING -> Color.parseColor("#6E4627")
                LightingMode.NIGHT -> Color.parseColor("#211C17")
                LightingMode.RAIN -> Color.parseColor("#4D4031")
            }
            LinearGradient(0f, h * 0.66f, 0f, h + padY, groundTop, groundBot, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-padX, h * 0.66f, w + padX, h + padY, paint)
        paint.shader = null
        // Horizon ground bevel strip for depth separation
        paint.color = Color.argb(38, 255, 240, 200)
        canvas.drawRect(-padX, h * 0.66f, w + padX, h * 0.66f + 6f, paint)
    }

    private fun drawDistantVillageSilhouettes(canvas: Canvas, w: Float, h: Float, lighting: LightingMode) {
        val horizonY = h * 0.67f
        val hillColor = when (lighting) {
            LightingMode.NIGHT -> Color.parseColor("#18213B")
            LightingMode.RAIN -> Color.parseColor("#475B63")
            LightingMode.EVENING -> Color.parseColor("#5D4C52")
            LightingMode.DAY -> Color.parseColor("#7CA978")
        }
        // Soft distant rolling hills for 0.3x parallax horizon depth
        hillPath.reset()
        hillPath.moveTo(-w * 0.2f, horizonY + 25f)
        hillPath.quadTo(w * 0.16f, horizonY - 125f, w * 0.48f, horizonY - 28f)
        hillPath.quadTo(w * 0.78f, horizonY - 140f, w * 1.22f, horizonY + 25f)
        hillPath.close()
        paint.color = hillColor
        canvas.drawPath(hillPath, paint)

        val treeColor = when (lighting) {
            LightingMode.NIGHT -> Color.parseColor("#14221F")
            LightingMode.RAIN -> Color.parseColor("#2E4438")
            LightingMode.EVENING -> Color.parseColor("#3E5035")
            LightingMode.DAY -> Color.parseColor("#4B7F47")
        }
        paint.color = treeColor
        for (i in -2..12) {
            val x = i * 195f + 40f
            val r = 75f + (kotlin.math.abs(i) % 3) * 28f
            canvas.drawCircle(x, horizonY - r * 0.45f, r, paint)
        }
    }

    private fun drawPanchayatBhawan(canvas: Canvas, w: Float, h: Float, lighting: LightingMode, timeSec: Float) {
        val baseY = h * 0.69f
        // Soft ground contact shadow under whole building plinth
        paint.color = Color.argb(62, 24, 14, 6)
        canvas.drawRect(285f, baseY - 2f, 1648f, baseY + 18f, paint)

        // 3D Extruded Right-Side Depth Wall (isometric architectural side face)
        extrudePath.reset()
        extrudePath.moveTo(1590f, 300f)
        extrudePath.lineTo(1642f, 282f)
        extrudePath.lineTo(1642f, baseY - 16f)
        extrudePath.lineTo(1590f, baseY)
        extrudePath.close()
        paint.color = Color.parseColor("#C7A76B")
        canvas.drawPath(extrudePath, paint)

        // Main yellow-ochre government building front facade with top-left volumetric light
        paint.shader = LinearGradient(310f, 290f, 1590f, baseY, Color.parseColor("#F6DFAB"), Color.parseColor("#DFC183"), Shader.TileMode.CLAMP)
        canvas.drawRect(310f, 300f, 1590f, baseY, paint)
        paint.shader = null

        // Cast soffit drop shadow below roof overhang
        paint.color = Color.argb(56, 36, 20, 8)
        canvas.drawRect(310f, 305f, 1590f, 326f, paint)

        // Terracotta base plinth & 3D extruded roof slab with bevel highlight
        extrudePath.reset()
        extrudePath.moveTo(1610f, 265f)
        extrudePath.lineTo(1656f, 250f)
        extrudePath.lineTo(1656f, 288f)
        extrudePath.lineTo(1610f, 305f)
        extrudePath.close()
        paint.color = Color.parseColor("#7D3229")
        canvas.drawPath(extrudePath, paint)

        paint.color = Color.parseColor("#A44A3F")
        canvas.drawRect(290f, 265f, 1610f, 305f, paint)
        paint.color = Color.parseColor("#D46E5F")
        canvas.drawRect(290f, 265f, 1610f, 273f, paint) // Roof top bevel highlight
        paint.color = Color.parseColor("#8D3D33")
        canvas.drawRect(300f, baseY - 40f, 1600f, baseY, paint)
        paint.color = Color.parseColor("#C86457")
        canvas.drawRect(300f, baseY - 40f, 1600f, baseY - 33f, paint) // Plinth top bevel edge

        // 3D Pillars & recessed verandah shadow
        paint.color = Color.parseColor("#C3A26A")
        canvas.drawRect(360f, 340f, 1540f, baseY - 40f, paint)
        for (px in listOf(380f, 650f, 1230f, 1500f)) {
            // 3D shaded right edge on pillar
            paint.color = Color.parseColor("#CBB891")
            canvas.drawRect(px + 44f, 314f, px + 56f, baseY - 40f, paint)
            // Front lit pillar face
            paint.color = Color.parseColor("#FAF0D6")
            canvas.drawRect(px, 310f, px + 44f, baseY - 40f, paint)
            // Top & base bevel capitals
            paint.color = Color.parseColor("#E3CE9E")
            canvas.drawRect(px - 5f, 308f, px + 58f, 322f, paint)
            canvas.drawRect(px - 5f, baseY - 52f, px + 58f, baseY - 40f, paint)
        }

        // Recessed wooden door frame reveal + double doors
        paint.color = Color.parseColor("#472916")
        canvas.drawRect(855f, 405f, 1045f, baseY - 40f, paint)
        paint.color = Color.parseColor("#6D4226")
        canvas.drawRect(867f, 417f, 1033f, baseY - 40f, paint)
        strokePaint.color = Color.parseColor("#472916")
        strokePaint.strokeWidth = 4f
        canvas.drawLine(950f, 417f, 950f, baseY - 40f, strokePaint)

        // Protruding 3D Entrance Front Steps (treads + risers)
        paint.color = Color.parseColor("#D6CFC2")
        canvas.drawRect(810f, baseY - 22f, 1090f, baseY - 12f, paint)
        paint.color = Color.parseColor("#9C9486")
        canvas.drawRect(810f, baseY - 12f, 1090f, baseY + 2f, paint)
        paint.color = Color.parseColor("#E5DFD3")
        canvas.drawRect(785f, baseY + 2f, 1115f, baseY + 12f, paint)
        paint.color = Color.parseColor("#8D8476")
        canvas.drawRect(785f, baseY + 12f, 1115f, baseY + 26f, paint)

        // Recessed side windows with beveled stone sills + warm glowing halos at Night / Evening
        val winFill = if (lighting == LightingMode.NIGHT) Color.parseColor("#FFD166") else Color.parseColor("#4A6B7C")
        for (wx in listOf(475f, 1300f)) {
            paint.color = Color.parseColor("#3B2D22")
            canvas.drawRect(wx - 6f, 424f, wx + 131f, 551f, paint)
            paint.color = winFill
            canvas.drawRect(wx, 430f, wx + 125f, 545f, paint)
            if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
                val glowA = if (lighting == LightingMode.NIGHT) 125 else 52
                paint.shader = android.graphics.RadialGradient(
                    wx + 62f, 488f, 128f,
                    intArrayOf(Color.argb(glowA, 255, 212, 96), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(wx + 62f, 488f, 128f, paint)
                paint.shader = null
            }
            // Beveled bottom sill
            paint.color = Color.parseColor("#EFE0BA")
            canvas.drawRect(wx - 12f, 545f, wx + 137f, 559f, paint)
        }
        if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
            val lGlowA = if (lighting == LightingMode.NIGHT) 150 else 72
            paint.shader = android.graphics.RadialGradient(
                950f, 448f, 150f,
                intArrayOf(Color.argb(lGlowA, 255, 204, 84), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(950f, 448f, 150f, paint)
            paint.shader = null
            paint.color = Color.parseColor("#FEF08A")
            canvas.drawCircle(950f, 448f, 14f, paint)
        }

        // Iconic Gram Panchayat Board with 3D bevel rim
        paint.color = Color.argb(72, 0, 0, 0)
        canvas.drawRoundRect(RectF(626f, 322f, 1286f, 398f), 10f, 10f, paint)
        paint.color = Color.parseColor("#1E3A5F")
        canvas.drawRoundRect(RectF(620f, 315f, 1280f, 392f), 10f, 10f, paint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 5f
        canvas.drawRoundRect(RectF(626f, 321f, 1274f, 386f), 8f, 8f, strokePaint)
        textPaint.color = Color.parseColor("#FFE082")
        textPaint.textSize = 40f
        canvas.drawText("GRAM PANCHAYAT BHAWAN", 950f, 368f, textPaint)

        // Tricolor flagpole on left courtyard with concrete pedestal + smooth multi-segment sine-wave cloth ripple
        paint.color = Color.parseColor("#D8DEE9")
        canvas.drawRect(160f, 220f, 174f, baseY + 35f, paint)
        paint.color = Color.parseColor("#D7CBB8")
        canvas.drawRect(122f, baseY + 10f, 212f, baseY + 26f, paint)
        paint.color = Color.parseColor("#A69884")
        canvas.drawRect(122f, baseY + 26f, 212f, baseY + 46f, paint)
        val stripeColors = intArrayOf(Color.parseColor("#FF9933"), Color.WHITE, Color.parseColor("#138808"))
        val flagX0 = 174f
        val flagW = 122f
        val stripeH = 23f
        val steps = 8
        val flagPath = Path()
        for (sIdx in 0..2) {
            val yTop = 228f + sIdx * stripeH
            val yBot = yTop + stripeH
            flagPath.reset()
            for (k in 0..steps) {
                val frac = k.toFloat() / steps
                val x = flagX0 + flagW * frac
                val dy = sin(timeSec * 5.2f - frac * 4.4f) * (2f + 10f * frac)
                if (k == 0) flagPath.moveTo(x, yTop + dy) else flagPath.lineTo(x, yTop + dy)
            }
            for (k in steps downTo 0) {
                val frac = k.toFloat() / steps
                val x = flagX0 + flagW * frac
                val dy = sin(timeSec * 5.2f - frac * 4.4f) * (2f + 10f * frac)
                flagPath.lineTo(x, yBot + dy)
            }
            flagPath.close()
            paint.color = stripeColors[sIdx]
            canvas.drawPath(flagPath, paint)
        }
        val chakraDy = sin(timeSec * 5.2f - 2.2f) * 7f
        strokePaint.color = Color.parseColor("#1E3A8A")
        strokePaint.strokeWidth = 2.6f
        canvas.drawCircle(flagX0 + flagW * 0.5f, 228f + stripeH * 1.5f + chakraDy, 8.5f, strokePaint)

        // Volumetric neem tree on right with gentle 2-degree wind sway
        drawNeemTree(canvas, 1745f, baseY + 10f, 1.15f, timeSec, lighting)
    }

    private fun drawVillageChaupal(canvas: Canvas, w: Float, h: Float, lighting: LightingMode, timeSec: Float) {
        val baseY = h * 0.72f
        // Huge sacred Banyan tree in center
        paint.color = Color.parseColor("#5C3D2E")
        canvas.drawRect(875f, 310f, 1045f, baseY - 20f, paint)
        // Hanging aerial roots
        strokePaint.color = Color.parseColor("#6F4E37")
        strokePaint.strokeWidth = 7f
        for (rx in listOf(730f, 815f, 1110f, 1190f)) {
            val sway = sin(timeSec * 2f + rx) * 6f
            canvas.drawLine(rx, 340f, rx + sway, baseY - 60f, strokePaint)
        }
        // Lush banyan canopy
        paint.color = Color.parseColor("#2D5A27")
        canvas.drawOval(RectF(470f, 95f, 1450f, 415f), paint)
        paint.color = Color.parseColor("#3E7C36")
        canvas.drawCircle(700f, 240f, 160f, paint)
        canvas.drawCircle(1220f, 245f, 165f, paint)
        canvas.drawCircle(960f, 180f, 185f, paint)

        // Raised circular chabootra platform
        paint.color = Color.parseColor("#D9B99B")
        canvas.drawRoundRect(RectF(560f, baseY - 75f, 1360f, baseY + 10f), 18f, 18f, paint)
        paint.color = Color.parseColor("#B58963")
        canvas.drawRect(560f, baseY - 22f, 1360f, baseY + 10f, paint)

        // Mud hut in background left
        drawMudHut(canvas, 120f, baseY - 190f, 340f, 180f)
    }

    private fun drawChaiTapri(canvas: Canvas, w: Float, h: Float, lighting: LightingMode, timeSec: Float) {
        val baseY = h * 0.72f
        // Bamboo-post tea stall shed on left
        paint.color = Color.parseColor("#5C4033")
        canvas.drawRect(150f, 340f, 176f, baseY + 10f, paint)
        canvas.drawRect(780f, 340f, 806f, baseY + 10f, paint)

        // Tin corrugated slanted roof
        val roof = Path().apply {
            moveTo(95f, 350f)
            lineTo(860f, 310f)
            lineTo(845f, 375f)
            lineTo(110f, 400f)
            close()
        }
        paint.color = Color.parseColor("#7D8597")
        canvas.drawPath(roof, paint)

        // Painted wooden signboard "SHARMA CHAI TAPRI"
        paint.color = Color.parseColor("#D9534F")
        canvas.drawRoundRect(RectF(210f, 368f, 745f, 442f), 8f, 8f, paint)
        textPaint.color = Color.parseColor("#FFF3B0")
        textPaint.textSize = 38f
        canvas.drawText("PHULERA CHAI TAPRI", 478f, 418f, textPaint)

        // Tea counter + stove + kettle steam
        paint.color = Color.parseColor("#8D5B4C")
        canvas.drawRect(190f, baseY - 125f, 770f, baseY + 12f, paint)
        paint.color = Color.parseColor("#C9D6DF")
        canvas.drawRoundRect(RectF(420f, baseY - 180f, 515f, baseY - 125f), 14f, 14f, paint)

        // Soft rising translucent chai/jalebi steam puffs
        for (i in 0..4) {
            val cycle = ((timeSec * 0.62f + i * 0.2f) % 1f + 1f) % 1f
            val sx = 468f + sin(timeSec * 2.1f + i * 1.4f) * (10f + cycle * 24f)
            val sy = (baseY - 184f) - cycle * 112f
            val rad = 14f + cycle * 24f
            val alpha = (sin(cycle * kotlin.math.PI).toFloat() * 145f).toInt().coerceIn(0, 150)
            if (alpha > 8) {
                paint.shader = android.graphics.RadialGradient(
                    sx, sy, rad,
                    intArrayOf(Color.argb(alpha, 255, 253, 246), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sx, sy, rad, paint)
                paint.shader = null
            }
        }

        // Long wooden gossip bench on right
        paint.color = Color.parseColor("#7A4E2D")
        canvas.drawRect(1080f, baseY - 75f, 1740f, baseY - 48f, paint)
        canvas.drawRect(1130f, baseY - 48f, 1160f, baseY + 15f, paint)
        canvas.drawRect(1660f, baseY - 48f, 1690f, baseY + 15f, paint)

        // Hanging warm bulb at evening/night
        if (lighting == LightingMode.EVENING || lighting == LightingMode.NIGHT) {
            paint.color = Color.argb(95, 255, 210, 90)
            canvas.drawCircle(478f, 485f, 95f, paint)
            paint.color = Color.parseColor("#FFF59D")
            canvas.drawCircle(478f, 485f, 20f, paint)
        }
    }

    private fun drawKhetFarm(canvas: Canvas, w: Float, h: Float, padX: Float, lighting: LightingMode, timeSec: Float) {
        val baseY = h * 0.68f
        // Lush green-gold mustard (sarson) field bands with 15% horizontal overscan
        paint.color = Color.parseColor("#6A994E")
        canvas.drawRect(-padX, baseY - 85f, w + padX, baseY + 25f, paint)
        // Swaying yellow mustard blossoms across overscan width
        paint.color = Color.parseColor("#F2C94C")
        for (i in -6..48) {
            val fx = i * 46f + sin(timeSec * 2.4f + i) * 5f
            val fy = baseY - 68f + (kotlin.math.abs(i) % 3) * 20f
            canvas.drawCircle(fx, fy, 14f, paint)
        }
        // Tubewell brick shed on left
        paint.color = Color.parseColor("#C06C52")
        canvas.drawRect(155f, baseY - 220f, 415f, baseY - 20f, paint)
        paint.color = Color.parseColor("#5C6B73")
        canvas.drawRect(140f, baseY - 245f, 430f, baseY - 215f, paint)
        // Water pipe pouring
        paint.color = Color.parseColor("#38BDF8")
        canvas.drawRect(415f, baseY - 95f, 480f, baseY - 76f, paint)
        canvas.drawOval(RectF(445f, baseY - 40f, 585f, baseY + 10f), paint)

        // Electric poles receding into distance
        strokePaint.color = Color.parseColor("#4B5563")
        strokePaint.strokeWidth = 10f
        canvas.drawLine(1480f, 270f, 1480f, baseY, strokePaint)
        canvas.drawLine(1430f, 300f, 1530f, 300f, strokePaint)
    }

    private fun drawVillageGali(canvas: Canvas, w: Float, h: Float, padX: Float, lighting: LightingMode) {
        val baseY = h * 0.72f
        // Left & right warm ochre village houses extended into 15% overscan so camera shakes never expose edges
        paint.color = Color.parseColor("#D99F6C")
        canvas.drawRect(-padX, 230f, 520f, baseY + 20f, paint)
        paint.color = Color.parseColor("#C98B5B")
        canvas.drawRect(1380f, 250f, w + padX, baseY + 20f, paint)
        // Blue painted wooden doors
        paint.color = Color.parseColor("#2E6F95")
        canvas.drawRect(140f, 430f, 300f, baseY + 10f, paint)
        canvas.drawRect(1560f, 445f, 1720f, baseY + 10f, paint)
        // Streetlight pole in center-right (great for the Solar Light episode!)
        paint.color = Color.parseColor("#525B66")
        canvas.drawRect(1265f, 195f, 1288f, baseY + 10f, paint)
        canvas.drawRect(1185f, 195f, 1288f, 212f, paint)
        // Solar panel on top
        paint.color = Color.parseColor("#1D3557")
        canvas.drawRect(1210f, 165f, 1320f, 194f, paint)
        // Lamp glow at night/evening
        if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
            paint.color = Color.argb(90, 255, 240, 145)
            val beam = Path().apply {
                moveTo(1185f, 212f)
                lineTo(1235f, 212f)
                lineTo(1360f, baseY + 120f)
                lineTo(1010f, baseY + 120f)
                close()
            }
            canvas.drawPath(beam, paint)
        }
    }

    private fun drawBusStand(canvas: Canvas, w: Float, h: Float, padX: Float, padY: Float, lighting: LightingMode) {
        val baseY = h * 0.72f
        // Concrete highway shelter
        paint.color = Color.parseColor("#C4CBD3")
        canvas.drawRect(360f, 330f, 1420f, baseY, paint)
        paint.color = Color.parseColor("#3D5A80")
        canvas.drawRect(330f, 285f, 1450f, 340f, paint)
        textPaint.color = Color.WHITE
        textPaint.textSize = 42f
        canvas.drawText("PHULERA BUS STAND • NH-28", 890f, 326f, textPaint)
        // Yellow KM milestone
        paint.color = Color.parseColor("#F59E0B")
        canvas.drawRoundRect(RectF(1580f, baseY - 120f, 1710f, baseY + 20f), 32f, 32f, paint)
        paint.color = Color.WHITE
        canvas.drawRect(1580f, baseY - 55f, 1710f, baseY + 20f, paint)
        textPaint.color = Color.BLACK
        textPaint.textSize = 26f
        canvas.drawText("14 KM", 1645f, baseY - 8f, textPaint)
        // Asphalt road stripe extended across full 15% overscan
        paint.color = Color.parseColor("#3A3F47")
        canvas.drawRect(-padX, baseY + 120f, w + padX, h + padY, paint)
    }

    private fun drawOldCourtyard(canvas: Canvas, w: Float, h: Float, lighting: LightingMode) {
        val baseY = h * 0.72f
        // Warm terracotta walls with arches
        paint.color = Color.parseColor("#D69E72")
        canvas.drawRect(140f, 270f, 1780f, baseY, paint)
        paint.color = Color.parseColor("#8D5B4C")
        for (ax in listOf(310f, 790f, 1270f)) {
            canvas.drawRoundRect(RectF(ax, 380f, ax + 290f, baseY), 140f, 140f, paint)
        }
        // Decorative hanging marigold toran
        paint.color = Color.parseColor("#FF9F1C")
        for (i in 0..22) {
            val tx = 200f + i * 70f
            val ty = 295f + sin(i * 0.8f) * 20f
            canvas.drawCircle(tx, ty, 15f, paint)
        }
    }

    private fun drawPoliceThana(canvas: Canvas, w: Float, h: Float, lighting: LightingMode) {
        val baseY = h * 0.71f
        // 3D Extruded Right-Side Depth Wall
        extrudePath.reset()
        extrudePath.moveTo(1650f, 270f)
        extrudePath.lineTo(1696f, 254f)
        extrudePath.lineTo(1696f, baseY - 12f)
        extrudePath.lineTo(1650f, baseY)
        extrudePath.close()
        paint.color = Color.parseColor("#C4BBA2")
        canvas.drawPath(extrudePath, paint)

        // Khaki-cream police station facade + cornice bevel
        paint.color = Color.parseColor("#E6DEC8")
        canvas.drawRect(270f, 270f, 1650f, baseY, paint)
        paint.color = Color.parseColor("#9E4738")
        canvas.drawRect(255f, 245f, 1665f, 275f, paint)
        paint.color = Color.parseColor("#C86452")
        canvas.drawRect(255f, 245f, 1665f, 253f, paint)

        // Red & Navy Police Signboard with bevel shadow
        paint.color = Color.argb(65, 0, 0, 0)
        canvas.drawRect(516f, 301f, 1416f, 421f, paint)
        paint.color = Color.parseColor("#B91C1C")
        canvas.drawRect(510f, 295f, 1410f, 355f, paint)
        paint.color = Color.parseColor("#1E3A8A")
        canvas.drawRect(510f, 355f, 1410f, 415f, paint)
        textPaint.color = Color.WHITE
        textPaint.textSize = 42f
        canvas.drawText("POLICE THANA • PHULERA", 960f, 342f, textPaint)
        textPaint.textSize = 26f
        canvas.drawText("SURAKSHA AUR SEVA", 960f, 394f, textPaint)
        // Station wooden gate + entrance step
        paint.color = Color.parseColor("#3D281D")
        canvas.drawRect(845f, 445f, 1075f, baseY, paint)
        paint.color = Color.parseColor("#5C4033")
        canvas.drawRect(855f, 455f, 1065f, baseY, paint)
        paint.color = Color.parseColor("#B0A798")
        canvas.drawRect(820f, baseY - 14f, 1100f, baseY + 10f, paint)
    }

    /**
     * Village ATM Cabin with Glass Door, Wall-Mounted Split AC (animated cool breeze wisps),
     * Glowing ATM Dispenser Terminal, Bank Signboard & Tiled Interior Floor (full 15% overscan).
     */
    private fun drawAtmCabin(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        padY: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val floorY = h * 0.72f

        // Clean cool-white interior cabin walls extending across overscan
        val wallColor = if (lighting == LightingMode.NIGHT) Color.parseColor("#CBD5E1") else Color.parseColor("#E6F0F7")
        paint.color = wallColor
        canvas.drawRect(-padX, -padY, w + padX, floorY, paint)

        // Deep bank-blue upper header fascia stripe
        paint.color = Color.parseColor("#0F3D6E")
        canvas.drawRect(-padX, -padY, w + padX, 175f, paint)
        paint.color = Color.parseColor("#14B8A6")
        canvas.drawRect(-padX, 165f, w + padX, 182f, paint)

        textPaint.color = Color.WHITE
        textPaint.textSize = 44f
        canvas.drawText("GRAMIN BANK ATM • 24x7 AC CABIN", 960f, 122f, textPaint)

        // Tiled ceramic floor with subtle perspective grid lines
        paint.color = Color.parseColor("#B8C7D6")
        canvas.drawRect(-padX, floorY, w + padX, h + padY, paint)
        strokePaint.color = Color.argb(90, 71, 85, 105)
        strokePaint.strokeWidth = 3f
        for (tx in -2..12) {
            val x = tx * 180f
            canvas.drawLine(x, floorY, x - 90f, h + padY, strokePaint)
        }
        canvas.drawLine(-padX, floorY + 85f, w + padX, floorY + 85f, strokePaint)
        canvas.drawLine(-padX, floorY + 195f, w + padX, floorY + 195f, strokePaint)

        // Left-side Frosted Glass Entry Door (shows daylight/night sky tint outside)
        paint.color = Color.parseColor("#475569")
        canvas.drawRoundRect(RectF(82f, 225f, 445f, floorY + 8f), 8f, 8f, paint)
        paint.color = when (lighting) {
            LightingMode.NIGHT -> Color.argb(190, 20, 32, 68)
            LightingMode.EVENING -> Color.argb(175, 240, 168, 120)
            LightingMode.RAIN -> Color.argb(180, 110, 134, 152)
            LightingMode.DAY -> Color.argb(175, 174, 218, 242)
        }
        canvas.drawRect(102f, 246f, 425f, floorY - 6f, paint)
        // Frosted bank band & steel vertical pull handle
        paint.color = Color.argb(135, 255, 255, 255)
        canvas.drawRect(102f, 440f, 425f, 520f, paint)
        textPaint.color = Color.parseColor("#0F3D6E")
        textPaint.textSize = 26f
        canvas.drawText("PUSH / खींचें", 264f, 490f, textPaint)
        paint.color = Color.parseColor("#CBD5E1")
        canvas.drawRoundRect(RectF(376f, 425f, 396f, 565f), 8f, 8f, paint)

        // Center-Right Glowing ATM Machine Terminal (cleanly framed, center stays clear for characters)
        val atmL = 810f
        val atmR = 1145f
        paint.color = Color.parseColor("#1E3A5F")
        canvas.drawRoundRect(RectF(atmL, 260f, atmR, floorY + 6f), 14f, 14f, paint)
        paint.color = Color.parseColor("#334155")
        canvas.drawRoundRect(RectF(atmL + 20f, 285f, atmR - 20f, floorY - 40f), 10f, 10f, paint)
        // ATM glowing screen
        paint.color = Color.parseColor("#38BDF8")
        canvas.drawRoundRect(RectF(atmL + 42f, 315f, atmR - 42f, 455f), 8f, 8f, paint)
        textPaint.color = Color.parseColor("#0B2545")
        textPaint.textSize = 22f
        canvas.drawText("WELCOME • ATM", (atmL + atmR) * 0.5f, 375f, textPaint)
        textPaint.textSize = 18f
        canvas.drawText("INSERT CARD", (atmL + atmR) * 0.5f, 412f, textPaint)
        // Metallic keypad + cash dispenser slot
        paint.color = Color.parseColor("#94A3B8")
        canvas.drawRoundRect(RectF(atmL + 60f, 480f, atmR - 110f, 545f), 6f, 6f, paint)
        paint.color = Color.parseColor("#0F172A")
        canvas.drawRoundRect(RectF(atmL + 55f, 575f, atmR - 55f, 608f), 6f, 6f, paint)
        // Green blinking card slot indicator LED
        val cardLedOn = sin(timeSec * 5.2f) > -0.2f
        paint.color = if (cardLedOn) Color.parseColor("#22C55E") else Color.parseColor("#14532D")
        canvas.drawRoundRect(RectF(atmR - 95f, 495f, atmR - 45f, 512f), 4f, 4f, paint)

        // Wall-Mounted Split AC Unit on Upper Right Wall + Cool Air Breeze Wisps!
        val acL = 1320f
        val acT = 215f
        val acR = 1755f
        val acB = 312f
        paint.color = Color.parseColor("#F8FAFC")
        canvas.drawRoundRect(RectF(acL, acT, acR, acB), 16f, 16f, paint)
        strokePaint.color = Color.parseColor("#94A3B8")
        strokePaint.strokeWidth = 4f
        canvas.drawRoundRect(RectF(acL, acT, acR, acB), 16f, 16f, strokePaint)
        // Vent louver + green power LED + digital "16°C" readout
        paint.color = Color.parseColor("#334155")
        canvas.drawRoundRect(RectF(acL + 22f, acB - 24f, acR - 22f, acB - 8f), 4f, 4f, paint)
        paint.color = Color.parseColor("#22C55E")
        canvas.drawCircle(acR - 36f, acT + 28f, 6f, paint)
        textPaint.color = Color.parseColor("#0EA5E9")
        textPaint.textSize = 22f
        canvas.drawText("16°C", acR - 86f, acT + 36f, textPaint)

        // Animated Cool AC Air Wisps drifting gently downward
        strokePaint.color = Color.argb(120, 125, 211, 252)
        strokePaint.strokeWidth = 4.5f
        for (i in 0..3) {
            val baseX = acL + 75f + i * 95f
            val drift = ((timeSec * 65f + i * 32f) % 120f)
            val sway = sin(timeSec * 3.8f + i) * 14f
            val wisp = Path().apply {
                moveTo(baseX, acB + 8f + drift * 0.45f)
                quadTo(baseX + sway, acB + 55f + drift * 0.65f, baseX - sway * 0.6f, acB + 95f + drift * 0.85f)
            }
            canvas.drawPath(wisp, strokePaint)
        }
    }

    private fun drawSchoolClassroom(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        padY: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val floorY = h * 0.72f
        // Warm cream classroom wall & lower green-teal dado band
        paint.color = Color.parseColor("#F5EBD6")
        canvas.drawRect(-padX, -padY, w + padX, floorY, paint)
        paint.color = Color.parseColor("#7FA99B")
        canvas.drawRect(-padX, floorY - 190f, w + padX, floorY, paint)
        // Concrete floor
        paint.color = Color.parseColor("#B8AA96")
        canvas.drawRect(-padX, floorY, w + padX, h + padY, paint)

        // Left & Right barred windows looking outside
        for (wx in listOf(125f, 1545f)) {
            paint.color = Color.parseColor("#5C4033")
            canvas.drawRoundRect(RectF(wx, 200f, wx + 240f, 470f), 8f, 8f, paint)
            paint.color = when (lighting) {
                LightingMode.NIGHT -> Color.parseColor("#1D264F")
                LightingMode.EVENING -> Color.parseColor("#FF9E5E")
                LightingMode.RAIN -> Color.parseColor("#64748B")
                LightingMode.DAY -> Color.parseColor("#7DD3FC")
            }
            canvas.drawRect(wx + 18f, 218f, wx + 222f, 452f, paint)
            strokePaint.color = Color.parseColor("#3E2723")
            strokePaint.strokeWidth = 6f
            canvas.drawLine(wx + 90f, 218f, wx + 90f, 452f, strokePaint)
            canvas.drawLine(wx + 150f, 218f, wx + 150f, 452f, strokePaint)
        }

        // Classic Green Chalk Blackboard centered high
        paint.color = Color.parseColor("#7C4D2B")
        canvas.drawRoundRect(RectF(475f, 155f, 1445f, 520f), 12f, 12f, paint)
        paint.color = Color.parseColor("#1E4631")
        canvas.drawRoundRect(RectF(498f, 178f, 1422f, 496f), 6f, 6f, paint)
        textPaint.color = Color.parseColor("#FFFDF2")
        textPaint.textSize = 44f
        canvas.drawText("GRAM VIDYALAYA • क ख ग", 960f, 265f, textPaint)
        textPaint.color = Color.parseColor("#FDE68A")
        textPaint.textSize = 30f
        canvas.drawText("2 + 2 = 4   |   A B C D", 960f, 342f, textPaint)
        textPaint.color = Color.parseColor("#A7F3D0")
        textPaint.textSize = 24f
        canvas.drawText("SHiksha Hi Shakti Hai", 960f, 412f, textPaint)

        // Educational chart poster on left of board
        paint.color = Color.parseColor("#FFFBEB")
        canvas.drawRect(130f, 515f, 330f, 675f, paint)
        paint.color = Color.parseColor("#16A34A")
        canvas.drawRect(150f, 540f, 310f, 575f, paint)
        textPaint.color = Color.parseColor("#1E293B")
        textPaint.textSize = 20f
        canvas.drawText("BHARAT CHART", 230f, 625f, textPaint)

        // Wooden student bench silhouette right-edge (center remains completely clear)
        paint.color = Color.parseColor("#8D5B4C")
        canvas.drawRoundRect(RectF(1460f, floorY - 82f, 1805f, floorY - 58f), 6f, 6f, paint)
        canvas.drawRect(1490f, floorY - 58f, 1515f, floorY + 15f, paint)
        canvas.drawRect(1750f, floorY - 58f, 1775f, floorY + 15f, paint)
    }

    private fun drawPrimaryHealthCenter(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        padY: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val floorY = h * 0.72f
        // Clean clinical mint-white walls & floor
        paint.color = Color.parseColor("#ECFDF5")
        canvas.drawRect(-padX, -padY, w + padX, floorY, paint)
        paint.color = Color.parseColor("#0F766E")
        canvas.drawRect(-padX, -padY, w + padX, 155f, paint)
        paint.color = Color.parseColor("#CBD5E1")
        canvas.drawRect(-padX, floorY, w + padX, h + padY, paint)

        // PHC Signboard + Red Medical Cross
        paint.color = Color.WHITE
        canvas.drawCircle(245f, 82f, 46f, paint)
        paint.color = Color.parseColor("#DC2626")
        canvas.drawRect(233f, 50f, 257f, 114f, paint)
        canvas.drawRect(213f, 70f, 277f, 94f, paint)
        textPaint.color = Color.WHITE
        textPaint.textSize = 40f
        canvas.drawText("PRIMARY HEALTH CENTER • PHC", 980f, 95f, textPaint)

        // Glass Medicine Cabinet on Left Wall
        paint.color = Color.parseColor("#0EA5E9")
        canvas.drawRoundRect(RectF(110f, 225f, 430f, floorY - 25f), 12f, 12f, paint)
        paint.color = Color.parseColor("#E0F2FE")
        canvas.drawRect(130f, 248f, 410f, 505f, paint)
        // Medicine bottles & box rows
        val bottleColors = listOf("#EF4444", "#22C55E", "#F59E0B", "#3B82F6")
        for (row in 0..1) {
            val shelfY = 340f + row * 120f
            paint.color = Color.parseColor("#0284C7")
            canvas.drawRect(130f, shelfY, 410f, shelfY + 10f, paint)
            bottleColors.forEachIndexed { idx, hex ->
                paint.color = Color.parseColor(hex)
                canvas.drawRoundRect(RectF(155f + idx * 60f, shelfY - 52f, 192f + idx * 60f, shelfY), 6f, 6f, paint)
            }
        }

        // Teal Examination Curtain / Bed on Right
        paint.color = Color.parseColor("#99F6E4")
        canvas.drawRoundRect(RectF(1430f, 265f, 1795f, floorY - 12f), 14f, 14f, paint)
        paint.color = Color.parseColor("#14B8A6")
        canvas.drawRect(1430f, 255f, 1795f, 278f, paint)
        // Center pulse monitor / health poster
        paint.color = Color.WHITE
        canvas.drawRoundRect(RectF(660f, 220f, 1260f, 415f), 14f, 14f, paint)
        strokePaint.color = Color.parseColor("#0F766E")
        strokePaint.strokeWidth = 4f
        canvas.drawRoundRect(RectF(660f, 220f, 1260f, 415f), 14f, 14f, strokePaint)
        textPaint.color = Color.parseColor("#0F766E")
        textPaint.textSize = 30f
        canvas.drawText("SWASTHYA KENDRA • FREE CHECKUP", 960f, 282f, textPaint)
        // Animated ECG heartbeat trace
        strokePaint.color = Color.parseColor("#EF4444")
        strokePaint.strokeWidth = 5f
        val pulseShift = (timeSec * 90f) % 140f
        val ecg = Path().apply {
            moveTo(710f, 355f)
            lineTo(820f + pulseShift * 0.4f, 355f)
            lineTo(845f + pulseShift * 0.4f, 310f)
            lineTo(870f + pulseShift * 0.4f, 390f)
            lineTo(895f + pulseShift * 0.4f, 355f)
            lineTo(1210f, 355f)
        }
        canvas.drawPath(ecg, strokePaint)
    }

    private fun drawVillageMela(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val baseY = h * 0.72f
        // Slow rotating Village Mela Ferris Wheel (झूला) on distant horizon
        val wheelCx = 960f
        val wheelCy = 355f
        val wheelR = 235f
        strokePaint.color = Color.parseColor("#9A3412")
        strokePaint.strokeWidth = 10f
        canvas.drawLine(wheelCx, wheelCy, wheelCx - 140f, baseY, strokePaint)
        canvas.drawLine(wheelCx, wheelCy, wheelCx + 140f, baseY, strokePaint)
        strokePaint.color = Color.parseColor("#F59E0B")
        strokePaint.strokeWidth = 7f
        canvas.drawCircle(wheelCx, wheelCy, wheelR, strokePaint)
        canvas.drawCircle(wheelCx, wheelCy, wheelR * 0.55f, strokePaint)

        val rot = timeSec * 0.45f
        val cabinColors = listOf("#EF4444", "#3B82F6", "#10B981", "#F59E0B", "#EC4899", "#8B5CF6")
        for (i in 0 until 8) {
            val ang = rot + (i * Math.PI.toFloat() * 2f / 8f)
            val gx = wheelCx + cos(ang) * wheelR
            val gy = wheelCy + sin(ang) * wheelR
            strokePaint.color = Color.parseColor("#FDE68A")
            strokePaint.strokeWidth = 3f
            canvas.drawLine(wheelCx, wheelCy, gx, gy, strokePaint)
            paint.color = Color.parseColor(cabinColors[i % cabinColors.size])
            canvas.drawRoundRect(RectF(gx - 22f, gy - 12f, gx + 22f, gy + 24f), 8f, 8f, paint)
        }

        // Colorful Mela Tent Stalls on Left & Right
        for ((sx, label, topColor) in listOf(
            Triple(110f, "CHAAT STALL", "#DC2626"),
            Triple(1470f, "KHILONA MELA", "#7C3AED")
        )) {
            paint.color = Color.parseColor("#FFFBEB")
            canvas.drawRect(sx + 18f, baseY - 210f, sx + 322f, baseY, paint)
            paint.color = Color.parseColor(topColor)
            val awning = Path().apply {
                moveTo(sx, baseY - 200f)
                lineTo(sx + 170f, baseY - 290f)
                lineTo(sx + 340f, baseY - 200f)
                close()
            }
            canvas.drawPath(awning, paint)
            textPaint.color = Color.WHITE
            textPaint.textSize = 26f
            canvas.drawText(label, sx + 170f, baseY - 218f, textPaint)
        }

        // Festive Bunting Flags Across Overscan
        val flagColors = listOf("#EF4444", "#FACC15", "#22C55E", "#0EA5E9", "#EC4899")
        for (i in -3..22) {
            val fx = i * 95f
            val fy = 115f + sin(i * 0.6f + timeSec * 1.5f) * 18f
            paint.color = Color.parseColor(flagColors[kotlin.math.abs(i) % flagColors.size])
            val tri = Path().apply {
                moveTo(fx, fy)
                lineTo(fx + 52f, fy)
                lineTo(fx + 26f, fy + 58f)
                close()
            }
            canvas.drawPath(tri, paint)
        }
    }

    private fun drawWeddingMandap(
        canvas: Canvas,
        w: Float,
        h: Float,
        padX: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val baseY = h * 0.72f
        // Red & Gold Decorative Shaadi Tent Backdrop Curtain
        paint.color = Color.parseColor("#881337")
        canvas.drawRoundRect(RectF(210f, 165f, 1710f, baseY), 22f, 22f, paint)
        paint.color = Color.parseColor("#F59E0B")
        canvas.drawRoundRect(RectF(230f, 185f, 1690f, 255f), 14f, 14f, paint)
        textPaint.color = Color.parseColor("#450A0A")
        textPaint.textSize = 36f
        canvas.drawText("SHUBH VIVAH MANDAP", 960f, 232f, textPaint)

        // Four Carved Golden Pillars Wrapped in Marigold Garlands
        for (px in listOf(270f, 520f, 1365f, 1615f)) {
            paint.color = Color.parseColor("#D97706")
            canvas.drawRect(px, 240f, px + 44f, baseY, paint)
            paint.color = Color.parseColor("#FF9F1C")
            for (gy in 265..740 step 34) {
                canvas.drawCircle(px + 22f, gy.toFloat(), 15f, paint)
            }
        }

        // Hanging Marigold & Jasmine Toran Festoons
        for (i in 0..24) {
            val tx = 240f + i * 60f
            val ty = 278f + sin(i * 0.7f) * 28f
            paint.color = if (i % 2 == 0) Color.parseColor("#F97316") else Color.parseColor("#FACC15")
            canvas.drawCircle(tx, ty, 17f, paint)
        }

        // Raised Red Velvet Ceremonial Stage Carpet
        paint.color = Color.parseColor("#B91C1C")
        canvas.drawRoundRect(RectF(560f, baseY - 38f, 1360f, baseY + 18f), 12f, 12f, paint)
        paint.color = Color.parseColor("#FBBF24")
        canvas.drawRect(560f, baseY + 8f, 1360f, baseY + 18f, paint)

        // Subtle warm flickering mandap fairy glow
        val glow = (0.65f + 0.35f * sin(timeSec * 4.2f))
        paint.color = Color.argb((glow * 95).toInt(), 253, 224, 71)
        canvas.drawCircle(960f, 255f, 190f, paint)
    }

    private fun drawMudHut(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        paint.color = Color.parseColor("#A87A50")
        canvas.drawRect(x + w - 25f, y + 60f, x + w, y + h, paint)
        paint.color = Color.parseColor("#C99A6B")
        canvas.drawRect(x + 25f, y + 60f, x + w - 25f, y + h, paint)
        val thatch = Path().apply {
            moveTo(x - 10f, y + 72f)
            lineTo(x + w * 0.5f, y)
            lineTo(x + w + 10f, y + 72f)
            close()
        }
        paint.color = Color.parseColor("#8B6F47")
        canvas.drawPath(thatch, paint)
        paint.color = Color.parseColor("#5C3D2E")
        canvas.drawRect(x + w * 0.4f, y + 105f, x + w * 0.62f, y + h, paint)
    }

    private fun drawNeemTree(
        canvas: Canvas,
        cx: Float,
        baseY: Float,
        scale: Float,
        timeSec: Float = 0f,
        lighting: LightingMode = LightingMode.DAY
    ) {
        val isEvening = lighting == LightingMode.EVENING
        val shadowShiftX = if (isEvening) -48f * scale else 0f
        val shadowRx = (if (isEvening) 152f else 105f) * scale
        paint.color = Color.argb(if (lighting == LightingMode.NIGHT) 45 else 68, 0, 0, 0)
        canvas.drawOval(RectF(cx + shadowShiftX - shadowRx, baseY - 16f * scale, cx + shadowShiftX + shadowRx, baseY + 18f * scale), paint)
        canvas.save()
        canvas.translate(cx, baseY)
        val swayDeg = sin(timeSec * 1.35f + cx * 0.01f) * 2.0f
        canvas.rotate(swayDeg)
        paint.shader = LinearGradient(-24f * scale, -260f * scale, 24f * scale, 0f, Color.parseColor("#6D4C3D"), Color.parseColor("#3F2A20"), Shader.TileMode.CLAMP)
        canvas.drawRect(-24f * scale, -260f * scale, 24f * scale, 0f, paint)
        paint.shader = null
        paint.color = Color.parseColor("#245926")
        canvas.drawCircle(0f, -310f * scale, 125f * scale, paint)
        paint.color = Color.parseColor("#3E8E41")
        canvas.drawCircle(-70f * scale, -265f * scale, 90f * scale, paint)
        canvas.drawCircle(68f * scale, -270f * scale, 92f * scale, paint)
        paint.color = Color.argb(46, 220, 255, 190)
        canvas.drawCircle(-25f * scale, -345f * scale, 64f * scale, paint)
        canvas.restore()
    }

    fun drawWeatherOverlay(canvas: Canvas, effect: String, lighting: LightingMode, timeSec: Float) {
        val activeEffect = if (lighting == LightingMode.RAIN && effect == "none") "rain" else effect.lowercase()
        when (activeEffect) {
            "rain" -> {
                strokePaint.color = Color.argb(145, 200, 232, 255)
                strokePaint.strokeWidth = 4f
                for (i in 0 until 70) {
                    val rx = ((i * 173f + timeSec * 420f) % 2100f) - 100f
                    val ry = ((i * 97f + timeSec * 1250f) % 1200f) - 80f
                    canvas.drawLine(rx, ry, rx - 22f, ry + 58f, strokePaint)
                }
            }
            "fireflies" -> {
                if (lighting != LightingMode.DAY) {
                    for (i in 0 until 24) {
                        val fx = ((i * 199f + sin(timeSec * 1.1f + i) * 75f) % 1840f) + 40f
                        val fy = 260f + ((i * 131f + cos(timeSec * 0.9f + i * 2) * 55f) % 620f)
                        val pulse = 0.45f + 0.55f * sin(timeSec * 4.5f + i)
                        paint.color = Color.argb((pulse * 110).toInt(), 255, 238, 102)
                        canvas.drawCircle(fx, fy, 20f * pulse, paint)
                        paint.color = Color.argb((pulse * 255).toInt(), 255, 250, 180)
                        canvas.drawCircle(fx, fy, 6f, paint)
                    }
                }
            }
            "dust" -> {
                paint.color = Color.argb(75, 255, 232, 182)
                for (i in 0 until 26) {
                    val dx = ((i * 211f + timeSec * 38f) % 1920f)
                    val dy = 200f + ((i * 103f + sin(timeSec + i) * 30f) % 720f)
                    canvas.drawCircle(dx, dy, 4f + (i % 4) * 2.5f, paint)
                }
            }
        }
    }
}
