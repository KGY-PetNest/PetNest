package ru.hukm.petnest

import io.ktor.server.application.*
import ru.hukm.petnest.modules.push.PushService
import ru.hukm.petnest.plugins.database.configureDatabase
import ru.hukm.petnest.plugins.logging.configureLogging
import ru.hukm.petnest.plugins.mail.configureMail
import ru.hukm.petnest.plugins.metrics.configureMetrics
import ru.hukm.petnest.plugins.ratelimit.configureRateLimit
import ru.hukm.petnest.plugins.redis.configureRedis
import ru.hukm.petnest.plugins.routing.configureRouting
import ru.hukm.petnest.plugins.serialization.configureSerialization
import ru.hukm.petnest.plugins.sessions.configureSessions
import ru.hukm.petnest.plugins.statuspages.configureStatusPages

fun Application.module() {
    PushService.configure(environment.config.propertyOrNull("fcm.credentialsPath")?.getString())
    configureDatabase()
    configureRedis()
    configureSessions()
    configureMail()
    configureMetrics()
    configureSerialization()
    configureStatusPages()
    configureRouting()
    configureRateLimit()
    configureLogging()
}
