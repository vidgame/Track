package com.example.gymtracker

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException

/** Résultat d'une connexion Google : l'annulation par l'utilisateur n'est pas une erreur. */
internal sealed interface GoogleSignInOutcome {
    data class SignedIn(val idToken: String, val email: String) : GoogleSignInOutcome
    data object Cancelled : GoogleSignInOutcome
    data class Failed(val message: String) : GoogleSignInOutcome
}

/**
 * Connexion Google via Credential Manager, partagée par l'écran de connexion et le profil.
 * Remplace `GoogleSignIn` (play-services-auth), déprécié.
 */
internal class GoogleAccountSignIn(private val context: Context, private val webClientId: String) {
    private val credentials = CredentialManager.create(context)

    /** Bouton « Se connecter avec Google » : affiche toujours le sélecteur de compte. */
    suspend fun signIn(): GoogleSignInOutcome = try {
        val option = GetSignInWithGoogleOption.Builder(webClientId).build()
        val response = credentials.getCredential(context, GetCredentialRequest.Builder().addCredentialOption(option).build())
        val credential = response.credential
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val google = GoogleIdTokenCredential.createFrom(credential.data)
            GoogleSignInOutcome.SignedIn(google.idToken, google.id)
        } else GoogleSignInOutcome.Failed(tr("Connexion Google impossible : réponse inattendue."))
    } catch (e: CancellationException) {
        throw e
    } catch (_: GetCredentialCancellationException) {
        GoogleSignInOutcome.Cancelled
    } catch (_: NoCredentialException) {
        GoogleSignInOutcome.Failed(tr("Aucun compte Google sur ce téléphone. Ajoute un compte dans les paramètres Android."))
    } catch (e: GetCredentialException) {
        android.util.Log.w("Track", "Connexion Google impossible (${e.type})", e)
        GoogleSignInOutcome.Failed(tr("Connexion Google impossible. Vérifie ta connexion Internet et réessaie."))
    } catch (e: GoogleIdTokenParsingException) {
        android.util.Log.w("Track", "Jeton Google illisible", e)
        GoogleSignInOutcome.Failed(tr("Connexion Google impossible : jeton illisible."))
    }

    /**
     * Jeton du compte déjà autorisé, sans sélecteur si possible (sélection automatique).
     * Null si aucun compte autorisé n'est disponible.
     */
    suspend fun authorizedIdToken(): String? = try {
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .build()
        val credential = credentials.getCredential(context, GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Track", "Jeton Google indisponible", e)
        null
    }

    /** Déconnexion : le prochain lancement ne resélectionne pas automatiquement ce compte. */
    suspend fun signOut() {
        try { credentials.clearCredentialState(ClearCredentialStateRequest()) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { android.util.Log.w("Track", "Effacement de la session Google impossible", e) }
    }
}

/**
 * Retire les autorisations Google accordées à Track (profil et Google Drive), après la
 * suppression du compte. Un échec est sans conséquence : les données sont déjà effacées.
 */
internal fun revokeGoogleAccess(context: Context, email: String?) {
    if (email.isNullOrBlank()) return
    val request = com.google.android.gms.auth.api.identity.RevokeAccessRequest.builder()
        .setAccount(android.accounts.Account(email, "com.google"))
        .setScopes(listOf(com.google.android.gms.common.api.Scope(DRIVE_FILE_SCOPE)))
        .build()
    com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(context).revokeAccess(request)
        .addOnFailureListener { android.util.Log.w("Track", "Révocation de l'accès Google impossible", it) }
}

@Composable
internal fun rememberGoogleAccountSignIn(): GoogleAccountSignIn {
    // Credential Manager affiche son sélecteur au-dessus de l'activité : il faut son contexte.
    val context = LocalContext.current
    val webClientId = stringResource(R.string.google_web_client_id)
    return remember(context, webClientId) { GoogleAccountSignIn(context, webClientId) }
}
