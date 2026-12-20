package com.vpngate.kotlin.vpn

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vpngate.kotlin.data.local.VpnUserSettings
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import java.io.File

object MultiProtocolManager {

    private val safeNameRegex = Regex("[^a-zA-Z0-9_-]")

    fun isL2tpNativelySupported(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.R

    fun writeProtocolProfile(
        context: Context,
        protocol: VpnProtocol,
        server: VpnServer,
        settings: VpnUserSettings
    ): File {
        val resolved = if (protocol == VpnProtocol.AUTO) {
            ProtocolAutoSelector.select(server).primary
        } else {
            protocol
        }

        if (resolved == VpnProtocol.OPENVPN) {
            return OpenVpnProfileBuilder.writeProfile(context, server, settings)
        }

        val baseDir = File(context.cacheDir, "profiles").apply { mkdirs() }
        val cleanHost = server.hostName.replace(safeNameRegex, "_").take(40)
        val cleanCountry = server.countryShort.replace(safeNameRegex, "").take(4).ifEmpty { "XX" }

        val (fileName, content) = when (resolved) {
            VpnProtocol.L2TP_IPSEC -> {
                "vpngate_${cleanCountry}_${cleanHost}_l2tp.txt" to buildL2tpText(server, settings)
            }
            VpnProtocol.SSTP -> {
                "vpngate_${cleanCountry}_${cleanHost}.pbk" to buildSstpPbk(server, settings)
            }
            VpnProtocol.SOFTETHER -> {
                "vpngate_${cleanCountry}_${cleanHost}.vpn" to buildSoftEtherVpn(server, settings)
            }
            VpnProtocol.OPENVPN, VpnProtocol.AUTO -> error("Handled above")
        }

        val target = File(baseDir, fileName).canonicalFile
        require(target.path.startsWith(baseDir.canonicalPath + File.separator)) {
            "不合法的設定檔路徑"
        }

        target.writeText(content, Charsets.UTF_8)
        return target
    }

    fun buildL2tpText(server: VpnServer, settings: VpnUserSettings): String {
        val p = server.l2tpProfile
        return """
            # VPNGate L2TP/IPsec 連線設定 (${server.countryLong})
            伺服器 IP: ${p.serverIp}
            DDNS 主機: ${p.ddnsHost}
            類型: L2TP/IPsec PSK
            預先共用金鑰 (PSK): ${p.psk}
            帳號: ${p.username}
            密碼: ${p.password}
            使用埠號: ${p.ports}
            DNS: ${settings.primaryDns}, ${settings.secondaryDns}
        """.trimIndent()
    }

    fun buildSstpPbk(server: VpnServer, settings: VpnUserSettings): String {
        val p = server.sstpProfile
        return """
            [VPNGate-${server.countryShort}-${server.hostName}]
            Encoding=1
            PBVersion=1
            Type=2
            PhoneNumber=${p.serverHost}:${p.port}
            IpFallback=${p.ipFallback}
            VpnStrategy=6
            UserName=${p.username}
            Password=${p.password}
            IpDnsAddress=${settings.primaryDns}
            IpDns2Address=${settings.secondaryDns}
        """.trimIndent()
    }

    fun buildSoftEtherVpn(server: VpnServer, settings: VpnUserSettings): String {
        val p = server.softEtherProfile
        return """
            # SoftEther VPN Client Connection Setting File
            declare root
            {
                declare AccountData
                {
                    string AccountName VPNGate_${server.countryShort}_${server.hostName}
                    string HostName ${p.serverHost}
                    string IpFallback ${p.ipFallback}
                    uint Port ${p.ports.first()}
                    string FallbackPorts ${p.ports.joinToString(",")}
                    string HubName ${p.virtualHub}
                    string AuthType StandardPassword
                    string Username ${p.username}
                    string Password ${p.password}
                    string PrimaryDns ${settings.primaryDns}
                    string SecondaryDns ${settings.secondaryDns}
                    bool UseEncrypt true
                }
            }
        """.trimIndent()
    }

    fun buildShareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun copyL2tpCredentials(context: Context, server: VpnServer) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val p = server.l2tpProfile
        val text = "IP: ${p.serverIp} | PSK: ${p.psk} | User: ${p.username} | Pass: ${p.password}"
        clipboard?.setPrimaryClip(ClipData.newPlainText("VPNGate L2TP", text))
    }

    fun openSystemVpnSettings(context: Context) {
        val intent = Intent(Settings.ACTION_VPN_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
