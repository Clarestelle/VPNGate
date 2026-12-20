# 第三方元件聲明 (Third-Party Notices)

本專案以 GNU General Public License v2.0 (GPLv2) 授權，完整條文見 `LICENSE`。
以下第三方元件的版權歸其各自作者所有，依其原始授權條款使用。

## OpenVPN 引擎

- **io.github.tim06:openvpn 1.1.3**（Maven Central）
  - ics-openvpn 的 fork，內含 OpenVPN3 核心（`libovpn3.so`）與 `pie_openvpn` 執行檔。
  - 上游：ics-openvpn (https://github.com/schwabe/ics-openvpn)，作者 Arne Schwabe，
    授權 GPL-2.0-only（附衍生作品澄清條款與 OpenSSL 連結例外）。
  - OpenVPN3 核心 (https://github.com/OpenVPN/openvpn3)，授權 AGPLv3 / MPL-2.0 雙授權。
  - 該 AAR 在 Maven Central 的 POM 標示 Apache-2.0，但其血統為 GPL 的
    ics-openvpn 與 AGPLv3/MPL2 的 OpenVPN3；為避免授權疑慮，本專案整體採
    GPLv2 授權並公開原始碼。
- **io.github.tim06:basevpnprotocols 1.1.0**、**io.github.tim06:vpnprotocolsnotification 1.1.0**
  - 同上作者之配套函式庫，授權同上說明。

## 其他函式庫

- AndroidX / Jetpack Compose / Material 3 — Apache License 2.0 (Google)
- Kotlin / kotlinx-coroutines — Apache License 2.0 (JetBrains)
- OkHttp — Apache License 2.0 (Square)

## 服務

- VPNGate (https://www.vpngate.net/) — 本專案為非官方用戶端，節點清單來自
  VPNGate 公開 API；各節點由志願者提供，使用風險自負。
