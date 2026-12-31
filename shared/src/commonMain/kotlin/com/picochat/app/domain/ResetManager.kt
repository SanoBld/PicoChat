package com.picochat.app.domain

import com.picochat.app.core.LocaleManager
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.data.sync.SyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Erase data: chats only, or the whole app. */
object ResetManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun eraseChats() {
        ChatService.stop()
        ChatStore.clearAll()
        ChatStore.flush()
        Pictures.clear()
        Attachments.clearCache()
        DocStore.keepOnly(emptySequence())
    }

    /** Chats, memory, models, cloud accounts and settings. The intro shows again afterwards. */
    fun resetAll(): Job = scope.launch {
        SyncService.reset() // first: the other devices must not lose anything
        ChatService.release()
        ModelManager.deleteAll()
        eraseChats()
        MemoryStore.clear()
        ProjectStore.clear()
        CloudStore.clear()
        Prefs.resetAll()
        LocaleManager.apply("")
    }
}
