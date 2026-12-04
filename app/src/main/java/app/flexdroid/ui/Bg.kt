package app.flexdroid.ui

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Runs slow work off the main thread and delivers the result back on it. */
object Bg {
    private val executor = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun <T> run(work: () -> T, done: (Result<T>) -> Unit) {
        executor.execute {
            val result = runCatching(work)
            main.post { done(result) }
        }
    }
}
