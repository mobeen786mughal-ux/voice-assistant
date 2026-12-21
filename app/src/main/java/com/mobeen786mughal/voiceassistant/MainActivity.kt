package com.mobeen786mughal.voiceassistant

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.mobeen786mughal.voiceassistant.ui.AssistantViewModel
import com.mobeen786mughal.voiceassistant.ui.HomeScreen
import com.mobeen786mughal.voiceassistant.ui.SettingsScreen
import com.mobeen786mughal.voiceassistant.ui.theme.VoiceAssistantTheme

class MainActivity : ComponentActivity() {

    private val runtimePermissions = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.SEND_SMS,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CAMERA,
        Manifest.permission.POST_NOTIFICATIONS,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 101)
            } catch (_: Exception) {}
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionLauncher.launch(runtimePermissions)

        setContent {
            VoiceAssistantTheme {
                val navController = rememberNavController()
                val viewModel: AssistantViewModel = viewModel()
                val state by viewModel.uiState.collectAsState()

                LaunchedEffect(Unit) { viewModel.refreshEnvironmentStatus() }

                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        Scaffold(
                            topBar = {
                                TopAppBar(
                                    title = { Text("Myra") },
                                    actions = {
                                        IconButton(onClick = { navController.navigate("settings") }) {
                                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                                        }
                                    }
                                )
                            }
                        ) { padding ->
                            Box(Modifier.padding(padding)) {
                                HomeScreen(
                                    state = state,
                                    onMicClick = viewModel::startListening,
                                    onStopClick = viewModel::stopListening,
                                    onOpenSettings = { navController.navigate("settings") },
                                    onRefreshStatus = viewModel::refreshEnvironmentStatus,
                                    onToggleOverlay = {
                                        if (state.overlayEnabled) viewModel.stopOverlayService()
                                        else viewModel.launchOverlayService()
                                    },
                                    onToggleWakeWord = viewModel::toggleWakeWord,
                                    onToggleStealth = viewModel::toggleStealth
                                )
                            }
                        }
                    }

                    composable("settings") {
                        SettingsScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
