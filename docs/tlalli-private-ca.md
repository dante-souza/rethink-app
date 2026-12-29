# TLALLI private CA — Android 12 experimental profile

The Android system Private DNS validator is not the Rethink DNS data plane.
A CA imported into Android's user store does not fix the native resolver's
TLS validation. The local Technitium endpoint was already shown to respond
to DNS wire queries over TLS and HTTPS; the Android log showed a TLS handshake
failure after bootstrap.

## Profile and trust boundary

- DoH: `https://tecnecio.home.arpa/dns-query` (TCP 443, POST).
- DoT: `tls://tecnecio.home.arpa` (TCP 853).
- Bootstrap: `192.168.88.3` (literal address, no hostname bootstrap).
- The user imports one currently valid certificate-signing X.509 CA (DER or PEM)
  into application-private, non-backed-up storage. Confirm its SHA-256 fingerprint
  independently. The certificate is never committed to this repo.
- The actual Firestack transports use a fresh root pool containing only that CA,
  standard Go certificate chain and DNS SAN verification against
  `tecnecio.home.arpa`, TLS 1.2+, no TLS session resumption, ECH or DoH redirects
  for these private endpoints. No insecure verification switch is used.
- A missing CA, an expired CA or disabling the verification toggle gives an empty
  root pool, not a system trust fallback. The private preferred resolver does not
  send a secondary lookup or replace itself with default DNS; the Go resolver's
  usual OS override for `.home.arpa` is suppressed for this profile.
- This is scoped to the selected *global DoH or DoT* endpoint, not Smart DNS,
  unrelated Rethink service queries, apps excluded from the VPN, per-app DNS,
  explicit alternative DNS rules, or Android mobile data outside the LAN.
  Do not claim system-wide DNS leak prevention until device tests establish it.
- No Android system CA modifications, no root, no public domain, no changes to
  Technitium or routers. This implementation is not a replacement for the
  Android Private DNS setting itself; it uses Rethink's existing local VPN.

## Build

The upstream app pins Firestack `390ee9e6a7`. The full revision is recorded in
`native/firestack/UPSTREAM_COMMIT`; the MPL-2.0 patch is in the same directory.
The builder checks the revision and applies the patch to a temporary checkout,
compiles/tests native code and builds the AAR using the upstream Makefile.
There is no second fork or binary committed. Unpatched builds retain normal
functionality but cannot use this profile. Native binding availability is
checked before the import UI is shown.

On Linux/CI with Go 1.27.4, JDK 17, Android SDK platform 37 and NDK installed:

```sh
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/29.0.14206865"
scripts/build-tlalli-firestack.sh
./gradlew -PwebsiteDegoogled=true -PfirestackLocalAar=native/firestack/build/firestack.aar \
  :app:testFdroidFullDebugUnitTest :app:assembleFdroidFullDebug
```

The dedicated Actions workflow runs native TLS regression tests, compiles
the real transport and resolver packages, checks the generated binding, runs
the dedicated TLALLI Android tests, and verifies the debug APK's package, minimum SDK, ABI, signing (including API 31/32) and SHA-256 before uploading it with verification reports. The full Android test suite runs after the artifact upload; any failure remains a CI failure and its report is uploaded separately. The APK is experimental even if these checks pass; Android 12 device testing is still required. It does not publish releases. CI can use the installed API 37.2 via `-PtlalliCompileMinor=2` for the patched debug build. API 36 was rejected by upstream dependencies; neither their versions nor targetSdk/minSdk are downgraded. CI also retains the native AAR independently of the APK build.

## Android 12 test procedure (on a trusted Wi-Fi)

1. Stop any existing Rethink VPN; set Android **Private DNS to Off**. Do not
   configure a competing VPN. Install the debug APK using ADB. If an existing
   app has the same ID but a different signing key, Android will reject the
   install; do not uninstall it without backing up its settings.
2. Copy the **public CA certificate** `tlalli-root-ca.cer` to Downloads.
   Verify its fingerprint using your trusted server's CA inventory.
3. In Rethink's DNS settings, open DoH or DoT, choose **Import CA**, select
   the file, compare the fingerprint and confirm **Trust CA**. Choose
   **Add TLALLI** and select the new endpoint.
4. Start Rethink in DNS mode with no per-app or split-DNS exceptions. Test
   internal and external names on both Wi-Fi networks; check DoH and DoT
   separately. Switch protocols only through the UI.
5. Stop the VPN before changing/removing the CA. Repeat with a wrong CA
   or after removing the CA; resolution through the selected profile must
   fail. Restore the trusted CA. Repeat after switching SSIDs and restarting.

```powershell
adb devices
adb push "$env:USERPROFILE\Downloads\tlalli-root-ca.cer" /sdcard/Download/tlalli-root-ca.cer
adb shell settings put global private_dns_mode off
adb install -r .\rethink-debug.apk
adb shell dumpsys connectivity
adb shell ping -c 1 tecnecio.home.arpa
adb shell ping -c 1 example.com
adb logcat -d | Select-String 'firestack|dot:|doh:|TLS|x509|TLALLI'
```

A ping to a resolved host can still fail due to ICMP policy. Verify that
Technitium logs report the two DNS queries and that packet captures on the
server show only the selected encrypted DNS port for the test traffic.
The Android DNS resolver logs reflect the OS, not necessarily Firestack.
No real-device success is asserted by a local test or a green APK build.

## Regression tests

Native tests generate ephemeral roots, an intermediate and a SAN-bearing leaf,
perform actual TLS handshakes over local TCP and HTTP POST, and reject an
unrelated root, missing root, wrong SAN, missing intermediate, expired leaf,
non-CA import and malformed input. They exercise the same TLS configuration
constructor used by the patched DoH/DoT transports. They are not Android VPN
instrumentation tests. CI separately compiles native transport packages and
tests Kotlin profile matching/import rejection.

## Upstream references

- https://github.com/celzero/rethink-app/issues/2495
- https://github.com/celzero/firestack/tree/390ee9e6a7705dfd69f50c0a2cbf2717d6d85f3a
- Native sources: `intra/doh/doh.go`, `intra/dns53/dot.go`,
  `intra/dnsx/transport.go`, `intra/dns.go`.
