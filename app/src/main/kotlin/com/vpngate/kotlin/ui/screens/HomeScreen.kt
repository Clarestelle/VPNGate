package com.vpngate.kotlin.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.kotlin.data.model.SortOption
import com.vpngate.kotlin.data.model.TransportFilter
import com.vpngate.kotlin.data.model.VpnConnectionState
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.ui.viewmodel.VpnUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: VpnUiState,
    onSearchChange: (String) -> Unit,
    onCountryChange: (String) -> Unit,
    onSortChange: (SortOption) -> Unit,
    onTransportChange: (TransportFilter) -> Unit,
    onProbeClick: () -> Unit,
    onFavoritesOnlyToggle: () -> Unit,
    onStableOnlyToggle: () -> Unit,
    onRecentOnlyToggle: () -> Unit = {},
    onCheckExitIp: () -> Unit = {},
    onToggleFavorite: (String) -> Unit,
    onRefresh: () -> Unit,
    onServerClick: (VpnServer) -> Unit,
    onDisconnectClick: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("VPNGate 節點", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "重新整理")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "設定")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ConnectionBanner(
                state = state.connectionState,
                onDisconnect = onDisconnectClick,
                exitIp = state.exitIp,
                isCheckingExitIp = state.isCheckingExitIp,
                onCheckExitIp = onCheckExitIp
            )

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("搜尋國家、IP 或主機名稱") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = state.favoritesOnly,
                        onClick = onFavoritesOnlyToggle,
                        label = { Text("收藏") }
                    )
                }
                item {
                    FilterChip(
                        selected = state.recentOnly,
                        onClick = onRecentOnlyToggle,
                        label = { Text("最近使用 🕘") }
                    )
                }
                item {
                    FilterChip(
                        selected = state.stableOnly,
                        onClick = onStableOnlyToggle,
                        label = { Text("只看穩定 🏠") }
                    )
                }
                item {
                    FilterChip(
                        selected = state.selectedCountry == "ALL",
                        onClick = { onCountryChange("ALL") },
                        label = { Text("全部 (${state.allServers.size})") }
                    )
                }
                items(state.countries) { code ->
                    FilterChip(
                        selected = state.selectedCountry == code,
                        onClick = { onCountryChange(code) },
                        label = { Text(code) }
                    )
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = state.isProbing,
                        onClick = onProbeClick,
                        label = { Text(if (state.isProbing) "探測中…" else "探測本地連通 📡") }
                    )
                }
                items(TransportFilter.entries) { filter ->
                    FilterChip(
                        selected = state.transportFilter == filter,
                        onClick = { onTransportChange(filter) },
                        label = { Text(filter.label) }
                    )
                }
                items(SortOption.entries) { option ->
                    FilterChip(
                        selected = state.sortOption == option,
                        onClick = { onSortChange(option) },
                        label = { Text(option.label) }
                    )
                }
            }

            HorizontalDivider()

            when {
                state.isLoading && state.allServers.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.errorMessage != null && state.allServers.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(state.errorMessage, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRefresh) { Text("重試") }
                    }
                }
                state.filteredServers.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("找不到符合條件的節點")
                    }
                }
                else -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(state.filteredServers, key = { it.id }) { server ->
                            ServerRow(
                                server = server,
                                probeMs = state.probeResults[server.id],
                                isFavorite = server.id in state.favoriteIds,
                                onToggleFavorite = { onToggleFavorite(server.id) },
                                onClick = { onServerClick(server) }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionBanner(
    state: VpnConnectionState,
    onDisconnect: () -> Unit,
    exitIp: String? = null,
    isCheckingExitIp: Boolean = false,
    onCheckExitIp: () -> Unit = {}
) {
    // 已連線時每秒更新已連線時長
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) {
        while (state is VpnConnectionState.Connected) {
            nowMs = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val (title, subtitle, showDisconnect) = when (state) {
        is VpnConnectionState.Disconnected -> Triple("尚未連線", "支援 OpenVPN · L2TP/IPsec · MS-SSTP · SoftEther", false)
        is VpnConnectionState.Preparing -> Triple("正在準備 ${state.protocol.shortLabel}", state.server.countryLong, true)
        is VpnConnectionState.Connecting -> Triple("正在連線 (${state.protocol.shortLabel})", "${state.server.countryLong} · ${state.server.ip}", true)
        is VpnConnectionState.Connected -> {
            val elapsedSec = ((nowMs - state.connectedAtEpochMs) / 1000).coerceAtLeast(0)
            val elapsed = "%02d:%02d:%02d".format(elapsedSec / 3600, (elapsedSec % 3600) / 60, elapsedSec % 60)
            Triple("已連線 (${state.protocol.shortLabel}) · $elapsed", "${state.server.countryLong} · ${state.server.ip}", true)
        }
        is VpnConnectionState.Error -> Triple("${state.protocol?.shortLabel ?: "連線"} 提示", state.message, false)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state is VpnConnectionState.Connected) {
                OutlinedButton(onClick = onCheckExitIp, enabled = !isCheckingExitIp) {
                    Text(
                        when {
                            isCheckingExitIp -> "查詢中…"
                            exitIp != null -> "出口 $exitIp"
                            else -> "出口 IP"
                        }
                    )
                }
            }
            if (showDisconnect) {
                OutlinedButton(onClick = onDisconnect) { Text("中斷") }
            }
        }
    }
}

@Composable
private fun ServerRow(
    server: VpnServer,
    probeMs: Long?,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${server.countryShort} · ${server.countryLong}",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "${server.ip} · OVPN ${server.summary.proto} ${server.summary.remotePort ?: ""} · L2TP / SSTP / SE",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "穩定度 ${server.stabilityScore} · ${server.formattedSpeed} · Ping ${server.formattedPing} · ${server.numVpnSessions} 連線 · 上線 ${server.formattedUptime}" +
                    when {
                        probeMs == null -> ""
                        probeMs < 0 -> " · 本地連不上 ✕"
                        else -> " · 本地 ${probeMs}ms ✓"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = if (isFavorite) "取消收藏" else "加入收藏",
                tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
