// MAKS Filo – Face ID / Touch ID, Anahtar Zinciri, yapay zekâ sohbeti, ortak küçük parçalar
import SwiftUI
import Security
import UIKit
import LocalAuthentication

// MARK: - Anahtar Zinciri (giriş bilgileri cihazda şifreli saklanır)
enum Keychain {
    private static func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "tr.com.maks.filo", kSecAttrAccount as String: account]
    }
    static func save(_ account: String, _ data: Data) {
        SecItemDelete(query(account) as CFDictionary)
        var q = query(account)
        q[kSecValueData as String] = data
        q[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }
    static func load(_ account: String) -> Data? {
        var q = query(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }
    static func delete(_ account: String) { SecItemDelete(query(account) as CFDictionary) }
}

// MARK: - Biyometrik giriş
/// Giriş bilgisi (personelde T.C., yöneticide kullanıcı adı) + şifre
struct SavedLogin: Codable { let id: String; let password: String }

enum Biometric {
    /// "Face ID", "Touch ID" ya da nil (cihazda yoksa / kapalıysa)
    static var typeName: String? {
        let c = LAContext(); var e: NSError?
        guard c.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &e) else { return nil }
        switch c.biometryType { case .faceID: return "Face ID"; case .touchID: return "Touch ID"; case .opticID: return "Optic ID"; default: return nil }
    }
    static var icon: String { typeName == "Touch ID" ? "touchid" : "faceid" }
    static func enabled(_ kind: String) -> Bool { UserDefaults.standard.bool(forKey: "bio_" + kind) && Keychain.load("login_" + kind) != nil }
    static func enable(_ kind: String, id: String, password: String) {
        if let d = try? JSONEncoder().encode(SavedLogin(id: id, password: password)) { Keychain.save("login_" + kind, d) }
        UserDefaults.standard.set(true, forKey: "bio_" + kind)
    }
    static func disable(_ kind: String) { Keychain.delete("login_" + kind); UserDefaults.standard.set(false, forKey: "bio_" + kind) }
    /// Önce Face ID / Touch ID sorulur, onaylanırsa kayıtlı bilgi döner
    static func unlock(_ kind: String) async -> SavedLogin? {
        guard let d = Keychain.load("login_" + kind), let saved = try? JSONDecoder().decode(SavedLogin.self, from: d) else { return nil }
        let c = LAContext(); c.localizedFallbackTitle = ""
        do {
            let ok = try await c.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, localizedReason: t("bio_reason"))
            return ok ? saved : nil
        } catch { return nil }
    }
}

/// Giriş ekranındaki "Face ID ile giriş" düğmesi
struct BiometricLoginButton: View {
    let kind: String
    let onUnlock: (SavedLogin) async -> Void
    var body: some View {
        if let name = Biometric.typeName, Biometric.enabled(kind) {
            Button {
                Task { if let s = await Biometric.unlock(kind) { await onUnlock(s) } }
            } label: {
                Label(t("bio_login", ["type": name]), systemImage: Biometric.icon).font(.headline).frame(maxWidth: .infinity).padding(.vertical, 12)
            }
            .buttonStyle(.bordered)
        }
    }
}

/// Ayarlardaki aç/kapat anahtarı
struct BiometricToggle: View {
    let kind: String
    @State private var on = false
    var body: some View {
        if let name = Biometric.typeName {
            Toggle(isOn: Binding(get: { on }, set: { v in
                if !v { Biometric.disable(kind) }
                on = v && Biometric.enabled(kind)
            })) { Label(t("bio_setting"), systemImage: Biometric.icon) }
            .onAppear { on = Biometric.enabled(kind) }
            .disabled(!Biometric.enabled(kind))
            .help(name)
        }
    }
}

// MARK: - Yapay zekâ sohbeti (her iki panelde)
struct AIMessage: Identifiable { let id = UUID(); let mine: Bool; let text: String; let source: String? }

struct AIChatView: View {
    let admin: Bool
    let ask: (String) async throws -> AIAnswer
    @Environment(\.dismiss) private var dismiss
    @State private var log: [AIMessage] = []
    @State private var input = ""
    @State private var busy = false

    private var chips: [String] { admin ? ["ai_q_summary", "ai_q_insp", "ai_q_who", "ai_q_issues", "ai_q_pending"] : ["ai_q_avail", "ai_q_mine", "ai_q_appt", "ai_q_rules", "ai_q_auto"] }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollViewReader { proxy in
                    ScrollView {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(t("ai_hint")).font(.footnote).foregroundStyle(.secondary).padding(.bottom, 4)
                            ForEach(log) { m in bubble(m).id(m.id) }
                            if busy { HStack(spacing: 8) { ProgressView(); Text(t("ai_thinking")).font(.footnote).foregroundStyle(.secondary) }.id("busy") }
                        }
                        .padding()
                    }
                    .onChange(of: log.count) { _, _ in if let id = log.last?.id { withAnimation { proxy.scrollTo(id) } } }
                }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach(chips, id: \.self) { k in Button(t(k)) { send(t(k)) }.buttonStyle(.bordered).font(.footnote) } }.padding(.horizontal)
                }
                .padding(.vertical, 6)
                HStack {
                    TextField(t("ai_ph"), text: $input, axis: .vertical).lineLimit(1...4).textFieldStyle(.roundedBorder).onSubmit { send(input) }
                    Button { send(input) } label: { Image(systemName: "sparkles").font(.headline).padding(8) }
                        .buttonStyle(.borderedProminent).disabled(busy || input.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .padding([.horizontal, .bottom])
            }
            .navigationTitle(t("ai_title")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button { dismiss() } label: { Image(systemName: "xmark") } } }
        }
        .presentationDetents([.medium, .large])
    }

    private func bubble(_ m: AIMessage) -> some View {
        VStack(alignment: m.mine ? .trailing : .leading, spacing: 3) {
            Text(m.text).padding(12)
                .foregroundStyle(m.mine ? Color.white : Color.primary)
                .background(m.mine ? Color.brand : Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16))
            if let s = m.source { Text(s == "claude" ? t("ai_source_claude") : t("ai_source_local")).font(.caption2).foregroundStyle(.secondary) }
        }
        .frame(maxWidth: .infinity, alignment: m.mine ? .trailing : .leading)
    }

    private func send(_ text: String) {
        let q = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty, !busy else { return }
        input = ""; log.append(AIMessage(mine: true, text: q, source: nil)); busy = true
        Task {
            do { let r = try await ask(q); log.append(AIMessage(mine: false, text: r.answer, source: r.source)) }
            catch { log.append(AIMessage(mine: false, text: error.localizedDescription, source: nil)) }
            busy = false
        }
    }
}

/// Sağ altta yüzen yapay zekâ düğmesi
struct AIFab: View {
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: "sparkles").font(.title2.weight(.semibold)).foregroundStyle(Color.gold)
                .frame(width: 58, height: 58).background(Color.brandDark).clipShape(Circle())
                .overlay(Circle().stroke(Color.gold.opacity(0.35), lineWidth: 2)).shadow(color: .black.opacity(0.25), radius: 8, y: 4)
        }
        .accessibilityLabel(t("ai_title"))
    }
}

/// Personel kartından okunan değerden kart kodunu ayıklar ("MAKS-P:ABCD2345" → "ABCD2345")
func cardCode(from raw: String) -> String {
    var s = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    if let r = s.range(of: ":") { s = String(s[r.upperBound...]) }
    return s.filter { $0.isLetter || $0.isNumber }
}

/// "Face ID ile hızlı giriş açılsın mı?" – sistem uyarısı, ardından biyometrik onay
@MainActor
func askBiometric() async -> Bool {
    guard let name = Biometric.typeName,
          let root = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first?.rootViewController else { return false }
    var top = root
    while let p = top.presentedViewController { top = p }
    let yes: Bool = await withCheckedContinuation { cont in
        let a = UIAlertController(title: t("bio_enable", ["type": name]), message: nil, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: t("no"), style: .cancel) { _ in cont.resume(returning: false) })
        a.addAction(UIAlertAction(title: t("yes"), style: .default) { _ in cont.resume(returning: true) })
        top.present(a, animated: true)
    }
    guard yes else { return false }
    let c = LAContext()
    return (try? await c.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, localizedReason: t("bio_reason"))) ?? false
}


/// Google Haritalar bağlantısı (uygulama yüklüyse onda, değilse tarayıcıda açılır)
func googleMapsURL(lat: Double, lng: Double) -> URL? {
    URL(string: "https://www.google.com/maps/search/?api=1&query=\(lat),\(lng)")
}

/// Ayarlar: sunucu otomatik bulunur; gerekirse yeniden aranır veya elle yazılır
@MainActor
struct ServerSection: View {
    let api: API
    @State private var url = ""
    @State private var busy = false
    @State private var saved = false
    var body: some View {
        Section {
            TextField("https://….trycloudflare.com", text: $url)
                .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                .font(.footnote.monospaced())
                .onSubmit { save() }
            Button { save() } label: { Label(saved ? t("saved_ok") : t("save"), systemImage: saved ? "checkmark.circle.fill" : "square.and.arrow.down") }
                .disabled(url.trimmingCharacters(in: .whitespaces).isEmpty)
            Button {
                Task { busy = true; await api.rediscover(); url = api.baseURL; busy = false }
            } label: { HStack { Label(t("find_again"), systemImage: "wifi"); if busy { Spacer(); ProgressView() } } }
        } header: { Text(t("server_url")) } footer: { Text(t("server_auto")) }
        .onAppear { url = api.baseURL }
    }
    private func save() { api.baseURL = API.normalize(url); url = api.baseURL; saved = true }
}

/// Giriş ekranındaki "Sunucu adresi" düğmesi → adres yazma penceresi
@MainActor
struct ServerButton: View {
    let api: API
    @State private var show = false
    var body: some View {
        Button { show = true } label: { Label(t("server_url"), systemImage: "server.rack").font(.footnote.weight(.semibold)) }
            .sheet(isPresented: $show) {
                NavigationStack {
                    Form { ServerSection(api: api) }
                        .navigationTitle(t("server_url")).navigationBarTitleDisplayMode(.inline)
                        .toolbar { ToolbarItem(placement: .confirmationAction) { Button(t("ok")) { show = false } } }
                }
                .presentationDetents([.medium])
            }
    }
}
