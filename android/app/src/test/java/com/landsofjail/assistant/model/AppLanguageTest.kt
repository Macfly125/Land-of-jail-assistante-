package com.landsofjail.assistant.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguageTest {
    @Test
    fun keepsExistingLanguageCodesAndAddsJapaneseAndKorean() {
        assertEquals(
            listOf("fr", "tr", "ru", "zh-CN", "de", "en", "it", "ja", "ko"),
            AppLanguage.entries.map { it.code }
        )
    }

    @Test
    fun japaneseAndKoreanHaveNativeLabels() {
        assertEquals("日本語", AppLanguage.JA.label)
        assertEquals("한국어", AppLanguage.KO.label)
    }

    @Test
    fun japaneseAndKoreanTranslatePlayerRolesAndEvents() {
        assertEquals("集結リーダー", PlayerRole.LEADER_RALLIEMENT.labelFor(AppLanguage.JA))
        assertEquals("집결 지휘관", PlayerRole.LEADER_RALLIEMENT.labelFor(AppLanguage.KO))
        assertEquals("試練の檻", AdviceMode.TRIAL_CAGE.titleFor(AppLanguage.JA))
        assertEquals("시련의 우리", AdviceMode.TRIAL_CAGE.titleFor(AppLanguage.KO))
    }

    @Test
    fun eventAdviceAndAllianceRanksAreTranslatedForJapaneseAndKorean() {
        assertTrue(AdviceMode.TRIAL_CAGE.briefFor(AppLanguage.JA).contains("ダメージ競争"))
        assertTrue(AdviceMode.TRIAL_CAGE.briefFor(AppLanguage.KO).contains("피해량 경쟁"))
        assertEquals("R4 · 幹部", AllianceRank.R4.labelFor(AppLanguage.JA))
        assertEquals("R4 · 장교", AllianceRank.R4.labelFor(AppLanguage.KO))
    }

    @Test
    fun resourceMatcherRecognizesJapaneseAndKoreanNames() {
        assertEquals(true, ResourceNameMatcher.matchesWardenCost("食料", "food"))
        assertEquals(true, ResourceNameMatcher.matchesWardenCost("목재", "wood"))
        assertEquals(true, ResourceNameMatcher.matchesWardenCost("강철", "steel"))
        assertEquals(true, ResourceNameMatcher.matchesWardenCost("휘발유", "gasoline"))
    }
}
