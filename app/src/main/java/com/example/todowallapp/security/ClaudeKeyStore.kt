package com.example.todowallapp.security

import android.content.Context

// DISTRIBUTION NOTE: This store uses plain SharedPreferences (not encrypted) so that
// API keys survive app reinstalls via Android Auto Backup. This is acceptable for a
// single-user kiosk device where disk is physically controlled. If this app is ever
// distributed to untrusted devices or multiple users, switch back to
// EncryptedSharedPreferences (and accept that keys won't persist across reinstalls)
// or use a server-side key vault.

/** Stores the user's Claude API key. */
class ClaudeKeyStore internal constructor(
    private val keyValueStore: KeyValueStore
) {
    constructor(context: Context) : this(
        SharedPreferencesKeyValueStore(
            context.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        )
    )

    fun getApiKey(): String? {
        return keyValueStore.getTrimmedString(KEY_NAME)
    }

    fun hasApiKey(): Boolean = getApiKey() != null

    fun setApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        require(trimmed.isNotEmpty()) { "API key cannot be blank" }
        keyValueStore.putString(KEY_NAME, trimmed)
    }

    fun clearApiKey() {
        keyValueStore.remove(KEY_NAME)
    }

    companion object {
        private const val PREF_FILE = "claude_api_prefs"
        private const val KEY_NAME = "claude_api_key"
    }
}
