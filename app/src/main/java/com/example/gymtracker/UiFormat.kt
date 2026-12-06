package com.example.gymtracker

import java.util.Locale

/** Langues dans lesquelles les textes de l'app existent (ajouter « en » avec values-en/strings.xml). */
internal val UI_LANGUAGES = setOf("fr")

/**
 * Langue des dates et des nombres affichés (#32) : celle de l'appareil (fr_FR, fr_BE, fr_CA, fr_CH…)
 * quand les textes existent dans cette langue. Sinon, le français, pour ne pas mêler des mois en
 * anglais à des phrases en français. Lue à chaque appel pour suivre un changement de langue.
 */
internal fun uiLocale(): Locale {
    val device = Locale.getDefault(Locale.Category.FORMAT)
    return if (device.language in UI_LANGUAGES) device else Locale.FRANCE
}
