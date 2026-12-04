package app.flexdroid.model

/** Helpers for dex type descriptors and for turning typed text into values. */
object Types {

    /** What the editor can offer for a slot of a given type. */
    enum class Kind { VOID, BOOLEAN, TEXT, OBJECT }

    private val boxed = mapOf(
        "Ljava/lang/Boolean;" to "Z",
        "Ljava/lang/Byte;" to "B",
        "Ljava/lang/Short;" to "S",
        "Ljava/lang/Character;" to "C",
        "Ljava/lang/Integer;" to "I",
        "Ljava/lang/Long;" to "J",
        "Ljava/lang/Float;" to "F",
        "Ljava/lang/Double;" to "D"
    )

    private val strings = setOf("Ljava/lang/String;", "Ljava/lang/CharSequence;")

    private val primitiveNames = mapOf(
        "V" to "void", "Z" to "boolean", "B" to "byte", "S" to "short", "C" to "char",
        "I" to "int", "J" to "long", "F" to "float", "D" to "double"
    )

    fun isPrimitive(descriptor: String): Boolean = descriptor.length == 1

    /** True when `null` is a legal value for the type. */
    fun isNullable(descriptor: String): Boolean = !isPrimitive(descriptor)

    fun kind(descriptor: String): Kind {
        val base = boxed[descriptor] ?: descriptor
        return when {
            base == "V" -> Kind.VOID
            base == "Z" -> Kind.BOOLEAN
            base.length == 1 || descriptor in strings -> Kind.TEXT
            else -> Kind.OBJECT
        }
    }

    /** `Ljava/lang/String;` -> `java.lang.String`, `[I` -> `int[]`. */
    fun readable(descriptor: String): String {
        var dimensions = 0
        while (dimensions < descriptor.length && descriptor[dimensions] == '[') dimensions++
        val element = descriptor.substring(dimensions)
        val name = primitiveNames[element]
            ?: if (element.startsWith("L") && element.endsWith(";")) {
                element.substring(1, element.length - 1).replace('/', '.')
            } else element
        return name + "[]".repeat(dimensions)
    }

    /** Like [readable] but without the package, to keep lists short. */
    fun short(descriptor: String): String {
        val full = readable(descriptor)
        val brackets = full.indexOf('[').let { if (it < 0) full.length else it }
        return full.substring(0, brackets).substringAfterLast('.') + full.substring(brackets)
    }

    /**
     * Turns [text] into a value of the given type.
     * @throws IllegalArgumentException when the text does not fit the type
     */
    fun parse(descriptor: String, text: String): Any {
        val base = boxed[descriptor] ?: descriptor
        val trimmed = text.trim()
        return try {
            when {
                descriptor in strings -> text
                base == "Z" -> when (trimmed.lowercase()) {
                    "true", "1" -> true
                    "false", "0" -> false
                    else -> throw IllegalArgumentException()
                }
                base == "B" -> trimmed.toByte()
                base == "S" -> trimmed.toShort()
                base == "C" -> if (text.length == 1) text[0] else throw IllegalArgumentException()
                base == "I" -> trimmed.toInt()
                base == "J" -> trimmed.removeSuffix("L").removeSuffix("l").toLong()
                base == "F" -> trimmed.removeSuffix("f").removeSuffix("F").toFloat()
                base == "D" -> trimmed.toDouble()
                else -> throw IllegalArgumentException()
            }
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("\"$text\" is not a valid ${readable(descriptor)}")
        }
    }

    /** True when [override] can be applied to a slot of this type. */
    fun isValid(descriptor: String, override: Override, isReturn: Boolean): Boolean = when (override.mode) {
        Mode.KEEP -> true
        Mode.NULL -> isNullable(descriptor) || (isReturn && descriptor == "V")
        Mode.VALUE -> runCatching { parse(descriptor, override.value) }.isSuccess
    }
}
