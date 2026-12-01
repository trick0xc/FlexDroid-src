package com.waplus.xposed.data.features

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.ui.graphics.vector.ImageVector
import com.waplus.xposed.R

/**
 * Top-level buckets shown as chip tabs in the Features screen.
 * Order here = display order.
 */
enum class FeatureCategory(
    val key: String,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val icon: ImageVector,
) {
    Privacy(
        key = "privacy",
        titleRes = R.string.category_privacy,
        subtitleRes = R.string.category_privacy_sub,
        icon = Icons.Outlined.Shield,
    ),
    Customization(
        key = "customization",
        titleRes = R.string.category_customization,
        subtitleRes = R.string.category_customization_sub,
        icon = Icons.Outlined.Palette,
    ),
    Media(
        key = "media",
        titleRes = R.string.category_media,
        subtitleRes = R.string.category_media_sub,
        icon = Icons.Outlined.PhotoLibrary,
    ),
    Utilities(
        key = "utilities",
        titleRes = R.string.category_utilities,
        subtitleRes = R.string.category_utilities_sub,
        icon = Icons.Outlined.Build,
    ),
    Props(
        key = "props",
        titleRes = R.string.category_props,
        subtitleRes = R.string.category_props_sub,
        icon = Icons.Outlined.Science,
    ),
}
