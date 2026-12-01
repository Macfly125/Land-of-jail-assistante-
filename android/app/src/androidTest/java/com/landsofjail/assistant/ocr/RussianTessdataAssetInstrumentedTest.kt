package com.landsofjail.assistant.ocr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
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
}
