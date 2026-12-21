package com.mobeen786mughal.voiceassistant.render
import android.content.Context
import kotlin.math.cos
import kotlin.math.sin
data class MyraMesh(val vertices: FloatArray, val normals: FloatArray, val indices: IntArray)
object MyraModelLoader {
    fun loadFromAssets(context: Context): MyraMesh = generateSphereMesh()
    fun generateSphereMesh(): MyraMesh {
        val stacks = 16; val slices = 24
        val v = ArrayList<Float>(); val n = ArrayList<Float>(); val i = ArrayList<Int>()
        for (st in 0..stacks) {
            val phi = Math.PI * st / stacks; val y = cos(phi).toFloat(); val r = sin(phi).toFloat()
            for (sl in 0..slices) {
                val th = 2.0 * Math.PI * sl / slices
                val x = (r * cos(th)).toFloat(); val z = (r * sin(th)).toFloat()
                v.add(x); v.add(y); v.add(z); n.add(x); n.add(y); n.add(z)
            }
        }
        for (st in 0 until stacks) for (sl in 0 until slices) {
            val a = st * (slices + 1) + sl; val b = a + slices + 1; val c = a + 1; val d = b + 1
            i.add(a); i.add(b); i.add(c); i.add(c); i.add(b); i.add(d)
        }
        return MyraMesh(v.toFloatArray(), n.toFloatArray(), i.toIntArray())
    }
}
