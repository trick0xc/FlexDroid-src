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
class AiTools(private val index: DexIndex) {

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
        if (returnOverride.mode == Mode.KEEP && argOverrides.isEmpty()) {
            return "Say what to change: return_value, arg_values, or both."
        }
        val unit = PatchUnit(
            className = className, methodName = method.name, paramTypes = method.paramTypes,
            returnType = method.returnType, isStatic = method.isStatic,
            returnOverride = returnOverride, argOverrides = argOverrides,
            hints = method.strings.take(PatchUnit.MAX_HINTS)
        )
        proposals += Proposal(unit, args.optString("reason"))
        return "Shown to the user as a proposal. Only the user can add it to the patch."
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
                        .put("reason", text("One sentence for the user: what this unit does")),
                    "class", "method", "reason"
                )
            )

        /** What the model is told before the conversation starts. */
        fun instructions(appLabel: String, packageName: String, patchName: String): String =
            "You are the assistant inside FlexDroid, an Android app (root + LSPosed) that changes how other apps " +
                "behave by overriding what their methods return or receive, like Flex on iOS. A patch is a list of " +
                "units; a unit is one method plus a return value and/or argument values to force.\n" +
                "The user is editing the patch \"$patchName\" for $appLabel ($packageName). You can search that " +
                "app's classes and methods with the tools. Many apps are obfuscated: when names are meaningless, " +
                "search by the texts the code uses and read the class before concluding anything.\n" +
                "Look before you answer: never invent a class or a method. When you find a method that does what " +
                "the user wants, call propose_unit; the user decides whether it goes into the patch. Say plainly " +
                "when you could not find something. Keep answers short and reply in the user's language."
    }
}
