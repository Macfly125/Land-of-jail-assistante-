package com.landsofjail.assistant.ui

import com.landsofjail.assistant.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalizedPowerFormattingTest {
    @Test
    fun italianPreservesThousandsSeparators() {
        listOf("1 234 567", "1 234 567", "1 234 567", "1'234'567").forEach { value ->
            assertEquals("Potenza $value", localizedDynamicUiText(AppLanguage.IT, "Puissance $value", "Power $value"))
        }
    }

    @Test
    fun russianPreservesThousandsSeparators() {
        listOf("1 234 567", "1 234 567", "1 234 567", "1'234'567").forEach { value ->
            assertEquals("Мощность $value", localizedDynamicUiText(AppLanguage.RU, "Puissance $value", "Power $value"))
        }
    }

    @Test
    fun frenchKeepsOriginalPowerLabelAndValue() {
        val value = "1 234 567"
        assertEquals("Puissance $value", localizedDynamicUiText(AppLanguage.FR, "Puissance $value", "Power $value"))
    }
}

    @Test
    fun italianLocalizesDynamicProgressLabels() {
        assertEquals(
            "• Prossimo obiettivo edificio: livello 24",
            localizedDynamicUiText(AppLanguage.IT, "• Prochain objectif bâtiment : niveau 24", "• Next building goal: level 24")
        )
        assertEquals(
            "• Eroi da completare: Ada, Edwin",
            localizedDynamicUiText(AppLanguage.IT, "• Héros à compléter : Ada, Edwin", "• Heroes to complete: Ada, Edwin")
        )
        assertEquals(
            "Incerto: livello robot",
            localizedDynamicUiText(AppLanguage.IT, "Incertain : livello robot", "Uncertain: robot level")
        )
        assertEquals(
            "Abilità: attacco e danni",
            localizedDynamicUiText(AppLanguage.IT, "Compétences : attacco e danni", "Skills: attack and damage")
        )
    }

    @Test
    fun russianLocalizesDynamicProgressLabels() {
        assertEquals(
            "• Следующая цель здания: уровень 24",
            localizedDynamicUiText(AppLanguage.RU, "• Prochain objectif bâtiment : niveau 24", "• Next building goal: level 24")
        )
        assertEquals(
            "• Герои, которых нужно улучшить: Ada, Edwin",
            localizedDynamicUiText(AppLanguage.RU, "• Héros à compléter : Ada, Edwin", "• Heroes to complete: Ada, Edwin")
        )
        assertEquals(
            "Не подтверждено: уровень робота",
            localizedDynamicUiText(AppLanguage.RU, "Incertain : уровень робота", "Uncertain: robot level")
        )
        assertEquals(
            "Навыки: атака и урон",
            localizedDynamicUiText(AppLanguage.RU, "Compétences : атака и урон", "Skills: attack and damage")
        )
    }

    @Test
    fun priorityLanguagesNeverFallBackToEnglishForUnknownDynamicText() {
        val french = "Donnée de progression à vérifier"
        assertEquals(french, localizedDynamicUiText(AppLanguage.IT, french, "Progress data to verify"))
        assertEquals(french, localizedDynamicUiText(AppLanguage.RU, french, "Progress data to verify"))
    }

