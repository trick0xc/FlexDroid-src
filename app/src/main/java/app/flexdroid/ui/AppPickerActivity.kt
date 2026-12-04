package app.flexdroid.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import app.flexdroid.R
import app.flexdroid.model.Shared

/** Lists the installed apps and returns the chosen package name. */
class AppPickerActivity : BaseListActivity() {

    private class AppEntry(val packageName: String, val label: String, val isSystem: Boolean)

    private var apps: List<AppEntry> = emptyList()
    private var query = ""
    private var showSystem = false

    private val adapter = RowAdapter(onClick = { row ->
        setResult(RESULT_OK, Intent().putExtra(Extras.PACKAGE, row.payload as String))
        finish()
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.pick_app)
        list.adapter = adapter
        enableSearch {
            query = it
            render()
        }
        progress.visibility = View.VISIBLE
        Bg.run({ loadApps() }) { result ->
            if (isDestroyed) return@run
            progress.visibility = View.GONE
            apps = result.getOrDefault(emptyList())
            render()
        }
    }

    private fun loadApps(): List<AppEntry> {
        val pm = packageManager
        return pm.getInstalledApplications(0)
            .filter { it.packageName != packageName && it.packageName != Shared.SYSTEM }
            .map { info ->
                AppEntry(
                    packageName = info.packageName,
                    label = pm.getApplicationLabel(info).toString(),
                    isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    private fun render() {
        val needle = query.trim()
        val visible = apps.filter { app ->
            (showSystem || !app.isSystem) &&
                (needle.isEmpty() || app.label.contains(needle, true) || app.packageName.contains(needle, true))
        }
        // The Android system itself comes first: it is not a normal app but can be patched too.
        val systemLabel = getString(R.string.system_app)
        val system = if (needle.isEmpty() || systemLabel.contains(needle, true)) {
            listOf(
                Row(
                    title = systemLabel,
                    subtitle = getString(R.string.system_app_note),
                    iconPackage = Shared.SYSTEM,
                    payload = Shared.SYSTEM
                )
            )
        } else emptyList()
        adapter.submit(system + visible.map {
            Row(title = it.label, subtitle = it.packageName, iconPackage = it.packageName, payload = it.packageName)
        })
        val loading = progress.visibility == View.VISIBLE
        showEmpty(if (visible.isEmpty() && !loading) getString(R.string.no_apps) else null)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_SYSTEM, Menu.NONE, R.string.show_system_apps)
            .setCheckable(true)
            .setChecked(showSystem)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_SYSTEM) {
            showSystem = !showSystem
            item.isChecked = showSystem
            render()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private companion object {
        const val MENU_SYSTEM = 1
    }
}
