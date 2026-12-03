// MAKS Personel – teslim alma / iade sihirbazı (km & yakıt → kontrol listesi → foto/video → QR / NFC doğrulama)
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package tr.com.maks.filo.staff

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tr.com.maks.filo.core.CompleteResp
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.cardCode
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*
import tr.com.maks.filo.ui.Badge
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val CHECKLIST = listOf("lights", "tires", "body", "glass", "interior", "docs", "spare", "kit", "extinguisher", "warning")
private val WIZARD_STEPS = listOf("w1", "w2", "w3", "w4")

private class StaffMediaItem(val isVideo: Boolean) {
    var thumb by mutableStateOf<Bitmap?>(null)
    var uploading by mutableStateOf(true)
    var serverId by mutableStateOf<String?>(null)
}

private fun round1(v: Double) = (v * 10).roundToInt() / 10.0
private fun parseKm(s: String) = s.trim().replace(",", ".").toDoubleOrNull()

@Composable
internal fun HandoverWizardScreen(store: StaffStore, vehicle: Vehicle, kind: String, initialHandoverId: String?, onClose: (completed: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var handoverId by rememberSaveable { mutableStateOf(initialHandoverId) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var km by rememberSaveable { mutableStateOf("") }
    var fuel by rememberSaveable { mutableFloatStateOf((vehicle.fuelLevel ?: 50.0).toFloat()) }
    val checklist = remember { mutableStateMapOf<String, Boolean>() }
    var notes by rememberSaveable { mutableStateOf("") }
    var needsMaintenance by rememberSaveable { mutableStateOf(false) }
    val media = remember { mutableStateListOf<StaffMediaItem>() }
    var verifyMethod by rememberSaveable { mutableStateOf<String?>(null) }
    var verifyCode by rememberSaveable { mutableStateOf("") }
    var manualCode by rememberSaveable { mutableStateOf("") }
    var showManual by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var done by rememberSaveable { mutableStateOf(false) }
    var showQR by remember { mutableStateOf(false) }
    var showCancel by remember { mutableStateOf(false) }
    var nfcWaiting by remember { mutableStateOf(false) }
    var kmEdited by rememberSaveable { mutableStateOf(false) }
    var result by remember { mutableStateOf<CompleteResp?>(null) }
    var captureUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCapture by remember { mutableStateOf<String?>(null) }

    // İadede: alış km + GPS ile gidilen km (0,1 km hassasiyet)
    val autoKm: Double? = run {
        val a = store.active
        if (kind != "return" || a == null) null
        else max(vehicle.km ?: 0.0, round1((a.startKm ?: vehicle.km ?: 0.0) + (store.gpsKm ?: 0.0)))
    }

    LaunchedEffect(Unit) {
        store.requestOnce()
        if (handoverId == null) {
            try {
                val r = store.startHandover(vehicle.id, kind)
                if (r.id != null) handoverId = r.id else error = t("pending_title")
            } catch (e: Exception) { error = e.message }
        }
        if (kind == "return") try { store.refresh() } catch (_: Exception) {}   // en güncel GPS km
    }

    fun upload(read: suspend () -> ByteArray?, mime: String) {
        val id = handoverId ?: run { error = t("conn_err"); return }
        val item = StaffMediaItem(!mime.startsWith("image"))
        media.add(item)
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { read() } ?: throw Exception(t("conn_err"))
                if (!item.isVideo) item.thumb = withContext(Dispatchers.Default) { thumbnail(bytes) }
                val r = store.uploadMedia(id, bytes, mime, vehicle.plate, kind)
                item.uploading = false; item.serverId = r.id
            } catch (e: Exception) {
                media.remove(item); error = e.message
            }
        }
    }
    fun fileBytes(uri: String?): suspend () -> ByteArray? = {
        uri?.let { u -> ctx.contentResolver.openInputStream(Uri.parse(u))?.use { it.readBytes() } }
    }

    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) upload(fileBytes(captureUri), "image/jpeg")
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        if (ok) upload(fileBytes(captureUri), "video/mp4")
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = ctx.contentResolver.getType(uri)?.takeIf { it.startsWith("image") } ?: "image/jpeg"
            upload({ ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }, mime)
        }
    }
    fun launchCapture(video: Boolean) {
        val uri = newCaptureUri(ctx, if (video) "mp4" else "jpg")
        captureUri = uri.toString()
        try { if (video) videoLauncher.launch(uri) else photoLauncher.launch(uri) } catch (e: Exception) { error = t("camera_unavailable") }
    }
    val cameraPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val p = pendingCapture; pendingCapture = null
        if (granted && p != null) launchCapture(p == "video") else if (!granted) error = t("camera_unavailable")
    }
    fun capture(video: Boolean) {
        error = null
        if (hasCameraPermission(ctx)) launchCapture(video)
        else { pendingCapture = if (video) "video" else "photo"; cameraPerm.launch(Manifest.permission.CAMERA) }
    }

    fun next() {
        error = null
        when (step) {
            0 -> {
                if (autoKm != null && !kmEdited) { step = 1; return }   // iade: km GPS ile otomatik
                val k = parseKm(km) ?: run { error = t("e_km_enter"); return }
                if (k < (vehicle.km ?: 0.0)) { error = t("e_km_low", "km" to "${(vehicle.km ?: 0.0).toInt()}"); return }
                step = 1
            }
            1 -> {
                val missing = CHECKLIST.filter { checklist[it] == null }
                if (missing.isNotEmpty()) { error = t("e_unmarked", "n" to "${missing.size}", "list" to missing.joinToString(", ") { t("ck_$it") }); return }
                if (checklist.values.contains(false) && notes.isBlank()) { error = t("e_note"); return }
                step = 2
            }
            2 -> {
                if (media.any { it.uploading }) { error = t("e_wait_upload"); return }
                // En az bir fotoğraf VEYA video zorunlu
                if (media.none { it.serverId != null }) { error = t("e_photo_req"); return }
                step = 3
            }
            else -> {
                val id = handoverId; val method = verifyMethod
                if (id == null || method == null) { error = t("e_verify"); return }
                busy = true
                scope.launch {
                    try {
                        val auto = kind == "return" && !kmEdited
                        result = store.complete(id, if (auto) null else (parseKm(km) ?: 0.0), fuel.roundToInt(),
                            checklist.toMap(), notes, method, verifyCode, needsMaintenance)
                        done = true
                    } catch (e: Exception) {
                        error = e.message; verifyMethod = null; verifyCode = ""
                    }
                    busy = false
                }
            }
        }
    }

    BackHandler {
        when {
            done -> onClose(true)
            step > 0 -> { step -= 1; error = null }
            else -> showCancel = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (kind == "pickup") t("pickup") else t("return_t")) },
                navigationIcon = { if (!done) IconButton(onClick = { showCancel = true }) { Icon(Icons.Filled.Close, t("cancel")) } },
            )
        },
    ) { pad ->
        if (done) {
            WizardSuccess(Modifier.padding(pad), vehicle, kind, result) { onClose(true) }
        } else {
            Column(
                Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).imePadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlateView(vehicle.plate)
                    Text("${vehicle.brand} ${vehicle.model}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WIZARD_STEPS.indices.forEach { i ->
                        Box(Modifier.weight(1f).height(5.dp).clip(CircleShape)
                            .background(if (i < step) Brand else if (i == step) Gold else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)))
                    }
                }
                Text(t("step_of", "n" to "${step + 1}", "total" to "${WIZARD_STEPS.size}", "name" to t(WIZARD_STEPS[step])).uppercase(),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)

                when (step) {
                    0 -> CardBox {
                        if (autoKm != null && !kmEdited) {
                            TripCard(store.gpsKm ?: 0.0, autoKm) { kmEdited = true; km = String.format(java.util.Locale.US, "%.1f", autoKm) }
                        } else {
                            Text(t("cur_km"), style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(km, { v -> km = v.filter { it.isDigit() || it == '.' || it == ',' } }, singleLine = true,
                                placeholder = { Text(t("last_rec", "km" to "${(vehicle.km ?: 0.0).toInt()}")) },
                                textStyle = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            Text(t("last_saved", "km" to Fmt.km(vehicle.km)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val a = store.active
                            val g = store.gpsKm
                            if (kind == "return" && a != null && g != null && g > 0) {
                                val suggested = ((a.startKm ?: 0.0) + g).roundToInt()
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(InfoBlue.copy(alpha = 0.1f)).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Map, null, tint = InfoBlue)
                                    Spacer(Modifier.width(8.dp))
                                    Text(t("gps_suggest", "km" to String.format(java.util.Locale.US, "%.1f", g), "total" to Fmt.km(suggested.toDouble())),
                                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    OutlinedButton(onClick = { km = max(suggested, (vehicle.km ?: 0.0).toInt()).toString() }) { Text(t("use_it")) }
                                }
                            }
                        }
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t("fuel_level"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text("%${fuel.roundToInt()}", style = MaterialTheme.typography.titleLarge)
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("E", fontWeight = FontWeight.Bold)
                                Slider(fuel, { fuel = (it / 5f).roundToInt() * 5f }, valueRange = 0f..100f, steps = 19, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                                Text("F", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    1 -> CardBox {
                        CHECKLIST.forEach { k ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t("ck_$k"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                SingleChoiceSegmentedButtonRow(Modifier.width(190.dp)) {
                                    SegmentedButton(selected = checklist[k] == true, onClick = { checklist[k] = true },
                                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Ok.copy(alpha = 0.22f)),
                                        label = { Text(t("ok"), maxLines = 1) })
                                    SegmentedButton(selected = checklist[k] == false, onClick = { checklist[k] = false },
                                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Bad.copy(alpha = 0.22f)),
                                        label = { Text(t("problem"), maxLines = 1) })
                                }
                            }
                            HorizontalDivider()
                        }
                        OutlinedButton(onClick = { CHECKLIST.forEach { checklist[it] = true } }) {
                            Icon(Icons.Filled.Check, null); Spacer(Modifier.width(6.dp)); Text(t("all_ok"))
                        }
                        OutlinedTextField(notes, { notes = it }, placeholder = { Text(t("notes_ph")) }, minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                        if (kind == "return") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t("needs_maint"), modifier = Modifier.weight(1f))
                                Switch(needsMaintenance, { needsMaintenance = it })
                            }
                        }
                    }
                    2 -> CardBox {
                        Text(t("media_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { capture(false) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Icon(Icons.Filled.CameraAlt, null); Spacer(Modifier.width(6.dp)); Text(t("take_photo"), maxLines = 1)
                            }
                            OutlinedButton(onClick = { capture(true) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Icon(Icons.Filled.Videocam, null); Spacer(Modifier.width(6.dp)); Text(t("take_video"), maxLines = 1)
                            }
                        }
                        OutlinedButton(onClick = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text(t("choose_photo"))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            media.forEach { m ->
                                Box(Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                                    val th = m.thumb
                                    if (th != null) Image(th.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else if (m.isVideo) Icon(Icons.Filled.Videocam, null, tint = Color.White)
                                    if (m.uploading) {
                                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.dp)
                                        }
                                    } else {
                                        Icon(Icons.Filled.CheckCircle, null, tint = Ok, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).background(Color.White, CircleShape))
                                    }
                                }
                            }
                        }
                    }
                    else -> CardBox {
                        Text(t("verify_hint"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val m = verifyMethod
                        if (m != null) {
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ok.copy(alpha = 0.12f)).padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Verified, null, tint = Ok, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(t("verified_ok"), fontWeight = FontWeight.Bold)
                                    Text(t("verified_with", "m" to t("m_$m")), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        } else {
                            Button(onClick = { error = null; showQR = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                                Icon(Icons.Filled.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text(t("scan_qr"), fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = {
                                error = null
                                when {
                                    !StaffNfc.supported(ctx) -> error = t("nfc_unsupported")
                                    !StaffNfc.enabled(ctx) -> try { ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } catch (_: Exception) { error = t("nfc_unsupported") }
                                    else -> nfcWaiting = true
                                }
                            }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                                Icon(Icons.Filled.Nfc, null); Spacer(Modifier.width(8.dp)); Text(t("tap_nfc"), fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { showManual = !showManual }) {
                                Text(t("enter_code")); Icon(if (showManual) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                            }
                            if (showManual) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(manualCode, { manualCode = it.uppercase() }, singleLine = true, placeholder = { Text(t("code_ph")) },
                                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.weight(1f),
                                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii))
                                    Spacer(Modifier.width(8.dp))
                                    Button(onClick = { val c = cardCode(manualCode); if (c.length >= 6) { verifyMethod = "code"; verifyCode = c } }) { Text(t("ok")) }
                                }
                            }
                        }
                    }
                }

                error?.let { InfoStrip(Icons.Filled.Error, it, Bad) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (step > 0) OutlinedButton(onClick = { step -= 1; error = null }, modifier = Modifier.weight(1f).height(50.dp)) { Text(t("back")) }
                    val last = step == WIZARD_STEPS.size - 1
                    Button(onClick = { next() }, enabled = !busy && !(last && verifyMethod == null),
                        colors = if (last) ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black) else ButtonDefaults.buttonColors(),
                        modifier = Modifier.weight(1f).height(50.dp)) {
                        if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                        Text(if (last) t("complete") else t("continue"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showCancel) {
        AlertDialog(onDismissRequest = { showCancel = false },
            title = { Text(t("cancel_q")) },
            confirmButton = {
                TextButton(onClick = {
                    showCancel = false
                    scope.launch { handoverId?.let { store.cancelHandover(it) }; onClose(false) }
                }) { Text(t("cancel_appt"), color = Bad) }
            },
            dismissButton = { TextButton(onClick = { showCancel = false }) { Text(t("back")) } })
    }

    if (showQR) {
        ModalBottomSheet(onDismissRequest = { showQR = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("scan_qr"), style = MaterialTheme.typography.titleLarge)
                StaffCameraScanner(StaffScanMode.QR, Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(16.dp))) { value ->
                    if (!value.uppercase().startsWith("MAKS-P:") && cardCode(value).length < 6) return@StaffCameraScanner false
                    verifyMethod = "qr"; verifyCode = cardCode(value); showQR = false
                    true
                }
                Text(t("qr_wait"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showQR = false }, modifier = Modifier.align(Alignment.End)) { Text(t("cancel")) }
            }
        }
    }

    if (nfcWaiting) {
        val activity = remember(ctx) { ctx.findActivity() }
        DisposableEffect(activity) {
            if (activity == null) { nfcWaiting = false; error = t("nfc_unsupported") }
            else StaffNfc.start(activity) { value ->
                nfcWaiting = false
                if (value != null && cardCode(value).isNotEmpty()) { verifyMethod = "nfc"; verifyCode = cardCode(value) } else error = t("qr_none")
            }
            onDispose { activity?.let { StaffNfc.stop(it) } }
        }
        AlertDialog(onDismissRequest = { nfcWaiting = false },
            icon = { Icon(Icons.Filled.Nfc, null) },
            title = { Text(t("tap_nfc")) },
            text = { Text(t("nfc_wait")) },
            confirmButton = { TextButton(onClick = { nfcWaiting = false }) { Text(t("cancel")) } })
    }
}

@Composable
private fun TripCard(gpsKm: Double, autoKm: Double, onEdit: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.copy(alpha = 0.10f))
            .border(BorderStroke(1.5.dp, Brand.copy(alpha = 0.5f)), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Map, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(t("trip_km"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        Text(Fmt.km1(gpsKm), fontSize = 38.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
        Text(t("trip_auto", "km" to Fmt.km1(autoKm)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            Icon(Icons.Filled.Edit, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("edit_km"))
        }
    }
}

@Composable
private fun WizardSuccess(modifier: Modifier, vehicle: Vehicle, kind: String, result: CompleteResp?, onHome: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Spacer(Modifier.height(24.dp))
        Icon(Icons.Filled.CheckCircle, null, tint = Ok, modifier = Modifier.size(96.dp))
        Text(if (kind == "pickup") t("done_pickup") else t("done_return"), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        PlateView(vehicle.plate, large = true)
        Text(if (kind == "pickup") t("done_pickup_t") else t("done_return_t"), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val trip = result?.tripKm
        if (kind == "return" && trip != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brand.copy(alpha = 0.10f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("trip_km"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(Fmt.km1(trip), fontSize = 40.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                result?.km?.let { Text("${t("km")}: ${Fmt.km1(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onHome, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(t("back_home"), fontWeight = FontWeight.Bold) }
    }
}

// MARK: - Yardımcılar
private fun newCaptureUri(c: Context, ext: String): Uri {
    val dir = File(c.cacheDir, "captures").apply { mkdirs() }
    val f = File(dir, "cap_${System.currentTimeMillis()}.$ext")
    return FileProvider.getUriForFile(c, c.packageName + ".files", f)
}

private fun exifRotation(data: ByteArray): Float = try {
    when (ExifInterface(ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
} catch (e: Exception) { 0f }

/** Önizleme için küçük resim */
private fun thumbnail(data: ByteArray): Bitmap? = try {
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, b)
    var s = 1
    while (max(b.outWidth, b.outHeight) / (s * 2) >= 240) s *= 2
    val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = s })
    val r = exifRotation(data)
    if (bmp != null && r != 0f) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(r) }, true) else bmp
} catch (e: Throwable) { null }

/** Fotoğrafın altına plaka, tarih, konum ve ad damgası basar (iOS stampPhoto karşılığı) – JPEG döner */
internal fun stampPhoto(data: ByteArray, lines: List<String>): ByteArray = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) data
    else {
        val maxSide = 1920
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val src = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
        if (src == null) data
        else {
            val scale = min(1f, maxSide.toFloat() / max(src.width, src.height))
            val m = Matrix().apply { postRotate(exifRotation(data)); postScale(scale, scale) }
            val t0 = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            val bmp = if (t0.isMutable) t0 else t0.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(bmp)
            val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
            val fs = max(16f, w / 45f)
            val boxH = fs * 1.35f * lines.size + fs
            val fill = Paint().apply { color = android.graphics.Color.argb(184, 5, 51, 26); style = Paint.Style.FILL }
            c.drawRect(0f, h - boxH, w, h, fill)
            fill.color = android.graphics.Color.rgb(212, 166, 41)
            c.drawRect(0f, h - boxH, 6f, h, fill)
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE; textSize = fs; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            lines.forEachIndexed { i, l ->
                // drawText y = taban çizgisi
                c.drawText(l, fs * 0.8f, h - boxH + fs * 0.5f + fs * 1.3f * i - tp.ascent(), tp)
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    }
} catch (e: Throwable) { data }
