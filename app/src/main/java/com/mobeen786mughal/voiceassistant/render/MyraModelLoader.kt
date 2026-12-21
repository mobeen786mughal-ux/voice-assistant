package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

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
        val mesh = tryLoad(context) ?: generateSphereMesh()
        cached = mesh
        return mesh
    }

    private fun tryLoad(context: Context): MyraMesh? {
        val assets = context.assets
        val names = try {
            assets.list("")?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val candidates = buildList {
            if ("myra.glb" in names) add("myra.glb")
            addAll(names.filter { it.endsWith(".glb", true) })
            if ("myra.obj" in names) add("myra.obj")
            addAll(names.filter { it.endsWith(".obj", true) })
        }.distinct()

        for (name in candidates) {
            try {
                assets.open(name).use { input ->
                    val mesh = if (name.endsWith(".glb", true)) loadGlb(input) else loadObj(input)
                    if (mesh != null && mesh.indices.isNotEmpty()) {
                        return normalize(mesh)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun loadGlb(input: InputStream): MyraMesh? {
        val bytes = input.readBytes()
        if (bytes.size < 20) return null

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        if (magic != 0x46546C67) return null
        buf.int // version
        buf.int // length

        if (buf.remaining() < 8) return null
        val jsonLen = buf.int
        val jsonType = buf.int
        if (jsonType != 0x4E4F534A) return null
        val jsonBytes = ByteArray(jsonLen)
        buf.get(jsonBytes)
        val jsonStr = String(jsonBytes, Charsets.UTF_8)

        var binChunk: ByteBuffer? = null
        if (buf.remaining() >= 8) {
            val binLen = buf.int
            val binType = buf.int
            if (binType == 0x004E4942 && binLen > 0 && buf.remaining() >= binLen) {
                val binBytes = ByteArray(binLen)
                buf.get(binBytes)
                binChunk = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)
            }
        }

        val bin = binChunk ?: return null
        val root = JSONObject(jsonStr)

        val meshes = root.optJSONArray("meshes") ?: return null
        val accessors = root.optJSONArray("accessors") ?: return null
        val bufferViews = root.optJSONArray("bufferViews") ?: return null

        val outVerts = ArrayList<Float>(4096)
        val outNorms = ArrayList<Float>(4096)
        val outIndices = ArrayList<Int>(8192)

        for (mi in 0 until meshes.length()) {
            val meshObj = meshes.optJSONObject(mi) ?: continue
            val primitives = meshObj.optJSONArray("primitives") ?: continue

            for (pi in 0 until primitives.length()) {
                val prim = primitives.optJSONObject(pi) ?: continue
                val attrs = prim.optJSONObject("attributes") ?: continue

                val posAccIdx = attrs.optInt("POSITION", -1)
                if (posAccIdx < 0) continue

                val posAcc = accessors.optJSONObject(posAccIdx) ?: continue
                val posView = bufferViews.optJSONObject(posAcc.optInt("bufferView", -1)) ?: continue

                val posCount = posAcc.optInt("count")
                val posByteOffset = posAcc.optInt("byteOffset", 0)
                val posViewOffset = posView.optInt("byteOffset", 0)
                val posStride = posView.optInt("byteStride", 12).takeIf { it > 0 } ?: 12

                val baseVertOffset = outVerts.size / 3
                val posStart = posViewOffset + posByteOffset

                for (i in 0 until posCount) {
                    val off = posStart + i * posStride
                    if (off + 12 > bin.capacity()) break
                    outVerts.add(bin.getFloat(off))
                    outVerts.add(bin.getFloat(off + 4))
                    outVerts.add(bin.getFloat(off + 8))
                }

                // Normals
                val normAccIdx = attrs.optInt("NORMAL", -1)
                var hasNormals = false
                if (normAccIdx >= 0) {
                    val normAcc = accessors.optJSONObject(normAccIdx)
                    val normView = normAcc?.let { bufferViews.optJSONObject(it.optInt("bufferView", -1)) }
                    if (normAcc != null && normView != null) {
                        val nCount = normAcc.optInt("count")
                        val nByteOffset = normAcc.optInt("byteOffset", 0)
                        val nViewOffset = normView.optInt("byteOffset", 0)
                        val nStride = normView.optInt("byteStride", 12).takeIf { it > 0 } ?: 12
                        val nStart = nViewOffset + nByteOffset
                        if (nCount >= posCount) {
                            for (i in 0 until posCount) {
                                val off = nStart + i * nStride
                                if (off + 12 > bin.capacity()) break
                                outNorms.add(bin.getFloat(off))
                                outNorms.add(bin.getFloat(off + 4))
                                outNorms.add(bin.getFloat(off + 8))
                            }
                            hasNormals = outNorms.size / 3 == outVerts.size / 3
                        }
                    }
                }
                if (!hasNormals) {
                    // Fill temporary zero normals; compute after
                    for (i in 0 until posCount) {
                        outNorms.add(0f); outNorms.add(0f); outNorms.add(0f)
                    }
                }

                // Indices
                val idxAccIdx = prim.optInt("indices", -1)
                if (idxAccIdx >= 0) {
                    val idxAcc = accessors.optJSONObject(idxAccIdx)
                    val idxView = idxAcc?.let { bufferViews.optJSONObject(it.optInt("bufferView", -1)) }
                    if (idxAcc != null && idxView != null) {
                        val idxCount = idxAcc.optInt("count")
                        val compType = idxAcc.optInt("componentType", 5123)
                        val idxByteOffset = idxAcc.optInt("byteOffset", 0)
                        val idxViewOffset = idxView.optInt("byteOffset", 0)
                        val idxStart = idxViewOffset + idxByteOffset

                        for (i in 0 until idxCount) {
                            val idx = when (compType) {
                                5121 -> (bin.get(idxStart + i).toInt() and 0xFF)
                                5123 -> (bin.getShort(idxStart + i * 2).toInt() and 0xFFFF)
                                5125 -> bin.getInt(idxStart + i * 4)
                                else -> 0
                            }
                            outIndices.add(baseVertOffset + idx)
                        }
                    }
                } else {
                    for (i in 0 until posCount) {
                        outIndices.add(baseVertOffset + i)
                    }
                }
            }
        }

        if (outVerts.size < 9 || outIndices.isEmpty()) return null

        val vertices = outVerts.toFloatArray()
        val normals = outNorms.toFloatArray()
        val indices = outIndices.toIntArray()

        computeNormalsIfNeeded(vertices, normals, indices)

        return MyraMesh(vertices, normals, indices)
    }

    private fun computeNormalsIfNeeded(verts: FloatArray, norms: FloatArray, indices: IntArray) {
        var nonZero = false
        for (n in norms) {
            if (n != 0f) { nonZero = true; break }
        }
        if (nonZero) return

        var i = 0
        while (i + 2 < indices.size) {
            val ia = indices[i] * 3
            val ib = indices[i + 1] * 3
            val ic = indices[i + 2] * 3
            i += 3

            val ax = verts[ia]; val ay = verts[ia + 1]; val az = verts[ia + 2]
            val bx = verts[ib]; val by = verts[ib + 1]; val bz = verts[ib + 2]
            val cx = verts[ic]; val cy = verts[ic + 1]; val cz = verts[ic + 2]

            val ux = bx - ax; val uy = by - ay; val uz = bz - az
            val vx = cx - ax; val vy = cy - ay; val vz = cz - az

            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx

            for (idx in intArrayOf(ia, ib, ic)) {
                norms[idx] += nx
                norms[idx + 1] += ny
                norms[idx + 2] += nz
            }
        }

        var i2 = 0
        while (i2 < norms.size) {
            val x = norms[i2]; val y = norms[i2 + 1]; val z = norms[i2 + 2]
            val len = kotlin.math.sqrt(x * x + y * y + z * z)
            if (len > 0.00001f) {
                norms[i2] = x / len
                norms[i2 + 1] = y / len
                norms[i2 + 2] = z / len
            } else {
                norms[i2] = 0f; norms[i2 + 1] = 1f; norms[i2 + 2] = 0f
            }
            i2 += 3
        }
    }

    private fun loadObj(input: InputStream): MyraMesh? {
        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
        val indices = ArrayList<Int>()
        val normMap = HashMap<Int, Int>()

        input.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val t = line.trim()
                when {
                    t.startsWith("v ") -> {
                        val p = t.split(Regex("\\s+"))
                        if (p.size >= 4) {
                            verts.add(p[1].toFloatOrNull() ?: 0f)
                            verts.add(p[2].toFloatOrNull() ?: 0f)
                            verts.add(p[3].toFloatOrNull() ?: 0f)
                        }
                    }
                    t.startsWith("vn ") -> {
                        val p = t.split(Regex("\\s+"))
                        if (p.size >= 4) {
                            norms.add(p[1].toFloatOrNull() ?: 0f)
                            norms.add(p[2].toFloatOrNull() ?: 0f)
                            norms.add(p[3].toFloatOrNull() ?: 0f)
                        }
                    }
                    t.startsWith("f ") -> {
                        val parts = t.split(Regex("\\s+")).drop(1)
                        for (i in 1 until parts.size - 1) {
                            val a = parseObjFaceVertex(parts[0], verts, norms, normMap)
                            val b = parseObjFaceVertex(parts[i], verts, norms, normMap)
                            val c = parseObjFaceVertex(parts[i + 1], verts, norms, normMap)
                            indices.add(a); indices.add(b); indices.add(c)
                        }
                    }
                }
            }
        }
        if (verts.isEmpty() || indices.isEmpty()) return null
        return MyraMesh(verts.toFloatArray(), norms.toFloatArray(), indices.toIntArray())
    }

    private fun parseObjFaceVertex(
        token: String,
        verts: ArrayList<Float>,
        norms: ArrayList<Float>,
        normMap: HashMap<Int, Int>
    ): Int {
        val p = token.split("/")
        val vIdx = (p.getOrNull(0)?.toIntOrNull() ?: 1) - 1
        val nIdx = p.getOrNull(2)?.toIntOrNull()

        if (nIdx == null) return vIdx.coerceAtLeast(0)

        val key = (vIdx shl 16) xor nIdx
        normMap[key]?.let { return it }

        val newIdx = verts.size / 3
        val nBase = (nIdx - 1) * 3
        if (nBase + 2 < norms.size) {
            norms.add(norms[nBase])
            norms.add(norms[nBase + 1])
            norms.add(norms[nBase + 2])
        } else {
            norms.add(0f); norms.add(1f); norms.add(0f)
        }
        normMap[key] = newIdx
        return newIdx
    }

    private fun normalize(mesh: MyraMesh): MyraMesh {
        val v = mesh.vertices
        if (v.size < 3) return mesh

        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE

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
        val scale = if (extent > 0.0001f) 1.6f / extent else 1f

        i = 0
        while (i < v.size) {
            v[i] = (v[i] - cx) * scale
            v[i + 1] = (v[i + 1] - cy) * scale
            v[i + 2] = (v[i + 2] - cz) * scale
            i += 3
        }
        return mesh
    }

    fun generateSphereMesh(): MyraMesh {
        val stacks = 22
        val slices = 30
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
