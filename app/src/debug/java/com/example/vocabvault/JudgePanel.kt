package com.example.vocabvault

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private fun Boolean.grade() = if (this) "Pass" else "Fail"

@Composable
private fun Decision(v: Verdict) {
    Text(v.reason)
    val issues = listOfNotNull(if (!v.faithful) "Unsupported fact" else null,
        if (!v.answersIt) "Missed question" else null, if (!v.clear) "Unclear or wordy" else null)
    if (issues.isNotEmpty()) Text(issues.joinToString(" · "), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun JudgePanel(vm: ExamViewModel, s: JudgeState, examBusy: Boolean) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var options by rememberSaveable { mutableStateOf(false) }
    val error = MaterialTheme.colorScheme.error
    val good = if (isSystemInDarkTheme()) Color(0xFF8CE8B4) else Color(0xFF14603B)
    val scroll = rememberScrollState()
    LaunchedEffect(s.busy, s.comparable) {
        if (s.busy || s.comparable || s.error != null) scroll.scrollTo(0)
    }
    Column(Modifier.verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("1. Check the judge", style = MaterialTheme.typography.titleMedium)
        Text("Seven known answers · Gemini receives the 10 sample notes with each request.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ options = true }, enabled = !s.busy, modifier = Modifier.fillMaxWidth()) {
            Text("${s.mode.label} · ${s.mode.model}")
        }
        if (options) AlertDialog(onDismissRequest = { options = false }, title = { Text("Judge experiment") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Changing the model or rules clears AI grades. Test all seven again.")
                OutlinedTextField(s.refinement, vm::refine, maxLines = 3,
                    label = { Text("Extra grading rule (optional)") })
                JudgeMode.entries.forEach { mode ->
                    TextButton({ vm.selectMode(mode); options = false }) { Text(mode.label) }
                }
            } }, confirmButton = { TextButton({ options = false }) { Text("Close") } })
        if (s.refinement.isNotBlank()) Text("Extra rule · ${s.refinement}")
        if (examBusy) Text("Waiting for the exam to finish.")
        if (s.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(vm::stop) { Text("${s.progress} · Stop") }
        } else Button({ vm.evaluate(true) }, enabled = !examBusy, modifier = Modifier.fillMaxWidth()) {
            Text("Test the judge")
        }
        s.error?.let { Text(it, color = error) }
        if (s.checks.isNotEmpty()) {
            OutlinedCard(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Text("${s.correct}/7 correct · ${if (expanded) "Hide" else "Review"} traps",
                    Modifier.padding(14.dp), fontWeight = FontWeight.Bold)
            }
            s.checks.forEachIndexed { i, v ->
                val t = traps[i]
                val ok = t.expected == v.passed
                if (expanded || !ok) OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("${if (ok) "✓" else "✗"} ${t.label}", color = if (ok) good else error)
                        Text(t.question, fontWeight = FontWeight.Bold)
                        Text(t.answer)
                        Text("Expected ${t.expected.grade()} · Judge ${v.passed.grade()}")
                        Decision(v)
                    }
                }
            }
        }
        if (!s.ready) {
            if (s.checks.size == 7) Text("Review the missed traps. All seven must match before grading.", color = error)
            return@Column
        }
        HorizontalDivider()
        Text("2. Grade it yourself", style = MaterialTheme.typography.titleMedium)
        if (examBusy) return@Column
        if (s.sample.size < 10) {
            Text("Run a fresh exam in the Exam tab. You need 10 replies or refusals for comparison.")
            return@Column
        }
        Text("${s.label} · ${s.rows.size} questions")
        Text("Pass only if every fact is supported, the reply answers the question and it uses up to three sentences without filler. Refuse only when the notebook lacks the answer.")
        if (s.voted && !s.comparable && !s.busy) {
            Button({ vm.evaluate(false) }, Modifier.fillMaxWidth()) { Text("Compare and score") }
        }
        if (s.comparable) {
            val kinder = s.disagreements(true)
            val harder = s.disagreements(false)
            val same = 10 - kinder.size - harder.size
            Text("You agree on $same of 10 · ${same * 10}%", style = MaterialTheme.typography.titleMedium)
            listOf("The judge was kinder" to kinder, "The judge was harder" to harder).forEach { (title, rows) ->
                Text("$title · ${rows.size}", fontWeight = FontWeight.Bold)
                rows.forEach { Text("• ${it.case.question}") }
            }
        }
        if (s.complete && s.comparable) {
            Text("3. Final scores", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Word checks" to s.wordScore, "Word checks + judge" to s.wordScore - s.caught.size)
                    .forEach { (title, score) ->
                        Card(Modifier.weight(1f)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(title, style = MaterialTheme.typography.labelMedium)
                                Text("$score / ${s.rows.size}", style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
            }
            Text("Only answers that passed word checks can lose a point. Refusals keep their original grade.",
                style = MaterialTheme.typography.bodySmall)
            Text("Caught by the judge · ${s.caught.size}", fontWeight = FontWeight.Bold)
            s.caught.forEach {
                Text(it.case.question, color = error)
                Text(it.reply)
                Decision(s.scores.getValue(it.case.question))
            }
        }
        Text("Your grades · ${s.votes.size}/10", fontWeight = FontWeight.Bold)
        s.sample.forEachIndexed { i, row ->
            val q = row.case.question
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${i+1}. $q", fontWeight = FontWeight.Bold)
                    Text(row.reply)
                    if (!s.voted) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(false, true).forEach { pass ->
                            FilterChip(s.votes[q] == pass, { vm.vote(q, pass) }, enabled = !s.busy,
                                label = { Text(pass.grade(), color = if (pass) good else error) })
                        }
                    } else {
                        Text("You · ${s.votes.getValue(q).grade()}")
                        if (s.comparable) {
                            val verdict = s.scores.getValue(q)
                            Text("Judge · ${verdict.passed.grade()}", color = if (verdict.passed) good else error)
                            Decision(verdict)
                        }
                    }
                }
            }
        }
        if (s.voted && !s.comparable && !s.busy)
            Button({ vm.evaluate(false) }, Modifier.fillMaxWidth()) { Text("Compare and score") }
    }
}
