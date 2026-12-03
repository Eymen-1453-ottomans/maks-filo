// MAKS Personel – canlı kamera tarayıcı (plaka metni / QR) ve NFC kart okuma
package tr.com.maks.filo.staff

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.InfoStrip
import java.nio.charset.Charset
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal enum class StaffScanMode { TEXT, QR }

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

internal fun hasCameraPermission(c: Context) =
    ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Canlı kamera: her karede metin (plaka) veya QR arar.
 * onValue true dönerse tarama durur (eşleşme bulundu).
 */
@Composable
internal fun StaffCameraScanner(mode: StaffScanMode, modifier: Modifier = Modifier, onValue: (String) -> Boolean) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasCameraPermission(ctx)) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    if (!granted) {
        Box(modifier) { if (asked) InfoStrip(Icons.Filled.CameraAlt, t("scanner_unavailable")) }
        return
    }
    CameraPreviewAnalyzer(mode, modifier, onValue)
}

@Composable
private fun CameraPreviewAnalyzer(mode: StaffScanMode, modifier: Modifier, onValue: (String) -> Boolean) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val current by rememberUpdatedState(onValue)
    DisposableEffect(owner, mode) {
        val done = AtomicBoolean(false)
        val busy = AtomicBoolean(false)
        val executor = Executors.newSingleThreadExecutor()
        val textRec = if (mode == StaffScanMode.TEXT) TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) else null
        val qrRec = if (mode == StaffScanMode.QR)
            BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()) else null
        val future = ProcessCameraProvider.getInstance(ctx)
        val deliver: (List<String>) -> Unit = { values ->
            if (!done.get()) for (v in values) { if (v.isNotBlank() && current(v)) { done.set(true); break } }
        }
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy -> analyzeFrame(proxy, done, busy, textRec, qrRec, deliver) }
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            done.set(true)
            try { if (future.isDone) future.get().unbindAll() } catch (_: Exception) {}
            textRec?.close(); qrRec?.close()
            executor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun analyzeFrame(
    proxy: ImageProxy, done: AtomicBoolean, busy: AtomicBoolean,
    textRec: com.google.mlkit.vision.text.TextRecognizer?, qrRec: com.google.mlkit.vision.barcode.BarcodeScanner?,
    deliver: (List<String>) -> Unit,
) {
    val media = proxy.image
    if (media == null || done.get() || busy.get()) { proxy.close(); return }
    busy.set(true)
    val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
    try {
        when {
            textRec != null -> textRec.process(input)
                .addOnSuccessListener { r -> deliver(listOf(r.text) + r.textBlocks.flatMap { b -> b.lines.map { it.text } }) }
                .addOnCompleteListener { busy.set(false); proxy.close() }
            qrRec != null -> qrRec.process(input)
                .addOnSuccessListener { list -> deliver(list.mapNotNull { it.rawValue }) }
                .addOnCompleteListener { busy.set(false); proxy.close() }
            else -> { busy.set(false); proxy.close() }
        }
    } catch (e: Exception) { busy.set(false); proxy.close() }
}

/** Kameradan okunan metinden plaka anahtarını bulur (keys: sunucudaki plateKey listesi, ör. "34ABC123") */
internal fun matchPlate(text: String, keys: List<String>): String? {
    val k = text.uppercase(java.util.Locale.ROOT).replace('İ', 'I').filter { it in 'A'..'Z' || it in '0'..'9' }
    if (k.length < 5) return null
    return keys.filter { it.isNotEmpty() && k.contains(it) }.maxByOrNull { it.length }
}

// MARK: - NFC (personel kartı – NDEF metin kaydı)
internal object StaffNfc {
    fun adapter(c: Context): NfcAdapter? = NfcAdapter.getDefaultAdapter(c)
    fun supported(c: Context) = adapter(c) != null
    fun enabled(c: Context) = adapter(c)?.isEnabled == true

    /** Okuyucu modunu başlatır; ilk okunan değer (veya null) ana iş parçacığında bildirilir */
    fun start(activity: Activity, onValue: (String?) -> Unit) {
        val a = adapter(activity) ?: return onValue(null)
        val delivered = AtomicBoolean(false)
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        a.enableReaderMode(activity, { tag ->
            val v = readTag(tag)
            if (delivered.compareAndSet(false, true)) activity.runOnUiThread { onValue(v) }
        }, flags, null)
    }
    fun stop(activity: Activity) { try { adapter(activity)?.disableReaderMode(activity) } catch (_: Exception) {} }

    private fun readTag(tag: Tag): String? {
        val ndef = Ndef.get(tag) ?: return null
        return try {
            ndef.connect()
            val msg = ndef.ndefMessage ?: ndef.cachedNdefMessage
            msg?.records?.firstNotNullOfOrNull { decode(it) }
        } catch (e: Exception) {
            try { ndef.cachedNdefMessage?.records?.firstNotNullOfOrNull { decode(it) } } catch (_: Exception) { null }
        } finally { try { ndef.close() } catch (_: Exception) {} }
    }
    private fun decode(r: NdefRecord): String? {
        val p = r.payload ?: return null
        if (r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) && p.isNotEmpty()) {
            val status = p[0].toInt()
            val utf16 = (status and 0x80) != 0
            val langLen = status and 0x3F
            if (p.size <= 1 + langLen) return null
            return String(p, 1 + langLen, p.size - 1 - langLen, if (utf16) Charsets.UTF_16 else Charsets.UTF_8).trim()
        }
        if (r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_URI)) return r.toUri()?.toString()
        if (r.tnf == NdefRecord.TNF_ABSOLUTE_URI) return r.toUri()?.toString()
        return String(p, Charset.forName("UTF-8")).trim().takeIf { it.isNotEmpty() }
    }
}
