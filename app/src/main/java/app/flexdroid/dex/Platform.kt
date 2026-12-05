package app.flexdroid.dex

import app.flexdroid.model.PatchUnit

/**
 * Methods of Android itself (android.*, java.*, …). They are not inside the app's APK, so the
 * app's index does not list them, yet a unit can point at one and it works in every app.
 */
object Platform {

    /** Whether the unit's method belongs to a class Android gives every app. */
    fun has(unit: PatchUnit): Boolean {
        val owner = runCatching { Class.forName(unit.className, false, Any::class.java.classLoader) }.getOrNull()
            ?: return false
        val count = unit.paramTypes.size
        return runCatching {
            if (unit.isConstructor) owner.declaredConstructors.any { it.parameterTypes.size == count }
            else owner.declaredMethods.any { it.name == unit.methodName && it.parameterTypes.size == count }
        }.getOrDefault(true)
    }
}
