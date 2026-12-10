package com.columbina.pet.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val Context.petDataStore: DataStore<Preferences> by preferencesDataStore(name = "columbina_pet_prefs")

data class PetConfig(
    val scaleFactor: Float = 1.0f,
    val opacity: Float = 1.0f,
    val dockTuckedRatio: Float = 0.50f,
    val soundEnabled: Boolean = true,
    val soundVolume: Float = 0.55f,
    val squishEnabled: Boolean = true,
    val speechEnabled: Boolean = true,
    val clickThroughEnabled: Boolean = false,
    val roamEnabled: Boolean = true,
    val autoSpiritEnabled: Boolean = true,
    val edgeDockEnabled: Boolean = true,
    val landscapeAutoHide: Boolean = false,
    val landscapeTranslucentEnabled: Boolean = false,
    val customQuotes: List<String> = emptyList()
) {
    val petWidthDp: Int
        get() = (BASE_WIDTH_DP * scaleFactor.coerceIn(0.6f, 1.5f)).roundToInt()

    companion object {
        const val BASE_WIDTH_DP = 156f
    }
}

/**
 * Pure quote list manipulation with non-empty guard and default fallback, easy to unit-test.
 */
object QuoteListCodec {
    fun decode(raw: String?, defaults: List<String>): List<String> {
        if (raw.isNullOrBlank()) return defaults
        val parsed = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        return parsed.ifEmpty { defaults }
    }

    fun encode(quotes: List<String>): String {
        return quotes.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun add(current: List<String>, newQuote: String): List<String> {
        val trimmed = newQuote.trim()
        if (trimmed.isEmpty()) return current
        return current + trimmed
    }

    fun update(current: List<String>, index: Int, updatedQuote: String): List<String> {
        val trimmed = updatedQuote.trim()
        if (index !in current.indices || trimmed.isEmpty()) return current
        return current.toMutableList().apply { set(index, trimmed) }
    }

    fun delete(current: List<String>, index: Int): List<String> {
        if (index !in current.indices || current.size <= 1) return current
        return current.toMutableList().apply { removeAt(index) }
    }
}

class PetConfigRepository(
    private val context: Context,
    private val dataStore: DataStore<Preferences> = context.petDataStore
) {
    private val defaultQuotes: List<String> by lazy {
        QuoteRepository.loadDefaultQuotes(context)
    }

    private object Keys {
        val SCALE_FACTOR = floatPreferencesKey("scale_factor")
        val OPACITY = floatPreferencesKey("opacity")
        val DOCK_TUCKED_RATIO = floatPreferencesKey("dock_tucked_ratio")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val SOUND_VOLUME = floatPreferencesKey("sound_volume")
        val SQUISH_ENABLED = booleanPreferencesKey("squish_enabled")
        val SPEECH_ENABLED = booleanPreferencesKey("speech_enabled")
        val CLICK_THROUGH = booleanPreferencesKey("click_through")
        val ROAM_ENABLED = booleanPreferencesKey("roam_enabled")
        val AUTO_SPIRIT_ENABLED = booleanPreferencesKey("auto_spirit_enabled")
        val EDGE_DOCK_ENABLED = booleanPreferencesKey("edge_dock_enabled")
        val LANDSCAPE_AUTO_HIDE = booleanPreferencesKey("landscape_auto_hide")
        val LANDSCAPE_TRANSLUCENT = booleanPreferencesKey("landscape_translucent")
        val CUSTOM_QUOTES = stringPreferencesKey("custom_quotes_v1")
    }

    val configFlow: Flow<PetConfig> = dataStore.data.map { prefs ->
        PetConfig(
            scaleFactor = (prefs[Keys.SCALE_FACTOR] ?: 1.0f).coerceIn(0.6f, 1.5f),
            opacity = (prefs[Keys.OPACITY] ?: 1.0f).coerceIn(0.3f, 1.0f),
            dockTuckedRatio = (prefs[Keys.DOCK_TUCKED_RATIO] ?: 0.50f).coerceIn(0.30f, 0.65f),
            soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
            soundVolume = (prefs[Keys.SOUND_VOLUME] ?: 0.55f).coerceIn(0f, 1f),
            squishEnabled = prefs[Keys.SQUISH_ENABLED] ?: true,
            speechEnabled = prefs[Keys.SPEECH_ENABLED] ?: true,
            clickThroughEnabled = prefs[Keys.CLICK_THROUGH] ?: false,
            roamEnabled = prefs[Keys.ROAM_ENABLED] ?: true,
            autoSpiritEnabled = prefs[Keys.AUTO_SPIRIT_ENABLED] ?: true,
            edgeDockEnabled = prefs[Keys.EDGE_DOCK_ENABLED] ?: true,
            landscapeAutoHide = prefs[Keys.LANDSCAPE_AUTO_HIDE] ?: false,
            landscapeTranslucentEnabled = prefs[Keys.LANDSCAPE_TRANSLUCENT] ?: false,
            customQuotes = QuoteListCodec.decode(prefs[Keys.CUSTOM_QUOTES], defaultQuotes)
        )
    }

    suspend fun setScaleFactor(scale: Float) {
        dataStore.edit { it[Keys.SCALE_FACTOR] = scale.coerceIn(0.6f, 1.5f) }
    }

    suspend fun setOpacity(opacity: Float) {
        dataStore.edit { it[Keys.OPACITY] = opacity.coerceIn(0.3f, 1.0f) }
    }

    suspend fun setDockTuckedRatio(ratio: Float) {
        dataStore.edit { it[Keys.DOCK_TUCKED_RATIO] = ratio.coerceIn(0.30f, 0.65f) }
    }

    suspend fun setSoundEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SOUND_ENABLED] = enabled }
    }

    suspend fun setSoundVolume(volume: Float) {
        dataStore.edit { it[Keys.SOUND_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun setSquishEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SQUISH_ENABLED] = enabled }
    }

    suspend fun setSpeechEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SPEECH_ENABLED] = enabled }
    }

    suspend fun setClickThrough(enabled: Boolean) {
        dataStore.edit { it[Keys.CLICK_THROUGH] = enabled }
    }

    suspend fun setRoamEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ROAM_ENABLED] = enabled }
    }

    suspend fun setAutoSpiritEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SPIRIT_ENABLED] = enabled }
    }

    suspend fun setEdgeDockEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.EDGE_DOCK_ENABLED] = enabled }
    }

    suspend fun setLandscapeAutoHide(enabled: Boolean) {
        dataStore.edit { it[Keys.LANDSCAPE_AUTO_HIDE] = enabled }
    }

    suspend fun setLandscapeTranslucentEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.LANDSCAPE_TRANSLUCENT] = enabled }
    }

    suspend fun addQuote(quote: String) {
        dataStore.edit { prefs ->
            val current = QuoteListCodec.decode(prefs[Keys.CUSTOM_QUOTES], defaultQuotes)
            prefs[Keys.CUSTOM_QUOTES] = QuoteListCodec.encode(QuoteListCodec.add(current, quote))
        }
    }

    suspend fun updateQuote(index: Int, updated: String) {
        dataStore.edit { prefs ->
            val current = QuoteListCodec.decode(prefs[Keys.CUSTOM_QUOTES], defaultQuotes)
            prefs[Keys.CUSTOM_QUOTES] = QuoteListCodec.encode(QuoteListCodec.update(current, index, updated))
        }
    }

    suspend fun deleteQuote(index: Int) {
        dataStore.edit { prefs ->
            val current = QuoteListCodec.decode(prefs[Keys.CUSTOM_QUOTES], defaultQuotes)
            prefs[Keys.CUSTOM_QUOTES] = QuoteListCodec.encode(QuoteListCodec.delete(current, index))
        }
    }

    suspend fun resetDefaultQuotes() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.CUSTOM_QUOTES)
        }
    }
}
