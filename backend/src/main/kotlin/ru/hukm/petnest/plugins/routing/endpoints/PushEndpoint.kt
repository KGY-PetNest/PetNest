package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.push.PushService
import ru.hukm.petnest.modules.push.PushTokenRequest
import ru.hukm.petnest.plugins.sessions.currentUserId

fun Route.usePushRoute() {
    route("/push") {
        put("/token") {
            val userId = call.currentUserId()
            val dto = call.receive<PushTokenRequest>()
            PushService.registerToken(userId, dto)
            call.respond(HttpStatusCode.NoContent)
        }

        delete("/token") {
            val userId = call.currentUserId()
            val token = call.request.queryParameters["token"]
            PushService.unregister(userId, token)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}
