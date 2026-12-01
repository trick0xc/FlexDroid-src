package com.waplus.xposed.data.features

import androidx.annotation.StringRes
import com.waplus.xposed.R

/**
 * One toggle. Each enum entry is a self-contained declaration of
 * - the preference key used by both the UI and the Xposed side
 * - the strings shown in the UI
 * - which category tab and which section inside it it lives under
 * - whether a real hook is wired yet (greys the toggle out if not)
 *
 * **Add a feature** = add an entry here + add two strings in strings.xml.
 * Everything else is driven off this enum.
 */
enum class Feature(
    val key: String,
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int,
    val category: FeatureCategory,
    val section: FeatureSection,
    val defaultEnabled: Boolean = false,
    val hookWired: Boolean = false,
) {
    // --- Customization ▸ Messages ---
    ViewOnceText(
        key = "view_once_text",
        titleRes = R.string.feature_view_once_text,
        descRes = R.string.feature_view_once_text_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.Messages,
    ),
    ScheduleMessage(
        key = "schedule_message",
        titleRes = R.string.feature_schedule_message,
        descRes = R.string.feature_schedule_message_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.Messages,
    ),
    RoundedBubbleTails(
        key = "rounded_bubble_tails",
        titleRes = R.string.feature_rounded_bubble_tails,
        descRes = R.string.feature_rounded_bubble_tails_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.Messages,
    ),
    StickerSound(
        key = "sticker_sound",
        titleRes = R.string.feature_sticker_sound,
        descRes = R.string.feature_sticker_sound_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.Messages,
        hookWired = true,
    ),
    AllInEveryGroup(
        key = "all_in_every_group",
        titleRes = R.string.feature_all_in_every_group,
        descRes = R.string.feature_all_in_every_group_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.Messages,
    ),

    // --- Customization ▸ Home screen ---
    FloatingBottomBar(
        key = "floating_bottom_bar",
        titleRes = R.string.feature_floating_bottom_bar,
        descRes = R.string.feature_floating_bottom_bar_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.HomeScreen,
    ),
    ChatPreview(
        key = "chat_preview",
        titleRes = R.string.feature_chat_preview,
        descRes = R.string.feature_chat_preview_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.HomeScreen,
        hookWired = true,
    ),
    MediaInChatList(
        key = "media_in_chat_list",
        titleRes = R.string.feature_media_in_chat_list,
        descRes = R.string.feature_media_in_chat_list_desc,
        category = FeatureCategory.Customization,
        section = FeatureSection.HomeScreen,
    ),

    // --- Privacy ---
    HideReadReceipts(
        key = "hide_read_receipts",
        titleRes = R.string.feature_hide_read_receipts,
        descRes = R.string.feature_hide_read_receipts_desc,
        category = FeatureCategory.Privacy,
        section = FeatureSection.Receipts,
    ),
    HideTyping(
        key = "hide_typing",
        titleRes = R.string.feature_hide_typing,
        descRes = R.string.feature_hide_typing_desc,
        category = FeatureCategory.Privacy,
        section = FeatureSection.Presence,
    ),
    HideRecording(
        key = "hide_recording",
        titleRes = R.string.feature_hide_recording,
        descRes = R.string.feature_hide_recording_desc,
        category = FeatureCategory.Privacy,
        section = FeatureSection.Presence,
    ),
    FreezeLastSeen(
        key = "freeze_last_seen",
        titleRes = R.string.feature_freeze_last_seen,
        descRes = R.string.feature_freeze_last_seen_desc,
        category = FeatureCategory.Privacy,
        section = FeatureSection.Presence,
    ),
    AntiViewOnce(
        key = "anti_view_once",
        titleRes = R.string.feature_anti_view_once,
        descRes = R.string.feature_anti_view_once_desc,
        category = FeatureCategory.Privacy,
        section = FeatureSection.Messages,
    ),
    AntiDelete(
        key = "anti_delete",
        titleRes = R.string.feature_anti_delete,
        descRes = R.string.feature_anti_delete_desc,
        category = FeatureCategory.Privacy,
        section = FeatureSection.Messages,
    ),

    // --- Media ---
    PhotoQuality(
        key = "media_photo_quality",
        titleRes = R.string.feature_media_photo_quality,
        descRes = R.string.feature_media_photo_quality_desc,
        category = FeatureCategory.Media,
        section = FeatureSection.PhotosVideos,
    ),
    VideoQuality(
        key = "media_video_quality",
        titleRes = R.string.feature_media_video_quality,
        descRes = R.string.feature_media_video_quality_desc,
        category = FeatureCategory.Media,
        section = FeatureSection.PhotosVideos,
    ),
    AudioAsVoice(
        key = "audio_as_voice",
        titleRes = R.string.feature_audio_as_voice,
        descRes = R.string.feature_audio_as_voice_desc,
        category = FeatureCategory.Media,
        section = FeatureSection.Audio,
    ),
    SaveStatus(
        key = "save_status",
        titleRes = R.string.feature_save_status,
        descRes = R.string.feature_save_status_desc,
        category = FeatureCategory.Media,
        section = FeatureSection.Status,
    ),

    // --- Utilities ---
    CopyText(
        key = "copy_text",
        titleRes = R.string.feature_copy_text,
        descRes = R.string.feature_copy_text_desc,
        category = FeatureCategory.Utilities,
        section = FeatureSection.Messages,
    ),
    DownloadBoost(
        key = "download_boost",
        titleRes = R.string.feature_download_boost,
        descRes = R.string.feature_download_boost_desc,
        category = FeatureCategory.Utilities,
        section = FeatureSection.PhotosVideos,
    ),
    DisableMetaAi(
        key = "disable_meta_ai",
        titleRes = R.string.feature_disable_meta_ai,
        descRes = R.string.feature_disable_meta_ai_desc,
        category = FeatureCategory.Utilities,
        section = FeatureSection.Search,
    ),
    RemoveAds(
        key = "remove_ads",
        titleRes = R.string.feature_remove_ads,
        descRes = R.string.feature_remove_ads_desc,
        category = FeatureCategory.Utilities,
        section = FeatureSection.Status,
    ),

    // --- Props (unreleased WA flags we flip on) ---
    PropUsernames(
        key = "prop_usernames",
        titleRes = R.string.feature_prop_usernames,
        descRes = R.string.feature_prop_usernames_desc,
        category = FeatureCategory.Props,
        section = FeatureSection.Chats,
    ),
    PropTranslation(
        key = "prop_translation",
        titleRes = R.string.feature_prop_translation,
        descRes = R.string.feature_prop_translation_desc,
        category = FeatureCategory.Props,
        section = FeatureSection.Translation,
    ),

    ;

    companion object {
        val byKey: Map<String, Feature> = entries.associateBy { it.key }

        fun forCategory(category: FeatureCategory): List<Feature> =
            entries.filter { it.category == category }

        /** Features grouped by section, in enum-declaration order per section. */
        fun groupedByCategory(category: FeatureCategory): LinkedHashMap<FeatureSection, List<Feature>> {
            val out = LinkedHashMap<FeatureSection, MutableList<Feature>>()
            for (f in entries) {
                if (f.category != category) continue
                out.getOrPut(f.section) { mutableListOf() }.add(f)
            }
            @Suppress("UNCHECKED_CAST")
            return out as LinkedHashMap<FeatureSection, List<Feature>>
        }
    }
}
