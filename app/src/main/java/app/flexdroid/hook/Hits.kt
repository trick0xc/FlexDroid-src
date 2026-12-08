package app.flexdroid.hook

import android.util.Log
import app.flexdroid.model.Shared
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Counts how often each unit actually did something in the running app, and says so in the
 * log now and then. That is how FlexDroid can show that a patch took.
 */
internal object Hits {

    class Counter(val signature: String) {
        @JvmField val count = AtomicInteger()
        var told = 0
        var toldAt = 0L

        fun hit() {
            count.incrementAndGet()
        }
    }

    private val counters = ConcurrentHashMap<String, Counter>()

    fun counter(signature: String): Counter = counters.getOrPut(signature) { Counter(signature) }

    /**
     * Writes one line per unit whose count moved: at its first call, whenever the count has
     * doubled, and otherwise every [QUIET_MILLIS] at most, so a busy method does not fill the log.
     */
    fun report(packageName: String) {
        val now = System.currentTimeMillis()
        for (counter in counters.values) {
            val count = counter.count.get()
            if (count == counter.told) continue
            if (counter.told != 0 && count < counter.told * 2 && now - counter.toldAt < QUIET_MILLIS) continue
            counter.told = count
            counter.toldAt = now
            Log.i(Shared.TAG, "$PREFIX$packageName|$count|${counter.signature}")
        }
    }

    const val PREFIX = "hits|"
    private const val QUIET_MILLIS = 10_000L
}
