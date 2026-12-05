package app.flexdroid.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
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
import app.flexdroid.model.Shared
import java.text.DateFormat
import java.util.Date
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

    /** The line that switches the order of an app's patches. */
    private object Order

    private val adapter = RowAdapter(
        onClick = { row -> open(row.payload) },
        onAction = { row -> (row.payload as? Cloud.Entry)?.let { show(it, get = true) } }
    )
    private var entries: List<Cloud.Entry> = emptyList()
    private var query = ""
    private var loading = false
    private var loadedOnce = false

    /** The app whose patches are listed, or null on the list of apps. */
    private var app: String? = null
    private var mode = INSTALLED
    /** Inside an app: newest first instead of most downloaded, like Flex's clock button. */
    private var appByDate = false
    private val segments = ArrayList<TextView>()
    private val dates: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private val searchField = search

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
        buildSegments(filters)
        paint()
    }

    /** The bar at the top, as in Flex: one outlined box split into the five lists. */
    private fun buildSegments(bar: LinearLayout) {
        val density = activity.resources.displayMetrics.density
        val accent = activity.getColor(R.color.accent)
        val frame = GradientDrawable()
        frame.cornerRadius = 7 * density
        frame.setStroke(density.toInt().coerceAtLeast(1), accent)
        bar.background = frame
        bar.clipToOutline = true
        val names = intArrayOf(
            R.string.cloud_seg_installed, R.string.cloud_seg_recent, R.string.cloud_seg_trending,
            R.string.cloud_seg_popular, R.string.cloud_seg_search
        )
        names.forEachIndexed { index, name ->
            if (index > 0) {
                val line = View(activity)
                line.setBackgroundColor(accent)
                bar.addView(line, LinearLayout.LayoutParams(density.toInt().coerceAtLeast(1), LinearLayout.LayoutParams.MATCH_PARENT))
            }
            val view = TextView(activity)
            view.setText(name)
            view.textSize = 12f
            view.maxLines = 1
            view.gravity = Gravity.CENTER
            view.setTypeface(view.typeface, Typeface.BOLD)
            view.setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            view.setOnClickListener { select(index) }
            bar.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            segments += view
        }
    }

    private fun select(newMode: Int) {
        mode = newMode
        app = null
        render()
    }

    /** Lists the patches this account published, like Flex's "Submitted Patches". */
    fun showMine() = select(MINE)

    private fun paint() {
        val accent = activity.getColor(R.color.accent)
        segments.forEachIndexed { index, view ->
            val on = index == mode
            view.setBackgroundColor(if (on) accent else Color.TRANSPARENT)
            view.setTextColor(if (on) Color.WHITE else accent)
        }
        searchField.visibility = if (mode == SEARCH) View.VISIBLE else View.GONE
    }

    /** Loads the list the first time the tab is opened, and again after something in it changed. */
    fun open() {
        if (!loadedOnce || stale) refresh() else render()
    }

    /** Leaves an app's patches for the list of apps. False when already there. */
    fun back(): Boolean {
        if (mode == MINE) mode = INSTALLED else if (app == null) return false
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
                stale = false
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
        paint()
        val me = Cloud.uid(activity)
        fun mine(entry: Cloud.Entry) = me != null && entry.ownerUid == me
        // Patches reported by several accounts leave the lists; their owner still sees them.
        val moderator = Cloud.isModerator(activity)
        // Rejected patches are seen by their owner and by the moderator only.
        val visible = entries.filter { it.packageName != Shared.SELF }.filter {
            mine(it) || moderator || (it.status != "rejected" && (it.status == "approved" || it.reports < Cloud.REPORT_LIMIT))
        }
        val backRow = Row(
            title = activity.getString(R.string.cloud_all_apps),
            titleColor = activity.getColor(R.color.accent),
            payload = Back
        )

        val rows = ArrayList<Row>()
        var count = 0
        fun list(patches: List<Cloud.Entry>, withApp: Boolean = true) {
            // One line per patch: its versions for other versions of the app are chosen inside it.
            // The account's own list shows every one of them.
            val groups = if (mode == MINE) patches.map { listOf(it) }
            else patches.groupBy { Cloud.variantKey(it) }.values.toList()
            count = groups.size
            groups.forEach { group ->
                rows += patchRow(best(group), withApp, status = mode == MINE || moderator, versions = group.size)
            }
        }
        val current = app
        when {
            mode == MINE -> {
                rows += backRow
                list(visible.filter { mine(it) }.sortedByDescending { it.updatedAt })
            }
            mode == INSTALLED && current != null -> {
                rows += backRow
                rows += Row(
                    title = activity.getString(if (appByDate) R.string.cloud_order_date else R.string.cloud_order_downloads),
                    titleColor = activity.getColor(R.color.accent),
                    payload = Order
                )
                list(
                    visible.filter { it.packageName == current }.sortedWith(
                        if (appByDate) compareByDescending<Cloud.Entry> { it.updatedAt }
                        else compareByDescending<Cloud.Entry> { it.downloads }.thenByDescending { it.updatedAt }
                    ),
                    withApp = false
                )
            }
            mode == INSTALLED -> {
                val installed = visible.filter { Apps.isInstalled(activity, it.packageName) }
                count = installed.size
                // New versions of patches already downloaded come first.
                installed.filter { hasUpdate(it) }.forEach { rows += patchRow(it, withApp = true) }
                installed.groupBy { it.packageName }.entries
                    .sortedBy { Apps.label(activity, it.key).lowercase() }
                    .forEach { (packageName, patches) ->
                        rows += Row(
                            title = Apps.label(activity, packageName),
                            subtitle = activity.getString(
                                R.string.cloud_app_summary,
                                patches.distinctBy { Cloud.variantKey(it) }.size, patches.sumOf { it.downloads }
                            ),
                            iconPackage = packageName,
                            chevron = true,
                            payload = packageName
                        )
                    }
            }
            mode == RECENT -> list(visible.sortedByDescending { it.updatedAt })
            mode == TRENDING -> list(visible.sortedByDescending { trend(it) })
            mode == POPULAR -> list(
                visible.sortedWith(compareByDescending<Cloud.Entry> { it.downloads }.thenByDescending { it.updatedAt })
            )
            else -> list(
                visible.filter { entry ->
                    query.isEmpty() || entry.name.contains(query, true) || entry.packageName.contains(query, true) ||
                        entry.author.contains(query, true) ||
                        Apps.label(activity, entry.packageName).contains(query, true)
                }.sortedBy { it.name.lowercase() }
            )
        }
        adapter.submit(rows)
        status.text = if (count == 0) activity.getString(R.string.cloud_empty)
        else activity.getString(R.string.cloud_count, count)
    }

    /**
     * Downloads of today (the server counts them per day, in UTC) come first; patches nobody
     * downloaded today follow by downloads weighed by how new they are.
     */
    private fun trend(entry: Cloud.Entry): Double {
        val now = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val day = "${now.year}-${now.monthValue}-${now.dayOfMonth}"
        if (entry.trendDay == day && entry.trend > 0) return 1_000_000.0 + entry.trend
        val days = ((System.currentTimeMillis() - entry.updatedAt) / 86_400_000.0).coerceAtLeast(0.0)
        return (entry.downloads + 1) / Math.pow(days + 2, 1.5)
    }

    /** Of the versions of one patch, the one to show: the one already downloaded, else the one made for the installed app. */
    private fun best(group: List<Cloud.Entry>): Cloud.Entry {
        if (group.size == 1) return group[0]
        group.firstOrNull { localCopy(it) != null }?.let { return it }
        val installed = runCatching {
            activity.packageManager.getPackageInfo(group[0].packageName, 0).versionName
        }.getOrNull()
        return group.firstOrNull { it.appVersion.isNotBlank() && it.appVersion == installed } ?: group[0]
    }

    private fun patchRow(entry: Cloud.Entry, withApp: Boolean, status: Boolean = false, versions: Int = 1): Row {
        val local = localCopy(entry)
        val update = local != null && entry.updatedAt > local.sourceStamp
        return Row(
            overline = if (withApp) Apps.label(activity, entry.packageName) else null,
            title = entry.name,
            subtitle = listOfNotNull(
                entry.author.ifBlank { null },
                if (entry.updatedAt > 0) dates.format(Date(entry.updatedAt)) else null,
                when {
                    versions > 1 -> activity.resources.getQuantityString(R.plurals.cloud_versions, versions, versions)
                    mode == MINE && entry.appVersion.isNotBlank() -> "v" + entry.appVersion
                    else -> null
                }
            ).joinToString("  "),
            // On one's own patches, what the moderator decided, as in Flex's Submitted Patches.
            extra = when {
                // A patch counts as approved from the moment it is sent; only a rejection is worth a line.
                status && entry.status == "rejected" ->
                    activity.getString(R.string.mod_rejected, entry.statusBy) + "\n" + entry.statusNote
                update -> activity.getString(R.string.cloud_update_available)
                else -> activity.getString(R.string.cloud_downloads, entry.downloads)
            },
            extraColor = when {
                status && entry.status == "rejected" -> 0xFFE5484D.toInt()
                else -> null
            },
            iconPackage = entry.packageName,
            action = activity.getString(
                when {
                    local == null -> R.string.cloud_download
                    update -> R.string.cloud_update
                    else -> R.string.cloud_open
                }
            ),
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
            Order -> {
                appByDate = !appByDate
                render()
            }
        }
    }

    private fun show(entry: Cloud.Entry, get: Boolean = false) {
        CloudPatchActivity.shown = entry
        CloudPatchActivity.library = entries
        CloudPatchActivity.autoGet = get
        activity.startActivity(Intent(activity, CloudPatchActivity::class.java))
    }

    private fun toast(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    companion object {
        /** Set by the patch screen when a download, a vote or a removal made the list out of date. */
        @Volatile
        var stale = false

        private const val INSTALLED = 0
        private const val RECENT = 1
        private const val TRENDING = 2
        private const val POPULAR = 3
        private const val SEARCH = 4
        private const val MINE = 5
    }
}
