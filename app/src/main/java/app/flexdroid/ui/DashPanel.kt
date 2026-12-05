package app.flexdroid.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.flexdroid.BuildConfig
import app.flexdroid.R
import app.flexdroid.data.Cloud
import app.flexdroid.data.Updater
import java.text.DateFormat
import java.util.Date

/**
 * The third tab, laid out as Flex's Dash: one bar that switches between
 * Social, Updates, User, Settings and Debug.
 */
class DashPanel(
    private val activity: AppCompatActivity,
    bar: LinearLayout,
    body: FrameLayout,
    private val settingsPage: View,
    private val logPage: View,
    private val log: LogPanel,
    private val buildAccount: (LinearLayout) -> Unit,
    private val checkUpdate: () -> Unit,
    private val processApps: () -> Unit,
    private val processFrameworks: () -> Unit
) {
    private val density = activity.resources.displayMetrics.density
    private val segments = ArrayList<TextView>()
    private val social = page()
    private val updates = page()
    private val user = page()
    private val pages: List<View>
    private var updatesLoaded = false
    private val dates: DateFormat = DateFormat.getDateInstance(DateFormat.LONG)

    var mode = UPDATES
        private set

    init {
        // The settings and the log were tabs of their own; here they are two parts of this one.
        listOf(settingsPage, logPage).forEach {
            (it.parent as? ViewGroup)?.removeView(it)
            body.addView(it)
        }
        val socialScroll = scroll(social, body)
        val updatesScroll = scroll(updates, body)
        val userScroll = scroll(user, body)
        pages = listOf(socialScroll, updatesScroll, userScroll, settingsPage, logPage)

        val accent = activity.getColor(R.color.accent)
        val frame = GradientDrawable()
        frame.cornerRadius = 7 * density
        frame.setStroke(dp(1).coerceAtLeast(1), accent)
        bar.background = frame
        bar.clipToOutline = true
        intArrayOf(
            R.string.dash_social, R.string.dash_updates, R.string.dash_user, R.string.tab_settings, R.string.dash_debug
        ).forEachIndexed { index, name ->
            if (index > 0) {
                val line = View(activity)
                line.setBackgroundColor(accent)
                bar.addView(line, LinearLayout.LayoutParams(dp(1).coerceAtLeast(1), LinearLayout.LayoutParams.MATCH_PARENT))
            }
            val view = TextView(activity)
            view.setText(name)
            view.textSize = 12f
            view.maxLines = 1
            view.gravity = Gravity.CENTER
            view.setTypeface(view.typeface, Typeface.BOLD)
            view.setPadding(0, dp(8), 0, dp(8))
            view.setOnClickListener { select(index) }
            bar.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            segments += view
        }
        // Flex's Debug page starts with "Process Apps" and "Process App Frameworks"; the log follows.
        val process = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        process.setText(R.string.dash_process)
        process.setOnClickListener { processApps() }
        val margins = spaced(8)
        margins.marginStart = dp(20)
        margins.marginEnd = dp(20)
        (logPage as? LinearLayout)?.addView(process, 1, margins)
        val frameworks = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        frameworks.setText(R.string.dash_process_frameworks)
        frameworks.setOnClickListener { processFrameworks() }
        val fwMargins = spaced(4)
        fwMargins.marginStart = dp(20)
        fwMargins.marginEnd = dp(20)
        (logPage as? LinearLayout)?.addView(frameworks, 2, fwMargins)
        // Only builds made with the no-root part carry its screen.
        val noRootScreen = runCatching { Class.forName("app.flexdroid.ui.NoRootActivity") }.getOrNull()
        if (noRootScreen != null) {
            val noRoot = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            noRoot.setText(R.string.noroot_title)
            noRoot.setOnClickListener { activity.startActivity(android.content.Intent(activity, noRootScreen)) }
            val noRootMargins = spaced(4)
            noRootMargins.marginStart = dp(20)
            noRootMargins.marginEnd = dp(20)
            (logPage as? LinearLayout)?.addView(noRoot, 2, noRootMargins)
        }
        buildSocial()
        buildAccount(card(user))
    }

    /** Called when the tab comes on screen and when it leaves, so the log only runs while seen. */
    fun shown(visible: Boolean) {
        if (visible) select(mode) else log.stop()
    }

    fun select(newMode: Int) {
        mode = newMode
        val accent = activity.getColor(R.color.accent)
        segments.forEachIndexed { index, view ->
            view.setBackgroundColor(if (index == mode) accent else Color.TRANSPARENT)
            view.setTextColor(if (index == mode) Color.WHITE else accent)
        }
        pages.forEachIndexed { index, page -> page.visibility = if (index == mode) View.VISIBLE else View.GONE }
        // The log keeps a root process open, so it only runs while it is on screen.
        if (mode == DEBUG) log.start() else log.stop()
        if (mode == UPDATES && !updatesLoaded) loadUpdates()
    }

    private fun buildSocial() {
        val words = TextView(activity)
        words.setText(R.string.dash_social_text)
        words.textSize = 15f
        words.gravity = Gravity.CENTER
        words.setTextColor(activity.getColor(R.color.hint_text))
        social.addView(words, spaced(24))
        fun link(label: Int, url: String) {
            val button = MaterialButton(activity)
            button.setText(label)
            button.setOnClickListener {
                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }
            social.addView(button, spaced(12))
        }
        link(R.string.dash_social_whatsapp, "https://whatsapp.com/channel/0029VbDzzBr2UPBFEZ1Jc724")
        link(R.string.dash_social_releases, "https://github.com/dhg0x/FlexDroid/releases")
        val share = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        share.setText(R.string.dash_social_share)
        share.setOnClickListener {
            activity.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "FlexDroid: https://github.com/dhg0x/FlexDroid/releases/latest"),
                    activity.getString(R.string.dash_social_share)
                )
            )
        }
        social.addView(share, spaced(8))
    }

    private fun loadUpdates() {
        updates.removeAllViews()
        val state = TextView(activity)
        state.setText(R.string.cloud_loading)
        state.setTextColor(activity.getColor(R.color.hint_text))
        updates.addView(state, spaced(16))
        Bg.run({
            // The notes kept in the cloud; before any is written there, the notes of the releases.
            Cloud.updates().ifEmpty {
                Updater.history().map { past ->
                    Cloud.Update(past.version, past.notes.replace("**", ""), past.time, -1)
                }
            }
        }) { result ->
            if (activity.isDestroyed) return@run
            updates.removeAllViews()
            val check = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            check.setText(R.string.update_check)
            check.setOnClickListener { checkUpdate() }
            updates.addView(check, spaced(8))
            if (Cloud.name(activity).equals(Cloud.APP_OWNER, true)) {
                val write = MaterialButton(activity)
                write.setText(R.string.dash_updates_write)
                write.setOnClickListener { askNotes() }
                updates.addView(write, spaced(4))
            }
            val list = result.getOrNull()
            if (list == null) {
                state.text = CloudText.of(activity, result.exceptionOrNull())
                updates.addView(state, spaced(16))
                return@run
            }
            updatesLoaded = true
            val mine = BuildConfig.VERSION_NAME.substringBefore(' ')
            for (update in list) {
                val top = LinearLayout(activity)
                top.gravity = Gravity.CENTER_VERTICAL
                val badge = TextView(activity)
                badge.text = update.version
                badge.textSize = 14f
                badge.setTextColor(Color.WHITE)
                badge.setBackgroundResource(R.drawable.bg_pill)
                badge.setPadding(dp(16), dp(6), dp(16), dp(6))
                top.addView(badge)
                if (update.downloads >= 0) {
                    val count = TextView(activity)
                    count.text = activity.getString(R.string.cloud_downloads, update.downloads)
                    count.textSize = 13f
                    count.setTextColor(activity.getColor(R.color.hint_text))
                    count.setPadding(dp(14), 0, 0, 0)
                    top.addView(count)
                }
                updates.addView(top, spaced(22))
                if (update.createdAt > 0) {
                    val date = TextView(activity)
                    date.text = dates.format(Date(update.createdAt))
                    date.textSize = 17f
                    updates.addView(date, spaced(10))
                }
                val tag = when {
                    Updater.isNewer(update.version, mine) -> R.string.dash_updates_new
                    update.version == mine -> R.string.dash_updates_installed
                    else -> 0
                }
                if (tag != 0) {
                    val label = TextView(activity)
                    label.setText(tag)
                    label.textSize = 13f
                    label.setTextColor(Color.WHITE)
                    label.setBackgroundColor(activity.getColor(R.color.good))
                    label.setPadding(dp(12), dp(4), dp(12), dp(4))
                    val params = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    params.topMargin = dp(10)
                    updates.addView(label, params)
                }
                val notes = TextView(activity)
                notes.text = update.notes
                notes.textSize = 14f
                notes.setTextColor(activity.getColor(R.color.hint_text))
                notes.setLineSpacing(dp(4).toFloat(), 1f)
                updates.addView(notes, spaced(12))
            }
        }
    }

    /** The owner writes what changed in the version that is installed. */
    private fun askNotes() {
        val version = BuildConfig.VERSION_NAME.substringBefore(' ')
        val input = EditText(activity)
        input.setHint(R.string.dash_updates_hint)
        input.minLines = 4
        input.gravity = Gravity.TOP
        val holder = FrameLayout(activity)
        holder.setPadding(dp(20), dp(8), dp(20), 0)
        holder.addView(input)
        val context = activity.applicationContext
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_title, version))
            .setView(holder)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.dash_updates_write) { _, _ ->
                val notes = input.text.toString().trim()
                if (notes.isEmpty()) return@setPositiveButton
                Bg.run({ Cloud.publishUpdate(context, version, notes) }) { done ->
                    if (activity.isDestroyed) return@run
                    if (done.isSuccess) loadUpdates()
                    else Toast.makeText(activity, CloudText.of(activity, done.exceptionOrNull()), Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun page(): LinearLayout {
        val content = LinearLayout(activity)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20), 0, dp(20), dp(24))
        return content
    }

    private fun scroll(content: LinearLayout, body: FrameLayout): ScrollView {
        val view = ScrollView(activity)
        view.addView(content)
        body.addView(view)
        return view
    }

    private fun card(parent: LinearLayout): LinearLayout {
        val card = LinearLayout(activity)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundResource(R.drawable.bg_card)
        card.setPadding(dp(16), dp(16), dp(16), dp(16))
        parent.addView(card, spaced(16))
        return card
    }

    private fun spaced(topDp: Int): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = dp(topDp)
        return params
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    companion object {
        const val SOCIAL = 0
        const val UPDATES = 1
        const val USER = 2
        const val SETTINGS = 3
        const val DEBUG = 4
    }
}
