// MAKS Yönetici – onaylar: araç alma, randevu, şifre, puan kararı, araç düzenleme, test modu kodları
package tr.com.maks.filo.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tr.com.maks.filo.core.Appointment
import tr.com.maks.filo.core.AvailableVehicle
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.PwResolve
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.Brand
import tr.com.maks.filo.ui.CardBox
import tr.com.maks.filo.ui.InfoStrip
import tr.com.maks.filo.ui.PlateView
import tr.com.maks.filo.ui.Bad

@Composable
internal fun AdminApprovals(store: AdminStore) {
    var newPassword by remember { mutableStateOf<PwResolve?>(null) }
    var approveAppt by remember { mutableStateOf<Appointment?>(null) }
    val o = store.ov
    AdminScreen(t("approvals_t")) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Araç alma talepleri
                val preq = (o?.pickupRequests ?: emptyList()).filter { it.status == "pending" }
                approvalSection(t("preq_title"), preq.isEmpty(), t("no_preq"))
                items(preq, key = { "p" + it.id }) { q ->
                    CardBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(q.user?.name ?: "", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); PlateView(q.plate ?: "-")
                        }
                        q.vehicleName?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        AdminRecordSummary(q.user)
                        AdminDecisionRow(onReject = { store.act { decidePickup(q.id, false) } }, onApprove = { store.act { decidePickup(q.id, true) } })
                    }
                }
                // Test modu: doğrulama kodları
                item(key = "outbox") { AdminOutboxSection(store, limit = 5) }
                // Randevular
                val appts = (o?.appointments ?: emptyList()).filter { it.status == "pending" }
                approvalSection(t("nav_appts"), appts.isEmpty(), t("empty_appts"))
                items(appts, key = { "a" + it.id }) { r ->
                    CardBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.userName ?: "", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("${Fmt.date(r.date)} ${r.start}–${r.end}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        r.purpose?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        r.destination?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        AdminRecordSummary(r.user)
                        AdminDecisionRow(onReject = { store.act { rejectAppt(r.id, "") } }, onApprove = { approveAppt = r })
                    }
                }
                // Şifre talepleri
                val pw = (o?.pwRequests ?: emptyList()).filter { it.status == "pending" }
                approvalSection(t("pw_title"), pw.isEmpty(), t("no_pw"))
                items(pw, key = { "w" + it.id }) { q ->
                    CardBox {
                        Text(q.userName ?: "", fontWeight = FontWeight.Bold)
                        Text("${t("tc")}: ${q.tc ?: ""} · ${q.phone ?: q.userPhone ?: ""}", style = MaterialTheme.typography.bodySmall)
                        q.note?.takeIf { it.isNotEmpty() }?.let { Text("“$it”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        AdminDecisionRow(approveText = t("pw_reset"), onReject = { store.act { rejectPw(q.id) } }, onApprove = { store.act { newPassword = resolvePw(q.id) } })
                    }
                }
                // Puan kararları
                val dec = (o?.staff ?: emptyList()).filter { it.status?.decision?.status == "pending" }
                approvalSection(t("decisions_title"), dec.isEmpty(), t("no_decisions"))
                items(dec, key = { "d" + it.id }) { u ->
                    CardBox {
                        Text(u.name, fontWeight = FontWeight.Bold)
                        AdminRecordSummary(u)
                        AdminDecisionRow(rejectText = t("deny"), approveText = t("allow"),
                            onReject = { store.act { decideRating(u.id, false) } }, onApprove = { store.act { decideRating(u.id, true) } })
                    }
                }
                // Araç düzenleme / ekleme talepleri
                val vreq = (o?.vehicleRequests ?: emptyList()).filter { it.status == "pending" }
                approvalSection(t("vreq_title"), vreq.isEmpty(), t("no_vreq"))
                items(vreq, key = { "v" + it.id }) { q ->
                    CardBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlateView(q.plate); Spacer(Modifier.width(8.dp)); Text(q.userName ?: "", style = MaterialTheme.typography.labelMedium)
                        }
                        val data = q.data ?: emptyMap()
                        data.keys.sorted().forEach { k ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(k, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                Text(q.before?.get(k).adminText, style = MaterialTheme.typography.labelSmall, textDecoration = TextDecoration.LineThrough)
                                Spacer(Modifier.width(4.dp))
                                Text("→ " + (data[k]?.adminText ?: ""), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                        AdminDecisionRow(onReject = { store.act { decideVReq(q.id, false) } }, onApprove = { store.act { decideVReq(q.id, true) } })
                    }
                }
            }
        }
    }
    newPassword?.let { p ->
        AlertDialog(
            onDismissRequest = { newPassword = null },
            icon = { Icon(Icons.Filled.Key, null) },
            title = { Text(t("pw_title")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectionContainer { Text(t("pw_new_is", "pw" to (p.password ?: "")), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp) }
                    Text((p.userName ?: "") + " · " + (p.phone ?: p.userPhone ?: ""))
                    Text(t("pw_tell"), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ newPassword = null }) { Text(t("ok")) } },
        )
    }
    approveAppt?.let { r -> AdminApproveAppointmentSheet(store, r) { approveAppt = null } }
}

private fun LazyListScope.approvalSection(title: String, empty: Boolean, emptyText: String) {
    item(key = "h_$title") {
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (empty) AdminEmpty(emptyText)
        }
    }
}

// MARK: - Randevu onayı: araç seçimi + not
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminApproveAppointmentSheet(store: AdminStore, appt: Appointment, onDismiss: () -> Unit) {
    var vehicles by remember { mutableStateOf<List<AvailableVehicle>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(appt.id) {
        vehicles = store.availableVehicles(appt.id); selected = vehicles.firstOrNull()?.id; loading = false
    }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("approve_t"), style = MaterialTheme.typography.titleLarge)
            Text("${appt.userName ?: ""} · ${Fmt.date(appt.date)} ${appt.start}–${appt.end}", style = MaterialTheme.typography.bodyMedium)
            AdminRecordSummary(appt.user)
            Text(t("pick_vehicle"), style = MaterialTheme.typography.titleMedium)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (vehicles.isEmpty()) AdminEmpty(t("no_vehicle_free"))
            vehicles.forEach { v ->
                Row(Modifier.fillMaxWidth().selectable(selected = selected == v.id, onClick = { selected = v.id }).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selected == v.id, onClick = { selected = v.id })
                    PlateView(v.plate); Spacer(Modifier.width(8.dp))
                    Text("${v.brand} ${v.model}", modifier = Modifier.weight(1f))
                }
            }
            OutlinedTextField(note, { note = it }, label = { Text(t("note_opt")) }, modifier = Modifier.fillMaxWidth())
            error?.let { InfoStrip(Icons.Filled.Key, it, Bad) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(t("cancel")) }
                Button(onClick = {
                    val s = selected ?: return@Button
                    busy = true
                    scope.launch {
                        try { store.approveAppt(appt.id, s, note); busy = false; onDismiss() } catch (e: Exception) { error = e.message; busy = false }
                    }
                }, enabled = selected != null && !busy, modifier = Modifier.weight(1f)) { Text(t("approve")) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// MARK: - Test modu: gönderilen doğrulama kodları
@Composable
internal fun AdminOutboxSection(store: AdminStore, limit: Int = 30) {
    val list = (store.ov?.outbox ?: emptyList()).take(limit)
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("outbox_title"), style = MaterialTheme.typography.titleLarge)
        CardBox {
            if (list.isEmpty()) AdminEmpty(t("no_outbox"))
            list.forEachIndexed { idx, o ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (o.channel == "phone") Icons.Filled.PhoneAndroid else Icons.Filled.Email, null, tint = Brand)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(o.userName ?: "", fontWeight = FontWeight.Bold)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(o.to ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        SelectionContainer { Text(o.code ?: "", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 22.sp) }
                        Text(Fmt.ago(o.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (idx < list.lastIndex) HorizontalDivider()
            }
        }
        Text(t("outbox_info"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
