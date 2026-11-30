package com.landsofjail.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import com.landsofjail.assistant.data.OnDeviceIdeaTranslator
import com.landsofjail.assistant.model.AppLanguage

private data class IdeaTranslationState(
    val text: String,
    val failed: Boolean
)

/**
 * Displays an idea in the recipient's selected app language while retaining
 * a one-tap way to inspect the exact text submitted by its author.
 */
@Composable
internal fun TranslatedIdeaText(
    originalText: String,
    sourceLanguage: String,
    targetLanguage: AppLanguage,
    style: TextStyle,
    modifier: Modifier = Modifier
) {
    val targetCode = targetLanguage.code
    val translation by produceState(
        initialValue = IdeaTranslationState(originalText, false),
        originalText,
        sourceLanguage,
        targetCode
    ) {
        value = if (sourceLanguage == targetCode) {
            IdeaTranslationState(originalText, false)
        } else {
            value = try {
                IdeaTranslationState(
                    OnDeviceIdeaTranslator.translate(originalText, sourceLanguage, targetCode),
                    false
                )
            } catch (_: Exception) {
                IdeaTranslationState(originalText, true)
            }
        }
    }
    var showOriginal by remember(originalText, sourceLanguage, targetCode) {
        mutableStateOf(false)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = if (showOriginal) originalText else translation.text,
            style = style
        )
        if (sourceLanguage != targetCode) {
            TextButton(onClick = { showOriginal = !showOriginal }) {
                Text(
                    if (showOriginal) "Afficher la traduction" else "Voir le texte original",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall
                )
            }
        }
        if (translation.failed) {
            Text(
                text = "Traduction indisponible — texte original affiché",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = Color(0xFFFBBF24)
            )
        }
    }
}
