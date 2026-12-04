package app.flexdroid.dex

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import java.io.File

/** A method as declared in the dex file. Types are dex descriptors. */
data class MethodInfo(
    val name: String,
    val paramTypes: List<String>,
    val returnType: String,
    val accessFlags: Int
) {
    val isStatic: Boolean get() = AccessFlags.STATIC.isSet(accessFlags)

    val modifiers: String
        get() = buildList {
            when {
                AccessFlags.PUBLIC.isSet(accessFlags) -> add("public")
                AccessFlags.PROTECTED.isSet(accessFlags) -> add("protected")
                AccessFlags.PRIVATE.isSet(accessFlags) -> add("private")
            }
            if (isStatic) add("static")
            if (AccessFlags.FINAL.isSet(accessFlags)) add("final")
            if (AccessFlags.NATIVE.isSet(accessFlags)) add("native")
        }.joinToString(" ")
}

/**
 * The class list of an installed app, read straight from its APK files.
 * Only the names are kept in memory; methods are read again on demand.
 */
class DexIndex private constructor(
    /** Class names in Java form (`com.foo.Bar$Baz`), sorted. */
    val classNames: List<String>,
    private val sources: Map<String, Source>
) {
    private class Source(val apk: String, val entry: String)

    fun methodsOf(className: String): List<MethodInfo> {
        val source = sources[className] ?: return emptyList()
        val descriptor = "L" + className.replace('.', '/') + ";"
        val container = DexFileFactory.loadDexContainer(File(source.apk), Opcodes.getDefault())
        val dex = container.getEntry(source.entry)?.dexFile ?: return emptyList()
        val classDef = dex.classes.firstOrNull { it.type == descriptor } ?: return emptyList()
        return classDef.methods
            .filter { it.name != "<clinit>" && !AccessFlags.ABSTRACT.isSet(it.accessFlags) }
            .map { method ->
                MethodInfo(
                    name = method.name,
                    paramTypes = method.parameterTypes.map { it.toString() },
                    returnType = method.returnType,
                    accessFlags = method.accessFlags
                )
            }
            .sortedWith(compareBy({ it.name }, { it.paramTypes.size }))
    }

    companion object {
        /** Reads every dex file of the given APKs (base APK plus splits). */
        fun load(apkPaths: List<String>): DexIndex {
            val sources = HashMap<String, Source>()
            for (apk in apkPaths) {
                val container = runCatching {
                    DexFileFactory.loadDexContainer(File(apk), Opcodes.getDefault())
                }.getOrNull() ?: continue // a split without code has no dex file
                for (entry in container.dexEntryNames) {
                    val dex = runCatching { container.getEntry(entry)?.dexFile }.getOrNull() ?: continue
                    val source = Source(apk, entry)
                    for (classDef in dex.classes) {
                        val type = classDef.type
                        if (type.length < 3) continue
                        val name = type.substring(1, type.length - 1).replace('/', '.')
                        if (!sources.containsKey(name)) sources[name] = source
                    }
                }
            }
            return DexIndex(sources.keys.sorted(), sources)
        }
    }
}
