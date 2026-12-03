// MAKS Personel – Randevu, Profil, Ayarlar, şifre değiştirme, tarih / saat seçiciler
@file:OptIn(ExperimentalMaterial3Api::class)

package tr.com.maks.filo.staff

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tr.com.maks.filo.LocalAppState
import tr.com.maks.filo.core.Appointment
import tr.com.maks.filo.core.Biometric
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.MyRatings
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*
import tr.com.maks.filo.ui.Badge
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

private fun staffApptColor(s: String): Color = when (s) {
    "pending" -> Warn; "approved" -> Ok; "rejected", "no_show" -> Bad; "used" -> InfoBlue; else -> Color.Gray
}

// MARK: - Randevu (yönetici onaylı, sade)
@Composable
internal fun StaffAppointmentsTab(store: StaffStore) {
    val scope = rememberCoroutineScope()
    var showNew by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { store.loadAppointments() }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { scope.launch { refreshing = true; store.loadAppointments(); refreshing = false } },
        modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                CardBox {
                    StaffStatusBanner(store)
                    Button(onClick = { showNew = true }, enabled = store.eligible, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                        Icon(Icons.Filled.AddCircle, null); Spacer(Modifier.width(8.dp)); Text(t("new_appt"), fontWeight = FontWeight.Bold)
                    }
                    Text(t("max7") + " " + t("late_rule"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { SectionTitle(t("my_appts")) }
            error?.let { e -> item { InfoStrip(Icons.Filled.Error, e, Bad) } }
            if (store.appointments.isEmpty()) item { Text(t("no_appts"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(store.appointments, key = { it.id }) { r ->
                StaffAppointmentCard(r) {
                    scope.launch { error = null; try { store.cancelAppointment(r.id) } catch (e: Exception) { error = e.message } }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
    if (showNew) StaffNewAppointmentSheet(store) { showNew = false }
}

@Composable
private fun StaffAppointmentCard(r: Appointment, onCancel: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Schedule, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("${Fmt.date(r.date)} · ${r.start}–${r.end}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Badge(t("st_" + r.status), staffApptColor(r.status))
        }
        r.purpose?.let { Text("${t("purpose")}: $it", style = MaterialTheme.typography.bodyMedium) }
        r.destination?.takeIf { it.isNotEmpty() }?.let { Text("${t("destination")}: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        r.vehicle?.let { v ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("assigned") + ":", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                PlateView(v.plate)
                Text("${v.brand ?: ""} ${v.model ?: ""}", style = MaterialTheme.typography.bodySmall)
            }
        }
        r.adminNote?.takeIf { it.isNotEmpty() }?.let { Text("${t("admin_note")}: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (r.status == "pending" || r.status == "approved") {
            TextButton(onClick = { confirm = true }, colors = ButtonDefaults.textButtonColors(contentColor = Bad)) {
                Icon(Icons.Filled.Cancel, null); Spacer(Modifier.width(6.dp)); Text(t("cancel_appt"))
            }
        }
    }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false }, title = { Text(t("cancel_q")) },
            confirmButton = { TextButton(onClick = { confirm = false; onCancel() }) { Text(t("cancel_appt"), color = Bad) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(t("back")) } })
    }
}

@Composable
private fun StaffNewAppointmentSheet(store: StaffStore, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(LocalDate.now().plusDays(1)) }
    var start by remember { mutableStateOf(LocalTime.of(9, 0)) }
    var end by remember { mutableStateOf(LocalTime.of(12, 0)) }
    var purpose by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf("") }   // "date" | "start" | "end"
    fun hm(x: LocalTime) = String.format(java.util.Locale.US, "%02d:%02d", x.hour, x.minute)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("new_appt"), style = MaterialTheme.typography.titleLarge)
            StaffPickerRow(Icons.Filled.CalendarMonth, t("date"), Fmt.date(date.toString())) { pick = "date" }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { StaffPickerRow(Icons.Filled.Schedule, t("start"), hm(start)) { pick = "start" } }
                Box(Modifier.weight(1f)) { StaffPickerRow(Icons.Filled.Schedule, t("end"), hm(end)) { pick = "end" } }
            }
            OutlinedTextField(purpose, { purpose = it }, label = { Text(t("purpose")) }, placeholder = { Text(t("purpose_ph")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(destination, { destination = it }, label = { Text(t("destination")) }, placeholder = { Text(t("dest_ph")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(t("max7"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(t("cancel")) }
                Button(enabled = purpose.isNotBlank() && !busy, onClick = {
                    scope.launch {
                        busy = true; error = null
                        try { store.createAppointment(date, start, end, purpose, destination); onDismiss() } catch (e: Exception) { error = e.message }
                        busy = false
                    }
                }, modifier = Modifier.weight(1f)) { Text(t("send_request")) }
            }
        }
    }
    when (pick) {
        "date" -> StaffDatePickerDialog(date, LocalDate.now(), LocalDate.now().plusDays(7), onDismiss = { pick = "" }) { date = it }
        "start" -> StaffTimePickerDialog(start, onDismiss = { pick = "" }) { start = it }
        "end" -> StaffTimePickerDialog(end, onDismiss = { pick = "" }) { end = it }
    }
}

@Composable
private fun StaffPickerRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
        }
    }
}

// MARK: - Tarih / saat seçiciler
private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun utcMillisToDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
internal fun StaffDatePickerDialog(initial: LocalDate, minDate: LocalDate?, maxDate: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toUtcMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val d = utcMillisToDate(utcTimeMillis)
                return (minDate == null || !d.isBefore(minDate)) && (maxDate == null || !d.isAfter(maxDate))
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { onPick(utcMillisToDate(it)) }; onDismiss() }) { Text(t("ok")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("cancel")) } },
    ) { DatePicker(state) }
}

@Composable
internal fun StaffTimePickerDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text(t("ok")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("cancel")) } },
        text = { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { TimePicker(state) } },
    )
}

// MARK: - Profil
@Composable
internal fun StaffProfileTab(store: StaffStore, nav: StaffNav) {
    val scope = rememberCoroutineScope()
    var ratings by remember { mutableStateOf<MyRatings?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ratings = store.myRatings() }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
        scope.launch { refreshing = true; try { store.refresh() } catch (_: Exception) {}; ratings = store.myRatings(); refreshing = false }
    }, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            store.user?.let { u ->
                CardBox {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(60.dp).clip(CircleShape).background(Brand), contentAlignment = Alignment.Center) {
                            Text(initials(u.name), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(u.name, style = MaterialTheme.typography.titleLarge)
                            u.department?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Text("${u.phone ?: ""} · ${u.email ?: ""}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    StaffStatusBanner(store)
                }
            }
            CardBox {
                Text(t("my_rating"), style = MaterialTheme.typography.titleMedium)
                val r = store.status?.rating
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r?.avg?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—", fontSize = 40.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Stars(r?.avg ?: 0.0, 22.dp)
                        Text(if ((r?.count ?: 0) > 0) t("n_ratings", "n" to "${r?.count ?: 0}") else t("no_rating_yet"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            CardBox {
                Text(t("my_warnings"), style = MaterialTheme.typography.titleMedium)
                val w = store.status?.warnings ?: 0
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 1..3) Box(Modifier.width(34.dp).height(10.dp).clip(CircleShape).background(if (i <= w) Bad else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)))
                    Spacer(Modifier.weight(1f))
                    Text("$w/3", fontWeight = FontWeight.Bold)
                }
            }
            CardBox {
                Text(t("rules_t"), style = MaterialTheme.typography.titleMedium)
                listOf("rule1", "rule2", "rule3", "rule4").forEach { k ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t(k), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            CardBox {
                Text(t("received"), style = MaterialTheme.typography.titleMedium)
                val list = ratings?.list.orEmpty()
                if (list.isEmpty()) Text(t("no_rating_yet"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.forEach { x ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Stars(x.score.toDouble())
                            Spacer(Modifier.weight(1f))
                            Text(Fmt.date(x.ts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        x.comment?.takeIf { it.isNotEmpty() }?.let { Text("“$it”", style = MaterialTheme.typography.bodyMedium) }
                    }
                    HorizontalDivider()
                }
            }
            OutlinedCard(onClick = { nav.push(StaffSettingsDest) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Settings, null); Spacer(Modifier.width(12.dp))
                    Text(t("settings_t"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }
}

// MARK: - Ayarlar
@Composable
internal fun StaffSettingsScreen(store: StaffStore, nav: StaffNav, onSwitchRole: () -> Unit) {
    val app = LocalAppState.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPw by remember { mutableStateOf(false) }
    var showVerify by remember { mutableStateOf(false) }
    var locGranted by remember { mutableStateOf(hasLocationPermission(ctx)) }
    var locAsked by remember { mutableStateOf(false) }
    var bioOn by remember { mutableStateOf(Biometric.enabled("staff")) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locGranted = hasLocationPermission(ctx); locAsked = true
        store.updateTracking(); store.requestOnce()
    }
    val u = store.user

    Scaffold(topBar = {
        TopAppBar(title = { Text(t("settings_t")) },
            navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("back")) } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CardBox {
                Text(t("appearance"), style = MaterialTheme.typography.titleMedium)
                val themes = listOf("light" to "☀️ " + t("th_light"), "dark" to "🌙 " + t("th_dark"), "auto" to "🌓 " + t("th_auto"))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    themes.forEachIndexed { i, (k, label) ->
                        SegmentedButton(selected = app.theme == k, onClick = { app.setThemeMode(k) }, shape = SegmentedButtonDefaults.itemShape(i, themes.size),
                            label = { Text(label, maxLines = 1) })
                    }
                }
                Text(t("language"), style = MaterialTheme.typography.labelLarge)
                val langs = listOf("tr" to "Türkçe", "en" to "English", "ar" to "العربية")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    langs.forEachIndexed { i, (k, label) ->
                        SegmentedButton(selected = app.lang == k, onClick = { if (app.lang != k) app.setLanguage(k) }, shape = SegmentedButtonDefaults.itemShape(i, langs.size),
                            label = { Text(label, maxLines = 1) })
                    }
                }
            }
            CardBox {
                Text(t("location_perm"), style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when { locGranted -> t("perm_granted"); locAsked -> t("perm_denied"); else -> t("perm_prompt") },
                        color = if (locGranted) Ok else Warn, modifier = Modifier.weight(1f))
                    if (!locGranted) TextButton(onClick = {
                        permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }) { Text(t("ask_perm")) }
                }
                OutlinedButton(onClick = {
                    try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) } catch (_: Exception) {}
                }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(6.dp)); Text(t("settings")) }
            }
            CardBox {
                Text(t("contact_info"), style = MaterialTheme.typography.titleMedium)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StaffContactLine(Icons.Filled.Phone, u?.phone, u?.phoneVerified == true)
                        StaffContactLine(Icons.Filled.Email, u?.email, u?.emailVerified == true)
                    }
                }
                OutlinedButton(onClick = { showVerify = true }) {
                    Icon(Icons.Filled.VerifiedUser, null); Spacer(Modifier.width(6.dp))
                    Text(if (u?.isVerified == true) t("edit_contact") else t("verify_now"))
                }
            }
            CardBox {
                Text(t("account"), style = MaterialTheme.typography.titleMedium)
                if (Biometric.available()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(10.dp))
                        Text(t("bio_login", "type" to t("bio_name_android")), modifier = Modifier.weight(1f))
                        // Yalnızca kapatılabilir; açmak için bir kez şifreyle giriş yapılır
                        Switch(bioOn, { v -> if (!v) { Biometric.disable("staff"); bioOn = false } }, enabled = bioOn)
                    }
                }
                TextButton(onClick = { showPw = true }) { Icon(Icons.Filled.Key, null); Spacer(Modifier.width(8.dp)); Text(t("m_pw")) }
                TextButton(onClick = { scope.launch { store.logout() } }, colors = ButtonDefaults.textButtonColors(contentColor = Bad)) {
                    Icon(Icons.AutoMirrored.Filled.Logout, null); Spacer(Modifier.width(8.dp)); Text(t("m_logout"))
                }
            }
            CardBox { ServerSection(store.api) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                BackToRoleButton(onSwitchRole)
                Text("MAKS Filo · ${t("version")} 1.1", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (showPw) StaffChangePasswordSheet(store) { showPw = false }
    if (showVerify) VerifySheet(store) { showVerify = false }
}

@Composable
private fun StaffContactLine(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String?, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(value ?: "—", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Badge(if (ok) t("verified") else t("not_verified"), if (ok) Ok else Warn)
    }
}

@Composable
private fun StaffChangePasswordSheet(store: StaffStore, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("change_pw"), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(current, { current = it }, label = { Text(t("current_pw")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(next, { next = it }, label = { Text(t("new_pw8")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(t("cancel")) }
                Button(enabled = next.length >= 8 && current.isNotEmpty() && !busy, onClick = {
                    scope.launch {
                        busy = true; error = null
                        try { store.changePassword(current, next); onDismiss() } catch (e: Exception) { error = e.message }
                        busy = false
                    }
                }, modifier = Modifier.weight(1f)) { Text(t("save")) }
            }
        }
    }
}
