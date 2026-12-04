package app.flexdroid.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.flexdroid.R
import org.json.JSONObject

/**
 * The accounts this device follows, and the check that tells when one of them publishes.
 * The list is kept on the device: nobody else sees whom one follows.
 */
object Follows {

    private const val CHANNEL = "follows"
    private const val JOB = 7301
    private const val MAX_NOTES = 5

    private fun prefs(context: Context) = context.getSharedPreferences("follows", Context.MODE_PRIVATE)

    /** Account id to the name it had when it was followed. */
    fun all(context: Context): Map<String, String> = runCatching {
        val json = JSONObject(prefs(context).getString("who", "{}").orEmpty())
        json.keys().asSequence().associateWith { json.optString(it) }
    }.getOrDefault(emptyMap())

    fun isFollowed(context: Context, uid: String) = uid in all(context)

    fun set(context: Context, uid: String, name: String, follow: Boolean) {
        val json = JSONObject(all(context))
        if (follow) json.put(uid, name) else json.remove(uid)
        val edit = prefs(context).edit().putString("who", json.toString())
        // Only what is published from now on is news.
        if (prefs(context).getLong("seen", 0) == 0L) edit.putLong("seen", System.currentTimeMillis())
        edit.apply()
        schedule(context)
    }

    /** Checks a few times a day while somebody is followed, and stops when nobody is. */
    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (all(context).isEmpty()) {
            scheduler.cancel(JOB)
            return
        }
        if (scheduler.getPendingJob(JOB) != null) return
        val job = JobInfo.Builder(JOB, ComponentName(context, Watcher::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(3 * 60 * 60 * 1000L)
            .setPersisted(false)
            .build()
        runCatching { scheduler.schedule(job) }
    }

    /** Looks for patches the followed accounts published since the last look. Call off the main thread. */
    fun check(context: Context) {
        val who = all(context)
        if (who.isEmpty()) return
        val seen = prefs(context).getLong("seen", 0)
        val now = System.currentTimeMillis()
        val fresh = Cloud.list(context)
            .filter { it.ownerUid in who && it.createdAt > seen && it.status != "rejected" }
            .sortedByDescending { it.createdAt }
        prefs(context).edit().putLong("seen", now).apply()
        if (fresh.isEmpty()) return

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.follow_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        fresh.take(MAX_NOTES).forEach { entry ->
            val open = Intent(Intent.ACTION_VIEW, Uri.parse("flexdroid://p/${entry.id}")).setPackage(context.packageName)
            val note = android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(context.getString(R.string.follow_new_patch, entry.author.ifBlank { who[entry.ownerUid].orEmpty() }))
                .setContentText(entry.name)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, entry.id.hashCode(), open,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()
            // Without the permission the system drops it silently.
            runCatching { manager.notify(entry.id.hashCode(), note) }
        }
    }

    /** Runs [check] in the background when the system says it is a good time. */
    class Watcher : JobService() {
        override fun onStartJob(params: JobParameters?): Boolean {
            val context = applicationContext
            Thread {
                runCatching { check(context) }
                jobFinished(params, false)
            }.start()
            return true
        }

        override fun onStopJob(params: JobParameters?) = false
    }
}
