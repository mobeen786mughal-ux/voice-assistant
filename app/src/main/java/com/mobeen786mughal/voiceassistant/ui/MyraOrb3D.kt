package com.mobeen786mughal.voiceassistant.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import android.view.SurfaceView
import com.google.android.filament.Engine
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils

@Composable
fun MyraOrb3D(
    isListening: Boolean = false,
    isProcessing: Boolean = false,
    isSpeaking: Boolean = false,
    modifier: Modifier = Modifier
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val engine = remember { Engine.create() }
    DisposableEffect(Unit) {
        onDispose {
            try { engine.destroy() } catch (e: Exception) { }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { c ->
            SurfaceView(c).apply {
                val viewer = ModelViewer(this, engine)
                viewer.loadModelGlb(ctx.assets.open("myra.glb").readBytes())
                viewer.scene?.let { scene ->
                    val asset = viewer.asset
                    if (asset != null) {
                        val animator = asset.animator
                        if (animator.animationCount > 0) {
                            animator.applyAnimation(0, 0f)
                            animator.updateBoneMatrices()
                        }
                    }
                }
                viewer.view?.let { v ->
                    v.isPostProcessingEnabled = false
                }
            }
        }
    )
}
