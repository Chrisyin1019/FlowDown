#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p build
run=$(mktemp -d "$PWD/build/integration.XXXXXXXX")
port() {
    python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])'
}
http=$(port)
python3 tools/fixture.py "$http" "$run" >"$run/http.log" 2>&1 &
fixture=$!
cleanup() {
    kill "$fixture" 2>/dev/null || true
    if [[ -n "${rpc:-}" ]]; then kill "$rpc" 2>/dev/null || true; fi
}
trap cleanup EXIT
export FLOW_SECRET=$(openssl rand -hex 32)
rpc_port=$(port)
export FLOW_FIXTURE="http://127.0.0.1:$http" FLOW_RPC="http://127.0.0.1:$rpc_port/jsonrpc"
echo "rpc-secret=$FLOW_SECRET" >"$run/rpc.conf"
aria2c --conf-path="$run/rpc.conf" --enable-rpc=true --rpc-listen-all=false --rpc-listen-port="$rpc_port" \
    --dir="$run" --file-allocation=none --console-log-level=warn >"$run/rpc.log" 2>&1 &
rpc=$!
(cd core && cargo test --locked)
./gradlew testDebugUnitTest -x engine --rerun-tasks
echo "829077a1af6ec83412c3f58b3653f31c20cbe4a0c2a212572661667b441e2d85  $(find "$run" -maxdepth 1 -name '*.bin' -print -quit)" | sha256sum -c -
