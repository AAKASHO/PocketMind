package com.akash.pocketmind.sharedapp

import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferenceapi.ModelLoadException
import com.akash.pocketmind.inferencetesting.FakeEmbeddingEngine
import com.akash.pocketmind.inferencetesting.FakeInferenceEngine
import com.akash.pocketmind.inferencetesting.InMemoryModelRepository
import com.akash.pocketmind.inferencetesting.InMemorySettingsRepository
import com.akash.pocketmind.modelmanager.ModelDownloadScheduler
import com.akash.pocketmind.modelmanager.ModelManager
import com.akash.pocketmind.platform.MemoryInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DefaultModelSessionsTest {
    private val repo = InMemoryModelRepository()
    private val settings = InMemorySettingsRepository()
    private var availableMb = 4000
    private val memory = object : MemoryInfo { override fun totalRamMb() = 6000; override fun availableMb() = availableMb }
    private val scheduler = object : ModelDownloadScheduler { override fun enqueue(modelId: String, wifiOnly: Boolean) = Unit; override fun cancel(modelId: String) = Unit }
    private val manager = ModelManager(repo, settings, scheduler, memory, "/models", Platform.ANDROID)
    private val engine = FakeInferenceEngine(listOf("x"))
    private val sessions = DefaultModelSessions(manager, settings, engine, FakeEmbeddingEngine(4), memory, Platform.ANDROID)

    private suspend fun readyModel(id: String = "qwen2.5-0.5b-instruct-q4_0", size: Long = 400_000_000) =
        repo.upsert(InstalledModel(id, ModelKind.Chat, "$id.gguf", size, "s", ModelState.READY, size, "/models/$id.gguf"))

    @Test
    fun noModel_givesFriendlyError() = runTest {
        val e = assertFailsWith<ModelLoadException> { sessions.chat() }
        assertTrue(e.message!!.contains("Models screen"))
    }

    @Test
    fun loadsOnce_andReloadsWhenThreadsChange() = runTest {
        readyModel()
        sessions.chat(); sessions.chat()
        assertEquals("qwen2.5-0.5b-instruct-q4_0", sessions.chat().modelId)
        settings.update { it.copy(threads = 6) }
        sessions.chat()
        assertTrue(engine.state.value is com.akash.pocketmind.inferenceapi.EngineState.Ready)
    }

    @Test
    fun notEnoughMemory_refusesBeforeNativeLoad() = runTest {
        readyModel(size = 1_000_000_000)
        availableMb = 500
        val e = assertFailsWith<ModelLoadException> { sessions.chat() }
        assertTrue(e.message!!.contains("Not enough free memory"))
    }
}
