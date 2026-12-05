package app.flexdroid.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import app.flexdroid.R
import app.flexdroid.data.Cloud

/**
 * The Premium page: one lifetime pass that lifts the daily download limit.
 * Payment is a manual Pix for now — the account pays, taps "I paid", and the
 * owner marks it premium. The price, the Pix key and the contact come from the
 * cloud (config/premium), so they can change without a new build.
 */
class PremiumActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Themes.wrap(newBase))

    private lateinit var page: LinearLayout
    private var info: Cloud.PremiumInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = getColor(R.color.background)
        page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(dp(22), dp(28), dp(22), dp(24))
        page.setBackgroundColor(getColor(R.color.background))
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.background))
        scroll.fitsSystemWindows = true
        scroll.addView(page)
        setContentView(scroll)
        draw(loading = true, premium = Cloud.premiumCached(this))

        val context = applicationContext
        Bg.run({ Cloud.premiumInfo() to runCatching { Cloud.isPremium(context) }.getOrDefault(Cloud.premiumCached(context)) }) { result ->
            if (isDestroyed) return@run
            val pair = result.getOrNull()
            if (pair != null) info = pair.first
            draw(loading = false, premium = pair?.second ?: Cloud.premiumCached(this))
        }
    }

    private fun draw(loading: Boolean, premium: Boolean) {
        page.removeAllViews()
        val crown = text("⭐", 44f)
        crown.gravity = Gravity.CENTER
        page.addView(crown, wide(0))
        val title = text(getString(R.string.premium_title), 24f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.gravity = Gravity.CENTER
        page.addView(title, wide(6))

        val status = text(
            when {
                loading -> getString(R.string.cloud_loading)
                premium -> getString(R.string.premium_active)
                else -> getString(R.string.premium_inactive)
            },
            15f,
            if (premium) getColor(R.color.good) else getColor(R.color.hint_text)
        )
        status.gravity = Gravity.CENTER
        page.addView(status, wide(10))

        if (Cloud.uid(this) == null) {
            page.addView(text(getString(R.string.premium_need_account), 14f, getColor(R.color.hint_text)), wide(20))
            return
        }
        if (Cloud.isOwner(this)) {
            buildAdmin()
            return
        }
        if (premium) {
            page.addView(text(getString(R.string.premium_thanks), 15f, getColor(R.color.hint_text)), wide(20))
            return
        }

        val price = info?.price ?: "R$ 19,90"
        val benefit = text(getString(R.string.premium_benefit, price), 16f)
        benefit.setLineSpacing(dp(4).toFloat(), 1f)
        page.addView(benefit, wide(24))

        val pix = info?.pix.orEmpty()
        if (pix.isNotBlank()) {
            page.addView(text(getString(R.string.premium_pix_label), 13f, getColor(R.color.accent)), wide(24))
            val key = text(pix, 16f)
            key.setPadding(dp(14), dp(12), dp(14), dp(12))
            key.setBackgroundResource(R.drawable.bg_field)
            page.addView(key, wide(6))
            val copy = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            copy.setText(R.string.premium_copy)
            copy.setOnClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("pix", pix))
                Toast.makeText(this, R.string.premium_copied, Toast.LENGTH_SHORT).show()
            }
            page.addView(copy, wide(8))
        } else {
            page.addView(text(getString(R.string.premium_no_pix), 14f, getColor(R.color.hint_text)), wide(24))
        }

        val paid = MaterialButton(this)
        paid.setText(R.string.premium_paid)
        paid.setOnClickListener { declarePaid() }
        page.addView(paid, wide(16))

        val check = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        check.setText(R.string.premium_check)
        check.setOnClickListener {
            draw(loading = true, premium = false)
            val context = applicationContext
            Bg.run({ Cloud.isPremium(context) }) { result ->
                if (isDestroyed) return@run
                val now = result.getOrDefault(false)
                draw(loading = false, premium = now)
                if (result.isSuccess && !now) Toast.makeText(this, R.string.premium_not_yet, Toast.LENGTH_LONG).show()
                else if (result.isFailure) Toast.makeText(this, CloudText.of(this, result.exceptionOrNull()), Toast.LENGTH_LONG).show()
            }
        }
        page.addView(check, wide(8))
        page.addView(text(getString(R.string.premium_how), 13f, getColor(R.color.hint_text)), wide(20))
    }

    /** The owner's panel: who paid, and one tap to make each premium. */
    private fun buildAdmin() {
        page.addView(text(getString(R.string.premium_admin_title), 13f, getColor(R.color.accent)), wide(24))
        val state = text(getString(R.string.cloud_loading), 14f, getColor(R.color.hint_text))
        page.addView(state, wide(8))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        page.addView(list, wide(8))

        val context = applicationContext
        Bg.run({ Cloud.premiumRequests(context) }) { result ->
            if (isDestroyed) return@run
            val requests = result.getOrNull()
            if (requests == null) {
                state.text = CloudText.of(this, result.exceptionOrNull())
                return@run
            }
            state.text = if (requests.isEmpty()) getString(R.string.premium_admin_none)
            else getString(R.string.premium_admin_count, requests.size)
            requests.forEach { request ->
                val row = LinearLayout(this)
                row.orientation = LinearLayout.VERTICAL
                row.setPadding(0, dp(12), 0, dp(12))
                row.addView(text(request.name.ifBlank { "?" }, 16f))
                row.addView(text(request.uid, 12f, getColor(R.color.hint_text)))
                val activate = MaterialButton(this)
                activate.setText(R.string.premium_admin_activate)
                activate.setOnClickListener {
                    activate.isEnabled = false
                    Bg.run({ Cloud.setPremium(context, request.uid, true) }) { done ->
                        if (isDestroyed) return@run
                        if (done.isSuccess) {
                            Toast.makeText(this, R.string.premium_admin_done, Toast.LENGTH_SHORT).show()
                            recreate()
                        } else {
                            activate.isEnabled = true
                            Toast.makeText(this, CloudText.of(this, done.exceptionOrNull()), Toast.LENGTH_LONG).show()
                        }
                    }
                }
                row.addView(activate, wide(6))
                val line = View(this)
                line.setBackgroundColor(getColor(R.color.outline))
                row.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
                list.addView(row)
            }
        }
    }

    private fun declarePaid() {
        if (!Cloud.verified(this) || Cloud.name(this).isEmpty()) {
            Toast.makeText(this, R.string.premium_need_account, Toast.LENGTH_LONG).show()
            return
        }
        val context = applicationContext
        Bg.run({ Cloud.requestPremium(context) }) { result ->
            if (isDestroyed) return@run
            if (result.isFailure) {
                Toast.makeText(this, CloudText.of(this, result.exceptionOrNull()), Toast.LENGTH_LONG).show()
                return@run
            }
            val contact = info?.contact.orEmpty()
            Toast.makeText(this, R.string.premium_paid_done, Toast.LENGTH_LONG).show()
            if (contact.isNotBlank()) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(contact))) }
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
        fun open(from: Context) = from.startActivity(Intent(from, PremiumActivity::class.java))
    }
}
