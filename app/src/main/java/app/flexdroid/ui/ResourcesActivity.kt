package app.flexdroid.ui

import android.os.Bundle
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.dex.ResTable
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.ResValue

/**
 * What the app's resources.arsc lists: texts, flags, numbers, colours, sizes, and the files it
 * names (pictures, fonts, layouts…). Touching one makes a unit that replaces it while the app runs.
 */
class ResourcesActivity : BaseListActivity() {

    private val adapter = RowAdapter(onClick = { row ->
        (row.payload as? ResTable.Item)?.let { item ->
            ResourceUnitDialog.add(this, patchId, item.type, item.name, item.value) { render() }
        }
    })
    private var patchId = ""
    private var targetPackage = ""
    private var items: List<ResTable.Item> = emptyList()
    private var loaded = false
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        title = "resources.arsc"
        hideAction()
        list.adapter = adapter
        enableSearch {
            query = it.trim()
            render()
        }
        showHeader(getString(R.string.cloud_loading))
        val context = applicationContext
        val target = targetPackage
        Bg.run({ ResTable.of(context, target) }) { result ->
            if (isDestroyed) return@run
            items = result.getOrDefault(emptyList())
            loaded = true
            render()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun render() {
        if (!loaded) return
        showHeader(getString(R.string.res_help))
        val changed = PatchStore.get(patchId)?.units.orEmpty().filter { it.isResource }
            .associateBy { it.signature }
        val matching = items.asSequence().filter {
            query.isEmpty() || it.name.contains(query, true) || it.value.contains(query, true) || it.type.contains(query, true)
        }.toList()
        val rows = ArrayList<Row>()
        for (type in ResValue.TYPES) {
            val ofType = matching.filter { it.type == type }
            if (ofType.isEmpty()) continue
            rows += Row(title = type, section = true)
            ofType.forEach { item ->
                val unit = changed[PatchUnit.resource(item.type, item.name, "").signature]
                rows += Row(
                    title = item.name,
                    subtitle = if (item.value.length > 200) item.value.take(200) + "…" else item.value,
                    extra = unit?.let { "→ " + ResValue.describe(it.returnOverride.value) },
                    code = true,
                    payload = item
                )
            }
        }
        adapter.submit(rows)
        showSection(getString(R.string.res_count, items.size))
        showEmpty(if (rows.isEmpty()) getString(if (items.isEmpty()) R.string.res_none else R.string.no_results) else null)
    }

    private companion object {
        const val UNUSED = 0
    }
}
