# Köstebek'e Katkıda Bulunma Rehberi

Köstebek, Türkiye'deki farklı İSS ve mobil operatör altyapılarında çalışan temiz, reklamsız ve rootsuz bir Android DPI tüneli olarak geliştirilmektedir.

## Geliştirme Gereksinimleri

- **Rust** (`rustup`) ve Android hedefleri:
  - `aarch64-linux-android`
  - `armv7-linux-androideabi`
  - `x86_64-linux-android`
- **JDK 21** (Temurin / Adoptium)
- **Android SDK** (`platforms;android-35`, `build-tools;35.0.0`) ve **Android NDK r27 LTS**

## Yerel Derleme

Windows üzerinde:

```powershell
.\scripts\build-native.ps1
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.3.9-hotspot"
.\gradlew.bat testDebugUnitTest assembleDebug
```

Linux / macOS üzerinde:

```bash
bash scripts/build-native.sh
./gradlew testDebugUnitTest assembleDebug
```

## Katkı Kuralları

1. Yerel çekirdek testlerini (`cargo test`) ve Kotlin serileştirme testlerini (`gradlew testDebugUnitTest`) geçmeden PR göndermeyin.
2. Kullanıcı verisi toplayan analitik, reklam veya üçüncü taraf uzak sunucu bağımlılığı eklemeyin.
3. Yeni bir İSS stratejisi öneriyorsanız hangi operatörde (fiber, VDSL veya mobil 4.5G/5G) test ettiğinizi PR açıklamasında belirtin.
