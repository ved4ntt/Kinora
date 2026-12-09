package app.kinora.core

/*
 * Minimal JSON for the add-on protocol and the Supabase sync data. Dependency-free on purpose: the same code runs on Android and Windows and
 * is covered by plain unit tests. Values are Map<String, Any?>, List<Any?>, String, Long, Double, Boolean or null.
 * Unknown fields are never dropped, so data written by the website or the older apps survives a round trip through the native apps.
 */
class JsonException(message: String) : Exception(message)

object Json {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value(0)
        p.ws()
        if (p.i != text.length) throw JsonException("unexpected data at ${p.i}")
        return v
    }

    fun parseOrNull(text: String?): Any? = if (text == null) null else try { parse(text) } catch (e: JsonException) { null }

    fun stringify(v: Any?): String = StringBuilder().also { write(it, v) }.toString()

    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v.toString())
            is Int, is Long, is Short, is Byte -> sb.append(v.toString())
            is Double -> sb.append(if (v.isNaN() || v.isInfinite()) "null" else if (v == v.toLong().toDouble() && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString())
            is Float -> write(sb, v.toDouble())
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) sb.append(',')
                    first = false
                    quote(sb, k.toString())
                    sb.append(':')
                    write(sb, x)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (x in v) {
                    if (!first) sb.append(',')
                    first = false
                    write(sb, x)
                }
                sb.append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') {
                    sb.append("\\u")
                    sb.append(c.code.toString(16).padStart(4, '0'))
                } else sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0

        fun ws() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t' || s[i] == '\uFEFF')) i++
        }

        fun value(depth: Int): Any? {
            if (depth > 200) throw JsonException("too deep")
            if (i >= s.length) throw JsonException("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else throw JsonException("unexpected '$c' at $i")
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw JsonException("bad literal at $i")
            i += word.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws()
                if (i >= s.length || s[i] != '"') throw JsonException("key expected at $i")
                val k = str()
                ws()
                if (i >= s.length || s[i] != ':') throw JsonException("':' expected at $i")
                i++
                ws()
                m[k] = value(depth + 1)
                ws()
                if (i >= s.length) throw JsonException("unexpected end")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return m }
                throw JsonException("',' or '}' expected at $i")
            }
        }

        private fun arr(depth: Int): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                ws()
                l.add(value(depth + 1))
                ws()
                if (i >= s.length) throw JsonException("unexpected end")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return l }
                throw JsonException("',' or ']' expected at $i")
            }
        }

        private fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw JsonException("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (i >= s.length) throw JsonException("bad escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw JsonException("bad \\u escape")
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: throw JsonException("bad \\u escape")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> throw JsonException("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Any {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && s[i] in '0'..'9') i++
            var isD = false
            if (i < s.length && s[i] == '.') { isD = true; i++; while (i < s.length && s[i] in '0'..'9') i++ }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                isD = true
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            val t = s.substring(st, i)
            if (t == "-" || t.isEmpty()) throw JsonException("bad number at $st")
            return if (!isD) (t.toLongOrNull() ?: t.toDouble()) else t.toDouble()
        }
    }
}

// ---- tolerant accessors: a missing or differently typed field gives null / empty instead of an exception ----

@Suppress("UNCHECKED_CAST")
fun Any?.asObj(): Map<String, Any?> = (this as? Map<String, Any?>) ?: emptyMap()
fun Any?.asArr(): List<Any?> = (this as? List<Any?>) ?: emptyList()
fun Any?.at(key: String): Any? = (this as? Map<*, *>)?.get(key)
fun Any?.at(index: Int): Any? = (this as? List<*>)?.getOrNull(index)

fun Any?.str(): String? = when (this) {
    is String -> this
    is Long -> toString()
    is Int -> toString()
    is Double -> if (this == toLong().toDouble()) toLong().toString() else toString()
    is Boolean -> toString()
    else -> null
}

fun Any?.long(): Long? = when (this) {
    is Long -> this
    is Int -> toLong()
    is Double -> if (isNaN()) null else toLong()
    is String -> trim().toLongOrNull() ?: trim().toDoubleOrNull()?.toLong()
    else -> null
}

fun Any?.int(): Int? = long()?.let { if (it > Int.MAX_VALUE || it < Int.MIN_VALUE) null else it.toInt() }

fun Any?.dbl(): Double? = when (this) {
    is Double -> this
    is Long -> toDouble()
    is Int -> toDouble()
    is String -> trim().toDoubleOrNull()
    else -> null
}

fun Any?.bool(): Boolean? = when (this) {
    is Boolean -> this
    is String -> when (lowercase()) { "true" -> true; "false" -> false; else -> null }
    else -> null
}

fun Any?.strList(): List<String> = asArr().mapNotNull { it.str()?.takeIf { s -> s.isNotBlank() } }
