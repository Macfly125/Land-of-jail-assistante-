package com.landsofjail.assistant.data

import com.google.mlkit.nl.translate.TranslateLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnDeviceIdeaTranslatorTest {
    @Test
    fun mapsTheThreeActiveIdeaLanguagesToMlKit() {
        assertEquals(TranslateLanguage.FRENCH, OnDeviceIdeaTranslator.mlKitLanguage("fr"))
        assertEquals(TranslateLanguage.ITALIAN, OnDeviceIdeaTranslator.mlKitLanguage("it"))
        assertEquals(TranslateLanguage.RUSSIAN, OnDeviceIdeaTranslator.mlKitLanguage("ru"))
    }

    @Test
    fun languageMappingIsCaseInsensitive() {
        assertEquals(TranslateLanguage.FRENCH, OnDeviceIdeaTranslator.mlKitLanguage("FR"))
        assertEquals(TranslateLanguage.ITALIAN, OnDeviceIdeaTranslator.mlKitLanguage("IT"))
        assertEquals(TranslateLanguage.RUSSIAN, OnDeviceIdeaTranslator.mlKitLanguage("RU"))
    }

    @Test
    fun unsupportedLanguageDoesNotSilentlyChooseAnotherLanguage() {
        assertNull(OnDeviceIdeaTranslator.mlKitLanguage("xx"))
    }
}
