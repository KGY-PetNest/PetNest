package ru.hukm.petnest.modules.volunteers

import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.Table
import ru.hukm.petnest.modules.requests.CareFormat
import ru.hukm.petnest.modules.users.UsersTable

@Serializable
enum class HomeConditionType {
    APARTMENT,
    HOUSE,
    YARD,
    WINDOW_NETS,
    NO_OTHER_PETS,
    HAS_OTHER_PETS,
    NO_KIDS,
    HAS_KIDS,
    SOMEONE_HOME,
    CAN_WALK,
    CAN_GIVE_MEDICATION
}

@Serializable
enum class AcceptedPet {
    CATS,
    SMALL_DOGS,
    LARGE_DOGS,
    RODENTS,
    BIRDS,
    OTHER
}

object VolunteerProfilesTable : Table("volunteer_profiles") {
    val userId = reference("user_id", UsersTable)
    val experience = varchar("experience", 100).default("")
    val about = varchar("about", 1000).default("")
    val homeConditionsOther = varchar("home_conditions_other", 200).default("")
    val acceptedPetsOther = varchar("accepted_pets_other", 200).default("")

    override val primaryKey = PrimaryKey(userId)
}

object VolunteerHomeConditionsTable : Table("volunteer_home_conditions") {
    val volunteer = reference("volunteer_id", UsersTable)
    val condition = enumerationByName("condition", 40, HomeConditionType::class)

    override val primaryKey = PrimaryKey(volunteer, condition)
}

object VolunteerAcceptedPetsTable : Table("volunteer_accepted_pets") {
    val volunteer = reference("volunteer_id", UsersTable)
    val pet = enumerationByName("pet", 30, AcceptedPet::class)

    override val primaryKey = PrimaryKey(volunteer, pet)
}

object VolunteerFormatsTable : Table("volunteer_formats") {
    val volunteer = reference("volunteer_id", UsersTable)
    val format = enumerationByName("format", 20, CareFormat::class)

    override val primaryKey = PrimaryKey(volunteer, format)
}
