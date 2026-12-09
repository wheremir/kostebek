<p align="center">
  <img src="docs/assets/banner.svg" alt="Köstebek Banner" width="100%" />
</p>

<p align="center">
  <strong>Türkçe</strong> · <a href="README.en.md">English</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B-10B981?style=flat-square" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Çekirdek-Rust%20%2B%20smoltcp-FF4F2B?style=flat-square" alt="Rust Core" />
  <img src="https://img.shields.io/badge/Root-Gerekmez-F2A93B?style=flat-square" alt="Root Gerekmez" />
  <img src="https://img.shields.io/badge/Lisans-MIT-8C8C96?style=flat-square" alt="MIT License" />
</p>

**Köstebek**, Türkiye'deki internet servis sağlayıcılarının ve mobil operatörlerin uyguladığı DPI (Derin Paket İnceleme) ile DNS engellemelerini **root gerektirmeden**, uzak bir VPN sunucusuna bağlanmadan ve hız kaybetmeden doğrudan cihaz üzerinde aşan açık kaynaklı bir Android tünel uygulamasıdır.

> **Bilgisayarda çalışan DPI neden telefonda (özellikle mobil veride) çalışmaz?**
> Masaüstünde `WinDivert` veya ham soketlerle yapılan paket manipülasyonu rootsuz Android cihazlarda yasaktır. Üstelik Turkcell, Vodafone ve Türk Telekom mobil hatlar **IPv6 / 464XLAT** ve daha düşük **MTU** sınırları kullandığı için masaüstü ayarları mobil veride bağlantıyı düşürür. Köstebek, trafiği yerel `VpnService` üzerinden Rust tabanlı kullanıcı alanı ağ yığınına (`netstack-smoltcp`) alır; IPv4 + IPv6 dual-stack desteği, mobil uyumlu `MTU 1280`, şifreli **DoH DNS** ve **bağlanırken otomatik rota kalibrasyonu** ile iki ağda da çalışır.

---

## Öne Çıkan Özellikler

| Özellik | Açıklama |
| :--- | :--- |
| **Tek Dokunuş & Oto-Kalibrasyon** | Bağlanmadan önce mevcut Wi-Fi veya mobil operatörünüz için en hızlı DPI yöntemini otomatik bulur; karmaşık ayarlarla uğraşmanızı gerektirmez. |
| **Wi-Fi ↔ Mobil Veri Geçişi** | `ConnectivityManager` ile ağ değiştiğinde tüneli kapatmadan iki ağın bağımsız profilleri arasında anında geçiş yapar. |
| **Uzak VPN Sunucusu Yok** | Tüm işlemler telefonunuzda gerçekleşir; trafiğiniz üçüncü taraf bir ülkeye gitmez, ping artmaz. |
| **Şifreli DNS (DoH) + Yedek** | Cloudflare, Google, AdGuard veya Quad9 DoH kullanır; mobil veride 464XLAT kaynaklı kopmalara karşı AAAA filtresi içerir. |
| **Discord Ses & QUIC Desteği** | Tarayıcı ve Discord'un UDP 443 (QUIC) üzerinden düşmesini engelleyip TCP 443'e alır; Discord sesli odalar için Full-Cone UDP NAT çalıştırır. |
| **Otomatik Strateji Yükseltme** | Bağlantı anlık sıfırlanırsa (`RST` / zaman aşımı) çekirdek aynı akışı `TLS Record Split -> Multi Split -> OOB -> Disorder` sırasıyla otomatik kurtarır. |
| **Uygulama Filtresi & Hızlı Ayarlar** | İstediğiniz uygulamaları (örn. bankacılık uygulamalarını) hariç tutabilir veya yalnızca seçili uygulamaları tünellersiniz; bildirim panelinden tek dokunuşla açıp kapatabilirsiniz. |

---

## Türkiye İSS & Operatör Stratejileri

Köstebek varsayılan olarak operatörünüzü otomatik kalibre eder. Gelişmiş ayarlar altından manuel profil seçmek isterseniz:

| Sağlayıcı | Önerilen Profil / Yöntem | Notlar |
| :--- | :--- | :--- |
| **Türk Telekom / TurkNet** | `TLS Kayıt Bölme` | SNI ortasından 2 parçalı TLS bölme + DoH genellikle en düşük gecikmeyi verir. |
| **Turkcell Superonline** | `Disorder + TLS Bölme` (`TTL=1`) | Sıkı DPI duvarı için düşük TTL paket sıralama bozma + Discord UDP koruması önerilir. |
| **Turkcell / Vodafone / TT Mobil** | `Mobil Veri (4.5G/5G)` (`MTU 1280`) | 464XLAT uyumluluğu ve düşük MTU nedeniyle Wi-Fi profilinden ayrı tutulur. |

---

## Proje Yapısı

```text
Kostebek/
├── app/
│   ├── src/main/java/com/kostebek/dpi/
│   │   ├── data/          Ayar ve kalibrasyon kalıcılığı (SharedPreferences)
│   │   ├── model/         DpiConfig, NetworkType, DpiStats, Tanılama modelleri
│   │   ├── net/           DoH istemcisi, NetworkMonitor, JNI NativeBridge
│   │   ├── service/       KostebekVpnService ve Quick Settings TileService
│   │   └── ui/            Jetpack Compose ekranları ve tema
│   ├── src/main/res/      Vektör ikonlar, temalar, AndroidManifest
│   └── src/test/          Kotlin JSON serileştirme birim testleri
├── core/
│   ├── Cargo.toml         Saf Rust yerel kütüphane (libdpi_core.so)
│   └── src/               TUN motoru, TLS/HTTP bölme, DoH, Disorder/OOB, JNI
├── scripts/
│   ├── build-native.ps1   Windows NDK çapraz derleme betiği
│   └── build-native.sh    Linux/macOS/CI NDK çapraz derleme betiği
├── docs/
│   ├── ARCHITECTURE.md    Teknik paket akışı ve mimari detayları
│   └── assets/            SVG logo ve GitHub banner dosyaları
└── .github/workflows/     Otomatik CI derleme ve APK üretimi
```

---

## Kendin Derle

### Gereksinimler
- **Rust** (`rustup`) ve Android hedefleri: `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`
- **JDK 21** (Temurin / Adoptium)
- **Android SDK (API 35)** ve **Android NDK r27 LTS**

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

İmzalı release APK için kök dizinde `keystore.properties` dosyası veya `KOSTEBEK_KEYSTORE_PATH`, `KOSTEBEK_STORE_PASSWORD`, `KOSTEBEK_KEY_ALIAS`, `KOSTEBEK_KEY_PASSWORD` ortam değişkenleri tanımlanabilir. Derlenen APK dosyası `app/build/outputs/apk/release/Kostebek-v1.0.0.apk` yolunda oluşturulur.

---

## Sık Sorulan Sorular

- **Telefonu rootlamak gerekir mi?** Hayır. Standart Android `VpnService` izni dışında hiçbir ayrıcalık gerekmez.
- **Bu gerçek bir VPN mi, IP adresim değişir mi?** Hayır. Uzak bir sunucuya bağlanmazsınız; kendi İSS IP adresiniz üzerinden yalnızca paket imzaları parçalanarak gönderilir.
- **APK yüklerken Play Protect uyarısı çıkarsa ne anlama gelir?** Google Play dışından (sideload) kurulan imzalı release APK'lar, mağazada yayınlanmadığı sürece Android tarafından *"Bilinmeyen uygulama / Tanınmayan geliştirici"* uyarısı gösterebilir; bu uyarı uygulamanın mağaza dışı dağıtılmasından kaynaklanır ve isteğe bağlı olarak kaynak koddan kendiniz derleyebilirsiniz.
- **Arka planda bağlantı bir süre sonra kapanıyor, ne yapmalıyım?** Xiaomi (HyperOS/MIUI), Samsung ve Oppo cihazlarda *Ayarlar -> Arka Plan Pil Kısıtlaması* adımından uygulama pil kullanımını "Kısıtlama yok" olarak ayarlayın.

## Lisans

Bu proje [MIT Lisansı](LICENSE) altında sunulmaktadır.
