package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import app.flexdroid.R
import app.flexdroid.dex.DexRepo

/** Searchable list of the classes found in the target app's APK. */
class ClassBrowserActivity : BaseListActivity() {

    private lateinit var patchId: String
    private lateinit var targetPackage: String

    private var allClasses: List<String> = emptyList()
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
                    if (!isDestroyed && !loaded) showHeader(getString(R.string.processing, done, total))
                }
            }.classNames
        }) { result ->
            if (isDestroyed) return@run
            progress.visibility = View.GONE
            loaded = true
            result.onSuccess {
                allClasses = it
                filter()
            }.onFailure {
                showHeader(null)
                showEmpty(getString(R.string.load_failed, it.message ?: it.javaClass.simpleName))
            }
        }
    }

    private fun filter() {
        if (!loaded) return
        val request = ++generation
        val needle = query.trim()
        val source = allClasses
        val hide = hideLibraries
        Bg.run({
            val matches = source.filter { name ->
                (!hide || !isLibrary(name)) && (needle.isEmpty() || name.contains(needle, true))
            }
            Pair(matches.size, matches.take(MAX_ROWS))
        }) { result ->
            if (isDestroyed || request != generation) return@run
            val (total, shown) = result.getOrDefault(Pair(0, emptyList()))
            adapter.submit(shown.map { name ->
                Row(
                    title = name.substringAfterLast('.'),
                    subtitle = name.substringBeforeLast('.', ""),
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

    private fun isLibrary(name: String): Boolean = LIBRARY_PREFIXES.any { name.startsWith(it) }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_LIBRARIES, Menu.NONE, R.string.hide_libraries)
            .setCheckable(true)
            .setChecked(hideLibraries)
        menu.add(Menu.NONE, MENU_REPROCESS, Menu.NONE, R.string.reprocess)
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
        return super.onOptionsItemSelected(item)
    }

    private companion object {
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
