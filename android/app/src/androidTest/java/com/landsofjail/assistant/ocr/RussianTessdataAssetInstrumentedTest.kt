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
}
