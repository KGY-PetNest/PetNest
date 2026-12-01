package ru.hukm.petnest.modules.push

import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.dao.DaoEntityID
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.plugins.database.dbQuery

object PushRepository {
    suspend fun upsert(userId: Long, token: String) {
        val clean = token.trim()
        try {
            upsertTx(userId, clean)
        } catch (e: ExposedSQLException) {
            if (e.sqlState == "23505") {
                upsertTx(userId, clean)
            } else {
                throw e
            }
        }
    }

    suspend fun delete(userId: Long, token: String?) = dbQuery {
        val clean = token?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null) {
            PushTokensTable.deleteWhere {
                (PushTokensTable.user eq userId) and (PushTokensTable.token eq clean)
            }
        } else {
            PushTokensTable.deleteWhere { PushTokensTable.user eq userId }
        }
    }

    suspend fun deleteByToken(token: String) = dbQuery {
        PushTokensTable.deleteWhere { PushTokensTable.token eq token }
    }

    suspend fun tokensForUsers(userIds: Collection<Long>): Map<Long, List<String>> = dbQuery {
        val unique = userIds.distinct()
        if (unique.isEmpty()) return@dbQuery emptyMap()
        PushTokenEntity.find { PushTokensTable.user inList unique }
            .toList()
            .groupBy({ it.user.value }, { it.token })
    }

    private suspend fun upsertTx(userId: Long, cleanToken: String) = dbQuery {
        val now = System.currentTimeMillis()
        val existing = PushTokenEntity.find { PushTokensTable.token eq cleanToken }.singleOrNull()
        if (existing != null) {
            existing.user = DaoEntityID(userId, UsersTable)
            existing.updatedAt = now
        } else {
            PushTokenEntity.new {
                user = DaoEntityID(userId, UsersTable)
                token = cleanToken
                updatedAt = now
            }
        }
    }
}
