package com.picochat.app.util

import java.net.Inet4Address
import java.net.NetworkInterface

actual fun localIpv4(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.asSequence() }
        .filterIsInstance<Inet4Address>()
        .filterNot { it.isLoopbackAddress || it.isLinkLocalAddress }
        .mapNotNull { it.hostAddress }
        .toList()
}.getOrDefault(emptyList())

actual fun systemName(): String {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    return when {
        platformName == "android" -> "Android"
        "win" in os -> "Windows"
        "mac" in os -> "Mac"
        else -> "Linux"
    }
}
