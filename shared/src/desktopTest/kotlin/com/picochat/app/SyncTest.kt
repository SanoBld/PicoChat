package com.picochat.app

import com.picochat.app.data.backup.BackupManager
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.sync.SyncCategory
import com.picochat.app.data.sync.SyncCrypto
import com.picochat.app.data.sync.SyncData
import com.picochat.app.data.sync.SyncDirection
import com.picochat.app.data.sync.SyncPrefs
import com.picochat.app.data.sync.SyncService
import com.picochat.app.util.at
import com.picochat.app.util.obj
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncTest {
    private val client = HttpClient(CIO) { install(WebSockets) }

    @BeforeTest
    fun clean() {
        Prefs.resetAll()
        ChatStore.clearAll()
        MemoryStore.clear()
        SyncService.init()
    }

    @AfterTest
    fun leave() = runBlocking {
        SyncService.reset()
        client.close()
    }

    private fun chat(title: String, text: String) =
        Conversation(title = title, messages = listOf(ChatMessage(role = ChatRole.USER, text = text)))

    /** Made with Python's cryptography package, with the settings of the Flutter app. */
    @Test
    fun readsAFrameMadeByAnotherLibrary() = runBlocking {
        val frame = "000102030405060708090a0b1ab50e973ebab0b300851a0f3259edad1590e7c5d6e4bca8f5e1268abeae687afbffd4ea2d2e".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals("hello", SyncCrypto.of("ABCDEFGHJKLMNPQR").open(frame)?.get("t").text())
        assertNull(SyncCrypto.of("ZZZZZZZZZZZZZZZZ").open(frame))
        frame[20] = (frame[20] + 1).toByte()
        assertNull(SyncCrypto.of("ABCDEFGHJKLMNPQR").open(frame))
    }

    @Test
    fun codes() {
        assertEquals("ABCDEFGHJKLMNPQR", SyncCrypto.cleanCode(" abcd-efgh-jklm-npqr "))
        assertNull(SyncCrypto.cleanCode("ABCD"))
        assertEquals(16, SyncCrypto.newCode().length)
    }

    /** Another device of the group, speaking the protocol by hand. */
    private inner class Device(val crypto: SyncCrypto, val session: DefaultClientWebSocketSession) {
        suspend fun send(build: JsonObjectBuilder.() -> Unit) = session.send(Frame.Binary(true, crypto.seal(buildJsonObject(build))))

        /** Next message of type [type]; the others are skipped. */
        suspend fun next(type: String): JsonObject = withTimeout(8_000) {
            while (true) {
                val m = assertNotNull(crypto.open((session.incoming.receive() as Frame.Binary).readBytes()))
                if (m["t"].text() == type) return@withTimeout m
            }
            @Suppress("UNREACHABLE_CODE")
            error("no $type")
        }
    }

    private suspend fun connect(code: String, id: String = "other"): Device {
        val port = withTimeout(8_000) { SyncService.port.first { it != null } }!!
        val d = Device(SyncCrypto.of(code), client.webSocketSession(host = "127.0.0.1", port = port, path = "/picochat-sync"))
        d.send {
            put("t", "hello")
            put("id", id)
            put("name", "Other")
        }
        return d
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        repeat(160) {
            if (condition()) return
            delay(50)
        }
        error("timeout: $what")
    }

    @Test
    fun twoDevicesExchangeEverything() = runBlocking {
        val mine = ChatStore.create()
        ChatStore.addMessages(mine.id, ChatMessage(role = ChatRole.USER, text = "from here"))
        MemoryStore.add("Likes tea")
        val d = connect(SyncService.createGroup().replace("-", ""))

        assertEquals(SyncService.config.value.deviceId, d.next("hello")["id"].text())
        val index = d.next("index")
        assertNotNull(index.at("chats").at(mine.id))
        assertTrue("Likes tea" in index.at("mem").at("facts").toString())
        until("device listed") { SyncService.connectedCount == 1 }

        // It asks for the chat it does not have
        d.send {
            put("t", "want")
            putJsonArray("ids") { add(mine.id) }
        }
        assertEquals("from here", SyncData.decodeChat(d.next("chat")["c"]!!)?.messages?.single()?.text)

        // It has a chat, a newer memory and a newer setting
        val theirs = chat("Theirs", "from there")
        val later = System.currentTimeMillis() + 5_000
        d.send {
            put("t", "index")
            putJsonObject("chats") { put(theirs.id, later) }
            putJsonObject("mem") {
                putJsonArray("facts") { add("Lives in Lyon") }
                put("ts", later)
            }
            putJsonObject("prefs") {
                putJsonObject("pc_temperature") {
                    put("v", 0.3)
                    put("ts", later)
                }
                putJsonObject("pc_accent") {
                    put("v", "#112233")
                    put("ts", later)
                }
            }
        }
        assertEquals(theirs.id, d.next("want")["ids"].toString().trim('[', ']', '"'))
        d.send {
            put("t", "chat")
            put("c", SyncData.encodeChat(theirs))
        }
        until("chat received") { ChatStore.get(theirs.id) != null }
        until("memory") { MemoryStore.facts() == listOf("Lives in Lyon") }
        until("settings") { Prefs.temperature.value == 0.3 && Prefs.accent.value == "#112233" }

        // Changes made here travel: a setting, a message, a deletion
        Prefs.temperature.set(0.9)
        val pref = d.next("pref")
        assertEquals("pc_temperature" to JsonPrimitive(0.9), pref["k"].text() to pref["v"])
        ChatStore.addMessages(mine.id, ChatMessage(role = ChatRole.ASSISTANT, text = "live text"))
        assertEquals("live text", d.next("live").at("m").at("text").text())
        assertEquals(2, SyncData.decodeChat(d.next("chat")["c"]!!)?.messages?.size)
        ChatStore.delete(mine.id)
        assertEquals(mine.id, d.next("del")["id"].text())

        // A deletion made there is followed
        d.send {
            put("t", "del")
            put("id", theirs.id)
            put("ts", System.currentTimeMillis() + 10_000)
        }
        until("deleted") { ChatStore.get(theirs.id) == null }
        d.session.close()
        until("gone") { SyncService.connectedCount == 0 }
    }

    @Test
    fun aWrongCodeGetsNothing() = runBlocking {
        ChatStore.importChat(chat("Secret", "secret"))
        SyncService.createGroup()
        val d = connect("ZZZZZZZZZZZZZZZZ")
        // Our hello cannot be read with that key, then the connection is closed.
        val frames = mutableListOf<ByteArray>()
        withTimeout(8_000) { for (f in d.session.incoming) if (f is Frame.Binary) frames += f.readBytes() }
        assertTrue(frames.size <= 1)
        frames.forEach { assertNull(d.crypto.open(it)) }
        assertEquals(0, SyncService.connectedCount)
    }

    @Test
    fun switchedOffCategoriesStay() = runBlocking {
        ChatStore.importChat(chat("Private", "x"))
        val code = SyncService.createGroup().replace("-", "")
        SyncService.setCategory(SyncCategory.CHATS, false)
        SyncService.setCategory(SyncCategory.MEMORY, false)
        val index = connect(code).next("index")
        assertNull(index["chats"])
        assertNull(index["mem"])
        assertNotNull(index["prefs"])
        Unit
    }

    private suspend fun Device.isRefused() {
        // Nothing but the refusal: no greeting, no summary.
        val m = withTimeout(8_000) { assertNotNull(crypto.open((session.incoming.receive() as Frame.Binary).readBytes())) }
        assertEquals("closed", m["t"].text())
        withTimeout(8_000) { for (f in session.incoming) error("not closed") }
    }

    @Test
    fun closedAccessLetsOnlyKnownDevicesIn() = runBlocking {
        val code = SyncService.createGroup().replace("-", "")
        val friend = connect(code, "friend")
        until("friend") { SyncService.connectedCount == 1 }
        friend.next("index")
        SyncService.setOpen(false)
        assertEquals("false", friend.next("access").at("access").at("open").text())
        assertEquals(1, SyncService.connectedCount) // still syncing

        connect(code, "stranger").isRefused()
        assertFalse(SyncService.connectTo("127.0.0.1"))
        friend.session.close()
        until("friend gone") { SyncService.connectedCount == 0 }
        connect(code, "friend").next("index")
        until("friend back") { SyncService.connectedCount == 1 }

        SyncService.setOpen(true)
        connect(code, "stranger").next("index")
        until("stranger") { SyncService.connectedCount == 2 }
    }

    @Test
    fun closedWithoutDevicesTurnsTheNetworkOff() = runBlocking {
        SyncService.createGroup()
        until("running") { SyncService.port.value != null }
        SyncService.setOpen(false)
        assertFalse(SyncService.running.value)
        assertNull(SyncService.port.value)
        SyncService.setOpen(true)
        until("running again") { SyncService.port.value != null }
    }

    @Test
    fun aRemovedDeviceStaysOut() = runBlocking {
        val code = SyncService.createGroup().replace("-", "")
        connect(code, "friend").next("index")
        val lost = connect(code, "lost")
        until("both") { SyncService.connectedCount == 2 }
        SyncService.removeDevice("lost")
        until("one left") { SyncService.connectedCount == 1 }
        withTimeout(8_000) { for (f in lost.session.incoming) Unit } // disconnected
        connect(code, "lost").isRefused()
        SyncService.allowDevice("lost")
        connect(code, "lost").next("index")
        until("back") { SyncService.connectedCount == 2 }
    }

    @Test
    fun theAccessFollowsTheGroup() = runBlocking {
        val code = SyncService.createGroup().replace("-", "")
        val friend = connect(code, "friend")
        until("friend") { SyncService.connectedCount == 1 }
        suspend fun access(open: Boolean, at: Long) = friend.send {
            put("t", "access")
            putJsonObject("access") {
                put("open", open)
                put("at", at)
                putJsonObject("known") { putJsonObject("tablet") { put("name", "Tablet") } }
                putJsonObject("removed") { putJsonObject("lost") { put("name", "Lost"); put("at", at) } }
            }
        }
        access(open = false, at = System.currentTimeMillis() + 5_000)
        until("closed") { !SyncService.config.value.open }
        connect(code, "stranger").isRefused()
        connect(code, "lost").isRefused()
        connect(code, "tablet").next("index") // never seen here, but the friend knows it
        access(open = true, at = 1_000) // older than the closing
        delay(300)
        assertFalse(SyncService.config.value.open)
    }

    @Test
    fun theAccessClosesByItself() = runBlocking {
        val code = SyncService.createGroup().replace("-", "")
        SyncService.setAutoClose(true)
        assertTrue(SyncService.config.value.openUntil > System.currentTimeMillis())
        val friend = connect(code, "friend")
        until("friend") { SyncService.connectedCount == 1 }
        friend.send {
            put("t", "access")
            putJsonObject("access") {
                put("open", true)
                put("at", System.currentTimeMillis() + 1_000)
                put("until", System.currentTimeMillis() + 1_500)
            }
        }
        until("closed") { !SyncService.config.value.open }
        assertEquals(1, SyncService.connectedCount)
    }

    @Test
    fun directionAndPeriod() = runBlocking {
        val old = chat("Old", "x").copy(updatedAt = "2020-01-01T00:00:00.000Z")
        val recent = chat("Recent", "x")
        ChatStore.importChat(old)
        ChatStore.importChat(recent)
        val code = SyncService.createGroup().replace("-", "")
        SyncService.setChatDays(7)
        val index = connect(code).next("index")
        assertEquals(setOf(recent.id), index["chats"].obj()?.keys)

        SyncService.setDirection(SyncDirection.RECEIVE)
        val quiet = connect(code, "b")
        val empty = quiet.next("index")
        assertNull(empty["chats"])
        assertNull(empty["mem"])
        assertEquals(0, empty["prefs"].obj()?.size)
        val theirs = chat("Theirs", "from there")
        quiet.send { put("t", "chat"); put("c", SyncData.encodeChat(theirs)) }
        until("received") { ChatStore.get(theirs.id) != null }

        SyncService.setDirection(SyncDirection.SEND)
        val giver = connect(code, "c")
        assertNotNull(giver.next("index")["chats"])
        val refused = chat("Refused", "x")
        giver.send { put("t", "chat"); put("c", SyncData.encodeChat(refused)) }
        delay(400)
        assertNull(ChatStore.get(refused.id))
    }

    @Test
    fun backupRoundTrip() {
        val c = chat("Trip", "Lyon")
        ChatStore.importChat(c)
        MemoryStore.add("Likes tea")
        Prefs.temperature.set(0.2)
        Prefs.hfToken.set("hf_secret")
        val file = BackupManager.backupFile(SyncCategory.all.toSet())
        assertFalse("hf_secret" in file.toString())

        ChatStore.clearAll()
        MemoryStore.clear()
        Prefs.resetAll()
        MemoryStore.add("Has a cat")
        val data = assertNotNull(BackupManager.readBackup(file))
        assertEquals(1, SyncData.peek(data)[SyncCategory.CHATS])
        BackupManager.restoreSelected(data, setOf(SyncCategory.CHATS, SyncCategory.MEMORY))
        assertEquals("Lyon", ChatStore.get(c.id)?.messages?.single()?.text)
        assertEquals(setOf("Likes tea", "Has a cat"), MemoryStore.facts().toSet())
        assertEquals(0.7, Prefs.temperature.value) // category not chosen
        BackupManager.restoreSelected(data, setOf(SyncCategory.BEHAVIOR))
        assertEquals(0.2, Prefs.temperature.value)
    }

    /** "Automatic" travels as such: the number chosen for one device is not forced on another. */
    @Test
    fun automaticStaysAutomatic() {
        val length = assertNotNull(SyncPrefs.byKey("pc_max_tokens"))
        Prefs.maxTokens.resetToDefault()
        val automatic = length.read()
        Prefs.maxTokens.set(2048)
        assertEquals(JsonPrimitive(2048), length.read())
        length.write(automatic)
        assertTrue(Prefs.maxTokens.isAuto)
        length.write(JsonPrimitive(512))
        assertEquals(512 to false, Prefs.maxTokens.value to Prefs.maxTokens.isAuto)
    }

    @Test
    fun importedChatIsACopy() {
        val c = chat("Trip", "Lyon")
        ChatStore.importChat(c)
        val file = buildJsonObject {
            put("type", "picochat-chat")
            put("chat", SyncData.encodeChat(c))
        }
        BackupManager.importJson(file)
        assertEquals(2, ChatStore.chats.value.size)
        assertNull(BackupManager.importJson(buildJsonObject { put("type", "other") }))
        assertNotNull(BackupManager.readBackup(file).obj()?.get("chats"))
    }
}
