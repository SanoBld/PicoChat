package com.picochat.app.util

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent

/** OkHttp on Android and desktop, URLSession on iOS. */
internal expect val platformHttpEngine: HttpClientEngineFactory<*>

/** Wikipedia refuses a bare application name: it wants a version and a way to reach the authors. */
private val APP_AGENT = "PicoChat/${AppInfo.VERSION} (${AppInfo.REPO_URL})"

/** Shared HTTP clients, one per kind of traffic. */
object Http {
    /** Short API calls. */
    val api: HttpClient = HttpClient(platformHttpEngine) {
        install(UserAgent) { agent = APP_AGENT }
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 25_000
        }
    }

    /** Big downloads (redirects handled by hand). */
    val download: HttpClient = HttpClient(platformHttpEngine) {
        followRedirects = false
        install(UserAgent) { agent = APP_AGENT }
        install(HttpTimeout) {
            connectTimeoutMillis = 20_000
            socketTimeoutMillis = 60_000
        }
    }

    /** Answers that arrive little by little: no total limit, but a silent connection is dead. */
    val stream: HttpClient = HttpClient(platformHttpEngine) {
        install(UserAgent) { agent = APP_AGENT }
        install(HttpTimeout) {
            connectTimeoutMillis = 20_000
            socketTimeoutMillis = 120_000
        }
    }

    /** Public web pages. The caller sets the User-Agent (a second one would be added to a default one). */
    val web: HttpClient = HttpClient(platformHttpEngine) {
        install(HttpTimeout) {
            connectTimeoutMillis = 8_000
            requestTimeoutMillis = 12_000
        }
    }
}
