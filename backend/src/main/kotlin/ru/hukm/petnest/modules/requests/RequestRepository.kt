package ru.hukm.petnest.modules.requests

import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.dao.DaoEntityID
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import ru.hukm.petnest.modules.chats.ChatEvent
import ru.hukm.petnest.modules.chats.ChatEventBus
import ru.hukm.petnest.modules.chats.ChatRepository
import ru.hukm.petnest.modules.pets.PetsTable
import ru.hukm.petnest.modules.push.PendingSystemPush
import ru.hukm.petnest.modules.push.PushService
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.modules.users.UsersTable
import ru.hukm.petnest.plugins.database.dbQuery

data class StoredResponseEntry(
    val volunteerId: Long,
    val favorite: Boolean,
    val createdAt: Long,
)

object RequestRepository {
    private const val AUTO_COMPLETE_DELAY_MS = 3L * 24 * 60 * 60 * 1000

    suspend fun create(
        ownerId: Long,
        petId: Long,
        start: LocalDate,
        end: LocalDate,
        district: String,
        address: String,
        addressDetails: String,
        comment: String,
        lat: Double?,
        lon: Double?,
        format: CareFormat,
        visitsPerDay: Int,
    ): Request = dbQuery {
        Request.new {
            this.ownerId = DaoEntityID(ownerId, UsersTable)
            this.petId = DaoEntityID(petId, PetsTable)
            this.start = start
            this.end = end
            this.district = district
            this.address = address
            this.addressDetails = addressDetails
            this.comment = comment
            this.lat = lat
            this.lon = lon
            this.format = format
            this.visitsPerDay = visitsPerDay
        }
    }

    suspend fun findById(id: Long): Request? {
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        val result = dbQuery {
            Request.findById(id)?.also { finalizeExpired(listOf(it), notifyUsers, pushes) }
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
        return result
    }

    suspend fun findByOwner(ownerId: Long): List<Request> {
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        val result = dbQuery {
            Request.find { RequestsTable.ownerId eq ownerId }
                .toList()
                .sortedByDescending { it.id.value }
                .also { finalizeExpired(it, notifyUsers, pushes) }
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
        return result
    }

    suspend fun findForVolunteerFeed(volunteerId: Long, today: LocalDate): List<Request> {
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        val result = dbQuery {
            val respondedIds = RequestResponsesTable.selectAll()
                .where(RequestResponsesTable.volunteer eq volunteerId)
                .map { it[RequestResponsesTable.request].value }
            val openCondition = (RequestsTable.status eq RequestStatus.OPEN) and
                (RequestsTable.chosenVolunteerId.isNull()) and
                (RequestsTable.start greaterEq today)
            val mineCondition = if (respondedIds.isEmpty()) {
                RequestsTable.chosenVolunteerId eq volunteerId
            } else {
                (RequestsTable.chosenVolunteerId eq volunteerId) or (RequestsTable.id inList respondedIds)
            }
            Request.find {
                (RequestsTable.ownerId neq volunteerId) and (openCondition or mineCondition)
            }.toList()
                .sortedByDescending { it.id.value }
                .also { finalizeExpired(it, notifyUsers, pushes) }
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
        return result
    }

    suspend fun finalizeExpiredByIds(requestIds: Collection<Long>) {
        val unique = requestIds.distinct()
        if (unique.isEmpty()) return
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        dbQuery {
            val list = Request.find { RequestsTable.id inList unique }.toList()
            finalizeExpired(list, notifyUsers, pushes)
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
    }

    suspend fun update(
        request: Request,
        petId: Long,
        start: LocalDate,
        end: LocalDate,
        district: String,
        address: String,
        addressDetails: String,
        comment: String,
        lat: Double?,
        lon: Double?,
        format: CareFormat,
        visitsPerDay: Int,
        clearResponses: Boolean,
    ) = dbQuery {
        request.petId = DaoEntityID(petId, PetsTable)
        request.start = start
        request.end = end
        request.district = district
        request.address = address
        request.addressDetails = addressDetails
        request.comment = comment
        request.lat = lat
        request.lon = lon
        request.format = format
        request.visitsPerDay = visitsPerDay
        if (clearResponses) {
            RequestResponsesTable.deleteWhere { RequestResponsesTable.request eq request.id }
        }
    }

    suspend fun delete(request: Request) {
        val notifyUsers = LinkedHashSet<Long>()
        dbQuery {
            ChatRepository.deleteByRequestTx(request.id.value, notifyUsers)
            RequestResponsesTable.deleteWhere { RequestResponsesTable.request eq request.id }
            request.delete()
        }
        ChatEventBus.publish(notifyUsers)
    }

    suspend fun hasDateOverlap(
        ownerId: Long,
        petId: Long,
        start: LocalDate,
        end: LocalDate,
        excludeId: Long? = null,
    ): Boolean = dbQuery {
        Request.find {
            (RequestsTable.ownerId eq ownerId) and
                (RequestsTable.petId eq petId) and
                (RequestsTable.status neq RequestStatus.COMPLETED) and
                (RequestsTable.start lessEq end) and
                (RequestsTable.end greaterEq start)
        }.any { it.id.value != excludeId }
    }

    suspend fun hasActiveForPet(petId: Long): Boolean = dbQuery {
        !Request.find {
            (RequestsTable.petId eq petId) and (RequestsTable.status neq RequestStatus.COMPLETED)
        }.empty()
    }

    suspend fun hasAnyForPet(petId: Long): Boolean = dbQuery {
        !Request.find { RequestsTable.petId eq petId }.empty()
    }

    suspend fun respondedRequestIds(volunteerId: Long): List<Long> = dbQuery {
        RequestResponsesTable.selectAll()
            .where(RequestResponsesTable.volunteer eq volunteerId)
            .map { it[RequestResponsesTable.request].value }
    }

    suspend fun responsesByRequest(requestIds: Collection<Long>): Map<Long, List<StoredResponseEntry>> = dbQuery {
        val uniqueIds = requestIds.distinct()
        if (uniqueIds.isEmpty()) return@dbQuery emptyMap()
        RequestResponsesTable.selectAll()
            .where(RequestResponsesTable.request inList uniqueIds)
            .map {
                it[RequestResponsesTable.request].value to StoredResponseEntry(
                    volunteerId = it[RequestResponsesTable.volunteer].value,
                    favorite = it[RequestResponsesTable.favorite],
                    createdAt = it[RequestResponsesTable.createdAt],
                )
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, list) -> list.sortedBy { it.createdAt } }
    }

    suspend fun hasResponse(requestId: Long, volunteerId: Long): Boolean = dbQuery {
        !RequestResponsesTable.selectAll()
            .where((RequestResponsesTable.request eq requestId) and (RequestResponsesTable.volunteer eq volunteerId))
            .empty()
    }

    suspend fun addResponse(requestId: Long, volunteerId: Long) = dbQuery {
        val exists = !RequestResponsesTable.selectAll()
            .where((RequestResponsesTable.request eq requestId) and (RequestResponsesTable.volunteer eq volunteerId))
            .empty()
        if (!exists) {
            RequestResponsesTable.insert { row ->
                row[request] = requestId
                row[volunteer] = volunteerId
                row[favorite] = false
                row[createdAt] = System.currentTimeMillis()
            }
        }
    }

    suspend fun removeResponse(requestId: Long, volunteerId: Long) = dbQuery {
        RequestResponsesTable.deleteWhere {
            (RequestResponsesTable.request eq requestId) and (RequestResponsesTable.volunteer eq volunteerId)
        }
    }

    suspend fun chooseVolunteer(request: Request, volunteerId: Long?) {
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        dbQuery {
            val previousChosenId = request.chosenVolunteerId?.value
            request.chosenVolunteerId = volunteerId?.let { DaoEntityID(it, UsersTable) }
            request.status = if (volunteerId == null) RequestStatus.OPEN else RequestStatus.VOLUNTEER_CHOSEN
            if (previousChosenId != null && previousChosenId != volunteerId) {
                ChatRepository.postSystemEventTx(
                    requestId = request.id.value,
                    ownerId = request.ownerId.value,
                    volunteerId = previousChosenId,
                    actorUserId = request.ownerId.value,
                    actorRole = UserRole.OWNER,
                    event = ChatEvent.CHOICE_CANCELLED,
                    createIfMissing = false,
                    notifyUsers = notifyUsers,
                    pendingPushes = pushes,
                )
            }
            if (volunteerId != null && previousChosenId != volunteerId) {
                ChatRepository.postSystemEventTx(
                    requestId = request.id.value,
                    ownerId = request.ownerId.value,
                    volunteerId = volunteerId,
                    actorUserId = request.ownerId.value,
                    actorRole = UserRole.OWNER,
                    event = ChatEvent.VOLUNTEER_CHOSEN,
                    createIfMissing = true,
                    notifyUsers = notifyUsers,
                    pendingPushes = pushes,
                )
            }
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
    }

    suspend fun withdraw(request: Request, volunteerId: Long) {
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        dbQuery {
            RequestResponsesTable.deleteWhere {
                (RequestResponsesTable.request eq request.id) and (RequestResponsesTable.volunteer eq volunteerId)
            }
            request.chosenVolunteerId = null
            request.status = RequestStatus.OPEN
            ChatRepository.postSystemEventTx(
                requestId = request.id.value,
                ownerId = request.ownerId.value,
                volunteerId = volunteerId,
                actorUserId = volunteerId,
                actorRole = UserRole.VOLUNTEER,
                event = ChatEvent.VOLUNTEER_WITHDREW,
                createIfMissing = true,
                notifyUsers = notifyUsers,
                pendingPushes = pushes,
            )
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
    }

    suspend fun confirmCompletion(request: Request, isOwner: Boolean) {
        val notifyUsers = LinkedHashSet<Long>()
        val pushes = ArrayList<PendingSystemPush>()
        dbQuery {
            val wasCompleted = request.status == RequestStatus.COMPLETED
            if (isOwner) {
                request.ownerConfirmedCompletion = true
            } else {
                request.volunteerConfirmedCompletion = true
            }
            if (request.completionStartedAt == null) {
                request.completionStartedAt = System.currentTimeMillis()
            }
            if (!wasCompleted && request.ownerConfirmedCompletion && request.volunteerConfirmedCompletion) {
                request.status = RequestStatus.COMPLETED
                val chosenId = request.chosenVolunteerId?.value
                if (chosenId != null) {
                    ChatRepository.postSystemEventTx(
                        requestId = request.id.value,
                        ownerId = request.ownerId.value,
                        volunteerId = chosenId,
                        actorUserId = if (isOwner) request.ownerId.value else chosenId,
                        actorRole = if (isOwner) UserRole.OWNER else UserRole.VOLUNTEER,
                        event = ChatEvent.COMPLETED,
                        createIfMissing = true,
                        notifyUsers = notifyUsers,
                        pendingPushes = pushes,
                    )
                }
            }
        }
        ChatEventBus.publish(notifyUsers)
        pushes.forEach(PushService::notifyChatEvent)
    }

    suspend fun setFavorite(requestId: Long, volunteerId: Long, isFavorite: Boolean): Boolean = dbQuery {
        val updated = RequestResponsesTable.update({
            (RequestResponsesTable.request eq requestId) and (RequestResponsesTable.volunteer eq volunteerId)
        }) { row ->
            row[favorite] = isFavorite
        }
        updated > 0
    }

    private fun finalizeExpired(
        requests: List<Request>,
        notifyUsers: MutableSet<Long>,
        pendingPushes: MutableList<PendingSystemPush>,
    ) {
        val now = System.currentTimeMillis()
        requests.forEach { request ->
            val startedAt = request.completionStartedAt
            if (request.status == RequestStatus.VOLUNTEER_CHOSEN &&
                (request.ownerConfirmedCompletion || request.volunteerConfirmedCompletion) &&
                startedAt != null &&
                now - startedAt >= AUTO_COMPLETE_DELAY_MS
            ) {
                request.ownerConfirmedCompletion = true
                request.volunteerConfirmedCompletion = true
                request.status = RequestStatus.COMPLETED
                val chosenId = request.chosenVolunteerId?.value
                if (chosenId != null) {
                    ChatRepository.postSystemEventTx(
                        requestId = request.id.value,
                        ownerId = request.ownerId.value,
                        volunteerId = chosenId,
                        actorUserId = null,
                        actorRole = UserRole.OWNER,
                        event = ChatEvent.COMPLETED,
                        createIfMissing = false,
                        notifyUsers = notifyUsers,
                        pendingPushes = pendingPushes,
                    )
                }
            }
        }
    }
}
