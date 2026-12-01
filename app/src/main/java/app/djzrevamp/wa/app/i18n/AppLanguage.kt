package app.djzrevamp.wa.app.i18n

import android.content.Context
import android.content.res.Configuration
import androidx.core.os.LocaleListCompat
import androidx.appcompat.app.AppCompatDelegate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists and applies the user-chosen UI locale via `AppCompatDelegate`.
 * `applyStored()` is called on Application onCreate; `onConfigurationChanged`
 * refreshes the cached current language.
 */
@Singleton
class AppLanguage @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _current = MutableStateFlow<String?>(null)
    val current: StateFlow<String?> get() = _current

    fun applyStored() {
        val tag = readTag()
        if (tag != null) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
        _current.value = tag ?: systemTag()
    }

    fun onConfigurationChanged(@Suppress("UNUSED_PARAMETER") newConfig: Configuration) {
        _current.value = readTag() ?: systemTag()
    }

    /** Replace with real persistence (DataStore / SharedPreferences). */
    private fun readTag(): String? = null

    private fun systemTag(): String =
        context.resources.configuration.locales.get(0)?.toLanguageTag() ?: Locale.getDefault().toLanguageTag()
}
