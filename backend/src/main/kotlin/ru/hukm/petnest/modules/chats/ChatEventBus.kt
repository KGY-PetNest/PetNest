package ru.hukm.petnest.modules.chats

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

object ChatEventBus {
    private const val MAX_WAIT_MS = 10_000L

    private val bootId = UUID.randomUUID().toString().substring(0, 8)
    private val seq = AtomicLong(0L)
    private val userSeqs = ConcurrentHashMap<Long, Long>()
    private val events = MutableSharedFlow<Pair<Long, Set<Long>>>(extraBufferCapacity = 128)

    fun publish(vararg userIds: Long) {
        publish(userIds.toList())
    }

    fun publish(userIds: Collection<Long>) {
        val unique = userIds.filter { it > 0L }.toSet()
        if (unique.isEmpty()) return
        val next = seq.incrementAndGet()
        unique.forEach { userSeqs[it] = next }
        events.tryEmit(next to unique)
    }

    fun currentToken(userId: Long): String = "$bootId:${userSeqs[userId] ?: 0L}"

    suspend fun waitForChange(userId: Long, afterToken: String?, waitMs: Long): ChatEventsResponse {
        val parsed = parseToken(afterToken)
        if (parsed != null && parsed.first != bootId) {
            return ChatEventsResponse(currentToken(userId), changed = true)
        }
        val sinceSeq = parsed?.second ?: (userSeqs[userId] ?: 0L)
        if (parsed != null && (userSeqs[userId] ?: 0L) > sinceSeq) {
            return ChatEventsResponse(currentToken(userId), changed = true)
        }
        val clampedWait = waitMs.coerceIn(0L, MAX_WAIT_MS)
        if (clampedWait == 0L) {
            return ChatEventsResponse(currentToken(userId), changed = false)
        }
        val hit = withTimeoutOrNull(clampedWait) {
            events.onSubscription {
                val nowSeq = userSeqs[userId] ?: 0L
                if (nowSeq > sinceSeq) {
                    emit(nowSeq to setOf(userId))
                }
            }.first { (s, users) -> userId in users && s > sinceSeq }
        }
        return ChatEventsResponse(
            token = currentToken(userId),
            changed = hit != null || (userSeqs[userId] ?: 0L) > sinceSeq
        )
    }

    private fun parseToken(token: String?): Pair<String, Long>? {
        val raw = token?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val sep = raw.indexOf(':')
        if (sep <= 0 || sep >= raw.lastIndex) return null
        val epoch = raw.substring(0, sep)
        val num = raw.substring(sep + 1).toLongOrNull() ?: return null
        return epoch to num
    }
}
