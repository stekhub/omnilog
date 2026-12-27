package com.omnilog.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** [supportsFallbacks]: whether the API can hand a declined request to another model on the server. */
enum class ClaudeModel(val id: String, val label: String, val supportsFallbacks: Boolean) {
    OPUS("claude-opus-5-6", "Claude Opus 5.6", true),
    SONNET("claude-sonnet-5-6", "Claude Sonnet 5.6", true),
    HAIKU("claude-haiku-5-5", "Claude Haiku 5.5", false),
}

private val Context.dataStore by preferencesDataStore("settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: SecretCipher,
) {
    private val prefs = context.dataStore.data

    val theme: Flow<ThemeMode> = prefs.map { it.enum(THEME, ThemeMode.SYSTEM) }.distinctUntilChanged()
    val model: Flow<ClaudeModel> = prefs.map { it.enum(MODEL, ClaudeModel.OPUS) }.distinctUntilChanged()
    val hasClaudeKey: Flow<Boolean> = prefs.map { it[CLAUDE_KEY] != null }.distinctUntilChanged()
    val hasUsdaKey: Flow<Boolean> = prefs.map { it[USDA_KEY] != null }.distinctUntilChanged()

    suspend fun claudeKey(): String? = secret(CLAUDE_KEY)
    suspend fun usdaKey(): String? = secret(USDA_KEY)

    suspend fun setTheme(mode: ThemeMode) = put(THEME, mode.name)
    suspend fun setModel(model: ClaudeModel) = put(MODEL, model.name)
    suspend fun setClaudeKey(key: String?) = putSecret(CLAUDE_KEY, key)
    suspend fun setUsdaKey(key: String?) = putSecret(USDA_KEY, key)

    private suspend fun secret(key: Preferences.Key<String>): String? = withContext(Dispatchers.IO) {
        prefs.first()[key]?.let(cipher::decrypt)
    }

    private suspend fun putSecret(key: Preferences.Key<String>, value: String?) = withContext(Dispatchers.IO) {
        val encrypted = value?.trim()?.takeIf { it.isNotEmpty() }?.let(cipher::encrypt)
        context.dataStore.edit { if (encrypted == null) it.remove(key) else it[key] = encrypted }
        Unit
    }

    private suspend fun put(key: Preferences.Key<String>, value: String) {
        context.dataStore.edit { it[key] = value }
    }

    private inline fun <reified T : Enum<T>> Preferences.enum(key: Preferences.Key<String>, default: T): T =
        enumValues<T>().firstOrNull { it.name == this[key] } ?: default

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val MODEL = stringPreferencesKey("claude_model")
        val CLAUDE_KEY = stringPreferencesKey("claude_key")
        val USDA_KEY = stringPreferencesKey("usda_key")
    }
}
