package com.example.data.ai.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Abstraction for AES-256-GCM master key provisioning so Android Keystore is used on device
 * and standard JCA test keys can exercise the same AEAD path in JVM unit tests.
 */
interface SecretKeyProvider {
    fun getOrCreateSecretKey(alias: String): SecretKey
    fun deleteSecretKey(alias: String)
}

class SecretStoreException(
    message: String,
    val isKeyInvalidated: Boolean = false,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

class AndroidKeyStoreKeyProvider : SecretKeyProvider {
    override fun getOrCreateSecretKey(alias: String): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
        val existing = try {
            ks.getKey(alias, null) as? SecretKey
        } catch (e: UnrecoverableKeyException) {
            throw SecretStoreException(
                "Stored device encryption key could not be recovered; re-enter credential.",
                isKeyInvalidated = true,
                cause = e
            )
        }
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun deleteSecretKey(alias: String) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val AES_KEY_BITS = 256
    }
}

/**
 * Encrypts device-held AI credentials and OAuth tokens using Android Keystore AES-256-GCM
 * stored under noBackupFilesDir so cloud backup never exports encrypted blobs.
 */
class AndroidKeystoreSecretStore(
    private val vaultDir: File,
    private val keyProvider: SecretKeyProvider = AndroidKeyStoreKeyProvider(),
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) {
    constructor(context: Context) : this(
        vaultDir = File(context.applicationContext.noBackupFilesDir, VAULT_DIR_NAME),
        keyProvider = AndroidKeyStoreKeyProvider(),
        keyAlias = DEFAULT_KEY_ALIAS
    )

    private val lock = Any()

    fun putSecret(userId: String, connectionId: String, secretPayload: String) {
        val trimmed = secretPayload.trim()
        if (trimmed.isEmpty()) {
            deleteSecret(userId, connectionId)
            return
        }
        synchronized(lock) {
            val targetFile = slotFile(userId, connectionId)
            ensureVaultDir()
            try {
                val key = keyProvider.getOrCreateSecretKey(keyAlias)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                cipher.updateAAD(aadBytes(userId, connectionId))
                val ciphertext = cipher.doFinal(trimmed.toByteArray(StandardCharsets.UTF_8))
                val iv = cipher.iv
                val envelope = JSONObject().apply {
                    put("v", ENVELOPE_VERSION)
                    put("alg", AES_GCM_TRANSFORMATION)
                    put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                    put("ct", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                }
                val temp = File(vaultDir, "${targetFile.name}.tmp")
                temp.writeText(envelope.toString(), StandardCharsets.UTF_8)
                if (!temp.renameTo(targetFile)) {
                    targetFile.writeText(envelope.toString(), StandardCharsets.UTF_8)
                    temp.delete()
                }
            } catch (e: KeyPermanentlyInvalidatedException) {
                throw SecretStoreException(
                    "Device security state changed and invalidated stored AI credentials.",
                    isKeyInvalidated = true,
                    cause = e
                )
            } catch (e: SecretStoreException) {
                throw e
            } catch (e: GeneralSecurityException) {
                throw SecretStoreException(
                    "Failed to encrypt AI credential in Android Keystore.",
                    cause = e
                )
            }
        }
    }

    fun getSecret(userId: String, connectionId: String): String? {
        synchronized(lock) {
            val file = slotFile(userId, connectionId)
            if (!file.exists()) return null
            val raw = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull() ?: return null
            return try {
                val obj = JSONObject(raw)
                val version = obj.optInt("v", -1)
                if (version != ENVELOPE_VERSION) {
                    throw SecretStoreException("Unsupported encrypted credential envelope version ($version).")
                }
                val iv = Base64.decode(obj.getString("iv"), Base64.DEFAULT)
                val ciphertext = Base64.decode(obj.getString("ct"), Base64.DEFAULT)
                val key = keyProvider.getOrCreateSecretKey(keyAlias)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.updateAAD(aadBytes(userId, connectionId))
                val plaintext = cipher.doFinal(ciphertext)
                String(plaintext, StandardCharsets.UTF_8).trim().takeIf { it.isNotEmpty() }
            } catch (e: KeyPermanentlyInvalidatedException) {
                throw SecretStoreException(
                    "Stored AI credential key was invalidated by device security changes.",
                    isKeyInvalidated = true,
                    cause = e
                )
            } catch (e: AEADBadTagException) {
                throw SecretStoreException(
                    "Stored AI credential failed integrity verification or belongs to another scope.",
                    cause = e
                )
            } catch (e: SecretStoreException) {
                throw e
            } catch (e: Exception) {
                throw SecretStoreException(
                    "Unable to decrypt stored AI credential.",
                    cause = e
                )
            }
        }
    }

    fun hasSecret(userId: String, connectionId: String): Boolean = synchronized(lock) {
        slotFile(userId, connectionId).exists()
    }

    fun deleteSecret(userId: String, connectionId: String) {
        synchronized(lock) {
            runCatching { slotFile(userId, connectionId).delete() }
        }
    }

    fun deleteAllForUser(userId: String) {
        synchronized(lock) {
            val prefix = "${safeFileToken(userId)}_"
            vaultDir.listFiles()
                ?.filter { it.name.startsWith(prefix) }
                ?.forEach { runCatching { it.delete() } }
        }
    }

    fun resetKeyMaterial() {
        synchronized(lock) {
            vaultDir.listFiles()?.forEach { runCatching { it.delete() } }
            keyProvider.deleteSecretKey(keyAlias)
        }
    }

    // Dedicated device-local slot for Stage 1 Gemini BYOK migration
    fun putLegacyGeminiApiKey(apiKey: String) = putSecret(LEGACY_SCOPE, LEGACY_GEMINI_SLOT, apiKey)

    fun getLegacyGeminiApiKey(): String? = runCatching {
        getSecret(LEGACY_SCOPE, LEGACY_GEMINI_SLOT)
    }.getOrNull()

    fun hasLegacyGeminiApiKey(): Boolean = hasSecret(LEGACY_SCOPE, LEGACY_GEMINI_SLOT)

    fun deleteLegacyGeminiApiKey() = deleteSecret(LEGACY_SCOPE, LEGACY_GEMINI_SLOT)

    // Dedicated device-local slot for OpenAI-compatible / Z.AI GLM BYOK key
    fun putOpenAiCompatibleApiKey(apiKey: String) = putSecret(LEGACY_SCOPE, OPENAI_COMPATIBLE_SLOT, apiKey)

    fun getOpenAiCompatibleApiKey(): String? = runCatching {
        getSecret(LEGACY_SCOPE, OPENAI_COMPATIBLE_SLOT)
    }.getOrNull()

    fun hasOpenAiCompatibleApiKey(): Boolean = hasSecret(LEGACY_SCOPE, OPENAI_COMPATIBLE_SLOT)

    fun deleteOpenAiCompatibleApiKey() = deleteSecret(LEGACY_SCOPE, OPENAI_COMPATIBLE_SLOT)

    private fun ensureVaultDir() {
        if (!vaultDir.exists()) {
            vaultDir.mkdirs()
        }
    }

    private fun slotFile(userId: String, connectionId: String): File {
        val fileName = "${safeFileToken(userId)}_${safeFileToken(connectionId)}.enc"
        return File(vaultDir, fileName)
    }

    private fun aadBytes(userId: String, connectionId: String): ByteArray =
        "lifepath.ai.v1:${userId.trim()}:${connectionId.trim()}".toByteArray(StandardCharsets.UTF_8)

    private fun safeFileToken(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9._\\-]"), "_").ifBlank { "default" }

    companion object {
        private const val DEFAULT_KEY_ALIAS = "lifepath_ai_master_aes256_gcm"
        private const val VAULT_DIR_NAME = "ai_keystore_vault"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val ENVELOPE_VERSION = 1
        const val LEGACY_SCOPE = "__device__"
        const val LEGACY_GEMINI_SLOT = "legacy_gemini_byok"
        const val OPENAI_COMPATIBLE_SLOT = "openai_compatible_byok"
    }
}
