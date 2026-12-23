package com.picochat.app.util

/** Folder where the app keeps its data (chats, models, settings). */
expect fun appDataDir(): String

/** Free space of the disk that holds [path], or null when the system does not tell. */
expect fun freeDiskBytes(path: String): Long?
