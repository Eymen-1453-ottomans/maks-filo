// MAKS Yönetici – veri, canlı akış (SSE) ve işlemler
import Foundation
import SwiftUI
import AudioToolbox

struct LocEvent: Decodable { let vehicleId: String; let lat: Double; let lng: Double; let speed: Double?; let ts: String?; let gpsKm: Double? }
struct AvailableVehicle: Decodable, Identifiable, Hashable { let id: String; let plate: String; let brand: String; let model: String; let transmission: String?; let status: String }
struct StaffProfileExtras: Decodable { let ratings: [RatingItem]? }

@MainActor
final class AdminStore: ObservableObject {
    let api = API(kind: "admin", port: 3001)

    @Published var me: User?
    @Published var ov: Overview?
    @Published var vehicles: [Vehicle] = []
    @Published var error: String?
    @Published var live = false
    @Published var simOn = false
    @Published var sosAlert: SOSItem?
    @Published var banner: String?

    private var sseTask: Task<Void, Never>?
    private var reloadTask: Task<Void, Never>?
    private var pendingLocs: [String: LocEvent] = [:]
    private var flushTask: Task<Void, Never>?

    init() { api.onUnauthorized = { [weak self] in self?.me = nil; self?.sseTask?.cancel() } }

    // Oturum
    func boot() async {
        await api.ensureReachable()
        guard api.token != nil else { return }
        if let m: MeResponse = try? await api.get("/api/me"), m.user.role == "admin" {
            me = m.user; await load(); startStream()
        } else { api.token = nil }
    }
    private var checked: LoginResponse?
    /// Bilgileri doğrular ama oturumu henüz açmaz (Face ID sorusu araya girebilsin)
    func checkLogin(username: String, password: String) async throws {
        checked = try await api.post("/api/login/admin", ["username": username, "password": password])
    }
    func login(username: String, password: String) async throws {
        let r: LoginResponse
        if let c = checked { r = c; checked = nil } else { r = try await api.post("/api/login/admin", ["username": username, "password": password]) }
        api.token = r.token; me = r.user
        await load(); startStream()
    }
    func logout() async {
        sseTask?.cancel()
        try? await api.send("/api/logout")
        api.token = nil; me = nil; ov = nil; vehicles = []
    }

    // Veri
    func load() async {
        do {
            let o: Overview = try await api.get("/api/admin/overview")
            ov = o; vehicles = o.vehicles; simOn = o.simOn ?? false; error = nil
            if sosAlert == nil, let s = o.sos?.first(where: { $0.status == "open" }) { sosAlert = s }
        } catch { self.error = error.localizedDescription }
    }
    private func scheduleReload() {
        reloadTask?.cancel()
        reloadTask = Task { try? await Task.sleep(nanoseconds: 600_000_000); if !Task.isCancelled { await load() } }
    }

    // Canlı akış: konumlar, teslimler, SOS, talepler
    func startStream() {
        sseTask?.cancel()
        sseTask = Task { await listen() }
    }
    private func listen() async {
        while !Task.isCancelled {
            if let u = api.url("/api/admin/stream?token=" + (api.token ?? "")) {
                do {
                    var req = URLRequest(url: u); req.timeoutInterval = 3600
                    let (bytes, _) = try await URLSession.shared.bytes(for: req)
                    live = true
                    var event = "message"
                    for try await line in bytes.lines {
                        if line.hasPrefix("event:") { event = line.dropFirst(6).trimmingCharacters(in: .whitespaces) }
                        else if line.hasPrefix("data:") { handle(event, Data(line.dropFirst(5).utf8)) }
                    }
                } catch {}
            }
            live = false
            try? await Task.sleep(nanoseconds: 3_000_000_000)
        }
    }
    private func handle(_ event: String, _ data: Data) {
        let dec = JSONDecoder()
        switch event {
        case "location":
            guard let l = try? dec.decode(LocEvent.self, from: data) else { return }
            pendingLocs[l.vehicleId] = l
            if flushTask == nil {
                flushTask = Task { [weak self] in
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    self?.flushLocations()
                }
            }
        case "sos":
            if let s = try? dec.decode(SOSItem.self, from: data) {
                if s.status == "open" {
                    sosAlert = s
                    AudioServicesPlaySystemSound(1005)
                    AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
                } else if sosAlert?.id == s.id { sosAlert = nil }
            }
            scheduleReload()
        case "event":
            if let e = try? dec.decode(FeedEvent.self, from: data) {
                let important = ["handover_completed", "return_completed", "appointment_created", "pickup_request", "pw_request", "vehicle_request", "no_show", "ban", "rating_decision"]
                if important.contains(e.type) { banner = eventTitle(e) }
            }
            scheduleReload()
        case "sim":
            if let o = try? dec.decode([String: Bool].self, from: data), let on = o["on"] { simOn = on }
        default:
            scheduleReload()
        }
    }

    /// Biriken konumları tek seferde uygula (tek yeniden çizim)
    private func flushLocations() {
        flushTask = nil
        guard !pendingLocs.isEmpty else { return }
        var list = vehicles
        for (id, l) in pendingLocs {
            guard let i = list.firstIndex(where: { $0.id == id }) else { continue }
            list[i].lastLocation = Loc(lat: l.lat, lng: l.lng, ts: l.ts, speed: l.speed)
            var tr = list[i].track ?? []
            tr.append([l.lat, l.lng, Date().timeIntervalSince1970 * 1000])
            if tr.count > 300 { tr.removeFirst(tr.count - 300) }
            list[i].track = tr
            if let k = l.gpsKm { list[i].gpsKm = k }
        }
        pendingLocs = [:]
        vehicles = list
    }

    // İşlemler
    func setSim(_ on: Bool) async { if let r: SimResp = try? await api.post("/api/admin/sim", ["on": on]) { simOn = r.on; if on && (r.inUse ?? 0) == 0 { banner = t("sim_none") } } }
    func handleSOS(_ id: String) async { try? await api.send("/api/admin/sos/\(id)/handle"); sosAlert = nil; await load() }
    func vehicleDetail(_ id: String) async throws -> (Vehicle, VehicleExtras) {
        let d = try await api.raw("GET", "/api/admin/vehicles/\(id)")
        let v: Vehicle = try api.decode(d); let x: VehicleExtras = try api.decode(d)
        return (v, x)
    }
    func resolveIssue(vehicleId: String, issueId: String) async throws { try await api.send("/api/admin/vehicles/\(vehicleId)/issues/\(issueId)/resolve"); await load() }
    func setMTV(vehicleId: String, period: String, paid: Bool) async throws { try await api.send("/api/admin/vehicles/\(vehicleId)/mtv", ["period": period, "paid": paid]); await load() }
    func availableVehicles(apptId: String) async -> [AvailableVehicle] { let r: [AvailableVehicle]? = try? await api.get("/api/admin/appointments/\(apptId)/vehicles"); return r ?? [] }
    func approveAppt(_ id: String, vehicleId: String, note: String) async throws { try await api.send("/api/admin/appointments/\(id)/approve", ["vehicleId": vehicleId, "note": note]); await load() }
    func rejectAppt(_ id: String, note: String) async throws { try await api.send("/api/admin/appointments/\(id)/reject", ["note": note]); await load() }
    func decidePickup(_ id: String, approve: Bool, note: String = "") async throws { try await api.send("/api/admin/pickup-requests/\(id)/\(approve ? "approve" : "reject")", ["note": note]); await load() }
    func resolvePw(_ id: String) async throws -> PwResolve { let r: PwResolve = try await api.post("/api/admin/pw-requests/\(id)/resolve"); await load(); return r }
    func rejectPw(_ id: String) async throws { try await api.send("/api/admin/pw-requests/\(id)/reject"); await load() }
    func decideVReq(_ id: String, approve: Bool, note: String = "") async throws { try await api.send("/api/admin/vehicle-requests/\(id)/\(approve ? "approve" : "reject")", ["note": note]); await load() }
    func decideRating(userId: String, allow: Bool) async throws { try await api.send("/api/admin/users/\(userId)/decision", ["allow": allow]); await load() }
    func unban(_ userId: String) async throws { try await api.send("/api/admin/users/\(userId)/unban"); await load() }
    func staffProfile(_ id: String) async throws -> (User, [RatingItem]) {
        let d = try await api.raw("GET", "/api/admin/users/\(id)/profile")
        let u: User = try api.decode(d); let x: StaffProfileExtras = try api.decode(d)
        return (u, x.ratings ?? [])
    }
    func addIncident(userId: String, type: String, date: Date, description: String) async throws {
        try await api.send("/api/admin/users/\(userId)/incidents", ["type": type, "date": Fmt.dayString(date), "description": description]); await load()
    }
    func deleteIncident(userId: String, incidentId: String) async throws { try await api.send("/api/admin/users/\(userId)/incidents/\(incidentId)", method: "DELETE"); await load() }
    func setRequiresApproval(userId: String, on: Bool) async throws { try await api.send("/api/admin/users/\(userId)", ["requiresApproval": on], method: "PUT"); await load() }
    /// Kullanımdaki aracı her durumda iptal et
    func releaseVehicle(_ vehicleId: String, note: String) async throws { try await api.send("/api/admin/vehicles/\(vehicleId)/release", ["note": note]); await load() }
    func deleteStaff(_ userId: String) async throws { try await api.send("/api/admin/users/\(userId)", method: "DELETE"); await load() }
    func newCard(_ userId: String) async throws { try await api.send("/api/admin/users/\(userId)/card"); await load() }
    func askAI(_ q: String) async throws -> AIAnswer { try await api.post("/api/admin/ai/ask", ["question": q, "lang": L.lang]) }
    func handover(_ id: String) async throws -> Handover { try await api.get("/api/admin/handovers/\(id)") }
    func archive() async -> [Handover] { let r: [Handover]? = try? await api.get("/api/admin/handovers/archive"); return r ?? [] }

    // Sayılar
    var pendingApprovals: Int {
        guard let o = ov else { return 0 }
        let p1: Int = (o.pickupRequests ?? []).filter { $0.status == "pending" }.count
        let p2: Int = (o.pwRequests ?? []).filter { $0.status == "pending" }.count
        let p3: Int = (o.vehicleRequests ?? []).filter { $0.status == "pending" }.count
        let p4: Int = o.staff.filter { $0.status?.decision?.status == "pending" }.count
        let p5: Int = o.appointments.filter { $0.status == "pending" }.count
        return p1 + p2 + p3 + p4 + p5
    }
}

// Olay başlığı (bildirim şeridi ve akış için)
func eventTitle(_ e: FeedEvent) -> String {
    let d = e.data
    let name = e.userName ?? "-", plate = e.plate ?? ""
    switch e.type {
    case "handover_completed", "return_completed":
        let bad = !(d?["issues"]?.strings.isEmpty ?? true)
        let key = (e.type == "handover_completed" ? "f_pick_" : "f_ret_") + (bad ? "bad" : "ok")
        return t(key, ["name": name, "plate": plate])
    case "appointment_created": return t("n_appt", ["name": name, "date": Fmt.date(d?["date"]?.text), "start": d?["start"]?.text ?? "", "end": d?["end"]?.text ?? ""])
    case "pickup_request": return t("n_preq", ["name": name, "plate": plate])
    case "pw_request": return t("n_pw", ["name": name])
    case "vehicle_request": return t("n_vreq", ["name": name, "kind": t("kind_" + (d?["type"]?.text ?? "edit")), "plate": d?["plate"]?.text ?? ""])
    case "no_show": return t("n_noshow", ["name": name, "n": d?["warnings"]?.text ?? ""])
    case "ban": return t("n_ban", ["name": name])
    case "rating_decision": return t("n_decision", ["name": name])
    case "sos": return t("n_sos", ["name": name])
    default: return e.message ?? e.type
    }
}
