package com.example.vocabvault

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

internal val healthTab = TabItem("AI health", "📈")
private fun percent(n: Double) = String.format(Locale.US, "%.1f%%", n * 100)
@Composable
internal fun HealthScreen() {
    val calls by RecentCalls.state.collectAsState()
    val feedback by AnswerFeedback.state.collectAsState()
    var feature by rememberSaveable { mutableStateOf("All") }
    var detail by remember { mutableStateOf<AiCall?>(null) }
    val filtered = calls.filter { feature == "All" || it.feature == feature }
    val h = health(filtered)
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Text("📈 AI health", Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Last 100 calls this session", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HealthCard("Calls", "${h.calls}", false, Modifier.weight(1f))
                HealthCard("Errors*", percent(h.errorRate), h.errorRate > .05, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HealthCard("p50 / p90", "${h.p50} / ${h.p90} ms", h.p90 > 3000, Modifier.weight(1f))
                HealthCard("Est. cost", "$" + String.format(Locale.US, "%.5f", h.usd), false, Modifier.weight(1f))
            }
            Text("*Includes empty, blocked and budget-limited calls.", style = MaterialTheme.typography.bodySmall)
            Text("Call duration", fontWeight = FontWeight.Bold)
            val times = filtered.take(30).reversed().map { it.ms }
            val color = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                val max = times.maxOrNull()?.coerceAtLeast(1) ?: 1
                times.forEachIndexed { i, ms ->
                    val x = size.width * (i + .5f) / times.size
                    drawLine(color, Offset(x, size.height), Offset(x, size.height * (1 - ms.toFloat() / max)),
                        (size.width / times.size * .65f).coerceAtMost(12.dp.toPx()))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("All") + calls.map { it.feature }.distinct()).forEach {
                    FilterChip(feature == it, { feature = it }, label = { Text(it) })
                }
            }
            filtered.forEach { call ->
                OutlinedCard(onClick = { detail = call }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${call.feature} · ${call.outcome}", fontWeight = FontWeight.Bold,
                            color = if (call.outcome == AiOutcome.OK) color else MaterialTheme.colorScheme.error)
                        Text("${call.ms} ms · in ${call.input} · out ${call.output} · $" + String.format(Locale.US, "%.5f", call.usd))
                    }
                }
            }
            Text("Feedback · ${feedback.size}", fontWeight = FontWeight.Bold)
            feedback.groupBy { it.feature }.forEach { (name, rows) ->
                Text("$name · 👍 ${rows.count { it.helpful }} · 👎 ${rows.count { !it.helpful }}")
            }
        }
    }
    detail?.let { c ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text(c.feature) },
            text = { Text("Model · ${c.model}\nOutcome · ${c.outcome}\nTime · ${c.ms} ms\nInput · ${c.input}\nCached · ${c.cached}\nOutput · ${c.output}\nUSD · ${c.usd}\nError · ${c.error ?: "none"}") },
            confirmButton = { TextButton({ detail = null }) { Text("Close") } })
    }
}

@Composable
private fun HealthCard(label: String, value: String, warn: Boolean, modifier: Modifier) {
    Card(modifier, colors = if (warn) CardDefaults.cardColors(containerColor = Color(0xFFFFE0A3),
        contentColor = Color(0xFF332200)) else CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}
