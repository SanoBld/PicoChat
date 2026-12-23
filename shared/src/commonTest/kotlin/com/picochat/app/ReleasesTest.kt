package com.picochat.app

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.update.InstallKind
import com.picochat.app.data.update.Releases
import com.picochat.app.data.update.UpdateFile
import com.picochat.app.data.update.compareVersions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleasesTest {
    // The files of .github/workflows/release.yml
    private val files = listOf(
        "app-universal-release.apk", "app-arm64-v8a-release.apk", "app-armeabi-v7a-release.apk", "app-x86_64-release.apk", "PicoChat.ipa",
        "PicoChat-Setup.exe", "PicoChat-Setup-arm64.exe", "picochat-windows.zip", "picochat-windows-arm64.zip",
        "picochat-linux.deb", "picochat-linux-arm64.deb", "picochat-linux.rpm", "picochat-linux-arm64.rpm",
        "PicoChat.AppImage", "PicoChat-arm64.AppImage", "PicoChat-macos-arm64.dmg", "PicoChat-macos-x64.dmg",
    ).map { UpdateFile(it, "https://example.org/$it", 1, null, installer = false) }

    private fun pick(platform: String, linux: String? = null, setup: Boolean = false) =
        Releases.pick(files, InstallKind(platform, linux, setup))?.let { it.name to it.installer }

    @Test
    fun eachDeviceGetsItsFile() {
        assertEquals("app-arm64-v8a-release.apk" to true, pick("android_arm64"))
        assertEquals("app-universal-release.apk" to true, pick("android_other"))
        assertEquals("PicoChat-Setup.exe" to true, pick("windows_x64", setup = true))
        assertEquals("PicoChat-Setup-arm64.exe" to true, pick("windows_arm64", setup = true))
        assertEquals("picochat-windows.zip" to false, pick("windows_x64"), "an unzipped copy is not replaced by the setup")
        assertEquals("PicoChat-macos-arm64.dmg" to true, pick("macos_arm64"))
        assertEquals("PicoChat-macos-x64.dmg" to true, pick("macos_x64"))
        assertEquals("picochat-linux.deb" to true, pick("linux_x64", linux = "deb"))
        assertEquals("picochat-linux-arm64.rpm" to true, pick("linux_arm64", linux = "rpm"))
        assertEquals("PicoChat.AppImage" to false, pick("linux_x64"))
        assertNull(pick("ios_arm64"))
        assertNull(Releases.pick(emptyList(), InstallKind("windows_x64", windowsSetup = true)))
    }

    @Test
    fun versionsAreInOrder() {
        val order = listOf("0.0.0-dev.34", "0.9.9", "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.10", "1.0.0-rc.1", "1.0.0", "1.0.1", "1.10.0", "2.0")
        for (i in order.indices) for (j in order.indices) {
            assertEquals(i.compareTo(j), compareVersions(order[i], "v" + order[j]).coerceIn(-1, 1), "${order[i]} / ${order[j]}")
        }
        assertEquals(0, compareVersions("1.0", "1.0.0"))
    }

    @Test
    fun aReleaseOfGitHubIsRead() {
        fun read(json: String) = Releases.parse(AppJson.parseToJsonElement(json), InstallKind("linux_x64", "deb"))
        val r = read(
            """{"tag_name":"v1.2.0","html_url":"https://github.com/p","draft":false,"prerelease":true,"published_at":"2026-12-24T10:00:00Z",
            "body":"- New\r\n","assets":[{"name":"picochat-linux.deb","browser_download_url":"https://d/x.deb","size":12,"digest":"sha256:AB"}]}""",
        )!!
        assertEquals("1.2.0", r.version)
        assertTrue(r.isBeta)
        assertEquals("- New", r.notes)
        assertEquals(UpdateFile("picochat-linux.deb", "https://d/x.deb", 12, "ab", installer = true), r.file)
        assertNull(read("""{"tag_name":"v2.0.0","draft":true}"""))
        // Nothing but a tag: still a version, without a file or a date
        assertEquals(listOf("3.0.0", null, null, ""), read("""{"tag_name":"v3.0.0","body":null}""")!!.let { listOf(it.version, it.file, it.publishedAt, it.notes) })
    }
}
