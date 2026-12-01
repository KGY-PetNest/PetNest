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
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.pets.PetCreateRequest
import ru.hukm.petnest.modules.pets.PetService
import ru.hukm.petnest.plugins.sessions.currentUserId
import ru.hukm.petnest.plugins.sessions.requireOwnerUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.usePetsRoute() {
    route("/pets") {
        get {
            call.respond(PetService.list(call.requireOwnerUserId()))
        }

        post {
            val ownerId = call.requireOwnerUserId()
            val request = call.receive<PetCreateRequest>()
            call.respond(HttpStatusCode.Created, PetService.create(ownerId, request))
        }

        route("/{id}") {
            get {
                call.respond(PetService.get(call.requireOwnerUserId(), petId(call)))
            }

            get("/photo") {
                val (bytes, contentType) = PetService.getPhoto(call.currentUserId(), petId(call))
                call.respondBytes(bytes, ContentType.parse(contentType))
            }

            put {
                val ownerId = call.requireOwnerUserId()
                val request = call.receive<PetCreateRequest>()
                call.respond(PetService.update(ownerId, petId(call), request))
            }

            delete {
                PetService.delete(call.requireOwnerUserId(), petId(call))
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

private fun petId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id питомца"))
