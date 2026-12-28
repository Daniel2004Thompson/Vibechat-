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
import com.example.data.remote.CallSignal
import com.example.data.remote.CallSignalType
import com.example.data.remote.RealtimeConnectionState
import com.example.ui.screens.ActiveCallUiState
import com.example.ui.screens.CallPhase
import com.example.util.HardwareVaultManager
import com.example.util.ProfilePictureManager
import com.example.util.WebRtcCallManager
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
    DIRECT("Direct")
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

    private val _isAuthLoading = MutableStateFlow(false)
    val isAuthLoading: StateFlow<Boolean> = _isAuthLoading.asStateFlow()

    private val _isSyncingCloud = MutableStateFlow(false)
    val isSyncingCloud: StateFlow<Boolean> = _isSyncingCloud.asStateFlow()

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

    private val hiddenMessageIds = mutableSetOf<String>()
    private var typingIdleJob: Job? = null
    private var realtimeEventsJob: Job? = null
    private var callSignalsJob: Job? = null
    private var callTimerJob: Job? = null
    private var callTimeoutJob: Job? = null
    private var callAutoDismissJob: Job? = null
    private var pendingOfferSdp: String? = null

    val webRtcCallManager = WebRtcCallManager(appContext)
    private val _callState = MutableStateFlow(ActiveCallUiState())
    val callState: StateFlow<ActiveCallUiState> = _callState.asStateFlow()

    private var messagesJob: Job? = null
    private var conversationJob: Job? = null

    val filteredConversations: StateFlow<List<ConversationEntity>> = combine(
        repository.conversationsFlow,
        repository.contactsFlow,
        _chatSearchQuery,
        _selectedChatFilter,
        sessionState
    ) { conversations, contacts, query, filter, session ->
        val myCanonical = com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
        val savedContactIds = contacts.map { it.id }.toSet()
        val savedContactEmails = contacts.map { it.email.lowercase() }.filter { it.isNotBlank() }.toSet()
        val savedContactNames = contacts.map { it.displayName.lowercase() }.toSet()

        conversations.filter { conv ->
            val isUserParticipant = conv.isGroup ||
                conv.participantIds().contains(session.userId) ||
                (session.email.isNotBlank() && conv.participantIds().contains(session.email)) ||
                conv.participantIds().contains(myCanonical) ||
                conv.id.contains(myCanonical) ||
                conv.id.contains(session.userId)

            if (!isUserParticipant) return@filter false

            // Rule 6: Hide chats that have no visible messages
            if (conv.lastMessageText.isBlank()) return@filter false

            // Direct conversations must NOT be shown unless it's a self-chat OR the other user has been searched/chatted!
            if (!conv.isGroup) {
                val isSelfChat = conv.id.startsWith("conv_self_") ||
                    conv.name.endsWith("(You)") ||
                    conv.name.contains("(Message yourself)", ignoreCase = true)

                if (!isSelfChat) {
                    val otherParticipants = conv.participantIds().filter {
                        it != session.userId &&
                        it != myCanonical &&
                        !it.equals(session.email, ignoreCase = true)
                    }
                    val isOtherSaved = otherParticipants.any {
                        savedContactIds.contains(it) || savedContactEmails.contains(it.lowercase())
                    } || savedContactNames.contains(conv.name.lowercase())

                    if (!isOtherSaved) return@filter false
                }
            }

            val matchesQuery = query.isBlank() ||
                conv.name.contains(query, ignoreCase = true) ||
                conv.lastMessageText.contains(query, ignoreCase = true)
            val matchesFilter = when (filter) {
                ChatFilterType.ALL -> true
                ChatFilterType.UNREAD -> conv.unreadCount > 0
                ChatFilterType.GROUPS -> conv.isGroup
                ChatFilterType.DIRECT -> !conv.isGroup
            }
            matchesQuery && matchesFilter
        }
    }.stateIn(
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
        repository.contactsFlow
    ) { stories, session, contacts ->
        val contactAvatarMap = contacts.associate { it.id to it.avatarUri }
        val savedContactIds = contacts.map { it.id }.toSet()
        val savedContactEmails = contacts.map { it.email.lowercase() }.filter { it.isNotBlank() }.toSet()
        val savedContactUsernames = contacts.map { it.username.lowercase().removePrefix("@") }.filter { it.isNotBlank() }.toSet()

        val myId = session.userId
        val myEmail = session.email.lowercase()
        val myHandle = session.username.lowercase().removePrefix("@")
        val myCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(myId, myEmail)

        // Privacy filter: Only show statuses from the logged-in user or contacts that were searched and added
        val filteredStories = stories.filter { story ->
            val storyCanonical = SupabaseAuthRegistry.resolveCanonicalUserId(story.userId, story.userId)
            val isMyStory = story.userId == myId ||
                story.userId == "user_me" ||
                storyCanonical == myCanonical ||
                (myEmail.isNotBlank() && story.userId.equals(myEmail, ignoreCase = true)) ||
                (myHandle.isNotBlank() && story.userHandle.lowercase().removePrefix("@") == myHandle)

            val storyHandle = story.userHandle.lowercase().removePrefix("@")
            val isSavedContactStory = savedContactIds.contains(story.userId) ||
                savedContactEmails.contains(story.userId.lowercase()) ||
                savedContactUsernames.contains(storyHandle)

            isMyStory || isSavedContactStory
        }

        filteredStories
            .groupBy { it.userId }
            .map { (uid, userStories) ->
                val sorted = userStories.sortedBy { it.createdAtMillis }
                val first = sorted.first()
                val isMe = uid == myId || uid == "user_me" || uid == myCanonical || (myEmail.isNotBlank() && uid.equals(myEmail, ignoreCase = true))
                val avatar = if (isMe) session.avatarUri else contactAvatarMap[uid]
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
        viewModelScope.launch {
            _vaultConfig.value = SupabaseClientManager.initializeFromVault(appContext)
            val prefs = prefsRepository.sessionFlow.first()
            if (prefs.isLoggedIn && prefs.userId.isNotBlank()) {
                repository.purgeAllMockData(prefs.userId, prefs.email)
                SupabaseClientManager.currentAccessToken = prefs.accessToken
                repository.ensureSeededForUser(
                    userId = prefs.userId,
                    email = prefs.email,
                    displayName = prefs.displayName,
                    username = prefs.username,
                    bio = prefs.bio,
                    avatarColor = prefs.avatarColor
                )
                repository.syncWithSupabase(prefs.userId, prefs.email)
                initializeSupabaseChatSession(prefs.userId, prefs.username, prefs.accessToken)
            } else {
                repository.purgeAllMockData()
            }
        }
        observeRealtimeEvents()
    }

    private fun observeRealtimeEvents() {
        realtimeEventsJob?.cancel()
        realtimeEventsJob = viewModelScope.launch {
            realtimeClient.incomingEvents.collect { event ->
                val session = sessionState.value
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
                        if (!dto.senderId.equals(session.userId, ignoreCase = true) && !SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                            val isViewingRoom = _activeConversationId.value == dto.roomId
                            com.example.data.remote.SupabaseChatService.markChat(dto.roomId, read = isViewingRoom)
                        }
                        if (!SupabaseClientManager.currentAccessToken.isNullOrBlank() &&
                            (_activeConversation.value == null || _activeConversation.value?.name.equals("Chat", ignoreCase = true) ||
                                _activeConversation.value?.name.equals(session.username, ignoreCase = true) ||
                                _activeConversation.value?.name.equals(session.displayName, ignoreCase = true))
                        ) {
                            repository.syncChatRoomsFromSupabase(session.userId, session.displayName, session.username)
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
                    }
                    is com.example.data.remote.RealtimeMessageEvent.Delete -> {
                        repository.removeHiddenMessageLocally(event.messageId)
                    }
                }
            }
        }
        callSignalsJob?.cancel()
        callSignalsJob = viewModelScope.launch {
            realtimeClient.incomingCallSignals.collect { signal ->
                handleIncomingCallSignal(signal)
            }
        }
    }

    private fun initializeSupabaseChatSession(userId: String, localUsername: String, accessToken: String?) {
        if (userId.isBlank() || accessToken.isNullOrBlank()) return
        viewModelScope.launch {
            // Check chat_profiles to verify username is set
            val profileRes = com.example.data.remote.SupabaseChatService.fetchMyProfile(userId)
            val remoteUsername = profileRes.getOrNull()?.username?.trim().orEmpty()
            if (profileRes.isSuccess) {
                if (remoteUsername.isBlank()) {
                    _needsUsernameSetup.value = true
                } else {
                    _needsUsernameSetup.value = false
                    if (remoteUsername != localUsername) {
                        val s = sessionState.value
                        prefsRepository.updateProfileDetails(
                            displayName = s.displayName,
                            username = remoteUsername,
                            bio = s.bio,
                            statusText = s.statusText,
                            avatarColor = s.avatarColor,
                            avatarUri = s.avatarUri
                        )
                    }
                }
            } else if (localUsername.isBlank()) {
                _needsUsernameSetup.value = true
            }

            // Load hidden messages and blocked users
            com.example.data.remote.SupabaseChatService.fetchHiddenMessageIds().onSuccess { hidden ->
                hiddenMessageIds.clear()
                hiddenMessageIds.addAll(hidden)
            }
            com.example.data.remote.SupabaseChatService.fetchBlockedUserIds().onSuccess { blocked ->
                _blockedUserIds.value = blocked
            }

            // Sync only visible rooms (rooms with >= 1 visible message)
            repository.syncChatRoomsFromSupabase(
                userId,
                sessionState.value.displayName,
                remoteUsername.ifBlank { localUsername }
            )

            // Connect Supabase Realtime + Presence
            realtimeClient.connect(userId, remoteUsername.ifBlank { localUsername })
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
        realtimeEventsJob?.cancel()
        callSignalsJob?.cancel()
        callTimerJob?.cancel()
        callTimeoutJob?.cancel()
        callAutoDismissJob?.cancel()
        webRtcCallManager.releaseAll()
        realtimeClient.disconnect()
    }

    // --- Peer-to-Peer WebRTC Voice & Video Calling (Supabase Realtime Broadcast Signaling) ---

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

    private fun wireWebRtcCallbacks(callId: String, roomId: String, peerUserId: String, isVideo: Boolean) {
        val session = sessionState.value
        val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
        val myName = session.displayName.ifBlank { session.username.ifBlank { "VibeChat User" } }
        webRtcCallManager.onIceCandidateReady = { candidate ->
            realtimeClient.sendCallSignal(
                CallSignal(
                    type = CallSignalType.ICE,
                    callId = callId,
                    roomId = roomId,
                    fromUserId = myId,
                    fromName = myName,
                    fromAvatarColor = session.avatarColor,
                    fromAvatarUri = session.avatarUri,
                    targetUserId = peerUserId,
                    isVideo = isVideo,
                    iceCandidate = candidate.sdp,
                    sdpMid = candidate.sdpMid,
                    sdpMLineIndex = candidate.sdpMLineIndex
                )
            )
        }
        webRtcCallManager.onPeerConnected = {
            callTimeoutJob?.cancel()
            _callState.update { current ->
                if (current.callId == callId && current.phase != CallPhase.IDLE && current.phase != CallPhase.ENDED) {
                    current.copy(phase = CallPhase.CONNECTED, statusNote = null)
                } else current
            }
            startCallTimer(callId)
        }
        webRtcCallManager.onPeerDisconnected = {
            viewModelScope.launch {
                if (_callState.value.callId == callId && _callState.value.phase != CallPhase.ENDED && _callState.value.phase != CallPhase.IDLE) {
                    finishCallUi("Connection lost")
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

    private fun startRingingTimeout(callId: String) {
        callTimeoutJob?.cancel()
        callTimeoutJob = viewModelScope.launch {
            delay(45_000L)
            val current = _callState.value
            if (current.callId == callId &&
                (current.phase == CallPhase.OUTGOING_RINGING || current.phase == CallPhase.INCOMING_RINGING)
            ) {
                val session = sessionState.value
                val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
                if (current.peerUserId.isNotBlank()) {
                    realtimeClient.sendCallSignal(
                        CallSignal(
                            type = CallSignalType.END,
                            callId = callId,
                            roomId = current.roomId,
                            fromUserId = myId,
                            fromName = session.displayName.ifBlank { "VibeChat User" },
                            targetUserId = current.peerUserId,
                            isVideo = current.isVideo
                        )
                    )
                }
                finishCallUi(if (current.phase == CallPhase.OUTGOING_RINGING) "No answer" else "Missed call")
            }
        }
    }

    private fun finishCallUi(note: String) {
        callTimerJob?.cancel()
        callTimeoutJob?.cancel()
        callAutoDismissJob?.cancel()
        pendingOfferSdp = null
        webRtcCallManager.disposeCall()
        _callState.update { it.copy(phase = CallPhase.ENDED, statusNote = note) }
        callAutoDismissJob = viewModelScope.launch {
            delay(1500L)
            _callState.value = ActiveCallUiState()
        }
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
        if (peerUserId.isBlank()) {
            showBanner("Cannot place call: participant ID unavailable")
            return
        }
        if (isSignalFromMe(peerUserId, session)) {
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
        if (realtimeClient.connectionState.value != RealtimeConnectionState.CONNECTED) {
            realtimeClient.connect(session.userId, session.username)
            showBanner("Cloud realtime is disconnected — please try again in a moment")
            return
        }

        val callId = "call_${UUID.randomUUID().toString().take(12)}"
        val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
        val myName = session.displayName.ifBlank { session.username.ifBlank { "VibeChat User" } }

        callAutoDismissJob?.cancel()
        _callState.value = ActiveCallUiState(
            phase = CallPhase.OUTGOING_RINGING,
            callId = callId,
            roomId = roomId,
            peerUserId = peerUserId,
            peerName = peerName.ifBlank { "VibeChat User" },
            peerAvatarColor = peerAvatarColor.ifBlank { "#0066E6" },
            peerAvatarUri = peerAvatarUri,
            isVideo = isVideo,
            isSpeakerOn = isVideo,
            statusNote = null
        )

        val initialized = webRtcCallManager.startSession(isVideo)
        if (!initialized) {
            finishCallUi("Audio/video engine unavailable")
            return
        }
        wireWebRtcCallbacks(callId, roomId, peerUserId, isVideo)

        webRtcCallManager.createOffer(
            isVideo = isVideo,
            onSdpCreated = { offer ->
                val sent = realtimeClient.sendCallSignal(
                    CallSignal(
                        type = CallSignalType.OFFER,
                        callId = callId,
                        roomId = roomId,
                        fromUserId = myId,
                        fromName = myName,
                        fromAvatarColor = session.avatarColor,
                        fromAvatarUri = session.avatarUri,
                        targetUserId = peerUserId,
                        isVideo = isVideo,
                        sdp = offer.description
                    )
                )
                if (!sent) {
                    viewModelScope.launch { finishCallUi("Realtime connection lost") }
                } else {
                    startRingingTimeout(callId)
                }
            },
            onError = { err ->
                viewModelScope.launch { finishCallUi(err) }
            }
        )
    }

    private fun handleIncomingCallSignal(signal: CallSignal) {
        val session = sessionState.value
        if (!session.isLoggedIn) return
        if (isSignalFromMe(signal.fromUserId, session)) return
        if (!isSignalForMe(signal.targetUserId, session)) return

        val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
        val myName = session.displayName.ifBlank { session.username.ifBlank { "VibeChat User" } }
        val current = _callState.value

        when (signal.type) {
            CallSignalType.OFFER -> {
                if (_blockedUserIds.value.contains(signal.fromUserId)) return
                if (current.phase != CallPhase.IDLE && current.phase != CallPhase.ENDED) {
                    realtimeClient.sendCallSignal(
                        CallSignal(
                            type = CallSignalType.BUSY,
                            callId = signal.callId,
                            roomId = signal.roomId,
                            fromUserId = myId,
                            fromName = myName,
                            targetUserId = signal.fromUserId,
                            isVideo = signal.isVideo
                        )
                    )
                    return
                }
                callAutoDismissJob?.cancel()
                pendingOfferSdp = signal.sdp
                _callState.value = ActiveCallUiState(
                    phase = CallPhase.INCOMING_RINGING,
                    callId = signal.callId,
                    roomId = signal.roomId,
                    peerUserId = signal.fromUserId,
                    peerName = signal.fromName,
                    peerAvatarColor = signal.fromAvatarColor,
                    peerAvatarUri = signal.fromAvatarUri,
                    isVideo = signal.isVideo,
                    isSpeakerOn = signal.isVideo
                )
                webRtcCallManager.startIncomingRingtone()
                realtimeClient.sendCallSignal(
                    CallSignal(
                        type = CallSignalType.RINGING,
                        callId = signal.callId,
                        roomId = signal.roomId,
                        fromUserId = myId,
                        fromName = myName,
                        targetUserId = signal.fromUserId,
                        isVideo = signal.isVideo
                    )
                )
                startRingingTimeout(signal.callId)
            }
            CallSignalType.RINGING -> {
                if (current.callId == signal.callId && current.phase == CallPhase.OUTGOING_RINGING) {
                    _callState.update { it.copy(statusNote = "Ringing…") }
                }
            }
            CallSignalType.ACCEPT, CallSignalType.ANSWER -> {
                if (current.callId != signal.callId) return
                callTimeoutJob?.cancel()
                _callState.update { it.copy(phase = CallPhase.CONNECTING, statusNote = null) }
                signal.sdp?.let { answerSdp ->
                    webRtcCallManager.setRemoteAnswer(answerSdp) { err ->
                        viewModelScope.launch { finishCallUi(err) }
                    }
                }
            }
            CallSignalType.ICE -> {
                if (current.callId != signal.callId) return
                val cand = signal.iceCandidate ?: return
                webRtcCallManager.addIceCandidate(signal.sdpMid, signal.sdpMLineIndex, cand)
            }
            CallSignalType.DECLINE -> {
                if (current.callId == signal.callId) finishCallUi("Declined")
            }
            CallSignalType.BUSY -> {
                if (current.callId == signal.callId) finishCallUi("User is busy")
            }
            CallSignalType.END -> {
                if (current.callId == signal.callId) finishCallUi("Call ended")
            }
            CallSignalType.MEDIA_STATE -> {
                if (current.callId == signal.callId) {
                    _callState.update {
                        it.copy(isPeerMuted = signal.micMuted, isPeerCameraOff = signal.cameraOff)
                    }
                }
            }
        }
    }

    fun acceptIncomingCall() {
        val current = _callState.value
        val offerSdp = pendingOfferSdp
        if (current.phase != CallPhase.INCOMING_RINGING || offerSdp.isNullOrBlank()) {
            finishCallUi("Call expired")
            return
        }
        webRtcCallManager.stopRingtone()
        callTimeoutJob?.cancel()
        _callState.update { it.copy(phase = CallPhase.CONNECTING, statusNote = null) }

        val initialized = webRtcCallManager.startSession(current.isVideo)
        if (!initialized) {
            declineIncomingCall()
            return
        }
        wireWebRtcCallbacks(current.callId, current.roomId, current.peerUserId, current.isVideo)

        val session = sessionState.value
        val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
        val myName = session.displayName.ifBlank { session.username.ifBlank { "VibeChat User" } }

        webRtcCallManager.setRemoteOfferAndCreateAnswer(
            sdp = offerSdp,
            isVideo = current.isVideo,
            onAnswerCreated = { answer ->
                realtimeClient.sendCallSignal(
                    CallSignal(
                        type = CallSignalType.ANSWER,
                        callId = current.callId,
                        roomId = current.roomId,
                        fromUserId = myId,
                        fromName = myName,
                        fromAvatarColor = session.avatarColor,
                        fromAvatarUri = session.avatarUri,
                        targetUserId = current.peerUserId,
                        isVideo = current.isVideo,
                        sdp = answer.description
                    )
                )
            },
            onError = { err ->
                viewModelScope.launch { finishCallUi(err) }
            }
        )
    }

    fun declineIncomingCall() {
        val current = _callState.value
        if (current.phase == CallPhase.IDLE) return
        val session = sessionState.value
        val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
        realtimeClient.sendCallSignal(
            CallSignal(
                type = CallSignalType.DECLINE,
                callId = current.callId,
                roomId = current.roomId,
                fromUserId = myId,
                fromName = session.displayName.ifBlank { "VibeChat User" },
                targetUserId = current.peerUserId,
                isVideo = current.isVideo
            )
        )
        finishCallUi("Declined")
    }

    fun endActiveCall(statusNote: String = "Call ended") {
        val current = _callState.value
        if (current.phase == CallPhase.IDLE) return
        if (current.peerUserId.isNotBlank()) {
            val session = sessionState.value
            val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
            realtimeClient.sendCallSignal(
                CallSignal(
                    type = CallSignalType.END,
                    callId = current.callId,
                    roomId = current.roomId,
                    fromUserId = myId,
                    fromName = session.displayName.ifBlank { "VibeChat User" },
                    targetUserId = current.peerUserId,
                    isVideo = current.isVideo
                )
            )
        }
        finishCallUi(statusNote)
    }

    private fun broadcastMediaState(muted: Boolean, cameraOff: Boolean) {
        val current = _callState.value
        if (current.phase != CallPhase.CONNECTED && current.phase != CallPhase.CONNECTING) return
        val session = sessionState.value
        val myId = session.userId.ifBlank { SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email) }
        realtimeClient.sendCallSignal(
            CallSignal(
                type = CallSignalType.MEDIA_STATE,
                callId = current.callId,
                roomId = current.roomId,
                fromUserId = myId,
                fromName = session.displayName.ifBlank { "VibeChat User" },
                targetUserId = current.peerUserId,
                isVideo = current.isVideo,
                micMuted = muted,
                cameraOff = cameraOff
            )
        )
    }

    fun toggleCallMute() {
        val next = !_callState.value.isMicMuted
        webRtcCallManager.setMicMuted(next)
        _callState.update { it.copy(isMicMuted = next) }
        broadcastMediaState(muted = next, cameraOff = _callState.value.isCameraOff)
    }

    fun toggleCallSpeaker() {
        val next = !_callState.value.isSpeakerOn
        webRtcCallManager.setSpeakerphone(next)
        _callState.update { it.copy(isSpeakerOn = next) }
    }

    fun toggleCallCamera() {
        val next = !_callState.value.isCameraOff
        webRtcCallManager.setCameraOff(next)
        _callState.update { it.copy(isCameraOff = next) }
        broadcastMediaState(muted = _callState.value.isMicMuted, cameraOff = next)
    }

    fun switchCallCamera() {
        webRtcCallManager.switchCamera()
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
            delay(3200)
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
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken
                )
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken)
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Sign in failed")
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
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken
                )
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken)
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
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken
                )
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken)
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
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken
                )
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken)
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Invalid verification code")
            }
        }
    }

    fun signInWithGoogle(
        idToken: String,
        email: String,
        displayName: String,
        avatarUri: String? = null,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _isAuthLoading.value = true
            val res = repository.signInWithGoogle(
                idToken = idToken,
                googleEmail = email,
                googleDisplayName = displayName,
                googleAvatarUri = avatarUri
            )
            _isAuthLoading.value = false
            res.onSuccess { data ->
                com.example.util.GoogleAuthManager.rememberDeviceGoogleAccount(
                    appContext,
                    data.email,
                    data.displayName,
                    data.avatarUri
                )
                prefsRepository.saveSession(
                    userId = data.userId,
                    email = data.email,
                    displayName = data.displayName,
                    username = data.username,
                    bio = data.bio,
                    avatarColor = data.avatarColor,
                    accessToken = data.accessToken,
                    refreshToken = data.refreshToken,
                    avatarUri = data.avatarUri
                )
                initializeSupabaseChatSession(data.userId, data.username, data.accessToken)
                showBanner(data.statusMessage)
                onSuccess()
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Google Sign-In failed")
            }
        }
    }

    fun handleGoogleOAuthCallback(
        uri: android.net.Uri,
        onSuccess: () -> Unit
    ) {
        val parsed = com.example.util.GoogleAuthManager.parseOAuthCallbackUri(uri) ?: return
        when (parsed) {
            is com.example.util.OAuthCallbackResult.Error -> {
                showBanner(parsed.message)
            }
            is com.example.util.OAuthCallbackResult.Tokens -> {
                viewModelScope.launch {
                    _isAuthLoading.value = true
                    val res = repository.signInWithSupabaseOAuthTokens(
                        accessToken = parsed.accessToken,
                        refreshToken = parsed.refreshToken
                    )
                    _isAuthLoading.value = false
                    res.onSuccess { data ->
                        com.example.util.GoogleAuthManager.rememberDeviceGoogleAccount(
                            appContext,
                            data.email,
                            data.displayName,
                            data.avatarUri
                        )
                        prefsRepository.saveSession(
                            userId = data.userId,
                            email = data.email,
                            displayName = data.displayName,
                            username = data.username,
                            bio = data.bio,
                            avatarColor = data.avatarColor,
                            accessToken = data.accessToken,
                            refreshToken = data.refreshToken,
                            avatarUri = data.avatarUri
                        )
                        initializeSupabaseChatSession(data.userId, data.username, data.accessToken)
                        showBanner(data.statusMessage)
                        onSuccess()
                    }.onFailure { err ->
                        showBanner(err.localizedMessage ?: "Google Sign-In failed")
                    }
                }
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

    fun signOut(context: Context? = null) {
        viewModelScope.launch {
            callTimerJob?.cancel()
            callTimeoutJob?.cancel()
            callAutoDismissJob?.cancel()
            pendingOfferSdp = null
            webRtcCallManager.disposeCall()
            _callState.value = ActiveCallUiState()
            realtimeClient.disconnect()
            _needsUsernameSetup.value = false
            _usernameSetupError.value = null
            _exactUserSearchState.value = com.example.ui.components.ExactUserSearchState.Idle
            _activeConversationId.value = null
            _activeConversation.value = null
            _activeConversationMessages.value = emptyList()
            _blockedUserIds.value = emptySet()
            hiddenMessageIds.clear()
            val wasCloudSession = !sessionState.value.accessToken.isNullOrBlank() ||
                !SupabaseClientManager.currentAccessToken.isNullOrBlank()
            SupabaseClientManager.currentAccessToken = null
            if (wasCloudSession) {
                repository.clearCachedChatsForSignOut()
            }
            prefsRepository.clearSession()
            if (context != null) {
                com.example.util.GoogleAuthManager.signOut(context, viewModelScope)
            }
            showBanner("Signed out of VibeChat")
        }
    }

    // --- Cloud Sync ---

    fun syncWithSupabaseCloud() {
        val session = sessionState.value
        val uid = session.userId.ifBlank { "user_default" }
        viewModelScope.launch {
            _isSyncingCloud.value = true
            val res = repository.syncWithSupabase(uid, session.email)
            _isSyncingCloud.value = false
            res.onSuccess { msg ->
                showBanner(msg)
            }.onFailure { err ->
                showBanner(err.localizedMessage ?: "Configure Backend Proxy or Hardware Vault in Settings first")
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
                val currentUid = sessionState.value.userId
                repository.ensureRoomPlaceholder(
                    roomId = roomId,
                    currentUserId = currentUid,
                    peerId = foundUser?.id.orEmpty(),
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
            repository.markConversationRead(conversationId, sessionState.value.userId)
            if (!SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                // Rule 5: Ticks via mark_chat(p_room, p_read)
                com.example.data.remote.SupabaseChatService.markChat(conversationId, read = true)
                val syncRes = repository.syncChatMessagesForRoom(conversationId, sessionState.value.userId)
                syncRes.onSuccess { rows ->
                    val edited = rows.filter { it.isEdited }.map { it.id }.toSet()
                    if (edited.isNotEmpty()) {
                        _editedMessageIds.value = _editedMessageIds.value + edited
                    }
                }
            } else {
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
                loadSmartReplies(list, sessionState.value.userId)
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
            }
        }
    }

    fun sendVoiceMessage(filePath: String?, durationSec: Int, waveformCsv: String) {
        val convId = _activeConversationId.value ?: return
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
                showBanner("Unblock ${otherContact.displayName} to send voice notes")
                return
            }
        }

        val senderId = session.userId.ifBlank { myCanonical }
        val senderName = session.displayName.ifBlank { "You" }
        val replyTarget = _replyingToMessage.value
        _replyingToMessage.value = null

        viewModelScope.launch {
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
        val session = sessionState.value
        val uid = session.userId.ifBlank { "user_me" }
        val uName = session.displayName.ifBlank { "You" }
        viewModelScope.launch {
            val convId = repository.createGroupConversation(
                currentUserId = uid,
                currentUserName = uName,
                groupName = groupName,
                description = description,
                avatarColor = avatarColor,
                memberIds = memberIds
            )
            openConversation(convId)
            showBanner("Group \"${groupName.trim()}\" created!")
            onGroupCreated(convId)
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

    // --- Status Story Actions ---

    fun createStatusStory(
        content: String,
        caption: String,
        mediaUri: String?,
        backgroundColor: String,
        fontStyle: String,
        onCreated: () -> Unit
    ) {
        if (content.isBlank() && mediaUri == null) {
            showBanner("Add text or a photo to post your status")
            return
        }
        val session = sessionState.value
        viewModelScope.launch {
            repository.createStatusStory(
                userId = session.userId.ifBlank { "user_me" },
                userName = session.displayName.ifBlank { "You" },
                userHandle = session.username.ifBlank { "vibechat_user" },
                userAvatarColor = session.avatarColor,
                content = content.ifBlank { caption.ifBlank { "Photo Status 📸" } },
                caption = caption,
                mediaUri = mediaUri,
                backgroundColor = backgroundColor,
                fontStyle = fontStyle
            )
            showBanner("Status story posted!")
            onCreated()
        }
    }

    fun markStatusViewed(statusId: String) {
        val uid = sessionState.value.userId.ifBlank { "user_me" }
        viewModelScope.launch {
            repository.markStatusViewed(statusId, uid)
        }
    }

    fun reactOrReplyToStatus(
        story: StatusStoryEntity,
        reactionOrReplyText: String
    ) {
        val session = sessionState.value
        val uid = session.userId.ifBlank { "user_me" }
        val uName = session.displayName.ifBlank { "You" }
        viewModelScope.launch {
            repository.addReactionToStatus(story.id, reactionOrReplyText.take(4))
            val targetContact = allContacts.value.firstOrNull { it.id == story.userId }
            if (targetContact != null) {
                val convId = repository.startOrOpenDirectChat(uid, targetContact, session.email)
                repository.sendMessage(
                    conversationId = convId,
                    senderId = uid,
                    senderName = uName,
                    senderAvatarColor = session.avatarColor,
                    content = "Replied to your status \"${story.content.take(35)}…\": $reactionOrReplyText",
                    messageType = "TEXT"
                )
            }
            showBanner("Sent \"$reactionOrReplyText\" to ${story.userName}")
        }
    }

    fun deleteStatusStory(statusId: String) {
        viewModelScope.launch {
            repository.deleteStatusStory(statusId)
            showBanner("Status removed")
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

    fun toggleBlockContact(userId: String) {
        viewModelScope.launch {
            val currentlyBlocked = _blockedUserIds.value.contains(userId)
            val remoteResult = if (currentlyBlocked) {
                com.example.data.remote.SupabaseChatService.unblockUser(userId)
            } else {
                com.example.data.remote.SupabaseChatService.blockUser(userId)
            }

            if (remoteResult.isFailure && !com.example.data.remote.SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                showBanner(remoteResult.exceptionOrNull()?.localizedMessage ?: "Could not update block status")
                return@launch
            }

            val updatedSet = if (currentlyBlocked) {
                _blockedUserIds.value - userId
            } else {
                _blockedUserIds.value + userId
            }
            _blockedUserIds.value = updatedSet
            repository.toggleBlockContact(userId)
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
        viewModelScope.launch {
            val localAvatarUri = if (avatarUri != null && avatarUri.startsWith("content://")) {
                ProfilePictureManager.savePickedImageLocally(
                    appContext,
                    android.net.Uri.parse(avatarUri),
                    session.userId.ifBlank { "user_me" }
                )
            } else {
                avatarUri
            }

            val remoteThumbnail = if (!localAvatarUri.isNullOrBlank()) {
                ProfilePictureManager.createBase64Thumbnail(appContext, localAvatarUri)
            } else null

            prefsRepository.updateProfileDetails(
                displayName = displayName,
                username = username,
                bio = bio,
                statusText = statusText,
                avatarColor = avatarColor,
                avatarUri = localAvatarUri
            )
            repository.updateCurrentUserProfile(
                userId = session.userId.ifBlank { "user_me" },
                email = session.email,
                displayName = displayName,
                username = username,
                bio = bio,
                statusText = statusText,
                avatarColor = avatarColor,
                avatarUri = localAvatarUri,
                remoteAvatarUrl = remoteThumbnail
            )
            showBanner("Profile picture and details updated!")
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
            _smartRepliesState.value = SmartRepliesState.Loading
            when (val res = chatAssistRepository.replies(last8)) {
                is ChatAssistResult.Success -> {
                    val replies = res.data.take(3)
                    _smartRepliesState.value = if (replies.isNotEmpty()) {
                        SmartRepliesState.Success(replies)
                    } else {
                        SmartRepliesState.Idle
                    }
                }
                is ChatAssistResult.Error -> {
                    _smartRepliesState.value = SmartRepliesState.Error(res.message)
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
                            SupabaseClientManager.currentAccessToken ?: prefs.sessionFlow.first().accessToken
                        },
                        sessionRefresher = {
                            val refresh = prefs.sessionFlow.first().refreshToken
                            if (!refresh.isNullOrBlank()) {
                                val res = repo.refreshSession(refresh)
                                res.getOrNull()?.let { (newAccess, newRefresh) ->
                                    prefs.updateAccessToken(newAccess, newRefresh)
                                    newAccess
                                }
                            } else null
                        }
                    )
                    return VibeChatViewModel(appContext, repo, prefs, chatAssistRepo) as T
                }
            }
    }
}
