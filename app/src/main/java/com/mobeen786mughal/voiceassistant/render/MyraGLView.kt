package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.filament.*
import com.google.android.filament.gltfio.*
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.sin

class MyraGLView(context: Context) : FrameLayout(context) {

    private val textureView = TextureView(context).apply {
        isOpaque = false
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }
    private val fallbackView = TextView(context).apply {
        text = "Myra"
        setTextColor(Color.WHITE)
        textSize = 18f
        gravity = android.view.Gravity.CENTER
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        visibility = GONE
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val loaderExecutor = Executors.newSingleThreadExecutor()

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var nativeSurface: Surface? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var asset: FilamentAsset? = null
    private var indirectLight: IndirectLight? = null

    private var modelCenterX = 0f
    private var modelCenterY = 0f
    private var modelCenterZ = 0f
    private var modelScale = 1f

    private var animTime = 0f
    private var lastFrameNanos = 0L
    private var frameCallbackActive = false
    private var surfaceW = 1
    private var surfaceH = 1

    @Volatile private var listening = false
    @Volatile private var processing = false
    @Volatile private var speaking = false
    @Volatile private var modelLoaded = false
    @Volatile private var attached = false
    @Volatile private var destroyed = false
    @Volatile private var filamentFailed = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (destroyed || !attached) return
            val now = System.nanoTime()
            if (lastFrameNanos == 0L) lastFrameNanos = now
            val dt = ((now - lastFrameNanos).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
            lastFrameNanos = now
            animTime += dt
            drawFrame(frameTimeNanos)
            if (!destroyed && attached) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                frameCallbackActive = false
            }
        }
    }

    init {
        addView(textureView)
        addView(fallbackView)
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                surfaceW = max(width, 1)
                surfaceH = max(height, 1)
                if (!filamentFailed) initEngine(surface)
            }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                surfaceW = max(width, 1)
                surfaceH = max(height, 1)
                if (!filamentFailed) updateCameraProjection()
            }
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                releaseEngine()
                return true
            }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }

    fun setVisualState(isListening: Boolean, isProcessing: Boolean, isSpeaking: Boolean) {
        listening = isListening
        processing = isProcessing
        speaking = isSpeaking
    }

    fun onResumeView() {
        attached = true
        if (!frameCallbackActive && !destroyed && !filamentFailed) {
            frameCallbackActive = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    fun onPauseView() {
        attached = false
        frameCallbackActive = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun initEngine(surfaceTexture: SurfaceTexture) {
        try {
            Filament.init()
            System.loadLibrary("gltfio-jni")
        } catch (e: Throwable) {
            filamentFailed = true
            showFallback()
            return
        }

        val eng = try { Engine.create() } catch (e: Throwable) { null }
        if (eng == null) {
            filamentFailed = true
            showFallback()
            return
        }
        engine = eng

        val rend = try { eng.createRenderer() } catch (e: Throwable) { null } ?: run {
            filamentFailed = true; showFallback(); return
        }
        renderer = rend

        val sc = eng.createScene()
        scene = sc

        val v = eng.createView()
        view = v
        v.scene = sc
        v.isPostProcessingEnabled = false

        val co = Renderer.ClearOptions()
        co.clear = true
        co.clearColor = floatArrayOf(0f, 0f, 0f, 0f)
        rend.setClearOptions(co)

        val entityManager = eng.entityManager
        val camEntity = entityManager.create()
        val cam = eng.createCamera(camEntity)
        camera = cam
        v.camera = cam

        try {
            val sh = floatArrayOf(0.65f, 0.55f, 0.95f)
            val ibl = IndirectLight.Builder()
                .irradiance(1, sh)
                .intensity(55000f)
                .build(eng)
            indirectLight = ibl
            sc.indirectLight = ibl
        } catch (_: Throwable) {}

        try {
            val s = Surface(surfaceTexture)
            nativeSurface = s
            val swap = eng.createSwapChain(s)
            swapChain = swap
        } catch (e: Throwable) {
            filamentFailed = true
            showFallback()
            return
        }

        updateCameraProjection()
        attached = true

        val provider = try { UbershaderProvider(eng) } catch (e: Throwable) { null }
        if (provider == null) {
            filamentFailed = true
            showFallback()
            return
        }
        val al = AssetLoader(eng, provider, entityManager)
        assetLoader = al
        resourceLoader = ResourceLoader(eng)

        if (!frameCallbackActive) {
            frameCallbackActive = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }

        loadGlbModel(eng, al)
    }

    private fun showFallback() {
        mainHandler.post {
            textureView.visibility = GONE
            fallbackView.visibility = VISIBLE
        }
    }

    private fun updateCameraProjection() {
        val cam = camera ?: return
        val aspect = surfaceW.toFloat() / surfaceH.toFloat()
        cam.setProjection(34.0, aspect.toDouble(), 0.1, 100.0, Camera.Fov.VERTICAL)
        cam.lookAt(0.0, 0.12, 4.2, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
    }

    private fun loadGlbModel(eng: Engine, al: AssetLoader) {
        loaderExecutor.execute {
            try {
                val names = context.assets.list("")?.toList().orEmpty()
                val target = when {
                    "myra.glb" in names -> "myra.glb"
                    else -> names.firstOrNull { it.endsWith(".glb", true) }
                } ?: return@execute

                val bytes = context.assets.open(target).use { it.readBytes() }
                val direct = ByteBuffer.allocateDirect(bytes.size)
                direct.put(bytes)
                direct.rewind()

                mainHandler.post {
                    if (destroyed || filamentFailed) return@post
                    try {
                        val loaded: FilamentAsset = al.createAsset(direct) ?: return@post
                        resourceLoader?.loadResources(loaded)

                        val bb = loaded.boundingBox
                        val cx = bb.center[0]
                        val cy = bb.center[1]
                        val cz = bb.center[2]
                        val hx = bb.halfExtent[0]
                        val hy = bb.halfExtent[1]
                        val hz = bb.halfExtent[2]
                        val maxHalf = max(hx, max(hy, hz)).coerceAtLeast(0.01f)
                        val scale = 0.92f / maxHalf

                        modelCenterX = cx
                        modelCenterY = cy
                        modelCenterZ = cz
                        modelScale = scale

                        scene?.addEntities(loaded.entities)
                        asset = loaded
                        modelLoaded = true
                    } catch (_: Throwable) {
                        modelLoaded = false
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    private fun drawFrame(frameTimeNanos: Long) {
        val rend = renderer ?: return
        val swap = swapChain ?: return
        val v = view ?: return

        val currentAsset: FilamentAsset? = asset
        if (modelLoaded && currentAsset != null) {
            val pulse = when {
                listening -> 1.06f + 0.04f * sin(animTime * 6f)
                processing -> 1.03f + 0.03f * sin(animTime * 9f)
                speaking -> 1.05f + 0.04f * sin(animTime * 11f)
                else -> 1.0f + 0.015f * sin(animTime * 2.0f)
            }
            val rotSpeed = when {
                processing -> 85f
                listening -> 42f
                speaking -> 62f
                else -> 20f
            }

            val rotM = FloatArray(16)
            val transM = FloatArray(16)
            val scaleM = FloatArray(16)
            val tmpM = FloatArray(16)
            val modelM = FloatArray(16)

            Matrix.setIdentityM(rotM, 0)
            Matrix.rotateM(rotM, 0, (animTime * rotSpeed) % 360f, 0f, 1f, 0f)
            Matrix.rotateM(rotM, 0, -4f + 2f * sin(animTime * 0.9f), 1f, 0f, 0f)

            Matrix.setIdentityM(transM, 0)
            Matrix.translateM(transM, 0, -modelCenterX, -modelCenterY, -modelCenterZ)

            val s = modelScale * pulse
            Matrix.setIdentityM(scaleM, 0)
            Matrix.scaleM(scaleM, 0, s, s, s)

            Matrix.multiplyMM(tmpM, 0, transM, 0, scaleM, 0)
            Matrix.multiplyMM(modelM, 0, rotM, 0, tmpM, 0)

            try {
                val tm = engine?.transformManager
                if (tm != null) {
                    val inst = tm.getInstance(currentAsset.root)
                    if (inst != 0) tm.setTransform(inst, modelM)
                }
            } catch (_: Throwable) {}
        }

        try {
            if (rend.beginFrame(swap, frameTimeNanos)) {
                rend.render(v)
                rend.endFrame()
            }
        } catch (_: Throwable) {}
    }

    private fun releaseEngine() {
        attached = false
        frameCallbackActive = false
        try { Choreographer.getInstance().removeFrameCallback(frameCallback) } catch (_: Throwable) {}
        try { asset?.let { assetLoader?.destroyAsset(it) } } catch (_: Throwable) {}
        asset = null
        modelLoaded = false
        try { indirectLight?.let { engine?.destroyIndirectLight(it) } } catch (_: Throwable) {}
        indirectLight = null
        try { swapChain?.let { engine?.destroySwapChain(it) } } catch (_: Throwable) {}
        swapChain = null
        try { nativeSurface?.release() } catch (_: Throwable) {}
        nativeSurface = null
        try { renderer?.let { engine?.destroyRenderer(it) } } catch (_: Throwable) {}
        renderer = null
        try { view?.let { engine?.destroyView(it) } } catch (_: Throwable) {}
        view = null
        try { scene?.let { engine?.destroyScene(it) } } catch (_: Throwable) {}
        scene = null
        try { engine?.destroy() } catch (_: Throwable) {}
        engine = null
    }

    override fun onDetachedFromWindow() {
        destroyed = true
        releaseEngine()
        loaderExecutor.shutdownNow()
        super.onDetachedFromWindow()
    }
}
