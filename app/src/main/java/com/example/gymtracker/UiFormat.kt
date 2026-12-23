package com.example.gymtracker

import java.util.Locale

/**
 * Langue des dates et des nombres affichés (#32) : celle choisie dans l'app ([AppLanguageState]).
 * La variante régionale de l'appareil est gardée quand elle est de la même langue (fr_BE, fr_CA,
 * en_GB…), sinon la variante par défaut de la langue, pour ne pas mêler des mois dans une autre
 * langue aux phrases. Lue à chaque appel pour suivre un changement de langue.
 */
internal fun uiLocale(): Locale {
    val language = AppLanguageState.current
    val device = Locale.getDefault(Locale.Category.FORMAT)
    return if (device.language == language.tag) device else language.locale()
}

/**
 * Motif court jour + mois de la région de [locale] : « dd/MM » en France ou au Royaume-Uni,
 * « MM/dd » aux États-Unis… « dd/MM » si Android ne peut pas le donner (tests JVM).
 */
internal fun shortDayMonthPattern(locale: Locale = uiLocale()): String =
    runCatching { android.text.format.DateFormat.getBestDateTimePattern(locale, "ddMM") }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: "dd/MM"

/** Jour et mois en toutes lettres (« d MMMM ») ou abrégé (« d MMM »), dans l'ordre de la région : « October 25 » aux États-Unis. */
internal fun dayMonthPattern(month: String, locale: Locale = uiLocale()): String =
    runCatching { android.text.format.DateFormat.getBestDateTimePattern(locale, "d$month") }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: "d $month"

/** « 40 % » en français, « 40% » en anglais. */
internal fun percentLabel(number: String): String = tr("%s %%", number)
