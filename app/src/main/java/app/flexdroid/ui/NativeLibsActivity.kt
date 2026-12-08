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

    private val adapter = RowAdapter(onClick = { row ->
        when (val chosen = row.payload) {
            is NativeLibs.Library -> open(chosen)
            // A JNI function is a Java method underneath: its class opens to add the unit there.
            is Pair<*, *> -> startActivity(
                android.content.Intent(this, MethodListActivity::class.java)
                    .putExtra(Extras.PATCH_ID, patchId)
                    .putExtra(Extras.PACKAGE, targetPackage)
                    .putExtra(Extras.CLASS_NAME, chosen.first as String)
            )
            APP -> startActivity(
                android.content.Intent(this, ClassBrowserActivity::class.java)
                    .putExtra(Extras.PATCH_ID, patchId)
                    .putExtra(Extras.PACKAGE, targetPackage)
            )
            RES -> startActivity(
                android.content.Intent(this, ResourcesActivity::class.java)
                    .putExtra(Extras.PATCH_ID, patchId)
                    .putExtra(Extras.PACKAGE, targetPackage)
            )
            // Any other function: the unit makes it return a number.
            is String -> opened?.let { library -> NativeUnitDialog.add(this, patchId, library.name, chosen) { } }
        }
    })
    private var patchId = ""
    private var targetPackage = ""
    private var libraries: List<NativeLibs.Library> = emptyList()
    private var systemLibraries: List<NativeLibs.Library> = emptyList()
    private var opened: NativeLibs.Library? = null
    private var functions: List<String> = emptyList()
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        setTitle(if (patchId.isEmpty()) R.string.native_title else R.string.image_title)
        hideAction()
        list.adapter = adapter
        enableSearch {
            query = it.trim()
            render()
        }
        val targetPackage = targetPackage
        val context = applicationContext
        showHeader(getString(R.string.cloud_loading))
        Bg.run({
            Pair(NativeLibs.list(context, targetPackage), runCatching { NativeLibs.system() }.getOrDefault(emptyList()))
        }) { result ->
            if (isDestroyed) return@run
            libraries = result.getOrNull()?.first ?: emptyList()
            systemLibraries = result.getOrNull()?.second ?: emptyList()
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

    private val readableNames = HashMap<String, String?>()

    private fun readable(symbol: String): String? =
        if (!symbol.startsWith("_Z")) null else readableNames.getOrPut(symbol) { app.flexdroid.dex.Demangler.demangle(symbol) }

    private fun open(library: NativeLibs.Library) {
        opened = library
        functions = emptyList()
        showHeader(getString(R.string.cloud_loading))
        adapter.submit(emptyList())
        Bg.run({ NativeLibs.functions(applicationContext, library) }) { result ->
            if (isDestroyed || opened !== library) return@run
            functions = result.getOrDefault(emptyList())
            render()
        }
    }

    private fun render() {
        val library = opened
        if (library == null) {
            showHeader(getString(if (patchId.isEmpty()) R.string.native_help else R.string.image_help))
            showSection(null)
            val shown = libraries.filter { query.isEmpty() || it.name.contains(query, true) }
            val system = systemLibraries.filter { query.isEmpty() || it.name.contains(query, true) }
            fun band(text: Int) = Row(title = getString(text), section = true)
            fun rows(found: List<NativeLibs.Library>) = found.map {
                Row(title = it.name, subtitle = "${it.abi} · ${it.size / 1024} KB", code = true, chevron = true, payload = it)
            }
            // Laid out as Flex's "Select Mach-O Image": Executable, Embedded Libraries, System Libraries.
            // The executable (the app's own classes) is only offered when reached from "Add units…".
            val app = if (patchId.isEmpty() || query.isNotEmpty()) emptyList() else listOf(
                band(R.string.image_executable),
                Row(
                    title = Apps.label(this, targetPackage),
                    subtitle = getString(R.string.image_app_classes),
                    iconPackage = targetPackage,
                    chevron = true,
                    payload = APP
                ),
                band(R.string.image_resources),
                Row(
                    title = "resources.arsc",
                    subtitle = getString(R.string.image_resources_hint),
                    code = true,
                    chevron = true,
                    payload = RES
                )
            )
            adapter.submit(
                app +
                    (if (shown.isEmpty()) emptyList() else listOf(band(R.string.image_embedded)) + rows(shown)) +
                    (if (system.isEmpty()) emptyList() else listOf(band(R.string.image_system)) + rows(system))
            )
            showEmpty(if (libraries.isEmpty() && systemLibraries.isEmpty() && app.isEmpty()) getString(R.string.native_none) else null)
        } else {
            showHeader(getString(R.string.native_view_only))
            showSection(getString(R.string.native_functions, library.name, functions.size))
            val shown = functions.asSequence().filter {
                query.isEmpty() || it.contains(query, true) || readable(it)?.contains(query, true) == true
            }.take(MAX_ROWS).toList()
            // The functions that can be patched come first: those that implement a Java method.
            val (java, plain) = shown.partition { NativeLibs.jni(it) != null }
            adapter.submit(
                java.map {
                    val (owner, method) = NativeLibs.jni(it)!!
                    Row(
                        title = method,
                        subtitle = owner,
                        extra = getString(R.string.native_jni),
                        code = true,
                        chevron = patchId.isNotEmpty(),
                        payload = if (patchId.isNotEmpty()) Pair(owner, method) else null
                    )
                } + plain.map {
                    // A C++ function is shown as it was written, with the name the library keeps below.
                    val written = readable(it)
                    Row(title = written ?: it, subtitle = if (written == null) null else it, code = true, payload = if (patchId.isNotEmpty()) it else null)
                }
            )
            showEmpty(if (functions.isEmpty()) getString(R.string.native_no_functions) else null)
        }
    }

    private companion object {
        const val MAX_ROWS = 2000
        const val APP = "app"
        const val RES = "res"
    }
}
