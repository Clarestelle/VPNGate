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

    /**
     * 產生餵給內嵌 OpenVPN3 引擎的設定字串。
     * 注意：不要經過函式庫的 OpenVPNConfigParser（缺 <tls-crypt> 區塊會 crash，
     * VPNGate 設定正好沒有），原始設定文字直接交給 OpenVPNThreadv3。
     */
    fun buildEngineConfig(server: VpnServer, settings: VpnUserSettings): String {
        // OpenVPN3 拒絕 CBC 作為資料通道 cipher（bad cipher for data channel use），
        // VPNGate 設定多為 AES-128-CBC；移除舊宣告，改以 CHACHA20 優先協商
        // （部分 SoftEther 伺服器的 AES-GCM 資料通道有 bug，會 DECRYPT_ERROR）。
        val sanitized = server.decodedOvpnConfig.lineSequence()
            .filterNot { line ->
                val key = line.trim().substringBefore(' ').substringBefore('\t').lowercase()
                key in setOf("cipher", "data-ciphers", "data-ciphers-fallback", "keysize", "connect-retry")
            }
            .joinToString("\n")
        // 部分節點要求帳密認證：VPNGate 統一 vpn/vpn，內嵌進設定
        // （OpenVPN3 支援 <auth-user-pass> 內嵌區塊），避免卡在認證
        val withAuth = if (sanitized.lineSequence().any {
                it.trim().lowercase().startsWith("auth-user-pass")
            } && !sanitized.contains("<auth-user-pass>")
        ) {
            sanitized.trimEnd() + "\n<auth-user-pass>\nvpn\nvpn\n</auth-user-pass>\n"
        } else {
            sanitized
        }
        val patched = applyClientOverrides(withAuth, settings)
        return patched.replace(
            "data-ciphers AES-256-GCM:AES-128-GCM:AES-128-CBC",
            "cipher CHACHA20-POLY1305\n" +
                "data-ciphers CHACHA20-POLY1305:AES-256-GCM:AES-128-GCM\n" +
                "connect-retry 1 1\n" +
                "connect-retry-max 1"
        )
    }

    private fun applyClientOverrides(rawConfig: String, settings: VpnUserSettings): String {
        val safeMtu = settings.mtuSize.coerceIn(1280, 1450)
        val extras = buildString {
            appendLine()
            appendLine("# 由 VPNGate Kotlin 自動附加之效能與穩定性選項")
            appendLine("data-ciphers AES-256-GCM:AES-128-GCM:AES-128-CBC")
            appendLine("tun-mtu $safeMtu")
            appendLine("mssfix ${(safeMtu - 60).coerceAtLeast(1200)}")
            // TCP 傳輸時關閉 Nagle 延遲，避免小封包被攢批造成卡頓
            if (rawConfig.lineSequence().any {
                    it.trim().lowercase().startsWith("proto tcp")
                }
            ) {
                appendLine("tcp-nodelay")
            }
            appendLine("dhcp-option DNS ${settings.primaryDns}")
            appendLine("dhcp-option DNS ${settings.secondaryDns}")
            if (settings.blockIpv6Leak) {
                appendLine("block-ipv6")
            }
            if (settings.autoReconnect) {
                appendLine("keepalive 10 120")
                appendLine("resolv-retry 3")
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
