package app.flexdroid.ui

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.flexdroid.R
import app.flexdroid.data.Cloud
import app.flexdroid.data.PatchStore
import app.flexdroid.model.Patch
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/**
 * One patch of the cloud: who made it and for what, a button to get it, and three
 * tabs with its description, what people wrote about it and its numbers.
 */
class CloudPatchActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Themes.wrap(newBase))

    private lateinit var entry: Cloud.Entry
    private lateinit var body: LinearLayout
    private lateinit var getButton: TextView
    private lateinit var footer: LinearLayout
    private val tabs = ArrayList<TextView>()
    private var tab = 0

    /** Votes as shown; they follow the account's own vote without loading the list again. */
    private var works = 0L
    private var fails = 0L
    private var recent = ""
    private var myVote: Boolean? = null

    private val dates: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

    /** This patch as published for each version of the app, this one included. */
    private var variants: List<Cloud.Entry> = emptyList()
    private var versionLine: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pending = shown
        if (pending == null) {
            finish()
            return
        }
        entry = pending
        works = entry.works
        fails = entry.fails
        recent = entry.recent
        tab = savedInstanceState?.getInt(STATE_TAB) ?: 0

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true

        // Title bar: back on the left, the title in the middle, share on the right.
        val bar = android.widget.FrameLayout(this)
        bar.setBackgroundColor(getColor(R.color.bar))
        val barTitle = text(getString(R.string.cloud_patch_title), 17f)
        barTitle.setTypeface(barTitle.typeface, Typeface.BOLD)
        barTitle.gravity = Gravity.CENTER
        bar.addView(
            barTitle,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, dp(48)
            )
        )
        val back = text("‹", 30f, getColor(R.color.accent))
        back.gravity = Gravity.CENTER
        back.contentDescription = getString(R.string.cloud_back)
        back.setOnClickListener { finish() }
        bar.addView(back, android.widget.FrameLayout.LayoutParams(dp(52), dp(48), Gravity.START))
        val share = text(getString(R.string.cloud_share_button), 15f, getColor(R.color.accent))
        share.gravity = Gravity.CENTER
        share.setPadding(dp(14), 0, dp(16), 0)
        share.setOnClickListener { sharePatch() }
        bar.addView(
            share,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, dp(48), Gravity.END
            )
        )
        root.addView(bar)

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(20), dp(16), dp(20), dp(14))
        val icon = ImageView(this)
        runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(entry.packageName)) }
        head.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
        val names = LinearLayout(this)
        names.orientation = LinearLayout.VERTICAL
        names.setPadding(dp(14), 0, dp(8), 0)
        names.addView(text(Apps.label(this, entry.packageName), 13f, getColor(R.color.hint_text)))
        val title = text(entry.name, 18f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        names.addView(title)
        if (entry.author.isNotBlank()) {
            // The author's name opens their page, where they can be followed.
            val by = text(getString(R.string.by_author, entry.author), 13f, getColor(R.color.accent))
            by.setOnClickListener { ProfileActivity.open(this, entry.ownerUid, entry.author) }
            names.addView(by)
        }
        // The version of the app this entry was made on; a touch chooses another one.
        val version = text("", 13f, getColor(R.color.accent))
        version.setPadding(0, dp(2), 0, dp(2))
        version.setOnClickListener { chooseVersion() }
        names.addView(version)
        versionLine = version
        head.addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        // A small pill, like the "GET" of an app store.
        getButton = TextView(this)
        getButton.textSize = 13f
        getButton.setTypeface(getButton.typeface, Typeface.BOLD)
        getButton.isAllCaps = true
        getButton.setTextColor(0xFFFFFFFF.toInt())
        getButton.setBackgroundResource(R.drawable.bg_pill)
        getButton.setPadding(dp(18), dp(7), dp(18), dp(7))
        getButton.setOnClickListener { get() }
        head.addView(getButton)
        root.addView(head)

        // The three tabs as one rounded block with the chosen one raised.
        val strip = LinearLayout(this)
        strip.setBackgroundResource(R.drawable.bg_field)
        strip.setPadding(dp(3), dp(3), dp(3), dp(3))
        listOf(R.string.cloud_tab_description, R.string.cloud_comments, R.string.cloud_tab_info).forEachIndexed { index, label ->
            val view = text(getString(label), 14f)
            view.gravity = Gravity.CENTER
            view.setPadding(0, dp(7), 0, dp(7))
            view.setOnClickListener {
                tab = index
                render()
            }
            tabs += view
            strip.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val stripParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        stripParams.setMargins(dp(20), 0, dp(20), 0)
        root.addView(strip, stripParams)

        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(20), dp(16), dp(20), dp(24))
        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // Stays under the list: the field to write a comment.
        footer = LinearLayout(this)
        footer.gravity = Gravity.CENTER_VERTICAL
        footer.setBackgroundColor(getColor(R.color.bar))
        footer.setPadding(dp(16), dp(8), dp(8), dp(8))
        root.addView(footer)
        setContentView(root)

        render()
        variants = Cloud.variants(library, entry)
        paintVersion()
        if (library.isEmpty()) {
            // Opened from a link or a profile: the other versions are not known yet.
            Bg.run({ Cloud.list(applicationContext) }) { result ->
                if (isDestroyed) return@run
                result.onSuccess {
                    library = it
                    variants = Cloud.variants(it, entry)
                    paintVersion()
                }
            }
        }
        if (Cloud.uid(this) != null) {
            val context = applicationContext
            Bg.run({ Cloud.myVote(context, entry.id) }) { result ->
                if (isDestroyed) return@run
                myVote = result.getOrNull()
                if (tab == TAB_INFO) render()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, tab)
    }

    override fun onResume() {
        super.onResume()
        if (::getButton.isInitialized) paintButton()
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        // Opened from the button on a list row: go straight to the download.
        val wanted = autoGet
        autoGet = false
        if (wanted && savedInstanceState == null && !isFinishing) get()
    }

    private fun installedVersion(): String? =
        runCatching { packageManager.getPackageInfo(entry.packageName, 0).versionName }.getOrNull()

    private fun paintVersion() {
        val line = versionLine ?: return
        line.visibility = if (entry.appVersion.isBlank() && variants.size < 2) View.GONE else View.VISIBLE
        val shownVersion = entry.appVersion.ifBlank { "?" }
        line.text = if (variants.size > 1) getString(R.string.cloud_version_pick, shownVersion, variants.size)
        else getString(R.string.cloud_version_only, shownVersion)
        line.setTextColor(getColor(if (variants.size > 1) R.color.accent else R.color.hint_text))
        line.isClickable = variants.size > 1
    }

    /** "Choose version": the same patch as its author published it for other versions of the app. */
    private fun chooseVersion() {
        if (variants.size < 2) return
        val installed = installedVersion()
        val labels = variants.map { variant ->
            val name = variant.appVersion.ifBlank { "?" }
            val marks = listOfNotNull(
                if (variant.appVersion.isNotBlank() && variant.appVersion == installed) getString(R.string.cloud_version_installed) else null,
                if (PatchStore.all().any { it.sourceId == variant.id }) getString(R.string.cloud_version_downloaded) else null
            )
            if (marks.isEmpty()) name else name + "  ·  " + marks.joinToString(", ")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cloud_choose_version)
            .setSingleChoiceItems(labels.toTypedArray(), variants.indexOfFirst { it.id == entry.id }) { dialog, which ->
                dialog.dismiss()
                val chosen = variants[which]
                if (chosen.id != entry.id) {
                    shown = chosen
                    recreate()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun localCopy(): Patch? = PatchStore.all().firstOrNull { it.sourceId == entry.id }

    private fun paintButton() {
        val local = localCopy()
        getButton.setText(
            when {
                local == null -> R.string.cloud_download
                entry.updatedAt > local.sourceStamp -> R.string.cloud_update
                else -> R.string.cloud_open
            }
        )
    }

    private fun render() {
        paintButton()
        tabs.forEachIndexed { index, view ->
            view.setTextColor(getColor(if (index == tab) R.color.accent else R.color.hint_text))
            view.setTypeface(null, if (index == tab) Typeface.BOLD else Typeface.NORMAL)
            if (index == tab) view.setBackgroundResource(R.drawable.bg_segment) else view.background = null
        }
        body.removeAllViews()
        footer.removeAllViews()
        footer.visibility = if (tab == TAB_COMMENTS) View.VISIBLE else View.GONE
        when (tab) {
            TAB_COMMENTS -> renderComments()
            TAB_INFO -> renderInfo()
            else -> renderDescription()
        }
    }

    private fun renderDescription() {
        body.addView(
            text(entry.description.ifBlank { getString(R.string.cloud_no_description) }, 15f),
            spaced(0)
        )
        if (entry.units > 0) {
            body.addView(text(getString(R.string.unit_count, entry.units), 14f, getColor(R.color.hint_text)), spaced(16))
        }
        versionNote().takeIf { it.isNotEmpty() }?.let {
            body.addView(text(it, 14f, getColor(R.color.hint_text)), spaced(6))
        }
        if (entry.hasCode) body.addView(text(getString(R.string.cloud_code_warning), 14f), spaced(16))
        body.addView(
            text(getString(R.string.cloud_download_rules, Cloud.DOWNLOADS_PER_DAY), 13f, getColor(R.color.hint_text)),
            spaced(20)
        )
    }

    /** How the version the patch was made on compares with the one on this device. */
    private fun versionNote(): String {
        val installed = runCatching { packageManager.getPackageInfo(entry.packageName, 0).versionName }.getOrNull()
        return when {
            installed == null -> getString(R.string.cloud_not_installed)
            entry.appVersion.isBlank() -> ""
            installed == entry.appVersion -> getString(R.string.cloud_version_same, installed)
            else -> getString(R.string.cloud_version_differs, installed, entry.appVersion)
        }
    }

    private fun renderInfo() {
        // Two plain halves with a line between them; the account's own vote is coloured.
        val votes = LinearLayout(this)
        votes.gravity = Gravity.CENTER_VERTICAL
        fun voteButton(label: Int, side: Boolean): TextView {
            val view = text(getString(label), 16f, if (myVote == side) getColor(R.color.accent) else null)
            view.gravity = Gravity.CENTER
            view.setTypeface(null, if (myVote == side) Typeface.BOLD else Typeface.NORMAL)
            view.setPadding(0, dp(10), 0, dp(10))
            view.setOnClickListener { vote(side) }
            return view
        }
        votes.addView(voteButton(R.string.vote_works, true), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val middle = View(this)
        middle.setBackgroundColor(getColor(R.color.outline))
        votes.addView(middle, LinearLayout.LayoutParams(dp(1), dp(24)))
        votes.addView(voteButton(R.string.vote_fails, false), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(votes, spaced(0))
        val under = View(this)
        under.setBackgroundColor(getColor(R.color.outline))
        val underParams = spaced(4)
        underParams.height = dp(1)
        body.addView(under, underParams)

        fun meter(label: String, percent: Int) {
            val summary = text(label, 14f)
            summary.gravity = Gravity.CENTER
            body.addView(summary, spaced(14))
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            bar.max = 100
            bar.progress = percent
            bar.progressTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.good))
            bar.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.outline))
            body.addView(bar, spaced(2))
        }
        val total = works + fails
        if (total > 0) meter(getString(R.string.vote_summary, (works * 100 / total).toInt(), total), (works * 100 / total).toInt())
        else body.addView(text(getString(R.string.vote_none), 14f, getColor(R.color.hint_text)).apply { gravity = Gravity.CENTER }, spaced(14))
        if (recent.isNotEmpty()) {
            val recentPercent = recent.count { it == '1' } * 100 / recent.length
            meter(getString(R.string.vote_recent, recentPercent, recent.length), recentPercent)
        }
        body.addView(View(this), spaced(10))

        fun row(label: Int, value: String) {
            // Label, a dotted leader, value.
            val line = LinearLayout(this)
            line.gravity = Gravity.CENTER_VERTICAL
            line.addView(text(getString(label), 14f, getColor(R.color.hint_text)))
            val dots = View(this)
            dots.setBackgroundResource(R.drawable.dotted_line)
            // Dashed lines are only drawn without hardware acceleration.
            dots.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            val dotsParams = LinearLayout.LayoutParams(0, dp(3), 1f)
            dotsParams.setMargins(dp(8), dp(4), dp(8), 0)
            line.addView(dots, dotsParams)
            line.addView(text(value, 14f))
            body.addView(line, spaced(14))
        }
        row(R.string.info_downloads, entry.downloads.toString())
        if (entry.updatedAt > 0) row(R.string.info_updated, dates.format(Date(entry.updatedAt)))
        if (entry.createdAt > 0) row(R.string.info_created, dates.format(Date(entry.createdAt)))
        if (entry.appVersion.isNotBlank()) row(R.string.info_made_on, entry.appVersion)
        runCatching { packageManager.getPackageInfo(entry.packageName, 0).versionName }.getOrNull()
            ?.let { row(R.string.info_installed, it) }

        val mine = entry.ownerUid.isNotEmpty() && entry.ownerUid == Cloud.uid(this)
        val action = text(
            getString(if (mine) R.string.cloud_remove else R.string.cloud_report), 15f, getColor(R.color.accent)
        )
        action.setPadding(0, dp(8), 0, dp(8))
        action.setOnClickListener { if (mine) confirmRemove() else askReport() }
        body.addView(action, spaced(20))

        if (entry.status.isNotEmpty()) {
            val approved = entry.status == "approved"
            val decided = text(
                getString(if (approved) R.string.mod_approved else R.string.mod_rejected, entry.statusBy) +
                    if (entry.statusNote.isBlank()) "" else "\n" + entry.statusNote,
                14f, if (approved) getColor(R.color.good) else 0xFFE5484D.toInt()
            )
            body.addView(decided, spaced(8))
        }
        if (Cloud.isModerator(this)) {
            val context = applicationContext
            fun decide(approve: Boolean, note: String) {
                Bg.run({ Cloud.moderate(context, entry.id, approve, note) }) { done ->
                    if (isDestroyed) return@run
                    if (done.isSuccess) {
                        CloudPanel.stale = true
                        toast(getString(if (approve) R.string.mod_done_approved else R.string.mod_done_rejected))
                        finish()
                    } else toast(CloudText.of(this, done.exceptionOrNull()))
                }
            }
            val approve = text(getString(R.string.mod_approve), 15f, getColor(R.color.good))
            approve.setPadding(0, dp(8), 0, dp(8))
            approve.setOnClickListener { decide(true, "") }
            body.addView(approve, spaced(12))
            val reject = text(getString(R.string.mod_reject), 15f, 0xFFE5484D.toInt())
            reject.setPadding(0, dp(8), 0, dp(8))
            reject.setOnClickListener {
                val reason = EditText(this)
                reason.setHint(R.string.mod_reason)
                val holder = android.widget.FrameLayout(this)
                holder.setPadding(dp(20), dp(8), dp(20), 0)
                holder.addView(reason)
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.mod_reject)
                    .setView(holder)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> decide(false, reason.text.toString().trim()) }
                    .show()
            }
            body.addView(reject, spaced(4))
        }
    }

    private fun vote(side: Boolean) {
        if (Cloud.uid(this) == null) {
            toast(getString(R.string.err_not_signed_in_vote))
            return
        }
        if (myVote == side) return
        val context = applicationContext
        Bg.run({ Cloud.vote(context, entry.id, side) }) { result ->
            if (isDestroyed) return@run
            if (result.isFailure) {
                val error = result.exceptionOrNull()
                // The rules only take votes from accounts that downloaded the patch.
                toast(
                    if (error?.message == "PERMISSION_DENIED") getString(R.string.err_vote_needs_download)
                    else CloudText.of(this, error)
                )
                return@run
            }
            val before = result.getOrNull()
            if (before != side) {
                if (side) works++ else fails++
                if (before != null) { if (side) fails-- else works-- }
                // Only a first vote enters the newest votes.
                else recent = ((if (side) "1" else "0") + recent).take(10)
            }
            myVote = side
            CloudPanel.stale = true
            if (tab == TAB_INFO) render()
        }
    }

    private fun renderComments() {
        val state = text(getString(R.string.cloud_loading), 14f, getColor(R.color.hint_text))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.addView(state)
        body.addView(list)

        // As in Flex, the line at the bottom opens a sheet of its own to write in.
        val write = text(getString(R.string.comment_hint), 15f, getColor(R.color.hint_text))
        write.setPadding(dp(4), dp(12), dp(4), dp(12))
        footer.addView(write, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val context = applicationContext
        val me = Cloud.uid(this)
        /** The comment whose buttons are open; a tap on a comment shows them, as in Flex. */
        val opened = HashSet<String>()
        var likes: Map<String, Int> = emptyMap()
        var loaded: List<Cloud.Comment> = emptyList()
        /** Profile photos of the commenters; null for an account that has none. */
        val photos: MutableMap<String, android.graphics.Bitmap?> = java.util.Collections.synchronizedMap(HashMap())
        var reload: () -> Unit = {}

        /** The sheet where a comment, or the answer to one, is written and sent. */
        fun answer(comment: Cloud.Comment?) {
            if (me == null) {
                toast(getString(R.string.err_not_signed_in_comment))
                return
            }
            val input = EditText(this)
            input.setBackgroundResource(R.drawable.bg_field)
            input.setPadding(dp(14), dp(10), dp(14), dp(10))
            input.minLines = 5
            input.gravity = Gravity.TOP
            input.textSize = 16f
            input.hint = if (comment == null) getString(R.string.comment_hint)
            else getString(R.string.comment_reply_hint, comment.author.ifBlank { "?" })
            val holder = android.widget.FrameLayout(this)
            holder.setPadding(dp(20), dp(10), dp(20), 0)
            holder.addView(input)
            val sheet = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(if (comment == null) R.string.comment_new else R.string.comment_reply_title)
                .setView(holder)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.comment_send, null)
                .show()
            input.requestFocus()
            sheet.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            val send = sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            send.setOnClickListener {
                val written = input.text.toString().trim()
                if (written.isEmpty()) return@setOnClickListener
                send.isEnabled = false
                sheet.setTitle(R.string.comment_sending)
                Bg.run({ Cloud.addComment(context, entry.id, written, comment?.id.orEmpty()) }) { result ->
                    if (isDestroyed) return@run
                    if (result.isSuccess) {
                        sheet.dismiss()
                        reload()
                    } else {
                        send.isEnabled = true
                        sheet.setTitle(if (comment == null) R.string.comment_new else R.string.comment_reply_title)
                        toast(CloudText.of(this, result.exceptionOrNull()))
                    }
                }
            }
        }
        write.setOnClickListener { answer(null) }

        fun act(work: () -> Unit) {
            if (me == null) {
                toast(getString(R.string.err_not_signed_in_comment))
                return
            }
            Bg.run(work) { done ->
                if (isDestroyed) return@run
                if (done.isSuccess) reload() else toast(CloudText.of(this, done.exceptionOrNull()))
            }
        }

        fun draw() {
            list.removeAllViews()
            // A comment taken back is seen only by who wrote it, who can put it back.
            val seen = loaded.filter { !it.deleted || it.uid == me }
            if (seen.isEmpty()) {
                state.text = getString(R.string.comments_empty)
                list.addView(state)
                return
            }
            val ids = seen.map { it.id }.toSet()
            val answers = seen.filter { it.parent in ids }.sortedBy { it.createdAt }.groupBy { it.parent }

            fun add(comment: Cloud.Comment, depth: Int) {
                val box = LinearLayout(this)
                box.orientation = LinearLayout.VERTICAL
                box.setPadding(dp(12 * depth.coerceAtMost(4)), 0, 0, 0)
                // Whoever writes a comment gives it its first point, as in Flex.
                val score = comment.points + 1
                val head = text(
                    listOfNotNull(
                        "\u2714 " + comment.author.ifBlank { "?" },
                        if (comment.createdAt > 0) dates.format(Date(comment.createdAt)) else null,
                        getString(R.string.comment_points, score),
                        if (comment.deleted) getString(R.string.comment_deleted) else null
                    ).joinToString(" \u2022 "),
                    12f,
                    // The patch's author stands out among the commenters.
                    getColor(if (comment.uid == entry.ownerUid) R.color.accent else R.color.hint_text)
                )
                // The writer's photo, or the first letter of the name on a disc.
                val face: View = photos[comment.uid]?.let { bitmap ->
                    android.widget.ImageView(this).apply {
                        setImageBitmap(bitmap)
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: android.graphics.Outline) =
                                outline.setOval(0, 0, view.width, view.height)
                        }
                        clipToOutline = true
                    }
                } ?: text(comment.author.take(1).uppercase().ifBlank { "?" }, 12f).apply {
                    gravity = Gravity.CENTER
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(getColor(R.color.hint_text) and 0x55FFFFFF)
                    }
                }
                val top = LinearLayout(this)
                top.gravity = Gravity.CENTER_VERTICAL
                face.setOnClickListener { ProfileActivity.open(this, comment.uid, comment.author) }
                top.addView(face, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
                top.addView(head)
                box.addView(top)
                val words = text(comment.text, 15f)
                words.setPadding(0, dp(2), 0, dp(10))
                if (comment.deleted) {
                    words.alpha = 0.45f
                    words.paintFlags = words.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                }
                box.addView(words)

                if (comment.id in opened) {
                    val mine = likes[comment.id] ?: 0
                    val bar = LinearLayout(this)
                    bar.gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    fun button(label: CharSequence, color: Int, strong: Boolean = true, onClick: (() -> Unit)? = null) {
                        val view = text(label, 15f, getColor(color))
                        view.setTypeface(view.typeface, Typeface.BOLD)
                        view.alpha = if (strong) 1f else 0.4f
                        view.setPadding(dp(14), dp(4), dp(4), dp(12))
                        if (onClick != null) view.setOnClickListener { onClick() }
                        bar.addView(view)
                    }
                    if (comment.uid == me) {
                        button(
                            getString(if (comment.deleted) R.string.comment_restore else R.string.comment_delete),
                            R.color.hint_text
                        ) { act { Cloud.setCommentDeleted(context, entry.id, comment.id, !comment.deleted) } }
                    }
                    button("\u21A9", R.color.hint_text) { answer(comment) }
                    // Tapping the side already chosen takes the point back.
                    fun point(side: Int) {
                        if (comment.uid == me) toast(getString(R.string.comment_own))
                        else act { Cloud.voteComment(context, entry.id, comment.id, if (mine == side) 0 else side, mine) }
                    }
                    button(score.toString(), if (mine != 0) R.color.accent else R.color.hint_text)
                    button("\uD83D\uDC4D", R.color.accent, strong = mine == 1) { point(1) }
                    button("\uD83D\uDC4E", R.color.accent, strong = mine == -1) { point(-1) }
                    box.addView(bar)
                }
                box.setOnClickListener {
                    if (!opened.add(comment.id)) opened.remove(comment.id)
                    draw()
                }
                list.addView(box)
                answers[comment.id]?.forEach { add(it, depth + 1) }
            }
            seen.filter { it.parent !in ids }.forEach { add(it, 0) }
        }

        reload = {
            Bg.run({
                val comments = Cloud.comments(entry.id)
                val given: Map<String, Int> = if (me == null) emptyMap()
                else runCatching { Cloud.myLikes(context, entry.id, comments.map { it.id }) }.getOrDefault(emptyMap())
                comments.map { it.uid }.distinct().filter { it.isNotEmpty() && it !in photos }.take(MAX_PHOTOS).forEach { uid ->
                    val bytes = runCatching {
                        android.util.Base64.decode(Cloud.avatar(uid).orEmpty(), android.util.Base64.DEFAULT)
                    }.getOrNull()
                    val bitmap = bytes?.takeIf { it.isNotEmpty() }
                        ?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
                    photos[uid] = bitmap
                }
                comments to given
            }) { result ->
                if (!isDestroyed && tab == TAB_COMMENTS && list.parent != null) {
                    val answer = result.getOrNull()
                    if (answer == null) {
                        list.removeAllViews()
                        state.text = CloudText.of(this, result.exceptionOrNull())
                        list.addView(state)
                    } else {
                        loaded = answer.first
                        likes = answer.second
                        draw()
                    }
                }
            }
        }
        reload()
    }

    /** Downloads the patch, brings the local copy up to date, or opens the copy that is current. */
    private fun get() {
        val local = localCopy()
        if (local != null && entry.updatedAt <= local.sourceStamp) {
            openPatch(local.id)
            return
        }
        if (Cloud.uid(this) == null) {
            toast(getString(R.string.err_not_signed_in_download))
            return
        }
        getButton.isEnabled = false
        val context = applicationContext
        Bg.run({ Cloud.download(context, entry) }) { result ->
            if (isDestroyed) return@run
            getButton.isEnabled = true
            val download = result.getOrNull()
            val patch = download?.let { Patch.importFromJson(it.json, UUID.randomUUID().toString()) }
            if (download == null || patch == null) {
                toast(if (result.isFailure) CloudText.of(this, result.exceptionOrNull()) else getString(R.string.import_failed))
                if (result.exceptionOrNull()?.message == Cloud.GONE) {
                    // Removed while this screen was open: go back to a fresh list.
                    CloudPanel.stale = true
                    finish()
                }
                return@run
            }
            if (local != null) {
                // The local copy keeps its place, its colour and its switch.
                PatchStore.put(
                    local.copy(
                        name = patch.name, description = patch.description, author = patch.author,
                        units = patch.units, needsRestart = patch.needsRestart, sourceStamp = entry.updatedAt
                    )
                )
                toast(getString(R.string.cloud_updated))
                paintButton()
                autoRepair(local.id)
            } else {
                // A downloaded patch arrives switched off; the user turns it on after looking at it.
                // One's own patch coming back stays tied to its entry, so publishing updates it.
                val mine = entry.ownerUid.isNotEmpty() && entry.ownerUid == Cloud.uid(this)
                val saved = patch.copy(
                    enabled = false, sourceId = entry.id, sourceStamp = entry.updatedAt,
                    cloudId = if (mine) entry.id else ""
                )
                PatchStore.put(saved)
                autoRepair(saved.id)
                CloudPanel.stale = true
                val left = download.leftToday
                toast(
                    if (left == null) getString(R.string.cloud_downloaded)
                    else getString(R.string.cloud_downloaded_left, left)
                )
                openPatch(saved.id)
            }
        }
    }

    /** A patch made on another version of the app: its units are pointed at the installed one. */
    private fun autoRepair(patchId: String) {
        val context = applicationContext
        Bg.run({ app.flexdroid.dex.AutoRepair.run(context, patchId) }) { result ->
            val outcome = result.getOrNull() ?: return@run
            val text = when {
                outcome.moved > 0 && outcome.left > 0 -> context.getString(R.string.auto_repair_some, outcome.moved, outcome.left)
                outcome.moved > 0 -> context.resources.getQuantityString(R.plurals.auto_repair_moved, outcome.moved, outcome.moved)
                outcome.left > 0 -> context.resources.getQuantityString(R.plurals.auto_repair_left, outcome.left, outcome.left)
                else -> return@run
            }
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Tells someone about the patch: its name, app and where to get FlexDroid. */
    private fun sharePatch() {
        val message = getString(
            R.string.cloud_share_text, entry.name, Apps.label(this, entry.packageName),
            "https://flexdroid.web.app/p/${entry.id}"
        )
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message),
                getString(R.string.cloud_share_button)
            )
        )
    }

    private fun openPatch(id: String) =
        startActivity(Intent(this, PatchActivity::class.java).putExtra(Extras.PATCH_ID, id))

    private fun askReport() {
        if (Cloud.uid(this) == null) {
            toast(getString(R.string.err_not_signed_in))
            return
        }
        val input = EditText(this)
        input.setHint(R.string.cloud_report_hint)
        input.maxLines = 4
        val container = LinearLayout(this)
        container.setPadding(dp(20), dp(10), dp(20), 0)
        container.addView(
            input,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cloud_report)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.cloud_report) { _, _ ->
                val context = applicationContext
                val reason = input.text.toString().trim()
                Bg.run({ Cloud.report(context, entry.id, reason) }) { result ->
                    if (isDestroyed) return@run
                    toast(
                        if (result.isSuccess) getString(R.string.cloud_reported)
                        else CloudText.of(this, result.exceptionOrNull())
                    )
                }
            }
            .show()
    }

    private fun confirmRemove() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cloud_remove)
            .setMessage(getString(R.string.cloud_remove_message, entry.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.cloud_remove) { _, _ ->
                val context = applicationContext
                Bg.run({ Cloud.delete(context, entry.id) }) { result ->
                    if (isDestroyed) return@run
                    if (result.isSuccess) {
                        CloudPanel.stale = true
                        finish()
                    } else {
                        toast(CloudText.of(this, result.exceptionOrNull()))
                    }
                }
            }
            .show()
    }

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

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val STATE_TAB = "tab"
        private const val MAX_PHOTOS = 20
        private const val TAB_COMMENTS = 1
        private const val TAB_INFO = 2

        /** The entry to show; set by the list just before the screen is opened. */
        var shown: Cloud.Entry? = null

        /** The library as last loaded, to find the other versions of the patch shown. */
        @Volatile
        var library: List<Cloud.Entry> = emptyList()

        /** Set with [shown] when the screen should start the download by itself. */
        var autoGet = false
    }
}
