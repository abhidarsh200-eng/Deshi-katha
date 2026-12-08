package com.example.ai

import android.content.Context

/**
 * Persists the user's OpenRouter API Key (`sk-or-v1-...`) locally on-device in private app
 * preferences under `gramtoon_openrouter_key`. Never logs or exposes the raw key.
 */
class OpenRouterApiKeyStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadApiKey(): String {
        return prefs.getString(KEY_OPENROUTER_API_KEY, "")?.trim().orEmpty()
    }

    fun saveApiKey(rawKey: String): String {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_OPENROUTER_API_KEY).apply()
        } else {
            prefs.edit().putString(KEY_OPENROUTER_API_KEY, cleaned).apply()
        }
        return cleaned
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY_OPENROUTER_API_KEY).apply()
    }

    fun hasApiKey(): Boolean = loadApiKey().isNotBlank()

    companion object {
        private const val PREFS_NAME = "gramtoon_ai_director_prefs"
        const val KEY_OPENROUTER_API_KEY = "gramtoon_openrouter_key"
    }
}
