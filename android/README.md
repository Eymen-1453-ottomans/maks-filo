# MAKS Filo – Android uygulaması (Kotlin + Jetpack Compose, Material 3)

iOS uygulamasının Android karşılığı. **Tek uygulama**, açılışta "Personel mi, Yönetici mi?" diye sorar.
Personel 3000, yönetici 3001 portuna bağlanır; paneller ayrıdır.

## Gerekenler
- **Android Studio** (ücretsiz): https://developer.android.com/studio
- Android telefon (Android 8.0 ve üstü) veya Android Studio'daki emülatör
- Sunucu aynı bilgisayarda çalışıyor olmalı:
```bash
cd ~/Desktop/maks-filo
```
```bash
node server.js
```

## 1. Projeyi açın
1. Android Studio'yu açın → **Open** → `maks-filo/android` klasörünü seçin.
2. İlk açılışta Android Studio gerekli parçaları (Gradle, Android SDK) kendisi indirir; lisans sorarsa **Accept** deyin. Birkaç dakika sürebilir.
3. Alttaki "Gradle sync" bitene kadar bekleyin.

## 2. Telefona yükleyin (kabloyla)
1. Telefonda **Ayarlar → Telefon hakkında → Yapım numarası**'na 7 kez dokunun (Geliştirici seçenekleri açılır).
2. **Ayarlar → Sistem → Geliştirici seçenekleri → USB hata ayıklama**'yı açın.
3. Telefonu kabloyla bağlayın, telefondaki "USB hata ayıklamaya izin verilsin mi?" sorusuna **İzin ver** deyin.
4. Android Studio'da üstte telefonunuzu seçin, yeşil ▶ (Run) düğmesine basın.

**Sunucu adresi yazmanız gerekmez:** derleme sırasında bilgisayarın IP adresi uygulamaya yazılır; ayrıca uygulama aynı Wi-Fi'deki sunucuyu kendisi bulur (Bonjour / NSD). Emülatörde bilgisayar otomatik olarak `10.0.2.2` adresinden bulunur.

## 3. APK dosyası oluşturup başkalarına göndermek
Android'de iPhone'daki gibi kısıtlama yoktur: APK dosyasını WhatsApp, e-posta veya Google Drive ile gönderebilirsiniz.
1. Android Studio menüsü: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**
2. Bitince sağ altta **locate**'e tıklayın: `app/build/outputs/apk/debug/app-debug.apk`
3. Dosyayı telefona gönderin, açın, "bilinmeyen kaynaklardan yüklemeye izin ver" sorusuna izin verin.

Terminal ile isterseniz (Android Studio bir kez açılıp SDK kurulduktan sonra):
```bash
cd ~/Desktop/maks-filo/android
```
```bash
./gradlew assembleDebug
```

> Başka telefonların sunucuya bağlanabilmesi için o telefonların da sunucunun çalıştığı bilgisayarla **aynı Wi-Fi**'de olması gerekir.

## Özellikler
**Personel:** T.C. + şifre, **parmak izi / yüz ile giriş**, şifremi unuttum, telefon ve e-posta doğrulama, plaka okuma (kamera + ML Kit), teslim alma / iade:
- iadede **GPS ile gidilen km otomatik** yazılır (0,1 km bile)
- en az bir foto veya video (zaman + konum damgalı)
- **personel kartı QR / NFC** doğrulama

Ayrıca: arka planda GPS takibi, yalnızca müsait araçlar, arama ve filtre, harita, güzergâh oluşturma, randevu, profil, yapay zekâ asistanı, SOS (5 sn → yöneticiye alarm + 112).

**Yönetici:** kullanıcı adı + şifre, parmak izi ile giriş. Ekranlar:
- canlı akış ve GPS haritası (rota, planlanan güzergâhlar, sahte GPS)
- filo, MTV, onaylar, doğrulama kodları (test modu)
- personel: personel kartı QR paylaş, NFC'ye yaz, yeni kart; personel silme
- teslim kayıtları, yapay zekâ asistanı
- SOS alarmı: konum **Google Haritalar**'da açılır

**NFC:** Android'de ücretli hesap gerekmez; NFC'li telefonlarda kart okuma ve yazma çalışır.

**Harita:** Uygulama içi haritalar OpenStreetMap (anahtar gerektirmez). SOS konumu Google Haritalar'da açılır. Uygulama içinde de Google haritası isterseniz bir Google Maps API anahtarı gerekir.

> Bu kod bu ortamda derlenemedi (Android SDK kurulamadı). Android Studio derleme hatası gösterirse hata satırını gönderin.
