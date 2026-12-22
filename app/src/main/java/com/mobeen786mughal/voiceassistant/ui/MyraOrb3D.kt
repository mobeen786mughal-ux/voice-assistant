package com.mobeen786mughal.voiceassistant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.mobeen786mughal.voiceassistant.render.MyraGLView

@Composable
fun MyraOrb3D(
    isListening: Boolean,
    isProcessing: Boolean,
    isSpeaking: Boolean,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 390.dp
) {
    var glRef by remember { mutableStateOf<MyraGLView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            glRef?.onPauseView()
            glRef = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MyraGLView(ctx).apply {
                    setVisualState(isListening, isProcessing, isSpeaking)
                    onResumeView()
                    glRef = this
                }
            },
            update = { glView ->
                glView.setVisualState(isListening, isProcessing, isSpeaking)
            }
        )
    }
}
