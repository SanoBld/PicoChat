package com.picochat.app

import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.CardService
import com.picochat.app.domain.ImageLookup
import com.picochat.app.domain.MapService
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.WebSearch
import com.picochat.app.util.Disk
import com.picochat.app.util.Http
import com.picochat.app.util.at
import com.picochat.app.util.list
import com.picochat.app.util.text
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Asks the real services (search engines, weather, maps, Hugging Face) whether the app still understands them.
 * DuckDuckGo and Mojeek refuse data centres: these two can only be checked from a home connection.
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
            check("scores") {
                // A team that plays (or played) around today, whatever the season
                val board = AppJson.parseToJsonElement(
                    Http.api.get("https://site.api.espn.com/apis/site/v2/sports/basketball/nba/scoreboard").bodyAsText(),
                )
                val game = board.at("events").list().firstOrNull() ?: return@check "no match today"
                val team = game.at("competitions").list().first().at("competitors").list().first().at("team").at("displayName").text()
                CardService.build("score $team")?.summary
            }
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
        File("build/reports").mkdirs()
        File("build/reports/live-services.txt").writeText(report.toString())
        assertTrue(failed == 0, "$failed services failed:\n$report")
    }
}
