// MAKS Personel – sekmeler, ekran yığını, SOS, bildirimler, ilk kullanım turu
@file:OptIn(ExperimentalMaterial3Api::class)

package tr.com.maks.filo.staff

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.Notice
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*

// MARK: - Ekran yığını (sekmelerin üstüne açılan tam ekranlar)
internal sealed interface StaffScreen
internal data class StaffVehicleDest(val vehicle: Vehicle) : StaffScreen
internal data class StaffWizardDest(val vehicle: Vehicle, val kind: String, val handoverId: String?) : StaffScreen
internal data object StaffRouteDest : StaffScreen
internal data object StaffSettingsDest : StaffScreen

internal class StaffNav {
    val stack = mutableStateListOf<StaffScreen>()
    var tab by mutableIntStateOf(0)
    var sos by mutableStateOf(false)
    fun push(s: StaffScreen) { stack.add(s) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun popAll() { stack.clear() }
}

@Composable
internal fun StaffMain(store: StaffStore, onSwitchRole: () -> Unit) {
    val ctx = LocalContext.current
    val nav = remember { StaffNav() }
    var showOnboarding by rememberSaveable { mutableStateOf(store.user?.onboarded == false) }
    var showAI by remember { mutableStateOf(false) }

    // Konum + bildirim izinleri (konum servisi için)
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        store.updateTracking(); store.requestOnce()
    }
    LaunchedEffect(Unit) {
        val need = buildList {
            if (!hasLocationPermission(ctx)) { add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION) }
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) permLauncher.launch(need.toTypedArray()) else { store.updateTracking(); store.requestOnce() }
    }
    // Arka planda durum yenileme (yasak, uyarı, onaylar)
    LaunchedEffect(Unit) {
        while (true) { delay(30_000); try { store.refresh() } catch (_: Exception) {} }
    }

    val top = nav.stack.lastOrNull()
    BackHandler(enabled = top != null && top !is StaffWizardDest) { nav.pop() }
    key(nav.stack.size) {
        when (top) {
            null -> StaffTabs(store, nav) { showAI = true }
            is StaffVehicleDest -> StaffVehicleScreen(store, nav, top.vehicle)
            is StaffWizardDest -> HandoverWizardScreen(store, top.vehicle, top.kind, top.handoverId) { completed ->
                if (completed) { nav.popAll(); nav.tab = 0 } else nav.pop()
            }
            StaffRouteDest -> StaffRoutePlanner(store, nav)
            StaffSettingsDest -> StaffSettingsScreen(store, nav, onSwitchRole)
        }
    }

    if (nav.sos) StaffSOSDialog(store) { nav.sos = false }
    if (showAI) AIChatSheet(admin = false, ask = { q -> store.askAI(q) }) { showAI = false }
    if (store.notices.isNotEmpty() && !showOnboarding && !showAI && !nav.sos) StaffNoticesSheet(store.notices) { store.markNoticesRead() }
    if (showOnboarding) StaffOnboarding(store) { showOnboarding = false; store.setOnboarded() }
}

private data class StaffTabItem(val icon: ImageVector, val label: String)

@Composable
private fun StaffTabs(store: StaffStore, nav: StaffNav, onShowAI: () -> Unit) {
    val tabs = listOf(
        StaffTabItem(Icons.Filled.DirectionsCar, t("tab_home")),
        StaffTabItem(Icons.Filled.GridView, t("tab_fleet")),
        StaffTabItem(Icons.Filled.CalendarMonth, t("tab_appt")),
        StaffTabItem(Icons.Filled.AccountCircle, t("tab_profile")),
    )
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(when (nav.tab) { 1 -> t("fleet_t"); 2 -> t("tab_appt"); 3 -> t("tab_profile"); else -> "MAKS Filo" }) },
                actions = {
                    if (nav.tab == 1) IconButton(onClick = { nav.push(StaffRouteDest) }) { Icon(Icons.Filled.Directions, t("route_title")) }
                    if (nav.tab == 3) IconButton(onClick = { nav.push(StaffSettingsDest) }) { Icon(Icons.Filled.Settings, t("settings_t")) }
                    StaffSosButton { nav.sos = true }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(selected = nav.tab == i, onClick = { nav.tab = i },
                        icon = { Icon(tab.icon, null) }, label = { Text(tab.label, maxLines = 1) })
                }
            }
        },
        floatingActionButton = { AIFab(onShowAI) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (nav.tab) {
                1 -> StaffFleetTab(store, nav)
                2 -> StaffAppointmentsTab(store)
                3 -> StaffProfileTab(store, nav)
                else -> StaffHomeTab(store, nav)
            }
        }
    }
}

/** Her sekmenin üst çubuğundaki SOS düğmesi */
@Composable
internal fun StaffSosButton(onClick: () -> Unit) {
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp), modifier = Modifier.padding(end = 8.dp).height(34.dp)) {
        Text("SOS", fontWeight = FontWeight.Black, fontSize = 15.sp)
    }
}

// MARK: - SOS (5 sn geri sayım → yöneticiye alarm + 112)
@Composable
private fun StaffSOSDialog(store: StaffStore, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var count by remember { mutableIntStateOf(5) }
    var fired by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sentOK by remember { mutableStateOf(true) }
    fun callEmergency() { try { dial(ctx, "112") } catch (_: Exception) {} }
    fun fire() {
        if (fired) return
        fired = true; sending = true
        scope.launch { sentOK = store.sendSOS(); sending = false; callEmergency() }
    }
    LaunchedEffect(Unit) {
        while (count > 0 && !fired) { delay(1000); if (fired) break; count -= 1 }
        if (!fired) fire()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFFE11D1D), Color(0xFF7A0D0D)))), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
                Text("🚨 " + t("sos_title_s"), color = Color.White, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                if (!fired) {
                    Box(Modifier.size(180.dp).border(8.dp, Color.White.copy(alpha = 0.85f), CircleShape), contentAlignment = Alignment.Center) {
                        Text("$count", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Black)
                    }
                    Text(t("sos_count", "n" to "$count"), color = Color.White, textAlign = TextAlign.Center)
                    Button(onClick = { fire() }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Bad),
                        modifier = Modifier.widthIn(min = 240.dp).height(54.dp)) {
                        Icon(Icons.Filled.Phone, null); Spacer(Modifier.width(8.dp)); Text(t("sos_now"), fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onDismiss) { Text(t("sos_cancel"), color = Color.White, style = MaterialTheme.typography.titleMedium) }
                } else {
                    if (sending) CircularProgressIndicator(color = Color.White)
                    else Text(if (sentOK) t("sos_sent") else t("sos_fail"), color = Color.White, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Button(onClick = { callEmergency() }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Bad),
                        modifier = Modifier.widthIn(min = 240.dp).height(54.dp)) {
                        Icon(Icons.Filled.Phone, null); Spacer(Modifier.width(8.dp)); Text(t("sos_call"), fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onDismiss) { Text(t("close"), color = Color.White, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}

// MARK: - Bildirimler (uyarı, yasak, puan, onay)
internal fun staffNoticeText(n: Notice): String {
    val d = Fmt.date(n.date)
    return when (n.type) {
        "no_show" -> t("nt_no_show", "date" to d, "start" to (n.start ?: ""), "n" to "${n.warnings ?: 0}")
        "expired" -> t("nt_expired", "date" to d, "start" to (n.start ?: ""))
        "ban" -> t("nt_ban", "date" to Fmt.dateTime(n.until))
        "rated" -> t("nt_rated", "score" to "${n.score ?: 0}")
        "decision_pending" -> t("nt_decision_pending")
        "decision_allowed" -> t("nt_decision_allowed")
        "unbanned" -> t("nt_unbanned")
        "appt_approved" -> t("nt_appt_approved", "date" to d, "start" to (n.start ?: ""), "plate" to (n.plate ?: "-"))
        "appt_rejected" -> t("nt_appt_rejected", "date" to d, "start" to (n.start ?: ""))
        "vreq_approved" -> t("nt_vreq_approved", "plate" to (n.plate ?: ""))
        "vreq_rejected" -> t("nt_vreq_rejected", "plate" to (n.plate ?: ""))
        else -> n.type
    }
}

@Composable
private fun StaffNoticesSheet(notices: List<Notice>, onDone: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDone) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("nt_title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onDone) { Text(t("got_it"), fontWeight = FontWeight.Bold) }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(notices, key = { it.id }) { n ->
                    val bad = n.type in listOf("no_show", "ban", "decision_pending", "appt_rejected", "vreq_rejected", "expired") || (n.type == "rated" && (n.score ?: 5) <= 3)
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(if (bad) Icons.Filled.Warning else Icons.Filled.CheckCircle, null, tint = if (bad) Bad else Ok)
                        Spacer(Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(staffNoticeText(n))
                            if (n.type == "rated") n.score?.let { Stars(it.toDouble()) }
                            Text(Fmt.dateTime(n.ts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// MARK: - İlk kullanım: MAKS Asistan tanıtımı
@Composable
private fun StaffOnboarding(store: StaffStore, onDone: () -> Unit) {
    val pages = listOf(
        Icons.Filled.WavingHand to "st1", Icons.Filled.QrCodeScanner to "st2", Icons.Filled.Star to "st3", Icons.Filled.Sos to "st4",
        Icons.Filled.GridView to "st5", Icons.Filled.CalendarMonth to "st6", Icons.Filled.AccountCircle to "st7", Icons.Filled.Verified to "st8",
    )
    val first = store.user?.name?.split(" ")?.firstOrNull() ?: ""
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(BrandDark), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.SentimentVerySatisfied, null, tint = Gold, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("MAKS Asistan", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDone) { Text(t("close")) }
                }
                HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { i ->
                    val (icon, key) = pages[i]
                    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
                        Text(t(key, "name" to first), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Text(t(key + "x"), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    repeat(pages.size) { i ->
                        Box(Modifier.padding(3.dp).size(if (i == pager.currentPage) 10.dp else 7.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))
                    }
                }
                val lastPage = pager.currentPage >= pages.size - 1
                Button(onClick = { if (!lastPage) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else onDone() },
                    modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text(if (!lastPage) t("onboarding_next") else t("onboarding_done"), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
