package com.picochat.app

import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.model.quantOf
import com.picochat.app.data.model.recommendedModels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModelsTest {
    @Test
    fun quantIsReadFromTheFileName() {
        assertEquals("Q4_K_M", quantOf("Qwen3-4B-Instruct-2507-Q4_K_M.gguf"))
        assertEquals("IQ3_XS", quantOf("model-IQ3_XS.gguf"))
        assertEquals("BF16", quantOf("model-bf16.gguf"))
        assertEquals("", quantOf("readme.gguf"))
    }

    @Test
    fun bytesAreFormatted() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("2 KB", formatBytes(1536))
        assertEquals("2.5 GB", formatBytes((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun defaultFileIsQ4AndNeverTheProjector() {
        val files = listOf(
            HfFileInfo("m-Q8_0.gguf", 800),
            HfFileInfo("mmproj-F16.gguf", 50),
            HfFileInfo("m-Q4_K_M.gguf", 400),
        )
        assertEquals("m-Q4_K_M.gguf", HfService.pickDefault(files)?.name)
        assertEquals("m-Q8_0.gguf", HfService.pickDefault(files.filter { it.quant != "Q4_K_M" })?.name)
    }

    @Test
    fun recommendedListIsComplete() {
        assertEquals(18, recommendedModels.map { it.repo }.distinct().size)
        assertTrue(recommendedModels.all { it.repo.contains('/') && it.about.isNotEmpty() })
    }

    @Test
    fun piecesOfABigModelAreOneFile() {
        val files = HfService.joinPieces(
            listOf(
                HfFileInfo("Q4_K_M/m-Q4_K_M-00002-of-00002.gguf", 30),
                HfFileInfo("m-Q2_K.gguf", 40),
                HfFileInfo("Q4_K_M/m-Q4_K_M-00001-of-00002.gguf", 50),
                HfFileInfo("Q8_0/m-Q8_0-00001-of-00003.gguf", 70), // the others are missing
            ),
        )
        assertEquals(listOf("m-Q2_K.gguf", "Q4_K_M/m-Q4_K_M-00001-of-00002.gguf"), files.map { it.name })
        val big = files.last()
        assertEquals(80, big.sizeBytes)
        assertEquals(listOf("Q4_K_M/m-Q4_K_M-00001-of-00002.gguf" to 50L, "Q4_K_M/m-Q4_K_M-00002-of-00002.gguf" to 30L), big.parts.map { it.name to it.sizeBytes })
        assertEquals("Q4_K_M", big.quant)
        val installed = InstalledModel(id = "x", fileName = "m-Q4_K_M-00001-of-00002.gguf", path = "/d/r__m-Q4_K_M-00001-of-00002.gguf")
        assertEquals("m-Q4_K_M", installed.displayName)
        assertEquals(listOf("/d/r__m-Q4_K_M-00002-of-00002.gguf"), installed.otherFiles)
        assertEquals(emptyList(), installed.copy(path = "/d/m.gguf").otherFiles)
    }

    @Test
    fun helperFilesAreNeverTheModel() {
        val files = listOf(
            HfFileInfo("MTP/gemma-Q4_K_M.gguf", 90),
            HfFileInfo("mtp-gemma.gguf", 95),
            HfFileInfo("imatrix_unsloth.gguf", 10),
            HfFileInfo("gemma-UD-Q4_K_M.gguf", 9000),
        )
        assertEquals("gemma-UD-Q4_K_M.gguf", HfService.pickDefault(files)?.name)
    }
}
