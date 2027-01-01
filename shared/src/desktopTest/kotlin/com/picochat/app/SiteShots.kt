package com.picochat.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.picochat.app.core.LocaleManager
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.domain.ChatService
import com.picochat.app.ui.App
import kotlinx.coroutines.CoroutineDispatcher
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test

/**
 * Pictures and videos of the website (site/assets), taken from the real app with a real local model.
 *
 * Skipped unless PICO_SHOTS=<output folder> and PICO_TEST_GGUF=<model.gguf> are set. PICO_SHOTS_ONLY=<name,name> keeps a few
 * scenes. Needs ffmpeg and, on a machine without a screen, Xvfb. tools/site-shots/README.md says how to run it.
 */
class SiteShots {
    private val out = System.getenv("PICO_SHOTS")
    private val only = System.getenv("PICO_SHOTS_ONLY")?.split(',')

    @Test
    fun takeThem() {
        if (out == null) return
        prepare(System.getenv("PICO_TEST_GGUF"))
        for ((name, scene) in SiteScenes.all) if (only == null || name in only) {
            println("== $name")
            runCatching { scene(File(out)) }.onFailure { println("$name FAILED: $it"); it.printStackTrace() }
        }
    }

    private fun prepare(model: String?) {
        File(out).mkdirs()
        AppBootstrap.start()
        Prefs.introDone.set(true)
        Prefs.themeMode.set("dark")
        Prefs.accent.set("blue")
        Prefs.liteMode.set("off")
        Prefs.webAuto.set(false)
        LocaleManager.apply(System.getenv("PICO_SHOTS_LANG") ?: "fr")
        if (model != null) {
            val m = InstalledModel(
                id = "unsloth/Qwen3-4B-Instruct-2507-GGUF/${File(model).name}", repo = "unsloth/Qwen3-4B-Instruct-2507-GGUF",
                fileName = File(model).name, path = model, sizeBytes = File(model).length(),
            )
            File(com.picochat.app.util.Disk.dir("data"), "models.json").writeText(
                com.picochat.app.data.model.AppJson.encodeToString(listOf(m)),
            )
            // The app looks for its models in its own folder
            val link = File(com.picochat.app.util.Disk.dir("models"), File(model).name).toPath()
            java.nio.file.Files.deleteIfExists(link)
            java.nio.file.Files.createSymbolicLink(link, File(model).toPath())
            Prefs.activeModelId.set(m.id)
        }
    }
}

/**
 * Compose tidies its list of node rectangles on the window thread (AWT) a moment after a change, as in the real app where
 * everything happens there. A scene driven from the test thread is tidied while it draws: "LayoutNode not found in RectList".
 */
private fun <T> onUi(block: () -> T): T {
    if (SwingUtilities.isEventDispatchThread()) return block()
    var result: Result<T>? = null
    SwingUtilities.invokeAndWait { result = runCatching(block) }
    return checkNotNull(result).getOrThrow()
}

/** The app drawn off screen, at the size of a phone or a window, driven by the texts it shows. */
class Stage(val width: Int, val height: Int, val density: Float, private val statusBar: Int = 0) : AutoCloseable {
    private val tasks = ConcurrentLinkedQueue<Runnable>()
    private val dispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) { tasks += block }
    }
    private val px = IntSize((width * density).toInt(), (height * density).toInt())
    private val scene = onUi {
        ImageComposeScene(px.width, px.height, Density(density), dispatcher) {
            App(frame = { content ->
                Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                    if (statusBar > 0) Box(Modifier.fillMaxWidth().height(statusBar.dp))
                    Box(Modifier.weight(1f)) { content() }
                }
            })
        }
    }
    private var shown: Image? = null
    private var pipe: OutputStream? = null
    private var written = 0L
    private var recordStart = 0L
    private val frame = Bitmap().apply { allocPixels(ImageInfo(px.width, px.height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)) }

    private fun draw() = onUi {
        repeat(tasks.size) { tasks.poll()?.run() }
        shown?.close()
        shown = scene.render(System.nanoTime())
    }

    private fun touch(type: PointerEventType, at: Offset) {
        onUi { scene.sendPointerEvent(type, at, type = PointerType.Touch) }
    }

    /** Lets the app live for [seconds], filming when a video is open. Stops early when [until] is true. */
    fun live(seconds: Double, until: () -> Boolean = { false }) {
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        while (System.nanoTime() < end && !until()) {
            val start = System.nanoTime()
            draw()
            pipe?.let { write(it) }
            val rest = 1_000_000_000 / FPS - (System.nanoTime() - start)
            if (rest > 0) Thread.sleep(rest / 1_000_000, (rest % 1_000_000).toInt())
        }
    }

    private fun write(to: OutputStream) {
        val due = (System.nanoTime() - recordStart) * FPS / 1_000_000_000 + 1
        if (written >= due) return
        checkNotNull(shown).readPixels(frame)
        val bytes = checkNotNull(frame.readPixels())
        while (written < due) { to.write(bytes); written++ }
    }

    fun film(file: File, action: () -> Unit) {
        val p = ProcessBuilder(
            "ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", "${px.width}x${px.height}", "-r", "$FPS", "-i", "-",
            "-c:v", "libx264", "-preset", "ultrafast", "-crf", "12", "-pix_fmt", "yuv420p", file.path,
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        recordStart = System.nanoTime()
        written = 0
        pipe = p.outputStream.buffered(1 shl 22)
        try { action() } finally {
            pipe?.close()
            pipe = null
            p.waitFor()
        }
    }

    fun photo(file: File) {
        draw()
        file.writeBytes(checkNotNull(checkNotNull(shown).encodeToData(EncodedImageFormat.PNG)).bytes)
    }

    private fun nodes(): List<SemanticsNode> =
        onUi { scene.semanticsOwners.toList().asReversed().flatMap { it.getAllSemanticsNodes(mergingEnabled = true) } }

    private fun SemanticsNode.words(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    fun focusedFields() = nodes().count { it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.contains(SemanticsActions.SetText) }

    fun texts(): List<String> = nodes().flatMap { it.words() }

    fun find(text: String, exact: Boolean = false): SemanticsNode? {
        val seen = nodes().filter { n -> n.boundsInWindow.let { it.width > 0 && it.height > 0 } }
        return seen.firstOrNull { n -> n.words().any { it == text } } ?: if (exact) null else seen.firstOrNull { n -> n.words().any { text in it } }
    }

    fun tap(text: String, after: Double = 1.0) {
        val n = checkNotNull(find(text)) { "\"$text\" is not on screen: ${texts()}" }
        tapAt(n.boundsInWindow.center)
        live(after)
    }

    /** A sub-tab of a page: the same word can be a title of the page behind it. */
    fun tapTab(text: String, after: Double = 1.0) {
        val n = checkNotNull(nodes().lastOrNull { n -> n.boundsInWindow.width > 0 && n.words().any { it == text } }) { "\"$text\" is not on screen: ${texts()}" }
        tapAt(n.boundsInWindow.center)
        live(after)
    }

    fun tapAt(at: Offset) {
        touch(PointerEventType.Press, at)
        live(0.08)
        touch(PointerEventType.Release, at)
    }

    /** The message box: the lowest field on screen (the closed side menu has its search field off screen). */
    private fun field() = nodes().filter { it.config.contains(SemanticsActions.SetText) && it.boundsInWindow.width > 0 }.maxBy { it.boundsInWindow.bottom }

    /** Opens a tab: from the bar, or from the side menu on the main page of a phone. */
    fun tab(name: String, after: Double = 1.0) {
        if (find(name, exact = true) == null) tap("Ouvrir le menu", 1.5)
        tap(name, after)
    }

    private fun write(text: String) {
        val box = field()
        onUi { box.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text)) }
    }

    /** Writes in the message box, letter by letter. */
    fun type(text: String, speed: Double = 0.045) {
        tapAt(field().boundsInWindow.center)
        live(0.4)
        for (i in 1..text.length) {
            write(text.take(i))
            live(speed)
        }
    }

    /** Empties the message box, which the app would keep as a draft. */
    fun clear() {
        write("")
        live(1.0)
    }

    /** A finger that drags by [dy] dp (negative: the page goes down). */
    fun swipe(dy: Float, dx: Float = 0f, from: Offset = Offset(px.width * .5f, px.height * .6f), seconds: Double = 0.5) {
        val steps = (seconds * FPS).toInt().coerceAtLeast(4)
        touch(PointerEventType.Press, from)
        for (i in 1..steps) {
            val k = i / steps.toFloat()
            val e = k * k * (3 - 2 * k)
            touch(PointerEventType.Move, from + Offset(dx, dy) * density * e)
            live(1.0 / FPS)
        }
        live(0.05)
        touch(PointerEventType.Release, from + Offset(dx, dy) * density)
        live(0.5)
    }

    override fun close() = onUi {
        scene.close()
        // What the app cancels only ends when its tasks run: it would still be listening in the next test.
        while (true) (tasks.poll() ?: break).run()
    }

    companion object {
        const val FPS = 30
        fun phone() = Stage(400, 868, 2f, statusBar = 28)
        fun window() = Stage(1200, 752, 1.5f) // even sizes in pixels, for the video
    }
}

/** What is filmed and photographed. The names are those of PICO_SHOTS_ONLY; the order matters: the later pages show the earlier chats. */
object SiteScenes {
    private fun Stage.answer(max: Double = 200.0) {
        live(1.0)
        live(max) { ChatService.generatingChatId.value == null }
        live(1.5)
    }

    private fun Stage.ask(question: String) {
        live(0.6)
        type(question)
        live(0.4)
        tap("Envoyer", 0.1)
        answer()
        println("asked: $question ${ChatStore.chats.value.first().messages.last().stats}")
    }

    /** Loads the model and its instructions, so that a film starts with an app that is already in use. */
    private fun warmUp() = Stage.phone().use { s ->
        s.live(3.0)
        s.ask("Bonjour")
        ChatStore.delete(ChatStore.chats.value.first().id)
        s.live(0.5)
    }

    /** A chat with one question. Without the memory, which these questions have nothing to teach. */
    private fun oneAnswer(question: String, to: File) {
        Prefs.memoryEnabled.set(false)
        Stage.phone().use { s -> s.live(3.0); s.ask(question); s.photo(to) }
        Prefs.memoryEnabled.set(true)
    }

    private fun fileAnswer(question: String, chat: File, viewer: File) {
        Prefs.memoryEnabled.set(false)
        Stage.phone().use { s ->
            s.live(3.0); s.ask(question); s.photo(chat)
            println(ChatStore.chats.value.first().messages.last().text.take(1500))
            s.tap(" · Ouvrir", 4.0); s.photo(viewer)
        }
        Prefs.memoryEnabled.set(true)
    }

    /** Opens a page of the settings, further down the list if needed. */
    private fun Stage.setting(name: String) {
        live(3.0)
        tab("Paramètres", 2.0)
        var tries = 0
        while (find(name) == null && tries++ < 6) swipe(-400f)
        tap(name, 2.5)
    }

    val all: List<Pair<String, (File) -> Unit>> = listOf(
        "memory" to { dir ->
            for (t in listOf("Habite à Lyon avec un chat, Biscuit", "Préfère les réponses courtes", "Est végétarienne")) MemoryStore.add(t)
            Stage.phone().use { s -> s.live(3.0); s.tab("Mémoire", 2.5); s.photo(File(dir, "memory.png")) }
        },
        "phone" to { dir ->
            warmUp()
            Stage.phone().use { s ->
                s.live(3.0)
                s.photo(File(dir, "home.png"))
                s.film(File(dir, "phone.mp4")) { s.ask("Pourquoi le ciel est bleu ? Réponds en deux phrases."); s.live(2.0) }
            }
        },
        "desktop" to { dir ->
            warmUp()
            Stage.window().use { s ->
                s.live(3.0)
                s.photo(File(dir, "desktop.png"))
                s.film(File(dir, "desktop.mp4")) { s.ask("Donne-moi trois idées de dîner rapide, en une ligne chacune."); s.live(2.0) }
            }
        },
        "table" to { dir -> oneAnswer("Compare le vélo, le bus et la marche dans un tableau à trois colonnes : transport, km/h, coût. Un ou deux mots par case.", File(dir, "chat.png")) },
        "code" to { dir -> oneAnswer("Écris en Python une fonction moyenne(notes) très courte, avec un exemple.", File(dir, "code.png")) },
        "chats" to { dir -> Stage.phone().use { s -> s.live(3.0); s.tap("Ouvrir le menu", 2.5); s.photo(File(dir, "chats.png")) } },
        "light" to { dir ->
            Prefs.themeMode.set("light")
            Stage.phone().use { s -> s.live(3.0); s.photo(File(dir, "light.png")) }
            Prefs.themeMode.set("dark")
        },
        "library" to { dir -> Stage.phone().use { s -> s.live(3.0); s.type("/"); s.live(1.5); s.photo(File(dir, "library.png")); s.clear() } },
        "settings" to { dir -> Stage.phone().use { s -> s.live(3.0); s.tab("Paramètres", 2.5); s.photo(File(dir, "settings.png")) } },
        "look" to { dir -> Stage.phone().use { s -> s.setting("Apparence"); s.photo(File(dir, "look.png")) } },
        "models" to { dir ->
            Stage.phone().use { s -> s.live(3.0); s.tab("Modèles", 5.0); s.photo(File(dir, "models.png")); s.tap("LFM2.5 1.2B", 2.5); s.photo(File(dir, "model.png")) }
        },
        "projects" to { dir ->
            val p = ProjectStore.create("Voyage à Lisbonne", "Préparer la semaine d'avril", "✈️")
            ProjectStore.update(p.id) {
                it.copy(instructions = "Réponds court, avec des listes. Budget : 600 € par personne.", prompts = listOf("Que voir le premier jour ?", "Fais la liste de la valise"))
            }
            ProjectStore.addText(p.id, "Billets d'avion", "Départ de Lyon le 12 avril à 9 h 40, retour le 19 avril.")
            ProjectStore.addText(p.id, "Idées de visites", "Belém, l'Alfama, le tram 28, Sintra.")
            Stage.phone().use { s -> s.live(3.0); s.tap("Ouvrir le menu", 2.0); s.tap("Projets", 2.0); s.tap("Voyage à Lisbonne", 2.5); s.tapTab("Documents", 2.0); s.photo(File(dir, "project.png")) }
        },
        "chatset" to { dir ->
            Stage.phone().use { s -> s.live(3.0); s.ask("Active le noir pur"); s.photo(File(dir, "chatset.png")) }
            Prefs.pureBlack.set(false)
        },
        "store" to { dir -> Stage.phone().use { s -> s.live(3.0); s.tab("Modèles", 5.0); s.tapTab("Code", 3.0); s.photo(File(dir, "store.png")) } },
        "doc" to { dir -> fileAnswer("Fais-moi un fichier Word : une courte lettre pour demander à mon propriétaire de réparer le chauffage.", File(dir, "doc-chat.png"), File(dir, "doc.png")) },
        "threed" to { dir -> fileAnswer("Crée un fichier 3D .scad d'un bonhomme de neige : trois boules empilées, un nez pointu et un chapeau.", File(dir, "3d-chat.png"), File(dir, "3d.png")) },
        "voice" to { dir -> Stage.phone().use { s -> s.live(3.0); s.tap("Mode vocal", 5.0); s.photo(File(dir, "voice.png")) } },
        "updates" to { dir -> Stage.phone().use { s -> s.setting("Mises à jour"); s.live(3.0); s.photo(File(dir, "updates.png")) } },
        // last: the home page then says that the sync waits for another device
        "sync" to { dir -> Stage.phone().use { s -> s.setting("Synchronisation"); s.tap("Créer un groupe", 3.0); s.photo(File(dir, "sync.png")) } },
    )
}
