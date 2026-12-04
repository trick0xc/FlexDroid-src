package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.highcapable.yukihookapi.YukiHook
import app.flexdroid.BuildConfig
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.data.Root
import app.flexdroid.data.ScopeHelper
import app.flexdroid.model.Patch
import java.util.UUID

/** Home: the patches as a grid of cards, each with its on/off switch. */
class MainActivity : AppCompatActivity() {

    private lateinit var header: TextView
    private var query = ""

    private val adapter = PatchCardAdapter(
        onCreate = { pickApp.launch(Intent(this, AppPickerActivity::class.java)) },
        onOpen = { patch -> openPatch(patch.id) },
        onLongClick = { patch -> confirmDelete(patch) },
        onToggle = { patch, checked ->
            PatchStore.put(patch.copy(enabled = checked))
            // The target reads the patches when it starts, so restart it if it is open.
            Restarter.restart(this, patch.packageName, onlyIfRunning = true)
            // Posted so the list is not rebuilt while the switch is still animating.
            header.post { refresh() }
        }
    )

    private val pickApp = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val packageName = result.data?.getStringExtra(Extras.PACKAGE)
        if (result.resultCode == RESULT_OK && packageName != null) askName(packageName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))
        supportActionBar?.setDisplayShowTitleEnabled(false)

        header = findViewById(R.id.header)
        val list = findViewById<RecyclerView>(R.id.list)
        list.layoutManager = GridLayoutManager(this, 2)
        list.adapter = adapter

        findViewById<EditText>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty().trim()
                refresh()
            }
        })

        showStatus(false)
        YukiHook.Status.observeFrameworkService(lifecycle) { available ->
            runOnUiThread { showStatus(available) }
        }
    }

    private fun showStatus(active: Boolean) {
        val status = getString(if (active) R.string.status_active else R.string.status_inactive)
        header.text = status + "\n" + getString(R.string.version, BuildConfig.VERSION_NAME)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val visible = PatchStore.all().filter { patch ->
            query.isEmpty() || patch.name.contains(query, true) ||
                patch.packageName.contains(query, true) ||
                Apps.label(this, patch.packageName).contains(query, true)
        }
        adapter.submit(visible, withCreateCard = query.isEmpty())
    }

    private fun askName(packageName: String) {
        val input = EditText(this).apply {
            setText(Apps.label(this@MainActivity, packageName))
            setSingleLine()
            selectAll()
        }
        val picker = Gradients.Picker(this, selected = (0 until Gradients.count).random())
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val margin = (20 * resources.displayMetrics.density).toInt()
            setPadding(margin, margin / 2, margin, 0)
            addView(input)
            addView(picker.view)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.patch_name)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { packageName }
                val patch = Patch(UUID.randomUUID().toString(), name, packageName, color = picker.selected)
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
        menu.add(Menu.NONE, MENU_IMPORT, Menu.NONE, R.string.import_patch)
        menu.add(Menu.NONE, MENU_LOG, Menu.NONE, R.string.view_log)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_IMPORT) {
            importPatch()
            return true
        }
        if (item.itemId == MENU_LOG) {
            showLog()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** Asks for the text produced by "Compartilhar patch" and adds it as a new patch. */
    private fun importPatch() {
        val input = EditText(this).apply {
            hint = getString(R.string.import_hint)
            minLines = 4
            maxLines = 8
            // Offer what was just copied, when it looks like a patch.
            val clipboard = getSystemService(android.content.ClipboardManager::class.java)
            val copied = runCatching {
                clipboard?.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
            }.getOrNull().orEmpty().trim()
            if (copied.startsWith("{") && copied.contains("\"units\"")) setText(copied)
        }
        val container = LinearLayout(this).apply {
            val margin = (20 * resources.displayMetrics.density).toInt()
            setPadding(margin, margin / 2, margin, 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_patch)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val patch = Patch.importFromJson(input.text.toString(), UUID.randomUUID().toString())
                if (patch == null) {
                    android.widget.Toast.makeText(this, R.string.import_failed, android.widget.Toast.LENGTH_LONG).show()
                } else {
                    PatchStore.put(patch)
                    openPatch(patch.id)
                }
            }
            .show()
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
        const val MENU_IMPORT = 2
    }
}
