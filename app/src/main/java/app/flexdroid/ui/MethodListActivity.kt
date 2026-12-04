package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import app.flexdroid.R
import app.flexdroid.data.PatchStore
import app.flexdroid.dex.DexRepo
import app.flexdroid.dex.MethodInfo
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Types

/** Methods of one class. Tapping a method adds it to the patch as a unit and opens the editor. */
class MethodListActivity : BaseListActivity() {

    private lateinit var patchId: String
    private lateinit var className: String
    private var methods: List<MethodInfo> = emptyList()
    private var loaded = false

    private val adapter = RowAdapter(onClick = { row -> pick(row.payload as MethodInfo) })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        patchId = intent.getStringExtra(Extras.PATCH_ID).orEmpty()
        className = intent.getStringExtra(Extras.CLASS_NAME).orEmpty()
        val targetPackage = intent.getStringExtra(Extras.PACKAGE).orEmpty()
        title = className.substringAfterLast('.')
        showHeader(className)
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

    private fun render() {
        val existing = PatchStore.get(patchId)?.units?.map { it.signature }?.toSet() ?: emptySet()
        adapter.submit(methods.map { method ->
            val details = listOf(method.modifiers, Types.short(method.returnType))
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            Row(
                title = method.name + Summary.params(method.paramTypes),
                subtitle = details,
                extra = if (toUnit(method).signature in existing) getString(R.string.already_added) else null,
                payload = method
            )
        })
        showEmpty(if (methods.isEmpty()) getString(R.string.no_methods) else null)
    }

    private fun pick(method: MethodInfo) {
        val patch = PatchStore.get(patchId) ?: return
        val unit = toUnit(method)
        if (patch.units.none { it.signature == unit.signature }) {
            PatchStore.put(patch.copy(units = patch.units + unit))
        }
        startActivity(
            Intent(this, UnitEditorActivity::class.java)
                .putExtra(Extras.PATCH_ID, patchId)
                .putExtra(Extras.SIGNATURE, unit.signature)
        )
    }
}
