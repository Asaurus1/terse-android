package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.DefaultDestinationPref
import com.example.domain.EngineModePref
import com.example.domain.TempoPreferences
import com.example.domain.ThemeModePref
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.tempoDataStore: DataStore<Preferences> by preferencesDataStore(name = "tempo_prefs")

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val DEFAULT_DESTINATION = stringPreferencesKey("default_destination")
        val DEFAULT_DURATION = intPreferencesKey("default_duration")
        val MORNING_HOUR = intPreferencesKey("morning_hour")
        val AFTERNOON_HOUR = intPreferencesKey("afternoon_hour")
        val EVENING_HOUR = intPreferencesKey("evening_hour")
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val DEV_MODE = booleanPreferencesKey("dev_mode_enabled")
        val SIMULATE_ACTIONS = booleanPreferencesKey("simulate_actions_enabled")
        val BOTTOM_LAYOUT = booleanPreferencesKey("bottom_layout_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RECENT_PHRASES = stringPreferencesKey("recent_phrases_json")
    }

    val recentPhrasesFlow: Flow<List<String>> = context.tempoDataStore.data.map { prefs ->
        val raw = prefs[Keys.RECENT_PHRASES] ?: return@map emptyList()
        decodePhraseList(raw)
    }

    val preferencesFlow: Flow<TempoPreferences> = context.tempoDataStore.data.map { prefs ->
        TempoPreferences(
            defaultDestination = prefs[Keys.DEFAULT_DESTINATION]
                ?.let { runCatching { DefaultDestinationPref.valueOf(it) }.getOrNull() }
                ?: DefaultDestinationPref.SMART,
            defaultDurationMinutes = prefs[Keys.DEFAULT_DURATION] ?: 30,
            morningHour = prefs[Keys.MORNING_HOUR] ?: 9,
            afternoonHour = prefs[Keys.AFTERNOON_HOUR] ?: 14,
            eveningHour = prefs[Keys.EVENING_HOUR] ?: 18,
            engineMode = prefs[Keys.ENGINE_MODE]
                ?.let { runCatching { EngineModePref.valueOf(it) }.getOrNull() }
                ?: EngineModePref.AUTO,
            devModeEnabled = prefs[Keys.DEV_MODE] ?: false,
            simulateActionsEnabled = prefs[Keys.SIMULATE_ACTIONS] ?: false,
            bottomLayoutEnabled = prefs[Keys.BOTTOM_LAYOUT] ?: false,
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeModePref.valueOf(it) }.getOrNull() }
                ?: ThemeModePref.SYSTEM,
        )
    }

    suspend fun addRecentPhrase(phrase: String, maxItems: Int = 6) {
        val cleaned = phrase.trim()
        if (cleaned.isEmpty()) return
        context.tempoDataStore.edit { prefs ->
            val existing = prefs[Keys.RECENT_PHRASES]?.let(::decodePhraseList).orEmpty()
            val updated = buildList {
                add(cleaned)
                existing.forEach { item ->
                    if (!item.equals(cleaned, ignoreCase = true) && size < maxItems) {
                        add(item)
                    }
                }
            }
            prefs[Keys.RECENT_PHRASES] = encodePhraseList(updated)
        }
    }

    private fun decodePhraseList(raw: String): List<String> = runCatching {
        val arr = org.json.JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }.getOrDefault(emptyList())

    private fun encodePhraseList(items: List<String>): String {
        val arr = org.json.JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    suspend fun setDefaultDestination(pref: DefaultDestinationPref) {
        context.tempoDataStore.edit { it[Keys.DEFAULT_DESTINATION] = pref.name }
    }

    suspend fun setDefaultDuration(minutes: Int) {
        context.tempoDataStore.edit { it[Keys.DEFAULT_DURATION] = minutes }
    }

    suspend fun setTimeAnchorHours(morning: Int? = null, afternoon: Int? = null, evening: Int? = null) {
        context.tempoDataStore.edit { prefs ->
            morning?.let { prefs[Keys.MORNING_HOUR] = it.coerceIn(5, 11) }
            afternoon?.let { prefs[Keys.AFTERNOON_HOUR] = it.coerceIn(12, 16) }
            evening?.let { prefs[Keys.EVENING_HOUR] = it.coerceIn(17, 22) }
        }
    }

    suspend fun setEngineMode(mode: EngineModePref) {
        context.tempoDataStore.edit { it[Keys.ENGINE_MODE] = mode.name }
    }

    suspend fun setDevModeEnabled(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.DEV_MODE] = enabled }
    }

    suspend fun setSimulateActionsEnabled(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.SIMULATE_ACTIONS] = enabled }
    }

    suspend fun setBottomLayoutEnabled(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.BOTTOM_LAYOUT] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeModePref) {
        context.tempoDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }
}
