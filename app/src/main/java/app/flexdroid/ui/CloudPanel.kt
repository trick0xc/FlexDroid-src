package app.flexdroid.ui

import android.app.Activity
import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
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

/** The "Nuvem" tab: patches shared by other people, to look at and download. */
class CloudPanel(
    private val activity: Activity,
    list: RecyclerView,
    private val status: TextView,
    search: EditText
) {
    private val adapter = RowAdapter(onClick = { row -> show(row.payload as Cloud.Entry) })
    private var entries: List<Cloud.Entry> = emptyList()
    private var query = ""
    private var loading = false
    private var loadedOnce = false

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
    }

    /** Loads the list the first time the tab is opened. */
    fun open() {
        if (!loadedOnce) refresh()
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
                status.text = activity.getString(R.string.cloud_failed, it.message ?: it.javaClass.simpleName)
            }
        }
    }

    private fun render() {
        val visible = entries.filter { entry ->
            query.isEmpty() || entry.name.contains(query, true) || entry.packageName.contains(query, true) ||
                Apps.label(activity, entry.packageName).contains(query, true)
        }
        adapter.submit(visible.map { entry ->
            Row(
                title = entry.name,
                subtitle = listOfNotNull(
                    Apps.label(activity, entry.packageName),
                    if (entry.author.isBlank()) null else activity.getString(R.string.by_author, entry.author)
                ).joinToString(" · "),
                extra = activity.getString(R.string.cloud_downloads, entry.downloads),
                iconPackage = entry.packageName,
                chevron = true,
                payload = entry
            )
        })
        status.text = if (visible.isEmpty()) activity.getString(R.string.cloud_empty)
        else activity.getString(R.string.cloud_count, visible.size)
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
        if (entry.appVersion.isNotBlank()) {
            text.append("\n").append(activity.getString(R.string.cloud_made_for, entry.appVersion))
        }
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

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(entry.name)
            .setMessage(text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.cloud_download) { _, _ -> download(entry, patch) }
        if (entry.ownerUid.isNotEmpty() && entry.ownerUid == Cloud.uid(activity)) {
            dialog.setNeutralButton(R.string.cloud_remove) { _, _ -> remove(entry) }
        }
        dialog.show()
    }

    /** A downloaded patch arrives switched off; the user turns it on after looking at it. */
    private fun download(entry: Cloud.Entry, patch: Patch) {
        val saved = patch.copy(enabled = false)
        PatchStore.put(saved)
        val context = activity.applicationContext
        Bg.run({ Cloud.countDownload(context, entry.id) }) { }
        toast(R.string.cloud_downloaded)
        activity.startActivity(Intent(activity, PatchActivity::class.java).putExtra(Extras.PATCH_ID, saved.id))
    }

    private fun remove(entry: Cloud.Entry) {
        val context = activity.applicationContext
        Bg.run({ Cloud.delete(context, entry.id) }) { result ->
            if (activity.isDestroyed) return@run
            result.onSuccess {
                entries = entries.filter { it.id != entry.id }
                render()
            }.onFailure {
                status.text = activity.getString(R.string.cloud_failed, it.message ?: it.javaClass.simpleName)
            }
        }
    }

    private fun toast(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
