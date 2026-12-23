package com.example.vocabvault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale

@Composable
fun OnDeviceChatScreen(
    onSetup: () -> Unit,
    viewModel: LocalLlmViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val setup = viewModel<ModelSetupViewModel>()
    val library by setup.state.collectAsState()
    val selected by viewModel.selectedModel.collectAsState()
    val harness by viewModel.harness.collectAsState()
    val bench by viewModel.bench.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(setup) { setup.rescan() }
    LaunchedEffect(library.installed, uiState.loadState) {
        if (library.rows.isNotEmpty()) viewModel.syncModels(library.installed)
    }

    LaunchedEffect(uiState.messages.size, uiState.isStreaming) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.size - 1)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🤖 On-Device Chat",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = viewModel::newChat, enabled = harness.progress == null && !uiState.isStreaming && uiState.loadState is ModelLoadState.Loaded) {
                        Text("New chat", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (library.installed.isNotEmpty()) {
                InstalledModelPicker(library.installed, selected, uiState.messages.isNotEmpty(),
                    !uiState.isStreaming && uiState.loadState !is ModelLoadState.Loading &&
                        bench.progress == null && harness.progress == null, onSetup, viewModel::chooseModel)
            }
            if (harness.progress != null) Text("Harness running · Chat paused")
            else ModelStatusCard(
                loadState = uiState.loadState,
                onSetup = onSetup,
                onLoadClick = viewModel::loadModel
            )

            // Error Display Card
            uiState.errorMessage?.let { error ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Error: $error",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // LazyColumn Chat History
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.messages, key = { it.id }) { msg ->
                    OnDeviceMessageItem(msg = msg)
                }
            }

            // Text Field + Send / Stop Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.inputText,
                    onValueChange = viewModel::onInputTextChanged,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Ask your offline model…") },
                    maxLines = 4,
                    enabled = !uiState.isStreaming
                )

                if (uiState.isStreaming) {
                    Button(
                        onClick = viewModel::stopStreaming,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Stop")
                    }
                } else {
                    Button(
                        onClick = viewModel::sendMessage,
                        enabled = harness.progress == null && uiState.inputText.isNotBlank() && uiState.loadState is ModelLoadState.Loaded
                    ) {
                        Text("Send")
                    }
                }
            }
        }
    }
}

@Composable
fun ModelStatusCard(
    loadState: ModelLoadState,
    onSetup: () -> Unit,
    onLoadClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (loadState) {
                is ModelLoadState.NotLoaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Model not loaded",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedButton(onClick = onLoadClick) {
                            Text("Load")
                        }
                    }
                }
                is ModelLoadState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Loading model…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                is ModelLoadState.Loaded -> {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFE8F5E9),
                        border = BorderStroke(1.dp, Color(0xFF2E7D32))
                    ) {
                        Text(
                            text = "${loadState.backend} · loaded in ${String.format(Locale.US, "%,d", loadState.loadTimeMs)} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF2E7D32),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                ModelLoadState.MissingFile -> {
                    Text("Download a model to chat offline.")
                    Button(onClick = onSetup) { Text("Open Model Setup") }
                }
            }
        }
    }
}

@Composable
fun OnDeviceMessageItem(msg: ChatMessage) {
    val isUser = msg.sender == MessageSender.USER

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier.fillMaxWidth(0.85f)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = if (isUser) "You" else "On-device assistant",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
                Spacer(modifier = Modifier.height(2.dp))
                if (!isUser && msg.text.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Streaming response…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        text = msg.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Metrics under each model reply
        if (!isUser && msg.stats != null) {
            val stats = msg.stats
            Text(
                text = buildString {
                    append("First token ${stats.firstTokenMs} ms")
                    stats.decodedTokens?.let { append(" · $it tokens") }
                    stats.tokensPerSecond?.let {
                        append(String.format(Locale.US, " · %.1f tokens/s", it))
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp, start = 4.dp)
            )
        }
    }
}

@Composable
internal fun InstalledModelPicker(
    models: List<java.io.File>, selected: java.io.File?, hasChat: Boolean,
    enabled: Boolean, onSetup: () -> Unit, onSelect: (java.io.File) -> Unit, compact: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val menuWidth = maxWidth
        OutlinedButton(onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 56.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (compact) 12.dp else 24.dp),
            enabled = enabled) {
            Text(selected?.modelTitle() ?: "Choose model",
                modifier = Modifier.weight(1f, fill = compact).padding(end = 8.dp),
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Chevron(if (expanded) 180f else 0f, Modifier.size(16.dp))
        }
        DropdownMenu(modifier = Modifier.width(menuWidth), expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            if (hasChat) {
                Text("Switching models clears the current on-device chat.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            models.forEach { file ->
                DropdownMenuItem(modifier = Modifier.heightIn(min = 56.dp),
                    text = { Text(file.modelTitle(), style = MaterialTheme.typography.titleMedium) },
                    trailingIcon = { if (file == selected) Text("✓", color = MaterialTheme.colorScheme.primary) },
                    onClick = {
                    expanded = false
                    onSelect(file)
                })
            }
            DropdownMenuItem(modifier = Modifier.heightIn(min = 56.dp),
                text = { Text("Manage models", style = MaterialTheme.typography.titleMedium) }, onClick = {
                expanded = false
                onSetup()
            })
        }
    }
}
