<p align="center">
  <img src="docs/assets/banner.svg" alt="Köstebek Banner" width="100%" />
</p>

<p align="center">
  <a href="README.md">Türkçe</a> · <strong>English</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B-10B981?style=flat-square" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Core-Rust%20%2B%20smoltcp-FF4F2B?style=flat-square" alt="Rust Core" />
  <img src="https://img.shields.io/badge/Root-Not%20Required-F2A93B?style=flat-square" alt="No Root Required" />
  <img src="https://img.shields.io/badge/License-MIT-8C8C96?style=flat-square" alt="MIT License" />
</p>

**Köstebek** is an open-source, rootless Android DPI (Deep Packet Inspection) and DNS circumvention tunnel built for Turkish ISPs and mobile carriers. It runs entirely on-device with no remote VPN servers, preserving full connection speed and low latency.

> **Why do desktop DPI tools fail on Android (especially mobile data)?**
> Desktop tools rely on kernel drivers (`WinDivert`) or raw sockets that are unavailable on unrooted Android devices. Furthermore, Turkish cellular networks (Turkcell, Vodafone, Türk Telekom) use **IPv6 / 464XLAT** and stricter **MTU** limits that drop desktop-tuned packets. Köstebek routes device traffic through Android's local `VpnService` into a Rust userspace network stack (`netstack-smoltcp`) with dual-stack IPv4 + IPv6 support, mobile-safe `MTU 1280`, encrypted **DoH DNS**, and **automatic route calibration on connect**.

---

## Key Features

| Feature | Description |
| :--- | :--- |
| **One-Tap Auto-Calibration** | Automatically probes and selects the fastest working DPI bypass method for your current Wi-Fi or cellular carrier before opening the tunnel. |
| **Seamless Wi-Fi ↔ Mobile Handover** | Watches `ConnectivityManager` transitions and switches between independent Wi-Fi and Mobile Data profiles without dropping the VPN tunnel. |
| **Zero Remote VPN Servers** | All packet splitting runs locally on your phone; your traffic never routes through third-party countries. |
| **Encrypted DNS (DoH) + Fallback** | Uses Cloudflare, Google, AdGuard, or Quad9 DoH with an optional IPv4-only (`AAAA` filter) toggle for 464XLAT mobile stability. |
| **Discord Voice & QUIC Support** | Blocks UDP 443 (QUIC) to guide browsers and Discord onto TCP 443 TLS splitting, and runs a Full-Cone UDP NAT for Discord voice rooms. |
| **Automatic Strategy Escalation** | If an ISP resets a handshake (`RST` / timeout), the core transparently retries `TLS Record Split -> Multi Split -> OOB -> Disorder` on the same flow. |
| **Bilingual UI & App Filter** | Instant **Türkçe / English** language switcher in Settings, Quick Settings tile, and per-app inclusion/exclusion filtering. |

---

## ISP & Carrier Profiles

Köstebek calibrates automatically by default. Under **Settings -> Advanced Settings**, you can also pick presets manually:

| ISP / Carrier | Recommended Method | Notes |
| :--- | :--- | :--- |
| **Türk Telekom / TurkNet** | `TLS Record Split` | 2-part TLS split across SNI + DoH typically yields the lowest latency. |
| **Turkcell Superonline** | `Disorder + TLS Split` (`TTL=1`) | Low-TTL out-of-order segmentation + Discord UDP protection handles strict fiber DPI. |
| **Turkcell / Vodafone / TT Mobile** | `Mobile Data (4.5G/5G)` (`MTU 1280`) | Kept separate from Wi-Fi for 464XLAT and cellular MTU compatibility. |

---

## Project Structure

```text
Kostebek/
├── app/
│   ├── src/main/java/com/kostebek/dpi/
│   │   ├── data/          Preferences and per-network calibration state
│   │   ├── model/         DpiConfig, NetworkType, DpiStats, Diagnostics
│   │   ├── net/           DoH client, NetworkMonitor, JNI NativeBridge
│   │   ├── service/       KostebekVpnService & Quick Settings TileService
│   │   └── ui/            Jetpack Compose UI, theme, TR/EN localization
│   ├── src/main/res/      Vector icons, strings (EN/TR), AndroidManifest
│   └── src/test/          Kotlin serialization & localization tests
├── core/
│   ├── Cargo.toml         Pure-Rust native library (libdpi_core.so)
│   └── src/               TUN engine, TLS/HTTP splitting, DoH, Disorder/OOB, JNI
├── scripts/
│   ├── build-native.ps1   Windows NDK cross-compilation script
│   └── build-native.sh    Linux/macOS/CI NDK cross-compilation script
├── docs/
│   ├── ARCHITECTURE.md    Packet pipeline & auto-calibration architecture
│   └── assets/            SVG logo and GitHub banner assets
└── .github/workflows/     Automated CI build and APK artifact workflow
```

---

## Build From Source

### Prerequisites
- **Rust** (`rustup`) with Android targets: `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`
- **JDK 21** (Temurin / Adoptium)
- **Android SDK (API 35)** and **Android NDK r27 LTS**

### Windows (PowerShell)

```powershell
.\scripts\build-native.ps1
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.3.9-hotspot"
.\gradlew.bat testDebugUnitTest assembleRelease
```

### Linux / macOS

```bash
bash scripts/build-native.sh
./gradlew testDebugUnitTest assembleRelease
```

For signed release builds, provide `keystore.properties` in the repository root or set `KOSTEBEK_KEYSTORE_PATH`, `KOSTEBEK_STORE_PASSWORD`, `KOSTEBEK_KEY_ALIAS`, and `KOSTEBEK_KEY_PASSWORD`. Output APK is written to `app/build/outputs/apk/release/Kostebek-v1.0.0.apk`.

---

## FAQ

- **Does my phone need root?** No. Only standard Android `VpnService` consent is required.
- **Does this change my IP address?** No. It is a local packet-splitting tunnel on your phone; your traffic exits directly through your own ISP.
- **Why does Play Protect warn when sideloading an APK?** Any signed release APK installed outside Google Play triggers Android's generic *"Unrecognized developer"* prompt; you can inspect the source or build directly from this repository.
- **Why does the tunnel stop in the background?** On Xiaomi (HyperOS/MIUI), Samsung, and Oppo phones, open *Settings -> Background Battery Optimization* and allow unrestricted background usage.

## License

Licensed under the [MIT License](LICENSE).
