# MAKS Filo – Mobil uygulama

Personel uygulaması iki yolla telefona kurulur.

## 1) En kolay yol: "Ana ekrana ekle" (PWA)
Sunucu HTTPS ile yayındayken telefonda adresi açın:
- **Android (Chrome):** uygulama içindeki **Yükle** düğmesi veya menü → *Uygulamayı yükle*.
- **iPhone (Safari):** Paylaş → *Ana Ekrana Ekle*.

Uygulama kendi simgesiyle, tam ekran açılır. İnternet kesilse de açılış ekranı yüklenir.
**NFC ile doğrulama** yalnızca Android + Chrome'da çalışır. QR kod her telefonda çalışır.

## 2) Mağaza uygulaması (Android APK / iOS) – Capacitor
Gereken: Node.js 18+, Android Studio (Android için), Xcode (iOS için, Mac gerekir).

1. `capacitor.config.json` içindeki `"url": "https://SUNUCU-ADRESINIZ"` satırına kendi HTTPS adresinizi yazın.
2. Bu klasörde bağımlılıkları kurun:
   ```bash
   npm install
   ```
3. Android projesini oluşturup Android Studio'da açın:
   ```bash
   npm run android
   ```
4. `android/app/src/main/AndroidManifest.xml` dosyasına izinleri ekleyin:
   ```xml
   <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
   <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
   <uses-permission android:name="android.permission.CAMERA" />
   ```
5. Android Studio'da **Build → Build APK(s)** ile APK üretin.

iOS için `npm run ios`. Xcode'da `Info.plist` dosyasına konum ve kamera açıklamalarını ekleyin:
- `NSLocationWhenInUseUsageDescription`
- `NSCameraUsageDescription`

> Not: Android WebView Web NFC'yi desteklemez. Mağaza uygulamasında NFC için bir Capacitor NFC eklentisi gerekir. QR doğrulama ve elle kod girişi her yerde çalışır.
