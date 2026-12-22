package com.picochat.app

import com.picochat.app.data.hf.HfService
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.CardService
import com.picochat.app.domain.ImageLookup
import com.picochat.app.domain.MapService
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.WebSearch
import com.picochat.app.util.Disk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Asks the real services (search engines, weather, maps, Hugging Face) whether the app still understands them.
 * Off by default: run it with PICO_LIVE=1. The report is in shared/build/reports/live-services.txt.
 */
class LiveServicesTest {
    private val report = StringBuilder()
    private var failed = 0

    private suspend fun check(name: String, block: suspend () -> Any?) {
        val result = runCatching { withTimeout(60_000) { block() } }
        val value = result.getOrNull()
        val ok = value != null && value != emptyList<Any>()
        if (!ok) failed++
        report.append(if (ok) "OK   " else "FAIL ").append(name).append(": ")
            .append((result.exceptionOrNull() ?: value).toString().take(400)).append("\n\n")
    }

    @Test
    fun services() {
        if (System.getenv("PICO_LIVE") != "1") return
        runBlocking {
            for (engine in WebSearch.engines.keys) {
                Prefs.searchEngine.set(engine)
                check("search $engine") { WebSearch.run("Eiffel tower height", 5) }
            }
            Prefs.resetAll()
            check("weather") { CardService.build("météo à Lyon")?.summary }
            check("scores") { CardService.build("score PSG")?.summary }
            check("geocode") { MapService.geocode("Tour Eiffel, Paris") }
            check("route") { MapService.routeBetween("Lyon", "Paris", "car")?.summary }
            check("picture") { ImageLookup.find("Lyon, France") }
            check("models") { HfService.search("gemma").take(3) }
            check("projector") { HfService.pickProjector(HfService.listFiles("ggml-org/gemma-3-4b-it-GGUF")) }
            check("download") {
                val repo = "ggml-org/models"
                val file = HfService.listFiles(repo).filterNot { it.isProjector }.minBy { it.sizeBytes }
                ModelManager.download(repo, file)
                val task = ModelManager.key(repo, file.name)
                val end = ModelManager.tasks.first { it[task]?.state?.name != "RUNNING" }
                end[task]?.error?.let { error(it) }
                ModelManager.byId(task)?.takeIf { Disk.size(it.path) == file.sizeBytes }
            }
        }
        // DIAG
        val agent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
        for ((u, a) in listOf(
            "https://html.duckduckgo.com/html/?q=tea" to agent,
            "https://www.google.com/search?q=tea&hl=en&num=10" to "Lynx/2.8.9rel.1 libwww-FM/2.14",
            "https://www.mojeek.com/search?q=tea" to agent,
            "https://en.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=Lyon&gsrlimit=4&prop=pageimages&piprop=thumbnail&pithumbsize=900&format=json&origin=*" to "PicoChat",
            "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/scoreboard" to "PicoChat",
        )) runBlocking {
            val r = runCatching {
                val c = (java.net.URI(u).toURL().openConnection() as java.net.HttpURLConnection)
                c.setRequestProperty("User-Agent", a)
                val body = (if (c.responseCode < 400) c.inputStream else c.errorStream).readBytes().decodeToString()
                "${c.responseCode} len=${body.length} " + body.replace(Regex("(?s)<(script|style).*?</\\1>"), "").replace(Regex("\\s+"), " ").let { if ("mojeek" in u) it.takeLast(3500).take(1500) else it.take(1500) }
            }
            report.append("DIAG $u\n  $r\n\n")
        }
        File("build/reports").mkdirs()
        File("build/reports/live-services.txt").writeText(report.toString())
        assertTrue(failed == 0, "$failed services failed:\n$report")
    }
}
