package com.example.vocabvault

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.vocabvault.ui.theme.AIChatTheme

internal const val OPEN_MODEL_SETUP = "com.example.vocabvault.OPEN_MODEL_SETUP"
private const val MODEL_SETUP_TAB = 9

class MainActivity : ComponentActivity() {
    private var selectedTab by mutableIntStateOf(0)

    private var requestedNote by mutableStateOf<Long?>(null)
    private fun openNote(intent: Intent) {
        if (intent.action == OPEN_NOTE) {
            requestedNote = intent.data?.lastPathSegment?.toLongOrNull()
            selectedTab = 12
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openNote(intent)
        if (intent.action == OPEN_MODEL_SETUP) selectedTab = MODEL_SETUP_TAB
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("selectedTab", selectedTab)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedTab = savedInstanceState?.getInt("selectedTab")
            ?: if (intent.action == OPEN_MODEL_SETUP) MODEL_SETUP_TAB else 0
        if (savedInstanceState == null) openNote(intent)
        enableEdgeToEdge()

        setContent {
            AIChatTheme {
                MainContainer(selectedTab, requestedNote, { requestedNote = null },
                    { requestedNote = it; selectedTab = 12 }) { selectedTab = it }
            }
        }
    }
}

data class TabItem(val title: String, val emoji: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainContainer(selectedTab: Int, requestedNote: Long?, consumed: () -> Unit, openNote: (Long) -> Unit, selectTab: (Int) -> Unit) {

    val existingTabs = listOf(
        TabItem("AI Chat", "💬"),
        TabItem("Sampling", "🎛️"),
        TabItem("Roast Code", "🔥"),
        TabItem("Mock AI", "🎓"),
        TabItem("Crorepati", "👑"),
        TabItem("Device AI", "📱"),
        TabItem("Summariser", "⚡"),
        TabItem("On-Device", "🤖"),
        TabItem("Model Bench", "📊"),
        TabItem("Model Setup", "📥"),
        TabItem("Harness", "⏱️"),
        TabItem("Hybrid", "🔀"),
        TabItem("Yaad", "📷"),
        TabItem("Meaning Lab", "🧭"),
        TabItem("Assistant", "✨"),
        TabItem("Goals", "🎯"),
        TabItem("Talk", "🎙️")
    ) + listOfNotNull(examTab, attackTab, costsTab, healthTab)
    val tabs = existingTabs + TabItem("Smart UI", "✨") + listOfNotNull(productionTab)

    Scaffold(
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 3.dp
            ) {
                SecondaryScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    edgePadding = 12.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    tabs.forEachIndexed { index, tab ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectTab(index) },
                            text = {
                                Text(
                                    text = "${tab.emoji} ${tab.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                existingTabs.size -> Box(Modifier.consumeWindowInsets(innerPadding)) {
                    GeneratedUiScreen(onOpenNote = openNote)
                }
                tabs.lastIndex -> Box(Modifier.consumeWindowInsets(innerPadding)) {
                    ProductionEntry { name ->
                        val index = when (name) {
                            "Exam" -> 17
                            "Attack lab" -> 18
                            "Costs" -> 19
                            "AI health" -> 20
                            else -> existingTabs.size
                        }
                        selectTab(index)
                    }
                }
                0 -> ChatScreen()
                1 -> SamplingPlaygroundScreen()
                2 -> RoastMyCodeScreen()
                3 -> MockInterviewerApp()
                4 -> CrorepatiApp()
                5 -> DeviceCapabilityScreen()
                6 -> OfflineSummarizerScreen()
                // Count the tab bar toward IME padding so the keyboard can cover it in place.
                7 -> Box(Modifier.consumeWindowInsets(innerPadding)) {
                    OnDeviceChatScreen(onSetup = { selectTab(MODEL_SETUP_TAB) })
                }
                8 -> ModelBenchScreen()
                20 -> Box(Modifier.consumeWindowInsets(innerPadding)) { HealthScreen() }
                19 -> Box(Modifier.consumeWindowInsets(innerPadding)) { CostsScreen() }
                18 -> Box(Modifier.consumeWindowInsets(innerPadding)) { AttackScreen() }
                17 -> Box(Modifier.consumeWindowInsets(innerPadding)) { ExamScreen() }
                16 -> Box(Modifier.consumeWindowInsets(innerPadding)) { TalkScreen() }
                15 -> Box(Modifier.consumeWindowInsets(innerPadding)) { GoalsScreen() }
                14 -> Box(Modifier.consumeWindowInsets(innerPadding)) { AssistantScreen() }
                13 -> Box(Modifier.consumeWindowInsets(innerPadding)) { MeaningLab({ selectTab(MODEL_SETUP_TAB) }) }
                12 -> Box(Modifier.consumeWindowInsets(innerPadding)) { YaadScreen(requestedNote, consumed) }
                11 -> Box(Modifier.consumeWindowInsets(innerPadding)) {
                    HybridScreen { selectTab(MODEL_SETUP_TAB) }
                }
                10 -> HarnessScreen(onSetup = { selectTab(MODEL_SETUP_TAB) })
                MODEL_SETUP_TAB -> {
                    ModelSetupScreen(onLab = { selectTab(13) }, onChat = {
                        selectTab(7)
                    })
                }
            }
        }
    }
}
