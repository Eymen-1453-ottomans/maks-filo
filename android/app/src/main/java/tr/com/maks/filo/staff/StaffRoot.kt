// MAKS Personel – giriş noktası, giriş ekranı, şifremi unuttum, iletişim doğrulama
@file:OptIn(ExperimentalMaterial3Api::class)

package tr.com.maks.filo.staff

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tr.com.maks.filo.LocalAppState
import tr.com.maks.filo.core.Biometric
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*
import tr.com.maks.filo.ui.Badge

/** Personel uygulamasının kökü (MainActivity çağırır) */
@Composable
fun StaffRoot(onSwitchRole: () -> Unit) {
    val store: StaffStore = viewModel()
    LaunchedEffect(Unit) { store.boot() }
    val u = store.user
    when {
        !store.booted -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        u == null -> StaffLoginScreen(store, onSwitchRole)
        !u.isVerified && !store.verifySkipped -> StaffVerifyGate(store)
        else -> StaffMain(store, onSwitchRole)
    }
}

// MARK: - Giriş
@Composable
private fun StaffLoginScreen(store: StaffStore, onSwitchRole: () -> Unit) {
    val app = LocalAppState.current
    val scope = rememberCoroutineScope()
    var tc by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showForgot by remember { mutableStateOf(false) }
    var bioAsk by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }

    suspend fun doLogin(fromBio: Boolean) {
        busy = true; error = null
        val id = tc.trim(); val pw = password
        try {
            // Önce parmak izi sorusu, sonra oturum açılır (giriş ekranı kapanmadan önce)
            store.checkLogin(id, pw)
            if (!fromBio && Biometric.available() && !Biometric.enabled("staff")) {
                val d = CompletableDeferred<Boolean>()
                bioAsk = d
                if (d.await()) Biometric.enable("staff", id, pw)
            }
            store.login(id, pw)
        } catch (e: Exception) { error = e.message }
        busy = false
    }

    LoginBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BackToRoleButton(onSwitchRole)
                Spacer(Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { LangThemeRow(app.lang, app.theme, app::setLanguage, app::setThemeMode) }
            LogoBadge(104.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("s_login_title"), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(t("s_login_sub"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Surface(shape = RoundedCornerShape(22.dp), tonalElevation = 2.dp, shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    error?.let { InfoStrip(Icons.Filled.Warning, it, Bad) }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(tc, { v -> tc = v.filter { it.isDigit() }.take(11) }, label = { Text(t("tc_ph")) }, singleLine = true,
                            leadingIcon = { Icon(Icons.Filled.Badge, null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(password, { password = it }, label = { Text(t("pw_ph")) }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Lock, null) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    Button(onClick = { scope.launch { doLogin(false) } }, enabled = !busy && tc.length == 11 && password.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(8.dp)) }
                        Icon(Icons.Filled.Key, null); Spacer(Modifier.width(8.dp)); Text(t("login"), fontWeight = FontWeight.Bold)
                    }
                    BiometricLoginButton("staff") { s -> tc = s.id; password = s.password; doLogin(true) }
                    TextButton(onClick = { showForgot = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, null); Spacer(Modifier.width(6.dp)); Text(t("forgot_link"), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Wifi, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(t("server_auto"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ServerButton(store.api)
        }
    }
    BiometricOfferDialog(bioAsk != null) { yes -> bioAsk?.complete(yes); bioAsk = null }
    if (showForgot) ForgotPasswordSheet(store, tc) { showForgot = false }
}

@Composable
private fun ForgotPasswordSheet(store: StaffStore, prefillTC: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tc by remember { mutableStateOf(prefillTC) }
    var phone by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("fp_title"), style = MaterialTheme.typography.titleLarge)
            if (sent) {
                InfoStrip(Icons.Filled.CheckCircle, t("fp_sent"), Ok)
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(t("ok")) }
            } else {
                Text(t("fp_text"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(tc, { v -> tc = v.filter { it.isDigit() }.take(11) }, label = { Text(t("tc_no")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it }, label = { Text(t("fp_phone")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text(t("fp_note")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(t("cancel")) }
                    Button(onClick = {
                        scope.launch {
                            busy = true; error = null
                            try { store.forgotPassword(tc, phone, note); sent = true } catch (e: Exception) { error = e.message }
                            busy = false
                        }
                    }, enabled = tc.length == 11 && !busy, modifier = Modifier.weight(1f)) { Text(t("fp_send")) }
                }
            }
        }
    }
}

// MARK: - İletişim doğrulama
/** Girişten sonra, doğrulanmamış personele gösterilir ("Sonra" ile geçilebilir) */
@Composable
private fun StaffVerifyGate(store: StaffStore) {
    val scope = rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(title = { Text(t("contact_info")) },
            actions = { TextButton(onClick = { scope.launch { store.logout() } }) { Text(t("m_logout")) } })
    }) { pad ->
        VerifyContent(store, asSheet = false, modifier = Modifier.padding(pad)) { store.verifySkipped = true }
    }
}

/** Ayarlardan açılan doğrulama sayfası */
@Composable
internal fun VerifySheet(store: StaffStore, onDismiss: () -> Unit) {
    val ok = store.user?.isVerified == true
    var wasVerified by remember { mutableStateOf(ok) }
    LaunchedEffect(ok) { if (ok && !wasVerified) onDismiss(); wasVerified = ok }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        VerifyContent(store, asSheet = true, modifier = Modifier.navigationBarsPadding().imePadding(), onClose = onDismiss)
    }
}

@Composable
private fun VerifyContent(store: StaffStore, asSheet: Boolean, modifier: Modifier = Modifier, onClose: () -> Unit) {
    var showEdit by remember { mutableStateOf(false) }
    val u = store.user
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(12.dp))
            Text(t("verify_title"), style = MaterialTheme.typography.headlineSmall)
        }
        Text(t("verify_text"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        VerifyRow(store, "phone", t("v_phone"), u?.phone, u?.phoneVerified == true)
        VerifyRow(store, "email", t("v_email"), u?.email, u?.emailVerified == true)
        InfoStrip(Icons.Filled.Info, t("test_mode_note"), Warn)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { showEdit = true }) { Icon(Icons.Filled.EditNote, null); Spacer(Modifier.width(6.dp)); Text(t("edit_contact")) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onClose) { Text(if (asSheet) t("close") else t("later")) }
        }
    }
    if (showEdit) ContactEditSheet(store) { showEdit = false }
}

@Composable
private fun VerifyRow(store: StaffStore, channel: String, label: String, value: String?, ok: Boolean) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(tick) { while (wait > 0) { delay(1000); wait -= 1 } }

    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (ok) Ok.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface)
            .border(BorderStroke(1.2.dp, if (ok) Ok.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(Brand.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (channel == "phone") Icons.Filled.Phone else Icons.Filled.Email, null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(value ?: "—", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(6.dp))
            Badge(if (ok) t("verified") else t("not_verified"), if (ok) Ok else Warn)
        }
        if (!ok) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = wait == 0 && !busy, onClick = {
                    scope.launch {
                        busy = true; error = null
                        try {
                            val r = store.sendCode(channel)
                            info = t("code_sent", "to" to (r.to ?: value ?: ""), "n" to "${r.remainingToday ?: 0}")
                            wait = r.cooldown ?: 60; tick++
                        } catch (e: Exception) { error = e.message }
                        busy = false
                    }
                }) { Text(if (wait > 0) t("resend_in", "sec" to "$wait") else t("send_code")) }
                Spacer(Modifier.width(10.dp))
                info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(code, { v -> code = v.filter { it.isDigit() }.take(6) }, placeholder = { Text(t("code_ph6")) }, singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(enabled = code.length == 6 && !busy, onClick = {
                    scope.launch {
                        busy = true; error = null
                        try { store.confirmCode(channel, code); code = "" } catch (e: Exception) { error = e.message }
                        busy = false
                    }
                }) { Text(t("confirm_code")) }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun ContactEditSheet(store: StaffStore, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf(store.user?.phone ?: "") }
    var email by remember { mutableStateOf(store.user?.email ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("edit_contact"), style = MaterialTheme.typography.titleLarge)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(phone, { phone = it }, placeholder = { Text("+90 5xx xxx xx xx") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Phone, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(email, { email = it.trim() }, placeholder = { Text("ad.soyad@maks.com.tr") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Email, null) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                }
            }
            Text(t("verify_needed_banner"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(t("cancel")) }
                Button(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true; error = null
                        try { store.updateContact(email, phone); onDismiss() } catch (e: Exception) { error = e.message }
                        busy = false
                    }
                }, modifier = Modifier.weight(1f)) { Text(t("save")) }
            }
        }
    }
}
