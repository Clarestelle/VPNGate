# VPNGate 節點 (純 Kotlin Android 專案 · 四大協定完整版)

本專案採用 **100% Kotlin + Jetpack Compose + Material 3 + Coroutines + StateFlow + DataStore + OkHttp + Android VpnService** 架構開發，完整支援 VPNGate 官方四大協定：**OpenVPN**、**L2TP / IPsec**、**MS-SSTP** 與 **SoftEther VPN**，無任何 Java 檔案。

## 專案規格
- **Application ID / Package**: `com.vpngate.kotlin`
- **Kotlin**: `2.1.10`
- **Android Gradle Plugin**: `8.8.0`
- **SDK 範圍**: minSdk `26` / targetSdk `35` / compileSdk `35`
- **預設 DNS**: `1.1.1.1` / `8.8.8.8`
- **偏好協定**: `AUTO`
- **啟用協定**: `openvpn, l2tp_ipsec, sstp, softether`
- **分流模式**: `bypass_cn`
- **App 分流**: `bypass`（預設 0 個套件）
- **MTU / 高相容 443 TLS**: `1400` / `啟用`
- **自訂 HTTPS 鏡像**: `未設定（僅官方 API）`
- **R8 最佳化**: Release 啟用 `isMinifyEnabled` + `isShrinkResources` · Full Mode `開啟` · 移除除錯 Log `開啟` · 重打包類別 `關閉`

## 網路穩定與連線最佳化
- **多鏡像 HTTPS 備援與離線快取**：`VpnGateApi.kt` 會依序嘗試自訂鏡像與官方 API（並驗證僅允許公開 HTTPS 網址），成功後將原始 CSV 儲存至 `filesDir/vpngate_cache.csv`，斷網或受限時自動回退離線快取。
- **App 分流（Per-App Split Tunneling）**：`AppSplitTunnelScreen.kt` 透過 `<queries>` 列出裝置已安裝的可啟動應用程式（免申請 `QUERY_ALL_PACKAGES`），`VpnGateService.kt` 支援「排除直連（`addDisallowedApplication`）」與「僅代理所選（`addAllowedApplication`）」兩種模式。
- **分流路由與區網直連**：`VpnGateService.kt` 於 Android 13+（API 33+）透過 `excludeRoute` 自動繞過 RFC1918 與 Link-Local 私有網段；`bypass_cn` 模式已預留匯入 `chnroutes` CIDR 清單的掛鉤。
- **高相容 TLS 443 與 MTU 調校**：啟用 `preferTls443` 時 `ProtocolAutoSelector.kt` 會優先推薦 SoftEther / MS-SSTP 與 OpenVPN TCP 443；`.ovpn` 自動寫入 `tun-mtu`、`mssfix`、`sndbuf 0`、`rcvbuf 0` 與 `keepalive 10 45`。

## 四大協定支援一覽
| 協定 | 傳輸與埠號 | 認證 / 金鑰 | 對應 Kotlin 檔案 |
| :--- | :--- | :--- | :--- |
| **OpenVPN** | TLS / UDP 或 TCP | 內嵌憑證（`.ovpn`） | `OpenVpnProfileBuilder.kt` |
| **L2TP / IPsec** | UDP 500 / 4500 / 1701 | PSK: `vpn` · 帳密: `vpn / vpn` | `MultiProtocolManager.kt` |
| **MS-SSTP** | HTTPS / TLS TCP 443 | 帳密: `vpn / vpn` | `SstpTunnelClient.kt` |
| **SoftEther VPN** | SSL-VPN TCP 443 / 992 / 5555 | Hub: `VPNGATE` · 帳密: `vpn / vpn` | `SoftEtherSslClient.kt` |

## 如何使用 Android Studio 開啟與編譯
1. 解壓縮此專案資料夾。
2. 開啟 **Android Studio Ladybug (2024.2+)** 或更新版本，選擇 **Open** 並指向專案根目錄。
3. 等待 Gradle Sync 完成（建議使用 JDK 17）。
4. 連接 Android 實機或模擬器，點擊 **Run** 即可安裝並瀏覽即時 VPNGate 官方節點清單。

## 重要：四大協定實機連線方式
- **OpenVPN**：匯出 `.ovpn` 搭配 OpenVPN Connect / for Android，或將 `ics-openvpn` AAR 放入 `app/libs/` 接回 `TunnelController.kt`。
- **L2TP / IPsec**：Android 8–11 可一鍵複製 PSK (`vpn`) 與帳密並跳轉系統 VPN 設定（`Settings.ACTION_VPN_SETTINGS`）；Android 12+ 系統已移除原生 L2TP，建議改用其餘三種協定。
- **MS-SSTP**：內建 `SstpTunnelClient.kt` 支援 TLS 443 握手探測與 `SSTP_DUPLEX_POST` 通道骨架，並可匯出 `.pbk` 設定檔供客戶端使用。
- **SoftEther VPN**：內建 `SoftEtherSslClient.kt` 支援多埠（443 → 992 → 5555）SSL-VPN 連線探測與 `POST /vpnsvc/connect.cgi` 握手骨架，並可匯出標準 `.vpn` 設定檔。

## 安全實作重點
- `android:usesCleartextTraffic="false"` 強制 HTTPS，`android:allowBackup="false"` 防止快取外洩。
- `VpnGateService` 設定 `android:exported="false"` 並限定 `android.permission.BIND_VPN_SERVICE`。
- 所有設定檔（`.ovpn` / `.pbk` / `.vpn` / `_l2tp.txt`）寫入前均嚴格清理檔名並限制於 `cacheDir/ovpn/` 與 `cacheDir/profiles/`，阻擋路徑穿越。
