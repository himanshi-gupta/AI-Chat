package com.example.vocabvault

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Color Constants for TV Quiz Show feel
val CrorepatiBgDark = Color(0xFF0B1D3A)
val CrorepatiCardDark = Color(0xFF13294B)
val CrorepatiGold = Color(0xFFF2C14E)
val CrorepatiCorrect = Color(0xFF2E9E62)
val CrorepatiWrong = Color(0xFFD9534F)

val CrorepatiBgLight = Color(0xFFF0F4F8)
val CrorepatiCardLight = Color(0xFFFFFFFF)

// Sealed Screen Interface
sealed interface CrorepatiScreenState {
    data object TopicSelection : CrorepatiScreenState
    data object Gameplay : CrorepatiScreenState
    data object Result : CrorepatiScreenState
}

// Single UI State
data class CrorepatiUiState(
    val currentScreen: CrorepatiScreenState = CrorepatiScreenState.TopicSelection,
    val selectedTopic: String = "Android AI",
    val isLoadingQuestions: Boolean = false,
    val currentQuestionIndex: Int = 0,
    val selectedOptionIndex: Int? = null,
    val isFiftyFiftyUsed: Boolean = false,
    val hiddenOptionIndices: List<Int> = emptyList(),
    val isAskAiUsed: Boolean = false,
    val aiSuggestedIndex: Int? = null,
    val isSwapUsed: Boolean = false,
    val totalPrizeWon: String = "₹0",
    val safeGuaranteedPrize: String = "₹0",
    val isGameWon: Boolean = false,
    val milestoneCelebrationMessage: String? = null,
    val reportedMessage: String? = null,
    val questions: List<QuizQuestion> = FakeQuizData.sampleQuestions.take(16)
)

// Main Container App
@Composable
fun CrorepatiApp() {
    var uiState by remember { mutableStateOf(CrorepatiUiState()) }

    CrorepatiTheme {
        when (uiState.currentScreen) {
            CrorepatiScreenState.TopicSelection -> TopicSelectionScreen(
                uiState = uiState,
                onStartGame = {
                    uiState = CrorepatiUiState(
                        currentScreen = CrorepatiScreenState.Gameplay,
                        selectedTopic = "Android AI"
                    )
                }
            )
            CrorepatiScreenState.Gameplay -> GameplayScreen(
                uiState = uiState,
                onSelectOption = { optionIndex ->
                    if (uiState.selectedOptionIndex == null) {
                        val currentQ = uiState.questions[uiState.currentQuestionIndex]
                        val isCorrect = optionIndex == currentQ.correctIndex

                        if (isCorrect) {
                            val newPrize = currentQ.prizeAmount
                            val qIdx = uiState.currentQuestionIndex

                            // Check safe milestone reached
                            val newSafePrize = when {
                                qIdx >= 9 -> "₹3,20,000"
                                qIdx >= 4 -> "₹10,000"
                                else -> uiState.safeGuaranteedPrize
                            }

                            // Calculate lifelines used up to this point
                            val lifelinesUsedCount = listOf(uiState.isFiftyFiftyUsed, uiState.isAskAiUsed, uiState.isSwapUsed).count { it }
                            val lifelineNuksaanText = if (lifelinesUsedCount == 0) "bina kisi lifeline ke nuksaan ke" else "$lifelinesUsedCount lifeline ke nuksaan ke saath"

                            // Trigger Milestone Celebration
                            val celebrationMsg = when (qIdx) {
                                4 -> "🎉 Aap pahunch gaye hain Pehle Padav par $lifelineNuksaanText! 👏👏👏\n\nAapne ₹10,000 ki rashi guarantee kar li hai!"
                                9 -> "🎉 Aap pahunch gaye hain Doosre Padav par $lifelineNuksaanText! 👏👏👏\n\nAapne ₹3,20,000 ki rashi guarantee kar li hai!"
                                14 -> "👑 AAP BAN GAYE HAIN CROREPATI! 👏👏👏\n\nAapne ₹1,00,00,000 ki rashi jeet li hai!"
                                15 -> "🏆 7 CRORE JACKPOT REACHED! 👏👏👏\n\nAapne jeet liya hai 7 CRORE KA JACKPOT! (₹7,00,00,000)"
                                else -> null
                            }

                            uiState = uiState.copy(
                                selectedOptionIndex = optionIndex,
                                totalPrizeWon = newPrize,
                                safeGuaranteedPrize = newSafePrize,
                                milestoneCelebrationMessage = celebrationMsg
                            )
                        } else {
                            // Incorrect option -> award safe milestone prize
                            uiState = uiState.copy(
                                selectedOptionIndex = optionIndex,
                                totalPrizeWon = uiState.safeGuaranteedPrize
                            )
                        }
                    }
                },
                onNextQuestion = {
                    val nextIndex = uiState.currentQuestionIndex + 1
                    if (nextIndex < uiState.questions.size) {
                        uiState = uiState.copy(
                            currentQuestionIndex = nextIndex,
                            selectedOptionIndex = null,
                            hiddenOptionIndices = emptyList(),
                            aiSuggestedIndex = null,
                            reportedMessage = null,
                            milestoneCelebrationMessage = null
                        )
                    } else {
                        // Game Won!
                        uiState = uiState.copy(
                            currentScreen = CrorepatiScreenState.Result,
                            isGameWon = true,
                            milestoneCelebrationMessage = null
                        )
                    }
                },
                onDismissMilestoneDialog = {
                    uiState = uiState.copy(milestoneCelebrationMessage = null)
                },
                onGameOver = {
                    uiState = uiState.copy(
                        currentScreen = CrorepatiScreenState.Result,
                        isGameWon = false,
                        milestoneCelebrationMessage = null
                    )
                },
                onUseFiftyFifty = {
                    if (!uiState.isFiftyFiftyUsed && uiState.selectedOptionIndex == null && uiState.currentQuestionIndex >= 4) {
                        val currentQ = uiState.questions[uiState.currentQuestionIndex]
                        val wrongIndices = (0..3).filter { it != currentQ.correctIndex }.shuffled().take(2)
                        uiState = uiState.copy(
                            isFiftyFiftyUsed = true,
                            hiddenOptionIndices = wrongIndices
                        )
                    }
                },
                onUseAskAi = {
                    if (!uiState.isAskAiUsed && uiState.selectedOptionIndex == null && uiState.currentQuestionIndex >= 9) {
                        val currentQ = uiState.questions[uiState.currentQuestionIndex]
                        uiState = uiState.copy(
                            isAskAiUsed = true,
                            aiSuggestedIndex = currentQ.correctIndex
                        )
                    }
                },
                onUseSwapQuestion = {
                    if (!uiState.isSwapUsed && uiState.selectedOptionIndex == null && uiState.currentQuestionIndex < 14) {
                        // Use Question 17 as backup swap question
                        val backupQ = FakeQuizData.sampleQuestions.last().copy(
                            id = uiState.questions[uiState.currentQuestionIndex].id,
                            prizeAmount = uiState.questions[uiState.currentQuestionIndex].prizeAmount
                        )
                        val updatedList = uiState.questions.toMutableList().apply {
                            this[uiState.currentQuestionIndex] = backupQ
                        }
                        uiState = uiState.copy(
                            isSwapUsed = true,
                            questions = updatedList,
                            hiddenOptionIndices = emptyList(),
                            aiSuggestedIndex = null,
                            reportedMessage = "Question swapped!"
                        )
                    }
                },
                onReportQuestion = {
                    uiState = uiState.copy(reportedMessage = "Report submitted to AI review team.")
                }
            )
            CrorepatiScreenState.Result -> ResultScreen(
                uiState = uiState,
                onPlayAgain = {
                    uiState = CrorepatiUiState(currentScreen = CrorepatiScreenState.TopicSelection)
                }
            )
        }
    }
}

// Crorepati Custom Theme Wrapper
@Composable
fun CrorepatiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val bg = if (darkTheme) CrorepatiBgDark else CrorepatiBgLight
    val card = if (darkTheme) CrorepatiCardDark else CrorepatiCardLight
    val text = if (darkTheme) Color.White else CrorepatiBgDark

    val colorScheme = if (darkTheme) {
        MaterialTheme.colorScheme.copy(
            background = bg,
            surface = card,
            onBackground = text,
            onSurface = text,
            primary = CrorepatiGold,
            secondary = CrorepatiCorrect,
            error = CrorepatiWrong,
            outline = CrorepatiGold.copy(alpha = 0.3f)
        )
    } else {
        MaterialTheme.colorScheme.copy(
            background = bg,
            surface = card,
            onBackground = text,
            onSurface = text,
            primary = CrorepatiGold,
            secondary = CrorepatiCorrect,
            error = CrorepatiWrong,
            outline = Color.Gray.copy(alpha = 0.3f)
        )
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}

// -----------------------------------------------------------------------------
// SCREEN 1: START SCREEN & INSTRUCTIONS
// -----------------------------------------------------------------------------
@Composable
fun TopicSelectionScreen(
    uiState: CrorepatiUiState,
    onStartGame: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val text = MaterialTheme.colorScheme.onBackground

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
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "👑 AI Kisko Banayega Crorepati!",
                    style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold),
                    color = CrorepatiGold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Let's check your understanding of Android AI till now!",
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium, lineHeight = 26.sp),
                    color = text.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Game Rules & Instructions Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "📋 Game Rules & Milestones",
                            style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                            color = CrorepatiGold
                        )

                        Text(
                            text = "• 🎯 16 Questions ranging from ₹1,000 up to ₹7,00,00,000 Jackpot!",
                            style = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
                            color = text
                        )

                        Text(
                            text = "• ⏱️ 15-Second Timer: You must select your answer before the 15-second timer runs out!",
                            style = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
                            color = CrorepatiGold
                        )

                        Text(
                            text = "• 🛡️ Safe Milestones (Padav):\n  - First Padao: Q5 (Guarantees ₹10,000)\n  - Second Padao: Q10 (Guarantees ₹3,20,000)\n  - Crorepati: Q15 (₹1,00,00,000)\n  - Jackpot: Q16 (₹7,00,00,000)",
                            style = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
                            color = text
                        )

                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                        Text(
                            text = "💡 Lifeline Unlocks:",
                            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                            color = CrorepatiGold
                        )

                        Text(
                            text = "• ⚡ 50:50 — Unlocks after First Padao (Q5+)\n• 🤖 Ask AI — Unlocks after Second Padao (Q10+)\n• 🔄 Swap — Available anytime before Question 15",
                            style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
                            color = text.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            // Bottom Start Quiz Button
            Button(
                onClick = onStartGame,
                enabled = !uiState.isLoadingQuestions,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CrorepatiGold,
                    contentColor = CrorepatiBgDark
                )
            ) {
                if (uiState.isLoadingQuestions) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(20.dp).width(20.dp),
                        color = CrorepatiBgDark,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Loading Quiz…", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text("Start Quiz", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// SCREEN 2: GAMEPLAY / QUESTION
// -----------------------------------------------------------------------------
@Composable
fun GameplayScreen(
    uiState: CrorepatiUiState,
    onSelectOption: (Int) -> Unit,
    onNextQuestion: () -> Unit,
    onDismissMilestoneDialog: () -> Unit,
    onGameOver: () -> Unit,
    onUseFiftyFifty: () -> Unit,
    onUseAskAi: () -> Unit,
    onUseSwapQuestion: () -> Unit,
    onReportQuestion: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val text = MaterialTheme.colorScheme.onBackground
    val currentQ = uiState.questions[uiState.currentQuestionIndex]
    val labels = listOf("A", "B", "C", "D")
    val totalQ = uiState.questions.size

    // 15-Second Timer per question
    var timeLeftSeconds by remember(uiState.currentQuestionIndex) { mutableIntStateOf(15) }

    LaunchedEffect(uiState.currentQuestionIndex, uiState.selectedOptionIndex, timeLeftSeconds) {
        if (uiState.selectedOptionIndex == null && timeLeftSeconds > 0) {
            delay(1000L)
            timeLeftSeconds -= 1
        } else if (uiState.selectedOptionIndex == null && timeLeftSeconds == 0) {
            onGameOver()
        }
    }

    // Milestone Celebration Popup
    uiState.milestoneCelebrationMessage?.let { celebrationText ->
        AlertDialog(
            onDismissRequest = onDismissMilestoneDialog,
            confirmButton = {
                Button(
                    onClick = onDismissMilestoneDialog,
                    colors = ButtonDefaults.buttonColors(containerColor = CrorepatiGold, contentColor = CrorepatiBgDark)
                ) {
                    Text("Continue 👏", fontWeight = FontWeight.Bold)
                }
            },
            title = {
                Text("Milestone Reached! 👑", fontWeight = FontWeight.Bold, color = CrorepatiGold)
            },
            text = {
                Text(celebrationText, fontSize = 16.sp, color = text, textAlign = TextAlign.Center, lineHeight = 24.sp)
            },
            containerColor = MaterialTheme.colorScheme.surface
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top: Current Prize & 16-step ladder & Timer Badge
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Question ${uiState.currentQuestionIndex + 1} of $totalQ",
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                            color = text.copy(alpha = 0.8f)
                        )

                        // 15s Countdown Timer Badge
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (timeLeftSeconds <= 5) CrorepatiWrong.copy(alpha = 0.2f) else CrorepatiGold.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, if (timeLeftSeconds <= 5) CrorepatiWrong else CrorepatiGold)
                        ) {
                            Text(
                                text = "⏱️ ${if (timeLeftSeconds < 10) "0$timeLeftSeconds" else "$timeLeftSeconds"}s",
                                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = if (timeLeftSeconds <= 5) CrorepatiWrong else CrorepatiGold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        Text(
                            text = "for ${currentQ.prizeAmount}",
                            style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                            color = CrorepatiGold
                        )
                    }

                    // 16-step ladder with Milestone Highlight
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (i in 0 until totalQ) {
                            val isCurrent = i == uiState.currentQuestionIndex
                            val isPassed = i < uiState.currentQuestionIndex
                            val isMilestone = i == 4 || i == 9 || i == 14 || i == 15

                            val barColor = when {
                                isCurrent -> CrorepatiGold
                                isPassed -> CrorepatiCorrect
                                isMilestone -> CrorepatiGold.copy(alpha = 0.4f)
                                else -> text.copy(alpha = 0.2f)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(if (isMilestone) 8.dp else 6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(barColor)
                            )
                        }
                    }
                }
            }

            // Question Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = currentQ.questionText,
                        style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
                        color = text
                    )

                    uiState.aiSuggestedIndex?.let { suggested ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CrorepatiGold.copy(alpha = 0.15f),
                            border = BorderStroke(1.dp, CrorepatiGold)
                        ) {
                            Text(
                                text = "🤖 AI Lifeline: \"Option ${labels[suggested]} looks correct!\"",
                                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                color = CrorepatiGold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Lifeline unlocking rules:
            // 50:50 available from Question 5 (index >= 4)
            // Ask AI available from Question 10 (index >= 9)
            // Swap available before Question 15 (index < 14)
            val isFiftyFiftyUnlocked = uiState.currentQuestionIndex >= 4
            val isAskAiUnlocked = uiState.currentQuestionIndex >= 9
            val isSwapUnlocked = uiState.currentQuestionIndex < 14

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 50:50 Lifeline
                OutlinedButton(
                    onClick = onUseFiftyFifty,
                    enabled = isFiftyFiftyUnlocked && !uiState.isFiftyFiftyUsed && uiState.selectedOptionIndex == null,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isFiftyFiftyUnlocked && !uiState.isFiftyFiftyUsed) CrorepatiGold else Color.Gray)
                ) {
                    Text(
                        text = when {
                            uiState.isFiftyFiftyUsed -> "50:50 (Used)"
                            !isFiftyFiftyUnlocked -> "50:50 (Q5)"
                            else -> "⚡ 50:50"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isFiftyFiftyUnlocked && !uiState.isFiftyFiftyUsed) text else Color.Gray
                    )
                }

                // Ask AI Lifeline
                OutlinedButton(
                    onClick = onUseAskAi,
                    enabled = isAskAiUnlocked && !uiState.isAskAiUsed && uiState.selectedOptionIndex == null,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isAskAiUnlocked && !uiState.isAskAiUsed) CrorepatiGold else Color.Gray)
                ) {
                    Text(
                        text = when {
                            uiState.isAskAiUsed -> "Ask AI (Used)"
                            !isAskAiUnlocked -> "Ask AI (Q10)"
                            else -> "🤖 Ask AI"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isAskAiUnlocked && !uiState.isAskAiUsed) text else Color.Gray
                    )
                }

                // Swap Question Lifeline
                OutlinedButton(
                    onClick = onUseSwapQuestion,
                    enabled = isSwapUnlocked && !uiState.isSwapUsed && uiState.selectedOptionIndex == null,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isSwapUnlocked && !uiState.isSwapUsed) CrorepatiGold else Color.Gray)
                ) {
                    Text(
                        text = when {
                            uiState.isSwapUsed -> "Swapped"
                            else -> "🔄 Swap"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSwapUnlocked && !uiState.isSwapUsed) text else Color.Gray
                    )
                }
            }

            // 4 Option Buttons (A, B, C, D)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                currentQ.options.forEachIndexed { index, optionText ->
                    val isHidden = uiState.hiddenOptionIndices.contains(index)
                    if (!isHidden) {
                        val isSelected = uiState.selectedOptionIndex == index
                        val isCorrect = index == currentQ.correctIndex
                        val hasAnswered = uiState.selectedOptionIndex != null

                        val buttonBg = when {
                            hasAnswered && isCorrect -> CrorepatiCorrect
                            hasAnswered && isSelected -> CrorepatiWrong
                            else -> MaterialTheme.colorScheme.surface
                        }

                        val textColor = when {
                            hasAnswered && (isCorrect || isSelected) -> Color.White
                            else -> text
                        }

                        Button(
                            onClick = { onSelectOption(index) },
                            enabled = uiState.selectedOptionIndex == null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = buttonBg,
                                disabledContainerColor = buttonBg
                            ),
                            border = BorderStroke(1.dp, if (hasAnswered) Color.Transparent else MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${labels[index]}: ",
                                    style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                                    color = if (hasAnswered && (isCorrect || isSelected)) Color.White else CrorepatiGold
                                )
                                Text(
                                    text = optionText,
                                    style = TextStyle(fontSize = 16.sp),
                                    color = textColor
                                )
                            }
                        }
                    }
                }
            }

            // Next Question or Game Over Action
            uiState.selectedOptionIndex?.let { selected ->
                val isCorrect = selected == currentQ.correctIndex
                Spacer(modifier = Modifier.height(4.dp))
                if (isCorrect) {
                    Button(
                        onClick = onNextQuestion,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrorepatiGold, contentColor = CrorepatiBgDark)
                    ) {
                        Text("Next Question →", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onGameOver,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrorepatiWrong, contentColor = Color.White)
                    ) {
                        Text("See Results", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Report wrong answer text button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = onReportQuestion) {
                    Text(
                        text = uiState.reportedMessage ?: "Report a wrong answer",
                        style = TextStyle(fontSize = 14.sp),
                        color = text.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// SCREEN 3: RESULT
// -----------------------------------------------------------------------------
@Composable
fun ResultScreen(
    uiState: CrorepatiUiState,
    onPlayAgain: () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val text = MaterialTheme.colorScheme.onBackground
    val currentQ = uiState.questions.getOrNull(uiState.currentQuestionIndex)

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
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = if (uiState.isGameWon) "🎉 Congratulations!" else "Game Over",
                    style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    color = text
                )

                // Large Prize Display Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(2.dp, CrorepatiGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "You won",
                            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                            color = text.copy(alpha = 0.7f)
                        )

                        Text(
                            text = uiState.totalPrizeWon,
                            style = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold),
                            color = CrorepatiGold,
                            textAlign = TextAlign.Center
                        )

                        Text(
                            text = "Topic: ${uiState.selectedTopic}",
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                            color = text.copy(alpha = 0.85f)
                        )
                    }
                }

                // If lost: show missed question & explanation
                if (!uiState.isGameWon && currentQ != null) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Question Missed:",
                                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = CrorepatiWrong
                            )
                            Text(
                                text = currentQ.questionText,
                                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                                color = text
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            Text(
                                text = "Correct Answer: ${currentQ.options[currentQ.correctIndex]}",
                                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                                color = CrorepatiCorrect
                            )

                            Text(
                                text = currentQ.explanation,
                                style = TextStyle(fontSize = 14.sp),
                                color = text.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }

            // Buttons: Share & Play again
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { /* Share result action */ },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, CrorepatiGold)
                ) {
                    Text("Share Result 📤", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = text)
                }

                Button(
                    onClick = onPlayAgain,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrorepatiGold,
                        contentColor = CrorepatiBgDark
                    )
                ) {
                    Text("Play again", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// PREVIEWS (Light & Dark mode for every screen)
// -----------------------------------------------------------------------------

@Preview(name = "Topic - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Topic - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun PreviewTopicSelectionScreen() {
    CrorepatiTheme {
        TopicSelectionScreen(
            uiState = CrorepatiUiState(),
            onStartGame = {}
        )
    }
}

@Preview(name = "Gameplay - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Gameplay - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun PreviewGameplayScreen() {
    CrorepatiTheme {
        GameplayScreen(
            uiState = CrorepatiUiState(
                currentScreen = CrorepatiScreenState.Gameplay,
                currentQuestionIndex = 6,
                totalPrizeWon = "₹3,20,000"
            ),
            onSelectOption = {},
            onNextQuestion = {},
            onDismissMilestoneDialog = {},
            onGameOver = {},
            onUseFiftyFifty = {},
            onUseAskAi = {},
            onUseSwapQuestion = {},
            onReportQuestion = {}
        )
    }
}

@Preview(name = "Result - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Result - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun PreviewResultScreen() {
    CrorepatiTheme {
        ResultScreen(
            uiState = CrorepatiUiState(
                currentScreen = CrorepatiScreenState.Result,
                totalPrizeWon = "₹12,50,000",
                currentQuestionIndex = 8,
                isGameWon = false
            ),
            onPlayAgain = {}
        )
    }
}
