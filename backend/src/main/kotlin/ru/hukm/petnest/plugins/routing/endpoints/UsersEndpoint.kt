package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import ru.hukm.petnest.modules.users.AvatarUpdateRequest
import ru.hukm.petnest.modules.users.PasswordResetCompleteRequest
import ru.hukm.petnest.modules.users.PasswordResetConfirmRequest
import ru.hukm.petnest.modules.users.PasswordResetRequest
import ru.hukm.petnest.modules.users.UserConfirmRequest
import ru.hukm.petnest.modules.users.UserEmailChangeRequest
import ru.hukm.petnest.modules.users.UserLoginRequest
import ru.hukm.petnest.modules.users.UserPasswordChangeRequest
import ru.hukm.petnest.modules.users.UserProfileUpdateRequest
import ru.hukm.petnest.modules.users.UserRegisterRequest
import ru.hukm.petnest.modules.users.UserResendRequest
import ru.hukm.petnest.modules.users.UserService
import ru.hukm.petnest.modules.users.toResponse
import ru.hukm.petnest.plugins.sessions.UserSession
import ru.hukm.petnest.plugins.sessions.currentUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.useUsersRoute() {
    route("/users") {
        get("/me") {
            call.respond(UserService.me(call.currentUserId()))
        }

        patch("/me") {
            val request = call.receive<UserProfileUpdateRequest>()
            call.respond(UserService.updateProfile(call.currentUserId(), request))
        }

        put("/me/avatar") {
            val request = call.receive<AvatarUpdateRequest>()
            call.respond(UserService.updateAvatar(call.currentUserId(), request))
        }

        delete("/me/avatar") {
            call.respond(UserService.clearAvatar(call.currentUserId()))
        }

        get("/{id}/avatar") {
            call.currentUserId()
            val (bytes, contentType) = UserService.getAvatar(userId(call))
            call.respondBytes(bytes, ContentType.parse(contentType))
        }

        put("/email") {
            val request = call.receive<UserEmailChangeRequest>()
            call.respond(UserService.changeEmail(call.currentUserId(), request))
        }

        post("/register") {
            val request = call.receive<UserRegisterRequest>()
            UserService.register(request)
            call.respond(HttpStatusCode.Accepted)
        }

        post("/register/resend") {
            val request = call.receive<UserResendRequest>()
            UserService.resendRegistration(request)
            call.respond(HttpStatusCode.Accepted)
        }

        post("/register/confirm") {
            val request = call.receive<UserConfirmRequest>()
            val user = UserService.confirm(request)
            call.sessions.set(UserSession(user.id.value))
            call.respond(HttpStatusCode.Created, user.toResponse())
        }

        post("/login") {
            val request = call.receive<UserLoginRequest>()
            val user = UserService.login(request)
            call.sessions.set(UserSession(user.id.value))
            call.respond(HttpStatusCode.OK)
        }

        post("/logout") {
            call.sessions.clear<UserSession>()
            call.respond(HttpStatusCode.NoContent)
        }

        post("/password/change") {
            val request = call.receive<UserPasswordChangeRequest>()
            UserService.changePassword(call.currentUserId(), request)
            call.respond(HttpStatusCode.NoContent)
        }

        post("/password/reset/request") {
            val request = call.receive<PasswordResetRequest>()
            UserService.requestPasswordReset(request)
            call.respond(HttpStatusCode.Accepted)
        }

        post("/password/reset/confirm") {
            val request = call.receive<PasswordResetConfirmRequest>()
            call.respond(UserService.confirmPasswordReset(request))
        }

        post("/password/reset") {
            val request = call.receive<PasswordResetCompleteRequest>()
            UserService.resetPassword(request)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun userId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id пользователя"))
