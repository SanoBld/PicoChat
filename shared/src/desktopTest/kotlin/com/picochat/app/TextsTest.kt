package com.picochat.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Every text used by the screens exists, in every language. */
class TextsTest {
    private val texts = File("src/commonMain/composeResources/files")

    private fun keys(lang: String) = Json.parseToJsonElement(File(texts, "strings_$lang.json").readText()).jsonObject.keys

    @Test
    fun languagesHaveTheSameTexts() {
        val english = keys("en")
        for (lang in listOf("fr", "es", "de")) assertEquals(english, keys(lang), lang)
    }

    @Test
    fun usedTextsExist() {
        val call = Regex("""\btr\(\s*"([a-z0-9_]+)"""")
        val comment = Regex("""//.*|/\*[\s\S]*?\*/""")
        val used = File("src").walk().filter { it.extension == "kt" && "Test" !in it.path }
            .flatMap { file -> call.findAll(file.readText().replace(comment, "")).map { it.groupValues[1] } }.toSet()
        assertTrue(used.size > 100, "The texts used by the screens were not found")
        assertEquals(emptySet(), used - keys("en"))
    }
}
