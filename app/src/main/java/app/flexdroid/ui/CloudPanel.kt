package app.flexdroid.ui

import android.app.Activity
import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.flexdroid.R
import app.flexdroid.data.Cloud
import app.flexdroid.data.PatchStore
import app.flexdroid.model.Patch
import java.util.UUID

/**
 * The cloud tab: patches shared by other people, to look at and download.
 * It opens on the list of apps; an app opens its patches. Searching, or asking
 * for one's own patches, lists patches directly.
 */
class CloudPanel(
    private val activity: Activity,
    list: RecyclerView,
    private val status: TextView,
    search: EditText,
    filters: LinearLayout
) {
    /** What the "all apps" line at the top of an app's patches carries. */
    private object Back

    private val adapter = RowAdapter(onClick = { row -> open(row.payload) })
    private var entries: List<Cloud.Entry> = emptyList()
    private var query = ""
    private var loading = false
    private var loadedOnce = false

    /** The app whose patches are listed, or null on the list of apps. */
    private var app: String? = null
    private var installedOnly = false
    private var mineOnly = false
    private var recentFirst = false

    private val installedChip = chip(filters, R.string.cloud_filter_installed) {
        installedOnly = !installedOnly
        render()
    }
    private val mineChip = chip(filters, R.string.cloud_filter_mine) {
        mineOnly = !mineOnly
        render()
    }
    private val sortChip = chip(filters, R.string.cloud_sort_popular) {
        recentFirst = !recentFirst
        render()
    }

    init {
        list.layoutManager = LinearLayoutManager(activity)
        list.adapter = adapter
        list.clipToOutline = true
        val divider = DividerItemDecoration(activity, DividerItemDecoration.VERTICAL)
        activity.getDrawable(R.drawable.divider)?.let { divider.setDrawable(it) }
        list.addItemDecoration(divider)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty().trim()
                render()
            }
        })
        paintChips()
    }

    private fun chip(parent: LinearLayout, text: Int, onClick: () -> Unit): TextView {
        val density = activity.resources.displayMetrics.density
        val view = TextView(activity)
        view.setText(text)
        view.textSize = 13f
        view.gravity = Gravity.CENTER
        view.setBackgroundResource(R.drawable.bg_field)
        view.setPadding((14 * density).toInt(), (7 * density).toInt(), (14 * density).toInt(), (7 * density).toInt())
        view.setOnClickListener { onClick() }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.marginEnd = (8 * density).toInt()
        parent.addView(view, params)
        return view
    }

    private fun paintChips() {
        val on = activity.getColor(R.color.accent)
        val off = activity.getColor(R.color.hint_text)
        installedChip.setTextColor(if (installedOnly) on else off)
        mineChip.setTextColor(if (mineOnly) on else off)
        sortChip.setTextColor(on)
        sortChip.setText(if (recentFirst) R.string.cloud_sort_recent else R.string.cloud_sort_popular)
    }

    /** Loads the list the first time the tab is opened. */
    fun open() {
        if (!loadedOnce) refresh() else render()
    }

    /** Leaves an app's patches for the list of apps. False when already there. */
    fun back(): Boolean {
        if (app == null) return false
        app = null
        render()
        return true
    }

    fun refresh() {
        if (loading) return
        loading = true
        status.setText(R.string.cloud_loading)
        val context = activity.applicationContext
        Bg.run({ Cloud.list(context) }) { result ->
            loading = false
            if (activity.isDestroyed) return@run
            result.onSuccess {
                loadedOnce = true
                entries = it
                render()
            }.onFailure {
                status.text = CloudText.of(activity, it)
            }
        }
    }

    /** The local copy of a patch downloaded from the library, if it is still there. */
    private fun localCopy(entry: Cloud.Entry): Patch? = PatchStore.all().firstOrNull { it.sourceId == entry.id }

    private fun hasUpdate(entry: Cloud.Entry): Boolean =
        localCopy(entry)?.let { entry.updatedAt > it.sourceStamp } == true

    private fun render() {
        paintChips()
        val me = Cloud.uid(activity)
        val visible = entries.filter { entry ->
            val mine = me != null && entry.ownerUid == me
            // Patches reported by several accounts leave the list; their owner still sees them.
            (mine || entry.reports < Cloud.REPORT_LIMIT) &&
                (!mineOnly || mine) &&
                (!installedOnly || Apps.isInstalled(activity, entry.packageName)) &&
                (query.isEmpty() || entry.name.contains(query, true) || entry.packageName.contains(query, true) ||
                    entry.author.contains(query, true) ||
                    Apps.label(activity, entry.packageName).contains(query, true))
        }
        val order = if (recentFirst) compareByDescending<Cloud.Entry> { it.updatedAt }
        else compareByDescending<Cloud.Entry> { it.downloads }.thenByDescending { it.updatedAt }

        val rows = ArrayList<Row>()
        val byApp = query.isEmpty() && !mineOnly && app == null
        if (byApp) {
            // New versions of patches already downloaded come first.
            visible.filter { hasUpdate(it) }.sortedWith(order).forEach { rows += patchRow(it, withApp = true) }
            val groups = visible.groupBy { it.packageName }.entries.sortedWith(
                if (recentFirst) compareByDescending<Map.Entry<String, List<Cloud.Entry>>> { group ->
                    group.value.maxOf { it.updatedAt }
                } else compareByDescending { group -> group.value.sumOf { it.downloads } }
            )
            for ((packageName, patches) in groups) {
                rows += Row(
                    title = Apps.label(activity, packageName),
                    subtitle = packageName,
                    extra = activity.getString(
                        R.string.cloud_app_summary, patches.size, patches.sumOf { it.downloads }
                    ),
                    iconPackage = packageName,
                    chevron = true,
                    dim = !Apps.isInstalled(activity, packageName),
                    payload = packageName
                )
            }
        } else {
            val current = app
            if (current != null && query.isEmpty() && !mineOnly) {
                rows += Row(
                    title = activity.getString(R.string.cloud_all_apps),
                    titleColor = activity.getColor(R.color.accent),
                    payload = Back
                )
            }
            val shown = if (current != null && query.isEmpty() && !mineOnly) {
                visible.filter { it.packageName == current }
            } else visible
            shown.sortedWith(order).forEach { rows += patchRow(it, withApp = current == null || query.isNotEmpty() || mineOnly) }
        }
        adapter.submit(rows)
        status.text = if (visible.isEmpty()) activity.getString(R.string.cloud_empty)
        else activity.getString(R.string.cloud_count, visible.size)
    }

    private fun patchRow(entry: Cloud.Entry, withApp: Boolean): Row {
        val update = hasUpdate(entry)
        return Row(
            title = entry.name,
            subtitle = listOfNotNull(
                if (withApp) Apps.label(activity, entry.packageName) else null,
                if (entry.author.isBlank()) null else activity.getString(R.string.by_author, entry.author)
            ).joinToString(" · "),
            extra = if (update) activity.getString(R.string.cloud_update_available)
            else activity.getString(R.string.cloud_downloads, entry.downloads),
            iconPackage = entry.packageName,
            chevron = true,
            titleColor = if (update) activity.getColor(R.color.accent) else null,
            payload = entry
        )
    }

    private fun open(payload: Any?) {
        when (payload) {
            is Cloud.Entry -> show(payload)
            is String -> {
                app = payload
                render()
            }
            Back -> back()
        }
    }

    /** How the version the patch was made on compares with the one on this device. */
    private fun versionNote(entry: Cloud.Entry): String {
        val installed = runCatching {
            activity.packageManager.getPackageInfo(entry.packageName, 0).versionName
        }.getOrNull()
        return when {
            installed == null -> activity.getString(R.string.cloud_not_installed)
            entry.appVersion.isBlank() -> ""
            installed == entry.appVersion -> activity.getString(R.string.cloud_version_same, installed)
            else -> activity.getString(R.string.cloud_version_differs, installed, entry.appVersion)
        }
    }

    /** Everything the patch would do, shown before anything is installed. */
    private fun show(entry: Cloud.Entry) {
        val patch = Patch.importFromJson(entry.json, UUID.randomUUID().toString())
        if (patch == null) {
            toast(R.string.import_failed)
            return
        }
        val text = StringBuilder()
        if (entry.description.isNotBlank()) text.append(entry.description).append("\n\n")
        text.append(entry.packageName)
        if (entry.author.isNotBlank()) {
            text.append("\n").append(activity.getString(R.string.by_author, entry.author))
        }
        if (entry.appVersion.isNotBlank()) {
            text.append("\n").append(activity.getString(R.string.cloud_made_for, entry.appVersion))
        }
        versionNote(entry).takeIf { it.isNotEmpty() }?.let { text.append("\n").append(it) }
        text.append("\n")
        for (unit in patch.units) {
            text.append("\n").append(unit.className.substringAfterLast('.')).append(' ')
                .append(Summary.title(unit)).append("\n   ").append(Summary.changes(activity, unit))
            // Code runs inside the target app, so it is shown in full.
            if (unit.script.isNotBlank()) text.append("\n").append(unit.script.prependIndent("   | "))
            text.append("\n")
        }
        if (patch.units.any { it.script.isNotBlank() }) {
            text.append("\n").append(activity.getString(R.string.cloud_code_warning))
        }

        val density = activity.resources.displayMetrics.density
        val margin = (24 * density).toInt()
        val content = LinearLayout(activity)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(margin, margin / 2, margin, 0)
        val details = TextView(activity)
        details.text = text
        details.textSize = 14f
        details.setTextIsSelectable(true)
        content.addView(details)

        var shown: androidx.appcompat.app.AlertDialog? = null
        fun link(label: Int, onClick: () -> Unit) {
            val view = TextView(activity)
            view.setText(label)
            view.textSize = 15f
            view.setTextColor(activity.getColor(R.color.accent))
            view.setPadding(0, (14 * density).toInt(), 0, (4 * density).toInt())
            view.setOnClickListener {
                shown?.dismiss()
                onClick()
            }
            content.addView(view)
        }
        link(R.string.cloud_comments) { showComments(entry) }
        if (entry.ownerUid.isNotEmpty() && entry.ownerUid == Cloud.uid(activity)) {
            link(R.string.cloud_remove) { remove(entry) }
        } else {
            link(R.string.cloud_report) { askReport(entry) }
        }
        val scroll = android.widget.ScrollView(activity)
        scroll.addView(content)

        val local = localCopy(entry)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(entry.name)
            .setView(scroll)
            .setNegativeButton(R.string.cancel, null)
        if (local != null && hasUpdate(entry)) {
            dialog.setPositiveButton(R.string.cloud_update) { _, _ -> update(entry, patch, local) }
        } else {
            dialog.setPositiveButton(R.string.cloud_download) { _, _ -> download(entry, patch) }
        }
        shown = dialog.show()
    }

    /** What people wrote about a patch, newest first, and a field to add to it. */
    private fun showComments(entry: Cloud.Entry) {
        val density = activity.resources.displayMetrics.density
        val margin = (24 * density).toInt()
        val content = LinearLayout(activity)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(margin, margin / 2, margin, 0)
        val state = TextView(activity)
        state.setText(R.string.cloud_loading)
        state.setTextColor(activity.getColor(R.color.hint_text))
        content.addView(state)
        val input = EditText(activity)
        input.setHint(R.string.comment_hint)
        input.maxLines = 4
        val scroll = android.widget.ScrollView(activity)
        scroll.addView(content)
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val inputParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        inputParams.setMargins(margin, 0, margin, 0)
        box.addView(input, inputParams)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.comments_title, entry.name))
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.comment_send, null)
            .show()
        val context = activity.applicationContext
        val me = Cloud.uid(activity)
        val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)

        fun load() {
            Bg.run({ Cloud.comments(entry.id) }) { result ->
                if (activity.isDestroyed || !dialog.isShowing) return@run
                content.removeAllViews()
                val comments = result.getOrNull()
                if (comments == null || comments.isEmpty()) {
                    state.text = if (comments == null) CloudText.of(activity, result.exceptionOrNull())
                    else activity.getString(R.string.comments_empty)
                    content.addView(state)
                    return@run
                }
                for (comment in comments) {
                    val mine = me != null && (comment.uid == me || entry.ownerUid == me)
                    val head = TextView(activity)
                    head.text = listOfNotNull(
                        comment.author.ifBlank { "?" },
                        if (comment.createdAt > 0) dates.format(java.util.Date(comment.createdAt)) else null,
                        if (mine) activity.getString(R.string.comment_tap_delete) else null
                    ).joinToString(" · ")
                    head.textSize = 12f
                    head.setTextColor(activity.getColor(if (comment.uid == entry.ownerUid) R.color.accent else R.color.hint_text))
                    val body = TextView(activity)
                    body.text = comment.text
                    body.textSize = 15f
                    body.setPadding(0, 0, 0, (14 * density).toInt())
                    if (mine) {
                        val delete = {
                            Bg.run({ Cloud.deleteComment(context, entry.id, comment.id) }) { done ->
                                if (!activity.isDestroyed && dialog.isShowing) {
                                    if (done.isSuccess) load()
                                    else Toast.makeText(activity, CloudText.of(activity, done.exceptionOrNull()), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        head.setOnClickListener { delete() }
                    }
                    content.addView(head)
                    content.addView(body)
                }
            }
        }
        load()

        // Set here so that a failed send leaves the dialog and the text in place.
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val written = input.text.toString().trim()
            if (written.isEmpty()) return@setOnClickListener
            if (me == null) {
                toast(R.string.err_not_signed_in_comment)
                return@setOnClickListener
            }
            Bg.run({ Cloud.addComment(context, entry.id, written) }) { result ->
                if (activity.isDestroyed) return@run
                if (result.isSuccess) {
                    input.setText("")
                    if (dialog.isShowing) load()
                } else {
                    Toast.makeText(activity, CloudText.of(activity, result.exceptionOrNull()), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** A downloaded patch arrives switched off; the user turns it on after looking at it. */
    private fun download(entry: Cloud.Entry, patch: Patch) {
        val saved = patch.copy(enabled = false, sourceId = entry.id, sourceStamp = entry.updatedAt)
        PatchStore.put(saved)
        Bg.run({ Cloud.countDownload(entry.id) }) { }
        toast(R.string.cloud_downloaded)
        activity.startActivity(Intent(activity, PatchActivity::class.java).putExtra(Extras.PATCH_ID, saved.id))
    }

    /** Replaces the contents of the local copy; where it sits, its colour and its switch stay. */
    private fun update(entry: Cloud.Entry, fresh: Patch, local: Patch) {
        PatchStore.put(
            local.copy(
                name = fresh.name, description = fresh.description, author = fresh.author,
                units = fresh.units, sourceStamp = entry.updatedAt
            )
        )
        toast(R.string.cloud_updated)
        render()
    }

    private fun askReport(entry: Cloud.Entry) {
        if (Cloud.uid(activity) == null) {
            toast(R.string.err_not_signed_in)
            return
        }
        val input = EditText(activity)
        input.setHint(R.string.cloud_report_hint)
        input.maxLines = 4
        val margin = (20 * activity.resources.displayMetrics.density).toInt()
        val container = LinearLayout(activity)
        container.setPadding(margin, margin / 2, margin, 0)
        container.addView(
            input,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.cloud_report)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.cloud_report) { _, _ ->
                val context = activity.applicationContext
                val reason = input.text.toString().trim()
                Bg.run({ Cloud.report(context, entry.id, reason) }) { result ->
                    if (activity.isDestroyed) return@run
                    if (result.isSuccess) toast(R.string.cloud_reported)
                    else Toast.makeText(activity, CloudText.of(activity, result.exceptionOrNull()), Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun remove(entry: Cloud.Entry) {
        val context = activity.applicationContext
        Bg.run({ Cloud.delete(context, entry.id) }) { result ->
            if (activity.isDestroyed) return@run
            result.onSuccess {
                entries = entries.filter { it.id != entry.id }
                render()
            }.onFailure {
                status.text = CloudText.of(activity, it)
            }
        }
    }

    private fun toast(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
