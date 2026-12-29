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
    "$signer" verify --verbose --print-certs "$apk" > "$out/$name.signature.txt"
    "$signer" verify --min-sdk-version 31 --max-sdk-version 32 "$apk"
    python3 - "$apk" "$out/$name.badging.txt" <<'PY' | tee -a "$out/verification.txt"
import pathlib, re, sys, zipfile
apk, badging = map(pathlib.Path, sys.argv[1:])
text = badging.read_text()
package = re.search(r"^package: name='([^']+)'", text, re.M)
minimum = re.search(r"^sdkVersion:'(\d+)'", text, re.M)
target = re.search(r"^targetSdkVersion:'(\d+)'", text, re.M)
assert package and package[1] == "com.celzero.bravedns", "unexpected package"
assert minimum and int(minimum[1]) <= 31, "Android 12 incompatible minSdk"
assert target, "targetSdk missing"
assert re.search(r"^application-debuggable\b", text, re.M), "not a debug APK"
with zipfile.ZipFile(apk) as z:
    abis = sorted({n.split("/")[1] for n in z.namelist() if re.fullmatch(r"lib/[^/]+/[^/]+\.so", n)})
    assert abis, "native libraries missing"
    assert all(f"lib/{abi}/libgojni.so" in z.namelist() for abi in abis), "Firestack JNI library missing for an APK ABI"
print(f"{apk.name}: package={package[1]} minSdk={minimum[1]} targetSdk={target[1]} ABI={','.join(abis)}")
PY
    if grep -q 'ABI=.*arm64-v8a' "$out/verification.txt"; then arm64=1; fi
    cat "$out/$name.signature.txt"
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
