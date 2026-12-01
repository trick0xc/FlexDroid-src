package app.djzrevamp.wa.data.emoji

import androidx.annotation.StringRes
import app.djzrevamp.wa.R

enum class EmojiSet(val key: String, @StringRes val labelRes: Int) {
    System("system", R.string.emoji_set_system),
    WhatsApp("whatsapp", R.string.emoji_set_whatsapp),
    Apple("apple", R.string.emoji_set_apple),
    Google("google", R.string.emoji_set_google),
    Facebook("facebook", R.string.emoji_set_facebook),
    Twitter("twitter", R.string.emoji_set_twitter),
    Windows("windows", R.string.emoji_set_windows),
    Windows3D("windows_3d", R.string.emoji_set_windows_3d),
    Custom("custom", R.string.emoji_set_custom),
    ;
}
