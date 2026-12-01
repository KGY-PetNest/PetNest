package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.requests.RequestService
import ru.hukm.petnest.plugins.sessions.requireVolunteerUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.useFeedRoute() {
    route("/feed") {
        get {
            call.respond(RequestService.feed(call.requireVolunteerUserId()))
        }

        route("/{id}") {
            post("/respond") {
                RequestService.respond(call.requireVolunteerUserId(), feedRequestId(call))
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/respond") {
                RequestService.cancelResponse(call.requireVolunteerUserId(), feedRequestId(call))
                call.respond(HttpStatusCode.NoContent)
            }

            post("/withdraw") {
                call.respond(RequestService.withdraw(call.requireVolunteerUserId(), feedRequestId(call)))
            }

            post("/complete") {
                call.respond(RequestService.confirmVolunteerCompletion(call.requireVolunteerUserId(), feedRequestId(call)))
            }
        }
    }
}

private fun feedRequestId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id заявки"))
