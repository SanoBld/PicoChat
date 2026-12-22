package com.picochat.app.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

// Tolerant access to JSON from the network: a missing or unexpected value is null, never an exception.

fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.doubleOrNull
fun JsonElement?.at(key: String): JsonElement? = obj()?.get(key)

/** 12.34 with [decimals] = 1 -> "12.3" (always a dot, whatever the language). */
fun fixed(v: Double, decimals: Int): String {
    var f = 1L
    repeat(decimals) { f *= 10 }
    val n = kotlin.math.round(kotlin.math.abs(v) * f).toLong()
    val sign = if (v < 0 && n != 0L) "-" else ""
    return if (decimals == 0) "$sign$n" else "$sign${n / f}.${(n % f).toString().padStart(decimals, '0')}"
}
