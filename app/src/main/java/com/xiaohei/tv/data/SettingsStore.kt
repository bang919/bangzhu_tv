package com.xiaohei.tv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xiaohei.tv.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.LocalTime

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Serializable
data class SkipTimes(
    val introMs: Long = 0,
    val outroMs: Long = 0,
    val volumePercent: Int = 100,
)

data class AppSettings(
    val vpnProviderIds: Set<String> = emptySet(),
    val vpnEnabled: Boolean = false,
    val vpnConfigured: Boolean = false,
    val subscriptionName: String = DEFAULT_SUBSCRIPTION_NAME,
    val subscriptionUrl: String = DEFAULT_SUBSCRIPTION_URL,
    val vpnTimeWindow: VpnTimeWindow = VpnTimeWindow(),
    val autoConnect: Boolean = false,
    val providerId: String = "",
    val groupSelections: Map<String, String> = emptyMap(),
    val skipTimes: Map<String, SkipTimes> = emptyMap(),
)

const val DEFAULT_SUBSCRIPTION_NAME = "iKuuu_V2"
val DEFAULT_SUBSCRIPTION_URL: String = BuildConfig.DEFAULT_SUBSCRIPTION_URL

class SettingsStore(private val context: Context) {
    private val selectionSerializer = MapSerializer(String.serializer(), String.serializer())
    private val skipTimesSerializer = MapSerializer(String.serializer(), SkipTimes.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val VPN_SOURCES = androidx.datastore.preferences.core.stringSetPreferencesKey("vpn_sources")
        val VPN_ENABLED = booleanPreferencesKey("vpn_enabled")
        val NAME = stringPreferencesKey("subscription_name")
        val URL = stringPreferencesKey("subscription_url")
        val VPN_START_MINUTE = intPreferencesKey("vpn_start_minute")
        val VPN_END_MINUTE = intPreferencesKey("vpn_end_minute")
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val PROVIDER_ID = stringPreferencesKey("provider_id")
        val SELECTIONS = stringPreferencesKey("group_selections")
        val SKIP_TIMES = stringPreferencesKey("skip_times")
    }

    val data: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val defaultWindow = VpnTimeWindow()
        AppSettings(
            vpnProviderIds = prefs[Keys.VPN_SOURCES].orEmpty() - "modu",
            vpnEnabled = prefs[Keys.VPN_ENABLED] ?: false,
            vpnConfigured = Keys.VPN_ENABLED in prefs,
            subscriptionName = prefs[Keys.NAME] ?: DEFAULT_SUBSCRIPTION_NAME,
            subscriptionUrl = prefs[Keys.URL] ?: DEFAULT_SUBSCRIPTION_URL,
            vpnTimeWindow = VpnTimeWindow(
                start = prefs[Keys.VPN_START_MINUTE].toVpnTime() ?: defaultWindow.start,
                end = prefs[Keys.VPN_END_MINUTE].toVpnTime() ?: defaultWindow.end,
            ),
            autoConnect = prefs[Keys.AUTO_CONNECT] ?: false,
            providerId = prefs[Keys.PROVIDER_ID].orEmpty().takeUnless { it == "modu" }.orEmpty(),
            groupSelections = prefs[Keys.SELECTIONS]?.let { raw ->
                runCatching { json.decodeFromString(selectionSerializer, raw) }.getOrDefault(emptyMap())
            } ?: emptyMap(),
            skipTimes = prefs[Keys.SKIP_TIMES]?.let { raw ->
                runCatching { json.decodeFromString(skipTimesSerializer, raw) }.getOrDefault(emptyMap())
            } ?: emptyMap(),
        )
    }

    suspend fun toggleVpnSource(id: String) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.VPN_SOURCES].orEmpty()
            prefs[Keys.VPN_SOURCES] = if (id in current) current - id else current + id
        }
    }

    suspend fun setVpnEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.VPN_ENABLED] = enabled }
    }

    suspend fun setSubscription(name: String, url: String) {
        context.settingsDataStore.edit {
            it[Keys.NAME] = name.trim().ifBlank { DEFAULT_SUBSCRIPTION_NAME }
            it[Keys.URL] = url.trim()
        }
    }

    suspend fun setVpnTimeWindow(window: VpnTimeWindow) {
        require(window.start != window.end)
        context.settingsDataStore.edit {
            it[Keys.VPN_START_MINUTE] = window.start.toSecondOfDay() / 60
            it[Keys.VPN_END_MINUTE] = window.end.toSecondOfDay() / 60
        }
    }

    private fun Int?.toVpnTime(): LocalTime? =
        this?.takeIf { it in 0 until 24 * 60 }?.let { LocalTime.of(it / 60, it % 60) }

    suspend fun setAutoConnect(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CONNECT] = enabled }
    }

    suspend fun setProviderId(providerId: String) {
        context.settingsDataStore.edit { it[Keys.PROVIDER_ID] = providerId.trim() }
    }

    suspend fun saveSelection(group: String, proxy: String) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SELECTIONS]?.let { raw ->
                runCatching { json.decodeFromString(selectionSerializer, raw) }.getOrDefault(emptyMap())
            } ?: emptyMap()
            prefs[Keys.SELECTIONS] = json.encodeToString(selectionSerializer, current + (group to proxy))
        }
    }

    suspend fun saveSkipTimes(videoId: String, times: SkipTimes) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SKIP_TIMES]?.let { raw ->
                runCatching { json.decodeFromString(skipTimesSerializer, raw) }.getOrDefault(emptyMap())
            } ?: emptyMap()
            prefs[Keys.SKIP_TIMES] = json.encodeToString(skipTimesSerializer, current + (videoId to times))
        }
    }
}
