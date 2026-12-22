package com.mobeen786mughal.voiceassistant.ui
import android.view.Choreographer
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.Engine
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.View
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.KtxLoader
import com.google.android.filament.utils.ModelViewer
import java.nio.ByteBuffer

@Composable
fun MyraOrb3D(
    isListening: Boolean = false,
    isProcessing: Boolean = false,
    isSpeaking: Boolean = false,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val viewer = remember { ModelViewer() }
    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                SurfaceView(c).apply {
                    viewer.engine
                    val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
                    helper.attachTo(this)
                    viewer.scene
                    viewer.view
                    val modelBuffer = c.assets.open("myra.glb").readBytes()
                    val buffer = ByteBuffer.allocateDirect(modelBuffer.size)
                    buffer.put(modelBuffer)
                    buffer.rewind()
                    viewer.loadModelGlb(buffer)
                    viewer.transformToUnitCube()
                    // Idle animation auto-play - Viewer jaisa
                    viewer.animator?.apply {
                        if (animationCount > 0) {
                            applyAnimation(0, 0f)
                            playAnimation(0)
                        }
                    }
                    viewer.renderer?.beginFrame(viewer.swapChain, 0)
                }
            }
        )
        DisposableEffect(Unit) {
            onDispose { try { viewer.destroy() } catch (e: Exception) {} }
        }
    }
}
