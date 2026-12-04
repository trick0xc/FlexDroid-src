package app.flexdroid.ui

import android.content.Context
import app.flexdroid.R
import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Types

/** Text shown for a unit in lists. */
object Summary {

    /** `Bar.method(int, String)` */
    fun title(unit: PatchUnit): String {
        val owner = unit.className.substringAfterLast('.')
        return owner + "." + unit.methodName + params(unit.paramTypes)
    }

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
        if (unit.script.isNotBlank()) parts += context.getString(R.string.summary_script)
        return if (parts.isEmpty()) context.getString(R.string.no_changes) else parts.joinToString("; ")
    }

    private fun value(override: Override): String =
        if (override.mode == Mode.NULL) "null" else override.value
}
