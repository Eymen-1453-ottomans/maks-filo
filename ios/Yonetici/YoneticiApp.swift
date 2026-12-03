// MAKS Yönetici – uygulama girişi, giriş ekranı, sekmeler, SOS alarmı, genel bakış, canlı harita
import SwiftUI
import MapKit

struct AdminRoot: View {
    @EnvironmentObject var store: AdminStore
    @State private var booted = false
    var body: some View {
        Group {
            if !booted { ProgressView().task { await store.boot(); booted = true } }
            else if store.me == nil { AdminLoginView() }
            else { AdminTabs() }
        }
        .fullScreenCover(item: $store.sosAlert) { s in SOSAlarmView(sos: s) }
    }
}

// MARK: - Giriş (yalnızca yönetici kullanıcı adı + şifre)
struct AdminLoginView: View {
    @EnvironmentObject var store: AdminStore
    @EnvironmentObject var settings: AppSettings
    @State private var username = ""
    @State private var password = ""
    @State private var error: String?
    @State private var busy = false
    @State private var server = ""
    @State private var showServer = false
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
                        Text(t("admin_title")).font(.title.bold())
                        Text(t("admin_sub")).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                    }
                    VStack(spacing: 12) {
                        if let error { InfoStrip(icon: "exclamationmark.triangle", text: error, color: .red) }
                        TextField(t("username"), text: $username).textInputAutocapitalization(.never).autocorrectionDisabled().textContentType(.username)
                            .padding(14).background(Color(.secondarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 12))
                        SecureField(t("password"), text: $password).textContentType(.password)
                            .padding(14).background(Color(.secondarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 12))
                        Button { Task { await doLogin() } } label: {
                            HStack { if busy { ProgressView().tint(.white) }; Image(systemName: "lock.shield.fill"); Text(t("secure_login")).bold() }
                                .frame(maxWidth: .infinity).padding(.vertical, 14)
                        }
                        .buttonStyle(.borderedProminent).disabled(busy || username.isEmpty || password.isEmpty)
                        BiometricLoginButton(kind: "admin") { s in username = s.id; password = s.password; await doLogin(fromBio: true) }
                    }
                    .padding(20).background(.regularMaterial).clipShape(RoundedRectangle(cornerRadius: 22))
                    VStack(spacing: 6) {
                        Label(t("server_auto"), systemImage: "wifi").font(.caption).foregroundStyle(.secondary)
                        ServerButton(api: store.api)
                    }
                }
                .padding(20)
            }
        }
    }
    private func doLogin(fromBio: Bool = false) async {
        busy = true; error = nil
        let id = username.trimmingCharacters(in: .whitespaces).lowercased(), pw = password
        do {
            try await store.checkLogin(username: id, password: pw)
            if !fromBio && Biometric.typeName != nil && !Biometric.enabled("admin") {
                if await askBiometric() { Biometric.enable("admin", id: id, password: pw) }
            }
            try await store.login(username: id, password: pw)
        }
        catch { self.error = error.localizedDescription }
        busy = false
    }
}

// MARK: - Sekmeler
struct AdminTabs: View {
    @EnvironmentObject var store: AdminStore
    @State private var showAI = false
    var body: some View {
        TabView {
            DashboardView().tabItem { Label(t("nav_dash"), systemImage: "square.grid.2x2.fill") }
            LiveMapView().tabItem { Label(t("live_map"), systemImage: "map.fill") }
            FleetAdminView().tabItem { Label(t("nav_fleet"), systemImage: "car.2.fill") }
            ApprovalsView().tabItem { Label(t("approvals_t"), systemImage: "checkmark.shield.fill") }.badge(store.pendingApprovals)
            MoreView().tabItem { Label(t("more"), systemImage: "ellipsis.circle.fill") }
        }
        .overlay(alignment: .top) {
            if let b = store.banner {
                Text(b).font(.subheadline.bold()).foregroundStyle(.white).padding(12).frame(maxWidth: .infinity)
                    .background(Color.brandDark).clipShape(RoundedRectangle(cornerRadius: 14)).padding(.horizontal).padding(.top, 4)
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .task { try? await Task.sleep(nanoseconds: 3_500_000_000); withAnimation { store.banner = nil } }
                    .onTapGesture { store.banner = nil }
            }
        }
        .animation(.easeInOut, value: store.banner)
        .overlay(alignment: .bottomTrailing) { AIFab { showAI = true }.padding(.trailing, 18).padding(.bottom, 64) }
        .sheet(isPresented: $showAI) { AIChatView(admin: true) { q in try await store.askAI(q) } }
    }
}

struct LiveDot: View {
    @EnvironmentObject var store: AdminStore
    var body: some View {
        Label(store.live ? t("live") : t("offline"), systemImage: "circle.fill")
            .font(.caption.bold()).foregroundStyle(store.live ? .green : .red)
    }
}

// MARK: - SOS alarmı
struct SOSAlarmView: View {
    @EnvironmentObject var store: AdminStore
    let sos: SOSItem
    var body: some View {
        VStack(spacing: 18) {
            Text("🚨 " + t("sos_title")).font(.title.bold()).foregroundStyle(.white)
                .frame(maxWidth: .infinity).padding().background(Color.red).clipShape(RoundedRectangle(cornerRadius: 14))
            Text(t("sos_from", ["name": sos.userName ?? "-"])).font(.title2.bold()).multilineTextAlignment(.center)
            Text("\(Fmt.dateTime(sos.ts))\(sos.plate.map { " · " + $0 } ?? "")").foregroundStyle(.secondary)
            if let lat = sos.lat, let lng = sos.lng {
                Map(initialPosition: .region(MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: lat, longitude: lng), span: MKCoordinateSpan(latitudeDelta: 0.01, longitudeDelta: 0.01)))) {
                    Marker(sos.userName ?? "SOS", systemImage: "exclamationmark.triangle.fill", coordinate: CLLocationCoordinate2D(latitude: lat, longitude: lng)).tint(.red)
                }
                .frame(height: 220).clipShape(RoundedRectangle(cornerRadius: 14))
            }
            VStack(alignment: .leading, spacing: 6) {
                Label(sos.phone ?? "—", systemImage: "phone.fill")
                Label(sos.department ?? "—", systemImage: "building.2")
                Label(sos.tc ?? "—", systemImage: "person.text.rectangle")
            }.frame(maxWidth: .infinity, alignment: .leading)
            HStack {
                if let p = sos.phone, let u = URL(string: "tel://" + p.filter { $0.isNumber || $0 == "+" }) {
                    Link(destination: u) { Label(t("call"), systemImage: "phone.fill").frame(maxWidth: .infinity).padding(.vertical, 10) }.buttonStyle(.bordered)
                }
                if let lat = sos.lat, let lng = sos.lng, let u = googleMapsURL(lat: lat, lng: lng) {
                    Link(destination: u) { Label(t("open_gmaps"), systemImage: "map").frame(maxWidth: .infinity).padding(.vertical, 10) }.buttonStyle(.bordered)
                }
            }
            Button { Task { await store.handleSOS(sos.id) } } label: { Label(t("sos_handle"), systemImage: "checkmark").bold().frame(maxWidth: .infinity).padding(.vertical, 12) }
                .buttonStyle(.borderedProminent).tint(.red)
            Spacer()
        }
        .padding()
    }
}

// MARK: - Genel bakış
struct DashboardView: View {
    @EnvironmentObject var store: AdminStore
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if let e = store.error { InfoStrip(icon: "wifi.exclamationmark", text: e, color: .red) }
                    let v = store.vehicles
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                        StatCard(title: t("total"), value: "\(v.count)", color: .brandDark)
                        StatCard(title: t("in_use"), value: "\(v.filter { $0.status == "kullanimda" }.count)", color: .blue)
                        StatCard(title: t("available"), value: "\(v.filter { $0.status == "musait" }.count)", color: .green)
                        StatCard(title: t("maintenance"), value: "\(v.filter { $0.status == "bakimda" }.count)", color: .orange)
                        StatCard(title: t("open_issues"), value: "\(v.reduce(0) { $0 + ($1.issues?.count ?? 0) })", color: .red)
                        StatCard(title: t("pending_appts"), value: "\(store.ov?.appointments.filter { $0.status == "pending" }.count ?? 0)", color: .gold)
                    }
                    CardBox {
                        Label(t("alerts"), systemImage: "exclamationmark.triangle.fill").font(.headline)
                        let alerts = alertRows
                        if alerts.isEmpty { Text(t("no_alerts")).foregroundStyle(.secondary) }
                        ForEach(alerts) { a in
                            HStack { PlateView(plate: a.plate); Text(a.text).font(.subheadline); Spacer(); a.badge }
                        }
                    }
                    CardBox {
                        Label(t("feed_title"), systemImage: "list.bullet.rectangle").font(.headline)
                        let feed = (store.ov?.events ?? []).filter { ["handover_completed", "return_completed"].contains($0.type) }.prefix(30)
                        if feed.isEmpty { Text(t("feed_empty")).foregroundStyle(.secondary) }
                        ForEach(Array(feed)) { e in
                            let bad = !(e.data?["issues"]?.strings.isEmpty ?? true)
                            HStack(alignment: .top, spacing: 10) {
                                Image(systemName: bad ? "exclamationmark.triangle.fill" : (e.type == "handover_completed" ? "checkmark.circle.fill" : "arrow.uturn.backward.circle.fill"))
                                    .foregroundStyle(bad ? .red : (e.type == "handover_completed" ? .green : .blue)).font(.title3)
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(eventTitle(e)).font(.subheadline.bold())
                                    if bad { Text((e.data?["issues"]?.strings ?? []).map { t("ck_" + $0) }.joined(separator: " · ")).font(.caption).foregroundStyle(.red) }
                                    Text(Fmt.ago(e.ts)).font(.caption2).foregroundStyle(.secondary)
                                }
                            }
                            Divider()
                        }
                    }
                }.padding()
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(t("nav_dash"))
            .toolbar { ToolbarItem(placement: .topBarTrailing) { LiveDot() } }
            .refreshable { await store.load() }
        }
    }
    private var alertRows: [AlertRow] {
        var out: [AlertRow] = []
        for s in (store.ov?.sos ?? []) where s.status == "open" { out.append(AlertRow(id: s.id, plate: s.plate ?? "SOS", text: t("a_sos") + " · " + (s.userName ?? ""), badge: Badge(text: "SOS", color: .red))) }
        for v in store.vehicles {
            for i in v.issues ?? [] {
                let items = (i.items ?? []).map { t("ck_" + $0) }.joined(separator: ", ")
                out.append(AlertRow(id: v.id + i.id, plate: v.plate, text: t("a_issue") + ": " + items, badge: Badge(text: t("tag_bad"), color: .red)))
            }
            if let d = v.inspectionDays, d <= 30 { out.append(AlertRow(id: v.id + "i", plate: v.plate, text: t("a_insp"), badge: daysBadge(d))) }
            if let d = v.insuranceDays, d <= 30 { out.append(AlertRow(id: v.id + "s", plate: v.plate, text: t("a_ins"), badge: daysBadge(d))) }
            if let m = v.mtv, m.status != "ok", let d = m.days {
                let overdue = m.status == "overdue"
                out.append(AlertRow(id: v.id + "m", plate: v.plate, text: t("a_mtv"), badge: Badge(text: overdue ? t("mtv_overdue", ["n": "\(-d)"]) : t("mtv_due", ["n": "\(d)"]), color: overdue ? .red : .orange)))
            }
        }
        return out
    }
}

struct AlertRow: Identifiable { let id: String; let plate: String; let text: String; let badge: Badge }

struct StatCard: View {
    let title: String
    let value: String
    let color: Color
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.caption.weight(.semibold)).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.7)
            Text(value).font(.title.bold())
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(12)
        .background(Color(.secondarySystemGroupedBackground))
        .overlay(alignment: .leading) { Rectangle().fill(color).frame(width: 4) }
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

// MARK: - Canlı GPS haritası
struct LiveMapView: View {
    @EnvironmentObject var store: AdminStore
    @State private var camera: MapCameraPosition = .automatic
    @State private var selectedId: String?
    private var selected: Vehicle? { store.vehicles.first { $0.id == selectedId } }

    var body: some View {
        NavigationStack {
            ZStack(alignment: .bottom) {
                Map(position: $camera, selection: $selectedId) {
                    ForEach(store.vehicles.filter { $0.lastLocation != nil }) { v in
                        Annotation(v.plate, coordinate: CLLocationCoordinate2D(latitude: v.lastLocation!.lat, longitude: v.lastLocation!.lng)) {
                            VStack(spacing: 2) {
                                Image(systemName: "car.fill").font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
                                    .frame(width: 34, height: 34).background(statusColor(v.status)).clipShape(Circle())
                                    .overlay(Circle().stroke(.white, lineWidth: 3)).shadow(radius: 3)
                                    .scaleEffect(selectedId == v.id ? 1.25 : 1)
                            }
                        }
                        .tag(v.id)
                    }
                    // Personelin planladığı güzergâhlar (kesikli yeşil)
                    ForEach(store.vehicles.filter { ($0.route?.coords?.count ?? 0) > 1 }) { v in
                        MapPolyline(coordinates: v.route!.coords!.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) })
                            .stroke(Color.brand.opacity(0.8), style: StrokeStyle(lineWidth: 4, lineCap: .round, dash: [10, 8]))
                    }
                    if let s = selected, let tr = s.track, tr.count > 1 {
                        MapPolyline(coordinates: tr.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) }).stroke(Color.gold, lineWidth: 5)
                    }
                }
                .mapControls { MapCompass(); MapScaleView() }
                if let v = selected { vehicleCard(v).padding() }
            }
            .navigationTitle(t("live_map")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { LiveDot() }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { Task { await store.setSim(!store.simOn) } } label: {
                        Label(store.simOn ? t("sim_stop") : t("sim_start"), systemImage: store.simOn ? "stop.circle.fill" : "location.circle.fill")
                    }.tint(store.simOn ? .red : .brand)
                }
            }
        }
    }
    private func vehicleCard(_ v: Vehicle) -> some View {
        CardBox {
            HStack { PlateView(plate: v.plate); Text("\(v.brand) \(v.model)").bold(); Spacer(); statusBadge(v.status) }
            if let d = v.driver {
                HStack {
                    Label(d.name, systemImage: "person.fill")
                    Spacer()
                    if let p = d.phone, let u = URL(string: "tel://" + p.filter { $0.isNumber || $0 == "+" }) { Link(destination: u) { Image(systemName: "phone.fill") } }
                }
            }
            HStack {
                if let l = v.lastLocation { Text(Fmt.ago(l.ts)).font(.caption); if let s = l.speed { Text("· \(Int(s)) \(t("speed"))").font(.caption) } }
                if let r = v.route { Text("· \(t("planned_route")): \(r.destName ?? "")").font(.caption).lineLimit(1) }
                Spacer()
                if let g = v.gpsKm { Text("\(t("gps_km_l")): \(String(format: "%.1f", g)) km").font(.caption.bold()) }
            }
        }
        .shadow(radius: 6)
    }
}
