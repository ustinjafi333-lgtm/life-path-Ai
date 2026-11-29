package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.FocusSpot
import com.example.domain.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.lifePathDataStore: DataStore<Preferences> by preferencesDataStore(name = "lifepath_prefs")

class PreferencesManager(context: Context) {
    private val dataStore = context.applicationContext.lifePathDataStore

    private object Keys {
        val THEME = stringPreferencesKey("theme_preference")
        val DAILY_REMINDER = booleanPreferencesKey("daily_reminder")
        val WEEKLY_REVIEW = booleanPreferencesKey("weekly_review")
        val FOCUS_REMINDER = booleanPreferencesKey("focus_reminder")
        val LAST_SYNC_MILLIS = longPreferencesKey("last_sync_millis")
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
}
