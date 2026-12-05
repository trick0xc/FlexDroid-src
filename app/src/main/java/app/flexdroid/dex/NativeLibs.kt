package app.flexdroid.dex

import android.content.Context
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * The native libraries (.so) inside an app and the functions each one exports.
 * A library keeps names only: no classes, and no argument or return types.
 */
object NativeLibs {

    class Library(val name: String, val abi: String, val apk: String, val entry: String, val size: Long)

    /** The libraries of the first ABI the app carries among those the device runs, by name. */
    fun list(context: Context, packageName: String): List<Library> {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val apks = listOf(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        val all = ArrayList<Library>()
        for (apk in apks) {
            runCatching {
                ZipFile(apk).use { zip ->
                    for (entry in zip.entries()) {
                        val parts = entry.name.split('/')
                        if (parts.size == 3 && parts[0] == "lib" && parts[2].endsWith(".so")) {
                            all += Library(parts[2], parts[1], apk, entry.name, entry.size)
                        }
                    }
                }
            }
        }
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull { wanted -> all.any { it.abi == wanted } }
        return all.filter { it.abi == abi }.sortedBy { it.name.lowercase() }
    }

    /**
     * The libraries of Android itself that every app has in memory (libc, libssl, …), by name.
     * They are kept as plain files: [Library.apk] is empty and [Library.entry] is the path.
     */
    fun system(): List<Library> {
        val wide = android.os.Process.is64Bit()
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull { it.contains("64") == wide } ?: ""
        val folder = java.io.File(if (wide) "/system/lib64" else "/system/lib")
        return folder.listFiles().orEmpty()
            .filter { it.name.endsWith(".so") && it.isFile && it.canRead() }
            .map { Library(it.name, abi, "", it.path, it.length()) }
            .sortedBy { it.name.lowercase() }
    }

    /**
     * The Java method a JNI function implements (class name to method name), or null when the
     * symbol is not one. Such a function is `Java_` + class + `_` + method, with `_1` for an
     * underscore, `_0xxxx` for another character, and `__` before the argument types of an overload.
     */
    fun jni(symbol: String): Pair<String, String>? {
        if (!symbol.startsWith("Java_")) return null
        val name = StringBuilder()
        var at = 5
        while (at < symbol.length) {
            val c = symbol[at]
            if (c != '_') {
                name.append(c)
                at++
                continue
            }
            val next = symbol.getOrNull(at + 1)
            when {
                next == '1' -> { name.append('_'); at += 2 }
                next == '0' && at + 6 <= symbol.length -> {
                    val code = symbol.substring(at + 2, at + 6).toIntOrNull(16) ?: return null
                    name.append(code.toChar())
                    at += 6
                }
                next == '_' -> at = symbol.length
                else -> { name.append('.'); at++ }
            }
        }
        val dot = name.lastIndexOf(".")
        if (dot <= 0 || dot == name.length - 1) return null
        return Pair(name.substring(0, dot), name.substring(dot + 1))
    }

    /** The names of the functions the library exports, sorted. Reads the whole library into memory. */
    fun functions(library: Library): List<String> {
        val bytes = if (library.apk.isEmpty()) java.io.File(library.entry).readBytes() else ZipFile(library.apk).use { zip ->
            zip.getInputStream(zip.getEntry(library.entry)).use { input ->
                val out = ByteArrayOutputStream()
                input.copyTo(out)
                out.toByteArray()
            }
        }
        return exported(bytes)
    }

    /** Reads the dynamic symbol table of an ELF file and keeps the functions defined in it. */
    fun exported(bytes: ByteArray): List<String> {
        if (bytes.size < 64 || bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) return emptyList()
        val wide = bytes[4].toInt() == 2
        val data = ByteBuffer.wrap(bytes).order(if (bytes[5].toInt() == 2) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
        fun word(at: Int): Long = if (wide) data.getLong(at) else data.getInt(at).toLong() and 0xFFFFFFFFL
        fun half(at: Int): Int = data.getShort(at).toInt() and 0xFFFF

        val sectionTable = word(if (wide) 0x28 else 0x20)
        val sectionSize = half(if (wide) 0x3A else 0x2E)
        val sectionCount = half(if (wide) 0x3C else 0x30)
        val names = sortedSetOf<String>()
        for (i in 0 until sectionCount) {
            val section = sectionTable + i.toLong() * sectionSize
            if (section < 0 || section + sectionSize > bytes.size) break
            val at = section.toInt()
            // 11 is SHT_DYNSYM: the symbols other code can find by name.
            if (data.getInt(at + 4) != 11) continue
            val offset = word(at + if (wide) 0x18 else 0x10)
            val size = word(at + if (wide) 0x20 else 0x14)
            val link = data.getInt(at + if (wide) 0x28 else 0x18)
            val entry = word(at + if (wide) 0x38 else 0x24).toInt()
            val strings = (sectionTable + link.toLong() * sectionSize).toInt()
            if (entry <= 0 || strings < 0 || strings + sectionSize > bytes.size) continue
            val stringsAt = word(strings + if (wide) 0x18 else 0x10)
            val stringsSize = word(strings + if (wide) 0x20 else 0x14)
            var symbol = offset
            while (symbol + entry <= offset + size && symbol + entry <= bytes.size) {
                val s = symbol.toInt()
                val nameAt = data.getInt(s).toLong() and 0xFFFFFFFFL
                val kind = bytes[s + if (wide) 4 else 12].toInt() and 0xF
                val home = half(s + if (wide) 6 else 14)
                // 2 is STT_FUNC; home 0 means the function lives in another library.
                if (kind == 2 && home != 0 && nameAt in 1 until stringsSize) {
                    var end = (stringsAt + nameAt).toInt()
                    val start = end
                    while (end < bytes.size && bytes[end].toInt() != 0) end++
                    if (end > start) names += String(bytes, start, end - start, Charsets.UTF_8)
                }
                symbol += entry
            }
        }
        return names.toList()
    }
}
