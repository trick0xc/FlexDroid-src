package app.flexdroid.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import app.flexdroid.R
import app.flexdroid.model.Shared
import app.flexdroid.nonroot.Repacker
import com.google.android.material.button.MaterialButton
import java.io.File

/**
 * Without root: repackage an app so it carries FlexDroid inside, take the original out and put the
 * repackaged one in. Three steps, each a button, because the system asks the user at every one.
 */
class NoRootActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Themes.wrap(newBase))

    private lateinit var log: TextView
    private lateinit var steps: List<MaterialButton>
    private var target: String? = null
    private var ready: List<File> = emptyList()
    /** The chosen app is already a repackaged one: the new copy installs over it, data kept. */
    private var over = false
    private lateinit var owned: LinearLayout

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val chosen = result.data?.getStringExtra(Extras.PACKAGE)
        if (result.resultCode == RESULT_OK && chosen != null && chosen != Shared.SYSTEM) repack(chosen)
    }

    private val installed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (ask != null) runCatching { startActivity(ask) }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    say(getString(R.string.noroot_installed))
                    listOwned()
                }
                else -> say(
                    getString(R.string.noroot_install_failed, status) + " " +
                        intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = getColor(R.color.background)
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(dp(20), dp(28), dp(20), dp(24))
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.background))
        scroll.fitsSystemWindows = true
        scroll.addView(page)
        setContentView(scroll)

        val title = TextView(this)
        title.setText(R.string.noroot_title)
        title.textSize = 22f
        page.addView(title)
        val help = TextView(this)
        help.setText(R.string.noroot_help)
        help.textSize = 14f
        help.setTextColor(getColor(R.color.hint_text))
        help.setPadding(0, dp(8), 0, dp(16))
        page.addView(help)

        fun button(text: Int, onClick: () -> Unit): MaterialButton {
            val view = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            view.setText(text)
            view.setOnClickListener { onClick() }
            page.addView(view)
            return view
        }
        steps = listOf(
            button(R.string.noroot_step_repack) { pick.launch(Intent(this, AppPickerActivity::class.java)) },
            button(R.string.noroot_step_remove) { remove() },
            button(R.string.noroot_step_install) { install() }
        )
        owned = LinearLayout(this)
        owned.orientation = LinearLayout.VERTICAL
        page.addView(owned)
        log = TextView(this)
        log.textSize = 12f
        log.typeface = android.graphics.Typeface.MONOSPACE
        log.setTextIsSelectable(true)
        log.setPadding(0, dp(16), 0, 0)
        page.addView(log)
        paint()

        val filter = IntentFilter(ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installed, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(installed, filter)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(installed) }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        listOwned()
    }

    /** The apps already repackaged, and whether the FlexDroid inside them is this one. */
    private fun listOwned() {
        val context = applicationContext
        Bg.run({ Repacker.installed(context) }) { result ->
            if (isDestroyed) return@run
            owned.removeAllViews()
            val apps = result.getOrDefault(emptyList())
            if (apps.isEmpty()) return@run
            val head = TextView(this)
            head.setText(R.string.noroot_owned)
            head.textSize = 13f
            head.setTextColor(getColor(R.color.accent))
            head.setPadding(0, dp(18), 0, dp(4))
            owned.addView(head)
            apps.forEach { app ->
                val row = TextView(this)
                row.textSize = 15f
                row.setPadding(0, dp(8), 0, dp(8))
                row.text = Apps.label(this, app.packageName) + "\n" +
                    getString(if (app.current) R.string.noroot_current else R.string.noroot_outdated)
                if (!app.current) row.setOnClickListener { repack(app.packageName) }
                owned.addView(row)
            }
        }
    }

    private fun paint() {
        steps[1].isEnabled = ready.isNotEmpty() && !over
        steps[2].isEnabled = ready.isNotEmpty()
    }

    private fun say(text: String) {
        log.append(text + "\n")
    }

    private fun repack(packageName: String) {
        target = packageName
        over = runCatching {
            Repacker.isRepacked(packageManager.getApplicationInfo(packageName, 0).sourceDir)
        }.getOrDefault(false)
        ready = emptyList()
        log.text = ""
        steps.forEach { it.isEnabled = false }
        say(getString(R.string.noroot_working, Apps.label(this, packageName)))
        val context = applicationContext
        Bg.run({ Repacker.repack(context, packageName) { line -> runOnUiThread { if (!isDestroyed) say(line) } } }) { result ->
            if (isDestroyed) return@run
            steps[0].isEnabled = true
            result.onSuccess {
                ready = it
                say(getString(if (over) R.string.noroot_repacked_over else R.string.noroot_repacked))
            }.onFailure {
                // The patcher wraps the real reason, so the whole chain is shown.
                say(getString(R.string.noroot_failed) + " " + generateSequence(it) { e -> e.cause }.take(5).joinToString("\n← "))
            }
            paint()
        }
    }

    /** The repackaged app is signed with another key, so the original has to leave first. */
    private fun remove() {
        val packageName = target ?: return
        runCatching {
            @Suppress("DEPRECATION")
            startActivity(Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", packageName, null)))
        }.onFailure { say(it.toString()) }
    }

    private fun install() {
        if (!packageManager.canRequestPackageInstalls()) {
            say(getString(R.string.noroot_allow_install))
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null))
                )
            }
            return
        }
        val files = ready
        val context = applicationContext
        say(getString(R.string.noroot_installing))
        Bg.run({
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                files.forEachIndexed { index, file ->
                    session.openWrite("apk$index", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val done = PendingIntent.getBroadcast(
                    context, id, Intent(ACTION_STATUS).setPackage(context.packageName), flags
                )
                session.commit(done.intentSender)
            }
        }) { result ->
            if (!isDestroyed) result.onFailure { say(getString(R.string.noroot_failed) + " " + it) }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val ACTION_STATUS = "app.flexdroid.NOROOT_INSTALL_STATUS"
    }
}
