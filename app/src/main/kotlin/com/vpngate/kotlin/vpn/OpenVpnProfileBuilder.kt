package com.vpngate.kotlin.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.vpngate.kotlin.data.local.VpnUserSettings
import com.vpngate.kotlin.data.model.VpnServer
import java.io.File

object OpenVpnProfileBuilder {

    private val safeNameRegex = Regex("[^a-zA-Z0-9_-]")

    fun writeProfile(
        context: Context,
        server: VpnServer,
        settings: VpnUserSettings
    ): File {
        val baseDir = File(context.cacheDir, "ovpn").apply { mkdirs() }
        val cleanHost = server.hostName.replace(safeNameRegex, "_").take(40)
        val cleanCountry = server.countryShort.replace(safeNameRegex, "").take(4).ifEmpty { "XX" }
        val fileName = "vpngate_${cleanCountry}_${cleanHost}.ovpn"
        val target = File(baseDir, fileName).canonicalFile

        require(target.path.startsWith(baseDir.canonicalPath + File.separator)) {
            "不合法的設定檔路徑"
        }

        val patchedConfig = applyClientOverrides(server.decodedOvpnConfig, settings)
        target.writeText(patchedConfig, Charsets.UTF_8)
        return target
    }

    private fun applyClientOverrides(rawConfig: String, settings: VpnUserSettings): String {
        val safeMtu = settings.mtuSize.coerceIn(1280, 1450)
        val extras = buildString {
            appendLine()
            appendLine("# 由 VPNGate Kotlin 自動附加之效能與穩定性選項")
            appendLine("data-ciphers AES-256-GCM:AES-128-GCM:AES-128-CBC")
            appendLine("tun-mtu $safeMtu")
            appendLine("mssfix ${(safeMtu - 40).coerceAtLeast(1200)}")
            appendLine("sndbuf 0")
            appendLine("rcvbuf 0")
            appendLine("dhcp-option DNS ${settings.primaryDns}")
            appendLine("dhcp-option DNS ${settings.secondaryDns}")
            if (settings.blockIpv6Leak) {
                appendLine("block-ipv6")
            }
            if (settings.autoReconnect) {
                appendLine("keepalive 10 45")
                appendLine("resolv-retry infinite")
            }
        }
        return rawConfig.trimEnd() + "\n" + extras
    }

    fun buildShareIntent(context: Context, profileFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            profileFile
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/x-openvpn-profile"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, profileFile.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
