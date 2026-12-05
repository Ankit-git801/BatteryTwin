package com.ankit.batterytwin.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

data class TwinSettings(
    val monitoring: Boolean = true,
    /** Sampling interval in seconds while no mission is running. */
    val sampleSec: Int = 60,
    /** User-entered design capacity in mAh; 0 = auto-detect from the charge counter. */
    val capacityMah: Int = 0,
    /** Battery level the user never wants to drop below during a task. */
    val reservePct: Int = 5,
    /** Probability of success the optimizer aims for. */
    val targetProb: Float = 0.9f,
    val onboarded: Boolean = false,
)

class SettingsStore(private val context: Context) {
    private object K {
        val monitoring = booleanPreferencesKey("monitoring")
        val sampleSec = intPreferencesKey("sample_sec")
        val capacity = intPreferencesKey("capacity_mah")
        val reserve = intPreferencesKey("reserve_pct")
        val target = floatPreferencesKey("target_prob")
        val onboarded = booleanPreferencesKey("onboarded")
    }

    val settings: Flow<TwinSettings> = context.dataStore.data.map { p -> p.toSettings() }

    suspend fun current(): TwinSettings = settings.first()

    private fun Preferences.toSettings() = TwinSettings(
        monitoring = this[K.monitoring] ?: true,
        sampleSec = this[K.sampleSec] ?: 60,
        capacityMah = this[K.capacity] ?: 0,
        reservePct = this[K.reserve] ?: 5,
        targetProb = this[K.target] ?: 0.9f,
        onboarded = this[K.onboarded] ?: false,
    )

    suspend fun update(block: (TwinSettings) -> TwinSettings) {
        context.dataStore.edit { p ->
            val n = block(p.toSettings())
            p[K.monitoring] = n.monitoring
            p[K.sampleSec] = n.sampleSec
            p[K.capacity] = n.capacityMah
            p[K.reserve] = n.reservePct
            p[K.target] = n.targetProb
            p[K.onboarded] = n.onboarded
        }
    }

    /** Original device settings saved before a mission changed them, so they can be restored. */
    suspend fun saveOriginal(key: String, value: String) {
        context.dataStore.edit { it[stringPreferencesKey("orig_$key")] = value }
    }

    suspend fun popOriginals(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        context.dataStore.edit { p ->
            p.asMap().keys.filter { it.name.startsWith("orig_") }.forEach { k ->
                out[k.name.removePrefix("orig_")] = p[k].toString()
                p.remove(k)
            }
        }
        return out
    }

    suspend fun hasOriginal(key: String): Boolean =
        context.dataStore.data.first()[stringPreferencesKey("orig_$key")] != null

    suspend fun setLong(key: String, v: Long) { context.dataStore.edit { it[longPreferencesKey(key)] = v } }
    suspend fun getLong(key: String): Long? = context.dataStore.data.first()[longPreferencesKey(key)]
}
