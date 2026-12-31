package com.picochat.app.domain

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.picochat.app.AppBootstrap
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.data.sync.SyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Start of the app, the same for the main window and the Android assistant card (one process, one state). */
object AppServices {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    /** Everything is loaded. Reading it in a composable makes the UI follow it. */
    var ready by mutableStateOf(false)
        private set

    /** Loads the settings, chats, memory, models and texts, then starts the services. Later calls do nothing. */
    suspend fun load() = lock.withLock {
        if (ready) return@withLock
        AppBootstrap.start()
        withContext(Dispatchers.Default) {
            ChatStore.load()
            MemoryStore.load()
            ProjectStore.load()
            ModelManager.init()
            CloudStore.load()
            Attachments.clearCache()
            DocStore.keepOnly(ChatStore.chats.value.asSequence().flatMap { it.messages })
            DiskCleaner.run(ChatStore.chats.value)
        }
        start()
        ready = true
    }

    private fun start() {
        connectChat()
        SyncService.init()
        NotifService.attach(scope)
        BackgroundService.attach(scope)
        ModelManager.resumeInterrupted()
        Updates.attach()
        if (Prefs.locationEnabled.value) scope.launch { LocationService.refresh() }
    }

    /** Gives the chat its access to the position, the phone data and the voice. */
    private fun connectChat() {
        ChatHooks.place = { LocationService.state.value.toPlace() }
        ChatHooks.refreshPlace = { LocationService.refresh().toPlace() }
        ChatHooks.deviceData = { question -> DeviceData.build(question)?.let { DeviceNote(it.text, it.step, it.detail) } }
        ChatHooks.speak = { id, text -> scope.launch { VoiceService.speak(id, text) } }
        ChatHooks.stopSpeaking = { VoiceService.stop() }
    }

    private fun LocationState.toPlace(): Place? =
        label?.let { Place(label = it, city = city.orEmpty(), address = address.orEmpty(), lat = lat, lon = lon) }
}
