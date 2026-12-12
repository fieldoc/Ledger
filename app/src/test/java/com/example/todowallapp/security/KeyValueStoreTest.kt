package com.example.todowallapp.security

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class KeyValueStoreTest {

    @Test
    fun `values are written under the given key and read back`() {
        val prefs = FakePreferences()
        val store = SharedPreferencesKeyValueStore(prefs.asSharedPreferences())

        store.putString("gemini_api_key", "abc")

        assertEquals(mapOf("gemini_api_key" to "abc"), prefs.values)
        assertEquals("abc", store.getString("gemini_api_key"))
        assertNull(store.getString("other"))
    }

    @Test
    fun `remove deletes only that key`() {
        val prefs = FakePreferences()
        val store = SharedPreferencesKeyValueStore(prefs.asSharedPreferences())
        store.putString("a", "1")
        store.putString("b", "2")

        store.remove("a")

        assertEquals(mapOf("b" to "2"), prefs.values)
    }

    @Test
    fun `trimmed read drops whitespace and treats blank as missing`() {
        val store = MapKeyValueStore()
        store.putString("padded", "  value \n")
        store.putString("blank", "   ")

        assertEquals("value", store.getTrimmedString("padded"))
        assertNull(store.getTrimmedString("blank"))
        assertNull(store.getTrimmedString("missing"))
    }

    @Test
    fun `weather key store keeps its key and location under the original names`() {
        val prefs = FakePreferences()
        val keyStore = WeatherKeyStore(SharedPreferencesKeyValueStore(prefs.asSharedPreferences()))

        keyStore.setApiKey(" owm ")
        keyStore.setLocation(" Victoria ")

        assertEquals(mapOf("owm_api_key" to "owm", "weather_location" to "Victoria"), prefs.values)
        assertEquals("owm", keyStore.getApiKey())
        assertEquals("Victoria", keyStore.getLocation())

        keyStore.clearApiKey()
        assertNull(keyStore.getApiKey())
    }

    private class MapKeyValueStore : KeyValueStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    /**
     * A map-backed SharedPreferences built with a dynamic proxy, because android.jar's classes are
     * stubs in unit tests. Only the calls the store makes (getString, edit, putString, remove,
     * apply) are supported.
     */
    private class FakePreferences {
        val values = mutableMapOf<String, String>()

        fun asSharedPreferences(): SharedPreferences {
            val editor = Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)
            ) { proxy, method, args ->
                when (method.name) {
                    "putString" -> { values[args[0] as String] = args[1] as String; proxy }
                    "remove" -> { values.remove(args[0] as String); proxy }
                    "apply" -> null
                    else -> error("Unsupported Editor call: ${method.name}")
                }
            } as SharedPreferences.Editor
            return Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(SharedPreferences::class.java)
            ) { _, method, args ->
                when (method.name) {
                    "getString" -> values[args[0] as String] ?: args[1]
                    "edit" -> editor
                    else -> error("Unsupported SharedPreferences call: ${method.name}")
                }
            } as SharedPreferences
        }
    }
}
