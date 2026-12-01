package app.djzrevamp.wa.data.theme

import androidx.annotation.StringRes
import app.djzrevamp.wa.R

/** Material You color-generation styles (same labels as the original string catalog). */
enum class ColorStyle(@StringRes val titleRes: Int) {
    TonalSpot(R.string.color_style_tonal_spot),
    Content(R.string.color_style_content),
    Expressive(R.string.color_style_expressive),
    Fidelity(R.string.color_style_fidelity),
    Monochrome(R.string.color_style_monochrome),
    Neutral(R.string.color_style_neutral),
    Rainbow(R.string.color_style_rainbow),
    Vibrant(R.string.color_style_vibrant),
    FruitSalad(R.string.color_style_fruit_salad),
    ;
}

/** Material Design color specification generation. */
enum class ColorSpec(@StringRes val titleRes: Int) {
    Spec2021(R.string.color_spec_2021),
    Spec2025(R.string.color_spec_2025),
    ;
}
