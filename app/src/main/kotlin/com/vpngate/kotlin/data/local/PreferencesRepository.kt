package com.vpngate.kotlin.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vpngate.kotlin.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

// 設定與收藏的唯一保存位置（filesDir/datastore/vpngate_prefs.preferences_pb），
// 由 Auto Backup 規則納入備份，換機 / 重裝後可還原。
// corruptionHandler：檔案損壞（例如還原了不完整的備份）時以空設定取代，
// 回到預設值繼續運作，而不是每次讀取都丟 CorruptionException 讓 App 崩潰。
private val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vpngate_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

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

private val IPV4_REGEX = Regex(
    """^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$"""
)

class PreferencesRepository(private val context: Context) {

    val favoriteIds: Flow<Set<String>> = context.vpnDataStore.data.map { prefs ->
        prefs[KEY_FAVORITES] ?: emptySet()
    }

    /** 最近成功連線的節點 id（新到舊，最多 10 個），逗號分隔保存順序。 */
    val recentIds: Flow<List<String>> = context.vpnDataStore.data.map { prefs ->
        prefs[KEY_RECENT]?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
    }

    suspend fun recordRecent(serverId: String) {
        context.vpnDataStore.edit { prefs ->
            val current = prefs[KEY_RECENT]?.split(",")?.filter { it.isNotBlank() }
                ?: emptyList()
            prefs[KEY_RECENT] = (listOf(serverId) + current.filter { it != serverId })
                .take(10).joinToString(",")
        }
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
        val sanitized = sanitize(updated)
        context.vpnDataStore.edit { prefs ->
            prefs[KEY_PRIMARY_DNS] = sanitized.primaryDns
            prefs[KEY_SECONDARY_DNS] = sanitized.secondaryDns
            prefs[KEY_PROTOCOL] = sanitized.preferredProtocol
            prefs[KEY_AUTO_RECONNECT] = sanitized.autoReconnect
            prefs[KEY_BLOCK_IPV6] = sanitized.blockIpv6Leak
            prefs[KEY_MIRROR_URL] = sanitized.mirrorFeedUrl
            prefs[KEY_SPLIT_MODE] = sanitized.splitTunnelMode
            prefs[KEY_PREFER_TLS_443] = sanitized.preferTls443
            prefs[KEY_MTU_SIZE] = sanitized.mtuSize
            prefs[KEY_APP_SPLIT_MODE] = sanitized.appSplitMode
            prefs[KEY_APP_SPLIT_PACKAGES] = sanitized.appSplitPackages
        }
    }

    /**
     * 匯出目前設定與收藏節點為 JSON 字串，供使用者自行保存 / 換機還原。
     * 不包含任何連線設定檔、憑證或金鑰。
     */
    suspend fun exportSettingsJson(): String {
        val current = settings.first()
        val favorites = favoriteIds.first()
        val settingsJson = JSONObject()
            .put("primaryDns", current.primaryDns)
            .put("secondaryDns", current.secondaryDns)
            .put("preferredProtocol", current.preferredProtocol)
            .put("autoReconnect", current.autoReconnect)
            .put("blockIpv6Leak", current.blockIpv6Leak)
            .put("mirrorFeedUrl", current.mirrorFeedUrl)
            .put("splitTunnelMode", current.splitTunnelMode)
            .put("preferTls443", current.preferTls443)
            .put("mtuSize", current.mtuSize)
            .put("appSplitMode", current.appSplitMode)
            .put("appSplitPackages", JSONArray(current.appSplitPackages.sorted()))
        return JSONObject()
            .put("version", SETTINGS_JSON_VERSION)
            .put("settings", settingsJson)
            .put("favoriteIds", JSONArray(favorites.sorted()))
            .toString(2)
    }

    /**
     * 匯入 [exportSettingsJson] 產生的 JSON，覆蓋目前設定與收藏。
     * 所有欄位都經過與 [updateSettings] 相同的清理 / 驗證規則；
     * 格式不符或版本過新時回傳 failure，且不更動現有資料。
     */
    suspend fun importSettingsJson(raw: String): Result<Unit> = runCatching {
        val root = JSONObject(raw)
        val version = root.optInt("version", -1)
        require(version in 1..SETTINGS_JSON_VERSION) {
            if (version > SETTINGS_JSON_VERSION) "設定檔版本過新，請先更新 App"
            else "不是有效的 VPNGate 設定檔"
        }
        val json = root.optJSONObject("settings")
            ?: throw IllegalArgumentException("設定檔缺少 settings 欄位")
        val defaults = VpnUserSettings()
        val imported = VpnUserSettings(
            primaryDns = json.optString("primaryDns", defaults.primaryDns),
            secondaryDns = json.optString("secondaryDns", defaults.secondaryDns),
            preferredProtocol = json.optString("preferredProtocol", defaults.preferredProtocol)
                .takeIf { it in VALID_PROTOCOLS } ?: defaults.preferredProtocol,
            autoReconnect = json.optBoolean("autoReconnect", defaults.autoReconnect),
            blockIpv6Leak = json.optBoolean("blockIpv6Leak", defaults.blockIpv6Leak),
            mirrorFeedUrl = json.optString("mirrorFeedUrl", defaults.mirrorFeedUrl),
            splitTunnelMode = json.optString("splitTunnelMode", defaults.splitTunnelMode)
                .takeIf { it in VALID_SPLIT_MODES } ?: defaults.splitTunnelMode,
            preferTls443 = json.optBoolean("preferTls443", defaults.preferTls443),
            mtuSize = json.optInt("mtuSize", defaults.mtuSize),
            appSplitMode = json.optString("appSplitMode", defaults.appSplitMode),
            appSplitPackages = json.optJSONArray("appSplitPackages").toStringSet()
        )
        val favorites = root.optJSONArray("favoriteIds").toStringSet()
            .take(MAX_FAVORITES)
            .toSet()

        // 單一交易寫入設定+收藏，避免中途失敗只換一半
        val sanitized = sanitize(imported)
        context.vpnDataStore.edit { prefs ->
            prefs[KEY_PRIMARY_DNS] = sanitized.primaryDns
            prefs[KEY_SECONDARY_DNS] = sanitized.secondaryDns
            prefs[KEY_PROTOCOL] = sanitized.preferredProtocol
            prefs[KEY_AUTO_RECONNECT] = sanitized.autoReconnect
            prefs[KEY_BLOCK_IPV6] = sanitized.blockIpv6Leak
            prefs[KEY_MIRROR_URL] = sanitized.mirrorFeedUrl
            prefs[KEY_SPLIT_MODE] = sanitized.splitTunnelMode
            prefs[KEY_PREFER_TLS_443] = sanitized.preferTls443
            prefs[KEY_MTU_SIZE] = sanitized.mtuSize
            prefs[KEY_APP_SPLIT_MODE] = sanitized.appSplitMode
            prefs[KEY_APP_SPLIT_PACKAGES] = sanitized.appSplitPackages
            prefs[KEY_FAVORITES] = favorites
        }
    }

    /** 與 UI 儲存共用的清理規則：去空白、空值回預設、MTU 夾範圍、模式白名單。 */
    private fun sanitize(updated: VpnUserSettings): VpnUserSettings = updated.copy(
        // DNS 會被拼進 OpenVPN 設定檔，必須是合法 IP，防設定注入
        primaryDns = updated.primaryDns.trim()
            .takeIf { IPV4_REGEX.matches(it) } ?: BuildConfig.DEFAULT_PRIMARY_DNS,
        secondaryDns = updated.secondaryDns.trim()
            .takeIf { IPV4_REGEX.matches(it) } ?: BuildConfig.DEFAULT_SECONDARY_DNS,
        mirrorFeedUrl = updated.mirrorFeedUrl.trim(),
        mtuSize = updated.mtuSize.coerceIn(1280, 1450),
        appSplitMode = when (updated.appSplitMode) {
            "off", "bypass", "include" -> updated.appSplitMode
            else -> "bypass"
        },
        appSplitPackages = updated.appSplitPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    )

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        return (0 until length())
            .mapNotNull { optString(it).trim().ifEmpty { null } }
            .toSet()
    }

    companion object {
        private const val SETTINGS_JSON_VERSION = 1
        private const val MAX_FAVORITES = 1000
        private val VALID_PROTOCOLS = setOf(
            "auto", "openvpn_udp", "openvpn_tcp", "l2tp_ipsec", "sstp", "softether"
        )
        private val VALID_SPLIT_MODES = setOf("bypass_cn", "lan_bypass", "global")

        private val KEY_FAVORITES = stringSetPreferencesKey("favorite_server_ids")
        private val KEY_RECENT = stringPreferencesKey("recent_server_ids")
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
