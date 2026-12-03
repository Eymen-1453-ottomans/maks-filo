// MAKS Yönetici – genel bakış: sayılar, uyarılar, teslim akışı
package tr.com.maks.filo.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.Bad
import tr.com.maks.filo.ui.Badge
import tr.com.maks.filo.ui.BrandDark
import tr.com.maks.filo.ui.CardBox
import tr.com.maks.filo.ui.DaysBadge
import tr.com.maks.filo.ui.Gold
import tr.com.maks.filo.ui.InfoBlue
import tr.com.maks.filo.ui.InfoStrip
import tr.com.maks.filo.ui.Ok
import tr.com.maks.filo.ui.PlateView
import tr.com.maks.filo.ui.Warn

private class AlertRow(val id: String, val plate: String, val text: String, val badge: @Composable () -> Unit)

@Composable
internal fun AdminDashboard(store: AdminStore) {
    AdminScreen(t("nav_dash"), actions = { AdminLiveDot(store) }) { pad ->
        AdminRefresh(Modifier.padding(pad), onRefresh = { store.load() }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                store.error?.let { InfoStrip(Icons.Filled.WifiOff, it, Bad) }
                val v = store.vehicles
                val stats = listOf(
                    Triple(t("total"), "${v.size}", BrandDark),
                    Triple(t("in_use"), "${v.count { it.status == "kullanimda" }}", InfoBlue),
                    Triple(t("available"), "${v.count { it.status == "musait" }}", Ok),
                    Triple(t("maintenance"), "${v.count { it.status == "bakimda" }}", Warn),
                    Triple(t("open_issues"), "${v.sumOf { it.issues?.size ?: 0 }}", Bad),
                    Triple(t("pending_appts"), "${store.ov?.appointments?.count { it.status == "pending" } ?: 0}", Gold),
                )
                stats.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (title, value, color) -> StatCard(title, value, color, Modifier.weight(1f)) }
                    }
                }
                CardBox {
                    CardHeader(Icons.Filled.Warning, t("alerts"))
                    val alerts = alertRows(store)
                    if (alerts.isEmpty()) AdminEmpty(t("no_alerts"))
                    alerts.forEach { a ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlateView(a.plate); Spacer(Modifier.width(8.dp))
                            Text(a.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(6.dp)); a.badge()
                        }
                    }
                }
                CardBox {
                    CardHeader(Icons.AutoMirrored.Filled.ListAlt, t("feed_title"))
                    val feed = (store.ov?.events ?: emptyList()).filter { it.type in listOf("handover_completed", "return_completed") }.take(30)
                    if (feed.isEmpty()) AdminEmpty(t("feed_empty"))
                    feed.forEachIndexed { idx, e ->
                        val issues = e.data.adminField("issues").adminStrings
                        val bad = issues.isNotEmpty()
                        val pick = e.type == "handover_completed"
                        val icon: ImageVector = if (bad) Icons.Filled.Warning else if (pick) Icons.Filled.CheckCircle else Icons.AutoMirrored.Filled.Undo
                        val c = if (bad) Bad else if (pick) Ok else InfoBlue
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(icon, null, tint = c, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(adminEventTitle(e), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                if (bad) Text(issues.joinToString(" · ") { t("ck_$it") }, style = MaterialTheme.typography.bodySmall, color = Bad)
                                Text(Fmt.ago(e.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (idx < feed.lastIndex) HorizontalDivider()
                    }
                }
                Spacer(Modifier.height(72.dp))   // yapay zekâ düğmesi için boşluk
            }
        }
    }
}

@Composable
private fun CardHeader(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatCard(title: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface).height(IntrinsicSize.Min)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

private fun alertRows(store: AdminStore): List<AlertRow> {
    val out = mutableListOf<AlertRow>()
    for (s in store.ov?.sos ?: emptyList()) if (s.status == "open")
        out.add(AlertRow(s.id, s.plate ?: "SOS", t("a_sos") + " · " + (s.userName ?: "")) { Badge("SOS", Bad) })
    for (v in store.vehicles) {
        for (i in v.issues ?: emptyList()) {
            val items = (i.items ?: emptyList()).joinToString(", ") { t("ck_$it") }
            out.add(AlertRow(v.id + i.id, v.plate, t("a_issue") + ": " + items) { Badge(t("tag_bad"), Bad) })
        }
        v.inspectionDays?.let { d -> if (d <= 30) out.add(AlertRow(v.id + "i", v.plate, t("a_insp")) { DaysBadge(d) }) }
        v.insuranceDays?.let { d -> if (d <= 30) out.add(AlertRow(v.id + "s", v.plate, t("a_ins")) { DaysBadge(d) }) }
        val m = v.mtv
        val d = m?.days
        if (m != null && m.status != "ok" && d != null) {
            val overdue = m.status == "overdue"
            out.add(AlertRow(v.id + "m", v.plate, t("a_mtv")) {
                Badge(if (overdue) t("mtv_overdue", "n" to "${-d}") else t("mtv_due", "n" to "$d"), if (overdue) Bad else Warn)
            })
        }
    }
    return out
}
