package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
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
import com.example.data.local.UserProfileEntity
import com.example.ui.components.ExactUserSearchState
import com.example.ui.components.ExactUsernameSearchCard
import com.example.ui.components.VibeAvatar
import com.example.ui.components.VibeMainScreenBackdrop
import com.example.ui.components.parseHexColor
import com.example.ui.theme.AvatarColors
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeNavy
import com.example.ui.viewmodel.ContactFilterType

@Composable
fun ContactsTabScreen(
    contacts: List<UserProfileEntity>,
    searchQuery: String,
    selectedFilter: ContactFilterType,
    exactUserSearchState: ExactUserSearchState = ExactUserSearchState.Idle,
    isStartingExactChat: Boolean = false,
    onlineUserIds: Set<String> = emptySet(),
    onSearchExactUser: (String) -> Unit = {},
    onStartChatByExactUsername: (String) -> Unit = {},
    currentUserDisplayName: String = "",
    currentUserUsername: String = "",
    onOpenSelfChat: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onFilterChange: (ContactFilterType) -> Unit,
    onStartChatWithContact: (UserProfileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleBlock: (String) -> Unit,
    onAddContact: (String, String, String, String, String) -> Unit
) {
    var showAddContactDialog by remember { mutableStateOf(false) }
    var selectedContactDetail by remember { mutableStateOf<UserProfileEntity?>(null) }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val navyText = if (isDark) MaterialTheme.colorScheme.onBackground else VibeNavy
    val cardBg = if (isDark) MaterialTheme.colorScheme.surface else Color.White
    val cardBorder = if (isDark) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    } else {
        BorderStroke(1.dp, Color(0xFFE6EFFC))
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VibeMainScreenBackdrop(isDark = isDark)

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Contacts",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = navyText
                )

                IconButton(
                    onClick = { showAddContactDialog = true },
                    modifier = Modifier.testTag("add_contact_top_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add Contact",
                        tint = VibeBlue,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Rounded Ice-Blue Search Field
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = "Search contacts…",
                        color = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF5D7699),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = navyText.copy(alpha = 0.78f)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = navyText.copy(alpha = 0.65f)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = if (isDark) MaterialTheme.colorScheme.surface else Color(0xFFECF3FD),
                    unfocusedContainerColor = if (isDark) MaterialTheme.colorScheme.surface else Color(0xFFECF3FD),
                    focusedBorderColor = VibeBlue,
                    unfocusedBorderColor = Color.Transparent,
                    cursorColor = VibeBlue
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .testTag("contact_search_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Filter Pills: All / Online / Recent
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(ContactFilterType.entries) { filter ->
                    val isSelected = selectedFilter == filter
                    Surface(
                        onClick = { onFilterChange(filter) },
                        shape = RoundedCornerShape(50),
                        color = when {
                            isSelected -> VibeBlue
                            isDark -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            else -> Color(0xFFEFF5FF)
                        },
                        border = when {
                            isSelected -> null
                            isDark -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            else -> BorderStroke(1.dp, Color(0xFFD9E7FC))
                        },
                        modifier = Modifier.height(40.dp)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 22.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) Color.White else navyText
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "exact_username_lookup") {
                    ExactUsernameSearchCard(
                        searchState = exactUserSearchState,
                        isStartingChat = isStartingExactChat,
                        onSearchExactUsername = onSearchExactUser,
                        onStartChatByUsername = onStartChatByExactUsername,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                // "Message yourself" card
                val cleanQuery = searchQuery.trim().removePrefix("@").lowercase()
                val showSelfCard = cleanQuery.isBlank() ||
                    cleanQuery.contains("you") ||
                    cleanQuery.contains("self") ||
                    cleanQuery.contains("note") ||
                    (currentUserDisplayName.isNotBlank() && currentUserDisplayName.lowercase().contains(cleanQuery)) ||
                    (currentUserUsername.isNotBlank() && currentUserUsername.lowercase().contains(cleanQuery))

                if (showSelfCard) {
                    item(key = "self_chat_card") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onOpenSelfChat() }
                                .testTag("message_yourself_item"),
                            shape = RoundedCornerShape(18.dp),
                            border = cardBorder,
                            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp),
                            colors = CardDefaults.cardColors(containerColor = cardBg)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(VibeBlue),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BookmarkBorder,
                                        contentDescription = "Message yourself",
                                        tint = Color.White,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (currentUserDisplayName.isNotBlank()) "$currentUserDisplayName (You)" else "You",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = navyText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Notes, links & reminders",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF5D7699),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = onOpenSelfChat,
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isDark) MaterialTheme.colorScheme.primaryContainer else Color(0xFFEAF3FF),
                                        contentColor = VibeBlue
                                    ),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text(
                                        text = "Notes",
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }

                if (contacts.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            shape = RoundedCornerShape(20.dp),
                            border = cardBorder,
                            colors = CardDefaults.cardColors(containerColor = cardBg)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(VibeBlue.copy(alpha = 0.1f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        tint = VibeBlue,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) "No saved contacts matching \"$searchQuery\"" else "No Saved Contacts Yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = navyText,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "To find someone on VibeChat, type their exact full username above and tap Search.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                items(contacts, key = { it.id }) { contact ->
                    val isOnline = onlineUserIds.contains(contact.id) || contact.isOnline
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { selectedContactDetail = contact }
                            .testTag("contact_card_${contact.id}"),
                        shape = RoundedCornerShape(18.dp),
                        border = cardBorder,
                        elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                        colors = CardDefaults.cardColors(containerColor = cardBg)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VibeAvatar(
                                name = contact.displayName,
                                avatarColorHex = contact.avatarColor,
                                avatarUri = contact.avatarUri,
                                size = 50.dp,
                                isOnline = isOnline,
                                showOnlineIndicator = true
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = navyText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (contact.isBlocked) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Blocked",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                Text(
                                    text = "@${contact.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF5D7699),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Button(
                                onClick = { onStartChatWithContact(contact) },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VibeBlue,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("message_contact_${contact.id}")
                            ) {
                                Text(
                                    text = "Chat",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddContactDialog = true },
            containerColor = VibeBlue,
            contentColor = Color.White,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .testTag("add_contact_fab")
        ) {
            Icon(Icons.Default.PersonAdd, contentDescription = "Add Contact")
        }
    }

    if (showAddContactDialog) {
        var name by remember { mutableStateOf("") }
        var handle by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var bio by remember { mutableStateOf("Hey there! I'm on VibeChat ✨") }
        var colorHex by remember { mutableStateOf(AvatarColors.random()) }

        AlertDialog(
            onDismissRequest = { showAddContactDialog = false },
            title = { Text("Add New Contact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            if (handle.isBlank()) handle = it.lowercase().replace(" ", "_")
                        },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.testTag("new_contact_name_input")
                    )
                    OutlinedTextField(
                        value = handle,
                        onValueChange = { handle = it },
                        label = { Text("Username") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email Address") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { bio = it },
                        label = { Text("Status / Bio") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AvatarColors.take(6).forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(parseHexColor(hex))
                                    .clickable { colorHex = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddContact(name, handle, email, bio, colorHex)
                        showAddContactDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VibeBlue),
                    modifier = Modifier.testTag("confirm_add_contact_button")
                ) {
                    Text("Save Contact")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddContactDialog = false }) { Text("Cancel") }
            }
        )
    }

    selectedContactDetail?.let { contact ->
        AlertDialog(
            onDismissRequest = { selectedContactDetail = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    VibeAvatar(
                        name = contact.displayName,
                        avatarColorHex = contact.avatarColor,
                        avatarUri = contact.avatarUri,
                        size = 48.dp,
                        isOnline = onlineUserIds.contains(contact.id) || contact.isOnline,
                        showOnlineIndicator = true
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(contact.displayName, style = MaterialTheme.typography.titleLarge)
                        Text(
                            "@${contact.username}",
                            style = MaterialTheme.typography.labelMedium,
                            color = VibeBlue
                        )
                    }
                    IconButton(onClick = {
                        onToggleFavorite(contact.id)
                        selectedContactDetail = contact.copy(isFavorite = !contact.isFavorite)
                    }) {
                        Icon(
                            imageVector = if (contact.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorite contact",
                            tint = if (contact.isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(contact.bio, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Email: ${contact.email}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Status: ${contact.statusText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedContactDetail = null
                        onStartChatWithContact(contact)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VibeBlue)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chat")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onToggleBlock(contact.id)
                        selectedContactDetail = null
                    }
                ) {
                    Icon(
                        Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (contact.isBlocked) "Unblock" else "Block",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }
}
