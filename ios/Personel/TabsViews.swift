// MAKS Personel – Araçlar (liste / harita), Randevu, Profil, Ayarlar
import SwiftUI
import MapKit
import CoreLocation

struct CarPin: View {
    let status: String
    var body: some View {
        Image(systemName: "car.fill").font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
            .frame(width: 32, height: 32).background(statusColor(status)).clipShape(Circle())
            .overlay(Circle().stroke(.white, lineWidth: 3)).shadow(radius: 3)
    }
}

struct FleetRow: View {
    let v: Vehicle
    var distanceKm: Double? = nil
    var body: some View {
        HStack(spacing: 12) {
            PlateView(plate: v.plate)
            VStack(alignment: .leading, spacing: 4) {
                Text("\(v.brand) \(v.model)").font(.headline)
                HStack(spacing: 6) {
                    statusBadge(v.status)
                    gearBadge(v.transmission)
                    if let f = v.fuelType { Badge(text: t(f)) }
                    if v.inUseByMe == true { Badge(text: t("mine_badge"), color: .blue) }
                }
                Text("\(Fmt.km(v.km)) · \(t("inspection")): \(Fmt.date(v.inspectionDate))").font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 4) {
                if let d = distanceKm { Label(t("km_away", ["d": String(format: d < 10 ? "%.1f" : "%.0f", d)]), systemImage: "location.fill").font(.caption.bold()).foregroundStyle(Color.brand) }
                daysBadge(v.inspectionDays)
            }
        }
        .padding(.vertical, 4)
    }
}

// MARK: - Randevu (yönetici onaylı, sade)
struct AppointmentsView: View {
    @EnvironmentObject var store: StaffStore
    @Binding var showSOS: Bool
    @State private var showNew = false
    var body: some View {
        NavigationStack {
            List {
                Section {
                    StatusBanner()
                    Button { showNew = true } label: { Label(t("new_appt"), systemImage: "plus.circle.fill").font(.headline) }
                        .disabled(!store.eligible)
                    Text(t("max7") + " " + t("late_rule")).font(.footnote).foregroundStyle(.secondary)
                }
                Section(t("my_appts")) {
                    if store.appointments.isEmpty { Text(t("no_appts")).foregroundStyle(.secondary) }
                    ForEach(store.appointments) { r in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Label("\(Fmt.date(r.date)) · \(r.start)–\(r.end)", systemImage: "clock").font(.headline)
                                Spacer()
                                Badge(text: t("st_" + r.status), color: apptColor(r.status))
                            }
                            if let p = r.purpose { Text("\(t("purpose")): \(p)").font(.subheadline) }
                            if let d = r.destination, !d.isEmpty { Text("\(t("destination")): \(d)").font(.subheadline).foregroundStyle(.secondary) }
                            if let v = r.vehicle { HStack { Text(t("assigned") + ":").font(.caption.bold()); PlateView(plate: v.plate); Text("\(v.brand ?? "") \(v.model ?? "")").font(.caption) } }
                            if let n = r.adminNote, !n.isEmpty { Text("\(t("admin_note")): \(n)").font(.caption).foregroundStyle(.secondary) }
                        }
                        .swipeActions {
                            if r.status == "pending" || r.status == "approved" {
                                Button(t("cancel_appt"), role: .destructive) { Task { try? await store.cancelAppointment(r.id) } }
                            }
                        }
                    }
                }
            }
            .navigationTitle(t("tab_appt"))
            .toolbar { SOSToolbar(showSOS: $showSOS) }
            .refreshable { await store.loadAppointments() }
            .task { await store.loadAppointments() }
            .sheet(isPresented: $showNew) { NewAppointmentSheet() }
        }
    }
}

struct NewAppointmentSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    @State private var date = Calendar.current.date(byAdding: .day, value: 1, to: Date()) ?? Date()
    @State private var start = Calendar.current.date(bySettingHour: 9, minute: 0, second: 0, of: Date()) ?? Date()
    @State private var end = Calendar.current.date(bySettingHour: 12, minute: 0, second: 0, of: Date()) ?? Date()
    @State private var purpose = ""
    @State private var destination = ""
    @State private var error: String?
    @State private var busy = false
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    DatePicker(t("date"), selection: $date, in: Calendar.current.startOfDay(for: Date())...(Calendar.current.date(byAdding: .day, value: 7, to: Date()) ?? Date()), displayedComponents: .date)
                    DatePicker(t("start"), selection: $start, displayedComponents: .hourAndMinute)
                    DatePicker(t("end"), selection: $end, displayedComponents: .hourAndMinute)
                }
                Section {
                    TextField(t("purpose_ph"), text: $purpose)
                    TextField(t("dest_ph"), text: $destination)
                }
                Section { Text(t("max7")).font(.footnote).foregroundStyle(.secondary) }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
            .navigationTitle(t("new_appt")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(t("cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(t("send_request")) { Task { await send() } }.disabled(purpose.isEmpty || busy)
                }
            }
        }
    }
    private func send() async {
        busy = true; error = nil
        do { try await store.createAppointment(date: date, start: start, end: end, purpose: purpose, destination: destination); dismiss() }
        catch { self.error = error.localizedDescription }
        busy = false
    }
}

// MARK: - Profil
struct ProfileView: View {
    @EnvironmentObject var store: StaffStore
    @Binding var showSOS: Bool
    @State private var ratings: MyRatings?
    var body: some View {
        NavigationStack {
            List {
                if let u = store.user {
                    Section {
                        HStack(spacing: 14) {
                            Text(initials(u.name)).font(.title2.bold()).foregroundStyle(.white).frame(width: 60, height: 60).background(Color.brand).clipShape(Circle())
                            VStack(alignment: .leading, spacing: 2) {
                                Text(u.name).font(.title3.bold())
                                Text(u.department ?? "").foregroundStyle(.secondary)
                                Text("\(u.phone ?? "") · \(u.email ?? "")").font(.caption)
                            }
                        }
                        StatusBanner()
                    }
                }
                Section(t("my_rating")) {
                    let r = store.status?.rating
                    HStack(spacing: 14) {
                        Text(r?.avg.map { String(format: "%.1f", $0) } ?? "—").font(.system(size: 40, weight: .heavy))
                        VStack(alignment: .leading) {
                            Stars(value: r?.avg ?? 0, size: 22)
                            Text((r?.count ?? 0) > 0 ? t("n_ratings", ["n": "\(r?.count ?? 0)"]) : t("no_rating_yet")).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                Section(t("my_warnings")) {
                    let w = store.status?.warnings ?? 0
                    HStack {
                        ForEach(1...3, id: \.self) { i in Capsule().fill(i <= w ? Color.red : Color.gray.opacity(0.3)).frame(width: 34, height: 10) }
                        Spacer()
                        Text("\(w)/3").bold()
                    }
                }
                Section(t("rules_t")) {
                    ForEach(["rule1", "rule2", "rule3", "rule4"], id: \.self) { Label(t($0), systemImage: "checkmark.shield").font(.subheadline) }
                }
                Section(t("received")) {
                    if let list = ratings?.list, !list.isEmpty {
                        ForEach(list) { x in
                            VStack(alignment: .leading, spacing: 4) {
                                HStack { Stars(value: Double(x.score)); Spacer(); Text(Fmt.date(x.ts)).font(.caption).foregroundStyle(.secondary) }
                                if let c = x.comment, !c.isEmpty { Text("“\(c)”").font(.subheadline) }
                            }
                        }
                    } else { Text(t("no_rating_yet")).foregroundStyle(.secondary) }
                }
                Section {
                    NavigationLink { SettingsView() } label: { Label(t("settings_t"), systemImage: "gearshape.fill") }
                }
            }
            .navigationTitle(t("tab_profile"))
            .toolbar { SOSToolbar(showSOS: $showSOS) }
            .task { ratings = await store.myRatings() }
            .refreshable { try? await store.refresh(); ratings = await store.myRatings() }
        }
    }
}

// MARK: - Ayarlar
struct SettingsView: View {
    @EnvironmentObject var store: StaffStore
    @EnvironmentObject var settings: AppSettings
    @State private var showPw = false
    @State private var showVerify = false
    var body: some View {
        Form {
            Section(t("appearance")) {
                Picker(t("theme"), selection: $settings.theme) { Text("☀️ " + t("th_light")).tag("light"); Text("🌙 " + t("th_dark")).tag("dark"); Text("🌓 " + t("th_auto")).tag("auto") }
                    .pickerStyle(.segmented)
                Picker(t("language"), selection: $settings.lang) { Text("Türkçe").tag("tr"); Text("English").tag("en"); Text("العربية").tag("ar") }
            }
            Section(t("location_perm")) {
                HStack {
                    Text(permText).foregroundStyle(permColor)
                    Spacer()
                    if store.location.status != .authorizedAlways { Button(t("always_perm")) { store.location.requestAlways() } }
                }
                Text(t("bg_location")).font(.footnote).foregroundStyle(.secondary)
                Button(t("open_settings")) { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }
            }
            Section(t("contact_info")) {
                HStack { Label(store.user?.phone ?? "—", systemImage: "phone.fill"); Spacer(); Badge(text: (store.user?.phoneVerified ?? false) ? t("verified") : t("not_verified"), color: (store.user?.phoneVerified ?? false) ? .green : .orange) }
                HStack { Label(store.user?.email ?? "—", systemImage: "envelope.fill").lineLimit(1); Spacer(); Badge(text: (store.user?.emailVerified ?? false) ? t("verified") : t("not_verified"), color: (store.user?.emailVerified ?? false) ? .green : .orange) }
                Button { showVerify = true } label: { Label((store.user?.isVerified ?? false) ? t("edit_contact") : t("verify_now"), systemImage: "checkmark.shield") }
            }
            Section(t("account")) {
                BiometricToggle(kind: "staff")
                Button { showPw = true } label: { Label(t("m_pw"), systemImage: "key.fill") }
                Button(role: .destructive) { Task { await store.logout() } } label: { Label(t("m_logout"), systemImage: "rectangle.portrait.and.arrow.right") }
            }
            ServerSection(api: store.api)
            Section { BackToRoleButton(); Text("MAKS Filo · \(t("version")) 1.0").font(.footnote).foregroundStyle(.secondary) }
        }
        .navigationTitle(t("settings_t"))
        .sheet(isPresented: $showPw) { ChangePasswordSheet() }
        .sheet(isPresented: $showVerify) { VerifyView(asSheet: true) }
    }
    private var permText: String {
        switch store.location.status {
        case .authorizedAlways, .authorizedWhenInUse: return t("perm_granted")
        case .denied, .restricted: return t("perm_denied")
        default: return t("perm_prompt")
        }
    }
    private var permColor: Color { [.authorizedAlways, .authorizedWhenInUse].contains(store.location.status) ? .green : .orange }
}

struct ChangePasswordSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    @State private var current = ""
    @State private var next = ""
    @State private var error: String?
    var body: some View {
        NavigationStack {
            Form {
                SecureField(t("current_pw"), text: $current)
                SecureField(t("new_pw8"), text: $next)
                if let error { Text(error).foregroundStyle(.red) }
            }
            .navigationTitle(t("change_pw")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(t("cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(t("save")) { Task { do { try await store.changePassword(current: current, next: next); dismiss() } catch { self.error = error.localizedDescription } } }
                        .disabled(next.count < 8 || current.isEmpty)
                }
            }
        }
    }
}
