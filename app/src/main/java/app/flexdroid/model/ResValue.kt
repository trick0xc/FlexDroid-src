package app.flexdroid.model

/** The resources of an app that a unit can replace, and how the typed text is read. */
object ResValue {
    /** The kinds that hold a value that can be typed. */
    val PLAIN = listOf("string", "plurals", "array", "bool", "integer", "color", "dimen")

    /** The kinds that are a file inside the app: they take another file, or another resource. */
    val FILES = listOf("drawable", "mipmap", "raw", "font")

    /** The kinds that can only be pointed at another resource of the same kind (`@layout/other`). */
    val LINKS = listOf("layout", "menu", "anim", "animator", "xml", "style")

    val TYPES = PLAIN + FILES + LINKS

    /** Marks a value that carries a whole file, as base64. */
    const val FILE_PREFIX = "data:"

    /** The largest file a unit carries, so that patches stay light to load and to share. */
    const val MAX_FILE_BYTES = 256 * 1024

    /** A size as written in resources: the number and its unit (dp, sp, px, pt, in, mm). */
    class Dimension(val amount: Float, val unit: String)

    /** Another resource of the app to use in place of this one. */
    class Redirect(val type: String, val name: String) {
        /** Its id, found the first time it is needed; 0 until then. */
        @Volatile var id = 0
    }

    /** A file that takes the place of the resource. */
    class Blob(val bytes: ByteArray) {
        /** What was made of the bytes (a picture, a font), kept for the next reads. */
        @Volatile var decoded: Any? = null
    }

    private val dimension = Regex("^(-?\\d+(?:\\.\\d+)?)\\s*(dp|dip|sp|px|pt|in|mm)$")
    private val reference = Regex("^@([a-z]+)/([A-Za-z0-9_.$]+)$")
    private val pictures = setOf("drawable", "mipmap")

    /**
     * The typed text as a value of [type]: a [Redirect] (`@type/name`), a [Blob] (a chosen file),
     * a String (also for plurals, one text for every amount), a list of lines (array), a Boolean,
     * an Int (integer, colour, and the colour that stands in for a picture) or a [Dimension].
     * Null when the text is not a value of that type.
     */
    fun parse(type: String, typed: String): Any? {
        val text = typed.trim()
        reference.find(text)?.let { found ->
            val other = found.groupValues[1]
            val fits = other == type || (type in pictures && (other in pictures || other == "color"))
            if (fits) return Redirect(other, found.groupValues[2])
            if (type in LINKS || type in FILES) return null
        }
        if (text.startsWith(FILE_PREFIX)) {
            if (type !in FILES) return if (type == "string" || type == "plurals") typed else null
            val bytes = runCatching { java.util.Base64.getDecoder().decode(text.removePrefix(FILE_PREFIX)) }.getOrNull()
            return bytes?.takeIf { it.isNotEmpty() && it.size <= MAX_FILE_BYTES }?.let { Blob(it) }
        }
        return when (type) {
            "string", "plurals" -> typed
            "array" -> typed.split("\n")
            "drawable", "mipmap" -> color(text)
            "bool" -> when (text.lowercase()) {
                "true" -> true
                "false" -> false
                else -> null
            }
            "integer" -> PatchUnit.number(text)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
            "color" -> color(text)
            "dimen" -> dimension.find(text.lowercase())?.let {
                Dimension(it.groupValues[1].toFloat(), if (it.groupValues[2] == "dip") "dp" else it.groupValues[2])
            }
            else -> null
        }
    }

    /**
     * Apps that strip the names of their resources leave every one called "(name removed)".
     * Such a resource is told by its number instead, written as its name: `0x7f120a3b`.
     */
    fun idOf(name: String): Int =
        if (numbered.matches(name)) name.drop(2).toLong(16).toInt() else 0

    fun nameOf(id: Int): String = "0x%08x".format(id)

    private val numbered = Regex("^0x[0-9a-fA-F]{8}$")

    /** A short way to show a value in a list: a file is told by its size. */
    fun describe(typed: String): String =
        if (typed.startsWith(FILE_PREFIX)) "file · ${(typed.length - FILE_PREFIX.length) * 3 / 4 / 1024 + 1} KB"
        else if (typed.length > 120) typed.take(120) + "…" else typed

    /** #RGB, #ARGB, #RRGGBB or #AARRGGBB. */
    private fun color(text: String): Int? {
        if (!text.startsWith("#")) return null
        var hex = text.drop(1)
        if (hex.length == 3 || hex.length == 4) hex = hex.map { "$it$it" }.joinToString("")
        if (hex.length == 6) hex = "ff$hex"
        if (hex.length != 8) return null
        return hex.toLongOrNull(16)?.toInt()
    }
}
