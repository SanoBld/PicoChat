package com.picochat.app

import androidx.compose.ui.geometry.Offset
import com.picochat.app.core.LocaleManager
import com.picochat.app.data.cloud.CloudAccount
import com.picochat.app.data.cloud.CloudModelInfo
import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.store.Prefs
import kotlin.test.Test
import kotlin.test.assertEquals

/** A message box that keeps the focus makes a phone bring the keyboard back by itself. */
class FocusTest {
    @Test
    fun theMessageBoxIsLeftByATouchElsewhereAndByThePlusButton() {
        AppBootstrap.start()
        val intro = Prefs.introDone.value
        val cloud = Prefs.cloudEnabled.value
        Prefs.introDone.set(true)
        LocaleManager.apply("fr")
        // A model to talk to, or the box stays off. Nothing is sent.
        val account = CloudAccount(
            provider = CloudProvider.entries.first { it.id == "custom" }, name = "test", apiKey = "k",
            baseUrl = "http://127.0.0.1:9/v1", models = listOf(CloudModelInfo("m", "M")),
        )
        Prefs.cloudEnabled.set(true)
        CloudStore.save(account)
        CloudStore.select("cloud:${account.id}/m")
        try {
            Stage(400, 868, 1f).use { s ->
                s.live(2.0)
                assertEquals(0, s.focusedFields(), "nothing is typed in when the app opens")
                s.type("salut", 0.02)
                assertEquals(1, s.focusedFields())
                s.tapAt(Offset(200f, 200f))
                s.live(0.5)
                assertEquals(0, s.focusedFields(), "left by a touch above the box")
                s.type("salut", 0.02)
                s.tap("Ajouter et options")
                assertEquals(0, s.focusedFields(), "left when the sheet of the + button opens")
            }
        } finally {
            CloudStore.remove(account.id)
            Prefs.cloudEnabled.set(cloud)
            Prefs.introDone.set(intro)
        }
    }
}
