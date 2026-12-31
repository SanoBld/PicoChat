// Solids made of flat convex polygons, and union / difference / intersection between them (BSP trees, after csg.js).
package com.picochat.app.domain.model3d

import kotlin.math.abs
import kotlin.math.sqrt

internal data class V(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = V(x * k, y * k, z * k)
    fun dot(o: V) = x * o.x + y * o.y + z * o.z
    fun cross(o: V) = V(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Double get() = sqrt(dot(this))
}

/** A flat convex face seen counterclockwise from outside. */
internal class Poly(val v: List<V>, val color: Int, val n: V, val w: Double) {
    fun flipped() = Poly(v.asReversed().toList(), color, n * -1.0, -w)

    companion object {
        /** Null when the points do not make a surface. */
        fun of(v: List<V>, color: Int = 0): Poly? {
            if (v.size < 3) return null
            // Newell: works even when the first three points are aligned.
            var nx = 0.0; var ny = 0.0; var nz = 0.0
            for (i in v.indices) {
                val a = v[i]; val b = v[(i + 1) % v.size]
                nx += (a.y - b.y) * (a.z + b.z)
                ny += (a.z - b.z) * (a.x + b.x)
                nz += (a.x - b.x) * (a.y + b.y)
            }
            val n = V(nx, ny, nz)
            val l = n.length
            if (!(l > 1e-10)) return null
            val u = n * (1 / l)
            return Poly(v, color, u, u.dot(v[0]))
        }
    }
}

private const val EPS = 1e-5

/** Stops a model that would take for ever. */
internal class Budget(private var left: Int = 4_000_000) {
    fun spend(n: Int) {
        left -= n
        if (left < 0) throw ModelError("too big")
    }
}

/** Cuts [p] by the plane of normal [n] at [w]: what lies in front, behind, or in the plane (facing the same way or not). */
internal fun split(
    n: V, w: Double, p: Poly,
    coFront: MutableList<Poly>, coBack: MutableList<Poly>, front: MutableList<Poly>, back: MutableList<Poly>,
) {
    var type = 0
    val types = IntArray(p.v.size) { i ->
        val t = n.dot(p.v[i]) - w
        val k = if (t < -EPS) 2 else if (t > EPS) 1 else 0
        type = type or k
        k
    }
    when (type) {
        0 -> (if (n.dot(p.n) > 0) coFront else coBack).add(p)
        1 -> front.add(p)
        2 -> back.add(p)
        else -> {
            val f = ArrayList<V>(p.v.size + 1)
            val b = ArrayList<V>(p.v.size + 1)
            for (i in p.v.indices) {
                val j = (i + 1) % p.v.size
                val a = p.v[i]
                if (types[i] != 2) f.add(a)
                if (types[i] != 1) b.add(a)
                if ((types[i] or types[j]) == 3) {
                    val d = p.v[j] - a
                    val t = (w - n.dot(a)) / n.dot(d)
                    val m = a + d * t
                    f.add(m); b.add(m)
                }
            }
            if (f.size >= 3) front.add(Poly(f, p.color, p.n, p.w))
            if (b.size >= 3) back.add(Poly(b, p.color, p.n, p.w))
        }
    }
}

/** One plane of the tree. Built and walked with a stack: a round shape makes a tree too deep for recursion. */
private class Node {
    var n: V? = null
    var w = 0.0
    var front: Node? = null
    var back: Node? = null
    var here = ArrayList<Poly>()

    fun all(): List<Node> {
        val out = arrayListOf(this)
        var i = 0
        while (i < out.size) {
            out[i].front?.let(out::add)
            out[i].back?.let(out::add)
            i++
        }
        return out
    }

    fun polygons(): List<Poly> = all().flatMap { it.here }

    fun build(polys: List<Poly>, budget: Budget) {
        val todo = ArrayDeque<Pair<Node, List<Poly>>>()
        todo.add(this to polys)
        var seed = 1
        while (todo.isNotEmpty()) {
            val (node, list) = todo.removeLast()
            if (list.isEmpty()) continue
            budget.spend(list.size)
            if (node.n == null) {
                // A splitter taken at "random" (always the same) keeps the trees of round shapes shallow.
                seed = (seed * 75 + 74) % 65537
                val s = list[seed % list.size]
                node.n = s.n
                node.w = s.w
            }
            val f = ArrayList<Poly>()
            val b = ArrayList<Poly>()
            for (p in list) split(node.n!!, node.w, p, node.here, node.here, f, b)
            if (f.isNotEmpty()) todo.add((node.front ?: Node().also { node.front = it }) to f)
            if (b.isNotEmpty()) todo.add((node.back ?: Node().also { node.back = it }) to b)
        }
    }

    /** [polys] without what is inside the solid of this tree. */
    fun clip(polys: List<Poly>, budget: Budget): ArrayList<Poly> {
        val out = ArrayList<Poly>()
        val todo = ArrayDeque<Pair<Node, List<Poly>>>()
        todo.add(this to polys)
        while (todo.isNotEmpty()) {
            val (node, list) = todo.removeLast()
            budget.spend(list.size)
            val n = node.n
            if (n == null) {
                out.addAll(list)
                continue
            }
            val f = ArrayList<Poly>()
            val b = ArrayList<Poly>()
            for (p in list) split(n, node.w, p, f, b, f, b)
            val front = node.front
            if (front != null) todo.add(front to f) else out.addAll(f)
            node.back?.let { todo.add(it to b) }
        }
        return out
    }

    fun clipTo(other: Node, budget: Budget) {
        for (node in all()) node.here = other.clip(node.here, budget)
    }

    fun invert() {
        for (node in all()) {
            node.here = ArrayList(node.here.map { it.flipped() })
            node.n = node.n?.let { it * -1.0 }
            node.w = -node.w
            val f = node.front
            node.front = node.back
            node.back = f
        }
    }
}

internal object Csg {
    private fun tree(p: List<Poly>, budget: Budget) = Node().apply { build(p, budget) }

    /** Boxes that do not touch: the two solids cannot cut each other. */
    private fun apart(a: List<Poly>, b: List<Poly>): Boolean {
        val x = box(a)
        val y = box(b)
        return (0..2).any { x[it] > y[it + 3] + EPS || y[it] > x[it + 3] + EPS }
    }

    fun box(p: List<Poly>): DoubleArray {
        val b = doubleArrayOf(1e300, 1e300, 1e300, -1e300, -1e300, -1e300)
        for (poly in p) for (v in poly.v) {
            b[0] = minOf(b[0], v.x); b[1] = minOf(b[1], v.y); b[2] = minOf(b[2], v.z)
            b[3] = maxOf(b[3], v.x); b[4] = maxOf(b[4], v.y); b[5] = maxOf(b[5], v.z)
        }
        return b
    }

    fun subtract(a: List<Poly>, b: List<Poly>, budget: Budget): List<Poly> {
        if (a.isEmpty() || b.isEmpty() || apart(a, b)) return a
        val x = tree(a, budget)
        val y = tree(b, budget)
        x.invert()
        x.clipTo(y, budget)
        y.clipTo(x, budget)
        y.invert()
        y.clipTo(x, budget)
        y.invert()
        x.build(y.polygons(), budget)
        x.invert()
        return x.polygons()
    }

    fun intersect(a: List<Poly>, b: List<Poly>, budget: Budget): List<Poly> {
        if (a.isEmpty() || b.isEmpty() || apart(a, b)) return emptyList()
        val x = tree(a, budget)
        val y = tree(b, budget)
        x.invert()
        y.clipTo(x, budget)
        y.invert()
        x.clipTo(y, budget)
        y.clipTo(x, budget)
        x.build(y.polygons(), budget)
        x.invert()
        return x.polygons()
    }

    /** Smallest convex solid around the points (incremental hull). */
    fun hull(points: List<V>, color: Int, budget: Budget): List<Poly> {
        val pts = points.distinctBy { Triple((it.x * 1e5).toLong(), (it.y * 1e5).toLong(), (it.z * 1e5).toLong()) }
        if (pts.size < 4) return emptyList()
        val a = pts[0]
        val b = pts.maxBy { (it - a).length }
        val c = pts.maxBy { (it - a).cross(b - a).length }
        val normal = (b - a).cross(c - a)
        val d = pts.maxBy { abs(normal.dot(it - a)) }
        if (abs(normal.dot(d - a)) < EPS) return emptyList()
        class Face(val i: V, val j: V, val k: V) {
            val n = (j - i).cross(k - i).let { it * (1 / it.length.coerceAtLeast(1e-30)) }
            fun sees(p: V) = n.dot(p - i) > EPS
        }
        val centre = (a + b + c + d) * 0.25
        fun face(i: V, j: V, k: V): Face = Face(i, j, k).let { if (it.sees(centre)) Face(i, k, j) else it }
        var faces = arrayListOf(face(a, b, c), face(a, b, d), face(a, c, d), face(b, c, d))
        for (p in pts) {
            budget.spend(faces.size)
            val seen = faces.filter { it.sees(p) }
            if (seen.isEmpty()) continue
            val edges = HashSet<Pair<V, V>>()
            for (f in seen) {
                edges.add(f.i to f.j); edges.add(f.j to f.k); edges.add(f.k to f.i)
            }
            faces = ArrayList(faces.filterNot { it.sees(p) })
            // The border of the hole: edges whose other side was not seen.
            for ((i, j) in edges) if ((j to i) !in edges) faces.add(Face(i, j, p))
        }
        return faces.mapNotNull { Poly.of(listOf(it.i, it.j, it.k), color) }
    }
}
