package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.ai.security.AndroidKeystoreSecretStore
import com.example.data.ai.security.LogRedactor
import com.example.domain.model.AiBackendProvider
import com.example.domain.model.DirectAiProvider
import com.example.domain.model.FocusSpot
import com.example.domain.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.lifePathDataStore: DataStore<Preferences> by preferencesDataStore(name = "lifepath_prefs")

class PreferencesManager(
    context: Context,
    private val secretStore: AndroidKeystoreSecretStore = AndroidKeystoreSecretStore(context.applicationContext),
    dataStoreOverride: DataStore<Preferences>? = null
) {
    private val dataStore = dataStoreOverride ?: context.applicationContext.lifePathDataStore

    private object Keys {
        val THEME = stringPreferencesKey("theme_preference")
        val DAILY_REMINDER = booleanPreferencesKey("daily_reminder")
        val WEEKLY_REVIEW = booleanPreferencesKey("weekly_review")
        val FOCUS_REMINDER = booleanPreferencesKey("focus_reminder")
        val LAST_SYNC_MILLIS = longPreferencesKey("last_sync_millis")
        val GEMINI_KEY_HINT = stringPreferencesKey("gemini_key_hint")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val OPENAI_API_KEY = stringPreferencesKey("openai_api_key")
        val OPENAI_MODEL = stringPreferencesKey("openai_model")
        val AI_BACKEND_URL = stringPreferencesKey("ai_backend_url")
        val AI_BACKEND_PROVIDER = stringPreferencesKey("ai_backend_provider")
        val DIRECT_AI_PROVIDER = stringPreferencesKey("direct_ai_provider")
        val OPENAI_COMPATIBLE_BASE_URL = stringPreferencesKey("openai_compatible_base_url")
        val OPENAI_COMPATIBLE_MODEL = stringPreferencesKey("openai_compatible_model")
        val OPENAI_COMPATIBLE_KEY_HINT = stringPreferencesKey("openai_compatible_key_hint")
        val GUEST_USER_ID = stringPreferencesKey("guest_user_id")
        fun focusSpotsKey(userId: String) = stringPreferencesKey("focus_spots_$userId")
    }

    val themePreference: Flow<ThemePreference> = dataStore.data.map { prefs ->
        val raw = prefs[Keys.THEME] ?: ThemePreference.SYSTEM.name
        ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.SYSTEM
    }

    val dailyReminderEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.DAILY_REMINDER] ?: true }
    val weeklyReviewEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.WEEKLY_REVIEW] ?: true }
    val focusReminderEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.FOCUS_REMINDER] ?: false }
    val lastSyncMillis: Flow<Long> = dataStore.data.map { it[Keys.LAST_SYNC_MILLIS] ?: 0L }

    /**
     * Non-secret masked hint (e.g., "••••1234") safe for UI display. Plaintext secrets are never stored in DataStore.
     */
    val geminiKeyHint: Flow<String> = dataStore.data.map { prefs ->
        val hint = prefs[Keys.GEMINI_KEY_HINT].orEmpty()
        if (hint.isNotBlank()) {
            hint
        } else {
            val legacy = readLegacyPlaintextKey(prefs)
            if (legacy.isNotBlank()) LogRedactor.maskSecretHint(legacy) else ""
        }
    }

    val geminiModel: Flow<String> = dataStore.data.map { it[Keys.GEMINI_MODEL] ?: "gemini-3.5-flash-lite" }
    val openAiModel: Flow<String> = geminiModel
    val aiBackendUrl: Flow<String> = dataStore.data.map { it[Keys.AI_BACKEND_URL].orEmpty() }
    val aiBackendProvider: Flow<AiBackendProvider> = dataStore.data.map {
        AiBackendProvider.fromWireValue(it[Keys.AI_BACKEND_PROVIDER])
    }
    val directAiProvider: Flow<DirectAiProvider> = dataStore.data.map {
        DirectAiProvider.fromWireValue(it[Keys.DIRECT_AI_PROVIDER])
    }
    val openAiCompatibleBaseUrl: Flow<String> = dataStore.data.map {
        it[Keys.OPENAI_COMPATIBLE_BASE_URL]?.takeIf { url -> url.isNotBlank() } ?: "https://api.z.ai/api/paas/v4"
    }
    val openAiCompatibleModel: Flow<String> = dataStore.data.map {
        it[Keys.OPENAI_COMPATIBLE_MODEL]?.takeIf { model -> model.isNotBlank() } ?: "glm-4.5"
    }
    val openAiCompatibleKeyHint: Flow<String> = dataStore.data.map {
        it[Keys.OPENAI_COMPATIBLE_KEY_HINT].orEmpty()
    }
    val guestUserId: Flow<String?> = dataStore.data.map { it[Keys.GUEST_USER_ID] }

    private fun readLegacyPlaintextKey(prefs: Preferences): String {
        val legacyGemini = prefs[Keys.GEMINI_API_KEY].orEmpty().trim()
        if (legacyGemini.isNotBlank()) return legacyGemini
        val legacyOpenAi = prefs[Keys.OPENAI_API_KEY].orEmpty().trim()
        return if (legacyOpenAi.startsWith("AQ.") || legacyOpenAi.startsWith("AIza")) legacyOpenAi else ""
    }

    /**
     * Retrieves the encrypted BYOK Gemini key from Android Keystore, automatically migrating
     * and wiping any pre-existing plaintext DataStore key on first read.
     */
    suspend fun resolveStoredGeminiApiKey(): String {
        secretStore.getLegacyGeminiApiKey()?.takeIf { it.isNotBlank() }?.let { stored ->
            // Ensure any leftover legacy plaintext keys are wiped from DataStore
            val prefs = dataStore.data.firstOrNull()
            if (prefs != null && (!prefs[Keys.GEMINI_API_KEY].isNullOrBlank() || !prefs[Keys.OPENAI_API_KEY].isNullOrBlank())) {
                dataStore.edit { mutable ->
                    mutable.remove(Keys.GEMINI_API_KEY)
                    mutable.remove(Keys.OPENAI_API_KEY)
                    if (mutable[Keys.GEMINI_KEY_HINT].isNullOrBlank()) {
                        mutable[Keys.GEMINI_KEY_HINT] = LogRedactor.maskSecretHint(stored)
                    }
                }
            }
            return stored
        }

        val prefs = dataStore.data.firstOrNull() ?: return ""
        val legacy = readLegacyPlaintextKey(prefs)
        if (legacy.isBlank()) return ""

        // Migrate legacy plaintext key into Android Keystore and remove plaintext entries
        secretStore.putLegacyGeminiApiKey(legacy)
        dataStore.edit { mutable ->
            mutable[Keys.GEMINI_KEY_HINT] = LogRedactor.maskSecretHint(legacy)
            mutable.remove(Keys.GEMINI_API_KEY)
            mutable.remove(Keys.OPENAI_API_KEY)
        }
        return legacy
    }

    fun observeFocusSpots(userId: String): Flow<List<FocusSpot>> = dataStore.data.map { prefs ->
        val raw = prefs[Keys.focusSpotsKey(userId)] ?: return@map emptyList()
        try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val o = arr.getJSONObject(idx)
                FocusSpot(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    category = o.optString("category", "Study Spot"),
                    latitude = o.optDouble("latitude", 37.7749),
                    longitude = o.optDouble("longitude", -122.4194),
                    notes = o.optString("notes", "")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun saveFocusSpots(userId: String, spots: List<FocusSpot>) {
        val arr = JSONArray()
        spots.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("category", s.category)
                    put("latitude", s.latitude)
                    put("longitude", s.longitude)
                    put("notes", s.notes)
                }
            )
        }
        dataStore.edit { it[Keys.focusSpotsKey(userId)] = arr.toString() }
    }

    suspend fun setTheme(theme: ThemePreference) {
        dataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setDailyReminder(enabled: Boolean) {
        dataStore.edit { it[Keys.DAILY_REMINDER] = enabled }
    }

    suspend fun setWeeklyReview(enabled: Boolean) {
        dataStore.edit { it[Keys.WEEKLY_REVIEW] = enabled }
    }

    suspend fun setFocusReminder(enabled: Boolean) {
        dataStore.edit { it[Keys.FOCUS_REMINDER] = enabled }
    }

    suspend fun setLastSyncMillis(millis: Long) {
        dataStore.edit { it[Keys.LAST_SYNC_MILLIS] = millis }
    }

    suspend fun setGeminiApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isBlank()) {
            secretStore.deleteLegacyGeminiApiKey()
            dataStore.edit { prefs ->
                prefs.remove(Keys.GEMINI_KEY_HINT)
                prefs.remove(Keys.GEMINI_API_KEY)
                prefs.remove(Keys.OPENAI_API_KEY)
            }
        } else {
            secretStore.putLegacyGeminiApiKey(trimmed)
            dataStore.edit { prefs ->
                prefs[Keys.GEMINI_KEY_HINT] = LogRedactor.maskSecretHint(trimmed)
                prefs.remove(Keys.GEMINI_API_KEY)
                prefs.remove(Keys.OPENAI_API_KEY)
            }
        }
    }

    suspend fun setGeminiModel(model: String) {
        dataStore.edit { it[Keys.GEMINI_MODEL] = model.trim() }
    }

    suspend fun setOpenAiApiKey(key: String) = setGeminiApiKey(key)

    suspend fun setOpenAiModel(model: String) = setGeminiModel(model)

    suspend fun setAiBackendUrl(url: String) {
        dataStore.edit { it[Keys.AI_BACKEND_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setAiBackendProvider(provider: AiBackendProvider) {
        dataStore.edit { it[Keys.AI_BACKEND_PROVIDER] = provider.wireValue }
    }

    suspend fun setDirectAiProvider(provider: DirectAiProvider) {
        dataStore.edit { it[Keys.DIRECT_AI_PROVIDER] = provider.wireValue }
    }

    suspend fun setOpenAiCompatibleBaseUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        dataStore.edit {
            if (cleaned.isBlank()) {
                it.remove(Keys.OPENAI_COMPATIBLE_BASE_URL)
            } else {
                it[Keys.OPENAI_COMPATIBLE_BASE_URL] = cleaned
            }
        }
    }

    suspend fun setOpenAiCompatibleModel(model: String) {
        val cleaned = model.trim()
        dataStore.edit {
            if (cleaned.isBlank()) {
                it.remove(Keys.OPENAI_COMPATIBLE_MODEL)
            } else {
                it[Keys.OPENAI_COMPATIBLE_MODEL] = cleaned
            }
        }
    }

    suspend fun resolveStoredOpenAiCompatibleApiKey(): String =
        secretStore.getOpenAiCompatibleApiKey()?.trim().orEmpty()

    suspend fun setOpenAiCompatibleApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isBlank()) {
            secretStore.deleteOpenAiCompatibleApiKey()
            dataStore.edit { prefs -> prefs.remove(Keys.OPENAI_COMPATIBLE_KEY_HINT) }
        } else {
            secretStore.putOpenAiCompatibleApiKey(trimmed)
            dataStore.edit { prefs ->
                prefs[Keys.OPENAI_COMPATIBLE_KEY_HINT] = LogRedactor.maskSecretHint(trimmed)
            }
        }
    }

    suspend fun setGuestUserId(uid: String?) {
        dataStore.edit { prefs ->
            if (uid != null) {
                prefs[Keys.GUEST_USER_ID] = uid
            } else {
                prefs.remove(Keys.GUEST_USER_ID)
            }
        }
    }
}
