// The 3D formats PicoChat shows, and how a file becomes triangles.
package com.picochat.app.domain.model3d

object Model3d {
    val types: Set<String> = setOf("scad", "stl", "obj", "ply", "off", "gltf", "glb")

    /** The type of a code block, or null when it is not a 3D model. */
    fun typeOfBlock(lang: String, code: String): String? = when (val l = lang.trim().lowercase()) {
        "scad", "openscad" -> "scad"
        "obj", "stl", "ply", "off", "gltf" -> l
        // Models often forget the language: the content then tells.
        "", "text", "plaintext" -> when {
            code.trimStart().startsWith("solid") && "facet" in code && "vertex" in code -> "stl"
            looksLikeObj(code) -> "obj"
            looksLikeScad(code) -> "scad"
            else -> null
        }
        "c", "cpp", "java", "javascript", "js" -> if (looksLikeScad(code)) "scad" else null
        else -> null
    }

    private val vertex = Regex("(?m)^v\\s+-?[\\d.]+\\s+-?[\\d.]+\\s+-?[\\d.]+")
    private val face = Regex("(?m)^f\\s+\\d+(/\\S*)?\\s+\\d+")
    private fun looksLikeObj(code: String) = vertex.containsMatchIn(code) && face.containsMatchIn(code)

    private val shapes = Regex("\\b(cube|sphere|cylinder|polyhedron|linear_extrude|rotate_extrude)\\s*\\(")
    private val scadWords = Regex("\\b(translate|rotate|difference|union|module)\\b|\\\$fn|\\b(cube|sphere|cylinder)\\s*\\([^)]*\\)\\s*;")
    private val notScad = Regex("\\b(import|return|void|class|const|let|var|new)\\b\\s")
    private fun looksLikeScad(code: String) =
        shapes.containsMatchIn(code) && scadWords.containsMatchIn(code) && !notScad.containsMatchIn(code)

    /** Triangles of the model, with Z pointing up. Throws [ModelError] when it cannot be read. */
    fun load(name: String, bytes: ByteArray): Mesh {
        if (bytes.size > 40_000_000) throw ModelError("too big")
        val type = name.substringAfterLast('.', "").lowercase()
        return try {
            when (type) {
                "scad" -> Scad.build(bytes.decodeToString())
                "stl" -> MeshFormats.stl(bytes)
                "obj" -> MeshFormats.obj(bytes.decodeToString()).upright()
                "ply" -> MeshFormats.ply(bytes)
                "off" -> MeshFormats.off(bytes.decodeToString())
                "gltf", "glb" -> MeshFormats.gltf(bytes).upright()
                else -> throw ModelError("unknown type")
            }
        } catch (e: ModelError) {
            throw e
        } catch (e: Exception) {
            // Indexes out of range, broken JSON...: the file is wrong.
            throw ModelError("damaged file")
        }
    }

    /** OBJ and glTF are written with Y pointing up. */
    private fun Mesh.upright(): Mesh {
        val p = points.copyOf()
        for (i in p.indices step 3) {
            val y = p[i + 1]
            p[i + 1] = -p[i + 2]
            p[i + 2] = y
        }
        return Mesh(p, colors, warnings)
    }
}
