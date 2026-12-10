package com.example.youtube

import com.example.model.CharacterRig
import com.example.model.ComedyEpisode

/**
 * Generates high-CTR, Panchayat-focused Hindi/Hinglish SEO tags and India localization metadata
 * strictly within YouTube Data API v3's 500-character total tag limit and Make.com's 449-char CSV cap.
 *
 * Kept 100% pure-JVM (no android.* imports) for deterministic unit testing.
 */
object ViralSeoTagEngine {

    const val YOUTUBE_MAX_TOTAL_TAG_CHARS = 500
    const val SAFE_COMBINED_TAG_CHARS = 449

    const val DEFAULT_YOUTUBE_COUNTRY = "IN"
    const val DEFAULT_YOUTUBE_LOCATION = "India"
    const val DEFAULT_YOUTUBE_LANGUAGE = "hi"
    const val DEFAULT_YOUTUBE_AUDIO_LANGUAGE = "hi"
    const val DEFAULT_YOUTUBE_CATEGORY_ID = "23" // Comedy

    val CORE_PANCHAYAT_TAGS: List<String> = listOf(
        "Deshi Katha",
        "Panchayat",
        "Panchayat Season 5",
        "Phulera",
        "Sachiv Ji",
        "Pradhan Ji",
        "Banrakas",
        "Binod",
        "Dekh Raha Hai Binod",
        "Manju Devi",
        "Rinki",
        "Vikas",
        "Prahlad Cha"
    )

    val VIRAL_HINDI_COMEDY_TAGS: List<String> = listOf(
        "Hindi Comedy Animation",
        "Desi Cartoon Story",
        "Village Comedy Hindi",
        "Gaon Ki Kahani",
        "Funny Hindi Story",
        "Hindi Horror Comedy",
        "Panchayat Animation"
    )

    private val LEGACY_DEFAULT_TAGS: List<String> = listOf(
        "hindi comedy cartoon",
        "2d animation hindi",
        "panchayat style comedy",
        "village comedy story",
        "desi comedy cartoon",
        "hindi animated stories",
        "funny cartoon hindi",
        "indian comedy animation",
        "cartoon episode hindi",
        "panchayat comedy",
        "gaon ki comedy",
        "funny hindi cartoon",
        "desi comedy series",
        "2d hindi animation"
    )

    private val CHARACTER_SEO_NAMES: Map<String, String> = mapOf(
        "sachiv_ji" to "Sachiv Ji",
        "abhishek" to "Sachiv Ji",
        "pradhan_ji" to "Pradhan Ji",
        "brij_bhushan" to "Pradhan Ji",
        "banrakas" to "Banrakas",
        "bhushan" to "Banrakas",
        "binod" to "Binod",
        "manju_devi" to "Manju Devi",
        "rinki" to "Rinki",
        "rinki_ji" to "Rinki",
        "rinki_dubey" to "Rinki",
        "vikas" to "Vikas",
        "vikas_shukla" to "Vikas",
        "prahlad_cha" to "Prahlad Cha",
        "prahlad" to "Prahlad Cha",
        "kranti_devi" to "Kranti Devi",
        "mla_vidhayak" to "MLA Phulera",
        "madhav" to "Madhav",
        "police_constable" to "SI Sanjay",
        "si_sanjay" to "SI Sanjay",
        "bdo_sudhir" to "BDO Sudhir",
        "chaiwala" to "Chai Tapri Phulera"
    )

    private data class TopicMatcher(
        val keywords: List<String>,
        val seoTag: String
    )

    private val TOPIC_MATCHERS: List<TopicMatcher> = listOf(
        TopicMatcher(
            keywords = listOf("bhoot", "horror", "chudail", "daayan", "ghost", "haunted", "pret", "भूत", "चुड़ैल", "डरावना"),
            seoTag = "Phulera Bhoot Comedy"
        ),
        TopicMatcher(
            keywords = listOf("scam", "ghotala", "audit", "corruption", "file", "fund", "घोटाला", "फाइल", "कांड", "kaand"),
            seoTag = "Panchayat Ghotala"
        ),
        TopicMatcher(
            keywords = listOf("chai", "tapri", "samosa", "jalebi", "tapari", "चाय", "टपरी"),
            seoTag = "Chai Tapri Comedy"
        ),
        TopicMatcher(
            keywords = listOf("election", "chunav", "vote", "mla", "vidhayak", "pradhani", "चुनाव", "विधायक"),
            seoTag = "Phulera Election"
        ),
        TopicMatcher(
            keywords = listOf("shaadi", "baraat", "dulha", "dulhan", "vivah", "शादी", "बारात"),
            seoTag = "Gaon Ki Shaadi"
        ),
        TopicMatcher(
            keywords = listOf("cctv", "wifi", "drone", "digital", "biometric", "phone", "viral", "reel", "वाईफाई", "ड्रोन"),
            seoTag = "Digital Phulera"
        ),
        TopicMatcher(
            keywords = listOf("tanki", "water", "pani", "paani", "handpump", "टंकी", "पानी"),
            seoTag = "Phulera Water Tanki"
        ),
        TopicMatcher(
            keywords = listOf("mandir", "shiva", "pandit", "puja", "मंदिर", "पंडित"),
            seoTag = "Mandir Phulera"
        ),
        TopicMatcher(
            keywords = listOf("police", "thana", "daroga", "inspector", "lathi", "थाना", "पुलिस"),
            seoTag = "Phulera Police Comedy"
        ),
        TopicMatcher(
            keywords = listOf("night", "raat", "andhera", "mashaal", "torch", "रात", "अंधेरा"),
            seoTag = "Raat Ka Tamasha"
        )
    )

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "this", "that", "from", "into", "ka", "ki", "ke", "ko",
        "mein", "par", "se", "aur", "hai", "hain", "kya", "episode", "ep", "part", "story",
        "hindi", "comedy", "deshi", "katha", "phulera", "panchayat", "cartoon", "video",
        "का", "की", "के", "को", "में", "पर", "से", "और", "है", "हैं", "क्या"
    )

    /**
     * Computes YouTube Data API v3's effective tag budget length:
     * YouTube wraps any tag containing whitespace in double quotes (`+2` chars) and joins tags with `,`.
     */
    fun computeYouTubeTagCharacterCount(tags: List<String>): Int {
        if (tags.isEmpty()) return 0
        var total = 0
        tags.forEachIndexed { index, raw ->
            val clean = raw.trim()
            if (clean.isEmpty()) return@forEachIndexed
            if (index > 0 && total > 0) total += 1 // comma separator
            total += if (clean.any { it.isWhitespace() }) clean.length + 2 else clean.length
        }
        return total
    }

    /**
     * Extracts clean, viewer-friendly character names present in the loaded episode's scenes and dialogue cues.
     */
    fun extractEpisodeCastTags(
        episode: ComedyEpisode,
        customRigs: List<CharacterRig> = emptyList()
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val rigNameMap = customRigs.associate { it.id.lowercase() to it.name }

        fun recordId(rawId: String?, weight: Int) {
            val id = rawId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
            val mapped = CHARACTER_SEO_NAMES[id]
                ?: rigNameMap[id]
                ?: id.split('_')
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { part ->
                        part.replaceFirstChar { c -> c.uppercaseChar() }
                    }
            if (mapped.isNotBlank()) {
                counts[mapped] = (counts[mapped] ?: 0) + weight
            }
        }

        episode.scenes.forEach { scene ->
            scene.charactersPresent.forEach { placement ->
                recordId(placement.characterId, 1)
            }
            scene.dialogueLines.forEach { line ->
                recordId(line.speakerId, 3)
                recordId(line.cueLeftCharacterId, 1)
                recordId(line.cueRightCharacterId, 1)
                recordId(line.reactionTargetId, 2)
                line.customCast?.forEach { member ->
                    recordId(member.name, 1)
                }
            }
        }

        if (counts.isEmpty()) {
            recordId(episode.youtubeMetadata.leadCharacterId, 2)
            recordId(episode.youtubeMetadata.coStarCharacterId, 2)
        }

        return counts.entries
            .sortedByDescending { it.value }
            .map { it.key }
    }

    /**
     * Extracts 3–4 episode-specific topic/genre keywords dynamically from the episode JSON
     * (`title`, `synopsis`, `scenes`, `stageObjects`, and dialogue text).
     */
    fun extractEpisodeTopicKeywords(
        episode: ComedyEpisode,
        maxCount: Int = 4
    ): List<String> {
        val corpus = buildString {
            append(episode.title).append(' ')
            append(episode.subtitle).append(' ')
            append(episode.synopsis).append(' ')
            episode.scenes.forEach { scene ->
                append(scene.title).append(' ')
                append(scene.backgroundId).append(' ')
                scene.stageObjects.forEach { append(it).append(' ') }
                scene.dialogueLines.forEach { line ->
                    append(line.text).append(' ')
                    append(line.cameraCue.name).append(' ')
                    append(line.emotion.name).append(' ')
                    line.stageObjects.forEach { append(it).append(' ') }
                    line.cutawayBubble?.label?.let { append(it).append(' ') }
                }
            }
        }.lowercase()

        val collected = mutableListOf<String>()
        val seen = HashSet<String>()

        fun addTopic(candidate: String) {
            val clean = candidate.replace("#", "").replace(MULTI_SPACE_REGEX, " ").trim()
            if (clean.length < 3 || clean.length > 34) return
            val key = clean.lowercase()
            if (seen.add(key)) {
                collected.add(clean)
            }
        }

        for (matcher in TOPIC_MATCHERS) {
            if (collected.size >= maxCount) break
            if (matcher.keywords.any { kw -> corpus.contains(kw) }) {
                addTopic(matcher.seoTag)
            }
        }

        // Fill up to 3-4 topic keywords using clean title / synopsis tokens if needed
        if (collected.size < maxCount) {
            val cleanTitle = stripTitleBrandSuffix(episode.title)
            val titleTokens = cleanTitle
                .replace(Regex("[,|!?:;\"'()\\[\\]]"), " ")
                .split(MULTI_SPACE_REGEX)
                .map { it.trim() }
                .filter { it.length >= 3 && it.lowercase() !in STOP_WORDS }

            for (i in titleTokens.indices) {
                if (collected.size >= maxCount) break
                val token = titleTokens[i]
                addTopic("$token Phulera")
            }
        }

        // Ensure sensible default topic tags if episode metadata was sparse
        if (collected.size < 3) {
            listOf("Phulera Village Comedy", "Panchayat Chaos", "Desi Gaon Humor").forEach { fallback ->
                if (collected.size < 3) addTopic(fallback)
            }
        }

        return collected.take(maxCount)
    }

    /**
     * Builds the complete Viral SEO tag list strictly under YouTube's 500-char total tag budget
     * and Make.com's 449-char CSV budget, combining:
     * 1. Episode Main Title (concise lead tag)
     * 2. Active Cast names & 3-4 Episode Topic keywords
     * 3. Custom user tags (any non-default additions from `userBaseTagsText`)
     * 4. Core Panchayat & Deshi Katha SEO tags
     * 5. Viral Hindi Comedy Animation tags
     */
    fun buildViralSeoTags(
        episode: ComedyEpisode,
        episodeMainTitle: String,
        userBaseTagsText: String = "",
        customRigs: List<CharacterRig> = emptyList(),
        maxCsvChars: Int = SAFE_COMBINED_TAG_CHARS,
        maxYouTubeChars: Int = YOUTUBE_MAX_TOTAL_TAG_CHARS
    ): List<String> {
        val candidates = mutableListOf<String>()

        val cleanLead = stripTitleBrandSuffix(
            episodeMainTitle.ifBlank { episode.title }
        ).trim()
        if (cleanLead.isNotBlank()) {
            candidates.add(truncateCleanAtWordBoundary(cleanLead, 44))
        }

        // Dynamic cast & topic keywords from loaded episode JSON
        val castTags = extractEpisodeCastTags(episode, customRigs)
        val topicTags = extractEpisodeTopicKeywords(episode, maxCount = 4)
        castTags.take(4).forEach { candidates.add(it) }
        topicTags.forEach { candidates.add(it) }

        // Preserve any explicit custom user tags entered in the Tags field that aren't in preset/legacy pools
        val presetLower = (CORE_PANCHAYAT_TAGS + VIRAL_HINDI_COMEDY_TAGS + LEGACY_DEFAULT_TAGS)
            .map { it.lowercase() }
            .toSet()
        val parsedUserTags = userBaseTagsText
            .split(',', '\n', '\r')
            .map { it.replace("#", "").replace(MULTI_SPACE_REGEX, " ").trim() }
            .filter { it.isNotBlank() }

        val customUserAdditions = parsedUserTags.filter { it.lowercase() !in presetLower }
        customUserAdditions.take(4).forEach { candidates.add(it) }

        // Mandatory core Panchayat + Viral Hindi tags
        candidates.addAll(CORE_PANCHAYAT_TAGS)
        candidates.addAll(VIRAL_HINDI_COMEDY_TAGS)

        // Append any remaining base tags from template/metadata
        parsedUserTags.forEach { candidates.add(it) }
        episode.youtubeMetadata.tags.forEach { candidates.add(it) }

        val finalTags = mutableListOf<String>()
        val seenLower = HashSet<String>()
        var currentCsvLen = 0

        for (rawCandidate in candidates) {
            val clean = rawCandidate
                .replace("#", "")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
            if (clean.isBlank() || clean.length > 50) continue

            val key = clean.lowercase()
            if (key in seenLower) continue

            val nextCsvLen = if (finalTags.isEmpty()) clean.length else currentCsvLen + 1 + clean.length
            if (nextCsvLen > maxCsvChars) continue

            val candidateList = finalTags + clean
            if (computeYouTubeTagCharacterCount(candidateList) > maxYouTubeChars) continue

            seenLower.add(key)
            finalTags.add(clean)
            currentCsvLen = nextCsvLen
        }

        return finalTags
    }

    fun stripTitleBrandSuffix(rawTitle: String): String {
        val trimmed = rawTitle.trim()
        val pipeIdx = trimmed.indexOf('|')
        val base = if (pipeIdx > 0) trimmed.substring(0, pipeIdx).trim() else trimmed
        return base.replace(MULTI_SPACE_REGEX, " ").trim()
    }

    private fun truncateCleanAtWordBoundary(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val sliced = text.take(maxChars)
        val lastSpace = sliced.lastIndexOf(' ')
        return if (lastSpace >= maxChars / 2) sliced.substring(0, lastSpace).trim() else sliced.trim()
    }
}
