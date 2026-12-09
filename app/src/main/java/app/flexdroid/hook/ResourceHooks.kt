package app.flexdroid.hook

import android.content.res.AssetFileDescriptor
import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.TypedValue
import com.highcapable.yukihookapi.hook.param.PackageParam
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.ResValue
import app.flexdroid.model.Shared
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Units that replace resources of the app (resources.arsc and the files it names). The app's
 * files are not touched: the calls that read a resource (from code through Resources, from
 * layouts and styles through TypedArray) are answered with the unit's value, with the unit's
 * file, or sent to another resource of the app, when they ask for that one.
 */
internal object ResourceHooks {

    private class Entry(val type: String, val name: String, val value: Any, val hits: Hits.Counter) {
        val redirect: ResValue.Redirect? get() = value as? ResValue.Redirect
        val blob: ResValue.Blob? get() = value as? ResValue.Blob
    }

    /** The units of one load, and the resource ids they stand for once an app's Resources can tell. */
    private class Table(val packageName: String, val entries: List<Entry>) {
        @Volatile private var byId: Map<Int, Entry>? = null
        private var tries = 0

        /** [owner] is whatever was asked (Resources, TypedArray, Theme); it is only looked into until the ids are known. */
        fun find(owner: Any, id: Int): Entry? {
            // Ids of the system (0x01…) are never the app's.
            if (id ushr 24 == 1 || id == 0) return null
            // The usual case, on every reading call of the app: one look in a map.
            byId?.let { return it[id] }
            return resolve(resourcesOf(owner) ?: return null)[id]
        }

        /** Tells the ids apart ahead of the first call when the app is already running. */
        fun prepare() {
            runCatching {
                val app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null)
                    as? android.content.Context ?: return
                resolve(app.resources)
            }
        }

        /** The id of the resource a unit points at, or 0 when the app has none by that name. */
        fun target(resources: Resources, redirect: ResValue.Redirect): Int {
            if (redirect.id == 0) {
                redirect.id = ResValue.idOf(redirect.name).takeIf { it != 0 } ?: runCatching { resources.getIdentifier(redirect.name, redirect.type, packageName) }.getOrDefault(0)
            }
            return redirect.id
        }

        @Synchronized
        private fun resolve(resources: Resources): Map<Int, Entry> {
            byId?.let { return it }
            val found = HashMap<Int, Entry>()
            for (entry in entries) {
                // A resource whose name the app stripped is kept by its number.
                val id = ResValue.idOf(entry.name).takeIf { it != 0 }
                    ?: runCatching { resources.getIdentifier(entry.name, entry.type, packageName) }.getOrDefault(0)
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

    /** Stands for a unit's .xml that could not be compiled, so it is not tried at every read. */
    private val BROKEN = Any()

    /** How Android itself reads a compiled XML file that is not inside an APK. */
    private val xmlBlock by lazy {
        Class.forName("android.content.res.XmlBlock").getDeclaredConstructor(ByteArray::class.java).apply { isAccessible = true }
    }
    private val xmlParser by lazy {
        Class.forName("android.content.res.XmlBlock").getDeclaredMethod("newParser").apply { isAccessible = true }
    }

    /** The kinds whose value fits the raw form (one TypedValue). */
    private val RAW_TYPES = setOf("string", "bool", "integer", "color", "dimen")

    /** Set while this code asks a TypedArray which resource is at a position, so the answer is the real one. */
    private val asking = ThreadLocal<Boolean>()

    private val themeResources by lazy {
        runCatching { Resources.Theme::class.java.getMethod("getResources") }.getOrNull()
    }

    private fun resourcesOf(self: Any): Resources? = when (self) {
        is Resources -> self
        is TypedArray -> self.resources
        is Resources.Theme -> runCatching { themeResources?.invoke(self) as? Resources }.getOrNull()
        else -> null
    }

    private fun realId(array: TypedArray, index: Int): Int {
        asking.set(true)
        try {
            return array.getResourceId(index, 0)
        } finally {
            asking.set(false)
        }
    }

    /** The unit's file written where the app can open it by path (fonts and file descriptors need one). */
    private fun onDisk(entry: Entry, blob: ResValue.Blob): File {
        val app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null)
            as android.content.Context
        val file = File(app.cacheDir, "flexdroid_res_${entry.type}_${entry.name.hashCode().toUInt()}_${blob.bytes.size}")
        if (!file.exists() || file.length() != blob.bytes.size.toLong()) file.writeBytes(blob.bytes)
        return file
    }

    /** Installs what the resource [units] need; every hook's remover goes to [removers]. */
    fun install(param: PackageParam, packageName: String, units: List<PatchUnit>, removers: MutableList<() -> Unit>) {
        val entries = units.mapNotNull { unit ->
            val value = ResValue.parse(unit.resourceType, unit.returnOverride.value) ?: return@mapNotNull null
            Entry(unit.resourceType, unit.methodName, value, Hits.counter(unit.signature))
        }
        if (entries.isEmpty()) return
        val table = Table(packageName, entries)
        table.prepare()
        val types = entries.map { it.type }.toSet()
        val redirects = entries.any { it.redirect != null }
        val int = Int::class.javaPrimitiveType!!
        val bool = Boolean::class.javaPrimitiveType!!
        val float = Float::class.javaPrimitiveType!!
        val theme = Resources.Theme::class.java
        val res = Resources::class.java
        val array = TypedArray::class.java
        val raw = TypedValue::class.java

        fun unitOf(size: ResValue.Dimension) = when (size.unit) {
            "dp" -> TypedValue.COMPLEX_UNIT_DIP
            "sp" -> TypedValue.COMPLEX_UNIT_SP
            "pt" -> TypedValue.COMPLEX_UNIT_PT
            "in" -> TypedValue.COMPLEX_UNIT_IN
            "mm" -> TypedValue.COMPLEX_UNIT_MM
            else -> TypedValue.COMPLEX_UNIT_PX
        }
        fun pixels(resources: Resources, entry: Entry): Float {
            val size = entry.value as ResValue.Dimension
            return TypedValue.applyDimension(unitOf(size), size.amount, resources.displayMetrics)
        }
        @Suppress("UNCHECKED_CAST")
        fun lines(entry: Entry) = entry.value as List<String>

        // What each reading call gives back for an entry. One that fails leaves the app's own value.
        val asIs: (Resources, Entry) -> Any? = { _, entry -> entry.value }
        val asText: (Resources, Entry) -> Any? = { _, entry -> entry.value as String }
        val asColors: (Resources, Entry) -> Any? = { _, entry -> ColorStateList.valueOf(entry.value as Int) }
        val asSize: (Resources, Entry) -> Any? = { resources, entry -> pixels(resources, entry) }
        val asOffset: (Resources, Entry) -> Any? = { resources, entry -> pixels(resources, entry).toInt() }
        val asPixelSize: (Resources, Entry) -> Any? = { resources, entry ->
            val exact = pixels(resources, entry)
            val rounded = (if (exact >= 0) exact + 0.5f else exact - 0.5f).toInt()
            if (rounded != 0) rounded else if (exact == 0f) 0 else if (exact > 0) 1 else -1
        }
        val asStrings: (Resources, Entry) -> Any? = { _, entry -> lines(entry).toTypedArray() }
        val asTexts: (Resources, Entry) -> Any? = { _, entry -> lines(entry).map { it as CharSequence }.toTypedArray() }
        val asNumbers: (Resources, Entry) -> Any? = { _, entry -> lines(entry).map { it.trim().toInt() }.toIntArray() }
        /** A reader over the unit's .xml, compiled the first time when it came as written. */
        val asParser: (Resources, Entry) -> Any? = { resources, entry ->
            val blob = entry.blob!!
            if (!blob.isXml) throw IllegalStateException("not an XML file")
            var block = blob.decoded
            if (block == null) {
                block = try {
                    val compiled = if (ResValue.isCompiledXml(blob.bytes)) blob.bytes
                    else AxmlWriter.compile(String(blob.bytes, Charsets.UTF_8), resources, packageName)
                    xmlBlock.newInstance(compiled)
                } catch (e: Throwable) {
                    Log.e(Shared.TAG, "resources: the .xml given for @${entry.type}/${entry.name} cannot be used", e)
                    BROKEN
                }
                blob.decoded = block
            }
            if (block === BROKEN) throw IllegalStateException("broken XML")
            xmlParser.invoke(block)
        }
        val asImage: (Resources, Entry) -> Any? = { resources, entry ->
            val blob = entry.blob
            if (blob == null) ColorDrawable(entry.value as Int) else if (blob.isXml) {
                // A drawable is built anew each time: built ones are not to be shared between views.
                android.graphics.drawable.Drawable.createFromXml(
                    resources, asParser(resources, entry) as org.xmlpull.v1.XmlPullParser, null
                )
            } else {
                val bitmap = blob.decoded as? android.graphics.Bitmap
                    ?: BitmapFactory.decodeByteArray(blob.bytes, 0, blob.bytes.size).also { blob.decoded = it }
                BitmapDrawable(resources, bitmap!!)
            }
        }
        val asFont: (Resources, Entry) -> Any? = { _, entry ->
            val blob = entry.blob!!
            blob.decoded as? Typeface ?: Typeface.createFromFile(onDisk(entry, blob)).also { blob.decoded = it }
        }
        val asStream: (Resources, Entry) -> Any? = { _, entry -> ByteArrayInputStream(entry.blob!!.bytes) }
        val asDescriptor: (Resources, Entry) -> Any? = { _, entry ->
            val file = onDisk(entry, entry.blob!!)
            AssetFileDescriptor(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY), 0, file.length())
        }

        /**
         * Hooks one reading call. A unit that points at another resource makes the call ask for
         * that one; otherwise, when the unit is of one of [kinds], [give] makes the answer.
         * In a TypedArray the argument is a position, so the other resource is read with [through].
         */
        fun hook(
            owner: Class<*>, name: String, params: Array<Class<*>>, kinds: List<String>,
            through: ((Resources, Int) -> Any?)? = null,
            give: ((Resources, Entry) -> Any?)?
        ) {
            if (!redirects && kinds.none { it in types }) return
            runCatching {
                val method = owner.getDeclaredMethod(name, *params)
                val fromArray = owner == array
                with(param) {
                    val handle = method.hook {
                        before {
                            val self = instanceOrNull ?: return@before
                            val asked = args.getOrNull(0) as? Int ?: return@before
                            runCatching {
                                val id = if (fromArray) realId(self as TypedArray, asked) else asked
                                val entry = table.find(self, id) ?: return@runCatching
                                val resources = resourcesOf(self) ?: return@runCatching
                                val redirect = entry.redirect
                                if (redirect != null) {
                                    val other = table.target(resources, redirect)
                                    if (other == 0) return@runCatching
                                    entry.hits.hit()
                                    if (!fromArray) args[0] = other
                                    else if (through != null) result = through(resources, other)
                                } else if (give != null && entry.type in kinds) {
                                    result = give(resources, entry)
                                    entry.hits.hit()
                                }
                            }
                        }
                    }
                    synchronized(removers) { removers += { handle.remove() } }
                }
            }.onFailure { Log.w(Shared.TAG, "resources: could not hook ${owner.simpleName}.$name", it) }
        }

        /** A size the way resources keep it: 24 bits of number, how far its point is moved, and the unit. */
        fun packed(size: ResValue.Dimension): Int {
            // Radix 3 keeps 23 bits of fraction, radix 0 none: the finest one the number fits in.
            for ((radix, shift) in listOf(3 to 23, 2 to 15, 1 to 7, 0 to 0)) {
                val mantissa = Math.round(size.amount.toDouble() * (1L shl shift))
                if (mantissa in -0x800000L..0x7FFFFFL) return (mantissa.toInt() shl 8) or (radix shl 4) or unitOf(size)
            }
            return unitOf(size)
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
            if (!redirects && types.none { it in RAW_TYPES }) return
            runCatching {
                val method = owner.getDeclaredMethod(name, *params)
                val fromArray = owner == array
                with(param) {
                    val handle = method.hook {
                        before {
                            // Sent to another resource: the call reads that one instead.
                            val self = instanceOrNull as? Resources ?: return@before
                            val asked = args.getOrNull(0) as? Int ?: return@before
                            runCatching {
                                val redirect = table.find(self, asked)?.redirect ?: return@runCatching
                                table.target(self, redirect).takeIf { it != 0 }?.let { args[0] = it }
                            }
                        }
                        after {
                            val self = instanceOrNull ?: return@after
                            val asked = args.getOrNull(0) as? Int ?: return@after
                            runCatching {
                                // The value is in one of the arguments, or is what the call gave back.
                                val out = args.firstOrNull { it is TypedValue } as? TypedValue
                                    ?: result as? TypedValue ?: return@runCatching
                                val id = if (fromArray) realId(self as TypedArray, asked) else asked
                                val entry = table.find(self, id) ?: return@runCatching
                                if (entry.redirect == null && entry.type in RAW_TYPES) {
                                    rewrite(entry, out)
                                    entry.hits.hit()
                                }
                            }
                        }
                    }
                    synchronized(removers) { removers += { handle.remove() } }
                }
            }.onFailure { Log.w(Shared.TAG, "resources: could not hook ${owner.simpleName}.$name", it) }
        }

        val string = listOf("string")
        val color = listOf("color")
        val dimen = listOf("dimen")
        val list = listOf("array")
        val plurals = listOf("plurals")
        val image = listOf("drawable", "mipmap")
        val none = emptyList<String>()

        hook(res, "getText", arrayOf(int), string, give = asIs)
        hook(res, "getText", arrayOf(int, CharSequence::class.java), string, give = asIs)
        hook(res, "getString", arrayOf(int), string, give = asText)
        hook(res, "getBoolean", arrayOf(int), listOf("bool"), give = asIs)
        hook(res, "getInteger", arrayOf(int), listOf("integer"), give = asIs)
        hook(res, "getColor", arrayOf(int), color, give = asIs)
        hook(res, "getColor", arrayOf(int, theme), color, give = asIs)
        hook(res, "getColorStateList", arrayOf(int), color, give = asColors)
        hook(res, "getColorStateList", arrayOf(int, theme), color, give = asColors)
        hook(res, "getDimension", arrayOf(int), dimen, give = asSize)
        hook(res, "getDimensionPixelSize", arrayOf(int), dimen, give = asPixelSize)
        hook(res, "getDimensionPixelOffset", arrayOf(int), dimen, give = asOffset)
        hook(res, "getStringArray", arrayOf(int), list, give = asStrings)
        hook(res, "getTextArray", arrayOf(int), list, give = asTexts)
        hook(res, "getIntArray", arrayOf(int), list, give = asNumbers)
        hook(res, "getQuantityText", arrayOf(int, int), plurals, give = asIs)
        hook(res, "getQuantityString", arrayOf(int, int), plurals, give = asIs)
        hook(res, "getDrawable", arrayOf(int), image, give = asImage)
        hook(res, "getDrawable", arrayOf(int, theme), image, give = asImage)
        hook(res, "getDrawableForDensity", arrayOf(int, int), image, give = asImage)
        hook(res, "getDrawableForDensity", arrayOf(int, int, theme), image, give = asImage)
        hook(res, "getFont", arrayOf(int), listOf("font"), give = asFont)
        hook(res, "openRawResource", arrayOf(int), listOf("raw"), give = asStream)
        hook(res, "openRawResource", arrayOf(int, raw), listOf("raw"), give = asStream)
        hook(res, "openRawResourceFd", arrayOf(int), listOf("raw"), give = asDescriptor)
        // Read whole, these can only be sent to another resource of the same kind.
        // Or, with a .xml chosen for the unit, read from that file.
        hook(res, "getLayout", arrayOf(int), listOf("layout", "menu"), give = asParser)
        hook(res, "getXml", arrayOf(int), ResValue.XML_FILES + image, give = asParser)
        hook(res, "getAnimation", arrayOf(int), listOf("anim", "animator"), give = asParser)
        hook(res, "obtainTypedArray", arrayOf(int), none, give = null)
        hook(theme, "applyStyle", arrayOf(int, bool), none, give = null)
        hook(theme, "obtainStyledAttributes", arrayOf(int, IntArray::class.java), none, give = null)

        hook(array, "getText", arrayOf(int), string, { r, id -> r.getText(id) }, asIs)
        hook(array, "getString", arrayOf(int), string, { r, id -> r.getString(id) }, asText)
        hook(array, "getBoolean", arrayOf(int, bool), listOf("bool"), { r, id -> r.getBoolean(id) }, asIs)
        hook(array, "getInt", arrayOf(int, int), listOf("integer"), { r, id -> r.getInteger(id) }, asIs)
        hook(array, "getInteger", arrayOf(int, int), listOf("integer"), { r, id -> r.getInteger(id) }, asIs)
        hook(array, "getColor", arrayOf(int, int), color, { r, id -> r.getColor(id, null) }, asIs)
        hook(array, "getColorStateList", arrayOf(int), color, { r, id -> r.getColorStateList(id, null) }, asColors)
        hook(array, "getDimension", arrayOf(int, float), dimen, { r, id -> r.getDimension(id) }, asSize)
        hook(array, "getDimensionPixelSize", arrayOf(int, int), dimen, { r, id -> r.getDimensionPixelSize(id) }, asPixelSize)
        hook(array, "getDimensionPixelOffset", arrayOf(int, int), dimen, { r, id -> r.getDimensionPixelOffset(id) }, asOffset)
        hook(array, "getLayoutDimension", arrayOf(int, int), dimen, { r, id -> r.getDimensionPixelSize(id) }, asPixelSize)
        hook(array, "getLayoutDimension", arrayOf(int, String::class.java), dimen, { r, id -> r.getDimensionPixelSize(id) }, asPixelSize)
        hook(array, "getTextArray", arrayOf(int), list, { r, id -> r.getTextArray(id) }, asTexts)
        hook(array, "getDrawable", arrayOf(int), image, { r, id -> r.getDrawable(id, null) }, asImage)
        hook(array, "getFont", arrayOf(int), listOf("font"), { r, id -> r.getFont(id) }, asFont)

        hookRaw(res, "getValue", arrayOf(int, raw, bool))
        hookRaw(res, "getValueForDensity", arrayOf(int, int, raw, bool))
        hookRaw(array, "getValue", arrayOf(int, raw))
        hookRaw(array, "peekValue", arrayOf(int))

        // A layout or a style named inside another file (an <include>, a theme) is asked for by
        // its id: the id of the resource the unit points at is given instead.
        if (redirects) runCatching {
            val method = array.getDeclaredMethod("getResourceId", int, int)
            with(param) {
                val handle = method.hook {
                    after {
                        if (asking.get() == true) return@after
                        val self = instanceOrNull as? TypedArray ?: return@after
                        val id = result as? Int ?: return@after
                        runCatching {
                            val redirect = table.find(self.resources, id)?.redirect ?: return@runCatching
                            table.target(self.resources, redirect).takeIf { it != 0 }?.let { result = it }
                        }
                    }
                }
                synchronized(removers) { removers += { handle.remove() } }
            }
        }.onFailure { Log.w(Shared.TAG, "resources: could not hook TypedArray.getResourceId", it) }
    }
}
