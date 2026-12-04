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
import com.google.android.material.button.MaterialButton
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

    private lateinit var entry: Cloud.Entry
    private lateinit var body: LinearLayout
    private lateinit var getButton: MaterialButton
    private val tabs = ArrayList<TextView>()
    private var tab = 0

    /** Votes as shown; they follow the account's own vote without loading the list again. */
    private var works = 0L
    private var fails = 0L
    private var recent = ""
    private var myVote: Boolean? = null

    private val dates: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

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

        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(8), dp(8), dp(16), dp(4))
        val back = text(getString(R.string.cloud_back), 16f, getColor(R.color.accent))
        back.setPadding(dp(12), dp(8), dp(12), dp(8))
        back.setOnClickListener { finish() }
        bar.addView(back)
        root.addView(bar)

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(20), dp(4), dp(20), dp(12))
        val icon = ImageView(this)
        runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(entry.packageName)) }
        head.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
        val names = LinearLayout(this)
        names.orientation = LinearLayout.VERTICAL
        names.setPadding(dp(14), 0, dp(8), 0)
        names.addView(text(Apps.label(this, entry.packageName), 13f, getColor(R.color.hint_text)))
        val title = text(entry.name, 18f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        names.addView(title)
        if (entry.author.isNotBlank()) {
            names.addView(text(getString(R.string.by_author, entry.author), 13f, getColor(R.color.hint_text)))
        }
        head.addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        getButton = MaterialButton(this)
        getButton.setOnClickListener { get() }
        head.addView(getButton)
        root.addView(head)

        val strip = LinearLayout(this)
        strip.setPadding(dp(12), 0, dp(12), 0)
        listOf(R.string.cloud_tab_description, R.string.cloud_comments, R.string.cloud_tab_info).forEachIndexed { index, label ->
            val view = text(getString(label), 15f)
            view.gravity = Gravity.CENTER
            view.setPadding(0, dp(12), 0, dp(12))
            view.setOnClickListener {
                tab = index
                render()
            }
            tabs += view
            strip.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(strip)
        val line = View(this)
        line.setBackgroundColor(getColor(R.color.outline))
        root.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))

        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(20), dp(16), dp(20), dp(24))
        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        render()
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
        }
        body.removeAllViews()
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
        val votes = LinearLayout(this)
        fun voteButton(label: Int, side: Boolean): MaterialButton {
            val chosen = myVote == side
            val button = MaterialButton(
                this, null,
                if (chosen) com.google.android.material.R.attr.materialButtonStyle
                else com.google.android.material.R.attr.materialButtonOutlinedStyle
            )
            button.setText(label)
            button.setOnClickListener { vote(side) }
            return button
        }
        val worksParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        worksParams.marginEnd = dp(8)
        votes.addView(voteButton(R.string.vote_works, true), worksParams)
        votes.addView(voteButton(R.string.vote_fails, false), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(votes, spaced(0))

        val total = works + fails
        val percent = if (total > 0) (works * 100 / total).toInt() else 0
        val summary = text(
            if (total > 0) getString(R.string.vote_summary, percent, total) else getString(R.string.vote_none), 14f
        )
        summary.gravity = Gravity.CENTER
        body.addView(summary, spaced(14))
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100
        bar.progress = percent
        body.addView(bar, spaced(4))
        if (recent.isNotEmpty()) {
            val recentPercent = recent.count { it == '1' } * 100 / recent.length
            val recentSummary = text(getString(R.string.vote_recent, recentPercent, recent.length), 14f)
            recentSummary.gravity = Gravity.CENTER
            body.addView(recentSummary, spaced(12))
            val recentBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            recentBar.max = 100
            recentBar.progress = recentPercent
            body.addView(recentBar, spaced(4))
        }

        fun row(label: Int, value: String) {
            val line = LinearLayout(this)
            line.addView(
                text(getString(label), 14f, getColor(R.color.hint_text)),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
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

        val input = EditText(this)
        input.setBackgroundResource(R.drawable.bg_field)
        input.setPadding(dp(12), dp(10), dp(12), dp(10))
        input.setHint(R.string.comment_hint)
        input.maxLines = 4
        body.addView(input, spaced(12))
        val send = MaterialButton(this)
        send.setText(R.string.comment_send)
        body.addView(send, spaced(8))

        val context = applicationContext
        val me = Cloud.uid(this)
        fun load() {
            Bg.run({ Cloud.comments(entry.id) }) { result ->
                if (isDestroyed || tab != TAB_COMMENTS || list.parent == null) return@run
                list.removeAllViews()
                val comments = result.getOrNull()
                if (comments == null || comments.isEmpty()) {
                    state.text = if (comments == null) CloudText.of(this, result.exceptionOrNull())
                    else getString(R.string.comments_empty)
                    list.addView(state)
                    return@run
                }
                for (comment in comments) {
                    val removable = me != null && (comment.uid == me || entry.ownerUid == me)
                    val head = text(
                        listOfNotNull(
                            comment.author.ifBlank { "?" },
                            if (comment.createdAt > 0) dates.format(Date(comment.createdAt)) else null,
                            if (removable) getString(R.string.comment_tap_delete) else null
                        ).joinToString(" · "),
                        12f,
                        // The patch's author stands out among the commenters.
                        getColor(if (comment.uid == entry.ownerUid) R.color.accent else R.color.hint_text)
                    )
                    if (removable) {
                        head.setOnClickListener {
                            Bg.run({ Cloud.deleteComment(context, entry.id, comment.id) }) { done ->
                                if (isDestroyed) return@run
                                if (done.isSuccess) load() else toast(CloudText.of(this, done.exceptionOrNull()))
                            }
                        }
                    }
                    val points = text(getString(R.string.comment_points, comment.points), 12f, getColor(R.color.accent))
                    points.setPadding(dp(12), dp(4), 0, dp(4))
                    points.setOnClickListener {
                        if (me == null) {
                            toast(getString(R.string.err_not_signed_in_comment))
                            return@setOnClickListener
                        }
                        Bg.run({ Cloud.likeComment(context, entry.id, comment.id) }) { done ->
                            if (isDestroyed) return@run
                            when {
                                done.isFailure -> toast(CloudText.of(this, done.exceptionOrNull()))
                                done.getOrNull() == true -> load()
                                else -> toast(getString(R.string.comment_point_given))
                            }
                        }
                    }
                    val top = LinearLayout(this)
                    top.gravity = Gravity.CENTER_VERTICAL
                    top.addView(head, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    top.addView(points)
                    list.addView(top)
                    val words = text(comment.text, 15f)
                    words.setPadding(0, 0, 0, dp(14))
                    list.addView(words)
                }
            }
        }
        load()
        send.setOnClickListener {
            val written = input.text.toString().trim()
            if (written.isEmpty()) return@setOnClickListener
            if (me == null) {
                toast(getString(R.string.err_not_signed_in_comment))
                return@setOnClickListener
            }
            send.isEnabled = false
            Bg.run({ Cloud.addComment(context, entry.id, written) }) { result ->
                if (isDestroyed) return@run
                send.isEnabled = true
                if (result.isSuccess) {
                    input.setText("")
                    load()
                } else {
                    toast(CloudText.of(this, result.exceptionOrNull()))
                }
            }
        }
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
            } else {
                // A downloaded patch arrives switched off; the user turns it on after looking at it.
                // One's own patch coming back stays tied to its entry, so publishing updates it.
                val mine = entry.ownerUid.isNotEmpty() && entry.ownerUid == Cloud.uid(this)
                val saved = patch.copy(
                    enabled = false, sourceId = entry.id, sourceStamp = entry.updatedAt,
                    cloudId = if (mine) entry.id else ""
                )
                PatchStore.put(saved)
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
        private const val TAB_COMMENTS = 1
        private const val TAB_INFO = 2

        /** The entry to show; set by the list just before the screen is opened. */
        var shown: Cloud.Entry? = null
    }
}
