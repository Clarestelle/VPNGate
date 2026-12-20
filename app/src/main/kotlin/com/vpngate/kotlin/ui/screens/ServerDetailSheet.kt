package com.vpngate.kotlin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.vpn.MultiProtocolManager
import com.vpngate.kotlin.vpn.ProtocolAutoSelector

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDetailSheet(
    server: VpnServer,
    preferredProtocolId: String = "auto",
    onDismiss: () -> Unit,
    onConnect: (VpnServer, VpnProtocol) -> Unit,
    onExportProfile: (VpnServer, VpnProtocol) -> Unit,
    onOpenL2tpSettings: (VpnServer) -> Unit
) {
    var selectedProtocol by remember(server.id) {
        mutableStateOf(VpnProtocol.fromId(preferredProtocolId))
    }
    val autoSelection = remember(server.id) { ProtocolAutoSelector.select(server) }
    val effectiveProtocol = if (selectedProtocol == VpnProtocol.AUTO) {
        autoSelection.primary
    } else {
        selectedProtocol
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "${server.countryLong} (${server.countryShort})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${server.ddnsHostName} · ${server.ip}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedProtocol == VpnProtocol.AUTO,
                    onClick = { selectedProtocol = VpnProtocol.AUTO },
                    label = { Text("自動選擇") }
                )
                FilterChip(
                    selected = selectedProtocol != VpnProtocol.AUTO,
                    onClick = {
                        if (selectedProtocol == VpnProtocol.AUTO) {
                            selectedProtocol = autoSelection.primary
                        }
                    },
                    label = { Text("手動指定") }
                )
            }

            if (selectedProtocol != VpnProtocol.AUTO) {
                val manualProtocols = VpnProtocol.entries.filter { it != VpnProtocol.AUTO }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(manualProtocols) { protocol ->
                        FilterChip(
                            selected = selectedProtocol == protocol,
                            onClick = { selectedProtocol = protocol },
                            label = { Text(protocol.shortLabel) }
                        )
                    }
                }
            }

            HorizontalDivider()

            when (selectedProtocol) {
                VpnProtocol.AUTO -> {
                    DetailLine("自動推薦協定", autoSelection.primary.label)
                    DetailLine(
                        "備援回退順序",
                        autoSelection.fallbackOrder.joinToString(" → ") { it.shortLabel }
                    )
                    Text(
                        text = autoSelection.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                VpnProtocol.OPENVPN -> {
                    DetailLine("協定與埠號", "${server.summary.proto} / ${server.summary.remotePort ?: "-"}")
                    DetailLine("加密演算法", "${server.summary.cipher} · ${server.summary.auth}")
                    DetailLine("頻寬 / Ping", "${server.formattedSpeed} · ${server.formattedPing}")
                    DetailLine("日誌政策", server.logType)
                }
                VpnProtocol.L2TP_IPSEC -> {
                    val p = server.l2tpProfile
                    DetailLine("伺服器 IP", p.serverIp)
                    DetailLine("預先共用金鑰 (PSK)", p.psk)
                    DetailLine("帳號 / 密碼", "${p.username} / ${p.password}")
                    DetailLine("連接埠", p.ports)
                    if (!MultiProtocolManager.isL2tpNativelySupported()) {
                        Text(
                            text = "提示：Android 12+ 已移除系統內建 L2TP/IPsec，建議改選自動選擇、OpenVPN、MS-SSTP 或 SoftEther。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                VpnProtocol.SSTP -> {
                    val p = server.sstpProfile
                    DetailLine("主機 / 埠號", "${p.serverHost}:${p.port}")
                    DetailLine("備援 IP", p.ipFallback)
                    DetailLine("帳號 / 密碼", "${p.username} / ${p.password}")
                    DetailLine("傳輸方式", "HTTPS / TLS 1.2–1.3")
                }
                VpnProtocol.SOFTETHER -> {
                    val p = server.softEtherProfile
                    DetailLine("主機名稱", p.serverHost)
                    DetailLine("Virtual Hub", p.virtualHub)
                    DetailLine("支援埠號", p.ports.joinToString(" / "))
                    DetailLine("帳號 / 密碼", "${p.username} / ${p.password}")
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { onExportProfile(server, effectiveProtocol) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        when (effectiveProtocol) {
                            VpnProtocol.OPENVPN -> "匯出 .ovpn"
                            VpnProtocol.L2TP_IPSEC -> "匯出參數"
                            VpnProtocol.SSTP -> "匯出 .pbk"
                            VpnProtocol.SOFTETHER -> "匯出 .vpn"
                            VpnProtocol.AUTO -> "匯出設定"
                        }
                    )
                }
                Button(
                    onClick = {
                        if (effectiveProtocol == VpnProtocol.L2TP_IPSEC) {
                            onOpenL2tpSettings(server)
                        } else {
                            onConnect(server, selectedProtocol)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        when (selectedProtocol) {
                            VpnProtocol.AUTO -> "自動連線 (${autoSelection.primary.shortLabel})"
                            VpnProtocol.L2TP_IPSEC -> "複製並開設定"
                            VpnProtocol.OPENVPN -> "連線 OpenVPN"
                            VpnProtocol.SSTP -> "探測 SSTP"
                            VpnProtocol.SOFTETHER -> "探測 SoftEther"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
    }
}
