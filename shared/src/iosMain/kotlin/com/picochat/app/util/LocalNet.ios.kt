package com.picochat.app.util

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.UIKit.UIDevice
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.AF_INET
import platform.posix.sockaddr_in

@OptIn(ExperimentalForeignApi::class)
actual fun localIpv4(): List<String> = memScoped {
    val first = allocPointerTo<ifaddrs>()
    if (getifaddrs(first.ptr) != 0) return emptyList()
    val out = mutableListOf<String>()
    var next = first.value
    while (next != null) {
        val address = next.pointed.ifa_addr
        if (address != null && address.pointed.sa_family.toInt() == AF_INET) {
            // The four bytes are in network order: the first one is the lowest on these processors.
            val raw = address.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr
            val ip = (0..3).joinToString(".") { ((raw shr (it * 8)) and 0xFFu).toString() }
            if (!ip.startsWith("127.") && !ip.startsWith("169.254.")) out += ip
        }
        next = next.pointed.ifa_next
    }
    freeifaddrs(first.value)
    out
}

actual fun systemName(): String = UIDevice.currentDevice.model
