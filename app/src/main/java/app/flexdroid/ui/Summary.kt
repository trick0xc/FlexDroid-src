package app.flexdroid.ui

import android.content.Context
import app.flexdroid.R
import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Types

/** Text shown for a unit in lists. */
object Summary {

    /** The unit's method in the style of [signature]. */
    fun title(unit: PatchUnit): String =
        signature(unit.isStatic, unit.returnType, unit.methodName, unit.paramTypes)

    /**
     * `-(boolean) isEnabled(int, String)`. As in Objective-C, `+` marks a static
     * method and `-` an instance method.
     */
    fun signature(isStatic: Boolean, returnType: String, name: String, paramTypes: List<String>): String =
        (if (isStatic) "+" else "-") + "(" + Types.short(returnType) + ") " + name + params(paramTypes)

    fun params(paramTypes: List<String>): String =
        paramTypes.joinToString(", ", "(", ")") { Types.short(it) }

    /** What the unit changes, e.g. `retorno = true; arg 0 = 5`. */
    fun changes(context: Context, unit: PatchUnit): String {
        val parts = ArrayList<String>()
        val ret = unit.returnOverride
        if (ret.mode != Mode.KEEP && !unit.isConstructor) {
            parts += if (unit.returnType == "V") {
                context.getString(R.string.summary_skip)
            } else {
                context.getString(R.string.summary_return, value(ret))
            }
        }
        unit.argOverrides.toSortedMap().forEach { (index, override) ->
            if (override.mode != Mode.KEEP) {
                parts += context.getString(R.string.summary_arg, index, value(override))
            }
        }
        if (unit.logCalls) parts += context.getString(R.string.summary_log)
        if (unit.script.isNotBlank()) parts += context.getString(R.string.summary_script)
        if (unit.onlyClass.isNotBlank() && !unit.isStatic && parts.isNotEmpty()) {
            parts += context.getString(R.string.summary_only, unit.onlyClass.substringAfterLast('.'))
        }
        return if (parts.isEmpty()) context.getString(R.string.no_changes) else parts.joinToString("; ")
    }

    private fun value(override: Override): String =
        if (override.mode == Mode.NULL) "null" else override.value
}
