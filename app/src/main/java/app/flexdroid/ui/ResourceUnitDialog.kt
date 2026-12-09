package app.flexdroid.ui

import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.ResValue
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Asks what a resource of the app is to become, and keeps it as a unit of the patch: a typed
 * value, another resource of the app (`@type/name`) or, for pictures, fonts and raw files, a file.
 */
object ResourceUnitDialog {

    /** The kinds written as free text, where spaces and line breaks count. */
    private val TEXTS = setOf("string", "plurals", "array")

    /** @param current the value the app has now, shown to start from */
    fun add(activity: ComponentActivity, patchId: String, type: String, name: String, current: String, done: () -> Unit) {
        val patch = PatchStore.get(patchId) ?: return
        // Only a typed value is worth starting from: a file's path inside the app says nothing.
        val fresh = PatchUnit.resource(type, name, if (type in ResValue.PLAIN) current else "")
        ask(activity, patchId, patch.units.firstOrNull { it.signature == fresh.signature } ?: fresh, done)
    }

    fun edit(activity: ComponentActivity, patchId: String, unit: PatchUnit, done: () -> Unit) =
        ask(activity, patchId, unit, done)

    /** What is wrong with a written .xml for the app [packageName], or null when it compiles. */
    private fun xmlProblem(activity: ComponentActivity, packageName: String, bytes: ByteArray): String? = try {
        val resources = activity.packageManager.getResourcesForApplication(packageName)
        app.flexdroid.hook.AxmlWriter.compile(String(bytes, Charsets.UTF_8), resources, packageName)
        null
    } catch (e: app.flexdroid.hook.AxmlWriter.Failure) {
        activity.getString(R.string.res_xml_unknown, e.message)
    } catch (e: Throwable) {
        e.message ?: e.javaClass.simpleName
    }

    private fun ask(activity: ComponentActivity, patchId: String, unit: PatchUnit, done: () -> Unit) {
        val type = unit.resourceType
        val takesFile = type in ResValue.FILES || type in ResValue.XML_FILES
        val targetPackage = PatchStore.get(patchId)?.packageName.orEmpty()
        val before = unit.returnOverride.value
        // A file is kept apart from the text field: it is far too long to show.
        var file: String? = before.takeIf { it.startsWith(ResValue.FILE_PREFIX) }

        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)
        val input = EditText(activity)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            if (type in TEXTS) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        input.setText(if (file != null) "" else before)
        input.hint = when (type) {
            "bool" -> activity.getString(R.string.res_hint_bool)
            "integer" -> activity.getString(R.string.res_hint_integer)
            "color" -> activity.getString(R.string.res_hint_color)
            "dimen" -> activity.getString(R.string.res_hint_dimen)
            "drawable", "mipmap" -> activity.getString(R.string.res_hint_image)
            "array" -> activity.getString(R.string.res_hint_array)
            "plurals" -> activity.getString(R.string.res_hint_plurals)
            "string" -> activity.getString(R.string.res_hint_string)
            else -> "@$type/…"
        }
        box.addView(input)
        val note = TextView(activity)
        note.textSize = 12f
        note.setPadding(0, pad / 2, 0, 0)
        fun paintNote() {
            val chosen = file
            note.text = if (chosen != null) activity.getString(R.string.res_file_chosen, ResValue.describe(chosen))
            else activity.getString(R.string.res_link_hint, type)
        }
        paintNote()
        box.addView(note)

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle("@" + type + "/" + unit.methodName)
            .setMessage(R.string.res_value_help)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, null)
        if (takesFile) builder.setNeutralButton(R.string.res_pick_file, null)
        val dialog = builder.create()

        // Registered by hand so that any screen can show this dialog; let go of when it closes.
        val picker = if (!takesFile) null else activity.activityResultRegistry.register(
            "resource-file-" + System.nanoTime(), ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri == null) return@register
            val bytes = runCatching {
                activity.contentResolver.openInputStream(uri)!!.use { it.readNBytes(ResValue.MAX_FILE_BYTES + 1) }
            }.getOrNull()
            when {
                bytes == null || bytes.isEmpty() ->
                    Toast.makeText(activity, R.string.import_failed, Toast.LENGTH_LONG).show()
                bytes.size > ResValue.MAX_FILE_BYTES -> Toast.makeText(
                    activity, activity.getString(R.string.res_file_too_big, ResValue.MAX_FILE_BYTES / 1024), Toast.LENGTH_LONG
                ).show()
                type in ResValue.XML_FILES && !ResValue.isXml(bytes) ->
                    Toast.makeText(activity, R.string.res_xml_needed, Toast.LENGTH_LONG).show()
                // A written .xml is tried against the app's own resources now, so a mistake shows here and not in the app.
                type != "raw" && type != "font" && ResValue.isXml(bytes) && !ResValue.isCompiledXml(bytes) &&
                    xmlProblem(activity, targetPackage, bytes) != null -> Toast.makeText(
                    activity, activity.getString(R.string.res_xml_bad, xmlProblem(activity, targetPackage, bytes)), Toast.LENGTH_LONG
                ).show()
                else -> {
                    file = ResValue.FILE_PREFIX + java.util.Base64.getEncoder().encodeToString(bytes)
                    input.setText("")
                    paintNote()
                }
            }
        }
        dialog.setOnDismissListener { picker?.unregister() }
        dialog.setOnShowListener {
            // Set here so that a wrong value, or choosing a file, does not close the dialog.
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
                picker?.launch("*/*")
            }
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val typed = input.text.toString()
                // What is typed wins; with nothing typed, the chosen file is the value.
                val text = when {
                    typed.isNotBlank() -> if (type in TEXTS) typed else typed.trim()
                    file != null -> file!!
                    else -> typed
                }
                if (ResValue.parse(type, text) == null) {
                    Toast.makeText(activity, R.string.res_value_bad, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val changed = unit.copy(returnOverride = Override(Mode.VALUE, text))
                val patch = PatchStore.get(patchId)
                if (patch != null) {
                    val units = if (patch.units.any { it.signature == unit.signature }) {
                        patch.units.map { if (it.signature == unit.signature) changed else it }
                    } else patch.units + changed
                    PatchStore.put(patch.copy(units = units))
                    Toast.makeText(activity, R.string.native_unit_saved, Toast.LENGTH_SHORT).show()
                    done()
                }
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
