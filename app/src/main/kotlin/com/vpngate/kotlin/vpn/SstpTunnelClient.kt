package com.vpngate.kotlin.vpn

import com.vpngate.kotlin.data.model.SstpProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * MS-SSTP (Secure Socket Tunneling Protocol) 純 Kotlin 客戶端框架。
 * 使用標準 TLS 443 建立雙向 SSTP_DUPLEX_POST 通道，並在 VpnService 環境中
 * 呼叫 protectSocket(socket) 避免通道流量進入迴圈路由。
 */
class SstpTunnelClient(
    private val protectSocket: (Socket) -> Boolean
) {

    data class HandshakeResult(
        val connectedHost: String,
        val statusLine: String,
        val correlationId: String
    )

    suspend fun probeAndHandshake(profile: SstpProfile): Result<HandshakeResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetHost = profile.serverHost.ifBlank { profile.ipFallback }
                val rawSocket = Socket()
                try {
                protectSocket(rawSocket)
                rawSocket.connect(InetSocketAddress(targetHost, profile.port), CONNECT_TIMEOUT_MS)
                rawSocket.soTimeout = READ_TIMEOUT_MS

                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sslSocket = (sslFactory.createSocket(
                    rawSocket,
                    targetHost,
                    profile.port,
                    true
                ) as SSLSocket).apply {
                    enabledProtocols = supportedProtocols.filter {
                        it == "TLSv1.3" || it == "TLSv1.2"
                    }.toTypedArray()
                    sslParameters = sslParameters.apply {
                        if (!targetHost.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
                            serverNames = listOf(SNIHostName(targetHost))
                        }
                    }
                    startHandshake()
                }

                val correlationId = UUID.randomUUID().toString()
                val req = buildString {
                    append("SSTP_DUPLEX_POST /sra_{BA195980-CD49-458b-9E23-C84EE0ADCD75}/ HTTP/1.1\r\n")
                    append("Host: $targetHost\r\n")
                    append("Content-Length: 18446744073709551615\r\n")
                    append("SSTPCORRELATIONID: {$correlationId}\r\n")
                    append("\r\n")
                }

                sslSocket.outputStream.write(req.toByteArray(Charsets.US_ASCII))
                sslSocket.outputStream.flush()

                val reader = BufferedReader(InputStreamReader(sslSocket.inputStream, Charsets.US_ASCII))
                val statusLine = reader.readLine().orEmpty()
                sslSocket.close()

                HandshakeResult(
                    connectedHost = "$targetHost:${profile.port}",
                    statusLine = statusLine.ifBlank { "無 HTTP 回應" },
                    correlationId = correlationId
                )
                } finally {
                    runCatching { rawSocket.close() }
                }
            }
        }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 8_000
    }
}
