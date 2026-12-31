// Builds the solid described by OpenSCAD code: the shapes, moves, loops, modules and boolean operations AIs use.
package com.picochat.app.domain.model3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

internal object Scad {
    /** A round shape has fewer sides each time the model turns out too heavy to compute. */
    fun build(code: String): Mesh {
        val program = ScadParser(code).parse()
        var last: ModelError? = null
        for (sides in intArrayOf(64, 28, 14)) {
            try {
                return ScadRun(sides).mesh(program)
            } catch (e: ModelError) {
                if (e.message != "too big") throw e
                last = e
            }
        }
        throw last!!
    }
}

/** Solids that add up (they are never merged: overlapping ones look the same), and whether they are drawn in 2D. */
private class Shape(val parts: List<List<Poly>>, val flat: Boolean = false) {
    val isEmpty get() = parts.isEmpty()
    fun points(): List<V> = parts.flatMap { part -> part.flatMap { it.v } }
    fun map(f: (Poly) -> Poly?) = Shape(parts.map { it.mapNotNull(f) }.filter { it.isNotEmpty() }, flat)
}

private val nothing = Shape(emptyList())

private fun join(shapes: List<Shape>): Shape {
    val full = shapes.filter { !it.isEmpty }
    return Shape(full.flatMap { it.parts }, full.isNotEmpty() && full.all { it.flat })
}

private class Range(val from: Double, val step: Double, val to: Double) {
    val size: Int get() = if (step == 0.0 || (to - from) / step < 0) 0 else (floor((to - from) / step + 1e-9) + 1).coerceAtMost(100_001.0).toInt()
    fun at(i: Int) = from + step * i
}

private class Scope(val parent: Scope?) {
    val vars = HashMap<String, Any?>()
    val modules = HashMap<String, Pair<Stmt.Module, Scope>>()
    val functions = HashMap<String, Pair<Stmt.Function, Scope>>()

    fun <T : Any> find(pick: (Scope) -> T?): T? {
        var s: Scope? = this
        while (s != null) {
            pick(s)?.let { return it }
            s = s.parent
        }
        return null
    }
}

/** What a module sees of the call: its `$` variables and the children written after it. */
private class Env(val special: Map<String, Any?>, val children: List<Stmt>, val childScope: Scope?, val childEnv: Env?)

private class ScadRun(private val maxSides: Int) {
    private val budget = Budget()
    private var steps = 0
    private var depth = 0
    private var faces = 0
    private val warnings = LinkedHashSet<String>()
    private var only: Shape? = null

    private fun step(n: Int = 1) {
        steps += n
        if (steps > 2_000_000) throw ModelError("the code loops too long")
    }

    private fun warn(what: String) {
        if (warnings.size < 6) warnings.add(what)
    }

    fun mesh(program: List<Stmt>): Mesh {
        val env = Env(mapOf("\$fn" to 0.0, "\$fa" to 12.0, "\$fs" to 2.0, "\$t" to 0.0), emptyList(), null, null)
        val all = block(program, Scope(null), env)
        val shape = only ?: join(all)
        val out = MeshBuilder()
        for (part in shape.parts) for (p in part) {
            for (i in 1 until p.v.size - 1) {
                val a = p.v[0]; val b = p.v[i]; val c = p.v[i + 1]
                out.add(
                    a.x.toFloat(), a.y.toFloat(), a.z.toFloat(), b.x.toFloat(), b.y.toFloat(), b.z.toFloat(),
                    c.x.toFloat(), c.y.toFloat(), c.z.toFloat(), p.color,
                )
            }
        }
        return out.build(warnings.toList())
    }

    /** Definitions first, then variables (the last value wins, as in OpenSCAD), then the objects. */
    private fun block(body: List<Stmt>, scope: Scope, env: Env): List<Shape> {
        val assigns = LinkedHashMap<String, Expr>()
        for (s in body) {
            when (s) {
                is Stmt.Module -> scope.modules[s.name] = s to scope
                is Stmt.Function -> scope.functions[s.name] = s to scope
                is Stmt.Assign -> assigns[s.name] = s.value
                else -> Unit
            }
        }
        var here = env
        for ((name, value) in assigns) {
            val v = eval(value, scope, here)
            if (name.startsWith("$")) here = Env(here.special + (name to v), here.children, here.childScope, here.childEnv) else scope.vars[name] = v
        }
        val out = ArrayList<Shape>()
        for (s in body) {
            when (s) {
                is Stmt.Call -> call(s, scope, here).let { if (!it.isEmpty) out.add(it) }
                is Stmt.If -> out += block(if (truth(eval(s.test, scope, here))) s.then else s.other, Scope(scope), here)
                is Stmt.Block -> out += block(s.body, Scope(scope), here)
                else -> Unit
            }
        }
        return out
    }

    // ------------------------------------------------------------- modules

    private fun call(s: Stmt.Call, scope: Scope, env: Env): Shape {
        step()
        if (s.mark == '*' || s.mark == '%') return nothing
        val shape = module(s, scope, env)
        if (s.mark == '!') only = shape
        return shape
    }

    private fun module(s: Stmt.Call, scope: Scope, env: Env): Shape {
        val name = s.name
        if (name == "for" || name == "intersection_for") {
            val found = ArrayList<Shape>()
            loop(s.args, scope, env) { inner -> found.add(join(block(s.children, inner, env))) }
            return if (name == "for") join(found) else found.reduceOrNull(::intersect) ?: nothing
        }
        if (name == "let") {
            val inner = Scope(scope)
            for (a in s.args) a.name?.let { inner.vars[it] = eval(a.value, inner, env) }
            return join(block(s.children, inner, env))
        }
        val values = s.args.map { it.name to eval(it.value, scope, env) }
        val special = values.filter { it.first?.startsWith("$") == true }.associate { it.first!! to it.second }
        val e = if (special.isEmpty()) env else Env(env.special + special, env.children, env.childScope, env.childEnv)

        val user = scope.find { it.modules[name] }
        if (user != null) {
            val (def, home) = user
            if (++depth > 40) throw ModelError("module \"$name\" calls itself without end")
            val inner = Scope(home)
            bind(def.params, values, inner, e)
            inner.vars["\$children"] = s.children.size.toDouble()
            val called = Env(e.special + ("\$children" to s.children.size.toDouble()), s.children, scope, e)
            val body = (def.body as? Stmt.Block)?.body ?: listOf(def.body)
            val result = join(block(body, inner, called))
            depth--
            return result
        }

        fun arg(position: Int, vararg names: String): Any? =
            values.firstOrNull { it.first in names }?.second ?: values.filter { it.first == null }.getOrNull(position)?.second
        fun num(position: Int, vararg names: String): Double? = arg(position, *names) as? Double

        fun children(): List<Shape> = block(s.children, Scope(scope), e)
        fun all() = join(children())

        return when (name) {
            "cube" -> cube(arg(0, "size"), truth(arg(1, "center")))
            "sphere" -> sphere(num(0, "r") ?: num(-1, "d")?.div(2) ?: 1.0, e)
            "cylinder" -> {
                val h = num(0, "h") ?: 1.0
                val r = num(-1, "r") ?: num(-1, "d")?.div(2)
                val r1 = num(1, "r1") ?: num(-1, "d1")?.div(2) ?: r ?: 1.0
                val r2 = num(2, "r2") ?: num(-1, "d2")?.div(2) ?: r ?: 1.0
                cylinder(h, r1, r2, truth(arg(3, "center")), e)
            }
            "polyhedron" -> polyhedron(arg(0, "points"), arg(1, "faces", "triangles"))
            "circle" -> {
                val r = num(0, "r") ?: num(-1, "d")?.div(2) ?: 1.0
                prism(ring(r, sides(r, e)))
            }
            "square" -> {
                val size = arg(0, "size")
                val (x, y) = if (size is List<*>) (size.getOrNull(0).number(1.0) to size.getOrNull(1).number(1.0)) else size.number(1.0).let { it to it }
                val x0 = if (truth(arg(1, "center"))) -x / 2 else 0.0
                val y0 = if (truth(arg(1, "center"))) -y / 2 else 0.0
                prism(listOf(x0 to y0, x0 + x to y0, x0 + x to y0 + y, x0 to y0 + y))
            }
            "polygon" -> polygon(arg(0, "points"), arg(1, "paths"))

            "union", "group", "render" -> all()
            "difference" -> {
                val c = children()
                if (c.isEmpty()) nothing else c.drop(1).fold(c[0]) { a, b -> subtract(a, b) }
            }
            "intersection" -> children().reduceOrNull(::intersect) ?: nothing
            "translate" -> {
                val v = vec(arg(0, "v"), 0.0)
                move(all()) { p, flat -> V(p.x + v.x, p.y + v.y, if (flat) p.z else p.z + v.z) }
            }
            "scale" -> {
                val v = vec(arg(0, "v"), 1.0)
                move(all()) { p, flat -> V(p.x * v.x, p.y * v.y, if (flat) p.z else p.z * v.z) }
            }
            "rotate" -> {
                val a = arg(0, "a")
                val axis = arg(1, "v")
                val child = all()
                if (a is List<*>) {
                    val v = vec(a, 0.0)
                    move(child) { p, _ -> rz(ry(rx(p, v.x), v.y), v.z) }
                } else if (axis is List<*>) {
                    val k = vec(axis, 0.0).let { if (it.length == 0.0) V(0.0, 0.0, 1.0) else it * (1 / it.length) }
                    val t = a.number(0.0) * PI / 180
                    move(child) { p, _ -> p * cos(t) + k.cross(p) * sin(t) + k * (k.dot(p) * (1 - cos(t))) }
                } else {
                    move(child) { p, _ -> rz(p, a.number(0.0)) }
                }
            }
            "mirror" -> {
                val n = vec(arg(0, "v"), 0.0).let { if (it.length == 0.0) V(1.0, 0.0, 0.0) else it * (1 / it.length) }
                move(all()) { p, _ -> p - n * (2 * p.dot(n)) }
            }
            "multmatrix" -> {
                val rows = (arg(0, "m") as? List<*>).orEmpty().map { r -> (r as? List<*>).orEmpty().map { it.number(0.0) } }
                fun row(i: Int, p: V): Double {
                    val r = rows.getOrNull(i) ?: return if (i == 0) p.x else if (i == 1) p.y else p.z
                    return (r.getOrElse(0) { 0.0 }) * p.x + r.getOrElse(1) { 0.0 } * p.y + r.getOrElse(2) { 0.0 } * p.z + r.getOrElse(3) { 0.0 }
                }
                move(all()) { p, _ -> V(row(0, p), row(1, p), row(2, p)) }
            }
            "color" -> {
                val argb = color(arg(0, "c"))
                // The colour given closest to the shape wins.
                all().map { p -> if (p.color != 0) p else Poly(p.v, argb, p.n, p.w) }
            }
            "linear_extrude" -> extrude(all(), num(0, "height", "h") ?: 100.0, truth(arg(-1, "center")), num(-1, "twist") ?: 0.0, arg(-1, "scale"), e)
            "rotate_extrude" -> revolve(all(), num(0, "angle") ?: 360.0, e)
            "hull" -> {
                val child = all()
                hull(child.points(), child)
            }
            "minkowski" -> minkowski(children())
            "children" -> {
                val outer = env.childEnv ?: return nothing
                val index = values.firstOrNull()?.second
                val wanted = when (index) {
                    null -> env.children
                    is Double -> listOfNotNull(env.children.getOrNull(index.toInt()))
                    is List<*> -> index.mapNotNull { env.children.getOrNull(it.number(-1.0).toInt()) }
                    else -> emptyList()
                }
                join(block(wanted, Scope(env.childScope), outer))
            }
            "echo", "assert" -> all()
            else -> {
                warn(name)
                all()
            }
        }
    }

    private fun bind(params: List<Param>, values: List<Pair<String?, Any?>>, into: Scope, env: Env) {
        var position = 0
        val given = HashMap<String, Any?>()
        for ((name, value) in values) {
            if (name != null) given[name] = value else params.getOrNull(position++)?.let { given[it.name] = value }
        }
        for (p in params) into.vars[p.name] = if (p.name in given) given[p.name] else p.default?.let { eval(it, into, env) }
        for ((name, value) in given) if (name !in into.vars) into.vars[name] = value
    }

    private fun loop(args: List<Arg>, scope: Scope, env: Env, i: Int = 0, body: (Scope) -> Unit) {
        if (i == args.size) {
            body(scope)
            return
        }
        val name = args[i].name ?: return
        for (value in items(eval(args[i].value, scope, env))) {
            step()
            val inner = Scope(scope)
            inner.vars[name] = value
            loop(args, inner, env, i + 1, body)
        }
    }

    private fun items(v: Any?): List<Any?> = when (v) {
        is Range -> v.size.also { if (it > 100_000) throw ModelError("the code loops too long") }.let { n -> List(n) { v.at(it) } }
        is List<*> -> v
        is String -> v.map { it.toString() }
        null -> emptyList()
        else -> listOf(v)
    }

    // ------------------------------------------------------------- shapes

    private fun count(n: Int) {
        faces += n
        if (faces > 120_000) throw ModelError("too big")
    }

    private fun solid(polys: List<Poly?>, flat: Boolean = false): Shape {
        val p = polys.filterNotNull()
        count(p.size)
        return if (p.isEmpty()) nothing else Shape(listOf(p), flat)
    }

    private fun sides(r: Double, env: Env): Int {
        val fn = env.special["\$fn"].number(0.0)
        if (fn > 0) return fn.toInt().coerceIn(3, maxSides)
        val fa = env.special["\$fa"].number(12.0).coerceAtLeast(0.5)
        val fs = env.special["\$fs"].number(2.0).coerceAtLeast(0.05)
        // Small objects would be faceted with OpenSCAD's own rule: never fewer than 24 sides on screen.
        return ceil(minOf(360 / fa, abs(r) * 2 * PI / fs)).toInt().coerceIn(minOf(24, maxSides), maxSides)
    }

    private fun ring(r: Double, n: Int): List<Pair<Double, Double>> = List(n) { r * cos(2 * PI * it / n) to r * sin(2 * PI * it / n) }

    private fun cube(size: Any?, center: Boolean): Shape {
        val v = if (size is List<*>) vec(size, 1.0) else size.number(1.0).let { V(it, it, it) }
        if (v.x <= 0 || v.y <= 0 || v.z <= 0) return nothing
        val o = if (center) v * -0.5 else V(0.0, 0.0, 0.0)
        fun p(i: Int) = V(o.x + if (i and 1 != 0) v.x else 0.0, o.y + if (i and 2 != 0) v.y else 0.0, o.z + if (i and 4 != 0) v.z else 0.0)
        val f = listOf(listOf(0, 4, 6, 2), listOf(1, 3, 7, 5), listOf(0, 1, 5, 4), listOf(2, 6, 7, 3), listOf(0, 2, 3, 1), listOf(4, 5, 7, 6))
        return solid(f.map { face -> Poly.of(face.map(::p)) })
    }

    private fun sphere(r: Double, env: Env): Shape {
        if (r <= 0) return nothing
        val n = sides(r, env)
        val rings = (n / 2).coerceAtLeast(3)
        fun p(i: Int, j: Int): V {
            val lat = PI * j / rings - PI / 2
            val lon = 2 * PI * (i % n) / n
            if (j == 0 || j == rings) return V(0.0, 0.0, if (j == 0) -r else r)
            return V(r * cos(lat) * cos(lon), r * cos(lat) * sin(lon), r * sin(lat))
        }
        val out = ArrayList<Poly?>()
        for (j in 0 until rings) for (i in 0 until n) {
            val q = arrayListOf(p(i, j))
            if (j > 0) q.add(p(i + 1, j))
            q.add(p(i + 1, j + 1))
            if (j < rings - 1) q.add(p(i, j + 1))
            out.add(Poly.of(q))
        }
        return solid(out)
    }

    private fun cylinder(h: Double, r1: Double, r2: Double, center: Boolean, env: Env): Shape {
        if (h <= 0 || r1 < 0 || r2 < 0 || (r1 == 0.0 && r2 == 0.0)) return nothing
        val n = sides(maxOf(r1, r2), env)
        val z0 = if (center) -h / 2 else 0.0
        val low = ring(r1, n).map { V(it.first, it.second, z0) }
        val high = ring(r2, n).map { V(it.first, it.second, z0 + h) }
        val out = ArrayList<Poly?>()
        for (i in 0 until n) {
            val j = (i + 1) % n
            out.add(
                when {
                    r1 == 0.0 -> Poly.of(listOf(low[i], high[j], high[i]))
                    r2 == 0.0 -> Poly.of(listOf(low[i], low[j], high[i]))
                    else -> Poly.of(listOf(low[i], low[j], high[j], high[i]))
                },
            )
        }
        if (r1 > 0) out.add(Poly.of(low.asReversed()))
        if (r2 > 0) out.add(Poly.of(high))
        return solid(out)
    }

    private fun polyhedron(points: Any?, faceList: Any?): Shape {
        val p = (points as? List<*>).orEmpty().map { vec(it, 0.0) }
        // OpenSCAD lists a face clockwise seen from outside: the reverse of ours.
        return solid(
            (faceList as? List<*>).orEmpty().flatMap { f ->
                val idx = (f as? List<*>).orEmpty().map { it.number(-1.0).toInt() }
                if (idx.size < 3 || idx.any { it !in p.indices }) throw ModelError("polyhedron: a face names a missing point")
                val v = idx.asReversed().map { p[it] }
                (1 until v.size - 1).map { Poly.of(listOf(v[0], v[it], v[it + 1])) }
            },
        )
    }

    /** A 2D shape is kept as a plate from z = 0 to 1, so that the boolean operations work on it too. */
    private fun prism(outline: List<Pair<Double, Double>>): Shape {
        val pts = outline.filterIndexed { i, p -> p != outline[(i + 1) % outline.size] }
        if (pts.size < 3) return nothing
        val area = pts.indices.sumOf { i -> pts[i].first * pts[(i + 1) % pts.size].second - pts[(i + 1) % pts.size].first * pts[i].second }
        val ccw = if (area < 0) pts.asReversed() else pts
        val out = ArrayList<Poly?>()
        for (i in ccw.indices) {
            val (ax, ay) = ccw[i]
            val (bx, by) = ccw[(i + 1) % ccw.size]
            out.add(Poly.of(listOf(V(ax, ay, 0.0), V(bx, by, 0.0), V(bx, by, 1.0), V(ax, ay, 1.0))))
        }
        for (piece in convexPieces(ccw)) {
            out.add(Poly.of(piece.map { V(it.first, it.second, 1.0) }))
            out.add(Poly.of(piece.asReversed().map { V(it.first, it.second, 0.0) }))
        }
        return solid(out, flat = true)
    }

    /** Ear clipping of a counterclockwise outline; an outline that is already convex stays whole. */
    private fun convexPieces(pts: List<Pair<Double, Double>>): List<List<Pair<Double, Double>>> {
        fun turn(a: Pair<Double, Double>, b: Pair<Double, Double>, c: Pair<Double, Double>) =
            (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)
        val n = pts.size
        if (pts.indices.all { turn(pts[it], pts[(it + 1) % n], pts[(it + 2) % n]) >= -1e-9 }) return listOf(pts)
        if (n > 2000) throw ModelError("too big")
        val left = ArrayList(pts)
        val out = ArrayList<List<Pair<Double, Double>>>()
        var i = 0
        var missed = 0
        while (left.size > 3 && missed <= left.size) {
            step(left.size)
            val a = left[(i + left.size - 1) % left.size]
            val b = left[i % left.size]
            val c = left[(i + 1) % left.size]
            val ear = turn(a, b, c) > 1e-12 &&
                left.none { p -> p != a && p != b && p != c && turn(a, b, p) >= 0 && turn(b, c, p) >= 0 && turn(c, a, p) >= 0 }
            if (ear) {
                out.add(listOf(a, b, c))
                left.removeAt(i % left.size)
                missed = 0
            } else {
                i++
                missed++
            }
        }
        out.add(left)
        return out
    }

    private fun polygon(points: Any?, paths: Any?): Shape {
        val p = (points as? List<*>).orEmpty().map { vec(it, 0.0).let { v -> v.x to v.y } }
        val lists = (paths as? List<*>)?.map { path -> (path as? List<*>).orEmpty().mapNotNull { p.getOrNull(it.number(-1.0).toInt()) } }
        if (lists.isNullOrEmpty()) return prism(p)
        // The first outline is the shape, the following ones are holes in it.
        return lists.drop(1).fold(prism(lists[0])) { shape, hole -> subtract(shape, prism(hole)) }
    }

    // ------------------------------------------------------------- operations

    private fun move(shape: Shape, f: (V, Boolean) -> V): Shape {
        // A mirror turns faces inside out: their corners are then listed the other way.
        val o = f(V(0.0, 0.0, 0.0), shape.flat)
        val det = (f(V(1.0, 0.0, 0.0), shape.flat) - o).dot((f(V(0.0, 1.0, 0.0), shape.flat) - o).cross(f(V(0.0, 0.0, 1.0), shape.flat) - o))
        step(shape.parts.sumOf { it.size })
        return shape.map { p ->
            val v = p.v.map { f(it, shape.flat) }
            Poly.of(if (det < 0) v.asReversed() else v, p.color)
        }
    }

    private fun rx(p: V, deg: Double) = (deg * PI / 180).let { V(p.x, p.y * cos(it) - p.z * sin(it), p.y * sin(it) + p.z * cos(it)) }
    private fun ry(p: V, deg: Double) = (deg * PI / 180).let { V(p.x * cos(it) + p.z * sin(it), p.y, -p.x * sin(it) + p.z * cos(it)) }
    private fun rz(p: V, deg: Double) = (deg * PI / 180).let { V(p.x * cos(it) - p.y * sin(it), p.x * sin(it) + p.y * cos(it), p.z) }

    private fun subtract(a: Shape, b: Shape): Shape =
        Shape(a.parts.map { part -> b.parts.fold(part) { left, cut -> Csg.subtract(left, cut, budget) } }.filter { it.isNotEmpty() }, a.flat)

    private fun intersect(a: Shape, b: Shape): Shape =
        Shape(a.parts.flatMap { x -> b.parts.map { y -> Csg.intersect(x, y, budget) } }.filter { it.isNotEmpty() }, a.flat && b.flat)

    private fun hull(points: List<V>, of: Shape): Shape {
        if (points.size > 6000) throw ModelError("too big")
        val color = of.parts.firstOrNull()?.firstOrNull()?.color ?: 0
        return solid(Csg.hull(points, color, budget), of.flat)
    }

    /** Right for convex shapes, the usual case (rounding a box with a ball). */
    private fun minkowski(children: List<Shape>): Shape = children.reduceOrNull { a, b ->
        val x = a.points().distinct()
        val y = b.points().distinct()
        if (x.size.toLong() * y.size > 6000) {
            if (maxSides > 14) throw ModelError("too big")
            warn("minkowski")
            a
        } else {
            hull(x.flatMap { p -> y.map { q -> V(p.x + q.x, p.y + q.y, if (a.flat) p.z else p.z + q.z) } }, a)
        }
    } ?: nothing

    private fun extrude(shape: Shape, height: Double, center: Boolean, twist: Double, scale: Any?, env: Env): Shape {
        if (height <= 0) return nothing
        val (sx, sy) = if (scale is List<*>) scale.getOrNull(0).number(1.0) to scale.getOrNull(1).number(1.0) else scale.number(1.0).let { it to it }
        val slices = if (twist == 0.0 && sx == sy) 1 else (abs(twist) / 8).toInt().coerceIn(if (twist == 0.0) 1 else 4, 48)
        val z0 = if (center) -height / 2 else 0.0
        return Shape(
            shape.parts.map { part ->
                var polys = part
                // Twisted or unevenly scaled sides are cut in slices, then in triangles, so that they can bend.
                for (k in 1 until slices) {
                    val level = k.toDouble() / slices
                    val n = V(0.0, 0.0, 1.0)
                    val above = ArrayList<Poly>()
                    val below = ArrayList<Poly>()
                    for (p in polys) split(n, level, p, above, below, above, below)
                    polys = above + below
                }
                val bent = slices > 1 || sx != 1.0 || sy != 1.0
                val out = ArrayList<Poly>()
                for (p in polys) {
                    val v = p.v.map { q ->
                        val t = q.z
                        val x = q.x * (1 + (sx - 1) * t)
                        val y = q.y * (1 + (sy - 1) * t)
                        rz(V(x, y, z0 + height * t), -twist * t)
                    }
                    if (bent) for (i in 1 until v.size - 1) Poly.of(listOf(v[0], v[i], v[i + 1]), p.color)?.let(out::add)
                    else Poly.of(v, p.color)?.let(out::add)
                }
                count(out.size)
                out
            }.filter { it.isNotEmpty() },
        )
    }

    /** Turns the outline of a 2D shape around the Z axis (the shape's Y becomes Z). */
    private fun revolve(shape: Shape, angle: Double, env: Env): Shape {
        val turn = angle.coerceIn(-360.0, 360.0)
        if (turn == 0.0) return nothing
        val parts = shape.parts.mapNotNull { part ->
            val tops = part.filter { it.n.z > 0.99 }
            if (tops.isEmpty()) return@mapNotNull null
            val radius = tops.maxOf { p -> p.v.maxOf { abs(it.x) } }
            val n = ceil(sides(radius, env) * abs(turn) / 360).toInt().coerceAtLeast(2)
            val left = tops.sumOf { p -> p.v.sumOf { it.x } } < 0
            fun at(p: V, k: Int): V {
                val t = turn * k / n * PI / 180
                val r = abs(p.x)
                return V(r * cos(t) * if (left) -1 else 1, r * sin(t) * if (left) -1 else 1, p.y)
            }
            // The outline: the edges of the top faces that no other top face shares.
            fun key(v: V) = Pair(round(v.x * 1e5), round(v.y * 1e5))
            val edges = HashMap<Pair<Pair<Double, Double>, Pair<Double, Double>>, Pair<V, V>>()
            for (p in tops) for (i in p.v.indices) {
                val a = p.v[i]
                val b = p.v[(i + 1) % p.v.size]
                if (edges.remove(key(b) to key(a)) == null) edges[key(a) to key(b)] = a to b
            }
            val out = ArrayList<Poly>()
            val forward = (turn > 0)
            for ((a, b) in edges.values) {
                for (k in 0 until n) {
                    val q = listOf(at(a, k), at(a, k + 1), at(b, k + 1), at(b, k)).distinct()
                    Poly.of(if (forward != left) q else q.asReversed(), 0)?.let(out::add)
                }
            }
            if (abs(turn) < 360) {
                for (p in tops) {
                    val start = p.v.map { at(it, 0) }
                    val end = p.v.map { at(it, n) }
                    Poly.of(if (forward != left) start else start.asReversed(), p.color)?.let(out::add)
                    Poly.of(if (forward != left) end.asReversed() else end, p.color)?.let(out::add)
                }
            }
            count(out.size)
            val color = tops.first().color
            out.map { Poly(it.v, color, it.n, it.w) }.takeIf { it.isNotEmpty() }
        }
        return Shape(parts)
    }

    // ------------------------------------------------------------- values

    private fun Any?.number(default: Double): Double = (this as? Double)?.takeIf { it.isFinite() } ?: default

    private fun vec(v: Any?, default: Double): V =
        if (v is List<*>) V(v.getOrNull(0).number(default), v.getOrNull(1).number(default), v.getOrNull(2).number(default))
        else v.number(default).let { V(it, it, it) }

    private fun truth(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Double -> v != 0.0
        is String -> v.isNotEmpty()
        is List<*> -> v.isNotEmpty()
        else -> true
    }

    private val named = mapOf(
        "red" to 0xD32F2F, "green" to 0x2E7D32, "blue" to 0x1976D2, "yellow" to 0xFBC02D, "orange" to 0xF57C00, "purple" to 0x7B1FA2,
        "pink" to 0xF48FB1, "brown" to 0x795548, "black" to 0x262626, "white" to 0xF5F5F5, "gray" to 0x8E8E8E, "grey" to 0x8E8E8E,
        "silver" to 0xC0C0C0, "gold" to 0xD4AF37, "cyan" to 0x00BCD4, "magenta" to 0xC2185B, "lime" to 0x8BC34A, "beige" to 0xE8DCC0,
        "lightgray" to 0xD0D0D0, "lightgrey" to 0xD0D0D0, "darkgray" to 0x505050, "darkgrey" to 0x505050, "darkgreen" to 0x1B5E20,
        "lightblue" to 0xADD8E6, "darkblue" to 0x0D47A1, "darkred" to 0x8B0000, "lightgreen" to 0x90EE90, "skyblue" to 0x87CEEB,
        "tan" to 0xD2B48C, "saddlebrown" to 0x8B4513, "sienna" to 0xA0522D, "chocolate" to 0x8D4A1E, "goldenrod" to 0xDAA520,
        "khaki" to 0xC3B091, "navy" to 0x1A237E, "teal" to 0x00897B, "maroon" to 0x800000, "olive" to 0x808000, "crimson" to 0xC0143C,
        "forestgreen" to 0x228B22, "steelblue" to 0x4682B4, "ivory" to 0xFFF8E1, "salmon" to 0xFA8072, "violet" to 0x9C64C8,
    )

    private fun color(c: Any?): Int {
        if (c is List<*>) {
            val v = vec(c, 0.0)
            return MeshFormats.rgb(v.x.toFloat(), v.y.toFloat(), v.z.toFloat())
        }
        val s = (c as? String)?.lowercase()?.replace(" ", "") ?: return 0
        val rgb = named[s] ?: s.removePrefix("#").takeIf { s.startsWith("#") && it.length == 6 }?.toIntOrNull(16)
        return if (rgb == null) 0 else (0xFF shl 24) or rgb
    }

    private fun eval(e: Expr, scope: Scope, env: Env): Any? {
        step()
        return when (e) {
            is Expr.Lit -> e.value
            is Expr.Name -> lookup(e.name, scope, env)
            is Expr.Vec -> {
                val out = ArrayList<Any?>()
                for (item in e.items) collect(item, scope, env, out)
                out
            }
            is Expr.Range -> {
                val from = eval(e.from, scope, env).number(0.0)
                val step = e.step?.let { eval(it, scope, env).number(1.0) } ?: 1.0
                Range(from, step, eval(e.to, scope, env).number(0.0))
            }
            is Expr.Unary -> {
                val v = eval(e.e, scope, env)
                when (e.op) {
                    "!" -> !truth(v)
                    "-" -> math("-", 0.0, v)
                    else -> v
                }
            }
            is Expr.Binary -> when (e.op) {
                "&&" -> truth(eval(e.a, scope, env)) && truth(eval(e.b, scope, env))
                "||" -> truth(eval(e.a, scope, env)) || truth(eval(e.b, scope, env))
                else -> math(e.op, eval(e.a, scope, env), eval(e.b, scope, env))
            }
            is Expr.Cond -> eval(if (truth(eval(e.test, scope, env))) e.a else e.b, scope, env)
            is Expr.Index -> {
                val base = eval(e.base, scope, env)
                val i = (eval(e.at, scope, env) as? Double)?.toInt() ?: return null
                when (base) {
                    is List<*> -> base.getOrNull(i)
                    is String -> base.getOrNull(i)?.toString()
                    else -> null
                }
            }
            is Expr.Let -> {
                val inner = Scope(scope)
                for (a in e.vars) a.name?.let { inner.vars[it] = eval(a.value, inner, env) }
                eval(e.body, inner, env)
            }
            is Expr.Call -> function(e, scope, env)
            is Expr.For, is Expr.If, is Expr.Each -> ArrayList<Any?>().also { collect(e, scope, env, it) }
        }
    }

    private fun collect(e: Expr, scope: Scope, env: Env, out: MutableList<Any?>) {
        step()
        if (out.size > 100_000) throw ModelError("the code loops too long")
        when (e) {
            is Expr.For -> loop(e.vars, scope, env) { collect(e.body, it, env, out) }
            is Expr.If -> if (truth(eval(e.test, scope, env))) collect(e.a, scope, env, out) else e.b?.let { collect(it, scope, env, out) }
            is Expr.Each -> {
                val inner = ArrayList<Any?>()
                collect(e.e, scope, env, inner)
                for (v in inner) out.addAll(items(v))
            }
            is Expr.Let -> {
                val inner = Scope(scope)
                for (a in e.vars) a.name?.let { inner.vars[it] = eval(a.value, inner, env) }
                collect(e.body, inner, env, out)
            }
            else -> out.add(eval(e, scope, env))
        }
    }

    private fun lookup(name: String, scope: Scope, env: Env): Any? {
        if (name.startsWith("$") && name in env.special) return env.special[name]
        if (name == "PI") return PI
        var s: Scope? = scope
        while (s != null) {
            if (name in s.vars) return s.vars[name]
            s = s.parent
        }
        return null
    }

    private fun math(op: String, a: Any?, b: Any?): Any? {
        if (op == "==") return a == b
        if (op == "!=") return a != b
        if (a is Double && b is Double) {
            return when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> a / b
                "%" -> a % b
                "^" -> a.pow(b)
                "<" -> a < b
                ">" -> a > b
                "<=" -> a <= b
                ">=" -> a >= b
                else -> null
            }
        }
        if (a is List<*> && b is List<*>) {
            step(a.size)
            if (op == "+" || op == "-") return List(minOf(a.size, b.size)) { math(op, a[it], b[it]) }
            if (op == "*" && a.firstOrNull() is Double && b.firstOrNull() is Double) {
                return a.indices.sumOf { a[it].number(0.0) * b.getOrNull(it).number(0.0) }
            }
            return null
        }
        if (op == "-" && a == 0.0 && b is List<*>) return b.map { math("-", 0.0, it) }
        if (a is List<*> && b is Double && (op == "*" || op == "/")) return a.map { math(op, it, b) }
        if (a is Double && b is List<*> && op == "*") return b.map { math(op, a, it) }
        return null
    }

    private fun function(e: Expr.Call, scope: Scope, env: Env): Any? {
        val values = e.args.map { it.name to eval(it.value, scope, env) }
        val user = scope.find { it.functions[e.name] }
        if (user != null) {
            val (def, home) = user
            if (++depth > 200) throw ModelError("function \"${e.name}\" calls itself without end")
            val inner = Scope(home)
            bind(def.params, values, inner, env)
            return eval(def.body, inner, env).also { depth-- }
        }
        val v = values.map { it.second }
        val x = v.getOrNull(0) as? Double
        fun one(f: (Double) -> Double): Double? = x?.let(f)
        val rad = PI / 180
        return when (e.name) {
            "sin" -> one { sin(it * rad) }
            "cos" -> one { cos(it * rad) }
            "tan" -> one { tan(it * rad) }
            "asin" -> one { asin(it) / rad }
            "acos" -> one { acos(it) / rad }
            "atan" -> one { atan(it) / rad }
            "atan2" -> x?.let { atan2(it, v.getOrNull(1).number(1.0)) / rad }
            "sqrt" -> one(::sqrt)
            "abs" -> one(::abs)
            "floor" -> one(::floor)
            "ceil" -> one(::ceil)
            "round" -> one { sign(it) * floor(abs(it) + 0.5) }
            "sign" -> one(::sign)
            "exp" -> one { kotlin.math.E.pow(it) }
            "ln" -> one(::ln)
            "log" -> one(::log10)
            "pow" -> x?.pow(v.getOrNull(1).number(1.0))
            "min", "max" -> {
                val list = (v.singleOrNull() as? List<*> ?: v).filterIsInstance<Double>()
                if (e.name == "min") list.minOrNull() else list.maxOrNull()
            }
            "len" -> when (val a = v.getOrNull(0)) {
                is List<*> -> a.size.toDouble()
                is String -> a.length.toDouble()
                else -> null
            }
            "norm" -> (v.getOrNull(0) as? List<*>)?.let { l -> sqrt(l.sumOf { it.number(0.0).pow(2) }) }
            "cross" -> {
                val a = v.getOrNull(0) as? List<*>
                val b = v.getOrNull(1) as? List<*>
                if (a == null || b == null) null else vec(a, 0.0).cross(vec(b, 0.0)).let { listOf(it.x, it.y, it.z) }
            }
            "concat" -> v.flatMap { items(it) }.also { step(it.size); if (it.size > 100_000) throw ModelError("too big") }
            "str" -> v.joinToString("") { text(it) }.take(1000)
            "rands" -> {
                val n = v.getOrNull(2).number(1.0).toInt().coerceIn(0, 10_000)
                val random = Random(v.getOrNull(3).number(1.0).toInt())
                val lo = x ?: 0.0
                val hi = v.getOrNull(1).number(1.0)
                List(n) { lo + (hi - lo) * random.nextDouble() }
            }
            "is_undef" -> v.getOrNull(0) == null
            "is_num" -> x != null
            "is_list" -> v.getOrNull(0) is List<*>
            else -> {
                warn(e.name)
                null
            }
        }
    }

    private fun text(v: Any?): String = when (v) {
        null -> "undef"
        is Double -> if (v == floor(v) && abs(v) < 1e15) v.toLong().toString() else v.toString()
        is List<*> -> v.joinToString(", ", "[", "]") { text(it) }
        else -> v.toString()
    }
}
