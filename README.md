# MAKS Filo – Araç ve Filo Takip Sistemi

Yönetici ve personel **tamamen ayrıdır**: sunucu iki ayrı kapıdan çalışır.

| Bölüm | Adres | Giriş |
|---|---|---|
| **Personel** (uygulama + API) | `http://SUNUCU:3000` | T.C. kimlik no + şirket şifresi |
| **Yönetici** (panel + API) | `http://SUNUCU:3001` | `admin` / `Admin123!` |

Personel kapısı yönetici girişini ve yönetici işlemlerini kabul etmez; yönetici kapısı personel girişini kabul etmez.
Açılışta "Nasıl giriş yapmak istiyorsunuz? Personel / Yönetici" sorusu gelir; "Yönetici" seçilince 3001'deki ayrı panele gidilir.

**Yerel Android uygulaması (Kotlin + Compose):** `android/` klasöründe; adımlar `android/README.md` dosyasında.
**Yerel iOS uygulaması (SwiftUI):** `ios/` klasöründe tek uygulama: **MAKS Filo** (rol seçimi, Face ID / Touch ID). Xcode kurulum adımları `ios/README.md` dosyasında.
Web sürümleri de çalışmaya devam eder (personel: 3000, yönetici: 3001).

## Çalıştırma
```bash
node server.js
```
Node.js 18+ yeterli. Yapay zekâ asistanının Claude ile yanıt vermesi için bir kerelik:
```bash
npm install
```
```bash
ANTHROPIC_API_KEY=sk-ant-... node server.js
```
Anahtar yoksa asistan yerleşik özetle yanıt verir (kurulum gerekmez). Demo verisini sıfırlamak için sunucuyu durdurup `data/` klasörünü silin.
Demo modunda kullanımdaki araçlar haritada **sürekli hareket eder**; telefondan gerçek konum gelen araçta sahte hareket kendiliğinden durur. Kapatmak için: `DEMO_GPS=0 node server.js`.

## Demo hesapları (şifre `Maks2026!`)
| T.C. | Personel | Demo durumu |
|---|---|---|
| `12345678950` | **Hamza Kaya** | Normal – **34 HMZ 029** (Toyota Corolla) müsait |
| `22222222220` | Zeynep Arslan | Şu an 34 MKS 002 ile sürüşte (GPS haritası demo) |
| `98765432150` | Ayşe Demir | 34 MKS 005'i iade etti → sonraki alan kişi puanlar |
| `11111111110` | Mehmet Kaya | Kaza sicili → araç alması yönetici onayına bağlı; ayrıca 3 puan kararı bekliyor |
| `33333333330` | Can Öztürk | Randevuya gelmedi → 3. uyarı → 3 gün yasak |
| `44444444440` | Elif Şahin | Şifre talebi göndermiş; **telefon ve e-postası doğrulanmamış** (doğrulama ekranını denemek için) |

**Personel kartı kodları:** her personelin kendine ait kartı vardır (*Personel → isim → Personel kartı*). Teslimde bu kartın QR kodu okutulur, NFC'si okutulur veya 8 haneli kod elle girilir.

## Sahte GPS ile harita testi
**Yöntem 1 – Yönetici paneli:** *Canlı GPS haritası* → **🛰 GPS simülasyonu başlat**. Kullanımdaki araçlar İstanbul turunda 2 sn arayla hareket eder (15 dk). Haritada rota çizilir, hız ve GPS km artar.

**Yöntem 2 – Komut satırı** (personel uygulamasının kullandığı gerçek konum yolunu kullanır):
```bash
node tools/sahte-gps.js --tc 22222222220 --sifre Maks2026! --hiz 60 --sure 120
```
Personelin üzerinde teslim alınmış bir araç olmalıdır.

## Öne çıkanlar
- **Telefon ve e-posta doğrulama (test modu):** personel 6 haneli kod ister. Kod şimdilik gerçek SMS / e-posta olarak gitmez; sunucu ekranında ve *Yönetici → Onaylar → Doğrulama kodları* bölümünde görünür. Sınırlar: kod 10 dk geçerli, 60 sn'de bir, günde en fazla 5 kod, kod başına 5 deneme. Doğrulanmayan personel araç alamaz ve randevu açamaz. Telefon numarası TR cep (5xx…) olmalı, e-posta geçerli biçimde olmalı.
- **Personel kartı (QR / NFC):** araçlara özel kod kaldırıldı. Araç **plaka ile** bulunur; teslimi doğrulamak için personel **kendi kartını** okutur. Kart yönetici panelinden yazdırılır, NFC'ye yazılır veya yenilenir (eski kart geçersiz olur).
- **Foto / video:** teslimde en az bir fotoğraf **veya** video zorunlu.
- **Yapay zekâ asistanı (✨):** iki panelde de. Yönetici: günün özeti, muayenesi yaklaşanlar, kim hangi araçta, açık arızalar, bekleyen onaylar. Personel: müsait araçlar, kendi durumu, randevu, kurallar. Saatte 30 soru sınırı.
- **Personel silme:** *Personel* tablosunda çöp kutusu veya profilde "Personeli sil". Üzerinde araç olan personel silinemez; geçmiş kayıtlar korunur.
- **GPS ile km:** sürüş sırasında konumlardan gidilen mesafe otomatik hesaplanır (titreşim ve imkânsız sıçramalar elenir). İadede önerilen gösterge değeri çıkar.
- **Personel haritası ve güzergâh:** Araçlar sekmesinde **yalnızca müsait araçlar** görünür; plaka/marka arama, vites ve yakıt filtresi, en yakına göre sıralama. Harita görünümünde konumum, araçların GPS konumu ve izlediğim yol; **Güzergâh oluştur** ile adres aranır veya haritaya dokunulur, yol çizilir ve kaydedilince yönetici haritasında kesikli yeşil çizgiyle görünür. (Web sürümü yol tarifi için açık OpenStreetMap servislerini kullanır: OSRM ve Nominatim. iOS sürümü Apple Haritalar'ı kullanır.)
- **Sade randevu:** tarih, saat, görev, yer → yönetici onayı. Onay ekranında personelin sicili görünür.
- **Sicil kayıtları:** kaza, trafik cezası, hasar, adli sicil, ehliyet. Kaza, adli sicil veya ehliyet kaydı eklenince personelin araç alması otomatik olarak yönetici onayına bağlanır; yönetici bunu kapatabilir.
- **Şifremi unuttum:** personel talep gönderir; yönetici *Onaylar* sayfasından yeni şifre üretip personele telefonla iletir.
- **Arşiv:** 30 günden eski kullanım kayıtları otomatik arşive taşınır (*Teslim kayıtları → Arşiv*).
- **Personel araç ekleyemez,** yalnızca düzenleme önerebilir (yönetici onaylar).
- **Kurallar:** 30 dk geç kalınan randevu = iptal + uyarı; 3 uyarı veya 1–2 puan = 3 gün yasak; 3 puan = yönetici kararı.
- **SOS:** 5 sn geri sayım → yöneticiye alarm + 112 arama ekranı.

## Mobil
- **PWA:** HTTPS ile açılınca "Yükle" düğmesi çıkar (Android); iPhone'da Paylaş → Ana Ekrana Ekle. İnternet kesilse de açılış ekranı yüklenir.
- **Mağaza uygulaması:** `mobile/` klasöründe Capacitor projesi (Android APK / iOS). Adımlar `mobile/README.md` dosyasında.
- Telefonda GPS, kamera ve NFC için **HTTPS** gerekir. Hızlı test için:
  ```bash
  cloudflared tunnel --url http://localhost:3000
  ```

> Sicil bilgileri kişisel veridir (KVKK). Yalnızca yetkili yöneticiler görür; kaydetmeden önce şirketinizin hukuki dayanağını netleştirin.
