package com.example.vocabvault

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.vocabvault.ui.theme.AIChatTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AIChatTheme {
                MainContainer()
            }
        }
    }
}

data class TabItem(val title: String, val emoji: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainContainer() {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabs = listOf(
        TabItem("AI Chat", "💬"),
        TabItem("Sampling", "🎛️"),
        TabItem("Roast Code", "🔥"),
        TabItem("Mock AI", "🎓"),
        TabItem("Crorepati", "👑"),
        TabItem("Device AI", "📱"),
        TabItem("Summariser", "⚡"),
        TabItem("On-Device", "🤖"),
        TabItem("Model Bench", "📊"),
        TabItem("Model Setup", "📥")
    )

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
                            onClick = { selectedTab = index },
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
                0 -> ChatScreen()
                1 -> SamplingPlaygroundScreen()
                2 -> RoastMyCodeScreen()
                3 -> MockInterviewerApp()
                4 -> CrorepatiApp()
                5 -> DeviceCapabilityScreen()
                6 -> OfflineSummarizerScreen()
                // Count the tab bar toward IME padding so the keyboard can cover it in place.
                7 -> Box(Modifier.consumeWindowInsets(innerPadding)) {
                    OnDeviceChatScreen(onSetup = { selectedTab = 9 })
                }
                8 -> ModelBenchScreen()
                9 -> {
                    val chat = androidx.lifecycle.viewmodel.compose.viewModel<LocalLlmViewModel>()
                    ModelSetupScreen(onChat = {
                        selectedTab = 7
                        chat.loadModel()
                    })
                }
            }
        }
    }
}
