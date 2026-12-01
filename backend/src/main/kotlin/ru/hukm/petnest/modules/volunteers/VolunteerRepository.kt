package ru.hukm.petnest.modules.volunteers

import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert
import ru.hukm.petnest.modules.requests.CareFormat
import ru.hukm.petnest.modules.requests.Request
import ru.hukm.petnest.modules.requests.RequestStatus
import ru.hukm.petnest.modules.requests.RequestsTable
import ru.hukm.petnest.plugins.database.dbQuery

data class StoredVolunteerDetails(
    val experience: String = "",
    val about: String = "",
    val homeConditionsOther: String = "",
    val acceptedPetsOther: String = "",
    val homeConditions: List<HomeConditionType> = emptyList(),
    val acceptedPets: List<AcceptedPet> = emptyList(),
    val formats: List<CareFormat> = CareFormat.entries,
)

object VolunteerRepository {
    suspend fun upsert(
        userId: Long,
        experience: String,
        about: String,
        homeConditionsOther: String,
        acceptedPetsOther: String,
        homeConditions: List<HomeConditionType>,
        acceptedPets: List<AcceptedPet>,
        formats: List<CareFormat>,
    ) = dbQuery {
        VolunteerProfilesTable.upsert(VolunteerProfilesTable.userId) { row ->
            row[VolunteerProfilesTable.userId] = userId
            row[VolunteerProfilesTable.experience] = experience
            row[VolunteerProfilesTable.about] = about
            row[VolunteerProfilesTable.homeConditionsOther] = homeConditionsOther
            row[VolunteerProfilesTable.acceptedPetsOther] = acceptedPetsOther
        }
        VolunteerHomeConditionsTable.deleteWhere { VolunteerHomeConditionsTable.volunteer eq userId }
        homeConditions.distinct().forEach { item ->
            VolunteerHomeConditionsTable.insert { row ->
                row[volunteer] = userId
                row[condition] = item
            }
        }
        VolunteerAcceptedPetsTable.deleteWhere { VolunteerAcceptedPetsTable.volunteer eq userId }
        acceptedPets.distinct().forEach { item ->
            VolunteerAcceptedPetsTable.insert { row ->
                row[volunteer] = userId
                row[pet] = item
            }
        }
        VolunteerFormatsTable.deleteWhere { VolunteerFormatsTable.volunteer eq userId }
        formats.distinct().forEach { item ->
            VolunteerFormatsTable.insert { row ->
                row[volunteer] = userId
                row[format] = item
            }
        }
    }

    suspend fun detailsOf(userIds: Collection<Long>): Map<Long, StoredVolunteerDetails> = dbQuery {
        val uniqueIds = userIds.distinct()
        if (uniqueIds.isEmpty()) return@dbQuery emptyMap()

        val base = VolunteerProfilesTable.selectAll()
            .where(VolunteerProfilesTable.userId inList uniqueIds)
            .associateBy { it[VolunteerProfilesTable.userId].value }
        val conditions = VolunteerHomeConditionsTable.selectAll()
            .where(VolunteerHomeConditionsTable.volunteer inList uniqueIds)
            .groupBy({ it[VolunteerHomeConditionsTable.volunteer].value }, { it[VolunteerHomeConditionsTable.condition] })
        val accepted = VolunteerAcceptedPetsTable.selectAll()
            .where(VolunteerAcceptedPetsTable.volunteer inList uniqueIds)
            .groupBy({ it[VolunteerAcceptedPetsTable.volunteer].value }, { it[VolunteerAcceptedPetsTable.pet] })
        val formats = VolunteerFormatsTable.selectAll()
            .where(VolunteerFormatsTable.volunteer inList uniqueIds)
            .groupBy({ it[VolunteerFormatsTable.volunteer].value }, { it[VolunteerFormatsTable.format] })

        uniqueIds.associateWith { id ->
            val row = base[id]
            val userFormats = formats[id].orEmpty()
            StoredVolunteerDetails(
                experience = row?.get(VolunteerProfilesTable.experience).orEmpty(),
                about = row?.get(VolunteerProfilesTable.about).orEmpty(),
                homeConditionsOther = row?.get(VolunteerProfilesTable.homeConditionsOther).orEmpty(),
                acceptedPetsOther = row?.get(VolunteerProfilesTable.acceptedPetsOther).orEmpty(),
                homeConditions = conditions[id].orEmpty(),
                acceptedPets = accepted[id].orEmpty(),
                formats = if (row != null) userFormats else CareFormat.entries,
            )
        }
    }

    suspend fun completedCountsOf(volunteerIds: Collection<Long>): Map<Long, Int> = dbQuery {
        val uniqueIds = volunteerIds.distinct()
        if (uniqueIds.isEmpty()) return@dbQuery emptyMap()
        Request.find {
            (RequestsTable.chosenVolunteerId inList uniqueIds) and (RequestsTable.status eq RequestStatus.COMPLETED)
        }.groupingBy { it.chosenVolunteerId!!.value }.eachCount()
    }

    suspend fun hasChosenRelation(ownerId: Long, volunteerId: Long): Boolean = dbQuery {
        !Request.find {
            (RequestsTable.ownerId eq ownerId) and
                (RequestsTable.chosenVolunteerId eq volunteerId) and
                (RequestsTable.status neq RequestStatus.OPEN)
        }.empty()
    }
}
