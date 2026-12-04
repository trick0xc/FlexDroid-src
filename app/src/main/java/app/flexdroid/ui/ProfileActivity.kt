package app.flexdroid.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.flexdroid.R
import app.flexdroid.data.Cloud
import app.flexdroid.data.Follows
import java.text.DateFormat
import java.util.Date

/** Somebody's page: photo, name, what they published, and the button to follow them. */
class ProfileActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Themes.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = intent.getStringExtra(EXTRA_UID).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "?" }
        // Account ids come from the server: letters and digits.
        if (!Regex("[A-Za-z0-9]{1,64}").matches(uid)) {
            finish()
            return
        }
        window.statusBarColor = getColor(R.color.background)

        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(dp(20), dp(28), dp(20), dp(24))
        page.setBackgroundColor(getColor(R.color.background))
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.background))
        scroll.fitsSystemWindows = true
        scroll.addView(page)
        setContentView(scroll)

        val photo = ImageView(this)
        photo.scaleType = ImageView.ScaleType.CENTER_CROP
        photo.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        photo.clipToOutline = true
        photo.setBackgroundColor(getColor(R.color.hint_text) and 0x55FFFFFF)
        page.addView(photo, LinearLayout.LayoutParams(dp(88), dp(88)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val title = text(name, 20f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.gravity = Gravity.CENTER
        page.addView(title, wide(10))
        val summary = text(getString(R.string.cloud_loading), 13f, getColor(R.color.hint_text))
        summary.gravity = Gravity.CENTER
        page.addView(summary, wide(2))

        val follow = text("", 15f)
        follow.setTypeface(follow.typeface, Typeface.BOLD)
        follow.gravity = Gravity.CENTER
        follow.setPadding(dp(22), dp(9), dp(22), dp(9))
        fun paint() {
            val on = Follows.isFollowed(this, uid)
            follow.setText(if (on) R.string.follow_on else R.string.follow)
            follow.setTextColor(if (on) getColor(R.color.accent) else 0xFFFFFFFF.toInt())
            follow.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                if (on) setStroke(dp(1), getColor(R.color.accent)) else setColor(getColor(R.color.accent))
            }
        }
        paint()
        follow.setOnClickListener {
            val on = !Follows.isFollowed(this, uid)
            Follows.set(this, uid, name, on)
            paint()
            // The news of a followed account arrives as a notification, which Android 13 asks about.
            if (on && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (uid != Cloud.uid(this)) {
            page.addView(
                follow,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(14) }
            )
        }

        val section = text(getString(R.string.profile_their_patches), 13f, getColor(R.color.accent))
        section.setTypeface(section.typeface, Typeface.BOLD)
        page.addView(section, wide(26))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        page.addView(list, wide(4))

        val context = applicationContext
        Bg.run({ Cloud.avatar(uid) }) { found ->
            val bytes = runCatching { Base64.decode(found.getOrNull().orEmpty(), Base64.DEFAULT) }.getOrNull()
            if (!isDestroyed && bytes != null && bytes.isNotEmpty()) {
                photo.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            }
        }
        val me = Cloud.uid(this)
        Bg.run({
            Cloud.list(context)
                .filter { it.ownerUid == uid && (uid == me || (it.status != "rejected" && it.reports < Cloud.REPORT_LIMIT)) }
                .sortedByDescending { it.updatedAt }
        }) { result ->
            if (isDestroyed) return@run
            val patches = result.getOrNull()
            if (patches == null) {
                summary.text = CloudText.of(this, result.exceptionOrNull())
                return@run
            }
            summary.text = getString(R.string.profile_summary, patches.size, patches.sumOf { it.downloads })
            val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
            patches.forEach { entry ->
                val row = LinearLayout(this)
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(0, dp(10), 0, dp(10))
                val icon = ImageView(this)
                runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(entry.packageName)) }
                row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) })
                val words = LinearLayout(this)
                words.orientation = LinearLayout.VERTICAL
                words.addView(text(Apps.label(this, entry.packageName), 12f, getColor(R.color.hint_text)))
                words.addView(text(entry.name, 16f))
                words.addView(
                    text(
                        listOfNotNull(
                            if (entry.updatedAt > 0) dates.format(Date(entry.updatedAt)) else null,
                            getString(R.string.cloud_downloads, entry.downloads)
                        ).joinToString("  "),
                        12f, getColor(R.color.hint_text)
                    )
                )
                row.addView(words, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.setOnClickListener {
                    CloudPatchActivity.shown = entry
                    CloudPatchActivity.autoGet = false
                    startActivity(Intent(this, CloudPatchActivity::class.java))
                }
                list.addView(row)
            }
        }
    }

    private fun text(value: CharSequence, size: Float, color: Int? = null): TextView {
        val view = TextView(this)
        view.text = value
        view.textSize = size
        if (color != null) view.setTextColor(color)
        return view
    }

    private fun wide(topDp: Int) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(topDp) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_UID = "uid"
        const val EXTRA_NAME = "name"

        fun open(from: android.content.Context, uid: String, name: String) {
            if (uid.isEmpty()) return
            from.startActivity(Intent(from, ProfileActivity::class.java).putExtra(EXTRA_UID, uid).putExtra(EXTRA_NAME, name))
        }
    }
}
