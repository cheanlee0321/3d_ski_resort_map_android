package app.skiresort3d.data.team

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException

sealed interface GoogleSignInResult {
    data class Success(val idToken: String, val displayName: String?) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data class Error(val message: String) : GoogleSignInResult
}

object GoogleSignInHelper {
    suspend fun signIn(activityContext: Context): GoogleSignInResult {
        val webClientIdRes = activityContext.resources.getIdentifier(
            "default_web_client_id",
            "string",
            activityContext.packageName,
        )
        if (webClientIdRes == 0) {
            return GoogleSignInResult.Error(
                "Missing default_web_client_id. Re-download google-services.json after enabling Google Sign-In.",
            )
        }
        val webClientId = activityContext.getString(webClientIdRes)
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Error("default_web_client_id is empty.")
        }

        return try {
            val googleIdOption = GetSignInWithGoogleOption.Builder(webClientId)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val response = CredentialManager.create(activityContext)
                .getCredential(activityContext, request)
            val cred = response.credential
            if (cred is CustomCredential &&
                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                GoogleSignInResult.Success(
                    idToken = googleCred.idToken,
                    displayName = googleCred.displayName,
                )
            } else {
                GoogleSignInResult.Error("Unexpected credential type: ${cred.type}")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            val detail = e.errorMessage?.toString()?.takeIf { it.isNotBlank() } ?: e.message
            GoogleSignInResult.Error(
                if (!detail.isNullOrBlank()) {
                    "Google Sign-In unavailable ($detail)"
                } else {
                    "No Google credential available. Check Android Google account and Firebase SHA-1 setup."
                },
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.message ?: "Google Sign-In failed")
        }
    }
}
