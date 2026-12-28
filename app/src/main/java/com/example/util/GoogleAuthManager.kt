package com.example.util

import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.util.Patterns
import org.json.JSONObject
import java.net.URLDecoder
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.data.remote.SupabaseClientManager
import com.google.android.gms.common.AccountPicker
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class GoogleSignInResult {
    data class Success(
        val idToken: String,
        val email: String,
        val displayName: String,
        val avatarUrl: String?
    ) : GoogleSignInResult()

    data class Error(val message: String) : GoogleSignInResult()

    object Cancelled : GoogleSignInResult()
}

sealed class OAuthCallbackResult {
    data class Tokens(
        val accessToken: String,
        val refreshToken: String? = null
    ) : OAuthCallbackResult()

    data class Error(val message: String) : OAuthCallbackResult()
}

data class OAuthJwtClaims(
    val userId: String?,
    val email: String?,
    val displayName: String?,
    val avatarUrl: String?
)

data class DeviceGoogleAccount(
    val email: String,
    val displayName: String,
    val avatarUrl: String? = null
)

sealed class OAuthLaunchCheck {
    data object Ready : OAuthLaunchCheck()
    data class BlockedLegacyRedirect(val blockedHost: String) : OAuthLaunchCheck()
}

object GoogleAuthManager {
    private const val TAG = "GoogleAuthManager"
    const val OAUTH_REDIRECT_SCHEME = "vibechat"
    const val OAUTH_REDIRECT_HOST = "auth-callback"
    const val OAUTH_REDIRECT_URI = "$OAUTH_REDIRECT_SCHEME://$OAUTH_REDIRECT_HOST"
    private const val PREFS_NAME = "vibechat_device_google_accounts"
    private const val KEY_ACCOUNTS_SET = "saved_google_accounts"
    private val LEGACY_BLOCKED_HOSTS = listOf("replit.dev", "replit.app", "replit.co")

    private val redirectCheckClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val EMAIL_AUTHENTICATOR_KEYWORDS = listOf(
        "mail", "imap", "pop", "smtp", "exchange", "outlook",
        "yahoo", "proton", "zoho", "icloud", "gmx", "yandex", "fastmail"
    )

    private fun deriveDisplayNameFromEmail(email: String): String {
        return email.substringBefore("@")
            .replace(".", " ")
            .replace("_", " ")
            .replace("-", " ")
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            .ifBlank { email }
    }

    /**
     * Remembers a real Google/email account discovered or authenticated on this device
     * so it remains visible inside the VibeChat Google account selection screen across sessions.
     */
    fun rememberDeviceGoogleAccount(
        context: Context,
        email: String,
        displayName: String? = null,
        avatarUrl: String? = null
    ) {
        val cleanEmail = email.trim().lowercase()
        if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) return
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = prefs.getStringSet(KEY_ACCOUNTS_SET, emptySet())?.toMutableSet() ?: mutableSetOf()
            val previousEntry = existing.firstOrNull {
                it.substringBefore("|").equals(cleanEmail, ignoreCase = true)
            }
            val previousParts = previousEntry?.split("|", limit = 3).orEmpty()
            val previousName = previousParts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            val previousAvatar = previousParts.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }

            val cleanName = displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: previousName
                ?: deriveDisplayNameFromEmail(cleanEmail)
            val cleanAvatar = avatarUrl?.trim()?.takeIf { it.isNotBlank() } ?: previousAvatar

            existing.removeAll { it.substringBefore("|").equals(cleanEmail, ignoreCase = true) }
            val serialized = if (cleanAvatar != null) {
                "$cleanEmail|$cleanName|$cleanAvatar"
            } else {
                "$cleanEmail|$cleanName"
            }
            existing.add(serialized)
            prefs.edit().putStringSet(KEY_ACCOUNTS_SET, existing).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist chosen Google account: ${e.message}")
        }
    }

    /**
     * Returns all email accounts discovered on this device as DeviceGoogleAccount records:
     * merges live AccountManager accounts with previously authenticated Google accounts (never hardcoded).
     */
    fun getVisibleDeviceGoogleAccounts(context: Context): List<DeviceGoogleAccount> {
        val accountsByEmail = linkedMapOf<String, DeviceGoogleAccount>()
        try {
            val am = AccountManager.get(context)
            val allAccounts = buildList {
                addAll(am.accounts)
                addAll(am.getAccountsByType("com.google"))
            }
            for (acc in allAccounts) {
                val candidate = acc.name.trim().lowercase()
                if (Patterns.EMAIL_ADDRESS.matcher(candidate).matches() && !accountsByEmail.containsKey(candidate)) {
                    accountsByEmail[candidate] = DeviceGoogleAccount(
                        email = candidate,
                        displayName = deriveDisplayNameFromEmail(candidate),
                        avatarUrl = null
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read device accounts: ${e.message}")
        }
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val saved = prefs.getStringSet(KEY_ACCOUNTS_SET, emptySet()).orEmpty()
            for (entry in saved) {
                val parts = entry.split("|", limit = 3)
                val email = parts.getOrNull(0)?.trim()?.lowercase().orEmpty()
                val name = parts.getOrNull(1)?.trim().orEmpty()
                val avatar = parts.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
                if (Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                    val existing = accountsByEmail[email]
                    val resolvedName = name.ifBlank { existing?.displayName ?: deriveDisplayNameFromEmail(email) }
                    accountsByEmail[email] = DeviceGoogleAccount(
                        email = email,
                        displayName = resolvedName,
                        avatarUrl = avatar ?: existing?.avatarUrl
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read saved device accounts: ${e.message}")
        }
        return accountsByEmail.values.toList()
    }

    /**
     * Returns all email accounts discovered on this device as (email, displayName) pairs:
     * merges live AccountManager accounts with previously selected device accounts (never hardcoded).
     */
    fun getVisibleDeviceAccountEntries(context: Context): List<Pair<String, String>> {
        return getVisibleDeviceGoogleAccounts(context).map { it.email to it.displayName }
    }

    /**
     * Collects all account types registered on this device that correspond to Google or email accounts
     * (Gmail, Google Workspace, Outlook, Exchange, IMAP/POP3, Yahoo, etc.).
     */
    fun getEmailAccountTypes(context: Context): Array<String> {
        val types = linkedSetOf("com.google")
        try {
            val am = AccountManager.get(context)
            am.authenticatorTypes.forEach { desc ->
                val type = desc.type
                val lower = type.lowercase()
                val isEmailAuth = lower == "com.google" ||
                    lower.startsWith("com.google.android.gm.") ||
                    lower == "com.android.email" ||
                    lower == "com.android.exchange" ||
                    lower.startsWith("com.microsoft.office.outlook") ||
                    lower.startsWith("com.microsoft.exchange") ||
                    lower.startsWith("com.yahoo.") ||
                    (!lower.contains("voicemail") && EMAIL_AUTHENTICATOR_KEYWORDS.any { lower.contains(it) })
                if (isEmailAuth) {
                    types.add(type)
                }
            }
            // Also include the account type of any visible account whose name is an email address
            am.accounts.forEach { acc ->
                if (Patterns.EMAIL_ADDRESS.matcher(acc.name.trim()).matches()) {
                    types.add(acc.type)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to inspect authenticator types: ${e.message}")
        }
        return types.toTypedArray()
    }

    /**
     * Returns all email addresses currently visible to the app from the device's AccountManager
     * and previously selected device accounts.
     */
    fun getVisibleDeviceEmailAccounts(context: Context): List<String> {
        return getVisibleDeviceAccountEntries(context).map { it.first }
    }

    fun createAccountChooserIntent(context: Context? = null): Intent {
        val allowableTypes = if (context != null) getEmailAccountTypes(context) else arrayOf("com.google")
        val prompt = "Choose an account to continue to VibeChat"
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AccountManager.newChooseAccountIntent(
                null,
                null,
                allowableTypes,
                prompt,
                null,
                null,
                null
            )
        } else {
            @Suppress("DEPRECATION")
            AccountManager.newChooseAccountIntent(
                null,
                null,
                allowableTypes,
                true,
                prompt,
                null,
                null,
                null
            )
        }
        intent.putExtra("alwaysPromptForAccount", true)
        return intent
    }

    /**
     * Builds the Google Play Services account-chip styled Google account chooser Intent
     * (shows circular profile photos, full names, and Gmail/Workspace addresses on the device,
     * rather than the bare AOSP radio-button list). Falls back to system chooser if GMS is absent.
     */
    fun createGoogleAccountPickerIntent(context: Context): Intent {
        try {
            val gmsStatus = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
            if (gmsStatus == ConnectionResult.SUCCESS) {
                val options = AccountPicker.AccountChooserOptions.Builder()
                    .setAllowableAccountsTypes(listOf("com.google"))
                    .setAlwaysShowAccountPicker(true)
                    .setTitleOverrideText("to continue to VibeChat")
                    .build()
                val gmsIntent = AccountPicker.newChooseAccountIntent(options)
                if (gmsIntent.resolveActivity(context.packageManager) != null) {
                    return gmsIntent
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "GMS AccountPicker unavailable, falling back to system chooser: ${e.message}")
        }
        return createAccountChooserIntent(context)
    }

    /**
     * Detects stale legacy Replit preview hosts inside an OAuth redirect URL so the app
     * never silently traps the user on a stopped Replit error page.
     */
    fun findBlockedLegacyHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val lower = url.lowercase()
        return LEGACY_BLOCKED_HOSTS.firstOrNull { lower.contains(it) }
    }

    /**
     * Builds the official Supabase Google OAuth 2.0 authorization URI with prompt=select_account
     * and optional login_hint for a chosen device account.
     */
    fun buildGoogleOAuthUri(loginHint: String? = null): Uri {
        val baseUrl = SupabaseClientManager.getProjectBaseUrl()
            .ifBlank { BuildConfig.SUPABASE_URL }
            .trimEnd('/')
        val builder = Uri.parse("$baseUrl/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", OAUTH_REDIRECT_URI)
            .appendQueryParameter("prompt", "select_account")
        val cleanHint = loginHint?.trim()?.takeIf { it.isNotBlank() }
        if (cleanHint != null) {
            builder.appendQueryParameter("login_hint", cleanHint)
        }
        return builder.build()
    }

    /**
     * Performs a quick non-following pre-flight check on Supabase's /auth/v1/authorize endpoint.
     * Catches server-side redirects pointing to stopped legacy Replit preview links before opening Chrome.
     */
    suspend fun checkOAuthRedirectHealth(loginHint: String? = null): OAuthLaunchCheck = withContext(Dispatchers.IO) {
        try {
            val oauthUrl = buildGoogleOAuthUri(loginHint).toString()
            val request = Request.Builder()
                .url(oauthUrl)
                .get()
                .build()
            redirectCheckClient.newCall(request).execute().use { response ->
                val location = response.header("Location").orEmpty()
                val blocked = findBlockedLegacyHost(location)
                if (blocked != null) {
                    return@withContext OAuthLaunchCheck.BlockedLegacyRedirect(blocked)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "OAuth pre-flight skipped: ${e.message}")
        }
        OAuthLaunchCheck.Ready
    }

    /**
     * Launches Google OAuth 2.0 in a Chrome Custom Tab ("Sign in - Google Accounts" / "Choose an account")
     * with prompt=select_account so all signed-in Google accounts appear cleanly with avatars and names.
     */
    fun launchGoogleOAuthWeb(context: Context, loginHint: String? = null) {
        val oauthUri = buildGoogleOAuthUri(loginHint)
        Log.i(TAG, "Launching Google OAuth Custom Tab: $oauthUri")
        val customTabsExtras = Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
        }
        val intent = Intent(Intent.ACTION_VIEW, oauthUri).apply {
            putExtras(customTabsExtras)
            putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
            putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", 0xFFFFFFFF.toInt())
            putExtra("android.support.customtabs.extra.SHARE_MENU_ITEM", false)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    }

    private fun parseFormEncodedParams(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        raw.split("&").forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            try {
                val decodedKey = URLDecoder.decode(key, "UTF-8")
                val decodedValue = URLDecoder.decode(value, "UTF-8")
                if (decodedKey.isNotBlank()) {
                    map[decodedKey] = decodedValue
                }
            } catch (_: Exception) {
                if (key.isNotBlank()) map[key] = value
            }
        }
        return map
    }

    fun parseOAuthCallbackUri(uri: Uri?): OAuthCallbackResult? {
        if (uri == null) return null
        if (!uri.scheme.equals(OAUTH_REDIRECT_SCHEME, ignoreCase = true) ||
            !uri.host.equals(OAUTH_REDIRECT_HOST, ignoreCase = true)
        ) {
            return null
        }
        val params = linkedMapOf<String, String>()
        params.putAll(parseFormEncodedParams(uri.encodedQuery))
        params.putAll(parseFormEncodedParams(uri.encodedFragment))

        val errorDescription = params["error_description"]?.takeIf { it.isNotBlank() }
        val error = params["error"]?.takeIf { it.isNotBlank() }
        if (errorDescription != null || error != null) {
            return OAuthCallbackResult.Error(errorDescription ?: error ?: "Google sign-in failed")
        }

        val accessToken = params["access_token"]?.takeIf { it.isNotBlank() }
        val refreshToken = params["refresh_token"]?.takeIf { it.isNotBlank() }
        if (accessToken != null) {
            return OAuthCallbackResult.Tokens(
                accessToken = accessToken,
                refreshToken = refreshToken
            )
        }
        return OAuthCallbackResult.Error("Google sign-in did not return a session token. Please try again.")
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

    private fun hasValidWebClientId(clientId: String): Boolean {
        if (!clientId.endsWith(".apps.googleusercontent.com")) return false
        val prefix = clientId.substringBefore("-")
        return prefix.isNotEmpty() && prefix.all { it.isDigit() }
    }

    fun resolveWebClientId(context: Context): String {
        val fromRes = try {
            val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resId != 0) context.getString(resId).trim() else ""
        } catch (_: Exception) {
            ""
        }
        return if (hasValidWebClientId(fromRes)) fromRes else ""
    }

    fun launchGoogleSignIn(
        context: Context,
        scope: CoroutineScope,
        onFallbackToChooser: () -> Unit = { launchGoogleOAuthWeb(context) },
        onResult: (GoogleSignInResult) -> Unit
    ) {
        val activity = context as? Activity
        if (activity == null) {
            onFallbackToChooser()
            return
        }

        val serverClientId = resolveWebClientId(context)

        if (!hasValidWebClientId(serverClientId)) {
            Log.i(TAG, "Valid Google Web Client ID not configured, opening VibeChat Google Account Chooser")
            scope.launch(Dispatchers.Main) {
                onFallbackToChooser()
            }
            return
        }

        val credentialManager = CredentialManager.create(context)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = serverClientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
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

                    onResult(
                        GoogleSignInResult.Success(
                            idToken = token,
                            email = email,
                            displayName = displayName,
                            avatarUrl = avatarUrl
                        )
                    )
                } else {
                    withContext(Dispatchers.Main) {
                        onFallbackToChooser()
                    }
                }
            } catch (e: GetCredentialCancellationException) {
                Log.i(TAG, "Google Sign-In was cancelled by user: ${e.message}")
                onResult(GoogleSignInResult.Cancelled)
            } catch (e: NoCredentialException) {
                withContext(Dispatchers.Main) {
                    onFallbackToChooser()
                }
            } catch (e: Exception) {
                Log.w(TAG, "CredentialManager exception, launching Google Chooser: ${e.message}")
                withContext(Dispatchers.Main) {
                    onFallbackToChooser()
                }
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
