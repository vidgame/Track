package com.example.gymtracker

import android.content.SharedPreferences
import androidx.room.Entity
import androidx.room.PrimaryKey
import org.json.JSONObject

@Entity(tableName = "account_state")
data class AccountState(@PrimaryKey val key: String, val value: String)

internal const val GUEST_ACCOUNT = "guest"

/** Dernier état synchronisé d'un compte (base de la fusion à trois voies, #15). */
internal const val SYNC_BASE_PREFIX = "sync_base:"

/**
 * Compte que « Supprimer mon compte » peut viser : uniquement le compte Firebase connecté, s'il
 * est réel et que c'est bien lui qui est chargé dans l'app. Sinon null : rien n'est supprimé.
 */
internal fun accountDeletionTarget(isRealAccount: Boolean, signedInUid: String?, loadedAccount: String): String? =
    signedInUid?.takeIf { isRealAccount && it.isNotBlank() && it == loadedAccount && it != GUEST_ACCOUNT }

/** Seul un retour « OK » de l'écran de verrouillage confirme l'identité (annuler, retour... ne suffit pas). */
internal fun identityConfirmedByDeviceLock(resultCode: Int): Boolean = resultCode == android.app.Activity.RESULT_OK

internal fun isAccountPreference(key: String): Boolean = key.startsWith("fav_") || key in setOf(
    "goals_data", "bodyweight_kg", "local_pseudo", "local_pfp_path", "local_pfp_uri",
    "last_backup", "sync_baseline", "sync_fingerprint", "auto_sync"
)

internal fun captureAccountPreferences(prefs: SharedPreferences): String = JSONObject().apply {
    prefs.all.filterKeys(::isAccountPreference).forEach { (key, value) -> put(key, value) }
}.toString()

internal fun JSONObject.withRestoredBodyweight(snapshot: WorkoutSnapshot): JSONObject = apply {
    snapshot.validate()
    snapshot.currentBodyweightKg?.let { put("bodyweight_kg", it.toDouble()) }
}

internal fun applyAccountPreferences(prefs: SharedPreferences, raw: String) {
    val json = JSONObject(raw)
    val editor = prefs.edit()
    prefs.all.keys.filter(::isAccountPreference).forEach(editor::remove)
    json.keys().forEach { key ->
        if (!isAccountPreference(key)) return@forEach
        val value = json.get(key)
        when {
            key == "bodyweight_kg" -> {
                require(value is Number && value.toFloat().isFinite() && value.toFloat() >= 0f) { tr("Poids du corps invalide.") }
                editor.putFloat(key, value.toFloat())
            }
            key == "auto_sync" || key.startsWith("fav_") -> {
                require(value is Boolean) { tr("Préférence booléenne invalide : %s", key) }
                editor.putBoolean(key, value)
            }
            else -> {
                require(value is String) { tr("Préférence texte invalide : %s", key) }
                editor.putString(key, value)
            }
        }
    }
    check(editor.commit()) { tr("Impossible de restaurer les préférences du compte.") }
}
