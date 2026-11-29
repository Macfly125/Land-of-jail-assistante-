package com.landsofjail.assistant.ui

import com.landsofjail.assistant.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalizedPowerFormattingTest {
    @Test
    fun italianPreservesThousandsSeparators() {
        listOf("1 234 567", "1\\u00A0234\\u00A0567", "1\\u202F234\\u202F567", "1'234'567").forEach { value ->
            assertEquals("Potenza $value", localizedDynamicUiText(AppLanguage.IT, "Puissance $value", "Power $value"))
        }
    }

    @Test
    fun russianPreservesThousandsSeparators() {
        listOf("1 234 567", "1\\u00A0234\\u00A0567", "1\\u202F234\\u202F567", "1'234'567").forEach { value ->
            assertEquals("Мощность $value", localizedDynamicUiText(AppLanguage.RU, "Puissance $value", "Power $value"))
        }
    }

    @Test
    fun frenchKeepsOriginalPowerLabelAndValue() {
        val value = "1\\u202F234\\u202F567"
        assertEquals("Puissance $value", localizedDynamicUiText(AppLanguage.FR, "Puissance $value", "Power $value"))
    }
}
