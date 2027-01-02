package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.StatusStoryEntity
import com.example.data.local.UserProfileEntity
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.SupabaseAuthRegistry
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.assist.ChatAssistMessage
import com.example.data.repository.ChatAssistRepository
import com.example.data.repository.ChatAssistResult
import com.example.data.repository.UserPreferencesRepository
import com.example.data.repository.UserSessionPrefs
import com.example.data.repository.VibeChatRepository
import com.example.data.remote.CallRowDto
import com.example.data.remote.RealtimeCallEvent
import com.example.data.remote.RealtimeConnectionState
import com.example.data.remote.SupabaseCallService
import com.example.data.remote.SupabaseChatService
import com.example.data.remote.SupabaseSessionManager
import com.example.data.remote.TokenRefreshResult
import com.example.ui.screens.ActiveCallUiState
import com.example.ui.screens.CallPhase
import com.example.util.CallHistoryCache
import com.example.util.CallHistoryHelper
import com.example.util.HardwareVaultManager
import com.example.util.LiveKitCallManager
import com.example.util.ProfilePictureManager
import com.example.util.SyncCursorStore
import com.example.util.SyncProfiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class ChatFilterType(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    GROUPS("Groups"),
    DIRECT("Direct"),
    COMMUNITIES("Communities"),
    CHANNELS("Channels")
}

enum class ContactFilterType(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    RECENT("Recent")
}

data class GroupedStatusUser(
    val userId: String,
    val userName: String,
    val userHandle: String,
    val userAvatarColor: String,
    val userAvatarUri: String? = null,
    val stories: List<StatusStoryEntity>,
    val hasUnviewed: Boolean
)

data class UploadingMediaItem(
    val id: String,
    val roomId: String,
    val displayName: String,
    val messageType: String // "IMAGE" or "FILE"
)

data class FailedMediaSend(
    val id: String,
    val roomId: String,
    val localFilePath: String,
    val mimeType: String,
    val displayName: String,
    val caption: String,
    val messageType: String, // "IMAGE" or "FILE"
    val replyToId: String?,
    val errorMessage: String
)

class VibeChatViewModel(
    private val appContext: Context,
    private val repository: VibeChatRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val chatAssistRepository: ChatAssistRepository
) : ViewModel() {

    val sessionState: StateFlow<UserSessionPrefs> = prefsRepository.sessionFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = UserSessionPrefs()
        )

    // --- AI Chat Assist States ---
    private val _spellCheckState = MutableStateFlow<SpellCheckState>(SpellCheckState.Idle)
    val spellCheckState: StateFlow<SpellCheckState> = _spellCheckState.asStateFlow()

    private val _smartRepliesState = MutableStateFlow<SmartRepliesState>(SmartRepliesState.Idle)
    val smartRepliesState: StateFlow<SmartRepliesState> = _smartRepliesState.asStateFlow()

    private val _rewriteState = MutableStateFlow<RewriteState>(RewriteState.Idle)
    val rewriteState: StateFlow<RewriteState> = _rewriteState.asStateFlow()

    private val _translateState = MutableStateFlow<TranslateState>(TranslateState.Idle)
    val translateState: StateFlow<TranslateState> = _translateState.asStateFlow()

    private val _addWordState = MutableStateFlow<AddWordState>(AddWordState.Idle)
    val addWordState: StateFlow<AddWordState> = _addWordState.asStateFlow()

    private var spellCheckJob: Job? = null
    private var smartRepliesJob: Job? = null
    private var rewriteJob: Job? = null
    private var translateJob: Job? = null

    private val _vaultConfig = MutableStateFlow(HardwareVaultManager.VaultConfig())
    val vaultConfig: StateFlow<HardwareVaultManager.VaultConfig> = _vaultConfig.asStateFlow()

    private val _chatSearchQuery = MutableStateFlow("")
    val chatSearchQuery: StateFlow<String> = _chatSearchQuery.asStateFlow()

    private var searchChatPeopleJob: Job? = null
    private val _chatPeopleSearchResults = MutableStateFlow<List<UserProfileEntity>>(emptyList())
    val chatPeopleSearchResults: StateFlow<List<UserProfileEntity>> = _chatPeopleSearchResults.asStateFlow()

    private val _selectedChatFilter = MutableStateFlow(ChatFilterType.ALL)
    val selectedChatFilter: StateFlow<ChatFilterType> = _selectedChatFilter.asStateFlow()

    private val _contactSearchQuery = MutableStateFlow("")
    val contactSearchQuery: StateFlow<String> = _contactSearchQuery.asStateFlow()

    private var searchSupabaseJob: Job? = null
    private val _supabaseSearchResults = MutableStateFlow<List<UserProfileEntity>>(emptyList())
    val supabaseSearchResults: StateFlow<List<UserProfileEntity>> = _supabaseSearchResults.asStateFlow()

    private val _selectedContactFilter = MutableStateFlow(ContactFilterType.ALL)
    val selectedContactFilter: StateFlow<ContactFilterType> = _selectedContactFilter.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _activeConversationMessages = MutableStateFlow<List<MessageEntity>>(emptyList())
    val activeConversationMessages: StateFlow<List<MessageEntity>> = _activeConversationMessages.asStateFlow()

    private val _activeConversation = MutableStateFlow<ConversationEntity?>(null)
    val activeConversation: StateFlow<ConversationEntity?> = _activeConversation.asStateFlow()

    private val _replyingToMessage = MutableStateFlow<MessageEntity?>(null)
    val replyingToMessage: StateFlow<MessageEntity?> = _replyingToMessage.asStateFlow()

    private val _bannerNotification = MutableStateFlow<String?>(null)
    val bannerNotification: StateFlow<String?> = _bannerNotification.asStateFlow()

    private val _googleAuthError = MutableStateFlow<String?>(null)
    val googleAuthError: StateFlow<String?> = _googleAuthError.asStateFlow()

    private val _uploadingMediaItems = MutableStateFlow<List<UploadingMediaItem>>(emptyList())
    val uploadingMediaItems: StateFlow<List<UploadingMediaItem>> = _uploadingMediaItems.asStateFlow()

    private val _failedMediaSends = MutableStateFlow<List<FailedMediaSend>>(emptyList())
    val failedMediaSends: StateFlow<List<FailedMediaSend>> = _failedMediaSends.asStateFlow()

    private val _isAuthLoading = MutableStateFlow(false)
    val isAuthLoading: StateFlow<Boolean> = _isAuthLoading.asStateFlow()

    private val _isSyncingCloud = MutableStateFlow(false)
    val isSyncingCloud: StateFlow<Boolean> = _isSyncingCloud.asStateFlow()

    private val _isDeletingAccount = MutableStateFlow(false)
    val isDeletingAccount: StateFlow<Boolean> = _isDeletingAccount.asStateFlow()

    private val _deleteAccountError = MutableStateFlow<String?>(null)
    val deleteAccountError: StateFlow<String?> = _deleteAccountError.asStateFlow()

    // --- Supabase Chat Exact Contract States ---
    private val realtimeClient = com.example.data.remote.SupabaseRealtimeClient()
    val onlineUserIds: StateFlow<Set<String>> = realtimeClient.onlineUserIds
    val typingByRoom: StateFlow<Map<String, Set<String>>> = realtimeClient.typingByRoom

    private val _needsUsernameSetup = MutableStateFlow(false)
    val needsUsernameSetup: StateFlow<Boolean> = _needsUsernameSetup.asStateFlow()

    private val _usernameSetupError = MutableStateFlow<String?>(null)
    val usernameSetupError: StateFlow<String?> = _usernameSetupError.asStateFlow()

    private val _exactUserSearchState = MutableStateFlow<com.example.ui.components.ExactUserSearchState>(
        com.example.ui.components.ExactUserSearchState.Idle
    )
    val exactUserSearchState: StateFlow<com.example.ui.components.ExactUserSearchState> = _exactUserSearchState.asStateFlow()

    private val _isStartingExactChat = MutableStateFlow(false)
    val isStartingExactChat: StateFlow<Boolean> = _isStartingExactChat.asStateFlow()

    private val _blockedUserIds = MutableStateFlow<Set<String>>(emptySet())
    val blockedUserIds: StateFlow<Set<String>> = _blockedUserIds.asStateFlow()

    private val _editedMessageIds = MutableStateFlow<Set<String>>(emptySet())
    val editedMessageIds: StateFlow<Set<String>> = _editedMessageIds.asStateFlow()

    private val _isStatusLoading = MutableStateFlow(false)
    val isStatusLoading: StateFlow<Boolean> = _isStatusLoading.asStateFlow()

    private val _isPostingStatus = MutableStateFlow(false)
    val isPostingStatus: StateFlow<Boolean> = _isPostingStatus.asStateFlow()

    private val _statusError = MutableStateFlow<String?>(null)
    val statusError: StateFlow<String?> = _statusError.asStateFlow()

    private val _statusViewersById = MutableStateFlow<Map<String, List<com.example.data.remote.StatusViewDto>>>(emptyMap())
    val statusViewersById: StateFlow<Map<String, List<com.example.data.remote.StatusViewDto>>> = _statusViewersById.asStateFlow()

    private val _isStatusViewersLoading = MutableStateFlow(false)
    val isStatusViewersLoading: StateFlow<Boolean> = _isStatusViewersLoading.asStateFlow()

    private val _statusViewersError = MutableStateFlow<String?>(null)
    val statusViewersError: StateFlow<String?> = _statusViewersError.asStateFlow()

    private val hiddenMessageIds = mutableSetOf<String>()
    private var typingIdleJob: Job? = null
    private var sessionInitJob: Job? = null
    private var chatRefreshJob: Job? = null
    private var proactiveRefreshJob: Job? = null
    private var sessionMaxAgeJob: Job? = null
    @Volatile private var pendingSessionExpirySignOut: Boolean = false
    private val _loginNotice = MutableStateFlow<String?>(null)
    val loginNotice: StateFlow<String?> = _loginNotice.asStateFlow()
    @Volatile private var activeSessionEpoch: Long = 0L
    private var lastChatSyncAttemptMillis: Long = 0L
    private var realtimeEventsJob: Job? = null
    private var roomEventsJob: Job? = null
    private var roomSyncDebounceJob: Job? = null
    private var callEventsJob: Job? = null
    private var statusEventsJob: Job? = null
    private var statusReactionEventsJob: Job? = null
    private var callPeerStateJob: Job? = null
    private var readReceiptsJob: Job? = null
    private var callTimerJob: Job? = null
    private var callTimeoutJob: Job? = null
    private var callAutoDismissJob: Job? = null
    private var isCurrentCallCaller: Boolean = false
    @Volatile private var hasGroupCallBeenAnswered: Boolean = false
    private val declinedGroupCallIds = mutableSetOf<String>()

    private val _directoryProfiles = MutableStateFlow<List<com.example.data.remote.ChatProfileDto>>(emptyList())
    val directoryProfiles: StateFlow<List<com.example.data.remote.ChatProfileDto>> = _directoryProfiles.asStateFlow()

    private val _isLoadingDirectoryProfiles = MutableStateFlow(false)
    val isLoadingDirectoryProfiles: StateFlow<Boolean> = _isLoadingDirectoryProfiles.asStateFlow()

    private val _isCreatingGroup = MutableStateFlow(false)
    val isCreatingGroup: StateFlow<Boolean> = _isCreatingGroup.asStateFlow()

    private val _communities = MutableStateFlow<List<com.example.data.remote.CommunityDto>>(emptyList())
    val communities: StateFlow<List<com.example.data.remote.CommunityDto>> = _communities.asStateFlow()

    private val _isLoadingCommunities = MutableStateFlow(false)
    val isLoadingCommunities: StateFlow<Boolean> = _isLoadingCommunities.asStateFlow()

    private val _activeCommunityDetail = MutableStateFlow<com.example.data.remote.CommunityDetailPayload?>(null)
    val activeCommunityDetail: StateFlow<com.example.data.remote.CommunityDetailPayload?> = _activeCommunityDetail.asStateFlow()

    private val _isLoadingCommunityDetail = MutableStateFlow(false)
    val isLoadingCommunityDetail: StateFlow<Boolean> = _isLoadingCommunityDetail.asStateFlow()

    private val _isSubmittingCommunityAction = MutableStateFlow(false)
    val isSubmittingCommunityAction: StateFlow<Boolean> = _isSubmittingCommunityAction.asStateFlow()

    private val _announcementRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val announcementRoomIds: StateFlow<Set<String>> = _announcementRoomIds.asStateFlow()

    private val _adminAnnouncementRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val adminAnnouncementRoomIds: StateFlow<Set<String>> = _adminAnnouncementRoomIds.asStateFlow()

    private val _channels = MutableStateFlow<List<com.example.data.remote.ChannelDto>>(emptyList())
    val channels: StateFlow<List<com.example.data.remote.ChannelDto>> = _channels.asStateFlow()

    private val _channelRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val channelRoomIds: StateFlow<Set<String>> = _channelRoomIds.asStateFlow()

    private val _adminChannelRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val adminChannelRoomIds: StateFlow<Set<String>> = _adminChannelRoomIds.asStateFlow()

    private val _isLoadingChannels = MutableStateFlow(false)
    val isLoadingChannels: StateFlow<Boolean> = _isLoadingChannels.asStateFlow()

    private val _channelSearchQuery = MutableStateFlow("")
    val channelSearchQuery: StateFlow<String> = _channelSearchQuery.asStateFlow()

    private val _channelSearchResults = MutableStateFlow<List<com.example.data.remote.ChannelDto>>(emptyList())
    val channelSearchResults: StateFlow<List<com.example.data.remote.ChannelDto>> = _channelSearchResults.asStateFlow()

    private val _isSearchingChannels = MutableStateFlow(false)
    val isSearchingChannels: StateFlow<Boolean> = _isSearchingChannels.asStateFlow()

    private val _isSubmittingChannelAction = MutableStateFlow(false)
    val isSubmittingChannelAction: StateFlow<Boolean> = _isSubmittingChannelAction.asStateFlow()

    val liveKitCallManager = LiveKitCallManager(appContext)
    private val _callState = MutableStateFlow(ActiveCallUiState())
    val callState: StateFlow<ActiveCallUiState> = _callState.asStateFlow()

    private val _callHistory = MutableStateFlow<List<CallRowDto>>(emptyList())
    val callHistory: StateFlow<List<CallRowDto>> = _callHistory.asStateFlow()

    private val _hasMoreOlderByRoom = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val hasMoreOlderByRoom: StateFlow<Map<String, Boolean>> = _hasMoreOlderByRoom.asStateFlow()

    private val _loadingOlderRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingOlderRoomIds: StateFlow<Set<String>> = _loadingOlderRoomIds.asStateFlow()

    private var messagesJob: Job? = null
    private var conversationJob: Job? = null

    val allVisibleConversations: StateFlow<List<ConversationEntity>> = combine(
        repository.conversationsFlow,
        sessionState
    ) { conversations, session ->
        val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val jwtSub = session.accessToken
            ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
            .orEmpty()
        val selfTokens = setOf(session.userId, session.email, myCanonical, jwtSub)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()

        conversations.filter { conv ->
            val participantsLower = conv.participantIds().map { it.trim().lowercase() }
            val convIdLower = conv.id.lowercase()
            val isUserParticipant =
                participantsLower.any { selfTokens.contains(it) } ||
                selfTokens.any { convIdLower.contains(it) } ||
                convIdLower.startsWith("conv_self_")

            isUserParticipant && conv.lastMessageText.isNotBlank()
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val totalUnreadCount: StateFlow<Int> = combine(allVisibleConversations) { arr ->
        arr[0].sumOf { it.unreadCount }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val filteredConversations: StateFlow<List<ConversationEntity>> = combine(
        allVisibleConversations,
        _chatSearchQuery,
        _selectedChatFilter,
        _callHistory,
        _channelRoomIds
    ) { conversations, query, filter, calls, channelIds ->
        val selfIds = resolveSelfCallIds(sessionState.value)
        val filtered = conversations.filter { conv ->
            val matchesQuery = query.isBlank() ||
                conv.name.contains(query, ignoreCase = true) ||
                conv.lastMessageText.contains(query, ignoreCase = true)
            val isChannel = channelIds.contains(conv.id)
            val matchesFilter = when (filter) {
                ChatFilterType.ALL -> true
                ChatFilterType.UNREAD -> conv.unreadCount > 0
                ChatFilterType.GROUPS -> conv.isGroup && !isChannel
                ChatFilterType.DIRECT -> !conv.isGroup && !isChannel
                ChatFilterType.COMMUNITIES -> false
                ChatFilterType.CHANNELS -> false
            }
            matchesQuery && matchesFilter
        }
        if (calls.isEmpty() || selfIds.isEmpty()) {
            filtered
        } else {
            val nowMs = System.currentTimeMillis()
            filtered.sortedWith(
                compareByDescending<ConversationEntity> { it.isPinned }
                    .thenByDescending { conv ->
                        if (conv.isGroup) conv.lastMessageTimestamp
                        else {
                            val peerIds = conv.participantIds()
                                .map { it.trim().lowercase() }
                                .filter { it.isNotBlank() && !selfIds.contains(it) }
                                .toSet()
                            val latestCallTs = CallHistoryHelper.latestCallForPeer(calls, selfIds, peerIds, nowMs)
                                ?.timestampMillis ?: 0L
                            maxOf(conv.lastMessageTimestamp, latestCallTs)
                        }
                    }
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val allProfiles: StateFlow<List<UserProfileEntity>> = repository.allProfilesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val allContacts: StateFlow<List<UserProfileEntity>> = repository.contactsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val latestMessageStatuses: StateFlow<Map<String, com.example.data.local.LatestMessageStatus>> =
        repository.latestMessageStatusesFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyMap()
            )

    val filteredContacts: StateFlow<List<UserProfileEntity>> = combine(
        repository.contactsFlow,
        _contactSearchQuery,
        _selectedContactFilter,
        sessionState
    ) { contacts, query, filter, session ->
        contacts
            .filter { it.id != session.userId }
            .filter { contact ->
                val matchesQuery = query.isBlank() ||
                    contact.displayName.contains(query, ignoreCase = true) ||
                    contact.username.contains(query, ignoreCase = true) ||
                    contact.email.contains(query, ignoreCase = true)
                val matchesFilter = when (filter) {
                    ContactFilterType.ALL -> true
                    ContactFilterType.ONLINE -> contact.isOnline
                    ContactFilterType.RECENT -> true
                }
                matchesQuery && matchesFilter
            }
            .let { list ->
                if (filter == ContactFilterType.RECENT) list.sortedByDescending { it.lastSeenMillis }
                else list
            }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val groupedStatuses: StateFlow<List<GroupedStatusUser>> = combine(
        repository.observeActiveStatuses(),
        sessionState,
        repository.allProfilesFlow,
        _blockedUserIds
    ) { stories, session, profiles, blockedIds ->
        val profileAvatarMap = profiles.associate { it.id.trim().lowercase() to it.avatarUri }

        val myId = session.userId
        val myEmail = session.email.lowercase()
        val myHandle = session.username.lowercase().removePrefix("@")
        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(myId, myEmail)
        val now = System.currentTimeMillis()

        // Supabase RLS enforces visibility (owner + 1-on-1 chat contacts, excluding bilateral blocks,
        // unexpired within 24 hours). Apply defensive client-side expiry and block filtering as well.
        val filteredStories = stories.filter { story ->
            story.expiresAtMillis > now && !blockedIds.contains(story.userId)
        }

        filteredStories
            .groupBy { it.userId }
            .map { (uid, userStories) ->
                val sorted = userStories.sortedBy { it.createdAtMillis }
                val first = sorted.first()
                val isMe = uid == myId || uid == "user_me" || uid == myCanonical || (myEmail.isNotBlank() && uid.equals(myEmail, ignoreCase = true))
                val avatar = if (isMe) session.avatarUri else profileAvatarMap[uid.trim().lowercase()]
                GroupedStatusUser(
                    userId = uid,
                    userName = if (isMe) "My Status" else first.userName,
                    userHandle = first.userHandle,
                    userAvatarColor = first.userAvatarColor,
                    userAvatarUri = avatar,
                    stories = sorted,
                    hasUnviewed = sorted.any { !it.isViewedByMe && !isMe }
                )
            }
            .sortedByDescending { it.stories.maxOfOrNull { s -> s.createdAtMillis } ?: 0L }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val starredMessages: StateFlow<List<MessageEntity>> = repository.starredMessagesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    init {
        SupabaseSessionManager.configure(
            refreshTokenLoader = {
                sessionState.value.refreshToken?.takeIf { it.isNotBlank() }
            },
            onTokensRefreshed = { newAccess, newRefresh ->
                viewModelScope.launch {
                    prefsRepository.updateAccessToken(newAccess, newRefresh)
                    realtimeClient.updateAccessToken(newAccess)
                    scheduleProactiveTokenRefresh(newAccess)
                }
            },
            onSessionExpired = { reason ->
                viewModelScope.launch {
                    if (sessionState.value.isLoggedIn) {
                        signOut(context = null, bannerMessage = reason)
                    }
                }
            }
        )
        viewModelScope.launch(Dispatchers.IO) {
            SupabaseChatService.hydrateSchemaHints(appContext)
            _vaultConfig.value = SupabaseClientManager.initializeFromVault(appContext)
            val prefs = prefsRepository.sessionFlow.first()
            if (prefs.isLoggedIn && prefs.userId.isNotBlank()) {
                val now = System.currentTimeMillis()
                val effectiveSignedInAt = if (prefs.signedInAtMillis > 0L) {
                    prefs.signedInAtMillis
                } else {
                    prefsRepository.ensureSignedInAtMillis(now)
                }
                if (SupabaseSessionManager.isSessionMaxAgeExceeded(effectiveSignedInAt, now)) {
                    _loginNotice.value = SupabaseSessionManager.SESSION_EXPIRED_MESSAGE
                    signOut(context = appContext, bannerMessage = SupabaseSessionManager.SESSION_EXPIRED_MESSAGE)
                    return@launch
                }
                scheduleSessionMaxAgeTimer(effectiveSignedInAt)
                repository.purgeAllMockData(prefs.userId, prefs.email)
                SupabaseSessionManager.setSessionTokens(prefs.accessToken, prefs.refreshToken)
                // Proactively refresh right away on cold launch if token expired overnight
                if (!prefs.refreshToken.isNullOrBlank() && SupabaseSessionManager.isTokenExpiringSoon(prefs.accessToken)) {
                    SupabaseSessionManager.ensureFreshAccessToken(forceRefresh = false)
                }
                val activeAccess = SupabaseClientManager.currentAccessToken ?: prefs.accessToken
                scheduleProactiveTokenRefresh(activeAccess)
                _callHistory.value = CallHistoryCache.load(appContext, prefs.userId)
                repository.ensureSeededForUser(
                    userId = prefs.userId,
                    email = prefs.email,
                    displayName = prefs.displayName,
                    username = prefs.username,
                    bio = prefs.bio,
                    avatarColor = prefs.avatarColor
                )
                initializeSupabaseChatSession(prefs.userId, prefs.username, activeAccess, prefs.displayName)
                launch {
                    if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                        SyncProfiler.measure("legacy_contacts_sync") {
                            repository.syncWithSupabase(prefs.userId, prefs.email)
                        }
                    }
                }
            } else {
                repository.purgeAllMockData()
            }
        }
        observeRealtimeEvents()
    }

    private fun scheduleProactiveTokenRefresh(accessToken: String?) {
        proactiveRefreshJob?.cancel()
        val delayMs = SupabaseSessionManager.millisUntilProactiveRefresh(accessToken) ?: return
        val scheduledEpoch = activeSessionEpoch
        proactiveRefreshJob = viewModelScope.launch {
            delay(delayMs)
            if (activeSessionEpoch != scheduledEpoch || SupabaseSessionManager.currentRefreshToken.isNullOrBlank()) {
                return@launch
            }
            when (val res = SupabaseSessionManager.ensureFreshAccessToken(forceRefresh = false)) {
                is TokenRefreshResult.Success -> scheduleProactiveTokenRefresh(res.accessToken)
                is TokenRefreshResult.NetworkError -> {
                    // Network is down: retry gently later, never sign the user out
                    delay(60_000L)
                    if (activeSessionEpoch == scheduledEpoch && !SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                        scheduleProactiveTokenRefresh(SupabaseClientManager.currentAccessToken)
                    }
                }
                is TokenRefreshResult.Rejected,
                TokenRefreshResult.NoRefreshToken -> Unit
            }
        }
    }

    private fun recordNewSignInSession(signedInAtMillis: Long) {
        _loginNotice.value = null
        pendingSessionExpirySignOut = false
        scheduleSessionMaxAgeTimer(signedInAtMillis)
    }

    private fun isUserInActiveCall(): Boolean =
        _callState.value.phase != CallPhase.IDLE

    private fun shouldExpireCurrentSessionNow(): Boolean =
        sessionState.value.isLoggedIn &&
            SupabaseSessionManager.isSessionMaxAgeExceeded(sessionState.value.signedInAtMillis)

    private fun scheduleSessionMaxAgeTimer(signedInAtMillis: Long) {
        sessionMaxAgeJob?.cancel()
        if (signedInAtMillis <= 0L) return
        val scheduledEpoch = activeSessionEpoch
        val remainingMs = SupabaseSessionManager.millisUntilSessionMaxAge(signedInAtMillis)
        if (remainingMs <= 0L) {
            handleSessionMaxAgeExpired()
            return
        }
        sessionMaxAgeJob = viewModelScope.launch {
            delay(remainingMs)
            if (activeSessionEpoch == scheduledEpoch) {
                handleSessionMaxAgeExpired()
            }
        }
    }

    private fun handleSessionMaxAgeExpired() {
        if (!sessionState.value.isLoggedIn && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return
        }
        if (isUserInActiveCall()) {
            pendingSessionExpirySignOut = true
            return
        }
        pendingSessionExpirySignOut = false
        _loginNotice.value = SupabaseSessionManager.SESSION_EXPIRED_MESSAGE
        signOut(
            context = appContext,
            bannerMessage = SupabaseSessionManager.SESSION_EXPIRED_MESSAGE
        )
    }

    private fun observeRealtimeEvents() {
        realtimeEventsJob?.cancel()
        realtimeEventsJob = viewModelScope.launch {
            realtimeClient.incomingEvents.collect { event ->
                val session = sessionState.value
                if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return@collect
                when (event) {
                    is com.example.data.remote.RealtimeMessageEvent.Insert -> {
                        val dto = event.message
                        if (hiddenMessageIds.contains(dto.id)) return@collect
                        if (dto.isEdited) {
                            _editedMessageIds.value = _editedMessageIds.value + dto.id
                        }
                        repository.upsertRemoteChatMessage(
                            dto = dto,
                            currentUserId = session.userId,
                            currentUserName = session.displayName.ifBlank { "You" },
                            currentUserColor = session.avatarColor
                        )
                        val selfIds = buildSet {
                            if (session.userId.isNotBlank()) add(session.userId.trim().lowercase())
                            val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
                            if (myCanonical.isNotBlank()) add(myCanonical.trim().lowercase())
                            session.accessToken
                                ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
                                ?.takeIf { it.isNotBlank() }
                                ?.let { add(it.trim().lowercase()) }
                        }
                        if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                            val isViewingRoom = _activeConversationId.value == dto.roomId
                            val isFromOther = dto.senderId.isNotBlank() && !selfIds.contains(dto.senderId.trim().lowercase())
                            if (isFromOther) {
                                if (isViewingRoom) {
                                    val readTs = maxOf(System.currentTimeMillis(), dto.createdAtMillis)
                                    repository.markConversationRead(dto.roomId, session.userId, readTs)
                                    SupabaseChatService.markChatRead(dto.roomId).onSuccess { serverTs ->
                                        repository.recordSelfReadTimestamp(dto.roomId, maxOf(serverTs ?: 0L, readTs))
                                    }
                                    SupabaseChatService.markChat(dto.roomId, read = true)
                                    if (session.readReceiptsEnabled) {
                                        realtimeClient.sendReadReceipt(
                                            roomId = dto.roomId,
                                            readerId = session.userId,
                                            readUpToMillis = readTs
                                        )
                                    }
                                } else {
                                    repository.recomputeUnreadCountForRoom(dto.roomId, selfIds)
                                    SupabaseChatService.markChat(dto.roomId, read = false)
                                }
                            }
                            val existingConv = repository.conversationsFlow.first().firstOrNull { it.id == dto.roomId }
                            val needsRoomMetadata = existingConv == null ||
                                existingConv.name.isBlank() ||
                                existingConv.name.equals("Chat", ignoreCase = true) ||
                                (session.username.isNotBlank() && existingConv.name.equals(session.username, ignoreCase = true)) ||
                                (session.displayName.isNotBlank() && existingConv.name.equals(session.displayName, ignoreCase = true))
                            if (needsRoomMetadata) {
                                repository.syncChatRoomsFromSupabase(
                                    currentUserId = session.userId,
                                    selfDisplayName = session.displayName,
                                    selfUsername = session.username,
                                    context = appContext
                                )
                            }
                        }
                    }
                    is com.example.data.remote.RealtimeMessageEvent.Update -> {
                        val dto = event.message
                        if (hiddenMessageIds.contains(dto.id)) return@collect
                        if (dto.isEdited) {
                            _editedMessageIds.value = _editedMessageIds.value + dto.id
                        }
                        repository.upsertRemoteChatMessage(
                            dto = dto,
                            currentUserId = session.userId,
                            currentUserName = session.displayName.ifBlank { "You" },
                            currentUserColor = session.avatarColor
                        )
                        val selfIds = buildSet {
                            if (session.userId.isNotBlank()) add(session.userId.trim().lowercase())
                            val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
                            if (myCanonical.isNotBlank()) add(myCanonical.trim().lowercase())
                            session.accessToken
                                ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
                                ?.takeIf { it.isNotBlank() }
                                ?.let { add(it.trim().lowercase()) }
                        }
                        repository.recomputeUnreadCountForRoom(dto.roomId, selfIds)
                    }
                    is com.example.data.remote.RealtimeMessageEvent.Delete -> {
                        repository.removeHiddenMessageLocally(event.messageId)
                        event.roomId?.takeIf { it.isNotBlank() }?.let { rid ->
                            val selfIds = buildSet {
                                if (session.userId.isNotBlank()) add(session.userId.trim().lowercase())
                                val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
                                if (myCanonical.isNotBlank()) add(myCanonical.trim().lowercase())
                                session.accessToken
                                    ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { add(it.trim().lowercase()) }
                            }
                            repository.recomputeUnreadCountForRoom(rid, selfIds)
                        }
                    }
                }
            }
        }
        callEventsJob?.cancel()
        callEventsJob = viewModelScope.launch {
            realtimeClient.incomingCallEvents.collect { event ->
                handleRealtimeCallEvent(event)
            }
        }
        roomEventsJob?.cancel()
        roomEventsJob = viewModelScope.launch {
            realtimeClient.incomingRoomEvents.collect {
                val s = sessionState.value
                if (s.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return@collect
                roomSyncDebounceJob?.cancel()
                roomSyncDebounceJob = viewModelScope.launch {
                    delay(300L)
                    repository.syncChatRoomsFromSupabase(
                        currentUserId = s.userId,
                        selfDisplayName = s.displayName,
                        selfUsername = s.username,
                        context = appContext
                    )
                    loadCommunities()
                    loadChannels()
                    _activeCommunityDetail.value?.community?.id?.let { activeCid ->
                        refreshCommunityDetail(activeCid)
                    }
                }
            }
        }
        statusEventsJob?.cancel()
        statusEventsJob = viewModelScope.launch {
            realtimeClient.incomingStatusEvents.collect { event ->
                if (sessionState.value.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return@collect
                when (event) {
                    is com.example.data.remote.RealtimeStatusEvent.Insert -> {
                        if (!_blockedUserIds.value.contains(event.status.userId)) {
                            repository.upsertRemoteStatus(event.status)
                        }
                    }
                    is com.example.data.remote.RealtimeStatusEvent.Update -> {
                        if (!_blockedUserIds.value.contains(event.status.userId)) {
                            repository.upsertRemoteStatus(event.status)
                        }
                    }
                    is com.example.data.remote.RealtimeStatusEvent.Delete -> {
                        repository.removeStatusLocally(event.statusId)
                        _statusViewersById.update { it - event.statusId }
                    }
                }
            }
        }
        statusReactionEventsJob?.cancel()
        statusReactionEventsJob = viewModelScope.launch {
            realtimeClient.incomingStatusReactionEvents.collect { event ->
                if (sessionState.value.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return@collect
                val statusId = when (event) {
                    is com.example.data.remote.RealtimeStatusReactionEvent.Upsert -> event.reaction.statusId
                    is com.example.data.remote.RealtimeStatusReactionEvent.Delete -> event.statusId
                }
                repository.refreshStatusReactions(statusId)
            }
        }
        callPeerStateJob?.cancel()
        callPeerStateJob = viewModelScope.launch {
            combine(
                liveKitCallManager.isPeerMuted,
                liveKitCallManager.isPeerCameraOff
            ) { muted, camOff -> muted to camOff }.collect { (muted, camOff) ->
                _callState.update { current ->
                    if (current.phase == CallPhase.CONNECTED || current.phase == CallPhase.CONNECTING) {
                        current.copy(isPeerMuted = muted, isPeerCameraOff = camOff)
                    } else current
                }
            }
        }
        readReceiptsJob?.cancel()
        readReceiptsJob = viewModelScope.launch {
            realtimeClient.incomingReadReceipts.collect { receipt ->
                val session = sessionState.value
                val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
                val isFromSelf = receipt.readerId.equals(session.userId, ignoreCase = true) ||
                    receipt.readerId.equals(myCanonical, ignoreCase = true)
                if (!isFromSelf && session.userId.isNotBlank()) {
                    repository.markOutgoingMessagesAsReadUpTo(
                        conversationId = receipt.roomId,
                        currentUserId = session.userId,
                        readUpToMillis = receipt.readUpToMillis
                    )
                }
            }
        }
    }

    private fun initializeSupabaseChatSession(
        userId: String,
        localUsername: String,
        accessToken: String?,
        localDisplayName: String = ""
    ) {
        if (userId.isBlank() || accessToken.isNullOrBlank()) return
        sessionInitJob?.cancel()
        val myEpoch = ++activeSessionEpoch
        SupabaseClientManager.currentAccessToken = accessToken
        scheduleProactiveTokenRefresh(accessToken)
        SupabaseChatService.hydrateSchemaHints(appContext)
        sessionInitJob = viewModelScope.launch {
            val sessionStartNanos = System.nanoTime()
            val effectiveDisplayName = localDisplayName.ifBlank { sessionState.value.displayName }
            fun isSessionStillActive(): Boolean =
                activeSessionEpoch == myEpoch && !SupabaseClientManager.currentAccessToken.isNullOrBlank()

            // Phase 0: Start Realtime immediately and show any cached call history while syncing
            if (_callHistory.value.isEmpty()) {
                val cachedCalls = CallHistoryCache.load(appContext, userId)
                if (cachedCalls.isNotEmpty()) {
                    _callHistory.value = cachedCalls
                }
            }
            realtimeClient.connect(userId, localUsername)

            // Phase 1: Load chat list, names, last messages, and unread counts first
            lastChatSyncAttemptMillis = System.currentTimeMillis()
            var syncRes = repository.syncChatRoomsFromSupabase(
                currentUserId = userId,
                selfDisplayName = effectiveDisplayName,
                selfUsername = localUsername,
                context = appContext
            )
            if (syncRes.isFailure && isSessionStillActive()) {
                delay(1500L)
                if (isSessionStillActive()) {
                    lastChatSyncAttemptMillis = System.currentTimeMillis()
                    syncRes = repository.syncChatRoomsFromSupabase(
                        currentUserId = userId,
                        selfDisplayName = effectiveDisplayName,
                        selfUsername = localUsername,
                        context = appContext
                    )
                }
            }
            if (!isSessionStillActive()) return@launch
            syncRes.onFailure { err ->
                showBanner(err.localizedMessage ?: "Couldn't load your chats. Pull or refresh to retry.")
            }
            val phase1Ms = (System.nanoTime() - sessionStartNanos) / 1_000_000L
            SyncProfiler.record("phase1_chat_list_ready", phase1Ms)

            // Phase 2: Load statuses, calls, blocked users, profile/avatar, and peer photos in parallel
            launch {
                if (!isSessionStillActive()) return@launch
                SyncProfiler.measure("phase2_statuses") {
                    _isStatusLoading.value = true
                    _statusError.value = null
                    val res = repository.syncStatusesFromSupabase()
                    res.onFailure { err ->
                        _statusError.value = err.localizedMessage ?: "Failed to load statuses"
                    }
                    _isStatusLoading.value = false
                }
            }

            launch {
                if (!isSessionStillActive()) return@launch
                SyncProfiler.measure("phase2_calls") {
                    val selfUuid = SupabaseChatService.resolveSelfUuid(userId) ?: userId
                    if (SupabaseChatService.isUuid(selfUuid)) {
                        SupabaseCallService.fetchCallsForUser(selfUuid).onSuccess { rows ->
                            if (isSessionStillActive() && sessionState.value.isLoggedIn) {
                                mergeCallHistoryRows(rows, replaceAll = false)
                            }
                        }
                    }
                    val groupRoomIds = repository.conversationsFlow.first()
                        .filter { it.isGroup && SupabaseChatService.isUuid(it.id) }
                        .map { it.id }
                        .toSet()
                    if (groupRoomIds.isNotEmpty()) {
                        SupabaseCallService.fetchCallsForRooms(groupRoomIds).onSuccess { rows ->
                            if (isSessionStillActive() && sessionState.value.isLoggedIn && rows.isNotEmpty()) {
                                mergeCallHistoryRows(rows, replaceAll = false)
                            }
                        }
                    }
                }
            }

            launch {
                if (!isSessionStillActive()) return@launch
                SyncProfiler.measure("phase2_blocked_users") {
                    SupabaseChatService.fetchBlockedUserIds().onSuccess { blocked ->
                        if (isSessionStillActive()) {
                            _blockedUserIds.value = blocked
                        }
                    }
                }
            }

            launch {
                if (!isSessionStillActive()) return@launch
                SyncProfiler.measure("phase2_communities") {
                    loadCommunities()
                }
            }

            launch {
                if (!isSessionStillActive()) return@launch
                SyncProfiler.measure("phase2_channels") {
                    loadChannels()
                }
            }

            launch {
                if (!isSessionStillActive()) return@launch
                val contactIdsToRefresh = allProfiles.value
                    .filter { it.isSavedContact }
                    .map { it.id }
                    .toSet()
                if (contactIdsToRefresh.isNotEmpty()) {
                    SyncProfiler.measure("phase2_peer_photos") {
                        repository.refreshPeerAvatarsFromChatProfiles(
                            userIds = contactIdsToRefresh,
                            excludeUserIds = setOf(userId)
                        )
                    }
                }
            }

            launch {
                if (!isSessionStillActive()) return@launch
                var usersAvatarRes: Result<String?> = Result.success(null)
                var profileRes: Result<com.example.data.remote.ChatProfileDto?> = Result.success(null)
                SyncProfiler.measure("phase2_own_profile_and_avatar") {
                    kotlinx.coroutines.coroutineScope {
                        val avatarJob = launch {
                            usersAvatarRes = com.example.data.remote.SupabaseAvatarService.fetchAvatarUrl(userId)
                        }
                        val profileJob = launch {
                            profileRes = SupabaseChatService.fetchMyProfile(userId)
                        }
                        avatarJob.join()
                        profileJob.join()
                    }
                }
                if (!isSessionStillActive()) return@launch
                val remoteProfile = profileRes.getOrNull()
                val remoteUsername = remoteProfile?.username?.trim().orEmpty()
                val hasLoadedRemoteAvatar = usersAvatarRes.isSuccess
                val remoteAvatar = usersAvatarRes.getOrNull()
                val currentSession = sessionState.value
                val needsAvatarSync = hasLoadedRemoteAvatar && remoteAvatar != currentSession.avatarUri

                if (profileRes.isSuccess) {
                    _needsUsernameSetup.value = remoteUsername.isBlank()
                } else if (localUsername.isBlank()) {
                    _needsUsernameSetup.value = true
                }

                if ((profileRes.isSuccess && remoteUsername.isNotBlank() && remoteUsername != localUsername) || needsAvatarSync) {
                    val resolvedAvatar = if (hasLoadedRemoteAvatar) remoteAvatar else currentSession.avatarUri
                    prefsRepository.updateProfileDetails(
                        displayName = currentSession.displayName.ifBlank { effectiveDisplayName },
                        username = remoteUsername.ifBlank { currentSession.username },
                        bio = currentSession.bio,
                        statusText = currentSession.statusText,
                        avatarColor = currentSession.avatarColor,
                        avatarUri = resolvedAvatar
                    )
                    repository.updateLocalProfileAvatar(userId, resolvedAvatar)
                    if (remoteUsername.isNotBlank() && remoteUsername != localUsername) {
                        realtimeClient.connect(userId, remoteUsername)
                    }
                }
            }
        }
    }

    fun submitRequiredUsername(rawUsername: String) {
        val clean = rawUsername.trim().removePrefix("@").lowercase()
        if (clean.length < 3) {
            _usernameSetupError.value = "Username must be at least 3 characters."
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            _usernameSetupError.value = null
            val res = com.example.data.remote.SupabaseChatService.setUsername(clean)
            _isAuthLoading.value = false
            res.onSuccess { savedHandle ->
                val s = sessionState.value
                prefsRepository.updateProfileDetails(
                    displayName = s.displayName.ifBlank { savedHandle },
                    username = savedHandle,
                    bio = s.bio,
                    statusText = s.statusText,
                    avatarColor = s.avatarColor,
                    avatarUri = s.avatarUri
                )
                _needsUsernameSetup.value = false
                realtimeClient.connect(s.userId, savedHandle)
                showBanner("Username set to @$savedHandle")
            }.onFailure { err ->
                _usernameSetupError.value = err.localizedMessage ?: "Could not save username. Please try another."
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        typingIdleJob?.cancel()
        sessionInitJob?.cancel()
        realtimeEventsJob?.cancel()
        roomEventsJob?.cancel()
        roomSyncDebounceJob?.cancel()
        callEventsJob?.cancel()
        statusEventsJob?.cancel()
        statusReactionEventsJob?.cancel()
        callPeerStateJob?.cancel()
        readReceiptsJob?.cancel()
        callTimerJob?.cancel()
        callTimeoutJob?.cancel()
        callAutoDismissJob?.cancel()
        liveKitCallManager.releaseAll()
        realtimeClient.disconnect()
    }

    // --- Voice & Video Calling (Supabase "calls" table + Realtime + LiveKit Edge Function) ---

    private fun resolveSelfCallIds(session: UserSessionPrefs): Set<String> {
        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val jwtSub = session.accessToken
            ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
            .orEmpty()
        return setOf(session.userId, myCanonical, jwtSub)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun persistCallHistory(rows: List<CallRowDto>) {
        val uid = sessionState.value.userId
        if (uid.isNotBlank()) {
            CallHistoryCache.save(appContext, uid, rows)
        }
    }

    private fun upsertCallHistoryRow(call: CallRowDto) {
        if (call.id.isBlank()) return
        var updatedList: List<CallRowDto> = emptyList()
        _callHistory.update { current ->
            val withoutExisting = current.filterNot { it.id == call.id }
            val next = (withoutExisting + call)
                .sortedByDescending { CallHistoryHelper.parseTimestampMillis(it.createdAt) }
            updatedList = next
            next
        }
        persistCallHistory(updatedList)
    }

    private fun patchLocalCallStatus(callId: String, status: String) {
        if (callId.isBlank()) return
        var changed = false
        var updatedList: List<CallRowDto> = emptyList()
        _callHistory.update { current ->
            val next = current.map { row ->
                if (row.id == callId) {
                    changed = true
                    row.copy(status = status.trim().lowercase())
                } else {
                    row
                }
            }
            updatedList = next
            next
        }
        if (changed) {
            persistCallHistory(updatedList)
        }
    }

    private fun mergeCallHistoryRows(incoming: List<CallRowDto>, replaceAll: Boolean = false) {
        var updatedList: List<CallRowDto> = emptyList()
        _callHistory.update { current ->
            val next = if (replaceAll) {
                incoming.distinctBy { it.id }
            } else {
                val map = LinkedHashMap<String, CallRowDto>()
                current.forEach { map[it.id] = it }
                incoming.forEach { map[it.id] = it }
                map.values.toList()
            }.sortedByDescending { CallHistoryHelper.parseTimestampMillis(it.createdAt) }
            updatedList = next
            next
        }
        persistCallHistory(updatedList)
    }

    private fun removeCallHistoryRow(callId: String) {
        if (callId.isBlank()) return
        var updatedList: List<CallRowDto> = emptyList()
        _callHistory.update { current ->
            val next = current.filterNot { it.id == callId }
            updatedList = next
            next
        }
        persistCallHistory(updatedList)
    }

    fun refreshCallHistory(explicitUserId: String? = null) {
        val session = sessionState.value
        val candidateUid = explicitUserId?.takeIf { it.isNotBlank() } ?: session.userId
        if (candidateUid.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        val cached = CallHistoryCache.load(appContext, candidateUid)
        if (_callHistory.value.isEmpty() && cached.isNotEmpty()) {
            _callHistory.value = cached
        }
        viewModelScope.launch {
            val selfUuid = SupabaseChatService.resolveSelfUuid(candidateUid) ?: candidateUid
            if (SupabaseChatService.isUuid(selfUuid)) {
                SupabaseCallService.fetchCallsForUser(selfUuid).onSuccess { rows ->
                    if (sessionState.value.isLoggedIn && !SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                        mergeCallHistoryRows(rows, replaceAll = false)
                    }
                }
            }
            val groupRoomIds = repository.conversationsFlow.first()
                .filter { it.isGroup && SupabaseChatService.isUuid(it.id) }
                .map { it.id }
                .toSet()
            if (groupRoomIds.isNotEmpty()) {
                SupabaseCallService.fetchCallsForRooms(groupRoomIds).onSuccess { rows ->
                    if (sessionState.value.isLoggedIn && !SupabaseClientManager.currentAccessToken.isNullOrBlank() && rows.isNotEmpty()) {
                        mergeCallHistoryRows(rows, replaceAll = false)
                    }
                }
            }
        }
    }

    private fun refreshCallsForConversation(roomId: String, userId: String) {
        if (roomId.startsWith("conv_self_") || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        viewModelScope.launch {
            val conv = repository.conversationsFlow.first().firstOrNull { it.id == roomId } ?: return@launch
            if (conv.isGroup) {
                if (SupabaseChatService.isUuid(roomId)) {
                    SupabaseCallService.fetchCallsForRoom(roomId).onSuccess { rows ->
                        if (rows.isNotEmpty() && sessionState.value.isLoggedIn) {
                            mergeCallHistoryRows(rows, replaceAll = false)
                        }
                    }
                }
                return@launch
            }
            val selfUuid = SupabaseChatService.resolveSelfUuid(userId) ?: userId
            if (!SupabaseChatService.isUuid(selfUuid)) return@launch
            val peerIdCandidate = conv.participantIds().firstOrNull {
                !it.equals(userId, ignoreCase = true) && !it.equals(selfUuid, ignoreCase = true)
            }
            val peerUuid = resolvePeerUuidForAction(roomId = roomId, candidatePeerId = peerIdCandidate) ?: return@launch
            if (!SupabaseChatService.isUuid(peerUuid) || peerUuid.equals(selfUuid, ignoreCase = true)) return@launch
            SupabaseCallService.fetchCallsBetween(selfUuid, peerUuid).onSuccess { rows ->
                if (rows.isNotEmpty() && sessionState.value.isLoggedIn) {
                    mergeCallHistoryRows(rows, replaceAll = false)
                }
            }
        }
    }

    private fun isSignalForMe(targetUserId: String, session: UserSessionPrefs): Boolean {
        if (targetUserId.isBlank()) return false
        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val cleanHandle = session.username.removePrefix("@")
        return targetUserId.equals(session.userId, ignoreCase = true) ||
            targetUserId.equals(myCanonical, ignoreCase = true) ||
            (session.email.isNotBlank() && targetUserId.equals(session.email, ignoreCase = true)) ||
            (cleanHandle.isNotBlank() && targetUserId.equals(cleanHandle, ignoreCase = true))
    }

    private fun isSignalFromMe(fromUserId: String, session: UserSessionPrefs): Boolean {
        if (fromUserId.isBlank()) return false
        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        return fromUserId.equals(session.userId, ignoreCase = true) ||
            fromUserId.equals(myCanonical, ignoreCase = true) ||
            (session.email.isNotBlank() && fromUserId.equals(session.email, ignoreCase = true))
    }

    private fun buildParticipantNameMap(roomId: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        allProfiles.value.forEach { profile ->
            val label = profile.displayName.ifBlank { profile.username }.ifBlank { return@forEach }
            map[profile.id] = label
            map[profile.id.lowercase()] = label
        }
        _directoryProfiles.value.forEach { dto ->
            val label = dto.displayName.ifBlank { dto.username.orEmpty() }.ifBlank { return@forEach }
            map[dto.id] = label
            map[dto.id.lowercase()] = label
        }
        return map
    }

    private fun wireLiveKitCallbacks(callId: String) {
        liveKitCallManager.onPeerJoined = {
            viewModelScope.launch {
                callTimeoutJob?.cancel()
                val current = _callState.value
                val shouldStartTimer = current.callId == callId &&
                    current.phase != CallPhase.CONNECTED &&
                    current.phase != CallPhase.ENDED &&
                    current.phase != CallPhase.IDLE
                if (current.callId == callId && current.isGroupCall && current.isStarter && !hasGroupCallBeenAnswered) {
                    hasGroupCallBeenAnswered = true
                    patchLocalCallStatus(callId, SupabaseCallService.STATUS_ACCEPTED)
                    SupabaseCallService.updateCallStatus(callId, SupabaseCallService.STATUS_ACCEPTED)
                        .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                }
                _callState.update { state ->
                    if (state.callId == callId && state.phase != CallPhase.IDLE && state.phase != CallPhase.ENDED) {
                        state.copy(phase = CallPhase.CONNECTED, statusNote = null)
                    } else state
                }
                if (shouldStartTimer) {
                    startCallTimer(callId)
                }
            }
        }
        liveKitCallManager.onPeerLeft = {
            viewModelScope.launch {
                val current = _callState.value
                if (current.callId == callId && current.isGroupCall) {
                    // Group calls continue until the starter ends the call or the user leaves
                    return@launch
                }
                if (current.callId == callId && current.phase == CallPhase.CONNECTED) {
                    patchLocalCallStatus(callId, SupabaseCallService.STATUS_ENDED)
                    SupabaseCallService.updateCallStatus(callId, SupabaseCallService.STATUS_ENDED)
                        .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                    finishCallUi("Call ended")
                }
            }
        }
        liveKitCallManager.onDisconnected = { reason ->
            viewModelScope.launch {
                val current = _callState.value
                if (current.callId == callId && current.phase != CallPhase.ENDED && current.phase != CallPhase.IDLE) {
                    if (current.isGroupCall) {
                        if (current.isStarter) {
                            val targetStatus = if (!hasGroupCallBeenAnswered && current.phase == CallPhase.OUTGOING_RINGING) {
                                SupabaseCallService.STATUS_MISSED
                            } else {
                                SupabaseCallService.STATUS_ENDED
                            }
                            patchLocalCallStatus(callId, targetStatus)
                            SupabaseCallService.updateCallStatus(callId, targetStatus)
                                .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                        }
                        finishCallUi(reason ?: if (current.isStarter) "Call ended" else "Left call")
                    } else {
                        val targetStatus = if (isCurrentCallCaller && current.phase == CallPhase.OUTGOING_RINGING) {
                            SupabaseCallService.STATUS_MISSED
                        } else {
                            SupabaseCallService.STATUS_ENDED
                        }
                        patchLocalCallStatus(callId, targetStatus)
                        SupabaseCallService.updateCallStatus(callId, targetStatus)
                            .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                        finishCallUi(reason ?: "Call ended")
                    }
                }
            }
        }
    }

    private fun startCallTimer(callId: String) {
        callTimerJob?.cancel()
        callTimerJob = viewModelScope.launch {
            while (_callState.value.callId == callId && _callState.value.phase == CallPhase.CONNECTED) {
                delay(1000L)
                _callState.update { current ->
                    if (current.callId == callId && current.phase == CallPhase.CONNECTED) {
                        current.copy(durationSec = current.durationSec + 1)
                    } else current
                }
            }
        }
    }

    private fun startRingingTimeout(callId: String, isCaller: Boolean) {
        callTimeoutJob?.cancel()
        callTimeoutJob = viewModelScope.launch {
            delay(30_000L)
            val current = _callState.value
            if (current.callId != callId) return@launch
            if (current.isGroupCall) {
                if (current.isStarter) {
                    if (!hasGroupCallBeenAnswered &&
                        (current.phase == CallPhase.OUTGOING_RINGING || current.phase == CallPhase.CONNECTING)
                    ) {
                        patchLocalCallStatus(callId, SupabaseCallService.STATUS_MISSED)
                        SupabaseCallService.updateCallStatus(callId, SupabaseCallService.STATUS_MISSED)
                            .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                        finishCallUi("No answer")
                    }
                } else if (current.phase == CallPhase.INCOMING_RINGING) {
                    // Non-starter timeout only closes their own incoming screen
                    finishCallUi("Missed group call")
                }
                return@launch
            }
            val stillRinging = current.phase == CallPhase.OUTGOING_RINGING || current.phase == CallPhase.INCOMING_RINGING
            if (stillRinging) {
                patchLocalCallStatus(callId, SupabaseCallService.STATUS_MISSED)
                if (isCaller) {
                    SupabaseCallService.updateCallStatus(callId, SupabaseCallService.STATUS_MISSED)
                        .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                }
                finishCallUi(resolveMissedCallScreenNote(isCaller = isCaller))
            }
        }
    }

    private fun finishCallUi(note: String) {
        if (_callState.value.phase == CallPhase.ENDED) return
        callTimerJob?.cancel()
        callTimeoutJob?.cancel()
        callAutoDismissJob?.cancel()
        liveKitCallManager.disposeCall()
        _callState.update { it.copy(phase = CallPhase.ENDED, statusNote = note) }
        callAutoDismissJob = viewModelScope.launch {
            delay(1500L)
            isCurrentCallCaller = false
            hasGroupCallBeenAnswered = false
            _callState.value = ActiveCallUiState()
            if (pendingSessionExpirySignOut || shouldExpireCurrentSessionNow()) {
                handleSessionMaxAgeExpired()
            }
        }
    }

    private suspend fun connectToLiveKitForCall(
        callId: String,
        isVideo: Boolean,
        speakerOn: Boolean,
        micMuted: Boolean,
        cameraOff: Boolean
    ): Result<Unit> {
        val creds = SupabaseCallService.fetchLiveKitToken(callId).getOrElse { err ->
            return Result.failure(err)
        }
        val current = _callState.value
        if (current.callId != callId || current.phase == CallPhase.ENDED || current.phase == CallPhase.IDLE) {
            return Result.success(Unit)
        }
        wireLiveKitCallbacks(callId)
        return liveKitCallManager.connect(
            url = creds.url,
            token = creds.token,
            isVideo = isVideo,
            speakerOn = speakerOn,
            micMuted = micMuted,
            cameraOff = cameraOff
        )
    }

    private suspend fun resolvePeerUuidForAction(
        roomId: String?,
        candidatePeerId: String?,
        fallbackUsername: String? = null,
        fallbackName: String? = null
    ): String? {
        val session = sessionState.value
        val selfId = SupabaseChatService.resolveSelfUuid(session.userId) ?: session.userId

        // 1. Open direct chat room: always prefer the other member's user_id from chat_members
        if (SupabaseChatService.isUuid(roomId)) {
            val fromMembers = SupabaseChatService.fetchRoomPeerUserId(roomId!!.trim(), selfId).getOrNull()
            if (SupabaseChatService.isUuid(fromMembers)) {
                return fromMembers
            }
        }

        val cleanCandidate = candidatePeerId?.trim().orEmpty()
        // 2. Contacts / already a UUID: verify against chat_profiles (preferring chat_profiles.user_id)
        if (SupabaseChatService.isUuid(cleanCandidate)) {
            val profile = SupabaseChatService.fetchMyProfile(cleanCandidate).getOrNull()
            if (profile != null && SupabaseChatService.isUuid(profile.id)) {
                return profile.id
            }
            return cleanCandidate
        }

        // 3. Fallback when a username or legacy local ID was passed: resolve chat_profiles.user_id
        val localProfile = allProfiles.value.firstOrNull {
            cleanCandidate.isNotBlank() && (
                it.id.equals(cleanCandidate, ignoreCase = true) ||
                    it.username.equals(cleanCandidate.removePrefix("@"), ignoreCase = true)
                )
        }
        val handlesToTry = listOfNotNull(
            localProfile?.username?.takeIf { it.isNotBlank() },
            fallbackUsername?.takeIf { it.isNotBlank() },
            cleanCandidate.takeIf { it.isNotBlank() },
            fallbackName?.takeIf { it.isNotBlank() && !it.contains(" ") }
        ).map { it.trim().removePrefix("@") }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }

        for (handle in handlesToTry) {
            val resolved = SupabaseChatService.resolveProfileUserIdByUsername(handle).getOrNull()
            if (SupabaseChatService.isUuid(resolved)) {
                return resolved
            }
        }
        return null
    }

    fun startOutgoingCall(
        roomId: String,
        peerUserId: String,
        peerName: String,
        peerAvatarColor: String,
        peerAvatarUri: String?,
        isVideo: Boolean
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to place calls")
            return
        }
        if (roomId.isNotBlank() && !canCallInRoom(roomId)) {
            showBanner("Calls are not available here")
            return
        }
        if (peerUserId.isBlank() && !SupabaseChatService.isUuid(roomId)) {
            showBanner("Cannot place call: participant ID unavailable")
            return
        }
        if (peerUserId.isNotBlank() && isSignalFromMe(peerUserId, session)) {
            showBanner("You cannot call yourself")
            return
        }
        if (_blockedUserIds.value.contains(peerUserId)) {
            showBanner("Unblock this contact to place a call")
            return
        }
        if (_callState.value.phase != CallPhase.IDLE) {
            showBanner("A call is already in progress")
            return
        }
        val selfUuid = SupabaseChatService.resolveSelfUuid(session.userId) ?: session.userId
        if (realtimeClient.connectionState.value != RealtimeConnectionState.CONNECTED) {
            realtimeClient.connect(selfUuid, session.username)
        }

        val initialPeerLabel = peerName.ifBlank { "VibeChat User" }
        val localMatch = allProfiles.value.firstOrNull {
            peerUserId.isNotBlank() && it.id.equals(peerUserId, ignoreCase = true)
        }

        callAutoDismissJob?.cancel()
        isCurrentCallCaller = true
        _callState.value = ActiveCallUiState(
            phase = CallPhase.OUTGOING_RINGING,
            callId = "",
            roomId = roomId,
            peerUserId = peerUserId,
            peerName = initialPeerLabel,
            peerAvatarColor = peerAvatarColor.ifBlank { "#0066E6" },
            peerAvatarUri = peerAvatarUri,
            isVideo = isVideo,
            isSpeakerOn = isVideo,
            statusNote = "Calling…"
        )
        liveKitCallManager.startOutgoingRingback(speakerOn = isVideo)

        viewModelScope.launch {
            val resolvedPeerUuid = resolvePeerUuidForAction(
                roomId = roomId,
                candidatePeerId = peerUserId,
                fallbackUsername = localMatch?.username,
                fallbackName = peerName
            )
            if (_callState.value.phase != CallPhase.OUTGOING_RINGING) return@launch
            if (resolvedPeerUuid == null) {
                val msg = "Cannot place call: could not find a valid user ID for $initialPeerLabel."
                showBanner(msg)
                finishCallUi("Call failed")
                return@launch
            }
            if (isSignalFromMe(resolvedPeerUuid, session)) {
                showBanner("You cannot call yourself")
                finishCallUi("Call failed")
                return@launch
            }
            if (_blockedUserIds.value.contains(resolvedPeerUuid)) {
                showBanner("Unblock this contact to place a call")
                finishCallUi("Call blocked")
                return@launch
            }

            _callState.update { state ->
                if (state.phase == CallPhase.OUTGOING_RINGING) {
                    state.copy(peerUserId = resolvedPeerUuid)
                } else state
            }

            launch {
                val peerProfile = SupabaseChatService.fetchMyProfile(resolvedPeerUuid).getOrNull()
                if (peerProfile != null) {
                    _callState.update { state ->
                        if (state.peerUserId.equals(resolvedPeerUuid, ignoreCase = true) && state.phase != CallPhase.IDLE) {
                            state.copy(
                                peerName = peerProfile.displayName.takeIf { it.isNotBlank() }
                                    ?: peerProfile.username?.takeIf { it.isNotBlank() }
                                    ?: state.peerName,
                                peerAvatarUri = peerProfile.avatarUrl
                            )
                        } else state
                    }
                }
            }

            val callRow = SupabaseCallService.createCall(
                receiverId = resolvedPeerUuid,
                isVideo = isVideo
            ).getOrElse { err ->
                showBanner(err.localizedMessage ?: "Could not start call")
                finishCallUi(err.localizedMessage ?: "Call failed")
                return@launch
            }

            upsertCallHistoryRow(callRow)

            if (_callState.value.phase != CallPhase.OUTGOING_RINGING) {
                // Caller already hung up while the call was still ringing -> mark as missed, not ended
                patchLocalCallStatus(callRow.id, SupabaseCallService.STATUS_MISSED)
                SupabaseCallService.updateCallStatus(callRow.id, SupabaseCallService.STATUS_MISSED)
                    .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                return@launch
            }

            _callState.update {
                it.copy(
                    callId = callRow.id,
                    roomId = callRow.roomId ?: roomId,
                    statusNote = "Ringing…"
                )
            }
            startRingingTimeout(callRow.id, isCaller = true)

            val connectRes = connectToLiveKitForCall(
                callId = callRow.id,
                isVideo = isVideo,
                speakerOn = isVideo,
                micMuted = _callState.value.isMicMuted,
                cameraOff = _callState.value.isCameraOff
            )
            connectRes.onFailure { err ->
                if (_callState.value.callId == callRow.id) {
                    SupabaseCallService.updateCallStatus(callRow.id, SupabaseCallService.STATUS_ENDED)
                    showBanner(err.localizedMessage ?: "Could not connect to call")
                    finishCallUi(err.localizedMessage ?: "Connection failed")
                }
            }
        }
    }

    fun startGroupCall(
        roomId: String,
        groupName: String,
        avatarColor: String,
        avatarUri: String?,
        isVideo: Boolean
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to place calls")
            return
        }
        if (!SupabaseChatService.isUuid(roomId)) {
            showBanner("Cannot start group call: invalid group room ID")
            return
        }
        if (!canCallInRoom(roomId)) {
            showBanner(
                if (isChannelRoom(roomId)) "Calls are not available in Channels"
                else "Only admins can start calls in Announcements"
            )
            return
        }
        if (_callState.value.phase != CallPhase.IDLE) {
            showBanner("A call is already in progress")
            return
        }
        val selfUuid = SupabaseChatService.resolveSelfUuid(session.userId) ?: session.userId
        if (realtimeClient.connectionState.value != RealtimeConnectionState.CONNECTED) {
            realtimeClient.connect(selfUuid, session.username)
        }

        callAutoDismissJob?.cancel()
        isCurrentCallCaller = true
        hasGroupCallBeenAnswered = false
        val safeGroupName = groupName.ifBlank { "Group Call" }
        _callState.value = ActiveCallUiState(
            phase = CallPhase.OUTGOING_RINGING,
            callId = "",
            roomId = roomId,
            peerUserId = "",
            peerName = safeGroupName,
            peerAvatarColor = avatarColor.ifBlank { "#0066E6" },
            peerAvatarUri = avatarUri,
            isVideo = isVideo,
            isSpeakerOn = isVideo,
            statusNote = "Starting group call…",
            isGroupCall = true,
            isStarter = true,
            groupName = safeGroupName,
            participantNames = buildParticipantNameMap(roomId)
        )
        liveKitCallManager.startOutgoingRingback(speakerOn = isVideo)

        viewModelScope.launch {
            val callRow = SupabaseCallService.createGroupCall(
                roomId = roomId,
                isVideo = isVideo
            ).getOrElse { err ->
                showBanner(err.localizedMessage ?: "Could not start group call")
                finishCallUi(err.localizedMessage ?: "Call failed")
                return@launch
            }
            upsertCallHistoryRow(callRow)

            if (_callState.value.phase != CallPhase.OUTGOING_RINGING) {
                patchLocalCallStatus(callRow.id, SupabaseCallService.STATUS_MISSED)
                SupabaseCallService.updateCallStatus(callRow.id, SupabaseCallService.STATUS_MISSED)
                    .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                return@launch
            }

            _callState.update {
                it.copy(
                    callId = callRow.id,
                    roomId = callRow.roomId ?: roomId,
                    statusNote = "Calling group…"
                )
            }
            startRingingTimeout(callRow.id, isCaller = true)

            val connectRes = connectToLiveKitForCall(
                callId = callRow.id,
                isVideo = isVideo,
                speakerOn = isVideo,
                micMuted = _callState.value.isMicMuted,
                cameraOff = _callState.value.isCameraOff
            )
            connectRes.onFailure { err ->
                if (_callState.value.callId == callRow.id) {
                    patchLocalCallStatus(callRow.id, SupabaseCallService.STATUS_ENDED)
                    SupabaseCallService.updateCallStatus(callRow.id, SupabaseCallService.STATUS_ENDED)
                        .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                    showBanner(err.localizedMessage ?: "Could not connect to group call")
                    finishCallUi(err.localizedMessage ?: "Connection failed")
                }
            }
        }
    }

    fun joinGroupCall(
        call: CallRowDto,
        groupName: String,
        avatarColor: String,
        avatarUri: String?
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to join calls")
            return
        }
        if (!call.isGroupCall || call.id.isBlank()) return
        if (!canCallInRoom(call.roomId)) {
            showBanner(
                if (isChannelRoom(call.roomId)) "Calls are not available in Channels"
                else "Only admins can join or start calls in Announcements"
            )
            return
        }
        if (_callState.value.phase != CallPhase.IDLE) {
            showBanner("A call is already in progress")
            return
        }
        declinedGroupCallIds.remove(call.id)
        val amStarter = isSignalFromMe(call.callerId, session)
        val safeGroupName = groupName.ifBlank { "Group Call" }
        val roomId = call.roomId.orEmpty()

        callAutoDismissJob?.cancel()
        isCurrentCallCaller = amStarter
        hasGroupCallBeenAnswered = call.status.lowercase() in setOf("accepted", "active", "connected")
        _callState.value = ActiveCallUiState(
            phase = CallPhase.CONNECTING,
            callId = call.id,
            roomId = roomId,
            peerUserId = call.callerId,
            peerName = safeGroupName,
            peerAvatarColor = avatarColor.ifBlank { "#0066E6" },
            peerAvatarUri = avatarUri,
            isVideo = call.isVideo,
            isSpeakerOn = call.isVideo,
            statusNote = "Joining call…",
            isGroupCall = true,
            isStarter = amStarter,
            groupName = safeGroupName,
            participantNames = buildParticipantNameMap(roomId)
        )

        viewModelScope.launch {
            val connectRes = connectToLiveKitForCall(
                callId = call.id,
                isVideo = call.isVideo,
                speakerOn = call.isVideo,
                micMuted = _callState.value.isMicMuted,
                cameraOff = _callState.value.isCameraOff
            )
            connectRes.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not join group call")
                finishCallUi(err.localizedMessage ?: "Connection failed")
            }
        }
    }

    private fun handleRealtimeCallEvent(event: RealtimeCallEvent) {
        val session = sessionState.value
        if (!session.isLoggedIn) return
        when (event) {
            is RealtimeCallEvent.Insert -> {
                upsertCallHistoryRow(event.call)
                handleCallInsert(event.call, session)
            }
            is RealtimeCallEvent.Update -> {
                upsertCallHistoryRow(event.call)
                handleCallUpdate(event.call)
            }
            is RealtimeCallEvent.Delete -> {
                removeCallHistoryRow(event.callId)
                if (!shouldIgnoreCallUpdate(_callState.value.callId, _callState.value.phase, event.callId)) {
                    finishCallUi("Call ended")
                }
            }
        }
    }

    private fun handleCallInsert(call: CallRowDto, session: UserSessionPrefs) {
        if (isSignalFromMe(call.callerId, session)) return
        val status = call.status.lowercase()
        val isTerminal = status in setOf("accepted", "declined", "rejected", "ended", "missed", "cancelled", "canceled")

        if (call.isGroupCall) {
            val roomId = call.roomId.orEmpty()
            if (roomId.isBlank()) return
            if (declinedGroupCallIds.contains(call.id)) return
            if (status in setOf("declined", "rejected", "ended", "missed", "cancelled", "canceled")) return
            val current = _callState.value
            if (current.phase != CallPhase.IDLE && current.phase != CallPhase.ENDED) return

            val convMatch = filteredConversations.value.firstOrNull { it.id == roomId }
            val callerProfile = allProfiles.value.firstOrNull { it.id.equals(call.callerId, ignoreCase = true) }
            val callerName = callerProfile?.displayName?.takeIf { it.isNotBlank() }
                ?: callerProfile?.username?.takeIf { it.isNotBlank() }
                ?: "A member"
            val groupName = convMatch?.name?.takeIf { it.isNotBlank() } ?: "Group Call"
            val groupColor = convMatch?.avatarColor?.takeIf { it.isNotBlank() } ?: "#0066E6"
            val groupAvatar = convMatch?.avatarUri

            callAutoDismissJob?.cancel()
            isCurrentCallCaller = false
            hasGroupCallBeenAnswered = status in setOf("accepted", "active", "connected")
            _callState.value = ActiveCallUiState(
                phase = CallPhase.INCOMING_RINGING,
                callId = call.id,
                roomId = roomId,
                peerUserId = call.callerId,
                peerName = callerName,
                peerAvatarColor = groupColor,
                peerAvatarUri = groupAvatar,
                isVideo = call.isVideo,
                isSpeakerOn = call.isVideo,
                isGroupCall = true,
                isStarter = false,
                groupName = groupName,
                participantNames = buildParticipantNameMap(roomId)
            )
            liveKitCallManager.startIncomingRingtone(vibrate = session.vibrationEnabled)
            startRingingTimeout(call.id, isCaller = false)

            viewModelScope.launch {
                val profile = SupabaseChatService.fetchMyProfile(call.callerId).getOrNull()
                if (profile != null && _callState.value.callId == call.id && _callState.value.phase != CallPhase.IDLE) {
                    val label = profile.displayName.takeIf { it.isNotBlank() }
                        ?: profile.username?.takeIf { it.isNotBlank() }
                    if (label != null) {
                        _callState.update { state ->
                            state.copy(
                                peerName = label,
                                participantNames = state.participantNames + (call.callerId to label) + (call.callerId.lowercase() to label)
                            )
                        }
                    }
                }
            }
            return
        }

        if (!isSignalForMe(call.receiverId, session)) return
        if (isTerminal) return
        if (_blockedUserIds.value.contains(call.callerId)) return

        val current = _callState.value
        if (current.phase != CallPhase.IDLE && current.phase != CallPhase.ENDED) return

        val contact = allProfiles.value.firstOrNull {
            it.id.equals(call.callerId, ignoreCase = true)
        }
        val convMatch = filteredConversations.value.firstOrNull { conv ->
            !conv.isGroup && conv.participantIds().any { it.equals(call.callerId, ignoreCase = true) }
        }
        val callerName = contact?.displayName?.takeIf { it.isNotBlank() }
            ?: convMatch?.name?.takeIf { it.isNotBlank() }
            ?: "Incoming caller"
        val callerColor = contact?.avatarColor?.takeIf { it.isNotBlank() }
            ?: convMatch?.avatarColor?.takeIf { it.isNotBlank() }
            ?: "#0066E6"
        val callerAvatar = contact?.avatarUri ?: convMatch?.avatarUri

        callAutoDismissJob?.cancel()
        isCurrentCallCaller = false
        _callState.value = ActiveCallUiState(
            phase = CallPhase.INCOMING_RINGING,
            callId = call.id,
            roomId = call.roomId.orEmpty(),
            peerUserId = call.callerId,
            peerName = callerName,
            peerAvatarColor = callerColor,
            peerAvatarUri = callerAvatar,
            isVideo = call.isVideo,
            isSpeakerOn = call.isVideo
        )
        liveKitCallManager.startIncomingRingtone(vibrate = session.vibrationEnabled)
        startRingingTimeout(call.id, isCaller = false)

        // Always refresh caller name and avatar_url from public.chat_profiles (including clearing when removed)
        viewModelScope.launch {
            val profile = com.example.data.remote.SupabaseChatService
                .fetchMyProfile(call.callerId)
                .getOrNull()
            if (profile != null && _callState.value.callId == call.id && _callState.value.phase != CallPhase.IDLE) {
                _callState.update {
                    it.copy(
                        peerName = profile.displayName.takeIf { d -> d.isNotBlank() }
                            ?: profile.username?.takeIf { u -> u.isNotBlank() }
                            ?: it.peerName,
                        peerAvatarUri = profile.avatarUrl
                    )
                }
            }
        }
    }

    private fun handleCallUpdate(call: CallRowDto) {
        val current = _callState.value
        if (shouldIgnoreCallUpdate(current.callId, current.phase, call.id)) return
        if (current.isGroupCall || call.isGroupCall) {
            when (call.status.lowercase()) {
                "accepted", "active", "connected" -> {
                    hasGroupCallBeenAnswered = true
                    callTimeoutJob?.cancel()
                    if (current.isStarter && current.phase == CallPhase.OUTGOING_RINGING) {
                        liveKitCallManager.stopRingtone()
                        _callState.update {
                            it.copy(
                                phase = if (liveKitCallManager.hasRemoteParticipant.value) CallPhase.CONNECTED else CallPhase.CONNECTING,
                                statusNote = null
                            )
                        }
                        if (liveKitCallManager.hasRemoteParticipant.value) {
                            startCallTimer(call.id)
                        }
                    }
                }
                "declined", "rejected" -> Unit // Decline only closes the decliner's own screen
                "ended", "cancelled", "canceled" -> finishCallUi("Call ended")
                "missed" -> {
                    val amCaller = current.isStarter || isSignalFromMe(call.callerId, sessionState.value)
                    finishCallUi(resolveMissedCallScreenNote(isCaller = amCaller))
                }
            }
            return
        }
        when (call.status.lowercase()) {
            "accepted", "active", "connected" -> {
                callTimeoutJob?.cancel()
                liveKitCallManager.stopRingtone()
                if (isCurrentCallCaller && current.phase == CallPhase.OUTGOING_RINGING) {
                    _callState.update {
                        it.copy(
                            phase = if (liveKitCallManager.hasRemoteParticipant.value) CallPhase.CONNECTED else CallPhase.CONNECTING,
                            statusNote = null
                        )
                    }
                    if (liveKitCallManager.hasRemoteParticipant.value) {
                        startCallTimer(call.id)
                    }
                }
            }
            "declined", "rejected" -> finishCallUi("Declined")
            "ended", "cancelled", "canceled" -> finishCallUi("Call ended")
            "missed" -> {
                val amCaller = isCurrentCallCaller || isSignalFromMe(call.callerId, sessionState.value)
                finishCallUi(resolveMissedCallScreenNote(isCaller = amCaller))
            }
        }
    }

    fun acceptIncomingCall() {
        val current = _callState.value
        if (current.phase != CallPhase.INCOMING_RINGING || current.callId.isBlank()) {
            finishCallUi("Call expired")
            return
        }
        liveKitCallManager.stopRingtone()
        callTimeoutJob?.cancel()
        _callState.update { it.copy(phase = CallPhase.CONNECTING, statusNote = "Connecting…") }

        if (current.isGroupCall) {
            // Non-starters join via existing livekit-token function without modifying calls.status
            viewModelScope.launch {
                val connectRes = connectToLiveKitForCall(
                    callId = current.callId,
                    isVideo = current.isVideo,
                    speakerOn = current.isSpeakerOn,
                    micMuted = current.isMicMuted,
                    cameraOff = current.isCameraOff
                )
                connectRes.onFailure { err ->
                    showBanner(err.localizedMessage ?: "Could not join group call")
                    finishCallUi(err.localizedMessage ?: "Connection failed")
                }
            }
            return
        }

        viewModelScope.launch {
            patchLocalCallStatus(current.callId, SupabaseCallService.STATUS_ACCEPTED)
            SupabaseCallService.updateCallStatus(current.callId, SupabaseCallService.STATUS_ACCEPTED)
                .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                .onFailure { err ->
                    showBanner(err.localizedMessage ?: "Could not accept call")
                    finishCallUi("Call failed")
                    return@launch
                }

            val connectRes = connectToLiveKitForCall(
                callId = current.callId,
                isVideo = current.isVideo,
                speakerOn = current.isSpeakerOn,
                micMuted = current.isMicMuted,
                cameraOff = current.isCameraOff
            )
            connectRes.onFailure { err ->
                SupabaseCallService.updateCallStatus(current.callId, SupabaseCallService.STATUS_ENDED)
                showBanner(err.localizedMessage ?: "Could not connect to call")
                finishCallUi(err.localizedMessage ?: "Connection failed")
            }
        }
    }

    fun declineIncomingCall() {
        val current = _callState.value
        if (current.phase == CallPhase.IDLE) return
        val callId = current.callId
        if (current.isGroupCall) {
            if (callId.isNotBlank()) {
                declinedGroupCallIds.add(callId)
            }
            finishCallUi("Declined")
            return
        }
        finishCallUi("Declined")
        if (callId.isNotBlank()) {
            patchLocalCallStatus(callId, SupabaseCallService.STATUS_DECLINED)
            viewModelScope.launch {
                SupabaseCallService.updateCallStatus(callId, SupabaseCallService.STATUS_DECLINED)
                    .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
            }
        }
    }

    fun endActiveCall(statusNote: String = "Call ended") {
        val current = _callState.value
        if (current.phase == CallPhase.IDLE) return
        val callId = current.callId
        if (current.isGroupCall) {
            if (current.isStarter) {
                val wasUnansweredRinging = !hasGroupCallBeenAnswered && current.phase == CallPhase.OUTGOING_RINGING
                val targetStatus = if (wasUnansweredRinging) {
                    SupabaseCallService.STATUS_MISSED
                } else {
                    SupabaseCallService.STATUS_ENDED
                }
                val effectiveNote = if (wasUnansweredRinging && statusNote == "Call ended") "No answer" else statusNote
                finishCallUi(effectiveNote)
                if (callId.isNotBlank()) {
                    patchLocalCallStatus(callId, targetStatus)
                    viewModelScope.launch {
                        SupabaseCallService.updateCallStatus(callId, targetStatus)
                            .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
                    }
                }
            } else {
                // Non-starter leaves without modifying call status
                finishCallUi("Left call")
            }
            return
        }
        // If the caller hangs up while still ringing, persist "missed" instead of "ended"
        val wasCallerRinging = isCurrentCallCaller && current.phase == CallPhase.OUTGOING_RINGING
        val targetStatus = if (wasCallerRinging) {
            SupabaseCallService.STATUS_MISSED
        } else {
            SupabaseCallService.STATUS_ENDED
        }
        val effectiveNote = if (wasCallerRinging && statusNote == "Call ended") "No answer" else statusNote
        finishCallUi(effectiveNote)
        if (callId.isNotBlank()) {
            patchLocalCallStatus(callId, targetStatus)
            viewModelScope.launch {
                SupabaseCallService.updateCallStatus(callId, targetStatus)
                    .onSuccess { updated -> if (updated != null) upsertCallHistoryRow(updated) }
            }
        }
    }

    fun toggleCallMute() {
        val next = !_callState.value.isMicMuted
        _callState.update { it.copy(isMicMuted = next) }
        viewModelScope.launch {
            liveKitCallManager.setMicMuted(next)
        }
    }

    fun toggleCallSpeaker() {
        val next = !_callState.value.isSpeakerOn
        liveKitCallManager.setSpeakerphone(next)
        _callState.update { it.copy(isSpeakerOn = next) }
    }

    fun toggleCallCamera() {
        val next = !_callState.value.isCameraOff
        _callState.update { it.copy(isCameraOff = next) }
        viewModelScope.launch {
            liveKitCallManager.setCameraOff(next)
        }
    }

    fun switchCallCamera() {
        liveKitCallManager.switchCamera()
    }

    fun saveHardwareVaultConfig(
        supabaseUrl: String,
        supabaseKey: String,
        backendProxyUrl: String
    ) {
        viewModelScope.launch {
            HardwareVaultManager.saveVaultConfig(
                context = appContext,
                supabaseUrl = supabaseUrl,
                supabaseKey = "",
                backendProxyUrl = backendProxyUrl
            )
            _vaultConfig.value = SupabaseClientManager.initializeFromVault(appContext)
            showBanner("Edge Function Access-Point updated (Zero keys in APK)")
        }
    }

    fun clearHardwareVaultConfig() {
        viewModelScope.launch {
            HardwareVaultManager.clearVault(appContext)
            _vaultConfig.value = SupabaseClientManager.initializeFromVault(appContext)
            showBanner("Hardware Vault cleared")
        }
    }

    fun showBanner(message: String) {
        viewModelScope.launch {
            _bannerNotification.value = message
            delay(if (message.length > 60) 6000L else 3200L)
            if (_bannerNotification.value == message) {
                _bannerNotification.value = null
            }
        }
    }

    fun dismissBanner() {
        _bannerNotification.value = null
    }

    // --- Auth Actions ---

    fun signInWithPassword(email: String, password: String, onSuccess: () -> Unit) {
        if (email.isBlank() || password.isBlank()) {
            showBanner("Please enter your email or username and password")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val result = repository.signInWithPassword(email, password)
            _isAuthLoading.value = false
            result.onSuccess { data ->
                val signInTime = System.currentTimeMillis()
                SupabaseSessionManager.setSessionTokens(data.accessToken, data.refreshToken)
                recordNewSignInSession(signInTime)
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken, data.displayName)
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    avatarUri = data.avatarUri,
                    signedInAtMillis = signInTime
                )
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Sign in failed")
            }
        }
    }

    fun verifySignInAndRequestOtp(
        identifier: String,
        password: String,
        onVerificationSent: (String) -> Unit
    ) {
        if (identifier.isBlank() || password.isBlank()) {
            showBanner("Please enter your email or username and password")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val result = repository.verifyPasswordAndSendSignInOtp(identifier, password)
            _isAuthLoading.value = false
            result.onSuccess { verifiedEmail ->
                showBanner("Verification code sent to $verifiedEmail! Please check your email inbox.")
                onVerificationSent(verifiedEmail)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Invalid email or password")
            }
        }
    }

    fun signUpAndRequestVerification(
        email: String,
        password: String,
        displayName: String,
        username: String,
        bio: String,
        avatarColor: String,
        onVerificationSent: () -> Unit
    ) {
        if (email.isBlank() || password.length < 6 || displayName.isBlank()) {
            showBanner("Please provide display name, valid email, and a 6+ character password")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val result = repository.signUpAndSendVerificationCode(
                email = email,
                password = password,
                displayName = displayName,
                username = username,
                bio = bio,
                avatarColor = avatarColor
            )
            _isAuthLoading.value = false
            result.onSuccess { msg ->
                showBanner(msg)
                onVerificationSent()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to sign up")
            }
        }
    }

    fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String,
        username: String,
        bio: String,
        avatarColor: String,
        onSuccess: () -> Unit
    ) {
        if (email.isBlank() || password.length < 6 || displayName.isBlank()) {
            showBanner("Please provide display name, valid email, and a 6+ character password")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val result = repository.signUpWithEmail(
                email = email,
                password = password,
                displayName = displayName,
                username = username,
                bio = bio,
                avatarColor = avatarColor
            )
            _isAuthLoading.value = false
            result.onSuccess { data ->
                val signInTime = System.currentTimeMillis()
                SupabaseSessionManager.setSessionTokens(data.accessToken, data.refreshToken)
                recordNewSignInSession(signInTime)
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken, data.displayName)
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    avatarUri = data.avatarUri,
                    signedInAtMillis = signInTime
                )
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Sign up failed")
            }
        }
    }

    fun requestEmailOtp(
        email: String,
        displayName: String = "",
        username: String = "",
        onOtpSent: () -> Unit
    ) {
        if (email.isBlank()) {
            showBanner("Enter your Email Address or Username to receive a 6-digit code")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.sendEmailOtpCode(email, displayName, username)
            _isAuthLoading.value = false
            res.onSuccess { msg ->
                showBanner(msg)
                onOtpSent()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to send verification code")
            }
        }
    }

    fun requestPasswordReset(email: String, onSent: () -> Unit) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank()) {
            showBanner("Please enter your email address to reset password")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.sendPasswordResetOtp(cleanEmail)
            _isAuthLoading.value = false
            res.onSuccess { msg ->
                showBanner(msg)
                onSent()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to send password reset code")
            }
        }
    }

    fun verifyPasswordReset(
        email: String,
        otpCode: String,
        newPassword: String,
        onSuccess: () -> Unit
    ) {
        val cleanCode = otpCode.trim()
        if (cleanCode.length < 6) {
            showBanner("Please enter the 6-digit recovery code from your email")
            return
        }
        if (newPassword.trim().length < 6) {
            showBanner("New password must be at least 6 characters")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.verifyPasswordReset(email, cleanCode, newPassword)
            _isAuthLoading.value = false
            res.onSuccess { data ->
                val signInTime = System.currentTimeMillis()
                SupabaseSessionManager.setSessionTokens(data.accessToken, data.refreshToken)
                recordNewSignInSession(signInTime)
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken, data.displayName)
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    avatarUri = data.avatarUri,
                    signedInAtMillis = signInTime
                )
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Invalid or expired recovery code")
            }
        }
    }

    fun verifyEmailOtp(
        email: String,
        otpCode: String,
        displayName: String = "",
        username: String = "",
        avatarColor: String = "#0066E6",
        onSuccess: () -> Unit
    ) {
        if (otpCode.trim().length < 6) {
            showBanner("Please enter the complete 6-digit verification code")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.verifyEmailOtpCode(email, otpCode, displayName, username, avatarColor)
            _isAuthLoading.value = false
            res.onSuccess { data ->
                val signInTime = System.currentTimeMillis()
                SupabaseSessionManager.setSessionTokens(data.accessToken, data.refreshToken)
                recordNewSignInSession(signInTime)
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken, data.displayName)
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    avatarUri = data.avatarUri,
                    signedInAtMillis = signInTime
                )
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Invalid verification code")
            }
        }
    }

    fun setGoogleAuthError(message: String?) {
        _googleAuthError.value = message?.takeIf { it.isNotBlank() }
    }

    fun signInWithGoogle(
        idToken: String,
        rawNonce: String,
        email: String,
        displayName: String,
        avatarUri: String? = null,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _googleAuthError.value = null
            _isAuthLoading.value = true
            val res = repository.signInWithGoogle(
                idToken = idToken,
                rawNonce = rawNonce,
                googleEmail = email,
                googleDisplayName = displayName,
                googleAvatarUri = avatarUri
            )
            _isAuthLoading.value = false
            res.onSuccess { data ->
                val signInTime = System.currentTimeMillis()
                _googleAuthError.value = null
                SupabaseSessionManager.setSessionTokens(data.accessToken, data.refreshToken)
                recordNewSignInSession(signInTime)
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken, data.displayName)
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    avatarUri = data.avatarUri,
                    signedInAtMillis = signInTime
                )
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                val detail = err.message?.takeIf { it.isNotBlank() }
                    ?: err.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Supabase signInWithIdToken [${err.javaClass.simpleName}]: No error details."
                _googleAuthError.value = detail
                showBanner(detail)
            }
        }
    }

    fun setRememberedLogin(login: String) {
        viewModelScope.launch {
            prefsRepository.setRememberedLogin(login)
        }
    }

    fun requestEmailChangeCode(newEmail: String, onSent: () -> Unit = {}) {
        val clean = newEmail.trim().lowercase()
        if (clean.isBlank() || !clean.contains("@")) {
            showBanner("Please enter a valid new email address")
            return
        }
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.requestEmailChangeOtp(clean)
            _isAuthLoading.value = false
            res.onSuccess { msg ->
                showBanner(msg)
                onSent()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to send verification code")
            }
        }
    }

    fun verifyAndChangeEmail(newEmail: String, code: String, onSuccess: () -> Unit) {
        val cleanEmail = newEmail.trim().lowercase()
        val cleanCode = code.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            showBanner("Please enter a valid new email address")
            return
        }
        if (cleanCode.length < 6) {
            showBanner("Please enter the 6-digit verification code")
            return
        }
        val uid = sessionState.value.userId
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.verifyEmailChangeOtp(uid, cleanEmail, cleanCode)
            _isAuthLoading.value = false
            res.onSuccess { msg ->
                prefsRepository.updateEmail(cleanEmail)
                showBanner(msg)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Invalid or expired verification code")
            }
        }
    }

    fun changeAccountPassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        onSuccess: () -> Unit
    ) {
        if (newPassword.trim().length < 6) {
            showBanner("New password must be at least 6 characters")
            return
        }
        if (newPassword != confirmPassword) {
            showBanner("New passwords do not match")
            return
        }
        val email = sessionState.value.email
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.changeAccountPassword(email, currentPassword, newPassword)
            _isAuthLoading.value = false
            res.onSuccess { msg ->
                showBanner(msg)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to update password")
            }
        }
    }

    fun clearDeleteAccountError() {
        _deleteAccountError.value = null
    }

    fun deleteAccount(context: Context? = null, onDeleted: () -> Unit = {}) {
        if (_isDeletingAccount.value) return
        viewModelScope.launch {
            _isDeletingAccount.value = true
            _deleteAccountError.value = null
            try {
                val activeToken = SupabaseClientManager.currentAccessToken
                    ?: sessionState.value.accessToken
                val res = com.example.data.remote.SupabaseAccountDeletionService
                    .deleteCurrentAccount(accessTokenOverride = activeToken)
                res.onSuccess {
                    prefsRepository.setRememberedLogin("")
                    performSignOutCleanup(
                        context = context,
                        bannerMessage = "Your account has been permanently deleted"
                    )
                    onDeleted()
                }.onFailure { err ->
                    val message = err.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to delete account. Please try again."
                    _deleteAccountError.value = message
                    showBanner(message)
                }
            } finally {
                _isDeletingAccount.value = false
            }
        }
    }

    fun signOut(context: Context? = null, bannerMessage: String = "Signed out of VibeChat") {
        viewModelScope.launch {
            performSignOutCleanup(context = context, bannerMessage = bannerMessage)
        }
    }

    private suspend fun performSignOutCleanup(
        context: Context? = null,
        bannerMessage: String = "Signed out of VibeChat"
    ) {
        activeSessionEpoch++
        proactiveRefreshJob?.cancel()
        sessionMaxAgeJob?.cancel()
        pendingSessionExpirySignOut = false
        if (bannerMessage != SupabaseSessionManager.SESSION_EXPIRED_MESSAGE) {
            _loginNotice.value = null
        }
        sessionInitJob?.cancel()
        messagesJob?.cancel()
        conversationJob?.cancel()
        typingIdleJob?.cancel()
        callTimerJob?.cancel()
        callTimeoutJob?.cancel()
        callAutoDismissJob?.cancel()
        isCurrentCallCaller = false
        liveKitCallManager.disposeCall()
        _callState.value = ActiveCallUiState()
        realtimeClient.disconnect()
        _needsUsernameSetup.value = false
        _usernameSetupError.value = null
        _exactUserSearchState.value = com.example.ui.components.ExactUserSearchState.Idle
        searchChatPeopleJob?.cancel()
        searchSupabaseJob?.cancel()
        _chatPeopleSearchResults.value = emptyList()
        _supabaseSearchResults.value = emptyList()
        _chatSearchQuery.value = ""
        _contactSearchQuery.value = ""
        _selectedChatFilter.value = ChatFilterType.ALL
        _selectedContactFilter.value = ContactFilterType.ALL
        _replyingToMessage.value = null
        _activeConversationId.value = null
        _activeConversation.value = null
        _activeConversationMessages.value = emptyList()
        _blockedUserIds.value = emptySet()
        _editedMessageIds.value = emptySet()
        _communities.value = emptyList()
        _activeCommunityDetail.value = null
        _isLoadingCommunities.value = false
        _isLoadingCommunityDetail.value = false
        _isSubmittingCommunityAction.value = false
        _announcementRoomIds.value = emptySet()
        _adminAnnouncementRoomIds.value = emptySet()
        _channels.value = emptyList()
        _channelRoomIds.value = emptySet()
        _adminChannelRoomIds.value = emptySet()
        _isLoadingChannels.value = false
        _channelSearchQuery.value = ""
        _channelSearchResults.value = emptyList()
        _isSearchingChannels.value = false
        _isSubmittingChannelAction.value = false
        _isStatusLoading.value = false
        _isPostingStatus.value = false
        _statusError.value = null
        _statusViewersById.value = emptyMap()
        _isStatusViewersLoading.value = false
        _statusViewersError.value = null
        sessionInitJob?.cancel()
        chatRefreshJob?.cancel()
        lastChatSyncAttemptMillis = 0L
        hiddenMessageIds.clear()
        SupabaseSessionManager.clearTokens()
        com.example.data.remote.SupabaseVoiceNoteService.clearCache()
        com.example.data.remote.SupabaseChatMediaService.clearCache()
        com.example.data.remote.SupabaseStatusService.clearCache()
        val previousUserId = sessionState.value.userId
        CallHistoryCache.clear(appContext, previousUserId)
        SyncProfiler.reset()
        _callHistory.value = emptyList()
        _hasMoreOlderByRoom.value = emptyMap()
        _loadingOlderRoomIds.value = emptySet()
        _uploadingMediaItems.value = emptyList()
        _failedMediaSends.value = emptyList()
        repository.clearCachedChatsForSignOut(context = appContext, userId = previousUserId)
        prefsRepository.clearSession()
        if (context != null) {
            com.example.util.GoogleAuthManager.signOut(context, viewModelScope)
        }
        showBanner(bannerMessage)
    }

    // --- Cloud Sync ---

    fun refreshChatsOnResume() {
        val session = sessionState.value
        val token = SupabaseClientManager.currentAccessToken ?: session.accessToken
        if (!session.isLoggedIn || session.userId.isBlank()) return
        if (session.signedInAtMillis > 0L) {
            if (SupabaseSessionManager.isSessionMaxAgeExceeded(session.signedInAtMillis)) {
                handleSessionMaxAgeExpired()
                return
            }
            scheduleSessionMaxAgeTimer(session.signedInAtMillis)
        }
        if (token.isNullOrBlank()) return
        SupabaseSessionManager.setSessionTokens(token, session.refreshToken)

        val now = System.currentTimeMillis()
        val shouldSyncChats = (now - lastChatSyncAttemptMillis >= 5_000L) &&
            chatRefreshJob?.isActive != true &&
            sessionInitJob?.isActive != true
        if (!shouldSyncChats) {
            // Even when skipping a duplicate room sync, refresh an expiring/expired token on return
            if (SupabaseSessionManager.isTokenExpiringSoon(token)) {
                viewModelScope.launch {
                    SupabaseSessionManager.ensureFreshAccessToken(forceRefresh = false)
                }
            }
            return
        }
        lastChatSyncAttemptMillis = now
        chatRefreshJob = viewModelScope.launch {
            if (SupabaseSessionManager.isTokenExpiringSoon(token)) {
                SupabaseSessionManager.ensureFreshAccessToken(forceRefresh = false)
            }
            val activeToken = SupabaseClientManager.currentAccessToken
            if (activeToken.isNullOrBlank() || !sessionState.value.isLoggedIn) return@launch
            scheduleProactiveTokenRefresh(activeToken)
            realtimeClient.connect(session.userId, session.username)
            repository.syncChatRoomsFromSupabase(
                currentUserId = session.userId,
                selfDisplayName = session.displayName,
                selfUsername = session.username,
                context = appContext
            )
            launch { refreshCallHistory(session.userId) }
            val savedIds = allProfiles.value
                .filter { it.isSavedContact }
                .map { it.id }
                .toSet()
            if (savedIds.isNotEmpty()) {
                launch {
                    repository.refreshPeerAvatarsFromChatProfiles(
                        userIds = savedIds,
                        excludeUserIds = setOf(session.userId)
                    )
                }
            }
        }
    }

    fun syncWithSupabaseCloud() {
        val session = sessionState.value
        val uid = session.userId.ifBlank { "user_default" }
        viewModelScope.launch {
            _isSyncingCloud.value = true
            var roomSyncRes: Result<Int>? = null
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank() && session.userId.isNotBlank()) {
                lastChatSyncAttemptMillis = System.currentTimeMillis()
                roomSyncRes = repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                refreshStatuses()
                refreshCallHistory(session.userId)
            }
            val res = repository.syncWithSupabase(uid, session.email)
            _isSyncingCloud.value = false
            when {
                roomSyncRes != null && roomSyncRes.isFailure -> {
                    val err = roomSyncRes.exceptionOrNull()
                    showBanner(err?.localizedMessage ?: "Couldn't load your chats. Please try again.")
                }
                res.isSuccess -> showBanner(res.getOrThrow())
                roomSyncRes != null && roomSyncRes.isSuccess -> {
                    val count = roomSyncRes.getOrDefault(0)
                    showBanner(if (count == 1) "Synced 1 chat" else "Synced $count chats")
                }
                else -> showBanner(res.exceptionOrNull()?.localizedMessage ?: "Configure Backend Proxy or Hardware Vault in Settings first")
            }
        }
    }

    // --- Conversation & Message Actions ---

    /**
     * Local filter only — NEVER lists or suggests users as the user types.
     */
    fun setChatSearchQuery(query: String) {
        _chatSearchQuery.value = query
        searchChatPeopleJob?.cancel()
        _chatPeopleSearchResults.value = emptyList()
    }

    fun setChatFilter(filter: ChatFilterType) {
        _selectedChatFilter.value = filter
        if (filter == ChatFilterType.COMMUNITIES) {
            loadCommunities()
        } else if (filter == ChatFilterType.CHANNELS) {
            loadChannels()
        }
    }

    /**
     * Local filter only — NEVER lists or suggests users as the user types.
     */
    fun setContactSearchQuery(query: String) {
        _contactSearchQuery.value = query
        searchSupabaseJob?.cancel()
        _supabaseSearchResults.value = emptyList()
    }

    /**
     * Rule 2: Find people ONLY when the user types a full username and taps Search.
     * Calls RPC search_user(p_username).
     */
    fun searchExactUserByUsername(rawUsername: String) {
        val clean = rawUsername.trim().removePrefix("@")
        if (clean.isBlank()) {
            _exactUserSearchState.value = com.example.ui.components.ExactUserSearchState.Idle
            return
        }
        viewModelScope.launch {
            _exactUserSearchState.value = com.example.ui.components.ExactUserSearchState.Loading
            val res = com.example.data.remote.SupabaseChatService.searchUserExact(clean)
            res.onSuccess { user ->
                _exactUserSearchState.value = if (user != null) {
                    com.example.ui.components.ExactUserSearchState.Found(user)
                } else {
                    com.example.ui.components.ExactUserSearchState.NotFound(clean)
                }
            }.onFailure { err ->
                _exactUserSearchState.value = com.example.ui.components.ExactUserSearchState.Error(
                    err.localizedMessage ?: "User search failed"
                )
            }
        }
    }

    fun clearExactUserSearch() {
        _exactUserSearchState.value = com.example.ui.components.ExactUserSearchState.Idle
    }

    /**
     * Rule 2: Start chat ONLY after exact search using start_chat_by_username(p_username).
     */
    fun startChatByExactUsername(
        username: String,
        onRoomReady: (String) -> Unit
    ) {
        val clean = username.trim().removePrefix("@")
        if (clean.isBlank()) return
        val foundUser = (_exactUserSearchState.value as? com.example.ui.components.ExactUserSearchState.Found)
            ?.user
            ?.takeIf { it.username.equals(clean, ignoreCase = true) }
        viewModelScope.launch {
            _isStartingExactChat.value = true
            val res = com.example.data.remote.SupabaseChatService.startChatByUsername(clean)
            _isStartingExactChat.value = false
            res.onSuccess { roomId ->
                val currentUid = SupabaseChatService.resolveSelfUuid(sessionState.value.userId)
                    ?: sessionState.value.userId
                val resolvedPeerId = foundUser?.id?.takeIf { SupabaseChatService.isUuid(it) }
                    ?: SupabaseChatService.fetchRoomPeerUserId(roomId, currentUid).getOrNull()
                    ?: SupabaseChatService.resolveProfileUserIdByUsername(clean).getOrNull()
                    ?: ""
                repository.ensureRoomPlaceholder(
                    roomId = roomId,
                    currentUserId = currentUid,
                    peerId = resolvedPeerId,
                    peerUsername = foundUser?.username ?: clean,
                    peerDisplayName = foundUser?.displayName?.ifBlank { foundUser.username } ?: clean,
                    peerAvatarUrl = foundUser?.avatarUrl
                )
                openConversation(roomId)
                onRoomReady(roomId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not start chat with @$clean")
            }
        }
    }

    fun addContactFromSupabase(profile: UserProfileEntity) {
        viewModelScope.launch {
            repository.saveContact(profile)
            showBanner("Added @${profile.username} to your contacts!")
        }
    }

    fun setContactFilter(filter: ContactFilterType) {
        _selectedContactFilter.value = filter
    }

    fun openConversation(conversationId: String) {
        _activeConversationId.value = conversationId
        _replyingToMessage.value = null
        clearSpellCheck()
        clearTranslation()
        resetRewriteState()

        messagesJob?.cancel()
        conversationJob?.cancel()

        // Presence: announce active room & not typing yet
        realtimeClient.trackPresence(conversationId, isTyping = false)

        viewModelScope.launch {
            val session = sessionState.value
            val isSelfChat = conversationId.startsWith("conv_self_")
            val openTs = System.currentTimeMillis()
            if (!isSelfChat && session.userId.isNotBlank()) {
                val cachedHasMore = SyncCursorStore.getRoomHasMoreOlder(appContext, session.userId, conversationId)
                _hasMoreOlderByRoom.update { it + (conversationId to cachedHasMore) }
            }
            repository.markConversationRead(conversationId, session.userId, openTs)
            if (!isSelfChat && session.readReceiptsEnabled && session.userId.isNotBlank()) {
                realtimeClient.sendReadReceipt(conversationId, session.userId, openTs)
            }
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank() && !isSelfChat) {
                // Run read RPCs, call history refresh, and paged/delta message fetch in parallel
                launch {
                    SupabaseChatService.markChatRead(conversationId).onSuccess { serverTs ->
                        repository.recordSelfReadTimestamp(conversationId, maxOf(serverTs ?: 0L, openTs))
                    }
                    SupabaseChatService.markChat(conversationId, read = true)
                }
                refreshCallsForConversation(conversationId, session.userId)
                val syncRes = repository.syncChatMessagesPageForRoom(
                    roomId = conversationId,
                    currentUserId = session.userId,
                    context = appContext
                )
                syncRes.onSuccess { page ->
                    _hasMoreOlderByRoom.update { it + (conversationId to page.hasMoreOlder) }
                    if (page.editedIds.isNotEmpty()) {
                        _editedMessageIds.value = _editedMessageIds.value + page.editedIds
                    }
                    val maxTs = page.rows.maxOfOrNull { it.createdAtMillis } ?: 0L
                    if (_activeConversationId.value == conversationId) {
                        val readUpTo = maxOf(System.currentTimeMillis(), maxTs)
                        repository.markConversationRead(conversationId, session.userId, readUpTo)
                        if (maxTs > openTs) {
                            SupabaseChatService.markChatRead(conversationId).onSuccess { serverTs ->
                                repository.recordSelfReadTimestamp(conversationId, maxOf(serverTs ?: 0L, readUpTo))
                            }
                        }
                    }
                    if (session.readReceiptsEnabled && session.userId.isNotBlank()) {
                        realtimeClient.sendReadReceipt(
                            roomId = conversationId,
                            readerId = session.userId,
                            readUpToMillis = maxOf(System.currentTimeMillis(), maxTs)
                        )
                    }
                }
            } else if (!isSelfChat) {
                repository.syncConversationMessagesFromSupabase(conversationId)
            }
        }

        conversationJob = viewModelScope.launch {
            repository.observeConversation(conversationId).collect { conv ->
                _activeConversation.value = conv
            }
        }

        messagesJob = viewModelScope.launch {
            repository.observeMessages(conversationId).collect { list ->
                _activeConversationMessages.value = list.filterNot { hiddenMessageIds.contains(it.id) }
                if (sessionState.value.replySuggestionsEnabled) {
                    loadSmartReplies(list, sessionState.value.userId)
                } else {
                    dismissSmartReplies()
                }
            }
        }
    }

    fun loadOlderMessages(conversationId: String) {
        val session = sessionState.value
        if (conversationId.isBlank() || conversationId.startsWith("conv_self_")) return
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        if (_loadingOlderRoomIds.value.contains(conversationId)) return
        if (_hasMoreOlderByRoom.value[conversationId] == false) return
        _loadingOlderRoomIds.update { it + conversationId }
        viewModelScope.launch {
            try {
                val res = repository.loadOlderMessagesForRoom(
                    roomId = conversationId,
                    currentUserId = session.userId,
                    context = appContext
                )
                res.onSuccess { page ->
                    _hasMoreOlderByRoom.update { it + (conversationId to page.hasMoreOlder) }
                    if (page.editedIds.isNotEmpty()) {
                        _editedMessageIds.value = _editedMessageIds.value + page.editedIds
                    }
                }
            } finally {
                _loadingOlderRoomIds.update { it - conversationId }
            }
        }
    }

    fun closeActiveConversation() {
        typingIdleJob?.cancel()
        realtimeClient.trackPresence(roomId = null, isTyping = false)
        _activeConversationId.value = null
        _replyingToMessage.value = null
        clearSpellCheck()
        dismissSmartReplies()
        clearTranslation()
        resetRewriteState()
    }

    fun onTypingChanged(isTyping: Boolean) {
        val roomId = _activeConversationId.value ?: return
        typingIdleJob?.cancel()
        realtimeClient.trackPresence(roomId, isTyping = isTyping)
        if (isTyping) {
            typingIdleJob = viewModelScope.launch {
                delay(2_200L)
                realtimeClient.trackPresence(roomId, isTyping = false)
            }
        }
    }

    fun setReplyingToMessage(message: MessageEntity?) {
        _replyingToMessage.value = message
    }

    fun sendTextMessage(text: String, messageType: String = "TEXT", mediaUri: String? = null) {
        val convId = _activeConversationId.value ?: return
        if (!canPostInRoom(convId)) {
            showBanner(
                if (isChannelRoom(convId)) "Only the channel admin can post in this channel"
                else "Only admins can post in Announcements"
            )
            return
        }
        val cleanText = text.trim()
        if (cleanText.isEmpty() && mediaUri == null) return

        val session = sessionState.value
        val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val conv = _activeConversation.value
        if (conv != null && !conv.isGroup) {
            val otherId = conv.participantIds().firstOrNull { 
                it != session.userId && 
                !it.equals(session.email, ignoreCase = true) && 
                !it.equals(myCanonical, ignoreCase = true) 
            }
            val otherContact = allContacts.value.firstOrNull { 
                it.id == otherId || 
                it.email.equals(otherId, ignoreCase = true) || 
                it.displayName.equals(conv.name, ignoreCase = true) 
            }
            if (otherContact?.isBlocked == true) {
                showBanner("Unblock ${otherContact.displayName} to send messages")
                return
            }
        }

        val senderId = session.userId.ifBlank { myCanonical }
        val senderName = session.displayName.ifBlank { "You" }
        val replyTarget = _replyingToMessage.value
        _replyingToMessage.value = null
        onTypingChanged(false)

        viewModelScope.launch {
            val isSelfChat = convId.startsWith("conv_self_")
            if (messageType == "TEXT" && !isSelfChat && !SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                // Rule 3: Insert ONLY room_id, body, and reply_to into chat_messages
                val remoteRes = com.example.data.remote.SupabaseChatService.sendMessage(
                    roomId = convId,
                    messageBody = cleanText,
                    replyTo = replyTarget?.id
                )
                remoteRes.onSuccess { createdRow ->
                    if (createdRow != null) {
                        repository.upsertRemoteChatMessage(
                            dto = createdRow,
                            currentUserId = senderId,
                            currentUserName = senderName,
                            currentUserColor = session.avatarColor
                        )
                        if (session.readReceiptsEnabled) {
                            realtimeClient.sendReadReceipt(
                                roomId = convId,
                                readerId = senderId,
                                readUpToMillis = maxOf(System.currentTimeMillis(), createdRow.createdAtMillis)
                            )
                        }
                    } else {
                        repository.syncChatMessagesForRoom(convId, senderId)
                    }
                }.onFailure { err ->
                    showBanner(err.localizedMessage ?: "Failed to send message")
                }
            } else {
                repository.sendMessage(
                    conversationId = convId,
                    senderId = senderId,
                    senderName = senderName,
                    senderAvatarColor = session.avatarColor,
                    content = cleanText,
                    messageType = messageType,
                    mediaUri = mediaUri,
                    replyToMessage = replyTarget
                )
                if (!isSelfChat && session.readReceiptsEnabled && senderId.isNotBlank()) {
                    realtimeClient.sendReadReceipt(convId, senderId, System.currentTimeMillis())
                }
            }
        }
    }

    fun sendVoiceMessage(filePath: String?, durationSec: Int, waveformCsv: String) {
        val convId = _activeConversationId.value ?: return
        if (!canPostInRoom(convId)) {
            showBanner(
                if (isChannelRoom(convId)) "Only the channel admin can post in this channel"
                else "Only admins can post in Announcements"
            )
            return
        }
        val session = sessionState.value
        val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val conv = _activeConversation.value
        if (conv != null && !conv.isGroup) {
            val otherId = conv.participantIds().firstOrNull { 
                it != session.userId && 
                !it.equals(session.email, ignoreCase = true) && 
                !it.equals(myCanonical, ignoreCase = true) 
            }
            val otherContact = allContacts.value.firstOrNull { 
                it.id == otherId || 
                it.email.equals(otherId, ignoreCase = true) || 
                it.displayName.equals(conv.name, ignoreCase = true) 
            }
            val isBlockedLocally = otherContact?.isBlocked == true
            val isBlockedRemotely = (otherId != null && _blockedUserIds.value.contains(otherId)) ||
                (otherContact != null && _blockedUserIds.value.contains(otherContact.id))
            if (isBlockedLocally || isBlockedRemotely) {
                val targetName = otherContact?.displayName ?: conv.name
                showBanner("Unblock $targetName to send voice notes")
                return
            }
        }

        if (filePath.isNullOrBlank()) {
            showBanner("Voice note recording is empty")
            return
        }
        val audioFile = java.io.File(filePath)
        if (!audioFile.exists() || !audioFile.isFile || audioFile.length() <= 0L) {
            showBanner("Recorded voice note file could not be found")
            return
        }

        val senderId = session.userId.ifBlank { myCanonical }
        val senderName = session.displayName.ifBlank { "You" }
        val replyTarget = _replyingToMessage.value
        val isSelfChat = convId.startsWith("conv_self_")

        if (!isSelfChat && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to send voice notes")
            return
        }

        viewModelScope.launch {
            if (!isSelfChat) {
                val senderUuid = SupabaseChatService.resolveSelfUuid(session.userId)
                if (senderUuid == null || !SupabaseChatService.isUuid(convId)) {
                    showBanner("Cannot send voice note: valid chat or user ID is missing.")
                    return@launch
                }
                val uploadRes = com.example.data.remote.SupabaseVoiceNoteService.uploadVoiceNote(
                    roomId = convId,
                    userId = senderUuid,
                    audioFile = audioFile
                )
                val audioPath = uploadRes.getOrElse { err ->
                    showBanner(err.localizedMessage ?: "Failed to upload voice note")
                    return@launch
                }

                val sendRes = com.example.data.remote.SupabaseChatService.sendVoiceMessage(
                    roomId = convId,
                    audioPath = audioPath,
                    durationSec = durationSec,
                    waveformCsv = waveformCsv,
                    replyTo = replyTarget?.id
                )
                sendRes.onSuccess { createdRow ->
                    _replyingToMessage.value = null
                    if (createdRow != null) {
                        repository.upsertRemoteChatMessage(
                            dto = createdRow,
                            currentUserId = senderId,
                            currentUserName = senderName,
                            currentUserColor = session.avatarColor
                        )
                        if (session.readReceiptsEnabled) {
                            realtimeClient.sendReadReceipt(
                                roomId = convId,
                                readerId = senderId,
                                readUpToMillis = maxOf(System.currentTimeMillis(), createdRow.createdAtMillis)
                            )
                        }
                    } else {
                        repository.syncChatMessagesForRoom(convId, senderId)
                    }
                    runCatching { audioFile.delete() }
                }.onFailure { err ->
                    com.example.data.remote.SupabaseVoiceNoteService.deleteVoiceNote(audioPath)
                    showBanner(err.localizedMessage ?: "Failed to send voice note")
                }
            } else {
                _replyingToMessage.value = null
                repository.sendMessage(
                    conversationId = convId,
                    senderId = senderId,
                    senderName = senderName,
                    senderAvatarColor = session.avatarColor,
                    content = "Voice message",
                    messageType = "VOICE",
                    mediaUri = filePath,
                    voiceDurationSec = durationSec,
                    waveformCsv = waveformCsv,
                    replyToMessage = replyTarget
                )
            }
        }
    }

    fun sendMediaMessage(
        localFilePath: String,
        mimeType: String,
        displayName: String,
        caption: String,
        messageType: String
    ) {
        val convId = _activeConversationId.value ?: return
        if (!canPostInRoom(convId)) {
            showBanner(
                if (isChannelRoom(convId)) "Only the channel admin can post in this channel"
                else "Only admins can post in Announcements"
            )
            runCatching { java.io.File(localFilePath).delete() }
            return
        }
        val session = sessionState.value
        val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val conv = _activeConversation.value
        if (conv != null && !conv.isGroup) {
            val otherId = conv.participantIds().firstOrNull {
                it != session.userId &&
                    !it.equals(session.email, ignoreCase = true) &&
                    !it.equals(myCanonical, ignoreCase = true)
            }
            val otherContact = allContacts.value.firstOrNull {
                it.id == otherId ||
                    it.email.equals(otherId, ignoreCase = true) ||
                    it.displayName.equals(conv.name, ignoreCase = true)
            }
            val isBlockedLocally = otherContact?.isBlocked == true
            val isBlockedRemotely = (otherId != null && _blockedUserIds.value.contains(otherId)) ||
                (otherContact != null && _blockedUserIds.value.contains(otherContact.id))
            if (isBlockedLocally || isBlockedRemotely) {
                val targetName = otherContact?.displayName ?: conv.name
                showBanner("Unblock $targetName to send attachments")
                runCatching { java.io.File(localFilePath).delete() }
                return
            }
        }

        val cleanType = if (messageType.equals("IMAGE", ignoreCase = true)) "IMAGE" else "FILE"
        val cleanCaption = caption.trim()
        val replyTarget = _replyingToMessage.value
        val isSelfChat = convId.startsWith("conv_self_")

        if (isSelfChat) {
            _replyingToMessage.value = null
            val senderId = session.userId.ifBlank { myCanonical }
            val senderName = session.displayName.ifBlank { "You" }
            val bodyText = if (cleanType == "IMAGE") cleanCaption.ifBlank { "Photo" } else displayName
            viewModelScope.launch {
                repository.sendMessage(
                    conversationId = convId,
                    senderId = senderId,
                    senderName = senderName,
                    senderAvatarColor = session.avatarColor,
                    content = bodyText,
                    messageType = cleanType,
                    mediaUri = localFilePath,
                    replyToMessage = replyTarget
                )
            }
            return
        }

        val uploadId = "media_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}"
        val pending = FailedMediaSend(
            id = uploadId,
            roomId = convId,
            localFilePath = localFilePath,
            mimeType = mimeType,
            displayName = displayName,
            caption = cleanCaption,
            messageType = cleanType,
            replyToId = replyTarget?.id,
            errorMessage = ""
        )
        _replyingToMessage.value = null
        performMediaUpload(pending)
    }

    fun retryMediaUpload(uploadId: String) {
        val existing = _failedMediaSends.value.firstOrNull { it.id == uploadId } ?: return
        _failedMediaSends.update { list -> list.filterNot { it.id == uploadId } }
        performMediaUpload(existing.copy(errorMessage = ""))
    }

    fun dismissFailedMediaUpload(uploadId: String) {
        val existing = _failedMediaSends.value.firstOrNull { it.id == uploadId }
        _failedMediaSends.update { list -> list.filterNot { it.id == uploadId } }
        existing?.let { runCatching { java.io.File(it.localFilePath).delete() } }
    }

    private fun performMediaUpload(item: FailedMediaSend) {
        val session = sessionState.value
        val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val senderId = session.userId.ifBlank { myCanonical }
        val senderName = session.displayName.ifBlank { "You" }

        fun recordFailure(message: String) {
            _uploadingMediaItems.update { list -> list.filterNot { it.id == item.id } }
            _failedMediaSends.update { list ->
                list.filterNot { it.id == item.id } + item.copy(errorMessage = message)
            }
            showBanner(message)
        }

        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            recordFailure("Please sign in to send photos and files.")
            return
        }
        val senderUuid = SupabaseChatService.resolveSelfUuid(session.userId)
        if (senderUuid == null || !SupabaseChatService.isUuid(item.roomId)) {
            recordFailure("Cannot send attachment: valid chat or user ID is missing.")
            return
        }
        val localFile = java.io.File(item.localFilePath)
        if (!localFile.exists() || !localFile.isFile || localFile.length() <= 0L) {
            recordFailure("Selected file could not be found. Please pick it again.")
            return
        }

        val label = if (item.messageType == "IMAGE") {
            item.caption.ifBlank { item.displayName.ifBlank { "Photo" } }
        } else {
            item.displayName.ifBlank { "File" }
        }
        _uploadingMediaItems.update { list ->
            list.filterNot { it.id == item.id } + UploadingMediaItem(
                id = item.id,
                roomId = item.roomId,
                displayName = label,
                messageType = item.messageType
            )
        }

        viewModelScope.launch {
            val uploadRes = com.example.data.remote.SupabaseChatMediaService.uploadMediaFile(
                roomId = item.roomId,
                userId = senderUuid,
                file = localFile,
                mimeType = item.mimeType
            )
            val mediaPath = uploadRes.getOrElse { err ->
                recordFailure(err.localizedMessage ?: "Failed to upload ${label}")
                return@launch
            }

            val bodyText = if (item.messageType == "IMAGE") {
                item.caption.ifBlank { "Photo" }
            } else {
                item.displayName.ifBlank { "File" }
            }
            val sendRes = SupabaseChatService.sendMediaMessage(
                roomId = item.roomId,
                messageType = item.messageType,
                messageBody = bodyText,
                mediaPath = mediaPath,
                mediaMime = item.mimeType,
                mediaName = item.displayName,
                mediaSizeBytes = localFile.length(),
                replyTo = item.replyToId
            )
            sendRes.onSuccess { createdRow ->
                _uploadingMediaItems.update { list -> list.filterNot { it.id == item.id } }
                if (createdRow != null) {
                    repository.upsertRemoteChatMessage(
                        dto = createdRow,
                        currentUserId = senderId,
                        currentUserName = senderName,
                        currentUserColor = session.avatarColor
                    )
                    if (session.readReceiptsEnabled) {
                        realtimeClient.sendReadReceipt(
                            roomId = item.roomId,
                            readerId = senderId,
                            readUpToMillis = maxOf(System.currentTimeMillis(), createdRow.createdAtMillis)
                        )
                    }
                } else {
                    repository.syncChatMessagesForRoom(item.roomId, senderId)
                }
                runCatching { localFile.delete() }
            }.onFailure { err ->
                com.example.data.remote.SupabaseChatMediaService.deleteMedia(mediaPath)
                recordFailure(err.localizedMessage ?: "Failed to send $label")
            }
        }
    }

    fun toggleReaction(messageId: String, emoji: String) {
        val uid = sessionState.value.userId.ifBlank { "user_me" }
        viewModelScope.launch {
            repository.toggleMessageReaction(messageId, emoji, uid)
        }
    }

    fun toggleStarMessage(messageId: String) {
        viewModelScope.launch {
            repository.toggleMessageStarred(messageId)
        }
    }

    fun deleteMessage(messageId: String) {
        deleteMessageForMe(messageId)
    }

    /**
     * Rule 4: Delete for me -> insert message_id into chat_hidden.
     */
    fun deleteMessageForMe(messageId: String) {
        viewModelScope.launch {
            hiddenMessageIds.add(messageId)
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                val res = com.example.data.remote.SupabaseChatService.deleteForMe(messageId)
                res.onFailure { err ->
                    showBanner(err.localizedMessage ?: "Could not hide message on server")
                }
            }
            repository.removeHiddenMessageLocally(messageId)
            showBanner("Message deleted for you")
        }
    }

    /**
     * Rule 4: Delete for everyone -> RPC delete_for_everyone(p_id).
     */
    fun deleteMessageForEveryone(messageId: String) {
        viewModelScope.launch {
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                val res = com.example.data.remote.SupabaseChatService.deleteForEveryone(messageId)
                res.onSuccess {
                    repository.markMessageDeletedForEveryoneLocally(messageId)
                    showBanner("Message deleted for everyone")
                }.onFailure { err ->
                    showBanner(err.localizedMessage ?: "Could not delete message for everyone")
                }
            } else {
                repository.markMessageDeletedForEveryoneLocally(messageId)
                showBanner("Message deleted for everyone")
            }
        }
    }

    /**
     * Rule 4: Edit message -> RPC edit_message(p_id, p_body).
     */
    fun editMessage(messageId: String, newBody: String) {
        val clean = newBody.trim()
        if (clean.isBlank()) {
            showBanner("Edited message cannot be empty")
            return
        }
        viewModelScope.launch {
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                val res = com.example.data.remote.SupabaseChatService.editMessage(messageId, clean)
                res.onSuccess {
                    _editedMessageIds.value = _editedMessageIds.value + messageId
                    repository.updateMessageBodyLocally(messageId, clean)
                    showBanner("Message edited")
                }.onFailure { err ->
                    showBanner(err.localizedMessage ?: "Could not edit message")
                }
            } else {
                _editedMessageIds.value = _editedMessageIds.value + messageId
                repository.updateMessageBodyLocally(messageId, clean)
                showBanner("Message edited")
            }
        }
    }

    fun togglePinConversation(conversationId: String) {
        viewModelScope.launch {
            repository.togglePinConversation(conversationId)
        }
    }

    fun toggleMuteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.toggleMuteConversation(conversationId)
        }
    }

    /**
     * Rule 4: Delete or clear chat -> RPC clear_chat(p_room).
     * Rule 6: Cleared chat has no visible messages, so it disappears from the chat list.
     */
    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank() && !conversationId.startsWith("conv_self_")) {
                val res = com.example.data.remote.SupabaseChatService.clearChat(conversationId)
                res.onFailure { err ->
                    showBanner(err.localizedMessage ?: "Could not clear chat on server")
                }
            }
            repository.clearRoomLocally(conversationId)
            if (_activeConversationId.value == conversationId) {
                closeActiveConversation()
            }
            showBanner("Chat cleared")
        }
    }

    fun openDirectChatWithContact(contact: UserProfileEntity, onChatReady: (String) -> Unit) {
        val session = sessionState.value
        val uid = session.userId.ifBlank { "user_me" }
        viewModelScope.launch {
            val convId = repository.startOrOpenDirectChat(uid, contact, session.email)
            openConversation(convId)
            onChatReady(convId)
        }
    }

    fun openSelfChat(onChatReady: (String) -> Unit) {
        val session = sessionState.value
        val uid = session.userId.ifBlank { "user_me" }
        viewModelScope.launch {
            val convId = repository.startOrOpenSelfChat(
                currentUserId = uid,
                currentUserEmail = session.email,
                currentDisplayName = session.displayName.ifBlank { "You" },
                currentAvatarColor = session.avatarColor,
                currentAvatarUri = session.avatarUri
            )
            openConversation(convId)
            onChatReady(convId)
        }
    }

    fun loadGroupCandidateProfiles() {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        viewModelScope.launch {
            _isLoadingDirectoryProfiles.value = true
            val selfUuid = SupabaseChatService.resolveSelfUuid(session.userId)
            val selfIds = buildSet {
                add(session.userId)
                if (!selfUuid.isNullOrBlank()) add(selfUuid)
            }
            SupabaseChatService.fetchAllChatProfiles(excludeSelfIds = selfIds)
                .onSuccess { profiles ->
                    _directoryProfiles.value = profiles
                }
                .onFailure { err ->
                    showBanner(err.localizedMessage ?: "Couldn't load members")
                }
            _isLoadingDirectoryProfiles.value = false
        }
    }

    fun createNewGroup(
        groupName: String,
        description: String,
        avatarColor: String,
        memberIds: List<String>,
        onGroupCreated: (String) -> Unit
    ) {
        if (groupName.isBlank()) {
            showBanner("Please enter a group name")
            return
        }
        if (memberIds.isEmpty()) {
            showBanner("Please select at least one member")
            return
        }
        val session = sessionState.value
        val uid = session.userId
        val uName = session.displayName.ifBlank { "You" }
        if (uid.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to create a group")
            return
        }
        viewModelScope.launch {
            _isCreatingGroup.value = true
            val result = repository.createGroupConversation(
                currentUserId = uid,
                currentUserName = uName,
                groupName = groupName,
                description = description,
                avatarColor = avatarColor,
                memberIds = memberIds
            )
            _isCreatingGroup.value = false
            result.onSuccess { convId ->
                openConversation(convId)
                showBanner("Group \"${groupName.trim()}\" created!")
                onGroupCreated(convId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not create group")
            }
        }
    }

    fun updateGroupDetails(
        conversationId: String,
        name: String,
        description: String,
        participantIds: List<String>
    ) {
        viewModelScope.launch {
            repository.updateGroupInfo(conversationId, name, description, participantIds)
            showBanner("Group details updated")
        }
    }

    // --- Communities & Channels Access Rules ---

    fun canPostInRoom(roomId: String?): Boolean {
        if (roomId.isNullOrBlank()) return true
        if (_channelRoomIds.value.contains(roomId)) {
            return _adminChannelRoomIds.value.contains(roomId)
        }
        if (_announcementRoomIds.value.contains(roomId)) {
            return _adminAnnouncementRoomIds.value.contains(roomId)
        }
        return true
    }

    fun canCallInRoom(roomId: String?): Boolean {
        if (roomId.isNullOrBlank()) return true
        if (_channelRoomIds.value.contains(roomId)) return false
        if (_announcementRoomIds.value.contains(roomId)) {
            return _adminAnnouncementRoomIds.value.contains(roomId)
        }
        return true
    }

    fun canPostOrCallInRoom(roomId: String?): Boolean =
        canPostInRoom(roomId) && canCallInRoom(roomId)

    fun isChannelRoom(roomId: String?): Boolean =
        !roomId.isNullOrBlank() && _channelRoomIds.value.contains(roomId)

    fun isChannelAdmin(roomId: String?): Boolean =
        !roomId.isNullOrBlank() && _adminChannelRoomIds.value.contains(roomId)

    fun isAnnouncementRoom(roomId: String?): Boolean =
        !roomId.isNullOrBlank() && _announcementRoomIds.value.contains(roomId)

    // --- Channels ---

    fun setChannelSearchQuery(query: String) {
        _channelSearchQuery.value = query
    }

    fun loadChannels() {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        viewModelScope.launch {
            _isLoadingChannels.value = true
            val res = com.example.data.remote.SupabaseChannelService.fetchMyChannels(session.userId)
            res.onSuccess { list ->
                _channels.value = list
                val ids = list.map { it.roomId }.toSet()
                val adminIds = list.filter { it.isAdmin }.map { it.roomId }.toSet()
                _channelRoomIds.value = ids
                _adminChannelRoomIds.value = adminIds
                _channelSearchResults.update { results ->
                    results.map { ch ->
                        ch.copy(
                            isFollowing = ids.contains(ch.roomId),
                            isAdmin = adminIds.contains(ch.roomId) || ch.isAdmin
                        )
                    }
                }
            }.onFailure { err ->
                if (_selectedChatFilter.value == ChatFilterType.CHANNELS) {
                    showBanner(err.localizedMessage ?: "Failed to load channels")
                }
            }
            _isLoadingChannels.value = false
        }
    }

    fun searchChannels(query: String) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        _channelSearchQuery.value = query
        viewModelScope.launch {
            _isSearchingChannels.value = true
            val res = com.example.data.remote.SupabaseChannelService.searchChannels(
                query = query,
                followedRoomIds = _channelRoomIds.value,
                adminRoomIds = _adminChannelRoomIds.value
            )
            res.onSuccess { list ->
                _channelSearchResults.value = list
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to search channels")
            }
            _isSearchingChannels.value = false
        }
    }

    fun createChannel(
        name: String,
        description: String,
        onCreated: (String) -> Unit
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            showBanner("Please enter a channel name")
            return
        }
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to create a channel")
            return
        }
        viewModelScope.launch {
            _isSubmittingChannelAction.value = true
            val res = com.example.data.remote.SupabaseChannelService.createChannel(cleanName, description)
            res.onSuccess { roomId ->
                val newChannel = com.example.data.remote.ChannelDto(
                    roomId = roomId,
                    name = cleanName,
                    description = description.trim(),
                    isChannel = true,
                    isFollowing = true,
                    isAdmin = true,
                    createdAtMillis = System.currentTimeMillis()
                )
                _channels.update { listOf(newChannel) + it.filterNot { c -> c.roomId == roomId } }
                _channelRoomIds.value = _channelRoomIds.value + roomId
                _adminChannelRoomIds.value = _adminChannelRoomIds.value + roomId
                repository.ensureChannelConversation(
                    roomId = roomId,
                    channelName = cleanName,
                    description = description.trim(),
                    currentUserId = session.userId
                )
                openConversation(roomId)
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                showBanner("Channel \"$cleanName\" created!")
                onCreated(roomId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not create channel")
            }
            _isSubmittingChannelAction.value = false
        }
    }

    fun followChannel(
        channel: com.example.data.remote.ChannelDto,
        onFollowed: (String) -> Unit = {}
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to follow channels")
            return
        }
        viewModelScope.launch {
            _isSubmittingChannelAction.value = true
            val res = com.example.data.remote.SupabaseChannelService.followChannel(channel.roomId)
            res.onSuccess {
                val followed = channel.copy(isFollowing = true)
                _channels.update { listOf(followed) + it.filterNot { c -> c.roomId == channel.roomId } }
                _channelRoomIds.value = _channelRoomIds.value + channel.roomId
                _channelSearchResults.update { results ->
                    results.map { if (it.roomId == channel.roomId) it.copy(isFollowing = true) else it }
                }
                repository.ensureChannelConversation(
                    roomId = channel.roomId,
                    channelName = channel.name,
                    description = channel.description,
                    currentUserId = session.userId
                )
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                showBanner("Following ${channel.name}")
                onFollowed(channel.roomId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not follow channel")
            }
            _isSubmittingChannelAction.value = false
        }
    }

    fun unfollowChannel(
        roomId: String,
        onUnfollowed: () -> Unit = {}
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in first")
            return
        }
        viewModelScope.launch {
            _isSubmittingChannelAction.value = true
            val res = com.example.data.remote.SupabaseChannelService.unfollowChannel(roomId)
            res.onSuccess {
                _channels.update { it.filterNot { c -> c.roomId == roomId } }
                _channelRoomIds.value = _channelRoomIds.value - roomId
                _adminChannelRoomIds.value = _adminChannelRoomIds.value - roomId
                _channelSearchResults.update { results ->
                    results.map { if (it.roomId == roomId) it.copy(isFollowing = false) else it }
                }
                if (_activeConversationId.value == roomId) {
                    closeActiveConversation()
                }
                repository.removeChannelConversation(roomId)
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                showBanner("Unfollowed channel")
                onUnfollowed()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not unfollow channel")
            }
            _isSubmittingChannelAction.value = false
        }
    }

    fun openChannel(
        channel: com.example.data.remote.ChannelDto,
        onReady: () -> Unit
    ) {
        val session = sessionState.value
        viewModelScope.launch {
            _channelRoomIds.value = _channelRoomIds.value + channel.roomId
            if (channel.isAdmin) {
                _adminChannelRoomIds.value = _adminChannelRoomIds.value + channel.roomId
            }
            repository.ensureChannelConversation(
                roomId = channel.roomId,
                channelName = channel.name,
                description = channel.description,
                currentUserId = session.userId
            )
            openConversation(channel.roomId)
            onReady()
        }
    }

    fun loadCommunities() {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        viewModelScope.launch {
            _isLoadingCommunities.value = true
            val result = com.example.data.remote.SupabaseCommunityService.fetchMyCommunities(session.userId)
            result.onSuccess { list ->
                _communities.value = list
                val (allAnn, adminAnn) = com.example.data.remote.SupabaseCommunityService.fetchAnnouncementAccessMap(
                    currentUserId = session.userId,
                    communities = list
                )
                _announcementRoomIds.value = _announcementRoomIds.value + allAnn
                _adminAnnouncementRoomIds.value = (_adminAnnouncementRoomIds.value - allAnn) + adminAnn
            }.onFailure { err ->
                if (_selectedChatFilter.value == ChatFilterType.COMMUNITIES) {
                    showBanner(err.localizedMessage ?: "Failed to load communities")
                }
            }
            _isLoadingCommunities.value = false
        }
    }

    fun openCommunity(communityId: String) {
        val known = _communities.value.firstOrNull { it.id == communityId }
        if (known != null) {
            _activeCommunityDetail.value = com.example.data.remote.CommunityDetailPayload(
                community = known,
                rooms = emptyList(),
                memberCount = known.memberCount
            )
        } else {
            _activeCommunityDetail.value = null
        }
        refreshCommunityDetail(communityId)
    }

    fun refreshCommunityDetail(communityId: String) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return
        viewModelScope.launch {
            _isLoadingCommunityDetail.value = true
            val known = _communities.value.firstOrNull { it.id == communityId }
            val result = com.example.data.remote.SupabaseCommunityService.fetchCommunityDetail(
                communityId = communityId,
                currentUserId = session.userId,
                knownCommunity = known
            )
            result.onSuccess { payload ->
                _activeCommunityDetail.value = payload
                _communities.update { existing ->
                    if (existing.any { it.id == payload.community.id }) {
                        existing.map { if (it.id == payload.community.id) payload.community else it }
                    } else {
                        listOf(payload.community) + existing
                    }
                }
                val annIds = payload.rooms.filter { it.isAnnouncement }.map { it.roomId }.toSet()
                if (annIds.isNotEmpty()) {
                    _announcementRoomIds.value = _announcementRoomIds.value + annIds
                    if (payload.community.isAdmin) {
                        _adminAnnouncementRoomIds.value = _adminAnnouncementRoomIds.value + annIds
                    } else {
                        _adminAnnouncementRoomIds.value = _adminAnnouncementRoomIds.value - annIds
                    }
                }
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Failed to load community")
            }
            _isLoadingCommunityDetail.value = false
        }
    }

    fun closeCommunity() {
        _activeCommunityDetail.value = null
    }

    fun createCommunity(
        name: String,
        description: String,
        onCreated: (String) -> Unit
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            showBanner("Please enter a community name")
            return
        }
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to create a community")
            return
        }
        viewModelScope.launch {
            _isSubmittingCommunityAction.value = true
            val res = com.example.data.remote.SupabaseCommunityService.createCommunity(cleanName, description)
            res.onSuccess { communityId ->
                showBanner("Community \"$cleanName\" created!")
                loadCommunities()
                openCommunity(communityId)
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                onCreated(communityId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not create community")
            }
            _isSubmittingCommunityAction.value = false
        }
    }

    fun joinCommunityByCode(
        inviteCode: String,
        onJoined: (String?) -> Unit
    ) {
        val cleanCode = inviteCode.trim()
        if (cleanCode.isBlank()) {
            showBanner("Please enter an invite code")
            return
        }
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to join a community")
            return
        }
        viewModelScope.launch {
            _isSubmittingCommunityAction.value = true
            val res = com.example.data.remote.SupabaseCommunityService.joinCommunity(cleanCode)
            res.onSuccess { communityId ->
                showBanner("Joined community!")
                loadCommunities()
                if (!communityId.isNullOrBlank()) {
                    openCommunity(communityId)
                }
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                onJoined(communityId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not join community")
            }
            _isSubmittingCommunityAction.value = false
        }
    }

    fun createCommunityGroup(
        communityId: String,
        groupName: String,
        onCreated: (String) -> Unit = {}
    ) {
        val cleanName = groupName.trim()
        if (cleanName.isBlank()) {
            showBanner("Please enter a group name")
            return
        }
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to add a group")
            return
        }
        viewModelScope.launch {
            _isSubmittingCommunityAction.value = true
            val res = com.example.data.remote.SupabaseCommunityService.createCommunityGroup(communityId, cleanName)
            res.onSuccess { roomId ->
                repository.ensureCommunityRoomConversation(
                    roomId = roomId,
                    roomName = cleanName,
                    description = "",
                    currentUserId = session.userId,
                    isAnnouncement = false
                )
                refreshCommunityDetail(communityId)
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                showBanner("Group \"$cleanName\" added!")
                onCreated(roomId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not add group")
            }
            _isSubmittingCommunityAction.value = false
        }
    }

    fun joinCommunityGroup(
        room: com.example.data.remote.CommunityRoomDto,
        onJoined: (String) -> Unit
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in to join a group")
            return
        }
        viewModelScope.launch {
            _isSubmittingCommunityAction.value = true
            val res = com.example.data.remote.SupabaseCommunityService.joinCommunityGroup(room.roomId)
            res.onSuccess {
                repository.ensureCommunityRoomConversation(
                    roomId = room.roomId,
                    roomName = room.name,
                    description = room.description,
                    currentUserId = session.userId,
                    isAnnouncement = room.isAnnouncement
                )
                refreshCommunityDetail(room.communityId)
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                showBanner("Joined ${room.name}")
                openConversation(room.roomId)
                onJoined(room.roomId)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not join group")
            }
            _isSubmittingCommunityAction.value = false
        }
    }

    fun openCommunityRoom(
        room: com.example.data.remote.CommunityRoomDto,
        onReady: () -> Unit
    ) {
        val session = sessionState.value
        viewModelScope.launch {
            if (room.isAnnouncement) {
                _announcementRoomIds.value = _announcementRoomIds.value + room.roomId
                val isAdmin = _activeCommunityDetail.value?.community?.let {
                    it.id == room.communityId && it.isAdmin
                } ?: false
                if (isAdmin) {
                    _adminAnnouncementRoomIds.value = _adminAnnouncementRoomIds.value + room.roomId
                } else {
                    _adminAnnouncementRoomIds.value = _adminAnnouncementRoomIds.value - room.roomId
                }
            }
            repository.ensureCommunityRoomConversation(
                roomId = room.roomId,
                roomName = room.name,
                description = room.description,
                currentUserId = session.userId,
                isAnnouncement = room.isAnnouncement
            )
            openConversation(room.roomId)
            onReady()
        }
    }

    fun leaveCommunity(
        communityId: String,
        onLeft: () -> Unit
    ) {
        val session = sessionState.value
        if (session.userId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            showBanner("Please sign in first")
            return
        }
        viewModelScope.launch {
            _isSubmittingCommunityAction.value = true
            val res = com.example.data.remote.SupabaseCommunityService.leaveCommunity(communityId)
            res.onSuccess {
                _communities.update { it.filterNot { c -> c.id == communityId } }
                _activeCommunityDetail.value = null
                repository.syncChatRoomsFromSupabase(
                    currentUserId = session.userId,
                    selfDisplayName = session.displayName,
                    selfUsername = session.username,
                    context = appContext
                )
                showBanner("Left community")
                onLeft()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Could not leave community")
            }
            _isSubmittingCommunityAction.value = false
        }
    }

    // --- Status Story Actions ---

    fun refreshStatuses() {
        viewModelScope.launch {
            _isStatusLoading.value = true
            _statusError.value = null
            val res = repository.syncStatusesFromSupabase()
            res.onFailure { err ->
                _statusError.value = err.localizedMessage ?: "Failed to load statuses"
            }
            _isStatusLoading.value = false
        }
    }

    fun clearStatusError() {
        _statusError.value = null
    }

    fun loadStatusViewers(statusId: String) {
        viewModelScope.launch {
            _isStatusViewersLoading.value = true
            _statusViewersError.value = null
            val res = repository.fetchStatusViewers(statusId)
            res.onSuccess { viewers ->
                _statusViewersById.update { it + (statusId to viewers) }
            }.onFailure { err ->
                _statusViewersError.value = err.localizedMessage ?: "Failed to load viewers"
            }
            _isStatusViewersLoading.value = false
        }
    }

    fun createStatusStory(
        content: String,
        caption: String,
        mediaUri: String?,
        backgroundColor: String,
        fontStyle: String,
        onCreated: () -> Unit
    ) {
        if (_isPostingStatus.value) return
        if (content.isBlank() && mediaUri == null) {
            _statusError.value = "Add text, a photo, or a video to post your status"
            showBanner("Add text, a photo, or a video to post your status")
            return
        }
        val session = sessionState.value
        val selfUuid = SupabaseChatService.resolveSelfUuid(session.userId)
        if (selfUuid == null) {
            val msg = "Please sign in with your account to post a status."
            _statusError.value = msg
            showBanner(msg)
            return
        }
        val isVideo = com.example.data.remote.SupabaseStatusService.isVideoUriOrPath(mediaUri)
        viewModelScope.launch {
            _isPostingStatus.value = true
            _statusError.value = null
            val res = repository.createStatusStory(
                context = appContext,
                userId = selfUuid,
                userName = session.displayName.ifBlank { "You" },
                userHandle = session.username.ifBlank { "vibechat_user" },
                userAvatarColor = session.avatarColor,
                content = content.ifBlank { caption.ifBlank { if (isVideo) "Video Status" else "Photo Status" } },
                caption = caption,
                mediaUri = mediaUri,
                backgroundColor = backgroundColor,
                fontStyle = fontStyle
            )
            _isPostingStatus.value = false
            res.onSuccess {
                showBanner("Status story posted!")
                onCreated()
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Could not post status. Please try again."
                _statusError.value = msg
                showBanner(msg)
            }
        }
    }

    fun markStatusViewed(statusId: String) {
        val session = sessionState.value
        val selfUuid = SupabaseChatService.resolveSelfUuid(session.userId) ?: return
        viewModelScope.launch {
            repository.markStatusViewed(
                statusId = statusId,
                viewerId = selfUuid,
                viewerName = session.displayName.ifBlank { "VibeChat User" },
                viewerHandle = session.username
            )
        }
    }

    fun reactOrReplyToStatus(
        story: StatusStoryEntity,
        reactionOrReplyText: String
    ) {
        val session = sessionState.value
        val selfUuid = SupabaseChatService.resolveSelfUuid(session.userId)
        val uid = selfUuid ?: session.userId
        val uName = session.displayName.ifBlank { "You" }
        val trimmed = reactionOrReplyText.trim()
        val isEmojiReaction = trimmed.isNotEmpty() &&
            trimmed.length <= 8 &&
            trimmed.none { it.isLetterOrDigit() || it.isWhitespace() }

        viewModelScope.launch {
            if (isEmojiReaction) {
                if (selfUuid == null) {
                    val msg = "Please sign in with your account to react to statuses."
                    _statusError.value = msg
                    showBanner(msg)
                    return@launch
                }
                val res = repository.addReactionToStatus(story.id, selfUuid, trimmed)
                res.onFailure { err ->
                    val msg = err.localizedMessage ?: "Could not save reaction"
                    _statusError.value = msg
                    showBanner(msg)
                }
            }
            val targetContact = allContacts.value.firstOrNull { it.id == story.userId }
            if (targetContact != null) {
                val convId = repository.startOrOpenDirectChat(uid, targetContact, session.email)
                repository.sendMessage(
                    conversationId = convId,
                    senderId = uid,
                    senderName = uName,
                    senderAvatarColor = session.avatarColor,
                    content = "Replied to your status \"${story.content.take(35)}…\": $trimmed",
                    messageType = "TEXT"
                )
            }
            if (!isEmojiReaction || targetContact != null) {
                showBanner("Sent \"$trimmed\" to ${story.userName}")
            } else {
                showBanner("Reacted $trimmed to ${story.userName}'s status")
            }
        }
    }

    fun deleteStatusStory(statusId: String) {
        viewModelScope.launch {
            val res = repository.deleteStatusStory(statusId)
            res.onSuccess {
                _statusViewersById.update { it - statusId }
                showBanner("Status removed")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Could not delete status"
                _statusError.value = msg
                showBanner(msg)
            }
        }
    }

    // --- Contacts & Settings Actions ---

    fun addNewContact(
        displayName: String,
        username: String,
        email: String,
        bio: String,
        avatarColor: String
    ) {
        if (displayName.isBlank()) {
            showBanner("Enter a contact name")
            return
        }
        viewModelScope.launch {
            repository.addOrUpdateContact(displayName, username, email, bio, avatarColor)
            showBanner("${displayName.trim()} added to Contacts")
        }
    }

    fun toggleFavoriteContact(userId: String) {
        viewModelScope.launch {
            repository.toggleFavoriteContact(userId)
        }
    }

    fun toggleBlockContact(userId: String, roomId: String? = null) {
        viewModelScope.launch {
            val isSignedIn = !com.example.data.remote.SupabaseClientManager.currentAccessToken.isNullOrBlank()
            val resolvedUuid = if (isSignedIn) {
                resolvePeerUuidForAction(
                    roomId = roomId,
                    candidatePeerId = userId,
                    fallbackUsername = null,
                    fallbackName = null
                )
            } else {
                userId
            }
            if (isSignedIn && resolvedUuid == null) {
                showBanner("Cannot update block status: valid user ID is unavailable.")
                return@launch
            }
            val targetId = resolvedUuid ?: userId
            val currentlyBlocked = _blockedUserIds.value.contains(targetId)
            val remoteResult = if (currentlyBlocked) {
                com.example.data.remote.SupabaseChatService.unblockUser(targetId)
            } else {
                com.example.data.remote.SupabaseChatService.blockUser(targetId)
            }

            if (remoteResult.isFailure && isSignedIn) {
                showBanner(remoteResult.exceptionOrNull()?.localizedMessage ?: "Could not update block status")
                return@launch
            }

            val updatedSet = if (currentlyBlocked) {
                _blockedUserIds.value - targetId
            } else {
                _blockedUserIds.value + targetId
            }
            _blockedUserIds.value = updatedSet
            repository.toggleBlockContact(targetId)
            showBanner(if (!currentlyBlocked) "User blocked" else "User unblocked")
        }
    }

    fun updateProfile(
        displayName: String,
        username: String,
        bio: String,
        statusText: String,
        avatarColor: String,
        avatarUri: String?
    ) {
        val session = sessionState.value
        val activeUserId = session.userId
        val previousAvatar = session.avatarUri
        viewModelScope.launch {
            val cleanIncoming = avatarUri?.trim()?.takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            val cleanPrevious = previousAvatar?.trim()?.takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            val isNewPickedPhoto = cleanIncoming != null &&
                cleanIncoming != cleanPrevious &&
                (cleanIncoming.startsWith("content://") || cleanIncoming.startsWith("file://"))
            val isRemovingPhoto = cleanIncoming == null && cleanPrevious != null

            var resolvedAvatarUrl: String? = cleanPrevious
            var statusMessage = "Profile details updated!"

            if (isNewPickedPhoto) {
                val jpegRes = ProfilePictureManager.convertToJpegUnder5Mb(
                    appContext,
                    android.net.Uri.parse(cleanIncoming)
                )
                val jpegBytes = jpegRes.getOrElse { err ->
                    showBanner("Failed to prepare photo: ${err.localizedMessage ?: "Invalid image"}")
                    return@launch
                }
                val uploadRes = com.example.data.remote.SupabaseAvatarService.setAvatar(
                    userId = activeUserId,
                    jpegBytes = jpegBytes
                )
                resolvedAvatarUrl = uploadRes.getOrElse { err ->
                    showBanner("Failed to upload profile photo: ${err.localizedMessage ?: "Upload failed"}")
                    return@launch
                }
                statusMessage = "Profile photo updated!"
            } else if (isRemovingPhoto) {
                val removeRes = com.example.data.remote.SupabaseAvatarService.removeAvatar(
                    userId = activeUserId,
                    currentAvatarUrl = previousAvatar
                )
                resolvedAvatarUrl = removeRes.getOrElse { err ->
                    showBanner("Failed to remove profile photo: ${err.localizedMessage ?: "Removal failed"}")
                    return@launch
                }
                statusMessage = "Profile photo removed!"
            }

            prefsRepository.updateProfileDetails(
                displayName = displayName,
                username = username,
                bio = bio,
                statusText = statusText,
                avatarColor = avatarColor,
                avatarUri = resolvedAvatarUrl
            )
            repository.updateCurrentUserProfile(
                userId = activeUserId.ifBlank { "user_me" },
                email = session.email,
                displayName = displayName,
                username = username,
                bio = bio,
                statusText = statusText,
                avatarColor = avatarColor,
                avatarUri = resolvedAvatarUrl,
                remoteAvatarUrl = resolvedAvatarUrl
            )
            showBanner(statusMessage)
        }
    }

    fun setDarkMode(mode: String) {
        viewModelScope.launch { prefsRepository.setDarkMode(mode) }
    }

    fun setAccentTheme(accentId: String) {
        viewModelScope.launch { prefsRepository.setAccentTheme(accentId) }
    }

    fun setReadReceipts(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setReadReceipts(enabled) }
    }

    fun setOnlineStatusVisible(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setOnlineStatusVisible(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setNotificationsEnabled(enabled) }
    }

    fun setGroupNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setGroupNotificationsEnabled(enabled) }
    }

    fun setCallNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setCallNotificationsEnabled(enabled) }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setVibrationEnabled(enabled) }
    }

    fun setReplySuggestionsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setReplySuggestionsEnabled(enabled)
            if (!enabled) {
                dismissSmartReplies()
            }
        }
    }

    // --- AI Chat Assist Operations ---

    /**
     * Spell check: debounces typing by ~800ms, only calls when text is 2+ chars.
     * Cancels any in-flight requests when the user continues typing.
     */
    fun onMessageInputChanged(newText: String) {
        spellCheckJob?.cancel()
        rewriteJob?.cancel()
        val clean = newText.trim()
        if (clean.length < 2) {
            _spellCheckState.value = SpellCheckState.Idle
            return
        }

        spellCheckJob = viewModelScope.launch {
            delay(250)
            _spellCheckState.value = SpellCheckState.Checking
            val bounded = clean.take(600)
            when (val res = chatAssistRepository.correct(bounded)) {
                is ChatAssistResult.Success -> {
                    if (res.data.corrections.isNotEmpty()) {
                        _spellCheckState.value = SpellCheckState.Suggestions(
                            originalText = clean,
                            corrections = res.data.corrections,
                            correctedText = res.data.corrected
                        )
                    } else {
                        _spellCheckState.value = SpellCheckState.Idle
                    }
                }
                is ChatAssistResult.Error -> {
                    val local = com.example.util.SpellCheckerEngine.checkText(clean)
                    if (local.corrections.isNotEmpty()) {
                        _spellCheckState.value = SpellCheckState.Suggestions(
                            originalText = clean,
                            corrections = local.corrections,
                            correctedText = local.corrected
                        )
                    } else {
                        _spellCheckState.value = SpellCheckState.Idle
                    }
                }
            }
        }
    }

    fun dismissCorrection(original: String) {
        val current = _spellCheckState.value
        if (current is SpellCheckState.Suggestions) {
            val remaining = current.corrections.filterNot { it.original.equals(original, ignoreCase = true) }
            _spellCheckState.value = if (remaining.isEmpty()) {
                SpellCheckState.Idle
            } else {
                current.copy(corrections = remaining)
            }
        }
    }

    /**
     * "Add to dictionary" calls add_word
     */
    fun addWordToDictionary(word: String) {
        val cleanWord = word.trim()
        if (cleanWord.isBlank()) return
        viewModelScope.launch {
            _addWordState.value = AddWordState.Loading(cleanWord)
            when (val res = chatAssistRepository.addWord(cleanWord)) {
                is ChatAssistResult.Success -> {
                    _addWordState.value = AddWordState.Success(cleanWord)
                    showBanner("\"$cleanWord\" added to custom dictionary")
                    dismissCorrection(cleanWord)
                }
                is ChatAssistResult.Error -> {
                    _addWordState.value = AddWordState.Error(res.message)
                    showBanner(res.message)
                }
            }
        }
    }

    /**
     * Smart-reply: calls replies with last 8 messages.
     */
    fun loadSmartReplies(conversationMessages: List<MessageEntity>, currentUserId: String) {
        smartRepliesJob?.cancel()
        if (!shouldFetchSmartReplies(sessionState.value.replySuggestionsEnabled, conversationMessages)) {
            _smartRepliesState.value = SmartRepliesState.Idle
            return
        }
        val last8 = conversationMessages
            .filter { it.content.isNotBlank() && it.messageType != "AUDIO" }
            .takeLast(8)
            .map { msg ->
                ChatAssistMessage(
                    from = if (msg.senderId == currentUserId) "me" else "them",
                    text = msg.content
                )
            }
        if (last8.isEmpty()) {
            _smartRepliesState.value = SmartRepliesState.Idle
            return
        }

        smartRepliesJob = viewModelScope.launch {
            if (!sessionState.value.replySuggestionsEnabled) {
                _smartRepliesState.value = SmartRepliesState.Idle
                return@launch
            }
            _smartRepliesState.value = SmartRepliesState.Loading
            when (val res = chatAssistRepository.replies(last8)) {
                is ChatAssistResult.Success -> {
                    val replies = res.data.take(3)
                    _smartRepliesState.value = if (sessionState.value.replySuggestionsEnabled && replies.isNotEmpty()) {
                        SmartRepliesState.Success(replies)
                    } else {
                        SmartRepliesState.Idle
                    }
                }
                is ChatAssistResult.Error -> {
                    _smartRepliesState.value = if (sessionState.value.replySuggestionsEnabled) {
                        SmartRepliesState.Error(res.message)
                    } else {
                        SmartRepliesState.Idle
                    }
                }
            }
        }
    }

    /**
     * Rewrite text with one of the five tones: casual, formal, friendly, shorter, funny.
     */
    fun rewriteMessage(text: String, tone: String, onApplied: (String) -> Unit) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) {
            showBanner("Type some message text to rewrite with AI")
            return
        }
        rewriteJob?.cancel()
        rewriteJob = viewModelScope.launch {
            _rewriteState.value = RewriteState.Loading(tone)
            when (val res = chatAssistRepository.rewrite(trimmed, tone)) {
                is ChatAssistResult.Success -> {
                    _rewriteState.value = RewriteState.Success(res.data, tone)
                    onApplied(res.data)
                    showBanner("Rewritten with ${tone.replaceFirstChar { it.uppercase() }} tone ✨")
                }
                is ChatAssistResult.Error -> {
                    _rewriteState.value = RewriteState.Error(res.message)
                    showBanner(res.message)
                }
            }
        }
    }

    /**
     * Translate a message to the target language.
     */
    fun translateMessage(message: MessageEntity, targetLang: String) {
        if (message.content.isBlank()) return
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            _translateState.value = TranslateState.Loading(message.id, targetLang)
            when (val res = chatAssistRepository.translate(message.content, targetLang)) {
                is ChatAssistResult.Success -> {
                    _translateState.value = TranslateState.Success(
                        messageId = message.id,
                        originalText = message.content,
                        translatedText = res.data,
                        targetLang = targetLang
                    )
                }
                is ChatAssistResult.Error -> {
                    _translateState.value = TranslateState.Error(message.id, res.message)
                    showBanner("Translation failed: ${res.message}")
                }
            }
        }
    }

    fun clearTranslation() {
        translateJob?.cancel()
        _translateState.value = TranslateState.Idle
    }

    fun clearSpellCheck() {
        spellCheckJob?.cancel()
        _spellCheckState.value = SpellCheckState.Idle
    }

    fun dismissSmartReplies() {
        smartRepliesJob?.cancel()
        _smartRepliesState.value = SmartRepliesState.Idle
    }

    fun resetRewriteState() {
        rewriteJob?.cancel()
        _rewriteState.value = RewriteState.Idle
    }

    companion object {
        internal fun shouldFetchSmartReplies(
            replySuggestionsEnabled: Boolean,
            conversationMessages: List<MessageEntity>
        ): Boolean =
            replySuggestionsEnabled &&
                conversationMessages.any { it.content.isNotBlank() && it.messageType != "AUDIO" }

        internal fun resolveMissedCallScreenNote(isCaller: Boolean): String =
            if (isCaller) "No answer" else "Missed call"

        internal fun shouldIgnoreCallUpdate(
            currentCallId: String,
            currentPhase: CallPhase,
            incomingCallId: String
        ): Boolean =
            currentCallId != incomingCallId ||
                currentPhase == CallPhase.IDLE ||
                currentPhase == CallPhase.ENDED

        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appContext = context.applicationContext
                    val db = VibeChatDatabase.getInstance(appContext)
                    val repo = VibeChatRepository(db.vibeChatDao())
                    val prefs = UserPreferencesRepository(appContext)
                    val chatAssistRepo = ChatAssistRepository(
                        sessionTokenProvider = {
                            val current = SupabaseClientManager.currentAccessToken ?: prefs.sessionFlow.first().accessToken
                            if (SupabaseSessionManager.isTokenExpiringSoon(current)) {
                                when (val res = SupabaseSessionManager.ensureFreshAccessToken(forceRefresh = false)) {
                                    is TokenRefreshResult.Success -> res.accessToken
                                    else -> current
                                }
                            } else current
                        },
                        sessionRefresher = {
                            when (val res = SupabaseSessionManager.ensureFreshAccessToken(forceRefresh = true)) {
                                is TokenRefreshResult.Success -> res.accessToken
                                else -> null
                            }
                        }
                    )
                    return VibeChatViewModel(appContext, repo, prefs, chatAssistRepo) as T
                }
            }
    }
}
