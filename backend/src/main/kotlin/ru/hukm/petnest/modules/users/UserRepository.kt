package ru.hukm.petnest.modules.users

import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import ru.hukm.petnest.plugins.database.dbQuery

object UserRepository {
    suspend fun create(fullName: String, phone: String, email: String, passwordHash: String, role: UserRole): User = dbQuery {
        User.new {
            this.fullName = fullName
            this.phone = phone
            this.email = email
            this.passwordHash = passwordHash
            this.role = role
            this.createdAt = LocalDate.parse(java.time.LocalDate.now().toString())
        }
    }

    suspend fun findById(id: Long): User? = dbQuery { User.findById(id) }

    suspend fun findByIds(ids: Collection<Long>): Map<Long, User> = dbQuery {
        if (ids.isEmpty()) return@dbQuery emptyMap()
        User.find { UsersTable.id inList ids.distinct() }.associateBy { it.id.value }
    }

    suspend fun findByEmail(email: String): User? = dbQuery {
        User.find { UsersTable.email eq email }.singleOrNull()
    }

    suspend fun existsByEmail(email: String): Boolean = dbQuery {
        !User.find { UsersTable.email eq email }.empty()
    }

    suspend fun updateProfile(user: User, fullName: String, phone: String): Unit = dbQuery {
        user.fullName = fullName
        user.phone = phone
    }

    suspend fun updateEmail(user: User, email: String): Unit = dbQuery {
        user.email = email
    }

    suspend fun updatePassword(user: User, passwordHash: String): Unit = dbQuery {
        user.passwordHash = passwordHash
    }

    suspend fun updateAvatar(user: User, avatar: ByteArray): Unit = dbQuery {
        user.avatar = avatar
        user.avatarVersion = user.avatarVersion + 1
    }

    suspend fun clearAvatar(user: User): Unit = dbQuery {
        if (user.avatar != null) {
            user.avatar = null
            user.avatarVersion = user.avatarVersion + 1
        }
    }
}
