// MAKS Yönetici – ortak ekran iskeleti, gezinme, küçük yardımcılar
package tr.com.maks.filo.admin

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.User
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.Bad
import tr.com.maks.filo.ui.Badge
import tr.com.maks.filo.ui.InfoBlue
import tr.com.maks.filo.ui.Ok
import tr.com.maks.filo.ui.Warn

// MARK: - Sekme içi gezinme (her sekmenin kendi yığını)
internal sealed interface AdminRoute {
    data class VehicleDetail(val id: String) : AdminRoute
    data class StaffProfile(val id: String) : AdminRoute
    data object Appointments : AdminRoute
    data object StaffList : AdminRoute
    data object Handovers : AdminRoute
    data object Outbox : AdminRoute
}

internal class AdminNav {
    var tab by mutableIntStateOf(0)
    val stacks = List(5) { mutableStateListOf<AdminRoute>() }
    val current: SnapshotStateList<AdminRoute> get() = stacks[tab]
    fun push(r: AdminRoute) { current.add(r) }
    fun pop() { if (current.isNotEmpty()) current.removeAt(current.lastIndex) }
}

/** Başlık çubuğu + içerik (iç içe Scaffold; alt çubuk boşluğunu dıştaki Scaffold verir) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("close")) }
                    else navigationIcon()
                },
                actions = actions,
            )
        },
    ) { pad -> content(pad) }
}

/** Aşağı çekip yenileme */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminRefresh(modifier: Modifier = Modifier, onRefresh: suspend () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { refreshing = true; try { onRefresh() } finally { refreshing = false } } },
        modifier = modifier.fillMaxSize(),
        content = content,
    )
}

/** Canlı / bağlantı yok göstergesi */
@Composable
internal fun AdminLiveDot(store: AdminStore) {
    val c = if (store.live) Ok else Bad
    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Circle, null, tint = c, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (store.live) t("live") else t("offline"), color = c, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

/** Etiket – değer satırı (iOS LabeledContent) */
@Composable
internal fun AdminKV(label: String, value: String) {
    AdminKV(label) { Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End) }
}
@Composable
internal fun AdminKV(label: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

@Composable
internal fun AdminEmpty(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

internal fun adminApptColor(s: String): Color = when (s) {
    "pending" -> Warn; "approved" -> Ok; "rejected", "no_show" -> Bad; "used" -> InfoBlue; else -> Color.Gray
}

@Composable
internal fun AdminStaffState(u: User) {
    val b = u.status?.banUntil
    when {
        b != null -> Badge(t("st_ban", "date" to Fmt.date(b)), Bad)
        u.status?.decision?.status == "pending" -> Badge(t("st_decision"), Warn)
        else -> Badge(t("st_ok"), Ok)
    }
}

internal fun one(v: Double?): String = String.format(java.util.Locale.US, "%.1f", v ?: 0.0)
internal fun ratingText(v: Double?): String = v?.let { one(it) } ?: "—"

/** Sicil + puan + uyarı özeti */
@Composable
internal fun AdminRecordSummary(user: User?) {
    val inc = user?.incidents ?: emptyList()
    val c = if (inc.isEmpty()) Ok else Bad
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.08f)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (inc.isEmpty()) Icons.Filled.GppGood else Icons.Filled.GppBad, null, tint = c, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (inc.isEmpty()) t("clean_record") else t("inc_count", "n" to "${inc.size}"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Text("· ${t("rating")}: ${ratingText(user?.status?.rating?.avg)} · ${t("warnings")}: ${user?.status?.warnings ?: 0}/3",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        inc.takeLast(3).forEach { k ->
            Text("• ${t("inc_" + k.type)} (${Fmt.date(k.date)}): ${k.description ?: ""}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Reddet / Onayla düğme çifti */
@Composable
internal fun AdminDecisionRow(rejectText: String = t("reject"), approveText: String = t("approve"), onReject: () -> Unit, onApprove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onReject, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(rejectText) }
        Spacer(Modifier.weight(1f))
        Button(onClick = onApprove) { Text(approveText) }
    }
}

// MARK: - Aracı zorla serbest bırak (yönetici iptali)
@Composable
internal fun AdminReleaseButton(store: AdminStore, v: Vehicle, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    var ask by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Button(onClick = { note = ""; ask = true }, enabled = !busy, modifier = modifier,
        colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White)) {
        Icon(Icons.Filled.PersonOff, null); Spacer(Modifier.width(8.dp)); Text(t("release_vehicle"))
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            title = { Text(t("release_vehicle")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("release_q", "plate" to v.plate, "name" to (v.driver?.name ?: "-")))
                    OutlinedTextField(note, { note = it }, label = { Text(t("note_opt")) }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    ask = false; busy = true
                    store.act(onDone = { busy = false; onDone() }) { releaseVehicle(v.id, note.trim()) }.invokeOnCompletion { busy = false }
                }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(t("release_vehicle")) }
            },
            dismissButton = { TextButton(onClick = { ask = false }) { Text(t("cancel")) } },
        )
    }
}

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
