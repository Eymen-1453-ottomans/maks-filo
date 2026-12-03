// MAKS Filo – ortak çekirdek: dil, ayarlar, biçimlendirme
package tr.com.maks.filo.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Uygulama genelinde kullanılan JSON ayarı (bilinmeyen alanlar yok sayılır) */
val JSON = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false; coerceInputValues = true }

/** Kalıcı küçük ayarlar (dil, tema, rol, oturum anahtarı, sunucu adresi) */
object Prefs {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("maks", Context.MODE_PRIVATE) }
    fun str(key: String): String? = sp.getString(key, null)
    fun set(key: String, value: String?) { sp.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
    fun bool(key: String) = sp.getBoolean(key, false)
    fun setBool(key: String, v: Boolean) { sp.edit().putBoolean(key, v).apply() }
}

/** Dil (TR / EN / AR) – metinler assets/strings.json dosyasından (iOS ile aynı dosya) */
object L {
    private var table: Map<String, Map<String, String>> = emptyMap()
    fun init(c: Context) {
        table = try {
            val obj = JSON.parseToJsonElement(c.assets.open("strings.json").bufferedReader().readText()).jsonObject
            obj.mapValues { (_, v) -> (v as JsonObject).mapValues { it.value.jsonPrimitive.content } }
        } catch (e: Exception) { emptyMap() }
    }
    val defaultLang: String get() = Locale.getDefault().language.let { if (it in listOf("tr", "en", "ar")) it else "tr" }
    var lang: String
        get() = Prefs.str("maks_lang") ?: defaultLang
        set(v) = Prefs.set("maks_lang", v)
    val isRTL get() = lang == "ar"
    val locale: Locale get() = when (lang) { "en" -> Locale.UK; "ar" -> Locale("ar"); else -> Locale("tr", "TR") }
    fun t(key: String, vars: Map<String, String> = emptyMap()): String {
        var s = table[lang]?.get(key) ?: table["tr"]?.get(key) ?: key
        for ((k, v) in vars) s = s.replace("{$k}", v)
        return s
    }
}
fun t(key: String, vararg vars: Pair<String, String>): String = L.t(key, vars.toMap())

/** Tarih / sayı biçimlendirme */
object Fmt {
    private val zone = ZoneId.systemDefault()
    fun parse(s: String?): java.time.ZonedDateTime? {
        if (s.isNullOrBlank()) return null
        return try {
            if (s.length == 10) LocalDate.parse(s).atStartOfDay(zone) else Instant.parse(s).atZone(zone)
        } catch (e: Exception) { null }
    }
    private fun f(pattern: String, s: String?): String = parse(s)?.format(DateTimeFormatter.ofPattern(pattern, L.locale)) ?: "—"
    fun date(s: String?) = f("d MMM yyyy", s)
    fun dateTime(s: String?) = f("d MMM HH:mm", s)
    fun time(s: String?) = f("HH:mm", s)
    fun ago(s: String?): String {
        val d = parse(s) ?: return "—"
        val sec = (System.currentTimeMillis() - d.toInstant().toEpochMilli()) / 1000
        return when {
            sec < 60 -> t("just_now").let { if (it == "just_now") "${sec}sn" else it }
            sec < 3600 -> "${sec / 60} dk"
            sec < 86400 -> "${sec / 3600} sa"
            else -> date(s)
        }
    }
    fun km(v: Double?, digits: Int = if ((v ?: 0.0) < 100) 1 else 0): String {
        val n = NumberFormat.getNumberInstance(L.locale); n.maximumFractionDigits = digits
        return n.format(v ?: 0.0) + " km"
    }
    /** Her zaman 1 ondalık (0,1 km bile görünsün) */
    fun km1(v: Double?): String {
        val n = NumberFormat.getNumberInstance(L.locale); n.minimumFractionDigits = 1; n.maximumFractionDigits = 1
        return n.format(v ?: 0.0) + " km"
    }
    fun money(v: Double?): String { val n = NumberFormat.getNumberInstance(L.locale); n.maximumFractionDigits = 0; return n.format(v ?: 0.0) + " ₺" }
    fun today(): String = LocalDate.now().toString()
}

/** Personel kartından okunan değerden kart kodunu ayıklar ("MAKS-P:ABCD2345" → "ABCD2345") */
fun cardCode(raw: String): String {
    var s = raw.trim().uppercase()
    val i = s.indexOf(':'); if (i >= 0) s = s.substring(i + 1)
    return s.filter { it.isLetterOrDigit() }
}
