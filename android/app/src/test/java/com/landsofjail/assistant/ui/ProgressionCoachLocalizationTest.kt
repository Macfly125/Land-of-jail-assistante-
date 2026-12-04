package com.landsofjail.assistant.ui

import com.landsofjail.assistant.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProgressionCoachLocalizationTest {
    @Test
    fun frenchRuntimeErrorsUseFriendlyFallbackWithoutChangingOtherLanguages() {
        val failure = IllegalStateException("HTTP 403")
        assertEquals("Connexion impossible.", localizedFailureMessage(AppLanguage.FR, failure, "Connexion impossible."))
        assertEquals("HTTP 403", localizedFailureMessage(AppLanguage.EN, failure, "Connexion impossible."))
    }

    @Test
    fun frenchTroopTrainingUsesFrenchTierLabel() {
        assertEquals("Palier", progressionTierLabel(AppLanguage.FR))
    }

    private fun sourceText(): String {
        val relativePath = "src/main/java/com/landsofjail/assistant/ui/ProgressionCoachScreen.kt"
        val candidates = listOf(File(relativePath), File("android/app/$relativePath"))
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Cannot locate ProgressionCoachScreen.kt for localization audit")
    }

    @Test
    fun frenchResearchCostSummaryLocalizesResourceNamesWithoutChangingValues() {
        assertEquals(
            "499.4M Nourriture · 499.4M Bois · 99.9M Acier · 25M Essence · 8.3M Carte Or",
            frenchResearchCostSummary(
                "499.4M Food · 499.4M Wood · 99.9M Steel · 25M Gasoline · 8.3M Gold Card",
                AppLanguage.FR
            )
        )
        assertEquals(
            "48,150 Hyperalloy",
            frenchResearchCostSummary("48,150 Hyperalloy", AppLanguage.EN)
        )
    }

    @Test
    fun frenchResourceAndRuntimeErrorsStayLocalized() {
        val appPath = "src/main/java/com/landsofjail/assistant/ui/LandsOfJailApp.kt"
        val candidates = listOf(File(appPath), File("android/app/$appPath"))
        val source = candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Cannot locate LandsOfJailApp.kt for localization audit")
        assertTrue(source.contains("Carte Or"))
        assertTrue(source.contains("Erreur pendant l'analyse OCR. Vérifie la capture et réessaie."))
        assertTrue(source.contains("Impossible d'ouvrir ce profil. Vérifie que ses données sont valides."))
        assertTrue(source.contains("Actualisation impossible."))
        assertTrue(source.contains("Veille indisponible."))
        assertTrue(source.contains("Analyse impossible."))
        assertTrue(source.contains("Service de conseils indisponible."))
        assertTrue(source.contains("val message = if (currentLang == AppLanguage.FR) fallbackMessage else failure.message ?: fallbackMessage"))
    }

    @Test
    fun frenchTroopUnlockRequirementsAreLocalized() {
        assertEquals(
            "Caserne des boucliers niveau 1.",
            troopUnlockRequirementLabel(
                com.landsofjail.assistant.model.TroopTrainingType.SHIELDBEARER,
                1, AppLanguage.FR, "Shieldbearer Barracks Lv.1"
            )
        )
        assertEquals(
            "Rechercher l'amélioration Artillerie dans le laboratoire Forticlad ; saison 4 ou ultérieure (selon la progression du serveur).",
            troopUnlockRequirementLabel(
                com.landsofjail.assistant.model.TroopTrainingType.BOMBER,
                11, AppLanguage.FR, "Research Artillery Upgrade in the Forticlad Lab"
            )
        )
    }

    @Test
    fun frenchTroopUnitNamesAreLocalizedAndOtherLanguagesRemainUnchanged() {
        assertEquals(
            "Bouclier junior",
            troopTrainingUnitName(
                com.landsofjail.assistant.model.TroopTrainingType.SHIELDBEARER,
                1, AppLanguage.FR, "Junior Shieldbearer"
            )
        )
        assertEquals(
            "Tireur bastion",
            troopTrainingUnitName(
                com.landsofjail.assistant.model.TroopTrainingType.SHOOTER,
                11, AppLanguage.FR, "Bastion Shooter"
            )
        )
        assertEquals(
            "Junior Bomber",
            troopTrainingUnitName(
                com.landsofjail.assistant.model.TroopTrainingType.BOMBER,
                1, AppLanguage.EN, "Junior Bomber"
            )
        )
    }

    @Test
    fun otherLanguagesKeepTheirExistingUnlockRequirement() {
        val original = "Shieldbearer Barracks Lv.1"
        assertEquals(
            original,
            troopUnlockRequirementLabel(
                com.landsofjail.assistant.model.TroopTrainingType.SHIELDBEARER,
                1, AppLanguage.EN, original
            )
        )
    }

    @Test
    fun frenchTroopTrainingDoesNotExposeEnglishTierWording() {
        val source = sourceText()
        assertFalse(source.contains("\"Tier inconnu :"))
        assertFalse(source.contains("\"Le tier XI dépend"))
    }

    @Test
    fun japaneseAndKoreanProgressionLabelsAreNative() {
        assertEquals("食料", progressionNativeLabel(AppLanguage.JA, "Food"))
        assertEquals("식량", progressionNativeLabel(AppLanguage.KO, "Food"))
        assertEquals("Forticlad研究所", progressionNativeLabel(AppLanguage.JA, "Forticlad Lab"))
        assertEquals("Forticlad 연구소", progressionNativeLabel(AppLanguage.KO, "Forticlad Lab"))
    }

    @Test
    fun troopTrainingDurationUsesChineseRatherThanRussianInChineseLocale() {
        val source = sourceText()
        val marker = "Cumulative base time (one queue)"
        val start = source.indexOf(marker)
        assertTrue("Troop training duration translations must exist", start >= 0)
        val block = source.substring(start, (start + 2400).coerceAtMost(source.length))
        val chinese = block.lineSequence().firstOrNull {
            it.contains("累计基础训练时间")
        }
        assertTrue("Chinese duration must have a Chinese translation", chinese != null)
        assertFalse(
            "Chinese duration must not contain Cyrillic text",
            chinese.orEmpty().any { it in '\u0400'..'\u04FF' }
        )
    }
}
