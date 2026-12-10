package com.example.engine

import com.example.model.BlockingMode
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.ListenerReaction

/**
 * Panchayat Phulera Universe Brain (`PhuleraLoreEngine`).
 *
 * Provides pure-Kotlin, zero-allocation deterministic intelligence for:
 * 1. Canonical 12-character Phulera cast resolution across Hindi (Devanagari), Hinglish, and English aliases
 *    so episodes NEVER fall back to generic placeholders.
 * 2. Relationship & faction blocking rules (Pradhan Camp, Rival Clash, Banrakas + Binod/Madhav gossip,
 *    Sachiv Ji + Rinki golden-evening calm posture, and MLA/BDO/Police authority stances).
 * 3. Automatic story-to-location, lighting, seating, and prop routing when a scene background isn't
 *    manually locked in Edit Scene.
 */
object PhuleraLoreEngine {

    enum class PhuleraFaction {
        PRADHAN_CAMP,
        BANRAKAS_CAMP,
        OFFICIAL_AUTHORITY,
        VILLAGER_NEUTRAL
    }

    enum class RelationshipDynamic {
        PRADHAN_CAMP_WARM,
        RIVAL_CLASH,
        BANRAKAS_CONSPIRACY,
        SACHIV_RINKI_EVENING,
        AUTHORITY_FORMAL,
        STANDARD_VILLAGE
    }

    data class PhuleraCharacterProfile(
        val canonicalId: String,
        val displayName: String,
        val faction: PhuleraFaction,
        val defaultEmotion: Emotion,
        val defaultPropId: String?,
        val isAuthority: Boolean = false,
        val aliases: List<String> = emptyList()
    )

    data class RelationshipBlockingSpec(
        val dynamic: RelationshipDynamic,
        val worldSeparationUnits: Float,
        val blockingMode: BlockingMode,
        val preferredListenerReaction: ListenerReaction,
        val preferredLightingOverride: LightingMode? = null,
        val listenerEmotionHint: Emotion? = null,
        val speakerTensionBoost: Boolean = false
    )

    data class StoryLocationRoute(
        val backgroundId: String,
        val lightingOverride: LightingMode? = null,
        val suggestedStageObjects: List<String> = emptyList(),
        val seatOfficeDesk: Boolean = false
    )

    /**
     * Authoritative 12-character Phulera Universe registry (plus BDO Madam & Constable aliases).
     */
    val canonicalCast: List<PhuleraCharacterProfile> = listOf(
        PhuleraCharacterProfile(
            canonicalId = "sachiv_ji",
            displayName = "Sachiv Ji",
            faction = PhuleraFaction.PRADHAN_CAMP,
            defaultEmotion = Emotion.DEADPAN,
            defaultPropId = "govt_file",
            aliases = listOf(
                "sachiv_ji", "sachiv ji", "sachiv", "abhishek", "abhishek tripathi",
                "tripathi ji", "secretary", "cat aspirant", "सचिव जी", "सचिव", "अभिषेक", "त्रिपाठी"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "pradhan_ji",
            displayName = "Pradhan Ji",
            faction = PhuleraFaction.PRADHAN_CAMP,
            defaultEmotion = Emotion.SARCASTIC,
            defaultPropId = null,
            aliases = listOf(
                "pradhan_ji", "pradhan ji", "pradhan", "pradhan pati", "brij bhushan",
                "brij bhushan dubey", "dubey ji", "प्रधान जी", "प्रधान", "प्रधान पति", "बृजभूषण", "दुबे जी"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "manju_devi",
            displayName = "Manju Devi",
            faction = PhuleraFaction.PRADHAN_CAMP,
            defaultEmotion = Emotion.DEADPAN,
            defaultPropId = null,
            aliases = listOf(
                "manju_devi", "manju devi", "manju", "pradhan patni", "pradhanji wife",
                "मंजू देवी", "मंजू", "प्रधान जी की पत्नी"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "vikas",
            displayName = "Vikas Shukla",
            faction = PhuleraFaction.PRADHAN_CAMP,
            defaultEmotion = Emotion.CONFUSED,
            defaultPropId = "tea_cup",
            aliases = listOf(
                "vikas", "vikas shukla", "vikas ji", "office assistant", "sahayak",
                "विकास", "विकास शुक्ला", "सहायक"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "prahlad_cha",
            displayName = "Prahlad Cha",
            faction = PhuleraFaction.PRADHAN_CAMP,
            defaultEmotion = Emotion.LAUGH,
            defaultPropId = null,
            aliases = listOf(
                "prahlad_cha", "prahlad cha", "prahlad", "prahlad pandey", "up pradhan",
                "up-pradhan", "uppradhan", "प्रहलाद चा", "प्रहलाद", "प्रहलाद पांडे", "उप-प्रधान", "उपप्रधान"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "rinki_ji",
            displayName = "Rinki Dubey",
            faction = PhuleraFaction.PRADHAN_CAMP,
            defaultEmotion = Emotion.LAUGH,
            defaultPropId = "tea_cup",
            aliases = listOf(
                "rinki_ji", "rinki ji", "rinki", "rinki dubey", "pradhan daughter",
                "रिंकी", "रिंकी जी", "रिंकी दुबे"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "banrakas",
            displayName = "Banrakas (Bhushan)",
            faction = PhuleraFaction.BANRAKAS_CAMP,
            defaultEmotion = Emotion.SARCASTIC,
            defaultPropId = "govt_file",
            aliases = listOf(
                "banrakas", "bhushan", "bhushan sharma", "banrakas ji", "bhushan ji",
                "बनराकस", "भूषण", "भूषण शर्मा"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "kranti_devi",
            displayName = "Kranti Devi",
            faction = PhuleraFaction.BANRAKAS_CAMP,
            defaultEmotion = Emotion.ANGRY,
            defaultPropId = null,
            aliases = listOf(
                "kranti_devi", "kranti devi", "kranti", "bhushan wife", "banrakas wife",
                "क्रांति देवी", "क्रांति"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "binod",
            displayName = "Binod",
            faction = PhuleraFaction.BANRAKAS_CAMP,
            defaultEmotion = Emotion.SHOCKED,
            defaultPropId = null,
            aliases = listOf(
                "binod", "dekh raha hai binod", "vinod", "binod ji",
                "बिनोद", "विनोद"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "madhav",
            displayName = "Madhav Jasoos",
            faction = PhuleraFaction.BANRAKAS_CAMP,
            defaultEmotion = Emotion.SARCASTIC,
            defaultPropId = null,
            aliases = listOf(
                "madhav", "madhav jasoos", "madhav ji", "jasoos",
                "माधव", "माधव जासूस"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "mla_vidhayak",
            displayName = "MLA Chandrakishore",
            faction = PhuleraFaction.OFFICIAL_AUTHORITY,
            defaultEmotion = Emotion.ANGRY,
            defaultPropId = "mic_loudspeaker",
            isAuthority = true,
            aliases = listOf(
                "mla_vidhayak", "mla", "vidhayak", "vidhayak ji", "chandrakishore",
                "chandrakishore singh", "mla chandra", "mla_chandra", "विधायक जी", "विधायक", "चंद्रकिशोर"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "bdo_sudhir",
            displayName = "BDO Sudhir Jaiswal",
            faction = PhuleraFaction.OFFICIAL_AUTHORITY,
            defaultEmotion = Emotion.DEADPAN,
            defaultPropId = "govt_file",
            isAuthority = true,
            aliases = listOf(
                "bdo_sudhir", "bdo sudhir", "sudhir jaiswal", "bdo sahab", "bdo sir",
                "bdo", "block development officer", "बीडीओ", "बीडीओ साहब", "सुधीर जायसवाल"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "police_constable",
            displayName = "SI Sanjay Yadav",
            faction = PhuleraFaction.OFFICIAL_AUTHORITY,
            defaultEmotion = Emotion.ANGRY,
            defaultPropId = "lathi",
            isAuthority = true,
            aliases = listOf(
                "police_constable", "si_sanjay", "si sanjay", "sanjay yadav", "daroga",
                "daroga ji", "inspector", "police", "police si", "thana", "constable",
                "पुलिस", "दरोगा", "दरोगा जी", "इंस्पेक्टर", "संजय यादव"
            )
        ),
        PhuleraCharacterProfile(
            canonicalId = "bdo_madam",
            displayName = "BDO Madam",
            faction = PhuleraFaction.OFFICIAL_AUTHORITY,
            defaultEmotion = Emotion.DEADPAN,
            defaultPropId = "govt_file",
            isAuthority = true,
            aliases = listOf("bdo_madam", "bdo madam", "बीडीओ मैडम")
        )
    )

    private val profileById: Map<String, PhuleraCharacterProfile> =
        canonicalCast.associateBy { it.canonicalId }

    private val exactAliasMap: Map<String, String> = buildMap {
        canonicalCast.forEach { profile ->
            put(profile.canonicalId.lowercase(), profile.canonicalId)
            profile.aliases.forEach { alias ->
                put(alias.trim().lowercase(), profile.canonicalId)
            }
        }
    }

    /**
     * Resolves any raw character ID or speaker label (English, Hinglish, or Devanagari Hindi)
     * into one of our canonical Phulera character IDs, or `null` if it belongs to an extended cast member.
     */
    fun resolveCanonicalCharacterId(rawNameOrId: String?): String? {
        val cleaned = rawNameOrId?.trim()?.lowercase()?.ifBlank { null } ?: return null
        val normalized = cleaned.replace(Regex("[()\\[\\]:._-]+"), " ").replace(Regex("\\s+"), " ").trim()

        // 1. Exact ID or alias hit (checks both raw and punctuation-normalized forms)
        exactAliasMap[cleaned]?.let { return it }
        exactAliasMap[normalized]?.let { return it }

        // 2. Specific BDO Madam check before general BDO Sudhir check
        if (normalized.contains("bdo madam") || normalized.contains("बीडीओ मैडम")) {
            return "bdo_madam"
        }

        // 3. Longest alias substring match so "pradhan patni" matches Manju Devi before "pradhan"
        var bestId: String? = null
        var bestLen = 0
        for (profile in canonicalCast) {
            for (alias in profile.aliases) {
                val a = alias.lowercase()
                if (a.length >= 3 && (cleaned.contains(a) || normalized.contains(a))) {
                    if (a.length > bestLen) {
                        bestLen = a.length
                        bestId = profile.canonicalId
                    }
                }
            }
        }
        return bestId
    }

    fun getProfile(characterId: String?): PhuleraCharacterProfile? {
        val canonical = resolveCanonicalCharacterId(characterId) ?: characterId?.lowercase()
        return canonical?.let { profileById[it] }
    }

    fun getFaction(characterId: String?): PhuleraFaction {
        return getProfile(characterId)?.faction ?: PhuleraFaction.VILLAGER_NEUTRAL
    }

    fun getDefaultEmotion(characterId: String?): Emotion {
        return getProfile(characterId)?.defaultEmotion ?: Emotion.DEADPAN
    }

    /**
     * Resolves relationship-aware blocking spacing (in 3D world units), framing mode,
     * listener reaction style, and optional mood override from the characters on stage.
     */
    fun resolveRelationshipBlocking(
        actorIds: List<String>,
        activeSpeakerId: String? = null
    ): RelationshipBlockingSpec {
        val canonicalActors = actorIds.map { resolveCanonicalCharacterId(it) ?: it.lowercase() }.distinct()
        if (canonicalActors.isEmpty()) {
            return RelationshipBlockingSpec(
                dynamic = RelationshipDynamic.STANDARD_VILLAGE,
                worldSeparationUnits = 2.95f,
                blockingMode = BlockingMode.CONVERSATION,
                preferredListenerReaction = ListenerReaction.NOD_AGREE
            )
        }

        val actorSet = canonicalActors.toSet()
        val factions = canonicalActors.map { getFaction(it) }.toSet()
        val speakerCanonical = resolveCanonicalCharacterId(activeSpeakerId) ?: activeSpeakerId?.lowercase()

        // 1. Sachiv Ji + Rinki Dubey pair (gentle soft golden-evening mood, calm posture)
        if (actorSet.contains("sachiv_ji") && actorSet.contains("rinki_ji") && !factions.contains(PhuleraFaction.BANRAKAS_CAMP)) {
            return RelationshipBlockingSpec(
                dynamic = RelationshipDynamic.SACHIV_RINKI_EVENING,
                worldSeparationUnits = 2.80f,
                blockingMode = BlockingMode.CONVERSATION,
                preferredListenerReaction = ListenerReaction.NOD_AGREE,
                preferredLightingOverride = LightingMode.EVENING,
                listenerEmotionHint = Emotion.LAUGH
            )
        }

        // 2. Rival Clash: Banrakas Camp vs Pradhan Camp
        val hasBanrakasCamp = factions.contains(PhuleraFaction.BANRAKAS_CAMP)
        val hasPradhanCamp = factions.contains(PhuleraFaction.PRADHAN_CAMP)
        if (hasBanrakasCamp && hasPradhanCamp) {
            val banrakasSpeaking = speakerCanonical != null && getFaction(speakerCanonical) == PhuleraFaction.BANRAKAS_CAMP
            return RelationshipBlockingSpec(
                dynamic = RelationshipDynamic.RIVAL_CLASH,
                worldSeparationUnits = 3.60f,
                blockingMode = BlockingMode.CONFRONTATION,
                preferredListenerReaction = ListenerReaction.DEADPAN_BLINK,
                listenerEmotionHint = if (banrakasSpeaking) Emotion.DEADPAN else Emotion.ANGRY,
                speakerTensionBoost = true
            )
        }

        // 3. Authority encounter: MLA / BDO / Police SI with villagers
        if (factions.contains(PhuleraFaction.OFFICIAL_AUTHORITY) && canonicalActors.size >= 2) {
            return RelationshipBlockingSpec(
                dynamic = RelationshipDynamic.AUTHORITY_FORMAL,
                worldSeparationUnits = 3.20f,
                blockingMode = BlockingMode.CONFRONTATION,
                preferredListenerReaction = ListenerReaction.DEADPAN_BLINK,
                listenerEmotionHint = Emotion.DEADPAN,
                speakerTensionBoost = speakerCanonical != null && getFaction(speakerCanonical) == PhuleraFaction.OFFICIAL_AUTHORITY
            )
        }

        // 4. Banrakas + Binod / Madhav (conspiratorial GOSSIP_CLOSE spacing)
        if (actorSet.contains("banrakas") && (actorSet.contains("binod") || actorSet.contains("madhav") || actorSet.contains("kranti_devi"))) {
            return RelationshipBlockingSpec(
                dynamic = RelationshipDynamic.BANRAKAS_CONSPIRACY,
                worldSeparationUnits = 2.40f,
                blockingMode = BlockingMode.GOSSIP_CLOSE,
                preferredListenerReaction = ListenerReaction.NOD_AGREE,
                listenerEmotionHint = Emotion.SHOCKED
            )
        }

        // 5. Pradhan Camp warm camaraderie (Pradhan Ji, Sachiv Ji, Vikas, Prahlad Cha, Manju Devi)
        if (hasPradhanCamp && !hasBanrakasCamp && !factions.contains(PhuleraFaction.OFFICIAL_AUTHORITY)) {
            val reaction = if (actorSet.contains("prahlad_cha") || actorSet.contains("vikas")) {
                ListenerReaction.LAUGH_LEAN
            } else {
                ListenerReaction.NOD_AGREE
            }
            return RelationshipBlockingSpec(
                dynamic = RelationshipDynamic.PRADHAN_CAMP_WARM,
                worldSeparationUnits = 2.80f,
                blockingMode = BlockingMode.CONVERSATION,
                preferredListenerReaction = reaction
            )
        }

        return RelationshipBlockingSpec(
            dynamic = RelationshipDynamic.STANDARD_VILLAGE,
            worldSeparationUnits = 2.95f,
            blockingMode = BlockingMode.CONVERSATION,
            preferredListenerReaction = ListenerReaction.NOD_AGREE
        )
    }

    /**
     * Automatic Story-to-Location & Prop Router.
     * Examines scene title, raw background hint, dialogue lines, and cast to select the authentic
     * Phulera 3D zone, time-of-day mood, office desk seating, and contextual props.
     * Callers MUST skip this override if the user manually locked the scene background in Edit Scene.
     */
    fun routeStoryLocationAndProps(
        sceneTitle: String,
        rawBackgroundHint: String? = null,
        dialogueTexts: List<String> = emptyList(),
        actorIds: List<String> = emptyList()
    ): StoryLocationRoute? {
        val combined = buildString {
            append(sceneTitle)
            append(' ')
            if (!rawBackgroundHint.isNullOrBlank()) {
                append(rawBackgroundHint)
                append(' ')
            }
            dialogueTexts.take(8).forEach {
                append(it)
                append(' ')
            }
        }.lowercase()

        val canonicalActors = actorIds.map { resolveCanonicalCharacterId(it) ?: it.lowercase() }.toSet()

        // 1. Night ghost / banyan tree / horror comedy
        if (containsAny(combined, "bhoot", "bargad", "raat", "chudail", "भूत", "बरगद", "रात", "अंधेरा")) {
            return StoryLocationRoute(
                backgroundId = "panchayat_bhawan",
                lightingOverride = LightingMode.NIGHT,
                suggestedStageObjects = listOf("lalten", "charpai"),
                seatOfficeDesk = false
            )
        }

        // 2. Office / Audit / File / Register / BDO inspection -> Panchayat Office Interior (desk seated)
        if (containsAny(combined, "office", "audit", "file", "register", "bdo", "signature", "दफ्तर", "ऑफिस", "फाइल", "रजिस्टर", "ऑडिट", "बीडीओ") ||
            canonicalActors.contains("bdo_sudhir") || canonicalActors.contains("bdo_madam")
        ) {
            return StoryLocationRoute(
                backgroundId = "panchayat_office_interior",
                lightingOverride = null,
                suggestedStageObjects = listOf("office_desk", "govt_file", "wooden_chair"),
                seatOfficeDesk = true
            )
        }

        // 3. Halwai / Jalebi / Tea stall specifically -> Chai Tapri
        if (containsAny(combined, "jalebi", "halwai", "tapri", "samosa", "जलेबी", "हलवाई", "टपरी", "समोसा")) {
            return StoryLocationRoute(
                backgroundId = "chai_tapri",
                lightingOverride = if (containsAny(combined, "shaam", "शाम")) LightingMode.EVENING else null,
                suggestedStageObjects = listOf("tea_kettle", "charpai"),
                seatOfficeDesk = false
            )
        }

        // 4. Water Tanki / Rinki / Chai / Evening -> Water Tanki Market
        if (containsAny(combined, "tanki", "rinki", "chai", "shaam", "bazaar", "टंकी", "रिंकी", "चाय", "शाम", "बाजार") ||
            (canonicalActors.contains("sachiv_ji") && canonicalActors.contains("rinki_ji"))
        ) {
            val isEvening = containsAny(combined, "shaam", "शाम", "rinki", "रिंकी", "sunset", "evening") ||
                (canonicalActors.contains("sachiv_ji") && canonicalActors.contains("rinki_ji"))
            return StoryLocationRoute(
                backgroundId = "water_tanki_market",
                lightingOverride = if (isEvening) LightingMode.EVENING else null,
                suggestedStageObjects = listOf("tea_kettle"),
                seatOfficeDesk = false
            )
        }

        // 5. Pradhan House Aangan / Charpai / Lauki / Ghar -> Pradhan House Courtyard
        if (containsAny(combined, "aangan", "ghar", "charpai", "lauki", "courtyard", "आंगन", "घर", "चारपाई", "लौकी")) {
            return StoryLocationRoute(
                backgroundId = "pradhan_house_aangan",
                lightingOverride = null,
                suggestedStageObjects = listOf("charpai", "matka"),
                seatOfficeDesk = false
            )
        }

        // 6. Mandir / Bhagwan / Kasam -> Shiva Mandir Chowk
        if (containsAny(combined, "mandir", "bhagwan", "kasam", "temple", "puja", "मंदिर", "भगवान", "कसम", "पूजा")) {
            return StoryLocationRoute(
                backgroundId = "shiva_mandir_chowk",
                lightingOverride = null,
                suggestedStageObjects = listOf("matka"),
                seatOfficeDesk = false
            )
        }

        return null
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean {
        for (n in needles) {
            if (haystack.contains(n)) return true
        }
        return false
    }
}
