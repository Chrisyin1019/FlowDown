#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ndk="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/28.0.13004108}"
export PATH="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
export RUSTFLAGS="--remap-path-prefix=$PWD=/src --remap-path-prefix=$HOME=/home/build"
# Opt-in release record. Force a clean Cargo build for each target. Normal
# developer builds never inherit a timestamp from an earlier official release.
record=app/build/nativeReceipt
mkdir -p "$record"
rm -f "$record/native-build.properties"
target_dir=core/target
if [[ ${FLOWDOWN_RECORD_BUILD:-0} == 1 ]]; then
    mkdir -p core/target
    target_dir=$(mktemp -d core/target/record.XXXXXXXX)
    receipt="$target_dir/native-build.properties"
    printf 'rustc=%s\n' "$(rustc --version | cut -d' ' -f2)" > "$receipt"
fi
compile() {
    local abi="$1" target="$2" a="build/deps/$1/aria2-1.37.0" ssl="build/deps/$1/openssl-3.5.10"
    if [[ ! -f "$a/src/.libs/libaria2.a" ]]; then bash tools/deps.sh "$abi"; fi
    local flags=()
    if [[ ! -d "$(rustc --print target-libdir --target "$target")" ]]; then
        export RUSTC_BOOTSTRAP=1
        flags+=(-Zbuild-std=core,compiler_builtins)
    fi
    local start finish
    start=$(date +%s)
    cargo build --manifest-path core/Cargo.toml --target "$target" --target-dir "$target_dir" --locked --release "${flags[@]}"
    finish=$(date +%s)
    mkdir -p "app/build/engine/$abi"
    "${target}29-clang++" -std=c++17 -Os -fPIC -static-libstdc++ -shared -fvisibility=hidden \
      -Wl,-z,max-page-size=16384,--gc-sections,--exclude-libs,ALL,-z,defs,-soname,libflow.so -s \
      -I"$a/src/includes" core/src/bridge.cpp "$target_dir/$target/release/libflow.a" \
      "$a/src/.libs/libaria2.a" "build/deps/$abi/libssh2-1.11.1/src/.libs/libssh2.a" "build/deps/$abi/expat-2.11.0/lib/.libs/libexpat.a" "$ssl/libssl.a" "$ssl/libcrypto.a" -ldl -llog -lz \
      -o "app/build/engine/$abi/libflow.so"
    if [[ ${FLOWDOWN_RECORD_BUILD:-0} == 1 ]]; then
        # Match the NDK strip task so users can hash the .so directly out of the APK.
        llvm-strip --strip-unneeded "app/build/engine/$abi/libflow.so"
        printf '%s.start=%s\n%s.finish=%s\n%s.sha256=%s\n' "$abi" "$start" "$abi" "$finish" "$abi" \
          "$(sha256sum "app/build/engine/$abi/libflow.so" | cut -d' ' -f1)" >> "$receipt"
    fi
}
compile x86_64 x86_64-linux-android
compile arm64-v8a aarch64-linux-android
if [[ ${FLOWDOWN_RECORD_BUILD:-0} == 1 ]]; then
    cp "$receipt" "$record/native-build.properties"
fi
