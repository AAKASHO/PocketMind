package com.akash.pocketmind.coredatabase

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.akash.pocketmind.coremodel.AnswerLength
import com.akash.pocketmind.coremodel.AppSettings
import com.akash.pocketmind.coremodel.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okio.Path.Companion.toPath

/** Settings in DataStore Preferences (KMP), one file in app storage. */
class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {

    constructor(filePath: String) : this(PreferenceDataStoreFactory.createWithPath(produceFile = { filePath.toPath() }))

    private object Keys {
        val threads = intPreferencesKey("threads")
        val useGpu = booleanPreferencesKey("use_gpu")
        val temperature = floatPreferencesKey("temperature")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val answerLength = stringPreferencesKey("answer_length")
        val includePrevious = booleanPreferencesKey("include_previous_exchange")
        val chatModel = stringPreferencesKey("active_chat_model")
        val embeddingModel = stringPreferencesKey("active_embedding_model")
        val firstRunDone = booleanPreferencesKey("first_run_done")
        val pinned = stringPreferencesKey("pinned_document_ids")
    }

    override val settings: Flow<AppSettings> = store.data.map { it.toSettings() }

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val s = transform(prefs.toSettings())
            prefs[Keys.threads] = s.threads
            prefs[Keys.useGpu] = s.useGpu
            prefs[Keys.temperature] = s.temperature
            prefs[Keys.wifiOnly] = s.wifiOnlyDownloads
            prefs[Keys.answerLength] = s.answerLength.name
            prefs[Keys.includePrevious] = s.includePreviousExchange
            s.activeChatModelId?.let { prefs[Keys.chatModel] = it } ?: prefs.remove(Keys.chatModel)
            s.activeEmbeddingModelId?.let { prefs[Keys.embeddingModel] = it } ?: prefs.remove(Keys.embeddingModel)
            prefs[Keys.firstRunDone] = s.firstRunDone
            prefs[Keys.pinned] = s.pinnedDocumentIds.joinToString(",")
        }
    }

    suspend fun current(): AppSettings = settings.first()

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            threads = this[Keys.threads] ?: d.threads,
            useGpu = this[Keys.useGpu] ?: d.useGpu,
            temperature = this[Keys.temperature] ?: d.temperature,
            wifiOnlyDownloads = this[Keys.wifiOnly] ?: d.wifiOnlyDownloads,
            answerLength = this[Keys.answerLength]?.let { runCatching { AnswerLength.valueOf(it) }.getOrNull() } ?: d.answerLength,
            includePreviousExchange = this[Keys.includePrevious] ?: d.includePreviousExchange,
            activeChatModelId = this[Keys.chatModel],
            activeEmbeddingModelId = this[Keys.embeddingModel],
            firstRunDone = this[Keys.firstRunDone] ?: d.firstRunDone,
            pinnedDocumentIds = this[Keys.pinned]?.split(",")?.mapNotNull { it.toLongOrNull() }?.toSet() ?: d.pinnedDocumentIds,
        )
    }
}
