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

    /** Set by the Stop button; the conversation ends before the model is asked again. */
    @Volatile private var stopRequested = false

    /** Pictures waiting to go with the next message: what is shown, and what is sent. */
    private class Picture(val shown: android.graphics.Bitmap, val url: String)

    private val attached = ArrayList<Picture>()
    private lateinit var attachedRow: LinearLayout

    private val pickPictures = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        val room = MAX_PICTURES - attached.size
        if (uris.size > room) Toast.makeText(this, getString(R.string.ai_image_limit, MAX_PICTURES), Toast.LENGTH_SHORT).show()
        val chosen = uris.take(room.coerceAtLeast(0))
        if (chosen.isNotEmpty()) {
            val resolver = contentResolver
            Bg.run({ chosen.mapNotNull { uri -> runCatching { encode(resolver.openInputStream(uri)!!.use { it.readBytes() }) }.getOrNull() } }) { result ->
                if (isDestroyed) return@run
                val read = result.getOrDefault(emptyList())
                if (read.size < chosen.size) Toast.makeText(this, R.string.ai_image_unreadable, Toast.LENGTH_SHORT).show()
                attached += read
                paintAttached()
            }
        }
    }

    /** A picture made small enough to send: at most [MAX_PICTURE_SIDE] on its longer side, as JPEG. */
    private fun encode(bytes: ByteArray): Picture {
        val bounds = android.graphics.BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = android.graphics.BitmapFactory.Options()
        options.inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize > MAX_PICTURE_SIDE * 2) options.inSampleSize *= 2
        var bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)!!
        val longer = maxOf(bitmap.width, bitmap.height)
        if (longer > MAX_PICTURE_SIDE) {
            val scale = MAX_PICTURE_SIDE.toFloat() / longer
            bitmap = android.graphics.Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true
            )
        }
        val out = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, out)
        return Picture(bitmap, "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP))
    }

    /** The pictures waiting above the typing field; touching one takes it out. */
    private fun paintAttached() {
        attachedRow.removeAllViews()
        attachedRow.visibility = if (attached.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        for (picture in attached.toList()) {
            val view = android.widget.ImageView(this)
            view.setImageBitmap(picture.shown)
            view.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            view.setOnClickListener {
                attached.remove(picture)
                paintAttached()
            }
            val params = LinearLayout.LayoutParams(dp(56), dp(56))
            params.marginEnd = dp(8)
            attachedRow.addView(view, params)
        }
        if (attached.isNotEmpty()) attachedRow.addView(text(getString(R.string.ai_image_remove), 12f, getColor(R.color.hint_text)))
    }

    /** What a message says in words; one with pictures keeps its words in the first of its parts. */
    private fun wordsOf(message: JSONObject): String {
        val parts = message.optJSONArray("content")
            ?: return if (message.isNull("content")) "" else message.optString("content").trim()
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") }.trim()
    }

    private fun picturesOf(message: JSONObject): List<String> {
        val parts = message.optJSONArray("content") ?: return emptyList()
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
            .filter { it.optString("type") == "image_url" }
            .map { it.optJSONObject("image_url")?.optString("url").orEmpty() }.filter { it.isNotEmpty() }
    }

    /** Leaves only the words of a message, for a model that takes no pictures and for old messages. */
    private fun dropPictures(message: JSONObject) {
        if (message.optJSONArray("content") == null) return
        val count = picturesOf(message).size
        message.put("content", (wordsOf(message) + if (count > 0) "\n[" + getString(R.string.ai_image_gone, count) + "]" else "").trim())
    }

    private fun picture(bitmap: android.graphics.Bitmap) {
        val view = android.widget.ImageView(this)
        view.setImageBitmap(bitmap)
        view.adjustViewBounds = true
        view.maxWidth = dp(200)
        view.maxHeight = dp(260)
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.topMargin = dp(8)
        params.gravity = Gravity.END
        log.addView(view, params)
    }

    private fun shown(url: String): android.graphics.Bitmap? = runCatching {
        val bytes = android.util.Base64.decode(url.substringAfter(","), android.util.Base64.DEFAULT)
        val options = android.graphics.BitmapFactory.Options()
        options.inSampleSize = 2
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }.getOrNull()

    /** Asks again from the last thing the user said, dropping the answer that came after it. */
    private fun regenerate() {
        if (busy) return
        val last = (messages.length() - 1 downTo 1).firstOrNull { messages.optJSONObject(it)?.optString("role") == "user" }
        if (last == null) {
            Toast.makeText(this, R.string.ai_nothing_yet, Toast.LENGTH_SHORT).show()
            return
        }
        while (messages.length() > last + 1) messages.remove(messages.length() - 1)
        val withPictures = picturesOf(messages.getJSONObject(last)).isNotEmpty()
        keep()
        restore()
        run(withPictures)
    }

    /** The conversation as plain text, handed to whatever app the user picks. */
    private fun share() {
        val me = getString(R.string.ai_you)
        val them = Ai.profileName(this).ifEmpty { getString(R.string.ai_title) }
        val lines = (1 until messages.length()).mapNotNull { messages.optJSONObject(it) }.mapNotNull { message ->
            val role = message.optString("role")
            val said = wordsOf(message)
            if (said.isEmpty() || (role != "user" && role != "assistant")) null else (if (role == "user") me else them) + ": " + said
        }
        if (lines.isEmpty()) {
            Toast.makeText(this, R.string.ai_nothing_yet, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
        intent.type = "text/plain"
        intent.putExtra(android.content.Intent.EXTRA_TEXT, lines.joinToString("\n\n"))
        startActivity(android.content.Intent.createChooser(intent, getString(R.string.ai_menu_share)))
    }

    /** Ready-made requests for a conversation that has not started; touching one sends it. */
    private fun suggest() {
        for (id in intArrayOf(R.string.ai_try_1, R.string.ai_try_2, R.string.ai_try_3, R.string.ai_try_4)) {
            val chip = text(getString(id), 14f, getColor(R.color.accent))
            chip.setBackgroundResource(R.drawable.bg_field)
            chip.setPadding(dp(12), dp(8), dp(12), dp(8))
            chip.setOnClickListener {
                if (!busy) {
                    input.setText(chip.text)
                    sendTyped()
                }
            }
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.topMargin = dp(8)
            log.addView(chip, params)
        }
    }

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
                    .firstOrNull { it?.optString("role") == "user" }?.let { wordsOf(it) }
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
                val said = wordsOf(message)
                if (role == "user") picturesOf(message).forEach { url -> shown(url)?.let { picture(it) } }
                if (said.isNotEmpty() && (role == "user" || role == "assistant")) bubble(said, mine = role == "user")
            }
        }
        if (messages.length() <= 1) suggest()
    }

    /** Keeps the conversation, cut down when it grows past what a model takes at once. */
    private fun keep() {
        // The oldest tool answers are the bulk and the least needed: they are shortened first.
        // Pictures are heavy to send again with every question: only the latest messages keep theirs.
        var withPictures = 0
        for (at in messages.length() - 1 downTo 1) {
            val message = messages.optJSONObject(at) ?: continue
            if (picturesOf(message).isNotEmpty() && ++withPictures > KEPT_PICTURE_MESSAGES) dropPictures(message)
        }
        var size = messages.toString().length -
            (1 until messages.length()).sumOf { at -> messages.optJSONObject(at)?.let { picturesOf(it).sumOf { url -> url.length } } ?: 0 }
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
        val items = arrayOf(
            getString(R.string.ai_menu_key, Ai.name(this).ifEmpty { "—" }),
            getString(R.string.ai_menu_model, Ai.model(this).ifEmpty { "—" }) +
                costLabel().let { if (it.isEmpty() || Ai.key(this).isEmpty()) "" else "  ·  $it" },
            getString(R.string.ai_menu_profile),
            getString(R.string.ai_menu_history),
            getString(R.string.ai_menu_new),
            getString(R.string.ai_menu_again),
            getString(R.string.ai_menu_share),
            getString(R.string.ai_menu_delete)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> askKey()
                    1 -> chooseModel()
                    2 -> askProfile()
                    3 -> showHistory()
                    4 -> if (!busy) newConversation()
                    5 -> regenerate()
                    6 -> share()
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

    /** The one place a key goes: whichever platform it is from is found out from the key itself. */
    private fun askKey() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val connectedTo = Ai.name(this)
        if (connectedTo.isNotEmpty()) box.addView(text(getString(R.string.ai_connected_to, connectedTo), 13f, getColor(R.color.accent)), spaced(4))
        val key = EditText(this)
        key.setSingleLine()
        key.setHint(R.string.ai_key_hint)
        key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        box.addView(key, spaced(8))
        box.addView(text(getString(R.string.ai_key_help), 12f, getColor(R.color.hint_text)), spaced(8))
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_key_title)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ai_connect) { _, _ ->
                val typed = key.text.toString().trim()
                if (typed.isNotEmpty()) connect(typed)
            }
        if (connectedTo.isNotEmpty()) {
            builder.setNeutralButton(R.string.ai_disconnect) { _, _ ->
                Ai.disconnect(this)
                Toast.makeText(this, R.string.ai_disconnected, Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    private fun connect(typed: String) {
        val waiting = note(getString(R.string.ai_detecting))
        val context = applicationContext
        Bg.run({ Ai.connect(context, typed) }) { result ->
            if (isDestroyed) return@run
            log.removeView(waiting)
            result.onSuccess { connection ->
                note(getString(R.string.ai_connected_to, connection.name))
                showModels(connection.models)
            }.onFailure {
                note(if (it.message == Ai.UNKNOWN_KEY) getString(R.string.ai_key_unknown) else getString(R.string.ai_key_failed, it.message.orEmpty()))
            }
        }
    }

    /** The models the key gives access to, free ones first; one can also be typed. */
    private fun chooseModel() {
        if (Ai.key(this).isEmpty()) {
            askKey()
            return
        }
        val waiting = note(getString(R.string.ai_loading_models))
        val context = applicationContext
        Bg.run({ Ai.models(context) }) { result ->
            if (isDestroyed) return@run
            log.removeView(waiting)
            if (result.isFailure) note(getString(R.string.ai_key_failed, result.exceptionOrNull()?.message.orEmpty()))
            showModels(result.getOrDefault(emptyList()))
        }
    }

    /** "free", "free with a limit" or "paid" for the model in use, as short as a label. */
    private fun costLabel(): String = when (Ai.plan(this)) {
        Ai.PLAN_FREE -> getString(R.string.ai_free_limited)
        Ai.PLAN_PAID -> getString(R.string.ai_paid)
        else -> when (Ai.modelIsFree(this)) {
            true -> getString(R.string.ai_free)
            false -> getString(R.string.ai_paid)
            else -> ""
        }
    }

    private fun showModels(found: List<Ai.ModelChoice>) {
        val plan = Ai.plan(this)
        val green = 0xFF3DBE6B.toInt()
        val orange = 0xFFE08A2E.toInt()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        // What using this key costs, said before anything is chosen.
        val about = text(
            getString(
                when (plan) {
                    Ai.PLAN_FREE -> R.string.ai_plan_free
                    Ai.PLAN_PAID -> R.string.ai_plan_paid
                    else -> R.string.ai_plan_mixed
                }, Ai.name(this)
            ), 13f, if (plan == Ai.PLAN_PAID) orange else if (plan == Ai.PLAN_FREE) green else null
        )
        box.addView(about)
        val typed = EditText(this)
        typed.setSingleLine()
        typed.setHint(R.string.ai_model_hint)
        typed.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        box.addView(typed, spaced(4))
        box.addView(text(getString(R.string.ai_model_now, Ai.model(this).ifEmpty { "—" }), 12f, getColor(R.color.hint_text)), spaced(4))

        // Where free and paid models are mixed, one touch leaves only one kind.
        var only = 0
        val mixed = plan == Ai.PLAN_MIXED && found.any { it.free } && found.any { !it.free }
        val filters = LinearLayout(this)
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val scroller = ScrollView(this)
        scroller.addView(list)
        if (mixed) box.addView(filters, spaced(8))
        box.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300)))
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.ai_field_model) + "  ·  " + Ai.name(this))
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val wanted = typed.text.toString().trim()
                if (wanted.isNotEmpty()) {
                    Ai.setModel(this, wanted)
                    Toast.makeText(this, R.string.ai_saved, Toast.LENGTH_SHORT).show()
                }
            }
            .create()
        fun pick(choice: Ai.ModelChoice, free: Boolean) {
            Ai.setModel(this, choice.id)
            Toast.makeText(this, if (free) R.string.ai_saved else R.string.ai_saved_paid, Toast.LENGTH_LONG).show()
            dialog.dismiss()
        }
        fun fill() {
            val filter = typed.text.toString().trim()
            list.removeAllViews()
            val matching = found.filter { filter.isEmpty() || it.id.contains(filter, true) }
            fun section(title: String, colour: Int, models: List<Ai.ModelChoice>, free: Boolean) {
                if (models.isEmpty()) return
                val header = text(title + "  (" + models.size + ")", 12f, colour)
                header.setTypeface(header.typeface, Typeface.BOLD)
                header.setPadding(0, dp(10), 0, dp(2))
                list.addView(header)
                models.take(150).forEach { choice ->
                    val row = LinearLayout(this)
                    row.orientation = LinearLayout.VERTICAL
                    row.setPadding(0, dp(8), 0, dp(8))
                    row.addView(text(choice.id, 14f))
                    val cost = when {
                        plan == Ai.PLAN_FREE -> getString(R.string.ai_free_limited)
                        free -> getString(R.string.ai_free)
                        choice.price.isNotEmpty() -> getString(R.string.ai_paid_price, choice.price)
                        else -> getString(R.string.ai_paid)
                    }
                    row.addView(text(cost, 12f, colour))
                    row.setOnClickListener { pick(choice, free) }
                    list.addView(row)
                }
            }
            when (plan) {
                Ai.PLAN_FREE -> section(getString(R.string.ai_section_free_limited), green, matching, true)
                Ai.PLAN_PAID -> section(getString(R.string.ai_section_paid), orange, matching, false)
                else -> {
                    if (only != 2) section(getString(R.string.ai_section_free), green, matching.filter { it.free }, true)
                    if (only != 1) section(getString(R.string.ai_section_paid), orange, matching.filter { !it.free }, false)
                }
            }
        }
        if (mixed) {
            val names = intArrayOf(R.string.ai_filter_all, R.string.ai_section_free, R.string.ai_section_paid)
            val chips = names.map { text(getString(it), 13f) }
            fun paint() = chips.forEachIndexed { at, chip ->
                chip.setTextColor(getColor(if (at == only) R.color.accent else R.color.hint_text))
                chip.setTypeface(null, if (at == only) Typeface.BOLD else Typeface.NORMAL)
            }
            chips.forEachIndexed { at, chip ->
                chip.setPadding(0, dp(4), dp(18), dp(4))
                chip.setOnClickListener {
                    only = at
                    paint()
                    fill()
                }
                filters.addView(chip)
            }
            paint()
        }
        // Typing narrows the list; what is typed can also be kept as it is.
        typed.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = fill()
        })
        fill()
        dialog.show()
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

        attachedRow = LinearLayout(this)
        attachedRow.gravity = Gravity.CENTER_VERTICAL
        attachedRow.setBackgroundColor(getColor(R.color.bar))
        attachedRow.setPadding(dp(16), dp(8), dp(16), 0)
        attachedRow.visibility = android.view.View.GONE
        root.addView(attachedRow)

        val footer = LinearLayout(this)
        footer.gravity = Gravity.CENTER_VERTICAL
        footer.setBackgroundColor(getColor(R.color.bar))
        footer.setPadding(dp(4), dp(8), dp(8), dp(8))
        val attach = text("＋", 24f, getColor(R.color.accent))
        attach.gravity = Gravity.CENTER
        attach.contentDescription = getString(R.string.ai_image_add)
        attach.setOnClickListener { if (!busy) pickPictures.launch("image/*") }
        footer.addView(attach, LinearLayout.LayoutParams(dp(44), dp(44)))
        input = EditText(this)
        input.setHint(R.string.ai_hint)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.maxLines = 4
        footer.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        send = text(getString(R.string.ai_send), 15f, getColor(R.color.accent))
        send.setTypeface(send.typeface, Typeface.BOLD)
        send.setPadding(dp(14), dp(10), dp(12), dp(10))
        send.setOnClickListener {
            if (busy) {
                stopRequested = true
                send.alpha = 0.4f
            } else sendTyped()
        }
        footer.addView(send)
        root.addView(footer)
        setContentView(root)

        instructions = AiTools.instructions(Apps.label(this, targetPackage), targetPackage, patch.name)
        paintTitle()
        // The last conversation about this patch comes back; the others are under Menu > History.
        conversation = conversations().firstOrNull()?.name?.removeSuffix(".json") ?: System.currentTimeMillis().toString()
        restore()
        if (Ai.key(this).isEmpty()) askKey()
    }

    private fun sendTyped() {
        val typed = input.text.toString().trim()
        if ((typed.isEmpty() && attached.isEmpty()) || busy) return
        if (Ai.key(this).isEmpty()) {
            askKey()
            return
        }
        input.setText("")
        val pictures = attached.toList()
        attached.clear()
        paintAttached()
        val words = typed.ifEmpty { getString(R.string.ai_image_only) }
        pictures.forEach { picture(it.shown) }
        bubble(words, mine = true)
        if (pictures.isEmpty()) {
            messages.put(JSONObject().put("role", "user").put("content", words))
        } else {
            val parts = JSONArray().put(JSONObject().put("type", "text").put("text", words))
            pictures.forEach { parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", it.url))) }
            messages.put(JSONObject().put("role", "user").put("content", parts))
        }
        run(pictures.isNotEmpty())
    }

    /** Lets the model answer what the conversation ends with. */
    private fun run(withPictures: Boolean) {
        busy = true
        stopRequested = false
        send.setText(R.string.ai_stop)
        val waiting = note(getString(R.string.ai_thinking))
        val context = applicationContext
        val target = targetPackage
        Bg.run({ converse(context, target) }) { result ->
            busy = false
            if (isDestroyed) return@run
            send.setText(R.string.ai_send)
            send.alpha = 1f
            log.removeView(waiting)
            result.onSuccess { tools ->
                tools.proposals.forEach { propose(it) }
            }.onFailure {
                if (it is java.util.concurrent.CancellationException) note(getString(R.string.ai_stopped)) else {
                    note(explain(it))
                    if (withPictures) {
                        // Most likely a model that takes no pictures: the words stay, so the conversation goes on.
                        (messages.length() - 1 downTo 1).mapNotNull { at -> messages.optJSONObject(at) }
                            .filter { message -> message.optString("role") == "user" }.forEach { message -> dropPictures(message) }
                        note(getString(R.string.ai_image_failed))
                    }
                }
            }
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
            if (stopRequested) throw java.util.concurrent.CancellationException()
            // The bubble the answer is written into while it arrives; touched on the main thread only.
            var live: TextView? = null
            var shownAt = 0L
            val answer = Ai.chat(context, messages, definitions, onNotice = { notice ->
                main.post {
                    if (!isDestroyed) note(getString(if (notice == "no-tools") R.string.ai_no_tools else R.string.ai_free_router))
                }
            }, onText = { soFar ->
                val now = android.os.SystemClock.uptimeMillis()
                if (now - shownAt > 70) {
                    shownAt = now
                    main.post {
                        if (!isDestroyed) {
                            val view = live ?: bubble(soFar, mine = false).also { live = it }
                            view.text = soFar
                            scrollDown()
                        }
                    }
                }
            })
            messages.put(answer)
            val said = answer.optString("content").takeIf { !answer.isNull("content") }.orEmpty().trim()
            main.post {
                if (!isDestroyed) {
                    val view = live
                    if (view != null) {
                        if (said.isEmpty()) log.removeView(view) else view.text = said
                    } else if (said.isNotEmpty()) bubble(said, mine = false)
                }
            }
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
        val test = text(getString(R.string.ai_add_test), 14f, getColor(R.color.accent))
        test.setTypeface(test.typeface, Typeface.BOLD)
        test.setPadding(dp(20), dp(10), 0, dp(2))
        fun put(): Boolean {
            val patch = PatchStore.get(patchId) ?: return false
            val units = if (patch.units.any { it.signature == unit.signature }) {
                patch.units.map { if (it.signature == unit.signature) unit else it }
            } else patch.units + unit
            PatchStore.put(patch.copy(units = units))
            add.setText(R.string.ai_added)
            add.isEnabled = false
            add.alpha = 0.5f
            return true
        }
        add.setOnClickListener { put() }
        // Adds the unit and opens the app again, to see at once what it changed.
        test.setOnClickListener {
            if (put()) {
                // A patch that is switched off would make the test show nothing.
                PatchStore.get(patchId)?.takeIf { !it.enabled }?.let { PatchStore.put(it.copy(enabled = true)) }
                Restarter.restart(this, targetPackage, onlyIfRunning = false)
            }
        }
        val buttons = LinearLayout(this)
        buttons.addView(add)
        buttons.addView(test)
        card.addView(buttons)
        log.addView(card, spaced(8))
    }

    private fun bubble(words: String, mine: Boolean): TextView {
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
        return view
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
        const val MAX_PICTURES = 3
        const val MAX_PICTURE_SIDE = 1024
        const val KEPT_PICTURE_MESSAGES = 2
        const val MAX_TOOL_OUTPUT = 6000
        const val MAX_HISTORY_CHARS = 90_000
    }
}
