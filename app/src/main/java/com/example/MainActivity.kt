package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.AuthFlowScreen
import com.example.ui.screens.ChangeEmailScreen
import com.example.ui.screens.ChangePasswordScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsTabScreen
import com.example.ui.screens.CommunityDetailScreen
import com.example.ui.screens.ContactsTabScreen
import com.example.ui.screens.ConversationInfoScreen
import com.example.ui.screens.CreateGroupScreen
import com.example.ui.screens.FindChannelsScreen
import com.example.ui.screens.JoinCommunityByCodeDialog
import com.example.ui.screens.NewChannelDialog
import com.example.ui.screens.NewCommunityDialog
import com.example.ui.screens.CreateStatusScreen
import com.example.ui.screens.SettingsTabScreen
import com.example.ui.screens.SetUsernameRequiredDialog
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.StatusStoryViewerScreen
import com.example.ui.screens.StatusTabScreen
import com.example.ui.theme.ChatAccentTheme
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeChatTheme
import com.example.ui.theme.VibeNavy
import com.example.ui.viewmodel.GroupedStatusUser
import com.example.ui.viewmodel.VibeChatViewModel

enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    CHATS("Chats", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_tab_chats"),
    STATUS("Status", Icons.Filled.AutoAwesomeMotion, Icons.Outlined.AutoAwesomeMotion, "nav_tab_status"),
    CONTACTS("Contacts", Icons.Filled.People, Icons.Outlined.PeopleOutline, "nav_tab_contacts"),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_tab_settings")
}

private enum class OverlayRoute {
    NONE,
    CHAT_DETAIL,
    CONVERSATION_INFO,
    CREATE_GROUP,
    COMMUNITY_DETAIL,
    FIND_CHANNELS,
    CREATE_STATUS,
    VIEW_STATUS,
    CHANGE_EMAIL,
    CHANGE_PASSWORD
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VibeChatRootApp()
        }
    }
}

@Composable
fun VibeChatRootApp(
    deferAppInitialization: Boolean = true
) {
    var showSplashScreen by rememberSaveable { mutableStateOf(true) }
    var shouldMountApp by rememberSaveable { mutableStateOf(!deferAppInitialization) }

    LaunchedEffect(deferAppInitialization) {
        if (deferAppInitialization && !shouldMountApp) {
            // Paint the lightweight splash screen on frame 1 before creating ViewModel/Room/network clients
            withFrameNanos { }
            shouldMountApp = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (shouldMountApp) {
            VibeChatMainContent()
        }

        // Instant Splash Screen Overlay (shown immediately on frame 1, independent of ViewModel/DB init)
        AnimatedVisibility(
            visible = showSplashScreen,
            enter = fadeIn(animationSpec = tween(0)),
            exit = fadeOut(animationSpec = tween(280)),
            modifier = Modifier.fillMaxSize()
        ) {
            VibeChatTheme(darkTheme = false) {
                SplashScreen(
                    onSplashFinished = {
                        showSplashScreen = false
                    }
                )
            }
        }
    }
}

@Composable
private fun VibeChatMainContent() {
    val context = LocalContext.current
    val viewModel: VibeChatViewModel = viewModel(
        factory = VibeChatViewModel.provideFactory(context)
    )

    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val vaultConfig by viewModel.vaultConfig.collectAsStateWithLifecycle()
    val conversations by viewModel.filteredConversations.collectAsStateWithLifecycle()
    val allVisibleConversations by viewModel.allVisibleConversations.collectAsStateWithLifecycle()
    val totalUnreadChats by viewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val allContacts by viewModel.allContacts.collectAsStateWithLifecycle()
    val filteredContacts by viewModel.filteredContacts.collectAsStateWithLifecycle()
    val groupedStatuses by viewModel.groupedStatuses.collectAsStateWithLifecycle()
    val starredMessages by viewModel.starredMessages.collectAsStateWithLifecycle()

    val chatSearchQuery by viewModel.chatSearchQuery.collectAsStateWithLifecycle()
    val selectedChatFilter by viewModel.selectedChatFilter.collectAsStateWithLifecycle()
    val contactSearchQuery by viewModel.contactSearchQuery.collectAsStateWithLifecycle()
    val selectedContactFilter by viewModel.selectedContactFilter.collectAsStateWithLifecycle()

    val needsUsernameSetup by viewModel.needsUsernameSetup.collectAsStateWithLifecycle()
    val usernameSetupError by viewModel.usernameSetupError.collectAsStateWithLifecycle()
    val exactUserSearchState by viewModel.exactUserSearchState.collectAsStateWithLifecycle()
    val isStartingExactChat by viewModel.isStartingExactChat.collectAsStateWithLifecycle()
    val onlineUserIds by viewModel.onlineUserIds.collectAsStateWithLifecycle()
    val latestMessageStatuses by viewModel.latestMessageStatuses.collectAsStateWithLifecycle()
    val typingByRoom by viewModel.typingByRoom.collectAsStateWithLifecycle()
    val blockedUserIds by viewModel.blockedUserIds.collectAsStateWithLifecycle()
    val editedMessageIds by viewModel.editedMessageIds.collectAsStateWithLifecycle()
    val callHistory by viewModel.callHistory.collectAsStateWithLifecycle()
    val hasMoreOlderByRoom by viewModel.hasMoreOlderByRoom.collectAsStateWithLifecycle()
    val loadingOlderRoomIds by viewModel.loadingOlderRoomIds.collectAsStateWithLifecycle()

    val activeConversation by viewModel.activeConversation.collectAsStateWithLifecycle()
    val activeMessages by viewModel.activeConversationMessages.collectAsStateWithLifecycle()
    val replyingToMessage by viewModel.replyingToMessage.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerNotification.collectAsStateWithLifecycle()
    val loginNotice by viewModel.loginNotice.collectAsStateWithLifecycle()
    val googleAuthError by viewModel.googleAuthError.collectAsStateWithLifecycle()
    val uploadingMediaItems by viewModel.uploadingMediaItems.collectAsStateWithLifecycle()
    val failedMediaSends by viewModel.failedMediaSends.collectAsStateWithLifecycle()
    val isAuthLoading by viewModel.isAuthLoading.collectAsStateWithLifecycle()
    val isSyncingCloud by viewModel.isSyncingCloud.collectAsStateWithLifecycle()
    val isDeletingAccount by viewModel.isDeletingAccount.collectAsStateWithLifecycle()
    val deleteAccountError by viewModel.deleteAccountError.collectAsStateWithLifecycle()
    val isStatusLoading by viewModel.isStatusLoading.collectAsStateWithLifecycle()
    val isPostingStatus by viewModel.isPostingStatus.collectAsStateWithLifecycle()
    val statusError by viewModel.statusError.collectAsStateWithLifecycle()
    val statusViewersById by viewModel.statusViewersById.collectAsStateWithLifecycle()
    val isStatusViewersLoading by viewModel.isStatusViewersLoading.collectAsStateWithLifecycle()
    val statusViewersError by viewModel.statusViewersError.collectAsStateWithLifecycle()

    val spellCheckState by viewModel.spellCheckState.collectAsStateWithLifecycle()
    val smartRepliesState by viewModel.smartRepliesState.collectAsStateWithLifecycle()
    val rewriteState by viewModel.rewriteState.collectAsStateWithLifecycle()
    val translateState by viewModel.translateState.collectAsStateWithLifecycle()
    val addWordState by viewModel.addWordState.collectAsStateWithLifecycle()
    val callState by viewModel.callState.collectAsStateWithLifecycle()
    val directoryProfiles by viewModel.directoryProfiles.collectAsStateWithLifecycle()
    val isLoadingDirectoryProfiles by viewModel.isLoadingDirectoryProfiles.collectAsStateWithLifecycle()
    val isCreatingGroup by viewModel.isCreatingGroup.collectAsStateWithLifecycle()
    val communities by viewModel.communities.collectAsStateWithLifecycle()
    val isLoadingCommunities by viewModel.isLoadingCommunities.collectAsStateWithLifecycle()
    val activeCommunityDetail by viewModel.activeCommunityDetail.collectAsStateWithLifecycle()
    val isLoadingCommunityDetail by viewModel.isLoadingCommunityDetail.collectAsStateWithLifecycle()
    val isSubmittingCommunityAction by viewModel.isSubmittingCommunityAction.collectAsStateWithLifecycle()
    val announcementRoomIds by viewModel.announcementRoomIds.collectAsStateWithLifecycle()
    val adminAnnouncementRoomIds by viewModel.adminAnnouncementRoomIds.collectAsStateWithLifecycle()
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val channelRoomIds by viewModel.channelRoomIds.collectAsStateWithLifecycle()
    val adminChannelRoomIds by viewModel.adminChannelRoomIds.collectAsStateWithLifecycle()
    val isLoadingChannels by viewModel.isLoadingChannels.collectAsStateWithLifecycle()
    val channelSearchQuery by viewModel.channelSearchQuery.collectAsStateWithLifecycle()
    val channelSearchResults by viewModel.channelSearchResults.collectAsStateWithLifecycle()
    val isSearchingChannels by viewModel.isSearchingChannels.collectAsStateWithLifecycle()
    val isSubmittingChannelAction by viewModel.isSubmittingChannelAction.collectAsStateWithLifecycle()

    val isSystemDark = isSystemInDarkTheme()
    val useDarkTheme = when (session.darkMode) {
        "LIGHT" -> false
        "SYSTEM" -> isSystemDark
        else -> true
    }
    val accentTheme = ChatAccentTheme.fromId(session.accentThemeId)

    var selectedTab by rememberSaveable { mutableStateOf(MainTab.CHATS) }
    var overlayRoute by rememberSaveable { mutableStateOf(OverlayRoute.NONE) }
    var activeStatusGroup by remember { mutableStateOf<GroupedStatusUser?>(null) }
    var showNewCommunityDialog by remember { mutableStateOf(false) }
    var showJoinCommunityDialog by remember { mutableStateOf(false) }
    var showNewChannelDialog by remember { mutableStateOf(false) }

    val unviewedStatusCount = groupedStatuses.count { it.hasUnviewed }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshChatsOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val callContext = LocalContext.current
    var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val action = pendingCallAction
        pendingCallAction = null
        val allGranted = results.values.isNotEmpty() && results.values.all { it }
        if (allGranted) {
            action?.invoke()
        } else {
            val missingCamera = results[Manifest.permission.CAMERA] == false
            val missingMic = results[Manifest.permission.RECORD_AUDIO] == false
            val msg = when {
                missingMic && missingCamera -> "Microphone and camera permissions are required for video calls"
                missingCamera -> "Camera permission is required for video"
                else -> "Microphone permission is required for calls"
            }
            viewModel.showBanner(msg)
        }
    }

    fun runWithCallPermissions(needsCamera: Boolean, action: () -> Unit) {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (needsCamera) add(Manifest.permission.CAMERA)
        }.filter { perm ->
            ContextCompat.checkSelfPermission(callContext, perm) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) {
            action()
        } else {
            pendingCallAction = action
            callPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    VibeChatTheme(
        darkTheme = useDarkTheme,
        accentTheme = accentTheme
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!session.isLoggedIn) {
                AuthFlowScreen(
                    isLoading = isAuthLoading,
                    rememberedLogin = session.rememberedLogin,
                    onSaveRememberedLogin = viewModel::setRememberedLogin,
                    onSignInPassword = { email, password, onCodeSent ->
                        viewModel.verifySignInAndRequestOtp(email, password, onCodeSent)
                    },
                    onSignUpEmail = { email, password, name, username, bio, color, onCodeSent ->
                        viewModel.signUpAndRequestVerification(email, password, name, username, bio, color) {
                            onCodeSent()
                        }
                    },
                    onRequestOtp = { email, name, username, onSent ->
                        viewModel.requestEmailOtp(email, name, username, onSent)
                    },
                    onVerifyOtp = { email, code, name, username, color ->
                        viewModel.verifyEmailOtp(email, code, name, username, color) {
                            overlayRoute = OverlayRoute.NONE
                        }
                    },
                    onSignInGoogle = { idToken, rawNonce, email, name, avatar ->
                        viewModel.signInWithGoogle(idToken, rawNonce, email, name, avatar) {
                            overlayRoute = OverlayRoute.NONE
                        }
                    },
                    onRequestPasswordReset = { email, onSent ->
                        viewModel.requestPasswordReset(email, onSent)
                    },
                    onVerifyPasswordReset = { email, code, newPassword ->
                        viewModel.verifyPasswordReset(email, code, newPassword) {
                            overlayRoute = OverlayRoute.NONE
                        }
                    },
                    googleAuthError = googleAuthError,
                    onSetGoogleAuthError = viewModel::setGoogleAuthError,
                    loginNotice = loginNotice,
                    onShowMessage = viewModel::showBanner
                )
            } else {
                when (overlayRoute) {
                    OverlayRoute.CHAT_DETAIL -> {
                        val myCanonical = remember(session.userId, session.email) {
                            com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
                        }
                        val otherId = remember(activeConversation, session.userId, session.email, myCanonical) {
                            if (activeConversation == null || activeConversation?.isGroup == true) null
                            else {
                                activeConversation?.participantIds()?.firstOrNull {
                                    !it.equals(session.userId, ignoreCase = true) &&
                                        !it.equals(session.email, ignoreCase = true) &&
                                        !it.equals(myCanonical, ignoreCase = true)
                                }
                            }
                        }
                        val otherContact = remember(activeConversation, allContacts, otherId, session.userId, session.email, session.username, myCanonical) {
                            if (activeConversation == null || activeConversation?.isGroup == true) null
                            else {
                                allContacts.filterNot { c ->
                                    c.id.equals(session.userId, ignoreCase = true) ||
                                        c.id.equals(myCanonical, ignoreCase = true) ||
                                        (session.email.isNotBlank() && c.email.equals(session.email, ignoreCase = true)) ||
                                        (session.username.isNotBlank() && c.username.equals(session.username.removePrefix("@"), ignoreCase = true))
                                }.firstOrNull { c ->
                                    (otherId != null && (
                                        c.id.equals(otherId, ignoreCase = true) ||
                                            c.email.equals(otherId, ignoreCase = true) ||
                                            c.username.equals(otherId, ignoreCase = true)
                                        )) ||
                                        (activeConversation?.name?.isNotBlank() == true &&
                                            (c.displayName.equals(activeConversation?.name, ignoreCase = true) ||
                                                c.username.equals(activeConversation?.name?.removePrefix("@"), ignoreCase = true)))
                                }
                            }
                        }
                        val resolvedPeerId = when {
                            otherContact != null && com.example.data.remote.SupabaseChatService.isUuid(otherContact.id) -> otherContact.id
                            com.example.data.remote.SupabaseChatService.isUuid(otherId) -> otherId
                            else -> otherContact?.id ?: otherId
                        }
                        val isContactBlocked = otherContact?.isBlocked == true ||
                            (resolvedPeerId != null && blockedUserIds.contains(resolvedPeerId)) ||
                            (otherId != null && blockedUserIds.contains(otherId))
                        val isPeerOnline = (resolvedPeerId != null && onlineUserIds.contains(resolvedPeerId)) ||
                            (otherId != null && onlineUserIds.contains(otherId))
                        val roomId = activeConversation?.id
                        val isPeerTyping = roomId != null &&
                            (typingByRoom[roomId]?.any { it != session.userId && it != myCanonical } == true)

                        ChatDetailScreen(
                            conversation = activeConversation,
                            messages = activeMessages,
                            currentUserId = session.userId,
                            currentEmail = session.email,
                            currentCanonicalId = myCanonical,
                            otherContact = otherContact,
                            replyingToMessage = replyingToMessage,
                            spellCheckState = spellCheckState,
                            smartRepliesState = smartRepliesState,
                            rewriteState = rewriteState,
                            translateState = translateState,
                            addWordState = addWordState,
                            isContactBlocked = isContactBlocked,
                            isPeerOnline = isPeerOnline,
                            isPeerTyping = isPeerTyping,
                            editedMessageIds = editedMessageIds,
                            uploadingMediaItems = uploadingMediaItems.filter { it.roomId == roomId },
                            failedMediaSends = failedMediaSends.filter { it.roomId == roomId },
                            calls = callHistory,
                            resolvedPeerId = resolvedPeerId,
                            activeGroupCall = if (activeConversation?.isGroup == true && !roomId.isNullOrBlank()) {
                                com.example.util.CallHistoryHelper.activeGroupCallForRoom(callHistory, roomId)
                            } else null,
                            isAnnouncementRoom = roomId != null && announcementRoomIds.contains(roomId),
                            canPostInRoom = when {
                                roomId == null -> true
                                channelRoomIds.contains(roomId) -> adminChannelRoomIds.contains(roomId)
                                announcementRoomIds.contains(roomId) -> adminAnnouncementRoomIds.contains(roomId)
                                else -> true
                            },
                            isChannelRoom = roomId != null && channelRoomIds.contains(roomId),
                            isChannelAdmin = roomId != null && adminChannelRoomIds.contains(roomId),
                            canCallInRoom = when {
                                roomId == null -> true
                                channelRoomIds.contains(roomId) -> false
                                announcementRoomIds.contains(roomId) -> adminAnnouncementRoomIds.contains(roomId)
                                else -> true
                            },
                            onUnfollowChannel = if (roomId != null && channelRoomIds.contains(roomId) && !adminChannelRoomIds.contains(roomId)) {
                                {
                                    viewModel.unfollowChannel(roomId) {
                                        overlayRoute = OverlayRoute.NONE
                                    }
                                }
                            } else null,
                            onJoinGroupCall = { groupCall ->
                                val groupName = activeConversation?.name.orEmpty().ifBlank { "Group Call" }
                                val groupColor = activeConversation?.avatarColor ?: "#0066E6"
                                val groupAvatar = activeConversation?.avatarUri
                                runWithCallPermissions(needsCamera = groupCall.isVideo) {
                                    viewModel.joinGroupCall(groupCall, groupName, groupColor, groupAvatar)
                                }
                            },
                            hasMoreOlder = roomId != null && hasMoreOlderByRoom[roomId] == true,
                            isLoadingOlder = roomId != null && loadingOlderRoomIds.contains(roomId),
                            onLoadOlderMessages = {
                                roomId?.let { viewModel.loadOlderMessages(it) }
                            },
                            onToggleBlockContact = {
                                val targetId = resolvedPeerId.orEmpty()
                                if (targetId.isNotBlank() || !roomId.isNullOrBlank()) {
                                    viewModel.toggleBlockContact(targetId, roomId = roomId)
                                }
                            },
                            onBack = {
                                viewModel.closeActiveConversation()
                                overlayRoute = OverlayRoute.NONE
                            },
                            onOpenInfo = {
                                overlayRoute = OverlayRoute.CONVERSATION_INFO
                            },
                            onSendText = { text, type, uri ->
                                viewModel.sendTextMessage(text, type, uri)
                            },
                            onSendMedia = { path, mime, name, caption, type ->
                                viewModel.sendMediaMessage(
                                    localFilePath = path,
                                    mimeType = mime,
                                    displayName = name,
                                    caption = caption,
                                    messageType = type
                                )
                            },
                            onRetryMediaUpload = viewModel::retryMediaUpload,
                            onDismissFailedMediaUpload = viewModel::dismissFailedMediaUpload,
                            onSendVoice = { path, dur, wave ->
                                viewModel.sendVoiceMessage(path, dur, wave)
                            },
                            onSelectReply = { viewModel.setReplyingToMessage(it) },
                            onToggleReaction = { msgId, emoji ->
                                viewModel.toggleReaction(msgId, emoji)
                            },
                            onToggleStar = { viewModel.toggleStarMessage(it) },
                            onDeleteMessage = { viewModel.deleteMessageForMe(it) },
                            onDeleteForMe = { viewModel.deleteMessageForMe(it) },
                            onDeleteForEveryone = { viewModel.deleteMessageForEveryone(it) },
                            onEditMessage = { msgId, newBody -> viewModel.editMessage(msgId, newBody) },
                            onClearChat = {
                                activeConversation?.id?.let { convId ->
                                    viewModel.deleteConversation(convId)
                                    overlayRoute = OverlayRoute.NONE
                                }
                            },
                            onTypingChanged = viewModel::onTypingChanged,
                            onMessageInputChanged = viewModel::onMessageInputChanged,
                            onAddWordToDictionary = viewModel::addWordToDictionary,
                            onRewriteText = { text, tone, onApplied ->
                                viewModel.rewriteMessage(text, tone, onApplied)
                            },
                            onTranslateMessage = { msg, targetLang ->
                                viewModel.translateMessage(msg, targetLang)
                            },
                            onClearTranslation = viewModel::clearTranslation,
                            onDismissSmartReplies = viewModel::dismissSmartReplies,
                            onDismissSpellCheck = viewModel::clearSpellCheck,
                            onStartVoiceCall = {
                                if (activeConversation?.isGroup == true && !roomId.isNullOrBlank()) {
                                    val groupName = activeConversation?.name.orEmpty().ifBlank { "Group Call" }
                                    val groupColor = activeConversation?.avatarColor ?: "#0066E6"
                                    val groupAvatar = activeConversation?.avatarUri
                                    runWithCallPermissions(needsCamera = false) {
                                        viewModel.startGroupCall(
                                            roomId = roomId,
                                            groupName = groupName,
                                            avatarColor = groupColor,
                                            avatarUri = groupAvatar,
                                            isVideo = false
                                        )
                                    }
                                } else {
                                    val targetId = resolvedPeerId.orEmpty()
                                    val peerName = otherContact?.displayName ?: activeConversation?.name.orEmpty()
                                    val peerColor = otherContact?.avatarColor ?: activeConversation?.avatarColor ?: "#0066E6"
                                    val peerAvatar = otherContact?.avatarUri ?: activeConversation?.avatarUri
                                    runWithCallPermissions(needsCamera = false) {
                                        viewModel.startOutgoingCall(
                                            roomId = roomId.orEmpty(),
                                            peerUserId = targetId,
                                            peerName = peerName,
                                            peerAvatarColor = peerColor,
                                            peerAvatarUri = peerAvatar,
                                            isVideo = false
                                        )
                                    }
                                }
                            },
                            onStartVideoCall = {
                                if (activeConversation?.isGroup == true && !roomId.isNullOrBlank()) {
                                    val groupName = activeConversation?.name.orEmpty().ifBlank { "Group Call" }
                                    val groupColor = activeConversation?.avatarColor ?: "#0066E6"
                                    val groupAvatar = activeConversation?.avatarUri
                                    runWithCallPermissions(needsCamera = true) {
                                        viewModel.startGroupCall(
                                            roomId = roomId,
                                            groupName = groupName,
                                            avatarColor = groupColor,
                                            avatarUri = groupAvatar,
                                            isVideo = true
                                        )
                                    }
                                } else {
                                    val targetId = resolvedPeerId.orEmpty()
                                    val peerName = otherContact?.displayName ?: activeConversation?.name.orEmpty()
                                    val peerColor = otherContact?.avatarColor ?: activeConversation?.avatarColor ?: "#0066E6"
                                    val peerAvatar = otherContact?.avatarUri ?: activeConversation?.avatarUri
                                    runWithCallPermissions(needsCamera = true) {
                                        viewModel.startOutgoingCall(
                                            roomId = roomId.orEmpty(),
                                            peerUserId = targetId,
                                            peerName = peerName,
                                            peerAvatarColor = peerColor,
                                            peerAvatarUri = peerAvatar,
                                            isVideo = true
                                        )
                                    }
                                }
                            }
                        )
                    }

                    OverlayRoute.CONVERSATION_INFO -> {
                        val infoOtherId = remember(activeConversation, session.userId) {
                            if (activeConversation == null || activeConversation?.isGroup == true) null
                            else activeConversation?.participantIds()?.firstOrNull { it != session.userId }
                        }
                        val otherContact = remember(activeConversation, allContacts, infoOtherId) {
                            if (activeConversation == null || activeConversation?.isGroup == true) null
                            else {
                                allContacts.firstOrNull { it.id == infoOtherId || it.displayName.equals(activeConversation?.name, ignoreCase = true) }
                            }
                        }
                        val isContactBlocked = otherContact?.isBlocked == true ||
                            (otherContact?.id != null && blockedUserIds.contains(otherContact.id)) ||
                            (infoOtherId != null && blockedUserIds.contains(infoOtherId))

                        ConversationInfoScreen(
                            conversation = activeConversation,
                            allContacts = allContacts,
                            currentUserName = session.displayName.ifBlank { "You" },
                            currentUserId = session.userId,
                            isContactBlocked = isContactBlocked,
                            onToggleBlockContact = {
                                val targetId = otherContact?.id ?: activeConversation?.participantIds()?.firstOrNull { it != session.userId }.orEmpty()
                                val activeRoomId = activeConversation?.id
                                if (targetId.isNotBlank() || !activeRoomId.isNullOrBlank()) {
                                    viewModel.toggleBlockContact(targetId, roomId = activeRoomId)
                                }
                            },
                            onBack = { overlayRoute = OverlayRoute.CHAT_DETAIL },
                            onUpdateGroup = { id, name, desc, members ->
                                viewModel.updateGroupDetails(id, name, desc, members)
                            },
                            onToggleMute = { viewModel.toggleMuteConversation(it) },
                            onTogglePin = { viewModel.togglePinConversation(it) },
                            onDeleteOrLeave = { id ->
                                viewModel.deleteConversation(id)
                                overlayRoute = OverlayRoute.NONE
                            }
                        )
                    }

                    OverlayRoute.CREATE_GROUP -> {
                        LaunchedEffect(Unit) {
                            viewModel.loadGroupCandidateProfiles()
                        }
                        CreateGroupScreen(
                            contacts = allContacts.filter { it.id != session.userId },
                            directoryProfiles = directoryProfiles,
                            isLoadingProfiles = isLoadingDirectoryProfiles,
                            isCreating = isCreatingGroup,
                            onBack = { overlayRoute = OverlayRoute.NONE },
                            onCreateGroup = { name, desc, color, members ->
                                viewModel.createNewGroup(name, desc, color, members) {
                                    overlayRoute = OverlayRoute.CHAT_DETAIL
                                }
                            }
                        )
                    }

                    OverlayRoute.COMMUNITY_DETAIL -> {
                        CommunityDetailScreen(
                            detail = activeCommunityDetail,
                            isLoading = isLoadingCommunityDetail,
                            isSubmittingAction = isSubmittingCommunityAction,
                            onBack = {
                                viewModel.closeCommunity()
                                overlayRoute = OverlayRoute.NONE
                            },
                            onRefresh = {
                                activeCommunityDetail?.community?.id?.let { cid ->
                                    viewModel.refreshCommunityDetail(cid)
                                }
                            },
                            onCopyInviteCode = {
                                viewModel.showBanner("Invite code copied!")
                            },
                            onOpenRoom = { room ->
                                viewModel.openCommunityRoom(room) {
                                    overlayRoute = OverlayRoute.CHAT_DETAIL
                                }
                            },
                            onJoinGroup = { room ->
                                viewModel.joinCommunityGroup(room) {
                                    overlayRoute = OverlayRoute.CHAT_DETAIL
                                }
                            },
                            onAddGroup = { groupName ->
                                activeCommunityDetail?.community?.id?.let { cid ->
                                    viewModel.createCommunityGroup(cid, groupName)
                                }
                            },
                            onLeaveCommunity = {
                                activeCommunityDetail?.community?.id?.let { cid ->
                                    viewModel.leaveCommunity(cid) {
                                        overlayRoute = OverlayRoute.NONE
                                    }
                                }
                            }
                        )
                    }

                    OverlayRoute.FIND_CHANNELS -> {
                        FindChannelsScreen(
                            query = channelSearchQuery,
                            results = channelSearchResults,
                            isSearching = isSearchingChannels,
                            isSubmittingAction = isSubmittingChannelAction,
                            onQueryChange = viewModel::setChannelSearchQuery,
                            onSearch = viewModel::searchChannels,
                            onFollow = { channel ->
                                viewModel.followChannel(channel)
                            },
                            onUnfollow = { channel ->
                                viewModel.unfollowChannel(channel.roomId)
                            },
                            onOpenChannel = { channel ->
                                viewModel.openChannel(channel) {
                                    overlayRoute = OverlayRoute.CHAT_DETAIL
                                }
                            },
                            onBack = { overlayRoute = OverlayRoute.NONE }
                        )
                    }

                    OverlayRoute.CREATE_STATUS -> {
                        CreateStatusScreen(
                            onBack = {
                                viewModel.clearStatusError()
                                overlayRoute = OverlayRoute.NONE
                            },
                            isPosting = isPostingStatus,
                            errorMessage = statusError,
                            onPostStatus = { text, caption, uri, bg, font ->
                                viewModel.createStatusStory(text, caption, uri, bg, font) {
                                    overlayRoute = OverlayRoute.NONE
                                    selectedTab = MainTab.STATUS
                                }
                            }
                        )
                    }

                    OverlayRoute.VIEW_STATUS -> {
                        val group = activeStatusGroup?.let { current ->
                            groupedStatuses.firstOrNull { it.userId == current.userId } ?: current
                        }
                        if (group != null) {
                            StatusStoryViewerScreen(
                                group = group,
                                currentUserId = session.userId,
                                onClose = { overlayRoute = OverlayRoute.NONE },
                                onStoryViewed = { viewModel.markStatusViewed(it) },
                                onReactOrReply = { story, reply ->
                                    viewModel.reactOrReplyToStatus(story, reply)
                                },
                                onDeleteStory = { viewModel.deleteStatusStory(it) },
                                viewersByStoryId = statusViewersById,
                                isViewersLoading = isStatusViewersLoading,
                                viewersError = statusViewersError,
                                onLoadViewers = { viewModel.loadStatusViewers(it) }
                            )
                        } else {
                            overlayRoute = OverlayRoute.NONE
                        }
                    }

                    OverlayRoute.CHANGE_EMAIL -> {
                        ChangeEmailScreen(
                            currentEmail = session.email,
                            isLoading = isAuthLoading,
                            onSendCode = { newEmail, onSent ->
                                viewModel.requestEmailChangeCode(newEmail, onSent)
                            },
                            onUpdateEmail = { newEmail, code, onSuccess ->
                                viewModel.verifyAndChangeEmail(newEmail, code, onSuccess)
                            },
                            onBack = { overlayRoute = OverlayRoute.NONE }
                        )
                    }

                    OverlayRoute.CHANGE_PASSWORD -> {
                        ChangePasswordScreen(
                            accountEmail = session.email,
                            isLoading = isAuthLoading,
                            onUpdatePassword = { current, newPass, confirm, onSuccess ->
                                viewModel.changeAccountPassword(current, newPass, confirm, onSuccess)
                            },
                            onBack = { overlayRoute = OverlayRoute.NONE }
                        )
                    }

                    OverlayRoute.NONE -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val isWideScreen = maxWidth >= 640.dp
                            val isDarkNav = MaterialTheme.colorScheme.background.luminance() < 0.5f
                            val navBg = if (isDarkNav) MaterialTheme.colorScheme.surface else Color.White
                            val inactiveNavColor = if (isDarkNav) MaterialTheme.colorScheme.onSurfaceVariant else VibeNavy
                            val navDivider = if (isDarkNav) MaterialTheme.colorScheme.outline.copy(alpha = 0.25f) else Color(0xFFE2ECFA)

                            Scaffold(
                                contentWindowInsets = WindowInsets.safeDrawing,
                                bottomBar = {
                                    if (!isWideScreen) {
                                        Surface(
                                            color = navBg,
                                            tonalElevation = 0.dp,
                                            shadowElevation = 6.dp
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .navigationBarsPadding()
                                            ) {
                                                HorizontalDivider(color = navDivider, thickness = 1.dp)
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                                                        .heightIn(min = 66.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    MainTab.entries.forEach { tab ->
                                                        val isSelected = selectedTab == tab
                                                        val badgeCount = when (tab) {
                                                            MainTab.CHATS -> totalUnreadChats
                                                            MainTab.STATUS -> unviewedStatusCount
                                                            else -> 0
                                                        }
                                                        val tint = if (isSelected) VibeBlue else inactiveNavColor
                                                        Column(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .heightIn(min = 66.dp)
                                                                .clickable { selectedTab = tab }
                                                                .padding(horizontal = 2.dp, vertical = 6.dp)
                                                                .testTag(tab.testTag),
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.Center
                                                        ) {
                                                            BadgedBox(
                                                                badge = {
                                                                    if (badgeCount > 0) {
                                                                        Badge(
                                                                            containerColor = Color(0xFFEF4444),
                                                                            contentColor = Color.White
                                                                        ) {
                                                                            Text(badgeCount.toString())
                                                                        }
                                                                    }
                                                                }
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                                                    contentDescription = tab.label,
                                                                    tint = tint,
                                                                    modifier = Modifier.size(24.dp)
                                                                )
                                                            }
                                                            Spacer(modifier = Modifier.height(3.dp))
                                                            Text(
                                                                text = tab.label,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                                color = tint,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Spacer(modifier = Modifier.height(4.dp))
                                                            Box(
                                                                modifier = Modifier
                                                                    .width(44.dp)
                                                                    .height(3.dp)
                                                                    .clip(RoundedCornerShape(50))
                                                                    .background(if (isSelected) VibeBlue else Color.Transparent)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            ) { innerPadding ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                ) {
                                    if (isWideScreen) {
                                        NavigationRail(
                                            containerColor = navBg
                                        ) {
                                            MainTab.entries.forEach { tab ->
                                                val isSelected = selectedTab == tab
                                                val badgeCount = when (tab) {
                                                    MainTab.CHATS -> totalUnreadChats
                                                    MainTab.STATUS -> unviewedStatusCount
                                                    else -> 0
                                                }
                                                NavigationRailItem(
                                                    selected = isSelected,
                                                    onClick = { selectedTab = tab },
                                                    icon = {
                                                        BadgedBox(
                                                            badge = {
                                                                if (badgeCount > 0) {
                                                                    Badge(
                                                                        containerColor = Color(0xFFEF4444),
                                                                        contentColor = Color.White
                                                                    ) { Text(badgeCount.toString()) }
                                                                }
                                                            }
                                                        ) {
                                                            Icon(
                                                                imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                                                contentDescription = tab.label
                                                            )
                                                        }
                                                    },
                                                    label = {
                                                        Text(
                                                            text = tab.label,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                        )
                                                    },
                                                    colors = NavigationRailItemDefaults.colors(
                                                        selectedIconColor = VibeBlue,
                                                        selectedTextColor = VibeBlue,
                                                        indicatorColor = VibeBlue.copy(alpha = 0.12f),
                                                        unselectedIconColor = inactiveNavColor,
                                                        unselectedTextColor = inactiveNavColor
                                                    ),
                                                    modifier = Modifier.testTag(tab.testTag)
                                                )
                                            }
                                        }
                                    }

                                    Box(modifier = Modifier.weight(1f)) {
                                        when (selectedTab) {
                                            MainTab.CHATS -> {
                                                val myCanonical = remember(session.userId, session.email) {
                                                    com.example.data.remote.SupabaseAuthRegistry.resolveCanonicalUserId(session.userId, session.email)
                                                }
                                                ChatsTabScreen(
                                                    conversations = conversations,
                                                    searchQuery = chatSearchQuery,
                                                    selectedFilter = selectedChatFilter,
                                                    allContacts = allContacts,
                                                    currentUserId = session.userId,
                                                    currentEmail = session.email,
                                                    currentCanonicalId = myCanonical,
                                                    exactUserSearchState = exactUserSearchState,
                                                    isStartingExactChat = isStartingExactChat,
                                                    onlineUserIds = onlineUserIds,
                                                    latestMessageStatuses = latestMessageStatuses,
                                                    callHistory = callHistory,
                                                    onSearchExactUser = viewModel::searchExactUserByUsername,
                                                    onStartChatByExactUsername = { username ->
                                                        viewModel.startChatByExactUsername(username) {
                                                            overlayRoute = OverlayRoute.CHAT_DETAIL
                                                        }
                                                    },
                                                    onSearchQueryChange = viewModel::setChatSearchQuery,
                                                    onFilterChange = viewModel::setChatFilter,
                                                    onOpenConversation = { convId ->
                                                        viewModel.openConversation(convId)
                                                        overlayRoute = OverlayRoute.CHAT_DETAIL
                                                    },
                                                    onCreateGroupClick = {
                                                        overlayRoute = OverlayRoute.CREATE_GROUP
                                                    },
                                                    onNewDirectChatClick = {
                                                        selectedTab = MainTab.CONTACTS
                                                    },
                                                    onOpenSelfChat = {
                                                        viewModel.openSelfChat {
                                                            overlayRoute = OverlayRoute.CHAT_DETAIL
                                                        }
                                                    },
                                                    onTogglePin = viewModel::togglePinConversation,
                                                    onToggleMute = viewModel::toggleMuteConversation,
                                                    onDeleteConversation = viewModel::deleteConversation,
                                                    onSupabaseBadgeClick = {
                                                        selectedTab = MainTab.SETTINGS
                                                    },
                                                    totalUnreadCount = totalUnreadChats,
                                                    communities = communities,
                                                    isLoadingCommunities = isLoadingCommunities,
                                                    onNewCommunityClick = {
                                                        showNewCommunityDialog = true
                                                    },
                                                    onJoinCommunityWithCodeClick = {
                                                        showJoinCommunityDialog = true
                                                    },
                                                    onRefreshCommunities = {
                                                        viewModel.loadCommunities()
                                                    },
                                                    onOpenCommunity = { community ->
                                                        viewModel.openCommunity(community.id)
                                                        overlayRoute = OverlayRoute.COMMUNITY_DETAIL
                                                    },
                                                    channels = channels,
                                                    channelRoomIds = channelRoomIds,
                                                    channelConversationsByRoomId = remember(allVisibleConversations, channelRoomIds) {
                                                        allVisibleConversations
                                                            .filter { channelRoomIds.contains(it.id) }
                                                            .associateBy { it.id }
                                                    },
                                                    isLoadingChannels = isLoadingChannels,
                                                    onNewChannelClick = {
                                                        showNewChannelDialog = true
                                                    },
                                                    onFindChannelsClick = {
                                                        overlayRoute = OverlayRoute.FIND_CHANNELS
                                                    },
                                                    onRefreshChannels = {
                                                        viewModel.loadChannels()
                                                    },
                                                    onOpenChannel = { channel ->
                                                        viewModel.openChannel(channel) {
                                                            overlayRoute = OverlayRoute.CHAT_DETAIL
                                                        }
                                                    }
                                                )
                                            }

                                            MainTab.STATUS -> {
                                                StatusTabScreen(
                                                    groupedStatuses = groupedStatuses,
                                                    session = session,
                                                    isLoading = isStatusLoading,
                                                    errorMessage = statusError,
                                                    onRetry = { viewModel.refreshStatuses() },
                                                    onCreateStatusClick = {
                                                        viewModel.clearStatusError()
                                                        overlayRoute = OverlayRoute.CREATE_STATUS
                                                    },
                                                    onOpenUserStories = { group ->
                                                        activeStatusGroup = group
                                                        overlayRoute = OverlayRoute.VIEW_STATUS
                                                    }
                                                )
                                            }

                                            MainTab.CONTACTS -> {
                                                ContactsTabScreen(
                                                    contacts = filteredContacts,
                                                    searchQuery = contactSearchQuery,
                                                    selectedFilter = selectedContactFilter,
                                                    exactUserSearchState = exactUserSearchState,
                                                    isStartingExactChat = isStartingExactChat,
                                                    onlineUserIds = onlineUserIds,
                                                    onSearchExactUser = viewModel::searchExactUserByUsername,
                                                    onStartChatByExactUsername = { username ->
                                                        viewModel.startChatByExactUsername(username) {
                                                            overlayRoute = OverlayRoute.CHAT_DETAIL
                                                        }
                                                    },
                                                    currentUserDisplayName = session.displayName,
                                                    currentUserUsername = session.username,
                                                    onOpenSelfChat = {
                                                        viewModel.openSelfChat {
                                                            overlayRoute = OverlayRoute.CHAT_DETAIL
                                                        }
                                                    },
                                                    onSearchQueryChange = viewModel::setContactSearchQuery,
                                                    onFilterChange = viewModel::setContactFilter,
                                                    onStartChatWithContact = { contact ->
                                                        viewModel.openDirectChatWithContact(contact) {
                                                            overlayRoute = OverlayRoute.CHAT_DETAIL
                                                        }
                                                    },
                                                    onToggleFavorite = viewModel::toggleFavoriteContact,
                                                    onToggleBlock = viewModel::toggleBlockContact,
                                                    onAddContact = viewModel::addNewContact
                                                )
                                            }

                                            MainTab.SETTINGS -> {
                                                SettingsTabScreen(
                                                    session = session,
                                                    vaultConfig = vaultConfig,
                                                    starredMessages = starredMessages,
                                                    isSyncingCloud = isSyncingCloud,
                                                    allContacts = allContacts,
                                                    onToggleBlockContact = viewModel::toggleBlockContact,
                                                    onUpdateProfile = viewModel::updateProfile,
                                                    onSaveVaultConfig = viewModel::saveHardwareVaultConfig,
                                                    onClearVaultConfig = viewModel::clearHardwareVaultConfig,
                                                    onSetDarkMode = viewModel::setDarkMode,
                                                    onSetAccentTheme = viewModel::setAccentTheme,
                                                    onSetReadReceipts = viewModel::setReadReceipts,
                                                    onSetOnlineStatus = viewModel::setOnlineStatusVisible,
                                                    onSetNotifications = viewModel::setNotificationsEnabled,
                                                    onSetGroupNotifications = viewModel::setGroupNotificationsEnabled,
                                                    onSetCallNotifications = viewModel::setCallNotificationsEnabled,
                                                    onSetVibration = viewModel::setVibrationEnabled,
                                                    onSetReplySuggestions = viewModel::setReplySuggestionsEnabled,
                                                    onSyncSupabase = viewModel::syncWithSupabaseCloud,
                                                    onOpenChangeEmail = { overlayRoute = OverlayRoute.CHANGE_EMAIL },
                                                    onOpenChangePassword = { overlayRoute = OverlayRoute.CHANGE_PASSWORD },
                                                    isDeletingAccount = isDeletingAccount,
                                                    deleteAccountError = deleteAccountError,
                                                    onClearDeleteAccountError = viewModel::clearDeleteAccountError,
                                                    onDeleteAccount = {
                                                        viewModel.deleteAccount(context) {
                                                            overlayRoute = OverlayRoute.NONE
                                                            selectedTab = MainTab.CHATS
                                                            activeStatusGroup = null
                                                        }
                                                    },
                                                    onSignOut = {
                                                        overlayRoute = OverlayRoute.NONE
                                                        selectedTab = MainTab.CHATS
                                                        activeStatusGroup = null
                                                        viewModel.signOut(context)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (needsUsernameSetup) {
                    SetUsernameRequiredDialog(
                        isLoading = isAuthLoading,
                        errorMessage = usernameSetupError,
                        onSubmitUsername = viewModel::submitRequiredUsername
                    )
                }
                if (showNewCommunityDialog) {
                    NewCommunityDialog(
                        isSubmitting = isSubmittingCommunityAction,
                        onDismiss = { showNewCommunityDialog = false },
                        onCreate = { name, description ->
                            viewModel.createCommunity(name, description) {
                                showNewCommunityDialog = false
                                overlayRoute = OverlayRoute.COMMUNITY_DETAIL
                            }
                        }
                    )
                }
                if (showJoinCommunityDialog) {
                    JoinCommunityByCodeDialog(
                        isSubmitting = isSubmittingCommunityAction,
                        onDismiss = { showJoinCommunityDialog = false },
                        onJoin = { code ->
                            viewModel.joinCommunityByCode(code) { communityId ->
                                showJoinCommunityDialog = false
                                if (!communityId.isNullOrBlank()) {
                                    overlayRoute = OverlayRoute.COMMUNITY_DETAIL
                                }
                            }
                        }
                    )
                }
                if (showNewChannelDialog) {
                    NewChannelDialog(
                        isSubmitting = isSubmittingChannelAction,
                        onDismiss = { showNewChannelDialog = false },
                        onCreate = { name, description ->
                            viewModel.createChannel(name, description) {
                                showNewChannelDialog = false
                                overlayRoute = OverlayRoute.CHAT_DETAIL
                            }
                        }
                    )
                }
            }

            // Full-screen LiveKit Voice & Video Call Overlay (visible over all tabs)
            if (callState.phase != com.example.ui.screens.CallPhase.IDLE) {
                com.example.ui.screens.CallScreen(
                    state = callState,
                    liveKitCallManager = viewModel.liveKitCallManager,
                    onAcceptCall = {
                        runWithCallPermissions(needsCamera = callState.isVideo) {
                            viewModel.acceptIncomingCall()
                        }
                    },
                    onDeclineCall = viewModel::declineIncomingCall,
                    onEndCall = { viewModel.endActiveCall() },
                    onToggleMute = viewModel::toggleCallMute,
                    onToggleSpeaker = viewModel::toggleCallSpeaker,
                    onToggleCamera = {
                        if (callState.isCameraOff) {
                            runWithCallPermissions(needsCamera = true) {
                                viewModel.toggleCallCamera()
                            }
                        } else {
                            viewModel.toggleCallCamera()
                        }
                    },
                    onSwitchCamera = viewModel::switchCallCamera
                )
            }

            // Floating Banner Toast
            AnimatedVisibility(
                visible = bannerMessage != null,
                enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Surface(
                    onClick = { viewModel.dismissBanner() },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    tonalElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = bannerMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
