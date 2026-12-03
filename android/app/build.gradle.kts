import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Derlemeyi yapan bilgisayarın yerel IP adresi → uygulama sunucuyu adres sormadan bulur
fun buildHost(): String {
    try {
        for (ni in Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
            for (addr in Collections.list(ni.inetAddresses)) {
                if (addr is Inet4Address && addr.isSiteLocalAddress) return addr.hostAddress ?: ""
            }
        }
    } catch (e: Exception) { }
    return ""
}

android {
    namespace = "tr.com.maks.filo"
    compileSdk = 35
    defaultConfig {
        applicationId = "tr.com.maks.filo"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.1"
        buildConfigField("String", "BUILD_HOST", "\"${buildHost()}\"")
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Kolay deneme için release de debug anahtarıyla imzalanır (mağaza için kendi anahtarınızı kullanın)
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    // Harita (anahtar gerektirmez) – SOS konumu Google Haritalar'da açılır
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // Konum
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // Kamera + plaka okuma (metin) + QR okuma
    implementation("androidx.camera:camera-core:1.4.0")
    implementation("androidx.camera:camera-camera2:1.4.0")
    implementation("androidx.camera:camera-lifecycle:1.4.0")
    implementation("androidx.camera:camera-view:1.4.0")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // QR üretme
    implementation("com.google.zxing:core:3.5.3")
    // Parmak izi / yüz ile giriş + şifreli saklama
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.appcompat:appcompat:1.7.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
