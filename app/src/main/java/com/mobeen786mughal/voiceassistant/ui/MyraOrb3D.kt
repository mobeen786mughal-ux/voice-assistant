package com.mobeen786mughal.voiceassistant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sceneview.Scene
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelLoader

@Composable
fun MyraOrb3D(
    isListening: Boolean,
    isProcessing: Boolean,
    isSpeaking: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 370.dp
) {
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)

    // myra.glb assets se load hoga - color + Idle animation ke saath
    val modelNode = ModelNode(
        modelInstance = modelLoader.createModelInstance("myra.glb"),
        autoplayAnimation = true,
        scaleToUnits = 1.8f
    ).apply {
        position.y = -0.9f
    }

    Box(modifier = modifier.size(size)) {
        Scene(
            modifier = Modifier.matchParentSize(),
            engine = engine,
            modelLoader = modelLoader,
            childNodes = listOf(modelNode),
            backgroundColor = android.graphics.Color.TRANSPARENT,
            onFrame = {
                // Idle animation khud chalegi - T-pose khatam
            }
        )
    }
}
