package com.example.youtube

import android.content.Context
import com.example.model.YouTubeMetadata

const val DEFAULT_YOUTUBE_TITLE_SUFFIX = " | Deshi Katha | Hindi 2D Comedy Cartoon 😂"

const val DEFAULT_YOUTUBE_DESCRIPTION_TEMPLATE =
    "{{EPISODE_TITLE}} — Watch this hilarious 2D animated Hindi comedy episode only on Deshi Katha! 🎬\n\n" +
        "Agar aapko gaon ki chaupal ke kisse, Panchayat-style desi humor aur mazedar animated kahaniyan pasand hain, toh video ko Like, Share aur Channel ko Subscribe zaroor karein!\n\n" +
        "Disclaimer: All stories, names, characters, and incidents portrayed in this video are purely fictitious and created for entertainment for audiences aged 13 and above only (not meant for kids).\n\n" +
        "#DeshiKatha #HindiComedyCartoon #2DAnimation #DesiComedy #PanchayatStyle #VillageComedy #HindiStories"

const val DEFAULT_YOUTUBE_BASE_TAGS =
    "deshi katha, hindi comedy cartoon, 2d animation hindi, panchayat style comedy, village comedy story, " +
        "desi comedy cartoon, hindi animated stories, funny cartoon hindi, gaon ki kahani, " +
        "indian comedy animation, cartoon episode hindi"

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
     * Prepends the current Episode Main Title as the #1 tag followed by all saved universal tags,
     * deduplicating case-insensitively while preserving order.
     */
    fun buildFinalTagsList(episodeMainTitle: String): List<String> {
        val result = mutableListOf<String>()
        val seenLower = HashSet<String>()

        fun addTagIfUnique(raw: String) {
            val cleaned = raw.trim().removePrefix("#").trim()
            if (cleaned.isEmpty()) return
            val key = cleaned.lowercase()
            if (seenLower.add(key)) {
                result.add(cleaned)
            }
        }

        val cleanMain = episodeMainTitle.trim()
        if (cleanMain.isNotEmpty()) {
            addTagIfUnique(cleanMain)
        }
        baseTagsText.split(',', '\n').forEach { token ->
            addTagIfUnique(token)
        }
        return result
    }

    fun buildFinalTagsCsv(episodeMainTitle: String): String {
        return buildFinalTagsList(episodeMainTitle).joinToString(", ")
    }

    fun applyToMetadata(baseMetadata: YouTubeMetadata, episodeMainTitle: String): YouTubeMetadata {
        val finalTitle = buildFinalTitle(episodeMainTitle)
            .ifBlank { "Deshi Katha Comedy Episode" }
        return baseMetadata.copy(
            title = finalTitle,
            description = buildPopulatedDescription(episodeMainTitle),
            tags = buildFinalTagsList(episodeMainTitle)
        )
    }

    companion object {
        private val PLACEHOLDER_REGEX = Regex("\\{\\{\\s*EPISODE_TITLE\\s*\\}\\}", RegexOption.IGNORE_CASE)
    }
}

/**
 * Persists the user's reusable Deshi Katha YouTube Upload Template locally via SharedPreferences
 * so the suffix, description template, and base tags remain saved across app restarts.
 */
class YouTubeTemplateStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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
        private const val KEY_TITLE_SUFFIX = "yt_title_suffix"
        private const val KEY_DESCRIPTION_TEMPLATE = "yt_description_template"
        private const val KEY_BASE_TAGS = "yt_base_tags"
    }
}
