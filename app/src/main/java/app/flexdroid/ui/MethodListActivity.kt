package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.dex.DexRepo
import app.flexdroid.dex.MethodInfo
import app.flexdroid.model.PatchUnit

/**
 * Methods of one class. Tapping selects methods; the button adds all selected
 * ones to the patch as units. A method that is already a unit opens its editor.
 */
class MethodListActivity : BaseListActivity() {

    private lateinit var patchId: String
    private lateinit var className: String
    private var methods: List<MethodInfo> = emptyList()
    private lateinit var targetPackage: String

    /** Set when this screen was reached through "superclass" from another class. */
    private var originClass: String? = null

    /** Shown as the first row when the app itself contains the superclass. */
    private var superclass: String? = null

    /** The superclass as declared, even when it belongs to Android and cannot be opened. */
    private var declaredSuperclass: String? = null
    private var loaded = false

    /** Signatures of the methods ticked on this screen. */
    private val selected = LinkedHashSet<String>()

    private val adapter = RowAdapter(onClick = { row ->
        val payload = row.payload
        if (payload is MethodInfo) tap(payload) else if (payload is String) openClass(payload)
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        className = intent.getStringExtra(Extras.CLASS_NAME).orEmpty()
        targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        originClass = intent.getStringExtra(Extras.ORIGIN_CLASS)
        title = className.substringAfterLast('.')
        showHeader(className + "\n" + getString(R.string.select_methods))
        list.adapter = adapter

        progress.visibility = View.VISIBLE
        val appContext = applicationContext
        Bg.run({
            val index = DexRepo.get(appContext, targetPackage)
            val info = index.classInfo(className)
            // Inherited methods live in the superclass, so offer a way up when it is part of the app.
            val parent = info?.superclass?.takeIf { index.classNames.binarySearch(it) >= 0 }
            Triple(parent, info?.superclass, info?.methods ?: emptyList())
        }) { result ->
            if (isDestroyed) return@run
            progress.visibility = View.GONE
            loaded = true
            result.onSuccess {
                superclass = it.first
                declaredSuperclass = it.second
                methods = it.third
                showHeader(
                    className + "\n" + getString(R.string.extends_class, declaredSuperclass ?: "?") +
                        "\n" + (originClass?.let {
                            getString(R.string.only_for_origin, it.substringAfterLast('.'))
                        } ?: getString(R.string.select_methods))
                )
                render()
            }.onFailure {
                showEmpty(getString(R.string.load_failed, it.message ?: it.javaClass.simpleName))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (loaded) render()
    }

    private fun toUnit(method: MethodInfo) = PatchUnit(
        className = className,
        methodName = method.name,
        paramTypes = method.paramTypes,
        returnType = method.returnType,
        isStatic = method.isStatic,
        // Coming from a subclass, the unit starts limited to it so other subclasses are untouched.
        onlyClass = if (method.isStatic) "" else originClass.orEmpty(),
        hints = method.strings.take(PatchUnit.MAX_HINTS)
    )

    private fun existing(): Set<String> =
        PatchStore.get(patchId)?.units?.map { it.signature }?.toSet() ?: emptySet()

    private fun render() {
        val existing = existing()
        selected.removeAll(existing)
        val parentRow = superclass?.let {
            Row(title = getString(R.string.superclass, it.substringAfterLast('.')), subtitle = it, chevron = true, payload = it)
        }
        adapter.submit(listOfNotNull(parentRow) + methods.map { method ->
            val signature = toUnit(method).signature
            Row(
                title = Summary.styled(method.isStatic, method.returnType, method.name, method.paramTypes),
                // The texts say what an obfuscated method is about when its name does not.
                subtitle = method.strings.take(3).joinToString("  ") { "“$it”" }.ifEmpty { null },
                extra = listOfNotNull(
                    if (method.isNative) getString(R.string.native_method) else null,
                    if (signature in existing) getString(R.string.already_added) else null
                ).joinToString(" · ").ifEmpty { null },
                selected = signature in selected,
                code = true,
                payload = method
            )
        })
        showSection(getString(R.string.methods_section, methods.size))
        showEmpty(if (methods.isEmpty() && parentRow == null) getString(R.string.no_methods) else null)

        if (selected.isEmpty()) {
            hideAction()
        } else {
            showAction(R.string.add_selected) { addSelected() }
            action.text = getString(R.string.add_selected, selected.size)
        }
    }

    private fun openClass(name: String) {
        startActivity(
            Intent(this, MethodListActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.PACKAGE, targetPackage)
                .putExtra(Extras.CLASS_NAME, name)
                .putExtra(Extras.ORIGIN_CLASS, originClass ?: className)
        )
    }

    private fun tap(method: MethodInfo) {
        val signature = toUnit(method).signature
        if (signature in existing()) {
            startActivity(
                Intent(this, UnitEditorActivity::class.java)
                    .putExtra(Extras.PATCH_ID, patchId)
                    .putExtra(Extras.SIGNATURE, signature)
            )
            return
        }
        if (!selected.add(signature)) selected.remove(signature)
        render()
    }

    /** Adds the ticked methods as units and goes back to the patch. */
    private fun addSelected() {
        val patch = PatchStore.get(patchId) ?: return
        val existing = existing()
        val added = methods.map { toUnit(it) }.filter { it.signature in selected && it.signature !in existing }
        PatchStore.put(patch.copy(units = patch.units + added))
        startActivity(
            Intent(this, PatchActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }
}
