// Draws a mesh into pixels with a depth buffer: no graphics library, so it is the same on every system.
package com.picochat.app.domain.model3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Where the model is seen from. [yaw] and [pitch] in radians, [zoom] 1 = the whole model, pan in parts of the view. */
data class View3d(val yaw: Float = -0.75f, val pitch: Float = 0.5f, val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)

internal object Renderer {
    /** ARGB pixels of [mesh], transparent around it. */
    fun draw(mesh: Mesh, view: View3d, width: Int, height: Int, color: Int, wire: Boolean): IntArray {
        val pixels = IntArray(width * height)
        val depth = FloatArray(width * height) { -Float.MAX_VALUE }
        val b = mesh.bounds
        val cx = (b[0] + b[3]) / 2
        val cy = (b[1] + b[4]) / 2
        val cz = (b[2] + b[5]) / 2
        val dx = b[3] - b[0]
        val dy = b[4] - b[1]
        val dz = b[5] - b[2]
        val radius = (sqrt(dx * dx + dy * dy + dz * dz) / 2).coerceAtLeast(1e-6f)
        val scale = minOf(width, height) * 0.46f / radius * view.zoom
        val cosY = cos(view.yaw)
        val sinY = sin(view.yaw)
        val cosP = cos(view.pitch)
        val sinP = sin(view.pitch)
        val distance = radius * 5
        val midX = width / 2f + view.panX * width
        val midY = height / 2f + view.panY * height
        val sx = FloatArray(3)
        val sy = FloatArray(3)
        val sz = FloatArray(3) // larger = nearer
        val ex = FloatArray(3)
        val ey = FloatArray(3)
        val ez = FloatArray(3)
        val p = mesh.points
        for (t in 0 until mesh.triangles) {
            for (i in 0..2) {
                val at = t * 9 + i * 3
                val x = p[at] - cx
                val y = p[at + 1] - cy
                val z = p[at + 2] - cz
                // Turn around the vertical axis, then tip towards the viewer.
                val rx = x * cosY - y * sinY
                val ry = x * sinY + y * cosY
                val up = z * cosP + ry * sinP
                val near = -ry * cosP + z * sinP
                ex[i] = rx; ey[i] = up; ez[i] = near
                val k = distance / (distance - near).coerceAtLeast(radius * 0.05f)
                sx[i] = midX + rx * scale * k
                sy[i] = midY - up * scale * k
                sz[i] = k
            }
            val area = (sx[1] - sx[0]) * (sy[2] - sy[0]) - (sy[1] - sy[0]) * (sx[2] - sx[0])
            if (abs(area) < 1e-6f) continue
            val minX = maxOf(0, minOf(sx[0], sx[1], sx[2]).toInt())
            val maxX = minOf(width - 1, maxOf(sx[0], sx[1], sx[2]).toInt() + 1)
            val minY = maxOf(0, minOf(sy[0], sy[1], sy[2]).toInt())
            val maxY = minOf(height - 1, maxOf(sy[0], sy[1], sy[2]).toInt() + 1)
            if (minX > maxX || minY > maxY) continue

            // Light from the upper left, behind the viewer. Both sides are lit: files are not always turned the right way.
            val ux = ex[1] - ex[0]; val uy = ey[1] - ey[0]; val uz = ez[1] - ez[0]
            val vx = ex[2] - ex[0]; val vy = ey[2] - ey[0]; val vz = ez[2] - ez[0]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val length = sqrt(nx * nx + ny * ny + nz * nz)
            if (length <= 0f) continue
            nx /= length; ny /= length; nz /= length
            if (nz < 0) { nx = -nx; ny = -ny; nz = -nz }
            val light = 0.34f + 0.66f * maxOf(0f, nx * -0.41f + ny * 0.5f + nz * 0.76f)
            val base = mesh.colors[t].let { if (it == 0) color else it }
            val shaded = shade(base, light)
            val edgeColor = shade(base, light * 0.45f)

            // Heights of the triangle, to know the distance of a pixel to each edge (wireframe).
            val inv = 1f / area
            val h0 = abs(area) / sqrt((sx[2] - sx[1]) * (sx[2] - sx[1]) + (sy[2] - sy[1]) * (sy[2] - sy[1]))
            val h1 = abs(area) / sqrt((sx[0] - sx[2]) * (sx[0] - sx[2]) + (sy[0] - sy[2]) * (sy[0] - sy[2]))
            val h2 = abs(area) / sqrt((sx[1] - sx[0]) * (sx[1] - sx[0]) + (sy[1] - sy[0]) * (sy[1] - sy[0]))
            for (y in minY..maxY) {
                val py = y + 0.5f
                for (x in minX..maxX) {
                    val px = x + 0.5f
                    val w0 = ((sx[2] - sx[1]) * (py - sy[1]) - (sy[2] - sy[1]) * (px - sx[1])) * inv
                    if (w0 < -1e-4f) continue
                    val w1 = ((sx[0] - sx[2]) * (py - sy[2]) - (sy[0] - sy[2]) * (px - sx[2])) * inv
                    if (w1 < -1e-4f) continue
                    val w2 = 1f - w0 - w1
                    if (w2 < -1e-4f) continue
                    val z = w0 * sz[0] + w1 * sz[1] + w2 * sz[2]
                    val at = y * width + x
                    // Faces that lie on each other: the first one stays, or the two would speckle.
                    if (z <= depth[at] + 1e-5f) continue
                    depth[at] = z
                    pixels[at] = if (wire && minOf(w0 * h0, w1 * h1, w2 * h2) < 1.1f) edgeColor else shaded
                }
            }
        }
        return pixels
    }

    private fun shade(c: Int, k: Float): Int {
        val r = (((c shr 16) and 255) * k).toInt().coerceIn(0, 255)
        val g = (((c shr 8) and 255) * k).toInt().coerceIn(0, 255)
        val b = ((c and 255) * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
