package app.flexdroid.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * How a return value or an argument is overridden.
 * - [VALUE]: the typed text, parsed for the slot's type
 * - [ARG]: one of the method's arguments; the value is its index
 * - [SELF]: the object the method was called on
 * - [EMPTY]: a new empty list, set, map or array
 * - [ENUM]: an enum constant, given by name or by position
 * - [TYPED]: for a slot that takes any object, a value of a chosen kind, kept as `kind:text`
 *   (see [Types.typed]): a string, a number, a colour or a date
 */
enum class Mode { KEEP, VALUE, NULL, ARG, SELF, EMPTY, ENUM, TYPED }

/**
 * An override for one slot (the return value or one argument).
 * [value] is the text typed by the user; it is parsed with [Types.parse] for the slot's type.
 */
data class Override(val mode: Mode = Mode.KEEP, val value: String = "") {

    fun toJson(): JSONObject = JSONObject().put("mode", mode.name).put("value", value)

    companion object {
        val KEEP = Override()

        fun fromJson(json: JSONObject?): Override {
            if (json == null) return KEEP
            val mode = runCatching { Mode.valueOf(json.optString("mode")) }.getOrDefault(Mode.KEEP)
            return Override(mode, json.optString("value"))
        }
    }
}

/**
 * A unit is one method (or constructor) of the target app plus what to change in it.
 * Types are stored as dex descriptors, e.g. `I`, `Ljava/lang/String;`, `[B`.
 *
 * For the return slot, [Mode.NULL] means "return null" for object types and
 * "do not run the method" for `void` methods.
 */
data class PatchUnit(
    val className: String,
    val methodName: String,
    val paramTypes: List<String>,
    val returnType: String,
    val isStatic: Boolean,
    val returnOverride: Override = Override.KEEP,
    val argOverrides: Map<Int, Override> = emptyMap(),
    /** Optional Java-like code that runs before the method; see ScriptEngine. */
    val script: String = "",
    /**
     * When set, the unit only acts on objects of this class (or a subclass of it).
     * Used for methods inherited from a superclass that many classes share.
     */
    val onlyClass: String = "",
    /** Writes every call (object class and arguments) to the log. */
    val logCalls: Boolean = false,
    /** A unit can be switched off without being removed from the patch. */
    val enabled: Boolean = true,
    /**
     * Texts the method's code used when the unit was made. They do not change what the unit
     * does; they are how the method is found again after an update renamed it.
     */
    val hints: List<String> = emptyList(),
    /** A title the user gave the unit; empty shows the method instead. */
    val name: String = ""
) {
    val isConstructor: Boolean get() = methodName == "<init>"

    /**
     * A unit can also point at a function of one of the app's native libraries. It is then kept
     * as class `lib:<file name>`, method = the function's symbol, and a whole number to return.
     */
    val isNative: Boolean get() = className.startsWith(NATIVE_PREFIX)
    val nativeLibrary: String get() = className.removePrefix(NATIVE_PREFIX)

    /**
     * A unit can also replace a value of the app's resources (resources.arsc). It is then kept as
     * class `res:<type>` (string, bool, integer, color, dimen), method = the resource's name, and
     * the new value as the return override.
     */
    val isResource: Boolean get() = className.startsWith(RESOURCE_PREFIX)
    val resourceType: String get() = className.removePrefix(RESOURCE_PREFIX)

    /** True for a unit that points at a method of the app's code, the usual kind. */
    val isCode: Boolean get() = !isNative && !isResource

    /** The number a native unit returns: decimal, 0x hex, true or false. Null when it is none of these. */
    val nativeValue: Long? get() = number(returnOverride.value)

    /** The arguments a native unit replaces (position to number); texts that are no number are left out. */
    val nativeArgs: Map<Int, Long>
        get() = argOverrides.filter { it.key in 0 until NATIVE_ARGS && it.value.mode == Mode.VALUE }
            .mapNotNull { (index, override) -> number(override.value)?.let { index to it } }.toMap()

    /** Identity of the method this unit points to, ignoring the overrides. */
    val signature: String
        get() = className + "->" + methodName + paramTypes.joinToString("", "(", ")") + returnType

    val hasEffect: Boolean
        get() = returnOverride.mode != Mode.KEEP || script.isNotBlank() || logCalls ||
            argOverrides.values.any { it.mode != Mode.KEEP }

    fun toJson(): JSONObject {
        val args = JSONObject()
        argOverrides.forEach { (index, override) ->
            if (override.mode != Mode.KEEP) args.put(index.toString(), override.toJson())
        }
        return JSONObject()
            .put("class", className)
            .put("method", methodName)
            .put("params", JSONArray(paramTypes))
            .put("return", returnType)
            .put("static", isStatic)
            .put("returnOverride", returnOverride.toJson())
            .put("argOverrides", args)
            .put("script", script)
            .put("onlyClass", onlyClass)
            .put("log", logCalls)
            .put("enabled", enabled)
            .put("hints", JSONArray(hints))
            .put("name", name)
    }

    companion object {
        /** How many texts are kept to find the method again. */
        const val MAX_HINTS = 8
        const val NATIVE_PREFIX = "lib:"
        const val RESOURCE_PREFIX = "res:"

        fun resource(type: String, name: String, value: String) = PatchUnit(
            className = RESOURCE_PREFIX + type, methodName = name, paramTypes = emptyList(),
            returnType = "Ljava/lang/Object;", isStatic = true, returnOverride = Override(Mode.VALUE, value)
        )

        /** How many leading arguments of a native function can be replaced. */
        const val NATIVE_ARGS = 8

        /** A whole number as typed: decimal, 0x hex, true or false. Null when it is none of these. */
        fun number(typed: String): Long? {
            val text = typed.trim().lowercase()
            return when {
                text == "true" -> 1L
                text == "false" -> 0L
                text.startsWith("0x") -> text.drop(2).toLongOrNull(16)
                text.startsWith("-0x") -> text.drop(3).toLongOrNull(16)?.let { -it }
                else -> text.toLongOrNull()
            }
        }

        fun native(library: String, symbol: String, value: String) = PatchUnit(
            className = NATIVE_PREFIX + library, methodName = symbol, paramTypes = emptyList(),
            returnType = "J", isStatic = true, returnOverride = Override(Mode.VALUE, value)
        )

        fun fromJson(json: JSONObject): PatchUnit {
            val params = json.optJSONArray("params") ?: JSONArray()
            val args = json.optJSONObject("argOverrides") ?: JSONObject()
            val argOverrides = HashMap<Int, Override>()
            for (key in args.keys()) {
                val index = key.toIntOrNull() ?: continue
                argOverrides[index] = Override.fromJson(args.optJSONObject(key))
            }
            return PatchUnit(
                className = json.getString("class"),
                methodName = json.getString("method"),
                paramTypes = List(params.length()) { params.getString(it) },
                returnType = json.optString("return", "V"),
                isStatic = json.optBoolean("static"),
                returnOverride = Override.fromJson(json.optJSONObject("returnOverride")),
                argOverrides = argOverrides,
                script = json.optString("script"),
                onlyClass = json.optString("onlyClass"),
                logCalls = json.optBoolean("log"),
                enabled = json.optBoolean("enabled", true),
                hints = (json.optJSONArray("hints") ?: JSONArray()).let { array ->
                    List(array.length()) { array.optString(it) }
                },
                name = json.optString("name").take(120)
            )
        }
    }
}

/** A patch groups units for one target app and can be switched on and off. */
data class Patch(
    val id: String,
    val name: String,
    val packageName: String,
    val enabled: Boolean = true,
    val units: List<PatchUnit> = emptyList(),
    /** Index of the card colour chosen by the user, or -1 to pick one from the id. */
    val color: Int = -1,
    val description: String = "",
    val author: String = "",
    /** Id of this patch in the shared library once its owner published it; empty otherwise. */
    val cloudId: String = "",
    /** For a patch downloaded from the library: its id there and the date of the copy taken. */
    val sourceId: String = "",
    val sourceStamp: Long = 0,
    /**
     * Set by whoever made the patch when its changes only show after the target app is
     * started again, e.g. values the app reads once when it opens. Switching such a patch
     * restarts the app.
     */
    val needsRestart: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("package", packageName)
        .put("enabled", enabled)
        .put("color", color)
        .put("description", description)
        .put("author", author)
        .put("cloudId", cloudId)
        .put("sourceId", sourceId)
        .put("sourceStamp", sourceStamp)
        .put("needsRestart", needsRestart)
        .put("units", JSONArray(units.map { it.toJson() }))

    companion object {
        fun fromJson(json: JSONObject): Patch {
            val units = json.optJSONArray("units") ?: JSONArray()
            val parsed = ArrayList<PatchUnit>()
            for (i in 0 until units.length()) {
                runCatching { PatchUnit.fromJson(units.getJSONObject(i)) }.onSuccess { parsed += it }
            }
            return Patch(
                id = json.getString("id"),
                name = json.optString("name"),
                packageName = json.getString("package"),
                enabled = json.optBoolean("enabled", true),
                units = parsed,
                color = json.optInt("color", -1),
                description = json.optString("description"),
                author = json.optString("author"),
                cloudId = json.optString("cloudId"),
                sourceId = json.optString("sourceId"),
                sourceStamp = json.optLong("sourceStamp"),
                needsRestart = json.optBoolean("needsRestart")
            )
        }

        /** A copy of a patch received as text, with a new id so it never replaces another one. */
        fun importFromJson(text: String, newId: String): Patch? = runCatching {
            fromJson(JSONObject(text.trim())).copy(id = newId, cloudId = "", sourceId = "", sourceStamp = 0)
        }.getOrNull()

        fun listToJson(patches: List<Patch>): String =
            JSONArray(patches.map { it.toJson() }).toString()

        fun listFromJson(text: String?): List<Patch> {
            if (text.isNullOrBlank()) return emptyList()
            val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            val result = ArrayList<Patch>()
            for (i in 0 until array.length()) {
                runCatching { fromJson(array.getJSONObject(i)) }.onSuccess { result += it }
            }
            return result
        }
    }
}

/** Names shared by the app and by the code that runs inside hooked apps. */
object Shared {
    const val PREFS_NAME = "flexdroid_patches"
    const val KEY_PATCHES = "patches"

    /**
     * The patches go to the framework cut in parts, because it takes no more than about a
     * megabyte at a time and a patch may carry files. KEY_META says how to put them together:
     * `stamp|number of parts|length of the whole`. It is written last.
     */
    const val KEY_META = "patches_meta"
    const val KEY_PART = "patches_part_"
    const val PART_CHARS = 100_000
    const val TAG = "FlexDroid"

    /** FlexDroid's own package: patches for it are never applied nor listed. */
    const val SELF = "app.flexdroid"

    /** Package name that stands for the Android system itself (system_server). */
    const val SYSTEM = "android"
}
