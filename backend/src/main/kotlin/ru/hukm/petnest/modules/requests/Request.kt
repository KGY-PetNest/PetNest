package ru.hukm.petnest.modules.requests

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.dao.LongEntity
import org.jetbrains.exposed.v1.dao.LongEntityClass
import org.jetbrains.exposed.v1.datetime.date
import ru.hukm.petnest.modules.pets.PetsTable
import ru.hukm.petnest.modules.users.UsersTable

@Serializable
enum class CareFormat {
    AT_VOLUNTEER, AT_OWNER
}

@Serializable
enum class RequestStatus {
    OPEN, VOLUNTEER_CHOSEN, COMPLETED
}

object RequestsTable : LongIdTable("requests") {
    val ownerId = reference("owner_id", UsersTable)
    val petId = reference("pet_id", PetsTable)
    val start = date("start")
    val end = date("end")
    val district = varchar("district", 100).default("")
    val address = varchar("address", 255)
    val addressDetails = varchar("address_details", 100).default("")
    val comment = varchar("comment", 1000)
    val lat = double("lat").nullable()
    val lon = double("lon").nullable()
    val format = enumerationByName("format", 20, CareFormat::class)
    val visitsPerDay = integer("visits_per_day").default(2)
    val status = enumerationByName("status", 20, RequestStatus::class).default(RequestStatus.OPEN)
    val chosenVolunteerId = reference("chosen_volunteer_id", UsersTable).nullable()
    val ownerConfirmedCompletion = bool("owner_confirmed_completion").default(false)
    val volunteerConfirmedCompletion = bool("volunteer_confirmed_completion").default(false)
    val completionStartedAt = long("completion_started_at").nullable()
}

object RequestResponsesTable : Table("request_responses") {
    val request = reference("request_id", RequestsTable)
    val volunteer = reference("volunteer_id", UsersTable)
    val favorite = bool("favorite").default(false)
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(request, volunteer)
}

class Request(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<Request>(RequestsTable)

    var ownerId by RequestsTable.ownerId
    var petId by RequestsTable.petId
    var start by RequestsTable.start
    var end by RequestsTable.end
    var district by RequestsTable.district
    var address by RequestsTable.address
    var addressDetails by RequestsTable.addressDetails
    var comment by RequestsTable.comment
    var lat by RequestsTable.lat
    var lon by RequestsTable.lon
    var format by RequestsTable.format
    var visitsPerDay by RequestsTable.visitsPerDay
    var status by RequestsTable.status
    var chosenVolunteerId by RequestsTable.chosenVolunteerId
    var ownerConfirmedCompletion by RequestsTable.ownerConfirmedCompletion
    var volunteerConfirmedCompletion by RequestsTable.volunteerConfirmedCompletion
    var completionStartedAt by RequestsTable.completionStartedAt
}
