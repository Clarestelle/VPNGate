package com.vpngate.kotlin.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vpngate.kotlin.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(name = "vpngate_prefs")

data class VpnUserSettings(
    val primaryDns: String = BuildConfig.DEFAULT_PRIMARY_DNS,
    val secondaryDns: String = BuildConfig.DEFAULT_SECONDARY_DNS,
    val preferredProtocol: String = BuildConfig.PREFERRED_PROTOCOL,
    val autoReconnect: Boolean = BuildConfig.DEFAULT_AUTO_RECONNECT,
    val blockIpv6Leak: Boolean = BuildConfig.DEFAULT_BLOCK_IPV6_LEAK,
    val mirrorFeedUrl: String = BuildConfig.DEFAULT_MIRROR_FEED_URL,
    val splitTunnelMode: String = BuildConfig.DEFAULT_SPLIT_TUNNEL_MODE,
    val preferTls443: Boolean = BuildConfig.DEFAULT_PREFER_TLS_443,
    val mtuSize: Int = BuildConfig.DEFAULT_MTU,
    val appSplitMode: String = BuildConfig.DEFAULT_APP_SPLIT_MODE,
    val appSplitPackages: Set<String> = parseDefaultPackages(BuildConfig.DEFAULT_APP_SPLIT_PACKAGES)
) {
    companion object {
        internal fun parseDefaultPackages(raw: String): Set<String> =
            raw.split(',')
                .map { it.trim() }
                .filter { it.matches(PACKAGE_REGEX) }
                .toSet()

        private val PACKAGE_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+\$")
    }
}

class PreferencesRepository(private val context: Context) {

    val favoriteIds: Flow<Set<String>> = context.vpnDataStore.data.map { prefs ->
        prefs[KEY_FAVORITES] ?: emptySet()
    }

    val settings: Flow<VpnUserSettings> = context.vpnDataStore.data.map { prefs ->
        val defaultPackages = VpnUserSettings.parseDefaultPackages(BuildConfig.DEFAULT_APP_SPLIT_PACKAGES)
        VpnUserSettings(
            primaryDns = prefs[KEY_PRIMARY_DNS] ?: BuildConfig.DEFAULT_PRIMARY_DNS,
            secondaryDns = prefs[KEY_SECONDARY_DNS] ?: BuildConfig.DEFAULT_SECONDARY_DNS,
            preferredProtocol = prefs[KEY_PROTOCOL] ?: BuildConfig.PREFERRED_PROTOCOL,
            autoReconnect = prefs[KEY_AUTO_RECONNECT] ?: BuildConfig.DEFAULT_AUTO_RECONNECT,
            blockIpv6Leak = prefs[KEY_BLOCK_IPV6] ?: BuildConfig.DEFAULT_BLOCK_IPV6_LEAK,
            mirrorFeedUrl = prefs[KEY_MIRROR_URL] ?: BuildConfig.DEFAULT_MIRROR_FEED_URL,
            splitTunnelMode = prefs[KEY_SPLIT_MODE] ?: BuildConfig.DEFAULT_SPLIT_TUNNEL_MODE,
            preferTls443 = prefs[KEY_PREFER_TLS_443] ?: BuildConfig.DEFAULT_PREFER_TLS_443,
            mtuSize = prefs[KEY_MTU_SIZE] ?: BuildConfig.DEFAULT_MTU,
            appSplitMode = prefs[KEY_APP_SPLIT_MODE] ?: BuildConfig.DEFAULT_APP_SPLIT_MODE,
            appSplitPackages = prefs[KEY_APP_SPLIT_PACKAGES] ?: defaultPackages
        )
    }

    suspend fun toggleFavorite(serverId: String) {
        context.vpnDataStore.edit { prefs ->
            val current = prefs[KEY_FAVORITES] ?: emptySet()
            prefs[KEY_FAVORITES] = if (serverId in current) current - serverId else current + serverId
        }
    }

    suspend fun updateSettings(updated: VpnUserSettings) {
        context.vpnDataStore.edit { prefs ->
            prefs[KEY_PRIMARY_DNS] = updated.primaryDns.trim().ifEmpty { BuildConfig.DEFAULT_PRIMARY_DNS }
            prefs[KEY_SECONDARY_DNS] = updated.secondaryDns.trim().ifEmpty { BuildConfig.DEFAULT_SECONDARY_DNS }
            prefs[KEY_PROTOCOL] = updated.preferredProtocol
            prefs[KEY_AUTO_RECONNECT] = updated.autoReconnect
            prefs[KEY_BLOCK_IPV6] = updated.blockIpv6Leak
            prefs[KEY_MIRROR_URL] = updated.mirrorFeedUrl.trim()
            prefs[KEY_SPLIT_MODE] = updated.splitTunnelMode
            prefs[KEY_PREFER_TLS_443] = updated.preferTls443
            prefs[KEY_MTU_SIZE] = updated.mtuSize.coerceIn(1280, 1450)
            prefs[KEY_APP_SPLIT_MODE] = when (updated.appSplitMode) {
                "off", "bypass", "include" -> updated.appSplitMode
                else -> "bypass"
            }
            prefs[KEY_APP_SPLIT_PACKAGES] = updated.appSplitPackages
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }
    }

    companion object {
        private val KEY_FAVORITES = stringSetPreferencesKey("favorite_server_ids")
        private val KEY_PRIMARY_DNS = stringPreferencesKey("primary_dns")
        private val KEY_SECONDARY_DNS = stringPreferencesKey("secondary_dns")
        private val KEY_PROTOCOL = stringPreferencesKey("preferred_protocol")
        private val KEY_AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        private val KEY_BLOCK_IPV6 = booleanPreferencesKey("block_ipv6_leak")
        private val KEY_MIRROR_URL = stringPreferencesKey("mirror_feed_url")
        private val KEY_SPLIT_MODE = stringPreferencesKey("split_tunnel_mode")
        private val KEY_PREFER_TLS_443 = booleanPreferencesKey("prefer_tls_443")
        private val KEY_MTU_SIZE = intPreferencesKey("mtu_size")
        private val KEY_APP_SPLIT_MODE = stringPreferencesKey("app_split_mode")
        private val KEY_APP_SPLIT_PACKAGES = stringSetPreferencesKey("app_split_packages")
    }
}
