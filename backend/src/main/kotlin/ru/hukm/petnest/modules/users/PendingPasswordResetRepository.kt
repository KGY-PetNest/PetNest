package ru.hukm.petnest.modules.users

import io.lettuce.core.SetArgs
import kotlinx.coroutines.future.await
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.hukm.petnest.plugins.redis.redis
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

@Serializable
data class PendingPasswordReset(
    val email: String,
    val code: String,
    val attempts: Int = 0,
)

object PendingPasswordResetRepository {
    private val CODE_TTL = 10.minutes
    private val TOKEN_TTL = 15.minutes

    private fun codeKey(email: String) = "password-reset:$email"
    private fun tokenKey(token: String) = "password-reset-token:$token"

    suspend fun save(pending: PendingPasswordReset) {
        redis.set(codeKey(pending.email), Json.encodeToString(pending), SetArgs().ex(CODE_TTL.toJavaDuration())).await()
    }

    suspend fun find(email: String): PendingPasswordReset? =
        redis.get(codeKey(email)).await()?.let { Json.decodeFromString<PendingPasswordReset>(it) }

    suspend fun update(pending: PendingPasswordReset) {
        redis.set(codeKey(pending.email), Json.encodeToString(pending), SetArgs().xx().keepttl()).await()
    }

    suspend fun delete(email: String) {
        redis.del(codeKey(email)).await()
    }

    suspend fun saveToken(token: String, email: String) {
        redis.set(tokenKey(token), email, SetArgs().ex(TOKEN_TTL.toJavaDuration())).await()
    }

    suspend fun findEmailByToken(token: String): String? =
        redis.get(tokenKey(token)).await()

    suspend fun deleteToken(token: String) {
        redis.del(tokenKey(token)).await()
    }
}
