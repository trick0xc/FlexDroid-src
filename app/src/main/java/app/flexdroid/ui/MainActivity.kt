package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.highcapable.yukihookapi.YukiHook
import app.flexdroid.BuildConfig
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.data.Root
import app.flexdroid.data.ScopeHelper
import app.flexdroid.model.Patch
import java.util.UUID

/** Home: the list of patches, each with its on/off switch. */
class MainActivity : BaseListActivity() {

    override val showBack = false

    private val adapter = RowAdapter(
        onClick = { row -> openPatch((row.payload as Patch).id) },
        onLongClick = { row -> confirmDelete(row.payload as Patch) },
        onToggle = { row, checked -> PatchStore.put((row.payload as Patch).copy(enabled = checked)) }
    )

    private val pickApp = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val packageName = result.data?.getStringExtra(Extras.PACKAGE)
        if (result.resultCode == RESULT_OK && packageName != null) askName(packageName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.app_name)
        list.adapter = adapter
        showStatus(false)
        showAction(R.string.new_patch) {
            pickApp.launch(Intent(this, AppPickerActivity::class.java))
        }
        YukiHook.Status.observeFrameworkService(lifecycle) { available ->
            runOnUiThread {
                showStatus(available)
            }
        }
    }

    private fun showStatus(active: Boolean) {
        val status = getString(if (active) R.string.status_active else R.string.status_inactive)
        showHeader(status + "\n" + getString(R.string.version, BuildConfig.VERSION_NAME))
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val patches = PatchStore.all()
        adapter.submit(patches.map { patch ->
            Row(
                title = patch.name,
                subtitle = Apps.label(this, patch.packageName),
                extra = getString(R.string.unit_count, patch.units.size),
                iconPackage = patch.packageName,
                checked = patch.enabled,
                payload = patch
            )
        })
        showEmpty(if (patches.isEmpty()) getString(R.string.no_patches) else null)
    }

    private fun askName(packageName: String) {
        val input = EditText(this).apply {
            setText(Apps.label(this@MainActivity, packageName))
            setSingleLine()
            selectAll()
        }
        val container = FrameLayout(this).apply {
            val margin = (20 * resources.displayMetrics.density).toInt()
            setPadding(margin, margin / 2, margin, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.patch_name)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { packageName }
                val patch = Patch(UUID.randomUUID().toString(), name, packageName)
                PatchStore.put(patch)
                // Best effort: LSPosed asks the user to confirm the new scope.
                if (ScopeHelper.isInScope(packageName) == false) {
                    ScopeHelper.request(packageName) { _, _ -> }
                }
                openPatch(patch.id)
            }
            .show()
    }

    private fun confirmDelete(patch: Patch) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_patch_title)
            .setMessage(getString(R.string.delete_patch_message, patch.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                PatchStore.delete(patch.id)
                refresh()
            }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_LOG, Menu.NONE, R.string.view_log)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_LOG) {
            showLog()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** Shows what the hooks wrote to logcat: units installed, failures, script errors. */
    private fun showLog() {
        Bg.run({ Root.run("logcat -d -t 400 -s FlexDroid") }) { result ->
            if (isDestroyed) return@run
            val (ok, output) = result.getOrDefault(Pair(false, ""))
            val lines = output.lines().filter { it.isNotBlank() && !it.startsWith("-----") }
            val text = when {
                !ok -> getString(R.string.no_root)
                lines.isEmpty() -> getString(R.string.log_empty)
                else -> lines.joinToString("\n\n")
            }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.view_log)
                .setMessage(text)
                .setPositiveButton(R.string.ok, null)
                .show()
        }
    }

    private fun openPatch(id: String) {
        startActivity(Intent(this, PatchActivity::class.java).putExtra(Extras.PATCH_ID, id))
    }

    private companion object {
        const val MENU_LOG = 1
    }
}
