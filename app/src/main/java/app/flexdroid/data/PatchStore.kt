package app.flexdroid.data

import android.content.Context
import android.util.Log
import com.highcapable.yukihookapi.hook.factory.preferences
import app.flexdroid.model.Patch
import app.flexdroid.model.Shared
import java.io.File

/**
 * Keeps the patches in a private JSON file and mirrors them to the framework's
 * remote preferences, which is where the hooked apps read them from.
 */
object PatchStore {

    private lateinit var appContext: Context
    private lateinit var file: File
    private var patches: List<Patch> = emptyList()

    @Volatile
    var serviceAvailable = false
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        file = File(appContext.filesDir, "patches.json")
        patches = Patch.listFromJson(runCatching { file.readText() }.getOrNull())
    }

    @Synchronized
    fun all(): List<Patch> = patches

    @Synchronized
    fun get(id: String?): Patch? = patches.firstOrNull { it.id == id }

    /** Adds the patch, or replaces the one with the same id. */
    @Synchronized
    fun put(patch: Patch) {
        patches = if (patches.any { it.id == patch.id }) {
            patches.map { if (it.id == patch.id) patch else it }
        } else {
            patches + patch
        }
        save()
    }

    /** Puts the patches in the order of these ids; patches not named keep their place after them. */
    @Synchronized
    fun reorder(ids: List<String>) {
        val byId = patches.associateBy { it.id }
        val first = ids.mapNotNull { byId[it] }
        val sorted = first + patches.filter { it.id !in ids }
        if (sorted != patches) {
            patches = sorted
            save()
        }
    }

    @Synchronized
    fun delete(id: String) {
        patches = patches.filter { it.id != id }
        save()
    }

    fun onServiceChanged(available: Boolean) {
        serviceAvailable = available
        if (available) push()
    }

    private fun save() {
        runCatching { file.writeText(Patch.listToJson(patches)) }
            .onFailure { Log.e(Shared.TAG, "Could not save patches", it) }
        push()
    }

    /** How many parts the last sending had, to empty the ones a shorter sending leaves over. */
    private var partsSent = 0

    @Synchronized
    private fun push() {
        if (!serviceAvailable) return
        runCatching {
            // Only what an app acts on is sent: what is switched off and what only this app uses stays here.
            val json = Patch.listToJson(
                patches.filter { it.enabled }.map { patch ->
                    patch.copy(units = patch.units.filter { it.enabled && it.hasEffect }.map { it.copy(hints = emptyList()) })
                }
            )
            val parts = json.chunked(Shared.PART_CHARS)
            val prefs = appContext.preferences(Shared.PREFS_NAME)
            // One part per sending, so none is too big to go through; the note that tells them apart goes last.
            parts.forEachIndexed { index, part -> prefs.edit().putString(Shared.KEY_PART + index, part).apply() }
            for (index in parts.size until maxOf(partsSent, parts.size)) prefs.edit().putString(Shared.KEY_PART + index, "").apply()
            partsSent = parts.size
            prefs.edit()
                .putString(Shared.KEY_META, System.nanoTime().toString() + "|" + parts.size + "|" + json.length)
                // Versions before the parts read this one; left empty, it cannot hold them to an old state.
                .putString(Shared.KEY_PATCHES, "")
                .apply()
        }.onFailure { Log.e(Shared.TAG, "Could not send patches to the framework", it) }
    }
}
