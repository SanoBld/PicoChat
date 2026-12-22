package com.picochat.app

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DeviceData
import com.picochat.app.domain.LocationService
import com.picochat.app.domain.SpokenText
import com.picochat.app.platform.PhoneSource
import com.picochat.app.util.Bzip2Source
import com.picochat.app.util.Downsampler
import kotlinx.serialization.json.jsonObject
import okio.Buffer
import okio.ByteString.Companion.decodeBase64
import okio.IOException
import okio.buffer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceAndDeviceTest {
    private val packed = "QlpoOTFBWSZTWSDofxwAAANXgAAQYAQYAEAAOHGWACAAMU0yMTExBKg00AYlGEcRxTpPxo2OKMN5yCBT4u5IpwoSBB0P44A=".decodeBase64()!!

    @AfterTest
    fun resetPrefs() {
        PhoneSource.entries.forEach { DeviceData.pref(it).set(false) }
    }

    @Test
    fun bzip2IsUnpacked() {
        assertEquals("Bonjour PicoChat, bonjour PicoChat!\n", Bzip2Source(Buffer().write(packed)).buffer().readUtf8())
    }

    @Test
    fun damagedBzip2IsRefused() {
        val bytes = packed.toByteArray()
        bytes[bytes.size - 20] = (bytes[bytes.size - 20].toInt() xor 0x10).toByte() // in the text itself
        assertFailsWith<IOException> { Bzip2Source(Buffer().write(bytes)).buffer().readUtf8() }
    }

    @Test
    fun markdownIsNotReadAloud() {
        val text = "## Titre\n\n**Gras** et [un lien](https://a.fr) \uD83D\uDE00\n```kotlin\nval a = 1\n```\nFin."
        val clean = SpokenText.clean(text)
        assertTrue("Gras et un lien" in clean, clean)
        for (bad in listOf("*", "#", "http", "val a", "\uD83D")) assertTrue(bad !in clean, clean)
    }

    @Test
    fun longTextIsCutBetweenSentences() {
        val parts = SpokenText.chunks("Il fait 3.5 degrés. Une phrase! Une autre? La fin", 25)
        assertEquals(listOf("Il fait 3.5 degrés.", "Une phrase! Une autre?", "La fin"), parts)
    }

    @Test
    fun microphoneRateIsLoweredAcrossCalls() {
        val d = Downsampler(48_000.0, 16_000.0)
        assertEquals(listOf(2f), d.process(floatArrayOf(1f, 2f, 3f, 4f)).toList())
        assertEquals(listOf(5f), d.process(floatArrayOf(5f, 6f)).toList())
        val e = Downsampler(44_100.0, 16_000.0)
        val out = (1..100).flatMap { e.process(FloatArray(441) { 0.5f }).toList() }
        assertEquals(16_000.0, out.size.toDouble(), 1.0)
        assertTrue(out.all { it in 0.4999f..0.5001f })
    }

    @Test
    fun phoneIsOnlyReadWhenAllowedAndAsked() {
        val question = "Quels sont mes derniers messages ?"
        assertNull(DeviceData.sourceFor(question))
        Prefs.accSms.set(true)
        assertEquals(PhoneSource.SMS, DeviceData.sourceFor(question))
        assertNull(DeviceData.sourceFor("Raconte une blague"))
        assertEquals(listOf("Marie"), DeviceData.names("numéro de Marie"))
    }

    @Test
    fun placesAreRead() {
        fun json(s: String) = AppJson.parseToJsonElement(s).jsonObject
        val found = LocationService.parseReverse(json("""{"display_name":"1 rue X, Mulhouse","address":{"town":"Mulhouse","country":"France"}}"""))
        assertEquals("Mulhouse, France", found?.label)
        assertEquals("1 rue X, Mulhouse", found?.address)
        assertNull(LocationService.parseReverse(json("""{"error":"x"}""")))
        assertEquals("Lyon, France", LocationService.parseIp(json("""{"success":true,"city":"Lyon","country":"France","latitude":45.7}"""))?.label)
        assertNull(LocationService.parseIp(json("""{"success":false}""")))
    }
}
