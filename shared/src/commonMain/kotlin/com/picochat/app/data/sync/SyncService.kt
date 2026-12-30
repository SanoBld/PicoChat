package com.picochat.app.data.sync

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.data.store.updatedMillis
import com.picochat.app.domain.BackgroundService
import com.picochat.app.util.Disk
import com.picochat.app.util.at
import com.picochat.app.util.list
import com.picochat.app.util.localIpv4
import com.picochat.app.util.newId
import com.picochat.app.util.nowMillis
import com.picochat.app.util.number
import com.picochat.app.util.obj
import com.picochat.app.util.platformName
import com.picochat.app.util.systemName
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.BoundDatagramSocket
import io.ktor.network.sockets.Datagram
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.aSocket
import io.ktor.server.application.install
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.routing.routing
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.core.buildPacket
import io.ktor.utils.io.core.writeFully
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.websocket.WebSockets as ServerWebSockets

/** Another device of the group. */
data class SyncDevice(val id: String, val name: String, val address: String, val port: Int, val connected: Boolean, val lastSeen: Long)

/** A device that was connected at least once: it may come back while the access is closed. */
@Serializable
data class SyncMember(val name: String = "", val kind: String = "", val address: String = "", val port: Int = 0)

/** A device taken out of the group ([out]) or let in again, and when (ms). The newest choice wins. */
@Serializable
data class SyncRemoval(val name: String = "", val kind: String = "", val at: Long = 0L, val out: Boolean = true)

/** What a device looks like in the lists. */
object SyncKind {
    const val PHONE = "phone"
    const val TABLET = "tablet"
    const val LAPTOP = "laptop"
    const val COMPUTER = "computer"
    val all: List<String> = listOf(PHONE, TABLET, LAPTOP, COMPUTER)

    fun guess(): String = when {
        platformName == "desktop" -> COMPUTER
        systemName() == "iPad" -> TABLET
        else -> PHONE
    }
}

/** Which way the data goes on this device. */
object SyncDirection {
    const val BOTH = "both"
    const val RECEIVE = "receive"
    const val SEND = "send"
}

/** Settings of the sync on this device (sync.json). */
@Serializable
data class SyncConfig(
    val enabled: Boolean = false,
    val deviceId: String = "",
    val deviceName: String = "",
    /** 16 letters and digits, "" = no group yet. */
    val secret: String = "",
    val categories: Set<String> = SyncCategory.all.toSet(),
    /** Show answers being written on the other devices. */
    val live: Boolean = true,
    /** Deleted chats: id to when (ms). */
    val tombstones: Map<String, Long> = emptyMap(),
    /** Settings: key to when changed (ms). */
    val prefTimes: Map<String, Long> = emptyMap(),
    /** New devices may join. Closed: only [known] ones connect, and nothing is searched for. Shared by the whole group. */
    val open: Boolean = true,
    /** When [open] was last chosen, here or on another device (ms). */
    val accessAt: Long = 0L,
    /** The access closes by itself at this time (ms), 0 = it stays open. */
    val openUntil: Long = 0L,
    /** Opening the access gives it an [openUntil]. */
    val autoClose: Boolean = false,
    val known: Map<String, SyncMember> = emptyMap(),
    val removed: Map<String, SyncRemoval> = emptyMap(),
    /** One of [SyncKind]. */
    val kind: String = "",
    /** One of [SyncDirection]. */
    val direction: String = SyncDirection.BOTH,
    /** Only the chats used in the last days, 0 = all. */
    val chatDays: Int = 0,
) {
    val sends: Boolean get() = direction != SyncDirection.RECEIVE
    val receives: Boolean get() = direction != SyncDirection.SEND

    /** May this device connect? */
    fun allows(id: String): Boolean = removed[id]?.out != true && (open || id in known)

    override fun toString(): String = "SyncConfig($deviceName, enabled=$enabled)" // never print the secret
}

/**
 * Sync between a person's own devices, directly on the local network.
 *  - No server, no account: devices find each other with a small encrypted UDP beacon and talk over a WebSocket.
 *  - Everything is encrypted with a key made from the group code (see [SyncCrypto]).
 *  - Newest wins: chats by last update, memory as a whole list, settings one by one.
 *  - The access can be closed: no new device, no search, only the known ones come back ([SyncConfig.open]).
 *  - Same protocol as the Flutter app: both can be in the same group.
 */
object SyncService {
    const val PORT = 47832 // WebSocket (a free port is used when it is taken)
    private const val BEACON_PORT = 47831
    private const val PATH = "/picochat-sync"
    private const val DAY = 24L * 3600 * 1000
    private const val TOMBSTONE_LIFE = 30 * DAY
    const val AUTO_CLOSE_MINUTES = 10
    /** Closed: beacons sent when the network starts or changes, for the known devices whose address changed too. */
    private const val CALLS = 5

    private val _config = MutableStateFlow(SyncConfig())
    val config: StateFlow<SyncConfig> = _config
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    private val _devices = MutableStateFlow<List<SyncDevice>>(emptyList())
    /** Connected devices first, then the ones seen on the network. */
    val devices: StateFlow<List<SyncDevice>> = _devices
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError
    private val _port = MutableStateFlow<Int?>(null)
    /** Port to give for a connection by address. */
    val port: StateFlow<Int?> = _port
    private val _refusedBy = MutableStateFlow<String?>(null)
    /** Name of the device whose closed access keeps this one out. */
    val refusedBy: StateFlow<String?> = _refusedBy

    val configured: Boolean get() = _config.value.let { it.enabled && it.secret.isNotEmpty() }
    /** Closed and nobody to wait for: the network stays off. */
    private val useful: Boolean get() = configured && _config.value.let { it.open || it.known.isNotEmpty() }
    val connectedCount: Int get() = _devices.value.count { it.connected }

    /** The group code as shown: ABCD-EFGH-JKLM-NPQR. */
    fun formattedSecret(): String = _config.value.secret.chunked(4).joinToString("-")

    /** Addresses to type on another device when it does not find this one. */
    fun localAddresses(): List<String> = localIpv4()

    /** [key] and [port]: what was dialed, for an outgoing connection. */
    private class Peer(val session: WebSocketSession, val outgoing: Boolean, val address: String, val key: String = "", val port: Int = 0) {
        var id = ""
        var name = ""
        var greeted = false
        var ready = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val switch = Mutex() // start / stop, one at a time
    private val lock = Mutex() // protects the maps below
    private val peers = mutableMapOf<String, Peer>()
    private val seen = mutableMapOf<String, SyncDevice>()
    private val dialing = mutableSetOf<String>()
    private val retryAt = mutableMapOf<String, Long>()
    /** Known devices called at their last address: number of calls without an answer, and when to call again. */
    private val calls = mutableMapOf<String, Pair<Int, Long>>()

    private var crypto: SyncCrypto? = null
    private var network: Job? = null
    private var beacon: BoundDatagramSocket? = null
    private val client by lazy {
        HttpClient(CIO) { install(WebSockets) { pingIntervalMillis = 10_000 } }
    }

    // ---- Start / stop

    private fun file() = Disk.dir("data") + "/sync.json"

    /** Reads the settings and starts when a group is set. Call it after the stores are loaded. */
    fun init() {
        var c = Disk.readText(file())?.let { runCatching { AppJson.decodeFromString(SyncConfig.serializer(), it) }.getOrNull() } ?: SyncConfig()
        if (c.deviceId.isEmpty()) c = c.copy(deviceId = newId())
        if (c.deviceName.isEmpty()) c = c.copy(deviceName = "${systemName()} ${c.deviceId.takeLast(3).uppercase()}")
        if (c.kind.isEmpty()) c = c.copy(kind = SyncKind.guess())
        if (c.openUntil in 1..nowMillis()) c = c.closed(c.openUntil)
        val oldest = nowMillis() - TOMBSTONE_LIFE
        _config.value = c.copy(tombstones = c.tombstones.filterValues { it >= oldest })
        saveConfig()
        ChatStore.onLocal = ::onLocalChat
        ChatStore.onDeleted = ::onLocalDelete
        ProjectStore.onLocal = ::onLocalProject
        ProjectStore.onDeleted = ::onLocalDelete
        MemoryStore.onLocalChange = ::onLocalMemory
        Prefs.onChange = ::onLocalPref
        if (useful) scope.launch { start() }
    }

    private fun SyncConfig.closed(at: Long) = copy(open = false, openUntil = 0L, accessAt = at)

    private fun saveConfig() {
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(SyncConfig.serializer(), _config.value)) }
    }

    private fun setConfig(change: (SyncConfig) -> SyncConfig) {
        _config.update(change)
        saveConfig()
    }

    /** Also call it when the app comes back to the front. */
    suspend fun start() = switch.withLock {
        if (!useful) return@withLock
        if (_running.value) {
            lock.withLock { calls.clear() }
            if (_config.value.open) sendBeacon()
            return@withLock
        }
        _lastError.value = null
        _refusedBy.value = null
        crypto = SyncCrypto.of(_config.value.secret)
        _running.value = true
        tellBackground()
        network = scope.launch(Dispatchers.IO) { runNetwork() }
    }

    suspend fun stop() = switch.withLock { stopNow() }

    private suspend fun stopNow() {
        _running.value = false
        network?.cancelAndJoin()
        network = null
        val open = lock.withLock {
            val all = peers.values.toList()
            peers.clear()
            seen.clear()
            dialing.clear()
            retryAt.clear()
            calls.clear()
            all
        }
        open.forEach { closeQuietly(it) }
        crypto = null
        _port.value = null
        _refusedBy.value = null
        _devices.value = emptyList()
        tellBackground()
    }

    private suspend fun closeQuietly(p: Peer) {
        withTimeoutOrNull(1.seconds) { runCatching { p.session.close() } }
    }

    private suspend fun runNetwork() {
        var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
        val selector = SelectorManager(Dispatchers.IO)
        try {
            // A taken port is not reported by the server's start, so it is tried first.
            val first = if (portIsFree(selector, PORT)) PORT else 0
            for (wanted in listOf(first, 0).distinct()) {
                val s = createServer(wanted)
                try {
                    s.startSuspend(wait = false)
                    _port.value = s.engine.resolvedConnectors().first().port
                    server = s
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runCatching { s.stop(0, 0) }
                    if (wanted == 0) _lastError.value = e.message ?: "server"
                }
            }
            try {
                val socket = aSocket(selector).udp().bind(InetSocketAddress("0.0.0.0", BEACON_PORT)) {
                    broadcast = true
                    reuseAddress = true
                }
                beacon = socket
                scope.launch(network ?: Job()) { for (d in socket.incoming) onBeacon(d) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Connecting by address still works.
                if (_lastError.value == null) _lastError.value = e.message ?: "beacon"
            }
            var addresses = emptyList<String>()
            var beacons = CALLS
            while (currentlyActive()) {
                closeWhenDue()
                val now = localIpv4()
                if (now != addresses) {
                    // Another network: the known devices are looked for again.
                    addresses = now
                    beacons = CALLS
                    lock.withLock { calls.clear() }
                }
                val open = _config.value.open
                if (open || (beacons > 0 && missing().isNotEmpty())) {
                    sendBeacon()
                    beacons--
                }
                callKnown()
                dropStale()
                delay(if (open) 3.seconds else 5.seconds)
            }
        } finally {
            runCatching { beacon?.close() }
            beacon = null
            runCatching { selector.close() }
            runCatching { server?.stop(0, 500) }
        }
    }

    private suspend fun portIsFree(selector: SelectorManager, port: Int): Boolean = try {
        aSocket(selector).tcp().bind(InetSocketAddress("0.0.0.0", port)).close()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun currentlyActive(): Boolean = kotlinx.coroutines.currentCoroutineContext().isActive

    private fun createServer(port: Int) = embeddedServer(ServerCIO, port = port, host = "0.0.0.0") {
        install(ServerWebSockets) { pingPeriodMillis = 10_000 }
        routing {
            webSocket(PATH) { talk(Peer(this, outgoing = false, address = call.request.origin.remoteHost)) }
        }
    }

    // ---- Access

    private suspend fun missing(): Map<String, SyncMember> = lock.withLock { _config.value.known.filterKeys { it !in peers } }

    /** Calls the known devices that are not connected at their last address, less and less often. */
    private suspend fun callKnown() {
        val now = nowMillis()
        for ((id, m) in missing()) {
            if (m.address.isEmpty()) continue
            val due = lock.withLock {
                val (count, next) = calls[id] ?: (0 to 0L)
                (now >= next && now >= (retryAt[id] ?: 0L)).also {
                    if (it) calls[id] = (count + 1) to now + minOf(120_000L, 10_000L shl minOf(count, 4))
                }
            }
            if (due) scope.launch { dial(id, m.address, m.port) }
        }
    }

    private suspend fun closeWhenDue() {
        val until = _config.value.openUntil
        // Not from here: closing may stop this very loop.
        if (until in 1..nowMillis()) scope.launch { setOpen(false) }
    }

    /** Lets new devices join, or keeps everybody out but the known ones, on every device of the group. */
    suspend fun setOpen(on: Boolean) {
        val now = nowMillis()
        setConfig { if (on) it.copy(open = true, accessAt = now, openUntil = it.deadline(now)) else it.closed(now) }
        sendAccess()
        followAccess()
    }

    private fun SyncConfig.deadline(now: Long): Long = if (autoClose) now + AUTO_CLOSE_MINUTES * 60_000L else 0L

    suspend fun setAutoClose(on: Boolean) {
        setConfig { it.copy(autoClose = on) }
        if (_config.value.open) setOpen(true)
    }

    /** Takes a device out of the group: it is refused, open access or not. */
    suspend fun removeDevice(id: String) {
        val c = _config.value
        val member = c.known[id] ?: _devices.value.firstOrNull { it.id == id }?.let { SyncMember(it.name) } ?: return
        setConfig { it.copy(known = it.known - id, removed = it.removed + (id to SyncRemoval(member.name, member.kind, nowMillis()))) }
        followAccess()
        sendAccess()
    }

    /** Lets a device that was taken out come back. */
    suspend fun allowDevice(id: String) {
        val r = _config.value.removed[id]?.takeIf { it.out } ?: return
        setConfig { it.copy(known = it.known + (id to SyncMember(r.name, r.kind)), removed = it.removed + (id to r.copy(at = nowMillis(), out = false))) }
        followAccess()
        sendAccess()
    }

    /** Applies the access of the settings: disconnects who may not stay, starts or stops the network. */
    private suspend fun followAccess() {
        val c = _config.value
        val out = lock.withLock {
            seen.keys.removeAll { !c.allows(it) }
            calls.clear()
            val gone = peers.filterKeys { !c.allows(it) }
            gone.keys.forEach { peers.remove(it) }
            gone.values.toList()
        }
        out.forEach { closeQuietly(it) }
        if (_running.value && !useful) stop() else start()
        if (_running.value) publish()
    }

    private suspend fun sendAccess() = broadcast {
        put("t", "access")
        putAccess()
    }

    /** The Flutter app does not know this part and skips it. */
    private fun JsonObjectBuilder.putAccess() = putJsonObject("access") {
        val c = _config.value
        put("open", c.open)
        put("at", c.accessAt)
        put("until", c.openUntil)
        put("known", AppJson.encodeToJsonElement(members, c.known))
        put("removed", AppJson.encodeToJsonElement(removals, c.removed))
    }

    private val members = MapSerializer(String.serializer(), SyncMember.serializer())
    private val removals = MapSerializer(String.serializer(), SyncRemoval.serializer())

    private fun onAccess(m: JsonObject) {
        val at = m["at"].number()?.toLong() ?: return
        val theirKnown = m["known"]?.let { runCatching { AppJson.decodeFromJsonElement(members, it) }.getOrNull() }.orEmpty()
        val theirRemoved = m["removed"]?.let { runCatching { AppJson.decodeFromJsonElement(removals, it) }.getOrNull() }.orEmpty()
        val before = _config.value
        setConfig { c ->
            val removed = c.removed + theirRemoved.filter { (id, r) -> id != c.deviceId && r.at > (c.removed[id]?.at ?: 0L) }
            val known = (theirKnown.filterKeys { it != c.deviceId } + c.known).filterKeys { removed[it]?.out != true }
            val next = c.copy(known = known, removed = removed)
            if (at <= c.accessAt) return@setConfig next
            next.copy(open = m["open"].text() != "false", openUntil = m["until"].number()?.toLong() ?: 0L, accessAt = at)
        }
        val after = _config.value
        // Not from here: this may close the connection that is being read.
        if (after.open != before.open || after.removed != before.removed) scope.launch { followAccess() }
    }

    /** Closes the connections: they open again within seconds and both sides compare everything. */
    private fun reconnect() {
        scope.launch {
            val open = lock.withLock {
                calls.clear()
                peers.values.toList()
            }
            open.forEach { closeQuietly(it) }
        }
    }

    // ---- Choices made by the person

    /** A new group starts open, without any device. */
    private fun SyncConfig.fresh(code: String, times: Map<String, Long>, accessAt: Long) = copy(
        secret = code, enabled = true, prefTimes = times, known = emptyMap(), removed = emptyMap(),
        open = true, accessAt = accessAt, openUntil = deadline(nowMillis()),
    )

    /** New group: this device's settings and memory are its starting point. Returns the code to type on the others. */
    suspend fun createGroup(): String {
        switch.withLock { stopNow() }
        val now = nowMillis()
        if (MemoryStore.modifiedAt == 0L) MemoryStore.applyRemote(MemoryStore.facts(), now)
        setConfig { it.fresh(SyncCrypto.newCode(), SyncPrefs.all.associate { p -> p.key to now }, now) }
        start()
        return formattedSecret()
    }

    /** Joins a group made on another device. False when the code has the wrong shape. */
    suspend fun joinGroup(input: String): Boolean {
        val code = SyncCrypto.cleanCode(input) ?: return false
        switch.withLock { stopNow() }
        // The group's settings win; memory and chats are merged.
        MemoryStore.applyRemote(MemoryStore.facts(), 0L)
        setConfig { it.fresh(code, emptyMap(), 0L) }
        start()
        return true
    }

    suspend fun leaveGroup() {
        switch.withLock { stopNow() }
        setConfig { it.copy(secret = "", enabled = false, known = emptyMap(), removed = emptyMap(), open = true, openUntil = 0L) }
    }

    /** Forgets everything about sync (full reset of the app). */
    suspend fun reset() {
        switch.withLock { stopNow() }
        setConfig { SyncConfig(deviceId = it.deviceId, deviceName = it.deviceName, kind = it.kind) }
    }

    suspend fun setEnabled(on: Boolean) {
        if (on && _config.value.secret.isEmpty()) return
        setConfig { it.copy(enabled = on) }
        if (on) start() else stop()
    }

    fun setName(name: String) {
        val n = name.trim().ifEmpty { return }
        setConfig { it.copy(deviceName = n) }
        reconnect() // the greeting tells it
    }

    fun setCategory(category: String, on: Boolean) {
        setConfig { it.copy(categories = if (on) it.categories + category else it.categories - category) }
        if (on) reconnect() // both sides send what the other one was missing
    }

    fun setKind(kind: String) {
        setConfig { it.copy(kind = kind) }
        reconnect() // the greeting tells it
    }

    fun setDirection(direction: String) {
        setConfig { it.copy(direction = direction) }
        reconnect()
    }

    fun setChatDays(days: Int) {
        setConfig { it.copy(chatDays = days) }
        reconnect()
    }

    fun setLive(on: Boolean) = setConfig { it.copy(live = on) }

    /** Connects by address ("192.168.1.20" or "192.168.1.20:47832") when the network blocks discovery. */
    suspend fun connectTo(address: String): Boolean {
        val a = address.trim()
        if (!configured || !_config.value.open || a.isEmpty()) return false
        start()
        val host = a.substringBefore(':')
        return dial("manual:$host", host, a.substringAfter(':', "").toIntOrNull() ?: PORT)
    }

    /** Sends a fresh summary to every connected device (after a restore). */
    fun resync() {
        scope.launch { readyPeers().forEach { sendIndex(it) } }
    }

    private suspend fun readyPeers(): List<Peer> = lock.withLock { peers.values.filter { it.ready } }

    // ---- Frames

    private suspend fun send(p: Peer, build: JsonObjectBuilder.() -> Unit) {
        val frame = crypto?.seal(buildJsonObject(build)) ?: return
        deliver(p, frame)
    }

    private suspend fun deliver(p: Peer, frame: ByteArray) {
        try {
            p.session.send(Frame.Binary(true, frame))
        } catch (e: CancellationException) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) throw e // else: only the peer's session ended
        } catch (_: Exception) {
            // the connection is gone: talk() cleans up
        }
    }

    private suspend fun broadcast(build: JsonObjectBuilder.() -> Unit) {
        val to = readyPeers()
        if (to.isEmpty()) return
        val frame = crypto?.seal(buildJsonObject(build)) ?: return
        to.forEach { deliver(it, frame) }
    }

    // ---- Discovery

    private suspend fun sendBeacon() {
        val port = _port.value ?: return
        val c = _config.value
        val frame = crypto?.seal(
            buildJsonObject {
                put("id", c.deviceId)
                put("name", c.deviceName)
                put("port", port)
            },
        ) ?: return
        sendDatagrams(frame, localIpv4().map { it.substringBeforeLast('.') + ".255" }.toSet() + "255.255.255.255")
    }

    private suspend fun sendDatagrams(frame: ByteArray, targets: Collection<String>) {
        val socket = beacon ?: return
        for (t in targets) {
            try {
                socket.send(Datagram(buildPacket { writeFully(frame) }, InetSocketAddress(t, BEACON_PORT)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // this network does not allow broadcast
            }
        }
    }

    private suspend fun onBeacon(d: Datagram) {
        val m = crypto?.open(d.packet.readByteArray()) ?: return
        if (m["t"].text() == "closed") return onRefused(m)
        val id = m["id"].text().orEmpty()
        if (id.isEmpty() || id == _config.value.deviceId) return
        val address = (d.address as? InetSocketAddress)?.hostname ?: return
        val port = m["port"].number()?.toInt() ?: PORT
        if (!_config.value.allows(id)) return tellClosed(id, address)
        val dial = lock.withLock {
            seen[id] = SyncDevice(id, m["name"].text().orEmpty(), address, port, peers[id]?.ready == true, nowMillis())
            id !in peers && id !in dialing && nowMillis() >= (retryAt[id] ?: 0L)
        }
        publish()
        if (dial) scope.launch { dial(id, address, port) }
    }

    /** Answers a device that has the code but may not join, so that it does not wait without knowing why. No id: older versions skip it. */
    private suspend fun tellClosed(id: String, address: String) {
        val tell = lock.withLock { (nowMillis() >= (retryAt[id] ?: 0L)).also { if (it) retryAt[id] = nowMillis() + 10_000 } }
        if (tell) crypto?.seal(refusal())?.let { sendDatagrams(it, listOf(address)) }
    }

    private fun refusal() = buildJsonObject {
        put("t", "closed")
        put("name", _config.value.deviceName)
    }

    private fun onRefused(m: JsonObject) {
        if (connectedCount == 0) _refusedBy.value = m["name"].text().orEmpty()
    }

    private suspend fun dropStale() {
        val limit = nowMillis() - 15_000
        lock.withLock { seen.entries.removeAll { it.value.lastSeen < limit } }
        publish()
    }

    private suspend fun publish() {
        _devices.value = lock.withLock {
            val connected = peers.values.filter { it.ready }.map { SyncDevice(it.id, it.name, it.address, 0, true, 0L) }
            connected + seen.values.filter { s -> connected.none { it.id == s.id } }.map { it.copy(connected = false, lastSeen = 0L) }
        }.sortedWith(compareByDescending<SyncDevice> { it.connected }.thenBy { it.name })
        tellBackground()
    }

    /** The background service stays on while a group is set up. */
    private fun tellBackground() {
        BackgroundService.syncDevices.value = if (useful) connectedCount else null
    }

    // ---- Connections

    private suspend fun dial(key: String, host: String, port: Int): Boolean {
        if (!lock.withLock { dialing.add(key) }) return false
        try {
            val session = withTimeoutOrNull(5.seconds) { client.webSocketSession(host = host, port = port, path = PATH) }
            if (session == null || !_running.value) {
                lock.withLock { retryAt[key] = nowMillis() + 6_000 }
                return false
            }
            scope.launch { talk(Peer(session, outgoing = true, address = host, key = key, port = port)) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            lock.withLock { retryAt[key] = nowMillis() + 6_000 }
            return false
        } finally {
            lock.withLock { dialing.remove(key) }
        }
    }

    /** One connection, from hello to the end. Frames are handled one at a time, in order. */
    private suspend fun talk(p: Peer) {
        try {
            // Who calls speaks first: nothing is said to a device before knowing it may connect.
            if (p.outgoing) greet(p)
            for (frame in p.session.incoming) {
                if (frame !is Frame.Binary) continue
                // Not the same code: this is not one of our devices.
                val m = crypto?.open(frame.readBytes()) ?: break
                if (m["t"].text() == "hello") {
                    if (!onHello(p, m)) break
                } else if (!p.ready && m["t"].text() == "closed") {
                    onRefused(m)
                    lock.withLock { retryAt[p.key] = nowMillis() + 10_000 }
                    break
                } else if (p.ready) {
                    onMessage(p, m)
                }
            }
        } catch (e: CancellationException) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) throw e
        } catch (_: Exception) {
            // connection lost
        } finally {
            closeQuietly(p)
            lock.withLock {
                if (peers[p.id] === p) {
                    peers.remove(p.id)
                    retryAt[p.id] = nowMillis() + 3_000
                }
            }
            publish()
        }
    }

    private suspend fun greet(p: Peer) {
        if (p.greeted) return
        p.greeted = true
        send(p) {
            put("t", "hello")
            put("id", _config.value.deviceId)
            put("name", _config.value.deviceName)
            put("kind", _config.value.kind)
        }
    }

    /** Remembers a device that connected, with the address to call it at. */
    private fun remember(p: Peer, kind: String, announcedPort: Int?) = setConfig {
        val old = it.known[p.id]
        val port = p.port.takeIf { n -> n > 0 } ?: announcedPort ?: old?.port?.takeIf { n -> n > 0 } ?: PORT
        it.copy(known = it.known + (p.id to SyncMember(p.name, kind, p.address, port)))
    }

    private suspend fun onHello(p: Peer, m: JsonObject): Boolean {
        val me = _config.value.deviceId
        val id = m["id"].text().orEmpty()
        if (id.isEmpty() || id == me) return false
        if (!_config.value.allows(id)) {
            crypto?.seal(refusal())?.let { deliver(p, it) }
            return false
        }
        p.id = id
        p.name = m["name"].text().orEmpty()
        greet(p)
        var replaced: Peer? = null
        val keep = lock.withLock {
            // Two connections between the same pair: keep the one started by the device with the smaller id.
            val old = peers[id]
            val startedBySmaller = (if (p.outgoing) me else id) == minOf(me, id)
            if (old != null && old !== p && !startedBySmaller) return@withLock false
            replaced = old?.takeIf { it !== p }
            peers[id] = p
            p.ready = true
            true
        }
        if (!keep) return false
        replaced?.let { closeQuietly(it) }
        _refusedBy.value = null
        remember(p, m["kind"].text().orEmpty(), lock.withLock { calls.remove(id); seen[id]?.port })
        publish()
        sendIndex(p)
        return true
    }

    private suspend fun onMessage(p: Peer, m: JsonObject) {
        when (m["t"].text()) {
            "index" -> onIndex(p, m)
            "want" -> onWant(p, m)
            "chat" -> onChat(m)
            "project" -> onProject(m)
            "live" -> onLive(m)
            "del" -> onDelete(m)
            "mem" -> if (wants(SyncCategory.MEMORY)) takeMemory(m, null)
            "pref" -> takePref(m["k"].text().orEmpty(), m)
            "access" -> m["access"].obj()?.let { onAccess(it) }
        }
    }

    /** This device takes the [category] of the others. */
    private fun wants(category: String) = _config.value.let { it.receives && category in it.categories }

    /** This device gives its [category] to the others. */
    private fun gives(category: String) = _config.value.let { it.sends && category in it.categories }

    private fun recent(updated: Long) = _config.value.chatDays.let { it == 0 || updated >= nowMillis() - it * DAY }

    // ---- Catch-up when two devices meet

    private suspend fun sendIndex(p: Peer) = send(p) {
        val c = _config.value
        put("t", "index")
        put("cats", JsonArray(c.categories.map(::JsonPrimitive)))
        putAccess()
        if (gives(SyncCategory.CHATS)) {
            putJsonObject("chats") { ChatStore.chats.value.filter { it.messages.isNotEmpty() && recent(it.updatedMillis) }.forEach { put(it.id, it.updatedMillis) } }
            putJsonObject("tomb") { c.tombstones.forEach { (id, ts) -> put(id, ts) } }
            putJsonObject("projects") { ProjectStore.projects.value.forEach { put(it.id, it.updatedMillis) } }
        }
        if (gives(SyncCategory.MEMORY)) put("mem", SyncData.memory())
        putJsonObject("prefs") {
            for (sp in SyncPrefs.all) {
                val ts = c.prefTimes[sp.key] ?: 0L
                if (ts > 0 && gives(sp.category)) {
                    putJsonObject(sp.key) {
                        put("v", sp.read())
                        put("ts", ts)
                    }
                }
            }
        }
    }

    private suspend fun onIndex(p: Peer, m: JsonObject) {
        m["access"].obj()?.let { onAccess(it) }
        val chats = m["chats"].obj()
        if (wants(SyncCategory.CHATS) && chats != null) {
            m["tomb"].obj()?.forEach { (id, ts) -> bury(id, ts.number()?.toLong() ?: 0L) }
            val local = ChatStore.chats.value.associate { it.id to it.updatedMillis }
            val tombs = _config.value.tombstones
            val want = chats.filter { (id, e) ->
                val ts = e.number()?.toLong() ?: 0L
                recent(ts) && ts > (tombs[id] ?: 0L) && ts > (local[id] ?: 0L)
            }.keys + m["projects"].obj().orEmpty().filter { (id, e) ->
                val ts = e.number()?.toLong() ?: 0L
                ts > (tombs[id] ?: 0L) && ts > (ProjectStore.get(id)?.updatedMillis ?: 0L)
            }.keys
            if (want.isNotEmpty()) {
                send(p) {
                    put("t", "want")
                    put("ids", JsonArray(want.map(::JsonPrimitive)))
                }
            }
        }
        if (wants(SyncCategory.MEMORY)) m["mem"].obj()?.let { takeMemory(it, p) }
        m["prefs"].obj()?.forEach { (key, v) -> v.obj()?.let { takePref(key, it) } }
        saveConfig()
    }

    /** Follows a deletion made on another device. */
    private fun bury(id: String, ts: Long) {
        _config.update { c -> if (ts > (c.tombstones[id] ?: 0L)) c.copy(tombstones = c.tombstones + (id to ts)) else c }
        ChatStore.removeRemote(id, ts)
        ProjectStore.removeRemote(id, ts)
    }

    private suspend fun takeMemory(memory: JsonObject, from: Peer?) {
        val ts = memory["ts"].number()?.toLong() ?: 0L
        if (ts <= MemoryStore.modifiedAt) return
        val facts = SyncData.facts(memory)
        if (from != null && MemoryStore.modifiedAt == 0L && MemoryStore.items.value.isNotEmpty()) {
            // First meeting: keep what this device already knew, then share the union.
            MemoryStore.applyRemote(MemoryStore.unionWith(facts), maxOf(nowMillis(), ts + 1))
            if (gives(SyncCategory.MEMORY)) sendMemory { build -> send(from, build) }
        } else {
            MemoryStore.applyRemote(facts, ts)
        }
    }

    private suspend fun sendMemory(send: suspend (JsonObjectBuilder.() -> Unit) -> Unit) = send {
        put("t", "mem")
        SyncData.memory().forEach { (k, v) -> put(k, v) }
    }

    /** Settings being set from another device: they must not be sent back. */
    private val applying = MutableStateFlow<Set<String>>(emptySet())

    private fun takePref(key: String, m: JsonObject) {
        val sp = SyncPrefs.byKey(key)?.takeIf { wants(it.category) } ?: return
        val value = m["v"] ?: return
        val ts = m["ts"].number()?.toLong() ?: 0L
        if (ts <= (_config.value.prefTimes[key] ?: 0L)) return
        setConfig { it.copy(prefTimes = it.prefTimes + (key to ts)) }
        applying.update { it + key }
        try {
            SyncData.apply(sp, value)
        } finally {
            applying.update { it - key }
        }
    }

    private suspend fun onWant(p: Peer, m: JsonObject) {
        if (!gives(SyncCategory.CHATS)) return
        for (id in m["ids"].list().mapNotNull { it.text() }) {
            ProjectStore.bundle(id)?.let { project ->
                send(p) {
                    put("t", "project")
                    put("p", SyncData.encodeProject(project))
                }
            }
            val chat = ChatStore.get(id)?.takeIf { it.messages.isNotEmpty() } ?: continue
            send(p) {
                put("t", "chat")
                put("c", SyncData.encodeChat(chat))
            }
        }
    }

    // ---- Changes made on another device

    private fun onChat(m: JsonObject) {
        if (!wants(SyncCategory.CHATS)) return
        val chat = m["c"]?.let(SyncData::decodeChat) ?: return
        if ((_config.value.tombstones[chat.id] ?: 0L) < chat.updatedMillis) ChatStore.applyRemoteChat(chat)
    }

    private fun onProject(m: JsonObject) {
        if (!wants(SyncCategory.CHATS)) return
        val bundle = m["p"]?.let(SyncData::decodeProject) ?: return
        if ((_config.value.tombstones[bundle.project.id] ?: 0L) < bundle.project.updatedMillis) ProjectStore.applyRemote(bundle)
    }

    private val projectJobs = mutableMapOf<String, Job>()

    /** A project being written changes at each key: it is sent once it rests. */
    private fun onLocalProject(id: String) {
        if (!configured || !gives(SyncCategory.CHATS) || connectedCount == 0) return
        projectJobs[id]?.cancel()
        projectJobs[id] = scope.launch {
            delay(1500.milliseconds)
            val project = ProjectStore.bundle(id) ?: return@launch
            broadcast {
                put("t", "project")
                put("p", SyncData.encodeProject(project))
            }
        }
    }

    private fun onLive(m: JsonObject) {
        if (!wants(SyncCategory.CHATS) || !_config.value.live) return
        val meta = m["c"]?.let(SyncData::decodeChat) ?: return
        val message = m["m"]?.let(SyncData::decodeMessage) ?: return
        if (meta.id !in _config.value.tombstones) ChatStore.applyRemoteMessage(meta, message)
    }

    private fun onDelete(m: JsonObject) {
        if (!wants(SyncCategory.CHATS)) return
        bury(m["id"].text() ?: return, m["ts"].number()?.toLong() ?: 0L)
        saveConfig()
    }

    // ---- Changes made on this device

    private val pending = MutableStateFlow<Set<String>>(emptySet())
    private var chatJob: Job? = null
    private var liveJob: Job? = null
    private var lastLive: Pair<Conversation, ChatMessage>? = null
    private val prefJobs = mutableMapOf<String, Job>()

    private fun onLocalChat(chat: Conversation, changed: ChatMessage?) {
        // Nobody connected: the summary sent at the next meeting covers it.
        if (!configured || !gives(SyncCategory.CHATS) || chat.messages.isEmpty() || connectedCount == 0) return
        pending.update { it + chat.id }
        chatJob?.cancel()
        chatJob = scope.launch {
            delay(1200.milliseconds)
            flushChats()
        }
        if (!_config.value.live || changed == null) return
        lastLive = chat to changed
        if (liveJob?.isActive == true) return
        liveJob = scope.launch {
            delay(140.milliseconds)
            val (c, m) = lastLive ?: return@launch
            broadcast {
                put("t", "live")
                put("c", SyncData.encodeChat(c.copy(messages = emptyList())))
                put("m", SyncData.encodeMessage(m))
            }
        }
    }

    private suspend fun flushChats() {
        val ids = pending.value
        pending.update { it - ids }
        for (id in ids) {
            val chat = ChatStore.get(id) ?: continue
            broadcast {
                put("t", "chat")
                put("c", SyncData.encodeChat(chat))
            }
        }
    }

    private fun onLocalDelete(id: String, at: Long) {
        if (!configured || SyncCategory.CHATS !in _config.value.categories) return
        setConfig { it.copy(tombstones = it.tombstones + (id to at)) } // also keeps the chat from coming back
        if (!gives(SyncCategory.CHATS)) return
        scope.launch {
            broadcast {
                put("t", "del")
                put("id", id)
                put("ts", at)
            }
        }
    }

    private fun onLocalMemory() {
        if (configured && gives(SyncCategory.MEMORY)) scope.launch { sendMemory { broadcast(it) } }
    }

    private fun onLocalPref(localKey: String) {
        if (!configured) return
        val sp = SyncPrefs.byLocalKey(localKey) ?: return
        if (sp.key in applying.value || sp.category !in _config.value.categories) return
        // Sliders fire many times: send the last value once.
        prefJobs[sp.key]?.cancel()
        prefJobs[sp.key] = scope.launch {
            delay(400.milliseconds)
            val ts = nowMillis()
            setConfig { it.copy(prefTimes = it.prefTimes + (sp.key to ts)) }
            if (!gives(sp.category)) return@launch
            broadcast {
                put("t", "pref")
                put("k", sp.key)
                put("v", sp.read())
                put("ts", ts)
            }
        }
    }
}
