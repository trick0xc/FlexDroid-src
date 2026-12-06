package app.flexdroid.ui

import android.content.res.Resources
import android.os.Bundle
import android.util.TypedValue
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.ResValue

/**
 * What the app's resources.arsc lists: texts, flags, numbers, colours, sizes, and the files it
 * names (pictures, fonts, layouts…). Touching one makes a unit that replaces it while the app runs.
 */
class ResourcesActivity : BaseListActivity() {

    private class Item(val type: String, val name: String, val value: String)

    private val adapter = RowAdapter(onClick = { row ->
        (row.payload as? Item)?.let { item ->
            ResourceUnitDialog.add(this, patchId, item.type, item.name, item.value) { render() }
        }
    })
    private var patchId = ""
    private var targetPackage = ""
    private var items: List<Item> = emptyList()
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
        Bg.run({ read(context.packageManager.getResourcesForApplication(target)) }) { result ->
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

    /**
     * Walks the app's own resource ids (0x7f, type, entry) and keeps the ones of a plain kind.
     * Entries are numbered in a row inside each type, so a long run of misses ends the type.
     */
    private fun read(resources: Resources): List<Item> {
        val found = ArrayList<Item>()
        // Names that cannot tell one resource from another: stripped by the app, or used twice.
        val seen = HashSet<String>()
        val holder = TypedValue()
        var emptyTypes = 0
        var type = 1
        while (type <= 0xFF && emptyTypes < MAX_EMPTY_TYPES) {
            var misses = 0
            var entry = 0
            var typeName: String? = null
            var any = false
            while (entry <= 0xFFFF && misses < MAX_MISSES) {
                val id = (0x7F shl 24) or (type shl 16) or entry
                entry++
                val name = try {
                    resources.getResourceEntryName(id)
                } catch (e: Resources.NotFoundException) {
                    misses++
                    continue
                }
                misses = 0
                any = true
                if (typeName == null) typeName = runCatching { resources.getResourceTypeName(id) }.getOrNull()
                // Ids, attributes and the like are not something to replace: leave the whole type.
                val kind = typeName
                if (kind == null || kind !in ResValue.TYPES) break
                val value = runCatching {
                    when (kind) {
                        // These hold several values, which the raw form cannot carry.
                        "array" -> resources.getTextArray(id).joinToString("\n")
                        "plurals" -> resources.getQuantityText(id, 2).toString()
                        else -> {
                            resources.getValue(id, holder, true)
                            holder.coerceToString()?.toString()
                        }
                    }
                }.getOrNull() ?: ""
                val unique = name != "(name removed)" && name.isNotBlank() && seen.add("$kind/$name") &&
                    runCatching { resources.getIdentifier(name, kind, targetPackage) }.getOrDefault(0) == id
                found += Item(kind, if (unique) name else ResValue.nameOf(id), if (kind == "dimen") value.replace("dip", "dp") else value)
            }
            if (any) emptyTypes = 0 else emptyTypes++
            type++
        }
        return found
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
        const val MAX_MISSES = 4096
        const val MAX_EMPTY_TYPES = 4
    }
}
