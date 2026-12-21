package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class MyraMesh(
    val vertices: FloatArray,
    val normals: FloatArray,
    val indices: IntArray
)

object MyraModelLoader {

    @Volatile
    private var cached: MyraMesh? = null

    fun loadFromAssets(context: Context): MyraMesh {
        cached?.let { return it }
        val loaded = tryLoadGlb(context)
        val mesh = if (loaded != null && loaded.indices.isNotEmpty()) loaded else generateSphereMesh()
        cached = mesh
        return mesh
    }

    private fun tryLoadGlb(context: Context): MyraMesh? {
        val assets = context.assets
        val names = try {
            assets.list("")?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val target = when {
            "myra.glb" in names -> "myra.glb"
            else -> names.firstOrNull { it.endsWith(".glb", true) }
        } ?: return null

        return try {
            assets.open(target).use { input ->
                parseGlb(input.readBytes())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseGlb(bytes: ByteArray): MyraMesh? {
        if (bytes.size < 20) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.int != 0x46546C67) return null
        buf.int
        buf.int

        if (buf.remaining() < 8) return null
        val jsonLen = buf.int
        val jsonType = buf.int
        if (jsonType != 0x4E4F534A || jsonLen <= 0 || buf.remaining() < jsonLen) return null
        val jsonBytes = ByteArray(jsonLen)
        buf.get(jsonBytes)

        if (buf.remaining() < 8) return null
        val binLen = buf.int
        val binType = buf.int
        if (binType != 0x004E4942 || binLen <= 0 || buf.remaining() < binLen) return null
        val binBytes = ByteArray(binLen)
        buf.get(binBytes)
        val bin = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)

        val root = JSONObject(String(jsonBytes, Charsets.UTF_8))
        val meshes = root.optJSONArray("meshes") ?: return null
        val accessors = root.optJSONArray("accessors") ?: return null
        val views = root.optJSONArray("bufferViews") ?: return null

        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
        val idxs = ArrayList<Int>()

        for (mi in 0 until meshes.length()) {
            val meshObj = meshes.optJSONObject(mi) ?: continue
            val prims = meshObj.optJSONArray("primitives") ?: continue
            for (pi in 0 until prims.length()) {
                val prim = prims.optJSONObject(pi) ?: continue
                val attrs = prim.optJSONObject("attributes") ?: continue
                val posIdx = attrs.optInt("POSITION", -1)
                if (posIdx < 0) continue
                val posAcc = accessors.optJSONObject(posIdx) ?: continue
                val posView = views.optJSONObject(posAcc.optInt("bufferView", -1)) ?: continue

                val count = posAcc.optInt("count", 0)
                val accOff = posAcc.optInt("byteOffset", 0)
                val viewOff = posView.optInt("byteOffset", 0)
                val stride = posView.optInt("byteStride", 12).let { if (it <= 0) 12 else it }

                val base = verts.size / 3
                for (i in 0 until count) {
                    val off = viewOff + accOff + i * stride
                    if (off + 12 > bin.capacity()) break
                    verts.add(bin.getFloat(off))
                    verts.add(bin.getFloat(off + 4))
                    verts.add(bin.getFloat(off + 8))
                    norms.add(0f)
                    norms.add(1f)
                    norms.add(0f)
                }

                val indIdx = prim.optInt("indices", -1)
                if (indIdx >= 0) {
                    val indAcc = accessors.optJSONObject(indIdx) ?: continue
                    val indView = views.optJSONObject(indAcc.optInt("bufferView", -1)) ?: continue
                    val ic = indAcc.optInt("count", 0)
                    val iOff = indAcc.optInt("byteOffset", 0)
                    val vOff = indView.optInt("byteOffset", 0)
                    val comp = indAcc.optInt("componentType", 5123)
                    for (i in 0 until ic) {
                        val off = vOff + iOff + i * when (comp) {
                            5121 -> 1
                            5123 -> 2
                            5125 -> 4
                            else -> 2
                        }
                        if (off + 4 > bin.capacity()) break
                        val raw = when (comp) {
                            5121 -> bin.get(off).toInt() and 0xFF
                            5123 -> bin.getShort(off).toInt() and 0xFFFF
                            5125 -> bin.getInt(off)
                            else -> 0
                        }
                        idxs.add(base + raw)
                    }
                }
            }
        }

        if (verts.size < 9 || idxs.isEmpty()) return null
        val vArr = verts.toFloatArray()
        normalize(vArr)
        return MyraMesh(vArr, norms.toFloatArray(), idxs.toIntArray())
    }

    private fun normalize(v: FloatArray) {
        if (v.size < 3) return
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        var i = 0
        while (i < v.size) {
            minX = min(minX, v[i]); maxX = max(maxX, v[i])
            minY = min(minY, v[i + 1]); maxY = max(maxY, v[i + 1])
            minZ = min(minZ, v[i + 2]); maxZ = max(maxZ, v[i + 2])
            i += 3
        }
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        val cz = (minZ + maxZ) / 2f
        val extent = max(max(maxX - minX, maxY - minY), maxZ - minZ)
        val scale = if (extent > 0.001f) 1.6f / extent else 1f
        i = 0
        while (i < v.size) {
            v[i] = (v[i] - cx) * scale
            v[i + 1] = (v[i + 1] - cy) * scale
            v[i + 2] = (v[i + 2] - cz) * scale
            i += 3
        }
    }

    fun generateSphereMesh(): MyraMesh {
        val stacks = 18
        val slices = 24
        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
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
        return MyraMesh(verts.toFloatArray(), norms.toFloatArray(), idx.toIntArray())
    }
}
