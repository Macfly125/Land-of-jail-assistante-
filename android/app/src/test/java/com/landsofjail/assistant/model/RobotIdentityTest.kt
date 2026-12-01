package com.landsofjail.assistant.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RobotIdentityTest {
    @Test
    fun herculesAlphaAliasesResolveToOneCanonicalIdentity() {
        assertEquals(
            canonicalRobotIdentity("Hercules α"),
            canonicalRobotIdentity("Hercules Alpha")
        )
    }

    @Test
    fun knownRobotNamesIgnoreCaseAndSurroundingWhitespace() {
        assertEquals(
            canonicalRobotIdentity("Phantom Cat"),
            canonicalRobotIdentity("  PHANTOM CAT  ")
        )
    }

    @Test
    fun duplicateRobotIdentityCanBeFoundWithoutMatchingOtherRobots() {
        val hercules = RobotRecord(id = "robot-1", nom = "Hercules Alpha", niveau = "60")
        val ranger = RobotRecord(id = "robot-2", nom = "Ranger", niveau = "40")

        assertNotNull(findRobotIdentityMatch(listOf(hercules, ranger), "Hercules α"))
        assertEquals(
            "robot-1",
            findRobotIdentityMatch(listOf(hercules, ranger), "Hercules α")?.id
        )
        assertNull(findRobotIdentityMatch(listOf(hercules, ranger), "Pluto"))
    }

    @Test
    fun editingRobotCanExcludeItsOwnIdentity() {
        val hercules = RobotRecord(id = "robot-1", nom = "Hercules α")

        assertNull(
            findRobotIdentityMatch(
                robots = listOf(hercules),
                name = "Hercules Alpha",
                excludingId = "robot-1"
            )
        )
    }
}
