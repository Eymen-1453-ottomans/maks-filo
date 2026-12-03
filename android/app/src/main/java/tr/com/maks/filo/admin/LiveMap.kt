// MAKS Yönetici – canlı GPS haritası (osmdroid / OpenStreetMap)
package tr.com.maks.filo.admin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.Bad
import tr.com.maks.filo.ui.Brand
import tr.com.maks.filo.ui.CardBox
import tr.com.maks.filo.ui.Gold
import tr.com.maks.filo.ui.PlateView
import tr.com.maks.filo.ui.StatusBadge
import tr.com.maks.filo.ui.dial
import tr.com.maks.filo.ui.statusColor
import java.io.File

@Composable
internal fun AdminLiveMap(store: AdminStore) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = store.vehicles.firstOrNull { it.id == selectedId }
    AdminScreen(
        t("live_map"),
        navigationIcon = { AdminLiveDot(store) },
        actions = {
            TextButton(onClick = { store.act { setSim(!simOn) } },
                colors = ButtonDefaults.textButtonColors(contentColor = if (store.simOn) Bad else MaterialTheme.colorScheme.primary)) {
                Icon(if (store.simOn) Icons.Filled.StopCircle else Icons.Filled.LocationOn, null); Spacer(Modifier.width(4.dp))
                Text(if (store.simOn) t("sim_stop") else t("sim_start"), maxLines = 1)
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            AdminMap(store.vehicles, selectedId, onSelect = { selectedId = it }, modifier = Modifier.fillMaxSize())
            if (selected != null) {
                Box(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 84.dp)) {
                    SelectedVehicleCard(store, selected) { selectedId = null }
                }
            }
        }
    }
}

@Composable
private fun SelectedVehicleCard(store: AdminStore, v: Vehicle, onClose: () -> Unit) {
    val ctx = LocalContext.current
    CardBox(Modifier.shadow(6.dp, tr.com.maks.filo.ui.CardShape)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlateView(v.plate); Spacer(Modifier.width(8.dp))
            Text("${v.brand} ${v.model}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            StatusBadge(v.status)
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, t("close")) }
        }
        v.driver?.let { d ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Person, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(d.name, modifier = Modifier.weight(1f))
                d.phone?.takeIf { it.isNotBlank() }?.let { p -> IconButton(onClick = { dial(ctx, p) }) { Icon(Icons.Filled.Phone, t("call"), tint = MaterialTheme.colorScheme.primary) } }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val parts = mutableListOf<String>()
            v.lastLocation?.let { l -> parts.add(Fmt.ago(l.ts)); l.speed?.let { s -> parts.add("${s.toInt()} ${t("speed")}") } }
            v.route?.let { r -> parts.add("${t("planned_route")}: ${r.destName ?: ""}") }
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), maxLines = 2)
            v.gpsKm?.let { g -> Text("${t("gps_km_l")}: ${one(g)} km", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
        }
        if (v.status == "kullanimda" || v.driver != null) AdminReleaseButton(store, v, Modifier.fillMaxWidth())
    }
}

/** Araç işaretçileri, planlanan güzergâhlar (kesikli yeşil) ve seçili aracın izi (altın) */
@Composable
internal fun AdminMap(vehicles: List<Vehicle>, selectedId: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = ctx.resources.displayMetrics.density
    val fitted = remember { mutableStateOf(false) }
    val onSelectState = rememberUpdatedState(onSelect)
    val map = remember {
        Configuration.getInstance().apply {
            userAgentValue = ctx.packageName
            osmdroidBasePath = File(ctx.cacheDir, "osmdroid")
            osmdroidTileCache = File(ctx.cacheDir, "osmdroid/tiles")
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            controller.setZoom(11.0)
            controller.setCenter(GeoPoint(41.015, 28.979))
        }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) { Lifecycle.Event.ON_RESUME -> map.onResume(); Lifecycle.Event.ON_PAUSE -> map.onPause(); else -> {} }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) map.onResume()
        onDispose { lifecycle.removeObserver(obs); map.onPause(); map.onDetach() }
    }
    AndroidView(factory = { map }, modifier = modifier, update = { mv ->
        mv.overlays.clear()
        // Planlanan güzergâhlar
        for (v in vehicles) {
            val c = v.route?.coords ?: continue
            if (c.size < 2) continue
            val line = Polyline(mv)
            line.setPoints(c.filter { it.size >= 2 }.map { GeoPoint(it[0], it[1]) })
            line.outlinePaint.apply {
                color = Brand.copy(alpha = 0.8f).toArgb(); strokeWidth = 4 * density; strokeCap = Paint.Cap.ROUND
                pathEffect = DashPathEffect(floatArrayOf(10 * density, 8 * density), 0f)
            }
            mv.overlays.add(line)
        }
        // Seçili aracın izi
        vehicles.firstOrNull { it.id == selectedId }?.track?.takeIf { it.size > 1 }?.let { tr ->
            val line = Polyline(mv)
            line.setPoints(tr.filter { it.size >= 2 }.map { GeoPoint(it[0], it[1]) })
            line.outlinePaint.apply { color = Gold.toArgb(); strokeWidth = 5 * density; strokeCap = Paint.Cap.ROUND }
            mv.overlays.add(line)
        }
        // Araçlar
        val pts = mutableListOf<GeoPoint>()
        for (v in vehicles) {
            val l = v.lastLocation ?: continue
            val p = GeoPoint(l.lat, l.lng); pts.add(p)
            val m = Marker(mv)
            m.position = p
            m.title = v.plate
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.icon = carIcon(mv.context, statusColor(v.status).toArgb(), if (v.id == selectedId) 1.25f else 1f)
            m.setOnMarkerClickListener { _, _ -> onSelectState.value(v.id); true }
            mv.overlays.add(m)
        }
        // İlk açılışta tüm araçları göster
        if (!fitted.value && pts.isNotEmpty()) {
            fitted.value = true
            mv.post {
                if (pts.size == 1) { mv.controller.setZoom(14.0); mv.controller.setCenter(pts[0]) }
                else try { mv.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts).increaseByScale(1.3f), false) } catch (_: Exception) {}
            }
        }
        mv.invalidate()
    })
}

/** Durum renginde, beyaz kenarlı daire + araç simgesi */
private fun carIcon(c: Context, color: Int, scale: Float): BitmapDrawable {
    val d = c.resources.displayMetrics.density
    val size = (34 * d * scale).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    val r = size / 2f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0x55000000; cv.drawCircle(r, r + d, r - d, p)
    p.color = android.graphics.Color.WHITE; cv.drawCircle(r, r, r - d, p)
    p.color = color; cv.drawCircle(r, r, r - 4 * d * scale, p)
    p.color = android.graphics.Color.WHITE; p.textAlign = Paint.Align.CENTER; p.textSize = 15 * d * scale
    val fm = p.fontMetrics
    cv.drawText("🚗", r, r - (fm.ascent + fm.descent) / 2, p)
    return BitmapDrawable(c.resources, bmp)
}
