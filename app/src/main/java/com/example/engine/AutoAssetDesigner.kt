package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.OpenRouterDirectorService
import com.example.data.AssetRegistry
import com.example.data.CustomAssetRepository
import com.example.model.ComedyEpisode
import com.example.model.CustomAssetMotionPreset
import com.example.model.CustomStageAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Self-growing Auto-Asset Designer backend for Director JSON episodes.
 *
 * Whenever a Director JSON is loaded, scans every `bg`, `stage_objects[]`, `prop`, and
 * `cutaway_bubble` ID across all scenes. Any asset ID missing from the built-in procedural
 * vector packs or `GramToon_LearnedAssets` is automatically designed as a crisp inline SVG
 * (via OpenRouter free AI when configured, with an instant deterministic Indian 2D cartoon
 * procedural SVG fallback when offline), rasterized into Bitmap cache, and saved permanently.
 */
object AutoAssetDesigner {

    data class MissingAssetSpec(
        val id: String,
        val displayName: String,
        val categoryTag: String // "bg" | "stage_object" | "prop" | "cutaway_bubble"
    )

    data class AutoDesignSummary(
        val newlyDesigned: List<CustomStageAsset>,
        val aiCount: Int,
        val offlineCount: Int
    )

    private val BUILTIN_BACKGROUNDS: Set<String> = AssetRegistry.backgrounds.map { it.id.lowercase() }.toSet()

    private val BUILTIN_HAND_PROPS: Set<String> = setOf(
        "none",
        "chai_cup", "tea_cup",
        "govt_file", "sarkari_file",
        "lantern", "lalten",
        "mic", "mic_loudspeaker",
        "jhola",
        "lauki", "lauki_gourd",
        "mobile_phone", "smartphone",
        "newspaper",
        "torch",
        "umbrella",
        "lathi", "lathi_stick",
        "cash_bundle",
        "sweets_box",
        "clipboard",
        "dhaniya_mirchi",
        "chappal",
        "english_notice",
        "biometric_error",
        "cycle"
    )

    fun isBuiltInKnownAsset(rawId: String, categoryTag: String): Boolean {
        val clean = CustomAssetRepository.normalizeAssetId(rawId)
        if (clean.isBlank() || clean == "none" || clean == "null") return true
        if (com.example.data.VillagePackRepository.getAsset(clean) != null ||
            com.example.data.VillagePackRepository.getBackground(clean) != null
        ) {
            return true
        }
        return when (categoryTag) {
            "bg" -> clean in BUILTIN_BACKGROUNDS
            "prop" -> clean in BUILTIN_HAND_PROPS ||
                StoryPropEngine.StageStoryElement.entries.any { it.matches(clean) }
            else -> StoryPropEngine.StageStoryElement.entries.any { it.matches(clean) } ||
                clean in BUILTIN_HAND_PROPS
        }
    }

    /**
     * Attaches normalized assetId links to cutaway bubbles that carry a label without an emoji icon
     * so auto-designed SVGs render cleanly inside comic thought bubbles.
     */
    fun linkCutawayAssetIds(episode: ComedyEpisode): ComedyEpisode {
        val updatedScenes = episode.scenes.map { scene ->
            val updatedLines = scene.dialogueLines.map { line ->
                val bubble = line.cutawayBubble
                if (bubble != null && bubble.assetId.isNullOrBlank() && bubble.icon.isBlank() && bubble.label.isNotBlank()) {
                    val norm = CustomAssetRepository.normalizeAssetId(bubble.label)
                    if (norm.length in 2..40) {
                        line.copy(cutawayBubble = bubble.copy(assetId = norm))
                    } else line
                } else {
                    line
                }
            }
            scene.copy(dialogueLines = updatedLines)
        }
        return episode.copy(scenes = updatedScenes)
    }

    fun findMissingAssetSpecs(
        episode: ComedyEpisode,
        existingCustomAssets: List<CustomStageAsset>,
        customRigs: List<com.example.model.CharacterRig> = emptyList()
    ): List<MissingAssetSpec> {
        val savedIds = hashSetOf<String>().apply {
            existingCustomAssets.forEach { add(CustomAssetRepository.normalizeAssetId(it.assetId)) }
        }
        val knownCastIds = hashSetOf<String>().apply {
            com.example.data.CharacterCatalog.starterPack50.forEach {
                add(CustomAssetRepository.normalizeAssetId(it.id))
            }
            customRigs.forEach { add(CustomAssetRepository.normalizeAssetId(it.id)) }
        }
        val missingById = linkedMapOf<String, MissingAssetSpec>()

        fun consider(rawId: String?, displayNameHint: String?, categoryTag: String) {
            val raw = rawId?.trim().orEmpty()
            if (raw.isBlank() || raw.equals("none", ignoreCase = true) || raw.equals("null", ignoreCase = true)) return
            val norm = CustomAssetRepository.normalizeAssetId(raw)
            if (norm.length < 2) return
            if (categoryTag == "background_character" && norm in knownCastIds) return
            if (isBuiltInKnownAsset(norm, categoryTag)) return
            if (norm in savedIds || CustomAssetRepository.getRegisteredAsset(norm) != null) return
            if (!missingById.containsKey(norm)) {
                val pretty = displayNameHint?.takeIf { it.isNotBlank() }
                    ?: norm.split('_').filter { it.isNotBlank() }.joinToString(" ") { w ->
                        w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    }
                missingById[norm] = MissingAssetSpec(id = norm, displayName = pretty, categoryTag = categoryTag)
            }
        }

        episode.scenes.forEach { scene ->
            consider(scene.backgroundId, null, "bg")
            scene.stageObjects.forEach { objId -> consider(objId, null, "stage_object") }
            scene.backgroundCharacters.forEach { charId -> consider(charId, null, "background_character") }
            scene.dialogueLines.forEach { line ->
                line.stageObjects.forEach { objId -> consider(objId, null, "stage_object") }
                line.backgroundCharacters.forEach { charId -> consider(charId, null, "background_character") }
                line.propId?.let { consider(it, null, "prop") }
                line.cutawayBubble?.let { bubble ->
                    val explicitCutawayId = bubble.assetId?.takeIf { it.isNotBlank() }
                    if (explicitCutawayId != null) {
                        consider(explicitCutawayId, bubble.label, "cutaway_bubble")
                    } else if (bubble.icon.isBlank() && bubble.label.isNotBlank()) {
                        consider(bubble.label, bubble.label, "cutaway_bubble")
                    }
                }
            }
        }
        return missingById.values.toList()
    }

    suspend fun designAndSaveMissingAssets(
        specs: List<MissingAssetSpec>,
        openRouterApiKey: String,
        repository: CustomAssetRepository,
        openRouterService: OpenRouterDirectorService,
        onProgress: (String) -> Unit = {}
    ): AutoDesignSummary = withContext(Dispatchers.IO) {
        if (specs.isEmpty()) return@withContext AutoDesignSummary(emptyList(), 0, 0)

        val savedAssets = mutableListOf<CustomStageAsset>()
        var aiCount = 0
        var offlineCount = 0
        val cleanKey = openRouterApiKey.trim()

        specs.forEachIndexed { idx, spec ->
            onProgress("Auto-Forging 2.5D '${spec.displayName}' (${idx + 1}/${specs.size})...")
            val motionPreset = inferMotionPreset(spec)
            var chosenBlueprint: VectorBlueprintEngine.VectorBlueprint? = null
            var sourceLabel = "Procedural 2.5D"

            if (cleanKey.isNotBlank()) {
                val aiResult = runCatching {
                    openRouterService.generateBlueprintForMissingAsset(
                        apiKey = cleanKey,
                        assetId = spec.id,
                        displayName = spec.displayName,
                        categoryTag = spec.categoryTag
                    )
                }.getOrNull()

                if (aiResult != null) {
                    val (candidateBp, _) = aiResult
                    val testTarget = if (spec.categoryTag == "bg") 512 else 256
                    val testBmp = VectorBlueprintEngine.rasterizeBlueprintToBitmap(candidateBp, testTarget)
                    if (testBmp != null && hasVisiblePixels(testBmp)) {
                        chosenBlueprint = candidateBp
                        sourceLabel = "AI Built"
                        aiCount++
                    }
                    testBmp?.recycle()
                }
            }

            if (chosenBlueprint == null) {
                chosenBlueprint = VectorBlueprintEngine.generateProceduralFallbackBlueprint(spec)
                sourceLabel = "Procedural 2.5D"
                offlineCount++
            }

            val saved = repository.saveGeneratedBlueprintAsset(
                assetId = spec.id,
                displayName = spec.displayName,
                blueprint = chosenBlueprint,
                categoryTag = spec.categoryTag,
                sourceLabel = sourceLabel,
                motionPreset = motionPreset
            )
            if (saved != null) {
                savedAssets.add(saved)
            }
        }

        AutoDesignSummary(
            newlyDesigned = savedAssets,
            aiCount = aiCount,
            offlineCount = offlineCount
        )
    }

    suspend fun regenerateSingleAssetWithAi(
        assetId: String,
        displayName: String,
        categoryTag: String,
        openRouterApiKey: String,
        repository: CustomAssetRepository,
        openRouterService: OpenRouterDirectorService
    ): Pair<CustomStageAsset?, Boolean> = withContext(Dispatchers.IO) {
        val spec = MissingAssetSpec(
            id = CustomAssetRepository.normalizeAssetId(assetId),
            displayName = displayName.ifBlank { assetId.replace('_', ' ') },
            categoryTag = categoryTag
        )
        val motionPreset = inferMotionPreset(spec)
        val cleanKey = openRouterApiKey.trim()
        var chosenBlueprint: VectorBlueprintEngine.VectorBlueprint? = null
        var usedAi = false

        if (cleanKey.isNotBlank()) {
            val aiResult = runCatching {
                openRouterService.generateBlueprintForMissingAsset(
                    apiKey = cleanKey,
                    assetId = spec.id,
                    displayName = spec.displayName,
                    categoryTag = spec.categoryTag
                )
            }.getOrNull()
            if (aiResult != null) {
                val (candidateBp, _) = aiResult
                val testTarget = if (spec.categoryTag == "bg") 512 else 256
                val testBmp = VectorBlueprintEngine.rasterizeBlueprintToBitmap(candidateBp, testTarget)
                if (testBmp != null && hasVisiblePixels(testBmp)) {
                    chosenBlueprint = candidateBp
                    usedAi = true
                }
                testBmp?.recycle()
            }
        }

        if (chosenBlueprint == null) {
            chosenBlueprint = VectorBlueprintEngine.generateProceduralFallbackBlueprint(spec)
        }

        val saved = repository.saveGeneratedBlueprintAsset(
            assetId = spec.id,
            displayName = spec.displayName,
            blueprint = chosenBlueprint,
            categoryTag = spec.categoryTag,
            sourceLabel = if (usedAi) "AI Rebuilt" else "Procedural 2.5D",
            motionPreset = motionPreset
        )
        saved to usedAi
    }

    fun inferMotionPreset(spec: MissingAssetSpec): CustomAssetMotionPreset {
        if (spec.categoryTag == "bg" || spec.categoryTag == "prop") return CustomAssetMotionPreset.STATIC
        val id = spec.id.lowercase()
        return when {
            id.contains("helicopter") || id.contains("plane") || id.contains("rocket") ||
                id.contains("kite") || id.contains("eagle") || id.contains("pigeon") ||
                id.contains("cloud") -> CustomAssetMotionPreset.FLY_ACROSS
            id.contains("drone") || id.contains("ufo") || id.contains("balloon") ||
                id.contains("butterfly") || id.contains("angel") -> CustomAssetMotionPreset.HOVER_SKY
            id.contains("cart") || id.contains("dog") || id.contains("cat") ||
                id.contains("cow") || id.contains("horse") || id.contains("elephant") ||
                id.contains("ball") || spec.categoryTag == "cutaway_bubble" -> CustomAssetMotionPreset.BOUNCE
            else -> CustomAssetMotionPreset.STATIC
        }
    }

    private fun hasVisiblePixels(bmp: Bitmap): Boolean {
        val stepX = (bmp.width / 16).coerceAtLeast(1)
        val stepY = (bmp.height / 16).coerceAtLeast(1)
        var nonTransparent = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                if (Color.alpha(bmp.getPixel(x, y)) > 20) {
                    nonTransparent++
                    if (nonTransparent >= 12) return true
                }
                x += stepX
            }
            y += stepY
        }
        return false
    }

    /**
     * Generates a rich, recognizable Indian 2D cartoon inline SVG (`CustomSvgRasterizer`-compatible)
     * whenever the device is offline or free models are unavailable.
     */
    fun generateProceduralFallbackSvg(spec: MissingAssetSpec): String {
        val id = spec.id.lowercase()
        if (spec.categoryTag == "bg") {
            return generateBackgroundSvg(id)
        }
        return when {
            containsAny(id, "train", "station", "rail", "bus", "truck", "car", "scooter", "bike", "cart", "thela", "tempo", "van") ->
                svgVehicleOrCart(id)
            containsAny(id, "house", "haveli", "hut", "temple", "mandir", "shop", "dukan", "stall", "tent", "cafe", "cabin", "office", "tower") ->
                svgVillageStructure(id)
            containsAny(id, "trophy", "cup", "award", "medal", "crown", "kalash", "pot", "matka") ->
                svgTrophyOrVessel(id)
            containsAny(id, "tv", "laptop", "computer", "screen", "camera", "speaker", "radio", "mic", "projector", "cooler", "fan") ->
                svgTechGadget(id)
            containsAny(id, "card", "bill", "letter", "certificate", "book", "diary", "notice", "poster", "board", "ticket", "pass") ->
                svgDocumentOrCard(id)
            containsAny(id, "bat", "ball", "stump", "racket", "helmet") ->
                svgSportsProp(id)
            containsAny(id, "samosa", "ladoo", "food", "thali", "fruit", "mango", "watermelon", "sweet", "cake", "plate") ->
                svgDesiFoodProp(id)
            containsAny(id, "elephant", "horse", "bull", "cat", "bird", "peacock", "parrot", "duck", "fish", "snake") ->
                svgCreatureEmblem(id)
            containsAny(id, "helicopter", "plane", "rocket", "balloon", "kite") ->
                svgFlyingVehicle(id)
            else -> svgStylizedEmblemProp(spec.id)
        }
    }

    private fun containsAny(haystack: String, vararg tokens: String): Boolean = tokens.any { haystack.contains(it) }

    private fun generateBackgroundSvg(id: String): String {
        val isIndoor = containsAny(id, "room", "hall", "office", "shop", "cafe", "bank", "studio", "inside", "kitchen", "court", "museum")
        val hash = abs(id.hashCode())
        val accentHex = listOf("#D97706", "#0D9488", "#DC2626", "#2563EB", "#7C3AED")[hash % 5]
        val wallHex = listOf("#FDE68A", "#FED7AA", "#E2E8F0", "#D1FAE5", "#F3E8FF")[hash % 5]
        return if (isIndoor) {
            """
            <svg viewBox="0 0 640 360" xmlns="http://www.w3.org/2000/svg">
              <rect x="0" y="0" width="640" height="250" fill="$wallHex"/>
              <rect x="0" y="250" width="640" height="110" fill="#B45309"/>
              <line x1="0" y1="250" x2="640" y2="250" stroke="#1E1B2E" stroke-width="5"/>
              <rect x="44" y="54" width="140" height="112" rx="8" fill="#7DD3FC" stroke="#1E1B2E" stroke-width="5"/>
              <line x1="114" y1="54" x2="114" y2="166" stroke="#1E1B2E" stroke-width="4"/>
              <line x1="44" y1="110" x2="184" y2="110" stroke="#1E1B2E" stroke-width="4"/>
              <rect x="225" y="34" width="190" height="58" rx="10" fill="$accentHex" stroke="#1E1B2E" stroke-width="5"/>
              <rect x="241" y="46" width="158" height="34" rx="6" fill="#FFFBEB"/>
              <rect x="466" y="64" width="128" height="186" rx="6" fill="#78350F" stroke="#1E1B2E" stroke-width="5"/>
              <circle cx="486" cy="162" r="7" fill="#FACC15" stroke="#1E1B2E" stroke-width="3"/>
              <rect x="210" y="210" width="220" height="62" rx="10" fill="#92400E" stroke="#1E1B2E" stroke-width="5"/>
              <rect x="226" y="198" width="188" height="16" rx="5" fill="#D97706" stroke="#1E1B2E" stroke-width="4"/>
            </svg>
            """.trimIndent()
        } else {
            """
            <svg viewBox="0 0 640 360" xmlns="http://www.w3.org/2000/svg">
              <rect x="0" y="0" width="640" height="238" fill="#60A5FA"/>
              <circle cx="535" cy="70" r="38" fill="#FDE047"/>
              <ellipse cx="140" cy="68" rx="56" ry="22" fill="#FFFFFF"/>
              <ellipse cx="360" cy="54" rx="64" ry="24" fill="#FFFFFF"/>
              <rect x="0" y="238" width="640" height="122" fill="#C28E5C"/>
              <path d="M0,238 Q160,188 320,224 Q490,192 640,238 L640,248 L0,248 Z" fill="#15803D"/>
              <rect x="175" y="126" width="290" height="124" rx="10" fill="$wallHex" stroke="#1E1B2E" stroke-width="5"/>
              <polygon points="155,130 320,74 485,130" fill="$accentHex" stroke="#1E1B2E" stroke-width="5"/>
              <rect x="275" y="168" width="90" height="82" rx="8" fill="#78350F" stroke="#1E1B2E" stroke-width="4"/>
              <rect x="198" y="156" width="54" height="44" rx="6" fill="#BAE6FD" stroke="#1E1B2E" stroke-width="4"/>
              <rect x="388" y="156" width="54" height="44" rx="6" fill="#BAE6FD" stroke="#1E1B2E" stroke-width="4"/>
              <rect x="64" y="166" width="24" height="84" fill="#78350F" stroke="#1E1B2E" stroke-width="4"/>
              <circle cx="76" cy="144" r="46" fill="#16A34A" stroke="#1E1B2E" stroke-width="4"/>
              <circle cx="556" cy="154" r="40" fill="#22C55E" stroke="#1E1B2E" stroke-width="4"/>
              <rect x="546" y="182" width="20" height="68" fill="#78350F" stroke="#1E1B2E" stroke-width="4"/>
            </svg>
            """.trimIndent()
        }
    }

    private fun svgVehicleOrCart(id: String): String {
        val bodyHex = if (id.contains("train")) "#2563EB" else if (id.contains("food") || id.contains("cart") || id.contains("thela")) "#EA580C" else "#EAB308"
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <rect x="34" y="88" width="188" height="84" rx="16" fill="$bodyHex" stroke="#1E1B2E" stroke-width="6"/>
          <rect x="56" y="54" width="124" height="44" rx="12" fill="#FEF3C7" stroke="#1E1B2E" stroke-width="5"/>
          <rect x="68" y="64" width="44" height="28" rx="6" fill="#7DD3FC" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="122" y="64" width="44" height="28" rx="6" fill="#7DD3FC" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="44" y="130" width="168" height="16" fill="#FACC15" stroke="#1E1B2E" stroke-width="4"/>
          <circle cx="76" cy="182" r="24" fill="#1E293B" stroke="#1E1B2E" stroke-width="5"/>
          <circle cx="76" cy="182" r="10" fill="#CBD5E1"/>
          <circle cx="180" cy="182" r="24" fill="#1E293B" stroke="#1E1B2E" stroke-width="5"/>
          <circle cx="180" cy="182" r="10" fill="#CBD5E1"/>
        </svg>
        """.trimIndent()
    }

    private fun svgVillageStructure(id: String): String {
        val roofColor = if (id.contains("temple") || id.contains("mandir")) "#EA580C" else "#C2410C"
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <rect x="46" y="104" width="164" height="110" rx="10" fill="#FDE68A" stroke="#1E1B2E" stroke-width="6"/>
          <polygon points="30,110 128,44 226,110" fill="$roofColor" stroke="#1E1B2E" stroke-width="6"/>
          <rect x="98" y="140" width="60" height="74" rx="8" fill="#78350F" stroke="#1E1B2E" stroke-width="5"/>
          <rect x="60" y="128" width="28" height="30" rx="4" fill="#7DD3FC" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="168" y="128" width="28" height="30" rx="4" fill="#7DD3FC" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="74" y="76" width="108" height="22" rx="6" fill="#14B8A6" stroke="#1E1B2E" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }

    private fun svgTrophyOrVessel(id: String): String {
        val mainColor = if (id.contains("matka") || id.contains("pot")) "#C2410C" else "#FACC15"
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <circle cx="128" cy="112" r="54" fill="$mainColor" stroke="#1E1B2E" stroke-width="6"/>
          <path d="M84,64 L172,64 L158,132 L98,132 Z" fill="$mainColor" stroke="#1E1B2E" stroke-width="6"/>
          <circle cx="72" cy="96" r="20" fill="none" stroke="#1E1B2E" stroke-width="6"/>
          <circle cx="184" cy="96" r="20" fill="none" stroke="#1E1B2E" stroke-width="6"/>
          <rect x="114" y="132" width="28" height="44" fill="#D97706" stroke="#1E1B2E" stroke-width="5"/>
          <rect x="82" y="176" width="92" height="28" rx="8" fill="#78350F" stroke="#1E1B2E" stroke-width="6"/>
          <circle cx="128" cy="96" r="14" fill="#FFFBEB" stroke="#1E1B2E" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }

    private fun svgTechGadget(id: String): String {
        val frameColor = if (id.contains("speaker")) "#334155" else "#0F172A"
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <rect x="38" y="64" width="180" height="122" rx="16" fill="$frameColor" stroke="#1E1B2E" stroke-width="6"/>
          <rect x="54" y="80" width="148" height="90" rx="8" fill="#38BDF8" stroke="#1E1B2E" stroke-width="4"/>
          <circle cx="104" cy="124" r="22" fill="#FACC15" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="140" y="102" width="46" height="44" rx="8" fill="#22C55E" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="108" y="186" width="40" height="18" fill="#64748B" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="80" y="204" width="96" height="14" rx="6" fill="#334155" stroke="#1E1B2E" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }

    private fun svgDocumentOrCard(id: String): String {
        val badgeColor = if (id.contains("ration") || id.contains("card")) "#EA580C" else "#0D9488"
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <rect x="44" y="48" width="168" height="160" rx="14" fill="#FFFDF7" stroke="#1E1B2E" stroke-width="6"/>
          <rect x="44" y="48" width="168" height="34" rx="10" fill="$badgeColor" stroke="#1E1B2E" stroke-width="6"/>
          <rect x="64" y="102" width="46" height="52" rx="8" fill="#FDE047" stroke="#1E1B2E" stroke-width="4"/>
          <circle cx="87" cy="122" r="10" fill="#78350F"/>
          <line x1="124" y1="112" x2="192" y2="112" stroke="#1E1B2E" stroke-width="6"/>
          <line x1="124" y1="134" x2="188" y2="134" stroke="#64748B" stroke-width="5"/>
          <line x1="64" y1="176" x2="192" y2="176" stroke="#1E1B2E" stroke-width="5"/>
          <circle cx="176" cy="170" r="18" fill="#DC2626" stroke="#1E1B2E" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }

    private fun svgSportsProp(id: String): String {
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <g transform="rotate(-25 128 128)">
            <rect x="114" y="28" width="28" height="62" rx="8" fill="#1E293B" stroke="#1E1B2E" stroke-width="5"/>
            <rect x="98" y="88" width="60" height="136" rx="14" fill="#EAB308" stroke="#1E1B2E" stroke-width="6"/>
            <line x1="128" y1="92" x2="128" y2="218" stroke="#B45309" stroke-width="4"/>
          </g>
          <circle cx="182" cy="176" r="24" fill="#DC2626" stroke="#1E1B2E" stroke-width="5"/>
          <path d="M168,162 Q182,176 196,190" fill="none" stroke="#FFFBEB" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }

    private fun svgDesiFoodProp(id: String): String {
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <ellipse cx="128" cy="174" rx="84" ry="26" fill="#CBD5E1" stroke="#1E1B2E" stroke-width="6"/>
          <polygon points="68,166 116,86 164,166" fill="#F59E0B" stroke="#1E1B2E" stroke-width="6"/>
          <polygon points="118,168 158,104 198,168" fill="#D97706" stroke="#1E1B2E" stroke-width="6"/>
          <circle cx="100" cy="166" r="14" fill="#16A34A" stroke="#1E1B2E" stroke-width="4"/>
          <circle cx="168" cy="168" r="14" fill="#DC2626" stroke="#1E1B2E" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }

    private fun svgCreatureEmblem(id: String): String {
        val bodyColor = if (id.contains("elephant")) "#64748B" else if (id.contains("parrot") || id.contains("peacock")) "#16A34A" else "#D97706"
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <ellipse cx="132" cy="148" rx="64" ry="44" fill="$bodyColor" stroke="#1E1B2E" stroke-width="6"/>
          <circle cx="84" cy="108" r="34" fill="$bodyColor" stroke="#1E1B2E" stroke-width="6"/>
          <circle cx="74" cy="100" r="6" fill="#FFFFFF"/>
          <circle cx="74" cy="100" r="3" fill="#1E1B2E"/>
          <ellipse cx="106" cy="108" rx="14" ry="22" fill="#FDE68A" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="86" y="180" width="18" height="36" rx="6" fill="$bodyColor" stroke="#1E1B2E" stroke-width="5"/>
          <rect x="154" y="180" width="18" height="36" rx="6" fill="$bodyColor" stroke="#1E1B2E" stroke-width="5"/>
        </svg>
        """.trimIndent()
    }

    private fun svgFlyingVehicle(id: String): String {
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <line x1="46" y1="74" x2="210" y2="74" stroke="#1E1B2E" stroke-width="8"/>
          <rect x="120" y="74" width="16" height="28" fill="#64748B" stroke="#1E1B2E" stroke-width="4"/>
          <ellipse cx="128" cy="128" rx="66" ry="38" fill="#0EA5E9" stroke="#1E1B2E" stroke-width="6"/>
          <ellipse cx="104" cy="122" rx="28" ry="20" fill="#BAE6FD" stroke="#1E1B2E" stroke-width="4"/>
          <rect x="174" y="120" width="54" height="14" rx="6" fill="#F59E0B" stroke="#1E1B2E" stroke-width="5"/>
          <line x1="88" y1="166" x2="78" y2="188" stroke="#1E1B2E" stroke-width="5"/>
          <line x1="168" y1="166" x2="178" y2="188" stroke="#1E1B2E" stroke-width="5"/>
          <line x1="68" y1="188" x2="188" y2="188" stroke="#1E1B2E" stroke-width="6"/>
        </svg>
        """.trimIndent()
    }

    private fun svgStylizedEmblemProp(assetId: String): String {
        val hash = abs(assetId.hashCode())
        val primary = listOf("#F59E0B", "#0D9488", "#EA580C", "#2563EB", "#9333EA", "#16A34A")[hash % 6]
        val secondary = listOf("#FEF3C7", "#CCFBF1", "#FFEDD5", "#DBEAFE", "#F3E8FF", "#DCFCE7")[hash % 6]
        return """
        <svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
          <polygon points="128,30 218,84 218,172 128,226 38,172 38,84" fill="$primary" stroke="#1E1B2E" stroke-width="7"/>
          <circle cx="128" cy="128" r="56" fill="$secondary" stroke="#1E1B2E" stroke-width="5"/>
          <polygon points="128,84 142,114 174,118 150,140 156,172 128,156 100,172 106,140 82,118 114,114" fill="#FACC15" stroke="#1E1B2E" stroke-width="4"/>
        </svg>
        """.trimIndent()
    }
}
