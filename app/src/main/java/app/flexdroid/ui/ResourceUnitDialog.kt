package app.flexdroid.ui

import android.app.Activity
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.ResValue
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Asks for the value a resource of the app is to have, and keeps it as a unit of the patch. */
object ResourceUnitDialog {

    /** The kinds written as free text, where spaces and line breaks count. */
    private val TEXTS = setOf("string", "plurals", "array")

    /** @param current the value the app has now, shown to start from */
    fun add(activity: Activity, patchId: String, type: String, name: String, current: String, done: () -> Unit) {
        val patch = PatchStore.get(patchId) ?: return
        // An image starts empty: what the app has is a file, and what replaces it is a colour.
        val fresh = PatchUnit.resource(type, name, if (type == "drawable" || type == "mipmap") "" else current)
        ask(activity, patchId, patch.units.firstOrNull { it.signature == fresh.signature } ?: fresh, done)
    }

    fun edit(activity: Activity, patchId: String, unit: PatchUnit, done: () -> Unit) = ask(activity, patchId, unit, done)

    private fun ask(activity: Activity, patchId: String, unit: PatchUnit, done: () -> Unit) {
        val type = unit.resourceType
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val input = EditText(activity)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            if (type in TEXTS) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        input.setText(unit.returnOverride.value)
        input.setHint(
            when (type) {
                "bool" -> R.string.res_hint_bool
                "integer" -> R.string.res_hint_integer
                "color" -> R.string.res_hint_color
                "drawable", "mipmap" -> R.string.res_hint_image
                "array" -> R.string.res_hint_array
                "plurals" -> R.string.res_hint_plurals
                "dimen" -> R.string.res_hint_dimen
                else -> R.string.res_hint_string
            }
        )
        val box = FrameLayout(activity)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(input)
        MaterialAlertDialogBuilder(activity)
            .setTitle("@" + type + "/" + unit.methodName)
            .setMessage(R.string.res_value_help)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val text = if (type in TEXTS) input.text.toString() else input.text.toString().trim()
                if (ResValue.parse(type, text) == null) {
                    Toast.makeText(activity, R.string.res_value_bad, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val changed = unit.copy(returnOverride = Override(Mode.VALUE, text))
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
