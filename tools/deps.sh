#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
(cd vendor && sha256sum -c SHA256SUMS)
export ANDROID_NDK_ROOT="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/28.0.13004108}"
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
jobs=${JOBS:-6}
case "$1" in
  arm64-v8a) host=aarch64-linux-android; ssl=android-arm64 ;;
  x86_64) host=x86_64-linux-android; ssl=android-x86_64 ;;
  *) exit 2 ;;
esac
mkdir -p "build/deps/$1"
cd "build/deps/$1"
if [[ ! -f openssl-3.5.10/libssl.a ]]; then
  tar xzf "$root/vendor/openssl-3.5.10.tar.gz"
  (cd openssl-3.5.10
   ./Configure "$ssl" -D__ANDROID_API__=29 -Os -fPIC no-shared no-tests no-apps no-module no-engine no-dso no-docs no-comp
   make -j"$jobs" build_libs)
fi
sslDir=$PWD/openssl-3.5.10
export CC="${host}29-clang" CXX="${host}29-clang++" AR=llvm-ar RANLIB=llvm-ranlib NM=llvm-nm STRIP=llvm-strip
export PKG_CONFIG_LIBDIR=/nonexistent CFLAGS="-Os -fPIC -ffile-prefix-map=$root=."
if [[ ! -f libssh2-1.11.1/src/.libs/libssh2.a ]]; then
  tar xf "$root/vendor/libssh2-1.11.1.tar.xz"
  (cd libssh2-1.11.1
   CPPFLAGS="-I$sslDir/include" LDFLAGS="-L$sslDir" ./configure --host="$host" --with-crypto=openssl --disable-shared --enable-static --disable-examples-build --disable-tests
   make -C src -j"$jobs")
fi
if [[ ! -f expat-2.11.0/lib/.libs/libexpat.a ]]; then
  tar xf "$root/vendor/expat-2.11.0.tar.xz"
  (cd expat-2.11.0
   ./configure --host="$host" --disable-shared --enable-static --without-xmlwf --without-tests --without-examples --without-docbook
   make -C lib -j"$jobs" libexpat.la)
fi
export EXPAT_CFLAGS="-I$PWD/expat-2.11.0/lib" EXPAT_LIBS="-L$PWD/expat-2.11.0/lib/.libs -lexpat"
export LIBSSH2_CFLAGS="-I$PWD/libssh2-1.11.1/include" LIBSSH2_LIBS="-L$PWD/libssh2-1.11.1/src/.libs -lssh2"
if [[ ! -f aria2-1.37.0/config.status ]]; then
  tar xf "$root/vendor/aria2-1.37.0.tar.xz"
  (cd aria2-1.37.0
   # Extend the upstream SFTP host-key pin selector with libssh2 SHA-256.
   sed -i 's/if (hashType == "sha-1") {/if (hashType == "sha-256") { h = LIBSSH2_HOSTKEY_HASH_SHA256; } else if (hashType == "sha-1") {/' src/SSHSession.cc
   sed -i '/PREF_SSH_HOST_KEY_MD/s/{"sha-1", "md5"}/{"sha-256", "sha-1", "md5"}/' src/OptionHandlerFactory.cc
   export PKG_CONFIG_LIBDIR=/nonexistent OPENSSL_CFLAGS="-I$sslDir/include" OPENSSL_LIBS="-L$sslDir -lssl -lcrypto"
   export CFLAGS="-Os -fPIC" CXXFLAGS="-Os -fPIC -std=c++14 -Wno-deprecated-declarations" CPPFLAGS="-I$sslDir/include"
   ./configure --host="$host" --enable-static --disable-shared --enable-libaria2 --with-openssl --disable-nls \
      --enable-bittorrent --enable-metalink --disable-websocket --without-gnutls --without-libnettle \
      --without-libgmp --without-libgcrypt --without-sqlite3 --without-libxml2 --with-libexpat \
      --without-libcares --without-libz --with-libssh2 --disable-dependency-tracking)
fi
make -C aria2-1.37.0/lib -j"$jobs"
make -C aria2-1.37.0/src -j"$jobs" libaria2.la
