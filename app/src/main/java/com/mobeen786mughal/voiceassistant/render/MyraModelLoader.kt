package com.mobeen786mughal.voiceassistant.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

data class GlbNode(
    var baseTranslation: FloatArray = floatArrayOf(0f,0f,0f),
    var baseRotation: FloatArray = floatArrayOf(0f,0f,0f,1f),
    var baseScale: FloatArray = floatArrayOf(1f,1f,1f),
    var baseMatrix: FloatArray = FloatArray(16),
    var hasMatrix: Boolean = false,
    var children: List<Int> = emptyList()
)
data class GlbSkin(val joints: List<Int>, val inverseBindMatrices: FloatArray)
data class GlbChannel(val nodeIndex: Int, val path: Int, val times: FloatArray, val values: FloatArray, val components: Int, val interpolation: String)
data class GlbAnimation(val name: String, val channels: List<GlbChannel>, val duration: Float)
data class GlbPrimitive(
    var positions: FloatArray,
    var normals: FloatArray,
    var texCoords: FloatArray?,
    var indices: IntArray,
    var jointIndices: IntArray?,
    var weights: FloatArray?,
    var skinIndex: Int,
    var bitmap: Bitmap?,
    var baseColor: FloatArray
)
data class GlbModel(val primitives: List<GlbPrimitive>, val nodes: List<GlbNode>, val rootNodes: List<Int>, val skins: List<GlbSkin>, val animations: List<GlbAnimation>)

object MyraModelLoader {

    fun loadFromAssets(ctx: Context): GlbModel {
        val bytes = ctx.assets.open("myra.glb").readBytes()
        return parseGlb(bytes)
    }

    fun generateSphereModel(): GlbModel {
        val pos = mutableListOf<Float>(); val norm = mutableListOf<Float>(); val idx = mutableListOf<Int>(); val uv = mutableListOf<Float>()
        val seg = 24; val ring = 16
        for (y in 0..ring) {
            val v = y.toFloat()/ring; val phi = v*Math.PI
            for (x in 0..seg) {
                val u = x.toFloat()/seg; val theta = u*2*Math.PI
                val px = (Math.sin(phi)*Math.cos(theta)).toFloat(); val py = Math.cos(phi).toFloat(); val pz = (Math.sin(phi)*Math.sin(theta)).toFloat()
                pos.add(px); pos.add(py); pos.add(pz); norm.add(px); norm.add(py); norm.add(pz); uv.add(u); uv.add(v)
            }
        }
        for (y in 0 until ring) for (x in 0 until seg) {
            val a = y*(seg+1)+x; val b = a+seg+1
            idx.add(a); idx.add(b); idx.add(a+1); idx.add(b); idx.add(b+1); idx.add(a+1)
        }
        val prim = GlbPrimitive(pos.toFloatArray(), norm.toFloatArray(), uv.toFloatArray(), idx.toIntArray(), null, null, -1, null, floatArrayOf(1f,1f,1f,1f))
        val node = GlbNode()
        return GlbModel(listOf(prim), listOf(node), listOf(0), emptyList(), emptyList())
    }

    private fun parseGlb(bytes: ByteArray): GlbModel {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.int; buf.int; val totalLen = buf.int
        val chunkLen = buf.int; val chunkType = buf.int
        val jsonBytes = ByteArray(chunkLen); buf.get(jsonBytes)
        val json = JSONObject(String(jsonBytes, Charsets.UTF_8))
        var binBytes = ByteArray(0); var binOffset = 0
        if (buf.remaining() >= 8) {
            val binLen = buf.int; val binType = buf.int
            binBytes = ByteArray(binLen); buf.get(binBytes); binOffset = 0
        }
        val binBuf = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)

        fun getAccessor(idx: Int): JSONObject = json.getJSONArray("accessors").getJSONObject(idx)
        fun getBufferView(idx: Int): JSONObject = json.getJSONArray("bufferViews").getJSONObject(idx)
        fun readFloats(accIdx: Int): FloatArray {
            val acc = getAccessor(accIdx); val bv = getBufferView(acc.getInt("bufferView"))
            val byteOffset = (bv.optInt("byteOffset",0) + acc.optInt("byteOffset",0))
            val count = acc.getInt("count"); val type = acc.getString("type")
            val comp = when(type){ "SCALAR"->1; "VEC2"->2; "VEC3"->3; "VEC4"->4; "MAT4"->16; else->3 }
            val out = FloatArray(count*comp)
            val compType = acc.getInt("componentType")
            for (i in out.indices) {
                val off = byteOffset + i*4
                // 5126 = FLOAT
                out[i] = if (compType==5126) binBuf.getFloat(off) else 0f
            }
            return out
        }
        fun readIndices(accIdx: Int): IntArray {
            val acc = getAccessor(accIdx); val bv = getBufferView(acc.getInt("bufferView"))
            val byteOffset = (bv.optInt("byteOffset",0) + acc.optInt("byteOffset",0))
            val count = acc.getInt("count"); val compType = acc.getInt("componentType")
            val out = IntArray(count)
            for (i in 0 until count) {
                val off = byteOffset + i * when(compType){ 5121->1; 5123->2; else->4 }
                out[i] = when(compType){ 5121-> binBuf.get(off).toInt() and 0xFF; 5123-> binBuf.getShort(off).toInt() and 0xFFFF; else-> binBuf.getInt(off) }
            }
            return out
        }
        fun readJoints(accIdx: Int): IntArray {
            val acc = getAccessor(accIdx); val bv = getBufferView(acc.getInt("bufferView"))
            val byteOffset = (bv.optInt("byteOffset",0) + acc.optInt("byteOffset",0))
            val count = acc.getInt("count"); val compType = acc.getInt("componentType")
            val out = IntArray(count*4)
            for (i in 0 until count*4) {
                val off = byteOffset + i * when(compType){ 5121->1; 5123->2; else->4 }
                out[i] = when(compType){ 5121-> binBuf.get(off).toInt() and 0xFF; 5123-> binBuf.getShort(off).toInt() and 0xFFFF; else-> binBuf.getInt(off) }
            }
            return out
        }

        // --- TEXTURE LOADING FIX ---
        val imagesArr = json.optJSONArray("images") ?: JSONArray()
        val texturesArr = json.optJSONArray("textures") ?: JSONArray()
        val materialsArr = json.optJSONArray("materials") ?: JSONArray()
        val bitmapCache = HashMap<Int, Bitmap?>()
        fun getBitmapForMaterial(matIdx: Int): Bitmap? {
            if (matIdx < 0 || matIdx >= materialsArr.length()) return null
            if (bitmapCache.containsKey(matIdx)) return bitmapCache[matIdx]
            var result: Bitmap? = null
            try {
                val mat = materialsArr.getJSONObject(matIdx)
                val pbr = mat.optJSONObject("pbrMetallicRoughness")
                val texInfo = pbr?.optJSONObject("baseColorTexture")
                if (texInfo != null) {
                    val texIdx = texInfo.optInt("index", -1)
                    if (texIdx >= 0 && texIdx < texturesArr.length()) {
                        val tex = texturesArr.getJSONObject(texIdx)
                        val imgIdx = tex.optInt("source", -1)
                        if (imgIdx >= 0 && imgIdx < imagesArr.length()) {
                            val img = imagesArr.getJSONObject(imgIdx)
                            if (img.has("bufferView")) {
                                val bv = getBufferView(img.getInt("bufferView"))
                                val off = bv.optInt("byteOffset",0)
                                val len = bv.getInt("byteLength")
                                val b = binBytes.copyOfRange(off, off+len)
                                result = BitmapFactory.decodeByteArray(b, 0, b.size)
                            } else if (img.has("uri")) {
                                // External file - try assets
                                try { val s = ctxAssetsHack(img.getString("uri")); if (s!=null) result = s } catch(_: Throwable){}
                            }
                        }
                    }
                }
            } catch(_: Throwable){}
            bitmapCache[matIdx] = result
            return result
        }
        fun getBaseColorForMaterial(matIdx: Int): FloatArray {
            if (matIdx < 0 || matIdx >= materialsArr.length()) return floatArrayOf(1f,1f,1f,1f)
            val mat = materialsArr.getJSONObject(matIdx)
            val pbr = mat.optJSONObject("pbrMetallicRoughness")
            val arr = pbr?.optJSONArray("baseColorFactor")
            if (arr != null && arr.length()>=3) {
                val r = arr.getDouble(0).toFloat(); val g = arr.getDouble(1).toFloat(); val b = arr.getDouble(2).toFloat()
                // Agar baseColor black hai aur texture hai to white rakho taake texture ka color aaye
                val hasTex = pbr.optJSONObject("baseColorTexture") != null
                if (r < 0.01f && g < 0.01f && b < 0.01f && hasTex) return floatArrayOf(1f,1f,1f,1f)
                return floatArrayOf(r,g,b,1f)
            }
            return floatArrayOf(1f,1f,1f,1f)
        }

        // Nodes
        val nodesArr = json.optJSONArray("nodes") ?: JSONArray()
        val nodes = mutableListOf<GlbNode>()
        for (i in 0 until nodesArr.length()) {
            val n = nodesArr.getJSONObject(i)
            val node = GlbNode()
            if (n.has("translation")) { val a=n.getJSONArray("translation"); node.baseTranslation=floatArrayOf(a.getDouble(0).toFloat(),a.getDouble(1).toFloat(),a.getDouble(2).toFloat()) }
            if (n.has("rotation")) { val a=n.getJSONArray("rotation"); node.baseRotation=floatArrayOf(a.getDouble(0).toFloat(),a.getDouble(1).toFloat(),a.getDouble(2).toFloat(),a.getDouble(3).toFloat()) }
            if (n.has("scale")) { val a=n.getJSONArray("scale"); node.baseScale=floatArrayOf(a.getDouble(0).toFloat(),a.getDouble(1).toFloat(),a.getDouble(2).toFloat()) }
            if (n.has("matrix")) { val a=n.getJSONArray("matrix"); for(k in 0..15) node.baseMatrix[k]=a.getDouble(k).toFloat(); node.hasMatrix=true }
            if (n.has("children")) { val a=n.getJSONArray("children"); val l=mutableListOf<Int>(); for(k in 0 until a.length()) l.add(a.getInt(k)); node.children=l }
            nodes.add(node)
        }
        val scenes = json.optJSONArray("scenes") ?: JSONArray()
        val rootNodes = mutableListOf<Int>()
        if (scenes.length()>0) { val r = scenes.getJSONObject(json.optInt("scene",0)).optJSONArray("nodes"); if (r!=null) for(i in 0 until r.length()) rootNodes.add(r.getInt(i)) }
        if (rootNodes.isEmpty()) for(i in nodes.indices) rootNodes.add(i)

        // Skins
        val skinsArr = json.optJSONArray("skins") ?: JSONArray()
        val skins = mutableListOf<GlbSkin>()
        for (i in 0 until skinsArr.length()) {
            val s = skinsArr.getJSONObject(i)
            val jointsArr = s.getJSONArray("joints"); val joints=mutableListOf<Int>(); for(k in 0 until jointsArr.length()) joints.add(jointsArr.getInt(k))
            val ibm = if (s.has("inverseBindMatrices")) readFloats(s.getInt("inverseBindMatrices")) else FloatArray(joints.size*16).also{ for(j in joints.indices) it[j*16+0]=1f; it[j*16+5]=1f; it[j*16+10]=1f; it[j*16+15]=1f }
            skins.add(GlbSkin(joints, ibm))
        }

        // Meshes / Primitives
        val meshesArr = json.optJSONArray("meshes") ?: JSONArray()
        val prims = mutableListOf<GlbPrimitive>()
        for (m in 0 until meshesArr.length()) {
            val mesh = meshesArr.getJSONObject(m)
            val primArr = mesh.getJSONArray("primitives")
            for (p in 0 until primArr.length()) {
                val prim = primArr.getJSONObject(p)
                val attrs = prim.getJSONObject("attributes")
                val pos = readFloats(attrs.getInt("POSITION"))
                val norm = if (attrs.has("NORMAL")) readFloats(attrs.getInt("NORMAL")) else FloatArray(pos.size).also{ for(i in pos.indices step 3) it[i+1]=1f }
                val uv = if (attrs.has("TEXCOORD_0")) readFloats(attrs.getInt("TEXCOORD_0")) else null
                val idx = if (prim.has("indices")) readIndices(prim.getInt("indices")) else IntArray(pos.size/3){it}
                var joints: IntArray? = null; var weights: FloatArray? = null
                if (attrs.has("JOINTS_0")) joints = readJoints(attrs.getInt("JOINTS_0"))
                if (attrs.has("WEIGHTS_0")) weights = readFloats(attrs.getInt("WEIGHTS_0"))
                val matIdx = prim.optInt("material", -1)
                val skinIdx = prim.optInt("skin", if (skins.isNotEmpty()) 0 else -1)
                // Agar mesh me skin nahi likha to 0 use karo agar skin hai
                val finalSkin = if (prim.has("skin")) prim.getInt("skin") else if (skins.isNotEmpty()) 0 else -1
                val bmp = getBitmapForMaterial(matIdx)
                val baseCol = getBaseColorForMaterial(matIdx)
                prims.add(GlbPrimitive(pos, norm, uv, idx, joints, weights, finalSkin, bmp, baseCol))
            }
        }

        // Animations
        val animsArr = json.optJSONArray("animations") ?: JSONArray()
        val anims = mutableListOf<GlbAnimation>()
        for (a in 0 until animsArr.length()) {
            val anim = animsArr.getJSONObject(a)
            val channels = mutableListOf<GlbChannel>(); var dur = 0f
            val samplers = anim.getJSONArray("samplers"); val chArr = anim.getJSONArray("channels")
            for (c in 0 until chArr.length()) {
                val ch = chArr.getJSONObject(c); val samp = samplers.getJSONObject(ch.getInt("sampler"))
                val times = readFloats(samp.getInt("input")); val vals = readFloats(samp.getInt("output"))
                val path = when(ch.getJSONObject("target").getString("path")){ "translation"->0; "rotation"->1; "scale"->2; else->0 }
                val comps = if (path==1) 4 else 3
                if (times.isNotEmpty()) dur = max(dur, times.maxOrNull() ?: 0f)
                channels.add(GlbChannel(ch.getJSONObject("target").getInt("node"), path, times, vals, comps, samp.optString("interpolation","LINEAR")))
            }
            anims.add(GlbAnimation(anim.optString("name","anim"), channels, dur))
        }
        return GlbModel(prims, nodes, rootNodes, skins, anims)
    }
    private var ctxAssetsHack: ((String)->Bitmap?)? = null
}
