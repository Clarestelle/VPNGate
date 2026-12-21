package com.vpngate.kotlin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vpngate.kotlin.data.local.VpnUserSettings
import com.vpngate.kotlin.data.model.SortOption
import com.vpngate.kotlin.data.model.TransportFilter
import com.vpngate.kotlin.data.model.VpnConnectionState
import android.content.Context
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.data.repository.VpnRepository
import com.vpngate.kotlin.vpn.TunnelController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.InetSocketAddress
import java.net.Socket

data class VpnUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val allServers: List<VpnServer> = emptyList(),
    val filteredServers: List<VpnServer> = emptyList(),
    val countries: List<String> = emptyList(),
    val searchQuery: String = "",
    val selectedCountry: String = "ALL",
    val sortOption: SortOption = SortOption.STABILITY,
    val transportFilter: TransportFilter = TransportFilter.ALL,
    val favoritesOnly: Boolean = false,
    val recentOnly: Boolean = false,
    val recentIds: List<String> = emptyList(),
    val stableOnly: Boolean = false,
    val favoriteIds: Set<String> = emptySet(),
    val selectedServer: VpnServer? = null,
    val settings: VpnUserSettings = VpnUserSettings(),
    val connectionState: VpnConnectionState = VpnConnectionState.Disconnected,
    // 本地探測結果：serverId -> 連通延遲 ms；-1 表示從本地網路連不上
    val probeResults: Map<String, Long> = emptyMap(),
    val isProbing: Boolean = false,
    val exitIp: String? = null,
    val isCheckingExitIp: Boolean = false
)

class VpnViewModel(
    private val repository: VpnRepository
) : ViewModel() {

    private val isLoading = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val allServers = MutableStateFlow<List<VpnServer>>(emptyList())
    private val searchQuery = MutableStateFlow("")
    private val selectedCountry = MutableStateFlow("ALL")
    private val sortOption = MutableStateFlow(SortOption.STABILITY)
    private val transportFilter = MutableStateFlow(TransportFilter.ALL)
    private val favoritesOnly = MutableStateFlow(false)
    private val stableOnly = MutableStateFlow(false)
    private val recentOnly = MutableStateFlow(false)
    private val selectedServer = MutableStateFlow<VpnServer?>(null)
    private val probeResults = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val isProbing = MutableStateFlow(false)
    private val exitIp = MutableStateFlow<String?>(null)
    private val isCheckingExitIp = MutableStateFlow(false)

    private val filterState = combine(
        combine(searchQuery, selectedCountry, sortOption) { q, c, s -> Triple(q, c, s) },
        combine(favoritesOnly, transportFilter, stableOnly) { f, t, st -> Triple(f, t, st) },
        recentOnly
    ) { (query, country, sort), (favOnly, transport, stable), recent ->
        FilterParams(query, country, sort, favOnly, transport, stable, recent)
    }

    val uiState: StateFlow<VpnUiState> = combine(
        isLoading,
        errorMessage,
        allServers,
        filterState,
        repository.favoriteIds,
        repository.settings,
        TunnelController.state,
        selectedServer,
        probeResults,
        isProbing,
        repository.recentIds,
        exitIp,
        isCheckingExitIp
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val loading = values[0] as Boolean
        val error = values[1] as String?
        @Suppress("UNCHECKED_CAST")
        val servers = values[2] as List<VpnServer>
        val filters = values[3] as FilterParams
        @Suppress("UNCHECKED_CAST")
        val favorites = values[4] as Set<String>
        val settings = values[5] as VpnUserSettings
        val conn = values[6] as VpnConnectionState
        val selected = values[7] as VpnServer?
        @Suppress("UNCHECKED_CAST")
        val probes = values[8] as Map<String, Long>
        val probing = values[9] as Boolean
        @Suppress("UNCHECKED_CAST")
        val recents = values[10] as List<String>
        val exitIpValue = values[11] as String?
        val checkingExitIp = values[12] as Boolean

        val countries = servers.map { it.countryShort }.distinct().sorted()
        val query = filters.query.trim().lowercase()

        val filtered = servers.asSequence()
            .filter { !filters.favOnly || it.id in favorites }
            .filter { !filters.recentOnly || it.id in recents }
            .filter { !filters.stableOnly || it.isStableHomeLineCandidate }
            .filter { filters.transport.matches(it.summary.proto) }
            .filter { filters.country == "ALL" || it.countryShort == filters.country }
            .filter {
                query.isEmpty() ||
                    it.countryLong.lowercase().contains(query) ||
                    it.countryShort.lowercase().contains(query) ||
                    it.ip.contains(query) ||
                    it.hostName.lowercase().contains(query)
            }
            .let { seq ->
                when (filters.sort) {
                    SortOption.STABILITY -> seq.sortedWith(
                        compareByDescending<VpnServer> { it.stabilityScore }
                            .thenByDescending { it.uptimeMs }
                            .thenBy { it.numVpnSessions }
                    )
                    SortOption.SCORE -> seq.sortedByDescending { it.score }
                    SortOption.SPEED -> seq.sortedByDescending { it.speedBps }
                    SortOption.PING -> seq.sortedBy { it.pingMs ?: Int.MAX_VALUE }
                    SortOption.SESSIONS -> seq.sortedBy { it.numVpnSessions }
                }
            }
            .toList()

        VpnUiState(
            isLoading = loading,
            errorMessage = error,
            allServers = servers,
            filteredServers = filtered,
            countries = countries,
            searchQuery = filters.query,
            selectedCountry = filters.country,
            sortOption = filters.sort,
            transportFilter = filters.transport,
            favoritesOnly = filters.favOnly,
            recentOnly = filters.recentOnly,
            recentIds = recents,
            stableOnly = filters.stableOnly,
            favoriteIds = favorites,
            selectedServer = selected,
            settings = settings,
            connectionState = conn,
            probeResults = probes,
            isProbing = probing,
            exitIp = exitIpValue,
            isCheckingExitIp = checkingExitIp
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VpnUiState(isLoading = true)
    )

    init {
        refresh(force = false)
        viewModelScope.launch {
            TunnelController.state.collect { state ->
                if (state is VpnConnectionState.Connected) {
                    repository.recordRecent(state.server.id)
                }
            }
        }
    }

    fun refresh(force: Boolean = true) {
        probeResults.value = emptyMap()
        viewModelScope.launch {
            isLoading.value = true
            errorMessage.value = null
            repository.loadServers(forceRefresh = force)
                .onSuccess { list -> allServers.value = list }
                .onFailure { errorMessage.value = "無法連線取得節點清單（官方與鏡像來源皆逾時或失敗）。請檢查網路後重試，或在設定中填入自訂鏡像網址。" }
            isLoading.value = false
        }
    }

    fun onSearchChange(value: String) { searchQuery.value = value }
    fun onCountryChange(code: String) { selectedCountry.value = code }
    fun onSortChange(option: SortOption) { sortOption.value = option }
    fun onTransportChange(filter: TransportFilter) { transportFilter.value = filter }
    fun onFavoritesOnlyToggle() { favoritesOnly.value = !favoritesOnly.value }
    fun onRecentOnlyToggle() { recentOnly.value = !recentOnly.value }

    /** 查詢目前出口 IP，確認流量真的走 VPN（家庭線路出口）。 */
    fun checkExitIp() {
        if (isCheckingExitIp.value) return
        viewModelScope.launch {
            isCheckingExitIp.value = true
            exitIp.value = null
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val client = okhttp3.OkHttpClient.Builder()
                        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                        .build()
                    val request = okhttp3.Request.Builder()
                        .url("https://api.ipify.org")
                        .build()
                    client.newCall(request).execute().use { response ->
                        response.body?.string()?.trim()
                    }
                }.getOrNull()
            }
            exitIp.value = result?.takeIf { it.isNotBlank() } ?: "查詢失敗"
            isCheckingExitIp.value = false
        }
    }
    fun onStableOnlyToggle() { stableOnly.value = !stableOnly.value }
    fun onSelectServer(server: VpnServer?) { selectedServer.value = server }

    /** 連線指定節點；失敗時自動切換下一個（同國家優先，依穩定度排序，減少頻繁斷線）。 */
    /**
     * 從本地網路實際探測節點連通性：對節點 IP 的 OpenVPN port 做 TCP 連線
     * （UDP 節點改探 443，僅作連通參考）。穩定度再高，本地連不上也沒用。
     */
    fun probeLocalReachability(targets: List<VpnServer>) {
        if (isProbing.value) return
        val batch = targets.take(40)
        if (batch.isEmpty()) return
        viewModelScope.launch {
            isProbing.value = true
            try {
            // 低併發探測，避免觸發路由器防護/擠斷同網路其他設備的 VPN
            val semaphore = Semaphore(4)
            val results = batch.map { server ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    semaphore.withPermit {
                        val port = if (server.summary.proto.startsWith("TCP")) {
                            server.summary.remotePort ?: 443
                        } else {
                            443
                        }
                        val started = System.currentTimeMillis()
                        val ok = runCatching {
                            Socket().use { socket ->
                                socket.connect(InetSocketAddress(server.ip, port), 3_000)
                            }
                        }.isSuccess
                        server.id to if (ok) System.currentTimeMillis() - started else -1L
                    }
                }
            }.awaitAll().toMap()
            probeResults.value = probeResults.value + results
            } finally {
                isProbing.value = false
            }
        }
    }

    fun connect(context: Context, server: VpnServer, protocol: VpnProtocol) {
        // 自動切換不只換節點，也換傳輸方式：同傳輸與另一傳輸交錯嘗試
        // （TCP 連上沒速度/斷線時，下一輪就試 UDP，反之亦然）。
        val pool = allServers.value.filter { it.id != server.id }
        val probes = probeResults.value
        fun reachableFirst(list: List<VpnServer>) = list.sortedWith(
            compareByDescending<VpnServer> { (probes[it.id] ?: 0L) > 0L }
                .thenByDescending { it.stabilityScore }
        )
        val sameTransport = reachableFirst(pool.filter {
            it.summary.proto.startsWith(server.summary.proto.take(3))
        })
        val otherTransport = reachableFirst(pool.filter {
            !it.summary.proto.startsWith(server.summary.proto.take(3))
        })
        val candidates = buildList {
            val a = sameTransport.iterator()
            val b = otherTransport.iterator()
            // 先試 2 個同傳輸，再交錯另一傳輸
            repeat(2) { if (a.hasNext()) add(a.next()) }
            while (a.hasNext() || b.hasNext()) {
                if (b.hasNext()) add(b.next())
                if (a.hasNext()) add(a.next())
            }
        }
        TunnelController.requestConnectWithFailover(context, server, protocol, candidates)
    }

    fun toggleFavorite(serverId: String) {
        viewModelScope.launch { repository.toggleFavorite(serverId) }
    }

    fun updateSettings(settings: VpnUserSettings) {
        viewModelScope.launch { repository.updateSettings(settings) }
    }

    suspend fun exportSettingsJson(): String = repository.exportSettingsJson()

    suspend fun importSettingsJson(raw: String): Result<Unit> = repository.importSettingsJson(raw)

    private data class FilterParams(
        val query: String,
        val country: String,
        val sort: SortOption,
        val favOnly: Boolean,
        val transport: TransportFilter,
        val stableOnly: Boolean,
        val recentOnly: Boolean
    )

    class Factory(private val repository: VpnRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VpnViewModel(repository) as T
        }
    }
}
