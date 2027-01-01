package com.example

import com.example.data.local.MessageEntity
import com.example.data.repository.UserSessionPrefs
import com.example.ui.viewmodel.VibeChatViewModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReplySuggestionsOptInTest {

    private fun sampleMessage(
        content: String = "Hey there",
        messageType: String = "TEXT"
    ) = MessageEntity(
        id = "msg_1",
        conversationId = "room_1",
        senderId = "user_1",
        senderName = "Alex",
        content = content,
        messageType = messageType
    )

    @Test
    fun replySuggestions_defaultsToOff() {
        assertFalse(UserSessionPrefs().replySuggestionsEnabled)
    }

    @Test
    fun shouldFetchSmartReplies_returnsFalseWhenDisabled() {
        val messages = listOf(sampleMessage(content = "How are you?", messageType = "TEXT"))
        assertFalse(VibeChatViewModel.shouldFetchSmartReplies(false, messages))
    }

    @Test
    fun shouldFetchSmartReplies_returnsTrueWhenEnabledWithTextMessage() {
        val messages = listOf(sampleMessage(content = "How are you?", messageType = "TEXT"))
        assertTrue(VibeChatViewModel.shouldFetchSmartReplies(true, messages))
    }

    @Test
    fun shouldFetchSmartReplies_returnsFalseWhenOnlyBlankOrAudio() {
        val messages = listOf(
            sampleMessage(content = "   ", messageType = "TEXT"),
            sampleMessage(content = "clip.m4a", messageType = "AUDIO")
        )
        assertFalse(VibeChatViewModel.shouldFetchSmartReplies(true, messages))
    }

    @Test
    fun privacyPolicy_containsRequiredDisclosuresAndAnchor() {
        val candidates = listOf(File("../docs/privacy.html"), File("docs/privacy.html"))
        val privacyFile = candidates.firstOrNull { it.exists() }
            ?: error("docs/privacy.html not found from ${File(".").absolutePath}")
        val html = privacyFile.readText()

        assertTrue(html.contains("Last updated: 1 January 2027"))
        assertTrue(html.contains("""id="delete-account""""))
        assertTrue(html.contains("Delete your account"))
        assertTrue(html.contains("one-to-one chat with the poster"))
        assertTrue(html.contains("blocked"))
        assertTrue(html.contains("hidden from view after <strong>24 hours</strong>"))
        assertTrue(html.contains("stay on the server until deleted"))
        assertTrue(html.contains("Google's Gemini API"))
        assertTrue(html.contains("human reviewers may read it"))
    }
}
