package com.landsofjail.assistant.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventStrategyGuidanceTest {
    @Test
    fun frenchTrialCageAdvicePrioritizesDamageAndClarifiesAdaAndEdwin() {
        val advice = AdviceMode.TRIAL_CAGE.briefFor(AppLanguage.FR)

        assertTrue(advice.contains("course aux dégâts"))
        assertTrue(advice.contains("Ada est un soutien offensif de ralliement"))
        assertTrue(advice.contains("Edwin est un Shooter"))
        assertTrue(advice.contains("bonus Solo catalogué est PV +16 %"))
        assertTrue(advice.contains("ne pas choisir des bonus PV/DEF/survie"))
        assertTrue(advice.contains("0/10/90"))
        assertTrue(advice.contains("1/9/90"))
        assertTrue(advice.contains("0/0/100"))
    }

    @Test
    fun trialCageScoreUsesOnlyExplicitOffensiveEvidence() {
        val highPowerDefender = AlliancePlayerProfile(
            playerName = "Défenseur",
            powerText = "900000000",
            heroSkillSummary = "PV +16 %, DEF +20 %, soins"
        )
        val offensiveMember = AlliancePlayerProfile(
            playerName = "Offensif",
            powerText = "100000000",
            heroSkillSummary = "ATK +16 %, dégâts +10 %, létalité"
        )

        assertEquals(0, trialCageOffensiveScore(highPowerDefender))
        assertTrue(trialCageOffensiveScore(offensiveMember) > trialCageOffensiveScore(highPowerDefender))
    }

    @Test
    fun trialCageScoreRecognizesAdaRallyAttackButNotDefensiveEdwinBonus() {
        val ada = AlliancePlayerProfile(
            heroSkillSummary = "Ada · bonus ATK +16 % en ralliement"
        )
        val edwin = AlliancePlayerProfile(
            heroSkillSummary = "Edwin · bonus Solo PV +16 %"
        )

        assertTrue(trialCageOffensiveScore(ada) > 0)
        assertEquals(0, trialCageOffensiveScore(edwin))
    }

    @Test
    fun trialCageScoreDoesNotInventEvidenceForEmptyProfiles() {
        assertEquals(0, trialCageOffensiveScore(AlliancePlayerProfile()))
    }

    @Test
    fun frenchTrialCageEventNameIsLocalized() {
        assertEquals("Cage d’essai", AdviceMode.TRIAL_CAGE.labelFor(AppLanguage.FR))
    }

    @Test
    fun everyEventModeHasFrenchGuidance() {
        AdviceMode.values().forEach { mode ->
            assertFalse("${mode.name} has no French event guidance", mode.briefFor(AppLanguage.FR).isBlank())
        }
    }

    @Test
    fun heroCatalogConfirmsAdaAndEdwinRolesAndObservedWarBonuses() {
        val ada = HeroCatalog.entries.single { it.nom == "Ada" }
        val edwin = HeroCatalog.entries.single { it.nom == "Edwin" }

        assertEquals("Shooter", ada.typeTroupe)
        assertTrue(ada.usageWarObserve.orEmpty().contains("Rally · ATK +16%"))
        assertEquals("Shooter", edwin.typeTroupe)
        assertTrue(edwin.usageWarObserve.orEmpty().contains("Solo · HP +16%"))
    }
}
