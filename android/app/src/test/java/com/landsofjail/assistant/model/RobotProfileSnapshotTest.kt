package com.landsofjail.assistant.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class RobotProfileSnapshotTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun robotRecordsRoundTripIndependentlyForTwoPlayerProfiles() {
        val profileA = LocalGameProfileSnapshot(
            schemaVersion = 2,
            robots = listOf(
                RobotRecord(
                    id = "robot-a",
                    nom = "Phantom Cat",
                    niveau = "90",
                    puissance = "125000",
                    source = "saisie_manuel"
                )
            )
        )
        val profileB = LocalGameProfileSnapshot(
            schemaVersion = 2,
            robots = listOf(
                RobotRecord(
                    id = "robot-b",
                    nom = "Dauntless",
                    niveau = "30",
                    puissance = "45000",
                    source = "ocr_local"
                )
            )
        )

        val restoredA = json.decodeFromString<LocalGameProfileSnapshot>(
            json.encodeToString(profileA)
        )
        val restoredB = json.decodeFromString<LocalGameProfileSnapshot>(
            json.encodeToString(profileB)
        )

        assertEquals(listOf("Phantom Cat"), restoredA.robots.map { it.nom })
        assertEquals(listOf("Dauntless"), restoredB.robots.map { it.nom })
        assertEquals("125000", restoredA.robots.single().puissance)
        assertEquals("45000", restoredB.robots.single().puissance)
        assertEquals("robot-a", restoredA.robots.single().id)
        assertEquals("robot-b", restoredB.robots.single().id)
    }

    @Test
    fun robotUncertaintyAndProvenanceSurviveProfileSerialization() {
        val robot = RobotRecord(
            id = "uncertain-robot",
            nom = "Hercules α",
            niveau = "",
            puissance = "",
            champsIncertains = listOf("niveau", "puissance"),
            incertain = true,
            raisonIncertitude = "Valeurs non lisibles sur la capture",
            source = "ocr_local",
            updatedAtIso = "2026-11-29T10:00:00Z"
        )

        val restored = json.decodeFromString<LocalGameProfileSnapshot>(
            json.encodeToString(LocalGameProfileSnapshot(schemaVersion = 2, robots = listOf(robot)))
        ).robots.single()

        assertEquals(robot, restored)
    }
    @Test
    fun knownRobotAliasesResolveToOneCanonicalIdentity() {
        assertEquals(
            canonicalRobotIdentity("Hercules α"),
            canonicalRobotIdentity("Hercules Alpha")
        )
    }

    @Test
    fun unknownRobotNamesRemainDistinctAfterNormalization() {
        assertEquals(canonicalRobotIdentity("  Phantom Cat "), canonicalRobotIdentity("phantom   cat"))
        org.junit.Assert.assertNotEquals(
            canonicalRobotIdentity("Phantom Cat"),
            canonicalRobotIdentity("Phantom Dog")
        )
    }

    @Test
    fun profileEditorFindsRobotAliasesWithoutCreatingDuplicates() {
        val existing = RobotRecord(
            id = "hercules-profile",
            nom = "Hercules α",
            niveau = "60",
            puissance = "125000"
        )
        val robots = listOf(existing)

        assertEquals(existing, findRobotIdentityMatch(robots, "Hercules Alpha"))
        assertEquals(null, findRobotIdentityMatch(robots, "Hercules Alpha", excludingId = existing.id))
        assertEquals(null, findRobotIdentityMatch(robots, "Phantom Cat"))
    }

}
