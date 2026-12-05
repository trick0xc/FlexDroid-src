package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.model.PatchUnit
import app.flexdroid.dex.DexIndex
import app.flexdroid.dex.DexRepo

/** Searchable list of the classes found in the target app's APK. */
class ClassBrowserActivity : BaseListActivity() {

    private lateinit var patchId: String
    private lateinit var targetPackage: String

    private var allClasses: List<String> = emptyList()
    private var index: DexIndex? = null
    private var query = ""
    private var hideLibraries = true
    private var loaded = false

    /** Incremented on every filter request so that stale results are dropped. */
    private var generation = 0

    private val adapter = RowAdapter(
        onClick = { row ->
            when (val payload = row.payload) {
                is String -> openClass(payload)
                // A method found by the search is what the user was looking for: add it.
                is DexIndex.MethodHit -> addUnit(payload)
            }
        },
        // Holding a found method shows the rest of its class instead.
        onLongClick = { row -> (row.payload as? DexIndex.MethodHit)?.let { openClass(it.className) } }
    )

    private fun openClass(className: String) {
        startActivity(
            Intent(this, MethodListActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.PACKAGE, targetPackage)
                .putExtra(Extras.CLASS_NAME, className)
        )
    }

    /** Adds the found method to the patch as a unit and opens it to choose what to change. */
    private fun addUnit(hit: DexIndex.MethodHit) {
        val patch = PatchStore.get(patchId) ?: return
        val method = hit.method
        val unit = PatchUnit(
            className = hit.className,
            methodName = method.name,
            paramTypes = method.paramTypes,
            returnType = method.returnType,
            isStatic = method.isStatic,
            hints = method.strings.take(PatchUnit.MAX_HINTS)
        )
        if (patch.units.none { it.signature == unit.signature }) {
            PatchStore.put(patch.copy(units = patch.units + unit))
            Toast.makeText(this, R.string.unit_added, Toast.LENGTH_SHORT).show()
        }
        startActivity(
            Intent(this, UnitEditorActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.SIGNATURE, unit.signature)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        setTitle(R.string.pick_class)
        list.adapter = adapter
        search.setHint(R.string.search_all)
        enableSearch {
            query = it
            filter()
        }

        load()
    }

    /** Opens the saved index, or processes the app when there is none yet. */
    private fun load() {
        loaded = false
        adapter.submit(emptyList())
        showEmpty(null)
        progress.visibility = View.VISIBLE
        showHeader(getString(R.string.loading_classes))
        val appContext = applicationContext
        Bg.run({
            DexRepo.get(appContext, targetPackage) { done, total ->
                runOnUiThread {
                    if (!isDestroyed && !loaded) showProcessing(done, total)
                }
            }
        }) { result ->
            if (isDestroyed) return@run
            progress.visibility = View.GONE
            findViewById<View>(R.id.processing).visibility = View.GONE
            search.visibility = View.VISIBLE
            loaded = true
            result.onSuccess {
                index = it
                allClasses = it.classNames
                filter()
            }.onFailure {
                showHeader(null)
                showEmpty(getString(R.string.load_failed, it.message ?: it.javaClass.simpleName))
            }
        }
    }

    /** The first visit to an app: a screen of its own while the dex files are read. */
    private fun showProcessing(done: Int, total: Int) {
        val panel = findViewById<View>(R.id.processing)
        if (panel.visibility != View.VISIBLE) {
            panel.visibility = View.VISIBLE
            progress.visibility = View.GONE
            search.visibility = View.GONE
            showHeader(null)
            findViewById<ImageView>(R.id.processing_icon).setImageDrawable(
                runCatching { packageManager.getApplicationIcon(targetPackage) }.getOrNull()
            )
            findViewById<TextView>(R.id.processing_title).text =
                getString(R.string.processing_title, Apps.label(this, targetPackage))
        }
        val bar = findViewById<ProgressBar>(R.id.processing_bar)
        bar.max = total.coerceAtLeast(1)
        bar.progress = done
        findViewById<TextView>(R.id.processing_step).text = getString(R.string.processing_step, done, total)
    }

    /**
     * One search for everything: the classes whose name matches come first and,
     * from two letters on, the methods whose name matches follow them.
     */
    private fun filter() {
        if (!loaded) return
        val request = ++generation
        // "bool getUser": a type word first narrows the methods to those that return it.
        val words = query.trim().split(Regex("\\s+"), 2)
        val returns = if (words.size == 2) RETURN_WORDS[words[0].lowercase()] else null
        val needle = if (returns != null) words[1].trim() else query.trim()
        val source = allClasses
        val methods = index
        val hide = hideLibraries
        val withMethods = methods != null && needle.length >= 2
        if (withMethods) progress.visibility = View.VISIBLE
        Bg.run({
            // With a return type asked for, only methods can match.
            val classes = if (returns != null) emptyList() else source.filter { name ->
                (!hide || !isLibrary(name)) && (needle.isEmpty() || name.contains(needle, true))
            }
            val hits = if (withMethods) {
                methods!!.searchMethods(needle, MAX_METHOD_ROWS, returns) { !hide || !isLibrary(it) }
            } else emptyList()
            Triple(classes.size, classes.take(MAX_ROWS), hits)
        }) { result ->
            if (isDestroyed || request != generation) return@run
            progress.visibility = View.GONE
            val (total, shown, hits) = result.getOrDefault(Triple(0, emptyList(), emptyList()))
            // A search is laid out as Flex's: a "Classes" band, then a "Methods" band whose rows
            // say the class first and the method under it.
            val searching = needle.isNotEmpty()
            val classRows = shown.map { name ->
                Row(
                    title = name.substringAfterLast('.'),
                    subtitle = name.substringBeforeLast('.', ""),
                    chevron = true,
                    payload = name
                )
            }
            val methodRows = hits.map { hit ->
                val method = hit.method
                val words = android.text.SpannableStringBuilder()
                    .append(getString(R.string.search_class_line, hit.className)).append("\n")
                    .append(getString(R.string.search_method_line)).append(" ")
                    .append(Summary.styled(method.isStatic, method.returnType, method.name, method.paramTypes))
                Row(
                    title = words,
                    // Found by a text its code uses, not by its name.
                    extra = hit.matched?.let { getString(R.string.text_match, it) },
                    code = true,
                    payload = hit
                )
            }
            fun band(text: Int) = Row(title = getString(text), section = true)
            adapter.submit(
                (if (searching && classRows.isNotEmpty()) listOf(band(R.string.search_classes)) else emptyList()) +
                    classRows +
                    (if (methodRows.isNotEmpty()) listOf(band(R.string.search_methods)) else emptyList()) +
                    methodRows
            )
            val classText = if (returns != null) getString(R.string.search_by_return, words[0].lowercase())
            else if (total > shown.size) getString(R.string.class_count_limited, shown.size, total)
            else getString(R.string.class_count, total)
            showHeader(
                if (!withMethods) classText
                else classText + "\n" + getString(
                    if (hits.size >= MAX_METHOD_ROWS) R.string.method_count_limited else R.string.method_count,
                    hits.size
                )
            )
            showEmpty(if (total == 0 && hits.isEmpty()) getString(R.string.no_results) else null)
        }
    }

    private fun isLibrary(name: String): Boolean = LIBRARY_PREFIXES.any { name.startsWith(it) }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_LIBRARIES, Menu.NONE, R.string.hide_libraries)
            .setCheckable(true)
            .setChecked(hideLibraries)
        menu.add(Menu.NONE, MENU_REPROCESS, Menu.NONE, R.string.reprocess)
        menu.add(Menu.NONE, MENU_NATIVE, Menu.NONE, R.string.native_title)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_LIBRARIES) {
            hideLibraries = !hideLibraries
            item.isChecked = hideLibraries
            filter()
            return true
        }
        if (item.itemId == MENU_REPROCESS && loaded) {
            DexRepo.forget(applicationContext, targetPackage)
            load()
            return true
        }
        if (item.itemId == MENU_NATIVE) {
            startActivity(
                android.content.Intent(this, NativeLibsActivity::class.java).putExtra(Extras.PACKAGE, targetPackage)
            )
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private companion object {
        const val MAX_METHOD_ROWS = 500
        const val MENU_LIBRARIES = 1
        const val MENU_REPROCESS = 2
        const val MENU_NATIVE = 3

        /** Big apps have hundreds of thousands of classes; the search narrows them down. */
        const val MAX_ROWS = 2000

        /** Words that, typed before the name, ask for methods returning that type. */
        val RETURN_WORDS: Map<String, (String) -> Boolean> = run {
            fun exactly(vararg types: String): (String) -> Boolean = { it in types }
            val text = exactly("Ljava/lang/String;", "Ljava/lang/CharSequence;")
            val yesNo = exactly("Z", "Ljava/lang/Boolean;")
            val anyObject: (String) -> Boolean = { it.startsWith("L") }
            mapOf(
                "bool" to yesNo, "boolean" to yesNo,
                "void" to exactly("V"),
                "int" to exactly("I", "Ljava/lang/Integer;"),
                "long" to exactly("J", "Ljava/lang/Long;"),
                "float" to exactly("F", "Ljava/lang/Float;"),
                "double" to exactly("D", "Ljava/lang/Double;"),
                "byte" to exactly("B", "Ljava/lang/Byte;"),
                "short" to exactly("S", "Ljava/lang/Short;"),
                "char" to exactly("C", "Ljava/lang/Character;"),
                "string" to text, "str" to text,
                "object" to anyObject, "id" to anyObject,
                "list" to exactly("Ljava/util/List;", "Ljava/util/ArrayList;", "Ljava/util/Collection;"),
                "map" to exactly("Ljava/util/Map;", "Ljava/util/HashMap;"),
                "set" to exactly("Ljava/util/Set;", "Ljava/util/HashSet;"),
                "array" to { type: String -> type.startsWith("[") }
            )
        }

        val LIBRARY_PREFIXES = listOf(
            "android.", "androidx.", "kotlin.", "kotlinx.", "java.", "javax.",
            "com.google.", "com.android.", "dalvik.", "org.intellij.", "org.jetbrains."
        )
    }
}
