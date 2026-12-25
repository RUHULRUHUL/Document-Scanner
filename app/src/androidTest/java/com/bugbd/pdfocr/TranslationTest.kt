package com.bugbd.pdfocr

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bugbd.pdfocr.ocr.Translator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Downloads the Bangla and Arabic models on the first run, so it needs internet once. */
@RunWith(AndroidJUnit4::class)
class TranslationTest {
    private fun check(to: String, letters: IntRange) = runBlocking {
        val result = withTimeout(240_000) {
            Translator.translate("Hello, how are you?\n\nThis is my school.", "en", to) {}
        }
        Log.i("Translate", "$to => ${result.replace("\n", " | ")}")
        assertEquals("lines are kept", 3, result.lines().size)
        assertTrue(result, result.any { it.code in letters })
    }

    @Test fun englishToBangla() = check("bn", 0x0980..0x09FF)
    @Test fun englishToArabic() = check("ar", 0x0600..0x06FF)
}
