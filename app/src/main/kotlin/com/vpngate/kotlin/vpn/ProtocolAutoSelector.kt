package com.vpngate.kotlin.vpn

import android.os.Build
import com.vpngate.kotlin.BuildConfig
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer

object ProtocolAutoSelector {

    data class SelectionResult(
        val primary: VpnProtocol,
        val fallbackOrder: List<VpnProtocol>,
        val reason: String
    )

    fun select(
        server: VpnServer,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): SelectionResult {
        val enabledIds = BuildConfig.ENABLED_PROTOCOLS
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        val l2tpViable = sdkInt <= Build.VERSION_CODES.R && VpnProtocol.L2TP_IPSEC.id in enabledIds
        val proto = server.summary.proto.uppercase()
        val port = server.summary.remotePort
        val ping = server.pingMs

        val preferTls443 = BuildConfig.DEFAULT_PREFER_TLS_443
        val (baseOrder, reason) = when {
            preferTls443 -> {
                if (proto.contains("TCP") && port == 443) {
                    listOf(
                        VpnProtocol.SOFTETHER,
                        VpnProtocol.OPENVPN,
                        VpnProtocol.SSTP,
                        VpnProtocol.L2TP_IPSEC
                    ) to "已啟用高相容模式：SoftEther 443 多埠與 OpenVPN TCP 443 皆走 HTTPS 埠，連線更穩定。"
                } else {
                    listOf(
                        VpnProtocol.SOFTETHER,
                        VpnProtocol.SSTP,
                        VpnProtocol.OPENVPN,
                        VpnProtocol.L2TP_IPSEC
                    ) to "已啟用高相容模式：優先採用 SoftEther SSL-VPN 與 MS-SSTP (TCP 443)，降低非 443 埠受阻機率。"
                }
            }
            proto.contains("UDP") && (ping == null || ping <= 120) -> {
                listOf(
                    VpnProtocol.OPENVPN,
                    VpnProtocol.SOFTETHER,
                    VpnProtocol.SSTP,
                    VpnProtocol.L2TP_IPSEC
                ) to "OpenVPN 使用 UDP${port?.let { " $it" }.orEmpty()}，延遲低且支援 Android 8–15。"
            }
            proto.contains("TCP") && port == 443 -> {
                listOf(
                    VpnProtocol.OPENVPN,
                    VpnProtocol.SOFTETHER,
                    VpnProtocol.SSTP,
                    VpnProtocol.L2TP_IPSEC
                ) to "OpenVPN 已走 TCP 443（HTTPS 埠），穿透防火牆與跨版本相容性最佳。"
            }
            ping != null && ping > 180 -> {
                listOf(
                    VpnProtocol.SOFTETHER,
                    VpnProtocol.SSTP,
                    VpnProtocol.OPENVPN,
                    VpnProtocol.L2TP_IPSEC
                ) to "節點延遲偏高，優先採用 SoftEther SSL-VPN 多埠回退（443 / 992 / 5555）。"
            }
            else -> {
                listOf(
                    VpnProtocol.SOFTETHER,
                    VpnProtocol.OPENVPN,
                    VpnProtocol.SSTP,
                    VpnProtocol.L2TP_IPSEC
                ) to "優先使用 SoftEther 443 埠提升連線穩定度，失敗時依序回退 OpenVPN 與 MS-SSTP。"
            }
        }

        val filtered = baseOrder.filter { candidate ->
            candidate.id in enabledIds && (candidate != VpnProtocol.L2TP_IPSEC || l2tpViable)
        }

        // 目前只有 OpenVPN 有真實隧道引擎；SSTP/SoftEther 僅探測、
        // L2TP 跳系統設定。AUTO 一律以 OpenVPN 為 primary，
        // 否則 failover 會把次數全浪費在探測上、永遠連不上。
        val resolved = (listOf(VpnProtocol.OPENVPN) + filtered)
            .distinct()
            .filter { it.id in enabledIds }
        return SelectionResult(
            primary = resolved.first(),
            fallbackOrder = resolved,
            reason = reason
        )
    }
}
