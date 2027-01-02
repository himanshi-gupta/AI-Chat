package com.example.vocabvault

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.NumberFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
internal fun GeneratedUiScreen(onOpenNote: (Long) -> Unit, vm: DesignViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val pending by vm.gate.pending.collectAsState()
    val context = LocalContext.current
    var permissionRequest by remember { mutableStateOf<ApprovalGate.Request?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionRequest?.answer?.complete(true)
        permissionRequest = null
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showRejected by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Text("✨ Smart screen", Modifier.fillMaxWidth().padding(16.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(query, { query = it.take(500) }, Modifier.fillMaxWidth(),
                label = { Text("What do you need?") }, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("This week", "What to buy", "Plan Saturday").forEach { suggestion ->
                    SuggestionChip(onClick = { query = suggestion; vm.generate(suggestion) },
                        enabled = !state.busy, label = { Text(suggestion) })
                }
            }
            Button(onClick = { vm.generate(query) }, enabled = !state.busy && query.isNotBlank(),
                modifier = Modifier.fillMaxWidth()) { Text("Build screen") }
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                repeat(2) {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Text("Preparing your screen…", Modifier.padding(20.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.message?.let { message ->
                if (state.noMatch) {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No matching notes", style = MaterialTheme.typography.titleMedium)
                            Text(message, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else Text(message, style = MaterialTheme.typography.bodySmall)
            }
            state.screen?.let { screen ->
                screen.blocks.forEach { block ->
                    when (block) {
                        is UiBlock.Heading -> Text(block.text, style = MaterialTheme.typography.headlineSmall)
                        is UiBlock.Line -> Text(block.text, style = MaterialTheme.typography.bodyLarge)
                        is UiBlock.Bill -> OutlinedCard(onClick = { onOpenNote(block.note.id) },
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(block.note.title, style = MaterialTheme.typography.titleMedium)
                                Text(block.note.date?.let { "Due ${displayNoteDate(it)}" } ?: "No date")
                                Text(NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN"))
                                    .format(block.note.amount), style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        is UiBlock.Checklist -> {
                            val checked = remember(block) { mutableStateMapOf<Int, Boolean>() }
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(block.note.title, style = MaterialTheme.typography.titleMedium)
                                    Text("Preview checklist", style = MaterialTheme.typography.labelSmall)
                                    block.items.forEachIndexed { i, item ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked[i] == true, { checked[i] = it })
                                            Text(item)
                                        }
                                    }
                                }
                            }
                        }
                        is UiBlock.NoteLink -> TextButton({ onOpenNote(block.note.id) }) { Text(block.note.title) }
                        is UiBlock.Countdown -> {
                            val days = ChronoUnit.DAYS.between(LocalDate.now(), block.date)
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(block.note.title, style = MaterialTheme.typography.titleMedium)
                                    Text(when {
                                        days == 0L -> "Today"
                                        days > 0 -> "$days days remaining"
                                        else -> "${-days} days ago"
                                    })
                                    Text(displayNoteDate(block.date.toString()))
                                }
                            }
                        }
                        is UiBlock.Action -> OutlinedButton(onClick = { vm.requestAction(block) },
                            enabled = pending == null) {
                            Text((if (block.kind == UiAction.ADD_TASK) "Add task" else "Set 9 AM reminder") +
                                " · " + block.note.title.take(40))
                        }
                    }
                }
            }
            if (state.rejected.isNotEmpty()) {
                TextButton(onClick = { showRejected = true }) {
                    Text("${state.rejected.size} blocks dropped · View reasons")
                }
            }
            state.fallback?.forEach { note ->
                OutlinedCard(onClick = { onOpenNote(note.id) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(note.title, fontWeight = FontWeight.Bold)
                        Text(note.date ?: "No date")
                    }
                }
            }
        }
    }
    if (showRejected && state.rejected.isNotEmpty()) {
        AlertDialog(onDismissRequest = { showRejected = false },
            title = { Text("Dropped blocks") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("These suggestions were excluded from the screen. Your notes were unchanged.",
                        style = MaterialTheme.typography.bodySmall)
                    state.rejected.forEach { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${item.position}. ${item.type}", fontWeight = FontWeight.Bold)
                            Text(item.noteTitle?.let { "Note · $it (#${item.noteId})" }
                                ?: item.noteId?.let { "Unknown note ID · $it" } ?: "No note linked")
                            Text(item.reason, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showRejected = false }) { Text("Close") } })
    }
    pending?.let { req ->
        AlertDialog(onDismissRequest = { req.answer.complete(false) },
            title = { Text("Allow this action?") }, text = { Text(req.action.description) },
            dismissButton = { TextButton({ req.answer.complete(false) }) { Text("Don't allow") } },
            confirmButton = {
                Button(onClick = {
                    if (req.action is AssistantAction.Remind && Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        permissionRequest = req
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else req.answer.complete(true)
                }) { Text("Allow") }
            })
    }
}
