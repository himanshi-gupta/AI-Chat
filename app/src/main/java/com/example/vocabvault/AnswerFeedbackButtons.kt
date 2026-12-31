package com.example.vocabvault

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun AnswerFeedbackButtons(feature: String, answerKey: String) {
    var sent by rememberSaveable(feature, answerKey.hashCode()) { mutableStateOf(false) }
    var reasons by rememberSaveable(feature, answerKey.hashCode()) { mutableStateOf(false) }
    if (sent) Text("Thanks for your feedback.", style = MaterialTheme.typography.bodySmall)
    else Column {
        Row {
            TextButton({ AnswerFeedback.send(feature, true, null); sent = true }) { Text("👍") }
            TextButton({ reasons = !reasons }) { Text("👎") }
        }
        if (reasons) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(FeedbackReason.WRONG to "Wrong", FeedbackReason.TOO_LONG to "Too long").forEach { (reason, label) ->
                    TextButton({ AnswerFeedback.send(feature, false, reason); sent = true }) { Text(label) }
                }
            }
            Row {
                listOf(FeedbackReason.NOT_IN_NOTES to "Not in my notes", FeedbackReason.OTHER to "Other").forEach { (reason, label) ->
                    TextButton({ AnswerFeedback.send(feature, false, reason); sent = true }) { Text(label) }
                }
            }
        }
    }
}
