package com.picochat.app

import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.model3d.Mesh
import com.picochat.app.domain.model3d.Model3d
import com.picochat.app.domain.model3d.ModelError
import com.picochat.app.domain.model3d.Renderer
import com.picochat.app.domain.model3d.View3d
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Model3dTest {
    private fun load(name: String, text: String) = Model3d.load(name, text.trimIndent().encodeToByteArray())
    private fun scad(code: String) = load("a.scad", code)

    private fun size(m: Mesh) = m.bounds.let { listOf(it[3] - it[0], it[4] - it[1], it[5] - it[2]) }

    private fun assertSize(m: Mesh, x: Float, y: Float, z: Float) {
        val s = size(m)
        assertTrue(abs(s[0] - x) < 0.3f && abs(s[1] - y) < 0.3f && abs(s[2] - z) < 0.3f, "size $s")
    }

    /** Volume enclosed by closed triangles: right only when faces are whole and turned outwards. */
    private fun volume(m: Mesh): Double {
        var v = 0.0
        val p = m.points
        for (t in 0 until m.triangles) {
            val i = t * 9
            v += p[i] * (p[i + 4].toDouble() * p[i + 8] - p[i + 5].toDouble() * p[i + 7]) -
                p[i + 1] * (p[i + 3].toDouble() * p[i + 8] - p[i + 5].toDouble() * p[i + 6]) +
                p[i + 2] * (p[i + 3].toDouble() * p[i + 7] - p[i + 4].toDouble() * p[i + 6])
        }
        return v / 6
    }

    private fun assertVolume(expected: Double, m: Mesh, margin: Double = 0.02) =
        assertTrue(abs(volume(m) - expected) <= expected * margin, "volume ${volume(m)} instead of $expected")

    @Test
    fun primitivesAndMoves() {
        assertVolume(1000.0, scad("cube(10);"))
        assertVolume(24.0, scad("translate([5,0,0]) cube([2,3,4], center=true);"))
        assertVolume(4188.8, scad("sphere(10, \$fn=64);"))
        assertVolume(785.4, scad("cylinder(h=10, r=5, \$fn=64);"))
        assertSize(scad("rotate([90,0,0]) cube([1,2,3]);"), 1f, 3f, 2f)
        assertVolume(6.0, scad("mirror([1,0,0]) cube([1,2,3]);"))
        assertVolume(48.0, scad("scale([2,2,2]) cube([1,2,3]);"))
    }

    @Test
    fun booleans() {
        assertVolume(1000.0 - 64, scad("difference() { cube(10); translate([3,3,-1]) cube([4,4,4+1]); }"), 0.3)
        assertVolume(1000.0 - 160, scad("difference() { cube(10); translate([3,3,-1]) cube([4,4,12]); }"))
        assertVolume(125.0, scad("intersection() { cube(10); translate([5,5,5]) cube(10); }"))
        // A ring: two cylinders.
        assertVolume(3.14159 * (100 - 64) * 5, scad("\$fn=64; difference(){ cylinder(h=5,r=10); translate([0,0,-1]) cylinder(h=7,r=8); }"))
        assertVolume(1000.0 - 523.6 * 0.5, scad("difference(){ cube(10); translate([5,5,10]) sphere(r=5,\$fn=48); }"), 0.05)
    }

    @Test
    fun languageFeatures() {
        val m = scad(
            """
            // A table
            top = [40, 30, 3];
            leg = 4; h = 20;
            function corner(i) = [i % 2 * (top[0] - leg), floor(i / 2) * (top.y - leg), 0];
            module pillar(size = 2, height = 10) { translate([0, 0, 0]) cube([size, size, height]); }
            union() {
              translate([0,0,h]) color("brown") cube(top);
              for (i = [0:3]) translate(corner(i)) color([0.4, 0.2, 0]) pillar(leg, h);
            }
            """,
        )
        assertSize(m, 40f, 30f, 23f)
        assertVolume(40 * 30 * 3 + 4 * 16 * 20.0, m)
        assertTrue(m.colors.all { it != 0 })
        assertSize(scad("pts = [for (i = [0:5]) if (i % 2 == 0) [i, 0, 0] else [i, 1, 0]]; for (p = pts) translate(p) cube(1);"), 6f, 2f, 1f)
        assertSize(scad("module pair() { translate([10,0,0]) children(); children(0); } pair() cube(1);"), 11f, 1f, 1f)
        assertSize(scad("function f(n) = n <= 0 ? 0 : n + f(n - 1); cube([f(4), 1, 1]);"), 10f, 1f, 1f)
    }

    @Test
    fun flatShapesAndExtrusions() {
        assertVolume(300.0, scad("linear_extrude(height=3) square([10,10]);"))
        assertVolume(3.14159 * (100 - 25) * 2, scad("\$fn=64; linear_extrude(2) difference(){ circle(10); circle(5); }"))
        // Concave outline.
        assertVolume(3.0 * 5, scad("linear_extrude(5) polygon([[0,0],[2,0],[2,1],[1,1],[1,2],[0,2]]);"))
        // A torus.
        assertVolume(2 * 9.8696 * 10 * 4, scad("\$fn=64; rotate_extrude() translate([10,0]) circle(2);"), 0.03)
        assertVolume(2 * 9.8696 * 10 * 4 / 4, scad("\$fn=64; rotate_extrude(angle=90) translate([10,0]) circle(2);"), 0.03)
        assertVolume(100.0 * 10 * 7 / 12, scad("linear_extrude(10, scale=0.5) square(10, center=true);"))
        assertSize(scad("linear_extrude(10, twist=90) square([10,2], center=true);"), 10.2f, 10.2f, 10f)
        assertVolume(8.0, scad("hull() { cube(1); translate([1,1,1]) cube(1); cube([2,2,1]); translate([0,0,1]) cube([2,2,1]); }"))
        assertSize(scad("minkowski() { cube([10,10,2]); sphere(1, \$fn=16); }"), 12f, 12f, 4f)
    }

    @Test
    fun badCodeIsRefusedNotStuck() {
        for (bad in listOf("cube(", "for (i=[0:100000000]) cube(1);", "module a() a(); a();", "function f(x)=f(x); cube(f(1));", "", "x = 1;", "[".repeat(5000))) {
            assertFailsWith<ModelError>(bad.take(40)) { scad(bad) }
        }
        assertEquals(listOf("text"), scad("cube(1); text(\"a\");").warnings)
    }

    @Test
    fun meshFiles() {
        val obj = load(
            "a.obj",
            """
            o tetra
            v 0 0 0
            v 1 0 0
            v 0 1 0
            v 0 0 1
            usemtl Red
            f 1 3 2
            f 1/1 2/2 4/3
            f -4 4 3
            f 2 3 4
            """,
        )
        assertEquals(4, obj.triangles)
        assertVolume(1.0 / 6, obj)
        val stl = load("a.stl", "solid a\n facet normal 0 0 1\n outer loop\n vertex 0 0 0\n vertex 1 0 0\n vertex 0 1 0\n endloop\n endfacet\nendsolid")
        assertEquals(1, stl.triangles)
        assertEquals(1, Model3d.load("b.stl", stl.toStl()).triangles)
        assertEquals(1, load("a.off", "OFF\n3 1 0\n0 0 0\n1 0 0\n0 1 0\n3 0 1 2").triangles)
        val ply = load(
            "a.ply",
            "ply\nformat ascii 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\n" +
                "element face 1\nproperty list uchar int vertex_indices\nend_header\n0 0 0\n1 0 0\n0 1 0\n3 0 1 2",
        )
        assertEquals(1, ply.triangles)
        val gltf = load(
            "a.gltf",
            """
            {"asset":{"version":"2.0"},"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0,"translation":[5,0,0]}],
             "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],
             "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}],
             "bufferViews":[{"buffer":0,"byteLength":36}],
             "buffers":[{"byteLength":36,"uri":"data:application/octet-stream;base64,AAAAAAAAAAAAAAAAAACAPwAAAAAAAAAAAAAAAAAAgD8AAAAA"}]}
            """,
        )
        assertEquals(1, gltf.triangles)
        assertEquals(5f, gltf.bounds[0])
        for (bad in listOf("a.obj" to "f 1 2 3", "a.stl" to "hello", "a.gltf" to "{", "a.off" to "OFF\n9 9 0\n1", "a.ply" to "ply\n")) {
            assertFailsWith<ModelError>(bad.first) { load(bad.first, bad.second) }
        }
    }

    @Test
    fun codeBlocksAndRequests() {
        assertEquals("scad", Model3d.typeOfBlock("openscad", "cube(1);"))
        assertEquals("scad", Model3d.typeOfBlock("", "difference() { cube(10); sphere(3); }"))
        assertEquals("obj", Model3d.typeOfBlock("", "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3"))
        assertNull(Model3d.typeOfBlock("js", "const c = cube(1); const d = translate(c);"))
        assertNull(Model3d.typeOfBlock("python", "print('cube(1);')"))
        for (yes in listOf("Crée-moi un vase en 3D", "fais un modèle 3d d'une chaise", "make a 3D printable phone stand", "écris le code openscad d'un dé", "génère un STL d'un engrenage", "Modélise un bonhomme en 3D")) {
            assertTrue(CorePrompt.asksModel3d(yes), yes)
        }
        for (no in listOf("c'est quoi l'impression 3D ?", "quels films en 3D sortent ?", "crée un tableau", "fais 3 dessins")) {
            assertFalse(CorePrompt.asksModel3d(no), no)
        }
    }

    @Test
    fun drawingKeepsTheNearestFace() {
        val red = scad("color(\"red\") translate([0,-6,0]) cube([10,1,10], center=true); color(\"blue\") cube(10, center=true);")
        // Seen from the front, the red plate hides the blue cube in the middle.
        val px = Renderer.draw(red, View3d(yaw = 0f, pitch = 0f), 100, 100, -1, false)
        val c = px[50 * 100 + 50]
        assertTrue(((c shr 16) and 255) > (c and 255), "middle pixel ${c.toUInt().toString(16)}")
        assertEquals(0, px[0])
    }
}
