package ru.hukm.petnest.plugins.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import ru.hukm.petnest.modules.chats.ChatAttachmentsTable
import ru.hukm.petnest.modules.chats.ChatMessagesTable
import ru.hukm.petnest.modules.chats.ChatReportsTable
import ru.hukm.petnest.modules.chats.ChatsTable
import ru.hukm.petnest.modules.pets.PetTraitsTable
import ru.hukm.petnest.modules.pets.PetsTable
import ru.hukm.petnest.modules.push.PushTokensTable
import ru.hukm.petnest.modules.requests.RequestResponsesTable
import ru.hukm.petnest.modules.requests.RequestsTable
import ru.hukm.petnest.modules.reviews.ReviewReportsTable
import ru.hukm.petnest.modules.reviews.ReviewsTable
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.modules.volunteers.VolunteerAcceptedPetsTable
import ru.hukm.petnest.modules.volunteers.VolunteerFormatsTable
import ru.hukm.petnest.modules.volunteers.VolunteerHomeConditionsTable
import ru.hukm.petnest.modules.volunteers.VolunteerProfilesTable

private val tables = arrayOf<Table>(
    UsersTable,
    PetsTable,
    PetTraitsTable,
    RequestsTable,
    RequestResponsesTable,
    VolunteerProfilesTable,
    VolunteerHomeConditionsTable,
    VolunteerAcceptedPetsTable,
    VolunteerFormatsTable,
    ReviewsTable,
    ReviewReportsTable,
    ChatsTable,
    ChatMessagesTable,
    ChatAttachmentsTable,
    ChatReportsTable,
    PushTokensTable,
)

fun Application.configureDatabase() {
    val config = environment.config
    val dataSource = HikariDataSource(HikariConfig().apply {
        jdbcUrl = config.property("database.url").getString()
        username = config.property("database.user").getString()
        password = System.getenv("POSTGRES_PASSWORD") ?: error("POSTGRES_PASSWORD не установлен")
        maximumPoolSize = 10
    })

    monitor.subscribe(ApplicationStopped) {
        dataSource.close()
    }

    Database.connect(dataSource)

    transaction {
        SchemaUtils.create(*tables)
        exec("ALTER TABLE users ADD COLUMN IF NOT EXISTS created_at DATE NOT NULL DEFAULT CURRENT_DATE")
        exec("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar BYTEA NULL")
        exec("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_version BIGINT NOT NULL DEFAULT 0")
        exec("ALTER TABLE pets ADD COLUMN IF NOT EXISTS photo_version BIGINT NOT NULL DEFAULT 0")
        exec("ALTER TABLE pets ADD COLUMN IF NOT EXISTS deleted BOOLEAN NOT NULL DEFAULT FALSE")
        exec("UPDATE pets SET photo_version = 1 WHERE photo IS NOT NULL AND photo_version = 0")
        exec("ALTER TABLE requests ADD COLUMN IF NOT EXISTS chosen_volunteer_id BIGINT NULL REFERENCES users(id)")
        exec("ALTER TABLE requests ADD COLUMN IF NOT EXISTS owner_confirmed_completion BOOLEAN NOT NULL DEFAULT FALSE")
        exec("ALTER TABLE requests ADD COLUMN IF NOT EXISTS volunteer_confirmed_completion BOOLEAN NOT NULL DEFAULT FALSE")
        exec("ALTER TABLE requests ADD COLUMN IF NOT EXISTS completion_started_at BIGINT NULL")
    }
}
