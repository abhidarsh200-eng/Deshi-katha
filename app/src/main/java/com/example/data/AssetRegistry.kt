package com.example.data

import android.content.Context
import android.graphics.Color
import com.example.model.ArtifactAsset
import com.example.model.AssetCategory
import org.json.JSONObject

object AssetRegistry {

    const val TOTAL_ARTIFACT_COUNT = 12_480

    val backgrounds: List<ArtifactAsset> = listOf(
        ArtifactAsset("panchayat_bhawan", "Gram Panchayat Bhawan (Exterior)", AssetCategory.BACKGROUNDS, "Authentic cream-ochre Phulera office, brick cornice, iron grill gate, Sintex tank, flag chabutra & handpump", listOf("office", "govt", "day", "evening", "night", "rain", "phulera"), 240, Color.parseColor("#D99B52")),
        ArtifactAsset("panchayat_office_interior", "Panchayat Office Interior (3D Room)", AssetCategory.BACKGROUNDS, "Full 3D interior room with Sachiv Ji's wooden desk, govt files, steel almirah, ceiling fan & chairs", listOf("office", "interior", "room", "desk", "sachiv", "phulera"), 235, Color.parseColor("#B8894F")),
        ArtifactAsset("pradhan_house_aangan", "Pradhan Ji's House & Aangan", AssetCategory.BACKGROUNDS, "Traditional village house with wooden veranda, open courtyard, charpai, neem tree & earthen matkas", listOf("pradhan", "house", "aangan", "charpai", "neem", "phulera"), 230, Color.parseColor("#C27A4B")),
        ArtifactAsset("shiva_mandir_chowk", "Phulera Shiva Mandir & Chowk", AssetCategory.BACKGROUNDS, "Village temple with shikhara dome, steps, hanging brass bell & courtyard chowk", listOf("mandir", "temple", "shiva", "chowk", "bell", "phulera"), 225, Color.parseColor("#D97706")),
        ArtifactAsset("water_tanki_market", "Water Tanki & Market Road", AssetCategory.BACKGROUNDS, "Tall overhead concrete Water Tanki with stairs, Chai/Jalebi stall, electric poles & dusty road", listOf("tanki", "water", "market", "chai", "jalebi", "road", "phulera"), 235, Color.parseColor("#0284C7")),
        ArtifactAsset("village_chaupal", "Village Chaupal", AssetCategory.BACKGROUNDS, "Banyan/Peepal tree shade, platform & gossip spot", listOf("banyan", "peepal", "meeting", "charpai"), 215, Color.parseColor("#4D7C4E")),
        ArtifactAsset("chai_tapri", "Chai Tapri", AssetCategory.BACKGROUNDS, "Roadside tea stall, kettle steam & wooden bench", listOf("tea", "evening", "gossip"), 225, Color.parseColor("#C26D3A")),
        ArtifactAsset("khet_farm", "Khet / Mustard Farm", AssetCategory.BACKGROUNDS, "Golden sarson fields, tubewell & open sky", listOf("farm", "fields", "tractor", "mustard"), 240, Color.parseColor("#D4B429")),
        ArtifactAsset("village_gali", "Narrow Village Gali", AssetCategory.BACKGROUNDS, "Mud-brick alley, doorways & solar streetlight poles", listOf("alley", "street", "cycle"), 205, Color.parseColor("#A67554")),
        ArtifactAsset("atm_cabin", "Village ATM Cabin (AC)", AssetCategory.BACKGROUNDS, "Glass-door bank ATM booth with split AC, glowing screen & tiled floor", listOf("atm", "bank", "ac", "glass", "cow"), 220, Color.parseColor("#1D6FA5")),
        ArtifactAsset("school_classroom", "Village School Classroom", AssetCategory.BACKGROUNDS, "Green blackboard, wooden benches, chart & barred windows", listOf("school", "master", "classroom", "vidyalaya"), 200, Color.parseColor("#1E4631")),
        ArtifactAsset("primary_health_center", "Primary Health Center (PHC)", AssetCategory.BACKGROUNDS, "Clinical village health center, medicine cabinet & ECG monitor", listOf("phc", "hospital", "doctor", "clinic", "health"), 205, Color.parseColor("#0F766E")),
        ArtifactAsset("police_thana", "Village Police Thana", AssetCategory.BACKGROUNDS, "Blue-red signboard, desk & complaint register", listOf("police", "thana", "complaint"), 185, Color.parseColor("#3E5C8A")),
        ArtifactAsset("village_mela", "Village Mela Fairground", AssetCategory.BACKGROUNDS, "Rotating Ferris wheel, bunting flags & bustling chaat stalls", listOf("mela", "fair", "ferris", "festival"), 230, Color.parseColor("#DC2626")),
        ArtifactAsset("bus_stand", "Gaon Bus Stand", AssetCategory.BACKGROUNDS, "Highway shelter, timetable board & milestone", listOf("bus", "travel", "departure"), 190, Color.parseColor("#5C768D")),
        ArtifactAsset("wedding_mandap", "Shaadi Wedding Mandap", AssetCategory.BACKGROUNDS, "Marigold-draped red & gold mandap canopy with twinkling lights", listOf("wedding", "shaadi", "mandap", "marriage"), 225, Color.parseColor("#881337")),
        ArtifactAsset("old_courtyard", "Old House Courtyard", AssetCategory.BACKGROUNDS, "Traditional aangan, arches & marigold toran", listOf("home", "family", "aangan"), 195, Color.parseColor("#B5694B"))
    )

    val props: List<ArtifactAsset> = listOf(
        // 24 Standardized Animated Stage Objects
        ArtifactAsset("flying_drone", "Flying Drone", AssetCategory.PROPS, "Quadcopter with spinning propellers, gimbal & blinking red LED", listOf("drone", "tech", "camera", "sky"), 520, Color.parseColor("#0EA5E9")),
        ArtifactAsset("falling_petals", "Falling Rose Petals", AssetCategory.PROPS, "Gently drifting rose & marigold petals for wedding/welcome scenes", listOf("wedding", "petals", "flowers", "shaadi"), 490, Color.parseColor("#EC4899")),
        ArtifactAsset("wedding_lights", "Wedding Fairy Lights", AssetCategory.PROPS, "Blinking multicolored LED shaadi light festoon across top arch", listOf("wedding", "lights", "led", "shaadi"), 470, Color.parseColor("#F59E0B")),
        ArtifactAsset("dj_loudspeaker", "DJ Loudspeaker Tower", AssetCategory.PROPS, "Stacked village DJ sound box + horn speakers with bass pulse", listOf("dj", "music", "wedding", "loudspeaker"), 510, Color.parseColor("#8B5CF6")),
        ArtifactAsset("monkey", "Roof Monkey (बंदर)", AssetCategory.PROPS, "Animated macaque perched on branch or roof with swaying tail", listOf("animal", "monkey", "bandar", "peepal"), 460, Color.parseColor("#A4673B")),
        ArtifactAsset("cow", "Desi Cow (गाय)", AssetCategory.PROPS, "Animated idle village cow — chewing, ear twitch & tail swish", listOf("animal", "cow", "gaay", "atm"), 480, Color.parseColor("#F5EFE6")),
        ArtifactAsset("buffalo", "Village Buffalo (भैंस)", AssetCategory.PROPS, "Animated grazing/chewing village buffalo with curved horns", listOf("animal", "buffalo", "bhains"), 450, Color.parseColor("#374151")),
        ArtifactAsset("village_dog", "Village Dog (कुत्ता)", AssetCategory.PROPS, "Animated indie dog sitting with wagging tail & alert ears", listOf("animal", "dog", "gali"), 440, Color.parseColor("#C98E4E")),
        ArtifactAsset("goat", "Village Goat (बकरी)", AssetCategory.PROPS, "Animated grazing bakri with goatee & wagging ear", listOf("animal", "goat", "bakri"), 430, Color.parseColor("#D6CFC2")),
        ArtifactAsset("crow_flock", "Crow Flock (कौवे)", AssetCategory.PROPS, "Flapping black village crows circling & cawing across the sky", listOf("animal", "crow", "birds", "sky"), 410, Color.parseColor("#1E293B")),
        ArtifactAsset("tractor", "Village Tractor", AssetCategory.PROPS, "Red Mahindra-style farm tractor with vibrating hood & exhaust puffs", listOf("vehicle", "farm", "khet", "tractor"), 420, Color.parseColor("#C0392B")),
        ArtifactAsset("bolero_jeep", "Bolero Jeep", AssetCategory.PROPS, "White village SUV jeep with amber beacon & idle engine rumble", listOf("vehicle", "jeep", "bolero", "car"), 440, Color.parseColor("#CBD5E1")),
        ArtifactAsset("auto_rickshaw", "Auto Rickshaw", AssetCategory.PROPS, "Classic green-yellow 3-wheeler village auto with idling bounce", listOf("vehicle", "auto", "rickshaw", "bus"), 430, Color.parseColor("#16A34A")),
        ArtifactAsset("bicycle", "Desi Bicycle", AssetCategory.PROPS, "Classic black iron cycle with front basket & ringing bell pulse", listOf("vehicle", "ride", "cycle", "bicycle"), 410, Color.parseColor("#3D405B")),
        ArtifactAsset("handpump", "Handpump (चापाकल)", AssetCategory.PROPS, "Cast-iron village water pump with bobbing handle & water splash", listOf("water", "gali", "handpump", "pump"), 390, Color.parseColor("#4F6D7A")),
        ArtifactAsset("water_tank", "Overhead Water Tank", AssetCategory.PROPS, "Tall Gram Jal Yojana concrete water tower on village skyline", listOf("water", "tank", "tower", "panchayat"), 380, Color.parseColor("#0284C7")),
        ArtifactAsset("transformer_sparks", "Sparking Transformer", AssetCategory.PROPS, "Pole-mounted electricity transformer crackling with comic blue sparks", listOf("bijli", "electricity", "spark", "transformer"), 420, Color.parseColor("#2563EB")),
        ArtifactAsset("solar_panel", "Solar Panel Array", AssetCategory.PROPS, "Tilted village solar panel with animated sunlight glint", listOf("structure", "solar", "light"), 430, Color.parseColor("#1D4ED8")),
        ArtifactAsset("generator", "Diesel Generator", AssetCategory.PROPS, "Rattling village genset with subtle exhaust puffs", listOf("structure", "power", "generator"), 430, Color.parseColor("#B91C1C")),
        ArtifactAsset("atm_machine", "ATM Machine Unit", AssetCategory.PROPS, "Glowing bank ATM terminal with keypad, screen & cash slot", listOf("atm", "bank", "cash", "machine"), 460, Color.parseColor("#2563EB")),
        ArtifactAsset("jalebi_stall", "Jalebi Halwai Stall", AssetCategory.PROPS, "Hot kadhai frying golden swirling jalebis + brass tray & steam", listOf("jalebi", "sweet", "halwai", "stall", "chai"), 480, Color.parseColor("#EA580C")),
        ArtifactAsset("charpai", "Woven Charpai", AssetCategory.PROPS, "Traditional wooden & jute-rope khatiya cot", listOf("sit", "chaupal", "rest", "charpai"), 420, Color.parseColor("#A47148")),
        ArtifactAsset("election_banner", "Election Banner", AssetCategory.PROPS, "Fluttering marigold/red chunav campaign banner", listOf("election", "chunav", "banner", "politics"), 410, Color.parseColor("#DC2626")),
        ArtifactAsset("loudspeaker_pole", "Loudspeaker Pole", AssetCategory.PROPS, "Village announcement horn speaker pole with animated sound rings", listOf("announcement", "speaker", "pole", "mela"), 400, Color.parseColor("#64748B")),
        ArtifactAsset("vip_chair", "VIP Panchayat Chair", AssetCategory.PROPS, "Ornate red-cushioned wooden & brass VIP office chair", listOf("chair", "vip", "panchayat", "furniture"), 450, Color.parseColor("#B91C1C")),
        ArtifactAsset("broken_chair", "Broken VIP Chair", AssetCategory.PROPS, "Snapped tilted VIP chair with splinters and comic impact lines", listOf("chair", "broken", "comedy", "furniture"), 440, Color.parseColor("#92400E")),
        ArtifactAsset("office_desk", "Panchayat Office Desk", AssetCategory.PROPS, "Wooden office table with green cloth, inkpot & nameplate", listOf("desk", "office", "panchayat", "furniture"), 460, Color.parseColor("#15803D")),
        ArtifactAsset("biometric_machine", "Biometric Thumb Scanner", AssetCategory.PROPS, "Digital attendance thumb-scanner terminal with glowing LED", listOf("biometric", "scanner", "tech", "office"), 455, Color.parseColor("#0EA5E9")),
        ArtifactAsset("tea_kettle", "Aluminum Chai Kettle", AssetCategory.PROPS, "Steaming village chai kettle with glass cups on tray", listOf("chai", "kettle", "tapri", "tea"), 430, Color.parseColor("#94A3B8")),
        ArtifactAsset("samosa_plate", "Hot Samosa & Chutney Plate", AssetCategory.PROPS, "Steel plate of crisp golden samosas with mint chutney", listOf("samosa", "snack", "food", "plate"), 435, Color.parseColor("#D97706")),

        // 19 Standardized Hand Props (empty hands by default unless explicitly requested)
        ArtifactAsset("chai_cup", "Kulhad Chai Cup", AssetCategory.PROPS, "Steaming clay cup of masala chai", listOf("chai", "tapri", "gossip"), 450, Color.parseColor("#C86432")),
        ArtifactAsset("govt_file", "Sarkari File", AssetCategory.PROPS, "Red-ribbon government folder with papers", listOf("office", "sachiv", "panchayat"), 430, Color.parseColor("#B9382C")),
        ArtifactAsset("lantern", "Lalten (Lantern)", AssetCategory.PROPS, "Warm glowing kerosene lantern", listOf("night", "light", "powercut", "lalten"), 390, Color.parseColor("#F59E0B")),
        ArtifactAsset("mic", "Handheld Mic & Horn", AssetCategory.PROPS, "Announcement microphone / horn", listOf("speech", "election", "pradhan", "mic"), 370, Color.parseColor("#E67E22")),
        ArtifactAsset("jhola", "Cloth Jhola", AssetCategory.PROPS, "Khadi sling bag for sabzi & secrets", listOf("bag", "market", "villager"), 380, Color.parseColor("#D4A373")),
        ArtifactAsset("lauki", "Fresh Green Lauki", AssetCategory.PROPS, "Classic Panchayat bottle-gourd gift prop", listOf("lauki", "gourd", "panchayat", "gift"), 410, Color.parseColor("#4D7C0F")),
        ArtifactAsset("mobile_phone", "Mobile Phone", AssetCategory.PROPS, "Glowing smartphone for viral village scenes", listOf("phone", "mobile", "whatsapp", "smartphone"), 360, Color.parseColor("#0EA5E9")),
        ArtifactAsset("newspaper", "Hindi Newspaper", AssetCategory.PROPS, "Folded Gaon Darpan akhbar with headlines", listOf("news", "paper", "akhbar", "chaupal"), 350, Color.parseColor("#E2E8F0")),
        ArtifactAsset("torch", "Heavy Flashlight Torch", AssetCategory.PROPS, "Eveready metallic torch with glowing light beam", listOf("night", "torch", "flashlight"), 340, Color.parseColor("#B91C1C")),
        ArtifactAsset("umbrella", "Black Monsoon Umbrella", AssetCategory.PROPS, "Classic curved-handle village chhata", listOf("rain", "umbrella", "chhata", "sun"), 350, Color.parseColor("#1E293B")),
        ArtifactAsset("lathi", "Bamboo Lathi Stick", AssetCategory.PROPS, "Traditional polished bamboo danda", listOf("lathi", "danda", "police", "elder"), 340, Color.parseColor("#8D5B4C")),
        ArtifactAsset("cash_bundle", "500-Rupee Cash Bundle", AssetCategory.PROPS, "Wrapped gaddi cash bundle for comedy bribes & ATM gags", listOf("cash", "money", "atm", "rupee"), 370, Color.parseColor("#16A34A")),
        ArtifactAsset("sweets_box", "Mithai Sweets Box", AssetCategory.PROPS, "Festive red & gold ribboned laddu box", listOf("sweets", "mithai", "wedding", "celebration"), 360, Color.parseColor("#DC2626")),
        ArtifactAsset("clipboard", "Inspection Clipboard", AssetCategory.PROPS, "Official wooden checklist board with pen & paper", listOf("audit", "school", "bdo", "clipboard"), 350, Color.parseColor("#92400E")),
        ArtifactAsset("dhaniya_mirchi", "Dhaniya-Mirchi Bundle", AssetCategory.PROPS, "Fresh tied bundle of green coriander & red chillies", listOf("sabzi", "dhaniya", "mirchi", "market"), 355, Color.parseColor("#16A34A")),
        ArtifactAsset("chappal", "Desi Rubber Chappal", AssetCategory.PROPS, "Blue-white Hawaiian slapstick chappal sandal", listOf("chappal", "comedy", "slapstick"), 365, Color.parseColor("#0284C7")),
        ArtifactAsset("english_notice", "Sarkari Notice Letter", AssetCategory.PROPS, "Official stamped government notice envelope & sheet", listOf("notice", "letter", "english", "office"), 360, Color.parseColor("#2563EB")),
        ArtifactAsset("biometric_error", "Biometric Error Flash", AssetCategory.PROPS, "Flashing red ERROR! screen alert popup card", listOf("error", "biometric", "red", "comedy"), 375, Color.parseColor("#EF4444"))
    )

    val effects: List<ArtifactAsset> = listOf(
        ArtifactAsset("deadpan_zoom_in", "Deadpan Zoom-In", AssetCategory.EFFECTS, "Slow Panchayat deadpan close-up + vignette", listOf("camera", "comedy", "deadpan", "bundle"), 340, Color.parseColor("#F59E0B")),
        ArtifactAsset("whip_pan_reaction", "Whip-Pan Reaction", AssetCategory.EFFECTS, "Fast whip-pan blur snap onto reaction target", listOf("camera", "pan", "reaction", "bundle"), 310, Color.parseColor("#14B8A6")),
        ArtifactAsset("comic_shake", "Comic Impact Shake", AssetCategory.EFFECTS, "High-energy spring shake + shock flash", listOf("camera", "punchline", "shake", "bundle"), 320, Color.parseColor("#EF4444")),
        ArtifactAsset("awkward_freeze_bw", "Awkward Freeze B&W", AssetCategory.EFFECTS, "Dramatic B&W freeze-frame + noir border", listOf("camera", "freeze", "deadpan", "bundle"), 300, Color.parseColor("#64748B")),
        ArtifactAsset("rain_storm_overlay", "Rain Storm Overlay", AssetCategory.EFFECTS, "Heavy monsoon storm rain + lightning flash", listOf("weather", "rain", "storm", "bundle"), 330, Color.parseColor("#38BDF8")),
        ArtifactAsset("night_fireflies_fx", "Night Fireflies FX", AssetCategory.EFFECTS, "Warm glowing jugnu fireflies + bokeh", listOf("weather", "night", "fireflies", "bundle"), 290, Color.parseColor("#FACC15")),
        ArtifactAsset("speed_lines_run", "Speed Lines Run", AssetCategory.EFFECTS, "Radial comic action speed lines for chase/run", listOf("camera", "run", "action", "bundle"), 310, Color.parseColor("#F97316")),
        ArtifactAsset("zoom_speaker", "Zoom-In Speaker", AssetCategory.EFFECTS, "Smooth focus zoom onto active speaker", listOf("camera", "closeup"), 280, Color.parseColor("#0EA5E9")),
        ArtifactAsset("reaction_cut_to", "Deadpan Reaction Cut", AssetCategory.EFFECTS, "Instant close-up cut onto silent listener", listOf("camera", "comedy"), 290, Color.parseColor("#A855F7")),
        ArtifactAsset("dust", "Village Dust Motes", AssetCategory.EFFECTS, "Warm sunlit afternoon dust haze", listOf("weather", "afternoon"), 260, Color.parseColor("#D6A77A"))
    )

    // 12-SFX Comedy Bundle matching gramtoon_comedy_sfx_camera_fx_bundle
    val sfx: List<ArtifactAsset> = listOf(
        ArtifactAsset("boing_spring", "Spring Boing", AssetCategory.SFX, "Bouncy slapstick cartoon spring hit (.wav)", listOf("sfx", "slapstick", "wav"), 320, Color.parseColor("#A855F7")),
        ArtifactAsset("wah_wah_sad", "Wah-Wah Sad", AssetCategory.SFX, "Classic fail trombone wah-wah-waaah (.wav)", listOf("sfx", "fail", "sad", "wav"), 310, Color.parseColor("#EAB308")),
        ArtifactAsset("record_scratch", "Record Scratch", AssetCategory.SFX, "Vinyl halt scratch for awkward B&W freeze (.wav)", listOf("sfx", "freeze", "wav"), 310, Color.parseColor("#64748B")),
        ArtifactAsset("rimshot_badumtss", "Ba-Dum-Tss Rimshot", AssetCategory.SFX, "Comedy punchline drum + cymbal sting (.wav)", listOf("sfx", "punchline", "wav"), 320, Color.parseColor("#EC4899")),
        ArtifactAsset("pop_bubble", "Bubble Pop", AssetCategory.SFX, "Crisp comic pop for ideas & reveals (.wav)", listOf("sfx", "pop", "wav"), 290, Color.parseColor("#06B6D4")),
        ArtifactAsset("whoosh_pan", "Whip-Pan Whoosh", AssetCategory.SFX, "Fast camera swoosh for whip-pan cuts (.wav)", listOf("sfx", "camera", "wav"), 290, Color.parseColor("#14B8A6")),
        ArtifactAsset("dramatic_thud", "Dramatic Thud", AssetCategory.SFX, "Low bass shock hit on twists & reveals (.wav)", listOf("sfx", "shock", "wav"), 340, Color.parseColor("#EF4444")),
        ArtifactAsset("slap_comic", "Comic Slap", AssetCategory.SFX, "Sharp slapstick impact hit (.wav)", listOf("sfx", "slapstick", "wav"), 300, Color.parseColor("#F97316")),
        ArtifactAsset("cycle_bell", "Desi Cycle Bell", AssetCategory.SFX, "Classic tring-tring bicycle entrance (.wav)", listOf("sfx", "cycle", "wav"), 310, Color.parseColor("#F59E0B")),
        ArtifactAsset("crickets_night", "Awkward Crickets", AssetCategory.SFX, "Deadpan silence & night jhingur chorus (.wav)", listOf("sfx", "deadpan", "night", "wav"), 330, Color.parseColor("#6366F1")),
        ArtifactAsset("dholak_sting", "Dholak Comedy Sting", AssetCategory.SFX, "Upbeat desi percussion punchline hit (.wav)", listOf("sfx", "comedy", "desi", "wav"), 330, Color.parseColor("#D946EF")),
        ArtifactAsset("thunder_rumble", "Monsoon Thunder", AssetCategory.SFX, "Heavy storm rumble for rain scenes (.wav)", listOf("sfx", "weather", "rain", "wav"), 300, Color.parseColor("#3B82F6"))
    )

    fun readManifestTotal(context: Context): Int {
        return runCatching {
            val raw = context.assets.open("assets_manifest.json").bufferedReader().use { it.readText() }
            JSONObject(raw).optInt("total_indexed_artifacts", TOTAL_ARTIFACT_COUNT)
        }.getOrDefault(TOTAL_ARTIFACT_COUNT)
    }

    fun getByCategory(category: AssetCategory): List<ArtifactAsset> = when (category) {
        AssetCategory.BACKGROUNDS -> backgrounds
        AssetCategory.PROPS -> props
        AssetCategory.EFFECTS -> effects
        AssetCategory.SFX -> sfx
        AssetCategory.CHARACTERS -> emptyList()
    }
}
