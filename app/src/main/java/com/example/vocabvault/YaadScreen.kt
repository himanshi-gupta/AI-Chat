package com.example.vocabvault

import android.app.DatePickerDialog
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun YaadScreen(requestedNote: Long?, consumed: () -> Unit, vm: YaadViewModel = viewModel()) {
    val context = LocalContext.current
    val searchVm: SearchViewModel = viewModel()
    val askVm: AskViewModel = viewModel()
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(askVm, searchVm, activity) {
        onDispose {
            if (activity?.isChangingConfigurations != true) {
                askVm.clearSession()
                searchVm.query.value = ""
            }
        }
    }
    val state by vm.state.collectAsState()
    val notes by vm.notes.collectAsState()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by rememberSaveable { mutableStateOf<Long?>(null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var quote by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(requestedNote, state == SnapState.Idle) {
        if (requestedNote != null && state == SnapState.Idle) {
            quote = null
            detail = requestedNote
            consumed()
        }
    }
    val reminderWarning by vm.reminderWarning.collectAsState()
    val selected = notes.find { it.id == detail }
    var searching by rememberSaveable { mutableStateOf(false) }
    if (asking && selected == null && state == SnapState.Idle) {
        AskScreen(notes, { asking = false }, { question ->
            searchVm.query.value = question
            searchVm.mode.value = SearchMode.Both
            asking = false
            searching = true
        }, { proof ->
            detail = proof.source.id
            quote = proof.quote
        })
        return
    }
    if (searching && selected == null && state == SnapState.Idle) {
        YaadSearch(notes, { searching = false }, { detail = it })
        return
    }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    notes.find { it.id == deleting }?.let { note ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete note?") },
            text = { Text("Delete “${note.title}”, its saved photo, reminders and linked search tests? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.deleteNote(note.id)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { vm.read(it) } }
    val camera = rememberLauncherForActivityResult(TakePicture()) { ok ->
        cameraPath?.let {
            val file = File(it)
            if (ok && file.length() > 0) vm.read(Uri.fromFile(file), file) else file.delete()
        }
        cameraPath = null
    }
    if (choosing) AlertDialog(onDismissRequest = { choosing = false },
        title = { Text("Snap a note") },
        text = {
            Column {
                Text("Photos are sent to Gemini to be read. Choose only photos you’re comfortable sharing.")
                TextButton(onClick = {
                    choosing = false
                    try {
                        val file = File.createTempFile("snap-", ".jpg", context.cacheDir)
                        cameraPath = file.absolutePath
                        camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
                    } catch (_: Exception) {
                        cameraPath?.let { File(it).delete() }
                        cameraPath = null
                        vm.fail("Camera unavailable. Choose a photo instead.")
                    }
                }) { Text("Take a photo") }
                TextButton(onClick = {
                    choosing = false
                    picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                }) { Text("Choose a photo") }
            }
        }, confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } })
    BackHandler(selected != null || state is SnapState.Error || state is SnapState.Unreadable) {
        detail = null
        vm.discard()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (state is SnapState.Review) "Review note" else "📷 Yaad",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (state == SnapState.Idle) {
                    if (selected == null) {
                        TextButton(onClick = { asking = true }) { Text("Ask") }
                        TextButton(onClick = { searching = true }) { Text("Search") }
                        Button(onClick = { choosing = true }) { Text("+ Snap") }
                    }
                    else TextButton(onClick = { detail = null }) { Text(if (asking) "Ask" else if (searching) "Search" else "All notes") }
                }
            }
        }
        reminderWarning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (val current = state) {
            SnapState.Idle -> if (selected != null) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (asking) quote?.takeIf { it in selected.searchText() }?.let {
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
                            Text("“$it”", Modifier.fillMaxWidth().padding(12.dp), fontWeight = FontWeight.Bold)
                        }
                    }
                    SavedImage(selected, true)
                    Text(selected.title, style = MaterialTheme.typography.headlineSmall)
                    selected.categoryLabel()?.let { Text(it) }
                    NoteDetails(selected)
                    NoteReminders(selected) { old, next -> vm.updateAction(selected.id, old, next) }
                    Transcript(selected.text, highlight = quote.takeIf { asking })
                    SimilarNotes(selected, notes, { quote = null; detail = it })
                }
            } else if (notes.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text("Snap a bill, an invite or a whiteboard.", style = MaterialTheme.typography.titleMedium)
                    Text("Review the details before saving.", Modifier.padding(vertical = 8.dp))
                    Text("Photos are sent to Gemini to be read.", style = MaterialTheme.typography.bodySmall)
                }
            } else LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(notes, key = { it.id }) { note ->
                    OutlinedCard(onClick = { detail = note.id }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SavedImage(note, false)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(note.title, fontWeight = FontWeight.Bold, maxLines = 2)
                                val tasks = note.actions()
                                if (tasks.isNotEmpty()) Text("${tasks.count { it.done }}/${tasks.size} done", style = MaterialTheme.typography.labelSmall)
                                note.date?.let { Text(displayNoteDate(it), style = MaterialTheme.typography.bodySmall) }
                                note.categoryLabel()?.let { category ->
                                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                        Text(category, Modifier.padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            IconButton(onClick = { deleting = note.id }) {
                                Icon(painterResource(R.drawable.ic_yaad_delete), "Delete ${note.title}",
                                    tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            SnapState.Reading -> Column(Modifier.padding(20.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Gemini is reading your photo…", Modifier.padding(vertical = 12.dp))
                TextButton(onClick = vm::discard) { Text("Cancel") }
            }
            is SnapState.Review -> ReviewNote(current, vm)
            else -> Column(Modifier.padding(20.dp)) {
                Text((current as? SnapState.Error)?.reason ?: "I can’t read this photo. Try again with more light.")
                Button(onClick = { vm.discard(); choosing = true }) { Text("Retake or choose another") }
                TextButton(onClick = vm::discard) { Text("Back to notes") }
            }
        }
    }
}

@Composable
private fun SavedImage(note: Note, full: Boolean) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, note.photoPath, full) {
        value = withContext(Dispatchers.IO) {
            note.photoPath?.let { path ->
                runCatching { decodePhoto(context, Uri.fromFile(File(path)), if (full) 1536 else 240) }.getOrNull()
            }
        }
    }
    bitmap?.let {
        if (full) ZoomPhoto(it)
        else Image(it.asImageBitmap(), null, Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun ZoomPhoto(bitmap: Bitmap) {
    var open by remember { mutableStateOf(false) }
    Image(bitmap.asImageBitmap(), "Tap to zoom", Modifier.fillMaxWidth().height(210.dp).clickable { open = true })
    if (open) Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Image(bitmap.asImageBitmap(), "Pinch to zoom", Modifier.fillMaxSize().transformable(
                rememberTransformableState { zoom, offset, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    pan = if (scale == 1f) Offset.Zero else pan + offset
                }).graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = pan.x; translationY = pan.y
                })
            Button(onClick = { open = false }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding()) { Text("Close") }
        }
    }
}

@Composable
private fun ReviewNote(draft: SnapState.Review, vm: YaadViewModel) {
    val context = LocalContext.current
    val note = draft.note
    val sizes by vm.sizes.collectAsState()
    val comparing by vm.comparing.collectAsState()
    val width = Modifier.fillMaxWidth()
    fun change(next: Note) = vm.edit(draft.copy(note = next))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ZoomPhoto(draft.photo)
        Text(listOfNotNull(note.categoryLabel(), "Tap photo to zoom").joinToString(" · "), style = MaterialTheme.typography.labelLarge)
        if (draft.unsure.isNotEmpty()) Surface(color = androidx.compose.ui.graphics.Color(0xFFFFEDAD),
            contentColor = androidx.compose.ui.graphics.Color(0xFF493700), shape = MaterialTheme.shapes.medium) {
            Text("Please check\n${draft.unsure.joinToString()}", width.padding(12.dp))
        }
        OutlinedTextField(note.title, { change(note.copy(title = it)) }, width, enabled = !draft.saving, label = { Text("Title") })
        NoteDetails(note, draft, vm::edit)
        NoteReminders(note, !draft.saving) { old, next ->
            val items = note.actions().toMutableList()
            when {
                old == null && next != null -> items.add(next)
                next == null -> items.remove(old)
                else -> items[items.indexOf(old)] = next
            }
            change(note.withActions(items))
        }
        Transcript(note.text, !draft.saving) { change(note.copy(text = it)) }
        draft.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(width, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = vm::discard, enabled = !draft.saving, modifier = Modifier.weight(1f)) { Text("Discard") }
            Button(onClick = vm::save, enabled = !draft.saving && !comparing, modifier = Modifier.weight(1f)) { Text("Save note") }
        }
        HorizontalDivider()
        Text("Image size experiment", fontWeight = FontWeight.Bold)
        Text("Compare the same photo at three sizes. This sends three more requests to Gemini. KB estimates use JPEG quality 80.",
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = vm::compare, enabled = !draft.saving && !comparing) {
            Text(if (comparing) "Comparing · ${sizes.size}/3" else "Compare sizes")
        }
        sizes.forEach { row ->
            var expanded by remember(row) { mutableStateOf(false) }
            OutlinedCard(onClick = { expanded = !expanded }, modifier = width) {
                Column(Modifier.padding(12.dp)) {
                    Text("Up to ${row.side} px · ${row.kb} KB · ${row.tokens ?: "—"} image tokens · ${row.ms} ms")
                    Text(if (expanded) "Hide result ▴" else "Review result ▾", color = MaterialTheme.colorScheme.primary)
                    if (expanded) Text(row.result)
                }
            }
        }
    }
}

@Composable
private fun Transcript(text: String, enabled: Boolean = true, highlight: String? = null, edit: ((String) -> Unit)? = null) {
    val start = highlight?.let { text.indexOf(it) } ?: -1
    var open by rememberSaveable(text, highlight) { mutableStateOf(start >= 0) }
    TextButton(onClick = { open = !open }) {
        Text(if (open) "Hide full text ▴" else "View full text ▾")
    }
    if (open) {
        if (edit == null) androidx.compose.foundation.text.selection.SelectionContainer {
            val background = MaterialTheme.colorScheme.tertiaryContainer
            val foreground = MaterialTheme.colorScheme.onTertiaryContainer
            Text(androidx.compose.ui.text.buildAnnotatedString {
                append(text)
                if (start >= 0 && highlight != null) addStyle(
                    androidx.compose.ui.text.SpanStyle(background = background, color = foreground),
                    start, start + highlight.length
                )
            })
        }
        else OutlinedTextField(text, edit, Modifier.fillMaxWidth(), enabled = enabled,
            label = { Text("Full text") }, minLines = 3, maxLines = 8)
    }
}

@Composable
private fun NoteDetails(note: Note, draft: SnapState.Review? = null, update: (SnapState.Review) -> Unit = {}) {
    val context = LocalContext.current
    val editable = draft != null && !draft.saving
    val amount = draft?.amount ?: note.amount?.toString().orEmpty()
    var showAmount by rememberSaveable { mutableStateOf(amount.isNotBlank()) }
    var menu by remember { mutableStateOf(false) }
    val hasRows = note.details.isNotEmpty() || note.date != null || showAmount
    if (!hasRows && draft == null) return
    fun change(next: Note) { if (draft != null) update(draft.copy(note = next)) }
    fun pickDate() {
        val date = note.date?.let { LocalDate.parse(it) } ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d -> change(note.copy(date = LocalDate.of(y, m+1, d).toString())) },
            date.year, date.monthValue - 1, date.dayOfMonth).show()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Details", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        if (draft != null) Box {
            TextButton(enabled = editable, onClick = { menu = true }) { Text("+ Add field") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Custom field") }, onClick = {
                    menu = false
                    change(note.copy(details = note.details + NoteDetail("", "")))
                })
                if (note.date == null) DropdownMenuItem(text = { Text("Date") }, onClick = { menu = false; pickDate() })
                if (!showAmount) DropdownMenuItem(text = { Text("Amount") }, onClick = { menu = false; showAmount = true })
            }
        }
    }
    if (!hasRows) return
    OutlinedCard(Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 12.dp, end = if (draft != null) 48.dp else 12.dp, top = 10.dp, bottom = 10.dp)) {
            Text("Field", Modifier.weight(.42f), style = MaterialTheme.typography.labelLarge)
            Text("Value", Modifier.weight(.58f), style = MaterialTheme.typography.labelLarge)
        }
        note.date?.let { date ->
            DetailRow("Date", displayNoteDate(date), editable, onDate = ::pickDate,
                remove = if (draft == null) null else ({ change(note.copy(date = null)) }))
        }
        if (showAmount) DetailRow("Amount", amount, editable, decimal = true,
            onValue = { if (draft != null) update(draft.copy(amount = it)) },
            remove = if (draft == null) null else ({
                showAmount = false
                update(draft.copy(amount = ""))
            }))
        note.details.forEachIndexed { index, field ->
            fun replace(next: NoteDetail) = change(note.copy(details = note.details.toMutableList().apply { set(index, next) }))
            DetailRow(field.key, field.value, editable, onKey = { replace(field.copy(key = it)) },
                onValue = { replace(field.copy(value = it)) },
                remove = if (draft == null) null else ({
                    change(note.copy(details = note.details.filterIndexed { i, _ -> i != index }))
                }))
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, editable: Boolean,
                      onKey: ((String) -> Unit)? = null, onValue: ((String) -> Unit)? = null,
                      onDate: (() -> Unit)? = null, decimal: Boolean = false, remove: (() -> Unit)? = null) {
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp, end = if (remove == null) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically) {
        DetailCell(label, "Field name", Modifier.weight(.42f), if (editable) onKey else null)
        DetailCell(value, "Value for $label", Modifier.weight(.58f).then(
            if (editable && onDate != null) Modifier.clickable(onClick = onDate) else Modifier),
            if (editable) onValue else null, decimal)
        if (remove != null) IconButton(enabled = editable, onClick = remove) {
            Icon(painterResource(R.drawable.ic_yaad_delete), "Remove $label from details", tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun DetailCell(text: String, hint: String, modifier: Modifier, edit: ((String) -> Unit)?, decimal: Boolean = false) {
    val style = MaterialTheme.typography.bodyMedium.copy(color = LocalContentColor.current)
    if (edit == null) Text(text, modifier.padding(vertical = 10.dp).padding(end = 8.dp), style = style)
    else BasicTextField(text, edit, modifier.semantics { contentDescription = hint },
        textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = if (decimal) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        decorationBox = { inner ->
            Box(Modifier.heightIn(min = 48.dp).padding(vertical = 10.dp).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(if (decimal) "Amount" else if (hint == "Field name") "Name" else "Value",
                    style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
                inner()
            }
        })
}
