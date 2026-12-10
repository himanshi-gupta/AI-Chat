package com.example.vocabvault

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoastMyCodeScreen(
    viewModel: RoastViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val graphicsLayer = rememberGraphicsLayer()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🔥 Roast My Code",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Style Selection FilterChips (Compact spacing)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Prompt Style:",
                    style = MaterialTheme.typography.labelMedium
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = uiState.selectedStyle == Style.PLAIN,
                    onClick = { viewModel.onStyleSelected(Style.PLAIN) },
                    label = { Text("Plain", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = uiState.selectedStyle == Style.PERSONA,
                    onClick = { viewModel.onStyleSelected(Style.PERSONA) },
                    label = { Text("Persona", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = uiState.selectedStyle == Style.EXAMPLES,
                    onClick = { viewModel.onStyleSelected(Style.EXAMPLES) },
                    label = { Text("Persona + Examples", fontSize = 12.sp) }
                )
            }

            // Expanded Monospace Text Input Box
            OutlinedTextField(
                value = uiState.codeInput,
                onValueChange = viewModel::onCodeChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 320.dp),
                placeholder = { Text("Paste your Kotlin code here...") },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                minLines = 8,
                enabled = !uiState.isRoasting
            )

            // Compact Roast Button
            Button(
                onClick = viewModel::roastCode,
                modifier = Modifier.fillMaxWidth(),
                enabled = uiState.codeInput.isNotBlank() && !uiState.isRoasting
            ) {
                if (uiState.isRoasting) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .height(18.dp)
                            .width(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Roasting Code...")
                } else {
                    Text("🔥 Roast Me", style = MaterialTheme.typography.titleMedium)
                }
            }

            // Error Message Display
            uiState.errorMessage?.let { error ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Error: $error",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = viewModel::retry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }

            // Roast Result Display (Dark Card & Share Button)
            val parsedRoast = uiState.parsedRoast
            if (parsedRoast != null) {
                // Roast Card captured with rememberGraphicsLayer
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF1E1E1E)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            graphicsLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(graphicsLayer)
                        }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // User Code Preview (Monospace top lines)
                        Surface(
                            color = Color(0xFF2A2A2A),
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val codePreview = uiState.codeInput
                                .lines()
                                .take(8)
                                .joinToString("\n")

                            Text(
                                text = codePreview,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                                color = Color.LightGray,
                                modifier = Modifier.padding(8.dp)
                            )
                        }

                        HorizontalDivider(color = Color.DarkGray)

                        // Roast Text
                        Text(
                            text = parsedRoast.roast,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )

                        // Fix Code Block
                        Surface(
                            color = Color(0xFF263238),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Suggested Fix:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF80CBC4)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = parsedRoast.fix,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    color = Color(0xFFE0F2F1)
                                )
                            }
                        }

                        // Animated Score Counter (Red 0-4, Amber 5-7, Green 8-10)
                        val scoreColor = when (parsedRoast.score) {
                            in 0..4 -> Color(0xFFEF5350)
                            in 5..7 -> Color(0xFFFFB74D)
                            else -> Color(0xFF66BB6A)
                        }
                        val animatedScore = remember { Animatable(0f) }
                        LaunchedEffect(parsedRoast.score) {
                            animatedScore.snapTo(0f)
                            animatedScore.animateTo(
                                targetValue = parsedRoast.score.toFloat(),
                                animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Code Quality Score:",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                            Text(
                                text = "${animatedScore.value.toInt()}/10",
                                style = MaterialTheme.typography.displayMedium.copy(
                                    fontSize = 42.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = scoreColor
                            )
                        }

                        HorizontalDivider(color = Color.DarkGray)

                        // Footer
                        Text(
                            text = "Roasted by my own AI app · #31DaysOfAndroidAI",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Gray,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Share Button
                Button(
                    onClick = {
                        coroutineScope.launch {
                            val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                            shareCardImage(context, bitmap)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("📤 Share Roast Card", style = MaterialTheme.typography.titleMedium)
                }

            } else if (uiState.rawReply.isNotEmpty()) {
                // Fallback: If format parsing fails or is incomplete during streaming, show plain reply
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.rawReply,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

private fun shareCardImage(context: Context, bitmap: Bitmap) {
    val imagesDir = File(context.cacheDir, "shared_images")
    imagesDir.mkdirs()
    val imageFile = File(imagesDir, "roast_card.png")
    FileOutputStream(imageFile).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    }

    val contentUri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        imageFile
    )

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, contentUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    context.startActivity(Intent.createChooser(shareIntent, "Share Roast Card"))
}
