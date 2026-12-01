package ru.hukm.petnest.modules.requests

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.serialization.Serializable
import ru.hukm.petnest.modules.pets.Pet
import ru.hukm.petnest.modules.pets.PetKind
import ru.hukm.petnest.modules.pets.PetRepository
import ru.hukm.petnest.modules.pets.PetTrait
import ru.hukm.petnest.modules.users.User
import ru.hukm.petnest.modules.users.UserRepository
import ru.hukm.petnest.modules.volunteers.VolunteerResponse
import ru.hukm.petnest.modules.volunteers.VolunteerService
import ru.hukm.petnest.plugins.statuspages.ConflictException
import ru.hukm.petnest.plugins.statuspages.ForbiddenException
import ru.hukm.petnest.plugins.statuspages.NotFoundException
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.requireValid

@Serializable
data class RequestCreateRequest(
    val petId: Long,
    val start: LocalDate,
    val end: LocalDate,
    val district: String = "",
    val address: String,
    val addressDetails: String = "",
    val comment: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val format: CareFormat = CareFormat.AT_VOLUNTEER,
    val visitsPerDay: Int = 2,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        val cleanAddress = address.trim()
        val cleanDistrict = district.trim()
        val cleanAddressDetails = addressDetails.trim()
        val cleanComment = comment.trim()
        if (start < todayDate()) add("Заявка не может начинаться в прошлом")
        if (end < start) add("Дата окончания должна быть не раньше даты начала")
        if (cleanAddress.isBlank() || cleanAddress.length > ADDRESS_MAX) add("Укажите адрес (до $ADDRESS_MAX символов)")
        if (cleanDistrict.length > DISTRICT_MAX) add("Район — до $DISTRICT_MAX символов")
        if (cleanAddressDetails.length > ADDRESS_DETAILS_MAX) add("Уточнение адреса — до $ADDRESS_DETAILS_MAX символов")
        if (cleanComment.length < COMMENT_MIN || cleanComment.length > COMMENT_MAX) add("Комментарий — от $COMMENT_MIN до $COMMENT_MAX символов")
        if (format == CareFormat.AT_OWNER && (visitsPerDay < 1 || visitsPerDay > 10)) add("Визитов в день — от 1 до 10")
    }

    companion object {
        private const val ADDRESS_MAX = 255
        private const val DISTRICT_MAX = 100
        private const val ADDRESS_DETAILS_MAX = 100
        private const val COMMENT_MIN = 10
        private const val COMMENT_MAX = 1000
    }
}

@Serializable
data class ChooseVolunteerRequest(
    val volunteerId: Long? = null,
)

@Serializable
data class RequestResponse(
    val id: Long,
    val petId: Long,
    val petName: String,
    val petAnimal: String,
    val petKind: PetKind,
    val petAge: Int,
    val petTraits: List<PetTrait>,
    val petTraitsOther: String,
    val petFeatures: String,
    val start: LocalDate,
    val end: LocalDate,
    val days: Int,
    val district: String,
    val address: String,
    val addressDetails: String,
    val comment: String,
    val lat: Double?,
    val lon: Double?,
    val format: CareFormat,
    val visitsPerDay: Int,
    val status: RequestStatus,
    val hasPhoto: Boolean,
    val photoVersion: Long = 0,
    val ownerName: String,
    val ownerPhone: String,
    val chosenVolunteerId: Long? = null,
    val chosenVolunteerName: String? = null,
    val ownerConfirmedCompletion: Boolean = false,
    val volunteerConfirmedCompletion: Boolean = false,
    val responderIds: List<Long> = emptyList(),
    val favoriteIds: List<Long> = emptyList(),
)

@Serializable
data class FeedResponse(
    val requests: List<RequestResponse>,
    val respondedIds: List<Long>,
)

object RequestService {
    suspend fun create(ownerId: Long, dto: RequestCreateRequest): RequestResponse {
        val pet = requireActiveOwnedPet(ownerId, dto.petId)
        if (RequestRepository.hasDateOverlap(ownerId, dto.petId, dto.start, dto.end)) {
            throw ConflictException("Даты пересекаются с другой вашей активной заявкой", "REQUEST_OVERLAP")
        }
        val request = RequestRepository.create(
            ownerId = ownerId,
            petId = dto.petId,
            start = dto.start,
            end = dto.end,
            district = dto.district.trim(),
            address = dto.address.trim(),
            addressDetails = dto.addressDetails.trim(),
            comment = dto.comment.trim(),
            lat = dto.lat,
            lon = dto.lon,
            format = dto.format,
            visitsPerDay = dto.visitsPerDay,
        )
        return mapSingleForOwner(request, pet, emptyList())
    }

    suspend fun list(ownerId: Long): List<RequestResponse> {
        val requests = RequestRepository.findByOwner(ownerId)
        return mapManyForOwner(requests, ownerId)
    }

    suspend fun get(ownerId: Long, requestId: Long): RequestResponse {
        val request = requireOwnedRequest(ownerId, requestId)
        val responses = RequestRepository.responsesByRequest(listOf(request.id.value))[request.id.value].orEmpty()
        return mapSingleForOwner(request, requirePet(request), responses)
    }

    suspend fun update(ownerId: Long, requestId: Long, dto: RequestCreateRequest): RequestResponse {
        val request = requireOwnedRequest(ownerId, requestId)
        if (request.status != RequestStatus.OPEN) {
            throw ConflictException("Заявку уже нельзя изменить", "REQUEST_CLOSED")
        }
        val pet = requireActiveOwnedPet(ownerId, dto.petId)
        if (RequestRepository.hasDateOverlap(ownerId, dto.petId, dto.start, dto.end, requestId)) {
            throw ConflictException("Даты пересекаются с другой вашей активной заявкой", "REQUEST_OVERLAP")
        }
        val termsChanged = request.petId.value != dto.petId ||
            request.start != dto.start ||
            request.end != dto.end ||
            request.format != dto.format
        RequestRepository.update(
            request = request,
            petId = dto.petId,
            start = dto.start,
            end = dto.end,
            district = dto.district.trim(),
            address = dto.address.trim(),
            addressDetails = dto.addressDetails.trim(),
            comment = dto.comment.trim(),
            lat = dto.lat,
            lon = dto.lon,
            format = dto.format,
            visitsPerDay = dto.visitsPerDay,
            clearResponses = termsChanged,
        )
        val responses = if (termsChanged) {
            emptyList()
        } else {
            RequestRepository.responsesByRequest(listOf(requestId))[requestId].orEmpty()
        }
        return mapSingleForOwner(request, pet, responses)
    }

    suspend fun delete(ownerId: Long, requestId: Long) {
        val request = requireOwnedRequest(ownerId, requestId)
        if (request.status != RequestStatus.OPEN) {
            throw ConflictException("Нельзя удалить заявку в текущем статусе", "REQUEST_CLOSED")
        }
        RequestRepository.delete(request)
    }

    suspend fun getResponses(ownerId: Long, requestId: Long): List<VolunteerResponse> {
        val request = requireOwnedRequest(ownerId, requestId)
        val entries = RequestRepository.responsesByRequest(listOf(requestId))[requestId].orEmpty()
        val chosenId = request.chosenVolunteerId?.value
        val orderedIds = buildList {
            entries.forEach { add(it.volunteerId) }
            if (chosenId != null && entries.none { it.volunteerId == chosenId }) {
                add(chosenId)
            }
        }
        if (orderedIds.isEmpty()) return emptyList()
        val usersById = UserRepository.findByIds(orderedIds)
        val orderedUsers = orderedIds.mapNotNull { usersById[it] }
        val visiblePhones = if (chosenId != null && request.status != RequestStatus.OPEN) {
            setOf(chosenId)
        } else {
            emptySet()
        }
        return VolunteerService.buildMany(orderedUsers, visiblePhones)
    }

    suspend fun chooseVolunteer(ownerId: Long, requestId: Long, dto: ChooseVolunteerRequest): RequestResponse {
        val request = requireOwnedRequest(ownerId, requestId)
        if (request.status == RequestStatus.COMPLETED ||
            request.ownerConfirmedCompletion ||
            request.volunteerConfirmedCompletion
        ) {
            throw ConflictException("Заявка или отклик уже изменились", "REQUEST_CLOSED")
        }
        val targetId = dto.volunteerId
        if (targetId != null) {
            if (request.start < todayDate()) {
                throw ConflictException("Нельзя выбрать волонтёра после даты начала", "REQUEST_CLOSED")
            }
            if (!RequestRepository.hasResponse(requestId, targetId)) {
                throw ConflictException("Волонтёр уже отменил отклик", "REQUEST_CLOSED")
            }
        }
        RequestRepository.chooseVolunteer(request, targetId)
        val responses = RequestRepository.responsesByRequest(listOf(requestId))[requestId].orEmpty()
        return mapSingleForOwner(request, requirePet(request), responses)
    }

    suspend fun confirmOwnerCompletion(ownerId: Long, requestId: Long): RequestResponse {
        val request = requireOwnedRequest(ownerId, requestId)
        if (request.status != RequestStatus.VOLUNTEER_CHOSEN || todayDate() < request.start) {
            throw ConflictException("Передержку пока нельзя завершить", "REQUEST_CLOSED")
        }
        RequestRepository.confirmCompletion(request, isOwner = true)
        val responses = RequestRepository.responsesByRequest(listOf(requestId))[requestId].orEmpty()
        return mapSingleForOwner(request, requirePet(request), responses)
    }

    suspend fun setFavorite(ownerId: Long, requestId: Long, volunteerId: Long, favorite: Boolean) {
        requireOwnedRequest(ownerId, requestId)
        if (!RequestRepository.setFavorite(requestId, volunteerId, favorite)) {
            throw NotFoundException("Отклик не найден")
        }
    }

    suspend fun feed(volunteerId: Long): FeedResponse {
        val today = todayDate()
        val requests = RequestRepository.findForVolunteerFeed(volunteerId, today)
        val respondedIds = RequestRepository.respondedRequestIds(volunteerId)
        val mapped = mapManyForVolunteer(requests, volunteerId)
        return FeedResponse(mapped, respondedIds)
    }

    suspend fun respond(volunteerId: Long, requestId: Long) {
        val request = RequestRepository.findById(requestId) ?: throw NotFoundException("Заявка не найдена")
        if (request.ownerId.value == volunteerId) {
            throw ForbiddenException("Нельзя откликаться на собственную заявку")
        }
        val acceptsResponses = request.status == RequestStatus.OPEN &&
            request.chosenVolunteerId == null &&
            request.start >= todayDate()
        if (!acceptsResponses) {
            throw ConflictException("Заявка больше не принимает отклики", "REQUEST_CLOSED")
        }
        RequestRepository.addResponse(requestId, volunteerId)
    }

    suspend fun cancelResponse(volunteerId: Long, requestId: Long) {
        val request = RequestRepository.findById(requestId) ?: throw NotFoundException("Заявка не найдена")
        if (request.chosenVolunteerId?.value == volunteerId) {
            throw ConflictException("Вы уже выбраны на передержку, используйте отказ", "REQUEST_CLOSED")
        }
        RequestRepository.removeResponse(requestId, volunteerId)
    }

    suspend fun withdraw(volunteerId: Long, requestId: Long): RequestResponse {
        val request = RequestRepository.findById(requestId) ?: throw NotFoundException("Заявка не найдена")
        if (request.chosenVolunteerId?.value != volunteerId ||
            request.status != RequestStatus.VOLUNTEER_CHOSEN ||
            request.ownerConfirmedCompletion ||
            request.volunteerConfirmedCompletion
        ) {
            throw ConflictException("Нельзя отказаться от передержки в текущем статусе", "REQUEST_CLOSED")
        }
        RequestRepository.withdraw(request, volunteerId)
        return mapSingleForVolunteer(request, requirePet(request), volunteerId)
    }

    suspend fun confirmVolunteerCompletion(volunteerId: Long, requestId: Long): RequestResponse {
        val request = RequestRepository.findById(requestId) ?: throw NotFoundException("Заявка не найдена")
        if (request.chosenVolunteerId?.value != volunteerId ||
            request.status != RequestStatus.VOLUNTEER_CHOSEN ||
            todayDate() < request.start
        ) {
            throw ConflictException("Передержку пока нельзя завершить", "REQUEST_CLOSED")
        }
        RequestRepository.confirmCompletion(request, isOwner = false)
        return mapSingleForVolunteer(request, requirePet(request), volunteerId)
    }

    private suspend fun mapSingleForOwner(
        request: Request,
        pet: Pet,
        responses: List<StoredResponseEntry>,
    ): RequestResponse {
        val traits = PetRepository.traitsOf(pet.id.value)
        val userIds = listOfNotNull(request.ownerId.value, request.chosenVolunteerId?.value)
        val users = UserRepository.findByIds(userIds)
        return toOwnerResponse(request, pet, traits, users, responses)
    }

    private suspend fun mapManyForOwner(requests: List<Request>, ownerId: Long): List<RequestResponse> {
        if (requests.isEmpty()) return emptyList()
        val petIds = requests.map { it.petId.value }.distinct()
        val requestIds = requests.map { it.id.value }
        val pets = PetRepository.findByIds(petIds)
        val traitsByPet = PetRepository.traitsOf(petIds)
        val responsesByReq = RequestRepository.responsesByRequest(requestIds)
        val userIds = buildList {
            add(ownerId)
            requests.forEach { req -> req.chosenVolunteerId?.value?.let { add(it) } }
        }
        val users = UserRepository.findByIds(userIds)
        return requests.map { req ->
            val pet = pets[req.petId.value] ?: throw NotFoundException("Питомец не найден")
            toOwnerResponse(
                request = req,
                pet = pet,
                traits = traitsByPet[pet.id.value].orEmpty(),
                users = users,
                responses = responsesByReq[req.id.value].orEmpty(),
            )
        }
    }

    private suspend fun mapSingleForVolunteer(
        request: Request,
        pet: Pet,
        volunteerId: Long,
    ): RequestResponse {
        val traits = PetRepository.traitsOf(pet.id.value)
        val owner = UserRepository.findById(request.ownerId.value)
        return toVolunteerResponse(request, pet, traits, owner, volunteerId)
    }

    private suspend fun mapManyForVolunteer(requests: List<Request>, volunteerId: Long): List<RequestResponse> {
        if (requests.isEmpty()) return emptyList()
        val petIds = requests.map { it.petId.value }.distinct()
        val ownerIds = requests.map { it.ownerId.value }.distinct()
        val pets = PetRepository.findByIds(petIds)
        val traitsByPet = PetRepository.traitsOf(petIds)
        val owners = UserRepository.findByIds(ownerIds)
        return requests.map { req ->
            val pet = pets[req.petId.value] ?: throw NotFoundException("Питомец не найден")
            val owner = owners[req.ownerId.value]
            toVolunteerResponse(req, pet, traitsByPet[pet.id.value].orEmpty(), owner, volunteerId)
        }
    }

    private suspend fun requireOwnedRequest(ownerId: Long, requestId: Long): Request {
        val request = RequestRepository.findById(requestId) ?: throw NotFoundException("Заявка не найдена")
        if (request.ownerId.value != ownerId) throw NotFoundException("Заявка не найдена")
        return request
    }

    private suspend fun requireActiveOwnedPet(ownerId: Long, petId: Long) =
        PetRepository.findActiveById(petId)?.takeIf { it.ownerId.value == ownerId }
            ?: throw NotFoundException("Питомец не найден")

    private suspend fun requirePet(request: Request) =
        PetRepository.findById(request.petId.value) ?: throw NotFoundException("Питомец не найден")

    private fun toOwnerResponse(
        request: Request,
        pet: Pet,
        traits: List<PetTrait>,
        users: Map<Long, User>,
        responses: List<StoredResponseEntry>,
    ): RequestResponse {
        val owner = users[request.ownerId.value]
        val chosenId = request.chosenVolunteerId?.value
        val chosenName = chosenId?.let { users[it]?.fullName }
        return toBaseResponse(
            request = request,
            pet = pet,
            traits = traits,
            address = request.address,
            addressDetails = request.addressDetails,
            ownerName = owner?.fullName.orEmpty(),
            ownerPhone = owner?.phone.orEmpty(),
            chosenVolunteerId = chosenId,
            chosenVolunteerName = chosenName,
            responderIds = responses.map { it.volunteerId },
            favoriteIds = responses.filter { it.favorite }.map { it.volunteerId },
        )
    }

    private fun toVolunteerResponse(
        request: Request,
        pet: Pet,
        traits: List<PetTrait>,
        owner: User?,
        viewerId: Long,
    ): RequestResponse {
        val chosenId = request.chosenVolunteerId?.value
        val isMine = chosenId == viewerId
        return toBaseResponse(
            request = request,
            pet = pet,
            traits = traits,
            address = if (isMine) request.address else approximateAddress(request.address),
            addressDetails = if (isMine) request.addressDetails else "",
            ownerName = owner?.fullName.orEmpty(),
            ownerPhone = if (isMine) owner?.phone.orEmpty() else "",
            chosenVolunteerId = chosenId,
            chosenVolunteerName = null,
            responderIds = emptyList(),
            favoriteIds = emptyList(),
        )
    }

    private fun toBaseResponse(
        request: Request,
        pet: Pet,
        traits: List<PetTrait>,
        address: String,
        addressDetails: String,
        ownerName: String,
        ownerPhone: String,
        chosenVolunteerId: Long?,
        chosenVolunteerName: String?,
        responderIds: List<Long>,
        favoriteIds: List<Long>,
    ) = RequestResponse(
        id = request.id.value,
        petId = request.petId.value,
        petName = pet.name,
        petAnimal = pet.animal,
        petKind = pet.kind,
        petAge = pet.age,
        petTraits = traits,
        petTraitsOther = pet.traitsOther,
        petFeatures = pet.features,
        start = request.start,
        end = request.end,
        days = maxOf(1, request.start.daysUntil(request.end) + 1),
        district = request.district,
        address = address,
        addressDetails = addressDetails,
        comment = request.comment,
        lat = request.lat,
        lon = request.lon,
        format = request.format,
        visitsPerDay = request.visitsPerDay,
        status = request.status,
        hasPhoto = pet.photo != null,
        photoVersion = pet.photoVersion,
        ownerName = ownerName,
        ownerPhone = ownerPhone,
        chosenVolunteerId = chosenVolunteerId,
        chosenVolunteerName = chosenVolunteerName,
        ownerConfirmedCompletion = request.ownerConfirmedCompletion,
        volunteerConfirmedCompletion = request.volunteerConfirmedCompletion,
        responderIds = responderIds,
        favoriteIds = favoriteIds,
    )

    private fun approximateAddress(address: String): String {
        val parts = address.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            .filterNot { it.equals("Россия", ignoreCase = true) }
        val firstWithNumber = parts.indexOfFirst { part -> part.any(Char::isDigit) }
        val kept = if (firstWithNumber > 0) parts.take(firstWithNumber) else parts.take(1)
        return kept.joinToString(", ").ifBlank { address.trim() }
    }
}

private fun todayDate(): LocalDate = LocalDate.parse(java.time.LocalDate.now().toString())
