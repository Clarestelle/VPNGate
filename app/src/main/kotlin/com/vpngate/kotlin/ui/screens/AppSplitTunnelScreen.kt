package com.vpngate.kotlin.ui.screens

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpngate.kotlin.data.local.VpnUserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class LaunchableApp(
    val label: String,
    val packageName: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSplitTunnelScreen(
    current: VpnUserSettings,
    onSave: (VpnUserSettings) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var mode by remember(current) { mutableStateOf(current.appSplitMode) }
    var selected by remember(current) { mutableStateOf(current.appSplitPackages) }
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, 0)
            resolved
                .mapNotNull { info ->
                    val pkgName = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkgName == context.packageName) return@mapNotNull null
                    val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkgName)
                    LaunchableApp(label = label, packageName = pkgName)
                }
                .distinctBy { it.packageName }
                .sortedWith(
                    compareByDescending<LaunchableApp> { it.packageName in selected }
                        .thenBy { it.label.lowercase() }
                )
        }
        apps = loaded
    }

    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("App 分流設定") },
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == "bypass",
                    onClick = { mode = "bypass" },
                    label = { Text("排除直連") }
                )
                FilterChip(
                    selected = mode == "include",
                    onClick = { mode = "include" },
                    label = { Text("僅代理所選") }
                )
                FilterChip(
                    selected = mode == "off",
                    onClick = { mode = "off" },
                    label = { Text("關閉") }
                )
            }

            Text(
                text = when (mode) {
                    "bypass" -> "勾選的 App 會繞過 VPN 直接連線（已選 ${selected.size} 個）。"
                    "include" -> "只有勾選的 App 會走 VPN 通道（已選 ${selected.size} 個）。"
                    else -> "所有 App 皆會依照全域路由設定連線。"
                },
                style = MaterialTheme.typography.bodySmall
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("搜尋 App 名稱或套件名稱") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = mode != "off"
            )

            LazyColumn(
                modifier = Modifier.weight(1f)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val checked = app.packageName in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = mode != "off") {
                                selected = if (checked) selected - app.packageName else selected + app.packageName
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Checkbox(
                            checked = checked,
                            enabled = mode != "off",
                            onCheckedChange = { isChecked ->
                                selected = if (isChecked) selected + app.packageName else selected - app.packageName
                            }
                        )
                    }
                    HorizontalDivider()
                }
            }

            Button(
                onClick = {
                    onSave(
                        current.copy(
                            appSplitMode = mode,
                            appSplitPackages = selected
                        )
                    )
                    onBack()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            ) {
                Text("套用 App 分流（下次連線生效）")
            }
        }
    }
}
