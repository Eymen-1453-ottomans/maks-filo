// MAKS Filo – API istemcisi + sunucuyu otomatik bulma (Bonjour/NSD: _maksfilo._tcp)
package tr.com.maks.filo.core

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tr.com.maks.filo.BuildConfig
import java.io.IOException
import java.net.Inet4Address
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class ApiError(message: String) : Exception(message)

/** Aynı Wi-Fi'deki MAKS Filo sunucusunu bulur (Mac'teki sunucu kendini _maksfilo._tcp olarak duyurur) */
object ServerFinder {
    lateinit var appContext: Context
    @SuppressLint("MissingPermission")
    suspend fun findHost(timeoutMs: Long = 6000): String? = withTimeoutOrNull(timeoutMs) {
        val wifi = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("maks-nsd").apply { setReferenceCounted(false); acquire() }
        val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        try {
            suspendCancellableCoroutine { cont ->
                var done = false
                lateinit var listener: NsdManager.DiscoveryListener
                fun finish(h: String?) {
                    if (done) return; done = true
                    try { nsd.stopServiceDiscovery(listener) } catch (_: Exception) {}
                    if (cont.isActive) cont.resume(h)
                }
                listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(t: String) {}
                    override fun onDiscoveryStopped(t: String) {}
                    override fun onStartDiscoveryFailed(t: String, e: Int) { finish(null) }
                    override fun onStopDiscoveryFailed(t: String, e: Int) {}
                    override fun onServiceLost(s: NsdServiceInfo) {}
                    override fun onServiceFound(s: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        nsd.resolveService(s, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo, e: Int) {}
                            override fun onServiceResolved(si: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val h = si.host
                                if (h is Inet4Address) finish(h.hostAddress) else h?.hostAddress?.let { if (!it.contains(':')) finish(it) }
                            }
                        })
                    }
                }
                cont.invokeOnCancellation { try { nsd.stopServiceDiscovery(listener) } catch (_: Exception) {} }
                nsd.discoverServices("_maksfilo._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
            }
        } finally { lock.release() }
    }
}

val isEmulator: Boolean get() = Build.FINGERPRINT.contains("generic") || Build.PRODUCT.contains("sdk") || Build.MODEL.contains("Emulator") || Build.HARDWARE.contains("ranchu")

class Api(private val kind: String, val port: Int) {
    companion object {
        /** Kullanıcının yazdığı adresi düzeltir: boşluk, sondaki /, eksik http(s):// */
        fun normalize(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (s.isNotEmpty() && !s.lowercase().startsWith("http://") && !s.lowercase().startsWith("https://"))
                s = (if (s.contains("trycloudflare") || !s.contains(":")) "https://" else "http://") + s
            return s
        }
        val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        /** Emülatörde bilgisayar 10.0.2.2'dir; telefonda derlemeyi yapan bilgisayarın IP'si */
        fun defaultURL(port: Int): String = when {
            isEmulator -> "http://10.0.2.2:$port"
            BuildConfig.BUILD_HOST.isNotEmpty() -> "http://${BuildConfig.BUILD_HOST}:$port"
            else -> "http://10.0.2.2:$port"
        }
    }

    var baseURL: String = Prefs.str(kind + "_url")?.takeIf { it.isNotBlank() && !it.contains("localhost") } ?: defaultURL(port)
        set(v) { field = v.trim().trimEnd('/'); Prefs.set(kind + "_url", field) }
    var token: String? = Prefs.str(kind + "_token")
        set(v) { field = v; Prefs.set(kind + "_token", v) }
    var onUnauthorized: (() -> Unit)? = null
    private var discovering = false

    fun url(path: String) = baseURL.trimEnd('/') + path
    fun mediaURL(path: String) = url(path) + "?token=" + (token ?: "")

    suspend fun raw(method: String, path: String, json: JsonElement? = null, body: ByteArray? = null, contentType: String? = null, headers: Map<String, String> = emptyMap()): String {
        val rb = when {
            json != null -> json.toString().toRequestBody("application/json".toMediaType())
            body != null -> body.toRequestBody((contentType ?: "application/octet-stream").toMediaType())
            method == "POST" || method == "PUT" -> "{}".toRequestBody("application/json".toMediaType())
            else -> null
        }
        val req = Request.Builder().url(url(path)).method(method, rb).apply {
            token?.let { header("Authorization", "Bearer $it") }
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        val resp = try {
            withContext(Dispatchers.IO) { http.newCall(req).execute() }
        } catch (e: IOException) {
            // Sunucuya ulaşılamadı → aynı Wi-Fi'de otomatik ara ve bir kez daha dene
            if (!discovering && rediscover()) return raw(method, path, json, body, contentType, headers)
            throw ApiError(t("conn_err") + " – " + (e.message ?: ""))
        }
        val text = withContext(Dispatchers.IO) { resp.use { it.body?.string() ?: "" } }
        if (resp.code == 401 && !path.startsWith("/api/login")) { token = null; onUnauthorized?.invoke() }
        if (resp.code !in 200..299) throw ApiError(translate(text) ?: "HTTP ${resp.code}")
        return text
    }

    private fun translate(text: String): String? = try {
        val o = JSON.parseToJsonElement(text) as JsonObject
        val key = o["key"]?.jsonPrimitive?.contentOrNull
        val vars = (o["vars"] as? JsonObject)?.mapValues { (k, v) -> val s = v.toString().trim('"'); if (k == "date") Fmt.date(s) else s } ?: emptyMap()
        val k = "e_$key"
        if (key != null && L.t(k) != k) L.t(k, vars) else o["error"]?.jsonPrimitive?.contentOrNull
    } catch (e: Exception) { null }

    suspend inline fun <reified T> get(path: String): T = JSON.decodeFromString(serializer<T>(), raw("GET", path))
    suspend inline fun <reified T> post(path: String, body: Map<String, Any?> = emptyMap()): T = JSON.decodeFromString(serializer<T>(), raw("POST", path, json = toJson(body)))
    suspend inline fun <reified T> put(path: String, body: Map<String, Any?> = emptyMap()): T = JSON.decodeFromString(serializer<T>(), raw("PUT", path, json = toJson(body)))
    /** Yanıtı önemsenmeyen istekler */
    suspend fun send(path: String, body: Map<String, Any?> = emptyMap(), method: String = "POST") { raw(method, path, json = toJson(body)) }
    suspend fun upload(path: String, data: ByteArray, contentType: String, meta: Map<String, Any?>): Media {
        val m = URLEncoder.encode(toJson(meta).toString(), "UTF-8").replace("+", "%20")
        return JSON.decodeFromString(serializer<Media>(), raw("POST", path, body = data, contentType = contentType, headers = mapOf("X-Meta" to m)))
    }

    /** Ağdaki sunucuyu bulup adresi günceller; bulursa true */
    suspend fun rediscover(): Boolean {
        // Elle yazılmış internet adresi (https / tünel) varsa yerel ağda arama yapma
        if (baseURL.lowercase().startsWith("https://")) return false
        discovering = true
        try {
            val host = ServerFinder.findHost() ?: return false
            val nu = "http://$host:$port"
            if (nu == baseURL) return false
            baseURL = nu; return true
        } finally { discovering = false }
    }
    /** Açılışta: kayıtlı adres çalışmıyorsa sessizce yeniden bul */
    suspend fun ensureReachable() {
        if (baseURL.lowercase().startsWith("https://")) return
        val ok = try {
            withContext(Dispatchers.IO) {
                OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
                    .newCall(Request.Builder().url(url("/api/config")).build()).execute().use { it.isSuccessful }
            }
        } catch (e: Exception) { false }
        if (!ok) rediscover()
    }
}

/** Map / List / sayı / metin → JSON */
fun toJson(v: Any?): JsonElement = when (v) {
    null -> kotlinx.serialization.json.JsonNull
    is JsonElement -> v
    is String -> kotlinx.serialization.json.JsonPrimitive(v)
    is Number -> kotlinx.serialization.json.JsonPrimitive(v)
    is Boolean -> kotlinx.serialization.json.JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
    is Iterable<*> -> kotlinx.serialization.json.JsonArray(v.map { toJson(it) })
    is Array<*> -> kotlinx.serialization.json.JsonArray(v.map { toJson(it) })
    is DoubleArray -> kotlinx.serialization.json.JsonArray(v.map { kotlinx.serialization.json.JsonPrimitive(it) })
    else -> kotlinx.serialization.json.JsonPrimitive(v.toString())
}
