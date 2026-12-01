package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.security.AndroidKeystoreSecretStore
import com.example.data.ai.security.LogRedactor
import com.example.data.ai.security.SecretKeyProvider
import com.example.data.ai.security.SecretStoreException
import com.example.data.local.PreferencesManager
import com.example.data.remote.GeminiAiService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Tests for AndroidKeystoreSecretStore using a pure-JCE key provider (no real Android Keystore)
 * verifying AES-256-GCM encryption round-trip, AAD tampering, corrupt blob handling,
 * and secret lifecycle (put/get/delete/deleteAll/resetKeyMaterial).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidKeystoreSecretStoreTest {

    private lateinit var vaultDir: File
    private lateinit var store: AndroidKeystoreSecretStore
    private var currentKey: SecretKey? = null

    /** Pure-JCE AES-256 key provider that keeps the same key across calls within one test. */
    private inner class TestKeyProvider : SecretKeyProvider {
        override fun getOrCreateSecretKey(alias: String): SecretKey {
            if (currentKey == null) {
                val kg = KeyGenerator.getInstance("AES")
                kg.init(256)
                currentKey = kg.generateKey()
            }
            return currentKey!!
        }

        override fun deleteSecretKey(alias: String) {
            currentKey = null
        }
    }

    @Before
    fun setUp() {
        vaultDir = File(System.getProperty("java.io.tmpdir"), "keystore_test_${System.nanoTime()}")
        vaultDir.mkdirs()
        currentKey = null
        store = AndroidKeystoreSecretStore(
            vaultDir = vaultDir,
            keyProvider = TestKeyProvider(),
            keyAlias = "test_key_alias"
        )
    }

    @After
    fun tearDown() {
        vaultDir.deleteRecursively()
    }

    // --- Round-trip tests ---

    @Test
    fun putAndGetSecret_roundTrip() {
        val apiKey = "AQ.AbcDefGhiJkLmNoPqRsTuVwXyZ123456"
        store.putSecret("user1", "conn1", apiKey)
        assertTrue(store.hasSecret("user1", "conn1"))
        assertEquals(apiKey, store.getSecret("user1", "conn1"))
    }

    @Test
    fun putSecret_overwritesPreviousValue() {
        store.putSecret("user1", "conn1", "first-key")
        store.putSecret("user1", "conn1", "second-key")
        assertEquals("second-key", store.getSecret("user1", "conn1"))
    }

    @Test
    fun putSecret_emptyPayloadDeletesSlot() {
        store.putSecret("user1", "conn1", "some-key")
        assertTrue(store.hasSecret("user1", "conn1"))
        store.putSecret("user1", "conn1", "   ")
        assertFalse(store.hasSecret("user1", "conn1"))
    }

    @Test
    fun getSecret_returnsNullForNonExistentSlot() {
        assertNull(store.getSecret("user1", "nonexistent"))
        assertFalse(store.hasSecret("user1", "nonexistent"))
    }

    // --- Ciphertext on-disk verification ---

    @Test
    fun storedFileContainsNoCleartextSecret() {
        val secret = "sk-proj-MySuperSecretKey123456789"
        store.putSecret("user1", "conn1", secret)

        val files = vaultDir.listFiles() ?: emptyArray()
        assertEquals("Exactly one .enc file", 1, files.size)
        val raw = files[0].readText(StandardCharsets.UTF_8)
        assertFalse("Plaintext secret must not appear on disk", raw.contains(secret))
        assertTrue("File should contain JSON envelope", raw.contains("\"v\":"))
        assertTrue("File should contain iv field", raw.contains("\"iv\":"))
        assertTrue("File should contain ct field", raw.contains("\"ct\":"))
    }

    // --- AAD tampering tests ---

    @Test
    fun getSecret_rejectsWrongUserId() {
        store.putSecret("user1", "conn1", "my-secret")
        assertNull(store.getSecret("user2", "conn1"))

        // Copy encrypted blob across userId boundary to verify AES-GCM AAD integrity check rejects swap
        val files = vaultDir.listFiles()!!
        val original = files[0]
        val swappedName = original.name.replace("user1", "user2")
        original.copyTo(File(vaultDir, swappedName))

        try {
            store.getSecret("user2", "conn1")
            fail("Expected SecretStoreException for swapped userId AAD")
        } catch (e: SecretStoreException) {
            assertFalse("Should not be a key-invalidation error", e.isKeyInvalidated)
            assertTrue(
                "Error message should mention integrity",
                e.message.orEmpty().contains("integrity") || e.message.orEmpty().contains("decrypt")
            )
        }
    }

    @Test
    fun getSecret_rejectsWrongConnectionId() {
        store.putSecret("user1", "conn1", "my-secret")
        // Create a copy of the enc file under different connection name to simulate tampering
        val files = vaultDir.listFiles()!!
        val original = files[0]
        val tamperedName = original.name.replace("conn1", "conn2")
        original.copyTo(File(vaultDir, tamperedName))

        try {
            store.getSecret("user1", "conn2")
            fail("Expected SecretStoreException for wrong connectionId AAD")
        } catch (e: SecretStoreException) {
            assertFalse(e.isKeyInvalidated)
        }
    }

    // --- Corrupted blob handling ---

    @Test
    fun getSecret_throwsOnCorruptedBlob() {
        store.putSecret("user1", "conn1", "my-key")
        val files = vaultDir.listFiles()!!
        files[0].writeText("not-json-at-all", StandardCharsets.UTF_8)

        try {
            store.getSecret("user1", "conn1")
            fail("Expected SecretStoreException for corrupt blob")
        } catch (e: SecretStoreException) {
            // Expected
        }
    }

    // --- Delete operations ---

    @Test
    fun deleteSecret_removesSpecificSlot() {
        store.putSecret("user1", "conn1", "key1")
        store.putSecret("user1", "conn2", "key2")
        store.deleteSecret("user1", "conn1")
        assertFalse(store.hasSecret("user1", "conn1"))
        assertTrue(store.hasSecret("user1", "conn2"))
    }

    @Test
    fun deleteAllForUser_removesAllSlotsForUser() {
        store.putSecret("user1", "conn1", "key1")
        store.putSecret("user1", "conn2", "key2")
        store.putSecret("user2", "connA", "keyA")
        store.deleteAllForUser("user1")
        assertFalse(store.hasSecret("user1", "conn1"))
        assertFalse(store.hasSecret("user1", "conn2"))
        assertTrue("user2 slot should survive", store.hasSecret("user2", "connA"))
    }

    @Test
    fun resetKeyMaterial_deletesAllFilesAndKey() {
        store.putSecret("user1", "conn1", "key1")
        store.putSecret("user2", "conn2", "key2")
        store.resetKeyMaterial()
        assertFalse(store.hasSecret("user1", "conn1"))
        assertFalse(store.hasSecret("user2", "conn2"))
        assertEquals(0, vaultDir.listFiles()?.size ?: 0)
    }

    // --- Legacy Gemini BYOK migration helpers ---

    @Test
    fun legacyGeminiApiKey_roundTrip() {
        assertFalse(store.hasLegacyGeminiApiKey())
        assertNull(store.getLegacyGeminiApiKey())

        store.putLegacyGeminiApiKey("AQ.TestLegacyKey12345678")
        assertTrue(store.hasLegacyGeminiApiKey())
        assertEquals("AQ.TestLegacyKey12345678", store.getLegacyGeminiApiKey())

        store.deleteLegacyGeminiApiKey()
        assertFalse(store.hasLegacyGeminiApiKey())
    }

    // --- LogRedactor integration ---

    @Test
    fun logRedactor_sanitize_redactsProviderKeys() {
        val dirty = "Error with key AQ.AbcDefGhi1234567890, sk-proj-abcdefghij1234, and 0123456789abcdef0123456789abcdef.TestZaiSecret1234567890"
        val clean = LogRedactor.sanitize(dirty)
        assertFalse(clean.contains("AQ.AbcDefGhi1234567890"))
        assertFalse(clean.contains("sk-proj-abcdefghij1234"))
        assertFalse(clean.contains("0123456789abcdef0123456789abcdef"))
        assertFalse(clean.contains("TestZaiSecret1234567890"))
        assertTrue(clean.contains("[REDACTED_KEY]"))
    }

    @Test
    fun logRedactor_sanitize_redactsAuthorizationHeaders() {
        val dirty = "Authorization: Bearer eyJhbGciOiJSUzI1NiJ9.test.payload"
        val clean = LogRedactor.sanitize(dirty)
        assertFalse(clean.contains("eyJhbGciOiJSUzI1NiJ9"))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun logRedactor_sanitize_redactsJsonFields() {
        val dirty = """{"apiKey":"secret123","accessToken":"tok456","data":"safe"}"""
        val clean = LogRedactor.sanitize(dirty)
        assertFalse(clean.contains("secret123"))
        assertFalse(clean.contains("tok456"))
        assertTrue(clean.contains("safe"))
    }

    @Test
    fun logRedactor_sanitize_redactsQueryParams() {
        val dirty = "https://example.com/api?key=mysecretkey123&other=ok"
        val clean = LogRedactor.sanitize(dirty)
        assertFalse(clean.contains("mysecretkey123"))
        assertTrue(clean.contains("ok"))
    }

    @Test
    fun logRedactor_sanitizeThrowable_returnsFallbackForNull() {
        assertEquals("Operation failed", LogRedactor.sanitizeThrowable(null))
    }

    @Test
    fun logRedactor_sanitizeThrowable_redactsEmbeddedSecrets() {
        val error = RuntimeException("Failed with key AQ.AbcDefGhi1234567890")
        val result = LogRedactor.sanitizeThrowable(error)
        assertFalse(result.contains("AQ.AbcDefGhi1234567890"))
        assertTrue(result.contains("[REDACTED_KEY]"))
    }

    @Test
    fun logRedactor_maskSecretHint_shortSecret() {
        assertEquals("••••", LogRedactor.maskSecretHint("abc"))
        assertEquals("••••", LogRedactor.maskSecretHint("abcdef"))
    }

    @Test
    fun logRedactor_maskSecretHint_longSecret() {
        val hint = LogRedactor.maskSecretHint("AQ.AbcDefGhiJkL")
        assertEquals("••••iJkL", hint)
    }

    @Test
    fun logRedactor_maskSecretHint_emptyReturnsEmpty() {
        assertEquals("", LogRedactor.maskSecretHint(null))
        assertEquals("", LogRedactor.maskSecretHint(""))
        assertEquals("", LogRedactor.maskSecretHint("   "))
    }

    @Test
    fun preferencesManager_storesKeyEncryptedInSecretStoreAndLeavesNoPlaintextInDataStore() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefsManager = PreferencesManager(context = context, secretStore = store)
        val rawSecret = "AQ.UnitTestKeystoreSecret9876"

        prefsManager.setGeminiApiKey(rawSecret)

        assertEquals("••••9876", prefsManager.geminiKeyHint.first())
        assertEquals(rawSecret, prefsManager.resolveStoredGeminiApiKey())

        // Verify DataStore file on disk does NOT contain the plaintext API key
        val dataStoreFile = File(context.filesDir, "datastore/lifepath_prefs.preferences_pb")
        assertTrue("DataStore file should exist", dataStoreFile.exists())
        val rawBytesText = dataStoreFile.readBytes().toString(StandardCharsets.ISO_8859_1)
        assertFalse("Plaintext API key must never be persisted in DataStore", rawBytesText.contains(rawSecret))

        // Verify GeminiAiService resolves from encrypted SecretStore
        val service = GeminiAiService(
            preferencesManager = prefsManager,
            secretStore = store,
            buildConfigKey = ""
        )
        assertEquals(rawSecret, service.resolveApiKey())

        // Clearing removes both SecretStore slot and masked hint
        prefsManager.setGeminiApiKey("")
        assertEquals("", prefsManager.geminiKeyHint.first())
        assertEquals("", service.resolveApiKey())
    }

    @Test
    fun preferencesManager_storesOpenAiCompatibleKeyEncryptedInSecretStoreAndLeavesNoPlaintextInDataStore() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dataStoreFile = File(vaultDir, "openai_compat_prefs.preferences_pb")
        val testDataStore = PreferenceDataStoreFactory.create(
            scope = this,
            produceFile = { dataStoreFile }
        )
        val prefsManager = PreferencesManager(
            context = context,
            secretStore = store,
            dataStoreOverride = testDataStore
        )
        val rawZaiSecret = "0123456789abcdef0123456789abcdef.MockZaiKeyToken987654"

        prefsManager.setOpenAiCompatibleApiKey(rawZaiSecret)
        assertEquals("••••7654", prefsManager.openAiCompatibleKeyHint.first())
        assertEquals(rawZaiSecret, prefsManager.resolveStoredOpenAiCompatibleApiKey())

        assertTrue("DataStore file should exist", dataStoreFile.exists())
        val rawBytesText = dataStoreFile.readBytes().toString(StandardCharsets.ISO_8859_1)
        assertFalse("Plaintext Z.AI API key must never be persisted in DataStore", rawBytesText.contains(rawZaiSecret))

        val service = GeminiAiService(
            preferencesManager = prefsManager,
            secretStore = store,
            buildConfigKey = ""
        )
        assertEquals(rawZaiSecret, service.resolveOpenAiCompatibleApiKey())

        prefsManager.setOpenAiCompatibleApiKey("")
        assertEquals("", prefsManager.openAiCompatibleKeyHint.first())
        assertEquals("", service.resolveOpenAiCompatibleApiKey())
    }
}
