#!/usr/bin/env bash
# Makes ABI/libatto-app.a, an app's Atto process as a library, for each ABI in AXP_ABIS.
# Usage: build-atto-app.sh APP.ll ATTO_LLVM_CHECKOUT OUTPUT_FOLDER
# Needs ANDROID_HOME and an NDK, which AXP_NDK_VERSION may name.
set -euo pipefail
[ "$#" = 3 ] || { echo "usage: $0 APP.ll ATTO_LLVM_CHECKOUT OUTPUT_FOLDER" >&2; exit 2; }
ndk="$ANDROID_HOME/ndk/${AXP_NDK_VERSION:-$(ls "$ANDROID_HOME/ndk" | sort -V | tail -1)}"
tools="$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin)"
for abi in $(echo "${AXP_ABIS:-arm64-v8a,x86_64}" | tr , ' '); do
  case "$abi" in
    arm64-v8a) cc="$tools/aarch64-linux-android24-clang" ;;
    x86_64) cc="$tools/x86_64-linux-android24-clang" ;;
    *) echo "no Atto runtime for $abi" >&2; exit 64 ;;
  esac
  mkdir -p "$3/$abi"
  out="$(cd "$3/$abi" && pwd -P)"
  # The IR names the computer it was made on; clang uses the ABI's target instead.
  grep -v '^target ' "$1" > "$out/app.ll"
  "$cc" -Wno-override-module -O2 -fPIC -c "$out/app.ll" -o "$out/app.o"
  ATTO_APP_HOST=1 CLANG="$cc" CXX="$cc++" AR="$tools/llvm-ar" bash "$2/scripts/build-native-source-cli.sh" "$out/app.o" "$out"
done
