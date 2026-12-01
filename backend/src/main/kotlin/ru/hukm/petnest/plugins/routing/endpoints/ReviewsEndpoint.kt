package ru.hukm.petnest.plugins.routing.endpoints

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import ru.hukm.petnest.modules.reviews.ReviewCreateRequest
import ru.hukm.petnest.modules.reviews.ReviewReportRequest
import ru.hukm.petnest.modules.reviews.ReviewService
import ru.hukm.petnest.plugins.sessions.currentUserId
import ru.hukm.petnest.plugins.sessions.requireOwnerUserId
import ru.hukm.petnest.plugins.validation.ValidationException

fun Route.useReviewsRoute() {
    route("/reviews") {
        get("/mine") {
            call.respond(ReviewService.listMine(call.currentUserId()))
        }

        post {
            val ownerId = call.requireOwnerUserId()
            val request = call.receive<ReviewCreateRequest>()
            call.respond(HttpStatusCode.Created, ReviewService.create(ownerId, request))
        }

        post("/{id}/report") {
            val userId = call.currentUserId()
            val request = call.receive<ReviewReportRequest>()
            ReviewService.report(userId, reviewId(call), request)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun reviewId(call: RoutingCall): Long =
    call.parameters["id"]?.toLongOrNull() ?: throw ValidationException(listOf("Некорректный id отзыва"))
