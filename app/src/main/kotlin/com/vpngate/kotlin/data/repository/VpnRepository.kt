package com.vpngate.kotlin.data.repository

import android.content.Context
import com.vpngate.kotlin.data.local.PreferencesRepository
import com.vpngate.kotlin.data.local.VpnUserSettings
import com.vpngate.kotlin.data.model.VpnGateCsvParser
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.data.remote.VpnGateApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

class VpnRepository(
    private val api: VpnGateApi,
    private val preferences: PreferencesRepository,
    private val context: Context
) {
    private var cachedServers: List<VpnServer> = emptyList()
    private var lastFetchedAtMs: Long = 0L

    val favoriteIds: Flow<Set<String>> = preferences.favoriteIds
    val recentIds: Flow<List<String>> = preferences.recentIds

    suspend fun recordRecent(serverId: String) = preferences.recordRecent(serverId)
    val settings: Flow<VpnUserSettings> = preferences.settings

    private val offlineCacheFile: File
        get() = File(context.filesDir, "vpngate_cache.csv")

    suspend fun loadServers(forceRefresh: Boolean = false): Result<List<VpnServer>> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedServers.isNotEmpty() && now - lastFetchedAtMs < CACHE_TTL_MS) {
            return Result.success(cachedServers)
        }

        val currentSettings = preferences.settings.first()
        val remoteResult = api.fetchServers(currentSettings.mirrorFeedUrl)
        if (remoteResult.isSuccess) {
            val feed = remoteResult.getOrThrow()
            cachedServers = feed.servers
            lastFetchedAtMs = now
            withContext(Dispatchers.IO) {
                runCatching {
                        // 原子寫入：先寫暫存檔再 rename，避免中途被殺留下截斷 CSV
                        val tmp = File(context.filesDir, "vpngate_cache.csv.tmp")
                        tmp.writeText(feed.rawCsv, Charsets.UTF_8)
                        if (!tmp.renameTo(offlineCacheFile)) {
                            offlineCacheFile.writeText(feed.rawCsv, Charsets.UTF_8)
                            tmp.delete()
                        }
                    }
            }
            return Result.success(feed.servers)
        }

        // 若網路受限或無法連線，自動讀取本機離線快取避免白畫面
        val diskFallback = withContext(Dispatchers.IO) {
            runCatching {
                if (offlineCacheFile.exists()) {
                    VpnGateCsvParser.parse(offlineCacheFile.readText(Charsets.UTF_8))
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
        }

        if (diskFallback.isNotEmpty()) {
            cachedServers = diskFallback
            // 記錄時間避免每次 refresh 都重打逾時的官方來源
            lastFetchedAtMs = now
            return Result.success(diskFallback)
        }

        return Result.failure(remoteResult.exceptionOrNull() ?: IllegalStateException("無法取得節點"))
    }

    suspend fun toggleFavorite(serverId: String) = preferences.toggleFavorite(serverId)

    suspend fun updateSettings(settings: VpnUserSettings) = preferences.updateSettings(settings)

    suspend fun exportSettingsJson(): String = preferences.exportSettingsJson()

    suspend fun importSettingsJson(raw: String): Result<Unit> = preferences.importSettingsJson(raw)

    companion object {
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
    }
}
