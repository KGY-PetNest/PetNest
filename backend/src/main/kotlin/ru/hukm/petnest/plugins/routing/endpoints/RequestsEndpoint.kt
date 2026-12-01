package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.requests.ChooseVolunteerRequest
import ru.hukm.petnest.modules.requests.RequestCreateRequest
import ru.hukm.petnest.modules.requests.RequestService
import ru.hukm.petnest.plugins.sessions.requireOwnerUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.useRequestsRoute() {
    route("/requests") {
        get {
            call.respond(RequestService.list(call.requireOwnerUserId()))
        }

        post {
            val ownerId = call.requireOwnerUserId()
            val request = call.receive<RequestCreateRequest>()
            call.respond(HttpStatusCode.Created, RequestService.create(ownerId, request))
        }

        route("/{id}") {
            get {
                call.respond(RequestService.get(call.requireOwnerUserId(), longParam(call, "id", "Некорректный id заявки")))
            }

            put {
                val ownerId = call.requireOwnerUserId()
                val request = call.receive<RequestCreateRequest>()
                call.respond(
                    RequestService.update(ownerId, longParam(call, "id", "Некорректный id заявки"), request)
                )
            }

            delete {
                RequestService.delete(call.requireOwnerUserId(), longParam(call, "id", "Некорректный id заявки"))
                call.respond(HttpStatusCode.NoContent)
            }

            get("/responses") {
                val ownerId = call.requireOwnerUserId()
                call.respond(
                    RequestService.getResponses(ownerId, longParam(call, "id", "Некорректный id заявки"))
                )
            }

            put("/chosen-volunteer") {
                val ownerId = call.requireOwnerUserId()
                val dto = call.receive<ChooseVolunteerRequest>()
                call.respond(
                    RequestService.chooseVolunteer(ownerId, longParam(call, "id", "Некорректный id заявки"), dto)
                )
            }

            post("/complete") {
                val ownerId = call.requireOwnerUserId()
                call.respond(
                    RequestService.confirmOwnerCompletion(ownerId, longParam(call, "id", "Некорректный id заявки"))
                )
            }

            route("/favorites/{volunteerId}") {
                put {
                    val ownerId = call.requireOwnerUserId()
                    RequestService.setFavorite(
                        ownerId = ownerId,
                        requestId = longParam(call, "id", "Некорректный id заявки"),
                        volunteerId = longParam(call, "volunteerId", "Некорректный id волонтёра"),
                        favorite = true,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }

                delete {
                    val ownerId = call.requireOwnerUserId()
                    RequestService.setFavorite(
                        ownerId = ownerId,
                        requestId = longParam(call, "id", "Некорректный id заявки"),
                        volunteerId = longParam(call, "volunteerId", "Некорректный id волонтёра"),
                        favorite = false,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}

private fun longParam(call: RoutingCall, name: String, message: String): Long =
    call.parameters[name]?.toLongOrNull() ?: throw ValidationException(listOf(message))
