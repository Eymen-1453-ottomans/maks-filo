// MAKS Filo – Android: tek uygulama, açılışta "Personel mi, Yönetici mi?" sorulur.
// Personel 3000, yönetici 3001 portuna bağlanır; paneller birbirinden ayrıdır.
package tr.com.maks.filo

import android.app.Application
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.osmdroid.config.Configuration
import tr.com.maks.filo.admin.AdminRoot
import tr.com.maks.filo.core.Biometric
import tr.com.maks.filo.core.L
import tr.com.maks.filo.core.Prefs
import tr.com.maks.filo.core.ServerFinder
import tr.com.maks.filo.core.t
import tr.com.maks.filo.staff.StaffRoot
import tr.com.maks.filo.ui.*

class MaksApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this); L.init(this); ServerFinder.appContext = this
        Configuration.getInstance().userAgentValue = packageName   // osmdroid harita kutucukları için
    }
}

/** Uygulama geneli: dil, tema, rol (Compose durumu) */
class AppState {
    var lang by mutableStateOf(L.lang)
    var theme by mutableStateOf(Prefs.str("maks_theme") ?: "auto")
    var role by mutableStateOf(Prefs.str("maks_role") ?: "")
    fun setLanguage(v: String) { L.lang = v; lang = v }
    fun setThemeMode(v: String) { Prefs.set("maks_theme", v); theme = v }
    fun chooseRole(v: String) { Prefs.set("maks_role", v.ifEmpty { null }); role = v }
}
val LocalAppState = staticCompositionLocalOf { AppState() }

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Biometric.activity = this
        enableEdgeToEdge()
        val app = AppState()
        setContent {
            CompositionLocalProvider(LocalAppState provides app, LocalLayoutDirection provides if (app.lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaksTheme(app.theme) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        // Dil veya rol değişince arayüz baştan çizilir
                        key(app.lang, app.role) {
                            when (app.role) {
                                "staff" -> StaffRoot(onSwitchRole = { app.chooseRole("") })
                                "admin" -> AdminRoot(onSwitchRole = { app.chooseRole("") })
                                else -> RoleSelectScreen(app)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RoleSelectScreen(app: AppState) {
    LoginBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { LangThemeRow(app.lang, app.theme, app::setLanguage, app::setThemeMode) }
            Spacer(Modifier.height(28.dp))
            LogoBadge(104.dp)
            Spacer(Modifier.height(20.dp))
            Text(t("role_title"), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            RoleButton(Icons.Filled.DirectionsCar, t("role_staff_btn"), t("role_staff_sub"), Brand) { app.chooseRole("staff") }
            Spacer(Modifier.height(14.dp))
            RoleButton(Icons.Filled.Shield, t("role_admin_btn"), t("role_admin_sub"), Gold) { app.chooseRole("admin") }
        }
    }
}

@Composable
private fun RoleButton(icon: ImageVector, title: String, sub: String, color: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = color.copy(alpha = 0.10f), border = BorderStroke(1.5.dp, color.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(15.dp)).background(color), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
