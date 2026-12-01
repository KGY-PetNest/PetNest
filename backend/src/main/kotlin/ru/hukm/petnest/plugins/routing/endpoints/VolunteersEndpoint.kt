package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.reviews.ReviewService
import ru.hukm.petnest.modules.volunteers.VolunteerProfileUpdateRequest
import ru.hukm.petnest.modules.volunteers.VolunteerService
import ru.hukm.petnest.plugins.sessions.currentUserId
import ru.hukm.petnest.plugins.sessions.requireVolunteerUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.useVolunteersRoute() {
    route("/volunteers") {
        get("/me") {
            call.respond(VolunteerService.getMe(call.requireVolunteerUserId()))
        }

        put("/me") {
            val volunteerId = call.requireVolunteerUserId()
            val request = call.receive<VolunteerProfileUpdateRequest>()
            call.respond(VolunteerService.updateMe(volunteerId, request))
        }

        route("/{id}") {
            get {
                val userId = call.currentUserId()
                call.respond(VolunteerService.getById(userId, volunteerId(call)))
            }

            get("/reviews") {
                call.currentUserId()
                call.respond(ReviewService.listByVolunteer(volunteerId(call)))
            }
        }
    }
}

private fun volunteerId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id волонтёра"))
