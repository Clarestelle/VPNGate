package com.vpngate.kotlin.data.model

import android.util.Base64

enum class VpnProtocol(
    val id: String,
    val label: String,
    val shortLabel: String,
    val transport: String,
    val defaultPorts: String
) {
    AUTO("auto", "自動選擇", "自動", "智慧挑選與回退", "依節點與系統版本"),
    OPENVPN("openvpn", "OpenVPN", "OVPN", "TLS / UDP 或 TCP", "依節點 (.ovpn)"),
    L2TP_IPSEC("l2tp_ipsec", "L2TP / IPsec", "L2TP", "UDP + IPsec ESP", "500 / 4500 / 1701"),
    SSTP("sstp", "MS-SSTP", "SSTP", "HTTPS / TLS (TCP)", "443"),
    SOFTETHER("softether", "SoftEther VPN", "SoftEther", "SSL-VPN (HTTPS/TCP)", "443 / 992 / 5555");

    companion object {
        fun fromId(id: String?): VpnProtocol =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

data class OpenVpnSummary(
    val proto: String = "TCP/UDP",
    val remoteHost: String = "",
    val remotePort: Int? = null,
    val cipher: String = "未指定",
    val auth: String = "未指定",
    val dev: String = "tun"
)

data class L2tpIpsecProfile(
    val serverIp: String,
    val ddnsHost: String,
    val psk: String = "vpn",
    val username: String = "vpn",
    val password: String = "vpn",
    val ports: String = "UDP 500 / 4500 / 1701"
)

data class SstpProfile(
    val serverHost: String,
    val ipFallback: String,
    val port: Int = 443,
    val username: String = "vpn",
    val password: String = "vpn"
)

data class SoftEtherProfile(
    val serverHost: String,
    val ipFallback: String,
    val virtualHub: String = "VPNGATE",
    val ports: List<Int> = listOf(443, 992, 5555),
    val username: String = "vpn",
    val password: String = "vpn"
)

data class VpnServer(
    val id: String,
    val hostName: String,
    val ip: String,
    val score: Long,
    val pingMs: Int?,
    val speedBps: Long,
    val countryLong: String,
    val countryShort: String,
    val numVpnSessions: Int,
    val uptimeMs: Long,
    val totalUsers: Long,
    val totalTrafficBytes: Long,
    val logType: String,
    val operator: String,
    val message: String,
    val openVpnConfigBase64: String,
    val decodedOvpnConfig: String,
    val summary: OpenVpnSummary
) {
    val ddnsHostName: String
        get() {
            val cleaned = hostName.filter { it.isLetterOrDigit() || it == '-' }.lowercase()
            return when {
                summary.remoteHost.isNotBlank() && !VpnGateCsvParser.isIpv4(summary.remoteHost) -> summary.remoteHost
                cleaned.isEmpty() -> ip
                cleaned.endsWith(".opengw.net") -> cleaned
                else -> "${cleaned}.opengw.net"
            }
        }

    val l2tpProfile: L2tpIpsecProfile
        get() = L2tpIpsecProfile(serverIp = ip, ddnsHost = ddnsHostName)

    val sstpProfile: SstpProfile
        get() = SstpProfile(serverHost = ddnsHostName, ipFallback = ip)

    val softEtherProfile: SoftEtherProfile
        get() = SoftEtherProfile(serverHost = ddnsHostName, ipFallback = ip)

    val speedMbps: Double
        get() = speedBps / 1_000_000.0

    val formattedSpeed: String
        get() = String.format("%.1f Mbps", speedMbps)

    val formattedPing: String
        get() = pingMs?.let { "${it} ms" } ?: "-"

    /**
     * 穩定度 0–100：給「想要真實家庭線路、能久連」的使用情境挑節點用。
     * 上線時間（30）＋連線人數少（25）＋Ping（20）＋速度（15）＋VPNGate 評分（10）。
     * 這是依公開清單欄位估算的相對品質，不是家庭／機房 IP 的判定。
     */
    val stabilityScore: Int
        get() {
            val uptimeHours = uptimeMs / 3_600_000L
            val uptimePart = when {
                uptimeHours >= 24 * 7 -> 30
                uptimeHours >= 24 * 3 -> 25
                uptimeHours >= 24 -> 20
                uptimeHours >= 12 -> 15
                uptimeHours >= 6 -> 10
                uptimeHours >= 1 -> 5
                else -> 0
            }
            val sessionsPart = when {
                numVpnSessions <= 5 -> 25
                numVpnSessions <= 15 -> 20
                numVpnSessions <= 30 -> 15
                numVpnSessions <= 60 -> 10
                numVpnSessions <= 100 -> 5
                else -> 0
            }
            val pingPart = when {
                pingMs == null -> 0
                pingMs <= 50 -> 20
                pingMs <= 100 -> 16
                pingMs <= 180 -> 12
                pingMs <= 300 -> 8
                pingMs <= 500 -> 4
                else -> 0
            }
            val speedPart = when {
                speedMbps >= 50 -> 15
                speedMbps >= 20 -> 12
                speedMbps >= 10 -> 9
                speedMbps >= 5 -> 6
                speedMbps >= 1 -> 3
                else -> 0
            }
            // VPNGate score 跨度很大，用 log 壓縮，避免單一高分蓋過其他訊號。
            val scorePart = (kotlin.math.log10((score.coerceAtLeast(0L) + 1).toDouble()) / 7.0 * 10)
                .toInt().coerceIn(0, 10)
            return (uptimePart + sessionsPart + pingPart + speedPart + scorePart).coerceIn(0, 100)
        }

    /** 快速篩選門檻：上線夠久、人不多、延遲與速度都還可以。 */
    val isStableHomeLineCandidate: Boolean
        get() = stabilityScore >= 70 && uptimeMs >= 24 * 3_600_000L && numVpnSessions <= 30

    val formattedUptime: String
        get() {
            val totalMinutes = uptimeMs / 60_000L
            val days = totalMinutes / 1440L
            val hours = (totalMinutes % 1440L) / 60L
            return when {
                days > 0 -> "${days} 天 ${hours} 小時"
                hours > 0 -> "${hours} 小時"
                else -> "${totalMinutes.coerceAtLeast(1)} 分"
            }
        }
}

sealed interface VpnConnectionState {
    data object Disconnected : VpnConnectionState
    data class Preparing(val server: VpnServer, val protocol: VpnProtocol) : VpnConnectionState
    data class Connecting(val server: VpnServer, val protocol: VpnProtocol) : VpnConnectionState
    data class Connected(
        val server: VpnServer,
        val protocol: VpnProtocol,
        val connectedAtEpochMs: Long
    ) : VpnConnectionState
    data class Error(
        val message: String,
        val server: VpnServer? = null,
        val protocol: VpnProtocol? = null
    ) : VpnConnectionState
}

enum class TransportFilter(val label: String) {
    ALL("全部傳輸"),
    UDP("UDP"),
    TCP("TCP");

    fun matches(proto: String): Boolean = when (this) {
        ALL -> true
        UDP -> proto.startsWith("UDP")
        TCP -> proto.startsWith("TCP")
    }
}

enum class SortOption(val label: String) {
    STABILITY("穩定優先"),
    SCORE("評分優先"),
    SPEED("速度最快"),
    PING("延遲最低"),
    SESSIONS("連線數最少")
}

object VpnGateCsvParser {

    private val ipv4Regex =
        Regex("^(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)$")

    fun isIpv4(value: String): Boolean = ipv4Regex.matches(value.trim())

    fun parse(csvText: String): List<VpnServer> {
        val results = mutableListOf<VpnServer>()
        var headerSeen = false

        csvText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line == "*" || line.startsWith("*vpn_servers")) return@forEach
            if (line.startsWith("#HostName,")) {
                headerSeen = true
                return@forEach
            }
            if (line.startsWith("#") || !headerSeen) return@forEach

            val cols = splitCsvLine(line)
            if (cols.size < 15) return@forEach

            val hostName = cols[0].trim()
            val ip = cols[1].trim()
            if (hostName.isEmpty() || !isIpv4(ip)) return@forEach

            val base64 = cols[14].trim()
            if (base64.isEmpty()) return@forEach

            val decoded = decodeBase64(base64)
            if (decoded.isBlank() || !decoded.contains("remote ")) return@forEach

            val pingRaw = cols[3].trim()
            val pingMs = if (pingRaw == "-" || pingRaw.isEmpty()) null else pingRaw.toIntOrNull()

            val summary = parseOvpnSummary(decoded)
            results += VpnServer(
                id = "${hostName}-${ip}-${summary.proto}-${summary.remotePort ?: 0}",
                hostName = hostName,
                ip = ip,
                score = cols[2].trim().toLongOrNull() ?: 0L,
                pingMs = pingMs?.takeIf { it >= 0 },
                speedBps = cols[4].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                countryLong = cols[5].trim().ifEmpty { "Unknown" },
                countryShort = cols[6].trim().ifEmpty { "UN" }.uppercase(),
                numVpnSessions = cols[7].trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                uptimeMs = cols[8].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                totalUsers = cols[9].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                totalTrafficBytes = cols[10].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                logType = cols[11].trim().ifEmpty { "2weeks" },
                operator = cols[12].trim().ifEmpty { "Volunteer" },
                message = cols[13].trim(),
                openVpnConfigBase64 = base64,
                decodedOvpnConfig = decoded,
                summary = summary
            )
        }

        return results
    }

    private fun decodeBase64(raw: String): String = runCatching {
        val cleaned = raw.filterNot { it.isWhitespace() }
        val bytes = Base64.decode(cleaned, Base64.DEFAULT)
        String(bytes, Charsets.UTF_8)
    }.getOrDefault("")

    private fun parseOvpnSummary(ovpn: String): OpenVpnSummary {
        var proto = "TCP/UDP"
        var remoteHost = ""
        var remotePort: Int? = null
        var cipher = "未指定"
        var auth = "未指定"
        var dev = "tun"

        for (rawLine in ovpn.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("<")) break

            val parts = line.split(Regex("\\s+"))
            when (parts.firstOrNull()?.lowercase()) {
                "proto" -> parts.getOrNull(1)?.let { proto = it.uppercase() }
                "remote" -> {
                    parts.getOrNull(1)?.let { remoteHost = it }
                    parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..65535 }?.let {
                        remotePort = it
                    }
                }
                "cipher" -> parts.getOrNull(1)?.let { cipher = it }
                "data-ciphers" -> parts.getOrNull(1)?.let { cipher = it.substringBefore(":") }
                "auth" -> parts.getOrNull(1)?.let { auth = it }
                "dev" -> parts.getOrNull(1)?.let { dev = it }
            }
        }

        return OpenVpnSummary(proto, remoteHost, remotePort, cipher, auth, dev)
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    out += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        out += current.toString()
        return out
    }
}
