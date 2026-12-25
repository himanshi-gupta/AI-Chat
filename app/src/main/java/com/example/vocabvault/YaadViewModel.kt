package com.example.vocabvault

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class SizeReading(val side: Int, val kb: Int, val tokens: Int?, val ms: Long, val result: String)
internal sealed interface SnapState {
    data object Idle : SnapState
    data object Reading : SnapState
    data object Unreadable : SnapState
    data class Error(val reason: String) : SnapState
    data class Review(val photo: Bitmap, val note: Note, val unsure: List<String>,
        val amount: String = note.amount?.toString().orEmpty(), val saving: Boolean = false,
        val warning: String? = null) : SnapState
}

class YaadViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = NotesDb.open(app).notes()
    val notes = dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val _state = MutableStateFlow<SnapState>(SnapState.Idle)
    internal val state = _state.asStateFlow()
    internal val sizes = MutableStateFlow(emptyList<SizeReading>())
    internal val comparing = MutableStateFlow(false)
    private var original: Uri? = null
    private var capture: File? = null
    private var job: Job? = null

    fun discard() {
        job?.cancel()
        original = null
        capture?.delete()
        capture = null
        sizes.value = emptyList()
        comparing.value = false
        _state.value = SnapState.Idle
    }

    fun fail(reason: String) { _state.value = SnapState.Error(reason) }

    fun read(uri: Uri, file: File? = null) {
        discard()
        original = uri
        capture = file
        _state.value = SnapState.Reading
        job = viewModelScope.launch {
            try {
                val photo = withContext(Dispatchers.IO) { decodePhoto(app, uri, 1536) }
                val extracted = withTimeout(60_000) { PhotoReader.read(photo).first }
                _state.value = if (extracted == null) SnapState.Unreadable
                    else SnapState.Review(photo, extracted.note, extracted.unsure)
            } catch (_: TimeoutCancellationException) { fail("Gemini timed out. Check your connection and try again.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail("Could not read the photo (${e.javaClass.simpleName}). Check the image and internet connection.") }
        }
    }

    internal fun edit(review: SnapState.Review) { _state.value = review.copy(warning = null) }

    val reminderWarning = MutableStateFlow<String?>(null)
    fun updateAction(noteId: Long, old: NoteAction?, next: NoteAction?) {
        viewModelScope.launch {
            try {
                app.editAction(noteId, old, next)
                reminderWarning.value = null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { reminderWarning.value = "Could not update reminder. Try again." }
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                reminderWarning.value = app.deleteSavedNote(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                reminderWarning.value = "Could not delete note. Try again."
            }
        }
    }

    fun save() {
        val draft = state.value as? SnapState.Review ?: return
        if (draft.saving || comparing.value) return
        val alarms = draft.note.actions().filter { it.alarm != null }
        if (alarms.any { it.alarm!! <= System.currentTimeMillis() } || (alarms.isNotEmpty() && !app.notificationsReady())) {
            _state.value = draft.copy(warning = "Choose future times and enable notifications, or turn off the reminders.")
            return
        }
        val fields = draft.note.details.map { NoteDetail(it.key.trim(), it.value.trim()) }
        if (fields.any { it.key.isEmpty() || it.value.isEmpty() }) {
            _state.value = draft.copy(warning = "Complete each additional field or remove it.")
            return
        }
        val amount = validAmount(draft.amount.trim())
        if (draft.note.title.isBlank() || draft.note.text.isBlank() || (draft.amount.isNotBlank() && amount == null)) {
            _state.value = draft.copy(warning = "Add a title and text. Enter a positive amount or leave it blank.")
            return
        }
        _state.value = draft.copy(saving = true)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = File.createTempFile("note-", ".jpg", File(app.filesDir, "yaad").apply { mkdirs() })
                    try {
                        file.outputStream().use { check(draft.photo.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                        val noteId = dao.insert(draft.note.copy(details = fields.distinct(), photoPath = file.absolutePath, amount = amount, createdAt = System.currentTimeMillis()))
                        runCatching { app.indexSoon() }
                        alarms.forEach {
                            runCatching { app.schedule(noteId, it) }.onFailure {
                                reminderWarning.value = "Note saved. A reminder failed to schedule. Open the note and retry."
                            }
                        }
                    } catch (e: Exception) {
                        file.delete()
                        throw e
                    }
                }
                discard()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _state.value = draft.copy(warning = "Could not save. Check available storage and retry.") }
        }
    }

    fun compare() {
        val uri = original ?: return
        if (comparing.value) return
        comparing.value = true
        sizes.value = emptyList()
        job = viewModelScope.launch {
            try {
                for (side in listOf(384, 1024, 2048)) {
                    val reading = try {
                        withContext(Dispatchers.IO) {
                            val image = decodePhoto(app, uri, side)
                            val kb = ByteArrayOutputStream().use {
                                image.compress(Bitmap.CompressFormat.JPEG, 80, it)
                                it.size() / 1024
                            }
                            val start = SystemClock.elapsedRealtime()
                            val (result, tokens) = withTimeout(60_000) { PhotoReader.read(image) }
                            val ms = SystemClock.elapsedRealtime() - start
                            val details = result?.note?.run {
                                listOfNotNull(title, date, amount?.toString(), details.joinToString("\n") { "${it.key} · ${it.value}" }, todos, text).filter { it.isNotBlank() }.joinToString("\n")
                            }
                            SizeReading(side, kb, tokens, ms, details ?: "Unreadable")
                        }
                    } catch (_: TimeoutCancellationException) { SizeReading(side, 0, null, 0, "Timeout") }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { SizeReading(side, 0, null, 0, e.javaClass.simpleName) }
                    sizes.update { it + reading }
                }
            } finally { if (isActive) comparing.value = false }
        }
    }

    override fun onCleared() { capture?.delete() }
}
