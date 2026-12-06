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

        fun find(resources: Resources, id: Int, type: String): Entry? {
            // Ids of the system (0x01…) are never the app's.
            if (id ushr 24 == 1 || id == 0) return null
            val known = byId ?: resolve(resources)
            return known[id]?.takeIf { it.type == type }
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
    }
}
