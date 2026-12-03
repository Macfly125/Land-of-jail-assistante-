package com.landsofjail.assistant.ui

import com.landsofjail.assistant.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class SecondaryDynamicLocalizationTest {
    @Test
    fun prerequisitesTranslateDynamicGameTermsInGermanTurkishAndChinese() {
        val source = "Prérequis : QG niveau 20, attaque 5"
        assertEquals(
            "Voraussetzungen: Hauptquartier Stufe 20, Angriff 5",
            localizedDynamicUiText(AppLanguage.DE, source, "Prerequisites: HQ level 20, attack 5")
        )
        assertEquals(
            "Ön koşullar: Karargâh seviye 20, saldırı 5",
            localizedDynamicUiText(AppLanguage.TR, source, "Prerequisites: HQ level 20, attack 5")
        )
        assertEquals(
            "前置条件：总部 等级 20, 攻击 5",
            localizedDynamicUiText(AppLanguage.ZH, source, "Prerequisites: HQ level 20, attack 5")
        )
    }

    @Test
    fun costsAndMissingResourcesTranslateDynamicTerms() {
        val source = "Coût : 500 puces · Manquantes : 300 fragments"
        assertEquals(
            "Kosten: 500 Chips · Fehlend: 300 Fragmente",
            localizedDynamicUiText(AppLanguage.DE, source, "Cost: 500 chips · Missing: 300 fragments")
        )
        assertEquals(
            "Maliyet: 500 çipler · Eksik: 300 parçalar",
            localizedDynamicUiText(AppLanguage.TR, source, "Cost: 500 chips · Missing: 300 fragments")
        )
        assertEquals(
            "消耗：500 芯片 · 缺少：300 碎片",
            localizedDynamicUiText(AppLanguage.ZH, source, "Cost: 500 chips · Missing: 300 fragments")
        )
    }

    @Test
    fun requiredRobotCountsAreLocalized() {
        val source = "Requis : 4 robots"
        assertEquals(
            "Benötigt: 4 Roboter",
            localizedDynamicUiText(AppLanguage.DE, source, "Required: 4 robots")
        )
        assertEquals(
            "Gerekli: 4 robotlar",
            localizedDynamicUiText(AppLanguage.TR, source, "Required: 4 robots")
        )
        assertEquals(
            "需要：4 机器人",
            localizedDynamicUiText(AppLanguage.ZH, source, "Required: 4 robots")
        )
    }
}
