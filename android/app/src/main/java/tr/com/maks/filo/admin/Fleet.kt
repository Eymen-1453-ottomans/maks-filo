// MAKS Yönetici – filo listesi, araç detayı (arızalar, sürücü, MTV, geçmiş), teslim kaydı detayı
package tr.com.maks.filo.admin

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.Handover
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.VehicleExtras
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.Bad
import tr.com.maks.filo.ui.Badge
import tr.com.maks.filo.ui.CardBox
import tr.com.maks.filo.ui.DaysBadge
import tr.com.maks.filo.ui.GearBadge
import tr.com.maks.filo.ui.InfoBlue
import tr.com.maks.filo.ui.InfoStrip
import tr.com.maks.filo.ui.Ok
import tr.com.maks.filo.ui.PlateView
import tr.com.maks.filo.ui.SectionTitle
import tr.com.maks.filo.ui.Stars
import tr.com.maks.filo.ui.StatusBadge
import tr.com.maks.filo.ui.Warn

// MARK: - Filo
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdminFleetList(store: AdminStore, nav: AdminNav) {
    var search by rememberSaveableText()
    val q = search.lowercase().replace(" ", "")
    val list = store.vehicles.filter { q.isEmpty() || "${it.plate}${it.brand}${it.model}".lowercase().replace(" ", "").contains(q) }
    AdminScreen(t("nav_fleet")) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    OutlinedTextField(search, { search = it }, placeholder = { Text(t("search_fleet")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = { if (search.isNotEmpty()) IconButton({ search = "" }) { Icon(Icons.Filled.Close, null) } })
                }
                items(list, key = { it.id }) { v ->
                    ElevatedCard(onClick = { nav.push(AdminRoute.VehicleDetail(v.id)) }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlateView(v.plate)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${v.brand} ${v.model}", style = MaterialTheme.typography.titleMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    StatusBadge(v.status); GearBadge(v.transmission)
                                    val n = v.issues?.size ?: 0
                                    if (n > 0) Badge(t("issue_count", "n" to "$n"), Bad)
                                }
                                v.driver?.let { d ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Person, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(4.dp))
                                        Text(d.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberSaveableText(): MutableState<String> = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

// MARK: - Araç detayı
@Composable
internal fun AdminVehicleDetail(store: AdminStore, vehicleId: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var v by remember { mutableStateOf<Vehicle?>(null) }
    var extras by remember { mutableStateOf<VehicleExtras?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<Handover?>(null) }
    suspend fun reload() {
        try { val (a, b) = store.vehicleDetail(vehicleId); v = a; extras = b; error = null } catch (e: Exception) { error = e.message }
    }
    LaunchedEffect(vehicleId) { reload() }
    // Canlı akışla genel liste yenilendiğinde detayı da tazele
    LaunchedEffect(store.ov) { if (v != null) reload() }

    AdminScreen(v?.plate ?: "", onBack = onBack) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { reload() }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                error?.let { InfoStrip(Icons.Filled.Warning, it, Bad) }
                val x = v
                if (x == null && error == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                if (x != null) {
                    CardBox {
                        PlateView(x.plate, large = true)
                        Text("${x.brand} ${x.model}", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { StatusBadge(x.status); GearBadge(x.transmission) }
                    }
                    val issues = x.issues ?: emptyList()
                    if (issues.isNotEmpty()) {
                        SectionTitle(t("reported_issues"))
                        CardBox {
                            issues.forEachIndexed { idx, i ->
                                Text((i.items ?: emptyList()).joinToString(", ") { t("ck_$it") }, fontWeight = FontWeight.Bold, color = Bad)
                                i.notes?.takeIf { it.isNotEmpty() }?.let { Text("“$it”", style = MaterialTheme.typography.bodyMedium) }
                                Text("${i.userName ?: ""} · ${t(if (i.kind == "pickup") "kind_pickup" else "kind_return")} · ${Fmt.dateTime(i.ts)}",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FilledTonalButton(onClick = { store.act(onDone = { scope.launch { reload() } }) { resolveIssue(x.id, i.id) } }) {
                                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("resolve"))
                                }
                                if (idx < issues.lastIndex) HorizontalDivider()
                            }
                        }
                    }
                    SectionTitle(t("current_driver"))
                    CardBox {
                        val d = x.driver
                        if (d != null) {
                            IconLine(Icons.Filled.Person, d.name)
                            d.phone?.let { IconLine(Icons.Filled.Phone, it) }
                            Text("${t("since")}: ${Fmt.dateTime(x.assignment?.startedAt)} · ${t("gps_km_l")}: ${one(x.gpsKm)} km", style = MaterialTheme.typography.labelMedium)
                        } else AdminEmpty(t("no_driver"))
                        if (x.status == "kullanimda" || d != null)
                            AdminReleaseButton(store, x, Modifier.fillMaxWidth()) { scope.launch { reload() } }
                    }
                    SectionTitle(t("general"))
                    CardBox {
                        AdminKV(t("km"), Fmt.km(x.km))
                        AdminKV(t("fuel_level"), "%${(x.fuelLevel ?: 0.0).toInt()}")
                        AdminKV(t("year"), x.year?.toString() ?: "—")
                        AdminKV(t("fuel_type"), t(x.fuelType ?: "—"))
                        AdminKV(t("inspection")) { Row(verticalAlignment = Alignment.CenterVertically) { Text(Fmt.date(x.inspectionDate)); Spacer(Modifier.width(6.dp)); DaysBadge(x.inspectionDays) } }
                        AdminKV(t("insurance")) { Row(verticalAlignment = Alignment.CenterVertically) { Text(Fmt.date(x.insuranceDate)); Spacer(Modifier.width(6.dp)); DaysBadge(x.insuranceDays) } }
                    }
                    x.mtv?.let { m ->
                        SectionTitle(t("mtv_title") + " · " + Fmt.money(m.amount))
                        CardBox {
                            val inst = m.installments ?: emptyList()
                            inst.forEachIndexed { idx, i ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(t("inst", "year" to "${i.year}", "no" to "${i.no}", "month" to t(if (i.no == 1) "jan" else "jul")), fontWeight = FontWeight.Bold)
                                        Text("${t("due_date")}: ${Fmt.date(i.due)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    val days = i.days
                                    when {
                                        i.paid -> Badge(t("paid"), Ok)
                                        !i.started -> Badge(t("not_started"), Color.Gray)
                                        days != null && days < 0 -> Badge(t("mtv_overdue", "n" to "${-days}"), Bad)
                                        else -> Badge(t("unpaid"), Warn)
                                    }
                                }
                                OutlinedButton(onClick = { store.act(onDone = { scope.launch { reload() } }) { setMTV(x.id, i.period, !i.paid) } }) {
                                    Text(if (i.paid) t("mark_unpaid") else t("mark_paid"))
                                }
                                if (idx < inst.lastIndex) HorizontalDivider()
                            }
                        }
                    }
                    SectionTitle(t("history"))
                    CardBox {
                        val hist = extras?.history ?: emptyList()
                        if (hist.isEmpty()) AdminEmpty(t("no_history"))
                        hist.forEachIndexed { idx, h ->
                            AdminHandoverRow(h) { store.act { detail = handover(h.id) } }
                            if (idx < hist.lastIndex) HorizontalDivider()
                        }
                        extras?.archivedCount?.takeIf { it > 0 }?.let { n ->
                            Text("🗄 " + t("archived_n", "n" to "$n"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(72.dp))
                }
            }
        }
    }
    detail?.let { h -> AdminHandoverDetail(store, h) { detail = null } }
}

@Composable
private fun IconLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(8.dp)); Text(text)
    }
}

// MARK: - Teslim kaydı satırı
@Composable
internal fun AdminHandoverRow(h: Handover, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(if (h.kind == "pickup") t("picked") else t("returned"), if (h.kind == "pickup") InfoBlue else Ok)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                h.plate?.let { PlateView(it); Spacer(Modifier.width(6.dp)) }
                Text(h.userName ?: "", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Text("${Fmt.dateTime(h.completedAt)} · ${Fmt.km(h.km)}" + (h.gpsKm?.let { " · GPS ${one(it)} km" } ?: ""),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(6.dp))
        val n = h.issues?.size ?: 0
        if (n == 0) Badge(t("tag_ok"), Ok) else Badge(t("n_issues", "n" to "$n"), Bad)
    }
}

// MARK: - Teslim kaydı detayı (alt sayfa)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminHandoverDetail(store: AdminStore, h: Handover, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (h.kind == "pickup") t("rec_pickup") else t("rec_return"), style = MaterialTheme.typography.titleLarge)
            h.user?.let { u ->
                SectionTitle(t("staff_info"))
                CardBox {
                    AdminKV(t("name"), u.name)
                    AdminKV(t("tc"), u.tc ?: "—")
                    AdminKV(t("phone"), u.phone ?: "—")
                    AdminKV(t("department"), u.department ?: "—")
                    AdminKV(t("total_pickups"), "${u.stats?.pickups ?: 0}")
                    AdminKV(t("total_km"), Fmt.km(u.stats?.totalKm))
                }
            }
            SectionTitle(t("vehicle_info"))
            CardBox {
                AdminKV(t("plate"), h.plate ?: "—")
                AdminKV(t("km"), Fmt.km(h.km))
                h.gpsKm?.let { AdminKV(t("gps_km_l"), "${one(it)} km") }
                AdminKV(t("fuel"), "%${(h.fuel ?: 0.0).toInt()}")
                AdminKV(t("verify_m"), h.verify?.let { "✅ " + t("m_" + it.method) } ?: "—")
                AdminKV(t("completed"), Fmt.dateTime(h.completedAt))
            }
            h.rating?.let { r ->
                SectionTitle(t("rating_given"))
                CardBox {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Stars(r.score.toDouble()); Spacer(Modifier.width(8.dp))
                        Text(t("rated_by", "name" to (r.fromName ?: "")), style = MaterialTheme.typography.labelMedium)
                    }
                    r.comment?.takeIf { it.isNotEmpty() }?.let { Text("“$it”") }
                }
            }
            SectionTitle(t("checklist"))
            CardBox {
                val ck = h.checklist ?: emptyMap()
                ck.keys.sorted().forEach { k ->
                    val ok = ck[k] ?: true
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Cancel, null, tint = if (ok) Ok else Bad, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("ck_$k"), color = if (ok) MaterialTheme.colorScheme.onSurface else Bad)
                    }
                }
                h.notes?.takeIf { it.isNotEmpty() }?.let { Text("“$it”", color = Bad) }
            }
            val media = h.media ?: emptyList()
            if (media.isNotEmpty()) {
                SectionTitle(t("h_media"))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(media, key = { it.id }) { m ->
                        val url = store.api.mediaURL(m.url)
                        val video = m.type == "video"
                        Box(Modifier.size(140.dp, 105.dp).clip(RoundedCornerShape(10.dp)).background(if (video) Color.Black else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                val i = Intent(Intent.ACTION_VIEW).apply { if (video) { setDataAndType(Uri.parse(url), "video/*") } else { data = Uri.parse(url) } }
                                try { ctx.startActivity(i) } catch (_: Exception) {}
                            }, contentAlignment = Alignment.Center) {
                            if (video) Icon(Icons.Filled.PlayCircle, null, tint = Color.White, modifier = Modifier.size(44.dp))
                            else AsyncImage(model = url, contentDescription = m.phase, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
