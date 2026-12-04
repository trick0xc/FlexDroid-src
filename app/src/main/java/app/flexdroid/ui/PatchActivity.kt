package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.dex.DexRepo
import app.flexdroid.data.ScopeHelper
import app.flexdroid.model.Patch
import app.flexdroid.model.PatchUnit

/** One patch: its target app and the list of units. */
class PatchActivity : BaseListActivity() {

    private lateinit var patchId: String

    /** Signatures of the units whose method is not in the installed version of the app. */
    private var missing: Set<String> = emptySet()

    private val adapter = RowAdapter(
        onClick = { row -> editUnit(row.payload as PatchUnit) },
        onLongClick = { row -> confirmRemove(row.payload as PatchUnit) },
        onToggle = { row, isChecked -> setUnitEnabled(row.payload as PatchUnit, isChecked) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        list.adapter = adapter
        showAction(R.string.add_units) {
            val patch = PatchStore.get(patchId) ?: return@showAction
            if (!Apps.isInstalled(this, patch.packageName)) {
                toast(getString(R.string.app_not_installed))
                return@showAction
            }
            startActivity(
                Intent(this, ClassBrowserActivity::class.java)
                    .putExtra(Extras.PATCH_ID, patchId)
                    .putExtra(Extras.PACKAGE, patch.packageName)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        checkUnits()
    }

    private fun refresh() {
        val patch = PatchStore.get(patchId)
        if (patch == null) {
            finish()
            return
        }
        title = patch.name
        val scope = when (ScopeHelper.isInScope(patch.packageName)) {
            true -> getString(R.string.scope_yes)
            false -> getString(R.string.scope_no)
            null -> getString(R.string.scope_unknown)
        }
        showHeader(
            getString(R.string.patch_header, Apps.label(this, patch.packageName), patch.packageName, scope)
        )
        adapter.submit(patch.units.map { unit ->
            Row(
                title = Summary.title(unit),
                subtitle = unit.className,
                extra = if (unit.signature in missing) getString(R.string.unit_missing)
                else Summary.changes(this, unit),
                code = true,
                checked = unit.enabled,
                payload = unit
            )
        })
        showEmpty(if (patch.units.isEmpty()) getString(R.string.no_units) else null)
    }

    /**
     * Looks each unit up in the processed app. After an update of an obfuscated app the
     * names change, and this shows which units no longer point to anything.
     */
    private fun checkUnits() {
        val patch = PatchStore.get(patchId) ?: return
        val appContext = applicationContext
        if (patch.units.isEmpty() || !Apps.isInstalled(this, patch.packageName) ||
            !DexRepo.isExtracted(appContext, patch.packageName)
        ) return
        Bg.run({
            val index = DexRepo.get(appContext, patch.packageName)
            patch.units.filter { unit ->
                index.methodsOf(unit.className).none {
                    it.name == unit.methodName && it.paramTypes == unit.paramTypes && it.returnType == unit.returnType
                }
            }.map { it.signature }.toSet()
        }) { result ->
            if (isDestroyed) return@run
            val found = result.getOrDefault(emptySet())
            if (found != missing) {
                missing = found
                refresh()
            }
        }
    }

    private fun editUnit(unit: PatchUnit) {
        startActivity(
            Intent(this, UnitEditorActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.SIGNATURE, unit.signature)
        )
    }

    private fun setUnitEnabled(unit: PatchUnit, enabled: Boolean) {
        val patch = PatchStore.get(patchId) ?: return
        PatchStore.put(
            patch.copy(units = patch.units.map { if (it.signature == unit.signature) it.copy(enabled = enabled) else it })
        )
    }

    /** Sends the patch as text, to be pasted into "Importar patch" on another device. */
    private fun share(patch: Patch) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, patch.name)
            .putExtra(Intent.EXTRA_TEXT, patch.toJson().toString())
        startActivity(Intent.createChooser(send, getString(R.string.share_patch)))
    }

    private fun duplicate(patch: Patch) {
        val copy = patch.copy(
            id = java.util.UUID.randomUUID().toString(),
            name = getString(R.string.copy_of, patch.name)
        )
        PatchStore.put(copy)
        startActivity(Intent(this, PatchActivity::class.java).putExtra(Extras.PATCH_ID, copy.id))
        finish()
    }

    private fun confirmRemove(unit: PatchUnit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.remove_unit_title)
            .setMessage(Summary.title(unit))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                val patch = PatchStore.get(patchId) ?: return@setPositiveButton
                PatchStore.put(patch.copy(units = patch.units.filter { it.signature != unit.signature }))
                refresh()
            }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_RENAME, Menu.NONE, R.string.rename)
        menu.add(Menu.NONE, MENU_COLOR, Menu.NONE, R.string.card_color)
        menu.add(Menu.NONE, MENU_SHARE, Menu.NONE, R.string.share_patch)
        menu.add(Menu.NONE, MENU_DUPLICATE, Menu.NONE, R.string.duplicate_patch)
        menu.add(Menu.NONE, MENU_SCOPE, Menu.NONE, R.string.request_scope)
        menu.add(Menu.NONE, MENU_RESTART, Menu.NONE, R.string.restart_app)
        menu.add(Menu.NONE, MENU_DELETE, Menu.NONE, R.string.delete_patch)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val patch = PatchStore.get(patchId) ?: return super.onOptionsItemSelected(item)
        when (item.itemId) {
            MENU_RENAME -> rename(patch)
            MENU_COLOR -> pickColor(patch)
            MENU_SHARE -> share(patch)
            MENU_DUPLICATE -> duplicate(patch)
            MENU_SCOPE -> requestScope(patch)
            MENU_RESTART -> restartTarget(patch)
            MENU_DELETE -> confirmDelete(patch)
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun rename(patch: Patch) {
        val input = EditText(this).apply {
            setText(patch.name)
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
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    PatchStore.put(patch.copy(name = name))
                    refresh()
                }
            }
            .show()
    }

    private fun pickColor(patch: Patch) {
        val picker = Gradients.Picker(this, selected = Gradients.indexFor(patch))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.card_color)
            .setView(picker.view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ -> PatchStore.put(patch.copy(color = picker.selected)) }
            .show()
    }

    private fun requestScope(patch: Patch) {
        toast(getString(R.string.scope_requested))
        ScopeHelper.request(patch.packageName) { approved, message ->
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (approved) {
                    toast(getString(R.string.scope_approved))
                } else {
                    toast(getString(R.string.scope_failed, message ?: "?"))
                }
                refresh()
            }
        }
    }

    /** Hooks are installed when the target app starts, so it has to be restarted. */
    private fun restartTarget(patch: Patch) = Restarter.restart(this, patch.packageName, onlyIfRunning = false)

    private fun confirmDelete(patch: Patch) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_patch_title)
            .setMessage(getString(R.string.delete_patch_message, patch.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                PatchStore.delete(patch.id)
                finish()
            }
            .show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val MENU_RENAME = 1
        const val MENU_SCOPE = 2
        const val MENU_RESTART = 3
        const val MENU_DELETE = 4
        const val MENU_COLOR = 5
        const val MENU_SHARE = 6
        const val MENU_DUPLICATE = 7
    }
}
