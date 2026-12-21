package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class GlbNode(
    val index: Int,
    val children: List<Int>,
    val meshIndex: Int,
    val skinIndex: Int,
    val baseTranslation: FloatArray,
    val baseRotation: FloatArray,
    val baseScale: FloatArray,
    val hasMatrix: Boolean,
    val baseMatrix: FloatArray
)

data class GlbSkin(
    val joints: IntArray,
    val inverseBindMatrices: FloatArray
)

data class GlbAnimChannel(
    val nodeIndex: Int,
    val path: Int, // 0=T, 1=R, 2=S
    val times: FloatArray,
    val values: FloatArray,
    val components: Int,
    val interpolation: String
)

data class GlbAnimation(
    val name: String,
    val channels: List<GlbAnimChannel>,
    val duration: Float
)

data class GlbPrimitive(
    val positions: FloatArray,
    val normals: FloatArray,
    val texCoords: FloatArray?,
    val indices: IntArray,
    val bitmap: Bitmap?,
    val baseColor: FloatArray,
    val jointIndices: IntArray?,
    val weights: FloatArray?,
    val skinIndex: Int,
    val nodeIndex: Int
)

data class GlbModel(
    val primitives: List<GlbPrimitive>,
    val nodes: List<GlbNode>,
    val rootNodes: IntArray,
    val skins: List<GlbSkin>,
    val animations: List<GlbAnimation>
)

object MyraModelLoader {

    @Volatile
    private var cached: GlbModel? = null

    fun loadFromAssets(context: Context): GlbModel {
        cached?.let { return it }
        val loaded = tryLoadGlb(context)
        val model = if (loaded != null && loaded.primitives.isNotEmpty()) loaded else generateSphereModel()
        cached = model
        return model
    }

    private fun tryLoadGlb(context: Context): GlbModel? {
        val assets = context.assets
        val names = try { assets.list("")?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        val target = when {
            "myra.glb" in names -> "myra.glb"
            else -> names.firstOrNull { it.endsWith(".glb", true) }
        } ?: return null

        return try {
            val bytes = assets.open(target).use { it.readBytes() }
            parseGlb(bytes)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseGlb(bytes: ByteArray): GlbModel? {
        if (bytes.size < 20) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.int != 0x46546C67) return null
        buf.int
        buf.int

        var jsonChunk: ByteArray? = null
        var binChunk: ByteArray? = null
        while (buf.remaining() >= 8) {
            val chunkLen = buf.int
            val chunkType = buf.int
            if (chunkLen <= 0 || chunkLen > buf.remaining()) break
            val data = ByteArray(chunkLen)
            buf.get(data)
            if (chunkType == 0x4E4F534A) jsonChunk = data
            else if (chunkType == 0x004E4942) binChunk = data
        }
        if (jsonChunk == null || binChunk == null) return null

        val root = JSONObject(String(jsonChunk, Charsets.UTF_8))
        val bin = ByteBuffer.wrap(binChunk).order(ByteOrder.LITTLE_ENDIAN)
        val views = root.optJSONArray("bufferViews") ?: return null
        val accessors = root.optJSONArray("accessors") ?: return null

        // Images
        val imageBitmaps = ArrayList<Bitmap?>()
        val images = root.optJSONArray("images")
        if (images != null) {
            for (i in 0 until images.length()) {
                val img = images.optJSONObject(i)
                var bmp: Bitmap? = null
                if (img != null && img.has("bufferView")) {
                    val bv = views.optJSONObject(img.optInt("bufferView", -1))
                    if (bv != null) {
                        val off = bv.optInt("byteOffset", 0)
                        val len = bv.optInt("byteLength", 0)
                        if (off >= 0 && len > 0 && off + len <= binChunk.size) {
                            try {
                                bmp = BitmapFactory.decodeByteArray(binChunk, off, len)
                            } catch (_: Throwable) {}
                        }
                    }
                }
                imageBitmaps.add(bmp)
            }
        }

        // Textures
        val textureImgIdx = ArrayList<Int>()
        val textures = root.optJSONArray("textures")
        if (textures != null) {
            for (i in 0 until textures.length()) {
                val t = textures.optJSONObject(i)
                textureImgIdx.add(t?.optInt("source", -1) ?: -1)
            }
        }

        // Materials
        val matBitmaps = ArrayList<Bitmap?>()
        val matColors = ArrayList<FloatArray>()
        val materials = root.optJSONArray("materials")
        if (materials != null) {
            for (i in 0 until materials.length()) {
                val m = materials.optJSONObject(i)
                val pbr = m?.optJSONObject("pbrMetallicRoughness")
                val ext = m?.optJSONObject("extensions")?.optJSONObject("KHR_materials_pbrSpecularGlossiness")
                var bmp: Bitmap? = null

                val texInfo = pbr?.optJSONObject("baseColorTexture") ?: ext?.optJSONObject("diffuseTexture")
                if (texInfo != null) {
                    val texIdx = texInfo.optInt("index", -1)
                    if (texIdx in textureImgIdx.indices) {
                        val imgIdx = textureImgIdx[texIdx]
                        if (imgIdx in imageBitmaps.indices) bmp = imageBitmaps[imgIdx]
                    }
                }
                if (bmp == null && imageBitmaps.size == 1) {
                    bmp = imageBitmaps[0]
                }

                val color = floatArrayOf(1f, 1f, 1f, 1f)
                val factor = pbr?.optJSONArray("baseColorFactor") ?: ext?.optJSONArray("diffuseFactor")
                if (factor != null && factor.length() >= 4) {
                    for (k in 0 until 4) color[k] = factor.optDouble(k, 1.0).toFloat()
                }
                matBitmaps.add(bmp)
                matColors.add(color)
            }
        }

        // Nodes
        val nodesJson = root.optJSONArray("nodes")
        val nodes = ArrayList<GlbNode>()
        val meshToNodeSkin = HashMap<Int, Pair<Int, Int>>()
        if (nodesJson != null) {
            for (i in 0 until nodesJson.length()) {
                val n = nodesJson.optJSONObject(i) ?: continue
                val childrenArr = n.optJSONArray("children")
                val children = ArrayList<Int>()
                if (childrenArr != null) {
                    for (k in 0 until childrenArr.length()) {
                        val c = childrenArr.optInt(k, -1)
                        if (c >= 0) children.add(c)
                    }
                }
                val meshIdx = n.optInt("mesh", -1)
                val skinIdx = n.optInt("skin", -1)
                if (meshIdx >= 0) {
                    meshToNodeSkin[meshIdx] = Pair(i, skinIdx)
                }
                val hasMatrix = n.has("matrix")
                val baseMatrix = if (hasMatrix) {
                    val arr = n.optJSONArray("matrix")
                    FloatArray(16) { k -> arr?.optDouble(k, if (k % 5 == 0) 1.0 else 0.0)?.toFloat() ?: 0f }
                } else FloatArray(16)
                val trans = n.optJSONArray("translation")?.let { a ->
                    FloatArray(3) { k -> a.optDouble(k, 0.0).toFloat() }
                } ?: floatArrayOf(0f, 0f, 0f)
                val rot = n.optJSONArray("rotation")?.let { a ->
                    FloatArray(4) { k -> a.optDouble(k, if (k == 3) 1.0 else 0.0).toFloat() }
                } ?: floatArrayOf(0f, 0f, 0f, 1f)
                val scale = n.optJSONArray("scale")?.let { a ->
                    FloatArray(3) { k -> a.optDouble(k, 1.0).toFloat() }
                } ?: floatArrayOf(1f, 1f, 1f)

                nodes.add(GlbNode(i, children, meshIdx, skinIdx, trans, rot, scale, hasMatrix, baseMatrix))
            }
        }

        // Root nodes
        val isChild = BooleanArray(nodes.size)
        for (n in nodes) {
            for (c in n.children) {
                if (c in isChild.indices) isChild[c] = true
            }
        }
        val rootsList = ArrayList<Int>()
        for (i in nodes.indices) {
            if (!isChild[i]) rootsList.add(i)
        }
        if (rootsList.isEmpty() && nodes.isNotEmpty()) rootsList.add(0)

        // Skins
        val skins = ArrayList<GlbSkin>()
        val skinsJson = root.optJSONArray("skins")
        if (skinsJson != null) {
            for (i in 0 until skinsJson.length()) {
                val s = skinsJson.optJSONObject(i) ?: continue
                val jointsArr = s.optJSONArray("joints")
                val joints = if (jointsArr != null) IntArray(jointsArr.length()) { jointsArr.optInt(it, -1) } else IntArray(0)
                val ibmIdx = s.optInt("inverseBindMatrices", -1)
                val ibmRaw = if (ibmIdx >= 0) readFloatAccessor(accessors, views, bin, ibmIdx, 16) else null
                val ibm = if (ibmRaw != null && ibmRaw.size >= joints.size * 16) {
                    ibmRaw
                } else {
                    FloatArray(joints.size * 16) { k -> if (k % 17 == 0) 1f else 0f }
                }
                skins.add(GlbSkin(joints, ibm))
            }
        }

        // Animations
        val animations = ArrayList<GlbAnimation>()
        val animsJson = root.optJSONArray("animations")
        if (animsJson != null) {
            for (ai in 0 until animsJson.length()) {
                val a = animsJson.optJSONObject(ai) ?: continue
                val samplersArr = a.optJSONArray("samplers") ?: continue
                val channelsArr = a.optJSONArray("channels") ?: continue

                val samplerTimes = ArrayList<FloatArray>()
                val samplerValues = ArrayList<FloatArray>()
                val samplerInterp = ArrayList<String>()
                var maxTime = 0f

                for (si in 0 until samplersArr.length()) {
                    val s = samplersArr.optJSONObject(si) ?: continue
                    val inIdx = s.optInt("input", -1)
                    val outIdx = s.optInt("output", -1)
                    val interp = s.optString("interpolation", "LINEAR")
                    val times = readFloatAccessor(accessors, views, bin, inIdx, 1) ?: FloatArray(0)
                    if (times.isNotEmpty() && times.last() > maxTime) maxTime = times.last()
                    val outAcc = accessors.optJSONObject(outIdx)
                    val outType = outAcc?.optString("type").orEmpty()
                    val comps = when (outType) {
                        "VEC3" -> 3
                        "VEC4" -> 4
                        else -> 4
                    }
                    val values = readFloatAccessor(accessors, views, bin, outIdx, comps) ?: FloatArray(0)
                    samplerTimes.add(times)
                    samplerValues.add(values)
                    samplerInterp.add(interp)
                }

                val channels = ArrayList<GlbAnimChannel>()
                for (ci in 0 until channelsArr.length()) {
                    val ch = channelsArr.optJSONObject(ci) ?: continue
                    val sampIdx = ch.optInt("sampler", -1)
                    if (sampIdx !in samplerTimes.indices) continue
                    val target = ch.optJSONObject("target") ?: continue
                    val nodeIdx = target.optInt("node", -1)
                    if (nodeIdx !in nodes.indices) continue
                    val path = when (target.optString("path").lowercase()) {
                        "translation" -> 0
                        "rotation" -> 1
                        "scale" -> 2
                        else -> -1
                    }
                    if (path < 0) continue
                    val times = samplerTimes[sampIdx]
                    val vals = samplerValues[sampIdx]
                    if (times.isEmpty() || vals.isEmpty()) continue
                    val comps = if (path == 1) 4 else 3
                    channels.add(GlbAnimChannel(nodeIdx, path, times, vals, comps, samplerInterp[sampIdx]))
                }

                if (channels.isNotEmpty()) {
                    val name = a.optString("name").lowercase()
                    animations.add(GlbAnimation(name, channels, if (maxTime > 0.01f) maxTime else 1f))
                }
            }
        }

        // Meshes / Primitives
        val primitives = ArrayList<GlbPrimitive>()
        val meshes = root.optJSONArray("meshes") ?: return null
        for (mi in 0 until meshes.length()) {
            val mesh = meshes.optJSONObject(mi) ?: continue
            val prims = mesh.optJSONArray("primitives") ?: continue
            val nodeSkinPair = meshToNodeSkin[mi]
            val nodeIdx = nodeSkinPair?.first ?: -1
            val nodeSkinIdx = nodeSkinPair?.second ?: -1

            for (pi in 0 until prims.length()) {
                val prim = prims.optJSONObject(pi) ?: continue
                if (prim.optInt("mode", 4) != 4) continue
                val attrs = prim.optJSONObject("attributes") ?: continue
                val posIdx = attrs.optInt("POSITION", -1)
                if (posIdx < 0) continue
                val positions = readFloatAccessor(accessors, views, bin, posIdx, 3) ?: continue
                val vertexCount = positions.size / 3
                if (vertexCount <= 0) continue

                val indices = if (prim.has("indices")) {
                    readIndices(accessors, views, bin, prim.optInt("indices", -1), vertexCount)
                } else IntArray(vertexCount) { it }
                if (indices.isEmpty()) continue

                var normals = if (attrs.has("NORMAL")) {
                    readFloatAccessor(accessors, views, bin, attrs.optInt("NORMAL", -1), 3)
                } else null
                if (normals == null || normals.size != positions.size) {
                    normals = computeNormals(positions, indices)
                }

                val texCoords = if (attrs.has("TEXCOORD_0")) {
                    readTexCoordAccessor(accessors, views, bin, attrs.optInt("TEXCOORD_0", -1))
                } else null

                val joints = if (attrs.has("JOINTS_0")) {
                    readJointsAccessor(accessors, views, bin, attrs.optInt("JOINTS_0", -1))
                } else null
                val weights = if (attrs.has("WEIGHTS_0")) {
                    readWeightsAccessor(accessors, views, bin, attrs.optInt("WEIGHTS_0", -1))
                } else null

                val matIdx = prim.optInt("material", -1)
                val bmp = if (matIdx in matBitmaps.indices) matBitmaps[matIdx] else null
                val color = if (matIdx in matColors.indices) matColors[matIdx] else floatArrayOf(1f, 1f, 1f, 1f)

                primitives.add(
                    GlbPrimitive(
                        positions = positions,
                        normals = normals,
                        texCoords = texCoords,
                        indices = indices,
                        bitmap = bmp,
                        baseColor = color,
                        jointIndices = joints,
                        weights = weights,
                        skinIndex = nodeSkinIdx,
                        nodeIndex = nodeIdx
                    )
                )
            }
        }

        if (primitives.isEmpty()) return null
        return GlbModel(primitives, nodes, rootsList.toIntArray(), skins, animations)
    }

    private fun readFloatAccessor(accessors: JSONArray, views: JSONArray, bin: ByteBuffer, accIdx: Int, comps: Int): FloatArray? {
        if (accIdx < 0) return null
        val acc = accessors.optJSONObject(accIdx) ?: return null
        if (acc.optInt("componentType", 0) != 5126) return null
        val view = views.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val count = acc.optInt("count", 0)
        val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = view.optInt("byteStride", 0).let { if (it <= 0) comps * 4 else it }
        val out = FloatArray(count * comps)
        for (i in 0 until count) {
            val base = byteOffset + i * stride
            if (base + comps * 4 > bin.capacity()) break
            for (c in 0 until comps) out[i * comps + c] = bin.getFloat(base + c * 4)
        }
        return out
    }

    private fun readTexCoordAccessor(accessors: JSONArray, views: JSONArray, bin: ByteBuffer, accIdx: Int): FloatArray? {
        if (accIdx < 0) return null
        val acc = accessors.optJSONObject(accIdx) ?: return null
        val view = views.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val count = acc.optInt("count", 0)
        val compType = acc.optInt("componentType", 5126)
        val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val elemSize = when (compType) { 5126 -> 8; 5123 -> 4; 5121 -> 2; else -> return null }
        val stride = view.optInt("byteStride", 0).let { if (it <= 0) elemSize else it }
        val out = FloatArray(count * 2)
        for (i in 0 until count) {
            val base = byteOffset + i * stride
            if (base + elemSize > bin.capacity()) break
            when (compType) {
                5126 -> {
                    out[i * 2] = bin.getFloat(base)
                    out[i * 2 + 1] = bin.getFloat(base + 4)
                }
                5123 -> {
                    out[i * 2] = (bin.getShort(base).toInt() and 0xFFFF) / 65535f
                    out[i * 2 + 1] = (bin.getShort(base + 2).toInt() and 0xFFFF) / 65535f
                }
                5121 -> {
                    out[i * 2] = (bin.get(base).toInt() and 0xFF) / 255f
                    out[i * 2 + 1] = (bin.get(base + 1).toInt() and 0xFF) / 255f
                }
            }
        }
        return out
    }

    private fun readIndices(accessors: JSONArray, views: JSONArray, bin: ByteBuffer, accIdx: Int, vertexCount: Int): IntArray {
        if (accIdx < 0) return IntArray(vertexCount) { it }
        val acc = accessors.optJSONObject(accIdx) ?: return IntArray(vertexCount) { it }
        val view = views.optJSONObject(acc.optInt("bufferView", -1)) ?: return IntArray(vertexCount) { it }
        val count = acc.optInt("count", 0)
        val compType = acc.optInt("componentType", 5123)
        val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val step = when (compType) { 5121 -> 1; 5123 -> 2; 5125 -> 4; else -> 2 }
        val out = IntArray(count)
        for (i in 0 until count) {
            val off = byteOffset + i * step
            if (off + step > bin.capacity()) break
            out[i] = when (compType) {
                5121 -> bin.get(off).toInt() and 0xFF
                5123 -> bin.getShort(off).toInt() and 0xFFFF
                5125 -> bin.getInt(off)
                else -> 0
            }.coerceIn(0, (vertexCount - 1).coerceAtLeast(0))
        }
        return out
    }

    private fun readJointsAccessor(accessors: JSONArray, views: JSONArray, bin: ByteBuffer, accIdx: Int): IntArray? {
        if (accIdx < 0) return null
        val acc = accessors.optJSONObject(accIdx) ?: return null
        val view = views.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val count = acc.optInt("count", 0)
        val compType = acc.optInt("componentType", 5121)
        val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val compSize = when (compType) { 5121 -> 1; 5123 -> 2; 5125 -> 4; else -> return null }
        val stride = view.optInt("byteStride", 0).let { if (it <= 0) 4 * compSize else it }
        val out = IntArray(count * 4)
        for (i in 0 until count) {
            val base = byteOffset + i * stride
            for (c in 0 until 4) {
                val off = base + c * compSize
                if (off + compSize > bin.capacity()) break
                out[i * 4 + c] = when (compType) {
                    5121 -> bin.get(off).toInt() and 0xFF
                    5123 -> bin.getShort(off).toInt() and 0xFFFF
                    5125 -> bin.getInt(off)
                    else -> 0
                }
            }
        }
        return out
    }

    private fun readWeightsAccessor(accessors: JSONArray, views: JSONArray, bin: ByteBuffer, accIdx: Int): FloatArray? {
        if (accIdx < 0) return null
        val acc = accessors.optJSONObject(accIdx) ?: return null
        val view = views.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val count = acc.optInt("count", 0)
        val compType = acc.optInt("componentType", 5126)
        val byteOffset = view.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val compSize = when (compType) { 5126 -> 4; 5123 -> 2; 5121 -> 1; else -> return null }
        val stride = view.optInt("byteStride", 0).let { if (it <= 0) 4 * compSize else it }
        val out = FloatArray(count * 4)
        for (i in 0 until count) {
            val base = byteOffset + i * stride
            for (c in 0 until 4) {
                val off = base + c * compSize
                if (off + compSize > bin.capacity()) break
                out[i * 4 + c] = when (compType) {
                    5126 -> bin.getFloat(off)
                    5123 -> (bin.getShort(off).toInt() and 0xFFFF) / 65535f
                    5121 -> (bin.get(off).toInt() and 0xFF) / 255f
                    else -> 0f
                }
            }
        }
        return out
    }

    private fun computeNormals(positions: FloatArray, indices: IntArray): FloatArray {
        val norms = FloatArray(positions.size)
        var i = 0
        while (i + 2 < indices.size) {
            val ia = indices[i] * 3; val ib = indices[i + 1] * 3; val ic = indices[i + 2] * 3
            i += 3
            val ax = positions[ia]; val ay = positions[ia + 1]; val az = positions[ia + 2]
            val bx = positions[ib]; val by = positions[ib + 1]; val bz = positions[ib + 2]
            val cx = positions[ic]; val cy = positions[ic + 1]; val cz = positions[ic + 2]
            val ux = bx - ax; val uy = by - ay; val uz = bz - az
            val vx = cx - ax; val vy = cy - ay; val vz = cz - az
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            for (idx in intArrayOf(ia, ib, ic)) {
                norms[idx] += nx; norms[idx + 1] += ny; norms[idx + 2] += nz
            }
        }
        var k = 0
        while (k < norms.size) {
            val x = norms[k]; val y = norms[k + 1]; val z = norms[k + 2]
            val len = sqrt(x * x + y * y + z * z)
            if (len > 0.0001f) { norms[k] = x / len; norms[k + 1] = y / len; norms[k + 2] = z / len }
            else { norms[k] = 0f; norms[k + 1] = 1f; norms[k + 2] = 0f }
            k += 3
        }
        return norms
    }

    fun generateSphereModel(): GlbModel {
        val stacks = 24
        val slices = 32
        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (i in 0..stacks) {
            val phi = Math.PI * i / stacks
            val y = cos(phi).toFloat()
            val r = sin(phi).toFloat()
            for (j in 0..slices) {
                val theta = 2.0 * Math.PI * j / slices
                val x = (r * cos(theta)).toFloat()
                val z = (r * sin(theta)).toFloat()
                verts.add(x); verts.add(y); verts.add(z)
                norms.add(x); norms.add(y); norms.add(z)
                uvs.add(j.toFloat() / slices); uvs.add(i.toFloat() / stacks)
            }
        }
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = i * (slices + 1) + j
                val b = a + slices + 1
                val c = a + 1
                val d = b + 1
                idx.add(a); idx.add(b); idx.add(c)
                idx.add(c); idx.add(b); idx.add(d)
            }
        }
        return GlbModel(
            primitives = listOf(
                GlbPrimitive(
                    positions = verts.toFloatArray(),
                    normals = norms.toFloatArray(),
                    texCoords = uvs.toFloatArray(),
                    indices = idx.toIntArray(),
                    bitmap = null,
                    baseColor = floatArrayOf(0.56f, 0.36f, 0.98f, 1f),
                    jointIndices = null,
                    weights = null,
                    skinIndex = -1,
                    nodeIndex = -1
                )
            ),
            nodes = emptyList(),
            rootNodes = IntArray(0),
            skins = emptyList(),
            animations = emptyList()
        )
    }
}
