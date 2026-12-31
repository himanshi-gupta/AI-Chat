package com.example.vocabvault

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

internal val costsTab = TabItem("Costs", "💰")
private fun money(n: Double) = String.format(Locale.US, "%.4f", n)

@Composable
internal fun CostsScreen() {
    val s by AiCosts.state.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var rate by rememberSaveable { mutableStateOf("85") }
    var users by rememberSaveable { mutableStateOf("1000") }
    var questions by rememberSaveable { mutableStateOf("50") }
    var limit by rememberSaveable { mutableStateOf(s.limit.toString()) }
    val inr = rate.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: 85.0
    val count = s.calls.size
    val avg = if (count == 0) 0.0 else s.calls.sumOf { it.usd } / count
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Text("💰 Costs", Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Estimated paid-tier costs · tracked text features", style = MaterialTheme.typography.bodySmall)
            Text("Today · $"+money(s.spent)+" / $"+money(s.limit)+" · ₹"+money(s.spent*inr))
            LinearProgressIndicator(progress = { (s.spent / s.limit).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            NumberField("Daily limit (USD)", limit) { limit = it }
            OutlinedButton({ limit.toDoubleOrNull()?.let(AiCosts::limit) }) { Text("Save limit") }
            Text("By feature", style = MaterialTheme.typography.titleMedium)
            s.features.toList().sortedByDescending { it.second }.forEach { (feature, cost) ->
                Text("$feature · $" + money(cost))
                LinearProgressIndicator(progress = { if (s.spent == 0.0) 0f else (cost / s.spent).toFloat() },
                    modifier = Modifier.fillMaxWidth())
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Provider cached input · " + (if (s.input == 0L) 0 else s.cached * 100 / s.input) + "%")
                    Text("Local answer cache hits · ${s.hits}")
                    Text("Average of last $count calls · $" + money(avg))
                    if (s.unreported > 0) Text("${s.unreported} calls had no usable pricing or usage.")
                }
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                        Text("Cost estimation for a month", Modifier.weight(1f))
                        Text(if (expanded) "▴" else "▾")
                    }
                    if (expanded) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField("USD to INR", rate) { rate = it }
                        NumberField("Users", users) { users = it }
                        NumberField("Questions per user per day", questions) { questions = it }
                        val monthly = avg * (users.toIntOrNull()?.coerceIn(0, 100000000) ?: 0) *
                            (questions.toIntOrNull()?.coerceIn(0, 100000) ?: 0) * 30
                        Text("30 days · $" + money(monthly) + " · ₹" + money(monthly * inr))
                        Text("Assumes one call per question at the recent average.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text("Recent calls", style = MaterialTheme.typography.titleMedium)
            s.calls.forEach {
                Text("${it.feature} · ${it.model}")
                val time = it.durationMs?.let { ms -> "$ms ms" } ?: "Time unavailable"
                Text("In ${it.input} · cached ${it.cached} · out ${it.output} · $" + money(it.usd) + " · $time",
                    style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(12)) }, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
