package com.landsofjail.assistant.model

import org.junit.Assert.assertEquals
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
}
