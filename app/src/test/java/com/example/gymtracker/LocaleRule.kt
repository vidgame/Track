package com.example.gymtracker

import org.junit.rules.ExternalResource
import java.util.Locale

/** Fixe la langue de formatage le temps d'un test, quelle que soit celle de la machine (CI en anglais). */
class LocaleRule(private val locale: Locale = Locale.FRANCE) : ExternalResource() {
    private lateinit var previous: Locale
    override fun before() { previous = Locale.getDefault(); Locale.setDefault(locale) }
    override fun after() { Locale.setDefault(previous) }
}
