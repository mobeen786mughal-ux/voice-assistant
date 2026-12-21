package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MyraGLView(context: Context) : GLSurfaceView(context) {

    private val renderer = MyraGLRenderer()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        loadModelAsync(context)
    }

    private fun loadModelAsync(context: Context) {
        val appCtx = context.applicationContext
        Executors.newSingleThreadExecutor().execute {
            val mesh = MyraModelLoader.loadFromAssets(appCtx)
            renderer.setMesh(mesh)
        }
    }

    fun setVisualState(listening: Boolean, processing: Boolean, speaking: Boolean) {
        renderer.listening = listening
        renderer.processing = processing
        renderer.speaking = speaking
    }

    class MyraGLRenderer : Renderer {
        @Volatile var listening = false
        @Volatile var processing = false
        @Volatile var speaking = false

        @Volatile private var pendingMesh: MyraMesh? = null
        @Volatile private var meshReady = false

        private var vboVerts = 0
        private var vboNorms = 0
        private var ibo = 0
        private var indexCount = 0

        private var program = 0
        private var uMvp = 0
        private var uTime = 0
        private var uPulse = 0
        private var uStateColor = 0
        private var uMode = 0

        private val projection = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val modelMatrix = FloatArray(16)
        private val mvp = FloatArray(16)

        private var startTime = System.currentTimeMillis()

        fun setMesh(mesh: MyraMesh) {
            pendingMesh = mesh
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            startTime = System.currentTimeMillis()
            setupShader()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES30.glViewport(0, 0, width, height)
            val ratio = width.toFloat() / height.coerceAtLeast(1).toFloat()
            Matrix.perspectiveM(projection, 0, 40f, ratio, 0.1f, 100f)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            val mesh = pendingMesh
            if (mesh != null && !meshReady) {
                uploadMesh(mesh)
                pendingMesh = null
                meshReady = true
            }
            if (!meshReady) return

            val timeSec = (System.currentTimeMillis() - startTime) / 1000f

            val pulse = when {
                listening -> 1.06f + 0.04f * kotlin.math.sin(timeSec * 6f)
                processing -> 1.03f + 0.03f * kotlin.math.sin(timeSec * 9f)
                speaking -> 1.04f + 0.05f * kotlin.math.sin(timeSec * 12f)
                else -> 1.0f + 0.02f * kotlin.math.sin(timeSec * 2.2f)
            }

            Matrix.setLookAtM(viewMatrix, 0, 0f, 0f, 4.6f, 0f, 0f, 0f, 0f, 1f, 0f)
            Matrix.setIdentityM(modelMatrix, 0)

            // Breathe / Scale pulse
            Matrix.scaleM(modelMatrix, 0, pulse, pulse, pulse)

            // Idle tilt + continuous rotation
            Matrix.rotateM(modelMatrix, 0, -8f + 4f * kotlin.math.sin(timeSec * 0.9f), 1f, 0f, 0f)
            val rotSpeed = when {
                processing -> 95f
                listening -> 48f
                speaking -> 68f
                else -> 22f
            }
            Matrix.rotateM(modelMatrix, 0, (timeSec * rotSpeed) % 360f, 0f, 1f, 0f)

            Matrix.multiplyMM(mvp, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvp, 0, projection, 0, mvp, 0)

            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniform1f(uTime, timeSec)
            GLES30.glUniform1f(uPulse, pulse)
            GLES30.glUniform1i(uMode, when {
                listening -> 1
                processing -> 2
                speaking -> 3
                else -> 0
            })

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboVerts)
            val posLoc = GLES30.glGetAttribLocation(program, "aPos")
            GLES30.glEnableVertexAttribArray(posLoc)
            GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, 0, 0)

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboNorms)
            val normLoc = GLES30.glGetAttribLocation(program, "aNorm")
            GLES30.glEnableVertexAttribArray(normLoc)
            GLES30.glVertexAttribPointer(normLoc, 3, GLES30.GL_FLOAT, false, 0, 0)

            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)

            GLES30.glDisableVertexAttribArray(posLoc)
            GLES30.glDisableVertexAttribArray(normLoc)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        }

        private fun uploadMesh(mesh: MyraMesh) {
            val vBuf = FloatBuffer.allocate(mesh.vertices.size)
            vBuf.put(mesh.vertices).position(0)
            val nBuf = FloatBuffer.allocate(mesh.normals.size)
            nBuf.put(mesh.normals).position(0)
            val iBuf = IntBuffer.allocate(mesh.indices.size)
            iBuf.put(mesh.indices).position(0)

            val vao = IntArray(1)
            GLES30.glGenVertexArrays(1, vao, 0)
            GLES30.glBindVertexArray(vao[0])

            val buffers = IntArray(2)
            GLES30.glGenBuffers(2, buffers, 0)
            vboVerts = buffers[0]
            vboNorms = buffers[1]

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboVerts)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                mesh.vertices.size * 4,
                vBuf,
                GLES30.GL_STATIC_DRAW
            )

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboNorms)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                mesh.normals.size * 4,
                nBuf,
                GLES30.GL_STATIC_DRAW
            )

            GLES30.glGenBuffers(1, buffers, 0)
            ibo = buffers[0]
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
            GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER,
                mesh.indices.size * 4,
                iBuf,
                GLES30.GL_STATIC_DRAW
            )
            indexCount = mesh.indices.size

            GLES30.glBindVertexArray(0)
        }

        private fun setupShader() {
            val vs = """
                #version 300 es
                layout(location = 0) in vec3 aPos;
                layout(location = 1) in vec3 aNorm;
                uniform mat4 uMvp;
                out vec3 vNorm;
                out vec3 vPos;
                void main() {
                    vPos = aPos;
                    vNorm = aNorm;
                    gl_Position = uMvp * vec4(aPos, 1.0);
                }
            """.trimIndent()

            val fs = """
                #version 300 es
                precision mediump float;
                in vec3 vNorm;
                in vec3 vPos;
                uniform float uTime;
                uniform float uPulse;
                uniform int uMode;
                out vec4 outColor;
                void main() {
                    vec3 n = normalize(vNorm);
                    vec3 lightDir = normalize(vec3(0.5, 0.8, 1.0));
                    float diff = max(dot(n, lightDir), 0.0);
                    float rim = pow(1.0 - abs(n.z), 2.2);
                    float wave = 0.5 + 0.5 * sin(vPos.y * 7.0 - uTime * 5.0);

                    vec3 baseA = vec3(0.56, 0.36, 0.98); // Myra Purple #8B5CF6
                    vec3 baseB = vec3(0.22, 0.74, 0.97); // Cosmic Cyan #38BDF8
                    vec3 modeTint = baseA;

                    if (uMode == 1) modeTint = vec3(0.25, 0.80, 1.0);
                    if (uMode == 2) modeTint = vec3(0.95, 0.65, 1.0);
                    if (uMode == 3) modeTint = vec3(0.70, 0.45, 1.0);

                    vec3 color = mix(baseA, baseB, 0.35 + 0.35 * n.y + 0.15 * wave);
                    color = mix(color, modeTint, 0.55);
                    color += vec3(0.9, 0.95, 1.0) * diff * 0.42;
                    color += vec3(0.75, 0.45, 1.0) * rim * 0.85 * uPulse;

                    float alpha = 0.96;
                    outColor = vec4(color, alpha);
                }
            """.trimIndent()

            val vShader = compile(GLES30.GL_VERTEX_SHADER, vs)
            val fShader = compile(GLES30.GL_FRAGMENT_SHADER, fs)

            program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vShader)
            GLES30.glAttachShader(program, fShader)

            // Bind attribute locations explicitly before link
            GLES30.glBindAttribLocation(program, 0, "aPos")
            GLES30.glBindAttribLocation(program, 1, "aNorm")
            GLES30.glLinkProgram(program)

            uMvp = GLES30.glGetUniformLocation(program, "uMvp")
            uTime = GLES30.glGetUniformLocation(program, "uTime")
            uPulse = GLES30.glGetUniformLocation(program, "uPulse")
            uMode = GLES30.glGetUniformLocation(program, "uMode")

            GLES30.glDeleteShader(vShader)
            GLES30.glDeleteShader(fShader)
        }

        private fun compile(type: Int, src: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, src)
            GLES30.glCompileShader(shader)
            return shader
        }
    }
}
