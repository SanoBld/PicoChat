package com.picochat.app

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

/**
 * Windows: Ctrl+Alt+Space from any program. Windows gives the key to the thread that asked for it, which waits
 * for it in its own message loop. Nothing happens when another program already holds the key.
 */
internal object GlobalHotKey {
    private interface User32 : Library {
        fun RegisterHotKey(window: Pointer?, id: Int, modifiers: Int, key: Int): Boolean
        fun UnregisterHotKey(window: Pointer?, id: Int): Boolean
        fun GetMessageW(message: Pointer, window: Pointer?, min: Int, max: Int): Int
        fun PostThreadMessageW(thread: Int, message: Int, wParam: Pointer?, lParam: Pointer?): Boolean
    }

    private interface Kernel32 : Library {
        fun GetCurrentThreadId(): Int
    }

    private const val ALT = 0x1
    private const val CONTROL = 0x2
    private const val NO_REPEAT = 0x4000
    private const val SPACE = 0x20
    private const val WM_QUIT = 0x12
    private const val WM_HOTKEY = 0x312

    /** Starts listening. Returns what stops it. */
    fun listen(onPress: () -> Unit): () -> Unit {
        if (!isWindows) return {}
        return runCatching {
            val user = Native.load("user32", User32::class.java)
            val kernel = Native.load("kernel32", Kernel32::class.java)
            val id = CompletableFuture<Int>()
            thread(isDaemon = true, name = "hot-key") {
                id.complete(kernel.GetCurrentThreadId())
                if (!user.RegisterHotKey(null, 1, CONTROL or ALT or NO_REPEAT, SPACE)) return@thread
                // MSG: the window handle, then the number of the message
                val message = Memory(64)
                while (user.GetMessageW(message, null, 0, 0) > 0) {
                    if (message.getInt(Native.POINTER_SIZE.toLong()) == WM_HOTKEY) EventQueue.invokeLater(onPress)
                }
                user.UnregisterHotKey(null, 1)
            }
            val stop: () -> Unit = { user.PostThreadMessageW(id.get(), WM_QUIT, null, null) }
            stop
        }.getOrDefault({})
    }
}
