package com.picochat.app

import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.parseUsage
import com.picochat.app.engine.TokenUsage
import com.picochat.app.ui.screens.chat.closeMarks
import com.picochat.app.ui.screens.chat.nextLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The answer shown while it is written, and the tokens a service counts for it. */
class LiveAnswerTest {
    @Test
    fun signsStillOpenNeverShow() {
        assertEquals("un **mo**", closeMarks("un **mo"))
        assertEquals("un **mot**", closeMarks("un **mot*"))
        assertEquals("un ", closeMarks("un **"))
        assertEquals("du `code`", closeMarks("du `code"))
        assertEquals("```\na ** b", closeMarks("```\na ** b"))
        assertEquals("**fini** ici", closeMarks("**fini** ici"))
    }

    @Test
    fun theShownTextCatchesUpWithoutCuttingAPairOfCharacters() {
        assertEquals(2, nextLength("bonjour", 0))
        assertEquals(20, nextLength("a".repeat(120), 0))
        assertEquals(3, nextLength("a\uD83D\uDE00b", 0))
    }

    @Test
    fun tokensAreReadFromEachService() {
        assertEquals(
            TokenUsage(12, 30, 8),
            parseUsage(CloudProvider.OPENAI, """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":30,"completion_tokens_details":{"reasoning_tokens":8}}}"""),
        )
        assertEquals(
            TokenUsage(25, 1),
            parseUsage(CloudProvider.ANTHROPIC, """{"type":"message_start","message":{"usage":{"input_tokens":5,"cache_read_input_tokens":20,"output_tokens":1}}}"""),
        )
        assertEquals(
            TokenUsage(7, 15, 5),
            parseUsage(CloudProvider.GEMINI, """{"usageMetadata":{"promptTokenCount":7,"candidatesTokenCount":10,"thoughtsTokenCount":5}}"""),
        )
        assertNull(parseUsage(CloudProvider.OPENAI, """{"choices":[{"delta":{"content":"usage"}}],"usage":null}"""))
    }
}
