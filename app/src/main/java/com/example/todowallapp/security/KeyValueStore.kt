package com.example.todowallapp.security

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * The small string key-value surface the API key stores need. It exists so the stores can be
 * tested on the JVM with a map instead of real SharedPreferences.
 */
internal interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

/** [KeyValueStore] backed by plain SharedPreferences; keys are stored under their own names. */
internal class SharedPreferencesKeyValueStore(
    private val preferences: SharedPreferences
) : KeyValueStore {
    override fun getString(key: String): String? {
        return preferences.getString(key, null)
    }

    override fun putString(key: String, value: String) {
        preferences.edit { putString(key, value) }
    }

    override fun remove(key: String) {
        preferences.edit { remove(key) }
    }
}

/** The stored value with surrounding whitespace removed, or null when absent or blank. */
internal fun KeyValueStore.getTrimmedString(key: String): String? {
    return getString(key)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
