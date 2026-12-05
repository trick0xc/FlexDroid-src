package app.flexdroid.ui

import android.app.Activity
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * What a function of a native library is to do: the number it returns (empty lets it run and
 * keeps its own result) and the numbers that replace its first arguments (empty passes them through).
 */
object NativeUnitDialog {

    /** The arguments offered for editing; the hook itself reaches [PatchUnit.NATIVE_ARGS]. */
    private const val SHOWN_ARGS = 4

    fun add(activity: Activity, patchId: String, library: String, symbol: String, done: () -> Unit) {
        val patch = PatchStore.get(patchId) ?: return
        val fresh = PatchUnit.native(library, symbol, "")
        val existing = patch.units.firstOrNull { it.signature == fresh.signature }
        ask(activity, patchId, existing ?: fresh, done)
    }

    fun edit(activity: Activity, patchId: String, unit: PatchUnit, done: () -> Unit) = ask(activity, patchId, unit, done)

    private fun ask(activity: Activity, patchId: String, unit: PatchUnit, done: () -> Unit) {
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)
        fun field(label: String, value: String): EditText {
            val title = TextView(activity)
            title.text = label
            title.textSize = 12f
            title.setPadding(0, pad / 2, 0, 0)
            box.addView(title)
            val input = EditText(activity)
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            input.setText(value)
            input.setHint(R.string.native_pass_hint)
            input.setSingleLine()
            box.addView(input)
            return input
        }
        val result = field(
            activity.getString(R.string.slot_return, "number"),
            if (unit.returnOverride.mode == Mode.VALUE) unit.returnOverride.value else ""
        )
        val args = (0 until SHOWN_ARGS).map { index ->
            field(
                activity.getString(R.string.slot_arg, index + 1, "number"),
                unit.argOverrides[index]?.takeIf { it.mode == Mode.VALUE }?.value.orEmpty()
            )
        }
        val scroll = ScrollView(activity)
        scroll.addView(box)
        MaterialAlertDialogBuilder(activity)
            .setTitle(unit.methodName)
            .setMessage(activity.getString(R.string.native_value_help, unit.nativeLibrary))
            .setView(scroll)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val typed = listOf(result) + args
                val texts = typed.map { it.text.toString().trim() }
                if (texts.any { it.isNotEmpty() && PatchUnit.number(it) == null }) {
                    Toast.makeText(activity, R.string.native_value_bad, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (texts.all { it.isEmpty() }) {
                    Toast.makeText(activity, R.string.native_nothing, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                // Arguments beyond the ones shown (from a patch made elsewhere) stay as they were.
                val overrides = HashMap(unit.argOverrides.filterKeys { it >= SHOWN_ARGS })
                texts.drop(1).forEachIndexed { index, text ->
                    if (text.isNotEmpty()) overrides[index] = Override(Mode.VALUE, text)
                }
                val changed = unit.copy(
                    returnOverride = if (texts[0].isEmpty()) Override.KEEP else Override(Mode.VALUE, texts[0]),
                    argOverrides = overrides
                )
                val patch = PatchStore.get(patchId) ?: return@setPositiveButton
                val units = if (patch.units.any { it.signature == unit.signature }) {
                    patch.units.map { if (it.signature == unit.signature) changed else it }
                } else patch.units + changed
                PatchStore.put(patch.copy(units = units))
                Toast.makeText(activity, R.string.native_unit_saved, Toast.LENGTH_SHORT).show()
                done()
            }
            .show()
    }
}
