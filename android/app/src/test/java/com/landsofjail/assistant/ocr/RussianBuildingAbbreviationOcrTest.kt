package com.landsofjail.assistant.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class RussianBuildingAbbreviationOcrTest {

    @Test
    fun keepsAbbreviatedRussianHeadquartersAndKitchenLevelsSeparate() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            "Мощь: 8.6M\nУр. 18 Офис начальника\nКухня\nУр. 6"
        )

        assertEquals("Niv. 18", result.power?.niveauPrisonOuQG)
        assertEquals(
            "Niv. 6",
            result.buildingLevels.singleOrNull { it.id == "kitchen" }?.niveau
        )
    }

    @Test
    fun recognizesRussianHeadquartersAndForticladWhenAbbreviatedLevelFollowsName() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            "Мощь: 8.6M\nОфис начальника Ур. 18\nЛаборатория Forticlad Ур. 6"
        )

        assertEquals("Niv. 18", result.power?.niveauPrisonOuQG)
        assertEquals("Niv. 6", result.power?.niveauLaboratoireForticlad)
    }

    @Test
    fun recognizesAbbreviatedRussianLevelsForWarehouseBarracksAndInfirmary() {
        val cases = listOf(
            Triple("Склад\\nУр. 12", "warehouse", "Niv. 12"),
            Triple("Казармы\\nУр. 10", "barracks", "Niv. 10"),
            Triple("Медпункт\\nУр. 9", "infirmary", "Niv. 9")
        )

        cases.forEach { (text, buildingId, expectedLevel) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(text)
            assertEquals(
                expectedLevel,
                result.buildingLevels.singleOrNull { it.id == buildingId }?.niveau
            )
            assertEquals(null, result.power?.niveauPrisonOuQG)
        }
    }
}
