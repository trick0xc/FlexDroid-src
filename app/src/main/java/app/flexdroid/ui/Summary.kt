package app.flexdroid.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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

    /**
     * The same text as [signature] with its parts told apart: punctuation faded,
     * types in colour and the method name in bold.
     */
    fun styled(isStatic: Boolean, returnType: String, name: String, paramTypes: List<String>): CharSequence {
        val text = SpannableStringBuilder()
        fun add(part: String, vararg spans: Any) {
            val start = text.length
            text.append(part)
            for (span in spans) text.setSpan(span, start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        fun faded() = ForegroundColorSpan(PUNCTUATION)
        fun type() = ForegroundColorSpan(TYPE)

        add(if (isStatic) "+(" else "-(", faded())
        add(Types.short(returnType), type())
        add(") ", faded())
        add(name, StyleSpan(Typeface.BOLD))
        add("(", faded())
        paramTypes.forEachIndexed { index, param ->
            if (index > 0) add(", ", faded())
            add(Types.short(param), type())
        }
        add(")", faded())
        return text
    }

    fun styled(unit: PatchUnit): CharSequence =
        styled(unit.isStatic, unit.returnType, unit.methodName, unit.paramTypes)

    private val PUNCTUATION = Color.parseColor("#8A93A5")
    private val TYPE = Color.parseColor("#C06BE0")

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
                context.getString(R.string.summary_return, value(context, ret))
            }
        }
        unit.argOverrides.toSortedMap().forEach { (index, override) ->
            if (override.mode != Mode.KEEP) {
                parts += context.getString(R.string.summary_arg, index, value(context, override))
            }
        }
        if (unit.logCalls) parts += context.getString(R.string.summary_log)
        if (unit.script.isNotBlank()) parts += context.getString(R.string.summary_script)
        if (unit.onlyClass.isNotBlank() && !unit.isStatic && parts.isNotEmpty()) {
            parts += context.getString(R.string.summary_only, unit.onlyClass.substringAfterLast('.'))
        }
        return if (parts.isEmpty()) context.getString(R.string.no_changes) else parts.joinToString("; ")
    }

    private fun value(context: Context, override: Override): String = when (override.mode) {
        Mode.NULL -> "null"
        Mode.ARG -> context.getString(R.string.value_arg, override.value.toIntOrNull() ?: 0)
        Mode.SELF -> context.getString(R.string.value_self)
        Mode.EMPTY -> context.getString(R.string.value_empty)
        Mode.TYPED -> app.flexdroid.model.Types.describeTyped(override.value)
        Mode.KEEP, Mode.VALUE, Mode.ENUM -> override.value
    }
}
