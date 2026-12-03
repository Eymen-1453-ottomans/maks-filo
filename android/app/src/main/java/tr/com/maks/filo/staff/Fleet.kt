// MAKS Personel – müsait araçlar: arama, filtre, OSM haritası, konumum, izlenen yol ve güzergâh oluşturma
@file:OptIn(ExperimentalMaterial3Api::class)

package tr.com.maks.filo.staff

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import tr.com.maks.filo.core.Api
import tr.com.maks.filo.core.JSON
import tr.com.maks.filo.core.L
import tr.com.maks.filo.core.PlannedRoute
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.t
import tr.com.maks.filo.ui.*
import tr.com.maks.filo.ui.Badge
import java.io.File
import java.util.Locale

private fun distanceKm(me: Location?, v: Vehicle): Double? {
    val l = v.lastLocation ?: return null
    me ?: return null
    val r = FloatArray(1)
    Location.distanceBetween(me.latitude, me.longitude, l.lat, l.lng, r)
    return r[0] / 1000.0
}

// MARK: - Araçlar sekmesi
@Composable
internal fun StaffFleetTab(store: StaffStore, nav: StaffNav) {
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableIntStateOf(0) }   // 0 liste, 1 harita
    var query by rememberSaveable { mutableStateOf("") }
    var gear by rememberSaveable { mutableStateOf("") }
    var fuel by rememberSaveable { mutableStateOf("") }
    var sortNear by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        store.requestOnce()
        // Konumlar canlı değişsin: düzenli yenile
        while (true) { store.loadFleet(); delay(8000) }
    }
    val me = StaffLoc.last
    val list = remember(store.fleet, query, gear, fuel, sortNear, me) {
        val q = query.lowercase().replace(" ", "")
        store.fleet.filter { v ->
            (q.isEmpty() || (v.plate + v.brand + v.model).lowercase().replace(" ", "").contains(q)) &&
                (gear.isEmpty() || v.transmission == gear) && (fuel.isEmpty() || v.fuelType == fuel)
        }.sortedWith(compareBy<Vehicle>({ if (it.inUseByMe == true) 0 else 1 }, { if (sortNear) (distanceKm(me, it) ?: Double.MAX_VALUE) else 0.0 }, { it.plate }))
    }
    val fuels = remember(store.fleet) { store.fleet.mapNotNull { it.fuelType }.toSortedSet().toList() }

    fun open(v: Vehicle) {
        error = null
        scope.launch { try { nav.push(StaffVehicleDest(store.lookup(v.plate))) } catch (e: Exception) { error = e.message } }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(4.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(selected = mode == 0, onClick = { mode = 0 }, shape = SegmentedButtonDefaults.itemShape(0, 2),
                icon = { Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(18.dp)) }, label = { Text(t("view_list")) })
            SegmentedButton(selected = mode == 1, onClick = { mode = 1 }, shape = SegmentedButtonDefaults.itemShape(1, 2),
                icon = { Icon(Icons.Filled.Map, null, Modifier.size(18.dp)) }, label = { Text(t("view_map")) })
        }
        OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(t("search_vehicle")) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, t("cancel")) } },
            shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth())
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StaffMenuChip(if (gear.isEmpty()) t("any_gear") else t(gear), gear.isNotEmpty(), Icons.Filled.Settings,
                listOf("" to t("any_gear"), "Otomatik" to t("Otomatik"), "Manuel" to t("Manuel"))) { gear = it }
            StaffMenuChip(if (fuel.isEmpty()) t("any_fuel") else t(fuel), fuel.isNotEmpty(), Icons.Filled.LocalGasStation,
                listOf("" to t("any_fuel")) + fuels.map { it to t(it) }) { fuel = it }
            FilterChip(selected = sortNear, onClick = { sortNear = !sortNear }, label = { Text(if (sortNear) t("sort_near") else t("sort_plate")) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp)) })
        }
        Text(t("only_available"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { InfoStrip(Icons.Filled.Error, it, Bad) }

        if (mode == 0) {
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = { scope.launch { refreshing = true; store.loadFleet(); refreshing = false } },
                modifier = Modifier.fillMaxWidth().weight(1f)) {
                if (list.isEmpty()) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Filled.DirectionsCar, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text(t("no_results"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 88.dp)) {
                        items(list, key = { it.id }) { v -> StaffFleetRow(v, distanceKm(me, v)) { open(v) } }
                    }
                }
            }
        } else {
            StaffFleetMap(store, list, Modifier.fillMaxWidth().weight(1f).padding(bottom = 8.dp)) { open(it) }
        }
    }
}

@Composable
private fun StaffMenuChip(label: String, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = on, onClick = { open = true }, label = { Text(label) },
            leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) }, trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (k, n) -> DropdownMenuItem(text = { Text(n) }, onClick = { open = false; onPick(k) }) }
        }
    }
}

@Composable
private fun StaffFleetRow(v: Vehicle, distance: Double?, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PlateView(v.plate)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${v.brand} ${v.model}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(v.status)
                    GearBadge(v.transmission)
                    v.fuelType?.let { Badge(t(it)) }
                    if (v.inUseByMe == true) Badge(t("mine_badge"), InfoBlue)
                }
                Text("${tr.com.maks.filo.core.Fmt.km(v.km)} · ${t("inspection")}: ${tr.com.maks.filo.core.Fmt.date(v.inspectionDate)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (distance != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.NearMe, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(t("km_away", "d" to String.format(Locale.US, if (distance < 10) "%.1f" else "%.0f", distance)),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                DaysBadge(v.inspectionDays)
            }
        }
    }
}

// MARK: - Harita: müsait araçlar + konumum + izlenen yol + planlanan güzergâh
@Composable
private fun StaffFleetMap(store: StaffStore, vehicles: List<Vehicle>, modifier: Modifier, onOpen: (Vehicle) -> Unit) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { store.loadMyTrack(); delay(15_000) } }
    val located = vehicles.filter { it.lastLocation != null }
    val fitPoints = remember(located.isNotEmpty()) {
        located.map { GeoPoint(it.lastLocation!!.lat, it.lastLocation!!.lng) } + listOfNotNull(StaffLoc.last?.let { GeoPoint(it.latitude, it.longitude) })
    }
    Box(modifier.clip(RoundedCornerShape(18.dp))) {
        StaffMapView(Modifier.fillMaxSize(), vehicles = located, selectedId = selectedId,
            track = store.myTrack?.track, savedRoute = store.myTrack?.route,
            onVehicle = { selectedId = it.id }, onTap = { selectedId = null; true }, fitPoints = fitPoints, fitKey = located.isNotEmpty())
        if (located.isEmpty()) Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) { InfoStrip(Icons.Filled.Info, t("map_empty")) }
        vehicles.firstOrNull { it.id == selectedId }?.let { v ->
            Card(Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth().shadow(6.dp, CardShape), shape = CardShape) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlateView(v.plate); Spacer(Modifier.width(8.dp))
                        Text("${v.brand} ${v.model}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        StatusBadge(v.status)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { GearBadge(v.transmission); v.fuelType?.let { Badge(t(it)) } }
                    Button(onClick = { onOpen(v) }, modifier = Modifier.fillMaxWidth()) { Text(t("open_vehicle"), fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

// MARK: - OSM harita bileşeni (osmdroid)
private fun MapView.whenLaidOut(block: () -> Unit) {
    if (width > 0 && height > 0) block() else addOnFirstLayoutListener { _, _, _, _, _ -> block() }
}

private fun carPin(ctx: Context, color: Int, selected: Boolean): Drawable {
    val d = ctx.resources.displayMetrics.density
    val size = ((if (selected) 42 else 32) * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f; val cy = size / 2f
    p.color = android.graphics.Color.WHITE; c.drawCircle(cx, cy, size / 2f, p)
    p.color = color; c.drawCircle(cx, cy, size / 2f - 3 * d, p)
    // Basit araba simgesi: gövde + kabin + tekerlekler
    val w = size * 0.50f; val h = size * 0.18f
    p.color = android.graphics.Color.WHITE
    c.drawRoundRect(RectF(cx - w * 0.30f, cy - h * 1.25f, cx + w * 0.30f, cy), h * 0.35f, h * 0.35f, p)
    c.drawRoundRect(RectF(cx - w / 2, cy - h * 0.55f, cx + w / 2, cy + h * 0.55f), h * 0.35f, h * 0.35f, p)
    p.color = color
    c.drawCircle(cx - w * 0.28f, cy + h * 0.55f, h * 0.42f, p); c.drawCircle(cx + w * 0.28f, cy + h * 0.55f, h * 0.42f, p)
    p.color = android.graphics.Color.WHITE
    c.drawCircle(cx - w * 0.28f, cy + h * 0.55f, h * 0.26f, p); c.drawCircle(cx + w * 0.28f, cy + h * 0.55f, h * 0.26f, p)
    return BitmapDrawable(ctx.resources, bmp)
}

private fun List<List<Double>>.toGeo(): List<GeoPoint> = filter { it.size >= 2 }.map { GeoPoint(it[0], it[1]) }

/**
 * onTap: haritaya dokunma (true dönerse dokunma tüketilir)
 * fitPoints/fitKey: fitKey değişince harita bu noktalara sığdırılır
 */
@Composable
internal fun StaffMapView(
    modifier: Modifier,
    vehicles: List<Vehicle> = emptyList(),
    selectedId: String? = null,
    track: List<List<Double>>? = null,
    savedRoute: PlannedRoute? = null,
    newRoute: List<GeoPoint>? = null,
    dest: GeoPoint? = null,
    destName: String? = null,
    onVehicle: (Vehicle) -> Unit = {},
    onTap: ((GeoPoint) -> Boolean)? = null,
    fitPoints: List<GeoPoint> = emptyList(),
    fitKey: Any? = null,
) {
    val ctx = LocalContext.current
    val density = ctx.resources.displayMetrics.density
    val map = remember {
        Configuration.getInstance().apply {
            setOsmdroidBasePath(File(ctx.cacheDir, "osmdroid"))
            setOsmdroidTileCache(File(ctx.cacheDir, "osmdroid/tiles"))
            if (getUserAgentValue().isNullOrBlank()) setUserAgentValue(ctx.packageName)
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setTilesScaledToDpi(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setMinZoomLevel(4.0)
            controller.setZoom(6.0)
            controller.setCenter(GeoPoint(39.0, 35.0))
        }
    }
    val myLoc = remember {
        if (hasLocationPermission(ctx)) MyLocationNewOverlay(GpsMyLocationProvider(ctx), map).apply { enableMyLocation() } else null
    }
    val tapState = rememberUpdatedState(onTap)
    val vehicleState = rememberUpdatedState(onVehicle)
    val events = remember {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                val f = tapState.value ?: return false
                return if (p != null) f(p) else false
            }
            override fun longPressHelper(p: GeoPoint?): Boolean = false
        })
    }
    val pins = remember { HashMap<String, Drawable>() }
    fun pin(color: Int, sel: Boolean) = pins.getOrPut("$color-$sel") { carPin(ctx, color, sel) }
    val brand = Brand.toArgb(); val gold = Gold.toArgb()

    DisposableEffect(map) {
        map.onResume()
        onDispose { myLoc?.disableMyLocation(); map.onPause(); map.onDetach() }
    }
    LaunchedEffect(fitKey) {
        val pts = fitPoints
        if (pts.isEmpty()) return@LaunchedEffect
        map.whenLaidOut {
            if (pts.size == 1) { map.controller.setZoom(14.0); map.controller.setCenter(pts[0]) }
            else try { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts).increaseByScale(1.25f), true, (40 * density).toInt()) } catch (_: Exception) {}
        }
    }

    Box(modifier) {
        AndroidView(factory = { map }, modifier = Modifier.fillMaxSize(), update = { m ->
            m.overlays.clear()
            m.overlays.add(events)
            track?.toGeo()?.takeIf { it.size > 1 }?.let { pts ->
                m.overlays.add(Polyline(m).apply {
                    setPoints(pts); setInfoWindow(null)
                    outlinePaint.color = gold; outlinePaint.strokeWidth = 5 * density; outlinePaint.strokeCap = Paint.Cap.ROUND
                })
            }
            savedRoute?.let { r ->
                r.coords?.toGeo()?.takeIf { it.size > 1 }?.let { pts ->
                    m.overlays.add(Polyline(m).apply {
                        setPoints(pts); setInfoWindow(null)
                        outlinePaint.color = brand; outlinePaint.strokeWidth = 5 * density; outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10 * density, 8 * density), 0f)
                    })
                }
                val lat = r.destLat; val lng = r.destLng
                if (lat != null && lng != null) m.overlays.add(Marker(m).apply {
                    position = GeoPoint(lat, lng); title = r.destName ?: t("planned_route"); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                })
            }
            newRoute?.takeIf { it.size > 1 }?.let { pts ->
                m.overlays.add(Polyline(m).apply {
                    setPoints(pts); setInfoWindow(null)
                    outlinePaint.color = brand; outlinePaint.strokeWidth = 6 * density; outlinePaint.strokeCap = Paint.Cap.ROUND
                })
            }
            dest?.let { g ->
                m.overlays.add(Marker(m).apply { position = g; title = destName ?: ""; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) })
            }
            vehicles.forEach { v ->
                val l = v.lastLocation ?: return@forEach
                val sel = v.id == selectedId
                m.overlays.add(Marker(m).apply {
                    position = GeoPoint(l.lat, l.lng)
                    title = v.plate
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = pin(statusColor(if (v.inUseByMe == true) "kullanimda" else v.status).toArgb(), sel)
                    setOnMarkerClickListener { _, _ -> vehicleState.value(v); true }
                })
            }
            myLoc?.let { m.overlays.add(it) }
            m.invalidate()
        })
        if (myLoc != null) {
            SmallFloatingActionButton(onClick = {
                myLoc.myLocation?.let { map.controller.animateTo(it, 15.0, 600L) }
            }, modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)) { Icon(Icons.Filled.MyLocation, t("my_location")) }
        }
    }
}

// MARK: - Güzergâh oluşturma (Nominatim adres arama + OSRM yol tarifi)
private data class StaffPlace(val name: String, val address: String, val point: GeoPoint)
private data class StaffRoute(val points: List<GeoPoint>, val distanceM: Double, val durationS: Double)

private const val UA = "MAKSFilo-Android"

private suspend fun httpGetText(url: String): String = withContext(Dispatchers.IO) {
    val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", L.lang).build()
    Api.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw Exception("HTTP ${r.code}"); r.body?.string() ?: "" }
}

private suspend fun nominatimSearch(q: String, near: Location?): List<StaffPlace> {
    val b = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
        .addQueryParameter("format", "json").addQueryParameter("limit", "5").addQueryParameter("countrycodes", "tr").addQueryParameter("q", q)
    if (near != null) b.addQueryParameter("viewbox", String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", near.longitude - 0.6, near.latitude + 0.6, near.longitude + 0.6, near.latitude - 0.6))
    val arr = JSON.parseToJsonElement(httpGetText(b.build().toString())) as? JsonArray ?: return emptyList()
    return arr.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val lat = o["lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
        val lon = o["lon"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
        val display = o["display_name"]?.jsonPrimitive?.contentOrNull ?: ""
        val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: display.substringBefore(",")
        StaffPlace(name, display, GeoPoint(lat, lon))
    }
}

private suspend fun nominatimReverse(p: GeoPoint): String? = try {
    val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
        .addQueryParameter("format", "json").addQueryParameter("zoom", "17")
        .addQueryParameter("lat", String.format(Locale.US, "%.6f", p.latitude)).addQueryParameter("lon", String.format(Locale.US, "%.6f", p.longitude))
        .build().toString()
    val o = JSON.parseToJsonElement(httpGetText(url)).jsonObject
    o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: o["display_name"]?.jsonPrimitive?.contentOrNull?.substringBefore(",")
} catch (e: Exception) { null }

private suspend fun osrmRoute(from: Location, to: GeoPoint): StaffRoute? = try {
    val url = String.format(Locale.US, "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
        from.longitude, from.latitude, to.longitude, to.latitude)
    val o = JSON.parseToJsonElement(httpGetText(url)).jsonObject
    val r = o["routes"]?.jsonArray?.firstOrNull()?.jsonObject
    if (r == null) null
    else {
        val coords = r["geometry"]?.jsonObject?.get("coordinates")?.jsonArray?.mapNotNull { c ->
            val a = c as? JsonArray ?: return@mapNotNull null
            val lng = a.getOrNull(0)?.jsonPrimitive?.doubleOrNull; val lat = a.getOrNull(1)?.jsonPrimitive?.doubleOrNull
            if (lat != null && lng != null) GeoPoint(lat, lng) else null
        } ?: emptyList()
        StaffRoute(coords, r["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0, r["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
            .takeIf { coords.size > 1 }
    }
} catch (e: Exception) { null }

@Composable
internal fun StaffRoutePlanner(store: StaffStore, nav: StaffNav) {
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<StaffPlace>>(emptyList()) }
    var dest by remember { mutableStateOf<StaffPlace?>(null) }
    var route by remember { mutableStateOf<StaffRoute?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.requestOnce(); store.loadMyTrack() }

    fun find() {
        val q = search.trim(); if (q.isEmpty()) return
        error = null; dest = null; route = null; info = null; searching = true
        scope.launch {
            results = try { nominatimSearch(q, StaffLoc.last) } catch (e: Exception) { emptyList() }
            if (results.isEmpty()) error = t("no_results")
            searching = false
        }
    }
    fun choose(p: StaffPlace) {
        dest = p; results = emptyList(); error = null; info = null; route = null
        scope.launch {
            val me = store.locateNow()
            if (me == null) { error = t("need_location"); return@launch }
            busy = true
            val r = osrmRoute(me, p.point)
            busy = false
            if (r == null) error = t("route_fail") else route = r
        }
    }
    fun save() {
        val r = route ?: return; val d = dest ?: return
        busy = true; error = null
        scope.launch {
            try {
                store.saveRoute(d.name.ifBlank { search }, d.point.latitude, d.point.longitude,
                    r.points.map { listOf(it.latitude, it.longitude) }, r.distanceM / 1000, r.durationS / 60)
                info = t("route_saved")
            } catch (e: Exception) { error = e.message }
            busy = false
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(t("route_title")) },
            navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("close")) } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(search, { search = it }, singleLine = true, placeholder = { Text(t("route_dest")) },
                leadingIcon = { Icon(Icons.Filled.Place, null) },
                trailingIcon = {
                    if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { find() }) { Icon(Icons.Filled.Search, t("find")) }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }),
                shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth())
            if (results.isNotEmpty() && dest == null) {
                OutlinedCard(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                    LazyColumn {
                        items(results) { p ->
                            ListItem(headlineContent = { Text(p.name, fontWeight = FontWeight.Bold) },
                                supportingContent = { Text(p.address, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                leadingContent = { Icon(Icons.Filled.Place, null) },
                                modifier = Modifier.clickable { choose(p) })
                            HorizontalDivider()
                        }
                    }
                }
            }
            val routePts = route?.points
            StaffMapView(
                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)),
                savedRoute = if (route == null) store.myTrack?.route else null,
                newRoute = routePts, dest = dest?.point, destName = dest?.name,
                onTap = { g ->
                    // Haritada hedefe dokunarak da seçilebilir
                    val label = String.format(Locale.US, "%.5f, %.5f", g.latitude, g.longitude)
                    choose(StaffPlace(label, label, g))
                    scope.launch { nominatimReverse(g)?.let { n -> dest?.let { d -> if (d.point == g) dest = d.copy(name = n) } } }
                    true
                },
                fitPoints = routePts ?: store.myTrack?.route?.coords?.toGeo().orEmpty().ifEmpty { listOfNotNull(StaffLoc.last?.let { GeoPoint(it.latitude, it.longitude) }) },
                fitKey = routePts ?: store.myTrack?.route?.ts ?: StaffLoc.last?.let { "me" },
            )
            Text(t("route_tap"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            route?.let { r ->
                Text(t("route_info", "km" to String.format(Locale.US, "%.1f", r.distanceM / 1000), "min" to "${(r.durationS / 60).toInt()}"),
                    style = MaterialTheme.typography.titleMedium)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            info?.let { InfoStrip(Icons.Filled.CheckCircle, it, Ok) }
            error?.let { InfoStrip(Icons.Filled.Warning, it, Bad) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { scope.launch { store.clearRoute(); route = null; dest = null; info = null } },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Bad), modifier = Modifier.weight(1f)) { Text(t("route_clear")) }
                Button(onClick = { save() }, enabled = route != null && !busy, modifier = Modifier.weight(1f)) { Text(t("route_save"), fontWeight = FontWeight.Bold) }
            }
        }
    }
}
