package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.CustomAssetRepository
import com.example.model.BlockingMode
import com.example.model.CameraCue
import com.example.model.CinemaCameraAngle
import com.example.model.ComedyScene
import com.example.model.DialogueLine
import com.example.model.EditableStageProp
import com.example.model.LightingMode
import com.example.model.SceneCameraOverride
import com.example.model.StoryInteraction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pre-Loaded 3D Phulera Village Engine (`Village3DEngine`).
 *
 * Self-contained procedural 3D low-poly geometry & perspective camera engine running natively
 * on Android Hardware/Software `Canvas` (zero external .glb/.gltf downloads, zero WebGL context loss,
 * zero CORS, works 100% offline in both Live Preview and 24fps CFR 1080p MP4 Export).
 *
 * Pre-loads:
 *  - Procedural 3D stylized village zones (`panchayat_bhawan`, `village_chaupal`, `chai_tapri`,
 *    `khet_farm`, `village_gali`, `wedding_mandap`, `police_thana`, `atm_cabin`, `bus_stand`,
 *    `school_classroom`, `primary_health_center`, `village_mela`, `old_courtyard`)
 *  - Dynamic sky dome, sun/moon orb, distant 3D hills, perspective village ground & directional shadows
 *  - 20+ pre-loaded 3D stage objects & story props (`vip_chair`, `broken_chair`, `office_desk`,
 *    `biometric_machine`, `loudspeaker_pole`, `dj_loudspeaker`, `charpai`, `jalebi_stall`,
 *    `bicycle`, `tractor`, `cow`, `village_dog`, `monkey`, `handpump`, `water_tank`, `solar_panel`,
 *    `wedding_lights`, `election_banner`, `crow_flock`, `transformer_sparks`, plus extras)
 *  - Smoothly driven 3D PerspectiveCamera linked to `CameraCue` (`wide_2shot`,
 *    `medium_closeup_speaker`, `reaction_closeup_listener`, `deadpan_zoom_in`,
 *    `whip_pan_reaction`, `comic_shake`, `awkward_freeze_bw`).
 */
object Village3DEngine {

    internal data class Vec3(val x: Float, val y: Float, val z: Float) {
        operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
        operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    }

    internal data class Cam3D(
        val pos: Vec3,
        val right: Vec3,
        val up: Vec3,
        val forward: Vec3,
        val focalLenPx: Float,
        val centerX: Float,
        val centerY: Float,
        val rollDeg: Float
    )

    data class BillboardProjection(
        val footX: Float,
        val footY: Float,
        val scale: Float,
        val depth: Float,
        val visible: Boolean
    )

    data class ProjectedPropHitBox(
        val propId: String,
        val propType: String,
        val label: String,
        val screenX: Float,
        val screenY: Float,
        val hitRadius: Float,
        val worldX: Float,
        val worldZ: Float,
        val scale: Float
    )

    /**
     * Lightweight camera projection handle returned by [render3DVillageScene] so 2D articulated
     * characters can be cylindrically billboarded straight onto the 3D village floor with accurate
     * perspective scaling, ground-anchored shadows, and back-to-front depth sorting.
     */
    class ProjectedCameraHandle internal constructor(
        private val cam: Cam3D,
        val angle: CinemaCameraAngle,
        val rollDeg: Float,
        val centerX: Float,
        val centerY: Float,
        val droneProgress01: Float,
        val propHitBoxes: List<ProjectedPropHitBox> = emptyList()
    ) {
        fun projectCharacterBillboard(
            worldX: Float,
            worldZ: Float,
            worldHeightUnits: Float = CentralDirectorEngine.CHARACTER_BASE_WORLD_HEIGHT,
            baseCharacterHeightPx: Float = 246f,
            worldY: Float = 0f
        ): BillboardProjection {
            val foot = projectPointWithDepth(cam, Vec3(worldX, worldY, worldZ))
                ?: return BillboardProjection(centerX, centerY, 1f, 999f, visible = false)
            val vz = foot.third
            if (vz < 0.85f) {
                return BillboardProjection(foot.first, foot.second, 1f, vz, visible = false)
            }
            val projectedH = (worldHeightUnits * cam.focalLenPx / vz).coerceAtLeast(18f)
            val scale = (projectedH / baseCharacterHeightPx).coerceIn(0.22f, 2.35f)
            return BillboardProjection(
                footX = foot.first,
                footY = foot.second,
                scale = scale,
                depth = vz,
                visible = true
            )
        }

        /**
         * Raycasts a 2D screen/logical canvas point onto the 3D village ground plane (`y = 0`),
         * returning clamped `(worldX, worldZ)` coordinates for Interactive Scene Editor drag-to-move.
         */
        fun unprojectGroundXZ(logicalX: Float, logicalY: Float): Pair<Float, Float>? {
            val ndcX = (logicalX - cam.centerX) / cam.focalLenPx.coerceAtLeast(1f)
            val ndcY = (cam.centerY - logicalY) / cam.focalLenPx.coerceAtLeast(1f)
            val dir = cam.forward + (cam.right * ndcX) + (cam.up * ndcY)
            if (abs(dir.y) < 1e-4f) return null
            val t = -cam.pos.y / dir.y
            if (t <= 0.1f || t > 180f) return null
            val hitX = cam.pos.x + dir.x * t
            val hitZ = cam.pos.z + dir.z * t
            return CentralDirectorEngine.clampWorldXZ(hitX, hitZ)
        }
    }

    private sealed interface DepthItem {
        val avgDepth: Float
    }

    private data class ProjectedTriOrQuad(
        override val avgDepth: Float,
        val sx: FloatArray,
        val sy: FloatArray,
        val count: Int,
        val fillColor: Int,
        val strokeColor: Int,
        val strokeWidth: Float = 0.8f,
        val isShadow: Boolean = false,
        val material: SurfaceMaterial = SurfaceMaterial.NONE
    ) : DepthItem

    private data class ProjectedWire(
        val depth: Float,
        val ptsX: FloatArray,
        val ptsY: FloatArray,
        val color: Int,
        val strokeWidth: Float
    )

    private data class ProjectedSphere(
        override val avgDepth: Float,
        val cx: Float,
        val cy: Float,
        val rx: Float,
        val ry: Float,
        val litColor: Int,
        val midColor: Int,
        val shadeColor: Int,
        val outlineColor: Int,
        val lightOffX: Float,
        val lightOffY: Float,
        val isSoftShadow: Boolean = false
    ) : DepthItem

    private data class ProjectedTextBoard(
        val depth: Float,
        val leftX: Float,
        val rightX: Float,
        val leftY: Float,
        val rightY: Float,
        val topY: Float,
        val bottomY: Float,
        val text: String,
        val textColor: Int,
        val maxFontPx: Float,
        val tiltDeg: Float = 0f,
        val foreshortenX: Float = 1f
    )

    private data class ProjectedLightHalo(
        val depth: Float,
        val sx: Float,
        val sy: Float,
        val radius: Float,
        val color: Int
    )

    private data class ProjectedSoundWave(
        val sx: Float,
        val sy: Float,
        val baseRadius: Float,
        val color: Int
    )

    private class FrameBuffer {
        val items = ArrayList<DepthItem>(1280)
        val boards = ArrayList<ProjectedTextBoard>(12)
        val halos = ArrayList<ProjectedLightHalo>(32)
        val soundWaves = ArrayList<ProjectedSoundWave>(8)
        val wires = ArrayList<ProjectedWire>(18)
        var fogColor: Int = Color.parseColor("#D8ECFA")
        var fogDensity: Float = 0.022f
        var activeLighting: LightingMode = LightingMode.DAY

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val texPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            isFilterBitmap = true
        }
        val shaderMatrix = Matrix()
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val sharedPath = Path()
        val ovalRect = RectF()

        fun clear() {
            items.clear()
            boards.clear()
            halos.clear()
            soundWaves.clear()
            wires.clear()
            fillPaint.shader = null
            fillPaint.alpha = 255
            texPaint.shader = null
            texPaint.alpha = 255
            strokePaint.shader = null
            strokePaint.alpha = 255
            textPaint.alpha = 255
        }

        fun trimAndDispose() {
            clear()
            items.trimToSize()
            boards.trimToSize()
            halos.trimToSize()
            soundWaves.trimToSize()
            wires.trimToSize()
        }
    }

    /**
     * Auto-disposes transient 3D projection buffers when switching `scene_id` so Android RAM
     * stays flat across long 10-minute episodes and 14,400-frame exports.
     */
    fun disposeTransientSceneBuffers() {
        frameBufferLocal.get()?.trimAndDispose()
    }

    private val frameBufferLocal = ThreadLocal.withInitial { FrameBuffer() }

    private val fillPaint: Paint get() = frameBufferLocal.get()!!.fillPaint
    private val strokePaint: Paint get() = frameBufferLocal.get()!!.strokePaint
    private val textPaint: Paint get() = frameBufferLocal.get()!!.textPaint
    private val sharedPath: Path get() = frameBufferLocal.get()!!.sharedPath
    private val ovalRect: RectF get() = frameBufferLocal.get()!!.ovalRect

    private val PRELOADED_3D_OBJECT_IDS = setOf(
        "vip_chair", "broken_chair", "office_desk", "biometric_machine",
        "loudspeaker_pole", "dj_loudspeaker", "charpai", "jalebi_stall",
        "bicycle", "tractor", "cow", "village_dog", "monkey", "handpump",
        "water_tank", "solar_panel", "wedding_lights", "election_banner",
        "crow_flock", "transformer_sparks",
        // Seamless aliases & bonus pre-loaded 3D items + Hero micro-detail props
        "tea_kettle", "samosa_plate", "bolero_jeep", "auto_rickshaw",
        "buffalo", "goat", "generator", "atm_machine", "flying_drone", "falling_petals",
        "wifi_router", "cctv_camera", "water_bucket"
    )

    fun handlesStageObjectId(rawId: String): Boolean {
        val norm = normalizeToken(rawId)
        if (norm in PRELOADED_3D_OBJECT_IDS) return true
        val matched = StoryPropEngine.StageStoryElement.entries.firstOrNull { it.matches(norm) } ?: return false
        return matched.explicitId in PRELOADED_3D_OBJECT_IDS
    }

    private fun normalizeToken(raw: String): String {
        val clean = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
        return when (clean) {
            "cycle", "desi_cycle" -> "bicycle"
            "bandar", "roof_monkey", "monkey_on_tree" -> "monkey"
            "dog", "kutta" -> "village_dog"
            "gaay", "gai", "atm_cow", "cow_in_cabin" -> "cow"
            "cot", "khatiya" -> "charpai"
            "speaker_pole", "horn_pole" -> "loudspeaker_pole"
            "dj", "loudspeaker_tower", "dj_tower" -> "dj_loudspeaker"
            "fairy_lights", "jhalar", "wedding_light" -> "wedding_lights"
            "banner", "chunav_banner" -> "election_banner"
            "crow", "crows", "kauwa" -> "crow_flock"
            "transformer", "sparks" -> "transformer_sparks"
            "paani_tanki", "water_tower" -> "water_tank"
            "pump", "chapakal" -> "handpump"
            "solar" -> "solar_panel"
            "jalebi", "halwai_stall", "chai_tapri", "tea_stall", "chai_stall" -> "jalebi_stall"
            "drone" -> "flying_drone"
            "petals", "rose_petals", "flower_petals" -> "falling_petals"
            "genset" -> "generator"
            "atm_kiosk", "atm_unit" -> "atm_machine"
            "bolero", "jeep", "suv" -> "bolero_jeep"
            "auto", "rickshaw", "tempu" -> "auto_rickshaw"
            "bhains", "village_buffalo" -> "buffalo"
            "bakri", "village_goat" -> "goat"
            "kettle", "chai_kettle" -> "tea_kettle"
            "samosa", "samosas" -> "samosa_plate"
            "thumb_scanner", "biometric", "biometric_scanner", "biometric_stand" -> "biometric_machine"
            "desk", "panchayat_desk", "table", "office_table" -> "office_desk"
            "chair", "pradhan_chair", "revolving_chair" -> "vip_chair"
            "snapped_chair", "damaged_chair" -> "broken_chair"
            "router", "wifi", "jio_router" -> "wifi_router"
            "cctv", "security_camera", "cctv_cam" -> "cctv_camera"
            "balti", "bucket", "metal_bucket", "water_balti" -> "water_bucket"
            else -> clean
        }
    }

    /**
     * Renders the complete 3D Phulera Village stage + active 3D story objects onto the 1920x1080
     * logical Canvas. Camera is driven smoothly from [shotPlan], [activeLine], and [cameraFx].
     */
    fun render3DVillageScene(
        canvas: Canvas,
        width: Float,
        height: Float,
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        shotPlan: AutoCameraDirector.ShotPlan,
        cameraFx: CameraFxEngine,
        camTransform: CameraFxEngine.ComputedCameraTransform,
        propChoreography: StoryChoreographyDirector.ActivePropChoreography? = null,
        blockingMode: BlockingMode? = null,
        interaction: StoryInteraction? = null,
        viralFxConfig: com.example.model.ViralFxConfig = com.example.model.ViralFxConfig(),
        episodeShoutouts: List<String> = emptyList(),
        episodeEasterEggs: List<String> = emptyList(),
        resolvedSceneState: CentralDirectorEngine.ResolvedSceneState? = null,
        isSceneEditMode: Boolean = false,
        isShortVerticalMode: Boolean = false,
        customProps: List<EditableStageProp>? = null,
        selectedPropId: String? = null,
        cameraOverride: SceneCameraOverride? = null
    ): ProjectedCameraHandle {
        val fb = frameBufferLocal.get() ?: FrameBuffer()
        fb.clear()

        val lighting = resolvedSceneState?.lighting ?: scene.lighting
        fb.activeLighting = lighting
        fb.fogColor = when (lighting) {
            LightingMode.DAY -> Color.parseColor("#B9DCF8")      // Soft sky-blue distance fog (THREE.FogExp2 feel)
            LightingMode.EVENING -> Color.parseColor("#F0944D")  // Golden-hour warm amber horizon haze
            LightingMode.NIGHT -> Color.parseColor("#131F48")    // Deep indigo moonlit night fog
            LightingMode.RAIN -> Color.parseColor("#6D7F8E")
        }
        fb.fogDensity = when (lighting) {
            LightingMode.DAY -> 0.019f
            LightingMode.EVENING -> 0.022f
            LightingMode.NIGHT -> 0.025f
            LightingMode.RAIN -> 0.029f
        }
        val activeBgId = scene.backgroundId
        val cinemaPose = CinemaDroneDirector.evaluateCameraPose(
            rigState = cameraFx.cinemaRigState,
            scene = scene.copy(backgroundId = activeBgId),
            activeLine = activeLine,
            timeSec = timeSec,
            shotPlan = shotPlan,
            camTransform = camTransform,
            width = width,
            height = height,
            propChoreography = propChoreography,
            blockingMode = blockingMode,
            interaction = interaction,
            isSoloMode = resolvedSceneState?.isSoloMode ?: false,
            speakerWorldXOverride = resolvedSceneState?.easedSpeakerWorldX ?: resolvedSceneState?.speakerActor?.worldX,
            reactionWorldXOverride = resolvedSceneState?.listenerActor?.worldX,
            groupFraming = resolvedSceneState?.groupFraming,
            isSceneEditMode = isSceneEditMode,
            isShortVerticalMode = isShortVerticalMode,
            cameraOverride = cameraOverride
        )
        val cam = buildPerspectiveCameraFromPose(
            width = width,
            height = height,
            pose = cinemaPose
        )

        // 1. Sky Dome + Sun/Moon + Clouds (always behind geometry)
        draw3DSkyDome(canvas, width, height, lighting, cam, timeSec)

        // 2. Perspective 3D Ground Plane + Layered Soft-Haze Hills + Earthy Courtyard + Grass Tufts
        draw3DGroundPlaneAndHills(canvas, width, height, activeBgId, lighting, timeSec, cam, fb)

        // 3. Pre-loaded 3D Village Zone Architecture & Foliage
        val lightDir = resolveDirectionalLight(lighting)
        build3DVillageZone(
            backgroundId = activeBgId,
            lighting = lighting,
            timeSec = timeSec,
            lightDir = lightDir,
            cam = cam,
            fb = fb
        )

        // 4. Pre-loaded 3D Stage Objects requested in scene / active cue / auto-choreographer
        val requestedTokens = collectStageObjectTokens(scene, activeLine).toMutableList()
        if (propChoreography != null) {
            if (propChoreography.chairUnderSpeaker && requestedTokens.none { normalizeToken(it) in setOf("vip_chair", "broken_chair") }) {
                requestedTokens.add(if (propChoreography.chairCollapsing) "broken_chair" else "vip_chair")
            }
            if (propChoreography.biometricBetweenChars && requestedTokens.none { normalizeToken(it) == "biometric_machine" }) {
                requestedTokens.add("biometric_machine")
            }
            if (propChoreography.stallCenterHangout && activeBgId.equals("chai_tapri", true) &&
                requestedTokens.none { normalizeToken(it) == "jalebi_stall" }
            ) {
                requestedTokens.add("jalebi_stall")
            }
        }
        val hasBiometricError = (propChoreography?.biometricScanFailActive == true) ||
            activeLine?.propId?.let { normalizeToken(it) } == "biometric_error" ||
            requestedTokens.any { normalizeToken(it) == "biometric_error" }

        // Skip tokens that have an explicit user custom PNG/SVG override so StageCompositor can show user art
        val active3DTokens = requestedTokens.filter { tok ->
            val reg = CustomAssetRepository.getRegisteredAsset(tok)
            !(reg != null && !reg.isLearnedAsset)
        }

        buildPreloaded3DProps(
            tokens = active3DTokens,
            activeBg = activeBgId,
            speakerXNorm = propChoreography?.speakerXNorm ?: shotPlan.targetXNorm,
            hasBiometricError = hasBiometricError,
            lighting = lighting,
            timeSec = timeSec,
            lightDir = lightDir,
            cam = cam,
            fb = fb,
            propChoreography = propChoreography
        )

        // 4b. User-Editable 3D Stage Props & Furniture (Chairs, Desks, Tea Cups, Solar Panels, Files, Charpai, Matkas)
        val effectiveCustomProps = customProps ?: activeLine?.customProps.orEmpty()
        val projectedProps = mutableListOf<ProjectedPropHitBox>()
        if (effectiveCustomProps.isNotEmpty()) {
            for (prop in effectiveCustomProps) {
                buildEditableStageProp3D(
                    prop = prop,
                    lighting = lighting,
                    timeSec = timeSec,
                    lightDir = lightDir,
                    cam = cam,
                    fb = fb
                )
                val proj = projectPointWithDepth(cam, Vec3(prop.x, 0.45f * prop.scale, prop.z))
                if (proj != null && proj.third > 0.9f) {
                    val radius = ((0.95f * prop.scale * cam.focalLenPx) / proj.third).coerceIn(48f, 155f)
                    projectedProps.add(
                        ProjectedPropHitBox(
                            propId = prop.id,
                            propType = prop.propType,
                            label = EditableStageProp.displayNameFor(prop.propType),
                            screenX = proj.first,
                            screenY = proj.second,
                            hitRadius = radius,
                            worldX = prop.x,
                            worldZ = prop.z,
                            scale = prop.scale
                        )
                    )
                }
            }
        }

        // 5. Depth-Sort & Rasterize 3D Polygons, Organic Spheres, Text Boards, Halos & Soundwaves
        canvas.save()
        if (abs(cam.rollDeg) > 0.02f) {
            canvas.rotate(cam.rollDeg, cam.centerX, cam.centerY)
        }

        fb.items.sortByDescending { it.avgDepth }
        val texPaint = fb.texPaint
        val shaderMatrix = fb.shaderMatrix
        for (item in fb.items) {
            when (item) {
                is ProjectedTriOrQuad -> {
                    sharedPath.reset()
                    sharedPath.moveTo(item.sx[0], item.sy[0])
                    var minX = item.sx[0]
                    var minY = item.sy[0]
                    for (i in 1 until item.count) {
                        val px = item.sx[i]
                        val py = item.sy[i]
                        sharedPath.lineTo(px, py)
                        if (px < minX) minX = px
                        if (py < minY) minY = py
                    }
                    sharedPath.close()

                    fillPaint.shader = null
                    fillPaint.color = item.fillColor
                    canvas.drawPath(sharedPath, fillPaint)

                    // Overlay cached procedural 256x256 BitmapShader texture (zero per-frame allocs)
                    if (!item.isShadow && item.material != SurfaceMaterial.NONE && item.avgDepth < 34f) {
                        val texShader = VillageProceduralTextureCache.getShader(item.material)
                        if (texShader != null) {
                            val depthFade = (1f - ((item.avgDepth - 12f).coerceAtLeast(0f) / 24f)).coerceIn(0.18f, 1f)
                            val baseTexAlpha = when (item.material) {
                                SurfaceMaterial.PLASTER_WALL -> 66f
                                SurfaceMaterial.TERRACOTTA_ROOF -> 105f
                                SurfaceMaterial.RED_BRICK -> 96f
                                SurfaceMaterial.COURTYARD_PAVING -> 78f
                                SurfaceMaterial.WOOD_DOOR -> 84f
                                SurfaceMaterial.SOIL_GROUND -> 72f
                                SurfaceMaterial.NONE -> 0f
                            }
                            val nightDamp = if (fb.activeLighting == LightingMode.NIGHT) 0.55f else 1f
                            val texScale = (12.5f / item.avgDepth.coerceIn(4.5f, 32f)).coerceIn(0.28f, 1.35f)
                            shaderMatrix.reset()
                            shaderMatrix.setScale(texScale, texScale)
                            shaderMatrix.postTranslate(minX, minY)
                            texShader.setLocalMatrix(shaderMatrix)
                            texPaint.shader = texShader
                            texPaint.alpha = (baseTexAlpha * depthFade * nightDamp).toInt().coerceIn(14, 130)
                            canvas.drawPath(sharedPath, texPaint)
                            texPaint.shader = null
                        }
                    }

                    if (!item.isShadow && Color.alpha(item.strokeColor) > 0 && item.strokeWidth > 0f) {
                        strokePaint.color = item.strokeColor
                        strokePaint.strokeWidth = item.strokeWidth
                        canvas.drawPath(sharedPath, strokePaint)
                    }
                }
                is ProjectedSphere -> {
                    if (item.rx < 1.5f || item.ry < 1.5f) continue
                    if (item.isSoftShadow) {
                        val baseAlpha = Color.alpha(item.midColor)
                        canvas.save()
                        canvas.translate(item.cx, item.cy)
                        canvas.scale(1f, (item.ry / item.rx).coerceIn(0.15f, 1.5f))
                        fillPaint.shader = RadialGradient(
                            0f, 0f, item.rx.coerceAtLeast(4f),
                            intArrayOf(
                                Color.argb(baseAlpha, 18, 12, 8),
                                Color.argb((baseAlpha * 0.52f).toInt(), 22, 16, 10),
                                Color.argb(0, 22, 16, 10)
                            ),
                            floatArrayOf(0f, 0.58f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(0f, 0f, item.rx, fillPaint)
                        fillPaint.shader = null
                        canvas.restore()
                    } else {
                        val gradRadius = max(item.rx, item.ry).coerceAtLeast(4f) * 1.18f
                        val hx = item.cx + item.lightOffX * item.rx * 0.42f
                        val hy = item.cy + item.lightOffY * item.ry * 0.42f
                        fillPaint.shader = RadialGradient(
                            hx, hy, gradRadius,
                            intArrayOf(item.litColor, item.midColor, item.shadeColor),
                            floatArrayOf(0f, 0.54f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        ovalRect.set(item.cx - item.rx, item.cy - item.ry, item.cx + item.rx, item.cy + item.ry)
                        canvas.drawOval(ovalRect, fillPaint)
                        fillPaint.shader = null
                        if (Color.alpha(item.outlineColor) > 0) {
                            strokePaint.color = item.outlineColor
                            strokePaint.strokeWidth = 1.0f
                            canvas.drawOval(ovalRect, strokePaint)
                        }
                    }
                }
            }
        }

        // Draw subtle sagging 3D overhead electric wires between village wooden poles
        if (fb.wires.isNotEmpty()) {
            fb.wires.sortByDescending { it.depth }
            for (wire in fb.wires) {
                if (wire.ptsX.size < 2) continue
                sharedPath.reset()
                sharedPath.moveTo(wire.ptsX[0], wire.ptsY[0])
                for (i in 1 until wire.ptsX.size) {
                    sharedPath.lineTo(wire.ptsX[i], wire.ptsY[i])
                }
                strokePaint.color = wire.color
                strokePaint.strokeWidth = wire.strokeWidth
                canvas.drawPath(sharedPath, strokePaint)
            }
        }

        // Draw perspective-fitted 3D signboards & wall-art badges
        fb.boards.sortByDescending { it.depth }
        for (board in fb.boards) {
            val dx = board.rightX - board.leftX
            val dy = board.rightY - board.leftY
            val bw = sqrt(dx * dx + dy * dy)
            val bh = abs(board.bottomY - board.topY)
            if (bw < 22f || bh < 9f) continue
            val cx = (board.leftX + board.rightX) * 0.5f
            val cy = (board.topY + board.bottomY) * 0.5f
            textPaint.color = board.textColor
            var ts = (bh * 0.60f).coerceIn(9f, board.maxFontPx)
            textPaint.textSize = ts
            val availW = if (board.foreshortenX < 0.99f) (bw / board.foreshortenX.coerceAtLeast(0.32f)) * 0.88f else bw * 0.88f
            while (ts > 7.5f && textPaint.measureText(board.text) > availW) {
                ts -= 1.0f
                textPaint.textSize = ts
            }
            val fm = textPaint.fontMetrics
            canvas.save()
            canvas.translate(cx, cy)
            if (abs(board.tiltDeg) > 0.25f) {
                canvas.rotate(board.tiltDeg)
            }
            if (board.foreshortenX < 0.99f) {
                canvas.scale(board.foreshortenX.coerceIn(0.32f, 1f), 1f)
            }
            canvas.drawText(board.text, 0f, -(fm.ascent + fm.descent) * 0.5f, textPaint)
            canvas.restore()
        }

        // Draw warm lantern / LED halos
        fb.halos.sortByDescending { it.depth }
        for (halo in fb.halos) {
            fillPaint.shader = RadialGradient(
                halo.sx, halo.sy, halo.radius.coerceAtLeast(4f),
                intArrayOf(halo.color, Color.argb(0, Color.red(halo.color), Color.green(halo.color), Color.blue(halo.color))),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(halo.sx, halo.sy, halo.radius, fillPaint)
            fillPaint.shader = null
        }

        // Animated concentric soundwaves emitted by active 3D loudspeakers / DJ towers!
        for (wave in fb.soundWaves) {
            for (ring in 0..2) {
                val p = (timeSec * 2.4f + ring * 0.33f) % 1.0f
                val rad = wave.baseRadius * (0.45f + p * 1.95f)
                val alpha = ((1f - p) * 205f).toInt().coerceIn(22, 210)
                strokePaint.color = Color.argb(alpha, Color.red(wave.color), Color.green(wave.color), Color.blue(wave.color))
                strokePaint.strokeWidth = (5.2f * (1f - p * 0.45f)).coerceAtLeast(1.8f)
                canvas.drawCircle(wave.sx, wave.sy, rad, strokePaint)
            }
        }

        // Floating golden dust motes in day/evening sunlight + gentle fireflies near trees at night
        when (lighting) {
            LightingMode.DAY, LightingMode.EVENING -> drawGoldenDustMotes3D(canvas, width, height, lighting, timeSec)
            LightingMode.NIGHT -> if (!CinemaDroneDirector.isIndoorZone(scene.backgroundId)) {
                drawNightFirefliesNearTrees3D(canvas, cam, timeSec)
            }
            LightingMode.RAIN -> Unit
        }

        // Subtle atmospheric lighting glaze (warm sunlight Day / golden amber Evening / cool blue Night)
        val glaze = when (lighting) {
            LightingMode.DAY -> Color.argb(14, 255, 240, 195)
            LightingMode.EVENING -> Color.argb(34, 255, 134, 52)
            LightingMode.NIGHT -> Color.argb(58, 18, 34, 88)
            LightingMode.RAIN -> Color.argb(46, 36, 54, 72)
        }
        if (glaze != Color.TRANSPARENT) {
            fillPaint.shader = null
            fillPaint.color = glaze
            canvas.drawRect(-120f, -120f, width + 120f, height + 120f, fillPaint)
        }

        canvas.restore()

        // Highlight selected editable prop in Interactive Scene Edit Mode
        if (isSceneEditMode && selectedPropId != null) {
            val sel = projectedProps.firstOrNull { it.propId == selectedPropId }
            if (sel != null) {
                val pulse = 1f + sin(timeSec * 6f) * 0.07f
                strokePaint.color = Color.parseColor("#38BDF8")
                strokePaint.strokeWidth = 5f
                canvas.drawOval(
                    RectF(
                        sel.screenX - sel.hitRadius * pulse,
                        sel.screenY - sel.hitRadius * 0.38f * pulse,
                        sel.screenX + sel.hitRadius * pulse,
                        sel.screenY + sel.hitRadius * 0.38f * pulse
                    ),
                    strokePaint
                )
            }
        }

        return ProjectedCameraHandle(
            cam = cam,
            angle = cinemaPose.angle,
            rollDeg = cam.rollDeg,
            centerX = cam.centerX,
            centerY = cam.centerY,
            droneProgress01 = cinemaPose.droneProgress01,
            propHitBoxes = projectedProps
        )
    }

    private fun drawGoldenDustMotes3D(
        canvas: Canvas,
        w: Float,
        h: Float,
        lighting: LightingMode,
        timeSec: Float
    ) {
        val baseAlpha = if (lighting == LightingMode.EVENING) 148 else 96
        val moteRgb = if (lighting == LightingMode.EVENING) Triple(255, 214, 130) else Triple(255, 246, 204)
        fillPaint.shader = null
        for (i in 0 until 28) {
            val seed = i * 37.3f
            val x = ((i * 107f + timeSec * (10.5f + (i % 5) * 3.2f) + sin(timeSec * 0.72f + seed) * 28f) % (w + 80f)) - 40f
            val y = h * 0.14f + ((i * 73f + sin(timeSec * 0.56f + seed * 0.6f) * 36f) % (h * 0.70f))
            val pulse = 0.55f + 0.45f * sin(timeSec * 2.1f + seed)
            val rad = (2.0f + (i % 3) * 1.35f) * (0.85f + pulse * 0.3f)
            fillPaint.color = Color.argb((baseAlpha * pulse).toInt().coerceIn(18, 182), moteRgb.first, moteRgb.second, moteRgb.third)
            canvas.drawCircle(x, y, rad, fillPaint)
            if (i % 3 == 0) {
                fillPaint.color = Color.argb((baseAlpha * 0.25f * pulse).toInt().coerceIn(8, 64), moteRgb.first, moteRgb.second, moteRgb.third)
                canvas.drawCircle(x, y, rad * 2.8f, fillPaint)
            }
        }
    }

    /**
     * Subtle animated yellow-lime fireflies (`jugnu`) hovering near Phulera's Neem & horizon trees in Night mode.
     */
    private fun drawNightFirefliesNearTrees3D(
        canvas: Canvas,
        cam: Cam3D,
        timeSec: Float
    ) {
        fillPaint.shader = null
        val anchorCenters = arrayOf(
            Vec3(-7.2f, 2.4f, 10.2f),
            Vec3(7.4f, 2.3f, 10.6f),
            Vec3(-10.3f, 2.7f, 7.9f),
            Vec3(-11.4f, 2.5f, 14.6f),
            Vec3(11.6f, 2.5f, 15.0f)
        )
        for (i in 0 until 26) {
            val anchor = anchorCenters[i % anchorCenters.size]
            val seed = i * 19.7f
            val wx = anchor.x + sin(timeSec * 0.95f + seed) * 1.85f
            val wy = anchor.y + cos(timeSec * 1.15f + seed * 1.3f) * 1.10f
            val wz = anchor.z + cos(timeSec * 0.80f + seed * 0.7f) * 1.45f
            val proj = projectPointWithDepth(cam, Vec3(wx, wy, wz)) ?: continue
            val blink = (0.35f + 0.65f * max(0f, sin(timeSec * 2.8f + seed * 1.9f)))
            val pxScale = (10f / proj.third).coerceIn(0.45f, 1.55f)
            val rad = (2.6f + (i % 2) * 0.9f) * pxScale
            val alpha = (210f * blink).toInt().coerceIn(20, 225)
            // Soft outer chartreuse glow + bright warm core
            fillPaint.color = Color.argb((alpha * 0.30f).toInt().coerceIn(10, 80), 190, 242, 100)
            canvas.drawCircle(proj.first, proj.second, rad * 3.1f, fillPaint)
            fillPaint.color = Color.argb(alpha, 236, 252, 140)
            canvas.drawCircle(proj.first, proj.second, rad, fillPaint)
        }
    }

    private fun buildPerspectiveCameraFromPose(
        width: Float,
        height: Float,
        pose: CinemaDroneDirector.CinemaCameraPose
    ): Cam3D {
        val isPortrait = height > width
        val pos = Vec3(pose.pos.x, pose.pos.y, pose.pos.z)
        val target = Vec3(pose.lookAt.x, pose.lookAt.y, pose.lookAt.z)
        val forward = normalize(target - pos)
        val worldUp = Vec3(0f, 1f, 0f)
        val right = normalize(cross(worldUp, forward))
        val up = normalize(cross(forward, right))
        val fovDeg = pose.fovDeg.coerceIn(33f, 62f)
        val shortSide = minOf(width, height)
        val focalLen = (shortSide * 0.5f) / tan(Math.toRadians((fovDeg * 0.5).toDouble())).toFloat()

        return Cam3D(
            pos = pos,
            right = right,
            up = up,
            forward = forward,
            focalLenPx = focalLen,
            centerX = width * 0.5f,
            centerY = if (isPortrait) height * 0.52f else height * 0.56f,
            rollDeg = pose.rollDeg
        )
    }

    private fun resolveDirectionalLight(lighting: LightingMode): Vec3 = when (lighting) {
        LightingMode.DAY -> normalize(Vec3(-0.52f, 0.78f, -0.35f))
        LightingMode.EVENING -> normalize(Vec3(0.74f, 0.38f, -0.45f))
        LightingMode.NIGHT -> normalize(Vec3(-0.35f, 0.86f, -0.36f))
        LightingMode.RAIN -> normalize(Vec3(-0.20f, 0.92f, -0.32f))
    }

    private fun draw3DSkyDome(
        canvas: Canvas,
        w: Float,
        h: Float,
        lighting: LightingMode,
        cam: Cam3D,
        timeSec: Float
    ) {
        // Cinema 5-stop Gradient Sky Dome Shader (zenith -> upper sky -> mid sky -> horizon haze -> warm mist)
        val (skyColors, skyStops) = when (lighting) {
            LightingMode.DAY -> Pair(
                intArrayOf(
                    Color.parseColor("#62B6FF"), // Bright clear sky blue zenith
                    Color.parseColor("#78C2FF"), // Clear upper sky blue
                    Color.parseColor("#9FD6FF"), // Soft mid sky
                    Color.parseColor("#CBE7FA"), // Luminous horizon haze
                    Color.parseColor("#FAF0D4")  // Warm sunlit village mist at horizon
                ),
                floatArrayOf(0f, 0.24f, 0.50f, 0.78f, 1f)
            )
            LightingMode.EVENING -> Pair(
                intArrayOf(
                    Color.parseColor("#231946"), // Deep twilight indigo zenith
                    Color.parseColor("#5C2E5D"), // Dusk plum
                    Color.parseColor("#BA4F50"), // Warm coral sunset band
                    Color.parseColor("#F48C42"), // Saffron-gold lower sky
                    Color.parseColor("#FFD28A")  // Glowing apricot horizon mist
                ),
                floatArrayOf(0f, 0.24f, 0.50f, 0.78f, 1f)
            )
            LightingMode.NIGHT -> Pair(
                intArrayOf(
                    Color.parseColor("#040714"), // Deep midnight zenith
                    Color.parseColor("#091028"), // Starlit navy
                    Color.parseColor("#111C42"), // Moonlit indigo
                    Color.parseColor("#1A2959"), // Distant indigo horizon haze
                    Color.parseColor("#223468")  // Subtle cool horizon glow
                ),
                floatArrayOf(0f, 0.26f, 0.54f, 0.80f, 1f)
            )
            LightingMode.RAIN -> Pair(
                intArrayOf(
                    Color.parseColor("#263340"),
                    Color.parseColor("#3E4F5E"),
                    Color.parseColor("#5B6E7D"),
                    Color.parseColor("#7C8F9D"),
                    Color.parseColor("#9AAAB5")
                ),
                floatArrayOf(0f, 0.25f, 0.52f, 0.78f, 1f)
            )
        }
        fillPaint.shader = LinearGradient(
            0f, -80f, 0f, h * 0.66f,
            skyColors,
            skyStops,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(-120f, -120f, w + 120f, h + 120f, fillPaint)
        fillPaint.shader = null

        val parallaxShift = -cam.pos.x * 22f
        val skyScaleY = (h / 1080f).coerceIn(0.85f, 1.45f)

        when (lighting) {
            LightingMode.DAY -> {
                val sx = (w * 0.79f) + parallaxShift
                val sy = 165f * skyScaleY
                fillPaint.shader = RadialGradient(
                    sx, sy, 185f,
                    intArrayOf(Color.argb(145, 255, 248, 195), Color.argb(40, 255, 224, 110), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sx, sy, 185f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#FFF29C")
                canvas.drawCircle(sx, sy, 62f, fillPaint)
            }
            LightingMode.EVENING -> {
                val sx = (w * 0.77f) + parallaxShift
                val sy = 360f * skyScaleY
                fillPaint.shader = RadialGradient(
                    sx, sy, 230f,
                    intArrayOf(Color.argb(175, 255, 168, 72), Color.argb(52, 255, 92, 48), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sx, sy, 230f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#FF7838")
                canvas.drawCircle(sx, sy, 86f, fillPaint)
            }
            LightingMode.NIGHT -> {
                fillPaint.color = Color.argb(215, 255, 252, 224)
                val starWrapW = (w - 60f).coerceAtLeast(320f)
                for (i in 0 until 34) {
                    val sx = (((i * 217 + 63) % starWrapW.toInt()) + 30f) + parallaxShift * 0.45f
                    val sy = (((i * 83 + 29) % (360 * skyScaleY).toInt().coerceAtLeast(180)) + 24f)
                    val r = 2.0f + 1.8f * abs(sin(timeSec * 2.6f + i))
                    canvas.drawCircle(sx, sy, r, fillPaint)
                }
                val mx = (w * 0.80f) + parallaxShift
                val my = 158f * skyScaleY
                fillPaint.shader = RadialGradient(
                    mx, my, 150f,
                    intArrayOf(Color.argb(95, 245, 240, 195), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(mx, my, 150f, fillPaint)
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#FAF4CF")
                canvas.drawCircle(mx, my, 54f, fillPaint)
                fillPaint.color = Color.parseColor("#0D1533")
                canvas.drawCircle(mx + 22f, my - 12f, 46f, fillPaint)
            }
            LightingMode.RAIN -> {
                fillPaint.color = Color.argb(145, 72, 86, 100)
                val cloudSpan = w + 360f
                for (i in 0..6) {
                    val cx = ((i * 360f + timeSec * 14f) % cloudSpan) - 140f + parallaxShift
                    canvas.drawCircle(cx, (120f + (i % 2) * 32f) * skyScaleY, 128f, fillPaint)
                    canvas.drawCircle(cx + 95f, 136f * skyScaleY, 102f, fillPaint)
                }
            }
        }

        // Stylized low-poly cloud puffs in Day / Evening
        if (lighting == LightingMode.DAY || lighting == LightingMode.EVENING) {
            val shadeCol = if (lighting == LightingMode.DAY) Color.argb(175, 210, 228, 246) else Color.argb(125, 214, 134, 118)
            val litCol = if (lighting == LightingMode.DAY) Color.argb(232, 255, 255, 255) else Color.argb(175, 255, 218, 184)
            val cloudSpan = w + 420f
            for (i in 0..3) {
                val cx = ((i * 540f + timeSec * 10f) % cloudSpan) - 160f + parallaxShift * 0.7f
                val cy = (110f + (i % 2) * 72f) * skyScaleY
                fillPaint.color = shadeCol
                ovalRect.set(cx + 8f, cy + 12f, cx + 224f, cy + 74f)
                canvas.drawOval(ovalRect, fillPaint)
                fillPaint.color = litCol
                ovalRect.set(cx, cy, cx + 216f, cy + 68f)
                canvas.drawOval(ovalRect, fillPaint)
                canvas.drawCircle(cx + 76f, cy + 16f, 42f, fillPaint)
                canvas.drawCircle(cx + 138f, cy + 20f, 36f, fillPaint)
            }

            // Tiny flock of 4 distant village birds gliding occasionally across the sky
            val birdCycle = ((timeSec % 14.0f) + 14.0f) % 14.0f
            if (birdCycle in 0.4f..9.6f) {
                val u = (birdCycle - 0.4f) / 9.2f
                val leadX = -120f + u * (w + 260f) + parallaxShift * 0.4f
                val leadY = (145f + sin(u * 4.2f) * 28f) * skyScaleY
                val birdAlpha = (sin(u * PI).toFloat() * 195f).toInt().coerceIn(0, 200)
                strokePaint.color = if (lighting == LightingMode.DAY) {
                    Color.argb(birdAlpha, 34, 52, 74)
                } else {
                    Color.argb(birdAlpha, 58, 26, 38)
                }
                strokePaint.strokeWidth = 2.6f
                for (b in 0..3) {
                    val bx = leadX - b * 36f - (b % 2) * 10f
                    val by = leadY + (if (b % 2 == 0) -1 else 1) * (b * 13f) + sin(timeSec * 3.1f + b) * 5f
                    val flap = sin(timeSec * 7.8f + b * 1.15f) * 6.5f
                    val span = 12f - b * 0.8f
                    sharedPath.reset()
                    sharedPath.moveTo(bx - span, by - flap)
                    sharedPath.quadTo(bx - span * 0.45f, by - 5f - flap * 0.3f, bx, by)
                    sharedPath.quadTo(bx + span * 0.45f, by - 5f - flap * 0.3f, bx + span, by - flap)
                    canvas.drawPath(sharedPath, strokePaint)
                }
            }
        }
    }

    private fun draw3DGroundPlaneAndHills(
        canvas: Canvas,
        w: Float,
        h: Float,
        backgroundId: String,
        lighting: LightingMode,
        timeSec: Float,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val horizonProj = projectPoint(cam, Vec3(cam.pos.x * 0.35f, 0f, 44f))
        val horizonY = (horizonProj?.second ?: (h * 0.54f)).coerceIn(-h * 0.25f, h * 0.72f)

        val isFarm = backgroundId.equals("khet_farm", ignoreCase = true)
        val isIndoor = CinemaDroneDirector.isIndoorZone(backgroundId)

        val (groundNear, groundMid, groundFar) = when {
            isIndoor -> when (lighting) {
                LightingMode.NIGHT -> Triple(Color.parseColor("#2B3240"), Color.parseColor("#232936"), Color.parseColor("#191D27"))
                else -> Triple(Color.parseColor("#D8CBB8"), Color.parseColor("#C2B39E"), Color.parseColor("#A79986"))
            }
            isFarm -> when (lighting) {
                LightingMode.NIGHT -> Triple(Color.parseColor("#283920"), Color.parseColor("#1E2C18"), Color.parseColor("#141E11"))
                LightingMode.EVENING -> Triple(Color.parseColor("#8D803A"), Color.parseColor("#73682B"), Color.parseColor("#544A1D"))
                else -> Triple(Color.parseColor("#9FB64A"), Color.parseColor("#819B36"), Color.parseColor("#667E2A"))
            }
            else -> when (lighting) {
                LightingMode.DAY -> Triple(Color.parseColor("#C69A61"), Color.parseColor("#B68A52"), Color.parseColor("#9A7548"))
                LightingMode.EVENING -> Triple(Color.parseColor("#9A6B40"), Color.parseColor("#845732"), Color.parseColor("#664125"))
                LightingMode.NIGHT -> Triple(Color.parseColor("#35302B"), Color.parseColor("#2A2622"), Color.parseColor("#1B1917"))
                LightingMode.RAIN -> Triple(Color.parseColor("#6E5F4C"), Color.parseColor("#5C4F3E"), Color.parseColor("#473D30"))
            }
        }

        // Multi-layered soft atmospheric distant hills (extended wide for aerial drone sweeps)
        if (!isIndoor) {
            val hillFar = blendColors(
                when (lighting) {
                    LightingMode.DAY -> Color.parseColor("#7AA689")
                    LightingMode.EVENING -> Color.parseColor("#875E72")
                    LightingMode.NIGHT -> Color.parseColor("#1B274C")
                    LightingMode.RAIN -> Color.parseColor("#637480")
                },
                fb.fogColor,
                0.52f
            )
            val hillMid = blendColors(
                when (lighting) {
                    LightingMode.DAY -> Color.parseColor("#5F9167")
                    LightingMode.EVENING -> Color.parseColor("#64445B")
                    LightingMode.NIGHT -> Color.parseColor("#151F3E")
                    LightingMode.RAIN -> Color.parseColor("#4E5F69")
                },
                fb.fogColor,
                0.30f
            )
            val hillNear = blendColors(
                when (lighting) {
                    LightingMode.DAY -> Color.parseColor("#4A7A4E")
                    LightingMode.EVENING -> Color.parseColor("#4F3546")
                    LightingMode.NIGHT -> Color.parseColor("#101830")
                    LightingMode.RAIN -> Color.parseColor("#3F4E56")
                },
                fb.fogColor,
                0.14f
            )
            val farRidge = listOf(
                Vec3(-46f, 0f, 44f), Vec3(-34f, 5.4f, 44f), Vec3(-22f, 3.1f, 44f),
                Vec3(-10f, 6.2f, 44f), Vec3(2f, 3.4f, 44f), Vec3(14f, 6.4f, 44f),
                Vec3(26f, 3.6f, 44f), Vec3(38f, 5.5f, 44f), Vec3(46f, 0f, 44f)
            )
            drawScreenPolyFromWorld(canvas, cam, farRidge, hillFar)

            val midRidge = listOf(
                Vec3(-40f, 0f, 36f), Vec3(-28f, 3.6f, 36f), Vec3(-15f, 2.0f, 36f),
                Vec3(-4f, 4.2f, 36f), Vec3(8f, 2.2f, 36f), Vec3(20f, 4.4f, 36f),
                Vec3(32f, 2.5f, 36f), Vec3(40f, 0f, 36f)
            )
            drawScreenPolyFromWorld(canvas, cam, midRidge, hillMid)

            val nearRidge = listOf(
                Vec3(-36f, 0f, 30f), Vec3(-22f, 2.2f, 30f), Vec3(-9f, 1.2f, 30f),
                Vec3(3f, 2.5f, 30f), Vec3(15f, 1.3f, 30f), Vec3(27f, 2.4f, 30f),
                Vec3(36f, 0f, 30f)
            )
            drawScreenPolyFromWorld(canvas, cam, nearRidge, hillNear)

            fillPaint.shader = LinearGradient(
                0f, horizonY - 48f, 0f, horizonY + 34f,
                intArrayOf(
                    Color.argb(0, Color.red(fb.fogColor), Color.green(fb.fogColor), Color.blue(fb.fogColor)),
                    Color.argb(115, Color.red(fb.fogColor), Color.green(fb.fogColor), Color.blue(fb.fogColor)),
                    Color.argb(0, Color.red(fb.fogColor), Color.green(fb.fogColor), Color.blue(fb.fogColor))
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(-120f, horizonY - 48f, w + 120f, horizonY + 34f, fillPaint)
            fillPaint.shader = null
        }

        // Rich earthy village ground plane gradient + cached Dusty Ochre Soil texture overlay
        fillPaint.shader = LinearGradient(
            0f, horizonY, 0f, h + 140f,
            intArrayOf(groundFar, groundMid, groundNear),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(-180f, horizonY, w + 180f, h + 180f, fillPaint)
        fillPaint.shader = null

        if (!isIndoor) {
            val soilShader = VillageProceduralTextureCache.getShader(SurfaceMaterial.SOIL_GROUND)
            if (soilShader != null) {
                fb.shaderMatrix.reset()
                fb.shaderMatrix.setScale(1.15f, 0.58f)
                fb.shaderMatrix.postTranslate(-cam.pos.x * 26f, horizonY)
                soilShader.setLocalMatrix(fb.shaderMatrix)
                fb.texPaint.shader = soilShader
                fb.texPaint.alpha = if (lighting == LightingMode.NIGHT) 38 else 72
                canvas.drawRect(-180f, horizonY, w + 180f, h + 180f, fb.texPaint)
                fb.texPaint.shader = null
            }
        }

        // Cohesive Multi-Zone Ground Detail: Green/Golden Crop Fields, East Market Road, West Tanki Lane & Paved Courtyard
        if (!isIndoor && !isFarm) {
            val cropGreen = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#5F963D")
                LightingMode.EVENING -> Color.parseColor("#4D6A2A")
                LightingMode.NIGHT -> Color.parseColor("#182B18")
                LightingMode.RAIN -> Color.parseColor("#3F6132")
            }
            val cropMustard = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#C7AE3A")
                LightingMode.EVENING -> Color.parseColor("#967227")
                LightingMode.NIGHT -> Color.parseColor("#2A2D1A")
                LightingMode.RAIN -> Color.parseColor("#6B6D32")
            }
            val furrowLine = when (lighting) {
                LightingMode.DAY -> Color.argb(62, 54, 92, 26)
                LightingMode.EVENING -> Color.argb(56, 62, 48, 18)
                LightingMode.NIGHT -> Color.argb(42, 10, 18, 14)
                LightingMode.RAIN -> Color.argb(50, 32, 52, 28)
            }
            val grassVerge = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#6B9444")
                LightingMode.EVENING -> Color.parseColor("#546B30")
                LightingMode.NIGHT -> Color.parseColor("#1D2E1B")
                LightingMode.RAIN -> Color.parseColor("#476238")
            }
            // West & North background patchwork green/golden crop fields (`khet`)
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(-32f, 0f, 14f), Vec3(-12f, 0f, 14f), Vec3(-12f, 0f, 30f), Vec3(-32f, 0f, 30f)),
                cropGreen
            )
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(-12f, 0f, 20f), Vec3(8f, 0f, 20f), Vec3(8f, 0f, 31f), Vec3(-12f, 0f, 31f)),
                cropMustard
            )
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(8f, 0f, 19f), Vec3(30f, 0f, 19f), Vec3(30f, 0f, 30f), Vec3(8f, 0f, 30f)),
                cropGreen
            )
            // Subtle crop furrow rows across the distant fields for cinematic depth
            strokePaint.color = furrowLine
            strokePaint.strokeWidth = 2.0f
            for (fz in floatArrayOf(16.5f, 19.0f, 22.0f, 25.0f, 28.0f)) {
                val p0 = projectPoint(cam, Vec3(-30f, 0.02f, fz))
                val p1 = projectPoint(cam, Vec3(28f, 0.02f, fz))
                if (p0 != null && p1 != null) {
                    canvas.drawLine(p0.first, p0.second, p1.first, p1.second, strokePaint)
                }
            }

            // Green grass verges flanking the courtyard
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(-26f, 0f, 5.2f), Vec3(-5.6f, 0f, 5.2f), Vec3(-5.0f, 0f, 15.5f), Vec3(-26f, 0f, 15.5f)),
                grassVerge
            )
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(5.6f, 0f, 5.2f), Vec3(26f, 0f, 5.2f), Vec3(26f, 0f, 15.5f), Vec3(5.0f, 0f, 15.5f)),
                grassVerge
            )

            val roadColor = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#CFA976")
                LightingMode.EVENING -> Color.parseColor("#A57648")
                LightingMode.NIGHT -> Color.parseColor("#3B342E")
                LightingMode.RAIN -> Color.parseColor("#736350")
            }
            val padColor = when (lighting) {
                LightingMode.DAY -> Color.parseColor("#DBC094")
                LightingMode.EVENING -> Color.parseColor("#B08252")
                LightingMode.NIGHT -> Color.parseColor("#433C36")
                LightingMode.RAIN -> Color.parseColor("#7D6C57")
            }
            val warmPatch = when (lighting) {
                LightingMode.DAY -> Color.argb(95, 238, 212, 165)
                LightingMode.EVENING -> Color.argb(85, 212, 148, 86)
                LightingMode.NIGHT -> Color.argb(55, 86, 80, 74)
                LightingMode.RAIN -> Color.argb(70, 96, 84, 68)
            }
            // Main East-West Winding Dirt-and-Brick Village Lane connecting all 3 village zones
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(
                    Vec3(-26f, 0f, -1.6f), Vec3(-9f, 0f, -1.3f), Vec3(0f, 0f, -1.6f), Vec3(10f, 0f, -1.2f), Vec3(26f, 0f, -1.5f),
                    Vec3(26f, 0f, 5.4f), Vec3(10f, 0f, 5.7f), Vec3(0f, 0f, 5.3f), Vec3(-9f, 0f, 5.6f), Vec3(-26f, 0f, 5.3f)
                ),
                roadColor,
                material = SurfaceMaterial.SOIL_GROUND,
                fb = fb,
                texAlpha = if (lighting == LightingMode.NIGHT) 45 else 82
            )
            // West mud/brick lane leading to Water Tanki & village houses
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(-15.5f, 0f, 5.0f), Vec3(-11.2f, 0f, 5.0f), Vec3(-10.5f, 0f, 19.5f), Vec3(-15.5f, 0f, 19.5f)),
                roadColor,
                material = SurfaceMaterial.COURTYARD_PAVING,
                fb = fb,
                texAlpha = if (lighting == LightingMode.NIGHT) 38 else 72
            )
            // Center Stone/Brick Paved Courtyard in front of Panchayat Bhawan
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(-5.8f, 0f, 0.0f), Vec3(5.8f, 0f, 0.0f), Vec3(5.0f, 0f, 8.2f), Vec3(-5.0f, 0f, 8.2f)),
                padColor,
                material = SurfaceMaterial.COURTYARD_PAVING,
                fb = fb,
                texAlpha = if (lighting == LightingMode.NIGHT) 52 else 104
            )
            drawScreenPolyFromWorld(
                canvas, cam,
                listOf(Vec3(-1.9f, 0f, 0.0f), Vec3(1.9f, 0f, 0.0f), Vec3(1.55f, 0f, 7.6f), Vec3(-1.55f, 0f, 7.6f)),
                warmPatch
            )

            val pebbleCol = when (lighting) {
                LightingMode.NIGHT -> Color.argb(75, 110, 102, 92)
                LightingMode.EVENING -> Color.argb(92, 112, 74, 42)
                else -> Color.argb(85, 138, 102, 62)
            }
            fillPaint.shader = null
            fillPaint.color = pebbleCol
            val pebbleCoords = arrayOf(
                -4.6f to 2.2f, -3.4f to 4.1f, -2.1f to 5.5f, -4.2f to 6.3f,
                2.3f to 3.4f, 4.1f to 2.8f, 3.6f to 5.8f, 4.7f to 6.5f,
                -1.1f to 1.8f, 1.4f to 2.3f, -0.4f to 4.8f, 0.8f to 6.2f
            )
            for ((idx, pt) in pebbleCoords.withIndex()) {
                val sp = projectPointWithDepth(cam, Vec3(pt.first, 0.01f, pt.second)) ?: continue
                val rx = (18f / sp.third * 7f).coerceIn(3f, 18f) * (0.7f + (idx % 3) * 0.25f)
                val ry = rx * 0.38f
                ovalRect.set(sp.first - rx, sp.second - ry, sp.first + rx, sp.second + ry)
                canvas.drawOval(ovalRect, fillPaint)
            }

            val grassTuftSpots = arrayOf(
                Vec3(-5.7f, 0f, 2.4f), Vec3(-5.3f, 0f, 4.8f), Vec3(-4.9f, 0f, 6.8f),
                Vec3(5.6f, 0f, 2.6f), Vec3(5.2f, 0f, 5.1f), Vec3(4.9f, 0f, 6.9f),
                Vec3(-6.8f, 0f, 7.6f), Vec3(6.9f, 0f, 7.8f)
            )
            for ((idx, spot) in grassTuftSpots.withIndex()) {
                addRoadsideGrassTuft3D(spot, 0.85f + (idx % 3) * 0.16f, lighting, timeSec + idx * 0.5f, cam, fb)
            }
        }
    }

    private fun build3DVillageZone(
        backgroundId: String,
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val bg = backgroundId.trim().lowercase()
        when (bg) {
            "panchayat_bhawan" -> buildPanchayatBhawan3D(lighting, timeSec, lightDir, cam, fb)
            "panchayat_office_interior" -> buildPanchayatOfficeInterior3D(lighting, timeSec, lightDir, cam, fb)
            "pradhan_house_aangan" -> buildPradhanHouseAangan3D(lighting, timeSec, lightDir, cam, fb)
            "shiva_mandir_chowk" -> buildShivaMandirChowk3D(lighting, timeSec, lightDir, cam, fb)
            "water_tanki_market" -> buildWaterTankiMarket3D(lighting, timeSec, lightDir, cam, fb)
            "village_chaupal" -> buildVillageChaupal3D(lighting, timeSec, lightDir, cam, fb)
            "chai_tapri" -> buildChaiTapri3D(lighting, timeSec, lightDir, cam, fb)
            "khet_farm" -> buildKhetFarm3D(lighting, timeSec, lightDir, cam, fb)
            "village_gali" -> buildVillageGali3D(lighting, lightDir, cam, fb, lighting)
            "wedding_mandap" -> buildWeddingMandap3D(lighting, timeSec, lightDir, cam, fb)
            "police_thana" -> buildPoliceThana3D(lighting, lightDir, cam, fb)
            "atm_cabin" -> buildAtmCabin3D(lighting, timeSec, lightDir, cam, fb)
            "bus_stand" -> buildBusStand3D(lighting, lightDir, cam, fb)
            "school_classroom" -> buildSchoolClassroom3D(lighting, lightDir, cam, fb)
            "primary_health_center" -> buildPhcClinic3D(lighting, lightDir, cam, fb)
            "village_mela" -> buildVillageMela3D(lighting, timeSec, lightDir, cam, fb)
            "old_courtyard" -> buildOldCourtyard3D(lighting, lightDir, cam, fb)
            else -> buildPanchayatBhawan3D(lighting, timeSec, lightDir, cam, fb)
        }

        // Connected Multi-Zone Phulera Village Backdrop surrounding every outdoor scene
        if (!CinemaDroneDirector.isIndoorZone(bg)) {
            buildConnectedPhuleraVillageBackdrop3D(
                activeBg = bg,
                lighting = lighting,
                timeSec = timeSec,
                lightDir = lightDir,
                cam = cam,
                fb = fb
            )
            buildForegroundCinemaParallax3D(lighting, timeSec, lightDir, cam, fb)
        }
    }

    /**
     * Unified Connected 3D Phulera Village Backdrop (Mahodiya Layout):
     * - Center: Gram Panchayat Bhawan (Zone 1) + Office Interior (Zone 2)
     * - West: Pradhan Ji's House & Aangan (Zone 3) at (-14.8, 0, 11.4)
     * - Far-West: Iconic Overhead Water Tanki (Zone 5) at (-11.8, 0, 19.0)
     * - Back-East: Phulera Shiva Mandir & Chowk (Zone 4) at (11.8, 0, 18.0)
     * - East Road: Chai/Jalebi Market Stall, benches, electric poles & dusty village road.
     */
    private fun buildConnectedPhuleraVillageBackdrop3D(
        activeBg: String,
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        // 1. Far-West Zone 5 Landmark: Iconic Phulera Overhead Water Tanki with zigzag stairs
        if (activeBg != "water_tanki_market") {
            buildWaterTank3D(Vec3(-11.8f, 0f, 19.0f), lightDir, cam, fb)
        }

        // 2. West Zone 3 Landmark: Pradhan Ji's Village House & Courtyard
        if (activeBg != "pradhan_house_aangan") {
            buildBrickVillageHouse3D(Vec3(-14.8f, 0f, 11.4f), 1.18f, tinRoof = false, lighting, lightDir, cam, fb)
            buildCharpai3D(Vec3(-14.2f, 0f, 8.6f), lightDir, cam, fb)
        }

        // 3. Back-East Zone 4 Landmark: Phulera Shiva Mandir with Shikhara Dome & Saffron Flag
        if (activeBg != "shiva_mandir_chowk") {
            buildShivaMandirLandmark3D(Vec3(11.8f, 0f, 18.0f), 0.78f, lighting, timeSec, lightDir, cam, fb)
        }

        // 4. Surrounding Village Houses & Chaupal Neem Tree
        buildBrickVillageHouse3D(Vec3(-6.8f, 0f, 23.2f), 0.94f, tinRoof = true, lighting, lightDir, cam, fb)
        buildBrickVillageHouse3D(Vec3(18.6f, 0f, 13.5f), 0.92f, tinRoof = true, lighting, lightDir, cam, fb)

        if (activeBg != "village_chaupal" && activeBg != "pradhan_house_aangan") {
            val brick = if (lighting == LightingMode.NIGHT) Color.parseColor("#683226") else Color.parseColor("#B85038")
            val trim = Color.parseColor("#E5C79B")
            addProjectedGroundShadow(fb, cam, -11.4f, 6.2f, 3.8f, 3.4f, lightDir, 44)
            addCylinderPrism(fb, cam, Vec3(-9.8f, 0.24f, 7.9f), 1.65f, 0.48f, 10, brick, lightDir, SurfaceMaterial.RED_BRICK)
            addCylinderPrism(fb, cam, Vec3(-9.8f, 0.50f, 7.9f), 1.76f, 0.09f, 10, trim, lightDir)
            buildStylized3DTree(Vec3(-9.8f, 0.45f, 8.0f), 1.05f, lighting, timeSec + 0.6f, lightDir, cam, fb)
        }
        buildRestingCow3D(Vec3(-7.9f, 0f, 7.45f), timeSec, lighting, lightDir, cam, fb)

        // 5. East Market Road with 3D Jalebi & Chai Bhatti Stall (+ 2 benches), Bicycle & Handcart
        if (activeBg != "chai_tapri" && activeBg != "water_tanki_market") {
            buildJalebiStall3D(Vec3(12.8f, 0f, 8.8f), timeSec, lightDir, cam, fb, includeBenches = true)
            buildBicycle3D(Vec3(9.8f, 0f, 7.6f), timeSec, lightDir, cam, fb)
            buildWoodenHandcart3D(Vec3(16.2f, 0f, 8.2f), lightDir, cam, fb)
        }

        // 5. Parked Red Tractor Silhouette near the distant crop fields for Drone Flyovers
        buildDistantTractorSilhouette3D(Vec3(15.2f, 0f, 21.8f), lighting, lightDir, cam, fb)

        // 6. Wooden Electric Poles with Subtle Sagging Overhead Wires along the Village Road
        buildElectricPoleLine3D(lighting, lightDir, cam, fb)

        // 7. Distant Horizon Tree Line framing the whole village
        buildStylized3DTree(Vec3(-21.5f, 0f, 20.5f), 1.15f, lighting, timeSec + 0.2f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(-14.2f, 0f, 26.2f), 1.08f, lighting, timeSec + 1.1f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(-1.5f, 0f, 26.5f), 1.04f, lighting, timeSec + 1.9f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(16.5f, 0f, 23.8f), 1.12f, lighting, timeSec + 2.5f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(22.4f, 0f, 16.5f), 1.06f, lighting, timeSec + 0.9f, lightDir, cam, fb)
    }

    /**
     * Authentic Rural Indian Wooden Electric Poles with cross-arms, white ceramic insulators,
     * and smooth catenary sagging overhead wires running along the Phulera village road.
     */
    private fun buildElectricPoleLine3D(
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val poleWood = if (lighting == LightingMode.NIGHT) Color.parseColor("#3B281B") else Color.parseColor("#6B4A31")
        val crossArm = if (lighting == LightingMode.NIGHT) Color.parseColor("#473426") else Color.parseColor("#7D5A3C")
        val insulator = Color.parseColor("#E2E8F0")
        val wireColor = if (lighting == LightingMode.NIGHT) Color.argb(125, 36, 48, 78) else Color.argb(150, 26, 28, 36)

        val poleXs = floatArrayOf(-16.8f, -8.4f, 8.4f, 16.8f)
        val poleZ = 5.45f
        val poleH = 4.95f

        for (px in poleXs) {
            addProjectedGroundShadow(fb, cam, px - 0.35f, poleZ - 0.35f, 0.70f, 0.70f, lightDir, 36)
            // Concrete base collar + slightly weathered timber post
            addCylinderPrism(fb, cam, Vec3(px, 0.25f, poleZ), 0.16f, 0.50f, 6, Color.parseColor("#94A3B8"), lightDir)
            addCylinderPrism(fb, cam, Vec3(px, poleH * 0.5f, poleZ), 0.10f, poleH, 6, poleWood, lightDir)
            // Horizontal wooden cross-arm + 3 ceramic insulators
            addShadedBox(fb, cam, Vec3(px, poleH - 0.32f, poleZ), 0.14f, 0.12f, 1.15f, crossArm, lightDir)
            for (iz in floatArrayOf(-0.46f, 0f, 0.46f)) {
                addCylinderPrism(fb, cam, Vec3(px, poleH - 0.18f, poleZ + iz), 0.055f, 0.14f, 6, insulator, lightDir)
            }
        }

        // Smooth catenary sagging overhead wires between consecutive poles
        val spans = listOf(0 to 1, 1 to 2, 2 to 3)
        for ((aIdx, bIdx) in spans) {
            val xA = poleXs[aIdx]
            val xB = poleXs[bIdx]
            val sagAmount = if (bIdx - aIdx == 1 && abs(xB - xA) > 12f) 0.72f else 0.44f
            for (iz in floatArrayOf(-0.42f, 0.42f)) {
                addSaggingWire3D(
                    fb = fb,
                    cam = cam,
                    start = Vec3(xA, poleH - 0.14f, poleZ + iz),
                    end = Vec3(xB, poleH - 0.14f, poleZ + iz),
                    sagY = sagAmount,
                    color = wireColor,
                    strokeWidth = 1.65f
                )
            }
        }
    }

    private fun addSaggingWire3D(
        fb: FrameBuffer,
        cam: Cam3D,
        start: Vec3,
        end: Vec3,
        sagY: Float,
        color: Int,
        strokeWidth: Float
    ) {
        val steps = 8
        val xs = FloatArray(steps + 1)
        val ys = FloatArray(steps + 1)
        var count = 0
        var sumDepth = 0f
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val wx = start.x + (end.x - start.x) * t
            val wz = start.z + (end.z - start.z) * t
            // Parabolic catenary droop: max sag at t = 0.5
            val sag = 4f * t * (1f - t) * sagY
            val wy = start.y + (end.y - start.y) * t - sag
            val proj = projectPointWithDepth(cam, Vec3(wx, wy, wz)) ?: continue
            xs[count] = proj.first
            ys[count] = proj.second
            sumDepth += proj.third
            count++
        }
        if (count >= 2) {
            fb.wires.add(
                ProjectedWire(
                    depth = sumDepth / count,
                    ptsX = xs.copyOf(count),
                    ptsY = ys.copyOf(count),
                    color = color,
                    strokeWidth = strokeWidth
                )
            )
        }
    }

    private fun buildBrickVillageHouse3D(
        base: Vec3,
        scale: Float,
        tinRoof: Boolean,
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val wallCol = if (lighting == LightingMode.NIGHT) {
            if (tinRoof) Color.parseColor("#6B5D50") else Color.parseColor("#754233")
        } else {
            if (tinRoof) Color.parseColor("#E3CFAF") else Color.parseColor("#C2674A")
        }
        val roofCol = if (tinRoof) {
            if (lighting == LightingMode.NIGHT) Color.parseColor("#435263") else Color.parseColor("#7D8FA3")
        } else {
            if (lighting == LightingMode.NIGHT) Color.parseColor("#6E3220") else Color.parseColor("#B5472A")
        }
        val w = 3.8f * scale
        val h = 2.5f * scale
        val d = 3.2f * scale
        addProjectedGroundShadow(fb, cam, base.x - w * 0.54f, base.z - d * 0.54f, w * 1.12f, d * 1.12f, lightDir, 44)
        addShadedBox(
            fb, cam, Vec3(base.x, base.y + h * 0.5f, base.z), w, h, d, wallCol, lightDir,
            material = if (tinRoof) SurfaceMaterial.PLASTER_WALL else SurfaceMaterial.RED_BRICK
        )
        if (tinRoof) {
            addShadedBox(fb, cam, Vec3(base.x, base.y + h + 0.16f * scale, base.z), w * 1.12f, 0.24f * scale, d * 1.12f, roofCol, lightDir)
        } else {
            addShadedPyramid(
                fb, cam, Vec3(base.x, base.y + h + 0.72f * scale, base.z), w * 1.14f, 1.44f * scale, roofCol, lightDir,
                material = SurfaceMaterial.TERRACOTTA_ROOF
            )
        }
        addQuad(
            fb, cam,
            Vec3(base.x - 0.42f * scale, base.y, base.z - d * 0.51f),
            Vec3(base.x + 0.42f * scale, base.y, base.z - d * 0.51f),
            Vec3(base.x + 0.42f * scale, base.y + 1.48f * scale, base.z - d * 0.51f),
            Vec3(base.x - 0.42f * scale, base.y + 1.48f * scale, base.z - d * 0.51f),
            Color.parseColor("#472613"), Color.parseColor("#21120A"), 1.2f,
            material = SurfaceMaterial.WOOD_DOOR
        )
    }

    private fun buildWoodenBench3D(
        base: Vec3,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val wood = Color.parseColor("#8B5A2B")
        val darkWood = Color.parseColor("#5C3A1B")
        addProjectedGroundShadow(fb, cam, base.x - 0.9f, base.z - 0.35f, 1.8f, 0.7f, lightDir, 38)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.52f, base.z), 1.65f, 0.12f, 0.48f, wood, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.65f, base.y + 0.26f, base.z), 0.12f, 0.52f, 0.42f, darkWood, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.65f, base.y + 0.26f, base.z), 0.12f, 0.52f, 0.42f, darkWood, lightDir)
    }

    private fun buildWoodenHandcart3D(
        base: Vec3,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val wood = Color.parseColor("#9C6332")
        val iron = Color.parseColor("#334155")
        val produce = Color.parseColor("#22C55E")
        addProjectedGroundShadow(fb, cam, base.x - 1.15f, base.z - 0.65f, 2.3f, 1.3f, lightDir, 44)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.88f, base.z), 2.15f, 0.18f, 1.15f, wood, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.35f, base.y + 1.12f, base.z), 0.85f, 0.32f, 0.82f, produce, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.48f, base.y + 1.10f, base.z), 0.72f, 0.28f, 0.78f, Color.parseColor("#F59E0B"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x - 0.72f, base.y + 0.42f, base.z - 0.58f), 0.38f, 0.12f, 8, iron, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.72f, base.y + 0.42f, base.z - 0.58f), 0.38f, 0.12f, 8, iron, lightDir)
    }

    private fun buildPanchayatBhawan3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val wallCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#8C7856") else Color.parseColor("#F5E2B8")
        val wallDado = if (lighting == LightingMode.NIGHT) Color.parseColor("#6E4832") else Color.parseColor("#C76E44")
        val terracotta = if (lighting == LightingMode.NIGHT) Color.parseColor("#7A3822") else Color.parseColor("#C95C33")
        val chajjaDark = if (lighting == LightingMode.NIGHT) Color.parseColor("#4D2315") else Color.parseColor("#9A4022")
        val plinthCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#6F604E") else Color.parseColor("#A68E72")
        val stepTop = if (lighting == LightingMode.NIGHT) Color.parseColor("#7D6E5C") else Color.parseColor("#CAB69A")
        val pillarCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#9C8B6E") else Color.parseColor("#FFF6E2")
        val shutterCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#1D4363") else Color.parseColor("#296A9E")
        val shutterBorder = if (lighting == LightingMode.NIGHT) Color.parseColor("#10263A") else Color.parseColor("#19456B")
        val winColor = if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) Color.parseColor("#FBBF24") else Color.parseColor("#5491BE")
        val brickWall = if (lighting == LightingMode.NIGHT) Color.parseColor("#6B3629") else Color.parseColor("#B6573E")
        val copingCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#8B7E6A") else Color.parseColor("#F2E5CE")

        // Distant village thatched huts peeking behind the compound wall
        buildVillageMudHut3D(Vec3(-9.6f, 0f, 17.5f), 0.92f, lighting, lightDir, cam, fb)
        buildVillageMudHut3D(Vec3(9.4f, 0f, 18.2f), 0.88f, lighting, lightDir, cam, fb)

        // Textured Red-Brick Boundary Wall flanking the Panchayat courtyard
        addProjectedGroundShadow(fb, cam, -12.2f, 11.4f, 7.6f, 1.3f, lightDir, alpha = 42)
        addProjectedGroundShadow(fb, cam, 4.6f, 11.4f, 7.6f, 1.3f, lightDir, alpha = 42)
        addShadedBox(fb, cam, Vec3(-8.4f, 0.72f, 11.9f), 7.4f, 1.44f, 0.44f, brickWall, lightDir, SurfaceMaterial.RED_BRICK)
        addShadedBox(fb, cam, Vec3(-8.4f, 1.50f, 11.9f), 7.55f, 0.14f, 0.54f, copingCol, lightDir)
        addShadedBox(fb, cam, Vec3(-5.0f, 0.92f, 11.9f), 0.58f, 1.84f, 0.58f, brickWall, lightDir, SurfaceMaterial.RED_BRICK)
        addShadedBox(fb, cam, Vec3(-5.0f, 1.88f, 11.9f), 0.70f, 0.14f, 0.70f, copingCol, lightDir)

        addShadedBox(fb, cam, Vec3(8.4f, 0.72f, 11.9f), 7.4f, 1.44f, 0.44f, brickWall, lightDir, SurfaceMaterial.RED_BRICK)
        addShadedBox(fb, cam, Vec3(8.4f, 1.50f, 11.9f), 7.55f, 0.14f, 0.54f, copingCol, lightDir)
        addShadedBox(fb, cam, Vec3(5.0f, 0.92f, 11.9f), 0.58f, 1.84f, 0.58f, brickWall, lightDir, SurfaceMaterial.RED_BRICK)
        addShadedBox(fb, cam, Vec3(5.0f, 1.88f, 11.9f), 0.70f, 0.14f, 0.70f, copingCol, lightDir)

        // Soft feathered ground contact shadow under Panchayat Bhawan & veranda
        addProjectedGroundShadow(fb, cam, -4.8f, 7.4f, 9.6f, 5.6f, lightDir, alpha = 64)

        // Plinth foundation + Detailed 3-Step Veranda Stairs with cheek curbs
        addShadedBox(fb, cam, Vec3(0f, 0.28f, 10.6f), 9.1f, 0.56f, 4.7f, plinthCol, lightDir, SurfaceMaterial.COURTYARD_PAVING)
        addShadedBox(fb, cam, Vec3(0f, 0.09f, 7.36f), 3.25f, 0.18f, 0.56f, plinthCol, lightDir)
        addShadedBox(fb, cam, Vec3(0f, 0.22f, 7.76f), 2.95f, 0.28f, 0.52f, stepTop, lightDir)
        addShadedBox(fb, cam, Vec3(0f, 0.38f, 8.12f), 2.65f, 0.34f, 0.46f, stepTop, lightDir)
        for (sx in floatArrayOf(-1.66f, 1.66f)) {
            addShadedBox(fb, cam, Vec3(sx, 0.26f, 7.72f), 0.22f, 0.52f, 1.18f, terracotta, lightDir)
        }

        // Main Hall Weathered Cream Plaster Body + Exposed Red-Brick Lower Dado Trim
        addShadedBox(fb, cam, Vec3(0f, 2.38f, 11.4f), 8.6f, 3.68f, 3.2f, wallCol, lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedBox(fb, cam, Vec3(0f, 0.88f, 11.38f), 8.66f, 0.62f, 3.24f, wallDado, lightDir, SurfaceMaterial.RED_BRICK)

        // Projecting Terracotta-Tiled Chajja Roof Overhang with fascia + stepped parapet cornice
        addShadedBox(fb, cam, Vec3(0f, 4.02f, 9.55f), 9.65f, 0.14f, 5.55f, chajjaDark, lightDir)
        addShadedBox(fb, cam, Vec3(0f, 4.20f, 9.72f), 9.55f, 0.28f, 5.45f, terracotta, lightDir, SurfaceMaterial.TERRACOTTA_ROOF)
        addShadedBox(fb, cam, Vec3(0f, 4.56f, 10.10f), 8.9f, 0.44f, 4.85f, wallCol, lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedBox(fb, cam, Vec3(0f, 4.84f, 10.10f), 9.15f, 0.16f, 5.00f, terracotta, lightDir, SurfaceMaterial.TERRACOTTA_ROOF)

        // 4 Detailed Veranda Pillars with stepped plinth bases, collar rings & molded capitals
        val pillarXs = floatArrayOf(-3.95f, -1.65f, 1.65f, 3.95f)
        for (px in pillarXs) {
            addProjectedGroundShadow(fb, cam, px - 0.38f, 7.62f, 0.76f, 0.68f, lightDir, alpha = 36)
            addShadedBox(fb, cam, Vec3(px, 0.66f, 7.95f), 0.58f, 0.30f, 0.58f, plinthCol, lightDir)
            addShadedBox(fb, cam, Vec3(px, 0.86f, 7.95f), 0.46f, 0.12f, 0.46f, stepTop, lightDir)
            addShadedBox(fb, cam, Vec3(px, 2.34f, 7.95f), 0.36f, 3.06f, 0.36f, pillarCol, lightDir, SurfaceMaterial.PLASTER_WALL)
            addShadedBox(fb, cam, Vec3(px, 3.74f, 7.95f), 0.46f, 0.11f, 0.46f, stepTop, lightDir)
            addShadedBox(fb, cam, Vec3(px, 3.92f, 7.95f), 0.56f, 0.22f, 0.56f, terracotta, lightDir)
        }

        // Carved Wooden Paneled Double Door (teak wood grain + recessed carved panels + brass handles)
        addShadedBox(fb, cam, Vec3(0f, 1.64f, 9.79f), 1.66f, 2.24f, 0.16f, Color.parseColor("#3E2210"), lightDir, SurfaceMaterial.WOOD_DOOR)
        addQuad(
            fb, cam,
            Vec3(-0.72f, 0.56f, 9.70f), Vec3(0.72f, 0.56f, 9.70f),
            Vec3(0.72f, 2.64f, 9.70f), Vec3(-0.72f, 2.64f, 9.70f),
            Color.parseColor("#6B3B1E"), Color.parseColor("#2A160A"), 2.0f,
            material = SurfaceMaterial.WOOD_DOOR
        )
        for (leafX in floatArrayOf(-0.36f, 0.36f)) {
            addQuad(
                fb, cam,
                Vec3(leafX - 0.22f, 1.72f, 9.68f), Vec3(leafX + 0.22f, 1.72f, 9.68f),
                Vec3(leafX + 0.22f, 2.46f, 9.68f), Vec3(leafX - 0.22f, 2.46f, 9.68f),
                Color.parseColor("#542C14"), Color.parseColor("#8B522D"), 1.3f,
                material = SurfaceMaterial.WOOD_DOOR
            )
            addQuad(
                fb, cam,
                Vec3(leafX - 0.22f, 0.72f, 9.68f), Vec3(leafX + 0.22f, 0.72f, 9.68f),
                Vec3(leafX + 0.22f, 1.48f, 9.68f), Vec3(leafX - 0.22f, 1.48f, 9.68f),
                Color.parseColor("#542C14"), Color.parseColor("#8B522D"), 1.3f,
                material = SurfaceMaterial.WOOD_DOOR
            )
        }
        addQuad(
            fb, cam,
            Vec3(-0.025f, 0.56f, 9.67f), Vec3(0.025f, 0.56f, 9.67f),
            Vec3(0.025f, 2.62f, 9.67f), Vec3(-0.025f, 2.62f, 9.67f),
            Color.parseColor("#221006"), Color.TRANSPARENT, 0f
        )
        addQuad(
            fb, cam,
            Vec3(-0.14f, 1.52f, 9.66f), Vec3(-0.07f, 1.52f, 9.66f),
            Vec3(-0.07f, 1.66f, 9.66f), Vec3(-0.14f, 1.66f, 9.66f),
            Color.parseColor("#EAB308"), Color.parseColor("#78350F"), 0.8f
        )
        addQuad(
            fb, cam,
            Vec3(0.07f, 1.52f, 9.66f), Vec3(0.14f, 1.52f, 9.66f),
            Vec3(0.14f, 1.66f, 9.66f), Vec3(0.07f, 1.66f, 9.66f),
            Color.parseColor("#EAB308"), Color.parseColor("#78350F"), 0.8f
        )

        // 2 Shuttered Blue-Trim Windows with Stone Sills, Terracotta Chajjas & Louvered Slats
        for (wx in floatArrayOf(-2.78f, 2.78f)) {
            addShadedBox(fb, cam, Vec3(wx, 2.74f, 9.66f), 1.44f, 0.14f, 0.34f, terracotta, lightDir, SurfaceMaterial.TERRACOTTA_ROOF)
            addShadedBox(fb, cam, Vec3(wx, 1.50f, 9.68f), 1.40f, 0.12f, 0.28f, copingCol, lightDir)
            addQuad(
                fb, cam,
                Vec3(wx - 0.58f, 1.56f, 9.75f), Vec3(wx + 0.58f, 1.56f, 9.75f),
                Vec3(wx + 0.58f, 2.66f, 9.75f), Vec3(wx - 0.58f, 2.66f, 9.75f),
                winColor, shutterBorder, 2.4f
            )
            for (barDx in floatArrayOf(-0.24f, 0f, 0.24f)) {
                addQuad(
                    fb, cam,
                    Vec3(wx + barDx - 0.024f, 1.56f, 9.72f), Vec3(wx + barDx + 0.024f, 1.56f, 9.72f),
                    Vec3(wx + barDx + 0.024f, 2.66f, 9.72f), Vec3(wx + barDx - 0.024f, 2.66f, 9.72f),
                    Color.parseColor("#1E293B"), Color.TRANSPARENT, 0f
                )
            }
            addQuad(
                fb, cam,
                Vec3(wx - 0.58f, 2.09f, 9.72f), Vec3(wx + 0.58f, 2.09f, 9.72f),
                Vec3(wx + 0.58f, 2.13f, 9.72f), Vec3(wx - 0.58f, 2.13f, 9.72f),
                Color.parseColor("#1E293B"), Color.TRANSPARENT, 0f
            )
            // Blue-trim left & right louvered shutters
            addQuad(
                fb, cam,
                Vec3(wx - 0.98f, 1.58f, 9.65f), Vec3(wx - 0.60f, 1.58f, 9.73f),
                Vec3(wx - 0.60f, 2.64f, 9.73f), Vec3(wx - 0.98f, 2.64f, 9.65f),
                shutterCol, shutterBorder, 1.6f
            )
            addQuad(
                fb, cam,
                Vec3(wx + 0.60f, 1.58f, 9.73f), Vec3(wx + 0.98f, 1.58f, 9.65f),
                Vec3(wx + 0.98f, 2.64f, 9.65f), Vec3(wx + 0.60f, 2.64f, 9.73f),
                shutterCol, shutterBorder, 1.6f
            )
            // Horizontal louver lines across both shutters
            for (ly in floatArrayOf(1.80f, 2.02f, 2.24f, 2.46f)) {
                addQuad(
                    fb, cam,
                    Vec3(wx - 0.94f, ly, 9.64f), Vec3(wx - 0.63f, ly, 9.72f),
                    Vec3(wx - 0.63f, ly + 0.04f, 9.72f), Vec3(wx - 0.94f, ly + 0.04f, 9.64f),
                    shutterBorder, Color.TRANSPARENT, 0f
                )
                addQuad(
                    fb, cam,
                    Vec3(wx + 0.63f, ly, 9.72f), Vec3(wx + 0.94f, ly, 9.64f),
                    Vec3(wx + 0.94f, ly + 0.04f, 9.64f), Vec3(wx + 0.63f, ly + 0.04f, 9.72f),
                    shutterBorder, Color.TRANSPARENT, 0f
                )
            }
            if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
                addLightHalo(fb, cam, Vec3(wx, 2.1f, 9.55f), 115f, Color.argb(85, 255, 200, 75))
            }
        }

        // Terracotta Flowerpots (`Gamla`) with Marigold/Tulsi foliage flanking the veranda steps
        buildTerracottaGamla3D(Vec3(-2.14f, 0f, 7.46f), 1.0f, lighting, lightDir, cam, fb)
        buildTerracottaGamla3D(Vec3(2.14f, 0f, 7.46f), 1.0f, lighting, lightDir, cam, fb)

        // Classic Desi Handpump (`Chaapa-Kal`) with wet stone base near the left side of Panchayat Bhawan
        buildHandpump3D(Vec3(-5.25f, 0f, 8.25f), timeSec, lightDir, cam, fb)

        // Parked Vintage Village Bicycle leaning near the right veranda pillar
        buildBicycle3D(Vec3(4.55f, 0f, 7.62f), timeSec, lightDir, cam, fb)

        // Panchayat Courtyard Wooden Notice Board on twin posts (right side of veranda)
        val nbX = 3.55f
        val nbZ = 7.05f
        addShadedBox(fb, cam, Vec3(nbX - 0.55f, 0.95f, nbZ), 0.10f, 1.90f, 0.10f, Color.parseColor("#5C3A1B"), lightDir)
        addShadedBox(fb, cam, Vec3(nbX + 0.55f, 0.95f, nbZ), 0.10f, 1.90f, 0.10f, Color.parseColor("#5C3A1B"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = nbX, cy = 1.56f, cz = nbZ - 0.06f,
            w = 1.38f, h = 0.86f,
            bgColor = Color.parseColor("#1E3A2F"),
            borderColor = Color.parseColor("#92400E"),
            text = "SOOCHNA",
            textColor = Color.parseColor("#FEF3C7"),
            maxFontPx = 18f
        )

        // Concrete Courtyard Pad right in front of Panchayat Bhawan veranda (Mahodiya filming layout!)
        val concretePad = if (lighting == LightingMode.NIGHT) Color.parseColor("#616770") else Color.parseColor("#CBC6BA")
        addShadedBox(fb, cam, Vec3(0f, 0.03f, 4.4f), 10.6f, 0.06f, 6.2f, concretePad, lightDir, SurfaceMaterial.COURTYARD_PAVING)

        // Authentic Collapsible Iron Grill Gate on the Left Room (x = -2.78f)
        val grillX = -2.78f
        addQuad(
            fb, cam,
            Vec3(grillX - 0.66f, 0.58f, 9.76f), Vec3(grillX + 0.66f, 0.58f, 9.76f),
            Vec3(grillX + 0.66f, 2.52f, 9.76f), Vec3(grillX - 0.66f, 2.52f, 9.76f),
            Color.parseColor("#1E293B"), Color.parseColor("#0F172A"), 2.2f
        )
        // Criss-cross iron collapsible channel bars
        for (i in 0..4) {
            val gx = grillX - 0.54f + i * 0.27f
            addQuad(
                fb, cam,
                Vec3(gx - 0.025f, 0.58f, 9.71f), Vec3(gx + 0.025f, 0.58f, 9.71f),
                Vec3(gx + 0.025f, 2.52f, 9.71f), Vec3(gx - 0.025f, 2.52f, 9.71f),
                Color.parseColor("#94A3B8"), Color.TRANSPARENT, 0f
            )
            if (i < 4) {
                addQuad(
                    fb, cam,
                    Vec3(gx, 0.72f, 9.70f), Vec3(gx + 0.27f, 1.56f, 9.70f),
                    Vec3(gx + 0.27f, 1.62f, 9.70f), Vec3(gx, 0.78f, 9.70f),
                    Color.parseColor("#CBD5E1"), Color.TRANSPARENT, 0f
                )
                addQuad(
                    fb, cam,
                    Vec3(gx + 0.27f, 0.72f, 9.70f), Vec3(gx, 1.56f, 9.70f),
                    Vec3(gx, 1.62f, 9.70f), Vec3(gx + 0.27f, 0.78f, 9.70f),
                    Color.parseColor("#CBD5E1"), Color.TRANSPARENT, 0f
                )
            }
        }

        // Pasted White Paper Notices on the Cream Plaster Veranda Wall
        val noticeSpots = listOf(-1.24f to 2.18f, -1.24f to 1.68f, 1.24f to 2.15f, 1.62f to 1.92f)
        for ((nx, ny) in noticeSpots) {
            addQuad(
                fb, cam,
                Vec3(nx - 0.16f, ny - 0.20f, 9.73f), Vec3(nx + 0.16f, ny - 0.20f, 9.73f),
                Vec3(nx + 0.16f, ny + 0.20f, 9.73f), Vec3(nx - 0.16f, ny + 0.20f, 9.73f),
                Color.parseColor("#F8FAFC"), Color.parseColor("#94A3B8"), 1.0f
            )
        }

        // Rooftop Black Sintex Water Tank perched cleanly on the Panchayat roof!
        val tankX = 2.85f
        val tankZ = 10.65f
        addShadedBox(fb, cam, Vec3(tankX, 5.02f, tankZ), 1.38f, 0.22f, 1.38f, plinthCol, lightDir)
        addCylinderPrism(fb, cam, Vec3(tankX, 5.66f, tankZ), 0.56f, 1.12f, 10, Color.parseColor("#18181B"), lightDir)
        addCylinderPrism(fb, cam, Vec3(tankX, 6.26f, tankZ), 0.34f, 0.14f, 8, Color.parseColor("#27272A"), lightDir)
        addCylinderPrism(fb, cam, Vec3(tankX, 5.55f, tankZ), 0.59f, 0.08f, 10, Color.parseColor("#3F3F46"), lightDir)
        addCylinderPrism(fb, cam, Vec3(tankX, 5.88f, tankZ), 0.59f, 0.08f, 10, Color.parseColor("#3F3F46"), lightDir)

        // Authentic Dark Main Header Signboard: "ग्राम पंचायत महोड़िया (फुलेरा)"
        addShadedBox(fb, cam, Vec3(0f, 4.54f, 7.52f), 6.20f, 0.74f, 0.12f, Color.parseColor("#0F172A"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = 0f, cy = 4.54f, cz = 7.45f,
            w = 5.96f, h = 0.60f,
            bgColor = Color.parseColor("#111827"),
            borderColor = Color.parseColor("#F8FAFC"),
            text = "ग्राम पंचायत महोड़िया (फुलेरा)",
            textColor = Color.parseColor("#F8FAFC"),
            maxFontPx = 24f
        )

        // Mounted 3D Wi-Fi Router (left of sign) & 3D CCTV Camera (right of sign)
        buildWifiRouter3D(Vec3(-3.36f, 4.18f, 7.54f), timeSec, lightDir, cam, fb)
        buildCctvCamera3D(Vec3(3.40f, 4.18f, 7.54f), timeSec, lightDir, cam, fb)

        // Authentic Mahodiya Wall Slogans: "पूरब पश्चिम साथ चलेंगे" + "स्वच्छ फुलेरा"
        addSideWallArtBadge3D(
            fb = fb, cam = cam,
            wallX = -4.34f, normalX = -1f, centerY = 2.42f, centerZ = 11.40f,
            spanZ = 2.15f, height = 0.74f,
            bgColor = Color.parseColor("#FFF8E1"),
            borderColor = Color.parseColor("#B8432A"),
            text = "पूरब पश्चिम साथ चलेंगे",
            textColor = Color.parseColor("#7C2D12"),
            maxFontPx = 19f
        )
        addSideWallArtBadge3D(
            fb = fb, cam = cam,
            wallX = 4.34f, normalX = 1f, centerY = 2.42f, centerZ = 11.40f,
            spanZ = 1.92f, height = 0.72f,
            bgColor = Color.parseColor("#FFF8E1"),
            borderColor = Color.parseColor("#1D4ED8"),
            text = "डिजिटल ग्राम",
            textColor = Color.parseColor("#1E3A8A"),
            maxFontPx = 20f
        )
        addTextSignboard3D(
            fb, cam,
            cx = -6.75f, cy = 0.90f, cz = 11.65f,
            w = 2.65f, h = 0.66f,
            bgColor = Color.parseColor("#FFF8E1"),
            borderColor = Color.parseColor("#B8432A"),
            text = "पूरब पश्चिम साथ चलेंगे",
            textColor = Color.parseColor("#7C2D12"),
            maxFontPx = 18f
        )
        addTextSignboard3D(
            fb, cam,
            cx = 6.75f, cy = 0.90f, cz = 11.65f,
            w = 2.15f, h = 0.64f,
            bgColor = Color.parseColor("#FFF8E1"),
            borderColor = Color.parseColor("#15803D"),
            text = "स्वच्छ फुलेरा",
            textColor = Color.parseColor("#15803D"),
            maxFontPx = 20f
        )

        // Warm glowing night lanterns & window light halos on Panchayat Bhawan at Night / Evening
        if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
            val glowAlpha = if (lighting == LightingMode.NIGHT) 168 else 78
            addLightHalo(fb, cam, Vec3(-2.78f, 2.12f, 9.55f), 175f, Color.argb(glowAlpha, 255, 208, 92))
            addLightHalo(fb, cam, Vec3(2.78f, 2.12f, 9.55f), 175f, Color.argb(glowAlpha, 255, 208, 92))
            addShadedBox(fb, cam, Vec3(0f, 3.68f, 8.20f), 0.14f, 0.34f, 0.14f, Color.parseColor("#92400E"), lightDir)
            addLightHalo(fb, cam, Vec3(0f, 3.44f, 8.15f), 220f, Color.argb((glowAlpha * 1.05f).toInt().coerceAtMost(195), 255, 198, 76))
        }

        // Authentic Stepped Circular Flag Chabutra on front-left + Indian Tricolor Flagpole
        val flagX = -4.10f
        val flagZ = 6.35f
        addProjectedGroundShadow(fb, cam, flagX - 0.95f, flagZ - 0.95f, 1.90f, 1.90f, lightDir, 44)
        addCylinderPrism(fb, cam, Vec3(flagX, 0.12f, flagZ), 0.96f, 0.24f, 12, terracotta, lightDir, SurfaceMaterial.RED_BRICK)
        addCylinderPrism(fb, cam, Vec3(flagX, 0.32f, flagZ), 0.68f, 0.22f, 12, copingCol, lightDir)
        addCylinderPrism(fb, cam, Vec3(flagX, 0.50f, flagZ), 0.42f, 0.18f, 10, Color.parseColor("#FFFFFF"), lightDir)
        addCylinderPrism(fb, cam, Vec3(flagX, 3.08f, flagZ), 0.055f, 5.05f, 6, Color.parseColor("#F1F5F9"), lightDir)
        val fyTop = 5.56f
        val fLen = 1.44f
        val stripeH = 0.24f
        val stripeCols = intArrayOf(Color.parseColor("#FF9933"), Color.parseColor("#FFFFFF"), Color.parseColor("#138808"))
        val flagSegments = 5
        for (sIdx in 0..2) {
            val y1Base = fyTop - sIdx * stripeH
            val y0Base = y1Base - stripeH
            for (seg in 0 until flagSegments) {
                val f0 = seg.toFloat() / flagSegments
                val f1 = (seg + 1).toFloat() / flagSegments
                val x0 = flagX + 0.05f + fLen * f0
                val x1 = flagX + 0.05f + fLen * f1
                val wy0 = sin(timeSec * 5.2f - f0 * 4.4f) * (0.015f + 0.12f * f0)
                val wy1 = sin(timeSec * 5.2f - f1 * 4.4f) * (0.015f + 0.12f * f1)
                val wz0 = cos(timeSec * 5.2f - f0 * 4.4f) * (0.03f + 0.14f * f0) - 0.06f * f0
                val wz1 = cos(timeSec * 5.2f - f1 * 4.4f) * (0.03f + 0.14f * f1) - 0.06f * f1
                val foldShade = 0.90f + 0.12f * cos(timeSec * 5.2f - (f0 + f1) * 2.2f)
                val baseCol = stripeCols[sIdx]
                val segColor = Color.rgb(
                    (Color.red(baseCol) * foldShade).toInt().coerceIn(0, 255),
                    (Color.green(baseCol) * foldShade).toInt().coerceIn(0, 255),
                    (Color.blue(baseCol) * foldShade).toInt().coerceIn(0, 255)
                )
                addQuad(
                    fb, cam,
                    Vec3(x0, y0Base + wy0, flagZ + wz0),
                    Vec3(x1, y0Base + wy1, flagZ + wz1),
                    Vec3(x1, y1Base + wy1, flagZ + wz1),
                    Vec3(x0, y1Base + wy0, flagZ + wz0),
                    segColor, Color.argb(38, 20, 20, 30), 0.5f
                )
            }
        }
        val chakraWaveY = sin(timeSec * 5.2f - 2.2f) * 0.075f
        val chakraWaveZ = cos(timeSec * 5.2f - 2.2f) * 0.09f - 0.04f
        addShadedSphere(
            fb, cam,
            center = Vec3(flagX + 0.05f + fLen * 0.50f, fyTop - stripeH * 1.5f + chakraWaveY, flagZ + chakraWaveZ - 0.02f),
            radiusX = 0.095f,
            radiusY = 0.095f,
            litColor = Color.parseColor("#1D4ED8"),
            midColor = Color.parseColor("#1E3A8A"),
            shadeColor = Color.parseColor("#172554"),
            lightDir = lightDir,
            outlineColor = Color.TRANSPARENT
        )

        // Working Handpump right beside the Panchayat Courtyard Flag Chabutra!
        buildHandpump3D(Vec3(4.55f, 0f, 6.25f), timeSec, lightDir, cam, fb)
        buildWaterBucket3D(Vec3(4.20f, 0f, 5.75f), lightDir, cam, fb)

        // Lush Multi-Clustered 3D Neem & Mango Trees framing the Panchayat compound
        buildStylized3DTree(Vec3(-7.2f, 0f, 10.3f), 1.24f, lighting, timeSec, lightDir, cam, fb)
        buildStylized3DTree(Vec3(7.4f, 0f, 10.7f), 1.16f, lighting, timeSec + 1.3f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(-11.4f, 0f, 14.8f), 1.05f, lighting, timeSec + 2.1f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(11.6f, 0f, 15.2f), 1.02f, lighting, timeSec + 0.8f, lightDir, cam, fb)
    }

    /**
     * Zone 2 — Panchayat Office Interior (Full 3D Room):
     * Cream plaster walls, floor tiles, Sachiv Ji's wooden desk, red-ribbon govt files,
     * grey steel almirah, wall notice board, spinning ceiling fan, and chairs ready for sitting!
     */
    private fun buildPanchayatOfficeInterior3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val wallBack = if (lighting == LightingMode.NIGHT) Color.parseColor("#7A6F5A") else Color.parseColor("#ECE0C6")
        val wallSide = if (lighting == LightingMode.NIGHT) Color.parseColor("#6B614D") else Color.parseColor("#DFD1B4")
        val dadoCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#3B5546") else Color.parseColor("#5C826D")
        val floorCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#595652") else Color.parseColor("#B9B2A6")
        val ceilingCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#4F4B43") else Color.parseColor("#DDD7CB")

        // Floor, ceiling, back wall & side walls forming an authentic enclosed 3D office room
        addShadedBox(fb, cam, Vec3(0f, -0.05f, 4.4f), 11.4f, 0.10f, 9.6f, floorCol, lightDir, SurfaceMaterial.COURTYARD_PAVING)
        addShadedBox(fb, cam, Vec3(0f, 4.60f, 4.4f), 11.4f, 0.16f, 9.6f, ceilingCol, lightDir)
        addShadedBox(fb, cam, Vec3(0f, 2.30f, 8.6f), 11.4f, 4.65f, 0.35f, wallBack, lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedBox(fb, cam, Vec3(0f, 0.65f, 8.40f), 11.3f, 1.30f, 0.08f, dadoCol, lightDir)
        addShadedBox(fb, cam, Vec3(-5.6f, 2.30f, 4.4f), 0.35f, 4.65f, 9.6f, wallSide, lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedBox(fb, cam, Vec3(5.6f, 2.30f, 4.4f), 0.35f, 4.65f, 9.6f, wallSide, lightDir, SurfaceMaterial.PLASTER_WALL)

        // Barred Office Window looking out to Phulera sky on left back wall
        val winSky = if (lighting == LightingMode.NIGHT) Color.parseColor("#1E293B") else Color.parseColor("#7DD3FC")
        addQuad(
            fb, cam,
            Vec3(-3.75f, 1.75f, 8.38f), Vec3(-2.15f, 1.75f, 8.38f),
            Vec3(-2.15f, 3.15f, 8.38f), Vec3(-3.75f, 3.15f, 8.38f),
            winSky, Color.parseColor("#3E2723"), 3.0f
        )
        for (bx in floatArrayOf(-3.35f, -2.95f, -2.55f)) {
            addQuad(
                fb, cam,
                Vec3(bx - 0.03f, 1.75f, 8.34f), Vec3(bx + 0.03f, 1.75f, 8.34f),
                Vec3(bx + 0.03f, 3.15f, 8.34f), Vec3(bx - 0.03f, 3.15f, 8.34f),
                Color.parseColor("#1E293B"), Color.TRANSPARENT, 0f
            )
        }

        // Official Wall Notice Board centered behind Sachiv Ji's desk
        addTextSignboard3D(
            fb, cam,
            cx = 0.0f, cy = 2.95f, cz = 8.35f,
            w = 3.25f, h = 1.05f,
            bgColor = Color.parseColor("#14532D"),
            borderColor = Color.parseColor("#78350F"),
            text = "ग्राम पंचायत कार्यालय फुलेरा",
            textColor = Color.parseColor("#FEF9C3"),
            maxFontPx = 22f
        )

        // Tall Grey Sarkari Steel Almirah against right back wall with file stacks inside/on top
        addProjectedGroundShadow(fb, cam, 2.95f, 6.75f, 1.65f, 1.15f, lightDir, 44)
        addShadedBox(fb, cam, Vec3(3.75f, 1.48f, 7.35f), 1.45f, 2.96f, 0.92f, Color.parseColor("#64748B"), lightDir)
        addQuad(
            fb, cam,
            Vec3(3.73f, 0.12f, 6.87f), Vec3(3.77f, 0.12f, 6.87f),
            Vec3(3.77f, 2.86f, 6.87f), Vec3(3.73f, 2.86f, 6.87f),
            Color.parseColor("#1E293B"), Color.TRANSPARENT, 0f
        )
        addShadedBox(fb, cam, Vec3(3.60f, 1.50f, 6.84f), 0.07f, 0.24f, 0.06f, Color.parseColor("#CBD5E1"), lightDir)
        addShadedBox(fb, cam, Vec3(3.90f, 1.50f, 6.84f), 0.07f, 0.24f, 0.06f, Color.parseColor("#CBD5E1"), lightDir)
        // Stacked red-ribbon government files on top of steel almirah
        addShadedBox(fb, cam, Vec3(3.65f, 3.05f, 7.35f), 0.58f, 0.18f, 0.44f, Color.parseColor("#B91C1C"), lightDir)
        addShadedBox(fb, cam, Vec3(3.72f, 3.22f, 7.35f), 0.54f, 0.16f, 0.42f, Color.parseColor("#D97706"), lightDir)

        // Spinning 3-Blade Indoor Ceiling Fan
        val fanY = 4.02f
        val fanZ = 4.55f
        addCylinderPrism(fb, cam, Vec3(0f, 4.30f, fanZ), 0.05f, 0.55f, 6, Color.parseColor("#334155"), lightDir)
        addCylinderPrism(fb, cam, Vec3(0f, fanY, fanZ), 0.26f, 0.14f, 8, Color.parseColor("#78350F"), lightDir)
        val fanAngle = timeSec * 8.5f
        for (b in 0..2) {
            val a = fanAngle + b * (2f * PI.toFloat() / 3f)
            val bx = cos(a) * 0.85f
            val bz = sin(a) * 0.85f
            addQuad(
                fb, cam,
                Vec3(0f, fanY, fanZ),
                Vec3(bx - sin(a) * 0.14f, fanY, fanZ + bz + cos(a) * 0.14f),
                Vec3(bx * 1.15f, fanY, fanZ + bz * 1.15f),
                Vec3(bx + sin(a) * 0.14f, fanY, fanZ + bz - cos(a) * 0.14f),
                Color.parseColor("#B45309"), Color.parseColor("#451A03"), 1.0f
            )
        }

        // Sachiv Ji's Wooden Desk + Stacked Government Files + 3D Chairs ready for sitting!
        buildOfficeDesk3D(Vec3(0f, 0f, 4.55f), timeSec, lightDir, cam, fb)
        addShadedBox(fb, cam, Vec3(-0.72f, 1.16f, 4.50f), 0.44f, 0.14f, 0.34f, Color.parseColor("#DC2626"), lightDir)
        addShadedBox(fb, cam, Vec3(-0.70f, 1.29f, 4.50f), 0.40f, 0.12f, 0.32f, Color.parseColor("#F59E0B"), lightDir)
        buildVipChair3D(Vec3(0f, 0f, 5.70f), broken = false, collapseProgress = 0f, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)
        buildVipChair3D(Vec3(-2.25f, 0f, 3.25f), broken = false, collapseProgress = 0f, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)
        buildVipChair3D(Vec3(2.25f, 0f, 3.25f), broken = false, collapseProgress = 0f, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)

        // Warm indoor tube light / lamp halo
        addLightHalo(fb, cam, Vec3(0f, 4.25f, 5.4f), 260f, Color.argb(if (lighting == LightingMode.NIGHT) 140 else 65, 255, 244, 210))
    }

    /**
     * Zone 3 — Pradhan Ji's House & Aangan:
     * Traditional village house with wooden veranda, open aangan courtyard, woven charpai cots,
     * lush neem tree, terracotta matkas, and courtyard chairs.
     */
    private fun buildPradhanHouseAangan3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val houseWall = if (lighting == LightingMode.NIGHT) Color.parseColor("#7D6346") else Color.parseColor("#EED6AC")
        val terracotta = if (lighting == LightingMode.NIGHT) Color.parseColor("#70321E") else Color.parseColor("#C2512D")
        val woodPillar = if (lighting == LightingMode.NIGHT) Color.parseColor("#472C1A") else Color.parseColor("#7A4A28")
        val aanganPad = if (lighting == LightingMode.NIGHT) Color.parseColor("#6B5A48") else Color.parseColor("#D6BE9B")

        // Open Aangan Courtyard Pad
        addShadedBox(fb, cam, Vec3(0f, 0.04f, 4.2f), 11.2f, 0.08f, 7.0f, aanganPad, lightDir, SurfaceMaterial.COURTYARD_PAVING)
        // Low Aangan boundary wall
        addShadedBox(fb, cam, Vec3(-6.2f, 0.58f, 6.2f), 0.42f, 1.16f, 6.8f, terracotta, lightDir, SurfaceMaterial.RED_BRICK)
        addShadedBox(fb, cam, Vec3(6.2f, 0.58f, 6.2f), 0.42f, 1.16f, 6.8f, terracotta, lightDir, SurfaceMaterial.RED_BRICK)

        // Main Pradhan Ji House Body + Wooden Veranda Roof
        addProjectedGroundShadow(fb, cam, -5.2f, 7.6f, 10.4f, 5.2f, lightDir, 58)
        addShadedBox(fb, cam, Vec3(0f, 0.26f, 10.2f), 9.6f, 0.52f, 4.6f, Color.parseColor("#A68A68"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 2.30f, 11.2f), 9.0f, 3.60f, 3.2f, houseWall, lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedBox(fb, cam, Vec3(0f, 4.18f, 9.6f), 10.1f, 0.30f, 5.5f, terracotta, lightDir, SurfaceMaterial.TERRACOTTA_ROOF)
        addShadedPyramid(fb, cam, Vec3(0f, 5.25f, 11.2f), 9.6f, 1.85f, terracotta, lightDir, SurfaceMaterial.TERRACOTTA_ROOF)

        // Carved Wooden Veranda Pillars
        for (px in floatArrayOf(-4.1f, -1.7f, 1.7f, 4.1f)) {
            addShadedBox(fb, cam, Vec3(px, 2.24f, 7.95f), 0.28f, 3.45f, 0.28f, woodPillar, lightDir, SurfaceMaterial.WOOD_DOOR)
        }
        // Main Wooden Doorway + Festive Marigold Toran
        addQuad(
            fb, cam,
            Vec3(-0.76f, 0.52f, 9.58f), Vec3(0.76f, 0.52f, 9.58f),
            Vec3(0.76f, 2.66f, 9.58f), Vec3(-0.76f, 2.66f, 9.58f),
            Color.parseColor("#5D3418"), Color.parseColor("#2A1508"), 2.2f, material = SurfaceMaterial.WOOD_DOOR
        )
        addTextSignboard3D(
            fb, cam,
            cx = 0f, cy = 3.55f, cz = 7.75f,
            w = 3.8f, h = 0.52f,
            bgColor = Color.parseColor("#FEF3C7"),
            borderColor = Color.parseColor("#B45309"),
            text = "प्रधान जी निवास",
            textColor = Color.parseColor("#7C2D12"),
            maxFontPx = 22f
        )

        // Woven Charpais, Traditional Tulsi Chaura Shrine, Courtyard Chairs, Earthen Matkas & Shade Neem Tree
        buildCharpai3D(Vec3(-3.1f, 0f, 5.4f), lightDir, cam, fb)
        // Tulsi Chaura pedestal with vibrant green Tulsi plant in Pradhan Ji's Aangan!
        addShadedBox(fb, cam, Vec3(0.15f, 0.34f, 6.35f), 0.92f, 0.68f, 0.92f, terracotta, lightDir, SurfaceMaterial.RED_BRICK)
        addShadedBox(fb, cam, Vec3(0.15f, 0.76f, 6.35f), 0.72f, 0.24f, 0.72f, Color.parseColor("#FFF8E1"), lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedSphere(
            fb, cam,
            center = Vec3(0.15f, 1.12f, 6.35f),
            radiusX = 0.36f, radiusY = 0.30f,
            litColor = Color.parseColor("#4ADE80"),
            midColor = Color.parseColor("#22C55E"),
            shadeColor = Color.parseColor("#166534"),
            lightDir = lightDir
        )
        buildVipChair3D(Vec3(2.8f, 0f, 5.2f), broken = false, collapseProgress = 0f, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)
        buildTerracottaMatka3D(Vec3(-4.8f, 0f, 6.8f), 1.05f, lightDir, cam, fb)
        buildTerracottaMatka3D(Vec3(-4.2f, 0f, 7.2f), 0.85f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(5.6f, 0f, 7.8f), 1.32f, lighting, timeSec + 0.4f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(-6.8f, 0f, 10.6f), 1.12f, lighting, timeSec + 1.2f, lightDir, cam, fb)
    }

    /**
     * Zone 4 — Phulera Shiva Mandir & Chowk:
     * Traditional village temple with stepped stone platform, tiered shikhara dome, saffron flag,
     * entrance steps, hanging brass bell, and paved chowk courtyard.
     */
    private fun buildShivaMandirChowk3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val chowkStone = if (lighting == LightingMode.NIGHT) Color.parseColor("#5B5854") else Color.parseColor("#D5C7B2")
        addShadedBox(fb, cam, Vec3(0f, 0.04f, 4.4f), 12.2f, 0.08f, 7.4f, chowkStone, lightDir, SurfaceMaterial.COURTYARD_PAVING)
        buildShivaMandirLandmark3D(Vec3(0f, 0f, 10.2f), 1.18f, lighting, timeSec, lightDir, cam, fb)
        buildTerracottaGamla3D(Vec3(-2.6f, 0f, 6.8f), 1.05f, lighting, lightDir, cam, fb)
        buildTerracottaGamla3D(Vec3(2.6f, 0f, 6.8f), 1.05f, lighting, lightDir, cam, fb)
        buildWoodenBench3D(Vec3(-4.2f, 0f, 5.6f), lightDir, cam, fb)
        buildStylized3DTree(Vec3(-6.4f, 0f, 9.8f), 1.22f, lighting, timeSec + 0.5f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(6.6f, 0f, 9.6f), 1.18f, lighting, timeSec + 1.6f, lightDir, cam, fb)
    }

    private fun buildShivaMandirLandmark3D(
        base: Vec3,
        scale: Float,
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val stoneCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#8A765C") else Color.parseColor("#F5DFBA")
        val saffronCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#9A4A18") else Color.parseColor("#EA580C")
        val redBand = if (lighting == LightingMode.NIGHT) Color.parseColor("#7A281E") else Color.parseColor("#C2410C")
        val plinthCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#6B5C4E") else Color.parseColor("#B59E84")
        val goldCol = Color.parseColor("#F59E0B")

        addProjectedGroundShadow(fb, cam, base.x - 3.6f * scale, base.z - 2.6f * scale, 7.2f * scale, 5.6f * scale, lightDir, 56)
        // Stepped platform & entrance stairs
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.34f * scale, base.z), 6.2f * scale, 0.68f * scale, 4.8f * scale, plinthCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.14f * scale, base.z - 2.75f * scale), 2.4f * scale, 0.28f * scale, 0.72f * scale, plinthCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.36f * scale, base.z - 2.38f * scale), 2.1f * scale, 0.34f * scale, 0.55f * scale, stoneCol, lightDir)

        // Sanctum Garbhagriha Body + Mandapa Pillars
        addShadedBox(fb, cam, Vec3(base.x, base.y + 2.10f * scale, base.z + 0.35f * scale), 4.2f * scale, 2.85f * scale, 3.5f * scale, stoneCol, lightDir, SurfaceMaterial.PLASTER_WALL)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 3.56f * scale, base.z + 0.35f * scale), 4.6f * scale, 0.28f * scale, 3.9f * scale, redBand, lightDir)
        for (px in floatArrayOf(-1.65f, 1.65f)) {
            addShadedBox(fb, cam, Vec3(base.x + px * scale, base.y + 1.98f * scale, base.z - 1.75f * scale), 0.34f * scale, 2.60f * scale, 0.34f * scale, stoneCol, lightDir)
        }
        addShadedBox(fb, cam, Vec3(base.x, base.y + 3.42f * scale, base.z - 1.55f * scale), 4.1f * scale, 0.26f * scale, 1.3f * scale, saffronCol, lightDir)

        // Hanging Brass Temple Bell swinging gently under Mandapa arch!
        val bellSwing = sin(timeSec * 2.2f) * 0.08f * scale
        addCylinderPrism(fb, cam, Vec3(base.x + bellSwing, base.y + 2.95f * scale, base.z - 1.65f * scale), 0.03f * scale, 0.65f * scale, 6, Color.parseColor("#78350F"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + bellSwing, base.y + 2.52f * scale, base.z - 1.65f * scale), 0.20f * scale, 0.30f * scale, 8, goldCol, lightDir)

        // Inner Sanctum Archway + Warm Diya Glow
        addQuad(
            fb, cam,
            Vec3(base.x - 0.72f * scale, base.y + 0.68f * scale, base.z - 1.42f * scale),
            Vec3(base.x + 0.72f * scale, base.y + 0.68f * scale, base.z - 1.42f * scale),
            Vec3(base.x + 0.72f * scale, base.y + 2.45f * scale, base.z - 1.42f * scale),
            Vec3(base.x - 0.72f * scale, base.y + 2.45f * scale, base.z - 1.42f * scale),
            Color.parseColor("#3B160E"), Color.parseColor("#F59E0B"), 2.0f
        )
        addLightHalo(fb, cam, Vec3(base.x, base.y + 1.55f * scale, base.z - 1.25f * scale), 120f * scale, Color.argb(if (lighting == LightingMode.NIGHT) 165 else 72, 255, 190, 70))

        // Tiered Curved Shikhara Dome Spire + Golden Kalash + Fluttering Saffron Dhwaj Flag
        addShadedBox(fb, cam, Vec3(base.x, base.y + 4.10f * scale, base.z + 0.35f * scale), 3.3f * scale, 0.85f * scale, 2.9f * scale, stoneCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 4.86f * scale, base.z + 0.35f * scale), 2.5f * scale, 0.75f * scale, 2.2f * scale, saffronCol, lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x, base.y + 6.15f * scale, base.z + 0.35f * scale), 2.3f * scale, 1.95f * scale, saffronCol, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 7.22f * scale, base.z + 0.35f * scale), 0.22f * scale, 0.34f * scale, 8, goldCol, lightDir)
        // Saffron Flagpole & fluttering triangular dhwaj
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 7.82f * scale, base.z + 0.35f * scale), 0.04f * scale, 1.15f * scale, 6, goldCol, lightDir)
        val wave = sin(timeSec * 5.0f) * 0.14f * scale
        addQuad(
            fb, cam,
            Vec3(base.x, base.y + 7.85f * scale, base.z + 0.35f * scale),
            Vec3(base.x + 1.10f * scale, base.y + 8.12f * scale + wave, base.z + 0.35f * scale),
            Vec3(base.x + 1.05f * scale, base.y + 8.20f * scale + wave, base.z + 0.35f * scale),
            Vec3(base.x, base.y + 8.38f * scale, base.z + 0.35f * scale),
            Color.parseColor("#FF6B00"), Color.parseColor("#9A3412"), 0.8f
        )
    }

    /**
     * Zone 5 — Iconic Phulera Water Tanki & Market Road:
     * Tall overhead concrete Water Tanki with zigzag stairs, bustling Chai/Jalebi stall,
     * wooden electric poles with sagging wires, and dusty village market road!
     */
    private fun buildWaterTankiMarket3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val roadCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#574A3E") else Color.parseColor("#C8A87E")
        addShadedBox(fb, cam, Vec3(0f, 0.03f, 4.4f), 14.5f, 0.06f, 5.2f, roadCol, lightDir, SurfaceMaterial.SOIL_GROUND)

        // Hero Iconic Overhead Concrete Water Tanki with Zigzag Concrete Stairs
        buildWaterTank3D(Vec3(-3.8f, 0f, 11.4f), lightDir, cam, fb)
        // Zigzag Concrete Stairs climbing the right column of the Water Tanki
        val stairCol = Color.parseColor("#CBD5E1")
        for (step in 0..4) {
            val sy = 0.85f + step * 1.10f
            val dir = if (step % 2 == 0) 1f else -1f
            addShadedBox(fb, cam, Vec3(-2.15f + dir * 0.25f, sy, 10.65f), 0.95f, 0.14f, 0.42f, stairCol, lightDir)
        }

        // Bustling Chai & Jalebi Market Stall right beside the market road
        buildJalebiStall3D(Vec3(3.6f, 0f, 8.6f), timeSec, lightDir, cam, fb, includeBenches = true)
        buildBicycle3D(Vec3(0.75f, 0f, 7.6f), timeSec, lightDir, cam, fb)
        buildWoodenHandcart3D(Vec3(7.4f, 0f, 8.2f), lightDir, cam, fb)
        buildStylized3DTree(Vec3(-7.6f, 0f, 10.2f), 1.15f, lighting, timeSec + 0.7f, lightDir, cam, fb)
        buildStylized3DTree(Vec3(8.8f, 0f, 11.6f), 1.10f, lighting, timeSec + 1.8f, lightDir, cam, fb)
    }

    /**
     * Renders a single user-editable 3D prop/furniture item (`EditableStageProp`) at exact `(x, z, scale)`.
     */
    private fun buildEditableStageProp3D(
        prop: EditableStageProp,
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val base = Vec3(prop.x, 0f, prop.z)
        val s = prop.scale.coerceIn(0.5f, 1.8f)
        when (prop.propType.trim().lowercase()) {
            "vip_chair", "chair" -> buildVipChair3D(base, broken = false, collapseProgress = 0f, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)
            "office_desk", "table" -> buildOfficeDesk3D(base, timeSec, lightDir, cam, fb)
            "charpai" -> buildCharpai3D(base, lightDir, cam, fb)
            "solar_panel" -> buildSolarPanel3D(base, timeSec, lightDir, cam, fb)
            "matka" -> buildTerracottaMatka3D(base, s, lightDir, cam, fb)
            "handpump" -> buildHandpump3D(base, timeSec, lightDir, cam, fb)
            "tea_kettle" -> buildTeaKettle3D(base, timeSec, lightDir, cam, fb)
            "chai_cup" -> {
                // Kulhad tea cup resting on a small village wooden stool so it stands visibly on the ground plane
                addProjectedGroundShadow(fb, cam, base.x - 0.35f * s, base.z - 0.35f * s, 0.7f * s, 0.7f * s, lightDir, 36)
                addShadedBox(fb, cam, Vec3(base.x, 0.34f * s, base.z), 0.55f * s, 0.68f * s, 0.55f * s, Color.parseColor("#8B5A2B"), lightDir)
                addCylinderPrism(fb, cam, Vec3(base.x, 0.84f * s, base.z), 0.14f * s, 0.28f * s, 8, Color.parseColor("#C86432"), lightDir)
                val steamY = 1.08f * s + ((timeSec * 0.4f) % 0.3f)
                addLightHalo(fb, cam, Vec3(base.x, steamY, base.z), 30f * s, Color.argb(90, 245, 245, 245))
            }
            "govt_file", "govt_files" -> {
                // Stack of official red-ribbon government files on a small wooden side table
                addProjectedGroundShadow(fb, cam, base.x - 0.45f * s, base.z - 0.35f * s, 0.9f * s, 0.7f * s, lightDir, 36)
                addShadedBox(fb, cam, Vec3(base.x, 0.36f * s, base.z), 0.78f * s, 0.72f * s, 0.58f * s, Color.parseColor("#7A4A28"), lightDir)
                addShadedBox(fb, cam, Vec3(base.x, 0.78f * s, base.z), 0.46f * s, 0.14f * s, 0.34f * s, Color.parseColor("#B91C1C"), lightDir)
                addShadedBox(fb, cam, Vec3(base.x + 0.03f, 0.92f * s, base.z), 0.42f * s, 0.12f * s, 0.32f * s, Color.parseColor("#F59E0B"), lightDir)
            }
            else -> buildVipChair3D(base, broken = false, collapseProgress = 0f, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)
        }
    }

    private fun buildTerracottaMatka3D(
        base: Vec3,
        scale: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val clayLit = Color.parseColor("#D87247")
        val clayMid = Color.parseColor("#B5522C")
        val clayDark = Color.parseColor("#7A3117")
        val standCol = Color.parseColor("#6E482A")
        addProjectedGroundShadow(fb, cam, base.x - 0.34f * scale, base.z - 0.30f * scale, 0.68f * scale, 0.60f * scale, lightDir, 44)
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.09f * scale, base.z), 0.22f * scale, 0.18f * scale, 8, standCol, lightDir)
        addShadedSphere(
            fb, cam,
            center = Vec3(base.x, base.y + 0.42f * scale, base.z),
            radiusX = 0.28f * scale,
            radiusY = 0.26f * scale,
            litColor = clayLit,
            midColor = clayMid,
            shadeColor = clayDark,
            lightDir = lightDir,
            outlineColor = Color.argb(95, 52, 20, 10)
        )
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.68f * scale, base.z), 0.14f * scale, 0.12f * scale, 8, clayMid, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.74f * scale, base.z), 0.18f * scale, 0.05f * scale, 8, clayLit, lightDir)
    }

    /**
     * Authentic Terracotta Clay Flowerpot (`Gamla`) with rim collar, lush Tulsi/Marigold foliage,
     * and bright saffron blooms flanking the Panchayat Bhawan steps.
     */
    private fun buildTerracottaGamla3D(
        base: Vec3,
        scale: Float,
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val clay = if (lighting == LightingMode.NIGHT) Color.parseColor("#7A3A20") else Color.parseColor("#C75B32")
        val clayRim = if (lighting == LightingMode.NIGHT) Color.parseColor("#8F482B") else Color.parseColor("#DE7245")
        val leafLit = if (lighting == LightingMode.NIGHT) Color.parseColor("#2B623D") else Color.parseColor("#54AE43")
        val leafMid = if (lighting == LightingMode.NIGHT) Color.parseColor("#1D4A2E") else Color.parseColor("#2E7D34")
        val leafDark = if (lighting == LightingMode.NIGHT) Color.parseColor("#122D1C") else Color.parseColor("#1A4F22")
        addProjectedGroundShadow(fb, cam, base.x - 0.36f * scale, base.z - 0.30f * scale, 0.72f * scale, 0.60f * scale, lightDir, 42)
        // Tapered terracotta pot body + wide lip rim
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.22f * scale, base.z), 0.20f * scale, 0.44f * scale, 8, clay, lightDir, SurfaceMaterial.TERRACOTTA_ROOF)
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.44f * scale, base.z), 0.25f * scale, 0.09f * scale, 8, clayRim, lightDir)
        // Lush foliage puffs + marigold blossoms
        val bushOffsets = arrayOf(
            Vec3(0f, 0.68f, 0f) to 0.24f,
            Vec3(-0.14f, 0.62f, -0.06f) to 0.18f,
            Vec3(0.15f, 0.64f, -0.05f) to 0.19f
        )
        for ((off, rad) in bushOffsets) {
            addShadedSphere(
                fb, cam,
                center = Vec3(base.x + off.x * scale, base.y + off.y * scale, base.z + off.z * scale),
                radiusX = rad * scale,
                radiusY = rad * 0.85f * scale,
                litColor = leafLit,
                midColor = leafMid,
                shadeColor = leafDark,
                lightDir = lightDir,
                outlineColor = Color.argb(44, 14, 34, 16)
            )
        }
        val bloomCol = Color.parseColor("#F59E0B")
        val bloomLit = Color.parseColor("#FDE047")
        val bloomShade = Color.parseColor("#B45309")
        for (bo in arrayOf(Vec3(-0.09f, 0.78f, -0.14f), Vec3(0.10f, 0.74f, -0.12f), Vec3(0.0f, 0.86f, -0.06f))) {
            addShadedSphere(
                fb, cam,
                center = Vec3(base.x + bo.x * scale, base.y + bo.y * scale, base.z + bo.z * scale),
                radiusX = 0.058f * scale,
                radiusY = 0.058f * scale,
                litColor = bloomLit,
                midColor = bloomCol,
                shadeColor = bloomShade,
                lightDir = lightDir,
                outlineColor = Color.TRANSPARENT
            )
        }
    }

    private fun addRoadsideGrassTuft3D(
        base: Vec3,
        scale: Float,
        lighting: LightingMode,
        timeSec: Float,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val sway = sin(timeSec * 2.0f + base.x) * 0.04f
        val bladeDark = when (lighting) {
            LightingMode.NIGHT -> Color.parseColor("#183620")
            LightingMode.EVENING -> Color.parseColor("#385823")
            else -> Color.parseColor("#3B7A2C")
        }
        val bladeLit = when (lighting) {
            LightingMode.NIGHT -> Color.parseColor("#244E30")
            LightingMode.EVENING -> Color.parseColor("#5C7F2E")
            else -> Color.parseColor("#67A83B")
        }
        val offsets = arrayOf(-0.18f to 0.36f, -0.05f to 0.48f, 0.08f to 0.42f, 0.20f to 0.32f)
        for ((idx, pair) in offsets.withIndex()) {
            val bx = base.x + pair.first * scale
            val h = pair.second * scale
            val lean = (pair.first * 0.65f + sway) * scale
            addLitTriIfVisible(
                fb, cam,
                Vec3(bx - 0.06f * scale, base.y, base.z),
                Vec3(bx + 0.06f * scale, base.y, base.z),
                Vec3(bx + lean, base.y + h, base.z),
                Vec3(0f, 0.3f, -0.95f),
                if (idx % 2 == 0) bladeDark else bladeLit,
                Vec3(0f, 1f, 0f),
                Color.TRANSPARENT
            )
        }
    }

    private fun buildVillageChaupal3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val brickCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#683226") else Color.parseColor("#B85038")
        val trimCol = Color.parseColor("#E5C79B")
        val leafDark = if (lighting == LightingMode.NIGHT) Color.parseColor("#183E26") else Color.parseColor("#1F6B36")
        val leafLit = if (lighting == LightingMode.NIGHT) Color.parseColor("#245938") else Color.parseColor("#359448")
        val trunkCol = Color.parseColor("#6E4427")

        // Wide shadow under Banyan & Chabutra
        addProjectedGroundShadow(fb, cam, -3.4f, 6.2f, 6.8f, 4.8f, lightDir, 80)

        // Circular / 10-sided textured red-brick Chabutra platform around Banyan tree
        addCylinderPrism(fb, cam, Vec3(0.2f, 0.26f, 8.6f), 2.7f, 0.52f, 10, brickCol, lightDir, SurfaceMaterial.RED_BRICK)
        addCylinderPrism(fb, cam, Vec3(0.2f, 0.55f, 8.6f), 2.82f, 0.10f, 10, trimCol, lightDir)

        // Thick gnarled Banyan trunk + branch forks
        addShadedBox(fb, cam, Vec3(0.2f, 2.0f, 8.8f), 0.95f, 3.2f, 0.95f, trunkCol, lightDir)
        addShadedBox(fb, cam, Vec3(-0.7f, 3.4f, 8.7f), 1.3f, 0.36f, 0.42f, trunkCol, lightDir)
        addShadedBox(fb, cam, Vec3(1.1f, 3.5f, 8.7f), 1.3f, 0.36f, 0.42f, trunkCol, lightDir)

        // Hanging aerial prop roots swaying gently
        val sway = sin(timeSec * 1.6f) * 0.08f
        for (rx in floatArrayOf(-2.0f, -1.25f, 1.35f, 2.25f)) {
            addQuad(
                fb, cam,
                Vec3(rx - 0.05f, 1.3f, 8.4f), Vec3(rx + 0.05f, 1.3f, 8.4f),
                Vec3(rx + 0.05f + sway, 3.8f, 8.4f), Vec3(rx - 0.05f + sway, 3.8f, 8.4f),
                Color.parseColor("#5A371E"), Color.argb(80, 20, 12, 8), 1f
            )
        }

        // Lush organic multi-clustered 3D Banyan canopy spheres (zero boxy edges!)
        val leafMid = if (lighting == LightingMode.NIGHT) Color.parseColor("#1D4B2E") else Color.parseColor("#2B7F3D")
        val leafWarm = if (lighting == LightingMode.NIGHT) Color.parseColor("#2D6841") else Color.parseColor("#54B34E")
        val banyanClusters = listOf(
            Triple(Vec3(0.2f + sway * 0.6f, 4.75f, 8.75f), 2.05f, Triple(leafWarm, leafMid, leafDark)),
            Triple(Vec3(-1.85f + sway, 4.18f, 8.45f), 1.52f, Triple(leafWarm, leafLit, leafDark)),
            Triple(Vec3(2.20f + sway, 4.22f, 8.45f), 1.56f, Triple(leafWarm, leafLit, leafDark)),
            Triple(Vec3(-0.85f + sway * 0.9f, 5.25f, 8.20f), 1.48f, Triple(leafWarm, leafLit, leafMid)),
            Triple(Vec3(1.10f + sway * 0.8f, 5.18f, 8.30f), 1.44f, Triple(leafLit, leafMid, leafDark)),
            Triple(Vec3(-2.65f + sway * 1.1f, 3.68f, 8.30f), 1.05f, Triple(leafLit, leafMid, leafDark)),
            Triple(Vec3(2.90f + sway * 1.1f, 3.74f, 8.35f), 1.08f, Triple(leafLit, leafMid, leafDark)),
            Triple(Vec3(0.15f + sway * 0.7f, 5.65f, 8.55f), 1.25f, Triple(leafWarm, leafLit, leafMid))
        )
        banyanClusters.forEach { (center, rad, cols) ->
            addShadedSphere(
                fb, cam,
                center = center,
                radiusX = rad * 1.18f,
                radiusY = rad * 0.76f,
                litColor = cols.first,
                midColor = cols.second,
                shadeColor = cols.third,
                lightDir = lightDir,
                outlineColor = Color.argb(48, 12, 34, 16)
            )
        }

        // Flanking 3D Village Mud Huts
        buildVillageMudHut3D(Vec3(-6.2f, 0f, 11.4f), 1.0f, lighting, lightDir, cam, fb)
        buildVillageMudHut3D(Vec3(6.4f, 0f, 11.8f), 0.95f, lighting, lightDir, cam, fb)

        // Lantern Posts with warm glowing lanterns (vibrant in evening & night!)
        val lanternGlowAlpha = when (lighting) {
            LightingMode.NIGHT -> 190
            LightingMode.EVENING -> 140
            else -> 45
        }
        for (lx in floatArrayOf(-3.3f, 3.6f)) {
            addShadedBox(fb, cam, Vec3(lx, 1.35f, 7.2f), 0.12f, 2.7f, 0.12f, Color.parseColor("#475569"), lightDir)
            addShadedBox(fb, cam, Vec3(lx, 2.55f, 7.05f), 0.24f, 0.34f, 0.24f, Color.parseColor("#FDE047"), lightDir)
            addLightHalo(fb, cam, Vec3(lx, 2.55f, 6.95f), 145f, Color.argb(lanternGlowAlpha, 255, 196, 54))
        }
    }

    private fun buildChaiTapri3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        // Chai Tapri & Village Chowk road junction: tea stall bench, bicycle, solar street light,
        // and Peepal tree with circular brick chabutra on the side (separate from Gram Panchayat Bhavan!)
        val roadCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#574A3E") else Color.parseColor("#C8A87E")
        addShadedBox(fb, cam, Vec3(0f, 0.03f, 4.4f), 14.2f, 0.06f, 5.4f, roadCol, lightDir, SurfaceMaterial.SOIL_GROUND)
        buildJalebiStall3D(Vec3(-0.6f, 0f, 8.6f), timeSec, lightDir, cam, fb, includeBenches = true)
        buildBicycle3D(Vec3(-3.8f, 0f, 6.6f), timeSec, lightDir, cam, fb)
        // Solar street light pole at Chowk junction
        addShadedBox(fb, cam, Vec3(2.8f, 2.15f, 7.6f), 0.14f, 4.3f, 0.14f, Color.parseColor("#64748B"), lightDir)
        addShadedBox(fb, cam, Vec3(2.55f, 4.25f, 7.6f), 0.68f, 0.14f, 0.48f, Color.parseColor("#1D4ED8"), lightDir)
        if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
            addLightHalo(fb, cam, Vec3(2.45f, 4.02f, 7.5f), 155f, Color.argb(145, 255, 224, 115))
        }
        // Circular brick Chabutra + Peepal tree on the east side of Chai Chowk
        val brick = if (lighting == LightingMode.NIGHT) Color.parseColor("#683226") else Color.parseColor("#B85038")
        addProjectedGroundShadow(fb, cam, 4.4f, 7.2f, 3.6f, 3.6f, lightDir, 44)
        addCylinderPrism(fb, cam, Vec3(6.2f, 0.24f, 9.0f), 1.65f, 0.48f, 10, brick, lightDir, SurfaceMaterial.RED_BRICK)
        addCylinderPrism(fb, cam, Vec3(6.2f, 0.50f, 9.0f), 1.76f, 0.09f, 10, Color.parseColor("#E5C79B"), lightDir)
        buildStylized3DTree(Vec3(6.2f, 0.45f, 9.0f), 1.15f, lighting, timeSec, lightDir, cam, fb)
    }

    private fun buildKhetFarm3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val sarsonCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#4D491B") else Color.parseColor("#EAB308")
        val greenStalk = if (lighting == LightingMode.NIGHT) Color.parseColor("#1D381B") else Color.parseColor("#3F7D20")
        // Perspective golden sarson crop strips
        for (rx in floatArrayOf(-6.8f, -4.4f, 4.4f, 6.8f)) {
            addShadedBox(fb, cam, Vec3(rx, 0.36f, 10.5f), 1.55f, 0.72f, 9.5f, greenStalk, lightDir)
            addShadedBox(fb, cam, Vec3(rx, 0.78f, 10.5f), 1.65f, 0.26f, 9.5f, sarsonCol, lightDir)
        }
        // 3D Brick Tubewell Pump House in background center
        addProjectedGroundShadow(fb, cam, -2.0f, 10.0f, 4.0f, 3.2f, lightDir, 62)
        addShadedBox(fb, cam, Vec3(0f, 1.35f, 11.4f), 3.4f, 2.7f, 2.6f, Color.parseColor("#C25A3C"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 2.82f, 11.4f), 3.8f, 0.26f, 3.0f, Color.parseColor("#94A3B8"), lightDir)
        addShadedBox(fb, cam, Vec3(-0.3f, 0.95f, 10.08f), 0.95f, 1.9f, 0.1f, Color.parseColor("#451A03"), lightDir)
        // Water tank trough
        addShadedBox(fb, cam, Vec3(2.3f, 0.45f, 10.6f), 1.3f, 0.9f, 1.3f, Color.parseColor("#94A3B8"), lightDir)
        addShadedBox(fb, cam, Vec3(2.3f, 0.91f, 10.6f), 1.05f, 0.08f, 1.05f, Color.parseColor("#38BDF8"), lightDir)

        buildStylized3DTree(Vec3(-7.4f, 0f, 11.8f), 1.1f, lighting, timeSec, lightDir, cam, fb)
        buildStylized3DTree(Vec3(7.4f, 0f, 12.2f), 1.05f, lighting, timeSec, lightDir, cam, fb)
    }

    private fun buildVillageGali3D(
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer,
        lightingMode: LightingMode
    ) {
        buildVillageMudHut3D(Vec3(-5.8f, 0f, 9.8f), 1.15f, lightingMode, lightDir, cam, fb)
        buildVillageMudHut3D(Vec3(5.8f, 0f, 10.2f), 1.10f, lightingMode, lightDir, cam, fb)
        // Distant house closing the alley gently
        buildVillageMudHut3D(Vec3(0.2f, 0f, 16.0f), 1.25f, lightingMode, lightDir, cam, fb)
        // Solar streetlight pole
        addShadedBox(fb, cam, Vec3(-2.9f, 2.1f, 8.2f), 0.14f, 4.2f, 0.14f, Color.parseColor("#64748B"), lightDir)
        addShadedBox(fb, cam, Vec3(-2.6f, 4.15f, 8.2f), 0.65f, 0.14f, 0.45f, Color.parseColor("#1D4ED8"), lightDir)
        if (lighting == LightingMode.NIGHT || lighting == LightingMode.EVENING) {
            addLightHalo(fb, cam, Vec3(-2.45f, 3.95f, 8.1f), 155f, Color.argb(145, 255, 224, 115))
        }
    }

    private fun buildWeddingMandap3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val pillarCol = Color.parseColor("#DC2626")
        val goldCol = Color.parseColor("#FACC15")
        addProjectedGroundShadow(fb, cam, -3.5f, 7.4f, 7.0f, 4.6f, lightDir, 68)
        // Stage Carpet
        addShadedBox(fb, cam, Vec3(0f, 0.18f, 9.4f), 6.8f, 0.36f, 4.2f, Color.parseColor("#991B1B"), lightDir)
        // 4 Mandap Pillars
        for (px in floatArrayOf(-3.1f, 3.1f)) {
            for (pz in floatArrayOf(7.6f, 11.2f)) {
                addShadedBox(fb, cam, Vec3(px, 2.2f, pz), 0.32f, 4.0f, 0.32f, pillarCol, lightDir)
                addShadedBox(fb, cam, Vec3(px, 2.2f, pz), 0.38f, 0.26f, 0.38f, goldCol, lightDir)
            }
        }
        // Draped Red & Gold Canopy Roof
        addShadedBox(fb, cam, Vec3(0f, 4.35f, 9.4f), 7.2f, 0.45f, 4.6f, pillarCol, lightDir)
        addShadedPyramid(fb, cam, Vec3(0f, 5.15f, 9.4f), 5.6f, 1.25f, goldCol, lightDir)
        // Sacred Havan Kund in center
        addShadedBox(fb, cam, Vec3(0f, 0.52f, 9.2f), 1.0f, 0.34f, 1.0f, Color.parseColor("#B45309"), lightDir)
        val flicker = 0.25f + 0.08f * sin(timeSec * 12f)
        addShadedPyramid(fb, cam, Vec3(0f, 0.9f, 9.2f), 0.48f, flicker + 0.35f, Color.parseColor("#F97316"), lightDir)
        addLightHalo(fb, cam, Vec3(0f, 1.1f, 9.0f), 150f, Color.argb(130, 255, 175, 55))
        // Blinking shaadi lights
        buildWeddingLights3D(timeSec, cam, fb)
    }

    private fun buildPoliceThana3D(lighting: LightingMode, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, -4.5f, 7.8f, 9.0f, 5.0f, lightDir, 68)
        val wall = if (lighting == LightingMode.NIGHT) Color.parseColor("#7E7665") else Color.parseColor("#EFE4C8")
        addShadedBox(fb, cam, Vec3(0f, 2.2f, 10.4f), 8.6f, 4.4f, 3.8f, wall, lightDir)
        addShadedBox(fb, cam, Vec3(0f, 4.55f, 10.2f), 9.0f, 0.35f, 4.3f, Color.parseColor("#1D4ED8"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 4.85f, 10.2f), 9.0f, 0.22f, 4.3f, Color.parseColor("#DC2626"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 1.35f, 8.48f), 1.4f, 2.7f, 0.1f, Color.parseColor("#475569"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = 0f, cy = 3.7f, cz = 8.4f,
            w = 5.0f, h = 0.62f,
            bgColor = Color.parseColor("#1E3A8A"),
            borderColor = Color.parseColor("#EF4444"),
            text = "PHULERA POLICE THANA",
            textColor = Color.WHITE,
            maxFontPx = 28f
        )
    }

    private fun buildAtmCabin3D(lighting: LightingMode, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, -3.5f, 7.6f, 7.0f, 4.4f, lightDir, 64)
        addShadedBox(fb, cam, Vec3(0f, 2.2f, 10.2f), 6.6f, 4.4f, 3.6f, Color.parseColor("#E2E8F0"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 4.35f, 10.0f), 7.0f, 0.72f, 4.0f, Color.parseColor("#1D4ED8"), lightDir)
        addQuad(
            fb, cam,
            Vec3(-2.6f, 0.2f, 8.38f), Vec3(2.6f, 0.2f, 8.38f),
            Vec3(2.6f, 3.55f, 8.38f), Vec3(-2.6f, 3.55f, 8.38f),
            Color.argb(190, 125, 211, 252), Color.parseColor("#0F172A"), 2.5f
        )
        addTextSignboard3D(
            fb, cam,
            cx = 0f, cy = 4.35f, cz = 7.95f,
            w = 4.6f, h = 0.54f,
            bgColor = Color.parseColor("#1D4ED8"),
            borderColor = Color.parseColor("#FACC15"),
            text = "GRAMIN BANK ATM 24x7",
            textColor = Color.WHITE,
            maxFontPx = 26f
        )
        buildAtmMachine3D(Vec3(0f, 0f, 8.9f), lightDir, cam, fb)
        addLightHalo(fb, cam, Vec3(0f, 2.4f, 8.4f), 190f, Color.argb(if (lighting == LightingMode.NIGHT) 140 else 70, 125, 211, 252))
    }

    private fun buildBusStand3D(lighting: LightingMode, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, -3.6f, 7.8f, 7.2f, 3.6f, lightDir, 64)
        addShadedBox(fb, cam, Vec3(0f, 1.85f, 10.0f), 6.6f, 3.7f, 2.2f, Color.parseColor("#94A3B8"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 3.85f, 9.6f), 7.2f, 0.35f, 3.2f, Color.parseColor("#D97706"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 0.55f, 8.7f), 4.8f, 0.22f, 0.7f, Color.parseColor("#475569"), lightDir)
        // Yellow Kilometer Milestone
        addShadedBox(fb, cam, Vec3(4.5f, 0.55f, 7.8f), 0.7f, 1.1f, 0.36f, Color.parseColor("#FFFFFF"), lightDir)
        addShadedBox(fb, cam, Vec3(4.5f, 1.02f, 7.8f), 0.7f, 0.34f, 0.38f, Color.parseColor("#FACC15"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = 0f, cy = 4.25f, cz = 8.1f,
            w = 5.0f, h = 0.52f,
            bgColor = Color.parseColor("#0F766E"),
            borderColor = Color.WHITE,
            text = "PHULERA BUS STAND",
            textColor = Color.WHITE,
            maxFontPx = 26f
        )
    }

    private fun buildSchoolClassroom3D(lighting: LightingMode, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, -4.5f, 7.8f, 9.0f, 4.6f, lightDir, 56)
        addShadedBox(fb, cam, Vec3(0f, 2.4f, 10.6f), 9.4f, 4.8f, 2.4f, Color.parseColor("#FEF3C7"), lightDir)
        // Green Blackboard
        addShadedBox(fb, cam, Vec3(0f, 2.5f, 9.35f), 4.8f, 2.1f, 0.12f, Color.parseColor("#14532D"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = 0f, cy = 2.55f, cz = 9.25f,
            w = 4.4f, h = 1.6f,
            bgColor = Color.parseColor("#14532D"),
            borderColor = Color.parseColor("#92400E"),
            text = "PRATHMIK VIDYALAYA PHULERA",
            textColor = Color.parseColor("#FEF9C3"),
            maxFontPx = 26f
        )
    }

    private fun buildPhcClinic3D(lighting: LightingMode, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, -4.2f, 7.6f, 8.4f, 4.6f, lightDir, 62)
        addShadedBox(fb, cam, Vec3(0f, 2.25f, 10.4f), 8.2f, 4.5f, 3.6f, Color.parseColor("#F1F5F9"), lightDir)
        addShadedBox(fb, cam, Vec3(0f, 4.6f, 10.2f), 8.6f, 0.35f, 4.0f, Color.parseColor("#0D9488"), lightDir)
        // Red Cross Emblem
        addShadedBox(fb, cam, Vec3(-2.6f, 2.8f, 8.55f), 0.32f, 1.05f, 0.08f, Color.parseColor("#DC2626"), lightDir)
        addShadedBox(fb, cam, Vec3(-2.6f, 2.8f, 8.55f), 1.05f, 0.32f, 0.08f, Color.parseColor("#DC2626"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = 0.6f, cy = 3.85f, cz = 8.4f,
            w = 4.6f, h = 0.56f,
            bgColor = Color.parseColor("#0F766E"),
            borderColor = Color.WHITE,
            text = "PRIMARY HEALTH CENTER",
            textColor = Color.WHITE,
            maxFontPx = 24f
        )
    }

    private fun buildVillageMela3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        // Rotating Ferris Wheel in background
        val wheelCenter = Vec3(0f, 3.8f, 14.5f)
        val r = 3.2f
        val rot = timeSec * 0.45f
        addShadedBox(fb, cam, Vec3(-1.4f, 1.9f, 14.7f), 0.25f, 4.2f, 0.25f, Color.parseColor("#94A3B8"), lightDir)
        addShadedBox(fb, cam, Vec3(1.4f, 1.9f, 14.7f), 0.25f, 4.2f, 0.25f, Color.parseColor("#94A3B8"), lightDir)
        for (i in 0 until 8) {
            val a = rot + (i * (2f * PI.toFloat() / 8f))
            val gx = wheelCenter.x + cos(a) * r
            val gy = wheelCenter.y + sin(a) * r
            val gCol = if (i % 2 == 0) Color.parseColor("#EF4444") else Color.parseColor("#FACC15")
            addShadedBox(fb, cam, Vec3(gx, gy, 14.4f), 0.58f, 0.58f, 0.45f, gCol, lightDir)
        }
        buildVillageMudHut3D(Vec3(-5.8f, 0f, 10.4f), 0.9f, lighting, lightDir, cam, fb)
        buildWeddingLights3D(timeSec, cam, fb)
    }

    private fun buildOldCourtyard3D(lighting: LightingMode, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val brick = Color.parseColor("#B4694B")
        val cream = Color.parseColor("#EAD7B7")
        addProjectedGroundShadow(fb, cam, -4.6f, 8.0f, 9.2f, 4.6f, lightDir, 62)
        addShadedBox(fb, cam, Vec3(0f, 2.3f, 10.6f), 8.8f, 4.6f, 3.4f, cream, lightDir)
        addShadedBox(fb, cam, Vec3(0f, 4.65f, 10.4f), 9.2f, 0.35f, 3.8f, brick, lightDir)
        for (px in floatArrayOf(-3.8f, -1.4f, 1.4f, 3.8f)) {
            addShadedBox(fb, cam, Vec3(px, 2.1f, 8.85f), 0.35f, 4.2f, 0.35f, brick, lightDir)
        }
        // Tulsi Planter
        addShadedBox(fb, cam, Vec3(-2.6f, 0.45f, 7.3f), 0.72f, 0.9f, 0.72f, brick, lightDir)
        addShadedBox(fb, cam, Vec3(-2.6f, 1.05f, 7.3f), 0.54f, 0.38f, 0.54f, Color.parseColor("#16A34A"), lightDir)
    }

    private fun buildVillageMudHut3D(
        base: Vec3,
        scale: Float,
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val mud = if (lighting == LightingMode.NIGHT) Color.parseColor("#7A6247") else Color.parseColor("#DFC195")
        val thatch = if (lighting == LightingMode.NIGHT) Color.parseColor("#54381A") else Color.parseColor("#B57C3C")
        val w = 2.8f * scale
        val h = 2.1f * scale
        val d = 2.4f * scale
        addProjectedGroundShadow(fb, cam, base.x - w * 0.55f, base.z - d * 0.55f, w * 1.15f, d * 1.15f, lightDir, 54)
        addShadedBox(fb, cam, Vec3(base.x, base.y + h * 0.5f, base.z), w, h, d, mud, lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x, base.y + h + 0.65f * scale, base.z), w * 1.2f, 1.3f * scale, thatch, lightDir)
        addQuad(
            fb, cam,
            Vec3(base.x - 0.38f * scale, base.y, base.z - d * 0.51f),
            Vec3(base.x + 0.38f * scale, base.y, base.z - d * 0.51f),
            Vec3(base.x + 0.38f * scale, base.y + 1.35f * scale, base.z - d * 0.51f),
            Vec3(base.x - 0.38f * scale, base.y + 1.35f * scale, base.z - d * 0.51f),
            Color.parseColor("#4A2B16"), Color.parseColor("#1E120B"), 1.5f
        )
    }

    private fun buildStylized3DTree(
        base: Vec3,
        scale: Float,
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val trunkCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#472C19") else Color.parseColor("#6E4427")
        val barkDark = if (lighting == LightingMode.NIGHT) Color.parseColor("#362011") else Color.parseColor("#57341C")
        val (leafSun, leafMid, leafDeep) = when (lighting) {
            LightingMode.NIGHT -> Triple(Color.parseColor("#2B623D"), Color.parseColor("#1D4A2E"), Color.parseColor("#112E1D"))
            LightingMode.EVENING -> Triple(Color.parseColor("#739E3C"), Color.parseColor("#3D6E2E"), Color.parseColor("#1E4420"))
            LightingMode.RAIN -> Triple(Color.parseColor("#4D8847"), Color.parseColor("#2D6432"), Color.parseColor("#183E21"))
            LightingMode.DAY -> Triple(Color.parseColor("#67BC4F"), Color.parseColor("#31863E"), Color.parseColor("#1B582B"))
        }
        // Subtle ~2.1 degree wind sway pivoted from trunk base (proportional to canopy height)
        val windAngleRad = sin(timeSec * 1.35f + base.x * 0.65f) * 0.0366f
        val swayPerUnitH = sin(windAngleRad)
        addProjectedGroundShadow(fb, cam, base.x - 1.55f * scale, base.z - 1.25f * scale, 3.1f * scale, 2.5f * scale, lightDir, 52)

        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.48f * scale, base.z), 0.30f * scale, 0.96f * scale, 7, barkDark, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.08f * scale + swayPerUnitH * 1.2f * scale, base.y + 1.32f * scale, base.z), 0.22f * scale, 1.05f * scale, 7, trunkCol, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.14f * scale + swayPerUnitH * 2.0f * scale, base.y + 2.15f * scale, base.z), 0.17f * scale, 0.92f * scale, 6, trunkCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.35f * scale + swayPerUnitH * 2.2f * scale, base.y + 2.35f * scale, base.z), 0.78f * scale, 0.16f * scale, 0.18f * scale, trunkCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.48f * scale + swayPerUnitH * 2.3f * scale, base.y + 2.48f * scale, base.z - 0.06f * scale), 0.74f * scale, 0.15f * scale, 0.18f * scale, trunkCol, lightDir)

        // Lush 9-Cluster Neem & Banyan Foliage Canopy with warm sunlit crowns & cool deep-green shadow undersides
        val leafWarmCrown = when (lighting) {
            LightingMode.NIGHT -> Color.parseColor("#357349")
            LightingMode.EVENING -> Color.parseColor("#A0B642")
            LightingMode.RAIN -> Color.parseColor("#5B9A54")
            LightingMode.DAY -> Color.parseColor("#88CF57")
        }
        val clusters = listOf(
            Triple(Vec3(base.x + swayPerUnitH * 3.0f * scale, base.y + 2.98f * scale, base.z + 0.24f * scale), 1.24f * scale, 0.86f * scale),
            Triple(Vec3(base.x - 1.04f * scale + swayPerUnitH * 2.9f * scale, base.y + 2.82f * scale, base.z - 0.12f * scale), 0.98f * scale, 0.74f * scale),
            Triple(Vec3(base.x + 1.06f * scale + swayPerUnitH * 3.0f * scale, base.y + 2.88f * scale, base.z - 0.08f * scale), 1.00f * scale, 0.76f * scale),
            Triple(Vec3(base.x - 0.62f * scale + swayPerUnitH * 2.5f * scale, base.y + 2.48f * scale, base.z - 0.36f * scale), 0.74f * scale, 0.56f * scale),
            Triple(Vec3(base.x + 0.66f * scale + swayPerUnitH * 2.5f * scale, base.y + 2.52f * scale, base.z - 0.32f * scale), 0.72f * scale, 0.55f * scale),
            Triple(Vec3(base.x - 0.48f * scale + swayPerUnitH * 3.7f * scale, base.y + 3.68f * scale, base.z - 0.22f * scale), 0.94f * scale, 0.72f * scale),
            Triple(Vec3(base.x + 0.54f * scale + swayPerUnitH * 3.7f * scale, base.y + 3.64f * scale, base.z - 0.18f * scale), 0.90f * scale, 0.70f * scale),
            Triple(Vec3(base.x + 0.04f * scale + swayPerUnitH * 4.25f * scale, base.y + 4.22f * scale, base.z - 0.10f * scale), 0.84f * scale, 0.66f * scale),
            Triple(Vec3(base.x - 0.16f * scale + swayPerUnitH * 2.7f * scale, base.y + 2.66f * scale, base.z - 0.48f * scale), 0.70f * scale, 0.54f * scale)
        )
        clusters.forEachIndexed { idx, (pos, rx, ry) ->
            val lit = when {
                idx >= 5 -> leafWarmCrown
                idx in 1..2 -> leafSun
                else -> blendColors(leafSun, leafMid, 0.42f)
            }
            val mid = if (idx == 0 || idx in 3..4) blendColors(leafMid, leafDeep, 0.30f) else leafMid
            addShadedSphere(
                fb, cam,
                center = pos,
                radiusX = rx,
                radiusY = ry,
                litColor = lit,
                midColor = mid,
                shadeColor = leafDeep,
                lightDir = lightDir,
                outlineColor = Color.argb(44, 12, 34, 16)
            )
        }
    }

    /**
     * Renders ALL 30 pre-loaded 3D stage objects in clean non-overlapping story-driven coordinates
     * with real grounded soft shadows, chair collapse animation, biometric shake, and soundwaves.
     */
    private fun buildPreloaded3DProps(
        tokens: List<String>,
        activeBg: String,
        speakerXNorm: Float,
        hasBiometricError: Boolean,
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer,
        propChoreography: StoryChoreographyDirector.ActivePropChoreography? = null
    ) {
        if (tokens.isEmpty()) return
        val seen = linkedSetOf<String>()
        val cleanList = tokens.mapNotNull { t ->
            val n = normalizeToken(t)
            if (n.isBlank() || n == "none" || !seen.add(n)) null else n
        }

        val leftSlots = listOf(Vec3(-4.4f, 0f, 5.2f), Vec3(-5.8f, 0f, 6.4f), Vec3(-3.3f, 0f, 6.6f))
        val rightSlots = listOf(Vec3(4.4f, 0f, 5.2f), Vec3(5.8f, 0f, 6.4f), Vec3(3.3f, 0f, 6.6f))
        var leftIdx = 0
        var rightIdx = 0

        fun nextSideSlot(preferLeft: Boolean): Vec3 {
            return if (preferLeft) {
                leftSlots.getOrElse(leftIdx++) { Vec3(-4.6f - (leftIdx * 0.9f), 0f, 5.8f) }
            } else {
                rightSlots.getOrElse(rightIdx++) { Vec3(4.6f + (rightIdx * 0.9f), 0f, 5.8f) }
            }
        }

        val speakerWorldX = ((speakerXNorm - 0.5f) * 6.8f).coerceIn(-3.1f, 3.1f)
        val soundwavesOn = propChoreography?.soundwaveActive == true
        val isPanchayatBg = activeBg.trim().lowercase().let { it == "panchayat_bhawan" || it.isBlank() }

        for (id in cleanList) {
            when (id) {
                "vip_chair" -> {
                    val isNowBreaking = propChoreography?.chairCollapsing == true
                    buildVipChair3D(
                        Vec3(speakerWorldX, 0f, 4.95f),
                        broken = isNowBreaking,
                        collapseProgress = propChoreography?.chairCollapseProgress ?: 0f,
                        timeSec = timeSec,
                        lightDir = lightDir,
                        cam = cam,
                        fb = fb
                    )
                }
                "broken_chair" -> buildVipChair3D(
                    Vec3(speakerWorldX, 0f, 4.95f),
                    broken = true,
                    collapseProgress = (propChoreography?.chairCollapseProgress ?: 1f).coerceAtLeast(0.7f),
                    timeSec = timeSec,
                    lightDir = lightDir,
                    cam = cam,
                    fb = fb
                )
                "office_desk" -> buildOfficeDesk3D(Vec3(0f, 0f, 4.9f), timeSec, lightDir, cam, fb)
                "biometric_machine" -> {
                    val bioPos = if (propChoreography?.biometricBetweenChars == true) Vec3(0f, 0f, 4.55f) else Vec3(3.1f, 0f, 5.35f)
                    buildBiometricMachine3D(bioPos, isError = hasBiometricError, timeSec = timeSec, lightDir = lightDir, cam = cam, fb = fb)
                }
                "water_bucket" -> {
                    val baltiPos = if (isPanchayatBg) Vec3(-4.10f, 0f, 6.72f) else nextSideSlot(true)
                    buildWaterBucket3D(baltiPos, lightDir, cam, fb)
                }
                "wifi_router" -> if (!isPanchayatBg) {
                    val p = Vec3(-3.3f, 2.1f, 6.8f)
                    addShadedBox(fb, cam, Vec3(p.x, 1.05f, p.z + 0.06f), 0.10f, 2.1f, 0.10f, Color.parseColor("#5C3A1B"), lightDir)
                    buildWifiRouter3D(p, timeSec, lightDir, cam, fb)
                }
                "cctv_camera" -> if (!isPanchayatBg) {
                    val p = Vec3(3.4f, 3.2f, 6.8f)
                    addShadedBox(fb, cam, Vec3(p.x, 1.6f, p.z + 0.08f), 0.12f, 3.2f, 0.12f, Color.parseColor("#475569"), lightDir)
                    buildCctvCamera3D(p, timeSec, lightDir, cam, fb)
                }
                "loudspeaker_pole" -> buildLoudspeakerPole3D(nextSideSlot(false), soundwavesOn, timeSec, lightDir, cam, fb)
                "dj_loudspeaker" -> buildDjLoudspeaker3D(nextSideSlot(true), soundwavesOn, timeSec, lightDir, cam, fb)
                "charpai" -> buildCharpai3D(nextSideSlot(false), lightDir, cam, fb)
                "jalebi_stall" -> {
                    val stallPos = if (propChoreography?.stallCenterHangout == true) Vec3(0f, 0f, 6.4f) else nextSideSlot(true)
                    buildJalebiStall3D(stallPos, timeSec, lightDir, cam, fb, includeBenches = propChoreography?.stallCenterHangout != true)
                }
                "bicycle" -> buildBicycle3D(nextSideSlot(false), timeSec, lightDir, cam, fb)
                "tractor" -> buildTractor3D(nextSideSlot(true), timeSec, lightDir, cam, fb)
                "cow" -> buildCow3D(nextSideSlot(true), timeSec, lightDir, cam, fb)
                "village_dog" -> buildDog3D(nextSideSlot(false), timeSec, lightDir, cam, fb)
                "monkey" -> buildMonkey3D(Vec3(-2.6f, 4.88f, 7.6f), timeSec, lightDir, cam, fb)
                "handpump" -> buildHandpump3D(nextSideSlot(false), timeSec, lightDir, cam, fb)
                "water_tank" -> buildWaterTank3D(Vec3(6.6f, 0f, 15.0f), lightDir, cam, fb)
                "solar_panel" -> buildSolarPanel3D(nextSideSlot(true), timeSec, lightDir, cam, fb)
                "wedding_lights" -> buildWeddingLights3D(timeSec, cam, fb)
                "election_banner" -> buildElectionBanner3D(Vec3(0f, 4.95f, 7.6f), timeSec, lightDir, cam, fb)
                "crow_flock" -> buildCrowFlock3D(timeSec, cam, fb)
                "transformer_sparks" -> buildTransformerSparks3D(Vec3(-5.8f, 0f, 8.2f), timeSec, lightDir, cam, fb)
                // Complete 30/30+ pre-loaded 3D stage objects
                "tea_kettle" -> buildTeaKettle3D(Vec3(0.45f, 0.98f, 4.8f), timeSec, lightDir, cam, fb)
                "samosa_plate" -> buildSamosaPlate3D(Vec3(-0.55f, 0.98f, 4.8f), lightDir, cam, fb)
                "bolero_jeep" -> buildBoleroJeep3D(nextSideSlot(false), timeSec, lightDir, cam, fb)
                "auto_rickshaw" -> buildAutoRickshaw3D(nextSideSlot(true), timeSec, lightDir, cam, fb)
                "buffalo" -> buildBuffalo3D(nextSideSlot(true), timeSec, lightDir, cam, fb)
                "goat" -> buildGoat3D(nextSideSlot(false), timeSec, lightDir, cam, fb)
                "generator" -> buildGenerator3D(nextSideSlot(true), timeSec, lightDir, cam, fb)
                "atm_machine" -> buildAtmMachine3D(nextSideSlot(false), lightDir, cam, fb)
                "flying_drone" -> buildFlyingDrone3D(timeSec, cam, fb)
                "falling_petals" -> buildFallingPetals3D(timeSec, cam, fb)
            }
        }
    }

    /**
     * 3D Carved Wooden VIP Chair with sculpted armrests, turned legs, plush crimson cushion,
     * and brass/teak backrest crown (supports live breaking collapse).
     */
    private fun buildVipChair3D(
        base: Vec3,
        broken: Boolean,
        collapseProgress: Float,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val redVelvet = Color.parseColor("#C81E1E")
        val goldTrim = Color.parseColor("#D97706")
        val wood = Color.parseColor("#5C3216")
        val woodCarved = Color.parseColor("#7C4722")
        addProjectedGroundShadow(fb, cam, base.x - 0.68f, base.z - 0.56f, 1.36f, 1.12f, lightDir, 60)
        if (!broken) {
            // 4 turned wooden legs + front carved stretcher rail
            for (lx in floatArrayOf(-0.38f, 0.38f)) {
                for (lz in floatArrayOf(-0.27f, 0.28f)) {
                    addCylinderPrism(fb, cam, Vec3(base.x + lx, 0.34f, base.z + lz), 0.068f, 0.68f, 6, wood, lightDir)
                }
                // Carved wooden vertical armrest front posts + wide armrests
                addCylinderPrism(fb, cam, Vec3(base.x + lx * 1.24f, 0.86f, base.z - 0.24f), 0.055f, 0.36f, 6, woodCarved, lightDir)
                addShadedBox(fb, cam, Vec3(base.x + lx * 1.24f, 1.08f, base.z + 0.02f), 0.14f, 0.11f, 0.72f, woodCarved, lightDir, SurfaceMaterial.WOOD_DOOR)
            }
            addShadedBox(fb, cam, Vec3(base.x, 0.22f, base.z - 0.27f), 0.72f, 0.08f, 0.08f, woodCarved, lightDir)
            // Carved wooden seat frame + plush crimson cushion
            addShadedBox(fb, cam, Vec3(base.x, 0.66f, base.z), 0.98f, 0.12f, 0.86f, wood, lightDir, SurfaceMaterial.WOOD_DOOR)
            addShadedBox(fb, cam, Vec3(base.x, 0.77f, base.z - 0.02f), 0.84f, 0.14f, 0.74f, redVelvet, lightDir)
            // Tall carved wooden backrest rails + cushioned velvet center + brass top finial crown
            addShadedBox(fb, cam, Vec3(base.x - 0.44f, 1.56f, base.z + 0.33f), 0.12f, 1.62f, 0.16f, woodCarved, lightDir, SurfaceMaterial.WOOD_DOOR)
            addShadedBox(fb, cam, Vec3(base.x + 0.44f, 1.56f, base.z + 0.33f), 0.12f, 1.62f, 0.16f, woodCarved, lightDir, SurfaceMaterial.WOOD_DOOR)
            addShadedBox(fb, cam, Vec3(base.x, 1.54f, base.z + 0.31f), 0.76f, 1.40f, 0.14f, redVelvet, lightDir)
            addShadedBox(fb, cam, Vec3(base.x, 2.34f, base.z + 0.32f), 0.96f, 0.16f, 0.18f, woodCarved, lightDir, SurfaceMaterial.WOOD_DOOR)
            addShadedBox(fb, cam, Vec3(base.x, 2.46f, base.z + 0.32f), 0.44f, 0.14f, 0.14f, goldTrim, lightDir)
        } else {
            // Animated collapsing / snapped VIP chair + flying wooden splinters!
            val p = collapseProgress.coerceIn(0.25f, 1f)
            val wobble = sin(timeSec * 14f) * 0.04f * (1f - p * 0.6f)
            addCylinderPrism(fb, cam, Vec3(base.x - 0.36f, 0.26f, base.z - 0.22f), 0.065f, 0.52f, 6, wood, lightDir)
            addCylinderPrism(fb, cam, Vec3(base.x - 0.36f, 0.26f, base.z + 0.28f), 0.065f, 0.52f, 6, wood, lightDir)
            addShadedBox(fb, cam, Vec3(base.x + 0.14f * p, 0.66f - 0.24f * p + wobble, base.z), 0.96f, 0.22f, 0.84f, redVelvet, lightDir)
            addShadedBox(fb, cam, Vec3(base.x + 0.42f * p, 1.46f - 0.28f * p + wobble, base.z + 0.34f), 0.86f, 1.32f, 0.18f, redVelvet, lightDir)
            val splinterArc = sin(p * PI.toFloat()) * 0.65f
            addShadedBox(fb, cam, Vec3(base.x + 0.45f + p * 0.45f, 0.08f + splinterArc * 0.5f, base.z - 0.28f), 0.55f, 0.11f, 0.11f, wood, lightDir)
            addShadedBox(fb, cam, Vec3(base.x + 0.65f + p * 0.55f, 0.12f + splinterArc, base.z + 0.12f), 0.26f, 0.07f, 0.09f, Color.parseColor("#B45309"), lightDir)
            addShadedBox(fb, cam, Vec3(base.x - 0.55f - p * 0.35f, 0.10f + splinterArc * 0.8f, base.z - 0.18f), 0.22f, 0.06f, 0.08f, Color.parseColor("#D97706"), lightDir)
        }
    }

    /**
     * 3D Wooden Office Table with carved drawer pedestals, green baize desk mat,
     * resting beige `govt_file` tied with a red ribbon, and white ceramic teacup on saucer!
     */
    private fun buildOfficeDesk3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val wood = Color.parseColor("#6D3516")
        val woodTop = Color.parseColor("#9C5427")
        val greenCloth = Color.parseColor("#15803D")
        val brass = Color.parseColor("#F59E0B")
        addProjectedGroundShadow(fb, cam, base.x - 1.38f, base.z - 0.58f, 2.76f, 1.24f, lightDir, 62)

        // Carved drawer pedestals & center knee-space panel
        addShadedBox(fb, cam, Vec3(base.x - 0.84f, 0.44f, base.z), 0.68f, 0.88f, 0.94f, wood, lightDir, SurfaceMaterial.WOOD_DOOR)
        addShadedBox(fb, cam, Vec3(base.x + 0.84f, 0.44f, base.z), 0.68f, 0.88f, 0.94f, wood, lightDir, SurfaceMaterial.WOOD_DOOR)
        addShadedBox(fb, cam, Vec3(base.x, 0.56f, base.z + 0.26f), 1.05f, 0.64f, 0.12f, wood, lightDir, SurfaceMaterial.WOOD_DOOR)
        // Brass drawer handles
        for (px in floatArrayOf(-0.84f, 0.84f)) {
            for (dy in floatArrayOf(0.32f, 0.64f)) {
                addShadedBox(fb, cam, Vec3(base.x + px, dy, base.z - 0.48f), 0.20f, 0.05f, 0.04f, brass, lightDir)
            }
        }
        // Molded wooden table top + green cloth mat
        addShadedBox(fb, cam, Vec3(base.x, 0.94f, base.z - 0.02f), 2.58f, 0.12f, 1.08f, woodTop, lightDir, SurfaceMaterial.WOOD_DOOR)
        addShadedBox(fb, cam, Vec3(base.x, 1.01f, base.z - 0.06f), 1.38f, 0.035f, 0.68f, greenCloth, lightDir)

        // Resting beige `govt_file` folder on left side of desk with crimson government ribbon
        addShadedBox(fb, cam, Vec3(base.x - 0.72f, 1.06f, base.z - 0.04f), 0.48f, 0.07f, 0.36f, Color.parseColor("#EED9AF"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.72f, 1.11f, base.z - 0.04f), 0.44f, 0.03f, 0.32f, Color.parseColor("#FAF6EC"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.72f, 1.13f, base.z - 0.04f), 0.46f, 0.02f, 0.05f, Color.parseColor("#DC2626"), lightDir)

        // Ceramic Teacup on Saucer resting on right side of desk with warm chai & soft steam puff
        val cupX = base.x + 0.74f
        val cupZ = base.z - 0.12f
        addCylinderPrism(fb, cam, Vec3(cupX, 1.02f, cupZ), 0.14f, 0.03f, 10, Color.parseColor("#E2E8F0"), lightDir)
        addCylinderPrism(fb, cam, Vec3(cupX, 1.09f, cupZ), 0.088f, 0.13f, 10, Color.parseColor("#FFFFFF"), lightDir)
        addCylinderPrism(fb, cam, Vec3(cupX, 1.15f, cupZ), 0.074f, 0.025f, 10, Color.parseColor("#B4692B"), lightDir)
        addShadedBox(fb, cam, Vec3(cupX + 0.095f, 1.09f, cupZ), 0.055f, 0.08f, 0.03f, Color.parseColor("#E2E8F0"), lightDir)
        addRisingSteamPuffs3D(fb, cam, origin = Vec3(cupX, 1.18f, cupZ), timeSec = timeSec, puffCount = 2)

        addTextSignboard3D(
            fb, cam,
            cx = base.x, cy = 0.62f, cz = base.z + 0.18f,
            w = 1.12f, h = 0.25f,
            bgColor = Color.parseColor("#FFFBEB"),
            borderColor = Color.parseColor("#92400E"),
            text = "SACHIV / PRADHAN",
            textColor = Color.parseColor("#451A03"),
            maxFontPx = 14f
        )
    }

    /**
     * 3D Wi-Fi Router mounted on bracket beside the Panchayat Bhawan sign with dual antennas & blinking cyan LED.
     */
    private fun buildWifiRouter3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val routerBody = Color.parseColor("#1E293B")
        val routerTop = Color.parseColor("#F8FAFC")
        val bracketCol = Color.parseColor("#64748B")
        // Compact wall bracket shelf
        addShadedBox(fb, cam, Vec3(base.x, base.y - 0.10f, base.z + 0.06f), 0.62f, 0.05f, 0.36f, bracketCol, lightDir)
        // Router box + white top shell
        addShadedBox(fb, cam, Vec3(base.x, base.y, base.z), 0.52f, 0.12f, 0.30f, routerBody, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.065f, base.z), 0.50f, 0.03f, 0.28f, routerTop, lightDir)
        // Dual Wi-Fi antennas rising symmetrically on left & right back corners
        addCylinderPrism(fb, cam, Vec3(base.x - 0.20f, base.y + 0.26f, base.z + 0.09f), 0.025f, 0.42f, 6, routerBody, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.20f, base.y + 0.26f, base.z + 0.09f), 0.025f, 0.42f, 6, routerBody, lightDir)
        // Blinking cyan LED indicator + halo
        val cyanBlinkOn = sin(timeSec * 6.5f) > -0.25f
        val ledCol = if (cyanBlinkOn) Color.parseColor("#22D3EE") else Color.parseColor("#0E7490")
        addShadedBox(fb, cam, Vec3(base.x - 0.08f, base.y, base.z - 0.16f), 0.065f, 0.045f, 0.03f, ledCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.06f, base.y, base.z - 0.16f), 0.055f, 0.045f, 0.03f, Color.parseColor("#38BDF8"), lightDir)
        if (cyanBlinkOn) {
            addLightHalo(fb, cam, Vec3(base.x - 0.08f, base.y, base.z - 0.19f), 54f, Color.argb(185, 34, 211, 238))
        }
    }

    /**
     * 3D CCTV Camera mounted beside the Panchayat Bhawan sign with protective visor hood, lens & pulsing red REC LED.
     */
    private fun buildCctvCamera3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val shell = Color.parseColor("#F1F5F9")
        val mount = Color.parseColor("#475569")
        val lens = Color.parseColor("#0F172A")
        // L-arm bracket
        addShadedBox(fb, cam, Vec3(base.x, base.y, base.z + 0.12f), 0.10f, 0.10f, 0.30f, mount, lightDir)
        // Cylindrical camera barrel + top visor hood
        addShadedBox(fb, cam, Vec3(base.x, base.y - 0.04f, base.z - 0.04f), 0.22f, 0.20f, 0.42f, shell, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.07f, base.z - 0.08f), 0.25f, 0.04f, 0.48f, Color.parseColor("#CBD5E1"), lightDir)
        // Dark glass camera lens face
        addQuad(
            fb, cam,
            Vec3(base.x - 0.08f, base.y - 0.11f, base.z - 0.26f),
            Vec3(base.x + 0.08f, base.y - 0.11f, base.z - 0.26f),
            Vec3(base.x + 0.08f, base.y + 0.03f, base.z - 0.26f),
            Vec3(base.x - 0.08f, base.y + 0.03f, base.z - 0.26f),
            lens, Color.parseColor("#334155"), 1.2f
        )
        // Tiny pulsing red REC indicator dot + subtle glow
        val recOn = sin(timeSec * 5.2f) > -0.15f
        val recCol = if (recOn) Color.parseColor("#EF4444") else Color.parseColor("#7F1D1D")
        addShadedSphere(
            fb, cam,
            center = Vec3(base.x + 0.07f, base.y + 0.01f, base.z - 0.27f),
            radiusX = 0.032f,
            radiusY = 0.032f,
            litColor = recCol,
            midColor = recCol,
            shadeColor = Color.parseColor("#7F1D1D"),
            lightDir = lightDir,
            outlineColor = Color.TRANSPARENT
        )
        if (recOn) {
            addLightHalo(fb, cam, Vec3(base.x + 0.07f, base.y + 0.01f, base.z - 0.29f), 46f, Color.argb(195, 239, 68, 68))
        }
    }

    /**
     * 3D Galvanized Metal Water Bucket (`Balti`) with ribbed collar, curved handle & cool blue water fill.
     */
    private fun buildWaterBucket3D(base: Vec3, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val steel = Color.parseColor("#94A3B8")
        val steelRim = Color.parseColor("#E2E8F0")
        val water = Color.parseColor("#38BDF8")
        addProjectedGroundShadow(fb, cam, base.x - 0.42f, base.z - 0.38f, 0.84f, 0.76f, lightDir, 48)
        addCylinderPrism(fb, cam, Vec3(base.x, 0.26f, base.z), 0.28f, 0.52f, 10, steel, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 0.52f, base.z), 0.31f, 0.06f, 10, steelRim, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 0.54f, base.z), 0.25f, 0.02f, 10, water, lightDir)
        // Metal arch handle
        addShadedBox(fb, cam, Vec3(base.x - 0.29f, 0.66f, base.z), 0.04f, 0.28f, 0.04f, Color.parseColor("#475569"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.29f, 0.66f, base.z), 0.04f, 0.28f, 0.04f, Color.parseColor("#475569"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x, 0.80f, base.z), 0.60f, 0.045f, 0.045f, Color.parseColor("#334155"), lightDir)
    }

    private fun buildBiometricMachine3D(base: Vec3, isError: Boolean, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val shakeX = if (isError) sin(timeSec * 42f) * 0.065f else 0f
        val bx = base.x + shakeX
        addProjectedGroundShadow(fb, cam, bx - 0.46f, base.z - 0.44f, 0.92f, 0.88f, lightDir, 56)
        // Weighted metal floor base + collar + tall steel podium stand
        addShadedBox(fb, cam, Vec3(bx, 0.07f, base.z), 0.72f, 0.14f, 0.72f, Color.parseColor("#1E293B"), lightDir)
        addCylinderPrism(fb, cam, Vec3(bx, 0.18f, base.z), 0.18f, 0.10f, 8, Color.parseColor("#334155"), lightDir)
        addCylinderPrism(fb, cam, Vec3(bx, 0.86f, base.z), 0.085f, 1.40f, 8, Color.parseColor("#64748B"), lightDir)
        // Top angled biometric kiosk scanner housing
        addShadedBox(fb, cam, Vec3(bx, 1.70f, base.z - 0.04f), 0.78f, 0.58f, 0.46f, Color.parseColor("#334155"), lightDir)
        val screenCol = if (isError) Color.parseColor("#991B1B") else Color.parseColor("#0284C7")
        addQuad(
            fb, cam,
            Vec3(bx - 0.26f, 1.56f, base.z - 0.28f), Vec3(bx + 0.08f, 1.56f, base.z - 0.28f),
            Vec3(bx + 0.08f, 1.88f, base.z - 0.28f), Vec3(bx - 0.26f, 1.88f, base.z - 0.28f),
            screenCol, Color.parseColor("#0F172A"), 1.6f
        )
        // Illuminated fingerprint thumb scanner pad
        val thumbPadCol = if (isError) Color.parseColor("#F87171") else Color.parseColor("#38BDF8")
        addQuad(
            fb, cam,
            Vec3(bx + 0.14f, 1.46f, base.z - 0.28f), Vec3(bx + 0.32f, 1.46f, base.z - 0.28f),
            Vec3(bx + 0.32f, 1.64f, base.z - 0.28f), Vec3(bx + 0.14f, 1.64f, base.z - 0.28f),
            thumbPadCol, Color.parseColor("#0F172A"), 1.2f
        )
        val flashOn = !isError || sin(timeSec * 16f) > 0f
        val ledCol = when {
            isError && flashOn -> Color.parseColor("#EF4444")
            isError -> Color.parseColor("#450A0A")
            else -> Color.parseColor("#22C55E")
        }
        addShadedBox(fb, cam, Vec3(bx + 0.23f, 1.80f, base.z - 0.27f), 0.13f, 0.13f, 0.08f, ledCol, lightDir)
        if (flashOn) {
            val haloCol = if (isError) Color.argb(205, 239, 68, 68) else Color.argb(145, 34, 197, 94)
            addLightHalo(fb, cam, Vec3(bx + 0.23f, 1.80f, base.z - 0.31f), if (isError) 86f else 64f, haloCol)
        }
    }

    private fun buildLoudspeakerPole3D(
        base: Vec3,
        emitSoundwaves: Boolean,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        addProjectedGroundShadow(fb, cam, base.x - 0.35f, base.z - 0.35f, 0.7f, 0.7f, lightDir, 46)
        addShadedBox(fb, cam, Vec3(base.x, 1.95f, base.z), 0.14f, 3.9f, 0.14f, Color.parseColor("#475569"), lightDir)
        val pulse = 1f + 0.07f * sin(timeSec * 12f)
        addShadedPyramid(fb, cam, Vec3(base.x - 0.32f, 3.75f, base.z), 0.44f * pulse, 0.42f, Color.parseColor("#F1F5F9"), lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x + 0.32f, 3.65f, base.z), 0.44f * pulse, 0.42f, Color.parseColor("#E2E8F0"), lightDir)
        if (emitSoundwaves) {
            addSoundWaveEmitter(fb, cam, Vec3(base.x, 3.72f, base.z - 0.2f), 92f, Color.parseColor("#FACC15"))
        }
    }

    private fun buildDjLoudspeaker3D(
        base: Vec3,
        emitSoundwaves: Boolean,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        addProjectedGroundShadow(fb, cam, base.x - 0.75f, base.z - 0.55f, 1.5f, 1.1f, lightDir, 62)
        val pulse = 1f + 0.05f * abs(sin(timeSec * 12f))
        addShadedBox(fb, cam, Vec3(base.x, 0.85f, base.z), 1.18f * pulse, 1.7f, 0.86f, Color.parseColor("#1E1B2E"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x, 2.05f, base.z), 1.05f * pulse, 0.86f, 0.78f, Color.parseColor("#6D28D9"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 0.65f, base.z - 0.45f), 0.36f * pulse, 0.10f, 8, Color.parseColor("#FACC15"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 1.32f, base.z - 0.45f), 0.24f * pulse, 0.10f, 8, Color.parseColor("#38BDF8"), lightDir)
        if (emitSoundwaves) {
            addSoundWaveEmitter(fb, cam, Vec3(base.x, 1.25f, base.z - 0.55f), 115f, Color.parseColor("#38BDF8"))
        }
    }

    private fun addSoundWaveEmitter(fb: FrameBuffer, cam: Cam3D, pos: Vec3, baseRadiusAt10: Float, color: Int) {
        val proj = projectPointWithDepth(cam, pos) ?: return
        val scaledR = (baseRadiusAt10 * (10f / proj.third)).coerceIn(24f, 180f)
        fb.soundWaves.add(ProjectedSoundWave(proj.first, proj.second, scaledR, color))
    }

    private fun buildCharpai3D(base: Vec3, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val wood = Color.parseColor("#78350F")
        val rope = Color.parseColor("#D4A373")
        addProjectedGroundShadow(fb, cam, base.x - 1.15f, base.z - 0.65f, 2.3f, 1.3f, lightDir, 54)
        for (lx in floatArrayOf(-0.92f, 0.92f)) {
            for (lz in floatArrayOf(-0.46f, 0.46f)) {
                addShadedBox(fb, cam, Vec3(base.x + lx, 0.26f, base.z + lz), 0.12f, 0.52f, 0.12f, wood, lightDir)
            }
        }
        addShadedBox(fb, cam, Vec3(base.x, 0.56f, base.z), 2.05f, 0.14f, 1.08f, wood, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, 0.60f, base.z), 1.85f, 0.08f, 0.88f, rope, lightDir)
    }

    private fun addRisingSteamPuffs3D(
        fb: FrameBuffer,
        cam: Cam3D,
        origin: Vec3,
        timeSec: Float,
        puffCount: Int = 5
    ) {
        for (i in 0 until puffCount) {
            val cycle = ((timeSec * 0.58f + i.toFloat() / puffCount) % 1f + 1f) % 1f
            val driftX = sin(timeSec * 1.9f + i * 1.55f) * (0.06f + cycle * 0.22f)
            val driftZ = cos(timeSec * 1.6f + i * 1.2f) * 0.08f * cycle
            val pos = Vec3(origin.x + driftX, origin.y + cycle * 1.25f, origin.z + driftZ)
            val proj = projectPointWithDepth(cam, pos) ?: continue
            val worldR = 0.11f + cycle * 0.25f
            val screenR = (worldR * cam.focalLenPx / proj.third).coerceIn(5f, 76f)
            val alpha = (sin(cycle * PI).toFloat() * 142f).toInt().coerceIn(0, 145)
            if (alpha > 8) {
                fb.items.add(
                    ProjectedSphere(
                        avgDepth = proj.third - 0.08f,
                        cx = proj.first,
                        cy = proj.second,
                        rx = screenR,
                        ry = screenR * 0.82f,
                        litColor = Color.TRANSPARENT,
                        midColor = Color.argb(alpha, 255, 252, 245),
                        shadeColor = Color.TRANSPARENT,
                        outlineColor = Color.TRANSPARENT,
                        lightOffX = 0f,
                        lightOffY = 0f,
                        isSoftShadow = true
                    )
                )
            }
        }
    }

    /**
     * 3D Jalebi & Chai Bhatti Stall:
     * Detailed wooden counter, striped red-white awning on timber posts, mud/brick bhatti firebox with
     * glowing warm embers under a gleaming brass kadhai & chai kettle, stacked plates, and two wooden benches in front!
     */
    private fun buildJalebiStall3D(
        base: Vec3,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer,
        includeBenches: Boolean = true
    ) {
        val woodDark = Color.parseColor("#6B3F21")
        val woodLight = Color.parseColor("#A4673B")
        val plankTop = Color.parseColor("#E5C9A3")
        val brassKadhai = Color.parseColor("#D99B26")
        val emberGlow = if (sin(timeSec * 8.4f) > 0f) Color.parseColor("#FF5714") else Color.parseColor("#FACC15")

        addProjectedGroundShadow(fb, cam, base.x - 1.95f, base.z - 0.85f, 3.9f, 2.2f, lightDir, 62)

        // Back wooden stall structure & front counter + plank top
        addShadedBox(fb, cam, Vec3(base.x, 1.50f, base.z + 1.05f), 3.4f, 2.95f, 1.15f, woodDark, lightDir, SurfaceMaterial.WOOD_DOOR)
        addShadedBox(fb, cam, Vec3(base.x, 0.58f, base.z), 3.6f, 1.16f, 0.96f, woodLight, lightDir, SurfaceMaterial.WOOD_DOOR)
        addShadedBox(fb, cam, Vec3(base.x, 1.22f, base.z - 0.04f), 3.8f, 0.12f, 1.10f, plankTop, lightDir)

        // Timber front awning posts & slanted striped red-white awning
        for (px in floatArrayOf(-1.68f, 1.68f)) {
            addShadedBox(fb, cam, Vec3(base.x + px, 1.95f, base.z - 0.46f), 0.14f, 2.45f, 0.14f, woodDark, lightDir)
        }
        val stripeCols = intArrayOf(
            Color.parseColor("#DC2626"), Color.parseColor("#FFFFFF"),
            Color.parseColor("#DC2626"), Color.parseColor("#FFFFFF"),
            Color.parseColor("#DC2626"), Color.parseColor("#FFFFFF")
        )
        val segW = 3.96f / stripeCols.size
        for (i in stripeCols.indices) {
            val sx0 = base.x - 1.98f + i * segW
            val sx1 = sx0 + segW
            addQuad(
                fb, cam,
                Vec3(sx0, 2.86f, base.z - 0.86f), Vec3(sx1, 2.86f, base.z - 0.86f),
                Vec3(sx1, 3.38f, base.z + 0.82f), Vec3(sx0, 3.38f, base.z + 0.82f),
                stripeCols[i], Color.parseColor("#7F1D1D"), 1.0f
            )
        }
        addTextSignboard3D(
            fb, cam,
            cx = base.x, cy = 3.60f, cz = base.z + 0.56f,
            w = 3.1f, h = 0.44f,
            bgColor = Color.parseColor("#FACC15"),
            borderColor = Color.parseColor("#7C2D12"),
            text = "CHAI & GARAM JALEBI",
            textColor = Color.parseColor("#7C2D12"),
            maxFontPx = 20f
        )

        // Mud/brick Bhatti Stove + Glowing Warm Embers underneath Brass Kadhai & Tea Kettle
        val bhattiX = base.x - 0.92f
        addCylinderPrism(fb, cam, Vec3(bhattiX, 1.40f, base.z - 0.02f), 0.44f, 0.26f, 8, Color.parseColor("#9A4022"), lightDir, SurfaceMaterial.RED_BRICK)
        addQuad(
            fb, cam,
            Vec3(bhattiX - 0.18f, 1.30f, base.z - 0.46f), Vec3(bhattiX + 0.18f, 1.30f, base.z - 0.46f),
            Vec3(bhattiX + 0.18f, 1.45f, base.z - 0.46f), Vec3(bhattiX - 0.18f, 1.45f, base.z - 0.46f),
            emberGlow, Color.parseColor("#7C2D12"), 1.0f
        )
        addLightHalo(fb, cam, Vec3(bhattiX, 1.38f, base.z - 0.52f), 82f, Color.argb(175, 255, 118, 28))

        // Brass Kadhai with crispy saffron jalebi rings + steam puffs
        addCylinderPrism(fb, cam, Vec3(bhattiX, 1.62f, base.z - 0.02f), 0.48f, 0.18f, 10, brassKadhai, lightDir)
        addCylinderPrism(fb, cam, Vec3(bhattiX, 1.71f, base.z - 0.02f), 0.36f, 0.05f, 10, Color.parseColor("#F59E0B"), lightDir)
        addRisingSteamPuffs3D(fb, cam, origin = Vec3(bhattiX, 1.82f, base.z - 0.02f), timeSec = timeSec, puffCount = 5)

        // Aluminum Chai Kettle + Glass Jalebi Showcase + Neatly Stacked Steel Plates on counter right
        addCylinderPrism(fb, cam, Vec3(base.x + 0.06f, 1.46f, base.z - 0.04f), 0.24f, 0.36f, 8, Color.parseColor("#CBD5E1"), lightDir)
        addRisingSteamPuffs3D(fb, cam, origin = Vec3(base.x + 0.06f, 1.68f, base.z - 0.04f), timeSec = timeSec + 0.4f, puffCount = 3)
        addShadedBox(fb, cam, Vec3(base.x + 0.82f, 1.54f, base.z - 0.02f), 0.88f, 0.48f, 0.54f, Color.argb(185, 186, 230, 253), lightDir)
        // Stacked serving plates beside showcase
        for (pIdx in 0..3) {
            addCylinderPrism(fb, cam, Vec3(base.x + 1.48f, 1.31f + pIdx * 0.048f, base.z - 0.06f), 0.21f, 0.036f, 10, Color.parseColor("#E2E8F0"), lightDir)
        }

        // Two Wooden Customer Benches placed cleanly in front of the stall
        if (includeBenches) {
            buildWoodenBench3D(Vec3(base.x - 1.05f, 0f, base.z - 1.75f), lightDir, cam, fb)
            buildWoodenBench3D(Vec3(base.x + 1.05f, 0f, base.z - 1.75f), lightDir, cam, fb)
        }

        if (fb.activeLighting == LightingMode.NIGHT || fb.activeLighting == LightingMode.EVENING) {
            val haloAlpha = if (fb.activeLighting == LightingMode.NIGHT) 168 else 92
            addLightHalo(fb, cam, Vec3(base.x, 2.55f, base.z - 0.2f), 190f, Color.argb(haloAlpha, 255, 202, 78))
        }
    }

    /**
     * Peaceful Resting White Desi Cow beside the Neem Tree Chabutra (subtle chewing & tail flick).
     */
    private fun buildRestingCow3D(
        base: Vec3,
        timeSec: Float,
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val whiteCoat = if (lighting == LightingMode.NIGHT) Color.parseColor("#B8B4AC") else Color.parseColor("#FAF6EE")
        val warmShade = if (lighting == LightingMode.NIGHT) Color.parseColor("#8A7B6D") else Color.parseColor("#DFCBB3")
        val hornCol = Color.parseColor("#475569")
        addProjectedGroundShadow(fb, cam, base.x - 0.95f, base.z - 0.55f, 1.9f, 1.1f, lightDir, 52)
        // Folded legs resting flat on ground + seated torso + Desi shoulder hump
        addShadedBox(fb, cam, Vec3(base.x, 0.34f, base.z), 1.42f, 0.62f, 0.78f, whiteCoat, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.36f, 0.72f, base.z), 0.40f, 0.24f, 0.44f, warmShade, lightDir)
        // Raised head gently chewing cud + curved horns + slow tail flick
        val chew = sin(timeSec * 3.1f) * 0.025f
        addShadedBox(fb, cam, Vec3(base.x + 0.84f, 0.62f + chew, base.z - 0.04f), 0.46f, 0.42f, 0.40f, whiteCoat, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.68f, 0.68f + chew, base.z - 0.26f), 0.14f, 0.10f, 0.12f, warmShade, lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x + 0.78f, 0.92f, base.z - 0.16f), 0.10f, 0.22f, hornCol, lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x + 0.78f, 0.92f, base.z + 0.08f), 0.10f, 0.22f, hornCol, lightDir)
        val tailFlick = sin(timeSec * 2.8f) * 0.14f
        addShadedBox(fb, cam, Vec3(base.x - 0.74f, 0.26f, base.z + tailFlick), 0.14f, 0.24f, 0.10f, warmShade, lightDir)
    }

    /**
     * Lightweight parked Red Tractor Silhouette near the distant Phulera crop fields (`khet`) for Drone Flyovers.
     */
    private fun buildDistantTractorSilhouette3D(
        base: Vec3,
        lighting: LightingMode,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val red = if (lighting == LightingMode.NIGHT) Color.parseColor("#78241C") else Color.parseColor("#C0392B")
        val tire = if (lighting == LightingMode.NIGHT) Color.parseColor("#111827") else Color.parseColor("#1E293B")
        addProjectedGroundShadow(fb, cam, base.x - 1.35f, base.z - 0.75f, 2.7f, 1.5f, lightDir, 44)
        addShadedBox(fb, cam, Vec3(base.x + 0.28f, 0.96f, base.z), 1.65f, 0.78f, 0.95f, red, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.56f, 1.48f, base.z), 0.20f, 0.55f, 0.78f, Color.parseColor("#475569"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x - 0.68f, 0.62f, base.z), 0.62f, 1.24f, 8, tire, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.88f, 0.36f, base.z), 0.36f, 1.12f, 8, tire, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.68f, 1.60f, base.z - 0.16f), 0.10f, 0.52f, 0.10f, Color.parseColor("#334155"), lightDir)
    }

    /**
     * Foreground Cinema Parallax:
     * Low-poly stone courtyard boundary bollards + overhanging outer Neem leaf sprigs placed strictly
     * near the extreme outer edges of the courtyard so `DRONE_ESTABLISHING` & `STEADICAM_ORBIT` get rich 3D depth.
     */
    private fun buildForegroundCinemaParallax3D(
        lighting: LightingMode,
        timeSec: Float,
        lightDir: Vec3,
        cam: Cam3D,
        fb: FrameBuffer
    ) {
        val stoneCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#545B66") else Color.parseColor("#B8AA96")
        val capCol = if (lighting == LightingMode.NIGHT) Color.parseColor("#6B3629") else Color.parseColor("#B6573E")
        val leafLit = if (lighting == LightingMode.NIGHT) Color.parseColor("#2A5E3B") else Color.parseColor("#52A642")
        val leafMid = if (lighting == LightingMode.NIGHT) Color.parseColor("#1B4229") else Color.parseColor("#2D7636")
        val leafDeep = if (lighting == LightingMode.NIGHT) Color.parseColor("#11291A") else Color.parseColor("#174723")

        // Extreme outer-left & outer-right foreground stone boundary bollards
        for (px in floatArrayOf(-6.55f, 6.55f)) {
            addProjectedGroundShadow(fb, cam, px - 0.45f, -1.95f, 0.90f, 0.80f, lightDir, 42)
            addShadedBox(fb, cam, Vec3(px, 0.56f, -1.55f), 0.56f, 1.12f, 0.56f, stoneCol, lightDir, SurfaceMaterial.COURTYARD_PAVING)
            addShadedBox(fb, cam, Vec3(px, 1.18f, -1.55f), 0.68f, 0.14f, 0.68f, capCol, lightDir, SurfaceMaterial.RED_BRICK)
        }

        // Subtle overhanging low-poly Neem leaf clusters near extreme upper-left & upper-right outer edges
        val breeze = sin(timeSec * 1.45f) * 0.08f
        val cornerSprigs = arrayOf(
            Vec3(-6.95f + breeze, 4.48f, -1.25f) to 0.72f,
            Vec3(-6.20f + breeze, 4.72f, -1.10f) to 0.56f,
            Vec3(6.95f - breeze, 4.48f, -1.25f) to 0.72f,
            Vec3(6.20f - breeze, 4.72f, -1.10f) to 0.56f
        )
        for ((pos, rad) in cornerSprigs) {
            addShadedSphere(
                fb, cam,
                center = pos,
                radiusX = rad * 1.18f,
                radiusY = rad * 0.72f,
                litColor = leafLit,
                midColor = leafMid,
                shadeColor = leafDeep,
                lightDir = lightDir,
                outlineColor = Color.argb(40, 12, 32, 16)
            )
        }
    }

    /**
     * Classic Parked Vintage Indian Village Bicycle (Atlas-style black tubular diamond frame,
     * round spoked tires, curved chrome handlebars, brown leather saddle, rear luggage carrier).
     */
    private fun buildBicycle3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val tireCol = Color.parseColor("#181E29")
        val rimCol = Color.parseColor("#CBD5E1")
        val frameCol = Color.parseColor("#111827")
        val chrome = Color.parseColor("#E2E8F0")
        val leather = Color.parseColor("#78350F")
        addProjectedGroundShadow(fb, cam, base.x - 1.05f, base.z - 0.28f, 2.1f, 0.56f, lightDir, 44)

        // Rear & Front Circular Wheels (outer dark rubber tire + inner silver rim hub)
        for (wx in floatArrayOf(-0.62f, 0.62f)) {
            addShadedSphere(
                fb, cam,
                center = Vec3(base.x + wx, 0.40f, base.z),
                radiusX = 0.36f,
                radiusY = 0.36f,
                litColor = Color.parseColor("#334155"),
                midColor = tireCol,
                shadeColor = Color.parseColor("#0B0F19"),
                lightDir = lightDir,
                outlineColor = Color.argb(140, 10, 12, 18)
            )
            addShadedSphere(
                fb, cam,
                center = Vec3(base.x + wx, 0.40f, base.z - 0.04f),
                radiusX = 0.24f,
                radiusY = 0.24f,
                litColor = Color.argb(165, 226, 232, 240),
                midColor = Color.argb(120, 148, 163, 184),
                shadeColor = Color.argb(95, 71, 85, 105),
                lightDir = lightDir,
                outlineColor = rimCol
            )
        }
        // Tubular Diamond Frame (top bar, seat tube, front fork, rear carrier)
        addShadedBox(fb, cam, Vec3(base.x + 0.04f, 0.86f, base.z), 0.92f, 0.07f, 0.07f, frameCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.26f, 0.68f, base.z), 0.07f, 0.66f, 0.07f, frameCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.48f, 0.74f, base.z), 0.08f, 0.72f, 0.08f, frameCol, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.64f, 0.78f, base.z), 0.46f, 0.06f, 0.22f, Color.parseColor("#334155"), lightDir)
        // Leather Saddle + Chrome Handlebar + Woven Front Basket
        addShadedBox(fb, cam, Vec3(base.x - 0.28f, 1.04f, base.z), 0.28f, 0.10f, 0.16f, leather, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.46f, 1.12f, base.z), 0.10f, 0.08f, 0.54f, chrome, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.68f, 0.96f, base.z), 0.26f, 0.22f, 0.28f, Color.parseColor("#B45309"), lightDir)
    }

    private fun buildTractor3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val red = Color.parseColor("#C0392B")
        val tire = Color.parseColor("#1E293B")
        val rumble = sin(timeSec * 24f) * 0.02f
        addProjectedGroundShadow(fb, cam, base.x - 1.45f, base.z - 0.85f, 2.9f, 1.7f, lightDir, 68)
        // Main Engine Hood
        addShadedBox(fb, cam, Vec3(base.x + 0.32f, 1.05f + rumble, base.z), 1.75f, 0.85f, 1.05f, red, lightDir)
        // Rear & Front Tires
        addCylinderPrism(fb, cam, Vec3(base.x - 0.72f, 0.68f, base.z), 0.68f, 1.38f, 10, tire, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.92f, 0.40f, base.z), 0.40f, 1.24f, 8, tire, lightDir)
        // Exhaust Chimneys + Puffs
        addShadedBox(fb, cam, Vec3(base.x + 0.72f, 1.75f + rumble, base.z - 0.2f), 0.12f, 0.65f, 0.12f, Color.parseColor("#475569"), lightDir)
        val puffLift = (timeSec * 1.1f) % 1f
        addShadedBox(fb, cam, Vec3(base.x + 0.72f, 2.25f + puffLift * 0.65f, base.z - 0.2f), 0.24f, 0.22f, 0.22f, Color.argb(145, 226, 232, 240), lightDir)
    }

    private fun buildCow3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val cream = Color.parseColor("#F5EFE6")
        val patch = Color.parseColor("#A47148")
        addProjectedGroundShadow(fb, cam, base.x - 0.95f, base.z - 0.55f, 1.9f, 1.1f, lightDir, 56)
        // Legs
        for (lx in floatArrayOf(-0.55f, 0.55f)) {
            for (lz in floatArrayOf(-0.24f, 0.24f)) {
                addShadedBox(fb, cam, Vec3(base.x + lx, 0.35f, base.z + lz), 0.14f, 0.7f, 0.14f, cream, lightDir)
            }
        }
        // Body + Desi Hump
        addShadedBox(fb, cam, Vec3(base.x, 0.95f, base.z), 1.48f, 0.78f, 0.76f, cream, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.35f, 1.42f, base.z), 0.44f, 0.26f, 0.48f, patch, lightDir)
        // Head + Horns + Tail Swish
        val chew = sin(timeSec * 4.2f) * 0.03f
        addShadedBox(fb, cam, Vec3(base.x + 0.92f, 1.12f + chew, base.z), 0.52f, 0.48f, 0.46f, cream, lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x + 0.86f, 1.48f, base.z - 0.16f), 0.12f, 0.26f, Color.parseColor("#475569"), lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x + 0.86f, 1.48f, base.z + 0.16f), 0.12f, 0.26f, Color.parseColor("#475569"), lightDir)
        val tailWag = sin(timeSec * 5f) * 0.18f
        addShadedBox(fb, cam, Vec3(base.x - 0.82f, 0.85f, base.z + tailWag), 0.10f, 0.55f, 0.10f, patch, lightDir)
    }

    private fun buildDog3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val tan = Color.parseColor("#C98E4E")
        addProjectedGroundShadow(fb, cam, base.x - 0.5f, base.z - 0.35f, 1.0f, 0.7f, lightDir, 44)
        addShadedBox(fb, cam, Vec3(base.x, 0.36f, base.z), 0.68f, 0.42f, 0.36f, tan, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.38f, 0.62f, base.z), 0.32f, 0.32f, 0.30f, tan, lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x - 0.36f, 0.86f, base.z - 0.10f), 0.10f, 0.18f, Color.parseColor("#78350F"), lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x - 0.36f, 0.86f, base.z + 0.10f), 0.10f, 0.18f, Color.parseColor("#78350F"), lightDir)
        val wag = sin(timeSec * 9f) * 0.14f
        addShadedBox(fb, cam, Vec3(base.x + 0.42f, 0.56f, base.z + wag), 0.22f, 0.10f, 0.10f, tan, lightDir)
    }

    private fun buildMonkey3D(pos: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val fur = Color.parseColor("#8D5524")
        val face = Color.parseColor("#F1C27D")
        val bob = abs(sin(timeSec * 2.5f)) * 0.08f
        addShadedBox(fb, cam, Vec3(pos.x, pos.y + 0.26f + bob, pos.z), 0.38f, 0.46f, 0.32f, fur, lightDir)
        addShadedBox(fb, cam, Vec3(pos.x, pos.y + 0.60f + bob, pos.z), 0.30f, 0.28f, 0.28f, face, lightDir)
        val tailSw = sin(timeSec * 4.5f) * 0.22f
        addShadedBox(fb, cam, Vec3(pos.x - 0.28f, pos.y + 0.42f + bob, pos.z + tailSw), 0.36f, 0.08f, 0.08f, fur, lightDir)
    }

    /**
     * Classic Desi Handpump (`Chaapa-Kal`) with damp dark-slate wet stone apron base,
     * glistening water puddle sheen, cast-iron green/teal pump column, spout & animated water drip.
     */
    private fun buildHandpump3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val castIron = Color.parseColor("#2E5C55")
        val ironDark = Color.parseColor("#1D3D39")
        val wetStone = Color.parseColor("#55626E")
        val dryStone = Color.parseColor("#8D99A6")
        addProjectedGroundShadow(fb, cam, base.x - 0.78f, base.z - 0.68f, 1.56f, 1.36f, lightDir, 52)
        // Wide octagonal wet-stone masonry apron + damp sheen pool under the spout
        addCylinderPrism(fb, cam, Vec3(base.x, 0.08f, base.z), 0.74f, 0.16f, 8, dryStone, lightDir, SurfaceMaterial.COURTYARD_PAVING)
        addCylinderPrism(fb, cam, Vec3(base.x - 0.18f, 0.15f, base.z - 0.05f), 0.44f, 0.04f, 8, wetStone, lightDir)
        addShadedSphere(
            fb, cam,
            center = Vec3(base.x - 0.34f, 0.17f, base.z - 0.06f),
            radiusX = 0.26f,
            radiusY = 0.09f,
            litColor = Color.argb(175, 165, 224, 248),
            midColor = Color.argb(150, 72, 134, 168),
            shadeColor = Color.argb(135, 38, 72, 92),
            lightDir = lightDir,
            outlineColor = Color.TRANSPARENT
        )
        // Flanged cast-iron pump column, head cap, spout & curved lever handle
        addCylinderPrism(fb, cam, Vec3(base.x, 0.24f, base.z), 0.22f, 0.18f, 8, ironDark, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 0.80f, base.z), 0.14f, 1.04f, 8, castIron, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 1.38f, base.z), 0.19f, 0.18f, 8, ironDark, lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.28f, 0.98f, base.z), 0.36f, 0.11f, 0.11f, castIron, lightDir)
        // Gentle water droplet falling from spout onto wet stone base
        val dropFrac = (timeSec * 1.45f) % 1.0f
        val dropY = 0.92f - dropFrac * 0.74f
        addShadedSphere(
            fb, cam,
            center = Vec3(base.x - 0.43f, dropY, base.z),
            radiusX = 0.036f,
            radiusY = 0.052f,
            litColor = Color.parseColor("#E0F2FE"),
            midColor = Color.parseColor("#38BDF8"),
            shadeColor = Color.parseColor("#0284C7"),
            lightDir = lightDir,
            outlineColor = Color.TRANSPARENT
        )
        // Classic heavy red/iron pump lever handle
        val pumpAngle = sin(timeSec * 3.4f) * 0.08f
        addShadedBox(fb, cam, Vec3(base.x + 0.34f, 1.24f + pumpAngle, base.z), 0.66f, 0.09f, 0.09f, Color.parseColor("#B91C1C"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.68f, 1.22f + pumpAngle, base.z), 0.065f, 0.14f, 6, ironDark, lightDir)
    }

    /**
     * Iconic Phulera Overhead Water Tanki:
     * 4 concrete support columns with 2 horizontal cross-bracing tie rings, vertical steel maintenance
     * ladder with rungs, central riser & outlet pipes, conical hopper underside, cylindrical concrete
     * reservoir with weathered sky-blue band, and domed roof cap.
     */
    private fun buildWaterTank3D(base: Vec3, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val concrete = Color.parseColor("#D4DCE4")
        val concreteShade = Color.parseColor("#A7B4C2")
        val accent = Color.parseColor("#0369A1")
        val pipeRust = Color.parseColor("#475569")
        val ladderIron = Color.parseColor("#334155")

        addProjectedGroundShadow(fb, cam, base.x - 1.55f, base.z - 1.45f, 3.1f, 2.9f, lightDir, 54)

        // 4 Concrete Support Pillars
        for (px in floatArrayOf(-0.92f, 0.92f)) {
            for (pz in floatArrayOf(-0.92f, 0.92f)) {
                addShadedBox(fb, cam, Vec3(base.x + px, 2.55f, base.z + pz), 0.26f, 5.10f, 0.26f, concrete, lightDir, SurfaceMaterial.PLASTER_WALL)
            }
        }
        // 2 Horizontal Concrete Cross-Bracing Rings connecting all 4 legs
        for (braceY in floatArrayOf(1.65f, 3.35f)) {
            addShadedBox(fb, cam, Vec3(base.x, braceY, base.z - 0.92f), 1.98f, 0.18f, 0.18f, concreteShade, lightDir)
            addShadedBox(fb, cam, Vec3(base.x, braceY, base.z + 0.92f), 1.98f, 0.18f, 0.18f, concreteShade, lightDir)
            addShadedBox(fb, cam, Vec3(base.x - 0.92f, braceY, base.z), 0.18f, 0.18f, 1.98f, concreteShade, lightDir)
            addShadedBox(fb, cam, Vec3(base.x + 0.92f, braceY, base.z), 0.18f, 0.18f, 1.98f, concreteShade, lightDir)
        }
        // Central Riser & Outlet Water Pipes running vertically beneath the tank
        addCylinderPrism(fb, cam, Vec3(base.x - 0.14f, 2.55f, base.z), 0.15f, 5.05f, 8, pipeRust, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.22f, 2.55f, base.z + 0.10f), 0.09f, 5.05f, 6, Color.parseColor("#64748B"), lightDir)

        // Steel Maintenance Ladder with rungs climbing the front-right column
        val ladX = base.x + 0.62f
        val ladZ = base.z - 1.06f
        addShadedBox(fb, cam, Vec3(ladX - 0.16f, 2.95f, ladZ), 0.05f, 5.85f, 0.05f, ladderIron, lightDir)
        addShadedBox(fb, cam, Vec3(ladX + 0.16f, 2.95f, ladZ), 0.05f, 5.85f, 0.05f, ladderIron, lightDir)
        for (ry in 0..9) {
            addShadedBox(fb, cam, Vec3(ladX, 0.55f + ry * 0.54f, ladZ), 0.34f, 0.045f, 0.045f, ladderIron, lightDir)
        }

        // Tapered Hopper Underside Collar + Main Cylindrical Reservoir + Blue Civic Band + Elevated Observation Deck & Railing + Domed Roof Cap
        addCylinderPrism(fb, cam, Vec3(base.x, 5.05f, base.z), 1.32f, 0.42f, 10, concreteShade, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 5.95f, base.z), 1.62f, 1.68f, 12, concrete, lightDir, SurfaceMaterial.PLASTER_WALL)
        addCylinderPrism(fb, cam, Vec3(base.x, 6.02f, base.z), 1.66f, 0.38f, 12, accent, lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x, 6.84f, base.z), 1.95f, 0.14f, 12, concreteShade, lightDir)
        // Front observation catwalk platform + steel parapet rails for `water_tanki_top` scenes
        addShadedBox(fb, cam, Vec3(base.x, 6.82f, base.z - 1.55f), 4.40f, 0.14f, 1.45f, concreteShade, lightDir)
        addShadedBox(fb, cam, Vec3(base.x, 7.36f, base.z - 2.22f), 4.30f, 0.055f, 0.055f, ladderIron, lightDir)
        for (rx in floatArrayOf(-2.05f, -0.7f, 0.7f, 2.05f)) {
            addShadedBox(fb, cam, Vec3(base.x + rx, 7.12f, base.z - 2.22f), 0.055f, 0.54f, 0.055f, ladderIron, lightDir)
        }
        addShadedPyramid(fb, cam, Vec3(base.x, 7.36f, base.z), 3.30f, 0.90f, accent, lightDir)
    }

    private fun buildSolarPanel3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, base.x - 0.9f, base.z - 0.6f, 1.8f, 1.2f, lightDir, 52)
        addShadedBox(fb, cam, Vec3(base.x, 0.72f, base.z), 0.22f, 1.44f, 0.22f, Color.parseColor("#64748B"), lightDir)
        val glint = ((sin(timeSec * 2.4f) * 0.5f + 0.5f) * 40).toInt()
        val cellCol = Color.rgb(29 + glint, 78 + glint, 216)
        addQuad(
            fb, cam,
            Vec3(base.x - 1.05f, 1.05f, base.z - 0.55f), Vec3(base.x + 1.05f, 1.05f, base.z - 0.55f),
            Vec3(base.x + 1.05f, 1.95f, base.z + 0.45f), Vec3(base.x - 1.05f, 1.95f, base.z + 0.45f),
            cellCol, Color.parseColor("#E2E8F0"), 2.4f
        )
    }

    private fun buildWeddingLights3D(timeSec: Float, cam: Cam3D, fb: FrameBuffer) {
        val colors = intArrayOf(
            Color.parseColor("#FACC15"), Color.parseColor("#EC4899"),
            Color.parseColor("#22C55E"), Color.parseColor("#38BDF8"),
            Color.parseColor("#F97316")
        )
        for (i in 0 until 13) {
            val u = (i / 12f) * 2f - 1f
            val x = u * 5.8f
            val sag = (1f - u * u) * 0.7f
            val y = 4.65f - sag
            val c = colors[(i + (timeSec * 3f).toInt()) % colors.size]
            addLightHalo(fb, cam, Vec3(x, y, 7.2f), 42f, Color.argb(185, Color.red(c), Color.green(c), Color.blue(c)))
        }
    }

    private fun buildElectionBanner3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addShadedBox(fb, cam, Vec3(base.x - 2.3f, base.y - 0.45f, base.z), 0.12f, 1.1f, 0.12f, Color.parseColor("#78350F"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 2.3f, base.y - 0.45f, base.z), 0.12f, 1.1f, 0.12f, Color.parseColor("#78350F"), lightDir)
        addTextSignboard3D(
            fb, cam,
            cx = base.x, cy = base.y + sin(timeSec * 3f) * 0.03f, cz = base.z,
            w = 4.8f, h = 0.72f,
            bgColor = Color.parseColor("#DC2626"),
            borderColor = Color.parseColor("#FACC15"),
            text = "CHUNAV ABHIYAN • PHULERA",
            textColor = Color.parseColor("#FEF08A"),
            maxFontPx = 28f
        )
    }

    private fun buildCrowFlock3D(timeSec: Float, cam: Cam3D, fb: FrameBuffer) {
        for (i in 0..4) {
            val cx = ((i * 2.4f + timeSec * 1.9f) % 14f) - 7f
            val cy = 4.9f + sin(timeSec * 3f + i * 1.3f) * 0.35f
            val cz = 6.5f + (i % 3) * 1.6f
            val flap = sin(timeSec * 14f + i) * 0.22f
            addQuad(
                fb, cam,
                Vec3(cx - 0.38f, cy + flap, cz), Vec3(cx, cy, cz),
                Vec3(cx + 0.38f, cy + flap, cz), Vec3(cx, cy - 0.10f, cz),
                Color.parseColor("#0F172A"), Color.BLACK, 1f
            )
        }
    }

    private fun buildTransformerSparks3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, base.x - 0.6f, base.z - 0.4f, 1.2f, 0.8f, lightDir, 50)
        addShadedBox(fb, cam, Vec3(base.x - 0.45f, 2.0f, base.z), 0.18f, 4.0f, 0.18f, Color.parseColor("#475569"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.45f, 2.0f, base.z), 0.18f, 4.0f, 0.18f, Color.parseColor("#475569"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x, 3.05f, base.z), 1.05f, 0.92f, 0.72f, Color.parseColor("#64748B"), lightDir)
        if (sin(timeSec * 19f) > -0.2f) {
            addLightHalo(fb, cam, Vec3(base.x, 3.55f, base.z - 0.3f), 115f, Color.argb(185, 56, 189, 248))
        }
    }

    private fun buildTeaKettle3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.18f, base.z), 0.22f, 0.36f, 8, Color.parseColor("#E2E8F0"), lightDir)
        val puff = (timeSec * 1.1f) % 1f
        addShadedBox(fb, cam, Vec3(base.x, base.y + 0.45f + puff * 0.4f, base.z), 0.14f, 0.14f, 0.14f, Color.argb(150, 255, 255, 255), lightDir)
    }

    private fun buildSamosaPlate3D(base: Vec3, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addCylinderPrism(fb, cam, Vec3(base.x, base.y + 0.04f, base.z), 0.32f, 0.08f, 10, Color.parseColor("#F1F5F9"), lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x - 0.08f, base.y + 0.18f, base.z), 0.22f, 0.24f, Color.parseColor("#D97706"), lightDir)
        addShadedPyramid(fb, cam, Vec3(base.x + 0.10f, base.y + 0.18f, base.z), 0.22f, 0.24f, Color.parseColor("#B45309"), lightDir)
    }

    private fun buildBoleroJeep3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, base.x - 1.4f, base.z - 0.8f, 2.8f, 1.6f, lightDir, 64)
        addShadedBox(fb, cam, Vec3(base.x, 0.85f, base.z), 2.55f, 0.95f, 1.25f, Color.parseColor("#F8FAFC"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.18f, 1.58f, base.z), 1.68f, 0.68f, 1.18f, Color.parseColor("#F1F5F9"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.1f, 2.02f, base.z), 0.22f, 0.18f, 0.22f, Color.parseColor("#F59E0B"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x - 0.78f, 0.38f, base.z), 0.38f, 1.32f, 8, Color.parseColor("#1E293B"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.78f, 0.38f, base.z), 0.38f, 1.32f, 8, Color.parseColor("#1E293B"), lightDir)
    }

    private fun buildAutoRickshaw3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, base.x - 1.1f, base.z - 0.7f, 2.2f, 1.4f, lightDir, 58)
        addShadedBox(fb, cam, Vec3(base.x, 0.75f, base.z), 1.85f, 0.85f, 1.1f, Color.parseColor("#16A34A"), lightDir)
        addShadedBox(fb, cam, Vec3(base.x - 0.1f, 1.45f, base.z), 1.55f, 0.65f, 1.05f, Color.parseColor("#FACC15"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x - 0.62f, 0.32f, base.z), 0.32f, 1.16f, 8, Color.parseColor("#1E293B"), lightDir)
        addCylinderPrism(fb, cam, Vec3(base.x + 0.68f, 0.32f, base.z), 0.32f, 0.4f, 8, Color.parseColor("#1E293B"), lightDir)
    }

    private fun buildBuffalo3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val slate = Color.parseColor("#374151")
        addProjectedGroundShadow(fb, cam, base.x - 0.95f, base.z - 0.55f, 1.9f, 1.1f, lightDir, 58)
        addShadedBox(fb, cam, Vec3(base.x, 0.92f, base.z), 1.52f, 0.82f, 0.78f, slate, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.88f, 1.04f, base.z), 0.52f, 0.48f, 0.48f, slate, lightDir)
    }

    private fun buildGoat3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val coat = Color.parseColor("#D6CFC2")
        addProjectedGroundShadow(fb, cam, base.x - 0.5f, base.z - 0.3f, 1.0f, 0.6f, lightDir, 44)
        addShadedBox(fb, cam, Vec3(base.x, 0.54f, base.z), 0.78f, 0.48f, 0.38f, coat, lightDir)
        addShadedBox(fb, cam, Vec3(base.x + 0.44f, 0.78f, base.z), 0.32f, 0.30f, 0.28f, coat, lightDir)
    }

    private fun buildGenerator3D(base: Vec3, timeSec: Float, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        val vib = sin(timeSec * 30f) * 0.02f
        addProjectedGroundShadow(fb, cam, base.x - 0.8f, base.z - 0.5f, 1.6f, 1.0f, lightDir, 54)
        addShadedBox(fb, cam, Vec3(base.x + vib, 0.62f, base.z), 1.38f, 0.98f, 0.84f, Color.parseColor("#B91C1C"), lightDir)
    }

    private fun buildAtmMachine3D(base: Vec3, lightDir: Vec3, cam: Cam3D, fb: FrameBuffer) {
        addProjectedGroundShadow(fb, cam, base.x - 0.6f, base.z - 0.5f, 1.2f, 1.0f, lightDir, 54)
        addShadedBox(fb, cam, Vec3(base.x, 1.15f, base.z), 0.98f, 2.25f, 0.82f, Color.parseColor("#1D4ED8"), lightDir)
        addQuad(
            fb, cam,
            Vec3(base.x - 0.32f, 1.32f, base.z - 0.43f), Vec3(base.x + 0.32f, 1.32f, base.z - 0.43f),
            Vec3(base.x + 0.32f, 1.88f, base.z - 0.43f), Vec3(base.x - 0.32f, 1.88f, base.z - 0.43f),
            Color.parseColor("#7DD3FC"), Color.parseColor("#0F172A"), 1.6f
        )
    }

    private fun buildFlyingDrone3D(timeSec: Float, cam: Cam3D, fb: FrameBuffer) {
        val dx = sin(timeSec * 1.4f) * 3.8f
        val dy = 4.6f + cos(timeSec * 2.8f) * 0.32f
        val dz = 5.4f
        val body = Vec3(dx, dy, dz)
        addShadedBox(fb, cam, body, 0.65f, 0.18f, 0.45f, Color.parseColor("#0EA5E9"), lightDir = Vec3(0f, 1f, 0f))
        addShadedBox(fb, cam, Vec3(dx - 0.55f, dy + 0.14f, dz), 0.45f, 0.05f, 0.45f, Color.parseColor("#E2E8F0"), lightDir = Vec3(0f, 1f, 0f))
        addShadedBox(fb, cam, Vec3(dx + 0.55f, dy + 0.14f, dz), 0.45f, 0.05f, 0.45f, Color.parseColor("#E2E8F0"), lightDir = Vec3(0f, 1f, 0f))
        if (sin(timeSec * 8f) > 0f) {
            addLightHalo(fb, cam, Vec3(dx, dy - 0.12f, dz), 38f, Color.argb(190, 239, 68, 68))
        }
    }

    private fun buildFallingPetals3D(timeSec: Float, cam: Cam3D, fb: FrameBuffer) {
        for (i in 0 until 18) {
            val px = ((i * 1.43f + sin(timeSec * 1.8f + i) * 0.8f) % 10f) - 5f
            val py = 5.4f - ((timeSec * 1.4f + i * 0.7f) % 5.2f)
            val pz = 4.5f + (i % 4) * 1.1f
            val col = if (i % 2 == 0) Color.parseColor("#EC4899") else Color.parseColor("#F59E0B")
            addQuad(
                fb, cam,
                Vec3(px - 0.08f, py, pz), Vec3(px + 0.08f, py + 0.04f, pz),
                Vec3(px + 0.06f, py + 0.14f, pz), Vec3(px - 0.06f, py + 0.10f, pz),
                col, Color.TRANSPARENT, 0f
            )
        }
    }

    // ---------- 3D Geometry Primitives & Projection Helpers ----------

    private fun collectStageObjectTokens(scene: ComedyScene, activeLine: DialogueLine?): List<String> {
        val tokens = linkedSetOf<String>()
        scene.stageObjects.forEach { if (it.isNotBlank()) tokens.add(it) }
        activeLine?.stageObjects?.forEach { if (it.isNotBlank()) tokens.add(it) }
        activeLine?.propId?.takeIf { it.isNotBlank() && !it.equals("none", true) }?.let { tokens.add(it) }
        return tokens.toList()
    }

    private fun addProjectedGroundShadow(
        fb: FrameBuffer,
        cam: Cam3D,
        minX: Float,
        minZ: Float,
        w: Float,
        d: Float,
        lightDir: Vec3,
        alpha: Int
    ) {
        val isEvening = fb.activeLighting == LightingMode.EVENING
        val shadowStretch = if (isEvening) 1.72f else 1.0f
        val sxOff = -lightDir.x * (if (isEvening) 1.25f else 0.52f)
        val szOff = -lightDir.z * (if (isEvening) 0.85f else 0.52f)
        val cx = minX + w * 0.5f + sxOff
        val cz = minZ + d * 0.5f + szOff
        val centerProj = projectPointWithDepth(cam, Vec3(cx, 0.015f, cz)) ?: return
        val edgeXProj = projectPointWithDepth(cam, Vec3(cx + w * 0.56f * shadowStretch, 0.015f, cz))
        val edgeZProj = projectPointWithDepth(cam, Vec3(cx, 0.015f, cz + d * 0.56f))
        val rx = if (edgeXProj != null) abs(edgeXProj.first - centerProj.first) else (w * 0.55f * shadowStretch * cam.focalLenPx / centerProj.third)
        val ry = if (edgeZProj != null) abs(edgeZProj.second - centerProj.second) else (rx * 0.34f)
        val nightDim = if (fb.activeLighting == LightingMode.NIGHT) 0.72f else 1f
        fb.items.add(
            ProjectedSphere(
                avgDepth = centerProj.third + 2.4f,
                cx = centerProj.first,
                cy = centerProj.second,
                rx = rx.coerceIn(10f, 1500f),
                ry = ry.coerceIn(5f, 440f),
                litColor = Color.TRANSPARENT,
                midColor = Color.argb((alpha * nightDim).toInt().coerceIn(22, 114), 16, 10, 6),
                shadeColor = Color.TRANSPARENT,
                outlineColor = Color.TRANSPARENT,
                lightOffX = 0f,
                lightOffY = 0f,
                isSoftShadow = true
            )
        )
    }

    private fun addShadedSphere(
        fb: FrameBuffer,
        cam: Cam3D,
        center: Vec3,
        radiusX: Float,
        radiusY: Float,
        litColor: Int,
        midColor: Int,
        shadeColor: Int,
        lightDir: Vec3,
        outlineColor: Int = Color.TRANSPARENT
    ) {
        val proj = projectPointWithDepth(cam, center) ?: return
        val vz = proj.third
        val pxRx = (radiusX * cam.focalLenPx / vz).coerceAtLeast(2f)
        val pxRy = (radiusY * cam.focalLenPx / vz).coerceAtLeast(2f)
        val foggedLit = applyDistanceFog(litColor, vz, fb)
        val foggedMid = applyDistanceFog(midColor, vz, fb)
        val foggedShade = applyDistanceFog(shadeColor, vz, fb)
        val lightScreenX = dot(lightDir, cam.right).coerceIn(-0.85f, 0.85f)
        val lightScreenY = -dot(lightDir, cam.up).coerceIn(-0.85f, 0.85f)
        fb.items.add(
            ProjectedSphere(
                avgDepth = vz,
                cx = proj.first,
                cy = proj.second,
                rx = pxRx,
                ry = pxRy,
                litColor = foggedLit,
                midColor = foggedMid,
                shadeColor = foggedShade,
                outlineColor = outlineColor,
                lightOffX = lightScreenX,
                lightOffY = lightScreenY,
                isSoftShadow = false
            )
        )
    }

    private fun addShadedBox(
        fb: FrameBuffer,
        cam: Cam3D,
        center: Vec3,
        w: Float,
        h: Float,
        d: Float,
        baseColor: Int,
        lightDir: Vec3,
        material: SurfaceMaterial = SurfaceMaterial.NONE
    ) {
        val hw = w * 0.5f
        val hh = h * 0.5f
        val hd = d * 0.5f

        val p000 = Vec3(center.x - hw, center.y - hh, center.z - hd)
        val p100 = Vec3(center.x + hw, center.y - hh, center.z - hd)
        val p110 = Vec3(center.x + hw, center.y + hh, center.z - hd)
        val p010 = Vec3(center.x - hw, center.y + hh, center.z - hd)
        val p001 = Vec3(center.x - hw, center.y - hh, center.z + hd)
        val p101 = Vec3(center.x + hw, center.y - hh, center.z + hd)
        val p111 = Vec3(center.x + hw, center.y + hh, center.z + hd)
        val p011 = Vec3(center.x - hw, center.y + hh, center.z + hd)

        val outline = Color.argb(105, 22, 16, 26)

        // Front (-Z)
        addLitQuadIfVisible(fb, cam, p000, p100, p110, p010, Vec3(0f, 0f, -1f), baseColor, lightDir, outline, material)
        // Back (+Z) — ensures solid walls when camera orbits/flies behind structures
        addLitQuadIfVisible(fb, cam, p101, p001, p011, p111, Vec3(0f, 0f, 1f), baseColor, lightDir, outline, material)
        // Top (+Y)
        addLitQuadIfVisible(fb, cam, p010, p110, p111, p011, Vec3(0f, 1f, 0f), baseColor, lightDir, outline, material)
        // Left (-X)
        addLitQuadIfVisible(fb, cam, p001, p000, p010, p011, Vec3(-1f, 0f, 0f), baseColor, lightDir, outline, material)
        // Right (+X)
        addLitQuadIfVisible(fb, cam, p100, p101, p111, p110, Vec3(1f, 0f, 0f), baseColor, lightDir, outline, material)
    }

    private fun addShadedPyramid(
        fb: FrameBuffer,
        cam: Cam3D,
        center: Vec3,
        baseW: Float,
        height: Float,
        baseColor: Int,
        lightDir: Vec3,
        material: SurfaceMaterial = SurfaceMaterial.NONE
    ) {
        val hw = baseW * 0.5f
        val hy = height * 0.5f
        val apex = Vec3(center.x, center.y + hy, center.z)
        val fl = Vec3(center.x - hw, center.y - hy, center.z - hw)
        val fr = Vec3(center.x + hw, center.y - hy, center.z - hw)
        val br = Vec3(center.x + hw, center.y - hy, center.z + hw)
        val bl = Vec3(center.x - hw, center.y - hy, center.z + hw)
        val outline = Color.argb(108, 22, 16, 28)

        addLitTriIfVisible(fb, cam, fl, fr, apex, normalize(Vec3(0f, 0.55f, -0.85f)), baseColor, lightDir, outline, material)
        addLitTriIfVisible(fb, cam, bl, fl, apex, normalize(Vec3(-0.85f, 0.55f, 0f)), baseColor, lightDir, outline, material)
        addLitTriIfVisible(fb, cam, fr, br, apex, normalize(Vec3(0.85f, 0.55f, 0f)), baseColor, lightDir, outline, material)
    }

    private fun addCylinderPrism(
        fb: FrameBuffer,
        cam: Cam3D,
        center: Vec3,
        radius: Float,
        height: Float,
        sides: Int,
        baseColor: Int,
        lightDir: Vec3,
        material: SurfaceMaterial = SurfaceMaterial.NONE
    ) {
        val hh = height * 0.5f
        val outline = Color.argb(88, 20, 16, 26)
        val step = (2f * PI.toFloat()) / sides.coerceAtLeast(6)
        for (i in 0 until sides) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val x0 = center.x + cos(a0) * radius
            val z0 = center.z + sin(a0) * radius
            val x1 = center.x + cos(a1) * radius
            val z1 = center.z + sin(a1) * radius
            val nx = cos((a0 + a1) * 0.5f)
            val nz = sin((a0 + a1) * 0.5f)
            addLitQuadIfVisible(
                fb, cam,
                Vec3(x0, center.y - hh, z0),
                Vec3(x1, center.y - hh, z1),
                Vec3(x1, center.y + hh, z1),
                Vec3(x0, center.y + hh, z0),
                Vec3(nx, 0f, nz),
                baseColor, lightDir, outline, material
            )
            addLitTriIfVisible(
                fb, cam,
                Vec3(center.x, center.y + hh, center.z),
                Vec3(x0, center.y + hh, z0),
                Vec3(x1, center.y + hh, z1),
                Vec3(0f, 1f, 0f),
                baseColor, lightDir, Color.TRANSPARENT, material
            )
        }
    }

    private fun addTextSignboard3D(
        fb: FrameBuffer,
        cam: Cam3D,
        cx: Float,
        cy: Float,
        cz: Float,
        w: Float,
        h: Float,
        bgColor: Int,
        borderColor: Int,
        text: String,
        textColor: Int,
        maxFontPx: Float
    ) {
        val hw = w * 0.5f
        val hh = h * 0.5f
        val bl = Vec3(cx - hw, cy - hh, cz)
        val br = Vec3(cx + hw, cy - hh, cz)
        val tr = Vec3(cx + hw, cy + hh, cz)
        val tl = Vec3(cx - hw, cy + hh, cz)
        addQuad(fb, cam, bl, br, tr, tl, bgColor, borderColor, 2.2f)

        val pL = projectPoint(cam, Vec3(cx - hw, cy, cz)) ?: return
        val pR = projectPoint(cam, Vec3(cx + hw, cy, cz)) ?: return
        val pT = projectPoint(cam, Vec3(cx, cy + hh, cz)) ?: return
        val pB = projectPoint(cam, Vec3(cx, cy - hh, cz)) ?: return
        val depth = (Vec3(cx, cy, cz) - cam.pos).let { dot(it, cam.forward) } - 0.02f
        if (depth <= 0.2f) return
        val tiltRad = atan2(pR.second - pL.second, (pR.first - pL.first).let { if (abs(it) < 1f) 1f else it })
        fb.boards.add(
            ProjectedTextBoard(
                depth = depth,
                leftX = pL.first,
                rightX = pR.first,
                leftY = pL.second,
                rightY = pR.second,
                topY = pT.second,
                bottomY = pB.second,
                text = text,
                textColor = textColor,
                maxFontPx = maxFontPx,
                tiltDeg = Math.toDegrees(tiltRad.toDouble()).toFloat()
            )
        )
    }

    /**
     * Paints a perspective-projected Hindi Wall-Art Slogan Badge onto the left (`normalX = -1f`)
     * or right (`normalX = +1f`) side wall of Panchayat Bhawan, visible naturally on Drone & Orbit sweeps.
     */
    private fun addSideWallArtBadge3D(
        fb: FrameBuffer,
        cam: Cam3D,
        wallX: Float,
        normalX: Float,
        centerY: Float,
        centerZ: Float,
        spanZ: Float,
        height: Float,
        bgColor: Int,
        borderColor: Int,
        text: String,
        textColor: Int,
        maxFontPx: Float
    ) {
        val center = Vec3(wallX, centerY, centerZ)
        val toCam = cam.pos - center
        if (dot(Vec3(normalX, 0f, 0f), toCam) <= 0.25f) return

        val hz = spanZ * 0.5f
        val hh = height * 0.5f
        // Orient text left-to-right when viewed from the camera side
        val pLeftWorld: Vec3
        val pRightWorld: Vec3
        val bl: Vec3
        val br: Vec3
        val tr: Vec3
        val tl: Vec3
        if (normalX < 0f) {
            bl = Vec3(wallX, centerY - hh, centerZ + hz)
            br = Vec3(wallX, centerY - hh, centerZ - hz)
            tr = Vec3(wallX, centerY + hh, centerZ - hz)
            tl = Vec3(wallX, centerY + hh, centerZ + hz)
            pLeftWorld = Vec3(wallX, centerY, centerZ + hz)
            pRightWorld = Vec3(wallX, centerY, centerZ - hz)
        } else {
            bl = Vec3(wallX, centerY - hh, centerZ - hz)
            br = Vec3(wallX, centerY - hh, centerZ + hz)
            tr = Vec3(wallX, centerY + hh, centerZ + hz)
            tl = Vec3(wallX, centerY + hh, centerZ - hz)
            pLeftWorld = Vec3(wallX, centerY, centerZ - hz)
            pRightWorld = Vec3(wallX, centerY, centerZ + hz)
        }
        addQuad(fb, cam, bl, br, tr, tl, bgColor, borderColor, 2.2f)

        val pL = projectPoint(cam, pLeftWorld) ?: return
        val pR = projectPoint(cam, pRightWorld) ?: return
        val pT = projectPoint(cam, Vec3(wallX, centerY + hh, centerZ)) ?: return
        val pB = projectPoint(cam, Vec3(wallX, centerY - hh, centerZ)) ?: return
        val depth = dot(toCam * -1f, cam.forward) - 0.02f
        if (depth <= 0.2f || pR.first <= pL.first + 8f) return
        val dx = pR.first - pL.first
        val dy = pR.second - pL.second
        val screenW = sqrt(dx * dx + dy * dy)
        val screenH = abs(pB.second - pT.second).coerceAtLeast(10f)
        val foreshorten = (screenW / (screenH * (spanZ / height))).coerceIn(0.32f, 1f)
        val tiltDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        fb.boards.add(
            ProjectedTextBoard(
                depth = depth,
                leftX = pL.first,
                rightX = pR.first,
                leftY = pL.second,
                rightY = pR.second,
                topY = pT.second,
                bottomY = pB.second,
                text = text,
                textColor = textColor,
                maxFontPx = maxFontPx,
                tiltDeg = tiltDeg,
                foreshortenX = foreshorten
            )
        )
    }

    private fun addLightHalo(fb: FrameBuffer, cam: Cam3D, pos: Vec3, radiusAt10: Float, color: Int) {
        val rel = pos - cam.pos
        val vz = dot(rel, cam.forward)
        if (vz <= 0.3f) return
        val proj = projectPoint(cam, pos) ?: return
        val scaledR = (radiusAt10 * (10f / vz)).coerceIn(12f, 260f)
        fb.halos.add(ProjectedLightHalo(vz - 0.05f, proj.first, proj.second, scaledR, color))
    }

    private fun addLitQuadIfVisible(
        fb: FrameBuffer,
        cam: Cam3D,
        a: Vec3,
        b: Vec3,
        c: Vec3,
        d: Vec3,
        normal: Vec3,
        baseColor: Int,
        lightDir: Vec3,
        strokeColor: Int,
        material: SurfaceMaterial = SurfaceMaterial.NONE
    ) {
        val center = (a + b + c + d) * 0.25f
        val toCam = cam.pos - center
        if (dot(normal, toCam) <= -0.05f) return
        val shaded = shadeFace(baseColor, normal, lightDir, fb.activeLighting)
        addQuad(fb, cam, a, b, c, d, shaded, strokeColor, 1.0f, isShadow = false, material = material)
    }

    private fun addLitTriIfVisible(
        fb: FrameBuffer,
        cam: Cam3D,
        a: Vec3,
        b: Vec3,
        c: Vec3,
        normal: Vec3,
        baseColor: Int,
        lightDir: Vec3,
        strokeColor: Int,
        material: SurfaceMaterial = SurfaceMaterial.NONE
    ) {
        val center = (a + b + c) * (1f / 3f)
        val toCam = cam.pos - center
        if (dot(normal, toCam) <= -0.05f) return
        val shaded = shadeFace(baseColor, normal, lightDir, fb.activeLighting)
        val pa = projectPointWithDepth(cam, a) ?: return
        val pb = projectPointWithDepth(cam, b) ?: return
        val pc = projectPointWithDepth(cam, c) ?: return
        val avgZ = (pa.third + pb.third + pc.third) / 3f
        val fogged = applyDistanceFog(shaded, avgZ, fb)
        fb.items.add(
            ProjectedTriOrQuad(
                avgDepth = avgZ,
                sx = floatArrayOf(pa.first, pb.first, pc.first),
                sy = floatArrayOf(pa.second, pb.second, pc.second),
                count = 3,
                fillColor = fogged,
                strokeColor = strokeColor,
                strokeWidth = 0.9f,
                material = material
            )
        )
    }

    private fun addQuad(
        fb: FrameBuffer,
        cam: Cam3D,
        a: Vec3,
        b: Vec3,
        c: Vec3,
        d: Vec3,
        fillColor: Int,
        strokeColor: Int,
        strokeWidth: Float,
        isShadow: Boolean = false,
        material: SurfaceMaterial = SurfaceMaterial.NONE
    ) {
        val pa = projectPointWithDepth(cam, a) ?: return
        val pb = projectPointWithDepth(cam, b) ?: return
        val pc = projectPointWithDepth(cam, c) ?: return
        val pd = projectPointWithDepth(cam, d) ?: return
        val rawAvgZ = (pa.third + pb.third + pc.third + pd.third) * 0.25f
        val avgZ = rawAvgZ + if (isShadow) 1.6f else 0f
        val finalColor = if (isShadow) fillColor else applyDistanceFog(fillColor, rawAvgZ, fb)
        fb.items.add(
            ProjectedTriOrQuad(
                avgDepth = avgZ,
                sx = floatArrayOf(pa.first, pb.first, pc.first, pd.first),
                sy = floatArrayOf(pa.second, pb.second, pc.second, pd.second),
                count = 4,
                fillColor = finalColor,
                strokeColor = strokeColor,
                strokeWidth = strokeWidth,
                isShadow = isShadow,
                material = material
            )
        )
    }

    private fun drawScreenPolyFromWorld(
        canvas: Canvas,
        cam: Cam3D,
        pts: List<Vec3>,
        color: Int,
        material: SurfaceMaterial = SurfaceMaterial.NONE,
        fb: FrameBuffer? = null,
        texAlpha: Int = 76
    ) {
        if (pts.size < 3) return
        sharedPath.reset()
        var started = false
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        for (p in pts) {
            val sp = projectPoint(cam, p) ?: continue
            if (!started) {
                sharedPath.moveTo(sp.first, sp.second)
                started = true
            } else {
                sharedPath.lineTo(sp.first, sp.second)
            }
            if (sp.first < minX) minX = sp.first
            if (sp.second < minY) minY = sp.second
        }
        if (!started) return
        sharedPath.close()
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawPath(sharedPath, fillPaint)

        if (material != SurfaceMaterial.NONE && fb != null) {
            val shader = VillageProceduralTextureCache.getShader(material)
            if (shader != null) {
                fb.shaderMatrix.reset()
                fb.shaderMatrix.setScale(0.95f, 0.45f)
                fb.shaderMatrix.postTranslate(minX, minY)
                shader.setLocalMatrix(fb.shaderMatrix)
                fb.texPaint.shader = shader
                fb.texPaint.alpha = texAlpha.coerceIn(16, 130)
                canvas.drawPath(sharedPath, fb.texPaint)
                fb.texPaint.shader = null
            }
        }
    }

    private fun projectPoint(cam: Cam3D, p: Vec3): Pair<Float, Float>? {
        val rel = p - cam.pos
        val vz = dot(rel, cam.forward)
        if (vz <= 0.25f) return null
        val vx = dot(rel, cam.right)
        val vy = dot(rel, cam.up)
        val s = cam.focalLenPx / vz
        return (cam.centerX + vx * s) to (cam.centerY - vy * s)
    }

    private fun projectPointWithDepth(cam: Cam3D, p: Vec3): Triple<Float, Float, Float>? {
        val rel = p - cam.pos
        val vz = dot(rel, cam.forward)
        if (vz <= 0.25f) return null
        val vx = dot(rel, cam.right)
        val vy = dot(rel, cam.up)
        val s = cam.focalLenPx / vz
        return Triple(cam.centerX + vx * s, cam.centerY - vy * s, vz)
    }

    /**
     * Cinema Lighting + ACES Filmic Tone Mapping (`toneMappingExposure = 1.08f`):
     * Combines a true HemisphereLight (sky-blue zenith + warm earth ground bounce) with a warm
     * DirectionalLight sun/moon key, then maps linear radiance through Narkowicz ACES Filmic curve.
     */
    private fun shadeFace(
        baseColor: Int,
        normal: Vec3,
        lightDir: Vec3,
        lighting: LightingMode = LightingMode.DAY
    ): Int {
        val ndl = max(0f, dot(normal, lightDir))
        val hemiUp = (normal.y * 0.5f + 0.5f).coerceIn(0f, 1f)
        val hemiDown = 1f - hemiUp

        // HemisphereLight: soft sky top + warm village earth bounce bottom
        val (skyR, skyG, skyB) = when (lighting) {
            LightingMode.DAY -> Triple(0.54f, 0.72f, 0.94f)
            LightingMode.EVENING -> Triple(0.76f, 0.52f, 0.58f)
            LightingMode.NIGHT -> Triple(0.24f, 0.34f, 0.62f)
            LightingMode.RAIN -> Triple(0.46f, 0.54f, 0.62f)
        }
        val (groundR, groundG, groundB) = when (lighting) {
            LightingMode.DAY -> Triple(0.58f, 0.44f, 0.29f)
            LightingMode.EVENING -> Triple(0.52f, 0.32f, 0.18f)
            LightingMode.NIGHT -> Triple(0.16f, 0.15f, 0.18f)
            LightingMode.RAIN -> Triple(0.32f, 0.30f, 0.28f)
        }
        val (dirR, dirG, dirB) = when (lighting) {
            LightingMode.DAY -> Triple(1.18f, 1.12f, 0.98f)
            LightingMode.EVENING -> Triple(1.32f, 0.84f, 0.48f)
            LightingMode.NIGHT -> Triple(0.42f, 0.52f, 0.78f)
            LightingMode.RAIN -> Triple(0.68f, 0.74f, 0.80f)
        }

        val hemiWeight = 0.54f
        val dirWeight = 0.78f
        val lightR = (skyR * hemiUp + groundR * hemiDown) * hemiWeight + dirR * ndl * dirWeight
        val lightG = (skyG * hemiUp + groundG * hemiDown) * hemiWeight + dirG * ndl * dirWeight
        val lightB = (skyB * hemiUp + groundB * hemiDown) * hemiWeight + dirB * ndl * dirWeight

        val albedoR = VillageProceduralTextureCache.srgbByteToLinear(Color.red(baseColor))
        val albedoG = VillageProceduralTextureCache.srgbByteToLinear(Color.green(baseColor))
        val albedoB = VillageProceduralTextureCache.srgbByteToLinear(Color.blue(baseColor))

        val (r, g, b) = VillageProceduralTextureCache.applyAcesFilmicToneMapping(
            linearR = albedoR * lightR,
            linearG = albedoG * lightG,
            linearB = albedoB * lightB,
            exposure = 1.08f
        )
        return Color.argb(Color.alpha(baseColor), r, g, b)
    }

    private fun applyDistanceFog(color: Int, depth: Float, fb: FrameBuffer): Int {
        val alpha = Color.alpha(color)
        if (alpha == 0) return color
        val excess = (depth - 14.5f).coerceAtLeast(0f)
        if (excess <= 0f) return color
        val d = excess * fb.fogDensity
        val fogMix = (1f - exp(-(d * d))).coerceIn(0f, 0.52f)
        return blendColors(color, fb.fogColor, fogMix)
    }

    private fun blendColors(from: Int, to: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val r = (Color.red(from) * inv + Color.red(to) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(from) * inv + Color.green(to) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(from) * inv + Color.blue(to) * t).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(from), r, g, b)
    }

    private fun dot(a: Vec3, b: Vec3): Float = a.x * b.x + a.y * b.y + a.z * b.z

    private fun cross(a: Vec3, b: Vec3): Vec3 = Vec3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun normalize(v: Vec3): Vec3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-5f)
        return Vec3(v.x / len, v.y / len, v.z / len)
    }
}
