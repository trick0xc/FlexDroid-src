package app.flexdroid.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.flexdroid.R
import kotlin.concurrent.thread

/**
 * Shows what the hooks write to logcat while it happens. One root `logcat`
 * process stays open and its lines are added to the list as they arrive.
 */
class LogPanel(
    private val activity: Activity,
    private val list: RecyclerView,
    private val status: TextView
) {
    private val adapter = RowAdapter(onClick = {})
    private val main = Handler(Looper.getMainLooper())
    private val lines = ArrayList<String>()
    private var process: Process? = null
    private var updatePosted = false

    init {
        list.layoutManager = LinearLayoutManager(activity)
        list.adapter = adapter
        list.clipToOutline = true
        status.setText(R.string.log_waiting)
    }

    fun start() {
        if (process != null) return
        val started = runCatching {
            Runtime.getRuntime().exec(arrayOf("su", "-c", "logcat -v time -s FlexDroid -T 300"))
        }.getOrNull()
        if (started == null) {
            status.setText(R.string.no_root)
            return
        }
        process = started
        thread(name = "flexdroid-log") {
            var received = false
            runCatching {
                started.inputStream.bufferedReader().forEachLine { line ->
                    if (line.isBlank() || line.startsWith("-----")) return@forEachLine
                    received = true
                    synchronized(lines) {
                        lines += line
                        if (lines.size > MAX_LINES) lines.subList(0, lines.size - MAX_LINES).clear()
                    }
                    requestUpdate()
                }
            }
            // Ending without a single line, while still wanted, means root was refused.
            main.post {
                if (process === started) {
                    process = null
                    if (!received && !activity.isDestroyed) status.setText(R.string.no_root)
                }
            }
        }
    }

    fun stop() {
        process?.destroy()
        process = null
    }

    /** Puts every line shown on the clipboard, as logcat gave them; false when there is none. */
    fun copy(): Boolean {
        val text = synchronized(lines) { lines.joinToString("\n") }
        if (text.isEmpty()) return false
        val clipboard = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("FlexDroid log", text))
        return true
    }

    /** The lines shown, for sending to another app. */
    fun text(): String = synchronized(lines) { lines.joinToString("\n") }

    fun clear() {
        synchronized(lines) { lines.clear() }
        requestUpdate()
    }

    /** Several lines often arrive together; one refresh shows them all. */
    private fun requestUpdate() {
        synchronized(lines) {
            if (updatePosted) return
            updatePosted = true
        }
        main.postDelayed({
            val snapshot = synchronized(lines) {
                updatePosted = false
                ArrayList(lines)
            }
            if (activity.isDestroyed) return@postDelayed
            adapter.submit(snapshot.map { toRow(it) })
            status.text = if (snapshot.isEmpty()) activity.getString(R.string.log_waiting)
            else activity.getString(R.string.log_count, snapshot.size)
            if (snapshot.isNotEmpty()) list.scrollToPosition(snapshot.size - 1)
        }, 150)
    }

    /** `12-04 10:00:01.123 I/FlexDroid( 1234): text` becomes the text with the time below it. */
    private fun toRow(line: String): Row {
        val match = LINE.find(line) ?: return Row(title = line, code = true)
        val (time, level, said) = match.destructured
        // The count of a unit's calls comes as "hits|package|count|unit": said in words here.
        val parts = if (said.startsWith("hits|")) said.split('|', limit = 4) else emptyList()
        val message = if (parts.size == 4) activity.getString(R.string.log_hits, parts[2], parts[3], parts[1]) else said
        // Errors and warnings stand out; the rest keeps the normal colour.
        val color = when (level) {
            "E" -> ERROR
            "W" -> WARNING
            else -> null
        }
        return Row(title = message, subtitle = "$time  $level", code = true, titleColor = color)
    }

    private companion object {
        const val MAX_LINES = 1000
        val ERROR = android.graphics.Color.parseColor("#F0655A")
        val WARNING = android.graphics.Color.parseColor("#E0A53C")
        val LINE = Regex("""^(\S+ \S+)\s+(\w)/FlexDroid\(\s*\d+\):\s?(.*)$""")
    }
}
