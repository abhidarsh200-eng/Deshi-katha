package com.example.data

import android.graphics.Color
import com.example.model.CharacterRig
import com.example.model.HairStyle
import com.example.model.Headgear
import com.example.model.MustacheStyle
import com.example.model.OutfitStyle
import com.example.model.RigPartSlots
import org.json.JSONObject

object CharacterCatalog {

    private fun hex(value: String): Int {
        val clean = value.trim().removePrefix("#")
        return when (clean.length) {
            6 -> (0xFF000000L or clean.toLong(16)).toInt()
            8 -> clean.toLong(16).toInt()
            else -> 0xFFD99B66.toInt()
        }
    }

    private data class SeedSpec(
        val id: String,
        val name: String,
        val role: String,
        val archetype: String,
        val skin: String,
        val primary: String,
        val secondary: String,
        val accent: String,
        val hair: String,
        val hairStyle: HairStyle,
        val headgear: Headgear,
        val mustache: MustacheStyle,
        val outfit: OutfitStyle,
        val glasses: Boolean = false,
        val female: Boolean = false,
        val hScale: Float = 1.0f,
        val wScale: Float = 1.0f,
        val pitch: Float = 1.0f,
        val rate: Float = 1.0f,
        val prop: String? = null,
        val checkered: Boolean = false,
        val greyStreaks: Boolean = false,
        val shoulderGamchha: Boolean = false,
        val neckGamchha: Boolean = false,
        val sunglasses: Boolean = false,
        val bangles: Boolean = false,
        val earrings: Boolean = false,
        val floralPrint: Boolean = false,
        val sharpBindi: Boolean = false
    )

    val starterPack50: List<CharacterRig> = listOf(
        // 1–14: Authentic 12+ Core Phulera Panchayat Universe Cast
        SeedSpec("pradhan_ji", "Pradhan Ji", "Pradhan Pati (Brij Bhushan)", "Tan collared kurta-shirt, grey-black mustache, striped shoulder gamchha", "#D99B66", "#EFE4CE", "#DDD2BC", "#C2410C", "#3A3735", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.BUSHY, OutfitStyle.KURTA_PYJAMA, false, false, 1.01f, 1.14f, 0.82f, 0.94f, null, greyStreaks = true, shoulderGamchha = true),
        SeedSpec("sachiv_ji", "Sachiv Ji", "Panchayat Secretary (Abhishek)", "Blue checkered collared shirt, dark grey trousers, optional round glasses", "#E2AB7A", "#5B9BD5", "#374151", "#1E3A5F", "#1E1C1A", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, true, false, 1.03f, 0.94f, 1.0f, 1.0f, "govt_file", checkered = true),
        SeedSpec("vikas", "Vikas Shukla", "Office Assistant", "Mustard-tan collared shirt, side-parted hair, thin mustache", "#C98957", "#D49B27", "#334155", "#92400E", "#1F1D1C", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.SHIRT_PANTS, false, false, 0.96f, 0.92f, 1.16f, 1.06f, "tea_cup"),
        SeedSpec("banrakas", "Banrakas (Bhushan)", "Opposition Leader", "Olive-green shirt, checkered neck gamchha, receding hairline, sly smirk", "#BA7C4B", "#556B2F", "#2E3440", "#B91C1C", "#242220", HairStyle.RECEDING, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, false, false, 0.99f, 0.98f, 1.12f, 1.08f, "govt_file", neckGamchha = true),
        SeedSpec("prahlad_cha", "Prahlad Cha", "Up-Pradhan (Prahlad Pandey)", "Heavy build, beige-olive kurta, neck shawl, thick beard and mustache", "#B67646", "#B8B094", "#D6CEBA", "#6E5A44", "#57534E", HairStyle.GREY_ELDER, Headgear.MUFFLER, MustacheStyle.FULL_BEARD, OutfitStyle.KURTA_DHOTI, false, false, 1.04f, 1.24f, 0.78f, 0.90f, null, greyStreaks = true, neckGamchha = true),
        SeedSpec("manju_devi", "Manju Devi", "Official Pradhan", "Bright pink/saffron printed saree with pallu, red bindi, gold bangles", "#DBA06D", "#EC4899", "#F59E0B", "#FB923C", "#221E1D", HairStyle.BUN_SAREE, Headgear.SAREE_PALLU, MustacheStyle.NONE, OutfitStyle.SAREE, false, true, 0.94f, 0.98f, 1.28f, 0.98f, null, bangles = true, floralPrint = true),
        SeedSpec("kranti_devi", "Kranti Devi", "Opposition Matriarch", "Bold red/magenta saree with pallu, sharp bindi, fierce raised eyebrows", "#CE9260", "#BE185D", "#FACC15", "#DC2626", "#241F1E", HairStyle.BUN_SAREE, Headgear.SAREE_PALLU, MustacheStyle.NONE, OutfitStyle.SAREE, false, true, 0.95f, 1.02f, 1.26f, 1.06f, null, sharpBindi = true, bangles = true),
        SeedSpec("binod", "Binod", "Phulera Villager", "Mustard-yellow kurta, turquoise/teal head-gamchha safa, thick mustache", "#B97A4B", "#EAB308", "#E5DEC9", "#0D9488", "#23201E", HairStyle.SHORT_PARTED, Headgear.GAMCHA_HEAD, MustacheStyle.BUSHY, OutfitStyle.KURTA_PYJAMA, false, false, 0.95f, 0.89f, 1.14f, 1.04f, null),
        SeedSpec("madhav", "Madhav Jasoos", "Banrakas Sidekick", "Brown check shirt, beard & mustache, sneaky side-eye", "#B67648", "#7C4A2D", "#27272A", "#3B1D0E", "#1F1D1C", HairStyle.SLICK_BACK, Headgear.NONE, MustacheStyle.FULL_BEARD, OutfitStyle.SHIRT_PANTS, false, false, 0.96f, 0.91f, 1.10f, 1.08f, null, checkered = true),
        SeedSpec("bdo_sudhir", "BDO Sudhir Jaiswal", "Block Development Officer", "Formal stern safari-suit officer", "#D89E6E", "#C8BFA8", "#8C826E", "#4A443B", "#3B3836", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.SHIRT_PANTS, true, false, 1.02f, 1.02f, 0.90f, 0.95f, "govt_file"),
        SeedSpec("gaon_ki_chachi", "Gaon Ki Chachi", "Neighborhood Gossip", "Knows every secret in 5 minutes", "#C98B5A", "#2A8C82", "#F2C14E", "#B8336A", "#464240", HairStyle.BUN_SAREE, Headgear.SAREE_PALLU, MustacheStyle.NONE, OutfitStyle.SAREE, true, true, 0.92f, 1.06f, 1.38f, 1.12f, "jhola"),
        SeedSpec("chaiwala", "Chotu Chaiwala", "Tapri Owner", "Philosophical tea brewer", "#B87A4B", "#D97724", "#4A443F", "#F2E2BA", "#1C1A18", HairStyle.SPIKY_YOUTH, Headgear.GAMCHA_HEAD, MustacheStyle.NONE, OutfitStyle.VEST_GAMCHA, false, false, 0.90f, 0.88f, 1.24f, 1.14f, "tea_cup"),
        SeedSpec("postman", "Postman Ramu", "Village Dakia", "Reads postcards before delivering", "#C48453", "#8B7D6B", "#5C5246", "#B33A3A", "#2C2927", HairStyle.SHORT_PARTED, Headgear.GANDHI_TOPI, MustacheStyle.PENCIL, OutfitStyle.KHAKI_UNIFORM, true, false, 0.98f, 0.92f, 1.05f, 1.04f, "cycle"),
        SeedSpec("police_constable", "SI Sanjay Yadav", "Police Sub-Inspector", "Khaki police uniform, peaked cap, stern mustache & wooden lathi", "#B97A4A", "#A89060", "#7D6B44", "#991B1B", "#1E1C1A", HairStyle.SHORT_PARTED, Headgear.POLICE_CAP, MustacheStyle.HANDLEBAR, OutfitStyle.KHAKI_UNIFORM, false, false, 1.04f, 1.12f, 0.86f, 0.95f, "lathi"),

        // 15–24: Officials & Village Leaders
        SeedSpec("school_master", "Master Shukla", "Primary Teacher", "Strict grammar police", "#D79966", "#ECE5D8", "#5E5A54", "#3E5C76", "#66625E", HairStyle.BALDING_SIDE, Headgear.NONE, MustacheStyle.BUSHY, OutfitStyle.KURTA_PYJAMA, true, false, 1.0f, 0.95f, 0.92f, 0.92f, "govt_file"),
        SeedSpec("sarpanch", "Sarpanch Ji", "Elder Mediator", "Delivers dramatic verdicts", "#C1804E", "#F5EFE0", "#DCD2BE", "#D96B27", "#7D7975", HairStyle.GREY_ELDER, Headgear.PAGDI_TURBAN, MustacheStyle.HANDLEBAR, OutfitStyle.KURTA_DHOTI, false, false, 1.03f, 1.14f, 0.80f, 0.88f, "mic_loudspeaker"),
        SeedSpec("patwari_babu", "Patwari Babu", "Land Record Officer", "Loses files mysteriously", "#CFA072", "#C4C9B0", "#4A4E4D", "#8F3939", "#3B3836", HairStyle.SLICK_BACK, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.SHIRT_PANTS, true, false, 0.97f, 1.08f, 0.96f, 0.95f, "govt_file"),
        SeedSpec("bdo_madam", "BDO Madam", "Block Officer", "Surprise inspection queen", "#E4AE7F", "#4B6584", "#F7F1E3", "#D1A13D", "#1E1B1A", HairStyle.BUN_SAREE, Headgear.NONE, MustacheStyle.NONE, OutfitStyle.SAREE, true, true, 1.0f, 0.92f, 1.20f, 1.04f, "govt_file"),
        SeedSpec("mla_vidhayak", "MLA Chandrakishore", "Local Vidhayak", "White kurta, olive-black Nehru jacket, dark aviator sunglasses", "#CB8B59", "#FAF8F2", "#EFEAE0", "#1E2620", "#363331", HairStyle.SLICK_BACK, Headgear.NONE, MustacheStyle.BUSHY, OutfitStyle.NEHRU_JACKET, true, false, 1.06f, 1.18f, 0.84f, 0.92f, "mic_loudspeaker", sunglasses = true),
        SeedSpec("gram_sevak", "Gram Sevak Mohan", "Survey Clerk", "Counts goats with clipboard", "#C28352", "#7C9A92", "#3A4448", "#E0A458", "#252321", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, false, false, 0.98f, 0.95f, 1.04f, 1.02f, "govt_file"),
        SeedSpec("tehsildar", "Tehsildar Sahab", "Revenue Officer", "Talks in pure bureaucracy", "#D59969", "#8E9AAF", "#2B2D42", "#C9A227", "#524E4B", HairStyle.BALDING_SIDE, Headgear.NONE, MustacheStyle.BUSHY, OutfitStyle.NEHRU_JACKET, true, false, 1.02f, 1.06f, 0.88f, 0.90f, "govt_file"),
        SeedSpec("anganwadi_didi", "Anganwadi Didi", "Health Worker", "Energetic community organizer", "#D89A67", "#E07A5F", "#F2CC8F", "#3D405B", "#231F1E", HairStyle.BUN_SAREE, Headgear.SAREE_PALLU, MustacheStyle.NONE, OutfitStyle.SAREE, false, true, 0.95f, 0.95f, 1.30f, 1.06f, "jhola"),
        SeedSpec("panchayat_peon", "Peon Kallu", "Office Runner", "Naps on office bench", "#B37547", "#98A886", "#464F41", "#D98E32", "#2C2A28", HairStyle.FULL_CURLY, Headgear.GANDHI_TOPI, MustacheStyle.STUBBLE, OutfitStyle.KURTA_PYJAMA, false, false, 0.93f, 0.94f, 1.08f, 0.96f, "tea_cup"),
        SeedSpec("sarpanch_patni", "Sarpanch Patni", "Elder Advisor", "Steers meetings from behind", "#DFA473", "#8E3B46", "#F4D35E", "#EE964B", "#4F4B49", HairStyle.BUN_SAREE, Headgear.SAREE_PALLU, MustacheStyle.NONE, OutfitStyle.SAREE, false, true, 0.94f, 1.04f, 1.24f, 0.96f, "lalten"),

        // 25–34: Shopkeepers & Skilled Villagers
        SeedSpec("halwai_ji", "Halwai Ji", "Sweets Master", "Guards jalebi syrup recipe", "#C78756", "#F4EBD0", "#D9C7A3", "#E65100", "#3B3734", HairStyle.BALDING_SIDE, Headgear.GAMCHA_HEAD, MustacheStyle.BUSHY, OutfitStyle.VEST_GAMCHA, false, false, 1.0f, 1.22f, 0.85f, 0.95f, "tea_cup"),
        SeedSpec("barber_pappu", "Pappu Nai", "Village Barber", "Talks non-stop while cutting", "#BF7F4E", "#5B8FB9", "#301E67", "#F2C14E", "#1A1817", HairStyle.SPIKY_YOUTH, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.SHIRT_PANTS, false, false, 0.95f, 0.90f, 1.18f, 1.16f, "jhola"),
        SeedSpec("electrician_munna", "Munna Bijli", "Lineman", "Fixes transformer with chappal", "#B57647", "#D9A05B", "#3B4252", "#E63946", "#1F1D1B", HairStyle.FULL_CURLY, Headgear.GAMCHA_HEAD, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, false, false, 0.97f, 0.94f, 1.12f, 1.10f, "lalten"),
        SeedSpec("dj_bablu", "DJ Bablu", "Sound System Boss", "Tests bass at 6 AM", "#CA8A58", "#7B2CBF", "#1D1B26", "#FFBE0B", "#161414", HairStyle.SPIKY_YOUTH, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, true, false, 0.96f, 0.93f, 1.20f, 1.15f, "mic_loudspeaker"),
        SeedSpec("tent_house_guddu", "Guddu Tentwala", "Event Contractor", "Charges extra for red carpet", "#C18251", "#C85A32", "#473C38", "#F4D03F", "#24211F", HairStyle.SLICK_BACK, Headgear.NONE, MustacheStyle.HANDLEBAR, OutfitStyle.KURTA_PYJAMA, false, false, 1.01f, 1.06f, 0.98f, 1.05f, "charpai"),
        SeedSpec("kirana_lala", "Lala Ji Kirana", "Grocer", "Remembers 1998 udhaar", "#D89E6C", "#F0E6D2", "#CFC2A8", "#B84A39", "#6B6763", HairStyle.BALDING_SIDE, Headgear.GANDHI_TOPI, MustacheStyle.BUSHY, OutfitStyle.KURTA_DHOTI, true, false, 0.97f, 1.18f, 0.90f, 0.96f, "jhola"),
        SeedSpec("tailor_master", "Darzi Master", "Village Tailor", "Promises kurta by Kal", "#C48554", "#6C8EAD", "#3B4A59", "#E56B6F", "#4B4744", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.KURTA_PYJAMA, true, false, 0.98f, 0.92f, 0.96f, 0.98f, "jhola"),
        SeedSpec("blacksmith_lohar", "Bhim Lohar", "Blacksmith", "Strongest arms in district", "#A66A3E", "#7F5539", "#3D2B1F", "#E76F51", "#201D1B", HairStyle.FULL_CURLY, Headgear.GAMCHA_HEAD, MustacheStyle.FULL_BEARD, OutfitStyle.VEST_GAMCHA, false, false, 1.07f, 1.20f, 0.76f, 0.90f, "handpump"),
        SeedSpec("cycle_mechanic", "Raju Puncture", "Cycle Repairman", "Diagnoses life via tire tubes", "#B97B4C", "#4F6D7A", "#2B3A42", "#F4A261", "#1E1C1A", HairStyle.SPIKY_YOUTH, Headgear.GAMCHA_HEAD, MustacheStyle.STUBBLE, OutfitStyle.VEST_GAMCHA, false, false, 0.94f, 0.92f, 1.15f, 1.08f, "cycle"),
        SeedSpec("mobile_mintu", "Mintu Mobile", "Tech Guru", "Installs WhatsApp for whole gaon", "#D19464", "#3A86FF", "#232946", "#FF006E", "#181716", HairStyle.SPIKY_YOUTH, Headgear.NONE, MustacheStyle.NONE, OutfitStyle.SHIRT_PANTS, true, false, 0.95f, 0.89f, 1.22f, 1.16f, "mic_loudspeaker"),

        // 35–44: Rural Professionals & Quirky Characters
        SeedSpec("doctor_sahab", "Doctor Sahab", "PHC Doctor", "Prescribes paracetamol for all", "#E0A878", "#F4F6F8", "#3D5A80", "#E63946", "#3D3A38", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.SHIRT_PANTS, true, false, 1.02f, 0.96f, 0.94f, 0.98f, "govt_file"),
        SeedSpec("compounder_raju", "Compounder Raju", "Clinic Assistant", "Scares patients with big syringe", "#C88958", "#8AB17D", "#264653", "#E9C46A", "#22201E", HairStyle.SLICK_BACK, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, false, false, 0.98f, 0.94f, 1.10f, 1.06f, "jhola"),
        SeedSpec("pandit_ji", "Pandit Ji", "Astrologer & Priest", "Checks muhurat for switching on fan", "#DBA16F", "#F4A261", "#F4EFE6", "#D62828", "#6C6864", HairStyle.BALDING_SIDE, Headgear.PAGDI_TURBAN, MustacheStyle.BUSHY, OutfitStyle.KURTA_DHOTI, false, false, 0.99f, 1.08f, 0.88f, 0.90f, "lalten"),
        SeedSpec("milkman_yadav", "Yadav Ji Doodhwala", "Dairy Farmer", "Swears milk is 100% pure", "#B87A4B", "#ECE4DB", "#8D6E63", "#2A9D8F", "#2B2826", HairStyle.SHORT_PARTED, Headgear.PAGDI_TURBAN, MustacheStyle.HANDLEBAR, OutfitStyle.KURTA_DHOTI, false, false, 1.03f, 1.10f, 0.88f, 1.0f, "cycle"),
        SeedSpec("auto_sonu", "Sonu Auto", "Tempo Driver", "Drifts on dirt roads", "#C08050", "#2A9D8F", "#264653", "#E9C46A", "#1C1A19", HairStyle.SPIKY_YOUTH, Headgear.MUFFLER, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, false, false, 0.96f, 0.94f, 1.14f, 1.12f, "mic_loudspeaker"),
        SeedSpec("tractor_bhola", "Bhola Tractor", "Lead Farmer", "Revs tractor during speeches", "#B37445", "#E76F51", "#5E503F", "#F4A261", "#2A2623", HairStyle.FULL_CURLY, Headgear.PAGDI_TURBAN, MustacheStyle.HANDLEBAR, OutfitStyle.KURTA_DHOTI, false, false, 1.06f, 1.15f, 0.80f, 0.94f, "tractor"),
        SeedSpec("photographer_chintu", "Chintu Studio", "Wedding Cameraman", "Says smile during arguments", "#D29666", "#E09F3E", "#335C67", "#9E2A2B", "#1F1D1B", HairStyle.FULL_CURLY, Headgear.NONE, MustacheStyle.PENCIL, OutfitStyle.SHIRT_PANTS, true, false, 0.96f, 0.91f, 1.18f, 1.10f, "jhola"),
        SeedSpec("village_dadi", "Amma Dadi", "Village Matriarch", "Roasts everyone with one-liners", "#C88C5B", "#E8D5C4", "#B56576", "#6D597A", "#C4C0BC", HairStyle.GREY_ELDER, Headgear.SAREE_PALLU, MustacheStyle.NONE, OutfitStyle.SAREE, true, true, 0.88f, 0.96f, 1.32f, 0.86f, "lalten"),
        SeedSpec("cable_operator", "Rinku Cable", "Dish TV Guy", "Cuts signal when angry", "#C58655", "#457B9D", "#1D3557", "#E63946", "#1D1B1A", HairStyle.SPIKY_YOUTH, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.SHIRT_PANTS, false, false, 0.97f, 0.93f, 1.14f, 1.08f, "cycle"),
        SeedSpec("sugarcane_farmer", "Kisan Kaka", "Sugarcane Grower", "Philosopher of monsoon rains", "#AE7042", "#D4A373", "#FAEDCD", "#606C38", "#5E5A56", HairStyle.GREY_ELDER, Headgear.PAGDI_TURBAN, MustacheStyle.FULL_BEARD, OutfitStyle.KURTA_DHOTI, false, false, 1.01f, 1.05f, 0.84f, 0.92f, "tractor"),

        // 45–54: Extended Comedy Cast
        SeedSpec("pahalwan", "Dara Pahalwan", "Akhada Wrestler", "Soft-hearted muscle mountain", "#B57546", "#D62828", "#F77F00", "#FCBF49", "#1B1918", HairStyle.SHORT_PARTED, Headgear.NONE, MustacheStyle.HANDLEBAR, OutfitStyle.VEST_GAMCHA, false, false, 1.10f, 1.28f, 0.72f, 0.88f, "handpump"),
        SeedSpec("bus_conductor", "Kallu Conductor", "Roadways Staff", "Whistles to stop arguments", "#C08151", "#7F8C8D", "#34495E", "#F39C12", "#2D2A28", HairStyle.SHORT_PARTED, Headgear.GANDHI_TOPI, MustacheStyle.BUSHY, OutfitStyle.KHAKI_UNIFORM, false, false, 1.0f, 1.02f, 1.02f, 1.10f, "jhola"),
        SeedSpec("newspaper_hawker", "Bittu Paperwala", "Morning News Boy", "Shouts breaking news loudly", "#CA8B5A", "#F4A261", "#264653", "#E76F51", "#1B1A19", HairStyle.SPIKY_YOUTH, Headgear.NONE, MustacheStyle.NONE, OutfitStyle.SHIRT_PANTS, false, false, 0.89f, 0.86f, 1.28f, 1.18f, "cycle"),
        SeedSpec("sweet_kaka", "Gopal Kaka", "Retired Elder", "Sits at chaupal all day", "#C68757", "#E6CCB2", "#DDB892", "#9C6644", "#B0ACA8", HairStyle.GREY_ELDER, Headgear.MUFFLER, MustacheStyle.FULL_BEARD, OutfitStyle.KURTA_DHOTI, true, false, 0.96f, 1.06f, 0.84f, 0.86f, "charpai"),
        SeedSpec("band_master", "Master Bandwala", "Wedding Brass Lead", "Plays dramatic trumpet stings", "#B77849", "#9B2226", "#E9D8A6", "#EE9B00", "#292624", HairStyle.SLICK_BACK, Headgear.PAGDI_TURBAN, MustacheStyle.HANDLEBAR, OutfitStyle.NEHRU_JACKET, false, false, 1.01f, 1.04f, 0.95f, 1.04f, "mic_loudspeaker"),
        SeedSpec("tubewell_operator", "Shambhu Tubewell", "Water Supply Guy", "Turns water on for 3 minutes", "#B27345", "#588157", "#344E41", "#DAD7CD", "#34312F", HairStyle.BALDING_SIDE, Headgear.GAMCHA_HEAD, MustacheStyle.BUSHY, OutfitStyle.KURTA_PYJAMA, false, false, 0.99f, 1.02f, 0.90f, 0.96f, "handpump"),
        SeedSpec("chakki_wala", "Chakki Chacha", "Flour Mill Owner", "Covered in dramatic flour dust", "#CFA078", "#E5E5E5", "#A5A58D", "#6B705C", "#9E9A96", HairStyle.GREY_ELDER, Headgear.GAMCHA_HEAD, MustacheStyle.BUSHY, OutfitStyle.KURTA_DHOTI, false, false, 1.0f, 1.12f, 0.86f, 0.92f, "jhola"),
        SeedSpec("village_reporter", "Reporter Aajtakia", "Local YouTuber", "Sticks mic in everyone's face", "#D69868", "#E63946", "#1D3557", "#F1FAEE", "#1D1B1A", HairStyle.SLICK_BACK, Headgear.NONE, MustacheStyle.STUBBLE, OutfitStyle.NEHRU_JACKET, true, false, 1.0f, 0.95f, 1.12f, 1.18f, "mic_loudspeaker"),
        SeedSpec("city_bunty", "Bunty From Delhi", "Visiting Cousin", "Complains about WiFi nonstop", "#E6B284", "#F72585", "#3A0CA3", "#4CC9F0", "#191716", HairStyle.SPIKY_YOUTH, Headgear.NONE, MustacheStyle.NONE, OutfitStyle.SHIRT_PANTS, true, false, 1.01f, 0.90f, 1.16f, 1.14f, "tea_cup"),
        SeedSpec("rinki_ji", "Rinki Dubey", "Pradhan's Daughter", "Maroon/red kurti with white print, long dark open hair, small earrings", "#E5B082", "#9F1239", "#F8F0E5", "#FFFDF9", "#1C1818", HairStyle.LONG_OPEN, Headgear.NONE, MustacheStyle.NONE, OutfitStyle.KURTI_SALWAR, false, true, 0.95f, 0.89f, 1.34f, 1.04f, "tea_cup", earrings = true, floralPrint = true),
        SeedSpec("extra_villager", "Extra Villager", "Phulera Resident", "Curious bystander with gamcha & opinions", "#C48453", "#4B8673", "#ECE2D0", "#D97706", "#231F1E", HairStyle.SHORT_PARTED, Headgear.GAMCHA_HEAD, MustacheStyle.PENCIL, OutfitStyle.KURTA_PYJAMA, false, false, 0.98f, 0.96f, 1.04f, 1.02f, "tea_cup")
    ).map { spec ->
        CharacterRig(
            id = spec.id,
            name = spec.name,
            role = spec.role,
            archetype = spec.archetype,
            skinTone = hex(spec.skin),
            primaryClothColor = hex(spec.primary),
            secondaryClothColor = hex(spec.secondary),
            accentColor = hex(spec.accent),
            hairColor = hex(spec.hair),
            hairStyle = spec.hairStyle,
            headgear = spec.headgear,
            mustacheStyle = spec.mustache,
            outfitStyle = spec.outfit,
            hasGlasses = spec.glasses,
            isFemale = spec.female,
            heightScale = spec.hScale,
            widthScale = spec.wScale,
            voicePitch = spec.pitch,
            voiceRate = spec.rate,
            defaultPropId = spec.prop,
            hasCheckeredPattern = spec.checkered,
            hasGreyStreaks = spec.greyStreaks,
            hasShoulderGamchha = spec.shoulderGamchha,
            hasNeckGamchha = spec.neckGamchha,
            hasSunglasses = spec.sunglasses,
            hasBangles = spec.bangles,
            hasEarrings = spec.earrings,
            hasFloralPrint = spec.floralPrint,
            hasSharpBindi = spec.sharpBindi,
            parts = RigPartSlots(
                head = "${spec.id}_head",
                eyes = "eyes_auto_blink",
                mouth = "mouth_6shape_lipsync",
                torso = "torso_${spec.outfit.name.lowercase()}",
                leftArm = "arm_l_articulated",
                rightArm = "arm_r_articulated",
                leftLeg = "leg_l_articulated",
                rightLeg = "leg_r_articulated",
                handProp = spec.prop
            )
        )
    }

    fun findById(id: String, customRigs: List<CharacterRig> = emptyList()): CharacterRig {
        val canonicalId = com.example.engine.PhuleraLoreEngine.resolveCanonicalCharacterId(id) ?: id
        return customRigs.firstOrNull { it.id.equals(id, ignoreCase = true) || it.id.equals(canonicalId, ignoreCase = true) }
            ?: starterPack50.firstOrNull { it.id.equals(canonicalId, ignoreCase = true) }
            ?: starterPack50.firstOrNull { it.id.equals(id, ignoreCase = true) }
            ?: starterPack50.firstOrNull { it.name.contains(id, ignoreCase = true) }
            ?: starterPack50.first()
    }

    /**
     * Parses a ChromaToons-style JSON character rig descriptor into a modular GramToon CharacterRig.
     */
    fun parseChromaToonsRigJson(rawJson: String): CharacterRig {
        val obj = JSONObject(rawJson)
        val rawName = obj.optString("name", obj.optString("characterName", "Custom Rig")).ifBlank { "Custom Rig" }
        val id = obj.optString("id", rawName.lowercase().replace(Regex("[^a-z0-9]+"), "_"))
        val role = obj.optString("role", "Imported ChromaToons Rig")
        val archetype = obj.optString("archetype", obj.optString("description", "Custom 2D modular rig"))

        fun parseColorSafe(key: String, fallback: String): Int {
            val v = obj.optString(key, fallback)
            return runCatching { Color.parseColor(if (v.startsWith("#")) v else "#$v") }
                .getOrElse { Color.parseColor(fallback) }
        }

        val partsObj = obj.optJSONObject("parts")
        val slots = RigPartSlots(
            head = partsObj?.optString("head", "custom_head") ?: "custom_head",
            eyes = partsObj?.optString("eyes", "eyes_auto_blink") ?: "eyes_auto_blink",
            mouth = partsObj?.optString("mouth", "mouth_6shape_lipsync") ?: "mouth_6shape_lipsync",
            torso = partsObj?.optString("torso", "custom_torso") ?: "custom_torso",
            leftArm = partsObj?.optString("leftArm", "custom_left_arm") ?: "custom_left_arm",
            rightArm = partsObj?.optString("rightArm", "custom_right_arm") ?: "custom_right_arm",
            leftLeg = partsObj?.optString("leftLeg", "custom_left_leg") ?: "custom_left_leg",
            rightLeg = partsObj?.optString("rightLeg", "custom_right_leg") ?: "custom_right_leg",
            handProp = partsObj?.optString("handProp")?.takeIf { it.isNotBlank() && it != "null" }
        )

        val headgear = runCatching { Headgear.valueOf(obj.optString("headgear", "NONE").uppercase()) }.getOrDefault(Headgear.PAGDI_TURBAN)
        val mustache = runCatching { MustacheStyle.valueOf(obj.optString("mustacheStyle", "HANDLEBAR").uppercase()) }.getOrDefault(MustacheStyle.HANDLEBAR)
        val outfit = runCatching { OutfitStyle.valueOf(obj.optString("outfitStyle", "KURTA_PYJAMA").uppercase()) }.getOrDefault(OutfitStyle.KURTA_PYJAMA)
        val hair = runCatching { HairStyle.valueOf(obj.optString("hairStyle", "SHORT_PARTED").uppercase()) }.getOrDefault(HairStyle.SHORT_PARTED)

        return CharacterRig(
            id = id,
            name = rawName,
            role = role,
            archetype = archetype,
            skinTone = parseColorSafe("skinTone", "#D89A68"),
            primaryClothColor = parseColorSafe("primaryClothColor", "#F59E0B"),
            secondaryClothColor = parseColorSafe("secondaryClothColor", "#334155"),
            accentColor = parseColorSafe("accentColor", "#E63946"),
            hairColor = parseColorSafe("hairColor", "#221F1E"),
            hairStyle = hair,
            headgear = headgear,
            mustacheStyle = mustache,
            outfitStyle = outfit,
            hasGlasses = obj.optBoolean("hasGlasses", false),
            isFemale = obj.optBoolean("isFemale", false),
            heightScale = obj.optDouble("heightScale", 1.0).toFloat().coerceIn(0.8f, 1.2f),
            widthScale = obj.optDouble("widthScale", 1.0).toFloat().coerceIn(0.8f, 1.3f),
            voicePitch = obj.optDouble("voicePitch", 1.0).toFloat().coerceIn(0.65f, 1.5f),
            voiceRate = obj.optDouble("voiceRate", 1.0).toFloat().coerceIn(0.75f, 1.35f),
            defaultPropId = slots.handProp,
            parts = slots,
            isCustomImported = true
        )
    }

    fun exportRigToChromaToonsJson(rig: CharacterRig): String {
        val parts = JSONObject().apply {
            put("head", rig.parts.head)
            put("eyes", rig.parts.eyes)
            put("mouth", rig.parts.mouth)
            put("torso", rig.parts.torso)
            put("leftArm", rig.parts.leftArm)
            put("rightArm", rig.parts.rightArm)
            put("leftLeg", rig.parts.leftLeg)
            put("rightLeg", rig.parts.rightLeg)
            put("handProp", rig.parts.handProp ?: JSONObject.NULL)
        }
        return JSONObject().apply {
            put("format", "gramtoon_chromatoons_rig_v1")
            put("id", rig.id)
            put("name", rig.name)
            put("role", rig.role)
            put("archetype", rig.archetype)
            put("skinTone", String.format("#%06X", 0xFFFFFF and rig.skinTone))
            put("primaryClothColor", String.format("#%06X", 0xFFFFFF and rig.primaryClothColor))
            put("secondaryClothColor", String.format("#%06X", 0xFFFFFF and rig.secondaryClothColor))
            put("accentColor", String.format("#%06X", 0xFFFFFF and rig.accentColor))
            put("hairStyle", rig.hairStyle.name)
            put("headgear", rig.headgear.name)
            put("mustacheStyle", rig.mustacheStyle.name)
            put("outfitStyle", rig.outfitStyle.name)
            put("hasGlasses", rig.hasGlasses)
            put("isFemale", rig.isFemale)
            put("voicePitch", rig.voicePitch)
            put("voiceRate", rig.voiceRate)
            put("parts", parts)
        }.toString(2)
    }
}
