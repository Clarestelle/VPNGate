package com.vpngate.kotlin.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vpngate.kotlin.data.local.VpnUserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    current: VpnUserSettings,
    onSave: (VpnUserSettings) -> Unit,
    onOpenAppSplit: () -> Unit,
    onExportSettingsJson: suspend () -> String,
    onImportSettingsJson: suspend (String) -> Result<Unit>,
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

    // 設定匯出 / 匯入（Storage Access Framework，使用者自行選檔案位置，免儲存權限）
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupFeedback by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupFeedback = runCatching {
                val json = onExportSettingsJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("無法開啟所選檔案")
                }
            }.fold(
                onSuccess = { "設定已匯出（含收藏節點）" },
                onFailure = { "匯出失敗：${it.message ?: "未知錯誤"}" }
            )
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupFeedback = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        require(bytes.size <= MAX_SETTINGS_JSON_BYTES) { "檔案過大，不是設定檔" }
                        bytes.toString(Charsets.UTF_8)
                    } ?: throw IllegalStateException("無法開啟所選檔案")
                }
                onImportSettingsJson(raw).getOrThrow()
            }.fold(
                onSuccess = { "設定已匯入，收藏節點已還原" },
                onFailure = { "匯入失敗：${it.message ?: "未知錯誤"}" }
            )
        }
    }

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

            Text("設定備份")
            Text("匯出包含已儲存的全部設定與收藏節點，不含連線設定檔與憑證；匯入會覆蓋目前設定與收藏。")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { exportLauncher.launch("vpngate-settings.json") },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("匯出設定")
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("匯入設定")
                }
            }
            backupFeedback?.let { message ->
                Text(message)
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

/** 設定 JSON 上限 1 MiB，避免誤選大檔案時整檔讀進記憶體。 */
private const val MAX_SETTINGS_JSON_BYTES = 1024 * 1024
