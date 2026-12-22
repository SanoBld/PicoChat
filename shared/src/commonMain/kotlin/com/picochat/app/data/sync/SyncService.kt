package com.picochat.app.data.sync

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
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
) {
    override fun toString(): String = "SyncConfig($deviceName, enabled=$enabled)" // never print the secret
}

/**
 * Sync between a person's own devices, directly on the local network.
 *  - No server, no account: devices find each other with a small encrypted UDP beacon and talk over a WebSocket.
 *  - Everything is encrypted with a key made from the group code (see [SyncCrypto]).
 *  - Newest wins: chats by last update, memory as a whole list, settings one by one.
 *  - Same protocol as the Flutter app: both can be in the same group.
 */
object SyncService {
    const val PORT = 47832 // WebSocket (a free port is used when it is taken)
    private const val BEACON_PORT = 47831
    private const val PATH = "/picochat-sync"
    private const val TOMBSTONE_LIFE = 30L * 24 * 3600 * 1000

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

    val configured: Boolean get() = _config.value.let { it.enabled && it.secret.isNotEmpty() }
    val connectedCount: Int get() = _devices.value.count { it.connected }

    /** The group code as shown: ABCD-EFGH-JKLM-NPQR. */
    fun formattedSecret(): String = _config.value.secret.chunked(4).joinToString("-")

    /** Addresses to type on another device when it does not find this one. */
    fun localAddresses(): List<String> = localIpv4()

    private class Peer(val session: WebSocketSession, val outgoing: Boolean, val address: String) {
        var id = ""
        var name = ""
        var ready = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val switch = Mutex() // start / stop, one at a time
    private val lock = Mutex() // protects the maps below
    private val peers = mutableMapOf<String, Peer>()
    private val seen = mutableMapOf<String, SyncDevice>()
    private val dialing = mutableSetOf<String>()
    private val retryAt = mutableMapOf<String, Long>()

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
        val oldest = nowMillis() - TOMBSTONE_LIFE
        _config.value = c.copy(tombstones = c.tombstones.filterValues { it >= oldest })
        saveConfig()
        ChatStore.onLocal = ::onLocalChat
        ChatStore.onDeleted = ::onLocalDelete
        MemoryStore.onLocalChange = ::onLocalMemory
        Prefs.onChange = ::onLocalPref
        if (configured) scope.launch { start() }
    }

    private fun saveConfig() {
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(SyncConfig.serializer(), _config.value)) }
    }

    private fun setConfig(change: (SyncConfig) -> SyncConfig) {
        _config.update(change)
        saveConfig()
    }

    /** Also call it when the app comes back to the front. */
    suspend fun start() = switch.withLock {
        if (!configured) return@withLock
        if (_running.value) {
            sendBeacon()
            return@withLock
        }
        _lastError.value = null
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
            all
        }
        open.forEach { closeQuietly(it) }
        crypto = null
        _port.value = null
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
            for (wanted in listOf(PORT, 0)) {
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
            while (currentlyActive()) {
                sendBeacon()
                dropStale()
                delay(3.seconds)
            }
        } finally {
            runCatching { beacon?.close() }
            beacon = null
            runCatching { selector.close() }
            runCatching { server?.stop(0, 500) }
        }
    }

    private suspend fun currentlyActive(): Boolean = kotlinx.coroutines.currentCoroutineContext().isActive

    private fun createServer(port: Int) = embeddedServer(ServerCIO, port = port, host = "0.0.0.0") {
        install(ServerWebSockets) { pingPeriodMillis = 10_000 }
        routing {
            webSocket(PATH) { talk(Peer(this, outgoing = false, address = call.request.origin.remoteHost)) }
        }
    }

    // ---- Choices made by the person

    /** New group: this device's settings and memory are its starting point. Returns the code to type on the others. */
    suspend fun createGroup(): String {
        switch.withLock { stopNow() }
        val now = nowMillis()
        if (MemoryStore.modifiedAt == 0L) MemoryStore.applyRemote(MemoryStore.facts(), now)
        setConfig { it.copy(secret = SyncCrypto.newCode(), enabled = true, prefTimes = SyncPrefs.all.associate { p -> p.key to now }) }
        start()
        return formattedSecret()
    }

    /** Joins a group made on another device. False when the code has the wrong shape. */
    suspend fun joinGroup(input: String): Boolean {
        val code = SyncCrypto.cleanCode(input) ?: return false
        switch.withLock { stopNow() }
        // The group's settings win; memory and chats are merged.
        MemoryStore.applyRemote(MemoryStore.facts(), 0L)
        setConfig { it.copy(secret = code, enabled = true, prefTimes = emptyMap()) }
        start()
        return true
    }

    suspend fun leaveGroup() {
        switch.withLock { stopNow() }
        setConfig { it.copy(secret = "", enabled = false) }
    }

    /** Forgets everything about sync (full reset of the app). */
    suspend fun reset() {
        switch.withLock { stopNow() }
        setConfig { SyncConfig(deviceId = it.deviceId, deviceName = it.deviceName) }
    }

    suspend fun setEnabled(on: Boolean) {
        if (on && _config.value.secret.isEmpty()) return
        setConfig { it.copy(enabled = on) }
        if (on) start() else stop()
    }

    suspend fun setName(name: String) {
        val n = name.trim().ifEmpty { return }
        setConfig { it.copy(deviceName = n) }
        sendBeacon()
    }

    fun setCategory(category: String, on: Boolean) {
        setConfig { it.copy(categories = if (on) it.categories + category else it.categories - category) }
        if (on) resync() // pull what this device was missing
    }

    fun setLive(on: Boolean) = setConfig { it.copy(live = on) }

    /** Connects by address ("192.168.1.20" or "192.168.1.20:47832") when the network blocks discovery. */
    suspend fun connectTo(address: String): Boolean {
        val a = address.trim()
        if (!configured || a.isEmpty()) return false
        start()
        val host = a.substringBefore(':')
        return dial("manual:$host", host, a.substringAfter(':', "").toIntOrNull() ?: PORT)
    }

    /** Sends a fresh summary to every connected device (after a restore or a new category). */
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
        val socket = beacon ?: return
        val port = _port.value ?: return
        val c = _config.value
        val frame = crypto?.seal(
            buildJsonObject {
                put("id", c.deviceId)
                put("name", c.deviceName)
                put("port", port)
            },
        ) ?: return
        val targets = localIpv4().map { it.substringBeforeLast('.') + ".255" }.toSet() + "255.255.255.255"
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
        val id = m["id"].text().orEmpty()
        if (id.isEmpty() || id == _config.value.deviceId) return
        val address = (d.address as? InetSocketAddress)?.hostname ?: return
        val port = m["port"].number()?.toInt() ?: PORT
        val dial = lock.withLock {
            seen[id] = SyncDevice(id, m["name"].text().orEmpty(), address, port, peers[id]?.ready == true, nowMillis())
            id !in peers && id !in dialing && nowMillis() >= (retryAt[id] ?: 0L)
        }
        publish()
        if (dial) scope.launch { dial(id, address, port) }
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
        BackgroundService.syncDevices.value = if (configured) connectedCount else null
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
            scope.launch { talk(Peer(session, outgoing = true, address = host)) }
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
            send(p) {
                put("t", "hello")
                put("id", _config.value.deviceId)
                put("name", _config.value.deviceName)
            }
            for (frame in p.session.incoming) {
                if (frame !is Frame.Binary) continue
                // Not the same code: this is not one of our devices.
                val m = crypto?.open(frame.readBytes()) ?: break
                if (m["t"].text() == "hello") {
                    if (!onHello(p, m)) break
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

    private suspend fun onHello(p: Peer, m: JsonObject): Boolean {
        val me = _config.value.deviceId
        val id = m["id"].text().orEmpty()
        if (id.isEmpty() || id == me) return false
        p.id = id
        p.name = m["name"].text().orEmpty()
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
        publish()
        sendIndex(p)
        return true
    }

    private suspend fun onMessage(p: Peer, m: JsonObject) {
        when (m["t"].text()) {
            "index" -> onIndex(p, m)
            "want" -> onWant(p, m)
            "chat" -> onChat(m)
            "live" -> onLive(m)
            "del" -> onDelete(m)
            "mem" -> if (wants(SyncCategory.MEMORY)) takeMemory(m, null)
            "pref" -> takePref(m["k"].text().orEmpty(), m)
        }
    }

    private fun wants(category: String) = category in _config.value.categories

    // ---- Catch-up when two devices meet

    private suspend fun sendIndex(p: Peer) = send(p) {
        val c = _config.value
        put("t", "index")
        put("cats", JsonArray(c.categories.map(::JsonPrimitive)))
        if (wants(SyncCategory.CHATS)) {
            putJsonObject("chats") { ChatStore.chats.value.filter { it.messages.isNotEmpty() }.forEach { put(it.id, it.updatedMillis) } }
            putJsonObject("tomb") { c.tombstones.forEach { (id, ts) -> put(id, ts) } }
        }
        if (wants(SyncCategory.MEMORY)) put("mem", SyncData.memory())
        putJsonObject("prefs") {
            for (sp in SyncPrefs.all) {
                val ts = c.prefTimes[sp.key] ?: 0L
                if (ts > 0 && sp.category in c.categories) {
                    putJsonObject(sp.key) {
                        put("v", sp.read())
                        put("ts", ts)
                    }
                }
            }
        }
    }

    private suspend fun onIndex(p: Peer, m: JsonObject) {
        val chats = m["chats"].obj()
        if (wants(SyncCategory.CHATS) && chats != null) {
            m["tomb"].obj()?.forEach { (id, ts) -> bury(id, ts.number()?.toLong() ?: 0L) }
            val local = ChatStore.chats.value.associate { it.id to it.updatedMillis }
            val tombs = _config.value.tombstones
            val want = chats.filter { (id, e) ->
                val ts = e.number()?.toLong() ?: 0L
                ts > (tombs[id] ?: 0L) && ts > (local[id] ?: 0L)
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
    }

    private suspend fun takeMemory(memory: JsonObject, from: Peer?) {
        val ts = memory["ts"].number()?.toLong() ?: 0L
        if (ts <= MemoryStore.modifiedAt) return
        val facts = SyncData.facts(memory)
        if (from != null && MemoryStore.modifiedAt == 0L && MemoryStore.items.value.isNotEmpty()) {
            // First meeting: keep what this device already knew, then share the union.
            MemoryStore.applyRemote(MemoryStore.unionWith(facts), maxOf(nowMillis(), ts + 1))
            sendMemory { build -> send(from, build) }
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
        if (!wants(SyncCategory.CHATS)) return
        for (id in m["ids"].list().mapNotNull { it.text() }) {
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
        if (!configured || !wants(SyncCategory.CHATS) || chat.messages.isEmpty() || connectedCount == 0) return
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
        if (!configured || !wants(SyncCategory.CHATS)) return
        setConfig { it.copy(tombstones = it.tombstones + (id to at)) }
        scope.launch {
            broadcast {
                put("t", "del")
                put("id", id)
                put("ts", at)
            }
        }
    }

    private fun onLocalMemory() {
        if (configured && wants(SyncCategory.MEMORY)) scope.launch { sendMemory { broadcast(it) } }
    }

    private fun onLocalPref(localKey: String) {
        if (!configured) return
        val sp = SyncPrefs.byLocalKey(localKey) ?: return
        if (sp.key in applying.value || !wants(sp.category)) return
        // Sliders fire many times: send the last value once.
        prefJobs[sp.key]?.cancel()
        prefJobs[sp.key] = scope.launch {
            delay(400.milliseconds)
            val ts = nowMillis()
            setConfig { it.copy(prefTimes = it.prefTimes + (sp.key to ts)) }
            broadcast {
                put("t", "pref")
                put("k", sp.key)
                put("v", sp.read())
                put("ts", ts)
            }
        }
    }
}
