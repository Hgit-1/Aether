package com.zhousl.aether.ui

import kotlin.math.*

private typealias Formula = (DoubleArray, Double, Double) -> Double

/** Compile a short, pure arithmetic expression once. No eval, names outside the declared inputs, or host calls. */
internal fun normalizeAnswerExpressionSource(raw: String): String {
    var source = raw.trim()
    val equalsIndex = source.indexOf('=')
    if (equalsIndex > 0) {
        val left = source.substring(0, equalsIndex).trim().lowercase().replace(" ", "")
        if (left == "y" || Regex("[a-z]\\(x\\)").matches(left)) {
            source = source.substring(equalsIndex + 1).trim()
        }
    }
    return source
}

internal class AnswerExpression(source: String, names: List<String>, allowX: Boolean = false, allowT: Boolean = false) {
    private val parser = Parser(normalizeAnswerExpressionSource(source), names, allowX, allowT)
    private val calculate = parser.compile()
    val usesTime get() = parser.usedTime
    fun eval(inputs: DoubleArray, x: Double = 0.0, t: Double = 0.0): Double = calculate(inputs, x, t)

    private class Parser(val source: String, val names: List<String>, val allowX: Boolean, val allowT: Boolean) {
        var usedTime = false
        var pos = 0
        var terms = 0
        fun compile(): Formula {
            require(source.length in 1..240)
            val result = expression(0, 0)
            spaces()
            require(pos == source.length)
            return result
        }
        fun spaces() { while (source.getOrNull(pos)?.isWhitespace() == true) pos++ }
        fun take(c: Char): Boolean {
            spaces()
            if (source.getOrNull(pos) != c) return false
            pos++
            return true
        }
        fun expression(minPrecedence: Int, depth: Int): Formula {
            require(depth <= 20 && ++terms <= 64)
            var left = atom(depth)
            while (true) {
                spaces()
                val op = source.getOrNull(pos) ?: break
                val precedence = when (op) {
                    '+', '-' -> 1
                    '*', '/' -> 2
                    '^' -> 3
                    else -> break
                }
                if (precedence < minPrecedence) break
                pos++
                val lhs = left
                val rhs = expression(if (op == '^') precedence else precedence + 1, depth + 1)
                left = { inputs, x, t ->
                    val a = lhs(inputs, x, t)
                    val b = rhs(inputs, x, t)
                    when (op) {
                        '+' -> a + b
                        '-' -> a - b
                        '*' -> a * b
                        '/' -> a / b
                        else -> a.pow(b)
                    }
                }
            }
            return left
        }
        fun atom(depth: Int): Formula {
            if (take('(')) {
                val inside = expression(0, depth + 1)
                require(take(')'))
                return inside
            }
            if (take('-')) {
                val operand = expression(3, depth + 1)
                return { args, x, t -> -operand(args, x, t) }
            }
            if (take('+')) return expression(3, depth + 1)
            val start = pos
            val c = requireNotNull(source.getOrNull(pos))
            if (c.isDigit() || c == '.') {
                while (pos < source.length && (source[pos].isDigit() || source[pos] == '.')) pos++
                val value = source.substring(start, pos).toDouble()
                require(value.isFinite())
                return { _, _, _ -> value }
            }
            while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_')) pos++
            require(start < pos)
            val token = source.substring(start, pos)
            if (take('(')) {
                val first = expression(0, depth + 1)
                if (token == "min" || token == "max" || token == "pow") {
                    require(take(','))
                    val second = expression(0, depth + 1)
                    require(take(')'))
                    return { args, x, t ->
                        val a = first(args, x, t)
                        val b = second(args, x, t)
                        when (token) {
                            "min" -> min(a, b)
                            "max" -> max(a, b)
                            else -> a.pow(b)
                        }
                    }
                }
                require(take(')'))
                val fn: (Double) -> Double = when (token) {
                    "sin" -> ::sin
                    "cos" -> ::cos
                    "tan" -> ::tan
                    "asin" -> ::asin
                    "acos" -> ::acos
                    "atan" -> ::atan
                    "sinh" -> ::sinh
                    "cosh" -> ::cosh
                    "tanh" -> ::tanh
                    "abs" -> ::abs
                    "sqrt" -> ::sqrt
                    "exp" -> ::exp
                    "ln", "log" -> ::ln
                    "log10" -> { value -> log10(value) }
                    "floor" -> { value -> floor(value) }
                    "ceil" -> { value -> ceil(value) }
                    "round" -> { value -> round(value) }
                    "sign" -> { value -> sign(value) }
                    else -> error("Unsupported function")
                }
                return { args, x, t -> fn(first(args, x, t)) }
            }
            if (token == "pi") return { _, _, _ -> PI }
            if (token == "x" && allowX) return { _, x, _ -> x }
            val index = names.indexOf(token)
            if (token == "t") {
                if (index >= 0) return { inputs, _, _ -> inputs[index] }
                if (allowT) {
                    usedTime = true
                    return { _, _, t -> t }
                }
            }
            if (token == "e" && index < 0) return { _, _, _ -> E }
            require(index >= 0)
            return { inputs, _, _ -> inputs[index] }
        }
    }
}
