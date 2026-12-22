package com.picochat.app.data.store

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.Flow

/**
 * The settings, read and written the way LastStats' screens do it. It keeps nothing itself:
 * everything goes through [Prefs], so backups and sync see one single set of settings.
 */
class SettingsStore {
    fun <T> get(pref: Pref<T>): T = pref.value

    fun <T> put(pref: Pref<T>, value: T) = pref.set(value)

    fun <T> remove(pref: Pref<T>) = pref.resetToDefault()

    fun contains(pref: Pref<*>): Boolean = Prefs.contains(pref)

    fun <T> flow(pref: Pref<T>): Flow<T> = snapshotFlow { pref.value }
}

/** Compose state of one setting. */
@Composable
fun <T> SettingsStore.collectAsState(pref: Pref<T>): State<T> = remember(pref) {
    object : State<T> {
        override val value: T get() = pref.value
    }
}
