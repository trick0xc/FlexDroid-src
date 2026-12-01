package app.djzrevamp.wa.features.themes.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dagger.hilt.android.AndroidEntryPoint

/**
 * Translucent, no-UI activity that opens the system picker (image / video)
 * so the user can choose media for a chat wallpaper or theme header.
 * Declared in the manifest with `Theme.Translucent.NoTitleBar` and
 * `excludeFromRecents=true`, same as the original.
 */
@AndroidEntryPoint
class ThemeMediaActivity : ComponentActivity() {

    private val pickMedia = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        handleResult(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mime = intent.getStringExtra(EXTRA_MIME) ?: "image/*"
        pickMedia.launch(mime)
    }

    private fun handleResult(uri: Uri?) {
        if (uri == null) {
            Toast.makeText(this, "No media selected", Toast.LENGTH_SHORT).show()
        } else {
            setResult(RESULT_OK, Intent().setData(uri))
        }
        finish()
    }

    companion object {
        const val EXTRA_MIME = "mime"
    }
}
