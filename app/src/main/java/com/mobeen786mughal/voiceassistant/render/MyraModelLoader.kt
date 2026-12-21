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

data class GlbPrimitive(
    val positions: FloatArray,
    val normals: FloatArray,
    val texCoords: FloatArray?,
    val indices: IntArray,
    val bitmap: Bitmap?,
    val baseColor: FloatArray
)

data class GlbModel(
    val primitives: List<GlbPrimitive>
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

        val textureImgIdx = ArrayList<Int>()
        val textures = root.optJSONArray("textures")
        if (textures != null) {
            for (i in 0 until textures.length()) {
                val t = textures.optJSONObject(i)
                textureImgIdx.add(t?.optInt("source", -1) ?: -1)
            }
        }

        val matBitmaps = ArrayList<Bitmap?>()
        val matColors = ArrayList<FloatArray>()
        val materials = root.optJSONArray("materials")
        if (materials != null) {
            for (i in 0 until materials.length()) {
                val m = materials.optJSONObject(i)
                val pbr = m?.optJSONObject("pbrMetallicRoughness")
                var bmp: Bitmap? = null
                val texInfo = pbr?.optJSONObject("baseColorTexture")
                if (texInfo != null) {
                    val texIdx = texInfo.optInt("index", -1)
                    if (texIdx in textureImgIdx.indices) {
                        val imgIdx = textureImgIdx[texIdx]
                        if (imgIdx in imageBitmaps.indices) bmp = imageBitmaps[imgIdx]
                    }
                }
                val color = floatArrayOf(1f, 1f, 1f, 1f)
                val factor = pbr?.optJSONArray("baseColorFactor")
                if (factor != null && factor.length() >= 4) {
                    for (k in 0 until 4) color[k] = factor.optDouble(k, 1.0).toFloat()
                }
                matBitmaps.add(bmp)
                matColors.add(color)
            }
        }

        val primitives = ArrayList<GlbPrimitive>()
        val meshes = root.optJSONArray("meshes") ?: return null
        for (mi in 0 until meshes.length()) {
            val mesh = meshes.optJSONObject(mi) ?: continue
            val prims = mesh.optJSONArray("primitives") ?: continue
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

                val matIdx = prim.optInt("material", -1)
                val bmp = if (matIdx in matBitmaps.indices) matBitmaps[matIdx] else null
                val color = if (matIdx in matColors.indices) matColors[matIdx] else floatArrayOf(1f, 1f, 1f, 1f)
                primitives.add(GlbPrimitive(positions, normals, texCoords, indices, bmp, color))
            }
        }

        if (primitives.isEmpty()) return null
        normalizePrimitives(primitives)
        return GlbModel(primitives)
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

    private fun normalizePrimitives(primitives: List<GlbPrimitive>) {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE

        for (p in primitives) {
            var i = 0
            while (i < p.positions.size) {
                val x = p.positions[i]; val y = p.positions[i + 1]; val z = p.positions[i + 2]
                minX = min(minX, x); maxX = max(maxX, x)
                minY = min(minY, y); maxY = max(maxY, y)
                minZ = min(minZ, z); maxZ = max(maxZ, z)
                i += 3
            }
        }
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        val cz = (minZ + maxZ) / 2f
        val extent = max(max(maxX - minX, maxY - minY), maxZ - minZ)
        val scale = if (extent > 0.001f) 1.85f / extent else 1f

        for (p in primitives) {
            var i = 0
            while (i < p.positions.size) {
                p.positions[i] = (p.positions[i] - cx) * scale
                p.positions[i + 1] = (p.positions[i + 1] - cy) * scale
                p.positions[i + 2] = (p.positions[i + 2] - cz) * scale
                i += 3
            }
        }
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
        return GlbModel(listOf(
            GlbPrimitive(
                positions = verts.toFloatArray(),
                normals = norms.toFloatArray(),
                texCoords = uvs.toFloatArray(),
                indices = idx.toIntArray(),
                bitmap = null,
                baseColor = floatArrayOf(0.56f, 0.36f, 0.98f, 1f)
            )
        ))
    }
}
