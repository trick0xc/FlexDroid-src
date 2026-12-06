package app.flexdroid.model

/** The values of an app's resources that a unit can replace, and how the typed text is read. */
object ResValue {
    /** The kinds of resource that hold one plain value. */
    val TYPES = listOf("string", "plurals", "array", "bool", "integer", "color", "dimen", "drawable", "mipmap")

    /** A size as written in resources: the number and its unit (dp, sp, px, pt, in, mm). */
    class Dimension(val amount: Float, val unit: String)

    private val dimension = Regex("^(-?\\d+(?:\\.\\d+)?)\\s*(dp|dip|sp|px|pt|in|mm)$")

    /**
     * The typed text as a value of [type]: a String (also for plurals, one text for every amount),
     * a list of lines (array), a Boolean, an Int (integer, colour, and the colour that stands in
     * for an image) or a [Dimension]. Null when the text is not a value of that type.
     */
    fun parse(type: String, typed: String): Any? {
        val text = typed.trim()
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
