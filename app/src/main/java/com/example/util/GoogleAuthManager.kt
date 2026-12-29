package com.example.util

import android.app.Activity
import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

sealed class GoogleSignInResult {
    data class Success(
        val idToken: String,
        val rawNonce: String,
        val email: String,
        val displayName: String,
        val avatarUrl: String?
    ) : GoogleSignInResult()

    data class Error(val message: String) : GoogleSignInResult()

    data object Cancelled : GoogleSignInResult()
}

data class GoogleNoncePair(
    val rawNonce: String,
    val hashedNonce: String
)

data class OAuthJwtClaims(
    val userId: String?,
    val email: String?,
    val displayName: String?,
    val avatarUrl: String?
)

object GoogleAuthManager {
    private const val TAG = "GoogleAuthManager"
    private val secureRandom = SecureRandom()

    /**
     * Generates a cryptographically secure raw nonce and its lowercase hex SHA-256 hash.
     * Pass [GoogleNoncePair.hashedNonce] to Google Credential Manager and
     * [GoogleNoncePair.rawNonce] to Supabase Auth `signInWithIdToken`.
     */
    fun generateNoncePair(): GoogleNoncePair {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val rawNonce = bytes.joinToString("") { "%02x".format(it) }
        return GoogleNoncePair(
            rawNonce = rawNonce,
            hashedNonce = sha256Hex(rawNonce)
        )
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun extractClaimsFromJwt(jwt: String): OAuthJwtClaims? {
        return try {
            val parts = jwt.split(".")
            if (parts.size < 2) return null
            val payloadBytes = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            val json = JSONObject(String(payloadBytes, Charsets.UTF_8))
            val meta = json.optJSONObject("user_metadata")
            val userId = json.optString("sub").takeIf { it.isNotBlank() }
            val email = json.optString("email").takeIf { it.isNotBlank() }
                ?: meta?.optString("email")?.takeIf { it.isNotBlank() }
            val displayName = meta?.optString("full_name")?.takeIf { it.isNotBlank() }
                ?: meta?.optString("name")?.takeIf { it.isNotBlank() }
            val avatarUrl = meta?.optString("avatar_url")?.takeIf { it.isNotBlank() }
                ?: meta?.optString("picture")?.takeIf { it.isNotBlank() }
            OAuthJwtClaims(
                userId = userId,
                email = email,
                displayName = displayName,
                avatarUrl = avatarUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun hasValidWebClientId(clientId: String): Boolean {
        val trimmed = clientId.trim()
        if (!trimmed.endsWith(".apps.googleusercontent.com")) return false
        val prefix = trimmed.substringBefore("-")
        return prefix.isNotEmpty() && prefix.all { it.isDigit() }
    }

    fun resolveWebClientId(context: Context): String {
        val fromBuildConfig = try {
            BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        } catch (_: Exception) {
            ""
        }
        if (hasValidWebClientId(fromBuildConfig)) {
            return fromBuildConfig
        }

        val fromRes = try {
            val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resId != 0) context.getString(resId).trim() else ""
        } catch (_: Exception) {
            ""
        }
        return if (hasValidWebClientId(fromRes)) fromRes else ""
    }

    /**
     * Opens Google's native account chooser directly via Android Credential Manager
     * (`GetSignInWithGoogleOption`) using the configured Google Web Client ID as `serverClientId`
     * and a SHA-256 hashed nonce. Never falls back to an intermediate screen, AccountManager,
     * or a browser redirect.
     */
    fun launchGoogleSignIn(
        context: Context,
        scope: CoroutineScope,
        onResult: (GoogleSignInResult) -> Unit
    ) {
        val activity = context as? Activity
        if (activity == null) {
            onResult(GoogleSignInResult.Error("Unable to open Google sign-in right now. Please reopen the app and try again."))
            return
        }

        val serverClientId = resolveWebClientId(context)
        if (!hasValidWebClientId(serverClientId)) {
            onResult(
                GoogleSignInResult.Error(
                    "Google Web Client ID is not configured. Set GOOGLE_WEB_CLIENT_ID in the Secrets panel."
                )
            )
            return
        }

        val noncePair = generateNoncePair()
        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = serverClientId)
            .setNonce(noncePair.hashedNonce)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            val result = try {
                val response = withContext(Dispatchers.IO) {
                    credentialManager.getCredential(activity, request)
                }
                val credential = response.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                    val token = googleId.idToken
                    val email = googleId.id
                    val displayName = googleId.displayName ?: googleId.givenName ?: email.substringBefore("@")
                    val avatarUrl = googleId.profilePictureUri?.toString()
                    GoogleSignInResult.Success(
                        idToken = token,
                        rawNonce = noncePair.rawNonce,
                        email = email,
                        displayName = displayName,
                        avatarUrl = avatarUrl
                    )
                } else {
                    GoogleSignInResult.Error("Google sign-in returned an unsupported credential type.")
                }
            } catch (_: GetCredentialCancellationException) {
                GoogleSignInResult.Cancelled
            } catch (_: NoCredentialException) {
                GoogleSignInResult.Error("No Google account is available on this device. Add one in Settings and try again.")
            } catch (e: GetCredentialException) {
                val message = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Google sign-in failed. Please try again."
                Log.w(TAG, "CredentialManager sign-in failed: ${e.type}")
                GoogleSignInResult.Error(message)
            } catch (e: Exception) {
                val message = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Google sign-in failed. Please try again."
                Log.w(TAG, "Unexpected Google sign-in error")
                GoogleSignInResult.Error(message)
            }

            withContext(Dispatchers.Main) {
                onResult(result)
            }
        }
    }

    fun signOut(
        context: Context,
        scope: CoroutineScope,
        onComplete: () -> Unit = {}
    ) {
        val credentialManager = CredentialManager.create(context)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                onComplete()
            }
        }
    }
}
