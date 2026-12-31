package com.picochat.app.domain

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.platform.Geo
import com.picochat.app.platform.GeoAddress
import com.picochat.app.platform.GeoPoint
import com.picochat.app.util.Http
import kotlin.math.roundToInt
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
    /** The city of the internet connection, not the position of the device: it can be far off. */
    val approximate: Boolean = false,
)

/**
 * Where the person is: the city typed in the settings, else the position given by the device, turned into a city
 * by the system or by OpenStreetMap, else the approximate city of the IP address.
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
        val named = quietly { Geo.address(p, Strings.lang)?.let(::named) } ?: quietly { reverse(p) }
        return atDevice(p, named)
    }

    /** The position of the device stays, even when no service can name it: the city of the IP would be worse. */
    internal fun atDevice(p: GeoPoint, named: LocationState?): LocationState =
        (named ?: LocationState(label = "${rounded(p.lat)}, ${rounded(p.lon)}")).copy(lat = p.lat, lon = p.lon)

    private fun rounded(v: Double) = (v * 1000).roundToInt() / 1000.0

    private fun named(a: GeoAddress) =
        LocationState(label = listOfNotNull(a.city, a.country).joinToString(", "), city = a.city, address = a.address)

    private suspend fun reverse(p: GeoPoint): LocationState? {
        val body = Http.api.get("https://nominatim.openstreetmap.org/reverse") {
            parameter("format", "jsonv2")
            parameter("zoom", 18)
            parameter("lat", p.lat)
            parameter("lon", p.lon)
            parameter("accept-language", Strings.lang)
        }.bodyAsText()
        return parseReverse(AppJson.parseToJsonElement(body).jsonObject)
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
            approximate = true,
        )
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
}
