package com.picochat.app

import com.picochat.app.domain.LocationService
import com.picochat.app.platform.Geo
import com.picochat.app.platform.GeoPoint
import com.picochat.app.platform.LinuxLocation
import com.picochat.app.platform.WindowsLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class LocationTest {
    @Test
    fun readsWhatTheSystemsAnswer() {
        assertEquals(GeoPoint(47.75, -7.5), WindowsLocation.parsePoint("47.75 -7.5\r\n"))
        assertNull(WindowsLocation.parsePoint(""))
        assertNull(WindowsLocation.parsePoint("NaN NaN"))
        assertEquals("/org/x/Client/1", LinuxLocation.objectPath("(objectpath '/org/x/Client/1',)"))
        assertEquals("/", LinuxLocation.objectPath("(<objectpath '/'>,)"))
        assertEquals(47.75, LinuxLocation.number("(<47.75>,)"))
    }

    @Test
    fun aPositionThatNobodyCanNameStays() {
        val state = LocationService.atDevice(GeoPoint(47.750839, 7.335888), null)
        assertEquals("47.751, 7.336", state.label)
        assertEquals(47.750839, state.lat)
        assertEquals(false, state.approximate)
    }

    /** By hand, on the computer the test runs on: PICO_TEST_LOCATION=1. */
    @Test
    fun realPosition() {
        if (System.getenv("PICO_TEST_LOCATION") != "1") return
        println("PICO_LOCATION=" + runBlocking { Geo.current() })
    }
}
