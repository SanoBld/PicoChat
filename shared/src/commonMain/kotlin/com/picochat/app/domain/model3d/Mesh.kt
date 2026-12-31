// Triangles of a 3D model, whatever file or code they come from.
package com.picochat.app.domain.model3d

/** [points] holds x, y, z of the three corners of every triangle; [colors] one ARGB per triangle, 0 = no colour given. */
class Mesh(val points: FloatArray, val colors: IntArray, val warnings: List<String> = emptyList()) {
    val triangles: Int get() = colors.size

    /** minX, minY, minZ, maxX, maxY, maxZ. */
    val bounds: FloatArray by lazy {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in points.indices) {
            val a = i % 3
            if (points[i] < b[a]) b[a] = points[i]
            if (points[i] > b[a + 3]) b[a + 3] = points[i]
        }
        if (triangles == 0) b.fill(0f)
        b
    }

    /** Binary STL, the file 3D printers read. */
    fun toStl(): ByteArray {
        val out = ByteArray(84 + 50 * triangles)
        fun int(at: Int, v: Int) {
            for (i in 0..3) out[at + i] = (v shr (8 * i)).toByte()
        }
        int(80, triangles)
        for (t in 0 until triangles) {
            val p = t * 9
            val ux = points[p + 3] - points[p]; val uy = points[p + 4] - points[p + 1]; val uz = points[p + 5] - points[p + 2]
            val vx = points[p + 6] - points[p]; val vy = points[p + 7] - points[p + 1]; val vz = points[p + 8] - points[p + 2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val l = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (l > 0) { nx /= l; ny /= l; nz /= l }
            val at = 84 + 50 * t
            int(at, nx.toRawBits()); int(at + 4, ny.toRawBits()); int(at + 8, nz.toRawBits())
            for (k in 0 until 9) int(at + 12 + 4 * k, points[p + k].toRawBits())
        }
        return out
    }
}

/** A model that cannot be read or built. The message is shown to the person. */
class ModelError(message: String) : Exception(message)

internal const val MAX_TRIANGLES = 400_000

internal class MeshBuilder {
    private var points = FloatArray(9 * 256)
    private var colors = IntArray(256)
    var count = 0
        private set

    fun add(
        ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, color: Int = 0,
    ) {
        if (count == MAX_TRIANGLES) throw ModelError("too big")
        if (count == colors.size) {
            colors = colors.copyOf(count * 2)
            points = points.copyOf(count * 2 * 9)
        }
        val p = count * 9
        points[p] = ax; points[p + 1] = ay; points[p + 2] = az
        points[p + 3] = bx; points[p + 4] = by; points[p + 5] = bz
        points[p + 6] = cx; points[p + 7] = cy; points[p + 8] = cz
        colors[count++] = color
    }

    fun build(warnings: List<String> = emptyList()): Mesh {
        if (count == 0) throw ModelError("empty")
        val p = points.copyOf(count * 9)
        if (p.any { !it.isFinite() }) throw ModelError("bad numbers")
        return Mesh(p, colors.copyOf(count), warnings)
    }
}
