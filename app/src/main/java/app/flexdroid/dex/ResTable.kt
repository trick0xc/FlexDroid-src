package app.flexdroid.dex

import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import app.flexdroid.model.ResValue

/** What an app's resources.arsc lists, read through the system: kind, name and present value. */
object ResTable {

    class Item(val type: String, val name: String, val value: String)

    private const val MAX_MISSES = 4096
    private const val MAX_EMPTY_TYPES = 4

    @Volatile private var cachedFor = ""
    @Volatile private var cached: List<Item> = emptyList()

    /** The resources of an installed app; the last app read is kept, as reading takes a while. */
    fun of(context: Context, packageName: String): List<Item> {
        if (cachedFor == packageName && cached.isNotEmpty()) return cached
        val read = read(context.packageManager.getResourcesForApplication(packageName), packageName)
        cached = read
        cachedFor = packageName
        return read
    }

    /**
     * Walks the app's own resource ids (0x7f, type, entry) and keeps the ones of a kind a unit can
     * replace. Entries are numbered in a row inside each type, so a long run of misses ends the type.
     */
    private fun read(resources: Resources, packageName: String): List<Item> {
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
                    runCatching { resources.getIdentifier(name, kind, packageName) }.getOrDefault(0) == id
                found += Item(kind, if (unique) name else ResValue.nameOf(id), if (kind == "dimen") value.replace("dip", "dp") else value)
            }
            if (any) emptyTypes = 0 else emptyTypes++
            type++
        }
        return found
    }
}
