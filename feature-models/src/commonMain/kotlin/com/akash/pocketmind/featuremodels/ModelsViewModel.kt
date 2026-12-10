package com.akash.pocketmind.featuremodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akash.pocketmind.coremodel.CatalogEntry
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.modelmanager.ModelItem
import com.akash.pocketmind.modelmanager.ModelManager
import com.akash.pocketmind.modelmanager.SPACE_MARGIN_BYTES
import com.akash.pocketmind.platform.AppPaths
import com.akash.pocketmind.platform.StorageInfo
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ModelsViewModel(
    private val manager: ModelManager,
    private val settings: SettingsRepository,
    private val storage: StorageInfo,
    private val paths: AppPaths,
) : ViewModel() {

    val items: StateFlow<List<ModelItem>> = manager.items.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recommended: CatalogEntry get() = manager.recommended()

    fun freeBytes(): Long = storage.availableBytes(paths.filesDir)

    /** Enough space for the model, the search model and the safety margin? */
    fun hasSpaceFor(entry: CatalogEntry): Boolean = freeBytes() >= entry.sizeBytes + 40_000_000 + SPACE_MARGIN_BYTES

    fun download(id: String) = viewModelScope.launch {
        manager.download(id)
        // The first chat model downloaded becomes the active one.
        if (items.value.none { it.active && it.entry.kind == com.akash.pocketmind.inferenceapi.ModelKind.Chat }) manager.setActive(id)
    }

    fun pause(id: String) = viewModelScope.launch { manager.pause(id) }
    fun delete(id: String) = viewModelScope.launch { manager.delete(id) }
    fun setActive(id: String) = viewModelScope.launch { manager.setActive(id) }

    fun finishFirstRun(downloadRecommended: Boolean) = finishFirstRun(if (downloadRecommended) recommended.id else null)

    /** Finishes setup; [modelId] (a chat model chosen in first run) is downloaded and made active, or null to skip. */
    fun finishFirstRun(modelId: String?) = viewModelScope.launch {
        if (modelId != null) {
            manager.download(modelId)
            manager.setActive(modelId)
        }
        settings.update { it.copy(firstRunDone = true) }
    }
}
