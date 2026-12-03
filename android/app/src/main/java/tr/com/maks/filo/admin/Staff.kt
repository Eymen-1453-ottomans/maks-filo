// MAKS Yönetici – personel listesi, personel profili (sicil, puanlar, kart: QR + NFC)
package tr.com.maks.filo.admin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import tr.com.maks.filo.core.RatingItem
import tr.com.maks.filo.core.User
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.Bad
import tr.com.maks.filo.ui.Badge
import tr.com.maks.filo.ui.Brand
import tr.com.maks.filo.ui.BrandDark
import tr.com.maks.filo.ui.CardBox
import tr.com.maks.filo.ui.Gold
import tr.com.maks.filo.ui.InfoStrip
import tr.com.maks.filo.ui.Ok
import tr.com.maks.filo.ui.QrImage
import tr.com.maks.filo.ui.SectionTitle
import tr.com.maks.filo.ui.Stars
import tr.com.maks.filo.ui.Warn
import tr.com.maks.filo.ui.initials
import tr.com.maks.filo.ui.qrBitmap
import tr.com.maks.filo.core.Fmt
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// MARK: - Personel listesi
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AdminStaffList(store: AdminStore, nav: AdminNav, onBack: () -> Unit) {
    var toDelete by remember { mutableStateOf<User?>(null) }
    AdminScreen(t("nav_staff"), onBack = onBack) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(store.ov?.staff ?: emptyList(), key = { it.id }) { u ->
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .combinedClickable(onClick = { nav.push(AdminRoute.StaffProfile(u.id)) }, onLongClick = { menu = true })) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).clip(CircleShape).background(Brand), contentAlignment = Alignment.Center) {
                                    Text(initials(u.name), color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(u.name, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Filled.Phone, null, Modifier.size(13.dp), tint = if (u.phoneVerified == true) Ok else Warn)
                                        Spacer(Modifier.width(3.dp))
                                        Icon(Icons.Filled.Email, null, Modifier.size(13.dp), tint = if (u.emailVerified == true) Ok else Warn)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        u.status?.rating?.avg?.let { Stars(it, 11.dp) }
                                        Text("${t("warnings")}: ${u.status?.warnings ?: 0}/3", style = MaterialTheme.typography.labelSmall)
                                        val n = u.incidents?.size ?: 0
                                        if (n > 0) Badge(t("inc_count", "n" to "$n"), Bad)
                                    }
                                    AdminStaffState(u)
                                }
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                            }
                        }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(t("delete_staff"), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; toDelete = u })
                        }
                    }
                }
            }
        }
    }
    toDelete?.let { u ->
        DeleteStaffDialog(u.name, onDismiss = { toDelete = null }) {
            toDelete = null
            store.act { deleteStaff(u.id); banner = t("staff_deleted") }
        }
    }
}

@Composable
private fun DeleteStaffDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Delete, null) },
        title = { Text(t("delete_staff")) },
        text = { Text(t("delete_staff_q", "name" to name)) },
        confirmButton = { TextButton(onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(t("delete_staff")) } },
        dismissButton = { TextButton(onDismiss) { Text(t("cancel")) } },
    )
}

// MARK: - Personel profili
private val incidentTypes = listOf("kaza", "ceza", "hasar", "sicil", "ehliyet", "diger")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminStaffProfile(store: AdminStore, userId: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf<User?>(null) }
    var ratings by remember { mutableStateOf<List<RatingItem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var incType by remember { mutableStateOf("kaza") }
    var incDate by remember { mutableStateOf(LocalDate.now()) }
    var incDesc by remember { mutableStateOf("") }
    var typeOpen by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }

    suspend fun reload() {
        try { val (u, r) = store.staffProfile(userId); user = u; ratings = r; error = null } catch (e: Exception) { error = e.message }
    }
    fun act(block: suspend AdminStore.() -> Unit) { store.act(onDone = { scope.launch { reload() } }, block = block) }
    LaunchedEffect(userId) { reload() }

    AdminScreen(user?.name ?: "", onBack = onBack) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { reload() }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                error?.let { InfoStrip(Icons.Filled.Warning, it, Bad) }
                val u = user
                if (u == null && error == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                if (u != null) {
                    CardBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(u.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); AdminStaffState(u)
                        }
                        AdminKV(t("tc"), u.tc ?: "—")
                        AdminKV(t("phone"), u.phone ?: "—")
                        AdminKV(t("email"), u.email ?: "—")
                        AdminKV(t("department"), u.department ?: "—")
                        AdminKV(t("rating"), ratingText(u.status?.rating?.avg))
                        AdminKV(t("warnings"), "${u.status?.warnings ?: 0}/3")
                        AdminKV(t("v_phone")) { VerifiedBadge(u.phoneVerified == true) }
                        AdminKV(t("v_email")) { VerifiedBadge(u.emailVerified == true) }
                        if (u.status?.decision?.status == "pending") {
                            AdminDecisionRow(rejectText = t("deny"), approveText = t("allow"),
                                onReject = { act { decideRating(u.id, false) } }, onApprove = { act { decideRating(u.id, true) } })
                        }
                        if (u.status?.banUntil != null || (u.status?.warnings ?: 0) > 0) {
                            OutlinedButton(onClick = { act { unban(u.id) } }) { Icon(Icons.Filled.LockOpen, null); Spacer(Modifier.width(6.dp)); Text(t("unban")) }
                        }
                    }

                    AdminStaffCardSection(store, u) { scope.launch { reload() } }

                    SectionTitle(t("record_title"))
                    CardBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t("req_approval"), modifier = Modifier.weight(1f))
                            Switch(checked = u.requiresApproval == true, onCheckedChange = { on -> act { setRequiresApproval(u.id, on) } })
                        }
                        HorizontalDivider()
                        val inc = u.incidents ?: emptyList()
                        if (inc.isEmpty()) AdminEmpty(t("no_incidents"))
                        inc.forEach { k ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${t("inc_" + k.type)} · ${Fmt.date(k.date)}", fontWeight = FontWeight.Bold, color = Bad)
                                    Text(k.description ?: "", style = MaterialTheme.typography.bodyMedium)
                                }
                                IconButton(onClick = { act { deleteIncident(u.id, k.id) } }) { Icon(Icons.Filled.Delete, t("del"), tint = MaterialTheme.colorScheme.error) }
                            }
                        }
                        Text(t("kvkk"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    SectionTitle(t("add_incident"))
                    CardBox {
                        ExposedDropdownMenuBox(expanded = typeOpen, onExpandedChange = { typeOpen = it }) {
                            OutlinedTextField(t("inc_$incType"), {}, readOnly = true, label = { Text(t("incidents")) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeOpen) },
                                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable))
                            ExposedDropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                                incidentTypes.forEach { k -> DropdownMenuItem(text = { Text(t("inc_$k")) }, onClick = { incType = k; typeOpen = false }) }
                            }
                        }
                        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text("${t("date")}: ${Fmt.date(incDate.toString())}")
                        }
                        OutlinedTextField(incDesc, { incDesc = it }, label = { Text(t("inc_desc")) }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                        Button(onClick = {
                            val d = incDesc
                            store.act(onDone = { incDesc = ""; scope.launch { reload() } }) { addIncident(u.id, incType, incDate.toString(), d) }
                        }, enabled = incDesc.isNotBlank()) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(t("add_incident")) }
                    }

                    SectionTitle(t("ratings_received"))
                    CardBox {
                        if (ratings.isEmpty()) AdminEmpty(t("no_ratings"))
                        ratings.forEachIndexed { idx, r ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Stars(r.score.toDouble()); Spacer(Modifier.weight(1f)); Text(Fmt.date(r.ts), style = MaterialTheme.typography.labelSmall)
                            }
                            Text((r.comment?.let { "“$it” · " } ?: "") + t("rated_by", "name" to (r.fromName ?: "")), style = MaterialTheme.typography.labelMedium)
                            if (idx < ratings.lastIndex) HorizontalDivider()
                        }
                    }

                    OutlinedButton(onClick = { askDelete = true }, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(8.dp)); Text(t("delete_staff"))
                    }
                    Spacer(Modifier.height(72.dp))
                }
            }
        }
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = incDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { incDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text(t("ok")) }
            },
            dismissButton = { TextButton({ pickDate = false }) { Text(t("cancel")) } },
        ) { DatePicker(state) }
    }
    if (askDelete) {
        DeleteStaffDialog(user?.name ?: "", onDismiss = { askDelete = false }) {
            askDelete = false
            store.act(onDone = onBack) { deleteStaff(userId); banner = t("staff_deleted") }
        }
    }
}

@Composable
private fun VerifiedBadge(ok: Boolean) = Badge(if (ok) t("verified") else t("not_verified"), if (ok) Ok else Warn)

// MARK: - Personel kartı (QR + NFC). Personel araç alırken/iade ederken bu kartı okutur.
@Composable
internal fun AdminStaffCardSection(store: AdminStore, user: User, reload: () -> Unit) {
    val ctx = LocalContext.current
    val code = user.cardCode ?: ""
    val payload = "MAKS-P:$code"
    var info by remember { mutableStateOf<String?>(null) }
    var askNew by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    val activity = remember(ctx) { ctx.findActivity() }
    val adapter = remember(ctx) { try { NfcAdapter.getDefaultAdapter(ctx) } catch (e: Exception) { null } }

    fun stopNfc() {
        waiting = false
        try { if (activity != null) adapter?.disableReaderMode(activity) } catch (_: Exception) {}
    }
    DisposableEffect(Unit) { onDispose { if (waiting) try { if (activity != null) adapter?.disableReaderMode(activity) } catch (_: Exception) {} } }

    fun writeNfc() {
        if (adapter == null || activity == null || code.isEmpty()) { info = t("nfc_unsupported"); return }
        if (!adapter.isEnabled) { info = t("nfc_unsupported"); return }
        info = t("nfc_wait"); waiting = true
        val main = Handler(Looper.getMainLooper())
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        adapter.enableReaderMode(activity, { tag: Tag ->
            val res = writeTag(tag, payload)
            main.post { stopNfc(); info = res ?: t("nfc_written") }
        }, flags, null)
    }

    SectionTitle(t("staff_card"))
    CardBox {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(BrandDark, Brand))).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            QrImage(payload, 104.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(user.name, color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(user.department ?: "", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                Text(code.ifEmpty { "—" }, color = Gold, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("MAKS Filo", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
            }
        }
        FilledTonalButton(onClick = { shareQr(ctx, payload, user.name, code) }, enabled = code.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Print, null); Spacer(Modifier.width(8.dp)); Text(t("print_card"))
        }
        if (waiting) {
            OutlinedButton(onClick = { stopNfc(); info = null }, modifier = Modifier.fillMaxWidth()) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(t("cancel"))
            }
        } else {
            OutlinedButton(onClick = { writeNfc() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Nfc, null); Spacer(Modifier.width(8.dp)); Text(t("write_card_nfc"))
            }
        }
        OutlinedButton(onClick = { askNew = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Icon(Icons.Filled.Autorenew, null); Spacer(Modifier.width(8.dp)); Text(t("new_card"))
        }
        info?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(t("card_info"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (askNew) {
        AlertDialog(
            onDismissRequest = { askNew = false },
            icon = { Icon(Icons.Filled.Autorenew, null) },
            title = { Text(t("new_card")) },
            text = { Text(t("new_card_q")) },
            confirmButton = {
                TextButton({ askNew = false; store.act(onDone = reload) { newCard(user.id) } },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(t("new_card")) }
            },
            dismissButton = { TextButton({ askNew = false }) { Text(t("cancel")) } },
        )
    }
}

/** NDEF metin kaydı yazar; hata varsa mesaj döner (bağlayıcı iş parçacığında çalışır) */
private fun writeTag(tag: Tag, payload: String): String? {
    val msg = NdefMessage(arrayOf(NdefRecord.createTextRecord("en", payload)))
    return try {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.connect()
            try {
                if (!ndef.isWritable) return "NFC: read-only"
                if (ndef.maxSize < msg.toByteArray().size) return "NFC: tag too small"
                ndef.writeNdefMessage(msg)
            } finally { try { ndef.close() } catch (_: Exception) {} }
            null
        } else {
            val f = NdefFormatable.get(tag) ?: return t("nfc_unsupported")
            f.connect()
            try { f.format(msg) } finally { try { f.close() } catch (_: Exception) {} }
            null
        }
    } catch (e: Exception) { "NFC: " + (e.message ?: e.javaClass.simpleName) }
}

/** QR kodunu PNG olarak paylaş / yazdır (FileProvider: ${packageName}.files → cache/captures) */
private fun shareQr(ctx: Context, payload: String, name: String, code: String) {
    val bmp = qrBitmap(payload, 1024) ?: return
    try {
        val dir = File(ctx.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "card_${code.ifEmpty { "x" }}.png")
        FileOutputStream(file).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "$name · $code")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, t("print_card"))
        if (ctx !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    } catch (_: Exception) {}
}
