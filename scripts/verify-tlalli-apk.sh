#!/usr/bin/env bash
set -Eeuo pipefail
: "${ANDROID_HOME:?Android SDK required}"
cd "$(dirname "$0")/.."
out=app/build/tlalli-verified
mkdir -p "$out"
signer=$(find "$ANDROID_HOME/build-tools" -mindepth 2 -maxdepth 2 -type f -name apksigner | sort -V | tail -n 1)
test -x "$signer"
aapt="$(dirname "$signer")/aapt2"
test -x "$aapt"
analyzer=$(command -v apkanalyzer || find "$ANDROID_HOME/cmdline-tools" -type f -name apkanalyzer | sort -V | tail -n 1)
test -x "$analyzer"
mapfile -d '' apks < <(find app/build/outputs/apk -type f -name '*.apk' -path '*/debug/*' -print0)
(("${#apks[@]}" > 0))
printf 'Source commit: %s\n' "$(git rev-parse HEAD)" > "$out/verification.txt"
printf 'Android 12 validation: API 31 and 32 (static metadata and signing verification; not a device test)\n' >> "$out/verification.txt"
arm64=0
for apk in "${apks[@]}"; do
    name=$(basename "$apk")
    test ! -e "$out/$name"
    unzip -tq "$apk"
    "$aapt" dump badging "$apk" > "$out/$name.badging.txt"
    grep -iE "package:|sdk|debuggable|native-code" "$out/$name.badging.txt" || true
    "$signer" verify --verbose --print-certs "$apk" > "$out/$name.signature.txt"
    "$signer" verify --min-sdk-version 31 --max-sdk-version 32 "$apk"
    cat "$out/$name.signature.txt"
    "$analyzer" manifest print "$apk" > "$out/$name.manifest.xml"
    package=$("$analyzer" manifest application-id "$apk")
    minimum=$("$analyzer" manifest min-sdk "$apk")
    target=$("$analyzer" manifest target-sdk "$apk")
    debuggable=$("$analyzer" manifest debuggable "$apk")
    python3 - "$apk" "$package" "$minimum" "$target" "$debuggable" <<'PY' | tee -a "$out/verification.txt"
import pathlib, re, sys, zipfile
apk = pathlib.Path(sys.argv[1])
package, minimum, target, debuggable = (v.strip() for v in sys.argv[2:])
print(f"{apk.name}: manifest package={package} minSdk={minimum} targetSdk={target} debuggable={debuggable}", flush=True)
assert package == "com.celzero.bravedns", f"Unexpected package: {package}"
assert minimum.isdecimal() and int(minimum) <= 31, f"Android 12 incompatible or unknown minSdk: {minimum}"
assert target.isdecimal(), f"Unknown targetSdk: {target}"
assert debuggable.lower() == "true", f"Not a debug APK: debuggable={debuggable}"
with zipfile.ZipFile(apk) as z:
    abis = sorted({n.split("/")[1] for n in z.namelist() if re.fullmatch(r"lib/[^/]+/[^/]+\.so", n)})
    assert abis, "native libraries missing"
    assert all(f"lib/{abi}/libgojni.so" in z.namelist() for abi in abis), "Firestack JNI library missing for an APK ABI"
print(f"{apk.name}: package={package} minSdk={minimum} targetSdk={target} ABI={','.join(abis)}")
PY
    if grep -q 'ABI=.*arm64-v8a' "$out/verification.txt"; then arm64=1; fi
    cp "$apk" "$out/$name"
done
((arm64 == 1))
(cd "$out" && sha256sum -- *.apk > SHA256SUMS && sha256sum -c SHA256SUMS)
cat "$out/verification.txt" "$out/SHA256SUMS"
if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
    {
        echo '### Experimental TLALLI APK verification'
        echo 'Static Android 12 checks only; physical-device validation still required.'
        echo '~~~'
        cat "$out/verification.txt" "$out/SHA256SUMS"
        echo '~~~'
    } >> "$GITHUB_STEP_SUMMARY"
fi
