package com.landsofjail.assistant.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

class RobotProfileMergeTest {
    @Test
    fun uncertainCaptureCannotOverwritePreviouslyReliableRobotValues() {
        val saved = RobotRecord(
            id = "saved",
            nom = "Phantom Cat",
            niveau = "90",
            rarete = "Legendary",
            puissance = "125000",
            source = "ocr_local"
        )
        val uncertainCapture = RobotRecord(
            nom = "Phantom Cat",
            niveau = "30",
            rarete = "Epic",
            puissance = "80000",
            champsIncertains = listOf("niveau", "rarete", "puissance"),
            incertain = true,
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(listOf(saved), listOf(uncertainCapture)).single()

        assertEquals("90", merged.niveau)
        assertEquals("Legendary", merged.rarete)
        assertEquals("125000", merged.puissance)
    }

    @Test
    fun reliableCaptureCanCompleteFieldsMissingFromExistingRobot() {
        val saved = RobotRecord(
            id = "saved",
            nom = "Ranger",
            niveau = "60",
            source = "ocr_local"
        )
        val reliableCapture = RobotRecord(
            nom = "Ranger",
            niveau = "60",
            rarete = "Epic",
            puissance = "80000",
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(listOf(saved), listOf(reliableCapture)).single()

        assertEquals("60", merged.niveau)
        assertEquals("Epic", merged.rarete)
        assertEquals("80000", merged.puissance)
        assertFalse(merged.incertain)
    }

    @Test
    fun manualRobotValuesArePreservedWhenCaptureProvidesDifferentValues() {
        val manuallyValidated = RobotRecord(
            id = "manual",
            nom = "Hercules α",
            niveau = "75",
            puissance = "150000",
            source = "saisie_manuel"
        )
        val capture = RobotRecord(
            nom = "Hercules Alpha",
            niveau = "60",
            puissance = "120000",
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(listOf(manuallyValidated), listOf(capture)).single()

        assertEquals("Hercules α", merged.nom)
        assertEquals("75", merged.niveau)
        assertEquals("150000", merged.puissance)
        assertEquals("saisie_manuel", merged.source)
    }

    @Test
    fun uncertainCaptureIsMarkedWhenNoReliableValueExists() {
        val capture = RobotRecord(
            nom = "Dauntless",
            niveau = "3O",
            champsIncertains = listOf("niveau"),
            incertain = true,
            raisonIncertitude = "OCR ambigu",
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(emptyList(), listOf(capture)).single()

        assertTrue(merged.incertain)
        assertTrue(merged.champsIncertains.contains("niveau"))
        assertEquals("OCR ambigu", merged.raisonIncertitude)
    }

    @Test
    fun ocrMergePreservesUserSelectedRobotPortrait() {
        val saved = RobotRecord(
            id = "saved",
            nom = "Phantom Cat",
            niveau = "90",
            portraitUri = "content://gallery/robot-portrait",
            source = "saisie_manuel"
        )
        val capture = RobotRecord(
            nom = "Phantom Cat",
            niveau = "91",
            puissance = "125000",
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(listOf(saved), listOf(capture)).single()

        assertEquals("content://gallery/robot-portrait", merged.portraitUri)
        assertEquals("90", merged.niveau)
    }

    @Test
    fun robotPortraitUriSurvivesProfileJsonRoundTrip() {
        val robot = RobotRecord(
            nom = "Phantom Cat",
            portraitUri = "content://gallery/robot-portrait"
        )

        val json = Json.encodeToString(robot)
        val restored = Json.decodeFromString<RobotRecord>(json)

        assertEquals(robot.portraitUri, restored.portraitUri)
    }

    @Test
    fun legacyRobotJsonWithoutPortraitUriRemainsReadable() {
        val restored = Json.decodeFromString<RobotRecord>(
            """{"nom":"Phantom Cat","niveau":"90","source":"ocr_local"}"""
        )

        assertEquals("Phantom Cat", restored.nom)
        assertEquals("", restored.portraitUri)
    }


    @Test
    fun portraitIsNeverTransferredToAnotherRobotDuringOcrMerge() {
        val saved = RobotRecord(
            id = "saved",
            nom = "Phantom Cat",
            portraitUri = "content://gallery/phantom-cat",
            source = "saisie_manuel"
        )
        val capture = RobotRecord(
            nom = "Ranger",
            niveau = "60",
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(listOf(saved), listOf(capture))
        val phantom = merged.single { it.nom == "Phantom Cat" }
        val ranger = merged.single { it.nom == "Ranger" }

        assertEquals("content://gallery/phantom-cat", phantom.portraitUri)
        assertEquals("", ranger.portraitUri)
    }

    @Test
    fun robotPortraitsRemainIsolatedBetweenPlayerProfileSnapshots() {
        val firstSnapshot = LocalGameProfileSnapshot(
            robots = listOf(
                RobotRecord(
                    id = "phantom",
                    nom = "Phantom Cat",
                    portraitUri = "content://gallery/phantom-cat"
                )
            )
        )
        val secondSnapshot = LocalGameProfileSnapshot(
            robots = listOf(
                RobotRecord(
                    id = "ranger",
                    nom = "Ranger",
                    portraitUri = "content://gallery/ranger"
                )
            )
        )
        val profiles = listOf(
            LocalGameAccountProfile(
                id = "player-one",
                name = "Player One",
                stateJson = Json.encodeToString(firstSnapshot)
            ),
            LocalGameAccountProfile(
                id = "player-two",
                name = "Player Two",
                stateJson = Json.encodeToString(secondSnapshot)
            )
        )

        val restoredFirst = Json.decodeFromString<LocalGameProfileSnapshot>(profiles[0].stateJson)
        val restoredSecond = Json.decodeFromString<LocalGameProfileSnapshot>(profiles[1].stateJson)
        val firstAfterRobotDeletion = restoredFirst.copy(
            robots = restoredFirst.robots.filterNot { it.id == "phantom" }
        )

        assertEquals("content://gallery/phantom-cat", restoredFirst.robots.single().portraitUri)
        assertEquals("content://gallery/ranger", restoredSecond.robots.single().portraitUri)
        assertTrue(firstAfterRobotDeletion.robots.isEmpty())
        assertEquals("content://gallery/ranger", restoredSecond.robots.single().portraitUri)
    }

    @Test
    fun removeRobotRecordByIdOnlyRemovesTheSelectedRobot() {
        val firstProfileRobots = listOf(
            RobotRecord(id = "phantom", nom = "Phantom Cat", portraitUri = "content://gallery/phantom"),
            RobotRecord(id = "ranger", nom = "Ranger", portraitUri = "content://gallery/ranger")
        )
        val secondProfileRobots = listOf(
            RobotRecord(id = "phantom", nom = "Phantom Cat", portraitUri = "content://gallery/other-phantom")
        )

        val firstAfterDeletion = removeRobotRecordById(firstProfileRobots, "phantom")

        assertEquals(listOf("Ranger"), firstAfterDeletion.map { it.nom })
        assertEquals("content://gallery/ranger", firstAfterDeletion.single().portraitUri)
        assertEquals("content://gallery/other-phantom", secondProfileRobots.single().portraitUri)
    }


    @Test
    fun aliasCapturePreservesManuallyValidatedRobotValuesAndPortrait() {
        val saved = RobotRecord(
            id = "hercules-manual",
            nom = "Hercules α",
            niveau = "75",
            rarete = "Legendary",
            puissance = "150000",
            portraitUri = "content://gallery/hercules",
            source = "saisie_manuel"
        )
        val capture = RobotRecord(
            nom = "Hercules Alpha",
            niveau = "60",
            rarete = "Epic",
            puissance = "120000",
            source = "ocr_local"
        )

        val merged = mergeRobotProfileRecords(listOf(saved), listOf(capture)).single()

        assertEquals(1, mergeRobotProfileRecords(listOf(saved), listOf(capture)).size)
        assertEquals("Hercules α", merged.nom)
        assertEquals("75", merged.niveau)
        assertEquals("Legendary", merged.rarete)
        assertEquals("150000", merged.puissance)
        assertEquals("content://gallery/hercules", merged.portraitUri)
        assertEquals("saisie_manuel", merged.source)
    }

}
