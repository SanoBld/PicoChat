package com.picochat.app.platform

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer

/**
 * GeoClue, the location service of Linux desktops, over the system D-Bus. It is talked to from this process:
 * it forgets a client as soon as its connection closes, so no command line tool can do it in several steps.
 */
internal object LinuxLocation {
    private interface Gio : Library {
        fun g_bus_get_sync(type: Int, cancellable: Pointer?, error: Pointer?): Pointer?
        fun g_dbus_connection_call_sync(
            connection: Pointer, bus: String, path: String, iface: String, method: String, parameters: Pointer?,
            replyType: Pointer?, flags: Int, timeoutMs: Int, cancellable: Pointer?, error: Pointer?,
        ): Pointer?
        fun g_variant_parse(type: Pointer?, text: String, limit: Pointer?, end: Pointer?, error: Pointer?): Pointer?
        fun g_variant_print(value: Pointer, annotate: Int): Pointer
        fun g_variant_unref(value: Pointer)
        fun g_free(memory: Pointer)
        fun g_object_unref(thing: Pointer)
    }

    private const val SYSTEM_BUS = 1
    private const val SERVICE = "org.freedesktop.GeoClue2"
    private const val CLIENT = "$SERVICE.Client"
    private const val PROPERTIES = "org.freedesktop.DBus.Properties"
    private const val EXACT = 8
    private const val CALL_MS = 3_000
    private const val WAIT_MS = 10_000L

    /** Name of the .desktop file of the package: GeoClue asks the person about it. */
    private const val DESKTOP_ID = "picochat-PicoChat"

    fun current(): GeoPoint? {
        val gio = Native.load("gio-2.0", Gio::class.java)
        val bus = gio.g_bus_get_sync(SYSTEM_BUS, null, null) ?: return null
        try {
            /** The reply as GLib writes it, like "(<47.75>,)". Null on an error. */
            fun call(path: String, iface: String, method: String, parameters: String? = null): String? {
                val args = parameters?.let { gio.g_variant_parse(null, it, null, null, null) ?: return null }
                val reply = gio.g_dbus_connection_call_sync(bus, SERVICE, path, iface, method, args, null, 0, CALL_MS, null, null)
                args?.let(gio::g_variant_unref)
                if (reply == null) return null
                val text = gio.g_variant_print(reply, 0)
                return text.getString(0, "UTF-8").also {
                    gio.g_free(text)
                    gio.g_variant_unref(reply)
                }
            }

            val client = call("/org/freedesktop/GeoClue2/Manager", "$SERVICE.Manager", "GetClient")?.let(::objectPath) ?: return null
            call(client, PROPERTIES, "Set", "('$CLIENT', 'DesktopId', <'$DESKTOP_ID'>)") ?: return null
            call(client, PROPERTIES, "Set", "('$CLIENT', 'RequestedAccuracyLevel', <uint32 $EXACT>)")
            call(client, CLIENT, "Start") ?: return null
            try {
                val end = System.currentTimeMillis() + WAIT_MS
                while (System.currentTimeMillis() < end) {
                    val place = call(client, PROPERTIES, "Get", "('$CLIENT', 'Location')")?.let(::objectPath)
                    if (place != null && place != "/") {
                        fun read(name: String) = call(place, PROPERTIES, "Get", "('$SERVICE.Location', '$name')")?.let(::number)
                        return GeoPoint(read("Latitude") ?: return null, read("Longitude") ?: return null)
                    }
                    Thread.sleep(300)
                }
                return null
            } finally {
                call(client, CLIENT, "Stop")
            }
        } finally {
            gio.g_object_unref(bus)
        }
    }

    internal fun objectPath(reply: String): String? = Regex("'(/[^']*)'").find(reply)?.groupValues?.get(1)

    internal fun number(reply: String): Double? = reply.trim('(', ')', ',', '<', '>', ' ').toDoubleOrNull()
}
