package app.djzrevamp.wa.data.features

import androidx.annotation.StringRes
import app.djzrevamp.wa.R

/** Card/section headers used inside the feature pages. */
enum class FeatureCategory(val key: String, @StringRes val titleRes: Int) {
    CallStart("card_call_start", R.string.card_call_start),
    Calls("card_calls", R.string.card_calls),
    ConversationBubbles("card_conversation_bubbles", R.string.card_conversation_bubbles),
    DeletedMessages("card_deleted_messages", R.string.card_deleted_messages),
    Global("card_global", R.string.card_global),
    Groups("card_groups", R.string.card_groups),
    HomeScreen("card_home_screen", R.string.card_home_screen),
    MediaTypes("card_media_types", R.string.card_media_types),
    Messages("card_messages", R.string.card_messages),
    More("card_more", R.string.card_more),
    Presence("card_presence", R.string.card_presence),
    PrivacyTopics("card_privacy_topics", R.string.card_privacy_topics),
    ProfilePhotos("card_profile_photos", R.string.card_profile_photos),
    ReceiptButtons("card_receipt_buttons", R.string.card_receipt_buttons),
    Sending("card_sending", R.string.card_sending),
    Status("card_status", R.string.card_status),
    StickerCreator("card_sticker_creator", R.string.card_sticker_creator),
    StickerInfo("card_sticker_info", R.string.card_sticker_info),
    StickerSending("card_sticker_sending", R.string.card_sticker_sending),
    Ticks("card_ticks", R.string.card_ticks),
    ;
}
