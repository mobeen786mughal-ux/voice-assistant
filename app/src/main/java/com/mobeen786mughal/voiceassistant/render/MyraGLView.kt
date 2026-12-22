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
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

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
            try {
                val model = MyraModelLoader.loadFromAssets(ctx)
                renderer.setModel(model)
            } catch (_: Throwable) {
                val fallback = MyraModelLoader.generateSphereModel()
                renderer.setModel(fallback)
            }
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
        private var loadedModel: GlbModel? = null

        private var program = 0
        private var uMvp = 0
        private var uModel = 0
        private var uTexture = 0
        private var uHasTexture = 0
        private var uBaseColor = 0
        private var dummyTex = 0

        private val projection = FloatArray(16)
        private val viewM = FloatArray(16)
        private val modelM = FloatArray(16)
        private val mvp = FloatArray(16)

        private val gpuPrimitives = ArrayList<GpuPrimitive>()
        private var startNanos = System.nanoTime()
        private var surfaceW = 1
        private var surfaceH = 1

        private var centerX = 0f
        private var centerY = 0f
        private var centerZ = 0f
        private var modelScale = 1f
        private var skinningValid = false

        private var curT: Array<FloatArray> = emptyArray()
        private var curR: Array<FloatArray> = emptyArray()
        private var curS: Array<FloatArray> = emptyArray()
        private var localMats: Array<FloatArray> = emptyArray()
        private var globalMats: Array<FloatArray> = emptyArray()
        private var jointMats: Array<FloatArray> = emptyArray()

        private var lastSkinNanos = 0L

        private data class GpuPrimitive(
            val primitiveIndex: Int,
            val vboPos: Int,
            val vboNorm: Int,
            val vboUv: Int,
            val hasUv: Boolean,
            val ibo: Int,
            val indexCount: Int,
            val texId: Int,
            val baseColor: FloatArray,
            val isSkinned: Boolean,
            val skinIndex: Int,
            val vertexCount: Int,
            val posWork: FloatArray,
            val normWork: FloatArray,
            val posBufWork: FloatBuffer,
            val normBufWork: FloatBuffer
        )

        fun setModel(model: GlbModel) {
            pendingModel = model
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            startNanos = System.nanoTime()
            setupShader()
            createDummyTexture()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceW = width.coerceAtLeast(1)
            surfaceH = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, surfaceW, surfaceH)
            val aspect = surfaceW.toFloat() / surfaceH.toFloat()
            Matrix.perspectiveM(projection, 0, 40f, aspect, 0.1f, 100f)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            if (gpuPrimitives.isEmpty()) {
                val m = pendingModel
                if (m != null) {
                    uploadModel(m)
                    pendingModel = null
                    if (skinningValid) {
                        skinAllPrimitives(m)
                    }
                }
            }
            val model = loadedModel ?: return
            if (gpuPrimitives.isEmpty()) return

            val now = System.nanoTime()
            val timeSec = (now - startNanos) / 1_000_000_000f
            val anim = chooseAnimation(model)

            if (anim != null && skinningValid && now - lastSkinNanos >= 30_000_000L) {
                lastSkinNanos = now
                evaluateAnimation(model, anim, timeSec)
                skinAllPrimitives(model)
            }

            Matrix.setLookAtM(viewM, 0, 0f, 0f, 2.55f, 0f, 0f, 0f, 0f, 1f, 0f)
            Matrix.setIdentityM(modelM, 0)
            val bob = if (anim == null || !skinningValid) 0.012f * sin(timeSec * 1.4f) else 0f
            Matrix.translateM(modelM, 0, 0f, bob, 0f)
            Matrix.scaleM(modelM, 0, modelScale, modelScale, modelScale)
            Matrix.translateM(modelM, 0, -centerX, -centerY, -centerZ)

            Matrix.multiplyMM(mvp, 0, viewM, 0, modelM, 0)
            Matrix.multiplyMM(mvp, 0, projection, 0, mvp, 0)

            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)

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
                if (p.texId != 0 && p.hasUv) {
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

        private fun chooseAnimation(model: GlbModel): GlbAnimation? {
            if (model.animations.isEmpty()) return null
            return model.animations.firstOrNull {
                val n = it.name
                n.contains("idle") || n.contains("loop") || n.contains("wait") || n.contains("breath") || n.contains("stand")
            } ?: model.animations.first()
        }

        private fun uploadModel(model: GlbModel) {
            loadedModel = model
            skinningValid = false

            initAnimationRuntime(model)
            computeRestBounds(model)

            for ((primIndex, prim) in model.primitives.withIndex()) {
                val posBuf = toFloatBuffer(prim.positions)
                val normBuf = toFloatBuffer(prim.normals)
                val idxBuf = toIntBuffer(prim.indices)
                val isSkinned = skinningValid && prim.jointIndices != null && prim.weights != null &&
                    prim.skinIndex in model.skins.indices

                val vbos = IntArray(3)
                GLES30.glGenBuffers(3, vbos, 0)
                val vboPos = vbos[0]
                val vboNorm = vbos[1]
                var vboUv = 0

                val usage = if (isSkinned) GLES30.GL_DYNAMIC_DRAW else GLES30.GL_STATIC_DRAW
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboPos)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, prim.positions.size * 4, posBuf, usage)

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboNorm)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, prim.normals.size * 4, normBuf, usage)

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
                if (bmp != null && hasUv && !bmp.isRecycled) {
                    val texArr = IntArray(1)
                    GLES30.glGenTextures(1, texArr, 0)
                    val candidate = texArr[0]
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, candidate)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                    var ok = false
                    try {
                        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                        ok = true
                    } catch (_: Throwable) {
                        ok = false
                    }
                    if (ok) {
                        texId = candidate
                    } else {
                        GLES30.glDeleteTextures(1, texArr, 0)
                        texId = 0
                    }
                }

                // ===== FIX: BLACK MODEL FIX - Safe BaseColor =====
                // Agar baseColor 0,0,0 hai to texture * 0 = BLACK ho jata hai
                // Is liye usko WHITE kar do taake original texture color aaye
                val safeBaseColor: FloatArray = run {
                    val c = prim.baseColor
                    if (c.size < 4 || (c[0] < 0.01f && c[1] < 0.01f && c[2] < 0.01f)) {
                        floatArrayOf(1f, 1f, 1f, 1f)
                    } else {
                        floatArrayOf(c[0], c[1], c[2], if (c[3] <= 0.01f) 1f else c[3])
                    }
                }

                val vCount = prim.positions.size / 3
                val posWork = if (isSkinned) FloatArray(prim.positions.size) else FloatArray(0)
                val normWork = if (isSkinned) FloatArray(prim.normals.size) else FloatArray(0)
                val posBufWork = toFloatBuffer(FloatArray(if (isSkinned) prim.positions.size else 0))
                val normBufWork = toFloatBuffer(FloatArray(if (isSkinned) prim.normals.size else 0))

                gpuPrimitives.add(
                    GpuPrimitive(
                        primitiveIndex = primIndex,
                        vboPos = vboPos,
                        vboNorm = vboNorm,
                        vboUv = vboUv,
                        hasUv = hasUv,
                        ibo = ibo,
                        indexCount = prim.indices.size,
                        texId = texId,
                        baseColor = safeBaseColor,
                        isSkinned = isSkinned,
                        skinIndex = prim.skinIndex,
                        vertexCount = vCount,
                        posWork = posWork,
                        normWork = normWork,
                        posBufWork = posBufWork,
                        normBufWork = normBufWork
                    )
                )
            }
        }

        private fun initAnimationRuntime(model: GlbModel) {
            val n = model.nodes.size
            curT = Array(n) { model.nodes[it].baseTranslation.copyOf() }
            curR = Array(n) { model.nodes[it].baseRotation.copyOf() }
            curS = Array(n) { model.nodes[it].baseScale.copyOf() }
            localMats = Array(n) { FloatArray(16) }
            globalMats = Array(n) { FloatArray(16) }
            var maxJoints = 0
            for (s in model.skins) maxJoints = max(maxJoints, s.joints.size)
            jointMats = Array(maxJoints) { FloatArray(16) }
            computeLocalAndGlobal(model, emptySet())
        }

        private fun computeLocalAndGlobal(model: GlbModel, animatedNodes: Set<Int>) {
            val n = model.nodes.size
            for (i in 0 until n) {
                val node = model.nodes[i]
                if (i in animatedNodes) {
                    composeTRS(curT[i], curR[i], curS[i], localMats[i])
                } else if (node.hasMatrix) {
                    System.arraycopy(node.baseMatrix, 0, localMats[i], 0, 16)
                } else {
                    composeTRS(node.baseTranslation, node.baseRotation, node.baseScale, localMats[i])
                }
            }
            for (i in 0 until n) Matrix.setIdentityM(globalMats[i], 0)
            val visited = BooleanArray(n)
            fun dfs(idx: Int, parentMat: FloatArray?) {
                if (idx !in 0 until n || visited[idx]) return
                visited[idx] = true
                if (parentMat == null) {
                    System.arraycopy(localMats[idx], 0, globalMats[idx], 0, 16)
                } else {
                    Matrix.multiplyMM(globalMats[idx], 0, parentMat, 0, localMats[idx], 0)
                }
                for (c in model.nodes[idx].children) dfs(c, globalMats[idx])
            }
            for (r in model.rootNodes) dfs(r, null)
            for (i in 0 until n) if (!visited[i]) dfs(i, null)
        }

        private fun evaluateAnimation(model: GlbModel, anim: GlbAnimation, timeSec: Float) {
            val animatedNodes = HashSet<Int>()
            for (ch in anim.channels) animatedNodes.add(ch.nodeIndex)

            for (i in model.nodes.indices) {
                if (i in animatedNodes) {
                    System.arraycopy(model.nodes[i].baseTranslation, 0, curT[i], 0, 3)
                    System.arraycopy(model.nodes[i].baseRotation, 0, curR[i], 0, 4)
                    System.arraycopy(model.nodes[i].baseScale, 0, curS[i], 0, 3)
                }
            }
            val t = if (anim.duration > 0.001f) timeSec % anim.duration else 0f

            for (ch in anim.channels) {
                val times = ch.times
                if (times.isEmpty()) continue
                val values = ch.values
                val comps = ch.components
                val isCubic = ch.interpolation.equals("CUBICSPLINE", true)
                val stride = if (isCubic) comps * 3 else comps

                var k = 0
                while (k < times.size - 1 && times[k + 1] < t) k++
                val t0 = times[k]
                val t1 = if (k + 1 < times.size) times[k + 1] else t0
                val frac = if (t1 > t0) ((t - t0) / (t1 - t0)).coerceIn(0f, 1f) else 0f

                val idx0 = if (isCubic) (k * stride + comps) else k * comps
                val idx1 = if (k + 1 < times.size) {
                    if (isCubic) ((k + 1) * stride + comps) else ((k + 1) * comps)
                } else idx0

                if (idx0 + comps > values.size) continue
                val v0 = FloatArray(comps) { values[idx0 + it] }
                val v1 = if (idx1 + comps <= values.size) FloatArray(comps) { values[idx1 + it] } else v0

                when (ch.path) {
                    0 -> for (c in 0 until 3) curT[ch.nodeIndex][c] = v0[c] + (v1[c] - v0[c]) * frac
                    1 -> slerp(v0, v1, frac, curR[ch.nodeIndex])
                    2 -> for (c in 0 until 3) curS[ch.nodeIndex][c] = v0[c] + (v1[c] - v0[c]) * frac
                }
            }
            computeLocalAndGlobal(model, animatedNodes)
        }

        private fun computeSkinMatricesForPrimitive(prim: GlbPrimitive, model: GlbModel) {
            val skin = model.skins[prim.skinIndex]
            for (j in skin.joints.indices) {
                val jointNode = skin.joints[j]
                val gMat = if (jointNode in globalMats.indices) globalMats[jointNode] else IDENTITY
                val ibmOff = j * 16
                val ibm = FloatArray(16) { k ->
                    skin.inverseBindMatrices.getOrElse(ibmOff + k) { if (k % 5 == 0) 1f else 0f }
                }
                Matrix.multiplyMM(jointMats[j], 0, gMat, 0, ibm, 0)
            }
        }

        private fun skinAllPrimitives(model: GlbModel) {
            for (gp in gpuPrimitives) {
                if (!gp.isSkinned) continue
                val prim = model.primitives.getOrNull(gp.primitiveIndex) ?: continue
                val jIdx = prim.jointIndices ?: continue
                val wArr = prim.weights ?: continue
                if (prim.skinIndex !in model.skins.indices) continue
                val skin = model.skins[prim.skinIndex]
                if (skin.joints.isEmpty() || jointMats.isEmpty()) continue

                computeSkinMatricesForPrimitive(prim, model)

                val basePos = prim.positions
                val baseNorm = prim.normals
                val outPos = gp.posWork
                val outNorm = gp.normWork

                for (v in 0 until gp.vertexCount) {
                    val p3 = v * 3
                    val px = basePos[p3]; val py = basePos[p3 + 1]; val pz = basePos[p3 + 2]
                    val nx = baseNorm[p3]; val ny = baseNorm[p3 + 1]; val nz = baseNorm[p3 + 2]

                    var ox = 0f; var oy = 0f; var oz = 0f
                    var onx = 0f; var ony = 0f; var onz = 0f
                    var wSum = 0f
                    val w4 = v * 4

                    for (k in 0 until 4) {
                        val weight = wArr.getOrElse(w4 + k) { 0f }
                        if (weight <= 0.0001f) continue
                        val ji = jIdx.getOrElse(w4 + k) { 0 }.coerceIn(0, jointMats.size - 1)
                        val m = jointMats[ji]
                        ox += weight * (m[0] * px + m[4] * py + m[8] * pz + m[12])
                        oy += weight * (m[1] * px + m[5] * py + m[9] * pz + m[13])
                        oz += weight * (m[2] * px + m[6] * py + m[10] * pz + m[14])

                        onx += weight * (m[0] * nx + m[4] * ny + m[8] * nz)
                        ony += weight * (m[1] * nx + m[5] * ny + m[9] * nz)
                        onz += weight * (m[2] * nx + m[6] * ny + m[10] * nz)
                        wSum += weight
                    }

                    if (wSum > 0.0001f) {
                        ox /= wSum; oy /= wSum; oz /= wSum
                        onx /= wSum; ony /= wSum; onz /= wSum
                    } else {
                        ox = px; oy = py; oz = pz
                        onx = nx; ony = ny; onz = nz
                    }

                    if (!ox.isFinite() || !oy.isFinite() || !oz.isFinite()) {
                        ox = px; oy = py; oz = pz
                    }

                    val nLen = sqrt(onx * onx + ony * ony + onz * onz)
                    if (nLen > 0.0001f && onx.isFinite() && ony.isFinite() && onz.isFinite()) {
                        onx /= nLen; ony /= nLen; onz /= nLen
                    } else {
                        onx = nx; ony = ny; onz = nz
                    }

                    outPos[p3] = ox; outPos[p3 + 1] = oy; outPos[p3 + 2] = oz
                    outNorm[p3] = onx; outNorm[p3 + 1] = ony; outNorm[p3 + 2] = onz
                }

                gp.posBufWork.clear()
                gp.posBufWork.put(outPos).position(0)
                gp.normBufWork.clear()
                gp.normBufWork.put(outNorm).position(0)

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gp.vboPos)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, outPos.size * 4, gp.posBufWork)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gp.vboNorm)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, outNorm.size * 4, gp.normBufWork)
            }
        }

        private fun computeRestBounds(model: GlbModel) {
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            var anySkinned = false

            for (prim in model.primitives) {
                val isSkinned = prim.jointIndices != null && prim.weights != null &&
                    prim.skinIndex in model.skins.indices &&
                    model.skins[prim.skinIndex].joints.isNotEmpty() &&
                    jointMats.isNotEmpty()

                if (isSkinned) {
                    anySkinned = true
                    computeSkinMatricesForPrimitive(prim, model)
                    val jIdx = prim.jointIndices!!
                    val wArr = prim.weights!!
                    val pos = prim.positions
                    val vCount = pos.size / 3
                    for (v in 0 until vCount) {
                        val p3 = v * 3
                        val px = pos[p3]; val py = pos[p3 + 1]; val pz = pos[p3 + 2]
                        var ox = 0f; var oy = 0f; var oz = 0f
                        var wSum = 0f
                        val w4 = v * 4
                        for (k in 0 until 4) {
                            val w = wArr.getOrElse(w4 + k) { 0f }
                            if (w <= 0.0001f) continue
                            val ji = jIdx.getOrElse(w4 + k) { 0 }.coerceIn(0, jointMats.size - 1)
                            val m = jointMats[ji]
                            ox += w * (m[0] * px + m[4] * py + m[8] * pz + m[12])
                            oy += w * (m[1] * px + m[5] * py + m[9] * pz + m[13])
                            oz += w * (m[2] * px + m[6] * py + m[10] * pz + m[14])
                            wSum += w
                        }
                        if (wSum > 0.0001f) {
                            ox /= wSum; oy /= wSum; oz /= wSum
                        } else {
                            ox = px; oy = py; oz = pz
                        }
                        if (!ox.isFinite() || !oy.isFinite() || !oz.isFinite()) {
                            ox = px; oy = py; oz = pz
                        }
                        minX = kotlin.math.min(minX, ox); maxX = max(maxX, ox)
                        minY = kotlin.math.min(minY, oy); maxY = max(maxY, oy)
                        minZ = kotlin.math.min(minZ, oz); maxZ = max(maxZ, oz)
                    }
                } else {
                    var i = 0
                    val pos = prim.positions
                    while (i < pos.size) {
                        val x = pos[i]; val y = pos[i + 1]; val z = pos[i + 2]
                        if (x.isFinite() && y.isFinite() && z.isFinite()) {
                            minX = kotlin.math.min(minX, x); maxX = max(maxX, x)
                            minY = kotlin.math.min(minY, y); maxY = max(maxY, y)
                            minZ = kotlin.math.min(minZ, z); maxZ = max(maxZ, z)
                        }
                        i += 3
                    }
                }
            }

            if (minX > maxX || !minX.isFinite() || !maxX.isFinite()) {
                centerX = 0f; centerY = 0f; centerZ = 0f
                modelScale = 1f
                skinningValid = false
                return
            }

            centerX = (minX + maxX) / 2f
            centerY = (minY + maxY) / 2f
            centerZ = (minZ + maxZ) / 2f
            val extent = max(max(maxX - minX, maxY - minY), maxZ - minZ)
            if (!extent.isFinite() || extent <= 0.001f) {
                centerX = 0f; centerY = 0f; centerZ = 0f
                modelScale = 1f
                skinningValid = false
            } else {
                modelScale = 1.80f / extent
                skinningValid = anySkinned
            }
        }

        private fun composeTRS(t: FloatArray, r: FloatArray, s: FloatArray, out: FloatArray) {
            val x = r[0]; val y = r[1]; val z = r[2]; val w = r[3]
            val x2 = x + x; val y2 = y + y; val z2 = z + z
            val xx = x * x2; val xy = x * y2; val xz = x * z2
            val yy = y * y2; val yz = y * z2; val zz = z * z2
            val wx = w * x2; val wy = w * y2; val wz = w * z2
            val sx = s[0]; val sy = s[1]; val sz = s[2]

            out[0] = (1f - (yy + zz)) * sx
            out[1] = (xy + wz) * sx
            out[2] = (xz - wy) * sx
            out[3] = 0f

            out[4] = (xy - wz) * sy
            out[5] = (1f - (xx + zz)) * sy
            out[6] = (yz + wx) * sy
            out[7] = 0f

            out[8] = (xz + wy) * sz
            out[9] = (yz - wx) * sz
            out[10] = (1f - (xx + yy)) * sz
            out[11] = 0f

            out[12] = t[0]
            out[13] = t[1]
            out[14] = t[2]
            out[15] = 1f
        }

        private fun slerp(q1: FloatArray, q2: FloatArray, t: Float, out: FloatArray) {
            var x1 = q1[0]; var y1 = q1[1]; var z1 = q1[2]; var w1 = q1[3]
            var x2 = q2[0]; var y2 = q2[1]; var z2 = q2[2]; var w2 = q2[3]
            var dot = x1 * x2 + y1 * y2 + z1 * z2 + w1 * w2
            if (dot < 0f) { dot = -dot; x2 = -x2; y2 = -y2; z2 = -z2; w2 = -w2 }
            if (dot > 0.9995f) {
                out[0] = x1 + t * (x2 - x1)
                out[1] = y1 + t * (y2 - y1)
                out[2] = z1 + t * (z2 - z1)
                out[3] = w1 + t * (w2 - w1)
                val len = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2] + out[3] * out[3]).coerceAtLeast(0.0001f)
                out[0] /= len; out[1] /= len; out[2] /= len; out[3] /= len
                return
            }
            val theta0 = acos(dot)
            val theta = theta0 * t
            val sinTheta = sin(theta)
            val sinTheta0 = sin(theta0)
            val s0 = cos(theta) - dot * sinTheta / sinTheta0
            val s1 = sinTheta / sinTheta0
            out[0] = s0 * x1 + s1 * x2
            out[1] = s0 * y1 + s1 * y2
            out[2] = s0 * z1 + s1 * z2
            out[3] = s0 * w1 + s1 * w2
        }

        private fun toFloatBuffer(arr: FloatArray): FloatBuffer {
            val b = ByteBuffer.allocateDirect(max(arr.size, 1) * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            b.put(arr).position(0)
            return b
        }

        private fun toIntBuffer(arr: IntArray): IntBuffer {
            val b = ByteBuffer.allocateDirect(max(arr.size, 1) * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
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
                out vec2 vTexCoord;
                void main() {
                    vNormal = mat3(uModel) * aNormal;
                    vTexCoord = aTexCoord;
                    gl_Position = uMvp * vec4(aPos, 1.0);
                }
            """.trimIndent()

            // FIXED: Bright lighting + Black baseColor safety + Alpha fix
            val fs = """
                #version 300 es
                precision mediump float;
                in vec3 vNormal;
                in vec2 vTexCoord;
                uniform sampler2D uTexture;
                uniform int uHasTexture;
                uniform vec4 uBaseColor;
                out vec4 outColor;
                void main() {
                    vec3 n = normalize(vNormal);
                    if (length(n) < 0.1) n = vec3(0.0, 0.0, 1.0);
                    vec3 lightDir = normalize(vec3(0.35, 0.55, 1.0));
                    float diff = max(dot(n, lightDir), 0.0);
                    vec4 baseCol;
                    if (uHasTexture == 1) {
                        vec2 uv = vec2(vTexCoord.x, 1.0 - vTexCoord.y);
                        vec4 texCol = texture(uTexture, uv);
                        // Agar baseColor black hai to sirf texture lo
                        if (uBaseColor.r < 0.01 && uBaseColor.g < 0.01 && uBaseColor.b < 0.01) {
                            baseCol = texCol;
                        } else {
                            baseCol = texCol * uBaseColor;
                        }
                        baseCol.a = texCol.a;
                        // Agar texture bhi black / transparent hai to white dikhao taake pata chale
                        if (baseCol.a < 0.01) baseCol.a = 1.0;
                    } else {
                        baseCol = uBaseColor;
                        // Bina texture ke bhi black na ho
                        if (baseCol.r < 0.01 && baseCol.g < 0.01 && baseCol.b < 0.01) {
                            baseCol = vec4(0.85, 0.85, 0.9, 1.0);
                        }
                        if (baseCol.a < 0.01) baseCol.a = 1.0;
                    }
                    float shade = 0.88 + 0.16 * diff;
                    outColor = vec4(baseCol.rgb * shade, baseCol.a);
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
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            return s
        }

        companion object {
            private val IDENTITY = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        }
    }
}
