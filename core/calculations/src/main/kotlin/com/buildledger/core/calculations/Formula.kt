package com.buildledger.core.calculations

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * A formula of the owner's own: numbers, names, + - * / ^ and brackets, and min, max, round, ceil, floor, sqrt. Exact decimal arithmetic.
 * It can only calculate: there is nothing in it that could reach files, records or the phone.
 */
class Formula private constructor(private val root: Node, /** In the order they appear. */ val variables: List<String>) {
    class Problem(message: String) : Exception(message)
    private fun interface Node { fun value(v: Map<String, BigDecimal>): BigDecimal }

    fun calculate(values: Map<String, BigDecimal>): BigDecimal = try { root.value(values).round(MathContext(20)).let { if (it.signum() == 0) BigDecimal.ZERO else it.stripTrailingZeros() } } catch (e: ArithmeticException) { throw Problem("This can't be calculated with these values") }

    companion object {
        private val MC = MathContext.DECIMAL128
        const val MAX_LENGTH = 300
        private val FUNCTIONS = mapOf("min" to 2..9, "max" to 2..9, "round" to 1..2, "ceil" to 1..1, "floor" to 1..1, "sqrt" to 1..1)

        fun parse(text: String): Formula {
            if (text.isBlank()) throw Problem("Enter a formula"); if (text.length > MAX_LENGTH) throw Problem("The formula is too long")
            val p = Parser(text); val n = p.sum(); if (!p.end) throw Problem("Something is wrong at \"${p.rest.take(12)}\""); return Formula(n, p.names.toList())
        }
        private fun power(a: BigDecimal, b: BigDecimal): BigDecimal { val n = runCatching { b.stripTrailingZeros().intValueExact() }.getOrElse { throw Problem("Powers must be whole numbers") }; if (n !in -20..20) throw Problem("Powers go up to 20"); return if (n >= 0) a.pow(n, MC) else BigDecimal.ONE.divide(a.pow(-n, MC), MC) }
        private fun call(f: String, a: List<BigDecimal>): BigDecimal = when (f) {
            "min" -> a.min(); "max" -> a.max(); "ceil" -> a[0].setScale(0, RoundingMode.CEILING); "floor" -> a[0].setScale(0, RoundingMode.FLOOR); "sqrt" -> if (a[0].signum() < 0) throw Problem("There is no root of a negative number") else BigMath.sqrt(a[0], MC)
            else -> a[0].setScale(a.getOrNull(1)?.toInt()?.coerceIn(0, 10) ?: 0, RoundingMode.HALF_UP)
        }
    }

    private class Parser(private val s: String) {
        private var i = 0; private var depth = 0; val names = LinkedHashSet<String>()
        private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        val end: Boolean get() { skip(); return i >= s.length }
        val rest get() = s.substring(i)
        private fun take(vararg c: Char): Char? { skip(); return if (i < s.length && s[i] in c) s[i++] else null }
        fun sum(): Node { if (++depth > 50) throw Problem("Too many brackets"); var a = product(); while (true) { val o = take('+', '-', '−') ?: break; val l = a; val r = product(); a = if (o == '+') Node { l.value(it).add(r.value(it), MC) } else Node { l.value(it).subtract(r.value(it), MC) } }; depth--; return a }
        private fun product(): Node { var a = signed(); while (true) { val o = take('*', '×', '/', '÷') ?: break; val l = a; val r = signed(); a = if (o == '*' || o == '×') Node { l.value(it).multiply(r.value(it), MC) } else Node { v -> val d = r.value(v); if (d.signum() == 0) throw Problem("Division by zero"); l.value(v).divide(d, MC) } }; return a }
        private fun signed(): Node { if (take('-', '−') != null) { if (++depth > 50) throw Problem("Too many signs"); val n = signed(); depth--; return Node { n.value(it).negate() } }; val a = single(); return if (take('^') != null) { val r = signed(); Node { power(a.value(it), r.value(it)) } } else a }
        private fun single(): Node {
            skip(); if (i >= s.length) throw Problem("Something is missing at the end")
            if (take('(') != null) { val n = sum(); if (take(')') == null) throw Problem("A bracket isn't closed"); return n }
            val from = i
            if (s[i].isDigit() || s[i] == '.') { while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++; val n = s.substring(from, i).toBigDecimalOrNull() ?: throw Problem("\"${s.substring(from, i)}\" is not a number"); return Node { n } }
            if (s[i].isLetter()) {
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                val name = s.substring(from, i); val range = FUNCTIONS[name.lowercase()]
                if (range != null && take('(') != null) { val a = arrayListOf(sum()); while (take(',') != null) a += sum(); if (take(')') == null) throw Problem("A bracket isn't closed"); if (a.size !in range) throw Problem("$name needs ${if (range.first == range.last) "${range.first}" else "${range.first} to ${range.last}"} value(s)"); return Node { v -> call(name.lowercase(), a.map { it.value(v) }) } }
                names += name; return Node { it[name] ?: throw Problem("Enter $name") }
            }
            throw Problem("Something is wrong at \"${rest.take(12)}\"")
        }
    }
}
