package com.picochat.app

import com.picochat.app.data.store.Prefs
import com.picochat.app.data.update.Releases
import com.picochat.app.data.update.UpdateFile
import com.picochat.app.domain.UpdateCheck
import com.picochat.app.domain.Updates
import com.picochat.app.platform.UpdateScripts
import com.picochat.app.util.Disk
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.File
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The check and the download, from a small copy of GitHub on this computer. */
class UpdatesTest {
    private val content = ByteArray(300_000) { (it * 7).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private var releases: String? = "[]"

    private val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
        routing {
            get("/releases") {
                val body = releases
                if (body == null) call.respondText("", status = HttpStatusCode.Forbidden) else call.respondText(body, ContentType.Application.Json)
            }
            // GitHub sends the downloads to another address
            get("/app.deb") { call.respondRedirect("/real.deb") }
            get("/real.deb") { call.respondBytes(content) }
        }
    }.start(wait = false)
    private val base = "http://127.0.0.1:${runBlocking { server.engine.resolvedConnectors().first().port }}"
    private val github = Releases.api

    private fun release(version: String, beta: Boolean = false) = """{"tag_name":"v$version","html_url":"$base","prerelease":$beta,"assets":[]}"""

    private fun check(): UpdateCheck = runBlocking { Updates.look() }.let { Updates.check.value }

    @BeforeTest
    fun start() {
        Prefs.betaUpdates.set(false)
        Prefs.updateLaterVersion.set("")
        Releases.api = "$base/releases"
    }

    @AfterTest
    fun stop() {
        releases = "[]"
        check()
        server.stop(0, 0)
        Releases.api = github
        Prefs.betaUpdates.set(false)
        File(Disk.dir("update")).deleteRecursively()
    }

    @Test
    fun nothingIsPublishedYet() {
        assertEquals(UpdateCheck.NothingPublished, check())
        assertNull(Updates.available.value)
    }

    @Test
    fun onlyNewerVersionsAreOffered() {
        releases = "[${release("0.0.0-alpha")}]"
        assertEquals(UpdateCheck.UpToDate, check())
        // GitHub sorts by date: a fix of an old version can come first
        releases = "[${release("99.0.1")},${release("99.2.0")},${release("99.3.0-beta", beta = true)}]"
        assertEquals(UpdateCheck.Available, check())
        assertEquals("99.2.0", Updates.available.value?.version)
        Prefs.betaUpdates.set(true)
        check()
        assertEquals("99.3.0-beta", Updates.available.value?.version)
    }

    @Test
    fun betasAloneAreNotOffered() {
        releases = "[${release("99.0.0-beta", beta = true)}]"
        assertEquals(UpdateCheck.NothingPublished, check())
    }

    @Test
    fun aFailedCheckForgetsNothing() {
        releases = "[${release("99.0.0")}]"
        check()
        releases = null
        assertEquals(UpdateCheck.Failed, check())
        assertEquals("99.0.0", Updates.available.value?.version)
    }

    @Test
    fun theFileIsCheckedBeforeItIsInstalled() = runBlocking {
        val good = UpdateFile("app.deb", "$base/app.deb", content.size.toLong(), sha, installer = true)
        val path = Updates.fetch("99.0.0", good)
        assertContentEquals(content, File(path).readBytes())
        val time = File(path).lastModified()
        assertEquals(path, Updates.fetch("99.0.0", good))
        assertEquals(time, File(path).lastModified(), "it is not downloaded twice")

        for (bad in listOf(good.copy(sha256 = "00"), good.copy(size = 5))) {
            assertFailsWith<okio.IOException> { Updates.fetch("99.0.1", bad) }
            assertEquals(emptyList(), File(Disk.dir("update"), "99.0.1").list().orEmpty().toList())
        }
    }

    @Test
    fun oldDownloadsAreDeleted() {
        val dir = File(Disk.dir("update"))
        for (v in listOf("0.0.0-alpha", "99.0.0", "99.1.0")) File(dir, v).mkdirs()
        File(dir, "99.1.0").setLastModified(System.currentTimeMillis() - 2 * 86_400_000L)
        Updates.clean()
        assertEquals(listOf("99.0.0"), dir.list()?.toList())
    }

    private fun releaseWithFile(version: String) =
        """{"tag_name":"v$version","assets":[${listOf("PicoChat-macos-arm64.dmg", "PicoChat-macos-x64.dmg", "picochat-linux.deb", "picochat-linux-arm64.deb", "PicoChat-Setup.exe")
            .joinToString(",") { """{"name":"$it","browser_download_url":"$base/app.deb","size":${content.size}}""" }}]}"""

    @Test
    fun aNewVersionIsProposedUnlessPutOff() {
        releases = "[${release("99.0.0")}]"
        check()
        assertFalse(Updates.offer.value, "a check made by hand proposes nothing")
        Updates.propose()
        assertTrue(Updates.offer.value)
        Updates.later()
        Updates.propose()
        assertFalse(Updates.offer.value)
        // A day later, or with another version, it comes back
        Prefs.updateLaterAt.set(Prefs.updateLaterAt.value - 2 * 86_400_000L)
        Updates.propose()
        assertTrue(Updates.offer.value)
        releases = "[]"
        check()
        assertFalse(Updates.offer.value)
    }

    @Test
    fun anAutomaticInstallationIsTriedOnce() {
        releases = "[${releaseWithFile("99.0.0")}]"
        check()
        val info = Updates.available.value!!.copy(file = UpdateFile("a.deb", "$base/app.deb", 1, null, installer = true))
        assertFalse(Updates.installsByItself(info))
        Prefs.autoInstallUpdates.set(true)
        assertTrue(Updates.installsByItself(info))
        Prefs.updateTried.set("99.0.0")
        assertFalse(Updates.installsByItself(info), "it did not work the first time: only proposed")
        Prefs.autoInstallUpdates.set(false)
        Prefs.updateTried.set("")
    }

    // ---- The scripts, with fake tools of the system

    private val box = createTempDirectory("it's an update").toFile()

    private fun tool(name: String, body: String) =
        File(box, "bin/$name").run { parentFile.mkdirs(); writeText("#!/bin/sh\n$body\n"); setExecutable(true) }

    private fun run(script: String): String {
        if (File.separatorChar == '\\') return "" // no /bin/sh
        val p = ProcessBuilder("/bin/sh", "-c", script).redirectErrorStream(true)
        p.environment()["PATH"] = "$box/bin:" + System.getenv("PATH")
        p.environment()["LOG"] = "$box/log"
        p.start().run { inputStream.readBytes(); waitFor() }
        Thread.sleep(300) // the app that opens again does so on its own
        return File(box, "log").takeIf { it.exists() }?.readText().orEmpty().also { File(box, "log").delete() }
    }

    private fun macApp(copies: Boolean): File {
        val app = File(box, "Applications/PicoChat.app")
        File(app, "Contents/MacOS").mkdirs()
        File(app, "Contents/MacOS/PicoChat").writeText("old")
        tool("hdiutil", """[ "${'$'}1" = attach ] && mkdir -p "${'$'}5/PicoChat.app/Contents/MacOS" && echo new > "${'$'}5/PicoChat.app/Contents/MacOS/PicoChat"; exit 0""")
        tool("ditto", if (copies) """cp -R "${'$'}1" "${'$'}2"""" else """mkdir "${'$'}2"; exit 1""")
        tool("xattr", "exit 0")
        tool("open", """echo "open ${'$'}1" >> "${'$'}LOG"""")
        return app
    }

    @Test
    fun macReplacesTheAppOrKeepsTheOldOne() {
        if (File.separatorChar == '\\') return
        val dmg = File(box, "a b.dmg").path
        for (copies in listOf(true, false)) {
            val app = macApp(copies)
            val log = run(UpdateScripts.mac(dmg, "$app/Contents/MacOS/PicoChat"))
            assertEquals(if (copies) "new" else "old", File(app, "Contents/MacOS/PicoChat").readText().trim())
            assertEquals("open ${if (copies) app else dmg}", log.trim())
            assertFalse(File("$app.old").exists())
        }
    }

    @Test
    fun linuxInstallsThePackageThenOpensTheApp() {
        if (File.separatorChar == '\\') return
        val deb = File(box, "a b.deb").path
        tool("pkexec", "\"$@\"")
        tool("apt-get", """echo "apt ${'$'}4" >> "${'$'}LOG"""")
        tool("picochat", """echo "opened" >> "${'$'}LOG"""")
        tool("xdg-open", """echo "xdg ${'$'}1" >> "${'$'}LOG"""")
        assertEquals("apt $deb\nopened\n", run(UpdateScripts.linux(deb, "$box/bin/picochat")))
        tool("pkexec", "exit 126") // the person closed the password window
        assertEquals("xdg $deb\n", run(UpdateScripts.linux(deb, "$box/bin/picochat")))
        assertTrue(box.deleteRecursively())
    }
}
