// MAKS Filo – ortak arayüz parçaları (iOS Shared/UI.swift + Extras.swift karşılığı)
package tr.com.maks.filo.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch
import tr.com.maks.filo.R
import tr.com.maks.filo.core.AIAnswer
import tr.com.maks.filo.core.Api
import tr.com.maks.filo.core.Biometric
import tr.com.maks.filo.core.SavedLogin
import tr.com.maks.filo.core.t

// MARK: - Türk plakası
@Composable
fun PlateView(plate: String, large: Boolean = false) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White).border(2.dp, Color.Black, RoundedCornerShape(5.dp)).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(if (large) 22.dp else 15.dp).fillMaxHeight().background(Color(0xFF1F4FA8)), contentAlignment = Alignment.BottomCenter) {
                Text("TR", color = Color.White, fontSize = if (large) 10.sp else 7.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 2.dp))
            }
            Text(plate, color = Color.Black, fontWeight = FontWeight.Black, fontSize = if (large) 24.sp else 15.sp, maxLines = 1,
                modifier = Modifier.padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 4.dp else 1.dp))
        }
    }
}

// MARK: - Rozetler
/** color = null → nötr rozet (koyu modda da okunur) */
@Composable
fun Badge(text: String, color: Color? = null) {
    val fg = color ?: MaterialTheme.colorScheme.onSurface
    val bg = color?.copy(alpha = 0.18f) ?: MaterialTheme.colorScheme.surfaceVariant
    Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(bg)
            .then(if (color == null) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp))
}
fun statusText(s: String) = when (s) { "musait" -> t("available"); "kullanimda" -> t("in_use"); "bakimda" -> t("maintenance"); else -> s }
fun statusColor(s: String) = when (s) { "musait" -> Ok; "kullanimda" -> InfoBlue; else -> Warn }
@Composable fun StatusBadge(s: String) = Badge(statusText(s), statusColor(s))
/** Vites rozeti */
@Composable fun GearBadge(g: String?) = Badge(g?.let { "⚙ " + t(it) } ?: "—", if (g == "Otomatik") Color(0xFF6366F1) else null)
@Composable
fun DaysBadge(d: Int?) {
    when {
        d == null -> Badge("—")
        d < 0 -> Badge(t("d_late", "n" to "${-d}"), Bad)
        d <= 30 -> Badge(t("d_left", "n" to "$d"), Warn)
        else -> Badge(t("d_days", "n" to "$d"), Ok)
    }
}
@Composable
fun Stars(value: Double, size: Dp = 16.dp) {
    Row { for (i in 1..5) Icon(Icons.Filled.Star, null, tint = if (value >= i - 0.25) Gold else MaterialTheme.colorScheme.outline, modifier = Modifier.size(size)) }
}

// MARK: - Bilgi şeridi / kart
@Composable
fun InfoStrip(icon: ImageVector, text: String, color: Color = InfoBlue) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.12f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color); Spacer(Modifier.width(10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
/** El yapımı hissi için hafif düzensiz köşeli kart */
val CardShape = RoundedCornerShape(topStart = 20.dp, topEnd = 16.dp, bottomEnd = 20.dp, bottomStart = 14.dp)
@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), shape = CardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
@Composable
fun SectionTitle(text: String) { Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) }

// MARK: - Logo / giriş arka planı
@Composable
fun LogoBadge(size: Dp = 104.dp) {
    Image(painterResource(R.drawable.logo), "MAKS", contentScale = ContentScale.Fit,
        modifier = Modifier.size(size).shadow(10.dp, RoundedCornerShape(size * 0.26f)).clip(RoundedCornerShape(size * 0.26f)).background(Color.White).padding(size * 0.08f))
}
@Composable
fun LoginBackground(content: @Composable BoxScope.() -> Unit) {
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(bg)
        .background(Brush.radialGradient(listOf(Gold.copy(alpha = 0.18f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(0f, 0f), radius = 900f))
        .background(Brush.radialGradient(listOf(Brand.copy(alpha = 0.20f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(1400f, 2600f), radius = 1100f)),
        content = content)
}

/** Dil ve tema seçicileri (giriş ekranlarının üstünde) */
@Composable
fun LangThemeRow(lang: String, theme: String, onLang: (String) -> Unit, onTheme: (String) -> Unit) {
    var lOpen by remember { mutableStateOf(false) }
    var tOpen by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            AssistChip(onClick = { lOpen = true }, label = { Text(when (lang) { "en" -> "English"; "ar" -> "العربية"; else -> "Türkçe" }) }, leadingIcon = { Icon(Icons.Filled.Language, null) })
            DropdownMenu(lOpen, { lOpen = false }) {
                listOf("tr" to "Türkçe", "en" to "English", "ar" to "العربية").forEach { (k, n) -> DropdownMenuItem(text = { Text(n) }, onClick = { lOpen = false; onLang(k) }) }
            }
        }
        Box {
            AssistChip(onClick = { tOpen = true }, label = { Text(t(when (theme) { "light" -> "th_light"; "dark" -> "th_dark"; else -> "th_auto" })) }, leadingIcon = { Icon(Icons.Filled.Contrast, null) })
            DropdownMenu(tOpen, { tOpen = false }) {
                listOf("light" to "th_light", "dark" to "th_dark", "auto" to "th_auto").forEach { (k, n) -> DropdownMenuItem(text = { Text(t(n)) }, onClick = { tOpen = false; onTheme(k) }) }
            }
        }
    }
}

// MARK: - QR üretici
fun qrBitmap(text: String, size: Int = 512): Bitmap? = try {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    bmp
} catch (e: Exception) { null }
@Composable
fun QrImage(text: String, size: Dp = 120.dp) {
    val bmp = remember(text) { qrBitmap(text) }
    if (bmp != null) Image(bmp.asImageBitmap(), "QR", modifier = Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(6.dp))
}

// MARK: - Google Haritalar (SOS ve konumlar)
fun openGoogleMaps(c: Context, lat: Double, lng: Double) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng(SOS)")).setPackage("com.google.android.apps.maps")
    try { c.startActivity(app) } catch (e: Exception) {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")))
    }
}
fun dial(c: Context, phone: String) { c.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' }))) }
fun initials(name: String) = name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

// MARK: - Biyometrik giriş düğmesi
@Composable
fun BiometricLoginButton(kind: String, onUnlock: suspend (SavedLogin) -> Unit) {
    val scope = rememberCoroutineScope()
    if (Biometric.available() && Biometric.enabled(kind)) {
        OutlinedButton(onClick = { scope.launch { Biometric.unlock(kind)?.let { onUnlock(it) } } }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text(t("bio_login", "type" to t("bio_name_android")))
        }
    }
}
/** "Parmak izi ile hızlı giriş açılsın mı?" sorusu */
@Composable
fun BiometricOfferDialog(show: Boolean, onAnswer: (Boolean) -> Unit) {
    if (!show) return
    AlertDialog(onDismissRequest = { onAnswer(false) },
        title = { Text(t("bio_enable", "type" to t("bio_name_android"))) },
        icon = { Icon(Icons.Filled.Fingerprint, null) },
        confirmButton = { TextButton({ onAnswer(true) }) { Text(t("yes")) } },
        dismissButton = { TextButton({ onAnswer(false) }) { Text(t("no")) } })
}

// MARK: - Sunucu ayarı (otomatik bulunur; gerekirse yeniden aranır)
@Composable
fun ServerSection(api: Api) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(api.baseURL) }
    var busy by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t("server_url"), fontWeight = FontWeight.Bold)
        var saved by remember { mutableStateOf(false) }
        OutlinedTextField(url, { url = it; saved = false }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("https://….trycloudflare.com") },
            textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            trailingIcon = { TextButton({ api.baseURL = Api.normalize(url); url = api.baseURL; saved = true }) { Text(if (saved) t("saved_ok") else t("save")) } })
        OutlinedButton(onClick = { scope.launch { busy = true; api.rediscover(); url = api.baseURL; busy = false } }) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Wifi, null)
            Spacer(Modifier.width(8.dp)); Text(t("find_again"))
        }
        Text(t("server_auto"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Giriş ekranındaki "Sunucu adresi" düğmesi → adres yazma penceresi */
@Composable
fun ServerButton(api: Api) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = true }) { Icon(Icons.Filled.Dns, null); Spacer(Modifier.width(6.dp)); Text(t("server_url")) }
    if (show) AlertDialog(onDismissRequest = { show = false }, confirmButton = { TextButton({ show = false }) { Text(t("ok")) } },
        text = { ServerSection(api) })
}

// MARK: - Yapay zekâ sohbeti (iki panelde)
private data class AIMsg(val mine: Boolean, val text: String, val source: String?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIChatSheet(admin: Boolean, ask: suspend (String) -> AIAnswer, onDismiss: () -> Unit) {
    val chips = if (admin) listOf("ai_q_summary", "ai_q_insp", "ai_q_who", "ai_q_issues", "ai_q_pending") else listOf("ai_q_avail", "ai_q_mine", "ai_q_appt", "ai_q_rules", "ai_q_auto")
    val log = remember { mutableStateListOf<AIMsg>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    fun send(q0: String) {
        val q = q0.trim(); if (q.isEmpty() || busy) return
        input = ""; log.add(AIMsg(true, q, null)); busy = true
        scope.launch {
            try { val r = ask(q); log.add(AIMsg(false, r.answer, r.source)) } catch (e: Exception) { log.add(AIMsg(false, e.message ?: "?", null)) }
            busy = false; listState.animateScrollToItem(maxOf(0, log.size - 1))
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(BrandDark), contentAlignment = Alignment.Center) { Icon(Icons.Filled.AutoAwesome, null, tint = Gold) }
                Spacer(Modifier.width(10.dp))
                Column { Text(t("ai_title"), style = MaterialTheme.typography.titleLarge); Text(t("ai_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 380.dp).padding(vertical = 10.dp), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(log) { m ->
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                        Text(m.text, color = if (m.mine) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(16.dp)).background(if (m.mine) Brand else MaterialTheme.colorScheme.surfaceVariant).padding(12.dp))
                        m.source?.let { Text(if (it == "claude") t("ai_source_claude") else t("ai_source_local"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (busy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(t("ai_thinking")) } }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(chips) { k -> SuggestionChip(onClick = { send(t(k)) }, label = { Text(t(k)) }) } }
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, placeholder = { Text(t("ai_ph")) }, modifier = Modifier.weight(1f), maxLines = 4)
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onClick = { send(input) }, enabled = !busy && input.isNotBlank()) { Icon(Icons.Filled.AutoAwesome, t("ai_send")) }
            }
        }
    }
}
/** Sağ altta yüzen yapay zekâ düğmesi */
@Composable
fun AIFab(onClick: () -> Unit) {
    FloatingActionButton(onClick = onClick, containerColor = BrandDark, contentColor = Gold, shape = CircleShape) { Icon(Icons.Filled.AutoAwesome, t("ai_title")) }
}

/** "← Giriş türünü değiştir" */
@Composable
fun BackToRoleButton(onClick: () -> Unit) { TextButton(onClick = onClick) { Text(t("change_role")) } }
