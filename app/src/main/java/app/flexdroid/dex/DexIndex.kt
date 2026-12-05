package app.flexdroid.dex

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.ReferenceType
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** A method as declared in the dex file. Types are dex descriptors. */
data class MethodInfo(
    val name: String,
    val paramTypes: List<String>,
    val returnType: String,
    val accessFlags: Int,
    /**
     * Text constants the method's code uses. In an obfuscated app the names mean nothing
     * and change with every version, while these texts usually stay.
     */
    val strings: List<String> = emptyList()
) {
    val isStatic: Boolean get() = AccessFlags.STATIC.isSet(accessFlags)

    /** Declared in Java but implemented in a native library (JNI). It can be hooked like any other. */
    val isNative: Boolean get() = AccessFlags.NATIVE.isSet(accessFlags)
}

/** What is stored for one class. [superclass] is in Java form, null when unknown. */
class ClassInfo(val superclass: String?, val methods: List<MethodInfo>)

/**
 * Every class and method of an installed app, extracted once from its APK files
 * and kept on disk so that later visits open at once.
 *
 * Two files are written per app:
 * - `classes.idx`: the cache key, then each class name with the position of its methods
 * - `methods.bin`: the methods of each class and the texts their code uses, read only
 *   when a class is opened or a search runs
 *
 * Only the class names stay in memory.
 */
class DexIndex private constructor(
    /** Class names in Java form (`com.foo.Bar$Baz`), sorted. */
    val classNames: List<String>,
    private val offsets: LongArray,
    private val methodsFile: File
) {

    fun methodsOf(className: String): List<MethodInfo> = classInfo(className)?.methods ?: emptyList()

    /** The superclass and methods of a class, or null when the app has no such class. */
    fun classInfo(className: String): ClassInfo? {
        val position = classNames.binarySearch(className)
        if (position < 0) return null
        FileInputStream(methodsFile).use { stream ->
            stream.channel.position(offsets[position])
            val input = DataInputStream(BufferedInputStream(stream, 8192))
            val superclass = input.readUTF()
            val methods = List(input.readInt()) {
                val name = input.readUTF()
                val flags = input.readInt()
                val returnType = input.readUTF()
                val params = List(input.readUnsignedShort()) { input.readUTF() }
                val strings = List(input.readUnsignedShort()) { input.readUTF() }
                MethodInfo(name, params, returnType, flags, strings)
            }
            return ClassInfo(superclass.ifEmpty { null }, methods)
        }
    }

    /**
     * A method found by a search and the class that declares it. [matched] is the text
     * constant that made it match, when it was not found by its name.
     */
    class MethodHit(val className: String, val method: MethodInfo, val matched: String? = null)

    /** Calls [visit] for every method of every class accepted by [accept], until it returns false. */
    private fun scan(accept: (String) -> Boolean, visit: (String, MethodInfo) -> Boolean) {
        val order = classNames.indices.sortedBy { offsets[it] }
        DataInputStream(BufferedInputStream(FileInputStream(methodsFile), 1 shl 16)).use { input ->
            for (position in order) {
                val className = classNames[position]
                val wanted = accept(className)
                input.readUTF()
                repeat(input.readInt()) {
                    val name = input.readUTF()
                    val flags = input.readInt()
                    val returnType = input.readUTF()
                    val params = List(input.readUnsignedShort()) { input.readUTF() }
                    val strings = List(input.readUnsignedShort()) { input.readUTF() }
                    if (wanted && !visit(className, MethodInfo(name, params, returnType, flags, strings))) return
                }
            }
        }
    }

    /**
     * Looks for methods whose name contains [needle] or, from three letters on, whose code
     * uses a text that contains it. With [returns], only methods whose return type it accepts
     * are kept ("bool getUser"). Reads the whole method file once.
     */
    fun searchMethods(
        needle: String, limit: Int, returns: ((String) -> Boolean)? = null, accept: (String) -> Boolean
    ): List<MethodHit> {
        val byName = ArrayList<MethodHit>()
        val byText = ArrayList<MethodHit>()
        val texts = needle.length >= 3
        scan(accept) { className, method ->
            if (returns != null && !returns(method.returnType)) {
                // Not the kind of method asked for.
            } else if (method.name.contains(needle, ignoreCase = true)) {
                byName += MethodHit(className, method)
            } else if (texts && byText.size < limit) {
                method.strings.firstOrNull { it.contains(needle, ignoreCase = true) }
                    ?.let { byText += MethodHit(className, method, it) }
            }
            byName.size < limit
        }
        return (byName + byText).take(limit)
    }

    /** A candidate for a unit whose method is gone, with how alike it is from 0 to 1. */
    class Similar(val className: String, val method: MethodInfo, val score: Double)

    /**
     * Finds where a method went after an update renamed it. A candidate must take and return
     * the same kinds of values (types of the app itself may have been renamed too, so those
     * only have to be app types again) and is ranked by how many of the [strings] it still uses.
     */
    fun findSimilar(
        paramTypes: List<String>,
        returnType: String,
        isStatic: Boolean,
        isConstructor: Boolean,
        strings: List<String>,
        limit: Int
    ): List<Similar> {
        if (strings.isEmpty()) return emptyList()
        val wanted = strings.toSet()
        val shape = paramTypes.map { shapeOf(it) } + shapeOf(returnType)
        val result = ArrayList<Similar>()
        scan({ true }) { className, method ->
            if (method.isStatic == isStatic && (method.name == "<init>") == isConstructor &&
                method.paramTypes.size == paramTypes.size && method.strings.isNotEmpty()) {
                val common = method.strings.count { it in wanted }
                if (common > 0 && method.paramTypes.map { shapeOf(it) } + shapeOf(method.returnType) == shape) {
                    val score = common.toDouble() / (wanted.size + method.strings.size - common)
                    result += Similar(className, method, score)
                }
            }
            true
        }
        return result.sortedByDescending { it.score }.take(limit)
    }

    /** A type as it is compared between versions: the app's own classes all count as the same. */
    private fun shapeOf(type: String): String {
        val element = type.trimStart('[')
        if (!element.startsWith("L")) return type
        val name = element.substring(1, element.length - 1).replace('/', '.')
        return if (classNames.binarySearch(name) >= 0) type.substring(0, type.length - element.length) + "L*;" else type
    }

    companion object {
        /** `Lcom/foo/Bar;` -> `com.foo.Bar`; empty for a missing type. */
        private fun javaName(type: String?): String =
            if (type == null || type.length < 3) "" else type.substring(1, type.length - 1).replace('/', '.')

        private const val CLASSES = "classes.idx"
        private const val METHODS = "methods.bin"
        private const val FORMAT = 3

        /** Longer texts are cut and extra ones dropped, to keep the index small. */
        private const val MAX_STRING = 80
        private const val MAX_STRINGS = 16

        /** The distinct text constants used by a method's code. */
        private fun stringsOf(method: Method): List<String> = runCatching {
            val implementation = method.implementation ?: return emptyList()
            val found = LinkedHashSet<String>()
            for (instruction in implementation.instructions) {
                if (instruction !is ReferenceInstruction || instruction.referenceType != ReferenceType.STRING) continue
                val text = (instruction.reference as StringReference).string.trim()
                if (text.length < 2) continue
                found += if (text.length > MAX_STRING) text.substring(0, MAX_STRING) else text
                if (found.size >= MAX_STRINGS) break
            }
            found.toList()
        }.getOrDefault(emptyList())

        /** Opens an index saved earlier, or returns null when there is none for this [key]. */
        fun open(dir: File, key: String): DexIndex? = runCatching {
            val methodsFile = File(dir, METHODS)
            if (!methodsFile.isFile) return null
            DataInputStream(BufferedInputStream(FileInputStream(File(dir, CLASSES)), 1 shl 16)).use { input ->
                if (input.readInt() != FORMAT || input.readUTF() != key) return null
                val count = input.readInt()
                val names = ArrayList<String>(count)
                val offsets = LongArray(count)
                for (i in 0 until count) {
                    names += input.readUTF()
                    offsets[i] = input.readLong()
                }
                DexIndex(names, offsets, methodsFile)
            }
        }.getOrNull()

        /**
         * Reads every dex file of the given APKs (base APK plus splits) and saves the index.
         * @param progress called with (dex files done, dex files in total)
         */
        fun build(dir: File, key: String, apkPaths: List<String>, progress: (Int, Int) -> Unit): DexIndex {
            dir.mkdirs()
            val classesFile = File(dir, CLASSES)
            val methodsFile = File(dir, METHODS)
            // The class file is written last, so a half-finished run is never opened.
            classesFile.delete()

            val containers = apkPaths.mapNotNull { apk ->
                // A split without code has no dex file.
                runCatching { DexFileFactory.loadDexContainer(File(apk), Opcodes.getDefault()) }.getOrNull()
            }
            val total = containers.sumOf { it.dexEntryNames.size }
            var done = 0
            progress(done, total)

            val found = HashMap<String, Long>()
            var written = 0L
            DataOutputStream(BufferedOutputStream(FileOutputStream(methodsFile), 1 shl 16)).use { out ->
                for (container in containers) {
                    for (entry in container.dexEntryNames) {
                        val dex = runCatching { container.getEntry(entry)?.dexFile }.getOrNull()
                        if (dex != null) {
                            for (classDef in dex.classes) {
                                val type = classDef.type
                                if (type.length < 3) continue
                                val name = type.substring(1, type.length - 1).replace('/', '.')
                                if (found.containsKey(name)) continue
                                found[name] = written

                                val methods = classDef.methods
                                    .filter { it.name != "<clinit>" && !AccessFlags.ABSTRACT.isSet(it.accessFlags) }
                                    .sortedWith(compareBy({ it.name }, { it.parameterTypes.size }))
                                val before = out.size()
                                out.writeUTF(javaName(classDef.superclass))
                                out.writeInt(methods.size)
                                for (method in methods) {
                                    out.writeUTF(method.name)
                                    out.writeInt(method.accessFlags)
                                    out.writeUTF(method.returnType)
                                    out.writeShort(method.parameterTypes.size)
                                    for (param in method.parameterTypes) out.writeUTF(param.toString())
                                    val strings = stringsOf(method)
                                    out.writeShort(strings.size)
                                    for (text in strings) out.writeUTF(text)
                                }
                                written += out.size() - before
                            }
                        }
                        progress(++done, total)
                    }
                }
            }

            val names = found.keys.sorted()
            val offsets = LongArray(names.size) { found.getValue(names[it]) }
            val temp = File(dir, "$CLASSES.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(temp), 1 shl 16)).use { out ->
                out.writeInt(FORMAT)
                out.writeUTF(key)
                out.writeInt(names.size)
                for (i in names.indices) {
                    out.writeUTF(names[i])
                    out.writeLong(offsets[i])
                }
            }
            if (!temp.renameTo(classesFile)) throw java.io.IOException("Could not save the class index")
            return DexIndex(names, offsets, methodsFile)
        }
    }
}
