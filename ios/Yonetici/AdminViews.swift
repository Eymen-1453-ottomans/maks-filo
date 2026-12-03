// MAKS Yönetici – filo, araç detayı (QR / NFC etiketi, MTV), onaylar, randevular, personel ve sicil, teslim kayıtları, ayarlar
import SwiftUI

// MARK: - Filo
struct FleetAdminView: View {
    @EnvironmentObject var store: AdminStore
    @State private var search = ""
    private var list: [Vehicle] {
        let q = search.lowercased().replacingOccurrences(of: " ", with: "")
        return store.vehicles.filter { q.isEmpty || "\($0.plate)\($0.brand)\($0.model)".lowercased().replacingOccurrences(of: " ", with: "").contains(q) }
    }
    var body: some View {
        NavigationStack {
            List(list) { v in
                NavigationLink { VehicleAdminDetail(vehicleId: v.id) } label: {
                    HStack(spacing: 12) {
                        PlateView(plate: v.plate)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("\(v.brand) \(v.model)").font(.headline)
                            HStack(spacing: 6) {
                                statusBadge(v.status)
                                gearBadge(v.transmission)
                                if let n = v.issues?.count, n > 0 { Badge(text: t("issue_count", ["n": "\(n)"]), color: .red) }
                            }
                            if let d = v.driver { Label(d.name, systemImage: "person.fill").font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                }
            }
            .searchable(text: $search, prompt: t("search_fleet"))
            .navigationTitle(t("nav_fleet"))
            .refreshable { await store.load() }
        }
    }
}

struct VehicleAdminDetail: View {
    @EnvironmentObject var store: AdminStore
    let vehicleId: String
    @State private var v: Vehicle?
    @State private var extras: VehicleExtras?
    @State private var error: String?
    @State private var detail: Handover?
    @State private var askRelease = false
    @State private var releaseNote = ""

    var body: some View {
        List {
            if let error { Text(error).foregroundStyle(.red) }
            if let v {
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        PlateView(plate: v.plate, large: true)
                        Text("\(v.brand) \(v.model)").font(.title3.bold())
                        HStack { statusBadge(v.status); gearBadge(v.transmission) }
                    }
                }
                if let issues = v.issues, !issues.isEmpty {
                    Section(t("reported_issues")) {
                        ForEach(issues) { i in
                            VStack(alignment: .leading, spacing: 4) {
                                Text((i.items ?? []).map { t("ck_" + $0) }.joined(separator: ", ")).bold().foregroundStyle(.red)
                                if let n = i.notes, !n.isEmpty { Text("“\(n)”").font(.subheadline) }
                                Text("\(i.userName ?? "") · \(t(i.kind == "pickup" ? "kind_pickup" : "kind_return")) · \(Fmt.dateTime(i.ts))").font(.caption).foregroundStyle(.secondary)
                                Button { Task { try? await store.resolveIssue(vehicleId: v.id, issueId: i.id); await reload() } } label: { Label(t("resolve"), systemImage: "checkmark") }
                                    .buttonStyle(.borderedProminent).controlSize(.small)
                            }
                        }
                    }
                }
                Section(t("current_driver")) {
                    if let d = v.driver {
                        Label(d.name, systemImage: "person.fill")
                        if let p = d.phone { Label(p, systemImage: "phone.fill") }
                        Text("\(t("since")): \(Fmt.dateTime(v.assignment?.startedAt)) · \(t("gps_km_l")): \(String(format: "%.1f", v.gpsKm ?? 0)) km").font(.caption)
                        Button(role: .destructive) { askRelease = true } label: { Label(t("release_vehicle"), systemImage: "xmark.octagon") }
                    } else { Text(t("no_driver")).foregroundStyle(.secondary) }
                }
                Section(t("general")) {
                    LabeledContent(t("km"), value: Fmt.km(v.km))
                    LabeledContent(t("fuel_level"), value: "%\(Int(v.fuelLevel ?? 0))")
                    LabeledContent(t("year"), value: v.year.map { String($0) } ?? "—")
                    LabeledContent(t("fuel_type"), value: t(v.fuelType ?? "—"))
                    LabeledContent(t("inspection")) { HStack { Text(Fmt.date(v.inspectionDate)); daysBadge(v.inspectionDays) } }
                    LabeledContent(t("insurance")) { HStack { Text(Fmt.date(v.insuranceDate)); daysBadge(v.insuranceDays) } }
                }
                if let m = v.mtv {
                    Section(t("mtv_title") + " · " + Fmt.money(m.amount)) {
                        ForEach(m.installments ?? []) { i in
                            HStack {
                                VStack(alignment: .leading) {
                                    Text(t("inst", ["year": "\(i.year)", "no": "\(i.no)", "month": t(i.no == 1 ? "jan" : "jul")])).font(.subheadline.bold())
                                    Text("\(t("due_date")): \(Fmt.date(i.due))").font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                if i.paid { Badge(text: t("paid"), color: .green) }
                                else if !i.started { Badge(text: t("not_started"), color: .gray) }
                                else if let d = i.days, d < 0 { Badge(text: t("mtv_overdue", ["n": "\(-d)"]), color: .red) }
                                else { Badge(text: t("unpaid"), color: .orange) }
                                Button(i.paid ? t("mark_unpaid") : t("mark_paid")) { Task { try? await store.setMTV(vehicleId: v.id, period: i.period, paid: !i.paid); await reload() } }
                                    .buttonStyle(.bordered).controlSize(.small)
                            }
                        }
                    }
                }
                Section(t("history")) {
                    let hist = extras?.history ?? []
                    if hist.isEmpty { Text(t("no_history")).foregroundStyle(.secondary) }
                    ForEach(hist) { h in
                        Button { Task { detail = try? await store.handover(h.id) } } label: { HandoverRow(h: h) }.buttonStyle(.plain)
                    }
                    if let n = extras?.archivedCount, n > 0 { Text("🗄 " + t("archived_n", ["n": "\(n)"])).font(.caption).foregroundStyle(.secondary) }
                }
            }
        }
        .navigationTitle(v?.plate ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .task { await reload() }
        .refreshable { await reload() }
        .sheet(item: $detail) { h in HandoverDetailView(h: h) }
        .alert(t("release_q", ["plate": v?.plate ?? "", "name": v?.driver?.name ?? "-"]), isPresented: $askRelease) {
            TextField(t("release_note"), text: $releaseNote)
            Button(t("release_vehicle"), role: .destructive) {
                Task { do { try await store.releaseVehicle(vehicleId, note: releaseNote); store.banner = t("released_ok"); releaseNote = ""; await reload() } catch { self.error = error.localizedDescription } }
            }
            Button(t("cancel"), role: .cancel) {}
        }
    }
    private func reload() async {
        do { let (a, b) = try await store.vehicleDetail(vehicleId); v = a; extras = b; error = nil } catch { self.error = error.localizedDescription }
    }
}

struct HandoverRow: View {
    let h: Handover
    var body: some View {
        HStack {
            Badge(text: h.kind == "pickup" ? t("picked") : t("returned"), color: h.kind == "pickup" ? .blue : .green)
            VStack(alignment: .leading) {
                HStack { if let p = h.plate { PlateView(plate: p) }; Text(h.userName ?? "").font(.subheadline.bold()) }
                Text("\(Fmt.dateTime(h.completedAt)) · \(Fmt.km(h.km))\(h.gpsKm.map { " · GPS \(String(format: "%.1f", $0)) km" } ?? "")").font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            if (h.issues ?? []).isEmpty { Badge(text: t("tag_ok"), color: .green) } else { Badge(text: t("n_issues", ["n": "\(h.issues?.count ?? 0)"]), color: .red) }
        }
    }
}

struct HandoverDetailView: View {
    @EnvironmentObject var store: AdminStore
    let h: Handover
    var body: some View {
        NavigationStack {
            List {
                Section(t("staff_info")) {
                    if let u = h.user {
                        LabeledContent(t("name"), value: u.name)
                        LabeledContent(t("tc"), value: u.tc ?? "—")
                        LabeledContent(t("phone"), value: u.phone ?? "—")
                        LabeledContent(t("department"), value: u.department ?? "—")
                        LabeledContent(t("total_pickups"), value: "\(u.stats?.pickups ?? 0)")
                        LabeledContent(t("total_km"), value: Fmt.km(u.stats?.totalKm))
                    }
                }
                Section(t("vehicle_info")) {
                    LabeledContent(t("plate"), value: h.plate ?? "—")
                    LabeledContent(t("km"), value: Fmt.km(h.km))
                    if let g = h.gpsKm { LabeledContent(t("gps_km_l"), value: String(format: "%.1f km", g)) }
                    LabeledContent(t("fuel"), value: "%\(Int(h.fuel ?? 0))")
                    LabeledContent(t("verify_m"), value: h.verify.map { "✅ " + t("m_" + $0.method) } ?? "—")
                    LabeledContent(t("completed"), value: Fmt.dateTime(h.completedAt))
                }
                if let r = h.rating {
                    Section(t("rating_given")) {
                        HStack { Stars(value: Double(r.score)); Text(t("rated_by", ["name": r.fromName ?? ""])).font(.caption) }
                        if let c = r.comment, !c.isEmpty { Text("“\(c)”") }
                    }
                }
                Section(t("checklist")) {
                    ForEach((h.checklist ?? [:]).keys.sorted(), id: \.self) { k in
                        let ok = h.checklist?[k] ?? true
                        Label(t("ck_" + k), systemImage: ok ? "checkmark.circle.fill" : "xmark.octagon.fill").foregroundStyle(ok ? Color.primary : Color.red)
                    }
                    if let n = h.notes, !n.isEmpty { Text("“\(n)”").foregroundStyle(.red) }
                }
                if let media = h.media, !media.isEmpty {
                    Section(t("h_media")) {
                        ScrollView(.horizontal) {
                            HStack {
                                ForEach(media) { m in
                                    AsyncImage(url: store.api.mediaURL(m.url)) { img in img.resizable().scaledToFill() } placeholder: { Color.gray.opacity(0.3) }
                                        .frame(width: 140, height: 105).clipShape(RoundedRectangle(cornerRadius: 10))
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(h.kind == "pickup" ? t("rec_pickup") : t("rec_return")).navigationBarTitleDisplayMode(.inline)
        }
    }
}

// MARK: - Onaylar (araç alma, şifre, puan kararı, araç düzenleme, randevu)
struct ApprovalsView: View {
    @EnvironmentObject var store: AdminStore
    @State private var newPassword: PwResolve?
    @State private var approveAppt: Appointment?
    var body: some View {
        NavigationStack {
            List {
                let o = store.ov
                Section(t("preq_title")) {
                    let list = (o?.pickupRequests ?? []).filter { $0.status == "pending" }
                    if list.isEmpty { Text(t("no_preq")).foregroundStyle(.secondary) }
                    ForEach(list) { q in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack { Text(q.user?.name ?? "").bold(); Spacer(); PlateView(plate: q.plate ?? "-") }
                            RecordSummary(user: q.user)
                            HStack {
                                Button(t("reject"), role: .destructive) { Task { try? await store.decidePickup(q.id, approve: false) } }.buttonStyle(.bordered)
                                Spacer()
                                Button(t("approve")) { Task { try? await store.decidePickup(q.id, approve: true) } }.buttonStyle(.borderedProminent)
                            }
                        }
                    }
                }
                OutboxSection(limit: 5)
                Section(t("nav_appts")) {
                    let list = (o?.appointments ?? []).filter { $0.status == "pending" }
                    if list.isEmpty { Text(t("empty_appts")).foregroundStyle(.secondary) }
                    ForEach(list) { r in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack { Text(r.userName ?? "").bold(); Spacer(); Text("\(Fmt.date(r.date)) \(r.start)–\(r.end)").font(.caption.bold()) }
                            if let p = r.purpose { Text(p).font(.subheadline) }
                            if let d = r.destination, !d.isEmpty { Text(d).font(.caption).foregroundStyle(.secondary) }
                            RecordSummary(user: r.user)
                            HStack {
                                Button(t("reject"), role: .destructive) { Task { try? await store.rejectAppt(r.id, note: "") } }.buttonStyle(.bordered)
                                Spacer()
                                Button(t("approve")) { approveAppt = r }.buttonStyle(.borderedProminent)
                            }
                        }
                    }
                }
                Section(t("pw_title")) {
                    let list = (o?.pwRequests ?? []).filter { $0.status == "pending" }
                    if list.isEmpty { Text(t("no_pw")).foregroundStyle(.secondary) }
                    ForEach(list) { q in
                        VStack(alignment: .leading, spacing: 6) {
                            Text(q.userName ?? "").bold()
                            Text("\(t("tc")): \(q.tc ?? "") · \(q.phone ?? q.userPhone ?? "")").font(.caption)
                            if let n = q.note, !n.isEmpty { Text("“\(n)”").font(.caption).foregroundStyle(.secondary) }
                            HStack {
                                Button(t("reject"), role: .destructive) { Task { try? await store.rejectPw(q.id) } }.buttonStyle(.bordered)
                                Spacer()
                                Button(t("pw_reset")) { Task { newPassword = try? await store.resolvePw(q.id) } }.buttonStyle(.borderedProminent)
                            }
                        }
                    }
                }
                Section(t("decisions_title")) {
                    let list = (o?.staff ?? []).filter { $0.status?.decision?.status == "pending" }
                    if list.isEmpty { Text(t("no_decisions")).foregroundStyle(.secondary) }
                    ForEach(list) { u in
                        VStack(alignment: .leading, spacing: 6) {
                            Text(u.name).bold()
                            RecordSummary(user: u)
                            HStack {
                                Button(t("deny"), role: .destructive) { Task { try? await store.decideRating(userId: u.id, allow: false) } }.buttonStyle(.bordered)
                                Spacer()
                                Button(t("allow")) { Task { try? await store.decideRating(userId: u.id, allow: true) } }.buttonStyle(.borderedProminent)
                            }
                        }
                    }
                }
                Section(t("vreq_title")) {
                    let list = (o?.vehicleRequests ?? []).filter { $0.status == "pending" }
                    if list.isEmpty { Text(t("no_vreq")).foregroundStyle(.secondary) }
                    ForEach(list) { q in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack { PlateView(plate: q.plate); Text(q.userName ?? "").font(.caption) }
                            ForEach((q.data ?? [:]).keys.sorted(), id: \.self) { k in
                                HStack { Text(k).font(.caption).foregroundStyle(.secondary); Spacer(); Text(q.before?[k]?.text ?? "—").strikethrough().font(.caption); Text("→ " + (q.data?[k]?.text ?? "")).font(.caption.bold()) }
                            }
                            HStack {
                                Button(t("reject"), role: .destructive) { Task { try? await store.decideVReq(q.id, approve: false) } }.buttonStyle(.bordered)
                                Spacer()
                                Button(t("approve")) { Task { try? await store.decideVReq(q.id, approve: true) } }.buttonStyle(.borderedProminent)
                            }
                        }
                    }
                }
            }
            .navigationTitle(t("approvals_t"))
            .refreshable { await store.load() }
            .alert(t("pw_title"), isPresented: Binding(get: { newPassword != nil }, set: { if !$0 { newPassword = nil } })) {
                Button(t("ok")) { newPassword = nil }
            } message: {
                Text(t("pw_new_is", ["pw": newPassword?.password ?? ""]) + "\n" + (newPassword?.userName ?? "") + " · " + (newPassword?.phone ?? newPassword?.userPhone ?? "") + "\n\n" + t("pw_tell"))
            }
            .sheet(item: $approveAppt) { r in ApproveAppointmentSheet(appt: r) }
        }
    }
}

/// Sicil + puan + uyarı özeti
struct RecordSummary: View {
    let user: User?
    var body: some View {
        let inc = user?.incidents ?? []
        VStack(alignment: .leading, spacing: 3) {
            HStack {
                Image(systemName: inc.isEmpty ? "checkmark.shield.fill" : "exclamationmark.shield.fill").foregroundStyle(inc.isEmpty ? .green : .red)
                Text(inc.isEmpty ? t("clean_record") : t("inc_count", ["n": "\(inc.count)"])).font(.caption.bold())
                Text("· \(t("rating")): \(user?.status?.rating?.avg.map { String(format: "%.1f", $0) } ?? "—") · \(t("warnings")): \(user?.status?.warnings ?? 0)/3").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(inc.suffix(3)) { k in
                Text("• \(t("inc_" + k.type)) (\(Fmt.date(k.date))): \(k.description ?? "")").font(.caption)
            }
        }
        .padding(8).frame(maxWidth: .infinity, alignment: .leading)
        .background((inc.isEmpty ? Color.green : Color.red).opacity(0.08)).clipShape(RoundedRectangle(cornerRadius: 8))
    }
}

struct ApproveAppointmentSheet: View {
    @EnvironmentObject var store: AdminStore
    @Environment(\.dismiss) private var dismiss
    let appt: Appointment
    @State private var vehicles: [AvailableVehicle] = []
    @State private var selected: String?
    @State private var note = ""
    @State private var error: String?
    var body: some View {
        NavigationStack {
            List {
                Section { Text("\(appt.userName ?? "") · \(Fmt.date(appt.date)) \(appt.start)–\(appt.end)").font(.subheadline); RecordSummary(user: appt.user) }
                Section(t("pick_vehicle")) {
                    if vehicles.isEmpty { Text(t("no_vehicle_free")).foregroundStyle(.secondary) }
                    ForEach(vehicles) { v in
                        Button { selected = v.id } label: {
                            HStack { PlateView(plate: v.plate); Text("\(v.brand) \(v.model)"); Spacer(); if selected == v.id { Image(systemName: "checkmark.circle.fill").foregroundStyle(.green) } }
                        }.buttonStyle(.plain)
                    }
                }
                Section { TextField(t("note_opt"), text: $note) }
                if let error { Text(error).foregroundStyle(.red) }
            }
            .navigationTitle(t("approve_t")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(t("cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(t("approve")) {
                        guard let s = selected else { return }
                        Task { do { try await store.approveAppt(appt.id, vehicleId: s, note: note); dismiss() } catch { self.error = error.localizedDescription } }
                    }.disabled(selected == nil)
                }
            }
            .task { vehicles = await store.availableVehicles(apptId: appt.id); selected = vehicles.first?.id }
        }
    }
}

// MARK: - Diğer
struct MoreView: View {
    @EnvironmentObject var store: AdminStore
    @EnvironmentObject var settings: AppSettings
    var body: some View {
        NavigationStack {
            List {
                Section {
                    NavigationLink { AppointmentsAdminView() } label: { Label(t("nav_appts"), systemImage: "calendar") }
                    NavigationLink { StaffAdminView() } label: { Label(t("nav_staff"), systemImage: "person.3.fill") }
                    NavigationLink { HandoversAdminView() } label: { Label(t("nav_handovers"), systemImage: "doc.text.fill") }
                    NavigationLink { OutboxView() } label: { Label(t("outbox_title"), systemImage: "envelope.badge") }
                }
                Section(t("appearance")) {
                    Picker(t("theme"), selection: $settings.theme) { Text("☀️ " + t("th_light")).tag("light"); Text("🌙 " + t("th_dark")).tag("dark"); Text("🌓 " + t("th_auto")).tag("auto") }.pickerStyle(.segmented)
                    Picker(t("language"), selection: $settings.lang) { Text("Türkçe").tag("tr"); Text("English").tag("en"); Text("العربية").tag("ar") }
                }
                ServerSection(api: store.api)
                Section {
                    BiometricToggle(kind: "admin")
                    Button(role: .destructive) { Task { await store.logout() } } label: { Label(t("logout"), systemImage: "rectangle.portrait.and.arrow.right") }
                    BackToRoleButton()
                }
            }
            .navigationTitle(t("more"))
        }
    }
}

struct AppointmentsAdminView: View {
    @EnvironmentObject var store: AdminStore
    @State private var tab = "pending"
    @State private var approve: Appointment?
    private var list: [Appointment] {
        let all = store.ov?.appointments ?? []
        switch tab {
        case "pending": return all.filter { $0.status == "pending" }
        case "approved": return all.filter { $0.status == "approved" }
        default: return all.filter { !["pending", "approved"].contains($0.status) }
        }
    }
    var body: some View {
        List {
            Picker("", selection: $tab) { Text(t("tab_pending")).tag("pending"); Text(t("tab_approved")).tag("approved"); Text(t("tab_closed")).tag("closed") }.pickerStyle(.segmented)
            if list.isEmpty { Text(t("empty_appts")).foregroundStyle(.secondary) }
            ForEach(list) { r in
                VStack(alignment: .leading, spacing: 6) {
                    HStack { Text(r.userName ?? "").bold(); Spacer(); Badge(text: t("st_" + r.status), color: apptColor(r.status)) }
                    Text("\(Fmt.date(r.date)) · \(r.start)–\(r.end)").font(.subheadline)
                    if let p = r.purpose { Text(p).font(.caption) }
                    if let v = r.vehicle { PlateView(plate: v.plate) }
                    if r.status == "pending" {
                        RecordSummary(user: r.user)
                        HStack {
                            Button(t("reject"), role: .destructive) { Task { try? await store.rejectAppt(r.id, note: "") } }.buttonStyle(.bordered)
                            Spacer()
                            Button(t("approve")) { approve = r }.buttonStyle(.borderedProminent)
                        }
                    }
                }
            }
        }
        .navigationTitle(t("nav_appts"))
        .sheet(item: $approve) { r in ApproveAppointmentSheet(appt: r) }
        .refreshable { await store.load() }
    }
}

struct StaffAdminView: View {
    @EnvironmentObject var store: AdminStore
    @State private var toDelete: User?
    var body: some View {
        List(store.ov?.staff ?? []) { u in
            NavigationLink { StaffAdminProfile(userId: u.id) } label: {
                HStack(spacing: 12) {
                    Text(initials(u.name)).font(.headline).foregroundStyle(.white).frame(width: 42, height: 42).background(Color.brand).clipShape(Circle())
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(u.name).bold()
                            Image(systemName: "phone.fill").font(.caption2).foregroundStyle((u.phoneVerified ?? false) ? Color.green : Color.orange)
                            Image(systemName: "envelope.fill").font(.caption2).foregroundStyle((u.emailVerified ?? false) ? Color.green : Color.orange)
                        }
                        HStack(spacing: 6) {
                            if let a = u.status?.rating?.avg { Stars(value: a, size: 11) }
                            Text("\(t("warnings")): \(u.status?.warnings ?? 0)/3").font(.caption)
                            if !(u.incidents ?? []).isEmpty { Badge(text: t("inc_count", ["n": "\(u.incidents?.count ?? 0)"]), color: .red) }
                        }
                        staffState(u)
                    }
                }
            }
            .swipeActions { Button(role: .destructive) { toDelete = u } label: { Label(t("delete_staff"), systemImage: "trash") } }
        }
        .navigationTitle(t("nav_staff"))
        .refreshable { await store.load() }
        .confirmationDialog(t("delete_staff_q", ["name": toDelete?.name ?? ""]), isPresented: Binding(get: { toDelete != nil }, set: { if !$0 { toDelete = nil } }), titleVisibility: .visible) {
            Button(t("delete_staff"), role: .destructive) { if let u = toDelete { Task { do { try await store.deleteStaff(u.id); store.banner = t("staff_deleted") } catch { store.banner = error.localizedDescription } } } }
        }
    }
}
func staffState(_ u: User) -> Badge {
    if let b = u.status?.banUntil { return Badge(text: t("st_ban", ["date": Fmt.date(b)]), color: .red) }
    if u.status?.decision?.status == "pending" { return Badge(text: t("st_decision"), color: .orange) }
    return Badge(text: t("st_ok"), color: .green)
}

struct StaffAdminProfile: View {
    @EnvironmentObject var store: AdminStore
    let userId: String
    @State private var user: User?
    @State private var ratings: [RatingItem] = []
    @State private var incType = "kaza"
    @State private var incDate = Date()
    @State private var incDesc = ""
    @State private var error: String?
    @State private var askDelete = false
    @Environment(\.dismiss) private var dismiss
    private let types = ["kaza", "ceza", "hasar", "sicil", "ehliyet", "diger"]

    var body: some View {
        List {
            if let error { Text(error).foregroundStyle(.red) }
            if let u = user {
                Section {
                    HStack { Text(u.name).font(.title3.bold()); Spacer(); staffState(u) }
                    LabeledContent(t("tc"), value: u.tc ?? "—")
                    LabeledContent(t("phone"), value: u.phone ?? "—")
                    LabeledContent(t("email"), value: u.email ?? "—")
                    LabeledContent(t("department"), value: u.department ?? "—")
                    LabeledContent(t("rating"), value: u.status?.rating?.avg.map { String(format: "%.1f", $0) } ?? "—")
                    LabeledContent(t("warnings"), value: "\(u.status?.warnings ?? 0)/3")
                    LabeledContent(t("v_phone")) { Badge(text: (u.phoneVerified ?? false) ? t("verified") : t("not_verified"), color: (u.phoneVerified ?? false) ? Color.green : Color.orange) }
                    LabeledContent(t("v_email")) { Badge(text: (u.emailVerified ?? false) ? t("verified") : t("not_verified"), color: (u.emailVerified ?? false) ? Color.green : Color.orange) }
                    if u.status?.decision?.status == "pending" {
                        HStack {
                            Button(t("deny"), role: .destructive) { Task { try? await store.decideRating(userId: u.id, allow: false); await reload() } }.buttonStyle(.bordered)
                            Spacer()
                            Button(t("allow")) { Task { try? await store.decideRating(userId: u.id, allow: true); await reload() } }.buttonStyle(.borderedProminent)
                        }
                    }
                    if u.status?.banUntil != nil || (u.status?.warnings ?? 0) > 0 {
                        Button(t("unban")) { Task { try? await store.unban(u.id); await reload() } }
                    }
                }
                StaffCardSection(user: u) { await reload() }
                Section {
                    Toggle(t("req_approval"), isOn: Binding(get: { user?.requiresApproval ?? false }, set: { on in Task { try? await store.setRequiresApproval(userId: u.id, on: on); await reload() } }))
                    ForEach(u.incidents ?? []) { k in
                        VStack(alignment: .leading) {
                            Text("\(t("inc_" + k.type)) · \(Fmt.date(k.date))").bold().foregroundStyle(.red)
                            Text(k.description ?? "").font(.subheadline)
                        }
                        .swipeActions { Button(t("del"), role: .destructive) { Task { try? await store.deleteIncident(userId: u.id, incidentId: k.id); await reload() } } }
                    }
                    if (u.incidents ?? []).isEmpty { Text(t("no_incidents")).foregroundStyle(.secondary) }
                } header: { Text(t("record_title")) } footer: { Text(t("kvkk")) }
                Section(t("add_incident")) {
                    Picker(t("incidents"), selection: $incType) { ForEach(types, id: \.self) { Text(t("inc_" + $0)).tag($0) } }
                    DatePicker(t("date"), selection: $incDate, displayedComponents: .date)
                    TextField(t("inc_desc"), text: $incDesc, axis: .vertical)
                    Button(t("add_incident")) {
                        Task {
                            do { try await store.addIncident(userId: u.id, type: incType, date: incDate, description: incDesc); incDesc = ""; await reload() }
                            catch { self.error = error.localizedDescription }
                        }
                    }.disabled(incDesc.isEmpty)
                }
                Section(t("ratings_received")) {
                    if ratings.isEmpty { Text(t("no_ratings")).foregroundStyle(.secondary) }
                    ForEach(ratings) { r in
                        VStack(alignment: .leading) {
                            HStack { Stars(value: Double(r.score)); Spacer(); Text(Fmt.date(r.ts)).font(.caption) }
                            Text((r.comment.map { "“\($0)” · " } ?? "") + t("rated_by", ["name": r.fromName ?? ""])).font(.caption)
                        }
                    }
                }
                Section {
                    Button(role: .destructive) { askDelete = true } label: { Label(t("delete_staff"), systemImage: "trash") }
                }
            }
        }
        .navigationTitle(user?.name ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .task { await reload() }
        .confirmationDialog(t("delete_staff_q", ["name": user?.name ?? ""]), isPresented: $askDelete, titleVisibility: .visible) {
            Button(t("delete_staff"), role: .destructive) {
                Task { do { try await store.deleteStaff(userId); store.banner = t("staff_deleted"); dismiss() } catch { self.error = error.localizedDescription } }
            }
        }
    }
    private func reload() async {
        do { let (u, r) = try await store.staffProfile(userId); user = u; ratings = r; error = nil } catch { self.error = error.localizedDescription }
    }
}

struct HandoversAdminView: View {
    @EnvironmentObject var store: AdminStore
    @State private var archive = false
    @State private var archived: [Handover] = []
    @State private var detail: Handover?
    var body: some View {
        List {
            Picker("", selection: $archive) {
                Text(t("tab_active", ["n": "\(store.ov?.archiveDays ?? 30)"])).tag(false)
                Text(t("tab_archive", ["n": "\(store.ov?.archivedCount ?? 0)"])).tag(true)
            }.pickerStyle(.segmented)
            Text(t("archive_info", ["n": "\(store.ov?.archiveDays ?? 30)"])).font(.caption).foregroundStyle(.secondary)
            ForEach(archive ? archived : (store.ov?.handovers ?? [])) { h in
                Button { Task { detail = try? await store.handover(h.id) } } label: { HandoverRow(h: h) }.buttonStyle(.plain)
            }
        }
        .navigationTitle(t("nav_handovers"))
        .onChange(of: archive) { _, on in if on { Task { archived = await store.archive() } } }
        .sheet(item: $detail) { h in HandoverDetailView(h: h) }
        .refreshable { await store.load(); if archive { archived = await store.archive() } }
    }
}

// MARK: - Personel kartı (QR + NFC). Personel araç alırken/iade ederken bu kartı okutur.
struct StaffCardSection: View {
    @EnvironmentObject var store: AdminStore
    let user: User
    let reload: () async -> Void
    @State private var writer = NFCWriter()
    @State private var info: String?
    @State private var askNew = false
    private var payload: String { "MAKS-P:" + (user.cardCode ?? "") }

    var body: some View {
        Section {
            HStack(spacing: 14) {
                if let img = qrImage(payload) {
                    Image(uiImage: img).interpolation(.none).resizable().frame(width: 104, height: 104).padding(6).background(Color.white).clipShape(RoundedRectangle(cornerRadius: 10))
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(user.name).font(.system(.headline, design: .serif)).foregroundStyle(.white)
                    Text(user.department ?? "").font(.caption).foregroundStyle(.white.opacity(0.8))
                    Text(user.cardCode ?? "—").font(.title3.monospaced().bold()).foregroundStyle(Color.gold)
                    Text("MAKS Filo").font(.caption2).foregroundStyle(.white.opacity(0.7))
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .background(LinearGradient(colors: [Color.brandDark, Color.brand], startPoint: .topLeading, endPoint: .bottomTrailing))
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .listRowInsets(EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12))
            if let img = qrImage(payload) {
                ShareLink(item: Image(uiImage: img), preview: SharePreview(user.name, image: Image(uiImage: img))) { Label(t("print_card"), systemImage: "printer") }
            }
            Button { writeNFC() } label: { Label(t("write_card_nfc"), systemImage: "wave.3.right") }
            Button(role: .destructive) { askNew = true } label: { Label(t("new_card"), systemImage: "arrow.triangle.2.circlepath") }
            if let info { Text(info).font(.caption).foregroundStyle(.secondary) }
        } header: { Text(t("staff_card")) } footer: { Text(t("card_info")) }
        .confirmationDialog(t("new_card_q"), isPresented: $askNew, titleVisibility: .visible) {
            Button(t("new_card"), role: .destructive) { Task { try? await store.newCard(user.id); await reload() } }
        }
    }
    private func writeNFC() {
        guard NFCReader.available, user.cardCode != nil else { info = t("nfc_unsupported"); return }
        writer.write(payload, prompt: t("nfc_wait")) { ok, msg in info = ok ? t("nfc_written") : (msg ?? "NFC") }
    }
}

// MARK: - Test modu: gönderilen doğrulama kodları
struct OutboxSection: View {
    @EnvironmentObject var store: AdminStore
    var limit = 30
    var body: some View {
        Section {
            let list = Array((store.ov?.outbox ?? []).prefix(limit))
            if list.isEmpty { Text(t("no_outbox")).foregroundStyle(.secondary) }
            ForEach(list) { o in
                HStack {
                    Image(systemName: o.channel == "phone" ? "iphone" : "envelope").foregroundStyle(Color.brand)
                    VStack(alignment: .leading) {
                        Text(o.userName ?? "").bold()
                        Text(o.to ?? "").font(.caption).foregroundStyle(.secondary).environment(\.layoutDirection, .leftToRight)
                    }
                    Spacer()
                    VStack(alignment: .trailing) {
                        Text(o.code ?? "").font(.title3.monospacedDigit().bold()).textSelection(.enabled)
                        Text(Fmt.ago(o.ts)).font(.caption2).foregroundStyle(.secondary)
                    }
                }
            }
        } header: { Text(t("outbox_title")) } footer: { Text(t("outbox_info")) }
    }
}
struct OutboxView: View {
    @EnvironmentObject var store: AdminStore
    var body: some View { List { OutboxSection() }.navigationTitle(t("outbox_title")).refreshable { await store.load() } }
}
