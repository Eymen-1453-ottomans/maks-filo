# MAKS Filo – iOS uygulaması (SwiftUI, yerel uygulama)

**Tek uygulama: MAKS Filo.** Açılışta "Nasıl giriş yapmak istiyorsunuz?" diye sorar:

| Seçim | Kim kullanır | Sunucu kapısı |
|---|---|---|
| **Personel** | Sürücü / personel | `3000` |
| **Yönetici** | Filo yöneticisi | `3001` |

Paneller ayrıdır: personel kapısı (3000) yönetici girişini kabul etmez, yönetici kapısı (3001) personel girişini kabul etmez. Uygulama içinde iki ayrı oturum tutulur. Giriş ekranındaki "← Giriş türünü değiştir" ile seçime dönülür.

## Gerekenler
- Mac + Xcode 15 veya üstü (iOS 17 SDK)
- iPhone'da çalıştıracaksanız iOS 17+
- Homebrew (https://brew.sh)

## 1. Sunucuyu başlatın (Terminal sekmesi 1)
```bash
cd ~/Desktop/maks-filo
```
```bash
node server.js
```
Çıktıda iki adres görünür: personel `http://localhost:3000`, yönetici `http://localhost:3001`.
Doğrulama kodları (SMS / e-posta test modu) bu Terminal penceresinde ve yönetici panelinde görünür.

## 2. Xcode projesini oluşturun (Terminal sekmesi 2)
Eski bir `MAKSFilo.xcodeproj` varsa önce onu çöp kutusuna atın (eski sürümde iki ayrı uygulama vardı).
```bash
brew install xcodegen
```
```bash
cd ~/Desktop/maks-filo/ios
```
```bash
xcodegen
```
```bash
open MAKSFilo.xcodeproj
```

## 3. İmzalama (bir kerelik)
1. Xcode'da sol üstte **MAKSFilo** projesine, sonra **MAKSFilo** hedefine tıklayın.
2. **Signing & Capabilities** → **Team** → **Add an Account…** ile Apple ID'nizle giriş yapın → **(Personal Team)** seçin.
3. "Bundle identifier" hatası çıkarsa sonuna bir şey ekleyin, örneğin `tr.com.maks.filo.hamza`.

## 4. Simülatörde çalıştırın
Bir iPhone simülatörü seçip ▶ basın.
- **Personel** → T.C. `12345678950` · şifre `Maks2026!`
- **Yönetici** → `admin` · `Admin123!`
- Doğrulama denemesi: **Elif Şahin** (`44444444440` · `Maks2026!`) telefonu ve e-postası doğrulanmamış olarak gelir. "Kod gönder"e basın; kodu sunucu Terminal'inden veya Yönetici → Onaylar → "Doğrulama kodları" bölümünden okuyun.
- **Face ID:** Simülatör menüsü **Features → Face ID → Enrolled**. Girişten sonra "Face ID ile hızlı giriş açılsın mı?" sorusuna **Evet** deyin. Sonraki girişlerde "Face ID ile giriş" düğmesi çıkar; onaylamak için **Features → Face ID → Matching Face**.
- **Konum:** Simülatör menüsü **Features → Location → City Run / Freeway Drive**. Personel bir araç aldıysa yönetici haritasında araç hareket eder, GPS km artar.

## 5. Kendi iPhone'unuzda çalıştırın (aynı Wi-Fi – adres yazmadan)
Xcode derlerken bu Mac'in IP adresini uygulamaya otomatik yazar; telefon aynı Wi-Fi'deyse **sunucu adresi girmeniz gerekmez**. Uygulama ilk açılışta "yerel ağ" izni ister → **İzin Ver**. Mac'in IP adresi değişirse (modem yeniden başladı vb.) uygulamayı Xcode'dan bir kez daha yükleyin.

### Farklı ağdan bağlanmak için (isteğe bağlı)
Telefon Mac'teki `localhost`'a erişemez; sunucuya **https tünel** verin (Terminal sekmesi 3 ve 4):
```bash
brew install cloudflared
```
```bash
cloudflared tunnel --url http://localhost:3000
```
```bash
cloudflared tunnel --url http://localhost:3001
```
Her biri bir `https://…trycloudflare.com` adresi verir.
1. iPhone'u kabloyla bağlayın; iPhone'da **Ayarlar → Gizlilik ve Güvenlik → Geliştirici Modu**'nu açın.
2. Xcode'da cihaz olarak iPhone'unuzu seçip ▶ basın.
3. "Güvenilmeyen geliştirici" uyarısı çıkarsa: **Ayarlar → Genel → VPN ve Aygıt Yönetimi** → Apple ID → **Güven**.
4. Giriş ekranında **Sunucu adresi** bölümünü açın: Personel girişine 3000'in tünelini, Yönetici girişine 3001'in tünelini yazın.

## Özellikler
**Personel:** T.C. + şifre, **Face ID / Touch ID**, şifremi unuttum, **telefon ve e-posta doğrulama** (6 haneli kod, 60 sn bekleme, günde 5 kod, 5 deneme; doğrulanmadan araç alınamaz), MAKS Asistan tanıtımı, canlı plaka okuma, araç kartı, önceki kullanıcıyı puanlama, teslim alma ve iade:
- km, yakıt ve kontrol listesi
- **en az bir fotoğraf veya video** (zaman ve konum damgalı)
- **personel kartı QR / NFC doğrulaması**

Ayrıca:
- GPS takibi (arka planda da) ve otomatik km
- **yalnızca müsait araçlar**: arama, vites ve yakıt filtresi, en yakına göre sıralama
- **harita**: konumum, araçlar, izlediğim yol
- **güzergâh oluşturma**: Apple Haritalar yol tarifi; kaydedince yönetici haritasında görünür
- randevu, profil, **yapay zekâ asistanı** (✨ düğmesi), SOS

**Yönetici:** kullanıcı adı + şifre ve **Face ID / Touch ID** ile giriş. Ekranlar:
- genel bakış
- **canlı GPS haritası**: rota, personelin planladığı güzergâh (kesikli yeşil), sahte GPS
- filo ve araç detayı (araç kodu kaldırıldı)
- onaylar ve **doğrulama kodları (test modu)**
- personel: doğrulama durumu, **personel kartı** (QR paylaş/yazdır, NFC'ye yaz, yeni kart kodu) ve **personeli sil** (listede sola kaydırın veya profilin en altında)
- sicil, teslim kayıtları, SOS alarmı
- **yapay zekâ asistanı** (✨): günün özeti, muayenesi yaklaşanlar, kim hangi araçta…

Dil: Türkçe / English / العربية · Tema: açık / koyu / otomatik.

## Bilinmesi gerekenler
- **NFC:** Ücretsiz (Personal Team) hesapla NFC yetkisi verilemez. Ücretli Apple Developer hesabınız varsa `project.yml` içindeki NFC satırlarının başındaki `#` işaretlerini kaldırıp `xcodegen` komutunu yeniden çalıştırın (ya da Xcode'da **+ Capability → Near Field Communication Tag Reading** ekleyin). O zamana kadar kartın QR kodu ve elle kod girişi çalışır.
- **Yapay zekâ:** Sunucuda `ANTHROPIC_API_KEY` tanımlıysa yanıtları Claude üretir. Tanımlı değilse uygulama yerleşik özetle yanıt verir.
- Bu Swift kodu bu ortamda derlenmedi. Xcode'da derleme hatası görürseniz hata satırını bana gönderin.
