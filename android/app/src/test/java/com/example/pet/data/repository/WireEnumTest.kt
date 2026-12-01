package com.example.pet.data.repository

import com.example.pet.data.AcceptedPet
import com.example.pet.data.AttachmentKind
import com.example.pet.data.CareFormat
import com.example.pet.data.ChatEvent
import com.example.pet.data.HomeConditionType
import com.example.pet.data.PetKind
import com.example.pet.data.PetTrait
import com.example.pet.data.ReportReason
import com.example.pet.data.RequestStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class WireEnumTest {
    @Test
    fun `all PetKind entries round trip cleanly`() {
        val expected = mapOf(
            PetKind.Cat to "CAT",
            PetKind.Dog to "DOG",
            PetKind.Rodent to "RODENT",
            PetKind.Bird to "BIRD",
            PetKind.Other to "OTHER"
        )
        PetKind.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expected[entry], wire)
            assertEquals(entry, parseWireEnum<PetKind>(wire))
        }
    }

    @Test
    fun `all PetTrait entries round trip cleanly`() {
        val expected = mapOf(
            PetTrait.Medication to "MEDICATION",
            PetTrait.SpecialDiet to "SPECIAL_DIET",
            PetTrait.Allergy to "ALLERGY",
            PetTrait.Senior to "SENIOR",
            PetTrait.NotNeutered to "NOT_NEUTERED",
            PetTrait.NeedsWalks to "NEEDS_WALKS",
            PetTrait.NotHouseTrained to "NOT_HOUSE_TRAINED",
            PetTrait.CantBeAlone to "CANT_BE_ALONE",
            PetTrait.Calm to "CALM",
            PetTrait.Active to "ACTIVE",
            PetTrait.FearsNoise to "FEARS_NOISE",
            PetTrait.MayBite to "MAY_BITE",
            PetTrait.NotFriendlyWithAnimals to "NOT_FRIENDLY_WITH_ANIMALS",
            PetTrait.NotGoodWithKids to "NOT_GOOD_WITH_KIDS"
        )
        PetTrait.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expected[entry], wire)
            assertEquals(entry, parseWireEnum<PetTrait>(wire))
        }
    }

    @Test
    fun `all CareFormat and RequestStatus entries round trip cleanly`() {
        CareFormat.entries.forEach { entry ->
            assertEquals(entry, parseWireEnum<CareFormat>(entry.toWireName()))
        }
        RequestStatus.entries.forEach { entry ->
            assertEquals(entry, parseWireEnum<RequestStatus>(entry.toWireName()))
        }
        assertEquals("AT_VOLUNTEER", CareFormat.AtVolunteer.toWireName())
        assertEquals("AT_OWNER", CareFormat.AtOwner.toWireName())
        assertEquals("VOLUNTEER_CHOSEN", RequestStatus.VolunteerChosen.toWireName())
    }

    @Test
    fun `all HomeConditionType and AcceptedPet entries round trip cleanly`() {
        val expectedHome = mapOf(
            HomeConditionType.Apartment to "APARTMENT",
            HomeConditionType.House to "HOUSE",
            HomeConditionType.Yard to "YARD",
            HomeConditionType.WindowNets to "WINDOW_NETS",
            HomeConditionType.NoOtherPets to "NO_OTHER_PETS",
            HomeConditionType.HasOtherPets to "HAS_OTHER_PETS",
            HomeConditionType.NoKids to "NO_KIDS",
            HomeConditionType.HasKids to "HAS_KIDS",
            HomeConditionType.SomeoneHome to "SOMEONE_HOME",
            HomeConditionType.CanWalk to "CAN_WALK",
            HomeConditionType.CanGiveMedication to "CAN_GIVE_MEDICATION"
        )
        HomeConditionType.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expectedHome[entry], wire)
            assertEquals(entry, parseWireEnum<HomeConditionType>(wire))
        }

        val expectedAccepted = mapOf(
            AcceptedPet.Cats to "CATS",
            AcceptedPet.SmallDogs to "SMALL_DOGS",
            AcceptedPet.LargeDogs to "LARGE_DOGS",
            AcceptedPet.Rodents to "RODENTS",
            AcceptedPet.Birds to "BIRDS",
            AcceptedPet.Other to "OTHER"
        )
        AcceptedPet.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expectedAccepted[entry], wire)
            assertEquals(entry, parseWireEnum<AcceptedPet>(wire))
        }
    }

    @Test
    fun `all ReportReason entries round trip cleanly`() {
        val expected = mapOf(
            ReportReason.Spam to "SPAM",
            ReportReason.Rude to "RUDE",
            ReportReason.Fraud to "FRAUD",
            ReportReason.Inappropriate to "INAPPROPRIATE",
            ReportReason.Fake to "FAKE",
            ReportReason.Other to "OTHER"
        )
        ReportReason.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expected[entry], wire)
            assertEquals(entry, parseWireEnum<ReportReason>(wire))
        }
    }

    @Test
    fun `all AttachmentKind and ChatEvent entries round trip cleanly`() {
        val expectedKinds = mapOf(
            AttachmentKind.Image to "IMAGE",
            AttachmentKind.Pdf to "PDF"
        )
        AttachmentKind.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expectedKinds[entry], wire)
            assertEquals(entry, parseWireEnum<AttachmentKind>(wire))
        }

        val expectedEvents = mapOf(
            ChatEvent.VolunteerChosen to "VOLUNTEER_CHOSEN",
            ChatEvent.ChoiceCancelled to "CHOICE_CANCELLED",
            ChatEvent.Completed to "COMPLETED",
            ChatEvent.VolunteerWithdrew to "VOLUNTEER_WITHDREW"
        )
        ChatEvent.entries.forEach { entry ->
            val wire = entry.toWireName()
            assertEquals(expectedEvents[entry], wire)
            assertEquals(entry, parseWireEnum<ChatEvent>(wire))
        }
    }
}
