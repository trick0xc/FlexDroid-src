package app.flexdroid.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.flexdroid.R
import app.flexdroid.data.Root
import app.flexdroid.model.Shared

/** Restarts the target app with root so that a changed patch takes effect. */
object Restarter {

    private val main = Handler(Looper.getMainLooper())

    /**
     * Stops [target] and opens it again.
     * @param onlyIfRunning leaves a closed app alone: it reads the patches when it next starts anyway
     */
    fun restart(activity: Activity, target: String, onlyIfRunning: Boolean) {
        if (target == Shared.SYSTEM) {
            // The system only reads the patches when the device starts.
            toast(activity, R.string.restart_system)
            return
        }
        // The name goes into a root shell command, so accept only package-name characters.
        if (!target.matches(Regex("[A-Za-z0-9._]+"))) return
        val command = if (onlyIfRunning) {
            "if pidof $target >/dev/null; then am force-stop $target; echo stopped; else echo closed; fi"
        } else {
            "am force-stop $target; echo stopped"
        }
        // A short wait lets the saved patches reach the framework before the app starts again.
        main.postDelayed({
            Bg.run({ Root.run(command) }) { result ->
                if (activity.isDestroyed) return@run
                val (ok, output) = result.getOrDefault(Pair(false, ""))
                when {
                    // No root (for example under LSPatch or NPatch): the system's own page can stop the app.
                    !ok -> {
                        val opened = runCatching {
                            activity.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                    .setData(android.net.Uri.fromParts("package", target, null))
                            )
                        }.isSuccess
                        toast(activity, if (opened) R.string.restart_by_hand else R.string.restart_failed)
                    }
                    output.contains("stopped") -> {
                        activity.packageManager.getLaunchIntentForPackage(target)?.let { activity.startActivity(it) }
                        toast(activity, R.string.restart_done)
                    }
                    else -> toast(activity, R.string.restart_not_needed)
                }
            }
        }, 300)
    }

    private fun toast(activity: Activity, text: Int) =
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
