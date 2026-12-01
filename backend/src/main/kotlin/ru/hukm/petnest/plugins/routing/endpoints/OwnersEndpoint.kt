package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.reviews.ReviewService
import ru.hukm.petnest.plugins.sessions.currentUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.useOwnersRoute() {
    route("/owners/{id}") {
        get {
            call.currentUserId()
            call.respond(ReviewService.getOwnerProfile(ownerId(call)))
        }

        get("/reviews") {
            call.currentUserId()
            call.respond(ReviewService.listByOwner(ownerId(call)))
        }
    }
}

private fun ownerId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id владельца"))
