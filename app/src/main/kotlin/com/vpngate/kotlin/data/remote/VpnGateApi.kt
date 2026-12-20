package com.vpngate.kotlin.data.remote

import com.vpngate.kotlin.BuildConfig
import com.vpngate.kotlin.data.model.VpnGateCsvParser
import com.vpngate.kotlin.data.model.VpnServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class VpnGateApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    data class FeedResult(
        val servers: List<VpnServer>,
        val rawCsv: String,
        val sourceUrl: String
    )

    suspend fun fetchServers(customMirrorUrl: String = ""): Result<FeedResult> =
        withContext(Dispatchers.IO) {
            val candidates = listOf(
                customMirrorUrl.trim(),
                BuildConfig.DEFAULT_MIRROR_FEED_URL.trim(),
                BuildConfig.VPNGATE_FEED_URL.trim()
            ).filter { isSafeHttpsUrl(it) }.distinct() + BUILTIN_MIRRORS

            var lastError: Throwable? = null
            for (url in candidates) {
                val attempt = runCatching { fetchFromUrl(url) }
                if (attempt.isSuccess) return@withContext attempt
                lastError = attempt.exceptionOrNull()
            }

            Result.failure(lastError ?: IOException("所有清單來源皆無法連線，請設定鏡像網址或稍後重試"))
        }

    private fun fetchFromUrl(url: String): FeedResult {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "VPNGateKotlin/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("伺服器回應失敗：HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("伺服器回應內容為空")
            // 串流讀取並累計上限（chunked 回應 contentLength 為 -1，不能只靠它）
            val csv = body.byteStream().use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_CSV_BYTES) {
                        throw IOException("清單檔案超過安全大小限制")
                    }
                    buffer.write(chunk, 0, read)
                }
                buffer.toString(Charsets.UTF_8.name())
            }
            val parsed = VpnGateCsvParser.parse(csv)
            if (parsed.isEmpty()) {
                throw IOException("無法解析出任何有效的 VPNGate 節點")
            }
            return FeedResult(servers = parsed, rawCsv = csv, sourceUrl = url)
        }
    }

    private fun isSafeHttpsUrl(raw: String): Boolean {
        if (raw.isEmpty()) return false
        val parsed = raw.toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        val host = parsed.host.lowercase()
        return host != "localhost" &&
            host != "127.0.0.1" &&
            !host.startsWith("10.") &&
            !host.startsWith("192.168.") &&
            !host.startsWith("169.254.")
    }

    companion object {
        private const val MAX_CSV_BYTES = 15L * 1024L * 1024L

        // www.vpngate.net is unreachable from some networks (connection
        // timeouts). These public HTTPS mirrors republish the official CSV
        // feed roughly every 30 minutes; try them after the official source.
        private val BUILTIN_MIRRORS = listOf(
            "https://cdn.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@latest/data/vpngate.csv",
            "https://fastly.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@latest/data/vpngate.csv",
            "https://gcore.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@latest/data/vpngate.csv",
            "https://raw.githubusercontent.com/GeorgeXie2333/vpngate-list-mirror/main/data/vpngate.csv"
        )
    }
}
