package com.example.vocabvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
internal fun AskScreen(notes: List<Note>, close: () -> Unit, search: (String) -> Unit,
    open: (Proof) -> Unit, vm: AskViewModel = viewModel()) {
    BackHandler { close() }
    val ui by vm.state.collectAsState()
    val stage = ui.stage
    val busy = stage == AskStage.Searching || stage is AskStage.Reading
    val list = rememberLazyListState()
    LaunchedEffect(ui.history.size, busy) {
        if (ui.history.isNotEmpty() || busy) list.scrollToItem(ui.history.size - if (busy) 0 else 1)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Ask Yaad", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = close) { Text("All notes") }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (ui.history.isEmpty() && !busy) item {
                Text(if (notes.isEmpty()) "Save a note first." else "What would you like to find in your notes?",
                    style = MaterialTheme.typography.titleMedium)
                listOf("When is my flight?", "What was my grocery total?", "What is the refund policy?").forEach { q ->
                    SuggestionChip(onClick = { vm.edit(q) }, label = { Text(q) })
                }
            }
            items(ui.history) { exchange ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(exchange.question, fontWeight = FontWeight.Bold)
                    when (val answer = exchange.answer) {
                        is NotesAnswer.Grounded -> {
                            Card(Modifier.fillMaxWidth()) { Text(answer.text, Modifier.padding(14.dp)) }
                            AnswerFeedbackButtons("Ask notes", exchange.question + answer.text)
                            Text("From your notes", style = MaterialTheme.typography.labelLarge)
                            answer.proofs.forEach { proof ->
                                val s = proof.source
                                val note = notes.find { it.id == s.id }
                                val available = note != null && proof.quote in note.searchText()
                                OutlinedCard(onClick = { open(proof) }, enabled = available, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text("[${s.number}] ${s.title}", fontWeight = FontWeight.SemiBold)
                                        Text(s.date ?: "Undated", style = MaterialTheme.typography.labelMedium)
                                        Text(if (available) "“${proof.quote}”" else "Source changed or removed", fontStyle = FontStyle.Italic)
                                    }
                                }
                            }
                        }
                        is NotesAnswer.Missing -> Card(Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("I couldn't find that in your notes", fontWeight = FontWeight.SemiBold)
                                Text(answer.reason)
                                TextButton(onClick = { search(exchange.question) }) { Text("Search instead") }
                            }
                        }
                    }
                    if (exchange.count > 0) Text(if (exchange.count == 1) "1 passage sent to Gemini."
                        else "${exchange.count} passages sent to Gemini.", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
            }
            if (busy) item {
                Text(if (stage is AskStage.Reading) "Reading ${stage.count} ${if (stage.count == 1) "note" else "notes"}…"
                    else "Searching your notes…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (stage is AskStage.Failed) Text(stage.message, color = MaterialTheme.colorScheme.error)
            Text("Search runs on your phone. Send shares your question and up to 5 matching passages, titles and dates with Gemini.",
                style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(ui.draft, vm::edit, Modifier.weight(1f), label = { Text("Ask a question") },
                    enabled = !busy, maxLines = 3)
                Button(onClick = vm::send, enabled = !busy && ui.draft.isNotBlank() && notes.isNotEmpty()) {
                    Text(if (stage is AskStage.Failed) "Try again" else "Send")
                }
            }
        }
    }
}
