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

    /**
     * The names of the functions the library exports, sorted. The library is read from disk in
     * place, never whole into memory: the ones of games run to hundreds of megabytes.
     */
    @Synchronized
    fun functions(context: Context, library: Library): List<String> {
        if (library.apk.isEmpty()) return exported(java.io.File(library.entry))
        // Out of the APK it has to be a file of its own first.
        val copy = java.io.File(context.cacheDir, "native-list.so")
        try {
            ZipFile(library.apk).use { zip ->
                zip.getInputStream(zip.getEntry(library.entry)).use { input -> copy.outputStream().use { input.copyTo(it, 1 shl 16) } }
            }
            return exported(copy)
        } finally {
            copy.delete()
        }
    }

    private fun exported(file: java.io.File): List<String> = java.io.RandomAccessFile(file, "r").use { opened ->
        val size = minOf(opened.length(), Int.MAX_VALUE.toLong())
        exported(opened.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, size))
    }

    fun exported(bytes: ByteArray): List<String> = exported(ByteBuffer.wrap(bytes))

    /**
     * Reads the table of the symbols other code can find by name and keeps the functions defined
     * in the library. The table is found through the section headers or, in a library that had
     * them stripped (protected and packed ones), through what the loader itself reads.
     */
    fun exported(data: ByteBuffer): List<String> {
        val length = data.limit()
        if (length < 64 || data.get(0) != 0x7F.toByte() || data.get(1) != 'E'.code.toByte() ||
            data.get(2) != 'L'.code.toByte() || data.get(3) != 'F'.code.toByte()
        ) return emptyList()
        val wide = data.get(4).toInt() == 2
        data.order(if (data.get(5).toInt() == 2) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
        fun inside(at: Long, count: Int) = at >= 0 && at + count <= length
        fun int(at: Long): Long = if (inside(at, 4)) data.getInt(at.toInt()).toLong() and 0xFFFFFFFFL else 0
        fun word(at: Long): Long = if (!wide) int(at) else if (inside(at, 8)) data.getLong(at.toInt()) else 0
        fun half(at: Long): Int = if (inside(at, 2)) data.getShort(at.toInt()).toInt() and 0xFFFF else 0
        val entry = if (wide) 24 else 16
        val names = sortedSetOf<String>()

        /** Keeps the functions among [count] symbols at [symbols], named in the texts at [strings]. */
        fun collect(symbols: Long, count: Long, strings: Long, stringsSize: Long) {
            var i = 0L
            while (i < count && inside(symbols + i * entry, entry)) {
                val s = symbols + i * entry
                i++
                val nameAt = int(s)
                val kind = data.get((s + if (wide) 4 else 12).toInt()).toInt() and 0xF
                val home = half(s + if (wide) 6 else 14)
                // 2 is STT_FUNC; home 0 means the function lives in another library.
                if (kind != 2 || home == 0 || nameAt < 1 || nameAt >= stringsSize) continue
                val start = strings + nameAt
                var end = start
                while (end < length && end - start < 1024 && data.get(end.toInt()).toInt() != 0) end++
                if (end > start) {
                    val name = ByteArray((end - start).toInt())
                    for (k in name.indices) name[k] = data.get((start + k).toInt())
                    names += String(name, Charsets.UTF_8)
                }
            }
        }

        val sectionTable = word(if (wide) 0x28 else 0x20)
        val sectionSize = half(if (wide) 0x3A else 0x2E)
        val sectionCount = half(if (wide) 0x3C else 0x30)
        if (sectionTable > 0 && sectionSize > 0) for (i in 0 until sectionCount) {
            val at = sectionTable + i.toLong() * sectionSize
            if (!inside(at, sectionSize)) break
            // 11 is SHT_DYNSYM.
            if (int(at + 4) != 11L) continue
            val offset = word(at + if (wide) 0x18 else 0x10)
            val size = word(at + if (wide) 0x20 else 0x14)
            val link = int(at + if (wide) 0x28 else 0x18)
            val strings = sectionTable + link * sectionSize
            if (!inside(strings, sectionSize)) continue
            collect(offset, size / entry, word(strings + if (wide) 0x18 else 0x10), word(strings + if (wide) 0x20 else 0x14))
        }
        if (names.isNotEmpty()) return names.toList()

        // No section headers to go by: the segments say where the same table is once loaded.
        val programTable = word(if (wide) 0x20 else 0x1C)
        val programSize = half(if (wide) 0x36 else 0x2A)
        val programCount = half(if (wide) 0x38 else 0x2C)
        if (programTable <= 0 || programSize <= 0) return emptyList()
        class Segment(val address: Long, val offset: Long, val size: Long)
        val loaded = ArrayList<Segment>()
        var dynamic: Segment? = null
        for (i in 0 until programCount) {
            val at = programTable + i.toLong() * programSize
            if (!inside(at, programSize)) break
            val segment = Segment(
                word(at + if (wide) 0x10 else 8), word(at + if (wide) 8 else 4), word(at + if (wide) 0x20 else 0x10)
            )
            when (int(at)) {
                1L -> loaded += segment
                2L -> dynamic = segment
            }
        }
        val table = dynamic ?: return emptyList()
        /** Where in the file an address of the loaded library is, or -1. */
        fun file(address: Long): Long =
            loaded.firstOrNull { address >= it.address && address < it.address + it.size }?.let { address - it.address + it.offset } ?: -1
        var symbols = -1L
        var strings = -1L
        var stringsSize = 0L
        var hash = -1L
        var gnuHash = -1L
        val pair = if (wide) 16 else 8
        var at = table.offset
        while (inside(at, pair) && at < table.offset + table.size) {
            val tag = word(at)
            val value = word(at + pair / 2)
            if (tag == 0L) break
            when (tag) {
                4L -> hash = file(value)
                5L -> strings = file(value)
                6L -> symbols = file(value)
                10L -> stringsSize = value
                0x6ffffef5L -> gnuHash = file(value)
            }
            at += pair
        }
        if (symbols < 0 || strings < 0) return emptyList()
        // How many symbols there are is only written in the tables used to look them up.
        var count = 0L
        if (hash >= 0) count = int(hash + 4)
        if (count == 0L && gnuHash >= 0) {
            val buckets = int(gnuHash)
            val first = int(gnuHash + 4)
            val bloom = int(gnuHash + 8)
            val bucketsAt = gnuHash + 16 + bloom * (if (wide) 8 else 4)
            var last = 0L
            for (i in 0 until minOf(buckets, 1L shl 22)) last = maxOf(last, int(bucketsAt + i * 4))
            if (last >= first) {
                // The chain of the last bucket ends at an entry with its lowest bit set.
                val chains = bucketsAt + buckets * 4
                while (inside(chains + (last - first) * 4, 4) && int(chains + (last - first) * 4) and 1L == 0L) last++
                count = last + 1
            } else count = first
        }
        // Neither table: the texts usually follow the symbols directly.
        if (count == 0L && strings > symbols) count = (strings - symbols) / entry
        collect(symbols, minOf(count, 4_000_000L), strings, stringsSize)
        return names.toList()
    }
}
