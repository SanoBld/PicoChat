// Reads OpenSCAD code, the language AIs write to describe a 3D object.
package com.picochat.app.domain.model3d

internal sealed interface Expr {
    class Lit(val value: Any?) : Expr
    class Name(val name: String) : Expr
    class Vec(val items: List<Expr>) : Expr
    class Range(val from: Expr, val step: Expr?, val to: Expr) : Expr
    class Unary(val op: String, val e: Expr) : Expr
    class Binary(val op: String, val a: Expr, val b: Expr) : Expr
    class Cond(val test: Expr, val a: Expr, val b: Expr) : Expr
    class Index(val base: Expr, val at: Expr) : Expr
    class Call(val name: String, val args: List<Arg>) : Expr
    class Let(val vars: List<Arg>, val body: Expr) : Expr

    // Inside [ ... ] only.
    class For(val vars: List<Arg>, val body: Expr) : Expr
    class If(val test: Expr, val a: Expr, val b: Expr?) : Expr
    class Each(val e: Expr) : Expr
}

internal class Arg(val name: String?, val value: Expr)

internal class Param(val name: String, val default: Expr?)

internal sealed interface Stmt {
    class Assign(val name: String, val value: Expr) : Stmt
    class Module(val name: String, val params: List<Param>, val body: Stmt) : Stmt
    class Function(val name: String, val params: List<Param>, val body: Expr) : Stmt

    /** `name(args) child` — [mark] is one of # % * ! written before. */
    class Call(val name: String, val args: List<Arg>, val children: List<Stmt>, val mark: Char = ' ') : Stmt
    class If(val test: Expr, val then: List<Stmt>, val other: List<Stmt>) : Stmt
    class Block(val body: List<Stmt>) : Stmt
}

internal class ScadParser(private val src: String) {
    private class Token(val text: String, val line: Int, val kind: Char) // n number, s string, i name, p punctuation, e end

    private val borrowed = setOf("local", "var", "let", "const", "param", "int", "float", "double")
    private val tokens = lex()
    private var at = 0
    private var depth = 0

    private fun fail(message: String, line: Int = tokens[at].line): Nothing = throw ModelError("line $line: $message")

    private fun lex(): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        var line = 1
        val two = setOf("<=", ">=", "==", "!=", "&&", "||")
        while (i < src.length) {
            val c = src[i]
            when {
                c == '\n' -> { line++; i++ }
                c.isWhitespace() -> i++
                src.startsWith("//", i) -> while (i < src.length && src[i] != '\n') i++
                src.startsWith("/*", i) -> {
                    val end = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                    line += src.substring(i, end).count { it == '\n' }
                    i = end
                }
                c.isDigit() || (c == '.' && src.getOrNull(i + 1)?.isDigit() == true) -> {
                    var j = i
                    while (j < src.length && (src[j].isDigit() || src[j] == '.')) j++
                    if (j < src.length && (src[j] == 'e' || src[j] == 'E')) {
                        j++
                        if (j < src.length && (src[j] == '+' || src[j] == '-')) j++
                        while (j < src.length && src[j].isDigit()) j++
                    }
                    out += Token(src.substring(i, j), line, 'n')
                    i = j
                }
                c.isLetter() || c == '_' || c == '$' -> {
                    var j = i + 1
                    while (j < src.length && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                    val word = src.substring(i, j)
                    // include <file> / use <file>: nothing to read, the line is dropped.
                    if (word == "include" || word == "use") {
                        while (j < src.length && src[j] != '>' && src[j] != '\n') j++
                        if (j < src.length && src[j] == '>') j++
                    } else {
                        out += Token(word, line, 'i')
                    }
                    i = j
                }
                c == '"' -> {
                    val s = StringBuilder()
                    var j = i + 1
                    while (j < src.length && src[j] != '"') {
                        if (src[j] == '\\' && j + 1 < src.length) {
                            j++
                            s.append(when (src[j]) { 'n' -> '\n'; 't' -> '\t'; else -> src[j] })
                        } else {
                            s.append(src[j])
                        }
                        j++
                    }
                    out += Token(s.toString(), line, 's')
                    i = j + 1
                }
                i + 1 < src.length && src.substring(i, i + 2) in two -> { out += Token(src.substring(i, i + 2), line, 'p'); i += 2 }
                else -> { out += Token(c.toString(), line, 'p'); i++ }
            }
            if (out.size > 100_000) fail("too long", line)
        }
        out += Token("", line, 'e')
        return out
    }

    private fun peek(ahead: Int = 0) = tokens[minOf(at + ahead, tokens.lastIndex)]
    private fun isP(text: String, ahead: Int = 0) = peek(ahead).let { it.kind == 'p' && it.text == text }
    private fun take() = tokens[at].also { if (at < tokens.lastIndex) at++ }
    private fun eat(text: String): Boolean = isP(text).also { if (it) take() }
    private fun need(text: String) {
        if (!eat(text)) fail("\"$text\" expected" + peek().text.let { if (it.isEmpty()) "" else " before \"${it.take(20)}\"" })
    }

    private fun name(): String = take().let { if (it.kind == 'i') it.text else fail("name expected", it.line) }

    private inline fun <T> nested(block: () -> T): T {
        if (++depth > 120) fail("too deeply nested")
        try {
            return block()
        } finally {
            depth--
        }
    }

    fun parse(): List<Stmt> {
        val out = ArrayList<Stmt>()
        while (peek().kind != 'e') statement()?.let(out::add)
        return out
    }

    private fun statement(): Stmt? = nested {
        val t = peek()
        when {
            // A stray comma between two lines is forgiven.
            eat(";") || eat(",") -> null
            isP("{") -> Stmt.Block(block())
            t.kind == 'i' && t.text == "module" -> {
                take()
                val n = name()
                val params = params()
                Stmt.Module(n, params, statement() ?: Stmt.Block(emptyList()))
            }
            t.kind == 'i' && t.text == "function" -> {
                take()
                val n = name()
                val params = params()
                need("=")
                val body = expr()
                eat(";")
                Stmt.Function(n, params, body)
            }
            t.kind == 'i' && t.text == "if" -> {
                take()
                need("(")
                val test = expr()
                need(")")
                val then = body()
                var other = emptyList<Stmt>()
                if (peek().let { it.kind == 'i' && it.text == "else" }) {
                    take()
                    other = body()
                }
                Stmt.If(test, then, other)
            }
            // "local x = 4;", "var x = 4;": words models borrow from other languages.
            t.kind == 'i' && t.text in borrowed && peek(1).kind == 'i' && isP("=", 2) -> {
                take()
                null
            }
            t.kind == 'i' && isP("=", 1) -> {
                take(); take()
                val value = expr()
                need(";")
                Stmt.Assign(t.text, value)
            }
            else -> {
                var mark = ' '
                while (peek().kind == 'p' && peek().text in listOf("#", "%", "*", "!")) mark = take().text[0].let { if (mark == '*') mark else it }
                val n = name()
                need("(")
                val args = args(")")
                Stmt.Call(n, args, body(), mark)
            }
        }
    }

    /** What follows a module call or an if: nothing, one statement or a block. */
    private fun body(): List<Stmt> = when {
        eat(";") -> emptyList()
        isP("{") -> block()
        peek().kind == 'e' -> emptyList()
        else -> listOfNotNull(statement())
    }

    private fun block(): List<Stmt> {
        need("{")
        val out = ArrayList<Stmt>()
        while (!eat("}")) {
            if (peek().kind == 'e') fail("\"}\" missing")
            statement()?.let(out::add)
        }
        return out
    }

    private fun params(): List<Param> {
        need("(")
        val out = ArrayList<Param>()
        while (!eat(")")) {
            val n = name()
            out += Param(n, if (eat("=")) expr() else null)
            if (!eat(",")) { need(")"); break }
        }
        return out
    }

    /** Arguments up to [close], which is consumed. */
    private fun args(close: String): List<Arg> {
        val out = ArrayList<Arg>()
        while (!eat(close)) {
            val named = peek().kind == 'i' && isP("=", 1)
            val n = if (named) name().also { take() } else null
            out += Arg(n, expr())
            if (!eat(",")) { need(close); break }
        }
        return out
    }

    private val levels = listOf(listOf("||"), listOf("&&"), listOf("==", "!="), listOf("<", ">", "<=", ">="), listOf("+", "-"), listOf("*", "/", "%"))

    private fun expr(): Expr = nested {
        val test = binary(0)
        if (!eat("?")) return@nested test
        val a = expr()
        need(":")
        Expr.Cond(test, a, expr())
    }

    private fun binary(level: Int): Expr {
        if (level == levels.size) return unary()
        var left = binary(level + 1)
        var n = 0
        while (peek().kind == 'p' && peek().text in levels[level]) {
            if (++n > 2000) fail("expression too long")
            left = Expr.Binary(take().text, left, binary(level + 1))
        }
        return left
    }

    private fun unary(): Expr = nested {
        if (isP("-") || isP("!") || isP("+")) {
            val op = take().text
            Expr.Unary(op, unary())
        } else {
            val base = postfix()
            if (eat("^")) Expr.Binary("^", base, unary()) else base
        }
    }

    private fun postfix(): Expr {
        var e = primary()
        while (true) {
            e = when {
                eat("[") -> Expr.Index(e, expr()).also { need("]") }
                eat(".") -> Expr.Index(e, Expr.Lit(name().let { "xyz".indexOf(it).toDouble() }))
                else -> return e
            }
        }
    }

    private fun primary(): Expr {
        val t = take()
        return when {
            t.kind == 'n' -> Expr.Lit(t.text.toDoubleOrNull() ?: fail("bad number", t.line))
            t.kind == 's' -> Expr.Lit(t.text)
            t.kind == 'i' -> when {
                t.text == "true" -> Expr.Lit(true)
                t.text == "false" -> Expr.Lit(false)
                t.text == "undef" -> Expr.Lit(null)
                t.text == "let" && isP("(") -> {
                    take()
                    val vars = args(")")
                    Expr.Let(vars, expr())
                }
                eat("(") -> Expr.Call(t.text, args(")"))
                else -> Expr.Name(t.text)
            }
            t.text == "(" -> expr().also { need(")") }
            t.text == "[" -> vector()
            else -> fail("unexpected \"${t.text}\"", t.line)
        }
    }

    private fun vector(): Expr {
        if (eat("]")) return Expr.Vec(emptyList())
        val first = element()
        if (eat(":")) {
            val second = expr()
            return if (eat(":")) {
                Expr.Range(first, second, expr()).also { need("]") }
            } else {
                need("]")
                Expr.Range(first, null, second)
            }
        }
        val items = arrayListOf(first)
        while (eat(",")) {
            if (isP("]")) break
            items += element()
        }
        need("]")
        return Expr.Vec(items)
    }

    /** One element of a vector, which may be a comprehension. */
    private fun element(): Expr = nested {
        val t = peek()
        when {
            t.kind == 'i' && t.text == "for" && isP("(", 1) -> {
                take(); take()
                val vars = args(")")
                Expr.For(vars, element())
            }
            t.kind == 'i' && t.text == "if" && isP("(", 1) -> {
                take(); take()
                val test = expr()
                need(")")
                val a = element()
                var b: Expr? = null
                if (peek().let { it.kind == 'i' && it.text == "else" }) {
                    take()
                    b = element()
                }
                Expr.If(test, a, b)
            }
            t.kind == 'i' && t.text == "each" -> {
                take()
                Expr.Each(element())
            }
            t.kind == 'i' && t.text == "let" && isP("(", 1) -> {
                take(); take()
                val vars = args(")")
                Expr.Let(vars, element())
            }
            isP("(") && peek(1).let { it.kind == 'i' && (it.text == "for" || it.text == "if") } -> {
                take()
                element().also { need(")") }
            }
            else -> expr()
        }
    }
}
