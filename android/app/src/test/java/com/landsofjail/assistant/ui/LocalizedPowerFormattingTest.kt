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

    @Test
    fun italianAndRussianTranslateAllProgressAndProfilePrefixes() {
        val cases = listOf(
            Triple("Prérequis : QG niveau 20", "Prerequisiti: QG livello 20", "Требования: штаб уровень 20"),
            Triple("• Données de prérequis manquantes pour le niveau 21", "• Dati dei prerequisiti mancanti per il livello 21", "• Нет данных о требованиях для уровня 21"),
            Triple("Bonus : attaque +15%", "Bonus: attacco +15%", "Бонус: атака +15%"),
            Triple("Manquants : 12 fragments", "Mancanti: 12 frammenti", "Не хватает: 12 фрагментов"),
            Triple("Coût : 500 puces", "Costo: 500 chip", "Стоимость: 500 жетонов"),
            Triple("Requis : 4 robots", "Richiesti: 4 robot", "Требуется: 4 робота"),
            Triple("Rôle : dégâts", "Ruolo: danni", "Роль: урон"),
            Triple("Connecté avec : YRo", "Connesso con: YRo", "Выполнен вход: YRo")
        )
        cases.forEach { (fr, it, ru) ->
            assertEquals(it, localizedDynamicUiText(AppLanguage.IT, fr, "English fallback"))
            assertEquals(ru, localizedDynamicUiText(AppLanguage.RU, fr, "English fallback"))
            assertEquals(fr, localizedDynamicUiText(AppLanguage.FR, fr, "English fallback"))
        }
    }

    @Test
    fun italianAndRussianTranslateStaticBuildingGuidance() {
        assertEquals(
            "Livello QG / prigione da rilevare",
            localizedDynamicUiText(AppLanguage.IT, "Niveau du QG / prison à mesurer", "Headquarters / prison level to measure")
        )
        assertEquals(
            "Уровень штаба / тюрьмы для определения",
            localizedDynamicUiText(AppLanguage.RU, "Niveau du QG / prison à mesurer", "Headquarters / prison level to measure")
        )
        assertEquals(
            "• Obiettivo edificio: livello massimo attualmente documentato (30).",
            localizedDynamicUiText(AppLanguage.IT, "• Objectif bâtiment : niveau maximum actuellement référencé (30).", "• Building goal: documented maximum level (30).")
        )
        assertEquals(
            "• Цель здания: максимальный уровень, указанный в источниках (30).",
            localizedDynamicUiText(AppLanguage.RU, "• Objectif bâtiment : niveau maximum actuellement référencé (30).", "• Building goal: documented maximum level (30).")
        )
    }

    @Test
    fun italianAndRussianKeepDynamicNamesAndQuantitiesUnchanged() {
        val source = "• Héros à compléter : Ada niveau 20, Edwin niveau 18"
        assertEquals(
            "• Eroi da completare: Ada livello 20, Edwin livello 18",
            localizedDynamicUiText(AppLanguage.IT, source, "• Heroes to complete: Ada level 20, Edwin level 18")
        )
        assertEquals(
            "• Герои, которых нужно улучшить: Ada уровень 20, Edwin уровень 18",
            localizedDynamicUiText(AppLanguage.RU, source, "• Heroes to complete: Ada level 20, Edwin level 18")
        )
    }


    @Test
    fun productionUiTextResolverSelectsItalianRussianAndFrenchValues() {
        val fr = "Prochain objectif bâtiment : niveau 24"
        val en = "Next building goal: level 24"
        val de = "Nächstes Gebäudeziel: Stufe 24"
        val tr = "Sonraki bina hedefi: seviye 24"
        val ru = "Следующая цель здания: уровень 24"
        val zh = "下一个建筑目标：等级 24"
        val it = "Prossimo obiettivo edificio: livello 24"

        assertEquals(
            it,
            localizedUiText(AppLanguage.IT, fr, en, de, tr, ru, zh, it)
        )
        assertEquals(
            ru,
            localizedUiText(AppLanguage.RU, fr, en, de, tr, ru, zh, it)
        )
        assertEquals(
            fr,
            localizedUiText(AppLanguage.FR, fr, en, de, tr, ru, zh, it)
        )
    }

}
