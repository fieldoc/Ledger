package com.example.todowallapp.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeKeyStoreTest {

    @Test
    fun `set get and clear api key`() {
        val fakeStore = FakeKeyValueStore()
        val keyStore = ClaudeKeyStore(fakeStore)

        keyStore.setApiKey("  abc123  ")
        assertEquals("abc123", keyStore.getApiKey())
        assertTrue(keyStore.hasApiKey())

        keyStore.clearApiKey()
        assertNull(keyStore.getApiKey())
    }

    @Test
    fun `blank api key is rejected and nothing is stored`() {
        val keyStore = ClaudeKeyStore(FakeKeyValueStore())

        assertThrows(IllegalArgumentException::class.java) { keyStore.setApiKey("   ") }

        assertFalse(keyStore.hasApiKey())
    }

    @Test
    fun `stored value that is only whitespace reads back as no key`() {
        val fakeStore = FakeKeyValueStore()
        fakeStore.putString("claude_api_key", "   ")

        assertNull(ClaudeKeyStore(fakeStore).getApiKey())
    }

    private class FakeKeyValueStore : KeyValueStore {
        private val map = mutableMapOf<String, String>()

        override fun getString(key: String): String? = map[key]

        override fun putString(key: String, value: String) {
            map[key] = value
        }

        override fun remove(key: String) {
            map.remove(key)
        }
    }
}
