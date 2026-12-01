package ru.hukm.petnest.modules.push

import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.dao.LongEntity
import org.jetbrains.exposed.v1.dao.LongEntityClass
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.requireValid

object PushTokensTable : LongIdTable("push_tokens") {
    val user = reference("user_id", UsersTable)
    val token = varchar("token", 512).uniqueIndex()
    val updatedAt = long("updated_at")
}

class PushTokenEntity(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<PushTokenEntity>(PushTokensTable)

    var user by PushTokensTable.user
    var token by PushTokensTable.token
    var updatedAt by PushTokensTable.updatedAt
}

@Serializable
data class PushTokenRequest(
    val token: String,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        val clean = token.trim()
        if (clean.isEmpty() || clean.length > TOKEN_MAX) {
            add("Некорректный FCM-токен")
        }
    }

    companion object {
        private const val TOKEN_MAX = 512
    }
}
