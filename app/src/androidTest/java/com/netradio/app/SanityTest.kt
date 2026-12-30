package com.netradio.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SanityTest {
    @Test
    fun instrumentationRunsInTheTargetApp() {
        assertEquals("com.netradio.app", InstrumentationRegistry.getInstrumentation().targetContext.packageName)
    }
}
