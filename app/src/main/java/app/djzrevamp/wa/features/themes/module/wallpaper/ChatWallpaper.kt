package app.djzrevamp.wa.features.themes.module.wallpaper

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Hooker

/**
 * Xposed hook that replaces WhatsApp's chat-wallpaper backgrounds with
 * user-supplied media. Its Java counterpart in the decompiled APK uses
 * reflection to walk `declaredFields` of a WhatsApp internal class and
 * swap the drawable reference — kept here as a port target.
 *
 * NOTE: this file is referenced via the manifest-less "module" side of
 * libxposed; the ModuleEntry (loader) attaches it at hook time inside
 * the WhatsApp process.
 */
object ChatWallpaper {

    val picker: Hooker = Hooker { _ -> null /* no-op until the field swap is ported */ }

    /** Reflectively find a non-static field of [owner] that holds a value equal to [current]. */
    fun findField(owner: Any, current: Any?): java.lang.reflect.Field? {
        val fields = owner.javaClass.declaredFields
            .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .onEach { it.isAccessible = true }
        return fields.firstOrNull { it.get(owner) == current }
    }

    /** Hook entry — called by the libxposed module loader. */
    fun install(xposed: XposedInterface) {
        xposed.log("ChatWallpaper hook installed (stub)")
    }
}
