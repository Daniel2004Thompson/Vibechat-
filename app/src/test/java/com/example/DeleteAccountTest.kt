package com.example

import com.example.data.remote.SupabaseAccountDeletionService
import com.example.data.remote.SupabaseChatService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeleteAccountTest {

    @Test
    fun confirmationPhrase_requiresExactUppercaseDelete() {
        assertTrue(SupabaseAccountDeletionService.isConfirmationValid("DELETE"))
        assertTrue(SupabaseAccountDeletionService.isConfirmationValid("  DELETE  "))
        assertFalse(SupabaseAccountDeletionService.isConfirmationValid("delete"))
        assertFalse(SupabaseAccountDeletionService.isConfirmationValid("Delete"))
        assertFalse(SupabaseAccountDeletionService.isConfirmationValid(""))
        assertFalse(SupabaseAccountDeletionService.isConfirmationValid("REMOVE"))
    }

    @Test
    fun evaluateDeleteResponse_handlesSuccessAndErrors() {
        assertTrue(SupabaseAccountDeletionService.evaluateDeleteResponse(200, "").isSuccess)
        assertTrue(SupabaseAccountDeletionService.evaluateDeleteResponse(200, """{"ok":true}""").isSuccess)
        assertTrue(SupabaseAccountDeletionService.evaluateDeleteResponse(204, "").isSuccess)

        val softErr = SupabaseAccountDeletionService.evaluateDeleteResponse(200, """{"ok":false,"error":"Could not delete"}""")
        assertTrue(softErr.isFailure)
        assertEquals("Could not delete", softErr.exceptionOrNull()?.message)

        val httpErr = SupabaseAccountDeletionService.evaluateDeleteResponse(500, """{"error":"Server exploded"}""")
        assertTrue(httpErr.isFailure)
        assertTrue(httpErr.exceptionOrNull()?.message.orEmpty().contains("Server exploded"))

        val unauthErr = SupabaseAccountDeletionService.evaluateDeleteResponse(401, """{"message":"Invalid JWT"}""")
        assertTrue(unauthErr.isFailure)
        assertTrue(unauthErr.exceptionOrNull()?.message.orEmpty().contains("Invalid JWT"))
    }

    @Test
    fun isDeletedPeer_onlyFlagsMissingOneToOnePeerWhenQuerySucceeded() {
        val selfIds = setOf("me-123")
        val loaded = setOf("alive-456")

        assertTrue(
            SupabaseChatService.isDeletedPeer(
                isGroup = false,
                profileQuerySucceeded = true,
                peerId = "gone-789",
                selfIds = selfIds,
                loadedProfileIds = loaded
            )
        )
        assertFalse(
            SupabaseChatService.isDeletedPeer(
                isGroup = false,
                profileQuerySucceeded = true,
                peerId = "alive-456",
                selfIds = selfIds,
                loadedProfileIds = loaded
            )
        )
        assertFalse(
            SupabaseChatService.isDeletedPeer(
                isGroup = false,
                profileQuerySucceeded = false,
                peerId = "gone-789",
                selfIds = selfIds,
                loadedProfileIds = loaded
            )
        )
        assertFalse(
            SupabaseChatService.isDeletedPeer(
                isGroup = true,
                profileQuerySucceeded = true,
                peerId = "gone-789",
                selfIds = selfIds,
                loadedProfileIds = loaded
            )
        )
        assertFalse(
            SupabaseChatService.isDeletedPeer(
                isGroup = false,
                profileQuerySucceeded = true,
                peerId = "me-123",
                selfIds = selfIds,
                loadedProfileIds = loaded
            )
        )
        assertEquals("Deleted account", SupabaseChatService.DELETED_ACCOUNT_LABEL)
    }

    @Test
    fun privacyPolicy_describesInAppAndEmailDeletion() {
        val candidates = listOf(File("../docs/privacy.html"), File("docs/privacy.html"))
        val privacyFile = candidates.firstOrNull { it.exists() }
            ?: error("docs/privacy.html not found from ${File(".").absolutePath}")
        val html = privacyFile.readText()

        assertTrue(html.contains("""id="delete-account""""))
        assertTrue(html.contains("Settings"))
        assertTrue(html.contains("Delete account"))
        assertTrue(html.contains("danielkaladathompson@gmail.com"))
    }
}
