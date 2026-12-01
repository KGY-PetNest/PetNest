package ru.hukm.petnest.modules.volunteers

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import ru.hukm.petnest.modules.requests.CareFormat
import ru.hukm.petnest.modules.users.User
import ru.hukm.petnest.modules.users.UserRepository
import ru.hukm.petnest.modules.users.UserRole
import ru.hukm.petnest.plugins.statuspages.NotFoundException
import ru.hukm.petnest.plugins.statuspages.UnauthorizedException
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.requireValid

@Serializable
data class VolunteerProfileUpdateRequest(
    val experience: String,
    val about: String,
    val formats: List<CareFormat>,
    val homeConditions: List<HomeConditionType> = emptyList(),
    val homeConditionsOther: String = "",
    val acceptedPets: List<AcceptedPet>,
    val acceptedPetsOther: String = "",
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        val cleanExperience = experience.trim()
        val cleanAbout = about.trim()
        val cleanHomeOther = homeConditionsOther.trim()
        val cleanAcceptedOther = acceptedPetsOther.trim()
        if (cleanExperience.isBlank() || cleanExperience.length > EXPERIENCE_MAX) {
            add("Укажите опыт с животными (до $EXPERIENCE_MAX символов)")
        }
        if (cleanAbout.length < ABOUT_MIN || cleanAbout.length > ABOUT_MAX) {
            add("Расскажите о себе — от $ABOUT_MIN до $ABOUT_MAX символов")
        }
        if (formats.isEmpty()) add("Выберите хотя бы один формат передержки")
        if (cleanHomeOther.length > OTHER_MAX) add("Дополнительные условия — до $OTHER_MAX символов")
        if (acceptedPets.isEmpty()) add("Выберите, с кем готовы сидеть")
        if (AcceptedPet.OTHER in acceptedPets && cleanAcceptedOther.isBlank()) {
            add("Уточните, каких других питомцев принимаете")
        }
        if (cleanAcceptedOther.length > OTHER_MAX) add("Описание других питомцев — до $OTHER_MAX символов")
    }

    companion object {
        private const val EXPERIENCE_MAX = 100
        private const val ABOUT_MIN = 10
        private const val ABOUT_MAX = 1000
        private const val OTHER_MAX = 200
    }
}

@Serializable
data class VolunteerResponse(
    val id: Long,
    val name: String,
    val experience: String,
    val about: String,
    val homeConditions: List<HomeConditionType>,
    val acceptedPets: List<AcceptedPet>,
    val phone: String,
    val completedCount: Int,
    val joinedAt: LocalDate,
    val formats: List<CareFormat>,
    val homeConditionsOther: String,
    val acceptedPetsOther: String,
    val hasAvatar: Boolean = false,
    val avatarVersion: Long = 0,
)

object VolunteerService {
    suspend fun getMe(volunteerId: Long): VolunteerResponse {
        val user = UserRepository.findById(volunteerId)
            ?: throw UnauthorizedException("Требуется авторизация")
        return buildMany(listOf(user), setOf(volunteerId)).single()
    }

    suspend fun updateMe(volunteerId: Long, dto: VolunteerProfileUpdateRequest): VolunteerResponse {
        val atVolunteer = CareFormat.AT_VOLUNTEER in dto.formats
        VolunteerRepository.upsert(
            userId = volunteerId,
            experience = dto.experience.trim(),
            about = dto.about.trim(),
            homeConditionsOther = if (atVolunteer) dto.homeConditionsOther.trim() else "",
            acceptedPetsOther = if (AcceptedPet.OTHER in dto.acceptedPets) dto.acceptedPetsOther.trim() else "",
            homeConditions = if (atVolunteer) dto.homeConditions else emptyList(),
            acceptedPets = dto.acceptedPets,
            formats = dto.formats,
        )
        return getMe(volunteerId)
    }

    suspend fun getById(requesterId: Long, volunteerId: Long): VolunteerResponse {
        val user = UserRepository.findById(volunteerId)
            ?: throw NotFoundException("Волонтёр не найден")
        if (user.role != UserRole.VOLUNTEER) {
            throw NotFoundException("Волонтёр не найден")
        }
        val showPhone = requesterId == volunteerId || VolunteerRepository.hasChosenRelation(requesterId, volunteerId)
        val visiblePhones = if (showPhone) setOf(volunteerId) else emptySet()
        return buildMany(listOf(user), visiblePhones).single()
    }

    suspend fun buildMany(
        users: List<User>,
        visiblePhoneIds: Set<Long>,
    ): List<VolunteerResponse> {
        if (users.isEmpty()) return emptyList()
        val ids = users.map { it.id.value }
        val details = VolunteerRepository.detailsOf(ids)
        val completedCounts = VolunteerRepository.completedCountsOf(ids)
        return users.map { user ->
            val id = user.id.value
            val info = details[id] ?: StoredVolunteerDetails()
            VolunteerResponse(
                id = id,
                name = user.fullName,
                experience = info.experience,
                about = info.about,
                homeConditions = info.homeConditions,
                acceptedPets = info.acceptedPets,
                phone = if (id in visiblePhoneIds) user.phone else "",
                completedCount = completedCounts[id] ?: 0,
                joinedAt = user.createdAt,
                formats = info.formats,
                homeConditionsOther = info.homeConditionsOther,
                acceptedPetsOther = info.acceptedPetsOther,
                hasAvatar = user.avatar != null,
                avatarVersion = user.avatarVersion,
            )
        }
    }
}
