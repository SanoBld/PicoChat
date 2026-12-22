package com.picochat.app.util

/** IPv4 addresses of this device on its networks (Wi-Fi, cable), without loopback. */
expect fun localIpv4(): List<String>

/** Name of the system for the default device name: "Android", "iPhone", "Windows", "Mac" or "Linux". */
expect fun systemName(): String
