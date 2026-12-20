# VPNGate 節點 (純 Kotlin Android 專案 · 內嵌 OpenVPN 引擎)

本專案採用 **100% Kotlin + Jetpack Compose + Material 3 + Coroutines + StateFlow + DataStore + OkHttp + Android VpnService** 架構開發，內嵌 **OpenVPN3 引擎**（io.github.tim06:openvpn，ics-openvpn fork）可一鍵連線 VPNGate 節點；**L2TP / IPsec** 透過系統設定、**MS-SSTP** 與 **SoftEther VPN** 目前為握手探測＋設定檔匯出（尚無封包轉發）。無任何 Java 檔案。

## 專案規格
- **Application ID / Package**: `com.vpngate.kotlin`
- **Kotlin**: `2.3.0`
- **Android Gradle Plugin**: `8.13.0`（Gradle `8.13`）
- **SDK 範圍**: minSdk `26` / targetSdk `36` / compileSdk `36`
- **版本**: `1.2.0`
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
- **OpenVPN**：已內嵌 OpenVPN3 引擎，點選節點即可一鍵連線（首次需允許系統 VPN 授權）；`VpnGateService` 實作引擎的 `IOpenVPNService` 回呼，合併 App 分流、區網直連與 IPv6 防洩漏設定建立 TUN。仍可匯出 `.ovpn` 給外部用戶端使用。
- **L2TP / IPsec**：Android 8–11 可一鍵複製 PSK (`vpn`) 與帳密並跳轉系統 VPN 設定（`Settings.ACTION_VPN_SETTINGS`）；Android 12+ 系統已移除原生 L2TP，建議改用其餘三種協定。
- **MS-SSTP**：內建 `SstpTunnelClient.kt` 支援 TLS 443 握手探測與 `SSTP_DUPLEX_POST` 通道骨架，並可匯出 `.pbk` 設定檔供客戶端使用。
- **SoftEther VPN**：內建 `SoftEtherSslClient.kt` 支援多埠（443 → 992 → 5555）SSL-VPN 連線探測與 `POST /vpnsvc/connect.cgi` 握手骨架，並可匯出標準 `.vpn` 設定檔。

## 資料保存
- **使用者設定與收藏節點**：保存在 DataStore（`filesDir/datastore/vpngate_prefs.preferences_pb`），App 更新不遺失；檔案損壞時自動以預設值重建，不會崩潰。
- **系統備份（Auto Backup）**：`allowBackup="true"`，備份規則（`res/xml/backup_rules.xml`、`res/xml/data_extraction_rules.xml`）只備份上述 DataStore 檔案，換機 / 重裝登入同一 Google 帳號可自動還原設定與收藏。
- **刻意不備份**：節點清單離線快取 `filesDir/vpngate_cache.csv`（連網即可重新取得），以及 `cacheDir/ovpn/`、`cacheDir/profiles/` 的匯出設定檔（內含憑證與金鑰，不進雲端備份）。
- **手動匯出 / 匯入**：設定頁「匯出設定 / 匯入設定」可把全部設定與收藏節點存成 JSON 檔（不含設定檔與憑證），換機或重裝後匯入即可還原；匯入會覆蓋目前設定與收藏，並經過與儲存設定相同的驗證。

## 安全實作重點
- `android:usesCleartextTraffic="false"` 強制 HTTPS；Auto Backup 僅備份設定與收藏，含憑證的設定檔與快取一律排除（見「資料保存」）。
- `VpnGateService` 設定 `android:exported="false"` 並限定 `android.permission.BIND_VPN_SERVICE`。
- 所有設定檔（`.ovpn` / `.pbk` / `.vpn` / `_l2tp.txt`）寫入前均嚴格清理檔名並限制於 `cacheDir/ovpn/` 與 `cacheDir/profiles/`，阻擋路徑穿越。

## 簽名與 CI 建置
- debug 與 release **共用同一組正式簽名**（不用預設 debug key），keystore 與密碼一律由環境變數注入，程式碼中不含任何密鑰。
- GitHub Actions（`.github/workflows/build.yml`）使用 JDK 17 建置 debug 與 release APK 並上傳 artifact。簽名透過 GitHub Secrets 設定：`KEYSTORE_BASE64`（keystore 檔案的 base64）、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；CI 會將 `KEYSTORE_BASE64` 解碼為檔案並以 `KEYSTORE_PATH` 傳入 Gradle。
- 本機或 CI 未設定上述環境變數時，debug 退回預設 debug 簽名、release 不簽名，建置不會失敗；有設定時兩者都用正式簽名，可互相覆蓋安裝。
- 注意：repo 目前只有 `gradle/wrapper/gradle-wrapper.properties`，尚缺 `gradle-wrapper.jar` 與 `gradlew` 腳本，CI 暫以 `gradle/actions/setup-gradle` 提供 Gradle；補上 wrapper 後可改用 `./gradlew`。

## 授權
本專案以 **GNU General Public License v2.0 (GPLv2)** 授權，完整條文見 `LICENSE`；第三方元件（ics-openvpn / OpenVPN3 等）聲明見 `THIRD_PARTY_NOTICES.md`。本專案為非官方 VPNGate 用戶端，與 VPNGate 官方無關。

<!-- CI: signing secrets complete -->


## 1.2.0 功能與修復（2026-12-20）
- 穩定優先排序（家庭線路候選 🏠）、本地連通探測 📡、UDP/TCP 篩選與標示
- 連線失敗自動切換下一個節點（同國家優先、TCP/UDP 交錯、最多 8 次）
- 最近使用 🕘、已連線計時器、出口 IP 檢查
- 設定與收藏保存（DataStore + Auto Backup + JSON 匯出/匯入）
- 修復：AUTO 誤選探測型協定、斷線殘留 VPN 槽位、DECRYPT_ERROR 死連線、
  舊引擎回呼污染新連線、DNS 設定注入、快取原子寫入等審查問題

