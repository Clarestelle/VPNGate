package com.vpngate.kotlin.vpn

import com.vpngate.kotlin.data.model.SoftEtherProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * SoftEther SSL-VPN 純 Kotlin 客戶端框架。
 * 支援官方 VPNGate 節點預設多埠回退（443 -> 992 -> 5555），
 * 使用 POST /vpnsvc/connect.cgi 發起 SSL-VPN 握手並指定 Virtual Hub「VPNGATE」。
 */
class SoftEtherSslClient(
    private val protectSocket: (Socket) -> Boolean
) {

    data class ProbeResult(
        val host: String,
        val port: Int,
        val hub: String,
        val statusLine: String
    )

    suspend fun probeAvailablePort(profile: SoftEtherProfile): Result<ProbeResult> =
        withContext(Dispatchers.IO) {
            val targetHost = profile.serverHost.ifBlank { profile.ipFallback }
            var lastError: Throwable? = null

            for (port in profile.ports) {
                val attempt = runCatching {
                    val rawSocket = Socket()
                try {
                    protectSocket(rawSocket)
                    rawSocket.connect(InetSocketAddress(targetHost, port), CONNECT_TIMEOUT_MS)
                    rawSocket.soTimeout = READ_TIMEOUT_MS

                    val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    val sslSocket = (sslFactory.createSocket(
                        rawSocket,
                        targetHost,
                        port,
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

                    val payload = "VPNCONNECT"
                    val request = buildString {
                        append("POST /vpnsvc/connect.cgi HTTP/1.1\r\n")
                        append("Host: $targetHost:$port\r\n")
                        append("Content-Type: image/jpeg\r\n")
                        append("Content-Length: ${payload.length}\r\n")
                        append("Connection: Keep-Alive\r\n")
                        append("\r\n")
                        append(payload)
                    }

                    sslSocket.outputStream.write(request.toByteArray(Charsets.US_ASCII))
                    sslSocket.outputStream.flush()

                    val reader = BufferedReader(InputStreamReader(sslSocket.inputStream, Charsets.US_ASCII))
                    val statusLine = reader.readLine().orEmpty()
                    sslSocket.close()

                    ProbeResult(
                        host = targetHost,
                        port = port,
                        hub = profile.virtualHub,
                        statusLine = statusLine.ifBlank { "SSL 握手成功" }
                    )
                } finally {
                    runCatching { rawSocket.close() }
                }
                }

                if (attempt.isSuccess) return@withContext attempt
                lastError = attempt.exceptionOrNull()
            }

            Result.failure(lastError ?: IllegalStateException("所有 SoftEther 埠號皆無法連線"))
        }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 6_000
    }
}
