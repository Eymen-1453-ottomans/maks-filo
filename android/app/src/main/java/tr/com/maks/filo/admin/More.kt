// MAKS Yönetici – Diğer: randevular, personel, teslim kayıtları, doğrulama kodları, ayarlar
package tr.com.maks.filo.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import tr.com.maks.filo.LocalAppState
import tr.com.maks.filo.core.Appointment
import tr.com.maks.filo.core.Biometric
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.Handover
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.BackToRoleButton
import tr.com.maks.filo.ui.Badge
import tr.com.maks.filo.ui.CardBox
import tr.com.maks.filo.ui.PlateView
import tr.com.maks.filo.ui.SectionTitle
import tr.com.maks.filo.ui.ServerSection

// MARK: - Diğer
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminMore(store: AdminStore, nav: AdminNav, onSwitchRole: () -> Unit) {
    val app = LocalAppState.current
    val scope = rememberCoroutineScope()
    var bioOn by remember { mutableStateOf(Biometric.enabled("admin")) }
    AdminScreen(t("more")) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CardBox {
                MoreLink(Icons.Filled.CalendarMonth, t("nav_appts")) { nav.push(AdminRoute.Appointments) }
                HorizontalDivider()
                MoreLink(Icons.Filled.Groups, t("nav_staff")) { nav.push(AdminRoute.StaffList) }
                HorizontalDivider()
                MoreLink(Icons.Filled.Description, t("nav_handovers")) { nav.push(AdminRoute.Handovers) }
                HorizontalDivider()
                MoreLink(Icons.Filled.MarkEmailUnread, t("outbox_title")) { nav.push(AdminRoute.Outbox) }
            }
            SectionTitle(t("appearance"))
            CardBox {
                Text(t("theme"), fontWeight = FontWeight.Bold)
                val themes = listOf("light" to "☀️ " + t("th_light"), "dark" to "🌙 " + t("th_dark"), "auto" to "🌓 " + t("th_auto"))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    themes.forEachIndexed { i, (k, label) ->
                        SegmentedButton(selected = app.theme == k, onClick = { app.setThemeMode(k) }, shape = SegmentedButtonDefaults.itemShape(i, themes.size)) { Text(label, maxLines = 1) }
                    }
                }
                Text(t("language"), fontWeight = FontWeight.Bold)
                val langs = listOf("tr" to "Türkçe", "en" to "English", "ar" to "العربية")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    langs.forEachIndexed { i, (k, label) ->
                        SegmentedButton(selected = app.lang == k, onClick = { if (app.lang != k) app.setLanguage(k) }, shape = SegmentedButtonDefaults.itemShape(i, langs.size)) { Text(label, maxLines = 1) }
                    }
                }
            }
            CardBox { ServerSection(store.api) }
            CardBox {
                if (Biometric.available()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(10.dp))
                        Text(t("bio_setting"), modifier = Modifier.weight(1f))
                        // Yalnızca kapatılabilir; açmak için şifreyle giriş yapılır
                        Switch(checked = bioOn, enabled = bioOn, onCheckedChange = { v -> if (!v) { Biometric.disable("admin"); bioOn = false } })
                    }
                    HorizontalDivider()
                }
                TextButton(onClick = { scope.launch { store.logout() } }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.AutoMirrored.Filled.Logout, null); Spacer(Modifier.width(8.dp)); Text(t("logout"))
                }
                BackToRoleButton(onSwitchRole)
            }
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun MoreLink(icon: ImageVector, title: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}

// MARK: - Randevular
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminAppointments(store: AdminStore, onBack: () -> Unit) {
    var tab by remember { mutableStateOf("pending") }
    var approve by remember { mutableStateOf<Appointment?>(null) }
    val all = store.ov?.appointments ?: emptyList()
    val list = when (tab) {
        "pending" -> all.filter { it.status == "pending" }
        "approved" -> all.filter { it.status == "approved" }
        else -> all.filter { it.status !in listOf("pending", "approved") }
    }
    AdminScreen(t("nav_appts"), onBack = onBack) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    val tabs = listOf("pending" to t("tab_pending"), "approved" to t("tab_approved"), "closed" to t("tab_closed"))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        tabs.forEachIndexed { i, (k, label) ->
                            SegmentedButton(selected = tab == k, onClick = { tab = k }, shape = SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(label, maxLines = 1) }
                        }
                    }
                }
                if (list.isEmpty()) item { AdminEmpty(t("empty_appts")) }
                items(list, key = { it.id }) { r ->
                    CardBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.userName ?: "", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Badge(t("st_" + r.status), adminApptColor(r.status))
                        }
                        Text("${Fmt.date(r.date)} · ${r.start}–${r.end}", style = MaterialTheme.typography.bodyMedium)
                        r.purpose?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        r.vehicle?.let { PlateView(it.plate) }
                        if (r.status == "pending") {
                            AdminRecordSummary(r.user)
                            AdminDecisionRow(onReject = { store.act { rejectAppt(r.id, "") } }, onApprove = { approve = r })
                        }
                    }
                }
            }
        }
    }
    approve?.let { r -> AdminApproveAppointmentSheet(store, r) { approve = null } }
}

// MARK: - Teslim kayıtları + arşiv
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminHandovers(store: AdminStore, onBack: () -> Unit) {
    var archive by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf<List<Handover>>(emptyList()) }
    var detail by remember { mutableStateOf<Handover?>(null) }
    LaunchedEffect(archive) { if (archive) archived = store.archive() }
    val days = store.ov?.archiveDays ?: 30
    val list = if (archive) archived else (store.ov?.handovers ?: emptyList())
    AdminScreen(t("nav_handovers"), onBack = onBack) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load(); if (archive) archived = store.archive() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = !archive, onClick = { archive = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(t("tab_active", "n" to "$days"), maxLines = 1) }
                        SegmentedButton(selected = archive, onClick = { archive = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                            Text(t("tab_archive", "n" to "${store.ov?.archivedCount ?: 0}"), maxLines = 1)
                        }
                    }
                }
                item { Text(t("archive_info", "n" to "$days"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, key = { it.id }) { h ->
                    AdminHandoverRow(h) { store.act { detail = handover(h.id) } }
                    HorizontalDivider()
                }
            }
        }
    }
    detail?.let { h -> AdminHandoverDetail(store, h) { detail = null } }
}

// MARK: - Test modu: doğrulama kodları
@Composable
internal fun AdminOutboxScreen(store: AdminStore, onBack: () -> Unit) {
    AdminScreen(t("outbox_title"), onBack = onBack) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load() }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                AdminOutboxSection(store)
                Spacer(Modifier.height(72.dp))
            }
        }
    }
}
