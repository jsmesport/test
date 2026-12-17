package com.example.qrscanner.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.qrscanner.domain.model.DocumentLayoutMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "qr_id_settings")

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val DOCUMENT_LAYOUT = stringPreferencesKey("document_layout_mode")
    }

    val languageCode: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.LANGUAGE_CODE] ?: DEFAULT_LANGUAGE
    }

    val documentLayoutMode: Flow<DocumentLayoutMode> = context.dataStore.data.map { prefs ->
        DocumentLayoutMode.fromKey(prefs[Keys.DOCUMENT_LAYOUT])
    }

    suspend fun setLanguageCode(code: String) {
        val normalized = if (code in SUPPORTED_LANGUAGES) code else DEFAULT_LANGUAGE
        context.dataStore.edit { prefs ->
            prefs[Keys.LANGUAGE_CODE] = normalized
        }
    }

    suspend fun setDocumentLayoutMode(mode: DocumentLayoutMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DOCUMENT_LAYOUT] = mode.key
        }
    }

    companion object {
        const val DEFAULT_LANGUAGE = "fr"
        val SUPPORTED_LANGUAGES = setOf("fr", "ar", "en")
    }
}
