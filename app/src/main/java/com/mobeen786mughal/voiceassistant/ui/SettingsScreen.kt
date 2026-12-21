package com.mobeen786mughal.voiceassistant.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mobeen786mughal.voiceassistant.brain.LlmResult
import com.mobeen786mughal.voiceassistant.brain.ProviderCatalog
import com.mobeen786mughal.voiceassistant.data.ApiKeyStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AssistantViewModel,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val store = viewModel.store

    var selectedProvider by remember { mutableStateOf(store.selectedProvider) }
    var keys by remember {
        mutableStateOf(
            ApiKeyStore.PROVIDER_LIST.associateWith { store.getApiKey(it) }
        )
    }
    var models by remember {
        mutableStateOf(
            ApiKeyStore.PROVIDER_LIST.associateWith { store.getModel(it) }
        )
    }
    var customModels by remember {
        mutableStateOf(
            ApiKeyStore.PROVIDER_LIST.associateWith { store.getModel(it) }
        )
    }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<LlmResult?>(null) }
    var savedBanner by remember { mutableStateOf(false) }

    val currentModels = ProviderCatalog.modelsByProvider[selectedProvider] ?: emptyList()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI Brain Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Active Provider", fontWeight = FontWeight.Bold)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ApiKeyStore.PROVIDER_LIST.take(2).forEach { p ->
                    FilterChip(
                        selected = selectedProvider == p,
                        onClick = {
                            selectedProvider = p
                            testResult = null
                        },
                        label = { Text(ProviderCatalog.displayName(p)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ApiKeyStore.PROVIDER_LIST.drop(2).forEach { p ->
                    FilterChip(
                        selected = selectedProvider == p,
                        onClick = {
                            selectedProvider = p
                            testResult = null
                        },
                        label = { Text(ProviderCatalog.displayName(p)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = ProviderCatalog.displayName(selectedProvider),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = keys[selectedProvider].orEmpty(),
                        onValueChange = { newVal ->
                            keys = keys + (selectedProvider to newVal)
                            testResult = null
                        },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle key visibility"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Model", style = MaterialTheme.typography.labelLarge)
                    var expanded by remember { mutableStateOf(false) }

                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = !expanded }
                    ) {
                        OutlinedTextField(
                            value = models[selectedProvider].orEmpty(),
                            onValueChange = {
                                models = models + (selectedProvider to it)
                                customModels = customModels + (selectedProvider to it)
                            },
                            readOnly = false,
                            singleLine = true,
                            label = { Text("Model ID (select or type)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            currentModels.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m) },
                                    onClick = {
                                        models = models + (selectedProvider to m)
                                        expanded = false
                                        testResult = null
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                testing = true
                                testResult = null
                                val key = keys[selectedProvider].orEmpty()
                                val model = models[selectedProvider].orEmpty()
                                scope.launch {
                                    testResult = viewModel.testProvider(selectedProvider, key, model)
                                    testing = false
                                }
                            },
                            enabled = !testing && keys[selectedProvider].orEmpty().isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (testing) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Test")
                            }
                        }

                        Button(
                            onClick = {
                                ApiKeyStore.PROVIDER_LIST.forEach { p ->
                                    store.setApiKey(p, keys[p].orEmpty())
                                    store.setModel(p, models[p].orEmpty())
                                }
                                store.selectedProvider = selectedProvider
                                viewModel.refreshEnvironmentStatus()
                                savedBanner = true
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save & Activate")
                        }
                    }

                    testResult?.let { res ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (res.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = null,
                                tint = if (res.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = if (res.success) "Connected: ${res.text?.take(80)}" else "Failed: ${res.error}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            // Voice & Behavior settings
            Text("Voice & Behavior", fontWeight = FontWeight.Bold)

            var locale by remember { mutableStateOf(store.speechLocale) }
            var autoSpeak by remember { mutableStateOf(store.autoSpeak) }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Auto TTS Speak", modifier = Modifier.weight(1f))
                Switch(
                    checked = autoSpeak,
                    onCheckedChange = {
                        autoSpeak = it
                        store.autoSpeak = it
                    }
                )
            }

            OutlinedTextField(
                value = locale,
                onValueChange = {
                    locale = it
                    viewModel.updateSpeechLocale(it)
                },
                label = { Text("Speech Locale (en-IN, ur-PK, hi-IN)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (savedBanner) {
                Text(
                    "Settings saved. Active provider: ${ProviderCatalog.displayName(selectedProvider)}",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            Text(
                "🔐 API keys Android Keystore (AES-256-GCM) se encrypt hokar sirf is device pe save hoti hain.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
