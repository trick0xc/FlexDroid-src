package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import app.flexdroid.R
import app.flexdroid.dex.DexIndex
import app.flexdroid.dex.DexRepo

/** Searchable list of the classes found in the target app's APK. */
class ClassBrowserActivity : BaseListActivity() {

    private lateinit var patchId: String
    private lateinit var targetPackage: String

    private var allClasses: List<String> = emptyList()
    private var index: DexIndex? = null

    /** When true the search box looks for method names instead of class names. */
    private var methodMode = false
    private var query = ""
    private var hideLibraries = true
    private var loaded = false

    /** Incremented on every filter request so that stale results are dropped. */
    private var generation = 0

    private val adapter = RowAdapter(onClick = { row ->
        startActivity(
            Intent(this, MethodListActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.PACKAGE, targetPackage)
                .putExtra(Extras.CLASS_NAME, row.payload as String)
        )
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        setTitle(R.string.pick_class)
        list.adapter = adapter
        search.setHint(R.string.search_classes)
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

    private fun filter() {
        if (!loaded) return
        val request = ++generation
        val needle = query.trim()
        val source = allClasses
        val hide = hideLibraries
        if (methodMode) {
            searchMethods(request, needle, hide)
            return
        }
        Bg.run({
            val matches = source.filter { name ->
                (!hide || !isLibrary(name)) && (needle.isEmpty() || name.contains(needle, true))
            }
            Pair(matches.size, matches.take(MAX_ROWS))
        }) { result ->
            if (isDestroyed || request != generation) return@run
            progress.visibility = View.GONE
            val (total, shown) = result.getOrDefault(Pair(0, emptyList()))
            adapter.submit(shown.map { name ->
                Row(
                    title = name.substringAfterLast('.'),
                    subtitle = name.substringBeforeLast('.', ""),
                    chevron = true,
                    payload = name
                )
            })
            showHeader(
                if (total > shown.size) getString(R.string.class_count_limited, shown.size, total)
                else getString(R.string.class_count, total)
            )
            showEmpty(if (total == 0) getString(R.string.no_classes) else null)
        }
    }

    private fun searchMethods(request: Int, needle: String, hide: Boolean) {
        val source = index ?: return
        if (needle.length < 2) {
            adapter.submit(emptyList())
            showHeader(getString(R.string.method_search_hint))
            showEmpty(null)
            return
        }
        progress.visibility = View.VISIBLE
        Bg.run({
            source.searchMethods(needle, MAX_METHOD_ROWS) { !hide || !isLibrary(it) }
        }) { result ->
            if (isDestroyed || request != generation) return@run
            progress.visibility = View.GONE
            val hits = result.getOrDefault(emptyList())
            adapter.submit(hits.map { hit ->
                val method = hit.method
                Row(
                    title = Summary.styled(method.isStatic, method.returnType, method.name, method.paramTypes),
                    subtitle = hit.className,
                    code = true,
                    chevron = true,
                    payload = hit.className
                )
            })
            showHeader(
                if (hits.size >= MAX_METHOD_ROWS) getString(R.string.method_count_limited, hits.size)
                else getString(R.string.method_count, hits.size)
            )
            showEmpty(if (hits.isEmpty()) getString(R.string.no_methods_found) else null)
        }
    }

    private fun isLibrary(name: String): Boolean = LIBRARY_PREFIXES.any { name.startsWith(it) }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_MODE, Menu.NONE, modeTitle())
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        menu.add(Menu.NONE, MENU_LIBRARIES, Menu.NONE, R.string.hide_libraries)
            .setCheckable(true)
            .setChecked(hideLibraries)
        menu.add(Menu.NONE, MENU_REPROCESS, Menu.NONE, R.string.reprocess)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_MODE) {
            methodMode = !methodMode
            item.setTitle(modeTitle())
            search.setHint(if (methodMode) R.string.search_methods else R.string.search_classes)
            filter()
            return true
        }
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
        return super.onOptionsItemSelected(item)
    }

    /** The toolbar button names the mode it switches to. */
    private fun modeTitle(): Int = if (methodMode) R.string.mode_to_classes else R.string.mode_to_methods

    private companion object {
        const val MENU_MODE = 3
        const val MAX_METHOD_ROWS = 500
        const val MENU_LIBRARIES = 1
        const val MENU_REPROCESS = 2

        /** Big apps have hundreds of thousands of classes; the search narrows them down. */
        const val MAX_ROWS = 2000

        val LIBRARY_PREFIXES = listOf(
            "android.", "androidx.", "kotlin.", "kotlinx.", "java.", "javax.",
            "com.google.", "com.android.", "dalvik.", "org.intellij.", "org.jetbrains."
        )
    }
}
