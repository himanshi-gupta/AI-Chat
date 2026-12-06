package com.example.vocabvault

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Color definitions for Notebook theme
val NotebookBgLight = Color(0xFFFBF7EE)
val NotebookTextLight = Color(0xFF073042)
val NotebookPrimaryLight = Color(0xFF157447)
val NotebookAccentLight = Color(0xFF2747D4)
val NotebookWarningLight = Color(0xFFB3541E)

val NotebookBgDark = Color(0xFF12181B)
val NotebookTextDark = Color(0xFFE6F1F5)
val NotebookPrimaryDark = Color(0xFF38A36E)
val NotebookAccentDark = Color(0xFF6B8AFF)
val NotebookWarningDark = Color(0xFFFF8A50)

// Screen navigation state
sealed interface MockInterviewScreen {
    data object Setup : MockInterviewScreen
    data object Interview : MockInterviewScreen
    data object Scorecard : MockInterviewScreen
}

// Single UI State data class
data class MockInterviewUiState(
    val currentScreen: MockInterviewScreen = MockInterviewScreen.Setup,
    val selectedTopic: String = "Compose",
    val selectedLevel: String = "Mid",
    val currentQuestionIndex: Int = 1,
    val totalQuestions: Int = 5,
    val tokenSummary: String = "1,240 tokens · $0.0009",
    val requestTokenFractions: List<Float> = listOf(0.2f, 0.4f, 0.65f, 0.85f, 0.5f),
    val messages: List<InterviewMessage> = FakeInterviewData.sampleMessages,
    val answerInput: String = "",
    val isWaitingForResponse: Boolean = false,
    val finalScore: Int = 7,
    val totalScore: Int = 10,
    val strongestAnswerText: String = FakeInterviewData.sampleStrongest,
    val weakestAnswerText: String = FakeInterviewData.sampleWeakest,
    val studyNextText: String = FakeInterviewData.sampleStudyNext,
    val memoryComparisons: List<MemoryComparison> = FakeInterviewData.sampleComparisons
)

// Main Container Composable
@Composable
fun MockInterviewerApp() {
    var uiState by remember { mutableStateOf(MockInterviewUiState()) }

    MockInterviewerTheme {
        when (uiState.currentScreen) {
            MockInterviewScreen.Setup -> SetupScreen(
                uiState = uiState,
                onTopicSelected = { uiState = uiState.copy(selectedTopic = it) },
                onLevelSelected = { uiState = uiState.copy(selectedLevel = it) },
                onStartClick = {
                    val initialQuestion = InterviewMessage(
                        id = System.currentTimeMillis().toString(),
                        sender = MessageSender.INTERVIEWER,
                        text = "Welcome to your ${uiState.selectedTopic} interview (${uiState.selectedLevel} level)! Question 1 of 5: What is the core principle behind ${uiState.selectedTopic} in Android development?",
                        timestamp = "Just now"
                    )
                    uiState = uiState.copy(
                        currentScreen = MockInterviewScreen.Interview,
                        currentQuestionIndex = 1,
                        messages = listOf(initialQuestion),
                        tokenSummary = "320 tokens · $0.0002",
                        requestTokenFractions = listOf(0.2f)
                    )
                }
            )
            MockInterviewScreen.Interview -> InterviewScreen(
                uiState = uiState,
                onAnswerChange = { uiState = uiState.copy(answerInput = it) },
                onSendAnswer = {
                    if (uiState.answerInput.isNotBlank()) {
                        val userMsg = InterviewMessage(
                            id = System.currentTimeMillis().toString(),
                            sender = MessageSender.USER,
                            text = uiState.answerInput.trim(),
                            timestamp = "Just now"
                        )
                        val nextQIndex = (uiState.currentQuestionIndex + 1).coerceAtMost(uiState.totalQuestions)
                        val nextInterviewerMsg = InterviewMessage(
                            id = (System.currentTimeMillis() + 1).toString(),
                            sender = MessageSender.INTERVIEWER,
                            text = "Question $nextQIndex of 5: Great point! Can you elaborate further on how you manage lifecycle and side effects in this context?",
                            timestamp = "Just now"
                        )
                        uiState = uiState.copy(
                            messages = uiState.messages + userMsg + nextInterviewerMsg,
                            answerInput = "",
                            currentQuestionIndex = nextQIndex,
                            isWaitingForResponse = false,
                            tokenSummary = "${uiState.currentQuestionIndex * 410} tokens · $0.0008",
                            requestTokenFractions = uiState.requestTokenFractions + (nextQIndex * 0.18f)
                        )
                    }
                },
                onFinishInterview = {
                    uiState = uiState.copy(
                        isWaitingForResponse = false,
                        currentScreen = MockInterviewScreen.Scorecard
                    )
                }
            )
            MockInterviewScreen.Scorecard -> ScorecardScreen(
                uiState = uiState,
                onNewInterview = {
                    uiState = MockInterviewUiState(currentScreen = MockInterviewScreen.Setup)
                }
            )
        }
    }
}

// Notebook Color Scheme Wrapper
@Composable
fun MockInterviewerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val bg = if (darkTheme) NotebookBgDark else NotebookBgLight
    val text = if (darkTheme) NotebookTextDark else NotebookTextLight
    val primary = if (darkTheme) NotebookPrimaryDark else NotebookPrimaryLight
    val accent = if (darkTheme) NotebookAccentDark else NotebookAccentLight
    val warning = if (darkTheme) NotebookWarningDark else NotebookWarningLight

    val colorScheme = if (darkTheme) {
        MaterialTheme.colorScheme.copy(
            background = bg,
            surface = Color(0xFF1B2327),
            onBackground = text,
            onSurface = text,
            primary = primary,
            secondary = accent,
            error = warning,
            outline = text.copy(alpha = 0.25f)
        )
    } else {
        MaterialTheme.colorScheme.copy(
            background = bg,
            surface = Color(0xFFFFFDF8),
            onBackground = text,
            onSurface = text,
            primary = primary,
            secondary = accent,
            error = warning,
            outline = text.copy(alpha = 0.2f)
        )
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}

// -----------------------------------------------------------------------------
// SCREEN 1: SETUP
// -----------------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(
    uiState: MockInterviewUiState,
    onTopicSelected: (String) -> Unit,
    onLevelSelected: (String) -> Unit,
    onStartClick: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val text = MaterialTheme.colorScheme.onBackground
    val primary = MaterialTheme.colorScheme.primary

    Scaffold(
        containerColor = bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Ready for your interview?",
                    style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),
                    color = text
                )

                Text(
                    text = "Configure your topic and target experience level to start practicing.",
                    style = TextStyle(fontSize = 16.sp),
                    color = text.copy(alpha = 0.8f)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Topic Chips
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Target Topic",
                            style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                            color = text
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FakeInterviewData.topics.forEach { topic ->
                                val selected = uiState.selectedTopic == topic
                                FilterChip(
                                    selected = selected,
                                    onClick = { onTopicSelected(topic) },
                                    label = { Text(topic, fontSize = 16.sp) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primary,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }
                    }
                }

                // Level Chips
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Experience Level",
                            style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                            color = text
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FakeInterviewData.levels.forEach { level ->
                                val selected = uiState.selectedLevel == level
                                FilterChip(
                                    selected = selected,
                                    onClick = { onLevelSelected(level) },
                                    label = { Text(level, fontSize = 16.sp) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primary,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Start Button
            Button(
                onClick = onStartClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primary)
            ) {
                Text(
                    text = "Start interview",
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// SCREEN 2: INTERVIEW
// -----------------------------------------------------------------------------
@Composable
fun InterviewScreen(
    uiState: MockInterviewUiState,
    onAnswerChange: (String) -> Unit,
    onSendAnswer: () -> Unit,
    onFinishInterview: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val text = MaterialTheme.colorScheme.onBackground
    val primary = MaterialTheme.colorScheme.primary
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.messages.size, uiState.isWaitingForResponse) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.size - 1)
        }
    }

    Scaffold(
        containerColor = bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Progress & Question Count
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Question ${uiState.currentQuestionIndex} of ${uiState.totalQuestions}",
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                    color = text
                )

                OutlinedButton(
                    onClick = onFinishInterview,
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Finish", fontSize = 14.sp)
                }
            }

            // 5-step progress bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (i in 1..uiState.totalQuestions) {
                    val active = i <= uiState.currentQuestionIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (active) primary else text.copy(alpha = 0.15f))
                    )
                }
            }

            // Slim Token Meter
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Token Usage",
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            color = text.copy(alpha = 0.7f)
                        )
                        Text(
                            text = uiState.tokenSummary,
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = text
                        )
                    }

                    // Request growth bars (left to right)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        uiState.requestTokenFractions.forEach { frac ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(primary.copy(alpha = 0.2f + (frac * 0.8f)))
                            )
                        }
                    }
                }
            }

            // Message History
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(uiState.messages, key = { it.id }) { msg ->
                    MessageBubble(msg = msg)
                }

                if (uiState.isWaitingForResponse) {
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(0.6f)
                        ) {
                            AnimatedTypingIndicator()
                        }
                    }
                }
            }

            // Bottom Answer Input Box
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.answerInput,
                    onValueChange = onAnswerChange,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp, max = 120.dp),
                    placeholder = { Text("Type your answer here...", fontSize = 16.sp) },
                    textStyle = TextStyle(fontSize = 16.sp, color = text),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                Button(
                    onClick = onSendAnswer,
                    enabled = uiState.answerInput.isNotBlank(),
                    modifier = Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = primary)
                ) {
                    Text("Send", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// Chat Message Item
@Composable
fun MessageBubble(msg: InterviewMessage) {
    val isUser = msg.sender == MessageSender.USER
    val primary = MaterialTheme.colorScheme.primary

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) primary else MaterialTheme.colorScheme.surface
            ),
            border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth(0.85f)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = if (isUser) "You" else "Interviewer",
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    color = if (isUser) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = msg.text,
                    style = TextStyle(fontSize = 16.sp),
                    color = if (isUser) Color.White else MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

// Three-dot Typing Indicator
@Composable
fun AnimatedTypingIndicator(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "typing")
    val dot1Alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), repeatMode = RepeatMode.Reverse),
        label = "dot1"
    )
    val dot2Alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600, delayMillis = 200), repeatMode = RepeatMode.Reverse),
        label = "dot3"
    )
    val dot3Alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600, delayMillis = 400), repeatMode = RepeatMode.Reverse),
        label = "dot3"
    )

    Row(
        modifier = modifier.padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = dot1Alpha)))
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = dot2Alpha)))
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = dot3Alpha)))
    }
}

// -----------------------------------------------------------------------------
// SCREEN 3: SCORECARD
// -----------------------------------------------------------------------------
@Composable
fun ScorecardScreen(
    uiState: MockInterviewUiState,
    onNewInterview: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val text = MaterialTheme.colorScheme.onBackground
    val primary = MaterialTheme.colorScheme.primary

    // Score count-up animation
    val animatedScore = remember { Animatable(0f) }
    LaunchedEffect(uiState.finalScore) {
        animatedScore.snapTo(0f)
        animatedScore.animateTo(
            targetValue = uiState.finalScore.toFloat(),
            animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing)
        )
    }

    Scaffold(
        containerColor = bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Interview Scorecard",
                style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = text
            )

            // Animated Score Display
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Overall Performance",
                        style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        color = text.copy(alpha = 0.7f)
                    )

                    Text(
                        text = "${animatedScore.value.toInt()}/${uiState.totalScore}",
                        style = TextStyle(fontSize = 56.sp, fontWeight = FontWeight.Bold),
                        color = primary
                    )
                }
            }

            // Three Cards: Strongest, Weakest, Study Next
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("🌟 Strongest Answer", style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = primary)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(uiState.strongestAnswerText, style = TextStyle(fontSize = 16.sp), color = text)
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("⚠️ Weakest Answer", style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = NotebookWarningLight)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(uiState.weakestAnswerText, style = TextStyle(fontSize = 16.sp), color = text)
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("📚 Study Next", style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = NotebookAccentLight)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(uiState.studyNextText, style = TextStyle(fontSize = 16.sp), color = text)
                }
            }

            // Memory Comparison (Two Columns)
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Context Strategy Comparison", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = text)
                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        uiState.memoryComparisons.forEach { comp ->
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(comp.title, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = text.copy(alpha = 0.7f))
                                Text("Score: ${comp.score}", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = primary)
                                Text(comp.tokens, style = TextStyle(fontSize = 13.sp), color = text.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }

            // Action Buttons: Share & New Interview
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { /* UI Only Share action */ },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Share", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onNewInterview,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = primary)
                ) {
                    Text("New interview", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// PREVIEWS (Light & Dark mode for every screen)
// -----------------------------------------------------------------------------

@Preview(name = "Setup - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Setup - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun PreviewSetupScreen() {
    MockInterviewerTheme {
        SetupScreen(
            uiState = MockInterviewUiState(),
            onTopicSelected = {},
            onLevelSelected = {},
            onStartClick = {}
        )
    }
}

@Preview(name = "Interview - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Interview - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun PreviewInterviewScreen() {
    MockInterviewerTheme {
        InterviewScreen(
            uiState = MockInterviewUiState(),
            onAnswerChange = {},
            onSendAnswer = {},
            onFinishInterview = {}
        )
    }
}

@Preview(name = "Scorecard - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Scorecard - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun PreviewScorecardScreen() {
    MockInterviewerTheme {
        ScorecardScreen(
            uiState = MockInterviewUiState(),
            onNewInterview = {}
        )
    }
}
