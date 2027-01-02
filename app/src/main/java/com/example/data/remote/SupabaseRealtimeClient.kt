package com.example.data.remote

import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class RealtimeConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

sealed interface RealtimeMessageEvent {
    data class Insert(val message: ChatMessageRowDto) : RealtimeMessageEvent
    data class Update(val message: ChatMessageRowDto) : RealtimeMessageEvent
    data class Delete(val messageId: String, val roomId: String?) : RealtimeMessageEvent
}

sealed interface RealtimeCallEvent {
    data class Insert(val call: CallRowDto) : RealtimeCallEvent
    data class Update(val call: CallRowDto) : RealtimeCallEvent
    data class Delete(val callId: String) : RealtimeCallEvent
}

sealed interface RealtimeStatusEvent {
    data class Insert(val status: StatusRowDto) : RealtimeStatusEvent
    data class Update(val status: StatusRowDto) : RealtimeStatusEvent
    data class Delete(val statusId: String) : RealtimeStatusEvent
}

sealed interface RealtimeStatusReactionEvent {
    data class Upsert(val reaction: StatusReactionDto) : RealtimeStatusReactionEvent
    data class Delete(val statusId: String, val userId: String?) : RealtimeStatusReactionEvent
}

sealed interface RealtimeRoomEvent {
    data class RoomChanged(val roomId: String?) : RealtimeRoomEvent
    data class MemberChanged(val roomId: String?, val userId: String?) : RealtimeRoomEvent
}

data class ReadReceiptSignal(
    val roomId: String,
    val readerId: String,
    val readUpToMillis: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("room_id", roomId)
        put("reader_id", readerId)
        put("read_up_to_millis", readUpToMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): ReadReceiptSignal? {
            val roomId = obj.optString("room_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
            val readerId = obj.optString("reader_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
            val readUpTo = obj.optLong("read_up_to_millis", 0L).takeIf { it > 0L } ?: return null
            return ReadReceiptSignal(roomId = roomId, readerId = readerId, readUpToMillis = readUpTo)
        }
    }
}

/**
 * Lightweight Supabase Realtime (Phoenix Channels v1) WebSocket client built on OkHttp.
 * Subscribes to:
 *  - postgres_changes on public.chat_messages (INSERT / UPDATE / DELETE)
 *  - Presence for live online status and typing indicators per room
 */
class SupabaseRealtimeClient {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refCounter = AtomicInteger(1)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private val topic = "realtime:public:chat_messages"
    private val callsTopic = "realtime:public:calls"
    private val statusesTopic = "realtime:public:statuses"
    private val roomsTopic = "realtime:public:chat_rooms"

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var activeUserId: String = ""
    private var activeUsername: String = ""
    private var activeRoomId: String? = null
    private var activeIsTyping: Boolean = false
    private var isStoppedByUser = true
    private var reconnectAttempt = 0

    // Raw presence state: userKey -> list of presence meta maps
    private val presenceMetas = mutableMapOf<String, List<JSONObject>>()

    private val _connectionState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
    val connectionState: StateFlow<RealtimeConnectionState> = _connectionState.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<RealtimeMessageEvent>(extraBufferCapacity = 64)
    val incomingEvents: SharedFlow<RealtimeMessageEvent> = _incomingEvents.asSharedFlow()

    private val _onlineUserIds = MutableStateFlow<Set<String>>(emptySet())
    val onlineUserIds: StateFlow<Set<String>> = _onlineUserIds.asStateFlow()

    private val _typingByRoom = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val typingByRoom: StateFlow<Map<String, Set<String>>> = _typingByRoom.asStateFlow()

    private val _incomingCallSignals = MutableSharedFlow<CallSignal>(extraBufferCapacity = 64)
    val incomingCallSignals: SharedFlow<CallSignal> = _incomingCallSignals.asSharedFlow()

    private val _incomingReadReceipts = MutableSharedFlow<ReadReceiptSignal>(extraBufferCapacity = 64)
    val incomingReadReceipts: SharedFlow<ReadReceiptSignal> = _incomingReadReceipts.asSharedFlow()

    private val _incomingCallEvents = MutableSharedFlow<RealtimeCallEvent>(extraBufferCapacity = 64)
    val incomingCallEvents: SharedFlow<RealtimeCallEvent> = _incomingCallEvents.asSharedFlow()

    private val _incomingStatusEvents = MutableSharedFlow<RealtimeStatusEvent>(extraBufferCapacity = 64)
    val incomingStatusEvents: SharedFlow<RealtimeStatusEvent> = _incomingStatusEvents.asSharedFlow()

    private val _incomingStatusReactionEvents = MutableSharedFlow<RealtimeStatusReactionEvent>(extraBufferCapacity = 64)
    val incomingStatusReactionEvents: SharedFlow<RealtimeStatusReactionEvent> = _incomingStatusReactionEvents.asSharedFlow()

    private val _incomingRoomEvents = MutableSharedFlow<RealtimeRoomEvent>(extraBufferCapacity = 64)
    val incomingRoomEvents: SharedFlow<RealtimeRoomEvent> = _incomingRoomEvents.asSharedFlow()

    private fun buildWebSocketUrl(): String {
        val projectUrl = SupabaseClientManager.getProjectBaseUrl()
            .ifBlank { BuildConfig.SUPABASE_URL }
            .trimEnd('/')
        val wsBase = projectUrl
            .replace("https://", "wss://")
            .replace("http://", "ws://")
        val apiKey = BuildConfig.SUPABASE_ANON_KEY
        return "$wsBase/realtime/v1/websocket?apikey=$apiKey&vsn=1.0.0"
    }

    @Synchronized
    fun connect(userId: String, username: String) {
        if (userId.isBlank()) return
        val userChanged = activeUserId.isNotBlank() && !activeUserId.equals(userId, ignoreCase = true)
        if (userChanged) {
            heartbeatJob?.cancel()
            reconnectJob?.cancel()
            val oldSocket = webSocket
            webSocket = null
            oldSocket?.close(1000, "Account switched")
            presenceMetas.clear()
            _onlineUserIds.value = emptySet()
            _typingByRoom.value = emptyMap()
            activeRoomId = null
            activeIsTyping = false
            _connectionState.value = RealtimeConnectionState.DISCONNECTED
        }
        activeUserId = userId
        activeUsername = username
        isStoppedByUser = false
        if (!userChanged && (
                _connectionState.value == RealtimeConnectionState.CONNECTED ||
                    _connectionState.value == RealtimeConnectionState.CONNECTING
                )
        ) {
            sendAccessTokenUpdate()
            trackPresence(activeRoomId, activeIsTyping)
            return
        }
        openSocket()
    }

    @Synchronized
    fun disconnect() {
        isStoppedByUser = true
        heartbeatJob?.cancel()
        reconnectJob?.cancel()
        val oldSocket = webSocket
        webSocket = null
        oldSocket?.close(1000, "Signed out")
        activeUserId = ""
        activeUsername = ""
        activeRoomId = null
        activeIsTyping = false
        presenceMetas.clear()
        _onlineUserIds.value = emptySet()
        _typingByRoom.value = emptyMap()
        _connectionState.value = RealtimeConnectionState.DISCONNECTED
    }

    /**
     * Pushes a freshly rotated JWT to all active Realtime channels immediately, or reconnects
     * if the WebSocket dropped while the user is still signed in.
     */
    @Synchronized
    fun updateAccessToken(newJwt: String?) {
        if (newJwt.isNullOrBlank() || isStoppedByUser || activeUserId.isBlank()) return
        val ws = webSocket
        if (ws != null && _connectionState.value == RealtimeConnectionState.CONNECTED) {
            sendAccessTokenUpdate(newJwt)
        } else if (_connectionState.value == RealtimeConnectionState.DISCONNECTED) {
            openSocket()
        }
    }

    fun trackPresence(roomId: String?, isTyping: Boolean) {
        activeRoomId = roomId
        activeIsTyping = isTyping
        val ws = webSocket ?: return
        if (_connectionState.value != RealtimeConnectionState.CONNECTED) return
        val meta = JSONObject().apply {
            put("user_id", activeUserId)
            put("username", activeUsername)
            put("online_at", Instant.now().toString())
            put("typing", isTyping)
            if (!roomId.isNullOrBlank()) {
                put("room_id", roomId)
            } else {
                put("room_id", JSONObject.NULL)
            }
        }
        val frame = JSONObject().apply {
            put("topic", topic)
            put("event", "presence")
            put("payload", JSONObject().apply {
                put("type", "presence")
                put("event", "track")
                put("payload", meta)
            })
            put("ref", nextRef())
        }
        ws.send(frame.toString())
    }

    fun sendCallSignal(signal: CallSignal): Boolean {
        val ws = webSocket ?: return false
        if (_connectionState.value != RealtimeConnectionState.CONNECTED) return false
        val frame = JSONObject().apply {
            put("topic", topic)
            put("event", "broadcast")
            put("payload", JSONObject().apply {
                put("type", "broadcast")
                put("event", "call_signal")
                put("payload", signal.toJson())
            })
            put("ref", nextRef())
        }
        return ws.send(frame.toString())
    }

    fun sendReadReceipt(roomId: String, readerId: String, readUpToMillis: Long): Boolean {
        if (roomId.isBlank() || readerId.isBlank()) return false
        val ws = webSocket ?: return false
        if (_connectionState.value != RealtimeConnectionState.CONNECTED) return false
        val signal = ReadReceiptSignal(
            roomId = roomId,
            readerId = readerId,
            readUpToMillis = readUpToMillis
        )
        val frame = JSONObject().apply {
            put("topic", topic)
            put("event", "broadcast")
            put("payload", JSONObject().apply {
                put("type", "broadcast")
                put("event", "read_receipt")
                put("payload", signal.toJson())
            })
            put("ref", nextRef())
        }
        return ws.send(frame.toString())
    }

    private fun openSocket() {
        _connectionState.value = RealtimeConnectionState.CONNECTING
        val request = Request.Builder()
            .url(buildWebSocketUrl())
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) {
                    ws.close(1000, "Stale socket")
                    return
                }
                reconnectAttempt = 0
                _connectionState.value = RealtimeConnectionState.CONNECTED
                joinChatChannel(ws)
                joinCallsChannel(ws)
                joinStatusesChannel(ws)
                joinRoomsChannel(ws)
                startHeartbeat(ws)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket) return
                handleFrame(text)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(1000, null)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                handleDisconnect(ws)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                handleDisconnect(ws)
            }
        })
    }

    private fun joinChatChannel(ws: WebSocket) {
        val postgresChanges = JSONArray()
            .put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", "chat_messages")
            })

        val config = JSONObject().apply {
            put("broadcast", JSONObject().put("self", false))
            put("presence", JSONObject().put("key", activeUserId))
            put("postgres_changes", postgresChanges)
        }

        val payload = JSONObject().apply {
            put("config", config)
            val jwt = SupabaseClientManager.currentAccessToken
            if (!jwt.isNullOrBlank()) {
                put("access_token", jwt)
            }
        }

        val joinFrame = JSONObject().apply {
            put("topic", topic)
            put("event", "phx_join")
            put("payload", payload)
            put("ref", nextRef())
        }
        ws.send(joinFrame.toString())
    }

    private fun joinCallsChannel(ws: WebSocket) {
        val postgresChanges = JSONArray()
            .put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", "calls")
            })

        val config = JSONObject().apply {
            put("postgres_changes", postgresChanges)
        }

        val payload = JSONObject().apply {
            put("config", config)
            val jwt = SupabaseClientManager.currentAccessToken
            if (!jwt.isNullOrBlank()) {
                put("access_token", jwt)
            }
        }

        val joinFrame = JSONObject().apply {
            put("topic", callsTopic)
            put("event", "phx_join")
            put("payload", payload)
            put("ref", nextRef())
        }
        ws.send(joinFrame.toString())
    }

    private fun joinStatusesChannel(ws: WebSocket) {
        val postgresChanges = JSONArray()
            .put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", "statuses")
            })
            .put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", "status_reactions")
            })

        val config = JSONObject().apply {
            put("postgres_changes", postgresChanges)
        }

        val payload = JSONObject().apply {
            put("config", config)
            val jwt = SupabaseClientManager.currentAccessToken
            if (!jwt.isNullOrBlank()) {
                put("access_token", jwt)
            }
        }

        val joinFrame = JSONObject().apply {
            put("topic", statusesTopic)
            put("event", "phx_join")
            put("payload", payload)
            put("ref", nextRef())
        }
        ws.send(joinFrame.toString())
    }

    private fun joinRoomsChannel(ws: WebSocket) {
        val postgresChanges = JSONArray()
            .put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", "chat_rooms")
            })
            .put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", "chat_members")
            })

        val config = JSONObject().apply {
            put("postgres_changes", postgresChanges)
        }

        val payload = JSONObject().apply {
            put("config", config)
            val jwt = SupabaseClientManager.currentAccessToken
            if (!jwt.isNullOrBlank()) {
                put("access_token", jwt)
            }
        }

        val joinFrame = JSONObject().apply {
            put("topic", roomsTopic)
            put("event", "phx_join")
            put("payload", payload)
            put("ref", nextRef())
        }
        ws.send(joinFrame.toString())
    }

    private fun sendAccessTokenUpdate(tokenOverride: String? = null) {
        val ws = webSocket ?: return
        val jwt = tokenOverride ?: SupabaseClientManager.currentAccessToken ?: return
        listOf(topic, callsTopic, statusesTopic, roomsTopic).forEach { targetTopic ->
            val frame = JSONObject().apply {
                put("topic", targetTopic)
                put("event", "access_token")
                put("payload", JSONObject().put("access_token", jwt))
                put("ref", nextRef())
            }
            ws.send(frame.toString())
        }
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (_connectionState.value == RealtimeConnectionState.CONNECTED) {
                delay(25_000L)
                val beat = JSONObject().apply {
                    put("topic", "phoenix")
                    put("event", "heartbeat")
                    put("payload", JSONObject())
                    put("ref", nextRef())
                }
                ws.send(beat.toString())
            }
        }
    }

    @Synchronized
    private fun handleDisconnect(source: WebSocket) {
        // Ignore async close/failure callbacks from a previously replaced/signed-out socket
        if (source !== webSocket) return
        heartbeatJob?.cancel()
        webSocket = null
        _connectionState.value = RealtimeConnectionState.DISCONNECTED
        if (isStoppedByUser || activeUserId.isBlank()) return

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(5)
            val delayMs = (2_000L * reconnectAttempt).coerceAtMost(15_000L)
            delay(delayMs)
            if (!isStoppedByUser && _connectionState.value == RealtimeConnectionState.DISCONNECTED) {
                openSocket()
            }
        }
    }

    private fun handleFrame(raw: String) {
        try {
            val frame = JSONObject(raw)
            val event = frame.optString("event")
            val payload = frame.optJSONObject("payload") ?: return

            when (event) {
                "phx_reply" -> {
                    val status = payload.optString("status")
                    if (status == "ok" && frame.optString("topic") == topic) {
                        trackPresence(activeRoomId, activeIsTyping)
                    }
                }
                "postgres_changes" -> handlePostgresChange(payload)
                "presence_state" -> handlePresenceState(payload)
                "presence_diff" -> handlePresenceDiff(payload)
                "broadcast" -> handleBroadcast(payload)
            }
        } catch (_: Exception) {
        }
    }

    private fun handleBroadcast(payload: JSONObject) {
        val broadcastEvent = payload.optString("event")
        val inner = payload.optJSONObject("payload") ?: return
        when (broadcastEvent) {
            "call_signal" -> {
                CallSignal.fromJson(inner)?.let { signal ->
                    _incomingCallSignals.tryEmit(signal)
                }
            }
            "read_receipt" -> {
                ReadReceiptSignal.fromJson(inner)?.let { receipt ->
                    _incomingReadReceipts.tryEmit(receipt)
                }
            }
        }
    }

    private fun handlePostgresChange(payload: JSONObject) {
        val data = payload.optJSONObject("data") ?: return
        val table = data.optString("table").lowercase()
        val changeType = data.optString("type").uppercase()
        if (table == "chat_rooms") {
            val record = data.optJSONObject("record") ?: data.optJSONObject("old_record")
            val roomId = record?.optString("id")?.takeIf { it.isNotBlank() && it != "null" }
            _incomingRoomEvents.tryEmit(RealtimeRoomEvent.RoomChanged(roomId))
            return
        }
        if (table == "chat_members") {
            val record = data.optJSONObject("record") ?: data.optJSONObject("old_record")
            val roomId = record?.optString("room_id")?.takeIf { it.isNotBlank() && it != "null" }
            val userId = record?.optString("user_id")
                ?.ifBlank { record.optString("member_id") }
                ?.takeIf { it.isNotBlank() && it != "null" }
            _incomingRoomEvents.tryEmit(RealtimeRoomEvent.MemberChanged(roomId = roomId, userId = userId))
            return
        }
        if (table == "calls") {
            when (changeType) {
                "INSERT" -> {
                    val record = data.optJSONObject("record") ?: return
                    SupabaseCallService.parseCallRow(record)?.let { dto ->
                        _incomingCallEvents.tryEmit(RealtimeCallEvent.Insert(dto))
                    }
                }
                "UPDATE" -> {
                    val record = data.optJSONObject("record") ?: return
                    SupabaseCallService.parseCallRow(record)?.let { dto ->
                        _incomingCallEvents.tryEmit(RealtimeCallEvent.Update(dto))
                    }
                }
                "DELETE" -> {
                    val oldRecord = data.optJSONObject("old_record") ?: return
                    val id = oldRecord.optString("id")
                    if (id.isNotBlank()) {
                        _incomingCallEvents.tryEmit(RealtimeCallEvent.Delete(id))
                    }
                }
            }
            return
        }
        if (table == "statuses") {
            when (changeType) {
                "INSERT" -> {
                    val record = data.optJSONObject("record") ?: return
                    SupabaseStatusService.parseStatusRow(record)?.let { dto ->
                        _incomingStatusEvents.tryEmit(RealtimeStatusEvent.Insert(dto))
                    }
                }
                "UPDATE" -> {
                    val record = data.optJSONObject("record") ?: return
                    SupabaseStatusService.parseStatusRow(record)?.let { dto ->
                        _incomingStatusEvents.tryEmit(RealtimeStatusEvent.Update(dto))
                    }
                }
                "DELETE" -> {
                    val oldRecord = data.optJSONObject("old_record") ?: return
                    val id = oldRecord.optString("id")
                    if (id.isNotBlank()) {
                        _incomingStatusEvents.tryEmit(RealtimeStatusEvent.Delete(id))
                    }
                }
            }
            return
        }
        if (table == "status_reactions") {
            when (changeType) {
                "INSERT", "UPDATE" -> {
                    val record = data.optJSONObject("record") ?: return
                    SupabaseStatusService.parseStatusReactionRow(record)?.let { dto ->
                        _incomingStatusReactionEvents.tryEmit(RealtimeStatusReactionEvent.Upsert(dto))
                    }
                }
                "DELETE" -> {
                    val oldRecord = data.optJSONObject("old_record") ?: return
                    val statusId = oldRecord.optString("status_id")
                    val userId = oldRecord.optString("user_id").takeIf { it.isNotBlank() && it != "null" }
                    if (statusId.isNotBlank()) {
                        _incomingStatusReactionEvents.tryEmit(RealtimeStatusReactionEvent.Delete(statusId, userId))
                    }
                }
            }
            return
        }

        when (changeType) {
            "INSERT" -> {
                val record = data.optJSONObject("record") ?: return
                SupabaseChatService.parseMessageRow(record)?.let { dto ->
                    _incomingEvents.tryEmit(RealtimeMessageEvent.Insert(dto))
                }
            }
            "UPDATE" -> {
                val record = data.optJSONObject("record") ?: return
                SupabaseChatService.parseMessageRow(record)?.let { dto ->
                    _incomingEvents.tryEmit(RealtimeMessageEvent.Update(dto))
                }
            }
            "DELETE" -> {
                val oldRecord = data.optJSONObject("old_record") ?: return
                val id = oldRecord.optString("id")
                val roomId = oldRecord.optString("room_id").takeIf { it.isNotBlank() }
                if (id.isNotBlank()) {
                    _incomingEvents.tryEmit(RealtimeMessageEvent.Delete(id, roomId))
                }
            }
        }
    }

    @Synchronized
    private fun handlePresenceState(state: JSONObject) {
        presenceMetas.clear()
        val keys = state.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = state.optJSONObject(key) ?: continue
            val metasArr = entry.optJSONArray("metas") ?: continue
            presenceMetas[key] = parseMetaList(metasArr)
        }
        recomputePresenceFlows()
    }

    @Synchronized
    private fun handlePresenceDiff(diff: JSONObject) {
        diff.optJSONObject("joins")?.let { joins ->
            val keys = joins.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val metasArr = joins.optJSONObject(key)?.optJSONArray("metas") ?: continue
                presenceMetas[key] = parseMetaList(metasArr)
            }
        }
        diff.optJSONObject("leaves")?.let { leaves ->
            val keys = leaves.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                presenceMetas.remove(key)
            }
        }
        recomputePresenceFlows()
    }

    private fun parseMetaList(arr: JSONArray): List<JSONObject> = buildList {
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let(::add)
        }
    }

    private fun recomputePresenceFlows() {
        val online = mutableSetOf<String>()
        val typingMap = mutableMapOf<String, MutableSet<String>>()
        presenceMetas.forEach { (key, metas) ->
            online.add(key)
            metas.forEach { meta ->
                val uid = meta.optString("user_id")
                val uname = meta.optString("username")
                if (uid.isNotBlank()) online.add(uid)
                if (uname.isNotBlank()) online.add(uname.lowercase())

                val isTyping = meta.optBoolean("typing", false)
                val roomId = meta.optString("room_id").takeIf { it.isNotBlank() && it != "null" }
                if (isTyping && roomId != null) {
                    val label = uid.ifBlank { key }
                    typingMap.getOrPut(roomId) { mutableSetOf() }.add(label)
                }
            }
        }
        _onlineUserIds.value = online
        _typingByRoom.value = typingMap
    }

    private fun nextRef(): String = refCounter.getAndIncrement().toString()
}
