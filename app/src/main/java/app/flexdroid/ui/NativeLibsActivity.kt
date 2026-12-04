package app.flexdroid.ui

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import app.flexdroid.R
import app.flexdroid.dex.NativeLibs

/**
 * The app's native libraries, the nearest thing Android has to Flex's "Select Mach-O Image":
 * first the libraries, then the functions the chosen one exports.
 */
class NativeLibsActivity : BaseListActivity() {

    private val adapter = RowAdapter(onClick = { row -> (row.payload as? NativeLibs.Library)?.let { open(it) } })
    private var libraries: List<NativeLibs.Library> = emptyList()
    private var opened: NativeLibs.Library? = null
    private var functions: List<String> = emptyList()
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.native_title)
        hideAction()
        list.adapter = adapter
        enableSearch {
            query = it.trim()
            render()
        }
        val targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        val context = applicationContext
        showHeader(getString(R.string.cloud_loading))
        Bg.run({ NativeLibs.list(context, targetPackage) }) { result ->
            if (isDestroyed) return@run
            libraries = result.getOrDefault(emptyList())
            render()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (opened != null) {
                    opened = null
                    functions = emptyList()
                    render()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    private fun open(library: NativeLibs.Library) {
        opened = library
        functions = emptyList()
        showHeader(getString(R.string.cloud_loading))
        adapter.submit(emptyList())
        Bg.run({ NativeLibs.functions(library) }) { result ->
            if (isDestroyed || opened !== library) return@run
            functions = result.getOrDefault(emptyList())
            render()
        }
    }

    private fun render() {
        val library = opened
        if (library == null) {
            showHeader(getString(R.string.native_help))
            showSection(getString(R.string.native_libraries, libraries.size))
            val shown = libraries.filter { query.isEmpty() || it.name.contains(query, true) }
            adapter.submit(shown.map {
                Row(title = it.name, subtitle = "${it.abi} · ${it.size / 1024} KB", code = true, chevron = true, payload = it)
            })
            showEmpty(if (libraries.isEmpty()) getString(R.string.native_none) else null)
        } else {
            showHeader(getString(R.string.native_view_only))
            showSection(getString(R.string.native_functions, library.name, functions.size))
            val shown = functions.asSequence().filter { query.isEmpty() || it.contains(query, true) }.take(MAX_ROWS).toList()
            adapter.submit(shown.map { Row(title = it, code = true) })
            showEmpty(if (functions.isEmpty()) getString(R.string.native_no_functions) else null)
        }
    }

    private companion object {
        const val MAX_ROWS = 2000
    }
}
