package app.flexdroid.ui

import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.flexdroid.R
import app.flexdroid.data.Ai
import app.flexdroid.data.PatchStore
import app.flexdroid.dex.AiTools
import app.flexdroid.dex.DexRepo
import org.json.JSONArray
import org.json.JSONObject

/**
 * A conversation with a chat model about the app a patch is for. The model can search the
 * app's processed classes and methods and propose units; the user adds the ones they want.
 */
class AiChatActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Themes.wrap(newBase))

    private var patchId = ""
    private var targetPackage = ""
    private lateinit var log: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var send: TextView
    private val main = Handler(Looper.getMainLooper())

    /** The conversation as the model sees it, from the first instructions on. */
    private val messages = JSONArray()
    private var busy = false
    private var instructions = ""

    private lateinit var barTitle: TextView

    /** The conversation on screen: the name of its file, which is the moment it was started. */
    private var conversation = ""

    /** Every conversation about this patch is kept in its own file here. */
    private fun historyDir(): java.io.File {
        val dir = java.io.File(java.io.File(filesDir, "ai"), patchId)
        dir.mkdirs()
        // Versions that kept a single conversation per patch left it beside the folder.
        val old = java.io.File(java.io.File(filesDir, "ai"), "$patchId.json")
        if (old.exists()) old.renameTo(java.io.File(dir, "${old.lastModified()}.json"))
        return dir
    }

    private fun conversations(): List<java.io.File> =
        historyDir().listFiles { file -> file.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    private fun historyFile() = java.io.File(historyDir(), "$conversation.json")

    private fun newConversation() {
        conversation = System.currentTimeMillis().toString()
        restore()
    }

    private fun paintTitle() {
        barTitle.text = Ai.profileName(this).ifEmpty { getString(R.string.ai_title) }
    }

    /** The earlier conversations about this patch: touch one to carry on from it. */
    private fun showHistory() {
        val files = conversations()
        if (files.isEmpty()) {
            Toast.makeText(this, R.string.ai_history_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val dates = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
        val labels = files.map { file ->
            val first = runCatching {
                val kept = JSONArray(file.readText())
                (0 until kept.length()).map { kept.optJSONObject(it) }
                    .firstOrNull { it?.optString("role") == "user" }?.optString("content")
            }.getOrNull().orEmpty().replace("\n", " ")
            val started = file.name.removeSuffix(".json").toLongOrNull() ?: file.lastModified()
            dates.format(java.util.Date(started)) + (if (file.name == "$conversation.json") "  ·  " + getString(R.string.ai_history_open) else "") +
                "\n" + first.take(70).ifEmpty { "…" }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_menu_history)
            .setItems(labels.toTypedArray()) { _, which ->
                if (!busy) {
                    conversation = files[which].name.removeSuffix(".json")
                    restore()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** A name for the assistant and how it should answer; added to what the model is told first. */
    private fun askProfile() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(text(getString(R.string.ai_profile_name), 12f, getColor(R.color.hint_text)), spaced(8))
        val name = EditText(this)
        name.setSingleLine()
        name.setText(Ai.profileName(this))
        name.setHint(R.string.ai_title)
        box.addView(name)
        box.addView(text(getString(R.string.ai_profile_text), 12f, getColor(R.color.hint_text)), spaced(8))
        val manner = EditText(this)
        manner.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        manner.minLines = 3
        manner.maxLines = 8
        manner.setText(Ai.profileText(this))
        manner.setHint(R.string.ai_profile_hint)
        box.addView(manner)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_menu_profile)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.ai_profile_clear) { _, _ ->
                Ai.setProfile(this, "", "")
                applyProfile()
            }
            .setPositiveButton(R.string.ok) { _, _ ->
                Ai.setProfile(this, name.text.toString(), manner.text.toString())
                applyProfile()
            }
            .show()
    }

    /** The profile takes effect at once, also in the conversation that is open. */
    private fun applyProfile() {
        paintTitle()
        if (messages.length() > 0) {
            messages.optJSONObject(0)?.put("content", instructions + Ai.profilePrompt(this))
        }
        Toast.makeText(this, R.string.ai_saved, Toast.LENGTH_SHORT).show()
    }

    /** Shows the conversation kept for this patch, or starts one. */
    private fun restore() {
        log.removeAllViews()
        while (messages.length() > 0) messages.remove(0)
        val kept = runCatching { JSONArray(historyFile().readText()) }.getOrNull()
        messages.put(JSONObject().put("role", "system").put("content", instructions + Ai.profilePrompt(this)))
        note(getString(R.string.ai_intro, Apps.label(this, targetPackage)))
        if (!DexRepo.isExtracted(this, targetPackage)) note(getString(R.string.ai_not_processed))
        if (kept != null) {
            for (i in 0 until kept.length()) {
                val message = kept.optJSONObject(i) ?: continue
                val role = message.optString("role")
                if (role == "system") continue
                messages.put(message)
                val said = if (message.isNull("content")) "" else message.optString("content").trim()
                if (said.isNotEmpty() && (role == "user" || role == "assistant")) bubble(said, mine = role == "user")
            }
        }
    }

    /** Keeps the conversation, cut down when it grows past what a model takes at once. */
    private fun keep() {
        // The oldest tool answers are the bulk and the least needed: they are shortened first.
        var size = messages.toString().length
        var i = 1
        while (size > MAX_HISTORY_CHARS && i < messages.length() - 6) {
            val message = messages.optJSONObject(i)
            if (message != null && message.optString("role") == "tool" && message.optString("content").length > 80) {
                size -= message.optString("content").length
                message.put("content", "(shortened)")
            }
            i++
        }
        // A conversation nobody wrote in is not worth a place in the history.
        val written = (0 until messages.length()).any { messages.optJSONObject(it)?.optString("role") == "user" }
        if (written) runCatching { historyFile().writeText(messages.toString()) }
    }

    private fun showMenu() {
        val active = Ai.active(this)
        val items = arrayOf(
            getString(R.string.ai_menu_provider, active.name),
            getString(R.string.ai_menu_model, Ai.model(this).ifEmpty { "—" }),
            getString(R.string.ai_menu_profile),
            getString(R.string.ai_menu_history),
            getString(R.string.ai_menu_new),
            getString(R.string.ai_menu_delete)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> chooseProvider()
                    1 -> chooseModel(active.id)
                    2 -> askProfile()
                    3 -> showHistory()
                    4 -> if (!busy) newConversation()
                    else -> if (!busy) {
                        historyFile().delete()
                        // Back to the one before it, or to an empty one.
                        conversation = conversations().firstOrNull()?.name?.removeSuffix(".json")
                            ?: System.currentTimeMillis().toString()
                        restore()
                    }
                }
            }
            .show()
    }

    /** "Connect": the providers, the connected ones marked; touching one asks for its key. */
    private fun chooseProvider() {
        val labels = Ai.PROVIDERS.map { provider ->
            (if (Ai.connected(this, provider.id)) "✓ " else "") + provider.name +
                if (provider.id == Ai.active(this).id && Ai.connected(this, provider.id)) "  ·  " + getString(R.string.ai_in_use) else ""
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_connect_title)
            .setItems(labels.toTypedArray()) { _, which -> askKey(Ai.PROVIDERS[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askKey(provider: Ai.Provider) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        fun field(label: Int, value: String, secret: Boolean): EditText {
            box.addView(text(getString(label), 12f, getColor(R.color.hint_text)), spaced(8))
            val view = EditText(this)
            view.setText(value)
            view.setSingleLine()
            view.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI
            box.addView(view)
            return view
        }
        val key = field(R.string.ai_field_key, Ai.key(this, provider.id), secret = true)
        if (provider.keyPage.isNotEmpty()) {
            box.addView(text(getString(R.string.ai_key_where, provider.keyPage), 12f, getColor(R.color.hint_text)), spaced(4))
        }
        box.addView(text(getString(R.string.ai_privacy), 12f, getColor(R.color.hint_text)), spaced(10))
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(provider.name)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ai_connect) { _, _ ->
                val typed = key.text.toString().trim()
                if (typed.isEmpty()) return@setPositiveButton
                Ai.connect(this, provider.id, typed)
                Ai.setActive(this, provider.id)
                // Listing the models is also how the key is checked.
                chooseModel(provider.id)
            }
        if (Ai.connected(this, provider.id)) {
            builder.setNeutralButton(R.string.ai_disconnect) { _, _ ->
                Ai.connect(this, provider.id, "")
                Toast.makeText(this, R.string.ai_disconnected, Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    /** The models the provider lists for the key, free ones first; one can also be typed. */
    private fun chooseModel(providerId: String) {
        if (!Ai.connected(this, providerId)) {
            chooseProvider()
            return
        }
        val waiting = note(getString(R.string.ai_loading_models))
        val context = applicationContext
        Bg.run({ Ai.models(context, providerId) }) { result ->
            if (isDestroyed) return@run
            log.removeView(waiting)
            val found = result.getOrDefault(emptyList())
            if (result.isFailure) note(getString(R.string.ai_key_failed, result.exceptionOrNull()?.message.orEmpty()))
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(dp(20), dp(8), dp(20), 0)
            val typed = EditText(this)
            typed.setSingleLine()
            typed.setHint(R.string.ai_model_hint)
            typed.setText(Ai.model(this, providerId))
            typed.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            box.addView(typed)
            val list = LinearLayout(this)
            list.orientation = LinearLayout.VERTICAL
            val scroller = ScrollView(this)
            scroller.addView(list)
            box.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(320)))
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_field_model)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok) { _, _ ->
                    val wanted = typed.text.toString().trim()
                    if (Ai.isFree(providerId, wanted)) {
                        Ai.setModel(this, providerId, wanted)
                        Toast.makeText(this, R.string.ai_saved, Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(this, R.string.ai_only_free, Toast.LENGTH_LONG).show()
                }
                .create()
            fun fill(filter: String) {
                list.removeAllViews()
                found.asSequence().filter { filter.isEmpty() || it.id.contains(filter, true) }.take(200).forEach { choice ->
                    val row = text(choice.id + if (choice.free) "  ·  " + getString(R.string.ai_free) else "", 14f)
                    row.setPadding(0, dp(9), 0, dp(9))
                    row.setOnClickListener {
                        Ai.setModel(this, providerId, choice.id)
                        Toast.makeText(this, R.string.ai_saved, Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    }
                    list.addView(row)
                }
            }
            // Typing narrows the list; what is typed can also be kept as it is.
            typed.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) = fill(s?.toString().orEmpty().trim())
            })
            fill("")
            dialog.show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        val patch = PatchStore.get(patchId)
        if (patch == null) {
            finish()
            return
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true

        val bar = FrameLayout(this)
        bar.setBackgroundColor(getColor(R.color.bar))
        val title = text(getString(R.string.ai_title), 17f)
        barTitle = title
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.gravity = Gravity.CENTER
        bar.addView(title, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(48)))
        val back = text("‹", 30f, getColor(R.color.accent))
        back.gravity = Gravity.CENTER
        back.setOnClickListener { finish() }
        bar.addView(back, FrameLayout.LayoutParams(dp(52), dp(48), Gravity.START))
        val setup = text(getString(R.string.ai_setup), 15f, getColor(R.color.accent))
        setup.gravity = Gravity.CENTER
        setup.setPadding(dp(14), 0, dp(16), 0)
        setup.setOnClickListener { showMenu() }
        bar.addView(setup, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, dp(48), Gravity.END))
        root.addView(bar)

        log = LinearLayout(this)
        log.orientation = LinearLayout.VERTICAL
        log.setPadding(dp(16), dp(12), dp(16), dp(12))
        scroll = ScrollView(this)
        scroll.addView(log)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(this)
        footer.gravity = Gravity.CENTER_VERTICAL
        footer.setBackgroundColor(getColor(R.color.bar))
        footer.setPadding(dp(16), dp(8), dp(8), dp(8))
        input = EditText(this)
        input.setHint(R.string.ai_hint)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.maxLines = 4
        footer.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        send = text(getString(R.string.ai_send), 15f, getColor(R.color.accent))
        send.setTypeface(send.typeface, Typeface.BOLD)
        send.setPadding(dp(14), dp(10), dp(12), dp(10))
        send.setOnClickListener { sendTyped() }
        footer.addView(send)
        root.addView(footer)
        setContentView(root)

        instructions = AiTools.instructions(Apps.label(this, targetPackage), targetPackage, patch.name)
        paintTitle()
        // The last conversation about this patch comes back; the others are under Menu > History.
        conversation = conversations().firstOrNull()?.name?.removeSuffix(".json") ?: System.currentTimeMillis().toString()
        restore()
        if (Ai.key(this).isEmpty()) chooseProvider()
    }

    private fun sendTyped() {
        val typed = input.text.toString().trim()
        if (typed.isEmpty() || busy) return
        if (Ai.key(this).isEmpty()) {
            chooseProvider()
            return
        }
        input.setText("")
        bubble(typed, mine = true)
        messages.put(JSONObject().put("role", "user").put("content", typed))
        busy = true
        send.alpha = 0.4f
        val waiting = note(getString(R.string.ai_thinking))
        val context = applicationContext
        val target = targetPackage
        Bg.run({ converse(context, target) }) { result ->
            busy = false
            if (isDestroyed) return@run
            send.alpha = 1f
            log.removeView(waiting)
            result.onSuccess { tools ->
                tools.proposals.forEach { propose(it) }
            }.onFailure { note(explain(it)) }
            keep()
            scrollDown()
        }
    }

    /**
     * Asks the model, runs the tools it calls and asks again, until it answers in words.
     * Runs off the main thread; what happens on the way is posted to the screen.
     */
    private fun converse(context: android.content.Context, target: String): AiTools {
        val tools = AiTools(DexRepo.get(context, target), context, target) { PatchStore.get(patchId)?.units.orEmpty() }
        val definitions = AiTools.definitions()
        for (round in 0 until MAX_ROUNDS) {
            val answer = Ai.chat(context, messages, definitions) { notice ->
                main.post {
                    if (!isDestroyed) note(getString(if (notice == "no-tools") R.string.ai_no_tools else R.string.ai_free_router))
                }
            }
            messages.put(answer)
            val said = answer.optString("content").takeIf { !answer.isNull("content") }.orEmpty().trim()
            if (said.isNotEmpty()) main.post { if (!isDestroyed) bubble(said, mine = false) }
            val calls = answer.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) return tools
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val function = call.optJSONObject("function") ?: JSONObject()
                val name = function.optString("name")
                val arguments = function.optString("arguments")
                main.post { if (!isDestroyed) note("› $name ${arguments.take(120)}") }
                val output = tools.run(name, arguments)
                messages.put(
                    JSONObject().put("role", "tool").put("tool_call_id", call.optString("id")).put("name", name)
                        .put("content", output.take(MAX_TOOL_OUTPUT))
                )
            }
        }
        return tools
    }

    private fun explain(error: Throwable): String = when (error.message) {
        Ai.NO_KEY -> getString(R.string.ai_no_key)
        Ai.NO_MODEL -> getString(R.string.ai_no_model)
        else -> getString(R.string.ai_failed, error.message ?: error.javaClass.simpleName)
    }

    /** A unit the assistant proposed, with the button that puts it into the patch. */
    private fun propose(proposal: AiTools.Proposal) {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundResource(R.drawable.bg_card)
        card.setPadding(dp(14), dp(12), dp(14), dp(12))
        val unit = proposal.unit
        val signature = text(
            when {
                unit.isResource -> "@" + unit.resourceType + "/" + unit.methodName
                unit.isNative -> unit.methodName
                else -> Summary.title(unit)
            }, 13f
        )
        signature.typeface = Typeface.MONOSPACE
        card.addView(signature)
        card.addView(
            text(
                when {
                    unit.isResource -> "resources.arsc"
                    unit.isNative -> unit.nativeLibrary
                    else -> unit.className
                }, 12f, getColor(R.color.hint_text)
            )
        )
        card.addView(
            text(
                if (unit.isResource) "= " + app.flexdroid.model.ResValue.describe(unit.returnOverride.value)
                else Summary.changes(this, unit), 13f, getColor(R.color.accent)
            )
        )
        if (unit.script.isNotBlank()) {
            val code = text(unit.script, 12f)
            code.typeface = Typeface.MONOSPACE
            code.setTextIsSelectable(true)
            card.addView(code, spaced(6))
        }
        if (proposal.reason.isNotBlank()) card.addView(text(proposal.reason, 13f), spaced(6))
        val add = text(getString(R.string.ai_add_unit), 14f, getColor(R.color.accent))
        add.setTypeface(add.typeface, Typeface.BOLD)
        add.setPadding(0, dp(10), 0, dp(2))
        add.setOnClickListener {
            val patch = PatchStore.get(patchId) ?: return@setOnClickListener
            val units = if (patch.units.any { it.signature == unit.signature }) {
                patch.units.map { if (it.signature == unit.signature) unit else it }
            } else patch.units + unit
            PatchStore.put(patch.copy(units = units))
            add.setText(R.string.ai_added)
            add.isEnabled = false
            add.alpha = 0.5f
        }
        card.addView(add)
        log.addView(card, spaced(8))
    }

    private fun bubble(words: String, mine: Boolean) {
        val view = text(words, 15f)
        view.setTextIsSelectable(true)
        view.setBackgroundResource(if (mine) R.drawable.bg_segment else R.drawable.bg_field)
        view.setPadding(dp(12), dp(8), dp(12), dp(8))
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = dp(8)
        params.gravity = if (mine) Gravity.END else Gravity.START
        if (mine) params.marginStart = dp(40) else params.marginEnd = dp(40)
        log.addView(view, params)
        scrollDown()
    }

    /** A small grey line: what the assistant is doing, or something that went wrong. */
    private fun note(words: String): TextView {
        val view = text(words, 12f, getColor(R.color.hint_text))
        log.addView(view, spaced(6))
        scrollDown()
        return view
    }

    private fun scrollDown() = scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }

    private fun text(value: CharSequence, size: Float, color: Int? = null): TextView {
        val view = TextView(this)
        view.text = value
        view.textSize = size
        if (color != null) view.setTextColor(color)
        return view
    }

    private fun spaced(topDp: Int): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = dp(topDp)
        return params
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        /** How many times in a row the model may call tools before it has to answer. */
        const val MAX_ROUNDS = 16
        const val MAX_TOOL_OUTPUT = 6000
        const val MAX_HISTORY_CHARS = 90_000
    }
}
