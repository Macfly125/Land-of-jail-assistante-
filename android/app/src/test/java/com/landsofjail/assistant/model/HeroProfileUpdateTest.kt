package com.landsofjail.assistant.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HeroProfileUpdateTest {
    @Test
    fun editingOneHeroDoesNotOverwriteOtherHeroesWithSameName() {
        val first = HeroRecord(nom = "Mia", niveauTexte = "80", rarete = "SSR")
        val second = HeroRecord(nom = "Mia", niveauTexte = "20", rarete = "SR")
        val updated = second.copy(niveauTexte = "25")

        val result = replaceHeroRecord(listOf(first, second), second, updated)

        assertEquals(listOf(first, updated), result)
        assertEquals("80", result[0].niveauTexte)
        assertEquals("25", result[1].niveauTexte)
    }

    @Test
    fun editingMissingHeroLeavesTheListUntouched() {
        val stored = HeroRecord(nom = "Phoenix", niveauTexte = "90")
        val missing = HeroRecord(nom = "Tyronn", niveauTexte = "1")

        val result = replaceHeroRecord(listOf(stored), missing, missing.copy(niveauTexte = "2"))

        assertEquals(listOf(stored), result)
        assertSame(stored, result.single())
    }
 
    @Test
    fun numericHeroLevelCountsEvenWhenOcrLabelIsBlank() {
        val hero = HeroRecord(nom = "Ada", niveau = 80, niveauTexte = "   ", rarete = "SSR", etoiles = "5", roleHero = "Shooter", puissanceHero = "120K",
            competences = listOf(HeroSkill("War", "5")))
        assertEquals(emptyList<String>(), missingHeroProfileFields(hero))
    }

    @Test
    fun missingRarityAndRoleRemainInCompletionList() {
        val hero = HeroRecord(
            nom = "Ada",
            niveau = 80,
            niveauTexte = "80",
            rarete = "",
            etoiles = "5",
            roleHero = "",
            puissanceHero = "120K",
            competences = listOf(HeroSkill("War", "5"))
        )
        assertEquals(listOf("rareté", "rôle"), missingHeroProfileFields(hero))
    }

    @Test
    fun uncertainOrMissingHeroFieldsRemainInCompletionList() {
        val hero = HeroRecord(nom = "Edwin", niveau = 80, niveauTexte = "", rarete = "SSR", etoiles = "5", roleHero = "Shooter",
            puissanceHero = "", champsIncertains = listOf("puissancehero"),
            competences = listOf(HeroSkill("War", "5", incertain = true)))
        assertEquals(listOf("puissance", "compétences"), missingHeroProfileFields(hero))
    }

    @Test
    fun uncertainSkillObservationCannotOverwriteReliableSkillData() {
        val previous = listOf(
            HeroSkill("War", "5", "Description confirmée", "war", "https://example.test/war.png")
        )
        val fresh = listOf(
            HeroSkill(" war ", "9", "Description OCR douteuse", "inconnu", "https://example.test/uncertain.png", incertain = true, raisonIncertitude = "OCR partiel")
        )

        val merged = mergeHeroSkills(previous, fresh)

        assertEquals(1, merged.size)
        assertEquals("5", merged.single().niveau)
        assertEquals("Description confirmée", merged.single().description)
        assertEquals("war", merged.single().type)
        assertEquals("https://example.test/war.png", merged.single().iconUrl)
        assertEquals(false, merged.single().incertain)
        assertEquals(null, merged.single().raisonIncertitude)
    }

    @Test
    fun newUncertainSkillKeepsItsDataMarkedAsUncertain() {
        val merged = mergeHeroSkills(
            emptyList(),
            listOf(HeroSkill("Arrest", "3", "À vérifier", "arrest", incertain = true))
        )

        assertEquals("3", merged.single().niveau)
        assertEquals("À vérifier", merged.single().description)
        assertEquals("arrest", merged.single().type)
        assertEquals(true, merged.single().incertain)
    }

    @Test
    fun genericUncertainFreshHeroDoesNotClearPreviousFieldUncertainty() {
        val previous = HeroRecord(
            nom = "Ada",
            niveauTexte = "80",
            rarete = "SSR",
            champsIncertains = listOf("etoiles"),
            incertain = true
        )
        val fresh = HeroRecord(
            nom = "Ada",
            niveauTexte = "",
            incertain = true
        )
        assertEquals(listOf("etoiles", "puissancehero", "rolehero"), unresolvedHeroFields(previous, fresh))
    }

    @Test
    fun reliableFreshHeroFieldResolvesOnlyThatField() {
        val previous = HeroRecord(
            nom = "Edwin",
            niveauTexte = "80",
            etoiles = "5",
            champsIncertains = listOf("etoiles", "puissancehero"),
            incertain = true
        )
        val fresh = HeroRecord(
            nom = "Edwin",
            niveauTexte = "80",
            etoiles = "5",
            champsIncertains = listOf("puissancehero"),
            incertain = true
        )
        assertEquals(listOf("puissancehero"), unresolvedHeroFields(previous, fresh))
    }
    @Test
    fun sameSkillLabelInDifferentCategoriesRemainsSeparate() {
        val merged = mergeHeroSkills(
            listOf(
                HeroSkill("Power", "5", "Bonus de guerre", "war"),
                HeroSkill("Power", "3", "Bonus d'arrestation", "arrest")
            ),
            emptyList()
        )

        assertEquals(2, merged.size)
        assertEquals(listOf("war", "arrest"), merged.map { it.type })
        assertEquals(listOf("5", "3"), merged.map { it.niveau })
    }

    @Test
    fun uncertainUntypedSkillDoesNotAttachToAnArbitraryCategory() {
        val merged = mergeHeroSkills(
            listOf(
                HeroSkill("Power", "5", "Bonus de guerre", "war"),
                HeroSkill("Power", "3", "Bonus d'arrestation", "arrest")
            ),
            listOf(HeroSkill("Power", "9", type = "inconnu", incertain = true))
        )

        assertEquals(3, merged.size)
        assertEquals(listOf("war", "arrest", "inconnu"), merged.map { it.type })
        assertEquals(true, merged.last().incertain)
    }

}
