package net.kitagy.taprepeat.localization

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import java.util.Locale

/** Returns a context that also respects the in-app locale outside an Activity. */
fun Context.localizedForApp(): Context {
    val languageTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    if (languageTags.isBlank()) return this

    val locale = Locale.forLanguageTag(languageTags.substringBefore(','))
    val configuration = Configuration(resources.configuration).apply {
        setLocale(locale)
    }
    return createConfigurationContext(configuration)
}
