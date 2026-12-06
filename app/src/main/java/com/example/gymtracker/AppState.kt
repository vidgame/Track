package com.example.gymtracker

import android.content.Context
import android.content.SharedPreferences

/** Fichier de préférences principal de l'application (un seul nom, partout). */
internal const val APP_PREFS = "gym_prefs"

internal fun Context.appPrefs(): SharedPreferences = getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)

/** Session demandée à l'écran de connexion. */
internal sealed interface LoginRequest {
    data object Guest : LoginRequest
    data class Google(val idToken: String, val email: String) : LoginRequest
}

/** E-mail stocké pour une session invitée (valeur historique conservée pour les installations existantes). */
internal const val GUEST_EMAIL = "no_email"

/** État de la sauvegarde cloud. Les libellés sont produits par [label], pas stockés comme état. */
internal sealed interface SyncStatus {
    data object NotChecked : SyncStatus
    data object Disabled : SyncStatus
    data object SigningIn : SyncStatus
    data object Syncing : SyncStatus
    data object Restoring : SyncStatus
    data object UpToDate : SyncStatus
    data object SlowConnection : SyncStatus
    data object CloudEmpty : SyncStatus
    data object UnreadableGoals : SyncStatus
    /** Modifications des deux appareils fusionnées ligne à ligne (#15). */
    data object Merged : SyncStatus
    /** Fusion faite localement, mais le cloud a encore changé : la prochaine synchro refusionne. */
    data object MergePending : SyncStatus
    data class ChoiceRequired(val legacyBackup: Boolean) : SyncStatus
    data class Error(val step: ErrorStep, val detail: String?) : SyncStatus

    enum class ErrorStep(val label: String) {
        OpenData("Erreur à l’ouverture des données"),
        OpenAccount("Erreur à l’ouverture"),
        SignIn("Erreur"),
        SignOut("Erreur à la déconnexion"),
        Sync("Erreur de synchronisation"),
        Restore("Erreur de récupération"),
    }

    val isError: Boolean get() = this is Error
    val isUpToDate: Boolean get() = this == UpToDate || this == Merged

    fun label(): String = when (this) {
        NotChecked -> "Non vérifiée"
        Disabled -> "Désactivée"
        SigningIn -> "Identification..."
        Syncing -> "Synchronisation..."
        Restoring -> "Récupération..."
        UpToDate -> "À jour ✅"
        SlowConnection -> "Connexion lente : données locales conservées"
        CloudEmpty -> "Cloud vide : données locales conservées"
        UnreadableGoals -> "Objectifs illisibles : récupère la sauvegarde cloud"
        Merged -> "Modifications des deux appareils fusionnées ✅"
        MergePending -> "Fusion en attente : le cloud a encore changé"
        is ChoiceRequired -> if (legacyBackup) "Ancienne sauvegarde différente : choix requis" else "Données différentes : choix requis"
        is Error -> if (detail.isNullOrBlank()) step.label else "${step.label}. $detail"
    }
}

/** Onglets principaux, dans l'ordre de la barre de navigation. */
internal enum class MainTab { Home, Performance, Timer }

/** Pages de la fiche profil. */
internal enum class ProfileRoute { Main, Settings, Notifications, AdminUpdate }
