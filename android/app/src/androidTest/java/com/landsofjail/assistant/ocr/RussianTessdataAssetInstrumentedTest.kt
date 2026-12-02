package com.landsofjail.assistant.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RussianTessdataAssetInstrumentedTest {

    @Test
    fun russianLstmModelIsPackagedForOfflineOcr() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelBytes = context.assets.open("tessdata/rus.traineddata").use { it.readBytes() }

        assertEquals("Le modèle russe doit correspondre à la version épinglée", 3_861_738, modelBytes.size)
        assertTrue("Le modèle russe ne doit pas être vide", modelBytes.isNotEmpty())
    }

    @Test
    fun russianTesseractRecognizesCyrillicLocally() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(1200, 220, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 76f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            }
            canvas.drawText("Герой Альянс Магазин", 24f, 130f, paint)

            val recognized = RussianTesseractOcr.recognize(context, bitmap)
                .joinToString(" ") { it.text }
                .lowercase()

            assertFalse("Tesseract doit retourner du texte cyrillique : $recognized", recognized.isBlank())
            assertTrue(
                "Au moins un libellé russe de test doit être reconnu : $recognized",
                listOf("герой", "альянс", "магазин").any(recognized::contains)
            )
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun russianTextLinesFlowIntoResourceParserWithoutSplittingLabelsFromAmounts() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(1800, 1120, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 66f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            }
            val rows = listOf(
                "Еда: 12500",
                "Дерево: 8200",
                "Сталь: 4100",
                "Бензин: 2300",
                "Алмазы: 750",
                "Наличные: 90",
                "Золотая карта: 3",
                "Выносливость: 45",
                "Опыт экипировки: 1200",
                "Опыт героя: 650"
            )
            rows.forEachIndexed { index, row ->
                canvas.drawText(row, 24f, 85f + index * 105f, paint)
            }

            val boxes = RussianTesseractOcr.recognize(context, bitmap)
            val recognized = boxes.joinToString("\n") { it.text }
            val parsed = LandsOfJailOcrParser.parseLocalOcrText(recognized, boxes)

            val values = parsed.resources.associate { it.nom to it.quantiteNumerique }
            assertEquals("Les dix lignes doivent être exploitables après OCR", 10, values.size)
            assertEquals(12500.0, values["Nourriture (Food)"] ?: Double.NaN, 0.1)
            assertEquals(8200.0, values["Bois (Wood)"] ?: Double.NaN, 0.1)
            assertEquals(4100.0, values["Acier (Steel)"] ?: Double.NaN, 0.1)
            assertEquals(2300.0, values["Essence (Gasoline)"] ?: Double.NaN, 0.1)
            assertEquals(750.0, values["Diamants (Gems)"] ?: Double.NaN, 0.1)
            assertEquals(90.0, values["Argent liquide (Cash)"] ?: Double.NaN, 0.1)
            assertEquals(3.0, values["Carte en or (Gold Card)"] ?: Double.NaN, 0.1)
            assertEquals(45.0, values["Endurance (Stamina)"] ?: Double.NaN, 0.1)
            assertEquals(1200.0, values["EXP d'équipement (Equipment EXP)"] ?: Double.NaN, 0.1)
            assertEquals(650.0, values["XP de héros (Hero XP)"] ?: Double.NaN, 0.1)
            assertFalse("Aucune ressource Gold autonome ne doit être inventée", values.containsKey("Or (Gold)"))
        } finally {
            bitmap.recycle()
        }
    }


    @Test
    fun detailedRecognitionPipelineIncludesOfflineRussianFallback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(1200, 220, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 76f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            }
            canvas.drawText("Герой Альянс Магазин", 24f, 130f, paint)

            val recognition = LandsOfJailOcrParser.recognizeBitmapDetailed(bitmap, context)
            val cyrillic = recognition.boxes.joinToString(" ") { it.text }.lowercase()

            assertTrue(
                "Le pipeline OCR complet doit inclure le résultat Tesseract russe hors ligne : $cyrillic",
                listOf("герой", "альянс", "магазин").any(cyrillic::contains)
            )
        } finally {
            bitmap.recycle()
        }
    }

}
