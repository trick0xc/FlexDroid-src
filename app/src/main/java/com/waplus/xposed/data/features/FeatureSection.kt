package com.waplus.xposed.data.features

import androidx.annotation.StringRes
import com.waplus.xposed.R

/**
 * Subheader shown above a group of features inside a category page
 * (e.g. "Messages", "Home screen" in the Customization tab).
 */
enum class FeatureSection(
    val key: String,
    @StringRes val titleRes: Int,
) {
    Messages("messages", R.string.section_messages),
    HomeScreen("home_screen", R.string.section_home_screen),
    Chats("chats", R.string.section_chats),
    Bubbles("bubbles", R.string.section_bubbles),
    Calls("calls", R.string.section_calls),
    Presence("presence", R.string.section_presence),
    Receipts("receipts", R.string.section_receipts),
    Status("status", R.string.section_status),
    Stickers("stickers", R.string.section_stickers),
    PhotosVideos("photos_videos", R.string.section_photos_videos),
    Audio("audio", R.string.section_audio),
    Groups("groups", R.string.section_groups),
    Translation("translation", R.string.section_translation),
    Schedule("schedule", R.string.section_schedule),
    Search("search", R.string.section_search),
    Navigation("navigation", R.string.section_navigation),
}
