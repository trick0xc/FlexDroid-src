package app.djzrevamp.wa.data.features

import androidx.annotation.StringRes
import app.djzrevamp.wa.R

/** Top-level pages in the Home navigation list. */
enum class FeaturePage(val route: String, @StringRes val titleRes: Int, @StringRes val summaryRes: Int) {
    Audio("audio", R.string.audio_page_title, R.string.audio_page_summary),
    Conversation("conversation", R.string.conversation_page_title, R.string.conversation_page_summary),
    Emoji("emoji", R.string.emoji_page_title, R.string.emoji_page_summary),
    HomeBar("home_bar", R.string.home_bar_page_title, R.string.home_bar_page_summary),
    Status("status", R.string.status_page_title, R.string.status_page_summary),
    Sticker("sticker", R.string.sticker_page_title, R.string.sticker_page_summary),
    Themes("themes", R.string.themes_page_title, R.string.themes_page_summary),
    Time("time", R.string.time_page_title, R.string.time_page_summary),
    ;
}
