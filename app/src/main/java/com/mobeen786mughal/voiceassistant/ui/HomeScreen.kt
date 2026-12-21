package com.mobeen786mughal.voiceassistant.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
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

    Column(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "MYRA • ${ProviderCatalog.displayName(state.selectedProvider)}",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                AssistChip(
                    onClick = onOpenSettings,
                    label = { Text(if (state.providerConfigured) "AI Ready" else "Set Key") }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Toggle row 1: Accessibility + Floating 3D Overlay
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Accessibility, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (state.accessibilityEnabled) "Control ON" else "Full Control", maxLines = 1)
            }
            FilledTonalButton(
                onClick = onToggleOverlay,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FlipToFront, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (state.overlayEnabled) "3D Floating ON" else "Float 3D Model", maxLines = 1)
            }
        }

        Spacer(Modifier.height(6.dp))

        // Toggle row 2: Wake Word "Myra" + Stealth Location Mode
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onToggleWakeWord,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (state.wakeWordActive)
                        MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Icon(Icons.Default.Hearing, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (state.wakeWordActive) "Wake 'Myra' ON" else "Wake Word 'Myra'", maxLines = 1)
            }
            FilledTonalButton(
                onClick = onToggleStealth,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (state.stealthMode)
                        MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (state.stealthMode) "Private/Stealth ON" else "Stealth Location", maxLines = 1)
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
                    size = 225.dp
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    text = when {
                        state.isListening -> "Listening... bolo"
                        state.isProcessing -> "Executing..."
                        state.wakeWordActive -> "Say 'Myra' + command (or tap 3D model)"
                        else -> "Tap 3D Myra & speak • Full Phone + Location Control"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )

                AnimatedVisibility(visible = state.partialText.isNotBlank()) {
                    Text(
                        text = "“${state.partialText}”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(8.dp))

                Button(
                    onClick = { if (state.isListening) onStopClick() else onMicClick() },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(if (state.isListening) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.isListening) "STOP" else "SPEAK TO MYRA", fontWeight = FontWeight.Bold)
                }
            }
        }

        // History
        Surface(
            modifier = Modifier.fillMaxWidth().height(150.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            if (state.history.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Try: “Myra main kahan hoon” • “Myra mujhe Lahore jana hai” • “Myra open WhatsApp” • “Myra stealth mode on”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(state.history) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                color = if (entry.fromUser) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = entry.text,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
