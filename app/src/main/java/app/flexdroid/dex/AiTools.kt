package app.flexdroid.dex

import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Types
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the assistant can do with the processed classes of the app a patch is for: look for
 * classes and methods, read what a class has, and propose a unit. It never changes a patch by
 * itself: a proposal is shown to the user, who adds it or not.
 */
class AiTools(
    private val index: DexIndex,
    private val context: android.content.Context,
    private val packageName: String,
    /** The units the patch has now, for the model to see what is already there. */
    private val currentUnits: () -> List<PatchUnit>
) {

    /** A unit the assistant thinks should be in the patch, and why. */
    class Proposal(val unit: PatchUnit, val reason: String)

    /** Filled as the assistant proposes units; the screen shows them. */
    val proposals = ArrayList<Proposal>()

    /** Runs one tool and gives its answer as text for the model. Mistakes come back as text too. */
    fun run(name: String, arguments: String): String = runCatching {
        val args = if (arguments.isBlank()) JSONObject() else JSONObject(arguments)
        when (name) {
            "search_classes" -> searchClasses(args.optString("query"), args.optInt("limit", 40))
            "search_methods" -> searchMethods(args.optString("query"), args.optString("returns"), args.optInt("limit", 40))
            "list_methods" -> listMethods(args.optString("class"))
            "propose_unit" -> propose(args)
            "search_resources" -> searchResources(args.optString("query"), args.optString("type"), args.optInt("limit", 40))
            "propose_resource" -> proposeResource(args)
            "list_native_libraries" -> nativeLibraries()
            "search_native_functions" -> nativeFunctions(args.optString("library"), args.optString("query"), args.optInt("limit", 60))
            "propose_native" -> proposeNative(args)
            "get_patch" -> patchNow()
            else -> "Unknown tool: $name"
        }
    }.getOrElse { "Error: ${it.message}" }

    private fun searchClasses(query: String, limit: Int): String {
        if (query.isBlank()) return "Give a query."
        val found = index.classNames.asSequence().filter { it.contains(query, true) }.take(limit.coerceIn(1, MAX)).toList()
        return if (found.isEmpty()) "No class has \"$query\" in its name." else found.joinToString("\n")
    }

    private fun searchMethods(query: String, returns: String, limit: Int): String {
        if (query.isBlank() && returns.isBlank()) return "Give a query."
        val wanted: ((String) -> Boolean)? =
            if (returns.isBlank()) null else { type -> Types.readable(type).substringAfterLast('.').equals(returns.trim(), true) }
        val hits = index.searchMethods(query, limit.coerceIn(1, MAX), wanted) { true }
        if (hits.isEmpty()) return "No method has \"$query\" in its name or in the texts its code uses."
        return hits.joinToString("\n") { hit ->
            hit.className + " :: " + describe(hit.method) +
                (hit.matched?.let { "   // uses the text \"${it.take(80)}\"" } ?: "")
        }
    }

    private fun listMethods(className: String): String {
        val info = index.classInfo(className) ?: return "The app has no class named $className."
        val lines = info.methods.take(MAX_METHODS).map { method ->
            describe(method) + if (method.strings.isEmpty()) "" else
                "   // texts: " + method.strings.take(4).joinToString(", ") { "\"" + it.take(50) + "\"" }
        }
        return "class $className extends ${info.superclass ?: "?"}\n" + lines.joinToString("\n") +
            if (info.methods.size > MAX_METHODS) "\n… and ${info.methods.size - MAX_METHODS} more" else ""
    }

    private fun describe(method: MethodInfo): String =
        (if (method.isStatic) "static " else "") + Types.readable(method.returnType) + " " + method.name +
            method.paramTypes.joinToString(", ", "(", ")") { Types.readable(it) }

    private fun propose(args: JSONObject): String {
        val className = args.optString("class")
        val methodName = args.optString("method")
        val candidates = index.methodsOf(className).filter { it.name == methodName }
        if (candidates.isEmpty()) return "Class $className has no method $methodName. Use list_methods to see what it has."
        val params = args.optJSONArray("params")
        val method = when {
            candidates.size == 1 -> candidates[0]
            params == null -> return overloads(candidates)
            else -> {
                val asked = (0 until params.length()).map { params.optString(it).substringAfterLast('.') }
                candidates.firstOrNull { c -> c.paramTypes.map { Types.readable(it).substringAfterLast('.') } == asked }
                    ?: return overloads(candidates)
            }
        }

        fun override(type: String, text: String, isReturn: Boolean): Override? {
            val made = if (text.trim().equals("null", true)) Override(Mode.NULL) else Override(Mode.VALUE, text)
            return made.takeIf { Types.isValid(type, it, isReturn) }
        }
        var returnOverride = Override.KEEP
        if (args.has("return_value") && !args.isNull("return_value")) {
            val text = args.get("return_value").toString()
            returnOverride = override(method.returnType, text, true)
                ?: return "\"$text\" is not a value for the return type ${Types.readable(method.returnType)}."
        }
        val argOverrides = HashMap<Int, Override>()
        args.optJSONObject("arg_values")?.let { values ->
            for (key in values.keys()) {
                val position = key.toIntOrNull()?.minus(1)
                if (position == null || position !in method.paramTypes.indices) {
                    return "Argument \"$key\" does not exist: the method has ${method.paramTypes.size} argument(s), counted from 1."
                }
                val text = values.get(key).toString()
                argOverrides[position] = override(method.paramTypes[position], text, false)
                    ?: return "\"$text\" is not a value for argument $key (${Types.readable(method.paramTypes[position])})."
            }
        }
        val script = args.optString("script").trim()
        val logCalls = args.optBoolean("log_calls", false)
        if (returnOverride.mode == Mode.KEEP && argOverrides.isEmpty() && script.isEmpty() && !logCalls) {
            return "Say what to change: return_value, arg_values, script or log_calls."
        }
        val unit = PatchUnit(
            className = className, methodName = method.name, paramTypes = method.paramTypes,
            returnType = method.returnType, isStatic = method.isStatic,
            returnOverride = returnOverride, argOverrides = argOverrides, script = script, logCalls = logCalls,
            hints = method.strings.take(PatchUnit.MAX_HINTS)
        )
        proposals += Proposal(unit, args.optString("reason"))
        return "Shown to the user as a proposal. Only the user can add it to the patch."
    }

    private fun searchResources(query: String, type: String, limit: Int): String {
        val all = ResTable.of(context, packageName)
        val found = all.asSequence().filter { item ->
            (type.isBlank() || item.type == type.trim()) &&
                (query.isBlank() || item.name.contains(query, true) || item.value.contains(query, true))
        }.take(limit.coerceIn(1, MAX)).toList()
        if (found.isEmpty()) return "No resource matches. Kinds: " + app.flexdroid.model.ResValue.TYPES.joinToString(", ")
        return found.joinToString("\n") { "@${it.type}/${it.name} = ${it.value.replace("\n", "\\n").take(120)}" }
    }

    private fun proposeResource(args: JSONObject): String {
        val type = args.optString("type")
        val name = args.optString("name")
        val value = args.optString("value")
        if (ResTable.of(context, packageName).none { it.type == type && it.name == name }) {
            return "The app has no resource @$type/$name. Use search_resources and copy the name exactly."
        }
        if (app.flexdroid.model.ResValue.parse(type, value) == null || value.startsWith(app.flexdroid.model.ResValue.FILE_PREFIX)) {
            return "\"$value\" is not a value for a $type. bool: true/false; integer: a number; color: #RRGGBB; dimen: 16dp; " +
                "string/plurals: text; array: one item per line; drawable/mipmap: a colour; any kind: @$type/other_name."
        }
        proposals += Proposal(PatchUnit.resource(type, name, value), args.optString("reason"))
        return "Shown to the user as a proposal. Only the user can add it to the patch."
    }

    private fun nativeLibraries(): String {
        val found = NativeLibs.list(context, packageName)
        return if (found.isEmpty()) "This app has no native libraries." else found.joinToString("\n") { "${it.name} (${it.abi}, ${it.size / 1024} KB)" }
    }

    private fun library(name: String) = NativeLibs.list(context, packageName).firstOrNull { it.name == name }

    private fun nativeFunctions(libraryName: String, query: String, limit: Int): String {
        val library = library(libraryName) ?: return "The app has no library named $libraryName. Use list_native_libraries."
        val found = NativeLibs.functions(context, library).asSequence().filter { query.isBlank() || it.contains(query, true) }
            .take(limit.coerceIn(1, 200)).toList()
        return if (found.isEmpty()) "No exported function matches." else found.joinToString("\n")
    }

    private fun proposeNative(args: JSONObject): String {
        val libraryName = args.optString("library")
        val function = args.optString("function")
        val library = library(libraryName) ?: return "The app has no library named $libraryName."
        if (function !in NativeLibs.functions(context, library)) return "$libraryName exports no function named $function."
        var unit = PatchUnit.native(libraryName, function, "")
        var returnOverride = Override.KEEP
        if (args.has("return_value") && !args.isNull("return_value")) {
            val text = args.get("return_value").toString()
            if (PatchUnit.number(text) == null) return "A native function returns a whole number: decimal, 0x hex, true or false."
            returnOverride = Override(Mode.VALUE, text)
        }
        val argOverrides = HashMap<Int, Override>()
        args.optJSONObject("arg_values")?.let { values ->
            for (key in values.keys()) {
                val position = key.toIntOrNull()?.minus(1)
                val text = values.get(key).toString()
                if (position == null || position !in 0 until PatchUnit.NATIVE_ARGS || PatchUnit.number(text) == null) {
                    return "Arguments 1 to ${PatchUnit.NATIVE_ARGS} take whole numbers."
                }
                argOverrides[position] = Override(Mode.VALUE, text)
            }
        }
        if (returnOverride.mode == Mode.KEEP && argOverrides.isEmpty()) return "Say what to change: return_value, arg_values, or both."
        unit = unit.copy(returnOverride = returnOverride, argOverrides = argOverrides)
        proposals += Proposal(unit, args.optString("reason"))
        return "Shown to the user as a proposal. Only the user can add it to the patch."
    }

    private fun patchNow(): String {
        val units = currentUnits()
        if (units.isEmpty()) return "The patch has no units yet."
        return units.joinToString("\n") { unit ->
            val what = when {
                unit.isResource -> "@${unit.resourceType}/${unit.methodName} = ${unit.returnOverride.value.take(60)}"
                unit.isNative -> "native ${unit.nativeLibrary} :: ${unit.methodName}"
                else -> unit.className + " :: " + unit.methodName + unit.paramTypes.joinToString(", ", "(", ")") { Types.readable(it) } +
                    (if (unit.returnOverride.mode != Mode.KEEP) " returns " + unit.returnOverride.value.ifEmpty { unit.returnOverride.mode.name } else "") +
                    (if (unit.script.isNotBlank()) " [script]" else "")
            }
            (if (unit.enabled) "on  " else "off ") + what
        }
    }

    private fun overloads(candidates: List<MethodInfo>): String =
        "There is more than one method with that name; give \"params\" exactly as one of these:\n" +
            candidates.joinToString("\n") { describe(it) }

    companion object {
        private const val MAX = 60
        private const val MAX_METHODS = 150

        private fun tool(name: String, description: String, properties: JSONObject, vararg required: String) =
            JSONObject().put("type", "function").put(
                "function",
                JSONObject().put("name", name).put("description", description).put(
                    "parameters",
                    JSONObject().put("type", "object").put("properties", properties).put("required", JSONArray(required.toList()))
                )
            )

        private fun text(description: String) = JSONObject().put("type", "string").put("description", description)

        /** The tools as the chat interface wants them described. */
        fun definitions(): JSONArray = JSONArray()
            .put(
                tool(
                    "search_classes", "Lists classes of the app whose full name contains the query.",
                    JSONObject().put("query", text("Part of a class name")).put("limit", JSONObject().put("type", "integer")),
                    "query"
                )
            )
            .put(
                tool(
                    "search_methods",
                    "Finds methods whose name contains the query, or whose code uses a text that contains it " +
                        "(useful in obfuscated apps, where names mean nothing). Can keep only one return type.",
                    JSONObject().put("query", text("Part of a method name, or of a text the code uses"))
                        .put("returns", text("Optional return type, e.g. boolean, int, String, void"))
                        .put("limit", JSONObject().put("type", "integer")),
                    "query"
                )
            )
            .put(
                tool(
                    "list_methods", "Lists the methods of one class, with the texts each one uses.",
                    JSONObject().put("class", text("Full class name, e.g. com.app.User")), "class"
                )
            )
            .put(
                tool(
                    "propose_unit",
                    "Proposes a unit for the patch: a method and what to change in it. The user sees it and decides.",
                    JSONObject().put("class", text("Full class name")).put("method", text("Method name; <init> for a constructor"))
                        .put(
                            "params",
                            JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))
                                .put("description", "Parameter types, only needed when the name has overloads")
                        )
                        .put("return_value", text("Value the method returns instead of running, e.g. true, 0, \"text\", null"))
                        .put(
                            "arg_values",
                            JSONObject().put("type", "object")
                                .put("description", "Values for arguments, by position counted from 1, e.g. {\"1\": \"true\"}")
                        )
                        .put(
                            "script",
                            text(
                                "Only when a fixed value is not enough: the body of a Java-like method (BeanShell) that runs " +
                                    "before the original. It sees args, arg0, arg1…, self (null if static) and " +
                                    "hook.callOriginal(), hook.log(x), hook.findClass(\"name\"). A return ends the method " +
                                    "with that value; without one the original runs. Classes cannot be declared."
                            )
                        )
                        .put("log_calls", JSONObject().put("type", "boolean").put("description", "Write every call and its arguments to FlexDroid's log"))
                        .put("reason", text("One sentence for the user: what this unit does")),
                    "class", "method", "reason"
                )
            )
            .put(
                tool(
                    "search_resources",
                    "Searches the app's resources (resources.arsc) by name or present value. Kinds: string, plurals, array, " +
                        "bool, integer, color, dimen, drawable, mipmap, raw, font, layout, menu, anim, animator, xml, style.",
                    JSONObject().put("query", text("Part of a name or of a value")).put("type", text("Optional kind"))
                        .put("limit", JSONObject().put("type", "integer")),
                    "query"
                )
            )
            .put(
                tool(
                    "propose_resource", "Proposes a unit that gives a resource another value while the app runs.",
                    JSONObject().put("type", text("The resource's kind")).put("name", text("Its name exactly as search_resources shows it"))
                        .put("value", text("The new value, or @kind/name to use another resource of the app in its place"))
                        .put("reason", text("One sentence for the user")),
                    "type", "name", "value", "reason"
                )
            )
            .put(tool("list_native_libraries", "Lists the native libraries (.so) inside the app.", JSONObject()))
            .put(
                tool(
                    "search_native_functions", "Lists functions a native library exports, optionally filtered.",
                    JSONObject().put("library", text("File name, e.g. libfoo.so")).put("query", text("Part of a function name"))
                        .put("limit", JSONObject().put("type", "integer")),
                    "library"
                )
            )
            .put(
                tool(
                    "propose_native", "Proposes a unit that forces what a native function returns and/or its first arguments (whole numbers).",
                    JSONObject().put("library", text("File name")).put("function", text("Exported function name"))
                        .put("return_value", text("Whole number, 0x hex, true or false"))
                        .put("arg_values", JSONObject().put("type", "object").put("description", "By position from 1, whole numbers"))
                        .put("reason", text("One sentence for the user")),
                    "library", "function", "reason"
                )
            )
            .put(tool("get_patch", "Shows the units the patch has now.", JSONObject()))

        /** What the model is told before the conversation starts. */
        fun instructions(appLabel: String, packageName: String, patchName: String): String =
            "You are the assistant inside FlexDroid, an Android app (root + LSPosed) that changes how other apps " +
                "behave by overriding what their methods return or receive, like Flex on iOS. A patch is a list of " +
                "units; a unit is one method plus a return value and/or argument values to force. A unit can also " +
                "run a short script, replace a value of the app's resources (texts, colours, sizes, flags…) or force " +
                "what a function of a native library returns.\n" +
                "The user may send pictures, usually screenshots of the app: read the texts and the screen in " +
                "them and use those to search (texts in search_resources, screen and button names in the classes).\n" +
                "The user is editing the patch \"$patchName\" for $appLabel ($packageName). You can search that " +
                "app's classes and methods with the tools. Many apps are obfuscated: when names are meaningless, " +
                "search by the texts the code uses and read the class before concluding anything.\n" +
                "Look before you answer: never invent a class or a method. When you find a method that does what " +
                "the user wants, call propose_unit (propose_resource or propose_native for the other kinds); the user decides whether it goes into the patch. Say plainly " +
                "when you could not find something. Keep answers short and reply in the user's language."
    }
}
