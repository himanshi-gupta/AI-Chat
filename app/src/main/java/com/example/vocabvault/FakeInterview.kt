package com.example.vocabvault

enum class MessageSender {
    INTERVIEWER,
    USER
}

data class InterviewMessage(
    val id: String,
    val sender: MessageSender,
    val text: String,
    val timestamp: String
)

data class MemoryComparison(
    val title: String,
    val score: String,
    val tokens: String
)

object FakeInterviewData {

    val topics = listOf("Compose", "Coroutines", "Architecture", "Performance", "Testing")

    val levels = listOf("Junior", "Mid", "Senior")

    val sampleMessages = listOf(
        InterviewMessage(
            id = "1",
            sender = MessageSender.INTERVIEWER,
            text = "Welcome to your Mock Android Interview! Let's start with Jetpack Compose. What is the key difference between remember and rememberSaveable?",
            timestamp = "10:00 AM"
        ),
        InterviewMessage(
            id = "2",
            sender = MessageSender.USER,
            text = "remember retains state across recompositions, while rememberSaveable preserves state across configuration changes like screen rotations by storing it in a Bundle.",
            timestamp = "10:01 AM"
        ),
        InterviewMessage(
            id = "3",
            sender = MessageSender.INTERVIEWER,
            text = "Question 3 of 5: Excellent! Now, how do LaunchedEffect and rememberCoroutineScope differ when launching coroutines inside composables?",
            timestamp = "10:02 AM"
        ),
        InterviewMessage(
            id = "4",
            sender = MessageSender.USER,
            text = "LaunchedEffect is a composable function for side-effects bound to the Composition lifecycle. rememberCoroutineScope creates a scope tied to the Composition to launch coroutines in event handlers like button clicks.",
            timestamp = "10:03 AM"
        )
    )

    val sampleStrongest = "Clear explanation of rememberSaveable and Bundle survival across configuration changes."

    val sampleWeakest = "Missed mentioning side-effect cancellation handling when key arguments change in LaunchedEffect."

    val sampleStudyNext = "Deep dive into Compose side-effects (DisposableEffect, SideEffect, produceState)."

    val sampleComparisons = listOf(
        MemoryComparison(
            title = "Full memory",
            score = "8.5 / 10",
            tokens = "4,850 tokens ($0.0036)"
        ),
        MemoryComparison(
            title = "Last 3 turns",
            score = "7.0 / 10",
            tokens = "1,240 tokens ($0.0009)"
        )
    )
}
