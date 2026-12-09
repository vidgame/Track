package com.example.gymtracker

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

/**
 * Langues de l'interface. Le français est la langue source : les textes sont écrits en français
 * dans le code, entourés de [tr], et chaque autre langue fournit un catalogue « texte français →
 * traduction » (Translations*.kt). Ajouter une langue : une entrée ici, un catalogue dans
 * [catalogFor] et, pour les pluriels, un dossier res/values-xx. I18nCatalogTest vérifie que chaque
 * texte passé à [tr] ou [trKey] est traduit dans tous les catalogues.
 */
internal enum class AppLanguage(val tag: String, val nativeName: String, val beta: Boolean) {
    French("fr", "Français", beta = false),
    English("en", "English", beta = true);

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: French
    }
}

/** Préférence de l'appareil (pas du compte) : la langue reste celle du téléphone après une connexion. */
internal const val APP_LANGUAGE_PREF = "app_language"

/**
 * Langue courante. État Compose : un écran qui affiche un texte traduit se recompose dès que la
 * langue change. Lue aussi hors de Compose (notifications, messages du ViewModel).
 */
internal object AppLanguageState {
    private val state = mutableStateOf(AppLanguage.French)
    @Volatile private var loaded = false

    val current: AppLanguage get() = state.value

    /** Lit la préférence une fois par processus (activité, récepteur, service…). */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        load(context.appPrefs())
    }

    fun load(prefs: SharedPreferences) {
        state.value = AppLanguage.fromTag(prefs.getString(APP_LANGUAGE_PREF, null))
        loaded = true
    }

    fun set(prefs: SharedPreferences, language: AppLanguage) {
        prefs.edit().putString(APP_LANGUAGE_PREF, language.tag).apply()
        state.value = language
        loaded = true
    }

    /** Tests : impose une langue sans préférences. */
    internal fun setForTest(language: AppLanguage) {
        state.value = language
        loaded = true
    }
}

private fun catalogFor(language: AppLanguage): Map<String, String>? = when (language) {
    AppLanguage.French -> null
    AppLanguage.English -> ENGLISH_TRANSLATIONS
}

/**
 * Texte [french] dans la langue de l'interface (le texte français s'il n'est pas traduit).
 * Un même mot peut avoir deux traductions selon le contexte : la clé porte alors un suffixe
 * « @@contexte » (« Pause@@état du minuteur »), retiré du texte français affiché.
 */
internal fun tr(french: String): String =
    catalogFor(AppLanguageState.current)?.get(french) ?: french.substringBefore(CONTEXT_SEPARATOR)

private const val CONTEXT_SEPARATOR = "@@"

/**
 * Texte formaté : [french] contient des « %s » (ou « %1$s »…) remplacés par [args], dans la
 * langue de l'interface. Une traduction peut changer l'ordre des valeurs avec « %2$s ».
 */
internal fun tr(french: String, vararg args: Any?): String = String.format(uiLocale(), tr(french), *args)

/**
 * Marque un texte à traduire plus tard (libellé d'enum, catégorie enregistrée…) sans le traduire
 * tout de suite : il est traduit à l'affichage avec [tr]. Permet au test des catalogues de le trouver.
 */
internal fun trKey(french: String): String = french

/** Pluriel simple (« 1 série », « 2 séries ») selon la règle de la langue courante. */
internal fun trPlural(count: Number, one: String, other: String): String {
    val n = count.toDouble()
    val singular = when (AppLanguageState.current) {
        AppLanguage.French -> n < 2.0 && n > -2.0
        AppLanguage.English -> n == 1.0 || n == -1.0
    }
    return tr(if (singular) one else other, count)
}

/** Locale de la langue de l'interface, pour les ressources Android (pluriels). */
internal fun AppLanguage.locale(): Locale = when (this) {
    AppLanguage.French -> Locale.FRANCE
    // Anglais britannique : jour/mois/année et 24 h, comme en français (utilisateurs surtout belges et français).
    AppLanguage.English -> Locale.UK
}

/**
 * Configuration à appliquer à une activité (applyOverrideConfiguration dans attachBaseContext)
 * pour que les ressources Android (pluriels, sélecteurs de date) suivent la langue de l'app.
 */
internal fun appLanguageConfiguration(context: Context): Configuration {
    AppLanguageState.ensureLoaded(context)
    return Configuration().apply { setLocale(uiLocale()) }
}

/** Activité qui héberge ce contexte (null pour un contexte d'application). */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
