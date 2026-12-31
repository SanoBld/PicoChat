// Readers for the 3D files an AI can write (OBJ, STL, PLY, OFF, glTF) and for the binary ones a person may attach.
package com.picochat.app.domain.model3d

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

internal object MeshFormats {
    private val spaces = Regex("\\s+")

    private fun words(line: String) = line.trim().split(spaces)

    private fun num(s: String): Float = s.toFloatOrNull() ?: throw ModelError("bad number: ${s.take(20)}")

    fun rgb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)

    private fun channel(v: Float) = (v.coerceIn(0f, 1f) * 255).roundToInt()

    /** A polygon as a fan of triangles. */
    private fun MeshBuilder.face(p: FloatArray, idx: List<Int>, color: Int) {
        if (idx.any { it < 0 || it * 3 + 2 >= p.size }) throw ModelError("face points outside the model")
        for (i in 1 until idx.size - 1) {
            val a = idx[0] * 3; val b = idx[i] * 3; val c = idx[i + 1] * 3
            add(p[a], p[a + 1], p[a + 2], p[b], p[b + 1], p[b + 2], p[c], p[c + 1], p[c + 2], color)
        }
    }

    private class Floats {
        var data = FloatArray(1024)
        var size = 0
        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = v
        }
    }

    /** Usual material names, for OBJ files written without their .mtl. */
    private val named = mapOf(
        "red" to 0xFFD32F2F, "rouge" to 0xFFD32F2F, "green" to 0xFF388E3C, "vert" to 0xFF388E3C, "blue" to 0xFF1976D2, "bleu" to 0xFF1976D2,
        "yellow" to 0xFFFBC02D, "jaune" to 0xFFFBC02D, "orange" to 0xFFF57C00, "brown" to 0xFF795548, "wood" to 0xFF9C6B43, "bois" to 0xFF9C6B43,
        "white" to 0xFFF5F5F5, "blanc" to 0xFFF5F5F5, "black" to 0xFF303030, "noir" to 0xFF303030, "gray" to 0xFF9E9E9E, "grey" to 0xFF9E9E9E,
        "gris" to 0xFF9E9E9E, "metal" to 0xFFB0BEC5, "gold" to 0xFFD4AF37, "silver" to 0xFFC0C0C0, "pink" to 0xFFEC6090, "purple" to 0xFF7E57C2,
        "glass" to 0xFFB3E5FC, "leaf" to 0xFF43A047,
    )

    fun obj(text: String): Mesh {
        val v = Floats()
        val colors = HashMap<Int, Int>()
        val out = MeshBuilder()
        var color = 0
        for (line in text.lineSequence()) {
            val w = words(line.substringBefore('#'))
            when (w[0]) {
                "v" -> if (w.size >= 4) {
                    if (w.size >= 7) colors[v.size / 3] = rgb(num(w[4]), num(w[5]), num(w[6]))
                    for (i in 1..3) v.add(num(w[i]))
                }
                "usemtl" -> {
                    val name = w.drop(1).joinToString(" ").lowercase()
                    color = named.entries.firstOrNull { it.key in name }?.value?.toInt() ?: 0
                }
                "f" -> {
                    val count = v.size / 3
                    val idx = w.drop(1).mapNotNull { part ->
                        part.substringBefore('/').toIntOrNull()?.let { if (it < 0) count + it else it - 1 }
                    }
                    if (idx.size >= 3) out.face(v.data.copyOf(v.size), idx, colors[idx[0]] ?: color)
                }
            }
        }
        return out.build()
    }

    fun stl(bytes: ByteArray): Mesh {
        // Binary: the size says so. ("solid" at the start proves nothing.)
        if (bytes.size >= 84) {
            val n = int(bytes, 80)
            if (n >= 0 && 84L + 50L * n == bytes.size.toLong()) {
                val out = MeshBuilder()
                for (t in 0 until n) {
                    val at = 84 + 50 * t + 12
                    val p = FloatArray(9) { Float.fromBits(int(bytes, at + 4 * it)) }
                    out.add(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], p[8])
                }
                return out.build()
            }
        }
        val out = MeshBuilder()
        val corner = Floats()
        for (line in bytes.decodeToString().lineSequence()) {
            val w = words(line)
            if (w[0].equals("vertex", true) && w.size >= 4) for (i in 1..3) corner.add(num(w[i]))
            if (w[0].equals("endloop", true) || w[0].equals("endfacet", true)) {
                if (corner.size >= 9) out.face(corner.data.copyOf(corner.size), (0 until corner.size / 3).toList(), 0)
                corner.size = 0
            }
        }
        return out.build()
    }

    fun off(text: String): Mesh {
        val lines = text.lineSequence().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.iterator()
        fun next(): String = if (lines.hasNext()) lines.next() else throw ModelError("file cut short")
        var head = next()
        if (head.startsWith("OFF") || head.startsWith("COFF")) head = head.substringAfter("OFF").trim().ifEmpty { next() }
        val (nv, nf) = words(head).let { num(it[0]).toInt() to num(it.getOrElse(1) { "0" }).toInt() }
        val v = Floats()
        repeat(nv) { words(next()).take(3).forEach { v.add(num(it)) } }
        val p = v.data.copyOf(v.size)
        val out = MeshBuilder()
        repeat(nf) {
            val w = words(next())
            val n = num(w[0]).toInt()
            out.face(p, (1..n).map { num(w.getOrElse(it) { "" }).toInt() }, 0)
        }
        return out.build()
    }

    private fun int(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 255) or ((b[at + 1].toInt() and 255) shl 8) or ((b[at + 2].toInt() and 255) shl 16) or ((b[at + 3].toInt() and 255) shl 24)

    private class PlyProp(val name: String, val type: String, val countType: String?)

    private class PlyElement(val name: String, val count: Int, val props: MutableList<PlyProp> = mutableListOf())

    private fun size(type: String) = when (type) {
        "char", "uchar", "int8", "uint8" -> 1
        "short", "ushort", "int16", "uint16" -> 2
        "double", "float64" -> 8
        else -> 4
    }

    fun ply(bytes: ByteArray): Mesh {
        val head = bytes.copyOf(minOf(bytes.size, 8192)).decodeToString()
        val end = head.indexOf("end_header")
        if (!head.startsWith("ply") || end < 0) throw ModelError("not a PLY file")
        val start = head.indexOf('\n', end) + 1
        var ascii = true
        val elements = mutableListOf<PlyElement>()
        for (line in head.substring(0, end).lineSequence()) {
            val w = words(line)
            when (w[0]) {
                "format" -> {
                    if (w.getOrNull(1) == "binary_big_endian") throw ModelError("big-endian PLY is not read")
                    ascii = w.getOrNull(1) == "ascii"
                }
                "element" -> elements += PlyElement(w[1], num(w[2]).toInt())
                "property" -> elements.lastOrNull()?.props?.add(
                    if (w[1] == "list") PlyProp(w[4], w[3], w[2]) else PlyProp(w[2], w[1], null),
                )
            }
        }
        // The body as a flow of numbers, text or binary.
        val tokens = if (ascii) bytes.decodeToString(start).splitToSequence(spaces).filter { it.isNotEmpty() }.iterator() else null
        var at = start
        fun read(type: String): Float {
            if (tokens != null) return if (tokens.hasNext()) num(tokens.next()) else throw ModelError("file cut short")
            val n = size(type)
            if (at + n > bytes.size) throw ModelError("file cut short")
            var bits = 0L
            for (i in 0 until n) bits = bits or ((bytes[at + i].toLong() and 255) shl (8 * i))
            at += n
            return when (type) {
                "float", "float32" -> Float.fromBits(bits.toInt())
                "double", "float64" -> Double.fromBits(bits).toFloat()
                "char", "int8" -> bits.toByte().toFloat()
                "short", "int16" -> bits.toShort().toFloat()
                "int", "int32" -> bits.toInt().toFloat()
                else -> bits.toFloat()
            }
        }
        val v = Floats()
        val colors = HashMap<Int, Int>()
        val out = MeshBuilder()
        var points = FloatArray(0)
        for (e in elements) {
            repeat(e.count) { row ->
                val values = HashMap<String, Float>()
                var list = emptyList<Int>()
                for (p in e.props) {
                    if (p.countType == null) {
                        values[p.name] = read(p.type)
                    } else {
                        val n = read(p.countType).toInt()
                        if (n !in 0..10_000) throw ModelError("bad face")
                        val items = List(n) { read(p.type).toInt() }
                        if (p.name.startsWith("vertex_ind")) list = items
                    }
                }
                if (e.name == "vertex") {
                    v.add(values["x"] ?: 0f); v.add(values["y"] ?: 0f); v.add(values["z"] ?: 0f)
                    values["red"]?.let { r -> colors[row] = rgb(r / 255, (values["green"] ?: 0f) / 255, (values["blue"] ?: 0f) / 255) }
                } else if (e.name == "face" && list.size >= 3) {
                    if (points.size != v.size) points = v.data.copyOf(v.size)
                    out.face(points, list, colors[list[0]] ?: 0)
                }
            }
        }
        return out.build()
    }

    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.content?.toIntOrNull()
    private fun JsonObject.list(key: String): JsonArray = this[key]?.jsonArray ?: JsonArray(emptyList())
    private fun JsonObject.floats(key: String): FloatArray? = this[key]?.jsonArray?.map { num(it.jsonPrimitive.content) }?.toFloatArray()

    /** glTF 2.0, text or .glb. Buffers must be inside the file: nothing is downloaded. */
    fun gltf(bytes: ByteArray): Mesh {
        var text = ""
        var binary: ByteArray? = null
        if (bytes.size > 20 && bytes.copyOf(4).decodeToString() == "glTF") {
            var at = 12
            while (at + 8 <= bytes.size) {
                val length = int(bytes, at)
                if (length < 0 || at + 8 + length > bytes.size) throw ModelError("file cut short")
                val chunk = bytes.copyOfRange(at + 8, at + 8 + length)
                if (int(bytes, at + 4) == 0x4E4F534A) text = chunk.decodeToString() else binary = chunk
                at += 8 + length
            }
        } else {
            text = bytes.decodeToString()
        }
        val root = Json.parseToJsonElement(text).jsonObject
        val buffers = root.list("buffers").map { b ->
            val uri = b.jsonObject["uri"]?.jsonPrimitive?.content
            when {
                uri == null -> binary ?: throw ModelError("missing data")
                uri.startsWith("data:") -> Base64.Mime.decode(uri.substringAfter(','))
                else -> throw ModelError("the data of this glTF is in another file")
            }
        }
        val views = root.list("bufferViews").map { it.jsonObject }
        val accessors = root.list("accessors").map { it.jsonObject }
        fun read(index: Int, width: Int): FloatArray {
            val a = accessors[index]
            val count = a.int("count") ?: 0
            if (count !in 0..MAX_TRIANGLES * 3) throw ModelError("too big")
            val view = views[a.int("bufferView") ?: throw ModelError("compressed glTF is not read")]
            val data = buffers[view.int("buffer") ?: 0]
            val type = a.int("componentType") ?: 5126
            val n = when (type) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
            val stride = view.int("byteStride") ?: (n * width)
            val start = (view.int("byteOffset") ?: 0) + (a.int("byteOffset") ?: 0)
            return FloatArray(count * width) { i ->
                val at = start + i / width * stride + i % width * n
                if (at < 0 || at + n > data.size) throw ModelError("file cut short")
                var bits = 0
                for (k in 0 until n) bits = bits or ((data[at + k].toInt() and 255) shl (8 * k))
                if (type == 5126) Float.fromBits(bits) else bits.toFloat()
            }
        }
        val materials = root.list("materials").map { m ->
            val c = m.jsonObject["pbrMetallicRoughness"]?.jsonObject?.floats("baseColorFactor")
            if (c == null || c.size < 3) 0 else rgb(c[0], c[1], c[2])
        }
        val meshes = root.list("meshes").map { it.jsonObject }
        val nodes = root.list("nodes").map { it.jsonObject }
        val out = MeshBuilder()
        var visits = 0
        fun visit(node: Int, parent: FloatArray, depth: Int) {
            if (depth > 32 || ++visits > 10_000) throw ModelError("bad scene")
            val n = nodes[node]
            val m = times(parent, local(n))
            n.int("mesh")?.let { index ->
                for (prim in meshes[index].list("primitives")) {
                    val p = prim.jsonObject
                    if ((p.int("mode") ?: 4) != 4) continue
                    val position = p["attributes"]?.jsonObject?.int("POSITION") ?: continue
                    val raw = read(position, 3)
                    val moved = FloatArray(raw.size)
                    for (i in raw.indices step 3) for (r in 0..2) {
                        moved[i + r] = m[r] * raw[i] + m[4 + r] * raw[i + 1] + m[8 + r] * raw[i + 2] + m[12 + r]
                    }
                    val idx = p.int("indices")?.let { read(it, 1).map { v -> v.toInt() } } ?: (0 until raw.size / 3).toList()
                    val color = p.int("material")?.let { materials.getOrNull(it) } ?: 0
                    for (t in 0 until idx.size / 3) out.face(moved, listOf(idx[t * 3], idx[t * 3 + 1], idx[t * 3 + 2]), color)
                }
            }
            n.list("children").forEach { visit(it.jsonPrimitive.content.toInt(), m, depth + 1) }
        }
        val children = nodes.flatMap { it.list("children").map { c -> c.jsonPrimitive.content.toInt() } }.toSet()
        nodes.indices.filter { it !in children }.forEach { visit(it, identity(), 0) }
        return out.build()
    }

    // Column-major 4x4 matrices, as in glTF.
    private fun identity() = FloatArray(16) { if (it % 5 == 0) 1f else 0f }

    private fun times(a: FloatArray, b: FloatArray) = FloatArray(16) { i ->
        var s = 0f
        for (k in 0..3) s += a[i % 4 + 4 * k] * b[i / 4 * 4 + k]
        s
    }

    private fun local(n: JsonObject): FloatArray {
        n.floats("matrix")?.takeIf { it.size == 16 }?.let { return it }
        val t = n.floats("translation") ?: floatArrayOf(0f, 0f, 0f)
        val s = n.floats("scale") ?: floatArrayOf(1f, 1f, 1f)
        val q = n.floats("rotation") ?: floatArrayOf(0f, 0f, 0f, 1f)
        val (x, y, z, w) = listOf(q[0], q[1], q[2], q[3])
        return floatArrayOf(
            (1 - 2 * (y * y + z * z)) * s[0], 2 * (x * y + z * w) * s[0], 2 * (x * z - y * w) * s[0], 0f,
            2 * (x * y - z * w) * s[1], (1 - 2 * (x * x + z * z)) * s[1], 2 * (y * z + x * w) * s[1], 0f,
            2 * (x * z + y * w) * s[2], 2 * (y * z - x * w) * s[2], (1 - 2 * (x * x + y * y)) * s[2], 0f,
            t[0], t[1], t[2], 1f,
        )
    }
}
