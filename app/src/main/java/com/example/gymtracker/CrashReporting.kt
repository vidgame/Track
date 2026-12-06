package com.example.gymtracker

import android.content.Context
import androidx.core.content.edit
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CancellationException

/**
 * Rapports de plantage Firebase Crashlytics, **désactivés par défaut** : rien n'est envoyé
 * tant que l'utilisateur ne l'a pas accepté dans Paramètres › Confidentialité. Le choix vaut
 * pour l'appareil, quel que soit le compte connecté.
 */
internal object CrashReporting {
    private const val PREFS = "track_privacy"
    private const val ENABLED = "crash_reports_enabled"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(ENABLED, false)

    /** À appeler au démarrage : applique le choix enregistré (le manifeste désactive la collecte). */
    fun applySavedChoice(context: Context) {
        crashlytics()?.isCrashlyticsCollectionEnabled = isEnabled(context)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(ENABLED, enabled) }
        crashlytics()?.let {
            it.isCrashlyticsCollectionEnabled = enabled
            // Un refus efface aussi les rapports en attente : rien ne part plus tard.
            if (!enabled) it.deleteUnsentReports()
        }
    }

    /**
     * Erreur non fatale sur un chemin sensible (synchronisation, médias, restauration).
     * Journalisée localement dans tous les cas, envoyée seulement avec l'accord de l'utilisateur.
     */
    fun recordNonFatal(context: Context?, where: String, error: Throwable) {
        if (error is CancellationException) return
        android.util.Log.w("Track", where, error)
        if (context == null || !isEnabled(context)) return
        crashlytics()?.run {
            log(where)
            recordException(error)
        }
    }

    // Absent des tests JVM et si Firebase n'est pas initialisé : jamais bloquant.
    private fun crashlytics(): FirebaseCrashlytics? = try { FirebaseCrashlytics.getInstance() } catch (_: Exception) { null }
}
