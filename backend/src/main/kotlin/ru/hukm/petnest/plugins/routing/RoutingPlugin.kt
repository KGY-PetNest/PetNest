package ru.hukm.petnest.plugins.routing

import io.ktor.server.application.*
import io.ktor.server.routing.*
import ru.hukm.petnest.plugins.routing.endpoints.useChatsRoute
import ru.hukm.petnest.plugins.routing.endpoints.useFeedRoute
import ru.hukm.petnest.plugins.routing.endpoints.useOwnersRoute
import ru.hukm.petnest.plugins.routing.endpoints.usePetsRoute
import ru.hukm.petnest.plugins.routing.endpoints.usePushRoute
import ru.hukm.petnest.plugins.routing.endpoints.useRequestsRoute
import ru.hukm.petnest.plugins.routing.endpoints.useReviewsRoute
import ru.hukm.petnest.plugins.routing.endpoints.useUsersRoute
import ru.hukm.petnest.plugins.routing.endpoints.useVolunteersRoute

fun Application.configureRouting() {
    routing {
        useUsersRoute()
        usePetsRoute()
        useRequestsRoute()
        useFeedRoute()
        useVolunteersRoute()
        useReviewsRoute()
        useOwnersRoute()
        useChatsRoute()
        usePushRoute()
    }
}
