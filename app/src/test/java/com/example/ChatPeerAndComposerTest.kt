package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.local.ConversationEntity
import com.example.data.local.UserProfileEntity
import com.example.ui.components.ExactUserSearchState
import com.example.ui.components.ExactUsernameSearchCard
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsTabScreen
import com.example.ui.theme.VibeChatTheme
import com.example.ui.viewmodel.ChatFilterType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class ChatPeerAndComposerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `chat detail header shows peer name and composer plus menu exposes attach and rewrite actions`() {
        val conv = ConversationEntity(
            id = "room_dm_1",
            name = "miebaka",
            isGroup = false,
            avatarColor = "#00A859",
            participantIdsCsv = "u_miebaka,u_daniel",
            lastMessageText = "hi",
            lastMessageTimestamp = 1000L
        )
        val peer = UserProfileEntity(
            id = "u_daniel",
            email = "daniel@example.com",
            username = "daniel",
            displayName = "daniel",
            statusText = "Available",
            avatarColor = "#0066E6"
        )

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                ChatDetailScreen(
                    conversation = conv,
                    messages = emptyList(),
                    currentUserId = "u_miebaka",
                    currentEmail = "miebaka@example.com",
                    otherContact = peer,
                    replyingToMessage = null,
                    onBack = {},
                    onOpenInfo = {},
                    onSendText = { _, _, _ -> },
                    onSendVoice = { _, _, _ -> },
                    onSelectReply = {},
                    onToggleReaction = { _, _ -> },
                    onToggleStar = {},
                    onDeleteMessage = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_info_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("daniel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Available").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_message_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("emoji_toggle_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("attach_file_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("attach_photo_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_rewrite_button").assertIsDisplayed()
    }

    @Test
    fun `chats dashboard resolves peer instead of stale self room name`() {
        val conv = ConversationEntity(
            id = "room_dm_1",
            name = "miebaka",
            isGroup = false,
            avatarColor = "#00A859",
            participantIdsCsv = "U_MIEBAKA,u_daniel",
            lastMessageText = "I'm fine",
            lastMessageTimestamp = System.currentTimeMillis()
        )
        val self = UserProfileEntity(
            id = "u_miebaka",
            email = "miebaka@example.com",
            username = "miebaka",
            displayName = "miebaka",
            avatarColor = "#00A859"
        )
        val peer = UserProfileEntity(
            id = "u_daniel",
            email = "daniel@example.com",
            username = "daniel",
            displayName = "daniel",
            avatarColor = "#0066E6"
        )

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                ChatsTabScreen(
                    conversations = listOf(conv),
                    searchQuery = "",
                    selectedFilter = ChatFilterType.ALL,
                    allContacts = listOf(self, peer),
                    currentUserId = "u_miebaka",
                    currentEmail = "miebaka@example.com",
                    currentCanonicalId = "u_miebaka",
                    onSearchQueryChange = {},
                    onFilterChange = {},
                    onOpenConversation = {},
                    onCreateGroupClick = {},
                    onNewDirectChatClick = {},
                    onTogglePin = {},
                    onToggleMute = {},
                    onDeleteConversation = {},
                    onSupabaseBadgeClick = {}
                )
            }
        }

        composeTestRule.onNodeWithText("daniel").assertIsDisplayed()
        composeTestRule.onNodeWithText("miebaka").assertDoesNotExist()
    }

    @Test
    fun `exact username search card displays compact placeholder and single line search button`() {
        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                ExactUsernameSearchCard(
                    searchState = ExactUserSearchState.Idle,
                    isStartingChat = false,
                    onSearchExactUsername = {},
                    onStartChatByUsername = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Enter username").assertIsDisplayed()
        composeTestRule.onNodeWithText("Search").assertIsDisplayed()
    }
}
