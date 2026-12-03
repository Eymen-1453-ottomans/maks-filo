// MAKS Personel – teslim alma / iade sihirbazı (km & yakıt → kontrol listesi → foto/video → QR / NFC doğrulama)
import SwiftUI
import PhotosUI

private let CHECKLIST = ["lights", "tires", "body", "glass", "interior", "docs", "spare", "kit", "extinguisher", "warning"]

struct MediaItem: Identifiable {
    let id = UUID()
    let preview: UIImage?
    let isVideo: Bool
    var uploading = true
    var serverId: String?
}

struct HandoverWizard: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    let vehicle: Vehicle
    let kind: String
    @State var handoverId: String?

    @State private var step = 0
    @State private var km = ""
    @State private var fuel: Double = 50
    @State private var checklist: [String: Bool] = [:]
    @State private var notes = ""
    @State private var needsMaintenance = false
    @State private var media: [MediaItem] = []
    @State private var verifyMethod: String?
    @State private var verifyCode = ""
    @State private var manualCode = ""
    @State private var error: String?
    @State private var busy = false
    @State private var done = false
    @State private var showCamera = false
    @State private var cameraVideo = false
    @State private var showQR = false
    @State private var showCancel = false
    @State private var photoItem: PhotosPickerItem?
    @State private var nfc = NFCReader()
    @State private var kmEdited = false
    @State private var result: StaffStore.CompleteResp?

    init(vehicle: Vehicle, kind: String, handoverId: String?) {
        self.vehicle = vehicle; self.kind = kind
        _handoverId = State(initialValue: handoverId)
    }

    private let steps = ["w1", "w2", "w3", "w4"]

    var body: some View {
        NavigationStack {
            Group {
                if done { successView } else { wizardBody }
            }
            .navigationTitle(kind == "pickup" ? t("pickup") : t("return_t"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !done {
                    ToolbarItem(placement: .cancellationAction) { Button { showCancel = true } label: { Image(systemName: "xmark") } }
                }
            }
            .confirmationDialog(t("cancel_q"), isPresented: $showCancel, titleVisibility: .visible) {
                Button(t("cancel_appt"), role: .destructive) { Task { if let id = handoverId { await store.cancelHandover(id) }; dismiss() } }
            }
        }
        .task { await ensureStarted() }
        .onAppear { fuel = vehicle.fuelLevel ?? 50 }
        .sheet(isPresented: $showCamera) {
            CameraPicker(video: cameraVideo) { data, mime in Task { await upload(data, mime: mime) } }.ignoresSafeArea()
        }
        .sheet(isPresented: $showQR) { qrSheet }
        .onChange(of: photoItem) { _, item in
            guard let item else { return }
            Task { if let d = try? await item.loadTransferable(type: Data.self) { await upload(d, mime: "image/jpeg") }; photoItem = nil }
        }
    }

    // MARK: Adımlar
    private var wizardBody: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    PlateView(plate: vehicle.plate)
                    Text("\(vehicle.brand) \(vehicle.model)").font(.subheadline).foregroundStyle(.secondary)
                }
                HStack(spacing: 6) {
                    ForEach(0..<steps.count, id: \.self) { i in
                        Capsule().fill(i < step ? Color.brand : (i == step ? Color.gold : Color.gray.opacity(0.3))).frame(height: 5)
                    }
                }
                Text(t("step_of", ["n": "\(step + 1)", "total": "\(steps.count)", "name": t(steps[step])])).font(.caption.bold()).foregroundStyle(.secondary).textCase(.uppercase)
                switch step {
                case 0: stepKm
                case 1: stepChecklist
                case 2: stepMedia
                default: stepVerify
                }
                if let error { InfoStrip(icon: "xmark.octagon", text: error, color: .red) }
                HStack {
                    if step > 0 { Button(t("back")) { step -= 1; error = nil }.buttonStyle(.bordered).frame(maxWidth: .infinity) }
                    Button { Task { await next() } } label: {
                        HStack { if busy { ProgressView().tint(.white) }; Text(step == steps.count - 1 ? t("complete") : t("continue")).bold() }.frame(maxWidth: .infinity).padding(.vertical, 6)
                    }
                    .buttonStyle(.borderedProminent).tint(step == steps.count - 1 ? Color.gold : .brand)
                    .disabled(busy || (step == steps.count - 1 && verifyMethod == nil))
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
    }

    /// İadede: alış km + GPS ile gidilen km (0,1 km hassasiyet)
    private var autoKm: Double? {
        guard kind == "return", let a = store.active else { return nil }
        let v = ((a.startKm ?? vehicle.km ?? 0) + (a.gpsKm ?? 0)) * 10
        return max(vehicle.km ?? 0, v.rounded() / 10)
    }
    private var tripCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(t("trip_km"), systemImage: "map.fill").font(.subheadline.bold()).foregroundStyle(Color.brand)
            Text(String(format: "%.1f km", store.active?.gpsKm ?? 0)).font(.system(size: 38, weight: .bold, design: .serif))
            Text(t("trip_auto", ["km": String(format: "%.1f km", autoKm ?? 0)])).font(.caption).foregroundStyle(.secondary)
            Button { kmEdited = true; km = String(format: "%.1f", autoKm ?? 0) } label: { Label(t("edit_km"), systemImage: "pencil") }.buttonStyle(.bordered).controlSize(.small)
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.brand.opacity(0.10)).clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.brand.opacity(0.5), lineWidth: 1.5))
    }

    private var stepKm: some View {
        CardBox {
            if autoKm != nil && !kmEdited { tripCard } else { kmEntry }
            Divider()
            HStack { Text(t("fuel_level")).font(.headline); Spacer(); Text("%\(Int(fuel))").font(.title3.bold()) }
            HStack { Text("E"); Slider(value: $fuel, in: 0...100, step: 5); Text("F") }.environment(\.layoutDirection, .leftToRight)
        }
        .task { if kind == "return" { try? await store.refresh() } }   // en güncel GPS km
    }

    @ViewBuilder private var kmEntry: some View {
            Text(t("cur_km")).font(.headline)
            TextField(t("last_rec", ["km": "\(Int(vehicle.km ?? 0))"]), text: $km).keyboardType(.decimalPad).font(.title2.bold())
                .padding(12).background(Color(.tertiarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 10))
            Text(t("last_saved", ["km": Fmt.km(vehicle.km)])).font(.caption).foregroundStyle(.secondary)
            if kind == "return", let a = store.active, let g = a.gpsKm, g > 0 {
                let suggested = Int(((a.startKm ?? 0) + g).rounded())
                HStack {
                    Image(systemName: "map.fill").foregroundStyle(.blue)
                    Text(t("gps_suggest", ["km": String(format: "%.1f", g), "total": Fmt.km(Double(suggested))])).font(.subheadline)
                    Spacer()
                    Button(t("use_it")) { km = String(max(suggested, Int(vehicle.km ?? 0))) }.buttonStyle(.bordered)
                }
                .padding(10).background(Color.blue.opacity(0.1)).clipShape(RoundedRectangle(cornerRadius: 10))
            }
    }

    private var stepChecklist: some View {
        CardBox {
            ForEach(CHECKLIST, id: \.self) { k in
                HStack {
                    Text(t("ck_" + k)).font(.subheadline)
                    Spacer()
                    Picker("", selection: Binding(get: { checklist[k].map { $0 ? 1 : 0 } ?? -1 }, set: { checklist[k] = $0 == 1 })) {
                        Text(t("ok")).tag(1); Text(t("problem")).tag(0)
                    }
                    .pickerStyle(.segmented).frame(width: 170)
                }
                Divider()
            }
            Button { for k in CHECKLIST { checklist[k] = true } } label: { Label(t("all_ok"), systemImage: "checkmark") }.buttonStyle(.bordered)
            TextField(t("notes_ph"), text: $notes, axis: .vertical).lineLimit(2...5).textFieldStyle(.roundedBorder)
            if kind == "return" { Toggle(t("needs_maint"), isOn: $needsMaintenance) }
        }
    }

    private var stepMedia: some View {
        CardBox {
            Text(t("media_hint")).font(.footnote).foregroundStyle(.secondary)
            if CameraPicker.available {
                HStack {
                    Button { cameraVideo = false; showCamera = true } label: { Label(t("take_photo"), systemImage: "camera.fill").frame(maxWidth: .infinity).padding(.vertical, 10) }.buttonStyle(.borderedProminent)
                    Button { cameraVideo = true; showCamera = true } label: { Label(t("take_video"), systemImage: "video.fill").frame(maxWidth: .infinity).padding(.vertical, 10) }.buttonStyle(.bordered)
                }
            } else {
                InfoStrip(icon: "camera", text: t("camera_unavailable"))
            }
            PhotosPicker(selection: $photoItem, matching: .images) { Label(t("choose_photo"), systemImage: "photo.on.rectangle").frame(maxWidth: .infinity).padding(.vertical, 8) }
                .buttonStyle(.bordered)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 96))], spacing: 8) {
                ForEach(media) { m in
                    ZStack {
                        if let img = m.preview { Image(uiImage: img).resizable().scaledToFill() } else { Color.black; Image(systemName: "video.fill").foregroundStyle(.white) }
                        if m.uploading { Color.black.opacity(0.45); ProgressView().tint(.white) }
                    }
                    .frame(width: 96, height: 96).clipShape(RoundedRectangle(cornerRadius: 10))
                }
            }
        }
    }

    private var stepVerify: some View {
        CardBox {
            Text(t("verify_hint")).font(.subheadline).foregroundStyle(.secondary)
            if let m = verifyMethod {
                HStack(spacing: 12) {
                    Image(systemName: "checkmark.seal.fill").font(.largeTitle).foregroundStyle(.green)
                    VStack(alignment: .leading) { Text(t("verified_ok")).bold(); Text(t("verified_with", ["m": t("m_" + m)])).font(.caption) }
                }
                .padding().frame(maxWidth: .infinity, alignment: .leading).background(Color.green.opacity(0.12)).clipShape(RoundedRectangle(cornerRadius: 12))
            } else {
                Button { showQR = true } label: { Label(t("scan_qr"), systemImage: "qrcode.viewfinder").font(.headline).frame(maxWidth: .infinity).padding(.vertical, 14) }
                    .buttonStyle(.borderedProminent)
                Button { readNFC() } label: { Label(t("tap_nfc"), systemImage: "wave.3.right").font(.headline).frame(maxWidth: .infinity).padding(.vertical, 14) }
                    .buttonStyle(.bordered)
                DisclosureGroup(t("enter_code")) {
                    HStack {
                        TextField(t("code_ph"), text: $manualCode).textInputAutocapitalization(.characters).autocorrectionDisabled().textFieldStyle(.roundedBorder).font(.body.monospaced())
                        Button(t("ok")) { let c = cardCode(from: manualCode); if c.count >= 6 { verifyMethod = "code"; verifyCode = c } }.buttonStyle(.borderedProminent)
                    }.padding(.top, 6)
                }
            }
        }
    }

    private var qrSheet: some View {
        NavigationStack {
            VStack {
                if LiveScanner.available {
                    LiveScanner(mode: .qr) { value in
                        guard value.uppercased().hasPrefix("MAKS-P:") || cardCode(from: value).count >= 6 else { return false }
                        DispatchQueue.main.async { verifyMethod = "qr"; verifyCode = cardCode(from: value); showQR = false }
                        return true
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                    Text(t("qr_wait")).font(.footnote).foregroundStyle(.secondary)
                } else {
                    InfoStrip(icon: "camera", text: t("scanner_unavailable"))
                    Spacer()
                }
            }
            .padding()
            .navigationTitle(t("scan_qr")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(t("cancel")) { showQR = false } } }
        }
    }

    private var successView: some View {
        VStack(spacing: 18) {
            Spacer()
            Image(systemName: "checkmark.circle.fill").font(.system(size: 90)).foregroundStyle(.green)
            Text(kind == "pickup" ? t("done_pickup") : t("done_return")).font(.title.bold())
            PlateView(plate: vehicle.plate, large: true)
            Text(kind == "pickup" ? t("done_pickup_t") : t("done_return_t")).multilineTextAlignment(.center).foregroundStyle(.secondary).padding(.horizontal)
            if kind == "return", let trip = result?.tripKm {
                VStack(spacing: 4) {
                    Text(t("trip_km")).font(.subheadline.bold()).foregroundStyle(Color.brand)
                    Text(String(format: "%.1f km", trip)).font(.system(size: 40, weight: .bold, design: .serif))
                    if let k = result?.km { Text("\(t("km")): \(String(format: "%.1f", k)) km").font(.caption).foregroundStyle(.secondary) }
                }
                .padding().frame(maxWidth: .infinity).background(Color.brand.opacity(0.10)).clipShape(RoundedRectangle(cornerRadius: 18)).padding(.horizontal)
            }
            Spacer()
            Button { dismiss() } label: { Text(t("back_home")).bold().frame(maxWidth: .infinity).padding(.vertical, 12) }.buttonStyle(.borderedProminent).padding()
        }
    }

    // MARK: İşlemler
    private func ensureStarted() async {
        guard handoverId == nil else { return }
        do {
            let r = try await store.startHandover(vehicleId: vehicle.id, kind: kind)
            if let id = r.id { handoverId = id } else { error = t("pending_title") }
        } catch { self.error = error.localizedDescription }
    }

    private func next() async {
        error = nil
        switch step {
        case 0:
            if autoKm != nil && !kmEdited { step = 1; return }   // iade: km GPS ile otomatik
            guard let k = Double(km.replacingOccurrences(of: ",", with: ".")) else { error = t("e_km_enter"); return }
            if k < (vehicle.km ?? 0) { error = t("e_km_low", ["km": "\(Int(vehicle.km ?? 0))"]); return }
            step = 1
        case 1:
            let missing = CHECKLIST.filter { checklist[$0] == nil }
            if !missing.isEmpty { error = t("e_unmarked", ["n": "\(missing.count)", "list": missing.map { t("ck_" + $0) }.joined(separator: ", ")]); return }
            if checklist.values.contains(false) && notes.trimmingCharacters(in: .whitespaces).isEmpty { error = t("e_note"); return }
            step = 2
        case 2:
            if media.contains(where: { $0.uploading }) { error = t("e_wait_upload"); return }
            // En az bir fotoğraf VEYA video zorunlu
            if !media.contains(where: { $0.serverId != nil }) { error = t("e_photo_req"); return }
            step = 3
        default:
            guard let id = handoverId, let method = verifyMethod else { error = t("e_verify"); return }
            busy = true
            do {
                let auto = kind == "return" && !kmEdited
                result = try await store.complete(handoverId: id, km: auto ? nil : Double(km.replacingOccurrences(of: ",", with: ".")) ?? 0, fuel: Int(fuel),
                                                  checklist: checklist, notes: notes, verifyMethod: method, code: verifyCode, needsMaintenance: needsMaintenance)
                done = true
            } catch {
                self.error = error.localizedDescription
                verifyMethod = nil; verifyCode = ""
            }
            busy = false
        }
    }

    private func upload(_ data: Data, mime: String) async {
        guard let id = handoverId else { error = t("conn_err"); return }
        let item = MediaItem(preview: mime.hasPrefix("image") ? UIImage(data: data) : nil, isVideo: !mime.hasPrefix("image"))
        media.append(item)
        do {
            let r = try await store.uploadMedia(handoverId: id, data: data, mime: mime, plate: vehicle.plate, kind: kind)
            if let i = media.firstIndex(where: { $0.id == item.id }) { media[i].uploading = false; media[i].serverId = r.id }
        } catch {
            media.removeAll { $0.id == item.id }
            self.error = error.localizedDescription
        }
    }

    private func readNFC() {
        guard NFCReader.available else { error = t("nfc_unsupported"); return }
        nfc.read(prompt: t("nfc_wait")) { value in
            if let value { verifyMethod = "nfc"; verifyCode = cardCode(from: value) } else { error = t("qr_none") }
        }
    }
}
