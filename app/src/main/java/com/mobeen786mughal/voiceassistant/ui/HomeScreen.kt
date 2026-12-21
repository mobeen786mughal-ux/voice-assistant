package com.mobeen786mughal.voiceassistant.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobeen786mughal.voiceassistant.brain.ProviderCatalog

@Composable
fun HomeScreen(
    state: AssistantUiState,
    onMicClick: () -> Unit,
    onStopClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefreshStatus: () -> Unit,
    onToggleOverlay: () -> Unit,
    onToggleWakeWord: () -> Unit = {},
    onToggleStealth: () -> Unit = {}
) {
    val context = LocalContext.current
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF070610), Color(0xFF120B2E), Color(0xFF070610))
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF15112B),
            border = BorderStroke(1.dp, Color(0xFF4C1D95)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF8B5CF6))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "MYRA • ${ProviderCatalog.displayName(state.selectedProvider)}",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFF5F3FF)
                    )
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFC4B5FD),
                        maxLines = 1
                    )
                }
                AssistChip(
                    onClick = onOpenSettings,
                    label = { Text(if (state.providerConfigured) "AI Ready" else "Set Key") },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = Color(0xFF1E1938),
                        labelColor = Color(0xFFE0F2FE)
                    )
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Row 1 toggles
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFF1E1938),
                    contentColor = Color(0xFFEDE9FE)
                )
            ) {
                Icon(Icons.Default.Accessibility, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.accessibilityEnabled) "Full Control ON" else "Full Control", maxLines = 1, fontSize = MaterialTheme.typography.labelSmall.fontSize)
            }
            FilledTonalButton(
                onClick = onToggleOverlay,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (state.overlayEnabled) Color(0xFF4C1D95) else Color(0xFF1E1938),
                    contentColor = Color(0xFFEDE9FE)
                )
            ) {
                Icon(Icons.Default.FlipToFront, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.overlayEnabled) "3D Floating ON" else "Float 3D Model", maxLines = 1, fontSize = MaterialTheme.typography.labelSmall.fontSize)
            }
        }

        Spacer(Modifier.height(6.dp))

        // Row 2 toggles
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onToggleWakeWord,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (state.wakeWordActive) Color(0xFF6D28D9) else Color(0xFF1E1938),
                    contentColor = Color(0xFFEDE9FE)
                )
            ) {
                Icon(Icons.Default.Hearing, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.wakeWordActive) "Wake 'Myra' ON" else "Wake Word 'Myra'", maxLines = 1, fontSize = MaterialTheme.typography.labelSmall.fontSize)
            }
            FilledTonalButton(
                onClick = onToggleStealth,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (state.stealthMode) Color(0xFF0C4A6E) else Color(0xFF1E1938),
                    contentColor = Color(0xFFE0F2FE)
                )
            ) {
                Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.stealthMode) "Stealth ON" else "Stealth Location", maxLines = 1, fontSize = MaterialTheme.typography.labelSmall.fontSize)
            }
        }

        // 3D Model Centerpiece
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MyraOrb3D(
                    isListening = state.isListening,
                    isProcessing = state.isProcessing,
                    isSpeaking = state.isSpeaking,
                    size = 380.dp
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = when {
                        state.isListening -> "Listening... bolo"
                        state.isProcessing -> "Executing..."
                        state.wakeWordActive -> "Say 'Myra' + command (or tap model)"
                        else -> "Tap Myra 3D model & speak"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF38BDF8)
                )

                AnimatedVisibility(visible = state.partialText.isNotBlank()) {
                    Text(
                        text = "“${state.partialText}”",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFC084FC)
                    )
                }

                Spacer(Modifier.height(8.dp))

                Button(
                    onClick = { if (state.isListening) onStopClick() else onMicClick() },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isListening) MaterialTheme.colorScheme.error else Color(0xFF7C3AED)
                    )
                ) {
                    Icon(if (state.isListening) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.isListening) "STOP" else "SPEAK TO MYRA", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        // History Panel
        Surface(
            modifier = Modifier.fillMaxWidth().height(130.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF120F24),
            border = BorderStroke(1.dp, Color(0xFF2D2254))
        ) {
            if (state.history.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Try: “Myra main kahan hoon” • “Myra mujhe Lahore jana hai” • “Myra open WhatsApp” • “Myra stealth mode on”",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA78BFA),
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(state.history) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                color = if (entry.fromUser) Color(0xFF4C1D95) else Color(0xFF1E1938),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = entry.text,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (entry.fromUser) Color(0xFFEDE9FE) else Color(0xFFC4B5FD)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
