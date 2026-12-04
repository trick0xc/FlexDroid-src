package app.flexdroid.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.flexdroid.R
import app.flexdroid.data.Cloud

/** Receives a shared link to a patch of the cloud, finds the patch and opens its screen. */
class LinkActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Themes.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.data?.lastPathSegment.orEmpty()
        // Ids are made by the app: letters, digits and dashes. Anything else is not a patch link.
        if (!Regex("[A-Za-z0-9-]{1,64}").matches(id)) {
            finish()
            return
        }
        val waiting = TextView(this)
        waiting.setText(R.string.cloud_loading)
        waiting.gravity = Gravity.CENTER
        setContentView(waiting)

        val context = applicationContext
        Bg.run({
            Cloud.list(context).firstOrNull { it.id == id } ?: throw Cloud.CloudException(Cloud.GONE)
        }) { result ->
            if (isDestroyed) return@run
            result.onSuccess {
                CloudPatchActivity.shown = it
                CloudPatchActivity.autoGet = false
                startActivity(Intent(this, CloudPatchActivity::class.java))
            }.onFailure {
                Toast.makeText(this, CloudText.of(this, it), Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }
}
