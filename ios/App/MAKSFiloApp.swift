// MAKS Filo – tek uygulama: açılışta "Personel mi, Yönetici mi?" sorulur.
// Personel ve yönetici farklı sunucu portlarına (3000 / 3001) bağlanır; paneller birbirinden ayrıdır.
import SwiftUI

@main
struct MAKSFiloApp: App {
    @StateObject private var staff = StaffStore()
    @StateObject private var admin = AdminStore()
    @StateObject private var settings = AppSettings()
    @AppStorage("maks_role") private var role = ""   // "", "staff", "admin"

    var body: some Scene {
        WindowGroup {
            Group {
                switch role {
                case "staff": RootView().environmentObject(staff)
                case "admin": AdminRoot().environmentObject(admin)
                default: RoleSelectView(role: $role)
                }
            }
            .environmentObject(settings)
            .environment(\.switchRole, { role = "" })
            .preferredColorScheme(settings.colorScheme)
            .environment(\.layoutDirection, settings.direction)
            .environment(\.locale, L.locale)
            .tint(.brand)
            .id(settings.lang + role) // dil / rol değişince arayüz yeniden çizilir
        }
    }
}

// Giriş ekranlarından rol seçimine dönmek için
private struct SwitchRoleKey: EnvironmentKey { static let defaultValue: () -> Void = {} }
extension EnvironmentValues {
    var switchRole: () -> Void { get { self[SwitchRoleKey.self] } set { self[SwitchRoleKey.self] = newValue } }
}

/// Giriş ekranının üstündeki "← Rol seçimi" düğmesi
struct BackToRoleButton: View {
    @Environment(\.switchRole) private var switchRole
    var body: some View {
        Button { switchRole() } label: { Text(t("change_role")).font(.footnote.weight(.semibold)) }
    }
}

struct RoleSelectView: View {
    @Binding var role: String
    @EnvironmentObject var settings: AppSettings
    var body: some View {
        ZStack {
            LoginBackground()
            ScrollView {
                VStack(spacing: 22) {
                    HStack {
                        Spacer()
                        Menu { Picker(t("language"), selection: $settings.lang) { Text("Türkçe").tag("tr"); Text("English").tag("en"); Text("العربية").tag("ar") } }
                            label: { Label(t("language"), systemImage: "globe").font(.footnote.weight(.semibold)) }
                        Menu { Picker(t("theme"), selection: $settings.theme) { Text(t("th_light")).tag("light"); Text(t("th_dark")).tag("dark"); Text(t("th_auto")).tag("auto") } }
                            label: { Label(t("theme"), systemImage: "circle.lefthalf.filled").font(.footnote.weight(.semibold)) }
                    }
                    LogoBadge(size: 104).padding(.top, 24)
                    Text(t("role_title")).font(.system(.title, design: .serif).bold()).multilineTextAlignment(.center)
                    VStack(spacing: 14) {
                        roleButton(icon: "car.fill", title: t("role_staff_btn"), sub: t("role_staff_sub"), color: .brand) { role = "staff" }
                        roleButton(icon: "shield.lefthalf.filled", title: t("role_admin_btn"), sub: t("role_admin_sub"), color: .gold) { role = "admin" }
                    }
                }
                .padding(22)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
            }
        }
    }
    private func roleButton(icon: String, title: String, sub: String, color: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: icon).font(.title2).foregroundStyle(.white).frame(width: 54, height: 54).background(color).clipShape(RoundedRectangle(cornerRadius: 15))
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.system(.title3, design: .serif).bold()).foregroundStyle(.primary)
                    Text(sub).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.leading)
                }
                Spacer()
                Image(systemName: "chevron.forward").foregroundStyle(.secondary)
            }
            .padding(18)
            .background(color.opacity(0.10))
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(color.opacity(0.35), lineWidth: 1.5))
        }
        .buttonStyle(.plain)
    }
}
