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
    private var loaded = false

    /** Signatures of the methods ticked on this screen. */
    private val selected = LinkedHashSet<String>()

    private val adapter = RowAdapter(onClick = { row -> tap(row.payload as MethodInfo) })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        className = intent.getStringExtra(Extras.CLASS_NAME).orEmpty()
        val targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        title = className.substringAfterLast('.')
        showHeader(className + "\n" + getString(R.string.select_methods))
        list.adapter = adapter

        progress.visibility = View.VISIBLE
        val appContext = applicationContext
        Bg.run({ DexRepo.get(appContext, targetPackage).methodsOf(className) }) { result ->
            if (isDestroyed) return@run
            progress.visibility = View.GONE
            loaded = true
            result.onSuccess {
                methods = it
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
        isStatic = method.isStatic
    )

    private fun existing(): Set<String> =
        PatchStore.get(patchId)?.units?.map { it.signature }?.toSet() ?: emptySet()

    private fun render() {
        val existing = existing()
        selected.removeAll(existing)
        adapter.submit(methods.map { method ->
            val signature = toUnit(method).signature
            Row(
                title = Summary.signature(method.isStatic, method.returnType, method.name, method.paramTypes),
                extra = if (signature in existing) getString(R.string.already_added) else null,
                selected = signature in selected,
                code = true,
                payload = method
            )
        })
        showEmpty(if (methods.isEmpty()) getString(R.string.no_methods) else null)

        if (selected.isEmpty()) {
            hideAction()
        } else {
            showAction(R.string.add_selected) { addSelected() }
            action.text = getString(R.string.add_selected, selected.size)
        }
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
