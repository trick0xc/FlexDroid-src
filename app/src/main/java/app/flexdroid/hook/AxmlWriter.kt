package app.flexdroid.hook

import android.content.res.Resources
import android.util.TypedValue
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.StringReader

/**
 * Turns an XML file as people write it into the compiled form Android keeps inside an APK, so
 * that a unit can put a written .xml (a shape, a selector, a layout…) in the place of one of
 * the app's. Names of attributes and of other resources are looked up in [Resources], which
 * has to be the target app's.
 *
 * The build tools know the kind of every attribute; here the kind is told from how the value
 * is written, and words such as `vertical` or `match_parent` from a table of the usual ones.
 */
object AxmlWriter {

    class Failure(message: String) : Exception(message)

    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private const val TOOLS = "http://schemas.android.com/tools"

    private class Attribute(val uri: String, val name: String, val id: Int, val raw: String) {
        var type = TypedValue.TYPE_STRING
        var data = 0
        var isText = true
    }

    private class Element(val uri: String, val name: String, val line: Int, val attributes: List<Attribute>, val spaces: List<Pair<String, String>>)

    /** Attributes whose value is a text even when it looks like a number. */
    private val TEXTS = setOf(
        "text", "hint", "pathData", "name", "tag", "contentDescription", "title", "summary", "key", "label",
        "fontFamily", "action", "digits", "propertyName", "propertyXName", "propertyYName", "versionName",
        "titleCondensed", "tooltipText", "class", "fontFeatureSettings", "fontVariationSettings", "mimeType"
    )

    private val GRAVITY = mapOf(
        "top" to 0x30, "bottom" to 0x50, "left" to 0x03, "right" to 0x05, "center_vertical" to 0x10,
        "fill_vertical" to 0x70, "center_horizontal" to 0x01, "fill_horizontal" to 0x07, "center" to 0x11,
        "fill" to 0x77, "clip_vertical" to 0x80, "clip_horizontal" to 0x08, "start" to 0x800003, "end" to 0x800005
    )
    private val SIZE = mapOf("match_parent" to -1, "fill_parent" to -1, "wrap_content" to -2)
    private val TILE = mapOf("disabled" to -1, "clamp" to 0, "repeat" to 1, "mirror" to 2)
    private val TINT = mapOf("src_over" to 3, "src_in" to 5, "src_atop" to 9, "multiply" to 14, "screen" to 15, "add" to 16)

    /** The words an attribute takes in place of a number. Several joined by | are added up. */
    private val WORDS: Map<String, Map<String, Int>> = mapOf(
        "layout_width" to SIZE, "layout_height" to SIZE,
        "orientation" to mapOf("horizontal" to 0, "vertical" to 1),
        "gravity" to GRAVITY, "layout_gravity" to GRAVITY, "foregroundGravity" to GRAVITY,
        "visibility" to mapOf("visible" to 0, "invisible" to 1, "gone" to 2),
        "textStyle" to mapOf("normal" to 0, "bold" to 1, "italic" to 2),
        "typeface" to mapOf("normal" to 0, "sans" to 1, "serif" to 2, "monospace" to 3),
        "scaleType" to mapOf(
            "matrix" to 0, "fitXY" to 1, "fitStart" to 2, "fitCenter" to 3, "fitEnd" to 4, "center" to 5,
            "centerCrop" to 6, "centerInside" to 7
        ),
        "shape" to mapOf("rectangle" to 0, "oval" to 1, "line" to 2, "ring" to 3),
        "type" to mapOf("linear" to 0, "radial" to 1, "sweep" to 2),
        "tileMode" to TILE, "tileModeX" to TILE, "tileModeY" to TILE,
        "fillType" to mapOf("nonZero" to 0, "evenOdd" to 1),
        "strokeLineCap" to mapOf("butt" to 0, "round" to 1, "square" to 2),
        "strokeLineJoin" to mapOf("miter" to 0, "round" to 1, "bevel" to 2),
        "tintMode" to TINT, "backgroundTintMode" to TINT, "foregroundTintMode" to TINT,
        "ellipsize" to mapOf("none" to 0, "start" to 1, "middle" to 2, "end" to 3, "marquee" to 4),
        "textAlignment" to mapOf(
            "inherit" to 0, "gravity" to 1, "textStart" to 2, "textEnd" to 3, "center" to 4, "viewStart" to 5, "viewEnd" to 6
        ),
        "layoutDirection" to mapOf("ltr" to 0, "rtl" to 1, "inherit" to 2, "locale" to 3),
        "importantForAccessibility" to mapOf("auto" to 0, "yes" to 1, "no" to 2, "noHideDescendants" to 4),
        "repeatMode" to mapOf("restart" to 1, "reverse" to 2),
        "repeatCount" to mapOf("infinite" to -1),
        "showAsAction" to mapOf("never" to 0, "ifRoom" to 1, "always" to 2, "withText" to 4, "collapseActionView" to 8),
        "scrollbars" to mapOf("none" to 0, "horizontal" to 0x100, "vertical" to 0x200),
        "focusable" to mapOf("false" to 0, "true" to 1, "auto" to 0x10),
        "inputType" to mapOf(
            "none" to 0, "text" to 1, "number" to 2, "phone" to 3, "textMultiLine" to 0x20001, "textPassword" to 0x81,
            "textEmailAddress" to 0x21, "textUri" to 0x11, "numberDecimal" to 0x2002, "numberSigned" to 0x1002,
            "textCapSentences" to 0x4001, "textNoSuggestions" to 0x80001
        ),
        "valueType" to mapOf("floatType" to 0, "intType" to 1, "pathType" to 2, "colorType" to 3),
        "ordering" to mapOf("together" to 0, "sequentially" to 1),
        "innerRadius" to emptyMap(), "autoSizeTextType" to mapOf("none" to 0, "uniform" to 1),
        "layout_constraintTop_toTopOf" to mapOf("parent" to 0), "layout_constraintTop_toBottomOf" to mapOf("parent" to 0),
        "layout_constraintBottom_toTopOf" to mapOf("parent" to 0), "layout_constraintBottom_toBottomOf" to mapOf("parent" to 0),
        "layout_constraintStart_toStartOf" to mapOf("parent" to 0), "layout_constraintStart_toEndOf" to mapOf("parent" to 0),
        "layout_constraintEnd_toStartOf" to mapOf("parent" to 0), "layout_constraintEnd_toEndOf" to mapOf("parent" to 0),
        "layout_constraintLeft_toLeftOf" to mapOf("parent" to 0), "layout_constraintLeft_toRightOf" to mapOf("parent" to 0),
        "layout_constraintRight_toLeftOf" to mapOf("parent" to 0), "layout_constraintRight_toRightOf" to mapOf("parent" to 0)
    )

    private val UNITS = mapOf("px" to 0, "dp" to 1, "dip" to 1, "sp" to 2, "pt" to 3, "in" to 4, "mm" to 5)
    private val dimension = Regex("^(-?\\d*\\.?\\d+)(px|dp|dip|sp|pt|in|mm)$")
    private val fraction = Regex("^(-?\\d*\\.?\\d+)%(p?)$")
    private val whole = Regex("^-?\\d+$")
    private val hex = Regex("^0[xX][0-9a-fA-F]{1,8}$")
    private val decimal = Regex("^-?(\\d+\\.\\d*|\\.\\d+|\\d+)([eE]-?\\d+)?$")

    /** A number with a point the way resources keep it: 24 bits, how far the point is moved, and the unit. */
    private fun complex(amount: Double, unit: Int): Int {
        for ((radix, shift) in listOf(3 to 23, 2 to 15, 1 to 7, 0 to 0)) {
            val mantissa = Math.round(amount * (1L shl shift))
            if (mantissa in -0x800000L..0x7FFFFFL) return (mantissa.toInt() shl 8) or (radix shl 4) or unit
        }
        return unit
    }

    fun compile(text: String, resources: Resources, packageName: String): ByteArray {
        /** `@type/name`, `@android:type/name`, `@+id/name`, `?attr/name`, `?name`, `@0x7f…`. */
        fun reference(raw: String): Int {
            var body = raw.drop(1).removePrefix("+").removePrefix("*")
            if (hex.matches(body)) return body.drop(2).toLong(16).toInt()
            var owner = packageName
            val colon = body.indexOf(':')
            if (colon >= 0) {
                owner = body.substring(0, colon)
                body = body.substring(colon + 1)
            }
            val slash = body.indexOf('/')
            val kind = if (slash >= 0) body.substring(0, slash) else if (raw.startsWith("?")) "attr" else throw Failure(raw)
            val id = resources.getIdentifier(body.substring(slash + 1), kind, owner)
            if (id == 0) throw Failure(raw)
            return id
        }

        fun value(attribute: Attribute) {
            val raw = attribute.raw
            fun typed(type: Int, data: Int) {
                attribute.type = type
                attribute.data = data
                attribute.isText = false
            }
            val words = WORDS[attribute.name]
            when {
                raw == "@null" || raw == "@empty" -> typed(TypedValue.TYPE_REFERENCE, 0)
                raw.startsWith("@") && raw.length > 1 && !raw.startsWith("@string/") && attribute.name in TEXTS ->
                    typed(TypedValue.TYPE_REFERENCE, reference(raw))
                raw.startsWith("@") && raw.length > 1 -> typed(TypedValue.TYPE_REFERENCE, reference(raw))
                raw.startsWith("?") && raw.length > 1 -> typed(TypedValue.TYPE_ATTRIBUTE, reference(raw))
                attribute.name in TEXTS -> Unit
                words != null && raw.split('|').all { it.trim() in words } ->
                    typed(TypedValue.TYPE_INT_HEX, raw.split('|').fold(0) { sum, word -> sum or words.getValue(word.trim()) })
                raw.startsWith("#") -> {
                    val digits = raw.drop(1)
                    val number = digits.toLongOrNull(16) ?: return
                    when (digits.length) {
                        8 -> typed(TypedValue.TYPE_INT_COLOR_ARGB8, number.toInt())
                        6 -> typed(TypedValue.TYPE_INT_COLOR_RGB8, (number or 0xFF000000L).toInt())
                        4 -> {
                            val wide = digits.map { "$it$it" }.joinToString("").toLong(16)
                            typed(TypedValue.TYPE_INT_COLOR_ARGB4, wide.toInt())
                        }
                        3 -> {
                            val wide = digits.map { "$it$it" }.joinToString("").toLong(16)
                            typed(TypedValue.TYPE_INT_COLOR_RGB4, (wide or 0xFF000000L).toInt())
                        }
                    }
                }
                raw == "true" -> typed(TypedValue.TYPE_INT_BOOLEAN, -1)
                raw == "false" -> typed(TypedValue.TYPE_INT_BOOLEAN, 0)
                dimension.matches(raw) -> dimension.find(raw)!!.let {
                    typed(TypedValue.TYPE_DIMENSION, complex(it.groupValues[1].toDouble(), UNITS.getValue(it.groupValues[2])))
                }
                fraction.matches(raw) -> fraction.find(raw)!!.let {
                    typed(TypedValue.TYPE_FRACTION, complex(it.groupValues[1].toDouble() / 100, if (it.groupValues[2].isEmpty()) 0 else 1))
                }
                whole.matches(raw) -> raw.toLongOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }
                    ?.let { typed(TypedValue.TYPE_INT_DEC, it.toInt()) }
                hex.matches(raw) -> typed(TypedValue.TYPE_INT_HEX, raw.drop(2).toLong(16).toInt())
                decimal.matches(raw) -> typed(TypedValue.TYPE_FLOAT, java.lang.Float.floatToIntBits(raw.toFloat()))
            }
        }

        // First the file is read into elements, in the order they open and close.
        val opened = ArrayList<Any>()
        val parser = android.util.Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(text.removePrefix("﻿")))
        val stack = ArrayList<Element>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val spaces = ArrayList<Pair<String, String>>()
                for (i in parser.getNamespaceCount(parser.depth - 1) until parser.getNamespaceCount(parser.depth)) {
                    val uri = parser.getNamespaceUri(i).orEmpty()
                    if (uri != TOOLS) spaces += Pair(parser.getNamespacePrefix(i).orEmpty(), uri)
                }
                val attributes = ArrayList<Attribute>()
                for (i in 0 until parser.attributeCount) {
                    val uri = parser.getAttributeNamespace(i).orEmpty()
                    // What is only for the editor never reaches an APK.
                    if (uri == TOOLS) continue
                    val name = parser.getAttributeName(i)
                    val id = when {
                        uri.isEmpty() -> 0
                        uri == ANDROID -> resources.getIdentifier(name, "attr", "android")
                        else -> resources.getIdentifier(name, "attr", packageName)
                    }
                    attributes += Attribute(uri, name, id, parser.getAttributeValue(i)).also { value(it) }
                }
                // Android reads the attributes expecting them in the order of their numbers.
                attributes.sortWith(
                    compareBy<Attribute> { it.id == 0 }.thenBy { it.id.toLong() and 0xFFFFFFFFL }.thenBy { it.name }
                )
                val element = Element(parser.namespace.orEmpty(), parser.name, parser.lineNumber, attributes, spaces)
                stack += element
                opened += element
            } else if (event == XmlPullParser.END_TAG) {
                opened += Pair(stack.removeAt(stack.size - 1), parser.lineNumber)
            }
            event = parser.next()
        }
        if (opened.isEmpty()) throw Failure("no element")

        // The texts: the names of attributes that have a number come first, in step with their numbers.
        val pool = ArrayList<String>()
        val numbered = LinkedHashMap<Int, Int>()
        for (item in opened) if (item is Element) for (attribute in item.attributes) {
            if (attribute.id != 0 && attribute.id !in numbered) {
                numbered[attribute.id] = pool.size
                pool += attribute.name
            }
        }
        val others = HashMap<String, Int>()
        fun string(text: String): Int = others.getOrPut(text) {
            pool += text
            pool.size - 1
        }
        fun stringOrNone(text: String): Int = if (text.isEmpty()) -1 else string(text)

        val body = Chunk()
        fun space(type: Int, line: Int, space: Pair<String, String>) {
            body.short(type).short(16).int(24).int(line).int(-1).int(string(space.first)).int(string(space.second))
        }
        for (item in opened) {
            if (item is Element) {
                item.spaces.forEach { space(0x0100, item.line, it) }
                val attributes = item.attributes
                fun position(match: (Attribute) -> Boolean) = attributes.indexOfFirst(match) + 1
                body.short(0x0102).short(16).int(36 + 20 * attributes.size).int(item.line).int(-1)
                    .int(stringOrNone(item.uri)).int(string(item.name))
                    .short(20).short(20).short(attributes.size)
                    .short(position { it.uri == ANDROID && it.name == "id" })
                    .short(position { it.uri.isEmpty() && it.name == "class" })
                    .short(position { it.uri.isEmpty() && it.name == "style" })
                for (attribute in attributes) {
                    val text = if (attribute.isText) string(attribute.raw) else -1
                    body.int(stringOrNone(attribute.uri))
                        .int(if (attribute.id != 0) numbered.getValue(attribute.id) else string(attribute.name))
                        .int(text).short(8).byte(0).byte(attribute.type).int(if (attribute.isText) text else attribute.data)
                }
            } else {
                @Suppress("UNCHECKED_CAST")
                val (element, line) = item as Pair<Element, Int>
                body.short(0x0103).short(16).int(24).int(line).int(-1).int(stringOrNone(element.uri)).int(string(element.name))
                element.spaces.asReversed().forEach { space(0x0101, line, it) }
            }
        }

        // The texts, two bytes a letter, each with its length before and a zero after.
        val texts = Chunk()
        val offsets = IntArray(pool.size)
        pool.forEachIndexed { index, word ->
            offsets[index] = texts.size
            if (word.length > 0x7FFF) texts.short(0x8000 or (word.length ushr 16)).short(word.length and 0xFFFF)
            else texts.short(word.length)
            word.forEach { texts.short(it.code) }
            texts.short(0)
        }
        while (texts.size % 4 != 0) texts.byte(0)
        val stringsStart = 28 + 4 * pool.size
        val strings = Chunk().short(0x0001).short(28).int(stringsStart + texts.size).int(pool.size).int(0).int(0)
            .int(stringsStart).int(0)
        offsets.forEach { strings.int(it) }
        strings.bytes(texts)

        val map = Chunk().short(0x0180).short(8).int(8 + 4 * numbered.size)
        numbered.keys.forEach { map.int(it) }

        val file = Chunk().short(0x0003).short(8).int(8 + strings.size + map.size + body.size)
        return file.bytes(strings).bytes(map).bytes(body).toByteArray()
    }

    /** Bytes written the way resource files keep numbers: the low byte first. */
    private class Chunk {
        private val out = ByteArrayOutputStream()
        val size: Int get() = out.size()
        fun byte(value: Int): Chunk {
            out.write(value and 0xFF)
            return this
        }
        fun short(value: Int): Chunk = byte(value).byte(value ushr 8)
        fun int(value: Int): Chunk = short(value).short(value ushr 16)
        fun bytes(other: Chunk): Chunk {
            other.out.writeTo(out)
            return this
        }
        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
