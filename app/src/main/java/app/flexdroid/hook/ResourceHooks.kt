package app.flexdroid.hook

import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.util.Log
import android.util.TypedValue
import com.highcapable.yukihookapi.hook.param.PackageParam
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.ResValue
import app.flexdroid.model.Shared

/**
 * Units that replace values of the app's resources (resources.arsc). The file itself is not
 * touched: the calls that read a value (from code through Resources, from layouts and styles
 * through TypedArray) are answered with the unit's value when they ask for that resource.
 */
internal object ResourceHooks {

    private class Entry(val type: String, val name: String, val value: Any)

    /** The units of one load, and the resource ids they stand for once an app's Resources can tell. */
    private class Table(val packageName: String, val entries: List<Entry>) {
        @Volatile private var byId: Map<Int, Entry>? = null
        private var tries = 0

        fun find(resources: Resources, id: Int, type: String): Entry? = find(resources, id)?.takeIf { it.type == type }

        fun find(resources: Resources, id: Int): Entry? {
            // Ids of the system (0x01…) are never the app's.
            if (id ushr 24 == 1 || id == 0) return null
            return (byId ?: resolve(resources))[id]
        }

        @Synchronized
        private fun resolve(resources: Resources): Map<Int, Entry> {
            byId?.let { return it }
            val found = HashMap<Int, Entry>()
            for (entry in entries) {
                val id = runCatching { resources.getIdentifier(entry.name, entry.type, packageName) }.getOrDefault(0)
                if (id != 0) found[id] = entry
            }
            // The first Resources seen may be the system's own, which knows none of the names.
            if (found.isNotEmpty() || ++tries >= MAX_TRIES) {
                byId = found
                Log.i(Shared.TAG, "$packageName: ${found.size} of ${entries.size} resource unit(s) found")
            }
            return found
        }
    }

    private const val MAX_TRIES = 400

    /** The kinds whose value fits the raw form (one TypedValue). */
    private val RAW_TYPES = setOf("string", "bool", "integer", "color", "dimen")

    /** Installs what the resource [units] need; every hook's remover goes to [removers]. */
    fun install(param: PackageParam, packageName: String, units: List<PatchUnit>, removers: MutableList<() -> Unit>) {
        val entries = units.mapNotNull { unit ->
            val value = ResValue.parse(unit.resourceType, unit.returnOverride.value) ?: return@mapNotNull null
            Entry(unit.resourceType, unit.methodName, value)
        }
        if (entries.isEmpty()) return
        val table = Table(packageName, entries)
        val types = entries.map { it.type }.toSet()
        val int = Int::class.javaPrimitiveType!!
        val theme = Resources.Theme::class.java

        fun pixels(resources: Resources, entry: Entry): Float {
            val size = entry.value as ResValue.Dimension
            val unit = when (size.unit) {
                "dp" -> TypedValue.COMPLEX_UNIT_DIP
                "sp" -> TypedValue.COMPLEX_UNIT_SP
                "pt" -> TypedValue.COMPLEX_UNIT_PT
                "in" -> TypedValue.COMPLEX_UNIT_IN
                "mm" -> TypedValue.COMPLEX_UNIT_MM
                else -> TypedValue.COMPLEX_UNIT_PX
            }
            return TypedValue.applyDimension(unit, size.amount, resources.displayMetrics)
        }
        // What each reading call gives back for an entry.
        val asIs: (Resources, Entry) -> Any? = { _, entry -> entry.value }
        val asText: (Resources, Entry) -> Any? = { _, entry -> entry.value.toString() }
        val asColors: (Resources, Entry) -> Any? = { _, entry -> ColorStateList.valueOf(entry.value as Int) }
        val asSize: (Resources, Entry) -> Any? = { resources, entry -> pixels(resources, entry) }
        val asOffset: (Resources, Entry) -> Any? = { resources, entry -> pixels(resources, entry).toInt() }
        val asPixelSize: (Resources, Entry) -> Any? = { resources, entry ->
            val exact = pixels(resources, entry)
            val rounded = (if (exact >= 0) exact + 0.5f else exact - 0.5f).toInt()
            if (rounded != 0) rounded else if (exact == 0f) 0 else if (exact > 0) 1 else -1
        }

        @Suppress("UNCHECKED_CAST")
        fun lines(entry: Entry) = entry.value as List<String>
        val asStrings: (Resources, Entry) -> Any? = { _, entry -> lines(entry).toTypedArray() }
        val asTexts: (Resources, Entry) -> Any? = { _, entry -> lines(entry).map { it as CharSequence }.toTypedArray() }
        // Lines that are not all numbers make this fail, and the app keeps its own array.
        val asNumbers: (Resources, Entry) -> Any? = { _, entry -> lines(entry).map { it.trim().toInt() }.toIntArray() }
        val asImage: (Resources, Entry) -> Any? = { _, entry -> android.graphics.drawable.ColorDrawable(entry.value as Int) }

        /** A size the way resources keep it: 24 bits of number, how far its point is moved, and the unit. */
        fun packed(size: ResValue.Dimension): Int {
            val unit = when (size.unit) {
                "dp" -> TypedValue.COMPLEX_UNIT_DIP
                "sp" -> TypedValue.COMPLEX_UNIT_SP
                "pt" -> TypedValue.COMPLEX_UNIT_PT
                "in" -> TypedValue.COMPLEX_UNIT_IN
                "mm" -> TypedValue.COMPLEX_UNIT_MM
                else -> TypedValue.COMPLEX_UNIT_PX
            }
            // Radix 3 keeps 23 bits of fraction, radix 0 none: the finest one the number fits in.
            for ((radix, shift) in listOf(3 to 23, 2 to 15, 1 to 7, 0 to 0)) {
                val mantissa = Math.round(size.amount.toDouble() * (1L shl shift))
                if (mantissa in -0x800000L..0x7FFFFFL) return (mantissa.toInt() shl 8) or (radix shl 4) or unit
            }
            return unit
        }

        /** Writes the entry over a value the app has just read in its raw form. */
        fun rewrite(entry: Entry, out: TypedValue) {
            when (entry.type) {
                "string" -> {
                    out.type = TypedValue.TYPE_STRING
                    out.string = entry.value as String
                }
                "bool" -> {
                    out.type = TypedValue.TYPE_INT_BOOLEAN
                    out.data = if (entry.value as Boolean) -1 else 0
                }
                "integer" -> {
                    out.type = TypedValue.TYPE_INT_DEC
                    out.data = entry.value as Int
                }
                "color" -> {
                    out.type = TypedValue.TYPE_INT_COLOR_ARGB8
                    out.data = entry.value as Int
                }
                "dimen" -> {
                    out.type = TypedValue.TYPE_DIMENSION
                    out.data = packed(entry.value as ResValue.Dimension)
                }
            }
        }

        /** The calls that hand out the raw value, which libraries read instead of the usual ones. */
        fun hookRaw(owner: Class<*>, name: String, params: Array<Class<*>>) {
            if (types.none { it in RAW_TYPES }) return
            runCatching {
                val method = owner.getDeclaredMethod(name, *params)
                val fromArray = owner == TypedArray::class.java
                with(param) {
                    val handle = method.hook {
                        after {
                            val self = instanceOrNull ?: return@after
                            val asked = args.getOrNull(0) as? Int ?: return@after
                            runCatching {
                                // The value is in the second argument, or is what the call gave back.
                                val out = args.firstOrNull { it is TypedValue } as? TypedValue
                                    ?: result as? TypedValue ?: return@runCatching
                                val resources = if (fromArray) (self as TypedArray).resources else self as Resources
                                val id = if (fromArray) (self as TypedArray).getResourceId(asked, 0) else asked
                                table.find(resources, id)?.let { rewrite(it, out) }
                            }
                        }
                    }
                    synchronized(removers) { removers += { handle.remove() } }
                }
            }.onFailure { Log.w(Shared.TAG, "resources: could not hook ${owner.simpleName}.$name", it) }
        }

        fun hook(owner: Class<*>, name: String, params: Array<Class<*>>, type: String, give: (Resources, Entry) -> Any?) {
            if (type !in types) return
            runCatching {
                val method = owner.getDeclaredMethod(name, *params)
                val fromArray = owner == TypedArray::class.java
                with(param) {
                    val handle = method.hook {
                        before {
                            val self = instanceOrNull ?: return@before
                            val asked = args.getOrNull(0) as? Int ?: return@before
                            runCatching {
                                val resources = if (fromArray) (self as TypedArray).resources else self as Resources
                                // In a TypedArray the argument is a position; the resource behind it is asked for.
                                val id = if (fromArray) (self as TypedArray).getResourceId(asked, 0) else asked
                                table.find(resources, id, type)?.let { result = give(resources, it) }
                            }
                        }
                    }
                    synchronized(removers) { removers += { handle.remove() } }
                }
            }.onFailure { Log.w(Shared.TAG, "resources: could not hook ${owner.simpleName}.$name", it) }
        }

        val res = Resources::class.java
        val array = TypedArray::class.java
        val bool = Boolean::class.javaPrimitiveType!!
        val float = Float::class.javaPrimitiveType!!
        hook(res, "getText", arrayOf(int), "string", asIs)
        hook(res, "getText", arrayOf(int, CharSequence::class.java), "string", asIs)
        hook(res, "getString", arrayOf(int), "string", asText)
        hook(res, "getBoolean", arrayOf(int), "bool", asIs)
        hook(res, "getInteger", arrayOf(int), "integer", asIs)
        hook(res, "getColor", arrayOf(int), "color", asIs)
        hook(res, "getColor", arrayOf(int, theme), "color", asIs)
        hook(res, "getColorStateList", arrayOf(int), "color", asColors)
        hook(res, "getColorStateList", arrayOf(int, theme), "color", asColors)
        hook(res, "getDimension", arrayOf(int), "dimen", asSize)
        hook(res, "getDimensionPixelSize", arrayOf(int), "dimen", asPixelSize)
        hook(res, "getDimensionPixelOffset", arrayOf(int), "dimen", asOffset)
        hook(array, "getText", arrayOf(int), "string", asIs)
        hook(array, "getString", arrayOf(int), "string", asText)
        hook(array, "getBoolean", arrayOf(int, bool), "bool", asIs)
        hook(array, "getInt", arrayOf(int, int), "integer", asIs)
        hook(array, "getInteger", arrayOf(int, int), "integer", asIs)
        hook(array, "getColor", arrayOf(int, int), "color", asIs)
        hook(array, "getColorStateList", arrayOf(int), "color", asColors)
        hook(array, "getDimension", arrayOf(int, float), "dimen", asSize)
        hook(array, "getDimensionPixelSize", arrayOf(int, int), "dimen", asPixelSize)
        hook(array, "getDimensionPixelOffset", arrayOf(int, int), "dimen", asOffset)
        hook(array, "getLayoutDimension", arrayOf(int, int), "dimen", asPixelSize)
        hook(array, "getLayoutDimension", arrayOf(int, String::class.java), "dimen", asPixelSize)
        hook(array, "getTextArray", arrayOf(int), "array", asTexts)
        hook(res, "getStringArray", arrayOf(int), "array", asStrings)
        hook(res, "getTextArray", arrayOf(int), "array", asTexts)
        hook(res, "getIntArray", arrayOf(int), "array", asNumbers)
        hook(res, "getQuantityText", arrayOf(int, int), "plurals", asIs)
        hook(res, "getQuantityString", arrayOf(int, int), "plurals", asIs)
        for (image in listOf("drawable", "mipmap")) {
            hook(res, "getDrawable", arrayOf(int), image, asImage)
            hook(res, "getDrawable", arrayOf(int, theme), image, asImage)
            hook(res, "getDrawableForDensity", arrayOf(int, int), image, asImage)
            hook(res, "getDrawableForDensity", arrayOf(int, int, theme), image, asImage)
            hook(array, "getDrawable", arrayOf(int), image, asImage)
        }
        val raw = TypedValue::class.java
        hookRaw(res, "getValue", arrayOf(int, raw, bool))
        hookRaw(res, "getValueForDensity", arrayOf(int, int, raw, bool))
        hookRaw(array, "getValue", arrayOf(int, raw))
        hookRaw(array, "peekValue", arrayOf(int))
    }
}
