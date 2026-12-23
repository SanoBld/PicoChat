// Ported from LastStats: data/model/UpdateInfo.kt and data/remote/UpdateService.kt
package com.picochat.app.data.update

import com.picochat.app.data.model.AppJson
import com.picochat.app.util.AppInfo
import com.picochat.app.util.Http
import com.picochat.app.util.at
import com.picochat.app.util.isoToMillis
import com.picochat.app.util.list
import com.picochat.app.util.number
import com.picochat.app.util.text
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.JsonElement
import okio.IOException

/** A file of a release. [installer]: the app can install it by itself, else it opens in the browser. */
data class UpdateFile(val name: String, val url: String, val size: Long, val sha256: String?, val installer: Boolean)

/** One GitHub release. */
data class UpdateInfo(
    val version: String,
    val pageUrl: String,
    /** The file made for this device, null when the release has none. */
    val file: UpdateFile? = null,
    val notes: String = "",
    /** Epoch milliseconds, null when GitHub gave no date. */
    val publishedAt: Long? = null,
    val isBeta: Boolean = false,
)

/** How this copy was installed: it decides which file of a release can replace it. */
data class InstallKind(
    /** "android_arm64", "windows_x64"... (see platformKey). */
    val platform: String,
    /** Linux: "deb" or "rpm" when the app came from that package. */
    val linuxPackage: String? = null,
    /** Windows: installed by the setup, and not unzipped somewhere. */
    val windowsSetup: Boolean = false,
)

/** The versions published on GitHub. */
object Releases {
    /** Changed by the tests. */
    internal var api = "https://api.github.com/repos/SanoBld/PicoChat/releases"

    /** A build made from a branch, not a published version: every release is newer. */
    val isDevBuild: Boolean get() = AppInfo.VERSION.startsWith("0.0.0")

    /** Every version, betas included, the newest first. Empty when nothing was published. Throws when GitHub cannot be reached. */
    suspend fun fetchAll(kind: InstallKind): List<UpdateInfo> {
        val all = ArrayList<UpdateInfo>()
        for (page in 1..10) {
            val res = Http.api.get("$api?per_page=$PER_PAGE&page=$page") { header("Accept", "application/vnd.github+json") }
            if (res.status.value != 200) throw IOException("HTTP ${res.status.value}")
            val items = AppJson.parseToJsonElement(res.bodyAsText()).list()
            all += items.mapNotNull { parse(it, kind) }
            if (items.size < PER_PAGE) break
        }
        return all.distinctBy { it.version }.sortedWith { a, b -> compareVersions(b.version, a.version) }
    }

    private const val PER_PAGE = 100

    internal fun parse(r: JsonElement, kind: InstallKind): UpdateInfo? {
        if (r.at("draft").text() == "true") return null
        val version = r.at("tag_name").text()?.removePrefix("v")?.takeIf { it.isNotEmpty() } ?: return null
        val files = r.at("assets").list().mapNotNull { a ->
            val name = a.at("name").text() ?: return@mapNotNull null
            val url = a.at("browser_download_url").text() ?: return@mapNotNull null
            val sha = a.at("digest").text()?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
            UpdateFile(name, url, a.at("size").number()?.toLong() ?: 0L, sha, installer = false)
        }
        return UpdateInfo(
            version = version,
            pageUrl = r.at("html_url").text() ?: "${AppInfo.REPO_URL}/releases",
            file = pick(files, kind),
            notes = r.at("body").text().orEmpty().trim(),
            publishedAt = r.at("published_at").text()?.let(::isoToMillis)?.takeIf { it > 0 },
            isBeta = r.at("prerelease").text() == "true",
        )
    }

    /** The file for this device. The names are those of .github/workflows/release.yml. */
    internal fun pick(files: List<UpdateFile>, kind: InstallKind): UpdateFile? {
        fun plain(name: String) = files.firstOrNull { it.name == name }
        fun installer(name: String) = plain(name)?.copy(installer = true)
        val arm = kind.platform.endsWith("_arm64")
        val suffix = if (arm) "-arm64" else ""
        return when (kind.platform.substringBefore('_')) {
            "android" -> when (kind.platform) {
                "android_arm64" -> installer("app-arm64-v8a-release.apk")
                "android_arm" -> installer("app-armeabi-v7a-release.apk")
                "android_x64" -> installer("app-x86_64-release.apk")
                else -> null
            } ?: installer("app-universal-release.apk")
            "windows" -> if (kind.windowsSetup) installer("PicoChat-Setup$suffix.exe") else plain("picochat-windows$suffix.zip")
            "macos" -> installer("PicoChat-macos-${if (arm) "arm64" else "x64"}.dmg")
            "linux" -> kind.linuxPackage?.let { installer("picochat-linux$suffix.$it") } ?: plain("PicoChat$suffix.AppImage")
            else -> null // iPhone: the page of the release says how to install it
        }
    }
}

/**
 * Compares "1.2.3" style versions (semver): a pre-release ("1.2.3-beta.1") comes before its release,
 * and "beta.10" after "beta.2".
 */
fun compareVersions(a: String, b: String): Int {
    fun clean(v: String) = v.trim().removePrefix("v").substringBefore('+')
    fun numbers(v: String) = clean(v).substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    fun pre(v: String) = clean(v).substringAfter('-', "")
    val x = numbers(a)
    val y = numbers(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    val p = pre(a)
    val q = pre(b)
    if (p.isEmpty() || q.isEmpty()) return q.length.compareTo(p.length)
    val ps = p.split('.')
    val qs = q.split('.')
    for (i in 0 until minOf(ps.size, qs.size)) {
        val m = ps[i].toIntOrNull()
        val n = qs[i].toIntOrNull()
        val c = when {
            m != null && n != null -> m.compareTo(n)
            m != null -> -1
            n != null -> 1
            else -> ps[i].compareTo(qs[i])
        }
        if (c != 0) return c
    }
    return ps.size.compareTo(qs.size)
}
