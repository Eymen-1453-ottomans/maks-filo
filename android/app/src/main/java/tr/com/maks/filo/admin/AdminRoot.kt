// MAKS Yönetici – giriş, sekmeler, SOS alarmı (iOS Yonetici/YoneticiApp.swift karşılığı)
package tr.com.maks.filo.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import tr.com.maks.filo.LocalAppState
import tr.com.maks.filo.core.Biometric
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.SOSItem
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*
import tr.com.maks.filo.ui.Badge

/** MainActivity'den çağrılır: yönetici paneli */
@Composable
fun AdminRoot(onSwitchRole: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { AdminStore(ctx.applicationContext) }
    var booted by remember { mutableStateOf(false) }
    LaunchedEffect(store) { store.boot(); booted = true }
    DisposableEffect(store) { onDispose { store.close() } }

    when {
        !booted -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        store.me == null -> AdminLoginScreen(store, onSwitchRole)
        else -> AdminTabs(store, onSwitchRole)
    }
    store.sosAlert?.let { AdminSOSAlarm(store, it) }
}

// MARK: - Giriş (yalnızca yönetici kullanıcı adı + şifre)
@Composable
private fun AdminLoginScreen(store: AdminStore, onSwitchRole: () -> Unit) {
    val app = LocalAppState.current
    val scope = rememberCoroutineScope()
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf<Pair<String, String>?>(null) }

    suspend fun finishLogin(id: String, pw: String) {
        try { store.login(id, pw) } catch (e: Exception) { error = e.message }
        busy = false
    }
    suspend fun doLogin(fromBio: Boolean) {
        busy = true; error = null
        val id = username.trim().lowercase(); val pw = password
        try {
            store.checkLogin(id, pw)
            if (!fromBio && Biometric.available() && !Biometric.enabled("admin")) { offer = id to pw; return }   // soru cevaplanınca devam
            finishLogin(id, pw)
        } catch (e: Exception) { error = e.message; busy = false }
    }

    LoginBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BackToRoleButton(onSwitchRole)
                Spacer(Modifier.weight(1f))
                LangThemeRow(app.lang, app.theme, app::setLanguage, app::setThemeMode)
            }
            Spacer(Modifier.height(4.dp))
            LogoBadge(104.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("admin_title"), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(t("admin_sub"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), tonalElevation = 2.dp, shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    error?.let { InfoStrip(Icons.Filled.Warning, it, Bad) }
                    OutlinedTextField(username, { username = it }, label = { Text(t("username")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Filled.Person, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Next))
                    OutlinedTextField(password, { password = it }, label = { Text(t("password")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Filled.Lock, null) },
                        visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { IconButton({ showPw = !showPw }) { Icon(if (showPw) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
                    Button(onClick = { scope.launch { doLogin(false) } }, enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        if (busy) { CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                        Icon(Icons.Filled.Shield, null); Spacer(Modifier.width(8.dp)); Text(t("secure_login"), fontWeight = FontWeight.Bold)
                    }
                    BiometricLoginButton("admin") { s -> username = s.id; password = s.password; doLogin(true) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Wifi, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("server_auto"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ServerButton(store.api)
        }
    }
    BiometricOfferDialog(offer != null) { yes ->
        val o = offer; offer = null
        if (o != null) {
            if (yes) Biometric.enable("admin", o.first, o.second)
            scope.launch { finishLogin(o.first, o.second) }
        }
    }
}

// MARK: - Sekmeler
private data class AdminTab(val title: String, val icon: ImageVector)

@Composable
private fun AdminTabs(store: AdminStore, onSwitchRole: () -> Unit) {
    val nav = remember { AdminNav() }
    var showAI by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val tabs = listOf(
        AdminTab(t("nav_dash"), Icons.Filled.GridView),
        AdminTab(t("live_map"), Icons.Filled.Map),
        AdminTab(t("nav_fleet"), Icons.Filled.DirectionsCar),
        AdminTab(t("approvals_t"), Icons.Filled.VerifiedUser),
        AdminTab(t("more"), Icons.Filled.MoreHoriz),
    )
    // Önemli olaylar → kısa bildirim
    val banner = store.banner
    LaunchedEffect(banner) {
        if (banner != null) {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(banner, withDismissAction = true, duration = SnackbarDuration.Short)
            if (store.banner == banner) store.banner = null
        }
    }
    BackHandler(enabled = nav.current.isNotEmpty()) { nav.pop() }
    BackHandler(enabled = nav.current.isEmpty() && nav.tab != 0) { nav.tab = 0 }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = { AIFab { showAI = true } },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = nav.tab == i,
                        onClick = { if (nav.tab == i) nav.stacks[i].clear() else nav.tab = i },
                        icon = {
                            val n = if (i == 3) store.pendingApprovals else 0
                            if (n > 0) BadgedBox(badge = { androidx.compose.material3.Badge { Text("$n") } }) { Icon(tab.icon, null) }
                            else Icon(tab.icon, null)
                        },
                        label = { Text(tab.title, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            val top = nav.current.lastOrNull()
            if (top != null) {
                key(nav.tab, nav.current.size) { AdminRouteScreen(store, nav, top) }
            } else when (nav.tab) {
                0 -> AdminDashboard(store)
                1 -> AdminLiveMap(store)
                2 -> AdminFleetList(store, nav)
                3 -> AdminApprovals(store)
                else -> AdminMore(store, nav, onSwitchRole)
            }
        }
    }
    if (showAI) AIChatSheet(admin = true, ask = { q -> store.askAI(q) }, onDismiss = { showAI = false })
}

@Composable
private fun AdminRouteScreen(store: AdminStore, nav: AdminNav, r: AdminRoute) {
    when (r) {
        is AdminRoute.VehicleDetail -> AdminVehicleDetail(store, r.id, onBack = nav::pop)
        is AdminRoute.StaffProfile -> AdminStaffProfile(store, r.id, onBack = nav::pop)
        AdminRoute.Appointments -> AdminAppointments(store, onBack = nav::pop)
        AdminRoute.StaffList -> AdminStaffList(store, nav, onBack = nav::pop)
        AdminRoute.Handovers -> AdminHandovers(store, onBack = nav::pop)
        AdminRoute.Outbox -> AdminOutboxScreen(store, onBack = nav::pop)
    }
}

// MARK: - SOS alarmı (tam ekran)
@Composable
private fun AdminSOSAlarm(store: AdminStore, sos: SOSItem) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text("🚨 " + t("sos_title"), style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Bad).padding(16.dp))
                Text(t("sos_from", "name" to (sos.userName ?: "-")), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(Fmt.dateTime(sos.ts) + (sos.plate?.let { " · $it" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant)
                sos.plate?.let { PlateView(it, large = true) }
                CardBox {
                    SOSLine(Icons.Filled.Phone, sos.phone)
                    SOSLine(Icons.Filled.Business, sos.department)
                    SOSLine(Icons.Filled.Person, sos.tc)
                    if (sos.lat != null && sos.lng != null) SOSLine(Icons.Filled.LocationOn, "${"%.5f".format(java.util.Locale.US, sos.lat)}, ${"%.5f".format(java.util.Locale.US, sos.lng)}")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    sos.phone?.takeIf { it.isNotBlank() }?.let { p ->
                        OutlinedButton(onClick = { dial(ctx, p) }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Filled.Phone, null); Spacer(Modifier.width(6.dp)); Text(t("call"))
                        }
                    }
                    if (sos.lat != null && sos.lng != null) {
                        OutlinedButton(onClick = { openGoogleMaps(ctx, sos.lat!!, sos.lng!!) }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Filled.Map, null); Spacer(Modifier.width(6.dp)); Text(t("open_gmaps"), maxLines = 1)
                        }
                    }
                }
                Button(onClick = { store.act { handleSOS(sos.id) } }, modifier = Modifier.fillMaxWidth().height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White)) {
                    Icon(Icons.Filled.Check, null); Spacer(Modifier.width(8.dp)); Text(t("sos_handle"), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SOSLine(icon: ImageVector, text: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(10.dp))
        Text(text?.takeIf { it.isNotBlank() } ?: "—", style = MaterialTheme.typography.bodyLarge)
    }
}
