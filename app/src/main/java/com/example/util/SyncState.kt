package com.example.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight per-step sync timing recorder. Logs durations in milliseconds under
 * Logcat tag "SyncProfiler" so slow network or database steps are immediately visible.
 */
object SyncProfiler {
    private const val TAG = "SyncProfiler"
    private val _latestTimingsMs = MutableStateFlow<Map<String, Long>>(emptyMap())
    val latestTimingsMs: StateFlow<Map<String, Long>> = _latestTimingsMs.asStateFlow()

    private val recorded = ConcurrentHashMap<String, Long>()

    fun record(step: String, durationMs: Long, detail: String? = null) {
        val safeMs = durationMs.coerceAtLeast(0L)
        recorded[step] = safeMs
        _latestTimingsMs.update { it + (step to safeMs) }
        val suffix = if (detail.isNullOrBlank()) "" else " ($detail)"
        Log.i(TAG, "$step: ${safeMs}ms$suffix")
    }

    suspend fun <T> measure(step: String, detail: ((T) -> String)? = null, block: suspend () -> T): T {
        val startNanos = System.nanoTime()
        return try {
            val result = block()
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            record(step, elapsedMs, detail?.invoke(result))
            result
        } catch (e: Throwable) {
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            record(step, elapsedMs, "error=${e.javaClass.simpleName}")
            throw e
        }
    }

    fun snapshot(): Map<String, Long> = recorded.toMap()

    fun reset() {
        recorded.clear()
        _latestTimingsMs.value = emptyMap()
    }
}

/**
 * Stores per-user incremental sync cursors, per-room pagination state, and detected
 * Supabase schema column hints so subsequent syncs skip redundant round trips and
 * sign-out cleanly clears everything for the previous account.
 */
object SyncCursorStore {
    private const val PREFS_NAME = "vibechat_sync_cursors"
    private const val OVERLAP_MS = 2_000L

    private const val KEY_SCHEMA_PROFILE_COL = "schema_chat_profiles_id_col"
    private const val KEY_SCHEMA_MEMBER_COL = "schema_chat_members_user_col"
    private const val KEY_SCHEMA_MSG_CHANGE_MODE = "schema_chat_messages_change_mode"

    private fun userPrefix(userId: String): String = "u_${userId.trim().lowercase()}_"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun toCursorIsoWithOverlap(timestampMillis: Long, overlapMillis: Long = OVERLAP_MS): String {
        val safeMs = (timestampMillis - overlapMillis).coerceAtLeast(0L)
        return Instant.ofEpochMilli(safeMs).toString()
    }

    fun getRoomsLastSyncMillis(context: Context, userId: String): Long? {
        if (userId.isBlank()) return null
        val value = prefs(context).getLong("${userPrefix(userId)}rooms_last_sync_ms", -1L)
        return value.takeIf { it > 0L }
    }

    fun setRoomsLastSyncMillis(context: Context, userId: String, timestampMillis: Long) {
        if (userId.isBlank() || timestampMillis <= 0L) return
        val key = "${userPrefix(userId)}rooms_last_sync_ms"
        val prev = prefs(context).getLong(key, -1L)
        if (timestampMillis > prev) {
            prefs(context).edit().putLong(key, timestampMillis).apply()
        }
    }

    fun getRoomLastSyncMillis(context: Context, userId: String, roomId: String): Long? {
        if (userId.isBlank() || roomId.isBlank()) return null
        val value = prefs(context).getLong("${userPrefix(userId)}room_sync_${roomId.trim()}", -1L)
        return value.takeIf { it > 0L }
    }

    fun setRoomLastSyncMillis(context: Context, userId: String, roomId: String, timestampMillis: Long) {
        if (userId.isBlank() || roomId.isBlank() || timestampMillis <= 0L) return
        val key = "${userPrefix(userId)}room_sync_${roomId.trim()}"
        val prev = prefs(context).getLong(key, -1L)
        if (timestampMillis > prev) {
            prefs(context).edit().putLong(key, timestampMillis).apply()
        }
    }

    fun getRoomHasMoreOlder(context: Context, userId: String, roomId: String): Boolean {
        if (userId.isBlank() || roomId.isBlank()) return false
        return prefs(context).getBoolean("${userPrefix(userId)}room_more_${roomId.trim()}", false)
    }

    fun setRoomHasMoreOlder(context: Context, userId: String, roomId: String, hasMore: Boolean) {
        if (userId.isBlank() || roomId.isBlank()) return
        prefs(context).edit().putBoolean("${userPrefix(userId)}room_more_${roomId.trim()}", hasMore).apply()
    }

    fun getProfileIdColumn(context: Context): String? =
        prefs(context).getString(KEY_SCHEMA_PROFILE_COL, null)?.takeIf { it.isNotBlank() }

    fun setProfileIdColumn(context: Context, col: String) {
        if (col.isNotBlank()) {
            prefs(context).edit().putString(KEY_SCHEMA_PROFILE_COL, col).apply()
        }
    }

    fun getMemberUserColumn(context: Context): String? =
        prefs(context).getString(KEY_SCHEMA_MEMBER_COL, null)?.takeIf { it.isNotBlank() }

    fun setMemberUserColumn(context: Context, col: String) {
        if (col.isNotBlank()) {
            prefs(context).edit().putString(KEY_SCHEMA_MEMBER_COL, col).apply()
        }
    }

    fun getMessageChangeFilterMode(context: Context): String? =
        prefs(context).getString(KEY_SCHEMA_MSG_CHANGE_MODE, null)?.takeIf { it.isNotBlank() }

    fun setMessageChangeFilterMode(context: Context, mode: String) {
        if (mode.isNotBlank()) {
            prefs(context).edit().putString(KEY_SCHEMA_MSG_CHANGE_MODE, mode).apply()
        }
    }

    fun clearForUser(context: Context, userId: String? = null) {
        val sp = prefs(context)
        if (userId.isNullOrBlank()) {
            sp.edit().clear().apply()
            return
        }
        val prefix = userPrefix(userId)
        val editor = sp.edit()
        sp.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }
}
