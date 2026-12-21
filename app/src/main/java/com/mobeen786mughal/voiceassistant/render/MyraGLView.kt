package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sin

class MyraGLView(context: Context) : GLSurfaceView(context) {

    private val renderer = MyraGLRenderer()
    private val loader = Executors.newSingleThreadExecutor()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        loadModelAsync(context.applicationContext)
    }

    private fun loadModelAsync(ctx: Context) {
        loader.execute {
            val model = MyraModelLoader.loadFromAssets(ctx)
            renderer.setModel(model)
        }
    }

    fun setVisualState(listening: Boolean, processing: Boolean, speaking: Boolean) {
        renderer.listening = listening
        renderer.processing = processing
        renderer.speaking = speaking
    }

    fun onResumeView() { onResume() }
    fun onPauseView() { onPause() }

    override fun onDetachedFromWindow() {
        loader.shutdownNow()
        super.onDetachedFromWindow()
    }

    private class MyraGLRenderer : Renderer {

        @Volatile var listening = false
        @Volatile var processing = false
        @Volatile var speaking = false

        @Volatile private var pendingModel: GlbModel? = null

        private var program = 0
        private var uMvp = 0
        private var uModel = 0
        private var uTexture = 0
        private var uHasTexture = 0
        private var uBaseColor = 0
        private var uMode = 0
        private var uTime = 0
        private var dummyTex = 0

        private val projection = FloatArray(16)
        private val viewM = FloatArray(16)
        private val modelM = FloatArray(16)
        private val mvp = FloatArray(16)

        private val gpuPrimitives = ArrayList<GpuPrimitive>()
        private var startNanos = System.nanoTime()
        private var surfaceW = 1
        private var surfaceH = 1

        private data class GpuPrimitive(
            val vboPos: Int,
            val vboNorm: Int,
            val vboUv: Int,
            val hasUv: Boolean,
            val ibo: Int,
            val indexCount: Int,
            val texId: Int,
            val baseColor: FloatArray
        )

        fun setModel(model: GlbModel) {
            pendingModel = model
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            startNanos = System.nanoTime()
            setupShader()
            createDummyTexture()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceW = width.coerceAtLeast(1)
            surfaceH = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, surfaceW, surfaceH)
            val aspect = surfaceW.toFloat() / surfaceH.toFloat()
            Matrix.perspectiveM(projection, 0, 34f, aspect, 0.1f, 100f)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            if (gpuPrimitives.isEmpty()) {
                val m = pendingModel
                if (m != null) {
                    uploadModel(m)
                    pendingModel = null
                }
            }
            if (gpuPrimitives.isEmpty()) return

            val timeSec = (System.nanoTime() - startNanos) / 1_000_000_000f
            val pulse = when {
                listening -> 1.06f + 0.04f * sin(timeSec * 6f)
                processing -> 1.03f + 0.03f * sin(timeSec * 9f)
                speaking -> 1.05f + 0.04f * sin(timeSec * 11f)
                else -> 1.0f + 0.02f * sin(timeSec * 2.2f)
            }
            val rotSpeed = when {
                processing -> 85f
                listening -> 42f
                speaking -> 60f
                else -> 22f
            }

            Matrix.setLookAtM(viewM, 0, 0f, 0f, 4.1f, 0f, 0f, 0f, 0f, 1f, 0f)
            Matrix.setIdentityM(modelM, 0)
            val bob = 0.06f * sin(timeSec * 1.8f)
            Matrix.translateM(modelM, 0, 0f, bob, 0f)
            Matrix.rotateM(modelM, 0, -5f + 3f * sin(timeSec * 0.9f), 1f, 0f, 0f)
            Matrix.rotateM(modelM, 0, (timeSec * rotSpeed) % 360f, 0f, 1f, 0f)
            Matrix.scaleM(modelM, 0, pulse, pulse, pulse)

            Matrix.multiplyMM(mvp, 0, viewM, 0, modelM, 0)
            Matrix.multiplyMM(mvp, 0, projection, 0, mvp, 0)

            val mode = when {
                listening -> 1
                processing -> 2
                speaking -> 3
                else -> 0
            }

            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
            GLES30.glUniform1i(uMode, mode)
            GLES30.glUniform1f(uTime, timeSec)

            for (p in gpuPrimitives) {
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboPos)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboNorm)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 0, 0)

                if (p.hasUv) {
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboUv)
                    GLES30.glEnableVertexAttribArray(2)
                    GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 0, 0)
                } else {
                    GLES30.glDisableVertexAttribArray(2)
                }

                GLES30.glUniform4fv(uBaseColor, 1, p.baseColor, 0)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                if (p.texId != 0) {
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, p.texId)
                    GLES30.glUniform1i(uHasTexture, 1)
                } else {
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dummyTex)
                    GLES30.glUniform1i(uHasTexture, 0)
                }
                GLES30.glUniform1i(uTexture, 0)

                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, p.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }

            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glDisableVertexAttribArray(2)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        }

        private fun uploadModel(model: GlbModel) {
            for (prim in model.primitives) {
                val posBuf = toFloatBuffer(prim.positions)
                val normBuf = toFloatBuffer(prim.normals)
                val idxBuf = toIntBuffer(prim.indices)

                val vbos = IntArray(3)
                GLES30.glGenBuffers(3, vbos, 0)
                val vboPos = vbos[0]
                val vboNorm = vbos[1]
                var vboUv = 0

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboPos)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, prim.positions.size * 4, posBuf, GLES30.GL_STATIC_DRAW)

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboNorm)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, prim.normals.size * 4, normBuf, GLES30.GL_STATIC_DRAW)

                val hasUv: Boolean
                if (prim.texCoords != null && prim.texCoords.isNotEmpty()) {
                    val uvBuf = toFloatBuffer(prim.texCoords)
                    vboUv = vbos[2]
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboUv)
                    GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, prim.texCoords.size * 4, uvBuf, GLES30.GL_STATIC_DRAW)
                    hasUv = true
                } else {
                    hasUv = false
                }

                val iboArr = IntArray(1)
                GLES30.glGenBuffers(1, iboArr, 0)
                val ibo = iboArr[0]
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
                GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, prim.indices.size * 4, idxBuf, GLES30.GL_STATIC_DRAW)

                var texId = 0
                val bmp = prim.bitmap
                if (bmp != null) {
                    val texArr = IntArray(1)
                    GLES30.glGenTextures(1, texArr, 0)
                    texId = texArr[0]
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                    try {
                        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                    } catch (_: Throwable) {}
                    try { bmp.recycle() } catch (_: Throwable) {}
                }

                gpuPrimitives.add(
                    GpuPrimitive(
                        vboPos = vboPos,
                        vboNorm = vboNorm,
                        vboUv = vboUv,
                        hasUv = hasUv,
                        ibo = ibo,
                        indexCount = prim.indices.size,
                        texId = texId,
                        baseColor = prim.baseColor
                    )
                )
            }
        }

        private fun toFloatBuffer(arr: FloatArray): FloatBuffer {
            val b = ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            b.put(arr).position(0)
            return b
        }

        private fun toIntBuffer(arr: IntArray): IntBuffer {
            val b = ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
            b.put(arr).position(0)
            return b
        }

        private fun createDummyTexture() {
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            dummyTex = tex[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dummyTex)
            val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            pixel.put(0xFF.toByte()); pixel.put(0xFF.toByte()); pixel.put(0xFF.toByte()); pixel.put(0xFF.toByte())
            pixel.position(0)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixel)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        }

        private fun setupShader() {
            val vs = """
                #version 300 es
                layout(location = 0) in vec3 aPos;
                layout(location = 1) in vec3 aNormal;
                layout(location = 2) in vec2 aTexCoord;
                uniform mat4 uMvp;
                uniform mat4 uModel;
                out vec3 vNormal;
                out vec3 vPos;
                out vec2 vTexCoord;
                void main() {
                    vPos = aPos;
                    vNormal = mat3(uModel) * aNormal;
                    vTexCoord = aTexCoord;
                    gl_Position = uMvp * vec4(aPos, 1.0);
                }
            """.trimIndent()

            val fs = """
                #version 300 es
                precision mediump float;
                in vec3 vNormal;
                in vec3 vPos;
                in vec2 vTexCoord;
                uniform sampler2D uTexture;
                uniform int uHasTexture;
                uniform vec4 uBaseColor;
                uniform int uMode;
                uniform float uTime;
                out vec4 outColor;
                void main() {
                    vec3 n = normalize(vNormal);
                    vec3 lightDir = normalize(vec3(0.4, 0.7, 1.0));
                    vec3 lightDir2 = normalize(vec3(-0.6, -0.2, 0.5));
                    float diff = max(dot(n, lightDir), 0.0);
                    float diff2 = max(dot(n, lightDir2), 0.0) * 0.4;
                    float rim = pow(1.0 - abs(n.z), 2.0);
                    vec3 baseCol;
                    float alpha = uBaseColor.a;
                    if (uHasTexture == 1) {
                        vec4 tex = texture(uTexture, vTexCoord);
                        baseCol = tex.rgb * uBaseColor.rgb;
                        alpha *= tex.a;
                    } else {
                        baseCol = mix(vec3(0.56, 0.36, 0.98), vec3(0.22, 0.74, 0.97), 0.5 + 0.5 * n.y);
                    }
                    vec3 modeTint = vec3(0.0);
                    if (uMode == 1) modeTint = vec3(0.2, 0.8, 1.0);
                    else if (uMode == 2) modeTint = vec3(0.95, 0.65, 1.0);
                    else if (uMode == 3) modeTint = vec3(0.7, 0.45, 1.0);
                    vec3 color = baseCol * (0.55 + 0.45 * diff + diff2);
                    color += vec3(0.65, 0.45, 1.0) * rim * 0.55;
                    color += modeTint * 0.25;
                    outColor = vec4(color, clamp(alpha, 0.0, 1.0));
                }
            """.trimIndent()

            val vShader = compile(GLES30.GL_VERTEX_SHADER, vs)
            val fShader = compile(GLES30.GL_FRAGMENT_SHADER, fs)
            program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vShader)
            GLES30.glAttachShader(program, fShader)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(vShader)
            GLES30.glDeleteShader(fShader)

            uMvp = GLES30.glGetUniformLocation(program, "uMvp")
            uModel = GLES30.glGetUniformLocation(program, "uModel")
            uTexture = GLES30.glGetUniformLocation(program, "uTexture")
            uHasTexture = GLES30.glGetUniformLocation(program, "uHasTexture")
            uBaseColor = GLES30.glGetUniformLocation(program, "uBaseColor")
            uMode = GLES30.glGetUniformLocation(program, "uMode")
            uTime = GLES30.glGetUniformLocation(program, "uTime")
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            return s
        }
    }
}
