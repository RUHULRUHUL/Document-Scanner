package com.bugbd.pdfocr

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The home screen has to open; nothing else in the app can be reached without it. */
@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @Test fun homeScreenOpens() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertEquals(Lifecycle.State.RESUMED, it.state)
            it.recreate()
            assertEquals(Lifecycle.State.RESUMED, it.state)
        }
    }
}
