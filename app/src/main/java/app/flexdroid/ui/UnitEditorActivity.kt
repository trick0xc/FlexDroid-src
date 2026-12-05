package app.flexdroid.ui

import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.dex.DexRepo
import app.flexdroid.hook.ScriptEngine
import app.flexdroid.model.Mode
import app.flexdroid.model.Override
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Types

/** Edits what a unit changes: the return value and each argument. */
class UnitEditorActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Themes.wrap(newBase))

    /** One choice in a slot's dropdown. [fixedValue] is used when no text has to be typed. */
    private class Option(val label: String, val mode: Mode, val fixedValue: String? = null) {
        val needsInput: Boolean get() = fixedValue == null && (mode == Mode.VALUE || mode == Mode.ENUM)
        override fun toString(): String = label
    }

    /** The row for the return value (index -1) or for one argument, and what is chosen in it. */
    private class Slot(
        val index: Int,
        val type: String,
        val label: String,
        val options: List<Option>,
        var selected: Int,
        var value: String,
        val valueView: TextView
    ) {
        fun read(): Override {
            val option = options[selected.coerceIn(0, options.lastIndex)]
            return when (option.mode) {
                Mode.KEEP -> Override.KEEP
                Mode.NULL, Mode.SELF, Mode.EMPTY -> Override(option.mode)
                Mode.VALUE, Mode.ENUM, Mode.ARG, Mode.TYPED -> Override(option.mode, option.fixedValue ?: value)
            }
        }

        /** What the row shows on its right side. */
        fun summary(): String {
            val option = options[selected.coerceIn(0, options.lastIndex)]
            if (option.mode == Mode.TYPED && value.isNotEmpty()) return Types.describeTyped(value)
            return if (option.needsInput && value.isNotEmpty()) value else option.label
        }
    }

    private lateinit var patchId: String
    private lateinit var signature: String
    private lateinit var content: LinearLayout

    /** Where the add* helpers put their views: the page itself or the open card. */
    private lateinit var target: LinearLayout
    private var onlyClassInput: EditText? = null
    private var unitName = ""
    private var nameView: TextView? = null
    private lateinit var logSwitch: MaterialSwitch
    private val slots = ArrayList<Slot>()
    private lateinit var scriptInput: EditText
    private var paramCount = 0

    /** Descriptors, among the unit's types, of classes that are enums in the target app. */
    private var enumTypes: Set<String> = emptySet()
    private lateinit var unit: PatchUnit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_editor)
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        setTitle(R.string.edit_unit)

        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        signature = intent.getStringExtra(Extras.SIGNATURE).orEmpty()
        content = findViewById(R.id.content)
        target = content

        val unit = currentUnit()
        if (unit == null) {
            finish()
            return
        }
        this.unit = unit
        // Whether a type is an enum is only known from the processed app, so look first.
        val appContext = applicationContext
        val targetPackage = PatchStore.get(patchId)?.packageName.orEmpty()
        Bg.run({ findEnums(appContext, targetPackage, unit) }) { result ->
            if (isDestroyed) return@run
            enumTypes = result.getOrDefault(emptySet())
            build(unit)
            findViewById<View>(R.id.action).setOnClickListener { save() }
        }
    }

    private fun findEnums(context: android.content.Context, targetPackage: String, unit: PatchUnit): Set<String> {
        if (!DexRepo.isExtracted(context, targetPackage)) return emptySet()
        val index = DexRepo.get(context, targetPackage)
        return (unit.paramTypes + unit.returnType).distinct().filter { type ->
            type.startsWith("L") && index.classInfo(Types.readable(type))?.superclass == "java.lang.Enum"
        }.toSet()
    }

    private fun currentUnit(): PatchUnit? =
        PatchStore.get(patchId)?.units?.firstOrNull { it.signature == signature }

    private fun build(unit: PatchUnit) {
        // The same order as Flex's Edit Unit: name, class, method, return value, one block per argument.
        unitName = unit.name
        addSection(getString(R.string.section_unit_name))
        openCard()
        val nameRow = addLink(shownName(unit)) { askName(unit) }
        nameView = nameRow
        closeCard()

        addSection(getString(R.string.section_target_class))
        openCard()
        addText(unit.className, large = true, topMargin = 0)
        closeCard()

        addSection(getString(R.string.section_target_method))
        openCard()
        addText(Summary.title(unit), large = true, topMargin = 0, mono = true)
        closeCard()

        if (!unit.isConstructor) {
            addSection(getString(R.string.slot_return, Types.short(unit.returnType)))
            openCard()
            addSlot(
                index = RETURN_INDEX,
                type = unit.returnType,
                label = getString(R.string.slot_return, Types.short(unit.returnType)),
                current = unit.returnOverride
            )
            if (unit.returnType != "V") addText(getString(R.string.return_note), large = false, topMargin = 8)
            closeCard()
        }
        unit.paramTypes.forEachIndexed { index, type ->
            val label = getString(R.string.slot_arg, index + 1, Types.short(type))
            addSection(label)
            openCard()
            addSlot(index = index, type = type, label = label, current = unit.argOverrides[index] ?: Override.KEEP)
            closeCard()
        }
        if (!unit.isStatic) {
            addSection(getString(R.string.section_when))
            openCard()
            addText(getString(R.string.only_class_label), large = true, topMargin = 0)
            val input = field().apply {
                setText(unit.onlyClass)
                hint = getString(R.string.only_class_hint)
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            target.addView(input, matchWidth(8))
            onlyClassInput = input
            addText(getString(R.string.only_class_help), large = false, topMargin = 8)
            closeCard()
        }

        addSection(getString(R.string.section_monitor))
        openCard()
        logSwitch = MaterialSwitch(this).apply {
            text = getString(R.string.log_calls)
            textSize = 16f
            isChecked = unit.logCalls
        }
        target.addView(logSwitch, matchWidth())
        addText(getString(R.string.log_calls_help), large = false)
        closeCard()

        addScript(unit)
    }

    private fun addScript(unit: PatchUnit) {
        paramCount = unit.paramTypes.size
        // Code is the last resort, so it stays folded unless the unit already uses it.
        val header = TextView(this)
        header.textSize = 12f
        header.letterSpacing = 0.08f
        header.setTextColor(getColor(R.color.accent))
        val pad = dp(8)
        header.setPadding(0, pad, 0, pad)
        content.addView(header, matchWidth(20))

        val card = openCard()
        fun show(open: Boolean) {
            card.visibility = if (open) View.VISIBLE else View.GONE
            header.text = getString(if (open) R.string.advanced_open else R.string.advanced_closed).uppercase()
        }
        show(unit.script.isNotBlank())
        header.setOnClickListener { show(card.visibility != View.VISIBLE) }

        addText(getString(R.string.script_help), large = false, topMargin = 0)

        scriptInput = field().apply {
            setText(unit.script)
            hint = getString(R.string.script_hint)
            typeface = Typeface.MONOSPACE
            textSize = 13f
            minLines = 6
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(true)
        }
        CodeHighlighter.attach(scriptInput)
        target.addView(scriptInput, matchWidth(12))

        val check = MaterialButton(this)
        check.setText(R.string.script_check)
        check.setOnClickListener {
            val error = scriptError()
            showMessage(
                if (error == null) getString(R.string.script_ok) else getString(R.string.script_error, error)
            )
        }
        target.addView(
            check,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        closeCard()
    }

    /** The syntax error of the typed code, or null when it is empty or fine. */
    private fun scriptError(): String? {
        val code = scriptInput.text.toString()
        return if (code.isBlank()) null else ScriptEngine.check(code, paramCount)
    }

    private fun showMessage(text: String) {
        MaterialAlertDialogBuilder(this)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun optionsFor(type: String, isReturn: Boolean): List<Option> {
        val options = arrayListOf(Option(getString(R.string.opt_keep), Mode.KEEP))
        when (Types.kind(type)) {
            Types.Kind.VOID -> if (isReturn) options += Option(getString(R.string.opt_skip), Mode.NULL)
            Types.Kind.BOOLEAN -> {
                options += Option("true", Mode.VALUE, "true")
                options += Option("false", Mode.VALUE, "false")
            }
            Types.Kind.TEXT -> options += Option(getString(R.string.opt_value), Mode.VALUE)
            // Flex's "Choose Type" for an `id`: a string, a number, a colour or a date.
            Types.Kind.OBJECT -> if (Types.takesTyped(type) && type !in enumTypes) {
                options += Option(getString(R.string.opt_value), Mode.TYPED)
            }
        }
        if (Types.hasEmpty(type)) options += Option(getString(R.string.opt_empty), Mode.EMPTY)
        if (type in enumTypes) options += Option(getString(R.string.opt_enum), Mode.ENUM)
        if (isReturn && !Types.isPrimitive(type)) {
            // The object itself or an argument can be handed back when the types agree.
            val anyObject = type == "Ljava/lang/Object;"
            val ownType = "L" + unit.className.replace('.', '/') + ";"
            if (!unit.isStatic && (anyObject || type == ownType)) {
                options += Option(getString(R.string.opt_self), Mode.SELF)
            }
            unit.paramTypes.forEachIndexed { position, argType ->
                if (argType == type || (anyObject && !Types.isPrimitive(argType))) {
                    options += Option(getString(R.string.opt_arg, position), Mode.ARG, position.toString())
                }
            }
        }
        if (Types.isNullable(type)) options += Option(getString(R.string.opt_null), Mode.NULL)
        return options
    }

    /**
     * One table row: the slot's name on the left, the current choice and an arrow on the
     * right. Tapping it opens the list of choices.
     */
    private fun addSlot(index: Int, type: String, label: String, current: Override, topMargin: Int = 0) {
        val options = optionsFor(type, isReturn = index == RETURN_INDEX)
        val selected = options.indexOfFirst { option ->
            option.mode == current.mode && (option.fixedValue == null || option.fixedValue == current.value)
        }.coerceAtLeast(0)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(44)

        val valueView = TextView(this)
        valueView.textSize = 16f
        valueView.maxLines = 2
        valueView.ellipsize = android.text.TextUtils.TruncateAt.END
        row.addView(valueView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val arrow = TextView(this)
        arrow.setText(R.string.chevron)
        arrow.textSize = 22f
        arrow.setTextColor(getColor(R.color.hint_text))
        arrow.setPadding(dp(10), 0, 0, 0)
        row.addView(arrow)

        val slot = Slot(index, type, label, options, selected, current.value, valueView)
        valueView.text = slot.summary()
        row.setOnClickListener { editOverride(slot) }
        target.addView(row, matchWidth(topMargin))
        slots += slot
    }

    /** A row that opens something: text and an arrow, as the rows of Flex's editor. */
    private fun addLink(text: String, onClick: () -> Unit): TextView {
        val row = LinearLayout(this)
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(44)
        val view = TextView(this)
        view.text = text
        view.textSize = 16f
        row.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val arrow = TextView(this)
        arrow.setText(R.string.chevron)
        arrow.textSize = 22f
        arrow.setTextColor(getColor(R.color.hint_text))
        arrow.setPadding(dp(10), 0, 0, 0)
        row.addView(arrow)
        row.setOnClickListener { onClick() }
        target.addView(row, matchWidth(0))
        return view
    }

    private fun shownName(unit: PatchUnit): String =
        unitName.ifBlank { getString(R.string.unit_default_name, Summary.title(unit)) }

    private fun askName(unit: PatchUnit) {
        val input = field()
        input.setSingleLine()
        input.setText(shownName(unit))
        input.selectAll()
        val holder = android.widget.FrameLayout(this)
        holder.setPadding(dp(20), dp(8), dp(20), 0)
        holder.addView(input)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.unit_title)
            .setMessage(R.string.unit_title_help)
            .setView(holder)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val written = input.text.toString().trim().take(120)
                // The default text is not kept: it follows the method by itself.
                unitName = if (written == getString(R.string.unit_default_name, Summary.title(unit))) "" else written
                nameView?.text = shownName(unit)
            }
            .show()
    }

    /**
     * Flex's "Edit Override" screen. "Override Type" is the slot's type; where the slot takes any
     * object it opens "Choose Type" (a string, a number, a colour or a date). "Override Value"
     * opens "Choose Value": the custom value of that type, the other choices, and pass-through last.
     */
    private fun editOverride(slot: Slot) {
        // Nothing but pass-through to offer: Flex says so instead of opening an empty screen.
        if (slot.options.size <= 1) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.alert)
                .setMessage(R.string.cannot_override)
                .setPositiveButton(R.string.dismiss, null)
                .show()
            return
        }
        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.setPadding(dp(8), dp(8), dp(8), 0)

        val typedAt = slot.options.indexOfFirst { it.mode == Mode.TYPED }
        fun chosen() = slot.options[slot.selected.coerceIn(0, slot.options.lastIndex)]
        // The kind picked under "Override Type"; empty while the slot is left as any object.
        var kind = if (chosen().mode == Mode.TYPED) slot.value.substringBefore(':', "") else ""
        val kindNames = mapOf("string" to "String", "number" to "Number", "color" to "Color", "date" to "Date")
        fun typeLabel() = kindNames[kind] ?: Types.short(slot.type)
        fun valueLabel() = if (chosen().mode == Mode.KEEP) getString(R.string.pass_through) else slot.summary()

        lateinit var typeView: TextView
        lateinit var valueView: TextView
        val refresh = {
            if (chosen().mode == Mode.TYPED) kind = slot.value.substringBefore(':', "")
            typeView.text = typeLabel()
            valueView.text = valueLabel()
            slot.valueView.text = slot.summary()
        }

        fun overrideRow(section: Int, value: () -> String, arrow: Boolean, onClick: () -> Unit): TextView {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(dp(12), dp(10), dp(12), dp(10))
            val head = TextView(this)
            head.text = getString(section).uppercase()
            head.textSize = 12f
            head.letterSpacing = 0.08f
            head.setTextColor(getColor(R.color.accent))
            row.addView(head)
            val line = LinearLayout(this)
            line.gravity = android.view.Gravity.CENTER_VERTICAL
            val shown = TextView(this)
            shown.textSize = 16f
            shown.text = value()
            line.addView(shown, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (arrow) {
                val mark = TextView(this)
                mark.setText(R.string.chevron)
                mark.textSize = 20f
                mark.setTextColor(getColor(R.color.hint_text))
                line.addView(mark)
                row.setOnClickListener { onClick() }
            }
            row.addView(line, matchWidth(4))
            container.addView(row, matchWidth(4))
            return shown
        }

        typeView = overrideRow(R.string.override_type, ::typeLabel, typedAt >= 0) {
            val kinds = listOf("") + Types.typedKinds
            val names = kinds.map { kindNames[it] ?: Types.short(slot.type) }.toTypedArray()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.choose_type)
                .setItems(names) { _, picked ->
                    if (kinds[picked] != kind) {
                        kind = kinds[picked]
                        // A value of the kind left behind no longer applies: back to pass-through.
                        if (chosen().mode == Mode.TYPED) {
                            slot.selected = 0
                            slot.value = ""
                        }
                        refresh()
                    }
                }
                .show()
        }
        valueView = overrideRow(R.string.override_value, ::valueLabel, true) {
            // Flex's order: the custom value first, pass-through last.
            val order = slot.options.indices
                .filter { slot.options[it].mode != Mode.KEEP && (slot.options[it].mode != Mode.TYPED || kind.isNotEmpty()) } +
                slot.options.indices.filter { slot.options[it].mode == Mode.KEEP }
            val labels = order.map { at ->
                val option = slot.options[at]
                when {
                    option.mode == Mode.KEEP -> getString(R.string.pass_through)
                    option.mode == Mode.TYPED || (option.mode == Mode.VALUE && option.needsInput) -> getString(
                        when {
                            kind == "color" -> R.string.custom_color
                            kind == "date" -> R.string.custom_date
                            kind == "number" -> R.string.custom_number
                            kind == "string" || slot.type == "Ljava/lang/String;" ||
                                slot.type == "Ljava/lang/CharSequence;" -> R.string.custom_text
                            else -> R.string.custom_number
                        }
                    )
                    else -> option.label
                }
            }.toTypedArray()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.choose_value)
                .setItems(labels) { _, picked ->
                    val at = order[picked]
                    val option = slot.options[at]
                    when {
                        option.mode == Mode.TYPED -> askTyped(slot, at, kind, refresh)
                        option.needsInput -> askValue(slot, at, refresh)
                        else -> {
                            slot.selected = at
                            refresh()
                        }
                    }
                }
                .show()
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_override)
            .setView(container)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    private fun choose(slot: Slot, onChanged: () -> Unit) {
        val labels = slot.options.map { it.label }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(slot.label)
            .setSingleChoiceItems(labels, slot.selected) { dialog, which ->
                dialog.dismiss()
                if (slot.options[which].mode == Mode.TYPED) {
                    askTyped(slot, which, slot.value.substringBefore(':', "").ifEmpty { "string" }, onChanged)
                } else if (slot.options[which].needsInput) {
                    askValue(slot, which, onChanged)
                } else {
                    slot.selected = which
                    onChanged()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Asks for the value of the chosen kind for an object slot; it only counts once confirmed. */
    private fun askTyped(slot: Slot, which: Int, kind: String, onChanged: () -> Unit) {
        val before = if (slot.selected == which) slot.value else ""
        fun keep(text: String) {
            if (!Types.isValid(slot.type, Override(Mode.TYPED, text), slot.index == RETURN_INDEX)) {
                showMessage(getString(R.string.invalid_value, Types.readable(slot.type)))
                return
            }
            slot.selected = which
            slot.value = text
            onChanged()
        }
        when (kind) {
            "color" -> pickColor(runCatching { Types.typed(before) as? Int }.getOrNull()) { keep("color:#%08X".format(it)) }
            "date" -> {
                val now = java.util.Calendar.getInstance()
                (runCatching { Types.typed(before) as? java.util.Date }.getOrNull())?.let { now.time = it }
                android.app.DatePickerDialog(this, { _, year, month, day ->
                    val chosen = java.util.Calendar.getInstance()
                    chosen.clear()
                    chosen.set(year, month, day)
                    keep("date:" + chosen.timeInMillis)
                }, now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH), now.get(java.util.Calendar.DAY_OF_MONTH)).show()
            }
            else -> {
                val input = field().apply {
                    setText(if (before.startsWith("$kind:")) before.substringAfter(':') else "")
                    setHint(R.string.value_hint)
                    setSingleLine()
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
                val holder = LinearLayout(this)
                holder.setPadding(dp(20), dp(10), dp(20), 0)
                holder.addView(input, matchWidth(0))
                MaterialAlertDialogBuilder(this)
                    .setTitle(slot.label)
                    .setView(holder)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.ok) { _, _ -> keep("$kind:" + input.text.toString()) }
                    .show()
            }
        }
    }

    /** Asks for the text of a choice that needs one; the choice only counts when confirmed. */
    private fun askValue(slot: Slot, which: Int, onChanged: () -> Unit) {
        val type = slot.type
        val input = field().apply {
            setText(if (slot.selected == which) slot.value else "")
            hint = getString(if (type in enumTypes) R.string.enum_hint else R.string.value_hint)
            setSingleLine()
            val isText = type == "Ljava/lang/String;" || type == "Ljava/lang/CharSequence;" ||
                type == "C" || type == "Ljava/lang/Character;" || Types.kind(type) == Types.Kind.OBJECT
            inputType = if (isText) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            } else {
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
        }
        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.setPadding(dp(20), dp(10), dp(20), 0)
        container.addView(input, matchWidth(0))
        // Flex offers a colour and a date as kinds of value; here they fill in the number.
        fun helper(label: Int, onClick: () -> Unit) {
            val view = TextView(this)
            view.setText(label)
            view.textSize = 15f
            view.setTextColor(getColor(R.color.accent))
            view.setPadding(0, dp(12), 0, dp(4))
            view.setOnClickListener { onClick() }
            container.addView(view, matchWidth(0))
        }
        if (type == "I" || type == "Ljava/lang/Integer;") {
            helper(R.string.value_color) { pickColor(input.text.toString().toIntOrNull()) { input.setText(it.toString()) } }
        }
        if (type == "J" || type == "Ljava/lang/Long;") {
            helper(R.string.value_date) {
                val now = java.util.Calendar.getInstance()
                input.text.toString().toLongOrNull()?.let { now.timeInMillis = it }
                android.app.DatePickerDialog(this, { _, year, month, day ->
                    val chosen = java.util.Calendar.getInstance()
                    chosen.clear()
                    chosen.set(year, month, day)
                    input.setText(chosen.timeInMillis.toString())
                }, now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH), now.get(java.util.Calendar.DAY_OF_MONTH)).show()
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(slot.label)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val candidate = Override(slot.options[which].mode, input.text.toString())
                if (Types.isValid(type, candidate, slot.index == RETURN_INDEX)) {
                    slot.selected = which
                    slot.value = candidate.value
                    onChanged()
                } else {
                    showMessage(getString(R.string.invalid_value, Types.readable(type)))
                }
            }
            .show()
    }

    /** Four sliders and a sample; gives the colour as the int Android uses for it. */
    private fun pickColor(start: Int?, onPicked: (Int) -> Unit) {
        var color = start ?: 0xFF1E9BF0.toInt()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(12), dp(20), 0)
        val sample = View(this)
        box.addView(sample, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        fun paint() = sample.setBackgroundColor(color)
        paint()
        listOf("A" to 24, "R" to 16, "G" to 8, "B" to 0).forEach { (name, shift) ->
            val row = LinearLayout(this)
            row.gravity = android.view.Gravity.CENTER_VERTICAL
            val label = TextView(this)
            label.text = name
            row.addView(label, LinearLayout.LayoutParams(dp(24), LinearLayout.LayoutParams.WRAP_CONTENT))
            val bar = android.widget.SeekBar(this)
            bar.max = 255
            bar.progress = (color ushr shift) and 0xFF
            bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    color = (color and (0xFF shl shift).inv()) or (progress shl shift)
                    paint()
                }
                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
            })
            row.addView(bar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row, matchWidth(10))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.value_color)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ -> onPicked(color) }
            .show()
    }

    private fun save() {
        val unit = currentUnit() ?: return
        var returnOverride = unit.returnOverride
        val argOverrides = HashMap<Int, Override>()
        for (slot in slots) {
            val isReturn = slot.index == RETURN_INDEX
            val override = slot.read()
            if (!Types.isValid(slot.type, override, isReturn)) {
                showMessage(getString(R.string.invalid_value, Types.readable(slot.type)))
                return
            }
            if (isReturn) returnOverride = override
            else if (override.mode != Mode.KEEP) argOverrides[slot.index] = override
        }
        val error = scriptError()
        if (error != null) {
            showMessage(getString(R.string.script_error, error))
            return
        }
        val script = scriptInput.text.toString().trim()
        replaceUnit(
            unit.copy(
                name = unitName,
                returnOverride = returnOverride,
                argOverrides = argOverrides,
                script = script,
                onlyClass = onlyClassInput?.text?.toString()?.trim().orEmpty(),
                logCalls = logSwitch.isChecked
            )
        )
        Toast.makeText(this, R.string.unit_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Stores [replacement] in place of the current unit, or removes the unit when null. */
    private fun replaceUnit(replacement: PatchUnit?) {
        val patch = PatchStore.get(patchId) ?: return
        val units = patch.units.mapNotNull { if (it.signature == signature) replacement else it }
        PatchStore.put(patch.copy(units = units))
    }

    /** A small accent-coloured heading, like the section titles of a grouped list. */
    private fun addSection(text: String) {
        val view = TextView(this)
        view.text = text.uppercase()
        view.textSize = 12f
        view.letterSpacing = 0.08f
        view.setTextColor(getColor(R.color.accent))
        content.addView(view, matchWidth(28))
    }

    /** Starts an outlined card; views added until [closeCard] go inside it. */
    private fun openCard(): LinearLayout {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundResource(R.drawable.bg_card)
        val pad = dp(16)
        card.setPadding(pad, pad, pad, pad)
        content.addView(card, matchWidth(8))
        target = card
        return card
    }

    private fun closeCard() {
        target = content
    }

    /** A text field with the rounded filled look used across the app. */
    private fun field(): EditText {
        val view = EditText(this)
        view.setBackgroundResource(R.drawable.bg_field)
        view.setPadding(dp(12), dp(10), dp(12), dp(10))
        return view
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun addText(text: String, large: Boolean, topMargin: Int = 4, mono: Boolean = false) {
        val view = TextView(this)
        view.text = text
        if (mono) view.typeface = Typeface.MONOSPACE
        view.textSize = if (large) 16f else 13f
        view.setTextIsSelectable(true)
        target.addView(view, matchWidth(topMargin))
    }

    private fun matchWidth(topMarginDp: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(topMarginDp) }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_REMOVE, Menu.NONE, R.string.remove_unit)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_REMOVE) {
            replaceUnit(null)
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private companion object {
        const val MENU_REMOVE = 1
        const val RETURN_INDEX = -1
    }
}
