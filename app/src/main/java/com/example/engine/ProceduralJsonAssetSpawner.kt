package com.example.engine

import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.data.CustomAssetRepository
import com.example.model.CharacterRig
import com.example.model.HairStyle
import com.example.model.Headgear
import com.example.model.MustacheStyle
import com.example.model.OutfitStyle
import com.example.model.RigPartSlots
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Minimal-Asset JSON-Driven Character & Prop Spawner (`ProceduralJsonAssetSpawner`).
 *
 * Zero external image/GLB downloads required!
 * Reads `characters`, `assets`/`props`, `location`, `light`, `blocking`, `facing`, and
 * `listener_reaction` directly from imported Master Pro Director JSON and dynamically generates
 * lightweight procedural 2D/3D `CharacterRig` avatars:
 *  - Preserves all 12 authentic Phulera universe characters (`Sachiv Ji`, `Pradhan Ji`, `Manju Devi`,
 *    `Vikas`, `Prahlad Cha`, `Banrakas`, `Binod`, `Kranti Devi`, `Rinki`, `MLA Chandrakishore`,
 *    `Madhav`, `BDO Sudhir`, `SI Sanjay Yadav`) via [PhuleraLoreEngine] + [CharacterCatalog],
 *    applying any JSON color/attire/tag overrides cleanly.
 *  - Dynamically synthesizes brand-new procedural avatars for ANY custom character defined in JSON
 *    using their `color`/`palette`, `attire`/`outfit`, and `tags` (`glasses`, `saree`, `gamchha`,
 *    `police_cap`, `kurta`, `nehru_jacket`, `pagdi`, `mustache`, `beard`, `female`, etc.) with
 *    deterministic hash-based village palettes when colors are omitted.
 *
 * Pure-JVM implementation (uses bitmask ARGB hex parsing without `android.graphics.Color.parseColor`)
 * so it runs identically on Android devices and fast local JVM unit tests.
 */
object ProceduralJsonAssetSpawner {

    private data class VillagePalettePreset(
        val primaryCloth: Int,
        val secondaryCloth: Int,
        val accent: Int,
        val skinTone: Int
    )

    private val PROCEDURAL_PALETTES = listOf(
        VillagePalettePreset(0xFF1565C0.toInt(), 0xFF263238.toInt(), 0xFFFFB300.toInt(), 0xFFD9A074.toInt()), // Indigo Kurta + Marigold Gamcha
        VillagePalettePreset(0xFFE65100.toInt(), 0xFFF5F0E1.toInt(), 0xFF8D6E63.toInt(), 0xFFC6865A.toInt()), // Saffron Kurta + Off-white Dhoti
        VillagePalettePreset(0xFF2E7D32.toInt(), 0xFF3E2723.toInt(), 0xFFFFD54F.toInt(), 0xFFD09468.toInt()), // Forest Green + Mustard Accent
        VillagePalettePreset(0xFFAD1457.toInt(), 0xFFFCE4EC.toInt(), 0xFFFFC107.toInt(), 0xFFDFAC82.toInt()), // Rani Pink Saree + Gold Border
        VillagePalettePreset(0xFF00695C.toInt(), 0xFF212121.toInt(), 0xFFE57373.toInt(), 0xFFC98B5E.toInt()), // Teal Shirt + Charcoal Pants
        VillagePalettePreset(0xFF6A1B9A.toInt(), 0xFFEDE7F6.toInt(), 0xFFFFB74D.toInt(), 0xFFD79C70.toInt()), // Plum Kurta + Cream
        VillagePalettePreset(0xFF8D6E63.toInt(), 0xFF4E342E.toInt(), 0xFFEF5350.toInt(), 0xFFC28256.toInt()), // Earthy Khadi + Red Gamcha
        VillagePalettePreset(0xFF283593.toInt(), 0xFFE8EAF6.toInt(), 0xFF4CAF50.toInt(), 0xFFDAA47A.toInt())  // Royal Navy + Cream
    )

    private val GENERIC_SKIP_TOKENS = setOf(
        "", "none", "null", "empty", "unknown", "narrator",
        "speaker a", "speaker b", "speaker c", "speaker d",
        "speaker 1", "speaker 2", "speaker 3", "speaker 4",
        "voice 1", "voice 2", "voice 3", "voice 4"
    )

    /**
     * Scans a Director JSON root object (top-level `"characters"` array/map AND per-scene
     * `"characters"`, `"left_character"`, `"right_character"`, `"active_speaker"`,
     * `"background_characters"`, `"custom_cast"`) and returns newly spawned procedural
     * [CharacterRig]s that are not yet present in [existingCustomRigs] or built-in defaults
     * (or customized overrides of built-in characters when explicit JSON styling is provided).
     */
    fun spawnProceduralRigsFromJson(
        rootObj: JSONObject?,
        cueArray: JSONArray?,
        existingCustomRigs: List<CharacterRig> = emptyList()
    ): List<CharacterRig> {
        val generatedById = LinkedHashMap<String, CharacterRig>()
        val existingById = existingCustomRigs.associateBy { it.id.lowercase() }

        fun registerRig(rig: CharacterRig) {
            generatedById[rig.id.lowercase()] = rig
        }

        // 1. Parse explicit top-level `character_registry` / `characters` / `cast` (supports JSONArray OR JSONObject map)
        if (rootObj != null) {
            parseCharactersContainer(rootObj.opt("character_registry"), existingCustomRigs, generatedById)
            parseCharactersContainer(rootObj.opt("characterRegistry"), existingCustomRigs, generatedById)
            parseCharactersContainer(rootObj.opt("characters"), existingCustomRigs, generatedById)
            parseCharactersContainer(rootObj.opt("cast"), existingCustomRigs, generatedById)
        }

        // 2. Scan every scene/cue for scene-level `characters` descriptors OR novel character names/IDs
        if (cueArray != null) {
            val limit = cueArray.length().coerceAtMost(1_500)
            for (i in 0 until limit) {
                val sceneObj = cueArray.optJSONObject(i) ?: continue
                parseCharactersContainer(sceneObj.opt("characters"), existingCustomRigs, generatedById)
                collectNovelCueCharacterTokens(sceneObj, existingById, generatedById, ::registerRig)

                val nestedLines = sceneObj.optJSONArray("dialogue_lines") ?: sceneObj.optJSONArray("lines")
                if (nestedLines != null) {
                    for (j in 0 until nestedLines.length()) {
                        val lineObj = nestedLines.optJSONObject(j) ?: continue
                        parseCharactersContainer(lineObj.opt("characters"), existingCustomRigs, generatedById)
                        collectNovelCueCharacterTokens(lineObj, existingById, generatedById, ::registerRig)
                    }
                }
            }
        }

        return generatedById.values.toList()
    }

    /**
     * Synthesizes (or customizes from [PhuleraLoreEngine] / [CharacterCatalog]) a complete,
     * lightweight procedural [CharacterRig] for any character ID/name + optional JSON spec.
     *
     * Supported JSON keys on [specObj]:
     * - `id`, `name`, `role`, `archetype`
     * - `color` / `primary_color` / `cloth_color` / `palette` (hex string or hex array)
     * - `secondary_color` / `pants_color`, `accent_color`, `skin_tone` / `skin_color`, `hair_color`
     * - `attire` / `outfit` (`kurta`, `kurta_dhoti`, `nehru_jacket`, `saree`, `shirt`, `khaki`, `police`, `vest_gamcha`)
     * - `tags` / `accessories` / `features` (array or comma string: `glasses`, `saree`, `gamchha`, `police-cap`, `kurta`, `pagdi`, `topi`, `muffler`, `mustache`, `beard`, `female`)
     * - `glasses` / `has_glasses` (boolean), `gender` / `is_female`
     * - `prop` / `default_prop`
     */
    fun spawnProceduralRigForCharacter(
        rawIdOrName: String,
        specObj: JSONObject? = null,
        existingCustomRigs: List<CharacterRig> = emptyList()
    ): CharacterRig {
        val rawName = specObj?.let {
            readFirstNonBlank(it, "name", "display_name", "displayName", "label")
        }.orEmpty().ifBlank { rawIdOrName.trim() }

        val rawId = specObj?.let {
            readFirstNonBlank(it, "id", "character_id", "characterId")
        }.orEmpty().ifBlank { rawIdOrName.trim() }

        val canonicalBuiltInId = resolveBuiltInOrLoreCharacterIdOrNull(rawId)
            ?: resolveBuiltInOrLoreCharacterIdOrNull(rawName)

        val existingCustom = existingCustomRigs.firstOrNull {
            it.id.equals(rawId, ignoreCase = true) ||
                it.id.equals(normalizeCharacterId(rawId), ignoreCase = true) ||
                it.name.equals(rawName, ignoreCase = true)
        }

        val baseRig: CharacterRig = when {
            existingCustom != null -> existingCustom
            canonicalBuiltInId != null -> CharacterCatalog.findById(canonicalBuiltInId, existingCustomRigs)
            else -> synthesizeBrandNewProceduralRig(
                id = normalizeCharacterId(rawId.ifBlank { rawName }),
                displayName = formatDisplayName(rawName.ifBlank { rawId }),
                specObj = specObj
            )
        }

        if (specObj == null) {
            return baseRig
        }

        // Apply any explicit JSON color, attire, headgear, glasses, or tag overrides cleanly
        return applyJsonSpecOverrides(baseRig, specObj)
    }

    /**
     * Reads `"props"`, `"assets"`, `"stage_objects"`, `"stageObjects"`, and `"prop"` from a cue/scene
     * JSON object without requiring any external files.
     *
     * Returns `Pair(handPropIdOrNull, stageObjectIds)`.
     */
    fun extractPropsAndAssetsFromCue(obj: JSONObject): Pair<String?, List<String>> {
        val stageItems = linkedSetOf<String>()
        var handProp: String? = null

        // Single hand prop field: `prop` / `prop_id` / `propId`
        val rawSingleProp = readFirstNonBlank(obj, "prop", "prop_id", "propId")
        if (rawSingleProp.isNotBlank() && !isEmptyToken(rawSingleProp)) {
            handProp = resolveKnownPropOrProceduralId(rawSingleProp)
        }

        // Multi-asset arrays: `stage_objects`, `stageObjects`, `assets`, `props`
        val arrayKeys = listOf("stage_objects", "stageObjects", "assets", "props")
        for (key in arrayKeys) {
            val arr = obj.optJSONArray(key)
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val token = when (val entry = arr.opt(i)) {
                        is JSONObject -> readFirstNonBlank(entry, "id", "asset_id", "assetId", "type", "name", "prop")
                        else -> entry?.toString()?.trim().orEmpty()
                    }
                    if (token.isNotBlank() && !isEmptyToken(token)) {
                        val canonical = resolveKnownPropOrProceduralId(token)
                        if (canonical != null) {
                            // If `props` array contains a hand-held prop and no explicit single `prop` was set, bind handProp too
                            if (key == "props" && handProp == null && isHandPropId(canonical)) {
                                handProp = canonical
                            } else {
                                stageItems.add(canonical)
                            }
                        }
                    }
                }
            } else if (key == "assets" || key == "props") {
                val singleStr = obj.optString(key, "").trim()
                if (singleStr.isNotBlank() && !isEmptyToken(singleStr) && !singleStr.startsWith("[") && !singleStr.startsWith("{")) {
                    singleStr.split(',', ';').map { it.trim() }.filter { it.isNotBlank() && !isEmptyToken(it) }.forEach { tok ->
                        val canonical = resolveKnownPropOrProceduralId(tok)
                        if (canonical != null) {
                            if (key == "props" && handProp == null && isHandPropId(canonical)) {
                                handProp = canonical
                            } else {
                                stageItems.add(canonical)
                            }
                        }
                    }
                }
            }
        }

        return handProp to stageItems.toList()
    }

    /**
     * Extracts character IDs declared inside a cue/scene `"characters"` array (supports strings or objects).
     */
    fun extractSceneCharacterTokens(obj: JSONObject): List<String> {
        val arr = obj.optJSONArray("characters") ?: return emptyList()
        val result = linkedSetOf<String>()
        for (i in 0 until arr.length()) {
            val token = when (val entry = arr.opt(i)) {
                is JSONObject -> readFirstNonBlank(entry, "id", "character_id", "characterId", "name")
                else -> entry?.toString()?.trim().orEmpty()
            }
            if (token.isNotBlank() && !isEmptyToken(token)) {
                result.add(token)
            }
        }
        return result.toList()
    }

    /**
     * Pure-Kotlin `#RRGGBB` / `#AARRGGBB` hex color parser (zero Android framework dependency).
     */
    fun parseHexColorOrNull(raw: String?): Int? {
        val clean = raw?.trim()?.removePrefix("#")?.removePrefix("0x")?.removePrefix("0X") ?: return null
        if (clean.length != 6 && clean.length != 8) return null
        val parsed = clean.toLongOrNull(16) ?: return null
        return if (clean.length == 6) {
            (0xFF000000L or parsed).toInt()
        } else {
            parsed.toInt()
        }
    }

    /**
     * Checks whether a raw character name/ID maps to an existing built-in Phulera/Catalog character.
     * Returns `null` for brand-new custom JSON characters so we can spawn a procedural avatar for them!
     */
    fun resolveBuiltInOrLoreCharacterIdOrNull(rawToken: String?): String? {
        val trimmed = rawToken?.trim().orEmpty()
        if (trimmed.isBlank() || isEmptyToken(trimmed)) return null
        val compact = normalizeCharacterId(trimmed)
        if (compact in GENERIC_SKIP_TOKENS) return null

        // 1. Direct PhuleraLoreEngine alias match (all 12 core Phulera cast + Hindi/English aliases)
        PhuleraLoreEngine.resolveCanonicalCharacterId(trimmed)?.let { return it }

        // 2. Direct built-in CharacterCatalog ID or exact name match
        CharacterCatalog.starterPack50.firstOrNull { rig ->
            rig.id.equals(trimmed, ignoreCase = true) ||
                rig.id.equals(compact, ignoreCase = true) ||
                rig.name.equals(trimmed, ignoreCase = true)
        }?.let { return it.id }

        // 3. Common built-in archetype aliases already modeled in CharacterCatalog
        val lower = trimmed.lowercase()
        return when {
            "bablu" in lower -> "bablu"
            "chacha" in lower && ("sharma" in lower || lower == "chacha") -> "sharma_chacha"
            "dadi" in lower || "daadi" in lower -> "dadi_ji"
            "reporter" in lower || "patrakar" in lower -> "reporter"
            "sarpanch" in lower -> "sarpanch_ji"
            "halwai" in lower || "chaiwala" in lower -> "chaiwala"
            "vidhayak" in lower || "mla" in lower -> "mla_sahab"
            "inspector" in lower || "daroga" in lower || "constable" in lower || "police" in lower -> "police_inspector"
            "doctor" in lower || "vaidya" in lower -> "doctor_sahab"
            "peon" in lower || "chaprasi" in lower -> "panchayat_peon"
            "gram_sevak" == compact || "gram sevak" in lower -> "gram_sevak"
            "bdo" in lower || "block_officer" == compact -> "bdo_sahab"
            else -> null
        }
    }

    private fun parseCharactersContainer(
        container: Any?,
        existingCustomRigs: List<CharacterRig>,
        generatedById: LinkedHashMap<String, CharacterRig>
    ) {
        when (container) {
            is JSONArray -> {
                for (i in 0 until container.length()) {
                    when (val entry = container.opt(i)) {
                        is JSONObject -> {
                            val idOrName = readFirstNonBlank(entry, "id", "character_id", "characterId", "name")
                            if (idOrName.isNotBlank() && !isEmptyToken(idOrName)) {
                                val rig = spawnProceduralRigForCharacter(idOrName, entry, existingCustomRigs)
                                generatedById[rig.id.lowercase()] = rig
                            }
                        }
                        is String -> {
                            val trimmed = entry.trim()
                            if (trimmed.isNotBlank() && !isEmptyToken(trimmed)) {
                                maybeSpawnNovelCharacter(trimmed, existingCustomRigs, generatedById)
                            }
                        }
                    }
                }
            }
            is JSONObject -> {
                val keys = container.keys()
                while (keys.hasNext()) {
                    val key = keys.next().trim()
                    if (key.isBlank() || isEmptyToken(key)) continue
                    val spec = container.optJSONObject(key)
                    if (spec != null) {
                        val rig = spawnProceduralRigForCharacter(key, spec, existingCustomRigs)
                        generatedById[rig.id.lowercase()] = rig
                    } else {
                        maybeSpawnNovelCharacter(key, existingCustomRigs, generatedById)
                    }
                }
            }
        }
    }

    private fun collectNovelCueCharacterTokens(
        obj: JSONObject,
        existingById: Map<String, CharacterRig>,
        generatedById: LinkedHashMap<String, CharacterRig>,
        register: (CharacterRig) -> Unit
    ) {
        val candidateFields = listOf(
            "left_character", "leftCharacter", "left",
            "right_character", "rightCharacter", "right",
            "listener", "listener_character", "listenerCharacter", "co_star",
            "active_speaker", "speaker", "speaker_id", "speakerId"
        )
        for (field in candidateFields) {
            val raw = readFirstNonBlank(obj, field)
            if (raw.isNotBlank() && !isEmptyToken(raw)) {
                maybeSpawnNovelCharacter(raw, existingById.values.toList(), generatedById, register)
            }
        }

        // Also inspect background_characters and custom_cast
        val bgChars = obj.optJSONArray("background_characters") ?: obj.optJSONArray("backgroundCharacters")
        if (bgChars != null) {
            for (i in 0 until bgChars.length()) {
                when (val item = bgChars.opt(i)) {
                    is JSONObject -> {
                        val tok = readFirstNonBlank(item, "id", "character_id", "characterId", "name", "speaker")
                        if (tok.isNotBlank() && !isEmptyToken(tok)) {
                            val hasCustomStyle = item.has("color") || item.has("attire") || item.has("outfit") || item.has("tags")
                            if (hasCustomStyle) {
                                register(spawnProceduralRigForCharacter(tok, item, existingById.values.toList()))
                            } else {
                                maybeSpawnNovelCharacter(tok, existingById.values.toList(), generatedById, register)
                            }
                        }
                    }
                    is String -> if (item.isNotBlank() && !isEmptyToken(item)) {
                        maybeSpawnNovelCharacter(item, existingById.values.toList(), generatedById, register)
                    }
                }
            }
        }

        val customCast = obj.optJSONArray("custom_cast") ?: obj.optJSONArray("customCast")
        if (customCast != null) {
            for (i in 0 until customCast.length()) {
                val item = customCast.optJSONObject(i) ?: continue
                val tok = readFirstNonBlank(item, "id", "character_id", "characterId", "name")
                if (tok.isNotBlank() && !isEmptyToken(tok)) {
                    maybeSpawnNovelCharacter(tok, existingById.values.toList(), generatedById, register)
                }
            }
        }
    }

    private fun maybeSpawnNovelCharacter(
        rawToken: String,
        existingCustomRigs: List<CharacterRig>,
        generatedById: LinkedHashMap<String, CharacterRig>,
        register: (CharacterRig) -> Unit = { generatedById[it.id.lowercase()] = it }
    ) {
        val cleaned = rawToken.trim()
        if (cleaned.isBlank() || isEmptyToken(cleaned)) return
        if (cleaned.lowercase() in GENERIC_SKIP_TOKENS) return

        // If already a built-in Phulera character, no synthetic override needed unless JSON specifies styling
        if (resolveBuiltInOrLoreCharacterIdOrNull(cleaned) != null) return

        val normalizedId = normalizeCharacterId(cleaned)
        if (normalizedId.isBlank() || normalizedId in GENERIC_SKIP_TOKENS) return
        if (generatedById.containsKey(normalizedId)) return
        if (existingCustomRigs.any { it.id.equals(normalizedId, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true) }) {
            return
        }

        register(synthesizeBrandNewProceduralRig(id = normalizedId, displayName = formatDisplayName(cleaned), specObj = null))
    }

    private fun synthesizeBrandNewProceduralRig(
        id: String,
        displayName: String,
        specObj: JSONObject?
    ): CharacterRig {
        val lowerCombined = buildTagBag(id, displayName, specObj)
        val hash = abs(id.hashCode())
        val palette = PROCEDURAL_PALETTES[hash % PROCEDURAL_PALETTES.size]

        val isFemale = containsAny(
            lowerCombined,
            "female", "woman", "saree", "sari", "devi", "didi", "chachi", "mausi", "bua", "bhabhi", "mata", "beti", "wife", "lady", "madam", "pallu"
        )
        val isPolice = containsAny(lowerCombined, "police", "inspector", "constable", "daroga", "thana", "khaki", "si_", "police_cap", "police-cap")
        val hasGamcha = containsAny(lowerCombined, "gamchha", "gamcha", "towel")
        val hasGlasses = containsAny(lowerCombined, "glasses", "chashma", "specs", "spectacles", "doctor", "master", "teacher", "accountant", "officer", "clerk")
        val isElder = containsAny(lowerCombined, "chacha", "tau", "dada", "dadi", "elder", "old", "baba", "pandit", "ji", "panch")
        val hasNehruJacket = containsAny(lowerCombined, "nehru", "jacket", "neta", "leader", "mantri", "minister", "pradhan")
        val hasPagdi = containsAny(lowerCombined, "pagdi", "pagri", "turban", "safa")
        val hasTopi = containsAny(lowerCombined, "topi", "gandhi_topi", "cap") && !isPolice
        val hasMuffler = containsAny(lowerCombined, "muffler", "scarf")

        val outfit = when {
            isFemale -> OutfitStyle.SAREE
            isPolice -> OutfitStyle.KHAKI_UNIFORM
            hasNehruJacket -> OutfitStyle.NEHRU_JACKET
            containsAny(lowerCombined, "vest", "baniyan") -> OutfitStyle.VEST_GAMCHA
            containsAny(lowerCombined, "shirt", "pant", "pants", "suit", "officer", "clerk", "teacher", "master", "doctor", "youth") -> OutfitStyle.SHIRT_PANTS
            containsAny(lowerCombined, "dhoti") -> OutfitStyle.KURTA_DHOTI
            else -> OutfitStyle.KURTA_PYJAMA
        }

        val headgear = when {
            isPolice -> Headgear.POLICE_CAP
            isFemale && containsAny(lowerCombined, "pallu", "ghoonghat", "saree", "devi", "chachi", "bua") -> Headgear.SAREE_PALLU
            hasPagdi -> Headgear.PAGDI_TURBAN
            hasGamcha -> Headgear.GAMCHA_HEAD
            hasTopi -> Headgear.GANDHI_TOPI
            hasMuffler -> Headgear.MUFFLER
            else -> Headgear.NONE
        }

        val hairStyle = when {
            isFemale -> HairStyle.BUN_SAREE
            isElder && hash % 2 == 0 -> HairStyle.GREY_ELDER
            isElder -> HairStyle.BALDING_SIDE
            containsAny(lowerCombined, "youth", "ladka", "boy", "student") -> HairStyle.SPIKY_YOUTH
            hash % 3 == 0 -> HairStyle.SLICK_BACK
            else -> HairStyle.SHORT_PARTED
        }

        val mustacheStyle = when {
            isFemale -> MustacheStyle.NONE
            containsAny(lowerCombined, "beard", "dadhi") -> MustacheStyle.FULL_BEARD
            containsAny(lowerCombined, "handlebar", "thakur", "police", "daroga") -> MustacheStyle.HANDLEBAR
            containsAny(lowerCombined, "mustache", "mooch") -> MustacheStyle.BUSHY
            isElder -> MustacheStyle.BUSHY
            hash % 3 == 0 -> MustacheStyle.STUBBLE
            hash % 3 == 1 -> MustacheStyle.PENCIL
            else -> MustacheStyle.NONE
        }

        val primaryColor = if (isPolice) 0xFFC2A366.toInt() else palette.primaryCloth
        val secondaryColor = if (isPolice) 0xFF8C7341.toInt() else palette.secondaryCloth
        val accentColor = if (isPolice) 0xFFB71C1C.toInt() else palette.accent
        val hairColor = if (isElder) 0xFFBDBDBD.toInt() else 0xFF212121.toInt()

        val role = specObj?.let { readFirstNonBlank(it, "role", "archetype") }.orEmpty()
            .ifBlank { if (isFemale) "Phulera Villager" else if (isPolice) "Police Officer" else "Phulera Resident" }

        return CharacterRig(
            id = id,
            name = displayName,
            role = role,
            archetype = "Procedural JSON Cast",
            skinTone = palette.skinTone,
            primaryClothColor = primaryColor,
            secondaryClothColor = secondaryColor,
            accentColor = accentColor,
            hairColor = hairColor,
            hairStyle = hairStyle,
            headgear = headgear,
            mustacheStyle = mustacheStyle,
            outfitStyle = outfit,
            hasGlasses = hasGlasses,
            isFemale = isFemale,
            heightScale = if (isFemale) 0.94f else 1.0f,
            widthScale = if (isFemale) 0.92f else 1.0f,
            voicePitch = if (isFemale) 1.24f else 0.96f,
            voiceRate = 1.0f,
            defaultPropId = null,
            parts = RigPartSlots(
                torso = "torso_${outfit.name.lowercase()}",
                handProp = null
            ),
            isCustomImported = true
        )
    }

    private fun applyJsonSpecOverrides(base: CharacterRig, spec: JSONObject): CharacterRig {
        val tagBag = buildTagBag(base.id, base.name, spec)

        // Palette array or explicit color hexes
        val paletteArr = spec.optJSONArray("palette") ?: spec.optJSONArray("colors")
        val primaryHex = readFirstNonBlank(spec, "color", "primary_color", "primaryColor", "cloth_color", "clothColor")
            .ifBlank { paletteArr?.optString(0, "").orEmpty() }
        val secondaryHex = readFirstNonBlank(spec, "secondary_color", "secondaryColor", "pants_color", "pantsColor")
            .ifBlank { paletteArr?.optString(1, "").orEmpty() }
        val accentHex = readFirstNonBlank(spec, "accent_color", "accentColor")
            .ifBlank { paletteArr?.optString(2, "").orEmpty() }
        val skinHex = readFirstNonBlank(spec, "skin_tone", "skinTone", "skin_color", "skinColor")
        val hairHex = readFirstNonBlank(spec, "hair_color", "hairColor")

        val resolvedPrimary = parseHexColorOrNull(primaryHex) ?: base.primaryClothColor
        val resolvedSecondary = parseHexColorOrNull(secondaryHex) ?: base.secondaryClothColor
        val resolvedAccent = parseHexColorOrNull(accentHex) ?: base.accentColor
        val resolvedSkin = parseHexColorOrNull(skinHex) ?: base.skinTone
        val resolvedHair = parseHexColorOrNull(hairHex) ?: base.hairColor

        val rawAttire = readFirstNonBlank(spec, "attire", "outfit", "outfit_style", "outfitStyle").lowercase()
        val resolvedOutfit = when {
            "saree" in rawAttire || "sari" in rawAttire || "saree" in tagBag -> OutfitStyle.SAREE
            "khaki" in rawAttire || "police" in rawAttire || "uniform" in rawAttire -> OutfitStyle.KHAKI_UNIFORM
            "nehru" in rawAttire || "jacket" in rawAttire -> OutfitStyle.NEHRU_JACKET
            "dhoti" in rawAttire -> OutfitStyle.KURTA_DHOTI
            "vest" in rawAttire || "baniyan" in rawAttire -> OutfitStyle.VEST_GAMCHA
            "shirt" in rawAttire || "pant" in rawAttire || "formal" in rawAttire -> OutfitStyle.SHIRT_PANTS
            "kurta" in rawAttire -> OutfitStyle.KURTA_PYJAMA
            else -> base.outfitStyle
        }

        val resolvedHeadgear = when {
            containsAny(tagBag, "police-cap", "police_cap", "police cap") -> Headgear.POLICE_CAP
            containsAny(tagBag, "gamchha", "gamcha") -> Headgear.GAMCHA_HEAD
            containsAny(tagBag, "pagdi", "pagri", "turban") -> Headgear.PAGDI_TURBAN
            containsAny(tagBag, "gandhi_topi", "gandhi-topi", "topi") -> Headgear.GANDHI_TOPI
            containsAny(tagBag, "saree_pallu", "pallu") -> Headgear.SAREE_PALLU
            containsAny(tagBag, "muffler") -> Headgear.MUFFLER
            else -> base.headgear
        }

        val explicitGlasses: Boolean? = when {
            spec.has("glasses") -> spec.optBoolean("glasses", base.hasGlasses)
            spec.has("has_glasses") -> spec.optBoolean("has_glasses", base.hasGlasses)
            spec.has("hasGlasses") -> spec.optBoolean("hasGlasses", base.hasGlasses)
            containsAny(tagBag, "glasses", "chashma", "specs", "spectacles") -> true
            else -> null
        }

        val explicitFemale: Boolean? = when {
            spec.has("is_female") -> spec.optBoolean("is_female", base.isFemale)
            spec.has("isFemale") -> spec.optBoolean("isFemale", base.isFemale)
            readFirstNonBlank(spec, "gender").equals("female", ignoreCase = true) -> true
            readFirstNonBlank(spec, "gender").equals("male", ignoreCase = true) -> false
            resolvedOutfit == OutfitStyle.SAREE -> true
            else -> null
        }

        val resolvedIsFemale = explicitFemale ?: base.isFemale
        val resolvedHairStyle = if (resolvedIsFemale && base.hairStyle != HairStyle.BUN_SAREE) {
            HairStyle.BUN_SAREE
        } else {
            base.hairStyle
        }
        val resolvedMustache = when {
            resolvedIsFemale -> MustacheStyle.NONE
            containsAny(tagBag, "full_beard", "beard") -> MustacheStyle.FULL_BEARD
            containsAny(tagBag, "handlebar") -> MustacheStyle.HANDLEBAR
            containsAny(tagBag, "mustache", "mooch") && base.mustacheStyle == MustacheStyle.NONE -> MustacheStyle.BUSHY
            else -> base.mustacheStyle
        }

        val customName = readFirstNonBlank(spec, "name", "display_name", "displayName").ifBlank { base.name }
        val customRole = readFirstNonBlank(spec, "role").ifBlank { base.role }
        val customProp = readFirstNonBlank(spec, "default_prop", "defaultProp", "prop")
            .takeIf { it.isNotBlank() && !isEmptyToken(it) }
            ?.let { resolveKnownPropOrProceduralId(it) }
            ?: base.defaultPropId

        return base.copy(
            name = customName,
            role = customRole,
            skinTone = resolvedSkin,
            primaryClothColor = resolvedPrimary,
            secondaryClothColor = resolvedSecondary,
            accentColor = resolvedAccent,
            hairColor = resolvedHair,
            hairStyle = resolvedHairStyle,
            headgear = resolvedHeadgear,
            mustacheStyle = resolvedMustache,
            outfitStyle = resolvedOutfit,
            hasGlasses = explicitGlasses ?: base.hasGlasses,
            isFemale = resolvedIsFemale,
            defaultPropId = customProp,
            parts = base.parts.copy(torso = "torso_${resolvedOutfit.name.lowercase()}", handProp = customProp),
            isCustomImported = true
        )
    }

    private fun buildTagBag(id: String, name: String, spec: JSONObject?): String {
        val sb = StringBuilder()
        sb.append(id.lowercase()).append(' ').append(name.lowercase())
        if (spec != null) {
            listOf("attire", "outfit", "outfit_style", "headgear", "role", "archetype", "style", "gender", "mustache").forEach { key ->
                val v = spec.optString(key, "").trim()
                if (v.isNotBlank()) sb.append(' ').append(v.lowercase())
            }
            listOf("tags", "accessories", "features").forEach { arrKey ->
                val arr = spec.optJSONArray(arrKey)
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val tok = arr.optString(i, "").trim()
                        if (tok.isNotBlank()) sb.append(' ').append(tok.lowercase())
                    }
                } else {
                    val str = spec.optString(arrKey, "").trim()
                    if (str.isNotBlank() && !str.startsWith("[")) {
                        sb.append(' ').append(str.lowercase())
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun resolveKnownPropOrProceduralId(raw: String): String? {
        val token = raw.trim().lowercase()
        if (token.isBlank() || isEmptyToken(token)) return null
        val normalized = token.replace('-', '_').replace(' ', '_')
        AssetRegistry.props.firstOrNull { it.id.equals(normalized, ignoreCase = true) }?.let { return it.id }
        ScriptEntityDetector.resolveExplicitPropOrAssetId(raw)?.let { return it }
        val customNorm = CustomAssetRepository.normalizeAssetId(raw)
        return customNorm.takeIf { it.length in 2..48 }
    }

    private fun isHandPropId(canonicalId: String): Boolean {
        return AssetRegistry.props.any { it.id.equals(canonicalId, ignoreCase = true) }
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean {
        return needles.any { haystack.contains(it) }
    }

    private fun isEmptyToken(raw: String): Boolean {
        val t = raw.trim().lowercase()
        return t.isEmpty() || t == "none" || t == "null" || t == "empty" || t == "no"
    }

    private fun readFirstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                val value = obj.opt(key)?.toString()?.trim().orEmpty()
                if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                    return value
                }
            }
        }
        return ""
    }

    fun normalizeCharacterId(raw: String): String {
        return raw.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097F]+"), "_")
            .trim('_')
            .take(40)
    }

    private fun formatDisplayName(raw: String): String {
        val cleaned = raw.trim().replace('_', ' ').replace('-', ' ').replace(Regex("\\s+"), " ")
        return cleaned.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            .ifBlank { "Villager" }
    }
}
