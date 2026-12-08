package app.flexdroid.dex

/**
 * Turns the names C++ compilers give functions (`_ZN6Player8getCoinsEv`) back into what was
 * written (`Player::getCoins()`). Only for showing: it covers the common shapes and gives up,
 * answering null or a shortened form, on the rest.
 */
object Demangler {

    private val BUILTIN = mapOf(
        'v' to "void", 'b' to "bool", 'c' to "char", 'a' to "signed char", 'h' to "unsigned char",
        's' to "short", 't' to "unsigned short", 'i' to "int", 'j' to "unsigned", 'l' to "long",
        'm' to "unsigned long", 'x' to "long long", 'y' to "unsigned long long", 'f' to "float",
        'd' to "double", 'e' to "long double", 'w' to "wchar_t", 'z' to "..."
    )
    private val STD = mapOf(
        "St" to "std", "Sa" to "std::allocator", "Ss" to "std::string", "Sb" to "std::basic_string",
        "Si" to "std::istream", "So" to "std::ostream", "Sd" to "std::iostream"
    )
    private val OPERATORS = mapOf(
        "nw" to "new", "dl" to "delete", "pl" to "+", "mi" to "-", "ml" to "*", "dv" to "/", "eq" to "==",
        "ne" to "!=", "lt" to "<", "gt" to ">", "le" to "<=", "ge" to ">=", "aS" to "=", "cl" to "()",
        "ix" to "[]", "pt" to "->", "ls" to "<<", "rs" to ">>", "pL" to "+=", "mI" to "-=", "nt" to "!",
        "pp" to "++", "mm" to "--", "aa" to "&&", "oo" to "||", "an" to "&", "or" to "|"
    )

    private class Reader(val text: String, var at: Int) {
        val more get() = at < text.length
        fun peek(): Char = if (more) text[at] else '\u0000'
        fun startsWith(prefix: String) = text.startsWith(prefix, at)
    }

    fun demangle(symbol: String): String? {
        if (!symbol.startsWith("_Z") || symbol.length < 4) return null
        return runCatching {
            val reader = Reader(symbol, 2)
            val name = name(reader) ?: return null
            // A name with template arguments is shown without them and without its parameters.
            if (name.endsWith("<…>") || !reader.more) return name
            val parameters = ArrayList<String>()
            while (reader.more) {
                val type = type(reader)
                if (type == null) {
                    parameters += "…"
                    break
                }
                parameters += type
            }
            name + if (parameters == listOf("void")) "()" else parameters.joinToString(", ", "(", ")")
        }.getOrNull()
    }

    /** `6Player` gives `Player`; null when no length stands here. */
    private fun source(reader: Reader): String? {
        var length = 0
        var digits = 0
        while (reader.peek().isDigit()) {
            length = length * 10 + (reader.peek() - '0')
            reader.at++
            if (++digits > 4) return null
        }
        if (digits == 0 || length == 0 || reader.at + length > reader.text.length) return null
        val word = reader.text.substring(reader.at, reader.at + length)
        reader.at += length
        return if (word.startsWith("_GLOBAL__N")) "(anonymous)" else word
    }

    private fun name(reader: Reader): String? {
        if (reader.peek() != 'N') {
            val std = STD.entries.firstOrNull { reader.startsWith(it.key) }
            if (std != null) {
                reader.at += 2
                if (std.key != "St") return std.value
                return "std::" + (source(reader) ?: return null)
            }
            return source(reader)
        }
        reader.at++
        // const, volatile and reference marks of the method itself are of no use in a list.
        while (reader.peek() in "KVrRO") reader.at++
        val parts = ArrayList<String>()
        while (reader.more && reader.peek() != 'E') {
            val std = STD.entries.firstOrNull { reader.startsWith(it.key) }
            val next = reader.peek()
            when {
                std != null -> {
                    reader.at += 2
                    parts += std.value
                }
                next.isDigit() -> parts += source(reader) ?: return null
                next == 'C' && reader.at + 1 < reader.text.length && reader.text[reader.at + 1].isDigit() -> {
                    reader.at += 2
                    parts += parts.lastOrNull()?.substringAfterLast("::") ?: return null
                }
                next == 'D' && reader.at + 1 < reader.text.length && reader.text[reader.at + 1].isDigit() -> {
                    reader.at += 2
                    parts += "~" + (parts.lastOrNull()?.substringAfterLast("::") ?: return null)
                }
                next == 'I' -> return parts.joinToString("::") + "<…>"
                else -> {
                    val operator = OPERATORS[reader.text.substring(reader.at, minOf(reader.at + 2, reader.text.length))]
                        ?: return if (parts.isEmpty()) null else parts.joinToString("::") + "::…"
                    reader.at += 2
                    parts += "operator$operator"
                }
            }
        }
        if (!reader.more || parts.isEmpty()) return null
        reader.at++
        return parts.joinToString("::")
    }

    private fun type(reader: Reader): String? {
        val next = reader.peek()
        return when {
            next == 'P' -> { reader.at++; type(reader)?.let { "$it*" } }
            next == 'R' -> { reader.at++; type(reader)?.let { "$it&" } }
            next == 'O' -> { reader.at++; type(reader)?.let { "$it&&" } }
            next == 'K' -> { reader.at++; type(reader)?.let { "const $it" } }
            next == 'N' || next.isDigit() -> name(reader)?.takeIf { !it.endsWith("<…>") && !it.endsWith("…") }
            next == 'S' -> STD.entries.firstOrNull { it.key != "St" && reader.startsWith(it.key) }?.let {
                reader.at += 2
                it.value
            } ?: if (reader.startsWith("St")) name(reader) else null
            next in BUILTIN -> { reader.at++; BUILTIN[next] }
            else -> null
        }
    }
}
