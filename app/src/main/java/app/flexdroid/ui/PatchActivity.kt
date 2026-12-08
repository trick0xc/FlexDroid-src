package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.LinearLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import app.flexdroid.R
import app.flexdroid.data.Cloud
import app.flexdroid.data.PatchStore
import app.flexdroid.data.Prefs
import app.flexdroid.dex.DexRepo
import app.flexdroid.data.ScopeHelper
import app.flexdroid.model.Patch
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Shared

/** One patch: its target app and the list of units. */
class PatchActivity : BaseListActivity() {

    private lateinit var patchId: String

    /** Signatures of the units whose method is not in the installed version of the app. */
    private var missing: Set<String> = emptySet()

    private val adapter = RowAdapter(
        onClick = { row ->
            when (val unit = row.payload) {
                is PatchUnit -> when {
                    unit.isNative -> NativeUnitDialog.edit(this, patchId, unit) { refresh() }
                    unit.isResource -> ResourceUnitDialog.edit(this, patchId, unit) { refresh() }
                    unit.signature in missing -> offerRepair(unit)
                    else -> editUnit(unit)
                }
                else -> addUnits()
            }
        },
        onToggle = { row, isChecked -> (row.payload as? PatchUnit)?.let { setUnitEnabled(it, isChecked) } }
    )

    /** Swipe a unit to the left to remove it; hold and drag to change the order. */
    private val gestures = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN,
        ItemTouchHelper.LEFT
    ) {
        private val band = DeleteBand()

        /** "Add units…" stays put; only units are pulled aside. */
        override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int =
            if (adapter.current.getOrNull(viewHolder.bindingAdapterPosition)?.payload is PatchUnit) {
                super.getSwipeDirs(recyclerView, viewHolder)
            } else 0

        override fun onChildDraw(
            canvas: android.graphics.Canvas,
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            dX: Float,
            dY: Float,
            actionState: Int,
            isCurrentlyActive: Boolean
        ) {
            if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) band.draw(canvas, viewHolder.itemView, dX)
            super.onChildDraw(canvas, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder
        ): Boolean {
            // The first row is "Add units…": it stays where it is.
            if (viewHolder.bindingAdapterPosition == 0 || target.bindingAdapterPosition == 0) return false
            adapter.move(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            val unit = adapter.current.getOrNull(viewHolder.bindingAdapterPosition)?.payload as? PatchUnit
            if (unit == null) refresh() else confirmRemove(unit)
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            saveOrder()
        }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        list.adapter = adapter
        gestures.attachToRecyclerView(list)
        hideAction()
    }

    /** Opens the app's classes to pick methods, the way "Add Units…" does in Flex. */
    private fun addUnits() {
        val patch = PatchStore.get(patchId) ?: return
        if (!Apps.isInstalled(this, patch.packageName)) {
            toast(getString(R.string.app_not_installed))
            return
        }
        startActivity(
            Intent(this, NativeLibsActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.PACKAGE, patch.packageName)
        )
    }

    override fun onResume() {
        super.onResume()
        refresh()
        checkUnits()
        readFired()
    }

    private fun refresh() {
        val patch = PatchStore.get(patchId)
        if (patch == null) {
            finish()
            return
        }
        setTitle(R.string.patch_editor)
        val scope = when (ScopeHelper.isInScope(patch.packageName)) {
            true -> getString(R.string.scope_yes)
            false -> getString(R.string.scope_no)
            null -> getString(R.string.scope_unknown)
        }
        showInfo(patch, scope)
        showSection(getString(R.string.units_section, patch.units.size))
        val add = Row(title = getString(R.string.add_units_row), chevron = true)
        // A row caught half swiped when the list is redrawn would stay pushed aside: let go of it.
        gestures.attachToRecyclerView(null)
        gestures.attachToRecyclerView(list)
        adapter.submit(listOf(add) + patch.units.map { unit ->
            Row(
                title = when {
                    unit.name.isNotBlank() -> unit.name
                    unit.isNative -> unit.methodName
                    unit.isResource -> "@" + unit.resourceType + "/" + unit.methodName
                    else -> Summary.styled(unit)
                },
                subtitle = when {
                    unit.isNative -> unit.nativeLibrary
                    unit.isResource -> "resources.arsc"
                    unit.name.isNotBlank() -> Summary.title(unit)
                    else -> unit.className
                },
                extra = (if (unit.signature in missing) getString(R.string.unit_missing)
                else if (unit.isResource) "= " + app.flexdroid.model.ResValue.describe(unit.returnOverride.value)
                else Summary.changes(this, unit)).let { told ->
                    // Proof that the unit took: the hooks counted its calls in the running app.
                    val count = fired[unit.signature]
                    if (count == null) told else told.toString() + "  ·  " + getString(R.string.unit_fired, count)
                },
                code = true,
                checked = unit.enabled,
                dim = !unit.enabled,
                payload = unit
            )
        })
        showEmpty(null)
    }

    /**
     * Looks each unit up in the processed app. After an update of an obfuscated app the
     * names change, and this shows which units no longer point to anything.
     */
    @Volatile private var autoMoved = 0

    private fun checkUnits() {
        val patch = PatchStore.get(patchId) ?: return
        val appContext = applicationContext
        if (patch.units.isEmpty() || !Apps.isInstalled(this, patch.packageName) ||
            !DexRepo.isExtracted(appContext, patch.packageName)
        ) return
        Bg.run({
            // Units whose method was renamed in the installed version move to it on their own.
            val fixed = runCatching { app.flexdroid.dex.AutoRepair.run(appContext, patch.id) }.getOrNull()
            autoMoved = fixed?.moved ?: 0
            val patch = PatchStore.get(patch.id) ?: patch
            val index = DexRepo.get(appContext, patch.packageName)
            val gone = HashSet<String>()
            // Units made before the texts were recorded get them now, while the method still exists.
            val hints = HashMap<String, List<String>>()
            for (unit in patch.units) {
                // A function of a native library is not among the classes.
                if (!unit.isCode) continue
                val method = index.methodsOf(unit.className).firstOrNull {
                    it.name == unit.methodName && it.paramTypes == unit.paramTypes && it.returnType == unit.returnType
                }
                // A class of Android itself is not in the app's files and is still there.
                if (method == null) { if (!app.flexdroid.dex.Platform.has(unit)) gone += unit.signature }
                else if (unit.hints.isEmpty() && method.strings.isNotEmpty()) {
                    hints[unit.signature] = method.strings.take(PatchUnit.MAX_HINTS)
                }
            }
            if (hints.isNotEmpty()) {
                PatchStore.get(patch.id)?.let { now ->
                    PatchStore.put(now.copy(units = now.units.map { unit ->
                        hints[unit.signature]?.takeIf { unit.hints.isEmpty() }?.let { unit.copy(hints = it) } ?: unit
                    }))
                }
            }
            gone as Set<String>
        }) { result ->
            if (isDestroyed) return@run
            val found = result.getOrDefault(emptySet())
            if (autoMoved > 0) {
                toast(resources.getQuantityString(R.plurals.auto_repair_moved, autoMoved, autoMoved))
                autoMoved = 0
                missing = found
                refresh()
            } else if (found != missing) {
                missing = found
                refresh()
            }
        }
    }

    /**
     * For a unit whose method is not in the installed version: looks for the method that
     * took its place and lets the user choose. Nothing is replaced without a choice.
     */
    private fun offerRepair(unit: PatchUnit) {
        val patch = PatchStore.get(patchId) ?: return
        val appContext = applicationContext
        toast(getString(R.string.repair_searching))
        Bg.run({
            DexRepo.get(appContext, patch.packageName).findSimilar(
                unit.paramTypes, unit.returnType, unit.isStatic, unit.isConstructor, unit.hints, 6
            )
        }) { result ->
            if (isDestroyed) return@run
            val found = result.getOrDefault(emptyList())
            val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.repair_title)
            if (found.isEmpty()) {
                dialog.setMessage(
                    if (unit.hints.isEmpty()) R.string.repair_no_hints else R.string.repair_none
                )
            } else {
                val labels = found.map { candidate ->
                    val percent = (candidate.score * 100).toInt()
                    "${candidate.className.substringAfterLast('.')}.${candidate.method.name}  ·  $percent%\n" +
                        candidate.method.strings.take(2).joinToString("  ") { "“$it”" }
                }.toTypedArray()
                dialog.setItems(labels) { _, which -> repair(unit, found[which]) }
            }
            dialog.setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.edit_unit) { _, _ -> editUnit(unit) }
                .show()
        }
    }

    /** Points the unit at the chosen method; what it changes stays as it was. */
    private fun repair(unit: PatchUnit, target: app.flexdroid.dex.DexIndex.Similar) {
        val patch = PatchStore.get(patchId) ?: return
        val moved = unit.copy(
            className = target.className,
            methodName = target.method.name,
            paramTypes = target.method.paramTypes,
            returnType = target.method.returnType,
            onlyClass = if (unit.onlyClass == unit.className) target.className else unit.onlyClass,
            hints = target.method.strings.take(PatchUnit.MAX_HINTS)
        )
        if (patch.units.any { it.signature == moved.signature }) {
            toast(getString(R.string.already_added))
            return
        }
        PatchStore.put(patch.copy(units = patch.units.map { if (it.signature == unit.signature) moved else it }))
        toast(getString(R.string.repair_done))
        refresh()
        checkUnits()
    }

    private fun editUnit(unit: PatchUnit) {
        startActivity(
            Intent(this, UnitEditorActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.SIGNATURE, unit.signature)
        )
    }

    /** The card at the top: the target app, the patch details and the patch's own switch. */
    private fun showInfo(patch: Patch, scope: String) {
        findViewById<View>(R.id.info_card).visibility = View.VISIBLE
        findViewById<ImageView>(R.id.info_icon).setImageDrawable(
            runCatching { packageManager.getApplicationIcon(patch.packageName) }.getOrNull()
        )
        findViewById<TextView>(R.id.info_title).text = appLabel(patch)
        findViewById<TextView>(R.id.info_subtitle).text = listOfNotNull(
            patch.packageName,
            patch.description.ifBlank { null },
            if (patch.author.isBlank()) null else getString(R.string.by_author, patch.author)
        ).joinToString("\n")
        findViewById<TextView>(R.id.info_status).text = scope

        val toggle = findViewById<MaterialSwitch>(R.id.info_switch)
        // Cleared first so that showing the saved state does not count as a change.
        toggle.setOnCheckedChangeListener(null)
        toggle.isChecked = patch.enabled
        toggle.setOnCheckedChangeListener { _, checked ->
            val current = PatchStore.get(patchId) ?: return@setOnCheckedChangeListener
            PatchStore.put(current.copy(enabled = checked))
            if (Prefs.autoRestart(this) || current.needsRestart) {
                Restarter.restart(this, current.packageName, onlyIfRunning = true)
            }
        }
    }

    private fun appLabel(patch: Patch): String =
        if (patch.packageName == Shared.SYSTEM) getString(R.string.system_app) else Apps.label(this, patch.packageName)

    private fun setUnitEnabled(unit: PatchUnit, enabled: Boolean) {
        val patch = PatchStore.get(patchId) ?: return
        PatchStore.put(
            patch.copy(units = patch.units.map { if (it.signature == unit.signature) it.copy(enabled = enabled) else it })
        )
        // Posted so the list is not rebuilt while the switch is still animating.
        list.post { if (!isDestroyed) refresh() }
    }

    /** Stores the units in the order they have on screen after a drag. */
    private fun saveOrder() {
        val patch = PatchStore.get(patchId) ?: return
        val order = adapter.current.mapNotNull { (it.payload as? PatchUnit)?.signature }
        val bySignature = patch.units.associateBy { it.signature }
        val sorted = order.mapNotNull { bySignature[it] }
        if (sorted.size == patch.units.size && sorted != patch.units) PatchStore.put(patch.copy(units = sorted))
    }

    /** A file name made from the patch name, safe for any file system. */
    private fun fileName(patch: Patch): String =
        patch.name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "patch" }.take(60) + ".json"

    /** Sends the patch as a .json file, to be opened with "Importar patch" on another device. */
    private fun share(patch: Patch) {
        val shared = runCatching {
            val folder = java.io.File(cacheDir, "shared").apply { mkdirs() }
            // Only the file being sent stays in the folder.
            folder.listFiles()?.forEach { it.delete() }
            val file = java.io.File(folder, fileName(patch))
            file.writeText(patch.toJson().toString())
            androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", file)
        }.getOrNull()
        if (shared == null) {
            toast(getString(R.string.backup_failed))
            return
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_SUBJECT, patch.name)
            .putExtra(Intent.EXTRA_STREAM, shared)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(patch.name, shared)
        startActivity(Intent.createChooser(send, getString(R.string.share_patch)))
    }

    private val saveFile = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val patch = PatchStore.get(patchId)
        if (uri == null || patch == null) return@registerForActivityResult
        val done = runCatching {
            contentResolver.openOutputStream(uri)!!.use { it.write(patch.toJson().toString().toByteArray()) }
        }
        toast(getString(if (done.isSuccess) R.string.save_file_done else R.string.backup_failed))
    }

    /** Publishing shows the patch to everyone, so it is confirmed first. */
    private fun confirmPublish(patch: Patch) {
        if (patch.units.isEmpty()) {
            toast(getString(R.string.cloud_nothing))
            return
        }
        if (Cloud.uid(this) == null) {
            toast(getString(R.string.err_not_signed_in))
            return
        }
        val version = installedVersion(patch)
        val uid = Cloud.uid(this)
        val appContext = applicationContext
        // What this account already has in the library for this patch decides what is asked.
        Bg.run({ Cloud.list(appContext) }) { result ->
            if (isDestroyed) return@run
            val mine = result.getOrDefault(emptyList()).filter { entry ->
                entry.ownerUid == uid && (entry.id == patch.cloudId ||
                    (entry.packageName == patch.packageName && entry.name.trim().equals(patch.name.trim(), true)))
            }
            val sameVersion = mine.firstOrNull { it.appVersion == version }
            val linked = mine.firstOrNull { it.id == patch.cloudId } ?: mine.maxByOrNull { it.updatedAt }
            fun ask(message: String, target: String) = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cloud_publish)
                .setMessage(message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.cloud_publish_ok) { _, _ -> publish(patch.copy(cloudId = target)) }
            when {
                // The list could not be read: the entry this patch came from is updated, as before.
                result.isFailure || (mine.isEmpty() && patch.cloudId.isNotEmpty()) ->
                    ask(getString(if (patch.cloudId.isEmpty()) R.string.cloud_publish_message else R.string.cloud_update_message, patch.name), patch.cloudId).show()
                linked == null -> ask(getString(R.string.cloud_publish_message, patch.name), "").show()
                sameVersion != null || version.isEmpty() || linked.appVersion.isBlank() ->
                    ask(getString(R.string.cloud_update_message, patch.name), (sameVersion ?: linked).id).show()
                // Published for another version of the app: add this one beside it, or put it in its place.
                else -> ask(getString(R.string.cloud_new_version_message, patch.name, linked.appVersion, version), "")
                    .setPositiveButton(getString(R.string.cloud_add_version, version)) { _, _ -> publish(patch.copy(cloudId = "")) }
                    .setNeutralButton(getString(R.string.cloud_replace_version, linked.appVersion)) { _, _ ->
                        publish(patch.copy(cloudId = linked.id))
                    }
                    .show()
            }
        }
    }

    private fun installedVersion(patch: Patch): String = runCatching {
        packageManager.getPackageInfo(patch.packageName, 0).versionName
    }.getOrNull().orEmpty()

    private fun publish(patch: Patch) {
        val appContext = applicationContext
        val version = installedVersion(patch)
        toast(getString(R.string.cloud_publishing))
        Bg.run({ Cloud.publish(appContext, patch, version) }) { result ->
            result.onSuccess { cloudId ->
                // Remembered so that publishing again updates the same entry.
                // The library shows the account's name as the author, so the local copy does too.
                PatchStore.get(patch.id)?.let {
                    PatchStore.put(it.copy(cloudId = cloudId, author = Cloud.name(appContext).ifEmpty { it.author }))
                }
            }
            if (isDestroyed) return@run
            toast(
                if (result.isSuccess) getString(R.string.cloud_published)
                else CloudText.of(this, result.exceptionOrNull())
            )
        }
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

    /** Removes the unit at once; a bar at the bottom puts it back where it was. */
    private fun confirmRemove(unit: PatchUnit) {
        val patch = PatchStore.get(patchId) ?: return
        val before = patch.units
        PatchStore.put(patch.copy(units = before.filter { it.signature != unit.signature }))
        refresh()
        com.google.android.material.snackbar.Snackbar
            .make(list, getString(R.string.unit_removed), 6000)
            .setAction(R.string.undo) {
                val now = PatchStore.get(patchId) ?: return@setAction
                if (now.units.none { it.signature == unit.signature }) {
                    val units = now.units.toMutableList()
                    units.add(before.indexOfFirst { it.signature == unit.signature }.coerceIn(0, units.size), unit)
                    PatchStore.put(now.copy(units = units))
                    refresh()
                }
            }
            .show()
    }

    /** How many times each unit did something in the running app, as the hooks wrote to the log. */
    private var fired: Map<String, Int> = emptyMap()

    private fun readFired() {
        val target = PatchStore.get(patchId)?.packageName ?: return
        Bg.run({
            val (ok, output) = app.flexdroid.data.Root.run("logcat -d -v raw -s FlexDroid -t 4000")
            val found = HashMap<String, Int>()
            if (ok) for (line in output.lineSequence()) {
                if (!line.startsWith("hits|")) continue
                val parts = line.split('|', limit = 4)
                // Later lines carry higher counts; an app started again begins from one.
                if (parts.size == 4 && parts[1] == target) parts[2].toIntOrNull()?.let { found[parts[3]] = it }
            }
            found
        }) { result ->
            if (isDestroyed) return@run
            val found = result.getOrDefault(HashMap())
            if (found != fired) {
                fired = found
                refresh()
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Publishing sits in the bar as a cloud, where Flex has it.
        menu.add(Menu.NONE, MENU_PUBLISH, Menu.NONE, R.string.cloud_publish)
            .setIcon(R.drawable.ic_tab_cloud).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        menu.add(Menu.NONE, MENU_RENAME, Menu.NONE, R.string.rename)
        menu.add(Menu.NONE, MENU_AI, Menu.NONE, R.string.ai_title)
        menu.add(Menu.NONE, MENU_SHARE, Menu.NONE, R.string.share_patch)
        menu.add(Menu.NONE, MENU_SAVE_FILE, Menu.NONE, R.string.save_file)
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
            MENU_SHARE -> share(patch)
            MENU_SAVE_FILE -> saveFile.launch(fileName(patch))
            MENU_PUBLISH -> confirmPublish(patch)
            MENU_AI -> startActivity(
                Intent(this, AiChatActivity::class.java)
                    .putExtra(Extras.PATCH_ID, patchId)
                    .putExtra(Extras.PACKAGE, patch.packageName)
            )
            MENU_DUPLICATE -> duplicate(patch)
            MENU_SCOPE -> requestScope(patch)
            MENU_RESTART -> restartTarget(patch)
            MENU_DELETE -> confirmDelete(patch)
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    /** Name, description and author; they travel with the patch when it is shared. */
    private fun rename(patch: Patch) {
        fun field(text: String, hintRes: Int, lines: Int) = EditText(this).apply {
            setText(text)
            setHint(hintRes)
            if (lines == 1) setSingleLine() else maxLines = lines
        }
        val name = field(patch.name, R.string.patch_name, 1)
        val description = field(patch.description, R.string.patch_description, 4)
        val author = field(patch.author, R.string.patch_author, 1)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val margin = (20 * resources.displayMetrics.density).toInt()
            setPadding(margin, margin / 2, margin, 0)
            addView(name)
            addView(description)
            addView(author)
        }
        val restart = com.google.android.material.materialswitch.MaterialSwitch(this)
        restart.setText(R.string.patch_needs_restart)
        restart.isChecked = patch.needsRestart
        container.addView(restart)
        val restartHelp = android.widget.TextView(this)
        restartHelp.setText(R.string.patch_needs_restart_help)
        restartHelp.textSize = 13f
        restartHelp.setTextColor(getColor(R.color.hint_text))
        container.addView(restartHelp)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.rename)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                PatchStore.put(
                    patch.copy(
                        name = name.text.toString().trim().ifEmpty { patch.name },
                        description = description.text.toString().trim(),
                        author = author.text.toString().trim(),
                        needsRestart = restart.isChecked
                    )
                )
                refresh()
            }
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
        const val MENU_SHARE = 6
        const val MENU_PUBLISH = 8
        const val MENU_DUPLICATE = 7
        const val MENU_SAVE_FILE = 9
        const val MENU_AI = 10
    }
}
