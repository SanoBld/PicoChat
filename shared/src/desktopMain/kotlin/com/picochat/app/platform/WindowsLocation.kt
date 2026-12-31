package com.picochat.app.platform

import java.util.Base64
import java.util.concurrent.TimeUnit

/** The location service of Windows, asked through the PowerShell and the .NET that every Windows has. */
internal object WindowsLocation {
    internal val script = """
        ${'$'}ProgressPreference = 'SilentlyContinue'
        Add-Type -AssemblyName System.Device
        ${'$'}w = New-Object System.Device.Location.GeoCoordinateWatcher([System.Device.Location.GeoPositionAccuracy]::High)
        ${'$'}null = ${'$'}w.TryStart(${'$'}false, [TimeSpan]::FromSeconds(3))
        for (${'$'}i = 0; ${'$'}i -lt 40; ${'$'}i++) {
            if (-not ${'$'}w.Position.Location.IsUnknown -or ${'$'}w.Permission -eq 'Denied') { break }
            Start-Sleep -Milliseconds 250
        }
        ${'$'}p = ${'$'}w.Position.Location
        if (-not ${'$'}p.IsUnknown) {
            [string]::Format([Globalization.CultureInfo]::InvariantCulture, '{0} {1}', ${'$'}p.Latitude, ${'$'}p.Longitude)
        }
        ${'$'}w.Stop()
    """.trimIndent()

    fun current(): GeoPoint? {
        // Encoded: no quoting to get wrong on the command line
        val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
        val process = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        process.outputStream.close()
        if (!process.waitFor(25, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        return parsePoint(process.inputStream.bufferedReader().readText())
    }

    /** "47.75 7.34", as printed by the script. */
    internal fun parsePoint(text: String): GeoPoint? {
        val (lat, lon) = text.trim().split(' ').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: return null
        return GeoPoint(lat, lon).takeIf { lat in -90.0..90.0 && lon in -180.0..180.0 }
    }
}
