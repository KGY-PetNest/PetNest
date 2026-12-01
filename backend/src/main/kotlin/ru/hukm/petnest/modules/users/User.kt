package ru.hukm.petnest.modules.users

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.dao.LongEntity
import org.jetbrains.exposed.v1.dao.LongEntityClass
import org.jetbrains.exposed.v1.datetime.date

object UsersTable : LongIdTable("users") {
    val fullName = varchar("full_name", 255)
    val phone = varchar("phone", 20)
    val email = varchar("email", 255).uniqueIndex()
    val passwordHash = varchar("password_hash", 100)
    val role = enumerationByName("role", 20, UserRole::class)
    val createdAt = date("created_at")
    val avatar = binary("avatar").nullable()
    val avatarVersion = long("avatar_version").default(0L)
}

class User(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<User>(UsersTable)

    var fullName by UsersTable.fullName
    var phone by UsersTable.phone
    var email by UsersTable.email
    var passwordHash by UsersTable.passwordHash
    var role by UsersTable.role
    var createdAt by UsersTable.createdAt
    var avatar by UsersTable.avatar
    var avatarVersion by UsersTable.avatarVersion
}

@Serializable
data class UserResponse(
    val id: Long,
    val fullName: String,
    val email: String,
    val phone: String,
    val role: UserRole,
    val createdAt: LocalDate,
    val hasAvatar: Boolean = false,
    val avatarVersion: Long = 0,
)

fun User.toResponse() = UserResponse(
    id = id.value,
    fullName = fullName,
    email = email,
    phone = phone,
    role = role,
    createdAt = createdAt,
    hasAvatar = avatar != null,
    avatarVersion = avatarVersion,
)
