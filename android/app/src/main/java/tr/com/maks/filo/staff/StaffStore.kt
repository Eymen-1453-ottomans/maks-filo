// MAKS Personel – veri ve iş mantığı (iOS Personel/StaffStore.swift karşılığı)
package tr.com.maks.filo.staff

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tr.com.maks.filo.core.AIAnswer
import tr.com.maks.filo.core.Api
import tr.com.maks.filo.core.ApiError
import tr.com.maks.filo.core.Appointment
import tr.com.maks.filo.core.Assignment
import tr.com.maks.filo.core.CompleteResp
import tr.com.maks.filo.core.Fmt
import tr.com.maks.filo.core.HandoverStart
import tr.com.maks.filo.core.HistoryItem
import tr.com.maks.filo.core.L
import tr.com.maks.filo.core.LoginResponse
import tr.com.maks.filo.core.Media
import tr.com.maks.filo.core.MeResponse
import tr.com.maks.filo.core.MyRatings
import tr.com.maks.filo.core.MyTrack
import tr.com.maks.filo.core.Notice
import tr.com.maks.filo.core.PlateKey
import tr.com.maks.filo.core.ReqStatus
import tr.com.maks.filo.core.StaffStatus
import tr.com.maks.filo.core.User
import tr.com.maks.filo.core.Vehicle
import tr.com.maks.filo.core.VerifySend
import tr.com.maks.filo.core.t
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToLong

/** Uygulama içi paylaşılan konum durumu (konum servisi ve ekranlar ortak kullanır) */
object StaffLoc {
    var last by mutableStateOf<Location?>(null)
    /** Konum servisinin sunucudan aldığı en güncel GPS km (refresh'te sıfırlanır) */
    var gpsKm by mutableStateOf<Double?>(null)
}

internal fun hasLocationPermission(c: Context) =
    ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

class StaffStore(app: Application) : AndroidViewModel(app) {
    val api = Api("staff", 3000)

    var booted by mutableStateOf(false)
    var user by mutableStateOf<User?>(null)
    var status by mutableStateOf<StaffStatus?>(null)
    var active by mutableStateOf<Assignment?>(null)
    var notices by mutableStateOf<List<Notice>>(emptyList())
    var fleet by mutableStateOf<List<Vehicle>>(emptyList())
    var appointments by mutableStateOf<List<Appointment>>(emptyList())
    var history by mutableStateOf<List<HistoryItem>>(emptyList())
    var verifySkipped by mutableStateOf(false)
    var myTrack by mutableStateOf<MyTrack?>(null)

    private val ctx: Context get() = getApplication<Application>()
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(ctx) }
    private var checked: LoginResponse? = null

    init {
        api.onUnauthorized = { user = null; active = null; updateTracking() }
    }

    val eligible: Boolean get() = status?.eligibility?.ok ?: true
    /** Araç sizdeyken gidilen GPS km (servisten gelen canlı değer öncelikli) */
    val gpsKm: Double? get() = StaffLoc.gpsKm ?: active?.gpsKm

    // MARK: Oturum
    suspend fun boot() {
        if (booted) return
        api.ensureReachable()
        if (api.token != null) try { refresh() } catch (_: Exception) {}
        booted = true
    }
    /** Bilgileri doğrular ama oturumu henüz açmaz (parmak izi sorusu araya girebilsin) */
    suspend fun checkLogin(tc: String, password: String) {
        checked = api.post<LoginResponse>("/api/login/staff", mapOf("tc" to tc, "password" to password))
    }
    suspend fun login(tc: String, password: String) {
        val r = checked ?: api.post<LoginResponse>("/api/login/staff", mapOf("tc" to tc, "password" to password))
        checked = null
        api.token = r.token; verifySkipped = false
        refresh()
    }
    suspend fun logout() {
        try { api.send("/api/logout") } catch (_: Exception) {}
        api.token = null; user = null; active = null; status = null; notices = emptyList()
        updateTracking()
    }
    suspend fun refresh() {
        val me = api.get<MeResponse>("/api/me")
        user = me.user; active = me.activeAssignment; status = me.status
        notices = me.status?.notices ?: emptyList()
        StaffLoc.gpsKm = null
        updateTracking()
    }
    suspend fun forgotPassword(tc: String, phone: String, note: String) =
        api.send("/api/password-reset", mapOf("tc" to tc, "phone" to phone, "note" to note))
    suspend fun changePassword(current: String, next: String) =
        api.send("/api/me/password", mapOf("current" to current, "next" to next))
    fun markNoticesRead() {
        val ids = notices.map { it.id }
        notices = emptyList()
        viewModelScope.launch { try { api.send("/api/me/notices/read", mapOf("ids" to ids)) } catch (_: Exception) {} }
    }
    fun setOnboarded() {
        viewModelScope.launch { try { api.send("/api/me/onboarded"); refresh() } catch (_: Exception) {} }
    }

    // MARK: Telefon / e-posta doğrulama
    suspend fun sendCode(channel: String): VerifySend = api.post("/api/me/verify/send", mapOf("channel" to channel))
    suspend fun confirmCode(channel: String, code: String) {
        api.send("/api/me/verify/confirm", mapOf("channel" to channel, "code" to code)); refresh()
    }
    suspend fun updateContact(email: String, phone: String) {
        api.send("/api/me/contact", mapOf("email" to email, "phone" to phone)); refresh()
    }

    // MARK: Yapay zekâ
    suspend fun askAI(q: String): AIAnswer = api.post("/api/ai/ask", mapOf("question" to q, "lang" to L.lang))

    // MARK: Güzergâh ve izlenen yol
    suspend fun loadMyTrack() { try { myTrack = api.get<MyTrack>("/api/my/track") } catch (_: Exception) {} }
    /** coords: [lat, lng] noktaları */
    suspend fun saveRoute(destName: String, destLat: Double, destLng: Double, coords: List<List<Double>>, distanceKm: Double, durationMin: Double) {
        if (coords.size < 2) throw ApiError(t("route_fail"))
        // Sunucu en fazla 2000 nokta saklar: uzun güzergâhları seyrelt
        val step = maxOf(1, coords.size / 1500)
        val pts = coords.indices.step(step).map { coords[it] }.toMutableList()
        if (pts.last() != coords.last()) pts.add(coords.last())
        api.send("/api/my/route", mapOf("destName" to destName, "destLat" to destLat, "destLng" to destLng, "coords" to pts,
            "distanceKm" to (distanceKm * 10).roundToLong() / 10.0, "durationMin" to durationMin.roundToLong()))
        loadMyTrack()
    }
    suspend fun clearRoute() { try { api.send("/api/my/route", method = "DELETE") } catch (_: Exception) {}; loadMyTrack() }

    // MARK: Konum takibi (araç sizdeyken ön plan servisi)
    fun updateTracking() {
        val i = Intent(ctx, LocationService::class.java)
        if (active != null) {
            if (!LocationService.running && hasLocationPermission(ctx)) {
                try { ContextCompat.startForegroundService(ctx, i) } catch (_: Exception) {}
            }
        } else if (LocationService.running) {
            try { ctx.stopService(i) } catch (_: Exception) {}
        }
    }
    /** Tek seferlik konum (SOS, teslim, uzaklık sıralaması) */
    @SuppressLint("MissingPermission")
    suspend fun locateNow(timeoutMs: Long = 5000): Location? {
        if (!hasLocationPermission(ctx)) return StaffLoc.last
        val l = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                try {
                    fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                        .addOnSuccessListener { cont.resume(it) }
                        .addOnFailureListener { cont.resume(null) }
                } catch (e: Exception) { cont.resume(null) }
            }
        }
        if (l != null) StaffLoc.last = l
        return l ?: StaffLoc.last
    }
    fun requestOnce() { viewModelScope.launch { locateNow() } }
    val currentPosition: Map<String, Any?>
        get() {
            val l = StaffLoc.last ?: return emptyMap()
            return mapOf("lat" to l.latitude, "lng" to l.longitude, "accuracy" to l.accuracy.toDouble())
        }

    // MARK: Araçlar
    suspend fun loadFleet() {
        try { val v = api.get<List<Vehicle>>("/api/vehicles"); if (v != fleet) fleet = v } catch (_: Exception) {}
    }
    suspend fun lookup(plate: String): Vehicle =
        api.get("/api/vehicles/lookup?plate=" + URLEncoder.encode(plate.trim(), "UTF-8"))
    suspend fun plates(): List<String> = try { api.get<List<PlateKey>>("/api/vehicles/plates").map { it.key } } catch (_: Exception) { emptyList() }
    suspend fun plateList(): List<PlateKey> = try { api.get<List<PlateKey>>("/api/vehicles/plates") } catch (_: Exception) { emptyList() }
    suspend fun loadHistory() { try { history = api.get<List<HistoryItem>>("/api/my/history") } catch (_: Exception) {} }
    suspend fun suggestEdit(vehicleId: String, data: Map<String, Any?>) =
        api.send("/api/vehicle-requests", mapOf("type" to "edit", "vehicleId" to vehicleId, "data" to data))

    // MARK: Puanlama
    suspend fun rate(returnHandoverId: String, score: Int, comment: String) =
        api.send("/api/ratings", mapOf("returnHandoverId" to returnHandoverId, "score" to score, "comment" to comment))
    suspend fun myRatings(): MyRatings? = try { api.get<MyRatings>("/api/my/ratings") } catch (_: Exception) { null }

    // MARK: Teslim alma / iade
    suspend fun startHandover(vehicleId: String, kind: String): HandoverStart =
        api.post("/api/handovers", mapOf<String, Any?>("vehicleId" to vehicleId, "kind" to kind) + currentPosition)
    suspend fun pickupStatus(id: String): ReqStatus? = try { api.get<ReqStatus>("/api/pickup-requests/$id") } catch (_: Exception) { null }
    suspend fun uploadMedia(handoverId: String, data: ByteArray, mime: String, plate: String, kind: String): Media {
        val now = Instant.now().toString()
        val meta = mapOf<String, Any?>("ts" to now) + currentPosition
        var payload = data
        if (mime.startsWith("image")) {
            val l = StaffLoc.last
            val pos = if (l != null) String.format(Locale.US, "%s: %.5f, %.5f", t("stamp_loc"), l.latitude, l.longitude) else t("stamp_noloc")
            val lines = listOf("MAKS Filo · $plate · ${if (kind == "pickup") t("pickup") else t("return_t")}", Fmt.dateTime(now), pos, user?.name ?: "")
            payload = withContext(Dispatchers.Default) { stampPhoto(data, lines) }
        }
        // Damgalanan fotoğraf her zaman JPEG olarak yeniden kodlanır
        val outMime = if (payload !== data) "image/jpeg" else mime
        return api.upload("/api/handovers/$handoverId/media", payload, outMime, meta)
    }
    /** km = null → iadede sunucu GPS ile otomatik hesaplar (alış km + gidilen km) */
    suspend fun complete(handoverId: String, km: Double?, fuel: Int, checklist: Map<String, Boolean>, notes: String,
                         verifyMethod: String, code: String, needsMaintenance: Boolean): CompleteResp {
        val body = mapOf<String, Any?>("km" to (km ?: "auto"), "fuel" to fuel, "checklist" to checklist, "notes" to notes,
            "verify" to mapOf("method" to verifyMethod, "code" to code), "needsMaintenance" to needsMaintenance) + currentPosition
        val r = api.post<CompleteResp>("/api/handovers/$handoverId/complete", body)
        try { refresh() } catch (_: Exception) {}
        return r
    }
    suspend fun cancelHandover(id: String) { try { api.send("/api/handovers/$id/cancel") } catch (_: Exception) {} }

    // MARK: Randevu
    suspend fun loadAppointments() { try { appointments = api.get<List<Appointment>>("/api/appointments/mine") } catch (_: Exception) {} }
    suspend fun createAppointment(date: LocalDate, start: LocalTime, end: LocalTime, purpose: String, destination: String) {
        fun hm(x: LocalTime) = String.format(Locale.US, "%02d:%02d", x.hour, x.minute)
        api.send("/api/appointments", mapOf("date" to date.toString(), "start" to hm(start), "end" to hm(end), "purpose" to purpose, "destination" to destination))
        loadAppointments()
    }
    suspend fun cancelAppointment(id: String) { api.send("/api/appointments/$id/cancel"); loadAppointments() }

    // MARK: SOS
    suspend fun sendSOS(): Boolean {
        locateNow(4000)
        return try { api.send("/api/sos", currentPosition); true } catch (_: Exception) { false }
    }
}
