// MAKS Personel – ana sayfa, plaka okuma, araç kartı, puanlama, onay bekleme, düzenleme önerisi
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package tr.com.maks.filo.staff

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.PendingRating
import tr.com.maks.filo.core.PlateKey
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*
import tr.com.maks.filo.ui.Badge
import java.time.LocalDate

// MARK: - Durum şeridi (yasak / karar / uyarı)
@Composable
internal fun StaffStatusBanner(store: StaffStore) {
    val st = store.status ?: return
    when {
        !st.eligibility.ok && st.eligibility.reason == "ban" -> InfoStrip(Icons.Filled.Block,
            t("ban_title") + "\n" + t("ban_until", "date" to Fmt.dateTime(st.eligibility.until)) + "\n" + t("ban_r_" + (st.eligibility.banReason ?: "warnings")), Bad)
        !st.eligibility.ok -> InfoStrip(Icons.Filled.Schedule, t("decision_title") + "\n" + t("decision_text"), Warn)
        (st.warnings ?: 0) > 0 -> InfoStrip(Icons.Filled.Warning, t("warn_banner", "n" to "${st.warnings ?: 0}"), Warn)
    }
}

@Composable
internal fun StaffStatTile(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(Brand.copy(alpha = 0.08f)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

/** Yazılan metne göre plaka önerileri */
internal fun plateSuggestions(input: String, list: List<PlateKey>): List<PlateKey> {
    val q = input.uppercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
    if (q.isEmpty()) return emptyList()
    return list.filter { it.key.contains(q) && it.key != q }.take(5)
}

// MARK: - Ana sayfa
@Composable
internal fun StaffHomeTab(store: StaffStore, nav: StaffNav) {
    val scope = rememberCoroutineScope()
    var manualPlate by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var plates by remember { mutableStateOf<List<PlateKey>>(emptyList()) }
    LaunchedEffect(Unit) { store.loadHistory(); plates = store.plateList() }

    fun open(plate: String) {
        error = null
        scope.launch {
            try { nav.push(StaffVehicleDest(store.lookup(plate))) } catch (e: Exception) { error = e.message }
        }
    }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
        scope.launch { refreshing = true; try { store.refresh() } catch (_: Exception) {}; store.loadHistory(); refreshing = false }
    }, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(t("hello", "name" to (store.user?.name?.split(" ")?.firstOrNull() ?: "")), style = MaterialTheme.typography.headlineLarge)
            StaffStatusBanner(store)
            val a = store.active
            val v = a?.vehicle
            if (a != null && v != null) {
                CardBox(Modifier.border(BorderStroke(2.dp, InfoBlue), CardShape)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("my_car").uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Icon(Icons.Filled.MyLocation, null, tint = Ok, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("gps_on"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Ok)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlateView(v.plate)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("${v.brand} ${v.model}", fontWeight = FontWeight.Bold)
                            Text(t("since_t", "t" to Fmt.dateTime(a.startedAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StaffStatTile(t("pickup_km"), Fmt.km(a.startKm), Modifier.weight(1f))
                        StaffStatTile(t("gps_km"), Fmt.km1(store.gpsKm), Modifier.weight(1f))
                    }
                    Button(onClick = { nav.push(StaffWizardDest(v, "return", null)) }, modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null); Spacer(Modifier.width(8.dp)); Text(t("return_car"), fontWeight = FontWeight.Bold)
                    }
                }
            }
            // Plaka okut / yaz
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(BrandDark, Brand))).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (store.active == null) t("take_car") else t("view_other"), style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(t("scan_sub"), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
                Button(onClick = { error = null; showScanner = true }, modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                    Icon(Icons.Filled.CenterFocusStrong, null); Spacer(Modifier.width(8.dp)); Text(t("scan"), fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        TextField(manualPlate, { manualPlate = it.uppercase() }, singleLine = true, placeholder = { Text(t("manual_ph")) },
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                                focusedTextColor = Color.Black, unfocusedTextColor = Color.Black, focusedPlaceholderColor = Color.Gray, unfocusedPlaceholderColor = Color.Gray),
                            shape = RoundedCornerShape(10.dp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { if (manualPlate.isNotBlank()) open(manualPlate) }),
                            modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { open(manualPlate) }, enabled = manualPlate.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandDark, contentColor = Color.White)) { Text(t("find")) }
                }
                val sugg = plateSuggestions(manualPlate, plates)
                if (sugg.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        sugg.forEach { p -> Box(Modifier.clickable { manualPlate = p.plate; open(p.plate) }) { PlateView(p.plate) } }
                    }
                }
            }
            error?.let { InfoStrip(Icons.Filled.Error, it, Bad) }
            CardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.History, null); Spacer(Modifier.width(8.dp))
                    Text(t("recent"), style = MaterialTheme.typography.titleMedium)
                }
                if (store.history.isEmpty()) Text(t("no_history_s"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                store.history.forEach { h ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlateView(h.plate ?: "-")
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${h.brand ?: ""} ${h.model ?: ""}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text("${Fmt.dateTime(h.startedAt)} → ${if (h.endedAt == null) t("ongoing") else Fmt.dateTime(h.endedAt)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val e = h.endKm; val s = h.startKm
                        if (e != null && s != null) Text(Fmt.km(e - s), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(72.dp))   // AI düğmesi için boşluk
        }
    }

    if (showScanner) StaffPlateScanSheet(store, plates, onDismiss = { showScanner = false }) { plate -> showScanner = false; open(plate) }
}

// MARK: - Plaka okuma (canlı kamera + elle giriş)
@Composable
private fun StaffPlateScanSheet(store: StaffStore, initialPlates: List<PlateKey>, onDismiss: () -> Unit, onPlate: (String) -> Unit) {
    var plates by remember { mutableStateOf(initialPlates) }
    var manual by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (plates.isEmpty()) plates = store.plateList() }
    val keys = remember(plates) { plates.map { it.key } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("reading"), style = MaterialTheme.typography.titleLarge)
            StaffCameraScanner(StaffScanMode.TEXT, Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(16.dp))) { text ->
                val m = matchPlate(text, keys) ?: return@StaffCameraScanner false
                onPlate(plates.firstOrNull { it.key == m }?.plate ?: m)
                true
            }
            Text(t("reading2"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(manual, { manual = it.uppercase() }, singleLine = true, placeholder = { Text(t("type_plate")) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (manual.isNotBlank()) onPlate(manual) }),
                        modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onPlate(manual) }, enabled = manual.isNotBlank()) { Text(t("find")) }
            }
            val sugg = plateSuggestions(manual, plates)
            if (sugg.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    sugg.forEach { p -> Box(Modifier.clickable { onPlate(p.plate) }) { PlateView(p.plate) } }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(t("cancel")) }
        }
    }
}

// MARK: - Araç kartı
@Composable
internal fun StaffVehicleScreen(store: StaffStore, nav: StaffNav, initial: Vehicle) {
    val scope = rememberCoroutineScope()
    var vehicle by remember { mutableStateOf(initial) }
    var showRating by remember { mutableStateOf(false) }
    var pendingRequestId by remember { mutableStateOf<String?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { if (vehicle.pendingRating != null && store.active == null && store.eligible) showRating = true }

    fun begin(kind: String) {
        busy = true; error = null
        scope.launch {
            try {
                val r = store.startHandover(vehicle.id, kind)
                val rid = r.requestId
                val hid = r.id
                if (r.pendingApproval == true && rid != null) pendingRequestId = rid
                else if (hid != null) nav.push(StaffWizardDest(vehicle, kind, hid))
            } catch (e: Exception) { error = e.message }
            busy = false
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(vehicle.plate) },
            navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("back")) } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlateView(vehicle.plate, large = true)
                Text("${vehicle.brand} ${vehicle.model}", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(listOfNotNull(vehicle.year?.toString(), vehicle.fuelType?.let { t(it) }, vehicle.transmission?.let { t(it) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StatusBadge(vehicle.status)
            }
            val d = vehicle.inspectionDays
            if (d != null && d <= 30) {
                InfoStrip(Icons.Filled.Warning,
                    if (d < 0) t("insp_late") + " " + t("insp_late_t", "n" to "${-d}", "date" to Fmt.date(vehicle.inspectionDate))
                    else t("insp_soon") + " " + t("insp_soon_t", "n" to "$d", "date" to Fmt.date(vehicle.inspectionDate)),
                    if (d < 0) Bad else Warn)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StaffStatTile(t("last_km"), Fmt.km(vehicle.km), Modifier.weight(1f))
                StaffStatTile(t("fuel"), "%${(vehicle.fuelLevel ?: 0.0).toInt()}", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StaffStatTile(t("inspection"), Fmt.date(vehicle.inspectionDate), Modifier.weight(1f))
                StaffStatTile(t("insurance"), Fmt.date(vehicle.insuranceDate), Modifier.weight(1f))
            }
            error?.let { InfoStrip(Icons.Filled.Error, it, Bad) }

            // İşlem
            val act = store.active
            when {
                vehicle.inUseByMe == true -> Button(onClick = { nav.push(StaffWizardDest(vehicle, "return", null)) }, modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                    Icon(Icons.AutoMirrored.Filled.Undo, null); Spacer(Modifier.width(8.dp)); Text(t("return_car"), fontWeight = FontWeight.Bold)
                }
                vehicle.status == "musait" -> when {
                    act != null -> InfoStrip(Icons.Filled.Warning, t("has_car_t", "plate" to (act.vehicle?.plate ?: "")))
                    !store.eligible -> StaffStatusBanner(store)
                    else -> Button(onClick = { if (vehicle.pendingRating != null) showRating = true else begin("pickup") }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                        Icon(Icons.Filled.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text(t("start_pickup"), fontWeight = FontWeight.Bold)
                    }
                }
                else -> InfoStrip(Icons.Filled.Warning, if (vehicle.status == "bakimda") t("maint_t") else t("busy_t"), if (vehicle.status == "bakimda") Warn else Bad)
            }
            OutlinedButton(onClick = { showEdit = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.EditNote, null); Spacer(Modifier.width(8.dp)); Text(t("suggest_edit"))
            }
        }
    }

    val pr = vehicle.pendingRating
    if (showRating && pr != null) {
        StaffRatingSheet(store, pr, onDismiss = { showRating = false }) {
            showRating = false
            scope.launch { try { vehicle = store.lookup(vehicle.plate) } catch (_: Exception) {} }
        }
    }
    pendingRequestId?.let { rid ->
        StaffPendingApprovalDialog(store, rid) { approved ->
            pendingRequestId = null
            if (approved) begin("pickup")
        }
    }
    if (showEdit) StaffSuggestEditSheet(store, vehicle) { showEdit = false }
}

// MARK: - Puanlama (aracı önceki kullanan kişi)
@Composable
private fun StaffRatingSheet(store: StaffStore, pending: PendingRating, onDismiss: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var score by remember { mutableIntStateOf(0) }
    var comment by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(t("rate_title"), style = MaterialTheme.typography.titleLarge)
            Text(t("rate_text", "name" to (pending.userName ?: "-"), "time" to Fmt.dateTime(pending.returnedAt)), textAlign = TextAlign.Center)
            Text(t("rate_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 1..5) {
                        IconButton(onClick = { score = i }, modifier = Modifier.size(56.dp)) {
                            Icon(if (i <= score) Icons.Filled.Star else Icons.Filled.StarBorder, "$i",
                                tint = if (i <= score) Gold else MaterialTheme.colorScheme.outline, modifier = Modifier.size(44.dp))
                        }
                    }
                }
            }
            Text(if (score > 0) t("s$score") else " ", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(comment, { comment = it }, placeholder = { Text(t("rate_comment")) }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(onClick = {
                scope.launch {
                    busy = true; error = null
                    try { store.rate(pending.returnHandoverId, score, comment); onDone() } catch (e: Exception) { error = e.message }
                    busy = false
                }
            }, enabled = score > 0 && !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text(t("rate_send"), fontWeight = FontWeight.Bold) }
            TextButton(onClick = onDismiss) { Text(t("back")) }
        }
    }
}

// MARK: - Sicil nedeniyle yönetici onayı bekleniyor
@Composable
private fun StaffPendingApprovalDialog(store: StaffStore, requestId: String, onFinish: (Boolean) -> Unit) {
    var rejected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(requestId) {
        while (rejected == null) {
            delay(4000)
            val s = store.pickupStatus(requestId) ?: continue
            if (s.status == "approved") { onFinish(true); return@LaunchedEffect }
            if (s.status == "rejected") rejected = s.note ?: ""
        }
    }
    val r = rejected
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        icon = { Icon(if (r == null) Icons.Filled.HourglassTop else Icons.Filled.Cancel, null, tint = if (r == null) Gold else Bad, modifier = Modifier.size(48.dp)) },
        title = { Text(if (r == null) t("pending_title") else t("pending_rejected"), textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (r == null) {
                    Text(t("pending_text"), textAlign = TextAlign.Center)
                    CircularProgressIndicator()
                } else if (r.isNotEmpty()) Text("“$r”", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onFinish(false) }) { Text(if (r == null) t("cancel") else t("ok")) } },
    )
}

// MARK: - Araç bilgisi düzeltme önerisi (yönetici onayına gider)
@Composable
private fun StaffSuggestEditSheet(store: StaffStore, vehicle: Vehicle, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var km by remember { mutableStateOf("") }
    var changeInspection by remember { mutableStateOf(false) }
    var inspection by remember { mutableStateOf(Fmt.parse(vehicle.inspectionDate)?.toLocalDate() ?: LocalDate.now()) }
    var pickDate by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("req_form_edit", "plate" to vehicle.plate), style = MaterialTheme.typography.titleLarge)
            Text(t("req_note_edit"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(km, { v -> km = v.filter { it.isDigit() } }, singleLine = true, label = { Text(t("current_km") + " (${(vehicle.km ?: 0.0).toInt()})") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("insp_date"), modifier = Modifier.weight(1f))
                Switch(changeInspection, { changeInspection = it })
            }
            if (changeInspection) {
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text(Fmt.date(inspection.toString()))
                }
            }
            OutlinedTextField(notes, { notes = it }, label = { Text(t("notes")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
            if (sent) InfoStrip(Icons.Filled.CheckCircle, t("req_sent"), Ok)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(if (sent) t("ok") else t("cancel")) }
                if (!sent) Button(enabled = !busy, onClick = {
                    val data = mutableMapOf<String, Any?>()
                    km.toIntOrNull()?.let { data["km"] = it }
                    if (changeInspection) data["inspectionDate"] = inspection.toString()
                    if (notes.isNotBlank()) data["notes"] = notes
                    scope.launch {
                        busy = true; error = null
                        try { store.suggestEdit(vehicle.id, data); sent = true } catch (e: Exception) { error = e.message }
                        busy = false
                    }
                }, modifier = Modifier.weight(1f)) { Text(t("send_approval")) }
            }
        }
    }
    if (pickDate) StaffDatePickerDialog(inspection, null, null, onDismiss = { pickDate = false }) { inspection = it }
}
