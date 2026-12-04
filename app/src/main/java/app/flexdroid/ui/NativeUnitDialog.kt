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
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Asks for the number a function of a native library is to return, and keeps the unit. */
object NativeUnitDialog {

    fun add(activity: Activity, patchId: String, library: String, symbol: String, done: () -> Unit) {
        val patch = PatchStore.get(patchId) ?: return
        val fresh = PatchUnit.native(library, symbol, "")
        val existing = patch.units.firstOrNull { it.signature == fresh.signature }
        ask(activity, patchId, existing ?: fresh, done)
    }

    fun edit(activity: Activity, patchId: String, unit: PatchUnit, done: () -> Unit) = ask(activity, patchId, unit, done)

    private fun ask(activity: Activity, patchId: String, unit: PatchUnit, done: () -> Unit) {
        val input = EditText(activity)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.setText(unit.returnOverride.value)
        input.setHint(R.string.native_value_hint)
        input.setSingleLine()
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = FrameLayout(activity)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(input)
        MaterialAlertDialogBuilder(activity)
            .setTitle(unit.methodName)
            .setMessage(activity.getString(R.string.native_value_help, unit.nativeLibrary))
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val changed = unit.copy(returnOverride = Override(Mode.VALUE, input.text.toString().trim()))
                if (changed.nativeValue == null) {
                    Toast.makeText(activity, R.string.native_value_bad, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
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
