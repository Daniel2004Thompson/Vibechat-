package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ConversationEntity
import com.example.data.local.LatestMessageStatus
import com.example.data.local.UserProfileEntity
import com.example.ui.components.ExactUserSearchState
import com.example.ui.components.ExactUsernameSearchCard
import com.example.ui.components.SupabaseConnectionBadge
import com.example.ui.components.VibeAvatar
import com.example.ui.components.VibeChatInlineHeaderLogo
import com.example.ui.components.VibeMainScreenBackdrop
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.Videocam
import com.example.data.remote.CallRowDto
import com.example.ui.theme.VibeBlue
import com.example.ui.viewmodel.ChatFilterType
import com.example.util.CallDirection
import com.example.util.CallHistoryHelper
import com.example.util.DateUtils
import com.example.util.EffectiveCallStatus
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatsTabScreen(
    conversations: List<ConversationEntity>,
    searchQuery: String,
    selectedFilter: ChatFilterType,
    allContacts: List<UserProfileEntity> = emptyList(),
    currentUserId: String = "",
    currentEmail: String = "",
    currentCanonicalId: String = "",
    exactUserSearchState: ExactUserSearchState = ExactUserSearchState.Idle,
    isStartingExactChat: Boolean = false,
    onlineUserIds: Set<String> = emptySet(),
    latestMessageStatuses: Map<String, LatestMessageStatus> = emptyMap(),
    callHistory: List<CallRowDto> = emptyList(),
    onSearchExactUser: (String) -> Unit = {},
    onStartChatByExactUsername: (String) -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onFilterChange: (ChatFilterType) -> Unit,
    onOpenConversation: (String) -> Unit,
    onCreateGroupClick: () -> Unit,
    onNewDirectChatClick: () -> Unit,
    onOpenSelfChat: () -> Unit = {},
    onTogglePin: (String) -> Unit,
    onToggleMute: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onSupabaseBadgeClick: () -> Unit,
    totalUnreadCount: Int? = null,
    communities: List<com.example.data.remote.CommunityDto> = emptyList(),
    isLoadingCommunities: Boolean = false,
    onNewCommunityClick: () -> Unit = {},
    onJoinCommunityWithCodeClick: () -> Unit = {},
    onRefreshCommunities: () -> Unit = {},
    onOpenCommunity: (com.example.data.remote.CommunityDto) -> Unit = {},
    channels: List<com.example.data.remote.ChannelDto> = emptyList(),
    channelRoomIds: Set<String> = emptySet(),
    channelConversationsByRoomId: Map<String, ConversationEntity> = emptyMap(),
    isLoadingChannels: Boolean = false,
    onNewChannelClick: () -> Unit = {},
    onFindChannelsClick: () -> Unit = {},
    onRefreshChannels: () -> Unit = {},
    onOpenChannel: (com.example.data.remote.ChannelDto) -> Unit = {}
) {
    var actionDialogTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val totalUnread = totalUnreadCount ?: remember(conversations) { conversations.sumOf { it.unreadCount } }
    val selfTokens = remember(currentUserId, currentEmail, currentCanonicalId) {
        setOf(currentUserId, currentEmail, currentCanonicalId)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
    }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(callHistory) {
        while (true) {
            val currentNow = System.currentTimeMillis()
            nowMillis = currentNow
            val nextDelay = CallHistoryHelper.nextRingingExpiryDelayMillis(callHistory, currentNow) ?: break
            delay(nextDelay)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VibeMainScreenBackdrop(isDark = isDark)

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header matching reference: Official VibeChat logo + New Group pill + Cloud badge
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    VibeChatInlineHeaderLogo(
                        logoSize = 36.dp,
                        fontSize = 24.sp,
                        useThemeOnDark = true,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 8.dp)
                    )

                    Surface(
                        onClick = onCreateGroupClick,
                        shape = RoundedCornerShape(50),
                        color = if (isDark) MaterialTheme.colorScheme.primaryContainer else Color(0xFFEAF3FF),
                        border = BorderStroke(1.dp, if (isDark) MaterialTheme.colorScheme.outline else Color(0xFFD0E3FF)),
                        modifier = Modifier.testTag("create_group_top_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GroupAdd,
                                contentDescription = "Create Group",
                                tint = VibeBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "New Group",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                SupabaseConnectionBadge(onClick = onSupabaseBadgeClick)
            }

            // Search Chats & Contacts Field
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = "Search chats, contacts…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val nextIndex = (ChatFilterType.entries.indexOf(selectedFilter) + 1) % ChatFilterType.entries.size
                                onFilterChange(ChatFilterType.entries[nextIndex])
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Cycle chat filter",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = if (isDark) MaterialTheme.colorScheme.surfaceVariant else Color(0xFFEAF3FF),
                    unfocusedContainerColor = if (isDark) MaterialTheme.colorScheme.surfaceVariant else Color(0xFFEAF3FF),
                    focusedBorderColor = VibeBlue,
                    unfocusedBorderColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .testTag("chat_search_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Filter Pills: All, Unread (with red badge count), Groups, Direct
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ChatFilterType.entries) { filter ->
                    val isSelected = selectedFilter == filter
                    Surface(
                        onClick = { onFilterChange(filter) },
                        shape = RoundedCornerShape(50),
                        color = if (isSelected) VibeBlue else MaterialTheme.colorScheme.surface,
                        border = if (isSelected) null else BorderStroke(
                            1.dp,
                            if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else Color(0xFFD8E6FA)
                        ),
                        shadowElevation = if (isSelected) 2.dp else 0.dp,
                        modifier = Modifier.testTag("chat_filter_${filter.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                            if (filter == ChatFilterType.UNREAD && totalUnread > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF4444)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (totalUnread > 99) "99" else totalUnread.toString(),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (selectedFilter == ChatFilterType.COMMUNITIES) {
                CommunitiesListSection(
                    communities = communities,
                    searchQuery = searchQuery,
                    isLoading = isLoadingCommunities,
                    onNewCommunityClick = onNewCommunityClick,
                    onJoinWithCodeClick = onJoinCommunityWithCodeClick,
                    onRefreshClick = onRefreshCommunities,
                    onOpenCommunity = onOpenCommunity,
                    modifier = Modifier.weight(1f)
                )
            } else if (selectedFilter == ChatFilterType.CHANNELS) {
                ChannelsListSection(
                    channels = channels,
                    conversationByRoomId = channelConversationsByRoomId,
                    searchQuery = searchQuery,
                    isLoading = isLoadingChannels,
                    onNewChannelClick = onNewChannelClick,
                    onFindChannelsClick = onFindChannelsClick,
                    onRefreshClick = onRefreshChannels,
                    onOpenChannel = onOpenChannel,
                    modifier = Modifier.weight(1f)
                )
            } else {
            // Find User by Exact Username (Privacy-First RPC Lookup)
            ExactUsernameSearchCard(
                searchState = exactUserSearchState,
                isStartingChat = isStartingExactChat,
                onSearchExactUsername = onSearchExactUser,
                onStartChatByUsername = onStartChatByExactUsername,
                modifier = Modifier.padding(horizontal = 18.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (conversations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFFE6F1FF),
                            modifier = Modifier.size(72.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = VibeBlue,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (searchQuery.isNotBlank()) "No conversations matching \"$searchQuery\"" else "No visible chats yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Type someone's exact full username above and tap Search to start a private chat.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FilledTonalButton(
                            onClick = onOpenSelfChat,
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Default.BookmarkBorder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Message yourself")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 18.dp,
                        end = 18.dp,
                        top = 2.dp,
                        bottom = 104.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(conversations, key = { it.id }) { conv ->
                        val otherId = if (!conv.isGroup) {
                            conv.participantIds().firstOrNull {
                                !it.equals(currentUserId, ignoreCase = true) &&
                                    !it.equals(currentEmail, ignoreCase = true) &&
                                    !it.equals(currentCanonicalId, ignoreCase = true)
                            }
                        } else null
                        val otherContact = if (!conv.isGroup) {
                            allContacts.filterNot { c ->
                                c.id.equals(currentUserId, ignoreCase = true) ||
                                    c.id.equals(currentCanonicalId, ignoreCase = true) ||
                                    (currentEmail.isNotBlank() && c.email.equals(currentEmail, ignoreCase = true))
                            }.firstOrNull { c ->
                                (otherId != null && (
                                    c.id.equals(otherId, ignoreCase = true) ||
                                        c.email.equals(otherId, ignoreCase = true) ||
                                        c.username.equals(otherId, ignoreCase = true)
                                    )) ||
                                    (conv.name.isNotBlank() &&
                                        (c.displayName.equals(conv.name, ignoreCase = true) ||
                                            c.username.equals(conv.name.removePrefix("@"), ignoreCase = true)))
                            }
                        } else null

                        val itemDisplayName = if (conv.isGroup) {
                            conv.name
                        } else {
                            otherContact?.displayName?.takeIf { it.isNotBlank() }
                                ?: otherContact?.username?.takeIf { it.isNotBlank() }
                                ?: conv.name
                        }
                        val itemAvatarColor = (if (conv.isGroup) conv.avatarColor else (otherContact?.avatarColor ?: conv.avatarColor))
                            .takeIf { it != "#00A859" } ?: "#0066E6"
                        val itemAvatarUri = if (conv.isGroup) conv.avatarUri else (otherContact?.avatarUri ?: conv.avatarUri)
                        val isPeerOnline = (otherId != null && onlineUserIds.contains(otherId)) || (otherContact?.isOnline == true)
                        val isSelfConv = conv.id.startsWith("conv_self_") || conv.name.endsWith("(You)")
                        val peerCallIds = remember(conv.id, conv.participantIdsCsv, otherId, otherContact?.id, selfTokens) {
                            if (conv.isGroup || isSelfConv) emptySet()
                            else buildSet {
                                otherId?.trim()?.lowercase()?.takeIf { it.isNotBlank() && !selfTokens.contains(it) }?.let(::add)
                                otherContact?.id?.trim()?.lowercase()?.takeIf { it.isNotBlank() && !selfTokens.contains(it) }?.let(::add)
                                conv.participantIds().forEach { pid ->
                                    val clean = pid.trim().lowercase()
                                    if (clean.isNotBlank() && !selfTokens.contains(clean)) add(clean)
                                }
                            }
                        }
                        val latestCall = remember(callHistory, selfTokens, peerCallIds, nowMillis) {
                            if (peerCallIds.isEmpty()) null
                            else CallHistoryHelper.latestCallForPeer(callHistory, selfTokens, peerCallIds, nowMillis)
                        }
                        val showCallAsLatest = latestCall != null && (
                            conv.lastMessageText.isBlank() ||
                                latestCall.timestampMillis >= conv.lastMessageTimestamp
                            )
                        val rowTimestamp = if (showCallAsLatest && latestCall != null) {
                            latestCall.timestampMillis
                        } else {
                            conv.lastMessageTimestamp
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .combinedClickable(
                                    onClick = { onOpenConversation(conv.id) },
                                    onLongClick = { actionDialogTarget = conv }
                                )
                                .testTag("conversation_card_${conv.id}"),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(
                                1.dp,
                                if (conv.unreadCount > 0) VibeBlue.copy(alpha = 0.28f)
                                else if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                else Color(0xFFE6EFFC)
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (conv.unreadCount > 0 && !isDark) {
                                    Color(0xFFF0F6FF)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VibeAvatar(
                                    name = itemDisplayName,
                                    avatarColorHex = itemAvatarColor,
                                    avatarUri = itemAvatarUri,
                                    size = 52.dp,
                                    isOnline = isPeerOnline && !channelRoomIds.contains(conv.id),
                                    showOnlineIndicator = !conv.isGroup && !channelRoomIds.contains(conv.id),
                                    isGroup = conv.isGroup
                                )

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                text = itemDisplayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            val isSelf = conv.id.startsWith("conv_self_") || conv.name.endsWith("(You)")
                                            if (isSelf) {
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Icon(
                                                    imageVector = Icons.Default.BookmarkBorder,
                                                    contentDescription = "Note to self",
                                                    tint = VibeBlue,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                            if (conv.isPinned) {
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Icon(
                                                    imageVector = Icons.Default.PushPin,
                                                    contentDescription = "Pinned",
                                                    tint = VibeBlue,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            if (conv.isMuted) {
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Icon(
                                                    imageVector = Icons.Default.NotificationsOff,
                                                    contentDescription = "Muted",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        Text(
                                            text = DateUtils.formatRelativeTime(rowTimestamp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (conv.unreadCount > 0) VibeBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = if (conv.unreadCount > 0) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        val preview = if (conv.isGroup && conv.lastMessageSenderName.isNotBlank()) {
                                            "${conv.lastMessageSenderName.substringBefore(" ")}: ${conv.lastMessageText}"
                                        } else {
                                            conv.lastMessageText
                                        }
                                        if (showCallAsLatest && latestCall != null) {
                                            val callTint = if (latestCall.isErrorStyle) {
                                                MaterialTheme.colorScheme.error
                                            } else if (conv.unreadCount > 0) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                            val callIcon = when {
                                                latestCall.direction == CallDirection.INCOMING &&
                                                    latestCall.effectiveStatus == EffectiveCallStatus.MISSED -> Icons.Default.CallMissed
                                                latestCall.isVideo -> Icons.Default.Videocam
                                                latestCall.direction == CallDirection.OUTGOING -> Icons.Default.CallMade
                                                else -> Icons.Default.CallReceived
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("conversation_call_preview_${conv.id}"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = callIcon,
                                                    contentDescription = null,
                                                    tint = callTint,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = latestCall.chatListPreview,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = callTint,
                                                    fontWeight = if (latestCall.isErrorStyle || conv.unreadCount > 0) {
                                                        FontWeight.Medium
                                                    } else {
                                                        FontWeight.Normal
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = preview,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (conv.unreadCount > 0) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                fontWeight = if (conv.unreadCount > 0) FontWeight.Medium else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        if (conv.unreadCount > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(VibeBlue),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = if (conv.unreadCount > 99) "99" else conv.unreadCount.toString(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        } else if (!showCallAsLatest && preview.isNotBlank()) {
                                            val latestStatus = latestMessageStatuses[conv.id]
                                            val isLastOutgoing = latestStatus != null &&
                                                selfTokens.contains(latestStatus.senderId.trim().lowercase())
                                            if (isLastOutgoing && latestStatus != null && latestStatus.messageType != "DELETED") {
                                                when (latestStatus.deliveryStatus.uppercase()) {
                                                    "READ" -> Icon(
                                                        imageVector = Icons.Default.DoneAll,
                                                        contentDescription = "Read",
                                                        tint = VibeBlue,
                                                        modifier = Modifier.size(17.dp)
                                                    )
                                                    "DELIVERED" -> Icon(
                                                        imageVector = Icons.Default.DoneAll,
                                                        contentDescription = "Delivered",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(17.dp)
                                                    )
                                                    else -> Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = "Sent",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        // Royal Blue Floating New-Chat Button
        FloatingActionButton(
            onClick = onNewDirectChatClick,
            containerColor = VibeBlue,
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 18.dp)
                .testTag("new_chat_fab")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Chat,
                contentDescription = "Start new chat"
            )
        }
    }

    actionDialogTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { actionDialogTarget = null },
            title = { Text(target.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            onTogglePin(target.id)
                            actionDialogTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PushPin, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(if (target.isPinned) "Unpin Conversation" else "Pin to Top")
                    }
                    TextButton(
                        onClick = {
                            onToggleMute(target.id)
                            actionDialogTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            if (target.isMuted) Icons.Default.VolumeUp else Icons.Default.NotificationsOff,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(if (target.isMuted) "Unmute Notifications" else "Mute Notifications")
                    }
                    TextButton(
                        onClick = {
                            onDeleteConversation(target.id)
                            actionDialogTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Clear / Delete Chat", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionDialogTarget = null }) {
                    Text("Close")
                }
            }
        )
    }
}
