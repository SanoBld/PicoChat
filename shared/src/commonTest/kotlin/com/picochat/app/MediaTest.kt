package com.picochat.app

import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.parseModelList
import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.domain.ImageLookup
import com.picochat.app.domain.MediaRequests
import com.picochat.app.domain.MemoryTags
import com.picochat.app.domain.PhotoCards
import com.picochat.app.domain.Wav
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaTest {
    private fun chat(question: String, answer: String) =
        listOf(ChatMessage(role = ChatRole.USER, text = question), ChatMessage(role = ChatRole.ASSISTANT, text = answer))

    @Test
    fun photoRequests() {
        assertEquals("", MediaRequests.photo("montre moi une image de lui"))
        assertEquals("", MediaRequests.photo("Montre-moi sa photo"))
        assertEquals("", MediaRequests.photo("à quoi il ressemble ?"))
        assertEquals("", MediaRequests.photo("show me a photo of this monument"))
        assertEquals("Lyon", MediaRequests.photo("montre moi une photo de Lyon stp"))
        assertNull(MediaRequests.photo("montre moi une photo de mon chien"))
        assertNull(MediaRequests.photo("montre moi une photo de lui et raconte sa vie"))
        assertNull(MediaRequests.photo("comment retoucher une photo ?"))
    }

    @Test
    fun whoIsMeant() {
        val macron = chat("qui est le président de la france ?", "Emmanuel Macron est le président de la République française.")
        assertEquals("Emmanuel Macron", MediaRequests.subjectOf(macron))
        assertEquals("Marie Curie", MediaRequests.subjectOf(chat("parle moi de Marie Curie", "C'était une physicienne née à Varsovie.")))
        assertEquals("Paris", MediaRequests.subjectOf(chat("quelle est la capitale ?", "La capitale est Paris.")))
        assertEquals("Tour Eiffel", MediaRequests.subjectOf(chat("le monument le plus connu ?", "La **Tour Eiffel** sans doute.")))
        assertNull(MediaRequests.subjectOf(emptyList()))
    }

    @Test
    fun drawingAndSounds() {
        assertTrue(MediaRequests.drawing("génère moi une image d'un chat roux"))
        assertTrue(MediaRequests.drawing("dessine-moi un mouton"))
        assertTrue(MediaRequests.drawing("can you create a logo for my bakery"))
        assertFalse(MediaRequests.drawing("dessine un chat en ascii"))
        assertFalse(MediaRequests.drawing("génère une image svg d'une maison"))
        assertFalse(MediaRequests.drawing("comment dessiner un chat ?"))
        assertTrue(MediaRequests.music("compose une musique joyeuse"))
        assertTrue(MediaRequests.music("fais le son d'un chat"))
        assertFalse(MediaRequests.music("écris les paroles d'une chanson"))
        assertFalse(MediaRequests.music("fais une liste de musique pour courir"))
        assertTrue(MediaRequests.audio("génère un fichier audio qui dit bonjour"))
        assertTrue(MediaRequests.audio("raconte une histoire en audio"))
        assertFalse(MediaRequests.audio("comment convertir un fichier en mp3 ?"))
        assertTrue(MediaRequests.audioOfLast("mets ça en fichier audio"))
        assertFalse(MediaRequests.audioOfLast("fais un fichier audio d'un poème sur la mer"))
    }

    @Test
    fun photoTagsAreNeverShown() {
        assertEquals("Voici.", MemoryTags.hide("Voici.\n\n[[image: lui]]"))
        assertEquals("Voici.", MemoryTags.hide("Voici. [[image: Ly"))
        assertEquals(listOf("Lyon, France"), PhotoCards.queries("a\n[[image: Lyon, France]]\n[[image: Lyon, France]]"))
    }

    @Test
    fun thePageNamedLikeTheQueryWins() {
        val body = """{"query":{"pages":{"1":{"title":"Brigitte Macron","index":1,"thumbnail":{"source":"https://x/b.jpg"}},
            "2":{"title":"Emmanuel Macron","index":2,"thumbnail":{"source":"https://x/e.jpg"}}}}}"""
        val found = ImageLookup.parse(body, "emmanuel macron", "fr")!!
        assertEquals("https://x/e.jpg", found.url)
        assertEquals("https://fr.wikipedia.org/wiki/Emmanuel_Macron", found.page)
        assertNull(ImageLookup.parse("<!DOCTYPE html>"))
    }

    @Test
    fun imageModelsAreRecognised() {
        val json = AppJson.parseToJsonElement(
            """{"data":[{"id":"a/draws","architecture":{"output_modalities":["image"]}},
            {"id":"b/both","architecture":{"output_modalities":["text","image"]}},
            {"id":"grok-imagine-image"},{"id":"wisdom-7b"}]}""",
        )
        assertEquals(listOf(2, 1, 2, 0), parseModelList(CloudProvider.OPENROUTER, json).map { it.imageKind })
    }

    @Test
    fun wavKeepsTheSound() {
        val bytes = Wav.encode(listOf(floatArrayOf(0f, 0.5f), floatArrayOf(-0.5f)), 22_050)
        val (samples, rate) = Wav.decode(bytes)!!
        assertEquals(22_050, rate)
        assertEquals(3, samples.size)
        assertTrue(abs(samples[1] - 0.5f) < 0.001f && abs(samples[2] + 0.5f) < 0.001f)
        assertEquals("1:05", Wav.length(65 * rate, rate))
    }
}
