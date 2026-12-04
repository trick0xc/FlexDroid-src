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

    private val emptyMakers: Map<String, () -> Any> = mapOf(
        "Ljava/util/List;" to { ArrayList<Any?>() },
        "Ljava/util/Collection;" to { ArrayList<Any?>() },
        "Ljava/lang/Iterable;" to { ArrayList<Any?>() },
        "Ljava/util/ArrayList;" to { ArrayList<Any?>() },
        "Ljava/util/Set;" to { HashSet<Any?>() },
        "Ljava/util/HashSet;" to { HashSet<Any?>() },
        "Ljava/util/Map;" to { HashMap<Any?, Any?>() },
        "Ljava/util/HashMap;" to { HashMap<Any?, Any?>() }
    )

    fun isArray(descriptor: String): Boolean = descriptor.startsWith("[")

    /** True when "empty" can be offered: arrays and the common collection types. */
    fun hasEmpty(descriptor: String): Boolean = isArray(descriptor) || descriptor in emptyMakers

    /** A new empty collection for the type. Arrays are made by the caller, which has the class. */
    fun newEmpty(descriptor: String): Any =
        emptyMakers[descriptor]?.invoke() ?: throw IllegalArgumentException("No empty value for $descriptor")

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
        Mode.ARG -> (override.value.toIntOrNull() ?: -1) >= 0
        Mode.SELF -> !isPrimitive(descriptor)
        Mode.EMPTY -> hasEmpty(descriptor)
        Mode.ENUM -> !isPrimitive(descriptor) && !isArray(descriptor) && override.value.isNotBlank()
    }

    /**
     * Fits a value produced by a script into a method's return type: numbers are
     * converted to the declared numeric type and a missing value becomes zero/false.
     * @throws IllegalArgumentException when the value cannot be returned from the method
     */
    fun coerce(descriptor: String, value: Any?): Any? {
        val base = boxed[descriptor] ?: descriptor
        if (base == "V") return null
        if (value == null) {
            return when (descriptor) {
                "Z" -> false
                "B" -> 0.toByte()
                "S" -> 0.toShort()
                "C" -> 0.toChar()
                "I" -> 0
                "J" -> 0L
                "F" -> 0f
                "D" -> 0.0
                else -> null
            }
        }
        fun mismatch(): Nothing =
            throw IllegalArgumentException("${value.javaClass.name} cannot be returned as ${readable(descriptor)}")
        return when (base) {
            "Z" -> value as? Boolean ?: mismatch()
            "C" -> value as? Char ?: mismatch()
            "B" -> (value as? Number)?.toByte() ?: mismatch()
            "S" -> (value as? Number)?.toShort() ?: mismatch()
            "I" -> (value as? Number)?.toInt() ?: mismatch()
            "J" -> (value as? Number)?.toLong() ?: mismatch()
            "F" -> (value as? Number)?.toFloat() ?: mismatch()
            "D" -> (value as? Number)?.toDouble() ?: mismatch()
            else -> value
        }
    }
}
