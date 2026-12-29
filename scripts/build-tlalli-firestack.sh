#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
revision=$(cat "$root/native/firestack/UPSTREAM_COMMIT")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git -C "$work" init -q
git -C "$work" remote add origin https://github.com/celzero/firestack.git
git -C "$work" fetch --depth=1 origin "$revision"
git -C "$work" checkout --detach FETCH_HEAD
test "$(git -C "$work" rev-parse HEAD)" = "$revision"
git -C "$work" apply --check "$root/native/firestack/tlalli-private-ca.patch"
git -C "$work" apply "$root/native/firestack/tlalli-private-ca.patch"
cd "$work"
go version
go test ./intra/privateca -count=1
# Compile the actual resolver packages, including the mobile API.
go test -run 'TestPrivateTransportConfiguration' -ldflags=-checklinkname=0 ./intra ./intra/dns53 ./intra/doh ./intra/dnsx
if [[ ${1:-} == --test-only ]]; then exit 0; fi
: "${ANDROID_HOME:?Android SDK required}"
: "${ANDROID_NDK_HOME:?Android NDK required}"
make intra
mkdir -p "$root/native/firestack/build"
cp build/intra/tun2socks.aar "$root/native/firestack/build/firestack.aar"
cd "$root/native/firestack/build"
unzip -p firestack.aar classes.jar > "$work/classes.jar"
javap -classpath "$work/classes.jar" com.celzero.firestack.intra.Intra | grep 'addTlalliTransport'
sha256sum firestack.aar
