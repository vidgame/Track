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
        OpenData(trKey("Erreur à l’ouverture des données")),
        OpenAccount(trKey("Erreur à l’ouverture")),
        SignIn(trKey("Erreur")),
        SignOut(trKey("Erreur à la déconnexion")),
        Sync(trKey("Erreur de synchronisation")),
        Restore(trKey("Erreur de récupération")),
    }

    val isError: Boolean get() = this is Error
    val isUpToDate: Boolean get() = this == UpToDate || this == Merged

    fun label(): String = when (this) {
        NotChecked -> tr("Non vérifiée")
        Disabled -> tr("Désactivée")
        SigningIn -> tr("Identification...")
        Syncing -> tr("Synchronisation...")
        Restoring -> tr("Récupération...")
        UpToDate -> tr("À jour ✅")
        SlowConnection -> tr("Connexion lente : données locales conservées")
        CloudEmpty -> tr("Cloud vide : données locales conservées")
        UnreadableGoals -> tr("Objectifs illisibles : récupère la sauvegarde cloud")
        Merged -> tr("Modifications des deux appareils fusionnées ✅")
        MergePending -> tr("Fusion en attente : le cloud a encore changé")
        is ChoiceRequired -> if (legacyBackup) tr("Ancienne sauvegarde différente : choix requis") else tr("Données différentes : choix requis")
        is Error -> if (detail.isNullOrBlank()) tr(step.label) else "${tr(step.label)}. $detail"
    }
}

/** Onglets principaux, dans l'ordre de la barre de navigation. */
internal enum class MainTab { Home, Performance, Timer }

/** Pages de la fiche profil. */
internal enum class ProfileRoute { Main, Settings, Notifications, AdminModeration }
