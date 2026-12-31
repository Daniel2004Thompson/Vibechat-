package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.SupabaseChatMediaService
import com.example.data.remote.SupabaseChatService
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseVoiceNoteService
import com.example.data.repository.VibeChatRepository
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatMediaServiceTest {

    private lateinit var db: VibeChatDatabase
    private lateinit var repository: VibeChatRepository
    private var originalUrl: String = ""
    private var originalToken: String? = null

    private val roomId = "33333333-3333-4333-8333-333333333333"
    private val userId = "11111111-1111-4111-8111-111111111111"
    private val peerId = "22222222-2222-4222-8222-222222222222"

    @Before
    fun setUp() {
        originalUrl = SupabaseClientManager.rawUrl
        originalToken = SupabaseClientManager.currentAccessToken
        SupabaseChatMediaService.clearCache()
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VibeChatDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = VibeChatRepository(db.vibeChatDao())
    }

    @After
    fun tearDown() {
        db.close()
        SupabaseChatMediaService.clearCache()
        SupabaseClientManager.applyRuntimeConfig(originalUrl)
        SupabaseClientManager.currentAccessToken = originalToken
    }

    @Test
    fun `voice note max size limit is 40 MB`() {
        assertEquals(40 * 1024 * 1024, SupabaseVoiceNoteService.MAX_VOICE_NOTE_BYTES)
        assertEquals(40L * 1024L * 1024L, SupabaseChatMediaService.MAX_MEDIA_BYTES)
    }

    @Test
    fun `isStoragePath and buildObjectPath distinguish private paths cleanly`() {
        assertTrue(SupabaseChatMediaService.isStoragePath("$roomId/$userId/photo.jpg"))
        assertFalse(SupabaseChatMediaService.isStoragePath("https://example.com/a/b.jpg"))
        assertFalse(SupabaseChatMediaService.isStoragePath("content://media/picker/1"))
        assertFalse(SupabaseChatMediaService.isStoragePath("file:///data/user/0/cache/a.pdf"))
        assertFalse(SupabaseChatMediaService.isStoragePath("/storage/emulated/0/a.pdf"))
        assertFalse(SupabaseChatMediaService.isStoragePath(""))

        val path = SupabaseChatMediaService.buildObjectPath(roomId, userId, ".JPG")
        val parts = path.split("/")
        assertEquals(3, parts.size)
        assertEquals(roomId, parts[0])
        assertEquals(userId, parts[1])
        assertTrue(parts[2].endsWith(".jpg"))
    }

    @Test
    fun `uploadMediaFile uploads to private chat-media bucket and createSignedUrl caches response`() = runBlocking {
        val tempFile = File.createTempFile("chat_photo_", ".jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
        }
        var uploadPath = ""
        var uploadUpsertHeader = ""
        var signCallCount = 0

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val (status, resp) = when {
                path.startsWith("/storage/v1/object/sign/chat-media/") -> {
                    signCallCount++
                    200 to """{"signedURL":"/object/sign/chat-media/$roomId/$userId/test.jpg?token=sig123"}"""
                }
                path.startsWith("/storage/v1/object/chat-media/") -> {
                    uploadPath = path
                    uploadUpsertHeader = exchange.requestHeaders.getFirst("x-upsert").orEmpty()
                    exchange.requestBody.readBytes()
                    200 to """{"Key":"chat-media/uploaded"}"""
                }
                else -> 404 to "{}"
            }
            val bytes = resp.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = null
            assertTrue(SupabaseChatMediaService.uploadMediaFile(roomId, userId, tempFile, "image/jpeg").isFailure)

            SupabaseClientManager.currentAccessToken = "test-jwt"
            assertTrue(SupabaseChatMediaService.uploadMediaFile("not-a-uuid", userId, tempFile, "image/jpeg").isFailure)

            val uploadRes = SupabaseChatMediaService.uploadMediaFile(roomId, userId, tempFile, "image/jpeg")
            assertTrue(uploadRes.isSuccess)
            val objectPath = uploadRes.getOrThrow()
            assertTrue(uploadPath.startsWith("/storage/v1/object/chat-media/$roomId/$userId/"))
            assertEquals("false", uploadUpsertHeader)

            val signed1 = SupabaseChatMediaService.createSignedUrl(objectPath)
            val signed2 = SupabaseChatMediaService.createSignedUrl(objectPath)
            assertTrue(signed1.isSuccess)
            assertEquals(signed1.getOrThrow(), signed2.getOrThrow())
            assertEquals(1, signCallCount)
            assertTrue(signed1.getOrThrow().contains("/storage/v1/object/sign/chat-media/"))
        } finally {
            server.stop(0)
            tempFile.delete()
        }
    }

    @Test
    fun `sendMediaMessage posts attachment_path and parseMessageRow infers IMAGE and FILE`() = runBlocking {
        val capturedPayloads = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val reqBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            capturedPayloads.add(reqBody)
            val parsedReq = JSONObject(reqBody)
            val resp = """
                [{
                  "id":"44444444-4444-4444-8444-444444444444",
                  "room_id":"$roomId",
                  "sender_id":"$userId",
                  "body":"${parsedReq.optString("body")}",
                  "message_type":"${parsedReq.optString("message_type")}",
                  "attachment_path":"${parsedReq.optString("attachment_path")}",
                  "media_mime":"${parsedReq.optString("media_mime")}",
                  "media_name":"${parsedReq.optString("media_name")}",
                  "media_size":${parsedReq.optLong("media_size", 0L)},
                  "created_at":"2026-12-31T02:20:00Z"
                }]
            """.trimIndent()
            val bytes = resp.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(201, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            val res = SupabaseChatService.sendMediaMessage(
                roomId = roomId,
                messageType = "FILE",
                messageBody = "   ",
                mediaPath = "$roomId/$userId/notes.pdf",
                mediaMime = "application/pdf",
                mediaName = "notes.pdf",
                mediaSizeBytes = 12345L
            )
            assertTrue(res.isSuccess)
            val sentJson = JSONObject(capturedPayloads[0])
            assertEquals("FILE", sentJson.optString("message_type"))
            assertEquals("notes.pdf", sentJson.optString("body"))
            assertEquals("$roomId/$userId/notes.pdf", sentJson.optString("attachment_path"))
            assertFalse(sentJson.has("media_path"))
            assertEquals("application/pdf", sentJson.optString("media_mime"))
            assertEquals("notes.pdf", sentJson.optString("media_name"))
            assertEquals(12345L, sentJson.optLong("media_size"))

            val dto = res.getOrThrow()!!
            assertEquals("FILE", dto.messageType)
            assertEquals("$roomId/$userId/notes.pdf", dto.mediaPath)

            // Image with no caption defaults body to "Photo"
            val imgRes = SupabaseChatService.sendMediaMessage(
                roomId = roomId,
                messageType = "IMAGE",
                messageBody = "",
                mediaPath = "$roomId/$userId/pic.jpg",
                mediaMime = "image/jpeg",
                mediaName = "pic.jpg",
                mediaSizeBytes = 500L
            )
            assertTrue(imgRes.isSuccess)
            val sentImgJson = JSONObject(capturedPayloads[1])
            assertEquals("Photo", sentImgJson.optString("body"))
            assertEquals("$roomId/$userId/pic.jpg", sentImgJson.optString("attachment_path"))
            assertFalse(sentImgJson.has("media_path"))

            // Also verify type inference when message_type is omitted
            val inferredImage = SupabaseChatService.parseMessageRow(
                JSONObject()
                    .put("id", "m-img")
                    .put("room_id", roomId)
                    .put("sender_id", peerId)
                    .put("body", "")
                    .put("attachment_path", "$roomId/$peerId/pic.png")
                    .put("media_mime", "image/png")
                    .put("created_at", "2026-12-31T02:21:00Z")
            )
            assertNotNull(inferredImage)
            assertEquals("IMAGE", inferredImage!!.messageType)
            assertEquals("$roomId/$peerId/pic.png", inferredImage.mediaPath)
            assertEquals(1, SupabaseChatService.computeUnreadCount(listOf(inferredImage), setOf(userId), null))

            // Verify repository persists attachment_path into Room mediaUri and updates preview
            repository.upsertRemoteChatMessage(
                dto = dto,
                currentUserId = userId,
                currentUserName = "Me",
                currentUserColor = "#0066E6"
            )
            val saved = db.vibeChatDao().getMessageById(dto.id)
            assertEquals("$roomId/$userId/notes.pdf", saved?.mediaUri)
            val conv = db.vibeChatDao().getConversationById(roomId)
            assertEquals("📎 notes.pdf", conv?.lastMessageText)
        } finally {
            server.stop(0)
        }
    }
}
