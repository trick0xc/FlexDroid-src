package app.flexdroid.dex

import android.content.Context
import app.flexdroid.data.PatchStore
import app.flexdroid.model.PatchUnit

/**
 * Points the units of a patch at the installed version of the app on its own. A patch made
 * on one version of an obfuscated app names methods that are called something else on
 * another; each unit carries the texts its method used, and the method that still uses them
 * (and takes and returns the same kinds of values) is the one it moves to.
 *
 * A unit only moves when one method is clearly the match. Anything less sure is left for
 * the user to choose in the patch screen.
 */
object AutoRepair {

    /** How many units were moved and how many still point at nothing. */
    class Outcome(val moved: Int, val left: Int)

    /** At least this alike, and this far ahead of the runner-up, to move without asking. */
    private const val SURE = 0.6
    private const val AHEAD = 0.2

    /** Blocks: reads (and, the first time, builds) the index of the app. */
    fun run(context: Context, patchId: String): Outcome {
        val patch = PatchStore.get(patchId) ?: return Outcome(0, 0)
        val installed = runCatching { context.packageManager.getApplicationInfo(patch.packageName, 0) }.isSuccess
        if (!installed || patch.units.none { !it.isNative }) return Outcome(0, 0)
        val index = DexRepo.get(context, patch.packageName)
        fun exists(unit: PatchUnit) = index.methodsOf(unit.className).any {
            it.name == unit.methodName && it.paramTypes == unit.paramTypes && it.returnType == unit.returnType
        } || Platform.has(unit)

        val taken = patch.units.filter { it.isNative || exists(it) }.map { it.signature }.toHashSet()
        var moved = 0
        var left = 0
        val units = patch.units.map { unit ->
            if (unit.isNative || unit.signature in taken) return@map unit
            val found = index.findSimilar(
                unit.paramTypes, unit.returnType, unit.isStatic, unit.isConstructor, unit.hints, 2
            )
            val best = found.firstOrNull()
            val second = found.getOrNull(1)
            val sure = best != null && best.score >= SURE && (second == null || best.score - second.score >= AHEAD)
            val target = if (sure) unit.copy(
                className = best!!.className,
                methodName = best.method.name,
                paramTypes = best.method.paramTypes,
                returnType = best.method.returnType,
                onlyClass = if (unit.onlyClass == unit.className) best.className else unit.onlyClass,
                hints = best.method.strings.take(PatchUnit.MAX_HINTS)
            ) else null
            // Two units never end on the same method.
            if (target != null && taken.add(target.signature)) {
                moved++
                target
            } else {
                left++
                unit
            }
        }
        if (moved > 0) {
            // The patch may have been edited meanwhile: only the units that moved are replaced.
            val before = patch.units.map { it.signature }
            PatchStore.get(patchId)?.let { now ->
                PatchStore.put(now.copy(units = now.units.map { unit ->
                    val at = before.indexOf(unit.signature)
                    if (at >= 0) units[at].let { changed -> if (changed.signature != unit.signature) changed else unit } else unit
                }))
            }
        }
        return Outcome(moved, left)
    }
}
