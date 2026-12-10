package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.data.CustomAssetRepository
import com.example.model.ComedyScene
import com.example.model.CustomAssetMotionPreset
import com.example.model.CustomStageAsset
import com.example.model.CutawayBubble
import com.example.model.DialogueLine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 10,000+ Modular Village Asset Engine (`StoryPropEngine`).
 *
 * STRICT RESTRAINT RULE:
 *  - ZERO keyword scanning of casual dialogue sentences! Never spawns random vehicles,
 *    animals, trees, or hand props just because a word appears in passing.
 *  - Modular stage objects (built-in viral comedy vectors + custom uploaded PNG/SVG assets)
 *    ONLY render when explicitly listed in `stage_objects` or `prop` for that scene/line!
 *  - Cutaway comic thought-bubbles (`cutaway_bubble`) pop up cleanly near the active speaker
 *    for up to 3.0 seconds and fade out smoothly.
 */
object StoryPropEngine {

    enum class StageStoryElement(val explicitId: String, val aliases: Set<String> = emptySet()) {
        // Viral Village Comedy Procedural Vector Pack
        FLYING_DRONE("flying_drone", setOf("drone")),
        FALLING_PETALS("falling_petals", setOf("petals", "rose_petals", "flower_petals")),
        DJ_LOUDSPEAKER("dj_loudspeaker", setOf("dj", "loudspeaker_tower", "dj_tower")),
        WEDDING_LIGHTS("wedding_lights", setOf("wedding_light", "fairy_lights", "jhalar")),
        ATM_MACHINE("atm_machine", setOf("atm_kiosk", "atm_unit")),
        JALEBI_STALL("jalebi_stall", setOf("jalebi", "halwai_stall")),

        // Village Animals, Nature & Structures
        COW("cow", setOf("gaay", "gai", "atm_cow", "cow_in_cabin")),
        ROOF_MONKEY("monkey", setOf("roof_monkey", "monkey_on_tree", "bandar")),
        VILLAGE_DOG("village_dog", setOf("dog", "kutta")),
        VILLAGE_BUFFALO("buffalo", setOf("village_buffalo", "bhains")),
        VILLAGE_GOAT("goat", setOf("bakri", "village_goat")),
        CROW_FLOCK("crow_flock", setOf("crow", "crows", "kauwa")),
        TRACTOR("tractor", setOf("village_tractor")),
        BOLERO_JEEP("bolero_jeep", setOf("bolero", "jeep", "suv")),
        AUTO_RICKSHAW("auto_rickshaw", setOf("auto", "rickshaw", "tempu")),
        BICYCLE("bicycle", setOf("cycle", "desi_cycle")),
        HANDPUMP("handpump", setOf("pump", "chapakal")),
        WATER_TANK("water_tank", setOf("paani_tanki", "water_tower")),
        TRANSFORMER_SPARKS("transformer_sparks", setOf("transformer", "sparks")),
        CHARPAI("charpai", setOf("cot", "khatiya")),
        ELECTION_BANNER("election_banner", setOf("banner", "chunav_banner")),
        LOUDSPEAKER_POLE("loudspeaker_pole", setOf("speaker_pole", "horn_pole")),
        FLYING_BIRDS("flying_birds", setOf("birds")),
        PEEPAL_TREE("peepal_tree", setOf("peepal")),
        NEEM_TREE("neem_tree", setOf("neem")),
        BANANA_PLANT("banana_plant", setOf("banana")),
        MUSTARD_FIELD("mustard_field", setOf("sarson")),
        GENERATOR("generator", setOf("genset")),
        SOLAR_PANEL("solar_panel", setOf("solar")),
        WIFI_ROUTER("wifi_router", setOf("router", "wifi")),
        CCTV_CAMERA("cctv_camera", setOf("cctv", "security_camera")),
        WATER_BUCKET("water_bucket", setOf("balti", "metal_bucket", "water_balti", "bucket")),
        OVERHEAD_WIRES("overhead_wires", setOf("wires")),
        TOUCHSCREEN_KIOSK("touchscreen_kiosk", setOf("kiosk")),
        VIP_CHAIR("vip_chair", setOf("chair", "pradhan_chair", "throne_chair", "revolving_chair")),
        BROKEN_CHAIR("broken_chair", setOf("tuti_kursi", "snapped_chair", "damaged_chair")),
        OFFICE_DESK("office_desk", setOf("panchayat_desk", "office_table", "desk", "table")),
        BIOMETRIC_MACHINE("biometric_machine", setOf("thumb_scanner", "biometric_scanner", "biometric", "biometric_stand", "attendance_machine")),
        TEA_KETTLE("tea_kettle", setOf("chai_kettle", "kettle", "kettle_tray")),
        SAMOSA_PLATE("samosa_plate", setOf("samosa", "samosas", "snack_plate"));

        fun matches(rawId: String): Boolean {
            val clean = rawId.trim().lowercase().replace('-', '_').replace(' ', '_')
            return clean == explicitId || clean in aliases
        }
    }

    data class ResolvedBlueprintStageElement(
        val id: String,
        val displayLabel: String,
        val slot: String,
        val scale: Float,
        val blueprint: VectorBlueprintEngine.VectorBlueprint,
        val alpha: Float
    )

    data class UnmatchedStageToken(
        val id: String,
        val label: String,
        val alpha: Float
    )

    private class PropRenderScratch {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }

    private val threadScratch = object : ThreadLocal<PropRenderScratch>() {
        override fun initialValue(): PropRenderScratch = PropRenderScratch()
    }

    private val fillPaint: Paint get() = threadScratch.get()!!.fillPaint
    private val strokePaint: Paint get() = threadScratch.get()!!.strokePaint
    private val labelPaint: Paint get() = threadScratch.get()!!.labelPaint
    private val bitmapPaint: Paint get() = threadScratch.get()!!.bitmapPaint

    /**
     * Keyword-based hand prop guessing is permanently disabled for broadcast discipline.
     * Hands stay empty by default unless explicitly requested via `[prop: ...]`.
     */
    fun inferStoryHandProp(text: String): String? = null

    /**
     * Collects all explicit stage object IDs requested on the active cue (`stage_objects` + `prop`)
     * or scene-level `stageObjects`.
     */
    private fun collectExplicitStageTokens(scene: ComedyScene, activeLine: DialogueLine?): List<String> {
        val ordered = linkedSetOf<String>()
        scene.stageObjects.forEach { raw ->
            val clean = raw.trim()
            if (clean.isNotEmpty() && !clean.equals("none", ignoreCase = true)) {
                ordered.add(clean)
            }
        }
        activeLine?.stageObjects?.forEach { raw ->
            val clean = raw.trim()
            if (clean.isNotEmpty() && !clean.equals("none", ignoreCase = true)) {
                ordered.add(clean)
            }
        }
        activeLine?.propId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }?.let { propToken ->
            val packAsset = com.example.data.VillagePackRepository.getAsset(propToken)
            val reg = CustomAssetRepository.getRegisteredAsset(propToken)
            val isDedicatedHandProp = packAsset?.slot?.equals("hand", ignoreCase = true) == true ||
                reg?.assetCategoryTag == "prop" ||
                (AutoAssetDesigner.isBuiltInKnownAsset(propToken, "prop") && !ScriptEntityDetector.isStageAssetId(propToken))
            if (!isDedicatedHandProp) {
                ordered.add(propToken)
            }
        }
        return ordered.toList()
    }

    /**
     * Resolves all explicit built-in modular stage objects requested via `stage_objects` or `[prop: ...]`.
     * Never scans dialogue text casually!
     */
    fun resolveActiveStageElements(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        skipHandledBy3DEngine: Boolean = false
    ): List<Pair<StageStoryElement, Float>> {
        val tokens = collectExplicitStageTokens(scene, activeLine)
        if (tokens.isEmpty()) return emptyList()

        val alpha = computeElementEnvelopeAlpha(scene, activeLine, timeSec)
        if (alpha <= 0.02f) return emptyList()

        val seen = linkedSetOf<StageStoryElement>()
        tokens.forEach { token ->
            val norm = CustomAssetRepository.normalizeAssetId(token)
            val reg = CustomAssetRepository.getRegisteredAsset(norm)
            val hasUserPngOverride = reg != null && !reg.isLearnedAsset
            val packOverride = com.example.data.VillagePackRepository.getAsset(norm)
            if (hasUserPngOverride || packOverride != null) return@forEach
            val matched = StageStoryElement.entries.firstOrNull { it.matches(token) }
            if (matched != null) {
                if (skipHandledBy3DEngine && Village3DEngine.handlesStageObjectId(matched.explicitId)) {
                    return@forEach
                }
                seen.add(matched)
            }
        }
        return seen.map { it to alpha }
    }

    /**
     * Resolves Village Pack 3D blueprints + AI-generated declarative `VectorBlueprint`s
     * for explicit `stage_objects` / `prop` tokens.
     */
    fun resolveBlueprintStageElements(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float,
        skipHandledBy3DEngine: Boolean = false
    ): List<ResolvedBlueprintStageElement> {
        val tokens = collectExplicitStageTokens(scene, activeLine)
        if (tokens.isEmpty()) return emptyList()

        val alpha = computeElementEnvelopeAlpha(scene, activeLine, timeSec)
        if (alpha <= 0.02f) return emptyList()

        val resolved = mutableListOf<ResolvedBlueprintStageElement>()
        val seenIds = hashSetOf<String>()

        tokens.forEach { raw ->
            val norm = CustomAssetRepository.normalizeAssetId(raw)
            if (norm.isBlank() || !seenIds.add(norm)) return@forEach

            // Priority 1: Explicit user custom PNG/SVG override takes top precedence
            val reg = CustomAssetRepository.getRegisteredAsset(norm)
            if (reg != null && !reg.isLearnedAsset) return@forEach

            if (skipHandledBy3DEngine && Village3DEngine.handlesStageObjectId(norm)) return@forEach

            // Priority 2: Imported 3D Village Pack asset
            val packAsset = com.example.data.VillagePackRepository.getAsset(norm)
            if (packAsset != null && !packAsset.slot.equals("hand", ignoreCase = true)) {
                resolved.add(
                    ResolvedBlueprintStageElement(
                        id = norm,
                        displayLabel = packAsset.name,
                        slot = packAsset.slot.ifBlank { inferSmartSlotForId(norm) },
                        scale = packAsset.scale.coerceIn(0.45f, 2.2f),
                        blueprint = packAsset.blueprint,
                        alpha = alpha
                    )
                )
                return@forEach
            }

            // Priority 3: Built-in procedural drawer exists — skip AI blueprint unless none exists
            val isBuiltInStage = StageStoryElement.entries.any { it.matches(norm) }
            if (isBuiltInStage) return@forEach

            // Priority 4: AI-built declarative VectorBlueprint cached in CustomAssetRepository
            val aiBp = CustomAssetRepository.getCachedBlueprint(norm)
            if (aiBp != null) {
                resolved.add(
                    ResolvedBlueprintStageElement(
                        id = norm,
                        displayLabel = reg?.displayName ?: norm.replace('_', ' '),
                        slot = inferSmartSlotForId(norm),
                        scale = 1.0f,
                        blueprint = aiBp,
                        alpha = alpha
                    )
                )
            }
        }
        return resolved
    }

    /**
     * Resolves user-uploaded PNG/SVG custom assets (or Director SVG bitmaps without a VectorBlueprint)
     * referenced in `stage_objects` or `prop`.
     */
    fun resolveCustomStageElements(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        customAssets: List<CustomStageAsset>,
        timeSec: Float
    ): List<Triple<CustomStageAsset, Bitmap, Float>> {
        val tokens = collectExplicitStageTokens(scene, activeLine)
        if (tokens.isEmpty()) return emptyList()

        val alpha = computeElementEnvelopeAlpha(scene, activeLine, timeSec)
        if (alpha <= 0.02f) return emptyList()

        val byId = customAssets.associateBy { CustomAssetRepository.normalizeAssetId(it.assetId) }
        val resolved = mutableListOf<Triple<CustomStageAsset, Bitmap, Float>>()
        val seenIds = hashSetOf<String>()

        tokens.forEach { raw ->
            val norm = CustomAssetRepository.normalizeAssetId(raw)
            if (norm.isBlank() || !seenIds.add(norm)) return@forEach

            val asset = byId[norm] ?: CustomAssetRepository.getRegisteredAsset(norm)
            val isUserUpload = asset != null && !asset.isLearnedAsset
            val packAsset = com.example.data.VillagePackRepository.getAsset(norm)
            val isBuiltInStage = StageStoryElement.entries.any { it.matches(norm) }
            val hasAiBlueprint = CustomAssetRepository.getCachedBlueprint(norm) != null

            // User-uploaded custom PNGs override built-in/pack assets; otherwise yield to Village Pack / AI Blueprint / built-in drawers
            if (!isUserUpload && (packAsset != null || isBuiltInStage || hasAiBlueprint)) return@forEach

            val bmp = asset?.let { CustomAssetRepository.getCachedBitmap(it.assetId) }
                ?: UltraSmartDirector.resolveLearnedAssetBitmap(norm)
            if (bmp != null && !bmp.isRecycled) {
                val effectiveAsset = asset ?: CustomStageAsset(
                    assetId = norm,
                    displayName = norm.replace('_', ' '),
                    fileName = "$norm.svg",
                    localFilePath = "",
                    isSvg = true,
                    motionPreset = AutoAssetDesigner.inferMotionPreset(
                        AutoAssetDesigner.MissingAssetSpec(norm, norm.replace('_', ' '), "stage_object")
                    ),
                    widthPx = bmp.width,
                    heightPx = bmp.height,
                    isLearnedAsset = true,
                    assetCategoryTag = "stage_object",
                    sourceLabel = "Director SVG"
                )
                resolved.add(Triple(effectiveAsset, bmp, alpha))
            }
        }
        return resolved
    }

    /**
     * Collects any explicit `stage_objects` token that still wasn't covered by 3D/2.5D built-ins,
     * Village Pack, AI Blueprints, or Custom PNG/SVG bitmaps so NO requested story prop is ever skipped.
     */
    fun resolveUnmatchedStageTokens(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        customAssets: List<CustomStageAsset>,
        timeSec: Float
    ): List<UnmatchedStageToken> {
        val tokens = collectExplicitStageTokens(scene, activeLine)
        if (tokens.isEmpty()) return emptyList()
        val alpha = computeElementEnvelopeAlpha(scene, activeLine, timeSec)
        if (alpha <= 0.02f) return emptyList()

        val byId = customAssets.associateBy { CustomAssetRepository.normalizeAssetId(it.assetId) }
        val unmatched = mutableListOf<UnmatchedStageToken>()
        val seen = hashSetOf<String>()

        tokens.forEach { raw ->
            val norm = CustomAssetRepository.normalizeAssetId(raw)
            if (norm.isBlank() || !seen.add(norm)) return@forEach
            val isBuiltIn = StageStoryElement.entries.any { it.matches(norm) }
            val inPack = com.example.data.VillagePackRepository.getAsset(norm) != null
            val hasBp = CustomAssetRepository.getCachedBlueprint(norm) != null
            val asset = byId[norm] ?: CustomAssetRepository.getRegisteredAsset(norm)
            val hasBmp = (asset?.let { CustomAssetRepository.getCachedBitmap(it.assetId) }
                ?: UltraSmartDirector.resolveLearnedAssetBitmap(norm))?.let { !it.isRecycled } == true
            if (!isBuiltIn && !inPack && !hasBp && !hasBmp) {
                val label = norm.replace('_', ' ').replaceFirstChar { it.uppercase() }
                unmatched.add(UnmatchedStageToken(id = norm, label = label, alpha = alpha))
            }
        }
        return unmatched
    }

    private fun inferSmartSlotForId(id: String): String = when {
        id.contains("banner") || id.contains("poster") || id.contains("board") -> "roof_banner"
        id.contains("drone") || id.contains("bird") || id.contains("crow") || id.contains("petal") || id.contains("light") -> "sky_fx"
        id.contains("chair") || id.contains("kursi") || id.contains("stool") -> "speaker_chair"
        id.contains("desk") || id.contains("table") || id.contains("kiosk") || id.contains("biometric") -> "mid_desk"
        id.contains("cow") || id.contains("dog") || id.contains("monkey") || id.contains("handpump") -> "far_left_ground"
        else -> "far_right_ground"
    }

    private fun computeElementEnvelopeAlpha(
        scene: ComedyScene,
        activeLine: DialogueLine?,
        timeSec: Float
    ): Float {
        if (activeLine == null) return 1f
        val lineStart = activeLine.startSec
        val sceneEnd = scene.dialogueLines.lastOrNull()?.endSec ?: scene.endSec
        val fadeIn = ((timeSec - lineStart) / 0.28f).coerceIn(0f, 1f)
        val fadeOut = if (sceneEnd > lineStart + 0.6f) {
            ((sceneEnd - timeSec) / 0.28f).coerceIn(0f, 1f)
        } else 1f
        return minOf(fadeIn, fadeOut).coerceIn(0f, 1f)
    }

    /**
     * Draws explicitly requested modular background elements (animals, trees, generator, ATM, DJ, Jalebi stall)
     * positioned cleanly off-center so characters and center sightlines stay crisp and unobstructed.
     */
    fun drawBackgroundStoryProps(
        canvas: Canvas,
        elements: List<Pair<StageStoryElement, Float>>,
        timeSec: Float,
        speakerXNorm: Float = 0.27f,
        hasBiometricError: Boolean = false
    ) {
        elements.forEach { (element, alpha) ->
            when (element) {
                StageStoryElement.COW -> drawDesiCow(canvas, alpha, timeSec)
                StageStoryElement.VILLAGE_DOG -> drawVillageDog(canvas, alpha, timeSec)
                StageStoryElement.VILLAGE_BUFFALO -> drawVillageBuffalo(canvas, alpha, timeSec)
                StageStoryElement.VILLAGE_GOAT -> drawVillageGoat(canvas, alpha, timeSec)
                StageStoryElement.TRACTOR -> drawVillageTractor(canvas, alpha, timeSec)
                StageStoryElement.BOLERO_JEEP -> drawBoleroJeep(canvas, alpha, timeSec)
                StageStoryElement.AUTO_RICKSHAW -> drawAutoRickshaw(canvas, alpha, timeSec)
                StageStoryElement.BICYCLE -> drawDesiBicycle(canvas, alpha, timeSec)
                StageStoryElement.HANDPUMP -> drawVillageHandpump(canvas, alpha, timeSec)
                StageStoryElement.WATER_TANK -> drawOverheadWaterTank(canvas, alpha, timeSec)
                StageStoryElement.TRANSFORMER_SPARKS -> drawTransformerSparks(canvas, alpha, timeSec)
                StageStoryElement.CHARPAI -> drawWovenCharpai(canvas, alpha, timeSec)
                StageStoryElement.ELECTION_BANNER -> drawElectionBanner(canvas, alpha, timeSec)
                StageStoryElement.LOUDSPEAKER_POLE -> drawLoudspeakerPole(canvas, alpha, timeSec)
                StageStoryElement.PEEPAL_TREE -> drawPeepalTree(canvas, alpha, timeSec)
                StageStoryElement.NEEM_TREE -> drawModularNeemTree(canvas, alpha, timeSec)
                StageStoryElement.BANANA_PLANT -> drawBananaPlant(canvas, alpha, timeSec)
                StageStoryElement.MUSTARD_FIELD -> drawMustardForeground(canvas, alpha, timeSec)
                StageStoryElement.GENERATOR -> drawDieselGenerator(canvas, alpha, timeSec)
                StageStoryElement.SOLAR_PANEL -> drawSolarPanelUnit(canvas, alpha, timeSec)
                StageStoryElement.TOUCHSCREEN_KIOSK -> drawTouchscreenFeedbackKiosk(canvas, alpha, timeSec)
                StageStoryElement.OVERHEAD_WIRES -> drawOverheadElectricWires(canvas, alpha, timeSec)
                StageStoryElement.ATM_MACHINE -> drawAtmMachineUnit(canvas, alpha, timeSec)
                StageStoryElement.DJ_LOUDSPEAKER -> drawDjLoudspeakerTower(canvas, alpha, timeSec)
                StageStoryElement.JALEBI_STALL -> drawJalebiHalwaiStall(canvas, alpha, timeSec)
                StageStoryElement.VIP_CHAIR -> drawVipChair(canvas, alpha, speakerXNorm)
                StageStoryElement.BROKEN_CHAIR -> drawBrokenChair(canvas, alpha, timeSec, speakerXNorm)
                StageStoryElement.OFFICE_DESK -> drawOfficeDesk(canvas, alpha)
                StageStoryElement.BIOMETRIC_MACHINE -> drawBiometricMachine(canvas, alpha, timeSec, hasBiometricError)
                StageStoryElement.TEA_KETTLE -> drawTeaKettle(canvas, alpha, timeSec)
                StageStoryElement.SAMOSA_PLATE -> drawSamosaPlate(canvas, alpha)
                else -> Unit
            }
        }
    }

    /**
     * Renders Village Pack 3D assets and AI-generated declarative `VectorBlueprint`s
     * into zero-overlap smart stage slots with ground contact shadows.
     */
    fun drawBlueprintStageElements(
        canvas: Canvas,
        elements: List<ResolvedBlueprintStageElement>,
        timeSec: Float,
        speakerXNorm: Float = 0.27f
    ) {
        if (elements.isEmpty()) return
        val slotCounters = HashMap<String, Int>()
        elements.forEach { el ->
            val slotIndex = slotCounters.getOrDefault(el.slot, 0)
            slotCounters[el.slot] = slotIndex + 1

            val baseSize = 240f * el.scale
            val speakerOnLeft = speakerXNorm < 0.5f
            val (cx, cy, isGround) = when (el.slot.lowercase()) {
                "roof_banner" -> Triple(960f + (slotIndex - 0.5f) * 140f, 148f, false)
                "sky_fx" -> Triple(
                    960f + sin(timeSec * 0.9f + slotIndex * 1.4f) * 460f,
                    195f + sin(timeSec * 2.6f + slotIndex) * 18f,
                    false
                )
                "speaker_chair" -> Triple(
                    (if (speakerOnLeft) 340f else 1580f) + slotIndex * 85f,
                    795f,
                    true
                )
                "mid_desk" -> Triple(960f + (slotIndex * 130f), 815f, true)
                "far_left_ground" -> Triple(240f + slotIndex * 125f, 825f, true)
                else -> Triple(1680f - slotIndex * 135f, 825f, true)
            }

            canvas.save()
            if (isGround) {
                fillPaint.color = Color.argb((el.alpha * 72f).toInt().coerceIn(0, 120), 0, 0, 0)
                canvas.drawOval(
                    RectF(cx - baseSize * 0.44f, cy + baseSize * 0.26f, cx + baseSize * 0.44f, cy + baseSize * 0.42f),
                    fillPaint
                )
            }
            val bounds = RectF(
                cx - baseSize * 0.5f,
                cy - baseSize * 0.5f,
                cx + baseSize * 0.5f,
                cy + baseSize * 0.5f
            )
            VectorBlueprintEngine.drawBlueprint(canvas, el.blueprint, bounds, el.alpha)
            canvas.restore()
        }
    }

    /**
     * Universal 2.5D Wooden/Brass Pedestal + Story Prop Signboard fallback so ANY explicit
     * `stage_objects` token never disappears silently.
     */
    fun drawUnmatchedStageTokens(
        canvas: Canvas,
        tokens: List<UnmatchedStageToken>,
        timeSec: Float
    ) {
        tokens.forEachIndexed { idx, token ->
            val a = (token.alpha * 255f).toInt().coerceIn(0, 255)
            val cx = (1650f - idx * 180f).coerceIn(240f, 1720f)
            val baseY = 885f
            val bob = sin(timeSec * 2.2f + idx) * 3f

            canvas.save()
            fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
            canvas.drawOval(RectF(cx - 86f, baseY - 12f, cx + 86f, baseY + 14f), fillPaint)

            // 2.5D Wooden/Gold Exhibition Pedestal
            fillPaint.color = Color.argb(a, 146, 84, 42)
            canvas.drawRoundRect(RectF(cx - 64f, baseY - 104f, cx + 64f, baseY), 10f, 10f, fillPaint)
            fillPaint.color = Color.argb(a, 245, 158, 11)
            canvas.drawRoundRect(RectF(cx - 72f, baseY - 120f, cx + 72f, baseY - 96f), 8f, 8f, fillPaint)
            strokePaint.color = Color.argb(a, 30, 27, 46)
            strokePaint.strokeWidth = 3.5f
            canvas.drawRoundRect(RectF(cx - 64f, baseY - 104f, cx + 64f, baseY), 10f, 10f, strokePaint)

            // Floating Gold Signboard Pill with clean asset name
            fillPaint.color = Color.argb(a, 254, 243, 199)
            canvas.drawRoundRect(RectF(cx - 76f, baseY - 186f + bob, cx + 76f, baseY - 130f + bob), 14f, 14f, fillPaint)
            strokePaint.color = Color.argb(a, 180, 83, 9)
            strokePaint.strokeWidth = 3.5f
            canvas.drawRoundRect(RectF(cx - 76f, baseY - 186f + bob, cx + 76f, baseY - 130f + bob), 14f, 14f, strokePaint)

            labelPaint.color = Color.argb(a, 30, 27, 46)
            labelPaint.textSize = 20f
            canvas.drawText(token.label.take(14), cx, baseY - 151f + bob, labelPaint)
            canvas.restore()
        }
    }

    /**
     * Draws explicitly requested upper/foreground elements (Flying Drone, Falling Rose Petals,
     * Blinking Wedding Lights, Monkey on tree/branch, Wi-Fi router, Birds, Crows).
     */
    fun drawForegroundStoryProps(
        canvas: Canvas,
        elements: List<Pair<StageStoryElement, Float>>,
        timeSec: Float
    ) {
        elements.forEach { (element, alpha) ->
            when (element) {
                StageStoryElement.ROOF_MONKEY -> drawMonkeyOnBranch(canvas, alpha, timeSec)
                StageStoryElement.WIFI_ROUTER -> drawMountedWifiRouter(canvas, alpha, timeSec)
                StageStoryElement.FLYING_BIRDS -> drawFlyingBirdsFlock(canvas, alpha, timeSec)
                StageStoryElement.CROW_FLOCK -> drawCrowFlock(canvas, alpha, timeSec)
                StageStoryElement.FLYING_DRONE -> drawFlyingDrone(canvas, alpha, timeSec)
                StageStoryElement.FALLING_PETALS -> drawFallingPetals(canvas, alpha, timeSec)
                StageStoryElement.WEDDING_LIGHTS -> drawWeddingFairyLights(canvas, alpha, timeSec)
                else -> Unit
            }
        }
    }

    /**
     * Renders user-uploaded custom PNG/SVG assets with their assigned motion preset
     * (`static`, `fly_across`, `hover_sky`, `bounce`).
     */
    fun drawCustomStageAssets(
        canvas: Canvas,
        customElements: List<Triple<CustomStageAsset, Bitmap, Float>>,
        timeSec: Float
    ) {
        customElements.forEachIndexed { idx, (asset, bitmap, alpha) ->
            if (bitmap.isRecycled) return@forEachIndexed
            val a = (alpha * 255f).toInt().coerceIn(0, 255)
            val maxRenderDim = when (asset.motionPreset) {
                CustomAssetMotionPreset.HOVER_SKY,
                CustomAssetMotionPreset.FLY_ACROSS -> 220f
                else -> 280f
            }
            val scale = minOf(maxRenderDim / bitmap.width.coerceAtLeast(1), maxRenderDim / bitmap.height.coerceAtLeast(1))
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale

            var cx = 1600f - idx * 140f
            var cy = 740f
            var rotDeg = 0f
            var scaleX = 1f
            var scaleY = 1f

            when (asset.motionPreset) {
                CustomAssetMotionPreset.STATIC -> {
                    cx = (1600f - idx * 170f).coerceIn(220f, 1720f)
                    cy = 740f
                }
                CustomAssetMotionPreset.FLY_ACROSS -> {
                    val periodSec = 7.5f
                    val progress = ((timeSec + idx * 1.9f) % periodSec) / periodSec
                    cx = -160f + progress * 2240f
                    cy = 215f + sin(timeSec * 3.2f + idx) * 24f
                    rotDeg = cos(timeSec * 3.2f + idx) * 5.5f
                }
                CustomAssetMotionPreset.HOVER_SKY -> {
                    cx = 960f + sin(timeSec * 0.85f + idx * 1.3f) * 470f
                    cy = 210f + sin(timeSec * 2.9f + idx) * 20f
                    rotDeg = cos(timeSec * 0.85f + idx * 1.3f) * 4.5f
                }
                CustomAssetMotionPreset.BOUNCE -> {
                    val hop = abs(sin(timeSec * 3.6f + idx))
                    cx = (1600f - idx * 170f).coerceIn(220f, 1720f)
                    cy = 760f - hop * 95f
                    val squash = if (hop < 0.14f) 1.09f else 1.0f
                    scaleX = squash
                    scaleY = 1f / squash
                }
            }

            canvas.save()
            // Subtle ground shadow for ground-anchored assets
            if (asset.motionPreset == CustomAssetMotionPreset.STATIC || asset.motionPreset == CustomAssetMotionPreset.BOUNCE) {
                fillPaint.color = Color.argb((a * 0.25f).toInt(), 0, 0, 0)
                canvas.drawOval(RectF(cx - drawW * 0.42f, 868f, cx + drawW * 0.42f, 896f), fillPaint)
            }
            canvas.translate(cx, cy)
            canvas.rotate(rotDeg)
            canvas.scale(scaleX, scaleY)
            bitmapPaint.alpha = a
            val dest = RectF(-drawW * 0.5f, -drawH * 0.5f, drawW * 0.5f, drawH * 0.5f)
            canvas.drawBitmap(bitmap, null, dest, bitmapPaint)
            bitmapPaint.alpha = 255
            canvas.restore()
        }
    }

    /**
     * Renders an optional rounded comic thought-bubble (`cutaway_bubble`) near the active speaker
     * for 3.0 seconds with smooth pop-in and fade-out.
     */
    enum class CutawayPipMode {
        CCTV_MONITOR,
        SMARTPHONE_NOTICE,
        STANDARD_PIP
    }

    fun resolvePipCardMode(cutaway: CutawayBubble?, cueText: String = ""): CutawayPipMode {
        val hay = "${cutaway?.label.orEmpty()} ${cutaway?.icon.orEmpty()} ${cutaway?.assetId.orEmpty()} $cueText".lowercase()
        val isCctv = hay.contains("cctv") ||
            hay.contains("video") ||
            hay.contains("lauki") ||
            hay.contains("dance") ||
            hay.contains("footage") ||
            hay.contains("camera")
        if (isCctv) return CutawayPipMode.CCTV_MONITOR

        val isNoticePhone = hay.contains("jurmana") ||
            hay.contains("wi-fi") ||
            hay.contains("wifi") ||
            hay.contains("password") ||
            hay.contains("notice") ||
            hay.contains("41 mobile") ||
            hay.contains("mobile") ||
            hay.contains("challan") ||
            hay.contains("fine") ||
            hay.contains("otp")
        if (isNoticePhone) return CutawayPipMode.SMARTPHONE_NOTICE

        return CutawayPipMode.STANDARD_PIP
    }

    /**
     * Renders an animated Corner Picture-in-Picture (PiP) Cutaway Mini-Screen (`cutaway_bubble`)
     * sliding smoothly into the top-right or top-left corner (never overlapping character faces)
     * for 2.5 seconds with CCTV green scanline monitor or glowing smartphone/notice popup styling.
     */
    fun drawCutawayThoughtBubble(
        canvas: Canvas,
        cutaway: CutawayBubble?,
        speakerStageX: Float,
        lineStartSec: Float,
        lineEndSec: Float,
        timeSec: Float,
        customAssets: List<CustomStageAsset>,
        stageWidth: Float = 1920f,
        stageHeight: Float = 1080f,
        cueText: String = ""
    ) {
        if (cutaway == null || cutaway.label.isBlank()) return
        val elapsed = timeSec - lineStartSec
        val lineDur = (lineEndSec - lineStartSec).coerceAtLeast(0.5f)
        val displayDur = minOf(2.5f, lineDur)
        if (elapsed < 0f || elapsed > displayDur) return

        // Smooth eased slide-in (0.28s) and slide-out (0.32s)
        val inT = (elapsed / 0.28f).coerceIn(0f, 1f)
        val outT = ((displayDur - elapsed) / 0.32f).coerceIn(0f, 1f)
        val easeIn = 1f - (1f - inT) * (1f - inT) * (1f - inT)
        val easeOut = outT * outT * (3f - 2f * outT)
        val visFrac = minOf(easeIn, easeOut).coerceIn(0f, 1f)
        if (visFrac <= 0.02f) return

        val a = (visFrac * 255f).toInt().coerceIn(0, 255)
        val isPortrait = stageHeight > stageWidth
        val mode = resolvePipCardMode(cutaway, cueText)

        val cardW = if (isPortrait) 410f else 448f
        val cardH = if (isPortrait) 196f else 212f
        val marginX = if (isPortrait) 34f else 44f
        val marginY = if (isPortrait) 128f else 46f

        // Place in opposite top corner from active speaker so faces are NEVER obscured!
        val placeOnRight = speakerStageX < (stageWidth * 0.52f)
        val slideOffset = (1f - visFrac) * (cardW + 60f) * (if (placeOnRight) 1f else -1f)
        val left = if (placeOnRight) (stageWidth - marginX - cardW + slideOffset) else (marginX + slideOffset)
        val top = marginY + sin(timeSec * 2.4f) * 3.0f
        val rect = RectF(left, top, left + cardW, top + cardH)

        // Resolve optional custom bitmap asset
        val candidateAssetKey = cutaway.assetId?.takeIf { it.isNotBlank() } ?: cutaway.icon
        val candidateNorm = candidateAssetKey.takeIf { it.isNotBlank() }?.let { CustomAssetRepository.normalizeAssetId(it) }.orEmpty()
        val customAsset = candidateNorm.takeIf { it.isNotBlank() }?.let { norm ->
            customAssets.firstOrNull { CustomAssetRepository.normalizeAssetId(it.assetId) == norm }
                ?: CustomAssetRepository.getRegisteredAsset(norm)
        }
        val customBitmap = customAsset?.let { CustomAssetRepository.getCachedBitmap(it.assetId) }
            ?: candidateNorm.takeIf { it.isNotBlank() }?.let { UltraSmartDirector.resolveLearnedAssetBitmap(it) }

        val cleanLabel = cutaway.label.trim().take(34)

        canvas.save()

        // Outer soft drop shadow
        fillPaint.shader = null
        fillPaint.color = Color.argb((a * 0.34f).toInt(), 0, 0, 0)
        canvas.drawRoundRect(
            RectF(rect.left + 6f, rect.top + 10f, rect.right + 6f, rect.bottom + 10f),
            22f, 22f, fillPaint
        )

        when (mode) {
            CutawayPipMode.CCTV_MONITOR -> {
                // Green-tinted REC ● CCTV Monitor frame with CRT scanlines & viewfinder brackets
                fillPaint.color = Color.argb((a * 0.96f).toInt(), 7, 26, 18)
                canvas.drawRoundRect(rect, 18f, 18f, fillPaint)

                // Phosphor green inner glow gradient
                fillPaint.shader = android.graphics.LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    Color.argb((a * 0.24f).toInt(), 34, 197, 94),
                    Color.argb((a * 0.06f).toInt(), 16, 185, 129),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, 18f, 18f, fillPaint)
                fillPaint.shader = null

                // Animated CRT scanlines clipped inside card
                canvas.save()
                val clipPath = Path().apply { addRoundRect(rect, 18f, 18f, Path.Direction.CW) }
                canvas.clipPath(clipPath)
                strokePaint.color = Color.argb((a * 0.14f).toInt(), 134, 239, 172)
                strokePaint.strokeWidth = 1.6f
                val scanOffset = (timeSec * 28f) % 9f
                var sy = rect.top + scanOffset
                while (sy < rect.bottom) {
                    canvas.drawLine(rect.left, sy, rect.right, sy, strokePaint)
                    sy += 9f
                }
                // Sweeping bright CRT refresh bar
                val sweepY = rect.top + ((timeSec * 85f) % cardH)
                fillPaint.color = Color.argb((a * 0.14f).toInt(), 187, 247, 208)
                canvas.drawRect(rect.left, sweepY, rect.right, sweepY + 14f, fillPaint)
                canvas.restore()

                // Crisp emerald monitor bezel
                strokePaint.color = Color.argb(a, 34, 197, 94)
                strokePaint.strokeWidth = 4f
                canvas.drawRoundRect(rect, 18f, 18f, strokePaint)

                // Viewfinder corner ticks
                strokePaint.color = Color.argb((a * 0.72f).toInt(), 134, 239, 172)
                strokePaint.strokeWidth = 2.5f
                val tLen = 16f
                canvas.drawLine(rect.left + 14f, rect.top + 48f, rect.left + 14f + tLen, rect.top + 48f, strokePaint)
                canvas.drawLine(rect.left + 14f, rect.top + 48f, rect.left + 14f, rect.top + 48f + tLen, strokePaint)
                canvas.drawLine(rect.right - 14f, rect.bottom - 14f, rect.right - 14f - tLen, rect.bottom - 14f, strokePaint)
                canvas.drawLine(rect.right - 14f, rect.bottom - 14f, rect.right - 14f, rect.bottom - 14f - tLen, strokePaint)

                // Top bar: Pulsing Red REC ● CCTV + deterministic live timestamp
                val recBlink = ((timeSec * 3.0f).toInt() % 2) == 0
                if (recBlink) {
                    fillPaint.color = Color.argb(a, 239, 68, 68)
                    canvas.drawCircle(rect.left + 30f, rect.top + 28f, 7.5f, fillPaint)
                }
                val recPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(a, 248, 113, 113)
                    textSize = 22f
                    isFakeBoldText = true
                    typeface = android.graphics.Typeface.MONOSPACE
                }
                canvas.drawText("REC  CCTV CAM-01", rect.left + 46f, rect.top + 35f, recPaint)

                val totalSec = timeSec.toInt().coerceAtLeast(0)
                val ts = String.format(java.util.Locale.US, "00:%02d:%02d", (totalSec / 60) % 60, totalSec % 60)
                val tsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((a * 0.85f).toInt(), 134, 239, 172)
                    textSize = 20f
                    typeface = android.graphics.Typeface.MONOSPACE
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText(ts, rect.right - 18f, rect.top + 35f, tsPaint)

                // Animated icon / custom visual preview slot
                val iconCx = rect.left + 68f
                val iconCy = rect.top + cardH * 0.60f
                val iconPulse = 1f + sin(timeSec * 6.5f) * 0.08f
                canvas.save()
                canvas.translate(iconCx, iconCy)
                canvas.scale(iconPulse, iconPulse)
                fillPaint.color = Color.argb((a * 0.25f).toInt(), 34, 197, 94)
                canvas.drawCircle(0f, 0f, 38f, fillPaint)
                strokePaint.color = Color.argb(a, 74, 222, 128)
                strokePaint.strokeWidth = 2.5f
                canvas.drawCircle(0f, 0f, 38f, strokePaint)
                if (customBitmap != null && !customBitmap.isRecycled) {
                    bitmapPaint.alpha = a
                    val sc = minOf(58f / customBitmap.width.coerceAtLeast(1), 58f / customBitmap.height.coerceAtLeast(1))
                    val iw = customBitmap.width * sc * 0.5f
                    val ih = customBitmap.height * sc * 0.5f
                    canvas.drawBitmap(customBitmap, null, RectF(-iw, -ih, iw, ih), bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    val em = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(a, 187, 247, 208)
                        textSize = 36f
                        textAlign = Paint.Align.CENTER
                    }
                    val sym = cutaway.icon.trim().take(4).ifBlank { "📹" }
                    canvas.drawText(sym, 0f, 13f, em)
                }
                canvas.restore()

                // Crisp phosphor green label wrapped cleanly inside the right area
                drawPipWrappedText(
                    canvas = canvas,
                    text = cleanLabel,
                    x = rect.left + 124f,
                    y = rect.top + cardH * 0.54f,
                    maxW = cardW - 144f,
                    color = Color.argb(a, 220, 252, 231),
                    textSize = 26f,
                    monospace = true
                )
            }

            CutawayPipMode.SMARTPHONE_NOTICE -> {
                // Crisp glowing Smartphone / Official Notice Popup Card
                val glowPulse = (0.72f + 0.28f * sin(timeSec * 5.2f))
                strokePaint.color = Color.argb((a * 0.42f * glowPulse).toInt(), 250, 204, 21)
                strokePaint.strokeWidth = 10f
                canvas.drawRoundRect(rect, 24f, 24f, strokePaint)

                fillPaint.shader = android.graphics.LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    Color.argb((a * 0.97f).toInt(), 20, 27, 45),
                    Color.argb((a * 0.97f).toInt(), 11, 15, 28),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, 22f, 22f, fillPaint)
                fillPaint.shader = null

                strokePaint.color = Color.argb(a, 251, 191, 36)
                strokePaint.strokeWidth = 3.5f
                canvas.drawRoundRect(rect, 22f, 22f, strokePaint)

                // Top glowing pill header bar
                val pillRect = RectF(rect.left + 16f, rect.top + 14f, rect.right - 16f, rect.top + 52f)
                fillPaint.color = Color.argb((a * 0.22f).toInt(), 251, 191, 36)
                canvas.drawRoundRect(pillRect, 12f, 12f, fillPaint)
                val hayLow = "${cutaway.label} $cueText".lowercase()
                val headerLabel = when {
                    hayLow.contains("wi-fi") || hayLow.contains("wifi") || hayLow.contains("password") || hayLow.contains("mobile") -> "MOBILE ALERT"
                    else -> "OFFICIAL NOTICE"
                }
                val hdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(a, 253, 224, 71)
                    textSize = 20f
                    isFakeBoldText = true
                }
                canvas.drawText(headerLabel, pillRect.left + 14f, pillRect.top + 26f, hdrPaint)

                // Battery/signal indicator dots on right of phone header
                fillPaint.color = Color.argb(a, 56, 189, 248)
                canvas.drawCircle(pillRect.right - 18f, pillRect.centerY(), 5f, fillPaint)
                fillPaint.color = Color.argb(a, 74, 222, 128)
                canvas.drawCircle(pillRect.right - 34f, pillRect.centerY(), 5f, fillPaint)

                // Icon / Custom Asset Badge
                val iconCx = rect.left + 64f
                val iconCy = rect.top + cardH * 0.65f
                fillPaint.color = Color.argb((a * 0.92f).toInt(), 254, 243, 199)
                canvas.drawRoundRect(RectF(iconCx - 34f, iconCy - 34f, iconCx + 34f, iconCy + 34f), 16f, 16f, fillPaint)
                if (customBitmap != null && !customBitmap.isRecycled) {
                    bitmapPaint.alpha = a
                    val sc = minOf(52f / customBitmap.width.coerceAtLeast(1), 52f / customBitmap.height.coerceAtLeast(1))
                    val iw = customBitmap.width * sc * 0.5f
                    val ih = customBitmap.height * sc * 0.5f
                    canvas.drawBitmap(customBitmap, null, RectF(iconCx - iw, iconCy - ih, iconCx + iw, iconCy + ih), bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    val em = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(a, 24, 24, 34)
                        textSize = 34f
                        textAlign = Paint.Align.CENTER
                    }
                    val sym = cutaway.icon.trim().take(4).ifBlank { "📱" }
                    canvas.drawText(sym, iconCx, iconCy + 12f, em)
                }

                // Bold crisp white headline
                drawPipWrappedText(
                    canvas = canvas,
                    text = cleanLabel,
                    x = rect.left + 114f,
                    y = rect.top + cardH * 0.59f,
                    maxW = cardW - 134f,
                    color = Color.argb(a, 255, 255, 255),
                    textSize = 28f,
                    monospace = false
                )
            }

            CutawayPipMode.STANDARD_PIP -> {
                // Sleek broadcast corner PiP card
                fillPaint.color = Color.argb((a * 0.96f).toInt(), 255, 252, 244)
                canvas.drawRoundRect(rect, 22f, 22f, fillPaint)
                strokePaint.color = Color.argb(a, 30, 41, 59)
                strokePaint.strokeWidth = 4.2f
                canvas.drawRoundRect(rect, 22f, 22f, strokePaint)

                // Top warm marigold accent bar
                fillPaint.color = Color.argb(a, 245, 158, 11)
                canvas.drawRoundRect(RectF(rect.left + 16f, rect.top + 14f, rect.left + 118f, rect.top + 24f), 5f, 5f, fillPaint)

                val iconCx = rect.left + 68f
                val iconCy = rect.top + cardH * 0.56f
                fillPaint.color = Color.argb((a * 0.95f).toInt(), 254, 243, 199)
                canvas.drawCircle(iconCx, iconCy, 36f, fillPaint)
                strokePaint.color = Color.argb(a, 217, 119, 6)
                strokePaint.strokeWidth = 2.8f
                canvas.drawCircle(iconCx, iconCy, 36f, strokePaint)

                if (customBitmap != null && !customBitmap.isRecycled) {
                    bitmapPaint.alpha = a
                    val sc = minOf(54f / customBitmap.width.coerceAtLeast(1), 54f / customBitmap.height.coerceAtLeast(1))
                    val iw = customBitmap.width * sc * 0.5f
                    val ih = customBitmap.height * sc * 0.5f
                    canvas.drawBitmap(customBitmap, null, RectF(iconCx - iw, iconCy - ih, iconCx + iw, iconCy + ih), bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    val em = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(a, 24, 24, 34)
                        textSize = 36f
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(cutaway.icon.trim().take(4).ifBlank { "💡" }, iconCx, iconCy + 13f, em)
                }

                drawPipWrappedText(
                    canvas = canvas,
                    text = cleanLabel,
                    x = rect.left + 120f,
                    y = rect.top + cardH * 0.51f,
                    maxW = cardW - 140f,
                    color = Color.argb(a, 15, 23, 42),
                    textSize = 28f,
                    monospace = false
                )
            }
        }

        canvas.restore()
    }

    private fun drawPipWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxW: Float,
        color: Int,
        textSize: Float,
        monospace: Boolean
    ) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            isFakeBoldText = true
            if (monospace) typeface = android.graphics.Typeface.MONOSPACE
        }
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (tp.measureText(candidate) <= maxW || current.isEmpty()) {
                current = candidate
            } else {
                lines.add(current)
                current = word
                if (lines.size >= 2) break
            }
        }
        if (current.isNotEmpty() && lines.size < 3) lines.add(current)
        val lineH = textSize * 1.24f
        val startY = y - ((lines.size - 1) * lineH * 0.35f)
        lines.forEachIndexed { idx, line ->
            canvas.drawText(line, x, startY + idx * lineH, tp)
        }
    }

    // ============================================================================================
    // VIRAL VILLAGE COMEDY PROCEDURAL VECTOR PACK
    // ============================================================================================

    // --- A. Flying Drone (Quadcopter with spinning propellers + blinking red REC LED) ---
    private fun drawFlyingDrone(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val dx = 960f + sin(timeSec * 0.85f) * 540f
        val dy = 185f + sin(timeSec * 3.1f) * 16f
        val tilt = cos(timeSec * 0.85f) * 6.5f

        canvas.save()
        canvas.translate(dx, dy)
        canvas.rotate(tilt)

        // Landing skids
        strokePaint.color = Color.argb(a, 51, 65, 85)
        strokePaint.strokeWidth = 5f
        canvas.drawLine(-42f, 16f, -54f, 44f, strokePaint)
        canvas.drawLine(42f, 16f, 54f, 44f, strokePaint)
        canvas.drawLine(-68f, 44f, -34f, 44f, strokePaint)
        canvas.drawLine(34f, 44f, 68f, 44f, strokePaint)

        // Carbon arms
        strokePaint.color = Color.argb(a, 30, 41, 59)
        strokePaint.strokeWidth = 8f
        canvas.drawLine(-88f, -12f, 88f, -12f, strokePaint)
        canvas.drawLine(-64f, -2f, 64f, -2f, strokePaint)

        // Motor hubs & spinning rotor blades
        val bladeSpan = abs(cos(timeSec * 34f)) * 42f + 10f
        for (mx in listOf(-88f, -44f, 44f, 88f)) {
            fillPaint.color = Color.argb(a, 71, 85, 105)
            canvas.drawRoundRect(RectF(mx - 8f, -26f, mx + 8f, -8f), 3f, 3f, fillPaint)
            // Motion-blur rotor disc
            fillPaint.color = Color.argb((a * 0.28f).toInt(), 148, 163, 184)
            canvas.drawOval(RectF(mx - 44f, -33f, mx + 44f, -21f), fillPaint)
            // Crisp spinning propeller line
            strokePaint.color = Color.argb(a, 15, 23, 42)
            strokePaint.strokeWidth = 3.5f
            canvas.drawLine(mx - bladeSpan, -27f, mx + bladeSpan, -27f, strokePaint)
        }

        // Central drone chassis (sleek slate + marigold accent stripe)
        fillPaint.color = Color.argb(a, 241, 245, 249)
        canvas.drawRoundRect(RectF(-44f, -18f, 44f, 18f), 14f, 14f, fillPaint)
        strokePaint.color = Color.argb(a, 30, 41, 59)
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(-44f, -18f, 44f, 18f), 14f, 14f, strokePaint)
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawRoundRect(RectF(-28f, -8f, 28f, 0f), 4f, 4f, fillPaint)

        // Camera gimbal + blinking red REC LED light
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawCircle(0f, 28f, 15f, fillPaint)
        fillPaint.color = Color.argb(a, 56, 189, 248)
        canvas.drawCircle(0f, 28f, 7f, fillPaint)

        val ledOn = sin(timeSec * 8.5f) > 0f
        if (ledOn) {
            fillPaint.color = Color.argb((a * 0.35f).toInt(), 239, 68, 68)
            canvas.drawCircle(-22f, 10f, 13f, fillPaint)
            fillPaint.color = Color.argb(a, 239, 68, 68)
            canvas.drawCircle(-22f, 10f, 5.5f, fillPaint)
        } else {
            fillPaint.color = Color.argb(a, 127, 29, 29)
            canvas.drawCircle(-22f, 10f, 4.5f, fillPaint)
        }
        canvas.restore()
    }

    // --- B. Falling Rose & Marigold Petals ---
    private fun drawFallingPetals(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val palette = intArrayOf(
            Color.argb((a * 0.88f).toInt(), 244, 63, 94),   // Rose red
            Color.argb((a * 0.88f).toInt(), 236, 72, 153),  // Rani pink
            Color.argb((a * 0.88f).toInt(), 251, 146, 60),  // Marigold orange
            Color.argb((a * 0.88f).toInt(), 250, 204, 21)   // Genda yellow
        )
        fillPaint.style = Paint.Style.FILL
        for (i in 0 until 26) {
            val fallSpeed = 120f + (i % 5) * 28f
            val baseX = (i * 173f + 50f) % 1880f + 20f
            val py = ((timeSec * fallSpeed + i * 117f) % 1160f) - 40f
            val flutterX = sin(timeSec * (1.8f + (i % 3) * 0.4f) + i * 0.9f) * 38f
            val rot = timeSec * (65f + (i % 4) * 22f) + i * 31f
            canvas.save()
            canvas.translate(baseX + flutterX, py)
            canvas.rotate(rot)
            fillPaint.color = palette[i % palette.size]
            canvas.drawOval(RectF(-12f, -6.5f, 12f, 6.5f), fillPaint)
            canvas.restore()
        }
    }

    // --- C. Village DJ Loudspeaker Tower ---
    private fun drawDjLoudspeakerTower(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val x = 1665f
        val baseY = 885f
        val bassPulse = abs(sin(timeSec * 12f)) * 7f

        canvas.save()
        // Shadow
        fillPaint.color = Color.argb((a * 0.30f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(x - 105f, baseY - 16f, x + 105f, baseY + 14f), fillPaint)

        // Stacked Twin Bass Speaker Cabinets
        fillPaint.color = Color.argb(a, 24, 24, 34)
        canvas.drawRoundRect(RectF(x - 78f, baseY - 260f, x + 78f, baseY), 10f, 10f, fillPaint)
        strokePaint.color = Color.argb(a, 148, 163, 184)
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(x - 78f, baseY - 260f, x + 78f, baseY), 10f, 10f, strokePaint)

        // Two pulsing woofer cones
        for (wy in listOf(baseY - 190f, baseY - 72f)) {
            fillPaint.color = Color.argb(a, 51, 65, 85)
            canvas.drawCircle(x, wy, 44f + bassPulse, fillPaint)
            fillPaint.color = Color.argb(a, 15, 23, 42)
            canvas.drawCircle(x, wy, 22f + bassPulse * 0.6f, fillPaint)
            strokePaint.color = Color.argb(a, 168, 85, 247)
            strokePaint.strokeWidth = 3f
            canvas.drawCircle(x, wy, 48f + bassPulse, strokePaint)
        }

        // Top Metal Horn Loudspeaker mounted above stack
        fillPaint.color = Color.argb(a, 71, 85, 105)
        canvas.drawRect(x - 8f, baseY - 315f, x + 8f, baseY - 258f, fillPaint)
        val hornPath = Path().apply {
            moveTo(x - 10f, baseY - 312f)
            lineTo(x - 78f, baseY - 352f)
            lineTo(x - 78f, baseY - 282f)
            lineTo(x - 10f, baseY - 296f)
            close()
        }
        fillPaint.color = Color.argb(a, 226, 232, 240)
        canvas.drawPath(hornPath, fillPaint)
        strokePaint.color = Color.argb(a, 30, 41, 59)
        strokePaint.strokeWidth = 3f
        canvas.drawPath(hornPath, strokePaint)

        // Animated Sound Waves / Musical Beats
        val noteFloat = (timeSec * 1.4f) % 1f
        val noteAlpha = ((1f - noteFloat) * a).toInt().coerceIn(0, 255)
        labelPaint.color = Color.argb(noteAlpha, 250, 204, 21)
        labelPaint.textSize = 36f
        canvas.drawText("♪", x - 110f - noteFloat * 36f, baseY - 320f - noteFloat * 60f, labelPaint)
        canvas.drawText("♫", x - 90f - noteFloat * 24f, baseY - 260f - noteFloat * 75f, labelPaint)
        canvas.restore()
    }

    // --- D. Blinking Multicolored Wedding Fairy Lights ---
    private fun drawWeddingFairyLights(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val wireStroke = Color.argb(a, 24, 32, 24)
        strokePaint.color = wireStroke
        strokePaint.strokeWidth = 4.5f

        val swagCount = 3
        val segW = 1920f / swagCount
        for (s in 0 until swagCount) {
            val sx = s * segW
            val ex = sx + segW
            val wire = Path().apply {
                moveTo(sx, 14f)
                quadTo((sx + ex) * 0.5f, 118f, ex, 14f)
            }
            canvas.drawPath(wire, strokePaint)
        }

        val bulbColors = intArrayOf(
            Color.rgb(250, 204, 21),  // Gold
            Color.rgb(236, 72, 153),  // Pink
            Color.rgb(34, 211, 238),  // Cyan
            Color.rgb(74, 222, 128),  // Green
            Color.rgb(248, 113, 113)  // Coral red
        )

        val totalBulbs = 24
        for (i in 0 until totalBulbs) {
            val tTotal = (i + 0.5f) / totalBulbs
            val bx = tTotal * 1920f
            val localT = ((bx % segW) / segW)
            val sag = 4f * localT * (1f - localT) * 52f
            val by = 16f + sag
            val twinkle = 0.45f + 0.55f * abs(sin(timeSec * 5.2f + i * 0.85f))
            val baseCol = bulbColors[i % bulbColors.size]
            val r = Color.red(baseCol)
            val g = Color.green(baseCol)
            val b = Color.blue(baseCol)

            // Warm outer LED halo
            fillPaint.color = Color.argb((a * twinkle * 0.34f).toInt().coerceIn(0, 255), r, g, b)
            canvas.drawCircle(bx, by + 10f, 22f, fillPaint)
            // Crisp glowing bulb
            fillPaint.color = Color.argb((a * twinkle).toInt().coerceIn(40, 255), r, g, b)
            canvas.drawOval(RectF(bx - 7f, by + 2f, bx + 7f, by + 18f), fillPaint)
        }
    }

    // --- E. ATM Machine Kiosk Unit ---
    private fun drawAtmMachineUnit(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val ax = 1630f
        val baseY = 890f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.30f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(ax - 110f, baseY - 14f, ax + 110f, baseY + 14f), fillPaint)

        // Main Steel/Blue ATM Cabinet
        fillPaint.color = Color.argb(a, 226, 232, 240)
        canvas.drawRoundRect(RectF(ax - 92f, baseY - 430f, ax + 92f, baseY), 14f, 14f, fillPaint)
        strokePaint.color = Color.argb(a, 30, 41, 59)
        strokePaint.strokeWidth = 4f
        canvas.drawRoundRect(RectF(ax - 92f, baseY - 430f, ax + 92f, baseY), 14f, 14f, strokePaint)

        // Blue Top Header Banner ("ATM")
        fillPaint.color = Color.argb(a, 29, 78, 216)
        canvas.drawRoundRect(RectF(ax - 84f, baseY - 420f, ax + 84f, baseY - 360f), 10f, 10f, fillPaint)
        labelPaint.color = Color.argb(a, 255, 255, 255)
        labelPaint.textSize = 30f
        canvas.drawText("ATM 24x7", ax, baseY - 380f, labelPaint)

        // Glowing Cyan Screen
        fillPaint.color = Color.argb(a, 15, 23, 42)
        canvas.drawRoundRect(RectF(ax - 68f, baseY - 344f, ax + 36f, baseY - 248f), 8f, 8f, fillPaint)
        val screenPulse = (0.78f + 0.22f * sin(timeSec * 3.0f))
        fillPaint.color = Color.argb((a * screenPulse).toInt(), 56, 189, 248)
        canvas.drawRoundRect(RectF(ax - 60f, baseY - 336f, ax + 28f, baseY - 256f), 6f, 6f, fillPaint)
        labelPaint.color = Color.argb(a, 15, 23, 42)
        labelPaint.textSize = 18f
        canvas.drawText("₹ CASH", ax - 16f, baseY - 290f, labelPaint)

        // Card Slot w/ blinking green LED
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawRoundRect(RectF(ax + 48f, baseY - 318f, ax + 76f, baseY - 282f), 4f, 4f, fillPaint)
        val blinkLed = sin(timeSec * 6f) > 0f
        fillPaint.color = Color.argb(if (blinkLed) a else (a / 3), 34, 197, 94)
        canvas.drawCircle(ax + 62f, baseY - 328f, 5f, fillPaint)

        // Keypad Shelf + Cash Dispenser Tray
        fillPaint.color = Color.argb(a, 100, 116, 139)
        canvas.drawRoundRect(RectF(ax - 64f, baseY - 232f, ax + 64f, baseY - 196f), 6f, 6f, fillPaint)
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawRoundRect(RectF(ax - 58f, baseY - 168f, ax + 58f, baseY - 134f), 6f, 6f, fillPaint)
        // Green ₹500 note peeking slightly out of dispenser
        fillPaint.color = Color.argb(a, 134, 239, 172)
        canvas.drawRect(ax - 32f, baseY - 152f, ax + 32f, baseY - 138f, fillPaint)
        canvas.restore()
    }

    // --- F. Jalebi Halwai Stall ---
    private fun drawJalebiHalwaiStall(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val sx = 1615f
        val baseY = 890f

        canvas.save()
        // Shadow
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(sx - 135f, baseY - 14f, sx + 135f, baseY + 14f), fillPaint)

        // Wooden Counter & Poles
        fillPaint.color = Color.argb(a, 120, 74, 42)
        canvas.drawRect(sx - 115f, baseY - 295f, sx - 103f, baseY, fillPaint)
        canvas.drawRect(sx + 103f, baseY - 295f, sx + 115f, baseY, fillPaint)
        fillPaint.color = Color.argb(a, 161, 98, 52)
        canvas.drawRoundRect(RectF(sx - 122f, baseY - 148f, sx + 122f, baseY - 16f), 10f, 10f, fillPaint)
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawRoundRect(RectF(sx - 128f, baseY - 164f, sx + 128f, baseY - 144f), 6f, 6f, fillPaint)

        // Festive Red & Cream Striped Awning
        for (i in 0 until 6) {
            val left = sx - 132f + i * 44f
            fillPaint.color = if (i % 2 == 0) Color.argb(a, 220, 38, 38) else Color.argb(a, 254, 243, 199)
            canvas.drawRoundRect(RectF(left, baseY - 318f, left + 44f, baseY - 266f), 8f, 8f, fillPaint)
        }

        // Hot Iron Kadhai Pan w/ Golden Oil & Swirling Jalebis
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawOval(RectF(sx - 96f, baseY - 196f, sx + 14f, baseY - 154f), fillPaint)
        fillPaint.color = Color.argb(a, 251, 191, 36)
        canvas.drawOval(RectF(sx - 84f, baseY - 190f, sx + 2f, baseY - 164f), fillPaint)

        // Spiral orange jalebis frying + brass plate stack
        strokePaint.color = Color.argb(a, 234, 88, 12)
        strokePaint.strokeWidth = 5f
        for (jx in listOf(sx - 56f, sx - 24f)) {
            canvas.drawCircle(jx, baseY - 177f, 11f, strokePaint)
            canvas.drawCircle(jx, baseY - 177f, 5.5f, strokePaint)
        }
        fillPaint.color = Color.argb(a, 217, 119, 6)
        canvas.drawOval(RectF(sx + 26f, baseY - 180f, sx + 114f, baseY - 160f), fillPaint)
        for (stackIdx in 0..3) {
            val jx = sx + 48f + (stackIdx % 2) * 32f
            val jy = baseY - 182f - (stackIdx / 2) * 14f
            canvas.drawCircle(jx, jy, 11f, strokePaint)
            canvas.drawCircle(jx, jy, 5f, strokePaint)
        }

        // Soft Rising Translucent Kadhai Steam Puffs
        for (p in 0..4) {
            val cycle = ((timeSec * 0.62f + p * 0.20f) % 1f + 1f) % 1f
            val px = sx - 42f + sin(timeSec * 2.1f + p * 1.45f) * (10f + cycle * 24f)
            val py = (baseY - 196f) - cycle * 108f
            val rad = 13f + cycle * 24f
            val pa = (sin(cycle * kotlin.math.PI).toFloat() * a * 0.58f).toInt().coerceIn(0, 155)
            if (pa > 8) {
                fillPaint.shader = android.graphics.RadialGradient(
                    px, py, rad,
                    intArrayOf(Color.argb(pa, 255, 252, 245), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawCircle(px, py, rad, fillPaint)
                fillPaint.shader = null
            }
        }
        canvas.restore()
    }

    // --- 1. Animated Desi Cow (गाय — e.g. resting coolly inside the ATM Cabin under the AC!) ---
    private fun drawDesiCow(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val cx = 1585f
        val cy = 790f
        val chew = sin(timeSec * 3.8f) * 3.5f
        val earTwitch = sin(timeSec * 5.2f) * 5f
        val tailSwish = sin(timeSec * 2.9f) * 20f

        canvas.save()
        // Ground shadow
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(cx - 130f, cy + 56f, cx + 135f, cy + 88f), fillPaint)

        // Swishing tail
        strokePaint.color = Color.argb(a, 224, 214, 198)
        strokePaint.strokeWidth = 7f
        val tailPath = Path().apply {
            moveTo(cx + 105f, cy - 22f)
            quadTo(cx + 138f + tailSwish * 0.5f, cy + 16f, cx + 124f + tailSwish, cy + 58f)
        }
        canvas.drawPath(tailPath, strokePaint)
        fillPaint.color = Color.argb(a, 120, 82, 54)
        canvas.drawOval(RectF(cx + 114f + tailSwish, cy + 52f, cx + 136f + tailSwish, cy + 72f), fillPaint)

        // Legs (folded/standing calm pose)
        fillPaint.color = Color.argb(a, 232, 224, 210)
        listOf(-72f, -38f, 44f, 78f).forEach { lx ->
            canvas.drawRoundRect(RectF(cx + lx - 10f, cy + 6f, cx + lx + 10f, cy + 76f), 6f, 6f, fillPaint)
            fillPaint.color = Color.argb(a, 78, 64, 54)
            canvas.drawRect(cx + lx - 10f, cy + 66f, cx + lx + 10f, cy + 76f, fillPaint)
            fillPaint.color = Color.argb(a, 232, 224, 210)
        }

        // Cream body + signature desi hump + warm tan patch
        fillPaint.color = Color.argb(a, 245, 238, 226)
        canvas.drawOval(RectF(cx - 105f, cy - 72f, cx + 112f, cy + 32f), fillPaint)
        canvas.drawOval(RectF(cx - 72f, cy - 94f, cx - 10f, cy - 42f), fillPaint)
        fillPaint.color = Color.argb(a, 204, 152, 102)
        canvas.drawOval(RectF(cx - 12f, cy - 58f, cx + 58f, cy - 4f), fillPaint)
        strokePaint.color = Color.argb(a, 62, 50, 42)
        strokePaint.strokeWidth = 4f
        canvas.drawOval(RectF(cx - 105f, cy - 72f, cx + 112f, cy + 32f), strokePaint)

        // Head, curved horns, twitching ear, peaceful chewing snout
        strokePaint.color = Color.argb(a, 168, 134, 96)
        strokePaint.strokeWidth = 8f
        canvas.drawArc(RectF(cx - 148f, cy - 124f, cx - 94f, cy - 70f), 150f, 115f, false, strokePaint)
        canvas.drawArc(RectF(cx - 118f, cy - 124f, cx - 64f, cy - 70f), 275f, 115f, false, strokePaint)

        // Twitching ear
        fillPaint.color = Color.argb(a, 236, 224, 208)
        canvas.drawOval(RectF(cx - 102f, cy - 74f + earTwitch * 0.4f, cx - 64f, cy - 52f + earTwitch * 0.4f), fillPaint)

        // Face & rosy snout
        fillPaint.color = Color.argb(a, 245, 238, 226)
        canvas.drawOval(RectF(cx - 156f, cy - 86f, cx - 82f, cy - 12f + chew * 0.4f), fillPaint)
        fillPaint.color = Color.argb(a, 236, 178, 172)
        canvas.drawOval(RectF(cx - 160f, cy - 42f + chew, cx - 112f, cy - 12f + chew), fillPaint)
        // Calm blinking eye
        val cowBlink = (timeSec % 4.1f) > 3.92f
        if (cowBlink) {
            strokePaint.color = Color.argb(a, 34, 28, 24)
            strokePaint.strokeWidth = 3.5f
            canvas.drawLine(cx - 134f, cy - 58f, cx - 120f, cy - 58f, strokePaint)
        } else {
            fillPaint.color = Color.argb(a, 34, 28, 24)
            canvas.drawCircle(cx - 126f, cy - 58f, 5.5f, fillPaint)
        }
        canvas.restore()
    }

    // --- 2. Animated Village Dog (कुत्ता) ---
    private fun drawVillageDog(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val dx = 1665f
        val dy = 832f
        val wag = sin(timeSec * 9.5f) * 16f
        val pant = sin(timeSec * 6.0f) * 2.5f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(dx - 64f, dy + 32f, dx + 68f, dy + 54f), fillPaint)

        // Wagging curved tail
        strokePaint.color = Color.argb(a, 186, 128, 68)
        strokePaint.strokeWidth = 9f
        canvas.drawLine(dx + 44f, dy + 2f, dx + 74f + wag * 0.5f, dy - 26f + wag * 0.3f, strokePaint)

        // Sitting body & legs
        fillPaint.color = Color.argb(a, 204, 146, 82)
        canvas.drawOval(RectF(dx - 44f, dy - 38f, dx + 52f, dy + 36f), fillPaint)
        canvas.drawRoundRect(RectF(dx - 38f, dy - 6f, dx - 22f, dy + 42f), 6f, 6f, fillPaint)
        canvas.drawRoundRect(RectF(dx - 16f, dy - 4f, dx, dy + 42f), 6f, 6f, fillPaint)

        // Head + pointed alert ears
        canvas.drawCircle(dx - 34f, dy - 56f, 28f, fillPaint)
        val ear = Path().apply {
            moveTo(dx - 46f, dy - 78f)
            lineTo(dx - 34f, dy - 102f)
            lineTo(dx - 18f, dy - 78f)
            close()
        }
        fillPaint.color = Color.argb(a, 152, 98, 48)
        canvas.drawPath(ear, fillPaint)
        // Snout + nose + happy tongue
        fillPaint.color = Color.argb(a, 224, 174, 114)
        canvas.drawOval(RectF(dx - 70f, dy - 60f, dx - 38f, dy - 40f), fillPaint)
        fillPaint.color = Color.argb(a, 30, 26, 24)
        canvas.drawCircle(dx - 68f, dy - 52f, 5.5f, fillPaint)
        canvas.drawCircle(dx - 44f, dy - 62f, 4.2f, fillPaint)
        fillPaint.color = Color.argb(a, 236, 98, 112)
        canvas.drawOval(RectF(dx - 60f, dy - 42f, dx - 48f, dy - 30f + pant), fillPaint)
        canvas.restore()
    }

    // --- 3. Animated Flying Birds Flock ---
    private fun drawFlyingBirdsFlock(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        strokePaint.color = Color.argb(a, 42, 52, 68)
        strokePaint.strokeWidth = 4.5f
        for (i in 0 until 5) {
            val bx = ((timeSec * 92f + i * 74f) % 2100f) - 90f
            val by = 135f + (i % 3) * 34f + sin(timeSec * 2.5f + i) * 10f
            val wing = sin(timeSec * 9f + i * 1.1f) * 13f
            val bird = Path().apply {
                moveTo(bx - 22f, by + wing)
                quadTo(bx - 10f, by - 10f, bx, by)
                quadTo(bx + 10f, by - 10f, bx + 22f, by + wing)
            }
            canvas.drawPath(bird, strokePaint)
        }
    }

    // --- 4. Modular Swaying Peepal Tree (side framing) ---
    private fun drawPeepalTree(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val sway = sin(timeSec * 1.8f) * 8f
        val tx = 1765f
        val baseY = 850f
        fillPaint.color = Color.argb(a, 98, 66, 42)
        canvas.drawRect(tx - 38f, baseY - 430f, tx + 38f, baseY, fillPaint)
        fillPaint.color = Color.argb(a, 38, 102, 46)
        canvas.drawCircle(tx - 45f + sway, baseY - 460f, 165f, fillPaint)
        fillPaint.color = Color.argb(a, 54, 134, 58)
        canvas.drawCircle(tx + 30f + sway * 0.8f, baseY - 520f, 140f, fillPaint)
        canvas.drawCircle(tx - 115f + sway, baseY - 400f, 115f, fillPaint)
    }

    // --- 5. Modular Neem Tree (left-edge framing) ---
    private fun drawModularNeemTree(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val sway = sin(timeSec * 2.1f) * 7f
        val tx = 145f
        val baseY = 840f
        fillPaint.color = Color.argb(a, 92, 64, 44)
        canvas.drawRect(tx - 30f, baseY - 380f, tx + 30f, baseY, fillPaint)
        fillPaint.color = Color.argb(a, 46, 112, 52)
        canvas.drawCircle(tx + sway, baseY - 420f, 145f, fillPaint)
        fillPaint.color = Color.argb(a, 66, 146, 68)
        canvas.drawCircle(tx + 70f + sway, baseY - 375f, 105f, fillPaint)
    }

    // --- 6. Modular Banana Plant (केला) ---
    private fun drawBananaPlant(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val bx = 1720f
        val baseY = 860f
        val sway = sin(timeSec * 2.4f) * 10f
        fillPaint.color = Color.argb(a, 78, 124, 54)
        canvas.drawRoundRect(RectF(bx - 16f, baseY - 210f, bx + 16f, baseY), 8f, 8f, fillPaint)
        fillPaint.color = Color.argb(a, 82, 158, 66)
        for (angle in listOf(-48f, -20f, 22f, 52f)) {
            canvas.save()
            canvas.translate(bx, baseY - 190f)
            canvas.rotate(angle + sway * 0.35f)
            canvas.drawOval(RectF(-26f, -155f, 26f, 0f), fillPaint)
            canvas.restore()
        }
    }

    // --- 7. Mustard Field Edge Band ---
    private fun drawMustardForeground(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        fillPaint.color = Color.argb(a, 242, 201, 76)
        for (i in 0..16) {
            val fx = i * 125f + sin(timeSec * 2.4f + i) * 7f
            canvas.drawCircle(fx, 865f + (i % 2) * 14f, 16f, fillPaint)
        }
    }

    // --- 8. Rattling Diesel Generator (जनरेटर) ---
    private fun drawDieselGenerator(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val vib = sin(timeSec * 36f) * 2.2f
        val gx = 1660f
        val gy = 790f + vib
        canvas.save()
        fillPaint.color = Color.argb(a, 51, 65, 85)
        canvas.drawRect(gx - 95f, gy + 52f, gx + 95f, gy + 72f, fillPaint)
        fillPaint.color = Color.argb(a, 185, 28, 28)
        canvas.drawRoundRect(RectF(gx - 85f, gy - 58f, gx + 85f, gy + 54f), 10f, 10f, fillPaint)
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawCircle(gx - 38f, gy - 4f, 32f, fillPaint)
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawRect(gx + 18f, gy - 34f, gx + 68f, gy + 16f, fillPaint)
        // Exhaust pipe + puff
        fillPaint.color = Color.argb(a, 71, 85, 105)
        canvas.drawRect(gx + 54f, gy - 92f, gx + 70f, gy - 56f, fillPaint)
        val puffPhase = (timeSec * 2.2f) % 1f
        fillPaint.color = Color.argb(((1f - puffPhase) * a * 0.55f).toInt(), 203, 213, 225)
        canvas.drawCircle(gx + 62f + puffPhase * 28f, gy - 102f - puffPhase * 52f, 12f + puffPhase * 18f, fillPaint)
        canvas.restore()
    }

    // --- 9. Tilted Village Solar Panel Array ---
    private fun drawSolarPanelUnit(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val sx = 1640f
        val sy = 735f
        canvas.save()
        strokePaint.color = Color.argb(a, 100, 116, 139)
        strokePaint.strokeWidth = 10f
        canvas.drawLine(sx, sy + 20f, sx, sy + 125f, strokePaint)
        canvas.translate(sx, sy)
        canvas.rotate(-18f)
        fillPaint.color = Color.argb(a, 29, 78, 216)
        canvas.drawRoundRect(RectF(-105f, -55f, 105f, 45f), 8f, 8f, fillPaint)
        strokePaint.color = Color.argb(a, 191, 219, 254)
        strokePaint.strokeWidth = 3f
        for (gx in listOf(-52f, 0f, 52f)) {
            canvas.drawLine(gx, -55f, gx, 45f, strokePaint)
        }
        canvas.drawLine(-105f, -5f, 105f, -5f, strokePaint)
        // Animated sunlight glint
        val glint = 0.35f + 0.35f * sin(timeSec * 2.5f)
        fillPaint.color = Color.argb((glint * a * 0.45f).toInt(), 255, 255, 255)
        canvas.drawRect(-95f, -45f, 25f, -15f, fillPaint)
        canvas.restore()
    }

    // --- 10. High Side-Wall Wi-Fi Router ---
    private fun drawMountedWifiRouter(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        canvas.save()
        val rx = 1580f
        val ry = 250f

        strokePaint.color = Color.argb(a, 24, 28, 36)
        strokePaint.strokeWidth = 5f
        val cableSway = sin(timeSec * 2.2f) * 6f
        val cable = Path().apply {
            moveTo(rx + 36f, ry + 18f)
            quadTo(rx + 78f + cableSway, ry + 95f, rx + 58f, ry + 195f)
        }
        canvas.drawPath(cable, strokePaint)

        fillPaint.color = Color.argb(a, 100, 72, 48)
        canvas.drawRoundRect(RectF(rx - 82f, ry + 16f, rx + 82f, ry + 30f), 6f, 6f, fillPaint)

        strokePaint.color = Color.argb(a, 30, 36, 48)
        strokePaint.strokeWidth = 8f
        canvas.drawLine(rx - 44f, ry - 10f, rx - 58f, ry - 78f, strokePaint)
        canvas.drawLine(rx + 44f, ry - 10f, rx + 58f, ry - 78f, strokePaint)

        fillPaint.color = Color.argb(a, 241, 245, 249)
        canvas.drawRoundRect(RectF(rx - 66f, ry - 20f, rx + 66f, ry + 18f), 9f, 9f, fillPaint)
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawRoundRect(RectF(rx - 56f, ry - 5f, rx + 56f, ry + 11f), 5f, 5f, fillPaint)

        val blink1 = (sin(timeSec * 9f) > 0f)
        fillPaint.color = Color.argb(a, 34, 197, 94)
        canvas.drawCircle(rx - 36f, ry + 3f, 4.5f, fillPaint)
        fillPaint.color = Color.argb(if (blink1) a else (a / 3), 56, 189, 248)
        canvas.drawCircle(rx - 14f, ry + 3f, 4.5f, fillPaint)

        for (ring in 1..2) {
            val pulse = ((timeSec * 2.0f - ring * 0.3f) % 1f + 1f) % 1f
            val arcAlpha = ((1f - pulse) * a * 0.85f).toInt().coerceIn(0, 255)
            val rad = 32f + ring * 24f + pulse * 12f
            strokePaint.color = Color.argb(arcAlpha, 34, 211, 238)
            strokePaint.strokeWidth = 5f
            canvas.drawArc(
                RectF(rx - rad, ry - 62f - rad, rx + rad, ry - 62f + rad),
                215f,
                110f,
                false,
                strokePaint
            )
        }
        canvas.restore()
    }

    // --- 11. Overhead Electric Wires ---
    private fun drawOverheadElectricWires(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val sway1 = sin(timeSec * 1.9f) * 14f
        val sway2 = cos(timeSec * 1.5f) * 10f

        strokePaint.color = Color.argb(a, 24, 28, 36)
        strokePaint.strokeWidth = 5f
        val wire1 = Path().apply {
            moveTo(-20f, 64f)
            quadTo(960f, 152f + sway1, 1940f, 70f)
        }
        canvas.drawPath(wire1, strokePaint)

        strokePaint.color = Color.argb((a * 0.85f).toInt(), 38, 44, 58)
        strokePaint.strokeWidth = 3.8f
        val wire2 = Path().apply {
            moveTo(-20f, 104f)
            quadTo(920f, 204f + sway2, 1940f, 110f)
        }
        canvas.drawPath(wire2, strokePaint)
    }

    // --- 12. Roof / Branch Monkey (बंदर) ---
    private fun drawMonkeyOnBranch(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val mx = 1580f
        val my = 264f + sin(timeSec * 2.6f) * 4f

        canvas.save()
        strokePaint.color = Color.argb(a, 92, 60, 34)
        strokePaint.strokeWidth = 20f
        canvas.drawLine(1940f, 312f, 1440f, 294f, strokePaint)

        val tailSway = sin(timeSec * 3.4f) * 18f
        strokePaint.color = Color.argb(a, 146, 98, 56)
        strokePaint.strokeWidth = 10f
        val tail = Path().apply {
            moveTo(mx + 34f, my + 8f)
            cubicTo(mx + 86f, my + 38f, mx + 82f + tailSway, my + 102f, mx + 40f + tailSway, my + 108f)
        }
        canvas.drawPath(tail, strokePaint)

        fillPaint.color = Color.argb(a, 152, 102, 58)
        canvas.drawOval(RectF(mx - 38f, my - 42f, mx + 38f, my + 30f), fillPaint)
        fillPaint.color = Color.argb(a, 214, 174, 132)
        canvas.drawOval(RectF(mx - 22f, my - 24f, mx + 22f, my + 22f), fillPaint)

        fillPaint.color = Color.argb(a, 152, 102, 58)
        canvas.drawCircle(mx - 30f, my - 62f, 12f, fillPaint)
        canvas.drawCircle(mx + 30f, my - 62f, 12f, fillPaint)
        canvas.drawCircle(mx, my - 62f, 29f, fillPaint)
        fillPaint.color = Color.argb(a, 224, 108, 92)
        canvas.drawOval(RectF(mx - 21f, my - 76f, mx + 21f, my - 42f), fillPaint)

        fillPaint.color = Color.argb(a, 24, 24, 30)
        canvas.drawCircle(mx - 9f, my - 64f, 4f, fillPaint)
        canvas.drawCircle(mx + 9f, my - 64f, 4f, fillPaint)
        canvas.restore()
    }

    // --- 13. Side-Wall Touchscreen Feedback Kiosk ---
    private fun drawTouchscreenFeedbackKiosk(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val kx = 1600f
        val ky = 440f

        canvas.save()
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawRoundRect(RectF(kx - 115f, ky - 82f, kx + 115f, ky + 82f), 16f, 16f, fillPaint)
        fillPaint.color = Color.argb(a, 14, 116, 144)
        canvas.drawRoundRect(RectF(kx - 100f, ky - 66f, kx + 100f, ky + 66f), 10f, 10f, fillPaint)

        labelPaint.color = Color.argb(a, 240, 249, 255)
        labelPaint.textSize = 18f
        canvas.drawText("FEEDBACK", kx, ky - 34f, labelPaint)

        val btnColors = intArrayOf(
            Color.argb(a, 34, 197, 94),
            Color.argb(a, 250, 204, 21),
            Color.argb(a, 239, 68, 68)
        )
        for (i in 0 until 3) {
            val bx = kx - 60f + i * 60f
            val by = ky + 18f
            fillPaint.color = btnColors[i]
            canvas.drawCircle(bx, by, 21f, fillPaint)
        }
        canvas.restore()
    }

    // --- 14. Side-Edge Village Buffalo (भैंस) ---
    private fun drawVillageBuffalo(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val bx = 1710f
        val by = 785f
        val chew = sin(timeSec * 4.2f) * 3.5f
        val tailSwish = sin(timeSec * 3.1f) * 22f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.35f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(bx - 120f, by + 68f, bx + 120f, by + 98f), fillPaint)

        strokePaint.color = Color.argb(a, 34, 38, 46)
        strokePaint.strokeWidth = 6f
        canvas.drawLine(bx + 96f, by - 32f, bx + 120f + tailSwish, by + 32f, strokePaint)

        fillPaint.color = Color.argb(a, 38, 42, 50)
        listOf(-70f, -38f, 38f, 72f).forEach { lx ->
            canvas.drawRoundRect(RectF(bx + lx - 11f, by + 6f, bx + lx + 11f, by + 84f), 6f, 6f, fillPaint)
        }
        fillPaint.color = Color.argb(a, 46, 52, 62)
        canvas.drawOval(RectF(bx - 102f, by - 76f, bx + 104f, by + 32f), fillPaint)

        strokePaint.color = Color.argb(a, 28, 30, 36)
        strokePaint.strokeWidth = 10f
        canvas.drawArc(RectF(bx - 150f, by - 128f, bx - 84f, by - 64f), 140f, 130f, false, strokePaint)
        canvas.drawArc(RectF(bx - 120f, by - 128f, bx - 54f, by - 64f), 270f, 130f, false, strokePaint)

        fillPaint.color = Color.argb(a, 36, 40, 48)
        canvas.drawOval(RectF(bx - 148f, by - 86f, bx - 78f, by - 16f + chew * 0.5f), fillPaint)
        fillPaint.color = Color.argb(a, 78, 84, 96)
        canvas.drawOval(RectF(bx - 150f, by - 42f + chew, bx - 108f, by - 16f + chew), fillPaint)
        canvas.restore()
    }

    // --- 15. Village Goat (बकरी) ---
    private fun drawVillageGoat(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val gx = 1665f
        val gy = 815f
        val earFlick = sin(timeSec * 6.2f) * 8f
        val chew = sin(timeSec * 5f) * 2.5f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.25f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(gx - 78f, gy + 44f, gx + 78f, gy + 66f), fillPaint)

        // Slim legs
        fillPaint.color = Color.argb(a, 226, 220, 206)
        for (lx in listOf(-44f, -22f, 22f, 44f)) {
            canvas.drawRoundRect(RectF(gx + lx - 6f, gy + 4f, gx + lx + 6f, gy + 56f), 4f, 4f, fillPaint)
        }
        // Body + brown saddle patch + cute upright tail
        fillPaint.color = Color.argb(a, 240, 234, 222)
        canvas.drawOval(RectF(gx - 62f, gy - 42f, gx + 64f, gy + 20f), fillPaint)
        fillPaint.color = Color.argb(a, 146, 98, 56)
        canvas.drawOval(RectF(gx - 22f, gy - 40f, gx + 24f, gy - 2f), fillPaint)
        canvas.drawRoundRect(RectF(gx + 54f, gy - 48f, gx + 68f, gy - 20f), 6f, 6f, fillPaint)

        // Neck, head, horns, floppy ear & beard goatee
        fillPaint.color = Color.argb(a, 240, 234, 222)
        canvas.drawOval(RectF(gx - 94f, gy - 78f, gx - 42f, gy - 36f + chew), fillPaint)
        strokePaint.color = Color.argb(a, 120, 96, 72)
        strokePaint.strokeWidth = 5f
        canvas.drawLine(gx - 62f, gy - 76f, gx - 50f, gy - 100f, strokePaint)
        canvas.drawLine(gx - 74f, gy - 76f, gx - 66f, gy - 100f, strokePaint)
        fillPaint.color = Color.argb(a, 168, 120, 78)
        canvas.drawOval(RectF(gx - 64f, gy - 64f + earFlick * 0.3f, gx - 40f, gy - 46f + earFlick * 0.3f), fillPaint)
        // Little beard
        val beard = Path().apply {
            moveTo(gx - 84f, gy - 40f + chew)
            lineTo(gx - 74f, gy - 18f + chew)
            lineTo(gx - 68f, gy - 40f + chew)
            close()
        }
        fillPaint.color = Color.argb(a, 214, 206, 192)
        canvas.drawPath(beard, fillPaint)
        fillPaint.color = Color.argb(a, 30, 30, 36)
        canvas.drawCircle(gx - 74f, gy - 62f, 4f, fillPaint)
        canvas.restore()
    }

    // --- 16. Crow Flock (कौवे) ---
    private fun drawCrowFlock(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        for (i in 0 until 6) {
            val cx = ((timeSec * 125f + i * 165f) % 2180f) - 120f
            val cy = 120f + (i % 3) * 42f + sin(timeSec * 3.1f + i) * 14f
            val flap = sin(timeSec * 11f + i * 1.4f) * 18f
            fillPaint.color = Color.argb(a, 24, 28, 38)
            canvas.drawOval(RectF(cx - 14f, cy - 7f, cx + 14f, cy + 7f), fillPaint)
            strokePaint.color = Color.argb(a, 15, 23, 42)
            strokePaint.strokeWidth = 6f
            val wing = Path().apply {
                moveTo(cx - 28f, cy + flap)
                quadTo(cx - 10f, cy - 12f, cx, cy)
                quadTo(cx + 10f, cy - 12f, cx + 28f, cy + flap)
            }
            canvas.drawPath(wing, strokePaint)
            fillPaint.color = Color.argb(a, 100, 116, 139)
            canvas.drawCircle(cx + 15f, cy - 2f, 3.5f, fillPaint)
        }
    }

    // --- 17. Village Tractor (Mahindra-Style Red Tractor) ---
    private fun drawVillageTractor(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val vib = sin(timeSec * 32f) * 2f
        val tx = 1665f
        val ty = 785f + vib

        canvas.save()
        fillPaint.color = Color.argb((a * 0.3f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(tx - 165f, ty + 78f, tx + 165f, ty + 110f), fillPaint)

        // Canopy posts & blue sun canopy
        strokePaint.color = Color.argb(a, 51, 65, 85)
        strokePaint.strokeWidth = 6f
        canvas.drawLine(tx + 35f, ty - 70f, tx + 35f, ty - 190f, strokePaint)
        canvas.drawLine(tx + 120f, ty - 70f, tx + 120f, ty - 190f, strokePaint)
        fillPaint.color = Color.argb(a, 29, 78, 216)
        canvas.drawRoundRect(RectF(tx - 10f, ty - 205f, tx + 145f, ty - 180f), 10f, 10f, fillPaint)

        // Red tractor engine hood & mudguard
        fillPaint.color = Color.argb(a, 192, 57, 43)
        canvas.drawRoundRect(RectF(tx - 140f, ty - 78f, tx + 30f, ty + 16f), 14f, 14f, fillPaint)
        canvas.drawRoundRect(RectF(tx + 10f, ty - 65f, tx + 135f, ty + 15f), 16f, 16f, fillPaint)
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawRect(tx - 125f, ty - 44f, tx + 20f, ty - 30f, fillPaint)

        // Exhaust chimney + puff
        fillPaint.color = Color.argb(a, 51, 65, 85)
        canvas.drawRect(tx - 95f, ty - 145f, tx - 80f, ty - 75f, fillPaint)
        val puff = (timeSec * 1.8f) % 1f
        fillPaint.color = Color.argb(((1f - puff) * a * 0.5f).toInt(), 203, 213, 225)
        canvas.drawCircle(tx - 88f - puff * 24f, ty - 154f - puff * 48f, 11f + puff * 18f, fillPaint)

        // Big rear tire + smaller front tire
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawCircle(tx + 75f, ty + 28f, 70f, fillPaint)
        canvas.drawCircle(tx - 105f, ty + 52f, 44f, fillPaint)
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawCircle(tx + 75f, ty + 28f, 30f, fillPaint)
        canvas.drawCircle(tx - 105f, ty + 52f, 18f, fillPaint)
        canvas.restore()
    }

    // --- 18. Bolero SUV Jeep ---
    private fun drawBoleroJeep(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val bounce = sin(timeSec * 22f) * 1.6f
        val jx = 1650f
        val jy = 785f + bounce

        canvas.save()
        fillPaint.color = Color.argb((a * 0.3f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(jx - 185f, jy + 76f, jx + 185f, jy + 106f), fillPaint)

        // Crisp white SUV body
        fillPaint.color = Color.argb(a, 241, 245, 249)
        canvas.drawRoundRect(RectF(jx - 175f, jy - 55f, jx + 170f, jy + 55f), 14f, 14f, fillPaint)
        canvas.drawRoundRect(RectF(jx - 95f, jy - 135f, jx + 150f, jy - 45f), 16f, 16f, fillPaint)
        strokePaint.color = Color.argb(a, 71, 85, 105)
        strokePaint.strokeWidth = 4f
        canvas.drawRoundRect(RectF(jx - 175f, jy - 55f, jx + 170f, jy + 55f), 14f, 14f, strokePaint)

        // Windows + Amber Beacon Roof Light
        fillPaint.color = Color.argb(a, 56, 189, 248)
        canvas.drawRoundRect(RectF(jx - 80f, jy - 120f, jx + 25f, jy - 62f), 8f, 8f, fillPaint)
        canvas.drawRoundRect(RectF(jx + 40f, jy - 120f, jx + 132f, jy - 62f), 8f, 8f, fillPaint)
        val beaconPulse = sin(timeSec * 8f) > 0f
        fillPaint.color = Color.argb(a, if (beaconPulse) 245 else 180, if (beaconPulse) 158 else 83, 11)
        canvas.drawRoundRect(RectF(jx + 5f, jy - 155f, jx + 42f, jy - 135f), 6f, 6f, fillPaint)

        // Glowing Headlight + Wheels
        fillPaint.color = Color.argb(a, 254, 240, 138)
        canvas.drawRoundRect(RectF(jx - 176f, jy - 25f, jx - 154f, jy + 8f), 6f, 6f, fillPaint)
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawCircle(jx - 102f, jy + 54f, 44f, fillPaint)
        canvas.drawCircle(jx + 102f, jy + 54f, 44f, fillPaint)
        fillPaint.color = Color.argb(a, 148, 163, 184)
        canvas.drawCircle(jx - 102f, jy + 54f, 20f, fillPaint)
        canvas.drawCircle(jx + 102f, jy + 54f, 20f, fillPaint)
        canvas.restore()
    }

    // --- 19. Auto Rickshaw ---
    private fun drawAutoRickshaw(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val idle = sin(timeSec * 28f) * 2.2f
        val ax = 1665f
        val ay = 795f + idle

        canvas.save()
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(ax - 135f, ay + 66f, ax + 135f, ay + 94f), fillPaint)

        // Yellow canvas canopy top + green body lower
        fillPaint.color = Color.argb(a, 250, 204, 21)
        canvas.drawRoundRect(RectF(ax - 105f, ay - 135f, ax + 105f, ay - 35f), 26f, 26f, fillPaint)
        fillPaint.color = Color.argb(a, 22, 163, 74)
        canvas.drawRoundRect(RectF(ax - 122f, ay - 45f, ax + 115f, ay + 48f), 18f, 18f, fillPaint)
        // Windshield
        fillPaint.color = Color.argb(a, 125, 211, 252)
        canvas.drawRoundRect(RectF(ax - 92f, ay - 115f, ax - 30f, ay - 52f), 8f, 8f, fillPaint)
        // Round headlight
        fillPaint.color = Color.argb(a, 254, 249, 195)
        canvas.drawCircle(ax - 122f, ay - 12f, 14f, fillPaint)
        // Wheels
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawCircle(ax - 75f, ay + 48f, 34f, fillPaint)
        canvas.drawCircle(ax + 72f, ay + 48f, 34f, fillPaint)
        fillPaint.color = Color.argb(a, 203, 213, 225)
        canvas.drawCircle(ax - 75f, ay + 48f, 14f, fillPaint)
        canvas.drawCircle(ax + 72f, ay + 48f, 14f, fillPaint)
        canvas.restore()
    }

    // --- 20. Desi Bicycle ---
    private fun drawDesiBicycle(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val bx = 1665f
        val by = 820f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.25f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(bx - 120f, by + 46f, bx + 120f, by + 68f), fillPaint)

        strokePaint.color = Color.argb(a, 30, 41, 59)
        strokePaint.strokeWidth = 7f
        canvas.drawCircle(bx - 75f, by + 8f, 44f, strokePaint)
        canvas.drawCircle(bx + 75f, by + 8f, 44f, strokePaint)
        strokePaint.color = Color.argb(a, 15, 23, 42)
        strokePaint.strokeWidth = 6.5f
        canvas.drawLine(bx - 75f, by + 8f, bx - 10f, by - 45f, strokePaint)
        canvas.drawLine(bx - 10f, by - 45f, bx + 60f, by - 48f, strokePaint)
        canvas.drawLine(bx + 75f, by + 8f, bx + 54f, by - 72f, strokePaint)
        canvas.drawLine(bx - 10f, by - 45f, bx - 15f, by - 68f, strokePaint)
        // Saddle + Handlebar + Front Wire Basket
        fillPaint.color = Color.argb(a, 120, 53, 15)
        canvas.drawRoundRect(RectF(bx - 34f, by - 76f, bx + 6f, by - 62f), 6f, 6f, fillPaint)
        strokePaint.color = Color.argb(a, 148, 163, 184)
        strokePaint.strokeWidth = 4f
        canvas.drawRect(bx + 68f, by - 68f, bx + 105f, by - 36f, strokePaint)
        // Ringing bell pulse
        val bellPulse = sin(timeSec * 7f) > 0.7f
        if (bellPulse) {
            strokePaint.color = Color.argb(a, 245, 158, 11)
            strokePaint.strokeWidth = 3f
            canvas.drawCircle(bx + 54f, by - 78f, 16f, strokePaint)
        }
        canvas.restore()
    }

    // --- 21. Cast-Iron Village Handpump ---
    private fun drawVillageHandpump(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val hx = 1690f
        val hy = 880f
        val pumpAngle = sin(timeSec * 4.5f) * 18f

        canvas.save()
        // Concrete base apron
        fillPaint.color = Color.argb(a, 148, 163, 184)
        canvas.drawRoundRect(RectF(hx - 65f, hy - 20f, hx + 65f, hy + 10f), 8f, 8f, fillPaint)
        // Cast-iron pump body & spout
        fillPaint.color = Color.argb(a, 51, 65, 85)
        canvas.drawRect(hx - 18f, hy - 185f, hx + 18f, hy - 16f, fillPaint)
        canvas.drawRect(hx - 54f, hy - 158f, hx - 14f, hy - 138f, fillPaint)
        fillPaint.color = Color.argb(a, 22, 163, 74)
        canvas.drawRoundRect(RectF(hx - 24f, hy - 205f, hx + 24f, hy - 180f), 6f, 6f, fillPaint)
        // Oscillating handle
        strokePaint.color = Color.argb(a, 30, 41, 59)
        strokePaint.strokeWidth = 9f
        canvas.drawLine(hx + 14f, hy - 180f, hx + 78f, hy - 208f + pumpAngle, strokePaint)
        // Water droplets splash
        val drop = (timeSec * 2.5f) % 1f
        fillPaint.color = Color.argb(((1f - drop) * a).toInt(), 56, 189, 248)
        canvas.drawCircle(hx - 52f, hy - 128f + drop * 105f, 8f, fillPaint)
        canvas.restore()
    }

    // --- 22. Overhead Water Tank (Paani Ki Tanki) ---
    private fun drawOverheadWaterTank(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val tx = 1715f
        val baseY = 820f

        canvas.save()
        // Concrete support columns & cross braces
        strokePaint.color = Color.argb(a, 148, 163, 184)
        strokePaint.strokeWidth = 14f
        canvas.drawLine(tx - 65f, 365f, tx - 85f, baseY, strokePaint)
        canvas.drawLine(tx + 65f, 365f, tx + 85f, baseY, strokePaint)
        strokePaint.strokeWidth = 8f
        canvas.drawLine(tx - 72f, 520f, tx + 72f, 520f, strokePaint)
        canvas.drawLine(tx - 78f, 670f, tx + 78f, 670f, strokePaint)

        // Elevated Circular Water Tank Reservoir
        fillPaint.color = Color.argb(a, 226, 232, 240)
        canvas.drawRoundRect(RectF(tx - 120f, 185f, tx + 120f, 370f), 28f, 28f, fillPaint)
        fillPaint.color = Color.argb(a, 2, 132, 199)
        canvas.drawRect(tx - 120f, 245f, tx + 120f, 295f, fillPaint)
        labelPaint.color = Color.argb(a, 255, 255, 255)
        labelPaint.textSize = 20f
        canvas.drawText("GRAM JAL", tx, 277f, labelPaint)
        canvas.restore()
    }

    // --- 23. Sparking Electricity Transformer ---
    private fun drawTransformerSparks(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val px = 1710f
        val baseY = 850f

        canvas.save()
        // Double H-pole & transformer drum
        fillPaint.color = Color.argb(a, 100, 116, 139)
        canvas.drawRect(px - 58f, 230f, px - 40f, baseY, fillPaint)
        canvas.drawRect(px + 40f, 230f, px + 58f, baseY, fillPaint)
        fillPaint.color = Color.argb(a, 51, 65, 85)
        canvas.drawRoundRect(RectF(px - 68f, 320f, px + 68f, 435f), 10f, 10f, fillPaint)
        fillPaint.color = Color.argb(a, 239, 68, 68)
        canvas.drawRect(px - 42f, 355f, px + 42f, 395f, fillPaint)

        // Comic crackling electric sparks!
        val flash = sin(timeSec * 22f) > -0.1f
        if (flash) {
            strokePaint.color = Color.argb(a, 56, 189, 248)
            strokePaint.strokeWidth = 6f
            val jitter = sin(timeSec * 40f) * 16f
            val bolt = Path().apply {
                moveTo(px - 35f, 315f)
                lineTo(px - 65f + jitter, 275f)
                lineTo(px - 40f, 260f)
                lineTo(px - 75f - jitter, 225f)
            }
            canvas.drawPath(bolt, strokePaint)
            fillPaint.color = Color.argb(a, 250, 204, 21)
            canvas.drawCircle(px - 48f, 290f, 12f, fillPaint)
        }
        canvas.restore()
    }

    // --- 24. Woven Charpai (खटिया) ---
    private fun drawWovenCharpai(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val cx = 1650f
        val cy = 835f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(cx - 150f, cy + 32f, cx + 150f, cy + 62f), fillPaint)
        fillPaint.color = Color.argb(a, 141, 91, 76)
        canvas.drawRoundRect(RectF(cx - 140f, cy - 32f, cx + 140f, cy - 10f), 6f, 6f, fillPaint)
        canvas.drawRect(cx - 125f, cy - 12f, cx - 105f, cy + 48f, fillPaint)
        canvas.drawRect(cx + 105f, cy - 12f, cx + 125f, cy + 48f, fillPaint)
        strokePaint.color = Color.argb(a, 212, 163, 115)
        strokePaint.strokeWidth = 4.5f
        for (x in -120..120 step 22) {
            canvas.drawLine(cx + x, cy - 32f, cx + x + 10f, cy - 10f, strokePaint)
        }
        canvas.restore()
    }

    // --- 25. Fluttering Election Banner (चुनाव बैनर) ---
    private fun drawElectionBanner(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val bx = 960f
        val by = 148f
        val wave = sin(timeSec * 3.5f) * 9f

        canvas.save()
        strokePaint.color = Color.argb(a, 100, 116, 139)
        strokePaint.strokeWidth = 4f
        canvas.drawLine(bx - 390f, by - 35f, bx - 440f, by - 95f, strokePaint)
        canvas.drawLine(bx + 390f, by - 35f, bx + 440f, by - 95f, strokePaint)

        val banner = Path().apply {
            moveTo(bx - 390f, by - 42f)
            quadTo(bx, by - 42f + wave, bx + 390f, by - 42f)
            lineTo(bx + 390f, by + 48f)
            quadTo(bx, by + 48f + wave, bx - 390f, by + 48f)
            close()
        }
        fillPaint.color = Color.argb(a, 220, 38, 38)
        canvas.drawPath(banner, fillPaint)
        strokePaint.color = Color.argb(a, 250, 204, 21)
        strokePaint.strokeWidth = 5f
        canvas.drawPath(banner, strokePaint)

        labelPaint.color = Color.argb(a, 255, 251, 235)
        labelPaint.textSize = 30f
        canvas.drawText("VOTE FOR VIKAS • GRAM CHUNAAV", bx, by + 12f + wave * 0.5f, labelPaint)
        canvas.restore()
    }

    // --- 26. Loudspeaker Pole (प्रचार माइक खंभा) ---
    private fun drawLoudspeakerPole(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val px = 1755f
        val baseY = 850f

        canvas.save()
        fillPaint.color = Color.argb(a, 71, 85, 105)
        canvas.drawRect(px - 10f, 220f, px + 10f, baseY, fillPaint)
        // Left & Right announcement horn cones at top
        fillPaint.color = Color.argb(a, 241, 245, 249)
        val leftHorn = Path().apply {
            moveTo(px - 10f, 255f)
            lineTo(px - 85f, 220f)
            lineTo(px - 85f, 295f)
            close()
        }
        val rightHorn = Path().apply {
            moveTo(px + 10f, 255f)
            lineTo(px + 85f, 220f)
            lineTo(px + 85f, 295f)
            close()
        }
        canvas.drawPath(leftHorn, fillPaint)
        canvas.drawPath(rightHorn, fillPaint)
        // Animated sound wave arcs
        val pulse = ((timeSec * 2.4f) % 1f)
        val waveAlpha = ((1f - pulse) * a).toInt().coerceIn(0, 255)
        strokePaint.color = Color.argb(waveAlpha, 250, 204, 21)
        strokePaint.strokeWidth = 5f
        val r = 24f + pulse * 55f
        canvas.drawArc(RectF(px - 85f - r, 257f - r, px - 85f + r, 257f + r), 125f, 110f, false, strokePaint)
        canvas.restore()
    }

    // --- 27. VIP Revolving / Red-Cushioned Panchayat Chair ---
    private fun drawVipChair(canvas: Canvas, alpha: Float, speakerXNorm: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val cx = if (speakerXNorm < 0.5f) 340f else 1580f
        val baseY = 890f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(cx - 88f, baseY - 12f, cx + 88f, baseY + 14f), fillPaint)

        // Chrome base & legs
        fillPaint.color = Color.argb(a, 71, 85, 105)
        canvas.drawRoundRect(RectF(cx - 12f, baseY - 115f, cx + 12f, baseY - 22f), 4f, 4f, fillPaint)
        strokePaint.color = Color.argb(a, 51, 65, 85)
        strokePaint.strokeWidth = 9f
        canvas.drawLine(cx - 64f, baseY, cx, baseY - 26f, strokePaint)
        canvas.drawLine(cx + 64f, baseY, cx, baseY - 26f, strokePaint)

        // Plush Crimson Velvet Seat & High Backrest + Gold Trim
        fillPaint.color = Color.argb(a, 153, 27, 27)
        canvas.drawRoundRect(RectF(cx - 66f, baseY - 275f, cx + 66f, baseY - 122f), 22f, 22f, fillPaint)
        fillPaint.color = Color.argb(a, 220, 38, 38)
        canvas.drawRoundRect(RectF(cx - 54f, baseY - 263f, cx + 54f, baseY - 136f), 16f, 16f, fillPaint)
        strokePaint.color = Color.argb(a, 245, 158, 11)
        strokePaint.strokeWidth = 4f
        canvas.drawRoundRect(RectF(cx - 66f, baseY - 275f, cx + 66f, baseY - 122f), 22f, 22f, strokePaint)

        // Seat Cushion + Armrests
        fillPaint.color = Color.argb(a, 185, 28, 28)
        canvas.drawRoundRect(RectF(cx - 78f, baseY - 134f, cx + 78f, baseY - 96f), 14f, 14f, fillPaint)
        fillPaint.color = Color.argb(a, 120, 53, 15)
        canvas.drawRoundRect(RectF(cx - 84f, baseY - 178f, cx - 60f, baseY - 122f), 8f, 8f, fillPaint)
        canvas.drawRoundRect(RectF(cx + 60f, baseY - 178f, cx + 84f, baseY - 122f), 8f, 8f, fillPaint)
        canvas.restore()
    }

    // --- 28. Broken Snapped VIP Chair with Splinters & Comic Impact Lines ---
    private fun drawBrokenChair(canvas: Canvas, alpha: Float, timeSec: Float, speakerXNorm: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val cx = if (speakerXNorm < 0.5f) 340f else 1580f
        val baseY = 890f
        val wobble = sin(timeSec * 3.8f) * 2.5f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.30f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(cx - 110f, baseY - 14f, cx + 110f, baseY + 14f), fillPaint)

        canvas.save()
        canvas.translate(cx, baseY - 60f)
        canvas.rotate(24f + wobble)
        // Tilted broken wooden/plastic chair back & seat
        fillPaint.color = Color.argb(a, 185, 28, 28)
        canvas.drawRoundRect(RectF(-56f, -155f, 56f, -20f), 14f, 14f, fillPaint)
        canvas.drawRoundRect(RectF(-66f, -28f, 66f, 6f), 10f, 10f, fillPaint)
        // Intact rear leg & snapped front leg
        fillPaint.color = Color.argb(a, 120, 53, 15)
        canvas.drawRect(-52f, 4f, -36f, 68f, fillPaint)
        canvas.drawRect(34f, 4f, 50f, 34f, fillPaint)
        canvas.restore()

        // Snapped detached leg & wood splinters on ground
        fillPaint.color = Color.argb(a, 146, 64, 14)
        canvas.save()
        canvas.translate(cx + 68f, baseY - 10f)
        canvas.rotate(-52f)
        canvas.drawRoundRect(RectF(-28f, -7f, 28f, 7f), 3f, 3f, fillPaint)
        canvas.restore()

        // Comic shock burst lines
        strokePaint.color = Color.argb(a, 245, 158, 11)
        strokePaint.strokeWidth = 4.5f
        canvas.drawLine(cx - 96f, baseY - 115f, cx - 122f, baseY - 135f, strokePaint)
        canvas.drawLine(cx + 92f, baseY - 95f, cx + 124f, baseY - 112f, strokePaint)
        canvas.drawLine(cx + 76f, baseY - 145f, cx + 102f, baseY - 170f, strokePaint)
        canvas.restore()
    }

    // --- 29. Wooden Panchayat Office Desk (with Green Cloth, Inkpot & Nameplate) ---
    private fun drawOfficeDesk(canvas: Canvas, alpha: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val cx = 960f
        val baseY = 890f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(cx - 210f, baseY - 12f, cx + 210f, baseY + 14f), fillPaint)

        // Solid Rosewood Desk Pedestals & Modesty Panel
        fillPaint.color = Color.argb(a, 120, 62, 26)
        canvas.drawRoundRect(RectF(cx - 185f, baseY - 148f, cx + 185f, baseY), 10f, 10f, fillPaint)
        fillPaint.color = Color.argb(a, 92, 46, 18)
        canvas.drawRect(cx - 88f, baseY - 125f, cx + 88f, baseY - 12f, fillPaint)

        // Drawer handles
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawRoundRect(RectF(cx - 152f, baseY - 112f, cx - 122f, baseY - 102f), 4f, 4f, fillPaint)
        canvas.drawRoundRect(RectF(cx + 122f, baseY - 112f, cx + 152f, baseY - 102f), 4f, 4f, fillPaint)

        // Beveled Desktop Slab + Iconic Sarkari Green Baize Cloth
        fillPaint.color = Color.argb(a, 168, 98, 46)
        canvas.drawRoundRect(RectF(cx - 205f, baseY - 168f, cx + 205f, baseY - 144f), 8f, 8f, fillPaint)
        fillPaint.color = Color.argb(a, 22, 163, 74)
        canvas.drawRoundRect(RectF(cx - 125f, baseY - 166f, cx + 125f, baseY - 118f), 8f, 8f, fillPaint)

        // Brass Nameplate + Inkpot & Pen Stand
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawRoundRect(RectF(cx - 64f, baseY - 142f, cx + 64f, baseY - 110f), 6f, 6f, fillPaint)
        strokePaint.color = Color.argb(a, 250, 204, 21)
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(RectF(cx - 64f, baseY - 142f, cx + 64f, baseY - 110f), 6f, 6f, strokePaint)
        labelPaint.color = Color.argb(a, 250, 204, 21)
        labelPaint.textSize = 18f
        canvas.drawText("PANCHAYAT", cx, baseY - 120f, labelPaint)

        fillPaint.color = Color.argb(a, 30, 58, 138)
        canvas.drawRoundRect(RectF(cx + 132f, baseY - 190f, cx + 158f, baseY - 166f), 5f, 5f, fillPaint)
        strokePaint.color = Color.argb(a, 250, 204, 21)
        strokePaint.strokeWidth = 4f
        canvas.drawLine(cx + 145f, baseY - 188f, cx + 162f, baseY - 218f, strokePaint)
        canvas.restore()
    }

    // --- 30. Digital Biometric Thumb-Scanner Machine (Green/Flashing Red Error LED) ---
    private fun drawBiometricMachine(
        canvas: Canvas,
        alpha: Float,
        timeSec: Float,
        hasBiometricError: Boolean
    ) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val bx = 690f
        val baseY = 890f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(bx - 56f, baseY - 10f, bx + 56f, baseY + 12f), fillPaint)

        // Metal stand pole & base
        fillPaint.color = Color.argb(a, 51, 65, 85)
        canvas.drawRoundRect(RectF(bx - 42f, baseY - 18f, bx + 42f, baseY), 6f, 6f, fillPaint)
        fillPaint.color = Color.argb(a, 100, 116, 139)
        canvas.drawRect(bx - 10f, baseY - 155f, bx + 10f, baseY - 16f, fillPaint)

        // Compact Biometric Terminal Housing
        fillPaint.color = Color.argb(a, 30, 41, 59)
        canvas.drawRoundRect(RectF(bx - 52f, baseY - 252f, bx + 52f, baseY - 148f), 12f, 12f, fillPaint)
        strokePaint.color = Color.argb(a, 148, 163, 184)
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(bx - 52f, baseY - 252f, bx + 52f, baseY - 148f), 12f, 12f, strokePaint)

        // Glowing LCD Display + Optical Thumb Pad
        val errBlink = sin(timeSec * 12f) > 0f
        fillPaint.color = if (hasBiometricError) {
            Color.argb(a, if (errBlink) 220 else 127, 29, 29)
        } else {
            Color.argb(a, 14, 165, 233)
        }
        canvas.drawRoundRect(RectF(bx - 40f, baseY - 240f, bx + 40f, baseY - 196f), 6f, 6f, fillPaint)
        labelPaint.color = Color.argb(a, 255, 255, 255)
        labelPaint.textSize = 15f
        canvas.drawText(if (hasBiometricError) "ERR!" else "SCAN", bx, baseY - 213f, labelPaint)

        // Thumb scanner optical glass
        fillPaint.color = if (hasBiometricError) Color.argb(a, 248, 113, 113) else Color.argb(a, 56, 189, 248)
        canvas.drawOval(RectF(bx - 22f, baseY - 188f, bx + 22f, baseY - 158f), fillPaint)

        // Bright Status LED (Green = granted, Flashing Red = biometric_error)
        if (hasBiometricError) {
            if (errBlink) {
                fillPaint.color = Color.argb((a * 0.42f).toInt(), 239, 68, 68)
                canvas.drawCircle(bx + 34f, baseY - 166f, 13f, fillPaint)
                fillPaint.color = Color.argb(a, 239, 68, 68)
                canvas.drawCircle(bx + 34f, baseY - 166f, 6f, fillPaint)
            }
        } else {
            fillPaint.color = Color.argb((a * 0.35f).toInt(), 34, 197, 94)
            canvas.drawCircle(bx + 34f, baseY - 166f, 12f, fillPaint)
            fillPaint.color = Color.argb(a, 34, 197, 94)
            canvas.drawCircle(bx + 34f, baseY - 166f, 5.5f, fillPaint)
        }
        canvas.restore()
    }

    // --- 31. Steaming Aluminum Village Tea Kettle & Glass Cups on Tray ---
    private fun drawTeaKettle(canvas: Canvas, alpha: Float, timeSec: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val kx = 1320f
        val baseY = 890f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.25f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(kx - 82f, baseY - 10f, kx + 82f, baseY + 12f), fillPaint)

        // Small wooden stool / tray stand
        fillPaint.color = Color.argb(a, 146, 84, 42)
        canvas.drawRoundRect(RectF(kx - 74f, baseY - 76f, kx + 74f, baseY - 62f), 6f, 6f, fillPaint)
        canvas.drawRect(kx - 58f, baseY - 62f, kx - 46f, baseY, fillPaint)
        canvas.drawRect(kx + 46f, baseY - 62f, kx + 58f, baseY, fillPaint)

        // Spout & Handle
        strokePaint.color = Color.argb(a, 71, 85, 105)
        strokePaint.strokeWidth = 7f
        canvas.drawArc(RectF(kx - 46f, baseY - 156f, kx + 46f, baseY - 88f), 190f, 160f, false, strokePaint)
        val spout = Path().apply {
            moveTo(kx - 36f, baseY - 102f)
            lineTo(kx - 68f, baseY - 134f)
            lineTo(kx - 58f, baseY - 142f)
            lineTo(kx - 30f, baseY - 116f)
            close()
        }
        fillPaint.color = Color.argb(a, 203, 213, 225)
        canvas.drawPath(spout, fillPaint)

        // Brushed Aluminum Kettle Body + Brass Lid
        fillPaint.color = Color.argb(a, 226, 232, 240)
        canvas.drawOval(RectF(kx - 44f, baseY - 138f, kx + 34f, baseY - 74f), fillPaint)
        strokePaint.color = Color.argb(a, 51, 65, 85)
        strokePaint.strokeWidth = 3f
        canvas.drawOval(RectF(kx - 44f, baseY - 138f, kx + 34f, baseY - 74f), strokePaint)
        fillPaint.color = Color.argb(a, 245, 158, 11)
        canvas.drawOval(RectF(kx - 28f, baseY - 144f, kx + 18f, baseY - 130f), fillPaint)

        // Two Cutting Chai Glasses beside kettle
        for (gx in listOf(kx + 44f, kx + 66f)) {
            fillPaint.color = Color.argb(a, 180, 106, 48)
            canvas.drawRoundRect(RectF(gx - 8f, baseY - 102f, gx + 8f, baseY - 76f), 3f, 3f, fillPaint)
            fillPaint.color = Color.argb((a * 0.45f).toInt(), 255, 255, 255)
            canvas.drawRect(gx - 8f, baseY - 108f, gx + 8f, baseY - 100f, fillPaint)
        }

        // Animated Steam Wisps
        for (i in 0..2) {
            val phase = (timeSec * 0.9f + i * 0.33f) % 1f
            val sx = kx - 60f + i * 16f + sin(timeSec * 3.2f + i) * 6f
            val sy = baseY - 148f - phase * 48f
            val sa = ((1f - phase) * a * 0.55f).toInt().coerceIn(0, 255)
            strokePaint.color = Color.argb(sa, 255, 255, 255)
            strokePaint.strokeWidth = 3f
            canvas.drawArc(RectF(sx - 6f, sy - 10f, sx + 6f, sy + 10f), 90f, 180f, false, strokePaint)
        }
        canvas.restore()
    }

    // --- 32. Crispy Golden Samosa Plate with Green Mint Chutney ---
    private fun drawSamosaPlate(canvas: Canvas, alpha: Float) {
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        val px = 1210f
        val baseY = 890f

        canvas.save()
        fillPaint.color = Color.argb((a * 0.25f).toInt(), 0, 0, 0)
        canvas.drawOval(RectF(px - 68f, baseY - 10f, px + 68f, baseY + 10f), fillPaint)

        // Low plate stand + steel plate
        fillPaint.color = Color.argb(a, 148, 163, 184)
        canvas.drawOval(RectF(px - 64f, baseY - 36f, px + 64f, baseY - 10f), fillPaint)
        strokePaint.color = Color.argb(a, 51, 65, 85)
        strokePaint.strokeWidth = 3f
        canvas.drawOval(RectF(px - 64f, baseY - 36f, px + 64f, baseY - 10f), strokePaint)

        // Three crispy golden-brown triangle samosas
        val samosas = listOf(px - 28f to baseY - 24f, px + 14f to baseY - 22f, px - 6f to baseY - 32f)
        samosas.forEach { (sx, sy) ->
            val tri = Path().apply {
                moveTo(sx - 22f, sy)
                lineTo(sx, sy - 34f)
                lineTo(sx + 22f, sy)
                close()
            }
            fillPaint.color = Color.argb(a, 217, 119, 6)
            canvas.drawPath(tri, fillPaint)
            strokePaint.color = Color.argb(a, 120, 53, 15)
            strokePaint.strokeWidth = 2.5f
            canvas.drawPath(tri, strokePaint)
        }

        // Bright green pudina chutney bowl
        fillPaint.color = Color.argb(a, 34, 197, 94)
        canvas.drawOval(RectF(px + 20f, baseY - 30f, px + 48f, baseY - 16f), fillPaint)
        canvas.restore()
    }
}
