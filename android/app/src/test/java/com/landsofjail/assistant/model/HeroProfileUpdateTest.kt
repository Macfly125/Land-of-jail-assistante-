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
}
