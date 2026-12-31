package com.picochat.app.platform

import com.sun.jna.Callback
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.Structure
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Core Location of macOS, through the Objective-C runtime. The manager is made on the main thread, which has the run
 * loop it needs, then asked for its last position until it has one: no delegate class to build.
 */
internal object MacLocation {
    @Structure.FieldOrder("latitude", "longitude")
    class Coordinate : Structure(), Structure.ByValue {
        @JvmField var latitude: Double = 0.0
        @JvmField var longitude: Double = 0.0
    }

    private interface Work : Callback {
        fun run(context: Pointer?)
    }

    private const val RESTRICTED = 1
    private const val DENIED = 2

    /** The first time, the person has to answer the question of macOS. */
    private const val WAIT_MS = 20_000L

    fun current(): GeoPoint? {
        NativeLibrary.getInstance("CoreLocation") // loads the class
        val objc = NativeLibrary.getInstance("objc")
        val send = objc.getFunction("objc_msgSend")
        fun selector(name: String) = objc.getFunction("sel_registerName").invokePointer(arrayOf<Any>(name))
        fun call(target: Pointer, name: String): Pointer? = send.invokePointer(arrayOf<Any>(target, selector(name)))

        val type = objc.getFunction("objc_getClass").invokePointer(arrayOf<Any>("CLLocationManager")) ?: return null
        val manager = onMain {
            val made = call(call(type, "alloc")!!, "init")!!
            call(made, "requestWhenInUseAuthorization")
            call(made, "startUpdatingLocation")
            made
        } ?: return null
        println("TMP_MADE=" + manager)
        try {
            val end = System.currentTimeMillis() + WAIT_MS
            while (System.currentTimeMillis() < end) {
                val status = send.invokeInt(arrayOf<Any>(manager, selector("authorizationStatus")))
                println("TMP_STATUS=" + status + " location=" + call(manager, "location"))
                if (status == DENIED || status == RESTRICTED) return null
                val location = call(manager, "location")
                if (location != null) {
                    val at = send.invoke(Coordinate::class.java, arrayOf<Any>(location, selector("coordinate"))) as Coordinate
                    println("TMP_AT=" + at.latitude)
                    return GeoPoint(at.latitude, at.longitude)
                }
                Thread.sleep(300)
            }
            return null
        } finally {
            onMain {
                call(manager, "stopUpdatingLocation")
                call(manager, "release")
            }
        }
    }

    /** Callbacks the system may still call: they must not be collected before. */
    private val pending = mutableSetOf<Work>()

    /** Runs [block] on the main thread. Null when it does not come within a few seconds. */
    private fun <T> onMain(block: () -> T): T? {
        val system = NativeLibrary.getInstance("System")
        val result = CompletableFuture<T>()
        val work = object : Work {
            override fun run(context: Pointer?) {
                runCatching(block).onSuccess(result::complete).onFailure { println("TMP_FAIL=" + it); result.completeExceptionally(it) }
                synchronized(pending) { pending.remove(this) }
            }
        }
        synchronized(pending) { pending.add(work) }
        system.getFunction("dispatch_async_f")
            .invokeVoid(arrayOf<Any?>(system.getGlobalVariableAddress("_dispatch_main_q"), null, work))
        return runCatching { result.get(5, TimeUnit.SECONDS) }.getOrNull()
    }
}
