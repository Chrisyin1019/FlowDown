#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ndk="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/28.0.13004108}"
export PATH="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
export RUSTFLAGS="--remap-path-prefix=$PWD=/src --remap-path-prefix=$HOME=/home/build"
compile() {
    local abi="$1" target="$2" a="build/deps/$1/aria2-1.37.0" ssl="build/deps/$1/openssl-3.5.10"
    if [[ ! -f "$a/src/.libs/libaria2.a" ]]; then bash tools/deps.sh "$abi"; fi
    local flags=()
    if [[ ! -d "$(rustc --print target-libdir --target "$target")" ]]; then
        export RUSTC_BOOTSTRAP=1
        flags+=(-Zbuild-std=core,compiler_builtins)
    fi
    cargo build --manifest-path core/Cargo.toml --target "$target" --locked --release "${flags[@]}"
    mkdir -p "app/build/engine/$abi"
    "${target}29-clang++" -std=c++17 -Os -fPIC -static-libstdc++ -shared -fvisibility=hidden \
      -Wl,-z,max-page-size=16384,--gc-sections,--exclude-libs,ALL,-z,defs,-soname,libflow.so -s \
      -I"$a/src/includes" core/src/bridge.cpp "core/target/$target/release/libflow.a" \
      "$a/src/.libs/libaria2.a" "build/deps/$abi/libssh2-1.11.1/src/.libs/libssh2.a" "build/deps/$abi/expat-2.11.0/lib/.libs/libexpat.a" "$ssl/libssl.a" "$ssl/libcrypto.a" -ldl -llog -lz \
      -o "app/build/engine/$abi/libflow.so"
}
compile x86_64 x86_64-linux-android
compile arm64-v8a aarch64-linux-android
