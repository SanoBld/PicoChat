package com.picochat.app

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.picochat.app.domain.AppServices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The app starts, loads its data and survives a rotation. Needs a phone or an emulator. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @Test
    fun appStarts() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val end = System.currentTimeMillis() + 20_000
            while (!AppServices.ready && System.currentTimeMillis() < end) Thread.sleep(100)
            assertTrue("The app data was not loaded in 20 s", AppServices.ready)
            scenario.recreate()
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }
}
