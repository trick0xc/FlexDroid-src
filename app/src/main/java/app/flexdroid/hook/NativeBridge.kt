package app.flexdroid.hook

import android.util.Log
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Shared

/**
 * The units that point at a function of a native library, handed to libflexnative.so, which
 * replaces each function by one that returns the unit's value, changes its arguments, or both.
 */
object NativeBridge {

    /** Loading the library is what makes the framework give it its hook function. */
    private val loaded: Boolean by lazy {
        runCatching { System.loadLibrary("flexnative") }
            .onFailure { Log.e(Shared.TAG, "native: could not load libflexnative.so", it) }
            .isSuccess
    }
    private var active = false

    /** Replaces the native units in force by [units]. */
    @Synchronized
    fun apply(units: List<PatchUnit>) {
        if (units.isEmpty() && !active) return
        if (!loaded) return
        clear()
        active = units.isNotEmpty()
        if (units.isEmpty()) return
        if (!ready()) {
            Log.e(Shared.TAG, "native: this Xposed framework gave the module no native hook; ${units.size} unit(s) ignored")
            return
        }
        for (unit in units) {
            val keepsResult = unit.returnOverride.mode == app.flexdroid.model.Mode.KEEP
            val value = if (keepsResult) 0L else unit.nativeValue
            if (value == null) {
                Log.e(Shared.TAG, "native: \"${unit.returnOverride.value}\" is not a whole number (${unit.methodName})")
                continue
            }
            var mask = 0
            val args = LongArray(PatchUnit.NATIVE_ARGS)
            for ((index, number) in unit.nativeArgs) {
                mask = mask or (1 shl index)
                args[index] = number
            }
            when (set(unit.nativeLibrary, unit.methodName, !keepsResult, value, mask, args)) {
                1 -> Log.i(Shared.TAG, "native: ${unit.methodName} waits for ${unit.nativeLibrary} to be loaded")
                0 -> Log.e(Shared.TAG, "native: too many native units; ${unit.methodName} ignored")
                -1 -> Log.e(Shared.TAG, "native: name too long: ${unit.methodName}")
            }
        }
    }

    @JvmStatic external fun ready(): Boolean
    @JvmStatic external fun clear()
    @JvmStatic external fun set(library: String, symbol: String, hasValue: Boolean, value: Long, argMask: Int, args: LongArray): Int
}
