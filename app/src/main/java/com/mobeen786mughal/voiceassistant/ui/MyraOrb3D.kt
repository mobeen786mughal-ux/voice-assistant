package com.mobeen786mughal.voiceassistant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mobeen786mughal.voiceassistant.render.MyraGLView

@Composable
fun MyraOrb3D(
    isListening: Boolean,
    isProcessing: Boolean,
    isSpeaking: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 260.dp
) {
    Box(modifier = modifier.size(size)) {
        AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { ctx ->
                MyraGLView(ctx).apply {
                    setVisualState(isListening, isProcessing, isSpeaking)
                    onResumeView()
                }
            },
            update = { glView ->
                glView.setVisualState(isListening, isProcessing, isSpeaking)
            }
        )
    }
}
