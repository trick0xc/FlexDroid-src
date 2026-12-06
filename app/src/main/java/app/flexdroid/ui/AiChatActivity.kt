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
        setup.setOnClickListener { askSetup() }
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

        messages.put(
            JSONObject().put("role", "system").put(
                "content", AiTools.instructions(Apps.label(this, targetPackage), targetPackage, patch.name)
            )
        )
        note(getString(R.string.ai_intro, Apps.label(this, targetPackage)))
        if (!DexRepo.isExtracted(this, targetPackage)) note(getString(R.string.ai_not_processed))
        if (Ai.key(this).isEmpty()) askSetup()
    }

    private fun sendTyped() {
        val typed = input.text.toString().trim()
        if (typed.isEmpty() || busy) return
        if (Ai.key(this).isEmpty()) {
            askSetup()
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
            scrollDown()
        }
    }

    /**
     * Asks the model, runs the tools it calls and asks again, until it answers in words.
     * Runs off the main thread; what happens on the way is posted to the screen.
     */
    private fun converse(context: android.content.Context, target: String): AiTools {
        val tools = AiTools(DexRepo.get(context, target))
        val definitions = AiTools.definitions()
        for (round in 0 until MAX_ROUNDS) {
            val answer = Ai.chat(context, messages, definitions)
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
                    JSONObject().put("role", "tool").put("tool_call_id", call.optString("id"))
                        .put("content", output.take(MAX_TOOL_OUTPUT))
                )
            }
        }
        return tools
    }

    private fun explain(error: Throwable): String = when (error.message) {
        Ai.NO_KEY -> getString(R.string.ai_no_key)
        else -> getString(R.string.ai_failed, error.message ?: error.javaClass.simpleName)
    }

    /** A unit the assistant proposed, with the button that puts it into the patch. */
    private fun propose(proposal: AiTools.Proposal) {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundResource(R.drawable.bg_card)
        card.setPadding(dp(14), dp(12), dp(14), dp(12))
        val signature = text(Summary.title(proposal.unit), 13f)
        signature.typeface = Typeface.MONOSPACE
        card.addView(signature)
        card.addView(text(proposal.unit.className, 12f, getColor(R.color.hint_text)))
        card.addView(text(Summary.changes(this, proposal.unit), 13f, getColor(R.color.accent)))
        if (proposal.reason.isNotBlank()) card.addView(text(proposal.reason, 13f), spaced(6))
        val add = text(getString(R.string.ai_add_unit), 14f, getColor(R.color.accent))
        add.setTypeface(add.typeface, Typeface.BOLD)
        add.setPadding(0, dp(10), 0, dp(2))
        add.setOnClickListener {
            val patch = PatchStore.get(patchId) ?: return@setOnClickListener
            val unit = proposal.unit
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

    /** Where the provider, the model and the user's key are chosen. */
    private fun askSetup() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        fun field(label: Int, value: String, secret: Boolean = false): EditText {
            box.addView(text(getString(label), 12f, getColor(R.color.hint_text)), spaced(8))
            val view = EditText(this)
            view.setText(value)
            view.setSingleLine()
            view.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI
            box.addView(view)
            return view
        }
        val presets = LinearLayout(this)
        box.addView(presets, spaced(4))
        val url = field(R.string.ai_field_url, Ai.url(this))
        val model = field(R.string.ai_field_model, Ai.model(this))
        val key = field(R.string.ai_field_key, Ai.key(this), secret = true)
        val where = text("", 12f, getColor(R.color.hint_text))
        box.addView(where, spaced(4))
        fun showWhere(address: String) {
            val preset = Ai.PRESETS.firstOrNull { it.url == address.trim().trimEnd('/') }
            where.text = if (preset == null) "" else getString(R.string.ai_key_where, preset.keyPage)
        }
        showWhere(Ai.url(this))
        Ai.PRESETS.forEach { preset ->
            val chip = text(preset.name, 13f, getColor(R.color.accent))
            chip.setPadding(0, dp(6), dp(16), dp(6))
            chip.setOnClickListener {
                url.setText(preset.url)
                model.setText(preset.model)
                showWhere(preset.url)
            }
            presets.addView(chip)
        }
        box.addView(text(getString(R.string.ai_privacy), 12f, getColor(R.color.hint_text)), spaced(10))
        val scroller = ScrollView(this)
        scroller.addView(box)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_setup_title)
            .setView(scroller)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                Ai.save(this, url.text.toString(), model.text.toString(), key.text.toString())
                Toast.makeText(this, R.string.ai_saved, Toast.LENGTH_SHORT).show()
            }
            .show()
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
        const val MAX_ROUNDS = 10
        const val MAX_TOOL_OUTPUT = 6000
    }
}
