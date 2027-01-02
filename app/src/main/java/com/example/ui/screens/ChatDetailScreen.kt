package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import com.example.util.FileUtils
import com.example.data.remote.SupabaseChatMediaService
import com.example.ui.viewmodel.FailedMediaSend
import com.example.ui.viewmodel.UploadingMediaItem
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import com.example.data.remote.CallRowDto
import com.example.util.CallDirection
import com.example.util.CallEntryPresentation
import com.example.util.CallHistoryHelper
import com.example.util.ChatTimelineItem
import com.example.util.EffectiveCallStatus
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import android.widget.Toast
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import com.example.ui.viewmodel.AddWordState
import com.example.ui.viewmodel.RewriteState
import com.example.ui.viewmodel.SmartRepliesState
import com.example.ui.viewmodel.SpellCheckState
import com.example.ui.viewmodel.TranslateState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.UserProfileEntity
import com.example.ui.components.VibeAvatar
import com.example.ui.components.VibeChatThreadBackground
import com.example.ui.components.VoiceNotePreviewPanel
import com.example.ui.components.VoiceRecordingPanel
import com.example.ui.components.VoiceWaveformPlayer
import com.example.ui.components.ChatMediaImage
import com.example.ui.components.ChatMediaFileCard
import com.example.ui.components.parseHexColor
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeNavy
import com.example.util.DateUtils
import com.example.util.VoiceRecorderHelper
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatDetailScreen(
    conversation: ConversationEntity?,
    messages: List<MessageEntity>,
    currentUserId: String,
    currentEmail: String = "",
    currentCanonicalId: String = "",
    otherContact: UserProfileEntity? = null,
    replyingToMessage: MessageEntity?,
    spellCheckState: SpellCheckState = SpellCheckState.Idle,
    smartRepliesState: SmartRepliesState = SmartRepliesState.Idle,
    rewriteState: RewriteState = RewriteState.Idle,
    translateState: TranslateState = TranslateState.Idle,
    addWordState: AddWordState = AddWordState.Idle,
    isContactBlocked: Boolean = false,
    isPeerOnline: Boolean = false,
    isPeerTyping: Boolean = false,
    editedMessageIds: Set<String> = emptySet(),
    uploadingMediaItems: List<UploadingMediaItem> = emptyList(),
    failedMediaSends: List<FailedMediaSend> = emptyList(),
    calls: List<CallRowDto> = emptyList(),
    resolvedPeerId: String? = null,
    hasMoreOlder: Boolean = false,
    isLoadingOlder: Boolean = false,
    onLoadOlderMessages: () -> Unit = {},
    onToggleBlockContact: () -> Unit = {},
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onSendText: (String, String, String?) -> Unit,
    onSendMedia: (localFilePath: String, mimeType: String, displayName: String, caption: String, messageType: String) -> Unit = { _, _, _, _, _ -> },
    onRetryMediaUpload: (String) -> Unit = {},
    onDismissFailedMediaUpload: (String) -> Unit = {},
    onSendVoice: (String?, Int, String) -> Unit,
    onSelectReply: (MessageEntity?) -> Unit,
    onToggleReaction: (String, String) -> Unit,
    onToggleStar: (String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDeleteForMe: (String) -> Unit = onDeleteMessage,
    onDeleteForEveryone: (String) -> Unit = {},
    onEditMessage: (String, String) -> Unit = { _, _ -> },
    onClearChat: () -> Unit = {},
    onTypingChanged: (Boolean) -> Unit = {},
    onMessageInputChanged: (String) -> Unit = {},
    onAddWordToDictionary: (String) -> Unit = {},
    onRewriteText: (String, String, (String) -> Unit) -> Unit = { _, _, _ -> },
    onTranslateMessage: (MessageEntity, String) -> Unit = { _, _ -> },
    onClearTranslation: () -> Unit = {},
    onDismissSmartReplies: () -> Unit = {},
    onDismissSpellCheck: () -> Unit = {},
    onStartVoiceCall: () -> Unit = {},
    onStartVideoCall: () -> Unit = {},
    activeGroupCall: CallRowDto? = null,
    onJoinGroupCall: (CallRowDto) -> Unit = {},
    isAnnouncementRoom: Boolean = false,
    canPostInRoom: Boolean = true,
    isChannelRoom: Boolean = false,
    isChannelAdmin: Boolean = false,
    canCallInRoom: Boolean = true,
    onUnfollowChannel: (() -> Unit)? = null
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val voiceRecorderHelper = remember { VoiceRecorderHelper(context) }
    val listState = rememberLazyListState()

    var messageInput by rememberSaveable { mutableStateOf("") }
    var showEmojiStrip by rememberSaveable { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showRewriteMenu by remember { mutableStateOf(false) }
    var showLanguagePickerDialog by remember { mutableStateOf(false) }
    var messageForTranslation by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedMessageForActions by remember { mutableStateOf<MessageEntity?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showBlockConfirmDialog by remember { mutableStateOf(false) }
    var showUnblockConfirmDialog by remember { mutableStateOf(false) }
    var showClearChatConfirmDialog by remember { mutableStateOf(false) }
    var messageBeingEdited by remember { mutableStateOf<MessageEntity?>(null) }

    val spellCheckVisualTransformation = remember(spellCheckState, messageInput) {
        if (spellCheckState is SpellCheckState.Suggestions && spellCheckState.corrections.isNotEmpty()) {
            VisualTransformation { text ->
                val annotated = buildAnnotatedString {
                    append(text.text)
                    for (correction in spellCheckState.corrections) {
                        val original = correction.original.trim()
                        if (original.isEmpty()) continue
                        val regex = "\\b${Regex.escape(original)}\\b".toRegex(RegexOption.IGNORE_CASE)
                        regex.findAll(text.text).forEach { match ->
                            addStyle(
                                style = SpanStyle(
                                    textDecoration = TextDecoration.Underline,
                                    color = Color(0xFFE53935)
                                ),
                                start = match.range.first,
                                end = match.range.last + 1
                            )
                        }
                    }
                }
                TransformedText(annotated, OffsetMapping.Identity)
            }
        } else {
            VisualTransformation.None
        }
    }

    // Voice Recording state (shared globally across all accounts, 1-to-1, and group chats)
    var isRecordingVoice by remember { mutableStateOf(false) }
    var isRecordingLocked by remember { mutableStateOf(false) }
    var pendingVoicePreview by remember { mutableStateOf<VoiceRecorderHelper.VoiceRecordingResult?>(null) }
    val recordingSeconds by voiceRecorderHelper.elapsedSeconds.collectAsState()
    val liveWaveformBars by voiceRecorderHelper.liveWaveformBars.collectAsState()
    val recordingError by voiceRecorderHelper.recordingError.collectAsState()

    val stopRecordingToPreview: () -> Unit = {
        val recordedSecondsSnapshot = recordingSeconds
        val result = voiceRecorderHelper.stopRecording()
        isRecordingVoice = false
        isRecordingLocked = false
        if (result.filePath != null) {
            pendingVoicePreview = result.copy(
                durationSec = result.durationSec.coerceAtLeast(recordedSecondsSnapshot.coerceAtLeast(1))
            )
        } else {
            Toast.makeText(context, "Voice note recording failed. Please try again.", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isRecordingVoice) {
                voiceRecorderHelper.cancelRecording()
            }
            pendingVoicePreview?.filePath?.let { voiceRecorderHelper.discardRecordedFile(it) }
        }
    }

    LaunchedEffect(isContactBlocked) {
        if (isContactBlocked) {
            if (isRecordingVoice) {
                voiceRecorderHelper.cancelRecording()
                isRecordingVoice = false
                isRecordingLocked = false
            }
            pendingVoicePreview?.filePath?.let { voiceRecorderHelper.discardRecordedFile(it) }
            pendingVoicePreview = null
        }
    }

    LaunchedEffect(recordingError) {
        val err = recordingError
        if (!err.isNullOrBlank()) {
            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingVoicePreview?.filePath?.let { voiceRecorderHelper.discardRecordedFile(it) }
            pendingVoicePreview = null
            val started = voiceRecorderHelper.startRecording()
            isRecordingVoice = started
            isRecordingLocked = false
            if (!started) {
                Toast.makeText(context, "Could not start microphone recording.", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, "Microphone permission is required to record voice notes.", Toast.LENGTH_SHORT).show()
        }
    }

    val voiceCallPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartVoiceCall()
        } else {
            Toast.makeText(context, "Microphone permission is required for voice calls.", Toast.LENGTH_SHORT).show()
        }
    }

    val videoCallPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true
        val camOk = results[Manifest.permission.CAMERA] == true
        if (micOk && camOk) {
            onStartVideoCall()
        } else {
            Toast.makeText(context, "Camera and microphone permissions are required for video calls.", Toast.LENGTH_SHORT).show()
        }
    }

    val coroutineScope = rememberCoroutineScope()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val captionSnapshot = messageInput
            coroutineScope.launch {
                val savedRes = FileUtils.savePickedFileLocally(context, uri)
                savedRes.onSuccess { metadata ->
                    onSendMedia(
                        metadata.localFilePath,
                        metadata.mimeType,
                        metadata.displayName,
                        captionSnapshot,
                        "IMAGE"
                    )
                    messageInput = ""
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        err.localizedMessage ?: "Could not read selected photo",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val savedRes = FileUtils.savePickedFileLocally(context, uri)
                savedRes.onSuccess { metadata ->
                    onSendMedia(
                        metadata.localFilePath,
                        metadata.mimeType,
                        metadata.displayName,
                        metadata.displayName,
                        "FILE"
                    )
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        err.localizedMessage ?: "Could not read selected file",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }



    val isSelfChat = conversation?.id?.startsWith("conv_self_") == true ||
        conversation?.name?.endsWith("(You)") == true ||
        conversation?.name?.contains("(Message yourself)") == true

    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(calls) {
        while (true) {
            val currentNow = System.currentTimeMillis()
            nowMillis = currentNow
            val nextDelay = CallHistoryHelper.nextRingingExpiryDelayMillis(calls, currentNow) ?: break
            delay(nextDelay)
        }
    }

    val selfCallIds = remember(currentUserId, currentEmail, currentCanonicalId) {
        setOf(currentUserId, currentEmail, currentCanonicalId)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
    }
    val peerCallIds = remember(conversation, otherContact, resolvedPeerId, selfCallIds) {
        buildSet {
            resolvedPeerId?.trim()?.lowercase()?.takeIf { it.isNotBlank() && !selfCallIds.contains(it) }?.let(::add)
            otherContact?.id?.trim()?.lowercase()?.takeIf { it.isNotBlank() && !selfCallIds.contains(it) }?.let(::add)
            conversation?.participantIds()?.forEach { pid ->
                val clean = pid.trim().lowercase()
                if (clean.isNotBlank() && !selfCallIds.contains(clean)) add(clean)
            }
        }
    }
    val timelineItems = remember(messages, calls, selfCallIds, peerCallIds, conversation?.id, conversation?.isGroup, isSelfChat, isChannelRoom, nowMillis) {
        CallHistoryHelper.buildChatTimeline(
            messages = messages,
            calls = if (isChannelRoom) emptyList() else calls,
            selfIds = selfCallIds,
            peerIds = peerCallIds,
            isGroup = conversation?.isGroup == true,
            isSelfChat = isSelfChat,
            nowMillis = nowMillis,
            roomId = conversation?.id
        )
    }

    var didInitialScroll by remember(conversation?.id) { mutableStateOf(false) }
    var previousFirstKey by remember(conversation?.id) { mutableStateOf<String?>(null) }
    var previousLastKey by remember(conversation?.id) { mutableStateOf<String?>(null) }
    var previousCount by remember(conversation?.id) { mutableIntStateOf(0) }

    val headerOffset = (if (isSelfChat) 1 else 0) + (if (hasMoreOlder || isLoadingOlder) 1 else 0)

    LaunchedEffect(timelineItems, conversation?.id) {
        if (timelineItems.isEmpty()) {
            previousFirstKey = null
            previousLastKey = null
            previousCount = 0
            return@LaunchedEffect
        }
        val firstKey = timelineItems.first().key
        val lastKey = timelineItems.last().key
        val countDiff = timelineItems.size - previousCount
        when {
            !didInitialScroll -> {
                listState.scrollToItem(headerOffset + timelineItems.lastIndex)
                didInitialScroll = true
            }
            previousLastKey != lastKey -> {
                listState.animateScrollToItem(headerOffset + timelineItems.lastIndex)
            }
            previousFirstKey != firstKey && countDiff > 0 -> {
                val anchorIndex = (listState.firstVisibleItemIndex + countDiff)
                    .coerceIn(0, headerOffset + timelineItems.lastIndex)
                listState.scrollToItem(anchorIndex, listState.firstVisibleItemScrollOffset)
            }
        }
        previousFirstKey = firstKey
        previousLastKey = lastKey
        previousCount = timelineItems.size
    }

    LaunchedEffect(listState, hasMoreOlder, isLoadingOlder, didInitialScroll, conversation?.id) {
        if (!hasMoreOlder || isLoadingOlder || !didInitialScroll) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }.collect { firstVisible ->
            if (firstVisible <= 2 && timelineItems.isNotEmpty()) {
                onLoadOlderMessages()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onTypingChanged(false)
            voiceRecorderHelper.release()
        }
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val headerIconTint = if (isDark) MaterialTheme.colorScheme.onSurface else VibeNavy

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) MaterialTheme.colorScheme.background else Color(0xFFF3F8FF))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Conversation Header
        Surface(
            tonalElevation = 0.dp,
            shadowElevation = 2.dp,
            color = if (isDark) MaterialTheme.colorScheme.surface else Color.White
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to chats",
                        tint = headerIconTint
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("chat_info_button")
                        .clickable(enabled = !isChannelRoom, onClick = onOpenInfo)
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val displayName = if (isSelfChat) {
                        conversation?.name ?: "You (Message yourself)"
                    } else if (isChannelRoom) {
                        conversation?.name ?: "Channel"
                    } else if (conversation?.isGroup == true) {
                        conversation.name
                    } else {
                        otherContact?.displayName ?: conversation?.name ?: "Conversation"
                    }
                    val displayAvatarColor = if (isSelfChat) {
                        conversation?.avatarColor ?: "#0066E6"
                    } else if (isChannelRoom) {
                        "#0EA5E9"
                    } else if (conversation?.isGroup == true) {
                        conversation.avatarColor
                    } else {
                        (otherContact?.avatarColor ?: conversation?.avatarColor ?: "#0066E6")
                            .let { if (it == "#00A859") "#0066E6" else it }
                    }
                    val displayAvatarUri = if (isSelfChat) {
                        conversation?.avatarUri
                    } else if (conversation?.isGroup == true || isChannelRoom) {
                        conversation?.avatarUri
                    } else {
                        otherContact?.avatarUri ?: conversation?.avatarUri
                    }

                    VibeAvatar(
                        name = displayName,
                        avatarColorHex = displayAvatarColor,
                        avatarUri = displayAvatarUri,
                        size = 40.dp,
                        isOnline = if (isSelfChat) true else (isPeerOnline && !isChannelRoom),
                        showOnlineIndicator = conversation?.isGroup == false && !isSelfChat && !isChannelRoom,
                        isGroup = conversation?.isGroup == true && !isChannelRoom
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isSelfChat) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        val subtitle = if (isSelfChat) {
                            "Message yourself • Notes, links & reminders"
                        } else if (isChannelRoom) {
                            if (isChannelAdmin) "Channel • Admin" else "Channel • Read-only"
                        } else if (conversation?.isGroup == true) {
                            "${conversation.participantIds().size} members • Tap for group info"
                        } else if (isContactBlocked) {
                            "Blocked"
                        } else if (isPeerTyping) {
                            "typing…"
                        } else if (isPeerOnline) {
                            "Online"
                        } else {
                            otherContact?.statusText?.takeIf { it.isNotBlank() && !it.equals("Online", ignoreCase = true) } ?: "Offline"
                        }
                        val subtitleColor = when {
                            isContactBlocked -> MaterialTheme.colorScheme.error
                            isPeerTyping || isPeerOnline || isSelfChat -> VibeBlue
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isPeerTyping) FontWeight.SemiBold else FontWeight.Normal,
                            color = subtitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isSelfChat && canPostInRoom && canCallInRoom && !isChannelRoom) {
                    IconButton(
                        onClick = {
                            if (isContactBlocked) {
                                showUnblockConfirmDialog = true
                            } else {
                                val hasMic = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMic) {
                                    onStartVoiceCall()
                                } else {
                                    voiceCallPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                        modifier = Modifier.testTag("start_voice_call_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Voice Call",
                            tint = if (isContactBlocked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else headerIconTint
                        )
                    }
                    IconButton(
                        onClick = {
                            if (isContactBlocked) {
                                showUnblockConfirmDialog = true
                            } else {
                                val hasMic = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                val hasCam = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMic && hasCam) {
                                    onStartVideoCall()
                                } else {
                                    videoCallPermissionLauncher.launch(
                                        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                                    )
                                }
                            }
                        },
                        modifier = Modifier.testTag("start_video_call_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = "Video Call",
                            tint = if (isContactBlocked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else headerIconTint
                        )
                    }
                }

                // Overflow Menu with Block / Unblock
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.testTag("chat_more_options_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = headerIconTint
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        if (!isChannelRoom) {
                            DropdownMenuItem(
                                text = { Text(if (conversation?.isGroup == true) "Group info" else "View contact") },
                                leadingIcon = {
                                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenInfo()
                                }
                            )
                        } else if (!isChannelAdmin && onUnfollowChannel != null) {
                            DropdownMenuItem(
                                text = { Text("Unfollow channel") },
                                leadingIcon = {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onUnfollowChannel()
                                },
                                modifier = Modifier.testTag("menu_unfollow_channel")
                            )
                        }

                        DropdownMenuItem(
                            text = { Text("Clear chat") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                showClearChatConfirmDialog = true
                            },
                            modifier = Modifier.testTag("menu_clear_chat")
                        )

                        if (conversation?.isGroup != true && !isSelfChat && !isChannelRoom) {
                            HorizontalDivider()
                            if (isContactBlocked) {
                                DropdownMenuItem(
                                    text = { Text("Unblock") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.LockOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showUnblockConfirmDialog = true
                                    },
                                    modifier = Modifier.testTag("menu_unblock_contact")
                                )
                            } else {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Block",
                                            color = MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Block,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showBlockConfirmDialog = true
                                    },
                                    modifier = Modifier.testTag("menu_block_contact")
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), thickness = 1.dp)

        if (conversation?.isGroup == true && activeGroupCall != null && canPostInRoom && canCallInRoom && !isChannelRoom) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_group_call_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (activeGroupCall.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = if (activeGroupCall.isVideo) "Group video call ongoing" else "Group voice call ongoing",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Tap Join to enter the call",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                    Button(
                        onClick = { onJoinGroupCall(activeGroupCall) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("join_active_group_call_button")
                    ) {
                        Text("Join")
                    }
                }
            }
        }

        // Messages List with subtle VibeChat mint/sky wave backdrop
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            VibeChatThreadBackground(isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            if (hasMoreOlder || isLoadingOlder) {
                item(key = "load_older_messages_header") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .testTag("older_messages_loader"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isLoadingOlder) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "Scroll up for older messages",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (isSelfChat) {
                item(key = "self_chat_info_card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Message yourself",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Send notes, links, photos or voice memos to yourself. These messages are private and accessible across all devices you sign in with.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            itemsIndexed(timelineItems, key = { _, item -> item.key }) { index, item ->
                val prevItem = timelineItems.getOrNull(index - 1)
                val currHeader = DateUtils.formatDateHeader(item.timestampMillis)
                val prevHeader = prevItem?.let { DateUtils.formatDateHeader(it.timestampMillis) }

                if (currHeader != prevHeader) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f) else Color(0xFFDCEBFF)
                        ) {
                            Text(
                                text = currHeader,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else VibeNavy,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                when (item) {
                    is ChatTimelineItem.Message -> {
                        val msg = item.message
                        val isOutgoing = msg.senderId == currentUserId ||
                            (currentEmail.isNotBlank() && msg.senderId.equals(currentEmail, ignoreCase = true)) ||
                            (currentCanonicalId.isNotBlank() && msg.senderId.equals(currentCanonicalId, ignoreCase = true))
                        MessageBubbleItem(
                            message = msg,
                            isGroup = conversation?.isGroup == true || isChannelRoom,
                            senderNameOverride = if (isChannelRoom) (conversation?.name ?: "Channel") else null,
                            isOutgoing = isOutgoing,
                            isEdited = editedMessageIds.contains(msg.id),
                            voiceRecorderHelper = voiceRecorderHelper,
                            translateState = translateState,
                            onLongPress = { selectedMessageForActions = msg },
                            onQuickReaction = { emoji -> onToggleReaction(msg.id, emoji) }
                        )
                    }
                    is ChatTimelineItem.Call -> {
                        CallHistoryBubbleItem(
                            presentation = item.presentation,
                            isDark = isDark,
                            onClick = {
                                if (item.presentation.isGroupCall && item.presentation.canJoinGroupCall) {
                                    val matchingCall = calls.firstOrNull { it.id == item.presentation.callId }
                                    if (matchingCall != null) {
                                        onJoinGroupCall(matchingCall)
                                        return@CallHistoryBubbleItem
                                    }
                                }
                                if (item.presentation.isVideo) onStartVideoCall() else onStartVoiceCall()
                            }
                        )
                    }
                }
            }

            if (isPeerTyping && !isContactBlocked && !isSelfChat) {
                item(key = "peer_typing_indicator") {
                    TypingIndicatorBubble(isDark = isDark)
                }
            }

            if (isContactBlocked) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            onClick = { showUnblockConfirmDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "You blocked this contact. Tap to unblock.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), thickness = 1.dp)

        // Quick Emoji Picker Strip
        AnimatedVisibility(visible = !isContactBlocked && showEmojiStrip) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("🔥", "✨", "❤️", "😂", "🚀", "🙌", "🎉", "🎧", "💯").forEach { emoji ->
                        Text(
                            text = emoji,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { messageInput += emoji }
                                .padding(6.dp)
                        )
                    }
                }
            }
        }

        // Reply Preview Banner
        AnimatedVisibility(visible = !isContactBlocked && replyingToMessage != null) {
            replyingToMessage?.let { replyMsg ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Replying to ${replyMsg.senderName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = replyMsg.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onSelectReply(null) }) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel reply")
                        }
                    }
                }
            }
        }

        // Bottom Message / Voice Note Composer
        Surface(
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
            color = if (isDark) MaterialTheme.colorScheme.surface else Color.White
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Suggested Reply Pills above composer
                if (smartRepliesState is SmartRepliesState.Success && smartRepliesState.replies.isNotEmpty()) {
                    Surface(
                        color = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f) else Color(0xFFF4F8FF),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = VibeBlue,
                                modifier = Modifier
                                    .padding(start = 4.dp, end = 6.dp)
                                    .size(18.dp)
                            )
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                items(smartRepliesState.replies.take(3)) { reply ->
                                    SuggestionChip(
                                        onClick = {
                                            messageInput = reply
                                            onMessageInputChanged(reply)
                                        },
                                        label = {
                                            Text(
                                                text = reply,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                        },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.4f) else Color(0xFFCDE0FB)
                                        ),
                                        colors = SuggestionChipDefaults.suggestionChipColors(
                                            containerColor = if (isDark) MaterialTheme.colorScheme.surface else Color.White,
                                            labelColor = if (isDark) MaterialTheme.colorScheme.onSurface else VibeNavy
                                        )
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showEmojiStrip = !showEmojiStrip }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.EmojiEmotions,
                                    contentDescription = "Quick emoji",
                                    tint = VibeBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = onDismissSmartReplies
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss smart replies",
                                    tint = VibeBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        color = if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.25f) else Color(0xFFE6EFFC),
                        thickness = 1.dp
                    )
                }

                // Feature A: Spell Check suggestions card
                if (spellCheckState is SpellCheckState.Suggestions && spellCheckState.corrections.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Spellcheck,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Spelling Suggestions",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (spellCheckState.correctedText.isNotBlank() && spellCheckState.correctedText != messageInput) {
                                        Button(
                                            onClick = {
                                                messageInput = spellCheckState.correctedText
                                                onMessageInputChanged(messageInput)
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.testTag("auto_correct_all_button")
                                        ) {
                                            Text(
                                                "Auto-Correct All",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    IconButton(
                                        onClick = onDismissSpellCheck,
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Dismiss",
                                            modifier = Modifier.size(14.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                items(spellCheckState.corrections) { correction ->
                                    SuggestionChip(
                                        onClick = {
                                            // Tap to apply fix
                                            val updated = messageInput.replace(
                                                "\\b${Regex.escape(correction.original)}\\b".toRegex(RegexOption.IGNORE_CASE),
                                                correction.suggestion
                                            )
                                            messageInput = updated
                                            onMessageInputChanged(updated)
                                        },
                                        label = {
                                            Text("${correction.original} → ${correction.suggestion}")
                                        },
                                        icon = {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    )

                                    AssistChip(
                                        onClick = { onAddWordToDictionary(correction.original) },
                                        label = { Text("Add \"${correction.original}\" to dict") }
                                    )
                                }
                            }
                        }
                    }
                } else if (spellCheckState is SpellCheckState.Checking) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(10.dp),
                            strokeWidth = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Checking spelling…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uploadingMediaItems.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        uploadingMediaItems.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Uploading ${if (item.messageType == "IMAGE") "photo" else item.displayName}…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                if (failedMediaSends.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        failedMediaSends.forEach { failed ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("failed_media_upload_card")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (failed.messageType == "IMAGE") "Photo failed to send" else "${failed.displayName} failed to send",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = failed.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = { onRetryMediaUpload(failed.id) },
                                        modifier = Modifier.testTag("retry_media_upload_button")
                                    ) {
                                        Text(
                                            text = "Retry",
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDismissFailedMediaUpload(failed.id) },
                                        modifier = Modifier.testTag("dismiss_media_upload_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Dismiss failed upload",
                                            tint = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isContactBlocked) {
                    Surface(
                        onClick = { showUnblockConfirmDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("blocked_chat_footer_bar"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "You blocked this contact. Tap to unblock.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (!canPostInRoom || (isAnnouncementRoom && !canPostInRoom)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("announcement_readonly_footer"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isChannelRoom) {
                                    "Only the channel admin can post in this channel."
                                } else {
                                    "Only admins can post or start calls in Announcements."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 0.dp)
                    ) {
                        // Top row: Wide rounded input box + circular blue Send/Mic button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = messageInput,
                                onValueChange = {
                                    messageInput = it
                                    onTypingChanged(it.isNotBlank())
                                    onMessageInputChanged(it)
                                },
                                placeholder = {
                                    Text(
                                        text = "Type a message…",
                                        color = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF6B81A1),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                maxLines = 4,
                                shape = RoundedCornerShape(26.dp),
                                visualTransformation = spellCheckVisualTransformation,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f) else Color(0xFFF1F6FE),
                                    unfocusedContainerColor = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f) else Color(0xFFF1F6FE),
                                    focusedBorderColor = VibeBlue,
                                    unfocusedBorderColor = if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.4f) else Color(0xFFD7E5FA),
                                    cursorColor = VibeBlue
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("chat_message_input")
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            if (messageInput.isNotBlank()) {
                                IconButton(
                                    onClick = {
                                        onSendText(messageInput, "TEXT", null)
                                        messageInput = ""
                                        onTypingChanged(false)
                                        onMessageInputChanged("")
                                        onDismissSpellCheck()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(VibeBlue)
                                        .testTag("send_message_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send message",
                                        tint = Color.White
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        if (isRecordingVoice) {
                                            stopRecordingToPreview()
                                            return@IconButton
                                        }
                                        val hasMicPerm = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasMicPerm) {
                                            pendingVoicePreview?.filePath?.let { voiceRecorderHelper.discardRecordedFile(it) }
                                            pendingVoicePreview = null
                                            val started = voiceRecorderHelper.startRecording()
                                            isRecordingVoice = started
                                            isRecordingLocked = false
                                            if (!started) {
                                                Toast.makeText(context, "Could not start microphone recording.", Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(VibeBlue)
                                        .testTag("record_voice_button")
                                ) {
                                    Icon(
                                        imageVector = if (isRecordingVoice) Icons.Default.Stop else Icons.Default.Mic,
                                        contentDescription = if (isRecordingVoice) "Stop recording and preview" else "Record voice note",
                                        tint = Color.White
                                    )
                                }
                            }
                        }

                        // Bottom icon strip: ALL composer icons visible and tinted royal BLUE
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier.testTag("attach_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = "Attach file",
                                    tint = VibeBlue
                                )
                            }

                            IconButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("attach_photo_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddPhotoAlternate,
                                    contentDescription = "Attach photo from gallery",
                                    tint = VibeBlue
                                )
                            }

                            IconButton(
                                onClick = { showEmojiStrip = !showEmojiStrip },
                                modifier = Modifier.testTag("emoji_toggle_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.EmojiEmotions,
                                    contentDescription = "Toggle emojis",
                                    tint = VibeBlue
                                )
                            }

                            Box {
                                IconButton(
                                    onClick = { showRewriteMenu = true },
                                    modifier = Modifier.testTag("ai_rewrite_button")
                                ) {
                                    if (rewriteState is RewriteState.Loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = VibeBlue
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = "AI assistant tone rewrite",
                                            tint = VibeBlue
                                        )
                                    }
                                }

                                DropdownMenu(
                                    expanded = showRewriteMenu,
                                    onDismissRequest = { showRewriteMenu = false }
                                ) {
                                    val tones = listOf(
                                        Triple("casual", "Casual", "Relaxed & conversational"),
                                        Triple("formal", "Formal", "Polite & professional"),
                                        Triple("friendly", "Friendly", "Warm & supportive"),
                                        Triple("shorter", "Shorter", "Concise & punchy"),
                                        Triple("funny", "Funny", "Witty & humorous")
                                    )
                                    tones.forEach { (toneKey, toneLabel, toneDesc) ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(toneLabel, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                                    Text(toneDesc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            },
                                            onClick = {
                                                showRewriteMenu = false
                                                onRewriteText(messageInput, toneKey) { rewritten ->
                                                    messageInput = rewritten
                                                    onMessageInputChanged(rewritten)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Redesigned live recording panel OR post-recording preview directly below composer
                        val activePreview = pendingVoicePreview
                        if (isRecordingVoice) {
                            VoiceRecordingPanel(
                                durationSec = recordingSeconds,
                                waveformBars = liveWaveformBars,
                                isLocked = isRecordingLocked,
                                onCancel = {
                                    voiceRecorderHelper.cancelRecording()
                                    isRecordingVoice = false
                                    isRecordingLocked = false
                                },
                                onToggleLock = {
                                    isRecordingLocked = !isRecordingLocked
                                },
                                onStopAndPreview = stopRecordingToPreview
                            )
                        } else if (activePreview != null && activePreview.filePath != null) {
                            VoiceNotePreviewPanel(
                                filePath = activePreview.filePath,
                                durationSec = activePreview.durationSec,
                                waveformCsv = activePreview.waveformCsv,
                                voiceRecorderHelper = voiceRecorderHelper,
                                onDelete = {
                                    voiceRecorderHelper.discardRecordedFile(activePreview.filePath)
                                    pendingVoicePreview = null
                                },
                                onSend = {
                                    if (voiceRecorderHelper.activePlaybackUri.value == activePreview.filePath) {
                                        voiceRecorderHelper.stopPlayback()
                                    }
                                    pendingVoicePreview = null
                                    onSendVoice(
                                        activePreview.filePath,
                                        activePreview.durationSec,
                                        activePreview.waveformCsv
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Message Action & Reaction Dialog
    selectedMessageForActions?.let { targetMsg ->
        val isTargetOutgoing = targetMsg.senderId == currentUserId ||
            (currentEmail.isNotBlank() && targetMsg.senderId.equals(currentEmail, ignoreCase = true)) ||
            (currentCanonicalId.isNotBlank() && targetMsg.senderId.equals(currentCanonicalId, ignoreCase = true))
        val isTargetDeleted = targetMsg.messageType == "DELETED"

        AlertDialog(
            onDismissRequest = { selectedMessageForActions = null },
            title = { Text("Message Options") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!isTargetDeleted) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf("❤️", "😂", "🔥", "👍", "🎉", "😮").forEach { emoji ->
                                Surface(
                                    onClick = {
                                        onToggleReaction(targetMsg.id, emoji)
                                        selectedMessageForActions = null
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = emoji,
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }

                        if (isTargetOutgoing && targetMsg.messageType == "TEXT") {
                            TextButton(
                                onClick = {
                                    messageBeingEdited = targetMsg
                                    selectedMessageForActions = null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_message_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Edit Message", color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        TextButton(
                            onClick = {
                                messageForTranslation = targetMsg
                                showLanguagePickerDialog = true
                                selectedMessageForActions = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("translate_message_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Translate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Translate with AI", color = MaterialTheme.colorScheme.primary)
                        }

                        TextButton(
                            onClick = {
                                onSelectReply(targetMsg)
                                selectedMessageForActions = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Reply to Message")
                        }

                        TextButton(
                            onClick = {
                                onToggleStar(targetMsg.id)
                                selectedMessageForActions = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                if (targetMsg.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (targetMsg.isStarred) "Remove Star" else "Star Message")
                        }
                    }

                    TextButton(
                        onClick = {
                            onDeleteForMe(targetMsg.id)
                            selectedMessageForActions = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_for_me_button")
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete for me", color = MaterialTheme.colorScheme.error)
                    }

                    if (isTargetOutgoing && !isTargetDeleted) {
                        TextButton(
                            onClick = {
                                onDeleteForEveryone(targetMsg.id)
                                selectedMessageForActions = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("delete_for_everyone_button")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete for everyone", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMessageForActions = null }) {
                    Text("Close")
                }
            }
        )
    }

    // Edit Message Dialog
    messageBeingEdited?.let { editing ->
        var editedText by remember(editing.id) { mutableStateOf(editing.content) }
        AlertDialog(
            onDismissRequest = { messageBeingEdited = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Edit Message") },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    placeholder = { Text("Enter updated message") },
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_message_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = editedText.trim()
                        if (cleaned.isNotBlank() && cleaned != editing.content) {
                            onEditMessage(editing.id, cleaned)
                        }
                        messageBeingEdited = null
                    },
                    enabled = editedText.trim().isNotBlank(),
                    modifier = Modifier.testTag("confirm_edit_message_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { messageBeingEdited = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Clear Chat Confirmation Dialog
    if (showClearChatConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearChatConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Clear chat?") },
            text = {
                Text("This clears all visible messages in this chat for you. Chats with no visible messages are hidden from your list.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearChatConfirmDialog = false
                        onClearChat()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_clear_chat_button")
                ) {
                    Text("Clear Chat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearChatConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Language Picker Dialog for AI Translate
    if (showLanguagePickerDialog && messageForTranslation != null) {
        val targetMsg = messageForTranslation
        var customLang by remember { mutableStateOf("") }
        val popularLanguages = listOf(
            "French", "Spanish", "German", "Italian", "Portuguese",
            "Japanese", "Chinese", "Korean", "Arabic", "Hindi", "Russian"
        )

        AlertDialog(
            onDismissRequest = {
                showLanguagePickerDialog = false
                messageForTranslation = null
            },
            icon = {
                Icon(
                    imageVector = Icons.Default.Translate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Translate Message",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Choose target language for AI translation:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "\"${targetMsg?.content?.take(70) ?: ""}${if ((targetMsg?.content?.length ?: 0) > 70) "…" else ""}\"",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "Quick Select:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(popularLanguages) { lang ->
                            SuggestionChip(
                                onClick = {
                                    targetMsg?.let { onTranslateMessage(it, lang) }
                                    showLanguagePickerDialog = false
                                    messageForTranslation = null
                                },
                                label = { Text(lang) },
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = if (lang == "French") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.testTag("lang_chip_$lang")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = customLang,
                        onValueChange = { customLang = it },
                        label = { Text("Other language") },
                        placeholder = { Text("e.g. Dutch, Turkish, Swedish") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_lang_input")
                    )
                }
            },
            confirmButton = {
                if (customLang.isNotBlank()) {
                    TextButton(
                        onClick = {
                            targetMsg?.let { onTranslateMessage(it, customLang.trim()) }
                            showLanguagePickerDialog = false
                            messageForTranslation = null
                        },
                        modifier = Modifier.testTag("confirm_translate_button")
                    ) {
                        Text("Translate", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showLanguagePickerDialog = false
                        messageForTranslation = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // AI Translation Result Dialog
    if (translateState is TranslateState.Success) {
        AlertDialog(
            onDismissRequest = onClearTranslation,
            icon = {
                Icon(
                    imageVector = Icons.Default.Translate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "AI Translation (${translateState.targetLang})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Original:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = translateState.originalText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Translated:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = translateState.translatedText,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(translateState.translatedText))
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy")
                    }
                    TextButton(
                        onClick = {
                            messageInput = translateState.translatedText
                            onMessageInputChanged(translateState.translatedText)
                            onClearTranslation()
                        }
                    ) {
                        Text("Insert in Draft")
                    }
                    TextButton(onClick = onClearTranslation) {
                        Text("Done")
                    }
                }
            }
        )
    }


    if (showBlockConfirmDialog) {
        val contactName = conversation?.name ?: "this contact"
        AlertDialog(
            onDismissRequest = { showBlockConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.Block,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Block $contactName?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Blocked contacts will no longer be able to call you or send you messages.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBlockConfirmDialog = false
                        onToggleBlockContact()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_block_button")
                ) {
                    Text("Block", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBlockConfirmDialog = false },
                    modifier = Modifier.testTag("cancel_block_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showUnblockConfirmDialog) {
        val contactName = conversation?.name ?: "this contact"
        AlertDialog(
            onDismissRequest = { showUnblockConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.LockOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Unblock $contactName?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Unblock $contactName to send a message or make calls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnblockConfirmDialog = false
                        onToggleBlockContact()
                    },
                    modifier = Modifier.testTag("confirm_unblock_button")
                ) {
                    Text("Unblock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showUnblockConfirmDialog = false },
                    modifier = Modifier.testTag("cancel_unblock_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleItem(
    message: MessageEntity,
    isGroup: Boolean,
    isOutgoing: Boolean,
    isEdited: Boolean = false,
    senderNameOverride: String? = null,
    voiceRecorderHelper: VoiceRecorderHelper,
    translateState: TranslateState = TranslateState.Idle,
    onLongPress: () -> Unit,
    onQuickReaction: (String) -> Unit
) {
    val isDeleted = message.messageType == "DELETED"
    val context = LocalContext.current
    if (message.messageType == "VIBE_CARD") {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        return
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val bubbleShape = if (isOutgoing) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
    }

    val bubbleContainerColor = when {
        isOutgoing && !isDark -> Color(0xFFDCEBFF)
        isOutgoing && isDark -> Color(0xFF1A3A66)
        !isOutgoing && !isDark -> Color.White
        else -> MaterialTheme.colorScheme.surface
    }

    val bubbleTextColor = when {
        !isDark -> VibeNavy
        isOutgoing -> Color(0xFFEAF3FF)
        else -> MaterialTheme.colorScheme.onSurface
    }

    val bubbleBorder = when {
        isOutgoing && !isDark -> BorderStroke(1.dp, Color(0xFFC2DCFF))
        !isOutgoing && !isDark -> BorderStroke(1.dp, Color(0xFFE3EEFC))
        isOutgoing -> BorderStroke(0.5.dp, VibeBlue.copy(alpha = 0.25f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    }

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        val bubbleMaxWidth = (maxWidth * 0.80f).coerceIn(220.dp, 420.dp)
        val imageHeight = (bubbleMaxWidth * 0.62f).coerceIn(140.dp, 260.dp)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start
        ) {
            Card(
                modifier = Modifier
                    .widthIn(min = 88.dp, max = bubbleMaxWidth)
                    .clip(bubbleShape)
                    .combinedClickable(
                        onClick = onLongPress,
                        onLongClick = onLongPress
                    ),
                shape = bubbleShape,
                border = bubbleBorder,
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                colors = CardDefaults.cardColors(containerColor = bubbleContainerColor)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    if (isGroup && !isOutgoing) {
                        Text(
                            text = senderNameOverride ?: message.senderName,
                            style = MaterialTheme.typography.labelMedium,
                            color = parseHexColor(message.senderAvatarColor),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                    }

                    // Reply Quote Preview inside bubble
                    if (!message.replyToPreview.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = message.replyToSenderName ?: "Reply",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = message.replyToPreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = bubbleTextColor.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Image Attachment
                    if (message.messageType == "IMAGE" && !message.mediaUri.isNullOrBlank()) {
                        ChatMediaImage(
                            mediaUri = message.mediaUri,
                            imageHeight = imageHeight,
                            bubbleTextColor = bubbleTextColor
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                // File Attachment Card
                if (message.messageType == "FILE") {
                    ChatMediaFileCard(
                        mediaUri = message.mediaUri.orEmpty(),
                        displayName = message.content.ifBlank { "Attached File" },
                        bubbleTextColor = bubbleTextColor,
                        isDark = isDark
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // Voice Note Player, Deleted Notice, or Text Content
                if (isDeleted) {
                    Text(
                        text = "This message was deleted",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        color = bubbleTextColor.copy(alpha = 0.6f)
                    )
                } else if (message.messageType == "VOICE") {
                    VoiceWaveformPlayer(
                        mediaUri = message.mediaUri,
                        durationSec = message.voiceDurationSec,
                        amplitudes = message.waveformAmplitudes(),
                        isOutgoing = isOutgoing,
                        voiceRecorderHelper = voiceRecorderHelper,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (message.content.isNotBlank()) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = bubbleTextColor
                    )
                }

                // Inline AI Translation indicator/result
                if (translateState is TranslateState.Loading && translateState.messageId == message.id) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Translating to ${translateState.targetLang}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                } else if (translateState is TranslateState.Success && translateState.messageId == message.id) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Translate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "${translateState.targetLang} Translation",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = translateState.translatedText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = bubbleTextColor
                            )
                        }
                    }
                } else if (translateState is TranslateState.Error && translateState.messageId == message.id) {
                    Text(
                        text = "Translation failed: ${translateState.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (message.isStarred) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Starred",
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    if (isEdited && !isDeleted) {
                        Text(
                            text = "(edited)",
                            style = MaterialTheme.typography.labelSmall,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            color = bubbleTextColor.copy(alpha = 0.6f)
                        )
                    }
                    Text(
                        text = DateUtils.formatMessageTime(message.createdAtMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = bubbleTextColor.copy(alpha = 0.65f)
                    )
                    if (isOutgoing && !isDeleted) {
                        when (message.deliveryStatus.uppercase()) {
                            "READ" -> {
                                Icon(
                                    imageVector = Icons.Default.DoneAll,
                                    contentDescription = "Read",
                                    tint = VibeBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            "DELIVERED" -> {
                                Icon(
                                    imageVector = Icons.Default.DoneAll,
                                    contentDescription = "Delivered",
                                    tint = bubbleTextColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Sent",
                                    tint = bubbleTextColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    if (message.messageType == "VOICE" && !isDeleted) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onLongPress)
                                .testTag("voice_options_menu_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Voice note options",
                                tint = bubbleTextColor.copy(alpha = 0.7f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Reaction Pills below bubble
        val reactions = message.parsedReactions()
        if (reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                reactions.forEach { (emoji, users) ->
                    Surface(
                        onClick = { onQuickReaction(emoji) },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 2.dp
                    ) {
                        Text(
                            text = "$emoji ${users.size}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun TypingIndicatorBubble(isDark: Boolean) {
    val transition = rememberInfiniteTransition(label = "typing_dots")
    val dotAlphas = listOf(0, 180, 360).map { delayMs ->
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 600, delayMillis = delayMs),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_$delayMs"
        ).value
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp),
            color = if (isDark) MaterialTheme.colorScheme.surface else Color.White,
            border = BorderStroke(1.dp, if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.4f) else Color(0xFFDDEAFF)),
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                dotAlphas.forEach { alpha ->
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(VibeBlue.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}

@Composable
private fun CallHistoryBubbleItem(
    presentation: CallEntryPresentation,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val isOutgoing = presentation.direction == CallDirection.OUTGOING
    val isMissedIncoming = presentation.isErrorStyle
    val accentColor = when {
        isMissedIncoming -> MaterialTheme.colorScheme.error
        isOutgoing && !isDark -> VibeBlue
        isOutgoing && isDark -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary
    }
    val bubbleColor = when {
        isMissedIncoming && isDark -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        isMissedIncoming && !isDark -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        isOutgoing && isDark -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        isOutgoing && !isDark -> Color(0xFFE7F1FF)
        isDark -> MaterialTheme.colorScheme.surface
        else -> Color.White
    }
    val borderColor = when {
        isMissedIncoming -> MaterialTheme.colorScheme.error.copy(alpha = 0.32f)
        isOutgoing && isDark -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
        isOutgoing && !isDark -> Color(0xFFD0E3FF)
        isDark -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        else -> Color(0xFFDDEAFF)
    }
    val bubbleShape = if (isOutgoing) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 6.dp)
    }
    val iconVector = when {
        isMissedIncoming && presentation.isVideo -> Icons.Default.VideocamOff
        isMissedIncoming -> Icons.Default.CallMissed
        presentation.effectiveStatus == EffectiveCallStatus.DECLINED && !isOutgoing -> Icons.Default.CallEnd
        presentation.isVideo -> Icons.Default.Videocam
        isOutgoing -> Icons.Default.CallMade
        else -> Icons.Default.CallReceived
    }
    val subtitleText = presentation.subtitle ?: when {
        isMissedIncoming || (presentation.effectiveStatus == EffectiveCallStatus.DECLINED && !isOutgoing) ->
            "Tap to call back"
        else -> null
    }
    val timeText = remember(presentation.timestampMillis) {
        if (presentation.timestampMillis > 0L) {
            DateUtils.formatMessageTime(presentation.timestampMillis)
        } else {
            ""
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            onClick = onClick,
            shape = bubbleShape,
            color = bubbleColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = if (isDark) 0.dp else 1.5.dp,
            modifier = Modifier
                .widthIn(min = 210.dp, max = 300.dp)
                .defaultMinSize(minHeight = 56.dp)
                .testTag("call_history_item_${presentation.callId}")
                .semantics {
                    contentDescription = buildString {
                        append(presentation.title)
                        if (!presentation.subtitle.isNullOrBlank()) {
                            append(", ")
                            append(presentation.subtitle)
                        }
                        if (timeText.isNotBlank()) {
                            append(", ")
                            append(timeText)
                        }
                        append(if (presentation.isVideo) ". Tap to start video call." else ". Tap to start voice call.")
                    }
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = accentColor.copy(alpha = 0.15f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = iconVector,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = presentation.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isMissedIncoming) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitleText.isNullOrBlank()) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isMissedIncoming) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (presentation.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                    if (timeText.isNotBlank()) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

