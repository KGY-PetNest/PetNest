package ru.hukm.petnest.plugins.sessions

import io.ktor.server.application.ApplicationCall
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import ru.hukm.petnest.modules.users.UserRepository
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.plugins.statuspages.ForbiddenException
import ru.hukm.petnest.plugins.statuspages.UnauthorizedException

fun ApplicationCall.currentUserId(): Long =
    sessions.get<UserSession>()?.userId ?: throw UnauthorizedException("Требуется авторизация")

suspend fun ApplicationCall.requireRoleUserId(role: UserRole): Long {
    val userId = currentUserId()
    val user = UserRepository.findById(userId) ?: throw UnauthorizedException("Требуется авторизация")
    if (user.role != role) {
        throw ForbiddenException(
            if (role == UserRole.OWNER) "Доступно только владельцам" else "Доступно только волонтёрам"
        )
    }
    return userId
}

suspend fun ApplicationCall.requireOwnerUserId(): Long = requireRoleUserId(UserRole.OWNER)

suspend fun ApplicationCall.requireVolunteerUserId(): Long = requireRoleUserId(UserRole.VOLUNTEER)
