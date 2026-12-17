package io.snapbug.artboard.renderer

/**
 * Запись JSON без библиотек: рендер работает на classpath клиента, и своя kotlinx-serialization
 * там могла бы разойтись по версии с клиентской.
 */
object Json {
    fun write(value: Any?): String = StringBuilder().also { append(it, value, 0) }.append('\n').toString()

    private fun append(sb: StringBuilder, value: Any?, indent: Int) {
        when (value) {
            null -> sb.append("null")
            is String -> quote(sb, value)
            is Boolean -> sb.append(value)
            is Float -> sb.append(if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString())
            is Double -> sb.append(if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString())
            is Number -> sb.append(value)
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append("{\n")
                value.entries.forEachIndexed { i, (k, v) ->
                    pad(sb, indent + 1)
                    quote(sb, k.toString())
                    sb.append(": ")
                    append(sb, v, indent + 1)
                    sb.append(if (i < value.size - 1) ",\n" else "\n")
                }
                pad(sb, indent)
                sb.append('}')
            }
            is Iterable<*> -> {
                val items = value.toList()
                if (items.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append("[\n")
                items.forEachIndexed { i, v ->
                    pad(sb, indent + 1)
                    append(sb, v, indent + 1)
                    sb.append(if (i < items.size - 1) ",\n" else "\n")
                }
                pad(sb, indent)
                sb.append(']')
            }
            else -> quote(sb, value.toString())
        }
    }

    private fun pad(sb: StringBuilder, indent: Int) {
        repeat(indent) { sb.append("  ") }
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
                else -> if (c < ' ') sb.append("\\u").append(c.code.toString(16).padStart(4, '0')) else sb.append(c)
            }
        }
        sb.append('"')
    }
}
