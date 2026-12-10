package com.example.youtube

import android.content.Context
import com.example.model.CharacterRig
import com.example.model.ComedyEpisode
import com.example.model.YouTubeMetadata
import org.json.JSONObject
import java.io.File

const val DEFAULT_YOUTUBE_TITLE_SUFFIX = " | Deshi Katha | Hindi Comedy Animation 😂"

const val DEFAULT_YOUTUBE_DESCRIPTION_TEMPLATE =
    "{{EPISODE_TITLE}} — Watch this hilarious animated Hindi comedy episode from Phulera only on Deshi Katha! 🎬\n\n" +
        "Agar aapko Phulera gaon, Sachiv Ji, Pradhan Ji, Banrakas aur Binod ke mazedar kisse pasand hain, toh video ko Like, Share aur Channel ko Subscribe zaroor karein!\n\n" +
        "Location: India | Language: Hindi\n\n" +
        "Disclaimer: All stories, names, characters, and incidents portrayed in this video are purely fictitious and created for entertainment for audiences aged 13 and above only (not meant for kids).\n\n" +
        "#DeshiKatha #Panchayat #Phulera #Banrakas #Binod #DekhRahaHaiBinod #HindiComedyAnimation #VillageComedyHindi"

val DEFAULT_YOUTUBE_BASE_TAGS: String =
    (ViralSeoTagEngine.CORE_PANCHAYAT_TAGS + ViralSeoTagEngine.VIRAL_HINDI_COMEDY_TAGS)
        .joinToString(", ")

data class YouTubeUploadTemplate(
    val titleSuffix: String = DEFAULT_YOUTUBE_TITLE_SUFFIX,
    val descriptionTemplate: String = DEFAULT_YOUTUBE_DESCRIPTION_TEMPLATE,
    val baseTagsText: String = DEFAULT_YOUTUBE_BASE_TAGS
) {
    /**
     * Combines the Episode Main Title + Reusable Suffix cleanly.
     */
    fun buildFinalTitle(episodeMainTitle: String): String {
        val cleanMain = episodeMainTitle.trim()
        return if (cleanMain.isEmpty()) {
            titleSuffix.trim()
        } else {
            "$cleanMain$titleSuffix"
        }
    }

    /**
     * Dynamically injects the current Episode Main Title into every `{{EPISODE_TITLE}}` placeholder.
     */
    fun buildPopulatedDescription(episodeMainTitle: String): String {
        val cleanMain = episodeMainTitle.trim().ifBlank { "Deshi Katha Comedy Episode" }
        return PLACEHOLDER_REGEX.replace(descriptionTemplate, Regex.escapeReplacement(cleanMain))
    }

    /**
     * Prepends the current Episode Main Title as the #1 tag followed by viral SEO tags,
     * deduplicating case-insensitively while strictly obeying YouTube's 500-char limit.
     */
    fun buildFinalTagsList(
        episodeMainTitle: String,
        episode: ComedyEpisode? = null,
        customRigs: List<CharacterRig> = emptyList()
    ): List<String> {
        if (episode != null) {
            return ViralSeoTagEngine.buildViralSeoTags(
                episode = episode,
                episodeMainTitle = episodeMainTitle,
                userBaseTagsText = baseTagsText,
                customRigs = customRigs
            )
        }
        val result = mutableListOf<String>()
        val seenLower = HashSet<String>()
        var csvLen = 0

        fun addTagIfUnique(raw: String) {
            val cleaned = raw.trim().removePrefix("#").trim()
            if (cleaned.isEmpty()) return
            val key = cleaned.lowercase()
            if (key in seenLower) return
            val nextCsv = if (result.isEmpty()) cleaned.length else csvLen + 1 + cleaned.length
            if (nextCsv > ViralSeoTagEngine.SAFE_COMBINED_TAG_CHARS) return
            if (ViralSeoTagEngine.computeYouTubeTagCharacterCount(result + cleaned) > ViralSeoTagEngine.YOUTUBE_MAX_TOTAL_TAG_CHARS) return
            seenLower.add(key)
            result.add(cleaned)
            csvLen = nextCsv
        }

        val cleanMain = ViralSeoTagEngine.stripTitleBrandSuffix(episodeMainTitle)
        if (cleanMain.isNotEmpty()) {
            addTagIfUnique(cleanMain.take(44).trim())
        }
        baseTagsText.split(',', '\n').forEach { token ->
            addTagIfUnique(token)
        }
        (ViralSeoTagEngine.CORE_PANCHAYAT_TAGS + ViralSeoTagEngine.VIRAL_HINDI_COMEDY_TAGS).forEach { tag ->
            addTagIfUnique(tag)
        }
        return result
    }

    fun buildFinalTagsCsv(
        episodeMainTitle: String,
        episode: ComedyEpisode? = null,
        customRigs: List<CharacterRig> = emptyList()
    ): String {
        return buildFinalTagsList(episodeMainTitle, episode, customRigs).joinToString(", ")
    }

    fun applyToMetadata(
        baseMetadata: YouTubeMetadata,
        episodeMainTitle: String,
        episode: ComedyEpisode? = null,
        customRigs: List<CharacterRig> = emptyList()
    ): YouTubeMetadata {
        val finalTitle = buildFinalTitle(episodeMainTitle)
            .ifBlank { "Deshi Katha Comedy Episode" }
        return baseMetadata.copy(
            title = finalTitle,
            description = buildPopulatedDescription(episodeMainTitle),
            tags = buildFinalTagsList(episodeMainTitle, episode, customRigs)
        )
    }

    companion object {
        private val PLACEHOLDER_REGEX = Regex("\\{\\{\\s*EPISODE_TITLE\\s*\\}\\}", RegexOption.IGNORE_CASE)
    }
}

data class PermanentAutomationConnections(
    val makeWebhookUrl: String = "",
    val isMakeWebhookLocked: Boolean = false,
    val cloudinaryCloudName: String = "",
    val cloudinaryUploadPreset: String = "",
    val isCloudinaryLocked: Boolean = false,
    val makeVideoFileUrl: String = "",
    val alsoInstagramReels: Boolean = true,
    val driveSyncWebhookUrl: String = ""
)

/**
 * Dual-layer permanent local persistence (SharedPreferences + durable internal JSON store)
 * so reusable templates, Make.com Webhook URL, and Cloudinary Auto-Host credentials
 * survive app reloads/restarts without ever needing re-entry.
 */
class YouTubeTemplateStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val durableJsonFile = File(appContext.filesDir, PERMANENT_CONNECTIONS_FILE)

    fun loadTemplate(): YouTubeUploadTemplate {
        val suffix = prefs.getString(KEY_TITLE_SUFFIX, DEFAULT_YOUTUBE_TITLE_SUFFIX)
            ?: DEFAULT_YOUTUBE_TITLE_SUFFIX
        val description = prefs.getString(KEY_DESCRIPTION_TEMPLATE, DEFAULT_YOUTUBE_DESCRIPTION_TEMPLATE)
            ?: DEFAULT_YOUTUBE_DESCRIPTION_TEMPLATE
        val baseTags = prefs.getString(KEY_BASE_TAGS, DEFAULT_YOUTUBE_BASE_TAGS)
            ?: DEFAULT_YOUTUBE_BASE_TAGS
        return YouTubeUploadTemplate(
            titleSuffix = suffix,
            descriptionTemplate = description,
            baseTagsText = baseTags
        )
    }

    fun saveTitleSuffix(suffix: String) {
        prefs.edit().putString(KEY_TITLE_SUFFIX, suffix).apply()
    }

    fun saveDescriptionTemplate(template: String) {
        prefs.edit().putString(KEY_DESCRIPTION_TEMPLATE, template).apply()
    }

    fun saveBaseTags(tagsCsv: String) {
        prefs.edit().putString(KEY_BASE_TAGS, tagsCsv).apply()
    }

    fun loadPermanentConnections(): PermanentAutomationConnections {
        val fileJson = runCatching {
            if (durableJsonFile.exists()) JSONObject(durableJsonFile.readText(Charsets.UTF_8)) else null
        }.getOrNull()

        val webhookUrl = prefs.getString(KEY_MAKE_WEBHOOK_URL, "").orEmpty()
            .ifBlank { fileJson?.optString(KEY_MAKE_WEBHOOK_URL).orEmpty() }
            .trim()
        val isValidWebhook = webhookUrl.startsWith("https://", ignoreCase = true) ||
            webhookUrl.startsWith("http://", ignoreCase = true)
        val webhookLocked = if (isValidWebhook) {
            if (prefs.contains(KEY_MAKE_WEBHOOK_LOCKED)) {
                prefs.getBoolean(KEY_MAKE_WEBHOOK_LOCKED, true)
            } else {
                fileJson?.optBoolean(KEY_MAKE_WEBHOOK_LOCKED, true) ?: true
            }
        } else false

        val cloudName = prefs.getString(KEY_CLOUDINARY_CLOUD_NAME, "").orEmpty()
            .ifBlank { fileJson?.optString(KEY_CLOUDINARY_CLOUD_NAME).orEmpty() }
            .trim()
        val uploadPreset = prefs.getString(KEY_CLOUDINARY_UPLOAD_PRESET, "").orEmpty()
            .ifBlank { fileJson?.optString(KEY_CLOUDINARY_UPLOAD_PRESET).orEmpty() }
            .trim()
        val isValidCloudinary = cloudName.isNotBlank() && uploadPreset.isNotBlank()
        val cloudinaryLocked = if (isValidCloudinary) {
            if (prefs.contains(KEY_CLOUDINARY_LOCKED)) {
                prefs.getBoolean(KEY_CLOUDINARY_LOCKED, true)
            } else {
                fileJson?.optBoolean(KEY_CLOUDINARY_LOCKED, true) ?: true
            }
        } else false

        val videoFileUrl = prefs.getString(KEY_MAKE_VIDEO_URL, "").orEmpty()
            .ifBlank { fileJson?.optString(KEY_MAKE_VIDEO_URL).orEmpty() }
            .trim()

        val alsoInstagram = when {
            prefs.contains(KEY_ALSO_INSTAGRAM_REELS) -> prefs.getBoolean(KEY_ALSO_INSTAGRAM_REELS, true)
            fileJson != null && fileJson.has(KEY_ALSO_INSTAGRAM_REELS) -> fileJson.optBoolean(KEY_ALSO_INSTAGRAM_REELS, true)
            else -> true
        }

        val driveSyncWebhook = prefs.getString(KEY_DRIVE_SYNC_WEBHOOK_URL, "").orEmpty()
            .ifBlank { fileJson?.optString(KEY_DRIVE_SYNC_WEBHOOK_URL).orEmpty() }
            .trim()

        val connections = PermanentAutomationConnections(
            makeWebhookUrl = webhookUrl,
            isMakeWebhookLocked = webhookLocked,
            cloudinaryCloudName = cloudName,
            cloudinaryUploadPreset = uploadPreset,
            isCloudinaryLocked = cloudinaryLocked,
            makeVideoFileUrl = videoFileUrl,
            alsoInstagramReels = alsoInstagram,
            driveSyncWebhookUrl = driveSyncWebhook
        )
        // Self-heal both stores if one was recovered from the other
        persistConnectionsToBothStores(connections)
        return connections
    }

    fun savePermanentConnections(connections: PermanentAutomationConnections) {
        persistConnectionsToBothStores(connections)
    }

    private fun persistConnectionsToBothStores(c: PermanentAutomationConnections) {
        prefs.edit()
            .putString(KEY_MAKE_WEBHOOK_URL, c.makeWebhookUrl.trim())
            .putBoolean(KEY_MAKE_WEBHOOK_LOCKED, c.isMakeWebhookLocked)
            .putString(KEY_CLOUDINARY_CLOUD_NAME, c.cloudinaryCloudName.trim())
            .putString(KEY_CLOUDINARY_UPLOAD_PRESET, c.cloudinaryUploadPreset.trim())
            .putBoolean(KEY_CLOUDINARY_LOCKED, c.isCloudinaryLocked)
            .putString(KEY_MAKE_VIDEO_URL, c.makeVideoFileUrl.trim())
            .putBoolean(KEY_ALSO_INSTAGRAM_REELS, c.alsoInstagramReels)
            .putString(KEY_DRIVE_SYNC_WEBHOOK_URL, c.driveSyncWebhookUrl.trim())
            .apply()

        runCatching {
            val json = JSONObject().apply {
                put(KEY_MAKE_WEBHOOK_URL, c.makeWebhookUrl.trim())
                put(KEY_MAKE_WEBHOOK_LOCKED, c.isMakeWebhookLocked)
                put(KEY_CLOUDINARY_CLOUD_NAME, c.cloudinaryCloudName.trim())
                put(KEY_CLOUDINARY_UPLOAD_PRESET, c.cloudinaryUploadPreset.trim())
                put(KEY_CLOUDINARY_LOCKED, c.isCloudinaryLocked)
                put(KEY_MAKE_VIDEO_URL, c.makeVideoFileUrl.trim())
                put(KEY_ALSO_INSTAGRAM_REELS, c.alsoInstagramReels)
                put(KEY_DRIVE_SYNC_WEBHOOK_URL, c.driveSyncWebhookUrl.trim())
            }
            durableJsonFile.writeText(json.toString(), Charsets.UTF_8)
        }
    }

    fun resetToDefaults(): YouTubeUploadTemplate {
        val defaults = YouTubeUploadTemplate()
        prefs.edit()
            .putString(KEY_TITLE_SUFFIX, defaults.titleSuffix)
            .putString(KEY_DESCRIPTION_TEMPLATE, defaults.descriptionTemplate)
            .putString(KEY_BASE_TAGS, defaults.baseTagsText)
            .apply()
        return defaults
    }

    companion object {
        private const val PREFS_NAME = "deshi_katha_youtube_template_prefs"
        private const val PERMANENT_CONNECTIONS_FILE = "deshi_katha_permanent_connections.json"
        private const val KEY_TITLE_SUFFIX = "yt_title_suffix"
        private const val KEY_DESCRIPTION_TEMPLATE = "yt_description_template"
        private const val KEY_BASE_TAGS = "yt_base_tags"
        private const val KEY_MAKE_WEBHOOK_URL = "yt_make_webhook_url"
        private const val KEY_MAKE_WEBHOOK_LOCKED = "yt_make_webhook_locked"
        private const val KEY_CLOUDINARY_CLOUD_NAME = "yt_cloudinary_cloud_name"
        private const val KEY_CLOUDINARY_UPLOAD_PRESET = "yt_cloudinary_upload_preset"
        private const val KEY_CLOUDINARY_LOCKED = "yt_cloudinary_locked"
        private const val KEY_MAKE_VIDEO_URL = "yt_make_video_url"
        private const val KEY_ALSO_INSTAGRAM_REELS = "yt_also_instagram_reels"
        private const val KEY_DRIVE_SYNC_WEBHOOK_URL = "yt_drive_sync_webhook_url"
    }
}
