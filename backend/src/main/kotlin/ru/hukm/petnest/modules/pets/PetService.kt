package ru.hukm.petnest.modules.pets

import kotlinx.serialization.Serializable
import ru.hukm.petnest.modules.requests.RequestRepository
import ru.hukm.petnest.plugins.statuspages.ConflictException
import ru.hukm.petnest.plugins.statuspages.NotFoundException
import ru.hukm.petnest.plugins.validation.PhotoCodec
import ru.hukm.petnest.plugins.validation.Validatable
import ru.hukm.petnest.plugins.validation.requireValid
import java.util.Base64

@Serializable
data class PetCreateRequest(
    val name: String,
    val animal: String,
    val kind: PetKind,
    val age: Int,
    val noTraits: Boolean = false,
    val traits: List<PetTrait> = emptyList(),
    val traitsOther: String = "",
    val features: String,
    val photo: String? = null,
    val removePhoto: Boolean = false,
) : Validatable {
    init { requireValid() }

    override fun validate() = buildList {
        val cleanName = name.trim()
        val cleanAnimal = animal.trim()
        val cleanTraitsOther = traitsOther.trim()
        val cleanFeatures = features.trim()
        if (cleanName.isBlank() || cleanName.length > NAME_MAX) add("Укажите имя питомца (до $NAME_MAX символов)")
        if (cleanAnimal.isBlank() || cleanAnimal.length > ANIMAL_MAX) add("Укажите вид животного (до $ANIMAL_MAX символов)")
        if (age < 0 || age > 99) add("Возраст должен быть от 0 до 99 лет")
        if (!noTraits && traits.isEmpty() && cleanTraitsOther.isBlank()) add("Выберите особенности или отметьте «Без особенностей»")
        if (cleanTraitsOther.length > TRAITS_OTHER_MAX) add("Описание особенностей — до $TRAITS_OTHER_MAX символов")
        if (cleanFeatures.length < FEATURES_MIN || cleanFeatures.length > FEATURES_MAX) add("Описание особенностей ухода — от $FEATURES_MIN до $FEATURES_MAX символов")
    }

    companion object {
        private const val NAME_MAX = 60
        private const val ANIMAL_MAX = 40
        private const val TRAITS_OTHER_MAX = 200
        private const val FEATURES_MIN = 10
        private const val FEATURES_MAX = 1000
    }
}

@Serializable
data class PetResponse(
    val id: Long,
    val name: String,
    val animal: String,
    val kind: PetKind,
    val age: Int,
    val traits: List<PetTrait>,
    val traitsOther: String,
    val features: String,
    val hasPhoto: Boolean,
    val photoVersion: Long = 0,
)

@Serializable
data class PetDetailResponse(
    val id: Long,
    val name: String,
    val animal: String,
    val kind: PetKind,
    val age: Int,
    val traits: List<PetTrait>,
    val traitsOther: String,
    val features: String,
    val photo: String?,
    val photoContentType: String?,
    val hasPhoto: Boolean = photo != null,
    val photoVersion: Long = 0,
)

object PetService {
    suspend fun create(ownerId: Long, dto: PetCreateRequest): PetDetailResponse {
        val photo = dto.photo?.let(PhotoCodec::decodeBase64)
        val pet = PetRepository.create(
            ownerId = ownerId,
            name = dto.name.trim(),
            animal = dto.animal.trim(),
            kind = dto.kind,
            age = dto.age,
            traitsOther = if (dto.noTraits) "" else dto.traitsOther.trim(),
            features = dto.features.trim(),
            traits = if (dto.noTraits) emptyList() else dto.traits,
        )
        if (photo != null) PetRepository.updatePhoto(pet, photo)
        return toDetail(pet)
    }

    suspend fun list(ownerId: Long): List<PetResponse> {
        val pets = PetRepository.findByOwner(ownerId)
        val traitsByPet = PetRepository.traitsOf(pets.map { it.id.value })
        return pets.map { toResponse(it, traitsByPet[it.id.value].orEmpty()) }
    }

    suspend fun get(ownerId: Long, petId: Long): PetDetailResponse {
        return toDetail(requireOwnedPet(ownerId, petId))
    }

    suspend fun update(ownerId: Long, petId: Long, dto: PetCreateRequest): PetDetailResponse {
        val photo = dto.photo?.let(PhotoCodec::decodeBase64)
        val pet = requireOwnedPet(ownerId, petId)
        PetRepository.update(
            pet = pet,
            name = dto.name.trim(),
            animal = dto.animal.trim(),
            kind = dto.kind,
            age = dto.age,
            traitsOther = if (dto.noTraits) "" else dto.traitsOther.trim(),
            features = dto.features.trim(),
            traits = if (dto.noTraits) emptyList() else dto.traits,
        )
        when {
            photo != null -> PetRepository.updatePhoto(pet, photo)
            dto.removePhoto -> PetRepository.clearPhoto(pet)
        }
        return toDetail(pet)
    }

    suspend fun delete(ownerId: Long, petId: Long) {
        val pet = requireOwnedPet(ownerId, petId)
        if (RequestRepository.hasActiveForPet(pet.id.value)) {
            throw ConflictException("У питомца есть активная заявка", "PET_IN_USE")
        }
        if (RequestRepository.hasAnyForPet(pet.id.value)) {
            PetRepository.softDelete(pet)
        } else {
            PetRepository.delete(pet)
        }
    }

    suspend fun getPhoto(requesterId: Long, petId: Long): Pair<ByteArray, String> {
        val pet = PetRepository.findById(petId) ?: throw NotFoundException("Фото не найдено")
        if (pet.ownerId.value != requesterId && !RequestRepository.hasAnyForPet(petId)) {
            throw NotFoundException("Фото не найдено")
        }
        if (pet.deleted && !RequestRepository.hasAnyForPet(petId)) {
            throw NotFoundException("Фото не найдено")
        }
        val bytes = pet.photo ?: throw NotFoundException("Фото не найдено")
        val contentType = PhotoCodec.detectContentType(bytes) ?: throw NotFoundException("Фото не найдено")
        return bytes to contentType
    }

    private suspend fun requireOwnedPet(ownerId: Long, petId: Long): Pet {
        val pet = PetRepository.findActiveById(petId) ?: throw NotFoundException("Питомец не найден")
        if (pet.ownerId.value != ownerId) throw NotFoundException("Питомец не найден")
        return pet
    }

    private fun toResponse(pet: Pet, traits: List<PetTrait>) = PetResponse(
        id = pet.id.value,
        name = pet.name,
        animal = pet.animal,
        kind = pet.kind,
        age = pet.age,
        traits = traits,
        traitsOther = pet.traitsOther,
        features = pet.features,
        hasPhoto = pet.photo != null,
        photoVersion = pet.photoVersion,
    )

    private suspend fun toDetail(pet: Pet) = PetDetailResponse(
        id = pet.id.value,
        name = pet.name,
        animal = pet.animal,
        kind = pet.kind,
        age = pet.age,
        traits = PetRepository.traitsOf(pet.id.value),
        traitsOther = pet.traitsOther,
        features = pet.features,
        photo = pet.photo?.let { Base64.getEncoder().encodeToString(it) },
        photoContentType = pet.photo?.let(PhotoCodec::detectContentType),
        hasPhoto = pet.photo != null,
        photoVersion = pet.photoVersion,
    )
}
