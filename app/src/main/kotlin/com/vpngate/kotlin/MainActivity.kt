package com.vpngate.kotlin

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.ui.screens.AppSplitTunnelScreen
import com.vpngate.kotlin.ui.screens.HomeScreen
import com.vpngate.kotlin.ui.screens.ServerDetailSheet
import com.vpngate.kotlin.ui.screens.SettingsScreen
import com.vpngate.kotlin.ui.theme.VpnGateTheme
import com.vpngate.kotlin.ui.viewmodel.VpnViewModel
import com.vpngate.kotlin.vpn.MultiProtocolManager
import com.vpngate.kotlin.vpn.TunnelController

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as VpnGateApp

        setContent {
            VpnGateTheme {
                val context = LocalContext.current
                val navController = rememberNavController()
                val viewModel: VpnViewModel = viewModel(
                    factory = VpnViewModel.Factory(app.vpnRepository)
                )
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var pendingConnect by remember { mutableStateOf<Pair<VpnServer, VpnProtocol>?>(null) }

                val vpnPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        pendingConnect?.let { (server, protocol) ->
                            viewModel.connect(context, server, protocol)
                        }
                    }
                    pendingConnect = null
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { /* 通知權限允許後會於狀態列顯示前景連線控制 */ }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                fun startVpnWithPermissionCheck(server: VpnServer, protocol: VpnProtocol) {
                    val prepareIntent = VpnService.prepare(context)
                    if (prepareIntent != null) {
                        pendingConnect = server to protocol
                        vpnPermissionLauncher.launch(prepareIntent)
                    } else {
                        viewModel.connect(context, server, protocol)
                    }
                }

                fun shareProtocolProfile(server: VpnServer, protocol: VpnProtocol) {
                    val file = MultiProtocolManager.writeProtocolProfile(
                        context = context,
                        protocol = protocol,
                        server = server,
                        settings = uiState.settings
                    )
                    val shareIntent = MultiProtocolManager.buildShareIntent(context, file)
                    context.startActivity(Intent.createChooser(shareIntent, "匯出 ${protocol.label} 設定檔"))
                }

                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            state = uiState,
                            onSearchChange = viewModel::onSearchChange,
                            onCountryChange = viewModel::onCountryChange,
                            onSortChange = viewModel::onSortChange,
                            onTransportChange = viewModel::onTransportChange,
                            onProbeClick = { viewModel.probeLocalReachability(uiState.filteredServers) },
                            onFavoritesOnlyToggle = viewModel::onFavoritesOnlyToggle,
                            onStableOnlyToggle = viewModel::onStableOnlyToggle,
                            onRecentOnlyToggle = viewModel::onRecentOnlyToggle,
                            onCheckExitIp = viewModel::checkExitIp,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onRefresh = { viewModel.refresh(force = true) },
                            onServerClick = { viewModel.onSelectServer(it) },
                            onDisconnectClick = { TunnelController.requestDisconnect(context) },
                            onOpenSettings = { navController.navigate("settings") }
                        )

                        uiState.selectedServer?.let { server ->
                            ServerDetailSheet(
                                server = server,
                                preferredProtocolId = uiState.settings.preferredProtocol,
                                onDismiss = { viewModel.onSelectServer(null) },
                                onConnect = { target, protocol ->
                                    viewModel.onSelectServer(null)
                                    startVpnWithPermissionCheck(target, protocol)
                                },
                                onExportProfile = { target, protocol ->
                                    shareProtocolProfile(target, protocol)
                                },
                                onOpenL2tpSettings = { target ->
                                    viewModel.onSelectServer(null)
                                    MultiProtocolManager.copyL2tpCredentials(context, target)
                                    MultiProtocolManager.openSystemVpnSettings(context)
                                }
                            )
                        }
                    }

                    composable("settings") {
                        SettingsScreen(
                            current = uiState.settings,
                            onSave = viewModel::updateSettings,
                            onOpenAppSplit = { navController.navigate("app_split") },
                            onExportSettingsJson = viewModel::exportSettingsJson,
                            onImportSettingsJson = viewModel::importSettingsJson,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable("app_split") {
                        AppSplitTunnelScreen(
                            current = uiState.settings,
                            onSave = viewModel::updateSettings,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
