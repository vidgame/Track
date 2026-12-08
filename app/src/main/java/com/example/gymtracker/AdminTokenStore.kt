package com.example.gymtracker

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val ENCRYPTED_ADMIN_TOKEN = "github_token_encrypted_v1"
internal data class AdminTokenLoad(val token: String, val warning: String? = null)

/** Migration is committed only after an encrypt/decrypt round trip. Never rotate a lost key silently. */
internal class AdminTokenStore(
    context: Context,
    private val prefs: SharedPreferences = context.getSharedPreferences("admin_github_prefs", Context.MODE_PRIVATE),
    private val alias: String = "track_admin_github_v1"
) {
    private val aad = "Track/admin/github/v1".toByteArray(Charsets.UTF_8)
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { tr("Clé de protection indisponible. Ressaisis le jeton GitHub.") }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun encryptForStorage(token: String): String? {
        if (token.isEmpty()) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(aad)
        val encoded = JSONObject().put("v", 1)
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)).toString()
        check(decrypt(encoded) == token) { tr("Vérification du stockage sécurisé impossible.") }
        return encoded
    }

    private fun decrypt(encoded: String): String {
        val json = JSONObject(encoded)
        require(json.getInt("v") == 1)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, Base64.decode(json.getString("iv"), Base64.NO_WRAP)))
        cipher.updateAAD(aad)
        return String(cipher.doFinal(Base64.decode(json.getString("data"), Base64.NO_WRAP)), Charsets.UTF_8)
    }

    fun load(): AdminTokenLoad {
        val encrypted = prefs.getString(ENCRYPTED_ADMIN_TOKEN, null)
        if (encrypted != null) return try { AdminTokenLoad(decrypt(encrypted)) }
            catch (_: Exception) { AdminTokenLoad("", tr("Le jeton GitHub protégé est inaccessible. Ressaisis-le ; la copie existante est conservée.")) }
        val legacy = prefs.getString("github_token", "").orEmpty()
        if (legacy.isEmpty()) return AdminTokenLoad("")
        return try {
            val value = encryptForStorage(legacy) ?: error("Jeton vide")
            check(prefs.edit().putString(ENCRYPTED_ADMIN_TOKEN, value).remove("github_token").commit())
            AdminTokenLoad(legacy)
        } catch (_: Exception) {
            AdminTokenLoad(legacy, tr("Protection du jeton GitHub indisponible. L'ancienne valeur est conservée ; réessaie l'enregistrement sécurisé."))
        }
    }
}
