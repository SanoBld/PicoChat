package com.picochat.app

import com.picochat.app.util.Disk
import com.sun.jna.Library
import com.sun.jna.Native
import java.awt.EventQueue
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.util.UUID
import kotlin.concurrent.thread

/**
 * One PicoChat at a time for the same data. The first one holds a lock (the system frees it, even after a crash) and
 * listens on this computer only; the next ones ask it to show its window and hand over what they were started
 * with (a file to open, a link). The word in the file keeps other programs from doing the same.
 */
internal object SingleInstance {
    private interface User32 : Library {
        fun AllowSetForegroundWindow(processId: Int): Boolean
    }

    private const val TIMEOUT_MS = 2_000
    private const val ANY_PROCESS = -1
    private const val MAX_ARGS = 16
    private const val MAX_ARG = 20_000 // writeUTF takes 65 535 bytes

    private var lock: FileLock? = null // kept until the end of the process

    /** False when another PicoChat runs and was asked to open: this one has nothing to do. */
    fun claim(args: List<String>, onOpen: (List<String>) -> Unit): Boolean {
        val folder = File(Disk.dir("data"))
        val address = File(folder, "instance.txt")
        // A disk without locks: like before, nothing prevents a second one
        val first = runCatching {
            lock = RandomAccessFile(File(folder, "instance.lock"), "rw").channel.tryLock()
            lock != null
        }.getOrDefault(true)
        if (first) runCatching { listen(address, onOpen) }
        return first || !askToOpen(address, args)
    }

    private fun listen(address: File, onOpen: (List<String>) -> Unit) {
        val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val word = UUID.randomUUID().toString()
        Disk.writeAtomic(address.path, "${server.localPort} $word")
        thread(isDaemon = true, name = "single-instance") {
            while (true) {
                runCatching {
                    server.accept().use { client ->
                        client.soTimeout = TIMEOUT_MS
                        if (client.getInputStream().readNBytes(word.length).decodeToString() != word) return@use
                        val input = DataInputStream(client.getInputStream())
                        val args = List(input.readInt().coerceIn(0, MAX_ARGS)) { input.readUTF() }
                        EventQueue.invokeLater { onOpen(args) }
                        client.getOutputStream().write(1)
                    }
                }
            }
        }
    }

    private fun askToOpen(address: File, args: List<String>): Boolean = runCatching {
        // Windows only lets the program the person just started bring a window to the front
        if (isWindows) runCatching { Native.load("user32", User32::class.java).AllowSetForegroundWindow(ANY_PROCESS) }
        val (port, word) = address.readText().split(' ')
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port.toInt()), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            val output = DataOutputStream(socket.getOutputStream())
            output.write(word.encodeToByteArray())
            val sent = args.filter { it.length <= MAX_ARG }.take(MAX_ARGS)
            output.writeInt(sent.size)
            sent.forEach(output::writeUTF)
            output.flush()
            socket.getInputStream().read() == 1
        }
    }.getOrDefault(false)
}
