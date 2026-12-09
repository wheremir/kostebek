# Köstebek Teknik Mimarisi

Köstebek iki katmanlı bir mimariye sahiptir: Android sistem entegrasyonunu yöneten **Kotlin / Jetpack Compose** katmanı ve paket işlemesini gerçekleştiren saf **Rust (`core/`)** ağ çekirdeği.

## Paket Akışı

```mermaid
flowchart LR
    App["Android Uygulamaları (Discord, Chrome)"] --> TUN["Android VpnService TUN (IPv4 + IPv6)"]
    TUN --> Netstack["Rust netstack-smoltcp"]
    Netstack -->|"UDP / TCP 53"| DNS["DoH Çözücü + Önbellek (464XLAT / AAAA Filtresi)"]
    Netstack -->|"UDP 443 QUIC"| Drop["QUIC Engelleme (TCP 443 Yönlendirme)"]
    Netstack -->|"Diğer UDP (Ses / Oyun)"| UDPNat["Full-Cone UDP NAT (protect fd + Sahte Başlangıç)"]
    Netstack -->|"TCP 80 / 443"| DPI["Otomatik Yükseltmeli DPI Motoru"]
    DPI -->|"TLS Record Split / Multi / OOB / Disorder"| ISP["Fiziksel Ağ (Wi-Fi / Mobil Veri)"]
    DNS -->|"OkHttp DoH"| ISP
    UDPNat -->|"protect fd + bindSocket"| ISP
```

## Otomatik Rota Kalibrasyonu (`nativeAutoTune`)

Kullanıcı ana ekrandaki anahtara dokunduğunda tünel açılmadan önce mevcut ağ (`Wi-Fi` veya `Mobil Veri`) üzerinde iki aşamalı paralel prob çalışır:

1. **Dalga 1 (Hızlı / Yeniden İletimsiz — 1400 ms zaman aşımı):** `TlsRecSplit` ve `MultiTlsRecSplit` stratejileri `discord.com` ve `gateway.discord.gg` hedeflerine eşzamanlı gönderilir. İkisinden biri hedeflerin tamamından geçerli `ServerHello` yanıtı alırsa ek bekleme yapmadan seçilir.
2. **Dalga 2 (Sıkı DPI Yedek — 2600 ms zaman aşımı):** Dalga 1 başarısız olursa `OobTlsRecSplit` (`MSG_OOB`), `DisorderTlsRecSplit` (düşük `IP_TTL` / `IPV6_UNICAST_HOPS`) ve `DisorderOnly` paralel test edilir.

Kazanan strateji ağ bazlı olarak kaydedilir. Kullanıcı **Wi-Fi** ile **Mobil Veri** arasında geçiş yaptığında `ConnectivityManager.NetworkCallback` tüneli koparmadan `setUnderlyingNetworks`, DoH soket havuzu ve aktif ağ profilini günceller.

## Neden Bilgisayardaki DPI Telefonda Çalışmaz?

- **Ham Soket Kısıtı:** Rootsuz Android uygulamaları `WinDivert` veya `RAW` soket kullanamaz. Tüm trafik `VpnService` TUN arayüzünden alınıp `protect(fd)` uygulanmış standart kullanıcı alanı soketlerinden çıkar.
- **Mobil Veri 464XLAT ve MTU:** Türkiye'deki mobil operatörlerin önemli kısmı çekirdek ağda IPv6-only + 464XLAT kullanır. `MTU 1280` ve isteğe bağlı `AAAA` filtresi mobil veride paket düşmesini ve yarım kalan el sıkışmaları engeller.
- **Büyük Post-Quantum ClientHello Paketleri:** Güncel Android Chrome ve WebView sürümleri `X25519MLKEM768` içeren ~1.8 KB boyutlu ClientHello gönderir. Çekirdek tüm TLS kaydını tam okuduktan sonra SNI ofsetinden geçerli TLS kayıtlarına böler.
