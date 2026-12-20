package com.vpngate.kotlin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vpngate.kotlin.data.local.VpnUserSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    current: VpnUserSettings,
    onSave: (VpnUserSettings) -> Unit,
    onOpenAppSplit: () -> Unit,
    onBack: () -> Unit
) {
    var primaryDns by remember(current) { mutableStateOf(current.primaryDns) }
    var secondaryDns by remember(current) { mutableStateOf(current.secondaryDns) }
    var protocol by remember(current) { mutableStateOf(current.preferredProtocol) }
    var autoReconnect by remember(current) { mutableStateOf(current.autoReconnect) }
    var blockIpv6 by remember(current) { mutableStateOf(current.blockIpv6Leak) }
    var mirrorUrl by remember(current) { mutableStateOf(current.mirrorFeedUrl) }
    var splitMode by remember(current) { mutableStateOf(current.splitTunnelMode) }
    var preferTls443 by remember(current) { mutableStateOf(current.preferTls443) }
    var mtuSize by remember(current) { mutableStateOf(current.mtuSize) }

    val appSplitSummary = when (current.appSplitMode) {
        "bypass" -> "排除直連（${current.appSplitPackages.size} 個 App）"
        "include" -> "僅代理所選（${current.appSplitPackages.size} 個 App）"
        else -> "關閉（全部 App 走 VPN）"
    }

    val manualOptions = listOf(
        "openvpn_udp" to "OpenVPN UDP",
        "openvpn_tcp" to "OpenVPN TCP",
        "l2tp_ipsec" to "L2TP/IPsec",
        "sstp" to "MS-SSTP",
        "softether" to "SoftEther"
    )

    val splitOptions = listOf(
        "bypass_cn" to "智慧分流",
        "lan_bypass" to "區網直連",
        "global" to "全域代理"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("連線與最佳化設定") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = mirrorUrl,
                onValueChange = { mirrorUrl = it },
                label = { Text("自訂鏡像清單網址（選填 HTTPS）") },
                placeholder = { Text("留空則使用官方 vpngate.net/api/iphone/") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = primaryDns,
                onValueChange = { primaryDns = it },
                label = { Text("主要 DNS") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = secondaryDns,
                onValueChange = { secondaryDns = it },
                label = { Text("備用 DNS") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Text("偏好連線模式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = protocol == "auto",
                    onClick = { protocol = "auto" },
                    label = { Text("自動選擇") }
                )
                FilterChip(
                    selected = protocol != "auto",
                    onClick = { if (protocol == "auto") protocol = "openvpn_udp" },
                    label = { Text("手動指定") }
                )
            }

            if (protocol != "auto") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(manualOptions) { (key, label) ->
                        FilterChip(
                            selected = protocol == key,
                            onClick = { protocol = key },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Text("路由分流模式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                splitOptions.forEach { (key, label) ->
                    FilterChip(
                        selected = splitMode == key,
                        onClick = { splitMode = key },
                        label = { Text(label) }
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenAppSplit,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("App 分流：$appSplitSummary")
            }

            Text("封包 MTU")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1400, 1360, 1280).forEach { size ->
                    FilterChip(
                        selected = mtuSize == size,
                        onClick = { mtuSize = size },
                        label = { Text("$size") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("高相容模式（優先 443 TLS）")
                Switch(checked = preferTls443, onCheckedChange = { preferTls443 = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("斷線後自動重試")
                Switch(checked = autoReconnect, onCheckedChange = { autoReconnect = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("封鎖 IPv6 外洩")
                Switch(checked = blockIpv6, onCheckedChange = { blockIpv6 = it })
            }

            Button(
                onClick = {
                    onSave(
                        current.copy(
                            primaryDns = primaryDns,
                            secondaryDns = secondaryDns,
                            preferredProtocol = protocol,
                            autoReconnect = autoReconnect,
                            blockIpv6Leak = blockIpv6,
                            mirrorFeedUrl = mirrorUrl,
                            splitTunnelMode = splitMode,
                            preferTls443 = preferTls443,
                            mtuSize = mtuSize
                        )
                    )
                    onBack()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("儲存設定")
            }
        }
    }
}
