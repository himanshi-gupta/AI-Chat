package com.example.vocabvault

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

internal fun readTasks(context: Context): List<HarnessTask> {
    val stored = context.getSharedPreferences("harness", 0).getString("tasks", null) ?: return harnessTasks
    return try {
        val data = JSONArray(stored)
        List(data.length()) { i ->
            val entry = data.getJSONObject(i)
            HarnessTask(entry.getString("name"), entry.getString("prompt"), entry.getBoolean("enabled"))
        }
    } catch (_: org.json.JSONException) { harnessTasks }
}

internal fun writeTasks(context: Context, tasks: List<HarnessTask>) {
    val data = JSONArray()
    tasks.forEach { task ->
        data.put(JSONObject().put("name", task.name).put("prompt", task.prompt).put("enabled", task.enabled))
    }
    context.getSharedPreferences("harness", 0).edit().putString("tasks", data.toString()).apply()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskEditor(tasks: List<HarnessTask>, dismiss: () -> Unit, save: (List<HarnessTask>) -> Unit) {
    var draft by remember { mutableStateOf(tasks) }
    var open by remember { mutableIntStateOf(-1) }
    val scroll = rememberScrollState()
    val clean = draft.map { it.copy(name = it.name.trim(), prompt = it.prompt.trim()) }
    val error = when {
        clean.none { it.enabled } -> "Select at least one task."
        clean.any { it.name.isBlank() || it.prompt.isBlank() } -> "Each task needs a name and a prompt."
        clean.distinctBy { it.name.lowercase() }.size != clean.size -> "Use a different name for each task."
        else -> null
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Edit tasks", style = MaterialTheme.typography.titleLarge)
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                draft.forEachIndexed { i, task ->
                    fun update(next: HarnessTask) { draft = draft.toMutableList().apply { set(i, next) } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(task.enabled, { update(task.copy(enabled = it)) })
                        Text(task.name.ifBlank { "New task" }, Modifier.weight(1f))
                        TextButton(onClick = { open = if (open == i) -1 else i }) {
                            Text(if (open == i) "Close" else "Edit")
                        }
                    }
                    if (open == i) {
                        if (i >= harnessTasks.size) {
                            OutlinedTextField(task.name, { update(task.copy(name = it)) }, Modifier.fillMaxWidth(),
                                label = { Text("Task name") }, singleLine = true)
                        }
                        OutlinedTextField(task.prompt, { update(task.copy(prompt = it)) }, Modifier.fillMaxWidth(),
                            label = { Text("Full prompt including input") }, minLines = 3, maxLines = 7)
                        if (i >= harnessTasks.size) TextButton(onClick = {
                            draft = draft.filterIndexed { index, _ -> index != i }
                            open = -1
                        }) { Text("Remove task") }
                    }
                }
                TextButton(onClick = {
                    open = draft.size
                    draft = draft + HarnessTask("", "")
                }) { Text("+ Add custom task") }
                LaunchedEffect(open) {
                    if (open == draft.lastIndex && draft.last().name.isBlank()) {
                        withFrameNanos { }
                        scroll.scrollTo(scroll.maxValue)
                    }
                }
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { draft = harnessTasks; open = -1 }) { Text("Restore defaults") }
                Button(enabled = error == null, onClick = { save(clean) }) { Text("Save") }
            }
        }
    }
}
