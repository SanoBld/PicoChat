package com.picochat.app.util

/** Formulas written in LaTeX by the models, turned into plain text with the right signs: \frac{a}{b} becomes a/b. */
object MathText {
    private val block = Regex("\\$\\$(.+?)\\$\\$|\\\\\\[(.+?)\\\\]", RegexOption.DOT_MATCHES_ALL)
    private val inline = Regex("\\\\\\((.+?)\\\\\\)")

    /** "$x^2$", but not "between $5 and $10". */
    private val dollars = Regex("(?<![\\\\$\\w])\\$(?=\\S)([^$\\n]*?[\\\\^_=][^$\\n]*?)(?<=\\S)\\$(?![\\w$])")
    private val code = Regex("```[\\s\\S]*?(?:```|$)|`[^`\\n]+`")

    private const val ARG = "\\{((?:[^{}]|\\{[^{}]*\\})*)\\}"
    private val fraction = Regex("\\\\[dt]?frac\\s*$ARG\\s*$ARG")
    private val root = Regex("\\\\sqrt\\s*(?:\\[([^\\]]*)\\])?\\s*$ARG")
    private val styled = Regex("\\\\(?:text|mathrm|mathbf|mathit|mathbb|mathcal|operatorname|textbf|textit|boxed|overline|vec|hat|bar)\\s*$ARG")
    private val environment = Regex("\\\\(?:begin|end)\\s*\\{[^}]*\\}")
    private val sized = Regex("\\\\(?:left|right|big|Big|bigg|Bigg|displaystyle|limits|nolimits)(?![A-Za-z])\\.?")
    private val power = Regex("\\^(?:$ARG|(\\S))")
    private val index = Regex("_(?:$ARG|(\\w))")
    private val command = Regex("\\\\([A-Za-z]+) ?")

    private const val UP_FROM = "0123456789+-=()ni"
    private const val UP_TO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ"
    private const val DOWN_FROM = "0123456789+-=()aeijkmnoprtuvx"
    private const val DOWN_TO = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑᵢⱼₖₘₙₒₚᵣₜᵤᵥₓ"

    private val signs = (
        "times × div ÷ cdot · ast ∗ pm ± mp ∓ leq ≤ le ≤ geq ≥ ge ≥ neq ≠ ne ≠ approx ≈ sim ∼ equiv ≡ propto ∝ infty ∞ sum ∑ prod ∏ int ∫ partial ∂ " +
            "nabla ∇ to → rightarrow → leftarrow ← Rightarrow ⇒ implies ⇒ Leftrightarrow ⇔ iff ⇔ in ∈ notin ∉ subset ⊂ subseteq ⊆ cup ∪ cap ∩ emptyset ∅ " +
            "forall ∀ exists ∃ neg ¬ land ∧ lor ∨ circ ° degree ° angle ∠ perp ⊥ parallel ∥ ldots … dots … cdots ⋯ therefore ∴ because ∵ " +
            "alpha α beta β gamma γ delta δ epsilon ε varepsilon ε zeta ζ eta η theta θ iota ι kappa κ lambda λ mu μ nu ν xi ξ pi π rho ρ sigma σ tau τ " +
            "phi φ varphi φ chi χ psi ψ omega ω Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Phi Φ Psi Ψ Omega Ω"
        ).split(' ').chunked(2).associate { it[0] to it[1] }

    /** [text] with its formulas readable. Code is left alone. */
    fun simplify(text: String): String {
        if ('$' !in text && '\\' !in text) return text
        val out = StringBuilder()
        var from = 0
        for (c in code.findAll(text)) {
            out.append(formulas(text.substring(from, c.range.first))).append(c.value)
            from = c.range.last + 1
        }
        return out.append(formulas(text.substring(from))).toString()
    }

    private fun formulas(text: String) = text
        .replace(block) { m -> "\n" + plain(m.groupValues[1] + m.groupValues[2]).trim() + "\n" }
        .replace(inline) { plain(it.groupValues[1]).trim() }
        .replace(dollars) { plain(it.groupValues[1]) }

    private fun group(s: String): String = plain(s).trim().let { if (it.length <= 1 || it.all { c -> c.isLetterOrDigit() || c in ".,°" }) it else "($it)" }

    private fun script(s: String, from: String, to: String, sign: Char): String {
        val t = plain(s).trim()
        return if (t.isNotEmpty() && t.all { it in from }) t.map { to[from.indexOf(it)] }.joinToString("") else if (t.length <= 1) "$sign$t" else "$sign($t)"
    }

    private fun plain(formula: String): String {
        var s = formula.replace(environment, "").replace(sized, "")
        // From the inside out: a fraction can hold another one.
        repeat(4) {
            s = s.replace(styled) { it.groupValues[1] }
                .replace(fraction) { "${group(it.groupValues[1])}/${group(it.groupValues[2])}" }
                .replace(root) { (when (it.groupValues[1]) { "" -> "√"; "3" -> "∛"; else -> "${it.groupValues[1]}√" }) + group(it.groupValues[2]) }
        }
        s = s.replace("^\\circ", "°").replace("^{\\circ}", "°")
            .replace(power) { script(it.groupValues[1] + it.groupValues[2], UP_FROM, UP_TO, '^') }
            .replace(index) { script(it.groupValues[1] + it.groupValues[2], DOWN_FROM, DOWN_TO, '_') }
        return s.replace(command) { m -> signs[m.groupValues[1]]?.let { if (m.value.endsWith(' ')) "$it " else it } ?: (m.groupValues[1] + if (m.value.endsWith(' ')) " " else "") }
            .replace("\\\\", "\n").replace("\\,", " ").replace("\\;", " ").replace("\\!", "").replace("\\ ", " ")
            .replace("\\%", "%").replace("\\$", "$").replace("\\{", "{").replace("\\}", "}").replace("&", "")
    }
}
