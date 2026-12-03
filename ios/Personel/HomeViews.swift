// MAKS Personel – ana sayfa, plaka okuma, araç kartı, puanlama, onay bekleme
import SwiftUI

// MARK: - Durum şeridi (yasak / karar / uyarı)
struct StatusBanner: View {
    @EnvironmentObject var store: StaffStore
    var body: some View {
        if let st = store.status {
            if !st.eligibility.ok && st.eligibility.reason == "ban" {
                InfoStrip(icon: "hand.raised.fill", text: t("ban_title") + "\n" + t("ban_until", ["date": Fmt.dateTime(st.eligibility.until)]) + "\n" + t("ban_r_" + (st.eligibility.banReason ?? "warnings")), color: .red)
            } else if !st.eligibility.ok {
                InfoStrip(icon: "clock.fill", text: t("decision_title") + "\n" + t("decision_text"), color: .orange)
            } else if (st.warnings ?? 0) > 0 {
                InfoStrip(icon: "exclamationmark.triangle.fill", text: t("warn_banner", ["n": "\(st.warnings ?? 0)"]), color: .orange)
            }
        }
    }
}

// MARK: - Ana sayfa
struct HomeView: View {
    @EnvironmentObject var store: StaffStore
    @Binding var showSOS: Bool
    @State private var manualPlate = ""
    @State private var showScanner = false
    @State private var selected: Vehicle?
    @State private var returnVehicle: Vehicle?
    @State private var error: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Text(t("hello", ["name": store.user?.name.components(separatedBy: " ").first ?? ""])).font(.largeTitle.bold())
                    StatusBanner()
                    if let a = store.active, let v = a.vehicle { activeCard(a, v) }
                    scanCard
                    if let error { InfoStrip(icon: "xmark.octagon", text: error, color: .red) }
                    CardBox {
                        Label(t("recent"), systemImage: "clock.arrow.circlepath").font(.headline)
                        if store.history.isEmpty { Text(t("no_history_s")).foregroundStyle(.secondary) }
                        ForEach(store.history) { h in
                            HStack {
                                PlateView(plate: h.plate ?? "-")
                                VStack(alignment: .leading) {
                                    Text("\(h.brand ?? "") \(h.model ?? "")").font(.subheadline.bold())
                                    Text("\(Fmt.dateTime(h.startedAt)) → \(h.endedAt == nil ? t("ongoing") : Fmt.dateTime(h.endedAt))").font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                if let e = h.endKm, let s = h.startKm { Text(Fmt.km(e - s)).font(.caption) }
                            }
                        }
                    }
                }
                .padding()
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("MAKS Filo").navigationBarTitleDisplayMode(.inline)
            .toolbar { SOSToolbar(showSOS: $showSOS) }
            .refreshable { try? await store.refresh(); await store.loadHistory() }
            .task { await store.loadHistory() }
            .navigationDestination(item: $selected) { v in VehicleScreen(vehicle: v) }
            .sheet(isPresented: $showScanner) { PlateScanSheet { plate in showScanner = false; Task { await open(plate) } } }
            .fullScreenCover(item: $returnVehicle) { v in HandoverWizard(vehicle: v, kind: "return", handoverId: nil) }
        }
    }

    private func activeCard(_ a: Assignment, _ v: Vehicle) -> some View {
        CardBox {
            HStack {
                Text(t("my_car")).font(.caption.bold()).foregroundStyle(.secondary).textCase(.uppercase)
                Spacer()
                Label(t("gps_on"), systemImage: "location.fill").font(.caption.bold()).foregroundStyle(.green)
            }
            HStack(spacing: 12) {
                PlateView(plate: v.plate)
                VStack(alignment: .leading) {
                    Text("\(v.brand) \(v.model)").bold()
                    Text(t("since_t", ["t": Fmt.dateTime(a.startedAt)])).font(.caption).foregroundStyle(.secondary)
                }
            }
            HStack {
                StatTile(title: t("pickup_km"), value: Fmt.km(a.startKm))
                StatTile(title: t("gps_km"), value: Fmt.km(a.gpsKm))
            }
            Button { returnVehicle = v } label: { Label(t("return_car"), systemImage: "arrow.uturn.backward").bold().frame(maxWidth: .infinity).padding(.vertical, 10) }
                .buttonStyle(.borderedProminent).tint(Color.gold)
        }
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.blue, lineWidth: 2))
    }

    private var scanCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(store.active == nil ? t("take_car") : t("view_other")).font(.title3.bold()).foregroundStyle(.white)
            Text(t("scan_sub")).font(.subheadline).foregroundStyle(.white.opacity(0.9))
            Button { showScanner = true } label: { Label(t("scan"), systemImage: "viewfinder").font(.headline).frame(maxWidth: .infinity).padding(.vertical, 14) }
                .buttonStyle(.borderedProminent).tint(Color.gold).foregroundStyle(.black)
            HStack {
                TextField(t("manual_ph"), text: $manualPlate).textInputAutocapitalization(.characters).autocorrectionDisabled()
                    .padding(12).background(Color.white).foregroundStyle(.black).clipShape(RoundedRectangle(cornerRadius: 10))
                Button(t("find")) { Task { await open(manualPlate) } }.buttonStyle(.borderedProminent).tint(.brandDark).disabled(manualPlate.isEmpty)
            }
        }
        .padding(18)
        .background(LinearGradient(colors: [Color.brandDark, Color.brand], startPoint: .topLeading, endPoint: .bottomTrailing))
        .clipShape(RoundedRectangle(cornerRadius: 20))
    }

    private func open(_ plate: String) async {
        error = nil
        do { selected = try await store.lookup(plate: plate) } catch { self.error = error.localizedDescription }
    }
}

struct StatTile: View {
    let title: String
    let value: String
    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.caption).foregroundStyle(.secondary)
            Text(value).font(.headline)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(10)
        .background(Color.brand.opacity(0.08)).clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

// MARK: - Plaka okuma (canlı kamera + elle giriş)
struct PlateScanSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    let onPlate: (String) -> Void
    @State private var fleetKeys: [String] = []
    @State private var manual = ""
    var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                if LiveScanner.available {
                    LiveScanner(mode: .text) { text in
                        let key = text.uppercased().filter { $0.isLetter || $0.isNumber }
                        if let match = fleetKeys.first(where: { key.contains($0) }) { DispatchQueue.main.async { onPlate(match) }; return true }
                        return false
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                    Text(t("reading2")).font(.footnote).foregroundStyle(.secondary)
                } else {
                    InfoStrip(icon: "camera.fill", text: t("scanner_unavailable"))
                    Spacer()
                }
                HStack {
                    TextField(t("type_plate"), text: $manual).textInputAutocapitalization(.characters).autocorrectionDisabled().textFieldStyle(.roundedBorder)
                    Button(t("find")) { onPlate(manual) }.buttonStyle(.borderedProminent).disabled(manual.isEmpty)
                }
            }
            .padding()
            .navigationTitle(t("reading")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(t("cancel")) { dismiss() } } }
            .task { fleetKeys = await store.plates() }
        }
    }
}

// MARK: - Araç kartı
struct VehicleScreen: View {
    @EnvironmentObject var store: StaffStore
    @State var vehicle: Vehicle
    @State private var showRating = false
    @State private var pendingRequestId: String?
    @State private var wizard: WizardInfo?
    @State private var showEdit = false
    @State private var error: String?
    @State private var busy = false

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                VStack(spacing: 8) {
                    PlateView(plate: vehicle.plate, large: true)
                    Text("\(vehicle.brand) \(vehicle.model)").font(.title2.bold())
                    Text("\(vehicle.year.map { String($0) } ?? "") · \(t(vehicle.fuelType ?? "")) · \(t(vehicle.transmission ?? ""))").font(.subheadline).foregroundStyle(.secondary)
                    statusBadge(vehicle.status)
                }.padding(.top)
                if let d = vehicle.inspectionDays, d <= 30 {
                    InfoStrip(icon: "exclamationmark.triangle.fill",
                              text: d < 0 ? t("insp_late") + " " + t("insp_late_t", ["n": "\(-d)", "date": Fmt.date(vehicle.inspectionDate)])
                                          : t("insp_soon") + " " + t("insp_soon_t", ["n": "\(d)", "date": Fmt.date(vehicle.inspectionDate)]),
                              color: d < 0 ? .red : .orange)
                }
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                    StatTile(title: t("last_km"), value: Fmt.km(vehicle.km))
                    StatTile(title: t("fuel"), value: "%\(Int(vehicle.fuelLevel ?? 0))")
                    StatTile(title: t("inspection"), value: Fmt.date(vehicle.inspectionDate))
                    StatTile(title: t("insurance"), value: Fmt.date(vehicle.insuranceDate))
                }
                if let error { InfoStrip(icon: "xmark.octagon", text: error, color: .red) }
                action
                Button { showEdit = true } label: { Label(t("suggest_edit"), systemImage: "square.and.pencil").frame(maxWidth: .infinity).padding(.vertical, 8) }
                    .buttonStyle(.bordered)
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle(vehicle.plate).navigationBarTitleDisplayMode(.inline)
        .onAppear { if vehicle.pendingRating != nil && store.active == nil && store.eligible { showRating = true } }
        .sheet(isPresented: $showRating) {
            if let pr = vehicle.pendingRating {
                RatingSheet(pending: pr) { Task { if let v = try? await store.lookup(plate: vehicle.plate) { vehicle = v } } }
            }
        }
        .sheet(item: Binding(get: { pendingRequestId.map { IdBox(id: $0) } }, set: { pendingRequestId = $0?.id })) { box in
            PendingApprovalSheet(requestId: box.id) { approved in
                pendingRequestId = nil
                if approved { Task { await begin("pickup") } }
            }
        }
        .fullScreenCover(item: $wizard) { w in
            HandoverWizard(vehicle: vehicle, kind: w.kind, handoverId: w.handoverId)
        }
        .sheet(isPresented: $showEdit) { SuggestEditSheet(vehicle: vehicle) }
    }

    @ViewBuilder private var action: some View {
        if vehicle.inUseByMe == true {
            Button { wizard = WizardInfo(kind: "return", handoverId: nil) } label: { Label(t("return_car"), systemImage: "arrow.uturn.backward").bold().frame(maxWidth: .infinity).padding(.vertical, 12) }
                .buttonStyle(.borderedProminent).tint(Color.gold)
        } else if vehicle.status == "musait" {
            if let a = store.active { InfoStrip(icon: "exclamationmark.triangle", text: t("has_car_t", ["plate": a.vehicle?.plate ?? ""])) }
            else if !store.eligible { StatusBanner() }
            else {
                Button { Task { await startPickup() } } label: {
                    HStack { if busy { ProgressView() }; Label(t("start_pickup"), systemImage: "checkmark.circle.fill").bold() }.frame(maxWidth: .infinity).padding(.vertical, 12)
                }.buttonStyle(.borderedProminent).disabled(busy)
            }
        } else {
            InfoStrip(icon: "exclamationmark.triangle", text: vehicle.status == "bakimda" ? t("maint_t") : t("busy_t"), color: vehicle.status == "bakimda" ? .orange : .red)
        }
    }
    private func startPickup() async {
        if vehicle.pendingRating != nil { showRating = true; return }
        await begin("pickup")
    }
    private func begin(_ kind: String) async {
        busy = true; error = nil
        do {
            let r = try await store.startHandover(vehicleId: vehicle.id, kind: kind)
            if r.pendingApproval == true, let rid = r.requestId {
                pendingRequestId = rid
            } else if let id = r.id {
                wizard = WizardInfo(kind: kind, handoverId: id)
            }
        } catch { self.error = error.localizedDescription }
        busy = false
    }
}
struct IdBox: Identifiable { let id: String }
struct WizardInfo: Identifiable { let id = UUID(); let kind: String; let handoverId: String? }

// MARK: - Puanlama (aracı önceki kullanan kişi)
struct RatingSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    let pending: PendingRating
    let onDone: () -> Void
    @State private var score = 0
    @State private var comment = ""
    @State private var error: String?
    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Text(t("rate_text", ["name": pending.userName ?? "-", "time": Fmt.dateTime(pending.returnedAt)])).multilineTextAlignment(.center)
                Text(t("rate_hint")).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
                HStack(spacing: 8) {
                    ForEach(1...5, id: \.self) { i in
                        Button { score = i } label: {
                            Image(systemName: i <= score ? "star.fill" : "star").font(.system(size: 40)).foregroundStyle(i <= score ? Color.gold : Color.gray.opacity(0.5))
                        }
                    }
                }.environment(\.layoutDirection, .leftToRight)
                Text(score > 0 ? t("s\(score)") : " ").font(.headline)
                TextField(t("rate_comment"), text: $comment, axis: .vertical).textFieldStyle(.roundedBorder).lineLimit(2...4)
                if let error { Text(error).foregroundStyle(.red).font(.footnote) }
                Button { Task { await send() } } label: { Text(t("rate_send")).bold().frame(maxWidth: .infinity).padding(.vertical, 10) }
                    .buttonStyle(.borderedProminent).tint(Color.gold).disabled(score == 0)
                Spacer()
            }
            .padding()
            .navigationTitle(t("rate_title")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(t("back")) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
    private func send() async {
        do { try await store.rate(returnHandoverId: pending.returnHandoverId, score: score, comment: comment); onDone(); dismiss() }
        catch { self.error = error.localizedDescription }
    }
}

// MARK: - Sicil nedeniyle yönetici onayı bekleniyor
struct PendingApprovalSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    let requestId: String
    let onFinish: (Bool) -> Void
    @State private var rejected: String?
    var body: some View {
        VStack(spacing: 18) {
            Image(systemName: rejected == nil ? "hourglass" : "xmark.octagon.fill").font(.system(size: 56)).foregroundStyle(rejected == nil ? Color.gold : .red)
            Text(rejected == nil ? t("pending_title") : t("pending_rejected")).font(.title3.bold()).multilineTextAlignment(.center)
            if let r = rejected, !r.isEmpty { Text("“\(r)”").foregroundStyle(.secondary) }
            if rejected == nil { Text(t("pending_text")).multilineTextAlignment(.center).foregroundStyle(.secondary); ProgressView() }
            Button(rejected == nil ? t("cancel") : t("ok")) { onFinish(false); dismiss() }.buttonStyle(.bordered)
        }
        .padding(24)
        .presentationDetents([.medium])
        .interactiveDismissDisabled()
        .task {
            while !Task.isCancelled && rejected == nil {
                try? await Task.sleep(nanoseconds: 4_000_000_000)
                if let s = await store.pickupStatus(requestId) {
                    if s.status == "approved" { dismiss(); onFinish(true); return }
                    if s.status == "rejected" { rejected = s.note ?? "" }
                }
            }
        }
    }
}

// MARK: - Araç bilgisi düzeltme önerisi (yönetici onayına gider)
struct SuggestEditSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    let vehicle: Vehicle
    @State private var km = ""
    @State private var inspection = Date()
    @State private var changeInspection = false
    @State private var notes = ""
    @State private var sent = false
    @State private var error: String?
    var body: some View {
        NavigationStack {
            Form {
                Section { Text(t("req_note_edit")).font(.footnote).foregroundStyle(.secondary) }
                Section {
                    TextField(t("current_km") + " (\(Int(vehicle.km ?? 0)))", text: $km).keyboardType(.numberPad)
                    Toggle(t("insp_date"), isOn: $changeInspection)
                    if changeInspection { DatePicker(t("insp_date"), selection: $inspection, displayedComponents: .date) }
                    TextField(t("notes"), text: $notes, axis: .vertical)
                }
                if sent { Section { Label(t("req_sent"), systemImage: "checkmark.circle.fill").foregroundStyle(.green) } }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
            .navigationTitle(t("req_form_edit", ["plate": vehicle.plate])).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(sent ? t("ok") : t("cancel")) { dismiss() } }
                if !sent { ToolbarItem(placement: .confirmationAction) { Button(t("send_approval")) { Task { await send() } } } }
            }
        }
    }
    private func send() async {
        var data: [String: Any] = [:]
        if let k = Int(km) { data["km"] = k }
        if changeInspection { data["inspectionDate"] = Fmt.dayString(inspection) }
        if !notes.isEmpty { data["notes"] = notes }
        do { try await store.suggestEdit(vehicleId: vehicle.id, data: data); sent = true } catch { self.error = error.localizedDescription }
    }
}
