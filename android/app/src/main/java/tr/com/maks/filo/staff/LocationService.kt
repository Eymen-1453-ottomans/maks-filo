// MAKS Personel – araç sizdeyken konumu (uygulama arka plandayken de) sunucuya gönderen ön plan servisi
package tr.com.maks.filo.staff

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tr.com.maks.filo.core.Api
import tr.com.maks.filo.core.LocResp
import tr.com.maks.filo.core.Prefs
import tr.com.maks.filo.core.t
import kotlin.math.roundToLong

class LocationService : Service() {
    companion object {
        @Volatile var running = false
        private const val CHANNEL = "maks_location"
        private const val NOTIF_ID = 4201
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fused: FusedLocationProviderClient
    private var lastSent = 0L
    private var updating = false

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) { result.lastLocation?.let { onLocation(it) } }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
        } catch (e: Exception) {
            // İzin yok veya arka plandan başlatılamadı
            running = false; stopSelf(); return START_NOT_STICKY
        }
        running = true
        if (Prefs.str("staff_token") == null) { stopSelf(); return START_NOT_STICKY }
        startUpdates()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        if (updating) return
        if (!hasLocationPermission(this)) { stopSelf(); return }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 8000L)
            .setMinUpdateIntervalMillis(5000L)
            .setMinUpdateDistanceMeters(10f)
            .build()
        try {
            fused.requestLocationUpdates(req, callback, Looper.getMainLooper())
            updating = true
        } catch (e: SecurityException) { stopSelf() }
    }

    private fun onLocation(l: Location) {
        StaffLoc.last = l
        val now = System.currentTimeMillis()
        if (now - lastSent < 8000) return
        lastSent = now
        val body = mutableMapOf<String, Any?>("lat" to l.latitude, "lng" to l.longitude, "accuracy" to l.accuracy.toDouble())
        if (l.hasSpeed()) body["speed"] = (l.speed * 3.6).roundToLong()
        if (l.hasBearing()) body["heading"] = l.bearing.toDouble()
        scope.launch {
            try {
                // Her seferinde güncel oturum anahtarı ve sunucu adresiyle
                val api = Api("staff", 3000)
                if (api.token == null) { withContext(Dispatchers.Main) { stopSelf() }; return@launch }
                val r = api.post<LocResp>("/api/location", body)
                withContext(Dispatchers.Main) {
                    r.gpsKm?.let { StaffLoc.gpsKm = it }
                    if (r.tracking == false) stopSelf()
                }
            } catch (_: Exception) {}
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, t("location_perm"), NotificationManager.IMPORTANCE_LOW))
            }
        }
    }

    private fun buildNotification(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val pi = launch?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("MAKS Filo – konum paylaşılıyor")
            .setContentText(t("gps_on"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .apply { if (pi != null) setContentIntent(pi) }
            .build()
    }

    override fun onDestroy() {
        running = false
        try { fused.removeLocationUpdates(callback) } catch (_: Exception) {}
        scope.cancel()
        super.onDestroy()
    }
}
