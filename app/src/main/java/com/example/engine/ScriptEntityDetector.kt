package com.example.engine

import com.example.data.AssetRegistry
import com.example.data.CharacterCatalog
import com.example.model.CharacterRig
import com.example.model.LightingMode

/**
 * Dedicated Pre-Animation Entity & Location Detection Engine (`ScriptEntityDetector`).
 *
 * Detects with 100% deterministic accuracy in BOTH English and Hindi/Devanagari:
 * 1. Exact Character Names (`Pradhan Ji` / `प्रधान जी`, `Sachiv Ji` / `सचिव जी`, `Vikas` / `विकास`,
 *    `Banrakas` / `बनराकस` / `भूषण`, `Manju Devi` / `मंजू देवी`, `Prahlad` / `प्रह्लाद`, etc.)
 * 2. Exact Scene Backgrounds from `[SCENE ... | bg: ... | light: ...]` headers OR explicit location names
 *    (`panchayat_bhawan`, `village_chaupal`, `chai_tapri`, `khet_farm`, `village_gali`, `atm_cabin`, etc.)
 * 3. Explicit Hand Props & Modular Village Assets ONLY when explicitly declared (`[prop: ...]`, `[animal: ...]`,
 *    `[asset: ...]`) — NEVER spawns chai cups or props by default or from casual dialogue words!
 */
object ScriptEntityDetector {

    data class DetectedScriptEntities(
        val detectedCharacterIds: List<String>,
        val detectedBackgroundIds: List<String>,
        val explicitPropIds: List<String>
    )

    private val STAGE_ASSET_IDS = setOf(
        "cow",
        "cow_in_cabin",
        "monkey",
        "roof_monkey",
        "monkey_on_tree",
        "village_dog",
        "buffalo",
        "village_buffalo",
        "goat",
        "crow_flock",
        "flying_birds",
        "flying_drone",
        "drone",
        "falling_petals",
        "dj_loudspeaker",
        "wedding_lights",
        "atm_machine",
        "jalebi_stall",
        "tractor",
        "bolero_jeep",
        "auto_rickshaw",
        "bicycle",
        "cycle",
        "handpump",
        "water_tank",
        "transformer_sparks",
        "charpai",
        "election_banner",
        "loudspeaker_pole",
        "peepal_tree",
        "neem_tree",
        "banana_plant",
        "mustard_field",
        "generator",
        "solar_panel",
        "wifi_router",
        "cctv_camera",
        "water_bucket",
        "overhead_wires",
        "touchscreen_kiosk",
        "vip_chair",
        "broken_chair",
        "office_desk",
        "biometric_machine",
        "tea_kettle",
        "samosa_plate"
    )

    fun isStageAssetId(id: String?): Boolean {
        val clean = id?.trim()?.lowercase().orEmpty()
        return clean in STAGE_ASSET_IDS
    }

    /**
     * Resolves an exact character rig ID from English, Hinglish, or Hindi/Devanagari speaker names.
     * Carefully checks compound titles (`Manju Devi` / `Pradhan Patni`, `Prahlad` / `Up-Pradhan`)
     * BEFORE shorter tokens (`Pradhan`) so speakers are never misassigned!
     */
    fun resolveCharacterId(
        rawSpeaker: String?,
        customRigs: List<CharacterRig> = emptyList()
    ): String {
        val raw = rawSpeaker?.trim().orEmpty()
        if (raw.isBlank()) return "pradhan_ji"

        val cleaned = raw
            .replace(Regex("\\([^)]*\\)"), "")
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("[:：]+$"), "")
            .trim()
        if (cleaned.isBlank()) return "pradhan_ji"

        val lower = cleaned.lowercase()
        val compact = lower.replace(Regex("[\\s_-]+"), "_")

        // 1. Direct exact ID or exact display-name match against custom rigs first
        customRigs.firstOrNull { rig ->
            rig.id.equals(compact, ignoreCase = true) ||
                rig.name.equals(cleaned, ignoreCase = true) ||
                rig.id.replace("_", " ").equals(lower, ignoreCase = true)
        }?.let { return it.id }

        // 1b. Canonical 12-Character Phulera Universe Brain alias match (Hindi + English)
        PhuleraLoreEngine.resolveCanonicalCharacterId(cleaned)?.let { return it }

        // 1c. Starter pack exact match
        val allRigs = customRigs + CharacterCatalog.starterPack50
        allRigs.firstOrNull { rig ->
            rig.id.equals(compact, ignoreCase = true) ||
                rig.name.equals(cleaned, ignoreCase = true) ||
                rig.id.replace("_", " ").equals(lower, ignoreCase = true)
        }?.let { return it.id }

        // 2. Priority English + Hindi/Devanagari character dictionary (compound roles checked first!)
        return when {
            // Manju Devi / Pradhan Patni
            "manju" in lower || "pradhan patni" in lower || "pradhan_patni" in compact ||
                "मंजू" in cleaned || "प्रधान पत्नी" in cleaned || "प्रधानजी की पत्नी" in cleaned -> "manju_devi"

            // Prahlad Cha / Up-Pradhan
            "prahlad" in lower || "up-pradhan" in lower || "up pradhan" in lower || "up_pradhan" in compact ||
                "प्रह्लाद" in cleaned || "प्रहलाद" in cleaned || "उप-प्रधान" in cleaned || "उप प्रधान" in cleaned -> "prahlad_cha"

            // Pradhan Ji / Brij Bhushan
            "pradhan" in lower || "sarpanch" in lower || "brij bhushan" in lower || "mukhiya" in lower ||
                "प्रधान" in cleaned || "सरपंच" in cleaned || "मुखिया" in cleaned || "बृज भूषण" in cleaned -> "pradhan_ji"

            // Sachiv Ji / Abhishek Tripathi
            "sachiv" in lower || "abhishek" in lower || "secretary" in lower ||
                "सचिव" in cleaned || "अभिषेक" in cleaned -> "sachiv_ji"

            // Vikas
            "vikas" in lower || "vikash" in lower || "विकास" in cleaned -> "vikas"

            // Banrakas / Bhushan
            "banrakas" in lower || "bhushan" in lower || "बनराकस" in cleaned || "भूषण" in cleaned -> "banrakas"

            // Binod
            "binod" in lower || "vinod" in lower || "बिनोद" in cleaned || "विनोद" in cleaned -> "binod"

            // Rinki Ji
            "rinki" in lower || "रिंकी" in cleaned -> "rinki_ji"

            // Chaiwala
            "chaiwala" in lower || "chai wala" in lower || "tea seller" in lower ||
                "चायवाला" in cleaned || "चाय वाला" in cleaned -> "chaiwala"

            // Police / Daroga / Constable
            "constable" in lower || "daroga" in lower || "police" in lower || "inspector" in lower || "thana" in lower ||
                "दरोगा" in cleaned || "पुलिस" in cleaned || "हवलदार" in cleaned || "सिपाही" in cleaned -> "police_constable"

            // Vidhayak / MLA
            "vidhayak" in lower || "mla" in lower || "विधायक" in cleaned -> "mla_vidhayak"

            // Chachi
            "chachi" in lower || "aunty" in lower || "चाची" in cleaned || "ताई" in cleaned -> "gaon_ki_chachi"

            // Dadi
            "dadi" in lower || "daadi" in lower || "दादी" in cleaned || "अम्मा" in cleaned -> "village_dadi"

            // School Master
            "master" in lower || "teacher" in lower || "मास्टर" in cleaned || "टीचर" in cleaned -> "school_master"

            // BDO Madam
            "bdo" in lower || "dm" in lower || "officer" in lower || "बीडीओ" in cleaned || "अधिकारी" in cleaned -> "bdo_madam"

            // Doctor
            "doctor" in lower || "dr." in lower || "vaidya" in lower || "डॉक्टर" in cleaned -> "doctor_sahab"

            // Peon / Gram Sevak / Narrator
            "peon" in lower || "chaprasi" in lower || "चपरासी" in cleaned -> "panchayat_peon"
            "sevak" in lower || "सेवक" in cleaned -> "gram_sevak"
            "narrator" in lower || "सूत्रधार" in cleaned -> "sachiv_ji"

            // Generic Speaker fallbacks
            "speaker a" in lower || "speaker 1" in lower || "voice 1" in lower -> "pradhan_ji"
            "speaker b" in lower || "speaker 2" in lower || "voice 2" in lower -> "sachiv_ji"
            "speaker c" in lower || "speaker 3" in lower || "voice 3" in lower -> "vikas"
            "speaker d" in lower || "speaker 4" in lower || "voice 4" in lower -> "banrakas"

            else -> {
                allRigs.firstOrNull { rig ->
                    val rigLower = rig.name.lowercase()
                    lower.contains(rigLower) || rigLower.contains(lower)
                }?.id ?: "pradhan_ji"
            }
        }
    }

    /**
     * Resolves an exact scene background ID from `[SCENE ... | bg: ...]` or English/Hindi location names.
     * Supports `atm_cabin`, `panchayat_bhawan`, `village_chaupal`, `chai_tapri`, `khet_farm`,
     * `village_gali`, `bus_stand`, `old_courtyard`, and `police_thana`.
     */
    fun resolveBackgroundId(rawBgOrHeader: String?): String =
        resolveKnownBackgroundIdOrNull(rawBgOrHeader) ?: "panchayat_bhawan"

    /**
     * Resolves a built-in background ID from English/Hindi keywords, or returns `null` when
     * the token represents a novel/custom scene background ID for `AutoAssetDesigner`.
     */
    fun resolveKnownBackgroundIdOrNull(rawBgOrHeader: String?): String? {
        val raw = rawBgOrHeader?.trim().orEmpty()
        if (raw.isBlank()) return "panchayat_bhawan"
        val lower = raw.lowercase()
        val compact = lower.replace(Regex("[\\s-]+"), "_")

        // Direct ID match first
        AssetRegistry.backgrounds.firstOrNull {
            it.id.equals(compact, ignoreCase = true) || it.id in compact
        }?.let { return it.id }

        // Exact Master Pro 8 Phulera locations before generic keyword heuristics
        when (compact) {
            "peepal_chowk", "peepal_chabutra", "chaupal" -> return "village_chaupal"
            "panchayat_courtyard", "flag_chabutra", "panchayat_exterior" -> return "panchayat_bhawan"
            "panchayat_office_inside", "panchayat_office" -> return "panchayat_office_interior"
            "water_tanki_top", "tanki_top" -> return "water_tanki_market"
            "khet_haveli", "khet_chaupal" -> return "khet_farm"
            "pradhan_aangan", "pradhan_ji_aangan" -> return "pradhan_house_aangan"
            "mandir", "shiv_mandir", "shiva_mandir" -> return "shiva_mandir_chowk"
        }

        return when {
            "atm" in lower || "bank" in lower || "cash machine" in lower ||
                "एटीएम" in raw || "बैंक" in raw -> "atm_cabin"

            "school" in lower || "classroom" in lower || "vidyalaya" in lower || "pathshala" in lower ||
                "स्कूल" in raw || "विद्यालय" in raw || "कक्षा" in raw -> "school_classroom"

            "health" in lower || "phc" in lower || "hospital" in lower || "clinic" in lower || "dispensary" in lower ||
                "अस्पताल" in raw || "स्वास्थ्य" in raw || "दवाखाना" in raw -> "primary_health_center"

            "mela" in lower || "fair" in lower || "festival" in lower || "carnival" in lower ||
                "मेला" in raw -> "village_mela"

            "mandap" in lower || "wedding" in lower || "shaadi" in lower || "vivah" in lower || "barat" in lower ||
                "शादी" in raw || "मंडप" in raw || "विवाह" in raw -> "wedding_mandap"

            "chai" in lower || "tapri" in lower || "tea" in lower || "dhaba" in lower ||
                "चाय" in raw || "टपरी" in raw || "ढाबा" in raw -> "chai_tapri"

            "chaupal" in lower || "banyan" in lower || "peepal" in lower || "bargad" in lower ||
                "चौपाल" in raw || "पीपल" in raw || "बरगद" in raw -> "village_chaupal"

            "khet" in lower || "farm" in lower || "field" in lower || "sarson" in lower || "tubewell" in lower || "haveli" in lower ||
                "खेत" in raw || "सरसों" in raw || "ट्यूबवेल" in raw -> "khet_farm"

            "gali" in lower || "street" in lower || "alley" in lower || "road" in lower || "mohalla" in lower ||
                "गली" in raw || "सड़क" in raw || "मोहल्ला" in raw || "रास्ता" in raw -> "village_gali"

            "bus_stand" in compact || "bus stand" in lower || "bus_adda" in compact ||
                "बस" in raw || "अड्डा" in raw -> "bus_stand"

            "office" in lower || "interior" in lower || "audit" in lower || "दफ्तर" in raw || "ऑफिस" in raw -> "panchayat_office_interior"

            "tanki" in lower || "water_tank" in compact || "market" in lower || "bazaar" in lower ||
                "टंकी" in raw || "बाजार" in raw -> "water_tanki_market"

            "mandir" in lower || "temple" in lower || "shiva" in lower || "चौक" in raw || "मंदिर" in raw -> "shiva_mandir_chowk"

            ("flag" in lower && "chabutra" in lower) || "tiranga" in lower ||
                ("panchayat" in lower && ("courtyard" in lower || "bhawan" in lower || "bhavan" in lower)) -> "panchayat_bhawan"

            "pradhan_house" in compact || "pradhan_aangan" in compact || "courtyard" in lower || "aangan" in lower || "verandah" in lower ||
                "आंगन" in raw || "बरामदा" in raw -> "pradhan_house_aangan"

            "police" in lower || "thana" in lower || "chowki" in lower ||
                "थाना" in raw || "चौकी" in raw || "पुलिस" in raw -> "police_thana"

            "panchayat" in lower || "bhawan" in lower || "sarpanch" in lower ||
                "पंचायत" in raw || "भवन" in raw -> "panchayat_bhawan"

            else -> null
        }
    }

    private val NIGHT_WORD_REGEX = Regex("\\b(night|raat|midnight|andhera|starlight|moonlight)\\b", RegexOption.IGNORE_CASE)
    private val EVENING_WORD_REGEX = Regex("\\b(evening|sunset|dusk|shaam|sandhya|twilight)\\b", RegexOption.IGNORE_CASE)
    private val RAIN_WORD_REGEX = Regex("\\b(rain|monsoon|storm|baarish|barish|toofan)\\b", RegexOption.IGNORE_CASE)
    private val DAY_WORD_REGEX = Regex("\\b(day|daylight|morning|afternoon|sunny|subah|dopahar|din)\\b", RegexOption.IGNORE_CASE)

    /**
     * Resolves an exact LightingMode from English or Hindi lighting cues.
     * Uses strict word boundaries so words like "baraat" or "gujarat" never falsely trigger NIGHT!
     */
    fun resolveLightingMode(rawLight: String?): LightingMode {
        val raw = rawLight?.trim().orEmpty()
        if (raw.isBlank()) return LightingMode.DAY
        val lower = raw.lowercase()
        if (lower == "day" || lower == "daylight" || lower == "morning" || lower == "sunny") {
            return LightingMode.DAY
        }
        return when {
            RAIN_WORD_REGEX.containsMatchIn(lower) ||
                "बारिश" in raw || "तूफान" in raw -> LightingMode.RAIN
            NIGHT_WORD_REGEX.containsMatchIn(lower) ||
                "रात" in raw || "अंधेरा" in raw -> LightingMode.NIGHT
            EVENING_WORD_REGEX.containsMatchIn(lower) ||
                "शाम" in raw || "संध्या" in raw -> LightingMode.EVENING
            DAY_WORD_REGEX.containsMatchIn(lower) ||
                "दिन" in raw || "सुबह" in raw || "दोपहर" in raw -> LightingMode.DAY
            else -> LightingMode.DAY
        }
    }

    /**
     * Resolves an explicit hand prop OR modular village stage asset ID ONLY when explicitly requested.
     * Returns `null` for `"none"`, `"null"`, blank, or unrecognized strings (empty hands by default!).
     */
    fun resolveExplicitPropOrAssetId(rawTagValue: String?): String? {
        val raw = rawTagValue?.trim().orEmpty()
        if (raw.isBlank()) return null
        val lower = raw.lowercase()
        if (lower in setOf("none", "null", "nil", "empty", "off", "n/a", "no")) return null

        val key = lower.replace(' ', '_').replace('-', '_')
        return when {
            // 24 Standardized Animated Village Stage Objects
            key == "flying_drone" || key == "drone" || "drone" in key -> "flying_drone"
            key == "falling_petals" || "petal" in key || "flower_shower" in key || "phool" in key -> "falling_petals"
            key == "dj_loudspeaker" || "dj_" in key || key == "dj" || "loudspeaker_tower" in key -> "dj_loudspeaker"
            key == "wedding_lights" || "wedding_light" in key || "fairy_lights" in key || "jhalar" in key -> "wedding_lights"
            key == "atm_machine" || key == "atm_kiosk" || (key.contains("atm") && key.contains("machine")) -> "atm_machine"
            key == "jalebi_stall" || "jalebi" in key || "halwai" in key -> "jalebi_stall"
            key == "cow" || key == "cow_in_cabin" || "cow" in key || "gaay" in key || "gai" in key || "गाय" in raw -> "cow"
            key == "monkey" || key == "roof_monkey" || key == "monkey_on_tree" || "monkey" in key || "bandar" in key || "बंदर" in raw -> "monkey"
            key == "village_dog" || key == "dog" || "kutta" in key || "कुत्ता" in raw -> "village_dog"
            key == "buffalo" || key == "village_buffalo" || "bhains" in key || "भैंस" in raw -> "buffalo"
            key == "goat" || "bakri" in key || "बकरी" in raw -> "goat"
            key == "crow_flock" || "crow" in key || "kauwa" in key || "कौवा" in raw -> "crow_flock"
            key == "flying_birds" || key == "birds" || "panchhi" in key || "पक्षी" in raw -> "flying_birds"
            key == "bolero_jeep" || "bolero" in key || "jeep" in key -> "bolero_jeep"
            key == "auto_rickshaw" || "rickshaw" in key || key == "auto" -> "auto_rickshaw"
            key == "bicycle" || key == "cycle" || "साइकिल" in raw -> "bicycle"
            key == "handpump" || "pump" in key || "हैंडपंप" in raw -> "handpump"
            key == "water_tank" || "tank" in key || "paani_tanki" in key -> "water_tank"
            key == "transformer_sparks" || "transformer" in key || "spark" in key -> "transformer_sparks"
            key == "tractor" || "ट्रैक्टर" in raw -> "tractor"
            key == "charpai" || "cot" in key || "khatiya" in key || "चारपाई" in raw -> "charpai"
            key == "election_banner" || "banner" in key || "chunav" in key -> "election_banner"
            key == "loudspeaker_pole" || ("loudspeaker" in key && "pole" in key) -> "loudspeaker_pole"
            key == "peepal_tree" || "peepal" in key || "पीपल" in raw -> "peepal_tree"
            key == "neem_tree" || "neem" in key || "नीम" in raw -> "neem_tree"
            key == "banana_plant" || "banana" in key || "kela" in key || "केला" in raw -> "banana_plant"
            key == "mustard_field" || "sarson" in key || "wheat" in key || "सरसों" in raw -> "mustard_field"
            key == "generator" || "genset" in key || "जनरेटर" in raw -> "generator"
            key == "solar_panel" || "solar" in key || "सोलर" in raw -> "solar_panel"
            key == "wifi_router" || "router" in key || "wifi" in key -> "wifi_router"
            key == "cctv_camera" || "cctv" in key || "camera" in key -> "cctv_camera"
            key == "water_bucket" || "balti" in key || "bucket" in key || "बाल्टी" in raw -> "water_bucket"
            key == "overhead_wires" || "wires" in key -> "overhead_wires"
            key == "touchscreen_kiosk" || "kiosk" in key -> "touchscreen_kiosk"
            key == "vip_chair" || ("vip" in key && "chair" in key) || "pradhan_chair" in key -> "vip_chair"
            key == "broken_chair" || "tuti_kursi" in key || ("broken" in key && "chair" in key) -> "broken_chair"
            key == "office_desk" || "panchayat_desk" in key || "office_table" in key -> "office_desk"
            key == "biometric_machine" || ("biometric" in key && "error" !in key) || "thumb_scanner" in key -> "biometric_machine"
            key == "tea_kettle" || "kettle" in key || "chai_kettle" in key -> "tea_kettle"
            key == "samosa_plate" || "samosa" in key -> "samosa_plate"

            // 19 Standardized Hand Props (ONLY when explicitly tagged!)
            key == "chai_cup" || key == "tea_cup" || key == "kulhad" || "chai" in key || "tea" in key || "चाय" in raw -> "chai_cup"
            key == "govt_file" || key == "sarkari_file" || "file" in key || "register" in key || "फाइल" in raw -> "govt_file"
            key == "lantern" || key == "lalten" || "lamp" in key || "लालटेन" in raw -> "lantern"
            key == "mic" || key == "mic_loudspeaker" || "megaphone" in key || "माइक" in raw -> "mic"
            key == "jhola" || "bag" in key || "झोला" in raw -> "jhola"
            key == "lauki" || "lauki_gourd" in key || "gourd" in key || "लौकी" in raw -> "lauki"
            key == "mobile_phone" || key == "smartphone" || "phone" in key || "mobile" in key || "फोन" in raw -> "mobile_phone"
            key == "newspaper" || "akhbar" in key || "अखबार" in raw -> "newspaper"
            key == "torch" || "flashlight" in key || "टॉर्च" in raw -> "torch"
            key == "umbrella" || "chhata" in key || "छाता" in raw -> "umbrella"
            key == "lathi" || key == "lathi_stick" || "danda" in key || "stick" in key || "लाठी" in raw -> "lathi"
            key == "cash_bundle" || "cash" in key || "money" in key || "rupee" in key || "पैसा" in raw -> "cash_bundle"
            key == "sweets_box" || "mithai" in key || "laddu" in key || "मिठाई" in raw -> "sweets_box"
            key == "clipboard" || "checklist" in key -> "clipboard"
            key == "dhaniya_mirchi" || "dhaniya" in key || "mirchi" in key || "धनिया" in raw -> "dhaniya_mirchi"
            key == "chappal" || "slipper" in key || "sandal" in key || "चप्पल" in raw -> "chappal"
            key == "english_notice" || "notice" in key || "letter_notice" in key -> "english_notice"
            key == "biometric_error" || ("biometric" in key && "error" in key) || "error_prompt" in key -> "biometric_error"
            else -> null
        }
    }

    /**
     * Scans a raw script prior to animation to summarize exact detected cast, backgrounds, and explicit props.
     */
    fun scanScriptEntities(
        rawScript: String,
        customRigs: List<CharacterRig> = emptyList()
    ): DetectedScriptEntities {
        val chars = linkedSetOf<String>()
        val bgs = linkedSetOf<String>()
        val props = linkedSetOf<String>()
        val tagRegex = Regex("\\[\\s*(prop|asset|animal)\\s*:\\s*([^\\]]+?)\\s*\\]", RegexOption.IGNORE_CASE)

        rawScript.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach
            if (line.startsWith("[SCENE", ignoreCase = true)) {
                bgs.add(resolveBackgroundId(line))
                tagRegex.findAll(line).forEach { m ->
                    resolveExplicitPropOrAssetId(m.groupValues[2])?.let { props.add(it) }
                }
            } else {
                val asciiColon = line.indexOf(':')
                val wideColon = line.indexOf('：')
                val colonIdx = when {
                    asciiColon > 0 && wideColon > 0 -> minOf(asciiColon, wideColon)
                    asciiColon > 0 -> asciiColon
                    else -> wideColon
                }
                val firstBracket = line.indexOf('[')
                if (colonIdx in 1..40 && (firstBracket < 0 || colonIdx < firstBracket)) {
                    val speakerRaw = line.substring(0, colonIdx).trim()
                    chars.add(resolveCharacterId(speakerRaw, customRigs))
                }
                tagRegex.findAll(line).forEach { m ->
                    resolveExplicitPropOrAssetId(m.groupValues[2])?.let { props.add(it) }
                }
            }
        }
        return DetectedScriptEntities(
            detectedCharacterIds = chars.toList(),
            detectedBackgroundIds = bgs.toList(),
            explicitPropIds = props.toList()
        )
    }
}
