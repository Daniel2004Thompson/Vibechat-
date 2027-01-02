package com.example.data.repository

import com.example.data.local.ConversationEntity
import com.example.data.local.LatestMessageStatus
import com.example.data.local.MessageEntity
import com.example.data.local.SeedDataFactory
import com.example.data.local.StatusStoryEntity
import com.example.data.local.UserProfileEntity
import com.example.data.local.VibeChatDao
import com.example.data.remote.SupabaseAuthRegistry
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseConversationDto
import com.example.data.remote.SupabaseIdTokenSignInRequest
import com.example.data.remote.SupabaseMessageDto
import com.example.data.remote.SupabaseOtpRequest
import com.example.data.remote.SupabasePasswordSignInRequest
import com.example.data.remote.SupabaseProfileDto
import com.example.data.remote.SupabaseRecoverRequest
import com.example.data.remote.SupabaseSignUpRequest
import com.example.data.remote.SupabaseStatusDto
import com.example.data.remote.SupabaseUserDto
import com.example.data.remote.SupabaseUserTableDto
import com.example.data.remote.SupabaseVerifyOtpRequest
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class AuthResultData(
    val userId: String,
    val email: String,
    val displayName: String,
    val username: String,
    val bio: String,
    val avatarColor: String,
    val accessToken: String?,
    val refreshToken: String? = null,
    val isCloudAuthenticated: Boolean,
    val statusMessage: String,
    val avatarUri: String? = null
)

class VibeChatRepository(
    private val dao: VibeChatDao
) {
    private val latestSelfLastReadByRoom = ConcurrentHashMap<String, Long>()
    val conversationsFlow: Flow<List<ConversationEntity>> = dao.observeConversations()
    val allProfilesFlow: Flow<List<UserProfileEntity>> = dao.observeAllProfiles()
    val contactsFlow: Flow<List<UserProfileEntity>> = allProfilesFlow.map { list ->
        list.filter { it.isSavedContact }
    }
    val starredMessagesFlow: Flow<List<MessageEntity>> = dao.observeStarredMessages()

    val latestMessageStatusesFlow: Flow<Map<String, LatestMessageStatus>> =
        dao.observeLatestMessageStatuses().map { rows ->
            val result = mutableMapOf<String, LatestMessageStatus>()
            rows.forEach { row ->
                val prev = result[row.conversationId]
                if (
                    prev == null ||
                    row.createdAtMillis > prev.createdAtMillis ||
                    (row.createdAtMillis == prev.createdAtMillis &&
                        deliveryStatusRank(row.deliveryStatus) > deliveryStatusRank(prev.deliveryStatus))
                ) {
                    result[row.conversationId] = row
                }
            }
            result
        }

    private fun deliveryStatusRank(status: String?): Int = when (status?.uppercase()) {
        "READ" -> 2
        "DELIVERED" -> 1
        else -> 0
    }

    private fun mergeDeliveryStatus(existing: String?, incoming: String?): String {
        val existingNorm = existing?.uppercase().takeIf { it == "READ" || it == "DELIVERED" || it == "SENT" } ?: "SENT"
        val incomingNorm = incoming?.uppercase().takeIf { it == "READ" || it == "DELIVERED" || it == "SENT" } ?: "SENT"
        return if (deliveryStatusRank(existingNorm) >= deliveryStatusRank(incomingNorm)) existingNorm else incomingNorm
    }

    fun observeContacts(currentUserId: String): Flow<List<UserProfileEntity>> =
        dao.observeContacts(currentUserId)

    fun observeMessages(conversationId: String): Flow<List<MessageEntity>> =
        dao.observeMessagesForConversation(conversationId)

    fun observeConversation(conversationId: String): Flow<ConversationEntity?> =
        dao.observeConversationById(conversationId)

    fun observeActiveStatuses(): Flow<List<StatusStoryEntity>> =
        dao.observeActiveStatusStories(System.currentTimeMillis())

    suspend fun ensureSeededForUser(
        userId: String,
        email: String,
        displayName: String,
        username: String,
        bio: String,
        avatarColor: String
    ) = withContext(Dispatchers.IO) {
        val currentProfile = UserProfileEntity(
            id = userId,
            email = email,
            username = username,
            displayName = displayName,
            bio = bio,
            avatarColor = avatarColor,
            statusText = "Available",
            isOnline = true
        )
        dao.upsertProfile(currentProfile)

        // Ensure all legacy mock conversations, mock messages, mock profiles, and unadded statuses are purged
        purgeAllMockData(userId, email)

        // Persistent Cloud & Account Restore:
        // When app storage is cleared on device, restore all other verified Supabase
        // Authentication contacts and conversation threads so the user never encounters an empty reset.
        val otherUsers = SupabaseAuthRegistry.getOtherRegisteredContacts(userId, email)
        dao.upsertProfiles(otherUsers)

        // Migrate any legacy non-canonical conversation IDs
        migrateLegacyDirectConversations()

        // Ensure restored canonical conversations and messages are seeded
        val restoredConvs = SupabaseAuthRegistry.buildRestoredConversations(userId, email, displayName)
        restoredConvs.forEach { conv ->
            val existing = dao.getConversationById(conv.id)
            if (existing == null) {
                dao.upsertConversation(conv)
                pushConversationToSupabase(conv)
            }
        }

        val restoredMsgs = SupabaseAuthRegistry.buildRestoredMessages(userId, email, displayName)
        restoredMsgs.forEach { msg ->
            val existing = dao.getMessageById(msg.id)
            if (existing == null) {
                dao.upsertMessage(msg)
            }
        }

        val restoredStatuses = SupabaseAuthRegistry.buildRestoredStatuses(userId, email)
        restoredStatuses.forEach { story ->
            val existing = dao.getStatusById(story.id)
            if (existing == null) {
                dao.upsertStatusStory(story)
            }
        }

        // Push current and known profiles to Supabase so backend tables stay populated
        pushProfileToSupabase(currentProfile)
        otherUsers.forEach { other ->
            pushProfileToSupabase(other)
        }
    }


    suspend fun purgeAllMockData(currentUserId: String = "", currentUserEmail: String = "") = withContext(Dispatchers.IO) {
        dao.deleteLegacyMockConversations()
        dao.deleteLegacyMockMessages()
        dao.deleteLegacyMockProfiles()
        dao.deleteLegacyMockStatuses()

        // Clean up any status stories of users who are NOT saved contacts and NOT current user
        val allStories = dao.getAllStatusStoriesOnce()
        val allProfiles = dao.getAllProfilesOnce()
        val savedProfiles = allProfiles.filter { it.isSavedContact }
        val savedIds = savedProfiles.map { it.id }.toSet()
        val savedEmails = savedProfiles.map { it.email.lowercase() }.filter { it.isNotBlank() }.toSet()
        val savedHandles = savedProfiles.map { it.username.lowercase().removePrefix("@") }.filter { it.isNotBlank() }.toSet()

        allStories.forEach { story ->
            val isMine = (currentUserId.isNotBlank() && story.userId == currentUserId) ||
                story.userId == "user_me" ||
                (currentUserEmail.isNotBlank() && (story.userId.equals(currentUserEmail, ignoreCase = true) || story.userHandle.equals(currentUserEmail, ignoreCase = true)))
            val storyHandle = story.userHandle.lowercase().removePrefix("@")
            val isSaved = savedIds.contains(story.userId) ||
                savedEmails.contains(story.userId.lowercase()) ||
                savedHandles.contains(storyHandle)
            if (!isMine && !isSaved) {
                dao.deleteStatusById(story.id)
            }
        }
    }

    // --- Auth + Email/Username Resolution ---

    private suspend fun resolveEmailAndProfile(identifier: String): Pair<String, UserProfileEntity?> {
        val raw = identifier.trim()
        val cleanHandle = raw.removePrefix("@").trim().lowercase()
        val localMatch = dao.getProfileByEmailOrUsername(raw.lowercase(), cleanHandle)
        if (localMatch != null && localMatch.email.isNotBlank()) {
            return localMatch.email.lowercase() to localMatch
        }
        // If user entered a username (no '@' or starts with '@'), try resolving from cloud users table
        val looksLikeEmail = raw.contains("@") && !raw.startsWith("@") && raw.substringAfter("@").contains(".")
        if (!looksLikeEmail) {
            val api = SupabaseClientManager.api
            if (api != null) {
                try {
                    val resp = api.getUserTableByUsername("eq.$cleanHandle")
                    val dto = resp.body()?.firstOrNull()
                    if (dto != null && dto.email.isNotBlank()) {
                        return dto.email.lowercase() to UserProfileEntity(
                            id = dto.id,
                            email = dto.email,
                            username = dto.username.orEmpty(),
                            displayName = dto.fullName?.ifBlank { dto.username.orEmpty() } ?: dto.username.orEmpty(),
                            bio = dto.bio.orEmpty(),
                            avatarUri = dto.avatarUrl
                        )
                    }
                } catch (_: Exception) {
                }
            }
            return "$cleanHandle@vibechat.io" to localMatch
        }
        return raw.lowercase() to localMatch
    }

    suspend fun signInWithPassword(
        email: String,
        password: String
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        val (cleanEmail, matchedProfile) = resolveEmailAndProfile(email)
        val inputHandle = email.trim().removePrefix("@").substringBefore("@").replace(" ", "_")
        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            val response = api.signInWithPassword(
                request = SupabasePasswordSignInRequest(email = cleanEmail, password = password)
            )
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                val uid = body.user?.id ?: body.id ?: "user_${UUID.randomUUID().toString().take(8)}"
                val meta = body.user?.userMetadata.orEmpty()
                val displayName = (meta["display_name"] as? String)
                    ?: matchedProfile?.displayName
                    ?: cleanEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
                val username = (meta["username"] as? String)
                    ?: matchedProfile?.username
                    ?: inputHandle.ifBlank { cleanEmail.substringBefore("@").replace(".", "_") }
                val avatarColor = (meta["avatar_color"] as? String) ?: matchedProfile?.avatarColor ?: "#0066E6"
                val avatarUrl = ((meta["avatar_url"] as? String) ?: (meta["picture"] as? String) ?: matchedProfile?.avatarUri)
                    ?.takeIf { it.isNotBlank() && it != "null" }
                val bio = (meta["bio"] as? String) ?: matchedProfile?.bio ?: "Hey there! I'm vibing on VibeChat ✨"

                SupabaseClientManager.currentAccessToken = body.accessToken
                clearCachedChatsForSignOut()
                ensureSeededForUser(uid, cleanEmail, displayName, username, bio, avatarColor)
                pushProfileToSupabase(
                    UserProfileEntity(
                        id = uid,
                        email = cleanEmail,
                        username = username,
                        displayName = displayName,
                        bio = bio,
                        avatarColor = avatarColor,
                        avatarUri = avatarUrl
                    )
                )

                return@withContext Result.success(
                    AuthResultData(
                        userId = uid,
                        email = cleanEmail,
                        displayName = displayName,
                        username = username,
                        bio = bio,
                        avatarColor = avatarColor,
                        accessToken = body.accessToken,
                        refreshToken = body.refreshToken,
                        isCloudAuthenticated = true,
                        statusMessage = "Signed in successfully",
                        avatarUri = avatarUrl
                    )
                )
            } else {
                val err = SupabaseClientManager.parseSupabaseErrorMessage(
                    response.errorBody()?.string(),
                    "Invalid email or password"
                )
                return@withContext Result.failure(Exception(err))
            }
        } catch (e: Exception) {
            return@withContext Result.failure(Exception(e.localizedMessage ?: "Failed to sign in. Please check your connection."))
        }
    }

    /**
     * Validates the user's email/username and password against Supabase Auth first.
     * Does NOT store session tokens or sign the user in until the emailed OTP is verified.
     * On invalid credentials, returns failure immediately so no verification screen or email is triggered.
     */
    suspend fun verifyPasswordAndSendSignInOtp(
        identifier: String,
        password: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val (cleanEmail, matchedProfile) = resolveEmailAndProfile(identifier)
        val inputHandle = identifier.trim().removePrefix("@").substringBefore("@").replace(" ", "_")
        val api = SupabaseClientManager.api
            ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            val response = api.signInWithPassword(
                request = SupabasePasswordSignInRequest(email = cleanEmail, password = password)
            )
            if (!response.isSuccessful || response.body() == null) {
                val err = SupabaseClientManager.parseSupabaseErrorMessage(
                    response.errorBody()?.string(),
                    "Invalid email or password"
                )
                return@withContext Result.failure(Exception(err))
            }

            val body = response.body()!!
            val verifiedEmail = body.user?.email?.takeIf { it.isNotBlank() }?.lowercase()
                ?: body.email?.takeIf { it.isNotBlank() }?.lowercase()
                ?: cleanEmail
            val meta = body.user?.userMetadata.orEmpty()
            val displayName = (meta["display_name"] as? String)
                ?: matchedProfile?.displayName
                ?: verifiedEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
            val username = (meta["username"] as? String)
                ?: matchedProfile?.username
                ?: inputHandle.ifBlank { verifiedEmail.substringBefore("@").replace(".", "_") }

            val otpResult = sendEmailOtpCode(
                email = verifiedEmail,
                displayName = displayName,
                username = username
            )
            return@withContext otpResult.map { verifiedEmail }
        } catch (e: Exception) {
            return@withContext Result.failure(Exception(e.localizedMessage ?: "Failed to verify credentials. Please check your connection."))
        }
    }

    suspend fun signUpAndSendVerificationCode(
        email: String,
        password: String,
        displayName: String,
        username: String,
        bio: String,
        avatarColor: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val cleanUsername = username.trim().removePrefix("@").ifBlank {
            cleanEmail.substringBefore("@")
        }
        val cleanName = displayName.trim().ifBlank { cleanUsername }
        val cleanBio = bio.trim().ifBlank { "Hey there! I'm vibing on VibeChat ✨" }

        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            val response = api.signUp(
                SupabaseSignUpRequest(
                    email = cleanEmail,
                    password = password,
                    data = mapOf(
                        "display_name" to cleanName,
                        "username" to cleanUsername,
                        "bio" to cleanBio,
                        "avatar_color" to avatarColor
                    )
                )
            )
            if (response.isSuccessful) {
                return@withContext Result.success("Confirm email verification code sent to $cleanEmail! Please check your email inbox.")
            }
            val errorBody = response.errorBody()?.string()
            val errorMessage = SupabaseClientManager.parseSupabaseErrorMessage(errorBody, "Failed to create account")
            Result.failure(Exception(errorMessage))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Network error during account registration"))
        }
    }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String,
        username: String,
        bio: String,
        avatarColor: String
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val cleanUsername = username.trim().removePrefix("@").ifBlank {
            cleanEmail.substringBefore("@")
        }
        val cleanName = displayName.trim().ifBlank { cleanUsername }
        val cleanBio = bio.trim().ifBlank { "Hey there! I'm vibing on VibeChat ✨" }

        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            val response = api.signUp(
                SupabaseSignUpRequest(
                    email = cleanEmail,
                    password = password,
                    data = mapOf(
                        "display_name" to cleanName,
                        "username" to cleanUsername,
                        "bio" to cleanBio,
                        "avatar_color" to avatarColor
                    )
                )
            )
            if (response.isSuccessful) {
                val body = response.body()
                val uid = body?.user?.id ?: body?.id ?: "user_${UUID.randomUUID().toString().take(8)}"
                SupabaseClientManager.currentAccessToken = body?.accessToken
                clearCachedChatsForSignOut()
                ensureSeededForUser(uid, cleanEmail, cleanName, cleanUsername, cleanBio, avatarColor)
                pushProfileToSupabase(
                    UserProfileEntity(
                        id = uid,
                        email = cleanEmail,
                        username = cleanUsername,
                        displayName = cleanName,
                        bio = cleanBio,
                        avatarColor = avatarColor
                    )
                )
                return@withContext Result.success(
                    AuthResultData(
                        userId = uid,
                        email = cleanEmail,
                        displayName = cleanName,
                        username = cleanUsername,
                        bio = cleanBio,
                        avatarColor = avatarColor,
                        accessToken = body?.accessToken,
                        refreshToken = body?.refreshToken,
                        isCloudAuthenticated = true,
                        statusMessage = "Account created on Cloud Service"
                    )
                )
            } else {
                val err = SupabaseClientManager.parseSupabaseErrorMessage(response.errorBody()?.string(), "Failed to sign up")
                return@withContext Result.failure(Exception(err))
            }
        } catch (e: Exception) {
            return@withContext Result.failure(Exception(e.localizedMessage ?: "Failed to sign up. Please check your connection."))
        }
    }

    suspend fun sendEmailOtpCode(
        email: String,
        displayName: String = "",
        username: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val (cleanEmail, matchedProfile) = resolveEmailAndProfile(email)
        val resolvedUsername = username.ifBlank { matchedProfile?.username ?: email.trim().removePrefix("@").substringBefore("@") }
        val resolvedDisplayName = displayName.ifBlank { matchedProfile?.displayName ?: resolvedUsername }
        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            // First attempt to send sign in OTP for registered account
            val response = api.sendEmailOtp(
                SupabaseOtpRequest(
                    email = cleanEmail,
                    createUser = false,
                    data = mapOf(
                        "display_name" to resolvedDisplayName,
                        "username" to resolvedUsername
                    )
                )
            )
            if (response.isSuccessful) {
                return@withContext Result.success("Sign in verification code sent to $cleanEmail! Please check your email.")
            }

            val errorBody = response.errorBody()?.string()
            val errorMessage = SupabaseClientManager.parseSupabaseErrorMessage(errorBody, "Failed to send sign in code")

            // If user is not yet created in Supabase Auth, attempt with createUser = true
            if (errorMessage.contains("User not found", ignoreCase = true) || errorMessage.contains("signups not allowed", ignoreCase = true)) {
                val createResponse = api.sendEmailOtp(
                    SupabaseOtpRequest(
                        email = cleanEmail,
                        createUser = true,
                        data = mapOf(
                            "display_name" to resolvedDisplayName,
                            "username" to resolvedUsername
                        )
                    )
                )
                if (createResponse.isSuccessful) {
                    return@withContext Result.success("Verification code sent to $cleanEmail! Please check your email.")
                }
                val createErr = SupabaseClientManager.parseSupabaseErrorMessage(createResponse.errorBody()?.string(), errorMessage)
                return@withContext Result.failure(Exception(createErr))
            }

            Result.failure(Exception(errorMessage))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to send verification code. Please check your connection."))
        }
    }

    /**
     * Sends password recovery OTP via Supabase POST auth/v1/recover.
     * Supabase delivers a Password Reset email (not a signup confirmation).
     */
    suspend fun sendPasswordResetOtp(email: String): Result<String> = withContext(Dispatchers.IO) {
        val (cleanEmail, _) = resolveEmailAndProfile(email)
        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            val response = api.recoverPassword(SupabaseRecoverRequest(email = cleanEmail))
            if (response.isSuccessful) {
                return@withContext Result.success("Password reset code sent to $cleanEmail! Please check your email inbox.")
            }
            val errorBody = response.errorBody()?.string()
            val errorMessage = SupabaseClientManager.parseSupabaseErrorMessage(
                errorBody,
                "Failed to send password reset code. Please ensure your email is correct."
            )
            Result.failure(Exception(errorMessage))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to send password reset code. Please check your connection."))
        }
    }

    /**
     * Verifies the password recovery OTP code with Supabase (type = "recovery")
     * and optionally updates the user's password.
     */
    suspend fun verifyPasswordReset(
        email: String,
        otpToken: String,
        newPassword: String
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        val (cleanEmail, matchedProfile) = resolveEmailAndProfile(email)
        val cleanToken = otpToken.trim()
        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            val response = api.verifyEmailOtp(
                SupabaseVerifyOtpRequest(
                    email = cleanEmail,
                    token = cleanToken,
                    type = "recovery"
                )
            )

            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                val token = body.accessToken
                if (!token.isNullOrBlank() && newPassword.isNotBlank()) {
                    try {
                        api.updateUser("Bearer $token", mapOf("password" to newPassword.trim()))
                    } catch (_: Exception) {}
                }

                val uid = body.user?.id ?: body.id ?: "user_${UUID.randomUUID().toString().take(8)}"
                val resolvedName = (body.user?.userMetadata?.get("display_name") as? String)
                    ?: matchedProfile?.displayName
                    ?: cleanEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
                val resolvedHandle = (body.user?.userMetadata?.get("username") as? String)
                    ?: matchedProfile?.username
                    ?: cleanEmail.substringBefore("@")

                SupabaseClientManager.currentAccessToken = token
                clearCachedChatsForSignOut()
                ensureSeededForUser(uid, cleanEmail, resolvedName, resolvedHandle, "Hey there! I'm vibing on VibeChat ✨", "#10B981")

                return@withContext Result.success(
                    AuthResultData(
                        userId = uid,
                        email = cleanEmail,
                        displayName = resolvedName,
                        username = resolvedHandle,
                        bio = "Hey there! I'm vibing on VibeChat ✨",
                        avatarColor = "#10B981",
                        accessToken = token,
                        refreshToken = body.refreshToken,
                        isCloudAuthenticated = true,
                        statusMessage = "Password reset successfully! Welcome back to VibeChat."
                    )
                )
            }

            val errorBody = response.errorBody()?.string()
            val errorMessage = SupabaseClientManager.parseSupabaseErrorMessage(
                errorBody,
                "Invalid or expired recovery code. Please check the code in your email."
            )
            Result.failure(Exception(errorMessage))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to verify password reset code."))
        }
    }

    suspend fun verifyEmailOtpCode(
        email: String,
        otpToken: String,
        displayName: String = "",
        username: String = "",
        avatarColor: String = "#10B981"
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        val (cleanEmail, matchedProfile) = resolveEmailAndProfile(email)
        val cleanToken = otpToken.trim()
        val cleanUsernameInput = username.trim().removePrefix("@").replace("\\s+".toRegex(), "_")
            .ifBlank { matchedProfile?.username ?: "" }
        val api = SupabaseClientManager.api ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            // First try verifying as sign in OTP ("email")
            var response = api.verifyEmailOtp(
                SupabaseVerifyOtpRequest(
                    email = cleanEmail,
                    token = cleanToken,
                    type = "email"
                )
            )

            // If not successful, try verifying as signup confirmation code ("signup")
            if (!response.isSuccessful || response.body() == null) {
                val signupResponse = api.verifyEmailOtp(
                    SupabaseVerifyOtpRequest(
                        email = cleanEmail,
                        token = cleanToken,
                        type = "signup"
                    )
                )
                if (signupResponse.isSuccessful && signupResponse.body() != null) {
                    response = signupResponse
                }
            }

            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                val uid = body.user?.id ?: body.id ?: "user_${UUID.randomUUID().toString().take(8)}"
                val resolvedName = displayName.ifBlank {
                    (body.user?.userMetadata?.get("display_name") as? String)
                        ?: cleanEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
                }
                val resolvedHandle = cleanUsernameInput.ifBlank {
                    (body.user?.userMetadata?.get("username") as? String)
                        ?: cleanEmail.substringBefore("@")
                }
                SupabaseClientManager.currentAccessToken = body.accessToken
                clearCachedChatsForSignOut()
                ensureSeededForUser(uid, cleanEmail, resolvedName, resolvedHandle, "Hey there! I'm vibing on VibeChat ✨", avatarColor)
                pushProfileToSupabase(
                    UserProfileEntity(
                        id = uid,
                        email = cleanEmail,
                        username = resolvedHandle,
                        displayName = resolvedName,
                        bio = "Hey there! I'm vibing on VibeChat ✨",
                        avatarColor = avatarColor
                    )
                )
                return@withContext Result.success(
                    AuthResultData(
                        userId = uid,
                        email = cleanEmail,
                        displayName = resolvedName,
                        username = resolvedHandle,
                        bio = "Hey there! I'm vibing on VibeChat ✨",
                        avatarColor = avatarColor,
                        accessToken = body.accessToken,
                        refreshToken = body.refreshToken,
                        isCloudAuthenticated = true,
                        statusMessage = "Verification successful! Welcome to VibeChat"
                    )
                )
            }

            val errorBody = response.errorBody()?.string()
            val errorMessage = SupabaseClientManager.parseSupabaseErrorMessage(
                errorBody,
                "Invalid or expired verification code. Please check the code in your email."
            )
            Result.failure(Exception(errorMessage))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Verification error. Please try again."))
        }
    }

    suspend fun requestEmailChangeOtp(newEmail: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanEmail = newEmail.trim().lowercase()
        if (!cleanEmail.contains("@") || !cleanEmail.substringAfter("@").contains(".")) {
            return@withContext Result.failure(Exception("Please enter a valid new email address"))
        }
        val api = SupabaseClientManager.api
            ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))
        val token = SupabaseClientManager.currentAccessToken
            ?: return@withContext Result.failure(Exception("Please sign in again before changing your email address"))

        try {
            val response = api.updateUser(
                bearerToken = "Bearer $token",
                request = mapOf("email" to cleanEmail)
            )
            if (response.isSuccessful) {
                return@withContext Result.success("Verification code sent to $cleanEmail! Check your inbox to confirm.")
            }
            val err = SupabaseClientManager.parseSupabaseErrorMessage(
                response.errorBody()?.string(),
                "Failed to send email change verification code"
            )
            Result.failure(Exception(err))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Network error while requesting verification code."))
        }
    }

    suspend fun verifyEmailChangeOtp(
        userId: String,
        newEmail: String,
        code: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanEmail = newEmail.trim().lowercase()
        val cleanCode = code.trim()
        if (cleanCode.length < 6) {
            return@withContext Result.failure(Exception("Please enter the 6-digit verification code"))
        }
        val api = SupabaseClientManager.api
            ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            var response = api.verifyEmailOtp(
                SupabaseVerifyOtpRequest(
                    email = cleanEmail,
                    token = cleanCode,
                    type = "email_change"
                )
            )
            if (!response.isSuccessful || response.body() == null) {
                val fallback = api.verifyEmailOtp(
                    SupabaseVerifyOtpRequest(
                        email = cleanEmail,
                        token = cleanCode,
                        type = "email"
                    )
                )
                if (fallback.isSuccessful && fallback.body() != null) {
                    response = fallback
                }
            }
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                if (!body.accessToken.isNullOrBlank()) {
                    SupabaseClientManager.currentAccessToken = body.accessToken
                }
                val existingProfile = dao.getProfileById(userId)
                if (existingProfile != null) {
                    val updated = existingProfile.copy(email = cleanEmail)
                    dao.upsertProfile(updated)
                    pushProfileToSupabase(updated)
                }
                return@withContext Result.success("Email address updated to $cleanEmail!")
            }
            val err = SupabaseClientManager.parseSupabaseErrorMessage(
                response.errorBody()?.string(),
                "Invalid or expired verification code"
            )
            Result.failure(Exception(err))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to verify email change code."))
        }
    }

    suspend fun changeAccountPassword(
        email: String,
        currentPassword: String,
        newPassword: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanNew = newPassword.trim()
        if (cleanNew.length < 6) {
            return@withContext Result.failure(Exception("New password must be at least 6 characters"))
        }
        val api = SupabaseClientManager.api
            ?: return@withContext Result.failure(Exception("Cloud service is not initialized"))

        try {
            // Re-authenticate with current password if supplied to verify identity and refresh access token
            var activeToken = SupabaseClientManager.currentAccessToken
            if (currentPassword.isNotBlank() && email.isNotBlank()) {
                val authResp = api.signInWithPassword(
                    request = SupabasePasswordSignInRequest(email = email.trim().lowercase(), password = currentPassword)
                )
                if (!authResp.isSuccessful || authResp.body()?.accessToken.isNullOrBlank()) {
                    val err = SupabaseClientManager.parseSupabaseErrorMessage(
                        authResp.errorBody()?.string(),
                        "Current password is incorrect"
                    )
                    return@withContext Result.failure(Exception(err))
                }
                activeToken = authResp.body()!!.accessToken
                SupabaseClientManager.currentAccessToken = activeToken
            }

            if (activeToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Please enter your current password or sign in again"))
            }

            val updateResp = api.updateUser(
                bearerToken = "Bearer $activeToken",
                request = mapOf("password" to cleanNew)
            )
            if (updateResp.isSuccessful) {
                return@withContext Result.success("Password updated successfully!")
            }
            val err = SupabaseClientManager.parseSupabaseErrorMessage(
                updateResp.errorBody()?.string(),
                "Failed to update password"
            )
            Result.failure(Exception(err))
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Network error while updating password."))
        }
    }

    suspend fun signInWithGoogle(
        idToken: String,
        rawNonce: String,
        googleEmail: String,
        googleDisplayName: String,
        googleAvatarUri: String? = null
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        val cleanEmail = googleEmail.trim().lowercase()
        val defaultName = googleDisplayName.ifBlank {
            cleanEmail.substringBefore("@")
                .replace(".", " ")
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
        val generatedUsername = cleanEmail.substringBefore("@").replace(".", "_")

        if (idToken.isBlank()) {
            return@withContext Result.failure(Exception("Google did not return an ID token. Please try again."))
        }
        val api = SupabaseClientManager.api
            ?: return@withContext Result.failure(Exception("Cloud service is not initialized."))

        try {
            val response = api.signInWithIdToken(
                request = SupabaseIdTokenSignInRequest(
                    provider = "google",
                    idToken = idToken,
                    nonce = rawNonce.ifBlank { null }
                )
            )
            if (!response.isSuccessful || response.body() == null) {
                val rawErrorBody = runCatching { response.errorBody()?.string().orEmpty() }.getOrDefault("").trim()
                val parsedMsg = SupabaseClientManager.parseSupabaseErrorMessage(
                    rawErrorBody,
                    response.message().ifBlank { "No error message returned" }
                )
                val rawSnippet = rawErrorBody.take(350)
                val details = if (rawSnippet.isNotBlank() && rawSnippet != parsedMsg) {
                    "$parsedMsg | raw: $rawSnippet"
                } else {
                    parsedMsg
                }
                return@withContext Result.failure(
                    Exception("Supabase signInWithIdToken [HTTP ${response.code()}]: $details")
                )
            }

            val auth = response.body()!!
            val accessToken = auth.accessToken?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure(Exception("Supabase signInWithIdToken [EmptyToken]: Response did not include an access_token."))

            val remoteUid = auth.user?.id?.takeIf { it.isNotBlank() }
                ?: auth.id?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure(Exception("Supabase signInWithIdToken [MissingUserId]: Response did not include a user ID."))
            val remoteEmail = auth.user?.email ?: auth.email ?: cleanEmail
            val userMetadata = auth.user?.userMetadata
            val remoteName = (userMetadata?.get("full_name") as? String)
                ?: (userMetadata?.get("name") as? String)
                ?: defaultName
            val remoteAvatar = (userMetadata?.get("avatar_url") as? String) ?: googleAvatarUri

            val resolvedUsername = (userMetadata?.get("username") as? String)
                ?: (if (remoteEmail.equals("danikalthom@gmail.com", ignoreCase = true)) "miebaka" else generatedUsername)
            val resolvedColor = (userMetadata?.get("avatar_color") as? String)
                ?: (if (remoteEmail.equals("danikalthom@gmail.com", ignoreCase = true)) "#00897B" else "#4285F4")

            SupabaseClientManager.currentAccessToken = accessToken

            val entity = UserProfileEntity(
                id = remoteUid,
                email = remoteEmail,
                username = resolvedUsername,
                displayName = remoteName,
                bio = "Connected via Google Sign-In ✨",
                avatarColor = resolvedColor,
                avatarUri = remoteAvatar,
                isOnline = true
            )
            clearCachedChatsForSignOut()
            ensureSeededForUser(
                userId = remoteUid,
                email = remoteEmail,
                displayName = remoteName,
                username = resolvedUsername,
                bio = "Connected via Google Sign-In ✨",
                avatarColor = resolvedColor
            )
            pushProfileToSupabase(entity, remoteAvatar)

            Result.success(
                AuthResultData(
                    userId = remoteUid,
                    email = remoteEmail,
                    displayName = remoteName,
                    username = resolvedUsername,
                    bio = "Connected via Google Sign-In ✨",
                    avatarColor = resolvedColor,
                    accessToken = accessToken,
                    refreshToken = auth.refreshToken,
                    isCloudAuthenticated = true,
                    statusMessage = "Welcome, $remoteName! Signed in with Google.",
                    avatarUri = remoteAvatar
                )
            )
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: e.localizedMessage ?: "No details"
            Result.failure(Exception("Supabase signInWithIdToken [${e.javaClass.simpleName}]: $msg"))
        }
    }

    suspend fun signInWithSupabaseOAuthTokens(
        accessToken: String,
        refreshToken: String?
    ): Result<AuthResultData> = withContext(Dispatchers.IO) {
        SupabaseClientManager.currentAccessToken = accessToken
        val api = SupabaseClientManager.api
        var remoteUser: SupabaseUserDto? = null
        if (api != null) {
            try {
                val resp = api.getCurrentUser("Bearer $accessToken")
                if (resp.isSuccessful) {
                    remoteUser = resp.body()
                }
            } catch (_: Exception) {
            }
        }
        val claims = com.example.util.GoogleAuthManager.extractClaimsFromJwt(accessToken)
        val rawEmail = remoteUser?.email ?: claims?.email
        if (rawEmail.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Could not verify Google account email from OAuth session"))
        }
        val cleanEmail = rawEmail.trim().lowercase()
        val existing = dao.getProfileByEmail(cleanEmail)
        val meta = remoteUser?.userMetadata
        val metaName = (meta?.get("full_name") as? String)
            ?: (meta?.get("name") as? String)
            ?: claims?.displayName
        val defaultName = metaName?.takeIf { it.isNotBlank() }
            ?: existing?.displayName
            ?: cleanEmail.substringBefore("@")
                .replace(".", " ")
                .replace("_", " ")
                .split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { part ->
                    part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }
                .ifBlank { cleanEmail }
        val metaAvatar = (meta?.get("avatar_url") as? String)
            ?: (meta?.get("picture") as? String)
            ?: claims?.avatarUrl
            ?: existing?.avatarUri
        val generatedUsername = cleanEmail.substringBefore("@").replace(".", "_")
        val resolvedUsername = (meta?.get("username") as? String)
            ?: existing?.username
            ?: (if (cleanEmail.equals("danikalthom@gmail.com", ignoreCase = true)) "miebaka" else generatedUsername)
        val resolvedColor = (meta?.get("avatar_color") as? String)
            ?: existing?.avatarColor
            ?: (if (cleanEmail.equals("danikalthom@gmail.com", ignoreCase = true)) "#00897B" else "#4285F4")
        val resolvedBio = existing?.bio ?: "Connected via Google Sign-In ✨"
        val uid = remoteUser?.id?.takeIf { it.isNotBlank() }
            ?: claims?.userId?.takeIf { it.isNotBlank() }
            ?: existing?.id
            ?: ("user_google_" + UUID.randomUUID().toString().take(8))

        val entity = UserProfileEntity(
            id = uid,
            email = cleanEmail,
            username = resolvedUsername,
            displayName = defaultName,
            bio = resolvedBio,
            avatarColor = resolvedColor,
            avatarUri = metaAvatar,
            isOnline = true
        )
        clearCachedChatsForSignOut()
        ensureSeededForUser(
            userId = uid,
            email = cleanEmail,
            displayName = defaultName,
            username = resolvedUsername,
            bio = resolvedBio,
            avatarColor = resolvedColor
        )
        pushProfileToSupabase(entity, metaAvatar)

        Result.success(
            AuthResultData(
                userId = uid,
                email = cleanEmail,
                displayName = defaultName,
                username = resolvedUsername,
                bio = resolvedBio,
                avatarColor = resolvedColor,
                accessToken = accessToken,
                refreshToken = refreshToken,
                isCloudAuthenticated = true,
                statusMessage = "Welcome, $defaultName! Signed in with Google.",
                avatarUri = metaAvatar
            )
        )
    }

    suspend fun refreshSession(refreshToken: String): Result<Pair<String, String?>> = withContext(Dispatchers.IO) {
        if (refreshToken.isNotBlank() && com.example.data.remote.SupabaseSessionManager.currentRefreshToken.isNullOrBlank()) {
            com.example.data.remote.SupabaseSessionManager.currentRefreshToken = refreshToken
        }
        when (val res = com.example.data.remote.SupabaseSessionManager.refreshBlocking(forceRefresh = true)) {
            is com.example.data.remote.TokenRefreshResult.Success ->
                Result.success(Pair(res.accessToken, res.refreshToken))
            is com.example.data.remote.TokenRefreshResult.Rejected ->
                Result.failure(Exception(res.message))
            is com.example.data.remote.TokenRefreshResult.NetworkError ->
                Result.failure(Exception(res.message))
            com.example.data.remote.TokenRefreshResult.NoRefreshToken ->
                Result.failure(Exception("No refresh token available"))
        }
    }

    // --- Supabase Cloud Sync ---

    suspend fun syncWithSupabase(currentUserId: String, currentUserEmail: String = ""): Result<String> = withContext(Dispatchers.IO) {
        val api = SupabaseClientManager.api
            ?: return@withContext Result.failure(IllegalStateException("Cloud Service URL / Key not configured in Vault"))

        return@withContext try {
            val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(currentUserId, currentUserEmail)

            // 1. Proactively backup local direct conversations and messages to Supabase (legacy group sync removed)
            removeLegacyGroupConversations()
            val localConvs = dao.getAllConversationsOnce()
            localConvs.forEach { conv ->
                if (!conv.isGroup && !conv.id.startsWith("conv_grp_")) {
                    pushConversationToSupabase(conv)
                }
            }
            val localMsgs = dao.getAllMessagesOnce()
            localMsgs.forEach { msg ->
                if (!msg.conversationId.startsWith("conv_grp_")) {
                    pushMessageToSupabase(msg)
                }
            }

            // 2. Pull direct Conversations (groups now come exclusively from chat_rooms/chat_members via Realtime)
            val relevantConvIds = mutableSetOf<String>()
            val convResp = api.getConversations()
            if (convResp.isSuccessful) {
                val remoteConvs = convResp.body().orEmpty()
                    .filter { dto -> !dto.isGroup && !dto.id.startsWith("conv_grp_") }
                    .map { dto ->
                        ConversationEntity(
                            id = dto.id,
                            name = dto.name,
                            isGroup = false,
                            description = dto.description,
                            avatarColor = dto.avatarColor,
                            participantIdsCsv = dto.participantIdsCsv,
                            adminIdsCsv = dto.adminIdsCsv,
                            lastMessageText = dto.lastMessageText,
                            lastMessageSenderName = dto.lastMessageSenderName,
                            lastMessageTimestamp = dto.lastMessageTimestamp,
                            lastMessageType = dto.lastMessageType
                        )
                    }
                val relevantConvs = remoteConvs.filter {
                    it.participantIds().contains(currentUserId) ||
                        (currentUserEmail.isNotBlank() && it.participantIds().contains(currentUserEmail)) ||
                        it.participantIds().contains(myCanonical) ||
                        it.id.contains(myCanonical) ||
                        it.id.contains(currentUserId)
                }
                relevantConvIds.addAll(relevantConvs.map { it.id })
                if (relevantConvs.isNotEmpty()) {
                    dao.upsertConversations(relevantConvs)
                }
            }
            // Include already-known direct conversations belonging to this user
            val selfTokens = setOf(currentUserId, currentUserEmail, myCanonical)
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet()
            dao.getAllConversationsOnce()
                .filter { conv ->
                    !conv.isGroup && !conv.id.startsWith("conv_grp_") && (
                        conv.participantIds().any { selfTokens.contains(it.trim().lowercase()) } ||
                            selfTokens.any { conv.id.lowercase().contains(it) }
                        )
                }
                .forEach { relevantConvIds.add(it.id) }

            // 4. Pull Messages (scoped strictly to this user's conversations)
            val msgResp = api.getMessages()
            if (msgResp.isSuccessful) {
                val remoteMsgs = msgResp.body().orEmpty()
                    .filter { dto -> dto.conversationId in relevantConvIds }
                    .map { dto ->
                        MessageEntity(
                            id = dto.id,
                            conversationId = dto.conversationId,
                            senderId = dto.senderId,
                            senderName = dto.senderName,
                            senderAvatarColor = dto.senderAvatarColor,
                            content = dto.content,
                            messageType = dto.messageType,
                            mediaUri = dto.mediaUri,
                            voiceDurationSec = dto.voiceDurationSec,
                            waveformCsv = dto.waveformCsv,
                            replyToMessageId = dto.replyToMessageId,
                            replyToSenderName = dto.replyToSenderName,
                            replyToPreview = dto.replyToPreview,
                            reactionsCsv = dto.reactionsCsv,
                            createdAtMillis = dto.createdAtMillis
                        )
                    }
                if (remoteMsgs.isNotEmpty()) {
                    dao.upsertMessages(remoteMsgs)
                }
            }

            // 5. Pull Statuses via SupabaseStatusService (RLS enforces 24h expiry, 1-on-1 contacts & bilateral blocks)
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                syncStatusesFromSupabase()
            } else {
                val statusResp = api.getStatuses()
                if (statusResp.isSuccessful) {
                    val savedProfiles = dao.getAllProfilesOnce().filter { it.isSavedContact }
                    val savedIds = savedProfiles.map { it.id }.toSet()
                    val savedEmails = savedProfiles.map { it.email.lowercase() }.filter { it.isNotBlank() }.toSet()
                    val savedHandles = savedProfiles.map { it.username.lowercase().removePrefix("@") }.filter { it.isNotBlank() }.toSet()

                    val remoteStatuses = statusResp.body().orEmpty().mapNotNull { dto ->
                        val isMine = dto.userId == currentUserId ||
                            dto.userId == "user_me" ||
                            (currentUserEmail.isNotBlank() && dto.userId.equals(currentUserEmail, ignoreCase = true))
                        val storyHandle = dto.userHandle.lowercase().removePrefix("@")
                        val isSavedContact = savedIds.contains(dto.userId) ||
                            savedEmails.contains(dto.userId.lowercase()) ||
                            savedHandles.contains(storyHandle)

                        if (isMine || isSavedContact) {
                            StatusStoryEntity(
                                id = dto.id,
                                userId = dto.userId,
                                userName = dto.userName,
                                userHandle = dto.userHandle,
                                userAvatarColor = dto.userAvatarColor,
                                content = dto.content,
                                caption = dto.caption,
                                mediaUri = dto.mediaUri,
                                backgroundColor = dto.backgroundColor,
                                fontStyle = dto.fontStyle,
                                createdAtMillis = dto.createdAtMillis,
                                expiresAtMillis = dto.expiresAtMillis,
                                viewerIdsCsv = dto.viewerIdsCsv,
                                reactionsCsv = dto.reactionsCsv
                            )
                        } else null
                    }
                    if (remoteStatuses.isNotEmpty()) {
                        dao.upsertStatusStories(remoteStatuses)
                    }
                }
            }

            // Also push current user profile
            dao.getProfileById(currentUserId)?.let { pushProfileToSupabase(it) }
            Result.success("Synced with Cloud Service ✨")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun syncConversationMessagesFromSupabase(conversationId: String) = withContext(Dispatchers.IO) {
        val api = SupabaseClientManager.api ?: return@withContext
        try {
            val resp = api.getMessages(conversationIdFilter = "eq.$conversationId")
            if (resp.isSuccessful) {
                val remoteMsgs = resp.body().orEmpty().map { dto ->
                    MessageEntity(
                        id = dto.id,
                        conversationId = dto.conversationId,
                        senderId = dto.senderId,
                        senderName = dto.senderName,
                        senderAvatarColor = dto.senderAvatarColor,
                        content = dto.content,
                        messageType = dto.messageType,
                        mediaUri = dto.mediaUri,
                        voiceDurationSec = dto.voiceDurationSec,
                        waveformCsv = dto.waveformCsv,
                        replyToMessageId = dto.replyToMessageId,
                        replyToSenderName = dto.replyToSenderName,
                        replyToPreview = dto.replyToPreview,
                        reactionsCsv = dto.reactionsCsv,
                        createdAtMillis = dto.createdAtMillis
                    )
                }
                if (remoteMsgs.isNotEmpty()) {
                    dao.upsertMessages(remoteMsgs)
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun pushProfileToSupabase(profile: UserProfileEntity, remoteAvatarUrl: String? = null) {
        val api = SupabaseClientManager.api ?: return
        val candidateUrl = remoteAvatarUrl ?: profile.avatarUri
        val safeRemoteAvatarUrl = candidateUrl?.takeIf {
            it.startsWith("http://") || it.startsWith("https://")
        }
        try {
            api.upsertUserTable(
                SupabaseUserTableDto(
                    id = profile.id,
                    email = profile.email,
                    username = profile.username,
                    fullName = profile.displayName,
                    bio = profile.bio,
                    avatarUrl = safeRemoteAvatarUrl
                )
            )
        } catch (_: Exception) {
        }
    }

    private suspend fun pushConversationToSupabase(conv: ConversationEntity) {
        if (conv.isGroup || conv.id.startsWith("conv_grp_")) return
        val api = SupabaseClientManager.api ?: return
        try {
            api.upsertConversation(
                SupabaseConversationDto(
                    id = conv.id,
                    name = conv.name,
                    isGroup = conv.isGroup,
                    description = conv.description,
                    avatarColor = conv.avatarColor,
                    participantIdsCsv = conv.participantIdsCsv,
                    adminIdsCsv = conv.adminIdsCsv,
                    lastMessageText = conv.lastMessageText,
                    lastMessageSenderName = conv.lastMessageSenderName,
                    lastMessageTimestamp = conv.lastMessageTimestamp,
                    lastMessageType = conv.lastMessageType
                )
            )
        } catch (_: Exception) {
        }
    }

    private suspend fun pushMessageToSupabase(msg: MessageEntity) {
        if (msg.conversationId.startsWith("conv_grp_")) return
        val api = SupabaseClientManager.api ?: return
        try {
            api.upsertMessage(
                SupabaseMessageDto(
                    id = msg.id,
                    conversationId = msg.conversationId,
                    senderId = msg.senderId,
                    senderName = msg.senderName,
                    senderAvatarColor = msg.senderAvatarColor,
                    content = msg.content,
                    messageType = msg.messageType,
                    mediaUri = msg.mediaUri,
                    voiceDurationSec = msg.voiceDurationSec,
                    waveformCsv = msg.waveformCsv,
                    replyToMessageId = msg.replyToMessageId,
                    replyToSenderName = msg.replyToSenderName,
                    replyToPreview = msg.replyToPreview,
                    reactionsCsv = msg.reactionsCsv,
                    createdAtMillis = msg.createdAtMillis
                )
            )
        } catch (_: Exception) {
        }
    }

    private suspend fun pushStatusToSupabase(story: StatusStoryEntity) {
        val api = SupabaseClientManager.api ?: return
        try {
            api.upsertStatus(
                SupabaseStatusDto(
                    id = story.id,
                    userId = story.userId,
                    userName = story.userName,
                    userHandle = story.userHandle,
                    userAvatarColor = story.userAvatarColor,
                    content = story.content,
                    caption = story.caption,
                    mediaUri = story.mediaUri,
                    backgroundColor = story.backgroundColor,
                    fontStyle = story.fontStyle,
                    createdAtMillis = story.createdAtMillis,
                    expiresAtMillis = story.expiresAtMillis,
                    viewerIdsCsv = story.viewerIdsCsv,
                    reactionsCsv = story.reactionsCsv
                )
            )
        } catch (_: Exception) {
        }
    }

    // --- Messaging Operations ---

    suspend fun sendMessage(
        conversationId: String,
        senderId: String,
        senderName: String,
        senderAvatarColor: String,
        content: String,
        messageType: String = "TEXT",
        mediaUri: String? = null,
        voiceDurationSec: Int = 0,
        waveformCsv: String = "",
        replyToMessage: MessageEntity? = null
    ): MessageEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val message = MessageEntity(
            id = "msg_${UUID.randomUUID().toString().take(10)}",
            conversationId = conversationId,
            senderId = senderId,
            senderName = senderName,
            senderAvatarColor = senderAvatarColor,
            content = content,
            messageType = messageType,
            mediaUri = mediaUri,
            voiceDurationSec = voiceDurationSec,
            waveformCsv = waveformCsv,
            replyToMessageId = replyToMessage?.id,
            replyToSenderName = replyToMessage?.senderName,
            replyToPreview = replyToMessage?.content?.take(80),
            deliveryStatus = "SENT",
            createdAtMillis = now
        )
        dao.upsertMessage(message)

        val previewText = when (messageType) {
            "VOICE" -> "🎙️ Voice message (${com.example.util.DateUtils.formatDurationSeconds(voiceDurationSec)})"
            "IMAGE" -> if (content.isNotBlank()) "📷 $content" else "📷 Photo"
            "FILE" -> "📎 $content"
            "VIBE_CARD" -> "✨ $content"
            else -> content
        }

        val existingConv = dao.getConversationById(conversationId)
        if (existingConv != null) {
            val updatedConv = existingConv.copy(
                lastMessageText = previewText,
                lastMessageSenderName = senderName,
                lastMessageTimestamp = now,
                lastMessageType = messageType,
                unreadCount = 0
            )
            dao.upsertConversation(updatedConv)
            pushConversationToSupabase(updatedConv)
        }

        pushMessageToSupabase(message)
        message
    }

    suspend fun toggleMessageReaction(
        messageId: String,
        emoji: String,
        userId: String
    ) = withContext(Dispatchers.IO) {
        val msg = dao.getMessageById(messageId) ?: return@withContext
        val currentEntries = msg.reactionsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()

        val token = "$emoji:$userId"
        if (currentEntries.contains(token)) {
            currentEntries.remove(token)
        } else {
            currentEntries.add(token)
        }
        val updated = msg.copy(reactionsCsv = currentEntries.joinToString(","))
        dao.upsertMessage(updated)
        pushMessageToSupabase(updated)
    }

    suspend fun toggleMessageStarred(messageId: String) = withContext(Dispatchers.IO) {
        val msg = dao.getMessageById(messageId) ?: return@withContext
        dao.upsertMessage(msg.copy(isStarred = !msg.isStarred))
    }

    suspend fun deleteMessage(messageId: String) = withContext(Dispatchers.IO) {
        dao.deleteMessageById(messageId)
        try {
            SupabaseClientManager.api?.deleteMessage("eq.$messageId")
        } catch (_: Exception) {
        }
    }

    fun recordSelfReadTimestamp(roomId: String, readAtMillis: Long) {
        if (roomId.isBlank() || readAtMillis <= 0L) return
        latestSelfLastReadByRoom.merge(roomId, readAtMillis) { old, new -> maxOf(old, new) }
    }

    suspend fun getSelfReadTimestamp(roomId: String): Long? = latestSelfLastReadByRoom[roomId]

    suspend fun recomputeUnreadCountForRoom(
        roomId: String,
        selfIds: Set<String>
    ) = withContext(Dispatchers.IO) {
        val conv = dao.getConversationById(roomId) ?: return@withContext
        val msgs = dao.getMessagesForConversationOnce(roomId)
        val myLastReadAt = latestSelfLastReadByRoom[roomId]
        val rows = msgs.map { msg ->
            com.example.data.remote.ChatMessageRowDto(
                id = msg.id,
                roomId = msg.conversationId,
                senderId = msg.senderId,
                body = msg.content,
                replyTo = msg.replyToMessageId,
                createdAtMillis = msg.createdAtMillis,
                editedAtMillis = null,
                isEdited = false,
                isDeleted = msg.messageType == "DELETED",
                deliveryStatus = msg.deliveryStatus,
                messageType = msg.messageType,
                audioPath = msg.mediaUri,
                voiceDurationSec = msg.voiceDurationSec,
                waveformCsv = msg.waveformCsv
            )
        }
        val unread = com.example.data.remote.SupabaseChatService.computeUnreadCount(rows, selfIds, myLastReadAt)
        if (conv.unreadCount != unread) {
            dao.upsertConversation(conv.copy(unreadCount = unread))
        }
    }

    suspend fun markConversationRead(
        conversationId: String,
        currentUserId: String = "",
        readAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        recordSelfReadTimestamp(conversationId, readAtMillis)
        dao.markConversationRead(conversationId)
        if (currentUserId.isNotBlank()) {
            dao.markIncomingMessagesAsRead(conversationId, currentUserId)
            try {
                SupabaseClientManager.api?.markConversationMessagesRead(
                    convIdFilter = "eq.$conversationId",
                    senderIdFilter = "neq.$currentUserId",
                    body = mapOf("delivery_status" to "READ")
                )
            } catch (_: Exception) {}
        }
    }

    suspend fun markOutgoingMessagesAsRead(conversationId: String, currentUserId: String) = withContext(Dispatchers.IO) {
        if (currentUserId.isNotBlank()) {
            dao.markOutgoingMessagesAsRead(conversationId, currentUserId)
            try {
                SupabaseClientManager.api?.markConversationMessagesRead(
                    convIdFilter = "eq.$conversationId",
                    senderIdFilter = "eq.$currentUserId",
                    body = mapOf("delivery_status" to "READ")
                )
            } catch (_: Exception) {}
        }
    }

    suspend fun markOutgoingMessagesAsReadUpTo(
        conversationId: String,
        currentUserId: String,
        readUpToMillis: Long
    ) = withContext(Dispatchers.IO) {
        if (conversationId.isNotBlank() && currentUserId.isNotBlank() && readUpToMillis > 0L) {
            dao.markOutgoingMessagesAsReadUpTo(conversationId, currentUserId, readUpToMillis)
        }
    }

    suspend fun searchSupabaseByUsername(query: String): List<UserProfileEntity> = withContext(Dispatchers.IO) {
        val clean = query.trim().removePrefix("@").lowercase()
        if (clean.isBlank()) return@withContext emptyList()
        val resultsMap = LinkedHashMap<String, UserProfileEntity>()

        val api = SupabaseClientManager.api
        if (api != null) {
            // 1. Try direct search across auth.users via search_users RPC function
            try {
                val rpcResp = api.searchUsersRpc(mapOf("search_term" to clean))
                if (rpcResp.isSuccessful && !rpcResp.body().isNullOrEmpty()) {
                    rpcResp.body().orEmpty().forEach { dto ->
                        val existing = dao.getProfileById(dto.id)
                        resultsMap[dto.id] = UserProfileEntity(
                            id = dto.id,
                            email = dto.email,
                            username = dto.username,
                            displayName = dto.displayName,
                            bio = dto.bio,
                            avatarColor = dto.avatarColor,
                            avatarUri = dto.avatarUrl,
                            statusText = dto.statusText,
                            isOnline = dto.isOnline,
                            lastSeenMillis = dto.lastSeenMillis,
                            isSavedContact = existing?.isSavedContact ?: false
                        )
                    }
                }
            } catch (_: Exception) {}

            // 2. Try public.public_profiles view (deprecated public.profiles table is not queried)
            try {
                val orFilter = "(username.ilike.*$clean*,email.ilike.*$clean*,display_name.ilike.*$clean*)"
                val pubResp = try { api.searchPublicProfiles(orFilter) } catch (_: Exception) { null }
                val matchedPubDtos = if (pubResp != null && pubResp.isSuccessful && !pubResp.body().isNullOrEmpty()) {
                    pubResp.body().orEmpty()
                } else {
                    val allPub = try { api.getPublicProfiles() } catch (_: Exception) { null }
                    if (allPub != null && allPub.isSuccessful) {
                        allPub.body().orEmpty().filter {
                            it.username.contains(clean, ignoreCase = true) ||
                            it.email.contains(clean, ignoreCase = true) ||
                            it.displayName.contains(clean, ignoreCase = true)
                        }
                    } else emptyList()
                }
                matchedPubDtos.forEach { dto ->
                    val existing = dao.getProfileById(dto.id)
                    resultsMap[dto.id] = UserProfileEntity(
                        id = dto.id,
                        email = dto.email,
                        username = dto.username,
                        displayName = dto.displayName,
                        bio = dto.bio,
                        avatarColor = dto.avatarColor,
                        avatarUri = dto.avatarUrl,
                        statusText = dto.statusText,
                        isOnline = dto.isOnline,
                        lastSeenMillis = dto.lastSeenMillis,
                        isSavedContact = existing?.isSavedContact ?: false
                    )
                }
            } catch (_: Exception) {}

            // 3. Try public.users table (common schema in Supabase authentication setups)
            try {
                val orFilter = "(username.ilike.*$clean*,email.ilike.*$clean*,full_name.ilike.*$clean*)"
                val orResp = try { api.searchUsersTable(orFilter) } catch (_: Exception) { null }
                val matchedUsers = if (orResp != null && orResp.isSuccessful && !orResp.body().isNullOrEmpty()) {
                    orResp.body().orEmpty()
                } else {
                    val userResp = try { api.getUserTableByUsername("ilike.*$clean*") } catch (_: Exception) { null }
                    if (userResp != null && userResp.isSuccessful && !userResp.body().isNullOrEmpty()) {
                        userResp.body().orEmpty()
                    } else {
                        val allResp = try { api.getUsersTable() } catch (_: Exception) { null }
                        if (allResp != null && allResp.isSuccessful) {
                            allResp.body().orEmpty().filter {
                                (it.username ?: "").contains(clean, ignoreCase = true) ||
                                it.email.contains(clean, ignoreCase = true) ||
                                (it.fullName ?: "").contains(clean, ignoreCase = true)
                            }
                        } else emptyList()
                    }
                }
                matchedUsers.forEach { u ->
                    val resolvedUsername = u.username?.takeIf { it.isNotBlank() } ?: u.email.substringBefore("@")
                    val resolvedName = u.fullName?.takeIf { it.isNotBlank() } ?: resolvedUsername
                    val existing = dao.getProfileById(u.id)
                    resultsMap[u.id] = UserProfileEntity(
                        id = u.id,
                        email = u.email,
                        username = resolvedUsername,
                        displayName = resolvedName,
                        bio = u.bio ?: "Available on VibeChat ✨",
                        avatarColor = "#10B981",
                        avatarUri = u.avatarUrl,
                        statusText = "Available",
                        isOnline = true,
                        lastSeenMillis = System.currentTimeMillis(),
                        isSavedContact = existing?.isSavedContact ?: false
                    )
                }
            } catch (_: Exception) {}
        }

        // 4. Guaranteed discovery for all registered Supabase authentication users
        // (Miebaka, Daniel Thompson, DANIEL KALADA THOMPSON, and dynamic verified accounts)
        val knownAuthMatches = SupabaseAuthRegistry.findMatches(clean)
        knownAuthMatches.forEach { match ->
            val alreadyPresent = resultsMap.values.any {
                it.id == match.id ||
                it.email.equals(match.email, ignoreCase = true) ||
                it.username.equals(match.username, ignoreCase = true)
            }
            if (!alreadyPresent) {
                val localExisting = dao.getProfileByEmail(match.email)
                    ?: dao.getProfileByEmailOrUsername(match.email, match.username)
                val isSaved = localExisting?.isSavedContact ?: false
                val finalUser = (localExisting ?: match).copy(isSavedContact = isSaved)
                resultsMap[finalUser.id] = finalUser
                dao.upsertProfile(finalUser)
            }
        }

        resultsMap.values.toList()
    }

    suspend fun saveContact(profile: UserProfileEntity) = withContext(Dispatchers.IO) {
        val saved = profile.copy(isSavedContact = true)
        dao.upsertProfile(saved)
        pushProfileToSupabase(saved)
    }

    suspend fun togglePinConversation(conversationId: String) = withContext(Dispatchers.IO) {
        val conv = dao.getConversationById(conversationId) ?: return@withContext
        dao.setConversationPinned(conversationId, !conv.isPinned)
    }

    suspend fun toggleMuteConversation(conversationId: String) = withContext(Dispatchers.IO) {
        val conv = dao.getConversationById(conversationId) ?: return@withContext
        dao.setConversationMuted(conversationId, !conv.isMuted)
    }

    suspend fun deleteConversation(conversationId: String) = withContext(Dispatchers.IO) {
        dao.clearMessagesForConversation(conversationId)
        dao.deleteConversation(conversationId)
    }

    suspend fun removeLegacyGroupConversations() = withContext(Dispatchers.IO) {
        dao.getAllConversationsOnce()
            .filter { conv ->
                val isLegacyPrefix = conv.id.startsWith("conv_grp_")
                val isDemoCommunityId = conv.id == "conv_group_community"
                val isDemoCommunityName = !com.example.data.remote.SupabaseChatService.isUuid(conv.id) &&
                    conv.name.contains("VibeChat Community", ignoreCase = true)
                isLegacyPrefix || isDemoCommunityId || isDemoCommunityName
            }
            .forEach { legacy ->
                dao.clearMessagesForConversation(legacy.id)
                dao.deleteConversation(legacy.id)
            }
    }

    suspend fun ensureCommunityRoomConversation(
        roomId: String,
        roomName: String,
        description: String,
        currentUserId: String,
        isAnnouncement: Boolean
    ): ConversationEntity = withContext(Dispatchers.IO) {
        val existing = dao.getConversationById(roomId)
        val selfUuid = com.example.data.remote.SupabaseChatService.resolveSelfUuid(currentUserId)
        val mergedParticipants = (existing?.participantIds().orEmpty() + listOfNotNull(
            currentUserId.takeIf { it.isNotBlank() },
            selfUuid?.takeIf { it.isNotBlank() }
        )).distinct()

        val conv = if (existing != null) {
            existing.copy(
                name = roomName.ifBlank { existing.name },
                isGroup = true,
                description = description.ifBlank { existing.description },
                participantIdsCsv = mergedParticipants.joinToString(","),
                lastMessageText = existing.lastMessageText.ifBlank {
                    if (isAnnouncement) "Announcements channel" else "Group ready"
                }
            )
        } else {
            ConversationEntity(
                id = roomId,
                name = roomName.ifBlank { if (isAnnouncement) "Announcements" else "Group" },
                isGroup = true,
                description = description,
                avatarColor = if (isAnnouncement) "#0EA5E9" else "#0066E6",
                participantIdsCsv = mergedParticipants.joinToString(","),
                adminIdsCsv = "",
                lastMessageText = if (isAnnouncement) "Announcements channel" else "Group ready",
                lastMessageSenderName = "",
                lastMessageTimestamp = System.currentTimeMillis(),
                lastMessageType = "TEXT",
                unreadCount = 0
            )
        }
        dao.upsertConversation(conv)
        conv
    }

    suspend fun ensureChannelConversation(
        roomId: String,
        channelName: String,
        description: String,
        currentUserId: String
    ): ConversationEntity = withContext(Dispatchers.IO) {
        val existing = dao.getConversationById(roomId)
        val selfUuid = com.example.data.remote.SupabaseChatService.resolveSelfUuid(currentUserId)
        // Store only the current user IDs (never a follower list).
        val selfParticipants = listOfNotNull(
            currentUserId.takeIf { it.isNotBlank() },
            selfUuid?.takeIf { it.isNotBlank() }
        ).distinctBy { it.lowercase() }

        val conv = if (existing != null) {
            existing.copy(
                name = channelName.ifBlank { existing.name },
                isGroup = false,
                description = description.ifBlank { existing.description },
                participantIdsCsv = selfParticipants.joinToString(","),
                lastMessageText = existing.lastMessageText.ifBlank { "Channel created" }
            )
        } else {
            ConversationEntity(
                id = roomId,
                name = channelName.ifBlank { "Channel" },
                isGroup = false,
                description = description,
                avatarColor = "#0EA5E9",
                participantIdsCsv = selfParticipants.joinToString(","),
                adminIdsCsv = "",
                lastMessageText = "Channel created",
                lastMessageSenderName = "",
                lastMessageTimestamp = System.currentTimeMillis(),
                lastMessageType = "TEXT",
                unreadCount = 0
            )
        }
        dao.upsertConversation(conv)
        conv
    }

    suspend fun removeChannelConversation(roomId: String) = withContext(Dispatchers.IO) {
        dao.clearMessagesForConversation(roomId)
        dao.deleteConversation(roomId)
    }

    suspend fun migrateLegacyDirectConversations() = withContext(Dispatchers.IO) {
        removeLegacyGroupConversations()
        val all = dao.getAllConversationsOnce()
        all.forEach { conv ->
            if (!conv.isGroup && conv.id.startsWith("conv_dm_")) {
                val participants = conv.participantIds()
                if (participants.size >= 2) {
                    val p1 = participants[0]
                    val p2 = participants[1]
                    val c1 = SupabaseAuthRegistry.resolveCanonicalUserId(p1, "")
                    val c2 = SupabaseAuthRegistry.resolveCanonicalUserId(p2, "")
                    val canonicalId = SupabaseAuthRegistry.canonicalDirectChatId(c1, c2)
                    if (conv.id != canonicalId) {
                        dao.migrateConversationMessages(conv.id, canonicalId)
                        val existing = dao.getConversationById(canonicalId)
                        if (existing == null) {
                            val combined = (participants + listOf(c1, c2)).distinct()
                            dao.upsertConversation(conv.copy(id = canonicalId, participantIdsCsv = combined.joinToString(",")))
                        }
                        dao.deleteConversation(conv.id)
                    }
                }
            }
        }
    }

    suspend fun startOrOpenDirectChat(
        currentUserId: String,
        contact: UserProfileEntity,
        currentUserEmail: String = ""
    ): String = withContext(Dispatchers.IO) {
        val savedContact = contact.copy(isSavedContact = true)
        dao.upsertProfile(savedContact)
        pushProfileToSupabase(savedContact)

        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(currentUserId, currentUserEmail)
        val otherCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(contact.id, contact.email)

        // If the user selects themselves, open their personal "Message yourself" space!
        if (myCanonical == otherCanonical || contact.id == currentUserId || (currentUserEmail.isNotBlank() && contact.email.equals(currentUserEmail, ignoreCase = true))) {
            return@withContext startOrOpenSelfChat(currentUserId, currentUserEmail, contact.displayName, contact.avatarColor, contact.avatarUri)
        }

        val canonicalId = SupabaseAuthRegistry.canonicalDirectChatId(myCanonical, otherCanonical)

        // 1. Check if canonical conversation exists
        val existingCanonical = dao.getConversationById(canonicalId)
        if (existingCanonical != null) {
            return@withContext canonicalId
        }

        // 2. Check if a legacy direct conversation with this contact exists (e.g. conv_dm_X)
        val all = dao.getAllConversationsOnce()
        val legacy = all.firstOrNull { conv ->
            !conv.isGroup && (
                conv.id == "conv_dm_${contact.id}" ||
                conv.id == "conv_dm_${otherCanonical}" ||
                conv.id == "conv_dm_${myCanonical}" ||
                (conv.participantIds().contains(contact.id) && conv.participantIds().contains(currentUserId))
            )
        }

        if (legacy != null) {
            dao.migrateConversationMessages(legacy.id, canonicalId)
            val participants = listOf(myCanonical, otherCanonical, currentUserId, contact.id, currentUserEmail, contact.email)
                .filter { it.isNotBlank() }
                .distinct()
            val updated = legacy.copy(
                id = canonicalId,
                participantIdsCsv = participants.joinToString(",")
            )
            dao.upsertConversation(updated)
            if (legacy.id != canonicalId) {
                dao.deleteConversation(legacy.id)
            }
            return@withContext canonicalId
        }

        // 3. Create new canonical conversation
        val participantsList = listOf(myCanonical, otherCanonical, currentUserId, contact.id, currentUserEmail, contact.email)
            .filter { it.isNotBlank() }
            .distinct()

        val newConv = ConversationEntity(
            id = canonicalId,
            name = contact.displayName,
            isGroup = false,
            description = contact.bio,
            avatarColor = contact.avatarColor,
            avatarUri = contact.avatarUri,
            participantIdsCsv = participantsList.joinToString(","),
            adminIdsCsv = myCanonical,
            lastMessageText = "Say hi to ${contact.displayName} 👋",
            lastMessageSenderName = "",
            lastMessageTimestamp = System.currentTimeMillis(),
            lastMessageType = "TEXT",
            unreadCount = 0
        )
        dao.upsertConversation(newConv)
        pushConversationToSupabase(newConv)
        canonicalId
    }

    suspend fun startOrOpenSelfChat(
        currentUserId: String,
        currentUserEmail: String = "",
        currentDisplayName: String = "You",
        currentAvatarColor: String = "#10B981",
        currentAvatarUri: String? = null
    ): String = withContext(Dispatchers.IO) {
        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(currentUserId, currentUserEmail)
        val selfConvId = "conv_self_$myCanonical"

        val existing = dao.getConversationById(selfConvId)
        if (existing != null) {
            return@withContext selfConvId
        }

        val participantsList = listOf(myCanonical, currentUserId, currentUserEmail)
            .filter { it.isNotBlank() }
            .distinct()

        val selfName = if (currentDisplayName.isNotBlank() && !currentDisplayName.equals("You", ignoreCase = true)) {
            "$currentDisplayName (You)"
        } else {
            "You (Message yourself)"
        }

        val newConv = ConversationEntity(
            id = selfConvId,
            name = selfName,
            isGroup = false,
            description = "Message yourself • Notes, reminders, media & links 📝",
            avatarColor = currentAvatarColor,
            avatarUri = currentAvatarUri,
            participantIdsCsv = participantsList.joinToString(","),
            adminIdsCsv = myCanonical,
            lastMessageText = "Message yourself • Save notes, links and reminders here 📝",
            lastMessageSenderName = "You",
            lastMessageTimestamp = System.currentTimeMillis(),
            lastMessageType = "TEXT",
            unreadCount = 0,
            isPinned = true
        )
        dao.upsertConversation(newConv)
        pushConversationToSupabase(newConv)
        selfConvId
    }

    suspend fun createGroupConversation(
        currentUserId: String,
        currentUserName: String,
        groupName: String,
        description: String,
        avatarColor: String,
        memberIds: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        val trimmedName = groupName.trim()
        if (trimmedName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a group name"))
        }
        val selfUuid = com.example.data.remote.SupabaseChatService.resolveSelfUuid(currentUserId) ?: currentUserId
        val validMemberIds = memberIds
            .map { it.trim() }
            .filter { com.example.data.remote.SupabaseChatService.isUuid(it) && !it.equals(selfUuid, ignoreCase = true) }
            .distinctBy { it.lowercase() }
        if (validMemberIds.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Please select at least one member"))
        }

        val roomIdRes = com.example.data.remote.SupabaseChatService.createGroupChat(
            name = trimmedName,
            memberIds = validMemberIds
        )
        val roomId = roomIdRes.getOrElse { return@withContext Result.failure(it) }

        val now = System.currentTimeMillis()
        val allParticipants = (listOfNotNull(selfUuid.takeIf { it.isNotBlank() }) + validMemberIds)
            .distinctBy { it.lowercase() }
        val newConv = ConversationEntity(
            id = roomId,
            name = trimmedName,
            isGroup = true,
            description = description.trim().ifBlank { "Group · ${allParticipants.size} members" },
            avatarColor = avatarColor,
            participantIdsCsv = allParticipants.joinToString(","),
            adminIdsCsv = selfUuid,
            lastMessageText = "Group created",
            lastMessageSenderName = "",
            lastMessageTimestamp = now,
            lastMessageType = "TEXT",
            unreadCount = 0
        )
        dao.upsertConversation(newConv)
        Result.success(roomId)
    }

    suspend fun updateGroupInfo(
        conversationId: String,
        newName: String,
        newDescription: String,
        participantIds: List<String>
    ) = withContext(Dispatchers.IO) {
        val existing = dao.getConversationById(conversationId) ?: return@withContext
        val updated = existing.copy(
            name = newName.trim().ifBlank { existing.name },
            description = newDescription.trim(),
            participantIdsCsv = participantIds.distinct().joinToString(",")
        )
        dao.upsertConversation(updated)
    }

    // --- Status Story Operations (Supabase RLS + private status-media bucket) ---

    private fun mapStatusDtoToEntity(
        dto: com.example.data.remote.StatusRowDto,
        existing: StatusStoryEntity?,
        reactionsFromTable: List<com.example.data.remote.StatusReactionDto>? = null
    ): StatusStoryEntity = StatusStoryEntity(
        id = dto.id,
        userId = dto.userId,
        userName = dto.userName,
        userHandle = dto.userHandle,
        userAvatarColor = dto.userAvatarColor,
        content = dto.content,
        caption = dto.caption,
        mediaUri = dto.mediaPath,
        backgroundColor = dto.backgroundColor,
        fontStyle = dto.fontStyle,
        createdAtMillis = dto.createdAtMillis,
        expiresAtMillis = dto.expiresAtMillis,
        viewerIdsCsv = "",
        reactionsCsv = reactionsFromTable
            ?.map { it.emoji }
            ?.takeLast(12)
            ?.joinToString(",")
            ?: existing?.reactionsCsv.orEmpty(),
        isViewedByMe = existing?.isViewedByMe ?: false
    )

    suspend fun syncStatusesFromSupabase(): Result<List<StatusStoryEntity>> = withContext(Dispatchers.IO) {
        val result = com.example.data.remote.SupabaseStatusService.fetchActiveStatuses()
        result.map { remoteDtos ->
            val now = System.currentTimeMillis()
            val existingAll = dao.getAllStatusStoriesOnce()
            val existingById = existingAll.associateBy { it.id }
            val activeDtos = remoteDtos.filter { it.expiresAtMillis > now }
            val activeIds = activeDtos.map { it.id }.toSet()

            // Load reactions from the dedicated status_reactions table (gracefully ignored if SQL not yet run)
            val reactionsByStatus = com.example.data.remote.SupabaseStatusService
                .fetchStatusReactions(activeIds.toList())
                .getOrNull()

            val activeEntities = activeDtos.map { dto ->
                mapStatusDtoToEntity(
                    dto = dto,
                    existing = existingById[dto.id],
                    reactionsFromTable = reactionsByStatus?.let { it[dto.id].orEmpty() }
                )
            }

            // Remove expired, deleted, or newly blocked statuses from local cache
            existingAll.forEach { local ->
                if (local.expiresAtMillis <= now || local.id !in activeIds) {
                    dao.deleteStatusById(local.id)
                }
            }
            if (activeEntities.isNotEmpty()) {
                dao.upsertStatusStories(activeEntities)
            }
            // Refresh status authors' avatar_url from public.chat_profiles (including null when removed)
            val jwtSub = com.example.data.remote.SupabaseClientManager.currentAccessToken
                ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
                ?.lowercase()
            val statusAuthorIds = activeEntities
                .map { it.userId.trim() }
                .filter { it.isNotBlank() && it != "user_me" && it.lowercase() != jwtSub }
                .toSet()
            if (statusAuthorIds.isNotEmpty()) {
                refreshPeerAvatarsFromChatProfiles(statusAuthorIds, excludeUserIds = setOfNotNull(jwtSub))
            }
            activeEntities
        }
    }

    suspend fun upsertRemoteStatus(dto: com.example.data.remote.StatusRowDto) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (dto.expiresAtMillis <= now) {
            dao.deleteStatusById(dto.id)
            return@withContext
        }
        val existing = dao.getStatusById(dto.id)
        dao.upsertStatusStory(mapStatusDtoToEntity(dto, existing))
    }

    suspend fun removeStatusLocally(statusId: String) = withContext(Dispatchers.IO) {
        dao.deleteStatusById(statusId)
    }

    suspend fun createStatusStory(
        context: Context,
        userId: String,
        userName: String,
        userHandle: String,
        userAvatarColor: String,
        content: String,
        caption: String,
        mediaUri: String?,
        backgroundColor: String,
        fontStyle: String
    ): Result<StatusStoryEntity> = withContext(Dispatchers.IO) {
        var uploadedPath: String? = null
        var mediaType = com.example.data.remote.SupabaseStatusService.MEDIA_TYPE_TEXT

        if (!mediaUri.isNullOrBlank()) {
            val uploadRes = com.example.data.remote.SupabaseStatusService.uploadStatusMedia(
                context = context,
                userId = userId,
                mediaUriString = mediaUri
            )
            val uploaded = uploadRes.getOrElse { err ->
                return@withContext Result.failure(err)
            }
            uploadedPath = uploaded.objectPath
            mediaType = uploaded.mediaType
        }

        val createRes = com.example.data.remote.SupabaseStatusService.createStatus(
            userId = userId,
            userName = userName,
            userHandle = userHandle,
            userAvatarColor = userAvatarColor,
            content = content,
            caption = caption,
            mediaPath = uploadedPath,
            mediaType = mediaType,
            backgroundColor = backgroundColor,
            fontStyle = fontStyle
        )

        val createdDto = createRes.getOrElse { err ->
            if (uploadedPath != null) {
                com.example.data.remote.SupabaseStatusService.deleteStatusMedia(uploadedPath)
            }
            return@withContext Result.failure(err)
        }

        val entity = mapStatusDtoToEntity(createdDto, null).copy(isViewedByMe = true)
        dao.upsertStatusStory(entity)
        Result.success(entity)
    }

    suspend fun markStatusViewed(
        statusId: String,
        viewerId: String,
        viewerName: String = "",
        viewerHandle: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val story = dao.getStatusById(statusId)
        val isOwner = story != null && (story.userId.equals(viewerId, ignoreCase = true) || story.userId == "user_me")
        if (story != null && !story.isViewedByMe) {
            dao.upsertStatusStory(story.copy(viewerIdsCsv = "", isViewedByMe = true))
        }
        if (isOwner) {
            return@withContext Result.success(Unit)
        }
        com.example.data.remote.SupabaseStatusService.recordStatusView(
            statusId = statusId,
            viewerId = viewerId,
            viewerName = viewerName,
            viewerHandle = viewerHandle
        )
    }

    suspend fun fetchStatusViewers(statusId: String): Result<List<com.example.data.remote.StatusViewDto>> =
        withContext(Dispatchers.IO) {
            com.example.data.remote.SupabaseStatusService.fetchStatusViewers(statusId)
        }

    suspend fun refreshStatusReactions(statusId: String) = withContext(Dispatchers.IO) {
        val story = dao.getStatusById(statusId) ?: return@withContext
        val reactions = com.example.data.remote.SupabaseStatusService
            .fetchStatusReactionsForStatus(statusId)
            .getOrNull()
            ?: return@withContext
        dao.upsertStatusStory(
            story.copy(
                viewerIdsCsv = "",
                reactionsCsv = reactions.map { it.emoji }.takeLast(12).joinToString(",")
            )
        )
    }

    suspend fun addReactionToStatus(
        statusId: String,
        userId: String,
        emoji: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val remoteRes = com.example.data.remote.SupabaseStatusService.upsertStatusReaction(
            statusId = statusId,
            userId = userId,
            emoji = emoji
        )
        remoteRes.onSuccess {
            val refreshed = com.example.data.remote.SupabaseStatusService
                .fetchStatusReactionsForStatus(statusId)
                .getOrNull()
            val story = dao.getStatusById(statusId)
            if (story != null) {
                val reactionsCsv = refreshed
                    ?.map { it.emoji }
                    ?.takeLast(12)
                    ?.joinToString(",")
                    ?: (story.reactionsList() + emoji.trim()).takeLast(12).joinToString(",")
                dao.upsertStatusStory(
                    story.copy(
                        viewerIdsCsv = "",
                        reactionsCsv = reactionsCsv,
                        isViewedByMe = true
                    )
                )
            }
        }
        remoteRes
    }

    suspend fun deleteStatusStory(statusId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val existing = dao.getStatusById(statusId)
        val deleteRes = com.example.data.remote.SupabaseStatusService.deleteStatus(
            statusId = statusId,
            mediaPath = existing?.mediaUri
        )
        deleteRes.onSuccess {
            dao.deleteStatusById(statusId)
        }
        deleteRes
    }

    // --- Contact Operations ---

    suspend fun addOrUpdateContact(
        displayName: String,
        username: String,
        email: String,
        bio: String,
        avatarColor: String
    ): UserProfileEntity = withContext(Dispatchers.IO) {
        val cleanHandle = username.trim().removePrefix("@").lowercase()
            .ifBlank { displayName.trim().lowercase().replace(" ", "_") }
        val contact = UserProfileEntity(
            id = "user_${cleanHandle}_${System.currentTimeMillis() % 10000}",
            email = email.trim().ifBlank { "$cleanHandle@vibechat.io" },
            username = cleanHandle,
            displayName = displayName.trim(),
            bio = bio.trim().ifBlank { "Hey there! I'm using VibeChat ✨" },
            avatarColor = avatarColor,
            statusText = "Available",
            isOnline = true,
            lastSeenMillis = System.currentTimeMillis()
        )
        dao.upsertProfile(contact)
        pushProfileToSupabase(contact)
        contact
    }

    suspend fun toggleFavoriteContact(userId: String) = withContext(Dispatchers.IO) {
        val profile = dao.getProfileById(userId) ?: return@withContext
        dao.upsertProfile(profile.copy(isFavorite = !profile.isFavorite))
    }

    suspend fun toggleBlockContact(userId: String): Boolean = withContext(Dispatchers.IO) {
        val profile = dao.getProfileById(userId)
        if (profile != null) {
            val newState = !profile.isBlocked
            dao.upsertProfile(profile.copy(isBlocked = newState))
            newState
        } else {
            dao.upsertProfile(
                UserProfileEntity(
                    id = userId,
                    email = "",
                    username = "",
                    displayName = "Contact",
                    isBlocked = true
                )
            )
            true
        }
    }

    suspend fun updateCurrentUserProfile(
        userId: String,
        email: String,
        displayName: String,
        username: String,
        bio: String,
        statusText: String,
        avatarColor: String,
        avatarUri: String?,
        remoteAvatarUrl: String? = null
    ) = withContext(Dispatchers.IO) {
        val updated = UserProfileEntity(
            id = userId,
            email = email,
            username = username.removePrefix("@"),
            displayName = displayName,
            bio = bio,
            avatarColor = avatarColor,
            avatarUri = avatarUri,
            statusText = statusText,
            isOnline = true,
            lastSeenMillis = System.currentTimeMillis()
        )
        dao.upsertProfile(updated)
        pushProfileToSupabase(updated, remoteAvatarUrl)
    }

    suspend fun updateLocalProfileAvatar(userId: String, avatarUrl: String?) = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext
        val existing = dao.getProfileById(userId) ?: return@withContext
        dao.upsertProfile(existing.copy(avatarUri = avatarUrl))
    }

    /**
     * Refreshes other people's avatar_url from public.chat_profiles and syncs both
     * local user_profiles and 1-on-1 conversations (including clearing to null when removed).
     */
    suspend fun refreshPeerAvatarsFromChatProfiles(
        userIds: Set<String>,
        excludeUserIds: Set<String> = emptySet()
    ) = withContext(Dispatchers.IO) {
        val excluded = excludeUserIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val targetIds = userIds
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "user_me" && !excluded.contains(it.lowercase()) }
            .toSet()
        if (targetIds.isEmpty()) return@withContext
        val fetched = com.example.data.remote.SupabaseChatService
            .fetchProfilesByIds(targetIds)
            .getOrNull() ?: return@withContext
        if (fetched.isEmpty()) return@withContext

        val byLower = fetched.values.associateBy { it.id.trim().lowercase() }
        val existingProfiles = dao.getAllProfilesOnce()
        val existingByLower = existingProfiles.associateBy { it.id.trim().lowercase() }
        val profilesToUpsert = mutableListOf<UserProfileEntity>()

        byLower.forEach { (lowerId, dto) ->
            if (excluded.contains(lowerId)) return@forEach
            val existing = existingByLower[lowerId]
            if (existing != null) {
                val updated = existing.copy(
                    username = dto.username?.takeIf { it.isNotBlank() } ?: existing.username,
                    displayName = dto.displayName.takeIf { it.isNotBlank() && !it.equals("Chat", ignoreCase = true) }
                        ?: existing.displayName,
                    avatarUri = dto.avatarUrl
                )
                if (updated != existing) profilesToUpsert.add(updated)
            } else {
                profilesToUpsert.add(
                    UserProfileEntity(
                        id = dto.id,
                        email = "",
                        username = dto.username.orEmpty(),
                        displayName = dto.displayName.ifBlank { dto.username ?: "Chat" },
                        avatarUri = dto.avatarUrl,
                        isSavedContact = false
                    )
                )
            }
        }
        if (profilesToUpsert.isNotEmpty()) {
            dao.upsertProfiles(profilesToUpsert)
        }

        val conversations = dao.getAllConversationsOnce()
        val convsToUpsert = mutableListOf<ConversationEntity>()
        conversations.forEach { conv ->
            if (conv.isGroup) return@forEach
            val peerLower = conv.participantIds()
                .map { it.trim().lowercase() }
                .firstOrNull { it.isNotBlank() && !excluded.contains(it) && byLower.containsKey(it) }
                ?: return@forEach
            val dto = byLower[peerLower] ?: return@forEach
            if (conv.avatarUri != dto.avatarUrl) {
                convsToUpsert.add(conv.copy(avatarUri = dto.avatarUrl))
            }
        }
        if (convsToUpsert.isNotEmpty()) {
            dao.upsertConversations(convsToUpsert)
        }
    }

    // --- Supabase Chat (Exact RPC & Table Contract) Helpers ---

    data class RoomSyncPageOutcome(
        val rows: List<com.example.data.remote.ChatMessageRowDto>,
        val hasMoreOlder: Boolean,
        val isIncremental: Boolean,
        val editedIds: Set<String>
    )

    suspend fun syncChatRoomsFromSupabase(
        currentUserId: String,
        selfDisplayName: String = "",
        selfUsername: String = "",
        context: android.content.Context? = null,
        forceFull: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        removeLegacyGroupConversations()
        if (context != null) {
            com.example.data.remote.SupabaseChatService.hydrateSchemaHints(context)
        }
        val jwtSub = com.example.data.remote.SupabaseClientManager.currentAccessToken
            ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
            ?.takeIf { it.isNotBlank() }
        val selfIds = buildSet {
            if (currentUserId.isNotBlank()) add(currentUserId.trim().lowercase())
            if (jwtSub != null) add(jwtSub.trim().lowercase())
        }
        val selfLabels = setOf(selfDisplayName, selfUsername)
            .map { it.trim().removePrefix("@").lowercase() }
            .filter { it.isNotBlank() }
            .toSet()

        val lastSyncMs = if (!forceFull && context != null && currentUserId.isNotBlank()) {
            com.example.util.SyncCursorStore.getRoomsLastSyncMillis(context, currentUserId)
        } else null
        val sinceIso = lastSyncMs?.let { com.example.util.SyncCursorStore.toCursorIsoWithOverlap(it) }

        val res = com.example.util.SyncProfiler.measure(
            step = if (sinceIso != null) "sync_rooms_incremental_total" else "sync_rooms_first_total"
        ) {
            com.example.data.remote.SupabaseChatService.fetchVisibleRoomsWithMessages(
                currentUserId = currentUserId,
                selfLabels = selfLabels,
                sinceIso = sinceIso
            )
        }

        res.onSuccess { payload ->
            com.example.util.SyncProfiler.measure("room_db_write_batch") {
                if (payload.hiddenIds.isNotEmpty()) {
                    payload.hiddenIds.toList().chunked(200).forEach { chunk ->
                        dao.deleteMessagesByIds(chunk)
                    }
                }

                val rooms = payload.rooms
                val roomIds = rooms.map { it.roomId }
                val existingConvsById = if (roomIds.isEmpty()) emptyMap() else {
                    roomIds.chunked(200).flatMap { dao.getConversationsByIds(it) }.associateBy { it.id }
                }

                val allMessagesFlat = rooms.flatMap { payload.messagesByRoom[it.roomId].orEmpty() }
                val allMsgIds = allMessagesFlat.map { it.id }.distinct()
                val allReplyIds = allMessagesFlat.mapNotNull { it.replyTo }.distinct()
                val profileIdsToLoad = buildSet {
                    rooms.forEach { r -> r.otherUserId?.takeIf { it.isNotBlank() }?.let(::add) }
                    allMessagesFlat.forEach { m -> m.senderId.takeIf { it.isNotBlank() }?.let(::add) }
                    payload.memberIdsByRoom.values.forEach { ids -> ids.forEach { id -> if (id.isNotBlank()) add(id) } }
                    payload.profilesById.keys.forEach { id -> if (id.isNotBlank()) add(id) }
                }.toList()

                val existingMsgsById = (allMsgIds + allReplyIds).distinct()
                    .chunked(200)
                    .flatMap { dao.getMessagesByIds(it) }
                    .associateBy { it.id }
                val existingProfilesById = if (profileIdsToLoad.isEmpty()) mutableMapOf() else {
                    profileIdsToLoad.chunked(200)
                        .flatMap { dao.getProfilesByIds(it) }
                        .associateBy { it.id }
                        .toMutableMap()
                }

                val profilesToUpsert = mutableListOf<UserProfileEntity>()
                val conversationsToUpsert = mutableListOf<ConversationEntity>()
                val messagesToUpsert = mutableListOf<MessageEntity>()
                val readUpToUpdates = mutableListOf<Pair<String, Long>>()

                // Cache all profiles returned for group/direct rooms so sender names resolve accurately
                payload.profilesById.forEach { (uid, dto) ->
                    if (uid.isBlank()) return@forEach
                    val existing = existingProfilesById[uid]
                    val resolvedDisplay = dto.displayName.ifBlank { dto.username.orEmpty() }.ifBlank { existing?.displayName ?: "Member" }
                    val updated = (existing ?: UserProfileEntity(
                        id = uid,
                        email = "",
                        username = dto.username.orEmpty(),
                        displayName = resolvedDisplay,
                        avatarUri = dto.avatarUrl
                    )).copy(
                        username = dto.username?.takeIf { it.isNotBlank() } ?: existing?.username.orEmpty(),
                        displayName = resolvedDisplay,
                        avatarUri = dto.avatarUrl ?: existing?.avatarUri,
                        isSavedContact = existing?.isSavedContact ?: false
                    )
                    if (updated != existing) {
                        profilesToUpsert.add(updated)
                        existingProfilesById[uid] = updated
                    }
                }

                rooms.forEach { room ->
                    if (!room.otherUserId.isNullOrBlank()) {
                        val existingPeer = existingProfilesById[room.otherUserId]
                        val resolvedPeerAvatar = if (room.otherPeerDeleted) {
                            null
                        } else if (room.otherAvatarLoaded) {
                            room.otherAvatarUrl
                        } else {
                            room.otherAvatarUrl?.takeIf { it.isNotBlank() } ?: existingPeer?.avatarUri
                        }
                        val updatedPeer = (existingPeer ?: UserProfileEntity(
                            id = room.otherUserId,
                            email = "",
                            username = if (room.otherPeerDeleted) "" else room.otherUsername.orEmpty(),
                            displayName = if (room.otherPeerDeleted) com.example.data.remote.SupabaseChatService.DELETED_ACCOUNT_LABEL else room.name,
                            avatarUri = resolvedPeerAvatar
                        )).copy(
                            username = if (room.otherPeerDeleted) "" else (room.otherUsername?.takeIf { it.isNotBlank() } ?: existingPeer?.username.orEmpty()),
                            displayName = if (room.otherPeerDeleted) {
                                com.example.data.remote.SupabaseChatService.DELETED_ACCOUNT_LABEL
                            } else {
                                room.name.takeIf { it.isNotBlank() } ?: existingPeer?.displayName ?: "Chat"
                            },
                            avatarUri = resolvedPeerAvatar,
                            isSavedContact = existingPeer?.isSavedContact ?: false
                        )
                        if (updatedPeer != existingPeer) {
                            profilesToUpsert.add(updatedPeer)
                            existingProfilesById[updatedPeer.id] = updatedPeer
                        }
                    }

                    val existingConv = existingConvsById[room.roomId]
                    val participantCsv = if (room.isChannel) {
                        // Never persist follower IDs for channels; keep only self tokens so followed channels appear in Chats.
                        listOfNotNull(
                            currentUserId.takeIf { it.isNotBlank() },
                            jwtSub?.takeIf { it.isNotBlank() }
                        ).distinctBy { it.lowercase() }.joinToString(",")
                    } else if (room.isGroup) {
                        val groupMembers = payload.memberIdsByRoom[room.roomId].orEmpty()
                        buildList {
                            if (currentUserId.isNotBlank()) add(currentUserId)
                            jwtSub?.takeIf { it.isNotBlank() }?.let(::add)
                            addAll(groupMembers)
                        }.distinctBy { it.lowercase() }.joinToString(",")
                    } else {
                        listOfNotNull(
                            currentUserId.takeIf { it.isNotBlank() },
                            jwtSub?.takeIf { it.isNotBlank() },
                            room.otherUserId?.takeIf { it.isNotBlank() }
                        ).distinctBy { it.lowercase() }.joinToString(",")
                    }
                    val isGroupOrChannel = room.isGroup || room.isChannel
                    val existingIsSelfNamed = existingConv != null && !isGroupOrChannel &&
                        selfLabels.contains(existingConv.name.trim().removePrefix("@").lowercase())
                    val resolvedName = if (room.otherPeerDeleted && !isGroupOrChannel) {
                        com.example.data.remote.SupabaseChatService.DELETED_ACCOUNT_LABEL
                    } else {
                        room.name
                            .takeIf {
                                it.isNotBlank() &&
                                    !it.equals("Chat", ignoreCase = true) &&
                                    (isGroupOrChannel || !selfLabels.contains(it.trim().removePrefix("@").lowercase()))
                            }
                            ?: existingConv?.name?.takeIf { !existingIsSelfNamed }
                            ?: room.otherUsername?.takeIf { it.isNotBlank() }
                            ?: if (room.isChannel) "Channel" else "Chat"
                    }
                    val resolvedConvAvatar = if (!isGroupOrChannel && room.otherPeerDeleted) {
                        null
                    } else if (!isGroupOrChannel && room.otherAvatarLoaded) {
                        room.otherAvatarUrl
                    } else {
                        room.otherAvatarUrl?.takeIf { it.isNotBlank() } ?: existingConv?.avatarUri
                    }

                    val roomMessages = payload.messagesByRoom[room.roomId].orEmpty()
                    val serverSelfReadAt = payload.selfLastReadByRoom[room.roomId] ?: room.myLastReadAtMillis
                    val localSelfReadAt = latestSelfLastReadByRoom[room.roomId]
                    val effectiveSelfReadAt = listOfNotNull(serverSelfReadAt, localSelfReadAt).maxOrNull()
                    if (effectiveSelfReadAt != null) {
                        recordSelfReadTimestamp(room.roomId, effectiveSelfReadAt)
                    }

                    // Batch map messages for this room before computing final preview/unread
                    if (roomMessages.isNotEmpty()) {
                        val memberLastReadAt = payload.peerLastReadByRoom[room.roomId]
                        val latestPeerMsgAt = if (!room.isGroup) {
                            roomMessages
                                .filter { it.senderId.isNotBlank() && !selfIds.contains(it.senderId.trim().lowercase()) }
                                .maxOfOrNull { it.createdAtMillis }
                        } else null
                        val effectivePeerReadAt = listOfNotNull(memberLastReadAt, latestPeerMsgAt).maxOrNull()

                        val msgById = roomMessages.associateBy { it.id }
                        roomMessages.forEach { dto ->
                            val isMine = selfIds.contains(dto.senderId.trim().lowercase())
                            val existingMsg = existingMsgsById[dto.id]
                            val senderProfile = existingProfilesById[dto.senderId]
                            val replyTarget = dto.replyTo?.let { msgById[it] }
                            val replyLocal = if (replyTarget == null) dto.replyTo?.let { existingMsgsById[it] } else null
                            val inferredRead = isMine && effectivePeerReadAt != null && dto.createdAtMillis <= effectivePeerReadAt
                            val mergedStatus = mergeDeliveryStatus(
                                existingMsg?.deliveryStatus,
                                if (inferredRead) "READ" else dto.deliveryStatus
                            )
                            val resolvedSenderName = when {
                                room.isChannel -> resolvedName
                                isMine -> "You"
                                else -> senderProfile?.displayName?.ifBlank { senderProfile.username }
                                    ?: if (room.isGroup) "Member" else resolvedName
                            }
                            val resolvedReplySender = replyLocal?.senderName ?: replyTarget?.let {
                                when {
                                    room.isChannel -> resolvedName
                                    selfIds.contains(it.senderId.trim().lowercase()) -> "You"
                                    else -> {
                                        val rProf = existingProfilesById[it.senderId]
                                        rProf?.displayName?.ifBlank { rProf.username }
                                            ?: if (room.isGroup) "Member" else resolvedName
                                    }
                                }
                            }
                            messagesToUpsert.add(
                                MessageEntity(
                                    id = dto.id,
                                    conversationId = dto.roomId,
                                    senderId = dto.senderId,
                                    senderName = resolvedSenderName,
                                    senderAvatarColor = senderProfile?.avatarColor?.takeIf { it != "#00A859" } ?: "#0066E6",
                                    content = dto.body,
                                    messageType = if (dto.isDeleted) "DELETED" else dto.messageType,
                                    mediaUri = when {
                                        dto.messageType == "VOICE" && !dto.audioPath.isNullOrBlank() -> dto.audioPath
                                        (dto.messageType == "IMAGE" || dto.messageType == "FILE") && !dto.mediaPath.isNullOrBlank() -> dto.mediaPath
                                        else -> existingMsg?.mediaUri
                                    },
                                    voiceDurationSec = if (dto.voiceDurationSec > 0) dto.voiceDurationSec else (existingMsg?.voiceDurationSec ?: 0),
                                    waveformCsv = dto.waveformCsv.ifBlank { existingMsg?.waveformCsv.orEmpty() },
                                    replyToMessageId = dto.replyTo,
                                    replyToSenderName = resolvedReplySender,
                                    replyToPreview = replyTarget?.body ?: replyLocal?.content,
                                    deliveryStatus = mergedStatus,
                                    createdAtMillis = dto.createdAtMillis
                                )
                            )
                        }
                        if (effectivePeerReadAt != null) {
                            readUpToUpdates.add(room.roomId to effectivePeerReadAt)
                        }
                    }

                    // Keep the newest preview across incremental edits/deletes vs existing cached conversation
                    val isOlderEdit = payload.isIncremental &&
                        existingConv != null &&
                        room.lastMessageCreatedAtMillis < existingConv.lastMessageTimestamp
                    val finalLastText = when {
                        isOlderEdit -> existingConv!!.lastMessageText
                        room.lastMessageBody.isNotBlank() -> room.lastMessageBody
                        room.isChannel -> "Channel created"
                        room.isGroup -> "Group created"
                        else -> "Message"
                    }
                    val finalLastTs = if (isOlderEdit) existingConv!!.lastMessageTimestamp else room.lastMessageCreatedAtMillis
                    val latestRoomMsg = roomMessages.maxByOrNull { it.createdAtMillis }
                    val finalLastSenderName = when {
                        isOlderEdit -> existingConv!!.lastMessageSenderName
                        room.isChannel -> resolvedName
                        latestRoomMsg != null -> {
                            if (selfIds.contains(latestRoomMsg.senderId.trim().lowercase())) {
                                "You"
                            } else {
                                existingProfilesById[latestRoomMsg.senderId]?.displayName?.ifBlank {
                                    existingProfilesById[latestRoomMsg.senderId]?.username.orEmpty()
                                }?.ifBlank { null } ?: if (room.isGroup) "Member" else ""
                            }
                        }
                        else -> existingConv?.lastMessageSenderName.orEmpty()
                    }

                    val exactUnread = payload.exactUnreadCountsByRoom[room.roomId]
                    val computedUnread = when {
                        exactUnread != null -> exactUnread
                        !payload.isIncremental && roomMessages.isNotEmpty() -> {
                            com.example.data.remote.SupabaseChatService.computeUnreadCount(
                                messages = roomMessages,
                                selfIds = selfIds,
                                myLastReadAtMillis = effectiveSelfReadAt
                            )
                        }
                        else -> room.unreadCount
                    }

                    conversationsToUpsert.add(
                        (existingConv ?: ConversationEntity(
                            id = room.roomId,
                            name = resolvedName,
                            isGroup = room.isGroup,
                            avatarColor = "#0066E6",
                            avatarUri = resolvedConvAvatar,
                            participantIdsCsv = participantCsv
                        )).copy(
                            name = resolvedName,
                            isGroup = room.isGroup,
                            avatarColor = if (existingConv == null || existingConv.avatarColor == "#00A859") "#0066E6" else existingConv.avatarColor,
                            avatarUri = resolvedConvAvatar,
                            participantIdsCsv = participantCsv.ifBlank { existingConv?.participantIdsCsv.orEmpty() },
                            lastMessageText = finalLastText,
                            lastMessageSenderName = finalLastSenderName,
                            lastMessageTimestamp = finalLastTs,
                            unreadCount = computedUnread
                        )
                    )
                }

                if (profilesToUpsert.isNotEmpty()) {
                    dao.upsertProfiles(profilesToUpsert)
                }
                if (conversationsToUpsert.isNotEmpty()) {
                    dao.upsertConversations(conversationsToUpsert)
                }
                if (messagesToUpsert.isNotEmpty()) {
                    dao.upsertMessages(messagesToUpsert)
                }
                readUpToUpdates.forEach { (rid, peerReadAt) ->
                    selfIds.forEach { uid ->
                        dao.markOutgoingMessagesAsReadUpTo(rid, uid, peerReadAt)
                    }
                }

                // After incremental updates/deletes, recompute unread count from full local Room state
                if (payload.isIncremental && rooms.isNotEmpty()) {
                    rooms.forEach { room ->
                        recomputeUnreadCountForRoom(room.roomId, selfIds)
                    }
                }

                if (context != null && currentUserId.isNotBlank()) {
                    payload.hasMoreOlderByRoom.forEach { (rid, hasMore) ->
                        com.example.util.SyncCursorStore.setRoomHasMoreOlder(context, currentUserId, rid, hasMore)
                    }
                    if (payload.latestCursorMillis > 0L) {
                        com.example.util.SyncCursorStore.setRoomsLastSyncMillis(
                            context,
                            currentUserId,
                            payload.latestCursorMillis
                        )
                    }
                }
            }
        }
        res.map { it.rooms.size }
    }

    suspend fun clearCachedChatsForSignOut(context: android.content.Context? = null, userId: String? = null) =
        withContext(Dispatchers.IO) {
            latestSelfLastReadByRoom.clear()
            if (context != null) {
                com.example.util.SyncCursorStore.clearForUser(context, userId)
            }
            dao.clearAllMessages()
            dao.clearAllConversations()
            dao.clearAllStatuses()
            dao.clearAllProfiles()
        }

    private suspend fun persistFetchedRoomMessages(
        roomId: String,
        currentUserId: String,
        rows: List<com.example.data.remote.ChatMessageRowDto>,
        memberLastReadAt: Long?
    ): Set<String> {
        if (rows.isEmpty()) return emptySet()
        val conv = dao.getConversationById(roomId)
        val isGroup = conv?.isGroup == true
        val latestPeerMsgAt = if (!isGroup) {
            rows.filter { it.senderId.isNotBlank() && !it.senderId.equals(currentUserId, ignoreCase = true) }
                .maxOfOrNull { it.createdAtMillis }
        } else null
        val effectivePeerReadAt = listOfNotNull(memberLastReadAt, latestPeerMsgAt).maxOrNull()

        val msgIds = rows.map { it.id }.distinct()
        val replyIds = rows.mapNotNull { it.replyTo }.distinct()
        val senderIds = rows.map { it.senderId }.filter { it.isNotBlank() }.distinct()
        val existingMsgsById = (msgIds + replyIds).distinct()
            .chunked(200)
            .flatMap { dao.getMessagesByIds(it) }
            .associateBy { it.id }
        val senderProfilesById = if (senderIds.isEmpty()) mutableMapOf() else {
            senderIds.chunked(200)
                .flatMap { dao.getProfilesByIds(it) }
                .associateBy { it.id }
                .toMutableMap()
        }
        if (isGroup && !com.example.data.remote.SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            val missingSenderIds = senderIds.filter {
                !it.equals(currentUserId, ignoreCase = true) && !senderProfilesById.containsKey(it) &&
                    com.example.data.remote.SupabaseChatService.isUuid(it)
            }.toSet()
            if (missingSenderIds.isNotEmpty()) {
                val fetched = com.example.data.remote.SupabaseChatService.fetchProfilesByIds(missingSenderIds).getOrNull().orEmpty()
                if (fetched.isNotEmpty()) {
                    val toCache = fetched.values.map { p ->
                        UserProfileEntity(
                            id = p.id,
                            email = "",
                            username = p.username.orEmpty(),
                            displayName = p.displayName.ifBlank { p.username.orEmpty() }.ifBlank { "Member" },
                            avatarUri = p.avatarUrl
                        )
                    }
                    dao.upsertProfiles(toCache)
                    toCache.forEach { senderProfilesById[it.id] = it }
                }
            }
        }
        val rowById = rows.associateBy { it.id }

        val editedIds = mutableSetOf<String>()
        val fallbackPeerName = if (isGroup) "Member" else "User"
        val entities = rows.map { dto ->
            if (dto.isEdited) editedIds.add(dto.id)
            val isMine = dto.senderId.equals(currentUserId, ignoreCase = true)
            val existingMsg = existingMsgsById[dto.id]
            val senderProfile = senderProfilesById[dto.senderId]
            val replyLocal = dto.replyTo?.let { existingMsgsById[it] }
            val replyRemote = if (replyLocal == null) dto.replyTo?.let { rowById[it] } else null
            val inferredRead = isMine && effectivePeerReadAt != null && dto.createdAtMillis <= effectivePeerReadAt
            val mergedStatus = mergeDeliveryStatus(
                existingMsg?.deliveryStatus,
                if (inferredRead) "READ" else dto.deliveryStatus
            )
            MessageEntity(
                id = dto.id,
                conversationId = dto.roomId,
                senderId = dto.senderId,
                senderName = if (isMine) "You" else (senderProfile?.displayName?.ifBlank { senderProfile.username } ?: fallbackPeerName),
                senderAvatarColor = senderProfile?.avatarColor?.takeIf { it != "#00A859" } ?: "#0066E6",
                content = dto.body,
                messageType = if (dto.isDeleted) "DELETED" else dto.messageType,
                mediaUri = when {
                    dto.messageType == "VOICE" && !dto.audioPath.isNullOrBlank() -> dto.audioPath
                    (dto.messageType == "IMAGE" || dto.messageType == "FILE") && !dto.mediaPath.isNullOrBlank() -> dto.mediaPath
                    else -> existingMsg?.mediaUri
                },
                voiceDurationSec = if (dto.voiceDurationSec > 0) dto.voiceDurationSec else (existingMsg?.voiceDurationSec ?: 0),
                waveformCsv = dto.waveformCsv.ifBlank { existingMsg?.waveformCsv.orEmpty() },
                replyToMessageId = dto.replyTo,
                replyToSenderName = replyLocal?.senderName ?: replyRemote?.let {
                    if (it.senderId.equals(currentUserId, ignoreCase = true)) "You" else {
                        senderProfilesById[it.senderId]?.displayName?.ifBlank { senderProfilesById[it.senderId]?.username.orEmpty() }
                            ?.ifBlank { null } ?: fallbackPeerName
                    }
                },
                replyToPreview = replyLocal?.content ?: replyRemote?.body,
                deliveryStatus = mergedStatus,
                createdAtMillis = dto.createdAtMillis
            )
        }
        dao.upsertMessages(entities)
        if (effectivePeerReadAt != null) {
            dao.markOutgoingMessagesAsReadUpTo(roomId, currentUserId, effectivePeerReadAt)
        }
        refreshConversationPreview(roomId)
        return editedIds
    }

    suspend fun syncChatMessagesPageForRoom(
        roomId: String,
        currentUserId: String,
        context: android.content.Context? = null,
        pageSize: Int = com.example.data.remote.SupabaseChatService.DEFAULT_ROOM_PAGE_SIZE,
        forceFull: Boolean = false
    ): Result<RoomSyncPageOutcome> = withContext(Dispatchers.IO) {
        if (context != null) {
            com.example.data.remote.SupabaseChatService.hydrateSchemaHints(context)
        }
        val lastRoomSyncMs = if (!forceFull && context != null && currentUserId.isNotBlank()) {
            com.example.util.SyncCursorStore.getRoomLastSyncMillis(context, currentUserId, roomId)
        } else null
        val sinceIso = lastRoomSyncMs?.let { com.example.util.SyncCursorStore.toCursorIsoWithOverlap(it) }
        val isIncremental = !sinceIso.isNullOrBlank()
        val syncStartedMs = System.currentTimeMillis()

        val (res, memberLastReadAt) = kotlinx.coroutines.coroutineScope {
            val msgsDeferred = async {
                com.example.util.SyncProfiler.measure(
                    if (isIncremental) "open_room_messages_delta" else "open_room_messages_recent"
                ) {
                    com.example.data.remote.SupabaseChatService.fetchRoomMessages(
                        roomId = roomId,
                        limit = pageSize,
                        sinceIso = sinceIso
                    )
                }
            }
            val readDeferred = async {
                com.example.util.SyncProfiler.measure("open_room_peer_read") {
                    com.example.data.remote.SupabaseChatService.fetchPeerLastReadAt(roomId, currentUserId)
                }
            }
            msgsDeferred.await() to readDeferred.await()
        }

        res.map { rows ->
            val editedIds = persistFetchedRoomMessages(roomId, currentUserId, rows, memberLastReadAt)
            val hasMoreOlder = if (isIncremental) {
                if (context != null && currentUserId.isNotBlank()) {
                    com.example.util.SyncCursorStore.getRoomHasMoreOlder(context, currentUserId, roomId)
                } else false
            } else {
                rows.size >= pageSize
            }
            if (context != null && currentUserId.isNotBlank()) {
                val maxRowMs = rows.maxOfOrNull { maxOf(it.createdAtMillis, it.editedAtMillis ?: 0L) } ?: 0L
                com.example.util.SyncCursorStore.setRoomLastSyncMillis(
                    context,
                    currentUserId,
                    roomId,
                    maxOf(syncStartedMs, maxRowMs)
                )
                if (!isIncremental) {
                    com.example.util.SyncCursorStore.setRoomHasMoreOlder(context, currentUserId, roomId, hasMoreOlder)
                }
            }
            RoomSyncPageOutcome(
                rows = rows,
                hasMoreOlder = hasMoreOlder,
                isIncremental = isIncremental,
                editedIds = editedIds
            )
        }
    }

    suspend fun loadOlderMessagesForRoom(
        roomId: String,
        currentUserId: String,
        context: android.content.Context? = null,
        pageSize: Int = com.example.data.remote.SupabaseChatService.DEFAULT_ROOM_PAGE_SIZE
    ): Result<RoomSyncPageOutcome> = withContext(Dispatchers.IO) {
        val oldest = dao.getOldestMessageForConversation(roomId)
            ?: return@withContext Result.success(RoomSyncPageOutcome(emptyList(), hasMoreOlder = false, isIncremental = false, editedIds = emptySet()))
        val beforeIso = java.time.Instant.ofEpochMilli(oldest.createdAtMillis).toString()
        val res = com.example.util.SyncProfiler.measure("load_older_messages") {
            com.example.data.remote.SupabaseChatService.fetchOlderRoomMessages(
                roomId = roomId,
                beforeIso = beforeIso,
                limit = pageSize
            )
        }
        res.map { rows ->
            val editedIds = persistFetchedRoomMessages(roomId, currentUserId, rows, memberLastReadAt = null)
            val hasMoreOlder = rows.size >= pageSize
            if (context != null && currentUserId.isNotBlank()) {
                com.example.util.SyncCursorStore.setRoomHasMoreOlder(context, currentUserId, roomId, hasMoreOlder)
            }
            RoomSyncPageOutcome(
                rows = rows,
                hasMoreOlder = hasMoreOlder,
                isIncremental = false,
                editedIds = editedIds
            )
        }
    }

    suspend fun syncChatMessagesForRoom(
        roomId: String,
        currentUserId: String
    ): Result<List<com.example.data.remote.ChatMessageRowDto>> =
        syncChatMessagesPageForRoom(roomId, currentUserId).map { it.rows }

    suspend fun ensureRoomPlaceholder(
        roomId: String,
        currentUserId: String,
        peerId: String,
        peerUsername: String,
        peerDisplayName: String,
        peerAvatarUrl: String?
    ) = withContext(Dispatchers.IO) {
        val resolvedPeerName = peerDisplayName.ifBlank { peerUsername.ifBlank { "Chat" } }
        val validPeerId = peerId.trim().takeIf { com.example.data.remote.SupabaseChatService.isUuid(it) }
        if (validPeerId != null) {
            val existingPeer = dao.getProfileById(validPeerId)
            dao.upsertProfile(
                (existingPeer ?: UserProfileEntity(
                    id = validPeerId,
                    email = "",
                    username = peerUsername,
                    displayName = resolvedPeerName,
                    avatarColor = "#0066E6",
                    avatarUri = peerAvatarUrl
                )).copy(
                    username = peerUsername.ifBlank { existingPeer?.username.orEmpty() },
                    displayName = resolvedPeerName.ifBlank { existingPeer?.displayName ?: peerUsername },
                    avatarColor = if (existingPeer == null || existingPeer.avatarColor == "#00A859") "#0066E6" else existingPeer.avatarColor,
                    avatarUri = peerAvatarUrl ?: existingPeer?.avatarUri,
                    isSavedContact = true
                )
            )
        }
        val participantCsv = listOfNotNull(currentUserId.takeIf { it.isNotBlank() }, validPeerId)
            .distinct()
            .joinToString(",")
        val existingConv = dao.getConversationById(roomId)
        if (existingConv == null) {
            dao.upsertConversation(
                ConversationEntity(
                    id = roomId,
                    name = resolvedPeerName,
                    isGroup = false,
                    avatarColor = "#0066E6",
                    avatarUri = peerAvatarUrl,
                    participantIdsCsv = participantCsv,
                    lastMessageText = "",
                    lastMessageTimestamp = System.currentTimeMillis()
                )
            )
        } else if (!existingConv.isGroup) {
            // Always update cached direct-room title & peer IDs (critical when switching accounts on same device!)
            dao.upsertConversation(
                existingConv.copy(
                    name = resolvedPeerName,
                    avatarColor = if (existingConv.avatarColor == "#00A859") "#0066E6" else existingConv.avatarColor,
                    avatarUri = peerAvatarUrl ?: existingConv.avatarUri,
                    participantIdsCsv = if (validPeerId != null) participantCsv else existingConv.participantIdsCsv
                )
            )
        }
    }

    suspend fun upsertRemoteChatMessage(
        dto: com.example.data.remote.ChatMessageRowDto,
        currentUserId: String,
        currentUserName: String,
        currentUserColor: String
    ) = withContext(Dispatchers.IO) {
        val isMine = dto.senderId.equals(currentUserId, ignoreCase = true)
        val existingConv = dao.getConversationById(dto.roomId)
        if (existingConv == null) {
            val senderProfile = dao.getProfileById(dto.senderId)
            val fallbackName = if (isMine) "Chat" else (senderProfile?.displayName?.ifBlank { senderProfile.username } ?: "Chat")
            dao.upsertConversation(
                ConversationEntity(
                    id = dto.roomId,
                    name = fallbackName,
                    isGroup = false,
                    avatarColor = senderProfile?.avatarColor?.takeIf { it != "#00A859" } ?: "#0066E6",
                    participantIdsCsv = listOf(currentUserId, dto.senderId).filter { it.isNotBlank() }.distinct().joinToString(","),
                    lastMessageText = dto.body,
                    lastMessageTimestamp = dto.createdAtMillis
                )
            )
        }
        val existingMsg = dao.getMessageById(dto.id)
        val mergedStatus = mergeDeliveryStatus(existingMsg?.deliveryStatus, dto.deliveryStatus)
        val replyTarget = dto.replyTo?.let { dao.getMessageById(it) }
        var senderProfile = dao.getProfileById(dto.senderId)
        if (!isMine && senderProfile == null && com.example.data.remote.SupabaseChatService.isUuid(dto.senderId) &&
            !com.example.data.remote.SupabaseClientManager.currentAccessToken.isNullOrBlank()
        ) {
            val fetched = com.example.data.remote.SupabaseChatService.fetchMyProfile(dto.senderId).getOrNull()
            if (fetched != null) {
                val cached = UserProfileEntity(
                    id = fetched.id.ifBlank { dto.senderId },
                    email = "",
                    username = fetched.username.orEmpty(),
                    displayName = fetched.displayName.ifBlank { fetched.username.orEmpty() }.ifBlank { "Member" },
                    avatarUri = fetched.avatarUrl
                )
                dao.upsertProfile(cached)
                senderProfile = cached
            }
        }
        val fallbackSenderName = if (existingConv?.isGroup == true) "Member" else "User"
        dao.upsertMessage(
            MessageEntity(
                id = dto.id,
                conversationId = dto.roomId,
                senderId = dto.senderId,
                senderName = if (isMine) currentUserName else (senderProfile?.displayName?.ifBlank { senderProfile.username } ?: fallbackSenderName),
                senderAvatarColor = if (isMine) currentUserColor else (senderProfile?.avatarColor?.takeIf { it != "#00A859" } ?: "#0066E6"),
                content = dto.body,
                messageType = if (dto.isDeleted) "DELETED" else dto.messageType,
                mediaUri = when {
                    dto.messageType == "VOICE" && !dto.audioPath.isNullOrBlank() -> dto.audioPath
                    (dto.messageType == "IMAGE" || dto.messageType == "FILE") && !dto.mediaPath.isNullOrBlank() -> dto.mediaPath
                    else -> existingMsg?.mediaUri
                },
                voiceDurationSec = if (dto.voiceDurationSec > 0) dto.voiceDurationSec else (existingMsg?.voiceDurationSec ?: 0),
                waveformCsv = dto.waveformCsv.ifBlank { existingMsg?.waveformCsv.orEmpty() },
                replyToMessageId = dto.replyTo,
                replyToSenderName = replyTarget?.senderName,
                replyToPreview = replyTarget?.content,
                deliveryStatus = mergedStatus,
                createdAtMillis = dto.createdAtMillis
            )
        )
        // In a 1-on-1 DM, if the other person sent a message/reply, they already saw earlier outgoing messages
        val convForRead = existingConv ?: dao.getConversationById(dto.roomId)
        if (!isMine && convForRead != null && !convForRead.isGroup && currentUserId.isNotBlank()) {
            dao.markOutgoingMessagesAsReadUpTo(dto.roomId, currentUserId, dto.createdAtMillis)
        }
        refreshConversationPreview(dto.roomId)
    }

    suspend fun removeHiddenMessageLocally(messageId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getMessageById(messageId)
        dao.deleteMessageById(messageId)
        if (existing != null) {
            refreshConversationPreview(existing.conversationId)
        }
    }

    suspend fun markMessageDeletedForEveryoneLocally(messageId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getMessageById(messageId) ?: return@withContext
        dao.upsertMessage(
            existing.copy(
                content = "This message was deleted",
                messageType = "DELETED"
            )
        )
        refreshConversationPreview(existing.conversationId)
    }

    suspend fun updateMessageBodyLocally(messageId: String, newBody: String) = withContext(Dispatchers.IO) {
        val existing = dao.getMessageById(messageId) ?: return@withContext
        dao.upsertMessage(existing.copy(content = newBody.trim()))
        refreshConversationPreview(existing.conversationId)
    }

    suspend fun clearRoomLocally(roomId: String) = withContext(Dispatchers.IO) {
        recordSelfReadTimestamp(roomId, System.currentTimeMillis())
        dao.clearMessagesForConversation(roomId)
        val conv = dao.getConversationById(roomId)
        if (conv != null) {
            dao.upsertConversation(
                conv.copy(
                    lastMessageText = "",
                    unreadCount = 0
                )
            )
        }
    }

    suspend fun refreshConversationPreview(roomId: String) = withContext(Dispatchers.IO) {
        val conv = dao.getConversationById(roomId) ?: return@withContext
        val msgs = dao.getMessagesForConversationOnce(roomId)
        if (msgs.isEmpty()) {
            dao.upsertConversation(
                conv.copy(
                    lastMessageText = if (conv.isGroup) "Group created" else "",
                    lastMessageSenderName = if (conv.isGroup) "" else conv.lastMessageSenderName,
                    unreadCount = 0
                )
            )
        } else {
            val latest = msgs.maxByOrNull { it.createdAtMillis } ?: return@withContext
            dao.upsertConversation(
                conv.copy(
                    lastMessageText = when {
                        latest.messageType == "DELETED" -> "This message was deleted"
                        latest.messageType == "VOICE" -> "🎙️ Voice message (${com.example.util.DateUtils.formatDurationSeconds(latest.voiceDurationSec)})"
                        latest.messageType == "IMAGE" -> "📷 ${latest.content.ifBlank { "Photo" }}"
                        latest.messageType == "FILE" -> "📎 ${latest.content.ifBlank { "File" }}"
                        else -> latest.content
                    },
                    lastMessageTimestamp = latest.createdAtMillis,
                    lastMessageSenderName = latest.senderName,
                    lastMessageType = latest.messageType
                )
            )
        }
    }
}
