# 官方 OpenVPN3 源碼遷移計畫

目標：以官方 OpenVPN3 源碼（github.com/OpenVPN/openvpn3，AGPL-3.0）
取代第三方 tim06 AAR 作為底層引擎。

## 路線
1. CI 以 NDK + CMake + vcpkg（arm64-android / x64-android triplet）
   從官方源碼編譯 libovpn3.so，依賴：asio、fmt、jsoncpp、lz4、openssl、xxhash。
2. 以官方 SWIG 綁定 client/ovpncli.i 產生 Java 接口
   （net.openvpn.ovpn3.ClientAPI_*），與現有 tim06 接口同名同形，
   VpnGateService 宿主回呼只需小幅調整。
3. 移除 io.github.tim06:openvpn / basevpnprotocols 依賴，
   改為 app/src/main/jniLibs 預編譯 .so（CI 產出）或 CMake externalNativeBuild。
4. LICENSE 更新為 AGPL-3.0，THIRD_PARTY_NOTICES 記錄官方源碼版本與 commit。

## 階段
- [x] 確認官方源碼結構（javacli/android、vcpkg.json 3.12）
- [ ] CI native 建置 job（需手動更新 workflow，GitHub App 無 workflows 權限）
- [ ] SWIG Java 綁定產生與編譯
- [ ] VpnGateService 改接官方 ClientAPI
- [ ] 移除 tim06 AAR，實機驗證（連線、斷線釋放、其他設備 VPN 不受影響）
