package com.justcolaboy.boardnote.data

data class FormulaPoint(val x: Double, val y: Double)

data class FormulaRegion(val left: Double, val top: Double, val right: Double, val bottom: Double)

object FormulaRegions {
    private const val operators = "=≠≈≡≤≥<>+−-×÷∈∉∫∑√∞∂∇→⇒"
    private const val structural = "≠≈≡≤≥∈∉∫∑√∞∂∇⇒"
    private val functions = Regex("\\b(?:lim|sin|cos|tan|log|ln|exp|sqrt)(?=\\s*[(_{])", RegexOption.IGNORE_CASE)
    private val functionCall = Regex("[A-Za-zα-ω]['′]*\\([A-Za-zα-ω0-9]")
    private val date = Regex("\\s*[0-9]{1,4}[-/][0-9]{1,2}(?:[-/][0-9]{1,4})?\\s*")
    private val piece = Regex("[A-Za-z]+|[^A-Za-z]")
    private val shortWord = Regex("\\b(?:the|and|for|let|are|has|was|its|if|of|is|in|to|by|at|as|be|or|an|on|we|so|then|from)\\b",
        RegexOption.IGNORE_CASE)
    private const val scripts = "₀₁₂₃₄₅₆₇₈₉⁰¹²³⁴⁵⁶⁷⁸⁹"

    /** Polygon order is top-left, top-right, bottom-right, bottom-left. */
    fun project(region: FormulaRegion, quad: List<FormulaPoint>): List<FormulaPoint> {
        require(quad.size == 4)
        val left = quad.minOf { it.x }
        val width = quad.maxOf { it.x } - left
        require(width > 0)
        val start = ((region.left - left) / width).coerceIn(0.0, 1.0)
        val end = ((region.right - left) / width).coerceIn(start, 1.0)
        fun lerp(a: FormulaPoint, b: FormulaPoint, t: Double) =
            FormulaPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        return listOf(lerp(quad[0], quad[1], start), lerp(quad[0], quad[1], end),
            lerp(quad[3], quad[2], end), lerp(quad[3], quad[2], start))
    }

    /**
     * Pixel bounds in the same coordinate system as the OCR line.
     * Text offsets estimate a subregion when prose surrounds a formula.
     */
    fun locate(text: String, line: FormulaRegion): List<FormulaRegion> {
        if (!listOf(line.left, line.top, line.right, line.bottom).all(Double::isFinite)) return emptyList()
        if (line.left >= line.right || line.top >= line.bottom || text.isBlank()) return emptyList()
        val tokens = piece.findAll(text)
        val selected = mutableListOf<FormulaRegion>()
        val offsets = DoubleArray(text.length + 1)
        for (i in text.indices) {
            offsets[i + 1] = offsets[i] + when {
                text[i].isWhitespace() -> .4
                text[i].code in 0x3400..0x9fff -> 1.7
                else -> 1.0
            }
        }

        fun add(start: Int, end: Int) {
            val span = text.substring(start, end)
            if (date.matches(span)) return
            val count = span.count { it in operators }
            val operands = span.count { it.isDigit() || it in 'a'..'z' || it in 'A'..'Z' || it in 'α'..'ω' }
            val meaningful = operands >= 2 && (
                count > 0 || functions.containsMatchIn(span) || span.any { it in scripts || it in "^_" } ||
                    functionCall.containsMatchIn(span)
                ) || operands >= 1 && span.any { it in structural }
            if (!meaningful) return
            val first = span.indexOfFirst { !it.isWhitespace() }
            val last = span.indexOfLast { !it.isWhitespace() }
            val width = line.right - line.left
            val padding = minOf(width * .035, (line.bottom - line.top) * .32)
            selected += FormulaRegion(
                (line.left + width * offsets[start + first] / offsets.last() - padding).coerceAtLeast(line.left),
                line.top,
                (line.left + width * offsets[start + last + 1] / offsets.last() + padding).coerceAtMost(line.right),
                line.bottom
            )
        }

        var start = 0
        var nesting = 0
        for (token in tokens) {
            val value = token.value
            if (value[0] in "([{") nesting++
            if (value[0] in ")]}") nesting = (nesting - 1).coerceAtLeast(0)
            val formulaName = value.equals("sqrt", ignoreCase = true)
            val prose = (value.length >= 4 && !formulaName) || value[0].code in 0x3400..0x9fff ||
                (nesting == 0 && shortWord.matches(value)) ||
                (nesting == 0 && value[0] in "：:，,；;。!?！？")
            if (prose) {
                add(start, token.range.first)
                start = token.range.last + 1
            }
        }
        add(start, text.length)
        return selected
    }
}






