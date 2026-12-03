// MAKS Personel – uygulama girişi, giriş ekranı, sekmeler, SOS, bildirimler
import SwiftUI

struct RootView: View {
    @EnvironmentObject var store: StaffStore
    @State private var booted = false
    var body: some View {
        Group {
            if !booted { ProgressView().task { await store.boot(); booted = true } }
            else if store.user == nil { StaffLoginView() }
            else if store.user?.isVerified == false && !store.verifySkipped { VerifyView() }
            else { MainTabs() }
        }
    }
}

// MARK: - Giriş
struct StaffLoginView: View {
    @EnvironmentObject var store: StaffStore
    @EnvironmentObject var settings: AppSettings
    @State private var tc = ""
    @State private var password = ""
    @State private var error: String?
    @State private var busy = false
    @State private var showForgot = false
    @State private var showServer = false
    @State private var server = ""

    var body: some View {
        ZStack {
            LoginBackground()
            ScrollView {
                VStack(spacing: 18) {
                    HStack {
                        BackToRoleButton()
                        Spacer()
                        Menu { Picker(t("language"), selection: $settings.lang) { Text("Türkçe").tag("tr"); Text("English").tag("en"); Text("العربية").tag("ar") } }
                            label: { Label(t("language"), systemImage: "globe").font(.footnote.weight(.semibold)) }
                        Menu { Picker(t("theme"), selection: $settings.theme) { Text(t("th_light")).tag("light"); Text(t("th_dark")).tag("dark"); Text(t("th_auto")).tag("auto") } }
                            label: { Label(t("theme"), systemImage: "circle.lefthalf.filled").font(.footnote.weight(.semibold)) }
                    }
                    LogoBadge(size: 104).padding(.top, 12)
                    VStack(spacing: 4) {
                        Text(t("s_login_title")).font(.title.bold())
                        Text(t("s_login_sub")).font(.subheadline).foregroundStyle(.secondary)
                    }
                    VStack(spacing: 12) {
                        if let error { InfoStrip(icon: "exclamationmark.triangle", text: error, color: .red) }
                        TextField(t("tc_ph"), text: $tc).keyboardType(.numberPad).textContentType(.username)
                            .padding(14).background(Color(.secondarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 12))
                        SecureField(t("pw_ph"), text: $password).textContentType(.password)
                            .padding(14).background(Color(.secondarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 12))
                        Button { Task { await doLogin() } } label: {
                            HStack { if busy { ProgressView().tint(.white) }; Image(systemName: "key.fill"); Text(t("login")).bold() }
                                .frame(maxWidth: .infinity).padding(.vertical, 14)
                        }
                        .buttonStyle(.borderedProminent).disabled(busy || tc.count != 11 || password.isEmpty)
                        BiometricLoginButton(kind: "staff") { s in tc = s.id; password = s.password; await doLogin(fromBio: true) }
                        Button { showForgot = true } label: { Label(t("forgot_link"), systemImage: "questionmark.circle").bold() }
                            .padding(.top, 4)
                    }
                    .padding(20)
                    .background(.regularMaterial)
                    .clipShape(RoundedRectangle(cornerRadius: 22))
                    VStack(spacing: 6) {
                        Label(t("server_auto"), systemImage: "wifi").font(.caption).foregroundStyle(.secondary)
                        ServerButton(api: store.api)
                    }
                }
                .padding(20)
            }
        }
        .sheet(isPresented: $showForgot) { ForgotPasswordSheet(prefillTC: tc) }
    }
    private func doLogin(fromBio: Bool = false) async {
        busy = true; error = nil
        let id = tc.trimmingCharacters(in: .whitespaces), pw = password
        do {
            // Önce Face ID / Touch ID sorusu, sonra oturum açılır (giriş ekranı kapanmadan önce)
            try await store.checkLogin(tc: id, password: pw)
            if !fromBio && Biometric.typeName != nil && !Biometric.enabled("staff") {
                if await askBiometric() { Biometric.enable("staff", id: id, password: pw) }
            }
            try await store.login(tc: id, password: pw)
        }
        catch { self.error = error.localizedDescription }
        busy = false
    }
}

struct ForgotPasswordSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    let prefillTC: String
    @State private var tc = ""
    @State private var phone = ""
    @State private var note = ""
    @State private var sent = false
    @State private var error: String?
    var body: some View {
        NavigationStack {
            Form {
                if sent {
                    Section { Label(t("fp_sent"), systemImage: "checkmark.circle.fill").foregroundStyle(.green) }
                } else {
                    Section { Text(t("fp_text")).font(.subheadline).foregroundStyle(.secondary) }
                    Section {
                        TextField(t("tc_no"), text: $tc).keyboardType(.numberPad)
                        TextField(t("fp_phone"), text: $phone).keyboardType(.phonePad)
                        TextField(t("fp_note"), text: $note, axis: .vertical)
                    }
                    if let error { Section { Text(error).foregroundStyle(.red) } }
                }
            }
            .navigationTitle(t("fp_title")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(sent ? t("ok") : t("cancel")) { dismiss() } }
                if !sent {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(t("fp_send")) { Task { do { try await store.forgotPassword(tc: tc, phone: phone, note: note); sent = true } catch { self.error = error.localizedDescription } } }
                            .disabled(tc.count != 11)
                    }
                }
            }
            .onAppear { tc = prefillTC }
        }
    }
}

// MARK: - Sekmeler
struct MainTabs: View {
    @EnvironmentObject var store: StaffStore
    @State private var showSOS = false
    @State private var showOnboarding = false
    @State private var showAI = false
    var body: some View {
        TabView {
            HomeView(showSOS: $showSOS).tabItem { Label(t("tab_home"), systemImage: "car.fill") }
            FleetView(showSOS: $showSOS).tabItem { Label(t("tab_fleet"), systemImage: "square.grid.2x2.fill") }
            AppointmentsView(showSOS: $showSOS).tabItem { Label(t("tab_appt"), systemImage: "calendar") }
            ProfileView(showSOS: $showSOS).tabItem { Label(t("tab_profile"), systemImage: "person.crop.circle") }
        }
        .overlay(alignment: .bottomTrailing) { AIFab { showAI = true }.padding(.trailing, 18).padding(.bottom, 64) }
        .sheet(isPresented: $showAI) { AIChatView(admin: false) { q in try await store.askAI(q) } }
        .fullScreenCover(isPresented: $showSOS) { SOSView() }
        .sheet(isPresented: Binding(get: { !store.notices.isEmpty && !showOnboarding && !showAI }, set: { if !$0 { Task { await store.markNoticesRead() } } })) { NoticesSheet() }
        .sheet(isPresented: $showOnboarding) { OnboardingView { showOnboarding = false; Task { await store.setOnboarded() } } }
        .onAppear { if store.user?.onboarded == false { showOnboarding = true } }
        .task {
            // Arka planda durum yenileme (yasak, uyarı, onaylar)
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 30_000_000_000)
                try? await store.refresh()
            }
        }
    }
}

/// Her sekmenin üst çubuğundaki SOS düğmesi
struct SOSToolbar: ToolbarContent {
    @Binding var showSOS: Bool
    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarTrailing) {
            Button { showSOS = true } label: {
                Text("SOS").font(.headline.weight(.heavy)).foregroundStyle(.white)
                    .padding(.horizontal, 14).padding(.vertical, 6).background(Color.red).clipShape(Capsule())
            }
            .accessibilityLabel("SOS 112")
        }
    }
}

// MARK: - SOS (5 sn geri sayım → yöneticiye alarm + 112)
struct SOSView: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    @State private var count = 5
    @State private var fired = false
    @State private var sentOK = true
    var body: some View {
        ZStack {
            RadialGradient(colors: [Color.red, Color(red: 0.48, green: 0.05, blue: 0.05)], center: .center, startRadius: 20, endRadius: 500).ignoresSafeArea()
            VStack(spacing: 22) {
                Text("🚨 " + t("sos_title_s")).font(.largeTitle.bold()).foregroundStyle(.white)
                if !fired {
                    Text("\(count)").font(.system(size: 96, weight: .heavy)).foregroundStyle(.white)
                        .frame(width: 180, height: 180).overlay(Circle().stroke(.white.opacity(0.85), lineWidth: 8))
                    Text(t("sos_count", ["n": "\(count)"])).multilineTextAlignment(.center).foregroundStyle(.white).padding(.horizontal)
                    Button { Task { await fire() } } label: { Label(t("sos_now"), systemImage: "phone.fill").bold().frame(maxWidth: 260).padding() }
                        .background(.white).foregroundStyle(.red).clipShape(Capsule())
                    Button(t("sos_cancel")) { dismiss() }.foregroundStyle(.white).font(.headline)
                } else {
                    Text(sentOK ? t("sos_sent") : t("sos_fail")).font(.title3.bold()).multilineTextAlignment(.center).foregroundStyle(.white).padding()
                    Button { callEmergency() } label: { Label(t("sos_call"), systemImage: "phone.fill").bold().frame(maxWidth: 260).padding() }
                        .background(.white).foregroundStyle(.red).clipShape(Capsule())
                    Button(t("close")) { dismiss() }.foregroundStyle(.white).font(.headline)
                }
            }
        }
        .task {
            while count > 0 && !fired {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                if fired { break }
                count -= 1
            }
            if !fired { await fire() }
        }
    }
    private func fire() async {
        guard !fired else { return }
        fired = true
        sentOK = await store.sendSOS()
        callEmergency()
    }
    private func callEmergency() { if let u = URL(string: "tel://112") { UIApplication.shared.open(u) } }
}

// MARK: - Bildirimler (uyarı, yasak, puan, onay)
func noticeText(_ n: Notice) -> String {
    let d = Fmt.date(n.date)
    switch n.type {
    case "no_show": return t("nt_no_show", ["date": d, "start": n.start ?? "", "n": "\(n.warnings ?? 0)"])
    case "expired": return t("nt_expired", ["date": d, "start": n.start ?? ""])
    case "ban": return t("nt_ban", ["date": Fmt.dateTime(n.until)])
    case "rated": return t("nt_rated", ["score": "\(n.score ?? 0)"])
    case "decision_pending": return t("nt_decision_pending")
    case "decision_allowed": return t("nt_decision_allowed")
    case "unbanned": return t("nt_unbanned")
    case "appt_approved": return t("nt_appt_approved", ["date": d, "start": n.start ?? "", "plate": n.plate ?? "-"])
    case "appt_rejected": return t("nt_appt_rejected", ["date": d, "start": n.start ?? ""])
    case "vreq_approved": return t("nt_vreq_approved", ["plate": n.plate ?? ""])
    case "vreq_rejected": return t("nt_vreq_rejected", ["plate": n.plate ?? ""])
    case "released": return t("nt_released", ["plate": n.plate ?? ""])
    default: return n.type
    }
}
struct NoticesSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            List(store.notices) { n in
                let bad = ["no_show", "ban", "decision_pending", "appt_rejected", "vreq_rejected", "expired", "released"].contains(n.type) || (n.type == "rated" && (n.score ?? 5) <= 3)
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: bad ? "exclamationmark.triangle.fill" : "checkmark.circle.fill").foregroundStyle(bad ? .red : .green).font(.title3)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(noticeText(n))
                        if n.type == "rated", let s = n.score { Stars(value: Double(s)) }
                        Text(Fmt.dateTime(n.ts)).font(.caption).foregroundStyle(.secondary)
                    }
                }.padding(.vertical, 4)
            }
            .navigationTitle(t("nt_title")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(t("got_it")) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

// MARK: - İlk kullanım: MAKS Asistan tanıtımı
struct OnboardingView: View {
    let onDone: () -> Void
    @EnvironmentObject var store: StaffStore
    @State private var page = 0
    private let pages: [(String, String, String)] = [
        ("hand.wave.fill", "st1", "st1x"), ("viewfinder", "st2", "st2x"), ("star.fill", "st3", "st3x"), ("sos", "st4", "st4x"),
        ("square.grid.2x2.fill", "st5", "st5x"), ("calendar", "st6", "st6x"), ("person.crop.circle", "st7", "st7x"), ("checkmark.seal.fill", "st8", "st8x"),
    ]
    var body: some View {
        VStack(spacing: 20) {
            HStack(spacing: 10) {
                Image(systemName: "face.smiling.inverse").font(.title).foregroundStyle(Color.gold)
                    .frame(width: 48, height: 48).background(Color.brandDark).clipShape(Circle())
                Text("MAKS Asistan").font(.headline)
                Spacer()
                Button(t("close")) { onDone() }
            }
            TabView(selection: $page) {
                ForEach(Array(pages.enumerated()), id: \.offset) { i, p in
                    VStack(spacing: 16) {
                        Image(systemName: p.0).font(.system(size: 56)).foregroundStyle(Color.brand)
                        Text(t(p.1, ["name": store.user?.name.components(separatedBy: " ").first ?? ""])).font(.title2.bold()).multilineTextAlignment(.center)
                        Text(t(p.2)).multilineTextAlignment(.center).foregroundStyle(.secondary)
                    }.padding().tag(i)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .always))
            .indexViewStyle(.page(backgroundDisplayMode: .always))
            Button { if page < pages.count - 1 { withAnimation { page += 1 } } else { onDone() } } label: {
                Text(page < pages.count - 1 ? t("onboarding_next") : t("onboarding_done")).bold().frame(maxWidth: .infinity).padding(.vertical, 12)
            }.buttonStyle(.borderedProminent)
        }
        .padding(20)
        .interactiveDismissDisabled()
    }
}
