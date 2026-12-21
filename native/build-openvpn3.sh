#!/usr/bin/env bash
# 從官方 OpenVPN3 源碼編譯 Android native 引擎（CI 使用）
set -euo pipefail
OPENVPN3_TAG="${OPENVPN3_TAG:-release/3.9}"
ABI="${ABI:-arm64-v8a}"
case "$ABI" in
  arm64-v8a) TRIPLET="arm64-android" ;;
  x86_64)    TRIPLET="x64-android" ;;
  *) echo "不支援的 ABI: $ABI" >&2; exit 1 ;;
esac
git clone --depth 1 --branch "$OPENVPN3_TAG" https://github.com/OpenVPN/openvpn3.git openvpn3-src
# vcpkg 依賴（asio/fmt/jsoncpp/lz4/openssl/xxhash）
"$VCPKG_ROOT/vcpkg" install --triplet "$TRIPLET" --x-manifest-root=openvpn3-src
cmake -S openvpn3-src -B build-ovpn3 \
  -DCMAKE_TOOLCHAIN_FILE="$VCPKG_ROOT/scripts/buildsystems/vcpkg.cmake" \
  -DVCPKG_CHAINLOAD_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-26 \
  -DVCPKG_TARGET_TRIPLET="$TRIPLET" \
  -DCMAKE_BUILD_TYPE=Release
cmake --build build-ovpn3 -j"$(nproc)"
