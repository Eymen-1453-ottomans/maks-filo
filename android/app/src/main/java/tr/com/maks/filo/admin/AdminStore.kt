// MAKS Yönetici – veri, canlı akış (SSE) ve işlemler (iOS Yonetici/AdminStore.swift karşılığı)
package tr.com.maks.filo.admin

import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import tr.com.maks.filo.core.AIAnswer
import tr.com.maks.filo.core.Api
import tr.com.maks.filo.core.AvailableVehicle
import tr.com.maks.filo.core.FeedEvent
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.Handover
import tr.com.maks.filo.core.JSON
import tr.com.maks.filo.core.L
import tr.com.maks.filo.core.Loc
import tr.com.maks.filo.core.LocEvent
import tr.com.maks.filo.core.LoginResponse
import tr.com.maks.filo.core.MeResponse
import tr.com.maks.filo.core.Overview
import tr.com.maks.filo.core.PwResolve
import tr.com.maks.filo.core.RatingItem
import tr.com.maks.filo.core.SOSItem
import tr.com.maks.filo.core.SimResp
import tr.com.maks.filo.core.User
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.VehicleExtras
import tr.com.maks.filo.core.t
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

@Serializable private data class StaffProfileExtras(val ratings: List<RatingItem>? = null)

class AdminStore(private val appContext: Context) {
    val api = Api("admin", 3001)

    var me by mutableStateOf<User?>(null)
    var ov by mutableStateOf<Overview?>(null)
    var vehicles by mutableStateOf<List<Vehicle>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var live by mutableStateOf(false)
    var simOn by mutableStateOf(false)
    var sosAlert by mutableStateOf<SOSItem?>(null)
    var banner by mutableStateOf<String?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sseJob: Job? = null
    private var reloadJob: Job? = null
    private var flushJob: Job? = null
    private val pendingLocs = LinkedHashMap<String, LocEvent>()
    private var checked: LoginResponse? = null

    init {
        api.onUnauthorized = { scope.launch { me = null; stopStream() } }
    }

    /** AdminRoot ekrandan çıkınca çağrılır */
    fun close() { stopStream(); scope.cancel() }

    /** UI'dan işlem: hata olursa bildirim şeridinde gösterilir */
    fun act(onDone: (() -> Unit)? = null, block: suspend AdminStore.() -> Unit): Job = scope.launch {
        try { block(); onDone?.invoke() } catch (e: Exception) { banner = e.message ?: t("conn_err") }
    }

    // MARK: Oturum
    suspend fun boot() {
        api.ensureReachable()
        if (api.token == null) return
        val m = try { api.get<MeResponse>("/api/me") } catch (e: Exception) { null }
        if (m != null && m.user.role == "admin") { me = m.user; load(); startStream() }
        else if (m != null) api.token = null
    }
    /** Bilgileri doğrular ama oturumu henüz açmaz (parmak izi sorusu araya girebilsin) */
    suspend fun checkLogin(username: String, password: String) {
        checked = api.post<LoginResponse>("/api/login/admin", mapOf("username" to username, "password" to password))
    }
    suspend fun login(username: String, password: String) {
        val r = checked ?: api.post<LoginResponse>("/api/login/admin", mapOf("username" to username, "password" to password))
        checked = null
        api.token = r.token; me = r.user
        load(); startStream()
    }
    suspend fun logout() {
        stopStream()
        try { api.send("/api/logout") } catch (_: Exception) {}
        api.token = null; me = null; ov = null; vehicles = emptyList()
    }

    // MARK: Veri
    suspend fun load() {
        try {
            val o = api.get<Overview>("/api/admin/overview")
            ov = o; vehicles = o.vehicles; simOn = o.simOn ?: false; error = null
            if (sosAlert == null) o.sos?.firstOrNull { it.status == "open" }?.let { sosAlert = it }
        } catch (e: Exception) { error = e.message }
    }
    private fun scheduleReload() {
        reloadJob?.cancel()
        reloadJob = scope.launch { delay(600); load() }
    }

    // MARK: Canlı akış: konumlar, teslimler, SOS, talepler
    fun startStream() {
        sseJob?.cancel()
        sseJob = scope.launch { listen() }
    }
    private fun stopStream() { sseJob?.cancel(); sseJob = null; live = false }

    private suspend fun listen() {
        // SSE bağlantısı uzun süre açık kalır → okuma zaman aşımı yok (sunucu 25 sn'de bir ping atar)
        val client = Api.http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()
        val factory = EventSources.createFactory(client)
        while (scope.isActive) {
            val tok = api.token ?: break
            val req = Request.Builder().url(api.url("/api/admin/stream"))
                .header("Authorization", "Bearer $tok").header("Accept", "text/event-stream").build()
            var unauthorized = false
            try {
                suspendCancellableCoroutine<Unit> { cont ->
                    val done = AtomicBoolean(false)
                    fun finish() { if (done.compareAndSet(false, true) && cont.isActive) cont.resume(Unit) }
                    val es = factory.newEventSource(req, object : EventSourceListener() {
                        override fun onOpen(eventSource: EventSource, response: Response) { scope.launch { live = true } }
                        override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                            scope.launch { handle(type ?: "message", data) }
                        }
                        override fun onClosed(eventSource: EventSource) { finish() }
                        override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                            if (response?.code == 401) unauthorized = true
                            finish()
                        }
                    })
                    cont.invokeOnCancellation { es.cancel() }
                }
            } catch (_: Exception) {}
            live = false
            if (unauthorized) { api.token = null; me = null; break }
            delay(3000)
        }
    }

    private fun handle(event: String, data: String) {
        when (event) {
            "location" -> {
                val l = try { JSON.decodeFromString(LocEvent.serializer(), data) } catch (e: Exception) { return }
                pendingLocs[l.vehicleId] = l
                if (flushJob == null) flushJob = scope.launch { delay(1500); flushLocations() }
            }
            "sos" -> {
                try {
                    val s = JSON.decodeFromString(SOSItem.serializer(), data)
                    if (s.status == "open") { sosAlert = s; alarm() }
                    else if (sosAlert?.id == s.id) sosAlert = null
                } catch (_: Exception) {}
                scheduleReload()
            }
            "event" -> {
                try {
                    val e = JSON.decodeFromString(FeedEvent.serializer(), data)
                    val important = listOf("handover_completed", "return_completed", "appointment_created", "pickup_request", "pw_request",
                        "vehicle_request", "no_show", "ban", "rating_decision")
                    if (e.type in important) banner = adminEventTitle(e)
                } catch (_: Exception) {}
                scheduleReload()
            }
            "sim" -> {
                try {
                    val on = (JSON.parseToJsonElement(data) as? JsonObject)?.get("on")?.jsonPrimitive?.booleanOrNull
                    if (on != null) simOn = on
                } catch (_: Exception) {}
            }
            else -> scheduleReload()
        }
    }

    /** Biriken konumları tek seferde uygula (tek yeniden çizim) */
    private fun flushLocations() {
        flushJob = null
        if (pendingLocs.isEmpty()) return
        val list = vehicles.toMutableList()
        for ((id, l) in pendingLocs) {
            val i = list.indexOfFirst { it.id == id }
            if (i < 0) continue
            val v = list[i]
            val tr = (v.track ?: emptyList()).toMutableList()
            tr.add(listOf(l.lat, l.lng, System.currentTimeMillis().toDouble()))
            if (tr.size > 300) tr.subList(0, tr.size - 300).clear()
            list[i] = v.copy(lastLocation = Loc(l.lat, l.lng, l.ts, l.speed), track = tr, gpsKm = l.gpsKm ?: v.gpsKm)
        }
        pendingLocs.clear()
        vehicles = list
    }

    /** SOS: titreşim + bildirim sesi */
    private fun alarm() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(appContext, uri)?.play()
        } catch (_: Exception) {}
        try {
            val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            else appContext.getSystemService(Vibrator::class.java)
            vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 250, 600, 250, 600), -1))
        } catch (_: Exception) {}
    }

    // MARK: İşlemler
    suspend fun setSim(on: Boolean) {
        try {
            val r = api.post<SimResp>("/api/admin/sim", mapOf("on" to on))
            simOn = r.on
            if (on && (r.inUse ?: 0) == 0) banner = t("sim_none")
        } catch (e: Exception) { banner = e.message }
    }
    suspend fun handleSOS(id: String) { try { api.send("/api/admin/sos/$id/handle") } catch (_: Exception) {}; sosAlert = null; load() }
    suspend fun vehicleDetail(id: String): Pair<Vehicle, VehicleExtras> {
        val d = api.raw("GET", "/api/admin/vehicles/$id")
        return JSON.decodeFromString(Vehicle.serializer(), d) to JSON.decodeFromString(VehicleExtras.serializer(), d)
    }
    suspend fun resolveIssue(vehicleId: String, issueId: String) { api.send("/api/admin/vehicles/$vehicleId/issues/$issueId/resolve"); load() }
    suspend fun setMTV(vehicleId: String, period: String, paid: Boolean) { api.send("/api/admin/vehicles/$vehicleId/mtv", mapOf("period" to period, "paid" to paid)); load() }
    suspend fun availableVehicles(apptId: String): List<AvailableVehicle> =
        try { api.get<List<AvailableVehicle>>("/api/admin/appointments/$apptId/vehicles") } catch (e: Exception) { emptyList() }
    suspend fun approveAppt(id: String, vehicleId: String, note: String) { api.send("/api/admin/appointments/$id/approve", mapOf("vehicleId" to vehicleId, "note" to note)); load() }
    suspend fun rejectAppt(id: String, note: String) { api.send("/api/admin/appointments/$id/reject", mapOf("note" to note)); load() }
    suspend fun decidePickup(id: String, approve: Boolean, note: String = "") { api.send("/api/admin/pickup-requests/$id/${if (approve) "approve" else "reject"}", mapOf("note" to note)); load() }
    suspend fun resolvePw(id: String): PwResolve { val r = api.post<PwResolve>("/api/admin/pw-requests/$id/resolve"); load(); return r }
    suspend fun rejectPw(id: String) { api.send("/api/admin/pw-requests/$id/reject"); load() }
    suspend fun decideVReq(id: String, approve: Boolean, note: String = "") { api.send("/api/admin/vehicle-requests/$id/${if (approve) "approve" else "reject"}", mapOf("note" to note)); load() }
    suspend fun decideRating(userId: String, allow: Boolean) { api.send("/api/admin/users/$userId/decision", mapOf("allow" to allow)); load() }
    suspend fun unban(userId: String) { api.send("/api/admin/users/$userId/unban"); load() }
    suspend fun staffProfile(id: String): Pair<User, List<RatingItem>> {
        val d = api.raw("GET", "/api/admin/users/$id/profile")
        return JSON.decodeFromString(User.serializer(), d) to (JSON.decodeFromString(StaffProfileExtras.serializer(), d).ratings ?: emptyList())
    }
    /** date: "yyyy-MM-dd" */
    suspend fun addIncident(userId: String, type: String, date: String, description: String) {
        api.send("/api/admin/users/$userId/incidents", mapOf("type" to type, "date" to date, "description" to description)); load()
    }
    suspend fun deleteIncident(userId: String, incidentId: String) { api.send("/api/admin/users/$userId/incidents/$incidentId", method = "DELETE"); load() }
    suspend fun setRequiresApproval(userId: String, on: Boolean) { api.send("/api/admin/users/$userId", mapOf("requiresApproval" to on), method = "PUT"); load() }
    suspend fun deleteStaff(userId: String) { api.send("/api/admin/users/$userId", method = "DELETE"); load() }
    /** Kullanımdaki aracı zorla serbest bırakır (yönetici iptali) */
    suspend fun releaseVehicle(vehicleId: String, note: String) { api.send("/api/admin/vehicles/$vehicleId/release", mapOf("note" to note)); banner = t("released_ok"); load() }
    suspend fun newCard(userId: String) { api.send("/api/admin/users/$userId/card"); load() }
    suspend fun askAI(q: String): AIAnswer = api.post("/api/admin/ai/ask", mapOf("question" to q, "lang" to L.lang))
    suspend fun handover(id: String): Handover = api.get("/api/admin/handovers/$id")
    suspend fun archive(): List<Handover> = try { api.get<List<Handover>>("/api/admin/handovers/archive") } catch (e: Exception) { emptyList() }

    // MARK: Sayılar
    val pendingApprovals: Int get() {
        val o = ov ?: return 0
        val p1 = (o.pickupRequests ?: emptyList()).count { it.status == "pending" }
        val p2 = (o.pwRequests ?: emptyList()).count { it.status == "pending" }
        val p3 = (o.vehicleRequests ?: emptyList()).count { it.status == "pending" }
        val p4 = o.staff.count { it.status?.decision?.status == "pending" }
        val p5 = o.appointments.count { it.status == "pending" }
        return p1 + p2 + p3 + p4 + p5
    }
}

// MARK: - JSON yardımcıları (iOS JSONValue.text / .strings karşılığı)
internal fun JsonElement?.adminField(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal val JsonElement?.adminText: String get() = when (val e = this) {
    null, is JsonNull -> "—"
    is JsonPrimitive -> when {
        e.isString -> e.content
        e.booleanOrNull != null -> if (e.booleanOrNull == true) "✓" else "✗"
        else -> e.content.toDoubleOrNull()?.let { n -> if (n == Math.rint(n) && kotlin.math.abs(n) < 1e15) n.toLong().toString() else String.format(java.util.Locale.US, "%.1f", n) } ?: e.content
    }
    is JsonArray -> e.joinToString(", ") { it.adminText }
    is JsonObject -> "…"
}
internal val JsonElement?.adminStrings: List<String> get() = (this as? JsonArray)?.map { it.adminText } ?: emptyList()

/** Olay başlığı (bildirim şeridi ve akış için) */
internal fun adminEventTitle(e: FeedEvent): String {
    val d = e.data
    val name = e.userName ?: "-"; val plate = e.plate ?: ""
    return when (e.type) {
        "handover_completed", "return_completed" -> {
            val bad = d.adminField("issues").adminStrings.isNotEmpty()
            val key = (if (e.type == "handover_completed") "f_pick_" else "f_ret_") + (if (bad) "bad" else "ok")
            t(key, "name" to name, "plate" to plate)
        }
        "appointment_created" -> t("n_appt", "name" to name, "date" to Fmt.date(d.adminField("date")?.let { it.adminText }),
            "start" to (d.adminField("start")?.adminText ?: ""), "end" to (d.adminField("end")?.adminText ?: ""))
        "pickup_request" -> t("n_preq", "name" to name, "plate" to plate)
        "pw_request" -> t("n_pw", "name" to name)
        "vehicle_request" -> t("n_vreq", "name" to name, "kind" to t("kind_" + (d.adminField("type")?.adminText ?: "edit")), "plate" to (d.adminField("plate")?.adminText ?: ""))
        "no_show" -> t("n_noshow", "name" to name, "n" to (d.adminField("warnings")?.adminText ?: ""))
        "ban" -> t("n_ban", "name" to name)
        "rating_decision" -> t("n_decision", "name" to name)
        "sos" -> t("n_sos", "name" to name)
        else -> e.message ?: e.type
    }
}
