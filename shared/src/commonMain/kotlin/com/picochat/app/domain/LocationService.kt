package com.picochat.app.domain

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.platform.Geo
import com.picochat.app.util.Http
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class LocationState(
    /** "Mulhouse, France", null when unknown. */
    val label: String? = null,
    val city: String? = null,
    /** Street address of the device, only with the real position. */
    val address: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val busy: Boolean = false,
)

/**
 * Where the person is: the city typed in the settings, else the position of the device turned into a city
 * with OpenStreetMap, else the approximate city of the IP address.
 */
object LocationService {
    private val _state = MutableStateFlow(LocationState())
    val state: StateFlow<LocationState> = _state

    val label: String? get() = _state.value.label
    val city: String? get() = _state.value.city

    suspend fun refresh(): LocationState {
        val before = _state.value
        val manual = Prefs.cityManual.value.trim()
        if (manual.isNotEmpty()) {
            _state.value = LocationState(label = manual, city = manual)
            return _state.value
        }
        if (!_state.compareAndSet(before.copy(busy = false), before.copy(busy = true))) return _state.value
        var found: LocationState? = null
        try {
            found = quietly { fromDevice() } ?: quietly { fromIp() }
        } finally {
            _state.value = found ?: before.copy(busy = false)
        }
        return _state.value
    }

    fun clear() {
        _state.value = LocationState()
    }

    private suspend fun quietly(block: suspend () -> LocationState?): LocationState? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private suspend fun fromDevice(): LocationState? {
        val p = Geo.current() ?: return null
        val body = Http.api.get("https://nominatim.openstreetmap.org/reverse") {
            parameter("format", "jsonv2")
            parameter("zoom", 18)
            parameter("lat", p.lat)
            parameter("lon", p.lon)
            parameter("accept-language", Strings.lang)
        }.bodyAsText()
        val found = parseReverse(AppJson.parseToJsonElement(body).jsonObject) ?: return null
        return found.copy(lat = p.lat, lon = p.lon)
    }

    private suspend fun fromIp(): LocationState? =
        parseIp(AppJson.parseToJsonElement(Http.api.get("https://ipwho.is/").bodyAsText()).jsonObject)

    internal fun parseReverse(j: JsonObject): LocationState? {
        val a = j["address"]?.jsonObject ?: return null
        val city = listOf("city", "town", "village", "municipality", "county").firstNotNullOfOrNull { a.text(it) } ?: return null
        return LocationState(label = listOfNotNull(city, a.text("country")).joinToString(", "), city = city, address = j.text("display_name"))
    }

    internal fun parseIp(j: JsonObject): LocationState? {
        if (j["success"]?.jsonPrimitive?.booleanOrNull != true) return null
        val city = j.text("city")
        val parts = listOfNotNull(city, j.text("country"))
        return LocationState(
            label = parts.joinToString(", ").ifEmpty { null },
            city = city,
            lat = j["latitude"]?.jsonPrimitive?.doubleOrNull,
            lon = j["longitude"]?.jsonPrimitive?.doubleOrNull,
        )
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
}
