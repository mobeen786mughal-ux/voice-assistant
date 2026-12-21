package com.mobeen786mughal.voiceassistant.render
import android.content.Context
data class MyraMesh(val vertices: FloatArray, val normals: FloatArray, val indices: IntArray)
object MyraModelLoader {
    fun loadFromAssets(context: Context): MyraMesh = MyraMesh(floatArrayOf(), floatArrayOf(), intArrayOf())
    fun generateSphereMesh(): MyraMesh = MyraMesh(floatArrayOf(), floatArrayOf(), intArrayOf())
}
