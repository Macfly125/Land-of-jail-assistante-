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
            heroSkillSummary = "1er héros : Ada — Cage W1 niv. 5: réduit la DEF et les PV ennemis"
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
    fun trialCageParticipantsUseFirstHeroWarSkillLevelAndKeepFormationOrderForTies() {
        val low = AlliancePlayerProfile(
            id = "low",
            playerName = "Niveau 3",
            heroSkillSummary = "1er héros : Tyronn — Cage W1 niv. 3: dégâts ennemis reçus +25 %"
        )
        val high = AlliancePlayerProfile(
            id = "high",
            playerName = "Niveau 5",
            heroSkillSummary = "1er héros : Phoenix — Cage W1 niv. 5: dégâts alliés +25 %"
        )
        val tied = AlliancePlayerProfile(
            id = "tied",
            playerName = "Égalité niveau 5",
            heroSkillSummary = "1er héros : Koschevoi — Cage W1 niv. 5: dégâts alliés +25 %"
        )
        val unconfirmed = AlliancePlayerProfile(
            id = "unknown",
            playerName = "Non confirmé",
            heroSkillSummary = "Phoenix W1 niv. 5: dégâts alliés +25 %"
        )

        val selected = trialCageParticipantCandidates(
            listOf(low, high, tied, unconfirmed),
            leaderId = null
        )

        assertEquals(listOf("high", "tied", "low"), selected.map { it.id })
        assertEquals(5, trialCageFirstWarSkillLevel(high))
        assertEquals(0, trialCageFirstWarSkillLevel(unconfirmed))
    }

    @Test
    fun trialCageParticipantSelectionExcludesLeaderAndCapsAtFour() {
        val roster = (1..6).map { level ->
            AlliancePlayerProfile(
                id = "p$level",
                playerName = "Joueur $level",
                heroSkillSummary = "1er héros : Héros $level — Cage W1 niv. $level: dégâts alliés +25 %"
            )
        }

        val selected = trialCageParticipantCandidates(roster, leaderId = "p6")

        assertEquals(listOf("p5", "p4", "p3", "p2"), selected.map { it.id })
    }

    @Test
    fun trialCageRecognizesDistinctConfirmedWarEffectsAcrossHeroFamilies() {
        val confirmedEffects = listOf(
            "1er héros : Tyronn — Cage W1 niv. 5: les troupes ennemies subissent +25 % de dégâts",
            "1er héros : Phoenix — Cage W1 niv. 5: les troupes alliées infligent +25 % de dégâts",
            "1er héros : Lee — Cage W1 niv. 5: la cible subit +50 % de dégâts tactiques",
            "1er héros : Koschevoi — Cage W1 niv. 5: dégâts des troupes alliées +25 %",
            "1er héros : Whisper — Cage W1 niv. 5: DEF ennemie réduite de 20 %",
            "1er héros : Lanchester — Cage W1 niv. 5: létalité alliée +30 % si la puissance ennemie initiale est supérieure"
        )

        confirmedEffects.forEach { summary ->
            assertTrue(
                "Effet Cage confirmé non reconnu : $summary",
                trialCageOffensiveScore(AlliancePlayerProfile(heroSkillSummary = summary)) > 0
            )
        }
    }

    @Test
    fun trialCageDoesNotScoreDamageReceivedByOurOwnTroopsAsOffense() {
        val alliedDamageReceived = AlliancePlayerProfile(
            heroSkillSummary = "1er héros : Tyronn — Cage W1 niv. 3: dégâts ennemis reçus +25 %"
        )
        val alliedTroopsTakeDamage = AlliancePlayerProfile(
            heroSkillSummary = "1er héros : Héros — Cage W1 niv. 5: dégâts subis par les troupes alliées +25 %"
        )
        val enemyTakesDamage = AlliancePlayerProfile(
            heroSkillSummary = "1er héros : Tyronn — Cage W1 niv. 5: les troupes ennemies subissent +25 % de dégâts"
        )

        assertEquals(0, trialCageOffensiveScore(alliedDamageReceived))
        assertEquals(0, trialCageOffensiveScore(alliedTroopsTakeDamage))
        assertTrue(trialCageOffensiveScore(enemyTakesDamage) > 0)
    }

    @Test
    fun trialCageDoesNotPromoteConditionalSurvivalOrUnconfirmedSkillText() {
        val alliedSurvival = AlliancePlayerProfile(
            heroSkillSummary = "1er héros : Héros — Cage W1 niv. 5: PV alliés +25 % et DEF +20 %"
        )
        val genericHeroSkill = AlliancePlayerProfile(
            heroSkillSummary = "1er héros : Phoenix — W1 niv. 5: dégâts alliés +25 %"
        )
        val robotOnlyCageEffect = AlliancePlayerProfile(
            heroSkillSummary = "1er héros : Phoenix — compétences War non renseignées",
            robotSummary = "Cage W1 niv. 5: dégâts alliés +25 %"
        )

        assertEquals(0, trialCageOffensiveScore(alliedSurvival))
        assertEquals(0, trialCageOffensiveScore(genericHeroSkill))
        assertEquals(0, trialCageOffensiveScore(robotOnlyCageEffect))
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
