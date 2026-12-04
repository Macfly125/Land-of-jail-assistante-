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
    fun trialCageScoreRejectsGenericWarBonusesWithoutCageSkillProvenance() {
        val highPowerDefender = AlliancePlayerProfile(
            playerName = "Défenseur",
            powerText = "900000000",
            heroSkillSummary = "PV +16 %, DEF +20 %, soins, Défense · ATK +16 %"
        )
        val adaRallyEquipment = AlliancePlayerProfile(
            playerName = "Ada",
            heroSkillSummary = "Ada · bonus ATK +16 % en ralliement"
        )
        val edwinSoloEquipment = AlliancePlayerProfile(
            playerName = "Edwin",
            heroSkillSummary = "Edwin · bonus Solo PV +16 %"
        )

        assertEquals(0, trialCageOffensiveScore(highPowerDefender))
        assertEquals(0, trialCageOffensiveScore(adaRallyEquipment))
        assertEquals(0, trialCageOffensiveScore(edwinSoloEquipment))
    }

    @Test
    fun trialCageScoreRequiresAndReadsAnExplicitCageWarSkill() {
        val adaCageSkill = AlliancePlayerProfile(
            heroSkillSummary = "Ada · Cage W1: réduit la DEF et les PV ennemis"
        )
        val unrelatedDamage = AlliancePlayerProfile(
            heroSkillSummary = "Bonus général : dégâts +25 %"
        )
        val robotOnlyDamage = AlliancePlayerProfile(
            robotSummary = "Cage W1: dégâts +25 %"
        )

        assertTrue(trialCageOffensiveScore(adaCageSkill) > 0)
        assertEquals(0, trialCageOffensiveScore(unrelatedDamage))
        assertEquals(0, trialCageOffensiveScore(robotOnlyDamage))
    }

    @Test
    fun trialCageScoreDoesNotInventEvidenceForEmptyProfiles() {
        assertEquals(0, trialCageOffensiveScore(AlliancePlayerProfile()))
    }

    @Test
    fun frenchTrialCageEventNameIsLocalized() {
        assertEquals("Cage d’essai", AdviceMode.TRIAL_CAGE.titleFor(AppLanguage.FR))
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
