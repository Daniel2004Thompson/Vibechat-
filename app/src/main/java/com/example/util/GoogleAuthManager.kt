package com.example.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException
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

    internal fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    internal fun hasValidWebClientId(clientId: String): Boolean {
        val trimmed = clientId.trim()
        if (!trimmed.endsWith(".apps.googleusercontent.com")) return false
        val prefix = trimmed.substringBefore("-")
        return prefix.isNotEmpty() && prefix.all { it.isDigit() }
    }

    internal fun formatCredentialError(
        type: String?,
        rawMessage: String?,
        exceptionClass: String = "GetCredentialException"
    ): String {
        val cleanType = type?.trim().orEmpty().ifBlank { "unknown_type" }
        val cleanMsg = rawMessage?.trim().orEmpty()
        val combined = "$exceptionClass $cleanType $cleanMsg"
        val hint = when {
            combined.contains("28444") ||
                combined.contains("Developer console", ignoreCase = true) ||
                combined.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                combined.contains("10:", ignoreCase = true) -> {
                " Hint: Google Sign-In SHA-1/package mismatch. Add the Android OAuth client ID with this app's package name and SHA-1 in Google Cloud Console."
            }
            combined.contains("16:", ignoreCase = true) ||
                combined.contains("Cannot find a matching credential", ignoreCase = true) -> {
                " Hint: No matching Google credential was found on this device."
            }
            combined.contains("network", ignoreCase = true) ||
                combined.contains("7:", ignoreCase = true) -> {
                " Hint: Check your internet connection and try again."
            }
            else -> ""
        }
        val detail = cleanMsg.ifBlank { "No error message provided." }
        return "CredentialManager [$exceptionClass | $cleanType]: $detail$hint"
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
     * and a SHA-256 hashed nonce. Runs `getCredential` on the Main dispatcher as required by
     * Credential Manager for Activity-backed prompts.
     */
    fun launchGoogleSignIn(
        context: Context,
        scope: CoroutineScope,
        onResult: (GoogleSignInResult) -> Unit
    ) {
        val activity = findActivity(context)
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onResult(GoogleSignInResult.Error("Unable to open Google sign-in right now. Please reopen the app and try again."))
            return
        }

        val serverClientId = resolveWebClientId(activity)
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

        scope.launch(Dispatchers.Main.immediate) {
            val result = try {
                // Must run on Main dispatcher so Credential Manager can attach to the Activity window
                val response = credentialManager.getCredential(
                    context = activity,
                    request = request
                )
                val credential = response.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                    val token = googleId.idToken
                    if (token.isBlank()) {
                        GoogleSignInResult.Error("Google did not return an ID token. Please try again.")
                    } else {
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
                    }
                    } else {
                        GoogleSignInResult.Error(
                            "CredentialManager [UnsupportedCredential | ${credential.type}]: class=${credential.javaClass.simpleName}"
                        )
                    }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: GetCredentialCancellationException) {
                val rawMessage = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: e.message?.takeIf { it.isNotBlank() }
                    ?: e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Cancelled with no message (either dismissed by user or failed inside Google Play Services)."
                val formatted = formatCredentialError(
                    type = e.type,
                    rawMessage = rawMessage,
                    exceptionClass = e.javaClass.simpleName
                )
                Log.w(TAG, formatted, e)
                GoogleSignInResult.Error(formatted)
            } catch (e: NoCredentialException) {
                val rawMessage = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: e.message?.takeIf { it.isNotBlank() }
                    ?: "No Google account credential returned on this device."
                val formatted = formatCredentialError(
                    type = e.type,
                    rawMessage = rawMessage,
                    exceptionClass = e.javaClass.simpleName
                )
                Log.w(TAG, formatted, e)
                GoogleSignInResult.Error(formatted)
            } catch (e: GoogleIdTokenParsingException) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: e.localizedMessage ?: "No details"
                val formatted = "CredentialManager [${e.javaClass.simpleName}]: $msg"
                Log.w(TAG, formatted, e)
                GoogleSignInResult.Error(formatted)
            } catch (e: GetCredentialException) {
                val rawMessage = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: e.message?.takeIf { it.isNotBlank() }
                    ?: e.localizedMessage
                val formatted = formatCredentialError(
                    type = e.type,
                    rawMessage = rawMessage,
                    exceptionClass = e.javaClass.simpleName
                )
                Log.w(TAG, formatted, e)
                GoogleSignInResult.Error(formatted)
            } catch (e: Exception) {
                val rawMessage = e.message?.takeIf { it.isNotBlank() }
                    ?: e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "No details"
                val formatted = "CredentialManager [${e.javaClass.simpleName}]: $rawMessage"
                Log.w(TAG, formatted, e)
                GoogleSignInResult.Error(formatted)
            }

            withContext(Dispatchers.Main.immediate) {
                onResult(result)
            }
        }
    }

    fun signOut(
        context: Context,
        scope: CoroutineScope,
        onComplete: () -> Unit = {}
    ) {
        val credentialManager = CredentialManager.create(context.applicationContext)
        scope.launch {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                onComplete()
            }
        }
    }
}
