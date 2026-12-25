package com.example.vocabvault

import android.app.Application
import java.io.File
import kotlinx.coroutines.sync.withLock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatMessage(
    val id: String,
    val sender: MessageSender,
    val text: String,
    val stats: ReplyStats? = null
)

sealed interface ModelLoadState {
    data object NotLoaded : ModelLoadState
    data object Loading : ModelLoadState
    data class Loaded(val loadTimeMs: Long, val backend: String) : ModelLoadState
    data object MissingFile : ModelLoadState
}

data class OnDeviceChatUiState(
    val loadState: ModelLoadState = ModelLoadState.NotLoaded,
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isStreaming: Boolean = false,
    val errorMessage: String? = null
)

class LocalLlmViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(OnDeviceChatUiState())
    val uiState: StateFlow<OnDeviceChatUiState> = _uiState.asStateFlow()

    private val localLlm = LocalLlm(application)
    private var streamJob: Job? = null
    internal val hybrid = HybridController(application, viewModelScope, localLlm)
    private val selected = MutableStateFlow<File?>(null)
    internal val selectedModel = selected.asStateFlow()
    private val preference = application.getSharedPreferences("setup", 0)

    internal fun syncModels(files: List<File>) {
        if (_uiState.value.loadState is ModelLoadState.Loading || _uiState.value.loadState is ModelLoadState.Loaded) return
        val preferred = preference.getString("selected", null)
        selected.value = files.find { it.path == preferred } ?: files.firstOrNull()
        _uiState.update { it.copy(loadState = if (selected.value == null) ModelLoadState.MissingFile else ModelLoadState.NotLoaded) }
    }

    internal fun chooseHybridModel(file: File) {
        if (file == selected.value || hybrid.busy || !file.isFile) return
        if (_uiState.value.loadState is ModelLoadState.Loaded) {
            // Replace the shared chat engine. Hybrid borrows it once loading finishes.
            chooseModel(file)
        } else {
            // Hybrid owns foreground preparation when Chat has no loaded engine.
            selected.value = file
            preference.edit().putString("selected", file.path).apply()
        }
    }

    internal fun chooseModel(file: File) {
        val state = _uiState.value
        if (state.isStreaming || state.loadState is ModelLoadState.Loading || _bench.value.progress != null || harnessBusy || hybrid.busy) return
        if (!file.isFile) return
        val switching = selected.value != file
        if (!switching && state.loadState is ModelLoadState.Loaded) return
        selected.value = file
        preference.edit().putString("selected", file.path).apply()
        if (switching) _uiState.value = OnDeviceChatUiState(inputText = state.inputText)
        loadModel()
    }

    internal fun deleteModel(file: File, complete: (String?) -> Unit) {
        val state = _uiState.value
        if (state.isStreaming || state.loadState is ModelLoadState.Loading || _bench.value.progress != null || harnessBusy || hybrid.busy) return
        val app = getApplication<Application>()
        val spec = catalog.find { file == it.target(app) || file == it.part(app) }
        val current = selected.value == file
        _uiState.value = state.copy(loadState = ModelLoadState.Loading)
        viewModelScope.launch {
            try {
                if (current) localLlm.close()
                val deleted = withContext(Dispatchers.IO) {
                    if (spec != null) spec.lock.withLock {
                        if (spec == embeddingSpec) Embedder.closeLocked()
                        file.delete()
                    }
                    else file in app.manualModels() && file.delete()
                }
                if (current && deleted) {
                    preference.edit().remove("selected").apply()
                    selected.value = null
                }
                complete(if (deleted) null else "Could not delete ${file.name}.")
            } finally {
                _uiState.value = if (current) OnDeviceChatUiState(inputText = state.inputText) else state
            }
        }
    }

    // Both tabs use this Activity-scoped ViewModel to avoid loading two engines.
    private val _bench = MutableStateFlow(BenchState())
    internal val bench = _bench.asStateFlow()
    private var benchJob: Job? = null

    private val _tasks = MutableStateFlow(readTasks(application))
    internal val tasks = _tasks.asStateFlow()
    internal fun saveTasks(tasks: List<HarnessTask>) {
        writeTasks(getApplication(), tasks)
        _tasks.value = tasks
    }

    private val _harness = MutableStateFlow(HarnessState())
    internal val harness = _harness.asStateFlow()
    private val harnessBusy get() = harness.value.progress != null
    private var harnessJob: Job? = null

    internal fun stopHarness() {
        harnessJob?.cancel()
    }

    internal fun runHarness(files: List<File>, cloud: Boolean, runs: Int) {
        val chat = _uiState.value
        if (hybrid.busy || harnessBusy || _bench.value.progress != null || chat.isStreaming ||
            chat.loadState is ModelLoadState.Loading || runs !in 3..10 || (files.isEmpty() && !cloud)) return
        val app = getApplication<Application>()
        val previous = harness.value.sessions.take(5)
        val activeTasks = tasks.value.filter { it.enabled }
        var session = HarnessSession(activeTasks)
        _harness.value = HarnessState("Preparing", listOf(session) + previous)
        harnessJob = viewModelScope.launch {
            var status = "Complete"
            try {
                if (files.isNotEmpty() && chat.loadState is ModelLoadState.Loaded) {
                    withContext(kotlinx.coroutines.NonCancellable) {
                        localLlm.close()
                        _uiState.value = OnDeviceChatUiState(inputText = chat.inputText)
                    }
                }
                withContext(Dispatchers.Default) {
                    val engines = buildList<InferenceEngine> {
                        files.forEach { add(DeviceEngine(app, it)) }
                        if (cloud) add(CloudEngine())
                    }
                    val harnessRunner = app.inferenceHarness()
                    engines.forEachIndexed { index, engine ->
                        harnessRunner.run(listOf(engine), runs, progress = { step ->
                            _harness.update { it.copy(progress = step) }
                        }, publish = { report ->
                            session = session.copy(reports = session.reports + (index to report))
                            _harness.update { it.copy(sessions = listOf(session) + previous) }
                        }, tasks = activeTasks)
                    }
                }
            } catch (e: CancellationException) {
                status = "Stopped"
                throw e
            } catch (e: Exception) {
                status = "Interrupted · ${e.javaClass.simpleName}"
            } finally {
                _harness.value = HarnessState(sessions = listOf(session.copy(status = status)) + previous)
            }
        }
    }

    fun refreshModels() {
        if (_bench.value.progress != null) return
        viewModelScope.launch {
            _bench.update { it.copy(progress = "Scanning files") }
            val files = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val installed = catalog.filterNot { it == embeddingSpec }.map { it.target(app) }
                val external = app.manualModels()
                (external + installed)
                    .filter { it.isFile && it.extension.equals("litertlm", true) }
                    .map { ModelFile(it, it.length()) }.sortedBy { it.bytes }
            }
            _bench.update {
                if (it.files == files) it.copy(progress = null)
                else BenchState(files = files, selected = files.toSet())
            }
        }
    }

    internal fun toggleModel(model: ModelFile) {
        _bench.update {
            val selected = if (model in it.selected) it.selected - model else it.selected + model
            it.copy(selected = selected)
        }
    }

    fun stopBench() {
        if (benchJob?.isActive == true) {
            _bench.update { it.copy(errors = it.errors + "Stopped. Only finished models are included.") }
            benchJob?.cancel()
        }
    }

    fun runBench() {
        val state = _bench.value
        val chat = _uiState.value
        if (hybrid.busy || harnessBusy || state.progress != null || state.selected.isEmpty() || chat.isStreaming ||
            chat.loadState is ModelLoadState.Loading) return
        _bench.update { it.copy(progress = "Preparing", started = android.os.SystemClock.elapsedRealtime(), vitals = null, errors = emptyList(), results = emptyList()) }
        benchJob = viewModelScope.launch {
            val run = coroutineContext[Job]!!
            val monitor = launch(Dispatchers.IO) {
                while (true) {
                    val sample = readBenchVitals(getApplication())
                    _bench.update { it.copy(vitals = sample) }
                    if (sample.severe) {
                        _bench.update { it.copy(errors = it.errors + "Stopped due to thermal stress. Let the phone cool before retrying.") }
                        run.cancel()
                        break
                    }
                    kotlinx.coroutines.delay(2000)
                }
            }
            try {
                if (chat.loadState is ModelLoadState.Loaded) {
                    withContext(kotlinx.coroutines.NonCancellable) {
                        localLlm.close()
                        _uiState.value = OnDeviceChatUiState(inputText = chat.inputText)
                    }
                }
                withContext(Dispatchers.Default) {
                    for (model in state.files.filter { it in state.selected }) {
                        try {
                            val result = measureModel(getApplication(), model, BenchBackend.AUTO) { step ->
                                _bench.update { it.copy(progress = model.file.name, step = step) }
                            }
                            _bench.update { it.copy(results = it.results + result) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: OutOfMemoryError) {
                            reportFailure(model, "Insufficient memory")
                        } catch (e: Exception) {
                            reportFailure(model, e.message ?: "Benchmark failed")
                        }
                    }
                }
            } finally {
                monitor.cancel()
                _bench.update { it.copy(progress = null, step = null, started = 0) }
            }
        }
    }

    private fun reportFailure(model: ModelFile, reason: String) {
        _bench.update { it.copy(errors = it.errors + "${model.file.name} · $reason") }
    }

    fun loadModel() {
        val modelFile = selected.value ?: return
        if (hybrid.busy || harnessBusy || _bench.value.progress != null) {
            _uiState.update { it.copy(errorMessage = "Wait for the benchmark to finish.") }
            return
        }
        if (_uiState.value.loadState is ModelLoadState.Loading || _uiState.value.loadState is ModelLoadState.Loaded) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(loadState = ModelLoadState.Loading, errorMessage = null)
            }

            try {
                val loadTime = withContext(Dispatchers.IO) {
                    localLlm.close()
                    localLlm.load(modelFile)
                }
                _uiState.update {
                    it.copy(
                        loadState = ModelLoadState.Loaded(
                            loadTimeMs = loadTime,
                            backend = localLlm.backend
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        loadState = ModelLoadState.NotLoaded,
                        errorMessage = e.message ?: "Failed to load local model."
                    )
                }
            }
        }
    }

    fun onInputTextChanged(text: String) {
        _uiState.update { it.copy(inputText = text) }
    }

    fun sendMessage() {
        if (hybrid.busy || harnessBusy || _bench.value.progress != null) return
        val prompt = _uiState.value.inputText.trim()
        if (prompt.isEmpty() || _uiState.value.isStreaming) return

        if (_uiState.value.loadState !is ModelLoadState.Loaded) {
            _uiState.update { it.copy(errorMessage = "Please load the local model first.") }
            return
        }

        val userMsg = ChatMessage(
            id = System.currentTimeMillis().toString(),
            sender = MessageSender.USER,
            text = prompt
        )

        val modelMsgId = (System.currentTimeMillis() + 1).toString()
        val initialModelMsg = ChatMessage(
            id = modelMsgId,
            sender = MessageSender.INTERVIEWER,
            text = ""
        )

        _uiState.update { state ->
            state.copy(
                messages = state.messages + userMsg + initialModelMsg,
                inputText = "",
                isStreaming = true,
                errorMessage = null
            )
        }

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            try {
                var streamedText = ""
                val stats = localLlm.sendMeasured(prompt) { piece ->
                    streamedText += piece
                    _uiState.update { state ->
                        val updatedMessages = state.messages.map { msg ->
                            if (msg.id == modelMsgId) {
                                msg.copy(text = streamedText)
                            } else {
                                msg
                            }
                        }
                        state.copy(messages = updatedMessages)
                    }
                }

                _uiState.update { state ->
                    val updatedMessages = state.messages.map { msg ->
                        if (msg.id == modelMsgId) {
                            msg.copy(text = streamedText, stats = stats)
                        } else {
                            msg
                        }
                    }
                    state.copy(messages = updatedMessages, isStreaming = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Could not generate a reply.") }
            } finally {
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.filterNot { it.id == modelMsgId && it.text.isEmpty() },
                        isStreaming = false
                    )
                }
            }
        }
    }

    fun stopStreaming() {
        streamJob?.cancel()
    }

    fun newChat() {
        if (_uiState.value.isStreaming) return
        _uiState.update { it.copy(messages = emptyList(), inputText = "", errorMessage = null) }
        viewModelScope.launch { localLlm.reset() }
    }

    override fun onCleared() {
        super.onCleared()
        CoroutineScope(Dispatchers.IO).launch { localLlm.close() }
    }
}
