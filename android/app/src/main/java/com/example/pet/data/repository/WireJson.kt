package com.example.pet.data.repository

import com.example.pet.data.Pet
import com.example.pet.data.PetRequest
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

fun <T : Enum<T>> T.toWireName(): String = buildString {
    name.forEachIndexed { index, ch ->
        if (index > 0 && ch.isUpperCase()) append('_')
        append(ch.uppercaseChar())
    }
}

inline fun <reified T : Enum<T>> parseWireEnum(raw: String): T {
    val normalized = raw.trim().replace("_", "")
    return enumValues<T>().firstOrNull { it.name.equals(normalized, ignoreCase = true) }
        ?: throw IllegalArgumentException("Unknown ${T::class.java.simpleName.lowercase(Locale.ROOT)}: $raw")
}

fun JSONObject.optStringOrEmpty(key: String): String =
    if (isNull(key)) "" else optString(key, "")

fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }

fun JSONArray.toStringList(): List<String> =
    (0 until length()).map { getString(it) }

internal fun PetRequest.withSyncedPet(pet: Pet): PetRequest = copy(
    title = pet.name,
    petInfo = pet.info,
    kind = pet.kind,
    traits = pet.traits,
    traitsOther = pet.traitsOther,
    features = pet.features,
    petPhotoUri = pet.photoUri
)
