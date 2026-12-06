package app.flexdroid.dex

import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import app.flexdroid.model.ResValue

/** What an app's resources.arsc lists, read through the system: kind, name and present value. */
object ResTable {

    class Item(val type: String, val name: String, val value: String)

    private const val MAX_MISSES = 512
    private const val MAX_EMPTY_TYPES = 4

    @Volatile private var cachedFor = ""
    @Volatile private var cached: List<Item> = emptyList()

    /** The resources of an installed app; the last app read is kept, as reading takes a while. */
    fun of(context: Context, packageName: String): List<Item> {
        if (cachedFor == packageName && cached.isNotEmpty()) return cached
        // Kept on disk for as long as the app is not updated: opening the list again costs nothing.
        val stamp = runCatching { context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime }.getOrDefault(0L)
        val dir = java.io.File(context.cacheDir, "res")
        val file = java.io.File(dir, "$packageName-$stamp.bin")
        val read = load(file) ?: read(context.packageManager.getResourcesForApplication(packageName)).also { fresh ->
            runCatching {
                dir.mkdirs()
                dir.listFiles()?.forEach { if (it.name.startsWith("$packageName-")) it.delete() }
                save(file, fresh)
            }
        }
        cached = read
        cachedFor = packageName
        return read
    }

    /**
     * Walks the app's own resource ids (0x7f, type, entry) and keeps the ones of a kind a unit can
     * replace. Entries are numbered in a row inside each type, so a long run of misses ends the type.
     */
    private fun save(file: java.io.File, items: List<Item>) {
        val part = java.io.File(file.path + ".part")
        java.io.DataOutputStream(part.outputStream().buffered(1 shl 16)).use { out ->
            out.writeInt(items.size)
            for (item in items) {
                for (text in arrayOf(item.type, item.name, item.value)) {
                    val bytes = text.toByteArray()
                    out.writeInt(bytes.size)
                    out.write(bytes)
                }
            }
        }
        part.renameTo(file)
    }

    private fun load(file: java.io.File): List<Item>? = runCatching {
        if (!file.exists()) return null
        java.io.DataInputStream(file.inputStream().buffered(1 shl 16)).use { input ->
            val count = input.readInt()
            // Kinds repeat thousands of times: one String for each.
            val kinds = HashMap<String, String>()
            fun text(): String {
                val bytes = ByteArray(input.readInt())
                input.readFully(bytes)
                return String(bytes)
            }
            val items = ArrayList<Item>(count)
            repeat(count) {
                val kind = text()
                items += Item(kinds.getOrPut(kind) { kind }, text(), text())
            }
            items.takeIf { it.isNotEmpty() }
        }
    }.getOrNull()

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
                // Asking the system whether the name leads back here would search the whole table
                // for every resource; the first one to carry a name keeps it, as the system does.
                val unique = name != "(name removed)" && name.isNotBlank() && seen.add("$kind/$name")
                found += Item(kind, if (unique) name else ResValue.nameOf(id), if (kind == "dimen") value.replace("dip", "dp") else value)
            }
            if (any) emptyTypes = 0 else emptyTypes++
            type++
        }
        return found
    }
}
